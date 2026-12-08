package com.elmscanner.app

import com.elmscanner.app.elm.Elm327
import com.elmscanner.app.obd.ObdService
import com.elmscanner.app.transport.DemoTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reproduce el fallo visto con un clon ELM327 real: la petición múltiple "010C0D05041142"
 * nunca recibía respuesta y la app daba la conexión por perdida.
 */
class CloneAdapterTest {

    @Test
    fun liveDataFallsBackToSinglePidsWhenMultiPidHangs() = runBlocking {
        val t = DemoTransport(hangsOnMultiPid = true)
        t.open()
        val elm = Elm327(t)
        elm.initialize()
        val obd = ObdService(elm)

        val pids = listOf(0x0C, 0x0D, 0x05, 0x04, 0x11, 0x42)
        // Primera lectura: la petición múltiple se cuelga, se recupera el adaptador y se lee uno por uno
        val first = obd.readPids(pids)
        assertEquals(pids.toSet(), first.keys)
        assertEquals(1, t.recoveries)

        // Lecturas siguientes: ya no se intenta la petición múltiple
        repeat(3) { assertEquals(pids.toSet(), obd.readPids(pids).keys) }
        assertEquals(1, t.recoveries)
        assertTrue(first[0x0C]!! in 700.0..3500.0)
    }
}
