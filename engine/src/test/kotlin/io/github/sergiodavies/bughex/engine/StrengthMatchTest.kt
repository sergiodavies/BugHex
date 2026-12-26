// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.engine

import io.github.sergiodavies.bughex.engine.ai.CancellationToken
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * A match between StrongAI and Mzinga's GameAI at the same time a move, one thread each: from
 * random openings (4 plies), each played twice with the colours swapped. Long, so it runs only
 * with BUGHEX_MATCH set: BUGHEX_MATCH=<games>,<ms a move>,<game type>, e.g. 100,300,Base+MLP.
 * Results go to build/match.txt (and the console).
 */
class StrengthMatchTest {
    @Test
    fun match() {
        val spec = System.getenv("BUGHEX_MATCH") ?: return
        val (gamesS, msS, typeS) = (spec.split(',') + listOf("", "", "")).take(3)
        val games = gamesS.toIntOrNull() ?: 40
        val ms = msS.toLongOrNull() ?: 300L
        val gameType = GameType.parse(typeS.ifEmpty { "Base+MLP" }) ?: error("Unknown game type $typeS")
        val cfg = EngineConfig.loadDefault()
        val out = File(System.getenv("BUGHEX_MATCH_OUT") ?: "build/match.txt")
        out.writeText("StrongAI vs GameAI, $games games, $ms ms a move, $gameType\n")
        val wins = AtomicInteger(); val losses = AtomicInteger(); val draws = AtomicInteger()
        val strongDepth = AtomicInteger(); val mzDepth = AtomicInteger(); val strongMoves = AtomicInteger(); val mzMoves = AtomicInteger()
        val pool = Executors.newFixedThreadPool(2)
        for (g in 0 until games) pool.submit {
            try {
                val strongIsWhite = g % 2 == 0
                val board = Board(gameType)
                val rnd = kotlin.random.Random(g / 2) // the same opening for both colourings
                repeat(4) { if (board.gameInProgress) { val m = board.getValidMoves().toList().random(rnd); board.play(m, board.getMoveString(m)) } }
                val strong = cfg.getStrongAI(gameType)
                val mz = cfg.getGameAI(gameType)
                var sd = 0; var md = 0
                strong.bestMoveFound = { sd = it.depth }
                mz.bestMoveFound = { md = it.depth }
                while (board.gameInProgress && board.currentTurn < 300) {
                    val strongToMove = (board.currentColor == PlayerColor.White) == strongIsWhite
                    val m = if (strongToMove) {
                        sd = 0
                        strong.getBestMove(board.clone(), Int.MAX_VALUE, CancellationToken(ms)).also { strongDepth.addAndGet(sd); strongMoves.incrementAndGet() }
                    } else {
                        md = 0
                        mz.getBestMove(board.clone(), Int.MAX_VALUE, 0, CancellationToken(ms)).also { mzDepth.addAndGet(md); mzMoves.incrementAndGet() }
                    }
                    board.play(m, board.getMoveString(m))
                }
                val result = when (board.boardState) {
                    BoardState.WhiteWins -> if (strongIsWhite) "W" else "L"
                    BoardState.BlackWins -> if (strongIsWhite) "L" else "W"
                    else -> "D"
                }
                when (result) { "W" -> wins.incrementAndGet(); "L" -> losses.incrementAndGet(); else -> draws.incrementAndGet() }
                synchronized(out) {
                    out.appendText("game $g strong=${if (strongIsWhite) "White" else "Black"} $result turns=${board.currentTurn}  total W${wins.get()} L${losses.get()} D${draws.get()}\n")
                }
            } catch (e: Throwable) {
                synchronized(out) { out.appendText("game $g error $e\n") }
            }
        }
        pool.shutdown()
        pool.awaitTermination(24, TimeUnit.HOURS)
        val n = (wins.get() + losses.get() + draws.get()).toDouble()
        val score = (wins.get() + 0.5 * draws.get()) / n
        val elo = -400 * kotlin.math.log10(1 / score.coerceIn(0.001, 0.999) - 1)
        // Standard error of the score, then of Elo (delta method)
        val se = sqrt(score * (1 - score) / n)
        val eloSe = 400 / ln(10.0) * se / (score * (1 - score)).coerceAtLeast(1e-6)
        out.appendText(
            "\nStrongAI: W${wins.get()} L${losses.get()} D${draws.get()}, score %.1f%%, Elo %+.0f ± %.0f (95%%: ± %.0f)\n".format(score * 100, elo, eloSe, 1.96 * eloSe) +
                "Average depth reached: StrongAI %.2f, GameAI %.2f\n".format(strongDepth.get().toDouble() / strongMoves.get(), mzDepth.get().toDouble() / mzMoves.get()),
        )
        println(out.readText())
    }
}
