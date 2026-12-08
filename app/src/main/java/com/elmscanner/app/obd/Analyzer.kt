package com.elmscanner.app.obd

import kotlin.math.abs

enum class Severity { OK, INFO, WARNING, CRITICAL }

data class Finding(val severity: Severity, val title: String, val detail: String)

/** Datos recogidos para el informe de salud. */
data class AnalysisInput(
    val monitors: MonitorStatus?,
    val dtcs: List<Dtc>,
    val values: Map<Int, Double>,
    val batteryVolts: Double?,
    val o2Samples: List<Double>,
)

/** Reglas de diagnóstico simples basadas en datos genéricos OBD-II. */
object Analyzer {

    fun analyze(input: AnalysisInput): List<Finding> {
        val f = mutableListOf<Finding>()
        val v = input.values
        val rpm = v[0x0C]
        val running = rpm != null && rpm > 400
        val coolant = v[0x05]

        // --- MIL y códigos ---
        input.monitors?.let { m ->
            if (m.milOn) f += Finding(Severity.CRITICAL, "Luz Check Engine encendida",
                "La ECU reporta ${m.dtcCount} código(s) que encienden la MIL.")
        }
        val stored = input.dtcs.filter { it.kind == DtcKind.STORED }
        val pending = input.dtcs.filter { it.kind == DtcKind.PENDING }
        val permanent = input.dtcs.filter { it.kind == DtcKind.PERMANENT }
        stored.forEach { f += Finding(Severity.CRITICAL, "${it.code} (confirmado)", it.description + adviceFor(it.code)) }
        pending.forEach { f += Finding(Severity.WARNING, "${it.code} (pendiente)", it.description + adviceFor(it.code)) }
        permanent.forEach { f += Finding(Severity.WARNING, "${it.code} (permanente)",
            it.description + ". Se borra solo cuando la ECU verifica la reparación.") }
        if (input.dtcs.isEmpty()) f += Finding(Severity.OK, "Sin códigos de falla", "No hay códigos confirmados, pendientes ni permanentes.")

        // --- Monitores de preparación ---
        input.monitors?.let { m ->
            val inc = m.incomplete
            if (inc.isEmpty()) f += Finding(Severity.OK, "Monitores listos", "Todos los monitores disponibles están completos (apto para verificación de emisiones).")
            else f += Finding(if (inc.size > 2) Severity.WARNING else Severity.INFO, "${inc.size} monitor(es) incompleto(s)",
                inc.joinToString { it.name } + ". Puede deberse a un borrado reciente de códigos o batería desconectada; maneja en ciclos mixtos para completarlos.")
        }

        // --- Borrado reciente (útil al comprar un auto usado) ---
        val distClear = v[0x31]; val warmups = v[0x30]
        if (distClear != null && warmups != null && distClear < 100 && warmups < 10) {
            f += Finding(Severity.WARNING, "Códigos borrados recientemente",
                "Sólo ${distClear.toInt()} km y ${warmups.toInt()} calentamientos desde el último borrado. Si estás evaluando un auto usado, desconfía: podrían estar ocultando fallas.")
        }
        v[0x21]?.let { if (it > 0) f += Finding(Severity.WARNING, "Recorrido con MIL encendida", "${it.toInt()} km recorridos con la luz Check Engine encendida.") }

        // --- Batería / carga ---
        val volts = input.batteryVolts ?: v[0x42]
        if (volts != null) {
            when {
                running && volts < 13.2 -> f += Finding(Severity.WARNING, "Carga baja del alternador",
                    "%.2f V con motor en marcha (esperado 13.5–14.7 V). Revisa alternador, correa y bornes.".format(volts))
                running && volts > 15.0 -> f += Finding(Severity.CRITICAL, "Sobrecarga del sistema eléctrico",
                    "%.2f V con motor en marcha. Posible regulador de voltaje defectuoso.".format(volts))
                !running && volts < 12.2 -> f += Finding(Severity.WARNING, "Batería baja",
                    "%.2f V con motor apagado (una batería cargada marca ~12.6 V).".format(volts))
                else -> f += Finding(Severity.OK, "Sistema eléctrico", "%.2f V – valor normal.".format(volts))
            }
        }

        // --- Temperatura ---
        if (coolant != null) {
            val runTime = v[0x1F] ?: 0.0
            when {
                coolant > 110 -> f += Finding(Severity.CRITICAL, "Sobrecalentamiento", "Refrigerante a ${coolant.toInt()} °C. Detén el motor y revisa nivel, ventilador y bomba de agua.")
                running && runTime > 900 && coolant < 75 -> f += Finding(Severity.WARNING, "Motor no alcanza temperatura",
                    "Refrigerante a ${coolant.toInt()} °C tras ${(runTime / 60).toInt()} min. Posible termostato abierto.")
                coolant in 80.0..105.0 -> f += Finding(Severity.OK, "Temperatura del motor", "${coolant.toInt()} °C – normal.")
                else -> f += Finding(Severity.INFO, "Temperatura del motor", "${coolant.toInt()} °C (el motor aún no está a temperatura de operación).")
            }
        }

        // --- Ajustes de combustible ---
        fun trims(stftPid: Int, ltftPid: Int, bank: Int) {
            val st = v[stftPid] ?: return
            val lt = v[ltftPid] ?: return
            val total = st + lt
            when {
                total > 25 -> f += Finding(Severity.CRITICAL, "Mezcla muy pobre (banco $bank)",
                    "Ajuste total %+.1f %%. Busca fugas de vacío, MAF sucio, baja presión de combustible o inyectores tapados.".format(total))
                total < -25 -> f += Finding(Severity.CRITICAL, "Mezcla muy rica (banco $bank)",
                    "Ajuste total %+.1f %%. Revisa inyectores goteando, regulador de presión, sensor O2 o MAF.".format(total))
                abs(lt) > 10 -> f += Finding(Severity.WARNING, "Ajuste a largo plazo elevado (banco $bank)",
                    "LTFT %+.1f %% (normal ±10 %%). La ECU está compensando una mezcla ${if (lt > 0) "pobre" else "rica"}.".format(lt))
                else -> f += Finding(Severity.OK, "Ajustes de combustible (banco $bank)", "STFT %+.1f %%, LTFT %+.1f %% – dentro de rango.".format(st, lt))
            }
        }
        if (running) { trims(0x06, 0x07, 1); trims(0x08, 0x09, 2) }

        // --- Sensor O2 aguas arriba ---
        if (input.o2Samples.size >= 10 && running && (coolant ?: 0.0) > 70) {
            val min = input.o2Samples.min(); val max = input.o2Samples.max()
            val crossings = input.o2Samples.zipWithNext().count { (a, b) -> (a - 0.45) * (b - 0.45) < 0 }
            when {
                max - min < 0.3 -> f += Finding(Severity.WARNING, "Sensor O2 B1S1 poco activo",
                    "Osciló sólo entre %.2f y %.2f V. Un sensor sano conmuta entre ~0.1 y ~0.9 V.".format(min, max))
                else -> f += Finding(Severity.OK, "Sensor O2 B1S1 activo", "Rango %.2f–%.2f V, %d cruces en la muestra.".format(min, max, crossings))
            }
        }

        // --- Ralentí / carga ---
        val load = v[0x04]
        if (running && rpm != null && rpm < 1000 && (v[0x0D] ?: 0.0) < 1 && load != null && load > 45) {
            f += Finding(Severity.INFO, "Carga alta en ralentí", "%.0f %% de carga en ralentí. Puede haber consumidores encendidos (A/C) o restricción en admisión.".format(load))
        }
        val maf = v[0x10]
        if (running && rpm != null && rpm < 1000 && maf != null && maf < 1.5) {
            f += Finding(Severity.WARNING, "Flujo de aire bajo en ralentí", "MAF %.2f g/s. Posible sensor MAF sucio o defectuoso.".format(maf))
        }

        if (!running) f += Finding(Severity.INFO, "Motor apagado",
            "Para un análisis completo (ajustes de combustible, sensor O2, carga) enciende el motor y deja que llegue a temperatura.")

        return f.sortedByDescending { it.severity.ordinal }
    }

    private fun adviceFor(code: String): String = when {
        code.startsWith("P030") -> ". Revisa bujías, bobinas, inyectores y compresión del cilindro indicado."
        code == "P0171" || code == "P0174" -> ". Causas típicas: fuga de vacío, MAF sucio, bomba/filtro de combustible."
        code == "P0172" || code == "P0175" -> ". Causas típicas: inyector goteando, presión de combustible alta, MAF."
        code == "P0420" || code == "P0430" -> ". Verifica primero que no haya fallos de encendido ni fugas de escape antes de cambiar el catalizador."
        code.startsWith("P044") || code.startsWith("P045") -> ". Empieza revisando la tapa del tanque de combustible."
        code == "P0128" -> ". Generalmente es el termostato atascado abierto."
        code.startsWith("U") -> ". Revisa conectores, masas y voltaje de batería."
        else -> ""
    }
}
