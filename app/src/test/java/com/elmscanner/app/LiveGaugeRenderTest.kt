package com.elmscanner.app

import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.elmscanner.app.obd.Pids
import com.elmscanner.app.ui.LiveGauge
import com.elmscanner.app.ui.gaugeSpec
import com.elmscanner.app.ui.niceStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Dibuja los relojes de la pestaña "En vivo" en la PC y los guarda en app/build/renders/, para revisar el diseño.
 * También recorre todos los PIDs numéricos para comprobar que ninguna escala falle.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-port-xhdpi")
class LiveGaugeRenderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun save(name: String) {
        val bmp = rule.runOnIdle {
            val v = rule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/renders").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun liveGauges() {
        // pid, valor, mín, máx de la sesión (null = sin lectura todavía)
        val rows = listOf(
            listOf(Triple(0x0C, 2350.0, 760.0 to 4120.0), Triple(0x0D, 64.0, 0.0 to 97.0)),
            listOf(Triple(0x05, 108.0, 71.0 to 108.0), Triple(0x04, 37.6, 12.0 to 81.0)),
            listOf(Triple(0x06, -4.7, -9.4 to 6.3), Triple(0x42, 14.12, 12.4 to 14.3)),
            listOf(Triple(0x2F, 9.0, 9.0 to 9.4), Triple(0x10, null, null)),
        )
        rule.setContent {
            Column(
                Modifier.width(400.dp).background(Color(0xFF101418)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (pid, v, mm) ->
                            LiveGauge(Pids.byId.getValue(pid), v, mm, 8000, 200, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        save("relojes_en_vivo")
    }

    @Test
    fun everyPidHasAUsableScale() {
        for (d in Pids.all.filter { it.numeric }) {
            val s = gaugeSpec(d, 8000, 200)
            assertTrue("${d.shortName}: escala vacía", s.max > s.min)
            val ticks = ((s.max - s.min) / s.minor).toInt()
            assertTrue("${d.shortName}: $ticks marcas", ticks in 2..40)
        }
    }

    @Test
    fun niceSteps() {
        assertEquals(25f, niceStep(25f))
        assertEquals(50f, niceStep(32f))
        assertEquals(0.5f, niceStep(0.32f))
        assertEquals(2000f, niceStep(1300f))
    }
}
