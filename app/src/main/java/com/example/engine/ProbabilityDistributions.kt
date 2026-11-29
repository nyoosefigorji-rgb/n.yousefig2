package com.example.engine

import android.app.ActivityManager
import android.content.Context
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight explicit memory & cache budget manager.
 * Reads device memory constraints without retaining Context and avoids GC/finalization hints.
 */
object MemoryResourceGuard {

    data class MemorySnapshot(
        val usedBytes: Long,
        val maxBytes: Long,
        val freeBytes: Long,
        val usageRatio: Float,
        val isLowRamDevice: Boolean,
        val memoryClassMb: Int
    )

    @Volatile
    private var memoryClassMb: Int = 128

    @Volatile
    private var lowRamDevice: Boolean = false

    private val cacheTrimmers = ConcurrentHashMap<String, () -> Unit>()

    fun init(context: Context) {
        runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                memoryClassMb = am.memoryClass.coerceAtLeast(16)
                lowRamDevice = am.isLowRamDevice
            }
        }
    }

    fun isLowRamDevice(): Boolean = lowRamDevice

    fun currentSnapshot(): MemorySnapshot {
        val rt = Runtime.getRuntime()
        val max = rt.maxMemory().coerceAtLeast(16L * 1024L * 1024L)
        val total = rt.totalMemory().coerceAtLeast(0L)
        val free = rt.freeMemory().coerceAtLeast(0L)
        val used = (total - free).coerceAtLeast(0L)
        val available = (max - used).coerceAtLeast(0L)
        val ratio = (used.toDouble() / max.toDouble()).toFloat().coerceIn(0f, 1f)
        return MemorySnapshot(
            usedBytes = used,
            maxBytes = max,
            freeBytes = available,
            usageRatio = ratio,
            isLowRamDevice = lowRamDevice,
            memoryClassMb = memoryClassMb
        )
    }

    fun columnCacheBudgetBytes(): Long {
        val snap = currentSnapshot()
        val cap = if (snap.isLowRamDevice) 24L * 1024L * 1024L else 48L * 1024L * 1024L
        return (snap.maxBytes * 0.14).toLong().coerceIn(8L * 1024L * 1024L, cap)
    }

    fun pivotCacheBudgetBytes(): Long {
        val snap = currentSnapshot()
        val cap = if (snap.isLowRamDevice) 8L * 1024L * 1024L else 16L * 1024L * 1024L
        return (snap.maxBytes * 0.04).toLong().coerceIn(3L * 1024L * 1024L, cap)
    }

    fun undoBudgetBytes(): Long {
        val snap = currentSnapshot()
        val cap = if (snap.isLowRamDevice) 16L * 1024L * 1024L else 40L * 1024L * 1024L
        return (snap.maxBytes * 0.10).toLong().coerceIn(4L * 1024L * 1024L, cap)
    }

    fun safeImportBudgetBytes(): Long {
        val snap = currentSnapshot()
        return (snap.freeBytes * 0.55).toLong().coerceAtLeast(4L * 1024L * 1024L)
    }

    fun adaptiveChunkSize(base: Int = 2048): Int {
        val snap = currentSnapshot()
        return when {
            snap.isLowRamDevice || snap.usageRatio >= 0.82f -> (base / 4).coerceAtLeast(256)
            snap.usageRatio >= 0.65f -> (base / 2).coerceAtLeast(512)
            else -> base.coerceAtLeast(512)
        }
    }

    fun estimateOperationMemoryBytes(rows: Int, cols: Int, bytesPerCell: Double = 24.0): Long {
        if (rows <= 0 || cols <= 0) return 0L
        val prod = rows.toDouble() * cols.toDouble() * bytesPerCell
        return if (prod >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else prod.toLong()
    }

    fun canSafelyAllocate(estimatedBytes: Long, safetyFactor: Double = 0.70): Boolean {
        if (estimatedBytes <= 0L) return true
        val snap = currentSnapshot()
        return estimatedBytes <= (snap.freeBytes * safetyFactor).toLong()
    }

    fun registerCacheTrimmer(key: String, action: () -> Unit) {
        cacheTrimmers[key] = action
    }

    fun unregisterCacheTrimmer(key: String) {
        cacheTrimmers.remove(key)
    }

    fun trimRegisteredCaches() {
        for (action in cacheTrimmers.values) {
            runCatching { action() }
        }
    }

    inline fun <T> withScratchDoubleArray(size: Int, block: (DoubleArray) -> T): T {
        val arr = DoubleArray(size.coerceAtLeast(0))
        return block(arr)
    }

    inline fun <T> withScratchBuffers(vararg arrays: DoubleArray?, block: () -> T): T {
        return block()
    }

    fun releaseAfterProcedure(triggerLightTrim: Boolean = false) {
        if (triggerLightTrim || currentSnapshot().usageRatio >= 0.85f) {
            trimRegisteredCaches()
        }
    }

    fun runtimeMemorySummary(): String {
        val snap = currentSnapshot()
        val usedMb = snap.usedBytes / (1024.0 * 1024.0)
        val maxMb = snap.maxBytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB / %.0f MB", usedMb, maxMb)
    }
}

