// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.net.DEFAULT_PORT

/**
 * A host to join by address: one the player set up ("your hosts"), or one joined recently. Useful
 * where games can't be found automatically, such as a phone on a VPN (ZeroTier, WireGuard…), where
 * the system gives apps no multicast.
 */
data class KnownHost(
    val name: String,
    /** IPv4 address or host name. */
    val address: String,
    val port: Int = DEFAULT_PORT,
    /** The host app's installation id, once known: lets it be found by discovery if its address changed. */
    val peerId: String? = null,
    val lastUsed: Long = 0,
) {
    /** Same place: a host is identified by where it is. */
    fun sameAs(other: KnownHost) = address.equals(other.address, ignoreCase = true) && port == other.port

    internal fun encode(): String = listOf(name.clean(), address.clean(), port.toString(), peerId?.clean().orEmpty(), lastUsed.toString())
        .joinToString("\t")

    companion object {
        private fun String.clean() = replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

        internal fun decode(line: String): KnownHost? {
            val f = line.split('\t')
            if (f.size < 3) return null
            val port = f[2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (f[1].isBlank()) return null
            return KnownHost(f[0].ifBlank { f[1] }, f[1], port, f.getOrNull(3)?.ifBlank { null }, f.getOrNull(4)?.toLongOrNull() ?: 0)
        }

        internal fun decodeList(text: String?): List<KnownHost> = text.orEmpty().lines().filter { it.isNotBlank() }.mapNotNull(::decode)

        internal fun encodeList(hosts: List<KnownHost>): String = hosts.joinToString("\n") { it.encode() }

        /** Whether [address] can be an IPv4 address or a host name (letters, digits, dots and hyphens). */
        fun isValidAddress(address: String): Boolean =
            address.isNotEmpty() && address.length <= 253 && address.all { it.isLetterOrDigit() || it == '.' || it == '-' }
    }
}

/** The player's hosts (kept in order) and the recently joined ones (newest first, at most [MAX_RECENT]). */
class Hosts(private val store: KeyValueStore) {
    fun known(): List<KnownHost> = KnownHost.decodeList(store.getString(KEY_KNOWN))

    fun recent(): List<KnownHost> = KnownHost.decodeList(store.getString(KEY_RECENT))

    /** Adds a host, or replaces [replacing] (an edited one). */
    fun saveKnown(host: KnownHost, replacing: KnownHost? = null) {
        val list = known().toMutableList()
        val i = list.indexOfFirst { it.sameAs(replacing ?: host) }
        if (i >= 0) list[i] = host else list.add(host)
        // An edit may now point where another entry already does: keep one
        store.put(mapOf(KEY_KNOWN to KnownHost.encodeList(list.distinctBy { it.address.lowercase() to it.port })))
    }

    /** Moves one of the player's hosts [by] places (negative: up), within the list. */
    fun moveKnown(host: KnownHost, by: Int) {
        val list = known().toMutableList()
        val from = list.indexOfFirst { it.sameAs(host) }
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.size - 1)
        if (to == from) return
        list.add(to, list.removeAt(from))
        store.put(mapOf(KEY_KNOWN to KnownHost.encodeList(list)))
    }

    fun removeKnown(host: KnownHost) {
        store.put(mapOf(KEY_KNOWN to KnownHost.encodeList(known().filterNot { it.sameAs(host) })))
    }

    /**
     * Notes a host just joined. It goes to the top of the recent list, and an entry among the
     * player's hosts at the same place learns its installation id.
     */
    fun joined(host: KnownHost) {
        val recent = (listOf(host) + recent().filterNot { it.sameAs(host) }).take(MAX_RECENT)
        val known = known()
        val updates = mutableMapOf<String, Any?>(KEY_RECENT to KnownHost.encodeList(recent))
        if (host.peerId != null && known.any { it.sameAs(host) && it.peerId != host.peerId }) {
            updates[KEY_KNOWN] = KnownHost.encodeList(known.map { if (it.sameAs(host)) it.copy(peerId = host.peerId) else it })
        }
        store.put(updates)
    }

    fun forgetRecent(host: KnownHost) {
        store.put(mapOf(KEY_RECENT to KnownHost.encodeList(recent().filterNot { it.sameAs(host) })))
    }

    companion object {
        const val MAX_RECENT = 8
        /** Preferences: the hosts the player set up. */
        const val KEY_KNOWN = "known_hosts"
        /** Data: hosts joined recently. */
        const val KEY_RECENT = "recent_hosts"
    }
}
