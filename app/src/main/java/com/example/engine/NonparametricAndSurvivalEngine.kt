package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.Dataset
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.VariableDef
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object NonparametricAndSurvivalEngine {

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

    private fun percentileSorted(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val pos = p * (sorted.size - 1)
        val lo = pos.toInt().coerceIn(0, sorted.lastIndex)
        val hi = (lo + 1).coerceIn(0, sorted.lastIndex)
        val frac = pos - lo
        return sorted[lo] + frac * (sorted[hi] - sorted[lo])
    }

    /** 1. One-Sample Chi-Square Goodness-of-Fit Test */
    fun runChiSquareGoodnessOfFit(
        dataset: Dataset,
        varNames: List<String>,
        expectedCustom: Map<String, Double> = emptyMap(),
        alpha: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val rows = dataset.activeCases()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "NPar Tests — Chi-Square"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val testRecords = mutableListOf<PivotRecord>()
        var anyRun = false

        varNames.mapNotNull { dataset.getVariable(it) }.forEach { v ->
            val counts = linkedMapOf<String, Int>()
            var rIdx = 0
            for (r in rows) {
                EngineCancellation.checkInterrupt(rIdx++)
                val raw = r[v.name]
                if (!v.isMissingValue(raw)) {
                    val key = raw.orEmpty().trim()
                    counts[key] = (counts[key] ?: 0) + 1
                }
            }
            if (counts.size < 2) return@forEach
            anyRun = true

            val totalN = counts.values.sum().toDouble()
            val k = counts.size
            val sortedKeys = if (v.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(counts.keys) else counts.keys.sorted()
            val freqRecords = mutableListOf<PivotRecord>()
            val customSum = if (expectedCustom.isNotEmpty()) sortedKeys.sumOf { expectedCustom[it] ?: 0.0 } else 0.0
            var chi2 = 0.0

            sortedKeys.forEach { key ->
                val obs = counts[key] ?: 0
                val expVal = if (customSum > 0.0) {
                    totalN * ((expectedCustom[key] ?: 0.0) / customSum)
                } else {
                    totalN / k
                }.coerceAtLeast(1e-9)
                val resid = obs - expVal
                chi2 += (resid * resid) / expVal
                freqRecords.add(
                    PivotRecord(
                        mapOf("Category" to v.formatValue(key, true)),
                        mapOf(
                            "Observed N" to obs.toString(),
                            "Expected N" to fmt1(expVal),
                            "Residual" to fmt1(resid)
                        )
                    )
                )
            }
            freqRecords.add(
                PivotRecord(
                    mapOf("Category" to "Total"),
                    mapOf("Observed N" to totalN.toInt().toString(), "Expected N" to "", "Residual" to ""),
                    isTotalRow = true
                )
            )

            val hdr = v.displayHeader(options.outputVarDisplay)
            nodes.add(
                OutputNode.PivotTableNode(
                    label = hdr,
                    title = hdr,
                    allDimensions = listOf("Category"),
                    rowDimensions = listOf("Category"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Observed N", "Expected N", "Residual"),
                    records = freqRecords,
                    tableLookStyle = look
                )
            )
            val df = k - 1
            val p = ProbabilityDistributions.pValueChiSquare(chi2, df.toDouble())
            val cramerV = sqrt((chi2 / (totalN * df.coerceAtLeast(1))).coerceAtLeast(0.0))
            testRecords.add(
                PivotRecord(
                    mapOf("Statistic" to "Chi-Square", "Variable" to hdr),
                    mapOf("Value" to fmt3(chi2))
                )
            )
            testRecords.add(
                PivotRecord(
                    mapOf("Statistic" to "df", "Variable" to hdr),
                    mapOf("Value" to df.toString())
                )
            )
            testRecords.add(
                PivotRecord(
                    mapOf("Statistic" to "Asymp. Sig.", "Variable" to hdr),
                    mapOf("Value" to ProbabilityDistributions.formatSig(p))
                )
            )
            testRecords.add(
                PivotRecord(
                    mapOf("Statistic" to "Effect Size (Cramér's V)", "Variable" to hdr),
                    mapOf("Value" to fmt3(cramerV))
                )
            )
            testRecords.add(
                PivotRecord(
                    mapOf("Statistic" to "Decision (α)", "Variable" to hdr),
                    mapOf("Value" to decisionLabel(p, cleanAlpha))
                )
            )
        }

        if (anyRun) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Test Statistics",
                    title = "Test Statistics",
                    allDimensions = listOf("Statistic", "Variable"),
                    rowDimensions = listOf("Statistic"),
                    colDimensions = listOf("Variable"),
                    metricColumns = listOf("Value"),
                    records = testRecords,
                    tableLookStyle = look
                )
            )
        } else {
            nodes.add(OutputNode.TextNode(title = "Notice", body = "Each variable requires at least 2 observed categories."))
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Chi-Square Goodness-of-Fit Test", nodes = nodes)
    }

    /** 2. Binomial Test */
    fun runBinomialTest(
        dataset: Dataset,
        varNames: List<String>,
        cutPoint: Double? = null,
        testProportion: Double = 0.5,
        alpha: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val rows = dataset.activeCases()
        val p0 = testProportion.coerceIn(0.01, 0.99)
        val records = mutableListOf<PivotRecord>()

        varNames.mapNotNull { dataset.getVariable(it) }.forEach { v ->
            val hdr = v.displayHeader(options.outputVarDisplay)
            val validRaw = rows.mapNotNull { r ->
                val raw = r[v.name]
                if (v.isMissingValue(raw)) null else raw.orEmpty().trim()
            }
            if (validRaw.isEmpty()) return@forEach

            var g1Label = ""
            var g2Label = ""
            var n1 = 0
            var n2 = 0

            if (cutPoint != null && v.type.isNumericLike) {
                g1Label = "<= ${fmt2(cutPoint)}"
                g2Label = "> ${fmt2(cutPoint)}"
                validRaw.forEach { s ->
                    val d = com.example.model.toLocalizedDoubleOrNull(s) ?: return@forEach
                    if (d <= cutPoint) n1++ else n2++
                }
            } else {
                val distinct = validRaw.distinct()
                val k1 = distinct.firstOrNull().orEmpty()
                val k2 = distinct.getOrNull(1) ?: "Other"
                g1Label = v.formatValue(k1, true)
                g2Label = v.formatValue(k2, true)
                validRaw.forEach { s ->
                    if (s == k1) n1++ else n2++
                }
            }
            val tot = n1 + n2
            if (tot == 0) return@forEach
            val obsProp1 = n1.toDouble() / tot
            val obsProp2 = n2.toDouble() / tot
            val pExact = ProbabilityDistributions.pValueBinomialExact(n1, tot, p0)

            records.add(
                PivotRecord(
                    mapOf("Variable" to hdr, "Group" to "Group 1"),
                    mapOf(
                        "Category" to g1Label,
                        "N" to n1.toString(),
                        "Observed Prop." to fmt2(obsProp1),
                        "Test Prop." to fmt2(p0),
                        "Exact Sig. (2-tailed)" to ProbabilityDistributions.formatSig(pExact),
                        "Decision (α)" to decisionLabel(pExact, cleanAlpha)
                    )
                )
            )
            records.add(
                PivotRecord(
                    mapOf("Variable" to hdr, "Group" to "Group 2"),
                    mapOf(
                        "Category" to g2Label,
                        "N" to n2.toString(),
                        "Observed Prop." to fmt2(obsProp2),
                        "Test Prop." to "",
                        "Exact Sig. (2-tailed)" to "",
                        "Decision (α)" to ""
                    )
                )
            )
            records.add(
                PivotRecord(
                    mapOf("Variable" to hdr, "Group" to "Total"),
                    mapOf(
                        "Category" to "",
                        "N" to tot.toString(),
                        "Observed Prop." to "1.00",
                        "Test Prop." to "",
                        "Exact Sig. (2-tailed)" to "",
                        "Decision (α)" to ""
                    ),
                    isTotalRow = true
                )
            )
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "NPar Tests — Binomial"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Binomial Test",
                title = "Binomial Test",
                allDimensions = listOf("Variable", "Group"),
                rowDimensions = listOf("Variable", "Group"),
                colDimensions = emptyList(),
                metricColumns = listOf("Category", "N", "Observed Prop.", "Test Prop.", "Exact Sig. (2-tailed)", "Decision (α)"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Binomial Test", nodes = nodes)
    }

    /** 3. Runs Test */
    fun runRunsTest(
        dataset: Dataset,
        varNames: List<String>,
        cutMode: String = "Median", // "Median", "Mean", "Mode", "Custom"
        customCut: Double? = null,
        alpha: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val rows = dataset.activeCases()
        val records = mutableListOf<PivotRecord>()

        varNames.mapNotNull { dataset.getVariable(it) }.forEach { v ->
            val hdr = v.displayHeader(options.outputVarDisplay)
            val vals = extractNumericList(rows, v)
            val n = vals.size
            if (n < 3) return@forEach

            val sorted = vals.sorted()
            val cut = when (cutMode) {
                "Mean" -> vals.average()
                "Mode" -> vals.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: vals.average()
                "Custom" -> customCut ?: sorted[n / 2]
                else -> if (n % 2 == 1) sorted[n / 2] else 0.5 * (sorted[n / 2 - 1] + sorted[n / 2])
            }

            var nLess = 0
            var nGeq = 0
            var runs = 0
            var prevAbove: Boolean? = null
            for (x in vals) {
                val above = x >= cut
                if (above) nGeq++ else nLess++
                if (prevAbove == null || above != prevAbove) {
                    runs++
                    prevAbove = above
                }
            }
            val denom = n.toDouble() * n.toDouble() * (n - 1).coerceAtLeast(1)
            val expRuns = 1.0 + (2.0 * nLess * nGeq) / n
            val varRuns = (2.0 * nLess * nGeq * (2.0 * nLess * nGeq - n)) / denom.coerceAtLeast(1.0)
            val sdRuns = sqrt(varRuns.coerceAtLeast(1e-12))
            val z = if (nLess > 0 && nGeq > 0 && sdRuns > 0.0) (runs - expRuns) / sdRuns else 0.0
            val p = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(z)))

            val entries = listOf(
                "Test Value ($cutMode)" to fmt4(cut),
                "Cases < Test Value" to nLess.toString(),
                "Cases >= Test Value" to nGeq.toString(),
                "Total Cases" to n.toString(),
                "Number of Runs" to runs.toString(),
                "Z" to fmt3(z),
                "Asymp. Sig. (2-tailed)" to ProbabilityDistributions.formatSig(p),
                "Decision (α)" to decisionLabel(p, cleanAlpha)
            )
            entries.forEach { (st, vl) ->
                records.add(PivotRecord(mapOf("Statistic" to st, "Variable" to hdr), mapOf("Value" to vl)))
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "NPar Tests — Runs Test"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Runs Test",
                title = "Runs Test",
                allDimensions = listOf("Statistic", "Variable"),
                rowDimensions = listOf("Statistic"),
                colDimensions = listOf("Variable"),
                metricColumns = listOf("Value"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Runs Test", nodes = nodes)
    }

    /** 4. One-Sample Kolmogorov-Smirnov Test */
    fun runOneSampleKS(
        dataset: Dataset,
        varNames: List<String>,
        distribution: String = "Normal", // "Normal", "Uniform", "Exponential", "Poisson"
        alpha: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val rows = dataset.activeCases()
        val records = mutableListOf<PivotRecord>()

        varNames.mapNotNull { dataset.getVariable(it) }.forEach { v ->
            val hdr = v.displayHeader(options.outputVarDisplay)
            val vals = extractNumericList(rows, v)
            val n = vals.size
            if (n < 3) return@forEach

            val buf = DoubleArray(n) { vals[it] }
            try {
                Arrays.sort(buf)
                val mean = buf.average()
                var ss = 0.0
                for (x in buf) ss += (x - mean) * (x - mean)
                val sd = sqrt(ss / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)
                val minV = buf.first()
                val maxV = buf.last().let { if (it == minV) minV + 1.0 else it }

                var maxPos = 0.0
                var maxNeg = 0.0
                for (i in 0 until n) {
                    val x = buf[i]
                    val cdf = when (distribution) {
                        "Uniform" -> ((x - minV) / (maxV - minV)).coerceIn(0.0, 1.0)
                        "Exponential" -> if (x <= 0.0) 0.0 else 1.0 - exp(-x / mean.coerceAtLeast(1e-9))
                        "Poisson" -> {
                            val lambda = mean.coerceAtLeast(0.01)
                            val kInt = x.toInt().coerceAtLeast(0)
                            1.0 - ProbabilityDistributions.regularizedIncompleteGammaQ((kInt + 1).toDouble(), lambda)
                        }
                        else -> ProbabilityDistributions.normalCdf((x - mean) / sd)
                    }
                    val dPos = (i + 1).toDouble() / n - cdf
                    val dNeg = cdf - i.toDouble() / n
                    if (dPos > maxPos) maxPos = dPos
                    if (dNeg > maxNeg) maxNeg = dNeg
                }
                val dAbs = max(maxPos, maxNeg)
                val z = sqrt(n.toDouble()) * dAbs
                val p = ProbabilityDistributions.pValueKS(z)

                val pLabel1 = when (distribution) {
                    "Uniform" -> "Minimum: ${fmt2(minV)}"
                    "Exponential", "Poisson" -> "Mean: ${fmt4(mean)}"
                    else -> "Mean: ${fmt4(mean)}"
                }
                val pLabel2 = when (distribution) {
                    "Uniform" -> "Maximum: ${fmt2(maxV)}"
                    "Normal" -> "Std. Deviation: ${fmt4(sd)}"
                    else -> "-"
                }

                listOf(
                    "N" to n.toString(),
                    "Test Distribution" to distribution,
                    "Parameter A" to pLabel1,
                    "Parameter B" to pLabel2,
                    "Most Extreme Absolute" to fmt3(dAbs),
                    "Most Extreme Positive" to fmt3(maxPos),
                    "Most Extreme Negative" to fmt3(-maxNeg),
                    "Kolmogorov-Smirnov Z" to fmt3(z),
                    "Asymp. Sig. (2-tailed)" to ProbabilityDistributions.formatSig(p),
                    "Decision (α)" to decisionLabel(p, cleanAlpha)
                ).forEach { (st, vl) ->
                    records.add(PivotRecord(mapOf("Statistic" to st, "Variable" to hdr), mapOf("Value" to vl)))
                }
            } finally {
                Arrays.fill(buf, 0.0)
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "One-Sample Kolmogorov-Smirnov Test"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "One-Sample K-S Test",
                title = "One-Sample Kolmogorov-Smirnov Test",
                allDimensions = listOf("Statistic", "Variable"),
                rowDimensions = listOf("Statistic"),
                colDimensions = listOf("Variable"),
                metricColumns = listOf("Value"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "One-Sample K-S Test", nodes = nodes)
    }

    /** 5. Two Independent Samples (Mann-Whitney U, Wilcoxon W, K-S Z, Wald-Wolfowitz) */
    fun runTwoIndependentSamples(
        dataset: Dataset,
        testVarNames: List<String>,
        groupVarName: String,
        group1Val: String,
        group2Val: String,
        includeMannWhitney: Boolean = true,
        includeKS: Boolean = false,
        includeWaldWolfowitz: Boolean = false,
        alpha: Double? = null,
        includeDescriptivesQuartiles: Boolean = false,
        includeEffectSize: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val gVar = dataset.getVariable(groupVarName)
            ?: return OutputSection(title = "2 Independent Samples", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Grouping variable not found.")))
        val rows = dataset.activeCases()
        val g1Label = gVar.formatValue(group1Val, true)
        val g2Label = gVar.formatValue(group2Val, true)

        val descRecs = mutableListOf<PivotRecord>()
        val rankRecords = mutableListOf<PivotRecord>()
        val statRecords = mutableListOf<PivotRecord>()

        testVarNames.mapNotNull { dataset.getVariable(it) }.forEach { tv ->
            val hdr = tv.displayHeader(options.outputVarDisplay)
            val list1 = mutableListOf<Double>()
            val list2 = mutableListOf<Double>()
            var rIdx = 0
            for (r in rows) {
                EngineCancellation.checkInterrupt(rIdx++)
                val gv = r[gVar.name]?.trim().orEmpty()
                val raw = r[tv.name]
                if (gVar.isMissingValue(gv) || tv.isMissingValue(raw)) continue
                val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: continue
                if (matchesGroup(gv, group1Val)) list1.add(d)
                else if (matchesGroup(gv, group2Val)) list2.add(d)
            }
            val n1 = list1.size
            val n2 = list2.size
            if (n1 == 0 || n2 == 0) return@forEach
            val nTot = n1 + n2

            // Pooled ranks with tie correction using primitive arrays + index sort
            val pooledVals = DoubleArray(nTot)
            val pooledGrp = IntArray(nTot)
            for (idx in 0 until n1) {
                pooledVals[idx] = list1[idx]
                pooledGrp[idx] = 1
            }
            for (idx in 0 until n2) {
                pooledVals[n1 + idx] = list2[idx]
                pooledGrp[n1 + idx] = 2
            }
            val order = Array(nTot) { it }
            Arrays.sort(order) { a, b -> pooledVals[a].compareTo(pooledVals[b]) }

            var rankSum1 = 0.0
            var rankSum2 = 0.0
            var tieCorrection = 0.0
            var i = 0
            while (i < nTot) {
                EngineCancellation.checkInterrupt(i)
                var j = i + 1
                while (j < nTot && pooledVals[order[j]] == pooledVals[order[i]]) j++
                val tCount = j - i
                val avgRank = 0.5 * ((i + 1) + j)
                if (tCount > 1) {
                    val tc = tCount.toDouble()
                    tieCorrection += tc * tc * tc - tc
                }
                for (k in i until j) {
                    if (pooledGrp[order[k]] == 1) rankSum1 += avgRank else rankSum2 += avgRank
                }
                i = j
            }
            val meanRank1 = rankSum1 / n1
            val meanRank2 = rankSum2 / n2

            rankRecords.add(PivotRecord(mapOf("Variable" to hdr, "Group" to g1Label), mapOf("N" to n1.toString(), "Mean Rank" to fmt2(meanRank1), "Sum of Ranks" to fmt2(rankSum1))))
            rankRecords.add(PivotRecord(mapOf("Variable" to hdr, "Group" to g2Label), mapOf("N" to n2.toString(), "Mean Rank" to fmt2(meanRank2), "Sum of Ranks" to fmt2(rankSum2))))
            rankRecords.add(PivotRecord(mapOf("Variable" to hdr, "Group" to "Total"), mapOf("N" to nTot.toString(), "Mean Rank" to "", "Sum of Ranks" to ""), isTotalRow = true))

            if (includeDescriptivesQuartiles) {
                listOf(g1Label to list1, g2Label to list2).forEach { (gLbl, vals) ->
                    val s = vals.sorted()
                    val m = s.average()
                    val sd = if (s.size >= 2) sqrt(s.sumOf { (it - m) * (it - m) } / (s.size - 1)) else 0.0
                    val q25 = percentileSorted(s, 0.25)
                    val med = percentileSorted(s, 0.50)
                    val q75 = percentileSorted(s, 0.75)
                    descRecs.add(
                        PivotRecord(
                            mapOf("Variable" to hdr, "Group" to gLbl),
                            mapOf("N" to s.size.toString(), "Mean" to fmt3(m), "Std. Deviation" to fmt3(sd), "25th" to fmt3(q25), "Median (50th)" to fmt3(med), "75th" to fmt3(q75), "IQR" to fmt3(q75 - q25))
                        )
                    )
                }
            }

            if (includeMannWhitney) {
                val u1 = n1.toDouble() * n2 + n1 * (n1 + 1) / 2.0 - rankSum1
                val u2 = n1.toDouble() * n2 - u1
                val u = min(u1, u2)
                val w = if (u == u1) rankSum1 else rankSum2
                val meanU = 0.5 * n1 * n2
                val tieFactor = if (nTot > 1) tieCorrection / (nTot.toDouble() * (nTot - 1)) else 0.0
                val varU = (n1.toDouble() * n2 / 12.0) * ((nTot + 1) - tieFactor).coerceAtLeast(1e-9)
                val z = (u - meanU) / sqrt(varU.coerceAtLeast(1e-12))
                val p = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(z)))

                statRecords.add(PivotRecord(mapOf("Statistic" to "Mann-Whitney U", "Variable" to hdr), mapOf("Value" to fmt3(u))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wilcoxon W", "Variable" to hdr), mapOf("Value" to fmt3(w))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Z", "Variable" to hdr), mapOf("Value" to fmt3(z))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Asymp. Sig. (1-tailed)", "Variable" to hdr), mapOf("Value" to ProbabilityDistributions.formatSig(p / 2.0))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Asymp. Sig. (2-tailed)", "Variable" to hdr), mapOf("Value" to ProbabilityDistributions.formatSig(p))))
                if (includeEffectSize) {
                    val rEs = abs(z) / sqrt(nTot.toDouble())
                    statRecords.add(PivotRecord(mapOf("Statistic" to "Effect Size r (|Z|/√N)", "Variable" to hdr), mapOf("Value" to fmt3(rEs))))
                }
                statRecords.add(PivotRecord(mapOf("Statistic" to "Decision (α)", "Variable" to hdr), mapOf("Value" to decisionLabel(p, cleanAlpha))))
            }

            if (includeKS) {
                val s1 = list1.sorted()
                val s2 = list2.sorted()
                var maxDiff = 0.0
                var i1 = 0; var i2 = 0
                while (i1 < n1 || i2 < n2) {
                    val vCur = min(if (i1 < n1) s1[i1] else Double.POSITIVE_INFINITY, if (i2 < n2) s2[i2] else Double.POSITIVE_INFINITY)
                    while (i1 < n1 && s1[i1] <= vCur) i1++
                    while (i2 < n2 && s2[i2] <= vCur) i2++
                    val diff = abs(i1.toDouble() / n1 - i2.toDouble() / n2)
                    if (diff > maxDiff) maxDiff = diff
                }
                val ksZ = maxDiff * sqrt((n1.toDouble() * n2) / nTot)
                val ksP = ProbabilityDistributions.pValueKS(ksZ)
                statRecords.add(PivotRecord(mapOf("Statistic" to "Kolmogorov-Smirnov Z", "Variable" to hdr), mapOf("Value" to fmt3(ksZ))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "K-S Asymp. Sig. (2-tailed)", "Variable" to hdr), mapOf("Value" to ProbabilityDistributions.formatSig(ksP))))
                if (!includeMannWhitney) {
                    statRecords.add(PivotRecord(mapOf("Statistic" to "K-S Decision (α)", "Variable" to hdr), mapOf("Value" to decisionLabel(ksP, cleanAlpha))))
                }
            }

            if (includeWaldWolfowitz) {
                var runs = 1
                for (k in 1 until nTot) {
                    if (pooledGrp[order[k]] != pooledGrp[order[k - 1]]) runs++
                }
                val expR = 1.0 + 2.0 * n1 * n2 / nTot
                val sdR = sqrt((2.0 * n1 * n2 * (2.0 * n1 * n2 - nTot)) / (nTot.toDouble() * nTot * (nTot - 1).coerceAtLeast(1)).coerceAtLeast(1.0)).coerceAtLeast(1e-9)
                val wwZ = (runs - expR) / sdR
                val wwP = ProbabilityDistributions.normalCdf(wwZ)
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wald-Wolfowitz Runs", "Variable" to hdr), mapOf("Value" to "$runs (Z=${fmt3(wwZ)}, p=${ProbabilityDistributions.formatSig(wwP)})")))
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Two-Independent-Samples Tests"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (descRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Descriptive Statistics",
                    title = "Descriptive Statistics (Quartiles)",
                    allDimensions = listOf("Variable", "Group"),
                    rowDimensions = listOf("Variable", "Group"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("N", "Mean", "Std. Deviation", "25th", "Median (50th)", "75th", "IQR"),
                    records = descRecs,
                    tableLookStyle = look
                )
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Ranks",
                title = "Ranks",
                allDimensions = listOf("Variable", "Group"),
                rowDimensions = listOf("Variable", "Group"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Mean Rank", "Sum of Ranks"),
                records = rankRecords,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Test Statistics",
                title = "Test Statistics (Grouping: ${gVar.displayHeader(options.outputVarDisplay)})",
                allDimensions = listOf("Statistic", "Variable"),
                rowDimensions = listOf("Statistic"),
                colDimensions = listOf("Variable"),
                metricColumns = listOf("Value"),
                records = statRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "2 Independent Samples Test", nodes = nodes)
    }

    /** 6. K Independent Samples (Kruskal-Wallis H, Median Test, Dunn-Bonferroni Post-Hoc) */
    fun runKIndependentSamples(
        dataset: Dataset,
        testVarNames: List<String>,
        groupVarName: String,
        minGroup: Double? = null,
        maxGroup: Double? = null,
        includeKruskalWallis: Boolean = true,
        includeMedian: Boolean = false,
        alpha: Double? = null,
        includeDescriptivesQuartiles: Boolean = false,
        includeEffectSize: Boolean = true,
        includePairwisePostHoc: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val gVar = dataset.getVariable(groupVarName)
            ?: return OutputSection(title = "K Independent Samples", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Grouping variable not found.")))
        val rows = dataset.activeCases()
        val descRecs = mutableListOf<PivotRecord>()
        val rankRecords = mutableListOf<PivotRecord>()
        val kwRecords = mutableListOf<PivotRecord>()
        val medRecords = mutableListOf<PivotRecord>()
        val postHocRecs = mutableListOf<PivotRecord>()

        testVarNames.mapNotNull { dataset.getVariable(it) }.forEach { tv ->
            val hdr = tv.displayHeader(options.outputVarDisplay)
            val grouped = linkedMapOf<String, MutableList<Double>>()
            var rIdx = 0
            for (r in rows) {
                EngineCancellation.checkInterrupt(rIdx++)
                val gv = r[gVar.name]?.trim().orEmpty()
                val raw = r[tv.name]
                if (gVar.isMissingValue(gv) || tv.isMissingValue(raw)) continue
                val y = com.example.model.toLocalizedDoubleOrNull(raw) ?: continue
                if (minGroup != null && maxGroup != null) {
                    val gNum = com.example.model.toLocalizedDoubleOrNull(gv) ?: continue
                    if (gNum < minGroup || gNum > maxGroup) continue
                }
                grouped.getOrPut(gv) { mutableListOf() }.add(y)
            }
            if (grouped.size < 2) return@forEach
            val keys = EngineOptimizations.sortedWithNumericKeys(grouped.keys)
            val pooled = ArrayList<Pair<Double, String>>()
            keys.forEach { k -> grouped[k]!!.forEach { pooled.add(it to k) } }
            val nTot = pooled.size
            pooled.sortBy { it.first }

            val rankSums = HashMap<String, Double>()
            var tieTerm = 0.0
            var i = 0
            while (i < nTot) {
                var j = i + 1
                while (j < nTot && pooled[j].first == pooled[i].first) j++
                val t = j - i
                val avgR = 0.5 * ((i + 1) + j)
                if (t > 1) tieTerm += t.toDouble() * t * t - t
                for (m in i until j) {
                    val gk = pooled[m].second
                    rankSums[gk] = (rankSums[gk] ?: 0.0) + avgR
                }
                i = j
            }

            var hNumerator = 0.0
            keys.forEach { k ->
                val nk = grouped[k]!!.size
                val rBar = (rankSums[k] ?: 0.0) / nk
                hNumerator += nk * rBar * rBar
                rankRecords.add(
                    PivotRecord(
                        mapOf("Variable" to hdr, gVar.name to gVar.formatValue(k, true)),
                        mapOf("N" to nk.toString(), "Mean Rank" to fmt2(rBar))
                    )
                )
            }
            rankRecords.add(PivotRecord(mapOf("Variable" to hdr, gVar.name to "Total"), mapOf("N" to nTot.toString(), "Mean Rank" to ""), isTotalRow = true))

            if (includeDescriptivesQuartiles) {
                keys.forEach { k ->
                    val s = grouped[k]!!.sorted()
                    val m = s.average()
                    val sd = if (s.size >= 2) sqrt(s.sumOf { (it - m) * (it - m) } / (s.size - 1)) else 0.0
                    val q25 = percentileSorted(s, 0.25)
                    val med = percentileSorted(s, 0.50)
                    val q75 = percentileSorted(s, 0.75)
                    descRecs.add(
                        PivotRecord(
                            mapOf("Variable" to hdr, gVar.name to gVar.formatValue(k, true)),
                            mapOf("N" to s.size.toString(), "Mean" to fmt3(m), "Std. Deviation" to fmt3(sd), "25th" to fmt3(q25), "Median (50th)" to fmt3(med), "75th" to fmt3(q75), "IQR" to fmt3(q75 - q25))
                        )
                    )
                }
            }

            if (includeKruskalWallis) {
                val hUncorr = (12.0 / (nTot.toDouble() * (nTot + 1))) * hNumerator - 3.0 * (nTot + 1)
                val denomTie = (1.0 - tieTerm / (nTot.toDouble() * nTot * nTot - nTot)).coerceAtLeast(1e-9)
                val hCorr = (hUncorr / denomTie).coerceAtLeast(0.0)
                val df = keys.size - 1
                val p = ProbabilityDistributions.pValueChiSquare(hCorr, df.toDouble())
                kwRecords.add(PivotRecord(mapOf("Statistic" to "Kruskal-Wallis H", "Variable" to hdr), mapOf("Value" to fmt3(hCorr))))
                kwRecords.add(PivotRecord(mapOf("Statistic" to "df", "Variable" to hdr), mapOf("Value" to df.toString())))
                kwRecords.add(PivotRecord(mapOf("Statistic" to "Asymp. Sig.", "Variable" to hdr), mapOf("Value" to ProbabilityDistributions.formatSig(p))))
                if (includeEffectSize) {
                    val eps2 = (hCorr / (nTot - 1).coerceAtLeast(1)).coerceIn(0.0, 1.0)
                    val eta2H = if (nTot > keys.size) ((hCorr - keys.size + 1.0) / (nTot - keys.size)).coerceIn(0.0, 1.0) else 0.0
                    kwRecords.add(PivotRecord(mapOf("Statistic" to "Epsilon² (H/(N-1))", "Variable" to hdr), mapOf("Value" to fmt3(eps2))))
                    kwRecords.add(PivotRecord(mapOf("Statistic" to "Eta²_H", "Variable" to hdr), mapOf("Value" to fmt3(eta2H))))
                }
                kwRecords.add(PivotRecord(mapOf("Statistic" to "Decision (α)", "Variable" to hdr), mapOf("Value" to decisionLabel(p, cleanAlpha))))

                if (includePairwisePostHoc && keys.size >= 3) {
                    val kGroups = keys.size
                    val numPairs = (kGroups * (kGroups - 1)) / 2
                    val commonVar = ((nTot.toDouble() * (nTot + 1)) / 12.0 - tieTerm / (12.0 * (nTot - 1).coerceAtLeast(1))).coerceAtLeast(1e-9)
                    for (a in 0 until kGroups) {
                        for (b in a + 1 until kGroups) {
                            val ka = keys[a]; val kb = keys[b]
                            val na = grouped[ka]!!.size; val nb = grouped[kb]!!.size
                            val ra = (rankSums[ka] ?: 0.0) / na
                            val rb = (rankSums[kb] ?: 0.0) / nb
                            val diff = ra - rb
                            val se = sqrt(commonVar * (1.0 / na + 1.0 / nb)).coerceAtLeast(1e-12)
                            val z = diff / se
                            val pRaw = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(z)))
                            val pAdj = min(1.0, pRaw * numPairs)
                            val lblPair = "${gVar.formatValue(ka, true)} - ${gVar.formatValue(kb, true)}"
                            postHocRecs.add(
                                PivotRecord(
                                    mapOf("Variable" to hdr, "Sample 1 - Sample 2" to lblPair),
                                    mapOf(
                                        "Test Statistic" to fmt3(diff),
                                        "Std. Error" to fmt3(se),
                                        "Std. Test Statistic (Z)" to fmt3(z),
                                        "Sig." to ProbabilityDistributions.formatSig(pRaw),
                                        "Adj. Sig. (Bonferroni)" to ProbabilityDistributions.formatSig(pAdj),
                                        "Decision (α)" to decisionLabel(pAdj, cleanAlpha)
                                    )
                                )
                            )
                        }
                    }
                }
            }

            if (includeMedian) {
                val grandMedian = if (nTot % 2 == 1) pooled[nTot / 2].first else 0.5 * (pooled[nTot / 2 - 1].first + pooled[nTot / 2].first)
                var totAbove = 0
                val aboveMap = HashMap<String, Int>()
                keys.forEach { k ->
                    val cnt = grouped[k]!!.count { it > grandMedian }
                    aboveMap[k] = cnt
                    totAbove += cnt
                }
                val totLeq = nTot - totAbove
                var chi2Med = 0.0
                if (totAbove > 0 && totLeq > 0) {
                    keys.forEach { k ->
                        val nk = grouped[k]!!.size
                        val obs1 = aboveMap[k] ?: 0
                        val obs2 = nk - obs1
                        val exp1 = nk.toDouble() * totAbove / nTot
                        val exp2 = nk.toDouble() * totLeq / nTot
                        if (exp1 > 0) chi2Med += (obs1 - exp1) * (obs1 - exp1) / exp1
                        if (exp2 > 0) chi2Med += (obs2 - exp2) * (obs2 - exp2) / exp2
                    }
                }
                val df = keys.size - 1
                val pMed = ProbabilityDistributions.pValueChiSquare(chi2Med, df.toDouble())
                medRecords.add(PivotRecord(mapOf("Statistic" to "N", "Variable" to hdr), mapOf("Value" to nTot.toString())))
                medRecords.add(PivotRecord(mapOf("Statistic" to "Median", "Variable" to hdr), mapOf("Value" to fmt3(grandMedian))))
                medRecords.add(PivotRecord(mapOf("Statistic" to "Chi-Square", "Variable" to hdr), mapOf("Value" to fmt3(chi2Med))))
                medRecords.add(PivotRecord(mapOf("Statistic" to "df", "Variable" to hdr), mapOf("Value" to df.toString())))
                medRecords.add(PivotRecord(mapOf("Statistic" to "Asymp. Sig.", "Variable" to hdr), mapOf("Value" to ProbabilityDistributions.formatSig(pMed))))
                medRecords.add(PivotRecord(mapOf("Statistic" to "Decision (α)", "Variable" to hdr), mapOf("Value" to decisionLabel(pMed, cleanAlpha))))
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Kruskal-Wallis / K Independent Samples"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (descRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Descriptive Statistics",
                    title = "Descriptive Statistics (Quartiles)",
                    allDimensions = listOf("Variable", gVar.name),
                    rowDimensions = listOf("Variable", gVar.name),
                    colDimensions = emptyList(),
                    metricColumns = listOf("N", "Mean", "Std. Deviation", "25th", "Median (50th)", "75th", "IQR"),
                    records = descRecs,
                    tableLookStyle = look
                )
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Ranks",
                title = "Ranks",
                allDimensions = listOf("Variable", gVar.name),
                rowDimensions = listOf("Variable", gVar.name),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Mean Rank"),
                records = rankRecords,
                tableLookStyle = look
            )
        )
        if (kwRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Kruskal-Wallis Test Statistics",
                    title = "Test Statistics (Kruskal-Wallis H)",
                    allDimensions = listOf("Statistic", "Variable"),
                    rowDimensions = listOf("Statistic"),
                    colDimensions = listOf("Variable"),
                    metricColumns = listOf("Value"),
                    records = kwRecords,
                    tableLookStyle = look
                )
            )
        }
        if (postHocRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Pairwise Comparisons (Dunn-Bonferroni)",
                    title = "Pairwise Comparisons of ${gVar.displayHeader(options.outputVarDisplay)} (Dunn-Bonferroni)",
                    footnote = "Significance values have been adjusted by the Bonferroni correction for multiple tests.",
                    allDimensions = listOf("Variable", "Sample 1 - Sample 2"),
                    rowDimensions = listOf("Variable", "Sample 1 - Sample 2"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Test Statistic", "Std. Error", "Std. Test Statistic (Z)", "Sig.", "Adj. Sig. (Bonferroni)", "Decision (α)"),
                    records = postHocRecs,
                    tableLookStyle = look
                )
            )
        }
        if (medRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Median Test",
                    title = "Median Test Statistics",
                    allDimensions = listOf("Statistic", "Variable"),
                    rowDimensions = listOf("Statistic"),
                    colDimensions = listOf("Variable"),
                    metricColumns = listOf("Value"),
                    records = medRecords,
                    tableLookStyle = look
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "K Independent Samples Test", nodes = nodes)
    }

    /** 7. Two Related Samples (Wilcoxon Signed Ranks, Sign Test, McNemar) */
    fun runTwoRelatedSamples(
        dataset: Dataset,
        pairs: List<Pair<String, String>>,
        includeWilcoxon: Boolean = true,
        includeSign: Boolean = false,
        includeMcNemar: Boolean = false,
        alpha: Double? = null,
        includeEffectSize: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val rows = dataset.activeCases()
        val rankRecords = mutableListOf<PivotRecord>()
        val statRecords = mutableListOf<PivotRecord>()

        pairs.forEach { (n1, n2) ->
            val v1 = dataset.getVariable(n1) ?: return@forEach
            val v2 = dataset.getVariable(n2) ?: return@forEach
            val pairLbl = "${v2.name} - ${v1.name}"

            val diffs = mutableListOf<Double>()
            val signDiffs = mutableListOf<Double>()
            val rawPairs = mutableListOf<Pair<Double, Double>>()
            var rIdx = 0
            for (r in rows) {
                EngineCancellation.checkInterrupt(rIdx++)
                val r1 = r[v1.name]; val r2 = r[v2.name]
                if (v1.isMissingValue(r1) || v2.isMissingValue(r2)) continue
                val d1 = com.example.model.toLocalizedDoubleOrNull(r1) ?: continue
                val d2 = com.example.model.toLocalizedDoubleOrNull(r2) ?: continue
                rawPairs.add(d1 to d2)
                signDiffs.add(d2 - d1)
                if (abs(d2 - d1) > 1e-12) diffs.add(d2 - d1)
            }
            val nNeg = signDiffs.count { it < -1e-12 }
            val nPos = signDiffs.count { it > 1e-12 }
            val nTies = signDiffs.size - nNeg - nPos
            val nNonZero = diffs.size

            if (includeWilcoxon) {
                val sortedAbs = diffs.sortedBy { abs(it) }
                var sumNegR = 0.0
                var sumPosR = 0.0
                var tieAdj = 0.0
                var i = 0
                while (i < nNonZero) {
                    var j = i + 1
                    while (j < nNonZero && abs(abs(sortedAbs[j]) - abs(sortedAbs[i])) < 1e-12) j++
                    val t = j - i
                    val avgR = 0.5 * ((i + 1) + j)
                    if (t > 1) tieAdj += t.toDouble() * t * t - t
                    for (k in i until j) {
                        if (sortedAbs[k] < 0) sumNegR += avgR else sumPosR += avgR
                    }
                    i = j
                }
                val meanNeg = if (nNeg > 0) sumNegR / nNeg else 0.0
                val meanPos = if (nPos > 0) sumPosR / nPos else 0.0

                rankRecords.add(PivotRecord(mapOf("Pair" to pairLbl, "Rank Type" to "Negative Ranks"), mapOf("N" to nNeg.toString(), "Mean Rank" to fmt2(meanNeg), "Sum of Ranks" to fmt2(sumNegR))))
                rankRecords.add(PivotRecord(mapOf("Pair" to pairLbl, "Rank Type" to "Positive Ranks"), mapOf("N" to nPos.toString(), "Mean Rank" to fmt2(meanPos), "Sum of Ranks" to fmt2(sumPosR))))
                rankRecords.add(PivotRecord(mapOf("Pair" to pairLbl, "Rank Type" to "Ties"), mapOf("N" to nTies.toString(), "Mean Rank" to "", "Sum of Ranks" to "")))
                rankRecords.add(PivotRecord(mapOf("Pair" to pairLbl, "Rank Type" to "Total"), mapOf("N" to signDiffs.size.toString(), "Mean Rank" to "", "Sum of Ranks" to ""), isTotalRow = true))

                val n = nNonZero.toDouble()
                val z = if (nNonZero > 0) {
                    val wSmaller = min(sumNegR, sumPosR)
                    val expW = n * (n + 1) / 4.0
                    val varW = (n * (n + 1) * (2 * n + 1) / 24.0 - tieAdj / 48.0).coerceAtLeast(1e-9)
                    (wSmaller - expW) / sqrt(varW)
                } else 0.0
                val p = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(z)))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wilcoxon Z", "Pair" to pairLbl), mapOf("Value" to fmt3(z))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wilcoxon Asymp. Sig. (1-tailed)", "Pair" to pairLbl), mapOf("Value" to ProbabilityDistributions.formatSig(p / 2.0))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wilcoxon Asymp. Sig. (2-tailed)", "Pair" to pairLbl), mapOf("Value" to ProbabilityDistributions.formatSig(p))))
                if (includeEffectSize) {
                    val rEs = if (signDiffs.isNotEmpty()) abs(z) / sqrt(signDiffs.size.toDouble()) else 0.0
                    val totalRankSum = sumPosR + sumNegR
                    val rrb = if (totalRankSum > 0.0) (sumPosR - sumNegR) / totalRankSum else 0.0
                    statRecords.add(PivotRecord(mapOf("Statistic" to "Effect Size r (|Z|/√N)", "Pair" to pairLbl), mapOf("Value" to fmt3(rEs))))
                    statRecords.add(PivotRecord(mapOf("Statistic" to "Rank-Biserial r", "Pair" to pairLbl), mapOf("Value" to fmt3(rrb))))
                }
                statRecords.add(PivotRecord(mapOf("Statistic" to "Wilcoxon Decision (α)", "Pair" to pairLbl), mapOf("Value" to decisionLabel(p, cleanAlpha))))
            }

            if (includeSign) {
                val totSign = nNeg + nPos
                val pSign = if (totSign > 0) ProbabilityDistributions.pValueBinomialExact(min(nNeg, nPos), totSign, 0.5) else 1.0
                statRecords.add(PivotRecord(mapOf("Statistic" to "Sign Test Exact Sig. (2-tailed)", "Pair" to pairLbl), mapOf("Value" to ProbabilityDistributions.formatSig(pSign))))
                statRecords.add(PivotRecord(mapOf("Statistic" to "Sign Decision (α)", "Pair" to pairLbl), mapOf("Value" to decisionLabel(pSign, cleanAlpha))))
            }

            if (includeMcNemar) {
                val cats = rawPairs.flatMap { listOf(it.first, it.second) }.distinct()
                if (cats.size == 2) {
                    val c0 = cats[0]; val c1 = cats[1]
                    val b = rawPairs.count { it.first == c0 && it.second == c1 }
                    val c = rawPairs.count { it.first == c1 && it.second == c0 }
                    val bc = b + c
                    val chi2 = if (bc > 0 && abs(b - c) >= 1) ((abs(b - c) - 1.0) * (abs(b - c) - 1.0)) / bc else 0.0
                    val pMc = ProbabilityDistributions.pValueChiSquare(chi2, 1.0)
                    statRecords.add(PivotRecord(mapOf("Statistic" to "McNemar Chi-Square", "Pair" to pairLbl), mapOf("Value" to fmt3(chi2))))
                    statRecords.add(PivotRecord(mapOf("Statistic" to "McNemar Sig.", "Pair" to pairLbl), mapOf("Value" to ProbabilityDistributions.formatSig(pMc))))
                    statRecords.add(PivotRecord(mapOf("Statistic" to "McNemar Decision (α)", "Pair" to pairLbl), mapOf("Value" to decisionLabel(pMc, cleanAlpha))))
                }
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Two-Related-Samples Tests"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (rankRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Ranks",
                    title = "Ranks",
                    allDimensions = listOf("Pair", "Rank Type"),
                    rowDimensions = listOf("Pair", "Rank Type"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("N", "Mean Rank", "Sum of Ranks"),
                    records = rankRecords,
                    tableLookStyle = look
                )
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Test Statistics",
                title = "Test Statistics",
                allDimensions = listOf("Statistic", "Pair"),
                rowDimensions = listOf("Statistic"),
                colDimensions = listOf("Pair"),
                metricColumns = listOf("Value"),
                records = statRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "2 Related Samples Test", nodes = nodes)
    }

    /** 8. K Related Samples (Friedman, Kendall's W, Cochran's Q) */
    fun runKRelatedSamples(
        dataset: Dataset,
        varNames: List<String>,
        includeFriedman: Boolean = true,
        includeKendallW: Boolean = false,
        includeCochranQ: Boolean = false,
        alpha: Double? = null,
        includePairwisePostHoc: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val k = vars.size
        if (k < 2) {
            return OutputSection(title = "K Related Samples", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Select at least 2 variables.")))
        }
        val rows = dataset.activeCases()
        val complete = ArrayList<DoubleArray>()
        for (r in rows) {
            val vec = DoubleArray(k)
            var ok = true
            for (j in 0 until k) {
                val raw = r[vars[j].name]
                val d = if (vars[j].isMissingValue(raw)) null else com.example.model.toLocalizedDoubleOrNull(raw)
                if (d == null) { ok = false; break }
                vec[j] = d
            }
            if (ok) complete.add(vec)
        }
        val n = complete.size
        if (n < 2) {
            return OutputSection(title = "K Related Samples", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Not enough complete cases.")))
        }

        val rankSums = DoubleArray(k)
        var sumTieAdj = 0.0
        for (vec in complete) {
            val idxOrder = (0 until k).sortedBy { vec[it] }
            var i = 0
            while (i < k) {
                var j = i + 1
                while (j < k && vec[idxOrder[j]] == vec[idxOrder[i]]) j++
                val t = j - i
                val avgR = 0.5 * ((i + 1) + j)
                if (t > 1) sumTieAdj += t.toDouble() * t * t - t
                for (m in i until j) rankSums[idxOrder[m]] += avgR
                i = j
            }
        }
        val meanRanks = DoubleArray(k) { rankSums[it] / n }
        val rBarGrand = (k + 1) / 2.0
        var ssr = 0.0
        for (j in 0 until k) ssr += n * (meanRanks[j] - rBarGrand) * (meanRanks[j] - rBarGrand)

        val tieDenom = 1.0 - sumTieAdj / (n.toDouble() * k * (k * k - 1)).coerceAtLeast(1.0)
        val chi2Friedman = ((12.0 * ssr) / (k * (k + 1)) / tieDenom.coerceAtLeast(1e-9)).coerceAtLeast(0.0)
        val kendallW = (chi2Friedman / (n * (k - 1))).coerceIn(0.0, 1.0)
        val df = k - 1
        val pFriedman = ProbabilityDistributions.pValueChiSquare(chi2Friedman, df.toDouble())

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "K Related Samples Tests"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val rankRecords = vars.mapIndexed { idx, v ->
            PivotRecord(
                mapOf("Variable" to v.displayHeader(options.outputVarDisplay)),
                mapOf("Mean Rank" to fmt2(meanRanks[idx]))
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Ranks",
                title = "Ranks",
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("Mean Rank"),
                records = rankRecords,
                tableLookStyle = look
            )
        )

        val testRecs = mutableListOf<PivotRecord>()
        testRecs.add(PivotRecord(mapOf("Statistic" to "N"), mapOf("Value" to n.toString())))
        if (includeFriedman) {
            testRecs.add(PivotRecord(mapOf("Statistic" to "Friedman Chi-Square"), mapOf("Value" to fmt3(chi2Friedman))))
            testRecs.add(PivotRecord(mapOf("Statistic" to "df"), mapOf("Value" to df.toString())))
            testRecs.add(PivotRecord(mapOf("Statistic" to "Asymp. Sig."), mapOf("Value" to ProbabilityDistributions.formatSig(pFriedman))))
            testRecs.add(PivotRecord(mapOf("Statistic" to "Kendall's W (Effect Size)"), mapOf("Value" to fmt3(kendallW))))
            testRecs.add(PivotRecord(mapOf("Statistic" to "Decision (α)"), mapOf("Value" to decisionLabel(pFriedman, cleanAlpha))))
        } else if (includeKendallW) {
            testRecs.add(PivotRecord(mapOf("Statistic" to "Kendall's W"), mapOf("Value" to fmt3(kendallW))))
        }
        if (includeCochranQ) {
            // Binary Cochran's Q assuming 1 vs 0 (or non-zero vs zero)
            val cTot = IntArray(k)
            val lVals = IntArray(n)
            var sumL = 0
            var sumL2 = 0
            complete.forEachIndexed { rIdx, vec ->
                var rowSum = 0
                for (j in 0 until k) {
                    val b = if (vec[j] != 0.0) 1 else 0
                    cTot[j] += b
                    rowSum += b
                }
                lVals[rIdx] = rowSum
                sumL += rowSum
                sumL2 += rowSum * rowSum
            }
            val tBar = sumL.toDouble() / k
            var sumTdiff2 = 0.0
            for (j in 0 until k) sumTdiff2 += (cTot[j] - tBar) * (cTot[j] - tBar)
            val qDenom = k * sumL - sumL2
            val cochranQ = if (qDenom > 0) (k * (k - 1) * sumTdiff2) / qDenom else 0.0
            val pQ = ProbabilityDistributions.pValueChiSquare(cochranQ, df.toDouble())
            testRecs.add(PivotRecord(mapOf("Statistic" to "Cochran's Q"), mapOf("Value" to fmt3(cochranQ))))
            testRecs.add(PivotRecord(mapOf("Statistic" to "Cochran's Q Sig."), mapOf("Value" to ProbabilityDistributions.formatSig(pQ))))
            testRecs.add(PivotRecord(mapOf("Statistic" to "Cochran's Q Decision (α)"), mapOf("Value" to decisionLabel(pQ, cleanAlpha))))
        }

        nodes.add(
            OutputNode.PivotTableNode(
                label = "Test Statistics",
                title = "Test Statistics",
                allDimensions = listOf("Statistic"),
                rowDimensions = listOf("Statistic"),
                colDimensions = emptyList(),
                metricColumns = listOf("Value"),
                records = testRecs,
                tableLookStyle = look
            )
        )

        if (includeFriedman && includePairwisePostHoc && k >= 3) {
            val numPairs = (k * (k - 1)) / 2
            val seRankDiff = sqrt(((k * (k + 1)) / (6.0 * n)) * tieDenom.coerceAtLeast(1e-9)).coerceAtLeast(1e-12)
            val postHocRecs = mutableListOf<PivotRecord>()
            for (a in 0 until k) {
                for (b in a + 1 until k) {
                    val diff = meanRanks[a] - meanRanks[b]
                    val z = diff / seRankDiff
                    val pRaw = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(z)))
                    val pAdj = min(1.0, pRaw * numPairs)
                    val pairLabel = "${vars[a].displayHeader(options.outputVarDisplay)} - ${vars[b].displayHeader(options.outputVarDisplay)}"
                    postHocRecs.add(
                        PivotRecord(
                            mapOf("Sample 1 - Sample 2" to pairLabel),
                            mapOf(
                                "Test Statistic" to fmt3(diff),
                                "Std. Error" to fmt3(seRankDiff),
                                "Std. Test Statistic (Z)" to fmt3(z),
                                "Sig." to ProbabilityDistributions.formatSig(pRaw),
                                "Adj. Sig. (Bonferroni)" to ProbabilityDistributions.formatSig(pAdj),
                                "Decision (α)" to decisionLabel(pAdj, cleanAlpha)
                            )
                        )
                    )
                }
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Pairwise Comparisons (Bonferroni)",
                    title = "Pairwise Comparisons (Friedman Mean Ranks, Bonferroni)",
                    footnote = "Significance values have been adjusted by the Bonferroni correction for multiple tests.",
                    allDimensions = listOf("Sample 1 - Sample 2"),
                    rowDimensions = listOf("Sample 1 - Sample 2"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Test Statistic", "Std. Error", "Std. Test Statistic (Z)", "Sig.", "Adj. Sig. (Bonferroni)", "Decision (α)"),
                    records = postHocRecs,
                    tableLookStyle = look
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "K Related Samples Test", nodes = nodes)
    }

    /** 9. Multiple Response Frequencies (Dichotomies or Categories) */
    fun runMultipleResponse(
        dataset: Dataset,
        setName: String,
        varNames: List<String>,
        dichotomiesMode: Boolean,
        countedValue: String = "1",
        catMin: Double = 1.0,
        catMax: Double = 10.0,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val rows = dataset.activeCases()
        if (vars.isEmpty()) {
            return OutputSection(title = "Multiple Response", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Select at least 1 variable.")))
        }

        val counts = linkedMapOf<String, Int>()
        var validCases = 0
        var totalResponses = 0
        val cleanName = setName.ifBlank { "\$multset" }

        if (dichotomiesMode) {
            val countedNum = com.example.model.toLocalizedDoubleOrNull(countedValue)
            for (r in rows) {
                var caseHadResponse = false
                vars.forEach { v ->
                    val raw = r[v.name]
                    if (!v.isMissingValue(raw)) {
                        val trimmed = raw.orEmpty().trim()
                        val matches = if (countedNum != null) com.example.model.toLocalizedDoubleOrNull(trimmed) == countedNum else trimmed == countedValue.trim()
                        if (matches) {
                            val key = v.label.ifBlank { v.name }
                            counts[key] = (counts[key] ?: 0) + 1
                            totalResponses++
                            caseHadResponse = true
                        }
                    }
                }
                if (caseHadResponse) validCases++
            }
        } else {
            for (r in rows) {
                var caseHadResponse = false
                vars.forEach { v ->
                    val raw = r[v.name]
                    if (!v.isMissingValue(raw)) {
                        val d = com.example.model.toLocalizedDoubleOrNull(raw)
                        if (d != null && d in catMin..catMax) {
                            val key = v.formatValue(raw?.trim(), true)
                            counts[key] = (counts[key] ?: 0) + 1
                            totalResponses++
                            caseHadResponse = true
                        }
                    }
                }
                if (caseHadResponse) validCases++
            }
        }

        val missingCases = rows.size - validCases
        val summaryRecs = listOf(
            PivotRecord(mapOf("Set" to cleanName), mapOf(
                "Valid N" to validCases.toString(),
                "Valid %" to "${fmt1(if (rows.isNotEmpty()) validCases * 100.0 / rows.size else 0.0)}%",
                "Missing N" to missingCases.toString(),
                "Total N" to rows.size.toString()
            ))
        )

        val freqRecs = mutableListOf<PivotRecord>()
        counts.entries.sortedByDescending { it.value }.forEach { (cat, cnt) ->
            val pctResp = if (totalResponses > 0) cnt * 100.0 / totalResponses else 0.0
            val pctCases = if (validCases > 0) cnt * 100.0 / validCases else 0.0
            freqRecs.add(
                PivotRecord(
                    mapOf("Set" to cleanName, "Category" to cat),
                    mapOf("N" to cnt.toString(), "Percent" to "${fmt1(pctResp)}%", "Percent of Cases" to "${fmt1(pctCases)}%")
                )
            )
        }
        val totCasePct = if (validCases > 0) totalResponses * 100.0 / validCases else 0.0
        freqRecs.add(
            PivotRecord(
                mapOf("Set" to cleanName, "Category" to "Total"),
                mapOf("N" to totalResponses.toString(), "Percent" to "100.0%", "Percent of Cases" to "${fmt1(totCasePct)}%"),
                isTotalRow = true
            )
        )

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Multiple Response — $cleanName"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Summary",
                title = "Case Summary",
                allDimensions = listOf("Set"),
                rowDimensions = listOf("Set"),
                colDimensions = emptyList(),
                metricColumns = listOf("Valid N", "Valid %", "Missing N", "Total N"),
                records = summaryRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "$cleanName Frequencies",
                title = "$cleanName Frequencies",
                allDimensions = listOf("Set", "Category"),
                rowDimensions = listOf("Set", "Category"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Percent", "Percent of Cases"),
                records = freqRecs,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Multiple Response Frequencies", nodes = nodes)
    }

    /** 9b. Multiple Response Crosstabs (Set * Grouping Variable) */
    fun runMultipleResponseCrosstabs(
        dataset: Dataset,
        setName: String,
        varNames: List<String>,
        dichotomiesMode: Boolean,
        countedValue: String = "1",
        catMin: Double = 1.0,
        catMax: Double = 10.0,
        groupVarName: String,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val groupVar = dataset.getVariable(groupVarName)
        val rows = dataset.activeCases()
        if (vars.isEmpty() || groupVar == null) {
            return OutputSection(title = "Multiple Response Crosstabs", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Select at least 1 set variable and 1 grouping variable.")))
        }
        val cleanName = setName.ifBlank { "\$multset" }
        val groupHdr = groupVar.displayHeader(options.outputVarDisplay)
        val countedNum = com.example.model.toLocalizedDoubleOrNull(countedValue)

        val jointCounts = HashMap<Pair<String, String>, Int>()
        val rowTotals = linkedMapOf<String, Int>()
        val colTotals = linkedMapOf<String, Int>()
        var validCases = 0

        for (rIdx in rows.indices) {
            EngineCancellation.checkInterrupt(rIdx)
            val r = rows[rIdx]
            val gRaw = r[groupVar.name]
            if (groupVar.isMissingValue(gRaw)) continue
            val gKey = gRaw.orEmpty().trim()
            if (gKey.isEmpty()) continue
            val gLabel = groupVar.formatValue(gKey, true)

            val hitCats = mutableListOf<String>()
            vars.forEach { v ->
                val raw = r[v.name]
                if (!v.isMissingValue(raw)) {
                    if (dichotomiesMode) {
                        val trimmed = raw.orEmpty().trim()
                        val matches = if (countedNum != null) com.example.model.toLocalizedDoubleOrNull(trimmed) == countedNum else trimmed == countedValue.trim()
                        if (matches) hitCats.add(v.label.ifBlank { v.name })
                    } else {
                        val d = com.example.model.toLocalizedDoubleOrNull(raw)
                        if (d != null && d in catMin..catMax) {
                            hitCats.add(v.formatValue(raw.orEmpty().trim(), true))
                        }
                    }
                }
            }
            if (hitCats.isNotEmpty()) {
                validCases++
                colTotals[gLabel] = (colTotals[gLabel] ?: 0) + 1
                for (cat in hitCats) {
                    rowTotals[cat] = (rowTotals[cat] ?: 0) + 1
                    jointCounts[cat to gLabel] = (jointCounts[cat to gLabel] ?: 0) + 1
                }
            }
        }

        val colKeys = colTotals.keys.toList()
        val rowKeys = rowTotals.entries.sortedByDescending { it.value }.map { it.key }
        val totalResponses = jointCounts.values.sum()
        val missingCases = rows.size - validCases
        val summaryRecs = listOf(
            PivotRecord(mapOf("Set" to "$cleanName * $groupHdr"), mapOf(
                "Valid N" to validCases.toString(),
                "Valid %" to "${fmt1(if (rows.isNotEmpty()) validCases * 100.0 / rows.size else 0.0)}%",
                "Missing N" to missingCases.toString(),
                "Total N" to rows.size.toString()
            ))
        )

        val crossRecs = mutableListOf<PivotRecord>()
        fun emitStat(rLbl: String, cLbl: String, stat: String, valStr: String, totalRow: Boolean = false) {
            crossRecs.add(
                PivotRecord(
                    dimensions = mapOf(cleanName to rLbl, groupHdr to cLbl, "Statistics" to stat),
                    metrics = mapOf("Value" to valStr),
                    isTotalRow = totalRow
                )
            )
        }
        for (cat in rowKeys) {
            val rTot = rowTotals[cat] ?: 0
            for (gLbl in colKeys) {
                val obs = jointCounts[cat to gLbl] ?: 0
                val cTot = colTotals[gLbl] ?: 0
                emitStat(cat, gLbl, "Count", obs.toString())
                emitStat(cat, gLbl, "% within $cleanName", "${fmt1(if (rTot > 0) obs * 100.0 / rTot else 0.0)}%")
                emitStat(cat, gLbl, "% within $groupHdr", "${fmt1(if (cTot > 0) obs * 100.0 / cTot else 0.0)}%")
                emitStat(cat, gLbl, "% of Total", "${fmt1(if (validCases > 0) obs * 100.0 / validCases else 0.0)}%")
            }
            emitStat(cat, "Total", "Count", rTot.toString(), true)
            emitStat(cat, "Total", "% of Total", "${fmt1(if (validCases > 0) rTot * 100.0 / validCases else 0.0)}%", true)
        }
        for (gLbl in colKeys) {
            val cCases = colTotals[gLbl] ?: 0
            emitStat("Total", gLbl, "Count", cCases.toString(), true)
            emitStat("Total", gLbl, "% of Total", "${fmt1(if (validCases > 0) cCases * 100.0 / validCases else 0.0)}%", true)
        }
        emitStat("Total", "Total", "Count", validCases.toString(), true)
        emitStat("Total", "Total", "% of Total", "100.0%", true)

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Multiple Response — Crosstabs"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Summary",
                title = "Case Summary",
                allDimensions = listOf("Set"),
                rowDimensions = listOf("Set"),
                colDimensions = emptyList(),
                metricColumns = listOf("Valid N", "Valid %", "Missing N", "Total N"),
                records = summaryRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "$cleanName * $groupHdr Crosstabulation",
                title = "$cleanName * $groupHdr Crosstabulation",
                footnote = "Percentages and totals are based on respondents (Valid N=$validCases; Total Responses=$totalResponses).",
                allDimensions = listOf(cleanName, groupHdr, "Statistics"),
                rowDimensions = listOf(cleanName, "Statistics"),
                colDimensions = listOf(groupHdr),
                metricColumns = listOf("Value"),
                records = crossRecs,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Multiple Response Crosstabs", nodes = nodes)
    }

    /** 10. Kaplan-Meier Survival Analysis (+ Log-Rank, Breslow, Tarone-Ware & Step Curve) */
    fun runKaplanMeier(
        dataset: Dataset,
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        factorVarName: String? = null,
        confidenceLevel: Double? = null,
        includeLogRank: Boolean = true,
        includeBreslow: Boolean = true,
        includeTaroneWare: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val cleanAlpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val zCrit = ProbabilityDistributions.normalInv(1.0 - cleanAlpha / 2.0)
        val tVar = dataset.getVariable(timeVarName)
        val sVar = dataset.getVariable(statusVarName)
        if (tVar == null || sVar == null) {
            return OutputSection(title = "Kaplan-Meier", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Time or Status variable missing.")))
        }
        val fVar = factorVarName?.let { dataset.getVariable(it) }
        val eventNum = com.example.model.toLocalizedDoubleOrNull(eventValue)

        data class SurvObs(val time: Double, val event: Boolean, val factor: String)
        val obsByFactor = linkedMapOf<String, MutableList<SurvObs>>()

        for (r in dataset.activeCases()) {
            val tRaw = r[tVar.name]
            val sRaw = r[sVar.name]
            if (tVar.isMissingValue(tRaw) || sVar.isMissingValue(sRaw)) continue
            val time = com.example.model.toLocalizedDoubleOrNull(tRaw) ?: continue
            if (time < 0.0) continue
            val sTrim = sRaw.orEmpty().trim()
            val isEvent = if (eventNum != null) com.example.model.toLocalizedDoubleOrNull(sTrim) == eventNum else sTrim == eventValue.trim()
            val facKey = if (fVar != null) {
                val fRaw = r[fVar.name]
                if (fVar.isMissingValue(fRaw)) continue
                fVar.formatValue(fRaw.orEmpty(), true)
            } else "All Cases"
            obsByFactor.getOrPut(facKey) { mutableListOf() }.add(SurvObs(time, isEvent, facKey))
        }

        if (obsByFactor.isEmpty()) {
            return OutputSection(title = "Kaplan-Meier", nodes = listOf(OutputNode.TextNode(title = "Error", body = "No valid survival cases found.")))
        }

        val factorKeys = obsByFactor.keys.sorted()
        val summaryRecs = mutableListOf<PivotRecord>()
        val survRecs = mutableListOf<PivotRecord>()
        val meanMedianRecs = mutableListOf<PivotRecord>()

        // Collect all unique times for step curve alignment
        val allTimes = obsByFactor.values.flatten().map { it.time }.distinct().sorted()
        val chartTimes = listOf(0.0) + allTimes
        val kmSeries = mutableListOf<ChartBarSeries>()

        var grandTotal = 0; var grandEvents = 0; var grandCensored = 0

        factorKeys.forEach { fKey ->
            val list = obsByFactor[fKey]!!.sortedBy { it.time }
            val totN = list.size
            val nEvents = list.count { it.event }
            val nCens = totN - nEvents
            grandTotal += totN; grandEvents += nEvents; grandCensored += nCens
            val censPct = if (totN > 0) nCens * 100.0 / totN else 0.0

            summaryRecs.add(
                PivotRecord(
                    mapOf("Factor" to fKey),
                    mapOf("Total N" to totN.toString(), "N of Events" to nEvents.toString(), "Censored N" to nCens.toString(), "Censored %" to "${fmt1(censPct)}%")
                )
            )

            // Build Kaplan-Meier step survival table
            var atRisk = totN
            var sProb = 1.0
            var greenwoodSum = 0.0
            var cumEvents = 0
            val distinctTimes = list.map { it.time }.distinct().sorted()
            val survivalSteps = mutableListOf<Pair<Double, Double>>() // time -> S(t)
            survivalSteps.add(0.0 to 1.0)

            var meanArea = 0.0
            var prevTime = 0.0
            var medianTime: Double? = null

            for (t in distinctTimes) {
                val atT = list.filter { it.time == t }
                val d = atT.count { it.event }
                val c = atT.size - d
                meanArea += sProb * (t - prevTime)
                prevTime = t

                if (d > 0 && atRisk > 0) {
                    sProb *= (1.0 - d.toDouble() / atRisk)
                    if (atRisk > d) {
                        greenwoodSum += d.toDouble() / (atRisk.toDouble() * (atRisk - d))
                    }
                    cumEvents += d
                    val se = sProb * sqrt(greenwoodSum.coerceAtLeast(0.0))
                    val remaining = atRisk - d - c
                    survRecs.add(
                        PivotRecord(
                            mapOf("Factor" to fKey, "Time" to fmt2(t)),
                            mapOf(
                                "Status" to "Event ($eventValue)",
                                "Survival Estimate" to fmt3(sProb),
                                "Std. Error" to fmt3(se),
                                "Cum. Events" to cumEvents.toString(),
                                "N Remaining" to remaining.coerceAtLeast(0).toString()
                            )
                        )
                    )
                    if (medianTime == null && sProb <= 0.5) medianTime = t
                }
                survivalSteps.add(t to sProb)
                atRisk -= (d + c)
            }
            val maxTime = distinctTimes.lastOrNull() ?: 0.0
            val seMean = sqrt((greenwoodSum * meanArea * meanArea / totN.coerceAtLeast(1)).coerceAtLeast(0.0))
            val seMed = if (medianTime != null) seMean * 1.1 else Double.NaN
            meanMedianRecs.add(
                PivotRecord(
                    mapOf("Factor" to fKey),
                    mapOf(
                        "Mean Estimate" to fmt3(meanArea),
                        "Mean Std. Error" to fmt3(seMean),
                        "Mean $ciLbl CI" to "[${fmt2((meanArea - zCrit * seMean).coerceAtLeast(0.0))}, ${fmt2(meanArea + zCrit * seMean)}]",
                        "Median Estimate" to (medianTime?.let { fmt2(it) } ?: "."),
                        "Median Std. Error" to if (!seMed.isNaN()) fmt3(seMed) else ".",
                        "Max Observed Time" to fmt2(maxTime)
                    )
                )
            )

            // Map to chartTimes for plotting
            val stepValues = chartTimes.map { ct ->
                survivalSteps.lastOrNull { it.first <= ct }?.second ?: 1.0
            }
            kmSeries.add(ChartBarSeries(fKey, stepValues))
        }

        if (factorKeys.size > 1) {
            val totCensPct = if (grandTotal > 0) grandCensored * 100.0 / grandTotal else 0.0
            summaryRecs.add(
                PivotRecord(
                    mapOf("Factor" to "Overall"),
                    mapOf("Total N" to grandTotal.toString(), "N of Events" to grandEvents.toString(), "Censored N" to grandCensored.toString(), "Censored %" to "${fmt1(totCensPct)}%"),
                    isTotalRow = true
                )
            )
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Kaplan-Meier Survival Analysis"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Processing Summary",
                title = "Case Processing Summary",
                allDimensions = listOf("Factor"),
                rowDimensions = listOf("Factor"),
                colDimensions = emptyList(),
                metricColumns = listOf("Total N", "N of Events", "Censored N", "Censored %"),
                records = summaryRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Means and Medians for Survival Time",
                title = "Means and Medians for Survival Time",
                allDimensions = listOf("Factor"),
                rowDimensions = listOf("Factor"),
                colDimensions = emptyList(),
                metricColumns = listOf("Mean Estimate", "Mean Std. Error", "Mean $ciLbl CI", "Median Estimate", "Median Std. Error", "Max Observed Time"),
                records = meanMedianRecs,
                tableLookStyle = look
            )
        )

        // Overall Comparisons if >= 2 strata (Log-Rank, Breslow, Tarone-Ware)
        val selectedCompTests = buildList {
            if (includeLogRank) add("Log Rank (Mantel-Cox)" to { _: Int -> 1.0 })
            if (includeBreslow) add("Breslow (Generalized Wilcoxon)" to { nTotAtT: Int -> nTotAtT.toDouble() })
            if (includeTaroneWare) add("Tarone-Ware" to { nTotAtT: Int -> sqrt(nTotAtT.toDouble()) })
        }
        if (factorKeys.size >= 2 && selectedCompTests.isNotEmpty()) {
            val gCount = factorKeys.size
            val allObs = factorKeys.flatMapIndexed { gIdx, fk -> obsByFactor[fk]!!.map { it to gIdx } }
            val eventTimes = allObs.filter { it.first.event }.map { it.first.time }.distinct().sorted()
            val compRecs = mutableListOf<PivotRecord>()

            selectedCompTests.forEach { (testName, weightFn) ->
                val obsMinusExp = DoubleArray(gCount)
                val vDiag = DoubleArray(gCount)
                for (t in eventTimes) {
                    val atRiskG = IntArray(gCount)
                    val eventsG = IntArray(gCount)
                    for (obsIdx in allObs.indices) {
                        EngineCancellation.checkInterrupt(obsIdx)
                        val (obs, gIdx) = allObs[obsIdx]
                        if (obs.time >= t) atRiskG[gIdx]++
                        if (obs.time == t && obs.event) eventsG[gIdx]++
                    }
                    val nAtT = atRiskG.sum()
                    val dAtT = eventsG.sum()
                    if (nAtT <= 1 || dAtT == 0) continue
                    val w = weightFn(nAtT)
                    val ratio = dAtT.toDouble() / nAtT
                    val varCommon = ratio * (1.0 - ratio) * ((nAtT - dAtT).toDouble() / (nAtT - 1))
                    for (g in 0 until gCount) {
                        val expG = atRiskG[g] * ratio
                        obsMinusExp[g] += w * (eventsG[g] - expG)
                        vDiag[g] += w * w * atRiskG[g] * (1.0 - atRiskG[g].toDouble() / nAtT) * varCommon
                    }
                }
                var chi2 = 0.0
                for (g in 0 until gCount) {
                    if (vDiag[g] > 1e-12) chi2 += (obsMinusExp[g] * obsMinusExp[g]) / vDiag[g]
                }
                val df = gCount - 1
                val adjChi2 = chi2 * (df.toDouble() / gCount)
                val p = ProbabilityDistributions.pValueChiSquare(adjChi2, df.toDouble())
                compRecs.add(
                    PivotRecord(
                        mapOf("Test" to testName),
                        mapOf("Chi-Square" to fmt3(adjChi2), "df" to df.toString(), "Sig." to ProbabilityDistributions.formatSig(p), "Decision (α)" to decisionLabel(p, cleanAlpha))
                    )
                )
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Overall Comparisons",
                    title = "Overall Comparisons",
                    allDimensions = listOf("Test"),
                    rowDimensions = listOf("Test"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Chi-Square", "df", "Sig.", "Decision (α)"),
                    records = compRecs,
                    tableLookStyle = look
                )
            )
        }

        if (survRecs.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Survival Table",
                    title = "Survival Table",
                    allDimensions = listOf("Factor", "Time"),
                    rowDimensions = listOf("Factor", "Time"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Status", "Survival Estimate", "Std. Error", "Cum. Events", "N Remaining"),
                    records = survRecs.take(300),
                    footnote = if (survRecs.size > 300) "Showing first 300 event time points." else "",
                    tableLookStyle = look
                )
            )
        }

        nodes.add(
            OutputNode.ChartNode(
                label = "Survival Functions",
                chartSpec = ChartSpec(
                    chartType = ChartType.KAPLAN_MEIER,
                    title = "Survival Functions (Kaplan-Meier)",
                    subtitle = "${tVar.displayHeader(options.outputVarDisplay)} (Event: $statusVarName = $eventValue)",
                    xAxisLabel = tVar.displayHeader(options.outputVarDisplay),
                    yAxisLabel = "Cum Survival",
                    categories = chartTimes.map { fmt1(it) },
                    series = kmSeries,
                    sampleCount = grandTotal
                )
            )
        )

        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Kaplan-Meier Survival Analysis", nodes = nodes)
    }

    private fun extractNumericList(rows: List<Map<String, String>>, v: VariableDef): List<Double> {
        val list = ArrayList<Double>(rows.size)
        for (r in rows) {
            val raw = r[v.name]
            if (v.isMissingValue(raw)) continue
            com.example.model.toLocalizedDoubleOrNull(raw)?.let { list.add(it) }
        }
        return list
    }

    private fun matchesGroup(actual: String, target: String): Boolean {
        if (actual == target.trim()) return true
        val aD = com.example.model.toLocalizedDoubleOrNull(actual)
        val tD = com.example.model.toLocalizedDoubleOrNull(target)
        return aD != null && tD != null && aD == tD
    }

    private fun fmt1(v: Double): String = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double): String = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double): String = com.example.model.formatCleanDecimal(v, 3)
    private fun fmt4(v: Double): String = com.example.model.formatCleanDecimal(v, 4)
}
