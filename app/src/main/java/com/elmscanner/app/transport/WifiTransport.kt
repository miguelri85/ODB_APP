package com.elmscanner.app.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** ELM327 WiFi (normalmente 192.168.0.10:35000). */
class WifiTransport(private val host: String, private val port: Int) : StreamTransport() {
    override val label = "WiFi $host:$port"
    private var socket: Socket? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, port), 5000)
            s.tcpNoDelay = true
        } catch (e: IOException) {
            s.close()
            throw IOException("No se pudo conectar a $host:$port (${e.message})", e)
        }
        socket = s
        input = s.getInputStream()
        output = s.getOutputStream()
    }

    override fun close() {
        try { socket?.close() } catch (_: IOException) { }
        socket = null; input = null; output = null
    }
}
