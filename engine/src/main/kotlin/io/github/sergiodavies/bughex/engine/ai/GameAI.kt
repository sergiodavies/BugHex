// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT
//
// Faithful port of Mzinga.Core.AI.GameAI: iterative deepening principal variation search with a
// transposition table, quiescence search on "noisy" moves (moves next to the enemy queen) and
// optional Lazy SMP helper threads. C# async/await is replaced by plain blocking calls with a
// cancellation token, which does not change the search.
//
// Not ported: TreeStrap (used only by Mzinga's trainer to tune the weights).

package io.github.sergiodavies.bughex.engine.ai

import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.BoardMetrics
import io.github.sergiodavies.bughex.engine.BoardState
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.MoveSet
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.engine.PlayerColor

/** Replacement for .NET's CancellationToken; may also carry a deadline (CancelAfter). */
class CancellationToken(timeLimitMillis: Long = 0) {
    @Volatile
    private var cancelled = false
    private val deadline: Long = if (timeLimitMillis > 0) System.nanoTime() + timeLimitMillis * 1_000_000 else 0L

    fun cancel() {
        cancelled = true
    }

    val isCancellationRequested: Boolean
        get() = cancelled || (deadline != 0L && System.nanoTime() - deadline >= 0)
}

class EvaluatedMove(val move: Move, val scoreAfterMove: Double = UnevaluatedMoveScore, val depth: Int = 0) {

    /** Port of CompareTo: higher scores sort first. */
    fun compareTo(other: EvaluatedMove): Int = DotNetCompat.compareDouble(other.scoreAfterMove, scoreAfterMove)

    override fun equals(other: Any?): Boolean =
        other is EvaluatedMove && depth == other.depth && scoreAfterMove == other.scoreAfterMove && move == other.move

    override fun hashCode(): Int = move.hashCode() * 31 + depth

    override fun toString(): String = "$move;$depth;$scoreAfterMove"

    companion object {
        const val UnevaluatedMoveScore = -Double.MAX_VALUE // C# double.MinValue
    }
}

internal enum class OrderType { Default, Skip, SkipOffset }

/** Port of ListExtensions.GetEnumerableByOrderType. */
internal inline fun <T> List<T>.forEachByOrderType(orderType: OrderType, action: (T) -> Boolean) {
    var i = if (orderType == OrderType.SkipOffset && size > 1) 1 else 0
    var count = 0
    while (i < size) {
        if (!action(this[i])) return
        count++
        i += if (orderType == OrderType.Default) 1 else 2

        if (count < size && i >= size) {
            i = if (orderType == OrderType.SkipOffset) 0 else 1
        }
    }
}

internal class EvaluatedMoveCollection(capacity: Int = 0) : AbstractList<EvaluatedMove>() {
    private val evaluatedMoves = ArrayList<EvaluatedMove>(capacity)

    override val size: Int get() = evaluatedMoves.size
    override fun get(index: Int): EvaluatedMove = evaluatedMoves[index]

    val bestMove: EvaluatedMove? get() = if (evaluatedMoves.isNotEmpty()) evaluatedMoves[0] else null

    constructor(evaluatedMoves: List<EvaluatedMove>, resort: Boolean) : this(evaluatedMoves.size) {
        addAll(evaluatedMoves, resort)
    }

    fun addAll(moves: Iterable<EvaluatedMove>, resort: Boolean) {
        for (evaluatedMove in moves) {
            if (resort) add(evaluatedMove) else evaluatedMoves.add(evaluatedMove)
        }
    }

    fun add(evaluatedMove: EvaluatedMove) {
        var index = DotNetCompat.binarySearch(evaluatedMoves, evaluatedMove) { a, b -> a.compareTo(b) }
        if (index < 0) {
            index = index.inv()
        }
        if (index == evaluatedMoves.size) {
            evaluatedMoves.add(evaluatedMove)
        } else {
            evaluatedMoves.add(index, evaluatedMove)
        }
    }

    fun addUnevaluated(move: Move) {
        evaluatedMoves.add(EvaluatedMove(move))
    }

