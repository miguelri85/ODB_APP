package com.elmscanner.app

import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.elmscanner.app.ui.screens.DashData
import com.elmscanner.app.ui.screens.drawCluster
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Dibuja el tablero en la PC (sin teléfono) y lo guarda como imagen en app/build/renders/,
 * para revisar el diseño. También comprueba que el dibujo no falle con datos faltantes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w820dp-h380dp-land-xhdpi")
class DashboardRenderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, data: DashData) {
        rule.setContent {
            val m = rememberTextMeasurer(96)
            Canvas(Modifier.size(820.dp, 380.dp).background(Color.Black)) { drawCluster(data, m) }
        }
        val bmp = rule.runOnIdle {
            val v = rule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/renders").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun driving() = render(
        "tablero_manejando",
        DashData(
            rpm = 3150f, speed = 87f, coolant = 91f, fuel = 62f, volts = 14.1, odometer = 84512.0,
            tripKm = 128.4, clock = "14:32", maxRpm = 8000, maxSpeed = 200, connected = true,
        ),
    )

    @Test
    fun redlineLowFuelNoOdometer() = render(
        "tablero_zona_roja",
        DashData(
            rpm = 6600f, speed = 168f, coolant = 108f, fuel = 9f, volts = null, odometer = null,
            tripKm = 3.7, clock = "09:05", maxRpm = 8000, maxSpeed = 240, connected = true,
        ),
    )

    @Test
    fun disconnected() = render(
        "tablero_sin_conexion",
        DashData(
            rpm = null, speed = null, coolant = null, fuel = null, volts = null, odometer = null,
            tripKm = 0.0, clock = "22:10", maxRpm = 6000, maxSpeed = 160, connected = false,
        ),
    )
}
