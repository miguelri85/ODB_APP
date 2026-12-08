package com.elmscanner.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.KeyValue
import com.elmscanner.app.ui.NotConnected
import com.elmscanner.app.ui.SectionTitle
import com.elmscanner.app.ui.Warn

@Composable
fun EcuScreen(vm: MainViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val st by vm.ecu.collectAsStateWithLifecycle()
    val c = conn as? ConnState.Connected ?: run { NotConnected(); return }

    LaunchedEffect(Unit) { if (st.info == null && !st.loading) vm.readEcuInfo() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Button(onClick = { vm.readEcuInfo() }, enabled = !st.loading, modifier = Modifier.fillMaxWidth()) {
            Text(if (st.info == null) "Leer información de la ECU" else "Volver a leer todo")
        }
        if (st.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(st.progress, style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("Vehículo")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                KeyValue("VIN", st.info?.vin ?: "—")
                KeyValue("Norma OBD", st.info?.obdStandard ?: "—")
                KeyValue("Combustible", st.info?.fuelType ?: "—")
                KeyValue("Protocolo", c.protocol)
                KeyValue("Adaptador", c.elmVersion)
                st.info?.ecuNames?.forEach { (ecu, name) -> KeyValue("Nombre $ecu", name) }
                st.info?.calibrationIds?.forEach { (ecu, id) -> KeyValue("Calibración $ecu", id) }
                st.info?.cvns?.forEach { (ecu, cvn) -> KeyValue("CVN $ecu", cvn) }
            }
        }

        st.monitors?.let { m ->
            SectionTitle("Monitores de preparación (Readiness)")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (m.diesel) "Motor de encendido por compresión (diésel)" else "Motor de encendido por chispa (gasolina)",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    m.monitors.forEach { mon ->
                        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            val (icon, color, txt) = when {
                                !mon.available -> Triple(Icons.Default.RemoveCircleOutline, MaterialTheme.colorScheme.onSurfaceVariant, "No aplica")
                                mon.complete -> Triple(Icons.Default.CheckCircle, Good, "Completo")
                                else -> Triple(Icons.Default.Schedule, Warn, "Incompleto")
                            }
                            Icon(icon, null, tint = color)
                            Spacer(Modifier.width(8.dp))
                            Text(mon.name, Modifier.weight(1f))
                            Text(txt, color = color, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        if (st.snapshot.isNotEmpty()) {
            SectionTitle("Todos los parámetros (${st.snapshot.size})")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) { st.snapshot.forEach { (k, v) -> KeyValue(k, v) } }
            }
        }

        if (st.mode06.isNotEmpty() || st.mode06Error != null) {
            SectionTitle("Resultados de pruebas a bordo (Mode 06)")
            st.mode06Error?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            st.mode06.forEach { r ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (r.passed) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (r.passed) Good else Bad)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.midName, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                            Text("valor %.3f %s · límites %.3f … %.3f".format(r.value, r.unit, r.min, r.max),
                                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                        Text(if (r.passed) "OK" else "FALLA", color = if (r.passed) Good else Bad, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (st.supported.isNotEmpty()) {
            SectionTitle("PIDs soportados por ECU")
            st.supported.forEach { (ecu, pids) ->
                Text(ecu, fontWeight = FontWeight.Medium)
                Text(pids.filter { it % 0x20 != 0 }.joinToString(" ") { "%02X".format(it) },
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
