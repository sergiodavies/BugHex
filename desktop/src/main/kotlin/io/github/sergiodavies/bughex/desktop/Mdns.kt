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

/**
 * JmDNS calls block: opening an instance and registering a service take a moment each (probing),
 * closing one sends goodbyes and waits. They run on their own threads, one per interface, so a
 * computer with many interfaces (VPNs, virtual machine bridges) isn't kept waiting for each in turn,
 * and one advertiser or discovery closing never delays another one starting.
 */
private val mdnsPool = Executors.newCachedThreadPool { r -> Thread(r, "bughex-mdns").apply { isDaemon = true } }

/** Runs [op] on every item at once and waits for all of them; failures are ignored. */
private fun <T, R> parallel(items: List<T>, op: (T) -> R): List<R> =
    items.map { item -> mdnsPool.submit<R?> { runCatching { op(item) }.getOrNull() } }
        .mapNotNull { runCatching { it.get() }.getOrNull() }

private fun openAll(): List<JmDNS> = parallel(TcpHost.interfaceAddresses()) { a ->
    JmDNS.create(InetAddress.getByName(a), "bughex-${Random.nextInt(0, Int.MAX_VALUE).toString(36)}")
}

private fun closeAll(list: List<JmDNS>) {
    parallel(list) { it.close() }
}

/** One thread per advertiser or discovery, so its start and stop happen in order. */
private fun serialExecutor() = Executors.newSingleThreadExecutor { r -> Thread(r, "bughex-mdns-control").apply { isDaemon = true } }

class MdnsAdvertiser : ServiceAdvertiser {
    private var instances: List<JmDNS> = emptyList()
    private val lock = Any()
    private val serial = serialExecutor()
    @Volatile private var active = false

    override fun register(serviceName: String, port: Int, txt: Map<String, String>) {
        active = true
        serial.execute {
            if (!active) return@execute
            val list = openAll()
            parallel(list) { j -> j.registerService(ServiceInfo.create(MDNS_TYPE, serviceName, port, 0, 0, txt)) }
            synchronized(lock) { instances = list }
        }
    }

    override fun unregister() {
        active = false
        runCatching {
            serial.execute {
                val list = synchronized(lock) { instances.also { instances = emptyList() } }
                parallel(list) { j -> j.unregisterAllServices(); j.close() }
            }
            serial.shutdown() // the queued work still runs; a second unregister finds nothing to do
        }
    }
}

class MdnsDiscovery(private val onPeers: (List<LanPeer>) -> Unit) : Stoppable {
    private var instances: List<JmDNS> = emptyList()
    private val peers = LinkedHashMap<String, LanPeer>()
    private val lock = Any()
    private val serial = serialExecutor()
    @Volatile private var active = false

    private val listener = object : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) {
            // Ask for the address, port and TXT record; serviceResolved follows
            event.dns.requestServiceInfo(event.type, event.name, 3_000)
        }

        override fun serviceRemoved(event: ServiceEvent) {
            synchronized(lock) { peers.remove(event.name) }
            publish()
        }

        override fun serviceResolved(event: ServiceEvent) {
            val info = event.info ?: return
            if (info.port <= 0) return
            val resolved = info.inet4Addresses.mapNotNull { it.hostAddress }
            val txtAddresses = LanTxt.parseAddresses(info.getPropertyString(LanTxt.ADDRESSES))
            val id = info.getPropertyString(LanTxt.ID)
            val gameId = info.getPropertyString(LanTxt.GAME)
            synchronized(lock) {
                // The same game is seen through each of this computer's interfaces, and an answer may
                // come without its TXT record: merge, so what one answer told us isn't lost by the next
                val old = peers[event.name]
                val addresses = (txtAddresses.ifEmpty { old?.addresses.orEmpty() } + resolved + old?.addresses.orEmpty()).distinct()
                if (addresses.isEmpty()) return
                peers[event.name] = LanPeer(event.name, addresses, info.port, id ?: old?.id, gameId ?: old?.gameId)
            }
            if (id == null) {
                // No TXT record yet: ask again, in the background
                mdnsPool.execute { runCatching { event.dns.requestServiceInfo(event.type, event.name, true, 3_000) } }
            }
            publish()
        }
    }

    fun start() {
        active = true
        serial.execute {
            if (!active) return@execute
            val list = openAll()
            parallel(list) { j -> j.addServiceListener(MDNS_TYPE, listener) }
            synchronized(lock) { instances = list }
        }
    }

    private fun publish() {
        if (active) onPeers(synchronized(lock) { mergeById(peers.values) })
    }

    override fun stop() {
        active = false
        runCatching {
            serial.execute {
                val list = synchronized(lock) { instances.also { instances = emptyList() } }
                parallel(list) { j -> j.removeServiceListener(MDNS_TYPE, listener); j.close() }
            }
            serial.shutdown() // the queued work still runs; a second stop finds nothing to do
        }
    }
}
