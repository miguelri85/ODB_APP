package com.elmscanner.app.obd

import com.elmscanner.app.transport.ObdTimeoutException
import com.elmscanner.app.elm.Elm327
import com.elmscanner.app.elm.ObdException

data class Monitor(val name: String, val available: Boolean, val complete: Boolean)

data class MonitorStatus(
    val ecu: String,
    val milOn: Boolean,
    val dtcCount: Int,
    val diesel: Boolean,
    val monitors: List<Monitor>,
) {
    val incomplete get() = monitors.filter { it.available && !it.complete }
}

data class VehicleInfo(
    val vin: String?,
    val calibrationIds: List<Pair<String, String>>,
    val cvns: List<Pair<String, String>>,
    val ecuNames: List<Pair<String, String>>,
    val obdStandard: String?,
    val fuelType: String?,
)

data class FreezeFrame(val dtc: String?, val values: List<Pair<PidDef, String>>)

data class TestResult(
    val mid: Int,
    val tid: Int,
    val midName: String,
    val value: Double,
    val min: Double,
    val max: Double,
    val unit: String,
    val passed: Boolean,
)

/** Servicios OBD-II (SAE J1979) sobre un ELM327 ya inicializado. */
class ObdService(val elm: Elm327) {

    private var multiPidOk = true

    /**
     * El ELM327 acepta un dígito final con la cantidad de respuestas esperadas ("010C1").
     * Así devuelve el control apenas llega la primera respuesta en vez de esperar por otras
     * ECUs: es la mejora de velocidad más grande en adaptadores lentos. No todos los clones
     * lo soportan, por eso se prueba al conectar.
     */
    var fastResponseOk = false; private set

    suspend fun probeFastResponse(): Boolean {
        fastResponseOk = try {
            elm.query("01001", 2500).any { it.isResponseTo(1) && it.data.size > 1 && it.data[1] == 0x00 }
        } catch (e: ObdException) {
            false
        } catch (e: ObdTimeoutException) {
            false
        }
        return fastResponseOk
    }

    // ---------------------------------------------------------------- PIDs soportados
    /** PIDs soportados por cada ECU para el servicio 01, 02 (freeze frame), 06 (MIDs) o 09. */
    suspend fun supportedPids(service: Int = 1): Map<String, Set<Int>> {
        val result = linkedMapOf<String, MutableSet<Int>>()
        var base = 0
        while (base <= 0xE0) {
            val cmd = if (service == 2) "%02X%02X00".format(service, base) else "%02X%02X".format(service, base)
            val offset = if (service == 2) 3 else 2
            val msgs = try { elm.query(cmd) } catch (e: ObdException) { emptyList() }
            var next = false
            for (m in msgs) {
                if (!m.isResponseTo(service) || m.data.size < offset + 4 || m.data[1] != base) continue
                val set = result.getOrPut(m.ecu) { sortedSetOf() }
                for (i in 0 until 32) {
                    if (m.data[offset + i / 8] and (0x80 shr (i % 8)) != 0) set += base + i + 1
                }
                if (base + 0x20 in set) next = true
            }
            if (!next) break
            base += 0x20
        }
        return result
    }

    // ---------------------------------------------------------------- Datos en vivo
    /** Lee varios PIDs del servicio 01. Usa peticiones múltiples (hasta 6 PIDs) en CAN. */
    suspend fun readPids(pids: List<Int>): Map<Int, Double> {
        val defs = pids.mapNotNull { Pids.byId[it] }.filter { it.numeric }
        val out = linkedMapOf<Int, Double>()
        if (defs.isEmpty()) return out

        if (elm.isCan && multiPidOk && defs.size > 1) {
            try {
                for (chunk in defs.chunked(6)) {
                    val cmd = "01" + chunk.joinToString("") { it.hexId }
                    for (m in elm.query(cmd)) if (m.isResponseTo(1)) parseMulti(m.data, out)
                }
                if (out.keys.containsAll(defs.map { it.pid })) return out
                multiPidOk = false // el adaptador/ECU no maneja bien peticiones múltiples
            } catch (e: ObdException) {
                multiPidOk = false
            } catch (e: ObdTimeoutException) {
                multiPidOk = false // muchos clones se cuelgan con peticiones múltiples
            }
        }
        // Uno por uno. Un PID que no responde se salta; sólo si no responde ninguno se informa.
        var timeouts = 0
        var lastTimeout: ObdTimeoutException? = null
        val pending = defs.filter { it.pid !in out }
        for (d in pending) {
            try {
                readRaw(1, d.pid, fast = true)?.let { out[d.pid] = d.decode!!(it) }
            } catch (e: ObdTimeoutException) {
                timeouts++; lastTimeout = e
            }
        }
        if (out.isEmpty() && pending.isNotEmpty() && timeouts == pending.size) throw lastTimeout!!
        return out
    }

