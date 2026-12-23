// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import io.github.sergiodavies.bughex.game.bugName
import androidx.compose.ui.unit.dp
import io.github.sergiodavies.bughex.engine.BoardState
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.PlayerColor
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.GameUi
import io.github.sergiodavies.bughex.game.NetState
import io.github.sergiodavies.bughex.game.colorName

class GameActions(
    val onHex: (Int, Int) -> Unit,
    val onHandPiece: (Int) -> Unit,
    val onPass: () -> Unit,
    val onUndo: () -> Unit,
    val onHint: () -> Unit,
    val onResign: () -> Unit,
    val onHome: () -> Unit,
    val onRematch: () -> Unit,
    val onReconnect: () -> Unit,
    val onMessageShown: () -> Unit,
    /** Tells the computer to stop thinking and play the best move found so far. */
    val onMoveNow: () -> Unit = {},
    /** Two-player games: the move on the board is final, or is taken back. */
    val onConfirm: () -> Unit = {},
    val onTakeBack: () -> Unit = {},
    /** Network games: answers to the other player's requests, and asking to allow hints. */
    val onAnswerUndo: (Boolean) -> Unit = {},
    val onAskAssist: () -> Unit = {},
    val onAnswerAssist: (Boolean) -> Unit = {},
    val onSendChat: (String) -> Unit = {},
    val onChatRead: () -> Unit = {},
    val onShowAdvantage: (Boolean) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(ui: GameUi, net: NetState?, actions: GameActions) {
    val snap = ui.snapshot
    var fitRequest by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var stackInfo by remember { mutableStateOf<IntArray?>(null) }
    var confirmResign by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var chatOpen by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf<Int?>(null) } // a bug type, or ALL_BUGS
    val leave = {
        if (ui.mode == GameMode.Network && net?.status == NetState.Status.Connected && !ui.finished) confirmLeave = true
        else actions.onHome()
    }
    PlatformBackHandler { leave() }
    var gameOverDismissed by remember(snap.gameString, ui.resignedColor) { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val dark = isSystemInDarkTheme()

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            actions.onMessageShown()
        }
    }
    // A chat message arriving while the chat is closed shows briefly, with Reply to open the chat
    val lastChat = ui.chat.lastOrNull()
    LaunchedEffect(ui.chat.size) {
        if (lastChat != null && !lastChat.mine && !chatOpen && ui.unreadChat > 0) {
            val r = snackbar.showSnackbar("${net?.peerName ?: "Opponent"}: ${lastChat.text}", actionLabel = "Reply", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) chatOpen = true
        }
    }
    if (chatOpen && ui.unreadChat > 0) LaunchedEffect(ui.unreadChat) { actions.onChatRead() }

    // Bottom tray: the player on this device (White in same-device games)
    val bottomColor = if (ui.mode == GameMode.PassAndPlay) PlayerColor.White else ui.localColors.first()
    val topColor = 1 - bottomColor

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Home") } },
                title = { Text(statusText(ui), maxLines = 1, style = MaterialTheme.typography.titleMedium) },
                actions = {
                    if (ui.canUndo) TextButton(onClick = actions.onUndo) { Text("Undo") }
                    if (ui.undoAsked) TextButton(onClick = {}, enabled = false) { Text("Undo asked") }
                    if (ui.mode == GameMode.Network && (ui.online || ui.chat.isNotEmpty())) {
                        IconButton(onClick = { chatOpen = true }) {
                            BadgedBox(badge = { if (ui.unreadChat > 0) Badge { Text("${ui.unreadChat}") } }) {
                                Icon(Icons.Default.Email, "Chat")
                            }
                        }
                    }
                    IconButton(onClick = { fitRequest++ }) { Icon(Icons.Default.Refresh, "Fit board to screen") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        if (ui.assistAllowed) {
                            DropdownMenuItem(text = { Text("Hint") }, enabled = ui.isLocalTurn && !ui.aiThinking, onClick = { menuOpen = false; actions.onHint() })
                            DropdownMenuItem(
                                text = { Text("Advantage bar") },
                                leadingIcon = { if (ui.showAdvantage) Icon(Icons.Default.Check, null) },
                                onClick = { menuOpen = false; actions.onShowAdvantage(!ui.showAdvantage) },
                            )
                        } else if (ui.mode == GameMode.Network) {
                            DropdownMenuItem(
                                text = { Text(if (ui.assistAsked) "Hints asked…" else "Ask to allow hints") },
                                enabled = ui.online && !ui.assistAsked,
                                onClick = { menuOpen = false; actions.onAskAssist() },
                            )
                        }
                        DropdownMenuItem(text = { Text("How bugs move") }, onClick = { menuOpen = false; help = ALL_BUGS })
                        DropdownMenuItem(text = { Text("Resign") }, enabled = !ui.finished, onClick = { menuOpen = false; confirmResign = true })
                        DropdownMenuItem(text = { Text("New game") }, onClick = { menuOpen = false; leave() })
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (ui.aiThinking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (ui.aiThinking && ui.aiLevel.isTimed && ui.mode == GameMode.VsAi) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Thinking up to ${secondsText((ui.aiLevel.thinkMillis(ui.aiSeconds) / 1000).toInt())} a move",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = actions.onMoveNow) { Text("Move now") }
                }
            }
            if (ui.showAdvantage && ui.assistAllowed && !ui.finished) AdvantageBar(ui)

            if (net != null && ui.mode == GameMode.Network && net.status != NetState.Status.Connected) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when (net.status) {
                                NetState.Status.Waiting -> "Waiting for ${LocalAppInfo.current.words.otherDevice} to reconnect…"
                                NetState.Status.Connecting -> "Reconnecting…"
                                else -> net.error ?: "Connection lost."
                            },
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        )
                        if (net.status == NetState.Status.Disconnected) {
                            TextButton(onClick = actions.onReconnect) { Text(if (net.isHost) "Wait for it" else "Reconnect") }
                        }
                    }
                }
            }

            BoxWithConstraints(Modifier.fillMaxSize()) {
                val landscape = maxWidth > maxHeight
                val board: @Composable (Modifier) -> Unit = { m ->
                    BoardView(
                        snapshot = snap, selected = ui.selected, targets = ui.targets, hint = ui.hint,
                        fitRequest = fitRequest, darkTheme = dark,
                        onTap = actions.onHex,
                        onLongPress = { q, r -> snap.stacks.firstOrNull { it.q == q && it.r == r }?.let { stackInfo = it.pieces } },
                        modifier = m,
                    )
                }
                val onBugHelp: (Int) -> Unit = { help = it }
                if (landscape) {
                    Row(Modifier.fillMaxSize()) {
                        HandTray(ui, topColor, actions.onHandPiece, onBugHelp, vertical = true, modifier = Modifier.width(92.dp).fillMaxHeight())
                        board(Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.width(if (ui.pendingMove) 132.dp else 92.dp).fillMaxHeight()) {
                            HandTray(ui, bottomColor, actions.onHandPiece, onBugHelp, vertical = true, modifier = Modifier.weight(1f).fillMaxWidth())
                            if (ui.isLocalTurn && snap.canOnlyPass) Button(onClick = actions.onPass, Modifier.padding(4.dp)) { Text("Pass") }
                            if (ui.pendingMove) {
                                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Button(onClick = actions.onConfirm, Modifier.fillMaxWidth()) { Text("Confirm") }
                                    OutlinedButton(onClick = actions.onTakeBack, Modifier.fillMaxWidth()) { Text("Take back") }
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        HandTray(ui, topColor, actions.onHandPiece, onBugHelp, vertical = false, modifier = Modifier.fillMaxWidth())
                        board(Modifier.weight(1f).fillMaxWidth())
                        if (ui.pendingMove) {
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Keep this move?", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    OutlinedButton(onClick = actions.onTakeBack) { Text("Take back") }
                                    Spacer(Modifier.width(8.dp))
                                    Button(onClick = actions.onConfirm) { Text("Confirm") }
                                }
                            }
                        }
                        if (ui.isLocalTurn && snap.canOnlyPass) {
                            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("No legal moves: you must pass.", Modifier.weight(1f).padding(start = 12.dp))
                                Button(onClick = actions.onPass) { Text("Pass") }
                            }
                        }
                        HandTray(ui, bottomColor, actions.onHandPiece, onBugHelp, vertical = false, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    stackInfo?.let { pieces ->
        AlertDialog(
            onDismissRequest = { stackInfo = null },
            confirmButton = { TextButton(onClick = { stackInfo = null }) { Text("Close") } },
            title = { Text("Stack, top first") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (pn in pieces.reversed()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Canvas(Modifier.size(36.dp)) { drawPiece(pn, center, size.minDimension / 2f) }
                            Text("  ${colorName(Enums.getColor(pn))} ${pieceLabel(pn)}")
                        }
                    }
                }
            },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            confirmButton = { TextButton(onClick = { confirmLeave = false; actions.onHome() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep playing") } },
            title = { Text("Leave this game?") },
            text = { Text("The connection to ${LocalAppInfo.current.words.otherDevice} will close.") },
        )
    }

    if (confirmResign) {
        AlertDialog(
            onDismissRequest = { confirmResign = false },
            confirmButton = { TextButton(onClick = { confirmResign = false; actions.onResign() }) { Text("Resign") } },
            dismissButton = { TextButton(onClick = { confirmResign = false }) { Text("Keep playing") } },
            title = { Text("Resign this game?") },
        )
    }

    help?.let { h -> HowBugsMoveDialog(snap.gameType, only = h.takeIf { it != ALL_BUGS }) { help = null } }

    if (chatOpen) ChatDialog(ui, net?.peerName ?: "Opponent", actions.onSendChat) { chatOpen = false }

    ui.undoRequest?.let {
        val peer = net?.peerName ?: LocalAppInfo.current.words.otherDevice
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Take back a move?") },
            text = { Text("$peer asks to take back their last move. If you allow it, it's their turn again.") },
            confirmButton = { TextButton(onClick = { actions.onAnswerUndo(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { actions.onAnswerUndo(false) }) { Text("Decline") } },
        )
    }

    if (ui.assistRequest) {
        val peer = net?.peerName ?: LocalAppInfo.current.words.otherDevice
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Allow hints?") },
            text = { Text("$peer asks to allow hints and the advantage bar for both of you, for the rest of this game.") },
            confirmButton = { TextButton(onClick = { actions.onAnswerAssist(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { actions.onAnswerAssist(false) }) { Text("Decline") } },
        )
    }

    if (ui.finished && !gameOverDismissed) {
        AlertDialog(
            onDismissRequest = { gameOverDismissed = true },
            title = { Text(resultText(ui)) },
            text = { Text(resultDetail(ui)) },
            confirmButton = {
                if (ui.mode == GameMode.Network && net?.status == NetState.Status.Connected) {
                    TextButton(onClick = { gameOverDismissed = true; actions.onRematch() }) { Text(if (net.isHost) "Rematch" else "Ask for rematch") }
                } else {
                    TextButton(onClick = { gameOverDismissed = true; actions.onHome() }) { Text("New game") }
                }
            },
            dismissButton = {
                Row {
                    if (ui.canUndo && ui.resignedColor == null) TextButton(onClick = { gameOverDismissed = true; actions.onUndo() }) { Text("Undo") }
                    TextButton(onClick = { gameOverDismissed = true }) { Text("Look at board") }
                }
            },
        )
    }
}

private fun statusText(ui: GameUi): String {
    val snap = ui.snapshot
    if (ui.pendingMove) return "Confirm your move?"
    if (ui.finished) return resultText(ui)
    val color = colorName(snap.currentColor)
    return when {
        ui.aiThinking -> if (ui.aiDepth > 0) "Computer thinking (depth ${ui.aiDepth})" else "Computer thinking…"
        ui.mode == GameMode.PassAndPlay -> "$color to move · turn ${snap.currentTurn / 2 + 1}"
        ui.isLocalTurn -> "Your move ($color)"
        ui.mode == GameMode.Network -> "Waiting for $color…"
        else -> "$color to move"
    }
}

private fun resultText(ui: GameUi): String {
    ui.resignedColor?.let { c ->
        val winner = 1 - c
        return if (ui.mode != GameMode.PassAndPlay && winner in ui.localColors) "You win!" else if (ui.mode != GameMode.PassAndPlay) "You resigned" else "${colorName(winner)} wins"
    }
    return when (ui.snapshot.boardState) {
        BoardState.Draw -> "Draw"
        BoardState.WhiteWins, BoardState.BlackWins -> {
            val winner = if (ui.snapshot.boardState == BoardState.WhiteWins) PlayerColor.White else PlayerColor.Black
            when {
                ui.mode == GameMode.PassAndPlay -> "${colorName(winner)} wins"
                winner in ui.localColors -> "You win!"
                else -> "You lose"
            }
        }
        else -> ""
    }
}

private fun resultDetail(ui: GameUi): String {
    ui.resignedColor?.let { return "${colorName(it)} resigned." }
    return when (ui.snapshot.boardState) {
        BoardState.Draw -> "Both Queen Bees are surrounded."
        BoardState.WhiteWins -> "Black's Queen Bee is surrounded."
        BoardState.BlackWins -> "White's Queen Bee is surrounded."
        else -> ""
    }
}

/** The pieces a player has not placed yet, one tile per bug type with a count. */
@Composable
private fun HandTray(ui: GameUi, color: Int, onPiece: (Int) -> Unit, onHelp: (Int) -> Unit, vertical: Boolean, modifier: Modifier) {
    val snap = ui.snapshot
    val hand = snap.hands[color]
    val groups = hand.groupBy { Enums.getBugType(it) }.toSortedMap()
    val myTurn = snap.currentColor == color && ui.isLocalTurn && !ui.aiThinking
    val dark = isSystemInDarkTheme()
    val active = snap.currentColor == color && !snap.gameOver

    val content: @Composable (tile: androidx.compose.ui.unit.Dp) -> Unit = { tile ->
        if (groups.isEmpty()) {
            Text("All pieces placed", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        }
        for ((bugType, pieces) in groups) {
            // The piece that would be placed: the one the rules allow (pieces of a type go in order)
            val playable = pieces.firstOrNull { pn -> snap.validMoves.any { it.pieceName == pn } }
            val shown = playable ?: pieces.first()
            val isSelected = ui.selected != null && ui.selected in pieces
            val enabled = myTurn && playable != null
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) Color(0x55F0B429) else Color.Transparent,
                border = if (isSelected) BorderStroke(2.dp, Color(0xFFF0B429)) else null,
                modifier = Modifier
                    .padding(3.dp)
                    // Long-press: how this bug moves (any time, whoever's turn it is)
                    .combinedClickable(
                        onClickLabel = if (enabled) "Select" else null,
                        onLongClickLabel = "How it moves",
                        onLongClick = { onHelp(bugType) },
                        onClick = { if (enabled) onPiece(shown) },
                    )
                    .semantics { contentDescription = "${colorName(color)} ${bugName(bugType)}, ${pieces.size} in hand" },
            ) {
                Box(Modifier.size(tile), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(tile * 0.9f)) {
                        drawPiece(shown, center, size.minDimension / 2f, alpha = if (enabled || !myTurn) 1f else 0.4f, darkTheme = dark)
                    }
                    if (pieces.size > 1) {
                        Text(
                            "×${pieces.size}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp),
                        )
                    }
                }
            }
        }
    }

    Surface(
        modifier = modifier,
        tonalElevation = if (active) 3.dp else 0.dp,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surface,
    ) {
        if (vertical) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(trayLabel(ui, color), style = MaterialTheme.typography.labelMedium)
                content(56.dp)
            }
        } else {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                Text(trayLabel(ui, color), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Shrink the tiles so every bug type fits on one row (6 dp padding per tile)
                    val count = maxOf(groups.size, 1)
                    val tile = minOf(56.dp, maxWidth / count - 6.dp).coerceAtLeast(36.dp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { content(tile) }
                }
            }
        }
    }
}

private fun trayLabel(ui: GameUi, color: Int): String {
    val name = colorName(color)
    return when (ui.mode) {
        GameMode.PassAndPlay -> name
        GameMode.VsAi -> if (color in ui.localColors) "You ($name)" else "Computer ($name)"
        GameMode.Network -> if (color in ui.localColors) "You ($name)" else "Opponent ($name)"
    }
}

private const val ALL_BUGS = -1

/** The engine's estimate of who is ahead: White's share of the bar, with a short label. */
@Composable
private fun AdvantageBar(ui: GameUi) {
    val a = ui.advantage
    val whiteShare = ((a?.white ?: 0.0) + 1.0) / 2.0
    val label = when {
        a == null -> "Estimating…"
        a.forcedWinner != null -> "${colorName(a.forcedWinner)} can force a win"
        kotlin.math.abs(a.white) < 0.15 -> "About even"
        a.white > 0.7 -> "White well ahead"
        a.white > 0 -> "White ahead"
        a.white < -0.7 -> "Black well ahead"
        else -> "Black ahead"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .semantics { contentDescription = "Advantage: $label" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Color(0xFF2B2B2B))
            drawRect(Color(0xFFF4EEDD), size = size.copy(width = (size.width * whiteShare).toFloat()))
            drawLine(Color(0xFFB0A890), androidx.compose.ui.geometry.Offset(size.width / 2, 0f), androidx.compose.ui.geometry.Offset(size.width / 2, size.height), 1f)
        }
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

/** The chat with the other player in a network game. */
@Composable
private fun ChatDialog(ui: GameUi, peer: String, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(ui.chat.size) { if (ui.chat.isNotEmpty()) listState.scrollToItem(ui.chat.size - 1) }
    val send = {
        if (text.isNotBlank()) {
            onSend(text)
            text = ""
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat with $peer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.chat.isEmpty()) Text("No messages yet.", style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 320.dp).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ui.chat) { c ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (c.mine) Arrangement.End else Arrangement.Start) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (c.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.widthIn(max = 260.dp),
                            ) {
                                Text(c.text, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                if (ui.online) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it.take(io.github.sergiodavies.bughex.net.Message.MAX_CHAT_LENGTH) },
                            placeholder = { Text("Message") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = send, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                    }
                } else {
                    Text("Not connected: messages can be sent once ${LocalAppInfo.current.words.otherDevice} is back.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
