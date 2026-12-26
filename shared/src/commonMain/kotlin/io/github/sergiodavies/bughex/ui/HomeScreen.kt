// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import io.github.sergiodavies.bughex.game.GameController
import androidx.compose.runtime.remember
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.engine.PlayerColor
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.Expansions
import io.github.sergiodavies.bughex.game.SavedGame
import io.github.sergiodavies.bughex.game.HostColorChoice
import io.github.sergiodavies.bughex.game.Transport
import kotlin.random.Random

enum class HomeMode { VsAi, PassAndPlay, TwoPhones }

/** What the home screen asks for when a game is started. */
sealed class StartRequest {
    /** [seconds]: thinking time a move at [AiLevel.Extreme]. */
    data class VsAi(val expansions: Expansions, val humanColor: Int, val level: AiLevel, val seconds: Int = AiLevel.DEFAULT_SECONDS) : StartRequest()
    data class PassAndPlay(val expansions: Expansions) : StartRequest()
    data class Host(val transport: Transport, val expansions: Expansions, val color: HostColorChoice) : StartRequest()
    data class Join(val transport: Transport) : StartRequest()
}

@Composable
fun HomeScreen(
    latestGame: SavedGame?,
    savedCount: Int,
    onContinue: () -> Unit,
    onSavedGames: () -> Unit,
    onStart: (StartRequest) -> Unit,
    deviceName: String = "",
    onRename: (String) -> Unit = {},
    deviceId: String = "",
    /** Sets the installation id (debugging); null asks for a new random one. Returns false if invalid. */
    onSetDeviceId: (String?) -> Boolean = { true },
    /** The last time chosen for the Extreme level. */
    extremeSeconds: Int = AiLevel.DEFAULT_SECONDS,
    onRecord: () -> Unit = {},
) {
    var renaming by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(HomeMode.VsAi) }
    var mosquito by rememberSaveable { mutableStateOf(true) }
    var ladybug by rememberSaveable { mutableStateOf(true) }
    var pillbug by rememberSaveable { mutableStateOf(true) }
    var colorChoice by rememberSaveable { mutableStateOf(HostColorChoice.White) }
    var level by rememberSaveable { mutableStateOf(AiLevel.Medium) }
    var secondsText by rememberSaveable(extremeSeconds) { mutableStateOf(extremeSeconds.toString()) }
    var transport by rememberSaveable { mutableStateOf(Transport.Wifi) }
    var showAbout by rememberSaveable { mutableStateOf(false) }

    val expansions = Expansions(mosquito, ladybug, pillbug)
    val info = LocalAppInfo.current
    val w = info.words
    if (!info.bluetooth) transport = Transport.Wifi

    Column(
        Modifier
            .fillMaxSize()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 640.dp)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(56.dp)) {
                val r = size.minDimension / 3.4f
                drawPiece(PieceName.wQ, Offset(r * 1.1f, size.height / 2f - r * 0.45f), r)
                drawPiece(PieceName.bA1, Offset(r * 2.6f, size.height / 2f + r * 0.42f), r)
            }
            Spacer(Modifier.size(12.dp))
            Column {
                Text("BugHex", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Hexagonal bug strategy game for two", style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (latestGame != null) {
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                Text(continueLabel(latestGame, LocalAppInfo.current.words), maxLines = 2)
            }
            OutlinedButton(onClick = onSavedGames, modifier = Modifier.fillMaxWidth()) {
                Text(if (savedCount == 1) "Saved games (1)" else "Saved games ($savedCount)")
            }
        }

        Text("New game", style = MaterialTheme.typography.titleLarge)

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf(HomeMode.VsAi to "vs Computer", HomeMode.PassAndPlay to w.sameDeviceTab, HomeMode.TwoPhones to w.networkTab)
            options.forEachIndexed { i, (m, label) ->
                SegmentedButton(selected = mode == m, onClick = { mode = m }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
            }
        }

        Text("Expansion pieces", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mosquito, { mosquito = !mosquito }, label = { Text("Mosquito") }, leadingIcon = { BugIcon(BugType.Mosquito) })
            FilterChip(ladybug, { ladybug = !ladybug }, label = { Text("Ladybug") }, leadingIcon = { BugIcon(BugType.Ladybug) })
            FilterChip(pillbug, { pillbug = !pillbug }, label = { Text("Pillbug") }, leadingIcon = { BugIcon(BugType.Pillbug) })
        }

        when (mode) {
            HomeMode.VsAi -> {
                Text("You play", style = MaterialTheme.typography.titleSmall)
                ColorChoiceRow(colorChoice) { colorChoice = it }
                Text("Computer strength", style = MaterialTheme.typography.titleSmall)
                // Chips rather than a segmented row: five levels don't fit across a phone
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiLevel.entries.forEach { l ->
                        FilterChip(selected = level == l, onClick = { level = l }, label = { Text(l.label) })
                    }
                }
                Text(
                    when (level) {
                        AiLevel.Easy -> "Looks one move ahead."
                        AiLevel.Medium -> "Looks two moves ahead."
                        AiLevel.Hard -> "Thinks for about 2 seconds a move."
                        AiLevel.Expert -> "Thinks for about 8 seconds a move."
                        AiLevel.Master -> "BugHex's own, stronger search: about 8 seconds a move, and it sees much more around the queens."
                        AiLevel.Extreme -> "The stronger search, for as long as you choose. While it thinks, you can tell it to move now."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                val seconds = secondsText.trim().toIntOrNull()?.takeIf { it in AiLevel.MIN_SECONDS..AiLevel.MAX_SECONDS }
                if (level == AiLevel.Extreme) {
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { t -> secondsText = t.filter { it.isDigit() }.take(4) },
                        label = { Text("Seconds a move") },
                        supportingText = {
                            Text(
                                if (seconds != null) secondsText(seconds) + " a move"
                                else "From ${AiLevel.MIN_SECONDS} to ${AiLevel.MAX_SECONDS} (one hour)",
                            )
                        },
                        isError = seconds == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(onClick = {
                    val human = when (colorChoice) {
                        HostColorChoice.White -> PlayerColor.White
                        HostColorChoice.Black -> PlayerColor.Black
                        HostColorChoice.Random -> if (Random.nextBoolean()) PlayerColor.White else PlayerColor.Black
                    }
                    onStart(StartRequest.VsAi(expansions, human, level, seconds ?: extremeSeconds))
                }, enabled = level != AiLevel.Extreme || seconds != null, modifier = Modifier.fillMaxWidth()) { Text("Start") }
            }
            HomeMode.PassAndPlay -> {
                Text("Two players take turns on ${w.thisDevice}.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { onStart(StartRequest.PassAndPlay(expansions)) }, modifier = Modifier.fillMaxWidth()) { Text("Start") }
            }
            HomeMode.TwoPhones -> {
                if (info.bluetooth) {
                    Text("Connect through", style = MaterialTheme.typography.titleSmall)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(transport == Transport.Wifi, { transport = Transport.Wifi }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(w.lanName) }
                        SegmentedButton(transport == Transport.Bluetooth, { transport = Transport.Bluetooth }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Bluetooth") }
                    }
                }
                Text(
                    if (transport == Transport.Wifi) "Both ${w.devices} on the same network. No internet or account needed."
                    else "Works anywhere, without a network. Keep the ${w.devices} within a few metres.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("One ${w.devices.removeSuffix("s")} hosts and picks the pieces; the other joins.", style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Other players see ${w.thisDevice} as “$deviceName”",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { renaming = true }) { Text("Change") }
                }
                Text("Host plays", style = MaterialTheme.typography.titleSmall)
                ColorChoiceRow(colorChoice) { colorChoice = it }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onStart(StartRequest.Host(transport, expansions, colorChoice)) }, modifier = Modifier.weight(1f)) { Text("Host a game") }
                    OutlinedButton(onClick = { onStart(StartRequest.Join(transport)) }, modifier = Modifier.weight(1f)) { Text("Join a game") }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row {
            TextButton(onClick = onRecord) { Text("Your record") }
            TextButton(onClick = { showAbout = true }) { Text("About and licences") }
        }
    }

    if (showAbout) AboutDialog { showAbout = false }
    if (renaming) RenameDialog(deviceName, deviceId, onDone = { renaming = false }, onRename = onRename, onSetDeviceId = onSetDeviceId)
}

