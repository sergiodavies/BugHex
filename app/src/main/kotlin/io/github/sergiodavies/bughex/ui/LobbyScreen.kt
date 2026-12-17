// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.Transport
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.net.BtPeer
import io.github.sergiodavies.bughex.net.DEFAULT_PORT
import io.github.sergiodavies.bughex.net.LanDiscovery
import io.github.sergiodavies.bughex.net.LanPeer

/** Hosting: shows how the other phone can join, until it does. */
@Composable
fun HostLobby(net: NetState, onCancel: () -> Unit, onRetry: () -> Unit) {
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    LobbyColumn {
        Text("Hosting a game", style = MaterialTheme.typography.headlineSmall)
        if (net.status == NetState.Status.Waiting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.size(12.dp))
                Text("Waiting for the other phone…")
            }
        }
        if (net.transport == Transport.Wifi) {
            Text("On the other phone choose Two phones → Wi-Fi → Join a game. This game should appear in its list.")
            if (net.hostAddresses.isNotEmpty()) {
                Text("If it doesn't, join by address:", fontWeight = FontWeight.Bold)
                for (a in net.hostAddresses) Text("$a   port ${net.port}", style = MaterialTheme.typography.titleMedium)
            } else {
                Text("This phone doesn't seem to be on a network.", color = MaterialTheme.colorScheme.error)
            }
        } else {
            Text("On the other phone choose Two phones → Bluetooth → Join a game, and pick “${net.hostAddresses.firstOrNull() ?: "this phone"}”.")
            Text("If the phones have never been paired, make this phone visible so the other one can find it:")
            OutlinedButton(onClick = {
                discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300))
            }) { Text("Make this phone visible for 5 minutes") }
        }
        net.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry) { Text("Try again") }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

/** Joining over Wi-Fi: games found on the network, or an address typed by hand. */
@Composable
fun JoinWifiLobby(net: NetState?, onJoin: (String, Int) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var peers by remember { mutableStateOf<List<LanPeer>>(emptyList()) }
    var address by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(DEFAULT_PORT.toString()) }

    DisposableEffect(Unit) {
        val discovery = LanDiscovery(context) { found -> peers = found }
        discovery.start()
        onDispose { discovery.stop() }
    }

    LobbyColumn {
        Text("Join a game on Wi-Fi", style = MaterialTheme.typography.headlineSmall)
        ConnectionStatus(net)
        Text("Games on this network", style = MaterialTheme.typography.titleMedium)
        if (peers.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.size(12.dp))
                Text("Looking… (start hosting on the other phone)")
            }
        }
        for (p in peers) {
            PeerRow(p.name, "${p.host}:${p.port}") { onJoin(p.host, p.port) }
        }
        HorizontalDivider()
        Text("Or join by address", style = MaterialTheme.typography.titleMedium)
        Text("The host phone shows its address. This also works over a VPN.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(address, { address = it.trim() }, label = { Text("Address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { onJoin(address, port.toIntOrNull() ?: DEFAULT_PORT) },
            enabled = address.isNotEmpty() && (port.toIntOrNull() ?: 0) in 1..65535,
        ) { Text("Connect") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

/** Joining over Bluetooth: paired phones, plus a scan for nearby ones. */
@Composable
fun JoinBluetoothLobby(net: NetState?, onJoin: (address: String, name: String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var paired by remember { mutableStateOf(BluetoothGame.pairedDevices(context)) }
    var nearby by remember { mutableStateOf<List<BtPeer>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanner by remember { mutableStateOf<BluetoothGame.Scanner?>(null) }

    DisposableEffect(Unit) {
        onDispose { scanner?.stop() }
    }

    LobbyColumn {
        Text("Join a game over Bluetooth", style = MaterialTheme.typography.headlineSmall)
        ConnectionStatus(net)
        Text("Start hosting on the other phone first, then pick it here.")
        Text("Paired phones", style = MaterialTheme.typography.titleMedium)
        if (paired.isEmpty()) Text("None. Scan for the other phone below (make it visible from its host screen).", style = MaterialTheme.typography.bodySmall)
        for (p in paired) PeerRow(p.name, p.address) { scanner?.stop(); onJoin(p.address, p.name) }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nearby phones", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (scanning) CircularProgressIndicator(Modifier.size(20.dp))
        }
        for (p in nearby.filter { n -> paired.none { it.address == n.address } }) {
            PeerRow(p.name, p.address) { scanner?.stop(); onJoin(p.address, p.name) }
        }
        OutlinedButton(enabled = !scanning, onClick = {
            scanner?.stop()
            nearby = emptyList()
            scanning = true
            scanner = BluetoothGame.Scanner(context, onPeers = { nearby = it }, onFinished = {
                scanning = false
                paired = BluetoothGame.pairedDevices(context)
            }).also { it.start() }
        }) { Text(if (scanning) "Scanning…" else "Scan for nearby phones") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
private fun ConnectionStatus(net: NetState?) {
    when {
        net == null -> {}
        net.status == NetState.Status.Connecting -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp))
            Spacer(Modifier.size(12.dp))
            Text("Connecting to ${net.peerName ?: net.lastAddress ?: "host"}…")
        }
        net.status == NetState.Status.Connected -> Text("Connected. Waiting for the host to start the game…")
        net.error != null -> Text(net.error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun PeerRow(title: String, subtitle: String, onClick: () -> Unit) {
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
private fun LobbyColumn(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}
