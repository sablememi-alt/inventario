package com.inventario.dbf

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.inventario.dbf.data.AppConfig
import com.inventario.dbf.data.Catalog
import com.inventario.dbf.data.CountItem
import com.inventario.dbf.data.DbfRole
import com.inventario.dbf.data.Product
import com.inventario.dbf.data.Repository
import com.inventario.dbf.data.StockChange
import com.inventario.dbf.data.Store
import com.inventario.dbf.data.Warehouse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { SETTINGS, WAREHOUSES, COUNT }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    var config by mutableStateOf(store.loadConfig()); private set
    var screen by mutableStateOf(if (config.missing().isEmpty()) Screen.WAREHOUSES else Screen.SETTINGS)

    var busy by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)

    var warehouses by mutableStateOf<List<Warehouse>>(emptyList()); private set
    var warehouse by mutableStateOf<Warehouse?>(null); private set
    private var catalog: Catalog? = null

    val counts = mutableStateListOf<CountItem>()
    /** Producto recién escaneado, esperando que se capture la cantidad. */
    var scanned by mutableStateOf<Pair<Product, String>?>(null); private set
    var results by mutableStateOf<List<StockChange>?>(null)
    var rescanPending by mutableStateOf(false)

    private val imageCache = LruCache<String, Bitmap>(30)

    private fun run(message: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = message
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                error = e.message ?: Repository.friendly(e)
            } finally {
                busy = null
            }
        }
    }

    // ---------- Configuración ----------

    fun saveConfig(c: AppConfig) {
        config = c
        store.saveConfig(c)
        warehouses = emptyList()
        catalog = null
        val missing = c.missing()
        if (missing.isEmpty()) {
            screen = Screen.WAREHOUSES
            toast = "Configuración guardada"
        } else {
            error = "Falta configurar:\n• " + missing.joinToString("\n• ")
        }
    }

    /** Conecta, lee los campos de los 5 archivos y propone la asignación automática. */
    fun readFields(draft: AppConfig, onDone: (AppConfig) -> Unit) = run("Conectando y leyendo archivos…") {
        val result = withContext(Dispatchers.IO) { Repository(draft).readFieldNames() }
        var cfg = draft
        val problems = ArrayList<String>()
        for ((role, r) in result) {
            r.onSuccess { fields ->
                val names = fields.map { it.name }
                cfg = cfg.copy(fieldLists = cfg.fieldLists + (role.name to names)).autoMap(role, names)
            }.onFailure { problems += (it.message ?: role.defaultFile) }
        }
        onDone(cfg)
        if (problems.isEmpty()) toast = "Se leyeron los 5 archivos. Revise los campos asignados y guarde."
        else error = "Algunos archivos no se pudieron leer:\n\n" + problems.joinToString("\n\n")
    }

    // ---------- Almacenes ----------

    fun loadWarehouses() = run("Leyendo almacenes…") {
        val list = withContext(Dispatchers.IO) { Repository(config).loadWarehouses() }
        warehouses = list
        if (list.isEmpty()) error = "No se encontraron almacenes en ${config.fileName(DbfRole.ALMACEN)}"
    }

    fun pendingCount(w: Warehouse): Int = store.loadPending(w.key).size

    fun selectWarehouse(w: Warehouse) = run("Cargando catálogo…") {
        val repo = Repository(config)
        val cat = withContext(Dispatchers.IO) { repo.loadCatalog(w) { msg -> busy = msg } }
        catalog = cat
        warehouse = w
        counts.clear()
        // Recupera un conteo que haya quedado pendiente, con la existencia actualizada
        counts.addAll(store.loadPending(w.key).map { it.copy(stock = cat.find(it.productKey)?.stock ?: it.stock) })
        screen = Screen.COUNT
        if (counts.isNotEmpty()) toast = "Se recuperó un conteo pendiente de ${counts.size} productos"
    }

    // ---------- Conteo ----------

    fun onCode(raw: String) {
        val code = raw.trim()
        if (code.isEmpty()) return
        val p = catalog?.find(code)
        if (p == null) {
            error = "Código no encontrado:\n$code"
            return
        }
        scanned = p to code
    }

    fun countedQty(p: Product): Double? = counts.firstOrNull { it.productKey == p.key }?.qty

    fun confirmScan(qty: Double) {
        val (p, code) = scanned ?: return
        scanned = null
        val i = counts.indexOfFirst { it.productKey == p.key }
        if (i >= 0) {
            val old = counts.removeAt(i)
            counts.add(0, old.copy(qty = old.qty + qty))
        } else {
            counts.add(0, CountItem(p.key, p.description, code, qty, p.stock))
        }
        persist()
        if (config.continuousScan) rescanPending = true
    }

    fun cancelScan() {
        scanned = null
    }

    fun setQty(item: CountItem, qty: Double) {
        val i = counts.indexOfFirst { it.productKey == item.productKey }
        if (i >= 0) counts[i] = item.copy(qty = qty)
        persist()
    }

    fun remove(item: CountItem) {
        counts.removeAll { it.productKey == item.productKey }
        persist()
    }

    fun clearCounts() {
        counts.clear()
        persist()
    }

    fun setContinuous(on: Boolean) {
        config = config.copy(continuousScan = on)
        store.saveConfig(config)
    }

    private fun persist() {
        warehouse?.let { store.savePending(it.key, counts.toList()) }
    }

    /** Aplica el conteo: add=true suma a la existencia, add=false la ajusta (reemplaza). */
    fun finish(add: Boolean) {
        val w = warehouse ?: return
        val items = counts.toList()
        run("Aplicando conteo…") {
            val changes = withContext(Dispatchers.IO) {
                Repository(config).applyCount(w, items, add) { msg -> busy = msg }
            }
            // Actualiza las existencias en memoria y quita lo que sí se aplicó
            val applied = changes.filter { it.ok }.map { it.productKey }.toSet()
            changes.filter { it.ok }.forEach { c -> catalog?.find(c.productKey)?.stock = c.newValue }
            counts.removeAll { it.productKey in applied }
            persist()
            results = changes
        }
    }

    fun productFor(item: CountItem): Product? = catalog?.find(item.productKey)

    suspend fun loadImage(p: Product): Bitmap? {
        imageCache.get(p.key)?.let { return it }
        val cfg = config
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Repository(cfg).loadImage(p) ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 600 && bounds.outHeight / (sample * 2) >= 600) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
        if (bmp != null) imageCache.put(p.key, bmp)
        return bmp
    }
}