    fun pruneGameLosingMoves() {
        var firstGameLosingMoveIndex = -1
        for (i in evaluatedMoves.indices) {
            if (evaluatedMoves[i].scoreAfterMove == Double.NEGATIVE_INFINITY) {
                firstGameLosingMoveIndex = i
                break
            }
        }
        if (firstGameLosingMoveIndex > 0) {
            evaluatedMoves.subList(firstGameLosingMoveIndex, evaluatedMoves.size).clear()
        }
    }

    companion object {
        fun ofMoves(moves: List<Move>): EvaluatedMoveCollection {
            val c = EvaluatedMoveCollection(moves.size)
            for (move in moves) c.addUnevaluated(move)
            return c
        }
    }
}

class BestMoveFoundEventArgs(val move: Move, val depth: Int, val score: Double, val principalVariation: List<Move>)

class GameAI(config: GameAIConfig) {

    /** Called whenever a new best move is found (each completed depth). Like Mzinga's BestMoveFound event. */
    @Volatile
    var bestMoveFound: ((BestMoveFoundEventArgs) -> Unit)? = null

    val startMetricWeights: MetricWeights = config.startMetricWeights?.clone() ?: MetricWeights()
    val endMetricWeights: MetricWeights = config.endMetricWeights?.clone() ?: MetricWeights()

    val transpositionTable: TranspositionTable =
        TranspositionTable(config.transpositionTableSizeMB ?: GameAIConfig.DefaultTranspositionTableSizeMB)

    private val maxBranchingFactor: Int = config.maxBranchingFactor ?: GameAIConfig.DefaultMaxBranchingFactor

    private val quiescentSearchMaxDepth: Int = config.quiescentSearchMaxDepth ?: GameAIConfig.DefaultQuiescentSearchMaxDepth // To prevent runaway stack overflows

    private val useNullAspirationWindow: Boolean = config.useNullAspirationWindow ?: GameAIConfig.DefaultUseNullAspirationWindow

    private val cachedBoardScores = FixedCache<Double>(BoardScoreCacheSize)

    private val cachedValidMoves = FixedCache<MoveSet>()
    private val cachedSortedMoves = FixedCache<EvaluatedMoveCollection>()

    init {
        resetCaches()
    }

    fun resetCaches() {
        transpositionTable.clear()
        cachedBoardScores.clear()
        cachedValidMoves.clear()
    }

    // region Move Evaluation

    /**
     * Port of GetBestMove/GetBestMoveAsync. Searches [board] (which is modified during the
     * search and restored afterwards; pass a clone if it is shared) up to [maxDepth] plies,
     * stopping early when [token] is cancelled or its time limit passes.
     */
    fun getBestMove(board: Board, maxDepth: Int = Int.MAX_VALUE, maxHelperThreads: Int = 0, token: CancellationToken = CancellationToken()): Move {
        require(maxDepth >= 0) { "maxDepth" }
        require(maxHelperThreads >= 0) { "maxHelperThreads" }
        check(!board.gameIsOver) { "Game is over." }

        val bestMoveParams = BestMoveParams(maxDepth, maxHelperThreads)

        val evaluatedMoves = evaluateMoves(board, bestMoveParams, token)

        val bestMove = evaluatedMoves.bestMove ?: throw IllegalStateException("No moves after evaluation!")

        // Make sure at least one move is reported
        onBestMoveFound(board, bestMoveParams, bestMove)

        return bestMove.move
    }

    /** Time-limited search, like UHP "bestmove time". */
    fun getBestMove(board: Board, maxTimeMillis: Long, maxHelperThreads: Int = 0): Move =
        getBestMove(board, Int.MAX_VALUE, maxHelperThreads, CancellationToken(maxTimeMillis))

