// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.sergiodavies.bughex.game.GameController
import io.github.sergiodavies.bughex.ui.AppInfo
import io.github.sergiodavies.bughex.ui.BackDispatcher
import io.github.sergiodavies.bughex.ui.BugHexApp
import io.github.sergiodavies.bughex.ui.BugHexTheme
import io.github.sergiodavies.bughex.ui.LocalAppInfo
import io.github.sergiodavies.bughex.ui.LocalBackDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Version from the jar's resources (written by the build from the Android app's versionName). */
val appVersion: String by lazy {
    object {}.javaClass.getResourceAsStream("/bughex-version.txt")?.use { it.readBytes().decodeToString().trim() } ?: "dev"
}

val desktopAppInfo: AppInfo
    get() = AppInfo(
        version = appVersion,
        words = io.github.sergiodavies.bughex.game.DeviceWords.Computer,
        bluetooth = false,
        portDescription = "A port of Mzinga by Jon Thysell for Windows, Linux and Android: the rules engine and computer player are translated to Kotlin and checked move by move against the original. It plays games over the network with the Android version too.",
        extraLicences = listOf(
            "JmDNS (finding games on the network):" to "Apache License 2.0. Copyright 2003-2012 Arthur van Hoff, Rick Blair and the JmDNS contributors. https://github.com/jmdns/jmdns",
            "Compose Multiplatform, Skiko and Kotlin (user interface and runtime):" to "Apache License 2.0. Copyright JetBrains s.r.o. and contributors, and The Android Open Source Project. https://github.com/JetBrains/compose-multiplatform",
        ),
    )

fun loadIcon(): Painter? = object {}.javaClass.getResourceAsStream("/bughex-icon.png")?.use {
    BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap())
}

/** The app inside a window or a test: theme, platform information and the shared screens. */
@Composable
fun DesktopContent(game: GameController, platform: DesktopPlatform, back: BackDispatcher) {
    CompositionLocalProvider(LocalAppInfo provides desktopAppInfo, LocalBackDispatcher provides back) {
        BugHexTheme {
            Surface { BugHexApp(game, discover = platform::discoverLan) }
        }
    }
}

fun main(args: Array<String>) {
    if ("--check-network" in args) return checkNetwork()
    // --profile NAME: separate settings, installation id and saved games (for debugging, e.g. two copies on one computer)
    val profile = args.indexOf("--profile").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    if (profile != null && !DesktopDirs.isValidProfile(profile)) {
        System.err.println("BugHex: a profile name has letters, digits, - and _ only (1 to 32)")
        kotlin.system.exitProcess(2)
    }
    // The UI thread is Swing's; Dispatchers.Main runs there (kotlinx-coroutines-swing).
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val platform = DesktopPlatform(DesktopStore(DesktopDirs.forThisSystem(profile)))
    val game = GameController(scope, platform)
    val back = BackDispatcher()
    val icon = loadIcon()

    application {
        val state = rememberWindowState(size = DpSize(1000.dp, 780.dp))
        Window(
            onCloseRequest = {
                game.dispose()
                scope.cancel()
                exitApplication()
            },
            title = if (profile == null) "BugHex" else "BugHex ($profile)",
            icon = remember { icon },
            state = state,
            // Escape works like Android's back gesture: closes the lobby, leaves the game (it stays saved)
            onPreviewKeyEvent = { e -> e.key == Key.Escape && e.type == KeyEventType.KeyDown && back.onBack() },
        ) {
            window.minimumSize = java.awt.Dimension(420, 560)
            DesktopContent(game, platform, back)
        }
    }
}

/**
 * `BugHex --check-network`: prints what other devices would see, to help when a game isn't found.
 * Advertises a test game with mDNS and looks for it, as another device would.
 */
private fun checkNetwork() {
    println("BugHex $appVersion network check")
    val addresses = io.github.sergiodavies.bughex.net.TcpHost.interfaceAddresses()
    println("Addresses other devices can join: ${addresses.ifEmpty { listOf("none (not on a network?)") }.joinToString()}")
    io.github.sergiodavies.bughex.net.LanAddresses.primaryAddress()?.let { println("Main address (default route): $it") }
    val name = "BugHex check ${(1000..9999).random()}"
    val found = java.util.concurrent.CountDownLatch(1)
    val adv = MdnsAdvertiser()
    adv.register(name, io.github.sergiodavies.bughex.net.DEFAULT_PORT,
        io.github.sergiodavies.bughex.net.LanTxt.record(addresses, io.github.sergiodavies.bughex.net.LanTxt.newId()))
    val discovery = MdnsDiscovery { peers -> peers.firstOrNull { it.name == name }?.let { if (found.count > 0) { println("Found by mDNS: $it"); found.countDown() } } }
    discovery.start()
    val ok = found.await(15, java.util.concurrent.TimeUnit.SECONDS)
    println(if (ok) "mDNS works: phones and computers on this network should see games hosted here." else "mDNS found nothing in 15 s: a firewall may block it (UDP port 5353). Joining by address still works.")
    discovery.stop()
    adv.unregister()
    Thread.sleep(1500) // let the goodbyes go out
    kotlin.system.exitProcess(if (ok) 0 else 1)
}
