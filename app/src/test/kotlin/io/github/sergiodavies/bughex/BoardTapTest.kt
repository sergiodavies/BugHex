// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sergiodavies.bughex.engine.PieceName
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.GameViewModel
import io.github.sergiodavies.bughex.ui.Hex
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
/**
 * Regression test for taps landing on the wrong cell: selecting a piece refits the board to show
 * its targets, and the tap handler kept using the layout from before the refit.
 * Reported position: Spider, opponent's Ant to its north-east, Ant to its south, second opponent
 * Ant; then placing the Queen.
 */
class BoardTapTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[GameViewModel::class.java].game

    @Test fun tappingADrawnTargetPlacesThePieceThere() {
        val gs = "Base+MLP;InProgress;White[3];wS1;bA1 wS1/;wA1 wS1\\;bA2 bA1-"
        rule.runOnUiThread { vm.loadGame(gs, GameMode.VsAi, 0, AiLevel.Medium) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("White Queen Bee, 1 in hand").performClick()
        rule.waitForIdle()
        val targets = vm.ui.value.targets.map { it.destination.q to it.destination.r }
        assertEquals(5, targets.size)
        for ((tq, tr) in targets) {
            rule.runOnUiThread { vm.loadGame(gs, GameMode.VsAi, 0, AiLevel.Medium) }
            rule.waitForIdle()
            rule.onNodeWithContentDescription("White Queen Bee, 1 in hand").performClick()
            rule.waitForIdle()
            val ui = vm.ui.value
            // Same fit as BoardView.computeFit
            val node = rule.onNodeWithTag("board").fetchSemanticsNode()
            val w = node.size.width.toFloat(); val h = node.size.height.toFloat()
            val cells = ui.snapshot.stacks.map { it.q to it.r } + ui.targets.map { it.destination.q to it.destination.r }
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for ((q, r) in cells) { val c = Hex.center(q, r, 1f); minX = minOf(minX, c.x - 1f); maxX = maxOf(maxX, c.x + 1f); minY = minOf(minY, c.y - Hex.SQRT3 / 2); maxY = maxOf(maxY, c.y + Hex.SQRT3 / 2) }
            val s = minOf(w / ((maxX - minX) + 3f), h / ((maxY - minY) + 3f)).coerceIn(14f, 110f)
            val off = Offset(w / 2f - (minX + maxX) / 2f * s, h / 2f - (minY + maxY) / 2f * s)
            val p = Hex.center(tq, tr, s) + off
            rule.onNodeWithTag("board").performTouchInput { click(p) }
            rule.waitForIdle()
            val qp = vm.ui.value.snapshot.positionOf(PieceName.wQ)
            assertEquals("Tapped the cell drawn at ($tq,$tr)", listOf(tq, tr), qp?.toList())
        }
    }
}
