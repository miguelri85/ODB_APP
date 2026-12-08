package com.elmscanner.app.obd

/**
 * Decide qué PIDs leer en cada ciclo de datos en vivo.
 *
 * Los PIDs "rápidos" (RPM, velocidad, acelerador…) se leen en todos los ciclos. Los "lentos"
 * (temperaturas, combustible, voltaje…) cambian despacio: se leen como mucho cada
 * [slowPeriodMs] y de a uno por ciclo, para no frenar la actualización de los rápidos.
 */
class PollPlanner(private val slowPeriodMs: Long = 2000) {
    private val lastRead = HashMap<Int, Long>()

    fun reset() = lastRead.clear()

    fun next(all: List<Int>, now: Long): List<Int> {
        val fast = all.filter { it !in Pids.slow }
        val due = all
            .filter { it in Pids.slow && (lastRead[it]?.let { t -> now - t >= slowPeriodMs } ?: true) }
            .sortedBy { lastRead[it] ?: 0L } // primero el que hace más tiempo que no se lee
        val batch = if (fast.isEmpty()) due else fast + due.take(1)
        for (p in batch) if (p in Pids.slow) lastRead[p] = now
        return batch
    }
}

/** Cuentakilómetros de viaje: integra la velocidad en el tiempo (regla del trapecio). */
class TripMeter(km: Double = 0.0) {
    var km = km; private set
    private var lastT = -1L
    private var lastV = 0.0

    fun add(speedKmh: Double, tMs: Long) {
        if (lastT >= 0) {
            val dt = tMs - lastT
            // Huecos largos (sin datos) no se cuentan: no sabemos qué pasó en medio
            if (dt in 1..MAX_GAP_MS) km += (lastV + speedKmh) / 2.0 * dt / 3_600_000.0
        }
        lastT = tMs
        lastV = speedKmh
    }

    fun pause() { lastT = -1 }

    fun reset() { km = 0.0; lastT = -1 }

    companion object {
        const val MAX_GAP_MS = 5000L
    }
}
