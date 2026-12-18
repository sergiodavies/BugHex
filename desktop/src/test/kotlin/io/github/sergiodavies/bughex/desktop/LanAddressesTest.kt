// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.net.LanAddresses
import io.github.sergiodavies.bughex.net.LanAddresses.Subnet
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.LanTxt
import io.github.sergiodavies.bughex.net.mergeById
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Picking a reachable address among a host's, as when a PC has addresses in two subnets of one network. */
class LanAddressesTest {
    private fun subnet(ip: String, prefix: Int) = Subnet(LanAddresses.toInt(ip)!!, prefix)

    @Test
    fun addressesInTheJoinersSubnetComeFirst() {
        // The phone is on 10.0.0.0/24; the PC announces a 192.168.240.x address first
        val phone = listOf(subnet("10.0.0.37", 24))
        assertEquals(
            listOf("10.0.0.5", "192.168.240.3", "172.17.0.1"),
            LanAddresses.rankForJoining(listOf("192.168.240.3", "10.0.0.5", "172.17.0.1"), phone),
        )
        // Nothing in common: the host's order is kept
        assertEquals(listOf("192.168.240.3", "10.0.0.5"), LanAddresses.rankForJoining(listOf("192.168.240.3", "10.0.0.5"), emptyList()))
        // A /8 network contains any 10.x address
        assertEquals(listOf("10.20.30.40", "192.168.1.2"), LanAddresses.rankForJoining(listOf("192.168.1.2", "10.20.30.40"), listOf(subnet("10.0.0.1", 8))))
    }

    @Test
    fun mainAddressFirstKeepsTheOthers() {
        assertEquals(listOf("10.0.0.5", "192.168.240.3", "172.17.0.1"), LanAddresses.mainFirst(listOf("192.168.240.3", "10.0.0.5", "172.17.0.1"), "10.0.0.5"))
        assertEquals(listOf("192.168.240.3", "10.0.0.5"), LanAddresses.mainFirst(listOf("192.168.240.3", "10.0.0.5"), null))
    }

    @Test
    fun txtRecordRoundTripsAndFitsDnsSd() {
        val rec = LanTxt.record(listOf("10.0.0.5", "192.168.240.3"), "abc")
        assertEquals("10.0.0.5,192.168.240.3", rec[LanTxt.ADDRESSES])
        assertEquals(listOf("10.0.0.5", "192.168.240.3"), LanTxt.parseAddresses(rec[LanTxt.ADDRESSES]))
        assertEquals(listOf("10.0.0.5"), LanTxt.parseAddresses("10.0.0.5, not-an-ip,300.1.1.1,,fe80::1"))
        assertEquals(emptyList(), LanTxt.parseAddresses(null))
        val many = (1..40).map { "192.168.100.$it" }
        val kept = LanTxt.record(many, "x")[LanTxt.ADDRESSES]!!
        assert(LanTxt.ADDRESSES.length + 1 + kept.length <= 255)
        assertEquals(many.take(LanTxt.parseAddresses(kept).size), LanTxt.parseAddresses(kept))
        assertNull(LanAddresses.toInt("1.2.3"))
    }

    @Test
    fun oneEntryPerHost() {
        val merged = mergeById(
            listOf(
                LanPeer("BugHex lagrange", listOf("10.0.0.5"), 47474, "id1"),
                LanPeer("BugHex lagrange (2)", listOf("192.168.240.3"), 47474, "id1"),
                LanPeer("BugHex Pixel", listOf("10.0.0.9"), 47474, null),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals(LanPeer("BugHex lagrange", listOf("10.0.0.5", "192.168.240.3"), 47474, "id1"), merged[0])
    }
}
