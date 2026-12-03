package com.inventario.dbf.data

import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.roundToLong

/** Campo de un archivo DBF (dBase III/IV, Clipper, FoxPro, Visual FoxPro). */
data class DbfField(
    val name: String,
    val type: Char,
    val length: Int,
    val decimals: Int,
    /** Posición dentro del registro (el byte 0 es la marca de borrado). */
    val offset: Int
) {
    val description: String get() = "$name ($type $length${if (decimals > 0) ",$decimals" else ""})"
}

class DbfHeader(
    val version: Int,
    val recordCount: Int,
    val headerLength: Int,
    val recordLength: Int,
    val fields: List<DbfField>,
    val languageDriver: Int
) {
    fun field(name: String?): DbfField? =
        if (name.isNullOrBlank()) null else fields.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    val isVisualFoxPro: Boolean get() = version in 0x30..0x32
}

object Dbf {

    // ---------- Lectura de encabezado ----------

    fun readHeader(input: InputStream): DbfHeader {
        val first = ByteArray(32)
        readFully(input, first)
        val headerLength = u16(first, 8)
        if (headerLength < 33) throw IllegalStateException("El archivo no parece ser un DBF válido")
        val rest = ByteArray(headerLength - 32)
        readFully(input, rest)
        return parseHeader(first + rest)
    }

    fun parseHeader(h: ByteArray): DbfHeader {
        val version = h[0].toInt() and 0xFF
        val count = u32(h, 4).toInt()
        val headerLength = u16(h, 8)
        val recordLength = u16(h, 10)
        val ldid = h[29].toInt() and 0xFF

        data class Raw(val name: String, val type: Char, val len: Int, val dec: Int)
        val raws = ArrayList<Raw>()
        var p = 32
        while (p + 32 <= h.size && h[p] != 0x0D.toByte()) {
            var end = p
            while (end < p + 11 && h[end] != 0.toByte()) end++
            val name = String(h, p, end - p, Charsets.ISO_8859_1).trim()
            val type = (h[p + 11].toInt() and 0xFF).toChar().uppercaseChar()
            val len = h[p + 16].toInt() and 0xFF
            val dec = h[p + 17].toInt() and 0xFF
            raws += Raw(name, type, len, dec)
            p += 32
        }

        // Clipper permite campos de carácter > 255 usando el byte de decimales como byte alto.
        val standardSum = raws.sumOf { it.len } + 1
        val clipperSum = raws.sumOf { if (it.type == 'C') it.len + it.dec * 256 else it.len } + 1
        val useClipper = standardSum != recordLength && clipperSum == recordLength

        val fields = ArrayList<DbfField>()
        var offset = 1
        for (r in raws) {
            val len = if (useClipper && r.type == 'C') r.len + r.dec * 256 else r.len
            val dec = if (useClipper && r.type == 'C') 0 else r.dec
            fields += DbfField(r.name, r.type, len, dec, offset)
            offset += len
        }
        return DbfHeader(version, count, headerLength, recordLength, fields, ldid)
    }

    /** Recorre los registros no borrados. El arreglo [rec] se reutiliza: extraiga los valores dentro del bloque. */
    fun forEachRecord(input: InputStream, header: DbfHeader, action: (index: Int, rec: ByteArray) -> Unit) {
        val rec = ByteArray(header.recordLength)
        for (i in 0 until header.recordCount) {
            if (!readFullyOrEof(input, rec)) break
            if (rec[0] == 0x1A.toByte()) break
            if (rec[0] == '*'.code.toByte()) continue
            action(i, rec)
        }
    }

    // ---------- Codificación ----------

    val encodings = listOf(
        "AUTO" to "Automática (según el DBF)",
        "IBM850" to "DOS Latino (CP850)",
        "IBM437" to "DOS EE.UU. (CP437)",
        "windows-1252" to "Windows (CP1252)",
        "ISO-8859-1" to "ISO-8859-1",
        "UTF-8" to "UTF-8"
    )

    fun charset(languageDriver: Int, preference: String): Charset {
        val name = if (preference != "AUTO") preference else when (languageDriver) {
            0x01 -> "IBM437"
            0x02 -> "IBM850"
            0x03, 0x57, 0x58, 0x59 -> "windows-1252"
            0x64 -> "IBM852"
            0xC8 -> "windows-1250"
            0x00 -> "IBM850" // Sin especificar: típico de sistemas Clipper/DOS
            else -> "windows-1252"
        }
        return runCatching { Charset.forName(name) }
            .recoverCatching { Charset.forName("windows-1252") }
            .getOrDefault(Charsets.ISO_8859_1)
    }

    // ---------- Valores ----------

