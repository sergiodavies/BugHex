// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

import io.github.sergiodavies.bughex.game.Stoppable
import java.io.BufferedInputStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.random.Random

/**
 * A game found on the local network. [addresses] are all the host's addresses, best first for
 * this device; [host] is the first. [id] is the hosting app's installation id (so a game announced
 * on several of the host's networks is listed once, and a host can be found again after its
 * address changed); [gameId] the hosted game's id, to recognise a saved game.
 */
data class LanPeer(val name: String, val addresses: List<String>, val port: Int, val id: String? = null, val gameId: String? = null) {
    val host: String get() = addresses.first()
}

/**
 * One entry per hosting app: a host announced on several networks can be seen more than once,
 * sometimes under a renamed service name ("BugHex lagrange (2)"); entries with the same id are merged.
 */
fun mergeById(peers: Collection<LanPeer>): List<LanPeer> {
    val byKey = LinkedHashMap<String, LanPeer>()
    for (p in peers) {
        val key = p.id ?: "name:${p.name}"
        val old = byKey[key]
        byKey[key] = if (old == null) p else old.copy(
            name = if (p.name.length < old.name.length) p.name else old.name, // keep the name without " (2)"
            addresses = (old.addresses + p.addresses).distinct(),
            gameId = old.gameId ?: p.gameId,
        )
    }
    return byKey.values.toList()
}

/**
 * Extra data in a hosted game's DNS-SD TXT record. Hosts with addresses in several subnets
 * (a second subnet on the same network, a VPN, a virtual machine bridge) announce them all, and
 * the joining device picks one in its own subnet: the address that discovery happens to report
 * may be one it can't reach. Older versions ignore the record and use that address.
 */
object LanTxt {
    const val ADDRESSES = "addrs"
    const val ID = "id"
    const val GAME = "game"

    /**
     * The record for a host: its addresses (within DNS-SD's 255-byte limit per entry), its
     * installation [id] and the [gameId] it hosts.
     */
    fun record(addresses: List<String>, id: String, gameId: String? = null): Map<String, String> {
        val kept = ArrayList<String>()
        var length = ADDRESSES.length + 1
        for (a in addresses) {
            val extra = a.length + if (kept.isEmpty()) 0 else 1
            if (length + extra > 255) break
            kept.add(a)
            length += extra
        }
        return buildMap {
            put(ADDRESSES, kept.joinToString(","))
            put(ID, id)
            if (gameId != null) put(GAME, gameId)
        }
    }

    /** Addresses from a TXT record value, ignoring anything that isn't a plain IPv4 address. */
    fun parseAddresses(value: String?): List<String> =
        value.orEmpty().split(',').map { it.trim() }.filter { LanAddresses.toInt(it) != null }

    fun newId(): String = Random.nextLong().toULong().toString(36)
}

/** Choosing among a host's addresses. */
object LanAddresses {
    /** An IPv4 address of this device with its prefix length, e.g. 10.0.0.12/24. */
    data class Subnet(val address: Int, val prefix: Int) {
        fun contains(other: Int): Boolean {
            if (prefix <= 0) return true
            val mask = if (prefix >= 32) -1 else (-1 shl (32 - prefix))
            return (address and mask) == (other and mask)
        }
    }

