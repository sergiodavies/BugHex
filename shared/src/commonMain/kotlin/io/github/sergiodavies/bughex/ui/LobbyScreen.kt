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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.Transport
import io.github.sergiodavies.bughex.game.Stoppable
import io.github.sergiodavies.bughex.net.DEFAULT_PORT
import io.github.sergiodavies.bughex.net.LanAddresses
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.game.SavedGame

/**
 * Hosting: shows how the other device can join, until it does.
 * [bluetoothExtras] adds platform controls for Bluetooth hosting (making the phone visible).
 */
@Composable
fun HostLobby(net: NetState, onCancel: () -> Unit, onRetry: () -> Unit, bluetoothExtras: @Composable () -> Unit = {}) {
    val w = LocalAppInfo.current.words
    LobbyColumn {
        Text("Hosting a game", style = MaterialTheme.typography.headlineSmall)
        if (net.status == NetState.Status.Waiting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.size(12.dp))
                Text("Waiting for ${w.otherDevice}…")
            }
        }
        if (net.transport == Transport.Wifi) {
            Text("On the other device choose Two devices → Join a game (on a phone, pick Wi-Fi first). This game should appear in its list.")
            if (net.hostAddresses.isNotEmpty()) {
                Text("If it doesn't, join by address:", fontWeight = FontWeight.Bold)
                // The address on this device's main network first; the others may suit a device
                // on another subnet or a VPN, so they stay listed.
                Text("${net.hostAddresses.first()}   port ${net.port}", style = MaterialTheme.typography.titleMedium)
                if (net.hostAddresses.size > 1) {
                    Text("Other addresses of ${w.thisDevice} (use one on the same network as ${w.otherDevice}):", style = MaterialTheme.typography.bodySmall)
                    for (a in net.hostAddresses.drop(1)) Text("$a   port ${net.port}", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text("${w.thisDevice.replaceFirstChar { it.uppercase() }} doesn't seem to be on a network.", color = MaterialTheme.colorScheme.error)
            }
        } else {
            Text("On the other phone choose Two devices → Bluetooth → Join a game, and pick “${net.hostAddresses.firstOrNull() ?: "this phone"}”.")
            bluetoothExtras()
        }
        net.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry) { Text("Try again") }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

/**
 * Joining over the local network: games found by [discover], or an address typed by hand.
 * [discover] starts looking and reports what it finds (on any thread).
 */
@Composable
fun JoinWifiLobby(
    net: NetState?,
    discover: ((List<LanPeer>) -> Unit) -> Stoppable,
    onJoin: (addresses: List<String>, port: Int) -> Unit,
    onCancel: () -> Unit,
    /** This device's saved network games it joined, by game id: a host offering one is marked. */
    savedGames: Map<String, SavedGame> = emptyMap(),
) {
    val w = LocalAppInfo.current.words
    var peers by remember { mutableStateOf<List<LanPeer>>(emptyList()) }
    var address by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(DEFAULT_PORT.toString()) }

    DisposableEffect(Unit) {
        val discovery = discover { found -> peers = found }
        onDispose { discovery.stop() }
    }

    LobbyColumn {
        Text("Join a game on the ${if (w.lanName == "Wi-Fi") "Wi-Fi" else "network"}", style = MaterialTheme.typography.headlineSmall)
        ConnectionStatus(net)
        Text("Games on this network", style = MaterialTheme.typography.titleMedium)
        if (peers.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.size(12.dp))
                Text("Looking… (start hosting on ${w.otherDevice})")
            }
        }
        val subnets = remember { LanAddresses.localSubnets() }
        for (p in peers) {
            val ranked = LanAddresses.rankForJoining(p.addresses, subnets)
            val saved = p.gameId?.let(savedGames::get)
            val title = if (saved != null) "${p.name} · your saved game (${saved.turn} moves)" else p.name
            if (ranked.size == 1) {
                PeerRow(title, "${ranked.first()}:${p.port}") { onJoin(ranked, p.port) }
            } else {
                // Several addresses: joining the game tries the recommended one first, then the
                // others; or the player picks one (they may know which network works).
                PeerRow(title, "Tap to join through ${ranked.first()} (recommended), or pick an address:") { onJoin(ranked, p.port) }
                for ((i, a) in ranked.withIndex()) {
                    val onThisNetwork = LanAddresses.isOnSubnet(a, subnets)
                    val note = when {
                        i == 0 && onThisNetwork -> "recommended: on the same network as ${w.thisDevice}"
                        i == 0 -> "recommended: the host's main address"
                        onThisNetwork -> "on the same network as ${w.thisDevice}"
                        else -> "on another network"
                    }
                    AddressRow(a, p.port, note) { onJoin(listOf(a), p.port) }
                }
            }
        }
        HorizontalDivider()
        Text("Or join by address", style = MaterialTheme.typography.titleMedium)
        Text("The host shows its address. This also works over a VPN.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(address, { address = it.trim() }, label = { Text("Address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { onJoin(listOf(address), port.toIntOrNull() ?: DEFAULT_PORT) },
            enabled = address.isNotEmpty() && (port.toIntOrNull() ?: 0) in 1..65535,
        ) { Text("Connect") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
fun ConnectionStatus(net: NetState?) {
    when {
        net == null -> {}
        net.status == NetState.Status.Connecting -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp))
            Spacer(Modifier.size(12.dp))
            Text(net.note ?: "Connecting to ${net.peerName ?: net.lastAddress ?: "host"}…")
        }
        net.status == NetState.Status.Connected -> Text("Connected. Waiting for the host to start the game…")
        net.error != null -> Text(net.error, color = MaterialTheme.colorScheme.error)
    }
}

/** One of a host's addresses, indented under the game, to join through that address only. */
@Composable
private fun AddressRow(address: String, port: Int, note: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$address:$port", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(min = 170.dp))
        Spacer(Modifier.size(12.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PeerRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun LobbyColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 640.dp)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}
