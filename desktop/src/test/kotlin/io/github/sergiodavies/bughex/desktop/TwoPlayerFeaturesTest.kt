// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.Record
import io.github.sergiodavies.bughex.game.SavedGames
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.game.Outcome
import io.github.sergiodavies.bughex.net.Message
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A game White wins on its last move ("wA2 -bB2"), found by the engine against random moves. */
internal const val WON_GAME =
    "Base;WhiteWins;Black[8];wS1;bA1 wS1\\;wA1 wS1/;bB1 bA1-;wS2 -wS1;bQ bB1\\;wQ -wS2;bG1 bQ\\;wA2 wA1-;bA2 /bQ;wA2 /bA2;bG2 bG1/;wA1 bA1\\;bB2 bG2/;wA2 -bB2"

/** The same game before White's winning move. */
internal fun beforeTheWin(): String = Board.parseGameString(WON_GAME).also { it.tryUndoLastMove() }.getGameString()

/**
 * Version 0.4: confirming moves in two-player games, undo requests, chat and agreeing on hints in
 * network games, the record of wins, and the advantage bar.
 */
class TwoPlayerFeaturesTest {
    private val dir: File = Files.createTempDirectory("bughex-04").toFile()
    private val scopes = ArrayList<CoroutineScope>()
    private val controllers = ArrayList<GameController>()

