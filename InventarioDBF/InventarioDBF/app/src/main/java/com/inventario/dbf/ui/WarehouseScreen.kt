package com.inventario.dbf.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.inventario.dbf.AppViewModel
import com.inventario.dbf.Screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WarehouseScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) {
        if (vm.warehouses.isEmpty()) vm.loadWarehouses()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("¿En qué almacén va a contar?") },
                actions = {
                    IconButton(onClick = { vm.loadWarehouses() }) { Icon(Icons.Filled.Refresh, "Recargar") }
                    IconButton(onClick = { vm.screen = Screen.SETTINGS }) { Icon(Icons.Filled.Settings, "Configuración") }
                }
            )
        }
    ) { pad ->
        if (vm.warehouses.isEmpty()) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No hay almacenes cargados.")
                Button(onClick = { vm.loadWarehouses() }, modifier = Modifier.padding(top = 12.dp)) {
                    Text("Leer almacenes")
                }
            }
        } else {
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(vm.warehouses) { w ->
                    val pending = vm.pendingCount(w)
                    Card(Modifier.fillMaxWidth().clickable { vm.selectWarehouse(w) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(w.name.ifBlank { "Almacén ${w.key}" }, style = MaterialTheme.typography.titleMedium)
                            Text("Clave: ${w.key}", style = MaterialTheme.typography.bodyMedium)
                            if (pending > 0) Text(
                                "Conteo pendiente: $pending productos",
                                color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}
