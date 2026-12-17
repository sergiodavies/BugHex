// Ports of the .NET 8 base-library behaviour that Mzinga's AI depends on.
//
// The AI's move ordering (and therefore which move it picks among equal scores) depends on the
// exact behaviour of List<T>.Sort (an unstable introsort), List<T>.BinarySearch and
// double.CompareTo. Kotlin's stable sort and Java's Double.compare would give a different,
// equally valid AI, but not the same one as Mzinga, so these are ported from
// dotnet/runtime v8.0.0 (src/libraries/System.Private.CoreLib/.../ArraySortHelper.cs, Double.cs),
// Copyright (c) .NET Foundation and Contributors, used under the MIT License
// (see LICENSE-dotnet-runtime.txt). Translation Copyright (c) 2026 Sergio Davies, licensed under
// the GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine.ai

internal object DotNetCompat {

    /** double.CompareTo: -0.0 equals 0.0, NaN is less than every number and equal to NaN. */
    fun compareDouble(a: Double, b: Double): Int {
        if (a < b) return -1
        if (a > b) return 1
        if (a == b) return 0
        // At least one of the values is NaN.
        return if (a.isNaN()) (if (b.isNaN()) 0 else -1) else 1
    }

    /** Math.Round(double) with the default MidpointRounding.ToEven. */
    fun roundToEven(value: Double): Double = Math.rint(value)

    private const val IntrosortSizeThreshold = 16

    /** List<T>.Sort(Comparison<T>) on list[0 until list.size], in place. */
    fun <T> sort(list: MutableList<T>, comparer: (T, T) -> Int) {
        if (list.size > 1) {
            // 2 * (BitOperations.Log2((uint)length) + 1)
            val log2 = 31 - Integer.numberOfLeadingZeros(list.size)
            introSort(list, 0, list.size, 2 * (log2 + 1), comparer)
        }
    }

    private fun <T> swapIfGreater(keys: MutableList<T>, lo: Int, comparer: (T, T) -> Int, i: Int, j: Int) {
        if (comparer(keys[lo + i], keys[lo + j]) > 0) {
            val key = keys[lo + i]
            keys[lo + i] = keys[lo + j]
            keys[lo + j] = key
        }
    }

    private fun <T> swap(keys: MutableList<T>, lo: Int, i: Int, j: Int) {
        val t = keys[lo + i]
        keys[lo + i] = keys[lo + j]
        keys[lo + j] = t
    }

    /** IntroSort on the span keys[lo until lo + length]. */
    private fun <T> introSort(keys: MutableList<T>, lo: Int, length: Int, depthLimitIn: Int, comparer: (T, T) -> Int) {
        var depthLimit = depthLimitIn
        var partitionSize = length
        while (partitionSize > 1) {
            if (partitionSize <= IntrosortSizeThreshold) {
                if (partitionSize == 2) {
                    swapIfGreater(keys, lo, comparer, 0, 1)
                    return
                }
                if (partitionSize == 3) {
                    swapIfGreater(keys, lo, comparer, 0, 1)
                    swapIfGreater(keys, lo, comparer, 0, 2)
                    swapIfGreater(keys, lo, comparer, 1, 2)
                    return
                }
                insertionSort(keys, lo, partitionSize, comparer)
                return
            }

            if (depthLimit == 0) {
                heapSort(keys, lo, partitionSize, comparer)
                return
            }
            depthLimit--

            val p = pickPivotAndPartition(keys, lo, partitionSize, comparer)

            // Note we've already partitioned around the pivot and do not have to move the pivot again.
            introSort(keys, lo + p + 1, partitionSize - (p + 1), depthLimit, comparer)
            partitionSize = p
        }
    }

    private fun <T> pickPivotAndPartition(keys: MutableList<T>, lo: Int, length: Int, comparer: (T, T) -> Int): Int {
        val hi = length - 1

        // Compute median-of-three.  But also partition them, since we've done the comparison.
        val middle = hi ushr 1

        // Sort lo, mid and hi appropriately, then pick mid as the pivot.
        swapIfGreater(keys, lo, comparer, 0, middle) // swap the low with the mid point
        swapIfGreater(keys, lo, comparer, 0, hi) // swap the low with the high
        swapIfGreater(keys, lo, comparer, middle, hi) // swap the middle with the high

        val pivot = keys[lo + middle]
        swap(keys, lo, middle, hi - 1)
        var left = 0
        var right = hi - 1 // We already partitioned lo and hi and put the pivot in hi - 1.  And we pre-increment & decrement below.

        while (left < right) {
            while (comparer(keys[lo + (++left)], pivot) < 0) {
            }
            while (comparer(pivot, keys[lo + (--right)]) < 0) {
            }

            if (left >= right) break

            swap(keys, lo, left, right)
        }

        // Put pivot in the right location.
        if (left != hi - 1) {
            swap(keys, lo, left, hi - 1)
        }
        return left
    }

    private fun <T> heapSort(keys: MutableList<T>, lo: Int, n: Int, comparer: (T, T) -> Int) {
        var i = n ushr 1
        while (i >= 1) {
            downHeap(keys, lo, i, n, comparer)
            i--
        }

        i = n
        while (i > 1) {
            swap(keys, lo, 0, i - 1)
            downHeap(keys, lo, 1, i - 1, comparer)
            i--
        }
    }

    private fun <T> downHeap(keys: MutableList<T>, lo: Int, iIn: Int, n: Int, comparer: (T, T) -> Int) {
        var i = iIn
        val d = keys[lo + i - 1]
        while (i <= (n ushr 1)) {
            var child = 2 * i
            if (child < n && comparer(keys[lo + child - 1], keys[lo + child]) < 0) {
                child++
            }

            if (!(comparer(d, keys[lo + child - 1]) < 0)) break

            keys[lo + i - 1] = keys[lo + child - 1]
            i = child
        }
        keys[lo + i - 1] = d
    }

    private fun <T> insertionSort(keys: MutableList<T>, lo: Int, length: Int, comparer: (T, T) -> Int) {
        for (i in 0 until length - 1) {
            val t = keys[lo + i + 1]

            var j = i
            while (j >= 0 && comparer(t, keys[lo + j]) < 0) {
                keys[lo + j + 1] = keys[lo + j]
                j--
            }

            keys[lo + j + 1] = t
        }
    }

    /** List<T>.BinarySearch(item) where order = list[i].CompareTo(value). */
    fun <T> binarySearch(list: List<T>, value: T, compareTo: (T, T) -> Int): Int {
        var lo = 0
        var hi = list.size - 1
        while (lo <= hi) {
            val i = lo + ((hi - lo) shr 1)
            val order = compareTo(list[i], value)

            if (order == 0) return i
            if (order < 0) {
                lo = i + 1
            } else {
                hi = i - 1
            }
        }
        return lo.inv()
    }
}
