// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.engine.ai

import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.MoveSet
import io.github.sergiodavies.bughex.engine.PlayerColor

/**
 * A stronger search than Mzinga's, with the same rules and the same trained evaluation
 * ([GameAI.calculateBoardScore]): only the search differs, so it is stronger by seeing further
 * in the same time, not by judging positions differently.
 *
 * What it adds to Mzinga's alpha-beta search (principal variation search with iterative
 * deepening, a transposition table and a quiescence search on moves next to the enemy queen):
 * - Move ordering at every node: the transposition table's move first, then moves next to the
 *   enemy queen, then the two "killer" moves that caused a cut-off at the same depth in a sibling
 *   position, then the rest by a history score (how often a piece going to a place caused a
 *   cut-off). Mzinga orders by the first two only, and caches each position's order from the
 *   first time it is seen, so later iterations don't bring the better move forward.
 * - Late move reductions: quiet moves late in the order are first searched less deep, and
 *   searched again at full depth only if they look better than the best so far.
 * - A transposition table in plain arrays, without locks (Mzinga's is a synchronised hash map).
 *
 * One thread. Not thread-safe: use one instance per search at a time.
 */
class StrongAI(config: GameAIConfig, transpositionTableSizeMB: Int = 32) {

    /** Called after each completed depth, like [GameAI.bestMoveFound]. */
    @Volatile
    var bestMoveFound: ((BestMoveFoundEventArgs) -> Unit)? = null

    /** Switches for measuring each technique (all on by default). */
    internal var useLmr = true
    internal var useKillers = true
    internal var useHistory = true

    /** Positions searched in the last [getBestMove] (for tests and tuning). */
    var nodes: Long = 0
        private set

    /** Mzinga's evaluation with its trained weights (and its score cache). */
    private val evaluator = GameAI(config)

    // Transposition table: one entry per slot, replaced by deeper or newer searches
    private val ttMask: Int
    private val ttKeys: LongArray
    private val ttValues: DoubleArray
    private val ttMoves: LongArray
    private val ttDepths: ByteArray
    private val ttTypes: ByteArray

    private val killers = LongArray(MAX_PLY * 2)

    /** Indexed by piece and destination (q, r), like a "from-to" history without the source. */
    private val history = IntArray(PIECES * 128 * 128)

    private var token = CancellationToken()

    // Legal moves by position: generating them is the most expensive step, and the same
    // positions come back in every iteration and in the quiescence search
    private val moveKeys = LongArray(MOVE_CACHE)
    private val moveSets = arrayOfNulls<MoveSet>(MOVE_CACHE)

    private fun validMoves(board: Board): MoveSet {
        val key = board.zobristKey
        val i = ((key xor (key ushr 31)).toInt()) and (MOVE_CACHE - 1)
        val cached = moveSets[i]
        if (cached != null && moveKeys[i] == key) return cached
        val moves = board.getValidMoves()
        moveKeys[i] = key
        moveSets[i] = moves
        return moves
    }

    init {
        val entries = (transpositionTableSizeMB.toLong() * 1024 * 1024 / ENTRY_BYTES).coerceAtLeast(1024)
        var size = 1
        while (size * 2L <= entries) size *= 2
        ttMask = size - 1
        ttKeys = LongArray(size)
        ttValues = DoubleArray(size)
        ttMoves = LongArray(size)
        ttDepths = ByteArray(size)
        ttTypes = ByteArray(size) // 0 = empty
    }

