// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine.ai

/**
 * Fixed-capacity cache with first-in-first-out eviction, like Mzinga's FixedCache.
 * A replaced entry moves to the back of the eviction order; when full, the oldest key is evicted.
 * A LinkedHashMap in insertion order, with remove-then-put on replacement, gives exactly that.
 */
open class FixedCache<TEntry : Any>(
    capacity: Int = DefaultCapacity,
    private val replaceEntryPredicate: ((existingEntry: TEntry, newEntry: TEntry) -> Boolean)? = null,
) {
    init {
        require(capacity >= 0) { "capacity" }
    }

    val capacity: Int = capacity

    private val dict = LinkedHashMap<Long, TEntry>(minOf(capacity, 1 shl 20).coerceAtLeast(16))
    private val lock = Any()

    val count: Int get() = synchronized(lock) { dict.size }

    fun store(key: Long, newEntry: TEntry) {
        synchronized(lock) {
            val existingEntry = dict[key]
            if (existingEntry == null) {
                // New entry
                if (dict.size == capacity) {
                    // Make space
                    val it = dict.keys.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
                // Add
                dict[key] = newEntry
            } else {
                // Existing entry
                if (replaceEntryPredicate == null || replaceEntryPredicate.invoke(existingEntry, newEntry)) {
                    // Replace, moving the key to the back of the eviction order
                    dict.remove(key)
                    dict[key] = newEntry
                }
            }
        }
    }

    fun tryLookup(key: Long): TEntry? = synchronized(lock) { dict[key] }

    fun clear() {
        synchronized(lock) { dict.clear() }
    }

    companion object {
        const val DefaultFillFactor = 0.95 // To leave room for unaccounted overhead and unused dictionary capacity
        const val DefaultCapacity = 1024

        /** Mzinga's estimate, with IntPtr.Size = 8 (64-bit). */
        fun estimateSizeInBytes(keySize: Int, entrySize: Int): Int {
            val intPtrSize = 8
            return (4 * keySize) + // Key size x4
                intPtrSize + // Wrapped entry pointer
                intPtrSize + // Wrapped entry, LinkedList node pointer
                intPtrSize + // Wrapped entry, entry pointer
                (4 * intPtrSize) + // LinkedList node,list,next,previous pointers
                entrySize // Entry object
        }
    }
}

enum class TranspositionTableEntryType { Exact, LowerBound, UpperBound }

class TranspositionTableEntry {
    var type: TranspositionTableEntryType = TranspositionTableEntryType.Exact
    var value: Double = 0.0
    var depth: Int = 0
    var bestMove: io.github.sergiodavies.bughex.engine.Move? = null

    companion object {
        // sizeof(byte enum) + sizeof(double) + sizeof(int) + IntPtr.Size + sizeof(PieceName) + 6 * sizeof(int)
        const val SizeInBytes = 1 + 8 + 4 + 8 + 4 + (6 * 4)
    }
}

class TranspositionTable(sizeInMegaBytes: Int) :
    FixedCache<TranspositionTableEntry>(getCapacity(1024L * 1024L * sizeInMegaBytes), { existing, entry -> entry.depth > existing.depth }) {

    companion object {
        private val EntrySizeInBytes: Long = estimateSizeInBytes(8, TranspositionTableEntry.SizeInBytes).toLong()

        private fun getCapacity(sizeInBytes: Long): Int {
            if (sizeInBytes < EntrySizeInBytes) {
                return 0
            }
            return 1 + DotNetCompat.roundToEven(DefaultFillFactor * sizeInBytes / EntrySizeInBytes).toInt()
        }
    }
}
