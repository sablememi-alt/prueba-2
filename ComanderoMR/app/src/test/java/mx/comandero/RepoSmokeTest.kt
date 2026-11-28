package mx.comandero

import mx.comandero.data.*
import java.io.File

fun main(args: Array<String>) {
    val root = File(args[0])
    val repo = MrTiendaRepository(LocalFileStore(root), RepoSettings(dataDir = "MRTIENDA", comunesDir = "MRTIENDA\\COMUNES"))
    println("Faltantes: ${repo.faltantes()}")
    val emps = repo.empleados(); emps.forEach { println("EMP ${it.codigo} ${it.nombre} pwd='${it.password}' puedeComandar=${it.puedeComandar}") }
    println("login admin bien: ${repo.login("000001", "mrtienda")}")
    println("login admin mal: ${repo.login("000001", "x")}")
    println("login vendedor sin pwd: ${repo.login("000003", "")}")
    println("login repartidor: ${repo.login("000004", "")}")
    val prods = repo.productos(); println("Productos: ${prods.size}; con precio: ${prods.count { it.precio > 0 }}")
    prods.filter { it.nombre.contains("SCULA") }.take(2).forEach { println("  $it") }
    println("Buscar PLU 766623342650 -> ${repo.buscarCodigo("766623342650")?.nombre}")
    val cs = repo.cuentas(); println("Cuentas abiertas: ${cs.size}"); cs.take(3).forEach { println("  $it") }
    val c = cs.first { it.archivo == "PD045093" }
    repo.partidas(c).forEach { println("  PART $it") }
    val admin = emps.first()
    val nueva = repo.abrirCuenta("MESA 7", 4, admin, "junto a ventana")
    println("NUEVA: $nueva")
    val p1 = repo.buscarCodigo("000019")!!; val p2 = prods.first { it.precio > 100 }
    val c2 = repo.agregarPartidas(nueva, listOf(NuevaPartida(p1, 2.0, "sin cebolla"), NuevaPartida(p2, 1.0, "")), admin)
    println("TRAS AGREGAR: $c2")
    val parts = repo.partidas(c2); parts.forEach { println("  PART $it") }
    val c3 = repo.cancelarPartida(c2, parts[0], admin)
    println("TRAS CANCELAR: $c3")
    println("Cuentas abiertas ahora: ${repo.cuentas().size}")
}
