package com.elmscanner.app.transport

import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Simulador de un ELM327 conectado a un auto con CAN 11 bits / 500 kbps.
 * Permite probar toda la app sin vehículo. Simula 2 ECUs (motor 7E8 y transmisión 7E9).
 */
class DemoTransport(
    /** Simula un clon que se cuelga con peticiones de varios PIDs a la vez (p. ej. 010C0D). */
    private val hangsOnMultiPid: Boolean = false,
    /** false = simula un clon que no entiende el dígito de "respuesta rápida" (p. ej. 010C1). */
    private val supportsResponseCount: Boolean = true,
) : ObdTransport {
    override val label = "Simulador (demo)"
    var recoveries = 0; private set

    private var headers = false
    private var spaces = true
    private var searched = false
    private var cleared = false
    private val start = System.currentTimeMillis()

    private val enginePids = setOf(
        0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15,
        0x1C, 0x1F, 0x20, 0x21, 0x2F, 0x30, 0x31, 0x33, 0x40, 0x42, 0x46, 0x49, 0x51, 0x5C,
    )
    private val transPids = setOf(0x01, 0x0D)

    override suspend fun open() { delay(400) }
    override fun close() {}
    override suspend fun recover() { recoveries++ }

    override suspend fun exchange(command: String, timeoutMs: Long): String {
        delay(25)
        var cmd = command.replace(" ", "").uppercase()
        var onlyFirst = false
        if (!cmd.startsWith("AT") && cmd.length % 2 == 1 && cmd.length >= 5) {
            // Último dígito = cantidad de respuestas esperadas
            if (!supportsResponseCount) return "?\r\r"
            cmd = cmd.dropLast(1)
            onlyFirst = true
        }
        if (hangsOnMultiPid && cmd.startsWith("01") && cmd.length > 4) throw ObdTimeoutException(command)
        val reply = if (cmd.startsWith("AT")) at(cmd) else obd(cmd, onlyFirst)
        return reply + "\r\r"
    }

    private fun at(cmd: String): String = when {
        cmd == "ATZ" -> { headers = false; spaces = true; searched = false; "\r\rELM327 v1.5" }
        cmd == "ATI" -> "ELM327 v1.5"
        cmd == "ATRV" -> "%.1fV".format(if (t() > 3) 14.1 else 12.5)
        cmd == "ATDPN" -> "A6"
        cmd == "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
        cmd.startsWith("ATH") -> { headers = cmd.endsWith("1"); "OK" }
        cmd.startsWith("ATS") && cmd.length == 4 -> { spaces = cmd.endsWith("1"); "OK" }
        cmd.startsWith("ATSP") -> { searched = false; "OK" }
        else -> "OK"
    }

    private fun t() = (System.currentTimeMillis() - start) / 1000.0

    private fun obd(cmd: String, onlyFirst: Boolean = false): String {
        val bytes = cmd.chunked(2).mapNotNull { it.toIntOrNull(16) }
        if (bytes.isEmpty()) return "?"
        val prefix = if (!searched) { searched = true; "SEARCHING...\r" } else ""
        val responses = mutableListOf<Pair<String, List<Int>>>()

        engine(bytes)?.let { responses += "7E8" to it }
        trans(bytes)?.let { responses += "7E9" to it }

        if (onlyFirst && responses.size > 1) responses.subList(1, responses.size).clear()
        if (responses.isEmpty()) return prefix + "NO DATA"
        return prefix + responses.flatMap { (h, p) -> frames(h, p) }.joinToString("\r")
    }

    // ---------------- ECU motor ----------------
    private fun engine(b: List<Int>): List<Int>? {
        val mode = b[0]
        return when (mode) {
            0x01 -> {
                val out = mutableListOf(0x41)
                for (pid in b.drop(1)) {
                    val v = pidValue(pid, enginePids) ?: continue
                    out += pid; out += v
                }
                if (out.size == 1) null else out
            }
            0x02 -> {
                val pid = b.getOrNull(1) ?: return null
                when (pid) {
                    0x00 -> listOf(0x42, 0x00, 0x00) + bitmap(0x00, setOf(0x02, 0x04, 0x05, 0x0C, 0x0D, 0x0F, 0x11))
                    0x02 -> listOf(0x42, 0x02, 0x00, 0x03, 0x01)
                    0x04 -> listOf(0x42, 0x04, 0x00, 0x8C)
                    0x05 -> listOf(0x42, 0x05, 0x00, 0x7B)
                    0x0C -> listOf(0x42, 0x0C, 0x00, 0x0D, 0x48)
                    0x0D -> listOf(0x42, 0x0D, 0x00, 0x3C)
                    0x0F -> listOf(0x42, 0x0F, 0x00, 0x46)
                    0x11 -> listOf(0x42, 0x11, 0x00, 0x40)
                    else -> null
                }
            }
            0x03 -> if (cleared) listOf(0x43, 0x00) else listOf(0x43, 0x02, 0x03, 0x01, 0x04, 0x20)
            0x07 -> listOf(0x47, 0x01, 0x01, 0x71)
            0x0A -> if (cleared) listOf(0x4A, 0x00) else listOf(0x4A, 0x01, 0x04, 0x20)
            0x04 -> { cleared = true; listOf(0x44) }
            0x06 -> mode06(b.getOrNull(1) ?: return null)
            0x09 -> when (b.getOrNull(1)) {
                0x00 -> listOf(0x49, 0x00) + bitmap(0x00, setOf(0x02, 0x04, 0x06, 0x0A))
                0x02 -> listOf(0x49, 0x02, 0x01) + ascii("1HGCM82633A004352", 17)
                0x04 -> listOf(0x49, 0x04, 0x01) + ascii("37805-RNA-A830", 16)
                0x06 -> listOf(0x49, 0x06, 0x01, 0x24, 0x1A, 0x3F, 0x8C)
                0x0A -> listOf(0x49, 0x0A, 0x01) + ascii("ECM-EngineControl", 20)
                else -> null
            }
            else -> null
        }
    }

    private fun trans(b: List<Int>): List<Int>? = when (b[0]) {
        0x01 -> {
            val out = mutableListOf(0x41)
            for (pid in b.drop(1)) {
                val v = pidValue(pid, transPids) ?: continue
                out += pid; out += v
            }
            if (out.size == 1) null else out
        }
        0x03 -> listOf(0x43, 0x00)
        0x09 -> when (b.getOrNull(1)) {
            0x00 -> listOf(0x49, 0x00) + bitmap(0x00, setOf(0x0A))
            0x0A -> listOf(0x49, 0x0A, 0x01) + ascii("TCM-TransmissionCtl", 20)
            else -> null
        }
        else -> null
    }

    private fun mode06(mid: Int): List<Int>? = when (mid) {
        0x00 -> listOf(0x46, 0x00) + bitmap(0x00, setOf(0x01, 0x20))
        0x20 -> listOf(0x46, 0x20) + bitmap(0x20, setOf(0x21, 0x40))
        0x40 -> listOf(0x46, 0x40) + bitmap(0x40, setOf(0x41))
        // MID TID UAS valor(2) min(2) max(2)
        0x01 -> listOf(0x46, 0x01, 0x01, 0x0A, 0x0D, 0x05, 0x00, 0x00, 0x11, 0x94,
            0x01, 0x02, 0x0A, 0x01, 0x90, 0x00, 0x00, 0x05, 0xDC)
        0x21 -> listOf(0x46, 0x21, 0x80, 0x01, 0x00, 0x5A, 0x00, 0x00, 0x00, 0xB4)
        0x41 -> listOf(0x46, 0x41, 0x81, 0x10, 0x02, 0x40, 0x00, 0x00, 0x01, 0xF4)
        else -> null
    }

    private fun pidValue(pid: Int, supported: Set<Int>): List<Int>? {
        if (pid % 0x20 == 0) {
            if (pid != 0 && pid !in supported) return null
            return bitmap(pid, supported)
        }
        if (pid !in supported) return null
        val time = t()
        val phase = (sin(time / 6.0 * 2 * PI / 3) + 1) / 2 // 0..1
        val rpm = 780 + 2600 * phase
        val coolant = minOf(91.0, 45 + time * 1.5)
        return when (pid) {
            0x01 -> if (cleared) listOf(0x00, 0x07, 0x65, 0x65) else listOf(0x82, 0x07, 0x65, 0x04)
            0x03 -> listOf(0x02, 0x00)
            0x04 -> listOf((20 + 50 * phase).toInt() * 255 / 100)
            0x05 -> listOf((coolant + 40).toInt())
            0x06 -> listOf((128 + 4 * sin(time * 3)).toInt())
            0x07 -> listOf(128 + 16) // LTFT +12.5 %
            0x0B -> listOf((30 + 60 * phase).toInt())
            0x0C -> { val v = (rpm * 4).toInt(); listOf(v shr 8, v and 0xFF) }
            0x0D -> listOf((phase * 90).toInt())
            0x0E -> listOf(((10 + 20 * phase) + 64).toInt() * 2)
            0x0F -> listOf(28 + 40)
            0x10 -> { val v = ((3 + 40 * phase) * 100).toInt(); listOf(v shr 8, v and 0xFF) }
            0x11 -> listOf((15 + 60 * phase).toInt() * 255 / 100)
            0x13 -> listOf(0x03)
            0x14 -> listOf((0.45 + 0.4 * sin(time * 7)).times(200).toInt(), 0x80)
            0x15 -> listOf(140, 0xFF)
            0x1C -> listOf(0x06)
            0x1F -> { val v = time.toInt(); listOf(v shr 8 and 0xFF, v and 0xFF) }
            0x21 -> if (cleared) listOf(0, 0) else listOf(0x00, 0x2A)
            0x2F -> listOf(0x9A)
            0x30 -> if (cleared) listOf(0) else listOf(0xFF)
            0x31 -> if (cleared) listOf(0, 0) else listOf(0x1F, 0x40)
            0x33 -> listOf(101)
            0x42 -> { val v = ((if (time > 3) 14.1 else 12.5) * 1000).toInt(); listOf(v shr 8, v and 0xFF) }
            0x46 -> listOf(24 + 40)
            0x49 -> listOf((10 + 40 * phase).toInt() * 255 / 100)
            0x51 -> listOf(0x01)
            0x5C -> listOf((coolant - 5 + 40).toInt())
            else -> null
        }
    }

    private fun bitmap(base: Int, supported: Set<Int>): List<Int> {
        val bytes = IntArray(4)
        for (i in 0 until 32) if (base + i + 1 in supported) bytes[i / 8] = bytes[i / 8] or (0x80 shr (i % 8))
        return bytes.toList()
    }

    private fun ascii(s: String, len: Int) = s.padEnd(len, '\u0000').take(len).map { it.code }

    /** Formatea como lo haría el ELM327: con cabecera y tramas ISO-TP si ATH1. */
    private fun frames(header: String, payload: List<Int>): List<String> {
        val sep = if (spaces) " " else ""
        fun hex(l: List<Int>) = l.joinToString(sep) { "%02X".format(it) }
        if (!headers) return listOf(hex(payload))
        if (payload.size <= 7) {
            return listOf(header + sep + hex((listOf(payload.size) + payload).padTo8()))
        }
        val out = mutableListOf<String>()
        out += header + sep + hex(listOf(0x10 or (payload.size shr 8), payload.size and 0xFF) + payload.take(6))
        var rest = payload.drop(6)
        var seq = 1
        while (rest.isNotEmpty()) {
            out += header + sep + hex((listOf(0x20 or (seq and 0x0F)) + rest.take(7)).padTo8())
            rest = rest.drop(7); seq++
        }
        return out
    }

    private fun List<Int>.padTo8() = this + List((8 - size).coerceAtLeast(0)) { 0x55 }
}
