package com.example.engine

import java.util.Arrays
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Shared CPU & concurrency helpers across all statistical engines and codecs.
 */
object EngineCancellation {
    inline fun checkInterrupt(idx: Int) {
        if ((idx and 2047) == 0 && Thread.currentThread().isInterrupted) {
            throw InterruptedException("Operation cancelled")
        }
    }

    fun checkNow() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Operation cancelled")
        }
    }
}

object EngineOptimizations {

    /**
     * Precomputes numeric parse keys once per distinct category instead of
     * calling `toDoubleOrNull()` inside every comparator comparison during sort.
     */
    fun sortedWithNumericKeys(keys: Collection<String>): List<String> {
        val n = keys.size
        if (n <= 1) return keys.toList()
        val rawKeys = ArrayList<String>(n)
        rawKeys.addAll(keys)
        val numKeys = DoubleArray(n)
        for (i in 0 until n) {
            numKeys[i] = com.example.model.toLocalizedDoubleOrNull(rawKeys[i]) ?: Double.MAX_VALUE
        }
        val order = Array(n) { it }
        Arrays.sort(order) { a, b ->
            val cmp = numKeys[a].compareTo(numKeys[b])
            if (cmp != 0) cmp else rawKeys[a].compareTo(rawKeys[b])
        }
        val out = ArrayList<String>(n)
        for (idx in order) out.add(rawKeys[idx])
        return out
    }

    /**
     * Partial Fisher-Yates exact subset selector without allocating/shuffling a boxed List<Int>.
     */
    fun sampleFlags(totalN: Int, pool: Int, target: Int, rng: Random): BooleanArray {
        val out = BooleanArray(totalN)
        if (pool <= 0 || target <= 0) return out
        val actualPool = pool.coerceAtMost(totalN)
        val actualTarget = target.coerceAtMost(actualPool)
        val arr = IntArray(actualPool) { it }
        for (i in 0 until actualTarget) {
            EngineCancellation.checkInterrupt(i)
            val swapIdx = i + rng.nextInt(actualPool - i)
            val picked = arr[swapIdx]
            arr[swapIdx] = arr[i]
            arr[i] = picked
            out[picked] = true
        }
        return out
    }

    /**
     * Computes average ranks in O(n log n) with tie-correction sum `sum(t^3 - t)`.
     */
    fun averageRanksWithTies(values: DoubleArray): Pair<DoubleArray, Double> {
        val n = values.size
        if (n == 0) return DoubleArray(0) to 0.0
        val idx = Array(n) { it }
        Arrays.sort(idx) { a, b -> values[a].compareTo(values[b]) }
        val ranks = DoubleArray(n)
        var tieCorrection = 0.0
        var i = 0
        while (i < n) {
            EngineCancellation.checkInterrupt(i)
            var j = i
            while (j + 1 < n && values[idx[j + 1]] == values[idx[i]]) j++
            val t = (j - i + 1).toDouble()
            if (t > 1.0) tieCorrection += t * t * t - t
            val avgRank = 0.5 * (i + j) + 1.0
            for (k in i..j) ranks[idx[k]] = avgRank
            i = j + 1
        }
        return ranks to tieCorrection
    }