object ProbabilityDistributions {

    private const val EPS = 1e-12
    private val LANCZOS_COEFF = doubleArrayOf(
        0.99999999999980993,
        676.5203681218851,
        -1259.1392167224028,
        771.32342877765313,
        -176.61502916214059,
        12.507343278686905,
        -0.13857109526572012,
        9.9843695780195716e-6,
        1.5056327351493116e-7
    )

    fun logGamma(z: Double): Double {
        if (z < 0.5) {
            return ln(PI / sin(PI * z)) - logGamma(1.0 - z)
        }
        val shifted = z - 1.0
        var x = LANCZOS_COEFF[0]
        for (i in 1 until LANCZOS_COEFF.size) {
            x += LANCZOS_COEFF[i] / (shifted + i)
        }
        val t = shifted + 7.5
        return 0.5 * ln(2.0 * PI) + (shifted + 0.5) * ln(t) - t + ln(x)
    }

    fun normalCdf(z: Double): Double {
        if (z.isNaN()) return Double.NaN
        if (z < -8.0) return 0.0
        if (z > 8.0) return 1.0
        val t = 1.0 / (1.0 + 0.2316419 * abs(z))
        val d = 0.3989422804014327 * exp(-0.5 * z * z)
        val prob = d * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return if (z >= 0.0) 1.0 - prob else prob
    }

