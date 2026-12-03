package com.inventario.dbf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inventario.dbf.AppViewModel
import com.inventario.dbf.Screen
import com.inventario.dbf.data.AppConfig
import com.inventario.dbf.data.Dbf
import com.inventario.dbf.data.DbfRole

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    var cfg by remember { mutableStateOf(vm.config) }
    val canGoBack = vm.config.missing().isEmpty()
    BackHandler(enabled = canGoBack) { vm.screen = Screen.WAREHOUSES }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configuración") },
                navigationIcon = {
                    if (canGoBack) IconButton(onClick = { vm.screen = Screen.WAREHOUSES }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Regresar")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Section("Carpeta compartida de Windows (SMB)") {
                OutlinedTextField(
                    cfg.dataFolder, { cfg = cfg.copy(dataFolder = it) },
                    label = { Text("Carpeta de los DBF") },
                    placeholder = { Text("\\\\192.168.1.10\\Sistema\\Datos") },
                    supportingText = { Text("Use la IP del servidor. Ej: \\\\192.168.1.10\\Sistema\\Datos") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    cfg.user, { cfg = cfg.copy(user = it) }, label = { Text("Usuario de Windows") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    cfg.password, { cfg = cfg.copy(password = it) }, label = { Text("Contraseña") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    cfg.domain, { cfg = cfg.copy(domain = it) }, label = { Text("Dominio o equipo (opcional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }

            Section("Archivos DBF") {
                DbfRole.entries.forEach { r ->
                    OutlinedTextField(
                        cfg.fileName(r), { cfg = cfg.withFileName(r, it) },
                        label = { Text(r.label) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
                Picker(
                    label = "Codificación de texto",
                    value = Dbf.encodings.firstOrNull { it.first == cfg.encoding }?.second ?: cfg.encoding,
                    options = Dbf.encodings.map { it.second },
                    onPick = { label -> cfg = cfg.copy(encoding = Dbf.encodings.first { it.second == label }.first) }
                )
                Button(
                    onClick = { vm.readFields(cfg) { cfg = it } },
                    enabled = cfg.dataFolder.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Probar conexión y leer campos") }
            }

            DbfRole.entries.forEach { r -> MappingCard(r, cfg) { cfg = it } }

            Section("Imágenes de productos") {
                OutlinedTextField(
                    cfg.imageFolder, { cfg = cfg.copy(imageFolder = it) },
                    label = { Text("Carpeta de imágenes") },
                    placeholder = { Text("\\\\192.168.1.10\\Sistema\\Fotos") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    cfg.imageExtensions, { cfg = cfg.copy(imageExtensions = it) },
                    label = { Text("Extensiones a buscar") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "La imagen se busca como CLAVE.jpg (o el nombre que indique el campo de imagen de PRODUCTOS).",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Section("Al aplicar el conteo") {
                SwitchRow("Respaldar STOCK antes de modificarlo", cfg.backup) { cfg = cfg.copy(backup = it) }
                SwitchRow("Guardar bitácora CSV en la carpeta de datos", cfg.writeLog) { cfg = cfg.copy(writeLog = it) }
                SwitchRow("Agregar a STOCK los productos que no tengan registro en el almacén", cfg.allowAppend) {
                    cfg = cfg.copy(allowAppend = it)
                }
                if (cfg.allowAppend) Text(
                    "Atención: si su sistema usa índices (.CDX, .NTX, .MDX), reindexe después de agregar registros.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
                )
            }

            Button(onClick = { vm.saveConfig(cfg) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Guardar configuración")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MappingCard(role: DbfRole, cfg: AppConfig, onChange: (AppConfig) -> Unit) {
    val available = cfg.fields(role)
    Section("Campos de ${cfg.fileName(role)}") {
        if (available.isEmpty()) {
            Text(
                "Pulse \"Probar conexión y leer campos\" para elegir de la lista, o escriba el nombre del campo.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        role.fields.forEach { f ->
            val value = cfg.mapping(role, f.key)
            if (available.isEmpty()) {
                OutlinedTextField(
                    value, { onChange(cfg.withMapping(role, f.key, it.uppercase())) },
                    label = { Text(f.label + if (f.required) " *" else "") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            } else {
                Picker(
                    label = f.label + if (f.required) " *" else "",
                    value = value,
                    options = (if (f.required) emptyList() else listOf("(ninguno)")) + available,
                    onPick = { onChange(cfg.withMapping(role, f.key, if (it == "(ninguno)") "" else it)) }
                )
            }
        }
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
fun Picker(label: String, value: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    value.ifBlank { "(sin asignar)" }, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false })
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
