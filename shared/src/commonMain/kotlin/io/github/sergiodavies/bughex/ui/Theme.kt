// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme

private val Light = lightColorScheme(
    primary = Color(0xFF2E6B4F),
    secondary = Color(0xFF8A6D2B),
    background = Color(0xFFF4EFE6),
    surface = Color(0xFFF4EFE6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD3AE),
    secondary = Color(0xFFE0C27A),
    background = Color(0xFF16181A),
    surface = Color(0xFF16181A),
)

@Composable
fun BugHexTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = platformColorScheme(dark) ?: if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, content = content)
}

/** The system's own colors where the platform has them (Material You on Android 12+), else null. */
@Composable
internal expect fun platformColorScheme(dark: Boolean): ColorScheme?

/**
 * Handles the system back action: the back gesture or button on Android, the Escape key on the desktop.
 * The most recently composed enabled handler wins.
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
