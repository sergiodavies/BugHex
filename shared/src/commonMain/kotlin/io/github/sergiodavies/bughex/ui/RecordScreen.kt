// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.game.Tally

/** Games won, lost and drawn: in total, against each computer level and against each player. */
@Composable
fun RecordScreen(tallies: List<Tally>, onReset: () -> Unit, onBack: () -> Unit) {
    var confirmReset by remember { mutableStateOf(false) }
    PlatformBackHandler { onBack() }

    Column(
        Modifier
            .fillMaxSize()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 640.dp)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Your record", style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            "Games ended on the board, against the computer and against other players on the network. " +
                "Resigned and unfinished games don't count, nor games on one device. If you undo after " +
                "a game has ended and finish it again, the new result replaces the old one.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (tallies.isEmpty()) {
            Text("No finished games yet.", style = MaterialTheme.typography.bodyLarge)
        } else {
            val total = tallies.reduce { a, b -> a + b }.copy(name = "All games")
            TallyHeader()
            TallyRow(total, bold = true)
            val computer = tallies.filter { it.isComputer }
            val players = tallies.filter { !it.isComputer }
            if (computer.isNotEmpty()) {
                Section("Against the computer")
                computer.forEach { TallyRow(it) }
            }
            if (players.isNotEmpty()) {
                Section("Against players")
                players.forEach { TallyRow(it) }
            }
            OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.padding(top = 12.dp)) { Text("Reset record") }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset your record?") },
            text = { Text("All wins, losses and draws are cleared. Saved games stay.") },
            confirmButton = { TextButton(onClick = { onReset(); confirmReset = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(title, style = MaterialTheme.typography.titleSmall)
}

private val COLUMN = 64.dp

@Composable
private fun TallyHeader() {
    Row(Modifier.fillMaxWidth()) {
        Text("", Modifier.weight(1f))
        for (h in listOf("Won", "Lost", "Drawn")) {
            Text(h, Modifier.width(COLUMN), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun TallyRow(t: Tally, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(t.name, Modifier.weight(1f), fontWeight = weight, maxLines = 1)
        for (n in listOf(t.wins, t.losses, t.draws)) {
            Text("$n", Modifier.width(COLUMN), textAlign = TextAlign.End, fontWeight = weight)
        }
    }
}
