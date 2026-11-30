package com.example.engine

import com.example.model.AppOptions
import com.example.model.CompactFilterFlags
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.VariableDef
import com.example.model.VariableType
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

enum class MissingReplaceMethod(val label: String, val spssKeyword: String) {
    SERIES_MEAN("Series mean", "SMEAN"),
    NEARBY_MEAN("Mean of nearby points", "MEAN"),
    NEARBY_MEDIAN("Median of nearby points", "MEDIAN"),
    LINEAR_INTERP("Linear interpolation", "LINT"),
    LINEAR_TREND("Linear trend at point", "TREND")
}

enum class VariableSortCriterion(val label: String) {
    NAME("Name"),
    TYPE("Type"),
    WIDTH("Width"),
    DECIMALS("Decimals"),
    LABEL("Label"),
    MEASURE("Measure"),
    ALIGN("Align")
}

data class FindReplaceResult(
    val updatedDataset: Dataset,
    val firstMatchRow: Int?,
    val firstMatchCol: Int?,
    val matchCount: Int
)

enum class RecodeMatchType(val label: String) {
    EXACT("Value"),
    RANGE("Range (low through high)"),
    LOWEST_TO("Range, LOWEST through value"),
    TO_HIGHEST("Range, value through HIGHEST"),
    MISSING("System- or user-missing"),
    ELSE("All other values (ELSE)")
}

data class RecodeRule(
    val matchType: RecodeMatchType,
    val value1: String = "",
    val value2: String = "",
    val targetValue: String = "",
    val copyOriginal: Boolean = false,
    val setSystemMissing: Boolean = false
)

enum class PowerTestType(val label: String, val esSymbol: String, val defaultEs: Double) {
    ONE_SAMPLE_T("One-Sample t Test", "Cohen's d", 0.50),
    INDEPENDENT_T("Independent-Samples t Test", "Cohen's d", 0.50),
    PAIRED_T("Paired-Samples t Test", "Cohen's dz", 0.50),
    ONE_WAY_ANOVA("One-Way ANOVA", "Cohen's f", 0.25),
    CORRELATION_R("Pearson Correlation (r)", "|r|", 0.30),
    MULTIPLE_REGRESSION("Multiple Regression", "Cohen's f²", 0.15)
}

object DataManagementEngine {

