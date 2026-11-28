package mx.comandero

import android.content.Context
import mx.comandero.data.RepoSettings
import mx.comandero.dbf.LockScheme
import mx.comandero.net.SmbCredenciales

/** Configuración de conexión y operación, guardada en la tableta. */
data class AppConfig(
    val host: String = "",
    val usuario: String = "",
    val password: String = "",
    val dominio: String = "",
    val compartido: String = "",
    val carpetaDatos: String = "",          // donde están PAREA / PRODUCTO / PRECIOS / CODIGOS
    val carpetaComunes: String = "",        // COMUNES (PENDIENT + folios)
    val carpetaImagenes: String = "",       // opcional: imágenes de productos (campo IMAGEN)
    val escala: String = "01",
    val almacen: String = "001",
    val ivaPct: Double = 16.0,
    val codIva: String = "02",
    val bloqueo: LockScheme = LockScheme.CLIPPER,
    val refrescoSeg: Int = 5,
    val pinConfig: String = "1234",
    val permitirSinPassword: Boolean = true,
) {
    val completa get() = host.isNotBlank() && compartido.isNotBlank() && carpetaComunes.isNotBlank()

    fun credenciales() = SmbCredenciales(host.trim(), usuario.trim(), password, dominio.trim())

    fun repoSettings() = RepoSettings(
        dataDir = carpetaDatos, comunesDir = carpetaComunes, escala = escala, almacen = almacen,
        ivaPct = ivaPct, codIva = codIva, lockScheme = bloqueo, permitirSinPassword = permitirSinPassword,
    )

    fun guardar(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("host", host).putString("usuario", usuario).putString("password", password)
            .putString("dominio", dominio).putString("compartido", compartido)
            .putString("carpetaDatos", carpetaDatos).putString("carpetaComunes", carpetaComunes)
            .putString("carpetaImagenes", carpetaImagenes).putString("escala", escala)
            .putString("almacen", almacen).putFloat("ivaPct", ivaPct.toFloat()).putString("codIva", codIva)
            .putString("bloqueo", bloqueo.name).putInt("refrescoSeg", refrescoSeg)
            .putString("pinConfig", pinConfig).putBoolean("permitirSinPassword", permitirSinPassword)
            .apply()
    }

    companion object {
        private const val PREFS = "config"

        fun cargar(ctx: Context): AppConfig {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = AppConfig()
            return AppConfig(
                host = p.getString("host", d.host)!!, usuario = p.getString("usuario", d.usuario)!!,
                password = p.getString("password", d.password)!!, dominio = p.getString("dominio", d.dominio)!!,
                compartido = p.getString("compartido", d.compartido)!!,
                carpetaDatos = p.getString("carpetaDatos", d.carpetaDatos)!!,
                carpetaComunes = p.getString("carpetaComunes", d.carpetaComunes)!!,
                carpetaImagenes = p.getString("carpetaImagenes", d.carpetaImagenes)!!,
                escala = p.getString("escala", d.escala)!!, almacen = p.getString("almacen", d.almacen)!!,
                ivaPct = p.getFloat("ivaPct", d.ivaPct.toFloat()).toDouble(), codIva = p.getString("codIva", d.codIva)!!,
                bloqueo = runCatching { LockScheme.valueOf(p.getString("bloqueo", d.bloqueo.name)!!) }.getOrDefault(d.bloqueo),
                refrescoSeg = p.getInt("refrescoSeg", d.refrescoSeg), pinConfig = p.getString("pinConfig", d.pinConfig)!!,
                permitirSinPassword = p.getBoolean("permitirSinPassword", d.permitirSinPassword),
            )
        }
    }
}
