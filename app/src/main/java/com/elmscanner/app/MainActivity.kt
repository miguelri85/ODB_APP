package com.elmscanner.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.ElmTheme
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.SettingsDialog
import com.elmscanner.app.ui.Warn
import com.elmscanner.app.ui.screens.AnalysisScreen
import com.elmscanner.app.ui.screens.ConnectScreen
import com.elmscanner.app.ui.screens.DashboardScreen
import com.elmscanner.app.ui.screens.DtcScreen
import com.elmscanner.app.ui.screens.EcuScreen
import com.elmscanner.app.ui.screens.LiveScreen
import com.elmscanner.app.ui.screens.RecordScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ElmTheme { ElmApp() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    CONNECT("Conexión", Icons.Default.Bluetooth),
    DTC("Códigos", Icons.Default.Warning),
    LIVE("En vivo", Icons.AutoMirrored.Filled.ShowChart),
    RECORD("Grabar", Icons.Default.FiberManualRecord),
    ECU("ECU", Icons.Default.Memory),
    ANALYSIS("Análisis", Icons.Default.Analytics),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElmApp(vm: MainViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var dashOpen by rememberSaveable { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val conn by vm.conn.collectAsStateWithLifecycle()
    val rec by vm.rec.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val current = Tab.entries[tab]

    if (showSettings) SettingsDialog(settings, vm::updateSettings) { showSettings = false }

    // El tablero ocupa toda la pantalla, en horizontal y sin barras
    if (dashOpen) {
        DashboardScreen(vm, onClose = { dashOpen = false }, onOpenSettings = { showSettings = true })
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(current.label, fontWeight = FontWeight.Bold) },
                actions = {
                    val (txt, color) = when (conn) {
                        is ConnState.Connected -> "● Conectado" to Good
                        is ConnState.Connecting -> "● Conectando" to Warn
                        else -> "● Desconectado" to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(txt, color = color, style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { dashOpen = true }) { Icon(Icons.Default.Speed, "Tablero") }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Ajustes") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    val recording = t == Tab.RECORD && rec.active
                    NavigationBarItem(
                        selected = i == tab,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, t.label, tint = if (recording) Bad else LocalContentColor.current) },
                        label = { Text(if (recording) "REC" else t.label, maxLines = 1, softWrap = false, fontSize = 11.sp) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (current) {
                Tab.CONNECT -> ConnectScreen(vm, onConnected = { tab = Tab.LIVE.ordinal }, onOpenDash = { dashOpen = true })
                Tab.DTC -> DtcScreen(vm)
                Tab.LIVE -> LiveScreen(vm, onOpenSettings = { showSettings = true }, onOpenDash = { dashOpen = true })
                Tab.RECORD -> RecordScreen(vm)
                Tab.ECU -> EcuScreen(vm)
                Tab.ANALYSIS -> AnalysisScreen(vm)
            }
        }
    }
}
