package com.colo.pcremote

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Finds the PC on the local network (UDP broadcast) and keeps a TCP connection to it,
 * reconnecting forever until stop() is called. All networking runs on a background thread.
 */
class Connection(private val onStateChange: (connected: Boolean, host: String?) -> Unit) {

    companion object {
        const val DISCOVERY_PORT = 5051
        const val PING_INTERVAL_MS = 2000L
        const val READ_TIMEOUT_MS = 6000 // no reply to pings for this long => reconnect
    }

    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var running = false
    @Volatile private var socket: Socket? = null

    fun start() {
        running = true
        thread(name = "colopc-connection") { loop() }
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        queue.offer("")
    }

    /** Queue one command line for the PC. Dropped silently while not connected. */
    fun send(line: String) {
        if (socket != null) queue.offer(line)
    }

    private fun loop() {
        while (running) {
            onStateChange(false, null)
            val target = discover()
            if (target == null) {
                Thread.sleep(500)
                continue
            }
            try {
                Socket().use { s ->
                    s.connect(target, 3000)
                    s.tcpNoDelay = true
                    s.soTimeout = READ_TIMEOUT_MS
                    queue.clear()
                    socket = s
                    onStateChange(true, target.address.hostAddress)

                    // Reader: the PC answers every ping. If nothing arrives in time, the link is dead.
                    thread(name = "colopc-reader") {
                        try {
                            val reader = s.getInputStream().bufferedReader()
                            while (reader.readLine() != null) { /* ping replies */ }
                        } catch (_: Exception) {}
                        try { s.close() } catch (_: Exception) {}
                        queue.offer("") // wake the writer
                    }

                    val out = s.getOutputStream()
                    var lastPing = 0L
                    while (running && !s.isClosed) {
                        val now = System.currentTimeMillis()
                        if (now - lastPing >= PING_INTERVAL_MS) {
                            out.write("P\n".toByteArray())
                            lastPing = now
                        }
                        val msg = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                        if (msg.isNotEmpty()) out.write((msg + "\n").toByteArray())
                    }
                }
            } catch (_: Exception) {
                // fall through and reconnect
            }
            socket = null
            if (running) Thread.sleep(1000)
        }
        onStateChange(false, null)
    }

    /** Broadcast "where are you?" and wait briefly for the PC to answer. */
    private fun discover(): InetSocketAddress? {
        return try {
            DatagramSocket().use { ds ->
                ds.broadcast = true
                ds.soTimeout = 1000
                val msg = "COLOPC_DISCOVER".toByteArray()
                ds.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
                val buf = ByteArray(256)
                val reply = DatagramPacket(buf, buf.size)
                ds.receive(reply)
                val parts = String(buf, 0, reply.length).trim().split(" ")
                if (parts.size == 2 && parts[0] == "COLOPC_HERE") {
                    InetSocketAddress(reply.address, parts[1].toInt())
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
