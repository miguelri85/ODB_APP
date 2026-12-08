package com.elmscanner.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.location.LocationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.transport.BleTransport
import com.elmscanner.app.transport.BluetoothTransport
import com.elmscanner.app.transport.DemoTransport
import com.elmscanner.app.transport.WifiTransport
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.Good
import com.elmscanner.app.ui.KeyValue
import com.elmscanner.app.ui.SectionTitle
import com.elmscanner.app.ui.StatusCard
import kotlinx.coroutines.delay

private data class PairedDevice(val name: String, val address: String, val le: Boolean)

private data class BleFound(val name: String, val address: String, val rssi: Int, val obd: Boolean)

private val BT_PERMISSIONS =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    else emptyArray()

private fun hasBtPermissions(ctx: Context) =
    BT_PERMISSIONS.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

/** El escaneo BLE en Android 11 o anterior exige permiso de ubicación. */
private val BLE_PERMISSIONS =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BT_PERMISSIONS
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun hasBlePermissions(ctx: Context) =
    BLE_PERMISSIONS.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

private fun locationOn(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return true // no hace falta en Android 12+
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return true
    return LocationManagerCompat.isLocationEnabled(lm)
}

@SuppressLint("MissingPermission")
private fun pairedDevices(ctx: Context): List<PairedDevice> {
    if (!hasBtPermissions(ctx)) return emptyList()
    val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return try {
        adapter.bondedDevices.orEmpty()
            .map { PairedDevice(it.name ?: "Sin nombre", it.address, it.type == BluetoothDevice.DEVICE_TYPE_LE) }
            .sortedByDescending { looksLikeObd(it.name) }
    } catch (e: SecurityException) {
        emptyList()
    }
}

private fun looksLikeObd(name: String): Boolean {
    val n = name.uppercase()
    return listOf("OBD", "ELM", "V-LINK", "VLINK", "VGATE", "ICAR", "KONNWEI", "VEEPEAK", "CAN", "SCAN").any { it in n }
}

