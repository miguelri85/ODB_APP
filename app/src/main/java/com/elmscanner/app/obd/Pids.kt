package com.elmscanner.app.obd

/**
 * Definición de un PID del servicio 01 (datos en tiempo real) según SAE J1979.
 * [decode] recibe los bytes de datos A, B, C, D...
 */
class PidDef(
    val pid: Int,
    val name: String,
    val shortName: String,
    val unit: String,
    val bytes: Int,
    val min: Double = 0.0,
    val max: Double = 100.0,
    val decimals: Int = 0,
    val decode: ((IntArray) -> Double)? = null,
    val text: ((IntArray) -> String)? = null,
) {
    val numeric get() = decode != null
    val hexId get() = "%02X".format(pid)

    fun format(value: Double): String = "%.${decimals}f".format(value)

    fun describe(d: IntArray): String = when {
        text != null -> text.invoke(d)
        decode != null -> format(decode.invoke(d)) + if (unit.isNotEmpty()) " $unit" else ""
        else -> d.joinToString(" ") { "%02X".format(it) }
    }
}

internal fun u16(d: IntArray, i: Int = 0) = (d[i] shl 8) or d[i + 1]
internal fun s16(d: IntArray, i: Int = 0) = u16(d, i).let { if (it >= 0x8000) it - 0x10000 else it }
private fun pct(d: IntArray) = d[0] * 100.0 / 255.0
private fun trim(d: IntArray) = (d[0] - 128) * 100.0 / 128.0
private fun temp(d: IntArray) = d[0] - 40.0

object Pids {
    private fun o2Narrow(n: String, pid: Int) = PidDef(
        pid, "Sensor O2 $n (voltaje)", "O2 $n", "V", 2, 0.0, 1.275, 3, { it[0] / 200.0 })

    private fun o2Wide(n: String, pid: Int) = PidDef(
        pid, "Sensor O2 $n banda ancha (lambda)", "λ $n", "λ", 4, 0.0, 2.0, 3, { u16(it) * 2.0 / 65536.0 })

    private fun o2WideCurrent(n: String, pid: Int) = PidDef(
        pid, "Sensor O2 $n banda ancha (corriente)", "O2 $n mA", "mA", 4, -128.0, 128.0, 2,
        { u16(it, 2) / 256.0 - 128.0 })

