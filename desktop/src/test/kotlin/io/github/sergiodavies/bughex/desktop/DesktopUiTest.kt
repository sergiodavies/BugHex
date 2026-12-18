// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.sergiodavies.bughex.game.AiLevel
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.game.GameMode
import io.github.sergiodavies.bughex.game.Screen
import io.github.sergiodavies.bughex.ui.BackDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val STACKED_GAME =
    "Base+MLP;InProgress;Black[13];wB1;bL /wB1;wQ wB1-;bQ -bL;wA1 \\wB1;bM bQ\\;wA1 bM\\;bA1 /bQ;wA2 wA1-;bA1 wA2\\;wM \\wQ;bP /bQ;wA3 -wM;bA2 -bP;wA3 -bA2;bA3 /bP;wM wB1;bB1 -bQ;wM bL;bS1 /bA1;wP wQ\\;bS1 -wA1;wB2 /wQ;bQ bB1/;wM bM"

/** The desktop window's content rendered off screen: checks the screens work and saves screenshots. */
@OptIn(ExperimentalTestApi::class)
class DesktopUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val dir: File = Files.createTempDirectory("bughex-ui").toFile()
    private val platform = DesktopPlatform(PropertiesStore(File(dir, "settings.properties")))
    private val game = GameController(scope, platform)
    private val back = BackDispatcher()

    @After
    fun cleanUp() {
        game.dispose()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val out = File(System.getProperty("bughex.screenshots") ?: "build/screenshots").apply { mkdirs() }
        // The last root is the top-most (a dialog, if one is open)
        val roots = rule.onAllNodes(isRoot()).fetchSemanticsNodes()
        val node: SemanticsNodeInteraction = rule.onAllNodes(isRoot())[roots.size - 1]
        ImageIO.write(node.captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    private fun onUi(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @Test
    fun screens() {
        rule.setContent { DesktopContent(game, platform, back) }

        rule.onNodeWithText("Same computer").assertExists()
        shot("desktop-01-home")

        rule.onNodeWithText("Two devices").performClick()
        rule.onNodeWithText("Host a game").assertExists()
        assertEquals(0, rule.onAllNodesWithText("Bluetooth").fetchSemanticsNodes().size) // no Bluetooth on computers
        shot("desktop-02-network")

        onUi { assertTrue(game.loadGame(STACKED_GAME, GameMode.PassAndPlay)) }
        rule.waitUntil(5_000) { game.screen.value == Screen.Game }
        shot("desktop-03-game")

        // Select a piece in hand: the board shows where it can go
        rule.onNodeWithContentDescription("Black Spider, 1 in hand").performClick()
        rule.waitUntil(5_000) { game.ui.value.selected != null }
        shot("desktop-04-selected")

        // Escape (the back action) leaves the game; it stays saved
        rule.runOnIdle { assertTrue(back.onBack()) }
        rule.waitUntil(5_000) { game.screen.value == Screen.Home }
        rule.onNodeWithText("Continue game").assertExists()

        // Hosting: the address on the main network is shown first, the others after it
        onUi { game.hostWifi(io.github.sergiodavies.bughex.game.Expansions(), io.github.sergiodavies.bughex.game.HostColorChoice.White); game.openLobby() }
        rule.waitUntil(5_000) { game.screen.value == Screen.Lobby }
        rule.onNodeWithText("If it doesn't, join by address:").assertExists()
        shot("desktop-07-hosting")
        rule.runOnIdle { assertTrue(back.onBack()) }
        rule.waitUntil(5_000) { game.screen.value == Screen.Home }

        rule.onAllNodesWithText("About and licences").onFirst().performClick()
        rule.onNodeWithText("Read the GNU GPL").assertExists()
        shot("desktop-05-about")
    }

    /** A host with addresses on two networks: the player can join through any of them. */
    @Test
    fun joiningAHostWithSeveralAddresses() {
        var joined: List<String>? = null
        val peer = io.github.sergiodavies.bughex.net.LanPeer("BugHex lagrange", listOf("192.168.240.3", "10.0.0.5"), 47474, "id")
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface {
                        io.github.sergiodavies.bughex.ui.JoinWifiLobby(
                            net = null,
                            discover = { report -> report(listOf(peer)); io.github.sergiodavies.bughex.game.Stoppable {} },
                            onJoin = { addresses, port -> assertEquals(47474, port); joined = addresses },
                            onCancel = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("192.168.240.3:47474").assertExists()
        rule.onNodeWithText("10.0.0.5:47474").assertExists()
        shot("desktop-08-join-choose-address")

        // Picking an address joins through that one only
        rule.onNodeWithText("10.0.0.5:47474").performClick()
        rule.runOnIdle { assertEquals(listOf("10.0.0.5"), joined) }

        // Tapping the game tries them all, recommended first
        rule.onNodeWithText("BugHex lagrange").performClick()
        rule.runOnIdle { assertEquals(setOf("192.168.240.3", "10.0.0.5"), joined!!.toSet()) }
    }

    @Test
    fun playAgainstTheComputer() {
        rule.setContent { DesktopContent(game, platform, back) }
        rule.onNodeWithText("Start").performClick()
        rule.waitUntil(5_000) { game.screen.value == Screen.Game }
        assertEquals(GameMode.VsAi, game.ui.value.mode)
        assertEquals(AiLevel.Medium, game.ui.value.aiLevel)

        rule.onNodeWithContentDescription("White Spider, 2 in hand").performClick()
        onUi { game.onHexTapped(0, 0) }
        rule.waitUntil(20_000) { game.ui.value.snapshot.currentTurn == 2 && !game.ui.value.aiThinking }
        shot("desktop-06-vs-computer")

        // Saved where the next start of the app finds it
        val saved = PropertiesStore(File(dir, "settings.properties"))
        assertEquals(game.ui.value.snapshot.gameString, saved.getString("game"))
        assertEquals("VsAi", saved.getString("mode"))
    }
}
