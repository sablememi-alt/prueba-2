package mx.comandero

import mx.comandero.data.*
import java.io.File

/** Ejecutar en 2+ procesos a la vez sobre la misma carpeta: ningún registro debe perderse. */
fun main(args: Array<String>) {
    val repo = MrTiendaRepository(LocalFileStore(File(args[0])), RepoSettings(dataDir = "MRTIENDA", comunesDir = "MRTIENDA\\COMUNES"))
    val emp = repo.empleados().first()
    val p = repo.productos().first { it.precio > 0 }
    repeat(25) { i ->
        val c = repo.abrirCuenta("${args[1]}-$i", 2, emp)
        repo.agregarPartidas(c, listOf(NuevaPartida(p, 1.0, "")), emp)
    }
    println("${args[1]} listo")
}
