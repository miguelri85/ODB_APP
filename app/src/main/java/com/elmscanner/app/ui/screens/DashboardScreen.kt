package com.elmscanner.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.MainViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// Paleta del tablero (siempre oscuro, como un tablero real de noche)
private val DashBg = Color(0xFF05070A)
private val Cyan = Color(0xFF00E5FF)
private val Blue = Color(0xFF448AFF)
private val Violet = Color(0xFF7C4DFF)
private val Amber = Color(0xFFFFAB00)
private val Red = Color(0xFFFF1744)
private val Needle = Color(0xFFFF5722)
private val Ink = Color(0xFFECEFF1)
private val Dim = Color(0xFF8A96A3)
private val ColdBlue = Color(0xFF40C4FF)

/** Datos a dibujar. Los null significan "no disponible" (el vehículo no lo informa o no hay conexión). */
internal data class DashData(
    val rpm: Float?,
    val speed: Float?,
    val coolant: Float?,
    val fuel: Float?,
    val volts: Double?,
    val odometer: Double?,
    val tripKm: Double,
    val clock: String,
    val maxRpm: Int,
    val maxSpeed: Int,
    val connected: Boolean,
)

@Composable
fun DashboardScreen(vm: MainViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val live by vm.live.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val trip by vm.trip.collectAsStateWithLifecycle()
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()

    // Horizontal, pantalla completa y siempre encendida mientras el tablero está abierto
    DisposableEffect(Unit) {
        val previous = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        vm.setDashVisible(true)
        onDispose {
            vm.setDashVisible(false)
            view.keepScreenOn = false
            bars?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = previous
        }
    }
    BackHandler(onBack = onClose)

    var clock by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val f = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) { clock = f.format(Date()); delay(1000) }
    }

    val connected = conn is ConnState.Connected
    fun v(pid: Int) = if (connected) live.values[pid] else null

    // Animación suave de las agujas entre lecturas
    val needleSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val slowSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessVeryLow)
    val rpm by animateFloatAsState((v(0x0C) ?: 0.0).toFloat(), needleSpring, label = "rpm")
    val speed by animateFloatAsState((v(0x0D) ?: 0.0).toFloat(), needleSpring, label = "speed")
    val coolant by animateFloatAsState((v(0x05) ?: 40.0).toFloat(), slowSpring, label = "coolant")
    val fuel by animateFloatAsState((v(0x2F) ?: 0.0).toFloat(), slowSpring, label = "fuel")

    val data = DashData(
        rpm = if (v(0x0C) != null) rpm else null,
        speed = if (v(0x0D) != null) speed else null,
        coolant = if (v(0x05) != null) coolant else null,
        fuel = if (v(0x2F) != null) fuel else null,
        volts = v(0x42),
        odometer = v(0xA6),
        tripKm = trip,
        clock = clock,
        maxRpm = settings.dashMaxRpm,
        maxSpeed = settings.dashMaxSpeed,
        connected = connected,
    )

    var confirmReset by remember { mutableStateOf(false) }
    val measurer = rememberTextMeasurer(cacheSize = 96)

    Box(Modifier.fillMaxSize().background(DashBg)) {
        Canvas(Modifier.fillMaxSize()) { drawCluster(data, measurer) }

        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.Default.Close, "Cerrar tablero", tint = Dim)
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Icon(Icons.Default.Settings, "Ajustes del tablero", tint = Dim)
        }
        TextButton(
            onClick = { confirmReset = true },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Refresh, null, tint = Dim)
                Spacer(Modifier.width(4.dp))
                Text("Reiniciar viaje", color = Dim, fontSize = 13.sp)
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("¿Reiniciar el contador de viaje?") },
            text = { Text("El cuentakilómetros de viaje vuelve a 0,0 km.") },
            confirmButton = { TextButton(onClick = { vm.resetTrip(); confirmReset = false }) { Text("Reiniciar") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancelar") } },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ====================================================================== Dibujo

/** Ángulo (grados, 0 = derecha, sentido horario) para una fracción 0..1 de una escala de 270°. */
private fun angleOf(frac: Float) = 135f + 270f * frac.coerceIn(0f, 1f)

private fun polar(c: Offset, r: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
}

private fun DrawScope.text(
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

internal fun DrawScope.drawCluster(d: DashData, m: TextMeasurer) {
    val w = size.width
    val h = size.height
    // Fondo con un leve resplandor central
    drawRect(Brush.radialGradient(listOf(Color(0xFF141B25), DashBg), Offset(w / 2, h * 0.55f), w * 0.6f))

    val r = minOf(h * 0.42f, w * 0.185f)
    val cy = h * 0.53f
    val left = Offset(w * 0.22f, cy)
    val right = Offset(w * 0.78f, cy)

    // ---------------------------------------------------------------- Tacómetro
    val redFrom = 0.75f
    drawDial(
        m, left, r,
        value = d.rpm, max = d.maxRpm.toFloat(),
        colors = arrayOf(0f to Cyan, 0.45f to Blue, 0.5625f to Amber, 0.75f to Red),
        majorStep = 1000f, minorStep = 500f,
        label = { (it / 1000).toInt().toString() },
        redFrom = redFrom,
    )
    val rpmText = d.rpm?.let { "%d".format((it / 10).toInt() * 10) } ?: "--"
    text(m, rpmText, left + Offset(0f, -r * 0.04f), r * 0.27f, Ink, FontWeight.Light)
    text(m, "r/min", left + Offset(0f, r * 0.17f), r * 0.075f, Dim, spacingPx = r * 0.01f)
    text(m, "x1000", left + Offset(0f, -r * 0.30f), r * 0.07f, Dim, spacingPx = r * 0.01f)
    // Temperatura del refrigerante (sub-escala inferior)
    val tFrac = d.coolant?.let { (it - 40f) / 90f }
    val tColor = when {
        d.coolant == null -> Dim
        d.coolant >= 105f -> Red
        d.coolant < 50f -> ColdBlue
        else -> Ink
    }
    drawSubGauge(m, left, r, tFrac, tColor, "C", "H")
    text(m, "REFRIGERANTE", left + Offset(0f, r * 0.42f), r * 0.058f, Dim, spacingPx = r * 0.012f)
    text(m, d.coolant?.let { "%.0f °C".format(it) } ?: "—", left + Offset(0f, r * 0.56f), r * 0.11f, tColor)

    // ---------------------------------------------------------------- Velocímetro
    val labelStep = if (d.maxSpeed <= 200) 20f else 40f
    drawDial(
        m, right, r,
        value = d.speed, max = d.maxSpeed.toFloat(),
        colors = arrayOf(0f to Cyan, 0.75f to Violet),
        majorStep = labelStep, minorStep = labelStep / 2,
        label = { it.toInt().toString() },
        redFrom = null,
    )
    text(m, d.speed?.let { "%.0f".format(it) } ?: "--", right + Offset(0f, -r * 0.04f), r * 0.40f, Ink, FontWeight.Light)
    text(m, "km/h", right + Offset(0f, r * 0.22f), r * 0.08f, Dim, spacingPx = r * 0.01f)
    // Nivel de combustible (sub-escala inferior)
    val fFrac = d.fuel?.let { it / 100f }
    val fColor = when {
        d.fuel == null -> Dim
        d.fuel <= 12f -> Amber
        else -> Ink
    }
    drawSubGauge(m, right, r, fFrac, fColor, "E", "F")
    text(m, "COMBUSTIBLE", right + Offset(0f, r * 0.42f), r * 0.058f, Dim, spacingPx = r * 0.012f)
    text(m, d.fuel?.let { "%.0f %%".format(it) } ?: "—", right + Offset(0f, r * 0.56f), r * 0.11f, fColor)

    // ---------------------------------------------------------------- Panel central
    val gap = (right.x - r) - (left.x + r)
    val pw = minOf(gap * 0.92f, r * 1.4f)
    val cx = w / 2
    val top = h * 0.07f
    val bottom = h * 0.93f
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0x14FFFFFF), Color(0x05FFFFFF)), top, bottom),
        topLeft = Offset(cx - pw / 2, top), size = Size(pw, bottom - top), cornerRadius = CornerRadius(r * 0.12f),
    )
    drawRoundRect(
        Color(0x1AFFFFFF), topLeft = Offset(cx - pw / 2, top), size = Size(pw, bottom - top),
        cornerRadius = CornerRadius(r * 0.12f), style = Stroke(1.dp.toPx()),
    )
    val unit = minOf(r, pw * 0.75f)
    text(m, d.clock, Offset(cx, h * 0.15f), unit * 0.16f, Ink, FontWeight.Light)
    if (!d.connected) text(m, "SIN CONEXIÓN", Offset(cx, h * 0.24f), unit * 0.07f, Red, FontWeight.Bold, unit * 0.01f)
    divider(cx, h * 0.30f, pw * 0.7f)
    text(m, "VIAJE", Offset(cx, h * 0.37f), unit * 0.07f, Dim, spacingPx = unit * 0.02f)
    text(m, "%.1f".format(d.tripKm), Offset(cx, h * 0.47f), unit * 0.24f, Ink, FontWeight.Light)
    text(m, "km", Offset(cx, h * 0.57f), unit * 0.07f, Dim)
    divider(cx, h * 0.64f, pw * 0.7f)
    var y = h * 0.70f
    d.odometer?.let {
        text(m, "ODÓMETRO  %.0f km".format(it), Offset(cx, y), unit * 0.07f, Dim)
        y += h * 0.07f
    }
    d.volts?.let {
        val c = if (it < 12.0 || it > 15.2) Amber else Dim
        text(m, "BATERÍA  %.1f V".format(it), Offset(cx, y), unit * 0.07f, c)
    }
}

