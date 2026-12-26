// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.BoardState
import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.GameType
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.engine.PlayerColor

enum class GameMode { VsAi, PassAndPlay, Network }

/**
 * AI strength. The AI is searched either to a fixed depth (in plies) or for a fixed time;
 * time-limited levels go as deep as the device manages, so they get stronger on faster devices.
 * [strong] levels use BugHex's own search ([io.github.sergiodavies.bughex.engine.ai.StrongAI]),
 * the others Mzinga's; both judge positions with Mzinga's trained weights.
 */
enum class AiLevel(val label: String, val depth: Int, val timeMillis: Long, val strong: Boolean = false) {
    Easy("Easy", 1, 0),
    Medium("Medium", 2, 0),
    Hard("Hard", Int.MAX_VALUE, 2_000),
    Expert("Expert", Int.MAX_VALUE, 8_000),
    /** BugHex's stronger search, for about 8 seconds a move like Expert. */
    Master("Master", Int.MAX_VALUE, 8_000, strong = true),
    /** The stronger search, for as many seconds as the player chooses (see [thinkMillis]). */
    Extreme("Extreme", Int.MAX_VALUE, 0, strong = true),
    ;

    /** How long the computer thinks: [seconds] is the player's choice, used only by [Extreme]. */
    fun thinkMillis(seconds: Int): Long = if (this == Extreme) seconds.coerceIn(MIN_SECONDS, MAX_SECONDS) * 1_000L else timeMillis

    /** True if the search is stopped by time, so the computer can be told to move now. */
    val isTimed: Boolean get() = this == Extreme || timeMillis > 0

    companion object {
        const val MIN_SECONDS = 1
        const val MAX_SECONDS = 3_600
        const val DEFAULT_SECONDS = 30
    }
}

data class Expansions(val mosquito: Boolean = true, val ladybug: Boolean = true, val pillbug: Boolean = true) {
    val gameType: GameType get() = Enums.gameTypeOf(mosquito, ladybug, pillbug)

    companion object {
        fun of(gameType: GameType) = Expansions(
            mosquito = Enums.bugTypeIsEnabledForGameType(BugType.Mosquito, gameType),
            ladybug = Enums.bugTypeIsEnabledForGameType(BugType.Ladybug, gameType),
            pillbug = Enums.bugTypeIsEnabledForGameType(BugType.Pillbug, gameType),
        )
    }
}

/** Pieces stacked on one hex, bottom first. */
class PlacedStack(val q: Int, val r: Int, val pieces: IntArray) {
    val top: Int get() = pieces[pieces.size - 1]
}

/** Immutable picture of a board, safe to hand to Compose. */
class BoardSnapshot(
    val gameType: GameType,
    val stacks: List<PlacedStack>,
    /** Pieces still in hand per color (PlayerColor index), in piece order. */
    val hands: Array<List<Int>>,
    val currentColor: Int,
    val currentTurn: Int,
    val boardState: BoardState,
    val validMoves: List<Move>,
    val lastMove: Move?,
    val gameString: String,
    /** Position (q, r) of each piece in play, indexed by piece name; null if in hand. */
    private val piecePositions: Array<IntArray?>,
) {
    val gameOver: Boolean get() = boardState.gameIsOver

    fun positionOf(pieceName: Int): IntArray? = piecePositions[pieceName]

    val canOnlyPass: Boolean get() = validMoves.size == 1 && validMoves[0] == Move.PassMove

    companion object {
        fun of(board: Board): BoardSnapshot {
            val positions = arrayOfNulls<IntArray>(PieceName.NumPieceNames)
            val seen = HashSet<Long>()
            val stacks = ArrayList<PlacedStack>()
            val hands = arrayOf(ArrayList<Int>(), ArrayList<Int>())
            for (pn in 0 until PieceName.NumPieceNames) {
                if (!Enums.pieceNameIsEnabledForGameType(pn, board.gameType)) continue
                if (board.pieceInPlay(pn)) {
                    val p = board.getPosition(pn)
                    positions[pn] = intArrayOf(p.q, p.r)
                    val key = (p.q.toLong() shl 32) xor (p.r.toLong() and 0xFFFFFFFFL)
                    if (seen.add(key)) stacks.add(PlacedStack(p.q, p.r, board.getStackAt(p.q, p.r)))
                } else {
                    hands[Enums.getColor(pn)].add(pn)
                }
            }
            val moves = if (board.gameInProgress) board.getValidMoves().toList() else emptyList()
            return BoardSnapshot(
                gameType = board.gameType,
                stacks = stacks,
                hands = arrayOf(hands[0], hands[1]),
                currentColor = board.currentColor,
                currentTurn = board.currentTurn,
                boardState = board.boardState,
                validMoves = moves,
                lastMove = board.boardHistory.lastMove,
                gameString = board.getGameString(),
                piecePositions = positions,
            )
        }
    }
}

fun colorName(color: Int) = if (color == PlayerColor.White) "White" else "Black"

fun bugName(bugType: Int) = when (bugType) {
    BugType.QueenBee -> "Queen Bee"
    BugType.Spider -> "Spider"
    BugType.Beetle -> "Beetle"
    BugType.Grasshopper -> "Grasshopper"
    BugType.SoldierAnt -> "Soldier Ant"
    BugType.Mosquito -> "Mosquito"
    BugType.Ladybug -> "Ladybug"
    BugType.Pillbug -> "Pillbug"
    else -> "?"
}
