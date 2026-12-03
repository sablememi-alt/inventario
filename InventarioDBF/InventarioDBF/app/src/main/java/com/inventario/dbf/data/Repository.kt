package com.inventario.dbf.data

import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import jcifs.smb.SmbRandomAccessFile
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties

data class Warehouse(val key: String, val name: String)

class Product(
    val key: String,
    val description: String,
    val image: String,
    var price: Double? = null,
    var stock: Double? = null
)

class Catalog(val products: Map<String, Product>, val barcodes: Map<String, String>) {
    /** Busca por código de barras y, si no, por clave del producto. */
    fun find(code: String): Product? {
        val n = Dbf.normalizeKey(code)
        barcodes[n]?.let { products[it] }?.let { return it }
        products[n]?.let { return it }
        // Algunos lectores agregan o quitan ceros iniciales a los EAN/UPC
        val stripped = n.trimStart('0')
        if (stripped != n && stripped.isNotEmpty()) {
            barcodes[stripped]?.let { products[it] }?.let { return it }
            products[stripped]?.let { return it }
        }
        return null
    }
}

/** Acceso a la carpeta compartida de Windows. */
object Smb {
    private var cachedKey: String? = null
    private var cached: CIFSContext? = null

    /** Convierte \\servidor\carpeta\sub o smb://servidor/carpeta/sub en una URL smb://. */
    fun folderUrl(path: String): String {
        var p = path.trim()
        p = if (p.startsWith("smb://", ignoreCase = true)) p.substring(6) else p.replace('\\', '/')
        p = p.trim('/')
        return "smb://$p/"
    }

    fun join(folder: String, name: String): String =
        folderUrl(folder) + name.trim().replace('\\', '/').trimStart('/')

    @Synchronized
    fun context(cfg: AppConfig): CIFSContext {
        val key = "${cfg.domain}|${cfg.user}|${cfg.password}"
        cached?.takeIf { cachedKey == key }?.let { return it }
        val props = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB1")
            setProperty("jcifs.smb.client.maxVersion", "SMB210")
            setProperty("jcifs.smb.client.responseTimeout", "30000")
            setProperty("jcifs.smb.client.soTimeout", "35000")
            setProperty("jcifs.smb.client.connTimeout", "10000")
            setProperty("jcifs.resolveOrder", "DNS,BCAST")
        }
        val base = BaseContext(PropertyConfiguration(props))
        val ctx = if (cfg.user.isBlank()) base.withAnonymousCredentials()
        else base.withCredentials(NtlmPasswordAuthenticator(cfg.domain.trim(), cfg.user.trim(), cfg.password))
        cached = ctx
        cachedKey = key
        return ctx
    }

    fun file(cfg: AppConfig, url: String): SmbFile = SmbFile(url, context(cfg))
}

private class SmbIO(private val raf: SmbRandomAccessFile) : RandomIO {
    override fun seek(pos: Long) = raf.seek(pos)
    override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
    override fun write(b: ByteArray) = raf.write(b)
    override fun close() = raf.close()
}

class Repository(private val cfg: AppConfig) {

    private fun url(role: DbfRole) = Smb.join(cfg.dataFolder, cfg.fileName(role))

    private fun <T> read(role: DbfRole, block: (DbfHeader, Charset, InputStream) -> T): T {
        try {
            Smb.file(cfg, url(role)).use { f ->
                BufferedInputStream(f.openInputStream(), 65536).use { ins ->
                    val h = Dbf.readHeader(ins)
                    return block(h, Dbf.charset(h.languageDriver, cfg.encoding), ins)
                }
            }
        } catch (e: Exception) {
            throw IllegalStateException("${cfg.fileName(role)}: ${friendly(e)}", e)
        }
    }

    private fun field(h: DbfHeader, role: DbfRole, key: String): DbfField? {
        val name = cfg.mapping(role, key)
        if (name.isBlank()) return null
        return h.field(name) ?: throw IllegalStateException(
            "El campo '$name' ya no existe en ${cfg.fileName(role)}. Revise la configuración."
        )
    }

    private fun required(h: DbfHeader, role: DbfRole, key: String): DbfField =
        field(h, role, key) ?: throw IllegalStateException(
            "Falta asignar '${role.fields.first { it.key == key }.label}' de ${role.label} en Configuración."
        )

