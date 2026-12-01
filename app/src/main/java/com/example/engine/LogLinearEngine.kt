package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.ScatterPoint
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import java.util.Arrays
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class HilogModelBuilding(val label: String, val syntaxKeyword: String) {
    BACKWARD("Use backward elimination", "BACKWARD"),
    ENTER("Enter in single step", "ENTER")
}

enum class HilogDesignScope(val label: String) {
    SATURATED("Saturated (All effects)"),
    CUSTOM_THREE_WAY("Up to 3-way interactions"),
    CUSTOM_TWO_WAY("Up to 2-way interactions"),
    MAIN_EFFECTS("Main effects only")
}

enum class GenLogDistribution(val label: String, val syntaxKeyword: String) {
    POISSON("Poisson", "POISSON"),
    MULTINOMIAL("Multinomial", "MULTINOMIAL")
}

enum class GenLogModelScope(val label: String) {
    SATURATED("Saturated"),
    MAIN_EFFECTS("Main effects only"),
    TWO_WAY("Main effects + 2-way interactions")
}

object LogLinearEngine {

    // =========================================================================
    // 1. ANALYZE > LOGLINEAR > MODEL SELECTION... (HILOGLINEAR, Ch 26)
    // =========================================================================
    fun runHiloglinear(
        dataset: Dataset,
        factorVarNames: List<String>,
        factorBounds: Map<String, Pair<Double?, Double?>> = emptyMap(),
        modelBuilding: HilogModelBuilding = HilogModelBuilding.BACKWARD,
        designScope: HilogDesignScope = HilogDesignScope.SATURATED,
        pRemoval: Double = 0.05,
        maxSteps: Int = 20,
        maxIterations: Int = 20,
        deltaForSaturated: Double = 0.5,
        showFrequencies: Boolean = true,
        showResiduals: Boolean = true,
        showParameters: Boolean = true,
        showAssociationTable: Boolean = true,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanAlpha = pRemoval.coerceIn(0.001, 0.5)
        val factors = factorVarNames.distinct().mapNotNull { dataset.getVariable(it) }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Hierarchical Loglinear Analysis"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val fCount = factors.size
        if (fCount !in 2..5) {
            nodes.add(OutputNode.TextNode(title = "Hierarchical Loglinear Error", body = "Select between 2 and 5 Factor variables."))
            return OutputSection(title = "Hierarchical Loglinear", nodes = nodes)
        }

        val activeRows = dataset.activeCases()
        val levelSets = Array(fCount) { linkedSetOf<String>() }
        val validTuples = ArrayList<List<String>>(activeRows.size)
        var missingCount = 0

        for ((idx, r) in activeRows.withIndex()) {
            EngineCancellation.checkInterrupt(idx)
            var ok = true
            val tuple = ArrayList<String>(fCount)
            for (fi in 0 until fCount) {
                val fv = factors[fi]
                val raw = r[fv.name]
                if (fv.isMissingValue(raw) || raw.isNullOrBlank()) { ok = false; break }
                val clean = raw.trim()
                val bounds = factorBounds[fv.name]
                if (bounds != null && (bounds.first != null || bounds.second != null)) {
                    val num = toLocalizedDoubleOrNull(clean)
                    if (num == null) { ok = false; break }
                    if (bounds.first != null && num < bounds.first!!) { ok = false; break }
                    if (bounds.second != null && num > bounds.second!!) { ok = false; break }
                }
                tuple.add(clean)
            }
            if (ok) {
                for (fi in 0 until fCount) levelSets[fi].add(tuple[fi])
                validTuples.add(tuple)
            } else {
                missingCount++
            }
        }

        val factorLevels = Array(fCount) { fi ->
            if (factors[fi].type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(levelSets[fi])
            else levelSets[fi].sorted()
        }
        val dims = IntArray(fCount) { fi -> factorLevels[fi].size }
        if (dims.any { it < 2 }) {
            nodes.add(OutputNode.TextNode(title = "Hierarchical Loglinear Error", body = "Every factor must have at least 2 valid levels."))
            return OutputSection(title = "Hierarchical Loglinear", nodes = nodes)
        }

        val totalCellsLong = dims.fold(1L) { acc, d -> acc * d }
        if (totalCellsLong > 2048L) {
            nodes.add(OutputNode.TextNode(title = "Loglinear Cell Limit", body = "Contingency table has $totalCellsLong cells (> 2048 cap). Reduce factors or category ranges."))
            return OutputSection(title = "Hierarchical Loglinear", nodes = nodes)
        }
        val totalCells = totalCellsLong.toInt()
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(totalCells, 16, 24.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            nodes.add(OutputNode.TextNode(title = "Loglinear Memory Guard", body = "Insufficient heap (${MemoryResourceGuard.runtimeMemorySummary()}) for $totalCells contingency cells."))
            return OutputSection(title = "Hierarchical Loglinear", nodes = nodes)
        }

        val levelIndexMaps = Array(fCount) { fi ->
            factorLevels[fi].withIndex().associate { it.value to it.index }
        }
        val strides = IntArray(fCount)
        run {
            var s = 1
            for (fi in fCount - 1 downTo 0) {
                strides[fi] = s
                s *= dims[fi]
            }
        }

        fun cellIndexOf(coord: IntArray): Int {
            var idx = 0
            for (fi in 0 until fCount) idx += coord[fi] * strides[fi]
            return idx
        }

        fun coordsOf(cellIdx: Int): IntArray {
            val out = IntArray(fCount)
            var rem = cellIdx
            for (fi in 0 until fCount) {
                out[fi] = rem / strides[fi]
                rem %= strides[fi]
            }
            return out
        }

        val obs = DoubleArray(totalCells)
        val tmpCoord = IntArray(fCount)
        for (tuple in validTuples) {
            for (fi in 0 until fCount) tmpCoord[fi] = levelIndexMaps[fi][tuple[fi]] ?: 0
            obs[cellIndexOf(tmpCoord)] += 1.0
        }
        val validN = obs.sum()

        nodes.add(
            OutputNode.PivotTableNode(
                label = "Data Information",
                title = "Data Information (Hierarchical Loglinear)",
                allDimensions = listOf("Summary"),
                rowDimensions = listOf("Summary"),
                colDimensions = emptyList(),
                metricColumns = listOf("Count"),
                records = listOf(
                    PivotRecord(mapOf("Summary" to "Cases Valid"), mapOf("Count" to "${validTuples.size}")),
                    PivotRecord(mapOf("Summary" to "Cases Missing / Excluded"), mapOf("Count" to "$missingCount")),
                    PivotRecord(mapOf("Summary" to "Number of Cells"), mapOf("Count" to "$totalCells"))
                ),
                tableLookStyle = look
            )
        )

        // Generate all non-empty subsets of {0..fCount-1} representing model terms (bitmasks 1..(1 shl fCount)-1)
        val allMasks = (1 until (1 shl fCount)).toList()
        fun termName(mask: Int): String = (0 until fCount).filter { (mask and (1 shl it)) != 0 }
            .joinToString("*") { factors[it].name }
        fun termOrder(mask: Int): Int = Integer.bitCount(mask)
        fun termDf(mask: Int): Int {
            var df = 1
            for (fi in 0 until fCount) if ((mask and (1 shl fi)) != 0) df *= (dims[fi] - 1)
            return df
        }
        fun generatingClassForOrder(kOrder: Int): Set<Int> {
            return allMasks.filter { termOrder(it) <= kOrder }.toSet()
        }

        // Hierarchical Iterative Proportional Fitting (IPF) for a set of generating term masks
        val allCellCoords = Array(totalCells) { coordsOf(it) }
        fun fitHierarchicalModelIPF(activeTerms: Set<Int>, addDelta: Double = 0.0): DoubleArray {
            // Minimal sufficient generating classes: terms in activeTerms not contained in any higher-order active term
            val minimalGen = activeTerms.filter { m ->
                activeTerms.none { other -> other != m && (other and m) == m }
            }.ifEmpty { listOf(0) } // 0 = equiprobability model (intercept only)

            val obsAdj = DoubleArray(totalCells) { obs[it] + addDelta }
            val nTot = obsAdj.sum()
            val expected = DoubleArray(totalCells) { nTot / totalCells }

            if (minimalGen == listOf(0)) return expected

            val iterMax = maxIterations.coerceIn(5, 80)
            for (iter in 0 until iterMax) {
                EngineCancellation.checkInterrupt(iter)
                var maxRelDiff = 0.0
                for (genMask in minimalGen) {
                    if (genMask == 0) continue
                    // Group cells by coordinates matching genMask
                    val obsMarg = HashMap<Int, Double>()
                    val expMarg = HashMap<Int, Double>()
                    for (c in 0 until totalCells) {
                        var mKey = 0
                        var mult = 1
                        val coords = allCellCoords[c]
                        for (fi in 0 until fCount) {
                            if ((genMask and (1 shl fi)) != 0) {
                                mKey += coords[fi] * mult
                                mult *= dims[fi]
                            }
                        }
                        obsMarg[mKey] = (obsMarg[mKey] ?: 0.0) + obsAdj[c]
                        expMarg[mKey] = (expMarg[mKey] ?: 0.0) + expected[c]
                    }
                    for (c in 0 until totalCells) {
                        var mKey = 0
                        var mult = 1
                        val coords = allCellCoords[c]
                        for (fi in 0 until fCount) {
                            if ((genMask and (1 shl fi)) != 0) {
                                mKey += coords[fi] * mult
                                mult *= dims[fi]
                            }
                        }
                        val eM = expMarg[mKey] ?: 0.0
                        val oM = obsMarg[mKey] ?: 0.0
                        val updated = if (eM > 1e-12) expected[c] * (oM / eM) else 0.0
                        maxRelDiff = max(maxRelDiff, abs(updated - expected[c]))
                        expected[c] = updated
                    }
                }
                if (maxRelDiff < 1e-5) break
            }
            return expected
        }

        fun lrChiSquare(expArr: DoubleArray, delta: Double = 0.0): Double {
            var g2 = 0.0
            for (c in 0 until totalCells) {
                val o = obs[c] + delta
                val e = expArr[c]
                if (o > 0.0 && e > 1e-12) g2 += 2.0 * o * ln(o / e)
            }
            return max(0.0, g2)
        }

        fun pearsonChiSquare(expArr: DoubleArray, delta: Double = 0.0): Double {
            var x2 = 0.0
            for (c in 0 until totalCells) {
                val o = obs[c] + delta
                val e = expArr[c]
                if (e > 1e-12) x2 += (o - e) * (o - e) / e
            }
            return max(0.0, x2)
        }

        fun modelDf(activeTerms: Set<Int>): Int {
            val sumTermDf = activeTerms.sumOf { termDf(it) }
            return (totalCells - 1 - sumTermDf).coerceAtLeast(0)
        }

        // 1) K-Way and Higher-Order Effects & 2) K-Way Effects
        val kHigherRecs = mutableListOf<PivotRecord>()
        val kExactRecs = mutableListOf<PivotRecord>()
        val lrByOrder = DoubleArray(fCount + 1)
        val pearsonByOrder = DoubleArray(fCount + 1)
        val dfByOrder = IntArray(fCount + 1)

        for (kOrder in 1..fCount) {
            val baseModel = generatingClassForOrder(kOrder - 1)
            val expBase = fitHierarchicalModelIPF(baseModel)
            val g2 = lrChiSquare(expBase)
            val p2 = pearsonChiSquare(expBase)
            val df = modelDf(baseModel)
            lrByOrder[kOrder] = g2
            pearsonByOrder[kOrder] = p2
            dfByOrder[kOrder] = df
            val sigG2 = if (df > 0) ProbabilityDistributions.pValueChiSquare(g2, df.toDouble()) else 1.0
            val sigP2 = if (df > 0) ProbabilityDistributions.pValueChiSquare(p2, df.toDouble()) else 1.0
            kHigherRecs.add(
                PivotRecord(
                    mapOf("K" to "$kOrder"),
                    mapOf(
                        "df" to "$df",
                        "LR Chi-Square" to fmt3(g2),
                        "LR Sig." to ProbabilityDistributions.formatSig(sigG2),
                        "Pearson Chi-Square" to fmt3(p2),
                        "Pearson Sig." to ProbabilityDistributions.formatSig(sigP2)
                    )
                )
            )
        }
        for (kOrder in 1..fCount) {
            val nextLr = if (kOrder < fCount) lrByOrder[kOrder + 1] else 0.0
            val nextPr = if (kOrder < fCount) pearsonByOrder[kOrder + 1] else 0.0
            val nextDf = if (kOrder < fCount) dfByOrder[kOrder + 1] else 0
            val diffDf = (dfByOrder[kOrder] - nextDf).coerceAtLeast(1)
            val diffLr = max(0.0, lrByOrder[kOrder] - nextLr)
            val diffPr = max(0.0, pearsonByOrder[kOrder] - nextPr)
            val sigLr = ProbabilityDistributions.pValueChiSquare(diffLr, diffDf.toDouble())
            val sigPr = ProbabilityDistributions.pValueChiSquare(diffPr, diffDf.toDouble())
            kExactRecs.add(
                PivotRecord(
                    mapOf("K" to "$kOrder"),
                    mapOf(
                        "df" to "$diffDf",
                        "LR Chi-Square" to fmt3(diffLr),
                        "LR Sig." to ProbabilityDistributions.formatSig(sigLr),
                        "Pearson Chi-Square" to fmt3(diffPr),
                        "Pearson Sig." to ProbabilityDistributions.formatSig(sigPr)
                    )
                )
            )
        }

        nodes.add(
            OutputNode.PivotTableNode(
                label = "K-Way and Higher-Order Effects",
                title = "K-Way and Higher-Order Effects",
                allDimensions = listOf("K"),
                rowDimensions = listOf("K"),
                colDimensions = emptyList(),
                metricColumns = listOf("df", "LR Chi-Square", "LR Sig.", "Pearson Chi-Square", "Pearson Sig."),
                records = kHigherRecs,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "K-Way Effects",
                title = "K-Way Effects",
                allDimensions = listOf("K"),
                rowDimensions = listOf("K"),
                colDimensions = emptyList(),
                metricColumns = listOf("df", "LR Chi-Square", "LR Sig.", "Pearson Chi-Square", "Pearson Sig."),
                records = kExactRecs,
                tableLookStyle = look
            )
        )

        // 3) Partial Associations (excluding full K-way interaction which has no higher-order background)
        if (showAssociationTable) {
            val partialRecs = mutableListOf<PivotRecord>()
            for (mask in allMasks.sortedBy { termOrder(it) }) {
                val ord = termOrder(mask)
                if (ord == fCount) continue
                val withTerms = generatingClassForOrder(ord)
                val withoutTerms = withTerms - mask
                val expWith = fitHierarchicalModelIPF(withTerms)
                val expWithout = fitHierarchicalModelIPF(withoutTerms)
                val partialChi2 = max(0.0, lrChiSquare(expWithout) - lrChiSquare(expWith))
                val dfT = termDf(mask).coerceAtLeast(1)
                val sigT = ProbabilityDistributions.pValueChiSquare(partialChi2, dfT.toDouble())
                partialRecs.add(
                    PivotRecord(
                        mapOf("Effect" to termName(mask)),
                        mapOf(
                            "df" to "$dfT",
                            "Partial Chi-Square" to fmt3(partialChi2),
                            "Sig." to ProbabilityDistributions.formatSig(sigT)
                        )
                    )
                )
            }
            if (partialRecs.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Partial Associations",
                        title = "Partial Associations",
                        allDimensions = listOf("Effect"),
                        rowDimensions = listOf("Effect"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("df", "Partial Chi-Square", "Sig."),
                        records = partialRecs,
                        tableLookStyle = look
                    )
                )
            }
        }

        // 4) Parameter Estimates for Saturated Model (with delta adjustment if any 0 cell)
        if (showParameters) {
            val hasZero = obs.any { it == 0.0 }
            val effDelta = if (hasZero) deltaForSaturated.coerceAtLeast(0.0) else 0.0
            val logObs = DoubleArray(totalCells) { c -> ln((obs[c] + effDelta).coerceAtLeast(1e-6)) }
            val paramRecs = mutableListOf<PivotRecord>()
            val invCellMean = 1.0 / totalCells
            val zCrit = ProbabilityDistributions.normalInv(1.0 - cleanAlpha / 2.0)

            // Compute effect-coded ANOVA decomposition of log(obs + delta) across each term
            for (mask in allMasks.sortedBy { termOrder(it) }) {
                // Contrast value for the first level of each factor in `mask` (standard effect-coding summary)
                var est = 0.0
                var varEst = 0.0
                for (c in 0 until totalCells) {
                    val coords = allCellCoords[c]
                    var sign = 1.0
                    var weight = 1.0
                    for (fi in 0 until fCount) {
                        if ((mask and (1 shl fi)) != 0) {
                            // Contrast for level 0 vs others: +1/dims[fi] for level 0, -1/dims[fi] scaled by (d-1)
                            val w = if (coords[fi] == 0) (dims[fi] - 1.0) / dims[fi] else -1.0 / dims[fi]
                            weight *= w
                        } else {
                            weight /= dims[fi]
                        }
                    }
                    est += sign * weight * logObs[c]
                    varEst += (weight * weight) / (obs[c] + effDelta).coerceAtLeast(0.5)
                }
                val se = sqrt(varEst.coerceAtLeast(1e-9))
                val zVal = est / se
                val sigP = ProbabilityDistributions.pValueChiSquare(zVal * zVal, 1.0)
                paramRecs.add(
                    PivotRecord(
                        mapOf("Effect" to termName(mask)),
                        mapOf(
                            "Estimate" to fmt3(est),
                            "Std. Error" to fmt3(se),
                            "Z" to fmt3(zVal),
                            "Sig." to ProbabilityDistributions.formatSig(sigP),
                            "95% CI Lower" to fmt3(est - zCrit * se),
                            "95% CI Upper" to fmt3(est + zCrit * se)
                        )
                    )
                )
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Parameter Estimates",
                    title = "Parameter Estimates (First-Level Effect Contrasts)",
                    subtitle = if (hasZero && effDelta > 0.0) "Delta = ${fmt2(effDelta)} added to cells for saturated model." else "Saturated model parameter estimates",
                    allDimensions = listOf("Effect"),
                    rowDimensions = listOf("Effect"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Estimate", "Std. Error", "Z", "Sig.", "95% CI Lower", "95% CI Upper"),
                    records = paramRecs,
                    tableLookStyle = look
                )
            )
        }

        // 5) Initial Generating Class & Optional Backward Elimination
        val initialOrder = when (designScope) {
            HilogDesignScope.MAIN_EFFECTS -> 1
            HilogDesignScope.CUSTOM_TWO_WAY -> min(2, fCount)
            HilogDesignScope.CUSTOM_THREE_WAY -> min(3, fCount)
            HilogDesignScope.SATURATED -> fCount
        }
        val currentTerms = generatingClassForOrder(initialOrder).toMutableSet()
        var currentExp = fitHierarchicalModelIPF(currentTerms)
        var currentG2 = lrChiSquare(currentExp)

        if (modelBuilding == HilogModelBuilding.BACKWARD) {
            val stepRecs = mutableListOf<PivotRecord>()
            val maxSt = maxSteps.coerceIn(1, 30)
            for (step in 1..maxSt) {
                EngineCancellation.checkNow()
                // Minimal generating classes eligible for deletion (not strictly nested inside another active term)
                val deletable = currentTerms.filter { m ->
                    currentTerms.none { other -> other != m && (other and m) == m }
                }
                if (deletable.isEmpty()) break
                var worstMask = -1
                var worstChange = Double.POSITIVE_INFINITY
                var worstDf = 1
                var worstP = -1.0

                for (cand in deletable) {
                    val trial = currentTerms - cand
                    val trialExp = fitHierarchicalModelIPF(trial)
                    val trialG2 = lrChiSquare(trialExp)
                    val chgG2 = max(0.0, trialG2 - currentG2)
                    val dfChg = termDf(cand).coerceAtLeast(1)
                    val pChg = ProbabilityDistributions.pValueChiSquare(chgG2, dfChg.toDouble())
                    if (pChg > cleanAlpha && pChg > worstP) {
                        worstP = pChg
                        worstMask = cand
                        worstChange = chgG2
                        worstDf = dfChg
                    }
                }
                if (worstMask > 0) {
                    currentTerms.remove(worstMask)
                    currentExp = fitHierarchicalModelIPF(currentTerms)
                    currentG2 = lrChiSquare(currentExp)
                    stepRecs.add(
                        PivotRecord(
                            mapOf("Step" to "$step", "Deleted Effect" to termName(worstMask)),
                            mapOf(
                                "Chi-Square Change" to fmt3(worstChange),
                                "df" to "$worstDf",
                                "Sig." to ProbabilityDistributions.formatSig(worstP),
                                "Model L.R. Chi-Square" to fmt3(currentG2)
                            )
                        )
                    )
                } else {
                    break
                }
            }
            if (stepRecs.isNotEmpty()) {
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Backward Elimination Summary",
                        title = "Backward Elimination Step Summary (p removal = ${fmt3(cleanAlpha)})",
                        allDimensions = listOf("Step", "Deleted Effect"),
                        rowDimensions = listOf("Step", "Deleted Effect"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Chi-Square Change", "df", "Sig.", "Model L.R. Chi-Square"),
                        records = stepRecs,
                        tableLookStyle = look
                    )
                )
            }
        }

