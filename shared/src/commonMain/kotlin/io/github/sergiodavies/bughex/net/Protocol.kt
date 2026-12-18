// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

/**
 * Line-based protocol between two devices (phones or computers), identical over TCP and Bluetooth RFCOMM.
 * Moves travel in UHP MoveString notation and each phone checks them with its own copy of the
 * rules engine, so a faulty or out-of-sync peer can't put an illegal position on the board.
 *
 *   HELLO bughex <version> <id> <name>   both sides, first line after connecting: the app's installation
 *                                        id (random, no spaces) and the name its user chose for the device
 *   START <hostColor> <gameId> <GameString>
 *                                        host -> guest: new game or resumed game; guest plays 1 - hostColor.
 *                                        Both devices save the game under <gameId>.
 *   SYNC <GameString>                    guest -> host, after START for a game the guest has saved with
 *                                        more moves (the host missed the guest's last move): the host
 *                                        takes it if its own game is the start of it
 *   MOVE <turn> <MoveString>             the move played at turn number <turn> (0-based)
 *   RESIGN                               the sender resigns
 *   REMATCH                              guest asks the host for a new game
 *   PING / PONG                          keep-alive
 *   BYE                                  orderly disconnect
 */
sealed class Message {
    data class Hello(val version: Int, val id: String? = null, val name: String? = null) : Message()
    data class Start(val hostColor: Int, val gameId: String, val gameString: String) : Message()
    data class Sync(val gameString: String) : Message()
    data class PlayMove(val turn: Int, val moveString: String) : Message()
    data object Resign : Message()
    data object Rematch : Message()
    data object Ping : Message()
    data object Pong : Message()
    data object Bye : Message()

    fun encode(): String = when (this) {
        is Hello -> "HELLO bughex $version" + (id?.let { " $it" + (name?.let { n -> " " + n.replace('\n', ' ') } ?: "") } ?: "")
        is Start -> "START $hostColor $gameId $gameString"
        is Sync -> "SYNC $gameString"
        is PlayMove -> "MOVE $turn $moveString"
        Resign -> "RESIGN"
        Rematch -> "REMATCH"
        Ping -> "PING"
        Pong -> "PONG"
        Bye -> "BYE"
    }

    companion object {
        /** 2: START carries a game id, HELLO the installation id and device name, and SYNC (version 0.3). */
        const val PROTOCOL_VERSION = 2

        /** Returns null for unknown or malformed lines (they are ignored). */
        fun decode(line: String): Message? {
            val trimmed = line.trim()
            val parts = trimmed.split(' ', limit = 3)
            return try {
                when (parts[0]) {
                    "HELLO" -> trimmed.split(' ', limit = 5).let { p ->
                        if (p.size >= 3 && p[1] == "bughex") Hello(p[2].toInt(), p.getOrNull(3), p.getOrNull(4)?.trim()?.ifEmpty { null }) else null
                    }
                    "START" -> trimmed.split(' ', limit = 4).let { p ->
                        if (p.size == 4 && p[2].isNotEmpty()) Start(p[1].toInt().also { require(it == 0 || it == 1) }, p[2], p[3]) else null
                    }
                    "SYNC" -> trimmed.split(' ', limit = 2).let { p -> if (p.size == 2) Sync(p[1]) else null }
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
