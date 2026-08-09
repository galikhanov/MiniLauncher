package com.example.minilauncher

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

object NciClient {
    private const val TAG = "NciClient"
    private const val HOST = "127.0.0.1"
    // Non-default port (RetroArch default: 55355) so we never command a
    // RetroArch instance that wasn't launched with MiniLauncher's config
    const val PORT = 53715

    fun send(command: String) {
        thread(isDaemon = true) {
            try {
                DatagramSocket().use { socket ->
                    val data = command.toByteArray()
                    val packet = DatagramPacket(data, data.size, InetAddress.getByName(HOST), PORT)
                    socket.send(packet)
                    Log.d(TAG, "sent: $command")
                }
            } catch (e: Exception) {
                Log.e(TAG, "failed to send: $command", e)
            }
        }
    }
}