    /** 1. Transform > Replace Missing Values... */
    fun replaceMissingValues(
        dataset: Dataset,
        varNames: List<String>,
        method: MissingReplaceMethod,
        span: Int = 2,
        createNewVariables: Boolean = true,
        options: AppOptions,
        syntaxUsed: String,
        customNamePrefix: String? = null
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val n = dataset.cases.size
        val effSpan = if (span <= 0) Int.MAX_VALUE else span
        var currentVars = dataset.variables.toMutableList()
        val columnUpdates = HashMap<String, Array<String>>()
        val summaryRecords = mutableListOf<PivotRecord>()
        val customNames = customNamePrefix?.split(Regex("[\\s,;]+"))?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()

        varNames.mapNotNull { dataset.getVariable(it) }.forEachIndexed { vIdx, srcVar ->
            val values = DoubleArray(n) { Double.NaN }
            for (i in 0 until n) {
                EngineCancellation.checkInterrupt(i)
                val raw = dataset.cases[i][srcVar.name]
                if (!srcVar.isMissingValue(raw)) {
                    values[i] = com.example.model.toLocalizedDoubleOrNull(raw) ?: Double.NaN
                }
            }

            val validIndices = (0 until n).filter { !values[it].isNaN() }
            if (validIndices.isEmpty()) return@forEachIndexed

            val seriesMean = validIndices.map { values[it] }.average()
            // Linear trend coefficients y = a + b * i
            val (trendA, trendB) = run {
                val mX = validIndices.map { it.toDouble() }.average()
                val mY = seriesMean
                var num = 0.0; var den = 0.0
                for (idx in validIndices) {
                    val dx = idx - mX
                    num += dx * (values[idx] - mY)
                    den += dx * dx
                }
                val b = if (den > 1e-12) num / den else 0.0
                val a = mY - b * mX
                a to b
            }

            var replacedCount = 0
            val outArr = Array(n) { i ->
                val v = values[i]
                if (!v.isNaN()) {
                    srcVar.formatNumeric(v)
                } else {
                    replacedCount++
                    val rep: Double = when (method) {
                        MissingReplaceMethod.SERIES_MEAN -> seriesMean
                        MissingReplaceMethod.NEARBY_MEAN -> nearbyValues(values, i, effSpan).ifEmpty { listOf(seriesMean) }.average()
                        MissingReplaceMethod.NEARBY_MEDIAN -> {
                            val nb = nearbyValues(values, i, effSpan).sorted()
                            if (nb.isEmpty()) seriesMean
                            else if (nb.size % 2 == 1) nb[nb.size / 2]
                            else 0.5 * (nb[nb.size / 2 - 1] + nb[nb.size / 2])
                        }
                        MissingReplaceMethod.LINEAR_INTERP -> {
                            var prevIdx = -1
                            for (p in i - 1 downTo 0) if (!values[p].isNaN()) { prevIdx = p; break }
                            var nextIdx = -1
                            for (q in i + 1 until n) if (!values[q].isNaN()) { nextIdx = q; break }
                            when {
                                prevIdx >= 0 && nextIdx >= 0 -> {
                                    val frac = (i - prevIdx).toDouble() / (nextIdx - prevIdx)
                                    values[prevIdx] + frac * (values[nextIdx] - values[prevIdx])
                                }
                                prevIdx >= 0 -> values[prevIdx]
                                nextIdx >= 0 -> values[nextIdx]
                                else -> seriesMean
                            }
                        }
                        MissingReplaceMethod.LINEAR_TREND -> trendA + trendB * i
                    }
                    srcVar.formatNumeric(rep)
                }
            }

            val requestedName = customNames.getOrNull(vIdx) ?: customNames.firstOrNull()?.let {
                if (varNames.size > 1) "${it}_${vIdx + 1}" else it
            }
            val targetName = if (createNewVariables) {
                uniqueVarName(requestedName ?: "${srcVar.name}_1", currentVars)
            } else srcVar.name
            if (createNewVariables) {
                currentVars.add(
                    srcVar.copy(
                        name = targetName,
                        label = "${method.spssKeyword}(${srcVar.name})",
                        missing = com.example.model.MissingSpec.None
                    )
                )
            }
            columnUpdates[targetName] = outArr
            summaryRecords.add(
                PivotRecord(
                    mapOf("Result Variable" to targetName),
                    mapOf(
                        "Function" to method.label,
                        "N of Replaced Missing Values" to replacedCount.toString(),
                        "Valid Cases Total" to n.toString()
                    )
                )
            )
        }

        val allVarNames = currentVars.map { it.name }
        val colIndex = CompactRowMap.buildIndex(allVarNames)
        val newCases = ArrayList<Map<String, String>>(n)
        for (rIdx in 0 until n) {
            EngineCancellation.checkInterrupt(rIdx)
            val row = dataset.cases[rIdx]
            val arr = Array(allVarNames.size) { cIdx ->
                val vName = allVarNames[cIdx]
                columnUpdates[vName]?.get(rIdx) ?: row[vName].orEmpty()
            }
            newCases.add(CompactRowMap(colIndex, arr))
        }

        val updatedDs = dataset.copy(variables = currentVars, cases = newCases)
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Replace Missing Values"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Result Variables",
                title = "Result Variables",
                allDimensions = listOf("Result Variable"),
                rowDimensions = listOf("Result Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("Function", "N of Replaced Missing Values", "Valid Cases Total"),
                records = summaryRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(OutputSection(title = "Replace Missing Values", nodes = nodes), updatedDs)
    }

    private fun nearbyValues(values: DoubleArray, center: Int, span: Int): List<Double> {
        val out = mutableListOf<Double>()
        var countL = 0
        for (i in center - 1 downTo 0) {
            if (!values[i].isNaN()) {
                out.add(values[i]); countL++
                if (countL >= span) break
            }
        }
        var countR = 0
        for (i in center + 1 until values.size) {
            if (!values[i].isNaN()) {
                out.add(values[i]); countR++
                if (countR >= span) break
            }
        }
        return out
    }

    /** 2. Data > Identify Duplicate Cases... */
    fun identifyDuplicateCases(
        dataset: Dataset,
        matchVars: List<String>,
        indicatorName: String = "PrimaryLast",
        seqVarName: String? = "MatchSequence",
        keepLastAsPrimary: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = matchVars.mapNotNull { dataset.getVariable(it) }
        val sortedDs = if (vars.isNotEmpty()) {
            StatisticsEngine.sortCases(dataset, vars.map { com.example.model.SortCriterion(it.name, true) })
        } else dataset

        val n = sortedDs.cases.size
        val keys = Array(n) { i ->
            val r = sortedDs.cases[i]
            vars.joinToString("\u0001") { v -> r[v.name].orEmpty().trim() }
        }

        val isPrimary = BooleanArray(n)
        val seqNum = IntArray(n)
        var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n && keys[j] == keys[i]) j++
            val groupSize = j - i
            if (groupSize == 1) {
                isPrimary[i] = true
                seqNum[i] = 0
            } else {
                for (k in i until j) {
                    val offset = k - i
                    seqNum[k] = offset + 1
                    isPrimary[k] = if (keepLastAsPrimary) (k == j - 1) else (k == i)
                }
            }
            i = j
        }

        val cleanInd = indicatorName.ifBlank { "PrimaryLast" }
        val newVars = sortedDs.variables.toMutableList()
        if (newVars.none { it.name.equals(cleanInd, true) }) {
            newVars.add(
                VariableDef(
                    name = cleanInd,
                    type = VariableType.NUMERIC,
                    width = 4,
                    decimals = 0,
                    label = "Indicator of each ${if (keepLastAsPrimary) "last" else "first"} matching case as Primary",
                    valueLabels = mapOf("0" to "Duplicate Case", "1" to "Primary Case"),
                    measure = MeasurementLevel.NOMINAL
                )
            )
        }
        val cleanSeq = seqVarName?.takeIf { it.isNotBlank() }
        if (cleanSeq != null && newVars.none { it.name.equals(cleanSeq, true) }) {
            newVars.add(VariableDef(cleanSeq, VariableType.NUMERIC, 5, 0, "Matching sequence count", measure = MeasurementLevel.SCALE))
        }

        val names = newVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(names)
        val newCases = ArrayList<Map<String, String>>(n)
        for (rIdx in 0 until n) {
            val row = sortedDs.cases[rIdx]
            val arr = Array(names.size) { c ->
                when (names[c]) {
                    cleanInd -> if (isPrimary[rIdx]) "1" else "0"
                    cleanSeq -> seqNum[rIdx].toString()
                    else -> row[names[c]].orEmpty()
                }
            }
            newCases.add(CompactRowMap(colIdx, arr))
        }

