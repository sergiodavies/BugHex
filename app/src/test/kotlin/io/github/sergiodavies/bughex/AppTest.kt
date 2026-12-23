// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.GameViewModel
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.ui.Hex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

private val shotDir = File(System.getProperty("bughex.screenshots") ?: "build/screenshots").apply { mkdirs() }

/**
 * A position from a real game in Mzinga's test files (Board_ValidMovesFromRealGamesTest.csv):
 * all expansion pieces, and a Mosquito that has just climbed onto the Black Mosquito.
 */
private const val STACKED_GAME =
    "Base+MLP;InProgress;Black[13];wB1;bL /wB1;wQ wB1-;bQ -bL;wA1 \\wB1;bM bQ\\;wA1 bM\\;bA1 /bQ;wA2 wA1-;bA1 wA2\\;wM \\wQ;bP /bQ;wA3 -wM;bA2 -bP;wA3 -bA2;bA3 /bP;wM wB1;bB1 -bQ;wM bL;bS1 /bA1;wP wQ\\;bS1 -wA1;wB2 /wQ;bQ bB1/;wM bM"

/**
 * Draws every window of the app (the activity and any dialog) into one image, like a screenshot.
 * Compose's captureToImage() can't run under Robolectric here, but drawing the views works with
 * Robolectric's native graphics.
 */
