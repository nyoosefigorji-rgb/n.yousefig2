package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.Dataset
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.OutputValueDisplayMode
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.ScatterPoint
import com.example.model.VariableDef
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class CaseSummaryStat(val label: String, val syntaxKeyword: String) {
    N("Number of Cases (N)", "COUNT"),
    MEAN("Mean", "MEAN"),
    MEDIAN("Median", "MEDIAN"),
    STD_DEV("Std. Deviation", "STDDEV"),
    MIN("Minimum", "MIN"),
    MAX("Maximum", "MAX"),
    RANGE("Range", "RANGE"),
    SUM("Sum", "SUM"),
    SE_MEAN("S.E. of Mean", "SEMEAN"),
    VARIANCE("Variance", "VARIANCE"),
    FIRST("First", "FIRST"),
    LAST("Last", "LAST")
}

enum class MdsDistanceMode(val label: String) {
    DATA_ARE_DISTANCES("Data are distances"),
    CREATE_FROM_DATA("Create distances from data")
}

enum class MdsShape(val label: String, val syntaxKeyword: String) {
    SQUARE_SYMMETRIC("Square symmetric", "SYMMETRIC"),
    SQUARE_ASYMMETRIC("Square asymmetric", "ASYMMETRIC")
}

enum class MdsLevel(val label: String, val syntaxKeyword: String) {
    ORDINAL("Ordinal", "ORDINAL"),
    INTERVAL("Interval", "INTERVAL"),
    RATIO("Ratio", "RATIO")
}

enum class MdsConditionality(val label: String, val syntaxKeyword: String) {
    MATRIX("Matrix", "MATRIX"),
    ROW("Row", "ROW"),
    UNCONDITIONAL("Unconditional", "UNCONDITIONAL")
}

enum class MdsCreateMeasure(val label: String, val syntaxKeyword: String) {
    EUCLIDEAN("Euclidean distance", "EUCLID"),
    SQUARED_EUCLIDEAN("Squared Euclidean distance", "SEUCLID"),
    CHEBYSHEV("Chebychev", "CHEBYCHEV"),
    BLOCK("Block (Manhattan)", "BLOCK"),
    MINKOWSKI("Minkowski", "MINKOWSKI")
}

enum class MdsTransformValues(val label: String, val syntaxKeyword: String) {
    NONE("None", "NONE"),
    Z_SCORES("Z scores", "Z"),
    RANGE_MINUS1_TO_1("Range -1 to 1", "RANGE(-1,1)"),
    RANGE_0_TO_1("Range 0 to 1", "RANGE(0,1)")
}

object CaseSummaryAndMdsEngine {