    fun getBestMove(board: Board, maxDepth: Int = Int.MAX_VALUE, token: CancellationToken = CancellationToken()): Move {
        if (board.gameIsOver) throw IllegalStateException("The game is over")
        this.token = token
        nodes = 0
        killers.fill(0L)
        for (i in history.indices) history[i] = history[i] shr 2 // older games count for less

        val rootMoves = board.getValidMoves().toList()
        if (rootMoves.size == 1) return rootMoves[0]

        val color = if (board.currentColor == PlayerColor.White) 1 else -1
        val scores = DoubleArray(rootMoves.size) { Double.NEGATIVE_INFINITY }
        var order = rootMoves.indices.sortedByDescending { if (board.isNoisyMove(rootMoves[it])) 1 else 0 }
        var best = rootMoves[order[0]]

        var depth = 1
        while (depth <= maxDepth && depth < MAX_PLY) {
            var alpha = Double.NEGATIVE_INFINITY
            val beta = Double.POSITIVE_INFINITY
            var iterationBest: Move? = null
            var iterationBestValue = Double.NEGATIVE_INFINITY
            var completed = 0
            var cancelled = false
            for ((n, i) in order.withIndex()) {
                val move = rootMoves[i]
                board.trustedPlay(move)
                var value: Double?
                if (n == 0 || alpha.isInfinite()) {
                    value = search(board, depth - 1, 1, -beta, -alpha, -color)?.unaryMinus()
                } else {
                    value = search(board, depth - 1, 1, -alpha - NULL_WINDOW, -alpha, -color)?.unaryMinus()
                    if (value != null && value > alpha) value = search(board, depth - 1, 1, -beta, -alpha, -color)?.unaryMinus()
                }
                board.tryUndoLastMove()
                if (value == null) {
                    cancelled = true
                    break
                }
                completed++
                scores[i] = value
                if (iterationBest == null || value > iterationBestValue) {
                    iterationBest = move
                    iterationBestValue = value
                }
                if (value > alpha) alpha = value
                if (value == Double.POSITIVE_INFINITY) break // a forced win: no need to look further
            }
            // A partial iteration is used only if it searched the previous best move first
            if (iterationBest != null && (!cancelled || completed > 0)) best = iterationBest
            if (cancelled) break

            storeTT(board.zobristKey, depth, iterationBestValue, EXACT, best)
            bestMoveFound?.invoke(
                BestMoveFoundEventArgs(best, depth, iterationBestValue, principalVariation(board, best, depth)),
            )
            if (iterationBestValue.isInfinite()) break // won or lost whatever happens
            // Next iteration: best first, then by this iteration's scores
            order = rootMoves.indices.sortedWith(compareByDescending<Int> { rootMoves[it] == best }.thenByDescending { scores[it] })
            if (token.isCancellationRequested) break
            depth++
        }
        return best
    }

    /** Negamax principal variation search; null if cancelled. [color] is 1 for White to move. */
    private fun search(board: Board, depthIn: Int, ply: Int, alphaIn: Double, betaIn: Double, color: Int): Double? {
        if (token.isCancellationRequested) return null
        nodes++
        if (board.gameIsOver) return color * evaluator.calculateBoardScore(board)
        if (depthIn <= 0) return quiescence(board, QUIESCENCE_DEPTH, alphaIn, betaIn, color)

        var alpha = alphaIn
        var beta = betaIn
        val depth = depthIn
        val key = board.zobristKey
        val slot = slot(key)
        var ttMove = 0L
        if (ttTypes[slot] != EMPTY && ttKeys[slot] == key) {
            ttMove = ttMoves[slot]
            if (ttDepths[slot] >= depth) {
                val v = ttValues[slot]
                when (ttTypes[slot]) {
                    EXACT -> return v
                    LOWER -> alpha = maxOf(alpha, v)
                    UPPER -> beta = minOf(beta, v)
                }
                if (alpha >= beta) return v
            }
        }
        val alphaOriginal = alpha

        val moves = validMoves(board)
        val count = moves.count
        val packed = LongArray(count)
        val keys = IntArray(count)
        val noisy = BooleanArray(count)
        val k1 = killers[ply * 2]
        val k2 = killers[ply * 2 + 1]
        for (i in 0 until count) {
            val m = moves[i]
            packed[i] = m.packed
            noisy[i] = board.isNoisyMove(m)
            keys[i] = when {
                m.packed == ttMove -> Int.MAX_VALUE
                noisy[i] -> Int.MAX_VALUE - 1
                useKillers && m.packed == k1 -> Int.MAX_VALUE - 2
                useKillers && m.packed == k2 -> Int.MAX_VALUE - 3
                useHistory -> history[historyIndex(m)]
                else -> 0
            }
        }

        var bestValue = Double.NEGATIVE_INFINITY
        var bestMove = 0L
        for (n in 0 until count) {
            // Selection sort, one move at a time: a cut-off usually comes early
            var pick = n
            for (j in n + 1 until count) if (keys[j] > keys[pick]) pick = j
            if (pick != n) {
                packed[n] = packed[pick].also { packed[pick] = packed[n] }
                keys[n] = keys[pick].also { keys[pick] = keys[n] }
                noisy[n] = noisy[pick].also { noisy[pick] = noisy[n] }
            }
            val move = Move(packed[n])
            val quiet = !noisy[n] && keys[n] < Int.MAX_VALUE - 3

            board.trustedPlay(move)
            var value: Double?
            if (n == 0 || alpha.isInfinite()) {
                value = search(board, depth - 1, ply + 1, -beta, -alpha, -color)?.unaryMinus()
            } else {
                // Late, quiet moves are searched less deep first
                val reduction = if (useLmr && quiet && depth >= 3 && n >= LMR_FROM) (if (n >= 12 && depth >= 5) 2 else 1) else 0
                value = search(board, depth - 1 - reduction, ply + 1, -alpha - NULL_WINDOW, -alpha, -color)?.unaryMinus()
                if (value != null && value > alpha && reduction > 0) {
                    value = search(board, depth - 1, ply + 1, -alpha - NULL_WINDOW, -alpha, -color)?.unaryMinus()
                }
                if (value != null && value > alpha && value < beta) {
                    value = search(board, depth - 1, ply + 1, -beta, -alpha, -color)?.unaryMinus()
                }
            }
            board.tryUndoLastMove()
            if (value == null) return null

            if (value > bestValue) {
                bestValue = value
                bestMove = move.packed
            }
            if (value > alpha) alpha = value
            if (alpha >= beta) {
                if (quiet) {
                    if (k1 != move.packed) {
                        killers[ply * 2 + 1] = k1
                        killers[ply * 2] = move.packed
                    }
                    val h = historyIndex(move)
                    history[h] = (history[h] + depth * depth).coerceAtMost(HISTORY_MAX)
                }
                break
            }
        }

        val type = when {
            bestValue <= alphaOriginal -> UPPER
            bestValue >= beta -> LOWER
            else -> EXACT
        }
        storeTT(key, depth, bestValue, type, Move(bestMove))
        return bestValue
    }

