package com.example.minilauncher

import android.util.Log
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/*
 * The overlay's trigger (doc/retroarch-overlay-launcher.md §5): RetroArch's
 * AI Service hotkey POSTs the current frame, as JSON with a base64 image, to
 * ai_service_url with its own query params appended. The POST is the whole
 * signal - the body is read to its end and dropped - and the reply is "{}",
 * which RetroArch logs as an invalid response and draws nothing for. It does
 * not pause the game; the overlay taking window focus does (doc §6.3).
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
        // Loopback only - the trigger is never exposed on the network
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

        val post = requestLine.startsWith("POST ")
        // Respond before triggering any UI work so RetroArch's HTTP task never waits on us
        respond(client, if (post) "200 OK" else "405 Method Not Allowed", if (post) "{}" else "")
        if (post) onAiServicePost()
    }

    private fun respond(client: Socket, status: String, body: String) {
        val bytes = body.toByteArray()
        val headers = "HTTP/1.1 $status\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n" +
            "\r\n"
        client.getOutputStream().apply {
            write(headers.toByteArray())
            write(bytes)
            flush()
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
