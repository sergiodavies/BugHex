// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine

/**
 * A move: piece, source and destination, packed into one Long (Mzinga uses a C# struct).
 * Layout: bits 40..47 = pieceName + 1, bits 20..39 = source, bits 0..19 = destination.
 * Equality compares all three fields, like Mzinga's Move.operator==.
 */
@JvmInline
value class Move(val packed: Long) {
    constructor(pieceName: Int, source: Position, destination: Position) :
        this(((pieceName + 1).toLong() shl 40) or (source.packed.toLong() shl 20) or destination.packed.toLong())

    val pieceName: Int get() = (packed ushr 40).toInt() - 1
    val source: Position get() = Position(((packed ushr 20) and 0xFFFFF).toInt())
    val destination: Position get() = Position((packed and 0xFFFFF).toInt())

    override fun toString(): String = "${PieceName.toString(pieceName)}$destination"

    companion object {
        val PassMove = Move(PieceName.INVALID, Position.NullPosition, Position.NullPosition)

        const val PassString = "pass"

        fun buildMoveString(isPass: Boolean, startPiece: Int, beforeSeparator: Char, endPiece: Int, afterSeparator: Char): String {
            if (isPass) return PassString

            val sb = StringBuilder()
            sb.append(PieceName.toString(startPiece))

            if (endPiece != PieceName.INVALID) {
                sb.append(' ')
                if (beforeSeparator != '\u0000') {
                    sb.append(beforeSeparator).append(PieceName.toString(endPiece))
                } else if (afterSeparator != '\u0000') {
                    sb.append(PieceName.toString(endPiece)).append(afterSeparator)
                } else {
                    sb.append(PieceName.toString(endPiece))
                }
            }
            return sb.toString()
        }

        fun tryNormalizeMoveString(moveString: String): String? {
            val parsed = tryParseMoveString(moveString) ?: return null
            return buildMoveString(parsed.isPass, parsed.startPiece, parsed.beforeSeparator, parsed.endPiece, parsed.afterSeparator)
        }

        /** Result of tokenising a UHP MoveString, before it is resolved against a board. */
        class ParsedMoveString(
            val isPass: Boolean,
            val startPiece: Int,
            val beforeSeparator: Char,
            val endPiece: Int,
            val afterSeparator: Char,
        )

        /** Port of Move.TryNormalizeMoveString's tokenizer. Returns null when it can't be parsed. */
        fun tryParseMoveString(moveString: String): ParsedMoveString? {
            var beforeSeparator = '\u0000'
            var afterSeparator = '\u0000'

            val piece1 = StringBuilder()
            val piece2 = StringBuilder()

            var itemsFound = 0
            for (c in moveString) {
                if (itemsFound == 0 && c != ' ') {
                    // Start of piece1, save and bump
                    piece1.append(c)
                    itemsFound++
                } else if (itemsFound == 1) {
                    if (c != ' ') {
                        // Still part of piece1
                        piece1.append(c)
                    } else {
                        // Skip, looking for beforeSeparator now
                        itemsFound++
                    }
                } else if (itemsFound == 2) {
                    if (c != ' ') {
                        // First non-space
                        if (c == '-' || c == '/' || c == '\\') {
                            beforeSeparator = c
                        } else {
                            piece2.append(c)
                        }
                        itemsFound++
                    }
                } else if (itemsFound == 3) {
                    if (c != ' ') {
                        if (c == '-' || c == '/' || c == '\\') {
                            afterSeparator = c
                            break
                        } else {
                            piece2.append(c)
                        }
                    } else {
                        break
                    }
                }
            }

            val piece1Str = piece1.toString()

            if (piece1Str.equals(PassString, ignoreCase = true)) {
                return ParsedMoveString(true, PieceName.INVALID, '\u0000', PieceName.INVALID, '\u0000')
            }

            val startPiece = PieceName.parse(piece1Str)
            if (startPiece != PieceName.INVALID) {
                val piece2Str = piece2.toString()
                if (piece2Str == "" && beforeSeparator == '\u0000' && afterSeparator == '\u0000') {
                    return ParsedMoveString(false, startPiece, beforeSeparator, PieceName.INVALID, afterSeparator)
                }
                val endPiece = PieceName.parse(piece2Str)
                if (endPiece != PieceName.INVALID) {
                    return ParsedMoveString(false, startPiece, beforeSeparator, endPiece, afterSeparator)
                }
            }
            return null
        }
    }
}

/**
 * Insertion-ordered set of moves backed by a LongArray, matching Mzinga's FastSet<Move>
 * (a List with linear Contains scanned from the end). Iteration order is insertion order,
 * which the AI's move ordering depends on.
 */
class MoveSet(initialCapacity: Int = 32) : Iterable<Move> {
    private var items = LongArray(initialCapacity)

    var count: Int = 0
        private set

    operator fun get(index: Int): Move = Move(items[index])

    fun contains(move: Move): Boolean {
        val v = move.packed
        for (i in count - 1 downTo 0) {
            if (items[i] == v) return true
        }
        return false
    }

    fun containsPiece(pieceName: Int): Boolean {
        for (i in 0 until count) {
            if (Move(items[i]).pieceName == pieceName) return true
        }
        return false
    }

    internal fun add(moves: MoveSet) {
        for (i in 0 until moves.count) add(Move(moves.items[i]))
    }

    internal fun add(move: Move): Boolean {
        if (contains(move)) return false
        fastAdd(move)
        return true
    }

    internal fun fastAdd(move: Move) {
        if (count == items.size) items = items.copyOf(maxOf(8, items.size * 2))
        items[count++] = move.packed
    }

    internal fun clear() {
        count = 0
    }

    fun toList(): List<Move> = List(count) { Move(items[it]) }

    override fun iterator(): Iterator<Move> = object : Iterator<Move> {
        private var i = 0
        override fun hasNext(): Boolean = i < count
        override fun next(): Move = Move(items[i++])
    }

    companion object {
        fun parseMoveList(board: Board, moveList: String, separator: String = ";"): MoveSet {
            val moves = MoveSet()
            for (inputMoveStr in moveList.split(separator)) {
                val parsed = board.tryParseMove(inputMoveStr) ?: throw IllegalArgumentException("Unable to parse '$inputMoveStr'.")
                moves.add(parsed.first)
            }
            return moves
        }
    }
}

/**
 * Insertion-ordered set of positions. Mzinga uses a .NET HashSet<Position> that is only ever
 * added to and cleared, which enumerates in insertion order; this reproduces that order.
 */
class PositionSet(initialCapacity: Int = 32) : Iterable<Position> {
    private var items = IntArray(initialCapacity)

    var count: Int = 0
        private set

    fun contains(position: Position): Boolean {
        val v = position.packed
        for (i in 0 until count) {
            if (items[i] == v) return true
        }
        return false
    }

    fun add(position: Position): Boolean {
        if (contains(position)) return false
        if (count == items.size) items = items.copyOf(maxOf(8, items.size * 2))
        items[count++] = position.packed
        return true
    }

    fun clear() {
        count = 0
    }

    operator fun get(index: Int): Position = Position(items[index])

    override fun iterator(): Iterator<Position> = object : Iterator<Position> {
        private var i = 0
        override fun hasNext(): Boolean = i < count
        override fun next(): Position = Position(items[i++])
    }
}