    private fun evaluateMoves(board: Board, bestMoveParams: BestMoveParams, token: CancellationToken): EvaluatedMoveCollection {
        var movesToEvaluate = EvaluatedMoveCollection()

        var bestMove: EvaluatedMove? = null

        // Try to get cached best move if available
        val key = board.zobristKey
        val tEntry = transpositionTable.tryLookup(key)
        if (tEntry != null && tEntry.bestMove != null) {
            bestMove = EvaluatedMove(tEntry.bestMove!!, tEntry.value, tEntry.depth)
            onBestMoveFound(board, bestMoveParams, bestMove)
        }

        if (bestMove != null && bestMove.scoreAfterMove == Double.POSITIVE_INFINITY) {
            // Winning move, don't search
            movesToEvaluate.add(bestMove)
            return movesToEvaluate
        }

        val validMoves = getSortedValidMoves(board, bestMove)
        movesToEvaluate.addAll(validMoves, false)

        if (movesToEvaluate.size <= 1 || bestMoveParams.maxSearchDepth == 0) {
            // No need to search
            return movesToEvaluate
        }

        // Iterative search
        var depth = movesToEvaluate.bestMove?.let { 1 + maxOf(0, it.depth) } ?: 1
        while (depth <= bestMoveParams.maxSearchDepth) {
            // Start LazySMP helper threads
            val helperToken = CancellationToken()
            val helperThreads = startHelperThreads(board, depth, bestMoveParams.maxSearchDepth, bestMoveParams.maxHelperThreads, helperToken)

            // "Re-sort" moves to evaluate based on the next iteration
            movesToEvaluate = evaluateMovesToDepth(board, depth, movesToEvaluate, OrderType.Default, depth == 1, token)

            // End LazySMP helper threads
            endHelperThreads(helperThreads, helperToken)

            // Fire BestMoveFound for current depth
            val currentBest = movesToEvaluate.bestMove
            if (currentBest != null) {
                onBestMoveFound(board, bestMoveParams, currentBest)

                if (currentBest.scoreAfterMove.isInfinite()) {
                    // The best move ends the game, stop searching
                    break
                }
            }

            // Prune game-losing moves if possible
            movesToEvaluate.pruneGameLosingMoves()

            // Save this sorted move list for later
            cachedSortedMoves.store(key, movesToEvaluate)

            if (movesToEvaluate.size <= 1) {
                // Only one move, no reason to keep looking
                break
            }

            if (token.isCancellationRequested) {
                // Cancelled, stop searching
                break
            }

            depth = 1 + (movesToEvaluate.bestMove?.let { maxOf(depth, it.depth) } ?: depth)
        }

        return movesToEvaluate
    }

    private fun evaluateMovesToDepth(
        board: Board, depth: Int, movesToEvaluate: List<EvaluatedMove>, orderType: OrderType,
        forceFullWindow: Boolean, token: CancellationToken,
    ): EvaluatedMoveCollection {
        var alpha = Double.NEGATIVE_INFINITY
        val beta = Double.POSITIVE_INFINITY

        val color = if (board.currentColor == PlayerColor.White) 1 else -1

        val alphaOriginal = alpha

        var bestValue: Double? = null

        val evaluatedMoves = EvaluatedMoveCollection()

        var fullWindowSearch = true

        var cancelled = false

        movesToEvaluate.forEachByOrderType(orderType) { moveToEvaluate ->
            if (token.isCancellationRequested) {
                // Cancel
                cancelled = true
                return@forEachByOrderType false
            }

            board.trustedPlay(moveToEvaluate.move)

            var value: Double?

            if (fullWindowSearch || forceFullWindow || !useNullAspirationWindow) {
                // Full window search
                value = principalVariationSearch(board, depth - 1, -beta, -alpha, -color, orderType, token)?.let { -1.0 * it }
            } else {
                // Null window search
                value = principalVariationSearch(board, depth - 1, -alpha - Double.MIN_VALUE, -alpha, -color, orderType, token)?.let { -1.0 * it }
                if (value != null && value > alpha && value < beta) {
                    // Research with full window
                    value = principalVariationSearch(board, depth - 1, -beta, -alpha, -color, orderType, token)?.let { -1.0 * it }
                }
            }

            board.tryUndoLastMove()

            if (value == null) {
                // Cancel occurred during evaluation
                cancelled = true
                return@forEachByOrderType false
            }

            val evaluatedMove = EvaluatedMove(moveToEvaluate.move, value, depth)
            evaluatedMoves.add(evaluatedMove)

            if (bestValue == null || value > bestValue!!) {
                bestValue = value
            }

            if (value > alpha) {
                alpha = value
                fullWindowSearch = false
            }

            if (value >= beta) {
                // A winning move has been found, since beta is always infinity in this function
                return@forEachByOrderType false
            }
            true
        }

        if (cancelled) {
            return EvaluatedMoveCollection(movesToEvaluate, false)
        }

        // If we made it through all the moves, store to TT

        val key = board.zobristKey

        val tEntry = TranspositionTableEntry()

        val bv = bestValue
        if (bv != null && bv <= alphaOriginal) {
            // Losing move since alphaOriginal is negative infinity in this function
            tEntry.type = TranspositionTableEntryType.UpperBound
        } else {
            // Move is a lower bound winning move if bestValue >= beta (always infinity in this function), otherwise it's exact
            tEntry.type = if (bv != null && bv >= beta) TranspositionTableEntryType.LowerBound else TranspositionTableEntryType.Exact
            tEntry.bestMove = evaluatedMoves.bestMove?.move
        }

        tEntry.value = bv ?: Double.NaN
        tEntry.depth = depth

        transpositionTable.store(key, tEntry)

        return evaluatedMoves
    }

