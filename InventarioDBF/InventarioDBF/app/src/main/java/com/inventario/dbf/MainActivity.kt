package com.inventario.dbf

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.inventario.dbf.ui.CountScreen
import com.inventario.dbf.ui.SettingsScreen
import com.inventario.dbf.ui.WarehouseScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF1B5E9A),
                    secondary = Color(0xFF2E7D32),
                    tertiary = Color(0xFFE65100)
                )
            ) {
                App(vm)
            }
        }
    }
}

@Composable
fun App(vm: AppViewModel) {
    val context = LocalContext.current
    LaunchedEffect(vm.toast) {
        vm.toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.toast = null
        }
    }

    when (vm.screen) {
        Screen.SETTINGS -> SettingsScreen(vm)
        Screen.WAREHOUSES -> WarehouseScreen(vm)
        Screen.COUNT -> CountScreen(vm)
    }

    vm.busy?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(msg)
                }
            }
        )
    }

    vm.error?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.error = null },
            confirmButton = { TextButton(onClick = { vm.error = null }) { Text("Aceptar") } },
            title = { Text("Aviso") },
            text = { Text(msg, modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = 4.dp)) }
        )
    }
}
