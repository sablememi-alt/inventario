package com.inventario.dbf.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RoleField(val key: String, val label: String, val required: Boolean, val guesses: List<String>)

private val productGuesses = listOf("CVE_ART", "CVE_PROD", "CLAVE", "PRODUCTO", "ARTICULO", "CVEART", "CODIGO", "COD_PROD", "ID")

/** Los cinco archivos DBF y qué campos necesita la app de cada uno. */
enum class DbfRole(val label: String, val defaultFile: String, val fields: List<RoleField>) {
    ALMACEN(
        "Almacenes", "ALMACEN.DBF", listOf(
            RoleField("clave", "Clave del almacén", true, listOf("CVE_ALM", "ALMACEN", "NUM_ALM", "CLAVE", "ALM", "NUMERO", "CODIGO", "ID")),
            RoleField("nombre", "Nombre", false, listOf("NOMBRE", "DESCR", "DESCRIP", "DESCRIPCIO", "DESCRIPCION", "DESC"))
        )
    ),
    PRODUCTOS(
        "Productos", "PRODUCTOS.DBF", listOf(
            RoleField("clave", "Clave del producto", true, productGuesses),
            RoleField("descripcion", "Descripción", false, listOf("DESCR", "DESCRIP", "DESCRIPCIO", "DESCRIPCION", "NOMBRE", "DESC")),
            RoleField("imagen", "Archivo de imagen (opcional)", false, listOf("IMAGEN", "FOTO", "IMG", "ARCHIVO", "PICTURE"))
        )
    ),
    CODIGOS(
        "Códigos de barras", "CODIGOS.DBF", listOf(
            RoleField("codigo", "Código de barras", true, listOf("CODBARRAS", "COD_BARRAS", "CODIGO_BAR", "BARCODE", "CB", "EAN", "UPC", "CVE_ALT", "CODIGO")),
            RoleField("producto", "Clave del producto", true, productGuesses)
        )
    ),
    PRECIOS(
        "Precios", "PRECIOS.DBF", listOf(
            RoleField("producto", "Clave del producto", true, productGuesses),
            RoleField("precio", "Precio", true, listOf("PRECIO", "PRECIO1", "PRECIO_1", "PVENTA", "P_VENTA", "IMPORTE"))
        )
    ),
    STOCK(
        "Existencias", "STOCK.DBF", listOf(
            RoleField("almacen", "Clave del almacén", true, listOf("CVE_ALM", "ALMACEN", "NUM_ALM", "ALM")),
            RoleField("producto", "Clave del producto", true, productGuesses),
            RoleField("existencia", "Existencia (se modifica)", true, listOf("EXIST", "EXISTENCIA", "EXISTENCI", "STOCK", "CANTIDAD", "CANT", "INVENTARIO"))
        )
    );
}

