// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.Hosts
import io.github.sergiodavies.bughex.game.KnownHost
import io.github.sergiodavies.bughex.game.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The player's hosts and the recently joined ones. */
class HostsTest {
    private val dir: File = Files.createTempDirectory("bughex-hosts").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val apps = ArrayList<GameController>()

    private fun app(name: String) =
        GameController(scope, DesktopPlatform(DesktopStore(DesktopDirs(File(dir, "$name/config"), File(dir, "$name/data"))), File(dir, "$name/data/games")))
            .also { apps.add(it) }

    @AfterTest
    fun cleanUp() {
        onUi { apps.forEach { it.dispose() } }
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun <T> onUi(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!onUi(condition)) {
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out")
            Thread.sleep(20)
        }
    }

    @Test
    fun theListsKeepTheirOrderAndEntries() {
        val h = Hosts(PropertiesStore(File(dir, "p.properties")))
        h.saveKnown(KnownHost("Home PC", "172.16.0.1", 47474))
        h.saveKnown(KnownHost("Phone\ttab", "172.16.0.9", 47475))
        assertEquals(listOf("Home PC", "Phone tab"), h.known().map { it.name })
        // Editing replaces the entry in place, even when its address changes
        h.saveKnown(KnownHost("Home PC (new)", "172.16.0.2", 47474), replacing = h.known()[0])
        assertEquals(listOf("172.16.0.2", "172.16.0.9"), h.known().map { it.address })
        h.removeKnown(h.known()[1])
        assertEquals(1, h.known().size)

        repeat(12) { i -> h.joined(KnownHost("host $i", "10.0.0.$i", 47474, lastUsed = i.toLong())) }
        assertEquals(Hosts.MAX_RECENT, h.recent().size)
        assertEquals("host 11", h.recent().first().name)
        h.joined(KnownHost("host 5 again", "10.0.0.5", 47474))
        assertEquals("host 5 again", h.recent().first().name)
        assertEquals(1, h.recent().count { it.address == "10.0.0.5" })

        // Joining one of the player's hosts teaches it the host's installation id
        h.joined(KnownHost("x", "172.16.0.2", 47474, peerId = "pid"))
        assertEquals("pid", h.known().single().peerId)
        assertEquals("Home PC (new)", h.known().single().name)

        // Moving within the list, kept in the store
        h.saveKnown(KnownHost("B", "10.1.0.2", 47474))
        h.saveKnown(KnownHost("C", "10.1.0.3", 47474))
        assertEquals(listOf("Home PC (new)", "B", "C"), h.known().map { it.name })
        h.moveKnown(h.known()[2], -1)
        assertEquals(listOf("Home PC (new)", "C", "B"), h.known().map { it.name })
        h.moveKnown(h.known()[1], -1)
        h.moveKnown(h.known()[0], -1) // already first: no change
        assertEquals(listOf("C", "Home PC (new)", "B"), Hosts(PropertiesStore(File(dir, "p.properties"))).known().map { it.name })
        h.moveKnown(h.known()[0], 5) // past the end: goes last
        assertEquals(listOf("Home PC (new)", "B", "C"), h.known().map { it.name })

        assertTrue(KnownHost.isValidAddress("172.16.0.1") && KnownHost.isValidAddress("lagrange.local"))
        assertFalse(KnownHost.isValidAddress("bad address") || KnownHost.isValidAddress("") || KnownHost.isValidAddress("a/b"))
    }

    /** Joining by address adds the host to Recent with its own name and id; saving it makes it one of the player's hosts. */
    @Test
    fun joiningAddsToRecentAndKnownHostsJoinWithOneTap() {
        val host = app("host")
        val guest = app("guest")
        onUi { host.setDeviceName("Study PC") }
        onUi { host.hostWifi(Expansions(), HostColorChoice.White) }
        val port = onUi { host.net.value!!.port }
        onUi { guest.joinWifi("127.0.0.1", port) }
        waitUntil { guest.recentHosts.value.isNotEmpty() }
        val recent = onUi { guest.recentHosts.value.single() }
        assertEquals(KnownHost("Study PC", "127.0.0.1", port, host.deviceId, recent.lastUsed), recent)

        onUi { guest.saveKnownHost(recent) }
        onUi { guest.leaveNetworkGame() }
        onUi { host.leaveNetworkGame() }
        onUi { guest.goHome() }

        // Kept across a restart: the player's hosts as preferences, recent ones as data
        val config = File(dir, "guest/config/settings.properties").readText()
        val data = File(dir, "guest/data/data.properties").readText()
        assertTrue("known_hosts" in config && "recent_hosts" !in config)
        assertTrue("recent_hosts" in data && "known_hosts" !in data)
        val again = app("guest")
        assertEquals(listOf("Study PC"), onUi { again.knownHosts.value.map { it.name } })

        // One tap on the saved host joins it
        onUi { host.hostWifi(Expansions(), HostColorChoice.Black) }
        waitUntil { host.net.value?.port == port }
        onUi { again.joinHost(again.knownHosts.value.single()) }
        waitUntil { again.screen.value == Screen.Game && host.screen.value == Screen.Game }
        assertEquals(setOf(0), onUi { again.ui.value.localColors })
    }
}
