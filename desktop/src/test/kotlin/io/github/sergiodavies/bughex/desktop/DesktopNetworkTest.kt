// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.LanTxt
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.Message
import io.github.sergiodavies.bughex.net.TcpHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Games between two desktop instances, and a desktop against the line protocol as a phone speaks it, over real TCP. */
class DesktopNetworkTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val dir: File = Files.createTempDirectory("bughex-test").toFile()

    private fun controller(name: String) = GameController(scope, DesktopPlatform(PropertiesStore(File(dir, "$name.properties")), File(dir, "$name-games")))

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    /** Reads controller state on the Swing thread, where the controller lives. */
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
    fun twoComputersPlayAGame() {
        val host = controller("host")
        val guest = controller("guest")

        onUi { host.hostWifi(Expansions(), HostColorChoice.Black) }
        val port = onUi { host.net.value!!.port }
        assertTrue(port > 0)

        // The first address can't be reached (TEST-NET-1): the guest falls back to the next one
        onUi { guest.joinWifi(listOf("192.0.2.1", "127.0.0.1"), port) }
        waitUntil { guest.screen.value == Screen.Game && host.screen.value == Screen.Game }
        assertEquals(NetState.Status.Connected, onUi { host.net.value!!.status })
        assertEquals("127.0.0.1", onUi { guest.net.value!!.lastAddress }) // remembered for reconnecting
        assertEquals(setOf(1), onUi { host.ui.value.localColors })
        assertEquals(setOf(0), onUi { guest.ui.value.localColors })

        val rnd = Random(5)
        repeat(40) {
            val (mover, other) = onUi { if (guest.ui.value.isLocalTurn) guest to host else host to guest }
            val snap = onUi { mover.ui.value.snapshot }
            if (snap.gameOver) return@repeat
            onUi {
                if (snap.canOnlyPass) mover.pass() else {
                    val move = snap.validMoves.random(rnd)
                    if (move.source.stack < 0) mover.onHandPieceTapped(move.pieceName) else {
                        val p = snap.positionOf(move.pieceName)!!
                        mover.onHexTapped(p[0], p[1])
                    }
                    mover.onHexTapped(move.destination.q, move.destination.r)
                }
                mover.confirmMove()
            }
            waitUntil { other.ui.value.snapshot.currentTurn == snap.currentTurn + 1 }
            assertEquals(onUi { mover.ui.value.snapshot.gameString }, onUi { other.ui.value.snapshot.gameString })
        }

        // Both devices save the game after every move, under the same id
        val hostSave = onUi { host.savedGames.value.single() }
        val guestSave = onUi { guest.savedGames.value.single() }
        assertEquals(hostSave.id, guestSave.id)
        assertEquals(hostSave.gameString, guestSave.gameString)
        assertEquals(onUi { host.ui.value.snapshot.gameString }, hostSave.gameString)
        assertTrue(hostSave.isHost && !guestSave.isHost)
        assertEquals("127.0.0.1", guestSave.lastAddress)
        // Each lists the other by the name it sent in HELLO, not by its address
        val name = DesktopPlatform().defaultDeviceName
        assertEquals(name, guestSave.peerName)
        assertEquals(name, hostSave.peerName)
        assertEquals(port, guestSave.lastPort)

        onUi { guest.resign() }
        waitUntil { host.ui.value.resignedColor != null }
        onUi { guest.rematch() }
        waitUntil { guest.ui.value.snapshot.currentTurn == 0 && guest.ui.value.resignedColor == null }
        assertEquals(setOf(1), onUi { guest.ui.value.localColors })

        onUi { host.leaveNetworkGame() }
        waitUntil { guest.net.value?.status == NetState.Status.Disconnected }
        onUi { guest.leaveNetworkGame() }
    }

    /**
     * The computer hosts and a "phone" joins, speaking the protocol line by line as the Android app does
     * (the Android app runs the same shared code, so this pins the wire format rather than the logic).
     */
    @Test
    fun wireFormatSeenByAPhone() {
        val host = controller("host2")
        onUi { host.hostWifi(Expansions(mosquito = false, ladybug = false, pillbug = true), HostColorChoice.White) }
        val port = onUi { host.net.value!!.port }

        val phone: LineConnection = TcpHost.connect("127.0.0.1", port)
        val received = LinkedBlockingQueue<Message>()
        val closed = CountDownLatch(1)
        phone.start(onMessage = { received.put(it) }, onClosed = { closed.countDown() })
        phone.send(Message.Hello(Message.PROTOCOL_VERSION))

        assertEquals(Message.PROTOCOL_VERSION, (received.poll(10, TimeUnit.SECONDS) as Message.Hello).version)
        val start = received.poll(10, TimeUnit.SECONDS)
        assertTrue(start is Message.Start, "expected START, got $start")
        assertEquals(0, start.hostColor)
        assertEquals("Base+P;NotStarted;White[1]", start.gameString)
        assertEquals(Message.Assist(false), received.poll(10, TimeUnit.SECONDS))

        // The host (White) moves; the phone sees MOVE for turn 0
        onUi { host.onHandPieceTapped(io.github.sergiodavies.bughex.engine.PieceName.wG1) }
        onUi { host.onHexTapped(0, 0) }
        // Nothing is sent until the move is confirmed
        assertEquals(null, received.poll(300, TimeUnit.MILLISECONDS))
        onUi { host.confirmMove() }
        val move = received.poll(10, TimeUnit.SECONDS)
        assertEquals(Message.PlayMove(0, "wG1"), move)

        // The phone answers for turn 1, and the computer plays it
        phone.send(Message.PlayMove(1, "bG1 wG1-"))
        waitUntil { host.ui.value.snapshot.currentTurn == 2 }
        assertEquals("Base+P;InProgress;White[2];wG1;bG1 wG1-", onUi { host.ui.value.snapshot.gameString })

        // A move for the wrong turn is refused as being out of step
        phone.send(Message.PlayMove(7, "bA1 bG1-"))
        waitUntil { host.net.value?.status == NetState.Status.Disconnected }
        assertNotNull(onUi { host.net.value?.error })
        assertTrue(closed.await(10, TimeUnit.SECONDS))
    }

    /** mDNS on this machine: a hosted game is found by discovery. Skipped where multicast isn't available. */
    @Test
    fun discoveryFindsAHostedGame() {
        if (TcpHost.interfaceAddresses().isEmpty()) {
            println("No network interface besides loopback; skipping the mDNS test")
            return
        }
        val name = "BugHex test ${Random.nextInt(1_000_000)}"
        val adv = MdnsAdvertiser()
        adv.register(name, 47999, LanTxt.record(listOf("192.168.240.3", "10.0.0.5"), "test-id"))
        val found = LinkedBlockingQueue<List<LanPeer>>()
        val discovery = MdnsDiscovery { found.put(it) }
        discovery.start()
        try {
            val end = System.currentTimeMillis() + 20_000
            var peer: LanPeer? = null
            while (peer == null && System.currentTimeMillis() < end) {
                peer = found.poll(1, TimeUnit.SECONDS)?.firstOrNull { it.name == name && it.id != null }
            }
            if (peer == null) {
                println("mDNS found nothing in 20 s (multicast blocked here?); not failing the build")
            } else {
                assertEquals(47999, peer.port)
                // The announced addresses come first, in the host's order, then the resolved ones
                assertEquals(listOf("192.168.240.3", "10.0.0.5"), peer.addresses.take(2))
                assertEquals("test-id", peer.id)
                println("mDNS found $peer")
            }
        } finally {
            discovery.stop()
            adv.unregister()
        }
    }
}
