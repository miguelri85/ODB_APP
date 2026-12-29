package com.elmscanner.app

import android.content.ActivityNotFoundException
import android.content.Intent
import org.robolectric.RuntimeEnvironment
import com.elmscanner.app.ui.ShareTarget
import com.elmscanner.app.ui.StorageTarget
import com.elmscanner.app.ui.launchSafely
import com.elmscanner.app.ui.saveToStorage
import com.elmscanner.app.ui.shareFile
import com.elmscanner.app.ui.startSafely
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Guardar / enviar registros: en un equipo sin la app necesaria (sin selector de archivos, sin WhatsApp…)
 * la app debe mostrar un mensaje en vez de cerrarse.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportTest {
    private val app = RuntimeEnvironment.getApplication()
    private lateinit var csv: File

    @Before
    fun setUp() {
        // Como en un equipo real: startActivity sin ninguna app que lo atienda tira ActivityNotFoundException
        shadowOf(app).checkActivities(true)
        csv = File(app.filesDir, "logs/diagnostico_20261229_101500.csv").apply {
            parentFile!!.mkdirs()
            writeText("# ELM Scanner\nfecha_hora,tiempo_s,evento,RPM (rpm)\n2026-12-29 10:15:00.000,0.00,,812\n")
        }
    }

    @Test
    fun missingFilePickerDoesNotCrash() {
        val msg = launchSafely { throw ActivityNotFoundException("No Activity found to handle CREATE_DOCUMENT") }
        assertNotNull(msg)
    }

    @Test
    fun startActivityWithoutHandlerReturnsMessage() {
        assertNotNull(startSafely(app, Intent("com.elmscanner.NADA")))
    }

    @Test
    fun whatsappNotInstalledReturnsMessage() {
        assertEquals("WhatsApp no está instalado en este equipo", shareFile(app, csv, "s", "b", ShareTarget.WHATSAPP))
    }

    @Test
    fun saveToRemovableFolder() = runBlocking {
        val usb = File(app.cacheDir, "usb/ElmScanner")
        val n = saveToStorage(app, listOf(csv), StorageTarget("USB", true, volume = null, legacyDir = usb))
        assertEquals(1, n)
        assertEquals(csv.readText(), File(usb, csv.name).readText())
    }

    @Test
    fun saveReportsFailureInsteadOfThrowing() = runBlocking {
        val n = saveToStorage(app, listOf(File(app.filesDir, "no_existe.csv")), StorageTarget("USB", true, null, File(app.cacheDir, "usb2")))
        assertEquals(0, n)
    }
}
