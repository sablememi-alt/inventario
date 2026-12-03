package com.inventario.dbf.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.inventario.dbf.AppViewModel
import com.inventario.dbf.Screen
import com.inventario.dbf.data.CountItem
import com.inventario.dbf.data.Dbf
import com.inventario.dbf.data.Product
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay

private fun fmt(d: Double?) = Dbf.formatNumber(d)
private fun parseQty(s: String): Double? = s.trim().replace(',', '.').let { if (it.isEmpty()) null else it.toDoubleOrNull() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountScreen(vm: AppViewModel) {
    val w = vm.warehouse ?: return
    val scanner = rememberLauncherForActivityResult(ScanContract()) { r ->
        r.contents?.let { vm.onCode(it) }
    }
    val launchScan = {
        scanner.launch(ScanOptions().apply {
            setPrompt("Apunte al código de barras")
            setBeepEnabled(true)
            setOrientationLocked(false)
            setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
        })
    }
    LaunchedEffect(vm.rescanPending) {
        if (vm.rescanPending) {
            vm.rescanPending = false
            delay(250)
            launchScan()
        }
    }

    var manual by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<CountItem?>(null) }
    var askFinish by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }

    BackHandler { vm.screen = Screen.WAREHOUSES }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Conteo")
                        Text(w.name.ifBlank { "Almacén ${w.key}" }, style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.screen = Screen.WAREHOUSES }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cambiar almacén")
                    }
                },
                actions = {
                    IconButton(onClick = { askClear = true }, enabled = vm.counts.isNotEmpty()) {
                        Icon(Icons.Filled.Delete, "Vaciar conteo")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { launchScan() },
                icon = { Icon(Icons.Filled.Search, null) },
                text = { Text("Escanear") }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Button(
                    onClick = { askFinish = true },
                    enabled = vm.counts.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth().padding(12.dp).height(54.dp)
                ) { Text("Finalizar conteo (${vm.counts.size} productos)") }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    manual, { manual = it },
                    label = { Text("Código o clave (manual / lector)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.onCode(manual); manual = "" }),
                    trailingIcon = {
                        IconButton(onClick = { vm.onCode(manual); manual = "" }) { Icon(Icons.Filled.Check, "Buscar") }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Productos: ${vm.counts.size} · Piezas: ${fmt(vm.counts.sumOf { it.qty })}",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                )
                Text("Escaneo continuo", style = MaterialTheme.typography.bodySmall)
                Switch(
                    checked = vm.config.continuousScan, onCheckedChange = { vm.setContinuous(it) },
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
            HorizontalDivider(Modifier.padding(top = 6.dp))
            if (vm.counts.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Escanee un producto para empezar a contar.")
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(vm.counts, key = { it.productKey }) { item ->
                        Card(Modifier.fillMaxWidth().clickable { editing = item }) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.description.ifBlank { item.productKey }, style = MaterialTheme.typography.titleSmall)
                                    Text("Clave: ${item.productKey}  ·  Cód: ${item.barcode}", style = MaterialTheme.typography.bodySmall)
                                    Text("Existencia actual: ${fmt(item.stock)}", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    fmt(item.qty), style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    vm.scanned?.let { (product, code) ->
        QtyDialog(vm, product, code, vm.countedQty(product), onOk = { vm.confirmScan(it) }, onCancel = { vm.cancelScan() })
    }

    editing?.let { item ->
        EditDialog(item, onSave = { vm.setQty(item, it); editing = null },
            onDelete = { vm.remove(item); editing = null }, onCancel = { editing = null })
    }

    if (askClear) AlertDialog(
        onDismissRequest = { askClear = false },
        title = { Text("Vaciar conteo") },
        text = { Text("Se borrarán los ${vm.counts.size} productos contados. No se modifica STOCK.") },
        confirmButton = { TextButton(onClick = { vm.clearCounts(); askClear = false }) { Text("Vaciar") } },
        dismissButton = { TextButton(onClick = { askClear = false }) { Text("Cancelar") } }
    )

    if (askFinish) FinishDialog(
        count = vm.counts.size,
        onAdjust = { askFinish = false; vm.finish(add = false) },
        onAdd = { askFinish = false; vm.finish(add = true) },
        onCancel = { askFinish = false }
    )

    vm.results?.let { ResultsDialog(it) { vm.results = null } }
}

@Composable
private fun QtyDialog(
    vm: AppViewModel, p: Product, code: String, already: Double?,
    onOk: (Double) -> Unit, onCancel: () -> Unit
) {
    var text by remember(p.key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // first = ya terminó de buscar la imagen, second = imagen (si existe)
    val image by produceState<Pair<Boolean, Bitmap?>>(false to null, p.key) { value = true to vm.loadImage(p) }
    LaunchedEffect(p.key) {
        delay(150)
        runCatching { focus.requestFocus() }
    }

    val submit = { onOk(parseQty(text) ?: 1.0) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(p.description.ifBlank { p.key }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(max = 220.dp), contentAlignment = Alignment.Center) {
                    val bmp = image.second
                    when {
                        bmp != null -> Image(
                            bmp.asImageBitmap(), contentDescription = null,
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(200.dp)
                        )
                        !image.first -> CircularProgressIndicator(Modifier.padding(16.dp))
                        else -> Text("Sin imagen", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Clave: ${p.key}")
                Text("Código: $code")
                Text("Precio: ${p.price?.let { "$" + String.format(java.util.Locale.US, "%,.2f", it) } ?: "—"}")
                Text("Existencia actual: ${fmt(p.stock)}")
                if (already != null) Text(
                    "Ya contado: ${fmt(already)} (la cantidad se sumará)",
                    color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    text, { text = it },
                    label = { Text("Cantidad de piezas") },
                    placeholder = { Text("1") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
            }
        },
        confirmButton = { Button(onClick = { submit() }) { Text("Agregar") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
private fun EditDialog(item: CountItem, onSave: (Double) -> Unit, onDelete: () -> Unit, onCancel: () -> Unit) {
    var text by remember(item.productKey) { mutableStateOf(fmt(item.qty)) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(item.description.ifBlank { item.productKey }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Clave: ${item.productKey}")
                OutlinedTextField(
                    text, { text = it }, label = { Text("Cantidad contada") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                    Text("Quitar del conteo", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = { parseQty(text)?.let(onSave) }, enabled = parseQty(text) != null) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
private fun FinishDialog(count: Int, onAdjust: () -> Unit, onAdd: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Finalizar conteo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("¿Cómo aplicar las cantidades de $count productos a las existencias?")
                Button(onClick = onAdjust, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("AJUSTAR")
                }
                Text(
                    "La existencia queda igual a lo contado. Ej: había 10, contó 7 → queda 7.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = onAdd,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("SUMAR") }
                Text(
                    "Lo contado se agrega a la existencia. Ej: había 10, contó 7 → queda 17.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
private fun ResultsDialog(changes: List<com.inventario.dbf.data.StockChange>, onClose: () -> Unit) {
    val ok = changes.count { it.ok }
    val failed = changes.size - ok
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (failed == 0) "Conteo aplicado" else "Conteo aplicado con avisos") },
        text = {
            Column {
                Text("Aplicados: $ok" + if (failed > 0) " · Sin aplicar: $failed (siguen en la lista)" else "")
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(changes) { c ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(c.description.ifBlank { c.productKey }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (c.ok) "${c.status}: ${fmt(c.previous)} → ${fmt(c.newValue)}"
                                else c.status,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (c.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Aceptar") } }
    )
}
