package com.elmscanner.app.obd

/** Descripciones en español de los códigos genéricos (SAE J2012) más comunes. */
object DtcDatabase {

    fun describe(code: String): String {
        val c = code.uppercase()
        CODES[c]?.let { return it }
        misfire(c)?.let { return it }
        injector(c)?.let { return it }
        return when {
            c.getOrNull(1) == '1' || c.getOrNull(1) == '3' -> "Código específico del fabricante (${systemOf(c)}). Consulta el manual del fabricante."
            else -> "Código genérico sin descripción en la base local (${systemOf(c)})."
        }
    }

    fun systemOf(code: String): String {
        val c = code.uppercase()
        return when (c.firstOrNull()) {
            'P' -> when (c.getOrNull(2)) {
                '0', '1', '2' -> if (c.startsWith("P2")) "Motor / combustible y aire" else "Medición de combustible y aire"
                '3' -> "Sistema de encendido / fallos de encendido"
                '4' -> "Controles auxiliares de emisiones"
                '5' -> "Velocidad, ralentí y entradas auxiliares"
                '6' -> "Computadora y salidas auxiliares"
                '7', '8', '9' -> "Transmisión"
                'A', 'B', 'C' -> "Propulsión híbrida"
                else -> "Tren motriz"
            }
            'C' -> "Chasis (frenos, suspensión, dirección)"
            'B' -> "Carrocería (airbag, confort, iluminación)"
            'U' -> "Red de comunicación entre módulos"
            else -> "Desconocido"
        }
    }

    private fun misfire(c: String): String? {
        if (!c.startsWith("P030") && !c.startsWith("P031")) return null
        val n = c.substring(3).toIntOrNull() ?: return null
        return when {
            n == 0 -> "Fallo de encendido aleatorio / múltiples cilindros"
            n in 1..12 -> "Fallo de encendido detectado en el cilindro $n"
            else -> null
        }
    }

    private fun injector(c: String): String? {
        if (!c.startsWith("P02")) return null
        val n = c.substring(2).toIntOrNull() ?: return null
        return if (n in 201..212) "Circuito del inyector cilindro ${n - 200} – mal funcionamiento" else null
    }