data class AppConfig(
    val dataFolder: String = "",
    val imageFolder: String = "",
    val user: String = "",
    val password: String = "",
    val domain: String = "",
    val fileNames: Map<String, String> = emptyMap(),
    val mappings: Map<String, Map<String, String>> = emptyMap(),
    val fieldLists: Map<String, List<String>> = emptyMap(),
    val encoding: String = "AUTO",
    val imageExtensions: String = "jpg,jpeg,png,bmp,webp",
    val backup: Boolean = true,
    val allowAppend: Boolean = false,
    val writeLog: Boolean = true,
    val continuousScan: Boolean = false
) {
    fun fileName(r: DbfRole): String = fileNames[r.name]?.trim()?.takeIf { it.isNotEmpty() } ?: r.defaultFile
    fun mapping(r: DbfRole, key: String): String = mappings[r.name]?.get(key).orEmpty()
    fun fields(r: DbfRole): List<String> = fieldLists[r.name].orEmpty()

    fun withMapping(r: DbfRole, key: String, value: String): AppConfig =
        copy(mappings = mappings + (r.name to ((mappings[r.name] ?: emptyMap()) + (key to value))))

    fun withFileName(r: DbfRole, value: String): AppConfig = copy(fileNames = fileNames + (r.name to value))

    /** Lista de cosas que faltan configurar; vacía si está lista. */
    fun missing(): List<String> {
        val out = ArrayList<String>()
        if (dataFolder.isBlank()) out += "Carpeta de datos"
        for (r in DbfRole.entries) for (f in r.fields) {
            if (f.required && mapping(r, f.key).isBlank()) out += "${r.label}: ${f.label}"
        }
        return out
    }

    /** Asigna automáticamente los campos que aún no estén asignados, según nombres comunes. */
    fun autoMap(r: DbfRole, available: List<String>): AppConfig {
        var cfg = this
        val used = r.fields.map { mapping(r, it.key) }.filter { it.isNotBlank() }.toMutableSet()
        for (f in r.fields) {
            val current = mapping(r, f.key)
            if (current.isNotBlank() && available.any { it.equals(current, true) }) continue
            val pick = f.guesses.firstNotNullOfOrNull { g ->
                available.firstOrNull { it.equals(g, true) && it !in used }
            } ?: f.guesses.firstNotNullOfOrNull { g ->
                available.firstOrNull { it.contains(g, true) && it !in used }
            }
            if (pick != null) {
                used += pick
                cfg = cfg.withMapping(r, f.key, pick)
            } else if (current.isNotBlank()) {
                cfg = cfg.withMapping(r, f.key, "")
            }
        }
        return cfg
    }

    fun toJson(): String = JSONObject().apply {
        put("dataFolder", dataFolder); put("imageFolder", imageFolder)
        put("user", user); put("password", password); put("domain", domain)
        put("fileNames", JSONObject(fileNames))
        put("mappings", JSONObject().apply { mappings.forEach { (k, v) -> put(k, JSONObject(v)) } })
        put("fieldLists", JSONObject().apply { fieldLists.forEach { (k, v) -> put(k, JSONArray(v)) } })
        put("encoding", encoding); put("imageExtensions", imageExtensions)
        put("backup", backup); put("allowAppend", allowAppend); put("writeLog", writeLog)
        put("continuousScan", continuousScan)
    }.toString()

    companion object {
        fun fromJson(s: String?): AppConfig {
            if (s.isNullOrBlank()) return AppConfig()
            return runCatching {
                val o = JSONObject(s)
                fun obj(name: String) = o.optJSONObject(name) ?: JSONObject()
                fun strMap(j: JSONObject) = j.keys().asSequence().associateWith { j.optString(it) }
                val d = AppConfig()
                AppConfig(
                    dataFolder = o.optString("dataFolder"),
                    imageFolder = o.optString("imageFolder"),
                    user = o.optString("user"),
                    password = o.optString("password"),
                    domain = o.optString("domain"),
                    fileNames = strMap(obj("fileNames")),
                    mappings = obj("mappings").let { m -> m.keys().asSequence().associateWith { strMap(m.getJSONObject(it)) } },
                    fieldLists = obj("fieldLists").let { m ->
                        m.keys().asSequence().associateWith { k ->
                            val a = m.getJSONArray(k); List(a.length()) { a.getString(it) }
                        }
                    },
                    encoding = o.optString("encoding", d.encoding),
                    imageExtensions = o.optString("imageExtensions", d.imageExtensions),
                    backup = o.optBoolean("backup", d.backup),
                    allowAppend = o.optBoolean("allowAppend", d.allowAppend),
                    writeLog = o.optBoolean("writeLog", d.writeLog),
                    continuousScan = o.optBoolean("continuousScan", d.continuousScan)
                )
            }.getOrDefault(AppConfig())
        }
    }
}

data class CountItem(
    val productKey: String,
    val description: String,
    val barcode: String,
    val qty: Double,
    val stock: Double?
)

/** Guarda configuración y conteos pendientes en el teléfono. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("inventario", Context.MODE_PRIVATE)

    fun loadConfig(): AppConfig = AppConfig.fromJson(prefs.getString("config", null))
    fun saveConfig(c: AppConfig) = prefs.edit().putString("config", c.toJson()).apply()

    private fun pendingKey(warehouse: String) = "pending_" + Dbf.normalizeKey(warehouse)

    fun loadPending(warehouse: String): List<CountItem> = runCatching {
        val a = JSONArray(prefs.getString(pendingKey(warehouse), "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            CountItem(
                o.getString("k"), o.optString("d"), o.optString("b"), o.getDouble("q"),
                if (o.has("s")) o.getDouble("s") else null
            )
        }
    }.getOrDefault(emptyList())

    fun savePending(warehouse: String, items: List<CountItem>) {
        val a = JSONArray()
        items.forEach { i ->
            a.put(JSONObject().apply {
                put("k", i.productKey); put("d", i.description); put("b", i.barcode); put("q", i.qty)
                i.stock?.let { put("s", it) }
            })
        }
        prefs.edit().putString(pendingKey(warehouse), a.toString()).apply()
    }
}
