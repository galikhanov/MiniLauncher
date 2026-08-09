package com.example.minilauncher

import android.util.Log
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Minimal HTTP server for Option A (doc/retroarch-overlay-launcher.md §5.1).
 *
 * RetroArch's AI Service hotkey pauses the game (ai_service_mode=0 +
 * ai_service_pause=true) and POSTs a JSON body with a base64 screenshot to
 * ai_service_url, appending its own query params. The POST is the menu
 * trigger; the body is consumed and discarded. The response must be JSON
 * that makes RetroArch display nothing — "{}" is the current experiment.
 */
class AiServiceHttpServer(
    private val port: Int,
    private val onAiServicePost: () -> Unit,
) {
    companion object {
        const val TAG = "AiServiceHttp"
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (serverSocket != null) return
        // Bind loopback only — never expose the trigger on the network
        val socket = ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        thread(isDaemon = true, name = "AiServiceHttp") {
            Log.d(TAG, "listening on 127.0.0.1:$port")
            while (true) {
                val client = try {
                    socket.accept()
                } catch (e: Exception) {
                    break // socket closed by stop()
                }
                try {
                    client.use { handle(it) }
                } catch (e: Exception) {
                    Log.e(TAG, "request handling failed", e)
                }
            }
            Log.d(TAG, "stopped")
        }
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private fun handle(client: Socket) {
        client.soTimeout = 5000
        val input = BufferedInputStream(client.getInputStream())

        val requestLine = readHeaderLine(input) ?: return
        var contentLength = 0
        while (true) {
            val line = readHeaderLine(input) ?: break
            if (line.isEmpty()) break
            val sep = line.indexOf(':')
            if (sep > 0 && line.substring(0, sep).equals("Content-Length", ignoreCase = true)) {
                contentLength = line.substring(sep + 1).trim().toIntOrNull() ?: 0
            }
        }
        val consumed = consume(input, contentLength)
        Log.d(TAG, "$requestLine (body $consumed bytes)")

        // Respond before triggering any UI work so RetroArch's HTTP task never waits on us
        val body = "{}".toByteArray()
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n" +
            "\r\n"
        client.getOutputStream().apply {
            write(headers.toByteArray())
            write(body)
            flush()
        }

        if (requestLine.startsWith("POST")) {
            onAiServicePost()
        }
    }

    private fun readHeaderLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun consume(input: InputStream, count: Int): Int {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size, remaining))
            if (n == -1) break
            remaining -= n
        }
        return count - remaining
    }
}
