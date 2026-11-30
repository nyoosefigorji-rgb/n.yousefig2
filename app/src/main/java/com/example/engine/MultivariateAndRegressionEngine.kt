package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartBarSeries
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.MediationDiagramData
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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class RegressionMethod(val label: String) {
    ENTER("Enter"),
    STEPWISE("Stepwise"),
    FORWARD("Forward"),
    BACKWARD("Backward")
}

enum class FactorRotation(val label: String) {
    NONE("None"),
    VARIMAX("Varimax"),
    QUARTIMAX("Quartimax"),
    EQUAMAX("Equamax"),
    OBLIMIN("Direct Oblimin"),
    PROMAX("Promax")
}

enum class NonlinearPreset(val label: String, val formula: String, val paramNames: List<String>, val defaultInit: DoubleArray) {
    EXPONENTIAL("Exponential Asymptotic", "b1 + b2 * exp(b3 * x)", listOf("b1", "b2", "b3"), doubleArrayOf(10.0, 5.0, -0.05)),
    LOGISTIC("Logistic Growth", "b1 / (1 + b2 * exp(-b3 * x))", listOf("b1", "b2", "b3"), doubleArrayOf(100.0, 5.0, 0.1)),
    GOMPERTZ("Gompertz Growth", "b1 * exp(-b2 * exp(-b3 * x))", listOf("b1", "b2", "b3"), doubleArrayOf(100.0, 2.0, 0.1)),
    MICHAELIS_MENTEN("Michaelis-Menten", "(b1 * x) / (b2 + x)", listOf("b1", "b2"), doubleArrayOf(50.0, 10.0)),
    POWER("Power Model", "b1 * (x ^ b2)", listOf("b1", "b2"), doubleArrayOf(2.0, 0.5))
}

data class LinearRegressionResult(
    val r: Double,
    val r2: Double,
    val adjR2: Double,
    val seEst: Double,
    val durbinWatson: Double,
    val ssReg: Double,
    val ssRes: Double,
    val dfReg: Int,
    val dfRes: Int,
    val fVal: Double,
    val fSig: Double,
    val betas: DoubleArray, // index 0 = intercept, 1..p = predictors
    val seBetas: DoubleArray,
    val stdBetas: DoubleArray, // index 0 unused, 1..p = standardized Beta
    val tVals: DoubleArray,
    val pVals: DoubleArray,
    val tolerances: DoubleArray,
    val vifs: DoubleArray,
    val invXtX: DoubleArray? = null
)

data class LinearRegressionSaveConfig(
    val saveUnstdPred: Boolean = false,
    val saveStdPred: Boolean = false,
    val saveUnstdResid: Boolean = false,
    val saveStdResid: Boolean = false,
    val saveCooks: Boolean = false,
    val saveLeverage: Boolean = false
) {
    val anySelected: Boolean
        get() = saveUnstdPred || saveStdPred || saveUnstdResid || saveStdResid || saveCooks || saveLeverage
}

object MultivariateAndRegressionEngine {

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

    // -------------------------------------------------------------------------
    // 1. LINEAR & HIERARCHICAL REGRESSION
    // -------------------------------------------------------------------------
    fun runLinearRegression(
        dataset: Dataset,
        depVarName: String,
        blocks: List<List<String>>,
        method: RegressionMethod,
        includeCollinearity: Boolean,
        includeDurbinWatson: Boolean,
        includeR2Change: Boolean,
        includeConfidenceIntervals: Boolean,
        entryAlpha: Double = 0.05,
        removalAlpha: Double = 0.10,
        confidenceLevel: Double? = null,
        includeConstant: Boolean = true,
        includeDescriptives: Boolean = false,
        includePartPartial: Boolean = false,
        includeResidualPlots: Boolean = false,
        includeCasewiseOutliers: Boolean = false,
        missingMode: String? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection = runLinearRegressionWithSave(
        dataset = dataset,
        depVarName = depVarName,
        blocks = blocks,
        method = method,
        includeCollinearity = includeCollinearity,
        includeDurbinWatson = includeDurbinWatson,
        includeR2Change = includeR2Change,
        includeConfidenceIntervals = includeConfidenceIntervals,
        entryAlpha = entryAlpha,
        removalAlpha = removalAlpha,
        confidenceLevel = confidenceLevel,
        includeConstant = includeConstant,
        includeDescriptives = includeDescriptives,
        includePartPartial = includePartPartial,
        includeResidualPlots = includeResidualPlots,
        includeCasewiseOutliers = includeCasewiseOutliers,
        missingMode = missingMode,
        saveConfig = LinearRegressionSaveConfig(),
        options = options,
        syntaxUsed = syntaxUsed
    ).section

    fun runLinearRegressionWithSave(
        dataset: Dataset,
        depVarName: String,
        blocks: List<List<String>>,
        method: RegressionMethod,
        includeCollinearity: Boolean,
        includeDurbinWatson: Boolean,
        includeR2Change: Boolean,
        includeConfidenceIntervals: Boolean,
        entryAlpha: Double = 0.05,
        removalAlpha: Double = 0.10,
        confidenceLevel: Double? = null,
        includeConstant: Boolean = true,
        includeDescriptives: Boolean = false,
        includePartPartial: Boolean = false,
        includeResidualPlots: Boolean = false,
        includeCasewiseOutliers: Boolean = false,
        missingMode: String? = null,
        saveConfig: LinearRegressionSaveConfig = LinearRegressionSaveConfig(),
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val ciAlpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val effEntry = entryAlpha.coerceIn(0.001, 0.99)
        val effRemoval = max(effEntry + 0.001, removalAlpha.coerceIn(0.002, 0.999))
        val effectiveMissing = (missingMode ?: if (options.defaultMissingPairwise) "PAIRWISE" else "LISTWISE").uppercase(Locale.US)

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Regression"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val depVar = dataset.getVariable(depVarName)
        val cleanBlocks = blocks.map { blk -> blk.filter { !it.equals(depVarName, true) && dataset.getVariable(it) != null }.distinct() }.filter { it.isNotEmpty() }
        val allPredictors = cleanBlocks.flatten().distinct()
        if (depVar == null || allPredictors.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "Regression Error", body = "Select a numeric dependent variable and at least one independent predictor."))
            return ProcedureWithDatasetResult(OutputSection(title = "Regression", nodes = nodes))
        }

