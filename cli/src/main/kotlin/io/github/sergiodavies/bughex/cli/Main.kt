// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.cli

import io.github.sergiodavies.bughex.engine.UhpEngine

/** UHP engine on stdin/stdout, for checking the Kotlin port against Mzinga's engine. */
fun main() {
    val engine = UhpEngine("BugHexEngine (Kotlin port of Mzinga)", out = { println(it) })
    engine.parseCommand("info")
    while (!engine.exitRequested) {
        val line = readLine() ?: break
        if (line.isNotBlank()) engine.parseCommand(line)
    }
}
