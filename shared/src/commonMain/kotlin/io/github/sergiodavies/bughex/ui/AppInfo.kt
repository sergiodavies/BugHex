// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.ui

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.sergiodavies.bughex.game.DeviceWords

/** What the shared screens need to know about the app they run in. */
data class AppInfo(
    val version: String,
    val words: DeviceWords,
    /** Whether Bluetooth games are offered (Android only). */
    val bluetooth: Boolean,
    /** Sentence describing this build, shown in the About box. */
    val portDescription: String,
    /** Further third-party components to credit in the About box: name to licence text. */
    val extraLicences: List<Pair<String, String>> = emptyList(),
)

val LocalAppInfo = staticCompositionLocalOf {
    AppInfo(
        version = "",
        words = DeviceWords.Phone,
        bluetooth = true,
        portDescription = "An Android port of Mzinga by Jon Thysell: the rules engine and computer player are translated to Kotlin and checked move by move against the original.",
    )
}
