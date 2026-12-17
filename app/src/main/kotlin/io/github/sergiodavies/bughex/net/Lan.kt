// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.ArrayDeque

/** A game found on the local network. */
data class LanPeer(val name: String, val host: String, val port: Int)

private const val SERVICE_TYPE = "_bughex._tcp."
const val DEFAULT_PORT = 47474

/**
 * Hosts a game on the local network: listens on a TCP port and advertises it with
 * Android's network service discovery (mDNS/DNS-SD), so the other phone can find it.
 * The address and port are also shown, for joining by hand (for example over a VPN).
 */
class LanHost(private val context: Context, private val serviceName: String) {
    private var serverSocket: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    @Volatile
    private var stopped = false

    val port: Int get() = serverSocket?.localPort ?: 0

    /** Starts listening; returns the port. [onConnected] runs on a background thread. */
    fun start(onConnected: (LineConnection) -> Unit, onError: (String) -> Unit): Int {
        val ss = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(DEFAULT_PORT))
            }
        } catch (e: Exception) {
            ServerSocket(0) // default port busy: any free port
        }
        serverSocket = ss

        val info = NsdServiceInfo().apply {
            this.serviceName = this@LanHost.serviceName
            serviceType = SERVICE_TYPE
            port = ss.localPort
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                // Joining by address still works
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registration = listener
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }

        Thread({
            try {
                val socket = ss.accept()
                socket.tcpNoDelay = true
                socket.keepAlive = true
                unregister()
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

    private fun unregister() {
        registration?.let {
            try { nsd.unregisterService(it) } catch (_: Exception) {}
        }
        registration = null
    }

    fun stop() {
        stopped = true
        unregister()
        try { serverSocket?.close() } catch (_: Exception) {}
    }

    companion object {
        /** IPv4 addresses of this phone on its active networks (Wi-Fi, Ethernet, VPN). */
        fun localAddresses(context: Context): List<String> {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val result = LinkedHashSet<String>()
            @Suppress("DEPRECATION")
            for (network in cm.allNetworks) {
                val lp: LinkProperties = cm.getLinkProperties(network) ?: continue
                for (la in lp.linkAddresses) {
                    val a = la.address
                    if (a is Inet4Address && !a.isLoopbackAddress) result.add(a.hostAddress ?: continue)
                }
            }
            return result.toList()
        }
    }
}

/** Finds games advertised on the local network. Callbacks run on background threads. */
class LanDiscovery(context: Context, private val onPeers: (List<LanPeer>) -> Unit) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    private val peers = LinkedHashMap<String, LanPeer>()
    private val toResolve = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val lock = Any()

    fun start() {
        multicastLock = wifi.createMulticastLock("bughex-discovery").apply {
            setReferenceCounted(false)
            try { acquire() } catch (_: Exception) {}
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(info: NsdServiceInfo) {
                synchronized(lock) { toResolve.add(info) }
                resolveNext()
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(lock) { peers.remove(info.serviceName) }
                publish()
            }
        }
        discovery = listener
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    // Before Android 14, NsdManager can resolve only one service at a time.
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(lock) {
            if (resolving || toResolve.isEmpty()) return
            resolving = true
            toResolve.poll()
        } ?: return
        try {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = if (Build.VERSION.SDK_INT >= 34) {
                        info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress ?: info.hostAddresses.firstOrNull()?.hostAddress
                    } else {
                        info.host?.hostAddress
                    }
                    if (host != null) {
                        synchronized(lock) { peers[info.serviceName] = LanPeer(info.serviceName, host, info.port) }
                        publish()
                    }
                    done()
                }

                private fun done() {
                    synchronized(lock) { resolving = false }
                    resolveNext()
                }
            })
        } catch (e: Exception) {
            synchronized(lock) { resolving = false }
        }
    }

    private fun publish() {
        onPeers(synchronized(lock) { peers.values.toList() })
    }

    fun stop() {
        discovery?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        discovery = null
        try { multicastLock?.release() } catch (_: Exception) {}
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
    }
}