private fun DrawScope.divider(cx: Float, y: Float, width: Float) {
    drawLine(
        Brush.horizontalGradient(listOf(Color.Transparent, Color(0x40FFFFFF), Color.Transparent), cx - width / 2, cx + width / 2),
        Offset(cx - width / 2, y), Offset(cx + width / 2, y), strokeWidth = 1.dp.toPx(),
    )
}

/** Esfera principal: escala de 270°, arco de valor con degradé y resplandor, marcas, números y aguja. */
private fun DrawScope.drawDial(
    m: TextMeasurer,
    c: Offset,
    r: Float,
    value: Float?,
    max: Float,
    colors: Array<Pair<Float, Color>>,
    majorStep: Float,
    minorStep: Float,
    label: (Float) -> String,
    redFrom: Float?,
) {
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
    // Zona roja
    redFrom?.let {
        val rr = r * 0.955f
        drawArc(Red.copy(alpha = 0.85f), angleOf(it), 270f * (1 - it), false,
            Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(r * 0.03f))
    }
    // Arco de valor con degradé (se rota para que el degradé empiece en el 0 de la escala)
    val frac = ((value ?: 0f) / max).coerceIn(0f, 1f)
    if (value != null && frac > 0.002f) {
        val brush = Brush.sweepGradient(*colors, center = c)
        rotate(135f, c) {
            for ((wMul, alpha) in listOf(3.2f to 0.06f, 2.2f to 0.10f, 1.5f to 0.16f)) {
                drawArc(brush, 0f, 270f * frac, false, tl, sz, alpha = alpha, style = Stroke(arcW * wMul))
            }
            drawArc(brush, 0f, 270f * frac, false, tl, sz, style = Stroke(arcW))
        }
    }

    // Marcas y números
    var v = 0f
    while (v <= max + 0.01f) {
        val f = v / max
        val a = angleOf(f)
        val major = (v % majorStep) < 0.01f || (majorStep - v % majorStep) < 0.01f
        val inRed = redFrom != null && f >= redFrom
        val col = if (inRed) Red else if (major) Ink.copy(alpha = 0.9f) else Ink.copy(alpha = 0.4f)
        val r1 = r * 0.97f
        val r2 = if (major) r * 0.88f else r * 0.925f
        drawLine(col, polar(c, r1, a), polar(c, r2, a), strokeWidth = if (major) r * 0.018f else r * 0.009f, cap = StrokeCap.Round)
        if (major) text(m, label(v), polar(c, r * 0.70f, a), r * 0.095f, if (inRed) Red else Ink.copy(alpha = 0.85f))
        v += minorStep
    }

    // Aguja (sólo en el anillo exterior, para dejar libre el centro con los dígitos)
    if (value != null) {
        val a = angleOf(frac)
        val p1 = polar(c, r * 0.76f, a)
        val p2 = polar(c, r * 1.0f, a)
        drawLine(Needle.copy(alpha = 0.25f), p1, p2, strokeWidth = r * 0.07f, cap = StrokeCap.Round)
        drawLine(Needle, p1, p2, strokeWidth = r * 0.024f, cap = StrokeCap.Round)
        drawLine(Color.White, polar(c, r * 0.90f, a), p2, strokeWidth = r * 0.012f, cap = StrokeCap.Round)
    }
}

