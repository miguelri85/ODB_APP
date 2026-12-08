package com.elmscanner.app

import com.elmscanner.app.elm.ResponseParser
import com.elmscanner.app.obd.DtcDatabase
import com.elmscanner.app.obd.DtcDecoder
import com.elmscanner.app.obd.Mode06
import com.elmscanner.app.obd.Pids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {

    @Test
    fun decodesDtcCodes() {
        assertEquals("P0301", DtcDecoder.decode(0x03, 0x01))
        assertEquals("P0420", DtcDecoder.decode(0x04, 0x20))
        assertEquals("C0035", DtcDecoder.decode(0x40, 0x35))
        assertEquals("B1234", DtcDecoder.decode(0x92, 0x34))
        assertEquals("U0100", DtcDecoder.decode(0xC1, 0x00))
    }

    @Test
    fun describesCommonCodes() {
        assertTrue(DtcDatabase.describe("P0301").contains("cilindro 1"))
        assertTrue(DtcDatabase.describe("P0212").contains("cilindro 12"))
        assertTrue(DtcDatabase.describe("P0171").contains("pobre"))
        assertTrue(DtcDatabase.describe("P1234").contains("fabricante"))
    }

    @Test
    fun cleansSearchingAndEcho() {
        val raw = "0100\rSEARCHING...\r7E8064100BE3FA813\r\r"
        assertEquals(listOf("7E8064100BE3FA813"), ResponseParser.cleanLines(raw, "0100"))
    }

    @Test
    fun parsesCanSingleFrameWithPadding() {
        val msgs = ResponseParser.parse(listOf("7E804410C1AF8AAAAAA"), '6')
        assertEquals(1, msgs.size)
        assertEquals("7E8", msgs[0].header)
        assertEquals(listOf(0x41, 0x0C, 0x1A, 0xF8), msgs[0].data.toList())
        val rpm = Pids.byId[0x0C]!!.decode!!(intArrayOf(0x1A, 0xF8))
        assertEquals(1726.0, rpm, 0.01)
    }

    @Test
    fun reassemblesCanMultiFrameVin() {
        val lines = listOf(
            "7E81014490201314847",
            "7E821434D3832363333",
            "7E82241303034333532",
        )
        val msgs = ResponseParser.parse(lines, '6')
        assertEquals(1, msgs.size)
        val d = msgs[0].data
        assertEquals(20, d.size)
        val vin = d.drop(3).map { it.toChar() }.joinToString("")
        assertEquals("1HGCM82633A004352", vin)
    }

    @Test
    fun parsesTwoEcusSeparately() {
        val lines = listOf("7E9" + "06" + "410000000001", "7E8" + "06" + "4100BE3FA813")
        val msgs = ResponseParser.parse(lines, '6')
        assertEquals(listOf("7E8", "7E9"), msgs.map { it.header })
        assertTrue(msgs[0].ecu.startsWith("Motor"))
    }

    @Test
    fun parsesCan29Bit() {
        val msgs = ResponseParser.parse(listOf("18DAF11003410D3C"), '8')
        assertTrue(msgs[0].ecu.startsWith("Motor"))
        assertEquals(listOf(0x41, 0x0D, 0x3C), msgs[0].data.toList())
    }

    @Test
    fun parsesLegacyIso9141() {
        // 48 6B 10 | 41 0C 1A F8 | checksum
        val msgs = ResponseParser.parse(listOf("486B10410C1AF8AB"), '3')
        assertEquals(listOf(0x41, 0x0C, 0x1A, 0xF8), msgs[0].data.toList())
        assertEquals("10", msgs[0].header)
    }

    @Test
    fun detectsErrors() {
        assertNotNull(ResponseParser.errorFor("UNABLE TO CONNECT"))
        assertNotNull(ResponseParser.errorFor("?"))
        assertTrue(ResponseParser.isNoData("NO DATA"))
        assertEquals(null, ResponseParser.errorFor("7E8064100BE3FA813"))
    }

    @Test
    fun parsesMode06() {
        val data = intArrayOf(0x46, 0x21, 0x80, 0x01, 0x00, 0x5A, 0x00, 0x00, 0x00, 0xB4,
            0x41, 0x81, 0x10, 0x02, 0x40, 0x00, 0x00, 0x01, 0xF4)
        val r = Mode06.parse(data)
        assertEquals(2, r.size)
        assertTrue(r[0].passed)
        assertFalse(r[1].passed)
    }
}
