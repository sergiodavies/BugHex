// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sergiodavies.bughex.game.GameViewModel
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.game.Transport
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.ui.BugHexTheme
import io.github.sergiodavies.bughex.ui.GameActions
import io.github.sergiodavies.bughex.ui.GameScreen
import io.github.sergiodavies.bughex.ui.HomeScreen
import io.github.sergiodavies.bughex.ui.HostLobby
import io.github.sergiodavies.bughex.ui.JoinBluetoothLobby
import io.github.sergiodavies.bughex.ui.JoinWifiLobby
import io.github.sergiodavies.bughex.ui.StartRequest

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BugHexTheme {
                Surface { App(vm) }
            }
        }
    }
}

/** Which join screen is open (hosting is shown from the view model's network state). */
private enum class JoinKind { None, Wifi, Bluetooth }

@Composable
private fun App(vm: GameViewModel) {
    val context = LocalContext.current
    val screen by vm.screen.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val net by vm.net.collectAsStateWithLifecycle()
    var join by rememberSaveable { mutableStateOf(JoinKind.None) }

    // Bluetooth needs runtime permissions and the adapter switched on before hosting or joining.
    var pendingBluetooth by remember { mutableStateOf<StartRequest?>(null) }

    fun proceed(req: StartRequest) {
        when (req) {
            is StartRequest.Host -> {
                if (req.transport == Transport.Wifi) vm.hostWifi(req.expansions, req.color) else vm.hostBluetooth(req.expansions, req.color)
                join = JoinKind.None
                vm.openLobby()
            }
            is StartRequest.Join -> {
                vm.leaveNetworkGame()
                join = if (req.transport == Transport.Wifi) JoinKind.Wifi else JoinKind.Bluetooth
                vm.openLobby()
            }
            else -> {}
        }
    }

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val req = pendingBluetooth
        pendingBluetooth = null
        if (req != null && BluetoothGame.adapter(context)?.isEnabled == true) proceed(req)
        else Toast.makeText(context, "Bluetooth is needed for this.", Toast.LENGTH_LONG).show()
    }

    fun afterPermissions(req: StartRequest) {
        val adapter = BluetoothGame.adapter(context)
        when {
            adapter == null -> Toast.makeText(context, "This phone has no Bluetooth.", Toast.LENGTH_LONG).show()
            !adapter.isEnabled -> {
                pendingBluetooth = req
                enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
            else -> proceed(req)
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val req = pendingBluetooth
        if (req != null && result.values.all { it }) {
            afterPermissions(req)
        } else {
            pendingBluetooth = null
            Toast.makeText(context, "Bluetooth games need the Nearby devices permission.", Toast.LENGTH_LONG).show()
        }
    }

    fun start(req: StartRequest) {
        when (req) {
            is StartRequest.VsAi -> vm.startVsAi(req.expansions, req.humanColor, req.level)
            is StartRequest.PassAndPlay -> vm.startPassAndPlay(req.expansions)
            is StartRequest.Host, is StartRequest.Join -> {
                val bt = (req is StartRequest.Host && req.transport == Transport.Bluetooth) ||
                    (req is StartRequest.Join && req.transport == Transport.Bluetooth)
                if (!bt) {
                    proceed(req)
                } else if (!BluetoothGame.hasPermissions(context)) {
                    pendingBluetooth = req
                    permissions.launch(BluetoothGame.requiredPermissions())
                } else {
                    afterPermissions(req)
                }
            }
        }
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            hasSavedGame = vm.hasSavedGame,
            onContinue = { vm.resumeSavedGame() },
            onStart = ::start,
        )

        Screen.Lobby -> {
            val leave = { vm.leaveNetworkGame(); join = JoinKind.None; vm.goHome() }
            BackHandler { leave() }
            val n = net
            when {
                join == JoinKind.Wifi -> JoinWifiLobby(n, onJoin = { h, p -> vm.joinWifi(h, p) }, onCancel = leave)
                join == JoinKind.Bluetooth -> JoinBluetoothLobby(n, onJoin = { a, name -> vm.joinBluetooth(a, name) }, onCancel = leave)
                n != null && n.isHost -> HostLobby(n, onCancel = leave, onRetry = { vm.reconnect() })
                else -> LaunchedEffect(Unit) { vm.goHome() }
            }
        }

        Screen.Game -> {
            GameScreen(
                ui = ui,
                net = net,
                actions = GameActions(
                    onHex = vm::onHexTapped,
                    onHandPiece = vm::onHandPieceTapped,
                    onPass = vm::pass,
                    onUndo = vm::undo,
                    onHint = vm::hint,
                    onResign = vm::resign,
                    onHome = {
                        join = JoinKind.None
                        vm.leaveNetworkGame() // a two-phone game ends when this phone leaves it
                        vm.goHome()
                    },
                    onRematch = vm::rematch,
                    onReconnect = vm::reconnect,
                    onMessageShown = vm::consumeMessage,
                ),
            )
        }
    }
}
