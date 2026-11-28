package mx.comandero.dbf

import java.nio.charset.Charset
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Lector / escritor mínimo de tablas dBase III (formato usado por MRTienda: versión 0x03,
 * campos C, N, L, D, página de códigos DOS 850).
 */
val DOS850: Charset = Charset.forName("IBM850")

data class DbfField(
    val name: String,
    val type: Char,
    val length: Int,
    val decimals: Int,
    /** Posición dentro del registro (el byte 0 es la marca de borrado). */
    val offset: Int,
)

class DbfHeader(
    val raw: ByteArray,
    val version: Int,
    val recordCount: Int,
    val headerLength: Int,
    val recordLength: Int,
    val fields: List<DbfField>,
) {
    private val byName = fields.associateBy { it.name }
    fun field(name: String): DbfField? = byName[name.uppercase()]
    fun has(name: String) = byName.containsKey(name.uppercase())

    /** Offset absoluto del registro con índice base 0. */
    fun recordOffset(index: Int): Long = headerLength.toLong() + index.toLong() * recordLength

    companion object {
        const val MIN = 32

        fun parse(bytes: ByteArray): DbfHeader {
            require(bytes.size >= MIN) { "Archivo DBF demasiado corto" }
            val version = bytes[0].toInt() and 0xFF
            val count = le32(bytes, 4)
            val hLen = le16(bytes, 8)
            val rLen = le16(bytes, 10)
            require(bytes.size >= hLen) { "Encabezado DBF incompleto" }
            val fields = mutableListOf<DbfField>()
            var pos = 32
            var off = 1
            while (pos + 32 <= hLen && bytes[pos] != 0x0D.toByte()) {
                var end = pos
                while (end < pos + 11 && bytes[end] != 0.toByte()) end++
                val name = String(bytes, pos, end - pos, Charsets.US_ASCII).trim().uppercase()
                val type = (bytes[pos + 11].toInt() and 0xFF).toChar()
                var len = bytes[pos + 16].toInt() and 0xFF
                var dec = bytes[pos + 17].toInt() and 0xFF
                // Convención Clipper: campos C de más de 255 usan el byte de decimales como byte alto.
                if (type == 'C' && dec > 0) { len += dec * 256; dec = 0 }
                fields += DbfField(name, type, len, dec, off)
                off += len
                pos += 32
            }
            require(off == rLen) { "Longitud de registro inconsistente ($off vs $rLen)" }
            return DbfHeader(bytes.copyOf(hLen), version, count, hLen, rLen, fields)
        }

        fun le32(b: ByteArray, o: Int) =
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

        fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

        /** Bytes 1..7 del encabezado: fecha de última actualización + número de registros. */
        fun stampAndCount(date: LocalDate, count: Int): ByteArray = byteArrayOf(
            (date.year - 1900).toByte(), date.monthValue.toByte(), date.dayOfMonth.toByte(),
            (count and 0xFF).toByte(), ((count shr 8) and 0xFF).toByte(),
            ((count shr 16) and 0xFF).toByte(), ((count shr 24) and 0xFF).toByte(),
        )
    }
}

/** Un registro leído. Los valores C conservan espacios a la izquierda (p.ej. COD_PLU). */
class DbfRecord(val index: Int, val deleted: Boolean, val values: Map<String, Any?>) {
    fun str(name: String): String = (values[name] as? String)?.trim() ?: ""
    fun raw(name: String): String = (values[name] as? String) ?: ""
    fun num(name: String): Double = (values[name] as? Double) ?: 0.0
    fun int(name: String): Int = num(name).toInt()
    fun bool(name: String): Boolean = (values[name] as? Boolean) ?: false
    fun date(name: String): LocalDate? = values[name] as? LocalDate
}

object DbfCodec {
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun decode(h: DbfHeader, rec: ByteArray, index: Int, charset: Charset = DOS850): DbfRecord {
        val deleted = rec[0] == '*'.code.toByte()
        val map = HashMap<String, Any?>(h.fields.size * 2)
        for (f in h.fields) {
            val s = String(rec, f.offset, f.length, charset)
            map[f.name] = when (f.type) {
                'C' -> s.trimEnd()
                'N', 'F' -> s.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                'L' -> s.trim().uppercase().let { it == "T" || it == "Y" || it == "S" }
                'D' -> s.trim().takeIf { it.length == 8 }?.let {
                    runCatching { LocalDate.parse(it, DATE) }.getOrNull()
                }
                else -> s
            }
        }
        return DbfRecord(index, deleted, map)
    }

    /** Lee todos los registros de una tabla completa ya descargada. */
    fun readAll(bytes: ByteArray, includeDeleted: Boolean = false, charset: Charset = DOS850): Pair<DbfHeader, List<DbfRecord>> {
        val h = DbfHeader.parse(bytes)
        val out = ArrayList<DbfRecord>(h.recordCount)
        // El contador del encabezado manda, pero nunca leemos más allá del archivo real.
        val available = ((bytes.size - h.headerLength) / h.recordLength).coerceAtLeast(0)
        val n = minOf(h.recordCount, available)
        for (i in 0 until n) {
            val start = h.headerLength + i * h.recordLength
            val rec = bytes.copyOfRange(start, start + h.recordLength)
            val r = decode(h, rec, i, charset)
            if (includeDeleted || !r.deleted) out += r
        }
        return h to out
    }

    /**
     * Codifica un registro. Si [base] se proporciona, se parte de él (actualización);
     * si no, los campos no indicados quedan en blanco, como hace APPEND BLANK en Clipper.
     */
    fun encode(h: DbfHeader, values: Map<String, Any?>, base: ByteArray? = null, charset: Charset = DOS850): ByteArray {
        val rec = base?.copyOf() ?: ByteArray(h.recordLength).also { b ->
            b[0] = ' '.code.toByte()
            for (f in h.fields) put(b, f, emptyValue(f), charset)
        }
        for ((k, v) in values) {
            val f = h.field(k) ?: continue // campos que no existen en esta versión se ignoran
            put(rec, f, format(f, v), charset)
        }
        return rec
    }

    /** Igual que APPEND BLANK de Clipper: todo en espacios (se lee como 0 / .F. / vacío). */
    @Suppress("UNUSED_PARAMETER")
    private fun emptyValue(f: DbfField): String = ""

    fun format(f: DbfField, v: Any?): String = when (f.type) {
        'C' -> (v?.toString() ?: "").let { if (it.length > f.length) it.substring(0, f.length) else it.padEnd(f.length) }
        'N', 'F' -> {
            val d = when (v) { is Number -> v.toDouble(); is String -> v.trim().toDoubleOrNull() ?: 0.0; else -> 0.0 }
            val s = if (f.decimals > 0) String.format(Locale.US, "%.${f.decimals}f", d) else Math.round(d).toString()
            if (s.length > f.length) "*".repeat(f.length) else s.padStart(f.length)
        }
        'L' -> when (v) { true -> "T"; false, null -> "F"; else -> if (v.toString().uppercase().startsWith("T")) "T" else "F" }
        'D' -> when (v) { is LocalDate -> v.format(DATE); null -> ""; else -> v.toString() }.padEnd(8).take(8)
        else -> (v?.toString() ?: "").padEnd(f.length).take(f.length)
    }

    private fun put(rec: ByteArray, f: DbfField, s: String, charset: Charset) {
        val bytes = s.toByteArray(charset)
        for (i in 0 until f.length) rec[f.offset + i] = if (i < bytes.size) bytes[i] else ' '.code.toByte()
    }
}
