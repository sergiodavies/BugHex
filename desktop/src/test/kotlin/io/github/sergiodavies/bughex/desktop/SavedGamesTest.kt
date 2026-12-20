// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.GameStrings
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.SavedGame
import io.github.sergiodavies.bughex.game.SavedGames
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.Message
import io.github.sergiodavies.bughex.net.TcpHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Saving every game after each move, and resuming: local games, and network games after both apps
 * were closed, with the most advanced copy winning.
 */
class SavedGamesTest {
    private val dir: File = Files.createTempDirectory("bughex-saves").toFile()
    private val scopes = ArrayList<CoroutineScope>()
    private val controllers = ArrayList<GameController>()

    /** A fresh app instance using the settings file [name], as if the app had been started again. */
    private fun app(name: String): GameController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scopes.add(scope)
        return GameController(scope, DesktopPlatform(PropertiesStore(File(dir, "$name.properties")), File(dir, "$name-games"))).also { controllers.add(it) }
    }

    /** Closes an app instance: what happens to the game when the app is killed. */
    private fun close(c: GameController) = onUi { c.dispose() }

    private fun store(name: String) = SavedGames(PropertiesStore(File(dir, "$name.properties")), File(dir, "$name-games"))

    @AfterTest
    fun cleanUp() {
        onUi { controllers.forEach { it.dispose() } }
        scopes.forEach { it.cancel() }
        dir.deleteRecursively()
    }

    private fun <T> onUi(block: () -> T): T {
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitUntil(timeoutMs: Long = 15_000, state: () -> String = { "" }, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!onUi(condition)) {
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out after $timeoutMs ms. ${onUi(state)}")
            Thread.sleep(20)
        }
    }

    /** Whether a service advertised with mDNS on this computer is found by discovery on it, within 15 s. */
    private fun mdnsWorksHere(): Boolean {
        if (TcpHost.interfaceAddresses().isEmpty()) return false
        val name = "BugHex mdns check ${Random.nextInt(1_000_000)}"
        val adv = MdnsAdvertiser()
        adv.register(name, 47998, io.github.sergiodavies.bughex.net.LanTxt.record(TcpHost.interfaceAddresses(), "check"))
        val found = java.util.concurrent.CountDownLatch(1)
        val discovery = MdnsDiscovery { peers -> if (peers.any { it.name == name }) found.countDown() }
        discovery.start()
        return try {
            found.await(15, TimeUnit.SECONDS)
        } finally {
            discovery.stop()
            adv.unregister()
            Thread.sleep(500)
        }
    }

    /** Plays one random legal move for whichever of [players] is to move, and waits for both boards to agree. */
    private fun playRandomMove(players: List<GameController>, rnd: Random) {
        val mover = onUi { players.first { it.ui.value.isLocalTurn } }
        val snap = onUi { mover.ui.value.snapshot }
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
        waitUntil { players.all { it.ui.value.snapshot.currentTurn == snap.currentTurn + 1 } }
    }

    @Test
    fun oneFilePerGameNewestFirstAndNoLimit() {
        val s = store("plain")
        val now = System.currentTimeMillis()
        repeat(120) { i ->
            s.put(SavedGame("g$i", GameMode.PassAndPlay, "Base;NotStarted;White[1]", setOf(0, 1), created = now, updated = now + i))
        }
        val list = s.list()
        assertEquals(120, list.size) // nothing is thrown away
        assertEquals("g119", list.first().id)
        assertEquals("g0", list.last().id)
        assertEquals(120, File(dir, "plain-games").listFiles()!!.count { it.name.endsWith(".game") })

        // Saving a game again rewrites only its own file
        val before = File(dir, "plain-games/g5.game").lastModified()
        val other = File(dir, "plain-games/g6.game").readText()
        Thread.sleep(20)
        s.put(s.get("g5")!!.copy(gameString = "Base;InProgress;White[1];wG1", updated = now + 1000))
        assertEquals("g5", s.list().first().id)
        assertEquals(other, File(dir, "plain-games/g6.game").readText())
        assertTrue(File(dir, "plain-games/g5.game").lastModified() >= before)

        // An id that isn't a plain name (it may come from another device) never becomes a path
        s.put(SavedGame("../escape", GameMode.PassAndPlay, "Base;NotStarted;White[1]", setOf(0, 1), created = now, updated = now))
        assertFalse(File(dir, "escape.game").exists())
        assertNull(s.get("../escape"))

        val net = SavedGame("n1", GameMode.Network, "Base+P;InProgress;White[2];wG1;bG1 wG1-", setOf(1), AiLevel.Hard, 5, 6,
            isHost = false, peerName = "BugHex lagrange\nx", lastAddress = "10.0.0.5", lastPort = 47474)
        s.put(net)
        assertEquals(net.copy(peerName = "BugHex lagrange x"), store("plain").get("n1"))
        assertEquals(2, net.turn)
        s.delete("n1")
        assertNull(s.get("n1"))
    }

    /** Development builds of 0.3 kept the list in the settings store: it moves to files. */
    @Test
    fun theListInTheSettingsStoreMovesToFiles() {
        val props = PropertiesStore(File(dir, "dev.properties"))
        val g = SavedGame("devgame", GameMode.VsAi, "Base;InProgress;White[2];wG1;bG1 wG1-", setOf(0), AiLevel.Easy, 1, 2)
        // The text the store used to hold for that game
        val encoded = listOf("v=1", "id=devgame", "mode=VsAi", "game=${g.gameString}", "colors=0", "level=Easy", "created=1", "updated=2").joinToString("\n")
        props.put(mapOf("saves" to "devgame", "save.devgame" to encoded, "device_id" to "keepme"))
        val games = SavedGames(props, File(dir, "dev-games")).list()
        assertEquals(listOf(g), games)
        assertNull(props.getString("saves"))
        assertNull(props.getString("save.devgame"))
        assertEquals("keepme", props.getString("device_id"))
    }

    @Test
    fun theSingleSaveOfVersion02IsKept() {
        val props = PropertiesStore(File(dir, "old.properties"))
        props.put(mapOf("game" to "Base+M;InProgress;White[2];wQ;bQ wQ-", "mode" to "VsAi", "level" to "Hard", "human" to 1))
        val games = SavedGames(props, File(dir, "old-games")).list()
        assertEquals(1, games.size)
        assertEquals(GameMode.VsAi, games[0].mode)
        assertEquals(AiLevel.Hard, games[0].aiLevel)
        assertEquals(setOf(1), games[0].localColors)
        assertNull(props.getString("game"))
    }

    @Test
    fun gamesAgainstTheComputerAndOnOneDeviceResumeAfterARestart() {
        val a = app("local")
        onUi { a.startVsAi(Expansions(), 0, AiLevel.Easy) }
        onUi { a.onHandPieceTapped(PieceName.wS1) }
        onUi { a.onHexTapped(0, 0) }
        waitUntil { a.ui.value.snapshot.currentTurn == 2 && !a.ui.value.aiThinking }
        val vsAi = onUi { a.ui.value.snapshot.gameString }
        onUi { a.startPassAndPlay(Expansions(mosquito = false)) }
        onUi { a.onHandPieceTapped(PieceName.wG1) }
        onUi { a.onHexTapped(0, 0) }
        onUi { a.confirmMove() }
        val local = onUi { a.ui.value.snapshot.gameString }
        close(a)

        val b = app("local")
        val games = onUi { b.savedGames.value }
        assertEquals(listOf(GameMode.PassAndPlay, GameMode.VsAi), games.map { it.mode })
        assertEquals(listOf(local, vsAi), games.map { it.gameString })

        // Resuming the game against the computer: the computer still plays Black
        onUi { assertTrue(b.resume(games[1].id)) }
        assertEquals(vsAi, onUi { b.ui.value.snapshot.gameString })
        assertEquals(GameMode.VsAi, onUi { b.ui.value.mode })
        onUi { b.onHandPieceTapped(PieceName.wQ) }
        onUi { b.ui.value.targets.first().destination.let { d -> b.onHexTapped(d.q, d.r) } }
        waitUntil { b.ui.value.snapshot.currentTurn == 4 && !b.ui.value.aiThinking }
        // Still one save for that game, now with four moves
        assertEquals(4, onUi { b.savedGames.value.first { it.id == games[1].id }.turn })
        assertEquals(2, onUi { b.savedGames.value.size })

        // Resigning ends the game and removes it from the list
        onUi { b.resign() }
        assertEquals(listOf(games[0].id), onUi { b.savedGames.value.map { it.id } })
    }

    /** Extreme: the chosen time is kept with the game and offered again; "Move now" ends the search. */
    @Test
    fun extremeLevelKeepsItsTimeAndCanBeToldToMoveNow() {
        val a = app("extreme")
        assertEquals(AiLevel.DEFAULT_SECONDS, onUi { a.extremeSeconds.value })
        // The player is Black, so the computer moves first, with two minutes to think
        onUi { a.startVsAi(Expansions(), 1, AiLevel.Extreme, 120) }
        assertEquals(120, onUi { a.ui.value.aiSeconds })
        waitUntil { a.ui.value.aiThinking }
        Thread.sleep(300)
        val asked = System.currentTimeMillis()
        onUi { a.moveNow() }
        waitUntil(5_000) { a.ui.value.snapshot.currentTurn == 1 && !a.ui.value.aiThinking }
        assertTrue(System.currentTimeMillis() - asked < 5_000)
        assertEquals(120, onUi { a.extremeSeconds.value })
        val saved = store("extreme").list().single()
        assertEquals(AiLevel.Extreme, saved.aiLevel)
        assertEquals(120, saved.aiSeconds)
        close(a)

        // After a restart: the time is offered again, and the resumed game keeps it
        val b = app("extreme")
        assertEquals(120, onUi { b.extremeSeconds.value })
        onUi { assertTrue(b.resume(saved.id)) }
        assertEquals(AiLevel.Extreme, onUi { b.ui.value.aiLevel })
        assertEquals(120, onUi { b.ui.value.aiSeconds })

        // A time out of range in the file is brought within range
        val file = File(dir, "extreme-games").listFiles()!!.single()
        assertTrue(file.readText().lines().contains("seconds=120"))
        file.writeText(file.readText().replace("seconds=120", "seconds=99999"))
        assertEquals(AiLevel.MAX_SECONDS, store("extreme").list().single().aiSeconds)
    }

    /** Both apps closed mid-game (same copies on both): the host hosts again, the guest rejoins. */
    @Test
    fun networkGameResumesAfterBothAppsWereClosed() {
        val (gameId, port, played) = playNetworkGame(moves = 7)
        val host = app("host")
        val guest = app("guest")
        assertEquals(played, onUi { host.savedGames.value.single().gameString })

        onUi { assertTrue(host.resume(gameId)) }
        assertEquals(Screen.Lobby, onUi { host.screen.value })
        assertEquals(port, onUi { host.net.value!!.port }) // same port as before, so the guest finds it
        onUi { assertTrue(guest.resume(gameId)) }
        waitUntil { guest.screen.value == Screen.Game && host.screen.value == Screen.Game }
        assertEquals(played, onUi { guest.ui.value.snapshot.gameString })
        assertEquals(played, onUi { host.ui.value.snapshot.gameString })

        // And the game goes on, saved on both
        playRandomMove(listOf(host, guest), Random(1))
        assertEquals(8, onUi { guest.savedGames.value.single().turn })
        assertEquals(8, onUi { host.savedGames.value.single().turn })
    }

    /** The host missed the guest's last move before the connection dropped: the guest's copy wins. */
    @Test
    fun theGuestsMoreAdvancedCopyWins() {
        val (gameId, _, played) = playNetworkGame(moves = 7)
        val shorter = dropLastMove(played)
        store("host").let { s -> s.put(s.get(gameId)!!.copy(gameString = shorter)) }

        val host = app("host")
        val guest = app("guest")
        onUi { host.resume(gameId) }
        onUi { guest.resume(gameId) }
        waitUntil { host.ui.value.snapshot.gameString == played && guest.screen.value == Screen.Game }
        assertEquals(played, onUi { guest.ui.value.snapshot.gameString })
        assertNotNull(onUi { host.ui.value.message }) // "Game resumed … with the last move from …"
        assertEquals(played, onUi { host.savedGames.value.single().gameString })
        assertEquals(NetState.Status.Connected, onUi { host.net.value!!.status })
    }

    /** The guest missed the host's last move: the host's copy wins. */
    @Test
    fun theHostsMoreAdvancedCopyWins() {
        val (gameId, _, played) = playNetworkGame(moves = 6)
        store("guest").let { s -> s.put(s.get(gameId)!!.copy(gameString = dropLastMove(played))) }

        val host = app("host")
        val guest = app("guest")
        onUi { host.resume(gameId) }
        onUi { guest.resume(gameId) }
        waitUntil { guest.screen.value == Screen.Game && guest.ui.value.snapshot.gameString == played }
        assertEquals(played, onUi { guest.savedGames.value.single().gameString })
    }

    /** Copies that disagree (not one the start of the other): the host's is used, and the guest is told. */
    @Test
    fun copiesThatDisagreeFollowTheHost() {
        val (gameId, _, played) = playNetworkGame(moves = 6)
        val other = Board6.otherGame(played)
        store("guest").let { s -> s.put(s.get(gameId)!!.copy(gameString = other)) }

        val host = app("host")
        val guest = app("guest")
        onUi { host.resume(gameId) }
        onUi { guest.resume(gameId) }
        waitUntil { guest.screen.value == Screen.Game && guest.ui.value.snapshot.gameString == played }
        assertTrue(onUi { guest.ui.value.message }!!.contains("differed"))
    }

    /** HELLO carries the installation id and the chosen name, which may contain spaces. */
    @Test
    fun helloCarriesIdAndName() {
        val m = Message.Hello(Message.PROTOCOL_VERSION, "k3x9", "Sergio's Zenfone 8 Flip")
        assertEquals("HELLO bughex 3 k3x9 Sergio's Zenfone 8 Flip", m.encode())
        assertEquals(m, Message.decode(m.encode()))
        assertEquals(Message.Hello(2, null, null), Message.decode("HELLO bughex 2"))
    }

    /** The chosen name is kept across restarts, sent to the other device and saved there; the id never changes. */
    @Test
    fun chosenNameAndInstallationId() {
        val host = app("host")
        val id = host.deviceId
        onUi { host.setDeviceName("  Kitchen   PC \n") }
        assertEquals("Kitchen PC", onUi { host.deviceName.value })
        close(host)
        val again = app("host")
        assertEquals(id, again.deviceId)
        assertEquals("Kitchen PC", onUi { again.deviceName.value })

        val guest = app("guest")
        onUi { again.hostWifi(Expansions(), HostColorChoice.White) }
        val port = onUi { again.net.value!!.port }
        onUi { guest.joinWifi("127.0.0.1", port) }
        waitUntil { guest.screen.value == Screen.Game && again.screen.value == Screen.Game }
        playRandomMove(listOf(again, guest), Random(3))
        val saved = onUi { guest.savedGames.value.single() }
        assertEquals("Kitchen PC", saved.peerName)
        assertEquals(id, saved.peerId)
        assertEquals(guest.deviceId, onUi { again.savedGames.value.single().peerId })

        // The installation id can be changed for debugging, within what HELLO and DNS-SD can carry
        assertFalse(onUi { again.setDeviceId("has space") })
        assertFalse(onUi { again.setDeviceId("") })
        assertTrue(onUi { again.setDeviceId("debug-PC_1") })
        assertEquals("debug-PC_1", app("host").deviceId) // kept across restarts
        onUi { again.newDeviceId() }
        assertTrue(again.deviceId != "debug-PC_1" && again.deviceId.isNotEmpty())

        // A blank name goes back to the default
        onUi { again.setDeviceName(" ") }
        assertEquals(DesktopPlatform().defaultDeviceName, onUi { again.deviceName.value })
    }

    /** The host's address changed: the guest doesn't find it there, looks for its id on the network, and rejoins. */
    @Test
    fun guestFindsTheHostAgainAfterItsAddressChanged() {
        // Needs mDNS to work on this computer: a firewall that drops multicast (UDP 5353) makes the
        // test meaningless rather than failed, as the app then falls back to the address list
        org.junit.Assume.assumeTrue(
            "mDNS doesn't work on this computer (no network, or UDP port 5353 blocked): skipping",
            mdnsWorksHere(),
        )
        val (gameId, _, played) = playNetworkGame(moves = 5)
        store("guest").let { s -> s.put(s.get(gameId)!!.copy(lastAddress = "192.0.2.1")) } // an address nobody answers on

        val host = app("host")
        val guest = app("guest")
        onUi { host.resume(gameId) }
        onUi { guest.resume(gameId) }
        waitUntil(40_000, { "guest: ${guest.net.value}\nhost: ${host.net.value}" }) {
            guest.screen.value == Screen.Game && host.screen.value == Screen.Game
        }
        assertEquals(played, onUi { guest.ui.value.snapshot.gameString })
        // The address that worked is remembered for next time
        playRandomMove(listOf(host, guest), Random(9))
        assertTrue(onUi { guest.savedGames.value.single().lastAddress } != "192.0.2.1")
    }

    /** The host's side of SYNC, as a phone would send it: taken only if the host's game is the start of it. */
    @Test
    fun syncOnTheWire() {
        val s = store("wire")
        val now = System.currentTimeMillis()
        s.put(SavedGame("wireid", GameMode.Network, "Base;InProgress;White[2];wG1;bG1 wG1-", setOf(0), created = now, updated = now, isHost = true))
        val host = app("wire")
        onUi { host.resume("wireid") }
        val port = onUi { host.net.value!!.port }

        val phone: LineConnection = TcpHost.connect("127.0.0.1", port)
        val received = LinkedBlockingQueue<Message>()
        phone.start(onMessage = { received.put(it) }, onClosed = {})
        phone.send(Message.Hello(Message.PROTOCOL_VERSION))
        assertEquals(Message.PROTOCOL_VERSION, (received.poll(10, TimeUnit.SECONDS) as Message.Hello).version)
        assertEquals(Message.Start(0, "wireid", "Base;InProgress;White[2];wG1;bG1 wG1-"), received.poll(10, TimeUnit.SECONDS))
        assertEquals(Message.Assist(false), received.poll(10, TimeUnit.SECONDS))

        // A copy that isn't this game plus moves: the host sends its own again
        phone.send(Message.Sync("Base;InProgress;Black[2];wA1;bA1 wA1-;wQ -wA1"))
        assertEquals(Message.Start(0, "wireid", "Base;InProgress;White[2];wG1;bG1 wG1-"), received.poll(10, TimeUnit.SECONDS))
        assertEquals(Message.Assist(false), received.poll(10, TimeUnit.SECONDS))

        // This game plus a move: taken
        phone.send(Message.Sync("Base;InProgress;Black[2];wG1;bG1 wG1-;wQ -wG1"))
        waitUntil { host.ui.value.snapshot.currentTurn == 3 }
        assertEquals("Base;InProgress;Black[2];wG1;bG1 wG1-;wQ -wG1", onUi { host.savedGames.value.single().gameString })
        phone.close()
    }

    /**
     * Plays a network game between "host" and "guest" over TCP and closes both apps.
     * Returns the game id, the host's port and the game as played.
     */
    private fun playNetworkGame(moves: Int): Triple<String, Int, String> {
        val host = app("host")
        val guest = app("guest")
        onUi { host.hostWifi(Expansions(), HostColorChoice.White) }
        val port = onUi { host.net.value!!.port }
        onUi { guest.joinWifi("127.0.0.1", port) }
        waitUntil { guest.screen.value == Screen.Game && host.screen.value == Screen.Game }
        val rnd = Random(42)
        repeat(moves) { playRandomMove(listOf(host, guest), rnd) }
        val played = onUi { host.ui.value.snapshot.gameString }
        assertEquals(played, onUi { guest.ui.value.snapshot.gameString })
        val id = onUi { host.savedGames.value.single().id }
        close(guest)
        close(host)
        Thread.sleep(200)
        assertFalse(GameStrings.moves(played).isEmpty())
        return Triple(id, port, played)
    }

    private fun dropLastMove(gameString: String): String {
        val board = io.github.sergiodavies.bughex.engine.Board.tryParseGameString(gameString)!!
        board.tryUndoLastMove()
        return board.getGameString()
    }

    /** Another legal game of the same type and length, differing in its first move. */
    private object Board6 {
        fun otherGame(gameString: String): String {
            val moves = GameStrings.moves(gameString)
            val board = io.github.sergiodavies.bughex.engine.Board.tryParseGameString(gameString.substringBefore(';') + ";NotStarted;White[1]")!!
            val rnd = Random(7)
            while (board.currentTurn < moves.size) {
                val valid = board.getValidMoves().toList()
                val m = valid.filter { board.getMoveString(it) != moves.getOrNull(board.currentTurn) }.ifEmpty { valid }.random(rnd)
                board.play(m, board.getMoveString(m))
            }
            return board.getGameString()
        }
    }
}
