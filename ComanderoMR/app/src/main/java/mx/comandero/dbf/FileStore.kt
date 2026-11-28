package mx.comandero.dbf

import java.io.Closeable

/**
 * Abstracción del sistema de archivos remoto. En la app se implementa con SMB
 * (carpeta compartida de Windows); en pruebas, con archivos locales.
 * Las rutas son relativas a la raíz del recurso compartido y usan '\'.
 */
interface FileStore : Closeable {
    fun exists(path: String): Boolean
    fun readAll(path: String): ByteArray
    /** Marca de tiempo de última modificación (ms). Sirve para detectar cambios "en tiempo real". */
    fun lastModified(path: String): Long
    fun list(dir: String): List<Entry>
    fun openReadWrite(path: String): RwFile
    /** Crea un archivo nuevo; falla si ya existe. */
    fun create(path: String, content: ByteArray)

    data class Entry(val name: String, val isDir: Boolean, val size: Long, val modified: Long)
}

interface RwFile : Closeable {
    fun read(offset: Long, length: Int): ByteArray
    fun write(offset: Long, data: ByteArray)
    fun length(): Long
    /** Bloqueo exclusivo de rango. Devuelve false si otro proceso lo tiene. */
    fun tryLock(offset: Long, length: Long): Boolean
    fun unlock(offset: Long, length: Long)
}

fun joinPath(vararg parts: String): String =
    parts.filter { it.isNotBlank() }.joinToString("\\") { it.trim('\\', '/') }.replace('/', '\\')

/** Esquema de bloqueo compatible con el programa de escritorio. */
enum class LockScheme(val label: String) {
    CLIPPER("Clipper / Harbour (MRTienda)"),
    FOXPRO("Visual FoxPro"),
    NONE("Sin bloqueos (solo pruebas)");

    /** Rango que protege los "append" (encabezado). */
    fun appendLock(): Pair<Long, Long>? = when (this) {
        CLIPPER -> 1_000_000_000L to 1L
        FOXPRO -> 0x7FFFFFFEL to 1L
        NONE -> null
    }

    /** Rango que protege el registro [recno] (base 1). */
    fun recordLock(recno: Int): Pair<Long, Long>? = when (this) {
        CLIPPER -> (1_000_000_000L + recno) to 1L
        FOXPRO -> (0x7FFFFFFEL - recno) to 1L
        NONE -> null
    }
}

class DbfLockedException(msg: String) : Exception(msg)

/** Operaciones de escritura seguras (con bloqueo y reintentos) sobre una tabla DBF. */
class DbfWriter(private val store: FileStore, private val scheme: LockScheme, private val retries: Int = 25, private val waitMs: Long = 120) {

    private fun <T> withLock(f: RwFile, range: Pair<Long, Long>?, what: String, block: () -> T): T {
        if (range == null) return block()
        var ok = false
        repeat(retries) {
            if (!ok) {
                ok = f.tryLock(range.first, range.second)
                if (!ok) Thread.sleep(waitMs)
            }
        }
        if (!ok) throw DbfLockedException("$what está bloqueado por otra estación. Intenta de nuevo.")
        try { return block() } finally { runCatching { f.unlock(range.first, range.second) } }
    }

    /**
     * Agrega un registro cuyo contenido depende de los registros existentes (p. ej. el siguiente
     * folio). La tabla se relee y [build] se evalúa DENTRO del bloqueo, así dos tabletas nunca
     * obtienen el mismo número.
     */
    fun appendComputed(path: String, build: (List<DbfRecord>) -> Map<String, Any?>): Int = store.openReadWrite(path).use { f ->
        withLock(f, scheme.appendLock(), path) {
            val all = f.read(0, f.length().toInt())
            val (h, recs) = DbfCodec.readAll(all, includeDeleted = true)
            val count = h.recordCount
            val rec = DbfCodec.encode(h, build(recs))
            f.write(h.recordOffset(count), rec + byteArrayOf(0x1A))
            f.write(1, DbfHeader.stampAndCount(java.time.LocalDate.now(), count + 1))
            count
        }
    }

    /** Agrega un registro al final. Devuelve el índice (base 0) del nuevo registro. */
    fun append(path: String, values: Map<String, Any?>): Int = store.openReadWrite(path).use { f ->
        withLock(f, scheme.appendLock(), path) {
            val first = f.read(0, 12)
            val hLen = DbfHeader.le16(first, 8)
            val h = DbfHeader.parse(f.read(0, hLen))
            // Releer el contador justo dentro del bloqueo
            val count = h.recordCount
            val rec = DbfCodec.encode(h, values)
            val off = h.recordOffset(count)
            f.write(off, rec + byteArrayOf(0x1A))
            f.write(1, DbfHeader.stampAndCount(java.time.LocalDate.now(), count + 1))
            count
        }
    }

    /** Actualiza campos de un registro existente (índice base 0). */
    fun update(path: String, index: Int, values: Map<String, Any?>) = store.openReadWrite(path).use { f ->
        val first = f.read(0, 12)
        val hLen = DbfHeader.le16(first, 8)
        val h = DbfHeader.parse(f.read(0, hLen))
        require(index in 0 until h.recordCount) { "Registro $index fuera de rango" }
        withLock(f, scheme.recordLock(index + 1), path) {
            val off = h.recordOffset(index)
            val cur = f.read(off, h.recordLength)
            f.write(off, DbfCodec.encode(h, values, cur))
        }
    }

    /** Marca un registro como borrado ('*'), igual que DELETE en Clipper. */
    fun delete(path: String, index: Int) = store.openReadWrite(path).use { f ->
        val first = f.read(0, 12)
        val h = DbfHeader.parse(f.read(0, DbfHeader.le16(first, 8)))
        withLock(f, scheme.recordLock(index + 1), path) {
            f.write(h.recordOffset(index), byteArrayOf('*'.code.toByte()))
        }
    }

    /** Crea una tabla vacía copiando la estructura de [templateHeader]. */
    fun createEmpty(path: String, templateHeader: DbfHeader) {
        val hdr = templateHeader.raw.copyOf()
        System.arraycopy(DbfHeader.stampAndCount(java.time.LocalDate.now(), 0), 0, hdr, 1, 7)
        store.create(path, hdr + byteArrayOf(0x1A))
    }
}
