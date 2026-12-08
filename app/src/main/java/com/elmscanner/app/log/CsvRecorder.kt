package com.elmscanner.app.log

import com.elmscanner.app.obd.Pids
import java.io.File
import java.io.RandomAccessFile
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de diagnóstico en CSV (se abre en Excel, Google Sheets o LibreOffice).
 *
 * Formato: unas líneas de cabecera que empiezan con "#" (fecha, vehículo, adaptador, nota),
 * luego una fila de títulos y una fila por cada lectura. Separador coma y punto decimal.
 * La columna "evento" marca los momentos que el usuario señaló durante la grabación.
 */
class CsvRecorder(
    private val out: Writer,
    val pids: List<Int>,
    private val startMs: Long,
    meta: List<Pair<String, String>>,
) {
    var rows = 0; private set
    var marks = 0; private set
    private var pendingMark: String? = null
    private var closed = false
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    init {
        out.write("# ELM Scanner - registro de diagnóstico OBD-II\n")
        for ((k, v) in meta) out.write("# ${clean(k)}: ${clean(v)}\n")
        out.write("fecha_hora,tiempo_s,evento," + pids.joinToString(",") { columnName(it) } + "\n")
    }

    @Synchronized
    fun mark() {
        if (closed) return
        marks++
        pendingMark = "MARCA $marks"
    }

    @Synchronized
    fun row(tMs: Long, values: Map<Int, Double>) {
        if (closed) return
        val sb = StringBuilder()
        sb.append(stamp.format(Date(tMs))).append(',')
        sb.append(String.format(Locale.US, "%.2f", (tMs - startMs) / 1000.0)).append(',')
        sb.append(pendingMark ?: "")
        pendingMark = null
        for (pid in pids) {
            sb.append(',')
            val v = values[pid] ?: continue
            val dec = (Pids.byId[pid]?.decimals ?: 2).coerceAtLeast(0)
            sb.append(String.format(Locale.US, "%.${dec}f", v))
        }
        sb.append('\n')
        out.write(sb.toString())
        rows++
    }

    @Synchronized
    fun flush() { if (!closed) out.flush() }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        out.flush()
        out.close()
    }

    companion object {
        fun columnName(pid: Int): String = Pids.byId[pid]?.let {
            clean(if (it.unit.isBlank()) it.shortName else "${it.shortName} (${it.unit})")
        } ?: "PID_%02X".format(pid)

        /** Quita caracteres que romperían el CSV. */
        fun clean(s: String) = s.replace(Regex("[,;\"\\r\\n]+"), " ").replace(Regex(" {2,}"), " ").trim()
    }
}

/** Datos de una grabación guardada, para mostrarla en la lista. */
data class RecordingInfo(
    val file: File,
    val title: String,
    val note: String?,
    val durationS: Double?,
    val sizeBytes: Long,
    val modified: Long,
) {
    companion object {
        fun list(dir: File): List<RecordingInfo> =
            dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty()
                .sortedByDescending { it.lastModified() }
                .map { read(it) }

        fun read(f: File): RecordingInfo {
            var title = f.nameWithoutExtension
            var note: String? = null
            try {
                f.bufferedReader().useLines { lines ->
                    for (l in lines.take(12)) {
                        if (!l.startsWith("#")) break
                        if (l.startsWith("# Inicio:")) title = l.removePrefix("# Inicio:").trim()
                        if (l.startsWith("# Nota:")) note = l.removePrefix("# Nota:").trim()
                    }
                }
            } catch (_: Exception) { }
            return RecordingInfo(f, title, note, lastElapsed(f), f.length(), f.lastModified())
        }

        /** Lee el "tiempo_s" de la última fila sin recorrer todo el archivo. */
        private fun lastElapsed(f: File): Double? = try {
            RandomAccessFile(f, "r").use { raf ->
                val len = raf.length()
                val n = minOf(len, 2048L).toInt()
                raf.seek(len - n)
                val buf = ByteArray(n)
                raf.readFully(buf)
                String(buf, Charsets.UTF_8).trimEnd().lineSequence().lastOrNull()
                    ?.split(',')?.getOrNull(1)?.toDoubleOrNull()
            }
        } catch (_: Exception) { null }
    }
}
