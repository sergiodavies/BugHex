// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.GameType
import io.github.sergiodavies.bughex.game.bugName

/** How each bug moves, in the app's own words (the official rulebook's text is Gen42's). */
fun bugMoves(bugType: Int): String = when (bugType) {
    BugType.QueenBee ->
        "Moves one space at a time, sliding around the edge of the hive. It can't be placed on a " +
            "player's first turn and must be placed by the fourth; until it is, none of that player's " +
            "pieces can move. Surround the other Queen Bee on all six sides, with pieces of either " +
            "colour, to win; if both are surrounded at once, it's a draw."
    BugType.Spider ->
        "Slides exactly three spaces around the hive, in one direction, never stopping at a space " +
            "it has already passed on that move."
    BugType.Beetle ->
        "Moves one space, and can climb on top of the hive and move across it. A piece with a " +
            "Beetle on top can't move, and the stack counts as the Beetle's colour when placing new " +
            "pieces next to it."
    BugType.Grasshopper ->
        "Jumps in a straight line over one or more pieces, landing on the first empty space. It " +
            "must jump over at least one piece and can't jump across a gap."
    BugType.SoldierAnt ->
        "Slides any number of spaces around the outside of the hive, as far as it likes, as long " +
            "as it can slide into each space."
    BugType.Mosquito ->
        "Moves like any piece it touches when it starts its move: touching a Beetle, it moves like " +
            "a Beetle; touching a Pillbug, it can use the Pillbug's special power; and so on. If it " +
            "touches only other Mosquitoes, it can't move. On top of the hive it moves like a Beetle " +
            "until it climbs down."
    BugType.Ladybug ->
        "Moves exactly three spaces: two on top of the hive, then one down into an empty space. " +
            "It can't stop on top of the hive, so it reaches spaces that sliding bugs can't."
    BugType.Pillbug ->
        "Moves one space, like the Queen Bee. Instead of moving, it can pick up a piece next to it " +
            "(of either colour) and put it down in an empty space next to itself. It can't take a " +
            "piece that is in a stack, that moved on the last turn, or whose removal would split the " +
            "hive, and the moved piece can't move on the next turn."
    else -> ""
}

/** Rules every bug follows. */
const val GENERAL_RULES =
    "The hive must always be one group: a piece can't move if lifting it would split the hive, even " +
        "for a moment. Pieces slide around the hive and can't squeeze through a gap between two pieces " +
        "that touch the space on both sides (except bugs that climb or jump). After the first turn, a new " +
        "piece must touch only pieces of its own colour. If no move is possible, the player must pass. " +
        "Tap a piece to see where it can go."

/** The bugs of [gameType], with how each moves. [only] shows just that bug. */
@Composable
fun HowBugsMoveDialog(gameType: GameType, only: Int? = null, onDismiss: () -> Unit) {
    val bugs = (only?.let { listOf(it) } ?: BUG_ORDER.filter { Enums.bugTypeIsEnabledForGameType(it, gameType) })
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(if (only != null) bugName(only) else "How bugs move") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (bug in bugs) {
                    Row(verticalAlignment = Alignment.Top) {
                        Canvas(Modifier.size(36.dp)) { drawBug(bug, center, size.minDimension / 2.1f) }
                        Column(Modifier.padding(start = 12.dp)) {
                            if (only == null) Text(bugName(bug), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Text(bugMoves(bug), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                HorizontalDivider()
                Text("Every bug", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                Text(GENERAL_RULES, style = MaterialTheme.typography.bodyMedium)
            }
        },
    )
}

/** Bug types in the order of the rules (and of the trays). */
private val BUG_ORDER = listOf(
    BugType.QueenBee, BugType.Spider, BugType.Beetle, BugType.Grasshopper, BugType.SoldierAnt,
    BugType.Mosquito, BugType.Ladybug, BugType.Pillbug,
)
