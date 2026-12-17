// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.Enums
import io.github.sergiodavies.bughex.engine.PlayerColor
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Flat-topped hex geometry for Mzinga's axial coordinates (Up = (0,-1), DownRight = (1,0), ...). */
object Hex {
    val SQRT3 = sqrt(3f)

    fun center(q: Int, r: Int, size: Float): Offset = Offset(size * 1.5f * q, size * SQRT3 * (r + q / 2f))

    /** Nearest hex (q, r) to a point, by cube rounding. */
    fun fromPoint(x: Float, y: Float, size: Float): Pair<Int, Int> {
        val qf = (2f / 3f * x) / size
        val rf = (-1f / 3f * x + SQRT3 / 3f * y) / size
        val sf = -qf - rf
        var q = Math.round(qf)
        var r = Math.round(rf)
        val s = Math.round(sf)
        val dq = kotlin.math.abs(q - qf)
        val dr = kotlin.math.abs(r - rf)
        val ds = kotlin.math.abs(s - sf)
        if (dq > dr && dq > ds) q = -r - s else if (dr > ds) r = -q - s
        return Pair(q, r)
    }

    fun path(center: Offset, radius: Float): Path = Path().apply {
        for (i in 0 until 6) {
            val a = Math.toRadians(60.0 * i)
            val x = center.x + radius * cos(a).toFloat()
            val y = center.y + radius * sin(a).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/** Colors of the pieces. The bug colors make types easy to tell apart at a glance. */
object PieceColors {
    val whiteTile = Color(0xFFF6F1E6)
    val whiteEdge = Color(0xFF8A8172)
    val blackTile = Color(0xFF2A2D31)
    val blackEdge = Color(0xFF0E1012)
    val blackEdgeOnDark = Color(0xFF8C939C)

    fun bug(bugType: Int): Color = when (bugType) {
        BugType.QueenBee -> Color(0xFFE0A526)
        BugType.Spider -> Color(0xFF9A6233)
        BugType.Beetle -> Color(0xFF8457B0)
        BugType.Grasshopper -> Color(0xFF4E9F2D)
        BugType.SoldierAnt -> Color(0xFF3478C2)
        BugType.Mosquito -> Color(0xFF9AA0A8)
        BugType.Ladybug -> Color(0xFFD23C31)
        BugType.Pillbug -> Color(0xFF2E9A97)
        else -> Color.Gray
    }
}

/** Draws one piece: a hex tile in the player's color with the bug drawn on it. */
fun DrawScope.drawPiece(pieceName: Int, center: Offset, radius: Float, alpha: Float = 1f, darkTheme: Boolean = false) {
    val white = Enums.getColor(pieceName) == PlayerColor.White
    val tile = Hex.path(center, radius * 0.94f)
    drawPath(tile, if (white) PieceColors.whiteTile else PieceColors.blackTile, alpha = alpha)
    // On a dark background Black's pieces need a light edge to stand out
    val edge = if (white) PieceColors.whiteEdge else if (darkTheme) PieceColors.blackEdgeOnDark else PieceColors.blackEdge
    drawPath(tile, edge, style = Stroke(width = radius * (if (!white && darkTheme) 0.09f else 0.07f)), alpha = alpha)
    drawBug(Enums.getBugType(pieceName), center, radius * 0.56f, alpha, outline = if (white) Color(0xFF3A342B) else Color(0xFF0B0C0D))
}

/**
 * Simple original bug drawings in a unit square scaled by [u] around [c].
 * Coordinates: x right, y down, roughly within [-1, 1].
 */
fun DrawScope.drawBug(bugType: Int, c: Offset, u: Float, alpha: Float = 1f, outline: Color = Color.Black) {
    val col = PieceColors.bug(bugType)
    fun p(x: Float, y: Float) = Offset(c.x + x * u, c.y + y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 0.11f, color: Color = col) =
        drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = u * w, cap = StrokeCap.Round, alpha = alpha)
    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, color: Color = col, style: androidx.compose.ui.graphics.drawscope.DrawStyle = Fill) =
        drawOval(color, topLeft = p(cx - rx, cy - ry), size = Size(2 * rx * u, 2 * ry * u), style = style, alpha = alpha)
    fun circle(cx: Float, cy: Float, rr: Float, color: Color = col) = drawCircle(color, rr * u, p(cx, cy), alpha = alpha)

    when (bugType) {
        BugType.QueenBee -> {
            // Wings
            oval(-0.48f, -0.38f, 0.42f, 0.26f, col.copy(alpha = 0.45f))
            oval(0.48f, -0.38f, 0.42f, 0.26f, col.copy(alpha = 0.45f))
            // Body with stripes
            oval(0f, 0.12f, 0.36f, 0.62f)
            line(-0.32f, 0.0f, 0.32f, 0.0f, 0.13f, outline)
            line(-0.3f, 0.3f, 0.3f, 0.3f, 0.13f, outline)
            circle(0f, -0.62f, 0.22f)
            // Crown
            val crown = Path().apply {
                moveTo(p(-0.2f, -0.86f).x, p(-0.2f, -0.86f).y)
                lineTo(p(-0.12f, -1.02f).x, p(-0.12f, -1.02f).y)
                lineTo(p(0f, -0.9f).x, p(0f, -0.9f).y)
                lineTo(p(0.12f, -1.02f).x, p(0.12f, -1.02f).y)
                lineTo(p(0.2f, -0.86f).x, p(0.2f, -0.86f).y)
                close()
            }
            drawPath(crown, col, alpha = alpha)
        }
        BugType.Spider -> {
            for (side in listOf(-1f, 1f)) {
                line(0.15f * side, -0.1f, 0.6f * side, -0.55f); line(0.6f * side, -0.55f, 0.75f * side, -0.9f)
                line(0.18f * side, 0f, 0.75f * side, -0.15f); line(0.75f * side, -0.15f, 0.95f * side, -0.4f)
                line(0.18f * side, 0.1f, 0.75f * side, 0.3f); line(0.75f * side, 0.3f, 0.95f * side, 0.6f)
                line(0.15f * side, 0.2f, 0.55f * side, 0.6f); line(0.55f * side, 0.6f, 0.65f * side, 0.95f)
            }
            circle(0f, -0.05f, 0.26f)
            circle(0f, 0.45f, 0.36f)
        }
        BugType.Beetle -> {
            for (side in listOf(-1f, 1f)) {
                line(0.45f * side, -0.25f, 0.8f * side, -0.45f)
                line(0.5f * side, 0.1f, 0.88f * side, 0.12f)
                line(0.45f * side, 0.45f, 0.78f * side, 0.7f)
            }
            circle(0f, -0.62f, 0.24f)
            oval(0f, 0.12f, 0.58f, 0.68f)
            line(0f, -0.5f, 0f, 0.78f, 0.08f, outline)
            line(-0.12f, -0.82f, -0.28f, -1.0f, 0.08f)
            line(0.12f, -0.82f, 0.28f, -1.0f, 0.08f)
        }
        BugType.Grasshopper -> {
            // Long body, big folded hind legs, antennae
            oval(0f, 0.1f, 0.22f, 0.78f)
            circle(0f, -0.72f, 0.2f)
            for (side in listOf(-1f, 1f)) {
                line(0.18f * side, 0.15f, 0.62f * side, -0.35f, 0.14f)
                line(0.62f * side, -0.35f, 0.5f * side, 0.85f, 0.11f)
                line(0.16f * side, -0.25f, 0.45f * side, -0.45f, 0.08f)
                line(0.08f * side, -0.88f, 0.35f * side, -1.08f, 0.06f)
            }
        }
        BugType.SoldierAnt -> {
            for (side in listOf(-1f, 1f)) {
                line(0.12f * side, -0.12f, 0.6f * side, -0.45f); line(0.6f * side, -0.45f, 0.72f * side, -0.7f)
                line(0.14f * side, 0f, 0.7f * side, 0.05f)
                line(0.12f * side, 0.1f, 0.6f * side, 0.45f); line(0.6f * side, 0.45f, 0.7f * side, 0.75f)
                line(0.08f * side, -0.72f, 0.38f * side, -1.0f, 0.07f)
            }
            circle(0f, -0.58f, 0.22f)
            circle(0f, -0.05f, 0.2f)
            oval(0f, 0.5f, 0.3f, 0.4f)
        }
        BugType.Mosquito -> {
            oval(-0.42f, -0.12f, 0.5f, 0.16f, col.copy(alpha = 0.5f))
            oval(0.42f, -0.12f, 0.5f, 0.16f, col.copy(alpha = 0.5f))
            for (side in listOf(-1f, 1f)) {
                line(0.06f * side, 0f, 0.7f * side, 0.55f, 0.06f)
                line(0.06f * side, 0.1f, 0.5f * side, 0.95f, 0.06f)
                line(0.06f * side, -0.1f, 0.85f * side, 0.2f, 0.06f)
            }
            oval(0f, 0.25f, 0.13f, 0.6f)
            circle(0f, -0.48f, 0.17f)
            line(0f, -0.6f, 0f, -1.05f, 0.06f) // proboscis
        }
        BugType.Ladybug -> {
            for (side in listOf(-1f, 1f)) {
                line(0.45f * side, -0.2f, 0.75f * side, -0.38f)
                line(0.52f * side, 0.12f, 0.85f * side, 0.14f)
                line(0.45f * side, 0.45f, 0.72f * side, 0.68f)
            }
            circle(0f, -0.58f, 0.26f, outline)
            circle(0f, 0.1f, 0.62f)
            line(0f, -0.48f, 0f, 0.72f, 0.07f, outline)
            for ((x, y) in listOf(-0.3f to -0.15f, 0.3f to -0.15f, -0.36f to 0.22f, 0.36f to 0.22f, -0.2f to 0.5f, 0.2f to 0.5f)) {
                circle(x, y, 0.1f, outline)
            }
        }
        BugType.Pillbug -> {
            oval(0f, 0.05f, 0.5f, 0.78f)
            for (y in listOf(-0.45f, -0.2f, 0.05f, 0.3f, 0.55f)) line(-0.42f, y, 0.42f, y, 0.06f, outline)
            for (side in listOf(-1f, 1f)) {
                line(0.15f * side, -0.75f, 0.35f * side, -1.02f, 0.07f)
                for (y in listOf(-0.3f, 0f, 0.3f)) line(0.48f * side, y, 0.66f * side, y + 0.05f, 0.07f)
            }
        }
    }
}