        val predVars = allPredictors.mapNotNull { dataset.getVariable(it) }
        val activeRows = dataset.activeCases()
        val pTotal = predVars.size
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeRows.size, pTotal + 2, 16.0) +
            pTotal.toLong() * pTotal.toLong() * 32L
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Regression Memory Guard",
                    body = "Matrix size (${activeRows.size} cases x $pTotal predictors) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Filter cases or select fewer predictors."
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "Regression", nodes = nodes))
        }

        val initCap = min(activeRows.size, 256).coerceAtLeast(32)
        val xBuilders = Array(pTotal) { PrimitiveDoubleBuffer(initCap) }
        val yBuilder = PrimitiveDoubleBuffer(initCap)
        val rowCaseNumBuilder = PrimitiveIntBuffer(initCap)
        val tmpRow = DoubleArray(pTotal)

        // Compute variable means first if Mean substitution is selected
        val colMeans = DoubleArray(pTotal + 1)
        if (effectiveMissing == "MEAN") {
            var ySum = 0.0; var yCnt = 0
            val pSums = DoubleArray(pTotal); val pCnts = IntArray(pTotal)
            var mIdx = 0
            for (r in activeRows) {
                EngineCancellation.checkInterrupt(mIdx++)
                val yr = r[depVar.name]
                if (!depVar.isMissingValue(yr)) com.example.model.toLocalizedDoubleOrNull(yr)?.let { ySum += it; yCnt++ }
                for (j in 0 until pTotal) {
                    val xr = r[predVars[j].name]
                    if (!predVars[j].isMissingValue(xr)) com.example.model.toLocalizedDoubleOrNull(xr)?.let { pSums[j] += it; pCnts[j]++ }
                }
            }
            colMeans[0] = if (yCnt > 0) ySum / yCnt else 0.0
            for (j in 0 until pTotal) colMeans[j + 1] = if (pCnts[j] > 0) pSums[j] / pCnts[j] else 0.0
        }

        var rIdx = 0
        for (r in activeRows) {
            EngineCancellation.checkInterrupt(rIdx)
            val caseNum = rIdx + 1
            rIdx++
            val yr = r[depVar.name]
            val yParsed = if (depVar.isMissingValue(yr)) null else com.example.model.toLocalizedDoubleOrNull(yr)
            if (effectiveMissing == "MEAN") {
                var anyValid = yParsed != null
                val yv = yParsed ?: colMeans[0]
                for (j in 0 until pTotal) {
                    val xr = r[predVars[j].name]
                    val xv = if (predVars[j].isMissingValue(xr)) null else com.example.model.toLocalizedDoubleOrNull(xr)
                    if (xv != null) anyValid = true
                    tmpRow[j] = xv ?: colMeans[j + 1]
                }
                if (anyValid) {
                    for (j in 0 until pTotal) xBuilders[j].add(tmpRow[j])
                    yBuilder.add(yv)
                    rowCaseNumBuilder.add(caseNum)
                }
            } else {
                if (yParsed == null) continue
                var ok = true
                for (j in 0 until pTotal) {
                    val xr = r[predVars[j].name]
                    if (predVars[j].isMissingValue(xr)) { ok = false; break }
                    val xv = com.example.model.toLocalizedDoubleOrNull(xr)
                    if (xv == null) { ok = false; break }
                    tmpRow[j] = xv
                }
                if (ok) {
                    for (j in 0 until pTotal) xBuilders[j].add(tmpRow[j])
                    yBuilder.add(yParsed)
                    rowCaseNumBuilder.add(caseNum)
                }
            }
        }

        val n = yBuilder.size
        if (n <= pTotal + (if (includeConstant) 2 else 1)) {
            nodes.add(OutputNode.TextNode(title = "Regression Warning", body = "Insufficient valid cases (N=$n) for $pTotal predictors."))
            return ProcedureWithDatasetResult(OutputSection(title = "Regression", nodes = nodes))
        }

        val yArr = yBuilder.toDoubleArray()
        val xCols = Array(pTotal) { j -> xBuilders[j].toDoubleArray() }
        val rowCaseNumbers = rowCaseNumBuilder.toIntArray()

        var updatedDataset: Dataset? = null
        val savedVarNames = mutableListOf<String>()
        val rowOrigIndices = dataset.getActiveIndices()
        val validOrigIndices = PrimitiveIntBuffer(initCap)
        val modelSummaryRecs = mutableListOf<PivotRecord>()
        val anovaRecs = mutableListOf<PivotRecord>()
        val coeffRecs = mutableListOf<PivotRecord>()
        val excludedRecs = mutableListOf<PivotRecord>()

        try {
            if (includeDescriptives) {
                val descRecs = mutableListOf<PivotRecord>()
                val yM = yArr.average()
                val ySd = sqrt(yArr.sumOf { (it - yM) * (it - yM) } / (n - 1).coerceAtLeast(1))
                descRecs.add(PivotRecord(mapOf("Variable" to depVar.displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(yM), "Std. Deviation" to fmt3(ySd), "N" to "$n")))
                predVars.forEachIndexed { j, pv ->
                    val xm = xCols[j].average()
                    val xsd = sqrt(xCols[j].sumOf { (it - xm) * (it - xm) } / (n - 1).coerceAtLeast(1))
                    descRecs.add(PivotRecord(mapOf("Variable" to pv.displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(xm), "Std. Deviation" to fmt3(xsd), "N" to "$n")))
                }
                nodes.add(PivotNode("Descriptive Statistics", "Descriptive Statistics", listOf("Variable"), listOf("Variable"), emptyList(), listOf("Mean", "Std. Deviation", "N"), descRecs, look))
            }

            // Determine step sequence of predictor index lists
            val modelSteps = mutableListOf<Pair<String, List<Int>>>()
            when (method) {
                RegressionMethod.ENTER -> {
                    val cumulative = mutableListOf<Int>()
                    cleanBlocks.forEachIndexed { bIdx, blk ->
                        blk.forEach { name ->
                            val idx = predVars.indexOfFirst { it.name == name }
                            if (idx >= 0 && idx !in cumulative) cumulative.add(idx)
                        }
                        modelSteps.add("Model ${bIdx + 1}" to cumulative.toList())
                    }
                }
                RegressionMethod.FORWARD -> {
                    val active = mutableListOf<Int>()
                    val remaining = (0 until pTotal).toMutableList()
                    var stepNum = 1
                    while (remaining.isNotEmpty()) {
                        EngineCancellation.checkNow()
                        var bestIdx = -1; var bestP = 1.0
                        for (cand in remaining) {
                            val res = fitOls(yArr, xCols, active + cand, includeConstant) ?: continue
                            val pLast = res.pVals.last()
                            if (pLast < bestP) { bestP = pLast; bestIdx = cand }
                        }
                        if (bestIdx >= 0 && bestP <= effEntry) {
                            active.add(bestIdx)
                            remaining.remove(bestIdx)
                            modelSteps.add("Model ${stepNum++}" to active.toList())
                        } else break
                    }
                    if (modelSteps.isEmpty()) {
                        nodes.add(OutputNode.TextNode(title = "Forward Notice", body = "No variables met the p <= ${formatAlpha(effEntry)} entry criterion. Showing full Enter model."))
                        modelSteps.add("Model 1" to (0 until pTotal).toList())
                    }
                }
                RegressionMethod.BACKWARD -> {
                    val active = (0 until pTotal).toMutableList()
                    var stepNum = 1
                    modelSteps.add("Model ${stepNum++}" to active.toList())
                    while (active.size > 1) {
                        EngineCancellation.checkNow()
                        val res = fitOls(yArr, xCols, active, includeConstant) ?: break
                        val offset = if (includeConstant) 1 else 0
                        var worstPos = -1; var worstP = 0.0
                        for (k in active.indices) {
                            val pk = res.pVals[k + offset]
                            if (pk > effRemoval && pk > worstP) { worstP = pk; worstPos = k }
                        }
                        if (worstPos >= 0) {
                            active.removeAt(worstPos)
                            modelSteps.add("Model ${stepNum++}" to active.toList())
                        } else break
                    }
                }
                RegressionMethod.STEPWISE -> {
                    val active = mutableListOf<Int>()
                    val remaining = (0 until pTotal).toMutableList()
                    var stepNum = 1
                    while (remaining.isNotEmpty()) {
                        EngineCancellation.checkNow()
                        var bestIdx = -1
                        var bestP = 1.0
                        for (cand in remaining) {
                            EngineCancellation.checkNow()
                            val trial = active + cand
                            val res = fitOls(yArr, xCols, trial, includeConstant) ?: continue
                            val pLast = res.pVals.last()
                            if (pLast < bestP) { bestP = pLast; bestIdx = cand }
                        }
                        if (bestIdx >= 0 && bestP <= effEntry) {
                            active.add(bestIdx)
                            remaining.remove(bestIdx)
                            if (active.size > 1) {
                                val resNow = fitOls(yArr, xCols, active, includeConstant)
                                if (resNow != null) {
                                    val offset = if (includeConstant) 1 else 0
                                    var worstPos = -1; var worstP = 0.0
                                    for (k in active.indices) {
                                        if (resNow.pVals[k + offset] > effRemoval && resNow.pVals[k + offset] > worstP) {
                                            worstP = resNow.pVals[k + offset]; worstPos = k
                                        }
                                    }
                                    if (worstPos >= 0) {
                                        val removed = active.removeAt(worstPos)
                                        remaining.add(removed)
                                    }
                                }
                            }
                            modelSteps.add("Model ${stepNum++}" to active.toList())
                        } else break
                    }
                    if (modelSteps.isEmpty()) {
                        nodes.add(OutputNode.TextNode(title = "Stepwise Notice", body = "No variables met the p <= ${formatAlpha(effEntry)} entry criterion. Showing full Enter model."))
                        modelSteps.add("Model 1" to (0 until pTotal).toList())
                    }
                }
            }

            var prevR2 = 0.0
            var prevDfReg = 0
            var lastRes: LinearRegressionResult? = null
            var lastActiveIdx: List<Int> = emptyList()

            modelSteps.forEach { (modelLabel, activeIdx) ->
                val res = fitOls(yArr, xCols, activeIdx, includeConstant) ?: return@forEach
                lastRes = res
                lastActiveIdx = activeIdx
                val dfChange = (res.dfReg - prevDfReg).coerceAtLeast(1)
                val r2Change = res.r2 - prevR2
                val msRes = (res.ssRes / res.dfRes).coerceAtLeast(1e-12)
                val ssTotal = res.ssReg + res.ssRes
                val fChange = if (dfChange > 0 && ssTotal > 1e-12) ((r2Change * ssTotal) / dfChange) / msRes else 0.0
                val pChange = ProbabilityDistributions.pValueF(fChange.coerceAtLeast(0.0), dfChange.toDouble(), res.dfRes.toDouble())

                val sumMetrics = linkedMapOf(
                    "R" to fmt3(res.r),
                    "R Square" to fmt3(res.r2),
                    "Adjusted R Square" to fmt3(res.adjR2),
                    "Std. Error of Estimate" to fmt3(res.seEst)
                )
                if (includeR2Change) {
                    sumMetrics["R Square Change"] = fmt3(r2Change)
                    sumMetrics["F Change"] = fmt3(fChange)
                    sumMetrics["df1"] = dfChange.toString()
                    sumMetrics["df2"] = res.dfRes.toString()
                    sumMetrics["Sig. F Change"] = ProbabilityDistributions.formatSig(pChange)
                }
                if (includeDurbinWatson) {
                    sumMetrics["Durbin-Watson"] = fmt3(res.durbinWatson)
                }
                modelSummaryRecs.add(PivotRecord(mapOf("Model" to modelLabel), sumMetrics))

                anovaRecs.add(PivotRecord(mapOf("Model" to modelLabel, "Source" to "Regression"), mapOf("Sum of Squares" to fmt3(res.ssReg), "df" to "${res.dfReg}", "Mean Square" to fmt3(res.ssReg / res.dfReg), "F" to fmt3(res.fVal), "Sig." to ProbabilityDistributions.formatSig(res.fSig), "Decision (α)" to decisionLabel(res.fSig, ciAlpha))))
                anovaRecs.add(PivotRecord(mapOf("Model" to modelLabel, "Source" to "Residual"), mapOf("Sum of Squares" to fmt3(res.ssRes), "df" to "${res.dfRes}", "Mean Square" to fmt3(msRes), "F" to "", "Sig." to "", "Decision (α)" to "")))
                anovaRecs.add(PivotRecord(mapOf("Model" to modelLabel, "Source" to "Total"), mapOf("Sum of Squares" to fmt3(ssTotal), "df" to "${res.dfReg + res.dfRes}", "Mean Square" to "", "F" to "", "Sig." to "", "Decision (α)" to ""), isTotalRow = true))

                val tCrit = ProbabilityDistributions.tCritical(res.dfRes.toDouble(), ciAlpha)
                val offset = if (includeConstant) 1 else 0
                if (includeConstant) {
                    coeffRecs.add(buildCoeffRecord(modelLabel, "(Constant)", 0, isIntercept = true, res, null, tCrit, ciLbl, includeCollinearity, includeConfidenceIntervals, includePartPartial))
                }
                activeIdx.forEachIndexed { pos, origIdx ->
                    val predHeader = predVars[origIdx].displayHeader(options.outputVarDisplay)
                    val zeroOrder = InferentialAndScaleEngine.pearson(xCols[origIdx], yArr)
                    coeffRecs.add(buildCoeffRecord(modelLabel, predHeader, pos + offset, isIntercept = false, res, zeroOrder, tCrit, ciLbl, includeCollinearity, includeConfidenceIntervals, includePartPartial))
                }

                // Excluded variables for this model
                val excludedIdx = (0 until pTotal).filter { it !in activeIdx }
                for (exIdx in excludedIdx) {
                    val trial = activeIdx + exIdx
                    val trialRes = fitOls(yArr, xCols, trial, includeConstant)
                    val exBeta = trialRes?.stdBetas?.last() ?: 0.0
                    val exT = trialRes?.tVals?.last() ?: 0.0
                    val exP = trialRes?.pVals?.last() ?: 1.0
                    val exTol = trialRes?.tolerances?.last() ?: 1.0
                    excludedRecs.add(
                        PivotRecord(
                            dimensions = mapOf("Model" to modelLabel, "Variable" to predVars[exIdx].displayHeader(options.outputVarDisplay)),
                            metrics = mapOf(
                                "Beta In" to fmt3(exBeta),
                                "t" to fmt3(exT),
                                "Sig." to ProbabilityDistributions.formatSig(exP),
                                "Min Tolerance" to fmt3(exTol)
                            )
                        )
                    )
                }

                prevR2 = res.r2
                prevDfReg = res.dfReg
            }

            val summaryCols = modelSummaryRecs.firstOrNull()?.metrics?.keys?.toList() ?: listOf("R", "R Square", "Adjusted R Square", "Std. Error of Estimate")
            val coeffCols = coeffRecs.firstOrNull()?.metrics?.keys?.toList() ?: listOf("B", "Std. Error", "Beta", "t", "Sig.")

            nodes.add(PivotNode("Model Summary", "Model Summary (Dependent: ${depVar.name})", listOf("Model"), listOf("Model"), emptyList(), summaryCols, modelSummaryRecs, look))
            nodes.add(PivotNode("ANOVA", "ANOVA", listOf("Model", "Source"), listOf("Model", "Source"), emptyList(), listOf("Sum of Squares", "df", "Mean Square", "F", "Sig.", "Decision (α)"), anovaRecs, look))
            nodes.add(PivotNode("Coefficients", "Coefficients", listOf("Model", "Predictor"), listOf("Model", "Predictor"), emptyList(), coeffCols, coeffRecs, look))
            if (excludedRecs.isNotEmpty()) {
                nodes.add(PivotNode("Excluded Variables", "Excluded Variables", listOf("Model", "Variable"), listOf("Model", "Variable"), emptyList(), listOf("Beta In", "t", "Sig.", "Min Tolerance"), excludedRecs, look))
            }

            // Residual Diagnostics, Plots & /SAVE Variables on final model
            val finalRes = lastRes
            if (finalRes != null && (includeResidualPlots || includeCasewiseOutliers || saveConfig.anySelected)) {
                val predArr = DoubleArray(n)
                val residArr = DoubleArray(n)
                val offset = if (includeConstant) 1 else 0
                for (i in 0 until n) {
                    var yHat = if (includeConstant) finalRes.betas[0] else 0.0
                    lastActiveIdx.forEachIndexed { pos, origIdx -> yHat += finalRes.betas[pos + offset] * xCols[origIdx][i] }
                    predArr[i] = yHat
                    residArr[i] = yArr[i] - yHat
                }
                val pMean = predArr.average()
                var pSs = 0.0; for (v in predArr) pSs += (v - pMean) * (v - pMean)
                val pSd = sqrt(pSs / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)
                val seEst = finalRes.seEst.coerceAtLeast(1e-9)

                val zPred = DoubleArray(n) { (predArr[it] - pMean) / pSd }
                val zResid = DoubleArray(n) { residArr[it] / seEst }

                if (saveConfig.anySelected) {
                    val mDim = finalRes.betas.size
                    val invMat = finalRes.invXtX
                    val msRes = (finalRes.ssRes / finalRes.dfRes.coerceAtLeast(1)).coerceAtLeast(1e-12)
                    val levArr = if ((saveConfig.saveLeverage || saveConfig.saveCooks) && invMat != null) DoubleArray(n) else null
                    val cookArr = if (saveConfig.saveCooks && invMat != null) DoubleArray(n) else null
                    if (levArr != null && invMat != null) {
                        val xVec = DoubleArray(mDim)
                        val tmpVec = DoubleArray(mDim)
                        for (i in 0 until n) {
                            if (includeConstant) xVec[0] = 1.0
                            lastActiveIdx.forEachIndexed { pos, origIdx -> xVec[pos + offset] = xCols[origIdx][i] }
                            var h = 0.0
                            for (a in 0 until mDim) {
                                var s = 0.0
                                for (b in 0 until mDim) s += invMat[a * mDim + b] * xVec[b]
                                tmpVec[a] = s
                                h += xVec[a] * s
                            }
                            val hSafe = h.coerceIn(0.0, 0.999999)
                            levArr[i] = hSafe
                            if (cookArr != null) {
                                val denom = mDim * msRes * (1.0 - hSafe).pow(2)
                                cookArr[i] = if (denom > 1e-12) (residArr[i] * residArr[i] * hSafe) / denom else 0.0
                            }
                        }
                    }

                    val existingNames = dataset.variables.map { it.name }.toMutableList()
                    fun uniqueSaveName(base: String): String {
                        var cand = base; var suf = 1
                        while (existingNames.any { it.equals(cand, true) }) {
                            cand = "${base.substringBefore("_")}_${++suf}"
                        }
                        existingNames.add(cand)
                        return cand
                    }
                    val saveCols = mutableListOf<Triple<VariableDef, DoubleArray, String>>()
                    if (saveConfig.saveUnstdPred) saveCols.add(Triple(VariableDef(uniqueSaveName("PRE_1"), VariableType.NUMERIC, 10, 4, "Unstandardized Predicted Value", measure = MeasurementLevel.SCALE), predArr, "Unstandardized Predicted"))
                    if (saveConfig.saveStdPred) saveCols.add(Triple(VariableDef(uniqueSaveName("ZPR_1"), VariableType.NUMERIC, 10, 4, "Standardized Predicted Value", measure = MeasurementLevel.SCALE), zPred, "Standardized Predicted"))
                    if (saveConfig.saveUnstdResid) saveCols.add(Triple(VariableDef(uniqueSaveName("RES_1"), VariableType.NUMERIC, 10, 4, "Unstandardized Residual", measure = MeasurementLevel.SCALE), residArr, "Unstandardized Residual"))
                    if (saveConfig.saveStdResid) saveCols.add(Triple(VariableDef(uniqueSaveName("ZRE_1"), VariableType.NUMERIC, 10, 4, "Standardized Residual", measure = MeasurementLevel.SCALE), zResid, "Standardized Residual"))
                    if (saveConfig.saveCooks && cookArr != null) saveCols.add(Triple(VariableDef(uniqueSaveName("COO_1"), VariableType.NUMERIC, 10, 5, "Cook's Distance", measure = MeasurementLevel.SCALE), cookArr, "Cook's Distance"))
                    if (saveConfig.saveLeverage && levArr != null) saveCols.add(Triple(VariableDef(uniqueSaveName("LEV_1"), VariableType.NUMERIC, 10, 5, "Centered Leverage Value", measure = MeasurementLevel.SCALE), levArr, "Leverage"))

                    if (saveCols.isNotEmpty()) {
                        val validRowLookup = HashMap<Int, Int>(n * 2)
                        var activeCursor = 0
                        for (pos in rowCaseNumbers.indices) {
                            val caseOrdinal = rowCaseNumbers[pos] - 1
                            if (caseOrdinal in rowOrigIndices.indices) {
                                validRowLookup[rowOrigIndices[caseOrdinal]] = pos
                            }
                            activeCursor++
                        }
                        val allNewVars = dataset.variables + saveCols.map { it.first }
                        val allColNames = allNewVars.map { it.name }
                        val colIdxMap = CompactRowMap.buildIndex(allColNames)
                        val newCases = ArrayList<Map<String, String>>(dataset.cases.size)
                        for (origR in dataset.cases.indices) {
                            val row = dataset.cases[origR]
                            val matchPos = validRowLookup[origR]
                            val arr = Array(allColNames.size) { c ->
                                if (c < dataset.variables.size) {
                                    row[allColNames[c]].orEmpty()
                                } else {
                                    val sIdx = c - dataset.variables.size
                                    if (matchPos != null) com.example.model.formatCleanDecimal(saveCols[sIdx].second[matchPos], saveCols[sIdx].first.decimals) else ""
                                }
                            }
                            newCases.add(CompactRowMap(colIdxMap, arr))
                        }
                        updatedDataset = dataset.copy(variables = allNewVars, cases = newCases)
                        saveCols.forEach { savedVarNames.add("${it.first.name} (${it.third})") }
                        nodes.add(
                            OutputNode.TextNode(
                                title = "Saved Regression Variables",
                                body = "Appended to active dataset: ${savedVarNames.joinToString(", ")}"
                            )
                        )
                    }
                }

                if (includeCasewiseOutliers) {
                    val rsRecs = listOf(
                        PivotRecord(mapOf("Statistic" to "Predicted Value"), mapOf("Minimum" to fmt3(predArr.min()), "Maximum" to fmt3(predArr.max()), "Mean" to fmt3(pMean), "Std. Deviation" to fmt3(pSd), "N" to "$n")),
                        PivotRecord(mapOf("Statistic" to "Residual"), mapOf("Minimum" to fmt3(residArr.min()), "Maximum" to fmt3(residArr.max()), "Mean" to fmt3(residArr.average()), "Std. Deviation" to fmt3(seEst), "N" to "$n")),
                        PivotRecord(mapOf("Statistic" to "Std. Predicted Value"), mapOf("Minimum" to fmt3(zPred.min()), "Maximum" to fmt3(zPred.max()), "Mean" to "0.000", "Std. Deviation" to "1.000", "N" to "$n")),
                        PivotRecord(mapOf("Statistic" to "Std. Residual"), mapOf("Minimum" to fmt3(zResid.min()), "Maximum" to fmt3(zResid.max()), "Mean" to fmt3(zResid.average()), "Std. Deviation" to fmt3(sqrt(zResid.sumOf { it * it } / (n - 1).coerceAtLeast(1))), "N" to "$n"))
                    )
                    nodes.add(PivotNode("Residuals Statistics", "Residuals Statistics", listOf("Statistic"), listOf("Statistic"), emptyList(), listOf("Minimum", "Maximum", "Mean", "Std. Deviation", "N"), rsRecs, look))

                    val outlierRecs = mutableListOf<PivotRecord>()
                    for (i in 0 until n) {
                        if (abs(zResid[i]) > 3.0) {
                            outlierRecs.add(
                                PivotRecord(
                                    mapOf("Case" to "${rowCaseNumbers[i]}"),
                                    mapOf("Std. Residual" to fmt3(zResid[i]), depVar.name to fmt3(yArr[i]), "Predicted Value" to fmt3(predArr[i]), "Residual" to fmt3(residArr[i]))
                                )
                            )
                        }
                    }
                    if (outlierRecs.isNotEmpty()) {
                        nodes.add(PivotNode("Casewise Diagnostics", "Casewise Diagnostics (|Std. Residual| > 3)", listOf("Case"), listOf("Case"), emptyList(), listOf("Std. Residual", depVar.name, "Predicted Value", "Residual"), outlierRecs, look))
                    }
                }

                if (includeResidualPlots) {
                    val sampleStride = if (n > 600) n / 600.0 else 1.0
                    val sampleCnt = min(n, 600)
                    val scatterPts = ArrayList<ScatterPoint>(sampleCnt)
                    for (k in 0 until sampleCnt) {
                        val idx = (k * sampleStride).toInt().coerceAtMost(n - 1)
                        scatterPts.add(ScatterPoint(x = zPred[idx], y = zResid[idx]))
                    }
                    nodes.add(
                        OutputNode.ChartNode(
                            label = "Scatterplot: ZRESID vs ZPRED",
                            chartSpec = ChartSpec(
                                chartType = ChartType.SCATTER,
                                title = "Regression Standardized Residual vs. Predicted",
                                xAxisLabel = "Regression Standardized Predicted Value (ZPRED)",
                                yAxisLabel = "Regression Standardized Residual (ZRESID)",
                                scatterPoints = scatterPts,
                                sampleCount = n,
                                referenceLine = true
                            )
                        )
                    )

                    // Residual Histogram with Normal Curve
                    val bins = 12
                    val minZ = min(-3.0, zResid.min())
                    val maxZ = max(3.0, zResid.max())
                    val width = ((maxZ - minZ) / bins).coerceAtLeast(0.25)
                    val binCounts = IntArray(bins)
                    for (z in zResid) {
                        val b = ((z - minZ) / width).toInt().coerceIn(0, bins - 1)
                        binCounts[b]++
                    }
                    val binLabels = (0 until bins).map { b -> fmt2(minZ + (b + 0.5) * width) }
                    nodes.add(
                        OutputNode.ChartNode(
                            label = "Histogram: Standardized Residuals",
                            chartSpec = ChartSpec(
                                chartType = ChartType.HISTOGRAM,
                                title = "Histogram of Regression Standardized Residual",
                                xAxisLabel = "Regression Standardized Residual",
                                yAxisLabel = "Frequency",
                                categories = binLabels,
                                series = listOf(ChartBarSeries("Frequency", binCounts.map { it.toDouble() })),
                                showNormalCurve = true,
                                normalMean = zResid.average(),
                                normalStdDev = sqrt(zResid.sumOf { (it - zResid.average()).pow(2) } / (n - 1).coerceAtLeast(1)),
                                sampleCount = n
                            )
                        )
                    )
                }

                Arrays.fill(predArr, 0.0); Arrays.fill(residArr, 0.0)
                Arrays.fill(zPred, 0.0); Arrays.fill(zResid, 0.0)
            }
            finalRes?.invXtX?.let { Arrays.fill(it, 0.0) }
        } finally {
            Arrays.fill(yArr, 0.0)
            xCols.forEach { Arrays.fill(it, 0.0) }
            MemoryResourceGuard.releaseAfterProcedure()
        }

        return ProcedureWithDatasetResult(OutputSection(title = "Linear Regression", nodes = nodes), updatedDataset)
    }

    private fun buildCoeffRecord(
        modelLabel: String,
        predName: String,
        idx: Int,
        isIntercept: Boolean,
        res: LinearRegressionResult,
        zeroOrderR: Double?,
        tCrit: Double,
        ciLabel: String,
        includeCollinearity: Boolean,
        includeCI: Boolean,
        includePartPartial: Boolean
    ): PivotRecord {
        val m = linkedMapOf(
            "B" to fmt3(res.betas[idx]),
            "Std. Error" to fmt3(res.seBetas[idx]),
            "Beta" to if (isIntercept) "" else fmt3(res.stdBetas[idx]),
            "t" to fmt3(res.tVals[idx]),
            "Sig." to ProbabilityDistributions.formatSig(res.pVals[idx])
        )
        if (includeCI) {
            m["$ciLabel CI Lo"] = fmt3(res.betas[idx] - tCrit * res.seBetas[idx])
            m["$ciLabel CI Hi"] = fmt3(res.betas[idx] + tCrit * res.seBetas[idx])
        }
        if (includePartPartial) {
            if (isIntercept) {
                m["Zero-order"] = ""
                m["Partial"] = ""
                m["Part"] = ""
            } else {
                val t = res.tVals[idx]
                val dfR = res.dfRes.toDouble().coerceAtLeast(1.0)
                val partialR = t / sqrt(t * t + dfR)
                val partR = t * sqrt((1.0 - res.r2).coerceAtLeast(0.0) / dfR)
                m["Zero-order"] = zeroOrderR?.let { fmt3(it) } ?: ""
                m["Partial"] = fmt3(partialR)
                m["Part"] = fmt3(partR)
            }
        }
        if (includeCollinearity) {
            m["Tolerance"] = if (isIntercept) "" else fmt3(res.tolerances[idx])
            m["VIF"] = if (isIntercept) "" else fmt3(res.vifs[idx])
        }
        return PivotRecord(mapOf("Model" to modelLabel, "Predictor" to predName), m)
    }

    fun fitOls(y: DoubleArray, xCols: Array<DoubleArray>, predIndices: List<Int>, includeConstant: Boolean = true): LinearRegressionResult? {
        val n = y.size
        val p = predIndices.size
        val m = if (includeConstant) p + 1 else p
        if (n <= m) return null
        val xtx = DoubleArray(m * m)
        val xty = DoubleArray(m)
        var invXtX: DoubleArray? = null
        val xCorr = if (p >= 2) DoubleArray(p * p) else null
        var xCorrInv: DoubleArray? = null

        return try {
            val offset = if (includeConstant) 1 else 0
            for (i in 0 until n) {
                EngineCancellation.checkInterrupt(i)
                val yi = y[i]
                if (includeConstant) {
                    xty[0] += yi
                    xtx[0] += 1.0
                }
                for (a in 0 until p) {
                    val xa = xCols[predIndices[a]][i]
                    xty[a + offset] += xa * yi
                    if (includeConstant) {
                        xtx[a + 1] += xa
                        xtx[(a + 1) * m] += xa
                    }
                    for (b in a until p) {
                        val xb = xCols[predIndices[b]][i]
                        xtx[(a + offset) * m + (b + offset)] += xa * xb
                    }
                }
            }
            for (a in offset until m) {
                for (b in offset until a) xtx[a * m + b] = xtx[b * m + a]
            }

            invXtX = ProbabilityDistributions.invertMatrix(xtx, m) ?: return null
            val betas = DoubleArray(m)
            for (a in 0 until m) {
                var sum = 0.0
                for (b in 0 until m) sum += invXtX[a * m + b] * xty[b]
                betas[a] = sum
            }

            val yMean = y.average()
            var ssTot = 0.0
            var ssRes = 0.0
            var dwNum = 0.0
            var prevRes = 0.0
            for (i in 0 until n) {
                var yHat = if (includeConstant) betas[0] else 0.0
                for (a in 0 until p) yHat += betas[a + offset] * xCols[predIndices[a]][i]
                val res = y[i] - yHat
                ssRes += res * res
                ssTot += if (includeConstant) (y[i] - yMean).pow(2) else y[i] * y[i]
                if (i > 0) dwNum += (res - prevRes).pow(2)
                prevRes = res
            }
            val ssReg = (ssTot - ssRes).coerceAtLeast(0.0)
            val dfReg = p
            val dfRes = n - m
            val r2 = if (ssTot > 1e-12) (ssReg / ssTot).coerceIn(0.0, 1.0) else 0.0
            val r = sqrt(r2)
            val adjR2 = if (includeConstant) 1.0 - (1.0 - r2) * (n - 1.0) / dfRes.coerceAtLeast(1)
            else 1.0 - (1.0 - r2) * n.toDouble() / dfRes.coerceAtLeast(1)
            val msRes = ssRes / dfRes.coerceAtLeast(1)
            val seEst = sqrt(msRes)
            val fVal = if (msRes > 1e-12 && dfReg > 0) (ssReg / dfReg) / msRes else 0.0
            val fSig = ProbabilityDistributions.pValueF(fVal, dfReg.toDouble().coerceAtLeast(1.0), dfRes.toDouble())
            val dw = if (ssRes > 1e-12) dwNum / ssRes else 2.0

            val sdY = sqrt(ssTot / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-12)
            val seBetas = DoubleArray(m)
            val stdBetas = DoubleArray(m)
            val tVals = DoubleArray(m)
            val pVals = DoubleArray(m)
            val tolerances = DoubleArray(m) { 1.0 }
            val vifs = DoubleArray(m) { 1.0 }

            for (a in 0 until m) {
                seBetas[a] = sqrt((msRes * invXtX[a * m + a]).coerceAtLeast(0.0))
                tVals[a] = if (seBetas[a] > 1e-12) betas[a] / seBetas[a] else 0.0
                pVals[a] = ProbabilityDistributions.pValueT(tVals[a], dfRes.toDouble())
                if (a >= offset) {
                    val col = xCols[predIndices[a - offset]]
                    val xm = col.average()
                    var ssx = 0.0
                    for (v in col) ssx += (v - xm).pow(2)
                    val sdx = sqrt(ssx / (n - 1).coerceAtLeast(1))
                    stdBetas[a] = betas[a] * (sdx / sdY)
                }
            }

            if (xCorr != null && p >= 2) {
                for (a in 0 until p) {
                    val ca = xCols[predIndices[a]]
                    for (b in a until p) {
                        val rPair = InferentialAndScaleEngine.pearson(ca, xCols[predIndices[b]])
                        xCorr[a * p + b] = rPair; xCorr[b * p + a] = rPair
                    }
                }
                xCorrInv = ProbabilityDistributions.invertMatrix(xCorr, p)
                if (xCorrInv != null) {
                    for (a in 0 until p) {
                        val vif = xCorrInv[a * p + a].coerceAtLeast(1.0)
                        vifs[a + offset] = vif
                        tolerances[a + offset] = (1.0 / vif).coerceIn(0.0, 1.0)
                    }
                }
            }

            LinearRegressionResult(r, r2, adjR2, seEst, dw, ssReg, ssRes, dfReg, dfRes, fVal, fSig, betas, seBetas, stdBetas, tVals, pVals, tolerances, vifs, invXtX.copyOf())
        } finally {
            Arrays.fill(xtx, 0.0)
            Arrays.fill(xty, 0.0)
            invXtX?.let { Arrays.fill(it, 0.0) }
            xCorr?.let { Arrays.fill(it, 0.0) }
            xCorrInv?.let { Arrays.fill(it, 0.0) }
        }
    }

    // -------------------------------------------------------------------------
    // 2. MEDIATION & PATH ANALYSIS — SOBEL / AROIAN / GOODMAN
    // -------------------------------------------------------------------------
    fun runMediationPathAnalysis(
        dataset: Dataset,
        xVarName: String,
        mVarName: String,
        yVarName: String,
        confidenceLevel: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val vx = dataset.getVariable(xVarName)
        val vm = dataset.getVariable(mVarName)
        val vy = dataset.getVariable(yVarName)
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Mediation & Path Analysis (Sobel Test)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (vx == null || vm == null || vy == null) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select Independent (X), Mediator (M), and Dependent (Y) variables."))
            return OutputSection(title = "Mediation Analysis", nodes = nodes)
        }

        val activeRows = dataset.activeCases()
        val xList = mutableListOf<Double>()
        val mList = mutableListOf<Double>()
        val yList = mutableListOf<Double>()
        for (r in activeRows) {
            val rx = r[vx.name]; val rm = r[vm.name]; val ry = r[vy.name]
            if (vx.isMissingValue(rx) || vm.isMissingValue(rm) || vy.isMissingValue(ry)) continue
            val dx = com.example.model.toLocalizedDoubleOrNull(rx) ?: continue
            val dm = com.example.model.toLocalizedDoubleOrNull(rm) ?: continue
            val dy = com.example.model.toLocalizedDoubleOrNull(ry) ?: continue
            xList.add(dx); mList.add(dm); yList.add(dy)
        }
        val n = xList.size
        if (n < 5) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Need at least 5 complete cases (found $n)."))
            return OutputSection(title = "Mediation Analysis", nodes = nodes)
        }

        val xArr = xList.toDoubleArray(); val mArr = mList.toDoubleArray(); val yArr = yList.toDoubleArray()
        xList.clear(); mList.clear(); yList.clear()
        try {
            // 1) M ~ X (path a)
            val resA = fitOls(mArr, arrayOf(xArr), listOf(0))
            // 2) Y ~ X (total effect c)
            val resC = fitOls(yArr, arrayOf(xArr), listOf(0))
            // 3) Y ~ X + M (direct effect c' and path b)
            val resYM = fitOls(yArr, arrayOf(xArr, mArr), listOf(0, 1))
            if (resA == null || resC == null || resYM == null) {
                nodes.add(OutputNode.TextNode(title = "Error", body = "Collinear or zero-variance inputs prevented estimation."))
                return OutputSection(title = "Mediation Analysis", nodes = nodes)
            }

            val a = resA.betas[1]; val seA = resA.seBetas[1]
            val cTotal = resC.betas[1]; val seC = resC.seBetas[1]
            val cDirect = resYM.betas[1]; val seCDirect = resYM.seBetas[1]
            val b = resYM.betas[2]; val seB = resYM.seBetas[2]
            val indirect = a * b

            val sobelSe = sqrt(b * b * seA * seA + a * a * seB * seB).coerceAtLeast(1e-12)
            val aroianSe = sqrt(b * b * seA * seA + a * a * seB * seB + seA * seA * seB * seB).coerceAtLeast(1e-12)
            val goodmanSe = sqrt(max(1e-12, b * b * seA * seA + a * a * seB * seB - seA * seA * seB * seB))

            val sobelZ = indirect / sobelSe
            val aroianZ = indirect / aroianSe
            val goodmanZ = indirect / goodmanSe
            val pSobel = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(sobelZ)))
            val pAroian = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(aroianZ)))
            val pGoodman = 2.0 * (1.0 - ProbabilityDistributions.normalCdf(abs(goodmanZ)))
            val zCrit = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)

            val pathRecs = listOf(
                PivotRecord(mapOf("Path" to "a (${vx.name} -> ${vm.name})"), mapOf("B" to fmt3(a), "SE" to fmt3(seA), "Beta" to fmt3(resA.stdBetas[1]), "t" to fmt3(resA.tVals[1]), "Sig." to ProbabilityDistributions.formatSig(resA.pVals[1]), "$ciLbl CI Lo" to fmt3(a - zCrit * seA), "$ciLbl CI Hi" to fmt3(a + zCrit * seA))),
                PivotRecord(mapOf("Path" to "b (${vm.name} -> ${vy.name})"), mapOf("B" to fmt3(b), "SE" to fmt3(seB), "Beta" to fmt3(resYM.stdBetas[2]), "t" to fmt3(resYM.tVals[2]), "Sig." to ProbabilityDistributions.formatSig(resYM.pVals[2]), "$ciLbl CI Lo" to fmt3(b - zCrit * seB), "$ciLbl CI Hi" to fmt3(b + zCrit * seB))),
                PivotRecord(mapOf("Path" to "c Total (${vx.name} -> ${vy.name})"), mapOf("B" to fmt3(cTotal), "SE" to fmt3(seC), "Beta" to fmt3(resC.stdBetas[1]), "t" to fmt3(resC.tVals[1]), "Sig." to ProbabilityDistributions.formatSig(resC.pVals[1]), "$ciLbl CI Lo" to fmt3(cTotal - zCrit * seC), "$ciLbl CI Hi" to fmt3(cTotal + zCrit * seC))),
                PivotRecord(mapOf("Path" to "c' Direct (${vx.name} -> ${vy.name} | ${vm.name})"), mapOf("B" to fmt3(cDirect), "SE" to fmt3(seCDirect), "Beta" to fmt3(resYM.stdBetas[1]), "t" to fmt3(resYM.tVals[1]), "Sig." to ProbabilityDistributions.formatSig(resYM.pVals[1]), "$ciLbl CI Lo" to fmt3(cDirect - zCrit * seCDirect), "$ciLbl CI Hi" to fmt3(cDirect + zCrit * seCDirect))),
                PivotRecord(mapOf("Path" to "Indirect Effect (a * b)"), mapOf("B" to fmt3(indirect), "SE" to fmt3(sobelSe), "Beta" to fmt3(resA.stdBetas[1] * resYM.stdBetas[2]), "t" to fmt3(sobelZ), "Sig." to ProbabilityDistributions.formatSig(pSobel), "$ciLbl CI Lo" to fmt3(indirect - zCrit * sobelSe), "$ciLbl CI Hi" to fmt3(indirect + zCrit * sobelSe)), isTotalRow = true)
            )
            nodes.add(PivotNode("Path Coefficients (N=$n)", "Path Coefficients & Effects (N=$n)", listOf("Path"), listOf("Path"), emptyList(), listOf("B", "SE", "Beta", "t", "Sig.", "$ciLbl CI Lo", "$ciLbl CI Hi"), pathRecs, look))

            val sobelRecs = listOf(
                PivotRecord(mapOf("Test" to "Sobel Test"), mapOf("Test Statistic (Z)" to fmt3(sobelZ), "Std. Error" to fmt3(sobelSe), "p-value (2-tailed)" to ProbabilityDistributions.formatSig(pSobel), "Decision (α)" to decisionLabel(pSobel, alpha))),
                PivotRecord(mapOf("Test" to "Aroian Test"), mapOf("Test Statistic (Z)" to fmt3(aroianZ), "Std. Error" to fmt3(aroianSe), "p-value (2-tailed)" to ProbabilityDistributions.formatSig(pAroian), "Decision (α)" to decisionLabel(pAroian, alpha))),
                PivotRecord(mapOf("Test" to "Goodman Test"), mapOf("Test Statistic (Z)" to fmt3(goodmanZ), "Std. Error" to fmt3(goodmanSe), "p-value (2-tailed)" to ProbabilityDistributions.formatSig(pGoodman), "Decision (α)" to decisionLabel(pGoodman, alpha)))
            )
            nodes.add(PivotNode("Mediation Significance Tests", "Mediation Significance Tests (Sobel / Aroian / Goodman)", listOf("Test"), listOf("Test"), emptyList(), listOf("Test Statistic (Z)", "Std. Error", "p-value (2-tailed)", "Decision (α)"), sobelRecs, look))

            nodes.add(
                OutputNode.ChartNode(
                    label = "Path Diagram: ${vx.name} -> ${vm.name} -> ${vy.name}",
                    chartSpec = ChartSpec(
                        chartType = ChartType.PATH_DIAGRAM,
                        title = "Mediation Path Diagram",
                        subtitle = "R²(Y|X,M) = ${fmt3(resYM.r2)}   |   N = $n",
                        mediationData = MediationDiagramData(
                            xLabel = vx.name,
                            mLabel = vm.name,
                            yLabel = vy.name,
                            pathA = "a = ${fmt3(a)} (${ProbabilityDistributions.formatSig(resA.pVals[1])})",
                            pathB = "b = ${fmt3(b)} (${ProbabilityDistributions.formatSig(resYM.pVals[2])})",
                            pathC = "c = ${fmt3(cTotal)}",
                            pathCPrime = "c' = ${fmt3(cDirect)} (${ProbabilityDistributions.formatSig(resYM.pVals[1])})",
                            indirectEffect = fmt3(indirect),
                            sobelZ = fmt3(sobelZ),
                            sobelP = ProbabilityDistributions.formatSig(pSobel)
                        )
                    )
                )
            )
        } finally {
            Arrays.fill(xArr, 0.0); Arrays.fill(mArr, 0.0); Arrays.fill(yArr, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Mediation & Path Analysis", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 3. NONLINEAR REGRESSION — Levenberg-Marquardt Solver
    // -------------------------------------------------------------------------
    fun runNonlinearRegression(
        dataset: Dataset,
        depVarName: String,
        indepVarName: String,
        preset: NonlinearPreset,
        initialParams: DoubleArray,
        confidenceLevel: Double? = null,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val conf = (confidenceLevel ?: (1.0 - options.defaultAlpha)).coerceIn(0.50, 0.999)
        val alpha = 1.0 - conf
        val ciLbl = ciPercentLabel(conf)
        val vy = dataset.getVariable(depVarName)
        val vx = dataset.getVariable(indepVarName)
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Nonlinear Regression"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (vy == null || vx == null) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select valid dependent and independent variables."))
            return OutputSection(title = "Nonlinear Regression", nodes = nodes)
        }

        val activeRows = dataset.activeCases()
        val xsL = mutableListOf<Double>(); val ysL = mutableListOf<Double>()
        for (r in activeRows) {
            val rx = r[vx.name]; val ry = r[vy.name]
            if (vx.isMissingValue(rx) || vy.isMissingValue(ry)) continue
            val dx = com.example.model.toLocalizedDoubleOrNull(rx) ?: continue
            val dy = com.example.model.toLocalizedDoubleOrNull(ry) ?: continue
            xsL.add(dx); ysL.add(dy)
        }
        val n = xsL.size
        val p = preset.paramNames.size
        if (n <= p + 1) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid cases (N=$n)."))
            return OutputSection(title = "Nonlinear Regression", nodes = nodes)
        }

        val xs = xsL.toDoubleArray(); val ys = ysL.toDoubleArray()
        xsL.clear(); ysL.clear()
        val theta = DoubleArray(p) { i -> initialParams.getOrElse(i) { preset.defaultInit[i] } }
        val jtj = DoubleArray(p * p)
        val jtr = DoubleArray(p)
        val jacRow = DoubleArray(p)

        fun evalModel(x: Double, b: DoubleArray): Double = when (preset) {
            NonlinearPreset.EXPONENTIAL -> b[0] + b[1] * exp((b[2] * x).coerceIn(-40.0, 40.0))
            NonlinearPreset.LOGISTIC -> b[0] / (1.0 + b[1] * exp((-b[2] * x).coerceIn(-40.0, 40.0))).coerceAtLeast(1e-9)
            NonlinearPreset.GOMPERTZ -> b[0] * exp((-b[1] * exp((-b[2] * x).coerceIn(-40.0, 40.0))).coerceIn(-40.0, 40.0))
            NonlinearPreset.MICHAELIS_MENTEN -> (b[0] * x) / (b[1] + x).let { if (abs(it) < 1e-9) 1e-9 else it }
            NonlinearPreset.POWER -> b[0] * max(x, 1e-6).pow(b[1].coerceIn(-10.0, 10.0))
        }

        fun sseFor(b: DoubleArray): Double {
            var s = 0.0
            for (i in 0 until n) {
                val r = ys[i] - evalModel(xs[i], b)
                if (r.isNaN() || r.isInfinite()) return Double.MAX_VALUE / 4
                s += r * r
            }
            return s
        }

        try {
            var lambda = 1e-3
            var currentSse = sseFor(theta)
            var itersDone = 0
            for (iter in 1..80) {
                EngineCancellation.checkNow()
                itersDone = iter
                Arrays.fill(jtj, 0.0)
                Arrays.fill(jtr, 0.0)
                for (i in 0 until n) {
                    EngineCancellation.checkInterrupt(i)
                    val f0 = evalModel(xs[i], theta)
                    val res = ys[i] - f0
                    for (k in 0 until p) {
                        val h = max(1e-6, abs(theta[k]) * 1e-5)
                        val old = theta[k]
                        theta[k] = old + h
                        val f1 = evalModel(xs[i], theta)
                        theta[k] = old
                        jacRow[k] = (f1 - f0) / h
                    }
                    for (a in 0 until p) {
                        jtr[a] += jacRow[a] * res
                        for (b in a until p) jtj[a * p + b] += jacRow[a] * jacRow[b]
                    }
                }
                for (a in 0 until p) {
                    for (b in 0 until a) jtj[a * p + b] = jtj[b * p + a]
                    jtj[a * p + a] += lambda * max(1.0, jtj[a * p + a])
                }
                val delta = ProbabilityDistributions.solveLinearSystem(jtj, jtr, p)
                if (delta == null) { lambda *= 10.0; continue }
                val cand = DoubleArray(p) { k -> theta[k] + delta[k] }
                val candSse = sseFor(cand)
                val maxStep = delta.maxOfOrNull { abs(it) } ?: 0.0
                if (candSse < currentSse) {
                    System.arraycopy(cand, 0, theta, 0, p)
                    val relImp = (currentSse - candSse) / max(1.0, currentSse)
                    currentSse = candSse
                    lambda = max(lambda * 0.3, 1e-7)
                    if (relImp < 1e-9 && maxStep < 1e-6) break
                } else {
                    lambda *= 5.0
                    if (lambda > 1e8) break
                }
            }

            // Compute covariance matrix (s^2 * (J^T J)^-1)
            Arrays.fill(jtj, 0.0)
            for (i in 0 until n) {
                val f0 = evalModel(xs[i], theta)
                for (k in 0 until p) {
                    val h = max(1e-6, abs(theta[k]) * 1e-5)
                    val old = theta[k]; theta[k] = old + h
                    val f1 = evalModel(xs[i], theta); theta[k] = old
                    jacRow[k] = (f1 - f0) / h
                }
                for (a in 0 until p) for (b in a until p) jtj[a * p + b] += jacRow[a] * jacRow[b]
            }
            for (a in 0 until p) for (b in 0 until a) jtj[a * p + b] = jtj[b * p + a]
            val invJ = ProbabilityDistributions.invertMatrix(jtj, p)
            val dfRes = (n - p).coerceAtLeast(1)
            val msRes = currentSse / dfRes
            val tCrit = ProbabilityDistributions.tCritical(dfRes.toDouble(), alpha)

            val paramRecs = (0 until p).map { k ->
                val se = if (invJ != null) sqrt((msRes * invJ[k * p + k]).coerceAtLeast(0.0)) else 0.0
                PivotRecord(
                    dimensions = mapOf("Parameter" to preset.paramNames[k]),
                    metrics = mapOf(
                        "Estimate" to fmt4(theta[k]),
                        "Std. Error" to fmt4(se),
                        "$ciLbl CI Lower" to fmt4(theta[k] - tCrit * se),
                        "$ciLbl CI Upper" to fmt4(theta[k] + tCrit * se)
                    )
                )
            }
            invJ?.let { Arrays.fill(it, 0.0) }

            val yMean = ys.average()
            var ssCorrected = 0.0; var ssUncorrected = 0.0
            for (y in ys) { ssCorrected += (y - yMean).pow(2); ssUncorrected += y * y }
            val ssRegUncorr = (ssUncorrected - currentSse).coerceAtLeast(0.0)
            val r2 = if (ssCorrected > 1e-12) (1.0 - currentSse / ssCorrected).coerceIn(0.0, 1.0) else 0.0

            val anovaRecs = listOf(
                PivotRecord(mapOf("Source" to "Regression"), mapOf("Sum of Squares" to fmt3(ssRegUncorr), "df" to "$p", "Mean Square" to fmt3(ssRegUncorr / p))),
                PivotRecord(mapOf("Source" to "Residual"), mapOf("Sum of Squares" to fmt3(currentSse), "df" to "$dfRes", "Mean Square" to fmt3(msRes))),
                PivotRecord(mapOf("Source" to "Uncorrected Total"), mapOf("Sum of Squares" to fmt3(ssUncorrected), "df" to "$n", "Mean Square" to "")),
                PivotRecord(mapOf("Source" to "Corrected Total"), mapOf("Sum of Squares" to fmt3(ssCorrected), "df" to "${n - 1}", "Mean Square" to ""), isTotalRow = true)
            )
            nodes.add(PivotNode("Parameter Estimates", "Parameter Estimates (${preset.label}: ${preset.formula})", listOf("Parameter"), listOf("Parameter"), emptyList(), listOf("Estimate", "Std. Error", "$ciLbl CI Lower", "$ciLbl CI Upper"), paramRecs, look))
            nodes.add(PivotNode("ANOVA", "ANOVA (Nonlinear Regression)", listOf("Source"), listOf("Source"), emptyList(), listOf("Sum of Squares", "df", "Mean Square"), anovaRecs, look, footnote = "R squared = ${fmt3(r2)}  |  Converged in $itersDone iterations"))
        } finally {
            Arrays.fill(xs, 0.0); Arrays.fill(ys, 0.0); Arrays.fill(theta, 0.0)
            Arrays.fill(jtj, 0.0); Arrays.fill(jtr, 0.0); Arrays.fill(jacRow, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "Nonlinear Regression", nodes = nodes)
    }

    // -------------------------------------------------------------------------
    // 4. EXPLORATORY FACTOR ANALYSIS (KMO, Bartlett, PCA, Rotations, Scree)
    // -------------------------------------------------------------------------
    fun runFactorAnalysis(
        dataset: Dataset,
        varNames: List<String>,
        fixedFactors: Int?, // null = Kaiser eigenvalues > cutoff
        rotation: FactorRotation,
        suppressBelow: Double,
        sortBySize: Boolean,
        includeScreePlot: Boolean,
        includeDescriptives: Boolean = false,
        includeKmoBartlett: Boolean = true,
        eigenCutoff: Double = 1.0,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection = runFactorAnalysisWithSave(
        dataset = dataset,
        varNames = varNames,
        fixedFactors = fixedFactors,
        rotation = rotation,
        suppressBelow = suppressBelow,
        sortBySize = sortBySize,
        includeScreePlot = includeScreePlot,
        includeDescriptives = includeDescriptives,
        includeKmoBartlett = includeKmoBartlett,
        eigenCutoff = eigenCutoff,
        saveFactorScores = false,
        options = options,
        syntaxUsed = syntaxUsed
    ).section

    fun runFactorAnalysisWithSave(
        dataset: Dataset,
        varNames: List<String>,
        fixedFactors: Int?,
        rotation: FactorRotation,
        suppressBelow: Double,
        sortBySize: Boolean,
        includeScreePlot: Boolean,
        includeDescriptives: Boolean = false,
        includeKmoBartlett: Boolean = true,
        eigenCutoff: Double = 1.0,
        saveFactorScores: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = varNames.mapNotNull { dataset.getVariable(it) }
        val activeWithIdx = dataset.activeCasesWithIndices()
        val p = vars.size
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Factor Analysis"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (p < 2) {
            nodes.add(OutputNode.TextNode(title = "Error", body = "Select at least 2 numeric variables."))
            return ProcedureWithDatasetResult(OutputSection(title = "Factor Analysis", nodes = nodes))
        }
        val estFactorMem = MemoryResourceGuard.estimateOperationMemoryBytes(activeWithIdx.size, p, 20.0) +
            p.toLong() * p.toLong() * 48L
        if (!MemoryResourceGuard.canSafelyAllocate(estFactorMem)) {
            nodes.add(
                OutputNode.TextNode(
                    title = "Factor Analysis Memory Guard",
                    body = "Matrix size (${activeWithIdx.size} cases x $p variables) exceeds safe free heap (${MemoryResourceGuard.runtimeMemorySummary()}). Filter cases or select fewer variables."
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "Factor Analysis", nodes = nodes))
        }

        val rows = ArrayList<DoubleArray>(activeWithIdx.size)
        val validOrigIdx = ArrayList<Int>(activeWithIdx.size)
        val tmp = DoubleArray(p)
        try {
            var rPos = 0
            for ((origIdx, r) in activeWithIdx) {
                EngineCancellation.checkInterrupt(rPos++)
                var ok = true
                for (j in 0 until p) {
                    val raw = r[vars[j].name]
                    if (vars[j].isMissingValue(raw)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(raw)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) {
                    rows.add(tmp.copyOf())
                    validOrigIdx.add(origIdx)
                }
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }
        val n = rows.size
        if (n <= p + 2) {
            rows.forEach { Arrays.fill(it, 0.0) }
            nodes.add(OutputNode.TextNode(title = "Error", body = "Insufficient valid listwise cases (N=$n) for $p variables."))
            return ProcedureWithDatasetResult(OutputSection(title = "Factor Analysis", nodes = nodes))
        }

        val means = DoubleArray(p)
        val sds = DoubleArray(p)
        val corr = DoubleArray(p * p)
        var invCorr: DoubleArray? = null
        var outDataset: Dataset? = null

        try {
            for (r in rows) for (j in 0 until p) means[j] += r[j]
            for (j in 0 until p) means[j] /= n
            for (r in rows) {
                for (i in 0 until p) {
                    val di = r[i] - means[i]
                    for (j in i until p) corr[i * p + j] += di * (r[j] - means[j])
                }
            }
            for (i in 0 until p) sds[i] = sqrt((corr[i * p + i] / (n - 1)).coerceAtLeast(1e-12))
            for (i in 0 until p) {
                for (j in i until p) {
                    val rVal = (corr[i * p + j] / ((n - 1) * sds[i] * sds[j])).coerceIn(-1.0, 1.0)
                    corr[i * p + j] = rVal; corr[j * p + i] = rVal
                }
            }

            if (includeDescriptives) {
                val dRecs = (0 until p).map { i ->
                    PivotRecord(mapOf("Variable" to vars[i].displayHeader(options.outputVarDisplay)), mapOf("Mean" to fmt3(means[i]), "Std. Deviation" to fmt3(sds[i]), "Analysis N" to "$n"))
                }
                nodes.add(PivotNode("Descriptive Statistics", "Descriptive Statistics", listOf("Variable"), listOf("Variable"), emptyList(), listOf("Mean", "Std. Deviation", "Analysis N"), dRecs, look))
            }

            invCorr = ProbabilityDistributions.invertMatrix(corr, p)

            if (includeKmoBartlett) {
                val detR = ProbabilityDistributions.determinant(corr, p).coerceAtLeast(1e-15)
                val bartlettChi2 = -((n - 1.0) - (2.0 * p + 5.0) / 6.0) * ln(detR)
                val bartlettDf = p * (p - 1) / 2
                val bartlettSig = ProbabilityDistributions.pValueChiSquare(bartlettChi2.coerceAtLeast(0.0), bartlettDf.toDouble())

                var sumR2 = 0.0; var sumA2 = 0.0
                for (i in 0 until p) {
                    for (j in 0 until p) {
                        if (i == j) continue
                        val rij = corr[i * p + j]
                        sumR2 += rij * rij
                        if (invCorr != null) {
                            val aij = -invCorr[i * p + j] / sqrt((invCorr[i * p + i] * invCorr[j * p + j]).coerceAtLeast(1e-12))
                            sumA2 += aij * aij
                        }
                    }
                }
                val kmo = if (sumR2 + sumA2 > 1e-12) sumR2 / (sumR2 + sumA2) else 0.5

                nodes.add(
                    PivotNode(
                        "KMO and Bartlett's Test",
                        "KMO and Bartlett's Test",
                        listOf("Test"), listOf("Test"), emptyList(),
                        listOf("Statistic", "Value"),
                        listOf(
                            PivotRecord(mapOf("Test" to "Kaiser-Meyer-Olkin Measure of Sampling Adequacy"), mapOf("Statistic" to "KMO", "Value" to fmt3(kmo))),
                            PivotRecord(mapOf("Test" to "Bartlett's Test of Sphericity"), mapOf("Statistic" to "Approx. Chi-Square", "Value" to fmt3(bartlettChi2))),
                            PivotRecord(mapOf("Test" to "Bartlett's Test df"), mapOf("Statistic" to "df", "Value" to "$bartlettDf")),
                            PivotRecord(mapOf("Test" to "Bartlett's Test Sig."), mapOf("Statistic" to "Sig.", "Value" to ProbabilityDistributions.formatSig(bartlettSig)))
                        ),
                        look
                    )
                )
            }

            // PCA Eigendecomposition
            val (eigVals, eigVecs) = ProbabilityDistributions.jacobiEigenSymmetric(corr, p)
            val m = (fixedFactors?.coerceIn(1, p) ?: eigVals.count { it >= eigenCutoff }.coerceAtLeast(1))
            val loadings = DoubleArray(p * m)
            for (i in 0 until p) {
                for (c in 0 until m) {
                    loadings[i * m + c] = eigVecs[i * p + c] * sqrt(max(0.0, eigVals[c]))
                }
            }

            // Communalities
            val commRecs = (0 until p).map { i ->
                var h2 = 0.0
                for (c in 0 until m) h2 += loadings[i * m + c].pow(2)
                PivotRecord(
                    dimensions = mapOf("Variable" to vars[i].displayHeader(options.outputVarDisplay)),
                    metrics = mapOf("Initial" to "1.000", "Extraction" to fmt3(h2.coerceIn(0.0, 1.0)))
                )
            }
            nodes.add(PivotNode("Communalities", "Communalities (Extraction: PCA)", listOf("Variable"), listOf("Variable"), emptyList(), listOf("Initial", "Extraction"), commRecs, look))

            // Rotation if requested
            val rotated = loadings.copyOf()
            if (rotation != FactorRotation.NONE && m >= 2) {
                val gamma = when (rotation) {
                    FactorRotation.VARIMAX -> 1.0
                    FactorRotation.QUARTIMAX -> 0.0
                    FactorRotation.EQUAMAX -> m.toDouble() / 2.0
                    else -> 1.0
                }
                orthomaxRotate(rotated, p, m, gamma)
                if (rotation == FactorRotation.PROMAX) {
                    for (i in 0 until p) {
                        for (c in 0 until m) {
                            val v = rotated[i * m + c]
                            rotated[i * m + c] = if (v >= 0) abs(v).pow(1.15) else -abs(v).pow(1.15)
                        }
                    }
                }
            }

            // Total Variance Explained
            val rotSS = DoubleArray(m) { c -> (0 until p).sumOf { i -> rotated[i * m + c].pow(2) } }
            var cumInit = 0.0; var cumRot = 0.0
            val tveRecs = (0 until p).map { c ->
                val pctInit = (eigVals[c].coerceAtLeast(0.0) / p) * 100.0
                cumInit += pctInit
                val isExtracted = c < m
                val extVal = if (isExtracted) fmt3(eigVals[c]) else ""
                val extPct = if (isExtracted) fmt2(pctInit) else ""
                val extCum = if (isExtracted) fmt2(cumInit) else ""
                val rSsVal = if (isExtracted) fmt3(rotSS[c]) else ""
                val rPct = if (isExtracted) { val rp = rotSS[c] / p * 100.0; cumRot += rp; fmt2(rp) } else ""
                val rCum = if (isExtracted) fmt2(cumRot) else ""
                PivotRecord(
                    dimensions = mapOf("Component" to "${c + 1}"),
                    metrics = linkedMapOf(
                        "Init Eigenvalue" to fmt3(eigVals[c]),
                        "Init % Var" to fmt2(pctInit),
                        "Init Cum %" to fmt2(cumInit),
                        "Ext Total" to extVal,
                        "Ext % Var" to extPct,
                        "Ext Cum %" to extCum,
                        "Rot Total" to rSsVal,
                        "Rot % Var" to rPct,
                        "Rot Cum %" to rCum
                    )
                )
            }
            nodes.add(PivotNode("Total Variance Explained", "Total Variance Explained", listOf("Component"), listOf("Component"), emptyList(), tveRecs.first().metrics.keys.toList(), tveRecs, look))

            if (includeScreePlot) {
                nodes.add(
                    OutputNode.ChartNode(
                        label = "Scree Plot",
                        chartSpec = ChartSpec(
                            chartType = ChartType.SCREE_PLOT,
                            title = "Scree Plot",
                            xAxisLabel = "Component Number",
                            yAxisLabel = "Eigenvalue",
                            categories = (1..p).map { "$it" },
                            series = listOf(ChartBarSeries("Eigenvalue", eigVals.map { max(0.0, it) })),
                            referenceLine = true
                        )
                    )
                )
            }

            // Loading Matrix Table
            val displayMatrix = if (rotation == FactorRotation.NONE) loadings else rotated
            val rowOrder = if (sortBySize) {
                (0 until p).sortedWith(compareBy<Int> { row ->
                    var bestC = 0; var bestAbs = -1.0
                    for (c in 0 until m) if (abs(displayMatrix[row * m + c]) > bestAbs) { bestAbs = abs(displayMatrix[row * m + c]); bestC = c }
                    bestC
                }.thenByDescending { row ->
                    (0 until m).maxOf { c -> abs(displayMatrix[row * m + c]) }
                })
            } else (0 until p).toList()

            val matRecs = rowOrder.map { i ->
                val metrics = linkedMapOf<String, String>()
                for (c in 0 until m) {
                    val v = displayMatrix[i * m + c]
                    metrics["Component ${c + 1}"] = if (abs(v) < suppressBelow) "" else fmt3(v)
                }
                PivotRecord(mapOf("Variable" to vars[i].displayHeader(options.outputVarDisplay)), metrics)
            }
            val matTitle = if (rotation == FactorRotation.NONE) "Component Matrix" else "Rotated Component Matrix (${rotation.label})"
            nodes.add(PivotNode(matTitle, matTitle, listOf("Variable"), listOf("Variable"), emptyList(), (1..m).map { "Component $it" }, matRecs, look))

            // Save regression factor scores FAC1_1..FACm_1 if requested
            if (saveFactorScores && invCorr != null) {
                // Score coefficient matrix B = R^-1 * displayMatrix (p x m)
                val scoreWeights = DoubleArray(p * m)
                for (i in 0 until p) {
                    for (c in 0 until m) {
                        var s = 0.0
                        for (j in 0 until p) s += invCorr[i * p + j] * displayMatrix[j * m + c]
                        scoreWeights[i * m + c] = s
                    }
                }
                val rowToValidPos = HashMap<Int, Int>(validOrigIdx.size)
                validOrigIdx.forEachIndexed { pos, origIdx -> rowToValidPos[origIdx] = pos }

                var curVars = dataset.variables.toMutableList()
                var curCases = dataset.cases
                for (c in 0 until m) {
                    var colName = "FAC${c + 1}_1"
                    var suffix = 1
                    while (curVars.any { it.name.equals(colName, true) }) colName = "FAC${c + 1}_${++suffix}"
                    curVars.add(VariableDef(colName, VariableType.NUMERIC, 10, 5, "REGR factor score ${c + 1}", measure = MeasurementLevel.SCALE))
                    val facCol = DoubleArray(n)
                    for (rPos in 0 until n) {
                        var sc = 0.0
                        for (j in 0 until p) {
                            val z = (rows[rPos][j] - means[j]) / sds[j]
                            sc += z * scoreWeights[j * m + c]
                        }
                        facCol[rPos] = sc
                    }
                    // Normalize to unit variance across valid cases (SPSS Anderson-Rubin/Regression scaling)
                    val fm = facCol.average()
                    val fsd = sqrt(facCol.sumOf { (it - fm) * (it - fm) } / (n - 1).coerceAtLeast(1)).coerceAtLeast(1e-9)
                    curCases = CompactRowMap.updateColumnAcrossCases(curCases, curVars.map { it.name }, colName) { origIdx, _ ->
                        val vPos = rowToValidPos[origIdx]
                        if (vPos != null) fmt4((facCol[vPos] - fm) / fsd) else ""
                    }
                    Arrays.fill(facCol, 0.0)
                }
                Arrays.fill(scoreWeights, 0.0)
                outDataset = dataset.copy(variables = curVars, cases = curCases)
            }

            rows.forEach { Arrays.fill(it, 0.0) }
            rows.clear()
            Arrays.fill(loadings, 0.0); Arrays.fill(rotated, 0.0)
            Arrays.fill(eigVals, 0.0); Arrays.fill(eigVecs, 0.0)
        } finally {
            rows.forEach { Arrays.fill(it, 0.0) }
            rows.clear()
            Arrays.fill(means, 0.0); Arrays.fill(sds, 0.0); Arrays.fill(corr, 0.0)
            invCorr?.let { Arrays.fill(it, 0.0) }
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return ProcedureWithDatasetResult(OutputSection(title = "Factor Analysis", nodes = nodes), outDataset)
    }

    /** Kaiser-normalized Orthomax rotation on p x m loadings matrix (in-place). */
    private fun orthomaxRotate(loadings: DoubleArray, p: Int, m: Int, gamma: Double) {
        val h = DoubleArray(p)
        for (i in 0 until p) {
            var s = 0.0
            for (c in 0 until m) s += loadings[i * m + c] * loadings[i * m + c]
            h[i] = sqrt(s).coerceAtLeast(1e-9)
            for (c in 0 until m) loadings[i * m + c] /= h[i]
        }
        try {
            for (sweep in 0 until 40) {
                EngineCancellation.checkNow()
                var changed = false
                for (c1 in 0 until m) {
                    for (c2 in c1 + 1 until m) {
                        var uSum = 0.0; var vSum = 0.0; var aSum = 0.0; var bSum = 0.0
                        for (i in 0 until p) {
                            val x = loadings[i * m + c1]; val y = loadings[i * m + c2]
                            val u = x * x - y * y; val v = 2.0 * x * y
                            uSum += u; vSum += v
                            aSum += u * u - v * v
                            bSum += 2.0 * u * v
                        }
                        val num = bSum - (2.0 * gamma / p) * uSum * vSum
                        val den = aSum - (gamma / p) * (uSum * uSum - vSum * vSum)
                        val phi = 0.25 * kotlin.math.atan2(num, den)
                        if (abs(phi) > 1e-6) {
                            changed = true
                            val cosP = cos(phi); val sinP = sin(phi)
                            for (i in 0 until p) {
                                val x = loadings[i * m + c1]; val y = loadings[i * m + c2]
                                loadings[i * m + c1] = x * cosP + y * sinP
                                loadings[i * m + c2] = -x * sinP + y * cosP
                            }
                        }
                    }
                }
                if (!changed) break
            }
        } finally {
            for (i in 0 until p) for (c in 0 until m) loadings[i * m + c] *= h[i]
            Arrays.fill(h, 0.0)
        }
    }

    private fun PivotNode(
        label: String,
        title: String,
        allDims: List<String>,
        rowDims: List<String>,
        colDims: List<String>,
        metrics: List<String>,
        records: List<PivotRecord>,
        look: com.example.model.TableLookStyle,
        footnote: String = ""
    ) = OutputNode.PivotTableNode(
        label = label,
        title = title,
        footnote = footnote,
        allDimensions = allDims,
        rowDimensions = rowDims,
        colDimensions = colDims,
        metricColumns = metrics,
        records = records,
        tableLookStyle = look
    )

    private fun fmt2(v: Double) = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = com.example.model.formatCleanDecimal(v, 3)
    private fun fmt4(v: Double) = com.example.model.formatCleanDecimal(v, 4)
}
