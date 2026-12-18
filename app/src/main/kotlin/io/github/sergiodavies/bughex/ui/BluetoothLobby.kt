// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.net.BtPeer

/** Hosting over Bluetooth: lets phones that were never paired find this one. */
@Composable
fun MakeVisibleButton() {
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    Text("If the phones have never been paired, make this phone visible so the other one can find it:")
    OutlinedButton(onClick = {
        discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300))
    }) { Text("Make this phone visible for 5 minutes") }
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
