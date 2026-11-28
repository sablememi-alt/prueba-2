package mx.comandero.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import mx.comandero.dbf.FileStore
import mx.comandero.dbf.RwFile
import java.io.ByteArrayOutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

data class SmbCredenciales(
    val host: String,
    val usuario: String,
    val password: String,
    val dominio: String = "",
)

/**
 * Acceso a la carpeta compartida de Windows por SMB2/3 (smbj).
 * Cada lectura va directo al servidor, sin caché, para trabajar "en tiempo real".
 */
class SmbFileStore(private val cred: SmbCredenciales, private val shareName: String) : FileStore {

    private val client = SMBClient(config())
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private val lock = Any()

    private fun share(): DiskShare = synchronized(lock) {
        share?.takeIf { it.isConnected }?.let { return it }
        runCatching { connection?.close() }
        val c = client.connect(cred.host)
        val s = c.authenticate(auth(cred))
        val d = s.connectShare(shareName) as? DiskShare ?: error("\\\\${cred.host}\\$shareName no es una carpeta compartida de disco")
        connection = c; session = s; share = d
        d
    }

    /** Ejecuta [block]; si la conexión se cayó (Wi-Fi, PC suspendida) reconecta una vez. */
    private fun <T> io(block: (DiskShare) -> T): T = try {
        block(share())
    } catch (e: Exception) {
        if (e is SMBApiException && e.statusCode in NO_REINTENTAR) throw e
        synchronized(lock) { runCatching { connection?.close() }; share = null }
        block(share())
    }

    private fun p(path: String) = path.replace('/', '\\').trim('\\')

    override fun exists(path: String): Boolean = io { it.fileExists(p(path)) || it.folderExists(p(path)) }