    val all: List<PidDef> = listOf(
        PidDef(0x01, "Estado de monitores desde borrado", "Monitores", "", 4, text = { d ->
            val mil = if (d[0] and 0x80 != 0) "MIL encendida" else "MIL apagada"
            "$mil, ${d[0] and 0x7F} DTC"
        }),
        PidDef(0x03, "Estado del sistema de combustible", "Sist. comb.", "", 2, text = { d -> fuelSystem(d[0]) }),
        PidDef(0x04, "Carga calculada del motor", "Carga", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x05, "Temperatura del refrigerante", "Refrigerante", "°C", 1, -40.0, 130.0, 0, ::temp),
        PidDef(0x06, "Ajuste combustible corto plazo B1", "STFT B1", "%", 1, -30.0, 30.0, 1, ::trim),
        PidDef(0x07, "Ajuste combustible largo plazo B1", "LTFT B1", "%", 1, -30.0, 30.0, 1, ::trim),
        PidDef(0x08, "Ajuste combustible corto plazo B2", "STFT B2", "%", 1, -30.0, 30.0, 1, ::trim),
        PidDef(0x09, "Ajuste combustible largo plazo B2", "LTFT B2", "%", 1, -30.0, 30.0, 1, ::trim),
        PidDef(0x0A, "Presión de combustible", "P. comb.", "kPa", 1, 0.0, 765.0, 0, { it[0] * 3.0 }),
        PidDef(0x0B, "Presión absoluta del colector (MAP)", "MAP", "kPa", 1, 0.0, 255.0, 0, { it[0].toDouble() }),
        PidDef(0x0C, "Revoluciones del motor", "RPM", "rpm", 2, 0.0, 8000.0, 0, { u16(it) / 4.0 }),
        PidDef(0x0D, "Velocidad del vehículo", "Velocidad", "km/h", 1, 0.0, 240.0, 0, { it[0].toDouble() }),
        PidDef(0x0E, "Avance de encendido", "Avance", "°", 1, -64.0, 64.0, 1, { it[0] / 2.0 - 64.0 }),
        PidDef(0x0F, "Temperatura aire de admisión", "IAT", "°C", 1, -40.0, 100.0, 0, ::temp),
        PidDef(0x10, "Flujo de aire (MAF)", "MAF", "g/s", 2, 0.0, 300.0, 2, { u16(it) / 100.0 }),
        PidDef(0x11, "Posición del acelerador", "Acelerador", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x12, "Estado aire secundario", "Aire sec.", "", 1, text = { d ->
            when (d[0]) { 1 -> "Antes del catalizador"; 2 -> "Después del catalizador"; 4 -> "Atmósfera / apagado"; 8 -> "Bomba activa para diagnóstico"; else -> "%02X".format(d[0]) }
        }),
        PidDef(0x13, "Sensores de oxígeno presentes", "Sensores O2", "", 1, text = { d ->
            (0 until 8).filter { d[0] and (1 shl it) != 0 }.joinToString { "B${it / 4 + 1}S${it % 4 + 1}" }.ifEmpty { "Ninguno" }
        }),
        o2Narrow("B1S1", 0x14), o2Narrow("B1S2", 0x15), o2Narrow("B1S3", 0x16), o2Narrow("B1S4", 0x17),
        o2Narrow("B2S1", 0x18), o2Narrow("B2S2", 0x19), o2Narrow("B2S3", 0x1A), o2Narrow("B2S4", 0x1B),
        PidDef(0x1C, "Norma OBD del vehículo", "Norma OBD", "", 1, text = { d -> obdStandard(d[0]) }),
        PidDef(0x1F, "Tiempo desde arranque", "T. marcha", "s", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0x21, "Distancia recorrida con MIL encendida", "Dist. MIL", "km", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0x22, "Presión riel combustible (relativa)", "P. riel rel.", "kPa", 2, 0.0, 5178.0, 1, { u16(it) * 0.079 }),
        PidDef(0x23, "Presión riel combustible", "P. riel", "kPa", 2, 0.0, 655350.0, 0, { u16(it) * 10.0 }),
        o2Wide("1", 0x24), o2Wide("2", 0x25), o2Wide("3", 0x26), o2Wide("4", 0x27),
        o2Wide("5", 0x28), o2Wide("6", 0x29), o2Wide("7", 0x2A), o2Wide("8", 0x2B),
        PidDef(0x2C, "EGR comandado", "EGR cmd", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x2D, "Error de EGR", "Error EGR", "%", 1, -100.0, 100.0, 1, ::trim),
        PidDef(0x2E, "Purga evaporativa comandada", "Purga EVAP", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x2F, "Nivel de combustible", "Combustible", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x30, "Calentamientos desde borrado de códigos", "Calentam.", "", 1, 0.0, 255.0, 0, { it[0].toDouble() }),
        PidDef(0x31, "Distancia desde borrado de códigos", "Dist. borrado", "km", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0x32, "Presión vapor sistema EVAP", "P. EVAP", "Pa", 2, -8192.0, 8192.0, 1, { s16(it) / 4.0 }),
        PidDef(0x33, "Presión barométrica", "Barométrica", "kPa", 1, 0.0, 255.0, 0, { it[0].toDouble() }),
        o2WideCurrent("1", 0x34), o2WideCurrent("2", 0x35), o2WideCurrent("3", 0x36), o2WideCurrent("4", 0x37),
        o2WideCurrent("5", 0x38), o2WideCurrent("6", 0x39), o2WideCurrent("7", 0x3A), o2WideCurrent("8", 0x3B),
        PidDef(0x3C, "Temperatura catalizador B1S1", "Cat B1S1", "°C", 2, -40.0, 1000.0, 0, { u16(it) / 10.0 - 40 }),
        PidDef(0x3D, "Temperatura catalizador B2S1", "Cat B2S1", "°C", 2, -40.0, 1000.0, 0, { u16(it) / 10.0 - 40 }),
        PidDef(0x3E, "Temperatura catalizador B1S2", "Cat B1S2", "°C", 2, -40.0, 1000.0, 0, { u16(it) / 10.0 - 40 }),
        PidDef(0x3F, "Temperatura catalizador B2S2", "Cat B2S2", "°C", 2, -40.0, 1000.0, 0, { u16(it) / 10.0 - 40 }),
        PidDef(0x41, "Estado monitores ciclo actual", "Monitores ciclo", "", 4, text = { "Ver pestaña ECU" }),
        PidDef(0x42, "Voltaje módulo de control", "Voltaje ECU", "V", 2, 0.0, 18.0, 2, { u16(it) / 1000.0 }),
        PidDef(0x43, "Carga absoluta", "Carga abs.", "%", 2, 0.0, 400.0, 1, { u16(it) * 100.0 / 255.0 }),
        PidDef(0x44, "Lambda comandada", "λ cmd", "λ", 2, 0.0, 2.0, 3, { u16(it) * 2.0 / 65536.0 }),
        PidDef(0x45, "Posición relativa del acelerador", "Acel. rel.", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x46, "Temperatura ambiente", "Ambiente", "°C", 1, -40.0, 60.0, 0, ::temp),
        PidDef(0x47, "Posición absoluta acelerador B", "Acel. B", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x48, "Posición absoluta acelerador C", "Acel. C", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x49, "Posición pedal acelerador D", "Pedal D", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x4A, "Posición pedal acelerador E", "Pedal E", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x4B, "Posición pedal acelerador F", "Pedal F", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x4C, "Actuador acelerador comandado", "Acel. cmd", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x4D, "Tiempo con MIL encendida", "T. MIL", "min", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0x4E, "Tiempo desde borrado de códigos", "T. borrado", "min", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0x51, "Tipo de combustible", "Combustible", "", 1, text = { d -> fuelType(d[0]) }),
        PidDef(0x52, "Porcentaje de etanol", "Etanol", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x53, "Presión absoluta vapor EVAP", "P. EVAP abs", "kPa", 2, 0.0, 327.675, 3, { u16(it) / 200.0 }),
        PidDef(0x59, "Presión absoluta riel combustible", "P. riel abs", "kPa", 2, 0.0, 655350.0, 0, { u16(it) * 10.0 }),
        PidDef(0x5A, "Posición relativa pedal acelerador", "Pedal rel.", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x5B, "Batería híbrida restante", "Bat. híbrida", "%", 1, 0.0, 100.0, 1, ::pct),
        PidDef(0x5C, "Temperatura del aceite", "Aceite", "°C", 1, -40.0, 160.0, 0, ::temp),
        PidDef(0x5D, "Avance de inyección", "Avance iny.", "°", 2, -210.0, 302.0, 2, { u16(it) / 128.0 - 210 }),
        PidDef(0x5E, "Consumo de combustible", "Consumo", "L/h", 2, 0.0, 50.0, 2, { u16(it) / 20.0 }),
        PidDef(0x61, "Torque demandado por conductor", "Torque dem.", "%", 1, -125.0, 130.0, 0, { it[0] - 125.0 }),
        PidDef(0x62, "Torque real del motor", "Torque", "%", 1, -125.0, 130.0, 0, { it[0] - 125.0 }),
        PidDef(0x63, "Torque de referencia", "Torque ref.", "Nm", 2, 0.0, 65535.0, 0, { u16(it).toDouble() }),
        PidDef(0xA6, "Odómetro", "Odómetro", "km", 4, 0.0, 999999.0, 1, {
            ((it[0].toLong() shl 24) or (it[1].toLong() shl 16) or (it[2].toLong() shl 8) or it[3].toLong()) / 10.0
        }),
    )

