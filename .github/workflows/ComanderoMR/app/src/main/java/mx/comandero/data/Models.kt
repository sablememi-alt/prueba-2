package mx.comandero.data

import java.time.LocalDate

data class Empleado(
    val codigo: String,        // COD_EMPLEA
    val nombre: String,        // DES_EMPLEA
    val password: String,      // PASSWORD (texto plano en PAREA)
    val area: String,          // COD_AREA
    val admin: Boolean,        // ADMON
    val comandero: Boolean,    // COMANDERO
    val vendedor: Boolean,     // VENDEDOR (mesero)
    val cajero: Boolean,       // CAJERO
    val capitan: Boolean,      // CAPITAN
    val limitar: Boolean,      // LIMITAR: restringe días / horario
    val dias: BooleanArray,    // LUN..DOM
    val horaIni: String,
    val horaFin: String,
) {
    val puedeComandar get() = admin || comandero || vendedor || capitan || cajero
}

data class Producto(
    val codigo: String,        // COD_PROD
    val nombre: String,        // DES_PROD
    val nombre2: String,       // DES_PROD2
    val cantar: String,        // DES_CANTAR (texto corto para comanda)
    val familia: String,       // COD_FAMILI
    val depto: String,         // COD_DEPTO
    val unidad: String,
    val imagen: String,
    val costo: Double,
    val precio: Double,        // PRECIOS.ACTIVO (o PRECIO) de la escala configurada, IVA incluido
    val satCod: String,
    val satUni: String,
    val unidCfdi: String,
    val plu: String,           // CODIGOS.COD_PLU tal cual (con espacios a la izquierda)
    val alterno: String,
    val observar: String,
    val touch: List<String>,   // TOUCH_L1..L4: etiquetas de botón en pantallas táctiles
)

data class Cuenta(
    val index: Int,            // registro en PENDIENT.DBF (base 0)
    val archivo: String,       // FILE -> COMUNES\<FILE>.DBF
    val folio: String,         // FOL_CTA_P
    val mesa: String,          // REF
    val solicita: String,
    val fecha: LocalDate?,
    val hora: String,
    val comensales: Int,
    val articulos: Int,
    val importe: Double,
    val mesero: String,        // DES_VENDED
    val codMesero: String,
    val cliente: String,       // DES_CTE
    val observaciones: String,
    val pagado: Boolean,
)

data class Partida(
    val index: Int,            // registro dentro del folio (base 0)
    val codigo: String,
    val descripcion: String,
    val cantidad: Double,
    val precio: Double,
    val importe: Double,
    val comentario: String,    // OBSERVAR
    val hora: String,          // HORACAPTUR
    val mesero: String,        // COD_VENDED
    val impreso: Boolean,      // IMPRESO (ya enviado a cocina / comanda impresa)
)

data class NuevaPartida(val producto: Producto, val cantidad: Double, val comentario: String)
