package com.elmscanner.app.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Canal de comunicación con el adaptador ELM327 (Bluetooth, WiFi o demo). */
interface ObdTransport {
    val label: String

    suspend fun open()

    /** Envía [command] + CR y devuelve el texto recibido hasta el prompt '>'. */
    suspend fun exchange(command: String, timeoutMs: Long): String

    /**
     * Tras un tiempo de espera agotado el ELM327 puede seguir ocupado y mandar la respuesta
     * tarde, lo que desincronizaría el siguiente comando. Esto lo interrumpe (cualquier carácter
     * detiene al ELM327) y descarta todo hasta el siguiente prompt '>'.
     */
    suspend fun recover() {}

    fun close()
}

class ObdTimeoutException(command: String) : IOException("Tiempo de espera agotado ($command)")

/** Implementación común para transportes basados en streams (Bluetooth SPP y WiFi/TCP). */
abstract class StreamTransport : ObdTransport {
    protected var input: InputStream? = null
    protected var output: OutputStream? = null

    override suspend fun exchange(command: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val inp = input ?: throw IOException("No conectado")
        val out = output ?: throw IOException("No conectado")

        // Descarta bytes sobrantes de respuestas anteriores
        while (inp.available() > 0) inp.read()

        out.write((command + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()

        val sb = StringBuilder()
        val buf = ByteArray(512)
        val deadline = System.currentTimeMillis() + timeoutMs
        var promptSeen = false
        while (!promptSeen) {
            val avail = inp.available()
            if (avail > 0) {
                val n = inp.read(buf, 0, minOf(avail, buf.size))
                if (n < 0) throw IOException("Conexión cerrada por el adaptador")
                for (i in 0 until n) {
                    val c = (buf[i].toInt() and 0xFF).toChar()
                    if (c == '>') { promptSeen = true; break }
                    if (c != '\u0000') sb.append(c)
                }
            } else {
                if (System.currentTimeMillis() > deadline) throw ObdTimeoutException(command)
                delay(4)
            }
        }
        sb.toString()
    }

    override suspend fun recover() = withContext(Dispatchers.IO) {
        val inp = input ?: return@withContext
        val out = output ?: return@withContext
        // Un espacio interrumpe al ELM327 si está ocupado; si está libre lo ignora
        out.write(' '.code)
        out.flush()
        val deadline = System.currentTimeMillis() + RECOVER_MS
        while (System.currentTimeMillis() < deadline) {
            if (inp.available() > 0) {
                val b = inp.read()
                if (b < 0) throw IOException("Conexión cerrada por el adaptador")
                if (b == '>'.code) break
            } else {
                delay(10)
            }
        }
        delay(30)
        while (inp.available() > 0) inp.read()
    }

    companion object {
        const val RECOVER_MS = 1500L
    }
}
