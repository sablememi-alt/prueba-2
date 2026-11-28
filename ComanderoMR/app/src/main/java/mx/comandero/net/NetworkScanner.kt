package mx.comandero.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

data class EquipoRed(val ip: String, val nombre: String)

/**
 * Busca en la red local (misma subred /24 que la tableta) equipos con el puerto 445 (SMB,
 * "compartir archivos de Windows") abierto.
 */
object NetworkScanner {

    fun ipLocal(): Inet4Address? = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }

    suspend fun escanear(
        timeoutMs: Int = 300,
        progreso: (Int) -> Unit = {},
    ): List<EquipoRed> = withContext(Dispatchers.IO) {
        val local = ipLocal() ?: return@withContext emptyList()
        val b = local.address
        val prefijo = "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}."
        val sem = Semaphore(48)
        var hechos = 0
        coroutineScope {
            (1..254).map { i ->
                async {
                    sem.withPermit {
                        val ip = prefijo + i
                        val abierto = runCatching {
                            Socket().use { s -> s.connect(InetSocketAddress(ip, 445), timeoutMs); true }
                        }.getOrDefault(false)
                        synchronized(this@NetworkScanner) { hechos++; progreso(hechos * 100 / 254) }
                        if (abierto) EquipoRed(ip, nombre(ip)) else null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun nombre(ip: String): String =
        withTimeoutOrNull(1500) {
            withContext(Dispatchers.IO) { runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull() }
        }?.takeIf { it != ip } ?: ip
}
