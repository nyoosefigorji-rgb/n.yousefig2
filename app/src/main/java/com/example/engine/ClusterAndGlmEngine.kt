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
    // 3. GLM MULTIVARIATE — MANOVA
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
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val dvs = depVars.mapNotNull { dataset.getVariable(it) }
        val fv = dataset.getVariable(factorVarName)
        val activeRows = dataset.activeCases()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "General Linear Model (Multivariate)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val p = dvs.size
        if (p < 2 || fv == null) {
            nodes.add(OutputNode.TextNode(title = "MANOVA Warning", body = "Select at least 2 Dependent Variables and 1 Fixed Factor."))
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }
        val estManovaMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeRows.size, p + 1, 18.0) +
            p.toLong() * p.toLong() * 48L
        if (!MemoryResourceGuard.canSafelyAllocate(estManovaMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "MANOVA Memory Guard",
                    body = "Matrix size (${activeRows.size} cases x $p dependent variables) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Filter cases or reduce variables."
                )
            )
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        val grouped = linkedMapOf<String, MutableList<DoubleArray>>()
        val tmp = DoubleArray(p)
        try {
            var rPos = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(rPos++)
                val fr = r[fv.name]
                if (fv.isMissingValue(fr)) continue
                var ok = true
                for (j in 0 until p) {
                    val yr = r[dvs[j].name]
                    if (dvs[j].isMissingValue(yr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(yr)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) grouped.getOrPut(fr.orEmpty().trim()) { mutableListOf() }.add(tmp.copyOf())
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }

        val groups = grouped.entries.sortedBy { it.key }.filter { it.value.size >= 2 }
        val gCount = groups.size
        if (gCount < 2) {
            nodes.add(OutputNode.TextNode(title = "MANOVA Error", body = "Factor must have at least 2 groups with >= 2 valid observations each."))
            return OutputSection(title = "GLM Multivariate", nodes = nodes)
        }

        val nTotal = groups.sumOf { it.value.size }
        val grandMean = DoubleArray(p)
        val grpMeans = Array(gCount) { DoubleArray(p) }
        val hMat = DoubleArray(p * p) // Hypothesis SSCP
        val eMat = DoubleArray(p * p) // Error SSCP
        val descRecs = mutableListOf<PivotRecord>()

        try {
            groups.forEachIndexed { gIdx, (gKey, list) ->
                val gLbl = fv.formatValue(gKey, true)
                for (row in list) for (j in 0 until p) {
                    grpMeans[gIdx][j] += row[j]
                    grandMean[j] += row[j]
                }
                for (j in 0 until p) grpMeans[gIdx][j] /= list.size
            }
            for (j in 0 until p) grandMean[j] /= nTotal

            // Error SSCP (within) and Hypothesis SSCP (between)
            val pooledCov = DoubleArray(p * p)
            var boxLogDetSum = 0.0
            groups.forEachIndexed { gIdx, (gKey, list) ->
                val ng = list.size
                val gLbl = fv.formatValue(gKey, true)
                val gCov = DoubleArray(p * p)
                for (row in list) {
                    for (a in 0 until p) {
                        val da = row[a] - grpMeans[gIdx][a]
                        for (b in a until p) {
                            val prod = da * (row[b] - grpMeans[gIdx][b])
                            eMat[a * p + b] += prod
                            gCov[a * p + b] += prod
                        }
                    }
                }
                for (a in 0 until p) {
                    for (b in 0 until a) {
                        gCov[a * p + b] = gCov[b * p + a]
                    }
                    val sd = sqrt((gCov[a * p + a] / (ng - 1)).coerceAtLeast(0.0))
                    descRecs.add(PivotRecord(mapOf("Dependent" to dvs[a].name, "Group" to gLbl), mapOf("Mean" to fmt3(grpMeans[gIdx][a]), "Std. Dev." to fmt3(sd), "N" to "$ng")))
                }
                for (i in gCov.indices) gCov[i] /= (ng - 1)
                val detG = ProbabilityDistributions.determinant(gCov, p).coerceAtLeast(1e-18)
                boxLogDetSum += (ng - 1) * ln(detG)
                Arrays.fill(gCov, 0.0)

                for (a in 0 until p) {
                    val da = grpMeans[gIdx][a] - grandMean[a]
                    for (b in a until p) hMat[a * p + b] += ng * da * (grpMeans[gIdx][b] - grandMean[b])
                }
            }
            for (a in 0 until p) for (b in 0 until a) {
                eMat[a * p + b] = eMat[b * p + a]
                hMat[a * p + b] = hMat[b * p + a]
            }
            val dfH = (gCount - 1).toDouble()
            val dfE = (nTotal - gCount).toDouble()
            for (i in pooledCov.indices) pooledCov[i] = eMat[i] / dfE

            // Box's M Test
            val detPooled = ProbabilityDistributions.determinant(pooledCov, p).coerceAtLeast(1e-18)
            val boxM = (dfE * ln(detPooled) - boxLogDetSum).coerceAtLeast(0.0)
            val sumInvDf = groups.sumOf { 1.0 / (it.value.size - 1) } - 1.0 / dfE
            val c1 = sumInvDf * (2.0 * p * p + 3.0 * p - 1.0) / (6.0 * (p + 1) * (gCount - 1)).coerceAtLeast(1.0)
            val boxChi = boxM * (1.0 - c1)
            val boxDf = 0.5 * p * (p + 1) * (gCount - 1)
            val boxP = ProbabilityDistributions.pValueChiSquare(boxChi.coerceAtLeast(0.0), boxDf)
            val boxF = boxChi / boxDf.coerceAtLeast(1.0)

            // Multivariate Tests via eigenvalues of E^-1 * H (symmetric generalized form E^-1/2 H E^-1/2)
            val (eigE, vecE) = ProbabilityDistributions.jacobiEigenSymmetric(eMat, p)
            val invSqrtE = DoubleArray(p * p)
            val symMatrix = DoubleArray(p * p)
            val tmpM = DoubleArray(p * p)
            for (i in 0 until p) {
                for (j in 0 until p) {
                    var s = 0.0
                    for (c in 0 until p) {
                        val invS = 1.0 / sqrt(eigE[c].coerceAtLeast(1e-10))
                        s += vecE[i * p + c] * invS * vecE[j * p + c]
                    }
                    invSqrtE[i * p + j] = s
                }
            }
            // tmpM = invSqrtE * H; symMatrix = tmpM * invSqrtE
            for (i in 0 until p) for (j in 0 until p) {
                var s = 0.0; for (c in 0 until p) s += invSqrtE[i * p + c] * hMat[c * p + j]; tmpM[i * p + j] = s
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

            val sRank = min(p, gCount - 1).toDouble()
            // Pillai F approximation
            val mParam = 0.5 * (abs(p - (gCount - 1)) - 1.0)
            val nParam = 0.5 * (dfE - p - 1.0)
            val fPillai = ((2.0 * nParam + sRank + 1.0) / (2.0 * mParam + sRank + 1.0)) * (pillai / (sRank - pillai).coerceAtLeast(1e-9))
            val df1P = sRank * (2.0 * mParam + sRank + 1.0)
            val df2P = sRank * (2.0 * nParam + sRank + 1.0)
            val sigPillai = ProbabilityDistributions.pValueF(fPillai, df1P, df2P)

            // Rao's F approximation for Wilks' Lambda
            val wDf1 = (p * dfH)
            val tDen = (p * p + dfH * dfH - 5.0).coerceAtLeast(1.0)
            val tParam = if (p * p * dfH * dfH > 4.0) sqrt((p * p * dfH * dfH - 4.0) / tDen) else 1.0
            val rParam = dfE - 0.5 * (p - dfH + 1.0)
            val wDf2 = rParam * tParam - 0.5 * (p * dfH - 2.0)
            val wPow = wilks.coerceAtLeast(1e-12).pow(1.0 / tParam)
            val fWilks = ((1.0 - wPow) / wPow.coerceAtLeast(1e-9)) * (wDf2.coerceAtLeast(1.0) / wDf1)
            val sigWilks = ProbabilityDistributions.pValueF(fWilks, wDf1, wDf2.coerceAtLeast(1.0))

            // Hotelling's Trace F approximation
            val bParam = (p + dfH - 1.0)
            val fHot = (hotelling / sRank) * ((2.0 * (sRank * nParam + 1.0)) / (sRank * sRank * (2.0 * mParam + sRank + 1.0))).coerceAtLeast(1e-6) * sRank
            val sigHot = ProbabilityDistributions.pValueF(fHot, wDf1, (2.0 * (sRank * nParam + 1.0)).coerceAtLeast(1.0))

            // Roy's Largest Root upper bound F
            val rMax = max(p.toDouble(), dfH)
            val df2Roy = (dfE - rMax + dfH).coerceAtLeast(1.0)
            val fRoy = roy * (df2Roy / rMax)
            val sigRoy = ProbabilityDistributions.pValueF(fRoy, rMax, df2Roy)

            val multiRecs = listOf(
                PivotRecord(mapOf("Effect" to fv.name, "Test" to "Pillai's Trace"), buildMap {
                    put("Value", fmt3(pillai)); put("F", fmt3(fPillai)); put("Hyp df", fmt1(df1P)); put("Error df", fmt1(df2P)); put("Sig.", ProbabilityDistributions.formatSig(sigPillai))
                    if (includeEffectSize) put("Partial Eta²", fmt3(pillai / sRank))
                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fPillai, df1P, df2P, cleanAlpha)))
                    put("Decision (α)", decisionLabel(sigPillai, cleanAlpha))
                }),
                PivotRecord(mapOf("Effect" to fv.name, "Test" to "Wilks' Lambda"), buildMap {
                    put("Value", fmt3(wilks)); put("F", fmt3(fWilks)); put("Hyp df", fmt1(wDf1)); put("Error df", fmt1(wDf2.coerceAtLeast(1.0))); put("Sig.", ProbabilityDistributions.formatSig(sigWilks))
                    if (includeEffectSize) put("Partial Eta²", fmt3(1.0 - wPow))
                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fWilks, wDf1, wDf2.coerceAtLeast(1.0), cleanAlpha)))
                    put("Decision (α)", decisionLabel(sigWilks, cleanAlpha))
                }),
                PivotRecord(mapOf("Effect" to fv.name, "Test" to "Hotelling's Trace"), buildMap {
                    val hDf2 = (2.0 * (sRank * nParam + 1.0)).coerceAtLeast(1.0)
                    put("Value", fmt3(hotelling)); put("F", fmt3(fHot)); put("Hyp df", fmt1(wDf1)); put("Error df", fmt1(hDf2)); put("Sig.", ProbabilityDistributions.formatSig(sigHot))
                    if (includeEffectSize) put("Partial Eta²", fmt3(hotelling / (hotelling + sRank)))
                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fHot, wDf1, hDf2, cleanAlpha)))
                    put("Decision (α)", decisionLabel(sigHot, cleanAlpha))
                }),
                PivotRecord(mapOf("Effect" to fv.name, "Test" to "Roy's Largest Root"), buildMap {
                    put("Value", fmt3(roy)); put("F", fmt3(fRoy)); put("Hyp df", fmt1(rMax)); put("Error df", fmt1(df2Roy)); put("Sig.", ProbabilityDistributions.formatSig(sigRoy))
                    if (includeEffectSize) put("Partial Eta²", fmt3(roy / (1.0 + roy)))
                    if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fRoy, rMax, df2Roy, cleanAlpha)))
                    put("Decision (α)", decisionLabel(sigRoy, cleanAlpha))
                })
            )

            // Between-Subjects Effects per DV
            val btwRecs = (0 until p).map { j ->
                val ssb = hMat[j * p + j]; val sse = eMat[j * p + j]
                val msb = ssb / dfH; val mse = sse / dfE
                val fj = if (mse > 1e-12) msb / mse else 0.0
                val pj = ProbabilityDistributions.pValueF(fj, dfH, dfE)
                val eta2 = if (ssb + sse > 1e-12) ssb / (ssb + sse) else 0.0
                PivotRecord(
                    dimensions = mapOf("Source" to fv.name, "Dependent Variable" to dvs[j].displayHeader(options.outputVarDisplay)),
                    metrics = buildMap {
                        put("Type III SS", fmt3(ssb)); put("df", "${dfH.toInt()}"); put("Mean Square", fmt3(msb))
                        put("F", fmt3(fj)); put("Sig.", ProbabilityDistributions.formatSig(pj))
                        if (includeEffectSize) put("Partial Eta²", fmt3(eta2))
                        if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fj, dfH, dfE, cleanAlpha)))
                        put("Decision (α)", decisionLabel(pj, cleanAlpha))
                    }
                )
            }

            if (includeDescriptives) {
                nodes.add(OutputNode.PivotTableNode(label = "Descriptive Statistics", title = "Descriptive Statistics", allDimensions = listOf("Dependent", "Group"), rowDimensions = listOf("Dependent", "Group"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Dev.", "N"), records = descRecs, tableLookStyle = look))
            }
            if (includeHomogeneity) {
                nodes.add(OutputNode.PivotTableNode(label = "Box's Test", title = "Box's Test of Equality of Covariance Matrices", allDimensions = listOf("Statistic"), rowDimensions = listOf("Statistic"), colDimensions = emptyList(), metricColumns = listOf("Value"), records = listOf(
                    PivotRecord(mapOf("Statistic" to "Box's M"), mapOf("Value" to fmt3(boxM))),
                    PivotRecord(mapOf("Statistic" to "F"), mapOf("Value" to fmt3(boxF))),
                    PivotRecord(mapOf("Statistic" to "df1 / df2"), mapOf("Value" to "${boxDf.toInt()} / ${dfE.toInt()}")),
                    PivotRecord(mapOf("Statistic" to "Sig."), mapOf("Value" to ProbabilityDistributions.formatSig(boxP)))
                ), tableLookStyle = look))
            }
            val multiCols = multiRecs.first().metrics.keys.toList()
            val btwCols = btwRecs.first().metrics.keys.toList()
            nodes.add(OutputNode.PivotTableNode(label = "Multivariate Tests", title = "Multivariate Tests", allDimensions = listOf("Effect", "Test"), rowDimensions = listOf("Effect", "Test"), colDimensions = emptyList(), metricColumns = multiCols, records = multiRecs, tableLookStyle = look))
            nodes.add(OutputNode.PivotTableNode(label = "Tests of Between-Subjects Effects", title = "Tests of Between-Subjects Effects", allDimensions = listOf("Source", "Dependent Variable"), rowDimensions = listOf("Source", "Dependent Variable"), colDimensions = emptyList(), metricColumns = btwCols, records = btwRecs, tableLookStyle = look))

            Arrays.fill(pooledCov, 0.0); Arrays.fill(invSqrtE, 0.0); Arrays.fill(symMatrix, 0.0); Arrays.fill(tmpM, 0.0)
        } finally {
            groups.forEach { (_, list) -> list.forEach { Arrays.fill(it, 0.0) } }
            Arrays.fill(grandMean, 0.0); grpMeans.forEach { Arrays.fill(it, 0.0) }
            Arrays.fill(hMat, 0.0); Arrays.fill(eMat, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "GLM Multivariate (MANOVA)", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 4. GLM REPEATED MEASURES ANOVA (Mauchly + GG + HF + Profile)
    // -------------------------------------------------------------------------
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
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = (alpha ?: options.defaultAlpha).coerceIn(0.001, 0.5)
        val wVars = withinVars.mapNotNull { dataset.getVariable(it) }
        val bFactor = betweenFactorName?.let { dataset.getVariable(it) }
        val activeRows = dataset.activeCases()
        val k = wVars.size
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "GLM Repeated Measures"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        if (k < 2) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select at least 2 repeated-measure timepoint variables."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }
        val estRmMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeRows.size, k + 1, 18.0) +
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

        val casesByGroup = linkedMapOf<String, MutableList<DoubleArray>>()
        val tmp = DoubleArray(k)
        try {
            var rScanIdx = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(rScanIdx++)
                val grpKey = if (bFactor != null) {
                    val rawG = r[bFactor.name]
                    if (bFactor.isMissingValue(rawG)) continue
                    rawG.orEmpty().trim()
                } else "All"
                var ok = true
                for (j in 0 until k) {
                    val yr = r[wVars[j].name]
                    if (wVars[j].isMissingValue(yr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(yr)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) casesByGroup.getOrPut(grpKey) { mutableListOf() }.add(tmp.copyOf())
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }

        val groups = casesByGroup.entries.sortedBy { it.key }.filter { it.value.isNotEmpty() }
        val n = groups.sumOf { it.value.size }
        if (n < 3) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid complete cases (N=$n)."))
            return OutputSection(title = "Repeated Measures", nodes = nodes)
        }

        val allRows = groups.flatMap { it.value }
        val descRecs = mutableListOf<PivotRecord>()
        val timeMeans = DoubleArray(k)
        val cov = DoubleArray(k * k)

        try {
            for (j in 0 until k) {
                var s = 0.0; for (row in allRows) s += row[j]
                timeMeans[j] = s / n
                var ss = 0.0; for (row in allRows) ss += (row[j] - timeMeans[j]).pow(2)
                descRecs.add(PivotRecord(mapOf("Measure" to wVars[j].displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(timeMeans[j]), "Std. Deviation" to fmt3(sqrt(ss / (n - 1))), "N" to "$n")))
            }

            // Within-cells (or grand-centered) covariance matrix for sphericity
            for (row in allRows) {
                for (a in 0 until k) for (b in a until k) cov[a * k + b] += (row[a] - timeMeans[a]) * (row[b] - timeMeans[b])
            }
            for (a in 0 until k) for (b in 0 until k) cov[a * k + b] = if (b >= a) cov[a * k + b] / (n - 1) else cov[b * k + a] / (n - 1)

            // Double-centered orthonormal contrast covariance S_tilde of size (k-1)x(k-1)
            val m = k - 1
            val sTilde = DoubleArray(m * m)
            // Build Helmert orthonormal contrast matrix C (m x k)
            val cMat = DoubleArray(m * k)
            for (i in 0 until m) {
                val r = k - i
                val norm = sqrt((r * (r - 1)).toDouble())
                for (j in 0 until i) cMat[i * k + j] = 0.0
                cMat[i * k + i] = (r - 1) / norm
                for (j in i + 1 until k) cMat[i * k + j] = -1.0 / norm
            }
            // sTilde = C * cov * C^T
            for (a in 0 until m) for (b in a until m) {
                var s = 0.0
                for (u in 0 until k) for (v in 0 until k) s += cMat[a * k + u] * cov[u * k + v] * cMat[b * k + v]
                sTilde[a * m + b] = s; sTilde[b * m + a] = s
            }
            val (eigS, _) = ProbabilityDistributions.jacobiEigenSymmetric(sTilde, m)
            val trS = eigS.sumOf { max(0.0, it) }.coerceAtLeast(1e-12)
            val trS2 = eigS.sumOf { max(0.0, it).pow(2) }.coerceAtLeast(1e-12)
            val detS = eigS.fold(1.0) { acc, v -> acc * max(1e-12, v) }

            val wMauchly = if (m == 1) 1.0 else (detS / (trS / m).pow(m)).coerceIn(0.0, 1.0)
            val fM = (2.0 * m * m + m + 2.0) / (6.0 * m)
            val mauchlyDf = (0.5 * m * (m + 1) - 1.0).coerceAtLeast(1.0)
            val mauchlyChi = if (m == 1) 0.0 else -((n - 1.0) - fM) * ln(max(1e-12, wMauchly))
            val mauchlySig = if (m == 1) 1.0 else ProbabilityDistributions.pValueChiSquare(mauchlyChi.coerceAtLeast(0.0), mauchlyDf)

            val epsGG = ((trS * trS) / (m * trS2)).coerceIn(1.0 / m, 1.0)
            val epsHF = (((n * m * epsGG - 2.0) / (m * (n - 1.0 - m * epsGG))).coerceIn(epsGG, 1.0))
            val epsLB = 1.0 / m

            // Repeated-measures sums of squares (handles pure within-subjects AND mixed within x between design)
            val gCount = groups.size
            val grandMean = timeMeans.average()
            var ssTime = 0.0
            for (j in 0 until k) ssTime += n * (timeMeans[j] - grandMean).pow(2)

            val cellMeans = Array(gCount) { gIdx -> DoubleArray(k) { j -> groups[gIdx].value.map { it[j] }.average() } }
            val grpGrandMeans = DoubleArray(gCount) { gIdx -> cellMeans[gIdx].average() }
            val grpNs = IntArray(gCount) { gIdx -> groups[gIdx].value.size }

            var ssBetween = 0.0
            var ssSubjWithinGrp = 0.0
            var ssInteraction = 0.0
            var ssErrorWithin = 0.0

            if (bFactor != null && gCount >= 2) {
                for (gIdx in 0 until gCount) {
                    ssBetween += grpNs[gIdx] * k * (grpGrandMeans[gIdx] - grandMean).pow(2)
                    for (j in 0 until k) {
                        ssInteraction += grpNs[gIdx] * (cellMeans[gIdx][j] - grpGrandMeans[gIdx] - timeMeans[j] + grandMean).pow(2)
                    }
                    for (row in groups[gIdx].value) {
                        val sMean = row.average()
                        ssSubjWithinGrp += k * (sMean - grpGrandMeans[gIdx]).pow(2)
                        for (j in 0 until k) {
                            val resid = row[j] - sMean - cellMeans[gIdx][j] + grpGrandMeans[gIdx]
                            ssErrorWithin += resid * resid
                        }
                    }
                }
            } else {
                val subjMeans = DoubleArray(n) { i -> allRows[i].average() }
                for (i in 0 until n) ssSubjWithinGrp += k * (subjMeans[i] - grandMean).pow(2)
                var ssTotal = 0.0
                for (i in 0 until n) for (j in 0 until k) ssTotal += (allRows[i][j] - grandMean).pow(2)
                ssErrorWithin = (ssTotal - ssTime - ssSubjWithinGrp)
                Arrays.fill(subjMeans, 0.0)
            }

            val ssErrSafe = ssErrorWithin.coerceAtLeast(1e-12)
            val dfT = (k - 1).toDouble()
            val dfSubjErr = (n - gCount).coerceAtLeast(1).toDouble()
            val dfE = (dfSubjErr * (k - 1)).coerceAtLeast(1.0)
            val fRM = (ssTime / dfT) / (ssErrSafe / dfE)
            val eta2RM = ssTime / (ssTime + ssErrSafe)

            val withinRecs = mutableListOf<PivotRecord>()
            listOf(
                Triple("Sphericity Assumed", dfT, dfE),
                Triple("Greenhouse-Geisser", dfT * epsGG, dfE * epsGG),
                Triple("Huynh-Feldt", dfT * epsHF, dfE * epsHF),
                Triple("Lower-bound", dfT * epsLB, dfE * epsLB)
            ).forEach { (corrName, d1, d2) ->
                val ms1 = ssTime / d1.coerceAtLeast(1e-6)
                val p = ProbabilityDistributions.pValueF(fRM, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0))
                withinRecs.add(
                    PivotRecord(
                        dimensions = mapOf("Source" to withinFactorName, "Correction" to corrName),
                        metrics = buildMap {
                            put("Type III SS", fmt3(ssTime)); put("df", fmt2(d1)); put("Mean Square", fmt3(ms1))
                            put("F", fmt3(fRM)); put("Sig.", ProbabilityDistributions.formatSig(p))
                            if (includeEffectSize) put("Partial Eta²", fmt3(eta2RM))
                            if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fRM, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0), cleanAlpha)))
                            put("Decision (α)", decisionLabel(p, cleanAlpha))
                        }
                    )
                )
            }
            if (bFactor != null && gCount >= 2) {
                val dfIntBase = ((gCount - 1) * (k - 1)).toDouble()
                val fInt = (ssInteraction / dfIntBase) / (ssErrSafe / dfE)
                val etaInt = ssInteraction / (ssInteraction + ssErrSafe)
                listOf(
                    Triple("Sphericity Assumed", dfIntBase, dfE),
                    Triple("Greenhouse-Geisser", dfIntBase * epsGG, dfE * epsGG),
                    Triple("Huynh-Feldt", dfIntBase * epsHF, dfE * epsHF),
                    Triple("Lower-bound", dfIntBase * epsLB, dfE * epsLB)
                ).forEach { (corrName, d1, d2) ->
                    val msInt = ssInteraction / d1.coerceAtLeast(1e-6)
                    val pInt = ProbabilityDistributions.pValueF(fInt, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0))
                    withinRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Source" to "$withinFactorName * ${bFactor.name}", "Correction" to corrName),
                            metrics = buildMap {
                                put("Type III SS", fmt3(ssInteraction)); put("df", fmt2(d1)); put("Mean Square", fmt3(msInt))
                                put("F", fmt3(fInt)); put("Sig.", ProbabilityDistributions.formatSig(pInt))
                                if (includeEffectSize) put("Partial Eta²", fmt3(etaInt))
                                if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fInt, d1.coerceAtLeast(1.0), d2.coerceAtLeast(1.0), cleanAlpha)))
                                put("Decision (α)", decisionLabel(pInt, cleanAlpha))
                            }
                        )
                    )
                }
            }
            withinRecs.add(PivotRecord(mapOf("Source" to "Error($withinFactorName)", "Correction" to "Sphericity Assumed"), buildMap {
                put("Type III SS", fmt3(ssErrSafe)); put("df", fmt2(dfE)); put("Mean Square", fmt3(ssErrSafe / dfE)); put("F", ""); put("Sig.", "")
                if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
            }))
            withinRecs.add(PivotRecord(mapOf("Source" to "Error($withinFactorName)", "Correction" to "Greenhouse-Geisser"), buildMap {
                put("Type III SS", fmt3(ssErrSafe)); put("df", fmt2(dfE * epsGG)); put("Mean Square", fmt3(ssErrSafe / (dfE * epsGG))); put("F", ""); put("Sig.", "")
                if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
            }))

            if (includeDescriptives) {
                nodes.add(OutputNode.PivotTableNode(label = "Descriptive Statistics", title = "Descriptive Statistics (Repeated Measures)", allDimensions = listOf("Measure"), rowDimensions = listOf("Measure"), colDimensions = emptyList(), metricColumns = listOf("Mean", "Std. Deviation", "N"), records = descRecs, tableLookStyle = look))
            }
            nodes.add(OutputNode.PivotTableNode(label = "Mauchly's Test of Sphericity", title = "Mauchly's Test of Sphericity", allDimensions = listOf("Within Subjects Effect"), rowDimensions = listOf("Within Subjects Effect"), colDimensions = emptyList(), metricColumns = listOf("Mauchly's W", "Approx. Chi-Square", "df", "Sig.", "Greenhouse-Geisser", "Huynh-Feldt", "Lower-bound"), records = listOf(
                PivotRecord(
                    mapOf("Within Subjects Effect" to withinFactorName),
                    mapOf("Mauchly's W" to fmt3(wMauchly), "Approx. Chi-Square" to fmt3(mauchlyChi), "df" to "${mauchlyDf.toInt()}", "Sig." to if (m == 1) "." else ProbabilityDistributions.formatSig(mauchlySig), "Greenhouse-Geisser" to fmt3(epsGG), "Huynh-Feldt" to fmt3(epsHF), "Lower-bound" to fmt3(epsLB))
                )
            ), tableLookStyle = look))
            val withinCols = withinRecs.first().metrics.keys.toList()
            nodes.add(OutputNode.PivotTableNode(label = "Tests of Within-Subjects Effects", title = "Tests of Within-Subjects Effects", allDimensions = listOf("Source", "Correction"), rowDimensions = listOf("Source", "Correction"), colDimensions = emptyList(), metricColumns = withinCols, records = withinRecs, tableLookStyle = look))

            if (bFactor != null && gCount >= 2) {
                val dfBtw = (gCount - 1).toDouble()
                val msBtw = ssBetween / dfBtw
                val msSubjErr = ssSubjWithinGrp.coerceAtLeast(1e-12) / dfSubjErr
                val fBtw = msBtw / msSubjErr
                val pBtw = ProbabilityDistributions.pValueF(fBtw, dfBtw, dfSubjErr)
                val etaBtw = ssBetween / (ssBetween + ssSubjWithinGrp).coerceAtLeast(1e-12)
                val btwRecs = listOf(
                    PivotRecord(mapOf("Source" to bFactor.name), buildMap {
                        put("Type III SS", fmt3(ssBetween)); put("df", "${dfBtw.toInt()}"); put("Mean Square", fmt3(msBtw))
                        put("F", fmt3(fBtw)); put("Sig.", ProbabilityDistributions.formatSig(pBtw))
                        if (includeEffectSize) put("Partial Eta²", fmt3(etaBtw))
                        if (includeObservedPower) put("Observed Power", fmt3(observedPowerF(fBtw, dfBtw, dfSubjErr, cleanAlpha)))
                        put("Decision (α)", decisionLabel(pBtw, cleanAlpha))
                    }),
                    PivotRecord(mapOf("Source" to "Error"), buildMap {
                        put("Type III SS", fmt3(ssSubjWithinGrp)); put("df", "${dfSubjErr.toInt()}"); put("Mean Square", fmt3(msSubjErr))
                        put("F", ""); put("Sig.", ""); if (includeEffectSize) put("Partial Eta²", ""); if (includeObservedPower) put("Observed Power", ""); put("Decision (α)", "")
                    })
                )
                nodes.add(OutputNode.PivotTableNode(label = "Tests of Between-Subjects Effects", title = "Tests of Between-Subjects Effects", allDimensions = listOf("Source"), rowDimensions = listOf("Source"), colDimensions = emptyList(), metricColumns = btwRecs.first().metrics.keys.toList(), records = btwRecs, tableLookStyle = look))
            }

            if (includePairwiseBonferroni) {
                val pwRecs = mutableListOf<PivotRecord>()
                val numPairs = (k * (k - 1) / 2).coerceAtLeast(1)
                for (i in 0 until k) {
                    for (j in 0 until k) {
                        if (i == j) continue
                        val diffs = DoubleArray(n) { rIdx -> allRows[rIdx][i] - allRows[rIdx][j] }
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
                                mapOf("(I) $withinFactorName" to wVars[i].name, "(J) $withinFactorName" to wVars[j].name),
                                mapOf("Mean Diff. (I-J)" to "${fmt3(md)}$star", "Std. Error" to fmt3(se), "Sig. (Bonferroni)" to ProbabilityDistributions.formatSig(adjP), "CI Lower" to fmt3(md - tCritBonf * se), "CI Upper" to fmt3(md + tCritBonf * se))
                            )
                        )
                        Arrays.fill(diffs, 0.0)
                    }
                }
                nodes.add(OutputNode.PivotTableNode(label = "Pairwise Comparisons ($withinFactorName)", title = "Pairwise Comparisons (Bonferroni Adjusted)", allDimensions = listOf("(I) $withinFactorName", "(J) $withinFactorName"), rowDimensions = listOf("(I) $withinFactorName", "(J) $withinFactorName"), colDimensions = emptyList(), metricColumns = listOf("Mean Diff. (I-J)", "Std. Error", "Sig. (Bonferroni)", "CI Lower", "CI Upper"), records = pwRecs, tableLookStyle = look))
            }

            // Profile Line Chart (supports Between-Subjects factor series if provided!)
            val profileSeries = groups.map { (gKey, gRows) ->
                val gLbl = if (bFactor != null) bFactor.formatValue(gKey, true) else "Estimated Marginal Mean"
                val vals = (0 until k).map { j -> gRows.map { it[j] }.average() }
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

            Arrays.fill(cMat, 0.0); Arrays.fill(sTilde, 0.0)
        } finally {
            groups.forEach { (_, list) -> list.forEach { Arrays.fill(it, 0.0) } }
            Arrays.fill(timeMeans, 0.0); Arrays.fill(cov, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "GLM Repeated Measures", nodes = nodes)
    }

    private fun fmt1(v: Double) = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = com.example.model.formatCleanDecimal(v, 3)
}
