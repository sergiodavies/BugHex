// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.engine

import io.github.sergiodavies.bughex.engine.ai.CancellationToken
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrongAITest {
    private val cfg = EngineConfig.loadDefault()

    /** A game White wins with its last move, "wA2 -bB2" (from the engine against random moves). */
    private val won =
        "Base;WhiteWins;Black[8];wS1;bA1 wS1\\;wA1 wS1/;bB1 bA1-;wS2 -wS1;bQ bB1\\;wQ -wS2;bG1 bQ\\;wA2 wA1-;bA2 /bQ;wA2 /bA2;bG2 bG1/;wA1 bA1\\;bB2 bG2/;wA2 -bB2"

    @Test
    fun findsTheWinningMove() {
        val board = Board.parseGameString(won).also { it.tryUndoLastMove() }
        val expected = board.tryParseMove("wA2 -bB2")!!.first
        val ai = cfg.getStrongAI(GameType.Base)
        var lastScore = 0.0
        ai.bestMoveFound = { lastScore = it.score }
        assertEquals(expected, ai.getBestMove(board.clone(), Int.MAX_VALUE, CancellationToken(5_000)))
        assertEquals(Double.POSITIVE_INFINITY, lastScore) // and knows it wins
    }

    @Test
    fun avoidsLosingAtOnce() {
        // Black to move two moves earlier: whatever Black does that allows wA2 -bB2 loses at once,
        // so the move chosen must not let White win next move
        val board = Board.parseGameString(won).also { it.tryUndoLastMove(); it.tryUndoLastMove() }
        fun letsWhiteWin(b: Board): Boolean = b.getValidMoves().any { m ->
            b.trustedPlay(m)
            val w = b.boardState == BoardState.WhiteWins
            b.tryUndoLastMove()
            w
        }
        // Only meaningful if Black has a move that doesn't lose at once
        val safe = board.getValidMoves().filter { m -> board.trustedPlay(m); val ok = !letsWhiteWin(board); board.tryUndoLastMove(); ok }
        assertTrue(safe.isNotEmpty(), "test position: Black has no safe move")
        val ai = cfg.getStrongAI(GameType.Base)
        val move = ai.getBestMove(board.clone(), Int.MAX_VALUE, CancellationToken(3_000))
        assertTrue(move in safe, "Black's $move lets White win next move")
    }

    @Test
    fun playsLegalMovesThroughAGameAndStopsOnTime() {
        val board = Board(GameType.BaseMLP)
        val ai = cfg.getStrongAI(GameType.BaseMLP)
        while (board.gameInProgress && board.currentTurn < 24) {
            val started = System.currentTimeMillis()
            val move = ai.getBestMove(board.clone(), Int.MAX_VALUE, CancellationToken(150))
            assertTrue(System.currentTimeMillis() - started < 1_500, "took too long")
            assertTrue(board.getValidMoves().contains(move), "illegal move $move")
            board.play(move, board.getMoveString(move))
        }
    }

    @Test
    fun fixedDepthIsRepeatable() {
        val board = Board(GameType.Base)
        repeat(6) { val m = board.getValidMoves().toList().first(); board.play(m, board.getMoveString(m)) }
        val a = cfg.getStrongAI(GameType.Base).getBestMove(board.clone(), 3, CancellationToken(0))
        val b = cfg.getStrongAI(GameType.Base).getBestMove(board.clone(), 3, CancellationToken(0))
        assertEquals(a, b)
    }
}
