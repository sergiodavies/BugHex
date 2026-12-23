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
 *
 * Version 3 (0.4) adds:
 *   ASK UNDO <turn>                      the sender asks to take back its move played at <turn> (its last move)
 *   ANSWER UNDO <turn> YES|NO            the reply; on YES both devices take the move back
 *   ASK ASSIST                           the sender asks to allow hints and the advantage bar, for both players
 *   ANSWER ASSIST YES|NO                 the reply; on YES both devices allow them for the rest of the game
 *   ASSIST ON|OFF                        host -> guest after START: whether this game allows them
 *   CHAT <text>                          a chat message (one line)
 * Lines a device doesn't know are ignored, so later versions can add messages; a device talks to any
 * version from [MIN_PROTOCOL_VERSION] up and offers only what both versions know.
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
    data class AskUndo(val turn: Int) : Message()
    data class AnswerUndo(val turn: Int, val yes: Boolean) : Message()
    data object AskAssist : Message()
    data class AnswerAssist(val yes: Boolean) : Message()
    data class Assist(val on: Boolean) : Message()
    data class Chat(val text: String) : Message()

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
        is AskUndo -> "ASK UNDO $turn"
        is AnswerUndo -> "ANSWER UNDO $turn ${if (yes) "YES" else "NO"}"
        AskAssist -> "ASK ASSIST"
        is AnswerAssist -> "ANSWER ASSIST ${if (yes) "YES" else "NO"}"
        is Assist -> "ASSIST ${if (on) "ON" else "OFF"}"
        is Chat -> "CHAT ${oneLine(text)}"
    }

    companion object {
        /**
         * 2: START carries a game id, HELLO the installation id and device name, and SYNC (version 0.3).
         * 3: undo requests, chat, and agreeing on hints (version 0.4).
         */
        const val PROTOCOL_VERSION = 3

        /** The oldest version this one plays with. Version 2 apps refuse anything but 2, so 3 is the floor. */
        const val MIN_PROTOCOL_VERSION = 3

        /** Longest chat message, in characters. */
        const val MAX_CHAT_LENGTH = 500

        /** Chat text on one line, without control characters, at most [MAX_CHAT_LENGTH] long. */
        fun oneLine(text: String): String =
            text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(MAX_CHAT_LENGTH)

        private val YES_NO = setOf("YES", "NO")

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
                    "ASK" -> trimmed.split(' ').let { p ->
                        when {
                            p.size == 3 && p[1] == "UNDO" -> AskUndo(p[2].toInt())
                            p.size == 2 && p[1] == "ASSIST" -> AskAssist
                            else -> null
                        }
                    }
                    "ANSWER" -> trimmed.split(' ').let { p ->
                        when {
                            p.size == 4 && p[1] == "UNDO" && p[3] in YES_NO -> AnswerUndo(p[2].toInt(), p[3] == "YES")
                            p.size == 3 && p[1] == "ASSIST" && p[2] in YES_NO -> AnswerAssist(p[2] == "YES")
                            else -> null
                        }
                    }
                    "ASSIST" -> when (parts.getOrNull(1)) {
                        "ON" -> Assist(true)
                        "OFF" -> Assist(false)
                        else -> null
                    }
                    "CHAT" -> trimmed.split(' ', limit = 2).let { p -> if (p.size == 2) oneLine(p[1]).ifEmpty { null }?.let(::Chat) else null }
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}
