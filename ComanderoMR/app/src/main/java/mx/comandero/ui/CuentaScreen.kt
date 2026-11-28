package mx.comandero.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mx.comandero.MainViewModel
import mx.comandero.UiState
import mx.comandero.data.Partida
import mx.comandero.data.Producto

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CuentaScreen(vm: MainViewModel, ui: UiState) {
    val c = ui.cuenta ?: return
    var editar by remember { mutableStateOf(false) }
    var pestana by remember { mutableStateOf(0) }
    val ancha = LocalConfiguration.current.screenWidthDp >= 720
    val totalPend = ui.pendientes.sumOf { it.cantidad * it.producto.precio }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = vm::volverAMesas) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Mesas") } },
            title = {
                Column {
                    Text("Mesa ${c.mesa}  ·  ${dinero(c.importe + totalPend)}", maxLines = 1)
                    Text("Folio ${c.folio} · ${c.comensales} pers. · ${c.mesero}", style = MaterialTheme.typography.labelSmall)
                }
            },
            actions = {
                IconButton(onClick = vm::refrescar) { Icon(Icons.Default.Refresh, "Actualizar") }
                IconButton(onClick = { editar = true }) { Icon(Icons.Default.Edit, "Editar mesa") }
            },
        )
        if (ancha) {
            Row(Modifier.fillMaxSize()) {
                Catalogo(vm, ui, Modifier.weight(1.6f).fillMaxHeight())
                VerticalDivider()
                Ticket(vm, ui, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            TabRow(selectedTabIndex = pestana) {
                Tab(pestana == 0, { pestana = 0 }, text = { Text("Productos") })
                Tab(pestana == 1, { pestana = 1 }, text = { Text("Cuenta (${ui.partidas.size + ui.pendientes.size})") })
            }
            if (pestana == 0) Catalogo(vm, ui, Modifier.fillMaxSize()) else Ticket(vm, ui, Modifier.fillMaxSize())
        }
    }

    if (editar) DialogoCuenta("Editar mesa", c.mesa, c.comensales, c.observaciones, onCancelar = { editar = false }) { m, n, o ->
        vm.editarCuenta(m, n, o); editar = false
    }
}

