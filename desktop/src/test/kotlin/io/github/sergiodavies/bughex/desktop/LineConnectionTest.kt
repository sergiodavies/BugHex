// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.desktop

import io.github.sergiodavies.bughex.net.LineConnection
import io.github.sergiodavies.bughex.net.Message
import java.io.Closeable
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/** Text outside ASCII (accents, symbols, emoji, other scripts) arrives as it was sent. */
class LineConnectionTest {
    @Test
    fun utf8TextArrivesIntact() {
        val toB = PipedOutputStream()
        val bIn = PipedInputStream(toB, 1 shl 16)
        val sink = PipedOutputStream().also { PipedInputStream(it, 1 shl 16) }
        val a = LineConnection(PipedInputStream(PipedOutputStream(), 16), toB, Closeable {}, "a")
        val b = LineConnection(bIn, sink, Closeable {}, "b")
        val received = LinkedBlockingQueue<Message>()
        b.start(onMessage = { received.add(it) }, onClosed = {})
        a.start(onMessage = {}, onClosed = {})

        val texts = listOf("Caffè? Ça va, Jürgen: 5 €", "Хорошая игра ☕ 🐝", "良い試合")
        a.send(Message.Hello(3, "k3x9", "Sergio's Zenfone – è"))
        for (t in texts) a.send(Message.Chat(t))
        assertEquals(Message.Hello(3, "k3x9", "Sergio's Zenfone – è"), received.poll(5, TimeUnit.SECONDS))
        for (t in texts) assertEquals(Message.Chat(t), received.poll(5, TimeUnit.SECONDS))
    }
}
