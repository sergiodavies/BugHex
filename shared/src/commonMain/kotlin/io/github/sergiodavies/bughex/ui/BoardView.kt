// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.Move
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.engine.Position
import io.github.sergiodavies.bughex.game.BoardSnapshot
import kotlin.math.pow

private val TargetColor = Color(0xFF2FA35B)
private val SelectColor = Color(0xFFF0B429)
private val LastMoveColor = Color(0xFF4A90D9)
private val HintColor = Color(0xFFB04AD9)
private val DangerColor = Color(0xFFD9483B)

/**
 * The board: pinch (or the mouse wheel) to zoom, drag to pan, tap to select and move. It fits itself to the pieces
 * until the player zooms or pans, and again whenever [fitRequest] changes.
 */
@Composable
fun BoardView(
    snapshot: BoardSnapshot,
    selected: Int?,
    targets: List<Move>,
    hint: Move?,
    fitRequest: Int,
    darkTheme: Boolean,
    onTap: (q: Int, r: Int) -> Unit,
    onLongPress: (q: Int, r: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(60f) } // pixels per hex radius
    var offset by remember { mutableStateOf(Offset.Zero) }
    var autoFit by remember { mutableStateOf(true) }
    val textMeasurer = rememberTextMeasurer()

    LaunchedEffect(fitRequest) { autoFit = true }

    // The latest board and targets, for the gesture handlers, which are created once and outlive
    // recompositions. (Keep data here, not function references: Kotlin treats references to the
    // same local function as equal, so Compose would keep the stale one.)
    val latestSnapshot by rememberUpdatedState(snapshot)
    val latestTargets by rememberUpdatedState(targets)

    // Fit the pieces (and the cells the selected piece can reach) into the view.
    fun computeFit(snap: BoardSnapshot, tg: List<Move>): Pair<Float, Offset> {
        if (viewSize.width == 0 || viewSize.height == 0) return Pair(scale, offset)
        val cells = ArrayList<Pair<Int, Int>>()
        snap.stacks.forEach { cells.add(it.q to it.r) }
        tg.forEach { cells.add(it.destination.q to it.destination.r) }
        if (cells.isEmpty()) cells.add(0 to 0)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for ((q, r) in cells) {
            val c = Hex.center(q, r, 1f)
            minX = minOf(minX, c.x - 1f); maxX = maxOf(maxX, c.x + 1f)
            minY = minOf(minY, c.y - Hex.SQRT3 / 2); maxY = maxOf(maxY, c.y + Hex.SQRT3 / 2)
        }
        // A margin of about one hex on each side, so there is room to place pieces around the edge
        val w = (maxX - minX) + 3f
        val h = (maxY - minY) + 3f
        val s = minOf(viewSize.width / w, viewSize.height / h).coerceIn(14f, 110f)
        return Pair(s, Offset(viewSize.width / 2f - (minX + maxX) / 2f * s, viewSize.height / 2f - (minY + maxY) / 2f * s))
    }

    /** The transform in use: the fitted one while auto-fitting, otherwise the player's. Always current. */
    fun transform(): Pair<Float, Offset> = if (autoFit) computeFit(latestSnapshot, latestTargets) else Pair(scale, offset)

    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    fun zoomAndPan(centroid: Offset, pan: Offset, zoom: Float) {
        if (autoFit) {
            // Take over from the fitted view
            val (s, o) = transform()
            scale = s
            offset = o
            autoFit = false
        }
        val newScale = (scale * zoom).coerceIn(12f, 220f)
        val f = newScale / scale
        // Zoom around the fingers' centroid (or the mouse pointer), then pan
        offset = (offset - centroid) * f + centroid + pan
        scale = newScale
    }

    fun toHex(p: Offset): Pair<Int, Int> {
        val (s, o) = transform()
        return Hex.fromPoint((p.x - o.x) / s, (p.y - o.y) / s, 1f)
    }

    Canvas(
        modifier = modifier
            .testTag("board")
            .semantics { contentDescription = "Board, ${snapshot.stacks.size} stacks in play" }
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ -> zoomAndPan(centroid, pan, zoom) }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { p -> val (q, r) = toHex(p); currentOnTap(q, r) },
                    onLongPress = { p -> val (q, r) = toHex(p); currentOnLongPress(q, r) },
                )
            }
            .pointerInput(Unit) {
                // Mouse: the wheel zooms around the pointer, the right button shows a stack like a long press.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        when {
                            event.type == PointerEventType.Scroll -> {
                                val dy = change.scrollDelta.y
                                if (dy != 0f) {
                                    zoomAndPan(change.position, Offset.Zero, 1.15f.pow(-dy.coerceIn(-3f, 3f)))
                                    change.consume()
                                }
                            }
                            event.type == PointerEventType.Press && event.buttons.isSecondaryPressed -> {
                                val (q, r) = toHex(change.position)
                                currentOnLongPress(q, r)
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        val (scale, offset) = transform()
        val radius = scale
        fun screen(q: Int, r: Int): Offset = Hex.center(q, r, scale) + offset

        // Faint grid around the hive, to show where pieces can go
        val gridColor = if (darkTheme) Color(0x22FFFFFF) else Color(0x1A000000)
        val ring = HashSet<Pair<Int, Int>>()
        for (s in snapshot.stacks) for (d in 0 until 6) {
            val n = Position(s.q, s.r, 0).getNeighborAt(d)
            ring.add(n.q to n.r)
        }
        snapshot.stacks.forEach { ring.remove(it.q to it.r) }
        for ((q, r) in ring) drawPath(Hex.path(screen(q, r), radius * 0.94f), gridColor, style = Stroke(width = 1.5f))

        // Source of the last move
        snapshot.lastMove?.let { lm ->
            if (lm != Move.PassMove && lm.source.stack >= 0) {
                drawPath(Hex.path(screen(lm.source.q, lm.source.r), radius * 0.9f), LastMoveColor,
                    style = Stroke(width = radius * 0.06f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(radius * 0.18f, radius * 0.12f))))
            }
        }

        // Pieces, back to front so lower rows overlap upper ones correctly
        val sorted = snapshot.stacks.sortedWith(compareBy({ it.r + it.q / 2.0 }, { it.q }))
        for (s in sorted) {
            val c = screen(s.q, s.r)
            val h = s.pieces.size
            // Lower pieces peek out to the upper left, so stacks are visible
            for (i in 0 until h - 1) {
                val depth = (h - 1 - i).toFloat()
                drawPiece(s.pieces[i], c + Offset(-radius * 0.09f * depth, -radius * 0.11f * depth), radius, alpha = 0.95f, darkTheme = darkTheme)
            }
            drawPiece(s.top, c, radius, darkTheme = darkTheme)
            if (h > 1) drawBadge(textMeasurer, c + Offset(radius * 0.55f, -radius * 0.55f), radius, h.toString())
        }

        // Surrounded queens at the end of the game
        if (snapshot.gameOver) {
            for (queen in intArrayOf(PieceName.wQ, PieceName.bQ)) {
                val p = snapshot.positionOf(queen) ?: continue
                val neighbors = (0 until 6).count { d ->
                    val n = Position(p[0], p[1], 0).getNeighborAt(d)
                    snapshot.stacks.any { it.q == n.q && it.r == n.r }
                }
                if (neighbors == 6) drawPath(Hex.path(screen(p[0], p[1]), radius * 0.98f), DangerColor, style = Stroke(width = radius * 0.14f))
            }
        }

        // Last move destination
        snapshot.lastMove?.let { lm ->
            if (lm != Move.PassMove) {
                drawPath(Hex.path(screen(lm.destination.q, lm.destination.r), radius * 0.98f), LastMoveColor, style = Stroke(width = radius * 0.08f))
            }
        }

        // Hint (AI suggestion)
        hint?.let { hm ->
            if (hm != Move.PassMove) {
                val src = snapshot.positionOf(hm.pieceName)
                if (src != null) drawPath(Hex.path(screen(src[0], src[1]), radius), HintColor, style = Stroke(width = radius * 0.12f))
                val dc = screen(hm.destination.q, hm.destination.r)
                drawPath(Hex.path(dc, radius * 0.9f), HintColor.copy(alpha = 0.35f))
                drawPath(Hex.path(dc, radius * 0.9f), HintColor, style = Stroke(width = radius * 0.08f))
            }
        }

        // Selected piece on the board
        selected?.let { sel ->
            snapshot.positionOf(sel)?.let { p ->
                drawPath(Hex.path(screen(p[0], p[1]), radius), SelectColor, style = Stroke(width = radius * 0.14f))
            }
        }

        // Where the selected piece can go
        for (t in targets) {
            val c = screen(t.destination.q, t.destination.r)
            if (t.destination.stack > 0) {
                // Climbing onto a stack
                drawPath(Hex.path(c, radius * 0.86f), TargetColor, style = Stroke(width = radius * 0.12f))
                drawCircle(TargetColor, radius * 0.2f, c)
            } else {
                drawPath(Hex.path(c, radius * 0.86f), TargetColor.copy(alpha = 0.25f))
                drawPath(Hex.path(c, radius * 0.86f), TargetColor, style = Stroke(width = radius * 0.06f))
                drawCircle(TargetColor, radius * 0.16f, c)
            }
        }
    }
}

private fun DrawScope.drawBadge(tm: TextMeasurer, c: Offset, radius: Float, text: String) {
    val r = radius * 0.27f
    drawCircle(Color(0xFFF0B429), r, c)
    drawCircle(Color(0xFF3A2A05), r, c, style = Stroke(width = r * 0.15f))
    val layout = tm.measure(text, TextStyle(fontSize = (r * 1.2f / density).sp, fontWeight = FontWeight.Bold, color = Color(0xFF3A2A05)))
    drawText(layout, topLeft = c - Offset(layout.size.width / 2f, layout.size.height / 2f))
}

/** One-letter-plus-number name used in move lists and the stack popup ("Beetle 2"). */
fun pieceLabel(pieceName: Int): String {
    val num = Enums.getBugNum(pieceName)
    val name = io.github.sergiodavies.bughex.game.bugName(Enums.getBugType(pieceName))
    return if (num > 0 && Enums.getBugType(pieceName) != BugType.QueenBee) "$name $num" else name
}
