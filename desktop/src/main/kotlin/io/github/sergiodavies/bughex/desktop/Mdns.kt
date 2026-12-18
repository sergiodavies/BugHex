// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.Stoppable
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.LanTxt
import io.github.sergiodavies.bughex.net.mergeById
import io.github.sergiodavies.bughex.net.SERVICE_TYPE
import io.github.sergiodavies.bughex.net.ServiceAdvertiser
import io.github.sergiodavies.bughex.net.TcpHost
import java.net.InetAddress
import java.util.concurrent.Executors
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlin.random.Random

/**
 * mDNS/DNS-SD with JmDNS, speaking the same protocol as Android's network service discovery,
 * so phones and computers see each other's games. One JmDNS instance per network interface
 * address, because a computer often has several (Ethernet, Wi-Fi, VPN).
 */
private const val MDNS_TYPE = SERVICE_TYPE + "local." // "_bughex._tcp.local."

/** JmDNS calls can block for a few seconds (probing, goodbyes); keep them off the UI thread. */
private val mdnsExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "bughex-mdns").apply { isDaemon = true } }

private fun openAll(): List<JmDNS> = TcpHost.interfaceAddresses().mapNotNull { a ->
    try {
        JmDNS.create(InetAddress.getByName(a), "bughex-${Random.nextInt(0, Int.MAX_VALUE).toString(36)}")
    } catch (_: Exception) {
        null
    }
}

private fun closeAll(list: List<JmDNS>) {
    for (j in list) try { j.close() } catch (_: Exception) {}
}

class MdnsAdvertiser : ServiceAdvertiser {
    private var instances: List<JmDNS> = emptyList()
    private val lock = Any()
    @Volatile private var active = false

    override fun register(serviceName: String, port: Int, txt: Map<String, String>) {
        active = true
        mdnsExecutor.execute {
            if (!active) return@execute
            val list = openAll()
            for (j in list) {
                try {
                    j.registerService(ServiceInfo.create(MDNS_TYPE, serviceName, port, 0, 0, txt))
                } catch (_: Exception) {
                }
            }
            synchronized(lock) { instances = list }
        }
    }

    override fun unregister() {
        active = false
        mdnsExecutor.execute {
            val list = synchronized(lock) { instances.also { instances = emptyList() } }
            for (j in list) try { j.unregisterAllServices() } catch (_: Exception) {}
            closeAll(list)
        }
    }
}

class MdnsDiscovery(private val onPeers: (List<LanPeer>) -> Unit) : Stoppable {
    private var instances: List<JmDNS> = emptyList()
    private val peers = LinkedHashMap<String, LanPeer>()
    private val lock = Any()
    @Volatile private var active = false

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            // Ask for the address and port; serviceResolved follows
            event.dns.requestServiceInfo(event.type, event.name, 3_000)
        }

        override fun serviceRemoved(event: ServiceEvent) {
            synchronized(lock) { peers.remove(event.name) }
            publish()
        }

        override fun serviceResolved(event: ServiceEvent) {
            val info = event.info ?: return
            val resolved = info.inet4Addresses.mapNotNull { it.hostAddress }
            // The host's own list first (its main address leads), then what mDNS resolved
            val addresses = (LanTxt.parseAddresses(info.getPropertyString(LanTxt.ADDRESSES)) + resolved).distinct()
            if (addresses.isEmpty() || info.port <= 0) return
            synchronized(lock) { peers[event.name] = LanPeer(event.name, addresses, info.port, info.getPropertyString(LanTxt.ID), info.getPropertyString(LanTxt.GAME)) }
            publish()
        }
    }

    fun start() {
        active = true
        mdnsExecutor.execute {
            if (!active) return@execute
            val list = openAll()
            for (j in list) try { j.addServiceListener(MDNS_TYPE, listener) } catch (_: Exception) {}
            synchronized(lock) { instances = list }
        }
    }

    private fun publish() {
        if (active) onPeers(synchronized(lock) { mergeById(peers.values) })
    }

    override fun stop() {
        active = false
        mdnsExecutor.execute {
            val list = synchronized(lock) { instances.also { instances = emptyList() } }
            for (j in list) try { j.removeServiceListener(MDNS_TYPE, listener) } catch (_: Exception) {}
            closeAll(list)
        }
    }
}
