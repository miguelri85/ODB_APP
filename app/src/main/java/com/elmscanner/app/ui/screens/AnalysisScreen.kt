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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.obd.Pids
import com.elmscanner.app.obd.Severity
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.KeyValue
import com.elmscanner.app.ui.NotConnected
import com.elmscanner.app.ui.SectionTitle
import com.elmscanner.app.ui.Warn
import com.elmscanner.app.ui.severityColor
import java.text.DateFormat
import java.util.Date

@Composable
fun AnalysisScreen(vm: MainViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val st by vm.analysis.collectAsStateWithLifecycle()
    if (conn !is ConnState.Connected) { NotConnected(); return }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Revisa códigos, monitores, sistema eléctrico, temperatura, mezcla aire/combustible y sensor de oxígeno, " +
            "y genera un informe con recomendaciones.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.runAnalysis() }, enabled = !st.running, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Analytics, null); Spacer(Modifier.width(6.dp))
            Text(if (st.findings.isEmpty()) "Ejecutar análisis completo" else "Analizar de nuevo")
        }
        if (st.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            Text(st.progress, style = MaterialTheme.typography.bodySmall)
        }

        if (st.findings.isNotEmpty()) {
            val crit = st.findings.count { it.severity == Severity.CRITICAL }
            val warn = st.findings.count { it.severity == Severity.WARNING }
            val (score, color) = when {
                crit > 0 -> "Requiere atención" to Bad
                warn > 0 -> "Revisar pronto" to Warn
                else -> "En buen estado" to Good
            }
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.15f))) {
                Column(Modifier.padding(16.dp)) {
                    Text(score, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
                    Text("$crit crítico(s) · $warn advertencia(s)", style = MaterialTheme.typography.bodyMedium)
                    st.timestamp?.let {
                        Text(DateFormat.getDateTimeInstance().format(Date(it)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            SectionTitle("Hallazgos")
            st.findings.forEach { f ->
                val c = severityColor(f.severity)
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(12.dp)) {
                        SeverityBar(c)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(f.title, fontWeight = FontWeight.Bold, color = c)
                            Text(f.detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            if (st.values.isNotEmpty()) {
                SectionTitle("Valores leídos")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        st.values.forEach { (pid, v) ->
                            val d = Pids.byId[pid] ?: return@forEach
                            KeyValue(d.name, d.format(v) + " " + d.unit)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Este análisis usa sólo datos genéricos OBD-II y reglas orientativas; no sustituye el diagnóstico de un mecánico.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SeverityBar(color: Color) {
    Card(Modifier.width(5.dp).height(44.dp), colors = CardDefaults.cardColors(containerColor = color)) {}
}
