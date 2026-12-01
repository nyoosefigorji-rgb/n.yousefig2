package com.example.engine

import com.example.model.AppOptions
import com.example.model.BoxplotStats
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.CompactFilterFlags
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.ErrorBarType
import com.example.model.MeasurementLevel
import com.example.model.OutputLabelDisplayMode
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.OutputValueDisplayMode
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.ScatterPoint
import com.example.model.SelectCasesConfig
import com.example.model.SelectCasesMode
import com.example.model.SortCriterion
import com.example.model.SplitFileMode
import com.example.model.UnselectedTreatment
import com.example.model.VariableDef
import com.example.model.VariableType
import java.util.Arrays
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

enum class FreqSortOrder(val label: String) {
    ASC_VALUE("Ascending values"),
    DESC_VALUE("Descending values"),
    ASC_COUNT("Ascending counts"),
    DESC_COUNT("Descending counts")
}

data class FrequenciesStatsConfig(
    val mean: Boolean = false,
    val median: Boolean = false,
    val mode: Boolean = false,
    val sum: Boolean = false,
    val stdDev: Boolean = false,
    val variance: Boolean = false,
    val range: Boolean = false,
    val minimum: Boolean = false,
    val maximum: Boolean = false,
    val quartiles: Boolean = false,
    val seMean: Boolean = false,
    val skewness: Boolean = false,
    val kurtosis: Boolean = false,
    val cutPointsEqualGroups: Int? = null,
    val valuesAreGroupMidpoints: Boolean = false,
    val createApaStyleTables: Boolean = false,
    val customPercentiles: List<Double> = emptyList(),
    val sortOrder: FreqSortOrder = FreqSortOrder.ASC_VALUE
) {
    val anySelected: Boolean
        get() = mean || median || mode || sum || stdDev || variance || range || minimum || maximum ||
            quartiles || seMean || skewness || kurtosis ||
            (cutPointsEqualGroups != null && cutPointsEqualGroups >= 2) ||
            customPercentiles.isNotEmpty()
}

enum class DescriptivesSortOrder(val label: String) {
    VAR_LIST("Variable list"),
    ALPHA("Alphabetic"),
    MEAN_ASC("Ascending means"),
    MEAN_DESC("Descending means")
}

data class DescriptivesConfig(
    val mean: Boolean = true,
    val stdDev: Boolean = true,
    val minimum: Boolean = true,
    val maximum: Boolean = true,
    val variance: Boolean = false,
    val range: Boolean = false,
    val sum: Boolean = false,
    val seMean: Boolean = false,
    val skewness: Boolean = false,
    val kurtosis: Boolean = false,
    val sortOrder: DescriptivesSortOrder = DescriptivesSortOrder.VAR_LIST,
    val saveZScores: Boolean = false
)

enum class FrequenciesChartType { NONE, BAR, PIE, HISTOGRAM }

data class FrequenciesChartConfig(
    val type: FrequenciesChartType = FrequenciesChartType.NONE,
    val usePercentages: Boolean = false,
    val showNormalCurve: Boolean = true
)

data class CrosstabsCellsConfig(
    val observedCount: Boolean = true,
    val expectedCount: Boolean = false,
    val rowPercent: Boolean = false,
    val colPercent: Boolean = false,
    val totalPercent: Boolean = false,
    val includeChiSquare: Boolean = true,
    val includePhiCramer: Boolean = false,
    val includeContingency: Boolean = false,
    val includeLambda: Boolean = false,
    val includeUncertaintyCoeff: Boolean = false,
    val includeMcNemar: Boolean = false,
    val includeCochranMantelHaenszel: Boolean = false,
    val includeKappa: Boolean = false,
    val includeRisk: Boolean = false,
    val includeGamma: Boolean = false,
    val includeSomersD: Boolean = false,
    val includeKendallTauB: Boolean = false,
    val includeKendallTauC: Boolean = false,
    val includeSpearman: Boolean = false,
    val includeEta: Boolean = false,
    val includeContinuityAndFisher: Boolean = true,
    val residualsUnstd: Boolean = false,
    val residualsStd: Boolean = false,
    val residualsAdjStd: Boolean = false,
    val compareColProps: Boolean = false,
    val displayClusteredBarCharts: Boolean = false,
    val suppressTables: Boolean = false,
    val createApaStyleTable: Boolean = false,
    val hideSmallCountsLessThan: Int? = null,
    val alpha: Double = 0.05
)

object StatisticsEngine {

    private inline fun checkInterrupt(idx: Int) {
        EngineCancellation.checkInterrupt(idx)
    }

    val glossaryDefinitions: Map<String, String> = mapOf(
        "Frequency" to "The number of cases (observations) falling into a specific category or value.",
        "Percent" to "The percentage of all cases, including missing values, that fall into this category.",
        "Valid Percent" to "The percentage of non-missing (valid) cases that fall into this category.",
        "Cumulative Percent" to "The running total of valid percentages from the first category down to the current category.",
        "Count" to "The actual number of cases observed in the specified cell of the contingency table.",
        "Expected Count" to "The number of cases that would be expected in the cell if the row and column variables are statistically independent or unrelated to one another.",
        "Mean" to "The arithmetic average of valid numeric values (sum of values divided by valid N).",
        "Median" to "The middle value (50th percentile) at which half of the valid cases fall above and half fall below.",
        "Mode" to "The most frequently occurring value or category in the variable.",
        "Std. Deviation" to "Standard deviation: a measure of dispersion around the mean, equal to the square root of the variance.",
        "Variance" to "A measure of spread around the mean equal to the average squared deviation from the mean (N-1 denominator).",
        "Minimum" to "The smallest observed valid numeric value.",
        "Maximum" to "The largest observed valid numeric value.",
        "Chi-Square" to "Pearson Chi-Square tests the null hypothesis that the row and column variables are independent.",
        "% within Row" to "Percentage of cases within the current row category.",
        "% within Column" to "Percentage of cases within the current column category.",
        "Valid" to "Number of non-missing observations included in the analysis.",
        "Missing" to "Number of system-missing or user-missing observations excluded from valid statistics.",
        "Cronbach's Alpha" to "Internal consistency reliability coefficient ranging from 0 to 1; values >= 0.70 generally indicate acceptable scale reliability.",
        "KMO" to "Kaiser-Meyer-Olkin measure of sampling adequacy for Factor Analysis; values >= 0.60 indicate suitability for factor extraction.",
        "Bartlett" to "Bartlett's Test of Sphericity tests whether the correlation matrix differs significantly from an identity matrix (p < 0.05 desired for Factor Analysis).",
        "VIF" to "Variance Inflation Factor measures multicollinearity in regression; VIF > 5 or 10 (Tolerance < 0.1) warns of collinear predictors.",
        "Durbin-Watson" to "Tests autocorrelation in regression residuals; values near 2.0 (roughly 1.5 to 2.5) indicate independent errors.",
        "Levene's Test" to "Tests homogeneity of variances across groups in T-Test or ANOVA; p > 0.05 supports equal variances assumed.",
        "Mauchly's W" to "Tests the sphericity assumption in Repeated Measures ANOVA; if p < 0.05, use Greenhouse-Geisser or Huynh-Feldt corrected df.",
        "Mann-Whitney U" to "Nonparametric rank test comparing distributions of two independent groups.",
        "Kruskal-Wallis" to "Nonparametric one-way ANOVA on ranks across K independent groups.",
        "Wilcoxon" to "Nonparametric signed-ranks test comparing two related/paired measurements.",
        "Sobel" to "Sobel Z-test for significance of the indirect mediation effect (a * b) of X on Y through mediator M.",
        "Kaplan-Meier" to "Nonparametric survival curve estimator tracking cumulative proportion surviving across observed event times.",
        "Silhouette" to "Cluster cohesion and separation index (-1 to +1); >= 0.50 indicates good cluster quality."
    )

    private fun getSubgroups(dataset: Dataset): List<Pair<String?, List<Map<String, String>>>> {
        val activeRows = dataset.activeCases()
        val split = dataset.splitFileConfig
        if (!split.isActive) return listOf(null to activeRows)

        val groupVars = split.groupingVars.mapNotNull { dataset.getVariable(it) }
        if (groupVars.isEmpty()) return listOf(null to activeRows)

        val grouped = activeRows.groupBy { row ->
            groupVars.joinToString(" | ") { v ->
                val raw = row[v.name].orEmpty()
                val lbl = v.formatValue(raw, showValueLabels = true)
                "${v.label.ifBlank { v.name }} = $lbl"
            }
        }
        return grouped.entries.sortedBy { it.key }.map { it.key to it.value }
    }

    fun runFrequencies(
        dataset: Dataset,
        variableNames: List<String>,
        displayFrequencyTables: Boolean,
        statsConfig: FrequenciesStatsConfig,
        chartConfig: FrequenciesChartConfig,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = if (statsConfig.createApaStyleTables) PredefinedTableLooks.Academic else PredefinedTableLooks.byId(options.defaultTableLookId)
        val nodes = mutableListOf<OutputNode>()
        nodes.add(OutputNode.TitleNode(text = "Frequencies"))
        if (options.viewerShowLog) {
            nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        }

        val vars = variableNames.mapNotNull { dataset.getVariable(it) }
        val subgroups = getSubgroups(dataset)
        val splitMode = dataset.splitFileConfig.mode

        if (statsConfig.anySelected) {
            if (splitMode == SplitFileMode.ORGANIZE_BY_GROUPS && subgroups.size > 1) {
                subgroups.forEach { (groupLabel, rows) ->
                    vars.forEach { v ->
                        nodes.add(buildStatsTable(dataset, listOf(v), rows, statsConfig, look, options, subtitle = groupLabel.orEmpty()))
                    }
                }
            } else if (splitMode == SplitFileMode.COMPARE_GROUPS && subgroups.size > 1) {
                val records = mutableListOf<PivotRecord>()
                subgroups.forEach { (groupLabel, rows) ->
                    vars.forEach { v ->
                        val header = formatVarHeader(v, options)
                        val statsRows = computeVariableStatEntries(v, rows, statsConfig, dataset)
                        statsRows.forEach { (statName, statVal) ->
                            records.add(
                                PivotRecord(
                                    dimensions = mapOf(
                                        "Group" to (groupLabel ?: "All"),
                                        "Statistic" to statName,
                                        "Variable" to header
                                    ),
                                    metrics = mapOf("Value" to statVal)
                                )
                            )
                        }
                    }
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Statistics",
                        title = "Statistics",
                        allDimensions = listOf("Group", "Statistic", "Variable"),
                        rowDimensions = listOf("Group", "Statistic"),
                        colDimensions = listOf("Variable"),
                        metricColumns = listOf("Value"),
                        records = records,
                        tableLookStyle = look
                    )
                )
            } else {
                nodes.add(buildStatsTable(dataset, vars, subgroups.first().second, statsConfig, look, options))
            }
        }

