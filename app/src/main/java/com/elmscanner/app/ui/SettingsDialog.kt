package com.elmscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.elmscanner.app.AppSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(settings: AppSettings, onChange: (AppSettings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Intervalo de actualización", fontWeight = FontWeight.Bold)
                Text(
                    "\"Máximo\" lee tan rápido como responda tu adaptador. Un intervalo mayor reduce la carga y el tamaño " +
                        "de las grabaciones. RPM y velocidad siempre tienen prioridad; temperaturas, combustible y voltaje " +
                        "se leen cada 2 s.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSettings.REFRESH_OPTIONS.forEach { (ms, label) ->
                        FilterChip(settings.refreshMs == ms, { onChange(settings.copy(refreshMs = ms)) }, { Text(label) })
                    }
                }
                Text("Tablero: velocidad máxima", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSettings.SPEED_OPTIONS.forEach { v ->
                        FilterChip(settings.dashMaxSpeed == v, { onChange(settings.copy(dashMaxSpeed = v)) }, { Text("$v km/h") })
                    }
                }
                Text("Tablero: RPM máximas", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSettings.RPM_OPTIONS.forEach { v ->
                        FilterChip(settings.dashMaxRpm == v, { onChange(settings.copy(dashMaxRpm = v)) }, { Text("$v") })
                    }
                }
                Text(
                    "Zona roja del tacómetro: desde el 75 % del máximo (6000 en 8000; usa 6000 para motores diésel).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}
