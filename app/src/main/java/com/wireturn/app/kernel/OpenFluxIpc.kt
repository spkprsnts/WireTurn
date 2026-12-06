package com.wireturn.app.kernel

import android.net.LocalSocket
import android.net.LocalSocketAddress
import com.google.gson.Gson
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * The app's end of OpenFlux's --ipc-socket (external/openflux transport/ipc), on an abstract
 * socket name: frames of a big-endian uint32 length, a type byte and a JSON body. The core serves
 * one client and drops what it sends while none is connected; WireTurn only offers cookies here
 * (MsgCookiesOffer) - the checks it asks for are read from its log, see OpenFluxChecks.
 */
class OpenFluxIpc private constructor(private val socket: LocalSocket) {
    private val output = socket.outputStream

    /** Hands [jar] to [transport] (its spec name: the type, for a single-carrier client). */
    @Synchronized
    fun offerCookies(transport: String, jar: Map<String, String>): Boolean = try {
        output.write(frame(COOKIES_OFFER, gson.toJson(mapOf("transport" to transport, "jar" to jar))))
        output.flush()
        true
    } catch (_: IOException) {
        false
    }

    /**
     * Reads what the core sends (status every second, checks) until it closes the socket - read
     * and dropped: a client that stops reading would stall the core's writes on their deadline.
     */
    fun drain() {
        val input = DataInputStream(socket.inputStream)
        try {
            while (true) {
                val length = input.readInt()
                if (length !in 1..MAX_FRAME_BYTES) return
                input.readFully(ByteArray(length))
            }
        } catch (_: IOException) {
        }
    }

    fun close() {
        val _ = runCatching { socket.close() }
    }

    companion object {
        const val COOKIES_OFFER = 0x02
        private const val MAX_FRAME_BYTES = 1 shl 20
        private val gson = Gson()

        fun frame(type: Int, json: String): ByteArray {
            val body = json.toByteArray(Charsets.UTF_8)
            return ByteArrayOutputStream().also { bytes ->
                DataOutputStream(bytes).use {
                    it.writeInt(body.size + 1)
                    it.writeByte(type)
                    it.write(body)
                }
            }.toByteArray()
        }

        /**
         * Connects to the abstract socket [name], retrying while the core is still starting up (it
         * listens only once its flags and cookie store are read). Blocking; null if it never does.
         */
        suspend fun connect(name: String, timeoutMs: Long = 20_000): OpenFluxIpc? {
            val deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                val socket = LocalSocket()
                try {
                    socket.connect(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT))
                    return OpenFluxIpc(socket)
                } catch (_: IOException) {
                    val _ = runCatching { socket.close() }
                }
                delay(100)
            }
            return null
        }
    }
}
