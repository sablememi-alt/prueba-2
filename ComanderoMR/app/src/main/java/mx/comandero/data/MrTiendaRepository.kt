package mx.comandero.data

import mx.comandero.dbf.DbfCodec
import mx.comandero.dbf.DbfHeader
import mx.comandero.dbf.DbfRecord
import mx.comandero.dbf.DbfWriter
import mx.comandero.dbf.FileStore
import mx.comandero.dbf.LockScheme
import mx.comandero.dbf.joinPath

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlin.random.Random

data class RepoSettings(
    /** Carpeta (dentro del recurso compartido) donde están PAREA, PRODUCTO, PRECIOS y CODIGOS. */
    val dataDir: String,
    /** Carpeta COMUNES con PENDIENT.DBF y los folios PDxxxxxx.DBF. */
    val comunesDir: String,
    val escala: String = "01",
    val almacen: String = "001",
    val ivaPct: Double = 16.0,
    val codIva: String = "02",
    val lockScheme: LockScheme = LockScheme.CLIPPER,
    val permitirSinPassword: Boolean = true,
    val prefijoFolio: String = "PD",
)

/**
 * Toda la lógica de negocio sobre los archivos de MRTienda.
 * No depende de Android: se prueba contra archivos locales.
 */
class MrTiendaRepository(
    private val store: FileStore,
    val settings: RepoSettings,
    /** Plantilla de folio de respaldo (estructura de PDxxxxxx.DBF) si COMUNES no tiene ninguno. */
    private val folioTemplate: () -> ByteArray? = { null },
) {
    private val writer = DbfWriter(store, settings.lockScheme)
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    private val pathParea get() = joinPath(settings.dataDir, "PAREA.DBF")
    private val pathProducto get() = joinPath(settings.dataDir, "PRODUCTO.DBF")
    private val pathPrecios get() = joinPath(settings.dataDir, "PRECIOS.DBF")
    private val pathCodigos get() = joinPath(settings.dataDir, "CODIGOS.DBF")
    val pathPendient get() = joinPath(settings.comunesDir, "PENDIENT.DBF")
    fun pathFolio(file: String) = joinPath(settings.comunesDir, "${file.trim()}.DBF")

    private fun table(path: String, deleted: Boolean = false): List<DbfRecord> =
        DbfCodec.readAll(store.readAll(path), deleted).second

    // ---------------------------------------------------------------- diagnóstico
    /** Verifica que estén todos los archivos. Devuelve la lista de faltantes. */
    fun faltantes(): List<String> =
        listOf(pathParea, pathProducto, pathPrecios, pathCodigos, pathPendient).filterNot { store.exists(it) }

    // ---------------------------------------------------------------- empleados / login
    fun empleados(): List<Empleado> = table(pathParea).map { r ->
        Empleado(
            codigo = r.str("COD_EMPLEA"), nombre = r.str("DES_EMPLEA"), password = r.str("PASSWORD"),
            area = r.str("COD_AREA"), admin = r.bool("ADMON"), comandero = r.bool("COMANDERO"),
            vendedor = r.bool("VENDEDOR"), cajero = r.bool("CAJERO"), capitan = r.bool("CAPITAN"),
            limitar = r.bool("LIMITAR"),
            dias = booleanArrayOf(r.bool("LUN"), r.bool("MAR"), r.bool("MIE"), r.bool("JUE"), r.bool("VIE"), r.bool("SAB"), r.bool("DOM")),
            horaIni = r.str("HORAI"), horaFin = r.str("HORAF"),
        )
    }.filter { it.nombre.isNotBlank() }

    sealed class LoginResult {
        data class Ok(val empleado: Empleado) : LoginResult()
        data class Error(val mensaje: String) : LoginResult()
    }

    fun login(codigo: String, password: String, ahora: LocalDateTime = LocalDateTime.now()): LoginResult {
        // Se relee PAREA en cada intento: si cambian la contraseña en la PC, aplica de inmediato.
        val e = empleados().firstOrNull { it.codigo == codigo } ?: return LoginResult.Error("Usuario no encontrado")
        if (!e.puedeComandar) return LoginResult.Error("${e.nombre} no tiene permiso de comandero/mesero")
        val ok = if (e.password.isBlank()) settings.permitirSinPassword
                 else e.password.equals(password.trim(), ignoreCase = true)
        if (!ok) return LoginResult.Error("Contraseña incorrecta")
        if (e.limitar) {
            val d = ahora.dayOfWeek.value - 1 // lunes = 0
            if (!e.dias[d]) return LoginResult.Error("Acceso no permitido hoy")
            val ini = runCatching { LocalTime.parse(e.horaIni) }.getOrNull()
            val fin = runCatching { LocalTime.parse(e.horaFin) }.getOrNull()
            val t = ahora.toLocalTime()
            if (ini != null && fin != null) {
                val dentro = if (ini <= fin) t in ini..fin else (t >= ini || t <= fin)
                if (!dentro) return LoginResult.Error("Fuera de horario (${e.horaIni}-${e.horaFin})")
            }
        }
        return LoginResult.Ok(e)
    }

    // ---------------------------------------------------------------- catálogo
    private var catCache: Pair<Long, List<Producto>>? = null

    fun catalogoStamp(): Long =
        store.lastModified(pathProducto) xor store.lastModified(pathPrecios) * 31 xor store.lastModified(pathCodigos) * 17

    /** Productos activos con precio de la escala configurada. Se recarga solo si cambió algún DBF. */
    fun productos(force: Boolean = false): List<Producto> {
        val stamp = catalogoStamp()
        catCache?.let { if (!force && it.first == stamp) return it.second }

        val precios = HashMap<String, Double>()
        for (r in table(pathPrecios)) {
            if (r.str("COD_ESCALA") != settings.escala) continue
            val p = r.num("ACTIVO").takeIf { it > 0 } ?: r.num("PRECIO")
            precios[r.str("COD_PROD")] = p
        }
        val codigos = HashMap<String, DbfRecord>()
        for (r in table(pathCodigos)) {
            val k = r.str("COD_PROD")
            val base = r.str("SIZE").let { it == "" || it == "00" } && r.str("ATRIB").let { it == "" || it == "00" }
            if (base || !codigos.containsKey(k)) codigos[k] = r
        }
        val lista = table(pathProducto).asSequence()
            .filter { !it.bool("DESACTIVAR") && !it.bool("BLOQUEADO") }
            .map { r ->
                val cod = r.str("COD_PROD")
                val c = codigos[cod]
                Producto(
                    codigo = cod, nombre = r.str("DES_PROD"), nombre2 = r.str("DES_PROD2"),
                    cantar = r.str("DES_CANTAR"), familia = r.str("COD_FAMILI"), depto = r.str("COD_DEPTO"),
                    unidad = r.str("UNIDAD"), imagen = r.str("IMAGEN"), costo = r.num("COSTO"),
                    precio = precios[cod] ?: 0.0, satCod = r.str("ID_SAT_COD"), satUni = r.str("ID_SAT_UNI"),
                    unidCfdi = r.str("UNID_CFDI"), plu = c?.raw("COD_PLU") ?: "", alterno = c?.str("ALTERNO") ?: "",
                    observar = r.str("OBSERVAR"),
                    touch = listOf("TOUCH_L1", "TOUCH_L2", "TOUCH_L3", "TOUCH_L4").map { r.str(it) }.filter { it.isNotBlank() },
                )
            }
            .filter { it.nombre.isNotBlank() }
            .sortedBy { it.nombre }
            .toList()
        catCache = stamp to lista
        return lista
    }

    /**
     * Nombres de departamentos / familias si existe su tabla en la carpeta de datos
     * (p.ej. DEPTOS.DBF con COD_DEPTO + DES_DEPTO). Si no existe, se muestran los códigos.
     */
    fun nombres(campoCod: String, candidatos: List<String>): Map<String, String> {
        for (nombre in candidatos) {
            val path = joinPath(settings.dataDir, nombre)
            if (!runCatching { store.exists(path) }.getOrDefault(false)) continue
            val (h, recs) = runCatching { DbfCodec.readAll(store.readAll(path)) }.getOrNull() ?: continue
            if (!h.has(campoCod)) continue
            val des = h.fields.firstOrNull { it.type == 'C' && it.name.startsWith("DES") }?.name ?: continue
            return recs.associate { it.str(campoCod) to it.str(des) }.filterValues { it.isNotBlank() }
        }
        return emptyMap()
    }

    fun nombresDeptos() = nombres("COD_DEPTO", listOf("DEPTOS.DBF", "DEPTO.DBF", "DEPARTAM.DBF", "PDEPTO.DBF"))
    fun nombresFamilias() = nombres("COD_FAMILI", listOf("FAMILIAS.DBF", "FAMILIA.DBF", "PFAMILIA.DBF"))

    /** Busca por código interno, PLU / código de barras o código alterno. */
    fun buscarCodigo(codigo: String): Producto? {
        val q = codigo.trim()
        return productos().firstOrNull { it.codigo == q || it.plu.trim().equals(q, true) || it.alterno.equals(q, true) }
    }

    // ---------------------------------------------------------------- cuentas abiertas
    fun cuentasStamp(): Long = store.lastModified(pathPendient)

    private fun toCuenta(r: DbfRecord) = Cuenta(
        index = r.index, archivo = r.str("FILE"), folio = r.str("FOL_CTA_P"), mesa = r.str("REF"),
        solicita = r.str("SOLICITA"), fecha = r.date("FECHA_AP"), hora = r.str("HORA_AP"),
        comensales = r.int("COMENSALES"), articulos = r.int("ARTS"), importe = r.num("IMPORTE_MN"),
        mesero = r.str("DES_VENDED").ifBlank { r.str("DES_CAJERO") }, codMesero = r.str("COD_VENDED"),
        cliente = r.str("DES_CTE"), observaciones = r.str("OBSERVAR"), pagado = r.bool("PAGADO"),
    )

    fun cuentas(): List<Cuenta> = table(pathPendient)
        .filter { !it.bool("PAGADO") && it.str("FILE").isNotBlank() }
        .map(::toCuenta)
        .sortedWith(compareBy({ it.fecha }, { it.hora }))

    /** Relee la cuenta por su archivo: el índice puede cambiar si el punto de venta empaqueta PENDIENT. */
    fun cuenta(archivo: String): Cuenta? =
        table(pathPendient).firstOrNull { it.str("FILE").equals(archivo, true) }?.let(::toCuenta)

    fun partidasStamp(c: Cuenta): Long = store.lastModified(pathFolio(c.archivo))

    fun partidas(c: Cuenta): List<Partida> {
        val p = pathFolio(c.archivo)
        if (!store.exists(p)) return emptyList()
        return table(p).map { r ->
            Partida(
                index = r.index, codigo = r.str("COD_PROD"), descripcion = r.str("DES_PROD"),
                cantidad = r.num("CANTIDAD"), precio = r.num("PRECIO"), importe = r.num("IMPORTE"),
                comentario = r.str("OBSERVAR"), hora = r.str("HORACAPTUR"), mesero = r.str("COD_VENDED"),
                impreso = r.bool("IMPRESO"),
            )
        }
    }

    // ---------------------------------------------------------------- escritura
    private fun plantillaFolio(): DbfHeader {
        // 1) cualquier folio existente en COMUNES (misma versión exacta de MRTienda)
        val existente = runCatching {
            store.list(settings.comunesDir).firstOrNull {
                !it.isDir && it.name.uppercase().matches(Regex("${settings.prefijoFolio}\\d{6}\\.DBF")) && it.size > 32
            }
        }.getOrNull()
        if (existente != null) {
            val bytes = store.readAll(joinPath(settings.comunesDir, existente.name))
            return DbfHeader.parse(bytes)
        }
        // 2) plantilla incluida en la app
        val t = folioTemplate() ?: error("No hay ningún folio en COMUNES para copiar su estructura")
        return DbfHeader.parse(t)
    }

    private fun nuevoNombreArchivo(): String {
        repeat(200) {
            val n = settings.prefijoFolio + String.format("%06d", Random.nextInt(1, 999_999))
            if (!store.exists(pathFolio(n))) return n
        }
        error("No se pudo generar un nombre de folio libre")
    }

    /** Abre una cuenta nueva (mesa) en PENDIENT.DBF y crea su archivo de folio vacío. */
    fun abrirCuenta(mesa: String, comensales: Int, mesero: Empleado, observaciones: String = ""): Cuenta {
        val archivo = nuevoNombreArchivo()
        writer.createEmpty(pathFolio(archivo), plantillaFolio())

        val now = LocalDateTime.now()
        val hoy = now.toLocalDate()
        val hora = now.format(hhmm)
        var folio = ""
        val idx = writer.appendComputed(pathPendient) { todos ->
            val sigFolio = (todos.maxOfOrNull { it.str("FOL_CTA_P").toLongOrNull() ?: 0L } ?: 0L) + 1
            val sigOrden = (todos.filter { !it.deleted }.maxOfOrNull { it.int("FOL_ORDEN") } ?: 0) + 1
            folio = String.format("%08d", sigFolio)
            mapOf(
            "PAGADO" to false, "FECHA_AP" to hoy, "HORA_AP" to hora, "FECHA" to hoy,
            "COD_ALMA" to settings.almacen, "FILE" to archivo,
            "FOL_CTA_P" to folio,
            "REF" to mesa.take(10), "HORA" to hora, "ARTS" to 0,
            "COD_CAJERO" to mesero.codigo, "DES_CAJERO" to mesero.nombre,
            "COD_VENDED" to mesero.codigo, "DES_VENDED" to mesero.nombre,
            "COD_ESCALA" to settings.escala, "COMENSALES" to comensales,
            "NUM_CONT" to "0000", "FECHA_ENT" to hoy, "HORA_ENT" to hora,
            "FOL_ORDEN" to sigOrden, "OBSERVAR" to observaciones,
            "IMPORTE_MN" to 0.0, "IMPORTE_DL" to 0.0, "IVA" to 0.0,
            )
        }
        return cuenta(archivo) ?: Cuenta(idx, archivo, folio, mesa, "", hoy, hora,
            comensales, 0, 0.0, mesero.nombre, mesero.codigo, "", observaciones, false)
    }

    /** Agrega productos al folio de la cuenta y actualiza los totales en PENDIENT. */
    fun agregarPartidas(c: Cuenta, items: List<NuevaPartida>, mesero: Empleado): Cuenta {
        val path = pathFolio(c.archivo)
        if (!store.exists(path)) writer.createEmpty(path, plantillaFolio())
        val hora = LocalTime.now().format(hhmm)
        for (it in items) {
            val p = it.producto
            writer.append(path, mapOf(
                "COD_ESCALA" to settings.escala, "COD_PROD" to p.codigo, "DES_PROD" to p.nombre,
                "DES_PROD2" to p.nombre2, "DES_CANTAR" to p.cantar, "HORACAPTUR" to hora,
                "IMAGEN" to p.imagen, "SIZE" to "00", "ATRIB" to "00",
                "COSTO" to p.costo, "PRECIO" to p.precio,
                "ID_SAT_COD" to p.satCod, "ID_SAT_UNI" to p.satUni, "UNID_CFDI" to p.unidCfdi,
                "CANTIDAD" to it.cantidad, "UNIDAD" to p.unidad,
                "IVA" to settings.ivaPct, "COD_IVA" to settings.codIva,
                "IMPORTE" to round2(it.cantidad * p.precio), "ULTIMO" to true, "IMPRESO" to false,
                "COD_FAMILI" to p.familia, "COD_DEPTO" to p.depto, "COD_PLU" to p.plu,
                "OBSERVAR" to it.comentario, "COD_VENDED" to mesero.codigo,
            ))
        }
        return recalcular(c)
    }

    /**
     * Cancela una partida (la marca como borrada). Si ya se envió a cocina solo un
     * administrador / capitán puede cancelarla.
     */
    fun cancelarPartida(c: Cuenta, partida: Partida, usuario: Empleado): Cuenta {
        if (partida.impreso && !(usuario.admin || usuario.capitan))
            error("La partida ya fue enviada a cocina; solo un capitán o administrador puede cancelarla")
        writer.delete(pathFolio(c.archivo), partida.index)
        return recalcular(c)
    }

    fun actualizarCuenta(c: Cuenta, mesa: String, comensales: Int, observaciones: String): Cuenta {
        val actual = cuenta(c.archivo) ?: error("La cuenta ya no existe (¿fue cobrada?)")
        writer.update(pathPendient, actual.index, mapOf("REF" to mesa.take(10), "COMENSALES" to comensales, "OBSERVAR" to observaciones))
        return cuenta(c.archivo)!!
    }

    /** Recalcula ARTS, IMPORTE e IVA de la cuenta a partir de su folio (precios con IVA incluido). */
    fun recalcular(c: Cuenta): Cuenta {
        val ps = partidas(c)
        val total = round2(ps.sumOf { it.importe })
        val iva = round2(ps.sumOf { it.importe - it.importe / (1 + settings.ivaPct / 100.0) })
        val arts = ps.sumOf { it.cantidad }.roundToInt()
        val actual = cuenta(c.archivo) ?: error("La cuenta ya no existe en PENDIENT (¿fue cobrada?)")
        if (actual.pagado) error("La cuenta ya fue pagada")
        writer.update(pathPendient, actual.index, mapOf(
            "ARTS" to arts, "IMPORTE_MN" to total, "IMPORTE_DL" to total, "IVA" to iva,
            "HORA" to LocalTime.now().format(hhmm), "YA_VISTA" to false,
        ))
        return cuenta(c.archivo)!!
    }

    private fun round2(d: Double) = Math.round(d * 100.0) / 100.0
}