        // Final Generating Class & Goodness-of-Fit
        val finalGenClass = currentTerms.filter { m ->
            currentTerms.none { other -> other != m && (other and m) == m }
        }.sortedByDescending { termOrder(it) }
        val genClassLabel = if (finalGenClass.isEmpty()) "(Intercept / Equiprobability)"
        else finalGenClass.joinToString(", ") { termName(it) }

        val finalG2 = lrChiSquare(currentExp)
        val finalP2 = pearsonChiSquare(currentExp)
        val finalDf = modelDf(currentTerms)
        val sigFinalG2 = if (finalDf > 0) ProbabilityDistributions.pValueChiSquare(finalG2, finalDf.toDouble()) else 1.0
        val sigFinalP2 = if (finalDf > 0) ProbabilityDistributions.pValueChiSquare(finalP2, finalDf.toDouble()) else 1.0

        nodes.add(
            OutputNode.PivotTableNode(
                label = "Goodness-of-Fit Tests",
                title = "Final Model Goodness-of-Fit Tests",
                subtitle = "Generating Class: $genClassLabel",
                allDimensions = listOf("Test"),
                rowDimensions = listOf("Test"),
                colDimensions = emptyList(),
                metricColumns = listOf("Chi-Square", "df", "Sig."),
                records = listOf(
                    PivotRecord(mapOf("Test" to "Likelihood Ratio"), mapOf("Chi-Square" to fmt3(finalG2), "df" to "$finalDf", "Sig." to ProbabilityDistributions.formatSig(sigFinalG2))),
                    PivotRecord(mapOf("Test" to "Pearson"), mapOf("Chi-Square" to fmt3(finalP2), "df" to "$finalDf", "Sig." to ProbabilityDistributions.formatSig(sigFinalP2)))
                ),
                tableLookStyle = look,
                footnote = "Non-significant Chi-Square (p >= ${fmt3(cleanAlpha)}) indicates the reduced hierarchical model fits the observed table well."
            )
        )

