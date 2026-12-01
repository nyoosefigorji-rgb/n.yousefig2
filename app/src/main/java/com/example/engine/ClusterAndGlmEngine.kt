package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.VariableDef
import com.example.model.VariableType
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class TwoStepDistance(val label: String) {
    LOG_LIKELIHOOD("Log-likelihood"),
    EUCLIDEAN("Euclidean")
}

enum class TwoStepCriterion(val label: String) {
    BIC("Schwarz's Bayesian Criterion (BIC)"),
    AIC("Akaike's Information Criterion (AIC)")
}

data class ProcedureWithDatasetResult(
    val section: OutputSection,
    val updatedDataset: Dataset? = null
)

object ClusterAndGlmEngine {

    private fun ciPercentLabel(confidenceLevel: Double, suffix: String): String {
        val pct = confidenceLevel * 100.0
        val pctStr = if (abs(pct - pct.toInt()) < 1e-6) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
        return "$pctStr CI $suffix"
    }

    // -------------------------------------------------------------------------
    // 1. K-MEANS CLUSTER ANALYSIS
    // -------------------------------------------------------------------------
    fun runKMeansCluster(
        dataset: Dataset,
        varNames: List<String>,
        numClusters: Int,
        maxIterations: Int = 30,
        showAnova: Boolean = true,
        showCaseMembership: Boolean = false,
        saveClusterVar: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val activeWithIdx = dataset.activeCasesWithIndices()
        val k = numClusters.coerceIn(2, 15)
        val p = vars.size
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Quick Cluster (K-Means)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        if (p == 0 || activeWithIdx.size < k) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select at least 1 numeric variable and ensure valid cases >= $k."))
            return ProcedureWithDatasetResult(OutputSection(title = "K-Means Cluster", nodes = nodes))
        }
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeWithIdx.size, p + 2, 18.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "K-Means Memory Guard",
                    body = "Dataset size (${activeWithIdx.size} cases x $p variables) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Reduce active cases or variables."
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "K-Means Cluster", nodes = nodes))
        }

        val validIndices = ArrayList<Int>(activeWithIdx.size)
        val rows = ArrayList<DoubleArray>(activeWithIdx.size)
        val tmp = DoubleArray(p)
        try {
            var rPos = 0
            for ((origIdx, row) in activeWithIdx) {
                EngineCancellation.checkInterrupt(rPos++)
                var ok = true
                for (j in 0 until p) {
                    val raw = row[vars[j].name]
                    if (vars[j].isMissingValue(raw)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(raw)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) {
                    validIndices.add(origIdx)
                    rows.add(tmp.copyOf())
                }
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }

        val n = rows.size
        if (n < k) {
            rows.forEach { Arrays.fill(it, 0.0) }
            nodes.add(OutputNode.TextNode(title = "Error", body = "Only $n complete cases available for $k clusters."))
            return ProcedureWithDatasetResult(OutputSection(title = "K-Means Cluster", nodes = nodes))
        }

        // Deterministic SPSS-style K-Means++ / farthest-first initial centers
        val initCenters = Array(k) { DoubleArray(p) }
        val centers = Array(k) { DoubleArray(p) }
        val assign = IntArray(n)
        val dists = DoubleArray(n)
        val minDistToCenter = DoubleArray(n) { Double.POSITIVE_INFINITY }

        var resultDataset: Dataset? = null
        try {
            System.arraycopy(rows[0], 0, initCenters[0], 0, p)
            for (c in 1 until k) {
                var farthestIdx = 0
                var maxD = -1.0
                for (i in 0 until n) {
                    val d = sqDist(rows[i], initCenters[c - 1], p)
                    if (d < minDistToCenter[i]) minDistToCenter[i] = d
                    if (minDistToCenter[i] > maxD) {
                        maxD = minDistToCenter[i]; farthestIdx = i
                    }
                }
                System.arraycopy(rows[farthestIdx], 0, initCenters[c], 0, p)
            }
            for (c in 0 until k) System.arraycopy(initCenters[c], 0, centers[c], 0, p)

            val counts = IntArray(k)
            val sums = Array(k) { DoubleArray(p) }
            val iterRecs = mutableListOf<PivotRecord>()

            for (iter in 1..maxIterations.coerceIn(5, 100)) {
                EngineCancellation.checkNow()
                Arrays.fill(counts, 0)
                for (c in 0 until k) Arrays.fill(sums[c], 0.0)
                var changed = 0

                for (i in 0 until n) {
                    EngineCancellation.checkInterrupt(i)
                    var bestC = 0
                    var bestD = Double.POSITIVE_INFINITY
                    for (c in 0 until k) {
                        val d = sqDist(rows[i], centers[c], p)
                        if (d < bestD) { bestD = d; bestC = c }
                    }
                    if (iter == 1 || assign[i] != bestC) changed++
                    assign[i] = bestC
                    dists[i] = sqrt(bestD)
                    counts[bestC]++
                    for (j in 0 until p) sums[bestC][j] += rows[i][j]
                }

                var maxShift = 0.0
                for (c in 0 until k) {
                    if (counts[c] > 0) {
                        var shiftSq = 0.0
                        for (j in 0 until p) {
                            val nextCoord = sums[c][j] / counts[c]
                            shiftSq += (nextCoord - centers[c][j]).pow(2)
                            centers[c][j] = nextCoord
                        }
                        maxShift = max(maxShift, sqrt(shiftSq))
                    }
                }
                iterRecs.add(PivotRecord(mapOf("Iteration" to "$iter"), mapOf("Max Center Change" to fmt3(maxShift), "Reassigned" to "$changed")))
                if (maxShift < 1e-5 && changed == 0) break
            }

            // Initial & Final Cluster Centers
            val initRecs = (0 until p).map { j ->
                val m = linkedMapOf<String, String>()
                for (c in 0 until k) m["Cluster ${c + 1}"] = fmt2(initCenters[c][j])
                PivotRecord(mapOf("Variable" to vars[j].displayHeader(options.outputVarDisplay)), m)
            }
            val finalRecs = (0 until p).map { j ->
                val m = linkedMapOf<String, String>()
                for (c in 0 until k) m["Cluster ${c + 1}"] = fmt2(centers[c][j])
                PivotRecord(mapOf("Variable" to vars[j].displayHeader(options.outputVarDisplay)), m)
            }
            val cCols = (1..k).map { "Cluster $it" }
            nodes.add(OutputNode.PivotTableNode(label = "Initial Cluster Centers", title = "Initial Cluster Centers", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = cCols, records = initRecs, tableLookStyle = look))
            nodes.add(OutputNode.PivotTableNode(label = "Iteration History", title = "Iteration History", allDimensions = listOf("Iteration"), rowDimensions = listOf("Iteration"), colDimensions = emptyList(), metricColumns = listOf("Max Center Change", "Reassigned"), records = iterRecs, tableLookStyle = look))
            nodes.add(OutputNode.PivotTableNode(label = "Final Cluster Centers", title = "Final Cluster Centers", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = cCols, records = finalRecs, tableLookStyle = look))

            if (showAnova) {
                val anovaRecs = (0 until p).map { j ->
                    var gSum = 0.0
                    for (i in 0 until n) gSum += rows[i][j]
                    val gMean = gSum / n
                    var ssBetween = 0.0; var ssError = 0.0
                    for (c in 0 until k) if (counts[c] > 0) ssBetween += counts[c] * (centers[c][j] - gMean).pow(2)
                    for (i in 0 until n) ssError += (rows[i][j] - centers[assign[i]][j]).pow(2)
                    val df1 = k - 1; val df2 = (n - k).coerceAtLeast(1)
                    val ms1 = ssBetween / df1; val ms2 = ssError / df2
                    val f = if (ms2 > 1e-12) ms1 / ms2 else 0.0
                    val pSig = ProbabilityDistributions.pValueF(f, df1.toDouble(), df2.toDouble())
                    PivotRecord(
                        dimensions = mapOf("Variable" to vars[j].displayHeader(options.outputVarDisplay)),
                        metrics = mapOf("Cluster MS" to fmt3(ms1), "df1" to "$df1", "Error MS" to fmt3(ms2), "df2" to "$df2", "F" to fmt3(f), "Sig." to ProbabilityDistributions.formatSig(pSig))
                    )
                }
                nodes.add(OutputNode.PivotTableNode(label = "ANOVA", title = "ANOVA", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = listOf("Cluster MS", "df1", "Error MS", "df2", "F", "Sig."), records = anovaRecs, tableLookStyle = look))
            }

            // Number of Cases in Each Cluster
            val countRecs = (0 until k).map { c ->
                PivotRecord(mapOf("Cluster" to "Cluster ${c + 1}"), mapOf("N" to counts[c].toString(), "Percent" to fmt1(counts[c] * 100.0 / n) + "%"))
            } + PivotRecord(mapOf("Cluster" to "Valid Total"), mapOf("N" to "$n", "Percent" to "100.0%"), isTotalRow = true)
            nodes.add(OutputNode.PivotTableNode(label = "Number of Cases in each Cluster", title = "Number of Cases in each Cluster", allDimensions = listOf("Cluster"), rowDimensions = listOf("Cluster"), colDimensions = emptyList(), metricColumns = listOf("N", "Percent"), records = countRecs, tableLookStyle = look))

            if (showCaseMembership) {
                val cap = min(n, 300)
                val memRecs = (0 until cap).map { i ->
                    PivotRecord(
                        dimensions = mapOf("Case" to "${validIndices[i] + 1}"),
                        metrics = mapOf("Cluster" to "${assign[i] + 1}", "Distance" to fmt3(dists[i]))
                    )
                }
                nodes.add(OutputNode.PivotTableNode(label = "Cluster Membership", title = "Cluster Membership (First $cap Valid Cases)", allDimensions = listOf("Case"), rowDimensions = listOf("Case"), colDimensions = emptyList(), metricColumns = listOf("Cluster", "Distance"), records = memRecs, tableLookStyle = look))
            }

            if (saveClusterVar) {
                val clusterByCase = IntArray(dataset.cases.size) { -1 }
                val distByCase = DoubleArray(dataset.cases.size) { Double.NaN }
                for (i in validIndices.indices) {
                    clusterByCase[validIndices[i]] = assign[i] + 1
                    distByCase[validIndices[i]] = dists[i]
                }
                val clVar = VariableDef("QCL_1", VariableType.NUMERIC, 4, 0, "Cluster Number of Case (K=$k)", measure = MeasurementLevel.NOMINAL)
                val dsVar = VariableDef("QCL_2", VariableType.NUMERIC, 8, 3, "Distance from Cluster Center", measure = MeasurementLevel.SCALE)
                val nextVars = dataset.variables.filterNot { it.name == "QCL_1" || it.name == "QCL_2" } + clVar + dsVar
                var nextCases = CompactRowMap.updateColumnAcrossCases(dataset.cases, nextVars.map { it.name }, "QCL_1") { rIdx, _ ->
                    if (clusterByCase[rIdx] > 0) clusterByCase[rIdx].toString() else ""
                }
                nextCases = CompactRowMap.updateColumnAcrossCases(nextCases, nextVars.map { it.name }, "QCL_2") { rIdx, _ ->
                    if (!distByCase[rIdx].isNaN()) fmt3(distByCase[rIdx]) else ""
                }
                resultDataset = dataset.copy(variables = nextVars, cases = nextCases)
            }
        } finally {
            rows.forEach { Arrays.fill(it, 0.0) }
            initCenters.forEach { Arrays.fill(it, 0.0) }
            centers.forEach { Arrays.fill(it, 0.0) }
            Arrays.fill(dists, 0.0); Arrays.fill(minDistToCenter, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }

        return ProcedureWithDatasetResult(OutputSection(title = "K-Means Cluster", nodes = nodes), resultDataset)
    }

    // -------------------------------------------------------------------------
    // 2. TWOSTEP CLUSTER ANALYSIS (Auto BIC/AIC + Silhouette + Importance)
    // -------------------------------------------------------------------------
    fun runTwoStepCluster(
        dataset: Dataset,
        continuousVars: List<String>,
        categoricalVars: List<String>,
        distance: TwoStepDistance,
        criterion: TwoStepCriterion,
        autoClusters: Boolean,
        maxClusters: Int,
        fixedClusters: Int,
        saveClusterVar: Boolean,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val contDefs = continuousVars.mapNotNull { dataset.getVariable(it) }
        val catDefs = if (distance == TwoStepDistance.LOG_LIKELIHOOD) categoricalVars.mapNotNull { dataset.getVariable(it) } else emptyList()
        val activeWithIdx = dataset.activeCasesWithIndices()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "TwoStep Cluster"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        if (contDefs.isEmpty() && catDefs.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select at least 1 continuous or categorical clustering variable."))
            return ProcedureWithDatasetResult(OutputSection(title = "TwoStep Cluster", nodes = nodes))
        }

        // Collect complete cases and encode standardized continuous + one-hot scaled categorical features
        val contCount = contDefs.size
        val catMaps = catDefs.map { v ->
            val uniq = activeWithIdx.mapNotNull { (_, r) ->
                val raw = r[v.name]; if (v.isMissingValue(raw)) null else raw.orEmpty()
            }.distinct().sorted()
            uniq.mapIndexed { idx, s -> s to idx }.toMap()
        }
        val validIdx = ArrayList<Int>(activeWithIdx.size)
        val rawCont = ArrayList<DoubleArray>(activeWithIdx.size)
        val rawCat = ArrayList<IntArray>(activeWithIdx.size)

        var rScanIdx = 0
        for ((origIdx, r) in activeWithIdx) {
            EngineCancellation.checkInterrupt(rScanIdx++)
            var ok = true
            val cArr = DoubleArray(contCount)
            for (j in 0 until contCount) {
                val raw = r[contDefs[j].name]
                if (contDefs[j].isMissingValue(raw)) { ok = false; break }
                val d = com.example.model.toLocalizedDoubleOrNull(raw)
                if (d == null) { ok = false; break }
                cArr[j] = d
            }
            if (!ok) continue
            val kArr = IntArray(catDefs.size)
            for (j in catDefs.indices) {
                val raw = r[catDefs[j].name]
                if (catDefs[j].isMissingValue(raw)) { ok = false; break }
                val code = catMaps[j][raw.orEmpty()]
                if (code == null) { ok = false; break }
                kArr[j] = code
            }
            if (ok) {
                validIdx.add(origIdx); rawCont.add(cArr); rawCat.add(kArr)
            }
        }

        val n = validIdx.size
        if (n < 4) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid cases (N=$n) for TwoStep clustering."))
            return ProcedureWithDatasetResult(OutputSection(title = "TwoStep Cluster", nodes = nodes))
        }

        // Standardize continuous variables and append scaled one-hot indicators for categoricals
        val catDimOffsets = IntArray(catDefs.size)
        var catTotalDims = 0
        catMaps.forEachIndexed { j, mp ->
            catDimOffsets[j] = catTotalDims
            catTotalDims += mp.size.coerceAtLeast(1)
        }
        val dim = contCount + catTotalDims
        val estFeatMem = MemoryResourceGuard.estimateOperationMemoryBytes(n, dim.coerceAtLeast(1), 18.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estFeatMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "TwoStep Memory Guard",
                    body = "Encoded feature space ($n cases x $dim features) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Reduce categorical levels or active cases."
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "TwoStep Cluster", nodes = nodes))
        }
        val feat = Array(n) { DoubleArray(dim) }
        val contMeans = DoubleArray(contCount)
        val contSds = DoubleArray(contCount) { 1.0 }

        var resultDataset: Dataset? = null
        try {
            for (j in 0 until contCount) {
                var s = 0.0; for (i in 0 until n) s += rawCont[i][j]
                contMeans[j] = s / n
                var ss = 0.0; for (i in 0 until n) ss += (rawCont[i][j] - contMeans[j]).pow(2)
                contSds[j] = sqrt(ss / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)
                for (i in 0 until n) feat[i][j] = (rawCont[i][j] - contMeans[j]) / contSds[j]
            }
            for (i in 0 until n) {
                for (j in catDefs.indices) {
                    val code = rawCat[i][j]
                    val col = contCount + catDimOffsets[j] + code
                    feat[i][col] = 0.7071 // normalized indicator weight
                }
            }

            // Evaluate candidate cluster counts k in 2..maxK using BIC or AIC
            val kMin = if (autoClusters) 2 else fixedClusters.coerceIn(2, min(15, n - 1))
            val kMax = if (autoClusters) maxClusters.coerceIn(2, min(15, n - 1)) else kMin
            var bestK = kMin
            var bestIc = Double.POSITIVE_INFINITY
            var bestAssign = IntArray(n)
            val icTableRecs = mutableListOf<PivotRecord>()

            for (candK in kMin..kMax) {
                val (assign, sse) = quickClusterFeatureSpace(feat, n, dim, candK)
                val logLik = -0.5 * n * dim * ln((sse / (n * dim).coerceAtLeast(1)).coerceAtLeast(1e-9))
                val numParams = candK * dim * 2.0
                val ic = if (criterion == TwoStepCriterion.BIC) {
                    -2.0 * logLik + numParams * ln(n.toDouble())
                } else {
                    -2.0 * logLik + 2.0 * numParams
                }
                icTableRecs.add(PivotRecord(mapOf("Number of Clusters" to "$candK"), mapOf((if (criterion == TwoStepCriterion.BIC) "BIC" else "AIC") to fmt2(ic))))
                if (ic < bestIc) {
                    bestIc = ic; bestK = candK; bestAssign = assign
                }
            }

            // Silhouette Measure of Cohesion and Separation (sampled to <= 400 for fast O(N*400) execution)
            val sil = computeSilhouette(feat, bestAssign, n, dim, bestK)
            val qualityLabel = when {
                sil >= 0.5 -> "Good"
                sil >= 0.2 -> "Fair"
                else -> "Poor"
            }

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Model Summary",
                    title = "Model Summary (TwoStep Cluster)",
                    allDimensions = listOf("Metric"),
                    rowDimensions = listOf("Metric"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value"),
                    records = listOf(
                        PivotRecord(mapOf("Metric" to "Algorithm"), mapOf("Value" to "TwoStep (${distance.label})")),
                        PivotRecord(mapOf("Metric" to "Inputs (Features)"), mapOf("Value" to "${contDefs.size + catDefs.size}")),
                        PivotRecord(mapOf("Metric" to "Clusters Found"), mapOf("Value" to "$bestK")),
                        PivotRecord(mapOf("Metric" to "Silhouette Cohesion & Separation"), mapOf("Value" to "${fmt3(sil)} ($qualityLabel)"))
                    ),
                    tableLookStyle = look
                )
            )
            if (icTableRecs.size > 1) {
                nodes.add(OutputNode.PivotTableNode(label = "Auto-Clustering", title = "Auto-Clustering (${criterion.label})", allDimensions = listOf("Number of Clusters"), rowDimensions = listOf("Number of Clusters"), colDimensions = emptyList(), metricColumns = listOf(if (criterion == TwoStepCriterion.BIC) "BIC" else "AIC"), records = icTableRecs, tableLookStyle = look))
            }

            val clCounts = IntArray(bestK)
            for (a in bestAssign) clCounts[a]++
            val sizeRecs = (0 until bestK).map { c ->
                PivotRecord(mapOf("Cluster" to "Cluster ${c + 1}"), mapOf("N" to "${clCounts[c]}", "% of Combined" to fmt1(clCounts[c] * 100.0 / n) + "%"))
            } + PivotRecord(mapOf("Cluster" to "Total"), mapOf("N" to "$n", "% of Combined" to "100.0%"), isTotalRow = true)
            nodes.add(OutputNode.PivotTableNode(label = "Cluster Distribution", title = "Cluster Distribution", allDimensions = listOf("Cluster"), rowDimensions = listOf("Cluster"), colDimensions = emptyList(), metricColumns = listOf("N", "% of Combined"), records = sizeRecs, tableLookStyle = look))

            // Predictor Importance (ANOVA F / Chi-Square normalized 0..1)
            val impList = mutableListOf<Pair<String, Double>>()
            contDefs.forEachIndexed { j, v ->
                val gMean = contMeans[j]
                val cMeans = DoubleArray(bestK)
                for (i in 0 until n) cMeans[bestAssign[i]] += rawCont[i][j]
                for (c in 0 until bestK) if (clCounts[c] > 0) cMeans[c] /= clCounts[c]
                var ssb = 0.0; var ssw = 0.0
                for (c in 0 until bestK) ssb += clCounts[c] * (cMeans[c] - gMean).pow(2)
                for (i in 0 until n) ssw += (rawCont[i][j] - cMeans[bestAssign[i]]).pow(2)
                val f = if (ssw > 1e-12) (ssb / (bestK - 1)) / (ssw / (n - bestK).coerceAtLeast(1)) else 0.0
                val p = ProbabilityDistributions.pValueF(f, (bestK - 1).toDouble(), (n - bestK).coerceAtLeast(1).toDouble())
                val score = (-ln(p.coerceAtLeast(1e-16))).coerceAtLeast(0.0)
                impList.add(v.displayHeader(options.outputVarDisplay) to score)
            }
            catDefs.forEachIndexed { j, v ->
                val numCats = catMaps[j].size.coerceAtLeast(1)
                val obs = Array(bestK) { IntArray(numCats) }
                val catTots = IntArray(numCats)
                for (i in 0 until n) {
                    val c = bestAssign[i]; val ct = rawCat[i][j]
                    obs[c][ct]++; catTots[ct]++
                }
                var chi2 = 0.0
                for (c in 0 until bestK) {
                    for (ct in 0 until numCats) {
                        val exp = clCounts[c].toDouble() * catTots[ct] / n
                        if (exp > 0) chi2 += (obs[c][ct] - exp).pow(2) / exp
                    }
                }
                val df = ((bestK - 1) * (numCats - 1)).coerceAtLeast(1)
                val p = ProbabilityDistributions.pValueChiSquare(chi2, df.toDouble())
                impList.add(v.displayHeader(options.outputVarDisplay) to (-ln(p.coerceAtLeast(1e-16))).coerceAtLeast(0.0))
            }
            val maxImp = (impList.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(1e-9)
            val normImp = impList.map { it.first to (it.second / maxImp).coerceIn(0.0, 1.0) }.sortedByDescending { it.second }

            nodes.add(
                OutputNode.ChartNode(
                    label = "Predictor Importance",
                    chartSpec = ChartSpec(
                        chartType = ChartType.SIMPLE_BAR,
                        title = "Predictor Importance (TwoStep Cluster)",
                        xAxisLabel = "Predictor",
                        yAxisLabel = "Importance (0 - 1)",
                        categories = normImp.map { it.first.take(14) },
                        series = listOf(ChartBarSeries("Importance", normImp.map { it.second }))
                    )
                )
            )

            // Cluster Profiles for continuous vars
            if (contDefs.isNotEmpty()) {
                val profRecs = contDefs.mapIndexed { j, v ->
                    val cMeans = DoubleArray(bestK)
                    for (i in 0 until n) cMeans[bestAssign[i]] += rawCont[i][j]
                    val m = linkedMapOf<String, String>()
                    for (c in 0 until bestK) m["Cluster ${c + 1}"] = if (clCounts[c] > 0) fmt2(cMeans[c] / clCounts[c]) else "."
                    PivotRecord(mapOf("Variable" to v.displayHeader(options.outputVarDisplay)), m)
                }
                nodes.add(OutputNode.PivotTableNode(label = "Clusters", title = "Cluster Centroids (Means)", allDimensions = listOf("Variable"), rowDimensions = listOf("Variable"), colDimensions = emptyList(), metricColumns = (1..bestK).map { "Cluster $it" }, records = profRecs, tableLookStyle = look))
            }

            if (saveClusterVar) {
                val clByCase = IntArray(dataset.cases.size) { -1 }
                for (i in validIdx.indices) clByCase[validIdx[i]] = bestAssign[i] + 1
                val clVar = VariableDef("TSC_1", VariableType.NUMERIC, 4, 0, "TwoStep Cluster Number", measure = MeasurementLevel.NOMINAL)
                val nextVars = dataset.variables.filterNot { it.name == "TSC_1" } + clVar
                val nextCases = CompactRowMap.updateColumnAcrossCases(dataset.cases, nextVars.map { it.name }, "TSC_1") { rIdx, _ ->
                    if (clByCase[rIdx] > 0) clByCase[rIdx].toString() else ""
                }
                resultDataset = dataset.copy(variables = nextVars, cases = nextCases)
            }
        } finally {
            rawCont.forEach { Arrays.fill(it, 0.0) }
            feat.forEach { Arrays.fill(it, 0.0) }
            Arrays.fill(contMeans, 0.0); Arrays.fill(contSds, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return ProcedureWithDatasetResult(OutputSection(title = "TwoStep Cluster", nodes = nodes), resultDataset)
    }

    private fun quickClusterFeatureSpace(feat: Array<DoubleArray>, n: Int, dim: Int, k: Int): Pair<IntArray, Double> {
        val centers = Array(k) { DoubleArray(dim) }
        val minD = DoubleArray(n) { Double.POSITIVE_INFINITY }
        System.arraycopy(feat[0], 0, centers[0], 0, dim)
        for (c in 1 until k) {
            var farIdx = 0; var maxD = -1.0
            for (i in 0 until n) {
                val d = sqDist(feat[i], centers[c - 1], dim)
                if (d < minD[i]) minD[i] = d
                if (minD[i] > maxD) { maxD = minD[i]; farIdx = i }
            }
            System.arraycopy(feat[farIdx], 0, centers[c], 0, dim)
        }
        val assign = IntArray(n)
        val counts = IntArray(k)
        val sums = Array(k) { DoubleArray(dim) }
        var lastSse = 0.0
        for (iter in 1..20) {
            EngineCancellation.checkNow()
            Arrays.fill(counts, 0)
            for (c in 0 until k) Arrays.fill(sums[c], 0.0)
            lastSse = 0.0
            var changed = 0
            for (i in 0 until n) {
                EngineCancellation.checkInterrupt(i)
                var bestC = 0; var bestD = Double.POSITIVE_INFINITY
                for (c in 0 until k) {
                    val d = sqDist(feat[i], centers[c], dim)
                    if (d < bestD) { bestD = d; bestC = c }
                }
                if (iter == 1 || assign[i] != bestC) changed++
                assign[i] = bestC; lastSse += bestD; counts[bestC]++
                for (j in 0 until dim) sums[bestC][j] += feat[i][j]
            }
            for (c in 0 until k) if (counts[c] > 0) for (j in 0 until dim) centers[c][j] = sums[c][j] / counts[c]
            if (changed == 0) break
        }
        centers.forEach { Arrays.fill(it, 0.0) }
        sums.forEach { Arrays.fill(it, 0.0) }
        Arrays.fill(minD, 0.0)
        return assign to lastSse
    }

    private fun computeSilhouette(feat: Array<DoubleArray>, assign: IntArray, n: Int, dim: Int, k: Int): Double {
        val sampleLimit = min(n, 300)
        val stride = if (n > sampleLimit) n / sampleLimit.toDouble() else 1.0
        val sampleIdx = IntArray(sampleLimit) { i -> (i * stride).toInt().coerceAtMost(n - 1) }
        var sumS = 0.0
        for (sPos in sampleIdx.indices) {
            EngineCancellation.checkInterrupt(sPos)
            val ii = sampleIdx[sPos]
            val myC = assign[ii]
            val cSums = DoubleArray(k); val cCnts = IntArray(k)
            for (jj in sampleIdx) {
                if (ii == jj) continue
                val d = sqrt(sqDist(feat[ii], feat[jj], dim))
                val c = assign[jj]
                cSums[c] += d; cCnts[c]++
            }
            val a = if (cCnts[myC] > 0) cSums[myC] / cCnts[myC] else 0.0
            var b = Double.POSITIVE_INFINITY
            for (c in 0 until k) {
                if (c != myC && cCnts[c] > 0) b = min(b, cSums[c] / cCnts[c])
            }
            if (b.isInfinite()) b = a
            val denom = max(a, b)
            sumS += if (denom > 1e-12) (b - a) / denom else 0.0
        }
        return (sumS / sampleLimit).coerceIn(-1.0, 1.0)
    }

    private fun sqDist(a: DoubleArray, b: DoubleArray, dim: Int): Double {
        var s = 0.0
        for (i in 0 until dim) { val d = a[i] - b[i]; s += d * d }
        return s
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

    private fun observedPowerF(fVal: Double, df1: Double, df2: Double, alpha: Double): Double {
        if (fVal.isNaN() || fVal <= 0.0 || df1 <= 0.0 || df2 <= 0.0) return alpha
        val lambda = (df1 * fVal).coerceAtLeast(0.0)
        var lo = 0.0
        var hi = max(20.0, fVal * 4.0 + 10.0)
        for (iter in 0 until 36) {
            val mid = 0.5 * (lo + hi)
            if (ProbabilityDistributions.pValueF(mid, df1, df2) > alpha) lo = mid else hi = mid
        }
        val fCrit = 0.5 * (lo + hi)
        val num1 = (df1 * fCrit) / (df1 + lambda)
        val powThird = (num1.coerceAtLeast(1e-9)).pow(1.0 / 3.0)
        val mu1 = 1.0 - 2.0 / (9.0 * df2)
        val v1 = 2.0 / (9.0 * df2)
        val fAdj = df1 + 2.0 * lambda
        val dAdj = (df1 + lambda).pow(2)
        val mu2 = 1.0 - (2.0 * fAdj) / (9.0 * dAdj)
        val v2 = (2.0 * fAdj) / (9.0 * dAdj)
        val z = (mu2 - powThird * mu1) / sqrt((v2 + powThird * powThird * v1).coerceAtLeast(1e-12))
        return ProbabilityDistributions.normalCdf(z).coerceIn(0.0, 1.0)
    }

    // -------------------------------------------------------------------------
    // 3. GLM MULTIVARIATE — MANOVA / MANCOVA
    // -------------------------------------------------------------------------
    fun runGlmMultivariate(
        dataset: Dataset,
        depVars: List<String>,
        factorVarName: String,
        alpha: Double? = null,
        includeDescriptives: Boolean = true,
        includeEffectSize: Boolean = true,
        includeObservedPower: Boolean = true,
        includeHomogeneity: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection = runGlmMultivariate(
        dataset = dataset,
        depVars = depVars,
        fixedFactors = listOf(factorVarName),
        covariates = emptyList(),
        alpha = alpha,
        includeDescriptives = includeDescriptives,
        includeEffectSize = includeEffectSize,
        includeObservedPower = includeObservedPower,
        includeHomogeneity = includeHomogeneity,
        includeParameterEstimates = false,
        includeEmMeans = false,
        options = options,
        syntaxUsed = syntaxUsed
    )

    private data class GlmSourceSpec(
        val name: String,
        val colIndices: IntArray,
        val isCovariate: Boolean = false,
        val isFactor: Boolean = false,
        val factorIndex: Int = -1
    )

    fun runGlmMultivariate(
        dataset: Dataset,
        depVars: List<String>,
        fixedFactors: List<String>,
        covariates: List<String> = emptyList(),
        alpha: Double? = null,
        includeDescriptives: Boolean = true,
        includeEffectSize: Boolean = true,
        includeObservedPower: Boolean = true,
        includeHomogeneity: Boolean = true,
        includeParameterEstimates: Boolean = false,
        includeEmMeans: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val dvs = depVars.distinct().mapNotNull { dataset.getVariable(it) }
        val fVars = fixedFactors.distinct().mapNotNull { dataset.getVariable(it) }
        val covVars = covariates.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { c -> fVars.none { it.name == c.name } && dvs.none { it.name == c.name } }
        val activeRows = dataset.activeCases()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "General Linear Model (Multivariate)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val p = dvs.size
        if (p < 2 || (fVars.isEmpty() && covVars.isEmpty())) {
            nodes.add(OutputNode.TextNode(title = "MANOVA Warning", body = "Select at least 2 Dependent Variables and at least 1 Fixed Factor or Covariate."))
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        // Collect valid complete cases
        data class GlmCase(val y: DoubleArray, val factorKeys: List<String>, val covs: DoubleArray)
        val validCases = ArrayList<GlmCase>(activeRows.size)
        val tmpY = DoubleArray(p)
        val tmpC = DoubleArray(covVars.size)
        try {
            var rPos = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(rPos++)
                var ok = true
                val fKeys = ArrayList<String>(fVars.size)
                for (fv in fVars) {
                    val fr = r[fv.name]
                    if (fv.isMissingValue(fr) || fr.isNullOrBlank()) { ok = false; break }
                    fKeys.add(fr.trim())
                }
                if (!ok) continue
                for (j in 0 until p) {
                    val yr = r[dvs[j].name]
                    if (dvs[j].isMissingValue(yr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(yr)
                    if (d == null) { ok = false; break }
                    tmpY[j] = d
                }
                if (!ok) continue
                for (c in covVars.indices) {
                    val cr = r[covVars[c].name]
                    if (covVars[c].isMissingValue(cr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(cr)
                    if (d == null) { ok = false; break }
                    tmpC[c] = d
                }
                if (ok) validCases.add(GlmCase(tmpY.copyOf(), fKeys, tmpC.copyOf()))
            }
        } finally {
            Arrays.fill(tmpY, 0.0)
            Arrays.fill(tmpC, 0.0)
        }

        val nTotal = validCases.size
        val factorLevels = fVars.indices.map { fIdx ->
            validCases.map { it.factorKeys[fIdx] }.distinct().sorted()
        }
        if (fVars.isNotEmpty() && factorLevels.any { it.size < 2 }) {
            nodes.add(OutputNode.TextNode(title = "MANOVA Error", body = "Each Fixed Factor must have at least 2 distinct valid levels."))
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        // Effect-coded Type III design matrix X (Intercept, Covariates, Main Factors, 2-way Interactions)
        val paramNames = mutableListOf<String>()
        val sourceSpecs = mutableListOf<GlmSourceSpec>()
        paramNames.add("Intercept")
        sourceSpecs.add(GlmSourceSpec("Intercept", intArrayOf(0)))

        for (cIdx in covVars.indices) {
            val colIdx = paramNames.size
            paramNames.add(covVars[cIdx].name)
            sourceSpecs.add(GlmSourceSpec(covVars[cIdx].name, intArrayOf(colIdx), isCovariate = true))
        }

        val factorColRanges = ArrayList<IntRange>(fVars.size)
        for (fIdx in fVars.indices) {
            val fv = fVars[fIdx]
            val lvls = factorLevels[fIdx]
            val startCol = paramNames.size
            for (lIdx in 0 until lvls.size - 1) {
                paramNames.add("${fv.name}=${fv.formatValue(lvls[lIdx], true)}")
            }
            val cols = (startCol until paramNames.size).toList().toIntArray()
            factorColRanges.add(startCol until paramNames.size)
            sourceSpecs.add(GlmSourceSpec(fv.name, cols, isFactor = true, factorIndex = fIdx))
        }

        // 2-way interactions between factors
        val interactionPairs = mutableListOf<Pair<Int, Int>>()
        for (i in fVars.indices) {
            for (j in i + 1 until fVars.size) {
                val startCol = paramNames.size
                val lvlsI = factorLevels[i]
                val lvlsJ = factorLevels[j]
                for (a in 0 until lvlsI.size - 1) {
                    for (b in 0 until lvlsJ.size - 1) {
                        paramNames.add("${fVars[i].name}(${fVars[i].formatValue(lvlsI[a], true)}) * ${fVars[j].name}(${fVars[j].formatValue(lvlsJ[b], true)})")
                    }
                }
                val cols = (startCol until paramNames.size).toList().toIntArray()
                if (cols.isNotEmpty()) {
                    interactionPairs.add(i to j)
                    sourceSpecs.add(GlmSourceSpec("${fVars[i].name} * ${fVars[j].name}", cols))
                }
            }
        }

        val pDesign = paramNames.size
        if (nTotal <= pDesign + p + 1) {
            nodes.add(OutputNode.TextNode(title = "MANOVA Error", body = "Insufficient complete cases (N=$nTotal) relative to model parameters ($pDesign) and dependent variables ($p)."))
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        val estManovaMem = MemoryResourceGuard.estimateOperationMemoryBytes(nTotal, pDesign + p + 2, 18.0) +
            p.toLong() * p.toLong() * 64L + pDesign.toLong() * pDesign.toLong() * 32L
        if (!MemoryResourceGuard.canSafelyAllocate(estManovaMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "MANOVA Memory Guard",
                    body = "Matrix size ($nTotal cases x $pDesign design columns x $p DVs) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()})."
                )
            )
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        // Build X (nTotal x pDesign) and Y (nTotal x p)
        val xMat = DoubleArray(nTotal * pDesign)
        val yMat = DoubleArray(nTotal * p)
        for (r in 0 until nTotal) {
            val c = validCases[r]
            val rowOff = r * pDesign
            xMat[rowOff] = 1.0
            var col = 1
            for (cIdx in covVars.indices) xMat[rowOff + col++] = c.covs[cIdx]
            val fEffectCols = Array(fVars.size) { fIdx ->
                val lvls = factorLevels[fIdx]
                val idx = lvls.indexOf(c.factorKeys[fIdx])
                val arr = DoubleArray(lvls.size - 1)
                if (idx in 0 until lvls.size - 1) arr[idx] = 1.0
                else if (idx == lvls.size - 1) for (u in arr.indices) arr[u] = -1.0
                for (v in arr) xMat[rowOff + col++] = v
                arr
            }
            for ((i, j) in interactionPairs) {
                val ai = fEffectCols[i]
                val bj = fEffectCols[j]
                for (va in ai) for (vb in bj) xMat[rowOff + col++] = va * vb
            }
            val yOff = r * p
            for (d in 0 until p) yMat[yOff + d] = c.y[d]
        }

        val xtx = DoubleArray(pDesign * pDesign)
        val xty = DoubleArray(pDesign * p)
        val yty = DoubleArray(p * p)
        val eMat = DoubleArray(p * p)
        val invSqrtE = DoubleArray(p * p)

        try {
            for (r in 0 until nTotal) {
                val rOff = r * pDesign
                val yOff = r * p
                for (a in 0 until pDesign) {
                    val xa = xMat[rOff + a]
                    for (b in a until pDesign) xtx[a * pDesign + b] += xa * xMat[rOff + b]
                    for (d in 0 until p) xty[a * p + d] += xa * yMat[yOff + d]
                }
                for (a in 0 until p) {
                    val ya = yMat[yOff + a]
                    for (b in a until p) yty[a * p + b] += ya * yMat[yOff + b]
                }
            }
            for (a in 0 until pDesign) for (b in 0 until a) xtx[a * pDesign + b] = xtx[b * pDesign + a]
            for (a in 0 until p) for (b in 0 until a) yty[a * p + b] = yty[b * p + a]

            var invXtX = ProbabilityDistributions.invertMatrix(xtx, pDesign)
            if (invXtX == null) {
                // Mild ridge fallback if an interaction cell is structurally empty
                for (i in 0 until pDesign) xtx[i * pDesign + i] += 1e-8
                invXtX = ProbabilityDistributions.invertMatrix(xtx, pDesign)
            }
            if (invXtX == null) {
                nodes.add(OutputNode.TextNode(title = "MANOVA Error", body = "Design matrix is singular (empty cells or collinear covariates)."))
                return OutputSection(title = "GLM Multivariate", nodes = nodes)
            }

            // B = invXtX * xty (pDesign x p)
            val bMat = DoubleArray(pDesign * p)
            for (a in 0 until pDesign) {
                for (d in 0 until p) {
                    var s = 0.0
                    for (c in 0 until pDesign) s += invXtX[a * pDesign + c] * xty[c * p + d]
                    bMat[a * p + d] = s
                }
            }

            // E = Y^T Y - B^T X^T Y (p x p)
            for (a in 0 until p) {
                for (b in a until p) {
                    var fit = 0.0
                    for (c in 0 until pDesign) fit += bMat[c * p + a] * xty[c * p + b]
                    val err = (yty[a * p + b] - fit).let { if (a == b) it.coerceAtLeast(1e-12) else it }
                    eMat[a * p + b] = err
                    eMat[b * p + a] = err
                }
            }
            val dfE = (nTotal - pDesign).toDouble().coerceAtLeast(1.0)

            // Grand means of DVs and covariates
            val grandMean = DoubleArray(p)
            for (r in 0 until nTotal) for (d in 0 until p) grandMean[d] += yMat[r * p + d]
            for (d in 0 until p) grandMean[d] /= nTotal
            val covMeans = DoubleArray(covVars.size)
            for (r in 0 until nTotal) for (cIdx in covVars.indices) covMeans[cIdx] += validCases[r].covs[cIdx]
            for (cIdx in covVars.indices) covMeans[cIdx] /= nTotal

            // Cell grouping by combined fixed factors
            val grouped = linkedMapOf<String, MutableList<GlmCase>>()
            for (c in validCases) {
                val key = if (fVars.isEmpty()) "All" else c.factorKeys.indices.joinToString(" | ") { idx -> fVars[idx].formatValue(c.factorKeys[idx], true) }
                grouped.getOrPut(key) { mutableListOf() }.add(c)
            }
            val cellEntries = grouped.entries.sortedBy { it.key }
            val multiCells = cellEntries.filter { it.value.size >= 2 }

            // Descriptive statistics per cell
            val descRecs = mutableListOf<PivotRecord>()
            if (includeDescriptives) {
                for ((cellLabel, list) in cellEntries) {
                    val ng = list.size
                    for (d in 0 until p) {
                        val m = list.sumOf { it.y[d] } / ng
                        val sd = if (ng > 1) sqrt((list.sumOf { (it.y[d] - m).pow(2) } / (ng - 1)).coerceAtLeast(0.0)) else 0.0
                        descRecs.add(
                            PivotRecord(
                                mapOf("Dependent" to dvs[d].displayHeader(options.outputVarDisplay), "Cell" to cellLabel),
                                mapOf("Mean" to fmt3(m), "Std. Dev." to fmt3(sd), "N" to "$ng")
                            )
                        )
                    }
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Descriptive Statistics",
                        title = "Descriptive Statistics",
                        allDimensions = listOf("Dependent", "Cell"),
                        rowDimensions = listOf("Dependent", "Cell"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Mean", "Std. Dev.", "N"),
                        records = descRecs,
                        tableLookStyle = look
                    )
                )
            }

            // Box's M & Levene's Tests
            if (includeHomogeneity && multiCells.size >= 2) {
                val pooledWithin = DoubleArray(p * p)
                var boxLogDetSum = 0.0
                var dfWithinCells = 0.0
                val cellCov = DoubleArray(p * p)
                for ((_, list) in multiCells) {
                    val ng = list.size
                    dfWithinCells += (ng - 1)
                    val cMean = DoubleArray(p) { d -> list.sumOf { it.y[d] } / ng }
                    Arrays.fill(cellCov, 0.0)
                    for (item in list) {
                        for (a in 0 until p) {
                            val da = item.y[a] - cMean[a]
                            for (b in a until p) {
                                val prod = da * (item.y[b] - cMean[b])
                                pooledWithin[a * p + b] += prod
                                cellCov[a * p + b] += prod
                            }
                        }
                    }
                    for (a in 0 until p) {
                        for (b in 0 until a) cellCov[a * p + b] = cellCov[b * p + a]
                        for (b in 0 until p) cellCov[a * p + b] /= (ng - 1)
                    }
                    val detG = ProbabilityDistributions.determinant(cellCov, p).coerceAtLeast(1e-18)
                    boxLogDetSum += (ng - 1) * ln(detG)
                }
                for (a in 0 until p) for (b in 0 until a) pooledWithin[a * p + b] = pooledWithin[b * p + a]
                if (dfWithinCells > 0.0) {
                    for (i in pooledWithin.indices) pooledWithin[i] /= dfWithinCells
                    val detPooled = ProbabilityDistributions.determinant(pooledWithin, p).coerceAtLeast(1e-18)
                    val boxM = (dfWithinCells * ln(detPooled) - boxLogDetSum).coerceAtLeast(0.0)
                    val sumInvDf = multiCells.sumOf { 1.0 / (it.value.size - 1) } - 1.0 / dfWithinCells
                    val gC = multiCells.size
                    val c1 = sumInvDf * (2.0 * p * p + 3.0 * p - 1.0) / (6.0 * (p + 1) * (gC - 1)).coerceAtLeast(1.0)
                    val boxChi = (boxM * (1.0 - c1)).coerceAtLeast(0.0)
                    val boxDf = 0.5 * p * (p + 1) * (gC - 1)
                    val boxP = ProbabilityDistributions.pValueChiSquare(boxChi, boxDf)
                    val boxF = boxChi / boxDf.coerceAtLeast(1.0)
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Box's Test",
                            title = "Box's Test of Equality of Covariance Matrices",
                            allDimensions = listOf("Statistic"),
                            rowDimensions = listOf("Statistic"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Value"),
                            records = listOf(
                                PivotRecord(mapOf("Statistic" to "Box's M"), mapOf("Value" to fmt3(boxM))),
                                PivotRecord(mapOf("Statistic" to "F"), mapOf("Value" to fmt3(boxF))),
                                PivotRecord(mapOf("Statistic" to "df1 / df2"), mapOf("Value" to "${boxDf.toInt()} / ${dfWithinCells.toInt()}")),
                                PivotRecord(mapOf("Statistic" to "Sig."), mapOf("Value" to ProbabilityDistributions.formatSig(boxP)))
                            ),
                            tableLookStyle = look
                        )
                    )
                }
                Arrays.fill(pooledWithin, 0.0); Arrays.fill(cellCov, 0.0)

                // Levene's Test of Equality of Error Variances per DV across combined cells
                val nLev = cellEntries.sumOf { it.value.size }
                val gLev = cellEntries.size
                if (gLev >= 2 && nLev > gLev) {
                    val levRecs = (0 until p).map { d ->
                        val cellAbsMean = DoubleArray(gLev)
                        val absDevs = cellEntries.mapIndexed { gIdx, (_, list) ->
                            val cm = list.sumOf { it.y[d] } / list.size
                            val devs = list.map { abs(it.y[d] - cm) }
                            cellAbsMean[gIdx] = devs.average()
                            devs
                        }
                        val grandZ = absDevs.flatten().average()
                        var ssB = 0.0; var ssW = 0.0
                        absDevs.forEachIndexed { gIdx, list ->
                            ssB += list.size * (cellAbsMean[gIdx] - grandZ).pow(2)
                            for (z in list) ssW += (z - cellAbsMean[gIdx]).pow(2)
                        }
                        val df1 = (gLev - 1).toDouble()
                        val df2 = (nLev - gLev).toDouble()
                        val fLev = if (ssW > 1e-12) (ssB / df1) / (ssW / df2) else 0.0
                        val pLev = ProbabilityDistributions.pValueF(fLev, df1, df2)
                        PivotRecord(
                            mapOf("Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay)),
                            mapOf("Levene F" to fmt3(fLev), "df1" to "${df1.toInt()}", "df2" to "${df2.toInt()}", "Sig." to ProbabilityDistributions.formatSig(pLev))
                        )
                    }
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Levene's Test of Equality of Error Variances",
                            title = "Levene's Test of Equality of Error Variances",
                            allDimensions = listOf("Dependent Variable"),
                            rowDimensions = listOf("Dependent Variable"),
                            colDimensions = emptyList(),
                            metricColumns = listOf("Levene F", "df1", "df2", "Sig."),
                            records = levRecs,
                            tableLookStyle = look
                        )
                    )
                }
            }

            // Compute E^-1/2 for multivariate tests
            val (eigE, vecE) = ProbabilityDistributions.jacobiEigenSymmetric(eMat, p)
            for (i in 0 until p) for (j in 0 until p) {
                var s = 0.0
                for (c in 0 until p) {
                    val invS = 1.0 / sqrt(eigE[c].coerceAtLeast(1e-10))
                    s += vecE[i * p + c] * invS * vecE[j * p + c]
                }
                invSqrtE[i * p + j] = s
            }

            val multiRecs = mutableListOf<PivotRecord>()
            val btwRecs = mutableListOf<PivotRecord>()
            val tmpM = DoubleArray(p * p)
            val symMatrix = DoubleArray(p * p)

            // Corrected Model rows for Between-Subjects Effects
            val nonInterceptCols = (1 until pDesign).toList().toIntArray()
            val ssCorrModel = DoubleArray(p)
            for (d in 0 until p) {
                var ssTotC = 0.0
                for (r in 0 until nTotal) ssTotC += (yMat[r * p + d] - grandMean[d]).pow(2)
                ssCorrModel[d] = (ssTotC - eMat[d * p + d]).coerceAtLeast(0.0)
                val dfM = nonInterceptCols.size.toDouble().coerceAtLeast(1.0)
                val msM = ssCorrModel[d] / dfM
                val msE = eMat[d * p + d] / dfE
                val fM = if (msE > 1e-12) msM / msE else 0.0
                val pM = ProbabilityDistributions.pValueF(fM, dfM, dfE)
                val etaM = if (ssCorrModel[d] + eMat[d * p + d] > 1e-12) ssCorrModel[d] / (ssCorrModel[d] + eMat[d * p + d]) else 0.0
                btwRecs.add(
                    PivotRecord(
                        dimensions = mapOf("Source" to "Corrected Model", "Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay)),
                        metrics = buildMap {
                            put("Type III SS", fmt3(ssCorrModel[d])); put("df", "${dfM.toInt()}"); put("Mean Square", fmt3(msM))
                            put("F", fmt3(fM)); put("Sig.", ProbabilityDistributions.formatSig(pM))
                            if (includeEffectSize) put("Partial Eta²", fmt3(etaM))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fM, dfM, dfE, cleanAlpha)))
                            put("Decision (α)", decisionLabel(pM, cleanAlpha))
                        }
                    )
                )
            }

            // Evaluate each model term (Intercept, Covariates, Factors, Interactions) via Type III H = B_S^T (invXtX_SS)^-1 B_S
            for (spec in sourceSpecs) {
                val q = spec.colIndices.size
                if (q == 0) continue
                val subInv = DoubleArray(q * q)
                for (a in 0 until q) for (b in 0 until q) subInv[a * q + b] = invXtX[spec.colIndices[a] * pDesign + spec.colIndices[b]]
                val invSubInv = ProbabilityDistributions.invertMatrix(subInv, q) ?: continue
                val hTerm = DoubleArray(p * p)
                for (a in 0 until p) {
                    for (b in a until p) {
                        var sum = 0.0
                        for (u in 0 until q) for (v in 0 until q) {
                            sum += bMat[spec.colIndices[u] * p + a] * invSubInv[u * q + v] * bMat[spec.colIndices[v] * p + b]
                        }
                        hTerm[a * p + b] = if (a == b) sum.coerceAtLeast(0.0) else sum
                        hTerm[b * p + a] = hTerm[a * p + b]
                    }
                }

                // Multivariate test statistics for this source
                for (i in 0 until p) for (j in 0 until p) {
                    var s = 0.0; for (c in 0 until p) s += invSqrtE[i * p + c] * hTerm[c * p + j]; tmpM[i * p + j] = s
                }
                for (i in 0 until p) for (j in 0 until p) {
                    var s = 0.0; for (c in 0 until p) s += tmpM[i * p + c] * invSqrtE[c * p + j]; symMatrix[i * p + j] = s
                }
                val (lambdas, _) = ProbabilityDistributions.jacobiEigenSymmetric(symMatrix, p)
                val pillai = lambdas.sumOf { val l = max(0.0, it); l / (1.0 + l) }
                var wilks = 1.0
                for (it in lambdas) wilks *= 1.0 / (1.0 + max(0.0, it))
                val hotelling = lambdas.sumOf { max(0.0, it) }
                val roy = max(0.0, lambdas.firstOrNull() ?: 0.0)

                val dfH = q.toDouble()
                val sRank = min(p, q).toDouble().coerceAtLeast(1.0)
                val mParam = 0.5 * (abs(p - q) - 1.0)
                val nParam = 0.5 * (dfE - p - 1.0)
                val df1P = (sRank * (2.0 * mParam + sRank + 1.0)).coerceAtLeast(1.0)
                val df2P = (sRank * (2.0 * nParam + sRank + 1.0)).coerceAtLeast(1.0)
                val fPillai = ((df2P / df1P) * (pillai / (sRank - pillai).coerceAtLeast(1e-9))).coerceAtLeast(0.0)
                val sigPillai = ProbabilityDistributions.pValueF(fPillai, df1P, df2P)

                val wDf1 = (p * dfH).coerceAtLeast(1.0)
                val tDen = (p * p + dfH * dfH - 5.0).coerceAtLeast(1.0)
                val tParam = if (p * p * dfH * dfH > 4.0) sqrt((p * p * dfH * dfH - 4.0) / tDen) else 1.0
                val rParam = dfE - 0.5 * (p - dfH + 1.0)
                val wDf2 = (rParam * tParam - 0.5 * (p * dfH - 2.0)).coerceAtLeast(1.0)
                val wPow = wilks.coerceIn(1e-12, 1.0).pow(1.0 / tParam)
                val fWilks = (((1.0 - wPow) / wPow.coerceAtLeast(1e-9)) * (wDf2 / wDf1)).coerceAtLeast(0.0)
                val sigWilks = ProbabilityDistributions.pValueF(fWilks, wDf1, wDf2)

                val hDf2 = (2.0 * (sRank * nParam + 1.0)).coerceAtLeast(1.0)
                val fHot = ((hotelling / sRank) * (hDf2 / (sRank * (2.0 * mParam + sRank + 1.0)).coerceAtLeast(1e-6))).coerceAtLeast(0.0)
                val sigHot = ProbabilityDistributions.pValueF(fHot, wDf1, hDf2)

                val rMax = max(p.toDouble(), dfH).coerceAtLeast(1.0)
                val df2Roy = (dfE - rMax + dfH).coerceAtLeast(1.0)
                val fRoy = (roy * (df2Roy / rMax)).coerceAtLeast(0.0)
                val sigRoy = ProbabilityDistributions.pValueF(fRoy, rMax, df2Roy)

                multiRecs.addAll(
                    listOf(
                        PivotRecord(mapOf("Effect" to spec.name, "Test" to "Pillai's Trace"), buildMap {
                            put("Value", fmt3(pillai)); put("F", fmt3(fPillai)); put("Hyp df", fmt1(df1P)); put("Error df", fmt1(df2P)); put("Sig.", ProbabilityDistributions.formatSig(sigPillai))
                            if (includeEffectSize) put("Partial Eta²", fmt3(pillai / sRank))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fPillai, df1P, df2P, cleanAlpha)))
                            put("Decision (α)", decisionLabel(sigPillai, cleanAlpha))
                        }),
                        PivotRecord(mapOf("Effect" to spec.name, "Test" to "Wilks' Lambda"), buildMap {
                            put("Value", fmt3(wilks)); put("F", fmt3(fWilks)); put("Hyp df", fmt1(wDf1)); put("Error df", fmt1(wDf2)); put("Sig.", ProbabilityDistributions.formatSig(sigWilks))
                            if (includeEffectSize) put("Partial Eta²", fmt3(1.0 - wPow))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fWilks, wDf1, wDf2, cleanAlpha)))
                            put("Decision (α)", decisionLabel(sigWilks, cleanAlpha))
                        }),
                        PivotRecord(mapOf("Effect" to spec.name, "Test" to "Hotelling's Trace"), buildMap {
                            put("Value", fmt3(hotelling)); put("F", fmt3(fHot)); put("Hyp df", fmt1(wDf1)); put("Error df", fmt1(hDf2)); put("Sig.", ProbabilityDistributions.formatSig(sigHot))
                            if (includeEffectSize) put("Partial Eta²", fmt3(hotelling / (hotelling + sRank)))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fHot, wDf1, hDf2, cleanAlpha)))
                            put("Decision (α)", decisionLabel(sigHot, cleanAlpha))
                        }),
                        PivotRecord(mapOf("Effect" to spec.name, "Test" to "Roy's Largest Root"), buildMap {
                            put("Value", fmt3(roy)); put("F", fmt3(fRoy)); put("Hyp df", fmt1(rMax)); put("Error df", fmt1(df2Roy)); put("Sig.", ProbabilityDistributions.formatSig(sigRoy))
                            if (includeEffectSize) put("Partial Eta²", fmt3(roy / (1.0 + roy)))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fRoy, rMax, df2Roy, cleanAlpha)))
                            put("Decision (α)", decisionLabel(sigRoy, cleanAlpha))
                        })
                    )
                )

                // Between-Subjects Effects for this source across each DV
                for (d in 0 until p) {
                    val ssb = hTerm[d * p + d]; val sse = eMat[d * p + d]
                    val msb = ssb / dfH; val mse = sse / dfE
                    val fj = if (mse > 1e-12) msb / mse else 0.0
                    val pj = ProbabilityDistributions.pValueF(fj, dfH, dfE)
                    val eta2 = if (ssb + sse > 1e-12) ssb / (ssb + sse) else 0.0
                    btwRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Source" to spec.name, "Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay)),
                            metrics = buildMap {
                                put("Type III SS", fmt3(ssb)); put("df", "${dfH.toInt()}"); put("Mean Square", fmt3(msb))
                                put("F", fmt3(fj)); put("Sig.", ProbabilityDistributions.formatSig(pj))
                                if (includeEffectSize) put("Partial Eta²", fmt3(eta2))
                                if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fj, dfH, dfE, cleanAlpha)))
                                put("Decision (α)", decisionLabel(pj, cleanAlpha))
                            }
                        )
                    )
                }
            }

            // Error and Corrected Total rows in Between-Subjects Effects
            for (d in 0 until p) {
                val sse = eMat[d * p + d]
                btwRecs.add(
                    PivotRecord(
                        dimensions = mapOf("Source" to "Error", "Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay)),
                        metrics = buildMap {
                            put("Type III SS", fmt3(sse)); put("df", "${dfE.toInt()}"); put("Mean Square", fmt3(sse / dfE))
                            put("F", ""); put("Sig.", "")
                            if (includeEffectSize) put("Partial Eta²", "")
                            if (includeObservedPower) put("Observed Power", "")
                            put("Decision (α)", "")
                        }
                    )
                )
            }

            if (multiRecs.isNotEmpty()) {
                val multiCols = multiRecs.first().metrics.keys.toList()
                nodes.add(OutputNode.PivotTableNode(label = "Multivariate Tests", title = "Multivariate Tests", allDimensions = listOf("Effect", "Test"), rowDimensions = listOf("Effect", "Test"), colDimensions = emptyList(), metricColumns = multiCols, records = multiRecs, tableLookStyle = look))
            }
            if (btwRecs.isNotEmpty()) {
                val btwCols = btwRecs.first().metrics.keys.toList()
                nodes.add(OutputNode.PivotTableNode(label = "Tests of Between-Subjects Effects", title = "Tests of Between-Subjects Effects", allDimensions = listOf("Source", "Dependent Variable"), rowDimensions = listOf("Source", "Dependent Variable"), colDimensions = emptyList(), metricColumns = btwCols, records = btwRecs, tableLookStyle = look))
            }

            // Parameter Estimates
            if (includeParameterEstimates) {
                val tCrit = ProbabilityDistributions.tCritical(dfE, cleanAlpha)
                val paramRecs = mutableListOf<PivotRecord>()
                for (d in 0 until p) {
                    val mse = (eMat[d * p + d] / dfE).coerceAtLeast(1e-12)
                    for (j in 0 until pDesign) {
                        val bVal = bMat[j * p + d]
                        val se = sqrt((mse * invXtX[j * pDesign + j]).coerceAtLeast(1e-18))
                        val tVal = bVal / se
                        val pVal = ProbabilityDistributions.pValueT(abs(tVal), dfE)
                        val t2 = tVal * tVal
                        val eta2 = t2 / (t2 + dfE)
                        paramRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay), "Parameter" to paramNames[j]),
                                metrics = buildMap {
                                    put("B", fmt3(bVal)); put("Std. Error", fmt3(se)); put("t", fmt3(tVal)); put("Sig.", ProbabilityDistributions.formatSig(pVal))
                                    put(ciPercentLabel(1.0 - cleanAlpha, "Lower"), fmt3(bVal - tCrit * se))
                                    put(ciPercentLabel(1.0 - cleanAlpha, "Upper"), fmt3(bVal + tCrit * se))
                                    if (includeEffectSize) put("Partial Eta²", fmt3(eta2))
                                }
                            )
                        )
                    }
                }
                if (paramRecs.isNotEmpty()) {
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Parameter Estimates",
                            title = "Parameter Estimates",
                            allDimensions = listOf("Dependent Variable", "Parameter"),
                            rowDimensions = listOf("Dependent Variable", "Parameter"),
                            colDimensions = emptyList(),
                            metricColumns = paramRecs.first().metrics.keys.toList(),
                            records = paramRecs,
                            tableLookStyle = look
                        )
                    )
                }
            }

            // Estimated Marginal Means (EM Means per factor, evaluated at covariate means & balanced 0 effect codes)
            if (includeEmMeans && fVars.isNotEmpty()) {
                val tCrit = ProbabilityDistributions.tCritical(dfE, cleanAlpha)
                val emRecs = mutableListOf<PivotRecord>()
                for (fIdx in fVars.indices) {
                    val fv = fVars[fIdx]
                    val lvls = factorLevels[fIdx]
                    val range = factorColRanges[fIdx]
                    for (lIdx in lvls.indices) {
                        val contrastVec = DoubleArray(pDesign)
                        contrastVec[0] = 1.0
                        for (cIdx in covVars.indices) contrastVec[1 + cIdx] = covMeans[cIdx]
                        if (lIdx < lvls.size - 1) contrastVec[range.first + lIdx] = 1.0
                        else for (col in range) contrastVec[col] = -1.0

                        // Variance factor c^T invXtX c
                        var cVar = 0.0
                        for (a in 0 until pDesign) {
                            var rowSum = 0.0
                            for (b in 0 until pDesign) rowSum += invXtX[a * pDesign + b] * contrastVec[b]
                            cVar += contrastVec[a] * rowSum
                        }
                        for (d in 0 until p) {
                            var pred = 0.0
                            for (j in 0 until pDesign) pred += contrastVec[j] * bMat[j * p + d]
                            val mse = (eMat[d * p + d] / dfE).coerceAtLeast(1e-12)
                            val se = sqrt((mse * cVar).coerceAtLeast(1e-18))
                            emRecs.add(
                                PivotRecord(
                                    dimensions = mapOf("Dependent Variable" to dvs[d].displayHeader(options.outputVarDisplay), "Factor" to fv.name, "Level" to fv.formatValue(lvls[lIdx], true)),
                                    metrics = mapOf(
                                        "Mean" to fmt3(pred),
                                        "Std. Error" to fmt3(se),
                                        ciPercentLabel(1.0 - cleanAlpha, "Lower") to fmt3(pred - tCrit * se),
                                        ciPercentLabel(1.0 - cleanAlpha, "Upper") to fmt3(pred + tCrit * se)
                                    )
                                )
                            )
                        }
                    }
                }
                if (emRecs.isNotEmpty()) {
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Estimated Marginal Means",
                            title = "Estimated Marginal Means",
                            allDimensions = listOf("Dependent Variable", "Factor", "Level"),
                            rowDimensions = listOf("Dependent Variable", "Factor", "Level"),
                            colDimensions = emptyList(),
                            metricColumns = emRecs.first().metrics.keys.toList(),
                            records = emRecs,
                            tableLookStyle = look
                        )
                    )
                }
            }

            Arrays.fill(tmpM, 0.0); Arrays.fill(symMatrix, 0.0); Arrays.fill(bMat, 0.0)
        } finally {
            Arrays.fill(xMat, 0.0); Arrays.fill(yMat, 0.0)
            Arrays.fill(xtx, 0.0); Arrays.fill(xty, 0.0); Arrays.fill(yty, 0.0)
            Arrays.fill(eMat, 0.0); Arrays.fill(invSqrtE, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "GLM Multivariate (MANOVA)", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 4. GLM REPEATED MEASURES ANOVA (1 or 2 Within Factors + ANCOVA + Contrasts)
    // -------------------------------------------------------------------------
    private fun orthonormalHelmertBasis(levels: Int): DoubleArray {
        val m = levels - 1
        val out = DoubleArray(m * levels)
        for (i in 0 until m) {
            val r = levels - i
            val norm = sqrt((r * (r - 1)).toDouble())
            out[i * levels + i] = (r - 1) / norm
            for (j in i + 1 until levels) out[i * levels + j] = -1.0 / norm
        }
        return out
    }

    private fun orthonormalPolyBasis(levels: Int): List<Pair<String, DoubleArray>> {
        val m = levels - 1
        val names = listOf("Linear", "Quadratic", "Cubic")
        val basis = ArrayList<DoubleArray>(m)
        val rawMean = DoubleArray(levels) { 1.0 / sqrt(levels.toDouble()) }
        for (deg in 1..m) {
            val v = DoubleArray(levels) { idx -> (idx - 0.5 * (levels - 1)).pow(deg) }
            // Orthogonalize against constant and prior vectors (Gram-Schmidt)
            val dot0 = (0 until levels).sumOf { v[it] * rawMean[it] }
            for (i in 0 until levels) v[i] -= dot0 * rawMean[i]
            for (prev in basis) {
                val dotP = (0 until levels).sumOf { v[it] * prev[it] }
                for (i in 0 until levels) v[i] -= dotP * prev[i]
            }
            val nrm = sqrt(v.sumOf { it * it }).coerceAtLeast(1e-12)
            for (i in 0 until levels) v[i] /= nrm
            val lbl = names.getOrElse(deg - 1) { "Order $deg" }
            basis.add(v)
            if (deg == 1 || deg == 2 || deg == 3 || basis.size == m) {
                // Keep all degrees up to m; naming handles higher orders cleanly
            }
        }
        return basis.mapIndexed { idx, arr -> names.getOrElse(idx) { "Order ${idx + 1}" } to arr }
    }

    private fun kroneckerRows(aRows: Array<DoubleArray>, bRows: Array<DoubleArray>): Array<DoubleArray> {
        val res = ArrayList<DoubleArray>(aRows.size * bRows.size)
        for (a in aRows) {
            for (b in bRows) {
                val prod = DoubleArray(a.size * b.size)
                for (i in a.indices) for (j in b.indices) prod[i * b.size + j] = a[i] * b[j]
                res.add(prod)
            }
        }
        return res.toTypedArray()
    }

    fun runRepeatedMeasuresAnova(
        dataset: Dataset,
        withinFactorName: String,
        withinVars: List<String>,
        betweenFactorName: String?,
        alpha: Double? = null,
        includeDescriptives: Boolean = true,
        includeEffectSize: Boolean = true,
        includeObservedPower: Boolean = true,
        includePairwiseBonferroni: Boolean = false,
        options: AppOptions,
        syntaxUsed: String,
        secondWithinFactorName: String? = null,
        secondWithinLevels: Int = 0,
        covariateNames: List<String> = emptyList(),
        includeWithinContrasts: Boolean = false
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val wVars = withinVars.mapNotNull { dataset.getVariable(it) }
        val bFactor = betweenFactorName?.let { dataset.getVariable(it) }
        val covVars = covariateNames.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { cv -> cv.name != bFactor?.name && wVars.none { it.name == cv.name } }
        val activeRows = dataset.activeCases()
        val k = wVars.size
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "GLM Repeated Measures"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val useTwoWithin = !secondWithinFactorName.isNullOrBlank() && secondWithinLevels >= 2 && k >= 4 && k % secondWithinLevels == 0 && (k / secondWithinLevels) >= 2
        val aLevels = if (useTwoWithin) k / secondWithinLevels else k
        val bLevels = if (useTwoWithin) secondWithinLevels else 1

        if (k < 2) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select at least 2 repeated-measure timepoint variables."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }
        if (!secondWithinFactorName.isNullOrBlank() && secondWithinLevels >= 2 && !useTwoWithin) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "For 2 within-subjects factors, number of variables ($k) must equal Factor1_Levels x $secondWithinLevels (at least 2x2)."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }

        val estRmMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeRows.size, k + covVars.size + 2, 18.0) +
            k.toLong() * k.toLong() * 48L
        if (!MemoryResourceGuard.canSafelyAllocate(estRmMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Repeated Measures Memory Guard",
                    body = "Matrix size (${activeRows.size} cases x $k timepoints) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Filter cases or reduce timepoints."
                )
            )
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }

        data class RmCase(val y: DoubleArray, val groupKey: String, val covs: DoubleArray)
        val allCases = ArrayList<RmCase>(activeRows.size)
        val tmpY = DoubleArray(k)
        val tmpC = DoubleArray(covVars.size)
        try {
            var rScanIdx = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(rScanIdx++)
                val grpKey = if (bFactor != null) {
                    val rawG = r[bFactor.name]
                    if (bFactor.isMissingValue(rawG) || rawG.isNullOrBlank()) continue
                    rawG.trim()
                } else "All"
                var ok = true
                for (j in 0 until k) {
                    val yr = r[wVars[j].name]
                    if (wVars[j].isMissingValue(yr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(yr)
                    if (d == null) { ok = false; break }
                    tmpY[j] = d
                }
                if (!ok) continue
                for (c in covVars.indices) {
                    val cr = r[covVars[c].name]
                    if (covVars[c].isMissingValue(cr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(cr)
                    if (d == null) { ok = false; break }
                    tmpC[c] = d
                }
                if (ok) allCases.add(RmCase(tmpY.copyOf(), grpKey, tmpC.copyOf()))
            }
        } finally {
            Arrays.fill(tmpY, 0.0)
            Arrays.fill(tmpC, 0.0)
        }

        val groupKeys = if (bFactor != null) allCases.map { it.groupKey }.distinct().sorted() else listOf("All")
        val gCount = groupKeys.size
        val n = allCases.size
        val pBtw = 1 + covVars.size + if (bFactor != null && gCount >= 2) (gCount - 1) else 0
        if (n <= pBtw + 1) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid complete cases (N=$n) for $pBtw between-subjects parameters."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }

        val covMeans = DoubleArray(covVars.size)
        for (c in allCases) for (j in covVars.indices) covMeans[j] += c.covs[j]
        for (j in covVars.indices) covMeans[j] /= n

        // Between-subjects effect-coded design matrix X_btw (n x pBtw)
        val xBtw = DoubleArray(n * pBtw)
        for (i in 0 until n) {
            val c = allCases[i]
            val off = i * pBtw
            xBtw[off] = 1.0
            var col = 1
            for (j in covVars.indices) xBtw[off + col++] = c.covs[j] - covMeans[j]
            if (bFactor != null && gCount >= 2) {
                val gIdx = groupKeys.indexOf(c.groupKey)
                if (gIdx in 0 until gCount - 1) xBtw[off + col + gIdx] = 1.0
                else if (gIdx == gCount - 1) for (u in 0 until gCount - 1) xBtw[off + col + u] = -1.0
            }
        }
        val xtxBtw = DoubleArray(pBtw * pBtw)
        for (i in 0 until n) {
            val off = i * pBtw
            for (a in 0 until pBtw) for (b in a until pBtw) xtxBtw[a * pBtw + b] += xBtw[off + a] * xBtw[off + b]
        }
        for (a in 0 until pBtw) for (b in 0 until a) xtxBtw[a * pBtw + b] = xtxBtw[b * pBtw + a]
        val invXtXBtw = ProbabilityDistributions.invertMatrix(xtxBtw, pBtw)
        if (invXtXBtw == null) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Between-subjects design matrix is singular (empty cells or collinear covariates)."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }

        val dfSubjErr = (n - pBtw).toDouble().coerceAtLeast(1.0)
        val timeMeans = DoubleArray(k)
        val descRecs = mutableListOf<PivotRecord>()

        try {
            for (j in 0 until k) {
                val m = allCases.sumOf { it.y[j] } / n
                timeMeans[j] = m
                val ss = allCases.sumOf { (it.y[j] - m).pow(2) }
                descRecs.add(PivotRecord(mapOf("Measure" to wVars[j].displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(m), "Std. Deviation" to fmt3(sqrt(ss / (n - 1))), "N" to "$n")))
            }

            if (includeDescriptives) {
                nodes.add(OutputNode.PivotTableNode(label = "Descriptive Statistics", title = "Descriptive Statistics (Repeated Measures)", allDimensions = listOf("Measure"), rowDimensions = listOf("Measure"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Deviation", "N"), records = descRecs, tableLookStyle = look))
            }

            // Build orthonormal contrast subspaces for each within-subject term
            data class WithinTerm(val name: String, val rows: Array<DoubleArray>)
            val withinTerms = if (useTwoWithin) {
                val pAFlat = orthonormalHelmertBasis(aLevels)
                val pA = Array(aLevels - 1) { r -> DoubleArray(aLevels) { c -> pAFlat[r * aLevels + c] } }
                val uA = arrayOf(DoubleArray(aLevels) { 1.0 / sqrt(aLevels.toDouble()) })
                val pBFlat = orthonormalHelmertBasis(bLevels)
                val pB = Array(bLevels - 1) { r -> DoubleArray(bLevels) { c -> pBFlat[r * bLevels + c] } }
                val uB = arrayOf(DoubleArray(bLevels) { 1.0 / sqrt(bLevels.toDouble()) })
                listOf(
                    WithinTerm(withinFactorName, kroneckerRows(pA, uB)),
                    WithinTerm(secondWithinFactorName!!, kroneckerRows(uA, pB)),
                    WithinTerm("$withinFactorName * $secondWithinFactorName", kroneckerRows(pA, pB))
                )
            } else {
                val cFlat = orthonormalHelmertBasis(k)
                val rows = Array(k - 1) { r -> DoubleArray(k) { c -> cFlat[r * k + c] } }
                listOf(WithinTerm(withinFactorName, rows))
            }

            // Helper to run Type III within-subjects GLM on an orthonormal contrast subspace C (m x k)
            fun solveContrast(cRows: Array<DoubleArray>): Triple<DoubleArray, DoubleArray, DoubleArray> {
                val m = cRows.size
                // Z (n x m) = Y * C^T
                val zMat = DoubleArray(n * m)
                val xtz = DoubleArray(pBtw * m)
                val ztz = DoubleArray(m * m)
                for (i in 0 until n) {
                    val y = allCases[i].y
                    val zOff = i * m
                    for (a in 0 until m) {
                        var s = 0.0
                        for (j in 0 until k) s += y[j] * cRows[a][j]
                        zMat[zOff + a] = s
                    }
                    val xOff = i * pBtw
                    for (pIdx in 0 until pBtw) for (a in 0 until m) xtz[pIdx * m + a] += xBtw[xOff + pIdx] * zMat[zOff + a]
                    for (a in 0 until m) for (b in a until m) ztz[a * m + b] += zMat[zOff + a] * zMat[zOff + b]
                }
                for (a in 0 until m) for (b in 0 until a) ztz[a * m + b] = ztz[b * m + a]
                val bZ = DoubleArray(pBtw * m)
                for (a in 0 until pBtw) for (d in 0 until m) {
                    var s = 0.0; for (c in 0 until pBtw) s += invXtXBtw[a * pBtw + c] * xtz[c * m + d]; bZ[a * m + d] = s
                }
                val eZ = DoubleArray(m * m)
                for (a in 0 until m) for (b in a until m) {
                    var fit = 0.0; for (c in 0 until pBtw) fit += bZ[c * m + a] * xtz[c * m + b]
                    eZ[a * m + b] = (ztz[a * m + b] - fit).let { if (a == b) it.coerceAtLeast(1e-12) else it }
                    eZ[b * m + a] = eZ[a * m + b]
                }
                Arrays.fill(zMat, 0.0); Arrays.fill(xtz, 0.0); Arrays.fill(ztz, 0.0)
                return Triple(bZ, eZ, DoubleArray(1) { m.toDouble() })
            }

            fun ssForBetweenCols(bZ: DoubleArray, cols: IntArray, m: Int): Double {
                val q = cols.size
                val subInv = DoubleArray(q * q)
                for (a in 0 until q) for (b in 0 until q) subInv[a * q + b] = invXtXBtw[cols[a] * pBtw + cols[b]]
                val invSub = ProbabilityDistributions.invertMatrix(subInv, q) ?: return 0.0
                var tr = 0.0
                for (d in 0 until m) {
                    for (u in 0 until q) for (v in 0 until q) tr += bZ[cols[u] * m + d] * invSub[u * q + v] * bZ[cols[v] * m + d]
                }
                return tr.coerceAtLeast(0.0)
            }

            val mauchlyRecs = mutableListOf<PivotRecord>()
            val withinRecs = mutableListOf<PivotRecord>()

            for (term in withinTerms) {
                val m = term.rows.size
                val (bZ, eZ, _) = solveContrast(term.rows)
                val sCov = DoubleArray(m * m) { i -> eZ[i] / dfSubjErr }
                val (eigS, _) = ProbabilityDistributions.jacobiEigenSymmetric(sCov, m)
                val trS = eigS.sumOf { max(0.0, it) }.coerceAtLeast(1e-12)
                val trS2 = eigS.sumOf { max(0.0, it).pow(2) }.coerceAtLeast(1e-12)
                val detS = eigS.fold(1.0) { acc, v -> acc * max(1e-12, v) }

                val wMauchly = if (m == 1) 1.0 else (detS / (trS / m).pow(m)).coerceIn(0.0, 1.0)
                val fM = (2.0 * m * m + m + 2.0) / (6.0 * m)
                val mauchlyDf = (0.5 * m * (m + 1) - 1.0).coerceAtLeast(1.0)
                val mauchlyChi = if (m == 1) 0.0 else -((dfSubjErr) - fM) * ln(max(1e-12, wMauchly))
                val mauchlySig = if (m == 1) 1.0 else ProbabilityDistributions.pValueChiSquare(mauchlyChi.coerceAtLeast(0.0), mauchlyDf)
                val epsGG = if (m == 1) 1.0 else ((trS * trS) / (m * trS2)).coerceIn(1.0 / m, 1.0)
                val epsHF = if (m == 1) 1.0 else (((n * m * epsGG - 2.0) / (m * (n - 1.0 - m * epsGG))).coerceIn(epsGG, 1.0))
                val epsLB = 1.0 / m

                mauchlyRecs.add(
                    PivotRecord(
                        mapOf("Within Subjects Effect" to term.name),
                        mapOf(
                            "Mauchly's W" to fmt3(wMauchly),
                            "Approx. Chi-Square" to fmt3(mauchlyChi),
                            "df" to "${mauchlyDf.toInt()}",
                            "Sig." to if (m == 1) "." else ProbabilityDistributions.formatSig(mauchlySig),
                            "Greenhouse-Geisser" to fmt3(epsGG),
                            "Huynh-Feldt" to fmt3(epsHF),
                            "Lower-bound" to fmt3(epsLB)
                        )
                    )
                )

                var ssErrTerm = 0.0
                for (a in 0 until m) ssErrTerm += eZ[a * m + a]
                val ssErrSafe = ssErrTerm.coerceAtLeast(1e-12)
                val dfT = m.toDouble()
                val dfE = (dfSubjErr * m).coerceAtLeast(1.0)

                // Within effect main / interaction term (Intercept row of Z)
                val ssTerm = ssForBetweenCols(bZ, intArrayOf(0), m)
                fun addWithinEffectRows(sourceLabel: String, ssH: Double, dfHBase: Double) {
                    val fVal = (ssH / dfHBase) / (ssErrSafe / dfE)
                    val eta = ssH / (ssH + ssErrSafe)
                    listOf(
                        Triple("Sphericity Assumed", dfHBase, dfE),
                        Triple("Greenhouse-Geisser", dfHBase * epsGG, dfE * epsGG),
                        Triple("Huynh-Feldt", dfHBase * epsHF, dfE * epsHF),
                        Triple("Lower-bound", dfHBase * epsLB, dfE * epsLB)
                    ).forEach { (corrName, d1, d2) ->
                        val ms1 = ssH / d1.coerceAtLeast(1e-6)
                        val p = ProbabilityDistributions.pValueF(fVal, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0))
                        withinRecs.add(
                            PivotRecord(
                                dimensions = mapOf("Source" to sourceLabel, "Correction" to corrName),
                                metrics = buildMap {
                                    put("Type III SS", fmt3(ssH)); put("df", fmt2(d1)); put("Mean Square", fmt3(ms1))
                                    put("F", fmt3(fVal)); put("Sig.", ProbabilityDistributions.formatSig(p))
                                    if (includeEffectSize) put("Partial Eta²", fmt3(eta))
                                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fVal, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0), cleanAlpha)))
                                    put("Decision (α)", decisionLabel(p, cleanAlpha))
                                }
                            )
                        )
                    }
                }

                addWithinEffectRows(term.name, ssTerm, dfT)
                for (cIdx in covVars.indices) {
                    val ssCovInt = ssForBetweenCols(bZ, intArrayOf(1 + cIdx), m)
                    addWithinEffectRows("${term.name} * ${covVars[cIdx].name}", ssCovInt, dfT)
                }
                if (bFactor != null && gCount >= 2) {
                    val btwCols = (1 + covVars.size until pBtw).toList().toIntArray()
                    val ssBtwInt = ssForBetweenCols(bZ, btwCols, m)
                    addWithinEffectRows("${term.name} * ${bFactor.name}", ssBtwInt, (gCount - 1) * dfT)
                }

                withinRecs.add(PivotRecord(mapOf("Source" to "Error(${term.name})", "Correction" to "Sphericity Assumed"), buildMap {
                    put("Type III SS", fmt3(ssErrSafe)); put("df", fmt2(dfE)); put("Mean Square", fmt3(ssErrSafe / dfE)); put("F", ""); put("Sig.", "")
                    if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
                }))
                withinRecs.add(PivotRecord(mapOf("Source" to "Error(${term.name})", "Correction" to "Greenhouse-Geisser"), buildMap {
                    put("Type III SS", fmt3(ssErrSafe)); put("df", fmt2(dfE * epsGG)); put("Mean Square", fmt3(ssErrSafe / (dfE * epsGG))); put("F", ""); put("Sig.", "")
                    if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
                }))
                Arrays.fill(bZ, 0.0); Arrays.fill(eZ, 0.0); Arrays.fill(sCov, 0.0)
            }

            nodes.add(OutputNode.PivotTableNode(label = "Mauchly's Test of Sphericity", title = "Mauchly's Test of Sphericity", allDimensions = listOf("Within Subjects Effect"), rowDimensions = listOf("Within Subjects Effect"), colDimensions = emptyList(), metricColumns = listOf("Mauchly's W", "Approx. Chi-Square", "df", "Sig.", "Greenhouse-Geisser", "Huynh-Feldt", "Lower-bound"), records = mauchlyRecs, tableLookStyle = look))
            val withinCols = withinRecs.first().metrics.keys.toList()
            nodes.add(OutputNode.PivotTableNode(label = "Tests of Within-Subjects Effects", title = "Tests of Within-Subjects Effects", allDimensions = listOf("Source", "Correction"), rowDimensions = listOf("Source", "Correction"), colDimensions = emptyList(), metricColumns = withinCols, records = withinRecs, tableLookStyle = look))

            // Tests of Within-Subjects Contrasts (Polynomial Linear/Quadratic/Cubic...)
            if (includeWithinContrasts) {
                val contrastRecs = mutableListOf<PivotRecord>()
                fun evalContrast1D(sourceLabel: String, contrastLabel: String, cVec: DoubleArray) {
                    val (bZ, eZ, _) = solveContrast(arrayOf(cVec))
                    val ssErrC = eZ[0].coerceAtLeast(1e-12)
                    val msErrC = ssErrC / dfSubjErr
                    val ssH = ssForBetweenCols(bZ, intArrayOf(0), 1)
                    val fV = ssH / msErrC
                    val pV = ProbabilityDistributions.pValueF(fV, 1.0, dfSubjErr)
                    val eta = ssH / (ssH + ssErrC)
                    contrastRecs.add(
                        PivotRecord(
                            mapOf("Source" to sourceLabel, "Contrast" to contrastLabel),
                            buildMap {
                                put("Type III SS", fmt3(ssH)); put("df", "1"); put("Mean Square", fmt3(ssH))
                                put("F", fmt3(fV)); put("Sig.", ProbabilityDistributions.formatSig(pV))
                                if (includeEffectSize) put("Partial Eta²", fmt3(eta))
                                if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fV, 1.0, dfSubjErr, cleanAlpha)))
                            }
                        )
                    )
                    if (bFactor != null && gCount >= 2) {
                        val btwCols = (1 + covVars.size until pBtw).toList().toIntArray()
                        val ssInt = ssForBetweenCols(bZ, btwCols, 1)
                        val dfInt = (gCount - 1).toDouble()
                        val msInt = ssInt / dfInt
                        val fI = msInt / msErrC
                        val pI = ProbabilityDistributions.pValueF(fI, dfInt, dfSubjErr)
                        contrastRecs.add(
                            PivotRecord(
                                mapOf("Source" to "$sourceLabel * ${bFactor.name}", "Contrast" to contrastLabel),
                                buildMap {
                                    put("Type III SS", fmt3(ssInt)); put("df", "${dfInt.toInt()}"); put("Mean Square", fmt3(msInt))
                                    put("F", fmt3(fI)); put("Sig.", ProbabilityDistributions.formatSig(pI))
                                    if (includeEffectSize) put("Partial Eta²", fmt3(ssInt / (ssInt + ssErrC)))
                                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fI, dfInt, dfSubjErr, cleanAlpha)))
                                }
                            )
                        )
                    }
                    contrastRecs.add(
                        PivotRecord(
                            mapOf("Source" to "Error($sourceLabel)", "Contrast" to contrastLabel),
                            buildMap {
                                put("Type III SS", fmt3(ssErrC)); put("df", "${dfSubjErr.toInt()}"); put("Mean Square", fmt3(msErrC))
                                put("F", ""); put("Sig.", "")
                                if (includeEffectSize) put("Partial Eta²", "")
                                if (includeObservedPower) put("Observed Power", "")
                            }
                        )
                    )
                    Arrays.fill(bZ, 0.0); Arrays.fill(eZ, 0.0)
                }

                val polyA = orthonormalPolyBasis(aLevels)
                if (!useTwoWithin) {
                    polyA.forEach { (cName, aVec) -> evalContrast1D(withinFactorName, cName, aVec) }
                } else {
                    val uA = DoubleArray(aLevels) { 1.0 / sqrt(aLevels.toDouble()) }
                    val uB = DoubleArray(bLevels) { 1.0 / sqrt(bLevels.toDouble()) }
                    val polyB = orthonormalPolyBasis(bLevels)
                    polyA.forEach { (cName, aVec) ->
                        val full = kroneckerRows(arrayOf(aVec), arrayOf(uB)).first()
                        evalContrast1D(withinFactorName, cName, full)
                    }
                    polyB.forEach { (cName, bVec) ->
                        val full = kroneckerRows(arrayOf(uA), arrayOf(bVec)).first()
                        evalContrast1D(secondWithinFactorName!!, cName, full)
                    }
                    polyA.forEach { (aName, aVec) ->
                        polyB.forEach { (bName, bVec) ->
                            val full = kroneckerRows(arrayOf(aVec), arrayOf(bVec)).first()
                            evalContrast1D("$withinFactorName * ${secondWithinFactorName!!}", "$aName * $bName", full)
                        }
                    }
                }
                if (contrastRecs.isNotEmpty()) {
                    nodes.add(
                        OutputNode.PivotTableNode(
                            label = "Tests of Within-Subjects Contrasts",
                            title = "Tests of Within-Subjects Contrasts (Polynomial)",
                            allDimensions = listOf("Source", "Contrast"),
                            rowDimensions = listOf("Source", "Contrast"),
                            colDimensions = emptyList(),
                            metricColumns = contrastRecs.first().metrics.keys.toList(),
                            records = contrastRecs,
                            tableLookStyle = look
                        )
                    )
                }
            }

            // Between-Subjects Effects (Intercept, Covariates, Between Factor, Error)
            if ((bFactor != null && gCount >= 2) || covVars.isNotEmpty()) {
                val uMean = arrayOf(DoubleArray(k) { 1.0 / sqrt(k.toDouble()) })
                val (bZ, eZ, _) = solveContrast(uMean)
                val ssSubjErr = eZ[0].coerceAtLeast(1e-12)
                val msSubjErr = ssSubjErr / dfSubjErr
                val btwRecs = mutableListOf<PivotRecord>()
                fun addBtwRow(src: String, cols: IntArray) {
                    val ssH = ssForBetweenCols(bZ, cols, 1)
                    val dfH = cols.size.toDouble()
                    val msH = ssH / dfH
                    val fH = msH / msSubjErr
                    val pH = ProbabilityDistributions.pValueF(fH, dfH, dfSubjErr)
                    val eta = ssH / (ssH + ssSubjErr)
                    btwRecs.add(
                        PivotRecord(
                            mapOf("Source" to src),
                            buildMap {
                                put("Type III SS", fmt3(ssH)); put("df", "${dfH.toInt()}"); put("Mean Square", fmt3(msH))
                                put("F", fmt3(fH)); put("Sig.", ProbabilityDistributions.formatSig(pH))
                                if (includeEffectSize) put("Partial Eta²", fmt3(eta))
                                if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fH, dfH, dfSubjErr, cleanAlpha)))
                                put("Decision (α)", decisionLabel(pH, cleanAlpha))
                            }
                        )
                    )
                }
                addBtwRow("Intercept", intArrayOf(0))
                for (cIdx in covVars.indices) addBtwRow(covVars[cIdx].name, intArrayOf(1 + cIdx))
                if (bFactor != null && gCount >= 2) {
                    addBtwRow(bFactor.name, (1 + covVars.size until pBtw).toList().toIntArray())
                }
                btwRecs.add(
                    PivotRecord(
                        mapOf("Source" to "Error"),
                        buildMap {
                            put("Type III SS", fmt3(ssSubjErr)); put("df", "${dfSubjErr.toInt()}"); put("Mean Square", fmt3(msSubjErr))
                            put("F", ""); put("Sig.", ""); if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
                        }
                    )
                )
                nodes.add(OutputNode.PivotTableNode(label = "Tests of Between-Subjects Effects", title = "Tests of Between-Subjects Effects", allDimensions = listOf("Source"), rowDimensions = listOf("Source"), colDimensions = emptyList(), metricColumns = btwRecs.first().metrics.keys.toList(), records = btwRecs, tableLookStyle = look))
                Arrays.fill(bZ, 0.0); Arrays.fill(eZ, 0.0)
            }

            if (includePairwiseBonferroni) {
                val pwRecs = mutableListOf<PivotRecord>()
                val numPairs = (k * (k - 1) / 2).coerceAtLeast(1)
                for (i in 0 until k) {
                    for (j in 0 until k) {
                        if (i == j) continue
                        val diffs = DoubleArray(n) { rIdx -> allCases[rIdx].y[i] - allCases[rIdx].y[j] }
                        val md = diffs.average()
                        var ssd = 0.0; for (d in diffs) ssd += (d - md) * (d - md)
                        val se = sqrt((ssd / (n - 1).coerceAtLeast(1)) / n).coerceAtLeast(1e-12)
                        val tP = abs(md) / se
                        val rawP = ProbabilityDistributions.pValueT(tP, (n - 1).toDouble())
                        val adjP = (rawP * numPairs).coerceAtMost(1.0)
                        val tCritBonf = ProbabilityDistributions.tCritical((n - 1).toDouble(), cleanAlpha / numPairs)
                        val star = if (adjP < cleanAlpha) "*" else ""
                        pwRecs.add(
                            PivotRecord(
                                mapOf("(I) Measure" to wVars[i].name, "(J) Measure" to wVars[j].name),
                                mapOf("Mean Diff. (I-J)" to "${fmt3(md)}$star", "Std. Error" to fmt3(se), "Sig. (Bonferroni)" to ProbabilityDistributions.formatSig(adjP), "CI Lower" to fmt3(md - tCritBonf * se), "CI Upper" to fmt3(md + tCritBonf * se))
                            )
                        )
                        Arrays.fill(diffs, 0.0)
                    }
                }
                nodes.add(OutputNode.PivotTableNode(label = "Pairwise Comparisons ($withinFactorName)", title = "Pairwise Comparisons (Bonferroni Adjusted)", allDimensions = listOf("(I) Measure", "(J) Measure"), rowDimensions = listOf("(I) Measure", "(J) Measure"), colDimensions = emptyList(), metricColumns = listOf("Mean Diff. (I-J)", "Std. Error", "Sig. (Bonferroni)", "CI Lower", "CI Upper"), records = pwRecs, tableLookStyle = look))
            }

            // Profile Line Chart (2-way Within interaction OR Within x Between-Subjects series)
            if (useTwoWithin) {
                val profSeries = (0 until bLevels).map { bIdx ->
                    val vals = (0 until aLevels).map { aIdx -> timeMeans[aIdx * bLevels + bIdx] }
                    ChartBarSeries("${secondWithinFactorName} ${bIdx + 1}", vals)
                }
                nodes.add(
                    OutputNode.ChartNode(
                        label = "Profile Plot ($withinFactorName * $secondWithinFactorName)",
                        chartSpec = ChartSpec(
                            chartType = ChartType.LINE,
                            title = "Profile Plot: $withinFactorName * $secondWithinFactorName",
                            xAxisLabel = withinFactorName,
                            yAxisLabel = "Estimated Marginal Mean",
                            categories = (1..aLevels).map { "$withinFactorName $it" },
                            series = profSeries
                        )
                    )
                )
            } else {
                val profileSeries = groupKeys.map { gKey ->
                    val gRows = allCases.filter { it.groupKey == gKey }
                    val gLbl = if (bFactor != null) bFactor.formatValue(gKey, true) else "Estimated Marginal Mean"
                    val vals = (0 until k).map { j -> gRows.map { it.y[j] }.average() }
                    ChartBarSeries(gLbl, vals)
                }
                nodes.add(
                    OutputNode.ChartNode(
                        label = "Profile Plot ($withinFactorName)",
                        chartSpec = ChartSpec(
                            chartType = ChartType.LINE,
                            title = "Profile Plot: Estimated Marginal Means",
                            xAxisLabel = withinFactorName,
                            yAxisLabel = "Estimated Marginal Mean",
                            categories = wVars.map { it.name },
                            series = profileSeries
                        )
                    )
                )
            }
        } finally {
            allCases.forEach { Arrays.fill(it.y, 0.0); Arrays.fill(it.covs, 0.0) }
            Arrays.fill(timeMeans, 0.0); Arrays.fill(xBtw, 0.0); Arrays.fill(xtxBtw, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "GLM Repeated Measures", nodes = nodes)
    }

    private fun fmt1(v: Double) = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = com.example.model.formatCleanDecimal(v, 3)
}

