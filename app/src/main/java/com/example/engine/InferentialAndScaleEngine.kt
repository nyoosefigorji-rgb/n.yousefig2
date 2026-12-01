package com.example.engine

import com.example.model.AppOptions
import com.example.model.BoxplotStats
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.Dataset
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.ScatterPoint
import com.example.model.VariableDef
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ReliabilityModel(val label: String, val syntaxKeyword: String) {
    ALPHA("Alpha (Cronbach's Alpha)", "ALPHA"),
    SPLIT_HALF("Split-Half", "SPLIT"),
    GUTTMAN("Guttman", "GUTTMAN"),
    PARALLEL("Parallel", "PARALLEL"),
    STRICT_PARALLEL("Strict Parallel", "STRICT")
}

enum class ReliabilityAnovaMode(val label: String) {
    NONE("None"),
    F_TEST("F test"),
    FRIEDMAN("Friedman chi-square"),
    COCHRAN_Q("Cochran chi-square")
}

enum class IccModel(val label: String, val syntaxKeyword: String) {
    ONEWAY_RANDOM("One-Way Random", "ONEWAY"),
    TWOWAY_RANDOM("Two-Way Random", "RANDOM"),
    TWOWAY_MIXED("Two-Way Mixed", "MIXED")
}

enum class IccType(val label: String, val syntaxKeyword: String) {
    CONSISTENCY("Consistency", "CONSISTENCY"),
    ABSOLUTE_AGREEMENT("Absolute Agreement", "ABSOLUTE")
}

enum class PairedEffectSizeStandardizer(val label: String) {
    SD_DIFFERENCE("Standard deviation of the difference"),
    CORRECTED_SD_DIFFERENCE("Corrected standard deviation of the difference"),
    AVERAGE_OF_VARIANCES("Average of variances")
}

enum class PostHocMethod(val label: String, val equalVariancesAssumed: Boolean = true) {
    LSD("LSD", true),
    BONFERRONI("Bonferroni", true),
    SIDAK("Sidak", true),
    SCHEFFE("Scheffe", true),
    SNK("S-N-K", true),
    TUKEY("Tukey", true),
    DUNCAN("Duncan", true),
    TAMHANE_T2("Tamhane's T2", false),
    DUNNETT_T3("Dunnett's T3", false),
    GAMES_HOWELL("Games-Howell", false),
    DUNNETT_C("Dunnett's C", false)
}

enum class CorrCoefficient(val label: String) {
    PEARSON("Pearson"),
    SPEARMAN("Spearman"),
    KENDALL("Kendall's tau-b")
}

enum class SpearmanCiMethod(val label: String) {
    FIELLER("Fieller, Hartley, and Pearson"),
    BONETT_WRIGHT("Bonett and Wright"),
    CARUSO_CLIFF("Caruso and Cliff")
}

enum class ExploreDisplayMode(val label: String) {
    BOTH("Both"),
    STATISTICS("Statistics"),
    PLOTS("Plots")
}

enum class ExploreBoxplotMode(val label: String) {
    FACTOR_TOGETHER("Factor levels together"),
    DEPENDENTS_TOGETHER("Dependents together"),
    NONE("None")
}

enum class ExploreSpreadLevelMode(val label: String) {
    NONE("None"),
    POWER_ESTIMATION("Power estimation"),
    TRANSFORMED("Transformed"),
    UNTRANSFORMED("Untransformed")
}

enum class ExploreTransformType(val label: String, val syntaxKeyword: String) {
    NATURAL_LOG("Natural log", "LN"),
    ONE_OVER_SQRT("1/Square root", "1/SQRT"),
    RECIPROCAL("Reciprocal", "RECIPROCAL"),
    SQRT("Square root", "SQRT"),
    SQUARE("Square", "SQUARE"),
    CUBE("Cube", "CUBE")
}

object InferentialAndScaleEngine {

    private fun extractDoubleArray(rows: List<Map<String, String>>, v: VariableDef): DoubleArray {
        var cap = min(rows.size, 512).coerceAtLeast(16)
        var arr = DoubleArray(cap)
        var n = 0
        val name = v.name
        var rIdx = 0
        for (r in rows) {
            EngineCancellation.checkInterrupt(rIdx++)
            val raw = r[name]
            if (v.isMissingValue(raw)) continue
            val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: continue
            if (n == cap) {
                cap *= 2
                arr = arr.copyOf(cap)
            }
            arr[n++] = d
        }
        return arr.copyOf(n)
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val pos = p * (sorted.size - 1)
        val lo = floor(pos).toInt()
        val hi = ceil(pos).toInt()
        val frac = pos - lo
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
    }

    private fun ciPercentLabel(confidenceLevel: Double): String {
        val pct = confidenceLevel * 100.0
        return if (abs(pct - pct.toInt()) < 1e-6) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
    }

    private fun formatAlpha(alpha: Double): String {
        val s = String.format(Locale.US, "%.3f", alpha).trimEnd('0').trimEnd('.')
        return if (s.startsWith("0.")) s.substring(1) else s
    }

    private fun decisionLabel(p: Double, alpha: Double): String {
        if (p.isNaN()) return "-"
        val aStr = formatAlpha(alpha)
        return if (p < alpha) "Reject H0 (p < $aStr)" else "Retain H0 (p >= $aStr)"
    }

    private fun fCritical(df1: Double, df2: Double, alpha: Double): Double {
        if (df1 <= 0.0 || df2 <= 0.0) return 1.0
        var lo = 0.0
        var hi = 100.0
        while (ProbabilityDistributions.pValueF(hi, df1, df2) > alpha && hi < 1e5) hi *= 2.0
        for (i in 0 until 40) {
            val mid = 0.5 * (lo + hi)
            if (ProbabilityDistributions.pValueF(mid, df1, df2) > alpha) lo = mid else hi = mid
        }
        return 0.5 * (lo + hi)
    }

    private fun computeMEstimators(sorted: DoubleArray): Map<String, Double> {
        val n = sorted.size
        if (n < 3) return emptyMap()
        val med = percentile(sorted, 0.50)
        val absDevs = DoubleArray(n) { abs(sorted[it] - med) }
        Arrays.sort(absDevs)
        val mad = percentile(absDevs, 0.50).coerceAtLeast(1e-9)
        val s = mad / 0.6745

        fun irls(weightFn: (Double) -> Double): Double {
            var est = med
            for (iter in 0 until 20) {
                var num = 0.0
                var den = 0.0
                for (x in sorted) {
                    val u = (x - est) / s
                    val w = weightFn(u)
                    num += w * x
                    den += w
                }
                if (den <= 1e-12) break
                val next = num / den
                if (abs(next - est) < 1e-7) { est = next; break }
                est = next
            }
            return est
        }

        val huber = irls { u -> val a = abs(u); if (a <= 1.339) 1.0 else 1.339 / a }
        val tukey = irls { u -> val a = abs(u); if (a < 4.685) (1.0 - (u / 4.685).pow(2)).pow(2) else 0.0 }
        val hampel = irls { u ->
            val a = abs(u)
            when {
                a <= 1.7 -> 1.0
                a <= 3.4 -> 1.7 / a
                a <= 8.5 -> 1.7 * (8.5 - a) / ((8.5 - 3.4) * a)
                else -> 0.0
            }
        }
        val andrews = irls { u ->
            val c = 1.34 * kotlin.math.PI
            if (abs(u) < 1e-9) 1.0 else if (abs(u) < c) kotlin.math.sin(u / 1.34) / (u / 1.34) else 0.0
        }
        return linkedMapOf(
            "Huber's M-Estimator" to huber,
            "Tukey's Biweight" to tukey,
            "Hampel's M-Estimator" to hampel,
            "Andrews' Wave" to andrews
        )
    }

    private fun weightedAveragePercentile(sorted: DoubleArray, p: Double): Double {
        val n = sorted.size
        if (n == 0) return 0.0
        if (n == 1) return sorted[0]
        val tc = p * (n + 1.0)
        if (tc <= 1.0) return sorted[0]
        if (tc >= n.toDouble()) return sorted[n - 1]
        val loIdx = floor(tc).toInt() - 1
        val frac = tc - floor(tc)
        return sorted[loIdx] + frac * (sorted[loIdx + 1] - sorted[loIdx])
    }

    private fun tukeyHinges(sorted: DoubleArray): Triple<Double, Double, Double> {
        val n = sorted.size
        if (n == 0) return Triple(0.0, 0.0, 0.0)
        if (n == 1) return Triple(sorted[0], sorted[0], sorted[0])
        val med = percentile(sorted, 0.50)
        val m = (n + 1.0) / 2.0
        val hDepth = (floor(m) + 1.0) / 2.0
        fun atOneBasedDepth(d: Double): Double {
            val clamped = d.coerceIn(1.0, n.toDouble())
            val lo = floor(clamped).toInt() - 1
            val hi = ceil(clamped).toInt() - 1
            val frac = clamped - floor(clamped)
            return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
        }
        val q1 = atOneBasedDepth(hDepth)
        val q3 = atOneBasedDepth(n + 1.0 - hDepth)
        return Triple(q1, med, q3)
    }

    private fun applyExploreTransform(x: Double, type: ExploreTransformType): Double? = when (type) {
        ExploreTransformType.NATURAL_LOG -> if (x > 0.0) kotlin.math.ln(x) else null
        ExploreTransformType.ONE_OVER_SQRT -> if (x > 0.0) 1.0 / sqrt(x) else null
        ExploreTransformType.RECIPROCAL -> if (abs(x) > 1e-12) 1.0 / x else null
        ExploreTransformType.SQRT -> if (x >= 0.0) sqrt(x) else null
        ExploreTransformType.SQUARE -> x * x
        ExploreTransformType.CUBE -> x * x * x
    }

    private data class LeveneMethodRow(
        val basis: String,
        val statistic: Double,
        val df1: Double,
        val df2: Double,
        val sig: Double
    )

    private fun computeLeveneFourRows(groupsSorted: List<DoubleArray>): List<LeveneMethodRow> {
        val gCount = groupsSorted.size
        if (gCount < 2) return emptyList()
        val totalN = groupsSorted.sumOf { it.size }
        if (totalN <= gCount) return emptyList()
        val dfBetween = (gCount - 1).toDouble()
        val dfWithin = (totalN - gCount).toDouble()

        fun oneWayLevene(centers: DoubleArray, useWelchAdjustedDf: Boolean = false): LeveneMethodRow? {
            val zMeans = DoubleArray(gCount)
            var zGrandSum = 0.0
            for (i in 0 until gCount) {
                val arr = groupsSorted[i]
                if (arr.isEmpty()) return null
                var zs = 0.0
                for (x in arr) zs += abs(x - centers[i])
                zMeans[i] = zs / arr.size
                zGrandSum += zs
            }
            val zGrand = zGrandSum / totalN
            var zSsb = 0.0
            var zSsw = 0.0
            val zVarDen = DoubleArray(gCount)
            for (i in 0 until gCount) {
                val arr = groupsSorted[i]
                zSsb += arr.size * (zMeans[i] - zGrand).pow(2)
                var ssGroup = 0.0
                for (x in arr) ssGroup += (abs(x - centers[i]) - zMeans[i]).pow(2)
                zSsw += ssGroup
                zVarDen[i] = ssGroup
            }
            val fVal = if (zSsw > 1e-12) (zSsb / dfBetween) / (zSsw / dfWithin) else 0.0
            val effDf2 = if (!useWelchAdjustedDf) {
                dfWithin
            } else {
                // Satterthwaite adjusted df for absolute deviations around group medians
                var sumTerm = 0.0
                for (i in 0 until gCount) {
                    val term = (1.0 - groupsSorted[i].size.toDouble() / totalN) * zVarDen[i]
                    sumTerm += term
                }
                val num = sumTerm * sumTerm
                var den = 0.0
                for (i in 0 until gCount) {
                    val term = (1.0 - groupsSorted[i].size.toDouble() / totalN) * zVarDen[i]
                    val d = (groupsSorted[i].size - 1).coerceAtLeast(1).toDouble()
                    den += (term * term) / d
                }
                if (den > 1e-12) (num / den).coerceIn(1.0, dfWithin) else dfWithin
            }
            val pVal = ProbabilityDistributions.pValueF(fVal, dfBetween, effDf2)
            return LeveneMethodRow("", fVal, dfBetween, effDf2, pVal)
        }

        val means = DoubleArray(gCount) { i -> groupsSorted[i].average() }
        val medians = DoubleArray(gCount) { i -> percentile(groupsSorted[i], 0.50) }
        val trimmedMeans = DoubleArray(gCount) { i ->
            val arr = groupsSorted[i]
            val kTrim = floor(arr.size * 0.05).toInt()
            if (arr.size - 2 * kTrim > 0) {
                var ts = 0.0
                for (idx in kTrim until (arr.size - kTrim)) ts += arr[idx]
                ts / (arr.size - 2 * kTrim)
            } else arr.average()
        }

        val out = mutableListOf<LeveneMethodRow>()
        oneWayLevene(means, false)?.let { out.add(it.copy(basis = "Based on Mean")) }
        oneWayLevene(medians, false)?.let { out.add(it.copy(basis = "Based on Median")) }
        oneWayLevene(medians, true)?.let { out.add(it.copy(basis = "Based on Median and with adjusted df")) }
        oneWayLevene(trimmedMeans, false)?.let { out.add(it.copy(basis = "Based on trimmed mean")) }
        return out
    }

    private fun buildExploreHistogramSpec(
        sorted: DoubleArray,
        title: String,
        xLabel: String,
        mean: Double,
        sd: Double
    ): ChartSpec {
        val n = sorted.size
        val minV = sorted.first()
        val maxV = sorted.last()
        val binCount = min(12, max(5, sqrt(n.toDouble()).roundToInt()))
        val step = ((maxV - minV) / binCount).takeIf { it > 0.0 } ?: 1.0
        val counts = IntArray(binCount)
        for (x in sorted) {
            val b = (((x - minV) / step).toInt()).coerceIn(0, binCount - 1)
            counts[b]++
        }
        val labels = (0 until binCount).map { b ->
            val lo = minV + b * step
            if (abs(lo) >= 100) "${lo.roundToInt()}" else com.example.model.formatCleanDecimal(lo, 1)
        }
        return ChartSpec(
            chartType = ChartType.HISTOGRAM,
            title = title,
            xAxisLabel = xLabel,
            yAxisLabel = "Frequency",
            categories = labels,
            series = listOf(ChartBarSeries("Frequency", counts.map { it.toDouble() })),
            showNormalCurve = true,
            normalMean = mean,
            normalStdDev = sd,
            sampleCount = n
        )
    }

    private fun buildExploreQQSpec(
        sorted: DoubleArray,
        title: String,
        mean: Double,
        sd: Double
    ): ChartSpec {
        val n = sorted.size
        val safeSd = sd.coerceAtLeast(1e-9)
        val countOut = min(n, 400)
        val stride = if (n > 400) n / 400.0 else 1.0
        val pts = ArrayList<ScatterPoint>(countOut)
        for (k in 0 until countOut) {
            val idx = (k * stride).toInt().coerceAtMost(n - 1)
            val rankProb = (idx + 0.5) / n
            val expVal = mean + safeSd * ProbabilityDistributions.normalInv(rankProb)
            pts.add(ScatterPoint(x = sorted[idx], y = expVal))
        }
        return ChartSpec(
            chartType = ChartType.QQ_PLOT,
            title = title,
            xAxisLabel = "Observed Value",
            yAxisLabel = "Expected Normal",
            scatterPoints = pts,
            sampleCount = n,
            referenceLine = true
        )
    }

