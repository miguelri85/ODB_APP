package com.elmscanner.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/**
 * ELM327 Bluetooth Low Energy (BLE / Bluetooth 4.0).
 *
 * Estos adaptadores no usan el perfil serie SPP: exponen un servicio GATT con una
 * característica de escritura (comandos) y otra de notificación (respuestas).
 * Cada fabricante usa UUIDs distintos, así que primero se prueban los conocidos y,
 * si no aparecen, se busca cualquier servicio que tenga una característica de
 * escritura y otra de notificación.
 */
class BleTransport(
    private val context: Context,
    private val address: String,
    override val label: String,
) : ObdTransport {

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    private var chunkSize = 20

    @Volatile private var connected = false
    private val rx = Channel<ByteArray>(Channel.UNLIMITED)

    // Una sola operación GATT pendiente a la vez (Elm327 ya serializa los comandos)
    private var pendingConnect: CompletableDeferred<Int>? = null
    private var pendingServices: CompletableDeferred<Int>? = null
    private var pendingMtu: CompletableDeferred<Int>? = null
    private var pendingWrite: CompletableDeferred<Int>? = null
    private var pendingDescriptor: CompletableDeferred<Int>? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true
                pendingConnect?.complete(status)
            } else {
                connected = false
                pendingConnect?.complete(if (status == BluetoothGatt.GATT_SUCCESS) -1 else status)
                // Desbloquea cualquier operación en curso
                pendingServices?.complete(-1); pendingMtu?.complete(-1)
                pendingWrite?.complete(-1); pendingDescriptor?.complete(-1)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { pendingServices?.complete(status) }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) chunkSize = (mtu - 3).coerceIn(20, 512)
            pendingMtu?.complete(status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pendingWrite?.complete(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            pendingDescriptor?.complete(status)
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            rx.trySend(value.copyOf())
        }

        // Android 12 y anteriores
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            c.value?.let { rx.trySend(it.copyOf()) }
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun open() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IOException("Este teléfono no tiene Bluetooth")
        if (!adapter.isEnabled) throw IOException("El Bluetooth está apagado")
        val device = adapter.getRemoteDevice(address)

        // El error 133 (GATT_ERROR) es muy común en el primer intento: se reintenta
        var lastStatus = 0
        for (attempt in 1..3) {
            lastStatus = connectOnce(device)
            if (lastStatus == BluetoothGatt.GATT_SUCCESS) break
            closeGatt()
            delay(600L * attempt)
        }
        if (!connected) throw IOException("No se pudo conectar por BLE con $label (estado $lastStatus). " +
            "Asegúrate de que el adaptador esté encendido y no conectado a otra app.")

        try {
            setup()
        } catch (e: Exception) {
            close()
            throw if (e is IOException) e else IOException(e.message ?: "Error configurando BLE", e)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectOnce(device: BluetoothDevice): Int {
        val d = CompletableDeferred<Int>()
        pendingConnect = d
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: return -1
        return withTimeoutOrNull(15_000) { d.await() } ?: -2
    }

    @SuppressLint("MissingPermission")
    private suspend fun setup() {
        val g = gatt ?: throw IOException("No conectado")
        delay(300) // algunos clones necesitan una pausa antes de descubrir servicios

        val sd = CompletableDeferred<Int>().also { pendingServices = it }
        if (!g.discoverServices()) throw IOException("No se pudieron descubrir los servicios BLE")
        val st = withTimeoutOrNull(10_000) { sd.await() }
        if (st != BluetoothGatt.GATT_SUCCESS) throw IOException("Falló el descubrimiento de servicios BLE ($st)")

        val (notify, write) = findSerialCharacteristics(g)
            ?: throw IOException("El dispositivo no expone un servicio serie OBD reconocible. " +
                "¿Seguro que es un ELM327 BLE?")
        writeChar = write
        val props = write.properties
        writeType = if (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

        // MTU mayor = respuestas largas (VIN, códigos) en menos paquetes. No es obligatorio.
        val md = CompletableDeferred<Int>().also { pendingMtu = it }
        if (g.requestMtu(185)) withTimeoutOrNull(3_000) { md.await() }

        enableNotifications(g, notify)
    }

    /** Devuelve (notificación, escritura). */
    private fun findSerialCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        // 1) Perfiles conocidos de adaptadores ELM327 BLE
        for ((svc, notifyId, writeId) in KNOWN_PROFILES) {
            val s = g.getService(svc) ?: continue
            val n = s.getCharacteristic(notifyId) ?: continue
            val w = s.getCharacteristic(writeId) ?: continue
            if (n.canNotify() && w.canWrite()) return n to w
        }
        // 2) Búsqueda genérica: cualquier servicio no estándar con notificación + escritura
        for (s in g.services) {
            if (s.uuid.toString().substring(4, 8).uppercase() in STANDARD_SERVICES &&
                s.uuid.toString().endsWith(BASE_UUID_SUFFIX)) continue
            val n = s.characteristics.firstOrNull { it.canNotify() } ?: continue
            val w = s.characteristics.firstOrNull { it.canWrite() } ?: continue
            return n to w
        }
        return null
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun enableNotifications(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        if (!g.setCharacteristicNotification(c, true)) throw IOException("No se pudieron activar las notificaciones BLE")
        val cccd = c.getDescriptor(CCCD) ?: return // algunos clones notifican sin descriptor
        val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE

        val dd = CompletableDeferred<Int>().also { pendingDescriptor = it }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = value
            g.writeDescriptor(cccd)
        }
        if (!started) throw IOException("No se pudo escribir el descriptor de notificaciones")
        val st = withTimeoutOrNull(5_000) { dd.await() }
        if (st != BluetoothGatt.GATT_SUCCESS) throw IOException("El adaptador rechazó activar notificaciones ($st)")
    }

    override suspend fun exchange(command: String, timeoutMs: Long): String {
        if (!connected) throw IOException("Conexión BLE perdida")
        // Descarta datos sobrantes de respuestas anteriores
        while (rx.tryReceive().isSuccess) { }

        val bytes = (command + "\r").toByteArray(Charsets.US_ASCII)
        var off = 0
        while (off < bytes.size) {
            val end = minOf(off + chunkSize, bytes.size)
            writeChunk(bytes.copyOfRange(off, end))
            off = end
        }

        val sb = StringBuilder()
        try {
            withTimeout(timeoutMs) {
                while (true) {
                    val chunk = rx.receive()
                    for (b in chunk) {
                        val c = (b.toInt() and 0xFF).toChar()
                        if (c == '>') return@withTimeout
                        if (c != '\u0000') sb.append(c)
                    }
                    if (!connected) throw IOException("Conexión BLE perdida")
                }
            }
        } catch (e: TimeoutCancellationException) {
            if (!connected) throw IOException("Conexión BLE perdida")
            throw ObdTimeoutException(command)
        }
        return sb.toString()
    }

    override suspend fun recover() {
        if (!connected) throw IOException("Conexión BLE perdida")
        // Un espacio interrumpe al ELM327 si está ocupado; si está libre lo ignora
        writeChunk(byteArrayOf(' '.code.toByte()))
        withTimeoutOrNull(StreamTransport.RECOVER_MS) {
            while (true) {
                if (rx.receive().any { it == '>'.code.toByte() }) break
            }
        }
        delay(30)
        while (rx.tryReceive().isSuccess) { }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun writeChunk(data: ByteArray) {
        val g = gatt ?: throw IOException("No conectado")
        val c = writeChar ?: throw IOException("No conectado")
        val d = CompletableDeferred<Int>().also { pendingWrite = it }
        // La pila BLE puede estar ocupada un instante: unos pocos reintentos
        var started = false
        for (i in 0 until 5) {
            started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, data, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                c.writeType = writeType
                c.value = data
                g.writeCharacteristic(c)
            }
            if (started) break
            delay(20)
        }
        if (!started) throw IOException("No se pudo enviar el comando por BLE")
        val st = withTimeoutOrNull(2_000) { d.await() }
        // Con "write sin respuesta" el callback puede no llegar en algunos teléfonos: no es error
        if (st == null && writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) throw IOException("El adaptador no confirmó la escritura BLE")
        if (st != null && st != BluetoothGatt.GATT_SUCCESS) throw IOException("Error de escritura BLE ($st)")
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        try { gatt?.disconnect() } catch (_: Exception) { }
        try { gatt?.close() } catch (_: Exception) { }
        gatt = null
        connected = false
    }

    override fun close() {
        closeGatt()
        writeChar = null
        while (rx.tryReceive().isSuccess) { }
    }

    private fun BluetoothGattCharacteristic.canNotify() =
        properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0

    private fun BluetoothGattCharacteristic.canWrite() =
        properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

    companion object {
        private const val BASE_UUID_SUFFIX = "-0000-1000-8000-00805f9b34fb"
        private fun short(id: String): UUID = UUID.fromString("0000$id$BASE_UUID_SUFFIX")

        val CCCD: UUID = short("2902")

        /** (servicio, notificación, escritura) de los ELM327 BLE más comunes. */
        val KNOWN_PROFILES: List<Triple<UUID, UUID, UUID>> = listOf(
            Triple(short("fff0"), short("fff1"), short("fff2")),   // clones genéricos "OBDII"/"IOS-Vlink"
            Triple(short("ffe0"), short("ffe1"), short("ffe1")),   // módulos tipo HM-10
            Triple(short("18f0"), short("2af0"), short("2af1")),   // Veepeak, Konnwei, OBDLink CX
            Triple(                                                // Vgate iCar Pro BLE
                UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2"),
                UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"),
                UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"),
            ),
        )

        /** UUIDs de servicios BLE estándar que se ignoran en la búsqueda genérica. */
        private val STANDARD_SERVICES = setOf("1800", "1801", "180A", "180F", "1802", "1803", "1804", "180D")

        /** Servicios que identifican a un adaptador OBD en el anuncio BLE (para el escaneo). */
        val ADVERTISED_SERVICES: Set<UUID> = KNOWN_PROFILES.map { it.first }.toSet()
    }
}
