package mx.comandero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import mx.comandero.MainViewModel
import mx.comandero.UiState
import mx.comandero.data.Empleado

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(vm: MainViewModel, ui: UiState) {
    var elegido by remember { mutableStateOf<Empleado?>(null) }
    var pidiendoPin by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Comandero — Iniciar sesión") },
            actions = {
                IconButton(onClick = vm::conectar) { Icon(Icons.Default.Refresh, "Reconectar") }
                IconButton(onClick = { pidiendoPin = true }) { Icon(Icons.Default.Settings, "Configuración") }
            },
        )
        if (!ui.conectado) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("Sin conexión con la PC", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text("Verifica que la computadora esté encendida y la tableta en la misma red.", textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::conectar) { Text("Reintentar") }
            }
        } else {
            Text("Selecciona tu usuario", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            LazyVerticalGrid(GridCells.Adaptive(170.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(ui.empleados, key = { it.codigo }) { e ->
                    ElevatedCard(onClick = { elegido = e }) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.AccountCircle, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(e.nombre, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                            Text(rol(e), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }

    elegido?.let { e ->
        var pwd by remember(e) { mutableStateOf("") }
        val foco = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { elegido = null },
            title = { Text(e.nombre) },
            text = {
                OutlinedTextField(pwd, { pwd = it }, Modifier.focusRequester(foco), label = { Text("Contraseña") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.login(e, pwd); elegido = null }))
                LaunchedEffect(Unit) { foco.requestFocus() }
            },
            confirmButton = { Button(onClick = { vm.login(e, pwd); elegido = null }) { Text("Entrar") } },
            dismissButton = { TextButton(onClick = { elegido = null }) { Text("Cancelar") } },
        )
    }

    if (pidiendoPin) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pidiendoPin = false },
            title = { Text("PIN de configuración") },
            text = {
                OutlinedTextField(pin, { pin = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            },
            confirmButton = { Button(onClick = { if (vm.irAConfig(pin)) pidiendoPin = false }) { Text("Entrar") } },
            dismissButton = { OutlinedButton(onClick = { pidiendoPin = false }) { Text("Cancelar") } },
        )
    }
}

private fun rol(e: Empleado) = buildList {
    if (e.admin) add("Admin"); if (e.capitan) add("Capitán"); if (e.comandero) add("Comandero")
    if (e.vendedor) add("Mesero"); if (e.cajero) add("Cajero")
}.joinToString(" · ")