// ---------------------------------------------------------------------------- catálogo
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Catalogo(vm: MainViewModel, ui: UiState, modifier: Modifier) {
    var busca by remember { mutableStateOf("") }
    var depto by remember { mutableStateOf<String?>(null) }
    var detalle by remember { mutableStateOf<Producto?>(null) }

    val deptos = remember(ui.productos) { ui.productos.map { it.depto }.distinct().sorted() }
    val q = busca.trim().uppercase()
    val lista = remember(ui.productos, q, depto) {
        ui.productos.asSequence()
            .filter { depto == null || it.depto == depto }
            .filter { q.isEmpty() || it.nombre.uppercase().contains(q) || it.codigo == q || it.plu.trim().uppercase() == q || it.alterno.uppercase() == q }
            .take(300).toList()
    }

    Column(modifier) {
        OutlinedTextField(
            busca, { busca = it }, Modifier.fillMaxWidth().padding(8.dp),
            placeholder = { Text("Buscar producto o escanear código") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                // Lector de código de barras (teclado): Enter agrega directo si coincide exacto
                if (lista.size == 1) { vm.agregar(lista.first()); busca = "" }
                else if (busca.isNotBlank()) { vm.buscarCodigo(busca); busca = "" }
            }),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(depto == null, { depto = null }, label = { Text("Todos") }) }
            items(deptos) { d ->
                FilterChip(depto == d, { depto = if (depto == d) null else d }, label = { Text(ui.deptos[d] ?: "Depto $d") })
            }
        }
        if (ui.productos.isEmpty()) Text("Cargando catálogo…", Modifier.padding(16.dp))
        LazyVerticalGrid(GridCells.Adaptive(140.dp), contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lista, key = { it.codigo }) { p ->
                Card(Modifier.combinedClickable(onClick = { vm.agregar(p) }, onLongClick = { detalle = p })) {
                    Column {
                        ImagenProducto(vm, p.imagen)
                        Column(Modifier.padding(8.dp)) {
                            Text(p.touch.firstOrNull() ?: p.nombre, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(dinero(p.precio), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    detalle?.let { p ->
        DialogoPartida(p.nombre, 1.0, p.observar, onCancelar = { detalle = null }) { cant, com ->
            vm.agregar(p, cant, com); detalle = null
        }
    }
}

@Composable
private fun ImagenProducto(vm: MainViewModel, nombre: String) {
    if (nombre.isBlank()) return
    var img by remember(nombre) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(nombre) { img = vm.imagen(nombre) }
    img?.let {
        Image(it, null, Modifier.fillMaxWidth().aspectRatio(1.6f), contentScale = ContentScale.Crop)
    }
}

// ---------------------------------------------------------------------------- ticket
@Composable
private fun Ticket(vm: MainViewModel, ui: UiState, modifier: Modifier) {
    var cancelar by remember { mutableStateOf<Partida?>(null) }
    var editarPend by remember { mutableStateOf<Int?>(null) }
    val totalPend = ui.pendientes.sumOf { it.cantidad * it.producto.precio }

    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
            if (ui.pendientes.isNotEmpty()) {
                item { Encabezado("Por enviar", MaterialTheme.colorScheme.primary) }
                itemsIndexed(ui.pendientes) { i, n ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.cambiarPendiente(i, n.cantidad - 1, n.comentario) }) { Icon(Icons.Default.Remove, "Menos") }
                        Text(cant(n.cantidad), fontWeight = FontWeight.Bold)
                        IconButton(onClick = { vm.cambiarPendiente(i, n.cantidad + 1, n.comentario) }) { Icon(Icons.Default.Add, "Más") }
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            TextButton(onClick = { editarPend = i }, contentPadding = PaddingValues(0.dp)) {
                                Text(n.producto.nombre, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (n.comentario.isNotBlank()) Text("» ${n.comentario}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary)
                        }
                        Text(dinero(n.cantidad * n.producto.precio))
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            }
            item { Encabezado("En la cuenta", MaterialTheme.colorScheme.outline) }
            if (ui.partidas.isEmpty()) item { Text("Sin productos todavía", color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(8.dp)) }
            items(ui.partidas, key = { it.index }) { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(cant(p.cantidad), Modifier.width(40.dp), fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f)) {
                        TextButton(onClick = { cancelar = p }, contentPadding = PaddingValues(0.dp)) {
                            Text(p.descripcion, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (p.impreso) Icon(Icons.Default.CheckCircle, "Enviado a cocina", Modifier.padding(end = 4.dp),
                                tint = MaterialTheme.colorScheme.secondary)
                            Text(listOf(p.hora, p.comentario).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Text(dinero(p.importe))
                }
                HorizontalDivider()
            }
        }
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row { Text("Total cuenta", Modifier.weight(1f)); Text(dinero(ui.cuenta?.importe ?: 0.0), fontWeight = FontWeight.Bold) }
            if (ui.pendientes.isNotEmpty()) Row {
                Text("Por enviar", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                Text("+ " + dinero(totalPend), color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.padding(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::descartarPendientes, enabled = ui.pendientes.isNotEmpty()) { Text("Descartar") }
                Button(onClick = vm::enviar, enabled = ui.pendientes.isNotEmpty() && !ui.cargando, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Filled.Send, null); Spacer(Modifier.width(8.dp)); Text("Enviar comanda")
                }
            }
        }
    }

    cancelar?.let { p ->
        AlertDialog(
            onDismissRequest = { cancelar = null },
            title = { Text("¿Cancelar partida?") },
            text = { Text("${cant(p.cantidad)} × ${p.descripcion}" + if (p.impreso) "\n\nYa fue enviada a cocina: requiere capitán o administrador." else "") },
            confirmButton = { Button(onClick = { vm.cancelarPartida(p); cancelar = null }) { Text("Cancelar partida") } },
            dismissButton = { TextButton(onClick = { cancelar = null }) { Text("No") } },
        )
    }
    editarPend?.let { i ->
        ui.pendientes.getOrNull(i)?.let { n ->
            DialogoPartida(n.producto.nombre, n.cantidad, n.comentario, onCancelar = { editarPend = null }) { c, com ->
                vm.cambiarPendiente(i, c, com); editarPend = null
            }
        }
    }
}

@Composable
private fun Encabezado(t: String, color: androidx.compose.ui.graphics.Color) =
    Text(t.uppercase(), Modifier.padding(8.dp), style = MaterialTheme.typography.labelLarge, color = color)

@Composable
private fun DialogoPartida(titulo: String, cantIni: Double, comIni: String, onCancelar: () -> Unit, onAceptar: (Double, String) -> Unit) {
    var cantidad by remember { mutableStateOf(cant(cantIni)) }
    var comentario by remember { mutableStateOf(comIni) }
    val rapidos = listOf("Sin cebolla", "Sin chile", "Bien cocido", "Término medio", "Para llevar", "Sin hielo")
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(titulo, maxLines = 2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cantidad, { cantidad = it }, label = { Text("Cantidad") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(comentario, { comentario = it.take(300) }, label = { Text("Comentario para cocina") })
                Box { LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(rapidos) { r -> FilterChip(false, { comentario = listOf(comentario, r).filter { it.isNotBlank() }.joinToString(", ") }, label = { Text(r) }) }
                } }
            }
        },
        confirmButton = {
            Button(onClick = { onAceptar(cantidad.replace(',', '.').toDoubleOrNull() ?: 1.0, comentario.trim()) }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

private fun cant(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
