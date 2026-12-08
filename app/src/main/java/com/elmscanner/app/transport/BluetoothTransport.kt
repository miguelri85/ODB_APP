package com.elmscanner.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** ELM327 Bluetooth clásico (perfil serie SPP). */
class BluetoothTransport(
    private val context: Context,
    private val address: String,
    override val label: String,
) : StreamTransport() {

    private var socket: BluetoothSocket? = null

    @SuppressLint("MissingPermission")
    override suspend fun open() = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter ?: throw IOException("Este teléfono no tiene Bluetooth")
        if (!adapter.isEnabled) throw IOException("El Bluetooth está apagado")
        val device = adapter.getRemoteDevice(address)
        try { adapter.cancelDiscovery() } catch (_: SecurityException) { }

        val s = connectWithFallback(device)
        socket = s
        input = s.inputStream
        output = s.outputStream
    }

    /** Muchos clones chinos fallan con el socket estándar: se prueban 3 métodos. */
    @SuppressLint("MissingPermission")
    private fun connectWithFallback(device: BluetoothDevice): BluetoothSocket {
        val factories: List<() -> BluetoothSocket> = listOf(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
            },
        )
        var last: Exception? = null
        for (make in factories) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                return s
            } catch (e: Exception) {
                last = e
                try { s?.close() } catch (_: IOException) { }
            }
        }
        throw IOException("No se pudo conectar con $label: ${last?.message ?: "error desconocido"}", last)
    }

    override fun close() {
        try { input?.close() } catch (_: IOException) { }
        try { output?.close() } catch (_: IOException) { }
        try { socket?.close() } catch (_: IOException) { }
        socket = null; input = null; output = null
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