    // -------------------------------------------------------------------------
    // 1. EXPLORE (Descriptives, M-Estimators, Percentiles, Outliers, Normality, Stem-Leaf, Histogram, Boxplot, Spread vs Level)
    // -------------------------------------------------------------------------
    fun runExplore(
        dataset: Dataset,
        depVarNames: List<String>,
        factorVarName: String?,
        includeDescriptives: Boolean,
        includeNormality: Boolean,
        includeStemAndLeaf: Boolean,
        includePlots: Boolean,
        confidenceLevel: Double? = null,
        includeMEstimators: Boolean = false,
        includeOutliers: Boolean = false,
        labelCasesVar: String? = null,
        displayMode: ExploreDisplayMode = ExploreDisplayMode.BOTH,
        includePercentiles: Boolean = false,
        boxplotMode: ExploreBoxplotMode = ExploreBoxplotMode.FACTOR_TOGETHER,
        includeHistogram: Boolean = false,
        spreadLevelMode: ExploreSpreadLevelMode = ExploreSpreadLevelMode.NONE,
        spreadTransform: ExploreTransformType = ExploreTransformType.NATURAL_LOG,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val allIndexedRows = dataset.activeCasesWithIndices()
        val depVars = depVarNames.mapNotNull { dataset.getVariable(it) }
        val factorVar = factorVarName?.let { dataset.getVariable(it) }
        val labelVar = labelCasesVar?.let { dataset.getVariable(it) }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Explore"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val showStats = displayMode != ExploreDisplayMode.PLOTS
        val showPlots = displayMode != ExploreDisplayMode.STATISTICS
        val effectiveBoxMode = if (!showPlots) ExploreBoxplotMode.NONE
        else if (!includePlots && boxplotMode == ExploreBoxplotMode.FACTOR_TOGETHER) ExploreBoxplotMode.NONE
        else boxplotMode

        val summaryRecords = mutableListOf<PivotRecord>()
        val descRecords = mutableListOf<PivotRecord>()
        val mEstRecords = mutableListOf<PivotRecord>()
        val percentileRecords = mutableListOf<PivotRecord>()
        val extremeRecords = mutableListOf<PivotRecord>()
        val normRecords = mutableListOf<PivotRecord>()
        val leveneRecords = mutableListOf<PivotRecord>()
        val spreadEstRecords = mutableListOf<PivotRecord>()
        val plotCharts = mutableListOf<OutputNode.ChartNode>()
        val combinedBoxStats = mutableListOf<BoxplotStats>()

        try {
            for (dv in depVars) {
                val groups: List<Pair<String, List<Pair<Int, Map<String, String>>>>> = if (factorVar != null) {
                    allIndexedRows
                        .filter { !factorVar.isMissingValue(it.second[factorVar.name]) }
                        .groupBy { factorVar.formatValue(it.second[factorVar.name].orEmpty(), true) }
                        .entries.sortedBy { it.key }.map { it.key to it.value }
                } else {
                    listOf("All Cases" to allIndexedRows)
                }

                val boxStats = mutableListOf<BoxplotStats>()
                val dvLbl = dv.displayHeader(options.outputVarDisplay)
                val groupSortedArrays = mutableListOf<Pair<String, DoubleArray>>()
                val spreadLogMedians = mutableListOf<Double>()
                val spreadLogIqrs = mutableListOf<Double>()
                val spreadLabels = mutableListOf<String>()

                for ((grpLabel, grpRows) in groups) {
                    val pairs = ArrayList<Pair<Double, String>>(grpRows.size)
                    var rCount = 0
                    for ((origIdx, r) in grpRows) {
                        EngineCancellation.checkInterrupt(rCount++)
                        val raw = r[dv.name]
                        if (dv.isMissingValue(raw)) continue
                        val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: continue
                        val lblText = if (labelVar != null) {
                            val lv = r[labelVar.name]
                            if (lv.isNullOrBlank()) (origIdx + 1).toString() else labelVar.formatValue(lv, true)
                        } else {
                            (origIdx + 1).toString()
                        }
                        pairs.add(d to lblText)
                    }
                    pairs.sortBy { it.first }
                    val vals = DoubleArray(pairs.size) { pairs[it].first }
                    try {
                        val validN = vals.size
                        val totalN = grpRows.size
                        val missN = totalN - validN
                        val grpTitle = if (factorVar != null) "$dvLbl ($grpLabel)" else dvLbl

                        summaryRecords.add(
                            PivotRecord(
                                dimensions = mapOf("Case" to grpTitle),
                                metrics = mapOf(
                                    "Valid N" to validN.toString(),
                                    "Valid %" to fmt1(if (totalN > 0) validN * 100.0 / totalN else 0.0) + "%",
                                    "Missing N" to missN.toString(),
                                    "Total N" to totalN.toString()
                                )
                            )
                        )
                        if (validN == 0) continue

                        groupSortedArrays.add(grpLabel to vals.copyOf())

                        var sum = 0.0
                        for (x in vals) sum += x
                        val mean = sum / validN
                        var m2 = 0.0; var m3 = 0.0; var m4 = 0.0
                        for (x in vals) {
                            val d = x - mean
                            val d2 = d * d
                            m2 += d2; m3 += d2 * d; m4 += d2 * d2
                        }
                        val variance = if (validN >= 2) m2 / (validN - 1) else 0.0
                        val sd = sqrt(variance)
                        val se = if (validN >= 2) sd / sqrt(validN.toDouble()) else 0.0
                        val tCrit = if (validN >= 2) ProbabilityDistributions.tCritical((validN - 1).toDouble(), alpha) else 0.0
                        val ciLo = mean - tCrit * se
                        val ciHi = mean + tCrit * se
                        val trimK = floor(validN * 0.05).toInt()
                        var trimSum = 0.0
                        for (i in trimK until (validN - trimK)) trimSum += vals[i]
                        val trimmedMean = if (validN - 2 * trimK > 0) trimSum / (validN - 2 * trimK) else mean

                        val q1 = percentile(vals, 0.25)
                        val median = percentile(vals, 0.50)
                        val q3 = percentile(vals, 0.75)
                        val iqr = q3 - q1
                        val skew = if (validN >= 3 && sd > 1e-12) {
                            (validN.toDouble() / ((validN - 1) * (validN - 2))) * (m3 / (sd * sd * sd))
                        } else 0.0
                        val skewSe = if (validN >= 3) sqrt((6.0 * validN * (validN - 1)) / ((validN - 2.0) * (validN + 1.0) * (validN + 3.0))) else 0.0
                        val kurt = if (validN >= 4 && sd > 1e-12) {
                            val n = validN.toDouble()
                            ((n * (n + 1)) / ((n - 1) * (n - 2) * (n - 3))) * (m4 / (variance * variance)) - (3.0 * (n - 1) * (n - 1)) / ((n - 2) * (n - 3))
                        } else 0.0
                        val kurtSe = if (validN >= 4) {
                            2.0 * skewSe * sqrt((validN * validN - 1.0) / ((validN - 3.0) * (validN + 5.0)))
                        } else 0.0

                        if (median > 0.0 && iqr > 0.0) {
                            spreadLogMedians.add(kotlin.math.ln(median))
                            spreadLogIqrs.add(kotlin.math.ln(iqr))
                            spreadLabels.add(grpLabel)
                        }

                        if (showStats && includeDescriptives) {
                            val statPairs = listOf(
                                "Mean" to Triple(fmt3(mean), fmt3(se), ""),
                                "$ciLbl CI Lower Bound" to Triple(fmt3(ciLo), "", ""),
                                "$ciLbl CI Upper Bound" to Triple(fmt3(ciHi), "", ""),
                                "5% Trimmed Mean" to Triple(fmt3(trimmedMean), "", ""),
                                "Median" to Triple(fmt3(median), "", ""),
                                "Variance" to Triple(fmt3(variance), "", ""),
                                "Std. Deviation" to Triple(fmt3(sd), "", ""),
                                "Minimum" to Triple(fmt2(vals.first()), "", ""),
                                "Maximum" to Triple(fmt2(vals.last()), "", ""),
                                "Range" to Triple(fmt2(vals.last() - vals.first()), "", ""),
                                "Interquartile Range" to Triple(fmt3(iqr), "", ""),
                                "Skewness" to Triple(fmt3(skew), fmt3(skewSe), ""),
                                "Kurtosis" to Triple(fmt3(kurt), fmt3(kurtSe), "")
                            )
                            statPairs.forEach { (stName, tup) ->
                                descRecords.add(
                                    PivotRecord(
                                        dimensions = mapOf("Group" to grpTitle, "Statistic" to stName),
                                        metrics = mapOf("Value" to tup.first, "Std. Error" to tup.second)
                                    )
                                )
                            }
                        }

                        if (showStats && includeMEstimators && validN >= 3) {
                            computeMEstimators(vals).forEach { (mName, mVal) ->
                                mEstRecords.add(
                                    PivotRecord(
                                        dimensions = mapOf("Group" to grpTitle, "Estimator" to mName),
                                        metrics = mapOf("Value" to fmt3(mVal))
                                    )
                                )
                            }
                        }

                        if (showStats && includePercentiles && validN >= 1) {
                            val (h25, h50, h75) = tukeyHinges(vals)
                            percentileRecords.add(
                                PivotRecord(
                                    dimensions = mapOf("Group" to grpTitle, "Method" to "Weighted Average (Definition 1)"),
                                    metrics = mapOf(
                                        "5" to fmt3(weightedAveragePercentile(vals, 0.05)),
                                        "10" to fmt3(weightedAveragePercentile(vals, 0.10)),
                                        "25" to fmt3(weightedAveragePercentile(vals, 0.25)),
                                        "50" to fmt3(weightedAveragePercentile(vals, 0.50)),
                                        "75" to fmt3(weightedAveragePercentile(vals, 0.75)),
                                        "90" to fmt3(weightedAveragePercentile(vals, 0.90)),
                                        "95" to fmt3(weightedAveragePercentile(vals, 0.95))
                                    )
                                )
                            )
                            percentileRecords.add(
                                PivotRecord(
                                    dimensions = mapOf("Group" to grpTitle, "Method" to "Tukey's Hinges"),
                                    metrics = mapOf(
                                        "5" to "",
                                        "10" to "",
                                        "25" to fmt3(h25),
                                        "50" to fmt3(h50),
                                        "75" to fmt3(h75),
                                        "90" to "",
                                        "95" to ""
                                    )
                                )
                            )
                        }

                        if (showStats && includeOutliers && validN >= 1) {
                            val hiCnt = min(5, validN)
                            for (rank in 0 until hiCnt) {
                                val pair = pairs[validN - 1 - rank]
                                extremeRecords.add(
                                    PivotRecord(
                                        dimensions = mapOf("Group" to grpTitle, "Extreme" to "Highest ${rank + 1}"),
                                        metrics = mapOf("Case Number" to pair.second, "Value" to fmt3(pair.first))
                                    )
                                )
                            }
                            for (rank in 0 until hiCnt) {
                                val pair = pairs[rank]
                                extremeRecords.add(
                                    PivotRecord(
                                        dimensions = mapOf("Group" to grpTitle, "Extreme" to "Lowest ${rank + 1}"),
                                        metrics = mapOf("Case Number" to pair.second, "Value" to fmt3(pair.first))
                                    )
                                )
                            }
                        }

                        if (showPlots && includeNormality && validN >= 3) {
                            val (ksD, ksDf, ksP) = ProbabilityDistributions.kolmogorovSmirnovLilliefors(vals, validN)
                            val (swW, swDf, swP) = ProbabilityDistributions.shapiroWilkTest(vals, validN)
                            normRecords.add(
                                PivotRecord(
                                    dimensions = mapOf("Group" to grpTitle),
                                    metrics = mapOf(
                                        "K-S Stat" to fmt3(ksD),
                                        "K-S df" to ksDf.toString(),
                                        "K-S Sig." to if (ksP >= 0.20) ".200*" else ProbabilityDistributions.formatSig(ksP),
                                        "Shapiro-Wilk W" to fmt3(swW),
                                        "S-W df" to swDf.toString(),
                                        "S-W Sig." to ProbabilityDistributions.formatSig(swP)
                                    )
                                )
                            )
                            plotCharts.add(
                                OutputNode.ChartNode(
                                    label = "Normal Q-Q Plot: $grpTitle",
                                    chartSpec = buildExploreQQSpec(vals, "Normal Q-Q Plot of $grpTitle", mean, sd)
                                )
                            )
                        }

                        if (showPlots && includeHistogram && validN >= 2) {
                            plotCharts.add(
                                OutputNode.ChartNode(
                                    label = "Histogram: $grpTitle",
                                    chartSpec = buildExploreHistogramSpec(vals, "Histogram of $grpTitle", dvLbl, mean, sd)
                                )
                            )
                        }

                        if (showPlots && includeStemAndLeaf) {
                            plotCharts.let {
                                nodes.add(
                                    OutputNode.TextNode(
                                        title = "Stem-and-Leaf Plot: $grpTitle",
                                        body = buildStemAndLeafText(vals)
                                    )
                                )
                            }
                        }

                        val bStat = BoxplotStats(
                            category = grpLabel,
                            min = vals.first(),
                            q1 = q1,
                            median = median,
                            q3 = q3,
                            max = vals.last(),
                            mean = mean
                        )
                        boxStats.add(bStat)
                        if (effectiveBoxMode == ExploreBoxplotMode.DEPENDENTS_TOGETHER) {
                            val depCat = if (factorVar != null) "${dv.name} ($grpLabel)" else dv.displayHeader(options.outputVarDisplay)
                            combinedBoxStats.add(bStat.copy(category = depCat))
                        }
                    } finally {
                        Arrays.fill(vals, 0.0)
                    }
                }

                // Spread-versus-Level & 4-row Levene test across factor groups
                if (showPlots && factorVar != null && spreadLevelMode != ExploreSpreadLevelMode.NONE && groupSortedArrays.size >= 2) {
                    val arraysForLevene: List<DoubleArray> = if (spreadLevelMode == ExploreSpreadLevelMode.TRANSFORMED) {
                        groupSortedArrays.mapNotNull { (_, arr) ->
                            val buf = DoubleArray(arr.size)
                            var k = 0
                            for (v in arr) {
                                val tv = applyExploreTransform(v, spreadTransform)
                                if (tv != null && tv.isFinite()) buf[k++] = tv
                            }
                            if (k > 0) {
                                val trimmed = buf.copyOf(k)
                                Arrays.sort(trimmed)
                                trimmed
                            } else null
                        }
                    } else {
                        groupSortedArrays.map { it.second }
                    }

                    if (arraysForLevene.size >= 2) {
                        val levRows = computeLeveneFourRows(arraysForLevene)
                        val depTitle = if (spreadLevelMode == ExploreSpreadLevelMode.TRANSFORMED) {
                            "$dvLbl [${spreadTransform.label}]"
                        } else dvLbl
                        for (row in levRows) {
                            leveneRecords.add(
                                PivotRecord(
                                    dimensions = mapOf("Dependent" to depTitle, "Method" to row.basis),
                                    metrics = mapOf(
                                        "Levene Statistic" to fmt3(row.statistic),
                                        "df1" to row.df1.toInt().toString(),
                                        "df2" to if (abs(row.df2 - row.df2.roundToInt()) < 1e-4) row.df2.roundToInt().toString() else fmt3(row.df2),
                                        "Sig." to ProbabilityDistributions.formatSig(row.sig)
                                    )
                                )
                            )
                        }
                    }

                    if (spreadLogMedians.size >= 2) {
                        val mx = spreadLogMedians.average()
                        val my = spreadLogIqrs.average()
                        var num = 0.0
                        var den = 0.0
                        val pts = mutableListOf<ScatterPoint>()
                        for (i in spreadLogMedians.indices) {
                            val dx = spreadLogMedians[i] - mx
                            num += dx * (spreadLogIqrs[i] - my)
                            den += dx * dx
                            pts.add(ScatterPoint(x = spreadLogMedians[i], y = spreadLogIqrs[i], group = spreadLabels[i]))
                        }
                        val slope = if (den > 1e-12) num / den else 0.0
                        val power = 1.0 - slope
                        spreadEstRecords.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvLbl),
                                metrics = mapOf(
                                    "Slope" to fmt3(slope),
                                    "Power for Transformation" to fmt3(power)
                                )
                            )
                        )
                        plotCharts.add(
                            OutputNode.ChartNode(
                                label = "Spread vs. Level Plot (${dv.name})",
                                chartSpec = ChartSpec(
                                    chartType = ChartType.SCATTER,
                                    title = "Spread vs. Level Plot of $dvLbl",
                                    subtitle = "Slope = ${fmt3(slope)}, Estimated Power = ${fmt3(power)}",
                                    xAxisLabel = "Log of Median",
                                    yAxisLabel = "Log of Interquartile Range",
                                    scatterPoints = pts,
                                    referenceLine = true
                                )
                            )
                        )
                    }
                }

                groupSortedArrays.forEach { Arrays.fill(it.second, 0.0) }

