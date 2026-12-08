package com.elmscanner.app

import com.elmscanner.app.elm.Elm327
import com.elmscanner.app.obd.AnalysisInput
import com.elmscanner.app.obd.Analyzer
import com.elmscanner.app.obd.DtcKind
import com.elmscanner.app.obd.ObdService
import com.elmscanner.app.transport.DemoTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recorre todo el flujo de la app contra el simulador ELM327. */
class DemoFlowTest {

    @Test
    fun fullDiagnosticFlow() = runBlocking {
        val t = DemoTransport()
        t.open()
        val elm = Elm327(t)
        elm.initialize()
        assertEquals('6', elm.protocolNumber)
        assertTrue(elm.isCan)

        val obd = ObdService(elm)
        val sup = obd.supportedPids(1)
        assertEquals(2, sup.size) // motor + transmisión
        assertTrue(0x0C in sup.values.first())
        assertTrue(0x5C in sup.values.first()) // rango 0x40-0x60

        val live = obd.readPids(listOf(0x0C, 0x0D, 0x05, 0x04, 0x11, 0x42, 0x0F, 0x10))
        assertEquals(8, live.size)
        assertTrue(live[0x0C]!! in 700.0..3500.0)

        val stored = obd.readDtcs(DtcKind.STORED)
        assertEquals(listOf("P0301", "P0420"), stored.map { it.code })
        assertEquals(listOf("P0171"), obd.readDtcs(DtcKind.PENDING).map { it.code })

        val mon = obd.monitorStatus()
        assertNotNull(mon)
        assertTrue(mon!!.milOn)
        assertEquals(2, mon.dtcCount)

        val info = obd.vehicleInfo()
        assertEquals("1HGCM82633A004352", info.vin)
        assertEquals(2, info.ecuNames.size)

        val ff = obd.freezeFrame()
        assertEquals("P0301", ff?.dtc)
        assertTrue(ff!!.values.isNotEmpty())

        val m6 = obd.mode06()
        assertTrue(m6.size >= 3)
        assertTrue(m6.any { !it.passed })

        val findings = Analyzer.analyze(AnalysisInput(mon, stored, live + obd.readPids(listOf(0x06, 0x07)), 14.1, emptyList()))
        assertTrue(findings.any { it.title.contains("Check Engine") })
        assertTrue(findings.any { it.title.contains("largo plazo") }) // LTFT +12.5 % en el simulador

        assertTrue(obd.clearDtcs())
        assertTrue(obd.readDtcs(DtcKind.STORED).isEmpty())
        assertFalse(obd.monitorStatus()!!.milOn)
    }
}