    private fun onBestMoveFound(board: Board, bestMoveParams: BestMoveParams, evaluatedMove: EvaluatedMove) {
        if (evaluatedMove != bestMoveParams.bestMove) {
            bestMoveFound?.invoke(
                BestMoveFoundEventArgs(
                    evaluatedMove.move, evaluatedMove.depth, evaluatedMove.scoreAfterMove,
                    getPrincipalVariationFromTranspositionTable(board, evaluatedMove.depth),
                ),
            )
            bestMoveParams.bestMove = evaluatedMove
        }
    }

    // endregion

    // region Threading support

    private fun startHelperThreads(board: Board, depth: Int, maxDepth: Int, threads: Int, token: CancellationToken): Array<Thread>? {
        var helperThreads: Array<Thread>? = null

        // Only start helpers on later iterative depths past the first
        if (depth > 1 && threads > 0) {
            val color = if (board.currentColor == PlayerColor.White) 1 else -1

            helperThreads = Array(threads) { i ->
                val clone = board.clone()
                val helperDepth = minOf(maxDepth, depth + ((i + 1) / 3))
                val orderType = OrderType.entries[2 - (i % 3)]
                Thread(null, {
                    principalVariationSearch(clone, helperDepth, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, color, orderType, token)
                    Unit
                }, "GameAI-helper-$i", 64L * 1024 * 1024).apply {
                    isDaemon = true
                    start()
                }
            }
        }

        return helperThreads
    }

    private fun endHelperThreads(helperThreads: Array<Thread>?, token: CancellationToken) {
        if (helperThreads != null) {
            token.cancel()
            for (t in helperThreads) t.join()
        }
    }

    // endregion

    // region Principal Variation Search