        val hasWeight = dataset.weightVariable != null
        if (displayFrequencyTables) {
            subgroups.forEach { (groupLabel, rows) ->
                vars.forEach { v ->
                    val counts = HashMap<String, Double>(minOf(rows.size, 256))
                    var totalW = 0.0
                    var validW = 0.0
                    var missingW = 0.0
                    val varName = v.name
                    var rowIdx = 0
                    for (r in rows) {
                        checkInterrupt(rowIdx++)
                        val w = if (hasWeight) dataset.caseWeight(r) else 1.0
                        if (hasWeight && w <= 0.0) continue
                        totalW += w
                        val raw = r[varName]
                        if (v.isMissingValue(raw)) {
                            missingW += w
                        } else {
                            validW += w
                            val key = raw.orEmpty()
                            counts[key] = (counts[key] ?: 0.0) + w
                        }
                    }

                    val baseSorted = if (v.type.isNumericLike) {
                        EngineOptimizations.sortedWithNumericKeys(counts.keys)
                    } else {
                        counts.keys.sorted()
                    }
                    val sortedKeys = when (statsConfig.sortOrder) {
                        FreqSortOrder.ASC_VALUE -> baseSorted
                        FreqSortOrder.DESC_VALUE -> baseSorted.reversed()
                        FreqSortOrder.ASC_COUNT -> baseSorted.sortedBy { counts[it] ?: 0.0 }
                        FreqSortOrder.DESC_COUNT -> baseSorted.sortedByDescending { counts[it] ?: 0.0 }
                    }

                    val anyFracWeight = hasWeight && (
                        counts.values.any { abs(it - it.roundToInt()) >= 1e-6 } ||
                            abs(validW - validW.roundToInt()) >= 1e-6 ||
                            abs(missingW - missingW.roundToInt()) >= 1e-6
                        )

                    val records = ArrayList<PivotRecord>(sortedKeys.size + 3)
                    var cumulative = 0.0
                    for (rawKey in sortedKeys) {
                        val count = counts[rawKey] ?: 0.0
                        val pct = if (totalW > 0.0) count * 100.0 / totalW else 0.0
                        val validPct = if (validW > 0.0) count * 100.0 / validW else 0.0
                        cumulative += validPct
                        val catLabel = formatCategoryValue(v, rawKey, options)
                        records.add(
                            PivotRecord(
                                dimensions = mapOf("Validity" to "Valid", "Category" to catLabel),
                                metrics = mapOf(
                                    "Frequency" to formatCount(count),
                                    "Percent" to format1(pct),
                                    "Valid Percent" to format1(validPct),
                                    "Cumulative Percent" to format1(cumulative.coerceAtMost(100.0))
                                ),
                                numericMetrics = mapOf(
                                    "Frequency" to count,
                                    "Percent" to pct,
                                    "Valid Percent" to validPct,
                                    "Cumulative Percent" to cumulative.coerceAtMost(100.0)
                                )
                            )
                        )
                    }
                    val validTotalPct = if (totalW > 0.0) validW * 100.0 / totalW else 0.0
                    records.add(
                        PivotRecord(
                            dimensions = mapOf("Validity" to "Valid", "Category" to "Total"),
                            metrics = mapOf(
                                "Frequency" to formatCount(validW),
                                "Percent" to format1(validTotalPct),
                                "Valid Percent" to if (validW > 0.0) "100.0" else "0.0",
                                "Cumulative Percent" to ""
                            ),
                            isTotalRow = true
                        )
                    )
                    if (missingW > 0.0) {
                        val missPct = if (totalW > 0.0) missingW * 100.0 / totalW else 0.0
                        records.add(
                            PivotRecord(
                                dimensions = mapOf("Validity" to "Missing", "Category" to "System / User Missing"),
                                metrics = mapOf(
                                    "Frequency" to formatCount(missingW),
                                    "Percent" to format1(missPct),
                                    "Valid Percent" to "",
                                    "Cumulative Percent" to ""
                                )
                            )
                        )
                        records.add(
                            PivotRecord(
                                dimensions = mapOf("Validity" to "Total", "Category" to "Total"),
                                metrics = mapOf(
                                    "Frequency" to formatCount(totalW),
                                    "Percent" to "100.0",
                                    "Valid Percent" to "",
                                    "Cumulative Percent" to ""
                                ),
                                isTotalRow = true
                            )
                        )
                    }

                    val header = formatVarHeader(v, options)
                    val title = if (groupLabel != null) "$header ($groupLabel)" else header
                    val weightNote = if (hasWeight) "Cases weighted by ${dataset.weightVariable}." else ""
                    val footnote = listOfNotNull(groupLabel?.takeIf { it.isNotBlank() }, weightNote.takeIf { it.isNotBlank() }).joinToString(" | ")
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = header,
                            title = title,
                            footnote = footnote,
                            allDimensions = listOf("Validity", "Category"),
                            rowDimensions = listOf("Validity", "Category"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Frequency", "Percent", "Valid Percent", "Cumulative Percent"),
                            records = records,
                            tableLookStyle = look,
                            metricDecimals = mapOf("Frequency" to if (anyFracWeight) 1 else 0, "Percent" to 1, "Valid Percent" to 1, "Cumulative Percent" to 1)
                        )
                    )
                }
            }
        }

        if (chartConfig.type != FrequenciesChartType.NONE) {
            vars.forEach { v ->
                val chartSpec = when (chartConfig.type) {
                    FrequenciesChartType.BAR -> buildChart(
                        dataset = dataset,
                        chartType = ChartType.SIMPLE_BAR,
                        xVarName = v.name,
                        yVarName = null,
                        clusterVarName = null,
                        statistic = if (chartConfig.usePercentages) ChartStatistic.PERCENT else ChartStatistic.COUNT,
                        errorBarType = ErrorBarType.NONE,
                        title = formatVarHeader(v, options),
                        subtitle = "",
                        footnote = "",
                        showNormalCurve = false,
                        options = options
                    )
                    FrequenciesChartType.PIE -> buildChart(
                        dataset = dataset,
                        chartType = ChartType.PIE,
                        xVarName = v.name,
                        yVarName = null,
                        clusterVarName = null,
                        statistic = if (chartConfig.usePercentages) ChartStatistic.PERCENT else ChartStatistic.COUNT,
                        errorBarType = ErrorBarType.NONE,
                        title = formatVarHeader(v, options),
                        subtitle = "",
                        footnote = "",
                        showNormalCurve = false,
                        options = options
                    )
                    FrequenciesChartType.HISTOGRAM -> buildChart(
                        dataset = dataset,
                        chartType = ChartType.HISTOGRAM,
                        xVarName = v.name,
                        yVarName = null,
                        clusterVarName = null,
                        statistic = ChartStatistic.COUNT,
                        errorBarType = ErrorBarType.NONE,
                        title = "Histogram: ${formatVarHeader(v, options)}",
                        subtitle = "",
                        footnote = "",
                        showNormalCurve = chartConfig.showNormalCurve,
                        options = options
                    )
                    FrequenciesChartType.NONE -> null
                }
                if (chartSpec != null) {
                    nodes.add(OutputNode.ChartNode(label = chartSpec.title.ifBlank { v.name }, chartSpec = chartSpec))
                }
            }
        }

        return OutputSection(title = "Frequencies", nodes = nodes)
    }

    private fun buildStatsTable(
        dataset: Dataset,
        vars: List<VariableDef>,
        rows: List<Map<String, String>>,
        statsConfig: FrequenciesStatsConfig,
        look: com.example.model.TableLookStyle,
        options: AppOptions,
        subtitle: String = ""
    ): OutputNode.PivotTableNode {
        val records = mutableListOf<PivotRecord>()
        vars.forEach { v ->
            val header = formatVarHeader(v, options)
            computeVariableStatEntries(v, rows, statsConfig, dataset).forEach { (statName, statVal) ->
                records.add(
                    PivotRecord(
                        dimensions = mapOf("Statistic" to statName, "Variable" to header),
                        metrics = mapOf("Value" to statVal)
                    )
                )
            }
        }
        return OutputNode.PivotTableNode(
            label = "Statistics",
            title = "Statistics",
            footnote = subtitle,
            allDimensions = listOf("Statistic", "Variable"),
            rowDimensions = listOf("Statistic"),
            colDimensions = listOf("Variable"),
            metricColumns = listOf("Value"),
            records = records,
            tableLookStyle = look
        )
    }

    private fun computeVariableStatEntries(
        v: VariableDef,
        rows: List<Map<String, String>>,
        cfg: FrequenciesStatsConfig,
        dataset: Dataset? = null
    ): List<Pair<String, String>> {
        val hasWeight = dataset?.weightVariable != null
        val needSort = cfg.median || cfg.quartiles || cfg.customPercentiles.isNotEmpty() ||
            (cfg.cutPointsEqualGroups != null && cfg.cutPointsEqualGroups >= 2)
        val needMoments = cfg.skewness || cfg.kurtosis
        val varName = v.name
        var validW = 0.0
        var missingW = 0.0
        var numCount = 0
        var numW = 0.0
        var sumW = 0.0
        var meanAcc = 0.0
        var m2 = 0.0
        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        val modeCounts = if (cfg.mode) HashMap<String, Double>(64) else null
        var numBuf = if (needSort || needMoments) DoubleArray(minOf(rows.size, 1024).coerceAtLeast(16)) else DoubleArray(0)
        var wtBuf = if (hasWeight && (needSort || needMoments)) DoubleArray(minOf(rows.size, 1024).coerceAtLeast(16)) else DoubleArray(0)

        var rowIdx = 0
        for (r in rows) {
            checkInterrupt(rowIdx++)
            val w = if (hasWeight && dataset != null) dataset.caseWeight(r) else 1.0
            if (hasWeight && w <= 0.0) continue
            val raw = r[varName]
            if (v.isMissingValue(raw)) {
                missingW += w
                continue
            }
            validW += w
            if (modeCounts != null) {
                val key = raw.orEmpty()
                modeCounts[key] = (modeCounts[key] ?: 0.0) + w
            }
            val d = com.example.model.toLocalizedDoubleOrNull(raw)
            if (d != null) {
                if (needSort || needMoments) {
                    if (numCount == numBuf.size) {
                        numBuf = numBuf.copyOf(numBuf.size * 2)
                        if (hasWeight) wtBuf = wtBuf.copyOf(wtBuf.size * 2)
                    }
                    numBuf[numCount] = d
                    if (hasWeight) wtBuf[numCount] = w
                }
                numCount++
                numW += w
                sumW += w * d
                if (d < minVal) minVal = d
                if (d > maxVal) maxVal = d
                val delta = d - meanAcc
                meanAcc += (w / numW) * delta
                val delta2 = d - meanAcc
                m2 += w * delta * delta2
            }
        }

        var weightedSorted = false
        if (needSort && numCount > 0) {
            if (!hasWeight) {
                if (numCount > 1) Arrays.sort(numBuf, 0, numCount)
            } else {
                EngineOptimizations.sortParallelDoublesStable(numBuf, wtBuf, numCount)
                weightedSorted = true
            }
        }

        val varianceVal = if (numW > 1.0) m2 / (numW - 1.0) else 0.0
        val sdVal = if (numW > 1.0) sqrt(varianceVal.coerceAtLeast(0.0)) else 0.0
        val seMeanVal = if (numW > 1.0) sdVal / sqrt(numW) else 0.0

        var m3 = 0.0
        var m4 = 0.0
        if (needMoments && numW >= 3.0) {
            for (i in 0 until numCount) {
                val w = if (hasWeight) wtBuf[i] else 1.0
                val d = numBuf[i] - meanAcc
                val d2 = d * d
                m3 += w * d2 * d
                m4 += w * d2 * d2
            }
        }
        val skewVal = if (numW >= 3.0 && sdVal > 1e-12) {
            (numW / ((numW - 1.0) * (numW - 2.0))) * (m3 / (sdVal * sdVal * sdVal))
        } else 0.0
        val skewSe = if (numW >= 3.0) sqrt((6.0 * numW * (numW - 1.0)) / ((numW - 2.0) * (numW + 1.0) * (numW + 3.0))) else 0.0
        val kurtVal = if (numW >= 4.0 && varianceVal > 1e-12) {
            ((numW * (numW + 1.0)) / ((numW - 1.0) * (numW - 2.0) * (numW - 3.0))) * (m4 / (varianceVal * varianceVal)) -
                (3.0 * (numW - 1.0) * (numW - 1.0)) / ((numW - 2.0) * (numW - 3.0))
        } else 0.0
        val kurtSe = if (numW >= 4.0) 2.0 * skewSe * sqrt((numW * numW - 1.0) / ((numW - 3.0) * (numW + 5.0))) else 0.0

        // Grouped midpoint interpolation helper when valuesAreGroupMidpoints = true
        val groupedMidpoints: List<Pair<Double, Double>>? = if (cfg.valuesAreGroupMidpoints && needSort && numCount > 0) {
            val map = LinkedHashMap<Double, Double>()
            for (i in 0 until numCount) {
                val w = if (hasWeight) wtBuf[i] else 1.0
                map[numBuf[i]] = (map[numBuf[i]] ?: 0.0) + w
            }
            map.entries.sortedBy { it.key }.map { it.key to it.value }
        } else null

        fun groupedMidpointPercentile(p: Double): Double {
            val pts = groupedMidpoints ?: return 0.0
            if (pts.isEmpty()) return 0.0
            if (pts.size == 1) return pts[0].first
            val total = pts.sumOf { it.second }.coerceAtLeast(1e-12)
            val target = p.coerceIn(0.0, 1.0) * total
            var cum = 0.0
            for (idx in pts.indices) {
                val mid = pts[idx].first
                val freq = pts[idx].second
                val lower = if (idx == 0) mid - 0.5 * (pts[1].first - mid) else 0.5 * (pts[idx - 1].first + mid)
                val upper = if (idx == pts.lastIndex) mid + 0.5 * (mid - pts[idx - 1].first) else 0.5 * (mid + pts[idx + 1].first)
                if (cum + freq >= target || idx == pts.lastIndex) {
                    val frac = if (freq > 1e-12) ((target - cum) / freq).coerceIn(0.0, 1.0) else 0.5
                    return lower + frac * (upper - lower)
                }
                cum += freq
            }
            return pts.last().first
        }

        fun pctVal(p: Double): Double {
            if (cfg.valuesAreGroupMidpoints && groupedMidpoints != null) {
                return groupedMidpointPercentile(p)
            }
            return if (!weightedSorted) {
                percentileArray(numBuf, numCount, p)
            } else {
                weightedPercentile(numBuf, wtBuf, numCount, numW, p)
            }
        }

        val list = ArrayList<Pair<String, String>>(24)
        list.add("N Valid" to formatCount(validW))
        list.add("N Missing" to formatCount(missingW))
        if (cfg.mean) list.add("Mean" to if (numW > 0.0) format4(meanAcc) else ".")
        if (cfg.seMean) list.add("Std. Error of Mean" to if (numW > 1.0) format4(seMeanVal) else ".")
        if (cfg.median) list.add("Median" to if (numCount > 0) format4(pctVal(0.5)) else ".")
        if (cfg.mode && modeCounts != null) {
            val modeVal = modeCounts.maxByOrNull { it.value }?.key
            list.add("Mode" to (modeVal?.let { v.formatValue(it, true) } ?: "."))
        }
        if (cfg.stdDev) list.add("Std. Deviation" to if (numW > 1.0) format4(sdVal) else ".")
        if (cfg.variance) list.add("Variance" to if (numW > 1.0) format4(varianceVal) else ".")
        if (cfg.skewness) {
            list.add("Skewness" to if (numW >= 3.0) format3(skewVal) else ".")
            list.add("Std. Error of Skewness" to if (numW >= 3.0) format3(skewSe) else ".")
        }
        if (cfg.kurtosis) {
            list.add("Kurtosis" to if (numW >= 4.0) format3(kurtVal) else ".")
            list.add("Std. Error of Kurtosis" to if (numW >= 4.0) format3(kurtSe) else ".")
        }
        if (cfg.range) list.add("Range" to if (numCount > 0) format4(maxVal - minVal) else ".")
        if (cfg.minimum) list.add("Minimum" to if (numCount > 0) format2(minVal) else ".")
        if (cfg.maximum) list.add("Maximum" to if (numCount > 0) format2(maxVal) else ".")
        if (cfg.sum) list.add("Sum" to if (numW > 0.0) format2(sumW) else ".")
        val combinedPcts = buildList {
            if (cfg.quartiles) { add(25.0); add(50.0); add(75.0) }
            val nGroups = cfg.cutPointsEqualGroups
            if (nGroups != null && nGroups >= 2) {
                val g = nGroups.coerceAtMost(25)
                for (k in 1 until g) add((k * 100.0) / g)
            }
            addAll(cfg.customPercentiles.filter { it in 0.1..99.9 })
        }.distinctBy { (it * 100.0).roundToInt() }.sorted()

        combinedPcts.forEach { p ->
            val pLbl = if (abs(p - p.toInt()) < 1e-6) "Percentiles ${p.toInt()}" else "Percentiles ${format1(p)}"
            list.add(pLbl to if (numCount > 0) format4(pctVal(p / 100.0)) else ".")
        }
        return list
    }

    fun runDescriptives(
        dataset: Dataset,
        variableNames: List<String>,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection = runDescriptivesAdvanced(
        dataset = dataset,
        variableNames = variableNames,
        config = DescriptivesConfig(),
        options = options,
        syntaxUsed = syntaxUsed
    ).section

    fun runDescriptivesAdvanced(
        dataset: Dataset,
        variableNames: List<String>,
        config: DescriptivesConfig,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val activeIdx = dataset.getActiveIndices()
        val vars = variableNames.mapNotNull { dataset.getVariable(it) }

        data class DescRow(val varDef: VariableDef, val header: String, val n: Int, val mean: Double, val sd: Double, val metrics: LinkedHashMap<String, String>)
        val computed = ArrayList<DescRow>(vars.size)
        var currentDs = dataset
        val savedZNames = mutableListOf<String>()

        val hasWeight = currentDs.weightVariable != null
        for (v in vars) {
            var nUnweighted = 0
            var sumW = 0.0
            var sum = 0.0
            var meanAcc = 0.0
            var m2 = 0.0
            var minVal = Double.POSITIVE_INFINITY
            var maxVal = Double.NEGATIVE_INFINITY
            val colData = currentDs.getNumericColumn(v.name)
            for (pos in activeIdx.indices) {
                checkInterrupt(pos)
                val rowIdx = activeIdx[pos]
                val d = colData[rowIdx]
                if (d.isNaN()) continue
                val w = if (hasWeight) currentDs.caseWeight(currentDs.cases[rowIdx]) else 1.0
                if (hasWeight && w <= 0.0) continue
                nUnweighted++
                sumW += w
                sum += w * d
                if (d < minVal) minVal = d
                if (d > maxVal) maxVal = d
                val delta = d - meanAcc
                meanAcc += (w / sumW) * delta
                val delta2 = d - meanAcc
                m2 += w * delta * delta2
            }
            val variance = if (sumW > 1.0 && nUnweighted >= 2) m2 / (sumW - 1.0) else Double.NaN
            val sd = if (!variance.isNaN()) sqrt(variance) else Double.NaN
            val seMean = if (!sd.isNaN() && sumW > 0.0) sd / sqrt(sumW) else Double.NaN

            var skew = Double.NaN
            var skewSe = Double.NaN
            var kurt = Double.NaN
            var kurtSe = Double.NaN
            if ((config.skewness || config.kurtosis) && sumW >= 3.0 && nUnweighted >= 3 && !sd.isNaN() && sd > 1e-12) {
                var m3 = 0.0; var m4 = 0.0
                for (pos in activeIdx.indices) {
                    val rowIdx = activeIdx[pos]
                    val d = colData[rowIdx]
                    if (d.isNaN()) continue
                    val w = if (hasWeight) currentDs.caseWeight(currentDs.cases[rowIdx]) else 1.0
                    if (hasWeight && w <= 0.0) continue
                    val dev = d - meanAcc
                    val dev2 = dev * dev
                    m3 += w * dev2 * dev
                    m4 += w * dev2 * dev2
                }
                skew = (sumW / ((sumW - 1.0) * (sumW - 2.0))) * (m3 / (sd * sd * sd))
                skewSe = sqrt((6.0 * sumW * (sumW - 1.0)) / ((sumW - 2.0) * (sumW + 1.0) * (sumW + 3.0)))
                if (sumW >= 4.0 && variance > 1e-12) {
                    val nd = sumW
                    kurt = ((nd * (nd + 1.0)) / ((nd - 1.0) * (nd - 2.0) * (nd - 3.0))) * (m4 / (variance * variance)) -
                        (3.0 * (nd - 1.0) * (nd - 1.0)) / ((nd - 2.0) * (nd - 3.0))
                    kurtSe = 2.0 * skewSe * sqrt((nd * nd - 1.0) / ((nd - 3.0) * (nd + 5.0)).coerceAtLeast(1e-9))
                }
            }

            val m = linkedMapOf<String, String>("N" to formatCount(sumW))
            if (config.range) m["Range"] = if (sumW > 0.0) format2(maxVal - minVal) else "."
            if (config.minimum) m["Minimum"] = if (sumW > 0.0) format2(minVal) else "."
            if (config.maximum) m["Maximum"] = if (sumW > 0.0) format2(maxVal) else "."
            if (config.sum) m["Sum"] = if (sumW > 0.0) format2(sum) else "."
            if (config.mean) m["Mean"] = if (sumW > 0.0) format4(meanAcc) else "."
            if (config.seMean) m["SE Mean"] = if (!seMean.isNaN()) format4(seMean) else "."
            if (config.stdDev) m["Std. Deviation"] = if (!sd.isNaN()) format4(sd) else "."
            if (config.variance) m["Variance"] = if (!variance.isNaN()) format4(variance) else "."
            if (config.skewness) {
                m["Skewness"] = if (!skew.isNaN()) format3(skew) else "."
                m["SE Skew."] = if (!skewSe.isNaN()) format3(skewSe) else "."
            }
            if (config.kurtosis) {
                m["Kurtosis"] = if (!kurt.isNaN()) format3(kurt) else "."
                m["SE Kurt."] = if (!kurtSe.isNaN()) format3(kurtSe) else "."
            }
            computed.add(DescRow(v, formatVarHeader(v, options), nUnweighted, if (sumW > 0.0) meanAcc else Double.NaN, sd, m))

            // Optional Save standardized values as Z-score variables (Z<varName>)
            if (config.saveZScores && nUnweighted >= 2 && !sd.isNaN() && sd > 1e-12) {
                var zName = "Z${v.name}"
                var suffix = 1
                while (currentDs.variables.any { it.name.equals(zName, true) }) {
                    zName = "Z${v.name}_${suffix++}"
                }
                val zDef = VariableDef(
                    name = zName,
                    type = VariableType.NUMERIC,
                    decimals = 4,
                    label = "Zscore(${v.name})",
                    measure = MeasurementLevel.SCALE
                )
                val newVars = currentDs.variables + zDef
                val activeFlagArr = currentDs.activeFilterFlags
                val newCases = CompactRowMap.updateColumnAcrossCases(
                    cases = currentDs.cases,
                    variableNames = newVars.map { it.name },
                    targetCol = zName
                ) { rowIdx, _ ->
                    val isAct = if (rowIdx < activeFlagArr.size) activeFlagArr[rowIdx] else true
                    val d = colData[rowIdx]
                    if (isAct && !d.isNaN()) format4((d - meanAcc) / sd) else ""
                }
                currentDs = currentDs.copy(variables = newVars, cases = newCases)
                savedZNames.add(zName)
            }
        }

        val ordered = when (config.sortOrder) {
            DescriptivesSortOrder.VAR_LIST -> computed
            DescriptivesSortOrder.ALPHA -> computed.sortedBy { it.header.lowercase(Locale.US) }
            DescriptivesSortOrder.MEAN_ASC -> computed.sortedBy { if (it.mean.isNaN()) Double.POSITIVE_INFINITY else it.mean }
            DescriptivesSortOrder.MEAN_DESC -> computed.sortedByDescending { if (it.mean.isNaN()) Double.NEGATIVE_INFINITY else it.mean }
        }
        val records = ordered.map { PivotRecord(dimensions = mapOf("Variable" to it.header), metrics = it.metrics) }
        val metricCols = ordered.firstOrNull()?.metrics?.keys?.toList()
            ?: listOf("N", "Minimum", "Maximum", "Mean", "Std. Deviation")

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Descriptives"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        val note = if (savedZNames.isNotEmpty()) "Saved standardized z-score variable(s): ${savedZNames.joinToString(", ")}" else ""
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Descriptive Statistics",
                title = "Descriptive Statistics",
                footnote = note,
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = metricCols,
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(
            section = OutputSection(title = "Descriptives", nodes = nodes),
            updatedDataset = if (savedZNames.isNotEmpty()) currentDs else null
        )
    }

    fun runCrosstabs(
        dataset: Dataset,
        rowVarName: String,
        colVarName: String,
        layerVarName: String?,
        cells: CrosstabsCellsConfig,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = if (cells.createApaStyleTable) PredefinedTableLooks.Academic else PredefinedTableLooks.byId(options.defaultTableLookId)
        val rowVar = dataset.getVariable(rowVarName) ?: return OutputSection(title = "Crosstabs", nodes = emptyList())
        val colVar = dataset.getVariable(colVarName) ?: return OutputSection(title = "Crosstabs", nodes = emptyList())
        val layerVar = layerVarName?.let { dataset.getVariable(it) }

        val activeRows = dataset.activeCases()
        val rName = rowVar.name
        val cName = colVar.name
        val lName = layerVar?.name

        val hasWeight = dataset.weightVariable != null
        val rowKeySet = HashSet<String>()
        val colKeySet = HashSet<String>()
        val layerKeySet = HashSet<String>()
        val layerTotals = HashMap<String, Double>()
        val layerRowTotals = HashMap<String, HashMap<String, Double>>()
        val layerColTotals = HashMap<String, HashMap<String, Double>>()
        val layerJointCounts = HashMap<String, HashMap<Pair<String, String>, Double>>()
        var validW = 0.0
        var totalActiveW = 0.0
        var rowIdx = 0

        for (row in activeRows) {
            checkInterrupt(rowIdx++)
            val w = if (hasWeight) dataset.caseWeight(row) else 1.0
            if (hasWeight && w <= 0.0) continue
            totalActiveW += w
            val rv = row[rName]
            if (rowVar.isMissingValue(rv)) continue
            val cv = row[cName]
            if (colVar.isMissingValue(cv)) continue
            val lv = if (layerVar != null && lName != null) {
                val rawL = row[lName]
                if (layerVar.isMissingValue(rawL)) continue
                rawL.orEmpty()
            } else ""

            val rk = rv.orEmpty()
            val ck = cv.orEmpty()
            validW += w
            rowKeySet.add(rk)
            colKeySet.add(ck)
            layerKeySet.add(lv)

            layerTotals[lv] = (layerTotals[lv] ?: 0.0) + w
            val rTotMap = layerRowTotals.getOrPut(lv) { HashMap() }
            rTotMap[rk] = (rTotMap[rk] ?: 0.0) + w
            val cTotMap = layerColTotals.getOrPut(lv) { HashMap() }
            cTotMap[ck] = (cTotMap[ck] ?: 0.0) + w
            val jointMap = layerJointCounts.getOrPut(lv) { HashMap() }
            val cellKey = rk to ck
            jointMap[cellKey] = (jointMap[cellKey] ?: 0.0) + w
        }

        val missingW = totalActiveW - validW
        val validPct = if (totalActiveW > 0.0) validW * 100.0 / totalActiveW else 0.0
        val missPct = if (totalActiveW > 0.0) missingW * 100.0 / totalActiveW else 0.0

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Crosstabs"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val rowDimName = formatVarHeader(rowVar, options)
        val colDimName = formatVarHeader(colVar, options)
        val layerDimName = layerVar?.let { formatVarHeader(it, options) }
        val pairName = buildString {
            append(rowDimName)
            append(" * ")
            append(colDimName)
            if (layerDimName != null) append(" * $layerDimName")
        }

        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Processing Summary",
                title = "Case Processing Summary",
                footnote = if (hasWeight) "Cases weighted by ${dataset.weightVariable}." else "",
                allDimensions = listOf("Analysis", "Status"),
                rowDimensions = listOf("Analysis"),
                colDimensions = listOf("Status"),
                metricColumns = listOf("N", "Percent"),
                records = listOf(
                    PivotRecord(mapOf("Analysis" to pairName, "Status" to "Valid"), mapOf("N" to formatCount(validW), "Percent" to "${format1(validPct)}%")),
                    PivotRecord(mapOf("Analysis" to pairName, "Status" to "Missing"), mapOf("N" to formatCount(missingW), "Percent" to "${format1(missPct)}%")),
                    PivotRecord(mapOf("Analysis" to pairName, "Status" to "Total"), mapOf("N" to formatCount(totalActiveW), "Percent" to "100.0%"), isTotalRow = true)
                ),
                tableLookStyle = look
            )
        )

        val rowKeys = if (rowVar.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(rowKeySet) else rowKeySet.sorted()
        val colKeys = if (colVar.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(colKeySet) else colKeySet.sorted()
        val layerKeys = if (layerVar != null) layerKeySet.sorted() else listOf("")

        val rowLabelMap = rowKeys.associateWith { formatCategoryValue(rowVar, it, options) }
        val colLabelMap = colKeys.associateWith { formatCategoryValue(colVar, it, options) }
        val colSubscripts = colKeys.indices.associateWith { idx -> ('a' + (idx % 26)).toString() }
        val rowPctLabel = "% within $rowDimName"
        val colPctLabel = "% within $colDimName"

        val alphaClean = cells.alpha.coerceIn(0.001, 0.5)
        val aStr = String.format(Locale.US, "%.3f", alphaClean).trimEnd('0').trimEnd('.').let { if (it.startsWith("0.")) it.substring(1) else it }
        val ciLevel = 1.0 - alphaClean
        val ciLabel = if (abs(ciLevel * 100 - (ciLevel * 100).toInt()) < 1e-6) "${(ciLevel * 100).toInt()}%" else "${format1(ciLevel * 100)}%"

        val records = ArrayList<PivotRecord>(layerKeys.size * (rowKeys.size + 1) * (colKeys.size + 1) * 2)
        var chiSquare = 0.0
        var likelihoodRatio = 0.0
        var cellsBelow5 = 0

        layerKeys.forEachIndexed { lIdx, lKey ->
            val layerTotal = layerTotals[lKey] ?: 0.0
            val layerLabel = if (layerVar != null) formatCategoryValue(layerVar, lKey, options) else ""
            val rowTotals = layerRowTotals[lKey].orEmpty()
            val colTotals = layerColTotals[lKey].orEmpty()
            val jointCounts = layerJointCounts[lKey].orEmpty()
            val isFirstLayer = lIdx == 0

            fun emitCellStat(rLabel: String, cLabel: String, statName: String, value: String, isTotal: Boolean = false) {
                val dims = HashMap<String, String>(8)
                if (layerDimName != null) dims[layerDimName] = layerLabel
                dims[rowDimName] = rLabel
                dims[colDimName] = cLabel
                dims["Statistics"] = statName
                records.add(PivotRecord(dims, mapOf("Value" to value), isTotalRow = isTotal))
            }

            // Column proportion Bonferroni pairwise z-tests per row
            val colPropLetters = HashMap<Pair<String, String>, String>()
            if (cells.compareColProps && colKeys.size >= 2 && layerTotal > 0.0) {
                val numColPairs = (colKeys.size * (colKeys.size - 1) / 2).coerceAtLeast(1)
                for (rk in rowKeys) {
                    for (ci in colKeys.indices) {
                        val ckI = colKeys[ci]
                        val ni = colTotals[ckI] ?: 0.0
                        val oi = jointCounts[rk to ckI] ?: 0.0
                        val pi = if (ni > 0.0) oi / ni else 0.0
                        val matchedLetters = mutableListOf<String>()
                        for (cj in colKeys.indices) {
                            if (ci == cj) continue
                            val ckJ = colKeys[cj]
                            val nj = colTotals[ckJ] ?: 0.0
                            val oj = jointCounts[rk to ckJ] ?: 0.0
                            if (ni <= 0.0 || nj <= 0.0) continue
                            val pj = oj / nj
                            val pPool = (oi + oj) / (ni + nj)
                            val se = sqrt((pPool * (1.0 - pPool) * (1.0 / ni + 1.0 / nj)).coerceAtLeast(0.0))
                            val z = if (se > 1e-12) abs(pi - pj) / se else 0.0
                            val pAdj = (2.0 * (1.0 - ProbabilityDistributions.normalCdf(z)) * numColPairs).coerceAtMost(1.0)
                            if (pAdj >= alphaClean) {
                                matchedLetters.add(colSubscripts[cj] ?: "")
                            }
                        }
                        val allL = (listOf(colSubscripts[ci] ?: "") + matchedLetters).distinct().sorted().joinToString(",")
                        colPropLetters[rk to ckI] = allL
                    }
                }
            }

            for (rk in rowKeys) {
                val rLabel = rowLabelMap[rk] ?: rk
                val rTot = rowTotals[rk] ?: 0.0
                for (ck in colKeys) {
                    val colIdx = colKeys.indexOf(ck)
                    val cBaseLbl = colLabelMap[ck] ?: ck
                    val cLabel = if (cells.compareColProps) "$cBaseLbl (${colSubscripts[colIdx]})" else cBaseLbl
                    val cTot = colTotals[ck] ?: 0.0
                    val obs = jointCounts[rk to ck] ?: 0.0
                    val exp = if (layerTotal > 0.0) (rTot * cTot) / layerTotal else 0.0
                    if (isFirstLayer && exp > 0.0) {
                        val diff = obs - exp
                        chiSquare += (diff * diff) / exp
                        if (obs > 0.0) likelihoodRatio += 2.0 * obs * ln(obs / exp)
                        if (exp < 5.0) cellsBelow5++
                    }
                    val hideThresh = cells.hideSmallCountsLessThan?.takeIf { it > 1 }
                    val obsStr = if (hideThresh != null && obs > 0.0 && obs < hideThresh) "<$hideThresh" else formatCount(obs)
                    val countDisplay = if (cells.compareColProps) {
                        val ltrs = colPropLetters[rk to ck].orEmpty()
                        if (ltrs.isNotEmpty()) "$obsStr ($ltrs)" else obsStr
                    } else obsStr
                    if (cells.observedCount) emitCellStat(rLabel, cLabel, "Count", countDisplay)
                    if (cells.expectedCount) emitCellStat(rLabel, cLabel, "Expected Count", format1(exp))
                    if (cells.rowPercent) emitCellStat(rLabel, cLabel, rowPctLabel, "${format1(if (rTot > 0.0) obs * 100.0 / rTot else 0.0)}%")
                    if (cells.colPercent) emitCellStat(rLabel, cLabel, colPctLabel, "${format1(if (cTot > 0.0) obs * 100.0 / cTot else 0.0)}%")
                    if (cells.totalPercent) emitCellStat(rLabel, cLabel, "% of Total", "${format1(if (layerTotal > 0.0) obs * 100.0 / layerTotal else 0.0)}%")
                    if (cells.residualsUnstd) emitCellStat(rLabel, cLabel, "Residual", format1(obs - exp))
                    if (cells.residualsStd) {
                        val stdR = if (exp > 1e-12) (obs - exp) / sqrt(exp) else 0.0
                        emitCellStat(rLabel, cLabel, "Std. Residual", format1(stdR))
                    }
                    if (cells.residualsAdjStd) {
                        val pr = if (layerTotal > 0.0) rTot / layerTotal else 0.0
                        val pc = if (layerTotal > 0.0) cTot / layerTotal else 0.0
                        val denom = sqrt((exp * (1.0 - pr) * (1.0 - pc)).coerceAtLeast(1e-12))
                        val adjR = if (exp > 1e-12) (obs - exp) / denom else 0.0
                        emitCellStat(rLabel, cLabel, "Adjusted Residual", format1(adjR))
                    }
                }
                if (cells.observedCount) emitCellStat(rLabel, "Total", "Count", formatCount(rTot), isTotal = true)
                if (cells.expectedCount) emitCellStat(rLabel, "Total", "Expected Count", format1(rTot), isTotal = true)
                if (cells.rowPercent) emitCellStat(rLabel, "Total", rowPctLabel, "100.0%", isTotal = true)
                if (cells.colPercent) emitCellStat(rLabel, "Total", colPctLabel, "${format1(if (layerTotal > 0.0) rTot * 100.0 / layerTotal else 0.0)}%", isTotal = true)
                if (cells.totalPercent) emitCellStat(rLabel, "Total", "% of Total", "${format1(if (layerTotal > 0.0) rTot * 100.0 / layerTotal else 0.0)}%", isTotal = true)
            }

            for (ck in colKeys) {
                val colIdx = colKeys.indexOf(ck)
                val cBaseLbl = colLabelMap[ck] ?: ck
                val cLabel = if (cells.compareColProps) "$cBaseLbl (${colSubscripts[colIdx]})" else cBaseLbl
                val cTot = colTotals[ck] ?: 0.0
                if (cells.observedCount) emitCellStat("Total", cLabel, "Count", formatCount(cTot), isTotal = true)
                if (cells.expectedCount) emitCellStat("Total", cLabel, "Expected Count", format1(cTot), isTotal = true)
                if (cells.rowPercent) emitCellStat("Total", cLabel, rowPctLabel, "${format1(if (layerTotal > 0.0) cTot * 100.0 / layerTotal else 0.0)}%", isTotal = true)
                if (cells.colPercent) emitCellStat("Total", cLabel, colPctLabel, "100.0%", isTotal = true)
                if (cells.totalPercent) emitCellStat("Total", cLabel, "% of Total", "${format1(if (layerTotal > 0.0) cTot * 100.0 / layerTotal else 0.0)}%", isTotal = true)
            }
            if (cells.observedCount) emitCellStat("Total", "Total", "Count", formatCount(layerTotal), isTotal = true)
            if (cells.expectedCount) emitCellStat("Total", "Total", "Expected Count", format1(layerTotal), isTotal = true)
            if (cells.rowPercent) emitCellStat("Total", "Total", rowPctLabel, "100.0%", isTotal = true)
            if (cells.colPercent) emitCellStat("Total", "Total", colPctLabel, "100.0%", isTotal = true)
            if (cells.totalPercent) emitCellStat("Total", "Total", "% of Total", "100.0%", isTotal = true)
        }

        val allDims = buildList {
            if (layerDimName != null) add(layerDimName)
            add(rowDimName)
            add(colDimName)
            add("Statistics")
        }
        val defaultRows = buildList {
            if (layerDimName != null) add(layerDimName)
            add(rowDimName)
            add("Statistics")
        }

        if (!cells.suppressTables) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "$pairName Crosstabulation",
                    title = "$pairName Crosstabulation",
                    footnote = buildList {
                        if (cells.compareColProps) add("Each subscript letter denotes a subset of $colDimName categories whose column proportions do not differ significantly at the $aStr level.")
                        cells.hideSmallCountsLessThan?.takeIf { it > 1 }?.let { add("Cell counts less than $it are suppressed as <$it.") }
                    }.joinToString(" "),
                    allDimensions = allDims,
                    rowDimensions = defaultRows,
                    colDimensions = listOf(colDimName),
                    layerDimensions = emptyList(),
                    metricColumns = listOf("Value"),
                    records = records,
                    tableLookStyle = look
                )
            )
        }

        val firstLayer = layerKeys.first()
        val nLayer1 = layerTotals[firstLayer] ?: 0.0
        val rTot1 = layerRowTotals[firstLayer].orEmpty()
        val cTot1 = layerColTotals[firstLayer].orEmpty()
        val joint1 = layerJointCounts[firstLayer].orEmpty()

        if (cells.includeChiSquare && rowKeys.size > 1 && colKeys.size > 1 && nLayer1 > 0.0) {
            val df = (rowKeys.size - 1) * (colKeys.size - 1)
            val pExactChi = ProbabilityDistributions.pValueChiSquare(chiSquare, df.toDouble())
            val decision = if (pExactChi < alphaClean) "Reject H0 (p < $aStr)" else "Retain H0 (p >= $aStr)"
            val chiRecs = mutableListOf(
                PivotRecord(
                    dimensions = mapOf("Test" to "Pearson Chi-Square"),
                    metrics = mapOf(
                        "Value" to format3(chiSquare),
                        "df" to df.toString(),
                        "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(pExactChi),
                        "Exact Sig. (2-sided)" to "",
                        "Decision ($aStr)" to decision
                    )
                )
            )
            if (cells.includeContinuityAndFisher) {
                if (rowKeys.size == 2 && colKeys.size == 2) {
                    val a = joint1[rowKeys[0] to colKeys[0]] ?: 0.0
                    val b = joint1[rowKeys[0] to colKeys[1]] ?: 0.0
                    val c = joint1[rowKeys[1] to colKeys[0]] ?: 0.0
                    val d = joint1[rowKeys[1] to colKeys[1]] ?: 0.0
                    val n22 = (a + b + c + d).coerceAtLeast(1.0)
                    val ab = (a + b).coerceAtLeast(1e-9); val cd = (c + d).coerceAtLeast(1e-9)
                    val ac = (a + c).coerceAtLeast(1e-9); val bd = (b + d).coerceAtLeast(1e-9)
                    val yatesNum = max(0.0, abs(a * d - b * c) - n22 / 2.0)
                    val yatesChi2 = (n22 * yatesNum * yatesNum) / (ab * cd * ac * bd)
                    val yatesP = ProbabilityDistributions.pValueChiSquare(yatesChi2, 1.0)
                    chiRecs.add(
                        PivotRecord(
                            mapOf("Test" to "Continuity Correction (b)"),
                            mapOf(
                                "Value" to format3(yatesChi2),
                                "df" to "1",
                                "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(yatesP),
                                "Exact Sig. (2-sided)" to "",
                                "Decision ($aStr)" to if (yatesP < alphaClean) "Reject H0" else "Retain H0"
                            )
                        )
                    )
                }
                val lrP = ProbabilityDistributions.pValueChiSquare(likelihoodRatio, df.toDouble())
                chiRecs.add(
                    PivotRecord(
                        mapOf("Test" to "Likelihood Ratio"),
                        mapOf(
                            "Value" to format3(likelihoodRatio),
                            "df" to "$df",
                            "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(lrP),
                            "Exact Sig. (2-sided)" to "",
                            "Decision ($aStr)" to if (lrP < alphaClean) "Reject H0" else "Retain H0"
                        )
                    )
                )
                if (rowKeys.size == 2 && colKeys.size == 2) {
                    val a = (joint1[rowKeys[0] to colKeys[0]] ?: 0.0).roundToInt()
                    val b = (joint1[rowKeys[0] to colKeys[1]] ?: 0.0).roundToInt()
                    val c = (joint1[rowKeys[1] to colKeys[0]] ?: 0.0).roundToInt()
                    val d = (joint1[rowKeys[1] to colKeys[1]] ?: 0.0).roundToInt()
                    val pFisher = fisherExactTwoSided(a, b, c, d)
                    chiRecs.add(
                        PivotRecord(
                            mapOf("Test" to "Fisher's Exact Test"),
                            mapOf(
                                "Value" to "",
                                "df" to "",
                                "Asymp. Sig. (2-sided)" to "",
                                "Exact Sig. (2-sided)" to ProbabilityDistributions.formatSig(pFisher),
                                "Decision ($aStr)" to if (pFisher < alphaClean) "Reject H0" else "Retain H0"
                            )
                        )
                    )
                }
                // Linear-by-Linear Association (ordinal-by-ordinal numeric correlation^2 * (N-1))
                val rNums = rowKeys.mapIndexed { i, rk -> com.example.model.toLocalizedDoubleOrNull(rk) ?: (i + 1).toDouble() }
                val cNums = colKeys.mapIndexed { j, ck -> com.example.model.toLocalizedDoubleOrNull(ck) ?: (j + 1).toDouble() }
                var sumR = 0.0; var sumC = 0.0
                for (i in rowKeys.indices) for (j in colKeys.indices) {
                    val cnt = joint1[rowKeys[i] to colKeys[j]] ?: 0.0
                    sumR += cnt * rNums[i]; sumC += cnt * cNums[j]
                }
                val mR = sumR / nLayer1; val mC = sumC / nLayer1
                var srr = 0.0; var scc = 0.0; var src = 0.0
                for (i in rowKeys.indices) for (j in colKeys.indices) {
                    val cnt = joint1[rowKeys[i] to colKeys[j]] ?: 0.0
                    val dr = rNums[i] - mR; val dc = cNums[j] - mC
                    srr += cnt * dr * dr; scc += cnt * dc * dc; src += cnt * dr * dc
                }
                val rLin = if (srr > 1e-12 && scc > 1e-12) src / sqrt(srr * scc) else 0.0
                val lblChi2 = (nLayer1 - 1.0).coerceAtLeast(0.0) * rLin * rLin
                val lblP = ProbabilityDistributions.pValueChiSquare(lblChi2, 1.0)
                chiRecs.add(
                    PivotRecord(
                        mapOf("Test" to "Linear-by-Linear Association"),
                        mapOf(
                            "Value" to format3(lblChi2),
                            "df" to "1",
                            "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(lblP),
                            "Exact Sig. (2-sided)" to "",
                            "Decision ($aStr)" to if (lblP < alphaClean) "Reject H0" else "Retain H0"
                        )
                    )
                )
            }
            if (cells.includeMcNemar && rowKeys.size == 2 && colKeys.size == 2) {
                val b = joint1[rowKeys[0] to colKeys[1]] ?: 0.0
                val c = joint1[rowKeys[1] to colKeys[0]] ?: 0.0
                val bc = b + c
                val mcChi2 = if (bc > 0.0) (max(0.0, abs(b - c) - 1.0)).pow(2) / bc else 0.0
                val mcP = ProbabilityDistributions.pValueChiSquare(mcChi2, 1.0)
                chiRecs.add(
                    PivotRecord(
                        mapOf("Test" to "McNemar Test"),
                        mapOf(
                            "Value" to format3(mcChi2),
                            "df" to "1",
                            "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(mcP),
                            "Exact Sig. (2-sided)" to "",
                            "Decision ($aStr)" to if (mcP < alphaClean) "Reject H0" else "Retain H0"
                        )
                    )
                )
            }
            chiRecs.add(
                PivotRecord(
                    dimensions = mapOf("Test" to "N of Valid Cases"),
                    metrics = mapOf("Value" to formatCount(validW), "df" to "", "Asymp. Sig. (2-sided)" to "", "Exact Sig. (2-sided)" to "", "Decision ($aStr)" to ""),
                    isTotalRow = true
                )
            )
            val totalCells = rowKeys.size * colKeys.size
            val below5Pct = if (totalCells > 0) cellsBelow5 * 100.0 / totalCells else 0.0
            val chiNote = "$cellsBelow5 cells (${format1(below5Pct)}%) have expected count less than 5."
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Chi-Square Tests",
                    title = "Chi-Square Tests",
                    footnote = chiNote,
                    allDimensions = listOf("Test"),
                    rowDimensions = listOf("Test"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value", "df", "Asymp. Sig. (2-sided)", "Exact Sig. (2-sided)", "Decision ($aStr)"),
                    records = chiRecs,
                    tableLookStyle = look
                )
            )
        } else if (cells.includeMcNemar && rowKeys.size == 2 && colKeys.size == 2 && nLayer1 > 0.0) {
            val b = joint1[rowKeys[0] to colKeys[1]] ?: 0.0
            val c = joint1[rowKeys[1] to colKeys[0]] ?: 0.0
            val bc = b + c
            val mcChi2 = if (bc > 0.0) (max(0.0, abs(b - c) - 1.0)).pow(2) / bc else 0.0
            val mcP = ProbabilityDistributions.pValueChiSquare(mcChi2, 1.0)
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Chi-Square Tests (McNemar)",
                    title = "Chi-Square Tests",
                    allDimensions = listOf("Test"),
                    rowDimensions = listOf("Test"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value", "df", "Asymp. Sig. (2-sided)", "Decision ($aStr)"),
                    records = listOf(
                        PivotRecord(mapOf("Test" to "McNemar Test"), mapOf("Value" to format3(mcChi2), "df" to "1", "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(mcP), "Decision ($aStr)" to if (mcP < alphaClean) "Reject H0" else "Retain H0")),
                        PivotRecord(mapOf("Test" to "N of Valid Cases"), mapOf("Value" to formatCount(validW), "df" to "", "Asymp. Sig. (2-sided)" to "", "Decision ($aStr)" to ""), isTotalRow = true)
                    ),
                    tableLookStyle = look
                )
            )
        }

        // Symmetric Measures (Nominal, Ordinal, Interval-by-Interval, Agreement)
        val wantOrdinal = cells.includeGamma || cells.includeKendallTauB || cells.includeKendallTauC || cells.includeSpearman
        if ((cells.includePhiCramer || cells.includeContingency || cells.includeKappa || wantOrdinal) &&
            rowKeys.size > 1 && colKeys.size > 1 && nLayer1 > 0.0
        ) {
            val symRecs = mutableListOf<PivotRecord>()
            val df = (rowKeys.size - 1) * (colKeys.size - 1)
            val pChi = ProbabilityDistributions.pValueChiSquare(chiSquare, df.toDouble())
            if (cells.includePhiCramer) {
                val phi = sqrt(chiSquare / nLayer1)
                val minDimMinus1 = max(1, min(rowKeys.size, colKeys.size) - 1)
                val cramerV = sqrt(chiSquare / (nLayer1 * minDimMinus1))
                symRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal", "Measure" to "Phi"), mapOf("Value" to format3(phi), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to ProbabilityDistributions.formatSig(pChi))))
                symRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal", "Measure" to "Cramer's V"), mapOf("Value" to format3(cramerV), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to ProbabilityDistributions.formatSig(pChi))))
            }
            if (cells.includeContingency) {
                val cc = sqrt(chiSquare / (chiSquare + nLayer1))
                symRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal", "Measure" to "Contingency Coefficient"), mapOf("Value" to format3(cc), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to ProbabilityDistributions.formatSig(pChi))))
            }
            if (wantOrdinal) {
                val rCount = rowKeys.size
                val cCount = colKeys.size
                val nMat = Array(rCount) { i -> DoubleArray(cCount) { j -> joint1[rowKeys[i] to colKeys[j]] ?: 0.0 } }
                var pDoubled = 0.0
                var qDoubled = 0.0
                val cMat = Array(rCount) { DoubleArray(cCount) }
                val dMat = Array(rCount) { DoubleArray(cCount) }
                for (i in 0 until rCount) {
                    for (j in 0 until cCount) {
                        var conc = 0.0; var disc = 0.0
                        for (k in 0 until rCount) {
                            for (l in 0 until cCount) {
                                val nkl = nMat[k][l]
                                if ((k > i && l > j) || (k < i && l < j)) conc += nkl
                                else if ((k > i && l < j) || (k < i && l > j)) disc += nkl
                            }
                        }
                        cMat[i][j] = conc
                        dMat[i][j] = disc
                        pDoubled += nMat[i][j] * conc
                        qDoubled += nMat[i][j] * disc
                    }
                }
                val sumCD2 = (0 until rCount).sumOf { i ->
                    (0 until cCount).sumOf { j ->
                        val diff = cMat[i][j] - dMat[i][j]
                        nMat[i][j] * diff * diff
                    }
                }
                val pqDiff = pDoubled - qDoubled
                val pqSum = pDoubled + qDoubled
                val baseSumTerm = max(0.0, sumCD2 - (pqDiff * pqDiff) / nLayer1)
                val dr = max(1e-12, nLayer1 * nLayer1 - rowKeys.sumOf { (rTot1[it] ?: 0.0).pow(2) })
                val dc = max(1e-12, nLayer1 * nLayer1 - colKeys.sumOf { (cTot1[it] ?: 0.0).pow(2) })

                if (cells.includeKendallTauB) {
                    val tauB = pqDiff / sqrt(dr * dc)
                    val ase0 = (2.0 / sqrt(dr * dc)) * sqrt(baseSumTerm)
                    val tVal = if (ase0 > 1e-12) tauB / ase0 else 0.0
                    val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(tVal)))
                    symRecs.add(PivotRecord(mapOf("Category" to "Ordinal by Ordinal", "Measure" to "Kendall's tau-b"), mapOf("Value" to format3(tauB), "Approx. Std. Error" to format3(ase0), "Approx. T" to format3(tVal), "Approx. Sig." to ProbabilityDistributions.formatSig(pVal))))
                }
                if (cells.includeKendallTauC) {
                    val mDim = min(rCount, cCount).coerceAtLeast(2)
                    val tauC = (mDim * pqDiff) / (nLayer1 * nLayer1 * (mDim - 1))
                    val ase0 = ((2.0 * mDim) / (nLayer1 * nLayer1 * (mDim - 1))) * sqrt(baseSumTerm)
                    val tVal = if (ase0 > 1e-12) tauC / ase0 else 0.0
                    val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(tVal)))
                    symRecs.add(PivotRecord(mapOf("Category" to "Ordinal by Ordinal", "Measure" to "Kendall's tau-c"), mapOf("Value" to format3(tauC), "Approx. Std. Error" to format3(ase0), "Approx. T" to format3(tVal), "Approx. Sig." to ProbabilityDistributions.formatSig(pVal))))
                }
                if (cells.includeGamma) {
                    val gamma = if (pqSum > 1e-12) pqDiff / pqSum else 0.0
                    val aseG = if (pqSum > 1e-12) {
                        val sG = (0 until rCount).sumOf { i ->
                            (0 until cCount).sumOf { j ->
                                val term = qDoubled * cMat[i][j] - pDoubled * dMat[i][j]
                                nMat[i][j] * term * term
                            }
                        }
                        (4.0 / (pqSum * pqSum)) * sqrt(sG)
                    } else 0.0
                    val ase0 = if (pqSum > 1e-12) (2.0 / pqSum) * sqrt(baseSumTerm) else 0.0
                    val tVal = if (ase0 > 1e-12) gamma / ase0 else 0.0
                    val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(tVal)))
                    symRecs.add(PivotRecord(mapOf("Category" to "Ordinal by Ordinal", "Measure" to "Gamma"), mapOf("Value" to format3(gamma), "Approx. Std. Error" to format3(aseG), "Approx. T" to format3(tVal), "Approx. Sig." to ProbabilityDistributions.formatSig(pVal))))
                }
                if (cells.includeSpearman && nLayer1 > 2.0) {
                    val rRanks = DoubleArray(rCount)
                    var cumR = 0.0
                    for (i in 0 until rCount) {
                        val cnt = rTot1[rowKeys[i]] ?: 0.0
                        rRanks[i] = cumR + 0.5 * (cnt + 1.0)
                        cumR += cnt
                    }
                    val cRanks = DoubleArray(cCount)
                    var cumC = 0.0
                    for (j in 0 until cCount) {
                        val cnt = cTot1[colKeys[j]] ?: 0.0
                        cRanks[j] = cumC + 0.5 * (cnt + 1.0)
                        cumC += cnt
                    }
                    val meanRank = 0.5 * (nLayer1 + 1.0)
                    var srr = 0.0; var scc = 0.0; var src = 0.0
                    for (i in 0 until rCount) {
                        val drRank = rRanks[i] - meanRank
                        srr += (rTot1[rowKeys[i]] ?: 0.0) * drRank * drRank
                    }
                    for (j in 0 until cCount) {
                        val dcRank = cRanks[j] - meanRank
                        scc += (cTot1[colKeys[j]] ?: 0.0) * dcRank * dcRank
                    }
                    for (i in 0 until rCount) for (j in 0 until cCount) {
                        src += nMat[i][j] * (rRanks[i] - meanRank) * (cRanks[j] - meanRank)
                    }
                    val rho = if (srr > 1e-12 && scc > 1e-12) (src / sqrt(srr * scc)).coerceIn(-1.0, 1.0) else 0.0
                    val tS = if (abs(rho) < 1.0 - 1e-12) rho * sqrt((nLayer1 - 2.0) / (1.0 - rho * rho)) else 0.0
                    val pS = ProbabilityDistributions.pValueT(tS, (nLayer1 - 2.0).coerceAtLeast(1.0))
                    val aseS = sqrt(((1.0 - rho * rho) / (nLayer1 - 2.0)).coerceAtLeast(0.0))
                    symRecs.add(PivotRecord(mapOf("Category" to "Interval by Interval", "Measure" to "Spearman Correlation"), mapOf("Value" to format3(rho), "Approx. Std. Error" to format3(aseS), "Approx. T" to format3(tS), "Approx. Sig." to ProbabilityDistributions.formatSig(pS))))
                }
            }
            if (cells.includeKappa && rowKeys.size == colKeys.size) {
                var p0 = 0.0; var pe = 0.0
                for (idx in rowKeys.indices) {
                    val rk = rowKeys[idx]; val ck = colKeys[idx]
                    p0 += (joint1[rk to ck] ?: 0.0) / nLayer1
                    pe += ((rTot1[rk] ?: 0.0) / nLayer1) * ((cTot1[ck] ?: 0.0) / nLayer1)
                }
                val kappa = if (1.0 - pe > 1e-12) (p0 - pe) / (1.0 - pe) else 0.0
                val seK = sqrt((p0 * (1.0 - p0)) / (nLayer1 * (1.0 - pe).pow(2)).coerceAtLeast(1e-12))
                val zK = if (seK > 1e-12) kappa / seK else 0.0
                val pK = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(zK)))
                symRecs.add(PivotRecord(mapOf("Category" to "Measure of Agreement", "Measure" to "Kappa"), mapOf("Value" to format3(kappa), "Approx. Std. Error" to format3(seK), "Approx. T" to format3(zK), "Approx. Sig." to ProbabilityDistributions.formatSig(pK))))
            }
            if (symRecs.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Symmetric Measures",
                        title = "Symmetric Measures",
                        allDimensions = listOf("Category", "Measure"),
                        rowDimensions = listOf("Category", "Measure"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Value", "Approx. Std. Error", "Approx. T", "Approx. Sig."),
                        records = symRecs,
                        tableLookStyle = look
                    )
                )
            }
        }

        // Directional Measures (Lambda, Uncertainty Coefficient, Somers' d & Eta)
        if ((cells.includeLambda || cells.includeUncertaintyCoeff || cells.includeSomersD || cells.includeEta) &&
            rowKeys.size > 1 && colKeys.size > 1 && nLayer1 > 0.0
        ) {
            val dirRecs = mutableListOf<PivotRecord>()
            if (cells.includeLambda) {
                val maxR = rowKeys.maxOf { rTot1[it] ?: 0.0 }
                val maxC = colKeys.maxOf { cTot1[it] ?: 0.0 }
                val sumColMaxR = colKeys.sumOf { ck -> rowKeys.maxOf { rk -> joint1[rk to ck] ?: 0.0 } }
                val sumRowMaxC = rowKeys.sumOf { rk -> colKeys.maxOf { ck -> joint1[rk to ck] ?: 0.0 } }
                val lamRDen = (nLayer1 - maxR).coerceAtLeast(0.0)
                val lamCDen = (nLayer1 - maxC).coerceAtLeast(0.0)
                val lamSymDen = (2.0 * nLayer1 - maxR - maxC).coerceAtLeast(0.0)
                val lamR = if (lamRDen > 1e-12) ((sumColMaxR - maxR) / lamRDen).coerceIn(0.0, 1.0) else 0.0
                val lamC = if (lamCDen > 1e-12) ((sumRowMaxC - maxC) / lamCDen).coerceIn(0.0, 1.0) else 0.0
                val lamSym = if (lamSymDen > 1e-12) ((sumColMaxR + sumRowMaxC - maxR - maxC) / lamSymDen).coerceIn(0.0, 1.0) else 0.0
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Lambda", "Measure" to "Symmetric"), mapOf("Value" to format3(lamSym), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Lambda", "Measure" to "$rowDimName Dependent"), mapOf("Value" to format3(lamR), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Lambda", "Measure" to "$colDimName Dependent"), mapOf("Value" to format3(lamC), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
            }
            if (cells.includeUncertaintyCoeff) {
                var ux = 0.0; var uy = 0.0; var uxy = 0.0
                for (rk in rowKeys) {
                    val p = (rTot1[rk] ?: 0.0) / nLayer1
                    if (p > 1e-12) ux -= p * ln(p)
                }
                for (ck in colKeys) {
                    val p = (cTot1[ck] ?: 0.0) / nLayer1
                    if (p > 1e-12) uy -= p * ln(p)
                }
                for (rk in rowKeys) for (ck in colKeys) {
                    val p = (joint1[rk to ck] ?: 0.0) / nLayer1
                    if (p > 1e-12) uxy -= p * ln(p)
                }
                val mi = (ux + uy - uxy).coerceAtLeast(0.0)
                val uSym = if (ux + uy > 1e-12) (2.0 * mi / (ux + uy)).coerceIn(0.0, 1.0) else 0.0
                val uRDep = if (ux > 1e-12) (mi / ux).coerceIn(0.0, 1.0) else 0.0
                val uCDep = if (uy > 1e-12) (mi / uy).coerceIn(0.0, 1.0) else 0.0
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Uncertainty Coefficient", "Measure" to "Symmetric"), mapOf("Value" to format3(uSym), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Uncertainty Coefficient", "Measure" to "$rowDimName Dependent"), mapOf("Value" to format3(uRDep), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Nominal — Uncertainty Coefficient", "Measure" to "$colDimName Dependent"), mapOf("Value" to format3(uCDep), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
            }
            if (cells.includeSomersD) {
                val rCount = rowKeys.size
                val cCount = colKeys.size
                val nMat = Array(rCount) { i -> DoubleArray(cCount) { j -> joint1[rowKeys[i] to colKeys[j]] ?: 0.0 } }
                var pDoubled = 0.0
                var qDoubled = 0.0
                var sumCD2 = 0.0
                for (i in 0 until rCount) {
                    for (j in 0 until cCount) {
                        var conc = 0.0; var disc = 0.0
                        for (k in 0 until rCount) for (l in 0 until cCount) {
                            val nkl = nMat[k][l]
                            if ((k > i && l > j) || (k < i && l < j)) conc += nkl
                            else if ((k > i && l < j) || (k < i && l > j)) disc += nkl
                        }
                        pDoubled += nMat[i][j] * conc
                        qDoubled += nMat[i][j] * disc
                        val diff = conc - disc
                        sumCD2 += nMat[i][j] * diff * diff
                    }
                }
                val pqDiff = pDoubled - qDoubled
                val baseSumTerm = max(0.0, sumCD2 - (pqDiff * pqDiff) / nLayer1)
                val dr = max(1e-12, nLayer1 * nLayer1 - rowKeys.sumOf { (rTot1[it] ?: 0.0).pow(2) })
                val dc = max(1e-12, nLayer1 * nLayer1 - colKeys.sumOf { (cTot1[it] ?: 0.0).pow(2) })
                val dSymDen = max(1e-12, 0.5 * (dr + dc))
                fun addSomers(depName: String, denom: Double) {
                    val dVal = pqDiff / denom
                    val ase0 = (2.0 / denom) * sqrt(baseSumTerm)
                    val tVal = if (ase0 > 1e-12) dVal / ase0 else 0.0
                    val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(tVal)))
                    dirRecs.add(PivotRecord(mapOf("Category" to "Ordinal by Ordinal — Somers' d", "Measure" to depName), mapOf("Value" to format3(dVal), "Approx. Std. Error" to format3(ase0), "Approx. T" to format3(tVal), "Approx. Sig." to ProbabilityDistributions.formatSig(pVal))))
                }
                addSomers("Symmetric", dSymDen)
                addSomers("$rowDimName Dependent", dc)
                addSomers("$colDimName Dependent", dr)
            }
            if (cells.includeEta) {
                val rNums = rowKeys.mapIndexed { i, rk -> com.example.model.toLocalizedDoubleOrNull(rk) ?: (i + 1).toDouble() }
                val cNums = colKeys.mapIndexed { j, ck -> com.example.model.toLocalizedDoubleOrNull(ck) ?: (j + 1).toDouble() }
                // Row dependent (Col groups):
                var sumR = 0.0; var sumC = 0.0
                for (i in rowKeys.indices) for (j in colKeys.indices) {
                    val cnt = joint1[rowKeys[i] to colKeys[j]] ?: 0.0
                    sumR += cnt * rNums[i]; sumC += cnt * cNums[j]
                }
                val meanR = sumR / nLayer1
                val meanC = sumC / nLayer1
                var ssTotR = 0.0; var ssBetR = 0.0
                for (j in colKeys.indices) {
                    val nj = cTot1[colKeys[j]] ?: 0.0
                    if (nj <= 0.0) continue
                    var sumRj = 0.0
                    for (i in rowKeys.indices) {
                        val cnt = joint1[rowKeys[i] to colKeys[j]] ?: 0.0
                        sumRj += cnt * rNums[i]
                        ssTotR += cnt * (rNums[i] - meanR).pow(2)
                    }
                    val mrj = sumRj / nj
                    ssBetR += nj * (mrj - meanR).pow(2)
                }
                val etaRDep = if (ssTotR > 1e-12) sqrt((ssBetR / ssTotR).coerceIn(0.0, 1.0)) else 0.0

                var ssTotC = 0.0; var ssBetC = 0.0
                for (i in rowKeys.indices) {
                    val ni = rTot1[rowKeys[i]] ?: 0.0
                    if (ni <= 0.0) continue
                    var sumCi = 0.0
                    for (j in colKeys.indices) {
                        val cnt = joint1[rowKeys[i] to colKeys[j]] ?: 0.0
                        sumCi += cnt * cNums[j]
                        ssTotC += cnt * (cNums[j] - meanC).pow(2)
                    }
                    val mci = sumCi / ni
                    ssBetC += ni * (mci - meanC).pow(2)
                }
                val etaCDep = if (ssTotC > 1e-12) sqrt((ssBetC / ssTotC).coerceIn(0.0, 1.0)) else 0.0

                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Interval — Eta", "Measure" to "$rowDimName Dependent"), mapOf("Value" to format3(etaRDep), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
                dirRecs.add(PivotRecord(mapOf("Category" to "Nominal by Interval — Eta", "Measure" to "$colDimName Dependent"), mapOf("Value" to format3(etaCDep), "Approx. Std. Error" to "", "Approx. T" to "", "Approx. Sig." to "")))
            }
            if (dirRecs.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Directional Measures",
                        title = "Directional Measures",
                        allDimensions = listOf("Category", "Measure"),
                        rowDimensions = listOf("Category", "Measure"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Value", "Approx. Std. Error", "Approx. T", "Approx. Sig."),
                        records = dirRecs,
                        tableLookStyle = look
                    )
                )
            }
        }

        // Risk Estimate (2x2 Odds Ratio & Relative Risk with dynamic CI%)
        if (cells.includeRisk && rowKeys.size == 2 && colKeys.size == 2) {
            val a = joint1[rowKeys[0] to colKeys[0]] ?: 0.0
            val b = joint1[rowKeys[0] to colKeys[1]] ?: 0.0
            val c = joint1[rowKeys[1] to colKeys[0]] ?: 0.0
            val d = joint1[rowKeys[1] to colKeys[1]] ?: 0.0
            if (a > 0.0 && b > 0.0 && c > 0.0 && d > 0.0) {
                val zCrit = ProbabilityDistributions.normalInv(1.0 - alphaClean / 2.0)
                val orVal = (a * d) / (b * c)
                val seLnOr = sqrt(1.0 / a + 1.0 / b + 1.0 / c + 1.0 / d)
                val rr1 = (a / (a + b)) / (c / (c + d))
                val seLnRr1 = sqrt(1.0 / a - 1.0 / (a + b) + 1.0 / c - 1.0 / (c + d)).coerceAtLeast(0.0)
                val rr2 = (b / (a + b)) / (d / (c + d))
                val seLnRr2 = sqrt(1.0 / b - 1.0 / (a + b) + 1.0 / d - 1.0 / (c + d)).coerceAtLeast(0.0)
                val riskRecs = listOf(
                    PivotRecord(
                        mapOf("Statistic" to "Odds Ratio (${rowLabelMap[rowKeys[0]]} / ${rowLabelMap[rowKeys[1]]})"),
                        mapOf("Value" to format3(orVal), "$ciLabel CI Lower" to format3(exp(ln(orVal) - zCrit * seLnOr)), "$ciLabel CI Upper" to format3(exp(ln(orVal) + zCrit * seLnOr)))
                    ),
                    PivotRecord(
                        mapOf("Statistic" to "For cohort ${colDimName} = ${colLabelMap[colKeys[0]]}"),
                        mapOf("Value" to format3(rr1), "$ciLabel CI Lower" to format3(exp(ln(rr1) - zCrit * seLnRr1)), "$ciLabel CI Upper" to format3(exp(ln(rr1) + zCrit * seLnRr1)))
                    ),
                    PivotRecord(
                        mapOf("Statistic" to "For cohort ${colDimName} = ${colLabelMap[colKeys[1]]}"),
                        mapOf("Value" to format3(rr2), "$ciLabel CI Lower" to format3(exp(ln(rr2) - zCrit * seLnRr2)), "$ciLabel CI Upper" to format3(exp(ln(rr2) + zCrit * seLnRr2)))
                    ),
                    PivotRecord(
                        mapOf("Statistic" to "N of Valid Cases"),
                        mapOf("Value" to formatCount(nLayer1), "$ciLabel CI Lower" to "", "$ciLabel CI Upper" to ""),
                        isTotalRow = true
                    )
                )
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Risk Estimate",
                        title = "Risk Estimate",
                        allDimensions = listOf("Statistic"),
                        rowDimensions = listOf("Statistic"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Value", "$ciLabel CI Lower", "$ciLabel CI Upper"),
                        records = riskRecs,
                        tableLookStyle = look
                    )
                )
            }
        }

        // Cochran's & Mantel-Haenszel Statistics (2x2 tables, optionally stratified by Layer)
        if (cells.includeCochranMantelHaenszel && rowKeys.size == 2 && colKeys.size == 2) {
            var mhNum = 0.0; var mhDen = 0.0
            var cochranNum = 0.0; var cochranVar = 0.0
            var mhChiNum = 0.0
            var rSum = 0.0; var sSum = 0.0; var pSum = 0.0; var qSum = 0.0
            for (lKey in layerKeys) {
                val nt = layerTotals[lKey] ?: 0.0
                if (nt <= 1.0) continue
                val jc = layerJointCounts[lKey].orEmpty()
                val a = jc[rowKeys[0] to colKeys[0]] ?: 0.0
                val b = jc[rowKeys[0] to colKeys[1]] ?: 0.0
                val c = jc[rowKeys[1] to colKeys[0]] ?: 0.0
                val d = jc[rowKeys[1] to colKeys[1]] ?: 0.0
                val n1 = a + b; val n2 = c + d; val m1 = a + c; val m2 = b + d
                val expA = (n1 * m1) / nt
                val varA = (n1 * n2 * m1 * m2) / (nt * nt * (nt - 1.0))
                cochranNum += (a - expA)
                cochranVar += varA
                mhChiNum += (a - expA)
                val adN = (a * d) / nt
                val bcN = (b * c) / nt
                mhNum += adN
                mhDen += bcN
                rSum += adN * ((a + d) / nt)
                sSum += bcN * ((b + c) / nt)
                pSum += adN * ((b + c) / nt)
                qSum += bcN * ((a + d) / nt)
            }
            if (cochranVar > 1e-12) {
                val cochranChi = (cochranNum * cochranNum) / cochranVar
                val cochranP = ProbabilityDistributions.pValueChiSquare(cochranChi, 1.0)
                val mhChi = ((max(0.0, abs(mhChiNum) - 0.5)).pow(2)) / cochranVar
                val mhP = ProbabilityDistributions.pValueChiSquare(mhChi, 1.0)
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Tests of Conditional Independence",
                        title = "Tests of Conditional Independence",
                        allDimensions = listOf("Test"),
                        rowDimensions = listOf("Test"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Chi-Squared", "df", "Asymp. Sig. (2-sided)"),
                        records = listOf(
                            PivotRecord(mapOf("Test" to "Cochran's"), mapOf("Chi-Squared" to format3(cochranChi), "df" to "1", "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(cochranP))),
                            PivotRecord(mapOf("Test" to "Mantel-Haenszel"), mapOf("Chi-Squared" to format3(mhChi), "df" to "1", "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(mhP)))
                        ),
                        tableLookStyle = look
                    )
                )
            }
            if (mhDen > 1e-12 && mhNum > 1e-12) {
                val commonOr = mhNum / mhDen
                val lnOr = ln(commonOr)
                // Robins-Breslow-Greenland variance of ln(OR_MH)
                val varLnOr = (rSum / (2.0 * mhNum * mhNum)) + ((pSum + qSum) / (2.0 * mhNum * mhDen)) + (sSum / (2.0 * mhDen * mhDen))
                val seLn = sqrt(varLnOr.coerceAtLeast(1e-12))
                val zVal = lnOr / seLn
                val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(zVal)))
                val zCrit = ProbabilityDistributions.normalInv(1.0 - alphaClean / 2.0)
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Mantel-Haenszel Common Odds Ratio Estimate",
                        title = "Mantel-Haenszel Common Odds Ratio Estimate",
                        allDimensions = listOf("Statistic"),
                        rowDimensions = listOf("Statistic"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Estimate", "ln(Estimate)", "Std. Error of ln(Estimate)", "Asymp. Sig. (2-sided)", "$ciLabel CI Lower", "$ciLabel CI Upper"),
                        records = listOf(
                            PivotRecord(
                                mapOf("Statistic" to "Common Odds Ratio"),
                                mapOf(
                                    "Estimate" to format3(commonOr),
                                    "ln(Estimate)" to format3(lnOr),
                                    "Std. Error of ln(Estimate)" to format3(seLn),
                                    "Asymp. Sig. (2-sided)" to ProbabilityDistributions.formatSig(pVal),
                                    "$ciLabel CI Lower" to format3(exp(lnOr - zCrit * seLn)),
                                    "$ciLabel CI Upper" to format3(exp(lnOr + zCrit * seLn))
                                )
                            )
                        ),
                        tableLookStyle = look
                    )
                )
            }
        }

        if (cells.displayClusteredBarCharts) {
            val spec = buildChart(
                dataset = dataset,
                chartType = ChartType.CLUSTERED_BAR,
                xVarName = rowVar.name,
                yVarName = null,
                clusterVarName = colVar.name,
                statistic = ChartStatistic.COUNT,
                errorBarType = ErrorBarType.NONE,
                title = "Clustered Bar Chart of ${rowVar.displayHeader(options.outputVarDisplay)} by ${colVar.displayHeader(options.outputVarDisplay)}",
                subtitle = "",
                footnote = "",
                showNormalCurve = false,
                options = options
            )
            nodes.add(OutputNode.ChartNode(label = "Clustered Bar Chart", chartSpec = spec))
        }

        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Crosstabs", nodes = nodes)
    }

    private fun fisherExactTwoSided(a: Int, b: Int, c: Int, d: Int): Double {
        val r1 = a + b
        val r2 = c + d
        val c1 = a + c
        val n = r1 + r2
        if (n <= 0) return 1.0
        val logNum = ProbabilityDistributions.logGamma(r1 + 1.0) +
            ProbabilityDistributions.logGamma(r2 + 1.0) +
            ProbabilityDistributions.logGamma(c1 + 1.0) +
            ProbabilityDistributions.logGamma((n - c1) + 1.0) -
            ProbabilityDistributions.logGamma(n + 1.0)
        fun hyperP(k: Int): Double {
            val logDen = ProbabilityDistributions.logGamma(k + 1.0) +
                ProbabilityDistributions.logGamma((r1 - k) + 1.0) +
                ProbabilityDistributions.logGamma((c1 - k) + 1.0) +
                ProbabilityDistributions.logGamma((r2 - c1 + k) + 1.0)
            return exp(logNum - logDen)
        }
        val pObs = hyperP(a)
        val lo = max(0, c1 - r2)
        val hi = min(r1, c1)
        var sumP = 0.0
        for (k in lo..hi) {
            val pk = hyperP(k)
            if (pk <= pObs * (1.0 + 1e-9)) sumP += pk
        }
        return sumP.coerceIn(0.0, 1.0)
    }

    private class DoubleArrayBuilder(initialCap: Int = 32) {
        var data = DoubleArray(initialCap)
        var size = 0
        fun add(v: Double) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
    }

    private class ChartBucket(val trackValues: Boolean) {
        var count = 0
        var sum = 0.0
        var meanAcc = 0.0
        var m2 = 0.0
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        val values = if (trackValues) DoubleArrayBuilder(16) else null

        fun addRow(yVal: Double?) {
            count++
            if (yVal != null) {
                sum += yVal
                if (yVal < min) min = yVal
                if (yVal > max) max = yVal
                val delta = yVal - meanAcc
                meanAcc += delta / count
                m2 += delta * (yVal - meanAcc)
                values?.add(yVal)
            }
        }
    }

    fun buildChart(
        dataset: Dataset,
        chartType: ChartType,
        xVarName: String?,
        yVarName: String?,
        clusterVarName: String?,
        statistic: ChartStatistic,
        errorBarType: ErrorBarType,
        title: String,
        subtitle: String,
        footnote: String,
        showNormalCurve: Boolean,
        options: AppOptions
    ): ChartSpec {
        val activeRows = dataset.activeCases()
        val xVar = xVarName?.let { dataset.getVariable(it) }
        val yVar = yVarName?.let { dataset.getVariable(it) }
        val cVar = clusterVarName?.let { dataset.getVariable(it) }

        if (chartType == ChartType.HISTOGRAM && xVar != null) {
            var n = 0
            var min = Double.POSITIVE_INFINITY
            var max = Double.NEGATIVE_INFINITY
            var meanAcc = 0.0
            var m2 = 0.0
            val xName = xVar.name
            val valsBuf = DoubleArrayBuilder(minOf(activeRows.size, 1024).coerceAtLeast(16))
            var rowIdx = 0
            for (r in activeRows) {
                checkInterrupt(rowIdx++)
                val raw = r[xName]
                if (xVar.isMissingValue(raw)) continue
                val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: continue
                valsBuf.add(d)
                n++
                if (d < min) min = d
                if (d > max) max = d
                val delta = d - meanAcc
                meanAcc += delta / n
                m2 += delta * (d - meanAcc)
            }
            if (n == 0) {
                return ChartSpec(chartType = chartType, title = title.ifBlank { xVar.displayHeader() })
            }
            val binCount = 12
            val step = ((max - min) / binCount).takeIf { it > 0 } ?: 1.0
            val counts = IntArray(binCount)
            for (i in 0 until valsBuf.size) {
                val b = (((valsBuf.data[i] - min) / step).toInt()).coerceIn(0, binCount - 1)
                counts[b]++
            }
            val labels = (0 until binCount).map { i ->
                val lo = min + i * step
                if (lo >= 100) "${lo.roundToInt()}" else com.example.model.formatCleanDecimal(lo, 1)
            }
            return ChartSpec(
                chartType = ChartType.HISTOGRAM,
                title = title.ifBlank { "Histogram of ${formatVarHeader(xVar, options)}" },
                subtitle = subtitle,
                footnote = footnote,
                xAxisLabel = formatVarHeader(xVar, options),
                yAxisLabel = "Frequency",
                categories = labels,
                series = listOf(ChartBarSeries("Frequency", counts.map { it.toDouble() })),
                showNormalCurve = showNormalCurve,
                normalMean = meanAcc,
                normalStdDev = if (n >= 2) sqrt(m2 / (n - 1)) else 0.0,
                sampleCount = n
            )
        }

        if (chartType == ChartType.SCATTER && xVar != null && yVar != null) {
            val maxReservoir = 1500
            val reservoir = ArrayList<ScatterPoint>(minOf(activeRows.size, maxReservoir))
            val xName = xVar.name
            val yName = yVar.name
            val cName = cVar?.name
            val cLabelCache = if (cVar != null) HashMap<String, String>() else null
            val rng = Random(42L)
            var totalCount = 0
            var rowIdx = 0
            for (row in activeRows) {
                checkInterrupt(rowIdx++)
                val xr = row[xName]
                val yr = row[yName]
                if (xVar.isMissingValue(xr) || yVar.isMissingValue(yr)) continue
                val xv = com.example.model.toLocalizedDoubleOrNull(xr) ?: continue
                val yv = com.example.model.toLocalizedDoubleOrNull(yr) ?: continue
                val seenIdx = totalCount++
                if (seenIdx < maxReservoir) {
                    val grp = if (cVar != null && cName != null) {
                        val rawC = row[cName].orEmpty()
                        cLabelCache!!.getOrPut(rawC) { formatCategoryValue(cVar, rawC, options) }
                    } else ""
                    reservoir.add(ScatterPoint(xv, yv, grp))
                } else {
                    val slot = rng.nextInt(totalCount)
                    if (slot < maxReservoir) {
                        val grp = if (cVar != null && cName != null) {
                            val rawC = row[cName].orEmpty()
                            cLabelCache!!.getOrPut(rawC) { formatCategoryValue(cVar, rawC, options) }
                        } else ""
                        reservoir[slot] = ScatterPoint(xv, yv, grp)
                    }
                }
            }

            return ChartSpec(
                chartType = ChartType.SCATTER,
                title = title.ifBlank { "${formatVarHeader(yVar, options)} vs. ${formatVarHeader(xVar, options)}" },
                subtitle = subtitle,
                footnote = footnote,
                xAxisLabel = formatVarHeader(xVar, options),
                yAxisLabel = formatVarHeader(yVar, options),
                clusterLegendTitle = cVar?.let { formatVarHeader(it, options) } ?: "",
                scatterPoints = reservoir,
                sampleCount = totalCount
            )
        }

        if (chartType == ChartType.BOXPLOT && xVar != null) {
            val targetY = yVar ?: xVar
            val xName = xVar.name
            val yName = targetY.name
            val groups = HashMap<String, DoubleArrayBuilder>()
            val singleKey = if (yVar == null) formatVarHeader(xVar, options) else null
            var validN = 0
            var rowIdx = 0
            for (row in activeRows) {
                checkInterrupt(rowIdx++)
                val xr = row[xName]
                val yr = row[yName]
                if (xVar.isMissingValue(xr) || targetY.isMissingValue(yr)) continue
                val yNum = com.example.model.toLocalizedDoubleOrNull(yr) ?: continue
                validN++
                val key = singleKey ?: xr.orEmpty()
                groups.getOrPut(key) { DoubleArrayBuilder(32) }.add(yNum)
            }
            val boxes = groups.entries.sortedBy { it.key }.map { (k, buf) ->
                val arr = buf.data
                val n = buf.size
                Arrays.sort(arr, 0, n)
                var sum = 0.0
                for (i in 0 until n) sum += arr[i]
                BoxplotStats(
                    category = if (yVar == null) k else formatCategoryValue(xVar, k, options),
                    min = arr[0],
                    q1 = percentileArray(arr, n, 0.25),
                    median = percentileArray(arr, n, 0.5),
                    q3 = percentileArray(arr, n, 0.75),
                    max = arr[n - 1],
                    mean = sum / n
                )
            }
            return ChartSpec(
                chartType = ChartType.BOXPLOT,
                title = title.ifBlank { "Boxplot of ${formatVarHeader(targetY, options)}" },
                subtitle = subtitle,
                footnote = footnote,
                xAxisLabel = formatVarHeader(xVar, options),
                yAxisLabel = formatVarHeader(targetY, options),
                boxplotStats = boxes,
                sampleCount = validN
            )
        }

        // Bar / Clustered Bar / Stacked Bar / Error Bar / Line / Area / Pie — Single O(N) pass!
        if (xVar == null) return ChartSpec(chartType = chartType, title = title)
        val effectiveStat = if (yVar != null && (statistic == ChartStatistic.COUNT || chartType == ChartType.ERROR_BAR)) {
            ChartStatistic.MEAN
        } else {
            statistic
        }
        val effectiveErrorBarType = if (chartType == ChartType.ERROR_BAR && errorBarType == ErrorBarType.NONE) {
            ErrorBarType.CI_95
        } else {
            errorBarType
        }
        val useClusters = cVar != null && (
            chartType == ChartType.CLUSTERED_BAR ||
                chartType == ChartType.STACKED_BAR ||
                chartType == ChartType.LINE ||
                chartType == ChartType.ERROR_BAR
            )
        val trackValues = effectiveStat == ChartStatistic.MEDIAN

        val xName = xVar.name
        val yName = yVar?.name
        val cName = if (useClusters) cVar?.name else null

        val xKeySet = HashSet<String>()
        val clusterKeySet = HashSet<String>()
        val buckets = HashMap<Pair<String, String>, ChartBucket>()
        var validCount = 0
        var rowIdx = 0

        for (row in activeRows) {
            checkInterrupt(rowIdx++)
            val xr = row[xName]
            if (xVar.isMissingValue(xr)) continue
            val yVal = if (yVar != null && yName != null) {
                val yr = row[yName]
                if (yVar.isMissingValue(yr)) continue
                com.example.model.toLocalizedDoubleOrNull(yr)
            } else null
            val ck = if (cVar != null && cName != null) {
                val cr = row[cName]
                if (cVar.isMissingValue(cr)) continue
                cr.orEmpty()
            } else ""

            val xk = xr.orEmpty()
            validCount++
            xKeySet.add(xk)
            clusterKeySet.add(ck)
            buckets.getOrPut(ck to xk) { ChartBucket(trackValues) }.addRow(yVal)
        }

        val rawXKeys = if (xVar.type.isNumericLike) {
            EngineOptimizations.sortedWithNumericKeys(xKeySet)
        } else {
            xKeySet.sorted()
        }
        val categories = rawXKeys.map { formatCategoryValue(xVar, it, options) }
        val clusterKeys = if (useClusters) clusterKeySet.sorted() else listOf("")
        val totalAll = validCount.coerceAtLeast(1)

        val seriesList = clusterKeys.map { ck ->
            val vals = ArrayList<Double>(rawXKeys.size)
            val errs = ArrayList<Double>(rawXKeys.size)
            for (xk in rawXKeys) {
                val b = buckets[ck to xk]
                val v = if (b == null) 0.0 else when (effectiveStat) {
                    ChartStatistic.COUNT -> b.count.toDouble()
                    ChartStatistic.PERCENT -> b.count * 100.0 / totalAll
                    ChartStatistic.MEAN -> if (b.count > 0 && yVar != null) b.meanAcc else 0.0
                    ChartStatistic.MEDIAN -> {
                        val buf = b.values
                        if (buf != null && buf.size > 0) {
                            Arrays.sort(buf.data, 0, buf.size)
                            percentileArray(buf.data, buf.size, 0.5)
                        } else 0.0
                    }
                    ChartStatistic.SUM -> b.sum
                    ChartStatistic.MIN -> if (b.min.isInfinite()) 0.0 else b.min
                    ChartStatistic.MAX -> if (b.max.isInfinite()) 0.0 else b.max
                }
                val err = if (b != null && effectiveErrorBarType != ErrorBarType.NONE && yVar != null && b.count >= 2) {
                    val sd = sqrt(b.m2 / (b.count - 1))
                    val se = sd / sqrt(b.count.toDouble())
                    when (effectiveErrorBarType) {
                        ErrorBarType.NONE -> 0.0
                        ErrorBarType.CI_95 -> ProbabilityDistributions.tCritical((b.count - 1).toDouble(), 0.05) * se
                        ErrorBarType.SE -> 2.0 * se
                        ErrorBarType.SD -> 2.0 * sd
                    }
                } else 0.0
                vals.add(v)
                errs.add(err)
            }
            val sName = if (useClusters && cVar != null && ck.isNotEmpty()) formatCategoryValue(cVar, ck, options) else effectiveStat.label
            ChartBarSeries(sName, vals, errs)
        }

        val yLabel = if (yVar != null && effectiveStat != ChartStatistic.COUNT && effectiveStat != ChartStatistic.PERCENT) {
            "${effectiveStat.label} ${formatVarHeader(yVar, options)}"
        } else effectiveStat.label

        return ChartSpec(
            chartType = chartType,
            title = title.ifBlank {
                if (yVar != null) "${effectiveStat.label} of ${formatVarHeader(yVar, options)} by ${formatVarHeader(xVar, options)}"
                else "${formatVarHeader(xVar, options)} (${effectiveStat.label})"
            },
            subtitle = subtitle,
            footnote = footnote,
            xAxisLabel = formatVarHeader(xVar, options),
            yAxisLabel = yLabel,
            clusterLegendTitle = cVar?.let { formatVarHeader(it, options) } ?: "",
            categories = categories,
            series = seriesList,
            sampleCount = validCount,
            errorBarType = effectiveErrorBarType
        )
    }

    fun applyVisualBinning(
        dataset: Dataset,
        sourceVarName: String,
        newVarName: String,
        newVarLabel: String,
        cutpoints: List<Double>,
        upperEndpointIncluded: Boolean,
        labels: List<String>
    ): Dataset {
        val sourceVar = dataset.getVariable(sourceVarName) ?: return dataset
        val sortedCuts = cutpoints.sorted()
        val valueLabels = buildMap {
            val totalBins = sortedCuts.size + 1
            for (i in 0 until totalBins) {
                val lbl = labels.getOrNull(i) ?: defaultBinLabel(sortedCuts, i, upperEndpointIncluded)
                put((i + 1).toString(), lbl)
            }
        }
        val newVar = VariableDef(
            name = newVarName,
            type = VariableType.NUMERIC,
            width = 4,
            decimals = 0,
            label = newVarLabel,
            valueLabels = valueLabels,
            measure = MeasurementLevel.ORDINAL
        )
        val existingIdx = dataset.variables.indexOfFirst { it.name.equals(newVarName, true) }
        val newVars = if (existingIdx >= 0) {
            dataset.variables.toMutableList().apply { set(existingIdx, newVar) }
        } else {
            dataset.variables + newVar
        }
        val newCases = CompactRowMap.updateColumnAcrossCases(
            cases = dataset.cases,
            variableNames = newVars.map { it.name },
            targetCol = newVarName
        ) { _, row ->
            val raw = row[sourceVar.name]
            val num = if (sourceVar.isMissingValue(raw)) null else com.example.model.toLocalizedDoubleOrNull(raw)
            if (num == null) "" else {
                var bin = sortedCuts.size + 1
                for (i in sortedCuts.indices) {
                    val c = sortedCuts[i]
                    val match = if (upperEndpointIncluded) num <= c else num < c
                    if (match) {
                        bin = i + 1
                        break
                    }
                }
                bin.toString()
            }
        }
        return dataset.copy(variables = newVars, cases = newCases)
    }

    fun defaultBinLabel(sortedCuts: List<Double>, binIndex: Int, upperIncluded: Boolean): String {
        if (sortedCuts.isEmpty()) return "All Values"
        val fmt = { d: Double ->
            val clean = com.example.model.normalizeNegativeZero(d, 2)
            if (clean % 1.0 == 0.0) clean.toLong().toString() else com.example.model.formatCleanDecimal(clean, 2)
        }
        return when (binIndex) {
            0 -> if (upperIncluded) "<= ${fmt(sortedCuts[0])}" else "< ${fmt(sortedCuts[0])}"
            sortedCuts.size -> if (upperIncluded) "> ${fmt(sortedCuts.last())}" else "${fmt(sortedCuts.last())}+"
            else -> "${fmt(sortedCuts[binIndex - 1])} - ${fmt(sortedCuts[binIndex])}"
        }
    }

    fun computeVariable(
        dataset: Dataset,
        targetVarName: String,
        targetVarLabel: String,
        targetType: VariableType,
        expression: String,
        ifCondition: String? = null
    ): Dataset {
        val existing = dataset.getVariable(targetVarName)
        val varDef = existing?.copy(
            label = targetVarLabel.ifBlank { existing.label },
            type = targetType
        ) ?: VariableDef(
            name = targetVarName,
            type = targetType,
            width = targetType.defaultWidth,
            decimals = if (targetType == VariableType.STRING) 0 else 2,
            label = targetVarLabel,
            measure = if (targetType == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE
        )
        val newVars = if (existing != null) {
            dataset.variables.map { if (it.name == existing.name) varDef else it }
        } else {
            dataset.variables + varDef
        }
        val compiledExpr = ExpressionEvaluator.compile(expression, dataset)
        val compiledIf = ifCondition?.takeIf { it.isNotBlank() }?.let { ExpressionEvaluator.compile(it, dataset) }

        val newCases = CompactRowMap.updateColumnAcrossCases(
            cases = dataset.cases,
            variableNames = newVars.map { it.name },
            targetCol = varDef.name
        ) { idx, row ->
            val condMet = compiledIf == null || compiledIf.evaluate(row, idx).asBoolean() == true
            if (!condMet) {
                row[varDef.name] ?: ""
            } else {
                val res = compiledExpr.evaluate(row, idx)
                when {
                    res is ExprValue.Missing -> ""
                    varDef.type == VariableType.DATE -> res.asDouble()?.let { ExpressionEvaluator.formatSpssDate((it * 1000.0).toLong()) } ?: res.asDisplayString()
                    else -> res.asDisplayString()
                }
            }
        }
        return dataset.copy(variables = newVars, cases = newCases)
    }

    fun computeDateDurationBetween(
        dataset: Dataset,
        date1Var: String,
        date2Var: String,
        unit: String,
        treatment: String, // "truncate", "round", "retain"
        resultVarName: String,
        resultVarLabel: String
    ): Dataset {
        val v1 = dataset.getVariable(date1Var)
        val v2 = dataset.getVariable(date2Var)
        val newVar = VariableDef(
            name = resultVarName,
            type = VariableType.NUMERIC,
            width = 8,
            decimals = if (treatment == "retain") 2 else 0,
            label = resultVarLabel,
            measure = MeasurementLevel.SCALE
        )
        val vars = dataset.variables.filterNot { it.name.equals(resultVarName, true) } + newVar
        val nowMs = System.currentTimeMillis()
        val unitDiv = when (unit.lowercase(Locale.US)) {
            "years" -> 365.25 * 86_400_000.0
            "months" -> 30.4375 * 86_400_000.0
            "weeks" -> 7.0 * 86_400_000.0
            else -> 86_400_000.0
        }
        val k1 = v1?.name ?: date1Var
        val k2 = v2?.name ?: date2Var
        val newCases = CompactRowMap.updateColumnAcrossCases(
            cases = dataset.cases,
            variableNames = vars.map { it.name },
            targetCol = resultVarName
        ) { _, row ->
            val m1 = if (date1Var == "\$TIME") nowMs else ExpressionEvaluator.parseSpssDateMillis(row[k1].orEmpty())
            val m2 = if (date2Var == "\$TIME") nowMs else ExpressionEvaluator.parseSpssDateMillis(row[k2].orEmpty())
            if (m1 != null && m2 != null) {
                val raw = (m1 - m2).toDouble() / unitDiv
                when (treatment) {
                    "truncate" -> (if (raw >= 0) floor(raw) else ceil(raw)).toLong().toString()
                    "round" -> raw.roundToInt().toString()
                    else -> com.example.model.formatCleanDecimal(raw, 2)
                }
            } else ""
        }
        return dataset.copy(variables = vars, cases = newCases)
    }

    fun addDurationToDate(
        dataset: Dataset,
        dateVar: String,
        durationVar: String?,
        durationConstant: Double?,
        unit: String,
        isSubtraction: Boolean,
        resultVarName: String,
        resultVarLabel: String
    ): Dataset {
        val newVar = VariableDef(
            name = resultVarName,
            type = VariableType.DATE,
            width = 11,
            decimals = 0,
            label = resultVarLabel,
            measure = MeasurementLevel.SCALE
        )
        val vars = dataset.variables.filterNot { it.name.equals(resultVarName, true) } + newVar
        val sign = if (isSubtraction) -1 else 1
        val nowMs = System.currentTimeMillis()
        val calField = when (unit.lowercase(Locale.US)) {
            "years" -> Calendar.YEAR
            "months" -> Calendar.MONTH
            "weeks" -> Calendar.WEEK_OF_YEAR
            else -> Calendar.DAY_OF_YEAR
        }
        val cal = Calendar.getInstance()
        val newCases = CompactRowMap.updateColumnAcrossCases(
            cases = dataset.cases,
            variableNames = vars.map { it.name },
            targetCol = resultVarName
        ) { _, row ->
            val m = if (dateVar == "\$TIME") nowMs else ExpressionEvaluator.parseSpssDateMillis(row[dateVar].orEmpty())
            val dur = if (durationVar != null) com.example.model.toLocalizedDoubleOrNull(row[durationVar]) else durationConstant
            if (m != null && dur != null) {
                cal.timeInMillis = m
                cal.add(calField, (dur * sign).roundToInt())
                ExpressionEvaluator.formatSpssDate(cal.timeInMillis)
            } else ""
        }
        return dataset.copy(variables = vars, cases = newCases)
    }

    fun sortCases(dataset: Dataset, criteria: List<SortCriterion>): Dataset {
        if (criteria.isEmpty()) return dataset
        val n = dataset.cases.size
        if (n <= 1) return dataset
        val resolvedCriteria = criteria.map { c ->
            val varName = c.variableName
            val isNum = dataset.getVariable(varName)?.type?.isNumericLike == true
            val numCol = if (isNum) {
                DoubleArray(n) { rIdx ->
                    checkInterrupt(rIdx)
                    com.example.model.toLocalizedDoubleOrNull(dataset.cases[rIdx][varName]) ?: Double.NEGATIVE_INFINITY
                }
            } else null
            Triple(varName, numCol, c.ascending)
        }
        val indices = Array(n) { it }
        var cmpOps = 0
        Arrays.sort(indices) { idxA, idxB ->
            checkInterrupt(cmpOps++)
            for ((varName, numCol, asc) in resolvedCriteria) {
                val cmp = if (numCol != null) {
                    val da = numCol[idxA]
                    val db = numCol[idxB]
                    da.compareTo(db)
                } else {
                    val a = dataset.cases[idxA][varName].orEmpty()
                    val b = dataset.cases[idxB][varName].orEmpty()
                    a.compareTo(b)
                }
                if (cmp != 0) return@sort if (asc) cmp else -cmp
            }
            0
        }
        val sortedCases = ArrayList<Map<String, String>>(n)
        val flagArr = BooleanArray(n)
        for (i in 0 until n) {
            checkInterrupt(i)
            val orig = indices[i]
            sortedCases.add(dataset.cases[orig])
            flagArr[i] = dataset.activeFilterFlags.getOrElse(orig) { true }
        }
        return dataset.copy(cases = sortedCases, activeFilterFlags = CompactFilterFlags.fromBooleanArray(flagArr))
    }

    fun applySelectCases(dataset: Dataset, config: SelectCasesConfig): Pair<Dataset, Dataset?> {
        val n = dataset.cases.size
        val rng = SpssRandomState.createRandom()
        val flags: CompactFilterFlags = when (config.mode) {
            SelectCasesMode.ALL_CASES -> CompactFilterFlags.allTrue(n)
            SelectCasesMode.IF_CONDITION -> {
                val compiledIf = ExpressionEvaluator.compile(config.ifExpression, dataset)
                val arr = BooleanArray(n)
                for (idx in 0 until n) {
                    checkInterrupt(idx)
                    arr[idx] = compiledIf.evaluate(dataset.cases[idx], idx).asBoolean() == true
                }
                CompactFilterFlags.fromBooleanArray(arr)
            }
            SelectCasesMode.RANDOM_SAMPLE -> {
                if (!config.randomIsExact) {
                    val p = config.randomApproxPercent.coerceIn(1, 100) / 100.0
                    val arr = BooleanArray(n)
                    for (idx in 0 until n) {
                        checkInterrupt(idx)
                        arr[idx] = rng.nextDouble() < p
                    }
                    CompactFilterFlags.fromBooleanArray(arr)
                } else {
                    val pool = config.randomFromFirst.coerceIn(1, n.coerceAtLeast(1))
                    val target = config.randomExactCount.coerceIn(0, pool)
                    val arr = EngineOptimizations.sampleFlags(n, pool, target, rng)
                    CompactFilterFlags.fromBooleanArray(arr)
                }
            }
            SelectCasesMode.TIME_OR_CASE_RANGE -> {
                val start = (config.rangeFirstCase - 1).coerceAtLeast(0)
                val end = (config.rangeLastCase - 1).coerceAtMost(n - 1)
                val arr = BooleanArray(n) { it in start..end }
                CompactFilterFlags.fromBooleanArray(arr)
            }
            SelectCasesMode.FILTER_VARIABLE -> {
                val fv = config.filterVarName
                val arr = BooleanArray(n)
                for (idx in 0 until n) {
                    checkInterrupt(idx)
                    val d = com.example.model.toLocalizedDoubleOrNull(dataset.cases[idx][fv])
                    arr[idx] = d != null && d != 0.0
                }
                CompactFilterFlags.fromBooleanArray(arr)
            }
        }

        return when (config.treatment) {
            UnselectedTreatment.FILTER_OUT -> {
                var updated = dataset.copy(selectCasesConfig = config, activeFilterFlags = flags)
                if (config.mode == SelectCasesMode.IF_CONDITION || config.mode == SelectCasesMode.RANDOM_SAMPLE) {
                    val filterVar = VariableDef("filter_\$", VariableType.NUMERIC, 1, 0, "Filter indicator", mapOf("0" to "Not Selected", "1" to "Selected"), measure = MeasurementLevel.NOMINAL)
                    val newVars = updated.variables.filterNot { it.name == "filter_\$" } + filterVar
                    val withFilterVar = CompactRowMap.updateColumnAcrossCases(
                        cases = updated.cases,
                        variableNames = newVars.map { it.name },
                        targetCol = "filter_\$"
                    ) { idx, _ -> if (flags[idx]) "1" else "0" }
                    updated = updated.copy(variables = newVars, cases = withFilterVar)
                }
                updated to null
            }
            UnselectedTreatment.DELETE_UNSELECTED -> {
                val keptCases = ArrayList<Map<String, String>>(flags.countTrue())
                for (idx in 0 until n) {
                    checkInterrupt(idx)
                    if (flags[idx]) keptCases.add(dataset.cases[idx])
                }
                val updated = dataset.copy(
                    cases = keptCases,
                    selectCasesConfig = SelectCasesConfig(mode = SelectCasesMode.ALL_CASES),
                    activeFilterFlags = CompactFilterFlags.allTrue(keptCases.size)
                )
                updated to null
            }
            UnselectedTreatment.COPY_TO_NEW_DATASET -> {
                val keptCases = ArrayList<Map<String, String>>(flags.countTrue())
                for (idx in 0 until n) {
                    checkInterrupt(idx)
                    if (flags[idx]) keptCases.add(dataset.cases[idx])
                }
                val copied = dataset.copy(
                    id = "ds_${System.currentTimeMillis()}",
                    name = config.newDatasetName.ifBlank { "${dataset.name}_subset" },
                    fileName = "${config.newDatasetName.ifBlank { "subset" }}.sav",
                    cases = keptCases,
                    selectCasesConfig = SelectCasesConfig(mode = SelectCasesMode.ALL_CASES),
                    activeFilterFlags = CompactFilterFlags.allTrue(keptCases.size)
                )
                dataset to copied
            }
        }
    }

    private fun formatVarHeader(v: VariableDef, options: AppOptions): String =
        v.displayHeader(options.outputVarDisplay)

    private fun formatCategoryValue(v: VariableDef, rawKey: String, options: AppOptions): String {
        val lbl = v.formatValue(rawKey, showValueLabels = true)
        return when (options.outputValDisplay) {
            OutputValueDisplayMode.LABELS -> lbl
            OutputValueDisplayMode.VALUES -> rawKey
            OutputValueDisplayMode.BOTH -> if (lbl != rawKey) "$rawKey ($lbl)" else rawKey
        }
    }

    private fun percentileArray(sorted: DoubleArray, size: Int, p: Double): Double {
        if (size == 0) return 0.0
        if (size == 1) return sorted[0]
        val pos = p * (size - 1)
        val lo = floor(pos).toInt()
        val hi = ceil(pos).toInt()
        val frac = pos - lo
        return sorted[lo] * (1 - frac) + sorted[hi] * frac
    }

    private fun approxChiSquareP(chi2: Double, df: Int): Double {
        if (chi2 <= 0.0 || df <= 0) return 1.0
        val k = df.toDouble()
        val z = ((chi2 / k).pow(1.0 / 3.0) - (1.0 - 2.0 / (9.0 * k))) / sqrt(2.0 / (9.0 * k))
        return (1.0 - normalCdf(z)).coerceIn(0.0, 1.0)
    }

    private fun normalCdf(z: Double): Double {
        val t = 1.0 / (1.0 + 0.2316419 * kotlin.math.abs(z))
        val d = 0.3989423 * kotlin.math.exp(-z * z / 2.0)
        val prob = d * t * (0.3193815 + t * (-0.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274))))
        return if (z > 0) 1.0 - prob else prob
    }

    private fun weightedPercentile(
        sortedVals: DoubleArray,
        sortedWts: DoubleArray,
        count: Int,
        totalWeight: Double,
        p: Double
    ): Double {
        if (count <= 0) return 0.0
        if (count == 1 || totalWeight <= 0.0) return sortedVals[0]
        val target = p * totalWeight
        var cum = 0.0
        for (i in 0 until count) {
            cum += sortedWts[i]
            if (cum >= target) {
                return sortedVals[i]
            }
        }
        return sortedVals[count - 1]
    }

    private fun formatCount(v: Double): String {
        val clean = com.example.model.normalizeNegativeZero(v, 1)
        val rounded = clean.roundToInt()
        return if (abs(clean - rounded) < 1e-6) rounded.toString() else format1(clean)
    }

    private fun format1(v: Double): String = com.example.model.formatCleanDecimal(v, 1)
    private fun format2(v: Double): String = com.example.model.formatCleanDecimal(v, 2)
    private fun format3(v: Double): String = com.example.model.formatCleanDecimal(v, 3)
    private fun format4(v: Double): String = com.example.model.formatCleanDecimal(v, 4)
}
