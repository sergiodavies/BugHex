// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.sergiodavies.bughex.game.GameViewModel
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.ui.BugHexApp
import io.github.sergiodavies.bughex.ui.BugHexTheme
import io.github.sergiodavies.bughex.ui.JoinBluetoothLobby
import io.github.sergiodavies.bughex.ui.LocalAppInfo
import io.github.sergiodavies.bughex.ui.MakeVisibleButton

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalAppInfo provides LocalAppInfo.current.copy(version = BuildConfig.VERSION_NAME)) {
                BugHexTheme {
                    Surface { App(vm) }
                }
            }
        }
    }
}

@Composable
private fun App(vm: GameViewModel) {
    val context = LocalContext.current

    // Bluetooth needs runtime permissions and the adapter switched on before hosting or joining.
    var pendingBluetooth by remember { mutableStateOf<(() -> Unit)?>(null) }

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val proceed = pendingBluetooth
        pendingBluetooth = null
        if (proceed != null && BluetoothGame.adapter(context)?.isEnabled == true) proceed()
        else Toast.makeText(context, "Bluetooth is needed for this.", Toast.LENGTH_LONG).show()
    }

    fun afterPermissions(proceed: () -> Unit) {
        val adapter = BluetoothGame.adapter(context)
        when {
            adapter == null -> Toast.makeText(context, "This phone has no Bluetooth.", Toast.LENGTH_LONG).show()
            !adapter.isEnabled -> {
                pendingBluetooth = proceed
                enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
            else -> proceed()
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val proceed = pendingBluetooth
        if (proceed != null && result.values.all { it }) {
            afterPermissions(proceed)
        } else {
            pendingBluetooth = null
            Toast.makeText(context, "Bluetooth games need the Nearby devices permission.", Toast.LENGTH_LONG).show()
        }
    }

    BugHexApp(
        game = vm.game,
        discover = vm.platform::discoverLan,
        beforeBluetooth = { proceed ->
            if (!BluetoothGame.hasPermissions(context)) {
                pendingBluetooth = proceed
                permissions.launch(BluetoothGame.requiredPermissions())
            } else {
                afterPermissions(proceed)
            }
        },
        bluetoothJoinLobby = { net, onJoin, onCancel -> JoinBluetoothLobby(net, onJoin, onCancel) },
        bluetoothHostExtras = { MakeVisibleButton() },
    )
}
