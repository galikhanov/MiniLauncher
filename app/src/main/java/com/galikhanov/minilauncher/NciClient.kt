package com.galikhanov.minilauncher

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

object NciClient {
    private const val TAG = "NciClient"
    private const val HOST = "127.0.0.1"
    // Not RetroArch's default (55355), so a RetroArch not launched with our config is never commanded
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
