package com.elmscanner.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.LiveState
import com.elmscanner.app.AppSettings
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.obd.PidDef
import com.elmscanner.app.obd.Pids
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.Gauge
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.NotConnected
import com.elmscanner.app.ui.Sparkline

@Composable
fun LiveScreen(vm: MainViewModel, onOpenSettings: () -> Unit, onOpenDash: () -> Unit) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    if (conn !is ConnState.Connected) { NotConnected(); return }
    val live by vm.live.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val view = LocalView.current

    // Lectura activa sólo mientras la pantalla está visible; pantalla siempre encendida
    DisposableEffect(Unit) {
        vm.setLiveVisible(true)
        view.keepScreenOn = true
        onDispose { vm.setLiveVisible(false); view.keepScreenOn = false }
    }

    var mode by rememberSaveable { mutableIntStateOf(0) }
    var showPicker by remember { mutableStateOf(false) }
    val defs = live.selected.mapNotNull { Pids.byId[it] }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (live.periodMs > 0) "Actualiza cada %.2f s".format(live.periodMs / 1000) else "Midiendo velocidad…",
                    style = MaterialTheme.typography.labelLarge,
                )
                val interval = AppSettings.REFRESH_OPTIONS.firstOrNull { it.first == settings.refreshMs }?.second ?: "${settings.refreshMs} ms"
                Text(
                    "Intervalo: $interval" + if (live.fastResponse) " · respuesta rápida" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (live.fastResponse) Good else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onOpenDash, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Icon(Icons.Default.Speed, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tablero")
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Intervalo de actualización") }
            IconButton(onClick = { showPicker = true }) { Icon(Icons.Default.Tune, "Elegir parámetros") }
        }
        TabRow(selectedTabIndex = mode) {
            listOf("Relojes", "Gráficas", "Lista").forEachIndexed { i, t ->
                Tab(selected = mode == i, onClick = { mode = i }, text = { Text(t) })
            }
        }
        live.error?.let { Text(it, color = Bad, modifier = Modifier.padding(8.dp)) }

        if (defs.isEmpty()) {
            Text("No hay parámetros seleccionados. Pulsa el botón de ajustes para elegirlos.", Modifier.padding(16.dp))
        }

        when (mode) {
            0 -> LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(defs, key = { it.pid }) { d ->
                    val v = live.values[d.pid]
                    Gauge(d.shortName, v, d.min, d.max, d.unit, v?.let { d.format(it) } ?: "--")
                }
            }
            1 -> LazyVerticalGrid(GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(defs, key = { it.pid }) { d -> GraphCard(d, live) }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = { vm.resetMinMax() }) { Text("Reiniciar historial y mín/máx") }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                items(defs, key = { it.pid }) { d ->
                    val v = live.values[d.pid]
                    val mm = live.minMax[d.pid]
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = MaterialTheme.typography.bodyMedium)
                            mm?.let {
                                Text("mín ${d.format(it.first)} · máx ${d.format(it.second)}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text((v?.let { d.format(it) } ?: "--") + " " + d.unit, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                }
            }
        }
    }

    if (showPicker) PidPicker(
        title = "Parámetros a mostrar",
        supported = supported,
        selected = live.selected,
        onDismiss = { showPicker = false },
        onApply = { vm.setSelected(it); showPicker = false },
    )
}

@Composable
private fun GraphCard(d: PidDef, live: LiveState) {
    val v = live.values[d.pid]
    val mm = live.minMax[d.pid]
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(d.shortName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text((v?.let { d.format(it) } ?: "--") + " " + d.unit, fontWeight = FontWeight.Bold)
            }
            Sparkline(live.history[d.pid] ?: emptyList(), Modifier.fillMaxWidth().height(90.dp).padding(vertical = 6.dp))
            mm?.let {
                Text("mín ${d.format(it.first)} · máx ${d.format(it.second)} ${d.unit}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PidPicker(
    title: String,
    supported: Set<Int>,
    selected: List<Int>,
    onDismiss: () -> Unit,
    onApply: (List<Int>) -> Unit,
) {
    val choices = Pids.all.filter { it.numeric && (supported.isEmpty() || it.pid in supported) }
    val sel = remember { mutableStateListOf<Int>().apply { addAll(selected) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text("${choices.size} parámetros soportados por tu vehículo. Menos parámetros = actualización más rápida. " +
                    "Las temperaturas, el combustible y el voltaje se leen cada 2 s para priorizar RPM y velocidad.",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(choices, key = { it.pid }) { d ->
                        Row(Modifier.fillMaxWidth().clickable { if (d.pid in sel) sel.remove(d.pid) else sel.add(d.pid) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(d.pid in sel, { c -> if (c) sel.add(d.pid) else sel.remove(d.pid) })
                            Column {
                                Text(d.name, style = MaterialTheme.typography.bodyMedium)
                                Text("PID ${d.hexId} · ${d.unit}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onApply(sel.toList()) }) { Text("Aplicar") } },
        dismissButton = {
            Row {
                TextButton(onClick = { sel.clear() }) { Text("Ninguno") }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}