    private fun quiescence(board: Board, depth: Int, alphaIn: Double, beta: Double, color: Int): Double? {
        nodes++
        var best = color * evaluator.calculateBoardScore(board)
        var alpha = maxOf(alphaIn, best)
        if (alpha >= beta || depth == 0 || board.gameIsOver) return best
        val moves: MoveSet = validMoves(board)
        for (i in 0 until moves.count) {
            if (token.isCancellationRequested) return null
            val move = moves[i]
            if (!board.isNoisyMove(move)) continue
            board.trustedPlay(move)
            val value = quiescence(board, depth - 1, -beta, -alpha, -color)?.unaryMinus()
            board.tryUndoLastMove()
            if (value == null) return null
            if (value > best) best = value
            if (best > alpha) alpha = best
            if (alpha >= beta) break
        }
        return best
    }

    private fun slot(key: Long): Int = ((key xor (key ushr 29)).toInt()) and ttMask

    private fun storeTT(key: Long, depth: Int, value: Double, type: Byte, move: Move) {
        val s = slot(key)
        // Keep a deeper result for the same position; otherwise the newest wins
        if (ttTypes[s] != EMPTY && ttKeys[s] == key && ttDepths[s] > depth) return
        ttKeys[s] = key
        ttValues[s] = value
        ttMoves[s] = move.packed
        ttDepths[s] = depth.coerceAtMost(127).toByte()
        ttTypes[s] = type
    }

    /** The expected line of play, from the transposition table. */
    private fun principalVariation(board: Board, first: Move, maxLength: Int): List<Move> {
        val line = ArrayList<Move>()
        var move = first
        while (line.size < maxLength && !board.gameIsOver && board.getValidMoves().contains(move)) {
            line.add(move)
            board.trustedPlay(move)
            val s = slot(board.zobristKey)
            if (ttTypes[s] == EMPTY || ttKeys[s] != board.zobristKey || ttMoves[s] == 0L) break
            move = Move(ttMoves[s])
        }
        repeat(line.size) { board.tryUndoLastMove() }
        return line
    }

    private fun historyIndex(m: Move): Int {
        val d = m.destination
        return (m.pieceName.coerceIn(0, PIECES - 1) * 128 + (d.q + 64)) * 128 + (d.r + 64)
    }

    companion object {
        private const val MAX_PLY = 128
        private const val MOVE_CACHE = 1 shl 16
        private const val PIECES = 32
        private const val QUIESCENCE_DEPTH = 6 // as Mzinga
        private const val LMR_FROM = 3
        private const val HISTORY_MAX = 1 shl 28
        private const val NULL_WINDOW = 1.0 // scores are in the hundreds of thousands
        private const val ENTRY_BYTES = 8 + 8 + 8 + 1 + 1

        private const val EMPTY: Byte = 0
        private const val EXACT: Byte = 1
        private const val LOWER: Byte = 2
        private const val UPPER: Byte = 3
    }
}
