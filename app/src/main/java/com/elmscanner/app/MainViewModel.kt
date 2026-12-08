package com.elmscanner.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elmscanner.app.elm.Elm327
import com.elmscanner.app.elm.ObdException
import com.elmscanner.app.log.CsvRecorder
import com.elmscanner.app.log.RecordingInfo
import com.elmscanner.app.obd.AnalysisInput
import com.elmscanner.app.obd.Analyzer
import com.elmscanner.app.obd.Dtc
import com.elmscanner.app.obd.DtcKind
import com.elmscanner.app.obd.Finding
import com.elmscanner.app.obd.FreezeFrame
import com.elmscanner.app.obd.MonitorStatus
import com.elmscanner.app.obd.ObdService
import com.elmscanner.app.obd.Pids
import com.elmscanner.app.obd.PollPlanner
import com.elmscanner.app.obd.TestResult
import com.elmscanner.app.obd.TripMeter
import com.elmscanner.app.obd.VehicleInfo
import com.elmscanner.app.transport.ObdTimeoutException
import com.elmscanner.app.transport.ObdTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ConnState {
    data object Disconnected : ConnState
    data class Connecting(val label: String, val step: String) : ConnState
    data class Connected(
        val label: String,
        val elmVersion: String,
        val protocol: String,
        val ecus: List<String>,
        val voltage: Double?,
    ) : ConnState
    data class Failed(val message: String) : ConnState
}

data class DtcState(
    val loading: Boolean = false,
    val read: Boolean = false,
    val dtcs: List<Dtc> = emptyList(),
    val monitors: MonitorStatus? = null,
    val freeze: FreezeFrame? = null,
    val message: String? = null,
)

data class EcuState(
    val loading: Boolean = false,
    val progress: String = "",
    val info: VehicleInfo? = null,
    val monitors: MonitorStatus? = null,
    val supported: Map<String, Set<Int>> = emptyMap(),
    val snapshot: List<Pair<String, String>> = emptyList(),
    val mode06: List<TestResult> = emptyList(),
    val mode06Error: String? = null,
)

data class AnalysisState(
    val running: Boolean = false,
    val progress: String = "",
    val findings: List<Finding> = emptyList(),
    val values: Map<Int, Double> = emptyMap(),
    val timestamp: Long? = null,
)

data class LiveState(
    val selected: List<Int> = Pids.defaultDashboard,
    /** Últimos valores leídos (de cualquier pantalla que esté pidiendo datos). */
    val values: Map<Int, Double> = emptyMap(),
    val minMax: Map<Int, Pair<Double, Double>> = emptyMap(),
    val history: Map<Int, List<Float>> = emptyMap(),
    /** Tiempo real entre actualizaciones de RPM/velocidad, en ms. */
    val periodMs: Double = 0.0,
    val fastResponse: Boolean = false,
    val error: String? = null,
)

