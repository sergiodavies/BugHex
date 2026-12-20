// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.engine.Board
import io.github.sergiodavies.bughex.engine.GameType
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.PlayerColor
import io.github.sergiodavies.bughex.engine.ai.CancellationToken
import io.github.sergiodavies.bughex.engine.ai.EngineConfig
import io.github.sergiodavies.bughex.engine.ai.GameAI
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.Message
import io.github.sergiodavies.bughex.net.LanAddresses
import io.github.sergiodavies.bughex.net.TcpHost
import io.github.sergiodavies.bughex.net.LanPeer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

enum class Screen { Home, SavedGames, Lobby, Game }

enum class Transport { Wifi, Bluetooth }

enum class HostColorChoice { White, Black, Random }

/** How this device takes part in a game between two devices. */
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
    /** The other app's installation id, from its HELLO (or a saved game). */
    val peerId: String? = null,
    /** What a guest is doing while it connects, e.g. looking for the host on the network. */
    val note: String? = null,
) {
    enum class Status { Waiting, Connecting, Connected, Disconnected }
}

data class GameUi(
    val snapshot: BoardSnapshot,
    val mode: GameMode,
    /** Colors this device may move. */
    val localColors: Set<Int>,
    val aiLevel: AiLevel = AiLevel.Medium,
    /** Seconds a move for [AiLevel.Extreme]. */
    val aiSeconds: Int = AiLevel.DEFAULT_SECONDS,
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

/**
 * The game as the screens see it: local games against the AI or on one device, and games between
 * two devices. Platform-independent; the Android app and the desktop app each supply a [GamePlatform]
 * and a [scope] whose Main dispatcher is their UI thread.
 */
class GameController(private val scope: CoroutineScope, private val platform: GamePlatform) {

    private val words get() = platform.words

    private val saves = SavedGames(platform.store, platform.savedGamesDir)
    private val _savedGames = MutableStateFlow(saves.list())

    /** Games that can be resumed, most recently played first. */
    val savedGames: StateFlow<List<SavedGame>> = _savedGames.asStateFlow()

    /** Id under which the current game is saved (shared with the other device in a network game). */
    private var gameId: String = SavedGame.newId()
    private var gameCreated: Long = System.currentTimeMillis()

    /** Guest: this session already sent its longer copy of the game (SYNC), so the host's next START is final. */
    private var syncSent = false

    private val _deviceId = MutableStateFlow(
        platform.store.getString(KEY_DEVICE_ID) ?: SavedGame.newId().also { platform.store.put(mapOf(KEY_DEVICE_ID to it)) },
    )

    /** Random id of this installation, made on first launch: lets other devices recognise it. */
    val deviceIdFlow: StateFlow<String> = _deviceId.asStateFlow()
    val deviceId: String get() = _deviceId.value

    /**
     * Replaces the installation id (for debugging). Letters, digits, '-' and '_' only, 1 to 32
     * characters, since it travels in HELLO and the DNS-SD TXT record. Returns false if [id] isn't
     * valid. Other devices that saved games with this one then find it only at its last address.
     */
    fun setDeviceId(id: String): Boolean {
        val clean = id.trim()
        if (!DEVICE_ID_PATTERN.matches(clean)) return false
        platform.store.put(mapOf(KEY_DEVICE_ID to clean))
        _deviceId.value = clean
        return true
    }

    /** A new random installation id (for debugging). */
    fun newDeviceId() {
        setDeviceId(SavedGame.newId())
    }

    private val _deviceName = MutableStateFlow(platform.store.getString(KEY_DEVICE_NAME) ?: platform.defaultDeviceName)

    /** The name other devices see for this one: chosen by the player, by default the phone's model or the computer's name. */
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    /** Sets the name other devices see; a blank name goes back to the default. */
    private val _extremeSeconds = MutableStateFlow(
        platform.store.getInt(KEY_EXTREME_SECONDS, AiLevel.DEFAULT_SECONDS).coerceIn(AiLevel.MIN_SECONDS, AiLevel.MAX_SECONDS),
    )

    /** The last time chosen for the Extreme level, offered again on the home screen. */
    val extremeSeconds: StateFlow<Int> = _extremeSeconds.asStateFlow()

    fun setDeviceName(name: String) {
        val clean = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME_LENGTH)
        if (clean.isEmpty() || clean == platform.defaultDeviceName) {
            platform.store.remove(KEY_DEVICE_NAME)
            _deviceName.value = platform.defaultDeviceName
        } else {
            platform.store.put(mapOf(KEY_DEVICE_NAME to clean))
            _deviceName.value = clean
        }
    }

    private var rejoinJob: Job? = null

    private val hosts = Hosts(platform.store)
    private val _knownHosts = MutableStateFlow(hosts.known())
    private val _recentHosts = MutableStateFlow(hosts.recent())

    /** Hosts the player set up, to join by address (where games can't be found automatically, e.g. over a VPN on a phone). */
    val knownHosts: StateFlow<List<KnownHost>> = _knownHosts.asStateFlow()

    /** Hosts joined recently, newest first. */
    val recentHosts: StateFlow<List<KnownHost>> = _recentHosts.asStateFlow()

    /** Adds one of the player's hosts, or replaces [replacing] with it. */
    fun saveKnownHost(host: KnownHost, replacing: KnownHost? = null) {
        hosts.saveKnown(host.copy(name = host.name.trim().ifEmpty { host.address }, address = host.address.trim()), replacing)
        _knownHosts.value = hosts.known()
    }

    /** Moves one of the player's hosts up (negative [by]) or down the list. */
    fun moveKnownHost(host: KnownHost, by: Int) {
        hosts.moveKnown(host, by)
        _knownHosts.value = hosts.known()
    }

    fun removeKnownHost(host: KnownHost) {
        hosts.removeKnown(host)
        _knownHosts.value = hosts.known()
    }

    fun forgetRecentHost(host: KnownHost) {
        hosts.forgetRecent(host)
        _recentHosts.value = hosts.recent()
    }

    /** Joins a known or recent host: at its address, or found by its installation id if it moved. */
    fun joinHost(host: KnownHost) = rejoinWifi(host.address, host.port, host.peerId, host.name)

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
    private var lanHost: TcpHost? = null
    private var btHost: Stoppable? = null

    val hasSavedGame: Boolean get() = _savedGames.value.isNotEmpty()

    val bluetoothAvailable: Boolean get() = platform.bluetooth != null

    private val helperThreads = maxOf(Runtime.getRuntime().availableProcessors() / 2 - 1, 0) // Mzinga's "Auto"

    // region Starting games

    /** [seconds]: how long the computer thinks a move at [AiLevel.Extreme] (ignored by the other levels). */
    fun startVsAi(expansions: Expansions, humanColor: Int, level: AiLevel, seconds: Int = _extremeSeconds.value) {
        leaveNetworkGame()
        val s = seconds.coerceIn(AiLevel.MIN_SECONDS, AiLevel.MAX_SECONDS)
        if (level == AiLevel.Extreme && s != _extremeSeconds.value) {
            _extremeSeconds.value = s
            platform.store.put(mapOf(KEY_EXTREME_SECONDS to s))
        }
        startLocal(Board(expansions.gameType), GameMode.VsAi, setOf(humanColor), level, seconds = s)
    }

    fun startPassAndPlay(expansions: Expansions) {
        leaveNetworkGame()
        startLocal(Board(expansions.gameType), GameMode.PassAndPlay, setOf(PlayerColor.White, PlayerColor.Black), AiLevel.Medium)
    }

    /** Resumes the most recently played saved game. */
    fun resumeSavedGame(): Boolean = _savedGames.value.firstOrNull()?.let { resume(it.id) } ?: false

    /**
     * Resumes a saved game. Local games open at once. A network game is hosted again by the device
     * that hosted it (it waits in the lobby for the other device), and the guest reconnects to the
     * address it last used; the two devices then agree on the most advanced copy (see [onNetMessage]).
     * Returns false if the game can't be read (it is then deleted).
     */
    fun resume(id: String): Boolean {
        val saved = saves.get(id) ?: return false
        val restored = Board.tryParseGameString(saved.gameString)
        if (restored == null) {
            deleteSaved(id)
            return false
        }
        when {
            saved.mode != GameMode.Network -> {
                leaveNetworkGame()
                val colors = if (saved.mode == GameMode.VsAi) saved.localColors.take(1).toSet() else setOf(PlayerColor.White, PlayerColor.Black)
                startLocal(restored, saved.mode, colors, saved.aiLevel, id = saved.id, created = saved.created, seconds = saved.aiSeconds)
            }
            saved.isHost -> {
                leaveNetworkGame()
                hostColor = saved.localColors.first()
                useGame(restored, GameMode.Network, setOf(hostColor), saved.id, saved.created)
                if (saved.transport == Transport.Bluetooth) startBluetoothHost() else startWifiHost()
                _screen.value = Screen.Lobby
            }
            else -> {
                if (saved.transport == Transport.Bluetooth) {
                    val address = saved.lastAddress ?: return false
                    joinBluetooth(address, saved.peerName ?: address)
                } else {
                    rejoinWifi(saved.lastAddress, saved.lastPort, saved.peerId, saved.peerName)
                }
                _screen.value = Screen.Lobby
            }
        }
        return true
    }

    fun deleteSaved(id: String) {
        saves.delete(id)
        _savedGames.value = saves.list()
    }

    fun openSavedGames() {
        _savedGames.value = saves.list()
        _screen.value = Screen.SavedGames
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

    private fun startLocal(
        newBoard: Board, mode: GameMode, localColors: Set<Int>, level: AiLevel,
        id: String = SavedGame.newId(), created: Long = System.currentTimeMillis(),
        seconds: Int = _extremeSeconds.value,
    ) {
        useGame(newBoard, mode, localColors, id, created, level, seconds)
        ai = if (mode == GameMode.VsAi) engineConfig.getGameAI(board.gameType) else null
        _screen.value = Screen.Game
        save()
        maybeStartAi()
    }

    /** Makes [newBoard] the current game, saved under [id]. */
    private fun useGame(newBoard: Board, mode: GameMode, localColors: Set<Int>, id: String, created: Long, level: AiLevel = AiLevel.Medium, seconds: Int = AiLevel.DEFAULT_SECONDS) {
        cancelAi()
        board = newBoard
        ai = null
        gameId = id
        gameCreated = created
        _ui.value = GameUi(BoardSnapshot.of(board), mode, localColors, aiLevel = level, aiSeconds = seconds)
    }

    fun goHome() {
        cancelAi()
        _savedGames.value = saves.list()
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
        save()
    }

    /** Asks the AI for a suggestion for the player to move (not shown in network games). */
    fun hint() {
        val state = _ui.value
        if (!state.isLocalTurn || state.aiThinking || state.mode == GameMode.Network) return
        hintJob?.cancel()
        val clone = board.clone()
        val key = board.zobristKey
        val hintAi = engineConfig.getGameAI(board.gameType, transpositionTableSizeMB = 8)
        hintJob = scope.launch {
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
        val token = CancellationToken(level.thinkMillis(state.aiSeconds))
        aiToken = token
        engineAi.bestMoveFound = { args -> _ui.update { it.copy(aiDepth = args.depth) } }
        _ui.update { it.copy(aiThinking = true, aiDepth = 0) }

        aiJob = scope.launch {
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

    /** Stops the computer's search: it plays the best move it has found so far. */
    fun moveNow() {
        if (_ui.value.aiThinking && _ui.value.aiLevel.isTimed) aiToken?.cancel()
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

    /** Saves the current game after every move; a finished or resigned game is removed instead. */
    private fun save() {
        val state = _ui.value
        if (board.gameIsOver || state.resignedColor != null) {
            deleteSaved(gameId)
            return
        }
        val n = _net.value
        if (state.mode == GameMode.Network && n == null) return
        val now = System.currentTimeMillis()
        val old = saves.get(gameId)
        saves.put(
            SavedGame(
                id = gameId,
                mode = state.mode,
                gameString = board.getGameString(),
                localColors = state.localColors,
                aiLevel = state.aiLevel,
                aiSeconds = state.aiSeconds,
                created = gameCreated,
                updated = now,
                transport = n?.transport ?: Transport.Wifi,
                isHost = n?.isHost ?: false,
                // Keep what was known before if this connection doesn't say (e.g. a host's peer name)
                peerName = n?.peerName ?: old?.peerName,
                peerId = n?.peerId ?: old?.peerId,
                lastAddress = n?.lastAddress ?: old?.lastAddress,
                lastPort = n?.lastPort?.takeIf { it > 0 } ?: old?.lastPort ?: 0,
            ),
        )
        _savedGames.value = saves.list()
    }

    // endregion

    // region Games between two devices

    fun hostWifi(expansions: Expansions, colorChoice: HostColorChoice) {
        leaveNetworkGame()
        prepareHostGame(expansions, colorChoice)
        startWifiHost()
    }

    fun hostBluetooth(expansions: Expansions, colorChoice: HostColorChoice) {
        leaveNetworkGame()
        prepareHostGame(expansions, colorChoice)
        startBluetoothHost()
    }

    private fun startWifiHost() {
        val addresses = hostAddresses()
        val port = startTcpHost(addresses)
        _net.value = NetState(Transport.Wifi, isHost = true, status = NetState.Status.Waiting,
            hostAddresses = addresses, port = port)
    }

    private fun startBluetoothHost() {
        val bt = platform.bluetooth ?: return
        _net.value = NetState(Transport.Bluetooth, isHost = true, status = NetState.Status.Waiting,
            peerName = null, hostAddresses = listOf(bt.localName()))
        btHost = bt.host(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
    }

    private fun prepareHostGame(expansions: Expansions, colorChoice: HostColorChoice) {
        hostColor = when (colorChoice) {
            HostColorChoice.White -> PlayerColor.White
            HostColorChoice.Black -> PlayerColor.Black
            HostColorChoice.Random -> if (Random.nextBoolean()) PlayerColor.White else PlayerColor.Black
        }
        useGame(Board(expansions.gameType), GameMode.Network, setOf(hostColor), SavedGame.newId(), System.currentTimeMillis())
    }

    fun joinWifi(host: String, port: Int) = joinWifi(listOf(host), port)

    /**
     * Joins a game over the local network, trying the host's [addresses] in turn: those in one of
     * this device's subnets first (a host may announce addresses this device can't reach).
     */
    fun joinWifi(addresses: List<String>, port: Int) {
        leaveNetworkGame()
        val ranked = LanAddresses.rankForJoining(addresses)
        _net.value = NetState(Transport.Wifi, isHost = false, status = NetState.Status.Connecting, lastAddress = ranked.first(), lastPort = port)
        scope.launch {
            val conn = withContext(Dispatchers.IO) { runCatching { TcpHost.connectAny(ranked, port) } }
            conn.onSuccess { c ->
                // Remember the address that worked, for reconnecting
                _net.update { it?.copy(lastAddress = c.peerName) }
                onConnected(c)
            }.onFailure {
                val tried = if (ranked.size == 1) "${ranked[0]}:$port" else "${ranked.joinToString(", ")} (port $port)"
                netError("Couldn't connect to $tried (${it.message})")
            }
        }
    }

    fun joinBluetooth(address: String, name: String) {
        leaveNetworkGame()
        _net.value = NetState(Transport.Bluetooth, isHost = false, status = NetState.Status.Connecting, peerName = name, lastAddress = address)
        val bt = platform.bluetooth ?: return
        scope.launch {
            val conn = withContext(Dispatchers.IO) { runCatching { bt.connect(address) } }
            conn.onSuccess { onConnected(it) }.onFailure { netError("Couldn't connect to $name. Is the game hosted on that device? (${it.message})") }
        }
    }

    /**
     * Guest: rejoins a host it played with before. Tries the address it last used; if the host
     * isn't there (its address may have changed), looks on the network for the app with id
     * [peerId] and joins it wherever it is now.
     */
    private fun rejoinWifi(address: String?, port: Int, peerId: String?, peerName: String?) {
        leaveNetworkGame()
        val name = peerName ?: address ?: "the host"
        _net.value = NetState(Transport.Wifi, isHost = false, status = NetState.Status.Connecting, peerName = peerName,
            lastAddress = address, lastPort = port, peerId = peerId)
        rejoinJob = scope.launch {
            if (address != null && port > 0) {
                val direct = withContext(Dispatchers.IO) { runCatching { TcpHost.connect(address, port, timeoutMs = 3_000) }.getOrNull() }
                if (direct != null) {
                    onConnected(direct)
                    return@launch
                }
            }
            if (peerId != null) {
                _net.update { it?.copy(note = "Not at its last address: looking for $name on the network…") }
                val found = findPeer(peerId, timeoutMs = 20_000)
                if (found != null) {
                    val ranked = LanAddresses.rankForJoining(found.addresses)
                    _net.update { it?.copy(note = "Found $name at ${ranked.first()}", lastAddress = ranked.first(), lastPort = found.port) }
                    val conn = withContext(Dispatchers.IO) { runCatching { TcpHost.connectAny(ranked, found.port) } }
                    conn.onSuccess { c ->
                        _net.update { it?.copy(lastAddress = c.peerName, note = null) }
                        onConnected(c)
                        return@launch
                    }
                }
            }
            _net.update { it?.copy(note = null) }
            netError("Couldn't reach $name${address?.let { " at $it" } ?: ""}${if (peerId != null) ", nor find it on the network" else ""}. " +
                "Is the game hosted there? If it's listed below, tap it; or join by address.")
        }
    }

    /** Looks on the network for the app with installation id [peerId] hosting a game. */
    private suspend fun findPeer(peerId: String, timeoutMs: Long): LanPeer? {
        val result = CompletableDeferred<LanPeer>()
        val discovery = platform.discoverLan { peers -> peers.firstOrNull { it.id == peerId }?.let { result.complete(it) } }
        return try {
            withTimeoutOrNull(timeoutMs) { result.await() }
        } finally {
            discovery.stop()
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
                val addresses = hostAddresses()
                val port = startTcpHost(addresses)
                _net.value = n.copy(status = NetState.Status.Waiting, port = port, error = null,
                    hostAddresses = addresses)
            } else {
                val bt = platform.bluetooth ?: return
                _net.value = n.copy(status = NetState.Status.Waiting, error = null)
                btHost = bt.host(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
            }
            board = keepBoard
            _ui.value = keepUi
        } else {
            val address = n.lastAddress ?: return
            val keepUi = _ui.value
            val keepBoard = board
            if (n.transport == Transport.Wifi) rejoinWifi(address, n.lastPort, n.peerId, n.peerName) else joinBluetooth(address, n.peerName ?: address)
            board = keepBoard
            _ui.value = keepUi
        }
    }

    private fun onConnected(conn: LineConnection) {
        connection = conn
        syncSent = false
        _net.update { it?.copy(status = NetState.Status.Connected, peerName = it.peerName ?: conn.peerName, error = null, note = null) }
        conn.start(
            onMessage = { m -> onMain { onNetMessage(m) } },
            onClosed = { err -> onMain { onDisconnected(err) } },
        )
        conn.send(Message.Hello(Message.PROTOCOL_VERSION, deviceId, deviceName.value))
    }

    private fun onNetMessage(m: Message) {
        val n = _net.value ?: return
        when (m) {
            is Message.Hello -> {
                if (m.version != Message.PROTOCOL_VERSION) {
                    netError("${words.otherDevice.cap()} runs an incompatible version of the app.")
                    closeConnection()
                    return
                }
                // The other device's chosen name reads better in the saved games list than an address
                _net.update { it?.copy(peerName = m.name ?: it.peerName, peerId = m.id ?: it.peerId) }
                val joined = _net.value
                if (joined != null && !joined.isHost && joined.transport == Transport.Wifi && joined.lastAddress != null && joined.lastPort > 0) {
                    hosts.joined(KnownHost(joined.peerName ?: joined.lastAddress, joined.lastAddress, joined.lastPort, joined.peerId, System.currentTimeMillis()))
                    _recentHosts.value = hosts.recent()
                    _knownHosts.value = hosts.known()
                }
                if (n.isHost) sendStart()
            }
            is Message.Start -> if (!n.isHost) onStart(m)
            is Message.Sync -> if (n.isHost) onSync(m)
            is Message.PlayMove -> {
                val state = _ui.value
                if (state.mode != GameMode.Network) return
                if (m.turn != board.currentTurn || board.currentColor in state.localColors) {
                    desync("Received a move for turn ${m.turn + 1}, but ${words.thisDevice} is at turn ${board.currentTurn + 1}.")
                    return
                }
                val parsed = board.tryParseMove(m.moveString)
                try {
                    if (parsed == null) throw IllegalArgumentException("Unreadable move '${m.moveString}'")
                    board.play(parsed.first, parsed.second)
                } catch (e: Exception) {
                    desync("${words.otherDevice.cap()} sent a move that isn't legal here (${m.moveString}).")
                    return
                }
                afterMove()
            }
            Message.Resign -> {
                val state = _ui.value
                _ui.update { it.copy(resignedColor = 1 - state.localColors.first(), selected = null, targets = emptyList()) }
                save()
            }
            Message.Rematch -> if (n.isHost && (board.gameIsOver || _ui.value.resignedColor != null)) rematch()
            Message.Ping -> connection?.send(Message.Pong)
            Message.Pong -> {}
            Message.Bye -> onDisconnected(null)
        }
    }

    private fun sendStart() {
        connection?.send(Message.Start(hostColor, gameId, board.getGameString()))
        _ui.update { it.copy(localColors = setOf(hostColor)) }
        _screen.value = Screen.Game
        save()
    }

    /**
     * Guest: the host started or resumed a game. If this device has saved the same game with more
     * moves (the host missed this device's last move before the connection dropped), it keeps its
     * copy and sends it to the host; otherwise it takes the host's.
     */
    private fun onStart(m: Message.Start) {
        val hostBoard = Board.tryParseGameString(m.gameString)
        if (hostBoard == null) {
            netError("${words.otherDevice.cap()} sent a game this version can't read.")
            return
        }
        val mine = saves.get(m.gameId)?.takeIf { it.mode == GameMode.Network && !it.isHost }
        val created = mine?.created ?: System.currentTimeMillis()
        val myBoard = mine?.gameString?.takeIf { !syncSent && GameStrings.isAheadOf(it, m.gameString) }?.let(Board::tryParseGameString)
        if (myBoard != null) {
            useGame(myBoard, GameMode.Network, setOf(1 - m.hostColor), m.gameId, created)
            syncSent = true
            connection?.send(Message.Sync(board.getGameString()))
        } else {
            val differed = mine != null && mine.gameString != m.gameString && !GameStrings.isAheadOf(m.gameString, mine.gameString)
            useGame(hostBoard, GameMode.Network, setOf(1 - m.hostColor), m.gameId, created)
            when {
                differed -> showMessage("The two copies of this game differed: continuing with the host's, at turn ${board.currentTurn + 1}.")
                mine != null -> showMessage("Game resumed at turn ${board.currentTurn + 1}.")
            }
        }
        _screen.value = Screen.Game
        save()
    }

    /** Host: the guest has this game with more moves; take it if ours is the start of it, else resend ours. */
    private fun onSync(m: Message.Sync) {
        val theirs = Board.tryParseGameString(m.gameString)
        if (theirs != null && GameStrings.isAheadOf(m.gameString, board.getGameString())) {
            cancelAi()
            board = theirs
            afterMove()
            showMessage("Game resumed at turn ${board.currentTurn + 1}, with the last move from ${words.otherDevice}.")
        } else {
            sendStart()
        }
    }

    /** Host: new game with colors swapped. Guest: asks the host for one. */
    fun rematch() {
        val n = _net.value ?: return
        if (n.status != NetState.Status.Connected) return
        if (n.isHost) {
            hostColor = 1 - hostColor
            useGame(Board(board.gameType), GameMode.Network, setOf(hostColor), SavedGame.newId(), System.currentTimeMillis())
            sendStart()
        } else {
            connection?.send(Message.Rematch)
            showMessage("Asked the other player for a new game.")
        }
    }

    private fun desync(detail: String) {
        netError("$detail The two ${words.devices} are out of step; ${if (_net.value?.isHost == true) "reconnect to resend the game on ${words.thisDevice}." else "reconnect to get the host's game."}")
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
        rejoinJob?.cancel()
        rejoinJob = null
        closeConnection()
        _net.value = null
    }

    /** This device's addresses, the one on its default route first. */
    private fun hostAddresses(): List<String> = LanAddresses.mainFirst(platform.localAddresses())

    private fun startTcpHost(addresses: List<String>): Int {
        val host = TcpHost(platform.advertiser(), "BugHex ${deviceName.value}", addresses, deviceId, gameId)
        lanHost = host
        return host.start(onConnected = { conn -> onMain { onConnected(conn) } }, onError = { e -> onMain { netError(e) } })
    }

    private fun onMain(block: () -> Unit) {
        scope.launch(Dispatchers.Main) { block() }
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    // endregion

    /** Stops the AI and closes any connection; call when the owner goes away. */
    fun dispose() {
        cancelAi()
        leaveNetworkGame()
    }

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_EXTREME_SECONDS = "extreme_seconds"
        const val MAX_NAME_LENGTH = 40
        val DEVICE_ID_PATTERN = Regex("[A-Za-z0-9_-]{1,32}")
    }
}