    val byId: Map<Int, PidDef> = all.associateBy { it.pid }

    /** PIDs mostrados por defecto en el tablero. */
    /** PIDs que cambian despacio: se leen cada pocos segundos para priorizar RPM, velocidad, etc. */
    val slow: Set<Int> = setOf(
        0x01, 0x03, 0x05, 0x0F, 0x13, 0x1C, 0x1F, 0x21, 0x2F, 0x30, 0x31, 0x33, 0x3C, 0x3D, 0x3E, 0x3F,
        0x42, 0x46, 0x4D, 0x4E, 0x51, 0x52, 0x5B, 0x5C, 0x63, 0xA6,
    )

    /** Lo que necesita el tablero: RPM, velocidad, refrigerante, combustible, voltaje y odómetro. */
    val dashboard = listOf(0x0C, 0x0D, 0x05, 0x2F, 0x42, 0xA6)

    /** Selección inicial para grabaciones de diagnóstico. */
    val defaultRecording = listOf(0x0C, 0x0D, 0x04, 0x11, 0x05, 0x0F, 0x10, 0x0B, 0x06, 0x07, 0x0E, 0x42)
    val basicRecording = listOf(0x0C, 0x0D, 0x04, 0x11, 0x05)

    val defaultDashboard = listOf(0x0C, 0x0D, 0x05, 0x04, 0x11, 0x42, 0x0F, 0x10, 0x06, 0x07)

