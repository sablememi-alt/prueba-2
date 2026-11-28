package mx.comandero

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import mx.comandero.ui.ConfigScreen
import mx.comandero.ui.CuentaScreen
import mx.comandero.ui.LoginScreen
import mx.comandero.ui.MesasScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ComanderoTheme { App(vm) } }
    }
}

@Composable
fun ComanderoTheme(content: @Composable () -> Unit) {
    val naranja = Color(0xFFE8590C)
    val esquema = if (isSystemInDarkTheme())
        darkColorScheme(primary = Color(0xFFFF8A4C), secondary = Color(0xFF7FB77E))
    else lightColorScheme(primary = naranja, secondary = Color(0xFF2F7D32), primaryContainer = Color(0xFFFFDBCB))
    MaterialTheme(colorScheme = esquema, content = content)
}

@Composable
fun App(vm: MainViewModel) {
    val ui by vm.ui.collectAsState()
    val snack = remember { SnackbarHostState() }

    LaunchedEffect(ui.mensaje) {
        ui.mensaje?.let { snack.showSnackbar(it); vm.limpiarMensaje() }
    }
    BackHandler(enabled = ui.pantalla == Pantalla.CUENTA) { vm.volverAMesas() }

    Surface(Modifier.fillMaxSize().safeDrawingPadding(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            when (ui.pantalla) {
                Pantalla.CONFIG -> ConfigScreen(vm)
                Pantalla.LOGIN -> LoginScreen(vm, ui)
                Pantalla.MESAS -> MesasScreen(vm, ui)
                Pantalla.CUENTA -> CuentaScreen(vm, ui)
            }
            if (ui.cargando) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}