    private val CODES = mapOf(
        // --- Medición de aire y combustible ---
        "P0010" to "Actuador de posición del árbol de levas \"A\" (admisión, banco 1) – circuito",
        "P0011" to "Árbol de levas \"A\" (admisión B1) – sincronización demasiado adelantada",
        "P0012" to "Árbol de levas \"A\" (admisión B1) – sincronización demasiado retrasada",
        "P0013" to "Actuador de posición del árbol de levas \"B\" (escape B1) – circuito",
        "P0014" to "Árbol de levas \"B\" (escape B1) – sincronización demasiado adelantada",
        "P0016" to "Correlación cigüeñal / árbol de levas (B1 sensor A)",
        "P0017" to "Correlación cigüeñal / árbol de levas (B1 sensor B)",
        "P0030" to "Circuito calefactor sensor O2 (B1S1)",
        "P0036" to "Circuito calefactor sensor O2 (B1S2)",
        "P0068" to "Correlación MAP/MAF – posición del acelerador",
        "P0087" to "Presión del riel de combustible demasiado baja",
        "P0088" to "Presión del riel de combustible demasiado alta",
        "P0089" to "Rendimiento del regulador de presión de combustible",
        "P0093" to "Fuga grande detectada en el sistema de combustible",
        "P0100" to "Circuito del sensor de flujo de aire (MAF) – mal funcionamiento",
        "P0101" to "Sensor MAF – rango/rendimiento",
        "P0102" to "Sensor MAF – entrada baja",
        "P0103" to "Sensor MAF – entrada alta",
        "P0105" to "Circuito del sensor MAP – mal funcionamiento",
        "P0106" to "Sensor MAP / barométrico – rango/rendimiento",
        "P0107" to "Sensor MAP – entrada baja",
        "P0108" to "Sensor MAP – entrada alta",
        "P0110" to "Circuito sensor temperatura aire de admisión (IAT)",
        "P0111" to "Sensor IAT – rango/rendimiento",
        "P0112" to "Sensor IAT – entrada baja",
        "P0113" to "Sensor IAT – entrada alta",
        "P0115" to "Circuito sensor temperatura de refrigerante (ECT)",
        "P0116" to "Sensor ECT – rango/rendimiento",
        "P0117" to "Sensor ECT – entrada baja",
        "P0118" to "Sensor ECT – entrada alta",
        "P0120" to "Circuito sensor posición acelerador (TPS) \"A\"",
        "P0121" to "Sensor TPS \"A\" – rango/rendimiento",
        "P0122" to "Sensor TPS \"A\" – entrada baja",
        "P0123" to "Sensor TPS \"A\" – entrada alta",
        "P0125" to "Temperatura de refrigerante insuficiente para lazo cerrado",
        "P0128" to "Termostato – temperatura de refrigerante por debajo de la regulación",
        "P0130" to "Circuito sensor O2 (B1S1) – mal funcionamiento",
        "P0131" to "Sensor O2 (B1S1) – voltaje bajo",
        "P0132" to "Sensor O2 (B1S1) – voltaje alto",
        "P0133" to "Sensor O2 (B1S1) – respuesta lenta",
        "P0134" to "Sensor O2 (B1S1) – sin actividad",
        "P0135" to "Circuito calefactor sensor O2 (B1S1)",
        "P0136" to "Circuito sensor O2 (B1S2) – mal funcionamiento",
        "P0137" to "Sensor O2 (B1S2) – voltaje bajo",
        "P0138" to "Sensor O2 (B1S2) – voltaje alto",
        "P0139" to "Sensor O2 (B1S2) – respuesta lenta",
        "P0140" to "Sensor O2 (B1S2) – sin actividad",
        "P0141" to "Circuito calefactor sensor O2 (B1S2)",
        "P0150" to "Circuito sensor O2 (B2S1) – mal funcionamiento",
        "P0151" to "Sensor O2 (B2S1) – voltaje bajo",
        "P0152" to "Sensor O2 (B2S1) – voltaje alto",
        "P0153" to "Sensor O2 (B2S1) – respuesta lenta",
        "P0155" to "Circuito calefactor sensor O2 (B2S1)",
        "P0156" to "Circuito sensor O2 (B2S2) – mal funcionamiento",
        "P0161" to "Circuito calefactor sensor O2 (B2S2)",
        "P0170" to "Ajuste de combustible (banco 1) – mal funcionamiento",
        "P0171" to "Sistema demasiado pobre (banco 1)",
        "P0172" to "Sistema demasiado rico (banco 1)",
        "P0173" to "Ajuste de combustible (banco 2) – mal funcionamiento",
        "P0174" to "Sistema demasiado pobre (banco 2)",
        "P0175" to "Sistema demasiado rico (banco 2)",
        "P0180" to "Circuito sensor temperatura de combustible \"A\"",
        "P0190" to "Circuito sensor presión riel de combustible",
        "P0191" to "Sensor presión riel de combustible – rango/rendimiento",
        "P0192" to "Sensor presión riel de combustible – entrada baja",
        "P0193" to "Sensor presión riel de combustible – entrada alta",
        "P0200" to "Circuito de inyectores – mal funcionamiento",
        "P0217" to "Sobretemperatura del motor",
        "P0219" to "Sobrevelocidad del motor",
        "P0220" to "Circuito sensor posición acelerador \"B\"",
        "P0221" to "Sensor TPS \"B\" – rango/rendimiento",
        "P0222" to "Sensor TPS \"B\" – entrada baja",
        "P0223" to "Sensor TPS \"B\" – entrada alta",
        "P0230" to "Circuito primario de la bomba de combustible",
        "P0234" to "Sobrealimentación del turbo – condición de sobrepresión",
        "P0236" to "Sensor de presión de turbo \"A\" – rango/rendimiento",
        "P0299" to "Turbo/sobrealimentador – presión insuficiente",
        // --- Encendido ---
        "P0320" to "Circuito sensor de RPM / posición cigüeñal (encendido)",
        "P0325" to "Circuito sensor de detonación 1 (banco 1)",
        "P0326" to "Sensor de detonación 1 – rango/rendimiento",
        "P0327" to "Sensor de detonación 1 – entrada baja",
        "P0328" to "Sensor de detonación 1 – entrada alta",
        "P0330" to "Circuito sensor de detonación 2 (banco 2)",
        "P0335" to "Circuito sensor posición del cigüeñal (CKP) \"A\"",
        "P0336" to "Sensor CKP \"A\" – rango/rendimiento",
        "P0337" to "Sensor CKP \"A\" – entrada baja",
        "P0338" to "Sensor CKP \"A\" – entrada alta",
        "P0339" to "Sensor CKP \"A\" – intermitente",
        "P0340" to "Circuito sensor posición del árbol de levas (CMP) \"A\"",
        "P0341" to "Sensor CMP \"A\" – rango/rendimiento",
        "P0342" to "Sensor CMP \"A\" – entrada baja",
        "P0343" to "Sensor CMP \"A\" – entrada alta",
        "P0345" to "Circuito sensor CMP \"A\" (banco 2)",
        "P0351" to "Circuito primario/secundario bobina de encendido A",
        "P0352" to "Circuito primario/secundario bobina de encendido B",
        "P0353" to "Circuito primario/secundario bobina de encendido C",
        "P0354" to "Circuito primario/secundario bobina de encendido D",
        "P0355" to "Circuito primario/secundario bobina de encendido E",
        "P0356" to "Circuito primario/secundario bobina de encendido F",
        "P0365" to "Circuito sensor CMP \"B\" (banco 1)",
        "P0380" to "Circuito de bujías de precalentamiento \"A\" (diésel)",
        // --- Emisiones ---
        "P0400" to "Flujo de recirculación de gases (EGR) – mal funcionamiento",
        "P0401" to "Flujo EGR insuficiente",
        "P0402" to "Flujo EGR excesivo",
        "P0403" to "Circuito de control EGR",
        "P0404" to "Circuito EGR – rango/rendimiento",
        "P0405" to "Sensor posición EGR \"A\" – entrada baja",
        "P0410" to "Sistema de inyección de aire secundario",
        "P0411" to "Aire secundario – flujo incorrecto",
        "P0420" to "Eficiencia del catalizador por debajo del umbral (banco 1)",
        "P0421" to "Eficiencia del catalizador en calentamiento por debajo del umbral (B1)",
        "P0430" to "Eficiencia del catalizador por debajo del umbral (banco 2)",
        "P0440" to "Sistema de control de emisiones evaporativas (EVAP) – mal funcionamiento",
        "P0441" to "EVAP – flujo de purga incorrecto",
        "P0442" to "EVAP – fuga pequeña detectada",
        "P0443" to "Circuito válvula de purga EVAP",
        "P0446" to "Circuito control de ventilación EVAP",
        "P0449" to "Circuito válvula de ventilación EVAP",
        "P0451" to "Sensor presión EVAP – rango/rendimiento",
        "P0452" to "Sensor presión EVAP – entrada baja",
        "P0453" to "Sensor presión EVAP – entrada alta",
        "P0455" to "EVAP – fuga grande detectada (revisa tapa del tanque)",
        "P0456" to "EVAP – fuga muy pequeña detectada",
        "P0457" to "EVAP – fuga detectada (tapa de combustible floja o ausente)",
        "P0460" to "Circuito sensor nivel de combustible",
        "P0480" to "Circuito control ventilador de enfriamiento 1",
        "P0481" to "Circuito control ventilador de enfriamiento 2",
        "P0491" to "Aire secundario – banco 1",
        "P0496" to "EVAP – flujo de purga alto",
        "P0497" to "EVAP – flujo de purga bajo",
        // --- Velocidad, ralentí, entradas ---
        "P0500" to "Sensor de velocidad del vehículo (VSS) – mal funcionamiento",
        "P0501" to "Sensor VSS – rango/rendimiento",
        "P0502" to "Sensor VSS – entrada baja",
        "P0503" to "Sensor VSS – intermitente / errático",
        "P0505" to "Sistema de control de ralentí (IAC) – mal funcionamiento",
        "P0506" to "Ralentí más bajo de lo esperado",
        "P0507" to "Ralentí más alto de lo esperado",
        "P0520" to "Circuito sensor/interruptor de presión de aceite",
        "P0521" to "Sensor presión de aceite – rango/rendimiento",
        "P0524" to "Presión de aceite del motor demasiado baja",
        "P0530" to "Circuito sensor presión refrigerante A/C",
        "P0560" to "Voltaje del sistema – mal funcionamiento",
        "P0562" to "Voltaje del sistema bajo",
        "P0563" to "Voltaje del sistema alto",
        "P0571" to "Circuito interruptor de freno \"A\"",
        // --- Computadora ---
        "P0600" to "Enlace de comunicación serial – mal funcionamiento",
        "P0601" to "Módulo de control interno – error de memoria (checksum)",
        "P0602" to "Módulo de control – error de programación",
        "P0603" to "Módulo de control – error de memoria KAM",
        "P0604" to "Módulo de control – error de memoria RAM",
        "P0605" to "Módulo de control – error de memoria ROM",
        "P0606" to "Procesador del módulo de control (ECM/PCM)",
        "P0610" to "Opciones de vehículo del módulo de control – error",
        "P0620" to "Circuito de control del alternador",
        "P0627" to "Circuito control bomba de combustible / abierto",
        "P0641" to "Circuito voltaje de referencia del sensor \"A\" – abierto",
        "P0650" to "Circuito de control de la luz MIL",
        "P0700" to "Sistema de control de la transmisión – hay un código en el TCM",
        "P0705" to "Circuito sensor de rango de la transmisión (PRNDL)",
        "P0710" to "Circuito sensor de temperatura del fluido de transmisión",
        "P0715" to "Circuito sensor de velocidad de entrada / turbina",
        "P0720" to "Circuito sensor de velocidad de salida",
        "P0730" to "Relación de cambio incorrecta",
        "P0740" to "Circuito embrague del convertidor de par",
        "P0741" to "Embrague del convertidor de par – rendimiento o atascado",
        "P0750" to "Solenoide de cambios \"A\"",
        "P0755" to "Solenoide de cambios \"B\"",
        "P0760" to "Solenoide de cambios \"C\"",
        "P0765" to "Solenoide de cambios \"D\"",
        // --- P2xxx frecuentes ---
        "P2004" to "Control de corredor del colector de admisión atascado abierto (B1)",
        "P2096" to "Ajuste de combustible post-catalizador demasiado pobre (B1)",
        "P2097" to "Ajuste de combustible post-catalizador demasiado rico (B1)",
        "P2101" to "Circuito motor del actuador del acelerador – rango/rendimiento",
        "P2135" to "Correlación voltaje sensores de posición del acelerador A/B",
        "P2138" to "Correlación voltaje sensores de posición del pedal D/E",
        "P2187" to "Sistema demasiado pobre en ralentí (banco 1)",
        "P2188" to "Sistema demasiado rico en ralentí (banco 1)",
        "P2195" to "Sensor O2 (B1S1) atascado en pobre",
        "P2196" to "Sensor O2 (B1S1) atascado en rico",
        "P2270" to "Sensor O2 (B1S2) atascado en pobre",
        "P2271" to "Sensor O2 (B1S2) atascado en rico",
        "P242F" to "Restricción del filtro de partículas (DPF) – acumulación de ceniza",
        "P2002" to "Eficiencia del filtro de partículas por debajo del umbral (B1)",
        "P2463" to "Restricción del filtro de partículas – acumulación de hollín",
        // --- Red ---
        "U0001" to "Bus de comunicación CAN de alta velocidad",
        "U0073" to "Bus de comunicación del módulo de control apagado",
        "U0100" to "Comunicación perdida con el ECM/PCM",
        "U0101" to "Comunicación perdida con el TCM (transmisión)",
        "U0121" to "Comunicación perdida con el módulo ABS",
        "U0140" to "Comunicación perdida con el módulo de carrocería (BCM)",
        "U0151" to "Comunicación perdida con el módulo de airbag",
        "U0155" to "Comunicación perdida con el cuadro de instrumentos",
    )
}