    private fun principalVariationSearch(
        board: Board, depth: Int, alphaIn: Double, betaIn: Double, color: Int, orderType: OrderType, token: CancellationToken,
    ): Double? {
        var alpha = alphaIn
        var beta = betaIn
        val alphaOriginal = alpha

        val key = board.zobristKey

        var tEntry = transpositionTable.tryLookup(key)
        if (tEntry != null && tEntry.depth >= depth) {
            when (tEntry.type) {
                TranspositionTableEntryType.Exact -> return tEntry.value
                TranspositionTableEntryType.LowerBound -> alpha = maxOf(alpha, tEntry.value)
                TranspositionTableEntryType.UpperBound -> beta = minOf(beta, tEntry.value)
            }

            if (alpha >= beta) {
                return tEntry.value
            }
        }

        if (depth == 0 || board.gameIsOver) {
            return quiescenceSearch(board, quiescentSearchMaxDepth, alpha, beta, color, token)
        }

        var bestValue: Double? = null
        var bestMove: Move? = tEntry?.bestMove

        val moves = getSortedValidMoves(board, if (bestMove != null) EvaluatedMove(bestMove, alpha, tEntry!!.depth) else null)

        var fullWindowSearch = true
        var cancelled = false

        moves.forEachByOrderType(orderType) { move ->
            if (token.isCancellationRequested) {
                cancelled = true
                return@forEachByOrderType false
            }

            var value: Double?

            board.trustedPlay(move.move)

            if (fullWindowSearch || !useNullAspirationWindow) {
                // Full window search
                value = principalVariationSearch(board, depth - 1, -beta, -alpha, -color, orderType, token)?.let { -1.0 * it }
            } else {
                // Null window search
                value = principalVariationSearch(board, depth - 1, -alpha - Double.MIN_VALUE, -alpha, -color, orderType, token)?.let { -1.0 * it }
                if (value != null && value > alpha && value < beta) {
                    // Research with full window
                    value = principalVariationSearch(board, depth - 1, -beta, -alpha, -color, orderType, token)?.let { -1.0 * it }
                }
            }

            board.tryUndoLastMove()

            if (value == null) {
                cancelled = true
                return@forEachByOrderType false
            }

            if (bestValue == null || value > bestValue!!) {
                bestValue = value
                bestMove = move.move
            }

            if (value > alpha) {
                alpha = value
                fullWindowSearch = false
            }

            if (value >= beta) {
                return@forEachByOrderType false
            }
            true
        }

        if (cancelled) {
            return null
        }

        val bv = bestValue
        if (bv != null) {
            tEntry = TranspositionTableEntry()

            if (bv <= alphaOriginal) {
                tEntry.type = TranspositionTableEntryType.UpperBound
            } else {
                tEntry.type = if (bv >= beta) TranspositionTableEntryType.LowerBound else TranspositionTableEntryType.Exact
                tEntry.bestMove = bestMove
            }

            tEntry.value = bv
            tEntry.depth = depth

            transpositionTable.store(key, tEntry)
        }

        return bv
    }

    fun getPrincipalVariationFromTranspositionTable(board: Board, maxDepth: Int): List<Move> {
        val moves = ArrayList<Move>()

        if (maxDepth > 0) {
            val clone = board.clone()

            while (clone.gameInProgress && moves.size < maxDepth) {
                val key = clone.zobristKey

                val tEntry = transpositionTable.tryLookup(key)
                val move = tEntry?.bestMove ?: break

                moves.add(move)
                clone.trustedPlay(move)
            }
        }

        return moves
    }

    // endregion

    // region Getting Moves

    private fun getValidMoves(board: Board): MoveSet {
        val key = board.zobristKey

        cachedValidMoves.tryLookup(key)?.let { return it }

        val moves = board.getValidMoves()
        cachedValidMoves.store(key, moves)

        return moves
    }

    private fun getSortedValidMoves(board: Board, bestMove: EvaluatedMove?): EvaluatedMoveCollection {
        val key = board.zobristKey

        cachedSortedMoves.tryLookup(key)?.let { return it }

        val moves = getPreSortedValidMoves(board, bestMove)
        cachedSortedMoves.store(key, moves)

        return moves
    }

    private fun getPreSortedValidMoves(board: Board, bestMove: EvaluatedMove?): EvaluatedMoveCollection {
        val validMoves = getValidMoves(board).toList().toMutableList()

        val bestMoveMove = bestMove?.move
        DotNetCompat.sort(validMoves) { a, b -> preSortMoves(a, b, board, bestMoveMove) }

        if (validMoves.size > maxBranchingFactor) {
            validMoves.subList(maxBranchingFactor, validMoves.size).clear()
        }

        if (bestMove == null) {
            // Just return the pre-sorted result
            return EvaluatedMoveCollection.ofMoves(validMoves)
        }

        val evaluatedMoves = EvaluatedMoveCollection(validMoves.size)

        // Add evaluated best move as first item
        evaluatedMoves.add(bestMove)

        // Add remaining moves after the first move
        for (i in 1 until validMoves.size) {
            evaluatedMoves.addUnevaluated(validMoves[i])
        }

        return evaluatedMoves
    }

    // endregion

    // region Quiescence Search

