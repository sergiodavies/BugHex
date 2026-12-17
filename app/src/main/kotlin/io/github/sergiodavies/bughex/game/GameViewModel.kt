// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.GameType
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.PlayerColor
import io.github.sergiodavies.bughex.engine.ai.CancellationToken
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import io.github.sergiodavies.bughex.engine.ai.GameAI
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.net.LanDiscovery
import io.github.sergiodavies.bughex.net.LanHost
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class Screen { Home, Lobby, Game }

enum class Transport { Wifi, Bluetooth }

enum class HostColorChoice { White, Black, Random }

/** How this phone takes part in a two-phone game. */
data class NetState(
    val transport: Transport,
    val isHost: Boolean,
    val status: Status,
    val peerName: String? = null,
    /** For a Wi-Fi host: addresses and port to show the other player. */
    val hostAddresses: List<String> = emptyList(),
    val port: Int = 0,
    /** For reconnecting as a guest. */
    val lastAddress: String? = null,
    val lastPort: Int = 0,
    val error: String? = null,
) {
    enum class Status { Waiting, Connecting, Connected, Disconnected }
}

data class GameUi(
    val snapshot: BoardSnapshot,
    val mode: GameMode,
    /** Colors this phone may move. */
    val localColors: Set<Int>,
    val aiLevel: AiLevel = AiLevel.Medium,
    val aiThinking: Boolean = false,
    val aiDepth: Int = 0,
    val selected: Int? = null,
    val targets: List<Move> = emptyList(),
    val hint: Move? = null,
    val resignedColor: Int? = null,
    val message: String? = null,
) {
    val isLocalTurn: Boolean get() = snapshot.currentColor in localColors && !snapshot.gameOver && resignedColor == null
    val canUndo: Boolean
        get() = when (mode) {
            GameMode.Network -> false
            // Something to take back only once the human has moved (White moves at turn 0, Black at turn 1)
            GameMode.VsAi -> resignedColor == null && snapshot.currentTurn > localColors.first()
            GameMode.PassAndPlay -> resignedColor == null && snapshot.currentTurn > 0
        }
}

class GameViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("bughex", Context.MODE_PRIVATE)

    private val engineConfig: EngineConfig by lazy { EngineConfig.loadDefault() }

    private var board = Board(GameType.BaseMLP)
    private var ai: GameAI? = null
    private var aiJob: Job? = null
    private var aiToken: CancellationToken? = null
    private var hintJob: Job? = null

    private val _screen = MutableStateFlow(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _ui = MutableStateFlow(GameUi(BoardSnapshot.of(board), GameMode.PassAndPlay, setOf(PlayerColor.White, PlayerColor.Black)))
    val ui: StateFlow<GameUi> = _ui.asStateFlow()

    private val _net = MutableStateFlow<NetState?>(null)
    val net: StateFlow<NetState?> = _net.asStateFlow()

    /** Host settings kept for rematches. */
    private var hostColor = PlayerColor.White
    private var connection: LineConnection? = null
    private var lanHost: LanHost? = null
    private var btHost: BluetoothGame.Host? = null

    val hasSavedGame: Boolean get() = prefs.getString(KEY_GAME, null) != null

    private val helperThreads = maxOf(Runtime.getRuntime().availableProcessors() / 2 - 1, 0) // Mzinga's "Auto"

    // region Starting games

    fun startVsAi(expansions: Expansions, humanColor: Int, level: AiLevel) {
        leaveNetworkGame()
        startLocal(Board(expansions.gameType), GameMode.VsAi, setOf(humanColor), level)
    }

    fun startPassAndPlay(expansions: Expansions) {
        leaveNetworkGame()
        startLocal(Board(expansions.gameType), GameMode.PassAndPlay, setOf(PlayerColor.White, PlayerColor.Black), AiLevel.Medium)
    }

    fun resumeSavedGame(): Boolean {
        val gameString = prefs.getString(KEY_GAME, null) ?: return false
        val mode = runCatching { GameMode.valueOf(prefs.getString(KEY_MODE, "")!!) }.getOrDefault(GameMode.PassAndPlay)
        val level = runCatching { AiLevel.valueOf(prefs.getString(KEY_LEVEL, "")!!) }.getOrDefault(AiLevel.Medium)
        val human = prefs.getInt(KEY_HUMAN, PlayerColor.White)
        return loadGame(gameString, mode, human, level).also { ok -> if (!ok) prefs.edit().remove(KEY_GAME).apply() }
    }

    /** Opens a game from a UHP GameString (checked move by move). Returns false if it isn't a legal game. */
    fun loadGame(gameString: String, mode: GameMode, humanColor: Int = PlayerColor.White, level: AiLevel = AiLevel.Medium): Boolean {
        val restored = Board.tryParseGameString(gameString) ?: return false
        leaveNetworkGame()
        if (mode == GameMode.VsAi) {
            startLocal(restored, GameMode.VsAi, setOf(humanColor), level)
        } else {
            startLocal(restored, GameMode.PassAndPlay, setOf(PlayerColor.White, PlayerColor.Black), level)
        }
        return true
    }

    private fun startLocal(newBoard: Board, mode: GameMode, localColors: Set<Int>, level: AiLevel) {
        cancelAi()
        board = newBoard
        ai = if (mode == GameMode.VsAi) engineConfig.getGameAI(board.gameType) else null
        _ui.value = GameUi(BoardSnapshot.of(board), mode, localColors, aiLevel = level)
        _screen.value = Screen.Game
        save()
        maybeStartAi()
    }

    fun goHome() {
        cancelAi()
        _screen.value = Screen.Home
    }

    fun openLobby() {
        _screen.value = Screen.Lobby
    }

    // endregion

    // region Playing

    fun onHexTapped(q: Int, r: Int) {
        val state = _ui.value
        if (!state.isLocalTurn || state.aiThinking) return

        state.selected?.let { sel ->
            state.targets.firstOrNull { it.pieceName == sel && it.destination.q == q && it.destination.r == r }?.let {
                playLocal(it)
                return
            }
        }

        // Select the top piece of the tapped stack if it can move (this includes pieces that a
        // Pillbug, or a Mosquito next to one, can move: those moves belong to the moved piece).
        val stack = state.snapshot.stacks.firstOrNull { it.q == q && it.r == r }
        val piece = stack?.top
        if (piece != null && piece != state.selected && state.snapshot.validMoves.any { it.pieceName == piece }) {
            select(piece)
        } else {
            clearSelection()
        }
    }

    fun onHandPieceTapped(pieceName: Int) {
        val state = _ui.value
        if (!state.isLocalTurn || state.aiThinking) return
        if (state.selected == pieceName) clearSelection() else if (state.snapshot.validMoves.any { it.pieceName == pieceName }) select(pieceName)
    }

    private fun select(pieceName: Int) {
        _ui.update { s -> s.copy(selected = pieceName, targets = s.snapshot.validMoves.filter { it.pieceName == pieceName }, hint = null) }
    }

    fun clearSelection() {
        _ui.update { it.copy(selected = null, targets = emptyList()) }
    }

    fun pass() {
        val state = _ui.value
        if (state.isLocalTurn && !state.aiThinking && state.snapshot.canOnlyPass) playLocal(Move.PassMove)
    }

    private fun playLocal(move: Move) {
        val turn = board.currentTurn
        val moveString = board.getMoveString(move)
        try {
            board.play(move, moveString)
        } catch (e: Exception) {
            showMessage(e.message ?: "Invalid move")
            return
        }
        if (_ui.value.mode == GameMode.Network) connection?.send(Message.PlayMove(turn, moveString))
        afterMove()
    }

    private fun afterMove() {
        _ui.update {
            it.copy(snapshot = BoardSnapshot.of(board), selected = null, targets = emptyList(), hint = null)
        }
        save()
        maybeStartAi()
    }

    fun undo() {
        val state = _ui.value
        if (!state.canUndo) return
        cancelAi()
        if (state.mode == GameMode.VsAi) {
            // Go back to the human's previous turn
            do {
                if (!board.tryUndoLastMove()) break
            } while (board.currentColor !in state.localColors && board.currentTurn > 0)
        } else {
            board.tryUndoLastMove()
        }
        _ui.update { it.copy(aiThinking = false, resignedColor = null) }
        afterMove()
    }

    fun resign() {
        val state = _ui.value
        if (state.snapshot.gameOver || state.resignedColor != null) return
        val color = when {
            state.mode == GameMode.PassAndPlay -> state.snapshot.currentColor
            else -> state.localColors.first()
        }
        cancelAi()
        if (state.mode == GameMode.Network) connection?.send(Message.Resign)
        _ui.update { it.copy(resignedColor = color, aiThinking = false, selected = null, targets = emptyList()) }
        prefs.edit().remove(KEY_GAME).apply()
    }

    /** Asks the AI for a suggestion for the player to move (not shown in network games). */
    fun hint() {
        val state = _ui.value
        if (!state.isLocalTurn || state.aiThinking || state.mode == GameMode.Network) return
        hintJob?.cancel()
        val clone = board.clone()
        val key = board.zobristKey
        val hintAi = engineConfig.getGameAI(board.gameType, transpositionTableSizeMB = 8)
        hintJob = viewModelScope.launch {
            val move = withContext(Dispatchers.Default) { runCatching { hintAi.getBestMove(clone, 2_000L, helperThreads) }.getOrNull() }
            if (move != null && board.zobristKey == key) _ui.update { it.copy(hint = move) }
        }
    }

    fun consumeMessage() {
        _ui.update { it.copy(message = null) }
    }

    private fun showMessage(text: String) {
        _ui.update { it.copy(message = text) }
    }

    // endregion

    // region AI

    private fun maybeStartAi() {
        val state = _ui.value
        val engineAi = ai ?: return
        if (state.mode != GameMode.VsAi || !board.gameInProgress || state.resignedColor != null) return
        if (board.currentColor in state.localColors) return

        cancelAi()
        val clone = board.clone()
        val key = board.zobristKey
        val level = state.aiLevel
        val token = CancellationToken(level.timeMillis)
        aiToken = token
        engineAi.bestMoveFound = { args -> _ui.update { it.copy(aiDepth = args.depth) } }
        _ui.update { it.copy(aiThinking = true, aiDepth = 0) }

        aiJob = viewModelScope.launch {
            val move = withContext(Dispatchers.Default) {
                val started = System.currentTimeMillis()
                val m = runCatching { engineAi.getBestMove(clone, level.depth, helperThreads, token) }.getOrNull()
                // Let very fast replies register as a move rather than a flicker
                val elapsed = System.currentTimeMillis() - started
                if (elapsed < 350) kotlinx.coroutines.delay(350 - elapsed)
                m
            }
            if (aiToken !== token || board.zobristKey != key) return@launch // undone or cancelled meanwhile
            aiToken = null
            _ui.update { it.copy(aiThinking = false) }
            if (move != null) {
                val moveString = board.getMoveString(move)
                board.play(move, moveString)
                afterMove()
            }
        }
    }

    private fun cancelAi() {
        aiToken?.cancel()
        aiToken = null
        aiJob?.cancel()
        aiJob = null
        hintJob?.cancel()
        _ui.update { it.copy(aiThinking = false) }
    }

    // endregion

    // region Saving

    private fun save() {
        val state = _ui.value
        if (state.mode == GameMode.Network || board.gameIsOver) {
            if (board.gameIsOver) prefs.edit().remove(KEY_GAME).apply()
            return
        }
        prefs.edit()
            .putString(KEY_GAME, board.getGameString())
            .putString(KEY_MODE, state.mode.name)
            .putString(KEY_LEVEL, state.aiLevel.name)
            .putInt(KEY_HUMAN, state.localColors.firstOrNull() ?: PlayerColor.White)
            .apply()
    }

    // endregion

    // region Two-phone games

    fun hostWifi(expansions: Expansions, colorChoice: HostColorChoice) {
        leaveNetworkGame()
        prepareHostGame(expansions, colorChoice)
        val context = getApplication<Application>()
        val host = LanHost(context, "BugHex ${android.os.Build.MODEL}")
        lanHost = host
        val port = host.start(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
        _net.value = NetState(Transport.Wifi, isHost = true, status = NetState.Status.Waiting,
            hostAddresses = LanHost.localAddresses(context), port = port)
    }

    fun hostBluetooth(expansions: Expansions, colorChoice: HostColorChoice) {
        leaveNetworkGame()
        prepareHostGame(expansions, colorChoice)
        val host = BluetoothGame.Host(getApplication())
        btHost = host
        _net.value = NetState(Transport.Bluetooth, isHost = true, status = NetState.Status.Waiting,
            peerName = null, hostAddresses = listOf(BluetoothGame.localName(getApplication())))
        host.start(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
    }

    private fun prepareHostGame(expansions: Expansions, colorChoice: HostColorChoice) {
        hostColor = when (colorChoice) {
            HostColorChoice.White -> PlayerColor.White
            HostColorChoice.Black -> PlayerColor.Black
            HostColorChoice.Random -> if (Random.nextBoolean()) PlayerColor.White else PlayerColor.Black
        }
        cancelAi()
        board = Board(expansions.gameType)
        ai = null
        _ui.value = GameUi(BoardSnapshot.of(board), GameMode.Network, setOf(hostColor))
    }

    fun joinWifi(host: String, port: Int) {
        leaveNetworkGame()
        _net.value = NetState(Transport.Wifi, isHost = false, status = NetState.Status.Connecting, lastAddress = host, lastPort = port)
        viewModelScope.launch {
            val conn = withContext(Dispatchers.IO) { runCatching { LanDiscovery.connect(host, port) } }
            conn.onSuccess { onConnected(it) }.onFailure { netError("Couldn't connect to $host:$port (${it.message})") }
        }
    }

    fun joinBluetooth(address: String, name: String) {
        leaveNetworkGame()
        _net.value = NetState(Transport.Bluetooth, isHost = false, status = NetState.Status.Connecting, peerName = name, lastAddress = address)
        viewModelScope.launch {
            val conn = withContext(Dispatchers.IO) { runCatching { BluetoothGame.connect(getApplication(), address) } }
            conn.onSuccess { onConnected(it) }.onFailure { netError("Couldn't connect to $name. Is the game hosted on that phone? (${it.message})") }
        }
    }

    /** After a dropped connection: the host waits again, the guest reconnects. The host then resends the game. */
    fun reconnect() {
        val n = _net.value ?: return
        if (n.isHost) {
            val keepBoard = board
            val keepUi = _ui.value
            closeConnection()
            if (n.transport == Transport.Wifi) {
                val host = LanHost(getApplication(), "BugHex ${android.os.Build.MODEL}")
                lanHost = host
                val port = host.start(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
                _net.value = n.copy(status = NetState.Status.Waiting, port = port, error = null,
                    hostAddresses = LanHost.localAddresses(getApplication()))
            } else {
                val host = BluetoothGame.Host(getApplication())
                btHost = host
                _net.value = n.copy(status = NetState.Status.Waiting, error = null)
                host.start(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
            }
            board = keepBoard
            _ui.value = keepUi
        } else {
            val address = n.lastAddress ?: return
            val keepUi = _ui.value
            val keepBoard = board
            if (n.transport == Transport.Wifi) joinWifi(address, n.lastPort) else joinBluetooth(address, n.peerName ?: address)
            board = keepBoard
            _ui.value = keepUi
        }
    }

    private fun onConnected(conn: LineConnection) {
        connection = conn
        _net.update { it?.copy(status = NetState.Status.Connected, peerName = conn.peerName, error = null) }
        conn.start(
            onMessage = { m -> onMain { onNetMessage(m) } },
            onClosed = { err -> onMain { onDisconnected(err) } },
        )
        conn.send(Message.Hello(Message.PROTOCOL_VERSION))
    }

    private fun onNetMessage(m: Message) {
        val n = _net.value ?: return
        when (m) {
            is Message.Hello -> {
                if (m.version != Message.PROTOCOL_VERSION) {
                    netError("The other phone runs an incompatible version of the app.")
                    closeConnection()
                    return
                }
                if (n.isHost) sendStart()
            }
            is Message.Start -> if (!n.isHost) {
                val newBoard = Board.tryParseGameString(m.gameString)
                if (newBoard == null) {
                    netError("The other phone sent a game this version can't read.")
                    return
                }
                cancelAi()
                board = newBoard
                ai = null
                _ui.value = GameUi(BoardSnapshot.of(board), GameMode.Network, setOf(1 - m.hostColor))
                _screen.value = Screen.Game
            }
            is Message.PlayMove -> {
                val state = _ui.value
                if (state.mode != GameMode.Network) return
                if (m.turn != board.currentTurn || board.currentColor in state.localColors) {
                    desync("Received a move for turn ${m.turn + 1}, but this phone is at turn ${board.currentTurn + 1}.")
                    return
                }
                val parsed = board.tryParseMove(m.moveString)
                try {
                    if (parsed == null) throw IllegalArgumentException("Unreadable move '${m.moveString}'")
                    board.play(parsed.first, parsed.second)
                } catch (e: Exception) {
                    desync("The other phone sent a move that isn't legal here (${m.moveString}).")
                    return
                }
                afterMove()
            }
            Message.Resign -> {
                val state = _ui.value
                _ui.update { it.copy(resignedColor = 1 - state.localColors.first(), selected = null, targets = emptyList()) }
            }
            Message.Rematch -> if (n.isHost && (board.gameIsOver || _ui.value.resignedColor != null)) rematch()
            Message.Ping -> connection?.send(Message.Pong)
            Message.Pong -> {}
            Message.Bye -> onDisconnected(null)
        }
    }

    private fun sendStart() {
        connection?.send(Message.Start(hostColor, board.getGameString()))
        _ui.update { it.copy(localColors = setOf(hostColor)) }
        _screen.value = Screen.Game
    }

    /** Host: new game with colors swapped. Guest: asks the host for one. */
    fun rematch() {
        val n = _net.value ?: return
        if (n.status != NetState.Status.Connected) return
        if (n.isHost) {
            hostColor = 1 - hostColor
            board = Board(board.gameType)
            _ui.value = GameUi(BoardSnapshot.of(board), GameMode.Network, setOf(hostColor))
            sendStart()
        } else {
            connection?.send(Message.Rematch)
            showMessage("Asked the other player for a new game.")
        }
    }

    private fun desync(detail: String) {
        netError("$detail The two phones are out of step; ${if (_net.value?.isHost == true) "reconnect to resend this phone's game." else "reconnect to get the host's game."}")
        closeConnection()
        _net.update { it?.copy(status = NetState.Status.Disconnected) }
    }

    private fun onDisconnected(error: String?) {
        connection = null
        _net.update { it?.copy(status = NetState.Status.Disconnected, error = error ?: it.error) }
    }

    private fun netError(text: String) {
        _net.update { it?.copy(error = text, status = if (it.status == NetState.Status.Connected) it.status else NetState.Status.Disconnected) }
    }

    private fun closeConnection() {
        connection?.close()
        connection = null
        lanHost?.stop()
        lanHost = null
        btHost?.stop()
        btHost = null
    }

    fun leaveNetworkGame() {
        closeConnection()
        _net.value = null
    }

    private fun onMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) { block() }
    }

    // endregion

    override fun onCleared() {
        cancelAi()
        closeConnection()
    }

    companion object {
        private const val KEY_GAME = "game"
        private const val KEY_MODE = "mode"
        private const val KEY_LEVEL = "level"
        private const val KEY_HUMAN = "human"
    }
}
