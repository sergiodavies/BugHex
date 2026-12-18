// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.engine.PlayerColor
import kotlin.random.Random

/**
 * A game in progress, saved after every move so it can be resumed: after leaving it, after the app
 * was closed, or after a network game lost its connection.
 */
data class SavedGame(
    /** For a network game, shared by both devices (the host chooses it). */
    val id: String,
    val mode: GameMode,
    /** UHP GameString: game type, state and every move. */
    val gameString: String,
    /** Colours played on this device: the human's against the computer, both on one device, ours in a network game. */
    val localColors: Set<Int>,
    val aiLevel: AiLevel = AiLevel.Medium,
    val created: Long,
    val updated: Long,
    // Network games
    val transport: Transport = Transport.Wifi,
    val isHost: Boolean = false,
    val peerName: String? = null,
    /** The other app's installation id, to find it on the network if its address changed. */
    val peerId: String? = null,
    /** Guest: the host's address (Wi-Fi) or Bluetooth address it last joined. */
    val lastAddress: String? = null,
    val lastPort: Int = 0,
) {
    val turn: Int get() = GameStrings.moves(gameString).size
    val colorToMove: Int get() = if (turn % 2 == 0) PlayerColor.White else PlayerColor.Black

    internal fun encode(): String = buildList {
        add("v=1")
        add("id=$id")
        add("mode=${mode.name}")
        add("game=$gameString")
        add("colors=${localColors.sorted().joinToString(",")}")
        add("level=${aiLevel.name}")
        add("created=$created")
        add("updated=$updated")
        if (mode == GameMode.Network) {
            add("transport=${transport.name}")
            add("host=$isHost")
            peerName?.let { add("peer=${it.oneLine()}") }
            peerId?.let { add("peerid=${it.oneLine()}") }
            lastAddress?.let { add("address=${it.oneLine()}") }
            add("port=$lastPort")
        }
    }.joinToString("\n")

    companion object {
        private fun String.oneLine() = replace('\n', ' ').replace('\r', ' ')

        fun newId(): String = Random.nextLong().toULong().toString(36)

        internal fun decode(text: String): SavedGame? = try {
            val f = text.lines().mapNotNull { line ->
                val i = line.indexOf('=')
                if (i > 0) line.substring(0, i) to line.substring(i + 1) else null
            }.toMap()
            SavedGame(
                id = f.getValue("id"),
                mode = GameMode.valueOf(f.getValue("mode")),
                gameString = f.getValue("game"),
                localColors = f.getValue("colors").split(',').filter { it.isNotBlank() }.map { it.toInt() }.toSet()
                    .ifEmpty { setOf(PlayerColor.White) },
                aiLevel = f["level"]?.let { runCatching { AiLevel.valueOf(it) }.getOrNull() } ?: AiLevel.Medium,
                created = f["created"]?.toLongOrNull() ?: 0L,
                updated = f["updated"]?.toLongOrNull() ?: 0L,
                transport = f["transport"]?.let { runCatching { Transport.valueOf(it) }.getOrNull() } ?: Transport.Wifi,
                isHost = f["host"] == "true",
                peerName = f["peer"],
                peerId = f["peerid"],
                lastAddress = f["address"],
                lastPort = f["port"]?.toIntOrNull() ?: 0,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** Comparing games by their moves, for resuming network games. */
object GameStrings {
    /** The move strings of a UHP GameString ("GameType;State;Turn;move;move;…"). */
    fun moves(gameString: String): List<String> = gameString.split(';').drop(3)

    fun gameType(gameString: String): String = gameString.substringBefore(';')

    /** True if [longer] is [shorter] plus at least one more move. */
    fun isAheadOf(longer: String, shorter: String): Boolean {
        if (gameType(longer) != gameType(shorter)) return false
        val a = moves(longer)
        val b = moves(shorter)
        return a.size > b.size && a.subList(0, b.size) == b
    }
}

/**
 * The saved games, newest first, in the app's settings store: an index of ids under [KEY_INDEX]
 * and one entry per game. At most [MAX_GAMES] are kept; the oldest go first.
 */
class SavedGames(private val store: KeyValueStore) {
    init {
        migrateSingleSave()
    }

    fun list(): List<SavedGame> = ids().mapNotNull(::get).sortedByDescending { it.updated }

    fun get(id: String): SavedGame? = store.getString(KEY_PREFIX + id)?.let(SavedGame::decode)

    fun put(game: SavedGame) {
        val ids = listOf(game.id) + ids().filter { it != game.id }
        val kept = ids.take(MAX_GAMES)
        val dropped = ids.drop(MAX_GAMES)
        store.put(
            buildMap {
                put(KEY_PREFIX + game.id, game.encode())
                put(KEY_INDEX, kept.joinToString(","))
                for (d in dropped) put(KEY_PREFIX + d, null)
            },
        )
    }

    fun delete(id: String) {
        if (id !in ids()) return
        store.put(mapOf(KEY_PREFIX + id to null, KEY_INDEX to ids().filter { it != id }.joinToString(",")))
    }

    private fun ids(): List<String> = store.getString(KEY_INDEX).orEmpty().split(',').filter { it.isNotBlank() }

    /** Version 0.2 and earlier kept one game under "game", "mode", "level" and "human". */
    private fun migrateSingleSave() {
        val gameString = store.getString(OLD_GAME) ?: return
        val mode = runCatching { GameMode.valueOf(store.getString(OLD_MODE)!!) }.getOrDefault(GameMode.PassAndPlay)
        val level = runCatching { AiLevel.valueOf(store.getString(OLD_LEVEL)!!) }.getOrDefault(AiLevel.Medium)
        val human = store.getInt(OLD_HUMAN, PlayerColor.White)
        val now = System.currentTimeMillis()
        if (mode != GameMode.Network) {
            put(
                SavedGame(
                    id = SavedGame.newId(),
                    mode = mode,
                    gameString = gameString,
                    localColors = if (mode == GameMode.VsAi) setOf(human) else setOf(PlayerColor.White, PlayerColor.Black),
                    aiLevel = level,
                    created = now,
                    updated = now,
                ),
            )
        }
        store.put(mapOf(OLD_GAME to null, OLD_MODE to null, OLD_LEVEL to null, OLD_HUMAN to null))
    }

    companion object {
        const val MAX_GAMES = 50
        private const val KEY_INDEX = "saves"
        private const val KEY_PREFIX = "save."
        private const val OLD_GAME = "game"
        private const val OLD_MODE = "mode"
        private const val OLD_LEVEL = "level"
        private const val OLD_HUMAN = "human"
    }
}