    fun toInt(ip: String): Int? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var v = 0
        for (p in parts) {
            if (p.isEmpty() || p.length > 3 || !p.all(Char::isDigit)) return null
            val b = p.toInt()
            if (b > 255) return null
            v = (v shl 8) or b
        }
        return v
    }

    /** This device's IPv4 subnets, from the JDK (works on Android too). */
    fun localSubnets(): List<Subnet> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { ni -> ni.interfaceAddresses.orEmpty() }
            .mapNotNull { ia ->
                val a = ia.address as? Inet4Address ?: return@mapNotNull null
                toInt(a.hostAddress ?: return@mapNotNull null)?.let { Subnet(it, ia.networkPrefixLength.toInt()) }
            }
    } catch (_: Exception) {
        emptyList()
    }

    /** Whether [address] is in one of [subnets] (this device's networks). */
    fun isOnSubnet(address: String, subnets: List<Subnet> = localSubnets()): Boolean =
        toInt(address)?.let { ip -> subnets.any { it.contains(ip) } } == true

    /**
     * Orders a host's [addresses] for connecting: those in one of this device's subnets first, the
     * others after, each group in the host's own order (which puts its main address first).
     */
    fun rankForJoining(addresses: List<String>, subnets: List<Subnet> = localSubnets()): List<String> {
        val unique = addresses.distinct()
        val (near, far) = unique.partition { isOnSubnet(it, subnets) }
        return near + far
    }

    /**
     * The address this device uses to reach other networks (the one on its default route), or null.
     * Connecting a UDP socket only picks a route: nothing is sent.
     */
    fun primaryAddress(): String? = try {
        DatagramSocket().use { s ->
            s.connect(InetAddress.getByName("192.0.2.1"), 9) // TEST-NET-1: never contacted
            (s.localAddress as? Inet4Address)?.takeIf { !it.isAnyLocalAddress && !it.isLoopbackAddress }?.hostAddress
        }
    } catch (_: Exception) {
        null
    }

    /** Puts the main address first, keeping every address (any of them may be the one that works). */
    fun mainFirst(addresses: List<String>, main: String? = primaryAddress()): List<String> =
        if (main != null && main in addresses) listOf(main) + (addresses - main) else addresses
}

/** DNS-SD service type used by every BugHex build (Android writes it without the ".local." suffix). */
const val SERVICE_TYPE = "_bughex._tcp."
const val DEFAULT_PORT = 47474

/** Advertises a hosted game on the local network. Failures are silent: joining by address still works. */
interface ServiceAdvertiser {
    /** [txt] goes in the DNS-SD TXT record (see [LanTxt]). */
    fun register(serviceName: String, port: Int, txt: Map<String, String>)
    fun unregister()

    object None : ServiceAdvertiser {
        override fun register(serviceName: String, port: Int, txt: Map<String, String>) {}
        override fun unregister() {}
    }
}

/**
 * Hosts a game over TCP: listens on [DEFAULT_PORT] (or any free port if it's taken), advertises
 * it, and hands over the first connection. The same code runs on phones and computers, so they
 * can play each other.
 */
class TcpHost(
    private val advertiser: ServiceAdvertiser,
    private val serviceName: String,
    /** This host's addresses, announced so the joining device can pick one it can reach. */
    private val addresses: List<String> = emptyList(),
    /** This app's installation id and the hosted game's id, announced with the game. */
    private val deviceId: String = LanTxt.newId(),
    private val gameId: String? = null,
    private val preferredPort: Int = DEFAULT_PORT,
) : Stoppable {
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
            advertiser.register(serviceName, ss.localPort, LanTxt.record(addresses, deviceId, gameId))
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
        fun connect(host: String, port: Int, timeoutMs: Int = 8_000): LineConnection {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            } catch (e: Exception) {
                try { socket.close() } catch (_: Exception) {}
                throw e
            }
            socket.tcpNoDelay = true
            socket.keepAlive = true
            return LineConnection(BufferedInputStream(socket.getInputStream()), socket.getOutputStream(), socket, host)
        }

        /**
         * Connects to the first of a host's [addresses] that answers, trying them in order (see
         * [LanAddresses.rankForJoining]). A single address gets the usual long timeout; with several,
         * each gets a few seconds, so an unreachable one doesn't hold up the others for long.
         */
        fun connectAny(addresses: List<String>, port: Int): LineConnection {
            require(addresses.isNotEmpty()) { "No address to connect to" }
            if (addresses.size == 1) return connect(addresses[0], port)
            var last: Exception? = null
            for (a in addresses) {
                try {
                    return connect(a, port, timeoutMs = 3_000)
                } catch (e: Exception) {
                    last = e
                }
            }
            throw last!!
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
