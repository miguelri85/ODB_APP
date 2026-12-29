package com.elmscanner.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/** Paleta de las esferas (siempre oscura, como un tablero real de noche). La comparten el tablero y los relojes "En vivo". */
object DialPalette {
    val Bg = Color(0xFF05070A)
    val Cyan = Color(0xFF00E5FF)
    val Blue = Color(0xFF448AFF)
    val Violet = Color(0xFF7C4DFF)
    val Amber = Color(0xFFFFAB00)
    val Red = Color(0xFFFF1744)
    val Needle = Color(0xFFFF5722)
    val Ink = Color(0xFFECEFF1)
    val Dim = Color(0xFF8A96A3)
    val ColdBlue = Color(0xFF40C4FF)
}

/** Ángulo (grados, 0 = derecha, sentido horario) para una fracción 0..1 de una escala de 270°. */
internal fun angleOf(frac: Float) = 135f + 270f * frac.coerceIn(0f, 1f)

internal fun polar(c: Offset, r: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
}

/** Texto centrado en [at], con dígitos de ancho fijo para que no "bailen" al cambiar. */
internal fun DrawScope.text(
    m: TextMeasurer, s: String, at: Offset, px: Float, color: Color,
    weight: FontWeight = FontWeight.Normal, spacingPx: Float = 0f,
) {
    val style = TextStyle(
        color = color,
        fontSize = px.toSp(),
        fontWeight = weight,
        letterSpacing = spacingPx.toSp(),
        fontFeatureSettings = "tnum",
    )
    val l = m.measure(s, style)
    drawText(l, topLeft = Offset(at.x - l.size.width / 2f, at.y - l.size.height / 2f))
}

/** Tramo de la escala resaltado en el anillo exterior (zona roja, reserva, voltaje bajo…), en unidades del valor. */
internal data class DialZone(val from: Float, val to: Float, val color: Color)

/**
 * Esfera: escala de 270°, arco de valor con degradé y resplandor, marcas, números y aguja corta en el borde.
 * Si la escala cruza el cero (p. ej. ajustes de combustible ±30 %) el arco nace en el 0.
 */
internal fun DrawScope.drawDial(
    m: TextMeasurer,
    c: Offset,
    r: Float,
    value: Float?,
    max: Float,
    colors: Array<Pair<Float, Color>>,
    majorStep: Float,
    minorStep: Float,
    label: (Float) -> String,
    redFrom: Float? = null,
    min: Float = 0f,
    zones: List<DialZone> = emptyList(),
    labelPx: Float = r * 0.095f,
    labelRadius: Float = 0.70f,
    minMax: Pair<Float, Float>? = null,
) {
    val span = (max - min).takeIf { it > 0f } ?: 1f
    fun fracOf(v: Float) = ((v - min) / span).coerceIn(0f, 1f)

    // Esfera y bisel
    drawCircle(Brush.radialGradient(listOf(Color(0xFF121821), Color(0xFF06080B)), c, r * 1.02f), r * 1.02f, c)
    drawCircle(
        Brush.verticalGradient(listOf(Color(0xFF3A4656), Color(0xFF10151C)), c.y - r, c.y + r),
        r * 1.02f, c, style = Stroke(r * 0.022f),
    )
    drawCircle(Color(0x0DFFFFFF), r * 0.62f, c, style = Stroke(1.dp.toPx()))

    val arcR = r * 0.83f
    val arcW = r * 0.07f
    val tl = Offset(c.x - arcR, c.y - arcR)
    val sz = Size(arcR * 2, arcR * 2)

    // Pista
    drawArc(Color(0x14FFFFFF), 135f, 270f, false, tl, sz, style = Stroke(arcW))
    // Zonas resaltadas (la zona roja del tacómetro es una más)
    val rr = r * 0.955f
    val allZones = zones + listOfNotNull(redFrom?.let { DialZone(min + span * it, max, DialPalette.Red) })
    for (z in allZones) {
        val f0 = fracOf(z.from)
        val f1 = fracOf(z.to)
        if (f1 > f0) drawArc(
            z.color.copy(alpha = 0.85f), angleOf(f0), 270f * (f1 - f0), false,
            Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(r * 0.03f),
        )
    }

    // Arco de valor con degradé (se rota para que el degradé empiece en el inicio de la escala)
    val frac = fracOf(value ?: min)
    val origin = if (min < 0f && max > 0f) fracOf(0f) else 0f
    val from = minOf(origin, frac)
    val sweep = abs(frac - origin)
    if (value != null && sweep > 0.002f) {
        val brush = Brush.sweepGradient(*colors, center = c)
        rotate(135f, c) {
            for ((wMul, alpha) in listOf(3.2f to 0.06f, 2.2f to 0.10f, 1.5f to 0.16f)) {
                drawArc(brush, 270f * from, 270f * sweep, false, tl, sz, alpha = alpha, style = Stroke(arcW * wMul))
            }
            drawArc(brush, 270f * from, 270f * sweep, false, tl, sz, style = Stroke(arcW))
        }
    }

    // Marcas y números
    fun inZone(v: Float) = allZones.firstOrNull { v >= it.from - 1e-3f && v <= it.to + 1e-3f }
    var v = ceil(min / minorStep - 1e-4f) * minorStep + 0f // + 0f: evita el "-0"
    while (v <= max + minorStep * 0.01f) {
        val f = fracOf(v)
        val a = angleOf(f)
        val q = v / majorStep
        val major = abs(q - round(q)) < 0.01f
        val zone = inZone(v)
        val col = zone?.color ?: if (major) DialPalette.Ink.copy(alpha = 0.9f) else DialPalette.Ink.copy(alpha = 0.4f)
        val r1 = r * 0.97f
        val r2 = if (major) r * 0.88f else r * 0.925f
        drawLine(col, polar(c, r1, a), polar(c, r2, a), strokeWidth = if (major) r * 0.018f else r * 0.009f, cap = StrokeCap.Round)
        if (major) text(m, label(v), polar(c, r * labelRadius, a), labelPx, zone?.color ?: DialPalette.Ink.copy(alpha = 0.85f))
        v += minorStep
    }

    // Mínimo y máximo de la sesión: dos puntitos sobre la pista
    minMax?.let { (lo, hi) ->
        for (x in listOf(lo, hi)) drawCircle(DialPalette.Ink.copy(alpha = 0.55f), r * 0.022f, polar(c, arcR, angleOf(fracOf(x))))
    }

    // Aguja (sólo en el anillo exterior, para dejar libre el centro con los dígitos)
    if (value != null) {
        val a = angleOf(frac)
        val p1 = polar(c, r * 0.76f, a)
        val p2 = polar(c, r * 1.0f, a)
        drawLine(DialPalette.Needle.copy(alpha = 0.25f), p1, p2, strokeWidth = r * 0.07f, cap = StrokeCap.Round)
        drawLine(DialPalette.Needle, p1, p2, strokeWidth = r * 0.024f, cap = StrokeCap.Round)
        drawLine(Color.White, polar(c, r * 0.90f, a), p2, strokeWidth = r * 0.012f, cap = StrokeCap.Round)
    }
}