@Composable
fun ConnectScreen(vm: MainViewModel, onConnected: () -> Unit, onOpenDash: () -> Unit) {
    val ctx = LocalContext.current
    val conn by vm.conn.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var permitted by remember { mutableStateOf(hasBtPermissions(ctx)) }
    val btEnabled = remember(refresh) { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }
    val devices = remember(refresh, permitted) { pairedDevices(ctx) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = hasBtPermissions(ctx); refresh++
    }
    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }

    var wasConnected by remember { mutableStateOf(conn is ConnState.Connected) }
    LaunchedEffect(conn) {
        if (conn is ConnState.Connected && !wasConnected) onConnected()
        wasConnected = conn is ConnState.Connected
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        when (val c = conn) {
            is ConnState.Connected -> ConnectedPanel(vm, c, onOpenDash)
            is ConnState.Connecting -> {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(c.label, fontWeight = FontWeight.Bold)
                            Text(c.step, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                TextButton(onClick = { vm.disconnect() }) { Text("Cancelar") }
            }
            else -> {
                if (c is ConnState.Failed) {
                    StatusCard(Bad, if (c.message.startsWith("Conexión perdida")) "Se perdió la conexión" else "No se pudo conectar", c.message)
                    Spacer(Modifier.height(8.dp))
                }

                SectionTitle("Adaptador Bluetooth")
                when {
                    !permitted -> {
                        Text("La app necesita permiso para usar Bluetooth y ver los dispositivos emparejados.")
                        Button(onClick = { permLauncher.launch(BT_PERMISSIONS) }) { Text("Conceder permiso") }
                    }
                    !btEnabled -> {
                        Text("El Bluetooth está apagado.")
                        Button(onClick = { enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) { Text("Encender Bluetooth") }
                    }
                    devices.isEmpty() -> Text(
                        "No hay dispositivos emparejados. Empareja primero tu ELM327 desde los ajustes de Bluetooth del teléfono (PIN habitual: 1234 o 0000). " +
                            "Si tu adaptador es BLE (Bluetooth 4.0) no hace falta emparejarlo: búscalo más abajo.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> devices.forEach { d ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                            vm.connect(
                                if (d.le) BleTransport(ctx.applicationContext, d.address, d.name)
                                else BluetoothTransport(ctx.applicationContext, d.address, d.name)
                            )
                        }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Bluetooth, null, tint = if (looksLikeObd(d.name)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, fontWeight = FontWeight.Medium)
                                    Text(d.address + if (d.le) " · BLE" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (looksLikeObd(d.name)) Text("OBD", color = Good, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
                        Icon(Icons.Default.Settings, null); Spacer(Modifier.width(6.dp)); Text("Emparejar")
                    }
                    TextButton(onClick = { permitted = hasBtPermissions(ctx); refresh++ }) { Text("Actualizar lista") }
                }

                if (btEnabled) BleSection(vm)

                SectionTitle("Adaptador WiFi")
                var host by rememberSaveable { mutableStateOf("192.168.0.10") }
                var port by rememberSaveable { mutableStateOf("35000") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(host, { host = it }, Modifier.weight(2f), label = { Text("IP") }, singleLine = true)
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(port, { port = it }, Modifier.weight(1f), label = { Text("Puerto") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Text("Conecta antes el teléfono a la red WiFi del adaptador.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { vm.connect(WifiTransport(host.trim(), port.toIntOrNull() ?: 35000)) }) {
                    Icon(Icons.Default.Wifi, null); Spacer(Modifier.width(6.dp)); Text("Conectar por WiFi")
                }

                SectionTitle("Modo demo")
                Text("Simula un auto para probar la app sin adaptador.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { vm.connect(DemoTransport()) }) {
                    Icon(Icons.Default.BugReport, null); Spacer(Modifier.width(6.dp)); Text("Iniciar simulador")
                }

                SectionTitle("Consejos")
                Text(
                    "• Conecta el ELM327 al puerto OBD-II (bajo el volante).\n" +
                        "• Pon el contacto en ON o enciende el motor.\n" +
                        "• Los clones baratos \"v2.1\" a veces fallan; los v1.5 suelen funcionar mejor.\n" +
                        "• Los adaptadores BLE (los que funcionan con iPhone) no se emparejan: se buscan con \"Buscar BLE\".\n" +
                        "• Un adaptador BLE sólo acepta una conexión: cierra otras apps OBD antes de conectar.\n" +
                        "• Si no conecta, desempareja y vuelve a emparejar el adaptador.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Terminal(vm, enabled = conn is ConnState.Connected)
    }
}

@Composable
private fun ConnectedPanel(vm: MainViewModel, c: ConnState.Connected, onOpenDash: () -> Unit) {
    StatusCard(Good, "Conectado a ${c.label}", "")
    Spacer(Modifier.height(8.dp))
    Button(onClick = onOpenDash, Modifier.fillMaxWidth().height(56.dp)) {
        Icon(Icons.Default.Speed, null)
        Spacer(Modifier.width(8.dp))
        Text("Abrir tablero de manejo", fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            KeyValue("Adaptador", c.elmVersion.ifBlank { "—" })
            KeyValue("Protocolo", c.protocol.ifBlank { "—" })
            KeyValue("Voltaje batería", c.voltage?.let { "%.1f V".format(it) } ?: "—")
            KeyValue("ECUs detectadas", c.ecus.joinToString().ifBlank { "—" })
        }
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = { vm.disconnect() }, Modifier.fillMaxWidth()) { Text("Desconectar") }
}

@Composable
private fun Terminal(vm: MainViewModel, enabled: Boolean) {
    val log by vm.log.collectAsStateWithLifecycle()
    var cmd by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.scrollToItem(log.size - 1) }

    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Terminal / registro", Modifier.weight(1f))
        TextButton(onClick = { vm.clearLog() }) { Text("Limpiar") }
    }
    Text("Comandos AT o OBD crudos, p. ej. ATRV, 010C, 0902, ATDP.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            cmd, { cmd = it }, Modifier.weight(1f), enabled = enabled, singleLine = true, label = { Text("Comando") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (cmd.isNotBlank()) { vm.sendRaw(cmd); cmd = "" } }),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = { if (cmd.isNotBlank()) { vm.sendRaw(cmd); cmd = "" } }, enabled = enabled) { Text("Enviar") }
    }
    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 260.dp).padding(8.dp), state = listState) {
            items(log) { line ->
                Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    color = when {
                        "ERROR" in line -> Bad
                        line.drop(13).startsWith(">") -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    })
            }
        }
    }
}

/** Busca adaptadores ELM327 BLE (no necesitan emparejarse) y permite conectarse a ellos. */
@SuppressLint("MissingPermission")
@Composable
private fun BleSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    var permitted by remember { mutableStateOf(hasBlePermissions(ctx)) }
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val found = remember { mutableStateMapOf<String, BleFound>() }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = hasBlePermissions(ctx)
        if (permitted) { found.clear(); scanning = true }
    }

    DisposableEffect(scanning) {
        val scanner = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (!scanning) {
            onDispose { }
        } else if (scanner == null) {
            error = "El escáner BLE no está disponible (¿Bluetooth apagado?)"
            scanning = false
            onDispose { }
        } else {
            fun add(r: ScanResult) {
                val name = r.scanRecord?.deviceName ?: try { r.device.name } catch (_: SecurityException) { null }
                val uuids = r.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
                val advertisesObd = uuids.any { it in BleTransport.ADVERTISED_SERVICES }
                if (name.isNullOrBlank() && !advertisesObd) return // ignora dispositivos anónimos
                val n = if (name.isNullOrBlank()) "Adaptador OBD BLE" else name
                found[r.device.address] = BleFound(n, r.device.address, r.rssi, advertisesObd || looksLikeObd(n))
            }
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) = add(result)
                override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { add(it) }
                override fun onScanFailed(errorCode: Int) {
                    error = "Falló el escaneo BLE (código $errorCode). Intenta de nuevo en unos segundos."
                    scanning = false
                }
            }
            error = null
            try {
                scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            } catch (e: SecurityException) {
                error = "Falta el permiso para buscar dispositivos BLE"
                scanning = false
            }
            onDispose { try { scanner.stopScan(cb) } catch (_: Exception) { } }
        }
    }
    LaunchedEffect(scanning) { if (scanning) { delay(12_000); scanning = false } }

    SectionTitle("Adaptador Bluetooth BLE (4.0)")
    Text("Para adaptadores BLE, que no aparecen como emparejados (los compatibles con iPhone).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!locationOn(ctx)) {
        Text("En esta versión de Android la ubicación debe estar activada para encontrar dispositivos BLE.",
            color = Bad, style = MaterialTheme.typography.bodySmall)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = {
            when {
                scanning -> scanning = false
                !permitted -> permLauncher.launch(BLE_PERMISSIONS)
                else -> { found.clear(); scanning = true }
            }
        }) {
            Icon(Icons.Default.BluetoothSearching, null); Spacer(Modifier.width(6.dp))
            Text(if (scanning) "Detener" else "Buscar BLE")
        }
        if (scanning) {
            Spacer(Modifier.width(12.dp))
            CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Buscando…", style = MaterialTheme.typography.bodySmall)
        }
    }
    error?.let { Text(it, color = Bad, style = MaterialTheme.typography.bodySmall) }

    val list = found.values.sortedWith(compareByDescending<BleFound> { it.obd }.thenByDescending { it.rssi })
    if (!scanning && list.isEmpty() && error == null) {
        Text("Pulsa \"Buscar BLE\" con el adaptador conectado al auto y el contacto en ON.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    list.forEach { d ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
            scanning = false
            vm.connect(BleTransport(ctx.applicationContext, d.address, d.name))
        }) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Bluetooth, null,
                    tint = if (d.obd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, fontWeight = FontWeight.Medium)
                    Text("${d.address} · ${d.rssi} dBm", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (d.obd) Text("OBD", color = Good, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