    /** Acklam's rational approximation for inverse standard normal CDF (accuracy ~1.15e-9). */
    fun normalInv(pIn: Double): Double {
        val p = pIn.coerceIn(1e-15, 1.0 - 1e-15)
        val a = doubleArrayOf(
            -3.969683028665376e+01, 2.209460984245205e+02,
            -2.759285104469687e+02, 1.383577518672690e+02,
            -3.066479806614716e+01, 2.506628277459239e+00
        )
        val b = doubleArrayOf(
            -5.447609879822406e+01, 1.615858368580409e+02,
            -1.556989798598866e+02, 6.680131188771972e+01,
            -1.328068155288572e+01
        )
        val c = doubleArrayOf(
            -7.784894002430293e-03, -3.223964580411365e-01,
            -2.400758277161838e+00, -2.549732539343734e+00,
            4.374664141464968e+00, 2.938163982698783e+00
        )
        val d = doubleArrayOf(
            7.784695709041462e-03, 3.224671290700398e-01,
            2.445134137142996e+00, 3.754408661907416e+00
        )
        val pLow = 0.02425
        val pHigh = 1.0 - pLow
        return when {
            p < pLow -> {
                val q = sqrt(-2.0 * ln(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
            p <= pHigh -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0)
            }
            else -> {
                val q = sqrt(-2.0 * ln(1.0 - p))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
        }
    }

    fun regularizedIncompleteBeta(x: Double, a: Double, b: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        val bt = exp(logGamma(a + b) - logGamma(a) - logGamma(b) + a * ln(x) + b * ln(1.0 - x))
        return if (x < (a + 1.0) / (a + b + 2.0)) {
            bt * betacf(a, b, x) / a
        } else {
            1.0 - bt * betacf(b, a, 1.0 - x) / b
        }.coerceIn(0.0, 1.0)
    }

    private fun betacf(a: Double, b: Double, x: Double): Double {
        val fpmin = 1e-30
        val qab = a + b
        val qap = a + 1.0
        val qam = a - 1.0
        var c = 1.0
        var d = 1.0 - qab * x / qap
        if (abs(d) < fpmin) d = fpmin
        d = 1.0 / d
        var h = d
        for (m in 1..200) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((qam + m2) * (a + m2))
            d = 1.0 + aa * d
            if (abs(d) < fpmin) d = fpmin
            c = 1.0 + aa / c
            if (abs(c) < fpmin) c = fpmin
            d = 1.0 / d
            h *= d * c
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
            d = 1.0 + aa * d
            if (abs(d) < fpmin) d = fpmin
            c = 1.0 + aa / c
            if (abs(c) < fpmin) c = fpmin
            d = 1.0 / d
            val del = d * c
            h *= del
            if (abs(del - 1.0) < 3e-11) break
        }
        return h
    }

    fun regularizedIncompleteGammaQ(a: Double, x: Double): Double {
        if (x <= 0.0 || a <= 0.0) return 1.0
        return if (x < a + 1.0) {
            // Series representation for P(a,x), return 1 - P
            var ap = a
            var sum = 1.0 / a
            var del = sum
            for (n in 1..200) {
                ap += 1.0
                del *= x / ap
                sum += del
                if (abs(del) < abs(sum) * EPS) break
            }
            val p = sum * exp(-x + a * ln(x) - logGamma(a))
            (1.0 - p).coerceIn(0.0, 1.0)
        } else {
            // Continued fraction for Q(a,x)
            val fpmin = 1e-30
            var b = x + 1.0 - a
            var c = 1.0 / fpmin
            var d = 1.0 / b
            var h = d
            for (i in 1..200) {
                val an = -i * (i - a)
                b += 2.0
                d = an * d + b
                if (abs(d) < fpmin) d = fpmin
                c = b + an / c
                if (abs(c) < fpmin) c = fpmin
                d = 1.0 / d
                val del = d * c
                h *= del
                if (abs(del - 1.0) < EPS) break
            }
            (exp(-x + a * ln(x) - logGamma(a)) * h).coerceIn(0.0, 1.0)
        }
    }

    /** Two-tailed p-value for Student's t distribution. */
    fun pValueT(tStat: Double, df: Double): Double {
        if (tStat.isNaN() || df <= 0.0) return 1.0
        val t2 = tStat * tStat
        val x = df / (df + t2)
        return regularizedIncompleteBeta(x, df / 2.0, 0.5).coerceIn(0.0, 1.0)
    }

    /** Critical t-value for two-tailed confidence level (e.g. alpha=0.05 -> 95% CI). */
    fun tCritical(df: Double, alpha: Double = 0.05): Double {
        if (df <= 0.0) return 1.96
        if (df > 1000.0) return normalInv(1.0 - alpha / 2.0)
        var lo = 0.0
        var hi = 50.0
        for (iter in 0 until 45) {
            val mid = 0.5 * (lo + hi)
            if (pValueT(mid, df) > alpha) lo = mid else hi = mid
        }
        return 0.5 * (lo + hi)
    }

    /** Upper-tail p-value for F distribution. */
    fun pValueF(fStat: Double, df1: Double, df2: Double): Double {
        if (fStat.isNaN() || fStat <= 0.0 || df1 <= 0.0 || df2 <= 0.0) return 1.0
        val x = df2 / (df2 + df1 * fStat)
        return regularizedIncompleteBeta(x, df2 / 2.0, df1 / 2.0).coerceIn(0.0, 1.0)
    }

    /** Upper-tail p-value for Chi-Square distribution. */
    fun pValueChiSquare(chi2: Double, df: Double): Double {
        if (chi2.isNaN() || chi2 <= 0.0 || df <= 0.0) return 1.0
        return regularizedIncompleteGammaQ(df / 2.0, chi2 / 2.0).coerceIn(0.0, 1.0)
    }

    /** Exact two-tailed Binomial test p-value (SPSS Binomial method). */
    fun pValueBinomialExact(k: Int, n: Int, p: Double): Double {
        if (n <= 0) return 1.0
        val pp = p.coerceIn(1e-12, 1.0 - 1e-12)
        val logP = ln(pp)
        val logQ = ln(1.0 - pp)
        val logN = logGamma(n + 1.0)
        fun pmf(i: Int): Double = exp(logN - logGamma(i + 1.0) - logGamma(n - i + 1.0) + i * logP + (n - i) * logQ)

        val pObs = pmf(k)
        return if (abs(pp - 0.5) < 1e-9) {
            // Symmetric: double smaller tail
            var tail = 0.0
            val m = min(k, n - k)
            for (i in 0..m) tail += pmf(i)
            (2.0 * tail).coerceIn(0.0, 1.0)
        } else {
            // Sum all outcomes with probability <= pObs * (1 + 1e-9)
            var total = 0.0
            for (i in 0..n) {
                val pr = pmf(i)
                if (pr <= pObs * (1.0 + 1e-9)) total += pr
            }
            total.coerceIn(0.0, 1.0)
        }
    }

    /** Kolmogorov-Smirnov asymptotic two-tailed p-value from Z = sqrt(N)*D. */
    fun pValueKS(z: Double): Double {
        if (z <= 0.0) return 1.0
        if (z < 0.27) return 1.0
        val z2 = z * z
        var sum = 0.0
        for (k in 1..100) {
            val term = exp(-(2 * k - 1) * (2 * k - 1) * PI * PI / (8.0 * z2))
            sum += term
            if (term < 1e-12) break
        }
        return (1.0 - (sqrt(2.0 * PI) / z) * sum).coerceIn(0.0, 1.0)
    }

    /** Royston-based Shapiro-Wilk normality approximation (3 <= n <= 5000). Returns Triple(W, df, pValue). */
    fun shapiroWilkTest(sorted: DoubleArray, nIn: Int): Triple<Double, Int, Double> {
        val n = min(nIn, 5000)
        if (n < 3) return Triple(1.0, n, 1.0)
        var sum = 0.0
        for (i in 0 until n) sum += sorted[i]
        val mean = sum / n
        var ssq = 0.0
        for (i in 0 until n) {
            val d = sorted[i] - mean
            ssq += d * d
        }
        if (ssq <= 1e-15) return Triple(1.0, n, 1.0)

        val a = DoubleArray(n)
        try {
            val u = 1.0 / sqrt(n.toDouble())
            val m = DoubleArray(n)
            var mNorm2 = 0.0
            for (i in 0 until n) {
                val mi = normalInv((i + 1 - 0.375) / (n + 0.25))
                m[i] = mi
                mNorm2 += mi * mi
            }
            val sqrtM = sqrt(mNorm2)
            for (i in 0 until n) m[i] /= sqrtM

            // Royston 1995 polynomial weights for endpoints
            val c1 = -2.706056 * u.pow(5) + 4.434685 * u.pow(4) - 2.071190 * u.pow(3) - 0.147981 * u * u + 0.221157 * u + m[n - 1]
            a[n - 1] = c1
            a[0] = -c1
            if (n > 5) {
                val c2 = -3.582633 * u.pow(5) + 5.682633 * u.pow(4) - 1.752461 * u.pow(3) - 0.293762 * u * u + 0.042981 * u + m[n - 2]
                a[n - 2] = c2
                a[1] = -c2
                val phi = (mNorm2 - 2.0 * m[n - 1] * m[n - 1] - 2.0 * m[n - 2] * m[n - 2]) /
                    (1.0 - 2.0 * a[n - 1] * a[n - 1] - 2.0 * a[n - 2] * a[n - 2]).coerceAtLeast(1e-12)
                val sqrtPhi = sqrt(phi.coerceAtLeast(1e-12))
                for (i in 2 until n - 2) {
                    a[i] = m[i] / sqrtPhi
                }
            } else {
                val phi = (mNorm2 - 2.0 * m[n - 1] * m[n - 1]) /
                    (1.0 - 2.0 * a[n - 1] * a[n - 1]).coerceAtLeast(1e-12)
                val sqrtPhi = sqrt(phi.coerceAtLeast(1e-12))
                for (i in 1 until n - 1) {
                    a[i] = m[i] / sqrtPhi
                }
            }
            Arrays.fill(m, 0.0)

            var num = 0.0
            for (i in 0 until n) num += a[i] * sorted[i]
            val w = ((num * num) / ssq).coerceIn(0.0, 1.0)

            val logN = ln(n.toDouble())
            val pVal = if (n <= 11) {
                val gamma = 0.459 * n - 2.273
                val wTrans = -ln((gamma - (-ln((1.0 - w).coerceAtLeast(1e-12)))).coerceAtLeast(1e-12))
                val mu = -0.0006714 * n * n * n + 0.025054 * n * n - 0.39978 * n + 0.5440
                val sigma = exp(-0.0020322 * n * n * n + 0.062767 * n * n - 0.77857 * n + 1.3822)
                1.0 - normalCdf((wTrans - mu) / sigma.coerceAtLeast(1e-6))
            } else {
                val mu = 0.0038915 * logN.pow(3) - 0.083751 * logN.pow(2) - 0.31082 * logN - 1.5861
                val sigma = exp(0.0030302 * logN.pow(2) - 0.082676 * logN - 0.4803)
                val z = (ln((1.0 - w).coerceAtLeast(1e-12)) - mu) / sigma.coerceAtLeast(1e-6)
                1.0 - normalCdf(z)
            }
            return Triple(w, n, pVal.coerceIn(0.0, 1.0))
        } finally {
            Arrays.fill(a, 0.0)
        }
    }

    /** Lilliefors-corrected Kolmogorov-Smirnov test for normality (Explore procedure). Returns (D, df, pValue). */
    fun kolmogorovSmirnovLilliefors(sorted: DoubleArray, n: Int): Triple<Double, Int, Double> {
        if (n < 4) return Triple(0.0, n, 1.0)
        var mean = 0.0
        for (i in 0 until n) mean += sorted[i]
        mean /= n
        var m2 = 0.0
        for (i in 0 until n) {
            val d = sorted[i] - mean
            m2 += d * d
        }
        val sd = sqrt(m2 / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-12)
        var maxD = 0.0
        for (i in 0 until n) {
            val f = normalCdf((sorted[i] - mean) / sd)
            val dPlus = (i + 1).toDouble() / n - f
            val dMinus = f - i.toDouble() / n
            maxD = max(maxD, max(abs(dPlus), abs(dMinus)))
        }
        // Dallal-Wilkinson / SPSS Lilliefors p-value approximation
        val adjustedZ = maxD * (sqrt(n.toDouble()) - 0.01 + 0.85 / sqrt(n.toDouble()))
        val pVal = exp(-7.01256 * adjustedZ * adjustedZ * (1.0 + 0.24 * adjustedZ / n.toDouble())).coerceIn(0.0, 1.0)
        return Triple(maxD, n, if (pVal > 0.20) 0.20 else pVal)
    }

    /** Format p-value in authentic SPSS style: "<.001" or ".034". */
    fun formatSig(p: Double): String {
        val clamped = p.coerceIn(0.0, 1.0)
        return if (clamped < 0.0005) "<.001" else String.format(Locale.US, "%.3f", clamped)
    }

    /** Flat n*n symmetric linear solver: A * x = b using Gaussian elimination with partial pivoting. */
    fun solveLinearSystem(aFlat: DoubleArray, b: DoubleArray, n: Int): DoubleArray? {
        if (n <= 0) return DoubleArray(0)
        val a = aFlat.copyOf()
        val rhs = b.copyOf()
        return try {
            for (k in 0 until n) {
                var pivotRow = k
                var maxVal = abs(a[k * n + k])
                for (i in k + 1 until n) {
                    val v = abs(a[i * n + k])
                    if (v > maxVal) {
                        maxVal = v
                        pivotRow = i
                    }
                }
                if (maxVal < 1e-12) return null
                if (pivotRow != k) {
                    for (j in k until n) {
                        val tmp = a[k * n + j]
                        a[k * n + j] = a[pivotRow * n + j]
                        a[pivotRow * n + j] = tmp
                    }
                    val tmpB = rhs[k]
                    rhs[k] = rhs[pivotRow]
                    rhs[pivotRow] = tmpB
                }
                val diag = a[k * n + k]
                for (i in k + 1 until n) {
                    val factor = a[i * n + k] / diag
                    a[i * n + k] = 0.0
                    for (j in k + 1 until n) {
                        a[i * n + j] -= factor * a[k * n + j]
                    }
                    rhs[i] -= factor * rhs[k]
                }
            }
            val x = DoubleArray(n)
            for (i in n - 1 downTo 0) {
                var s = rhs[i]
                for (j in i + 1 until n) {
                    s -= a[i * n + j] * x[j]
                }
                x[i] = s / a[i * n + i]
            }
            x
        } finally {
            Arrays.fill(a, 0.0)
            Arrays.fill(rhs, 0.0)
        }
    }

    /** Invert an n x n matrix via Gauss-Jordan elimination on flat DoubleArray. Returns null if singular. */
    fun invertMatrix(mFlat: DoubleArray, n: Int): DoubleArray? {
        if (n <= 0) return DoubleArray(0)
        val work = mFlat.copyOf()
        val inv = DoubleArray(n * n)
        for (i in 0 until n) inv[i * n + i] = 1.0
        return try {
            for (k in 0 until n) {
                var pivotRow = k
                var maxVal = abs(work[k * n + k])
                for (i in k + 1 until n) {
                    val v = abs(work[i * n + k])
                    if (v > maxVal) {
                        maxVal = v
                        pivotRow = i
                    }
                }
                if (maxVal < 1e-12) return null
                if (pivotRow != k) {
                    for (j in 0 until n) {
                        val t1 = work[k * n + j]; work[k * n + j] = work[pivotRow * n + j]; work[pivotRow * n + j] = t1
                        val t2 = inv[k * n + j]; inv[k * n + j] = inv[pivotRow * n + j]; inv[pivotRow * n + j] = t2
                    }
                }
                val diag = work[k * n + k]
                for (j in 0 until n) {
                    work[k * n + j] /= diag
                    inv[k * n + j] /= diag
                }
                for (i in 0 until n) {
                    if (i == k) continue
                    val factor = work[i * n + k]
                    if (abs(factor) < 1e-15) continue
                    for (j in 0 until n) {
                        work[i * n + j] -= factor * work[k * n + j]
                        inv[i * n + j] -= factor * inv[k * n + j]
                    }
                }
            }
            inv
        } finally {
            Arrays.fill(work, 0.0)
        }
    }

    /** Determinant via LU decomposition on flat n x n matrix. */
    fun determinant(mFlat: DoubleArray, n: Int): Double {
        if (n <= 0) return 1.0
        val a = mFlat.copyOf()
        return try {
            var det = 1.0
            for (k in 0 until n) {
                var pivot = k
                var maxVal = abs(a[k * n + k])
                for (i in k + 1 until n) {
                    val v = abs(a[i * n + k])
                    if (v > maxVal) { maxVal = v; pivot = i }
                }
                if (maxVal < 1e-15) return 0.0
                if (pivot != k) {
                    for (j in k until n) {
                        val tmp = a[k * n + j]; a[k * n + j] = a[pivot * n + j]; a[pivot * n + j] = tmp
                    }
                    det = -det
                }
                val diag = a[k * n + k]
                det *= diag
                for (i in k + 1 until n) {
                    val f = a[i * n + k] / diag
                    for (j in k + 1 until n) a[i * n + j] -= f * a[k * n + j]
                }
            }
            det
        } finally {
            Arrays.fill(a, 0.0)
        }
    }

    /**
     * Jacobi eigenvalue decomposition for symmetric n x n matrices.
     * Returns Pair(eigenvaluesDesc, eigenvectorsFlatRowMajor[row * n + comp]).
     */
    fun jacobiEigenSymmetric(symFlat: DoubleArray, n: Int): Pair<DoubleArray, DoubleArray> {
        if (n <= 0) return DoubleArray(0) to DoubleArray(0)
        val a = symFlat.copyOf()
        val v = DoubleArray(n * n)
        for (i in 0 until n) v[i * n + i] = 1.0
        try {
            val maxIter = 80 * n * n
            for (iter in 0 until maxIter) {
                var p = 0; var q = 1; var maxOff = 0.0
                for (i in 0 until n) {
                    for (j in i + 1 until n) {
                        val valAbs = abs(a[i * n + j])
                        if (valAbs > maxOff) { maxOff = valAbs; p = i; q = j }
                    }
                }
                if (maxOff < 1e-11) break
                val app = a[p * n + p]
                val aqq = a[q * n + q]
                val apq = a[p * n + q]
                val phi = 0.5 * kotlin.math.atan2(2.0 * apq, aqq - app)
                val c = cos(phi)
                val s = sin(phi)

                a[p * n + p] = c * c * app - 2.0 * s * c * apq + s * s * aqq
                a[q * n + q] = s * s * app + 2.0 * s * c * apq + c * c * aqq
                a[p * n + q] = 0.0
                a[q * n + p] = 0.0

                for (r in 0 until n) {
                    if (r == p || r == q) continue
                    val arp = a[r * n + p]
                    val arq = a[r * n + q]
                    a[r * n + p] = c * arp - s * arq
                    a[p * n + r] = a[r * n + p]
                    a[r * n + q] = s * arp + c * arq
                    a[q * n + r] = a[r * n + q]
                }
                for (r in 0 until n) {
                    val vrp = v[r * n + p]
                    val vrq = v[r * n + q]
                    v[r * n + p] = c * vrp - s * vrq
                    v[r * n + q] = s * vrp + c * vrq
                }
            }
            val rawVals = DoubleArray(n) { i -> a[i * n + i] }
            val order = (0 until n).sortedByDescending { rawVals[it] }
            val eigVals = DoubleArray(n) { idx -> rawVals[order[idx]] }
            val eigVecs = DoubleArray(n * n)
            for (r in 0 until n) {
                for (c in 0 until n) {
                    eigVecs[r * n + c] = v[r * n + order[c]]
                }
            }
            return eigVals to eigVecs
        } finally {
            Arrays.fill(a, 0.0)
            Arrays.fill(v, 0.0)
        }
    }
}
