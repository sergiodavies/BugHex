// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.SavedGames
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Preferences in the config folder, data in the data folder, per each system's conventions. */
class DesktopStorageTest {
    private val tmp: File = Files.createTempDirectory("bughex-dirs").toFile()

    @AfterTest
    fun cleanUp() {
        tmp.deleteRecursively()
    }

    @Test
    fun foldersOnEachSystem() {
        val linux = DesktopDirs.of("Linux", emptyMap(), "/home/sergio")
        assertEquals(File("/home/sergio/.config/bughex"), linux.config)
        assertEquals(File("/home/sergio/.local/share/bughex"), linux.data)

        val xdg = DesktopDirs.of("Linux", mapOf("XDG_CONFIG_HOME" to "/cfg", "XDG_DATA_HOME" to "/dat", "XDG_STATE_HOME" to ""), "/home/sergio")
        assertEquals(File("/cfg/bughex"), xdg.config)
        assertEquals(File("/dat/bughex"), xdg.data)

        val win = DesktopDirs.of("Windows 11", mapOf("APPDATA" to "C:\\Users\\s\\AppData\\Roaming", "LOCALAPPDATA" to "C:\\Users\\s\\AppData\\Local"), "C:\\Users\\s")
        assertEquals(File("C:\\Users\\s\\AppData\\Roaming", "BugHex"), win.config)
        assertEquals(File("C:\\Users\\s\\AppData\\Local", "BugHex"), win.data)

        val profile = DesktopDirs.of("Linux", emptyMap(), "/home/sergio", "second")
        assertEquals(File("/home/sergio/.config/bughex/profiles/second"), profile.config)
        assertEquals(File("/home/sergio/.local/share/bughex/profiles/second"), profile.data)
        assertFalse(DesktopDirs.isValidProfile("../escape"))
        assertFailsWith<IllegalArgumentException> { DesktopDirs.of("Linux", emptyMap(), "/home/sergio", "a b") }
    }

    @Test
    fun preferencesAndDataGoToTheirFolders() {
        val dirs = DesktopDirs(File(tmp, "config"), File(tmp, "data"))
        val store = DesktopStore(dirs)
        store.put(mapOf("device_name" to "Kitchen PC", "device_id" to "abc", "saves" to "x"))
        val config = File(dirs.config, DesktopStore.CONFIG_FILE).readText()
        val data = File(dirs.data, DesktopStore.DATA_FILE).readText()
        assertTrue("device_name=Kitchen PC" in config && "device_id" !in config)
        assertTrue("device_id=abc" in data && "device_name" !in data)
        assertEquals("Kitchen PC", DesktopStore(dirs).getString("device_name"))
        assertEquals("abc", DesktopStore(dirs).getString("device_id"))
    }

    /** 0.2 kept its saved game in ~/.config/bughex/settings.properties: it moves to the data folder and stays playable. */
    @Test
    fun earlierVersionsDataMovesToTheDataFolder() {
        val dirs = DesktopDirs(File(tmp, "config"), File(tmp, "data"))
        PropertiesStore(File(dirs.config, DesktopStore.CONFIG_FILE))
            .put(mapOf("game" to "Base;InProgress;White[2];wG1;bG1 wG1-", "mode" to "PassAndPlay", "level" to "Medium", "human" to 0))
        val store = DesktopStore(dirs)
        assertEquals(listOf("Base;InProgress;White[2];wG1;bG1 wG1-"), SavedGames(store, File(dirs.data, "games")).list().map { it.gameString })
        val config = PropertiesStore(File(dirs.config, DesktopStore.CONFIG_FILE))
        assertNull(config.getString("game"))
        assertTrue(config.keys().isEmpty())
        assertEquals(1, File(dirs.data, "games").listFiles()!!.count { it.name.endsWith(".game") })
        assertFalse(File(dirs.data, DesktopStore.DATA_FILE).readText().contains("game="))
    }
}
