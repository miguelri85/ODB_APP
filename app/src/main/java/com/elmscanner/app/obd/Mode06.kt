package com.elmscanner.app.obd

/** Decodificación del servicio 06 (resultados de pruebas de monitores a bordo, CAN). */
object Mode06 {

    /** data = 46 MID TID UAS V V MIN MIN MAX MAX [MID TID ...] */
    fun parse(data: IntArray): List<TestResult> {
        val out = mutableListOf<TestResult>()
        var i = 1
        while (i + 9 <= data.size) {
            val mid = data[i]; val tid = data[i + 1]; val uas = data[i + 2]
            val rv = u16(data, i + 3); val rmin = u16(data, i + 5); val rmax = u16(data, i + 7)
            val (scale, unit) = scaling(uas)
            fun conv(raw: Int) = scale(if (uas >= 0x80) (if (raw >= 0x8000) raw - 0x10000 else raw) else raw)
            val sv = if (uas >= 0x80) (if (rv >= 0x8000) rv - 0x10000 else rv) else rv
            val smin = if (uas >= 0x80) (if (rmin >= 0x8000) rmin - 0x10000 else rmin) else rmin
            val smax = if (uas >= 0x80) (if (rmax >= 0x8000) rmax - 0x10000 else rmax) else rmax
            out += TestResult(
                mid, tid, midName(mid) + testName(tid),
                conv(rv), conv(rmin), conv(rmax), unit,
                passed = sv in smin..smax,
            )
            i += 9
        }
        return out
    }

    private fun testName(tid: Int) = when (tid) {
        0x01 -> " · umbral rico→pobre"
        0x02 -> " · umbral pobre→rico"
        0x03 -> " · voltaje bajo para tiempo de conmutación"
        0x04 -> " · voltaje alto para tiempo de conmutación"
        0x05 -> " · tiempo de conmutación rico→pobre"
        0x06 -> " · tiempo de conmutación pobre→rico"
        0x07 -> " · voltaje mínimo"
        0x08 -> " · voltaje máximo"
        0x09 -> " · tiempo entre transiciones"
        0x0A -> " · período del sensor"
        else -> " · prueba %02X".format(tid)
    }

    fun midName(mid: Int): String = when (mid) {
        in 0x01..0x10 -> "Sensor O2 ${o2(mid - 0x01)}"
        0x21 -> "Catalizador banco 1"
        0x22 -> "Catalizador banco 2"
        0x23 -> "Catalizador banco 3"
        0x24 -> "Catalizador banco 4"
        in 0x31..0x34 -> "EGR / VVT banco ${mid - 0x30}"
        0x35 -> "VVT banco 1"
        0x36 -> "VVT banco 2"
        0x39 -> "EVAP (cerrado)"
        0x3A -> "EVAP fuga 0.090\""
        0x3B -> "EVAP fuga 0.040\""
        0x3C -> "EVAP fuga 0.020\""
        0x3D -> "EVAP flujo de purga"
        in 0x41..0x48 -> "Calefactor O2 ${o2(mid - 0x41)}"
        in 0x61..0x64 -> "Catalizador calefactado banco ${mid - 0x60}"
        0x71, 0x72 -> "Aire secundario ${mid - 0x70}"
        0x81 -> "Sistema de combustible banco 1"
        0x82 -> "Sistema de combustible banco 2"
        0x85 -> "Control de sobrealimentación B1"
        0x90 -> "NOx absorbedor B1"
        0x98 -> "Catalizador NOx B1"
        0xA1 -> "Fallos de encendido (general)"
        in 0xA2..0xAD -> "Fallos de encendido cilindro ${mid - 0xA1}"
        0xB0 -> "Filtro de partículas B1"
        else -> "MID %02X".format(mid)
    }

    private fun o2(index: Int) = "B${index / 4 + 1}S${index % 4 + 1}"

    /** Unidades y escalado (SAE J1979 Apéndice E, subconjunto habitual). */
    private fun scaling(uas: Int): Pair<(Int) -> Double, String> {
        fun s(k: Double, unit: String, off: Double = 0.0): Pair<(Int) -> Double, String> = Pair({ x: Int -> x * k + off }, unit)
        return when (uas) {
            0x01 -> s(1.0, ""); 0x02 -> s(0.1, ""); 0x03 -> s(0.01, ""); 0x04 -> s(0.001, "")
            0x05 -> s(0.0000305, ""); 0x06 -> s(0.000305, "")
            0x07 -> s(0.25, "rpm"); 0x08 -> s(0.01, "km/h"); 0x09 -> s(1.0, "km/h")
            0x0A -> s(0.122, "mV"); 0x0B -> s(0.001, "V"); 0x0C -> s(0.01, "V")
            0x0D -> s(0.00390625, "mA"); 0x0E -> s(0.001, "A"); 0x0F -> s(0.01, "A")
            0x10 -> s(1.0, "ms"); 0x11 -> s(100.0, "ms"); 0x12 -> s(1.0, "s")
            0x13 -> s(1.0, "mΩ"); 0x14 -> s(1.0, "Ω"); 0x15 -> s(1.0, "kΩ")
            0x16 -> s(0.1, "°C", -40.0); 0x17 -> s(0.01, "kPa"); 0x18 -> s(0.0117, "kPa")
            0x19 -> s(0.079, "kPa"); 0x1A -> s(1.0, "kPa"); 0x1B -> s(10.0, "kPa")
            0x1C -> s(0.01, "°"); 0x1D -> s(0.5, "°"); 0x1E -> s(0.0000305, "λ")
            0x1F -> s(0.05, "A/F"); 0x20 -> s(0.0039062, ""); 0x21 -> s(1.0, "mHz")
            0x22 -> s(0.01, "Hz"); 0x23 -> s(1.0, "kHz"); 0x24 -> s(1.0, "cuentas"); 0x25 -> s(1.0, "km")
            0x26 -> s(0.1, "mV/ms"); 0x27 -> s(0.01, "g/s"); 0x28 -> s(1.0, "g/s"); 0x29 -> s(0.25, "Pa/s")
            0x2A -> s(0.001, "kg/h"); 0x2B -> s(1.0, "conmutaciones"); 0x2C -> s(0.01, "g/cil")
            0x2D -> s(0.01, "mg/carrera"); 0x2F -> s(0.01, "%"); 0x30 -> s(0.001526, "%")
            0x31 -> s(0.001, "L"); 0x34 -> s(1.0, "min"); 0x35 -> s(10.0, "ms")
            0x81 -> s(1.0, ""); 0x82 -> s(0.1, ""); 0x83 -> s(0.01, ""); 0x84 -> s(0.001, "")
            0x85 -> s(0.0000305, ""); 0x86 -> s(0.000305, "")
            0x8A -> s(0.122, "mV"); 0x8B -> s(0.001, "V"); 0x8C -> s(0.01, "V")
            0x8D -> s(0.00390625, "mA"); 0x8E -> s(0.001, "A"); 0x90 -> s(1.0, "ms")
            0x96 -> s(0.1, "°C"); 0x9C -> s(0.01, "°"); 0x9D -> s(0.5, "°")
            0xA8 -> s(1.0, "g/s"); 0xA9 -> s(0.25, "Pa/s"); 0xAD -> s(0.01, "mg/carrera")
            0xAF -> s(0.01, "%"); 0xB0 -> s(0.003052, "%"); 0xB1 -> s(2.0, "mV/s")
            0xFC -> s(0.01, "kPa"); 0xFD -> s(0.001, "kPa"); 0xFE -> s(0.25, "Pa")
            else -> s(1.0, "(UAS %02X)".format(uas))
        }
    }
}
