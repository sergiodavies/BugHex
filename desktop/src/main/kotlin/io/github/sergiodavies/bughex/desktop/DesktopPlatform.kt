// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.game.BluetoothSupport
import io.github.sergiodavies.bughex.game.DeviceWords
import io.github.sergiodavies.bughex.game.GamePlatform
import io.github.sergiodavies.bughex.game.KeyValueStore
import io.github.sergiodavies.bughex.game.Stoppable
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.ServiceAdvertiser
import io.github.sergiodavies.bughex.net.TcpHost
import java.io.File
import java.net.InetAddress
import java.util.Properties

/** Settings in a properties file in the user's configuration folder. */
class PropertiesStore(private val file: File) : KeyValueStore {
    private val props = Properties()

    init {
        try {
            if (file.isFile) file.inputStream().use(props::load)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    override fun getString(key: String): String? = props.getProperty(key)

    @Synchronized
    override fun getInt(key: String, default: Int): Int = props.getProperty(key)?.toIntOrNull() ?: default

    @Synchronized
    override fun put(values: Map<String, Any?>) {
        for ((k, v) in values) if (v == null) props.remove(k) else props.setProperty(k, v.toString())
        try {
            file.parentFile?.mkdirs()
            // Write to a temporary file first so a crash can't leave a half-written settings file
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { props.store(it, "BugHex settings") }
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        /** %APPDATA%\BugHex on Windows, $XDG_CONFIG_HOME/bughex (usually ~/.config/bughex) elsewhere. */
        fun defaultDir(): File {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            val home = System.getProperty("user.home")
            return when {
                os.contains("win") -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "BugHex")
                os.contains("mac") -> File(home, "Library/Application Support/BugHex")
                else -> File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config", "bughex")
            }
        }
    }
}

class DesktopPlatform(override val store: KeyValueStore = PropertiesStore(File(PropertiesStore.defaultDir(), "settings.properties"))) : GamePlatform {
    override val serviceName: String by lazy { "BugHex ${computerName()}" }
    override val words = DeviceWords.Computer
    override fun advertiser(): ServiceAdvertiser = MdnsAdvertiser()
    override fun discoverLan(onPeers: (List<LanPeer>) -> Unit): Stoppable = MdnsDiscovery(onPeers).also { it.start() }
    override fun localAddresses(): List<String> = TcpHost.interfaceAddresses()
    override val bluetooth: BluetoothSupport? = null

    private fun computerName(): String =
        System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
            ?: System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.substringBefore('.')?.takeIf { it.isNotBlank() }
            ?: "computer"
}
