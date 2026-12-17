// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine

/**
 * Axial hex coordinate (q, r) plus stack height, packed into one Int so that it can be
 * passed around without allocating (Mzinga uses a C# readonly struct).
 *
 * Layout: bits 11..17 = q + 64, bits 4..10 = r + 64, bits 0..3 = stack + 1.
 * Valid ranges: q, r in [-64, 63] (Mzinga's 128x128 grid), stack in [-1, 7].
 */
@JvmInline
value class Position(val packed: Int) {
    constructor(q: Int, r: Int, stack: Int) : this(pack(q, r, stack))

    val q: Int get() = (packed ushr 11) - 64
    val r: Int get() = ((packed ushr 4) and 0x7F) - 64
    val stack: Int get() = (packed and 0xF) - 1

    fun getNeighborAt(direction: Int): Position =
        Position(q + NeighborDeltas[direction * 3], r + NeighborDeltas[direction * 3 + 1], stack)

    fun getAbove(): Position = Position(q, r, stack + 1)
    fun getBelow(): Position = Position(q, r, stack - 1)
    fun getBottom(): Position = if (stack == 0) this else Position(q, r, 0)

    override fun toString(): String = "($q,$r,$stack)"

    companion object {
        const val BoardSize = 128
        const val BoardStackSize = 8

        fun pack(q: Int, r: Int, stack: Int): Int = ((q + 64) shl 11) or ((r + 64) shl 4) or (stack + 1)

        val OriginPosition = Position(0, 0, 0)
        val NullPosition = Position(0, 0, -1)

        val OriginNeighbors = arrayOf(
            Position(0, -1, 0),
            Position(1, -1, 0),
            Position(1, 0, 0),
            Position(0, 1, 0),
            Position(-1, 1, 0),
            Position(-1, 0, 0),
        )

        /** Flattened [direction][q, r, stack] deltas, including Direction.Above at index 6. */
        @JvmField
        val NeighborDeltas = intArrayOf(
            0, -1, 0,
            1, -1, 0,
            1, 0, 0,
            0, 1, 0,
            -1, 1, 0,
            -1, 0, 0,
            0, 0, 1,
        )
    }
}