        if (showFrequencies || showResiduals) {
            val cellCap = min(totalCells, 200)
            val cellRecs = (0 until cellCap).map { c ->
                val coords = allCellCoords[c]
                val cellDesc = (0 until fCount).joinToString(" | ") { fi ->
                    "${factors[fi].name}=${factors[fi].formatValue(factorLevels[fi][coords[fi]], true)}"
                }
                val o = obs[c]
                val e = currentExp[c]
                val res = o - e
                val stdRes = if (e > 1e-9) res / sqrt(e) else 0.0
                val metrics = linkedMapOf<String, String>()
                if (showFrequencies) {
                    metrics["Observed Count"] = fmt1(o)
                    metrics["Observed %"] = fmt1(o * 100.0 / validN.coerceAtLeast(1.0)) + "%"
                    metrics["Expected Count"] = fmt2(e)
                    metrics["Expected %"] = fmt1(e * 100.0 / validN.coerceAtLeast(1.0)) + "%"
                }
                if (showResiduals) {
                    metrics["Residual"] = fmt2(res)
                    metrics["Std. Residual"] = fmt3(stdRes)
                }
                PivotRecord(mapOf("Cell" to cellDesc), metrics)
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Observed, Expected Frequencies and Residuals",
                    title = "Observed, Expected Frequencies and Residuals",
                    allDimensions = listOf("Cell"),
                    rowDimensions = listOf("Cell"),
                    colDimensions = emptyList(),
                    metricColumns = cellRecs.first().metrics.keys.toList(),
                    records = cellRecs,
                    tableLookStyle = look
                )
            )
        }

        Arrays.fill(obs, 0.0)
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Hierarchical Loglinear Analysis", nodes = nodes)
    }

    // =========================================================================
    // 2. ANALYZE > LOGLINEAR > GENERAL... & LOGIT... (GENLOG / LOGIT, Ch 27 & 28)
    // =========================================================================
    fun runGeneralOrLogitLoglinear(
        dataset: Dataset,
        isLogitMode: Boolean,
        dependentVarName: String? = null,
        factorVarNames: List<String>,
        covariateVarNames: List<String> = emptyList(),
        distribution: GenLogDistribution = GenLogDistribution.POISSON,
        modelScope: GenLogModelScope = GenLogModelScope.MAIN_EFFECTS,
        confidenceLevel: Double = 0.95,
        showFrequencies: Boolean = true,
        showResiduals: Boolean = true,
        showEstimates: Boolean = true,
        includeNormalQQPlot: Boolean = true,
        includeDetrendedQQPlot: Boolean = false,
        saveResiduals: Boolean = false,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val ciLvl = confidenceLevel.coerceIn(0.5, 0.999)
        val zCrit = ProbabilityDistributions.normalInv(1.0 - (1.0 - ciLvl) / 2.0)
        val titleStr = if (isLogitMode) "Logit Loglinear Analysis" else "General Loglinear Analysis"
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = titleStr))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))

        val depVar = if (isLogitMode) dependentVarName?.let { dataset.getVariable(it) } else null
        val expFactors = factorVarNames.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { it.name != depVar?.name }
        val covVars = covariateVarNames.distinct().mapNotNull { dataset.getVariable(it) }
            .filter { c -> c.name != depVar?.name && expFactors.none { it.name == c.name } }

        val allFactors = if (isLogitMode && depVar != null) listOf(depVar) + expFactors else expFactors
        if ((isLogitMode && (depVar == null || expFactors.isEmpty())) || (!isLogitMode && allFactors.isEmpty())) {
            nodes.add(
                OutputNode.TextNode(
                    title = "$titleStr Error",
                    body = if (isLogitMode) "Select a Dependent Variable and at least 1 Explanatory Factor."
                    else "Select at least 1 Factor Variable."
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = titleStr, nodes = nodes))
        }

        val activeWithIdx = dataset.activeCasesWithIndices()
        val fCount = allFactors.size
        val levelSets = Array(fCount) { linkedSetOf<String>() }
        data class ValidCase(val origIdx: Int, val factorTuple: List<String>, val covs: DoubleArray)
        val validCases = ArrayList<ValidCase>(activeWithIdx.size)

        for ((idxPos, pair) in activeWithIdx.withIndex()) {
            EngineCancellation.checkInterrupt(idxPos)
            val (origIdx, r) = pair
            var ok = true
            val fTuple = ArrayList<String>(fCount)
            for (fi in 0 until fCount) {
                val fv = allFactors[fi]
                val raw = r[fv.name]
                if (fv.isMissingValue(raw) || raw.isNullOrBlank()) { ok = false; break }
                fTuple.add(raw.trim())
            }
            if (!ok) continue
            val covArr = DoubleArray(covVars.size)
            for (ci in covVars.indices) {
                val cv = covVars[ci]
                val rawC = r[cv.name]
                if (cv.isMissingValue(rawC)) { ok = false; break }
                val num = toLocalizedDoubleOrNull(rawC)
                if (num == null) { ok = false; break }
                covArr[ci] = num
            }
            if (!ok) continue
            for (fi in 0 until fCount) levelSets[fi].add(fTuple[fi])
            validCases.add(ValidCase(origIdx, fTuple, covArr))
        }

        val factorLevels = Array(fCount) { fi ->
            if (allFactors[fi].type.isNumericLike) EngineOptimizations.sortedWithNumericKeys(levelSets[fi])
            else levelSets[fi].sorted()
        }
        val dims = IntArray(fCount) { fi -> factorLevels[fi].size }
        if (dims.any { it < 2 }) {
            nodes.add(OutputNode.TextNode(title = "$titleStr Error", body = "All factors must have at least 2 distinct valid levels."))
            return ProcedureWithDatasetResult(OutputSection(title = titleStr, nodes = nodes))
        }

        val totalCellsLong = dims.fold(1L) { acc, d -> acc * d }
        if (totalCellsLong > 1024L) {
            nodes.add(OutputNode.TextNode(title = "Cell Limit", body = "Contingency table has $totalCellsLong cells (> 1024 cap). Reduce factors."))
            return ProcedureWithDatasetResult(OutputSection(title = titleStr, nodes = nodes))
        }
        val cCount = totalCellsLong.toInt()
        val strides = IntArray(fCount)
        run {
            var s = 1
            for (fi in fCount - 1 downTo 0) {
                strides[fi] = s; s *= dims[fi]
            }
        }
        val lvlMaps = Array(fCount) { fi -> factorLevels[fi].withIndex().associate { it.value to it.index } }
        val obs = DoubleArray(cCount)
        val cellCovSum = Array(cCount) { DoubleArray(covVars.size) }
        val caseCellIdx = IntArray(validCases.size)

        for (i in validCases.indices) {
            val vc = validCases[i]
            var cIdx = 0
            for (fi in 0 until fCount) {
                val lvlIdx = lvlMaps[fi][vc.factorTuple[fi]] ?: 0
                cIdx += lvlIdx * strides[fi]
            }
            caseCellIdx[i] = cIdx
            obs[cIdx] += 1.0
            for (ci in covVars.indices) cellCovSum[cIdx][ci] += vc.covs[ci]
        }
        val cellCovMean = Array(cCount) { c ->
            DoubleArray(covVars.size) { ci ->
                if (obs[c] > 0.0) cellCovSum[c][ci] / obs[c] else 0.0
            }
        }

        val cellCoords = Array(cCount) { c ->
            IntArray(fCount).apply {
                var rem = c
                for (fi in 0 until fCount) { this[fi] = rem / strides[fi]; rem %= strides[fi] }
            }
        }

        // Build Design Matrix X (cCount x pParams) using last-level reference coding (matches SPSS GENLOG/LOGIT!)
        val paramLabels = mutableListOf<String>()
        val xCols = mutableListOf<DoubleArray>()

        // Intercept
        paramLabels.add("Constant")
        xCols.add(DoubleArray(cCount) { 1.0 })

        // Covariates
        covVars.forEachIndexed { ci, cv ->
            paramLabels.add(cv.displayHeader(options.outputVarDisplay))
            xCols.add(DoubleArray(cCount) { c -> cellCovMean[c][ci] })
        }

        // For Multinomial / Logit, explanatory cell intercepts preserve explanatory marginal counts automatically!
        // In Logit mode, factor 0 is Dependent; explanatory factors are 1 until fCount.
        // We include all main effects (plus interactions if TWO_WAY / SATURATED).
        val factorColRanges = ArrayList<IntRange>(fCount)
        for (fi in 0 until fCount) {
            val fv = allFactors[fi]
            val start = xCols.size
            for (li in 0 until dims[fi] - 1) {
                val lvlStr = fv.formatValue(factorLevels[fi][li], true)
                paramLabels.add("[${fv.name}=$lvlStr]")
                xCols.add(DoubleArray(cCount) { c -> if (cellCoords[c][fi] == li) 1.0 else 0.0 })
            }
            factorColRanges.add(start until xCols.size)
        }

        if (modelScope == GenLogModelScope.TWO_WAY || modelScope == GenLogModelScope.SATURATED) {
            for (a in 0 until fCount) {
                for (b in a + 1 until fCount) {
                    if (xCols.size >= cCount) break
                    for (ca in factorColRanges[a]) {
                        for (cb in factorColRanges[b]) {
                            if (xCols.size >= cCount) break
                            paramLabels.add("${paramLabels[ca]} * ${paramLabels[cb]}")
                            xCols.add(DoubleArray(cCount) { c -> xCols[ca][c] * xCols[cb][c] })
                        }
                    }
                }
            }
        }
        if (modelScope == GenLogModelScope.SATURATED && fCount >= 3) {
            // Higher-order interactions up to saturated full rank
            fun addInteractions(startFactor: Int, depth: Int, activeCols: List<Int>, activeLabel: String) {
                if (xCols.size >= cCount) return
                if (depth >= 3) {
                    paramLabels.add(activeLabel)
                    xCols.add(DoubleArray(cCount) { c ->
                        var prod = 1.0
                        for (colIdx in activeCols) prod *= xCols[colIdx][c]
                        prod
                    })
                }
                for (nf in startFactor until fCount) {
                    for (nc in factorColRanges[nf]) {
                        addInteractions(nf + 1, depth + 1, activeCols + nc, "$activeLabel * ${paramLabels[nc]}")
                    }
                }
            }
            for (a in 0 until fCount) {
                for (ca in factorColRanges[a]) {
                    addInteractions(a + 1, 1, listOf(ca), paramLabels[ca])
                }
            }
        }

        val p = xCols.size
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(cCount, p, 24.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            nodes.add(OutputNode.TextNode(title = "Memory Guard", body = "Design matrix ($cCount cells x $p params) exceeds safe memory."))
            return ProcedureWithDatasetResult(OutputSection(title = titleStr, nodes = nodes))
        }

        // Fisher Scoring IRLS for Poisson Log-Linear Model: mu_c = exp(X_c * beta)
        val beta = DoubleArray(p)
        val avgCount = (obs.sum() / cCount).coerceAtLeast(0.5)
        beta[0] = ln(avgCount)
        val mu = DoubleArray(cCount)
        val xtwx = DoubleArray(p * p)
        val xtwz = DoubleArray(p)
        var resultDataset: Dataset? = null

        try {
            for (iter in 0 until 35) {
                EngineCancellation.checkNow()
                Arrays.fill(xtwx, 0.0)
                Arrays.fill(xtwz, 0.0)
                for (c in 0 until cCount) {
                    var eta = 0.0
                    for (j in 0 until p) eta += xCols[j][c] * beta[j]
                    val m = exp(eta.coerceIn(-20.0, 20.0))
                    mu[c] = m
                    val adjObs = if (modelScope == GenLogModelScope.SATURATED && obs[c] == 0.0) 0.5 else obs[c]
                    val rhsScore = adjObs - m
                    for (a in 0 until p) {
                        val xa = xCols[a][c]
                        if (xa == 0.0) continue
                        xtwz[a] += xa * rhsScore
                        for (b in a until p) {
                            val xb = xCols[b][c]
                            if (xb != 0.0) xtwx[a * p + b] += m * xa * xb
                        }
                    }
                }
                for (a in 0 until p) {
                    for (b in 0 until a) xtwx[a * p + b] = xtwx[b * p + a]
                    xtwx[a * p + a] += 1e-6
                }
                val delta = ProbabilityDistributions.solveLinearSystem(xtwx, xtwz, p) ?: break
                var maxD = 0.0
                for (j in 0 until p) {
                    val step = delta[j].coerceIn(-3.0, 3.0)
                    beta[j] += step
                    maxD = max(maxD, abs(step))
                }
                Arrays.fill(delta, 0.0)
                if (maxD < 1e-6) break
            }

            // Final expected counts mu[c] and Fisher Information inverse covMat
            Arrays.fill(xtwx, 0.0)
            for (c in 0 until cCount) {
                var eta = 0.0
                for (j in 0 until p) eta += xCols[j][c] * beta[j]
                val m = exp(eta.coerceIn(-20.0, 20.0))
                mu[c] = m
                for (a in 0 until p) {
                    val xa = xCols[a][c]
                    if (xa == 0.0) continue
                    for (b in a until p) {
                        val xb = xCols[b][c]
                        if (xb != 0.0) xtwx[a * p + b] += m * xa * xb
                    }
                }
            }
            for (a in 0 until p) {
                for (b in 0 until a) xtwx[a * p + b] = xtwx[b * p + a]
                xtwx[a * p + a] += 1e-6
            }
            val covMat = ProbabilityDistributions.invertMatrix(xtwx, p)

            // If Multinomial or Logit: rescale mu across total (or explanatory cell margins)
            if (isLogitMode && fCount >= 2) {
                val depStride = strides[0]
                val expCellCount = cCount / dims[0]
                for (ec in 0 until expCellCount) {
                    var sumObsM = 0.0; var sumMuM = 0.0
                    for (dl in 0 until dims[0]) {
                        val c = dl * depStride + ec
                        sumObsM += obs[c]; sumMuM += mu[c]
                    }
                    if (sumMuM > 1e-12) {
                        val scale = sumObsM / sumMuM
                        for (dl in 0 until dims[0]) mu[dl * depStride + ec] *= scale
                    }
                }
            } else if (distribution == GenLogDistribution.MULTINOMIAL) {
                val sumO = obs.sum(); val sumM = mu.sum()
                if (sumM > 1e-12) {
                    val scale = sumO / sumM
                    for (c in 0 until cCount) mu[c] *= scale
                }
            }

            // Compute Hat diagonal h_cc for exact Adjusted Residuals r_adj = (O - E) / sqrt(E * (1 - h_cc))
            val hatDiag = DoubleArray(cCount)
            if (covMat != null) {
                for (c in 0 until cCount) {
                    var qForm = 0.0
                    for (a in 0 until p) {
                        val xa = xCols[a][c]
                        if (xa == 0.0) continue
                        for (b in 0 until p) {
                            val xb = xCols[b][c]
                            if (xb != 0.0) qForm += xa * covMat[a * p + b] * xb
                        }
                    }
                    hatDiag[c] = (mu[c] * qForm).coerceIn(0.0, 0.999)
                }
            }

            // Residuals & Goodness-of-Fit
            var lrG2 = 0.0
            var pearsonX2 = 0.0
            val resArr = DoubleArray(cCount)
            val stdResArr = DoubleArray(cCount)
            val adjResArr = DoubleArray(cCount)
            val devResArr = DoubleArray(cCount)
            val nTot = obs.sum().coerceAtLeast(1.0)

            for (c in 0 until cCount) {
                val o = obs[c]
                val e = mu[c].coerceAtLeast(1e-9)
                val diff = o - e
                resArr[c] = diff
                stdResArr[c] = diff / sqrt(e)
                adjResArr[c] = diff / sqrt((e * (1.0 - hatDiag[c])).coerceAtLeast(1e-9))
                val devSq = if (o > 0.0) 2.0 * (o * ln(o / e) - (o - e)) else 2.0 * e
                devResArr[c] = (if (diff >= 0.0) 1.0 else -1.0) * sqrt(max(0.0, devSq))
                if (o > 0.0) lrG2 += 2.0 * o * ln(o / e)
                pearsonX2 += (diff * diff) / e
            }
            lrG2 = max(0.0, lrG2)
            val dfGof = (cCount - p).coerceAtLeast(0)
            val sigG2 = if (dfGof > 0) ProbabilityDistributions.pValueChiSquare(lrG2, dfGof.toDouble()) else 1.0
            val sigP2 = if (dfGof > 0) ProbabilityDistributions.pValueChiSquare(pearsonX2, dfGof.toDouble()) else 1.0

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Model Information",
                    title = "Model Information ($titleStr)",
                    allDimensions = listOf("Property"),
                    rowDimensions = listOf("Property"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value"),
                    records = listOf(
                        PivotRecord(mapOf("Property" to "Valid Cases"), mapOf("Value" to "${validCases.size}")),
                        PivotRecord(mapOf("Property" to "Distribution"), mapOf("Value" to if (isLogitMode) "Multinomial (Logit)" else distribution.label)),
                        PivotRecord(mapOf("Property" to "Design Scope"), mapOf("Value" to modelScope.label)),
                        PivotRecord(mapOf("Property" to "Contingency Cells"), mapOf("Value" to "$cCount")),
                        PivotRecord(mapOf("Property" to "Fitted Parameters"), mapOf("Value" to "$p"))
                    ),
                    tableLookStyle = look
                )
            )

            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Goodness-of-Fit Tests",
                    title = "Goodness-of-Fit Tests",
                    allDimensions = listOf("Test"),
                    rowDimensions = listOf("Test"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value", "df", "Sig."),
                    records = listOf(
                        PivotRecord(mapOf("Test" to "Likelihood Ratio"), mapOf("Value" to fmt3(lrG2), "df" to "$dfGof", "Sig." to ProbabilityDistributions.formatSig(sigG2))),
                        PivotRecord(mapOf("Test" to "Pearson Chi-Square"), mapOf("Value" to fmt3(pearsonX2), "df" to "$dfGof", "Sig." to ProbabilityDistributions.formatSig(sigP2)))
                    ),
                    tableLookStyle = look
                )
            )

            if (showFrequencies || showResiduals) {
                val cap = min(cCount, 200)
                val cellRecs = (0 until cap).map { c ->
                    val coords = cellCoords[c]
                    val cellLbl = (0 until fCount).joinToString(" | ") { fi ->
                        "${allFactors[fi].name}=${allFactors[fi].formatValue(factorLevels[fi][coords[fi]], true)}"
                    }
                    val met = linkedMapOf<String, String>()
                    if (showFrequencies) {
                        met["Observed Count"] = fmt1(obs[c])
                        met["Observed %"] = fmt1(obs[c] * 100.0 / nTot) + "%"
                        met["Expected Count"] = fmt2(mu[c])
                        met["Expected %"] = fmt1(mu[c] * 100.0 / nTot) + "%"
                    }
                    if (showResiduals) {
                        met["Residual"] = fmt2(resArr[c])
                        met["Std. Residual"] = fmt3(stdResArr[c])
                        met["Adjusted Residual"] = fmt3(adjResArr[c])
                        met["Deviance"] = fmt3(devResArr[c])
                    }
                    PivotRecord(mapOf("Cell" to cellLbl), met)
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Cell Counts and Residuals",
                        title = "Cell Counts and Residuals",
                        allDimensions = listOf("Cell"),
                        rowDimensions = listOf("Cell"),
                        colDimensions = emptyList(),
                        metricColumns = cellRecs.first().metrics.keys.toList(),
                        records = cellRecs,
                        tableLookStyle = look
                    )
                )
            }

            if (showEstimates && covMat != null) {
                val ciPct = (ciLvl * 100.0).toInt()
                val paramRecs = (0 until p).map { j ->
                    val se = sqrt(covMat[j * p + j].coerceAtLeast(0.0))
                    val zVal = if (se > 1e-12) beta[j] / se else 0.0
                    val sigP = ProbabilityDistributions.pValueChiSquare(zVal * zVal, 1.0)
                    PivotRecord(
                        mapOf("Parameter" to paramLabels[j]),
                        mapOf(
                            "Estimate" to fmt3(beta[j]),
                            "Std. Error" to fmt3(se),
                            "Z" to fmt3(zVal),
                            "Sig." to ProbabilityDistributions.formatSig(sigP),
                            "$ciPct% CI Lower" to fmt3(beta[j] - zCrit * se),
                            "$ciPct% CI Upper" to fmt3(beta[j] + zCrit * se)
                        )
                    )
                }
                nodes.add(
                    OutputNode.PivotTableNode(
                        label = "Parameter Estimates",
                        title = "Parameter Estimates (Reference-Coded Last Category = 0)",
                        allDimensions = listOf("Parameter"),
                        rowDimensions = listOf("Parameter"),
                        colDimensions = emptyList(),
                        metricColumns = listOf("Estimate", "Std. Error", "Z", "Sig.", "$ciPct% CI Lower", "$ciPct% CI Upper"),
                        records = paramRecs,
                        tableLookStyle = look
                    )
                )
            }

            // Ch 28 Plots: Normal Q-Q & Detrended Normal Q-Q of Adjusted Residuals
            if ((includeNormalQQPlot || includeDetrendedQQPlot) && cCount >= 3) {
                val sortedAdj = adjResArr.copyOf()
                Arrays.sort(sortedAdj)
                val qqPts = ArrayList<ScatterPoint>(cCount)
                val detPts = ArrayList<ScatterPoint>(cCount)
                for (i in 0 until cCount) {
                    val pProb = (i + 0.5) / cCount
                    val expNorm = ProbabilityDistributions.normalInv(pProb)
                    qqPts.add(ScatterPoint(x = sortedAdj[i], y = expNorm, group = "Adjusted Residual"))
                    detPts.add(ScatterPoint(x = sortedAdj[i], y = sortedAdj[i] - expNorm, group = "Detrended"))
                }
                if (includeNormalQQPlot) {
                    nodes.add(
                        OutputNode.ChartNode(
                            label = "Normal Q-Q Plot of Adjusted Residuals",
                            chartSpec = ChartSpec(
                                chartType = ChartType.QQ_PLOT,
                                title = "Normal Q-Q Plot of Adjusted Residuals",
                                xAxisLabel = "Observed Value",
                                yAxisLabel = "Expected Normal",
                                scatterPoints = qqPts,
                                referenceLine = true,
                                sampleCount = cCount
                            )
                        )
                    )
                }
                if (includeDetrendedQQPlot) {
                    nodes.add(
                        OutputNode.ChartNode(
                            label = "Detrended Normal Q-Q Plot of Adjusted Residuals",
                            chartSpec = ChartSpec(
                                chartType = ChartType.SCATTER,
                                title = "Detrended Normal Q-Q Plot of Adjusted Residuals",
                                xAxisLabel = "Observed Value",
                                yAxisLabel = "Dev from Normal",
                                scatterPoints = detPts,
                                sampleCount = cCount
                            )
                        )
                    )
                }
            }

            if (saveResiduals && validCases.isNotEmpty()) {
                var dsOut = dataset
                val casePosByOrig = HashMap<Int, Int>(validCases.size * 2)
                validCases.forEachIndexed { pos, vc -> casePosByOrig[vc.origIdx] = pos }

                fun saveCellColumn(baseName: String, labelText: String, arr: DoubleArray) {
                    val vName = uniqueVarName(dsOut, baseName)
                    val vDef = VariableDef(name = vName, type = VariableType.NUMERIC, decimals = 4, label = labelText, measure = MeasurementLevel.SCALE)
                    val nextVars = dsOut.variables + vDef
                    val nextCases = CompactRowMap.updateColumnAcrossCases(dsOut.cases, nextVars.map { it.name }, vName) { rIdx, _ ->
                        val pos = casePosByOrig[rIdx]
                        if (pos != null) fmt4(arr[caseCellIdx[pos]]) else ""
                    }
                    dsOut = dsOut.copy(variables = nextVars, cases = nextCases)
                }
                saveCellColumn("RES_1", "Raw Residual ($titleStr)", resArr)
                saveCellColumn("ZRE_1", "Standardized Residual ($titleStr)", stdResArr)
                saveCellColumn("ADJ_1", "Adjusted Residual ($titleStr)", adjResArr)
                saveCellColumn("DEV_1", "Deviance Residual ($titleStr)", devResArr)
                resultDataset = dsOut
            }

            if (covMat != null) Arrays.fill(covMat, 0.0)
        } finally {
            Arrays.fill(beta, 0.0); Arrays.fill(mu, 0.0)
            Arrays.fill(xtwx, 0.0); Arrays.fill(xtwz, 0.0); Arrays.fill(obs, 0.0)
            MemoryResourceGuard.releaseAfterProcedure()
        }
        return ProcedureWithDatasetResult(OutputSection(title = titleStr, nodes = nodes), resultDataset)
    }

    private fun uniqueVarName(ds: Dataset, base: String): String {
        if (ds.variables.none { it.name.equals(base, true) }) return base
        var idx = 2
        while (ds.variables.any { it.name.equals("${base.substringBefore("_")}_$idx", true) }) idx++
        return "${base.substringBefore("_")}_$idx"
    }

    private fun fmt1(v: Double) = formatCleanDecimal(v, 1)
    private fun fmt2(v: Double) = formatCleanDecimal(v, 2)
    private fun fmt3(v: Double) = formatCleanDecimal(v, 3)
    private fun fmt4(v: Double) = formatCleanDecimal(v, 4)
}
