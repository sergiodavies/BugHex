// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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
    private val platform = DesktopPlatform(PropertiesStore(File(dir, "settings.properties")), File(dir, "settings-games"))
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
        rule.onNodeWithText("Change").performClick()
        rule.onNodeWithText("Advanced").performClick()
        rule.onNodeWithText("Installation id").assertExists()
        shot("desktop-12-name-and-id")
        rule.onNodeWithText("Cancel").performClick()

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
        rule.onNodeWithText("Continue: two players on this computer").assertExists()
        rule.onNodeWithText("Saved games (1)").assertExists()
        shot("desktop-09-home-continue")

        // The saved games list: the game left above, with its details
        rule.onNodeWithText("Saved games (1)").performClick()
        rule.waitUntil(5_000) { game.screen.value == Screen.SavedGames }
        rule.onNodeWithText("Two players on this computer").assertExists()
        shot("desktop-10-saved-games")
        rule.onNodeWithText("Two players on this computer").performClick()
        rule.waitUntil(5_000) { game.screen.value == Screen.Game }
        assertEquals(STACKED_GAME, game.ui.value.snapshot.gameString)
        rule.runOnIdle { assertTrue(back.onBack()) }
        rule.waitUntil(5_000) { game.screen.value == Screen.Home }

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

    /** The saved games list with one game of each kind, and deleting one. */
    @Test
    fun savedGamesOfEachKind() {
        val store = io.github.sergiodavies.bughex.game.SavedGames(PropertiesStore(File(dir, "settings.properties")), File(dir, "settings-games"))
        val t = System.currentTimeMillis()
        store.put(io.github.sergiodavies.bughex.game.SavedGame("a", GameMode.VsAi, "Base+MLP;InProgress;White[3];wS1;bA1 wS1/;wQ -wS1;bQ bA1/", setOf(0), AiLevel.Hard, t, t - 86_400_000))
        store.put(io.github.sergiodavies.bughex.game.SavedGame("b", GameMode.Network, STACKED_GAME, setOf(1), AiLevel.Medium, t, t - 3_600_000,
            transport = io.github.sergiodavies.bughex.game.Transport.Wifi, isHost = false, peerName = "BugHex lagrange", lastAddress = "10.0.0.5", lastPort = 47474))
        store.put(io.github.sergiodavies.bughex.game.SavedGame("c", GameMode.Network, "Base;InProgress;White[2];wG1;bG1 wG1-", setOf(0), AiLevel.Medium, t, t,
            transport = io.github.sergiodavies.bughex.game.Transport.Bluetooth, isHost = true, peerName = "Zenfone 8 Flip"))
        val fresh = GameController(scope, DesktopPlatform(PropertiesStore(File(dir, "settings.properties")), File(dir, "settings-games")))
        rule.setContent { DesktopContent(fresh, platform, back) }
        rule.onNodeWithText("Continue: host the game with Zenfone 8 Flip again").assertExists()
        rule.onNodeWithText("Saved games (3)").performClick()
        rule.onNodeWithText("With BugHex lagrange").assertExists()
        rule.onNodeWithText("Against the computer (Hard)").assertExists()
        shot("desktop-11-saved-games-kinds")

        rule.onNodeWithContentDescription("Delete Against the computer (Hard)").performClick()
        rule.onNodeWithText("Delete this game?").assertExists()
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntil(5_000) { fresh.savedGames.value.size == 2 }
        assertEquals(listOf("c", "b"), fresh.savedGames.value.map { it.id })
        fresh.dispose()
    }

    /** The player's hosts and recent ones on the join screen: join, add, edit, save a recent one. */
    @Test
    fun knownAndRecentHosts() {
        val joined = ArrayList<io.github.sergiodavies.bughex.game.KnownHost>()
        val saved = ArrayList<Pair<io.github.sergiodavies.bughex.game.KnownHost, io.github.sergiodavies.bughex.game.KnownHost?>>()
        val home = io.github.sergiodavies.bughex.game.KnownHost("Study PC (ZeroTier)", "172.16.0.1", 47474)
        val recent = io.github.sergiodavies.bughex.game.KnownHost("Zenfone 8 Flip", "172.16.0.23", 47474)
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface {
                        io.github.sergiodavies.bughex.ui.JoinWifiLobby(
                            net = null,
                            discover = { _ -> io.github.sergiodavies.bughex.game.Stoppable {} },
                            onJoin = { _, _ -> },
                            onCancel = {},
                            knownHosts = listOf(home),
                            recentHosts = listOf(recent, home),
                            onJoinHost = { joined.add(it) },
                            onSaveHost = { h, r -> saved.add(h to r) },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Study PC (ZeroTier)").assertExists()
        rule.onNodeWithText("Recent").assertExists()
        assertEquals(1, rule.onAllNodesWithText("172.16.0.1:47474").fetchSemanticsNodes().size) // not repeated under Recent
        shot("desktop-13-hosts")

        rule.onNodeWithText("Study PC (ZeroTier)").performClick()
        rule.runOnIdle { assertEquals(listOf(home), joined) }

        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals<List<Pair<io.github.sergiodavies.bughex.game.KnownHost, io.github.sergiodavies.bughex.game.KnownHost?>>>(listOf(recent to null), saved) }

        rule.onNodeWithText("Add host").performClick()
        rule.onNodeWithText("Add a host").assertExists()
        shot("desktop-14-add-host")
    }

    /** Reordering the player's hosts with the arrows; a tap doesn't join while reordering. */
    @Test
    fun reorderingHosts() {
        val list = androidx.compose.runtime.mutableStateListOf(
            io.github.sergiodavies.bughex.game.KnownHost("Study PC", "172.16.0.1", 47474),
            io.github.sergiodavies.bughex.game.KnownHost("Kitchen tablet", "172.16.0.7", 47474),
            io.github.sergiodavies.bughex.game.KnownHost("Zenfone 8 Flip", "172.16.0.23", 47474),
        )
        var joins = 0
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface {
                        io.github.sergiodavies.bughex.ui.JoinWifiLobby(
                            net = null,
                            discover = { _ -> io.github.sergiodavies.bughex.game.Stoppable {} },
                            onJoin = { _, _ -> },
                            onCancel = {},
                            knownHosts = list.toList(),
                            onJoinHost = { joins++ },
                            onMoveHost = { h, by ->
                                val from = list.indexOf(h)
                                val to = (from + by).coerceIn(0, list.size - 1)
                                list.add(to, list.removeAt(from))
                            },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Reorder").performClick()
        rule.onNodeWithContentDescription("Move Study PC up").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Move Zenfone 8 Flip down").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Move Zenfone 8 Flip up").performClick()
        rule.onNodeWithContentDescription("Move Zenfone 8 Flip up").performClick()
        rule.runOnIdle { assertEquals(listOf("Zenfone 8 Flip", "Study PC", "Kitchen tablet"), list.map { it.name }) }
        rule.onNodeWithText("Study PC").performClick()
        rule.runOnIdle { assertEquals(0, joins) }
        shot("desktop-15-reorder-hosts")
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithText("Add host").assertExists()
        rule.onNodeWithText("Study PC").performClick()
        rule.runOnIdle { assertEquals(1, joins) }
    }

    /** A host with addresses on two networks: the player can join through any of them. */
    @Test
    fun joiningAHostWithSeveralAddresses() {
        var joined: List<String>? = null
        val peer = io.github.sergiodavies.bughex.net.LanPeer("BugHex lagrange", listOf("192.168.240.3", "10.0.0.5"), 47474, "id", gameId = "g1")
        val mine = io.github.sergiodavies.bughex.game.SavedGame("g1", GameMode.Network, "Base;InProgress;White[2];wG1;bG1 wG1-", setOf(1), created = 0, updated = 0)
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface {
                        io.github.sergiodavies.bughex.ui.JoinWifiLobby(
                            net = null,
                            discover = { report -> report(listOf(peer)); io.github.sergiodavies.bughex.game.Stoppable {} },
                            onJoin = { addresses, port -> assertEquals(47474, port); joined = addresses },
                            onCancel = {},
                            savedGames = mapOf("g1" to mine),
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Your hosts").assertExists()
        rule.onNodeWithText("192.168.240.3:47474").assertExists()
        rule.onNodeWithText("10.0.0.5:47474").assertExists()
        shot("desktop-08-join-choose-address")

        // Picking an address joins through that one only
        rule.onNodeWithText("10.0.0.5:47474").performClick()
        rule.runOnIdle { assertEquals(listOf("10.0.0.5"), joined) }

        // Tapping the game tries them all, recommended first
        rule.onNodeWithText("BugHex lagrange · your saved game (2 moves)").performClick()
        rule.runOnIdle { assertEquals(setOf("192.168.240.3", "10.0.0.5"), joined!!.toSet()) }
    }

    /** Extreme on a phone-wide screen: the five levels fit, the time is checked, then "Move now". */
    @Test
    fun extremeLevel() {
        var started: io.github.sergiodavies.bughex.ui.StartRequest? = null
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface(androidx.compose.ui.Modifier.width(360.dp)) {
                        io.github.sergiodavies.bughex.ui.HomeScreen(
                            latestGame = null, savedCount = 0, onContinue = {}, onSavedGames = {},
                            onStart = { started = it }, extremeSeconds = 45,
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Extreme").performClick()
        rule.onNodeWithText("45").assertExists()
        rule.onNodeWithText("45 s a move").assertExists()
        rule.onNodeWithText("45").performTextReplacement("0")
        rule.onNodeWithText("Start").assertIsNotEnabled()
        rule.onNodeWithText("0").performTextReplacement("90")
        rule.onNodeWithText("1 min 30 s a move").assertExists()
        shot("desktop-16-extreme-level")
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertEquals(io.github.sergiodavies.bughex.ui.StartRequest.VsAi(io.github.sergiodavies.bughex.game.Expansions(), 0, AiLevel.Extreme, 90), (started as io.github.sergiodavies.bughex.ui.StartRequest.VsAi).copy(humanColor = 0)) }
    }

    @Test
    fun movingNowAtTheExtremeLevel() {
        rule.setContent { DesktopContent(game, platform, back) }
        onUi { game.startVsAi(io.github.sergiodavies.bughex.game.Expansions(), 1, AiLevel.Extreme, 600) }
        rule.waitUntil(5_000) { game.ui.value.aiThinking && game.ui.value.aiDepth >= 2 }
        rule.onNodeWithText("Thinking up to 10 min a move").assertExists()
        shot("desktop-17-move-now")
        rule.onNodeWithText("Move now").performClick()
        rule.waitUntil(5_000) { game.ui.value.snapshot.currentTurn == 1 && !game.ui.value.aiThinking }
        rule.onNodeWithText("Move now").assertDoesNotExist()
    }

    /** Two players on one device: the move waits for Confirm, with the advantage bar shown. */
    @Test
    fun confirmingAMoveWithTheAdvantageBar() {
        rule.setContent { DesktopContent(game, platform, back) }
        onUi { game.loadGame(STACKED_GAME, GameMode.PassAndPlay) }
        onUi { game.setShowAdvantage(true) }
        rule.waitUntil(10_000) { game.ui.value.advantage != null }
        onUi {
            val m = game.ui.value.snapshot.validMoves.first { it.source.stack < 0 }
            game.onHandPieceTapped(m.pieceName)
            game.onHexTapped(m.destination.q, m.destination.r)
        }
        rule.waitUntil(10_000) { game.ui.value.pendingMove && game.ui.value.advantage != null }
        rule.onNodeWithText("Confirm").assertExists() // landscape: under the player's tray
        shot("desktop-18-confirm-and-advantage")
        rule.onNodeWithText("Take back").performClick()
        rule.waitUntil(5_000) { !game.ui.value.pendingMove }
        rule.onNodeWithText("Confirm").assertDoesNotExist()
    }

    /** How bugs move: from the menu, and by long-pressing a piece in the tray. */
    @Test
    fun howBugsMove() {
        rule.setContent { DesktopContent(game, platform, back) }
        onUi { game.startPassAndPlay(io.github.sergiodavies.bughex.game.Expansions()) }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("How bugs move").performClick()
        rule.onNodeWithText("Pillbug").assertExists()
        shot("desktop-21-how-bugs-move")
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithContentDescription("White Grasshopper, 3 in hand").performTouchInput { longClick() }
        rule.onNodeWithText("Grasshopper").assertExists()
        rule.onNodeWithText("Pillbug").assertDoesNotExist()
        shot("desktop-22-grasshopper")
    }

    /** A network game seen from the host: chat, and the guest asking to take back a move. */
    @Test
    fun chatAndUndoRequestInANetworkGame() {
        val guestScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val guest = GameController(guestScope, DesktopPlatform(PropertiesStore(File(dir, "guest.properties")), File(dir, "guest-games")))
        try {
            rule.setContent { DesktopContent(game, platform, back) }
            onUi { game.setDeviceName("Study PC") }
            onUi { guest.setDeviceName("Zenfone 8 Flip") }
            onUi { game.hostWifi(io.github.sergiodavies.bughex.game.Expansions(), io.github.sergiodavies.bughex.game.HostColorChoice.White) }
            val port = game.net.value!!.port
            onUi { guest.joinWifi("127.0.0.1", port) }
            rule.waitUntil(15_000) { game.screen.value == Screen.Game && game.ui.value.online && guest.ui.value.online }

            onUi { guest.sendChat("Hi! Ready when you are") }
            rule.waitUntil(5_000) { game.ui.value.unreadChat == 1 }
            rule.onNodeWithContentDescription("Chat").performClick()
            rule.onNodeWithText("Message").performTextReplacement("Let's go. No mercy for your Queen")
            rule.onNodeWithContentDescription("Send").performClick()
            rule.waitUntil(5_000) { guest.ui.value.chat.size == 2 }
            shot("desktop-19-chat")
            rule.onNodeWithText("Close").performClick()

            // Host moves, guest moves, guest asks to take it back
            fun place(c: GameController, piece: Int) = onUi {
                c.onHandPieceTapped(piece)
                val d = c.ui.value.targets.first().destination
                c.onHexTapped(d.q, d.r)
                c.confirmMove()
            }
            place(game, io.github.sergiodavies.bughex.engine.PieceName.wS1)
            rule.waitUntil(5_000) { guest.ui.value.snapshot.currentTurn == 1 }
            place(guest, io.github.sergiodavies.bughex.engine.PieceName.bG1)
            rule.waitUntil(5_000) { game.ui.value.snapshot.currentTurn == 2 }
            onUi { guest.undo() }
            rule.waitUntil(5_000) { game.ui.value.undoRequest == 1 }
            rule.onNodeWithText("Take back a move?").assertExists()
            shot("desktop-20-undo-request")
            rule.onNodeWithText("Allow").performClick()
            rule.waitUntil(5_000) { guest.ui.value.snapshot.currentTurn == 1 && game.ui.value.snapshot.currentTurn == 1 }
        } finally {
            onUi { guest.dispose() }
            guestScope.cancel()
        }
    }

    @Test
    fun recordScreen() {
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(io.github.sergiodavies.bughex.ui.LocalAppInfo provides desktopAppInfo) {
                io.github.sergiodavies.bughex.ui.BugHexTheme {
                    androidx.compose.material3.Surface {
                        io.github.sergiodavies.bughex.ui.RecordScreen(
                            listOf(
                                io.github.sergiodavies.bughex.game.Tally("ai:Medium", "Medium", 7, 2, 0),
                                io.github.sergiodavies.bughex.game.Tally("ai:Hard", "Hard", 3, 6, 1),
                                io.github.sergiodavies.bughex.game.Tally("ai:Extreme", "Extreme", 0, 2, 0),
                                io.github.sergiodavies.bughex.game.Tally("player:k3x9", "Zenfone 8 Flip", 5, 4, 1),
                                io.github.sergiodavies.bughex.game.Tally("player:p7q2", "Study PC", 2, 3, 0),
                            ),
                            onReset = {}, onBack = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("All games").assertExists()
        shot("desktop-23-record")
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
        val saved = io.github.sergiodavies.bughex.game.SavedGames(PropertiesStore(File(dir, "settings.properties")), File(dir, "settings-games")).list()
        assertEquals(1, saved.size)
        assertEquals(game.ui.value.snapshot.gameString, saved[0].gameString)
        assertEquals(GameMode.VsAi, saved[0].mode)
        assertEquals(setOf(0), saved[0].localColors)
    }
}
