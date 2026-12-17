// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

import io.github.sergiodavies.bughex.game.Stoppable
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/** A game found on the local network. */
data class LanPeer(val name: String, val host: String, val port: Int)

/** DNS-SD service type used by every BugHex build (Android writes it without the ".local." suffix). */
const val SERVICE_TYPE = "_bughex._tcp."
const val DEFAULT_PORT = 47474

/** Advertises a hosted game on the local network. Failures are silent: joining by address still works. */
interface ServiceAdvertiser {
    fun register(serviceName: String, port: Int)
    fun unregister()

    object None : ServiceAdvertiser {
        override fun register(serviceName: String, port: Int) {}
        override fun unregister() {}
    }
}

/**
 * Hosts a game over TCP: listens on [DEFAULT_PORT] (or any free port if it's taken), advertises
 * it, and hands over the first connection. The same code runs on phones and computers, so they
 * can play each other.
 */
class TcpHost(private val advertiser: ServiceAdvertiser, private val serviceName: String, private val preferredPort: Int = DEFAULT_PORT) : Stoppable {
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var stopped = false

    val port: Int get() = serverSocket?.localPort ?: 0

    /** Starts listening; returns the port. [onConnected] and [onError] run on a background thread. */
    fun start(onConnected: (LineConnection) -> Unit, onError: (String) -> Unit): Int {
        val ss = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        } catch (e: Exception) {
            ServerSocket(0) // default port busy: any free port
        }
        serverSocket = ss
        try {
            advertiser.register(serviceName, ss.localPort)
        } catch (_: Exception) {
        }

        Thread({
            try {
                val socket = ss.accept()
                socket.tcpNoDelay = true
                socket.keepAlive = true
                advertiser.unregister()
                try { ss.close() } catch (_: Exception) {}
                onConnected(
                    LineConnection(BufferedInputStream(socket.getInputStream()), socket.getOutputStream(), socket,
                        socket.inetAddress?.hostAddress ?: "peer"),
                )
            } catch (e: Exception) {
                if (!stopped) onError(e.message ?: "Network error")
            }
        }, "bughex-lan-accept").apply { isDaemon = true; start() }

        return ss.localPort
    }

    override fun stop() {
        stopped = true
        try { advertiser.unregister() } catch (_: Exception) {}
        try { serverSocket?.close() } catch (_: Exception) {}
    }

    companion object {
        /** Connects to a host; blocking, call off the main thread. */
        fun connect(host: String, port: Int): LineConnection {
            val socket = Socket()
            socket.connect(InetSocketAddress(host, port), 8_000)
            socket.tcpNoDelay = true
            socket.keepAlive = true
            return LineConnection(BufferedInputStream(socket.getInputStream()), socket.getOutputStream(), socket, host)
        }

        /** IPv4 addresses of the network interfaces that are up (not loopback), using only the JDK. */
        fun interfaceAddresses(): List<String> {
            val result = LinkedHashSet<String>()
            try {
                for (ni in NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (a in ni.inetAddresses.toList()) {
                        if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) a.hostAddress?.let(result::add)
                    }
                }
            } catch (_: Exception) {
            }
            return result.toList()
        }
    }
}