    // =========================================================================
    // 1. ANALYZE > REPORTS > CASE SUMMARIES... (SUMMARIZE)
    // =========================================================================
    fun runCaseSummaries(
        dataset: Dataset,
        varNames: List<String>,
        groupingVarNames: List<String> = emptyList(),
        displayCases: Boolean = true,
        limitCases: Boolean = true,
        maxCasesLimit: Int = 100,
        showOnlyValidCases: Boolean = false,
        showCaseNumbers: Boolean = true,
        selectedStats: Set<CaseSummaryStat> = setOf(
            CaseSummaryStat.N,
            CaseSummaryStat.MEAN,
            CaseSummaryStat.STD_DEV,
            CaseSummaryStat.MEDIAN,
            CaseSummaryStat.MIN,
            CaseSummaryStat.MAX
        ),
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.distinct().mapNotNull { dataset.getVariable(it) }
        val groupVars = groupingVarNames.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { gv -> vars.none { it.name == gv.name } }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Summarize (Case Summaries)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        if (vars.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "Case Summaries Error", body = "Select at least one variable to summarize."))
            return OutputSection(title = "Case Summaries", nodes = nodes)
        }

        val activeWithIdx = dataset.activeCasesWithIndices()
        val totalActive = activeWithIdx.size
        val effStats = selectedStats.ifEmpty { setOf(CaseSummaryStat.N, CaseSummaryStat.MEAN) }
        val caseCap = if (limitCases) maxCasesLimit.coerceIn(1, 500) else 500

        // Check missingness per variable across active cases
        val validCases = ArrayList<Pair<Int, Map<String, String>>>(activeWithIdx.size)
        val missingGrpCount: Int
        var validCount = 0
        var missingCount = 0
        for (i in activeWithIdx.indices) {
            EngineCancellation.checkInterrupt(i)
            val (origIdx, row) = activeWithIdx[i]
            val grpOk = groupVars.all { gv ->
                val raw = row[gv.name]
                !gv.isMissingValue(raw) && !raw.isNullOrBlank()
            }
            val varsValidAll = vars.all { v ->
                val raw = row[v.name]
                !v.isMissingValue(raw) && !raw.isNullOrBlank()
            }
            val includeRow = if (showOnlyValidCases) (grpOk && varsValidAll) else grpOk
            if (grpOk && varsValidAll) validCount++ else missingCount++
            if (includeRow) validCases.add(origIdx to row)
        }
        missingGrpCount = totalActive - validCases.size

        // Case Processing Summary
        val procRecs = vars.map { v ->
            var vIncluded = 0
            for ((_, row) in validCases) {
                val raw = row[v.name]
                if (!v.isMissingValue(raw) && !raw.isNullOrBlank()) vIncluded++
            }
            val vExcluded = totalActive - vIncluded
            val pctInc = if (totalActive > 0) vIncluded * 100.0 / totalActive else 0.0
            val pctExc = if (totalActive > 0) vExcluded * 100.0 / totalActive else 0.0
            PivotRecord(
                dimensions = mapOf("Variable" to v.displayHeader(options.outputVarDisplay)),
                metrics = mapOf(
                    "Included N" to "$vIncluded",
                    "Included %" to "${fmt1(pctInc)}%",
                    "Excluded N" to "$vExcluded",
                    "Excluded %" to "${fmt1(pctExc)}%",
                    "Total N" to "$totalActive"
                )
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Processing Summary",
                title = "Case Processing Summary",
                subtitle = if (showOnlyValidCases) "Listwise valid cases only (excluded cases with missing values = $missingCount)" else "Active cases N = $totalActive (excluded on grouping = $missingGrpCount)",
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("Included N", "Included %", "Excluded N", "Excluded %", "Total N"),
                records = procRecs,
                tableLookStyle = look
            )
        )

        fun groupKeyFor(row: Map<String, String>): String {
            if (groupVars.isEmpty()) return "Total"
            return groupVars.joinToString(" | ") { gv -> gv.formatValue(row[gv.name], true).ifBlank { "(Missing)" } }
        }

        val orderedGroups = linkedMapOf<String, MutableList<Pair<Int, Map<String, String>>>>()
        for (pair in validCases) {
            orderedGroups.getOrPut(groupKeyFor(pair.second)) { mutableListOf() }.add(pair)
        }
        val sortedGroupEntries = if (groupVars.isEmpty()) {
            orderedGroups.entries.toList()
        } else {
            orderedGroups.entries.sortedBy { it.key }
        }

        // Case Summaries Detail Table (individual rows + group summary stats + grand total)
        val detailRecs = mutableListOf<PivotRecord>()
        val varMetricHeaders = vars.map { it.displayHeader(options.outputVarDisplay) }
        var displayedCaseCount = 0

        fun computeStatString(v: VariableDef, subset: List<Pair<Int, Map<String, String>>>, stat: CaseSummaryStat): String {
            val rawVals = ArrayList<String>(subset.size)
            val numVals = PrimitiveDoubleBuffer(subset.size.coerceAtLeast(8))
            for ((_, row) in subset) {
                val r = row[v.name]
                if (!v.isMissingValue(r) && !r.isNullOrBlank()) {
                    rawVals.add(r.trim())
                    toLocalizedDoubleOrNull(r)?.let { numVals.add(it) }
                }
            }
            return when (stat) {
                CaseSummaryStat.N -> "${rawVals.size}"
                CaseSummaryStat.FIRST -> rawVals.firstOrNull()?.let { v.formatValue(it, options.outputValDisplay != OutputValueDisplayMode.VALUES) } ?: "."
                CaseSummaryStat.LAST -> rawVals.lastOrNull()?.let { v.formatValue(it, options.outputValDisplay != OutputValueDisplayMode.VALUES) } ?: "."
                else -> {
                    val arr = numVals.toDoubleArray()
                    val n = arr.size
                    if (n == 0) return "."
                    Arrays.sort(arr)
                    val mean = arr.average()
                    var ss = 0.0
                    for (x in arr) ss += (x - mean) * (x - mean)
                    val variance = if (n >= 2) ss / (n - 1) else 0.0
                    val sd = sqrt(variance)
                    when (stat) {
                        CaseSummaryStat.MEAN -> fmt3(mean)
                        CaseSummaryStat.MEDIAN -> fmt3(if (n % 2 == 1) arr[n / 2] else 0.5 * (arr[n / 2 - 1] + arr[n / 2]))
                        CaseSummaryStat.STD_DEV -> if (n >= 2) fmt3(sd) else "."
                        CaseSummaryStat.MIN -> fmt2(arr.first())
                        CaseSummaryStat.MAX -> fmt2(arr.last())
                        CaseSummaryStat.RANGE -> fmt2(arr.last() - arr.first())
                        CaseSummaryStat.SUM -> fmt2(arr.sum())
                        CaseSummaryStat.SE_MEAN -> if (n >= 2) fmt3(sd / sqrt(n.toDouble())) else "."
                        CaseSummaryStat.VARIANCE -> if (n >= 2) fmt3(variance) else "."
                        else -> "."
                    }
                }
            }
        }

        sortedGroupEntries.forEach { (gLabel, rowsInGrp) ->
            if (displayCases) {
                rowsInGrp.forEachIndexed { localIdx, (origIdx, row) ->
                    if (displayedCaseCount < caseCap) {
                        displayedCaseCount++
                        val dims = linkedMapOf<String, String>()
                        if (groupVars.isNotEmpty()) dims["Group"] = gLabel
                        dims["Row"] = if (showCaseNumbers) "${origIdx + 1}" else "${localIdx + 1}"
                        val metrics = linkedMapOf<String, String>()
                        vars.forEachIndexed { vIdx, v ->
                            val raw = row[v.name]
                            metrics[varMetricHeaders[vIdx]] = if (v.isMissingValue(raw) || raw.isNullOrBlank()) "."
                            else v.formatValue(raw, options.outputValDisplay != OutputValueDisplayMode.VALUES)
                        }
                        detailRecs.add(PivotRecord(dimensions = dims, metrics = metrics))
                    }
                }
            }
            // Group summary statistics rows
            if (groupVars.isNotEmpty()) {
                effStats.forEach { st ->
                    val dims = linkedMapOf("Group" to gLabel, "Row" to st.label)
                    val metrics = linkedMapOf<String, String>()
                    vars.forEachIndexed { vIdx, v ->
                        metrics[varMetricHeaders[vIdx]] = computeStatString(v, rowsInGrp, st)
                    }
                    detailRecs.add(PivotRecord(dimensions = dims, metrics = metrics, isTotalRow = st == effStats.first()))
                }
            }
        }

        // Grand Total statistics rows
        effStats.forEach { st ->
            val dims = linkedMapOf<String, String>()
            if (groupVars.isNotEmpty()) dims["Group"] = "Total"
            dims["Row"] = st.label
            val metrics = linkedMapOf<String, String>()
            vars.forEachIndexed { vIdx, v ->
                metrics[varMetricHeaders[vIdx]] = computeStatString(v, validCases, st)
            }
            detailRecs.add(PivotRecord(dimensions = dims, metrics = metrics, isTotalRow = true))
        }

        val rowDims = if (groupVars.isNotEmpty()) listOf("Group", "Row") else listOf("Row")
        val subText = buildString {
            if (displayCases && validCases.size > caseCap) {
                append("Individual case display limited to first $caseCap of ${validCases.size} cases; summary statistics use all ${validCases.size} cases.")
            } else if (!displayCases) {
                append("Individual case listing suppressed; summary statistics only (N = ${validCases.size}).")
            } else {
                append("Showing all ${validCases.size} valid cases.")
            }
        }

        nodes.add(
            OutputNode.PivotTableNode(
                label = "Case Summaries",
                title = "Case Summaries",
                subtitle = subText,
                allDimensions = rowDims,
                rowDimensions = rowDims,
                colDimensions = emptyList(),
                metricColumns = varMetricHeaders,
                records = detailRecs,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Case Summaries", nodes = nodes)
    }

    // =========================================================================
    // 2. ANALYZE > SCALE > MULTIDIMENSIONAL SCALING (ALSCAL) (Ch 19)
    // =========================================================================
    fun runMdsAlscal(
        dataset: Dataset,
        varNames: List<String>,
        distanceMode: MdsDistanceMode = MdsDistanceMode.CREATE_FROM_DATA,
        shape: MdsShape = MdsShape.SQUARE_SYMMETRIC,
        level: MdsLevel = MdsLevel.ORDINAL,
        conditionality: MdsConditionality = MdsConditionality.MATRIX,
        createMeasure: MdsCreateMeasure = MdsCreateMeasure.EUCLIDEAN,
        transformValues: MdsTransformValues = MdsTransformValues.NONE,
        createBetweenVariables: Boolean = true,
        minkP: Double = 2.0,
        minDimensions: Int = 2,
        maxDimensions: Int = 2,
        sStressConvergence: Double = 0.001,
        minSStress: Double = 0.005,
        maxIterations: Int = 30,
        includeGroupPlot: Boolean = true,
        includeDataMatrix: Boolean = false,
        includeModelSummary: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.distinct().mapNotNull { dataset.getVariable(it) }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Multidimensional Scaling (ALSCAL)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val dMin = minDimensions.coerceIn(1, 3)
        val dMax = maxDimensions.coerceIn(dMin, 3)
        val activeWithIdx = dataset.activeCasesWithIndices()

        if (vars.size < 2 && distanceMode == MdsDistanceMode.DATA_ARE_DISTANCES) {
            nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "Distance matrix input requires at least 3 square columns."))
            return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
        }
        if (vars.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "Select variables for Multidimensional Scaling."))
            return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
        }

        // Build stimulus labels and square symmetric dissimilarity matrix delta[nStim x nStim]
        val stimLabels: List<String>
        val delta: DoubleArray
        val nStim: Int

        if (distanceMode == MdsDistanceMode.DATA_ARE_DISTANCES) {
            nStim = vars.size
            if (nStim < 3 || activeWithIdx.size < nStim) {
                nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "For 'Data are distances', select K >= 3 variables and ensure at least K valid matrix rows."))
                return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
            }
            stimLabels = vars.map { it.name }
            val rawMat = DoubleArray(nStim * nStim)
            for (i in 0 until nStim) {
                val (_, row) = activeWithIdx[i]
                for (j in 0 until nStim) {
                    val v = toLocalizedDoubleOrNull(row[vars[j].name])
                    rawMat[i * nStim + j] = if (v == null || v.isNaN()) 0.0 else abs(v)
                }
            }
            delta = DoubleArray(nStim * nStim)
            for (i in 0 until nStim) {
                for (j in i + 1 until nStim) {
                    val dVal = if (shape == MdsShape.SQUARE_SYMMETRIC) {
                        val a = rawMat[i * nStim + j]
                        val b = rawMat[j * nStim + i]
                        if (a > 0.0 && b > 0.0) 0.5 * (a + b) else max(a, b)
                    } else {
                        0.5 * (rawMat[i * nStim + j] + rawMat[j * nStim + i])
                    }
                    delta[i * nStim + j] = dVal
                    delta[j * nStim + i] = dVal
                }
            }
            Arrays.fill(rawMat, 0.0)
        } else {
            val cols = vars.map { dataset.getNumericColumn(it.name) }
            val validRows = PrimitiveIntBuffer(activeWithIdx.size.coerceAtLeast(16))
            for ((idxPos, pair) in activeWithIdx.withIndex()) {
                EngineCancellation.checkInterrupt(idxPos)
                val rIdx = pair.first
                if (cols.all { !it[rIdx].isNaN() }) validRows.add(rIdx)
            }
            val validArr = validRows.toIntArray()
            if (validArr.size < 3) {
                nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "Need at least 3 complete cases to compute distances."))
                return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
            }

            if (createBetweenVariables) {
                if (vars.size < 3) {
                    nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "Select at least 3 variables when scaling between variables."))
                    return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
                }
                nStim = vars.size
                stimLabels = vars.map { it.name }
                val nRows = validArr.size
                val vecs = Array(nStim) { j ->
                    DoubleArray(nRows) { rPos -> cols[j][validArr[rPos]] }
                }
                transformVectorsInPlace(vecs, transformValues)
                delta = DoubleArray(nStim * nStim)
                for (i in 0 until nStim) {
                    EngineCancellation.checkInterrupt(i)
                    for (j in i + 1 until nStim) {
                        val d = computeMdsDistance(vecs[i], vecs[j], createMeasure, minkP)
                        delta[i * nStim + j] = d
                        delta[j * nStim + i] = d
                    }
                }
                vecs.forEach { Arrays.fill(it, 0.0) }
            } else {
                // Between cases (capped at 80 cases for fast responsive matrix ops)
                val maxCasesCap = 80
                nStim = min(validArr.size, maxCasesCap)
                if (nStim < 3) {
                    nodes.add(OutputNode.TextNode(title = "ALSCAL Error", body = "Need at least 3 valid cases."))
                    return OutputSection(title = "Multidimensional Scaling", nodes = nodes)
                }
                stimLabels = (0 until nStim).map { "Case ${validArr[it] + 1}" }
                val p = vars.size
                val vecs = Array(nStim) { i ->
                    DoubleArray(p) { j -> cols[j][validArr[i]] }
                }
                if (transformValues != MdsTransformValues.NONE) {
                    // Transform across cases per variable first
                    for (j in 0 until p) {
                        val colVec = DoubleArray(nStim) { i -> vecs[i][j] }
                        transformSingleArrayInPlace(colVec, transformValues)
                        for (i in 0 until nStim) vecs[i][j] = colVec[i]
                    }
                }
                delta = DoubleArray(nStim * nStim)
                for (i in 0 until nStim) {
                    EngineCancellation.checkInterrupt(i)
                    for (j in i + 1 until nStim) {
                        val d = computeMdsDistance(vecs[i], vecs[j], createMeasure, minkP)
                        delta[i * nStim + j] = d
                        delta[j * nStim + i] = d
                    }
                }
                vecs.forEach { Arrays.fill(it, 0.0) }
            }
        }

        if (includeModelSummary) {
            val summaryRecs = listOf(
                PivotRecord(mapOf("Option" to "Data Format"), mapOf("Setting" to distanceMode.label)),
                PivotRecord(mapOf("Option" to "Stimuli Count"), mapOf("Setting" to "$nStim")),
                PivotRecord(mapOf("Option" to "Measurement Level"), mapOf("Setting" to level.label)),
                PivotRecord(mapOf("Option" to "Conditionality"), mapOf("Setting" to conditionality.label)),
                PivotRecord(mapOf("Option" to "Scaling Model"), mapOf("Setting" to "Euclidean distance (${dMin}D to ${dMax}D)")),
                PivotRecord(mapOf("Option" to "Convergence Criteria"), mapOf("Setting" to "S-stress=$sStressConvergence, Min=$minSStress, MaxIter=$maxIterations"))
            )
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Model and Options Summary",
                    title = "ALSCAL Model and Options Summary",
                    allDimensions = listOf("Option"),
                    rowDimensions = listOf("Option"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Setting"),
                    records = summaryRecs,
                    tableLookStyle = look
                )
            )
        }

        if (includeDataMatrix && nStim <= 25) {
            val matRecs = (0 until nStim).map { i ->
                val m = linkedMapOf<String, String>()
                for (j in 0 until nStim) m[stimLabels[j]] = fmt3(delta[i * nStim + j])
                PivotRecord(mapOf("Stimulus" to stimLabels[i]), m)
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Input Proximity Matrix",
                    title = "Input Proximity / Distance Matrix",
                    allDimensions = listOf("Stimulus"),
                    rowDimensions = listOf("Stimulus"),
                    colDimensions = emptyList(),
                    metricColumns = stimLabels,
                    records = matRecs,
                    tableLookStyle = look
                )
            )
        }

        // Classical Torgerson MDS starting eigenvectors B = -0.5 * J * D^2 * J
        val dSq = DoubleArray(nStim * nStim) { idx -> delta[idx] * delta[idx] }
        val rowMeans = DoubleArray(nStim)
        var grandMean = 0.0
        for (i in 0 until nStim) {
            var s = 0.0
            for (j in 0 until nStim) s += dSq[i * nStim + j]
            rowMeans[i] = s / nStim
            grandMean += s
        }
        grandMean /= (nStim * nStim)
        val bMat = DoubleArray(nStim * nStim)
        for (i in 0 until nStim) {
            for (j in i until nStim) {
                val b = -0.5 * (dSq[i * nStim + j] - rowMeans[i] - rowMeans[j] + grandMean)
                bMat[i * nStim + j] = b
                bMat[j * nStim + i] = b
            }
        }
        val (eigVals, eigVecs) = ProbabilityDistributions.jacobiEigenSymmetric(bMat, nStim)

        // Pair ordering for disparity fitting (i < j)
        val pairCount = nStim * (nStim - 1) / 2
        val pairI = IntArray(pairCount)
        val pairJ = IntArray(pairCount)
        val pairDelta = DoubleArray(pairCount)
        run {
            var pIdx = 0
            for (i in 0 until nStim) {
                for (j in i + 1 until nStim) {
                    pairI[pIdx] = i
                    pairJ[pIdx] = j
                    pairDelta[pIdx] = delta[i * nStim + j]
                    pIdx++
                }
            }
        }
        val deltaOrder = Array(pairCount) { it }
        Arrays.sort(deltaOrder) { a, b -> pairDelta[a].compareTo(pairDelta[b]) }

        // Evaluate each dimension from dMax down to dMin
        for (dim in dMax downTo dMin) {
            EngineCancellation.checkNow()
            val coords = Array(nStim) { i ->
                DoubleArray(dim) { d ->
                    val ev = max(1e-6, eigVals.getOrElse(d) { 0.01 })
                    eigVecs[i * nStim + d] * sqrt(ev)
                }
            }
            // Center and normalize initial config RMS to ~1.0
            centerAndNormalizeCoords(coords, nStim, dim)

            val iterRecs = mutableListOf<PivotRecord>()
            val fittedD = DoubleArray(pairCount)
            val disparities = DoubleArray(pairCount) { pairDelta[it] }
            var prevSStress = computeYoungSStress(pairDelta, coords, pairI, pairJ)
            var finalStress1 = 0.0
            var finalRsq = 0.0
            var actualIter = 0

            val limitIter = maxIterations.coerceIn(5, 100)
            for (iter in 1..limitIter) {
                EngineCancellation.checkInterrupt(iter)
                actualIter = iter
                // Compute current Euclidean distances d_ij
                for (pIdx in 0 until pairCount) {
                    val i = pairI[pIdx]; val j = pairJ[pIdx]
                    var sq = 0.0
                    for (d in 0 until dim) { val diff = coords[i][d] - coords[j][d]; sq += diff * diff }
                    fittedD[pIdx] = sqrt(sq).coerceAtLeast(1e-8)
                }
                // Fit disparities d_hat according to Measurement Level
                when (level) {
                    MdsLevel.ORDINAL -> fitIsotonicDisparities(fittedD, deltaOrder, disparities)
                    MdsLevel.INTERVAL -> fitLinearDisparities(pairDelta, fittedD, disparities)
                    MdsLevel.RATIO -> fitRatioDisparities(pairDelta, fittedD, disparities)
                }

                // One SMACOF Guttman majorization update X_next = (1/n) * B(X) * X
                val nextCoords = Array(nStim) { DoubleArray(dim) }
                val bRowSum = DoubleArray(nStim)
                for (pIdx in 0 until pairCount) {
                    val i = pairI[pIdx]; val j = pairJ[pIdx]
                    val dVal = fittedD[pIdx]
                    val w = if (dVal > 1e-8) disparities[pIdx] / dVal else 0.0
                    bRowSum[i] += w
                    bRowSum[j] += w
                    for (d in 0 until dim) {
                        val diff = coords[i][d] - coords[j][d]
                        nextCoords[i][d] -= w * diff
                        nextCoords[j][d] -= w * (-diff)
                    }
                }
                // Wait: in Guttman transform B_ii = sum_{j!=i} w_ij, B_ij = -w_ij => (B * X)_i = sum_{j!=i} w_ij * (X_i - X_j)!
                // Zero out and accumulate cleanly:
                for (i in 0 until nStim) Arrays.fill(nextCoords[i], 0.0)
                for (pIdx in 0 until pairCount) {
                    val i = pairI[pIdx]; val j = pairJ[pIdx]
                    val dVal = fittedD[pIdx]
                    val w = if (dVal > 1e-8) disparities[pIdx] / dVal else 0.0
                    for (d in 0 until dim) {
                        val contrib = w * (coords[i][d] - coords[j][d])
                        nextCoords[i][d] += contrib
                        nextCoords[j][d] -= contrib
                    }
                }
                for (i in 0 until nStim) {
                    for (d in 0 until dim) coords[i][d] = nextCoords[i][d] / nStim
                }
                centerAndNormalizeCoords(coords, nStim, dim)

                val sStress = computeYoungSStress(disparities, coords, pairI, pairJ)
                val improvement = prevSStress - sStress
                iterRecs.add(
                    PivotRecord(
                        dimensions = mapOf("Iteration" to "$iter"),
                        metrics = mapOf(
                            "S-stress" to fmt5(sStress),
                            "Improvement" to if (iter == 1) "." else fmt5(improvement)
                        )
                    )
                )
                prevSStress = sStress
                if (sStress <= minSStress || (iter > 1 && abs(improvement) <= sStressConvergence)) {
                    break
                }
            }

            // Final Stress-1 (Kruskal) and RSQ
            for (pIdx in 0 until pairCount) {
                val i = pairI[pIdx]; val j = pairJ[pIdx]
                var sq = 0.0
                for (d in 0 until dim) { val diff = coords[i][d] - coords[j][d]; sq += diff * diff }
                fittedD[pIdx] = sqrt(sq).coerceAtLeast(1e-8)
            }
            when (level) {
                MdsLevel.ORDINAL -> fitIsotonicDisparities(fittedD, deltaOrder, disparities)
                MdsLevel.INTERVAL -> fitLinearDisparities(pairDelta, fittedD, disparities)
                MdsLevel.RATIO -> fitRatioDisparities(pairDelta, fittedD, disparities)
            }
            var numK = 0.0; var denK = 0.0
            for (pIdx in 0 until pairCount) {
                val e = disparities[pIdx] - fittedD[pIdx]
                numK += e * e
                denK += disparities[pIdx] * disparities[pIdx]
            }
            finalStress1 = sqrt(numK / denK.coerceAtLeast(1e-12))
            finalRsq = computeSquaredCorr(disparities, fittedD)

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Iteration History (${dim}D)",
                    title = "Iteration History for ${dim}-Dimensional Solution",
                    subtitle = "Converged after $actualIter iterations",
                    allDimensions = listOf("Iteration"),
                    rowDimensions = listOf("Iteration"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("S-stress", "Improvement"),
                    records = iterRecs,
                    tableLookStyle = look
                )
            )

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Stress and Fit Measures (${dim}D)",
                    title = "Stress and Fit Measures (${dim}-Dimensional Solution)",
                    allDimensions = listOf("Measure"),
                    rowDimensions = listOf("Measure"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value"),
                    records = listOf(
                        PivotRecord(mapOf("Measure" to "Young's S-stress (Formula 1)"), mapOf("Value" to fmt5(prevSStress))),
                        PivotRecord(mapOf("Measure" to "Kruskal's Stress (Formula 1)"), mapOf("Value" to fmt5(finalStress1))),
                        PivotRecord(mapOf("Measure" to "RSQ (Squared Correlation)"), mapOf("Value" to fmt5(finalRsq)))
                    ),
                    tableLookStyle = look,
                    footnote = "Stress < .10 indicates good fit; RSQ >= .90 indicates high proportion of variance explained."
                )
            )

            val dimCols = (1..dim).map { "Dimension $it" }
            val coordRecs = (0 until nStim).map { i ->
                val met = linkedMapOf<String, String>()
                for (d in 0 until dim) met["Dimension ${d + 1}"] = fmt4(coords[i][d])
                PivotRecord(mapOf("Stimulus" to stimLabels[i]), met)
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Stimulus Coordinates (${dim}D)",
                    title = "Configuration Derived in $dim Dimensions — Stimulus Coordinates",
                    allDimensions = listOf("Stimulus"),
                    rowDimensions = listOf("Stimulus"),
                    colDimensions = emptyList(),
                    metricColumns = dimCols,
                    records = coordRecs,
                    tableLookStyle = look
                )
            )

            if (includeGroupPlot && dim >= 2) {
                val pts = (0 until nStim).map { i ->
                    ScatterPoint(x = coords[i][0], y = coords[i][1], group = stimLabels[i])
                }
                nodes.add(
                    OutputNode.ChartNode(
                        label = "Derived Stimulus Configuration (${dim}D)",
                        chartSpec = ChartSpec(
                            chartType = ChartType.SCATTER,
                            title = "Derived Stimulus Configuration (Euclidean distance model)",
                            subtitle = "Stress = ${fmt4(finalStress1)} | RSQ = ${fmt4(finalRsq)}",
                            xAxisLabel = "Dimension 1",
                            yAxisLabel = "Dimension 2",
                            scatterPoints = pts,
                            sampleCount = nStim
                        )
                    )
                )
            }
            coords.forEach { Arrays.fill(it, 0.0) }
        }

        Arrays.fill(dSq, 0.0); Arrays.fill(bMat, 0.0); Arrays.fill(delta, 0.0)
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Multidimensional Scaling (ALSCAL)", nodes = nodes)
    }

    private fun transformVectorsInPlace(vecs: Array<DoubleArray>, mode: MdsTransformValues) {
        if (mode == MdsTransformValues.NONE) return
        for (v in vecs) transformSingleArrayInPlace(v, mode)
    }

    private fun transformSingleArrayInPlace(arr: DoubleArray, mode: MdsTransformValues) {
        val n = arr.size
        if (n < 2 || mode == MdsTransformValues.NONE) return
        when (mode) {
            MdsTransformValues.Z_SCORES -> {
                val mean = arr.average()
                var ss = 0.0
                for (x in arr) ss += (x - mean) * (x - mean)
                val sd = sqrt(ss / (n - 1)).coerceAtLeast(1e-12)
                for (i in 0 until n) arr[i] = (arr[i] - mean) / sd
            }
            MdsTransformValues.RANGE_0_TO_1 -> {
                val mn = arr.min(); val mx = arr.max()
                val rng = (mx - mn).coerceAtLeast(1e-12)
                for (i in 0 until n) arr[i] = (arr[i] - mn) / rng
            }
            MdsTransformValues.RANGE_MINUS1_TO_1 -> {
                val mn = arr.min(); val mx = arr.max()
                val rng = (mx - mn).coerceAtLeast(1e-12)
                for (i in 0 until n) arr[i] = -1.0 + 2.0 * (arr[i] - mn) / rng
            }
            MdsTransformValues.NONE -> {}
        }
    }

    private fun computeMdsDistance(a: DoubleArray, b: DoubleArray, measure: MdsCreateMeasure, p: Double): Double {
        val n = a.size
        return when (measure) {
            MdsCreateMeasure.EUCLIDEAN -> {
                var s = 0.0
                for (i in 0 until n) { val d = a[i] - b[i]; s += d * d }
                sqrt(s)
            }
            MdsCreateMeasure.SQUARED_EUCLIDEAN -> {
                var s = 0.0
                for (i in 0 until n) { val d = a[i] - b[i]; s += d * d }
                s
            }
            MdsCreateMeasure.BLOCK -> {
                var s = 0.0
                for (i in 0 until n) s += abs(a[i] - b[i])
                s
            }
            MdsCreateMeasure.CHEBYSHEV -> {
                var mx = 0.0
                for (i in 0 until n) { val d = abs(a[i] - b[i]); if (d > mx) mx = d }
                mx
            }
            MdsCreateMeasure.MINKOWSKI -> {
                val expP = p.coerceIn(1.0, 10.0)
                var s = 0.0
                for (i in 0 until n) s += abs(a[i] - b[i]).pow(expP)
                s.pow(1.0 / expP)
            }
        }
    }

    private fun centerAndNormalizeCoords(coords: Array<DoubleArray>, n: Int, dim: Int) {
        for (d in 0 until dim) {
            var s = 0.0
            for (i in 0 until n) s += coords[i][d]
            val m = s / n
            for (i in 0 until n) coords[i][d] -= m
        }
        var ss = 0.0
        for (i in 0 until n) for (d in 0 until dim) ss += coords[i][d] * coords[i][d]
        val scale = sqrt(ss / n.coerceAtLeast(1)).coerceAtLeast(1e-9)
        for (i in 0 until n) for (d in 0 until dim) coords[i][d] /= scale
    }

    private fun computeYoungSStress(
        target: DoubleArray,
        coords: Array<DoubleArray>,
        pairI: IntArray,
        pairJ: IntArray
    ): Double {
        val dim = coords[0].size
        var num = 0.0; var den = 0.0
        for (pIdx in pairI.indices) {
            val i = pairI[pIdx]; val j = pairJ[pIdx]
            var sq = 0.0
            for (d in 0 until dim) { val diff = coords[i][d] - coords[j][d]; sq += diff * diff }
            val dHatSq = target[pIdx] * target[pIdx]
            val err = dHatSq - sq
            num += err * err
            den += dHatSq * dHatSq
        }
        return sqrt(num / den.coerceAtLeast(1e-12))
    }

    // Pool-Adjacent-Violators Algorithm (PAVA) isotonic regression preserving rank order of delta
    private fun fitIsotonicDisparities(fittedD: DoubleArray, order: Array<Int>, outDisparities: DoubleArray) {
        val m = order.size
        val blocksVal = DoubleArray(m)
        val blocksCount = IntArray(m)
        var bCount = 0
        for (k in 0 until m) {
            blocksVal[bCount] = fittedD[order[k]]
            blocksCount[bCount] = 1
            bCount++
            while (bCount >= 2 && blocksVal[bCount - 2] > blocksVal[bCount - 1]) {
                val totC = blocksCount[bCount - 2] + blocksCount[bCount - 1]
                val avg = (blocksVal[bCount - 2] * blocksCount[bCount - 2] + blocksVal[bCount - 1] * blocksCount[bCount - 1]) / totC
                blocksVal[bCount - 2] = avg
                blocksCount[bCount - 2] = totC
                bCount--
            }
        }
        var pos = 0
        for (b in 0 until bCount) {
            val v = blocksVal[b].coerceAtLeast(1e-6)
            repeat(blocksCount[b]) {
                outDisparities[order[pos++]] = v
            }
        }
    }

    private fun fitLinearDisparities(delta: DoubleArray, fittedD: DoubleArray, out: DoubleArray) {
        val mx = delta.average(); val my = fittedD.average()
        var sxx = 0.0; var sxy = 0.0
        for (i in delta.indices) {
            val dx = delta[i] - mx
            sxx += dx * dx
            sxy += dx * (fittedD[i] - my)
        }
        val slope = if (sxx > 1e-12) (sxy / sxx).coerceAtLeast(1e-6) else 1.0
        val intercept = my - slope * mx
        for (i in delta.indices) out[i] = (intercept + slope * delta[i]).coerceAtLeast(1e-6)
    }

    private fun fitRatioDisparities(delta: DoubleArray, fittedD: DoubleArray, out: DoubleArray) {
        var sxx = 0.0; var sxy = 0.0
        for (i in delta.indices) {
            sxx += delta[i] * delta[i]
            sxy += delta[i] * fittedD[i]
        }
        val slope = if (sxx > 1e-12) (sxy / sxx).coerceAtLeast(1e-6) else 1.0
        for (i in delta.indices) out[i] = (slope * delta[i]).coerceAtLeast(1e-6)
    }

    private fun computeSquaredCorr(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var num = 0.0; var sa = 0.0; var sb = 0.0
        for (i in a.indices) {
            val da = a[i] - ma; val db = b[i] - mb
            num += da * db; sa += da * da; sb += db * db
        }
        val den = sa * sb
        return if (den > 1e-12) ((num * num) / den).coerceIn(0.0, 1.0) else 0.0
    }

    private fun fmt1(v: Double) = formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = formatCleanDecimal(v, 3)
    private fun fmt4(v: Double) = formatCleanDecimal(v, 4)
    private fun fmt5(v: Double) = formatCleanDecimal(v, 5)
}
