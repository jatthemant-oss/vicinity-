package com.vicinity.app

import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Tiny JSON-over-TCP channel used only to swap SDP and ICE between the two
 * phones once the Wi-Fi Direct link is up. No server, no internet.
 */
class Signaling(
    private val onMessage: (JSONObject) -> Unit,
    private val onReady: () -> Unit,
    private val onClosed: () -> Unit
) {
    private var server: ServerSocket? = null
    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    @Volatile private var running = false

    fun host() {
        thread(name = "vicinity-host") {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(Config.SIGNAL_PORT))
                server = s
                val client = s.accept()
                attach(client)
            } catch (e: Exception) {
                Log.w(Config.TAG, "host failed", e)
                onClosed()
            }
        }
    }

    fun join(hostAddress: String) {
        thread(name = "vicinity-join") {
            var attempt = 0
            while (attempt < 15) {
                try {
                    val s = Socket()
                    s.connect(InetSocketAddress(hostAddress, Config.SIGNAL_PORT), 1500)
                    attach(s)
                    return@thread
                } catch (e: Exception) {
                    attempt++
                    Thread.sleep(500)
                }
            }
            onClosed()
        }
    }

    private fun attach(s: Socket) {
        socket = s
        running = true
        writer = BufferedWriter(OutputStreamWriter(s.getOutputStream()))
        onReady()
        thread(name = "vicinity-read") {
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                while (running) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) onMessage(JSONObject(line))
                }
            } catch (e: Exception) {
                Log.w(Config.TAG, "read loop ended", e)
            } finally {
                close()
                onClosed()
            }
        }
    }

    @Synchronized
    fun send(obj: JSONObject) {
        try {
            writer?.apply {
                write(obj.toString())
                newLine()
                flush()
            }
        } catch (e: Exception) {
            Log.w(Config.TAG, "send failed", e)
        }
    }

    fun close() {
        running = false
        runCatching { writer?.close() }
        runCatching { socket?.close() }
        runCatching { server?.close() }
        writer = null
        socket = null
        server = null
    }
}
