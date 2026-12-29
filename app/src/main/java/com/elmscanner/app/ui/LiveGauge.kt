package com.elmscanner.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.elmscanner.app.obd.PidDef
import com.elmscanner.app.ui.DialPalette.Amber
import com.elmscanner.app.ui.DialPalette.Blue
import com.elmscanner.app.ui.DialPalette.ColdBlue
import com.elmscanner.app.ui.DialPalette.Cyan
import com.elmscanner.app.ui.DialPalette.Dim
import com.elmscanner.app.ui.DialPalette.Ink
import com.elmscanner.app.ui.DialPalette.Red
import com.elmscanner.app.ui.DialPalette.Violet
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Escala, colores y zonas de un reloj. Las posiciones de [colors] van de 0 a 0,75 (los 270° de la escala). */
internal class GaugeSpec(
    val min: Float,
    val max: Float,
    val major: Float,
    val minor: Float,
    val colors: Array<Pair<Float, Color>>,
    val zones: List<DialZone> = emptyList(),
    /** Texto chico bajo el título, p. ej. "x1000" en el tacómetro. */
    val scaleNote: String? = null,
    val label: (Float) -> String,
)

private val CoolArc = arrayOf(0f to Cyan, 0.75f to Blue)
private val SpeedArc = arrayOf(0f to Cyan, 0.75f to Violet)
private val TachArc = arrayOf(0f to Cyan, 0.45f to Blue, 0.5625f to Amber, 0.75f to Red)
private val TempArc = arrayOf(0f to ColdBlue, 0.4f to Cyan, 0.75f to Amber)

/** Escala "linda" (pasos de 1, 2, 2,5 o 5 × 10ⁿ) para cualquier PID, con ajustes a mano para los habituales. */
internal fun gaugeSpec(d: PidDef, maxRpm: Int, maxSpeed: Int): GaugeSpec = when (d.pid) {
    0x0C -> GaugeSpec(0f, maxRpm.toFloat(), 1000f, 500f, TachArc,
        zones = listOf(DialZone(maxRpm * 0.75f, maxRpm.toFloat(), Red)), scaleNote = "x1000") { (it / 1000).toInt().toString() }
    0x0D -> {
        val step = if (maxSpeed <= 200) 40f else 60f
        GaugeSpec(0f, maxSpeed.toFloat(), step, step / 2, SpeedArc) { it.toInt().toString() }
    }
    0x05 -> GaugeSpec(40f, 130f, 20f, 10f, TempArc,
        zones = listOf(DialZone(40f, 50f, ColdBlue), DialZone(105f, 130f, Red))) { it.toInt().toString() }
    0x5C -> GaugeSpec(40f, 160f, 40f, 20f, TempArc,
        zones = listOf(DialZone(130f, 160f, Red))) { it.toInt().toString() }
    0x42 -> GaugeSpec(8f, 16f, 2f, 1f, CoolArc,
        zones = listOf(DialZone(8f, 11.8f, Amber), DialZone(15.2f, 16f, Red))) { it.toInt().toString() }
    0x2F -> GaugeSpec(0f, 100f, 25f, 12.5f, CoolArc,
        zones = listOf(DialZone(0f, 12f, Amber))) { it.toInt().toString() }
    else -> {
        val step = niceStep((d.max - d.min).toFloat() / 4f)
        val (min, max) = d.min.toFloat() to d.max.toFloat()
        var lo = floor(min / step) * step
        var hi = ceil(max / step) * step
        // Redondear la escala sólo si no la agranda demasiado (si no, la aguja casi no se movería)
        if (hi - lo > (max - min) * 1.15f) { lo = min; hi = max }
        GaugeSpec(lo, hi, step, step / 2, if (d.unit == "°C") TempArc else CoolArc) { compact(it, step) }
    }
}

internal fun niceStep(raw: Float): Float {
    if (raw <= 0f) return 1f
    val p = 10f.pow(floor(log10(raw)))
    val n = raw / p
    return p * when {
        n <= 1f -> 1f
        n <= 2f -> 2f
        n <= 2.5f -> 2.5f
        n <= 5f -> 5f
        else -> 10f
    }
}

/** Números cortos para la escala: 120000 → "120k", 0.5 → "0.5". */
private fun compact(v: Float, step: Float): String = when {
    abs(v) >= 10_000f -> "%.0fk".format(v / 1000f)
    step < 0.1f -> "%.2f".format(v)
    step < 1f -> "%.1f".format(v)
    else -> "%.0f".format(v)
}

/**
 * Reloj de la pestaña "En vivo", con el mismo estilo que el tablero: esfera oscura con bisel, arco con degradé
 * y resplandor, aguja corta en el borde, número grande al centro y mínimo/máximo de la sesión.
 */
@Composable
fun LiveGauge(
    d: PidDef,
    value: Double?,
    minMax: Pair<Double, Double>?,
    maxRpm: Int,
    maxSpeed: Int,
    modifier: Modifier = Modifier,
) {
    val spec = remember(d.pid, maxRpm, maxSpeed) { gaugeSpec(d, maxRpm, maxSpeed) }
    // Animación suave entre lecturas, como las agujas del tablero
    val shown by animateFloatAsState(
        (value ?: spec.min.toDouble()).toFloat(),
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "gauge-${d.pid}",
    )
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF111821), DialPalette.Bg)))
            .border(1.dp, Color(0x1FFFFFFF), shape),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawLiveGauge(
                measurer, spec,
                title = d.shortName,
                unit = d.unit,
                value = if (value != null) shown else null,
                valueText = value?.let { d.format(it) } ?: "--",
                minMax = minMax?.let { (lo, hi) -> d.format(lo) to d.format(hi) },
                minMaxPos = minMax?.let { (lo, hi) -> lo.toFloat() to hi.toFloat() },
            )
        }
    }
}

internal fun DrawScope.drawLiveGauge(
    m: TextMeasurer,
    spec: GaugeSpec,
    title: String,
    unit: String,
    value: Float?,
    valueText: String,
    minMax: Pair<String, String>?,
    minMaxPos: Pair<Float, Float>?,
) {
    val c = Offset(size.width / 2, size.height * 0.52f)
    val r = minOf(size.width, size.height) * 0.45f
    drawDial(
        m, c, r,
        value = value?.coerceIn(spec.min, spec.max),
        min = spec.min, max = spec.max,
        colors = spec.colors,
        majorStep = spec.major, minorStep = spec.minor,
        label = spec.label,
        zones = spec.zones,
        labelPx = r * 0.12f,
        labelRadius = 0.67f,
        minMax = minMaxPos,
    )
    val zone = value?.let { v -> spec.zones.firstOrNull { v >= it.from && v <= it.to } }
    val valueColor = zone?.color ?: Ink

    text(m, title.uppercase(), c + Offset(0f, -r * 0.33f), r * 0.085f, Dim, spacingPx = r * 0.012f)
    spec.scaleNote?.let { text(m, it, c + Offset(0f, -r * 0.20f), r * 0.07f, Dim.copy(alpha = 0.7f)) }
    val digits = r * 0.32f * minOf(1f, 5f / valueText.length.coerceAtLeast(1))
    text(m, valueText, c + Offset(0f, r * 0.02f), digits, valueColor, FontWeight.Light)
    if (unit.isNotBlank()) text(m, unit, c + Offset(0f, r * 0.24f), r * 0.085f, Dim, spacingPx = r * 0.01f)
    minMax?.let { (lo, hi) ->
        text(m, "▼ $lo   ▲ $hi", c + Offset(0f, r * 0.80f), r * 0.075f, Dim)
    }
}
