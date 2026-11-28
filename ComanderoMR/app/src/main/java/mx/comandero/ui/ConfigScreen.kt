package mx.comandero.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import mx.comandero.MainViewModel
import mx.comandero.dbf.LockScheme
import mx.comandero.dbf.joinPath

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfigScreen(vm: MainViewModel) {
    val c by vm.config.collectAsState()
    val red by vm.red.collectAsState()
    var explorarPara by remember { mutableStateOf<String?>(null) } // "datos" | "comunes" | "imagenes"

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Configuración") }, actions = {
            if (c.completa) TextButton(onClick = vm::salirConfig) { Text("Cancelar") }
        })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

            Seccion("1. Computadora con MRTienda", Icons.Default.Computer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(c.host, { vm.actualizarConfig(c.copy(host = it)) }, Modifier.weight(1f),
                        label = { Text("Nombre o IP de la PC (ej. 192.168.1.10 o CAJA1)") }, singleLine = true)
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = vm::escanearRed, enabled = !red.escaneando) {
                        Icon(Icons.Default.Wifi, null); Spacer(Modifier.width(6.dp)); Text("Buscar en la red")
                    }
                }
                if (red.escaneando) LinearProgressIndicator(progress = { red.progreso / 100f }, modifier = Modifier.fillMaxWidth())
                if (red.equipos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    red.equipos.forEach { e ->
                        FilterChip(selected = c.host == e.ip || c.host == e.nombre, onClick = { vm.actualizarConfig(c.copy(host = e.ip)) },
                            label = { Text(if (e.nombre != e.ip) "${e.nombre} (${e.ip})" else e.ip) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(c.usuario, { vm.actualizarConfig(c.copy(usuario = it)) }, Modifier.weight(1f),
                        label = { Text("Usuario de Windows") }, singleLine = true)
                    OutlinedTextField(c.password, { vm.actualizarConfig(c.copy(password = it)) }, Modifier.weight(1f),
                        label = { Text("Contraseña de Windows") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(c.dominio, { vm.actualizarConfig(c.copy(dominio = it)) }, Modifier.weight(0.7f),
                        label = { Text("Dominio (opcional)") }, singleLine = true)
                }
            }

            Seccion("2. Carpeta compartida", Icons.Default.Folder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(c.compartido, { vm.actualizarConfig(c.copy(compartido = it)) }, Modifier.weight(1f),
                        label = { Text("Nombre del recurso compartido (ej. MRTIENDA o C)") }, singleLine = true)
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = vm::listarCompartidos, enabled = c.host.isNotBlank()) { Text("Ver compartidos") }
                }
                if (red.compartidos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    red.compartidos.forEach { s ->
                        FilterChip(selected = c.compartido == s, onClick = { vm.actualizarConfig(c.copy(compartido = s)) }, label = { Text(s) })
                    }
                }
            }

            Seccion("3. Archivos DBF", Icons.Default.Description) {
                Button(onClick = vm::buscarArchivos, enabled = c.host.isNotBlank() && c.compartido.isNotBlank()) {
                    Icon(Icons.Default.Search, null); Spacer(Modifier.width(6.dp)); Text("Buscar archivos de MRTienda automáticamente")
                }
                if (red.carpetas.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    red.carpetas.forEach { d -> AssistChip(onClick = { vm.elegirCarpetaDatos(d) }, label = { Text(d.ifBlank { "(raíz)" }) }) }
                }
                CampoCarpeta("Carpeta de datos (PAREA, PRODUCTO, PRECIOS, CODIGOS)", c.carpetaDatos,
                    { vm.actualizarConfig(c.copy(carpetaDatos = it)) }) { explorarPara = "datos"; vm.explorar(c.carpetaDatos) }
                CampoCarpeta("Carpeta COMUNES (PENDIENT y folios)", c.carpetaComunes,
                    { vm.actualizarConfig(c.copy(carpetaComunes = it)) }) { explorarPara = "comunes"; vm.explorar(c.carpetaComunes) }
                CampoCarpeta("Carpeta de imágenes de productos (opcional)", c.carpetaImagenes,
                    { vm.actualizarConfig(c.copy(carpetaImagenes = it)) }) { explorarPara = "imagenes"; vm.explorar(c.carpetaImagenes) }
            }

            Seccion("4. Operación", Icons.Default.Computer) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(c.escala, { vm.actualizarConfig(c.copy(escala = it.take(2))) }, Modifier.weight(1f),
                        label = { Text("Escala de precios") }, singleLine = true)
                    OutlinedTextField(c.almacen, { vm.actualizarConfig(c.copy(almacen = it.take(3))) }, Modifier.weight(1f),
                        label = { Text("Almacén") }, singleLine = true)
                    OutlinedTextField(c.ivaPct.toString(), { t -> t.toDoubleOrNull()?.let { vm.actualizarConfig(c.copy(ivaPct = it)) } },
                        Modifier.weight(1f), label = { Text("IVA %") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(c.codIva, { vm.actualizarConfig(c.copy(codIva = it.take(2))) }, Modifier.weight(1f),
                        label = { Text("Código IVA") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(c.refrescoSeg.toString(), { t -> t.toIntOrNull()?.let { vm.actualizarConfig(c.copy(refrescoSeg = it)) } },
                        Modifier.weight(1f), label = { Text("Actualizar cada (seg)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(c.pinConfig, { vm.actualizarConfig(c.copy(pinConfig = it)) }, Modifier.weight(1f),
                        label = { Text("PIN para entrar a configuración") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                }
                Text("Bloqueo de registros (compatibilidad con el punto de venta)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockScheme.entries.forEach { l ->
                        FilterChip(selected = c.bloqueo == l, onClick = { vm.actualizarConfig(c.copy(bloqueo = l)) }, label = { Text(l.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(c.permitirSinPassword, { vm.actualizarConfig(c.copy(permitirSinPassword = it)) })
                    Spacer(Modifier.width(8.dp)); Text("Permitir entrar a usuarios sin contraseña en PAREA")
                }
            }

            red.resultadoPrueba?.let { Text(it, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = vm::probarConexion, enabled = c.completa) { Text("Probar conexión") }
                Button(onClick = vm::guardarConfig, enabled = c.completa) { Text("Guardar y conectar") }
            }
            Spacer(Modifier.heightIn(min = 40.dp))
        }
    }

    explorarPara?.let { destino ->
        ExploradorDialog(
            ruta = red.rutaExplorador, items = red.explorador,
            onNavegar = vm::explorar,
            onElegir = { ruta ->
                when (destino) {
                    "datos" -> vm.elegirCarpetaDatos(ruta)
                    "comunes" -> vm.actualizarConfig(c.copy(carpetaComunes = ruta))
                    else -> vm.actualizarConfig(c.copy(carpetaImagenes = ruta))
                }
                explorarPara = null
            },
            onCerrar = { explorarPara = null },
        )
    }
}

@Composable
private fun Seccion(titulo: String, icono: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icono, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
                Text(titulo, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun CampoCarpeta(label: String, valor: String, onChange: (String) -> Unit, onExplorar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(valor, onChange, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
            placeholder = { Text("ej. MRTIENDA\\COMUNES") })
        IconButton(onClick = onExplorar) { Icon(Icons.Default.FolderOpen, "Explorar") }
    }
}

@Composable
private fun ExploradorDialog(
    ruta: String, items: List<Pair<String, Boolean>>,
    onNavegar: (String) -> Unit, onElegir: (String) -> Unit, onCerrar: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("\\" + ruta) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (ruta.isNotBlank()) item {
                    ListItem(headlineContent = { Text("..  (subir)") },
                        modifier = Modifier.clickable { onNavegar(ruta.substringBeforeLast('\\', "")) })
                }
                items(items) { (nombre, dir) ->
                    ListItem(
                        leadingContent = { Icon(if (dir) Icons.Default.Folder else Icons.Default.Description, null) },
                        headlineContent = { Text(nombre, color = if (dir) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline) },
                        modifier = if (dir) Modifier.clickable { onNavegar(joinPath(ruta, nombre)) } else Modifier,
                    )
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { Button(onClick = { onElegir(ruta) }) { Text("Usar esta carpeta") } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cerrar") } },
    )
}