    /**
     * O(n log n) Kendall's tau-b using Knight (1966) merge-sort inversion counting
     * with exact ties in X, Y, and joint (X, Y) pairs.
     */
    fun kendallTauBFast(x: DoubleArray, y: DoubleArray, twoTailed: Boolean): Pair<Double, Double> {
        val n = x.size
        if (n < 2) return Double.NaN to Double.NaN

        val order = Array(n) { it }
        Arrays.sort(order) { a, b ->
            val cx = x[a].compareTo(x[b])
            if (cx != 0) cx else y[a].compareTo(y[b])
        }

        val ySorted = DoubleArray(n) { y[order[it]] }
        val xSorted = DoubleArray(n) { x[order[it]] }

        var tiesX = 0L
        var tiesXY = 0L
        var i = 0
        while (i < n) {
            EngineCancellation.checkInterrupt(i)
            var j = i + 1
            while (j < n && xSorted[j] == xSorted[i]) j++
            val runX = (j - i).toLong()
            if (runX > 1L) tiesX += runX * (runX - 1L) / 2L

            var k = i
            while (k < j) {
                var m = k + 1
                while (m < j && ySorted[m] == ySorted[k]) m++
                val runXY = (m - k).toLong()
                if (runXY > 1L) tiesXY += runXY * (runXY - 1L) / 2L
                k = m
            }
            i = j
        }

        // Merge-sort ySorted to count discordant pairs (strict inversions in y among distinct x)
        val tmp = DoubleArray(n)
        var discordant = 0L

        fun mergeSortCount(lo: Int, hi: Int) {
            if (hi - lo <= 1) return
            EngineCancellation.checkInterrupt(lo)
            val mid = (lo + hi) ushr 1
            mergeSortCount(lo, mid)
            mergeSortCount(mid, hi)
            var p = lo
            var q = mid
            var outIdx = lo
            while (p < mid && q < hi) {
                if (ySorted[p] <= ySorted[q]) {
                    tmp[outIdx++] = ySorted[p++]
                } else {
                    discordant += (mid - p).toLong()
                    tmp[outIdx++] = ySorted[q++]
                }
            }
            while (p < mid) tmp[outIdx++] = ySorted[p++]
            while (q < hi) tmp[outIdx++] = ySorted[q++]
            System.arraycopy(tmp, lo, ySorted, lo, hi - lo)
        }

        // Before sorting y, also remember ties inside x groups do NOT swap order if already equal,
        // wait: equal x pairs ordered by y ascending NEVER invert inside the same x-tie group!
        mergeSortCount(0, n)

        // Now ySorted is globally sorted, so count tiesY in O(n)
        var tiesY = 0L
        var yi = 0
        while (yi < n) {
            var yj = yi + 1
            while (yj < n && ySorted[yj] == ySorted[yi]) yj++
            val runY = (yj - yi).toLong()
            if (runY > 1L) tiesY += runY * (runY - 1L) / 2L
            yi = yj
        }

        val n0 = n.toLong() * (n - 1L) / 2L
        val concordant = n0 - discordant - tiesX - tiesY + tiesXY
        val denom = sqrt(((n0 - tiesX).toDouble() * (n0 - tiesY).toDouble()).coerceAtLeast(1.0))
        val tau = ((concordant - discordant).toDouble() / denom).coerceIn(-1.0, 1.0)
        val sdTau = sqrt((2.0 * (2 * n + 5)) / (9.0 * n * (n - 1)).coerceAtLeast(1.0))
        val z = abs(tau) / sdTau
        val p2 = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(z))
        return tau to if (twoTailed) p2 else p2 / 2.0
    }

    /**
     * In-place stable merge sort of (keys[0 until count], weights[0 until count]) ascending by keys.
     * Preserves tie order identically to Kotlin's sortedBy without allocating List<Pair<Double, Double>>.
     */
    fun sortParallelDoublesStable(keys: DoubleArray, weights: DoubleArray, count: Int) {
        if (count <= 1) return
        val tmpK = DoubleArray(count)
        val tmpW = DoubleArray(count)

        fun sort(lo: Int, hi: Int) {
            if (hi - lo <= 16) {
                for (i in (lo + 1) until hi) {
                    val kv = keys[i]
                    val wv = weights[i]
                    var j = i - 1
                    while (j >= lo && keys[j] > kv) {
                        keys[j + 1] = keys[j]
                        weights[j + 1] = weights[j]
                        j--
                    }
                    keys[j + 1] = kv
                    weights[j + 1] = wv
                }
                return
            }
            EngineCancellation.checkInterrupt(lo)
            val mid = (lo + hi) ushr 1
            sort(lo, mid)
            sort(mid, hi)
            if (keys[mid - 1] <= keys[mid]) return
            var p = lo
            var q = mid
            var out = lo
            while (p < mid && q < hi) {
                if (keys[p] <= keys[q]) {
                    tmpK[out] = keys[p]
                    tmpW[out] = weights[p]
                    p++
                } else {
                    tmpK[out] = keys[q]
                    tmpW[out] = weights[q]
                    q++
                }
                out++
            }
            while (p < mid) {
                tmpK[out] = keys[p]
                tmpW[out] = weights[p]
                p++; out++
            }
            while (q < hi) {
                tmpK[out] = keys[q]
                tmpW[out] = weights[q]
                q++; out++
            }
            System.arraycopy(tmpK, lo, keys, lo, hi - lo)
            System.arraycopy(tmpW, lo, weights, lo, hi - lo)
        }

        sort(0, count)
    }
}

internal class PrimitiveDoubleBuffer(initialCap: Int = 32) {
    private var data = DoubleArray(initialCap.coerceAtLeast(8))
    var size: Int = 0
        private set

    fun add(v: Double) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun toDoubleArray(): DoubleArray = if (size == data.size) data else data.copyOf(size)
}

internal class PrimitiveIntBuffer(initialCap: Int = 32) {
    private var data = IntArray(initialCap.coerceAtLeast(8))
    var size: Int = 0
        private set

    fun add(v: Int) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun toIntArray(): IntArray = if (size == data.size) data else data.copyOf(size)
}
