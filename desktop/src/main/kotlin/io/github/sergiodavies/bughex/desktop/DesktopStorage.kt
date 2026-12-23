// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.KeyValueStore
import java.io.File

/**
 * Where the desktop app keeps its files, following each system's conventions:
 *
 * |            | Linux                                   | Windows                  | macOS                                   |
 * |------------|-----------------------------------------|--------------------------|-----------------------------------------|
 * | [config]   | $XDG_CONFIG_HOME/bughex (~/.config)     | %APPDATA%\BugHex         | ~/Library/Application Support/BugHex    |
 * | [data]     | $XDG_DATA_HOME/bughex (~/.local/share)  | %LOCALAPPDATA%\BugHex    | ~/Library/Application Support/BugHex    |
 *
 * Preferences (the device name, the player's hosts) go in [config]; the installation id, recent
 * hosts and saved games in [data]. On
 * Windows the data is in the local, not roaming, AppData: with a roaming profile two computers would
 * otherwise share one installation id. A [profile] (for debugging, `--profile NAME`) uses a
 * `profiles/NAME` subfolder in both.
 */
class DesktopDirs(val config: File, val data: File) {
    companion object {
        private val PROFILE_PATTERN = Regex("[A-Za-z0-9_-]{1,32}")

        fun isValidProfile(name: String) = PROFILE_PATTERN.matches(name)

        fun forThisSystem(profile: String? = null): DesktopDirs =
            of(System.getProperty("os.name").orEmpty(), System.getenv(), System.getProperty("user.home"), profile)

        /** The folders for an [os] name, environment and home folder (separate from the real ones for tests). */
        fun of(os: String, env: Map<String, String>, home: String, profile: String? = null): DesktopDirs {
            fun envDir(name: String) = env[name]?.takeIf { it.isNotBlank() }
            val o = os.lowercase()
            val base = when {
                o.contains("win") -> DesktopDirs(
                    File(envDir("APPDATA") ?: "$home\\AppData\\Roaming", "BugHex"),
                    File(envDir("LOCALAPPDATA") ?: "$home\\AppData\\Local", "BugHex"),
                )
                o.contains("mac") -> File(home, "Library/Application Support/BugHex").let { DesktopDirs(it, it) }
                else -> DesktopDirs(
                    File(envDir("XDG_CONFIG_HOME") ?: "$home/.config", "bughex"),
                    File(envDir("XDG_DATA_HOME") ?: "$home/.local/share", "bughex"),
                )
            }
            if (profile == null) return base
            require(isValidProfile(profile)) { "A profile name has letters, digits, - and _ only (1 to 32)" }
            return DesktopDirs(File(base.config, "profiles/$profile"), File(base.data, "profiles/$profile"))
        }
    }
}

/**
 * The app's store over two files: preferences in the config folder, everything else (installation id,
 * saved games) in the data folder. Keys from before the split, all in the config file, move to the
 * data file the first time.
 */
class DesktopStore(dirs: DesktopDirs) : KeyValueStore {
    private val config = PropertiesStore(File(dirs.config, CONFIG_FILE))
    private val data = PropertiesStore(File(dirs.data, DATA_FILE))

    init {
        // Version 0.2 kept everything in the config file
        val misplaced = config.keys().filter { it !in CONFIG_KEYS }
        if (misplaced.isNotEmpty()) {
            data.put(misplaced.filter { data.getString(it) == null }.associateWith { config.getString(it) })
            config.put(misplaced.associateWith { null })
        }
    }

    private fun storeFor(key: String) = if (key in CONFIG_KEYS) config else data

    override fun getString(key: String): String? = storeFor(key).getString(key)
    override fun getInt(key: String, default: Int): Int = storeFor(key).getInt(key, default)

    override fun put(values: Map<String, Any?>) {
        val (prefs, rest) = values.entries.partition { it.key in CONFIG_KEYS }
        if (prefs.isNotEmpty()) config.put(prefs.associate { it.key to it.value })
        if (rest.isNotEmpty()) data.put(rest.associate { it.key to it.value })
    }

    companion object {
        const val CONFIG_FILE = "settings.properties"
        const val DATA_FILE = "data.properties"

        /** Preferences: the only keys kept in the config folder (the device name and the player's hosts). */
        val CONFIG_KEYS = setOf("device_name", "known_hosts", "extreme_seconds", "show_advantage")
    }
}
