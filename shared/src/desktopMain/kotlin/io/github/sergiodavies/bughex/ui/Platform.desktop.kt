// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

@Composable
internal actual fun platformColorScheme(dark: Boolean): ColorScheme? = null

/** Back handlers registered by the screens; the window calls [onBack] when Escape is pressed. */
class BackDispatcher {
    private val handlers = ArrayList<() -> Unit>()

    internal fun add(handler: () -> Unit) = synchronized(handlers) { handlers.add(handler) }
    internal fun remove(handler: () -> Unit) = synchronized(handlers) { handlers.remove(handler) }

    /** Runs the most recent handler; returns false if there is none. */
    fun onBack(): Boolean {
        val top = synchronized(handlers) { handlers.lastOrNull() } ?: return false
        top()
        return true
    }
}

val LocalBackDispatcher = staticCompositionLocalOf<BackDispatcher?> { null }

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val dispatcher = LocalBackDispatcher.current ?: return
    val current by rememberUpdatedState(onBack)
    DisposableEffect(dispatcher, enabled) {
        val handler: () -> Unit = { current() }
        if (enabled) dispatcher.add(handler)
        onDispose { dispatcher.remove(handler) }
    }
}
