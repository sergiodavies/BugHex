// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.game.DeviceWords
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.SavedGame
import io.github.sergiodavies.bughex.game.Transport
import io.github.sergiodavies.bughex.game.colorName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One line naming a saved game: what kind of game and against whom. */
fun savedGameTitle(g: SavedGame, w: DeviceWords): String = when (g.mode) {
    GameMode.VsAi -> "Against the computer (${levelLabel(g.aiLevel, g.aiSeconds)})"
    GameMode.PassAndPlay -> "Two players on ${w.thisDevice}"
    GameMode.Network -> "With ${g.peerName ?: "another device"}"
}

/** Second line: colours, whose turn, the network role, when it was last played. */
fun savedGameDetails(g: SavedGame): String {
    val parts = ArrayList<String>()
    val mine = g.localColors.singleOrNull()
    when (g.mode) {
        GameMode.VsAi -> mine?.let { parts.add("you play ${colorName(it)}") }
        GameMode.PassAndPlay -> {}
        GameMode.Network -> {
            mine?.let { parts.add("you play ${colorName(it)}") }
            val via = if (g.transport == Transport.Bluetooth) "Bluetooth" else "network"
            parts.add(if (g.isHost) "you host ($via)" else "you joined ($via)")
        }
    }
    val toMove = g.colorToMove
    parts.add(
        when {
            g.mode == GameMode.PassAndPlay || mine == null -> "${colorName(toMove)} to move"
            toMove == mine -> "your move"
            else -> "their move"
        },
    )
    parts.add("${g.turn} ${if (g.turn == 1) "move" else "moves"} played")
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
}

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault())

fun savedGameWhen(g: SavedGame): String = runCatching { dateFormat.format(Instant.ofEpochMilli(g.updated)) }.getOrDefault("")

/**
 * The games that can be resumed, most recently played first. Tapping a game resumes it: a network
 * game is hosted again by the device that hosted it, or rejoined by the other one.
 */
@Composable
fun SavedGamesScreen(games: List<SavedGame>, onResume: (SavedGame) -> Unit, onDelete: (SavedGame) -> Unit, onBack: () -> Unit) {
    val w = LocalAppInfo.current.words
    var confirmDelete by remember { mutableStateOf<SavedGame?>(null) }
    PlatformBackHandler { onBack() }

    Column(
        Modifier
            .fillMaxSize()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 640.dp)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Saved games", style = MaterialTheme.typography.headlineSmall)
        }
        if (games.isEmpty()) {
            Text("No saved games. Games are saved after every move, until they end.", style = MaterialTheme.typography.bodyLarge)
        } else {
            Text(
                "Every game is saved after each move until it ends. Network games are resumed by the device that hosted them; " +
                    "the other device rejoins, and the two continue from the most advanced copy.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        for (g in games) {
            Card(Modifier.fillMaxWidth().clickable { onResume(g) }) {
                Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(savedGameTitle(g, w), style = MaterialTheme.typography.titleMedium)
                        Text(savedGameDetails(g), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${savedGameWhen(g)} · ${g.gameString.substringBefore(';')}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { confirmDelete = g }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${savedGameTitle(g, w)}")
                    }
                }
            }
        }
    }

    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this game?") },
            text = {
                Text(
                    "${savedGameTitle(g, w)}: ${savedGameDetails(g)}." +
                        if (g.mode == GameMode.Network) " The other device keeps its own copy." else "",
                )
            },
            confirmButton = { TextButton(onClick = { onDelete(g); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

/** The "Continue" button's text for the most recent game. */
fun continueLabel(g: SavedGame, w: DeviceWords): String = when (g.mode) {
    GameMode.Network -> if (g.isHost) "Continue: host the game with ${g.peerName ?: "the other device"} again" else "Continue: rejoin ${g.peerName ?: "the host"}"
    else -> "Continue: ${savedGameTitle(g, w).replaceFirstChar { it.lowercase() }}"
}

/** "Hard", or "Extreme, 45 s" with the time chosen for the Extreme level. */
fun levelLabel(level: AiLevel, seconds: Int): String =
    if (level == AiLevel.Extreme) "${level.label}, ${secondsText(seconds)}" else level.label

/** 45 → "45 s", 90 → "1 min 30 s", 120 → "2 min". */
fun secondsText(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return when {
        m == 0 -> "$s s"
        s == 0 -> "$m min"
        else -> "$m min $s s"
    }
}
