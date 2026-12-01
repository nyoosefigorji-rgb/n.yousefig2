package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.DendrogramMerge
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.ScatterPoint
import com.example.model.VariableDef
import com.example.model.VariableType
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class DistanceMeasure(val label: String) {
    EUCLIDEAN("Euclidean distance"),
    SQUARED_EUCLIDEAN("Squared Euclidean distance"),
    PEARSON_CORR("Pearson correlation similarity"),
    COSINE("Cosine similarity"),
    CHEBYSHEV("Chebyshev distance")
}

enum class DistanceTarget(val label: String) {
    VARIABLES("Between variables"),
    CASES("Between cases (max 120 active cases)")
}

enum class CurveModelType(val label: String) {
    LINEAR("Linear"),
    LOGARITHMIC("Logarithmic"),
    INVERSE("Inverse"),
    QUADRATIC("Quadratic"),
    CUBIC("Cubic"),
    POWER("Power"),
    EXPONENTIAL("Exponential")
}

enum class HierarchicalLinkage(val label: String) {
    BETWEEN_GROUPS("Between-groups linkage"),
    WITHIN_GROUP("Within-group linkage"),
    NEAREST_NEIGHBOR("Nearest neighbor (Single)"),
    FURTHEST_NEIGHBOR("Furthest neighbor (Complete)"),
    CENTROID("Centroid clustering"),
    MEDIAN("Median clustering"),
    WARD("Ward's method")
}

enum class HierarchicalDistance(val label: String) {
    SQUARED_EUCLIDEAN("Squared Euclidean distance"),
    EUCLIDEAN("Euclidean distance")
}

enum class HierarchicalTransform(val label: String) {
    NONE("None"),
    Z_SCORES("Z scores"),
    RANGE_0_1("Range 0 to 1"),
    RANGE_MINUS1_TO_1("Range -1 to 1")
}

object ExtendedProceduresEngine {

    /** Analyze > Descriptive Statistics > Ratio... */
    fun runRatioStatistics(
        dataset: Dataset,
        numeratorVar: String,
        denominatorVar: String,
        groupVar: String?,
        confidenceLevel: Double = 0.95,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val numDef = dataset.getVariable(numeratorVar) ?: error("Numerator variable not found")
        val denDef = dataset.getVariable(denominatorVar) ?: error("Denominator variable not found")
        val grpDef = groupVar?.let { dataset.getVariable(it) }
        val numCol = dataset.getNumericColumn(numDef.name)
        val denCol = dataset.getNumericColumn(denDef.name)
        val activeIdx = dataset.getActiveIndices()

        class GroupData {
            val ratios = PrimitiveDoubleBuffer(32)
            val nums = PrimitiveDoubleBuffer(32)
            val dens = PrimitiveDoubleBuffer(32)
        }

        val groups = LinkedHashMap<String, GroupData>()
        val totalGroup = GroupData()
        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            val nv = numCol[rIdx]
            val dv = denCol[rIdx]
            if (nv.isNaN() || dv.isNaN() || dv <= 0.0) continue
            val ratio = nv / dv
            val gLabel = if (grpDef != null) {
                grpDef.formatValue(dataset.cases[rIdx][grpDef.name], showValueLabels = true).ifBlank { "(Missing)" }
            } else "Total"
            val gd = groups.getOrPut(gLabel) { GroupData() }
            gd.ratios.add(ratio); gd.nums.add(nv); gd.dens.add(dv)
            if (grpDef != null) {
                totalGroup.ratios.add(ratio); totalGroup.nums.add(nv); totalGroup.dens.add(dv)
            }
        }
        if (grpDef != null && totalGroup.ratios.size > 0) {
            groups["Total"] = totalGroup
        }

        val zCrit = ProbabilityDistributions.normalInv(1.0 - (1.0 - confidenceLevel.coerceIn(0.5, 0.999)) / 2.0)
        val ciPct = (confidenceLevel * 100.0).toInt()
        val records = mutableListOf<PivotRecord>()

        for ((gName, gd) in groups) {
            val r = gd.ratios.toDoubleArray()
            val numArr = gd.nums.toDoubleArray()
            val denArr = gd.dens.toDoubleArray()
            val n = r.size
            if (n == 0) continue

            val mean = r.sum() / n
            var ssq = 0.0
            for (v in r) ssq += (v - mean) * (v - mean)
            val sd = if (n > 1) sqrt(ssq / (n - 1)) else 0.0
            val sorted = r.copyOf()
            Arrays.sort(sorted)
            val minV = sorted[0]
            val maxV = sorted[n - 1]
            val median = if (n % 2 == 1) sorted[n / 2] else 0.5 * (sorted[n / 2 - 1] + sorted[n / 2])

            // Binomial approximate CI for median
            val halfW = (0.5 * zCrit * sqrt(n.toDouble())).toInt()
            val loIdx = ((n / 2) - halfW - 1).coerceIn(0, n - 1)
            val hiIdx = ((n / 2) + halfW).coerceIn(0, n - 1)

            var aadSum = 0.0
            for (v in sorted) aadSum += abs(v - median)
            val aad = aadSum / n
            val cod = if (abs(median) > 1e-12) (aad / median) * 100.0 else Double.NaN
            val cov = if (abs(mean) > 1e-12) (sd / mean) * 100.0 else Double.NaN
            val denSum = denArr.sum()
            val weightedMean = if (denSum > 1e-12) numArr.sum() / denSum else mean
            val prd = if (abs(weightedMean) > 1e-12) mean / weightedMean else Double.NaN

            records.add(
                PivotRecord(
                    dimensions = mapOf("Group" to gName),
                    metrics = mapOf(
                        "N" to n.toString(),
                        "Mean" to fmt3(mean),
                        "Weighted Mean" to fmt3(weightedMean),
                        "Median" to fmt3(median),
                        "$ciPct% Median CI" to "[${fmt3(sorted[loIdx])}, ${fmt3(sorted[hiIdx])}]",
                        "SD" to fmt3(sd),
                        "Min" to fmt3(minV),
                        "Max" to fmt3(maxV),
                        "AAD" to fmt3(aad),
                        "COD (%)" to if (cod.isNaN()) "." else fmt3(cod),
                        "COV (%)" to if (cov.isNaN()) "." else fmt3(cov),
                        "PRD" to if (prd.isNaN()) "." else fmt3(prd)
                    ),
                    isTotalRow = gName == "Total"
                )
            )
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Ratio Statistics"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Ratio Statistics (${numDef.name} / ${denDef.name})",
                title = "Ratio Statistics for ${numDef.name} / ${denDef.name}",
                subtitle = "Positive denominators only; AAD = Average Absolute Deviation from Median; COD = Coefficient of Dispersion; PRD = Price Related Differential",
                allDimensions = listOf("Group"),
                rowDimensions = listOf("Group"),
                colDimensions = emptyList(),
                metricColumns = listOf("N", "Mean", "Weighted Mean", "Median", "$ciPct% Median CI", "SD", "Min", "Max", "AAD", "COD (%)", "COV (%)", "PRD"),
                records = records,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Ratio Statistics", nodes = nodes)
    }

