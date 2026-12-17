// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope

/** Keeps the shared [GameController] alive across configuration changes (rotation, dark mode). */
class GameViewModel(app: Application) : AndroidViewModel(app) {
    val platform = AndroidPlatform(app)
    val game = GameController(viewModelScope, platform)

    override fun onCleared() = game.dispose()
}
