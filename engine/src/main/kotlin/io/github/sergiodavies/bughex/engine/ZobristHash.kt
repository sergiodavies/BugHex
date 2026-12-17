// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine

/**
 * Zobrist hashing, bit-for-bit identical to Mzinga's ZobristHash.
 *
 * Mzinga precomputes a 28 x 128 x 128 x 9 table of ulongs (about 33 MB) from the LCG
 * next = next * 1103515245 + 12345 (mod 2^64), seeded with 1, in a fixed order:
 * turn color, then the 28 last-moved-piece values, then the position table in row-major order.
 * Holding 33 MB on a phone is wasteful, so each value is instead computed on demand by jumping
 * the LCG ahead k steps in O(log k), which yields exactly the same numbers.
 */
internal class ZobristHash {
    var value: Long = EmptyBoard
        private set

    fun togglePiece(pieceName: Int, position: Position) {
        val q = (Position.BoardSize / 2) + position.q
        val r = (Position.BoardSize / 2) + position.r
        val s = position.stack + 1
        val linear = ((pieceName.toLong() * Position.BoardSize + q) * Position.BoardSize + r) * (Position.BoardStackSize + 1) + s
        value = value xor lcgValue(PositionTableStart + linear)
    }

    fun toggleLastMovedPiece(pieceName: Int) {
        if (pieceName != PieceName.INVALID) {
            value = value xor LastMovedPieceParts[pieceName]
        }
    }

    fun toggleTurn() {
        value = value xor TurnColorPart
    }

    companion object {
        const val EmptyBoard = 0L

        private const val A = 1103515245L
        private const val C = 12345L

        // Step indices of each table in Mzinga's generation order (step 1 is the first Rand64()).
        private const val TurnColorStep = 1L
        private const val LastMovedPieceStart = 2L
        private const val PositionTableStart = LastMovedPieceStart + PieceName.NumPieceNames

        // For jump-ahead: applying the LCG 2^i times is the affine map x -> MulPow[i] * x + AddPow[i].
        private val MulPow = LongArray(64)
        private val AddPow = LongArray(64)

        init {
            var m = A
            var a = C
            for (i in 0 until 64) {
                MulPow[i] = m
                AddPow[i] = a
                // Composing the map with itself: x -> m*(m*x + a) + a
                a = m * a + a
                m *= m
            }
        }

        /** Value of Mzinga's _next after k calls to Rand64(), starting from _next = 1. */
        private fun lcgValue(k: Long): Long {
            var mul = 1L
            var add = 0L
            var bits = k
            var i = 0
            while (bits != 0L) {
                if (bits and 1L != 0L) {
                    // Compose (mul, add) with the 2^i step map; these maps commute.
                    add = MulPow[i] * add + AddPow[i]
                    mul *= MulPow[i]
                }
                bits = bits ushr 1
                i++
            }
            return mul * 1L + add
        }

        private val TurnColorPart = lcgValue(TurnColorStep)
        private val LastMovedPieceParts = LongArray(PieceName.NumPieceNames) { lcgValue(LastMovedPieceStart + it) }

        /** For tests: the k-th value of Mzinga's generator. */
        internal fun lcgValueForTest(k: Long): Long = lcgValue(k)
    }
}
