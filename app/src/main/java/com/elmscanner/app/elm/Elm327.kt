package com.elmscanner.app.elm

import com.elmscanner.app.transport.ObdTimeoutException
import com.elmscanner.app.transport.ObdTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Controlador del chip ELM327: inicialización, comandos AT y consultas OBD. */
class Elm327(
    private val transport: ObdTransport,
    private val logger: (String) -> Unit = {},
) {
    private val mutex = Mutex()

    var version = ""; private set
    var protocolNumber = '0'; private set
    var protocolName = ""; private set
    val isCan get() = ResponseParser.isCan(protocolNumber)

    /** Envía un comando crudo y devuelve el texto (sin el prompt '>'). */
    suspend fun send(command: String, timeoutMs: Long = DEFAULT_TIMEOUT): String = mutex.withLock {
        logger("> $command")
        val r = try {
            transport.exchange(command, timeoutMs)
        } catch (e: ObdTimeoutException) {
            logger("< (sin respuesta en ${timeoutMs} ms)")
            transport.recover()
            throw e
        }
        logger("< " + r.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | "))
        r
    }

    suspend fun initialize() {
        send("ATZ", 5000)
        delay(300)
        send("ATE0")
        version = ResponseParser.cleanLines(send("ATI"), "ATI").joinToString(" ")
        for (cmd in listOf("ATL0", "ATS0", "ATH1", "ATAT1", "ATSP0")) send(cmd)

        // La primera consulta dispara la búsqueda automática de protocolo
        val lines = ResponseParser.cleanLines(send("0100", 20_000), "0100")
        val data = lines.filter { ResponseParser.errorFor(it) == null && !ResponseParser.isNoData(it) }
        if (data.isEmpty()) {
            val err = lines.firstNotNullOfOrNull { ResponseParser.errorFor(it) }
                ?: if (lines.any { ResponseParser.isNoData(it) }) "La ECU no envió datos" else "Sin respuesta"
            throw ObdException("$err. Verifica que el contacto esté en ON y el adaptador bien conectado.")
        }
        protocolNumber = ResponseParser.cleanLines(send("ATDPN"), "ATDPN")
            .firstOrNull()?.trim()?.lastOrNull()?.uppercaseChar() ?: '0'
        protocolName = ResponseParser.cleanLines(send("ATDP"), "ATDP").joinToString(" ").removePrefix("AUTO, ")
    }

    /** Consulta OBD (p.ej. "010C"). Devuelve lista vacía si la ECU responde NO DATA. */
    suspend fun query(command: String, timeoutMs: Long = DEFAULT_TIMEOUT): List<EcuMessage> {
        val lines = ResponseParser.cleanLines(send(command, timeoutMs), command)
        val errors = mutableListOf<String>()
        val data = mutableListOf<String>()
        for (l in lines) {
            if (ResponseParser.isNoData(l)) continue
            val e = ResponseParser.errorFor(l)
            if (e != null) errors += e else data += l
        }
        if (data.isEmpty() && errors.isNotEmpty()) throw ObdException(errors.first())
        return ResponseParser.parse(data, protocolNumber)
    }

    suspend fun batteryVoltage(): Double? =
        ResponseParser.cleanLines(send("ATRV"), "ATRV").firstOrNull()
            ?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()

    companion object {
        const val DEFAULT_TIMEOUT = 4000L
    }
}
