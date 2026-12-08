package com.elmscanner.app.obd

enum class DtcKind(val service: Int, val label: String, val help: String) {
    STORED(0x03, "Confirmados", "Fallas confirmadas; normalmente encienden la luz Check Engine."),
    PENDING(0x07, "Pendientes", "Detectadas en el ciclo actual o el anterior, aún sin confirmar."),
    PERMANENT(0x0A, "Permanentes", "No se pueden borrar con el escáner; la ECU las elimina sola tras verificar la reparación."),
}

data class Dtc(val code: String, val ecu: String, val kind: DtcKind) {
    val description: String get() = DtcDatabase.describe(code)
    val system: String get() = DtcDatabase.systemOf(code)
    val isManufacturerSpecific: Boolean get() = code.getOrNull(1) == '1' || code.getOrNull(1) == '3'
}

object DtcDecoder {
    /** Convierte 2 bytes en un código tipo P0301. */
    fun decode(a: Int, b: Int): String {
        val system = "PCBU"[(a shr 6) and 0x03]
        val d1 = (a shr 4) and 0x03
        val rest = ((a and 0x0F) shl 8) or b
        return "%c%d%03X".format(system, d1, rest)
    }
}
