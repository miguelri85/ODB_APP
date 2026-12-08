package com.elmscanner.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.elmscanner.app.obd.Severity
import kotlin.math.cos
import kotlin.math.sin

/** Reloj circular de 240° estilo tablero. */
@Composable
fun Gauge(
    title: String,
    value: Double?,
    min: Double,
    max: Double,
    unit: String,
    valueText: String,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val needle = MaterialTheme.colorScheme.secondary
    val frac = if (value == null || max <= min) 0f else ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
    val arcColor = when {
        frac > 0.9f -> Bad
        frac > 0.75f -> Warn
        else -> primary
    }
    Card(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = size.minDimension * 0.08f
                val inset = stroke / 2 + 4f
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                val topLeft = Offset(inset, inset)
                drawArc(track, 150f, 240f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(arcColor, 150f, 240f * frac, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                // marcas
                val r = arcSize.width / 2
                val c = center
                for (i in 0..10) {
                    val a = Math.toRadians(150.0 + 24.0 * i)
                    val r1 = r - stroke * 1.1f
                    val r2 = r - stroke * (if (i % 5 == 0) 2.0f else 1.6f)
                    drawLine(
                        Color.Gray,
                        Offset(c.x + (r1 * cos(a)).toFloat(), c.y + (r1 * sin(a)).toFloat()),
                        Offset(c.x + (r2 * cos(a)).toFloat(), c.y + (r2 * sin(a)).toFloat()),
                        strokeWidth = 2f,
                    )
                }
                // aguja
                val ang = Math.toRadians(150.0 + 240.0 * frac)
                val len = r - stroke * 2.4f
                drawLine(needle, c, Offset(c.x + (len * cos(ang)).toFloat(), c.y + (len * sin(ang)).toFloat()),
                    strokeWidth = stroke * 0.45f, cap = StrokeCap.Round)
                drawCircle(needle, stroke * 0.6f, c)
            }
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(valueText, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(title, Modifier.align(Alignment.TopCenter).padding(top = 2.dp),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Gráfica de línea simple para el historial de un PID. */
@Composable
fun Sparkline(points: List<Float>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val grid = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        drawLine(grid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1f)
        if (points.size < 2) return@Canvas
        var lo = points.min(); var hi = points.max()
        if (hi - lo < 1e-3f) { lo -= 1f; hi += 1f }
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = i * stepX
            val y = size.height - (p - lo) / (hi - lo) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 3f))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(key, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
    }
}

fun severityColor(s: Severity) = when (s) {
    Severity.OK -> Good
    Severity.INFO -> InfoBlue
    Severity.WARNING -> Warn
    Severity.CRITICAL -> Bad
}

@Composable
fun NotConnected(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.BluetoothDisabled, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text("Sin conexión", style = MaterialTheme.typography.titleLarge)
        Text("Conéctate al adaptador ELM327 en la pestaña \"Conexión\".", textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StatusCard(color: Color, title: String, body: String, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.15f))) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = color)
            if (body.isNotEmpty()) Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
