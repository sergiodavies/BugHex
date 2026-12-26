// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

/** Games won, lost and drawn against one opponent: a computer level, or another player. */
data class Tally(
    /** "ai:Hard", or "player:<installation id>". */
    val key: String,
    /** What to show: the level's name, or the other player's device name when last played. */
    val name: String,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
) {
    val games: Int get() = wins + losses + draws

    operator fun plus(other: Tally) = copy(wins = wins + other.wins, losses = losses + other.losses, draws = draws + other.draws)

    val isComputer: Boolean get() = key.startsWith(AI_PREFIX)

    companion object {
        const val AI_PREFIX = "ai:"
        const val PLAYER_PREFIX = "player:"
    }
}

enum class Outcome { Win, Loss, Draw }

/**
 * The player's record: games finished on the board (a Queen Bee surrounded) against the computer, by
 * level, and against other players, by their installation id (so two devices with the same name stay
 * apart, and a renamed device stays one). Resigned and abandoned games don't count, nor games on one
 * device. Each game counts once, with its final result: if a finished game is undone and finished
 * again, the new result replaces the old one.
 */
class Record(private val store: KeyValueStore) {

    fun tallies(): List<Tally> = store.getString(KEY_RECORD).orEmpty().lines().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size != 5) return@mapNotNull null
        Tally(f[0], f[1], f[2].toIntOrNull() ?: 0, f[3].toIntOrNull() ?: 0, f[4].toIntOrNull() ?: 0)
    }

    /** Computer levels in level order, then players by most games. */
    fun sorted(): List<Tally> {
        val all = tallies()
        val levels = AiLevel.entries.mapNotNull { l -> all.firstOrNull { it.key == aiKey(l) } }
        val players = all.filter { !it.isComputer }.sortedByDescending { it.games }
        return levels + players
    }

    /**
     * Counts a finished game: the first time it ends, or again with a different result after an
     * undo, replacing the result counted before. Returns false if nothing changed.
     */
    fun count(gameId: String, key: String, name: String, outcome: Outcome): Boolean {
        // Games counted by 0.4 and 0.5.0 have no result stored, so they keep the one they had
        val locked = store.getString(KEY_COUNTED).orEmpty().split(',').filter { it.isNotEmpty() }
        if (gameId in locked) return false
        val results = results().toMutableList()
        val previous = results.firstOrNull { it.gameId == gameId }
        if (previous != null && previous.key == key && previous.outcome == outcome) return false

        val all = tallies().toMutableList()
        fun change(k: String, n: String, o: Outcome, by: Int) {
            val i = all.indexOfFirst { it.key == k }
            val t = if (i >= 0) all[i] else Tally(k, n)
            val changed = when (o) {
                Outcome.Win -> t.copy(wins = (t.wins + by).coerceAtLeast(0))
                Outcome.Loss -> t.copy(losses = (t.losses + by).coerceAtLeast(0))
                Outcome.Draw -> t.copy(draws = (t.draws + by).coerceAtLeast(0))
            }
            if (i >= 0) all[i] = changed else all.add(changed)
        }
        if (previous != null) {
            change(previous.key, name, previous.outcome, -1)
            results.remove(previous)
        }
        change(key, name, outcome, +1)
        val i = all.indexOfFirst { it.key == key }
        all[i] = all[i].copy(name = clean(name))
        results.add(Result(gameId, key, outcome))
        store.put(
            mapOf(
                KEY_RECORD to encode(all.filter { it.games > 0 }),
                KEY_RESULTS to results.takeLast(MAX_COUNTED).joinToString("\n") { "${it.gameId}\t${it.key}\t${it.outcome.name}" },
            ),
        )
        return true
    }

    /** The result counted for each recent game. */
    private data class Result(val gameId: String, val key: String, val outcome: Outcome)

    private fun results(): List<Result> = store.getString(KEY_RESULTS).orEmpty().lines().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size != 3) return@mapNotNull null
        val o = runCatching { Outcome.valueOf(f[2]) }.getOrNull() ?: return@mapNotNull null
        Result(f[0], f[1], o)
    }

    fun reset() = store.put(mapOf(KEY_RECORD to null, KEY_COUNTED to null, KEY_RESULTS to null))

    private fun encode(all: List<Tally>) = all.joinToString("\n") { "${it.key}\t${clean(it.name)}\t${it.wins}\t${it.losses}\t${it.draws}" }

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    companion object {
        private const val KEY_RECORD = "record"
        /** Ids of games counted by 0.4 and 0.5.0, without their result. */
        private const val KEY_COUNTED = "record_counted"

        /** Each recent game's counted result: game id, opponent key, outcome. */
        private const val KEY_RESULTS = "record_results"

        /** Games remembered with their result; older ones can't be finished again in practice. */
        private const val MAX_COUNTED = 500

        fun aiKey(level: AiLevel) = Tally.AI_PREFIX + level.name
        fun playerKey(peerId: String) = Tally.PLAYER_PREFIX + peerId
    }
}