data class RecordState(
    val active: Boolean = false,
    val startedAt: Long = 0,
    val rows: Int = 0,
    val marks: Int = 0,
    val pids: List<Int> = Pids.defaultRecording,
    val file: File? = null,
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)

    private val _settings = MutableStateFlow(store.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _conn = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val conn: StateFlow<ConnState> = _conn.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _supported = MutableStateFlow<Set<Int>>(emptySet())
    /** Unión de PIDs del servicio 01 soportados por todas las ECUs. */
    val supported: StateFlow<Set<Int>> = _supported.asStateFlow()

    private val _dtc = MutableStateFlow(DtcState())
    val dtc: StateFlow<DtcState> = _dtc.asStateFlow()

    private val _ecu = MutableStateFlow(EcuState())
    val ecu: StateFlow<EcuState> = _ecu.asStateFlow()

    private val _analysis = MutableStateFlow(AnalysisState())
    val analysis: StateFlow<AnalysisState> = _analysis.asStateFlow()

    private val _live = MutableStateFlow(LiveState(selected = store.liveSelected ?: Pids.defaultDashboard))
    val live: StateFlow<LiveState> = _live.asStateFlow()

    private val _rec = MutableStateFlow(RecordState(pids = store.recordPids ?: Pids.defaultRecording))
    val rec: StateFlow<RecordState> = _rec.asStateFlow()

    private val _recordings = MutableStateFlow<List<RecordingInfo>>(emptyList())
    val recordings: StateFlow<List<RecordingInfo>> = _recordings.asStateFlow()

    private val tripMeter = TripMeter(store.tripKm)
    private val _trip = MutableStateFlow(tripMeter.km)
    /** Cuentakilómetros de viaje (km), reiniciable. */
    val trip: StateFlow<Double> = _trip.asStateFlow()

    private var transport: ObdTransport? = null
    private var obd: ObdService? = null
    private var connectJob: Job? = null
    private var pollJob: Job? = null
    private val planner = PollPlanner()
    private var liveVisible = false
    private var dashVisible = false
    private var recorder: CsvRecorder? = null
    private var lastFlush = 0L
    private var lastTripSave = 0L

    val isConnected get() = _conn.value is ConnState.Connected

    init { refreshRecordings() }

    // ------------------------------------------------------------------ Ajustes
    fun updateSettings(s: AppSettings) {
        _settings.value = s
        store.save(s)
    }

    // ------------------------------------------------------------------ Conexión
    fun connect(t: ObdTransport) {
        disconnect()
        connectJob = viewModelScope.launch {
            transport = t
            try {
                _conn.value = ConnState.Connecting(t.label, "Abriendo conexión…")
                t.open()
                val elm = Elm327(t, ::appendLog)
                _conn.value = ConnState.Connecting(t.label, "Inicializando ELM327 y buscando protocolo…")
                elm.initialize()
                val service = ObdService(elm)
                _conn.value = ConnState.Connecting(t.label, "Leyendo PIDs soportados…")
                val sup = service.supportedPids(1)
                _conn.value = ConnState.Connecting(t.label, "Optimizando velocidad de lectura…")
                val fast = service.probeFastResponse()
                appendLog(if (fast) "Respuesta rápida activada" else "El adaptador no soporta respuesta rápida")
                val volts = try { service.batteryVoltage() } catch (e: Exception) { null }
                obd = service
                _supported.value = sup.values.flatten().filter { it % 0x20 != 0 }.toSortedSet()
                _live.update { s ->
                    val sel = s.selected.filter { it in _supported.value || _supported.value.isEmpty() }
                    s.copy(
                        selected = sel.ifEmpty { _supported.value.filter { Pids.byId[it]?.numeric == true }.take(6) },
                        fastResponse = fast,
                        error = null,
                    )
                }
                _ecu.update { it.copy(supported = sup) }
                _conn.value = ConnState.Connected(t.label, elm.version, elm.protocolName, sup.keys.toList(), volts)
                ensurePoller()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendLog("ERROR: ${e.message}")
                t.close()
                transport = null
                _conn.value = ConnState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun disconnect() {
        stopRecording()
        stopPolling()
        connectJob?.cancel()
        transport?.close()
        transport = null
        obd = null
        _conn.value = ConnState.Disconnected
        _supported.value = emptySet()
    }

    private fun appendLog(line: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        _log.update { (it + "$ts $line").takeLast(400) }
    }

    fun clearLog() { _log.value = emptyList() }

    /** Terminal: envía un comando crudo al adaptador. */
    fun sendRaw(cmd: String) {
        val s = obd ?: return
        viewModelScope.launch {
            try { s.elm.send(cmd.trim().uppercase(), 8000) } catch (e: Exception) { appendLog("ERROR: ${e.message}") }
        }
    }

    /** Ejecuta una operación; si se pierde la conexión, pasa a estado de error. */
    private suspend fun <T> withObd(onError: (String) -> Unit, block: suspend (ObdService) -> T): T? {
        val s = obd ?: run { onError("No conectado"); return null }
        return try {
            block(s)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ObdException) {
            onError(e.message ?: "Error OBD"); null
        } catch (e: ObdTimeoutException) {
            // Un tiempo agotado aislado no significa que se cortó la conexión
            onError("El adaptador no respondió a tiempo. Intenta de nuevo."); null
        } catch (e: IOException) {
            onError("Conexión perdida: ${e.message}")
            lostConnection(e)
            null
        }
    }

    private fun lostConnection(e: Exception) {
        if (_conn.value is ConnState.Connected) {
            stopRecording()
            stopPolling()
            transport?.close(); transport = null; obd = null
            _conn.value = ConnState.Failed("Conexión perdida: ${e.message}")
        }
    }

    // ------------------------------------------------------------------ Códigos
    fun readDtcs() = viewModelScope.launch {
        _dtc.update { it.copy(loading = true, message = null) }
        withObd({ msg -> _dtc.update { it.copy(message = msg) } }) { s ->
            val monitors = s.monitorStatus()
            val all = mutableListOf<Dtc>()
            for (k in DtcKind.entries) {
                try { all += s.readDtcs(k) } catch (e: ObdException) { appendLog("${k.label}: ${e.message}") }
            }
            val ff = try { s.freezeFrame() } catch (e: ObdException) { null }
            _dtc.update { it.copy(read = true, dtcs = all, monitors = monitors, freeze = ff) }
        }
        _dtc.update { it.copy(loading = false) }
    }

    fun clearDtcs() = viewModelScope.launch {
        _dtc.update { it.copy(loading = true, message = null) }
        val ok = withObd({ msg -> _dtc.update { it.copy(message = msg) } }) { s -> s.clearDtcs() }
        _dtc.update { it.copy(loading = false, message = if (ok == true) "Códigos borrados. Leyendo de nuevo…" else it.message ?: "La ECU no confirmó el borrado") }
        if (ok == true) { delay(1500); readDtcs() }
    }

    // ------------------------------------------------------------------ Info ECU
    fun readEcuInfo() = viewModelScope.launch {
        _ecu.update { it.copy(loading = true, progress = "Información del vehículo…") }
        withObd({ msg -> _ecu.update { it.copy(progress = msg) } }) { s ->
            val info = s.vehicleInfo()
            _ecu.update { it.copy(info = info, progress = "Monitores…") }
            val mon = s.monitorStatus()
            _ecu.update { it.copy(monitors = mon, progress = "PIDs soportados…") }
            val sup = s.supportedPids(1)
            _ecu.update { it.copy(supported = sup, progress = "Leyendo todos los parámetros…") }
            val snapshot = mutableListOf<Pair<String, String>>()
            for (pid in sup.values.flatten().toSortedSet()) {
                if (pid % 0x20 == 0 || pid == 0x01 || pid == 0x41) continue
                val def = Pids.byId[pid]
                val text = s.describePid(pid) ?: continue
                snapshot += ("%02X · ".format(pid) + (def?.name ?: "PID desconocido")) to text
                _ecu.update { it.copy(snapshot = snapshot.toList()) }
            }
            _ecu.update { it.copy(progress = "Resultados de pruebas (Mode 06)…") }
            try {
                val m6 = s.mode06()
                _ecu.update { it.copy(mode06 = m6, mode06Error = if (m6.isEmpty()) "La ECU no reportó resultados" else null) }
            } catch (e: ObdException) {
                _ecu.update { it.copy(mode06Error = e.message) }
            }
        }
        _ecu.update { it.copy(loading = false, progress = "") }
    }

    // ------------------------------------------------------------------ Análisis
    fun runAnalysis() = viewModelScope.launch {
        _analysis.update { it.copy(running = true, progress = "Leyendo monitores…") }
        withObd({ msg -> _analysis.update { it.copy(progress = msg) } }) { s ->
            val mon = s.monitorStatus()
            _analysis.update { it.copy(progress = "Leyendo códigos de falla…") }
            val dtcs = DtcKind.entries.flatMap { k -> try { s.readDtcs(k) } catch (e: ObdException) { emptyList() } }
            _analysis.update { it.copy(progress = "Leyendo parámetros del motor…") }
            val wanted = listOf(0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1F, 0x21, 0x2F, 0x30, 0x31, 0x42, 0x46, 0x5C)
            val pids = wanted.filter { it in _supported.value }
            val values = s.readPids(pids)
            val volts = try { s.batteryVoltage() } catch (e: Exception) { null }
            val samples = mutableListOf<Double>()
            if (0x14 in _supported.value && (values[0x0C] ?: 0.0) > 400) {
                _analysis.update { it.copy(progress = "Muestreando sensor de oxígeno…") }
                repeat(25) {
                    s.readRaw(1, 0x14)?.let { d -> samples += d[0] / 200.0 }
                    delay(80)
                }
            }
            val findings = Analyzer.analyze(AnalysisInput(mon, dtcs, values, volts, samples))
            _analysis.update { it.copy(findings = findings, values = values, timestamp = System.currentTimeMillis()) }
        }
        _analysis.update { it.copy(running = false, progress = "") }
    }

    // ------------------------------------------------------------------ Lectura en vivo
    // Un único lector atiende a la pantalla "En vivo", al tablero y a la grabación:
    // lee la unión de los PIDs que necesita cada uno, y sólo mientras alguno los necesite.

    fun setSelected(pids: List<Int>) {
        _live.update { it.copy(selected = pids) }
        store.liveSelected = pids
    }

    fun setLiveVisible(visible: Boolean) { liveVisible = visible; ensurePoller() }

    fun setDashVisible(visible: Boolean) { dashVisible = visible; ensurePoller() }

    private fun wantsPolling() = liveVisible || dashVisible || _rec.value.active

    private fun ensurePoller() {
        if (!wantsPolling() || obd == null) { stopPolling(); return }
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch { pollLoop() }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
        tripMeter.pause()
        store.tripKm = tripMeter.km
    }

    private fun pollSet(): List<Int> {
        val sup = _supported.value
        return buildList {
            if (liveVisible) addAll(_live.value.selected)
            if (dashVisible) addAll(Pids.dashboard)
            if (_rec.value.active) addAll(_rec.value.pids)
        }.distinct().filter { (sup.isEmpty() || it in sup) && Pids.byId[it]?.numeric == true }
    }

    private suspend fun pollLoop() {
        planner.reset()
        var timeouts = 0
        var lastFastT = 0L
        var period = 0.0
        while (currentCoroutineContext().isActive) {
            val s = obd ?: break
            if (!wantsPolling()) break
            val t0 = System.currentTimeMillis()
            val batch = planner.next(pollSet(), t0)
            if (batch.isEmpty()) { delay(100); continue }
            try {
                val values = s.readPids(batch)
                timeouts = 0
                val now = System.currentTimeMillis()
                if (batch.any { it !in Pids.slow }) {
                    if (lastFastT > 0) {
                        val p = (now - lastFastT).toDouble()
                        period = if (period == 0.0) p else period * 0.7 + p * 0.3
                    }
                    lastFastT = now
                }
                values[0x0D]?.let { v ->
                    tripMeter.add(v, now)
                    _trip.value = tripMeter.km
                    if (now - lastTripSave > 10_000) { store.tripKm = tripMeter.km; lastTripSave = now }
                }
                _live.update { st ->
                    val hist = st.history.toMutableMap()
                    val mm = st.minMax.toMutableMap()
                    for ((pid, v) in values) {
                        hist[pid] = ((hist[pid] ?: emptyList()) + v.toFloat()).takeLast(HISTORY)
                        val old = mm[pid]
                        mm[pid] = if (old == null) v to v else minOf(old.first, v) to maxOf(old.second, v)
                    }
                    st.copy(values = st.values + values, history = hist, minMax = mm, periodMs = period, error = null)
                }
                writeRow(now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ObdException) {
                _live.update { it.copy(error = e.message) }
                delay(500)
            } catch (e: ObdTimeoutException) {
                timeouts++
                if (timeouts >= MAX_LIVE_TIMEOUTS) {
                    _live.update { it.copy(error = "Conexión perdida") }
                    lostConnection(IOException("el adaptador dejó de responder"))
                    break
                }
                _live.update { it.copy(error = "El adaptador no responde, reintentando ($timeouts/$MAX_LIVE_TIMEOUTS)…") }
                delay(300)
            } catch (e: IOException) {
                _live.update { it.copy(error = "Conexión perdida") }
                lostConnection(e)
                break
            }
            val wait = _settings.value.refreshMs - (System.currentTimeMillis() - t0)
            delay(wait.coerceAtLeast(MIN_GAP_MS))
        }
    }

    fun resetMinMax() = _live.update { it.copy(minMax = emptyMap(), history = emptyMap()) }

    fun resetTrip() {
        tripMeter.reset()
        _trip.value = 0.0
        store.tripKm = 0.0
    }

    // ------------------------------------------------------------------ Grabación
    private fun logsDir() = File(getApplication<Application>().filesDir, "logs").apply { mkdirs() }

    fun refreshRecordings() {
        viewModelScope.launch {
            _recordings.value = withContext(Dispatchers.IO) { RecordingInfo.list(logsDir()) }
        }
    }

    fun setRecordPids(pids: List<Int>) {
        _rec.update { it.copy(pids = pids) }
        store.recordPids = pids
    }

    fun startRecording(note: String) {
        val c = _conn.value as? ConnState.Connected ?: return
        if (_rec.value.active) return
        val sup = _supported.value
        val pids = _rec.value.pids.filter { (sup.isEmpty() || it in sup) && Pids.byId[it]?.numeric == true }
        if (pids.isEmpty()) {
            _rec.update { it.copy(message = "Elige al menos un parámetro soportado por el vehículo") }
            return
        }
        val start = System.currentTimeMillis()
        val file = File(logsDir(), "diagnostico_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(start)) + ".csv")
        val meta = listOfNotNull(
            "Inicio" to SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(start)),
            _ecu.value.info?.vin?.let { "Vehículo (VIN)" to it },
            "Adaptador" to "${c.label} - ${c.elmVersion}",
            "Protocolo" to c.protocol,
            note.takeIf { it.isNotBlank() }?.let { "Nota" to it },
        )
        recorder = try {
            CsvRecorder(BufferedWriter(FileWriter(file)), pids, start, meta)
        } catch (e: IOException) {
            _rec.update { it.copy(message = "No se pudo crear el archivo: ${e.message}") }
            return
        }
        lastFlush = start
        _rec.update { it.copy(active = true, startedAt = start, rows = 0, marks = 0, file = file, message = null) }
        RecordingService.start(getApplication(), start)
        ensurePoller()
    }

    fun markEvent() {
        val r = recorder ?: return
        r.mark()
        _rec.update { it.copy(marks = r.marks) }
    }

    private suspend fun writeRow(now: Long) {
        val r = recorder ?: return
        withContext(Dispatchers.IO) {
            r.row(now, _live.value.values)
            if (now - lastFlush > 2000) { r.flush(); lastFlush = now }
        }
        _rec.update { it.copy(rows = r.rows) }
    }

    fun stopRecording() {
        val r = recorder ?: return
        recorder = null
        try { r.close() } catch (_: IOException) { }
        RecordingService.stop(getApplication())
        val f = _rec.value.file
        _rec.update {
            it.copy(active = false, message = f?.let { file -> "Grabación guardada (${r.rows} lecturas): ${file.name}" })
        }
        refreshRecordings()
        ensurePoller()
    }

    fun deleteRecording(f: File) {
        if (f == _rec.value.file && _rec.value.active) return
        f.delete()
        refreshRecordings()
    }

    override fun onCleared() {
        disconnect()
        super.onCleared()
    }

    companion object {
        const val HISTORY = 120
        const val MAX_LIVE_TIMEOUTS = 4
        const val MIN_GAP_MS = 10L
    }
}
