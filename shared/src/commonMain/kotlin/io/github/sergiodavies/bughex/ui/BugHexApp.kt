// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.SavedGame
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.game.Stoppable
import io.github.sergiodavies.bughex.game.Transport
import io.github.sergiodavies.bughex.net.LanPeer

/** Which join screen is open (hosting is shown from the controller's network state). */
private enum class JoinKind { None, Wifi, Bluetooth }

/**
 * The whole app: home, lobby and game screens, shared by Android and the desktop.
 *
 * @param discover starts looking for games on the local network.
 * @param beforeBluetooth runs before hosting or joining over Bluetooth (Android asks for
 *   permissions and for Bluetooth to be switched on), then calls `proceed`.
 */
@Composable
fun BugHexApp(
    game: GameController,
    discover: ((List<LanPeer>) -> Unit) -> Stoppable,
    beforeBluetooth: (proceed: () -> Unit) -> Unit = { it() },
    bluetoothJoinLobby: @Composable (net: NetState?, onJoin: (address: String, name: String) -> Unit, onCancel: () -> Unit) -> Unit = { _, _, _ -> },
    bluetoothHostExtras: @Composable () -> Unit = {},
) {
    val screen by game.screen.collectAsState()
    val ui by game.ui.collectAsState()
    val net by game.net.collectAsState()
    val savedGames by game.savedGames.collectAsState()
    val extremeSeconds by game.extremeSeconds.collectAsState()
    val tallies by game.tallies.collectAsState()
    val deviceName by game.deviceName.collectAsState()
    val deviceId by game.deviceIdFlow.collectAsState()
    val knownHosts by game.knownHosts.collectAsState()
    val recentHosts by game.recentHosts.collectAsState()
    var join by rememberSaveable { mutableStateOf(JoinKind.None) }

    fun proceed(req: StartRequest) {
        when (req) {
            is StartRequest.Host -> {
                if (req.transport == Transport.Wifi) game.hostWifi(req.expansions, req.color) else game.hostBluetooth(req.expansions, req.color)
                join = JoinKind.None
                game.openLobby()
            }
            is StartRequest.Join -> {
                game.leaveNetworkGame()
                join = if (req.transport == Transport.Wifi) JoinKind.Wifi else JoinKind.Bluetooth
                game.openLobby()
            }
            else -> {}
        }
    }

    fun start(req: StartRequest) {
        when (req) {
            is StartRequest.VsAi -> game.startVsAi(req.expansions, req.humanColor, req.level, req.seconds)
            is StartRequest.PassAndPlay -> game.startPassAndPlay(req.expansions)
            is StartRequest.Host, is StartRequest.Join -> {
                val bt = (req is StartRequest.Host && req.transport == Transport.Bluetooth) ||
                    (req is StartRequest.Join && req.transport == Transport.Bluetooth)
                if (bt) beforeBluetooth { proceed(req) } else proceed(req)
            }
        }
    }

    /** Resumes a saved game; Bluetooth network games first go through the platform's checks. */
    fun resume(g: SavedGame) {
        val go = {
            join = when {
                g.mode != GameMode.Network || g.isHost -> JoinKind.None
                g.transport == Transport.Bluetooth -> JoinKind.Bluetooth
                else -> JoinKind.Wifi
            }
            game.resume(g.id)
            Unit
        }
        if (g.mode == GameMode.Network && g.transport == Transport.Bluetooth) beforeBluetooth(go) else go()
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            latestGame = savedGames.firstOrNull(),
            savedCount = savedGames.size,
            onContinue = { savedGames.firstOrNull()?.let(::resume) },
            onSavedGames = { game.openSavedGames() },
            onStart = ::start,
            deviceName = deviceName,
            onRename = game::setDeviceName,
            deviceId = deviceId,
            onSetDeviceId = { id -> if (id == null) { game.newDeviceId(); true } else game.setDeviceId(id) },
            extremeSeconds = extremeSeconds,
            onRecord = { game.openRecord() },
        )

        Screen.Record -> RecordScreen(tallies, onReset = game::resetRecord, onBack = { game.goHome() })

        Screen.SavedGames -> SavedGamesScreen(
            games = savedGames,
            onResume = ::resume,
            onDelete = { game.deleteSaved(it.id) },
            onBack = { game.goHome() },
        )

        Screen.Lobby -> {
            val leave = { game.leaveNetworkGame(); join = JoinKind.None; game.goHome() }
            PlatformBackHandler { leave() }
            val n = net
            when {
                join == JoinKind.Wifi -> JoinWifiLobby(
                    n, discover, onJoin = { addresses, p -> game.joinWifi(addresses, p) }, onCancel = leave,
                    savedGames = savedGames.filter { it.mode == GameMode.Network && !it.isHost }.associateBy { it.id },
                    knownHosts = knownHosts,
                    recentHosts = recentHosts,
                    onJoinHost = game::joinHost,
                    onSaveHost = game::saveKnownHost,
                    onRemoveHost = game::removeKnownHost,
                    onForgetRecent = game::forgetRecentHost,
                    onMoveHost = game::moveKnownHost,
                )
                join == JoinKind.Bluetooth -> bluetoothJoinLobby(n, { a, name -> game.joinBluetooth(a, name) }, leave)
                n != null && n.isHost -> HostLobby(n, onCancel = leave, onRetry = { game.reconnect() }, bluetoothExtras = bluetoothHostExtras)
                else -> LaunchedEffect(Unit) { game.goHome() }
            }
        }

        Screen.Game -> {
            GameScreen(
                ui = ui,
                net = net,
                actions = GameActions(
                    onHex = game::onHexTapped,
                    onHandPiece = game::onHandPieceTapped,
                    onPass = game::pass,
                    onUndo = game::undo,
                    onHint = game::hint,
                    onResign = game::resign,
                    onHome = {
                        join = JoinKind.None
                        game.leaveNetworkGame() // a game between two devices ends when this one leaves it
                        game.goHome()
                    },
                    onRematch = game::rematch,
                    onReconnect = game::reconnect,
                    onMessageShown = game::consumeMessage,
                    onMoveNow = game::moveNow,
                    onConfirm = game::confirmMove,
                    onTakeBack = game::takeBackMove,
                    onAnswerUndo = game::answerUndo,
                    onAskAssist = game::askAssist,
                    onAnswerAssist = game::answerAssist,
                    onSendChat = game::sendChat,
                    onChatRead = game::chatRead,
                    onShowAdvantage = game::setShowAdvantage,
                ),
            )
        }
    }
}