/** Sub-escala en el hueco inferior de la esfera (temperatura o combustible), de izquierda a derecha. */
private fun DrawScope.drawSubGauge(m: TextMeasurer, c: Offset, r: Float, frac: Float?, color: Color, lo: String, hi: String) {
    val rr = r * 0.86f
    val tl = Offset(c.x - rr, c.y - rr)
    val sz = Size(rr * 2, rr * 2)
    val w = r * 0.045f
    drawArc(Color(0x14FFFFFF), 120f, -60f, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
    // marca de la mitad
    drawLine(Color(0x55FFFFFF), polar(c, rr - w * 1.2f, 90f), polar(c, rr - w * 2.2f, 90f), strokeWidth = r * 0.008f)
    if (frac != null && frac > 0.01f) {
        drawArc(color.copy(alpha = 0.18f), 120f, -60f * frac.coerceIn(0f, 1f), false, tl, sz, style = Stroke(w * 2.4f, cap = StrokeCap.Round))
        drawArc(color, 120f, -60f * frac.coerceIn(0f, 1f), false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
    }
    text(m, lo, polar(c, r * 0.72f, 121f), r * 0.065f, Dim)
    text(m, hi, polar(c, r * 0.72f, 59f), r * 0.065f, if (hi == "H") Red.copy(alpha = 0.8f) else Dim)
}