                if (effectiveBoxMode == ExploreBoxplotMode.FACTOR_TOGETHER && boxStats.isNotEmpty()) {
                    plotCharts.add(
                        OutputNode.ChartNode(
                            label = "Boxplot: ${dv.name}",
                            chartSpec = ChartSpec(
                                chartType = ChartType.BOXPLOT,
                                title = "Boxplot of $dvLbl",
                                xAxisLabel = factorVar?.displayHeader(options.outputVarDisplay) ?: "",
                                yAxisLabel = dvLbl,
                                boxplotStats = boxStats
                            )
                        )
                    )
                }
            }

            if (effectiveBoxMode == ExploreBoxplotMode.DEPENDENTS_TOGETHER && combinedBoxStats.isNotEmpty()) {
                plotCharts.add(
                    OutputNode.ChartNode(
                        label = "Boxplot (Dependents Together)",
                        chartSpec = ChartSpec(
                            chartType = ChartType.BOXPLOT,
                            title = "Boxplot (Dependents Together)",
                            xAxisLabel = factorVar?.displayHeader(options.outputVarDisplay) ?: "Variable",
                            yAxisLabel = "Value",
                            boxplotStats = combinedBoxStats
                        )
                    )
                )
            }

            if (summaryRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Case Processing Summary",
                        title = "Case Processing Summary",
                        allDimensions = listOf("Case"),
                        rowDimensions = listOf("Case"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Valid N", "Valid %", "Missing N", "Total N"),
                        records = summaryRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (descRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Descriptives",
                        title = "Descriptives (Explore)",
                        allDimensions = listOf("Group", "Statistic"),
                        rowDimensions = listOf("Group", "Statistic"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Value", "Std. Error"),
                        records = descRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (mEstRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "M-Estimators",
                        title = "M-Estimators",
                        allDimensions = listOf("Group", "Estimator"),
                        rowDimensions = listOf("Group", "Estimator"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Value"),
                        records = mEstRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (percentileRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Percentiles",
                        title = "Percentiles",
                        allDimensions = listOf("Group", "Method"),
                        rowDimensions = listOf("Group", "Method"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("5", "10", "25", "50", "75", "90", "95"),
                        records = percentileRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (extremeRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Extreme Values",
                        title = "Extreme Values",
                        allDimensions = listOf("Group", "Extreme"),
                        rowDimensions = listOf("Group", "Extreme"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Case Number", "Value"),
                        records = extremeRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (normRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Tests of Normality",
                        title = "Tests of Normality",
                        footnote = "*. Lower bound of true significance (Lilliefors Significance Correction).",
                        allDimensions = listOf("Group"),
                        rowDimensions = listOf("Group"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("K-S Stat", "K-S df", "K-S Sig.", "Shapiro-Wilk W", "S-W df", "S-W Sig."),
                        records = normRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (leveneRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Test of Homogeneity of Variance",
                        title = "Test of Homogeneity of Variance (Levene)",
                        allDimensions = listOf("Dependent", "Method"),
                        rowDimensions = listOf("Dependent", "Method"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Levene Statistic", "df1", "df2", "Sig."),
                        records = leveneRecords,
                        tableLookStyle = look
                    )
                )
            }
            if (spreadEstRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Spread-versus-Level Power Estimation",
                        title = "Spread-versus-Level (Power Estimation)",
                        allDimensions = listOf("Dependent"),
                        rowDimensions = listOf("Dependent"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Slope", "Power for Transformation"),
                        records = spreadEstRecords,
                        tableLookStyle = look
                    )
                )
            }
            nodes.addAll(plotCharts)
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Explore", nodes = nodes)
    }

    private fun buildStemAndLeafText(sorted: DoubleArray): String {
        if (sorted.isEmpty()) return "(No valid values)"
        val span = (sorted.last() - sorted.first()).coerceAtLeast(1.0)
        val stemUnit = when {
            span >= 500 -> 100.0
            span >= 40 -> 10.0
            span >= 4 -> 1.0
            else -> 0.1
        }
        val leafFactor = 10.0 / stemUnit
        val buckets = sortedMapOf<Long, MutableList<Int>>()
        for (x in sorted) {
            val stem = floor(x / stemUnit).toLong()
            val leaf = abs(((x - stem * stemUnit) * leafFactor).toInt()).coerceIn(0, 9)
            buckets.getOrPut(stem) { mutableListOf() }.add(leaf)
        }
        return buildString {
            appendLine("Frequency   Stem & Leaf (Stem width = $stemUnit)")
            buckets.entries.take(25).forEach { (stem, leaves) ->
                val leafStr = leaves.take(30).joinToString("") + if (leaves.size > 30) "..." else ""
                appendLine(String.format(Locale.US, "%5d       %5d . %s", leaves.size, stem, leafStr))
            }
        }
    }

    // -------------------------------------------------------------------------
    // 2. P-P & Q-Q PROBABILITY PLOTS
    // -------------------------------------------------------------------------
    fun runProbabilityPlots(
        dataset: Dataset,
        varNames: List<String>,
        isQQPlot: Boolean,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val activeRows = dataset.activeCases()
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val nodes = mutableListOf<OutputNode>(
            OutputNode.TitleNode(text = if (isQQPlot) "Q-Q Plots" else "P-P Plots")
        )
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val summaryRecs = mutableListOf<PivotRecord>()
        try {
            for (v in vars) {
                val arr = extractDoubleArray(activeRows, v)
                try {
                    val n = arr.size
                    if (n < 3) continue
                    Arrays.sort(arr)
                    val mean = arr.average()
                    var m2 = 0.0
                    for (x in arr) { val d = x - mean; m2 += d * d }
                    val sd = sqrt(m2 / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)

                    summaryRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to v.displayHeader(options.outputVarDisplay)),
                            metrics = mapOf("Valid N" to n.toString(), "Estimated Mean" to fmt3(mean), "Estimated Std. Dev." to fmt3(sd))
                        )
                    )

                    val pts = ArrayList<ScatterPoint>(min(n, 400))
                    val stride = if (n > 400) n / 400.0 else 1.0
                    val countOut = min(n, 400)
                    for (k in 0 until countOut) {
                        val idx = (k * stride).toInt().coerceAtMost(n - 1)
                        val rankProb = (idx + 0.5) / n // Blom/Hazen plotting position
                        val obsZ = (arr[idx] - mean) / sd
                        if (isQQPlot) {
                            val expVal = mean + sd * ProbabilityDistributions.normalInv(rankProb)
                            pts.add(ScatterPoint(x = arr[idx], y = expVal))
                        } else {
                            val expCumProb = ProbabilityDistributions.normalCdf(obsZ)
                            pts.add(ScatterPoint(x = rankProb, y = expCumProb))
                        }
                    }

                    nodes.add(
                        OutputNode.ChartNode(
                            label = if (isQQPlot) "Normal Q-Q Plot of ${v.name}" else "Normal P-P Plot of ${v.name}",
                            chartSpec = ChartSpec(
                                chartType = if (isQQPlot) ChartType.QQ_PLOT else ChartType.PP_PLOT,
                                title = if (isQQPlot) "Normal Q-Q Plot of ${v.displayHeader(options.outputVarDisplay)}" else "Normal P-P Plot of ${v.displayHeader(options.outputVarDisplay)}",
                                xAxisLabel = if (isQQPlot) "Observed Value" else "Observed Cum Prob",
                                yAxisLabel = if (isQQPlot) "Expected Normal" else "Expected Cum Prob",
                                scatterPoints = pts,
                                sampleCount = n,
                                referenceLine = true
                            )
                        )
                    )
                } finally {
                    Arrays.fill(arr, 0.0)
                }
            }

            if (summaryRecs.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Estimated Distribution Parameters",
                        title = "Estimated Distribution Parameters (Normal)",
                        allDimensions = listOf("Variable"),
                        rowDimensions = listOf("Variable"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Valid N", "Estimated Mean", "Estimated Std. Dev."),
                        records = summaryRecs,
                        tableLookStyle = look
                    )
                )
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = if (isQQPlot) "Q-Q Plots" else "P-P Plots", nodes = nodes)
    }

    private fun invertSquareMatrix(mat: DoubleArray, dim: Int): DoubleArray? {
        if (dim <= 0) return null
        val a = mat.copyOf()
        val inv = DoubleArray(dim * dim) { i -> if (i / dim == i % dim) 1.0 else 0.0 }
        for (col in 0 until dim) {
            var pivotRow = col
            var best = abs(a[col * dim + col])
            for (r in col + 1 until dim) {
                val cand = abs(a[r * dim + col])
                if (cand > best) { best = cand; pivotRow = r }
            }
            if (best < 1e-12) return null
            if (pivotRow != col) {
                for (c in 0 until dim) {
                    val tmpA = a[col * dim + c]; a[col * dim + c] = a[pivotRow * dim + c]; a[pivotRow * dim + c] = tmpA
                    val tmpI = inv[col * dim + c]; inv[col * dim + c] = inv[pivotRow * dim + c]; inv[pivotRow * dim + c] = tmpI
                }
            }
            val diag = a[col * dim + col]
            for (c in 0 until dim) {
                a[col * dim + c] /= diag
                inv[col * dim + c] /= diag
            }
            for (r in 0 until dim) {
                if (r == col) continue
                val factor = a[r * dim + col]
                if (abs(factor) < 1e-15) continue
                for (c in 0 until dim) {
                    a[r * dim + c] -= factor * a[col * dim + c]
                    inv[r * dim + c] -= factor * inv[col * dim + c]
                }
            }
        }
        return inv
    }

    // -------------------------------------------------------------------------
    // 3. RELIABILITY ANALYSIS (Alpha, Split-Half, Guttman, Parallel, Strict Parallel)
    // -------------------------------------------------------------------------
    fun runReliability(
        dataset: Dataset,
        itemNames: List<String>,
        model: ReliabilityModel,
        scaleIfDeleted: Boolean,
        interItemCorr: Boolean,
        summaryItemStats: Boolean,
        alpha: Double? = null,
        includeIcc: Boolean = false,
        includeAnovaTable: Boolean = false,
        scaleLabel: String = "",
        descriptivesItem: Boolean? = null,
        descriptivesScale: Boolean = true,
        interItemCovariances: Boolean = false,
        summaryMeans: Boolean = false,
        summaryVariances: Boolean = false,
        summaryCovariances: Boolean = false,
        summaryCorrelations: Boolean = false,
        anovaMode: ReliabilityAnovaMode = ReliabilityAnovaMode.NONE,
        hotellingT2: Boolean = false,
        tukeyAdditivity: Boolean = false,
        iccModel: IccModel = IccModel.TWOWAY_MIXED,
        iccType: IccType = IccType.CONSISTENCY,
        iccTestValue: Double = 0.0,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val ciLbl = ciPercentLabel(1.0 - cleanAlpha)
        val vars = itemNames.mapNotNull { dataset.getVariable(it) }
        val activeRows = dataset.activeCases()
        val k = vars.size
        val titleText = if (scaleLabel.isNotBlank()) "Reliability: ${scaleLabel.trim()}" else "Reliability"
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = titleText))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (k < 2) {
            nodes.add(OutputNode.TextNode(title = "Reliability Warning", body = "Select at least 2 numeric item variables."))
            return OutputSection(title = "Reliability", nodes = nodes)
        }

        val showItemDescriptives = descriptivesItem ?: summaryItemStats
        val effectiveAnovaMode = if (anovaMode != ReliabilityAnovaMode.NONE) anovaMode else if (includeAnovaTable) ReliabilityAnovaMode.F_TEST else ReliabilityAnovaMode.NONE

        // Listwise valid matrix stored flat row-major: n x k
        val validList = ArrayList<DoubleArray>(activeRows.size)
        var excluded = 0
        val tmpRow = DoubleArray(k)
        try {
            var rIdx = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(rIdx++)
                var ok = true
                for (j in 0 until k) {
                    val raw = r[vars[j].name]
                    if (vars[j].isMissingValue(raw)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(raw)
                    if (d == null) { ok = false; break }
                    tmpRow[j] = d
                }
                if (ok) validList.add(tmpRow.copyOf()) else excluded++
            }
        } finally {
            Arrays.fill(tmpRow, 0.0)
        }

        val n = validList.size
        val totalN = activeRows.size
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Processing Summary",
                title = "Case Processing Summary",
                allDimensions = listOf("Cases"),
                rowDimensions = listOf("Cases"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "%"),
                records = listOf(
                    PivotRecord(mapOf("Cases" to "Valid"), mapOf("N" to n.toString(), "%" to fmt1(if (totalN > 0) n * 100.0 / totalN else 0.0))),
                    PivotRecord(mapOf("Cases" to "Excluded"), mapOf("N" to excluded.toString(), "%" to fmt1(if (totalN > 0) excluded * 100.0 / totalN else 0.0))),
                    PivotRecord(mapOf("Cases" to "Total"), mapOf("N" to totalN.toString(), "%" to "100.0"), isTotalRow = true)
                ),
                tableLookStyle = look
            )
        )

        if (n < 2) {
            nodes.add(OutputNode.TextNode(title = "Reliability Error", body = "Fewer than 2 valid listwise cases available."))
            return OutputSection(title = "Reliability", nodes = nodes)
        }

        val itemMeans = DoubleArray(k)
        val itemVars = DoubleArray(k)
        val cov = DoubleArray(k * k)
        val corr = DoubleArray(k * k)
        val totalScores = DoubleArray(n)

        try {
            for (row in validList) {
                for (j in 0 until k) itemMeans[j] += row[j]
            }
            for (j in 0 until k) itemMeans[j] /= n

            for (rIdx in 0 until n) {
                val row = validList[rIdx]
                var tSum = 0.0
                for (i in 0 until k) {
                    val di = row[i] - itemMeans[i]
                    tSum += row[i]
                    for (j in i until k) {
                        cov[i * k + j] += di * (row[j] - itemMeans[j])
                    }
                }
                totalScores[rIdx] = tSum
            }
            for (i in 0 until k) {
                for (j in i until k) {
                    val c = cov[i * k + j] / (n - 1)
                    cov[i * k + j] = c
                    cov[j * k + i] = c
                }
                itemVars[i] = cov[i * k + i]
            }

            var sumCov = 0.0
            var sumItemVar = 0.0
            var sumCorrOffDiag = 0.0
            for (i in 0 until k) {
                sumItemVar += itemVars[i]
                for (j in 0 until k) {
                    sumCov += cov[i * k + j]
                    val denom = sqrt(itemVars[i] * itemVars[j])
                    val r = if (denom > 1e-12) cov[i * k + j] / denom else if (i == j) 1.0 else 0.0
                    corr[i * k + j] = r
                    if (i != j) sumCorrOffDiag += r
                }
            }
            val totalVar = sumCov.coerceAtLeast(1e-12)
            val totalMean = itemMeans.sum()
            val alphaVal = (k.toDouble() / (k - 1)) * (1.0 - sumItemVar / totalVar)
            val meanCorr = sumCorrOffDiag / (k * (k - 1))
            val alphaStd = (k * meanCorr) / (1.0 + (k - 1) * meanCorr).coerceAtLeast(1e-12)

            // Feldt confidence interval for Cronbach's alpha
            val dfPeople = (n - 1).toDouble()
            val dfError = ((n - 1) * (k - 1)).toDouble()
            val fLoFeldt = fCritical(dfPeople, dfError, cleanAlpha / 2.0)
            val fHiFeldt = fCritical(dfError, dfPeople, cleanAlpha / 2.0)
            val alphaCiLo = (1.0 - (1.0 - alphaVal) * fLoFeldt).coerceIn(-1.0, 1.0)
            val alphaCiHi = (1.0 - (1.0 - alphaVal) / fHiFeldt.coerceAtLeast(1e-9)).coerceIn(-1.0, 1.0)

            when (model) {
                ReliabilityModel.ALPHA -> {
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Reliability Statistics",
                            title = "Reliability Statistics",
                            allDimensions = listOf("Model"),
                            rowDimensions = listOf("Model"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Cronbach's Alpha", "Cronbach's Alpha (Standardized)", "$ciLbl CI Lower", "$ciLbl CI Upper", "N of Items"),
                            records = listOf(
                                PivotRecord(
                                    mapOf("Model" to "Alpha"),
                                    mapOf(
                                        "Cronbach's Alpha" to fmt3(alphaVal),
                                        "Cronbach's Alpha (Standardized)" to fmt3(alphaStd),
                                        "$ciLbl CI Lower" to fmt3(alphaCiLo),
                                        "$ciLbl CI Upper" to fmt3(alphaCiHi),
                                        "N of Items" to k.toString()
                                    )
                                )
                            ),
                            tableLookStyle = look
                        )
                    )
                }
                ReliabilityModel.SPLIT_HALF -> {
                    val half1 = (k + 1) / 2
                    val half2 = k - half1
                    var sumVar1 = 0.0; var totVar1 = 0.0
                    var sumVar2 = 0.0; var totVar2 = 0.0
                    var crossCov = 0.0
                    for (i in 0 until half1) {
                        sumVar1 += itemVars[i]
                        for (j in 0 until half1) totVar1 += cov[i * k + j]
                        for (j in half1 until k) crossCov += cov[i * k + j]
                    }
                    for (i in half1 until k) {
                        sumVar2 += itemVars[i]
                        for (j in half1 until k) totVar2 += cov[i * k + j]
                    }
                    val a1 = if (half1 > 1 && totVar1 > 1e-12) (half1.toDouble() / (half1 - 1)) * (1.0 - sumVar1 / totVar1) else 0.0
                    val a2 = if (half2 > 1 && totVar2 > 1e-12) (half2.toDouble() / (half2 - 1)) * (1.0 - sumVar2 / totVar2) else 0.0
                    val rBetween = if (totVar1 > 1e-12 && totVar2 > 1e-12) (crossCov / sqrt(totVar1 * totVar2)).coerceIn(-1.0, 1.0) else 0.0
                    val sbEqual = if (1.0 + rBetween > 1e-12) (2.0 * rBetween) / (1.0 + rBetween) else 0.0
                    val guttman = if (totalVar > 1e-12) 2.0 * (1.0 - (totVar1 + totVar2) / totalVar) else 0.0
                    val p1 = half1.toDouble() / k
                    val p2 = half2.toDouble() / k
                    val sbUnequal = if (half1 == half2) sbEqual else {
                        val b = -4.0 * p1 * p2 * (1.0 - rBetween * rBetween)
                        val disc = max(0.0, 1.0 - b)
                        (-1.0 + sqrt(disc)) / (2.0 * p1 * p2 * (rBetween.takeIf { abs(it) > 1e-9 } ?: 1.0))
                    }
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Reliability Statistics (Split-Half)",
                            title = "Reliability Statistics (Split-Half)",
                            allDimensions = listOf("Statistic"),
                            rowDimensions = listOf("Statistic"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Value"),
                            records = listOf(
                                PivotRecord(mapOf("Statistic" to "Part 1 Cronbach's Alpha (N=$half1)"), mapOf("Value" to fmt3(a1))),
                                PivotRecord(mapOf("Statistic" to "Part 2 Cronbach's Alpha (N=$half2)"), mapOf("Value" to fmt3(a2))),
                                PivotRecord(mapOf("Statistic" to "Correlation Between Forms"), mapOf("Value" to fmt3(rBetween))),
                                PivotRecord(mapOf("Statistic" to "Spearman-Brown Equal Length"), mapOf("Value" to fmt3(sbEqual))),
                                PivotRecord(mapOf("Statistic" to "Spearman-Brown Unequal Length"), mapOf("Value" to fmt3(sbUnequal.coerceIn(-1.0, 1.0)))),
                                PivotRecord(mapOf("Statistic" to "Guttman Split-Half Coefficient"), mapOf("Value" to fmt3(guttman)))
                            ),
                            tableLookStyle = look
                        )
                    )
                }
                ReliabilityModel.GUTTMAN -> {
                    val l1 = 1.0 - sumItemVar / totalVar
                    var offSqSum = 0.0
                    var maxRowSqCov = 0.0
                    for (i in 0 until k) {
                        var rowSq = 0.0
                        for (j in 0 until k) {
                            if (i != j) {
                                val c2 = cov[i * k + j] * cov[i * k + j]
                                offSqSum += c2
                                rowSq += c2
                            }
                        }
                        if (rowSq > maxRowSqCov) maxRowSqCov = rowSq
                    }
                    val l2 = l1 + sqrt((k.toDouble() / (k - 1)) * offSqSum) / totalVar
                    val l3 = alphaVal
                    val half1 = (k + 1) / 2
                    var totVar1 = 0.0; var totVar2 = 0.0
                    for (i in 0 until half1) for (j in 0 until half1) totVar1 += cov[i * k + j]
                    for (i in half1 until k) for (j in half1 until k) totVar2 += cov[i * k + j]
                    val l4 = 2.0 * (1.0 - (totVar1 + totVar2) / totalVar)
                    val l5 = l1 + (2.0 * sqrt(maxRowSqCov)) / totalVar
                    val invCov = if (k <= 60) invertSquareMatrix(cov, k) else null
                    val sumErrorVar = if (invCov != null) {
                        (0 until k).sumOf { j -> val d = invCov[j * k + j]; if (d > 1e-12) (1.0 / d).coerceAtMost(itemVars[j]) else itemVars[j] }
                    } else {
                        (0 until k).sumOf { i ->
                            val maxR = (0 until k).filter { it != i }.maxOfOrNull { j -> abs(corr[i * k + j]) } ?: 0.0
                            itemVars[i] * (1.0 - maxR * maxR).coerceAtLeast(0.0)
                        }
                    }
                    val l6 = 1.0 - sumErrorVar / totalVar
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Reliability Statistics (Guttman)",
                            title = "Reliability Statistics (Guttman Lambda)",
                            allDimensions = listOf("Lambda"),
                            rowDimensions = listOf("Lambda"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Value"),
                            records = listOf(
                                PivotRecord(mapOf("Lambda" to "Lambda 1"), mapOf("Value" to fmt3(l1))),
                                PivotRecord(mapOf("Lambda" to "Lambda 2"), mapOf("Value" to fmt3(l2))),
                                PivotRecord(mapOf("Lambda" to "Lambda 3 (Alpha)"), mapOf("Value" to fmt3(l3))),
                                PivotRecord(mapOf("Lambda" to "Lambda 4 (Split-Half)"), mapOf("Value" to fmt3(l4))),
                                PivotRecord(mapOf("Lambda" to "Lambda 5"), mapOf("Value" to fmt3(l5))),
                                PivotRecord(mapOf("Lambda" to "Lambda 6 (Guttman SMC)"), mapOf("Value" to fmt3(l6))),
                                PivotRecord(mapOf("Lambda" to "N of Items"), mapOf("Value" to k.toString()))
                            ),
                            tableLookStyle = look
                        )
                    )
                }
                ReliabilityModel.PARALLEL, ReliabilityModel.STRICT_PARALLEL -> {
                    val commonMean = itemMeans.average()
                    val commonVar = itemVars.average()
                    val offCovSum = sumCov - sumItemVar
                    val commonCov = offCovSum / (k * (k - 1))
                    val errorVar = (commonVar - commonCov).coerceAtLeast(0.0)
                    val trueVar = commonCov.coerceAtLeast(0.0)
                    val commonR = if (commonVar > 1e-12) commonCov / commonVar else 0.0
                    val relScale = alphaVal
                    val unbiasedRel = 1.0 - (1.0 - relScale) * (n - 3.0) / (n - 1.0).coerceAtLeast(1.0)
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Reliability Statistics (${model.label})",
                            title = "Reliability Statistics (${model.label})",
                            allDimensions = listOf("Parameter"),
                            rowDimensions = listOf("Parameter"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Value"),
                            records = listOf(
                                PivotRecord(mapOf("Parameter" to "Common Mean"), mapOf("Value" to fmt3(commonMean))),
                                PivotRecord(mapOf("Parameter" to "Common Variance"), mapOf("Value" to fmt3(commonVar))),
                                PivotRecord(mapOf("Parameter" to "True Variance"), mapOf("Value" to fmt3(trueVar))),
                                PivotRecord(mapOf("Parameter" to "Error Variance"), mapOf("Value" to fmt3(errorVar))),
                                PivotRecord(mapOf("Parameter" to "Common Inter-Item Correlation"), mapOf("Value" to fmt3(commonR))),
                                PivotRecord(mapOf("Parameter" to "Reliability of Scale"), mapOf("Value" to fmt3(relScale))),
                                PivotRecord(mapOf("Parameter" to "Reliability of Scale (Unbiased)"), mapOf("Value" to fmt3(unbiasedRel)))
                            ),
                            tableLookStyle = look
                        )
                    )
                }
            }

            if (showItemDescriptives) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Item Statistics",
                        title = "Item Statistics",
                        allDimensions = listOf("Item"),
                        rowDimensions = listOf("Item"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Mean", "Std. Deviation", "N"),
                        records = vars.mapIndexed { j, v ->
                            PivotRecord(
                                dimensions = mapOf("Item" to v.displayHeader(options.outputVarDisplay)),
                                metrics = mapOf("Mean" to fmt3(itemMeans[j]), "Std. Deviation" to fmt3(sqrt(itemVars[j])), "N" to n.toString())
                            )
                        },
                        tableLookStyle = look
                    )
                )
            }

            if (interItemCorr && k <= 20) {
                val recs = mutableListOf<PivotRecord>()
                for (i in 0 until k) {
                    for (j in 0 until k) {
                        recs.add(
                            PivotRecord(
                                dimensions = mapOf("Row" to vars[i].name, "Column" to vars[j].name),
                                metrics = mapOf("r" to fmt3(corr[i * k + j]))
                            )
                        )
                    }
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Inter-Item Correlation Matrix",
                        title = "Inter-Item Correlation Matrix",
                        allDimensions = listOf("Row", "Column"),
                        rowDimensions = listOf("Row"),
                        colDimensions = listOf("Column"),
                        metricColumns = listOf("r"),
                        records = recs,
                        tableLookStyle = look
                    )
                )
            }

            if (interItemCovariances && k <= 20) {
                val recs = mutableListOf<PivotRecord>()
                for (i in 0 until k) {
                    for (j in 0 until k) {
                        recs.add(
                            PivotRecord(
                                dimensions = mapOf("Row" to vars[i].name, "Column" to vars[j].name),
                                metrics = mapOf("Cov" to fmt3(cov[i * k + j]))
                            )
                        )
                    }
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Inter-Item Covariance Matrix",
                        title = "Inter-Item Covariance Matrix",
                        allDimensions = listOf("Row", "Column"),
                        rowDimensions = listOf("Row"),
                        colDimensions = listOf("Column"),
                        metricColumns = listOf("Cov"),
                        records = recs,
                        tableLookStyle = look
                    )
                )
            }

            if (summaryMeans || summaryVariances || summaryCovariances || summaryCorrelations) {
                val sumRecs = mutableListOf<PivotRecord>()
                fun addSummaryRow(label: String, values: DoubleArray) {
                    if (values.isEmpty()) return
                    val m = values.average()
                    val mn = values.min()
                    val mx = values.max()
                    val rng = mx - mn
                    val ratio = if (abs(mn) > 1e-12) mx / mn else Double.NaN
                    val v = if (values.size >= 2) values.sumOf { (it - m).pow(2) } / (values.size - 1) else 0.0
                    sumRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Statistic" to label),
                            metrics = mapOf(
                                "Mean" to fmt3(m),
                                "Minimum" to fmt3(mn),
                                "Maximum" to fmt3(mx),
                                "Range" to fmt3(rng),
                                "Maximum / Minimum" to if (ratio.isNaN()) "." else fmt3(ratio),
                                "Variance" to fmt3(v),
                                "N of Items" to k.toString()
                            )
                        )
                    )
                }
                if (summaryMeans) addSummaryRow("Item Means", itemMeans)
                if (summaryVariances) addSummaryRow("Item Variances", itemVars)
                val offCovs = DoubleArray(k * (k - 1))
                val offCorrs = DoubleArray(k * (k - 1))
                var offIdx = 0
                for (i in 0 until k) for (j in 0 until k) if (i != j) {
                    offCovs[offIdx] = cov[i * k + j]
                    offCorrs[offIdx] = corr[i * k + j]
                    offIdx++
                }
                if (summaryCovariances) addSummaryRow("Inter-Item Covariances", offCovs)
                if (summaryCorrelations) addSummaryRow("Inter-Item Correlations", offCorrs)
                if (sumRecs.isNotEmpty()) {
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Summary Item Statistics",
                            title = "Summary Item Statistics",
                            allDimensions = listOf("Statistic"),
                            rowDimensions = listOf("Statistic"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Mean", "Minimum", "Maximum", "Range", "Maximum / Minimum", "Variance", "N of Items"),
                            records = sumRecs,
                            tableLookStyle = look
                        )
                    )
                }
            }

            if (scaleIfDeleted) {
                val itRecords = vars.mapIndexed { i, v ->
                    val delMean = totalMean - itemMeans[i]
                    var covWithItem = 0.0
                    for (j in 0 until k) covWithItem += cov[i * k + j]
                    val delVar = (totalVar - 2.0 * covWithItem + itemVars[i]).coerceAtLeast(1e-12)
                    val delCovSum = covWithItem - itemVars[i]
                    val corrItemTotal = if (itemVars[i] > 1e-12 && delVar > 1e-12) {
                        delCovSum / sqrt(itemVars[i] * delVar)
                    } else 0.0
                    val delSumItemVar = sumItemVar - itemVars[i]
                    val alphaIfDel = if (k > 2) ((k - 1).toDouble() / (k - 2)) * (1.0 - delSumItemVar / delVar) else 0.0
                    PivotRecord(
                        dimensions = mapOf("Item" to v.displayHeader(options.outputVarDisplay)),
                        metrics = mapOf(
                            "Scale Mean if Deleted" to fmt2(delMean),
                            "Scale Variance if Deleted" to fmt2(delVar),
                            "Corrected Item-Total Corr." to fmt3(corrItemTotal),
                            "Cronbach's Alpha if Deleted" to fmt3(alphaIfDel)
                        )
                    )
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Item-Total Statistics",
                        title = "Item-Total Statistics",
                        allDimensions = listOf("Item"),
                        rowDimensions = listOf("Item"),
                        colDimensions = emptyList(),
                        metricColumns = listOf(
                            "Scale Mean if Deleted",
                            "Scale Variance if Deleted",
                            "Corrected Item-Total Corr.",
                            "Cronbach's Alpha if Deleted"
                        ),
                        records = itRecords,
                        tableLookStyle = look
                    )
                )
            }

            if (descriptivesScale) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Scale Statistics",
                        title = "Scale Statistics",
                        allDimensions = listOf("Scale"),
                        rowDimensions = listOf("Scale"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Mean", "Variance", "Std. Deviation", "N of Items"),
                        records = listOf(
                            PivotRecord(
                                dimensions = mapOf("Scale" to scaleLabel.ifBlank { "Scale" }),
                                metrics = mapOf(
                                    "Mean" to fmt2(totalMean),
                                    "Variance" to fmt2(totalVar),
                                    "Std. Deviation" to fmt3(sqrt(totalVar)),
                                    "N of Items" to k.toString()
                                )
                            )
                        ),
                        tableLookStyle = look
                    )
                )
            }

            if (effectiveAnovaMode != ReliabilityAnovaMode.NONE || includeIcc || hotellingT2 || tukeyAdditivity) {
                val grandMean = itemMeans.average()
                var ssBetweenPeople = 0.0
                for (rIdx in 0 until n) {
                    val pMean = totalScores[rIdx] / k
                    ssBetweenPeople += k * (pMean - grandMean).pow(2)
                }
                var ssBetweenItems = 0.0
                for (j in 0 until k) ssBetweenItems += n * (itemMeans[j] - grandMean).pow(2)
                var ssTotal = 0.0
                for (row in validList) for (j in 0 until k) ssTotal += (row[j] - grandMean).pow(2)
                val ssWithinPeople = (ssTotal - ssBetweenPeople).coerceAtLeast(0.0)
                val ssResidual = (ssWithinPeople - ssBetweenItems).coerceAtLeast(1e-12)

                val dfBP = (n - 1).toDouble()
                val dfWP = (n * (k - 1)).toDouble()
                val dfBI = (k - 1).toDouble()
                val dfRes = ((n - 1) * (k - 1)).toDouble()

                val msBP = ssBetweenPeople / dfBP.coerceAtLeast(1.0)
                val msWP = ssWithinPeople / dfWP.coerceAtLeast(1.0)
                val msBI = ssBetweenItems / dfBI.coerceAtLeast(1.0)
                val msRes = ssResidual / dfRes.coerceAtLeast(1.0)
                val fItems = msBI / msRes
                val pItems = ProbabilityDistributions.pValueF(fItems, dfBI, dfRes)

                if (effectiveAnovaMode != ReliabilityAnovaMode.NONE || tukeyAdditivity) {
                    val anovaRows = mutableListOf<PivotRecord>()
                    anovaRows.add(PivotRecord(mapOf("Source" to "Between People"), mapOf("Sum of Squares" to fmt3(ssBetweenPeople), "df" to "${dfBP.toInt()}", "Mean Square" to fmt3(msBP), "Test" to "", "Sig." to "")))

                    var nonAddNote = ""
                    when (effectiveAnovaMode) {
                        ReliabilityAnovaMode.F_TEST, ReliabilityAnovaMode.NONE -> {
                            anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Between Items"), mapOf("Sum of Squares" to fmt3(ssBetweenItems), "df" to "${dfBI.toInt()}", "Mean Square" to fmt3(msBI), "Test" to "F = ${fmt3(fItems)}", "Sig." to ProbabilityDistributions.formatSig(pItems))))
                        }
                        ReliabilityAnovaMode.FRIEDMAN -> {
                            val rankSums = DoubleArray(k)
                            var tieSum = 0.0
                            for (row in validList) {
                                val order = (0 until k).sortedBy { row[it] }
                                var pos = 0
                                while (pos < k) {
                                    var end = pos
                                    while (end + 1 < k && abs(row[order[end + 1]] - row[order[pos]]) < 1e-12) end++
                                    val avgR = 0.5 * (pos + end) + 1.0
                                    val tLen = end - pos + 1
                                    if (tLen > 1) tieSum += tLen.toDouble().pow(3) - tLen
                                    for (idx in pos..end) rankSums[order[idx]] += avgR
                                    pos = end + 1
                                }
                            }
                            val meanRank = n * (k + 1) / 2.0
                            val ssRank = rankSums.sumOf { (it - meanRank).pow(2) }
                            val denomF = (n * k * (k + 1) / 12.0 - tieSum / (12.0 * (k - 1))).coerceAtLeast(1e-12)
                            val chiSqF = ssRank / denomF
                            val pFried = ProbabilityDistributions.pValueChiSquare(chiSqF, dfBI)
                            anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Between Items"), mapOf("Sum of Squares" to fmt3(ssBetweenItems), "df" to "${dfBI.toInt()}", "Mean Square" to fmt3(msBI), "Test" to "Friedman χ² = ${fmt3(chiSqF)}", "Sig." to ProbabilityDistributions.formatSig(pFried))))
                        }
                        ReliabilityAnovaMode.COCHRAN_Q -> {
                            val colPos = DoubleArray(k)
                            val rowPos = DoubleArray(n)
                            var tPos = 0.0
                            for (rIdx in 0 until n) {
                                for (j in 0 until k) {
                                    if (abs(validList[rIdx][j]) > 1e-12) {
                                        colPos[j] += 1.0
                                        rowPos[rIdx] += 1.0
                                        tPos += 1.0
                                    }
                                }
                            }
                            val denomQ = (k * tPos - rowPos.sumOf { it * it }).coerceAtLeast(1e-12)
                            val qStat = ((k - 1) * (k * colPos.sumOf { it * it } - tPos * tPos)) / denomQ
                            val pQ = ProbabilityDistributions.pValueChiSquare(qStat.coerceAtLeast(0.0), dfBI)
                            anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Between Items"), mapOf("Sum of Squares" to fmt3(ssBetweenItems), "df" to "${dfBI.toInt()}", "Mean Square" to fmt3(msBI), "Test" to "Cochran Q = ${fmt3(qStat)}", "Sig." to ProbabilityDistributions.formatSig(pQ))))
                        }
                    }

                    if (tukeyAdditivity && dfRes >= 2.0) {
                        var numT = 0.0
                        for (rIdx in 0 until n) {
                            val pDev = totalScores[rIdx] / k - grandMean
                            for (j in 0 until k) {
                                numT += validList[rIdx][j] * pDev * (itemMeans[j] - grandMean)
                            }
                        }
                        val denT = (ssBetweenPeople / k * ssBetweenItems / n).coerceAtLeast(1e-12)
                        val ssNonAdd = ((numT * numT) / denT).coerceIn(0.0, ssResidual * 0.9999)
                        val ssBal = (ssResidual - ssNonAdd).coerceAtLeast(1e-12)
                        val dfBal = (dfRes - 1.0).coerceAtLeast(1.0)
                        val msBal = ssBal / dfBal
                        val fNonAdd = ssNonAdd / msBal
                        val pNonAdd = ProbabilityDistributions.pValueF(fNonAdd, 1.0, dfBal)
                        val slopeT = numT / denT
                        val tukeyPower = 1.0 - grandMean * slopeT
                        nonAddNote = "Tukey's estimate of power to which observations must be raised to achieve additivity = ${fmt3(tukeyPower)}."
                        anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Residual - Nonadditivity"), mapOf("Sum of Squares" to fmt3(ssNonAdd), "df" to "1", "Mean Square" to fmt3(ssNonAdd), "Test" to "F = ${fmt3(fNonAdd)}", "Sig." to ProbabilityDistributions.formatSig(pNonAdd))))
                        anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Residual - Balance"), mapOf("Sum of Squares" to fmt3(ssBal), "df" to "${dfBal.toInt()}", "Mean Square" to fmt3(msBal), "Test" to "", "Sig." to "")))
                    } else {
                        anovaRows.add(PivotRecord(mapOf("Source" to "Within People - Residual"), mapOf("Sum of Squares" to fmt3(ssResidual), "df" to "${dfRes.toInt()}", "Mean Square" to fmt3(msRes), "Test" to "", "Sig." to "")))
                    }
                    anovaRows.add(PivotRecord(mapOf("Source" to "Total"), mapOf("Sum of Squares" to fmt3(ssTotal), "df" to "${n * k - 1}", "Mean Square" to fmt3(ssTotal / (n * k - 1).coerceAtLeast(1)), "Test" to "", "Sig." to ""), isTotalRow = true))

                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "ANOVA",
                            title = if (effectiveAnovaMode == ReliabilityAnovaMode.FRIEDMAN) "ANOVA with Friedman's Test" else if (effectiveAnovaMode == ReliabilityAnovaMode.COCHRAN_Q) "ANOVA with Cochran's Test" else "ANOVA",
                            footnote = nonAddNote,
                            allDimensions = listOf("Source"),
                            rowDimensions = listOf("Source"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Sum of Squares", "df", "Mean Square", "Test", "Sig."),
                            records = anovaRows,
                            tableLookStyle = look
                        )
                    )
                }

                if (hotellingT2 && n > k) {
                    val m = k - 1
                    val dMeans = DoubleArray(m) { j -> itemMeans[j] - itemMeans[j + 1] }
                    val dCov = DoubleArray(m * m)
                    for (a in 0 until m) {
                        for (b in 0 until m) {
                            dCov[a * m + b] = cov[a * k + b] - cov[a * k + (b + 1)] - cov[(a + 1) * k + b] + cov[(a + 1) * k + (b + 1)]
                        }
                    }
                    val invD = invertSquareMatrix(dCov, m)
                    if (invD != null) {
                        var t2 = 0.0
                        for (a in 0 until m) for (b in 0 until m) t2 += dMeans[a] * invD[a * m + b] * dMeans[b]
                        t2 = (n * t2).coerceAtLeast(0.0)
                        val df1H = m.toDouble()
                        val df2H = (n - k + 1).toDouble()
                        val fH = t2 * df2H / ((n - 1) * m).coerceAtLeast(1)
                        val pH = ProbabilityDistributions.pValueF(fH, df1H, df2H)
                        nodes.add(
                            OutputNode.PivotTableNode(
                                label = "Hotelling's T-Squared Test",
                                title = "Hotelling's T-Squared Test",
                                allDimensions = listOf("Test"),
                                rowDimensions = listOf("Test"),
                                colDimensions = emptyList(),
                                metricColumns = listOf("Hotelling's T-Squared", "F", "df1", "df2", "Sig."),
                                records = listOf(
                                    PivotRecord(
                                        dimensions = mapOf("Test" to "Equality of Item Means"),
                                        metrics = mapOf(
                                            "Hotelling's T-Squared" to fmt3(t2),
                                            "F" to fmt3(fH),
                                            "df1" to "${df1H.toInt()}",
                                            "df2" to "${df2H.toInt()}",
                                            "Sig." to ProbabilityDistributions.formatSig(pH)
                                        )
                                    )
                                ),
                                tableLookStyle = look
                            )
                        )
                    }
                }

                if (includeIcc) {
                    val r0 = iccTestValue.coerceIn(-0.99, 0.99)
                    val denomDf = if (iccModel == IccModel.ONEWAY_RANDOM) dfWP else dfRes
                    val msDenom = if (iccModel == IccModel.ONEWAY_RANDOM) msWP else msRes

                    val (iccSingle, iccAvg) = when (iccModel) {
                        IccModel.ONEWAY_RANDOM -> {
                            val s = ((msBP - msWP) / (msBP + (k - 1) * msWP).coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                            val a = ((msBP - msWP) / msBP.coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                            s to a
                        }
                        IccModel.TWOWAY_RANDOM, IccModel.TWOWAY_MIXED -> {
                            if (iccType == IccType.CONSISTENCY) {
                                val s = ((msBP - msRes) / (msBP + (k - 1) * msRes).coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                                val a = ((msBP - msRes) / msBP.coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                                s to a
                            } else {
                                val s = ((msBP - msRes) / (msBP + (k - 1) * msRes + (k.toDouble() / n) * (msBI - msRes)).coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                                val a = ((msBP - msRes) / (msBP + (msBI - msRes) / n).coerceAtLeast(1e-12)).coerceIn(-1.0, 1.0)
                                s to a
                            }
                        }
                    }

                    val fBase = msBP / msDenom.coerceAtLeast(1e-12)
                    val fTestSingle = (fBase * (1.0 - r0) / (1.0 + (k - 1) * r0).coerceAtLeast(1e-9)).coerceAtLeast(0.0)
                    val fTestAvg = (fBase * (1.0 - r0)).coerceAtLeast(0.0)
                    val pSingle = ProbabilityDistributions.pValueF(fTestSingle, dfBP, denomDf)
                    val pAvg = ProbabilityDistributions.pValueF(fTestAvg, dfBP, denomDf)

                    val fL = fBase / fCritical(dfBP, denomDf, cleanAlpha / 2.0).coerceAtLeast(1e-9)
                    val fU = fBase * fCritical(denomDf, dfBP, cleanAlpha / 2.0)
                    val singleLo = ((fL - 1.0) / (fL + k - 1.0)).coerceIn(-1.0, 1.0)
                    val singleHi = ((fU - 1.0) / (fU + k - 1.0)).coerceIn(-1.0, 1.0)
                    val avgLo = (1.0 - 1.0 / fL.coerceAtLeast(1e-9)).coerceIn(-1.0, 1.0)
                    val avgHi = (1.0 - 1.0 / fU.coerceAtLeast(1e-9)).coerceIn(-1.0, 1.0)

                    val iccSubtitle = "${iccModel.label} • ${iccType.label} (Test Value = ${fmt2(r0)})"
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Intraclass Correlation Coefficient",
                            title = "Intraclass Correlation Coefficient",
                            subtitle = iccSubtitle,
                            allDimensions = listOf("Measure"),
                            rowDimensions = listOf("Measure"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Intraclass Correlation", "$ciLbl CI Lower", "$ciLbl CI Upper", "F", "df1", "df2", "Sig."),
                            records = listOf(
                                PivotRecord(mapOf("Measure" to "Single Measures"), mapOf("Intraclass Correlation" to fmt3(iccSingle), "$ciLbl CI Lower" to fmt3(singleLo), "$ciLbl CI Upper" to fmt3(singleHi), "F" to fmt3(fTestSingle), "df1" to "${dfBP.toInt()}", "df2" to "${denomDf.toInt()}", "Sig." to ProbabilityDistributions.formatSig(pSingle))),
                                PivotRecord(mapOf("Measure" to "Average Measures"), mapOf("Intraclass Correlation" to fmt3(iccAvg), "$ciLbl CI Lower" to fmt3(avgLo), "$ciLbl CI Upper" to fmt3(avgHi), "F" to fmt3(fTestAvg), "df1" to "${dfBP.toInt()}", "df2" to "${denomDf.toInt()}", "Sig." to ProbabilityDistributions.formatSig(pAvg)))
                            ),
                            tableLookStyle = look
                        )
                    )
                }
            }
        } finally {
            Arrays.fill(itemMeans, 0.0)
            Arrays.fill(itemVars, 0.0)
            Arrays.fill(cov, 0.0)
            Arrays.fill(corr, 0.0)
            Arrays.fill(totalScores, 0.0)
            validList.forEach { Arrays.fill(it, 0.0) }
            validList.clear()
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Reliability", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 4. COMPARE MEANS: MEANS, T TESTS, ONE-WAY ANOVA
    // -------------------------------------------------------------------------
    fun runOneSampleTTest(
        dataset: Dataset,
        testVars: List<String>,
        testValue: Double,
        confidenceLevel: Double? = null,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val isListwise = excludeListwise ?: !options.defaultMissingPairwise
        val vars = testVars.mapNotNull { dataset.getVariable(it) }
        val activeRows = if (isListwise && vars.size > 1) {
            dataset.activeCases().filter { r ->
                vars.all { v -> val raw = r[v.name]; !v.isMissingValue(raw) && com.example.model.toLocalizedDoubleOrNull(raw) != null }
            }
        } else dataset.activeCases()

        val statRecs = mutableListOf<PivotRecord>()
        val testRecs = mutableListOf<PivotRecord>()
        val esRecs = mutableListOf<PivotRecord>()

        try {
            for (v in vars) {
                val arr = extractDoubleArray(activeRows, v)
                try {
                    val n = arr.size
                    if (n < 2) continue
                    val mean = arr.average()
                    var m2 = 0.0
                    for (x in arr) { val d = x - mean; m2 += d * d }
                    val sd = sqrt(m2 / (n - 1))
                    val se = sd / sqrt(n.toDouble())
                    val diff = mean - testValue
                    val df = (n - 1).toDouble()
                    val t = if (se > 1e-12) diff / se else 0.0
                    val p = ProbabilityDistributions.pValueT(t, df)
                    val tCrit = ProbabilityDistributions.tCritical(df, alpha)
                    val ciLo = diff - tCrit * se
                    val ciHi = diff + tCrit * se
                    val lbl = v.displayHeader(options.outputVarDisplay)

                    statRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to lbl),
                            metrics = mapOf("N" to n.toString(), "Mean" to fmt3(mean), "Std. Deviation" to fmt3(sd), "Std. Error Mean" to fmt3(se))
                        )
                    )
                    testRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to lbl),
                            metrics = mapOf(
                                "t" to fmt3(t),
                                "df" to (n - 1).toString(),
                                "Sig. (1-tailed)" to ProbabilityDistributions.formatSig(p / 2.0),
                                "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(p),
                                "Mean Difference" to fmt3(diff),
                                "$ciLbl CI Lower" to fmt3(ciLo),
                                "$ciLbl CI Upper" to fmt3(ciHi),
                                "Decision (α)" to decisionLabel(p, alpha)
                            )
                        )
                    )
                    if (includeEffectSizes) {
                        val cohenD = if (sd > 1e-12) diff / sd else 0.0
                        val jCorr = 1.0 - 3.0 / (4.0 * df - 1.0).coerceAtLeast(1.0)
                        val hedgesG = cohenD * jCorr
                        val seD = sqrt(1.0 / n + (cohenD * cohenD) / (2.0 * n))
                        val zCrit = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
                        esRecs.add(PivotRecord(mapOf("Variable" to lbl, "Effect Size" to "Cohen's d"), mapOf("Standardizer" to fmt3(sd), "Point Estimate" to fmt3(cohenD), "$ciLbl CI Lower" to fmt3(cohenD - zCrit * seD), "$ciLbl CI Upper" to fmt3(cohenD + zCrit * seD))))
                        esRecs.add(PivotRecord(mapOf("Variable" to lbl, "Effect Size" to "Hedges' correction"), mapOf("Standardizer" to fmt3(sd / jCorr), "Point Estimate" to fmt3(hedgesG), "$ciLbl CI Lower" to fmt3(hedgesG - zCrit * seD * jCorr), "$ciLbl CI Upper" to fmt3(hedgesG + zCrit * seD * jCorr))))
                    }
                } finally {
                    Arrays.fill(arr, 0.0)
                }
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "T-Test (One-Sample)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "One-Sample Statistics",
                title = "One-Sample Statistics",
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Mean", "Std. Deviation", "Std. Error Mean"),
                records = statRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "One-Sample Test",
                title = "One-Sample Test (Test Value = ${fmt2(testValue)})",
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("t", "df", "Sig. (1-tailed)", "Sig. (2-tailed)", "Mean Difference", "$ciLbl CI Lower", "$ciLbl CI Upper", "Decision (α)"),
                records = testRecs,
                tableLookStyle = look
            )
        )
        if (esRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "One-Sample Effect Sizes",
                    title = "One-Sample Effect Sizes",
                    allDimensions = listOf("Variable", "Effect Size"),
                    rowDimensions = listOf("Variable", "Effect Size"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Standardizer", "Point Estimate", "$ciLbl CI Lower", "$ciLbl CI Upper"),
                    records = esRecs,
                    tableLookStyle = look
                )
            )
        }
        return OutputSection(title = "One-Sample T Test", nodes = nodes)
    }

    fun runIndependentSamplesTTest(
        dataset: Dataset,
        testVars: List<String>,
        groupVarName: String,
        group1Val: String,
        group2Val: String,
        cutPoint: Double?,
        confidenceLevel: Double? = null,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val isListwise = excludeListwise ?: !options.defaultMissingPairwise
        val grpVar = dataset.getVariable(groupVarName)
            ?: return OutputSection(title = "Independent T Test", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Grouping variable not found.")))
        val vars = testVars.mapNotNull { dataset.getVariable(it) }
        val activeRows = if (isListwise && vars.size > 1) {
            dataset.activeCases().filter { r ->
                !grpVar.isMissingValue(r[grpVar.name]) && vars.all { v -> val raw = r[v.name]; !v.isMissingValue(raw) && com.example.model.toLocalizedDoubleOrNull(raw) != null }
            }
        } else dataset.activeCases()

        val grp1Label = if (cutPoint != null) ">= ${fmt2(cutPoint)}" else grpVar.formatValue(group1Val, true)
        val grp2Label = if (cutPoint != null) "< ${fmt2(cutPoint)}" else grpVar.formatValue(group2Val, true)

        val grpStatRecs = mutableListOf<PivotRecord>()
        val testRecs = mutableListOf<PivotRecord>()
        val esRecs = mutableListOf<PivotRecord>()

        try {
            for (v in vars) {
                val g1List = mutableListOf<Double>()
                val g2List = mutableListOf<Double>()
                var rIdx = 0
                for (r in activeRows) {
                    EngineCancellation.checkInterrupt(rIdx++)
                    val gRaw = r[grpVar.name]
                    val vRaw = r[v.name]
                    if (grpVar.isMissingValue(gRaw) || v.isMissingValue(vRaw)) continue
                    val y = com.example.model.toLocalizedDoubleOrNull(vRaw) ?: continue
                    if (cutPoint != null) {
                        val gx = com.example.model.toLocalizedDoubleOrNull(gRaw) ?: continue
                        if (gx >= cutPoint) g1List.add(y) else g2List.add(y)
                    } else {
                        val gClean = gRaw?.trim().orEmpty()
                        val gNum = com.example.model.toLocalizedDoubleOrNull(gClean)
                        val g1Num = com.example.model.toLocalizedDoubleOrNull(group1Val)
                        val g2Num = com.example.model.toLocalizedDoubleOrNull(group2Val)
                        val match1 = gClean == group1Val.trim() || (gNum != null && g1Num == gNum)
                        val match2 = gClean == group2Val.trim() || (gNum != null && g2Num == gNum)
                        if (match1) g1List.add(y) else if (match2) g2List.add(y)
                    }
                }
                val a1 = g1List.toDoubleArray()
                val a2 = g2List.toDoubleArray()
                g1List.clear(); g2List.clear()
                try {
                    val n1 = a1.size; val n2 = a2.size
                    if (n1 < 2 || n2 < 2) continue
                    val m1 = a1.average(); val m2 = a2.average()
                    var ss1 = 0.0; for (x in a1) { val d = x - m1; ss1 += d * d }
                    var ss2 = 0.0; for (x in a2) { val d = x - m2; ss2 += d * d }
                    val v1 = ss1 / (n1 - 1); val v2 = ss2 / (n2 - 1)
                    val sd1 = sqrt(v1); val sd2 = sqrt(v2)
                    val se1 = sd1 / sqrt(n1.toDouble()); val se2 = sd2 / sqrt(n2.toDouble())
                    val vLabel = v.displayHeader(options.outputVarDisplay)

                    grpStatRecs.add(PivotRecord(mapOf("Variable" to vLabel, "Group" to grp1Label), mapOf("N" to n1.toString(), "Mean" to fmt3(m1), "Std. Deviation" to fmt3(sd1), "Std. Error Mean" to fmt3(se1))))
                    grpStatRecs.add(PivotRecord(mapOf("Variable" to vLabel, "Group" to grp2Label), mapOf("N" to n2.toString(), "Mean" to fmt3(m2), "Std. Deviation" to fmt3(sd2), "Std. Error Mean" to fmt3(se2))))

                    // Levene's Test on absolute deviations from group mean
                    val (levF, levP) = leveneTwoGroup(a1, m1, a2, m2)

                    val diff = m1 - m2
                    val dfPool = (n1 + n2 - 2).toDouble()
                    val sp2 = (ss1 + ss2) / dfPool
                    val sdPool = sqrt(sp2).coerceAtLeast(1e-12)
                    val sePool = sqrt(sp2 * (1.0 / n1 + 1.0 / n2)).coerceAtLeast(1e-12)
                    val tPool = diff / sePool
                    val pPool = ProbabilityDistributions.pValueT(tPool, dfPool)
                    val tCritPool = ProbabilityDistributions.tCritical(dfPool, alpha)

                    // Welch's unequal variance t
                    val seWelch = sqrt(v1 / n1 + v2 / n2).coerceAtLeast(1e-12)
                    val tWelch = diff / seWelch
                    val dfWelchNum = (v1 / n1 + v2 / n2).pow(2)
                    val dfWelchDen = ((v1 / n1).pow(2) / (n1 - 1)) + ((v2 / n2).pow(2) / (n2 - 1))
                    val dfWelch = (dfWelchNum / dfWelchDen.coerceAtLeast(1e-12)).coerceAtLeast(1.0)
                    val pWelch = ProbabilityDistributions.pValueT(tWelch, dfWelch)
                    val tCritWelch = ProbabilityDistributions.tCritical(dfWelch, alpha)

                    testRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to vLabel, "Assumption" to "Equal variances assumed"),
                            metrics = mapOf(
                                "Levene F" to fmt3(levF),
                                "Levene Sig." to ProbabilityDistributions.formatSig(levP),
                                "t" to fmt3(tPool),
                                "df" to "${n1 + n2 - 2}",
                                "Sig. (1-tailed)" to ProbabilityDistributions.formatSig(pPool / 2.0),
                                "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pPool),
                                "Mean Diff." to fmt3(diff),
                                "SE Diff." to fmt3(sePool),
                                "$ciLbl CI Lower" to fmt3(diff - tCritPool * sePool),
                                "$ciLbl CI Upper" to fmt3(diff + tCritPool * sePool),
                                "Decision (α)" to decisionLabel(pPool, alpha)
                            )
                        )
                    )
                    testRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to vLabel, "Assumption" to "Equal variances not assumed"),
                            metrics = mapOf(
                                "Levene F" to "",
                                "Levene Sig." to "",
                                "t" to fmt3(tWelch),
                                "df" to fmt2(dfWelch),
                                "Sig. (1-tailed)" to ProbabilityDistributions.formatSig(pWelch / 2.0),
                                "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pWelch),
                                "Mean Diff." to fmt3(diff),
                                "SE Diff." to fmt3(seWelch),
                                "$ciLbl CI Lower" to fmt3(diff - tCritWelch * seWelch),
                                "$ciLbl CI Upper" to fmt3(diff + tCritWelch * seWelch),
                                "Decision (α)" to decisionLabel(pWelch, alpha)
                            )
                        )
                    )
                    if (includeEffectSizes) {
                        val dCohen = diff / sdPool
                        val jCorr = 1.0 - 3.0 / (4.0 * dfPool - 1.0).coerceAtLeast(1.0)
                        val gHedges = dCohen * jCorr
                        val glass = if (sd2 > 1e-12) diff / sd2 else 0.0
                        val seD = sqrt((n1 + n2).toDouble() / (n1 * n2) + (dCohen * dCohen) / (2.0 * (n1 + n2)))
                        val zCrit = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
                        esRecs.add(PivotRecord(mapOf("Variable" to vLabel, "Effect Size" to "Cohen's d"), mapOf("Standardizer" to fmt3(sdPool), "Point Estimate" to fmt3(dCohen), "$ciLbl CI Lower" to fmt3(dCohen - zCrit * seD), "$ciLbl CI Upper" to fmt3(dCohen + zCrit * seD))))
                        esRecs.add(PivotRecord(mapOf("Variable" to vLabel, "Effect Size" to "Hedges' correction"), mapOf("Standardizer" to fmt3(sdPool / jCorr), "Point Estimate" to fmt3(gHedges), "$ciLbl CI Lower" to fmt3(gHedges - zCrit * seD * jCorr), "$ciLbl CI Upper" to fmt3(gHedges + zCrit * seD * jCorr))))
                        esRecs.add(PivotRecord(mapOf("Variable" to vLabel, "Effect Size" to "Glass's delta"), mapOf("Standardizer" to fmt3(sd2), "Point Estimate" to fmt3(glass), "$ciLbl CI Lower" to fmt3(glass - zCrit * seD), "$ciLbl CI Upper" to fmt3(glass + zCrit * seD))))
                    }
                } finally {
                    Arrays.fill(a1, 0.0)
                    Arrays.fill(a2, 0.0)
                }
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "T-Test (Independent Samples)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Group Statistics",
                title = "Group Statistics",
                allDimensions = listOf("Variable", "Group"),
                rowDimensions = listOf("Variable", "Group"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Mean", "Std. Deviation", "Std. Error Mean"),
                records = grpStatRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Independent Samples Test",
                title = "Independent Samples Test",
                allDimensions = listOf("Variable", "Assumption"),
                rowDimensions = listOf("Variable", "Assumption"),
                colDimensions = emptyList(),
                metricColumns = listOf("Levene F", "Levene Sig.", "t", "df", "Sig. (1-tailed)", "Sig. (2-tailed)", "Mean Diff.", "SE Diff.", "$ciLbl CI Lower", "$ciLbl CI Upper", "Decision (α)"),
                records = testRecs,
                tableLookStyle = look
            )
        )
        if (esRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Independent Samples Effect Sizes",
                    title = "Independent Samples Effect Sizes",
                    allDimensions = listOf("Variable", "Effect Size"),
                    rowDimensions = listOf("Variable", "Effect Size"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Standardizer", "Point Estimate", "$ciLbl CI Lower", "$ciLbl CI Upper"),
                    records = esRecs,
                    tableLookStyle = look
                )
            )
        }
        return OutputSection(title = "Independent-Samples T Test", nodes = nodes)
    }

    private fun leveneTwoGroup(a1: DoubleArray, m1: Double, a2: DoubleArray, m2: Double): Pair<Double, Double> {
        val n1 = a1.size; val n2 = a2.size
        var z1Sum = 0.0; for (x in a1) z1Sum += abs(x - m1)
        var z2Sum = 0.0; for (x in a2) z2Sum += abs(x - m2)
        val zm1 = z1Sum / n1; val zm2 = z2Sum / n2
        val zGrand = (z1Sum + z2Sum) / (n1 + n2)
        val ssBetween = n1 * (zm1 - zGrand).pow(2) + n2 * (zm2 - zGrand).pow(2)
        var ssWithin = 0.0
        for (x in a1) ssWithin += (abs(x - m1) - zm1).pow(2)
        for (x in a2) ssWithin += (abs(x - m2) - zm2).pow(2)
        val df2 = (n1 + n2 - 2).toDouble()
        val f = if (ssWithin > 1e-12) (ssBetween / 1.0) / (ssWithin / df2) else 0.0
        return f to ProbabilityDistributions.pValueF(f, 1.0, df2)
    }

    fun runPairedSamplesTTest(
        dataset: Dataset,
        pairs: List<Pair<String, String>>,
        confidenceLevel: Double? = null,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null,
        effectSizeStandardizer: PairedEffectSizeStandardizer = PairedEffectSizeStandardizer.SD_DIFFERENCE,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val isListwise = excludeListwise ?: !options.defaultMissingPairwise
        val pairVars = pairs.flatMap { listOfNotNull(dataset.getVariable(it.first), dataset.getVariable(it.second)) }.distinctBy { it.name }
        val activeRows = if (isListwise && pairs.size > 1 && pairVars.isNotEmpty()) {
            dataset.activeCases().filter { r ->
                pairVars.all { v -> val raw = r[v.name]; !v.isMissingValue(raw) && com.example.model.toLocalizedDoubleOrNull(raw) != null }
            }
        } else dataset.activeCases()
        val statsRecs = mutableListOf<PivotRecord>()
        val corrRecs = mutableListOf<PivotRecord>()
        val testRecs = mutableListOf<PivotRecord>()
        val esRecs = mutableListOf<PivotRecord>()

        try {
            pairs.forEachIndexed { idx, (n1, n2) ->
                val v1 = dataset.getVariable(n1) ?: return@forEachIndexed
                val v2 = dataset.getVariable(n2) ?: return@forEachIndexed
                val xList = mutableListOf<Double>()
                val yList = mutableListOf<Double>()
                var rIdx = 0
                for (r in activeRows) {
                    EngineCancellation.checkInterrupt(rIdx++)
                    val r1 = r[v1.name]; val r2 = r[v2.name]
                    if (v1.isMissingValue(r1) || v2.isMissingValue(r2)) continue
                    val d1 = com.example.model.toLocalizedDoubleOrNull(r1) ?: continue
                    val d2 = com.example.model.toLocalizedDoubleOrNull(r2) ?: continue
                    xList.add(d1); yList.add(d2)
                }
                val n = xList.size
                if (n < 2) return@forEachIndexed
                val xs = xList.toDoubleArray()
                val ys = yList.toDoubleArray()
                xList.clear(); yList.clear()
                try {
                    val mx = xs.average(); val my = ys.average()
                    var ssx = 0.0; var ssy = 0.0; var sxy = 0.0; var ssd = 0.0
                    val md = mx - my
                    for (i in 0 until n) {
                        val dx = xs[i] - mx
                        val dy = ys[i] - my
                        ssx += dx * dx; ssy += dy * dy; sxy += dx * dy
                        val diffi = (xs[i] - ys[i]) - md
                        ssd += diffi * diffi
                    }
                    val sdx = sqrt(ssx / (n - 1)); val sdy = sqrt(ssy / (n - 1))
                    val sex = sdx / sqrt(n.toDouble()); val sey = sdy / sqrt(n.toDouble())
                    val r = if (ssx > 1e-12 && ssy > 1e-12) sxy / sqrt(ssx * ssy) else 0.0
                    val pCorr = if (abs(r) < 1.0 - 1e-12) {
                        val tr = r * sqrt((n - 2).toDouble() / (1.0 - r * r))
                        ProbabilityDistributions.pValueT(tr, (n - 2).toDouble())
                    } else 0.0

                    val sdd = sqrt(ssd / (n - 1))
                    val sed = sdd / sqrt(n.toDouble())
                    val t = if (sed > 1e-12) md / sed else 0.0
                    val df = (n - 1).toDouble()
                    val pTest = ProbabilityDistributions.pValueT(t, df)
                    val tCrit = ProbabilityDistributions.tCritical(df, alpha)

                    val pairName = "Pair ${idx + 1}: ${v1.name} - ${v2.name}"
                    statsRecs.add(PivotRecord(mapOf("Pair" to pairName, "Variable" to v1.displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(mx), "N" to n.toString(), "Std. Deviation" to fmt3(sdx), "Std. Error Mean" to fmt3(sex))))
                    statsRecs.add(PivotRecord(mapOf("Pair" to pairName, "Variable" to v2.displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(my), "N" to n.toString(), "Std. Deviation" to fmt3(sdy), "Std. Error Mean" to fmt3(sey))))
                    corrRecs.add(PivotRecord(mapOf("Pair" to pairName), mapOf("N" to n.toString(), "Correlation" to fmt3(r), "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pCorr))))
                    testRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Pair" to pairName),
                            metrics = mapOf(
                                "Mean" to fmt3(md),
                                "Std. Deviation" to fmt3(sdd),
                                "Std. Error Mean" to fmt3(sed),
                                "$ciLbl CI Lower" to fmt3(md - tCrit * sed),
                                "$ciLbl CI Upper" to fmt3(md + tCrit * sed),
                                "t" to fmt3(t),
                                "df" to "${n - 1}",
                                "Sig. (1-tailed)" to ProbabilityDistributions.formatSig(pTest / 2.0),
                                "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pTest),
                                "Decision (α)" to decisionLabel(pTest, alpha)
                            )
                        )
                    )
                    if (includeEffectSizes) {
                        val stdVal = when (effectSizeStandardizer) {
                            PairedEffectSizeStandardizer.SD_DIFFERENCE -> sdd
                            PairedEffectSizeStandardizer.CORRECTED_SD_DIFFERENCE ->
                                sdd / sqrt(2.0 * (1.0 - r).coerceAtLeast(1e-6))
                            PairedEffectSizeStandardizer.AVERAGE_OF_VARIANCES ->
                                sqrt(0.5 * (sdx * sdx + sdy * sdy))
                        }
                        val dz = if (stdVal > 1e-12) md / stdVal else 0.0
                        val jCorr = 1.0 - 3.0 / (4.0 * df - 1.0).coerceAtLeast(1.0)
                        val gz = dz * jCorr
                        val seD = sqrt(1.0 / n + (dz * dz) / (2.0 * n))
                        val zCrit = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
                        esRecs.add(PivotRecord(mapOf("Pair" to pairName, "Effect Size" to "Cohen's d"), mapOf("Standardizer" to fmt3(stdVal), "Point Estimate" to fmt3(dz), "$ciLbl CI Lower" to fmt3(dz - zCrit * seD), "$ciLbl CI Upper" to fmt3(dz + zCrit * seD))))
                        esRecs.add(PivotRecord(mapOf("Pair" to pairName, "Effect Size" to "Hedges' correction"), mapOf("Standardizer" to fmt3(stdVal / jCorr), "Point Estimate" to fmt3(gz), "$ciLbl CI Lower" to fmt3(gz - zCrit * seD * jCorr), "$ciLbl CI Upper" to fmt3(gz + zCrit * seD * jCorr))))
                    }
                } finally {
                    Arrays.fill(xs, 0.0)
                    Arrays.fill(ys, 0.0)
                }
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "T-Test (Paired Samples)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(OutputNode.PivotTableNode(label = "Paired Samples Statistics", title = "Paired Samples Statistics", allDimensions = listOf("Pair", "Variable"), rowDimensions = listOf("Pair", "Variable"), colDimensions = emptyList(), metricColumns = listOf("Mean", "N", "Std. Deviation", "Std. Error Mean"), records = statsRecs, tableLookStyle = look))
        nodes.add(OutputNode.PivotTableNode(label = "Paired Samples Correlations", title = "Paired Samples Correlations", allDimensions = listOf("Pair"), rowDimensions = listOf("Pair"), colDimensions = emptyList(), metricColumns = listOf("N", "Correlation", "Sig. (2-tailed)"), records = corrRecs, tableLookStyle = look))
        nodes.add(OutputNode.PivotTableNode(label = "Paired Samples Test", title = "Paired Samples Test", allDimensions = listOf("Pair"), rowDimensions = listOf("Pair"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Deviation", "Std. Error Mean", "$ciLbl CI Lower", "$ciLbl CI Upper", "t", "df", "Sig. (1-tailed)", "Sig. (2-tailed)", "Decision (α)"), records = testRecs, tableLookStyle = look))
        if (esRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Paired Samples Effect Sizes", title = "Paired Samples Effect Sizes", subtitle = "Standardizer: ${effectSizeStandardizer.label}", allDimensions = listOf("Pair", "Effect Size"), rowDimensions = listOf("Pair", "Effect Size"), colDimensions = emptyList(), metricColumns = listOf("Standardizer", "Point Estimate", "$ciLbl CI Lower", "$ciLbl CI Upper"), records = esRecs, tableLookStyle = look))
        }
        return OutputSection(title = "Paired-Samples T Test", nodes = nodes)
    }

    fun runOneWayAnova(
        dataset: Dataset,
        dependentVars: List<String>,
        factorVarName: String,
        includeDescriptives: Boolean,
        includeHomogeneity: Boolean,
        includeWelch: Boolean,
        postHocMethods: Set<PostHocMethod>,
        confidenceLevel: Double? = null,
        includeBrownForsythe: Boolean = false,
        includeMeansPlot: Boolean = false,
        contrastCoeffs: List<Double> = emptyList(),
        includeEffectSize: Boolean = true,
        excludeListwise: Boolean? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val isListwise = excludeListwise ?: !options.defaultMissingPairwise
        val factorVar = dataset.getVariable(factorVarName)
            ?: return OutputSection(title = "One-Way ANOVA", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Factor variable not found.")))
        val depVars = dependentVars.mapNotNull { dataset.getVariable(it) }
        val activeRows = if (isListwise && depVars.size > 1) {
            dataset.activeCases().filter { r ->
                !factorVar.isMissingValue(r[factorVar.name]) && depVars.all { dv -> val raw = r[dv.name]; !dv.isMissingValue(raw) && com.example.model.toLocalizedDoubleOrNull(raw) != null }
            }
        } else dataset.activeCases()

        val descRecs = mutableListOf<PivotRecord>()
        val levRecs = mutableListOf<PivotRecord>()
        val anovaRecs = mutableListOf<PivotRecord>()
        val esRecs = mutableListOf<PivotRecord>()
        val welchRecs = mutableListOf<PivotRecord>()
        val contrastRecs = mutableListOf<PivotRecord>()
        val postHocRecs = mutableListOf<PivotRecord>()
        val meanPlotCharts = mutableListOf<OutputNode.ChartNode>()

        try {
            for (dv in depVars) {
                val grouped = linkedMapOf<String, MutableList<Double>>()
                var rIdx = 0
                for (r in activeRows) {
                    EngineCancellation.checkInterrupt(rIdx++)
                    val fRaw = r[factorVar.name]
                    val yRaw = r[dv.name]
                    if (factorVar.isMissingValue(fRaw) || dv.isMissingValue(yRaw)) continue
                    val y = com.example.model.toLocalizedDoubleOrNull(yRaw) ?: continue
                    val key = fRaw.orEmpty().trim()
                    grouped.getOrPut(key) { mutableListOf() }.add(y)
                }
                val keys = if (factorVar.type.isNumericLike) {
                    EngineOptimizations.sortedWithNumericKeys(grouped.keys)
                } else {
                    grouped.keys.sorted()
                }
                val validGroups = keys.mapNotNull { k ->
                    val list = grouped[k]!!
                    if (list.isEmpty()) null else factorVar.formatValue(k, true) to list.toDoubleArray()
                }
                grouped.clear()
                if (validGroups.size < 2) continue

                try {
                    val gCount = validGroups.size
                    val dvLbl = dv.displayHeader(options.outputVarDisplay)
                    var totalN = 0
                    var grandSum = 0.0
                    val means = DoubleArray(gCount)
                    val vars = DoubleArray(gCount)
                    val sds = DoubleArray(gCount)
                    val ns = IntArray(gCount)

                    validGroups.forEachIndexed { i, (gLbl, arr) ->
                        ns[i] = arr.size
                        totalN += arr.size
                        val s = arr.sum()
                        grandSum += s
                        means[i] = s / arr.size
                        var ss = 0.0
                        for (x in arr) { val d = x - means[i]; ss += d * d }
                        vars[i] = if (arr.size >= 2) ss / (arr.size - 1) else 0.0
                        sds[i] = sqrt(vars[i])
                        if (includeDescriptives) {
                            val se = if (arr.size >= 1) sds[i] / sqrt(arr.size.toDouble()) else 0.0
                            val tc = if (arr.size >= 2) ProbabilityDistributions.tCritical((arr.size - 1).toDouble(), alpha) else 0.0
                            descRecs.add(
                                PivotRecord(
                                    dimensions = mapOf("Dependent" to dvLbl, "Group" to gLbl),
                                    metrics = mapOf(
                                        "N" to arr.size.toString(),
                                        "Mean" to fmt3(means[i]),
                                        "Std. Dev." to fmt3(sds[i]),
                                        "Std. Error" to fmt3(se),
                                        "$ciLbl CI Lo" to fmt3(means[i] - tc * se),
                                        "$ciLbl CI Hi" to fmt3(means[i] + tc * se),
                                        "Min" to fmt2(arr.min()),
                                        "Max" to fmt2(arr.max())
                                    )
                                )
                            )
                        }
                    }

                    val grandMean = grandSum / totalN
                    var ssBetween = 0.0
                    var ssWithin = 0.0
                    validGroups.forEachIndexed { i, (_, arr) ->
                        ssBetween += ns[i] * (means[i] - grandMean).pow(2)
                        ssWithin += vars[i] * (ns[i] - 1).coerceAtLeast(0)
                    }
                    val ssTotal = ssBetween + ssWithin
                    val dfBetween = gCount - 1
                    val dfWithin = (totalN - gCount).coerceAtLeast(1)
                    val msBetween = ssBetween / dfBetween
                    val msWithin = ssWithin / dfWithin
                    val fVal = if (msWithin > 1e-12) msBetween / msWithin else 0.0
                    val pAnova = ProbabilityDistributions.pValueF(fVal, dfBetween.toDouble(), dfWithin.toDouble())

                    if (includeDescriptives) {
                        var totalVar = 0.0
                        validGroups.forEach { (_, arr) -> for (x in arr) totalVar += (x - grandMean).pow(2) }
                        val totalSd = sqrt(totalVar / (totalN - 1).coerceAtLeast(1))
                        val totalSe = totalSd / sqrt(totalN.toDouble())
                        val tc = ProbabilityDistributions.tCritical((totalN - 1).coerceAtLeast(1).toDouble(), alpha)
                        descRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvLbl, "Group" to "Total"),
                                metrics = mapOf(
                                    "N" to totalN.toString(),
                                    "Mean" to fmt3(grandMean),
                                    "Std. Dev." to fmt3(totalSd),
                                    "Std. Error" to fmt3(totalSe),
                                    "$ciLbl CI Lo" to fmt3(grandMean - tc * totalSe),
                                    "$ciLbl CI Hi" to fmt3(grandMean + tc * totalSe),
                                    "Min" to fmt2(validGroups.minOf { it.second.min() }),
                                    "Max" to fmt2(validGroups.maxOf { it.second.max() })
                                ),
                                isTotalRow = true
                            )
                        )
                    }

                    anovaRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Source" to "Between Groups"), mapOf("Sum of Squares" to fmt3(ssBetween), "df" to "$dfBetween", "Mean Square" to fmt3(msBetween), "F" to fmt3(fVal), "Sig." to ProbabilityDistributions.formatSig(pAnova), "Decision (α)" to decisionLabel(pAnova, alpha))))
                    anovaRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Source" to "Within Groups"), mapOf("Sum of Squares" to fmt3(ssWithin), "df" to "$dfWithin", "Mean Square" to fmt3(msWithin), "F" to "", "Sig." to "", "Decision (α)" to "")))
                    anovaRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Source" to "Total"), mapOf("Sum of Squares" to fmt3(ssTotal), "df" to "${totalN - 1}", "Mean Square" to "", "F" to "", "Sig." to "", "Decision (α)" to ""), isTotalRow = true))

                    if (includeEffectSize && ssTotal > 1e-12) {
                        val eta2 = (ssBetween / ssTotal).coerceIn(0.0, 1.0)
                        val eps2 = ((ssBetween - dfBetween * msWithin) / ssTotal).coerceIn(0.0, 1.0)
                        val omega2Fixed = ((ssBetween - dfBetween * msWithin) / (ssTotal + msWithin)).coerceIn(0.0, 1.0)
                        val sumN2 = ns.sumOf { it.toDouble() * it.toDouble() }
                        val n0 = ((totalN - sumN2 / totalN) / dfBetween.coerceAtLeast(1)).coerceAtLeast(1.0)
                        val omega2Random = ((msBetween - msWithin) / (msBetween + (n0 - 1.0) * msWithin).coerceAtLeast(1e-12)).coerceIn(0.0, 1.0)
                        val zCritEs = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
                        fun esCiBounds(est: Double): Pair<Double, Double> {
                            val se = sqrt((4.0 * est * (1.0 - est).pow(2) + 2.0 / totalN).coerceAtLeast(1e-8) / (totalN - 1).coerceAtLeast(1))
                            return (est - zCritEs * se).coerceIn(0.0, 1.0) to (est + zCritEs * se).coerceIn(0.0, 1.0)
                        }
                        val (etaLo, etaHi) = esCiBounds(eta2)
                        val (epsLo, epsHi) = esCiBounds(eps2)
                        val (omFLo, omFHi) = esCiBounds(omega2Fixed)
                        val (omRLo, omRHi) = esCiBounds(omega2Random)
                        esRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Effect Size" to "Eta-squared"), mapOf("Point Estimate" to fmt3(eta2), "$ciLbl CI Lower" to fmt3(etaLo), "$ciLbl CI Upper" to fmt3(etaHi))))
                        esRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Effect Size" to "Epsilon-squared"), mapOf("Point Estimate" to fmt3(eps2), "$ciLbl CI Lower" to fmt3(epsLo), "$ciLbl CI Upper" to fmt3(epsHi))))
                        esRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Effect Size" to "Omega-squared Fixed-effect"), mapOf("Point Estimate" to fmt3(omega2Fixed), "$ciLbl CI Lower" to fmt3(omFLo), "$ciLbl CI Upper" to fmt3(omFHi))))
                        esRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Effect Size" to "Omega-squared Random-effect"), mapOf("Point Estimate" to fmt3(omega2Random), "$ciLbl CI Lower" to fmt3(omRLo), "$ciLbl CI Upper" to fmt3(omRHi))))
                    }

                    if (includeHomogeneity) {
                        val sortedGroups = validGroups.map { val a = it.second.copyOf(); Arrays.sort(a); a }
                        val levRows = computeLeveneFourRows(sortedGroups)
                        sortedGroups.forEach { Arrays.fill(it, 0.0) }
                        for (row in levRows) {
                            levRecs.add(
                                PivotRecord(
                                    dimensions = mapOf("Dependent" to dvLbl, "Method" to row.basis),
                                    metrics = mapOf(
                                        "Levene Statistic" to fmt3(row.statistic),
                                        "df1" to "${row.df1.toInt()}",
                                        "df2" to if (abs(row.df2 - row.df2.roundToInt()) < 1e-4) "${row.df2.roundToInt()}" else fmt3(row.df2),
                                        "Sig." to ProbabilityDistributions.formatSig(row.sig)
                                    )
                                )
                            )
                        }
                    }

                    if (includeWelch) {
                        val w = DoubleArray(gCount) { i -> ns[i].toDouble() / vars[i].coerceAtLeast(1e-9) }
                        val sumW = w.sum()
                        val wMean = (0 until gCount).sumOf { w[it] * means[it] } / sumW
                        val num = (0 until gCount).sumOf { w[it] * (means[it] - wMean).pow(2) } / (gCount - 1)
                        val lambda = 3.0 * (0 until gCount).sumOf { (1.0 - w[it] / sumW).pow(2) / (ns[it] - 1).coerceAtLeast(1) } / (gCount * gCount - 1.0)
                        val welchF = num / (1.0 + 2.0 * (gCount - 2.0) / 3.0 * lambda)
                        val df2W = (1.0 / lambda).coerceAtLeast(1.0)
                        val welchP = ProbabilityDistributions.pValueF(welchF, dfBetween.toDouble(), df2W)
                        welchRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Test" to "Welch"), mapOf("Statistic" to fmt3(welchF), "df1" to "$dfBetween", "df2" to fmt2(df2W), "Sig." to ProbabilityDistributions.formatSig(welchP))))
                    }

                    if (includeBrownForsythe) {
                        val bfDenom = (0 until gCount).sumOf { (1.0 - ns[it].toDouble() / totalN) * vars[it] }.coerceAtLeast(1e-12)
                        val bfF = ssBetween / bfDenom
                        val df2Num = bfDenom * bfDenom
                        val df2Den = (0 until gCount).sumOf { ((1.0 - ns[it].toDouble() / totalN) * vars[it]).pow(2) / (ns[it] - 1).coerceAtLeast(1) }.coerceAtLeast(1e-12)
                        val df2BF = (df2Num / df2Den).coerceAtLeast(1.0)
                        val bfP = ProbabilityDistributions.pValueF(bfF, dfBetween.toDouble(), df2BF)
                        welchRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Test" to "Brown-Forsythe"), mapOf("Statistic" to fmt3(bfF), "df1" to "$dfBetween", "df2" to fmt2(df2BF), "Sig." to ProbabilityDistributions.formatSig(bfP))))
                    }

                    if (contrastCoeffs.size >= gCount) {
                        val c = DoubleArray(gCount) { contrastCoeffs[it] }
                        val valC = (0 until gCount).sumOf { c[it] * means[it] }
                        val seEq = sqrt(msWithin * (0 until gCount).sumOf { (c[it] * c[it]) / ns[it] }).coerceAtLeast(1e-12)
                        val tEq = valC / seEq
                        val pEq = ProbabilityDistributions.pValueT(tEq, dfWithin.toDouble())
                        val varC = (0 until gCount).sumOf { (c[it] * c[it] * vars[it]) / ns[it] }.coerceAtLeast(1e-12)
                        val seUneq = sqrt(varC)
                        val tUneq = valC / seUneq
                        val dfUneq = ((varC * varC) / (0 until gCount).sumOf {
                            val term = (c[it] * c[it] * vars[it]) / ns[it]
                            (term * term) / (ns[it] - 1).coerceAtLeast(1)
                        }.coerceAtLeast(1e-12)).coerceAtLeast(1.0)
                        val pUneq = ProbabilityDistributions.pValueT(tUneq, dfUneq)
                        contrastRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Assumption" to "Assume equal variances"), mapOf("Contrast Value" to fmt3(valC), "Std. Error" to fmt3(seEq), "t" to fmt3(tEq), "df" to "$dfWithin", "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pEq))))
                        contrastRecs.add(PivotRecord(mapOf("Dependent" to dvLbl, "Assumption" to "Does not assume equal variances"), mapOf("Contrast Value" to fmt3(valC), "Std. Error" to fmt3(seUneq), "t" to fmt3(tUneq), "df" to fmt2(dfUneq), "Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pUneq))))
                    }

                    // Post-Hoc Pairwise Multiple Comparisons
                    if (postHocMethods.isNotEmpty()) {
                        val numPairs = gCount * (gCount - 1) / 2
                        for (method in postHocMethods) {
                            for (i in 0 until gCount) {
                                for (j in 0 until gCount) {
                                    if (i == j) continue
                                    val diff = means[i] - means[j]
                                    val unequalVar = !method.equalVariancesAssumed
                                    val sePair = if (unequalVar) {
                                        sqrt(vars[i] / ns[i] + vars[j] / ns[j]).coerceAtLeast(1e-12)
                                    } else {
                                        sqrt(msWithin * (1.0 / ns[i] + 1.0 / ns[j])).coerceAtLeast(1e-12)
                                    }
                                    val dfPair = if (unequalVar) {
                                        val a = vars[i] / ns[i]; val b = vars[j] / ns[j]
                                        ((a + b).pow(2) / ((a * a) / (ns[i] - 1).coerceAtLeast(1) + (b * b) / (ns[j] - 1).coerceAtLeast(1))).coerceAtLeast(1.0)
                                    } else dfWithin.toDouble()

                                    val tPair = abs(diff) / sePair
                                    val rawP = ProbabilityDistributions.pValueT(tPair, dfPair)
                                    val pAdj = when (method) {
                                        PostHocMethod.LSD -> rawP
                                        PostHocMethod.BONFERRONI -> (rawP * numPairs).coerceAtMost(1.0)
                                        PostHocMethod.SIDAK, PostHocMethod.TAMHANE_T2, PostHocMethod.DUNNETT_T3 ->
                                            (1.0 - (1.0 - rawP).pow(numPairs.coerceAtLeast(1))).coerceIn(rawP, 1.0)
                                        PostHocMethod.SCHEFFE -> {
                                            val fS = (tPair * tPair) / dfBetween
                                            ProbabilityDistributions.pValueF(fS, dfBetween.toDouble(), dfWithin.toDouble())
                                        }
                                        PostHocMethod.TUKEY, PostHocMethod.GAMES_HOWELL, PostHocMethod.DUNNETT_C -> {
                                            val qApprox = tPair * sqrt(2.0)
                                            val fEq = (qApprox * qApprox) / 2.0
                                            val pBase = ProbabilityDistributions.pValueF(fEq, 1.0, dfPair)
                                            (1.0 - (1.0 - pBase).pow(max(1.0, gCount * (gCount - 1) / 2.0 * 0.72))).coerceIn(rawP, 1.0)
                                        }
                                        PostHocMethod.SNK, PostHocMethod.DUNCAN -> {
                                            (1.0 - (1.0 - rawP).pow(max(1.0, gCount * 0.65))).coerceIn(rawP, 1.0)
                                        }
                                    }
                                    val star = if (pAdj < alpha) "*" else ""
                                    val mult = when (method) {
                                        PostHocMethod.BONFERRONI -> ProbabilityDistributions.tCritical(dfPair, alpha / numPairs.coerceAtLeast(1))
                                        PostHocMethod.SIDAK, PostHocMethod.TAMHANE_T2, PostHocMethod.DUNNETT_T3 ->
                                            ProbabilityDistributions.tCritical(dfPair, (1.0 - (1.0 - alpha).pow(1.0 / numPairs.coerceAtLeast(1))).coerceIn(1e-6, 0.5))
                                        PostHocMethod.SCHEFFE -> ProbabilityDistributions.tCritical(dfPair, alpha / gCount.coerceAtLeast(2))
                                        else -> ProbabilityDistributions.tCritical(dfPair, alpha)
                                    }
                                    postHocRecs.add(
                                        PivotRecord(
                                            dimensions = mapOf(
                                                "Dependent" to dvLbl,
                                                "Method" to method.label,
                                                "(I) Group" to validGroups[i].first,
                                                "(J) Group" to validGroups[j].first
                                            ),
                                            metrics = mapOf(
                                                "Mean Diff. (I-J)" to "${fmt3(diff)}$star",
                                                "Std. Error" to fmt3(sePair),
                                                "Sig." to ProbabilityDistributions.formatSig(pAdj),
                                                "$ciLbl CI Lo" to fmt3(diff - mult * sePair),
                                                "$ciLbl CI Hi" to fmt3(diff + mult * sePair)
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (includeMeansPlot) {
                        meanPlotCharts.add(
                            OutputNode.ChartNode(
                                label = "Means Plot (${dv.name})",
                                chartSpec = ChartSpec(
                                    chartType = ChartType.LINE,
                                    title = "Means of $dvLbl",
                                    xAxisLabel = factorVar.displayHeader(options.outputVarDisplay),
                                    yAxisLabel = "Mean of $dvLbl",
                                    categories = validGroups.map { it.first },
                                    series = listOf(ChartBarSeries("Mean", means.toList()))
                                )
                            )
                        )
                    }
                } finally {
                    validGroups.forEach { Arrays.fill(it.second, 0.0) }
                }
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Oneway ANOVA"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (descRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Descriptives", title = "Descriptives", allDimensions = listOf("Dependent", "Group"), rowDimensions = listOf("Dependent", "Group"), colDimensions = emptyList(), metricColumns = listOf("N", "Mean", "Std. Dev.", "Std. Error", "$ciLbl CI Lo", "$ciLbl CI Hi", "Min", "Max"), records = descRecs, tableLookStyle = look))
        }
        if (levRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Test of Homogeneity of Variances", title = "Test of Homogeneity of Variances", allDimensions = listOf("Dependent", "Method"), rowDimensions = listOf("Dependent", "Method"), colDimensions = emptyList(), metricColumns = listOf("Levene Statistic", "df1", "df2", "Sig."), records = levRecs, tableLookStyle = look))
        }
        nodes.add(OutputNode.PivotTableNode(label = "ANOVA", title = "ANOVA", allDimensions = listOf("Dependent", "Source"), rowDimensions = listOf("Dependent", "Source"), colDimensions = emptyList(), metricColumns = listOf("Sum of Squares", "df", "Mean Square", "F", "Sig.", "Decision (α)"), records = anovaRecs, tableLookStyle = look))
        if (esRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "ANOVA Effect Sizes", title = "ANOVA Effect Sizes", allDimensions = listOf("Dependent", "Effect Size"), rowDimensions = listOf("Dependent", "Effect Size"), colDimensions = emptyList(), metricColumns = listOf("Point Estimate", "$ciLbl CI Lower", "$ciLbl CI Upper"), records = esRecs, tableLookStyle = look))
        }
        if (welchRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Robust Tests of Equality of Means", title = "Robust Tests of Equality of Means", allDimensions = listOf("Dependent", "Test"), rowDimensions = listOf("Dependent", "Test"), colDimensions = emptyList(), metricColumns = listOf("Statistic", "df1", "df2", "Sig."), records = welchRecs, tableLookStyle = look))
        }
        if (contrastRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Contrast Tests", title = "Contrast Tests", allDimensions = listOf("Dependent", "Assumption"), rowDimensions = listOf("Dependent", "Assumption"), colDimensions = emptyList(), metricColumns = listOf("Contrast Value", "Std. Error", "t", "df", "Sig. (2-tailed)"), records = contrastRecs, tableLookStyle = look))
        }
        if (postHocRecs.isNotEmpty()) {
            nodes.add(OutputNode.PivotTableNode(label = "Multiple Comparisons", title = "Post Hoc Multiple Comparisons", footnote = "*. The mean difference is significant at the ${formatAlpha(alpha)} level.", allDimensions = listOf("Dependent", "Method", "(I) Group", "(J) Group"), rowDimensions = listOf("Dependent", "Method", "(I) Group", "(J) Group"), colDimensions = emptyList(), metricColumns = listOf("Mean Diff. (I-J)", "Std. Error", "Sig.", "$ciLbl CI Lo", "$ciLbl CI Hi"), records = postHocRecs, tableLookStyle = look))
        }
        nodes.addAll(meanPlotCharts)
        return OutputSection(title = "One-Way ANOVA", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 5. CORRELATIONS: BIVARIATE (PEARSON, SPEARMAN, KENDALL) & PARTIAL
    // -------------------------------------------------------------------------
    fun runBivariateCorrelation(
        dataset: Dataset,
        varNames: List<String>,
        coefficients: Set<CorrCoefficient>,
        twoTailed: Boolean,
        flagSignificant: Boolean,
        alpha: Double? = null,
        excludeListwise: Boolean? = null,
        includeDescriptives: Boolean = false,
        includeCovariances: Boolean = false,
        showLowerTriangleOnly: Boolean = false,
        showDiagonal: Boolean = true,
        estimateConfidenceIntervals: Boolean = false,
        ciLevel: Double? = null,
        pearsonBiasAdjustment: Boolean = false,
        spearmanCiMethod: SpearmanCiMethod = SpearmanCiMethod.FIELLER,
        options: AppOptions,
        syntaxUsed: String,
        withVarNames: List<String> = emptyList()
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val effCiLevel = (ciLevel ?: (1.0 - cleanAlpha)).coerceIn(0.50, 0.999)
        val ciAlpha = 1.0 - effCiLevel
        val ciLbl = ciPercentLabel(effCiLevel)
        val highSigAlpha = min(0.01, cleanAlpha / 5.0)
        val isListwise = excludeListwise ?: !options.defaultMissingPairwise
        val rowVars = varNames.mapNotNull { dataset.getVariable(it) }
        val isRectangular = withVarNames.isNotEmpty()
        val colVars = if (isRectangular) withVarNames.mapNotNull { dataset.getVariable(it) } else rowVars
        val allDistinctVars = (rowVars + colVars).distinctBy { it.name }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Correlations"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val colMap = allDistinctVars.associate { it.name to dataset.getNumericColumn(it.name) }
        val rowArrays = rowVars.map { colMap.getValue(it.name) }
        val colArrays = colVars.map { colMap.getValue(it.name) }
        val allArrays = allDistinctVars.map { colMap.getValue(it.name) }
        val rawActiveIdx = dataset.getActiveIndices()
        val activeIdx = if (isListwise && allArrays.size > 1) {
            rawActiveIdx.filter { rowIdx -> allArrays.all { col -> !col[rowIdx].isNaN() } }.toIntArray()
        } else rawActiveIdx
        val activeCount = activeIdx.size

        if (includeDescriptives && allDistinctVars.isNotEmpty()) {
            val descRecs = allDistinctVars.mapIndexed { i, v ->
                val col = allArrays[i]
                var cnt = 0; var sum = 0.0
                for (pos in 0 until activeCount) {
                    val x = col[activeIdx[pos]]
                    if (!x.isNaN()) { sum += x; cnt++ }
                }
                val mean = if (cnt > 0) sum / cnt else 0.0
                var ss = 0.0
                for (pos in 0 until activeCount) {
                    val x = col[activeIdx[pos]]
                    if (!x.isNaN()) ss += (x - mean) * (x - mean)
                }
                val sd = if (cnt >= 2) sqrt(ss / (cnt - 1)) else 0.0
                PivotRecord(mapOf("Variable" to v.displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(mean), "Std. Deviation" to fmt3(sd), "N" to "$cnt"))
            }
            nodes.add(OutputNode.PivotTableNode(label = "Descriptive Statistics", title = "Descriptive Statistics", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Deviation", "N"), records = descRecs, tableLookStyle = look))
        }

        val bufX = DoubleArray(activeCount)
        val bufY = DoubleArray(activeCount)
        val ciRecords = mutableListOf<PivotRecord>()
        try {
            val kRow = rowVars.size
            val kCol = colVars.size
            for (coef in coefficients) {
                val recs = mutableListOf<PivotRecord>()
                for (i in 0 until kRow) {
                    val viHeader = rowVars[i].displayHeader(options.outputVarDisplay)
                    val colI = rowArrays[i]
                    for (j in 0 until kCol) {
                        val sameVar = rowVars[i].name == colVars[j].name
                        val hideUpper = !isRectangular && showLowerTriangleOnly && j > i
                        val hideDiag = !showDiagonal && sameVar
                        if (hideDiag) continue
                        val vjHeader = colVars[j].displayHeader(options.outputVarDisplay)
                        val colJ = colArrays[j]
                        var n = 0
                        for (pos in 0 until activeCount) {
                            EngineCancellation.checkInterrupt(pos)
                            val rowIdx = activeIdx[pos]
                            val a = colI[rowIdx]
                            val b = colJ[rowIdx]
                            if (!a.isNaN() && !b.isNaN()) {
                                bufX[n] = a
                                bufY[n] = b
                                n++
                            }
                        }
                        val (rVal, pVal) = if (sameVar) {
                            1.0 to 0.0
                        } else if (n < 3) {
                            Double.NaN to Double.NaN
                        } else {
                            val xs = if (n == bufX.size) bufX else bufX.copyOf(n)
                            val ys = if (n == bufY.size) bufY else bufY.copyOf(n)
                            when (coef) {
                                CorrCoefficient.PEARSON -> {
                                    val r = pearson(xs, ys)
                                    val p = corrPValue(r, n, twoTailed)
                                    r to p
                                }
                                CorrCoefficient.SPEARMAN -> {
                                    val rx = averageRanks(xs)
                                    val ry = averageRanks(ys)
                                    val r = pearson(rx, ry)
                                    val p = corrPValue(r, n, twoTailed)
                                    Arrays.fill(rx, 0.0); Arrays.fill(ry, 0.0)
                                    r to p
                                }
                                CorrCoefficient.KENDALL -> kendallTauB(xs, ys, twoTailed)
                            }
                        }

                        val emitCiPair = if (isRectangular) !sameVar else (j < i)
                        if (estimateConfidenceIntervals && emitCiPair && n >= 4 && !rVal.isNaN() && abs(rVal) < 0.999999) {
                            val zCrit = ProbabilityDistributions.normalInv(1.0 - ciAlpha / 2.0)
                            val zr = 0.5 * kotlin.math.ln((1.0 + rVal) / (1.0 - rVal))
                            val biasCorr = if (coef == CorrCoefficient.PEARSON && pearsonBiasAdjustment) rVal / (2.0 * (n - 1).coerceAtLeast(1)) else 0.0
                            val seZ = when (coef) {
                                CorrCoefficient.PEARSON -> 1.0 / sqrt((n - 3).toDouble())
                                CorrCoefficient.SPEARMAN -> when (spearmanCiMethod) {
                                    SpearmanCiMethod.FIELLER -> sqrt(1.06 / (n - 3).toDouble())
                                    SpearmanCiMethod.BONETT_WRIGHT -> sqrt((1.0 + rVal * rVal / 2.0) / (n - 3).toDouble())
                                    SpearmanCiMethod.CARUSO_CLIFF -> sqrt(1.0 / (n - 3).toDouble())
                                }
                                CorrCoefficient.KENDALL -> sqrt((2.0 * (2.0 * n + 5.0)) / (9.0 * n * (n - 1.0)))
                            }
                            val (ciLo, ciHi) = if (coef == CorrCoefficient.KENDALL) {
                                (rVal - zCrit * seZ).coerceIn(-1.0, 1.0) to (rVal + zCrit * seZ).coerceIn(-1.0, 1.0)
                            } else {
                                val loZ = zr - biasCorr - zCrit * seZ
                                val hiZ = zr - biasCorr + zCrit * seZ
                                kotlin.math.tanh(loZ).coerceIn(-1.0, 1.0) to kotlin.math.tanh(hiZ).coerceIn(-1.0, 1.0)
                            }
                            ciRecords.add(
                                PivotRecord(
                                    dimensions = mapOf("Pair" to "${rowVars[i].name} - ${colVars[j].name}", "Coefficient" to coef.label),
                                    metrics = mapOf(
                                        "r" to fmt3(rVal),
                                        "$ciLbl CI Lower" to fmt3(ciLo),
                                        "$ciLbl CI Upper" to fmt3(ciHi),
                                        "N" to n.toString()
                                    )
                                )
                            )
                        }

                        if (hideUpper) {
                            recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Correlation"), mapOf("Value" to "")))
                            recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to if (twoTailed) "Sig. (2-tailed)" else "Sig. (1-tailed)"), mapOf("Value" to "")))
                            if (includeCovariances && coef == CorrCoefficient.PEARSON) {
                                recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Sum of Squares & Cross-prod"), mapOf("Value" to "")))
                                recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Covariance"), mapOf("Value" to "")))
                            }
                            recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "N"), mapOf("Value" to "")))
                            continue
                        }

                        val star = if (flagSignificant && !sameVar && !pVal.isNaN()) {
                            when {
                                pVal < highSigAlpha -> "**"
                                pVal < cleanAlpha -> "*"
                                else -> ""
                            }
                        } else ""
                        val rStr = if (sameVar) "1" else if (rVal.isNaN()) "." else "${fmt3(rVal)}$star"
                        val pStr = if (sameVar || pVal.isNaN()) "" else ProbabilityDistributions.formatSig(pVal)
                        recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Correlation"), mapOf("Value" to rStr)))
                        recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to if (twoTailed) "Sig. (2-tailed)" else "Sig. (1-tailed)"), mapOf("Value" to pStr)))
                        if (includeCovariances && coef == CorrCoefficient.PEARSON) {
                            var sx = 0.0; var sy = 0.0
                            for (idx in 0 until n) { sx += bufX[idx]; sy += bufY[idx] }
                            val mx = if (n > 0) sx / n else 0.0; val my = if (n > 0) sy / n else 0.0
                            var sxy = 0.0
                            for (idx in 0 until n) sxy += (bufX[idx] - mx) * (bufY[idx] - my)
                            val covVal = if (n >= 2) sxy / (n - 1) else Double.NaN
                            recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Sum of Squares & Cross-prod"), mapOf("Value" to if (n >= 2) fmt3(sxy) else ".")))
                            recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "Covariance"), mapOf("Value" to if (covVal.isNaN()) "." else fmt3(covVal))))
                        }
                        recs.add(PivotRecord(mapOf("Variable" to viHeader, "Column" to vjHeader, "Stat" to "N"), mapOf("Value" to n.toString())))
                    }
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "${coef.label} Correlations",
                        title = "${coef.label} Correlations (${if (isListwise) "Listwise" else "Pairwise"})",
                        footnote = if (flagSignificant) "**. Significant at ${formatAlpha(highSigAlpha)} level; *. Significant at ${formatAlpha(cleanAlpha)} level." else "",
                        allDimensions = listOf("Variable", "Stat", "Column"),
                        rowDimensions = listOf("Variable", "Stat"),
                        colDimensions = listOf("Column"),
                        metricColumns = listOf("Value"),
                        records = recs,
                        tableLookStyle = look
                    )
                )
            }
            if (ciRecords.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Confidence Intervals",
                        title = "Confidence Intervals ($ciLbl)",
                        subtitle = if (CorrCoefficient.SPEARMAN in coefficients) "Spearman variance method: ${spearmanCiMethod.label}" else "",
                        allDimensions = listOf("Pair", "Coefficient"),
                        rowDimensions = listOf("Pair", "Coefficient"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("r", "$ciLbl CI Lower", "$ciLbl CI Upper", "N"),
                        records = ciRecords,
                        tableLookStyle = look
                    )
                )
            }
        } finally {
            Arrays.fill(bufX, 0.0)
            Arrays.fill(bufY, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Correlations", nodes = nodes)
    }

    fun runPartialCorrelation(
        dataset: Dataset,
        varNames: List<String>,
        controlVarNames: List<String>,
        twoTailed: Boolean,
        alpha: Double? = null,
        includeDescriptives: Boolean = false,
        includeZeroOrder: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val allNames = (varNames + controlVarNames).distinct()
        val vars = allNames.mapNotNull { dataset.getVariable(it) }
        val activeRows = dataset.activeCases()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Partial Correlations"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val pMain = varNames.size
        val pCtrl = controlVarNames.size
        val m = vars.size
        if (pMain < 2 || pCtrl < 1) {
            nodes.add(OutputNode.TextNode(title = "Partial Correlation Warning", body = "Select at least 2 variables and 1 controlling variable."))
            return OutputSection(title = "Partial Correlations", nodes = nodes)
        }

        // Listwise valid matrix
        val rows = ArrayList<DoubleArray>(activeRows.size)
        val tmp = DoubleArray(m)
        try {
            for (r in activeRows) {
                var ok = true
                for (j in 0 until m) {
                    val raw = r[vars[j].name]
                    if (vars[j].isMissingValue(raw)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(raw)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) rows.add(tmp.copyOf())
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }
        val n = rows.size
        if (n <= pCtrl + 2) {
            rows.forEach { Arrays.fill(it, 0.0) }
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid cases (N=$n) for $pCtrl control variable(s)."))
            return OutputSection(title = "Partial Correlations", nodes = nodes)
        }

        val corr = DoubleArray(m * m)
        val means = DoubleArray(m)
        val sds = DoubleArray(m)
        var invCorr: DoubleArray? = null
        try {
            for (r in rows) for (j in 0 until m) means[j] += r[j]
            for (j in 0 until m) means[j] /= n
            for (r in rows) {
                for (i in 0 until m) {
                    val di = r[i] - means[i]
                    for (j in i until m) {
                        corr[i * m + j] += di * (r[j] - means[j])
                    }
                }
            }
            for (i in 0 until m) sds[i] = sqrt((corr[i * m + i] / (n - 1)).coerceAtLeast(1e-12))
            for (i in 0 until m) {
                for (j in i until m) {
                    val valR = (corr[i * m + j] / ((n - 1) * sds[i] * sds[j])).coerceIn(-1.0, 1.0)
                    corr[i * m + j] = valR; corr[j * m + i] = valR
                }
            }
            if (includeDescriptives) {
                val dRecs = (0 until m).map { i ->
                    PivotRecord(mapOf("Variable" to vars[i].displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(means[i]), "Std. Deviation" to fmt3(sds[i]), "N" to "$n"))
                }
                nodes.add(OutputNode.PivotTableNode(label = "Descriptive Statistics", title = "Descriptive Statistics", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Deviation", "N"), records = dRecs, tableLookStyle = look))
            }
            if (includeZeroOrder) {
                val zoRecs = mutableListOf<PivotRecord>()
                for (i in 0 until pMain) {
                    val vi = vars[i].displayHeader(options.outputVarDisplay)
                    for (j in 0 until pMain) {
                        val vj = vars[j].displayHeader(options.outputVarDisplay)
                        val r0 = corr[i * m + j]
                        val p0 = if (i == j) 0.0 else corrPValue(r0, n, twoTailed)
                        zoRecs.add(PivotRecord(mapOf("Variable" to vi, "Column" to vj, "Stat" to "Zero-order Corr."), mapOf("Value" to if (i == j) "1.000" else fmt3(r0))))
                        zoRecs.add(PivotRecord(mapOf("Variable" to vi, "Column" to vj, "Stat" to if (twoTailed) "Sig. (2-tailed)" else "Sig. (1-tailed)"), mapOf("Value" to if (i == j) "." else ProbabilityDistributions.formatSig(p0))))
                    }
                }
                nodes.add(OutputNode.PivotTableNode(label = "Zero-Order Correlations", title = "Zero-Order Correlations", allDimensions = listOf("Variable", "Stat", "Column"), rowDimensions = listOf("Variable", "Stat"), colDimensions = listOf("Column"), metricColumns = listOf("Value"), records = zoRecs, tableLookStyle = look))
            }
            invCorr = ProbabilityDistributions.invertMatrix(corr, m)
            if (invCorr == null) {
                nodes.add(OutputNode.TextNode(title = "Error", body = "Correlation matrix is singular (collinear control variables)."))
                return OutputSection(title = "Partial Correlations", nodes = nodes)
            }
            val df = n - pCtrl - 2
            val recs = mutableListOf<PivotRecord>()
            for (i in 0 until pMain) {
                val vi = vars[i].displayHeader(options.outputVarDisplay)
                for (j in 0 until pMain) {
                    val vj = vars[j].displayHeader(options.outputVarDisplay)
                    val pii = invCorr[i * m + i]; val pjj = invCorr[j * m + j]; val pij = invCorr[i * m + j]
                    val rPart = if (i == j) 1.0 else (-pij / sqrt((pii * pjj).coerceAtLeast(1e-12))).coerceIn(-1.0, 1.0)
                    val pVal = if (i == j) 0.0 else corrPValue(rPart, df + 2, twoTailed)
                    val star = if (i != j && pVal < cleanAlpha) "*" else ""
                    recs.add(PivotRecord(mapOf("Variable" to vi, "Column" to vj, "Stat" to "Correlation"), mapOf("Value" to if (i == j) "1.000" else "${fmt3(rPart)}$star")))
                    recs.add(PivotRecord(mapOf("Variable" to vi, "Column" to vj, "Stat" to if (twoTailed) "Sig. (2-tailed)" else "Sig. (1-tailed)"), mapOf("Value" to if (i == j) "." else ProbabilityDistributions.formatSig(pVal))))
                    recs.add(PivotRecord(mapOf("Variable" to vi, "Column" to vj, "Stat" to "df"), mapOf("Value" to if (i == j) "0" else "$df")))
                }
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Partial Correlations",
                    title = "Correlations (Controlling for: ${controlVarNames.joinToString()})",
                    footnote = "*. Significant at the ${formatAlpha(cleanAlpha)} level.",
                    allDimensions = listOf("Variable", "Stat", "Column"),
                    rowDimensions = listOf("Variable", "Stat"),
                    colDimensions = listOf("Column"),
                    metricColumns = listOf("Value"),
                    records = recs,
                    tableLookStyle = look
                )
            )
        } finally {
            rows.forEach { Arrays.fill(it, 0.0) }
            rows.clear()
            Arrays.fill(corr, 0.0)
            Arrays.fill(means, 0.0)
            Arrays.fill(sds, 0.0)
            invCorr?.let { Arrays.fill(it, 0.0) }
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Partial Correlations", nodes = nodes)
    }

    // Internal statistical math helpers
    fun extractNumericNullable(rows: List<Map<String, String>>, v: VariableDef): DoubleArray {
        val out = DoubleArray(rows.size) { Double.NaN }
        val name = v.name
        for (i in rows.indices) {
            EngineCancellation.checkInterrupt(i)
            val raw = rows[i][name]
            if (!v.isMissingValue(raw)) {
                com.example.model.toLocalizedDoubleOrNull(raw)?.let { out[i] = it }
            }
        }
        return out
    }

    fun pearson(x: DoubleArray, y: DoubleArray): Double {
        val n = x.size
        if (n < 2) return 0.0
        var sx = 0.0
        var sy = 0.0
        for (i in 0 until n) {
            sx += x[i]
            sy += y[i]
        }
        val mx = sx / n
        val my = sy / n
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            val dx = x[i] - mx; val dy = y[i] - my
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        return if (sxx > 1e-12 && syy > 1e-12) (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0) else 0.0
    }

    fun averageRanks(vals: DoubleArray): DoubleArray =
        EngineOptimizations.averageRanksWithTies(vals).first

    private fun kendallTauB(x: DoubleArray, y: DoubleArray, twoTailed: Boolean): Pair<Double, Double> =
        EngineOptimizations.kendallTauBFast(x, y, twoTailed)

    fun corrPValue(r: Double, n: Int, twoTailed: Boolean): Double {
        if (n <= 2) return 1.0
        if (abs(r) >= 1.0 - 1e-12) return 0.0
        val t = r * sqrt((n - 2).toDouble() / (1.0 - r * r))
        val p2 = ProbabilityDistributions.pValueT(t, (n - 2).toDouble())
        return if (twoTailed) p2 else p2 / 2.0
    }

    /** 4b. Compare Means > Means... (Subgroup Means with optional Layer 2, Cell Stats, ANOVA Table, Linearity & Measures of Association) */
    fun runCompareMeansSubgroups(
        dataset: Dataset,
        depVarNames: List<String>,
        groupVarName: String,
        alpha: Double? = null,
        includeAnova: Boolean = false,
        includeLinearity: Boolean = false,
        options: AppOptions,
        syntaxUsed: String,
        secondGroupVarName: String? = null,
        selectedStats: Set<String> = setOf("MEAN", "N", "STDDEV", "MEDIAN", "MIN", "MAX")
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val depVars = depVarNames.mapNotNull { dataset.getVariable(it) }
        val groupVar = dataset.getVariable(groupVarName)
            ?: return OutputSection(title = "Means", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Grouping variable not found.")))
        val layer2Var = secondGroupVarName?.takeIf { it.isNotBlank() && it != groupVarName }?.let { dataset.getVariable(it) }

        val statOrder = listOf(
            "MEAN" to "Mean",
            "N" to "N",
            "STDDEV" to "Std. Deviation",
            "MEDIAN" to "Median",
            "SEMEAN" to "Std. Error of Mean",
            "SUM" to "Sum",
            "MIN" to "Minimum",
            "MAX" to "Maximum",
            "RANGE" to "Range",
            "VARIANCE" to "Variance"
        )
        val activeStatPairs = statOrder.filter { it.first in selectedStats }
            .ifEmpty { listOf("MEAN" to "Mean", "N" to "N", "STDDEV" to "Std. Deviation") }
        val metricCols = activeStatPairs.map { it.second }

        fun buildCellMetrics(rawVals: List<Double>): Map<String, String> {
            val arr = rawVals.toDoubleArray()
            Arrays.sort(arr)
            val n = arr.size
            val sum = arr.sum()
            val mean = if (n > 0) sum / n else 0.0
            var m2 = 0.0
            for (v in arr) m2 += (v - mean) * (v - mean)
            val variance = if (n >= 2) m2 / (n - 1) else Double.NaN
            val sd = if (!variance.isNaN()) sqrt(variance) else Double.NaN
            val seMean = if (!sd.isNaN()) sd / sqrt(n.toDouble()) else Double.NaN
            val med = percentile(arr, 0.5)
            val minV = arr.first()
            val maxV = arr.last()
            val out = LinkedHashMap<String, String>(activeStatPairs.size)
            for ((code, colName) in activeStatPairs) {
                out[colName] = when (code) {
                    "MEAN" -> fmt3(mean)
                    "N" -> n.toString()
                    "STDDEV" -> if (sd.isNaN()) "." else fmt3(sd)
                    "MEDIAN" -> fmt3(med)
                    "SEMEAN" -> if (seMean.isNaN()) "." else fmt3(seMean)
                    "SUM" -> fmt2(sum)
                    "MIN" -> fmt2(minV)
                    "MAX" -> fmt2(maxV)
                    "RANGE" -> fmt2(maxV - minV)
                    "VARIANCE" -> if (variance.isNaN()) "." else fmt3(variance)
                    else -> "."
                }
            }
            return out
        }

        val activeRows = dataset.activeCases()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Means"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val summaryRecs = mutableListOf<PivotRecord>()
        val reportRecs = mutableListOf<PivotRecord>()
        val anovaRecs = mutableListOf<PivotRecord>()
        val assocRecs = mutableListOf<PivotRecord>()

        try {
            for (dv in depVars) {
                EngineCancellation.checkInterrupt(0)
                val dvHeader = dv.displayHeader(options.outputVarDisplay)
                val gvHeader = groupVar.displayHeader(options.outputVarDisplay)
                val l2Header = layer2Var?.displayHeader(options.outputVarDisplay)
                val pairLabel = if (l2Header != null) "$dvHeader * $gvHeader * $l2Header" else "$dvHeader * $gvHeader"

                data class SubBucket(val rawKey: String, val label: String, val xCode: Double?, val vals: MutableList<Double> = mutableListOf())
                data class GroupBucket(
                    val rawKey: String,
                    val label: String,
                    val xCode: Double?,
                    val vals: MutableList<Double> = mutableListOf(),
                    val subBuckets: LinkedHashMap<String, SubBucket> = linkedMapOf()
                )
                val buckets = linkedMapOf<String, GroupBucket>()
                var includedN = 0
                for (idx in activeRows.indices) {
                    EngineCancellation.checkInterrupt(idx)
                    val row = activeRows[idx]
                    val gRaw = row[groupVar.name]
                    val dRaw = row[dv.name]
                    val l2Raw = layer2Var?.let { row[it.name] }
                    if (groupVar.isMissingValue(gRaw) || dv.isMissingValue(dRaw)) continue
                    if (layer2Var != null && layer2Var.isMissingValue(l2Raw)) continue
                    val dVal = com.example.model.toLocalizedDoubleOrNull(dRaw) ?: continue
                    val gKey = gRaw.orEmpty().trim()
                    val b = buckets.getOrPut(gKey) {
                        GroupBucket(
                            rawKey = gKey,
                            label = groupVar.formatValue(gKey, true),
                            xCode = com.example.model.toLocalizedDoubleOrNull(gKey)
                        )
                    }
                    b.vals.add(dVal)
                    if (layer2Var != null) {
                        val sKey = l2Raw.orEmpty().trim()
                        val sb = b.subBuckets.getOrPut(sKey) {
                            SubBucket(
                                rawKey = sKey,
                                label = layer2Var.formatValue(sKey, true),
                                xCode = com.example.model.toLocalizedDoubleOrNull(sKey)
                            )
                        }
                        sb.vals.add(dVal)
                    }
                    includedN++
                }
                val totalN = activeRows.size
                val excludedN = totalN - includedN
                summaryRecs.add(
                    PivotRecord(
                        dimensions = mapOf("Case Summary" to pairLabel),
                        metrics = mapOf(
                            "Included N" to includedN.toString(),
                            "Included %" to "${fmt1(if (totalN > 0) includedN * 100.0 / totalN else 0.0)}%",
                            "Excluded N" to excludedN.toString(),
                            "Excluded %" to "${fmt1(if (totalN > 0) excludedN * 100.0 / totalN else 0.0)}%",
                            "Total N" to totalN.toString()
                        )
                    )
                )
                if (buckets.isEmpty()) continue

                val orderedBuckets = if (groupVar.type.isNumericLike) {
                    buckets.values.sortedWith(compareBy({ it.xCode ?: Double.MAX_VALUE }, { it.label }))
                } else {
                    buckets.values.sortedBy { it.label }
                }

                val allVals = ArrayList<Double>(includedN)
                orderedBuckets.forEach { b ->
                    if (layer2Var != null) {
                        val orderedSubs = if (layer2Var.type.isNumericLike) {
                            b.subBuckets.values.sortedWith(compareBy({ it.xCode ?: Double.MAX_VALUE }, { it.label }))
                        } else {
                            b.subBuckets.values.sortedBy { it.label }
                        }
                        orderedSubs.forEach { sb ->
                            reportRecs.add(
                                PivotRecord(
                                    dimensions = mapOf("Dependent" to dvHeader, "Group" to b.label, "Layer 2" to sb.label),
                                    metrics = buildCellMetrics(sb.vals)
                                )
                            )
                        }
                        reportRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvHeader, "Group" to b.label, "Layer 2" to "Total"),
                                metrics = buildCellMetrics(b.vals)
                            )
                        )
                    } else {
                        reportRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvHeader, "Group" to b.label),
                                metrics = buildCellMetrics(b.vals)
                            )
                        )
                    }
                    allVals.addAll(b.vals)
                }

                val allArr = allVals.toDoubleArray()
                val grandMean = allArr.average()
                var ssTotal = 0.0
                for (v in allArr) ssTotal += (v - grandMean) * (v - grandMean)
                reportRecs.add(
                    PivotRecord(
                        dimensions = if (layer2Var != null) {
                            mapOf("Dependent" to dvHeader, "Group" to "Total", "Layer 2" to "")
                        } else {
                            mapOf("Dependent" to dvHeader, "Group" to "Total")
                        },
                        metrics = buildCellMetrics(allVals),
                        isTotalRow = true
                    )
                )

                val k = orderedBuckets.size
                if ((includeAnova || includeLinearity) && k >= 2 && allArr.size > k) {
                    var ssBetween = 0.0
                    var ssWithin = 0.0
                    orderedBuckets.forEach { b ->
                        val bm = b.vals.average()
                        ssBetween += b.vals.size * (bm - grandMean) * (bm - grandMean)
                        for (v in b.vals) ssWithin += (v - bm) * (v - bm)
                    }
                    val dfBetween = k - 1
                    val dfWithin = allArr.size - k
                    val msBetween = ssBetween / dfBetween
                    val msWithin = (ssWithin / dfWithin).coerceAtLeast(1e-12)
                    val fComb = msBetween / msWithin
                    val pComb = ProbabilityDistributions.pValueF(fComb, dfBetween.toDouble(), dfWithin.toDouble())
                    anovaRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Dependent" to dvHeader, "Source" to "Between Groups (Combined)"),
                            metrics = mapOf(
                                "Sum of Squares" to fmt3(ssBetween),
                                "df" to "$dfBetween",
                                "Mean Square" to fmt3(msBetween),
                                "F" to fmt3(fComb),
                                "Sig." to ProbabilityDistributions.formatSig(pComb),
                                "Decision (α)" to decisionLabel(pComb, cleanAlpha)
                            )
                        )
                    )

                    val allNumericCodes = orderedBuckets.all { it.xCode != null }
                    var pearsonR = 0.0
                    if (includeLinearity && allNumericCodes && k >= 3) {
                        var sumX = 0.0
                        orderedBuckets.forEach { sumX += (it.xCode ?: 0.0) * it.vals.size }
                        val meanX = sumX / allArr.size
                        var sxx = 0.0
                        var sxy = 0.0
                        orderedBuckets.forEach { b ->
                            val dx = (b.xCode ?: 0.0) - meanX
                            sxx += b.vals.size * dx * dx
                            for (v in b.vals) sxy += dx * (v - grandMean)
                        }
                        pearsonR = if (sxx > 1e-12 && ssTotal > 1e-12) (sxy / sqrt(sxx * ssTotal)).coerceIn(-1.0, 1.0) else 0.0
                        val ssLin = if (sxx > 1e-12) (sxy * sxy) / sxx else 0.0
                        val ssDev = (ssBetween - ssLin).coerceAtLeast(0.0)
                        val fLin = ssLin / msWithin
                        val pLin = ProbabilityDistributions.pValueF(fLin, 1.0, dfWithin.toDouble())
                        val dfDev = (k - 2).coerceAtLeast(1)
                        val msDev = ssDev / dfDev
                        val fDev = msDev / msWithin
                        val pDev = ProbabilityDistributions.pValueF(fDev, dfDev.toDouble(), dfWithin.toDouble())
                        anovaRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvHeader, "Source" to "Linearity"),
                                metrics = mapOf(
                                    "Sum of Squares" to fmt3(ssLin),
                                    "df" to "1",
                                    "Mean Square" to fmt3(ssLin),
                                    "F" to fmt3(fLin),
                                    "Sig." to ProbabilityDistributions.formatSig(pLin),
                                    "Decision (α)" to decisionLabel(pLin, cleanAlpha)
                                )
                            )
                        )
                        anovaRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent" to dvHeader, "Source" to "Deviation from Linearity"),
                                metrics = mapOf(
                                    "Sum of Squares" to fmt3(ssDev),
                                    "df" to "$dfDev",
                                    "Mean Square" to fmt3(msDev),
                                    "F" to fmt3(fDev),
                                    "Sig." to ProbabilityDistributions.formatSig(pDev),
                                    "Decision (α)" to decisionLabel(pDev, cleanAlpha)
                                )
                            )
                        )
                    } else if (allNumericCodes) {
                        var sumX = 0.0
                        orderedBuckets.forEach { sumX += (it.xCode ?: 0.0) * it.vals.size }
                        val meanX = sumX / allArr.size
                        var sxx = 0.0; var sxy = 0.0
                        orderedBuckets.forEach { b ->
                            val dx = (b.xCode ?: 0.0) - meanX
                            sxx += b.vals.size * dx * dx
                            for (v in b.vals) sxy += dx * (v - grandMean)
                        }
                        pearsonR = if (sxx > 1e-12 && ssTotal > 1e-12) (sxy / sqrt(sxx * ssTotal)).coerceIn(-1.0, 1.0) else 0.0
                    }

                    anovaRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Dependent" to dvHeader, "Source" to "Within Groups"),
                            metrics = mapOf("Sum of Squares" to fmt3(ssWithin), "df" to "$dfWithin", "Mean Square" to fmt3(msWithin), "F" to "", "Sig." to "", "Decision (α)" to "")
                        )
                    )
                    anovaRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Dependent" to dvHeader, "Source" to "Total"),
                            metrics = mapOf("Sum of Squares" to fmt3(ssTotal), "df" to "${allArr.size - 1}", "Mean Square" to "", "F" to "", "Sig." to "", "Decision (α)" to ""),
                            isTotalRow = true
                        )
                    )

                    val etaSq = if (ssTotal > 1e-12) (ssBetween / ssTotal).coerceIn(0.0, 1.0) else 0.0
                    val eta = sqrt(etaSq)
                    assocRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Pair" to pairLabel),
                            metrics = mapOf(
                                "R" to if (allNumericCodes) fmt3(pearsonR) else ".",
                                "R Squared" to if (allNumericCodes) fmt3(pearsonR * pearsonR) else ".",
                                "Eta" to fmt3(eta),
                                "Eta Squared" to fmt3(etaSq)
                            )
                        )
                    )
                }
            }
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }

        if (summaryRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Case Processing Summary",
                    title = "Case Processing Summary",
                    allDimensions = listOf("Case Summary"),
                    rowDimensions = listOf("Case Summary"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Included N", "Included %", "Excluded N", "Excluded %", "Total N"),
                    records = summaryRecs,
                    tableLookStyle = look
                )
            )
        }
        if (reportRecs.isNotEmpty()) {
            val dims = if (layer2Var != null) listOf("Dependent", "Group", "Layer 2") else listOf("Dependent", "Group")
            val subtitleStr = if (layer2Var != null) {
                "Factors: ${groupVar.displayHeader(options.outputVarDisplay)} × ${layer2Var.displayHeader(options.outputVarDisplay)}"
            } else ""
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Report",
                    title = if (layer2Var != null) {
                        "Report: Means by ${groupVar.displayHeader(options.outputVarDisplay)} * ${layer2Var.displayHeader(options.outputVarDisplay)}"
                    } else {
                        "Report: Means by ${groupVar.displayHeader(options.outputVarDisplay)}"
                    },
                    subtitle = subtitleStr,
                    allDimensions = dims,
                    rowDimensions = dims,
                    colDimensions = emptyList(),
                    metricColumns = metricCols,
                    records = reportRecs,
                    tableLookStyle = look
                )
            )
        }
        if (anovaRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "ANOVA Table",
                    title = "ANOVA Table",
                    allDimensions = listOf("Dependent", "Source"),
                    rowDimensions = listOf("Dependent", "Source"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Sum of Squares", "df", "Mean Square", "F", "Sig.", "Decision (α)"),
                    records = anovaRecs,
                    tableLookStyle = look
                )
            )
        }
        if (assocRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Measures of Association",
                    title = "Measures of Association",
                    allDimensions = listOf("Pair"),
                    rowDimensions = listOf("Pair"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("R", "R Squared", "Eta", "Eta Squared"),
                    records = assocRecs,
                    tableLookStyle = look
                )
            )
        }
        return OutputSection(title = "Means", nodes = nodes)
    }

    private fun fmt1(v: Double) = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = com.example.model.formatCleanDecimal(v, 3)
}
