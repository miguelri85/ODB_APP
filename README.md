# ELM Scanner

App Android (Kotlin + Jetpack Compose) para diagnóstico OBD-II con adaptadores ELM327 por Bluetooth clásico, Bluetooth BLE (4.0), WiFi o en modo demo.

## Funciones
- **Conexión**: dispositivos Bluetooth emparejados (con 3 métodos de conexión para clones), búsqueda de adaptadores BLE (perfiles FFF0, FFE0, 18F0, Vgate y detección genérica de servicio serie GATT), WiFi (192.168.0.10:35000) y simulador. Terminal para comandos AT/OBD crudos.
- **Códigos**: lee DTC confirmados, pendientes y permanentes de todas las ECUs, con descripción en español; los borra (servicio 04) y muestra el freeze frame.
- **En vivo**: relojes con el mismo estilo del tablero (escala y zonas de alerta según el parámetro, mínimo y máximo de la sesión), gráficas y lista de más de 80 PIDs.
- **ECU**: VIN, calibraciones, CVN, nombres de ECU, monitores de preparación, todos los parámetros soportados y resultados del Mode 06.
- **Análisis**: informe de salud (MIL, códigos, monitores, batería/alternador, temperatura, ajustes de combustible, sensor O2 y códigos borrados recientemente).
- **Grabar**: registro de diagnóstico de un tramo de manejo (inicio/fin manual, botón "Marcar evento", nota) en CSV; sigue grabando con la pantalla apagada (servicio en primer plano). Las grabaciones se envían por WhatsApp, mail u otras apps, y se guardan directo en una memoria USB / tarjeta SD (carpeta `Download/ElmScanner`), en el teléfono o en la ubicación que elijas.
- **Tablero**: pantalla completa horizontal con tacómetro, velocímetro, temperatura del refrigerante, nivel de combustible, cuentakilómetros de viaje reiniciable, odómetro de la ECU (si lo informa) y voltaje.
- **Velocidad de lectura**: respuesta rápida del ELM327 (dígito de cantidad de respuestas), prioridad para RPM/velocidad y PIDs lentos cada 2 s; intervalo configurable en Ajustes.

## Compilar
```
gradlew.bat assembleDebug      # APK en app/build/outputs/apk/debug/
gradlew.bat testDebugUnitTest  # tests (incluye flujo completo contra el simulador)
```
Requiere JDK 17 y Android SDK 35 (`local.properties` -> `sdk.dir`).

Los APK de prueba se firman con la clave fija `app/debug.keystore` (contraseña `android`), así salen
iguales en cualquier PC y una versión nueva se instala encima de la anterior sin desinstalar.
Es sólo para pruebas: para publicar en Play Store hay que usar una clave privada propia.

## Limitaciones
Sólo OBD-II genérico (SAE J1979). Los datos propietarios del fabricante (ABS, airbag, BCM, códigos P1xxx extendidos) necesitan protocolos específicos de cada marca.