    /** Lee los nombres de campo de cada archivo (para la pantalla de configuración). */
    fun readFieldNames(): Map<DbfRole, Result<List<DbfField>>> =
        DbfRole.entries.associateWith { role -> runCatching { read(role) { h, _, _ -> h.fields } } }

    fun loadWarehouses(): List<Warehouse> = read(DbfRole.ALMACEN) { h, cs, ins ->
        val k = required(h, DbfRole.ALMACEN, "clave")
        val n = field(h, DbfRole.ALMACEN, "nombre")
        val list = ArrayList<Warehouse>()
        Dbf.forEachRecord(ins, h) { _, rec ->
            val key = Dbf.text(rec, k, cs)
            if (key.isNotEmpty()) list += Warehouse(key, n?.let { Dbf.text(rec, it, cs) }.orEmpty())
        }
        list
    }

    fun loadCatalog(w: Warehouse, progress: (String) -> Unit): Catalog {
        val products = HashMap<String, Product>()
        progress("Leyendo productos…")
        read(DbfRole.PRODUCTOS) { h, cs, ins ->
            val k = required(h, DbfRole.PRODUCTOS, "clave")
            val d = field(h, DbfRole.PRODUCTOS, "descripcion")
            val img = field(h, DbfRole.PRODUCTOS, "imagen")
            Dbf.forEachRecord(ins, h) { _, rec ->
                val key = Dbf.text(rec, k, cs)
                if (key.isNotEmpty()) {
                    products.putIfAbsent(
                        Dbf.normalizeKey(key),
                        Product(key, d?.let { Dbf.text(rec, it, cs) }.orEmpty(), img?.let { Dbf.text(rec, it, cs) }.orEmpty())
                    )
                }
            }
        }

        progress("Leyendo códigos de barras…")
        val barcodes = HashMap<String, String>()
        read(DbfRole.CODIGOS) { h, cs, ins ->
            val c = required(h, DbfRole.CODIGOS, "codigo")
            val p = required(h, DbfRole.CODIGOS, "producto")
            Dbf.forEachRecord(ins, h) { _, rec ->
                val code = Dbf.text(rec, c, cs)
                if (code.isNotEmpty()) barcodes.putIfAbsent(Dbf.normalizeKey(code), Dbf.normalizeKey(Dbf.text(rec, p, cs)))
            }
        }

        progress("Leyendo precios…")
        read(DbfRole.PRECIOS) { h, cs, ins ->
            val p = required(h, DbfRole.PRECIOS, "producto")
            val pr = required(h, DbfRole.PRECIOS, "precio")
            Dbf.forEachRecord(ins, h) { _, rec ->
                val prod = products[Dbf.normalizeKey(Dbf.text(rec, p, cs))]
                if (prod != null && prod.price == null) prod.price = Dbf.number(rec, pr, cs)
            }
        }

        progress("Leyendo existencias de ${w.name.ifBlank { w.key }}…")
        val whKey = Dbf.normalizeKey(w.key)
        read(DbfRole.STOCK) { h, cs, ins ->
            val a = required(h, DbfRole.STOCK, "almacen")
            val p = required(h, DbfRole.STOCK, "producto")
            val e = required(h, DbfRole.STOCK, "existencia")
            Dbf.forEachRecord(ins, h) { _, rec ->
                if (Dbf.normalizeKey(Dbf.text(rec, a, cs)) == whKey) {
                    val prod = products[Dbf.normalizeKey(Dbf.text(rec, p, cs))]
                    if (prod != null && prod.stock == null) prod.stock = Dbf.number(rec, e, cs)
                }
            }
        }
        return Catalog(products, barcodes)
    }

