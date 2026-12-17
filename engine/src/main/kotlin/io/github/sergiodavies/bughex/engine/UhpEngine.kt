// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later
// Port of the game commands of Mzinga's UHP engine (Mzinga.Engine.Engine),
// Copyright (c) Jon Thysell. Licensed under the MIT License. See LICENSE-Mzinga.md.
//
// Universal Hive Protocol: https://github.com/jonthysell/Mzinga/wiki/UniversalHiveProtocol
// Used by the command-line tool to check the port against Mzinga, and usable by the app.

package io.github.sergiodavies.bughex.engine

import io.github.sergiodavies.bughex.engine.ai.CancellationToken
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import io.github.sergiodavies.bughex.engine.ai.GameAI

class UhpEngine(
    private val id: String,
    private val config: EngineConfig = EngineConfig.loadDefault(),
    private val out: (String) -> Unit,
) {
    var board: Board? = null
        private set
    private var gameAI: GameAI? = null

    var maxHelperThreads: Int = 0

    var exitRequested = false
        private set

    private class CommandException(message: String = "Invalid command. Try 'help' to see a list of valid commands.") : Exception(message)

    fun parseCommand(command: String) {
        if (command.isBlank() || exitRequested) return

        val split = command.trim().split(' ', '\t').filter { it.isNotEmpty() }

        try {
            val cmd = split[0].lowercase()
            val paramCount = split.size - 1

            when (cmd) {
                "info" -> {
                    out("id $id")
                    out("Mosquito;Ladybug;Pillbug")
                }
                "newgame" -> {
                    if (paramCount == 0) {
                        newGame(GameType.Base)
                    } else {
                        val gameType = GameType.parse(split[1])
                        if (gameType != null) newGame(gameType) else newGame(split.subList(1, split.size).joinToString(" "))
                    }
                }
                "play" -> {
                    if (paramCount == 0) throw CommandException()
                    play(split.subList(1, split.size).joinToString(" "))
                }
                "pass" -> play(Move.PassString)
                "validmoves" -> validMoves()
                "bestmove" -> {
                    if (paramCount >= 2 && split[1].lowercase() == "depth") {
                        bestMove(maxDepth = split[2].toInt())
                    } else if (paramCount >= 2 && split[1].lowercase() == "time") {
                        bestMove(maxTimeMillis = parseTimeSpanMillis(split[2]))
                    } else if (paramCount == 0) {
                        bestMove()
                    } else {
                        throw CommandException()
                    }
                }
                "undo" -> undo(if (paramCount == 0) 1 else split[1].toInt())
                "options" -> options(split)
                "perft" -> perft(if (paramCount == 0) Int.MAX_VALUE else split[1].toInt())
                "exit" -> {
                    exitRequested = true
                    return
                }
                else -> throw CommandException()
            }
        } catch (ex: InvalidMoveException) {
            out("invalidmove ${ex.message}")
        } catch (ex: Exception) {
            out("err ${ex.message?.replace("\r\n", " ")}")
        }

        out("ok")
    }

    private fun options(split: List<String>) {
        // Only the options needed for deterministic comparisons are supported.
        if (split.size >= 4 && split[1].lowercase() == "set" && split[2] == "MaxHelperThreads") {
            maxHelperThreads = when (split[3]) {
                "None" -> 0
                "Auto" -> maxOf(Runtime.getRuntime().availableProcessors() / 2 - 1, 0)
                else -> split[3].toInt()
            }
        }
    }

    private fun requireBoard(): Board = board ?: throw IllegalStateException("No game in progress. Try 'newgame' to start a new game.")

    private fun requireInProgress(): Board {
        val b = requireBoard()
        if (b.gameIsOver) throw IllegalStateException("The game is over. Try 'newgame' to start a new game.")
        return b
    }

    private fun newGame(gameType: GameType) {
        board = Board(gameType).also { gameAI = config.getGameAI(gameType) }
        out(board!!.getGameString())
    }

    private fun newGame(gameString: String) {
        val parsed = Board.parseGameString(gameString, false)
        board = parsed
        gameAI = config.getGameAI(parsed.gameType)
        out(parsed.getGameString())
    }

    private fun play(moveStr: String) {
        val b = requireInProgress()
        val parsed = b.tryParseMove(moveStr)
            ?: throw InvalidMoveException(Move.PassMove, "Unable to parse move \"$moveStr\".")
        b.play(parsed.first, parsed.second)
        out(b.getGameString())
    }

    private fun validMoves() {
        val b = requireInProgress()
        out(b.getValidMoves().joinToString(";") { b.getMoveString(it) })
    }

    private fun bestMove(maxDepth: Int = Int.MAX_VALUE, maxTimeMillis: Long = 0) {
        val b = requireInProgress()
        val ai = gameAI ?: return
        val move = ai.getBestMove(b.clone(), maxDepth, maxHelperThreads, CancellationToken(maxTimeMillis))
        out(b.tryGetMoveString(move) ?: throw IllegalStateException("Invalid best move returned!"))
    }

    private fun undo(moves: Int) {
        val b = requireBoard()
        if (moves < 1 || moves > b.currentTurn) {
            throw IllegalArgumentException("Unable to undo $moves moves.")
        }
        repeat(moves) { b.tryUndoLastMove() }
        out(b.getGameString())
    }

    private fun perft(maxDepth: Int) {
        val b = requireBoard()
        var depth = 0
        while (depth <= maxDepth) {
            val start = System.nanoTime()
            val result = b.calculatePerft(depth) ?: break
            val ms = (System.nanoTime() - start) / 1_000_000
            out("perft($depth) = $result in $ms ms.")
            depth++
        }
    }

    companion object {
        /** Parses a .NET TimeSpan string as used by UHP ("hh:mm:ss"). */
        fun parseTimeSpanMillis(s: String): Long {
            val parts = s.split(':')
            require(parts.size == 3) { "Invalid time '$s'." }
            val seconds = parts[2].toDouble()
            return (parts[0].toLong() * 3600 + parts[1].toLong() * 60) * 1000 + (seconds * 1000).toLong()
        }
    }
}
