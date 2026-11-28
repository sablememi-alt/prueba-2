package mx.comandero

import android.app.Application
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mx.comandero.data.Cuenta
import mx.comandero.data.Empleado
import mx.comandero.data.MrTiendaRepository
import mx.comandero.data.NuevaPartida
import mx.comandero.data.Partida
import mx.comandero.data.Producto
import mx.comandero.dbf.joinPath
import mx.comandero.net.EquipoRed
import mx.comandero.net.NetworkScanner
import mx.comandero.net.SmbFileStore

enum class Pantalla { CONFIG, LOGIN, MESAS, CUENTA }

data class UiState(
    val pantalla: Pantalla = Pantalla.LOGIN,
    val cargando: Boolean = false,
    val mensaje: String? = null,
    val conectado: Boolean = false,
    val empleados: List<Empleado> = emptyList(),
    val usuario: Empleado? = null,
    val cuentas: List<Cuenta> = emptyList(),
    val cuenta: Cuenta? = null,
    val partidas: List<Partida> = emptyList(),
    val pendientes: List<NuevaPartida> = emptyList(),   // capturadas, aún no enviadas
    val productos: List<Producto> = emptyList(),
    val deptos: Map<String, String> = emptyMap(),
    val ultimaActualizacion: Long = 0,
)

