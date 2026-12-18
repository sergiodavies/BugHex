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
import io.github.sergiodavies.bughex.game.Stoppable
import java.net.Inet4Address
import java.util.ArrayDeque

/** Advertises a hosted game with Android's network service discovery (mDNS/DNS-SD). */
class NsdAdvertiser(context: Context) : ServiceAdvertiser {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var registration: NsdManager.RegistrationListener? = null

    override fun register(serviceName: String, port: Int, txt: Map<String, String>) {
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            serviceType = SERVICE_TYPE
            this.port = port
            for ((k, v) in txt) {
                try { setAttribute(k, v) } catch (_: Exception) {}
            }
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
    }

    override fun unregister() {
        registration?.let {
            try { nsd.unregisterService(it) } catch (_: Exception) {}
        }
        registration = null
    }
}

/** IPv4 addresses of this phone on its active networks (Wi-Fi, Ethernet, VPN). */
fun androidLocalAddresses(context: Context): List<String> {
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

/** Finds games advertised on the local network. Callbacks run on background threads. */
class LanDiscovery(context: Context, private val onPeers: (List<LanPeer>) -> Unit) : Stoppable {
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
                    val resolved = if (Build.VERSION.SDK_INT >= 34) {
                        info.hostAddresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
                    } else {
                        listOfNotNull((info.host as? Inet4Address)?.hostAddress)
                    }
                    val attributes = try { info.attributes } catch (_: Exception) { emptyMap() }
                    fun attr(key: String) = attributes[key]?.let { String(it, Charsets.UTF_8) }
                    // The host's own list first (its main address leads), then what NSD resolved
                    val addresses = (LanTxt.parseAddresses(attr(LanTxt.ADDRESSES)) + resolved).distinct()
                    if (addresses.isNotEmpty()) {
                        synchronized(lock) { peers[info.serviceName] = LanPeer(info.serviceName, addresses, info.port, attr(LanTxt.ID), attr(LanTxt.GAME)) }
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
        onPeers(synchronized(lock) { mergeById(peers.values) })
    }

    override fun stop() {
        discovery?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        discovery = null
        try { multicastLock?.release() } catch (_: Exception) {}
    }
}