    private fun parseMulti(data: IntArray, out: MutableMap<Int, Double>) {
        var i = 1
        while (i < data.size) {
            val def = Pids.byId[data[i]] ?: return
            if (i + 1 + def.bytes > data.size) return
            val args = data.copyOfRange(i + 1, i + 1 + def.bytes)
            if (def.pid !in out) def.decode?.let { out[def.pid] = it(args) }
            i += 1 + def.bytes
        }
    }

    /** Bytes de datos de un PID (servicio 01 o 02) de la primera ECU que responda. */
    suspend fun readRaw(service: Int, pid: Int, fast: Boolean = false): IntArray? {
        val def = Pids.byId[pid]
        var cmd = if (service == 2) "02%02X00".format(pid) else "%02X%02X".format(service, pid)
        if (fast && service == 1 && fastResponseOk) cmd += "1"
        val offset = if (service == 2) 3 else 2
        val msgs = try { elm.query(cmd) } catch (e: ObdException) { return null }
        val m = msgs.firstOrNull { it.isResponseTo(service) && it.data.size > 1 && it.data[1] == pid } ?: return null
        val need = def?.bytes ?: (m.data.size - offset)
        if (m.data.size < offset + need) return null
        return m.data.copyOfRange(offset, offset + need)
    }

    suspend fun describePid(pid: Int): String? {
        val def = Pids.byId[pid] ?: return null
        return readRaw(1, pid)?.let { def.describe(it) }
    }

    // ---------------------------------------------------------------- Códigos de falla
    suspend fun readDtcs(kind: DtcKind): List<Dtc> {
        val msgs = elm.query("%02X".format(kind.service), 6000)
        val result = mutableListOf<Dtc>()
        for (m in msgs) {
            if (!m.isResponseTo(kind.service)) continue
            var bytes = m.data.drop(1)
            if (elm.isCan) bytes = bytes.drop(1) // CAN incluye un byte con la cantidad de códigos
            var i = 0
            while (i + 1 < bytes.size) {
                val a = bytes[i]; val b = bytes[i + 1]
                if (a != 0 || b != 0) result += Dtc(DtcDecoder.decode(a, b), m.ecu, kind)
                i += 2
            }
        }
        return result.distinctBy { it.code + it.ecu }
    }

    /** Servicio 04: borra códigos, freeze frame y reinicia monitores. */
    suspend fun clearDtcs(): Boolean {
        val msgs = elm.query("04", 10_000)
        msgs.firstOrNull { it.data.size >= 3 && it.data[0] == 0x7F && it.data[1] == 0x04 }?.let {
            val reason = when (it.data[2]) {
                0x22 -> "condiciones incorrectas (apaga el motor y deja el contacto en ON)"
                0x31 -> "solicitud fuera de rango"
                else -> "código de rechazo %02X".format(it.data[2])
            }
            throw ObdException("La ECU rechazó el borrado: $reason")
        }
        return msgs.any { it.isResponseTo(0x04) }
    }

    // ---------------------------------------------------------------- Monitores
    suspend fun monitorStatus(): MonitorStatus? {
        val msgs = try { elm.query("0101") } catch (e: ObdException) { return null }
        val m = msgs.firstOrNull { it.isResponseTo(1) && it.data.size >= 6 && it.data[1] == 0x01 } ?: return null
        return decodeMonitors(m.ecu, m.data.copyOfRange(2, 6))
    }