    /** Escribe el conteo en STOCK. Hace respaldo y bitácora si están activados. */
    fun applyCount(w: Warehouse, items: List<CountItem>, add: Boolean, progress: (String) -> Unit): List<StockChange> {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val stockName = cfg.fileName(DbfRole.STOCK)
        try {
            if (cfg.backup) {
                progress("Respaldando $stockName…")
                val backupName = stockName.substringBeforeLast('.') + "_" + stamp + ".BAK"
                Smb.file(cfg, url(DbfRole.STOCK)).use { src ->
                    Smb.file(cfg, Smb.join(cfg.dataFolder, backupName)).use { dst ->
                        src.openInputStream().use { i -> dst.openOutputStream().use { o -> i.copyTo(o, 65536) } }
                    }
                }
            }

            progress("Actualizando existencias…")
            val lines = items.map { CountLine(it.productKey, it.description, it.qty) }
            val changes = Smb.file(cfg, url(DbfRole.STOCK)).use { f ->
                SmbIO(SmbRandomAccessFile(f, "rw")).use { io ->
                    StockWriter.apply(
                        io, cfg.encoding,
                        cfg.mapping(DbfRole.STOCK, "almacen"),
                        cfg.mapping(DbfRole.STOCK, "producto"),
                        cfg.mapping(DbfRole.STOCK, "existencia"),
                        w.key, lines, add, cfg.allowAppend
                    )
                }
            }

            if (cfg.writeLog) {
                runCatching {
                    progress("Guardando bitácora…")
                    val safeWh = w.key.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val name = "CONTEO_${safeWh}_$stamp.csv"
                    val csv = buildString {
                        append("almacen,clave,descripcion,codigo,contado,anterior,nuevo,modo,estado\r\n")
                        val byKey = items.associateBy { Dbf.normalizeKey(it.productKey) }
                        for (c in changes) {
                            val bc = byKey[Dbf.normalizeKey(c.productKey)]?.barcode.orEmpty()
                            append(listOf(w.key, c.productKey, c.description, bc,
                                Dbf.formatNumber(c.counted), c.previous?.let { Dbf.formatNumber(it) }.orEmpty(),
                                c.newValue?.let { Dbf.formatNumber(it) }.orEmpty(),
                                if (add) "SUMAR" else "AJUSTAR", c.status
                            ).joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" })
                            append("\r\n")
                        }
                    }
                    Smb.file(cfg, Smb.join(cfg.dataFolder, name)).use { f ->
                        f.openOutputStream().use { it.write(csv.toByteArray(Charset.forName("windows-1252"))) }
                    }
                }
            }
            return changes
        } catch (e: Exception) {
            throw IllegalStateException("No se pudo actualizar $stockName: ${friendly(e)}", e)
        }
    }

    /** Lee la imagen del producto desde la carpeta de imágenes. */
    fun loadImage(p: Product): ByteArray? {
        if (cfg.imageFolder.isBlank()) return null
        val exts = cfg.imageExtensions.split(',', ';', ' ').map { it.trim().trimStart('.') }.filter { it.isNotEmpty() }
        val fromField = p.image.substringAfterLast('\\').substringAfterLast('/').trim()
        val names = buildList {
            if (fromField.isNotEmpty()) {
                if (fromField.contains('.')) add(fromField) else exts.forEach { add("$fromField.$it") }
            }
            exts.forEach { add("${p.key.trim()}.$it") }
        }.distinct()
        for (n in names) {
            val bytes = runCatching {
                Smb.file(cfg, Smb.join(cfg.imageFolder, n)).use { f ->
                    if (f.exists()) f.openInputStream().use { it.readBytes() } else null
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        return null
    }

    companion object {
        fun friendly(e: Throwable): String {
            val msg = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" / ")
            return when {
                msg.contains("Logon failure", true) || msg.contains("STATUS_LOGON_FAILURE", true) ->
                    "usuario o contraseña incorrectos"
                msg.contains("cannot find the file", true) || msg.contains("OBJECT_NAME_NOT_FOUND", true) ||
                    msg.contains("OBJECT_PATH_NOT_FOUND", true) -> "no se encontró el archivo o la carpeta"
                msg.contains("BAD_NETWORK_NAME", true) -> "no existe la carpeta compartida (revise el nombre)"
                msg.contains("being used by another process", true) || msg.contains("SHARING_VIOLATION", true) ->
                    "el archivo está bloqueado por otro programa; ciérrelo e intente de nuevo"
                msg.contains("Access is denied", true) || msg.contains("ACCESS_DENIED", true) ->
                    "acceso denegado (revise permisos de la carpeta compartida)"
                msg.contains("Failed to connect", true) || msg.contains("timed out", true) || msg.contains("Unknown host", true) ->
                    "no se pudo conectar al servidor (revise la IP y que esté en la misma red)"
                else -> msg.ifBlank { e.javaClass.simpleName }
            }
        }
    }
}
