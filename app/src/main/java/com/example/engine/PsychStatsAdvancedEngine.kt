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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class LogisticMethod(val label: String, val syntaxKeyword: String) {
    ENTER("Enter", "ENTER"),
    FORWARD_LR("Forward: LR", "FSTEP(LR)"),
    BACKWARD_LR("Backward: LR", "BSTEP(LR)")
}

object PsychStatsAdvancedEngine {

    private fun ciPercentLabel(confidenceLevel: Double): String {
        val pct = confidenceLevel * 100.0
        return if (abs(pct - pct.toInt()) < 1e-6) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
    }

    private fun decisionLabel(p: Double, alpha: Double): String {
        if (p.isNaN()) return "-"
        val aStr = formatAlpha(alpha)
        return if (p < alpha) "Reject H0 (p < $aStr)" else "Retain H0 (p >= $aStr)"
    }

    private fun formatAlpha(alpha: Double): String {
        val s = String.format(Locale.US, "%.3f", alpha).trimEnd('0').trimEnd('.')
        return if (s.startsWith("0.")) s.substring(1) else s
    }

    private fun observedPowerF(fVal: Double, df1: Double, df2: Double, alpha: Double): Double {
        if (fVal.isNaN() || fVal <= 0.0 || df1 <= 0.0 || df2 <= 0.0) return alpha
        // Non-centrality lambda = df1 * F; Patnaik normal-approximation for non-central F power
        val lambda = (df1 * fVal).coerceAtLeast(0.0)
        // Find critical F via binary search on pValueF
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

    // =========================================================================
    // 1. GLM UNIVARIATE (Two-Way / Multi-Way Factorial ANOVA & ANCOVA)
    // =========================================================================
    fun runGlmUnivariate(
        dataset: Dataset,
        depVarName: String,
        fixedFactorNames: List<String>,
        covariateNames: List<String> = emptyList(),
        alpha: Double = 0.05,
        includeDescriptives: Boolean = true,
        includeHomogeneity: Boolean = true,
        includeEffectSize: Boolean = true,
        includeObservedPower: Boolean = true,
        includeParameterEstimates: Boolean = true,
        includeEmMeans: Boolean = true,
        postHocMethods: Set<PostHocMethod> = emptySet(),
        includeProfilePlot: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = alpha.coerceIn(0.001, 0.5)
        val ciLabel = ciPercentLabel(1.0 - cleanAlpha)
        val aDisplay = formatAlpha(cleanAlpha)
        val dv = dataset.getVariable(depVarName)
        val factors = fixedFactorNames.distinct().mapNotNull { dataset.getVariable(it) }.filter { it.name != depVarName }
        val covariates = covariateNames.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { v -> v.name != depVarName && factors.none { it.name == v.name } }

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Univariate Analysis of Variance (GLM)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        if (dv == null || (factors.isEmpty() && covariates.isEmpty())) {
            nodes.add(OutputNode.TextNode(title = "GLM Error", body = "Select a numeric Dependent Variable and at least one Fixed Factor or Covariate."))
            return OutputSection(title = "GLM Univariate", nodes = nodes)
        }

        val activeRows = dataset.activeCases()
        data class GlmCase(val y: Double, val factorKeys: List<String>, val covVals: DoubleArray)
        val cases = ArrayList<GlmCase>(activeRows.size)
        val factorLevelSets = Array(factors.size) { linkedSetOf<String>() }

        var rIdx = 0
        for (r in activeRows) {
            EngineCancellation.checkInterrupt(rIdx++)
            val yRaw = r[dv.name]
            if (dv.isMissingValue(yRaw)) continue
            val y = com.example.model.toLocalizedDoubleOrNull(yRaw) ?: continue

            var ok = true
            val fKeys = ArrayList<String>(factors.size)
            for (fi in factors.indices) {
                val fv = factors[fi]
                val rawF = r[fv.name]
                if (fv.isMissingValue(rawF)) { ok = false; break }
                val k = rawF.orEmpty().trim()
                if (k.isEmpty()) { ok = false; break }
                fKeys.add(k)
            }
            if (!ok) continue

            val covArr = DoubleArray(covariates.size)
            for (ci in covariates.indices) {
                val cv = covariates[ci]
                val rawC = r[cv.name]
                if (cv.isMissingValue(rawC)) { ok = false; break }
                val cNum = com.example.model.toLocalizedDoubleOrNull(rawC)
                if (cNum == null) { ok = false; break }
                covArr[ci] = cNum
            }
            if (!ok) continue

            for (fi in factors.indices) factorLevelSets[fi].add(fKeys[fi])
            cases.add(GlmCase(y, fKeys, covArr))
        }

        val n = cases.size
        if (n < 3) {
            nodes.add(OutputNode.TextNode(title = "GLM Error", body = "Insufficient valid listwise cases (N=$n)."))
            return OutputSection(title = "GLM Univariate", nodes = nodes)
        }

        val factorLevels: List<List<String>> = factors.mapIndexed { fi, fv ->
            if (fv.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(factorLevelSets[fi])
            else factorLevelSets[fi].sorted()
        }

        if (factors.indices.any { fi -> factorLevels[fi].size < 2 }) {
            nodes.add(OutputNode.TextNode(title = "GLM Warning", body = "Every Fixed Factor must have at least 2 distinct valid levels."))
            return OutputSection(title = "GLM Univariate", nodes = nodes)
        }

        // Between-Subjects Factors table
        if (factors.isNotEmpty()) {
            val bsfRecs = mutableListOf<PivotRecord>()
            factors.forEachIndexed { fi, fv ->
                val fHdr = fv.displayHeader(options.outputVarDisplay)
                factorLevels[fi].forEach { lvl ->
                    val cnt = cases.count { it.factorKeys[fi] == lvl }
                    bsfRecs.add(
                        PivotRecord(
                            mapOf("Factor" to fHdr, "Value" to fv.formatValue(lvl, true)),
                            mapOf("Value Label" to fv.formatValue(lvl, true), "N" to cnt.toString())
                        )
                    )
                }
            }
            nodes.add(
                PivotNode(
                    "Between-Subjects Factors", "Between-Subjects Factors",
                    listOf("Factor", "Value"), listOf("Factor", "Value"), emptyList(),
                    listOf("Value Label", "N"), bsfRecs, look
                )
            )
        }

        // Cell grouping for Descriptives & Levene's Test
        if (factors.isNotEmpty() && (includeDescriptives || includeHomogeneity)) {
            val cellMap = linkedMapOf<String, MutableList<Double>>()
            for (c in cases) {
                val cellKey = factors.indices.joinToString(" | ") { fi ->
                    factors[fi].formatValue(c.factorKeys[fi], true)
                }
                cellMap.getOrPut(cellKey) { mutableListOf() }.add(c.y)
            }

            if (includeDescriptives) {
                val descRecs = mutableListOf<PivotRecord>()
                cellMap.entries.sortedBy { it.key }.forEach { (cellLbl, ys) ->
                    val m = ys.average()
                    val sd = if (ys.size >= 2) sqrt(ys.sumOf { (it - m) * (it - m) } / (ys.size - 1)) else 0.0
                    descRecs.add(
                        PivotRecord(
                            mapOf("Cell" to cellLbl),
                            mapOf("Mean" to fmt3(m), "Std. Deviation" to fmt3(sd), "N" to ys.size.toString())
                        )
                    )
                }
                val grandM = cases.map { it.y }.average()
                val grandSd = sqrt(cases.sumOf { (it.y - grandM) * (it.y - grandM) } / (n - 1).coerceAtLeast(1))
                descRecs.add(
                    PivotRecord(
                        mapOf("Cell" to "Total"),
                        mapOf("Mean" to fmt3(grandM), "Std. Deviation" to fmt3(grandSd), "N" to n.toString()),
                        isTotalRow = true
                    )
                )
                nodes.add(
                    PivotNode(
                        "Descriptive Statistics", "Descriptive Statistics (Dependent: ${dv.displayHeader(options.outputVarDisplay)})",
                        listOf("Cell"), listOf("Cell"), emptyList(),
                        listOf("Mean", "Std. Deviation", "N"), descRecs, look
                    )
                )
            }

            if (includeHomogeneity && cellMap.size >= 2) {
                val zMeans = DoubleArray(cellMap.size)
                val cellArrs = cellMap.values.toList()
                val cellMeans = DoubleArray(cellArrs.size) { idx -> cellArrs[idx].average() }
                var zGrandSum = 0.0
                var validCellCount = 0
                cellArrs.forEachIndexed { idx, ys ->
                    var zs = 0.0
                    for (y in ys) zs += abs(y - cellMeans[idx])
                    zMeans[idx] = zs / ys.size
                    zGrandSum += zs
                    if (ys.isNotEmpty()) validCellCount++
                }
                val zGrand = zGrandSum / n
                var zSsb = 0.0
                var zSsw = 0.0
                cellArrs.forEachIndexed { idx, ys ->
                    zSsb += ys.size * (zMeans[idx] - zGrand).pow(2)
                    for (y in ys) zSsw += (abs(y - cellMeans[idx]) - zMeans[idx]).pow(2)
                }
                val df1Lev = (validCellCount - 1).coerceAtLeast(1)
                val df2Lev = (n - validCellCount).coerceAtLeast(1)
                val levF = if (zSsw > 1e-12) (zSsb / df1Lev) / (zSsw / df2Lev) else 0.0
                val levP = ProbabilityDistributions.pValueF(levF, df1Lev.toDouble(), df2Lev.toDouble())
                nodes.add(
                    PivotNode(
                        "Levene's Test", "Levene's Test of Equality of Error Variances",
                        listOf("Test"), listOf("Test"), emptyList(),
                        listOf("F", "df1", "df2", "Sig.", "Decision ($aDisplay)"),
                        listOf(
                            PivotRecord(
                                mapOf("Test" to dv.displayHeader(options.outputVarDisplay)),
                                mapOf(
                                    "F" to fmt3(levF),
                                    "df1" to "$df1Lev",
                                    "df2" to "$df2Lev",
                                    "Sig." to ProbabilityDistributions.formatSig(levP),
                                    "Decision ($aDisplay)" to decisionLabel(levP, cleanAlpha)
                                )
                            )
                        ),
                        look,
                        footnote = "Tests the null hypothesis that the error variance of the dependent variable is equal across groups."
                    )
                )
            }
        }

        // Build Effect-Coded Type III Design Matrix:
        // Term 0: Intercept
        // Terms 1..C: Covariates (raw, or mean evaluated later for EM Means)
        // Terms: Main Effects (k_i - 1 effect-coded columns each)
        // Terms: Two-way Interactions (and 3-way if factors.size == 3 and params stay bounded)
        data class ModelTerm(val name: String, val colIndices: IntRange, val paramNames: List<String>)
        val paramNames = mutableListOf<String>()
        val terms = mutableListOf<ModelTerm>()

        paramNames.add("Intercept")
        // Covariates
        covariates.forEach { cv ->
            val colIdx = paramNames.size
            val lbl = cv.displayHeader(options.outputVarDisplay)
            paramNames.add(lbl)
            terms.add(ModelTerm(lbl, colIdx..colIdx, listOf(lbl)))
        }

        // Factor effect-coding helpers: for level idx 0..L-2 => 1 at col idx else 0; for level L-1 => -1 across all L-1 cols
        val factorColRanges = ArrayList<IntRange>(factors.size)
        factors.forEachIndexed { fi, fv ->
            val lvls = factorLevels[fi]
            val lCount = lvls.size
            val startCol = paramNames.size
            val pNames = mutableListOf<String>()
            for (li in 0 until lCount - 1) {
                val pLbl = "[${fv.name}=${lvls[li]}]"
                paramNames.add(pLbl)
                pNames.add(pLbl)
            }
            val endCol = paramNames.size - 1
            factorColRanges.add(startCol..endCol)
            terms.add(ModelTerm(fv.displayHeader(options.outputVarDisplay), startCol..endCol, pNames))
        }

        // 2-way interactions
        data class InteractionSpec(val fIndices: IntArray, val colRange: IntRange)
        val interactionSpecs = mutableListOf<InteractionSpec>()
        for (a in factors.indices) {
            for (b in a + 1 until factors.size) {
                val rA = factorColRanges[a]
                val rB = factorColRanges[b]
                val startCol = paramNames.size
                val pNames = mutableListOf<String>()
                for (ca in rA) {
                    for (cb in rB) {
                        val pLbl = "${paramNames[ca]} * ${paramNames[cb]}"
                        paramNames.add(pLbl)
                        pNames.add(pLbl)
                    }
                }
                val range = startCol until paramNames.size
                if (!range.isEmpty() && paramNames.size < n - 1) {
                    val tName = "${factors[a].name} * ${factors[b].name}"
                    terms.add(ModelTerm(tName, range, pNames))
                    interactionSpecs.add(InteractionSpec(intArrayOf(a, b), range))
                }
            }
        }

        val p = paramNames.size
        if (n <= p) {
            nodes.add(OutputNode.TextNode(title = "GLM Warning", body = "Too few cases ($n) for full factorial model parameters ($p). Try fewer factors/interactions."))
            return OutputSection(title = "GLM Univariate", nodes = nodes)
        }

        // Fill X (n x p) and y (n) + compute normal equations X^T X and X^T y in a single pass
        val xtx = DoubleArray(p * p)
        val xty = DoubleArray(p)
        val rowBuf = DoubleArray(p)
        val yArr = DoubleArray(n)
        var ySum = 0.0
        val factorIdxMaps = factors.indices.map { fi ->
            factorLevels[fi].withIndex().associate { it.value to it.index }
        }

        try {
            for (i in 0 until n) {
                EngineCancellation.checkInterrupt(i)
                val c = cases[i]
                yArr[i] = c.y
                ySum += c.y
                Arrays.fill(rowBuf, 0.0)
                rowBuf[0] = 1.0
                var colPos = 1
                for (ci in covariates.indices) {
                    rowBuf[colPos++] = c.covVals[ci]
                }
                for (fi in factors.indices) {
                    val lIdx = factorIdxMaps[fi][c.factorKeys[fi]] ?: 0
                    val lCount = factorLevels[fi].size
                    if (lIdx < lCount - 1) {
                        rowBuf[colPos + lIdx] = 1.0
                    } else {
                        for (k in 0 until lCount - 1) rowBuf[colPos + k] = -1.0
                    }
                    colPos += (lCount - 1)
                }
                // Fill 2-way interaction columns directly as products of main effect columns
                for (spec in interactionSpecs) {
                    val rA = factorColRanges[spec.fIndices[0]]
                    val rB = factorColRanges[spec.fIndices[1]]
                    var idxOut = spec.colRange.first
                    for (ca in rA) {
                        for (cb in rB) {
                            rowBuf[idxOut++] = rowBuf[ca] * rowBuf[cb]
                        }
                    }
                }

                for (a in 0 until p) {
                    val ra = rowBuf[a]
                    if (ra == 0.0) continue
                    xty[a] += ra * c.y
                    for (b in a until p) {
                        val rb = rowBuf[b]
                        if (rb != 0.0) xtx[a * p + b] += ra * rb
                    }
                }
            }
            for (a in 0 until p) for (b in 0 until a) xtx[a * p + b] = xtx[b * p + a]

            // Invert X^T X (fallback tiny ridge if empty interaction cell causes collinearity)
            var invXtX = ProbabilityDistributions.invertMatrix(xtx, p)
            var usedRidgeFallback = false
            if (invXtX == null) {
                usedRidgeFallback = true
                for (a in 0 until p) xtx[a * p + a] += 1e-8
                invXtX = ProbabilityDistributions.invertMatrix(xtx, p)
            }
            if (invXtX == null) {
                nodes.add(OutputNode.TextNode(title = "GLM Error", body = "Design matrix is singular (empty cells or collinear covariates)."))
                return OutputSection(title = "GLM Univariate", nodes = nodes)
            }

            val beta = DoubleArray(p)
            for (a in 0 until p) {
                var s = 0.0
                for (b in 0 until p) s += invXtX[a * p + b] * xty[b]
                beta[a] = s
            }

            // Compute SS Total, Corrected Total, Model, Error
            val yMean = ySum / n
            var ssUncorrTotal = 0.0
            var ssCorrTotal = 0.0
            var ssModelUncorr = 0.0
            for (i in 0 until n) {
                ssUncorrTotal += yArr[i] * yArr[i]
                ssCorrTotal += (yArr[i] - yMean).pow(2)
            }
            for (a in 0 until p) ssModelUncorr += beta[a] * xty[a]
            val ssError = (ssUncorrTotal - ssModelUncorr).coerceAtLeast(1e-12)
            val ssCorrModel = (ssCorrTotal - ssError).coerceAtLeast(0.0)
            val dfModel = (p - 1).coerceAtLeast(1)
            val dfError = (n - p).coerceAtLeast(1)
            val msModel = ssCorrModel / dfModel
            val msError = ssError / dfError
            val r2 = if (ssCorrTotal > 1e-12) (ssCorrModel / ssCorrTotal).coerceIn(0.0, 1.0) else 0.0
            val adjR2 = (1.0 - (1.0 - r2) * (n - 1.0) / dfError).coerceIn(-1.0, 1.0)

            // Type III SS helper for arbitrary contiguous index range via Wald quadratic form:
            // SS_TypeIII(range) = beta_S^T * (invXtX_SS)^-1 * beta_S
            fun typeIIISS(range: IntRange): Double {
                val m = range.last - range.first + 1
                if (m <= 0) return 0.0
                if (m == 1) {
                    val idx = range.first
                    val diag = invXtX[idx * p + idx].coerceAtLeast(1e-15)
                    return (beta[idx] * beta[idx]) / diag
                }
                val sub = DoubleArray(m * m)
                val bSub = DoubleArray(m)
                for (i in 0 until m) {
                    bSub[i] = beta[range.first + i]
                    for (j in 0 until m) {
                        sub[i * m + j] = invXtX[(range.first + i) * p + (range.first + j)]
                    }
                }
                val sol = ProbabilityDistributions.solveLinearSystem(sub, bSub, m) ?: return 0.0
                var quad = 0.0
                for (i in 0 until m) quad += bSub[i] * sol[i]
                Arrays.fill(sub, 0.0); Arrays.fill(bSub, 0.0); Arrays.fill(sol, 0.0)
                return max(0.0, quad)
            }

            // Build Tests of Between-Subjects Effects Table
            val btwRecs = mutableListOf<PivotRecord>()
            fun makeEffectRecord(
                source: String,
                ss: Double,
                df: Int,
                includeFAndSig: Boolean = true,
                isTotal: Boolean = false
            ): PivotRecord {
                val ms = if (df > 0 && includeFAndSig || source == "Error") ss / df.coerceAtLeast(1) else Double.NaN
                val f = if (includeFAndSig && df > 0) (ms / msError).coerceAtLeast(0.0) else Double.NaN
                val sig = if (!f.isNaN()) ProbabilityDistributions.pValueF(f, df.toDouble(), dfError.toDouble()) else Double.NaN
                val etaP = if (includeFAndSig && (ss + ssError) > 1e-12) ss / (ss + ssError) else Double.NaN
                val pwr = if (!f.isNaN()) observedPowerF(f, df.toDouble(), dfError.toDouble(), cleanAlpha) else Double.NaN

                val metrics = linkedMapOf(
                    "Type III SS" to fmt3(ss),
                    "df" to df.toString(),
                    "Mean Square" to if (!ms.isNaN()) fmt3(ms) else "",
                    "F" to if (!f.isNaN()) fmt3(f) else "",
                    "Sig." to if (!sig.isNaN()) ProbabilityDistributions.formatSig(sig) else ""
                )
                if (includeEffectSize) {
                    metrics["Partial Eta²"] = if (!etaP.isNaN()) fmt3(etaP) else ""
                }
                if (includeObservedPower) {
                    metrics["Observed Power"] = if (!pwr.isNaN()) fmt3(pwr) else ""
                }
                metrics["Decision ($aDisplay)"] = if (!sig.isNaN()) decisionLabel(sig, cleanAlpha) else ""
                return PivotRecord(mapOf("Source" to source), metrics, isTotalRow = isTotal)
            }

            btwRecs.add(makeEffectRecord("Corrected Model", ssCorrModel, dfModel))
            val ssIntercept = typeIIISS(0..0)
            btwRecs.add(makeEffectRecord("Intercept", ssIntercept, 1))
            for (term in terms) {
                val dfTerm = term.colIndices.last - term.colIndices.first + 1
                val ssTerm = typeIIISS(term.colIndices)
                btwRecs.add(makeEffectRecord(term.name, ssTerm, dfTerm))
            }
            btwRecs.add(makeEffectRecord("Error", ssError, dfError, includeFAndSig = false))
            btwRecs.add(makeEffectRecord("Total", ssUncorrTotal, n, includeFAndSig = false, isTotal = true))
            btwRecs.add(makeEffectRecord("Corrected Total", ssCorrTotal, n - 1, includeFAndSig = false, isTotal = true))

            val btwCols = btwRecs.first().metrics.keys.toList()
            val note = buildString {
                append("R Squared = ${fmt3(r2)} (Adjusted R Squared = ${fmt3(adjR2)})  |  Alpha = $aDisplay")
                if (usedRidgeFallback) append("  |  Note: Missing cell design resolved via generalized Type-III fit.")
            }
            nodes.add(
                PivotNode(
                    "Tests of Between-Subjects Effects",
                    "Tests of Between-Subjects Effects (Dependent: ${dv.displayHeader(options.outputVarDisplay)})",
                    listOf("Source"), listOf("Source"), emptyList(), btwCols, btwRecs, look, footnote = note
                )
            )

            // Parameter Estimates Table
            if (includeParameterEstimates) {
                val tCrit = ProbabilityDistributions.tCritical(dfError.toDouble(), cleanAlpha)
                val paramRecs = mutableListOf<PivotRecord>()
                for (a in 0 until p) {
                    val se = sqrt((msError * invXtX[a * p + a]).coerceAtLeast(0.0))
                    val tVal = if (se > 1e-12) beta[a] / se else 0.0
                    val sigP = ProbabilityDistributions.pValueT(tVal, dfError.toDouble())
                    val etaP = (tVal * tVal) / (tVal * tVal + dfError)
                    val m = linkedMapOf(
                        "B" to fmt3(beta[a]),
                        "Std. Error" to fmt3(se),
                        "t" to fmt3(tVal),
                        "Sig." to ProbabilityDistributions.formatSig(sigP),
                        "$ciLabel CI Lower" to fmt3(beta[a] - tCrit * se),
                        "$ciLabel CI Upper" to fmt3(beta[a] + tCrit * se)
                    )
                    if (includeEffectSize) m["Partial Eta²"] = fmt3(etaP)
                    paramRecs.add(PivotRecord(mapOf("Parameter" to paramNames[a]), m))
                }
                nodes.add(
                    PivotNode(
                        "Parameter Estimates", "Parameter Estimates",
                        listOf("Parameter"), listOf("Parameter"), emptyList(),
                        paramRecs.first().metrics.keys.toList(), paramRecs, look
                    )
                )
            }

            // Estimated Marginal Means & Pairwise Comparisons (evaluated at covariate means)
            if (includeEmMeans && factors.isNotEmpty()) {
                val covMeans = DoubleArray(covariates.size) { ci -> cases.map { it.covVals[ci] }.average() }
                val tCrit = ProbabilityDistributions.tCritical(dfError.toDouble(), cleanAlpha)

                factors.forEachIndexed { fi, fv ->
                    val lvls = factorLevels[fi]
                    val fHdr = fv.displayHeader(options.outputVarDisplay)
                    val emmVectors = Array(lvls.size) { DoubleArray(p) }
                    val emmVals = DoubleArray(lvls.size)
                    val emmSEs = DoubleArray(lvls.size)
                    val emmRecs = mutableListOf<PivotRecord>()

                    // Contrast average over other factors (effect coding averages to 0 for all other main & interaction terms!)
                    lvls.forEachIndexed { li, lvl ->
                        val v = emmVectors[li]
                        v[0] = 1.0
                        for (ci in covariates.indices) v[1 + ci] = covMeans[ci]
                        val rng = factorColRanges[fi]
                        val lCount = lvls.size
                        if (li < lCount - 1) {
                            v[rng.first + li] = 1.0
                        } else {
                            for (k in 0 until lCount - 1) v[rng.first + k] = -1.0
                        }
                        var est = 0.0
                        for (a in 0 until p) est += v[a] * beta[a]
                        var vVar = 0.0
                        for (a in 0 until p) {
                            if (v[a] == 0.0) continue
                            for (b in 0 until p) {
                                if (v[b] != 0.0) vVar += v[a] * invXtX[a * p + b] * v[b]
                            }
                        }
                        val se = sqrt((msError * vVar).coerceAtLeast(0.0))
                        emmVals[li] = est
                        emmSEs[li] = se
                        emmRecs.add(
                            PivotRecord(
                                mapOf("Level" to fv.formatValue(lvl, true)),
                                mapOf(
                                    "Mean" to fmt3(est),
                                    "Std. Error" to fmt3(se),
                                    "$ciLabel CI Lower" to fmt3(est - tCrit * se),
                                    "$ciLabel CI Upper" to fmt3(est + tCrit * se)
                                )
                            )
                        )
                    }
                    nodes.add(
                        PivotNode(
                            "Estimated Marginal Means: $fHdr",
                            "Estimated Marginal Means — $fHdr",
                            listOf("Level"), listOf("Level"), emptyList(),
                            emmRecs.first().metrics.keys.toList(), emmRecs, look,
                            footnote = if (covariates.isNotEmpty()) "Covariates evaluated at sample means." else ""
                        )
                    )

                    // Pairwise Comparisons with Bonferroni adjustment
                    val numPairs = lvls.size * (lvls.size - 1) / 2
                    val tBonf = ProbabilityDistributions.tCritical(dfError.toDouble(), (cleanAlpha / numPairs.coerceAtLeast(1)).coerceAtLeast(1e-6))
                    val pairRecs = mutableListOf<PivotRecord>()
                    val dVec = DoubleArray(p)
                    for (i in lvls.indices) {
                        for (j in lvls.indices) {
                            if (i == j) continue
                            for (a in 0 until p) dVec[a] = emmVectors[i][a] - emmVectors[j][a]
                            var dVar = 0.0
                            for (a in 0 until p) {
                                if (dVec[a] == 0.0) continue
                                for (b in 0 until p) {
                                    if (dVec[b] != 0.0) dVar += dVec[a] * invXtX[a * p + b] * dVec[b]
                                }
                            }
                            val diff = emmVals[i] - emmVals[j]
                            val seDiff = sqrt((msError * dVar).coerceAtLeast(1e-15))
                            val tDiff = abs(diff) / seDiff
                            val pRaw = ProbabilityDistributions.pValueT(tDiff, dfError.toDouble())
                            val pBonf = (pRaw * numPairs).coerceAtMost(1.0)
                            val star = if (pBonf < cleanAlpha) "*" else ""
                            pairRecs.add(
                                PivotRecord(
                                    dimensions = mapOf(
                                        "(I) $fHdr" to fv.formatValue(lvls[i], true),
                                        "(J) $fHdr" to fv.formatValue(lvls[j], true)
                                    ),
                                    metrics = mapOf(
                                        "Mean Diff. (I-J)" to "${fmt3(diff)}$star",
                                        "Std. Error" to fmt3(seDiff),
                                        "Sig. (Bonferroni)" to ProbabilityDistributions.formatSig(pBonf),
                                        "$ciLabel CI Lower" to fmt3(diff - tBonf * seDiff),
                                        "$ciLabel CI Upper" to fmt3(diff + tBonf * seDiff)
                                    )
                                )
                            )
                        }
                    }
                    Arrays.fill(dVec, 0.0)
                    nodes.add(
                        PivotNode(
                            "Pairwise Comparisons: $fHdr",
                            "Pairwise Comparisons — $fHdr (Bonferroni)",
                            listOf("(I) $fHdr", "(J) $fHdr"), listOf("(I) $fHdr", "(J) $fHdr"), emptyList(),
                            pairRecs.first().metrics.keys.toList(), pairRecs, look,
                            footnote = "*. Mean difference is significant at the $aDisplay level (Bonferroni adjusted)."
                        )
                    )
                }
            }

            // Post-Hoc Tests if requested (runs One-Way marginal post-hocs per factor with >=3 levels using MSE)
            if (postHocMethods.isNotEmpty() && factors.isNotEmpty()) {
                val phRecs = mutableListOf<PivotRecord>()
                factors.forEachIndexed { fi, fv ->
                    val lvls = factorLevels[fi]
                    if (lvls.size < 3) return@forEachIndexed
                    val fHdr = fv.displayHeader(options.outputVarDisplay)
                    val lvlMeans = DoubleArray(lvls.size)
                    val lvlNs = IntArray(lvls.size)
                    val lvlVars = DoubleArray(lvls.size)
                    lvls.forEachIndexed { li, lvl ->
                        val ys = cases.filter { it.factorKeys[fi] == lvl }.map { it.y }
                        lvlNs[li] = ys.size
                        lvlMeans[li] = ys.average()
                        lvlVars[li] = if (ys.size >= 2) ys.sumOf { (it - lvlMeans[li]).pow(2) } / (ys.size - 1) else msError
                    }
                    val gCount = lvls.size
                    val numPairs = gCount * (gCount - 1) / 2
                    for (method in postHocMethods) {
                        for (i in 0 until gCount) {
                            for (j in 0 until gCount) {
                                if (i == j) continue
                                val diff = lvlMeans[i] - lvlMeans[j]
                                val isUnequalVar = !method.equalVariancesAssumed
                                val sePair = if (isUnequalVar) {
                                    sqrt(lvlVars[i] / lvlNs[i] + lvlVars[j] / lvlNs[j]).coerceAtLeast(1e-12)
                                } else {
                                    sqrt(msError * (1.0 / lvlNs[i] + 1.0 / lvlNs[j])).coerceAtLeast(1e-12)
                                }
                                val dfPair = if (isUnequalVar) {
                                    val a = lvlVars[i] / lvlNs[i]; val b = lvlVars[j] / lvlNs[j]
                                    ((a + b).pow(2) / ((a * a) / (lvlNs[i] - 1).coerceAtLeast(1) + (b * b) / (lvlNs[j] - 1).coerceAtLeast(1))).coerceAtLeast(1.0)
                                } else dfError.toDouble()
                                val tPair = abs(diff) / sePair
                                val rawP = ProbabilityDistributions.pValueT(tPair, dfPair)
                                val pAdj = when (method) {
                                    PostHocMethod.LSD -> rawP
                                    PostHocMethod.BONFERRONI -> (rawP * numPairs).coerceAtMost(1.0)
                                    PostHocMethod.SIDAK, PostHocMethod.TAMHANE_T2, PostHocMethod.DUNNETT_T3 ->
                                        (1.0 - (1.0 - rawP).pow(numPairs.toDouble())).coerceIn(rawP, 1.0)
                                    PostHocMethod.SCHEFFE -> ProbabilityDistributions.pValueF((tPair * tPair) / (gCount - 1), (gCount - 1).toDouble(), dfError.toDouble())
                                    PostHocMethod.TUKEY, PostHocMethod.GAMES_HOWELL, PostHocMethod.DUNNETT_C -> {
                                        val pBase = ProbabilityDistributions.pValueF(tPair * tPair, 1.0, dfPair)
                                        (1.0 - (1.0 - pBase).pow(max(1.0, numPairs * 0.72))).coerceIn(rawP, 1.0)
                                    }
                                    PostHocMethod.SNK, PostHocMethod.DUNCAN -> (1.0 - (1.0 - rawP).pow(max(1.0, gCount * 0.65))).coerceIn(rawP, 1.0)
                                }
                                val star = if (pAdj < cleanAlpha) "*" else ""
                                val mult = when (method) {
                                    PostHocMethod.BONFERRONI -> ProbabilityDistributions.tCritical(dfPair, cleanAlpha / numPairs.coerceAtLeast(1))
                                    PostHocMethod.SIDAK, PostHocMethod.TAMHANE_T2, PostHocMethod.DUNNETT_T3 -> {
                                        val sidakAlpha = (1.0 - (1.0 - cleanAlpha).pow(1.0 / numPairs.coerceAtLeast(1))).coerceIn(1e-6, 0.5)
                                        ProbabilityDistributions.tCritical(dfPair, sidakAlpha)
                                    }
                                    PostHocMethod.SCHEFFE -> ProbabilityDistributions.tCritical(dfPair, cleanAlpha / gCount.coerceAtLeast(2))
                                    else -> ProbabilityDistributions.tCritical(dfPair, cleanAlpha)
                                }
                                phRecs.add(
                                    PivotRecord(
                                        dimensions = mapOf(
                                            "Factor" to fHdr,
                                            "Method" to method.label,
                                            "(I)" to fv.formatValue(lvls[i], true),
                                            "(J)" to fv.formatValue(lvls[j], true)
                                        ),
                                        metrics = mapOf(
                                            "Mean Diff. (I-J)" to "${fmt3(diff)}$star",
                                            "Std. Error" to fmt3(sePair),
                                            "Sig." to ProbabilityDistributions.formatSig(pAdj),
                                            "$ciLabel CI Lower" to fmt3(diff - mult * sePair),
                                            "$ciLabel CI Upper" to fmt3(diff + mult * sePair)
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
                if (phRecs.isNotEmpty()) {
                    nodes.add(
                        PivotNode(
                            "Post Hoc Tests", "Post Hoc Multiple Comparisons",
                            listOf("Factor", "Method", "(I)", "(J)"),
                            listOf("Factor", "Method", "(I)", "(J)"),
                            emptyList(),
                            phRecs.first().metrics.keys.toList(),
                            phRecs,
                            look,
                            footnote = "*. Mean difference is significant at the $aDisplay level."
                        )
                    )
                }
            }

            // Profile Interaction Plot
            if (includeProfilePlot && factors.isNotEmpty()) {
                val f0 = factors[0]
                val lvls0 = factorLevels[0]
                val cats = lvls0.map { f0.formatValue(it, true) }
                val series = if (factors.size >= 2) {
                    val f1 = factors[1]
                    factorLevels[1].map { l1 ->
                        val sName = "${f1.name}=${f1.formatValue(l1, true)}"
                        val vals = lvls0.map { l0 ->
                            val sub = cases.filter { it.factorKeys[0] == l0 && it.factorKeys[1] == l1 }
                            if (sub.isEmpty()) 0.0 else sub.map { it.y }.average()
                        }
                        ChartBarSeries(sName, vals)
                    }
                } else {
                    val vals = lvls0.map { l0 ->
                        val sub = cases.filter { it.factorKeys[0] == l0 }
                        if (sub.isEmpty()) 0.0 else sub.map { it.y }.average()
                    }
                    listOf(ChartBarSeries(dv.displayHeader(options.outputVarDisplay), vals))
                }
                nodes.add(
                    OutputNode.ChartNode(
                        label = "Profile Plot",
                        chartSpec = ChartSpec(
                            chartType = ChartType.LINE,
                            title = "Estimated Marginal Means of ${dv.displayHeader(options.outputVarDisplay)}",
                            xAxisLabel = f0.displayHeader(options.outputVarDisplay),
                            yAxisLabel = "Estimated Marginal Means",
                            categories = cats,
                            series = series,
                            sampleCount = n
                        )
                    )
                )
            }

            Arrays.fill(invXtX, 0.0)
            Arrays.fill(beta, 0.0)
        } finally {
            Arrays.fill(xtx, 0.0)
            Arrays.fill(xty, 0.0)
            Arrays.fill(rowBuf, 0.0)
            Arrays.fill(yArr, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return OutputSection(title = "GLM Univariate", nodes = nodes)
    }

    // =========================================================================
    // 2. BINARY LOGISTIC REGRESSION (IRLS / MLE, Omnibus, Hosmer-Lemeshow, Exp(B))
    // =========================================================================
    private data class LogisticFit(
        val ll: Double,
        val minus2LL: Double,
        val beta: DoubleArray,
        val se: DoubleArray,
        val wald: DoubleArray,
        val pVal: DoubleArray,
        val predProbs: DoubleArray
    )

    fun runBinaryLogisticRegression(
        dataset: Dataset,
        depVarName: String,
        covariateNames: List<String>,
        categoricalNames: List<String> = emptyList(),
        method: LogisticMethod = LogisticMethod.ENTER,
        entryAlpha: Double = 0.05,
        removalAlpha: Double = 0.10,
        cutoff: Double = 0.50,
        confidenceLevel: Double = 0.95,
        includeHosmerLemeshow: Boolean = true,
        savePredProb: Boolean = false,
        savePredGroup: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val alpha = (1.0 - confidenceLevel).coerceIn(0.001, 0.5)
        val ciLabel = ciPercentLabel(confidenceLevel.coerceIn(0.5, 0.999))
        val aStr = formatAlpha(alpha)
        val cut = cutoff.coerceIn(0.05, 0.95)
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Logistic Regression"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val dv = dataset.getVariable(depVarName)
        val covVars = covariateNames.distinct().mapNotNull { dataset.getVariable(it) }.filter { it.name != depVarName }
        if (dv == null || covVars.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "Logistic Error", body = "Select a binary Dependent Variable and at least one Covariate."))
            return ProcedureWithDatasetResult(OutputSection(title = "Binary Logistic Regression", nodes = nodes))
        }
        val catSet = categoricalNames.toSet()

        val activeWithIdx = dataset.activeCasesWithIndices()
        val dvValues = linkedSetOf<String>()
        val rawCases = ArrayList<Pair<Int, Map<String, String>>>(activeWithIdx.size)
        for ((idx, row) in activeWithIdx) {
            EngineCancellation.checkInterrupt(idx)
            val yr = row[dv.name]
            if (dv.isMissingValue(yr)) continue
            val yClean = yr.orEmpty().trim()
            if (yClean.isEmpty()) continue
            var ok = true
            for (cv in covVars) {
                val xr = row[cv.name]
                if (cv.isMissingValue(xr)) { ok = false; break }
                if (cv.name !in catSet && com.example.model.toLocalizedDoubleOrNull(xr) == null) { ok = false; break }
                if (cv.name in catSet && xr.isNullOrBlank()) { ok = false; break }
            }
            if (ok) {
                dvValues.add(yClean)
                rawCases.add(idx to row)
            }
        }

        val sortedDvKeys = if (dv.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(dvValues) else dvValues.sorted()
        if (sortedDvKeys.size != 2) {
            nodes.add(OutputNode.TextNode(title = "Logistic Error", body = "Dependent variable '${dv.name}' must have exactly 2 valid categories (found ${sortedDvKeys.size})."))
            return ProcedureWithDatasetResult(OutputSection(title = "Binary Logistic Regression", nodes = nodes))
        }
        val negKey = sortedDvKeys[0]
        val posKey = sortedDvKeys[1]
        val negLabel = dv.formatValue(negKey, true)
        val posLabel = dv.formatValue(posKey, true)

        val n = rawCases.size
        val missingCount = activeWithIdx.size - n
        nodes.add(
            PivotNode(
                "Case Processing Summary", "Case Processing Summary",
                listOf("Unweighted Cases"), listOf("Unweighted Cases"), emptyList(),
                listOf("N", "Percent"),
                listOf(
                    PivotRecord(mapOf("Unweighted Cases" to "Included in Analysis"), mapOf("N" to "$n", "Percent" to fmt1(if (activeWithIdx.isNotEmpty()) n * 100.0 / activeWithIdx.size else 0.0))),
                    PivotRecord(mapOf("Unweighted Cases" to "Missing Cases"), mapOf("N" to "$missingCount", "Percent" to fmt1(if (activeWithIdx.isNotEmpty()) missingCount * 100.0 / activeWithIdx.size else 0.0))),
                    PivotRecord(mapOf("Unweighted Cases" to "Total"), mapOf("N" to "${activeWithIdx.size}", "Percent" to "100.0"), isTotalRow = true)
                ),
                look
            )
        )
        nodes.add(
            PivotNode(
                "Dependent Variable Encoding", "Dependent Variable Encoding",
                listOf("Original Value"), listOf("Original Value"), emptyList(),
                listOf("Internal Value"),
                listOf(
                    PivotRecord(mapOf("Original Value" to negLabel), mapOf("Internal Value" to "0")),
                    PivotRecord(mapOf("Original Value" to posLabel), mapOf("Internal Value" to "1"))
                ),
                look
            )
        )

        // Build predictor columns (dummy-encoding categorical covariates relative to first level)
        data class PredictorTerm(val termName: String, val colIndices: List<Int>)
        val colNames = mutableListOf<String>()
        val colArrays = mutableListOf<DoubleArray>()
        val predictorTerms = mutableListOf<PredictorTerm>()

        for (cv in covVars) {
            if (cv.name in catSet) {
                val lvlsSet = rawCases.map { it.second[cv.name].orEmpty().trim() }.toSet()
                val lvls = if (cv.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(lvlsSet) else lvlsSet.sorted()
                if (lvls.size < 2) continue
                val idxs = mutableListOf<Int>()
                for (li in 1 until lvls.size) {
                    val cIdx = colArrays.size
                    val lvl = lvls[li]
                    colNames.add("${cv.name}(${cv.formatValue(lvl, true)})")
                    colArrays.add(DoubleArray(n) { rPos -> if (rawCases[rPos].second[cv.name].orEmpty().trim() == lvl) 1.0 else 0.0 })
                    idxs.add(cIdx)
                }
                predictorTerms.add(PredictorTerm(cv.displayHeader(options.outputVarDisplay), idxs))
            } else {
                val cIdx = colArrays.size
                colNames.add(cv.displayHeader(options.outputVarDisplay))
                colArrays.add(DoubleArray(n) { rPos -> rawCases[rPos].second[cv.name]!!.trim().toDouble() })
                predictorTerms.add(PredictorTerm(cv.displayHeader(options.outputVarDisplay), listOf(cIdx)))
            }
        }

        val yBin = DoubleArray(n) { rPos -> if (rawCases[rPos].second[dv.name].orEmpty().trim() == posKey) 1.0 else 0.0 }
        val pCols = colArrays.size
        if (n <= pCols + 3 || pCols == 0) {
            nodes.add(OutputNode.TextNode(title = "Logistic Error", body = "Insufficient valid cases (N=$n) for $pCols predictor parameters."))
            return ProcedureWithDatasetResult(OutputSection(title = "Binary Logistic Regression", nodes = nodes))
        }

        val colsArray = colArrays.toTypedArray()
        var currentDataset: Dataset? = null

        try {
            // Block 0: Null (Intercept-Only) Model
            val fit0 = fitLogisticIRLS(yBin, colsArray, emptyList())
            val yPosCount = yBin.count { it >= 0.5 }
            val yNegCount = n - yPosCount
            val majorityClass = if (yPosCount >= yNegCount) 1 else 0
            val block0Pct = (max(yPosCount, yNegCount) * 100.0) / n

            nodes.add(
                PivotNode(
                    "Block 0: Classification Table", "Block 0: Beginning Block — Classification Table",
                    listOf("Observed"), listOf("Observed"), emptyList(),
                    listOf("Predicted: $negLabel", "Predicted: $posLabel", "Percentage Correct"),
                    listOf(
                        PivotRecord(
                            mapOf("Observed" to negLabel),
                            mapOf(
                                "Predicted: $negLabel" to if (majorityClass == 0) "$yNegCount" else "0",
                                "Predicted: $posLabel" to if (majorityClass == 1) "$yNegCount" else "0",
                                "Percentage Correct" to if (majorityClass == 0) "100.0" else ".0"
                            )
                        ),
                        PivotRecord(
                            mapOf("Observed" to posLabel),
                            mapOf(
                                "Predicted: $negLabel" to if (majorityClass == 0) "$yPosCount" else "0",
                                "Predicted: $posLabel" to if (majorityClass == 1) "$yPosCount" else "0",
                                "Percentage Correct" to if (majorityClass == 1) "100.0" else ".0"
                            )
                        ),
                        PivotRecord(
                            mapOf("Observed" to "Overall Percentage"),
                            mapOf("Predicted: $negLabel" to "", "Predicted: $posLabel" to "", "Percentage Correct" to fmt1(block0Pct)),
                            isTotalRow = true
                        )
                    ),
                    look
                )
            )
            if (fit0 != null) {
                nodes.add(
                    PivotNode(
                        "Block 0: Variables in the Equation", "Block 0: Variables in the Equation",
                        listOf("Step"), listOf("Step"), emptyList(),
                        listOf("B", "S.E.", "Wald", "df", "Sig.", "Exp(B)"),
                        listOf(
                            PivotRecord(
                                mapOf("Step" to "Constant"),
                                mapOf(
                                    "B" to fmt3(fit0.beta[0]),
                                    "S.E." to fmt3(fit0.se[0]),
                                    "Wald" to fmt3(fit0.wald[0]),
                                    "df" to "1",
                                    "Sig." to ProbabilityDistributions.formatSig(fit0.pVal[0]),
                                    "Exp(B)" to fmt3(exp(fit0.beta[0].coerceIn(-20.0, 20.0)))
                                )
                            )
                        ),
                        look
                    )
                )
            }

            // Select predictors according to method
            val selectedCols = mutableListOf<Int>()
            val stepLog = mutableListOf<String>()
            when (method) {
                LogisticMethod.ENTER -> {
                    for (j in 0 until pCols) selectedCols.add(j)
                }
                LogisticMethod.FORWARD_LR -> {
                    val remaining = (0 until pCols).toMutableList()
                    var prevFit = fit0 ?: fitLogisticIRLS(yBin, colsArray, emptyList())!!
                    while (remaining.isNotEmpty()) {
                        EngineCancellation.checkNow()
                        var bestJ = -1; var bestP = 1.0; var bestFit: LogisticFit? = null
                        for (cand in remaining) {
                            val candFit = fitLogisticIRLS(yBin, colsArray, selectedCols + cand) ?: continue
                            val chiDrop = max(0.0, prevFit.minus2LL - candFit.minus2LL)
                            val pDrop = ProbabilityDistributions.pValueChiSquare(chiDrop, 1.0)
                            if (pDrop < bestP) { bestP = pDrop; bestJ = cand; bestFit = candFit }
                        }
                        if (bestJ >= 0 && bestP <= entryAlpha && bestFit != null) {
                            selectedCols.add(bestJ)
                            remaining.remove(bestJ)
                            prevFit = bestFit
                            stepLog.add("Added ${colNames[bestJ]} (LR Sig.=${ProbabilityDistributions.formatSig(bestP)})")
                        } else break
                    }
                    if (selectedCols.isEmpty()) {
                        stepLog.add("No covariate met entry p <= ${formatAlpha(entryAlpha)}; falling back to Enter.")
                        for (j in 0 until pCols) selectedCols.add(j)
                    }
                }
                LogisticMethod.BACKWARD_LR -> {
                    for (j in 0 until pCols) selectedCols.add(j)
                    while (selectedCols.size > 1) {
                        EngineCancellation.checkNow()
                        val fullFit = fitLogisticIRLS(yBin, colsArray, selectedCols) ?: break
                        var worstPos = -1; var worstP = 0.0
                        for (pos in selectedCols.indices) {
                            val sub = selectedCols.filterIndexed { i, _ -> i != pos }
                            val subFit = fitLogisticIRLS(yBin, colsArray, sub) ?: continue
                            val chiDrop = max(0.0, subFit.minus2LL - fullFit.minus2LL)
                            val pDrop = ProbabilityDistributions.pValueChiSquare(chiDrop, 1.0)
                            if (pDrop > removalAlpha && pDrop > worstP) { worstP = pDrop; worstPos = pos }
                        }
                        if (worstPos >= 0) {
                            val removed = selectedCols.removeAt(worstPos)
                            stepLog.add("Removed ${colNames[removed]} (LR Sig.=${ProbabilityDistributions.formatSig(worstP)})")
                        } else break
                    }
                }
            }

            val fit1 = fitLogisticIRLS(yBin, colsArray, selectedCols)
            if (fit1 == null || fit0 == null) {
                nodes.add(OutputNode.TextNode(title = "Logistic Error", body = "Estimation failed to converge (complete separation or singular predictors)."))
                return ProcedureWithDatasetResult(OutputSection(title = "Binary Logistic Regression", nodes = nodes))
            }

            val ll0 = fit0.ll
            val ll1 = fit1.ll
            val m2ll0 = fit0.minus2LL
            val m2ll1 = fit1.minus2LL
            val modelChi2 = max(0.0, m2ll0 - m2ll1)
            val modelDf = selectedCols.size.coerceAtLeast(1)
            val modelSig = ProbabilityDistributions.pValueChiSquare(modelChi2, modelDf.toDouble())
            val coxSnell = (1.0 - exp((2.0 / n) * (ll0 - ll1))).coerceIn(0.0, 1.0)
            val maxR2 = (1.0 - exp((2.0 / n) * ll0)).coerceAtLeast(1e-9)
            val nagelkerke = (coxSnell / maxR2).coerceIn(0.0, 1.0)

            nodes.add(
                PivotNode(
                    "Omnibus Tests of Model Coefficients", "Block 1: Omnibus Tests of Model Coefficients",
                    listOf("Row"), listOf("Row"), emptyList(),
                    listOf("Chi-square", "df", "Sig.", "Decision ($aStr)"),
                    listOf("Step", "Block", "Model").map { lbl ->
                        PivotRecord(
                            mapOf("Row" to lbl),
                            mapOf(
                                "Chi-square" to fmt3(modelChi2),
                                "df" to "$modelDf",
                                "Sig." to ProbabilityDistributions.formatSig(modelSig),
                                "Decision ($aStr)" to decisionLabel(modelSig, alpha)
                            )
                        )
                    },
                    look
                )
            )
            nodes.add(
                PivotNode(
                    "Model Summary", "Model Summary",
                    listOf("Step"), listOf("Step"), emptyList(),
                    listOf("-2 Log likelihood", "Cox & Snell R Square", "Nagelkerke R Square"),
                    listOf(
                        PivotRecord(
                            mapOf("Step" to "1 (${method.label})"),
                            mapOf(
                                "-2 Log likelihood" to fmt3(m2ll1),
                                "Cox & Snell R Square" to fmt3(coxSnell),
                                "Nagelkerke R Square" to fmt3(nagelkerke)
                            )
                        )
                    ),
                    look,
                    footnote = if (stepLog.isNotEmpty()) stepLog.joinToString("; ") else ""
                )
            )

            // Hosmer & Lemeshow Goodness-of-Fit Test
            if (includeHosmerLemeshow && n >= 20) {
                val sortedIdx = (0 until n).sortedBy { fit1.predProbs[it] }
                val g = min(10, max(3, n / 5))
                var hlChi2 = 0.0
                val hlContRecs = mutableListOf<PivotRecord>()
                for (grp in 0 until g) {
                    val start = (grp * n) / g
                    val end = ((grp + 1) * n) / g
                    if (end <= start) continue
                    val ng = end - start
                    var obs1 = 0.0
                    var exp1 = 0.0
                    for (pos in start until end) {
                        val idx = sortedIdx[pos]
                        obs1 += yBin[idx]
                        exp1 += fit1.predProbs[idx]
                    }
                    val obs0 = ng - obs1
                    val exp0 = ng - exp1
                    if (exp1 > 1e-9 && exp0 > 1e-9) {
                        hlChi2 += (obs1 - exp1).pow(2) / exp1 + (obs0 - exp0).pow(2) / exp0
                    }
                    hlContRecs.add(
                        PivotRecord(
                            mapOf("Group" to "${grp + 1}"),
                            mapOf(
                                "Observed ($negLabel)" to fmt0(obs0),
                                "Expected ($negLabel)" to fmt2(exp0),
                                "Observed ($posLabel)" to fmt0(obs1),
                                "Expected ($posLabel)" to fmt2(exp1),
                                "Total" to "$ng"
                            )
                        )
                    )
                }
                val hlDf = (g - 2).coerceAtLeast(1)
                val hlSig = ProbabilityDistributions.pValueChiSquare(hlChi2, hlDf.toDouble())
                nodes.add(
                    PivotNode(
                        "Hosmer and Lemeshow Test", "Hosmer and Lemeshow Test",
                        listOf("Step"), listOf("Step"), emptyList(),
                        listOf("Chi-square", "df", "Sig.", "Decision ($aStr)"),
                        listOf(
                            PivotRecord(
                                mapOf("Step" to "1"),
                                mapOf(
                                    "Chi-square" to fmt3(hlChi2),
                                    "df" to "$hlDf",
                                    "Sig." to ProbabilityDistributions.formatSig(hlSig),
                                    "Decision ($aStr)" to decisionLabel(hlSig, alpha)
                                )
                            )
                        ),
                        look,
                        footnote = "Good model fit corresponds to non-significant Hosmer-Lemeshow Chi-Square (p >= $aStr)."
                    )
                )
            }

            // Classification Table at cutoff
            var tn = 0; var fp = 0; var fn = 0; var tp = 0
            for (i in 0 until n) {
                val obs1 = yBin[i] >= 0.5
                val pred1 = fit1.predProbs[i] >= cut
                if (!obs1 && !pred1) tn++
                else if (!obs1 && pred1) fp++
                else if (obs1 && !pred1) fn++
                else tp++
            }
            val pct0 = if (tn + fp > 0) tn * 100.0 / (tn + fp) else 0.0
            val pct1 = if (fn + tp > 0) tp * 100.0 / (fn + tp) else 0.0
            val pctOverall = (tn + tp) * 100.0 / n
            nodes.add(
                PivotNode(
                    "Classification Table", "Classification Table (Cut value = ${fmt2(cut)})",
                    listOf("Observed"), listOf("Observed"), emptyList(),
                    listOf("Predicted: $negLabel", "Predicted: $posLabel", "Percentage Correct"),
                    listOf(
                        PivotRecord(mapOf("Observed" to negLabel), mapOf("Predicted: $negLabel" to "$tn", "Predicted: $posLabel" to "$fp", "Percentage Correct" to fmt1(pct0))),
                        PivotRecord(mapOf("Observed" to posLabel), mapOf("Predicted: $negLabel" to "$fn", "Predicted: $posLabel" to "$tp", "Percentage Correct" to fmt1(pct1))),
                        PivotRecord(mapOf("Observed" to "Overall Percentage"), mapOf("Predicted: $negLabel" to "", "Predicted: $posLabel" to "", "Percentage Correct" to fmt1(pctOverall)), isTotalRow = true)
                    ),
                    look,
                    footnote = "Sensitivity = ${fmt1(pct1)}%  |  Specificity = ${fmt1(pct0)}%"
                )
            )

            // Variables in the Equation
            val zCrit = ProbabilityDistributions.normalInv(1.0 - alpha / 2.0)
            val eqRecs = mutableListOf<PivotRecord>()
            selectedCols.forEachIndexed { pos, colIdx ->
                val b = fit1.beta[pos + 1]
                val se = fit1.se[pos + 1]
                val expB = exp(b.coerceIn(-20.0, 20.0))
                val loExp = exp((b - zCrit * se).coerceIn(-20.0, 20.0))
                val hiExp = exp((b + zCrit * se).coerceIn(-20.0, 20.0))
                val sigV = fit1.pVal[pos + 1]
                eqRecs.add(
                    PivotRecord(
                        mapOf("Variable" to colNames[colIdx]),
                        mapOf(
                            "B" to fmt3(b),
                            "S.E." to fmt3(se),
                            "Wald" to fmt3(fit1.wald[pos + 1]),
                            "df" to "1",
                            "Sig." to ProbabilityDistributions.formatSig(sigV),
                            "Exp(B)" to fmt3(expB),
                            "$ciLabel CI Lo Exp(B)" to fmt3(loExp),
                            "$ciLabel CI Hi Exp(B)" to fmt3(hiExp),
                            "Decision ($aStr)" to decisionLabel(sigV, alpha)
                        )
                    )
                )
            }
            eqRecs.add(
                PivotRecord(
                    mapOf("Variable" to "Constant"),
                    mapOf(
                        "B" to fmt3(fit1.beta[0]),
                        "S.E." to fmt3(fit1.se[0]),
                        "Wald" to fmt3(fit1.wald[0]),
                        "df" to "1",
                        "Sig." to ProbabilityDistributions.formatSig(fit1.pVal[0]),
                        "Exp(B)" to fmt3(exp(fit1.beta[0].coerceIn(-20.0, 20.0))),
                        "$ciLabel CI Lo Exp(B)" to "",
                        "$ciLabel CI Hi Exp(B)" to "",
                        "Decision ($aStr)" to ""
                    )
                )
            )
            nodes.add(
                PivotNode(
                    "Variables in the Equation", "Variables in the Equation",
                    listOf("Variable"), listOf("Variable"), emptyList(),
                    eqRecs.first().metrics.keys.toList(), eqRecs, look
                )
            )

            // Save predicted probability (PRE_1) and predicted group (PGR_1) if requested
            if (savePredProb || savePredGroup) {
                var dsOut = dataset
                val casePosByOrig = HashMap<Int, Int>(n)
                rawCases.forEachIndexed { pos, (origIdx, _) -> casePosByOrig[origIdx] = pos }

                if (savePredProb) {
                    val pVarName = uniqueVarName(dsOut, "PRE_1")
                    val pDef = VariableDef(name = pVarName, type = VariableType.NUMERIC, decimals = 4, label = "Predicted probability ($depVarName)", measure = MeasurementLevel.SCALE)
                    val newVars = dsOut.variables + pDef
                    val newCases = CompactRowMap.updateColumnAcrossCases(dsOut.cases, newVars.map { it.name }, pVarName) { rowIdx, _ ->
                        val pos = casePosByOrig[rowIdx]
                        if (pos != null) fmt4(fit1.predProbs[pos]) else ""
                    }
                    dsOut = dsOut.copy(variables = newVars, cases = newCases)
                }
                if (savePredGroup) {
                    val gVarName = uniqueVarName(dsOut, "PGR_1")
                    val gDef = VariableDef(
                        name = gVarName,
                        type = if (dv.type.isNumericLike) VariableType.NUMERIC else VariableType.STRING,
                        decimals = 0,
                        label = "Predicted group ($depVarName)",
                        valueLabels = mapOf(negKey to negLabel, posKey to posLabel),
                        measure = MeasurementLevel.NOMINAL
                    )
                    val newVars = dsOut.variables + gDef
                    val newCases = CompactRowMap.updateColumnAcrossCases(dsOut.cases, newVars.map { it.name }, gVarName) { rowIdx, _ ->
                        val pos = casePosByOrig[rowIdx]
                        if (pos != null) {
                            if (fit1.predProbs[pos] >= cut) posKey else negKey
                        } else ""
                    }
                    dsOut = dsOut.copy(variables = newVars, cases = newCases)
                }
                currentDataset = dsOut
            }
        } finally {
            Arrays.fill(yBin, 0.0)
            colsArray.forEach { Arrays.fill(it, 0.0) }
            MemoryResourceGuard.releaseAfterProcedure()
        }

        return ProcedureWithDatasetResult(OutputSection(title = "Binary Logistic Regression", nodes = nodes), currentDataset)
    }

    private fun fitLogisticIRLS(y: DoubleArray, cols: Array<DoubleArray>, activeCols: List<Int>): LogisticFit? {
        val n = y.size
        val k = activeCols.size
        val m = k + 1
        val beta = DoubleArray(m)
        val pMean = y.average().coerceIn(0.01, 0.99)
        beta[0] = ln(pMean / (1.0 - pMean))

        val probs = DoubleArray(n)
        val xtwx = DoubleArray(m * m)
        val xtwz = DoubleArray(m)
        val rowBuf = DoubleArray(m)

        fun logLik(b: DoubleArray): Double {
            var ll = 0.0
            for (i in 0 until n) {
                var eta = b[0]
                for (a in 0 until k) eta += b[a + 1] * cols[activeCols[a]][i]
                val p = 1.0 / (1.0 + exp(-eta.coerceIn(-25.0, 25.0)))
                val pc = p.coerceIn(1e-12, 1.0 - 1e-12)
                ll += y[i] * ln(pc) + (1.0 - y[i]) * ln(1.0 - pc)
            }
            return ll
        }

        try {
            var currentLl = logLik(beta)
            for (iter in 0 until 30) {
                EngineCancellation.checkNow()
                Arrays.fill(xtwx, 0.0)
                Arrays.fill(xtwz, 0.0)
                for (i in 0 until n) {
                    var eta = beta[0]
                    rowBuf[0] = 1.0
                    for (a in 0 until k) {
                        val xv = cols[activeCols[a]][i]
                        rowBuf[a + 1] = xv
                        eta += beta[a + 1] * xv
                    }
                    val p = 1.0 / (1.0 + exp(-eta.coerceIn(-25.0, 25.0)))
                    val w = (p * (1.0 - p)).coerceAtLeast(1e-7)
                    val g = y[i] - p
                    for (a in 0 until m) {
                        val ra = rowBuf[a]
                        xtwz[a] += ra * g
                        for (b in a until m) xtwx[a * m + b] += w * ra * rowBuf[b]
                    }
                }
                for (a in 0 until m) {
                    for (b in 0 until a) xtwx[a * m + b] = xtwx[b * m + a]
                    xtwx[a * m + a] += 1e-7 // tiny ridge safeguard against separation
                }
                val delta = ProbabilityDistributions.solveLinearSystem(xtwx, xtwz, m) ?: break
                var step = 1.0
                var accepted = false
                while (step >= 0.03125) {
                    val cand = DoubleArray(m) { beta[it] + step * delta[it] }
                    val candLl = logLik(cand)
                    if (candLl >= currentLl - 1e-8) {
                        System.arraycopy(cand, 0, beta, 0, m)
                        currentLl = candLl
                        accepted = true
                        break
                    }
                    step *= 0.5
                }
                val maxDelta = delta.maxOfOrNull { abs(it) } ?: 0.0
                Arrays.fill(delta, 0.0)
                if (!accepted || maxDelta < 1e-6) break
            }

            // Final Fisher Information matrix at converged beta for SE & Wald
            Arrays.fill(xtwx, 0.0)
            for (i in 0 until n) {
                var eta = beta[0]
                rowBuf[0] = 1.0
                for (a in 0 until k) {
                    val xv = cols[activeCols[a]][i]
                    rowBuf[a + 1] = xv
                    eta += beta[a + 1] * xv
                }
                val p = 1.0 / (1.0 + exp(-eta.coerceIn(-25.0, 25.0)))
                probs[i] = p
                val w = (p * (1.0 - p)).coerceAtLeast(1e-7)
                for (a in 0 until m) for (b in a until m) xtwx[a * m + b] += w * rowBuf[a] * rowBuf[b]
            }
            for (a in 0 until m) {
                for (b in 0 until a) xtwx[a * m + b] = xtwx[b * m + a]
                xtwx[a * m + a] += 1e-7
            }
            val cov = ProbabilityDistributions.invertMatrix(xtwx, m) ?: return null
            val se = DoubleArray(m) { j -> sqrt(cov[j * m + j].coerceAtLeast(0.0)) }
            val wald = DoubleArray(m) { j -> if (se[j] > 1e-12) (beta[j] / se[j]).pow(2) else 0.0 }
            val pVals = DoubleArray(m) { j -> ProbabilityDistributions.pValueChiSquare(wald[j], 1.0) }
            Arrays.fill(cov, 0.0)

            return LogisticFit(
                ll = currentLl,
                minus2LL = -2.0 * currentLl,
                beta = beta,
                se = se,
                wald = wald,
                pVal = pVals,
                predProbs = probs
            )
        } finally {
            Arrays.fill(xtwx, 0.0); Arrays.fill(xtwz, 0.0); Arrays.fill(rowBuf, 0.0)
        }
    }

    // =========================================================================
    // 3. LINEAR DISCRIMINANT FUNCTION ANALYSIS
    // =========================================================================
    fun runDiscriminantAnalysis(
        dataset: Dataset,
        groupVarName: String,
        groupMin: Double? = null,
        groupMax: Double? = null,
        independentVars: List<String>,
        priorsEqual: Boolean = true,
        includeDescriptives: Boolean = true,
        includeAnova: Boolean = true,
        includeBoxM: Boolean = true,
        includeStructureMatrix: Boolean = true,
        includeFisherCoeffs: Boolean = true,
        leaveOneOutCrossVal: Boolean = true,
        saveDiscScores: Boolean = false,
        savePredGroup: Boolean = false,
        alpha: Double = 0.05,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = alpha.coerceIn(0.001, 0.5)
        val aStr = formatAlpha(cleanAlpha)
        val gVar = dataset.getVariable(groupVarName)
        val indVars = independentVars.distinct().mapNotNull { dataset.getVariable(it) }.filter { it.name != groupVarName }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Discriminant Analysis"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val p = indVars.size
        if (gVar == null || p < 1) {
            nodes.add(OutputNode.TextNode(title = "Discriminant Error", body = "Select a Grouping Variable and at least 1 numeric Independent Variable."))
            return ProcedureWithDatasetResult(OutputSection(title = "Discriminant Analysis", nodes = nodes))
        }

        val activeWithIdx = dataset.activeCasesWithIndices()
        data class DiscCase(val origIdx: Int, val groupKey: String, val x: DoubleArray)
        val grouped = linkedMapOf<String, MutableList<DiscCase>>()
        val tmp = DoubleArray(p)

        try {
            var pos = 0
            for ((origIdx, r) in activeWithIdx) {
                EngineCancellation.checkInterrupt(pos++)
                val gr = r[gVar.name]
                if (gVar.isMissingValue(gr)) continue
                val gKey = gr.orEmpty().trim()
                if (gKey.isEmpty()) continue
                if (groupMin != null && groupMax != null) {
                    val gNum = com.example.model.toLocalizedDoubleOrNull(gKey) ?: continue
                    if (gNum < groupMin || gNum > groupMax) continue
                }
                var ok = true
                for (j in 0 until p) {
                    val xr = r[indVars[j].name]
                    if (indVars[j].isMissingValue(xr)) { ok = false; break }
                    val d = com.example.model.toLocalizedDoubleOrNull(xr)
                    if (d == null) { ok = false; break }
                    tmp[j] = d
                }
                if (ok) grouped.getOrPut(gKey) { mutableListOf() }.add(DiscCase(origIdx, gKey, tmp.copyOf()))
            }
        } finally {
            Arrays.fill(tmp, 0.0)
        }

        val sortedKeys = (if (gVar.type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(grouped.keys) else grouped.keys.sorted())
            .filter { (grouped[it]?.size ?: 0) >= 2 }
        val gCount = sortedKeys.size
        if (gCount < 2) {
            nodes.add(OutputNode.TextNode(title = "Discriminant Error", body = "Grouping variable requires at least 2 valid groups with >= 2 cases each."))
            return ProcedureWithDatasetResult(OutputSection(title = "Discriminant Analysis", nodes = nodes))
        }

        val allCases = sortedKeys.flatMap { grouped[it]!! }
        val n = allCases.size
        if (n <= gCount + p) {
            nodes.add(OutputNode.TextNode(title = "Discriminant Error", body = "Insufficient valid cases (N=$n) relative to groups ($gCount) and predictors ($p)."))
            return ProcedureWithDatasetResult(OutputSection(title = "Discriminant Analysis", nodes = nodes))
        }

        val gMeans = Array(gCount) { DoubleArray(p) }
        val grandMean = DoubleArray(p)
        val gSizes = IntArray(gCount)
        val wMat = DoubleArray(p * p)
        val bMat = DoubleArray(p * p)
        val tMat = DoubleArray(p * p)
        val pooledCov = DoubleArray(p * p)
        val priors = DoubleArray(gCount)
        var currentDataset: Dataset? = null

        try {
            sortedKeys.forEachIndexed { g, key ->
                val list = grouped[key]!!
                gSizes[g] = list.size
                priors[g] = if (priorsEqual) 1.0 / gCount else list.size.toDouble() / n
                for (c in list) {
                    for (j in 0 until p) {
                        gMeans[g][j] += c.x[j]
                        grandMean[j] += c.x[j]
                    }
                }
                for (j in 0 until p) gMeans[g][j] /= gSizes[g]
            }
            for (j in 0 until p) grandMean[j] /= n

            // Within SSCP W, Between SSCP B, and Box's M log-det sum
            var boxLogDetSum = 0.0
            sortedKeys.forEachIndexed { g, key ->
                val list = grouped[key]!!
                val ng = list.size
                val gCov = DoubleArray(p * p)
                for (c in list) {
                    for (i in 0 until p) {
                        val di = c.x[i] - gMeans[g][i]
                        for (j in i until p) {
                            val prod = di * (c.x[j] - gMeans[g][j])
                            wMat[i * p + j] += prod
                            gCov[i * p + j] += prod
                        }
                    }
                }
                for (i in 0 until p) for (j in 0 until i) gCov[i * p + j] = gCov[j * p + i]
                for (idx in gCov.indices) gCov[idx] /= (ng - 1).coerceAtLeast(1)
                val detG = ProbabilityDistributions.determinant(gCov, p).coerceAtLeast(1e-18)
                boxLogDetSum += (ng - 1) * ln(detG)
                Arrays.fill(gCov, 0.0)

                for (i in 0 until p) {
                    val di = gMeans[g][i] - grandMean[i]
                    for (j in i until p) bMat[i * p + j] += ng * di * (gMeans[g][j] - grandMean[j])
                }
            }
            val dfW = (n - gCount).toDouble()
            val dfB = (gCount - 1).toDouble()
            for (i in 0 until p) {
                for (j in i until p) {
                    wMat[j * p + i] = wMat[i * p + j]
                    bMat[j * p + i] = bMat[i * p + j]
                    tMat[i * p + j] = wMat[i * p + j] + bMat[i * p + j]
                    tMat[j * p + i] = tMat[i * p + j]
                }
            }
            for (idx in pooledCov.indices) pooledCov[idx] = wMat[idx] / dfW

            // Group Statistics Table
            if (includeDescriptives) {
                val gsRecs = mutableListOf<PivotRecord>()
                sortedKeys.forEachIndexed { g, key ->
                    val gLbl = gVar.formatValue(key, true)
                    val list = grouped[key]!!
                    for (j in 0 until p) {
                        val sd = sqrt(list.sumOf { (it.x[j] - gMeans[g][j]).pow(2) } / (gSizes[g] - 1).coerceAtLeast(1))
                        gsRecs.add(
                            PivotRecord(
                                mapOf("Group" to gLbl, "Variable" to indVars[j].displayHeader(options.outputVarDisplay)),
                                mapOf("Mean" to fmt3(gMeans[g][j]), "Std. Deviation" to fmt3(sd), "Valid N" to "${gSizes[g]}")
                            )
                        )
                    }
                }
                nodes.add(
                    PivotNode(
                        "Group Statistics", "Group Statistics",
                        listOf("Group", "Variable"), listOf("Group", "Variable"), emptyList(),
                        listOf("Mean", "Std. Deviation", "Valid N"), gsRecs, look
                    )
                )
            }

            // Tests of Equality of Group Means (Univariate Wilks' Lambda & F)
            if (includeAnova) {
                val eqRecs = (0 until p).map { j ->
                    val wjj = wMat[j * p + j].coerceAtLeast(1e-12)
                    val tjj = tMat[j * p + j].coerceAtLeast(1e-12)
                    val bjj = bMat[j * p + j].coerceAtLeast(0.0)
                    val lambda = (wjj / tjj).coerceIn(0.0, 1.0)
                    val f = (bjj / dfB) / (wjj / dfW)
                    val sig = ProbabilityDistributions.pValueF(f, dfB, dfW)
                    PivotRecord(
                        mapOf("Variable" to indVars[j].displayHeader(options.outputVarDisplay)),
                        mapOf(
                            "Wilks' Lambda" to fmt3(lambda),
                            "F" to fmt3(f),
                            "df1" to "${dfB.toInt()}",
                            "df2" to "${dfW.toInt()}",
                            "Sig." to ProbabilityDistributions.formatSig(sig),
                            "Decision ($aStr)" to decisionLabel(sig, cleanAlpha)
                        )
                    )
                }
                nodes.add(
                    PivotNode(
                        "Tests of Equality of Group Means", "Tests of Equality of Group Means",
                        listOf("Variable"), listOf("Variable"), emptyList(),
                        eqRecs.first().metrics.keys.toList(), eqRecs, look
                    )
                )
            }

            // Box's M Test
            if (includeBoxM) {
                val detPooled = ProbabilityDistributions.determinant(pooledCov, p).coerceAtLeast(1e-18)
                val boxM = (dfW * ln(detPooled) - boxLogDetSum).coerceAtLeast(0.0)
                val sumInvDf = gSizes.sumOf { 1.0 / (it - 1).coerceAtLeast(1) } - 1.0 / dfW
                val c1 = sumInvDf * (2.0 * p * p + 3.0 * p - 1.0) / (6.0 * (p + 1) * (gCount - 1)).coerceAtLeast(1.0)
                val boxChi = boxM * (1.0 - c1)
                val boxDf = 0.5 * p * (p + 1) * (gCount - 1)
                val boxSig = ProbabilityDistributions.pValueChiSquare(boxChi.coerceAtLeast(0.0), boxDf)
                nodes.add(
                    PivotNode(
                        "Box's Test", "Box's Test of Equality of Covariance Matrices",
                        listOf("Statistic"), listOf("Statistic"), emptyList(),
                        listOf("Value"),
                        listOf(
                            PivotRecord(mapOf("Statistic" to "Box's M"), mapOf("Value" to fmt3(boxM))),
                            PivotRecord(mapOf("Statistic" to "Approx. Chi-Square / F"), mapOf("Value" to "${fmt3(boxChi)} (F=${fmt3(boxChi / boxDf.coerceAtLeast(1.0))})")),
                            PivotRecord(mapOf("Statistic" to "df1"), mapOf("Value" to "${boxDf.toInt()}")),
                            PivotRecord(mapOf("Statistic" to "Sig."), mapOf("Value" to ProbabilityDistributions.formatSig(boxSig))),
                            PivotRecord(mapOf("Statistic" to "Decision ($aStr)"), mapOf("Value" to decisionLabel(boxSig, cleanAlpha)))
                        ),
                        look
                    )
                )
            }

            // Generalized Eigenproblem: W^-1 * B via W^-1/2 * B * W^-1/2
            val wReg = wMat.copyOf()
            for (i in 0 until p) wReg[i * p + i] += 1e-9
            val (eigW, vecW) = ProbabilityDistributions.jacobiEigenSymmetric(wReg, p)
            val invSqrtW = DoubleArray(p * p)
            val tmpM = DoubleArray(p * p)
            val symB = DoubleArray(p * p)
            for (i in 0 until p) for (j in 0 until p) {
                var s = 0.0
                for (c in 0 until p) s += vecW[i * p + c] * (1.0 / sqrt(eigW[c].coerceAtLeast(1e-10))) * vecW[j * p + c]
                invSqrtW[i * p + j] = s
            }
            for (i in 0 until p) for (j in 0 until p) {
                var s = 0.0; for (c in 0 until p) s += invSqrtW[i * p + c] * bMat[c * p + j]; tmpM[i * p + j] = s
            }
            for (i in 0 until p) for (j in 0 until p) {
                var s = 0.0; for (c in 0 until p) s += tmpM[i * p + c] * invSqrtW[c * p + j]; symB[i * p + j] = s
            }
            val (rawLambdas, uMat) = ProbabilityDistributions.jacobiEigenSymmetric(symB, p)
            val m = min(p, gCount - 1)

            // Unstandardized raw canonical coefficients: a_k = sqrt(dfW) * invSqrtW * u_k (so within-group SD of score = 1)
            val rawCoeffs = DoubleArray(p * m)
            val pooledSds = DoubleArray(p) { j -> sqrt(pooledCov[j * p + j].coerceAtLeast(1e-12)) }
            for (k in 0 until m) {
                for (i in 0 until p) {
                    var s = 0.0
                    for (j in 0 until p) s += invSqrtW[i * p + j] * uMat[j * p + k]
                    rawCoeffs[i * m + k] = s * sqrt(dfW)
                }
            }
            val lambdas = DoubleArray(m) { k -> max(0.0, rawLambdas[k]) }
            val eigSum = lambdas.sum().coerceAtLeast(1e-12)

            // Eigenvalues table
            var cumPct = 0.0
            val eigRecs = (0 until m).map { k ->
                val pct = (lambdas[k] / eigSum) * 100.0
                cumPct += pct
                val rc = sqrt(lambdas[k] / (1.0 + lambdas[k]))
                PivotRecord(
                    mapOf("Function" to "${k + 1}"),
                    mapOf(
                        "Eigenvalue" to fmt3(lambdas[k]),
                        "% of Variance" to fmt1(pct),
                        "Cumulative %" to fmt1(cumPct),
                        "Canonical Correlation" to fmt3(rc)
                    )
                )
            }
            nodes.add(
                PivotNode(
                    "Eigenvalues", "Summary of Canonical Discriminant Functions — Eigenvalues",
                    listOf("Function"), listOf("Function"), emptyList(),
                    eigRecs.first().metrics.keys.toList(), eigRecs, look
                )
            )

            // Wilks' Lambda sequential significance tests
            val wilksRecs = (0 until m).map { startK ->
                var wl = 1.0
                for (k in startK until m) wl *= 1.0 / (1.0 + lambdas[k])
                val chi2 = -((n - 1.0) - 0.5 * (p + gCount)) * ln(wl.coerceAtLeast(1e-12))
                val dfWl = (p - startK) * (gCount - startK - 1)
                val sigWl = ProbabilityDistributions.pValueChiSquare(chi2.coerceAtLeast(0.0), dfWl.coerceAtLeast(1).toDouble())
                val lbl = if (startK < m - 1) "${startK + 1} through $m" else "${startK + 1}"
                PivotRecord(
                    mapOf("Test of Function(s)" to lbl),
                    mapOf(
                        "Wilks' Lambda" to fmt3(wl),
                        "Chi-square" to fmt3(max(0.0, chi2)),
                        "df" to "$dfWl",
                        "Sig." to ProbabilityDistributions.formatSig(sigWl),
                        "Decision ($aStr)" to decisionLabel(sigWl, cleanAlpha)
                    )
                )
            }
            nodes.add(
                PivotNode(
                    "Wilks' Lambda", "Wilks' Lambda",
                    listOf("Test of Function(s)"), listOf("Test of Function(s)"), emptyList(),
                    wilksRecs.first().metrics.keys.toList(), wilksRecs, look
                )
            )

            // Standardized Coefficients & Structure Matrix
            val funcCols = (1..m).map { "Function $it" }
            val stdRecs = (0 until p).map { i ->
                val met = linkedMapOf<String, String>()
                for (k in 0 until m) met["Function ${k + 1}"] = fmt3(rawCoeffs[i * m + k] * pooledSds[i])
                PivotRecord(mapOf("Variable" to indVars[i].displayHeader(options.outputVarDisplay)), met)
            }
            nodes.add(PivotNode("Standardized Coefficients", "Standardized Canonical Discriminant Function Coefficients", listOf("Variable"), listOf("Variable"), emptyList(), funcCols, stdRecs, look))

            if (includeStructureMatrix) {
                val structRecs = (0 until p).map { i ->
                    val met = linkedMapOf<String, String>()
                    for (k in 0 until m) {
                        var covWithFunc = 0.0
                        for (j in 0 until p) covWithFunc += pooledCov[i * p + j] * rawCoeffs[j * m + k]
                        met["Function ${k + 1}"] = fmt3((covWithFunc / pooledSds[i]).coerceIn(-1.0, 1.0))
                    }
                    PivotRecord(mapOf("Variable" to indVars[i].displayHeader(options.outputVarDisplay)), met)
                }
                nodes.add(PivotNode("Structure Matrix", "Structure Matrix (Pooled within-groups correlations)", listOf("Variable"), listOf("Variable"), emptyList(), funcCols, structRecs, look))
            }

            // Functions at Group Centroids
            val rawConstants = DoubleArray(m) { k ->
                var s = 0.0; for (i in 0 until p) s += rawCoeffs[i * m + k] * grandMean[i]; -s
            }
            val centroidRecs = sortedKeys.mapIndexed { g, key ->
                val met = linkedMapOf<String, String>()
                for (k in 0 until m) {
                    var score = rawConstants[k]
                    for (i in 0 until p) score += rawCoeffs[i * m + k] * gMeans[g][i]
                    met["Function ${k + 1}"] = fmt3(score)
                }
                PivotRecord(mapOf("Group" to gVar.formatValue(key, true)), met)
            }
            nodes.add(PivotNode("Functions at Group Centroids", "Functions at Group Centroids", listOf("Group"), listOf("Group"), emptyList(), funcCols, centroidRecs, look))

            // Classification via Fisher's Linear Discriminant Functions
            val pooledReg = pooledCov.copyOf()
            for (i in 0 until p) pooledReg[i * p + i] += 1e-8
            val invPooled = ProbabilityDistributions.invertMatrix(pooledReg, p)
            if (invPooled != null) {
                val fisherW = Array(gCount) { DoubleArray(p) }
                val fisherConst = DoubleArray(gCount)
                for (g in 0 until gCount) {
                    for (i in 0 until p) {
                        var s = 0.0
                        for (j in 0 until p) s += invPooled[i * p + j] * gMeans[g][j]
                        fisherW[g][i] = s
                    }
                    var quad = 0.0
                    for (i in 0 until p) quad += fisherW[g][i] * gMeans[g][i]
                    fisherConst[g] = -0.5 * quad + ln(priors[g].coerceAtLeast(1e-9))
                }

                if (includeFisherCoeffs) {
                    val gCols = sortedKeys.map { gVar.formatValue(it, true) }
                    val fRecs = mutableListOf<PivotRecord>()
                    for (i in 0 until p) {
                        val met = linkedMapOf<String, String>()
                        for (g in 0 until gCount) met[gCols[g]] = fmt3(fisherW[g][i])
                        fRecs.add(PivotRecord(mapOf("Variable" to indVars[i].displayHeader(options.outputVarDisplay)), met))
                    }
                    val cMet = linkedMapOf<String, String>()
                    for (g in 0 until gCount) cMet[gCols[g]] = fmt3(fisherConst[g])
                    fRecs.add(PivotRecord(mapOf("Variable" to "(Constant)"), cMet))
                    nodes.add(PivotNode("Classification Function Coefficients", "Classification Function Coefficients (Fisher's Linear Discriminant)", listOf("Variable"), listOf("Variable"), emptyList(), gCols, fRecs, look))
                }

                // Original Classification Matrix + LOO Cross-Validated Matrix
                val origConf = Array(gCount) { IntArray(gCount) }
                val looConf = Array(gCount) { IntArray(gCount) }
                val predGroupIdxOrig = IntArray(n)
                var origCorrect = 0
                var looCorrect = 0
                val groupIdxMap = sortedKeys.withIndex().associate { it.value to it.index }

                fun classifyVec(x: DoubleArray): Int {
                    var bestG = 0; var bestScore = Double.NEGATIVE_INFINITY
                    for (g in 0 until gCount) {
                        var sc = fisherConst[g]
                        for (i in 0 until p) sc += fisherW[g][i] * x[i]
                        if (sc > bestScore) { bestScore = sc; bestG = g }
                    }
                    return bestG
                }

                for (pos in allCases.indices) {
                    val c = allCases[pos]
                    val trueG = groupIdxMap[c.groupKey] ?: 0
                    val pOrig = classifyVec(c.x)
                    predGroupIdxOrig[pos] = pOrig
                    origConf[trueG][pOrig]++
                    if (pOrig == trueG) origCorrect++

                    if (leaveOneOutCrossVal) {
                        // LOO Mahalanobis approximation adjusting group mean for held-out case
                        var bestLooG = 0; var bestLooScore = Double.NEGATIVE_INFINITY
                        for (g in 0 until gCount) {
                            val score = if (g != trueG) {
                                var sc = fisherConst[g]
                                for (i in 0 until p) sc += fisherW[g][i] * c.x[i]
                                sc
                            } else {
                                val ng = gSizes[g]
                                val diff = DoubleArray(p) { i ->
                                    val looMean = (gMeans[g][i] * ng - c.x[i]) / (ng - 1).coerceAtLeast(1)
                                    c.x[i] - looMean
                                }
                                var d2 = 0.0
                                for (i in 0 until p) for (j in 0 until p) d2 += diff[i] * invPooled[i * p + j] * diff[j]
                                -0.5 * d2 + ln(priors[g].coerceAtLeast(1e-9))
                            }
                            if (score > bestLooScore) { bestLooScore = score; bestLooG = g }
                        }
                        looConf[trueG][bestLooG]++
                        if (bestLooG == trueG) looCorrect++
                    }
                }

                val classRecs = mutableListOf<PivotRecord>()
                val gColHeaders = sortedKeys.map { "Pred: ${gVar.formatValue(it, true)}" }
                for (g in 0 until gCount) {
                    val mOrig = linkedMapOf<String, String>()
                    for (pg in 0 until gCount) mOrig[gColHeaders[pg]] = "${origConf[g][pg]}"
                    mOrig["Total"] = "${gSizes[g]}"
                    mOrig["% Correct"] = fmt1(origConf[g][g] * 100.0 / gSizes[g])
                    classRecs.add(PivotRecord(mapOf("Stage" to "Original", "Observed" to gVar.formatValue(sortedKeys[g], true)), mOrig))
                }
                if (leaveOneOutCrossVal) {
                    for (g in 0 until gCount) {
                        val mLoo = linkedMapOf<String, String>()
                        for (pg in 0 until gCount) mLoo[gColHeaders[pg]] = "${looConf[g][pg]}"
                        mLoo["Total"] = "${gSizes[g]}"
                        mLoo["% Correct"] = fmt1(looConf[g][g] * 100.0 / gSizes[g])
                        classRecs.add(PivotRecord(mapOf("Stage" to "Cross-validated", "Observed" to gVar.formatValue(sortedKeys[g], true)), mLoo))
                    }
                }
                val origAcc = origCorrect * 100.0 / n
                val looAcc = looCorrect * 100.0 / n
                val clsNote = buildString {
                    append("${fmt1(origAcc)}% of original grouped cases correctly classified.")
                    if (leaveOneOutCrossVal) append("  ${fmt1(looAcc)}% of cross-validated grouped cases correctly classified.")
                }
                nodes.add(
                    PivotNode(
                        "Classification Results", "Classification Results",
                        listOf("Stage", "Observed"), listOf("Stage", "Observed"), emptyList(),
                        gColHeaders + listOf("Total", "% Correct"), classRecs, look, footnote = clsNote
                    )
                )

                // Save Discriminant Scores / Predicted Group if requested
                if (saveDiscScores || savePredGroup) {
                    var dsOut = dataset
                    val posByOrig = HashMap<Int, Int>(n)
                    allCases.forEachIndexed { pos, dc -> posByOrig[dc.origIdx] = pos }

                    if (saveDiscScores) {
                        val funcsToSave = min(m, 2)
                        for (k in 0 until funcsToSave) {
                            val dName = uniqueVarName(dsOut, "DIS${k + 1}_1")
                            val dDef = VariableDef(name = dName, type = VariableType.NUMERIC, decimals = 4, label = "Discriminant Score Function ${k + 1}", measure = MeasurementLevel.SCALE)
                            val newVars = dsOut.variables + dDef
                            val newCases = CompactRowMap.updateColumnAcrossCases(dsOut.cases, newVars.map { it.name }, dName) { rIdx, _ ->
                                val pos = posByOrig[rIdx]
                                if (pos != null) {
                                    var sc = rawConstants[k]
                                    val x = allCases[pos].x
                                    for (i in 0 until p) sc += rawCoeffs[i * m + k] * x[i]
                                    fmt4(sc)
                                } else ""
                            }
                            dsOut = dsOut.copy(variables = newVars, cases = newCases)
                        }
                    }
                    if (savePredGroup) {
                        val pgName = uniqueVarName(dsOut, "DGR_1")
                        val pgDef = VariableDef(
                            name = pgName,
                            type = gVar.type,
                            decimals = 0,
                            label = "Predicted Group ($groupVarName)",
                            valueLabels = gVar.valueLabels,
                            measure = MeasurementLevel.NOMINAL
                        )
                        val newVars = dsOut.variables + pgDef
                        val newCases = CompactRowMap.updateColumnAcrossCases(dsOut.cases, newVars.map { it.name }, pgName) { rIdx, _ ->
                            val pos = posByOrig[rIdx]
                            if (pos != null) sortedKeys[predGroupIdxOrig[pos]] else ""
                        }
                        dsOut = dsOut.copy(variables = newVars, cases = newCases)
                    }
                    currentDataset = dsOut
                }

                Arrays.fill(invPooled, 0.0)
                fisherW.forEach { Arrays.fill(it, 0.0) }
                Arrays.fill(fisherConst, 0.0)
            }
            Arrays.fill(pooledReg, 0.0); Arrays.fill(wReg, 0.0)
            Arrays.fill(invSqrtW, 0.0); Arrays.fill(tmpM, 0.0); Arrays.fill(symB, 0.0); Arrays.fill(rawCoeffs, 0.0)
        } finally {
            allCases.forEach { Arrays.fill(it.x, 0.0) }
            gMeans.forEach { Arrays.fill(it, 0.0) }
            Arrays.fill(grandMean, 0.0); Arrays.fill(wMat, 0.0); Arrays.fill(bMat, 0.0); Arrays.fill(tMat, 0.0); Arrays.fill(pooledCov, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }

        return ProcedureWithDatasetResult(OutputSection(title = "Discriminant Analysis", nodes = nodes), currentDataset)
    }

    private inline fun <T> Array<T>.anyIndexed(pred: (Int, T) -> Boolean): Boolean {
        for (i in indices) if (pred(i, this[i])) return true
        return false
    }

    private fun uniqueVarName(ds: Dataset, base: String): String {
        if (ds.variables.none { it.name.equals(base, true) }) return base
        var idx = 2
        while (ds.variables.any { it.name.equals("${base.substringBefore("_")}_$idx", true) }) idx++
        return "${base.substringBefore("_")}_$idx"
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

    private fun fmt0(v: Double) = com.example.model.formatCleanDecimal(v, 0)
    private fun fmt1(v: Double) = com.example.model.formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = com.example.model.formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = com.example.model.formatCleanDecimal(v, 3)
    private fun fmt4(v: Double) = com.example.model.formatCleanDecimal(v, 4)
}
