// Copyright (c) 2026 Sergio Davies
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.sergiodavies.bughex.engine

import io.github.sergiodavies.bughex.engine.ai.DotNetCompat
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** Checks for the places where the port deliberately differs in implementation from Mzinga. */
class PortDetailsTest {

    /** The on-demand Zobrist values must equal Mzinga's sequentially generated table. */
    @Test
    fun zobristJumpAheadMatchesSequentialGenerator() {
        var next = 1L
        for (k in 1L..200_000L) {
            next = next * 1103515245L + 12345L
            assertEquals(next, ZobristHash.lcgValueForTest(k), "k=$k")
        }
        // Spot-check far into the table (last entries) by stepping from a computed value.
        var x = ZobristHash.lcgValueForTest(4_128_000L)
        for (k in 4_128_001L..4_128_800L) {
            x = x * 1103515245L + 12345L
            assertEquals(x, ZobristHash.lcgValueForTest(k), "k=$k")
        }
    }

    @Test
    fun positionAndMovePackingRoundTrips() {
        for (q in -64..63) for (r in -64..63) for (s in -1..7) {
            val p = Position(q, r, s)
            assertEquals(q, p.q); assertEquals(r, p.r); assertEquals(s, p.stack)
        }
        val m = Move(PieceName.bP, Position(-64, 63, 7), Position(63, -64, -1))
        assertEquals(PieceName.bP, m.pieceName)
        assertEquals(Position(-64, 63, 7), m.source)
        assertEquals(Position(63, -64, -1), m.destination)
        assertEquals(PieceName.INVALID, Move.PassMove.pieceName)
    }

    @Test
    fun dotNetDoubleCompare() {
        assertEquals(0, DotNetCompat.compareDouble(-0.0, 0.0))
        assertEquals(-1, DotNetCompat.compareDouble(Double.NaN, Double.NEGATIVE_INFINITY))
        assertEquals(0, DotNetCompat.compareDouble(Double.NaN, Double.NaN))
        assertEquals(1, DotNetCompat.compareDouble(0.0, Double.NaN))
    }

    /** The introsort port must at least sort correctly with a consistent comparer. */
    @Test
    fun introSortSorts() {
        val rnd = Random(42)
        repeat(500) {
            val n = rnd.nextInt(0, 300)
            val list = MutableList(n) { rnd.nextInt(0, 20) }
            DotNetCompat.sort(list) { a, b -> a.compareTo(b) }
            assertEquals(list.sorted(), list)
        }
    }
}
