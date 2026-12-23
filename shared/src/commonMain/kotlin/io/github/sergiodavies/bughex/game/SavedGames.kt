// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.engine.PlayerColor
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
    /** Seconds a move, for [AiLevel.Extreme]. */
    val aiSeconds: Int = AiLevel.DEFAULT_SECONDS,
    /** Network game: both players agreed to allow hints and the advantage bar. */
    val assist: Boolean = false,
    /** Network game: the chat, oldest first (at most [MAX_CHAT] lines). */
    val chat: List<ChatLine> = emptyList(),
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
        if (aiLevel == AiLevel.Extreme) add("seconds=$aiSeconds")
        add("created=$created")
        add("updated=$updated")
        if (mode == GameMode.Network) {
            add("transport=${transport.name}")
            add("host=$isHost")
            peerName?.let { add("peer=${it.oneLine()}") }
            peerId?.let { add("peerid=${it.oneLine()}") }
            lastAddress?.let { add("address=${it.oneLine()}") }
            add("port=$lastPort")
            if (assist) add("assist=true")
            for (c in chat.takeLast(MAX_CHAT)) add("chat=${if (c.mine) 1 else 0}\t${c.time}\t${c.text.oneLine()}")
        }
    }.joinToString("\n")

    companion object {
        private fun String.oneLine() = replace('\n', ' ').replace('\r', ' ')

        /** Chat lines kept with a game. */
        const val MAX_CHAT = 200

        fun newId(): String = Random.nextLong().toULong().toString(36)

        internal fun decode(text: String): SavedGame? = try {
            val chat = text.lines().filter { it.startsWith("chat=") }.mapNotNull { line ->
                val p = line.removePrefix("chat=").split('\t', limit = 3)
                if (p.size == 3) ChatLine(p[0] == "1", p[2], p[1].toLongOrNull() ?: 0L) else null
            }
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
                aiSeconds = f["seconds"]?.toIntOrNull()?.coerceIn(AiLevel.MIN_SECONDS, AiLevel.MAX_SECONDS) ?: AiLevel.DEFAULT_SECONDS,
                created = f["created"]?.toLongOrNull() ?: 0L,
                updated = f["updated"]?.toLongOrNull() ?: 0L,
                transport = f["transport"]?.let { runCatching { Transport.valueOf(it) }.getOrNull() } ?: Transport.Wifi,
                isHost = f["host"] == "true",
                peerName = f["peer"],
                peerId = f["peerid"],
                lastAddress = f["address"],
                lastPort = f["port"]?.toIntOrNull() ?: 0,
                assist = f["assist"] == "true",
                chat = chat,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** One chat message: sent from this device ([mine]) or received, at [time] (milliseconds since 1970). */
data class ChatLine(val mine: Boolean, val text: String, val time: Long)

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
 * The saved games, one small file per game in [dir] (`<id>.game`, the fields of [SavedGame] one per
 * line). Saving after a move rewrites only that game's file, so the number of games kept doesn't
 * slow play down and there is no limit: games stay until they end or the player deletes them.
 * Games kept by earlier versions in the settings [store] move here the first time.
 */
class SavedGames(private val store: KeyValueStore, private val dir: File) {
    init {
        migrateFromStore()
    }

    /** All saved games, most recently played first. Unreadable files are skipped. */
    fun list(): List<SavedGame> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) }.orEmpty()
            .mapNotNull { f -> runCatching { SavedGame.decode(f.readText()) }.getOrNull() }
            .sortedByDescending { it.updated }

    fun get(id: String): SavedGame? = fileOf(id)?.takeIf { it.isFile }?.let { f -> runCatching { SavedGame.decode(f.readText()) }.getOrNull() }

    fun put(game: SavedGame) {
        val file = fileOf(game.id) ?: return
        dir.mkdirs()
        // Written to a temporary file and renamed, so a crash can't leave half a game behind
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(game.encode())
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun delete(id: String) {
        fileOf(id)?.delete()
    }

    /** The file for a game id; null for an id that isn't a plain name (ids come from other devices too). */
    private fun fileOf(id: String): File? = if (ID_PATTERN.matches(id)) File(dir, id + SUFFIX) else null

    /**
     * Version 0.2 kept one game under "game", "mode", "level" and "human"; development builds of 0.3
     * kept the list in the store under "saves" and "save.<id>". Both move to files.
     */
    private fun migrateFromStore() {
        val removed = LinkedHashMap<String, Any?>()
        store.getString(OLD_INDEX)?.let { index ->
            for (id in index.split(',').filter { it.isNotBlank() }) {
                store.getString(OLD_PREFIX + id)?.let(SavedGame::decode)?.let(::put)
                removed[OLD_PREFIX + id] = null
            }
            removed[OLD_INDEX] = null
        }
        store.getString(OLD_GAME)?.let { gameString ->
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
            for (k in listOf(OLD_GAME, OLD_MODE, OLD_LEVEL, OLD_HUMAN)) removed[k] = null
        }
        if (removed.isNotEmpty()) store.put(removed)
    }

    companion object {
        private const val SUFFIX = ".game"
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")
        private const val OLD_INDEX = "saves"
        private const val OLD_PREFIX = "save."
        private const val OLD_GAME = "game"
        private const val OLD_MODE = "mode"
        private const val OLD_LEVEL = "level"
        private const val OLD_HUMAN = "human"
    }
}
