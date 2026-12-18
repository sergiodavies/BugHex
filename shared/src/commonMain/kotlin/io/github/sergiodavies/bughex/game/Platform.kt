// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.game

import io.github.sergiodavies.bughex.net.LanPeer
import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.ServiceAdvertiser

/** Something running in the background that can be stopped (a listener, a discovery, a scan). */
fun interface Stoppable {
    fun stop()
}

/** Small persistent settings store (SharedPreferences on Android, a properties file on the desktop). */
interface KeyValueStore {
    fun getString(key: String): String?
    fun getInt(key: String, default: Int): Int
    /** Writes all [values] at once; a null value removes the key. */
    fun put(values: Map<String, Any?>)
    fun remove(key: String) = put(mapOf(key to null))
}

/** Bluetooth games: only on Android. */
interface BluetoothSupport {
    /** Name shown to the other player for this device. */
    fun localName(): String
    fun host(onConnected: (LineConnection) -> Unit, onError: (String) -> Unit): Stoppable
    /** Blocking; call off the main thread. */
    fun connect(address: String): LineConnection
}

/** Words for the devices taking part, so the same screens read naturally on a phone and on a computer. */
data class DeviceWords(
    /** "this phone" */
    val thisDevice: String,
    /** "the other phone" */
    val otherDevice: String,
    /** "phones", as in "Both phones on the same network" */
    val devices: String,
    /** Home screen tab for two players on one device */
    val sameDeviceTab: String,
    /** Home screen tab for a game between two devices */
    val networkTab: String,
    /** Name of the local network transport */
    val lanName: String,
) {
    companion object {
        // The other device in a network game may be a phone or a computer, so it's "the other device" on both.
        val Phone = DeviceWords("this phone", "the other device", "devices", "Same phone", "Two devices", "Wi-Fi")
        val Computer = DeviceWords("this computer", "the other device", "devices", "Same computer", "Two devices", "Local network")
    }
}

/** What the shared game code needs from the platform it runs on. */
interface GamePlatform {
    val store: KeyValueStore
    /** Folder for the saved games, one file each (the app's private files on Android, the data folder on computers). */
    val savedGamesDir: java.io.File
    /** Name other devices see for this one until the player chooses another: the phone's model, the computer's name. */
    val defaultDeviceName: String
    val words: DeviceWords
    /** Advertises a hosted game for discovery on the local network (mDNS/DNS-SD). */
    fun advertiser(): ServiceAdvertiser
    /** Finds games advertised on the local network; [onPeers] may run on any thread. */
    fun discoverLan(onPeers: (List<LanPeer>) -> Unit): Stoppable
    /** IPv4 addresses this device can be reached at, for joining by address. */
    fun localAddresses(): List<String>
    val bluetooth: BluetoothSupport?
}