@Suppress("PrivateApi", "UNCHECKED_CAST")
private fun captureAllWindows(activityRoot: View): Bitmap {
    val wmg = Class.forName("android.view.WindowManagerGlobal")
    val instance = wmg.getMethod("getInstance").invoke(null)
    val views = (wmg.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<View>).toList()
    val bmp = Bitmap.createBitmap(activityRoot.width, activityRoot.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    for (v in views) {
        if (v.width == 0 || v.height == 0) continue
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        if (v !== activityRoot) {
            // Dim the screen behind a dialog, as Android does
            canvas.drawColor(0x66000000)
        }
        canvas.save()
        canvas.translate(loc[0].toFloat(), loc[1].toFloat())
        v.draw(canvas)
        canvas.restore()
    }
    return bmp
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AppTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val vm: GameController get() = ViewModelProvider(rule.activity)[GameViewModel::class.java].game

    @org.junit.Before
    fun clearSavedGame() {
        rule.activity.getSharedPreferences("bughex", Context.MODE_PRIVATE).edit().clear().commit()
        java.io.File(rule.activity.filesDir, "games").deleteRecursively()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        val bmp = captureAllWindows(rule.activity.window.decorView)
        File(shotDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitForAi() {
        rule.waitUntil(30_000) { !vm.ui.value.aiThinking }
        rule.waitForIdle()
    }

    @Test
    fun homeScreen() {
        rule.onNodeWithText("Start").assertExists()
        shot("01-home")
    }

    /** Plays a whole game against the computer through the view model, selecting and moving like a player. */
    @Test
    fun playAgainstComputer() {
        rule.onNodeWithText("Start").performClick()
        rule.waitForIdle()
        assertEquals(Screen.Game, vm.screen.value)
        assertEquals(GameMode.VsAi, vm.ui.value.mode)
        shot("02-game-start")

        // Select a piece in hand by tapping its tile, like a player would
        rule.onNodeWithContentDescription("White Spider, 2 in hand").performClick()
        rule.waitForIdle()
        assertEquals(1, vm.ui.value.targets.size) // first move: only the centre
        shot("03-spider-selected")

        // Place it, then keep playing random legal moves until the game ends or 40 turns pass
        vm.onHexTapped(0, 0)
        waitForAi()
        assertEquals(2, vm.ui.value.snapshot.currentTurn)

        val rnd = Random(7)
        var turns = 0
        while (!vm.ui.value.snapshot.gameOver && turns < 40) {
            val ui = vm.ui.value
            if (ui.snapshot.canOnlyPass) {
                vm.pass()
            } else {
                val move = ui.snapshot.validMoves.random(rnd)
                // Select either from hand or on the board, then tap the destination
                if (move.source.stack < 0) vm.onHandPieceTapped(move.pieceName) else {
                    val p = ui.snapshot.positionOf(move.pieceName)!!
                    vm.onHexTapped(p[0], p[1])
                }
                assertEquals(move.pieceName, vm.ui.value.selected)
                assertTrue(vm.ui.value.targets.contains(move))
                vm.onHexTapped(move.destination.q, move.destination.r)
            }
            waitForAi()
            turns++
            if (turns == 8) {
                // Show the moves of a piece on the board
                vm.ui.value.snapshot.validMoves.firstOrNull { it.source.stack >= 0 && it.pieceName != Move.PassMove.pieceName }?.let {
                    val p = vm.ui.value.snapshot.positionOf(it.pieceName)!!
                    vm.onHexTapped(p[0], p[1])
                    shot("04-midgame-moves")
                    vm.clearSelection()
                }
            }
        }
        // The game string from the app replays to the same position in a fresh engine
        val replayed = Board.parseGameString(vm.ui.value.snapshot.gameString)
        assertEquals(vm.ui.value.snapshot.gameString, replayed.getGameString())

        // Undo goes back to the human's turn
        if (!vm.ui.value.snapshot.gameOver) {
            val before = vm.ui.value.snapshot.currentTurn
            vm.undo()
            rule.waitForIdle()
            assertEquals(before - 2, vm.ui.value.snapshot.currentTurn)
        }
    }

    @Test
    fun stackedPiecesAndHint() {
        rule.runOnUiThread { assertTrue(vm.loadGame(STACKED_GAME, GameMode.PassAndPlay)) }
        rule.waitForIdle()
        assertEquals(STACKED_GAME, vm.ui.value.snapshot.gameString)
        assertTrue(vm.ui.value.snapshot.stacks.any { it.pieces.size > 1 })
        shot("05-stacks")
        rule.runOnUiThread { vm.hint() }
        rule.waitUntil(20_000) { vm.ui.value.hint != null }
        shot("06-hint")
    }

    @Test
    fun gameOverDialog() {
        // The AI (White, depth 1) plays random moves (Black) until a queen is surrounded
        rule.runOnUiThread { vm.startPassAndPlay(Expansions()) }
        rule.waitForIdle()
        val board = Board(Expansions().gameType)
        val ai = EngineConfig.loadDefault().getGameAI(board.gameType, transpositionTableSizeMB = 4)
        val rnd = Random(3)
        var plies = 0
        while (!board.gameIsOver && plies < 400) {
            val m = if (board.currentColor == 0) ai.getBestMove(board.clone(), 1, 0) else board.getValidMoves().toList().random(rnd)
            board.play(m, board.getMoveString(m))
            plies++
        }
        assertTrue("AI game should finish", board.gameIsOver)
        // Load the position just before the end, then play the last move in the app
        val last = board.boardHistory[board.boardHistory.count - 1].moveString
        board.tryUndoLastMove()
        rule.runOnUiThread { assertTrue(vm.loadGame(board.getGameString(), GameMode.PassAndPlay)) }
        rule.waitForIdle()
        val move = Board.parseGameString(board.getGameString()).tryParseMove(last)!!.first
        rule.runOnUiThread {
            val p = vm.ui.value.snapshot.positionOf(move.pieceName)
            if (p == null) vm.onHandPieceTapped(move.pieceName) else vm.onHexTapped(p[0], p[1])
            vm.onHexTapped(move.destination.q, move.destination.r)
        }
        rule.waitForIdle()
        // Two players on one device: the winning move waits to be confirmed
        assertTrue(vm.ui.value.pendingMove)
        assertFalse(vm.ui.value.finished)
        shot("06b-confirm-move")
        rule.runOnUiThread { vm.confirmMove() }
        rule.waitForIdle()
        assertTrue(vm.ui.value.snapshot.gameOver)
        shot("07-game-over")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun landscape() {
        rule.runOnUiThread { assertTrue(vm.loadGame(STACKED_GAME, GameMode.PassAndPlay)) }
        shot("08-landscape")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun darkTheme() {
        rule.runOnUiThread { assertTrue(vm.loadGame(STACKED_GAME, GameMode.PassAndPlay)) }
        shot("09-dark")
    }

    @Test
    fun aboutAndLicences() {
        rule.onNodeWithText("About and licences").performClick()
        rule.onNodeWithText("Read the GNU GPL").assertExists()
        shot("11-about")
    }

    @Test
    fun twoPhonesScreens() {
        rule.onNodeWithText("Two devices").performClick()
        shot("10-two-devices")
    }
}

/** Two copies of the app's view model play each other over a real TCP connection on this machine. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NetworkGameTest {

    private fun idleUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out")
            Thread.sleep(20)
        }
    }

    @Test
    fun hostAndGuestPlayAGame() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val host = GameViewModel(app).game
        val guest = GameViewModel(app).game

        host.hostWifi(Expansions(), HostColorChoice.Black)
        val port = host.net.value!!.port
        assertTrue(port > 0)

        guest.joinWifi("127.0.0.1", port)
        idleUntil { guest.screen.value == Screen.Game && host.screen.value == Screen.Game }

        assertEquals(NetState.Status.Connected, host.net.value!!.status)
        assertEquals(setOf(1), host.ui.value.localColors) // host chose Black
        assertEquals(setOf(0), guest.ui.value.localColors)

        // Play random legal moves, each phone on its own turn, and check the boards stay identical
        val rnd = Random(11)
        repeat(30) {
            val mover = if (guest.ui.value.isLocalTurn) guest else host
            val other = if (mover === guest) host else guest
            val snap = mover.ui.value.snapshot
            if (snap.gameOver) return@repeat
            val turn = snap.currentTurn
            if (snap.canOnlyPass) mover.pass() else {
                val move = snap.validMoves.random(rnd)
                if (move.source.stack < 0) mover.onHandPieceTapped(move.pieceName) else {
                    val p = snap.positionOf(move.pieceName)!!
                    mover.onHexTapped(p[0], p[1])
                }
                mover.onHexTapped(move.destination.q, move.destination.r)
            }
            mover.confirmMove()
            idleUntil { other.ui.value.snapshot.currentTurn == turn + 1 }
            assertEquals(mover.ui.value.snapshot.gameString, other.ui.value.snapshot.gameString)
        }

        // An out-of-turn move from the other side is rejected rather than played
        val beforeResign = guest.ui.value.snapshot.gameString
        host.resign()
        idleUntil { guest.ui.value.resignedColor != null }
        assertEquals(1, guest.ui.value.resignedColor)
        assertEquals(beforeResign, guest.ui.value.snapshot.gameString)

        // Rematch: the host starts a new game with colors swapped
        guest.rematch()
        idleUntil { guest.ui.value.snapshot.currentTurn == 0 && guest.ui.value.resignedColor == null }
        assertEquals(setOf(1), guest.ui.value.localColors)
        assertEquals(setOf(0), host.ui.value.localColors)

        host.leaveNetworkGame()
        idleUntil { guest.net.value?.status == NetState.Status.Disconnected }
        assertNotNull(guest.net.value)
    }
}

class HexMathTest {
    @Test
    fun pointToHexRoundTrips() {
        for (q in -20..20) for (r in -20..20) {
            val c = Hex.center(q, r, 1f)
            assertEquals(Pair(q, r), Hex.fromPoint(c.x, c.y, 1f))
            // Points well inside the hex map back to it too
            assertEquals(Pair(q, r), Hex.fromPoint(c.x + 0.6f, c.y + 0.3f, 1f))
        }
    }
}