    fun decodeMonitors(ecu: String, d: IntArray): MonitorStatus {
        val (a, b, c, dd) = d
        val diesel = b and 0x08 != 0
        val list = mutableListOf(
            Monitor("Fallos de encendido", b and 0x01 != 0, b and 0x10 == 0),
            Monitor("Sistema de combustible", b and 0x02 != 0, b and 0x20 == 0),
            Monitor("Componentes generales", b and 0x04 != 0, b and 0x40 == 0),
        )
        val names = if (diesel) listOf(
            "Catalizador NMHC", "Postratamiento NOx/SCR", null, "Presión de sobrealimentación",
            null, "Sensor de gases de escape", "Filtro de partículas (DPF)", "EGR / VVT",
        ) else listOf(
            "Catalizador", "Catalizador calefactado", "Sistema evaporativo (EVAP)", "Aire secundario",
            "Refrigerante A/C", "Sensor de oxígeno", "Calefactor sensor O2", "EGR / VVT",
        )
        names.forEachIndexed { i, n ->
            if (n != null) list += Monitor(n, c and (1 shl i) != 0, dd and (1 shl i) == 0)
        }
        return MonitorStatus(ecu, a and 0x80 != 0, a and 0x7F, diesel, list)
    }

    // ---------------------------------------------------------------- Información del vehículo (servicio 09)
    suspend fun vehicleInfo(): VehicleInfo {
        val vin = info09(0x02).firstOrNull()?.second?.let { ascii(it) }?.takeIf { it.length >= 11 }
        val cal = info09(0x04).flatMap { (ecu, d) -> d.toList().chunked(16).map { ecu to ascii(it.toIntArray()) } }
            .filter { it.second.isNotBlank() }
        val cvn = info09(0x06).flatMap { (ecu, d) ->
            d.toList().chunked(4).filter { it.size == 4 }.map { ecu to it.joinToString("") { b -> "%02X".format(b) } }
        }
        val names = info09(0x0A).map { (ecu, d) -> ecu to ascii(d).replace("-", " – ") }
        val std = readRaw(1, 0x1C)?.let { Pids.obdStandard(it[0]) }
        val fuel = readRaw(1, 0x51)?.let { Pids.fuelType(it[0]) }
        return VehicleInfo(vin, cal, cvn, names, std, fuel)
    }

    /** Devuelve los datos (sin 49/PID/contador) agrupados por ECU. */
    private suspend fun info09(pid: Int): List<Pair<String, IntArray>> {
        val msgs = try { elm.query("09%02X".format(pid), 6000) } catch (e: ObdException) { return emptyList() }
        return msgs.filter { it.isResponseTo(9) && it.data.size > 3 && it.data[1] == pid }
            .groupBy { it.ecu }
            .map { (ecu, list) -> ecu to list.flatMap { it.data.drop(3) }.toIntArray() }
    }

    private fun ascii(d: IntArray) = d.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()

    // ---------------------------------------------------------------- Freeze frame (servicio 02)
    suspend fun freezeFrame(): FreezeFrame? {
        val supported = supportedPids(2).values.flatten().toSortedSet()
        if (supported.isEmpty()) return null
        val dtc = readRaw(2, 0x02)?.let { if (it.size >= 2 && (it[0] != 0 || it[1] != 0)) DtcDecoder.decode(it[0], it[1]) else null }
        val values = supported.filter { it % 0x20 != 0 && it != 0x02 }.mapNotNull { pid ->
            val def = Pids.byId[pid] ?: return@mapNotNull null
            readRaw(2, pid)?.let { def to def.describe(it) }
        }
        return FreezeFrame(dtc, values)
    }

    // ---------------------------------------------------------------- Resultados de pruebas (servicio 06)
    suspend fun mode06(): List<TestResult> {
        if (!elm.isCan) throw ObdException("El servicio 06 detallado sólo está implementado para vehículos CAN")
        val mids = supportedPids(6).values.flatten().toSortedSet().filter { it % 0x20 != 0 }
        val out = mutableListOf<TestResult>()
        for (mid in mids) {
            val msgs = try { elm.query("06%02X".format(mid)) } catch (e: ObdException) { continue }
            for (m in msgs.filter { it.isResponseTo(6) }) out += Mode06.parse(m.data)
        }
        return out
    }

    suspend fun batteryVoltage() = elm.batteryVoltage()
}