data class AsistenteRed(
    val escaneando: Boolean = false,
    val progreso: Int = 0,
    val equipos: List<EquipoRed> = emptyList(),
    val compartidos: List<String> = emptyList(),
    val carpetas: List<String> = emptyList(),           // carpetas con PRODUCTO.DBF + PAREA.DBF
    val explorador: List<Pair<String, Boolean>> = emptyList(), // (nombre, esCarpeta) de la carpeta actual
    val rutaExplorador: String = "",
    val resultadoPrueba: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _config = MutableStateFlow(AppConfig.cargar(app))
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private val _red = MutableStateFlow(AsistenteRed())
    val red: StateFlow<AsistenteRed> = _red.asStateFlow()

    private var store: SmbFileStore? = null
    private var repo: MrTiendaRepository? = null
    private var sondeo: Job? = null
    private var stampCuentas = 0L
    private var stampPartidas = 0L
    private val imagenes = LruCache<String, ImageBitmap>(60)

    init {
        if (_config.value.completa) conectar() else _ui.update { it.copy(pantalla = Pantalla.CONFIG) }
    }

    // ------------------------------------------------------------------ utilidades
    private fun msg(t: String?) = _ui.update { it.copy(mensaje = t) }
    fun limpiarMensaje() = msg(null)

    private fun tarea(bloque: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(cargando = true) }
        try { bloque() } catch (e: Throwable) { msg(SmbFileStore.mensaje(e)) }
        finally { _ui.update { it.copy(cargando = false) } }
    }

    private suspend fun <T> io(b: (MrTiendaRepository) -> T): T = withContext(Dispatchers.IO) {
        b(repo ?: error("Sin conexión. Revisa la configuración."))
    }

    // ------------------------------------------------------------------ conexión
    fun conectar() = tarea {
        val c = _config.value
        withContext(Dispatchers.IO) {
            store?.close()
            val s = SmbFileStore(c.credenciales(), c.compartido.trim())
            store = s
            repo = MrTiendaRepository(s, c.repoSettings()) {
                getApplication<Application>().assets.open("folio_template.dbf").use { it.readBytes() }
            }
        }
        val faltan = io { it.faltantes() }
        if (faltan.isNotEmpty()) error("Faltan archivos: ${faltan.joinToString()}")
        val emps = io { it.empleados() }.filter { it.puedeComandar }
        _ui.update { it.copy(conectado = true, empleados = emps, pantalla = if (it.usuario == null) Pantalla.LOGIN else it.pantalla) }
        // El catálogo se carga en segundo plano
        viewModelScope.launch {
            runCatching {
                val p = io { it.productos() }
                val d = io { it.nombresDeptos() }
                _ui.update { it.copy(productos = p, deptos = d) }
            }.onFailure { msg("Catálogo: ${SmbFileStore.mensaje(it)}") }
        }
    }

    // ------------------------------------------------------------------ sesión
    fun login(emp: Empleado, password: String) = tarea {
        when (val r = io { it.login(emp.codigo, password) }) {
            is MrTiendaRepository.LoginResult.Ok -> {
                _ui.update { it.copy(usuario = r.empleado, pantalla = Pantalla.MESAS) }
                cargarCuentas(); iniciarSondeo()
            }
            is MrTiendaRepository.LoginResult.Error -> msg(r.mensaje)
        }
    }

    fun cerrarSesion() {
        sondeo?.cancel()
        _ui.update { it.copy(usuario = null, cuenta = null, pendientes = emptyList(), pantalla = Pantalla.LOGIN) }
    }

    // ------------------------------------------------------------------ "tiempo real"
    /** Revisa cada N segundos si PENDIENT o el folio abierto cambiaron en la PC y recarga. */
    private fun iniciarSondeo() {
        sondeo?.cancel()
        sondeo = viewModelScope.launch {
            while (isActive) {
                delay(_config.value.refrescoSeg.coerceIn(2, 60) * 1000L)
                runCatching {
                    val st = io { it.cuentasStamp() }
                    if (st != stampCuentas) cargarCuentas()
                    val c = _ui.value.cuenta
                    if (_ui.value.pantalla == Pantalla.CUENTA && c != null) {
                        val sp = io { it.partidasStamp(c) }
                        if (sp != stampPartidas) cargarPartidas(c)
                    }
                    // Catálogo: si cambian precios en la PC se recargan solos
                    val p = io { it.productos() }
                    if (p !== _ui.value.productos) _ui.update { it.copy(productos = p) }
                }
            }
        }
    }

    private suspend fun cargarCuentas() {
        stampCuentas = io { it.cuentasStamp() }
        val cs = io { it.cuentas() }
        _ui.update { s ->
            // Si la cuenta abierta fue cobrada en la PC, se avisa y se vuelve a mesas
            val abierta = s.cuenta?.let { a -> cs.firstOrNull { it.archivo == a.archivo } }
            if (s.cuenta != null && abierta == null && s.pantalla == Pantalla.CUENTA)
                s.copy(cuentas = cs, cuenta = null, pantalla = Pantalla.MESAS, mensaje = "La cuenta ${s.cuenta.mesa} fue cerrada en caja",
                    ultimaActualizacion = System.currentTimeMillis())
            else s.copy(cuentas = cs, cuenta = abierta ?: s.cuenta, ultimaActualizacion = System.currentTimeMillis())
        }
    }

    fun refrescar() = tarea { cargarCuentas(); _ui.value.cuenta?.let { cargarPartidas(it) } }

    private suspend fun cargarPartidas(c: Cuenta) {
        stampPartidas = io { it.partidasStamp(c) }
        val ps = io { it.partidas(c) }
        _ui.update { it.copy(partidas = ps) }
    }

    // ------------------------------------------------------------------ cuentas / mesas
    fun abrirCuenta(c: Cuenta) = tarea {
        _ui.update { it.copy(cuenta = c, pendientes = emptyList(), partidas = emptyList(), pantalla = Pantalla.CUENTA) }
        cargarPartidas(c)
    }

    fun nuevaCuenta(mesa: String, comensales: Int, obs: String) = tarea {
        val u = _ui.value.usuario ?: return@tarea
        val ya = _ui.value.cuentas.firstOrNull { it.mesa.equals(mesa.trim(), true) }
        if (ya != null) { msg("La mesa ${ya.mesa} ya tiene cuenta abierta"); abrirCuenta(ya); return@tarea }
        val c = io { it.abrirCuenta(mesa.trim(), comensales, u, obs) }
        cargarCuentas()
        _ui.update { it.copy(cuenta = c, partidas = emptyList(), pendientes = emptyList(), pantalla = Pantalla.CUENTA) }
    }

    fun editarCuenta(mesa: String, comensales: Int, obs: String) = tarea {
        val c = _ui.value.cuenta ?: return@tarea
        val n = io { it.actualizarCuenta(c, mesa, comensales, obs) }
        _ui.update { it.copy(cuenta = n) }
        cargarCuentas()
    }

    fun volverAMesas() {
        if (_ui.value.pendientes.isNotEmpty()) { msg("Tienes productos sin enviar. Envíalos o descártalos."); return }
        _ui.update { it.copy(cuenta = null, pantalla = Pantalla.MESAS) }
        refrescar()
    }

    fun descartarPendientes() = _ui.update { it.copy(pendientes = emptyList()) }

    // ------------------------------------------------------------------ captura
    fun agregar(p: Producto, cantidad: Double = 1.0, comentario: String = "") = _ui.update { s ->
        val idx = s.pendientes.indexOfFirst { it.producto.codigo == p.codigo && it.comentario == comentario }
        val lista = if (idx >= 0 && comentario.isBlank()) s.pendientes.toMutableList().also {
            it[idx] = it[idx].copy(cantidad = it[idx].cantidad + cantidad)
        } else s.pendientes + NuevaPartida(p, cantidad, comentario)
        s.copy(pendientes = lista)
    }

    fun cambiarPendiente(i: Int, cantidad: Double, comentario: String) = _ui.update { s ->
        val l = s.pendientes.toMutableList()
        if (cantidad <= 0) l.removeAt(i) else l[i] = l[i].copy(cantidad = cantidad, comentario = comentario)
        s.copy(pendientes = l)
    }

    fun buscarCodigo(codigo: String) = tarea {
        val p = io { it.buscarCodigo(codigo) }
        if (p == null) msg("Código $codigo no encontrado") else agregar(p)
    }

    /** "Enviar": escribe las partidas en el folio de la cuenta y actualiza PENDIENT. */
    fun enviar() = tarea {
        val s = _ui.value
        val c = s.cuenta ?: return@tarea
        val u = s.usuario ?: return@tarea
        if (s.pendientes.isEmpty()) return@tarea
        val n = io { it.agregarPartidas(c, s.pendientes, u) }
        _ui.update { it.copy(cuenta = n, pendientes = emptyList(), mensaje = "Comanda enviada (${s.pendientes.size} productos)") }
        cargarPartidas(n); cargarCuentas()
    }

    fun cancelarPartida(p: Partida) = tarea {
        val c = _ui.value.cuenta ?: return@tarea
        val u = _ui.value.usuario ?: return@tarea
        val n = io { it.cancelarPartida(c, p, u) }
        _ui.update { it.copy(cuenta = n) }
        cargarPartidas(n); cargarCuentas()
    }

    // ------------------------------------------------------------------ imágenes
    suspend fun imagen(nombre: String): ImageBitmap? {
        val dir = _config.value.carpetaImagenes
        if (nombre.isBlank() || dir.isBlank()) return null
        imagenes.get(nombre)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = store!!.readAll(joinPath(dir, nombre))
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
            }.getOrNull()?.also { imagenes.put(nombre, it) }
        }
    }

    // ------------------------------------------------------------------ configuración
    fun irAConfig(pin: String): Boolean {
        if (pin != _config.value.pinConfig) { msg("PIN incorrecto"); return false }
        sondeo?.cancel()
        _ui.update { it.copy(pantalla = Pantalla.CONFIG) }
        return true
    }

    fun actualizarConfig(c: AppConfig) { _config.value = c }

    fun guardarConfig() {
        val c = _config.value
        c.guardar(getApplication())
        _ui.update { it.copy(usuario = null, pantalla = Pantalla.LOGIN) }
        conectar()
    }

    fun salirConfig() {
        if (_config.value.completa) { _config.value = AppConfig.cargar(getApplication()); _ui.update { it.copy(pantalla = Pantalla.LOGIN) } }
    }

    fun escanearRed() = viewModelScope.launch {
        _red.update { it.copy(escaneando = true, progreso = 0, equipos = emptyList()) }
        val eq = runCatching { NetworkScanner.escanear { p -> _red.update { it.copy(progreso = p) } } }.getOrDefault(emptyList())
        _red.update { it.copy(escaneando = false, equipos = eq) }
        if (eq.isEmpty()) msg("No se encontraron equipos con carpetas compartidas. ¿La tableta está en el mismo Wi-Fi?")
    }

    fun listarCompartidos() = tarea {
        val c = _config.value
        val l = withContext(Dispatchers.IO) { SmbFileStore.listarCompartidos(c.credenciales()) }
        _red.update { it.copy(compartidos = l) }
        if (l.isEmpty()) msg("El equipo no tiene carpetas compartidas visibles")
    }

    /** Recorre la carpeta compartida buscando PRODUCTO.DBF y PAREA.DBF y propone las rutas. */
    fun buscarArchivos() = tarea {
        val c = _config.value
        val encontradas = withContext(Dispatchers.IO) {
            SmbFileStore(c.credenciales(), c.compartido.trim()).use { it.buscarCarpetasMrTienda() }
        }
        _red.update { it.copy(carpetas = encontradas) }
        if (encontradas.isEmpty()) msg("No se encontró PRODUCTO.DBF + PAREA.DBF en \\\\${c.host}\\${c.compartido}")
        else if (encontradas.size == 1) elegirCarpetaDatos(encontradas.first())
    }

    fun elegirCarpetaDatos(dir: String) = tarea {
        val c = _config.value
        // COMUNES suele estar dentro de la carpeta de datos
        val comunes = withContext(Dispatchers.IO) {
            SmbFileStore(c.credenciales(), c.compartido.trim()).use { s ->
                s.list(dir).firstOrNull { it.isDir && it.name.equals("COMUNES", true) }?.let { joinPath(dir, it.name) }
            }
        }
        _config.update { it.copy(carpetaDatos = dir, carpetaComunes = comunes ?: it.carpetaComunes) }
        if (comunes == null) msg("No encontré la subcarpeta COMUNES; selecciónala manualmente")
    }

    fun explorar(ruta: String) = tarea {
        val c = _config.value
        val items = withContext(Dispatchers.IO) {
            SmbFileStore(c.credenciales(), c.compartido.trim()).use { s -> s.list(ruta) }
        }.sortedWith(compareBy({ !it.isDir }, { it.name.uppercase() })).map { it.name to it.isDir }
        _red.update { it.copy(explorador = items, rutaExplorador = ruta) }
    }

    fun probarConexion() = tarea {
        val c = _config.value
        val r = withContext(Dispatchers.IO) {
            SmbFileStore(c.credenciales(), c.compartido.trim()).use { s ->
                val repo = MrTiendaRepository(s, c.repoSettings())
                val f = repo.faltantes()
                if (f.isNotEmpty()) "Faltan: ${f.joinToString()}"
                else "OK: ${repo.empleados().size} usuarios, ${repo.productos().size} productos, ${repo.cuentas().size} cuentas abiertas"
            }
        }
        _red.update { it.copy(resultadoPrueba = r) }
    }

    override fun onCleared() { sondeo?.cancel(); runCatching { store?.close() } }
}