    fun text(rec: ByteArray, f: DbfField, cs: Charset, base: Int = 0): String {
        val o = base + f.offset
        return when {
            f.type == 'I' && f.length == 4 -> le(rec, o, 4).int.toString()
            f.type == 'Y' && f.length == 8 -> formatNumber(le(rec, o, 8).long / 10000.0)
            (f.type == 'B' || f.type == 'O') && f.length == 8 -> formatNumber(le(rec, o, 8).double)
            else -> String(rec, o, f.length, cs).trim()
        }
    }

    fun number(rec: ByteArray, f: DbfField, cs: Charset, base: Int = 0): Double? {
        val o = base + f.offset
        return when {
            f.type == 'I' && f.length == 4 -> le(rec, o, 4).int.toDouble()
            f.type == 'Y' && f.length == 8 -> le(rec, o, 8).long / 10000.0
            (f.type == 'B' || f.type == 'O') && f.length == 8 -> le(rec, o, 8).double
            else -> String(rec, o, f.length, cs).trim().replace(',', '.').toDoubleOrNull()
        }
    }

    /** Codifica un número para escribirlo en el campo; falla si no cabe. */
    fun encodeNumber(f: DbfField, v: Double): ByteArray = when {
        f.type == 'N' || f.type == 'F' -> {
            val s = if (f.decimals > 0) String.format(Locale.US, "%.${f.decimals}f", v)
            else v.roundToLong().toString()
            require(s.length <= f.length) {
                "El valor $s no cabe en el campo ${f.name} (longitud ${f.length})"
            }
            s.padStart(f.length, ' ').toByteArray(Charsets.US_ASCII)
        }
        f.type == 'I' && f.length == 4 ->
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.roundToLong().toInt()).array()
        f.type == 'Y' && f.length == 8 ->
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong((v * 10000).roundToLong()).array()
        (f.type == 'B' || f.type == 'O') && f.length == 8 ->
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array()
        else -> throw IllegalArgumentException(
            "El campo ${f.name} es de tipo '${f.type}', no se puede guardar una cantidad ahí"
        )
    }

    /** Codifica un valor de clave copiando el formato del campo (texto alineado a la izquierda, números a la derecha). */
    fun encodeValue(f: DbfField, value: String, cs: Charset): ByteArray {
        if (f.type in "NFIYBO") {
            val d = value.trim().replace(',', '.').toDoubleOrNull()
                ?: throw IllegalArgumentException("'$value' no es numérico para el campo ${f.name}")
            return encodeNumber(f, d)
        }
        val b = value.toByteArray(cs)
        return ByteArray(f.length) { if (it < b.size) b[it] else ' '.code.toByte() }
    }

    fun blankRecord(h: DbfHeader): ByteArray {
        val rec = ByteArray(h.recordLength) { ' '.code.toByte() }
        for (f in h.fields) {
            val binary = (f.type == 'I' && f.length == 4) ||
                (f.type in "YBOT" && f.length == 8) ||
                f.type == '0' ||
                (h.isVisualFoxPro && f.type in "MGWQ" && f.length == 4)
            if (binary) for (i in 0 until f.length) rec[f.offset + i] = 0
        }
        return rec
    }

    fun formatNumber(d: Double?): String = when {
        d == null -> "—"
        d == Math.floor(d) && !d.isInfinite() && kotlin.math.abs(d) < 1e15 -> d.toLong().toString()
        else -> String.format(Locale.US, "%.2f", d)
    }

    /** Normaliza claves para comparar: mayúsculas, sin espacios y sin ceros a la izquierda si es numérica. */
    fun normalizeKey(s: String): String {
        val t = s.trim().uppercase(Locale.ROOT)
        if (numericKey.matches(t)) {
            return t.substringBefore('.').trimStart('0').ifEmpty { "0" }
        }
        return t
    }

    private val numericKey = Regex("\\d+(\\.0*)?")

    // ---------- Utilidades binarias ----------

    fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    fun u32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    fun putU32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v shr (8 * i)) and 0xFF).toByte()
    }

    private fun le(b: ByteArray, o: Int, n: Int): ByteBuffer = ByteBuffer.wrap(b, o, n).order(ByteOrder.LITTLE_ENDIAN)

    fun readFully(input: InputStream, b: ByteArray) {
        if (!readFullyOrEof(input, b)) throw EOFException("Fin de archivo inesperado")
    }

    fun readFullyOrEof(input: InputStream, b: ByteArray): Boolean {
        var n = 0
        while (n < b.size) {
            val r = input.read(b, n, b.size - n)
            if (r < 0) return false
            n += r
        }
        return true
    }
}