    private fun quiescenceSearch(board: Board, depth: Int, alphaIn: Double, beta: Double, color: Int, token: CancellationToken): Double? {
        var bestValue = color * calculateBoardScore(board)

        var alpha = maxOf(alphaIn, bestValue)

        if (alpha >= beta || depth == 0 || board.gameIsOver) {
            return bestValue
        }

        for (move in getValidMoves(board)) {
            if (token.isCancellationRequested) {
                return null
            }

            if (board.isNoisyMove(move)) {
                board.trustedPlay(move)
                val value = quiescenceSearch(board, depth - 1, -beta, -alpha, -color, token)?.let { -1.0 * it }
                board.tryUndoLastMove()

                if (value == null) {
                    return null
                }

                bestValue = maxOf(bestValue, value)

                alpha = maxOf(alpha, bestValue)

                if (alpha >= beta) {
                    break
                }
            }
        }

        return bestValue
    }

    // endregion

    // region Board Scores

    internal fun calculateBoardScore(board: Board): Double {
        // Always score from white's point of view

        when (board.boardState) {
            BoardState.WhiteWins -> return Double.POSITIVE_INFINITY
            BoardState.BlackWins -> return Double.NEGATIVE_INFINITY
            BoardState.Draw, BoardState.NotStarted -> return 0.0
            else -> {}
        }

        val key = board.zobristKey

        cachedBoardScores.tryLookup(key)?.let { return it }

        val boardMetrics = board.getBoardMetrics()

        val score = calculateBoardScore(boardMetrics, startMetricWeights, endMetricWeights)

        cachedBoardScores.store(key, score)

        return score
    }

    // endregion

    private class BestMoveParams(val maxSearchDepth: Int, val maxHelperThreads: Int) {
        var bestMove: EvaluatedMove? = null
    }

    companion object {
        // 1MB, using Mzinga's size estimate
        private val BoardScoreCacheSize = 1024 * 1024 / FixedCache.estimateSizeInBytes(8, 8)

        private fun preSortMoves(a: Move, b: Move, board: Board, bestMove: Move?): Int {
            // Put the best move from a previous search first
            if (bestMove != null) {
                if (a == bestMove) {
                    return -1
                } else if (b == bestMove) {
                    return 1
                }
            }

            // Put noisy moves first
            if (board.isNoisyMove(a) && !board.isNoisyMove(b)) {
                return -1
            } else if (board.isNoisyMove(b) && !board.isNoisyMove(a)) {
                return 1
            }

            return 0
        }

        private fun calculateBoardScore(boardMetrics: BoardMetrics, startMetricWeights: MetricWeights, endMetricWeights: MetricWeights): Double {
            val endScore = calculateBoardScore(boardMetrics, endMetricWeights)

            if (boardMetrics.piecesInHand == 0) {
                // In "end-game", no need to blend
                return endScore
            } else {
                // Pieces still in hand, blend start and end scores
                val startScore = calculateBoardScore(boardMetrics, startMetricWeights)

                val startRatio = boardMetrics.piecesInHand / (boardMetrics.piecesInHand + boardMetrics.piecesInPlay).toDouble()
                val endRatio = 1 - startRatio

                return (startRatio * startScore) + (endRatio * endScore)
            }
        }

        private fun calculateBoardScore(boardMetrics: BoardMetrics, metricWeights: MetricWeights): Double {
            var score = 0.0
            val w = metricWeights.raw

            for (pn in 0 until PieceName.NumPieceNames) {
                val bugType = Enums.getBugType(pn)
                val m = boardMetrics[pn]
                val base = bugType * MetricWeights.NumBugTypeWeights

                val colorValue = if (Enums.getColor(pn) == PlayerColor.White) 1.0 else -1.0

                // Same order of operations as Mzinga, so the scores are bit-identical
                score += colorValue * w[base + BugTypeWeight.InPlayWeight] * m.inPlay
                score += colorValue * w[base + BugTypeWeight.IsPinnedWeight] * m.isPinned
                score += colorValue * w[base + BugTypeWeight.IsCoveredWeight] * m.isCovered
                score += colorValue * w[base + BugTypeWeight.NoisyMoveWeight] * m.noisyMoveCount
                score += colorValue * w[base + BugTypeWeight.QuietMoveWeight] * m.quietMoveCount
                score += colorValue * w[base + BugTypeWeight.FriendlyNeighborWeight] * m.friendlyNeighborCount
                score += colorValue * w[base + BugTypeWeight.EnemyNeighborWeight] * m.enemyNeighborCount
            }

            return score
        }
    }
}
