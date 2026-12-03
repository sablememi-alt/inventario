package com.inventario.dbf.data

import java.io.Closeable
import java.nio.charset.Charset
import java.util.Calendar

/** Acceso aleatorio mínimo, para usar igual un archivo local o uno compartido por SMB. */
interface RandomIO : Closeable {
    fun seek(pos: Long)
    fun read(b: ByteArray, off: Int, len: Int): Int
    fun write(b: ByteArray)
}

data class StockChange(
    val productKey: String,
    val description: String,
    val counted: Double,
    val previous: Double?,
    val newValue: Double?,
    val status: String,
    val ok: Boolean
)

data class CountLine(val productKey: String, val description: String, val qty: Double)

object StockWriter {

    /**
     * Aplica el conteo al archivo de existencias.
     * @param add true = sumar lo contado a la existencia; false = ajustar (reemplazar) por lo contado.
     * Todas las cantidades se validan antes de escribir el primer byte.
     */
    fun apply(
        io: RandomIO,
        encodingPreference: String,
        warehouseFieldName: String,
        productFieldName: String,
        qtyFieldName: String,
        warehouseKey: String,
        lines: List<CountLine>,
        add: Boolean,
        allowAppend: Boolean
    ): List<StockChange> {
        // Encabezado
        io.seek(0)
        val first = ByteArray(32)
        readFully(io, first)
        val headerLength = Dbf.u16(first, 8)
        val rest = ByteArray(headerLength - 32)
        readFully(io, rest)
        val header = Dbf.parseHeader(first + rest)
        val cs: Charset = Dbf.charset(header.languageDriver, encodingPreference)

        val whField = header.field(warehouseFieldName)
            ?: throw IllegalStateException("No existe el campo de almacén '$warehouseFieldName' en STOCK")
        val prField = header.field(productFieldName)
            ?: throw IllegalStateException("No existe el campo de producto '$productFieldName' en STOCK")
        val qtyField = header.field(qtyFieldName)
            ?: throw IllegalStateException("No existe el campo de existencia '$qtyFieldName' en STOCK")

        val whKey = Dbf.normalizeKey(warehouseKey)
        val wanted = lines.associateBy { Dbf.normalizeKey(it.productKey) }

        // Buscar los registros del almacén, leyendo por bloques
        data class Hit(val position: Long, val value: Double?)
        val hits = HashMap<String, Hit>()
        var whRaw: String? = null // clave del almacén tal como está escrita en STOCK
        val recLen = header.recordLength
        val perChunk = maxOf(1, 131072 / recLen)
        val buffer = ByteArray(perChunk * recLen)
        io.seek(headerLength.toLong())
        var index = 0
        outer@ while (index < header.recordCount) {
            val n = minOf(perChunk, header.recordCount - index)
            val got = readUpTo(io, buffer, n * recLen) / recLen
            if (got == 0) break
            for (j in 0 until got) {
                val base = j * recLen
                val flag = buffer[base]
                if (flag == 0x1A.toByte()) break@outer
                if (flag == '*'.code.toByte()) continue
                val whText = Dbf.text(buffer, whField, cs, base)
                if (Dbf.normalizeKey(whText) != whKey) continue
                if (whRaw == null) whRaw = String(buffer, base + whField.offset, whField.length, cs)
                val pk = Dbf.normalizeKey(Dbf.text(buffer, prField, cs, base))
                if (pk in wanted && pk !in hits) {
                    hits[pk] = Hit(headerLength.toLong() + (index + j).toLong() * recLen, Dbf.number(buffer, qtyField, cs, base))
                }
            }
            index += got
            if (got < n) break
        }

        // Preparar todo (validando) antes de escribir
        class Write(val position: Long, val bytes: ByteArray)
        val writes = ArrayList<Write>()
        val appends = ArrayList<ByteArray>()
        val changes = ArrayList<StockChange>()
        for ((key, line) in wanted) {
            val hit = hits[key]
            try {
                if (hit != null) {
                    val newValue = if (add) (hit.value ?: 0.0) + line.qty else line.qty
                    writes += Write(hit.position + qtyField.offset, Dbf.encodeNumber(qtyField, newValue))
                    changes += StockChange(line.productKey, line.description, line.qty, hit.value, newValue,
                        if (add) "Sumado" else "Ajustado", true)
                } else if (allowAppend) {
                    val rec = Dbf.blankRecord(header)
                    val wb = whRaw?.toByteArray(cs)?.takeIf { it.size == whField.length && whField.type == 'C' }
                        ?: Dbf.encodeValue(whField, warehouseKey, cs)
                    wb.copyInto(rec, whField.offset)
                    Dbf.encodeValue(prField, line.productKey, cs).copyInto(rec, prField.offset)
                    Dbf.encodeNumber(qtyField, line.qty).copyInto(rec, qtyField.offset)
                    appends += rec
                    changes += StockChange(line.productKey, line.description, line.qty, null, line.qty,
                        "Registro nuevo", true)
                } else {
                    changes += StockChange(line.productKey, line.description, line.qty, null, null,
                        "No existe en STOCK para este almacén (no aplicado)", false)
                }
            } catch (e: IllegalArgumentException) {
                changes += StockChange(line.productKey, line.description, line.qty, hit?.value, null,
                    e.message ?: "Error", false)
            }
        }

        if (writes.isEmpty() && appends.isEmpty()) return changes

        // Escribir cambios en registros existentes
        for (w in writes) {
            io.seek(w.position)
            io.write(w.bytes)
        }

        val headerBytes = first.copyOf()
        // Agregar registros nuevos al final y actualizar el total
        if (appends.isNotEmpty()) {
            var count = header.recordCount.toLong()
            io.seek(headerLength.toLong() + count * recLen)
            for (rec in appends) {
                io.write(rec)
                count++
            }
            io.write(byteArrayOf(0x1A))
            Dbf.putU32(headerBytes, 4, count)
        }
        // Fecha de última modificación
        val c = Calendar.getInstance()
        headerBytes[1] = (c.get(Calendar.YEAR) - 1900).toByte()
        headerBytes[2] = (c.get(Calendar.MONTH) + 1).toByte()
        headerBytes[3] = c.get(Calendar.DAY_OF_MONTH).toByte()
        io.seek(0)
        io.write(headerBytes.copyOf(8))

        return changes
    }

    private fun readFully(io: RandomIO, b: ByteArray) {
        if (readUpTo(io, b, b.size) < b.size) throw IllegalStateException("El archivo STOCK está incompleto o dañado")
    }

    private fun readUpTo(io: RandomIO, b: ByteArray, len: Int): Int {
        var n = 0
        while (n < len) {
            val r = io.read(b, n, len - n)
            if (r <= 0) break
            n += r
        }
        return n
    }
}
