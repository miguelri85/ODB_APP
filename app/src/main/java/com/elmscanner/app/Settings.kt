package com.elmscanner.app

import android.content.Context

/** Ajustes del usuario. */
data class AppSettings(
    /** Pausa mínima entre ciclos de lectura en vivo; 0 = lo más rápido que permita el adaptador. */
    val refreshMs: Int = 0,
    val dashMaxSpeed: Int = 200,
    val dashMaxRpm: Int = 8000,
) {
    companion object {
        val REFRESH_OPTIONS = listOf(0 to "Máximo", 500 to "0,5 s", 1000 to "1 s", 2000 to "2 s", 5000 to "5 s")
        val SPEED_OPTIONS = listOf(160, 200, 240, 280)
        val RPM_OPTIONS = listOf(6000, 8000, 10000)
    }
}

/** Guarda ajustes y estado (contador de viaje, selecciones) entre sesiones. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("elm_scanner", Context.MODE_PRIVATE)

    fun load() = AppSettings(
        refreshMs = prefs.getInt("refreshMs", 0),
        dashMaxSpeed = prefs.getInt("dashMaxSpeed", 200),
        dashMaxRpm = prefs.getInt("dashMaxRpm", 8000),
    )

    fun save(s: AppSettings) = prefs.edit()
        .putInt("refreshMs", s.refreshMs)
        .putInt("dashMaxSpeed", s.dashMaxSpeed)
        .putInt("dashMaxRpm", s.dashMaxRpm)
        .apply()

    var tripKm: Double
        get() = prefs.getFloat("tripKm", 0f).toDouble()
        set(v) = prefs.edit().putFloat("tripKm", v.toFloat()).apply()

    var liveSelected: List<Int>?
        get() = readList("liveSelected")
        set(v) = writeList("liveSelected", v)

    var recordPids: List<Int>?
        get() = readList("recordPids")
        set(v) = writeList("recordPids", v)

    private fun readList(key: String): List<Int>? =
        prefs.getString(key, null)?.split(',')?.mapNotNull { it.toIntOrNull() }

    private fun writeList(key: String, v: List<Int>?) =
        prefs.edit().putString(key, v?.joinToString(",")).apply()
}
