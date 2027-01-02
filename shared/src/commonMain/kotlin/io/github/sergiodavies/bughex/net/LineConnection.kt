// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.net

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A bidirectional stream of protocol lines over any socket (TCP or Bluetooth).
 * Reading runs on its own thread; writes are queued on a single writer thread so the caller
 * (the UI thread) never blocks on the network.
 */
class LineConnection(
    private val input: InputStream,
    private val output: OutputStream,
    private val socket: Closeable,
    val peerName: String,
) {
    private val closed = AtomicBoolean(false)
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "bughex-net-writer").apply { isDaemon = true } }
    private var readerThread: Thread? = null

    /** Starts reading; [onMessage] and [onClosed] are called on the reader thread. */
    fun start(onMessage: (Message) -> Unit, onClosed: (error: String?) -> Unit) {
        readerThread = Thread({
            var error: String? = null
            try {
                // Bytes until the end of the line, then decoded as UTF-8 all at once: a character
                // outside ASCII takes several bytes, so decoding byte by byte would garble it.
                val buf = java.io.ByteArrayOutputStream()
                while (!closed.get()) {
                    val b = input.read()
                    if (b < 0) break
                    if (b == '\n'.code) {
                        val line = buf.toString(Charsets.UTF_8.name()).trimEnd('\r')
                        buf.reset()
                        Message.decode(line)?.let(onMessage)
                    } else {
                        // Protocol lines are short; refuse absurdly long ones instead of buffering them.
                        if (buf.size() >= MAX_LINE) throw java.io.IOException("Line too long")
                        buf.write(b)
                    }
                }
            } catch (e: Exception) {
                if (!closed.get()) error = e.message ?: e.javaClass.simpleName
            } finally {
                val wasOpen = closed.compareAndSet(false, true)
                closeQuietly()
                if (wasOpen || error != null) onClosed(error)
            }
        }, "bughex-net-reader").apply {
            isDaemon = true
            start()
        }
    }

    fun send(message: Message) {
        if (closed.get()) return
        val bytes = (message.encode() + "\n").toByteArray(Charsets.UTF_8)
        writer.execute {
            try {
                output.write(bytes)
                output.flush()
            } catch (e: Exception) {
                close()
            }
        }
    }

    /** Sends BYE (best effort) and closes the connection. */
    fun close() {
        if (closed.compareAndSet(false, true)) {
            writer.execute {
                try {
                    output.write("BYE\n".toByteArray(Charsets.UTF_8))
                    output.flush()
                } catch (_: Exception) {
                }
                closeQuietly()
            }
        }
        writer.shutdown()
    }

    private fun closeQuietly() {
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        // GameStrings of very long games stay well under this
        private const val MAX_LINE = 64 * 1024
    }
}