    /** Analyze > Correlate > Distances... */
    fun runDistances(
        dataset: Dataset,
        varNames: List<String>,
        target: DistanceTarget,
        measure: DistanceMeasure,
        standardizeZ: Boolean,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val activeIdx = dataset.getActiveIndices()
        val p = vars.size
        require(p >= 2) { "Select at least two numeric variables." }

        val cols = Array(p) { j -> dataset.getNumericColumn(vars[j].name) }
        // Listwise valid cases
        val validBuf = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))
        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            var ok = true
            for (j in 0 until p) {
                if (cols[j][rIdx].isNaN()) { ok = false; break }
            }
            if (ok) validBuf.add(rIdx)
        }
        val validRows = validBuf.toIntArray()
        require(validRows.isNotEmpty()) { "No complete cases available across selected variables." }

        val nTotal = validRows.size
        val nUsed = if (target == DistanceTarget.CASES) min(nTotal, 120) else nTotal

        // Build nUsed x p matrix (optionally Z-standardized per column)
        val mat = Array(nUsed) { i ->
            val rIdx = validRows[i]
            DoubleArray(p) { j -> cols[j][rIdx] }
        }
        if (standardizeZ && nUsed > 1) {
            for (j in 0 until p) {
                var sum = 0.0
                for (i in 0 until nUsed) sum += mat[i][j]
                val mean = sum / nUsed
                var ssq = 0.0
                for (i in 0 until nUsed) ssq += (mat[i][j] - mean) * (mat[i][j] - mean)
                val sd = sqrt(ssq / (nUsed - 1)).coerceAtLeast(1e-12)
                for (i in 0 until nUsed) mat[i][j] = (mat[i][j] - mean) / sd
            }
        }

        val labels: List<String>
        val matrixRecords = mutableListOf<PivotRecord>()

        if (target == DistanceTarget.VARIABLES) {
            labels = vars.map { it.name }
            for (a in 0 until p) {
                EngineCancellation.checkInterrupt(a)
                val va = DoubleArray(nUsed) { i -> mat[i][a] }
                val metrics = LinkedHashMap<String, String>(p)
                for (b in 0 until p) {
                    val vb = DoubleArray(nUsed) { i -> mat[i][b] }
                    metrics[labels[b]] = fmt3(computePairDistance(va, vb, measure))
                }
                matrixRecords.add(PivotRecord(mapOf("Item" to labels[a]), metrics))
            }
        } else {
            labels = (0 until nUsed).map { "Case ${validRows[it] + 1}" }
            for (a in 0 until nUsed) {
                EngineCancellation.checkInterrupt(a)
                val metrics = LinkedHashMap<String, String>(nUsed)
                for (b in 0 until nUsed) {
                    metrics[labels[b]] = fmt3(computePairDistance(mat[a], mat[b], measure))
                }
                matrixRecords.add(PivotRecord(mapOf("Item" to labels[a]), metrics))
            }
        }

        val capNote = if (target == DistanceTarget.CASES && nTotal > 120) {
            "Case-by-case matrix bounded to first 120 of $nTotal complete cases for memory protection."
        } else {
            "Complete cases N = $nTotal"
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Proximity / Distance Matrix"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "${measure.label} Matrix",
                title = "Proximity Matrix (${measure.label})",
                subtitle = "${target.label} | $capNote",
                allDimensions = listOf("Item"),
                rowDimensions = listOf("Item"),
                colDimensions = emptyList(),
                metricColumns = labels,
                records = matrixRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Distances", nodes = nodes)
    }

    private fun computePairDistance(a: DoubleArray, b: DoubleArray, measure: DistanceMeasure): Double {
        val n = a.size
        return when (measure) {
            DistanceMeasure.EUCLIDEAN -> {
                var s = 0.0
                for (i in 0 until n) { val d = a[i] - b[i]; s += d * d }
                sqrt(s)
            }
            DistanceMeasure.SQUARED_EUCLIDEAN -> {
                var s = 0.0
                for (i in 0 until n) { val d = a[i] - b[i]; s += d * d }
                s
            }
            DistanceMeasure.CHEBYSHEV -> {
                var m = 0.0
                for (i in 0 until n) { val d = abs(a[i] - b[i]); if (d > m) m = d }
                m
            }
            DistanceMeasure.COSINE -> {
                var dot = 0.0; var na = 0.0; var nb = 0.0
                for (i in 0 until n) {
                    dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]
                }
                val denom = sqrt(na * nb)
                if (denom > 1e-12) dot / denom else 0.0
            }
            DistanceMeasure.PEARSON_CORR -> {
                val ma = a.sum() / n; val mb = b.sum() / n
                var num = 0.0; var sa = 0.0; var sb = 0.0
                for (i in 0 until n) {
                    val da = a[i] - ma; val db = b[i] - mb
                    num += da * db; sa += da * da; sb += db * db
                }
                val denom = sqrt(sa * sb)
                if (denom > 1e-12) (num / denom).coerceIn(-1.0, 1.0) else 0.0
            }
        }
    }

    /** Analyze > Regression > Curve Estimation... */
    fun runCurveEstimation(
        dataset: Dataset,
        depVarName: String,
        indepVarName: String?,
        models: Set<CurveModelType>,
        includePlot: Boolean,
        options: AppOptions,
        syntaxUsed: String,
        includeConstant: Boolean = true,
        displayAnovaTable: Boolean = false
    ): OutputSection = runCurveEstimationWithSave(
        dataset = dataset,
        depVarName = depVarName,
        indepVarName = indepVarName,
        models = models,
        includePlot = includePlot,
        options = options,
        syntaxUsed = syntaxUsed,
        includeConstant = includeConstant,
        displayAnovaTable = displayAnovaTable,
        savePredicted = false,
        saveResiduals = false
    ).section

    fun runCurveEstimationWithSave(
        dataset: Dataset,
        depVarName: String,
        indepVarName: String?,
        models: Set<CurveModelType>,
        includePlot: Boolean,
        options: AppOptions,
        syntaxUsed: String,
        includeConstant: Boolean = true,
        displayAnovaTable: Boolean = false,
        savePredicted: Boolean = false,
        saveResiduals: Boolean = false
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val yDef = dataset.getVariable(depVarName) ?: error("Dependent variable not found")
        val xDef = indepVarName?.let { dataset.getVariable(it) }
        val yCol = dataset.getNumericColumn(yDef.name)
        val xCol = xDef?.let { dataset.getNumericColumn(it.name) }
        val activeIdx = dataset.getActiveIndices()

        val xBuf = PrimitiveDoubleBuffer(activeIdx.size.coerceAtLeast(16))
        val yBuf = PrimitiveDoubleBuffer(activeIdx.size.coerceAtLeast(16))
        val rowBuf = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))
        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            val yv = yCol[rIdx]
            val xv = if (xCol != null) xCol[rIdx] else (k + 1).toDouble()
            if (!yv.isNaN() && !xv.isNaN()) {
                xBuf.add(xv)
                yBuf.add(yv)
                rowBuf.add(rIdx)
            }
        }
        val xs = xBuf.toDoubleArray()
        val ys = yBuf.toDoubleArray()
        val validRowIdx = rowBuf.toIntArray()
        require(xs.size >= 4) { "At least 4 valid paired observations are required for Curve Estimation." }

        val chosenModels = models.ifEmpty { setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL) }
        val modelRecords = mutableListOf<PivotRecord>()
        val anovaRecords = mutableListOf<PivotRecord>()
        val fittedSeries = mutableListOf<ChartBarSeries>()
        var firstFit: CurveFitResult? = null

        var minX = xs[0]; var maxX = xs[0]
        for (v in xs) { if (v < minX) minX = v; if (v > maxX) maxX = v }
        val gridCount = 12
        val gridX = DoubleArray(gridCount) { idx -> minX + (maxX - minX) * idx / (gridCount - 1) }

        for (mdl in chosenModels) {
            EngineCancellation.checkInterrupt(mdl.ordinal)
            val fit = fitCurveModel(xs, ys, mdl, includeConstant) ?: continue
            if (firstFit == null) firstFit = fit
            modelRecords.add(
                PivotRecord(
                    dimensions = mapOf("Equation" to mdl.label),
                    metrics = mapOf(
                        "R Square" to fmt3(fit.r2),
                        "F" to fmt3(fit.fStat),
                        "df1" to fit.df1.toString(),
                        "df2" to fit.df2.toString(),
                        "Sig." to ProbabilityDistributions.formatSig(fit.sig),
                        "Constant" to (fit.b0?.let { fmt3(it) } ?: "."),
                        "b1" to fmt3(fit.b1),
                        "b2" to (fit.b2?.let { fmt3(it) } ?: "."),
                        "b3" to (fit.b3?.let { fmt3(it) } ?: ".")
                    )
                )
            )
            if (displayAnovaTable) {
                anovaRecords.add(
                    PivotRecord(
                        dimensions = mapOf("Equation" to mdl.label, "Source" to "Regression"),
                        metrics = mapOf(
                            "Sum of Squares" to fmt3(fit.ssr),
                            "df" to fit.df1.toString(),
                            "Mean Square" to fmt3(fit.ssr / fit.df1.coerceAtLeast(1)),
                            "F" to fmt3(fit.fStat),
                            "Sig." to ProbabilityDistributions.formatSig(fit.sig)
                        )
                    )
                )
                anovaRecords.add(
                    PivotRecord(
                        dimensions = mapOf("Equation" to mdl.label, "Source" to "Residual"),
                        metrics = mapOf(
                            "Sum of Squares" to fmt3(fit.sse),
                            "df" to fit.df2.toString(),
                            "Mean Square" to fmt3(fit.sse / fit.df2.coerceAtLeast(1)),
                            "F" to "",
                            "Sig." to ""
                        )
                    )
                )
                anovaRecords.add(
                    PivotRecord(
                        dimensions = mapOf("Equation" to mdl.label, "Source" to "Total"),
                        metrics = mapOf(
                            "Sum of Squares" to fmt3(fit.sst),
                            "df" to (fit.df1 + fit.df2).toString(),
                            "Mean Square" to "",
                            "F" to "",
                            "Sig." to ""
                        ),
                        isTotalRow = true
                    )
                )
            }
            if (includePlot) {
                fittedSeries.add(
                    ChartBarSeries(
                        seriesName = "${mdl.label} (R²=${fmt3(fit.r2)})",
                        values = gridX.map { gx -> fit.predict(gx).let { if (it.isNaN() || it.isInfinite()) 0.0 else it } }
                    )
                )
            }
        }

        var updatedDs: Dataset? = null
        val savedNames = mutableListOf<String>()
        if ((savePredicted || saveResiduals) && firstFit != null) {
            var dsWork = dataset
            val rowToPred = HashMap<Int, String>(validRowIdx.size * 2)
            val rowToRes = HashMap<Int, String>(validRowIdx.size * 2)
            for (i in validRowIdx.indices) {
                val pVal = firstFit.predict(xs[i])
                if (!pVal.isNaN() && !pVal.isInfinite()) {
                    rowToPred[validRowIdx[i]] = fmt3(pVal)
                    rowToRes[validRowIdx[i]] = fmt3(ys[i] - pVal)
                }
            }
            if (savePredicted) {
                val colName = generateUniqueColName(dsWork, "PRE")
                val newVar = VariableDef(colName, VariableType.NUMERIC, 8, 3, "Predicted value from Curve Estimation (${yDef.name})", measure = MeasurementLevel.SCALE)
                val newVars = dsWork.variables + newVar
                val newCases = CompactRowMap.updateColumnAcrossCases(dsWork.cases, newVars.map { it.name }, colName) { rIdx, _ -> rowToPred[rIdx] ?: "" }
                dsWork = dsWork.copy(variables = newVars, cases = newCases)
                savedNames.add(colName)
            }
            if (saveResiduals) {
                val colName = generateUniqueColName(dsWork, "RES")
                val newVar = VariableDef(colName, VariableType.NUMERIC, 8, 3, "Residual from Curve Estimation (${yDef.name})", measure = MeasurementLevel.SCALE)
                val newVars = dsWork.variables + newVar
                val newCases = CompactRowMap.updateColumnAcrossCases(dsWork.cases, newVars.map { it.name }, colName) { rIdx, _ -> rowToRes[rIdx] ?: "" }
                dsWork = dsWork.copy(variables = newVars, cases = newCases)
                savedNames.add(colName)
            }
            updatedDs = dsWork
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Curve Estimation"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Model Summary and Parameter Estimates",
                title = "Model Summary and Parameter Estimates",
                subtitle = "Dependent Variable: ${yDef.name}; Independent: ${xDef?.name ?: "Case Sequence"} (N = ${xs.size})${if (!includeConstant) "; Regression through the Origin" else ""}",
                allDimensions = listOf("Equation"),
                rowDimensions = listOf("Equation"),
                colDimensions = emptyList(),
                metricColumns = listOf("R Square", "F", "df1", "df2", "Sig.", "Constant", "b1", "b2", "b3"),
                records = modelRecords,
                tableLookStyle = look
            )
        )
        if (displayAnovaTable && anovaRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "ANOVA",
                    title = "ANOVA",
                    allDimensions = listOf("Equation", "Source"),
                    rowDimensions = listOf("Equation", "Source"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Sum of Squares", "df", "Mean Square", "F", "Sig."),
                    records = anovaRecords,
                    tableLookStyle = look
                )
            )
        }
        if (savedNames.isNotEmpty()) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Saved Variables",
                    body = "Saved Curve Estimation variables to active dataset: ${savedNames.joinToString(", ")}"
                )
            )
        }
        if (includePlot && fittedSeries.isNotEmpty()) {
            nodes.add(
                OutputNode.ChartNode(
                    label = "Curve Fit Comparison Chart",
                    chartSpec = ChartSpec(
                        chartType = ChartType.LINE,
                        title = "Curve Estimation: ${yDef.name} vs ${xDef?.name ?: "Sequence"}",
                        xAxisLabel = xDef?.name ?: "Sequence",
                        yAxisLabel = yDef.name,
                        categories = gridX.map { fmt2(it) },
                        series = fittedSeries
                    )
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(OutputSection(title = "Curve Estimation", nodes = nodes), updatedDs)
    }

    private fun generateUniqueColName(dataset: Dataset, prefix: String): String {
        var idx = 1
        while (true) {
            val cand = "${prefix}_$idx"
            if (dataset.variables.none { it.name.equals(cand, true) }) return cand
            idx++
        }
    }

    private data class CurveFitResult(
        val r2: Double,
        val fStat: Double,
        val df1: Int,
        val df2: Int,
        val sig: Double,
        val ssr: Double,
        val sse: Double,
        val sst: Double,
        val b0: Double?,
        val b1: Double,
        val b2: Double?,
        val b3: Double?,
        val predict: (Double) -> Double
    )

    private fun fitCurveModel(
        xs: DoubleArray,
        ys: DoubleArray,
        model: CurveModelType,
        includeConstant: Boolean = true
    ): CurveFitResult? {
        val tx = PrimitiveDoubleBuffer(xs.size)
        val ty = PrimitiveDoubleBuffer(ys.size)
        for (i in xs.indices) {
            val x = xs[i]; val y = ys[i]
            val ok = when (model) {
                CurveModelType.LOGARITHMIC -> x > 0.0
                CurveModelType.INVERSE -> abs(x) > 1e-9
                CurveModelType.POWER -> x > 0.0 && y > 0.0
                CurveModelType.EXPONENTIAL -> y > 0.0
                else -> true
            }
            if (ok) { tx.add(x); ty.add(y) }
        }
        val vx = tx.toDoubleArray(); val vy = ty.toDoubleArray()
        val n = vx.size
        if (n < 5) return null

        val cols = mutableListOf<DoubleArray>()
        if (includeConstant) cols.add(DoubleArray(n) { 1.0 })
        val targetY: DoubleArray = when (model) {
            CurveModelType.LINEAR -> {
                cols.add(vx); vy
            }
            CurveModelType.LOGARITHMIC -> {
                cols.add(DoubleArray(n) { ln(vx[it]) }); vy
            }
            CurveModelType.INVERSE -> {
                cols.add(DoubleArray(n) { 1.0 / vx[it] }); vy
            }
            CurveModelType.QUADRATIC -> {
                cols.add(vx); cols.add(DoubleArray(n) { vx[it] * vx[it] }); vy
            }
            CurveModelType.CUBIC -> {
                cols.add(vx)
                cols.add(DoubleArray(n) { vx[it] * vx[it] })
                cols.add(DoubleArray(n) { vx[it] * vx[it] * vx[it] })
                vy
            }
            CurveModelType.POWER -> {
                cols.add(DoubleArray(n) { ln(vx[it]) }); DoubleArray(n) { ln(vy[it]) }
            }
            CurveModelType.EXPONENTIAL -> {
                cols.add(vx); DoubleArray(n) { ln(vy[it]) }
            }
        }

        val k = cols.size
        val xtx = DoubleArray(k * k)
        val xty = DoubleArray(k)
        for (a in 0 until k) {
            var rhs = 0.0
            for (i in 0 until n) rhs += cols[a][i] * targetY[i]
            xty[a] = rhs
            for (b in a until k) {
                var s = 0.0
                for (i in 0 until n) s += cols[a][i] * cols[b][i]
                xtx[a * k + b] = s
                xtx[b * k + a] = s
            }
        }
        val beta = ProbabilityDistributions.solveLinearSystem(xtx, xty, k) ?: return null
        val yMean = targetY.sum() / n
        var sst = 0.0; var sse = 0.0
        for (i in 0 until n) {
            var yHat = 0.0
            for (a in 0 until k) yHat += beta[a] * cols[a][i]
            val err = targetY[i] - yHat
            sse += err * err
            sst += if (includeConstant) (targetY[i] - yMean) * (targetY[i] - yMean) else targetY[i] * targetY[i]
        }
        val ssr = (sst - sse).coerceAtLeast(0.0)
        val r2 = if (sst > 1e-12) (1.0 - sse / sst).coerceIn(0.0, 1.0) else 0.0
        val df1 = if (includeConstant) k - 1 else k
        val df2 = (n - k).coerceAtLeast(1)
        val msr = ssr / df1.coerceAtLeast(1)
        val mse = (sse / df2).coerceAtLeast(1e-12)
        val fStat = msr / mse
        val sig = ProbabilityDistributions.pValueF(fStat, df1.toDouble(), df2.toDouble())

        val b0: Double?
        val b1: Double
        val b2: Double?
        val b3: Double?
        if (includeConstant) {
            b0 = if (model == CurveModelType.POWER || model == CurveModelType.EXPONENTIAL) exp(beta[0]) else beta[0]
            b1 = beta[1]
            b2 = beta.getOrNull(2)
            b3 = beta.getOrNull(3)
        } else {
            b0 = if (model == CurveModelType.POWER || model == CurveModelType.EXPONENTIAL) 1.0 else null
            b1 = beta[0]
            b2 = beta.getOrNull(1)
            b3 = beta.getOrNull(2)
        }
        val b0Val = b0 ?: 0.0

        val pred: (Double) -> Double = { x ->
            when (model) {
                CurveModelType.LINEAR -> b0Val + b1 * x
                CurveModelType.LOGARITHMIC -> if (x > 0.0) b0Val + b1 * ln(x) else Double.NaN
                CurveModelType.INVERSE -> if (abs(x) > 1e-9) b0Val + b1 / x else Double.NaN
                CurveModelType.QUADRATIC -> b0Val + b1 * x + (b2 ?: 0.0) * x * x
                CurveModelType.CUBIC -> b0Val + b1 * x + (b2 ?: 0.0) * x * x + (b3 ?: 0.0) * x * x * x
                CurveModelType.POWER -> if (x > 0.0) (b0 ?: 1.0) * x.pow(b1) else Double.NaN
                CurveModelType.EXPONENTIAL -> (b0 ?: 1.0) * exp(b1 * x)
            }
        }
        return CurveFitResult(r2, fStat, df1, df2, sig, ssr, sse, sst, b0, b1, b2, b3, pred)
    }

    /** Analyze > Classify > Hierarchical Cluster... */
    fun runHierarchicalCluster(
        dataset: Dataset,
        varNames: List<String>,
        numClusters: Int,
        linkage: HierarchicalLinkage,
        distance: HierarchicalDistance,
        standardizeZ: Boolean,
        saveClusterMembership: Boolean,
        options: AppOptions,
        syntaxUsed: String,
        clusterVariables: Boolean = false,
        labelCasesVar: String? = null,
        transformMode: HierarchicalTransform = HierarchicalTransform.NONE,
        maxClustersRange: Int? = null,
        includeDendrogram: Boolean = true,
        includeIcicle: Boolean = true
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val activeIdx = dataset.getActiveIndices()
        val p = vars.size
        require(if (clusterVariables) p >= 3 else p >= 1) {
            if (clusterVariables) "Select at least 3 variables when clustering variables." else "Select at least one numeric variable for Hierarchical Cluster."
        }

        val cols = Array(p) { j -> dataset.getNumericColumn(vars[j].name) }
        val validBuf = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))
        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            var ok = true
            for (j in 0 until p) if (cols[j][rIdx].isNaN()) { ok = false; break }
            if (ok) validBuf.add(rIdx)
        }
        val validAll = validBuf.toIntArray()
        require(if (clusterVariables) validAll.size >= 2 else validAll.size >= 3) {
            "Insufficient complete cases for Hierarchical Cluster."
        }

        val effTransform = when {
            transformMode != HierarchicalTransform.NONE -> transformMode
            standardizeZ -> HierarchicalTransform.Z_SCORES
            else -> HierarchicalTransform.NONE
        }

        val maxCases = if (clusterVariables) min(validAll.size, 600) else min(validAll.size, 300)
        val capped = !clusterVariables && validAll.size > 300
        val caseCount = maxCases
        val validRows = if (caseCount < validAll.size) validAll.copyOf(caseCount) else validAll

        // Build raw caseCount x p matrix
        val rawMat = Array(caseCount) { i -> DoubleArray(p) { j -> cols[j][validRows[i]] } }
        if (effTransform != HierarchicalTransform.NONE && caseCount > 1) {
            val featLoop = if (clusterVariables) caseCount else p
            if (!clusterVariables) {
                for (j in 0 until featLoop) {
                    applyTransformColumn(rawMat, caseCount, j, effTransform)
                }
            }
        }

        // Items to cluster (either cases or transposed variables)
        val n: Int
        val featDim: Int
        val mat: Array<DoubleArray>
        val itemLabels: List<String>
        if (clusterVariables) {
            n = p
            featDim = caseCount
            mat = Array(n) { vIdx -> DoubleArray(featDim) { rIdx -> rawMat[rIdx][vIdx] } }
            if (effTransform != HierarchicalTransform.NONE && n > 1) {
                for (f in 0 until featDim) applyTransformColumn(mat, n, f, effTransform)
            }
            itemLabels = vars.map { it.name }
        } else {
            n = caseCount
            featDim = p
            mat = rawMat
            itemLabels = (0 until n).map { i ->
                labelCasesVar?.let { lv ->
                    dataset.cases[validRows[i]][lv]?.takeIf { it.isNotBlank() }
                } ?: "Case ${validRows[i] + 1}"
            }
        }

        // Upper triangular flat distance matrix stored in n*n primitive DoubleArray
        val useSqMetric = distance == HierarchicalDistance.SQUARED_EUCLIDEAN ||
            linkage == HierarchicalLinkage.WARD ||
            linkage == HierarchicalLinkage.CENTROID ||
            linkage == HierarchicalLinkage.MEDIAN
        val distMat = DoubleArray(n * n)
        for (i in 0 until n) {
            EngineCancellation.checkInterrupt(i)
            for (j in i + 1 until n) {
                var sq = 0.0
                for (f in 0 until featDim) {
                    val d = mat[i][f] - mat[j][f]
                    sq += d * d
                }
                val valDist = if (useSqMetric) sq else sqrt(sq)
                distMat[i * n + j] = valDist
                distMat[j * n + i] = valDist
            }
        }

        val active = BooleanArray(n) { true }
        val sizes = IntArray(n) { 1 }
        val repId = IntArray(n) { it + 1 }
        val treeNodeId = IntArray(n) { it } // dendrogram tree node id (0..n-1 leaves, n..2n-2 merges)
        val withinSum = DoubleArray(n) { 0.0 }
        val rawTreeMerges = ArrayList<Triple<Int, Int, Double>>(n - 1) // (leftTreeNode, rightTreeNode, dist)
        val icicleHistory = ArrayList<IntArray>()

        val scheduleRows = mutableListOf<PivotRecord>()
        val minK = numClusters.coerceIn(2, n - 1)
        val maxK = (maxClustersRange ?: minK).coerceIn(minK, min(n - 1, minK + 7))
        val clusterSnapshots = LinkedHashMap<Int, IntArray>()
        val memberCluster = IntArray(n) { it }

        for (stage in 1 until n) {
            EngineCancellation.checkInterrupt(stage)
            var bestI = -1
            var bestJ = -1
            var bestScore = Double.POSITIVE_INFINITY
            for (i in 0 until n) {
                if (!active[i]) continue
                for (j in i + 1 until n) {
                    if (!active[j]) continue
                    val d = distMat[i * n + j]
                    val score = if (linkage == HierarchicalLinkage.WITHIN_GROUP) {
                        val ni = sizes[i]; val nj = sizes[j]
                        val totPairs = ((ni + nj) * (ni + nj - 1) / 2.0).coerceAtLeast(1.0)
                        (withinSum[i] + withinSum[j] + ni.toDouble() * nj.toDouble() * d) / totPairs
                    } else d
                    if (score < bestScore) {
                        bestScore = score
                        bestI = i
                        bestJ = j
                    }
                }
            }
            if (bestI < 0 || bestJ < 0) break

            val mergeCoeff = if (linkage == HierarchicalLinkage.WITHIN_GROUP) bestScore else distMat[bestI * n + bestJ]
            val c1 = min(repId[bestI], repId[bestJ])
            val c2 = max(repId[bestI], repId[bestJ])
            if (stage <= 60 || stage >= n - 10) {
                scheduleRows.add(
                    PivotRecord(
                        dimensions = mapOf("Stage" to stage.toString()),
                        metrics = mapOf(
                            "Cluster 1" to c1.toString(),
                            "Cluster 2" to c2.toString(),
                            "Coefficients" to fmt3(mergeCoeff)
                        )
                    )
                )
            }

            rawTreeMerges.add(Triple(treeNodeId[bestI], treeNodeId[bestJ], mergeCoeff.coerceAtLeast(0.0)))
            treeNodeId[bestI] = n + stage - 1

            val ni = sizes[bestI].toDouble()
            val nj = sizes[bestJ].toDouble()
            val dIJ = distMat[bestI * n + bestJ]
            if (linkage == HierarchicalLinkage.WITHIN_GROUP) {
                withinSum[bestI] = withinSum[bestI] + withinSum[bestJ] + ni * nj * dIJ
            }
            for (k in 0 until n) {
                if (!active[k] || k == bestI || k == bestJ) continue
                val dik = distMat[bestI * n + k]
                val djk = distMat[bestJ * n + k]
                val nk = sizes[k].toDouble()
                val newD = when (linkage) {
                    HierarchicalLinkage.NEAREST_NEIGHBOR -> min(dik, djk)
                    HierarchicalLinkage.FURTHEST_NEIGHBOR -> max(dik, djk)
                    HierarchicalLinkage.BETWEEN_GROUPS,
                    HierarchicalLinkage.WITHIN_GROUP -> (ni * dik + nj * djk) / (ni + nj)
                    HierarchicalLinkage.CENTROID -> {
                        ((ni * dik + nj * djk) / (ni + nj)) - ((ni * nj * dIJ) / ((ni + nj) * (ni + nj)))
                    }
                    HierarchicalLinkage.MEDIAN -> 0.5 * dik + 0.5 * djk - 0.25 * dIJ
                    HierarchicalLinkage.WARD -> {
                        val tot = ni + nj + nk
                        ((ni + nk) * dik + (nj + nk) * djk - nk * dIJ) / tot
                    }
                }
                distMat[bestI * n + k] = newD
                distMat[k * n + bestI] = newD
            }

            sizes[bestI] += sizes[bestJ]
            repId[bestI] = c1
            active[bestJ] = false
            for (m in 0 until n) {
                if (memberCluster[m] == bestJ) memberCluster[m] = bestI
            }

            val remainingClusters = n - stage
            if (remainingClusters in minK..maxK) {
                clusterSnapshots[remainingClusters] = memberCluster.copyOf()
            }
            if (includeIcicle && remainingClusters <= 15) {
                icicleHistory.add(memberCluster.copyOf())
            }
        }

        // Normalize primary minK cluster labels
        val primarySnapshot = clusterSnapshots[minK] ?: memberCluster.copyOf()
        val clusterRemap = LinkedHashMap<Int, Int>()
        val finalLabels = IntArray(n) { idx ->
            clusterRemap.getOrPut(primarySnapshot[idx]) { clusterRemap.size + 1 }
        }
        val clusterCounts = IntArray(clusterRemap.size + 1)
        for (lbl in finalLabels) clusterCounts[lbl]++

        val membershipSummary = (1..clusterRemap.size).map { c ->
            PivotRecord(
                dimensions = mapOf("Cluster" to "Cluster $c"),
                metrics = mapOf(
                    "Items (N)" to clusterCounts[c].toString(),
                    "Percent" to String.format(Locale.US, "%.1f%%", clusterCounts[c] * 100.0 / n)
                )
            )
        }

        // Order leaves via tree DFS so dendrogram branches never cross
        val leftChild = HashMap<Int, Int>(rawTreeMerges.size)
        val rightChild = HashMap<Int, Int>(rawTreeMerges.size)
        rawTreeMerges.forEachIndexed { idx, (l, r, _) ->
            val parent = n + idx
            leftChild[parent] = l
            rightChild[parent] = r
        }
        val leafOrder = ArrayList<Int>(n)
        fun dfsLeaves(node: Int) {
            if (node < n) {
                leafOrder.add(node)
            } else {
                leftChild[node]?.let { dfsLeaves(it) }
                rightChild[node]?.let { dfsLeaves(it) }
            }
        }
        if (rawTreeMerges.isNotEmpty()) {
            dfsLeaves(n + rawTreeMerges.lastIndex)
        } else {
            for (i in 0 until n) leafOrder.add(i)
        }
        val origToOrderedPos = IntArray(n)
        leafOrder.forEachIndexed { pos, origIdx -> origToOrderedPos[origIdx] = pos }
        val remappedMerges = rawTreeMerges.mapIndexed { idx, (l, r, d) ->
            DendrogramMerge(
                leftIndex = if (l < n) origToOrderedPos[l] else l,
                rightIndex = if (r < n) origToOrderedPos[r] else r,
                mergedIndex = n + idx,
                distance = d
            )
        }

        var updatedDs: Dataset? = null
        val savedCols = mutableListOf<String>()
        if (saveClusterMembership && !clusterVariables) {
            var dsWork = dataset
            for (kTarget in minK..maxK) {
                val snap = clusterSnapshots[kTarget] ?: continue
                val remap = LinkedHashMap<Int, Int>()
                val colLabels = IntArray(n) { idx -> remap.getOrPut(snap[idx]) { remap.size + 1 } }
                val baseName = "HCL_$kTarget"
                val cleanCol = if (dsWork.variables.none { it.name.equals(baseName, true) }) baseName else generateUniqueColName(dsWork, baseName)
                val newVar = VariableDef(cleanCol, VariableType.NUMERIC, 4, 0, "Hierarchical Cluster Membership ($kTarget clusters)", measure = MeasurementLevel.NOMINAL)
                val newVars = dsWork.variables + newVar
                val rowToCluster = HashMap<Int, String>(n * 2)
                for (i in 0 until n) rowToCluster[validRows[i]] = colLabels[i].toString()
                val newCases = CompactRowMap.updateColumnAcrossCases(
                    cases = dsWork.cases,
                    variableNames = newVars.map { it.name },
                    targetCol = cleanCol
                ) { rIdx, _ -> rowToCluster[rIdx] ?: "" }
                dsWork = dsWork.copy(variables = newVars, cases = newCases)
                savedCols.add(cleanCol)
            }
            updatedDs = dsWork
        }

        val note = buildString {
            append(if (clusterVariables) "Variables clustered ($n variables, $caseCount complete cases)" else if (capped) "First $maxCases of ${validAll.size} complete cases analyzed under memory-safe matrix cap." else "Complete cases N = $n")
            append(" | ${linkage.label}, ${distance.label}")
            if (effTransform != HierarchicalTransform.NONE) append(", Transform: ${effTransform.label}")
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Hierarchical Cluster Analysis"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Agglomeration Schedule",
                title = "Agglomeration Schedule",
                subtitle = note,
                allDimensions = listOf("Stage"),
                rowDimensions = listOf("Stage"),
                colDimensions = emptyList(),
                metricColumns = listOf("Cluster 1", "Cluster 2", "Coefficients"),
                records = scheduleRows,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Cluster Membership ($minK Clusters)",
                title = "Cluster Membership Summary ($minK Clusters)",
                allDimensions = listOf("Cluster"),
                rowDimensions = listOf("Cluster"),
                colDimensions = emptyList(),
                metricColumns = listOf("Items (N)", "Percent"),
                records = membershipSummary,
                tableLookStyle = look
            )
        )

        if (includeIcicle && icicleHistory.isNotEmpty() && leafOrder.size <= 35) {
            val orderedLabels = leafOrder.map { itemLabels[it].take(10) }
            val icicleRows = icicleHistory.reversed().map { snap ->
                val kCount = snap.toSet().size
                val metrics = LinkedHashMap<String, String>(orderedLabels.size)
                for (pos in orderedLabels.indices) {
                    val leftItem = leafOrder[pos]
                    val rightJoin = if (pos + 1 < leafOrder.size && snap[leftItem] == snap[leafOrder[pos + 1]]) "X" else "|"
                    metrics[orderedLabels[pos]] = "X$rightJoin"
                }
                PivotRecord(dimensions = mapOf("Clusters" to "$kCount"), metrics = metrics)
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Vertical Icicle Plot",
                    title = "Vertical Icicle Plot",
                    subtitle = "X| denotes cluster boundary between adjacent ordered items; XX denotes same cluster",
                    allDimensions = listOf("Clusters"),
                    rowDimensions = listOf("Clusters"),
                    colDimensions = emptyList(),
                    metricColumns = orderedLabels,
                    records = icicleRows,
                    tableLookStyle = look
                )
            )
        }

        if (includeDendrogram && leafOrder.size <= 45 && remappedMerges.isNotEmpty()) {
            nodes.add(
                OutputNode.ChartNode(
                    label = "Dendrogram",
                    chartSpec = ChartSpec(
                        chartType = ChartType.DENDROGRAM,
                        title = "Dendrogram (${linkage.label})",
                        subtitle = "Rescaled Distance Cluster Combine (0 - 25)",
                        categories = leafOrder.map { itemLabels[it] },
                        dendrogramMerges = remappedMerges
                    )
                )
            )
        } else if (includeDendrogram && leafOrder.size > 45) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Dendrogram Note",
                    body = "Dendrogram visualization is automatically omitted for N > 45 items to preserve readability; see Agglomeration Schedule."
                )
            )
        }

        if (savedCols.isNotEmpty()) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Saved Variables",
                    body = "Saved cluster membership variable(s): ${savedCols.joinToString(", ")}"
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(OutputSection(title = "Hierarchical Cluster", nodes = nodes), updatedDs)
    }

    private fun applyTransformColumn(mat: Array<DoubleArray>, nRows: Int, colIdx: Int, mode: HierarchicalTransform) {
        when (mode) {
            HierarchicalTransform.NONE -> return
            HierarchicalTransform.Z_SCORES -> {
                var sum = 0.0
                for (i in 0 until nRows) sum += mat[i][colIdx]
                val mean = sum / nRows
                var ssq = 0.0
                for (i in 0 until nRows) ssq += (mat[i][colIdx] - mean) * (mat[i][colIdx] - mean)
                val sd = sqrt(ssq / (nRows - 1).coerceAtLeast(1)).coerceAtLeast(1e-12)
                for (i in 0 until nRows) mat[i][colIdx] = (mat[i][colIdx] - mean) / sd
            }
            HierarchicalTransform.RANGE_0_1 -> {
                var minV = mat[0][colIdx]; var maxV = mat[0][colIdx]
                for (i in 1 until nRows) {
                    if (mat[i][colIdx] < minV) minV = mat[i][colIdx]
                    if (mat[i][colIdx] > maxV) maxV = mat[i][colIdx]
                }
                val span = (maxV - minV).coerceAtLeast(1e-12)
                for (i in 0 until nRows) mat[i][colIdx] = (mat[i][colIdx] - minV) / span
            }
            HierarchicalTransform.RANGE_MINUS1_TO_1 -> {
                var minV = mat[0][colIdx]; var maxV = mat[0][colIdx]
                for (i in 1 until nRows) {
                    if (mat[i][colIdx] < minV) minV = mat[i][colIdx]
                    if (mat[i][colIdx] > maxV) maxV = mat[i][colIdx]
                }
                val span = (maxV - minV).coerceAtLeast(1e-12)
                for (i in 0 until nRows) mat[i][colIdx] = 2.0 * (mat[i][colIdx] - minV) / span - 1.0
            }
        }
    }

    /** Analyze > Survival > Life Tables... */
    fun runLifeTables(
        dataset: Dataset,
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        factorVarName: String?,
        intervalWidth: Double = 5.0,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val tDef = dataset.getVariable(timeVarName) ?: error("Time variable not found")
        val sDef = dataset.getVariable(statusVarName) ?: error("Status variable not found")
        val fDef = factorVarName?.let { dataset.getVariable(it) }
        val tCol = dataset.getNumericColumn(tDef.name)
        val activeIdx = dataset.getActiveIndices()
        val width = intervalWidth.coerceAtLeast(0.1)
        val eventNum = com.example.model.toLocalizedDoubleOrNull(eventValue)

        class SurvItem(val time: Double, val isEvent: Boolean)
        val byGroup = LinkedHashMap<String, MutableList<SurvItem>>()
        var maxTime = 0.0

        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            val tv = tCol[rIdx]
            if (tv.isNaN() || tv < 0.0) continue
            val sRaw = dataset.cases[rIdx][sDef.name]
            if (sDef.isMissingValue(sRaw)) continue
            val sNum = com.example.model.toLocalizedDoubleOrNull(sRaw)
            val isEv = if (eventNum != null && sNum != null) abs(sNum - eventNum) < 1e-6 else sRaw?.trim() == eventValue.trim()
            val gLabel = fDef?.let { it.formatValue(dataset.cases[rIdx][it.name], true).ifBlank { "(Missing)" } } ?: "Overall"
            byGroup.getOrPut(gLabel) { mutableListOf() }.add(SurvItem(tv, isEv))
            if (tv > maxTime) maxTime = tv
        }

        val numIntervals = ((maxTime / width).toInt() + 1).coerceIn(1, 50)
        val records = mutableListOf<PivotRecord>()
        val chartSeries = mutableListOf<ChartBarSeries>()
        val intervalLabels = (0 until numIntervals).map { fmt1(it * width) }

        for ((gName, items) in byGroup) {
            var entering = items.size
            var cumSurv = 1.0
            val cumVals = ArrayList<Double>(numIntervals)
            for (bin in 0 until numIntervals) {
                EngineCancellation.checkInterrupt(bin)
                val lo = bin * width
                val hi = (bin + 1) * width
                var events = 0
                var censored = 0
                for (it in items) {
                    val inBin = if (bin == numIntervals - 1) it.time >= lo else (it.time >= lo && it.time < hi)
                    if (inBin) {
                        if (it.isEvent) events++ else censored++
                    }
                }
                val exposed = (entering - 0.5 * censored).coerceAtLeast(0.0)
                val q = if (exposed > 1e-9) (events / exposed).coerceIn(0.0, 1.0) else 0.0
                val pSurv = (1.0 - q).coerceIn(0.0, 1.0)
                cumSurv *= pSurv
                val hazard = if (exposed > 1e-9 && width > 0.0) (events / (exposed * width)) else 0.0
                cumVals.add(cumSurv)

                if (entering > 0) {
                    records.add(
                        PivotRecord(
                            dimensions = mapOf("Group" to gName, "Interval Start" to fmt1(lo)),
                            metrics = mapOf(
                                "Entering" to entering.toString(),
                                "Withdrawing" to censored.toString(),
                                "Exposed to Risk" to fmt1(exposed),
                                "Terminal Events" to events.toString(),
                                "Prop. Terminating" to fmt3(q),
                                "Prop. Surviving" to fmt3(pSurv),
                                "Cumul. Survival" to fmt3(cumSurv),
                                "Hazard Rate" to fmt3(hazard)
                            )
                        )
                    )
                }
                entering -= (events + censored)
            }
            chartSeries.add(ChartBarSeries(gName, cumVals))
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Life Tables"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Life Table",
                title = "Life Table ($timeVarName)",
                subtitle = "Interval width = ${fmt1(width)}; Status = $statusVarName (Event = $eventValue)",
                allDimensions = listOf("Group", "Interval Start"),
                rowDimensions = listOf("Group", "Interval Start"),
                colDimensions = emptyList(),
                metricColumns = listOf("Entering", "Withdrawing", "Exposed to Risk", "Terminal Events", "Prop. Terminating", "Prop. Surviving", "Cumul. Survival", "Hazard Rate"),
                records = records,
                tableLookStyle = look
            )
        )
        if (chartSeries.isNotEmpty()) {
            nodes.add(
                OutputNode.ChartNode(
                    label = "Life Table Survival Curve",
                    chartSpec = ChartSpec(
                        chartType = ChartType.KAPLAN_MEIER,
                        title = "Survival Function ($timeVarName)",
                        xAxisLabel = "Interval Start Time",
                        yAxisLabel = "Cumul. Survival",
                        categories = intervalLabels,
                        series = chartSeries
                    )
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Life Tables", nodes = nodes)
    }

    /** Analyze > Survival > Cox Regression... */
    fun runCoxRegression(
        dataset: Dataset,
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        covariateNames: List<String>,
        confidenceLevel: Double = 0.95,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val tDef = dataset.getVariable(timeVarName) ?: error("Time variable not found")
        val sDef = dataset.getVariable(statusVarName) ?: error("Status variable not found")
        val covDefs = covariateNames.mapNotNull { dataset.getVariable(it) }
        val p = covDefs.size
        require(p >= 1) { "Select at least one covariate for Cox Regression." }

        val tCol = dataset.getNumericColumn(tDef.name)
        val covCols = Array(p) { j -> dataset.getNumericColumn(covDefs[j].name) }
        val activeIdx = dataset.getActiveIndices()
        val eventNum = com.example.model.toLocalizedDoubleOrNull(eventValue)

        val timesList = PrimitiveDoubleBuffer(activeIdx.size.coerceAtLeast(16))
        val eventsList = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))
        val validIdxList = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))

        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            val tv = tCol[rIdx]
            if (tv.isNaN() || tv < 0.0) continue
            val sRaw = dataset.cases[rIdx][sDef.name]
            if (sDef.isMissingValue(sRaw)) continue
            var covOk = true
            for (j in 0 until p) if (covCols[j][rIdx].isNaN()) { covOk = false; break }
            if (!covOk) continue
            val sNum = com.example.model.toLocalizedDoubleOrNull(sRaw)
            val ev = if (eventNum != null && sNum != null) (if (abs(sNum - eventNum) < 1e-6) 1 else 0) else (if (sRaw?.trim() == eventValue.trim()) 1 else 0)
            timesList.add(tv)
            eventsList.add(ev)
            validIdxList.add(rIdx)
        }

        val n = timesList.size
        require(n >= p + 5) { "Insufficient valid cases ($n) for Cox Regression." }
        val timesArr = timesList.toDoubleArray()
        val eventsArr = eventsList.toIntArray()
        val rIds = validIdxList.toIntArray()

        // Sort descending by survival time for O(N * P) cumulative risk-set pass
        val order = Array(n) { it }
        Arrays.sort(order) { a, b -> timesArr[b].compareTo(timesArr[a]) }
        val sortedT = DoubleArray(n) { timesArr[order[it]] }
        val sortedEv = IntArray(n) { eventsArr[order[it]] }
        val xMat = Array(n) { i -> DoubleArray(p) { j -> covCols[j][rIds[order[i]]] } }

        // Center covariates numerically for conditioning
        val colMeans = DoubleArray(p)
        for (j in 0 until p) {
            var s = 0.0
            for (i in 0 until n) s += xMat[i][j]
            colMeans[j] = s / n
        }

        fun evalLogLikAndDeriv(beta: DoubleArray, gradOut: DoubleArray?, infoOut: DoubleArray?): Double {
            if (gradOut != null) Arrays.fill(gradOut, 0.0)
            if (infoOut != null) Arrays.fill(infoOut, 0.0)
            var ll = 0.0
            var s0 = 0.0
            val s1 = DoubleArray(p)
            val s2 = DoubleArray(p * p)
            val eta = DoubleArray(n)
            val expEta = DoubleArray(n)
            for (i in 0 until n) {
                var e = 0.0
                for (j in 0 until p) e += beta[j] * (xMat[i][j] - colMeans[j])
                eta[i] = e.coerceIn(-20.0, 20.0)
                expEta[i] = exp(eta[i])
            }

            var i = 0
            while (i < n) {
                EngineCancellation.checkInterrupt(i)
                // Group ties at same time sortedT[i]
                var jEnd = i
                while (jEnd + 1 < n && sortedT[jEnd + 1] == sortedT[i]) jEnd++
                var dCount = 0
                for (m in i..jEnd) {
                    val w = expEta[m]
                    s0 += w
                    for (a in 0 until p) {
                        val xa = xMat[m][a] - colMeans[a]
                        s1[a] += w * xa
                        if (infoOut != null) {
                            for (b in a until p) {
                                val xb = xMat[m][b] - colMeans[b]
                                s2[a * p + b] += w * xa * xb
                            }
                        }
                    }
                    if (sortedEv[m] == 1) dCount++
                }
                if (dCount > 0 && s0 > 1e-12) {
                    for (m in i..jEnd) {
                        if (sortedEv[m] == 1) {
                            ll += eta[m] - ln(s0)
                            if (gradOut != null) {
                                for (a in 0 until p) {
                                    gradOut[a] += (xMat[m][a] - colMeans[a]) - s1[a] / s0
                                }
                            }
                        }
                    }
                    if (infoOut != null) {
                        for (a in 0 until p) {
                            val ma = s1[a] / s0
                            for (b in a until p) {
                                val mb = s1[b] / s0
                                val valInf = dCount * (s2[a * p + b] / s0 - ma * mb)
                                infoOut[a * p + b] += valInf
                                if (a != b) infoOut[b * p + a] += valInf
                            }
                        }
                    }
                }
                i = jEnd + 1
            }
            return ll
        }

        val beta = DoubleArray(p)
        val ll0 = evalLogLikAndDeriv(beta, null, null)
        val grad = DoubleArray(p)
        val info = DoubleArray(p * p)
        for (iter in 0 until 25) {
            EngineCancellation.checkInterrupt(iter)
            evalLogLikAndDeriv(beta, grad, info)
            val step = ProbabilityDistributions.solveLinearSystem(info, grad, p) ?: break
            var maxDelta = 0.0
            for (j in 0 until p) {
                val cappedStep = step[j].coerceIn(-2.0, 2.0)
                beta[j] += cappedStep
                if (abs(cappedStep) > maxDelta) maxDelta = abs(cappedStep)
            }
            if (maxDelta < 1e-7) break
        }
        val llModel = evalLogLikAndDeriv(beta, grad, info)
        val covMat = ProbabilityDistributions.invertMatrix(info, p)
        val chi2 = (2.0 * (llModel - ll0)).coerceAtLeast(0.0)
        val omSig = ProbabilityDistributions.pValueChiSquare(chi2, p.toDouble())
        val zCrit = ProbabilityDistributions.normalInv(1.0 - (1.0 - confidenceLevel.coerceIn(0.5, 0.999)) / 2.0)
        val ciPct = (confidenceLevel * 100.0).toInt()

        val omnibusRecords = listOf(
            PivotRecord(
                dimensions = mapOf("Step" to "Step 1"),
                metrics = mapOf(
                    "-2 Log Likelihood" to fmt3(-2.0 * llModel),
                    "Overall Chi-square" to fmt3(chi2),
                    "df" to p.toString(),
                    "Sig." to ProbabilityDistributions.formatSig(omSig)
                )
            )
        )

        val coeffRecords = (0 until p).map { j ->
            val se = if (covMat != null && covMat[j * p + j] > 0.0) sqrt(covMat[j * p + j]) else Double.NaN
            val wald = if (!se.isNaN() && se > 1e-12) (beta[j] / se) * (beta[j] / se) else 0.0
            val pVal = ProbabilityDistributions.pValueChiSquare(wald, 1.0)
            val expB = exp(beta[j].coerceIn(-20.0, 20.0))
            val lo = if (!se.isNaN()) exp((beta[j] - zCrit * se).coerceIn(-20.0, 20.0)) else Double.NaN
            val hi = if (!se.isNaN()) exp((beta[j] + zCrit * se).coerceIn(-20.0, 20.0)) else Double.NaN
            PivotRecord(
                dimensions = mapOf("Covariate" to covDefs[j].displayHeader(options.outputVarDisplay)),
                metrics = mapOf(
                    "B" to fmt3(beta[j]),
                    "SE" to if (se.isNaN()) "." else fmt3(se),
                    "Wald" to fmt3(wald),
                    "df" to "1",
                    "Sig." to ProbabilityDistributions.formatSig(pVal),
                    "Exp(B)" to fmt3(expB),
                    "$ciPct% CI Lower" to if (lo.isNaN()) "." else fmt3(lo),
                    "$ciPct% CI Upper" to if (hi.isNaN()) "." else fmt3(hi)
                )
            )
        }

        val totalEvents = sortedEv.sum()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Cox Regression"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Omnibus Tests of Model Coefficients",
                title = "Omnibus Tests of Model Coefficients",
                subtitle = "N = $n | Events = $totalEvents | Censored = ${n - totalEvents}",
                allDimensions = listOf("Step"),
                rowDimensions = listOf("Step"),
                colDimensions = emptyList(),
                metricColumns = listOf("-2 Log Likelihood", "Overall Chi-square", "df", "Sig."),
                records = omnibusRecords,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Variables in the Equation",
                title = "Variables in the Equation",
                allDimensions = listOf("Covariate"),
                rowDimensions = listOf("Covariate"),
                colDimensions = emptyList(),
                metricColumns = listOf("B", "SE", "Wald", "df", "Sig.", "Exp(B)", "$ciPct% CI Lower", "$ciPct% CI Upper"),
                records = coeffRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Cox Regression", nodes = nodes)
    }

    /** Analyze > Forecasting > Autocorrelations (ACF/PACF)... */
    fun runAutocorrelations(
        dataset: Dataset,
        varNames: List<String>,
        maxLag: Int = 16,
        diffOrder: Int = 0,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val activeIdx = dataset.getActiveIndices()
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Autocorrelations (ACF / PACF)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        for (v in vars) {
            val col = dataset.getNumericColumn(v.name)
            val buf = PrimitiveDoubleBuffer(activeIdx.size.coerceAtLeast(16))
            for (k in activeIdx.indices) {
                EngineCancellation.checkInterrupt(k)
                val d = col[activeIdx[k]]
                if (!d.isNaN()) buf.add(d)
            }
            var series = buf.toDoubleArray()
            repeat(diffOrder.coerceIn(0, 2)) {
                if (series.size > 2) {
                    series = DoubleArray(series.size - 1) { i -> series[i + 1] - series[i] }
                }
            }
            val n = series.size
            if (n < 6) continue
            val kMax = min(maxLag.coerceIn(1, 32), n - 2)
            val mean = series.sum() / n
            var denom = 0.0
            for (vVal in series) denom += (vVal - mean) * (vVal - mean)
            denom = denom.coerceAtLeast(1e-12)

            val acf = DoubleArray(kMax + 1)
            acf[0] = 1.0
            for (lag in 1..kMax) {
                EngineCancellation.checkInterrupt(lag)
                var num = 0.0
                for (t in lag until n) num += (series[t] - mean) * (series[t - lag] - mean)
                acf[lag] = (num / denom).coerceIn(-1.0, 1.0)
            }

            // Durbin-Levinson for PACF
            val pacf = DoubleArray(kMax + 1)
            val phiPrev = DoubleArray(kMax + 1)
            val phiCurr = DoubleArray(kMax + 1)
            for (k in 1..kMax) {
                var num = acf[k]
                var den = 1.0
                for (j in 1 until k) {
                    num -= phiPrev[j] * acf[k - j]
                    den -= phiPrev[j] * acf[j]
                }
                val pk = if (abs(den) > 1e-12) (num / den).coerceIn(-1.0, 1.0) else 0.0
                phiCurr[k] = pk
                for (j in 1 until k) {
                    phiCurr[j] = phiPrev[j] - pk * phiPrev[k - j]
                }
                for (j in 1..k) phiPrev[j] = phiCurr[j]
                pacf[k] = pk
            }

            val records = mutableListOf<PivotRecord>()
            var boxLjungQ = 0.0
            var sumSqAcf = 0.0
            for (lag in 1..kMax) {
                val r = acf[lag]
                val se = sqrt((1.0 + 2.0 * sumSqAcf) / n)
                sumSqAcf += r * r
                boxLjungQ += n * (n + 2.0) * (r * r) / (n - lag).coerceAtLeast(1)
                val sig = ProbabilityDistributions.pValueChiSquare(boxLjungQ, lag.toDouble())
                records.add(
                    PivotRecord(
                        dimensions = mapOf("Lag" to lag.toString()),
                        metrics = mapOf(
                            "Autocorrelation (ACF)" to fmt3(r),
                            "Std. Error" to fmt3(se),
                            "Partial ACF (PACF)" to fmt3(pacf[lag]),
                            "Box-Ljung Q" to fmt3(boxLjungQ),
                            "df" to lag.toString(),
                            "Sig." to ProbabilityDistributions.formatSig(sig)
                        )
                    )
                )
            }

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Autocorrelations: ${v.name}",
                    title = "Autocorrelations: ${v.displayHeader(options.outputVarDisplay)}",
                    subtitle = "N = $n | Differencing = $diffOrder",
                    allDimensions = listOf("Lag"),
                    rowDimensions = listOf("Lag"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Autocorrelation (ACF)", "Std. Error", "Partial ACF (PACF)", "Box-Ljung Q", "df", "Sig."),
                    records = records,
                    tableLookStyle = look
                )
            )
            nodes.add(
                OutputNode.ChartNode(
                    label = "ACF Chart (${v.name})",
                    chartSpec = ChartSpec(
                        chartType = ChartType.SIMPLE_BAR,
                        title = "Autocorrelation Function (ACF): ${v.name}",
                        xAxisLabel = "Lag",
                        yAxisLabel = "ACF",
                        categories = (1..kMax).map { it.toString() },
                        series = listOf(ChartBarSeries("ACF", (1..kMax).map { acf[it] }))
                    )
                )
            )
            val seqMax = min(n, 48)
            val seqStep = max(1, n / seqMax)
            val seqCats = mutableListOf<String>()
            val seqVals = mutableListOf<Double>()
            var pos = 0
            while (pos < n) {
                seqCats.add((pos + 1).toString())
                seqVals.add(series[pos])
                pos += seqStep
            }
            nodes.add(
                OutputNode.ChartNode(
                    label = "Sequence Chart (${v.name})",
                    chartSpec = ChartSpec(
                        chartType = ChartType.LINE,
                        title = "Sequence Plot: ${v.name}",
                        xAxisLabel = "Observation",
                        yAxisLabel = v.name,
                        categories = seqCats,
                        series = listOf(ChartBarSeries(v.name, seqVals))
                    )
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Autocorrelations (ACF/PACF)", nodes = nodes)
    }

    /** Analyze > ROC Curve... */
    fun runRocCurve(
        dataset: Dataset,
        testVarNames: List<String>,
        stateVarName: String,
        positiveStateValue: String,
        largerMeansPositive: Boolean = true,
        confidenceLevel: Double = 0.95,
        includeDiagonalRef: Boolean = true,
        includeCoordinatesTable: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val testDefs = testVarNames.mapNotNull { dataset.getVariable(it) }
        val stateDef = dataset.getVariable(stateVarName) ?: error("State variable not found")
        val activeIdx = dataset.getActiveIndices()
        val posNum = com.example.model.toLocalizedDoubleOrNull(positiveStateValue)
        val zCrit = ProbabilityDistributions.normalInv(1.0 - (1.0 - confidenceLevel.coerceIn(0.5, 0.999)) / 2.0)
        val ciPct = (confidenceLevel * 100.0).toInt()

        val aucRecords = mutableListOf<PivotRecord>()
        val coordRecords = mutableListOf<PivotRecord>()
        val rocPoints = mutableListOf<ScatterPoint>()
        var totalPos = 0
        var totalNeg = 0

        for (tv in testDefs) {
            val col = dataset.getNumericColumn(tv.name)
            val scoresBuf = PrimitiveDoubleBuffer(activeIdx.size.coerceAtLeast(16))
            val labelsBuf = PrimitiveIntBuffer(activeIdx.size.coerceAtLeast(16))
            var nPos = 0
            var nNeg = 0

            for (k in activeIdx.indices) {
                EngineCancellation.checkInterrupt(k)
                val rIdx = activeIdx[k]
                val sv = col[rIdx]
                if (sv.isNaN()) continue
                val rawState = dataset.cases[rIdx][stateDef.name]
                if (stateDef.isMissingValue(rawState)) continue
                val stNum = com.example.model.toLocalizedDoubleOrNull(rawState)
                val isPos = if (posNum != null && stNum != null) abs(stNum - posNum) < 1e-6 else rawState?.trim() == positiveStateValue.trim()
                scoresBuf.add(sv)
                labelsBuf.add(if (isPos) 1 else 0)
                if (isPos) nPos++ else nNeg++
            }
            if (nPos == 0 || nNeg == 0) continue
            totalPos = nPos; totalNeg = nNeg

            val scores = scoresBuf.toDoubleArray()
            val labels = labelsBuf.toIntArray()
            val n = scores.size

            // Sort by oriented score descending (higher oriented score = stronger positive signal)
            val order = Array(n) { it }
            Arrays.sort(order) { a, b ->
                val sa = if (largerMeansPositive) scores[a] else -scores[a]
                val sb = if (largerMeansPositive) scores[b] else -scores[b]
                sb.compareTo(sa)
            }

            // Compute ROC points & trapezoidal AUC
            val fprList = PrimitiveDoubleBuffer(n + 2)
            val tprList = PrimitiveDoubleBuffer(n + 2)
            val cutList = PrimitiveDoubleBuffer(n + 2)
            fprList.add(0.0); tprList.add(0.0); cutList.add(Double.POSITIVE_INFINITY)

            var tp = 0
            var fp = 0
            var auc = 0.0
            var prevFpr = 0.0
            var prevTpr = 0.0
            var bestJ = -1.0
            var bestCut = scores[order[0]]
            var bestSens = 0.0
            var bestFpr = 0.0

            var i = 0
            while (i < n) {
                EngineCancellation.checkInterrupt(i)
                val curRaw = scores[order[i]]
                val curOrient = if (largerMeansPositive) curRaw else -curRaw
                var j = i
                while (j + 1 < n) {
                    val nxtOrient = if (largerMeansPositive) scores[order[j + 1]] else -scores[order[j + 1]]
                    if (abs(nxtOrient - curOrient) > 1e-12) break
                    j++
                }
                for (m in i..j) {
                    if (labels[order[m]] == 1) tp++ else fp++
                }
                val tpr = tp.toDouble() / nPos
                val fpr = fp.toDouble() / nNeg
                auc += 0.5 * (fpr - prevFpr) * (tpr + prevTpr)
                prevFpr = fpr; prevTpr = tpr
                fprList.add(fpr); tprList.add(tpr); cutList.add(curRaw)

                val youdenJ = tpr - fpr
                if (youdenJ > bestJ) {
                    bestJ = youdenJ
                    bestCut = curRaw
                    bestSens = tpr
                    bestFpr = fpr
                }
                i = j + 1
            }
            if (prevFpr < 1.0 || prevTpr < 1.0) {
                auc += 0.5 * (1.0 - prevFpr) * (1.0 + prevTpr)
                fprList.add(1.0); tprList.add(1.0); cutList.add(Double.NEGATIVE_INFINITY)
            }

            // Hanley-McNeil SE under alternative & null SE
            val q1 = auc / (2.0 - auc).coerceAtLeast(1e-6)
            val q2 = (2.0 * auc * auc) / (1.0 + auc)
            val seAuc = sqrt(((auc * (1.0 - auc) + (nPos - 1) * (q1 - auc * auc) + (nNeg - 1) * (q2 - auc * auc)) / (nPos.toDouble() * nNeg)).coerceAtLeast(1e-12))
            val seNull = sqrt((nPos + nNeg + 1.0) / (12.0 * nPos * nNeg))
            val zStat = (auc - 0.5) / seNull.coerceAtLeast(1e-12)
            val pVal = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(zStat)))
            val ciLo = (auc - zCrit * seAuc).coerceIn(0.0, 1.0)
            val ciHi = (auc + zCrit * seAuc).coerceIn(0.0, 1.0)

            aucRecords.add(
                PivotRecord(
                    dimensions = mapOf("Test Result Variable(s)" to tv.displayHeader(options.outputVarDisplay)),
                    metrics = mapOf(
                        "Area" to fmt3(auc),
                        "Std. Error" to fmt3(seAuc),
                        "Asymptotic Sig." to ProbabilityDistributions.formatSig(pVal),
                        "$ciPct% CI Lower" to fmt3(ciLo),
                        "$ciPct% CI Upper" to fmt3(ciHi),
                        "Optimal Cutoff (Youden J)" to "${fmt3(bestCut)} (Sens=${fmt3(bestSens)}, 1-Spec=${fmt3(bestFpr)})"
                    )
                )
            )

            val fprs = fprList.toDoubleArray()
            val tprs = tprList.toDoubleArray()
            val cuts = cutList.toDoubleArray()
            val stepPlot = max(1, fprs.size / 120)
            for (idx in fprs.indices step stepPlot) {
                rocPoints.add(ScatterPoint(fprs[idx], tprs[idx], tv.name))
            }
            if ((fprs.size - 1) % stepPlot != 0) {
                rocPoints.add(ScatterPoint(fprs.last(), tprs.last(), tv.name))
            }

            if (includeCoordinatesTable) {
                val stepTbl = max(1, fprs.size / 35)
                for (idx in fprs.indices step stepTbl) {
                    val cutTxt = when {
                        cuts[idx].isInfinite() && cuts[idx] > 0 -> ">Max"
                        cuts[idx].isInfinite() && cuts[idx] < 0 -> "<Min"
                        else -> fmt3(cuts[idx])
                    }
                    coordRecords.add(
                        PivotRecord(
                            dimensions = mapOf("Variable" to tv.name, "Cutoff" to cutTxt),
                            metrics = mapOf("Sensitivity" to fmt3(tprs[idx]), "1 - Specificity" to fmt3(fprs[idx]))
                        )
                    )
                }
            }
        }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "ROC Curve"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Area Under the Curve",
                title = "Area Under the Curve",
                subtitle = "State Variable: $stateVarName ($positiveStateValue) | Positive N = $totalPos, Negative N = $totalNeg",
                allDimensions = listOf("Test Result Variable(s)"),
                rowDimensions = listOf("Test Result Variable(s)"),
                colDimensions = emptyList(),
                metricColumns = listOf("Area", "Std. Error", "Asymptotic Sig.", "$ciPct% CI Lower", "$ciPct% CI Upper", "Optimal Cutoff (Youden J)"),
                records = aucRecords,
                tableLookStyle = look
            )
        )
        if (rocPoints.isNotEmpty()) {
            nodes.add(
                OutputNode.ChartNode(
                    label = "ROC Curve Plot",
                    chartSpec = ChartSpec(
                        chartType = ChartType.SCATTER,
                        title = "ROC Curve",
                        subtitle = "Diagonal segments are produced by ties",
                        xAxisLabel = "1 - Specificity",
                        yAxisLabel = "Sensitivity",
                        scatterPoints = rocPoints,
                        sampleCount = rocPoints.size,
                        referenceLine = includeDiagonalRef
                    )
                )
            )
        }
        if (includeCoordinatesTable && coordRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Coordinates of the Curve",
                    title = "Coordinates of the Curve",
                    allDimensions = listOf("Variable", "Cutoff"),
                    rowDimensions = listOf("Variable", "Cutoff"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Sensitivity", "1 - Specificity"),
                    records = coordRecords,
                    tableLookStyle = look
                )
            )
        }
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "ROC Curve", nodes = nodes)
    }

    private fun fmt1(v: Double): String = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double): String = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double): String = com.example.model.formatCleanDecimal(v, 3)
}
