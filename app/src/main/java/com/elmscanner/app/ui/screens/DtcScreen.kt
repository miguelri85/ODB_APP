package com.elmscanner.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.obd.Dtc
import com.elmscanner.app.obd.DtcKind
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.InfoBlue
import com.elmscanner.app.ui.KeyValue
import com.elmscanner.app.ui.NotConnected
import com.elmscanner.app.ui.SectionTitle
import com.elmscanner.app.ui.StatusCard
import com.elmscanner.app.ui.Warn

@Composable
fun DtcScreen(vm: MainViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val st by vm.dtc.collectAsStateWithLifecycle()
    if (conn !is ConnState.Connected) { NotConnected(); return }
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.readDtcs() }, enabled = !st.loading, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Search, null); Spacer(Modifier.width(6.dp)); Text("Leer códigos")
            }
            Button(
                onClick = { confirmClear = true }, enabled = !st.loading, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Bad),
            ) {
                Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Borrar códigos")
            }
        }
        if (st.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        st.message?.let { Spacer(Modifier.height(8.dp)); StatusCard(InfoBlue, it, "") }

        st.monitors?.let { m ->
            Spacer(Modifier.height(12.dp))
            StatusCard(
                if (m.milOn) Bad else Good,
                if (m.milOn) "Check Engine ENCENDIDA" else "Check Engine apagada",
                "${m.dtcCount} código(s) reportados por ${m.ecu}" + if (m.diesel) " · motor diésel" else "",
            )
        }

        if (st.read) {
            for (kind in DtcKind.entries) {
                val list = st.dtcs.filter { it.kind == kind }
                SectionTitle("${kind.label} (${list.size})")
                Text(kind.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (list.isEmpty()) Text("Ninguno", Modifier.padding(vertical = 6.dp), color = Good)
                list.forEach { DtcCard(it) }
            }

            st.freeze?.let { ff ->
                SectionTitle("Freeze frame (datos al momento de la falla)")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        KeyValue("Código que lo generó", ff.dtc ?: "—")
                        ff.values.forEach { (def, value) -> KeyValue(def.name, value) }
                    }
                }
            }
        } else if (!st.loading) {
            Spacer(Modifier.height(24.dp))
            Text("Pulsa \"Leer códigos\" para consultar las fallas de todas las ECUs que respondan por OBD-II.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Borrar códigos de falla?") },
            text = {
                Text(
                    "Esto apaga la luz Check Engine y borra:\n" +
                        "• Códigos confirmados y pendientes\n" +
                        "• Datos de freeze frame\n" +
                        "• Monitores de preparación (quedarán incompletos)\n\n" +
                        "Si la falla persiste, el código volverá a aparecer. Hazlo con el motor APAGADO y el contacto en ON.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearDtcs() }) { Text("Borrar", color = Bad) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun DtcCard(d: Dtc) {
    val color = when (d.kind) {
        DtcKind.STORED -> Bad
        DtcKind.PENDING -> Warn
        DtcKind.PERMANENT -> InfoBlue
    }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Text(d.code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.description, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text("${d.system} · ${d.ecu}" + if (d.isManufacturerSpecific) " · específico del fabricante" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
