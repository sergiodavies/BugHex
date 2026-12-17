// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.util.UUID

/** A phone found over Bluetooth (paired or nearby). */
data class BtPeer(val name: String, val address: String, val paired: Boolean)

/**
 * Two-player games over classic Bluetooth (RFCOMM). The host listens on a fixed service UUID;
 * the guest connects to it. Works without any network.
 */
object BluetoothGame {
    /** Identifies this app's game service; random, fixed for all versions of the app. */
    val SERVICE_UUID: UUID = UUID.fromString("3f32241f-3a36-4b9c-8161-570d3763a978")
    private const val SERVICE_NAME = "BugHex"

    /** Runtime permissions needed for hosting and joining on this Android version. */
    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasPermissions(context: Context): Boolean =
        requiredPermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun adapter(context: Context): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission") // checked by callers through hasPermissions()
    fun pairedDevices(context: Context): List<BtPeer> =
        try {
            adapter(context)?.bondedDevices?.map { BtPeer(it.name ?: it.address, it.address, true) } ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }

    @SuppressLint("MissingPermission")
    fun localName(context: Context): String =
        try { adapter(context)?.name } catch (e: SecurityException) { null } ?: "this phone"

    /** Hosts a game; [onConnected] runs on a background thread. */
    class Host(private val context: Context) {
        private var server: BluetoothServerSocket? = null

        @Volatile
        private var stopped = false

        @SuppressLint("MissingPermission")
        fun start(onConnected: (LineConnection) -> Unit, onError: (String) -> Unit) {
            val adapter = adapter(context) ?: return onError("This phone has no Bluetooth.")
            if (!adapter.isEnabled) return onError("Bluetooth is off.")
            val s = try {
                adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            } catch (e: Exception) {
                return onError(e.message ?: "Can't listen for Bluetooth connections.")
            }
            server = s
            Thread({
                try {
                    val socket = s.accept()
                    try { s.close() } catch (_: Exception) {}
                    onConnected(
                        LineConnection(BufferedInputStream(socket.inputStream), socket.outputStream, socket,
                            socket.remoteDevice?.name ?: socket.remoteDevice?.address ?: "peer"),
                    )
                } catch (e: Exception) {
                    if (!stopped) onError(e.message ?: "Bluetooth error")
                }
            }, "bughex-bt-accept").apply { isDaemon = true; start() }
        }

        fun stop() {
            stopped = true
            try { server?.close() } catch (_: Exception) {}
        }
    }

    /** Scans for nearby discoverable phones; [onPeers] runs on the main thread. */
    class Scanner(private val context: Context, private val onPeers: (List<BtPeer>) -> Unit, private val onFinished: () -> Unit) {
        private val found = LinkedHashMap<String, BtPeer>()
        private var registered = false

        private val receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                        if (device != null) {
                            val name = try { device.name } catch (e: SecurityException) { null }
                            found[device.address] = BtPeer(name ?: device.address, device.address, device.bondState == BluetoothDevice.BOND_BONDED)
                            onPeers(found.values.toList())
                        }
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> onFinished()
                }
            }
        }

        @SuppressLint("MissingPermission")
        fun start() {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            // System broadcasts are delivered to non-exported receivers too.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
            try {
                val adapter = adapter(context)
                adapter?.cancelDiscovery()
                if (adapter?.startDiscovery() != true) onFinished()
            } catch (e: SecurityException) {
                onFinished()
            }
        }

        @SuppressLint("MissingPermission")
        fun stop() {
            try { adapter(context)?.cancelDiscovery() } catch (_: Exception) {}
            if (registered) {
                try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
                registered = false
            }
        }
    }

    /** Connects to a host phone; blocking, call off the main thread. */
    @SuppressLint("MissingPermission")
    fun connect(context: Context, address: String): LineConnection {
        val adapter = adapter(context) ?: throw IllegalStateException("This phone has no Bluetooth.")
        try { adapter.cancelDiscovery() } catch (_: Exception) {}
        val device = adapter.getRemoteDevice(address)
        val socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
        socket.connect()
        return LineConnection(BufferedInputStream(socket.inputStream), socket.outputStream, socket, device.name ?: address)
    }
}