/** Choosing the name other devices see for this one. */
@Composable
private fun RenameDialog(
    current: String,
    deviceId: String,
    onDone: () -> Unit,
    onRename: (String) -> Unit,
    onSetDeviceId: (String?) -> Boolean,
) {
    var text by remember { mutableStateOf(current) }
    var advanced by remember { mutableStateOf(false) }
    var idText by remember(deviceId) { mutableStateOf(deviceId) }
    val idValid = GameController.DEVICE_ID_PATTERN.matches(idText.trim())
    val w = LocalAppInfo.current.words
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Name of ${w.thisDevice}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Shown to other players when you host a game, and in their saved games. Leave it empty to use the default.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.replace("\n", "").take(GameController.MAX_NAME_LENGTH) },
                    singleLine = true,
                    label = { Text("Name") },
                )
                if (w == io.github.sergiodavies.bughex.game.DeviceWords.Phone) {
                    Text("Over Bluetooth, phones looking for games see the phone's own Bluetooth name.", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced") }
                if (advanced) {
                    Text(
                        "Installation id: made at random when the app was first started, so other devices recognise this one. " +
                            "Change it only for debugging: devices that saved games with this one will then find it only at its last address.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = idText,
                        onValueChange = { idText = it.take(32) },
                        singleLine = true,
                        label = { Text("Installation id") },
                        isError = !idValid,
                        supportingText = { if (!idValid) Text("Letters, digits, - and _ only (1 to 32)") },
                    )
                    TextButton(onClick = { onSetDeviceId(null); onDone() }) { Text("New random id") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = idValid,
                onClick = {
                    onRename(text)
                    if (idText.trim() != deviceId) onSetDeviceId(idText.trim())
                    onDone()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun ColorChoiceRow(choice: HostColorChoice, onChoice: (HostColorChoice) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        HostColorChoice.entries.forEachIndexed { i, c ->
            SegmentedButton(choice == c, { onChoice(c) }, SegmentedButtonDefaults.itemShape(i, HostColorChoice.entries.size)) { Text(c.name) }
        }
    }
}

@Composable
fun BugIcon(bugType: Int) {
    Canvas(Modifier.size(18.dp)) { drawBug(bugType, center, size.minDimension / 2.1f) }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val info = LocalAppInfo.current
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("About BugHex") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Version ${info.version}")
                Text("Free and open source. No ads, no purchases, no accounts, no data collection. Games between two ${info.words.devices} connect them directly, with no server.")
                Text(info.portDescription)
                TextButton(onClick = { uriHandler.openUri(REPO_URL) }) { Text("Source code: $REPO_URL") }
                Text("Licence", fontWeight = FontWeight.Bold)
                Text("BugHex is Copyright (c) 2026 Sergio Davies. It is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.")
                Text("This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { uriHandler.openUri("https://www.gnu.org/licenses/gpl-3.0.html") }) { Text("Read the GNU GPL") }
                Text("Hive is a trademark of Gen42 Games. BugHex is not affiliated with or endorsed by Gen42 Games, or by Jon Thysell or the Mzinga project.")
                Text("Third-party licences", fontWeight = FontWeight.Bold)
                Text("Mzinga (rules engine, AI and its trained weights):", style = MaterialTheme.typography.labelLarge)
                Text(MZINGA_LICENSE, style = MaterialTheme.typography.bodySmall)
                Text(".NET runtime (sorting routines used by the AI):", style = MaterialTheme.typography.labelLarge)
                Text(DOTNET_LICENSE, style = MaterialTheme.typography.bodySmall)
                for ((name, licence) in info.extraLicences) {
                    Text(name, style = MaterialTheme.typography.labelLarge)
                    Text(licence, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}

private const val REPO_URL = "https://github.com/sergiodavies/BugHex"

private const val MZINGA_LICENSE = """MIT License

Copyright (c) 2015-2025 Jon Thysell

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

private const val DOTNET_LICENSE = """The MIT License (MIT)

Copyright (c) .NET Foundation and Contributors

All rights reserved.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""