    override fun readAll(path: String): ByteArray = io { s ->
        s.openFile(p(path), EnumSet.of(AccessMask.GENERIC_READ), NORMAL, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)).use { f ->
            val out = ByteArrayOutputStream(f.fileInformation.standardInformation.endOfFile.toInt().coerceAtLeast(1024))
            f.read(out)
            out.toByteArray()
        }
    }

    override fun lastModified(path: String): Long = io { s ->
        val info = s.getFileInformation(p(path))
        // Se combinan fecha de escritura y tamaño: algunos programas DOS no actualizan la fecha al instante.
        info.basicInformation.lastWriteTime.toEpochMillis() xor (info.standardInformation.endOfFile shl 20)
    }

    override fun list(dir: String): List<FileStore.Entry> = io { s ->
        s.list(p(dir)).filter { it.fileName != "." && it.fileName != ".." }.map {
            FileStore.Entry(
                name = it.fileName,
                isDir = EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
                size = it.endOfFile,
                modified = it.lastWriteTime.toEpochMillis(),
            )
        }
    }

    override fun create(path: String, content: ByteArray) = io { s ->
        s.openFile(p(path), EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), NORMAL, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_CREATE, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)).use { f ->
            f.write(content, 0)
        }
        Unit
    }

    override fun openReadWrite(path: String): RwFile = io { s ->
        // Acceso compartido total: el punto de venta mantiene las tablas abiertas en modo compartido.
        val f = s.openFile(p(path), EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), NORMAL,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE))
        SmbRwFile(f)
    }

    /** Busca carpetas que contengan PRODUCTO.DBF y PAREA.DBF (máx. [profundidad] niveles). */
    fun buscarCarpetasMrTienda(profundidad: Int = 3, limite: Int = 400): List<String> {
        val encontrados = mutableListOf<String>()
        val cola = ArrayDeque(listOf("" to 0))
        var visitados = 0
        while (cola.isNotEmpty() && visitados < limite) {
            val (dir, nivel) = cola.removeFirst()
            visitados++
            val hijos = runCatching { list(dir) }.getOrDefault(emptyList())
            val nombres = hijos.filter { !it.isDir }.map { it.name.uppercase() }.toSet()
            if ("PRODUCTO.DBF" in nombres && "PAREA.DBF" in nombres) encontrados += dir
            if (nivel < profundidad) hijos.filter { it.isDir && !it.name.startsWith("$") }
                .forEach { cola.addLast((if (dir.isEmpty()) it.name else "$dir\\${it.name}") to nivel + 1) }
        }
        return encontrados
    }

    override fun close() {
        synchronized(lock) {
            runCatching { share?.close() }; runCatching { session?.close() }; runCatching { connection?.close() }
            share = null; session = null; connection = null
        }
        runCatching { client.close() }
    }

    private class SmbRwFile(private val f: File) : RwFile {
        override fun read(offset: Long, length: Int): ByteArray {
            val buf = ByteArray(length)
            var done = 0
            while (done < length) {
                val n = f.read(buf, offset + done, done, length - done)
                if (n <= 0) break
                done += n
            }
            return if (done == length) buf else buf.copyOf(done)
        }

        override fun write(offset: Long, data: ByteArray) { f.write(data, offset) }
        override fun length(): Long = f.fileInformation.standardInformation.endOfFile

        override fun tryLock(offset: Long, length: Long): Boolean = try {
            f.requestLock().exclusiveLock(offset, length, true).send()
            true
        } catch (e: SMBApiException) {
            if (e.statusCode == LOCK_NOT_GRANTED || e.statusCode == FILE_LOCK_CONFLICT) false else throw e
        }

        override fun unlock(offset: Long, length: Long) { f.requestLock().unlock(offset, length).send() }
        override fun close() { f.close() }
    }

    companion object {
        // Códigos NTSTATUS (MS-ERREF)
        const val ACCESS_DENIED = 0xC0000022L
        const val OBJECT_NAME_NOT_FOUND = 0xC0000034L
        const val OBJECT_NAME_COLLISION = 0xC0000035L
        const val OBJECT_PATH_NOT_FOUND = 0xC000003AL
        const val SHARING_VIOLATION = 0xC0000043L
        const val FILE_LOCK_CONFLICT = 0xC0000054L
        const val LOCK_NOT_GRANTED = 0xC0000055L
        const val LOGON_FAILURE = 0xC000006DL
        const val BAD_NETWORK_NAME = 0xC00000CCL

        private val NORMAL = EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL)
        private val NO_REINTENTAR = setOf(
            OBJECT_NAME_NOT_FOUND, OBJECT_PATH_NOT_FOUND, OBJECT_NAME_COLLISION, ACCESS_DENIED,
            LOCK_NOT_GRANTED, FILE_LOCK_CONFLICT, LOGON_FAILURE, BAD_NETWORK_NAME, SHARING_VIOLATION,
        )

        /** Mensaje entendible para el usuario a partir de un error de red / SMB. */
        fun mensaje(e: Throwable): String {
            val api = generateSequence(e) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()
            return when (api?.statusCode) {
                LOGON_FAILURE -> "Usuario o contraseña de Windows incorrectos"
                ACCESS_DENIED -> "Acceso denegado: revisa permisos de lectura/escritura de la carpeta compartida"
                BAD_NETWORK_NAME -> "No existe esa carpeta compartida en el servidor"
                OBJECT_NAME_NOT_FOUND, OBJECT_PATH_NOT_FOUND -> "No se encontró el archivo o carpeta"
                SHARING_VIOLATION -> "El punto de venta tiene el archivo abierto en modo exclusivo; intenta en unos segundos"
                LOCK_NOT_GRANTED, FILE_LOCK_CONFLICT -> "Otra estación está escribiendo; intenta de nuevo"
                null -> when (e) {
                    is java.net.ConnectException, is java.net.SocketTimeoutException, is java.net.NoRouteToHostException ->
                        "No se pudo conectar con la PC (¿encendida y en la misma red Wi-Fi?)"
                    else -> e.message ?: e.javaClass.simpleName
                }
                else -> api?.message ?: "Error SMB"
            }
        }

        fun config(): SmbConfig = SmbConfig.builder()
            // Android no trae MD4/AES-CMAC en su proveedor por defecto: se usa BouncyCastle.
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(20, TimeUnit.SECONDS)
            .build()

        fun auth(c: SmbCredenciales): AuthenticationContext =
            if (c.usuario.isBlank()) AuthenticationContext.guest()
            else AuthenticationContext(c.usuario, c.password.toCharArray(), c.dominio.ifBlank { null })

        /** Lista las carpetas compartidas de disco de un servidor (como "Red" en el Explorador). */
        fun listarCompartidos(cred: SmbCredenciales): List<String> =
            SMBClient(config()).use { client ->
                client.connect(cred.host).use { c ->
                    val s = c.authenticate(auth(cred))
                    val transport = SMBTransportFactories.SRVSVC.getTransport(s)
                    ServerService(transport).shares0.map { it.netName }
                        .filter { !it.endsWith("$") }
                        .sorted()
                }
            }
    }
}
