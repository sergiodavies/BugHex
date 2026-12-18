// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

/**
 * Line-based protocol between two devices (phones or computers), identical over TCP and Bluetooth RFCOMM.
 * Moves travel in UHP MoveString notation and each phone checks them with its own copy of the
 * rules engine, so a faulty or out-of-sync peer can't put an illegal position on the board.
 *
 *   HELLO bughex <version>               both sides, first line after connecting
 *   START <hostColor> <GameString>       host -> guest: new game or resumed game; guest plays 1 - hostColor
 *   MOVE <turn> <MoveString>             the move played at turn number <turn> (0-based)
 *   RESIGN                               the sender resigns
 *   REMATCH                              guest asks the host for a new game
 *   PING / PONG                          keep-alive
 *   BYE                                  orderly disconnect
 */
sealed class Message {
    data class Hello(val version: Int) : Message()
    data class Start(val hostColor: Int, val gameString: String) : Message()
    data class PlayMove(val turn: Int, val moveString: String) : Message()
    data object Resign : Message()
    data object Rematch : Message()
    data object Ping : Message()
    data object Pong : Message()
    data object Bye : Message()

    fun encode(): String = when (this) {
        is Hello -> "HELLO bughex $version"
        is Start -> "START $hostColor $gameString"
        is PlayMove -> "MOVE $turn $moveString"
        Resign -> "RESIGN"
        Rematch -> "REMATCH"
        Ping -> "PING"
        Pong -> "PONG"
        Bye -> "BYE"
    }

    companion object {
        const val PROTOCOL_VERSION = 1

        /** Returns null for unknown or malformed lines (they are ignored). */
        fun decode(line: String): Message? {
            val parts = line.trim().split(' ', limit = 3)
            return try {
                when (parts[0]) {
                    "HELLO" -> if (parts.size == 3 && parts[1] == "bughex") Hello(parts[2].toInt()) else null
                    "START" -> if (parts.size == 3) Start(parts[1].toInt().also { require(it == 0 || it == 1) }, parts[2]) else null
                    "MOVE" -> if (parts.size == 3) PlayMove(parts[1].toInt(), parts[2]) else null
                    "RESIGN" -> Resign
                    "REMATCH" -> Rematch
                    "PING" -> Ping
                    "PONG" -> Pong
                    "BYE" -> Bye
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}