    private fun app(name: String): GameController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scopes.add(scope)
        return GameController(scope, DesktopPlatform(PropertiesStore(File(dir, "$name.properties")), File(dir, "$name-games"))).also { controllers.add(it) }
    }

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

    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!onUi(condition)) {
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out after $timeoutMs ms")
            Thread.sleep(20)
        }
    }

    /** A network game between "host" (White) and "guest" over TCP on this machine. */
    private fun pair(): Pair<GameController, GameController> {
        val host = app("host")
        val guest = app("guest")
        onUi { host.hostWifi(Expansions(), HostColorChoice.White) }
        val port = onUi { host.net.value!!.port }
        onUi { guest.joinWifi("127.0.0.1", port) }
        waitUntil { guest.screen.value == Screen.Game && host.screen.value == Screen.Game && host.ui.value.online && guest.ui.value.online }
        return host to guest
    }

    /** Places [piece] from hand next to the hive (or in the centre), without confirming. */
    private fun place(c: GameController, piece: Int) = onUi {
        c.onHandPieceTapped(piece)
        val d = c.ui.value.targets.first().destination
        c.onHexTapped(d.q, d.r)
    }

    @Test
    fun movesOnOneDeviceWaitForConfirmAndArentSavedUntilThen() {
        val a = app("local")
        onUi { a.startPassAndPlay(Expansions()) }
        val start = onUi { a.ui.value.snapshot.gameString }
        place(a, PieceName.wG1)
        assertTrue(onUi { a.ui.value.pendingMove })
        assertEquals(1, onUi { a.ui.value.snapshot.currentTurn }) // shown in place
        assertFalse(onUi { a.ui.value.isLocalTurn }) // Black can't move yet
        assertFalse(onUi { a.ui.value.canUndo })
        assertEquals(start, store("local").list().single().gameString) // not saved yet

        // Taken back: as if it never happened
        onUi { a.takeBackMove() }
        assertFalse(onUi { a.ui.value.pendingMove })
        assertEquals(start, onUi { a.ui.value.snapshot.gameString })

        // Confirmed: saved, and Black's turn
        place(a, PieceName.wG1)
        onUi { a.confirmMove() }
        assertFalse(onUi { a.ui.value.pendingMove })
        assertEquals(1, store("local").list().single().turn)
        assertTrue(onUi { a.ui.value.isLocalTurn })

        // A move left unconfirmed when the app closes is lost
        place(a, PieceName.bG1)
        onUi { a.dispose() }
        assertEquals(1, store("local").list().single().turn)
    }

    @Test
    fun aWinningMoveCountsOnlyOnceConfirmed() {
        val a = app("local")
        onUi { assertTrue(a.loadGame(beforeTheWin(), GameMode.PassAndPlay)) }
        val win = Board.parseGameString(beforeTheWin()).tryParseMove("wA2 -bB2")!!.first
        onUi {
            val p = a.ui.value.snapshot.positionOf(win.pieceName)!!
            a.onHexTapped(p[0], p[1])
            a.onHexTapped(win.destination.q, win.destination.r)
        }
        assertTrue(onUi { a.ui.value.snapshot.gameOver })
        assertFalse(onUi { a.ui.value.finished }) // not until confirmed
        onUi { a.confirmMove() }
        assertTrue(onUi { a.ui.value.finished })
        // Games on one device don't count in the record
        assertTrue(onUi { a.tallies.value.isEmpty() })
    }

    @Test
    fun recordCountsGamesAgainstTheComputerOnceAndNotResignations() {
        val a = app("rec")
        // The player is White and wins
        onUi { assertTrue(a.loadGame(beforeTheWin(), GameMode.VsAi, humanColor = 0, level = AiLevel.Hard)) }
        val win = Board.parseGameString(beforeTheWin()).tryParseMove("wA2 -bB2")!!.first
        fun playWin() = onUi {
            val p = a.ui.value.snapshot.positionOf(win.pieceName)!!
            a.onHexTapped(p[0], p[1])
            a.onHexTapped(win.destination.q, win.destination.r)
        }
        playWin()
        assertTrue(onUi { a.ui.value.finished })
        assertEquals(listOf(Triple("Hard", 1, 0)), onUi { a.tallies.value.map { Triple(it.name, it.wins, it.losses) } })

        // Undone and won again: still one game
        onUi { a.undo() }
        playWin()
        assertEquals(1, onUi { a.tallies.value.single().games })

        // A resigned game doesn't count
        onUi { a.startVsAi(Expansions(), 0, AiLevel.Easy) }
        onUi { a.resign() }
        assertEquals(1, onUi { a.tallies.value.sumOf { it.games } })

        // Kept after a restart; reset clears it
        onUi { a.dispose() }
        val b = app("rec")
        assertEquals(1, onUi { b.tallies.value.single().wins })
        onUi { b.resetRecord() }
        assertTrue(onUi { b.tallies.value.isEmpty() })
    }

    /** A game undone after it ended and finished again counts with its final result only. */
    @Test
    fun theFinalResultReplacesTheOneBeforeAnUndo() {
        val store = PropertiesStore(File(dir, "final.properties"))
        val r = Record(store)
        val easy = Record.aiKey(AiLevel.Easy)
        assertTrue(r.count("g1", easy, "Easy", Outcome.Loss))
        assertTrue(r.count("g1", easy, "Easy", Outcome.Win)) // undone and won
        assertEquals(Triple(1, 0, 0), r.tallies().single().let { Triple(it.wins, it.losses, it.draws) })
        assertTrue(r.count("g1", easy, "Easy", Outcome.Draw)) // undone again, drawn
        assertFalse(r.count("g1", easy, "Easy", Outcome.Draw))
        assertEquals(Triple(0, 0, 1), r.tallies().single().let { Triple(it.wins, it.losses, it.draws) })
        assertTrue(r.count("g2", easy, "Easy", Outcome.Win))
        assertEquals(Triple(1, 0, 1), Record(store).tallies().single().let { Triple(it.wins, it.losses, it.draws) })

        // Games counted by 0.4/0.5.0 (ids only) keep the result they had
        store.put(mapOf("record_counted" to "old1,old2"))
        assertFalse(r.count("old1", easy, "Easy", Outcome.Win))
    }

    @Test
    fun recordKeepsPlayersApartByInstallationId() {
        val r = Record(PropertiesStore(File(dir, "r.properties")))
        assertTrue(r.count("g1", Record.playerKey("id-a"), "Zenfone", Outcome.Win))
        assertTrue(r.count("g2", Record.playerKey("id-b"), "Zenfone", Outcome.Loss))
        assertTrue(r.count("g3", Record.playerKey("id-a"), "Zenfone (renamed)", Outcome.Draw))
        assertFalse(r.count("g3", Record.playerKey("id-a"), "Zenfone (renamed)", Outcome.Draw)) // the same result counts once
        assertTrue(r.count("g4", Record.aiKey(AiLevel.Easy), "Easy", Outcome.Loss))
        val t = r.sorted()
        assertEquals(listOf("ai:Easy", "player:id-a", "player:id-b"), t.map { it.key })
        assertEquals("Zenfone (renamed)", t[1].name)
        assertEquals(Triple(1, 0, 1), Triple(t[1].wins, t[1].losses, t[1].draws))
    }

    @Test
    fun networkMovesAreSentOnlyWhenConfirmed() {
        val (host, guest) = pair()
        place(host, PieceName.wG1)
        Thread.sleep(300)
        assertEquals(0, onUi { guest.ui.value.snapshot.currentTurn })
        onUi { host.takeBackMove() }
        place(host, PieceName.wS1)
        onUi { host.confirmMove() }
        waitUntil { guest.ui.value.snapshot.currentTurn == 1 }
        assertEquals(onUi { host.ui.value.snapshot.gameString }, onUi { guest.ui.value.snapshot.gameString })
    }

    @Test
    fun undoInANetworkGameNeedsTheOtherPlayersConsent() {
        val (host, guest) = pair()
        place(host, PieceName.wG1)
        onUi { host.confirmMove() }
        waitUntil { guest.ui.value.snapshot.currentTurn == 1 }
        assertTrue(onUi { host.ui.value.canUndo })
        assertFalse(onUi { guest.ui.value.canUndo }) // not the guest's move

        // Declined: the move stays
        onUi { host.undo() }
        waitUntil { guest.ui.value.undoRequest == 0 }
        assertTrue(onUi { host.ui.value.undoAsked })
        assertFalse(onUi { host.ui.value.canUndo }) // one request at a time
        onUi { guest.answerUndo(false) }
        waitUntil { !host.ui.value.undoAsked }
        assertEquals(1, onUi { host.ui.value.snapshot.currentTurn })

        // Allowed: taken back on both devices, and saved like that
        onUi { host.undo() }
        waitUntil { guest.ui.value.undoRequest == 0 }
        onUi { guest.answerUndo(true) }
        waitUntil { host.ui.value.snapshot.currentTurn == 0 && guest.ui.value.snapshot.currentTurn == 0 }
        assertTrue(onUi { host.ui.value.isLocalTurn })
        assertEquals(0, store("guest").list().single().turn)

        // The game goes on
        place(host, PieceName.wA1)
        onUi { host.confirmMove() }
        waitUntil { guest.ui.value.snapshot.currentTurn == 1 }
    }

    @Test
    fun chatTravelsAndIsSavedWithTheGame() {
        val (host, guest) = pair()
        onUi { host.sendChat("Good luck!\nHave fun") }
        waitUntil { guest.ui.value.chat.isNotEmpty() }
        val line = onUi { guest.ui.value.chat.single() }
        assertEquals("Good luck! Have fun", line.text)
        assertFalse(line.mine)
        assertEquals(1, onUi { guest.ui.value.unreadChat })
        onUi { guest.chatRead() }
        assertEquals(0, onUi { guest.ui.value.unreadChat })
        onUi { guest.sendChat("You too") }
        waitUntil { host.ui.value.chat.size == 2 }
        assertEquals(listOf(true, false), onUi { host.ui.value.chat.map { it.mine } })
        // Kept with the saved game on both devices
        assertEquals(listOf("Good luck! Have fun", "You too"), store("host").list().single().chat.map { it.text })
        assertEquals(listOf("Good luck! Have fun", "You too"), store("guest").list().single().chat.map { it.text })
    }

    @Test
    fun hintsInANetworkGameOnceBothPlayersAgree() {
        val (host, guest) = pair()
        assertFalse(onUi { host.ui.value.assistAllowed })
        onUi { host.setShowAdvantage(true) }
        onUi { host.hint() }
        Thread.sleep(2_500)
        assertNull(onUi { host.ui.value.hint })
        assertNull(onUi { host.ui.value.advantage })

        // Declined
        onUi { host.askAssist() }
        waitUntil { guest.ui.value.assistRequest }
        onUi { guest.answerAssist(false) }
        waitUntil { !host.ui.value.assistAsked }
        assertFalse(onUi { host.ui.value.assistAllowed })

        // Agreed: both devices allow hints and the advantage bar, and remember it
        onUi { guest.askAssist() }
        waitUntil { host.ui.value.assistRequest }
        onUi { host.answerAssist(true) }
        waitUntil { guest.ui.value.assist && host.ui.value.assist }
        assertTrue(store("host").list().single().assist)
        assertTrue(store("guest").list().single().assist)
        onUi { host.hint() }
        waitUntil(10_000) { host.ui.value.hint != null }
        waitUntil(10_000) { host.ui.value.advantage != null }
    }

    @Test
    fun advantageBarAgainstTheComputer() {
        val a = app("adv")
        onUi { a.loadGame(beforeTheWin(), GameMode.VsAi, humanColor = 0, level = AiLevel.Easy) }
        assertNull(onUi { a.ui.value.advantage }) // off unless chosen
        onUi { a.setShowAdvantage(true) }
        waitUntil(10_000) { a.ui.value.advantage != null }
        // White wins next move: the engine sees a forced win
        assertEquals(0, onUi { a.ui.value.advantage!!.forcedWinner })
        // The choice is remembered for the next games
        onUi { a.dispose() }
        val b = app("adv")
        onUi { b.startVsAi(Expansions(), 0, AiLevel.Easy) }
        assertTrue(onUi { b.ui.value.showAdvantage })
    }

    /** Master: the stronger search plays, can be told to move now, and is saved and resumed as Master. */
    @Test
    fun masterLevel() {
        val a = app("master")
        onUi { a.startVsAi(Expansions(), 1, AiLevel.Master) } // the computer is White and moves first
        waitUntil { a.ui.value.aiThinking }
        waitUntil { a.ui.value.aiDepth >= 1 }
        onUi { a.moveNow() }
        waitUntil(5_000) { a.ui.value.snapshot.currentTurn == 1 && !a.ui.value.aiThinking }
        val saved = store("master").list().single()
        assertEquals(AiLevel.Master, saved.aiLevel)
        // Hints come from the stronger search too
        onUi { a.hint() }
        waitUntil(10_000) { a.ui.value.hint != null }
        onUi { a.dispose() }
        val b = app("master")
        onUi { assertTrue(b.resume(saved.id)) }
        assertEquals(AiLevel.Master, onUi { b.ui.value.aiLevel })
    }

    @Test
    fun newMessagesOnTheWire() {
        val messages = listOf(
            Message.AskUndo(4), Message.AnswerUndo(4, true), Message.AnswerUndo(4, false),
            Message.AskAssist, Message.AnswerAssist(true), Message.AnswerAssist(false),
            Message.Assist(true), Message.Assist(false), Message.Chat("Nice move: wA1 -bQ"),
        )
        for (m in messages) assertEquals(m, Message.decode(m.encode()), m.encode())
        assertEquals("ASK UNDO 4", Message.AskUndo(4).encode())
        assertEquals("CHAT a b", Message.Chat("a\nb").encode())
        assertNull(Message.decode("CHAT    "))
        assertNull(Message.decode("ANSWER UNDO 4 MAYBE"))
        assertEquals(Message.MAX_CHAT_LENGTH, (Message.decode("CHAT " + "x".repeat(900)) as Message.Chat).text.length)
        assertNotNull(Message.decode("HELLO bughex 4 id name")) // a later version is still understood
    }
}
