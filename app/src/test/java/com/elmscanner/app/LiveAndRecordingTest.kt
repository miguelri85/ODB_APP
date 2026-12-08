package com.elmscanner.app

import com.elmscanner.app.elm.Elm327
import com.elmscanner.app.log.CsvRecorder
import com.elmscanner.app.obd.ObdService
import com.elmscanner.app.obd.PollPlanner
import com.elmscanner.app.obd.TripMeter
import com.elmscanner.app.transport.DemoTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringWriter

class LiveAndRecordingTest {

    @Test
    fun plannerReadsFastPidsEveryCycleAndSlowOnesSpread() {
        val p = PollPlanner(slowPeriodMs = 2000)
        val all = listOf(0x0C, 0x0D, 0x05, 0x2F, 0x42) // RPM, velocidad + 3 lentos
        var t = 10_000L
        val first = p.next(all, t)
        assertEquals(listOf(0x0C, 0x0D, 0x05), first) // rápidos + un solo lento
        t += 100; assertEquals(listOf(0x0C, 0x0D, 0x2F), p.next(all, t))
        t += 100; assertEquals(listOf(0x0C, 0x0D, 0x42), p.next(all, t))
        t += 100; assertEquals(listOf(0x0C, 0x0D), p.next(all, t)) // ningún lento vencido
        t = 12_000L; assertEquals(listOf(0x0C, 0x0D, 0x05), p.next(all, t)) // 2 s después vuelve a tocar
    }

    @Test
    fun plannerWithOnlySlowPidsReadsAllDue() {
        val p = PollPlanner(slowPeriodMs = 2000)
        assertEquals(listOf(0x05, 0x2F), p.next(listOf(0x05, 0x2F), 10_000))
        assertTrue(p.next(listOf(0x05, 0x2F), 10_500).isEmpty())
    }

    @Test
    fun tripMeterIntegratesSpeed() {
        val m = TripMeter()
        var t = 0L
        m.add(60.0, t)
        repeat(60) { t += 1000; m.add(60.0, t) } // 60 km/h durante 1 minuto = 1 km
        assertEquals(1.0, m.km, 1e-9)
        t += 30_000; m.add(60.0, t) // hueco de 30 s sin datos: no se cuenta
        assertEquals(1.0, m.km, 1e-9)
        m.reset()
        assertEquals(0.0, m.km, 0.0)
    }

    @Test
    fun csvRecorderWritesHeaderRowsAndMarks() {
        val out = StringWriter()
        val r = CsvRecorder(out, listOf(0x0C, 0x05), 1_000L, listOf("Inicio" to "27/11/2026 10:00", "Nota" to "tirón, en 3ª"))
        r.row(1_000L, mapOf(0x0C to 850.0, 0x05 to 88.0))
        r.mark()
        r.row(1_250L, mapOf(0x0C to 2400.0))
        r.close()
        r.row(2_000L, mapOf(0x0C to 1.0)) // después de cerrar se ignora
        val lines = out.toString().trim().lines()
        assertEquals("# Inicio: 27/11/2026 10:00", lines[1])
        assertEquals("# Nota: tirón en 3ª", lines[2]) // las comas se quitan para no romper el CSV
        assertTrue(lines[3].startsWith("fecha_hora,tiempo_s,evento,RPM"))
        assertTrue(lines[4].endsWith(",0.00,,850,88"))
        assertTrue(lines[5].endsWith(",0.25,MARCA 1,2400,"))
        assertEquals(6, lines.size)
        assertEquals(2, r.rows)
    }

    @Test
    fun fastResponseIsUsedWhenSupported() = runBlocking {
        val t = DemoTransport()
        t.open()
        val elm = Elm327(t).also { it.initialize() }
        val obd = ObdService(elm)
        assertTrue(obd.probeFastResponse())
        val v = obd.readPids(listOf(0x0C, 0x0D, 0x05))
        assertEquals(setOf(0x0C, 0x0D, 0x05), v.keys)
    }

    @Test
    fun cloneWithoutFastResponseStillWorks() = runBlocking {
        val t = DemoTransport(hangsOnMultiPid = true, supportsResponseCount = false)
        t.open()
        val elm = Elm327(t).also { it.initialize() }
        val obd = ObdService(elm)
        assertFalse(obd.probeFastResponse())
        val v = obd.readPids(listOf(0x0C, 0x0D, 0x05, 0x2F))
        assertEquals(setOf(0x0C, 0x0D, 0x05, 0x2F), v.keys)
    }
}
