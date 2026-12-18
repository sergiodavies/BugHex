// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import android.content.Context
import android.os.Build
import io.github.sergiodavies.bughex.net.BluetoothGame
import io.github.sergiodavies.bughex.net.LanDiscovery
import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.NsdAdvertiser
import io.github.sergiodavies.bughex.net.ServiceAdvertiser
import io.github.sergiodavies.bughex.net.androidLocalAddresses

/** Settings in the app's SharedPreferences, under the same keys as earlier versions so saved games carry over. */
class SharedPrefsStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("bughex", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun put(values: Map<String, Any?>) {
        val e = prefs.edit()
        for ((k, v) in values) {
            when (v) {
                null -> e.remove(k)
                is Int -> e.putInt(k, v)
                else -> e.putString(k, v.toString())
            }
        }
        e.apply()
    }
}

class AndroidPlatform(private val context: Context) : GamePlatform {
    override val store = SharedPrefsStore(context)
    override val savedGamesDir = java.io.File(context.filesDir, "games")
    override val defaultDeviceName: String get() = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android phone"
    override val words = DeviceWords.Phone
    override fun advertiser(): ServiceAdvertiser = NsdAdvertiser(context)
    override fun discoverLan(onPeers: (List<LanPeer>) -> Unit): Stoppable = LanDiscovery(context, onPeers).also { it.start() }
    override fun localAddresses(): List<String> = androidLocalAddresses(context)

    override val bluetooth = object : BluetoothSupport {
        override fun localName() = BluetoothGame.localName(context)
        override fun host(onConnected: (LineConnection) -> Unit, onError: (String) -> Unit): Stoppable {
            val host = BluetoothGame.Host(context)
            host.start(onConnected, onError)
            return Stoppable { host.stop() }
        }
        override fun connect(address: String) = BluetoothGame.connect(context, address)
    }
}
