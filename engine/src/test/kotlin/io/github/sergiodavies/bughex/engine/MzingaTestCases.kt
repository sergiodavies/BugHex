// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later
// Ports of Mzinga's Board and GameAI unit tests, run against Mzinga's own test-case files
// (copied unchanged into src/test/resources).

package io.github.sergiodavies.bughex.engine

import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Reads Mzinga's test-case files: one tab-separated case per line, '#' comments. */
internal fun loadTestCases(fileName: String): List<Pair<Int, List<String>>> {
    val stream = MzingaTestCases::class.java.getResourceAsStream("/$fileName") ?: error("Missing test resource $fileName")
    return stream.bufferedReader(Charsets.UTF_8).readLines().mapIndexedNotNull { i, raw ->
        val line = raw.trim().removePrefix("\uFEFF").trim()
        if (line.isEmpty() || line.startsWith("#")) null else Pair(i + 1, line.split('\t'))
    }
}

class MzingaTestCases {

    private fun perftTests(gameType: String, maxDepth: Int): List<DynamicTest> =
        loadTestCases("Board_${gameType}_PerftTest.csv")
            .filter { it.second[1].toInt() <= maxDepth }
            .map { (line, vals) ->
                DynamicTest.dynamicTest("$gameType perft(${vals[1]}) line $line") {
                    val board = Board.parseGameString(vals[0])
                    assertEquals(vals[2].toLong(), board.calculatePerft(vals[1].toInt()))
                }
            }

    private val gameTypes = listOf("Base", "BaseM", "BaseL", "BaseP", "BaseML", "BaseMP", "BaseLP", "BaseMLP")

    /** Perft up to depth 5 for all game types (depth 6 is in perftDepth6, tagged slow). */
    @TestFactory
    fun perft(): List<DynamicTest> = gameTypes.flatMap { perftTests(it, 5) }

    /** Mzinga runs these to depth 6 (BoardPerftTestCase.MaxDepth); several minutes on a slow machine. */
    @Tag("slow")
    @TestFactory
    fun perftDepth6(): List<DynamicTest> = gameTypes.flatMap { gt ->
        loadTestCases("Board_${gt}_PerftTest.csv").filter { it.second[1].toInt() == 6 }.map { (line, vals) ->
            DynamicTest.dynamicTest("$gt perft(6) line $line") {
                assertEquals(vals[2].toLong(), Board.parseGameString(vals[0]).calculatePerft(6))
            }
        }
    }

    /** Port of BoardValidMoveTestCase: every listed move must be playable. */
    @TestFactory
    fun validMoves(): List<DynamicTest> = listOf(
        "Board_ValidMovesForQueenBeeTest.csv",
        "Board_ValidMovesForSpiderTest.csv",
        "Board_ValidMovesForBeetleTest.csv",
        "Board_ValidMovesForGrasshopperTest.csv",
        "Board_ValidMovesForSoldierAntTest.csv",
        "Board_ValidMovesForMosquitoTest.csv",
        "Board_ValidMovesForLadybugTest.csv",
        "Board_ValidMovesForPillbugTest.csv",
        "Board_ValidMovesFromRealGamesTest.csv",
    ).flatMap { file ->
        loadTestCases(file).map { (line, vals) ->
            DynamicTest.dynamicTest("$file line $line") {
                val board = Board.parseGameString(vals[0])
                for (moveString in vals[1].split(';').filter { it.isNotEmpty() }) {
                    val parsed = assertNotNull(board.tryParseMove(moveString), "Could not parse $moveString")
                    board.play(parsed.first)
                    board.tryUndoLastMove()
                }
            }
        }
    }

    /** Port of BoardInvalidMoveTestCase: each move must be rejected with InvalidMoveException. */
    @TestFactory
    fun invalidMovesByRule(): List<DynamicTest> =
        loadTestCases("Board_InvalidMovesByRuleTest.csv").map { (line, vals) ->
            DynamicTest.dynamicTest("line $line: ${vals[1]}") {
                val board = Board.parseGameString(vals[0])
                val parsed = assertNotNull(board.tryParseMove(vals[1]))
                val ex = assertFailsWith<InvalidMoveException> { board.play(parsed.first) }
                assertEquals(parsed.first, ex.move)
            }
        }

    /** Port of GameAI_BlockWinningMoveIsBestMoveTest and GameAI_CanSolveOneBestMoveToForceWinPuzzleTest. */
    @TestFactory
    fun aiBestMoves(): List<DynamicTest> {
        val config = EngineConfig.loadDefault()
        return listOf("GameAI_BlockWinningMoveIsBestMoveTest.csv", "PuzzleCandidate_IsOneBestMoveToForceWinPuzzleTest.csv").flatMap { file ->
            listOf(0, 6).flatMap { qsmd ->
                loadTestCases(file).map { (line, vals) ->
                    DynamicTest.dynamicTest("$file line $line, quiescence depth $qsmd") {
                        val board = assertNotNull(Board.tryParseGameString(vals[0], false))
                        val maxDepth = vals[1].toInt()
                        val expected = assertNotNull(board.tryParseMove(vals[2])).first
                        val ai = config.getGameAI(board.gameType, quiescentSearchMaxDepth = qsmd)
                        val actual = ai.getBestMove(board, maxDepth, 0)
                        assertEquals(expected, actual, "Expected: ${board.getMoveString(expected)}, Actual: ${board.getMoveString(actual)}.")
                    }
                }
            }
        }
    }

    /** Port of Board_NewGameGetBoardMetricsTest. */
    @Test
    fun newGameBoardMetrics() {
        val board = Board()
        val bm = board.getBoardMetrics()
        assertEquals(BoardState.NotStarted, bm.boardState)
        assertEquals(22, bm.piecesInHand)
        assertEquals(0, bm.piecesInPlay)
        for (pn in PieceName.wQ until PieceName.NumPieceNames) {
            val enabled = Enums.pieceNameIsEnabledForGameType(pn, board.gameType)
            val inOrder = board.placingPieceInOrder(pn)
            val isQueen = Enums.getBugType(pn) == BugType.QueenBee
            val quiet = if (isQueen || !enabled || !inOrder) 0 else if (Enums.getColor(pn) == PlayerColor.White) 1 else 6
            val pinned = if (enabled && quiet == 0) 1 else 0
            val m = bm[pn]
            assertEquals(0, m.inPlay)
            assertEquals(pinned, m.isPinned, "isPinned ${PieceName.toString(pn)}")
            assertEquals(0, m.isCovered)
            assertEquals(0, m.noisyMoveCount)
            assertEquals(quiet, m.quietMoveCount, "quiet ${PieceName.toString(pn)}")
            assertEquals(0, m.friendlyNeighborCount)
            assertEquals(0, m.enemyNeighborCount)
        }
    }

    @Test
    fun gameStringRoundTrip() {
        for ((_, vals) in loadTestCases("Board_ValidMovesFromRealGamesTest.csv")) {
            val board = Board.parseGameString(vals[0])
            assertEquals(vals[0], board.getGameString())
            assertTrue(board.clone().zobristKey == board.zobristKey)
        }
    }
}