        val primaryCount = isPrimary.count { it }
        val dupCount = n - primaryCount
        val records = listOf(
            PivotRecord(mapOf("Row Type" to "Duplicate Cases"), mapOf("N" to dupCount.toString(), "Percent" to "${fmt1(if (n > 0) dupCount * 100.0 / n else 0.0)}%")),
            PivotRecord(mapOf("Row Type" to "Primary Cases"), mapOf("N" to primaryCount.toString(), "Percent" to "${fmt1(if (n > 0) primaryCount * 100.0 / n else 0.0)}%")),
            PivotRecord(mapOf("Row Type" to "Total"), mapOf("N" to n.toString(), "Percent" to "100.0%"), isTotalRow = true)
        )

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Identify Duplicate Cases"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Indicator Summary ($cleanInd)",
                title = "Indicator of each matching case as Primary ($cleanInd)",
                allDimensions = listOf("Row Type"),
                rowDimensions = listOf("Row Type"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Percent"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(
            OutputSection(title = "Identify Duplicate Cases", nodes = nodes),
            sortedDs.copy(variables = newVars, cases = newCases)
        )
    }

    /** 3. Data > Identify Unusual Cases... (Anomaly Index) */
    fun identifyUnusualCases(
        dataset: Dataset,
        analysisVars: List<String>,
        numPeerGroups: Int = 3,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = analysisVars.mapNotNull { dataset.getVariable(it) }.filter { it.type.isNumericLike }
        val n = dataset.cases.size
        val p = vars.size
        if (p == 0 || n < 3) {
            return ProcedureWithDatasetResult(
                OutputSection(title = "Identify Unusual Cases", nodes = listOf(OutputNode.TextNode(title = "Error", body = "Select numeric analysis variables with at least 3 cases."))),
                dataset
            )
        }

        // Compute standardized matrix & peer groups via K-Means then Group Deviation Index
        val kmRes = ClusterAndGlmEngine.runKMeansCluster(
            dataset = dataset,
            varNames = vars.map { it.name },
            numClusters = numPeerGroups.coerceIn(2, minOf(6, max(2, n))),
            maxIterations = 15,
            showAnova = false,
            showCaseMembership = false,
            saveClusterVar = false,
            options = options,
            syntaxUsed = ""
        )

        val means = DoubleArray(p)
        val sds = DoubleArray(p) { 1.0 }
        val xMat = Array(n) { DoubleArray(p) { Double.NaN } }
        for (j in 0 until p) {
            var c = 0; var s = 0.0
            for (i in 0 until n) {
                val raw = dataset.cases[i][vars[j].name]
                val d = if (vars[j].isMissingValue(raw)) null else com.example.model.toLocalizedDoubleOrNull(raw)
                if (d != null) { xMat[i][j] = d; s += d; c++ }
            }
            val m = if (c > 0) s / c else 0.0
            means[j] = m
            var ss = 0.0
            for (i in 0 until n) if (!xMat[i][j].isNaN()) ss += (xMat[i][j] - m) * (xMat[i][j] - m)
            sds[j] = sqrt(ss / (c - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)
        }

        // Quick 1-group or K-peer standardized Euclidean deviation ratio
        val dists = DoubleArray(n)
        for (i in 0 until n) {
            var sumSq = 0.0
            var validP = 0
            for (j in 0 until p) {
                if (!xMat[i][j].isNaN()) {
                    val z = (xMat[i][j] - means[j]) / sds[j]
                    sumSq += z * z
                    validP++
                }
            }
            dists[i] = if (validP > 0) sqrt(sumSq / validP) else 0.0
        }
        val meanDist = dists.average().coerceAtLeast(1e-9)
        val anomalyIdx = DoubleArray(n) { dists[it] / meanDist }

        val idxVarName = uniqueVarName("AnomalyIndex", dataset.variables)
        val newVars = dataset.variables + VariableDef(idxVarName, VariableType.NUMERIC, 8, 3, "Case Anomaly Index", measure = MeasurementLevel.SCALE)
        val colIdx = CompactRowMap.buildIndex(newVars.map { it.name })
        val newCases = ArrayList<Map<String, String>>(n)
        for (i in 0 until n) {
            val row = dataset.cases[i]
            val arr = Array(newVars.size) { c ->
                if (newVars[c].name == idxVarName) com.example.model.formatCleanDecimal(anomalyIdx[i], 3) else row[newVars[c].name].orEmpty()
            }
            newCases.add(CompactRowMap(colIdx, arr))
        }

        val topAnomalies = (0 until n).sortedByDescending { anomalyIdx[it] }.take(10)
        val anomRecords = topAnomalies.map { cIdx ->
            val maxVarIdx = (0 until p).maxByOrNull { j ->
                if (xMat[cIdx][j].isNaN()) -1.0 else abs((xMat[cIdx][j] - means[j]) / sds[j])
            } ?: 0
            PivotRecord(
                mapOf("Case Number" to "${cIdx + 1}"),
                mapOf(
                    "Anomaly Index" to com.example.model.formatCleanDecimal(anomalyIdx[cIdx], 3),
                    "Most Deviating Variable" to vars[maxVarIdx].name,
                    "Status" to if (anomalyIdx[cIdx] >= 2.0) "Unusual (>= 2.0)" else "Normal"
                )
            )
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Identify Unusual Cases"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Anomaly Case Index List (Top 10)",
                title = "Anomaly Case Index List (Top 10)",
                footnote = "Created variable '$idxVarName'. Cases with Anomaly Index >= 2.000 are flagged unusual (Peer Groups = ${kmRes.section.title}).",
                allDimensions = listOf("Case Number"),
                rowDimensions = listOf("Case Number"),
                colDimensions = emptyList(),
                metricColumns = listOf("Anomaly Index", "Most Deviating Variable", "Status"),
                records = anomRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(
            OutputSection(title = "Identify Unusual Cases", nodes = nodes),
            dataset.copy(variables = newVars, cases = newCases)
        )
    }

    /** 4. Data > Sort Variables... */
    fun sortVariables(dataset: Dataset, criterion: VariableSortCriterion, ascending: Boolean): Dataset {
        val sortedVars = dataset.variables.sortedWith { a, b ->
            val cmp = when (criterion) {
                VariableSortCriterion.NAME -> a.name.lowercase(Locale.US).compareTo(b.name.lowercase(Locale.US))
                VariableSortCriterion.TYPE -> a.type.displayName.compareTo(b.type.displayName)
                VariableSortCriterion.WIDTH -> a.width.compareTo(b.width)
                VariableSortCriterion.DECIMALS -> a.decimals.compareTo(b.decimals)
                VariableSortCriterion.LABEL -> a.label.lowercase(Locale.US).compareTo(b.label.lowercase(Locale.US))
                VariableSortCriterion.MEASURE -> a.measure.displayName.compareTo(b.measure.displayName)
                VariableSortCriterion.ALIGN -> a.align.displayName.compareTo(b.align.displayName)
            }
            if (ascending) cmp else -cmp
        }
        val names = sortedVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(names)
        val reorderedCases = dataset.cases.map { row ->
            CompactRowMap(colIdx, Array(names.size) { c -> row[names[c]].orEmpty() })
        }
        return dataset.copy(variables = sortedVars, cases = reorderedCases)
    }

    /** 5. Data > Transpose... */
    fun transposeDataset(
        dataset: Dataset,
        varNames: List<String>,
        nameVarName: String? = null
    ): Dataset {
        val targetVars = varNames.mapNotNull { dataset.getVariable(it) }
            .ifEmpty { dataset.variables }
        val nCases = dataset.cases.size
        val nameVar = nameVarName?.let { dataset.getVariable(it) }

        val colVars = mutableListOf(
            VariableDef("CASE_LBL", VariableType.STRING, 24, 0, "Original Variable Name", measure = MeasurementLevel.NOMINAL)
        )
        val caseColNames = ArrayList<String>(nCases)
        for (i in 0 until nCases) {
            val rawLbl = nameVar?.let { dataset.cases[i][it.name]?.trim() }?.takeIf { it.isNotBlank() }
            val clean = sanitizeVarName(rawLbl ?: "var${String.format(Locale.US, "%03d", i + 1)}", caseColNames)
            caseColNames.add(clean)
            colVars.add(VariableDef(clean, VariableType.STRING, 16, 0, rawLbl ?: "Case ${i + 1}", measure = MeasurementLevel.SCALE))
        }

        val allNewNames = colVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(allNewNames)
        val newCases = targetVars.mapIndexed { vIdx, origVar ->
            EngineCancellation.checkInterrupt(vIdx)
            val arr = Array(allNewNames.size) { c ->
                if (c == 0) origVar.name else dataset.cases[c - 1][origVar.name].orEmpty()
            }
            CompactRowMap(colIdx, arr)
        }
        return dataset.copy(
            id = UUID.randomUUID().toString(),
            name = "${dataset.name}_T",
            fileName = "${dataset.name}_T.sav",
            variables = colVars,
            cases = newCases,
            activeFilterFlags = CompactFilterFlags.allTrue(newCases.size)
        )
    }

    /** 6. Data > Copy Dataset... */
    fun copyDataset(dataset: Dataset, newName: String): Dataset {
        val clean = newName.trim().ifBlank { "${dataset.name}_Copy" }
        return dataset.copy(
            id = UUID.randomUUID().toString(),
            name = clean,
            fileName = "$clean.sav"
        )
    }

    /** 7. Data > Merge Files (Add Cases / Add Variables) */
    fun mergeFilesAddCases(baseDs: Dataset, otherDs: Dataset): Dataset {
        val unionVars = baseDs.variables.toMutableList()
        otherDs.variables.forEach { ov ->
            if (unionVars.none { it.name.equals(ov.name, true) }) {
                unionVars.add(ov)
            }
        }
        val names = unionVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(names)
        val combinedCases = ArrayList<Map<String, String>>(baseDs.cases.size + otherDs.cases.size)
        for (i in baseDs.cases.indices) {
            EngineCancellation.checkInterrupt(i)
            val row = baseDs.cases[i]
            combinedCases.add(CompactRowMap(colIdx, Array(names.size) { c -> row[names[c]].orEmpty() }))
        }
        for (i in otherDs.cases.indices) {
            EngineCancellation.checkInterrupt(i)
            val row = otherDs.cases[i]
            combinedCases.add(CompactRowMap(colIdx, Array(names.size) { c -> row[names[c]].orEmpty() }))
        }
        return baseDs.copy(
            variables = unionVars,
            cases = combinedCases,
            activeFilterFlags = CompactFilterFlags.allTrue(combinedCases.size)
        )
    }

    fun mergeFilesAddVariables(baseDs: Dataset, otherDs: Dataset, keyVarName: String? = null): Dataset {
        val mergedVars = baseDs.variables.toMutableList()
        val extraVars = mutableListOf<VariableDef>()
        otherDs.variables.forEach { ov ->
            if (!ov.name.equals(keyVarName, true) && mergedVars.none { it.name.equals(ov.name, true) }) {
                mergedVars.add(ov)
                extraVars.add(ov)
            }
        }
        val keyLookup = if (!keyVarName.isNullOrBlank()) {
            otherDs.cases.associateBy { it[keyVarName].orEmpty().trim() }
        } else null

        val names = mergedVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(names)
        val extraSet = extraVars.map { it.name }.toSet()
        val newCases = baseDs.cases.mapIndexed { rIdx, row ->
            val matchRow = if (keyLookup != null) {
                keyLookup[row[keyVarName!!].orEmpty().trim()]
            } else {
                otherDs.cases.getOrNull(rIdx)
            }
            val arr = Array(names.size) { c ->
                val vName = names[c]
                if (vName in extraSet) matchRow?.get(vName).orEmpty() else row[vName].orEmpty()
            }
            CompactRowMap(colIdx, arr)
        }
        return baseDs.copy(variables = mergedVars, cases = newCases)
    }

    /** 8. Edit > Find and Replace */
    fun findAndReplace(
        dataset: Dataset,
        findText: String,
        replaceText: String?,
        matchCase: Boolean,
        wholeCell: Boolean,
        targetVarName: String? = null
    ): FindReplaceResult {
        if (findText.isEmpty()) return FindReplaceResult(dataset, null, null, 0)
        val vars = dataset.variables
        val targetColIdx = targetVarName?.let { tn -> vars.indexOfFirst { it.name == tn } } ?: -1
        var firstR: Int? = null
        var firstC: Int? = null
        var count = 0

        val colIndex = CompactRowMap.buildIndex(vars.map { it.name })
        val mutatedCases = if (replaceText != null) ArrayList<Map<String, String>>(dataset.cases.size) else null

        for (rIdx in dataset.cases.indices) {
            EngineCancellation.checkInterrupt(rIdx)
            val row = dataset.cases[rIdx]
            val arr = if (mutatedCases != null) Array(vars.size) { "" } else null
            for (cIdx in vars.indices) {
                val vName = vars[cIdx].name
                val cellVal = row[vName].orEmpty()
                val inScope = targetColIdx < 0 || targetColIdx == cIdx
                val matched = inScope && if (wholeCell) {
                    cellVal.equals(findText, ignoreCase = !matchCase)
                } else {
                    cellVal.contains(findText, ignoreCase = !matchCase)
                }
                if (matched) {
                    if (firstR == null) {
                        firstR = rIdx; firstC = cIdx
                    }
                    count++
                }
                if (arr != null) {
                    arr[cIdx] = if (matched && replaceText != null) {
                        if (wholeCell) replaceText else cellVal.replace(findText, replaceText, ignoreCase = !matchCase)
                    } else cellVal
                }
            }
            if (arr != null && mutatedCases != null) {
                mutatedCases.add(CompactRowMap(colIndex, arr))
            }
        }
        val nextDs = if (mutatedCases != null && count > 0) dataset.copy(cases = mutatedCases) else dataset
        return FindReplaceResult(nextDs, firstR, firstC, count)
    }

    /** 9. Utilities > Sample Size & Power Calculator */
    fun computeSampleSizeCochranMorgan(
        populationSize: Int?,
        confidenceLevelPct: Double = 95.0,
        marginOfError: Double = 0.05,
        proportionP: Double = 0.5,
        options: AppOptions
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val alpha = (1.0 - confidenceLevelPct / 100.0).coerceIn(0.0001, 0.5)
        val z = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
        val p = proportionP.coerceIn(0.01, 0.99)
        val q = 1.0 - p
        val d = marginOfError.coerceIn(0.001, 0.5)

        val nCochranInfinite = ceil((z * z * p * q) / (d * d)).toInt()
        val nCochranFinite = if (populationSize != null && populationSize > 0) {
            ceil(nCochranInfinite / (1.0 + (nCochranInfinite - 1.0) / populationSize)).toInt()
        } else null

        val chi2Morgan = 3.841 // Krejcie & Morgan (1970) chi-square for df=1, 95% CI
        val nMorgan = if (populationSize != null && populationSize > 0) {
            val num = chi2Morgan * populationSize * 0.25
            val den = (0.05 * 0.05) * (populationSize - 1) + chi2Morgan * 0.25
            ceil(num / den).toInt()
        } else null

        val records = mutableListOf(
            PivotRecord(mapOf("Parameter / Method" to "Confidence Level (1 - α)"), mapOf("Value" to "${com.example.model.formatCleanDecimal(confidenceLevelPct, 1)}% (Z = ${com.example.model.formatCleanDecimal(z, 3)})")),
            PivotRecord(mapOf("Parameter / Method" to "Margin of Error (d)"), mapOf("Value" to com.example.model.formatCleanDecimal(d, 3))),
            PivotRecord(mapOf("Parameter / Method" to "Estimated Proportion (p)"), mapOf("Value" to com.example.model.formatCleanDecimal(p, 2))),
            PivotRecord(mapOf("Parameter / Method" to "Cochran Formula (Unknown / Infinite N)"), mapOf("Value" to "n = $nCochranInfinite"))
        )
        if (populationSize != null && populationSize > 0) {
            records.add(PivotRecord(mapOf("Parameter / Method" to "Population Size (N)"), mapOf("Value" to populationSize.toString())))
            records.add(PivotRecord(mapOf("Parameter / Method" to "Cochran Finite-Population Adjusted"), mapOf("Value" to "n = ${nCochranFinite ?: nCochranInfinite}")))
            records.add(PivotRecord(mapOf("Parameter / Method" to "Krejcie & Morgan (1970) (α=0.05, d=0.05)"), mapOf("Value" to "n = ${nMorgan ?: nCochranInfinite}")))
        }

        val nodes = mutableListOf<OutputNode>(
            OutputNode.TitleNode(text = "Sample Size Determination (Cochran & Krejcie-Morgan)"),
            OutputNode.PivotTableNode(
                label = "Sample Size Calculation",
                title = "Sample Size Calculation",
                allDimensions = listOf("Parameter / Method"),
                rowDimensions = listOf("Parameter / Method"),
                colDimensions = emptyList(),
                metricColumns = listOf("Value"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Sample Size Calculator", nodes = nodes)
    }

    /** 10. Transform > Recode into Same Variables / Different Variables */
    fun recodeVariables(
        dataset: Dataset,
        varNames: List<String>,
        targetVarNames: List<String> = emptyList(),
        targetVarLabels: List<String> = emptyList(),
        intoDifferent: Boolean = false,
        rules: List<RecodeRule>,
        copyUnmatched: Boolean = true,
        convertNumericStrings: Boolean = false
    ): Dataset {
        if (varNames.isEmpty() || rules.isEmpty()) return dataset
        val sourceVars = varNames.mapNotNull { dataset.getVariable(it) }
        if (sourceVars.isEmpty()) return dataset

        val specificRules = rules.filter { it.matchType != RecodeMatchType.ELSE }
        val elseRule = rules.lastOrNull { it.matchType == RecodeMatchType.ELSE }

        fun matchesRule(v: VariableDef, raw: String?, rule: RecodeRule): Boolean {
            return when (rule.matchType) {
                RecodeMatchType.MISSING -> v.isMissingValue(raw)
                RecodeMatchType.ELSE -> true
                RecodeMatchType.EXACT -> {
                    if (v.isMissingValue(raw)) false
                    else if (v.type.isNumericLike) {
                        val dRaw = com.example.model.toLocalizedDoubleOrNull(raw)
                        val dRule = com.example.model.toLocalizedDoubleOrNull(rule.value1)
                        if (dRaw != null && dRule != null) abs(dRaw - dRule) < 1e-9
                        else raw.orEmpty().trim() == rule.value1.trim()
                    } else {
                        raw.orEmpty() == rule.value1
                    }
                }
                RecodeMatchType.RANGE -> {
                    if (v.isMissingValue(raw)) false
                    else {
                        val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: return false
                        val a = com.example.model.toLocalizedDoubleOrNull(rule.value1) ?: return false
                        val b = com.example.model.toLocalizedDoubleOrNull(rule.value2) ?: return false
                        val lo = minOf(a, b)
                        val hi = maxOf(a, b)
                        d in lo..hi
                    }
                }
                RecodeMatchType.LOWEST_TO -> {
                    if (v.isMissingValue(raw)) false
                    else {
                        val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: return false
                        val hi = com.example.model.toLocalizedDoubleOrNull(rule.value1) ?: return false
                        d <= hi
                    }
                }
                RecodeMatchType.TO_HIGHEST -> {
                    if (v.isMissingValue(raw)) false
                    else {
                        val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: return false
                        val lo = com.example.model.toLocalizedDoubleOrNull(rule.value1) ?: return false
                        d >= lo
                    }
                }
            }
        }

        fun applyRulesToCell(v: VariableDef, destType: VariableType, raw: String?): String {
            val matched = specificRules.firstOrNull { matchesRule(v, raw, it) } ?: elseRule
            val outVal = when {
                matched != null -> when {
                    matched.setSystemMissing -> ""
                    matched.copyOriginal -> raw.orEmpty()
                    else -> matched.targetValue
                }
                copyUnmatched -> raw.orEmpty()
                else -> ""
            }
            val shouldNormalize = convertNumericStrings ||
                (destType.isNumericLike && matched != null && !matched.setSystemMissing && !matched.copyOriginal)
            return if (shouldNormalize && outVal.isNotBlank()) {
                com.example.model.toLocalizedDoubleOrNull(outVal)?.let { d ->
                    val clean = com.example.model.normalizeNegativeZero(d, 6)
                    if (abs(clean - clean.toLong()) < 1e-9) clean.toLong().toString() else clean.toString()
                } ?: outVal
            } else outVal
        }

        val allTargetsNumeric = rules.filter { !it.setSystemMissing && !it.copyOriginal && it.targetValue.isNotBlank() }
            .all { com.example.model.toLocalizedDoubleOrNull(it.targetValue) != null }

        val updatedVars = dataset.variables.toMutableList()
        val destColNames = mutableListOf<String>()

        sourceVars.forEachIndexed { idx, srcVar ->
            if (intoDifferent) {
                val desiredName = targetVarNames.getOrNull(idx)?.trim()?.takeIf { it.isNotBlank() }
                    ?: uniqueVarName("${srcVar.name}_rec", updatedVars)
                val finalName = sanitizeVarName(desiredName, updatedVars.map { it.name })
                val label = targetVarLabels.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "${srcVar.name} (Recoded)"
                val nextType = if (srcVar.type == VariableType.STRING && !allTargetsNumeric && !convertNumericStrings) {
                    VariableType.STRING
                } else {
                    VariableType.NUMERIC
                }
                updatedVars.add(
                    VariableDef(
                        name = finalName,
                        type = nextType,
                        decimals = if (nextType == VariableType.STRING) 0 else 2,
                        label = label,
                        measure = if (nextType == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.ORDINAL
                    )
                )
                destColNames.add(finalName)
            } else {
                destColNames.add(srcVar.name)
            }
        }

        val allVarNames = updatedVars.map { it.name }
        val colIdx = CompactRowMap.buildIndex(allVarNames)
        val newCases = ArrayList<Map<String, String>>(dataset.cases.size)
        for (rIdx in dataset.cases.indices) {
            EngineCancellation.checkInterrupt(rIdx)
            val row = dataset.cases[rIdx]
            val arr = Array(allVarNames.size) { c -> row[allVarNames[c]].orEmpty() }
            sourceVars.forEachIndexed { sIdx, srcVar ->
                val destCol = destColNames[sIdx]
                val destIdx = colIdx[destCol] ?: return@forEachIndexed
                val destType = updatedVars.getOrNull(destIdx)?.type ?: srcVar.type
                arr[destIdx] = applyRulesToCell(srcVar, destType, row[srcVar.name])
            }
            newCases.add(CompactRowMap(colIdx, arr))
        }
        return dataset.copy(variables = updatedVars, cases = newCases)
    }

    /** 11. Utilities > A Priori Power & Sample Size Analysis */
    fun computePowerAndSampleSize(
        testType: PowerTestType,
        effectSize: Double,
        alpha: Double = 0.05,
        targetPower: Double = 0.80,
        twoTailed: Boolean = true,
        numGroups: Int = 3,
        numPredictors: Int = 3,
        options: AppOptions
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = alpha.coerceIn(0.001, 0.25)
        val cleanPower = targetPower.coerceIn(0.50, 0.995)
        val cleanEs = effectSize.coerceIn(0.02, 5.0)
        val tailAlpha = if (twoTailed) cleanAlpha else cleanAlpha * 2.0

        fun fCritical(df1: Double, df2: Double, a: Double): Double {
            var lo = 0.0
            var hi = 200.0
            for (iter in 0 until 45) {
                val mid = 0.5 * (lo + hi)
                if (ProbabilityDistributions.pValueF(mid, df1, df2) > a) lo = mid else hi = mid
            }
            return 0.5 * (lo + hi)
        }

        fun noncentralFPower(fCrit: Double, df1: Double, df2: Double, lambda: Double): Double {
            val denom = (df1 + 2.0 * lambda).coerceAtLeast(1e-9)
            val df1Star = ((df1 + lambda) * (df1 + lambda)) / denom
            val scale = (df1 + lambda) / df1
            return ProbabilityDistributions.pValueF((fCrit / scale).coerceAtLeast(0.0), df1Star, df2)
        }

        fun solveNForPower(pwrGoal: Double): Pair<Int, Double> {
            return when (testType) {
                PowerTestType.ONE_SAMPLE_T, PowerTestType.PAIRED_T -> {
                    val zA = ProbabilityDistributions.normalInv(1.0 - tailAlpha / 2.0)
                    val zB = ProbabilityDistributions.normalInv(pwrGoal)
                    var n = ceil(((zA + zB) / cleanEs).let { it * it }).toInt().coerceAtLeast(3)
                    for (iter in 0 until 8) {
                        val df = (n - 1).toDouble()
                        val tA = ProbabilityDistributions.tCritical(df, tailAlpha)
                        val tB = ProbabilityDistributions.tCritical(df, 2.0 * (1.0 - pwrGoal))
                        n = ceil(((tA + tB) / cleanEs).let { it * it }).toInt().coerceAtLeast(3)
                    }
                    val achieved = ProbabilityDistributions.normalCdf(sqrt(n.toDouble()) * cleanEs - ProbabilityDistributions.normalInv(1.0 - tailAlpha / 2.0))
                    n to achieved
                }
                PowerTestType.INDEPENDENT_T -> {
                    val zA = ProbabilityDistributions.normalInv(1.0 - tailAlpha / 2.0)
                    val zB = ProbabilityDistributions.normalInv(pwrGoal)
                    var nPerGrp = ceil(2.0 * ((zA + zB) / cleanEs).let { it * it }).toInt().coerceAtLeast(3)
                    for (iter in 0 until 8) {
                        val df = (2 * nPerGrp - 2).toDouble()
                        val tA = ProbabilityDistributions.tCritical(df, tailAlpha)
                        val tB = ProbabilityDistributions.tCritical(df, 2.0 * (1.0 - pwrGoal))
                        nPerGrp = ceil(2.0 * ((tA + tB) / cleanEs).let { it * it }).toInt().coerceAtLeast(3)
                    }
                    val totalN = nPerGrp * 2
                    val achieved = ProbabilityDistributions.normalCdf(sqrt(nPerGrp / 2.0) * cleanEs - ProbabilityDistributions.normalInv(1.0 - tailAlpha / 2.0))
                    totalN to achieved
                }
                PowerTestType.CORRELATION_R -> {
                    val r = cleanEs.coerceIn(0.02, 0.98)
                    val zr = 0.5 * kotlin.math.ln((1.0 + r) / (1.0 - r))
                    val zA = ProbabilityDistributions.normalInv(1.0 - tailAlpha / 2.0)
                    val zB = ProbabilityDistributions.normalInv(pwrGoal)
                    val n = (ceil(((zA + zB) / zr).let { it * it }).toInt() + 3).coerceAtLeast(4)
                    val achieved = ProbabilityDistributions.normalCdf(sqrt((n - 3).toDouble()) * zr - zA)
                    n to achieved
                }
                PowerTestType.ONE_WAY_ANOVA -> {
                    val k = numGroups.coerceIn(2, 20)
                    val df1 = (k - 1).toDouble()
                    var nTotal = (k * 2).coerceAtLeast(6)
                    var lastPwr = 0.0
                    while (nTotal < 50000) {
                        val df2 = (nTotal - k).toDouble()
                        val fc = fCritical(df1, df2, cleanAlpha)
                        val lambda = nTotal * cleanEs * cleanEs
                        lastPwr = noncentralFPower(fc, df1, df2, lambda)
                        if (lastPwr >= pwrGoal) break
                        nTotal += if (nTotal < 500) 1 else if (nTotal < 2000) k else 10
                    }
                    nTotal to lastPwr
                }
                PowerTestType.MULTIPLE_REGRESSION -> {
                    val m = numPredictors.coerceIn(1, 30)
                    val df1 = m.toDouble()
                    var nTotal = (m + 4).coerceAtLeast(6)
                    var lastPwr = 0.0
                    while (nTotal < 50000) {
                        val df2 = (nTotal - m - 1).toDouble()
                        val fc = fCritical(df1, df2, cleanAlpha)
                        val lambda = nTotal * cleanEs
                        lastPwr = noncentralFPower(fc, df1, df2, lambda)
                        if (lastPwr >= pwrGoal) break
                        nTotal += if (nTotal < 500) 1 else 5
                    }
                    nTotal to lastPwr
                }
            }
        }

        val (reqN, achievedPwr) = solveNForPower(cleanPower)
        val perGroupNote = if (testType == PowerTestType.INDEPENDENT_T) " (n = ${reqN / 2} per group)"
        else if (testType == PowerTestType.ONE_WAY_ANOVA) " (n ≈ ${ceil(reqN.toDouble() / numGroups.coerceIn(2, 20)).toInt()} per group)"
        else ""

        val mainRecs = mutableListOf(
            PivotRecord(mapOf("Parameter" to "Statistical Test"), mapOf("Value" to testType.label)),
            PivotRecord(mapOf("Parameter" to "Effect Size (${testType.esSymbol})"), mapOf("Value" to com.example.model.formatCleanDecimal(cleanEs, 3))),
            PivotRecord(mapOf("Parameter" to "Significance Level (α)"), mapOf("Value" to "${com.example.model.formatCleanDecimal(cleanAlpha, 3)} (${if (twoTailed) "2-tailed" else "1-tailed"})")),
            PivotRecord(mapOf("Parameter" to "Target Power (1 - β)"), mapOf("Value" to com.example.model.formatCleanDecimal(cleanPower, 3)))
        )
        if (testType == PowerTestType.ONE_WAY_ANOVA) {
            mainRecs.add(PivotRecord(mapOf("Parameter" to "Number of Groups (k)"), mapOf("Value" to "${numGroups.coerceIn(2, 20)}")))
        } else if (testType == PowerTestType.MULTIPLE_REGRESSION) {
            mainRecs.add(PivotRecord(mapOf("Parameter" to "Number of Predictors (m)"), mapOf("Value" to "${numPredictors.coerceIn(1, 30)}")))
        }
        mainRecs.add(PivotRecord(mapOf("Parameter" to "Required Total Sample Size (N)"), mapOf("Value" to "$reqN$perGroupNote"), isTotalRow = true))
        mainRecs.add(PivotRecord(mapOf("Parameter" to "Actual Achieved Power"), mapOf("Value" to com.example.model.formatCleanDecimal(achievedPwr.coerceIn(0.0, 0.9999), 3))))

        val curveRecs = listOf(0.70, 0.75, 0.80, 0.85, 0.90, 0.95).map { pLvl ->
            val (nLvl, pwrLvl) = solveNForPower(pLvl)
            PivotRecord(
                mapOf("Target Power" to com.example.model.formatCleanDecimal(pLvl, 2)),
                mapOf("Total Sample Size (N)" to nLvl.toString(), "Actual Power" to com.example.model.formatCleanDecimal(pwrLvl.coerceIn(0.0, 0.9999), 3))
            )
        }

        val nodes = mutableListOf<OutputNode>(
            OutputNode.TitleNode(text = "Power & Sample Size Analysis (${testType.label})"),
            OutputNode.PivotTableNode(
                label = "A Priori Sample Size Estimate",
                title = "A Priori Sample Size Estimate",
                allDimensions = listOf("Parameter"),
                rowDimensions = listOf("Parameter"),
                colDimensions = emptyList(),
                metricColumns = listOf("Value"),
                records = mainRecs,
                tableLookStyle = look
            ),
            OutputNode.PivotTableNode(
                label = "Sample Size Sensitivity Across Power",
                title = "Sample Size Sensitivity Across Power Levels",
                allDimensions = listOf("Target Power"),
                rowDimensions = listOf("Target Power"),
                colDimensions = emptyList(),
                metricColumns = listOf("Total Sample Size (N)", "Actual Power"),
                records = curveRecs,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Power & Sample Size Analysis", nodes = nodes)
    }

    private fun uniqueVarName(base: String, existing: List<VariableDef>): String {
        if (existing.none { it.name.equals(base, true) }) return base
        var idx = 2
        while (existing.any { it.name.equals("${base}_$idx", true) }) idx++
        return "${base}_$idx"
    }

    private fun sanitizeVarName(raw: String, used: List<String>): String {
        val clean = raw.replace(Regex("[^A-Za-z0-9_\\u0600-\\u06FF]"), "_").ifBlank { "var" }
        if (used.none { it.equals(clean, true) }) return clean
        var idx = 2
        while (used.any { it.equals("${clean}_$idx", true) }) idx++
        return "${clean}_$idx"
    }

    private fun fmt1(v: Double): String = com.example.model.formatCleanDecimal(v, 1)
}