    fun fuelSystem(a: Int) = when (a) {
        0 -> "Sin dato"
        1 -> "Lazo abierto (motor frío)"
        2 -> "Lazo cerrado (normal)"
        4 -> "Lazo abierto (carga/desaceleración)"
        8 -> "Lazo abierto (falla del sistema)"
        16 -> "Lazo cerrado con falla en sensor"
        else -> "Código %02X".format(a)
    }

    fun obdStandard(a: Int) = when (a) {
        1 -> "OBD-II (CARB)"; 2 -> "OBD (EPA)"; 3 -> "OBD y OBD-II"; 4 -> "OBD-I"; 5 -> "No cumple OBD"
        6 -> "EOBD (Europa)"; 7 -> "EOBD y OBD-II"; 8 -> "EOBD y OBD"; 9 -> "EOBD, OBD y OBD-II"
        10 -> "JOBD (Japón)"; 11 -> "JOBD y OBD-II"; 12 -> "JOBD y EOBD"; 13 -> "JOBD, EOBD y OBD-II"
        17 -> "EMD"; 18 -> "EMD+"; 19 -> "HD OBD-C"; 20 -> "HD OBD"; 21 -> "WWH OBD"
        23 -> "HD EOBD-I"; 24 -> "HD EOBD-I N"; 25 -> "HD EOBD-II"; 26 -> "HD EOBD-II N"
        28 -> "OBDBr-1 (Brasil)"; 29 -> "OBDBr-2 (Brasil)"; 30 -> "KOBD (Corea)"; 31 -> "IOBD I (India)"
        32 -> "IOBD II (India)"; 33 -> "HD EOBD-IV"
        else -> "Desconocida ($a)"
    }

    fun fuelType(a: Int) = when (a) {
        1 -> "Gasolina"; 2 -> "Metanol"; 3 -> "Etanol"; 4 -> "Diésel"; 5 -> "GLP"; 6 -> "GNC"
        7 -> "Propano"; 8 -> "Eléctrico"; 9 -> "Bi-combustible gasolina"; 10 -> "Bi-combustible metanol"
        11 -> "Bi-combustible etanol"; 12 -> "Bi-combustible GLP"; 13 -> "Bi-combustible GNC"
        14 -> "Bi-combustible propano"; 15 -> "Bi-combustible eléctrico"; 16 -> "Bi-combustible eléctrico/combustión"
        17 -> "Híbrido gasolina"; 18 -> "Híbrido etanol"; 19 -> "Híbrido diésel"; 20 -> "Híbrido eléctrico"
        21 -> "Híbrido eléctrico/combustión"; 22 -> "Híbrido regenerativo"; 23 -> "Bi-combustible diésel"
        else -> "Desconocido ($a)"
    }
}
