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
 * device. Each game counts once, even if it is undone and finished again or finished on both devices
 * of a resumed game.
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

    /** Counts a finished game once; returns false if [gameId] was already counted. */
    fun count(gameId: String, key: String, name: String, outcome: Outcome): Boolean {
        val counted = store.getString(KEY_COUNTED).orEmpty().split(',').filter { it.isNotEmpty() }
        if (gameId in counted) return false
        val all = tallies().toMutableList()
        val i = all.indexOfFirst { it.key == key }
        val old = if (i >= 0) all[i] else Tally(key, name)
        val new = when (outcome) {
            Outcome.Win -> old.copy(wins = old.wins + 1)
            Outcome.Loss -> old.copy(losses = old.losses + 1)
            Outcome.Draw -> old.copy(draws = old.draws + 1)
        }.copy(name = clean(name))
        if (i >= 0) all[i] = new else all.add(new)
        store.put(
            mapOf(
                KEY_RECORD to encode(all),
                KEY_COUNTED to (counted + gameId).takeLast(MAX_COUNTED).joinToString(","),
            ),
        )
        return true
    }

    fun reset() = store.put(mapOf(KEY_RECORD to null, KEY_COUNTED to null))

    private fun encode(all: List<Tally>) = all.joinToString("\n") { "${it.key}\t${clean(it.name)}\t${it.wins}\t${it.losses}\t${it.draws}" }

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    companion object {
        private const val KEY_RECORD = "record"
        private const val KEY_COUNTED = "record_counted"

        /** Game ids remembered to count each game once; older ones can't be finished again in practice. */
        private const val MAX_COUNTED = 500

        fun aiKey(level: AiLevel) = Tally.AI_PREFIX + level.name
        fun playerKey(peerId: String) = Tally.PLAYER_PREFIX + peerId
    }
}
