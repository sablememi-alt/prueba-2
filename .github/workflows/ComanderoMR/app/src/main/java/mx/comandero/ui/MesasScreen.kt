package mx.comandero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mx.comandero.MainViewModel
import mx.comandero.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MesasScreen(vm: MainViewModel, ui: UiState) {
    var nueva by remember { mutableStateOf(false) }
    var soloMias by remember { mutableStateOf(false) }
    val yo = ui.usuario?.codigo
    val lista = if (soloMias) ui.cuentas.filter { it.codMesero == yo } else ui.cuentas

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Mesas abiertas (${ui.cuentas.size})")
                        Text("${ui.usuario?.nombre ?: ""} · actualizado ${hora(ui.ultimaActualizacion)}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                },
                actions = {
                    FilterChip(selected = soloMias, onClick = { soloMias = !soloMias }, label = { Text("Solo mías") })
                    IconButton(onClick = vm::refrescar) { Icon(Icons.Default.Refresh, "Actualizar") }
                    IconButton(onClick = vm::cerrarSesion) { Icon(Icons.AutoMirrored.Filled.Logout, "Salir") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nueva = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nueva mesa") })
        },
    ) { pad ->
        if (lista.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(pad), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("No hay cuentas abiertas", style = MaterialTheme.typography.titleMedium)
                Text("Toca «Nueva mesa» para abrir una", color = MaterialTheme.colorScheme.outline)
            }
        } else LazyVerticalGrid(
            GridCells.Adaptive(160.dp), Modifier.padding(pad), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(lista, key = { it.archivo }) { c ->
                val mia = c.codMesero == yo
                ElevatedCard(
                    onClick = { vm.abrirCuenta(c) },
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (mia) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(c.mesa.ifBlank { c.folio }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(dinero(c.importe), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.padding(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, null, Modifier.padding(end = 4.dp)); Text(c.hora, style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(10.dp))
                            Icon(Icons.Default.Group, null, Modifier.padding(end = 4.dp)); Text("${c.comensales}", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(c.mesero, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                        if (c.cliente.isNotBlank()) Text(c.cliente, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }

    if (nueva) DialogoCuenta("Nueva mesa", "", 1, "", onCancelar = { nueva = false }) { mesa, com, obs ->
        vm.nuevaCuenta(mesa, com, obs); nueva = false
    }
}

@Composable
fun DialogoCuenta(
    titulo: String, mesaIni: String, comensalesIni: Int, obsIni: String,
    onCancelar: () -> Unit, onAceptar: (String, Int, String) -> Unit,
) {
    var mesa by remember { mutableStateOf(mesaIni) }
    var com by remember { mutableStateOf(comensalesIni.toString()) }
    var obs by remember { mutableStateOf(obsIni) }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(titulo) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(mesa, { mesa = it.take(10) }, label = { Text("Mesa / referencia (máx. 10)") }, singleLine = true)
                OutlinedTextField(com, { com = it.filter(Char::isDigit).take(3) }, label = { Text("Comensales") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(obs, { obs = it.take(300) }, label = { Text("Observaciones") })
            }
        },
        confirmButton = {
            Button(enabled = mesa.isNotBlank(), onClick = { onAceptar(mesa, com.toIntOrNull() ?: 1, obs) }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

fun dinero(v: Double): String = "$" + String.format(Locale.US, "%,.2f", v)
private fun hora(ms: Long) = if (ms == 0L) "--" else SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
