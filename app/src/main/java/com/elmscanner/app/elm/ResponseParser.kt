package com.elmscanner.app.elm

/** Mensaje completo (ya reensamblado) recibido de una ECU. data[0] = servicio + 0x40. */
class EcuMessage(val header: String, val ecu: String, val data: IntArray) {
    fun isResponseTo(service: Int) = data.isNotEmpty() && data[0] == service + 0x40
    override fun toString() = "$ecu: " + data.joinToString(" ") { "%02X".format(it) }
}

class ObdException(message: String) : Exception(message)

/**
 * Convierte las líneas de texto del ELM327 (con ATH1 y ATS0) en mensajes por ECU.
 * Funciones puras para poder probarlas sin hardware.
 */
object ResponseParser {

    private val SKIP_PREFIXES = listOf("SEARCHING", "OK")

    private val ERRORS = linkedMapOf(
        "UNABLE TO CONNECT" to "No se pudo conectar con la ECU (¿contacto en ON?)",
        "CAN ERROR" to "Error de bus CAN",
        "BUS ERROR" to "Error de bus",
        "BUS BUSY" to "Bus ocupado",
        "FB ERROR" to "Error de realimentación del bus",
        "DATA ERROR" to "Error de datos",
        "<DATA ERROR" to "Error de datos",
        "<RX ERROR" to "Error de recepción",
        "STOPPED" to "Comando interrumpido",
        "BUFFER FULL" to "Buffer del adaptador lleno",
        "LV RESET" to "Adaptador reiniciado por bajo voltaje",
        "ACT ALERT" to "Adaptador en reposo",
        "ERROR" to "Error del adaptador",
        "?" to "Comando no reconocido por el adaptador",
    )

    /** Separa en líneas, elimina eco, "SEARCHING...", "BUS INIT", etc. */
    fun cleanLines(raw: String, command: String): List<String> {
        val cmd = command.replace(" ", "")
        return raw.split('\r', '\n')
            .map { line -> line.filter { it >= ' ' }.trim() }
            .filter { it.isNotEmpty() }
            .filter { !it.replace(" ", "").equals(cmd, ignoreCase = true) }
            .filter { line -> SKIP_PREFIXES.none { line.startsWith(it) } }
            .filter { !(it.startsWith("BUS INIT") && !it.contains("ERROR")) }
    }

    fun errorFor(line: String): String? {
        val l = line.uppercase()
        if (l.startsWith("BUS INIT") && l.contains("ERROR")) return "Error al iniciar el bus"
        return ERRORS.entries.firstOrNull { l == it.key || (it.key.length > 2 && l.startsWith(it.key)) }?.value
    }

    fun isNoData(line: String) = line.replace(" ", "").uppercase().startsWith("NODATA")

    fun isCan(protocol: Char) = protocol in '6'..'9' || protocol in 'A'..'C'

    fun hexBytes(s: String): IntArray? {
        if (s.isEmpty() || s.length % 2 != 0) return null
        if (!s.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) return null
        return IntArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    /**
     * @param lines    líneas ya limpias (sin errores ni NO DATA)
     * @param protocol número de protocolo devuelto por ATDPN (sin la 'A')
     */
    fun parse(lines: List<String>, protocol: Char): List<EcuMessage> {
        val hex = lines.map { it.replace(" ", "").uppercase() }
            .filter { l -> l.all { it.isDigit() || it in 'A'..'F' } }
        return if (isCan(protocol)) parseCan(hex, if (protocol == '8' || protocol == '9') 8 else 3)
        else parseLegacy(hex)
    }

    /** CAN ISO 15765-4: reensambla ISO-TP (trama única, primera trama y consecutivas). */
    private fun parseCan(lines: List<String>, headerLen: Int): List<EcuMessage> {
        class Pending(val expected: Int, val bytes: MutableList<Int>)

        val multi = LinkedHashMap<String, Pending>()
        val out = mutableListOf<EcuMessage>()

        for (line in lines) {
            if (line.length < headerLen + 2) continue
            val header = line.substring(0, headerLen)
            val bytes = hexBytes(line.substring(headerLen)) ?: continue
            val pci = bytes[0]
            when (pci shr 4) {
                0 -> {
                    val len = pci and 0x0F
                    out += EcuMessage(header, ecuName(header), bytes.drop(1).take(len).toIntArray())
                }
                1 -> {
                    if (bytes.size < 2) continue
                    val len = ((pci and 0x0F) shl 8) or bytes[1]
                    multi[header] = Pending(len, bytes.drop(2).toMutableList())
                }
                2 -> multi[header]?.bytes?.addAll(bytes.drop(1))
            }
        }
        for ((header, p) in multi) {
            out += EcuMessage(header, ecuName(header), p.bytes.take(p.expected).toIntArray())
        }
        return out.sortedBy { it.header }
    }

    /** J1850 / ISO 9141 / KWP2000: 3 bytes de cabecera + datos + checksum. */
    private fun parseLegacy(lines: List<String>): List<EcuMessage> {
        val out = mutableListOf<EcuMessage>()
        for (line in lines) {
            val bytes = hexBytes(line) ?: continue
            if (bytes.size < 5) continue
            val header = "%02X".format(bytes[2])
            out += EcuMessage(header, ecuName(header), bytes.copyOfRange(3, bytes.size - 1))
        }
        return out.sortedBy { it.header }
    }

    fun ecuName(header: String): String {
        val h = header.uppercase()
        val src = if (h.length == 8) h.takeLast(2) else h
        return when (src) {
            "7E8", "10" -> "Motor ($src)"
            "7E9", "18" -> "Transmisión ($src)"
            else -> "ECU $src"
        }
    }
}
