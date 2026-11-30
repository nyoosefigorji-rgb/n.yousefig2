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
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import java.util.Arrays
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

object SpssRandomState {
    @Volatile
    var useFixedSeed: Boolean = false

    @Volatile
    var seed: Long = 2000000L

    fun createRandom(): Random {
        return if (useFixedSeed) Random(seed) else Random(System.currentTimeMillis() xor System.nanoTime())
    }
}

enum class RandomDistributionType(
    val labelEn: String,
    val labelFa: String,
    val p1LabelEn: String,
    val p1LabelFa: String,
    val p2LabelEn: String?,
    val p2LabelFa: String?,
    val defaultP1: String,
    val defaultP2: String,
    val isIntegerOutput: Boolean
) {
    UNIFORM(
        labelEn = "Uniform (Min, Max)",
        labelFa = "یکنواخت (حداقل تا حداکثر)",
        p1LabelEn = "Minimum",
        p1LabelFa = "حداقل",
        p2LabelEn = "Maximum",
        p2LabelFa = "حداکثر",
        defaultP1 = "0",
        defaultP2 = "1",
        isIntegerOutput = false
    ),
    NORMAL(
        labelEn = "Normal (Mean, Std. Dev.)",
        labelFa = "نرمال (میانگین، انحراف معیار)",
        p1LabelEn = "Mean (μ)",
        p1LabelFa = "میانگین (μ)",
        p2LabelEn = "Std. Dev. (σ > 0)",
        p2LabelFa = "انحراف معیار (σ > 0)",
        defaultP1 = "0",
        defaultP2 = "1",
        isIntegerOutput = false
    ),
    DISCRETE_INTEGER(
        labelEn = "Random Integer (Min, Max)",
        labelFa = "عدد صحیح تصادفی (حداقل تا حداکثر)",
        p1LabelEn = "Min Integer",
        p1LabelFa = "حداقل صحیح",
        p2LabelEn = "Max Integer",
        p2LabelFa = "حداکثر صحیح",
        defaultP1 = "1",
        defaultP2 = "100",
        isIntegerOutput = true
    ),
    BINOMIAL(
        labelEn = "Binomial (Trials n, Prob p)",
        labelFa = "دوجمله‌ای (تعداد آزمایش n، احتمال p)",
        p1LabelEn = "Trials (n >= 1)",
        p1LabelFa = "تعداد آزمایش (n >= 1)",
        p2LabelEn = "Probability (0..1)",
        p2LabelFa = "احتمال موفقیت (۰ تا ۱)",
        defaultP1 = "10",
        defaultP2 = "0.5",
        isIntegerOutput = true
    ),
    POISSON(
        labelEn = "Poisson (Mean λ)",
        labelFa = "پواسون (میانگین λ)",
        p1LabelEn = "Lambda (λ > 0)",
        p1LabelFa = "نرخ میانگین (λ > 0)",
        p2LabelEn = null,
        p2LabelFa = null,
        defaultP1 = "4",
        defaultP2 = "0",
        isIntegerOutput = true
    )
}

enum class AggregateFunc(val label: String, val suffix: String) {
    MEAN("Mean", "mean"),
    MEDIAN("Median", "median"),
    SUM("Sum", "sum"),
    SD("Std. Deviation", "sd"),
    MIN("Minimum", "min"),
    MAX("Maximum", "max"),
    N("Number of Cases (N)", "n")
}

enum class RestructureMode(val label: String) {
    WIDE_TO_LONG("Restructure selected variables into cases (Wide -> Long)"),
    LONG_TO_WIDE("Restructure selected cases into variables (Long -> Wide)")
}

enum class RankTieMode(val label: String) {
    MEAN("Mean"),
    LOW("Low"),
    HIGH("High"),
    SEQUENTIAL("Sequential ranks to unique values")
}

enum class RankFunctionType(val label: String, val prefix: String) {
    RANK("Rank", "R"),
    FRACTIONAL_PERCENT("Fractional rank as %", "P"),
    NORMAL_BLOM("Normal scores (Blom)", "N")
}

object ExtendedDataTransformEngine {

    /** Data > Aggregate... */
    fun runAggregate(
        dataset: Dataset,
        breakVars: List<String>,
        summaryVars: List<String>,
        functions: Set<AggregateFunc>,
        replaceActiveDataset: Boolean,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val activeIdx = dataset.getActiveIndices()
        val resolvedBreaks = breakVars.mapNotNull { dataset.getVariable(it) }
        val resolvedSummaries = summaryVars.mapNotNull { dataset.getVariable(it) }
        val funcs = functions.ifEmpty { setOf(AggregateFunc.MEAN, AggregateFunc.N) }.toList()

        val numCols = HashMap<String, DoubleArray>(resolvedSummaries.size)
        for (sv in resolvedSummaries) {
            numCols[sv.name] = dataset.getNumericColumn(sv.name)
        }

        // Group active case indices by break key
        val groups = LinkedHashMap<String, PrimitiveIntBuffer>()
        val groupBreakValues = LinkedHashMap<String, Array<String>>()

        for (k in activeIdx.indices) {
            EngineCancellation.checkInterrupt(k)
            val rIdx = activeIdx[k]
            val row = dataset.cases[rIdx]
            val keyParts = Array(resolvedBreaks.size) { bIdx ->
                row[resolvedBreaks[bIdx].name]?.trim().orEmpty()
            }
            val key = if (resolvedBreaks.isEmpty()) "__ALL__" else keyParts.joinToString("\u0001")
            val buf = groups.getOrPut(key) {
                groupBreakValues[key] = keyParts
                PrimitiveIntBuffer(16)
            }
            buf.add(rIdx)
        }

        val metricColumns = mutableListOf<String>()
        val targetDefs = mutableListOf<VariableDef>()
        for (bv in resolvedBreaks) {
            targetDefs.add(bv.copy(valueLabels = bv.valueLabels))
        }
        val summarySpecs = mutableListOf<Triple<VariableDef, AggregateFunc, String>>()
        val existingVarNames = mutableListOf<VariableDef>()
        existingVarNames.addAll(targetDefs)

        for (sv in resolvedSummaries) {
            for (fn in funcs) {
                val baseName = "${sv.name}_${fn.suffix}"
                val colName = uniqueVarName(baseName, existingVarNames)
                val vDef = VariableDef(
                    name = colName,
                    type = VariableType.NUMERIC,
                    width = 10,
                    decimals = if (fn == AggregateFunc.N) 0 else 2,
                    label = "${fn.label} of ${sv.name}",
                    measure = MeasurementLevel.SCALE
                )
                existingVarNames.add(vDef)
                targetDefs.add(vDef)
                summarySpecs.add(Triple(sv, fn, colName))
                metricColumns.add(colName)
            }
        }

        val aggColNames = targetDefs.map { it.name }
        val colIndex = CompactRowMap.buildIndex(aggColNames)
        val aggCases = ArrayList<Map<String, String>>(groups.size)
        val pivotRecords = ArrayList<PivotRecord>(groups.size)
        val rowDims = if (resolvedBreaks.isEmpty()) listOf("Group") else resolvedBreaks.map { it.name }

        var gCounter = 0
        for ((key, rowBuf) in groups) {
            EngineCancellation.checkInterrupt(gCounter++)
            val rowIds = rowBuf.toIntArray()
            val breakVals = groupBreakValues[key] ?: emptyArray()
            val rowArr = Array(aggColNames.size) { "" }
            val dimMap = LinkedHashMap<String, String>()
            if (resolvedBreaks.isEmpty()) {
                dimMap["Group"] = "All Cases"
            } else {
                for (bIdx in resolvedBreaks.indices) {
                    val bv = resolvedBreaks[bIdx]
                    val rawVal = breakVals[bIdx]
                    rowArr[bIdx] = rawVal
                    dimMap[bv.name] = bv.formatValue(rawVal, showValueLabels = true)
                }
            }

            val metricMap = LinkedHashMap<String, String>()
            val numMetrics = LinkedHashMap<String, Double>()
            for ((specIdx, spec) in summarySpecs.withIndex()) {
                val (sv, fn, colName) = spec
                val colData = numCols[sv.name]!!
                val validBuf = PrimitiveDoubleBuffer(rowIds.size.coerceAtLeast(8))
                for (rIdx in rowIds) {
                    val v = colData[rIdx]
                    if (!v.isNaN()) validBuf.add(v)
                }
                val valid = validBuf.toDoubleArray()
                val statVal = computeAggStat(valid, fn)
                val formatted = if (statVal.isNaN()) {
                    ""
                } else if (fn == AggregateFunc.N) {
                    statVal.toLong().toString()
                } else {
                    String.format(Locale.US, "%.3f", statVal)
                }
                rowArr[resolvedBreaks.size + specIdx] = formatted
                metricMap[colName] = formatted.ifEmpty { "." }
                if (!statVal.isNaN()) numMetrics[colName] = statVal
            }

            aggCases.add(CompactRowMap(colIndex, rowArr))
            pivotRecords.add(PivotRecord(dimMap, metricMap, numMetrics))
        }

        val updatedDs = if (replaceActiveDataset) {
            Dataset(
                id = UUID.randomUUID().toString(),
                name = "${dataset.name}_aggregated",
                fileName = "${dataset.fileName.substringBeforeLast('.')}_agg.sav",
                description = "Aggregated dataset from ${dataset.fileName}",
                variables = targetDefs,
                cases = aggCases,
                activeFilterFlags = CompactFilterFlags.allTrue(aggCases.size)
            )
        } else null

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Aggregate Data"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Aggregated Summary (${groups.size} groups)",
                title = "Aggregated Summary",
                subtitle = if (replaceActiveDataset) "Active dataset replaced with ${aggCases.size} aggregated cases" else "Summary preview (${aggCases.size} groups)",
                allDimensions = rowDims,
                rowDimensions = rowDims,
                colDimensions = emptyList(),
                metricColumns = metricColumns,
                records = pivotRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(OutputSection(title = "Aggregate Data", nodes = nodes), updatedDs)
    }

    private fun computeAggStat(vals: DoubleArray, fn: AggregateFunc): Double {
        if (fn == AggregateFunc.N) return vals.size.toDouble()
        if (vals.isEmpty()) return Double.NaN
        return when (fn) {
            AggregateFunc.MEAN -> vals.sum() / vals.size
            AggregateFunc.SUM -> vals.sum()
            AggregateFunc.MIN -> {
                var m = vals[0]
                for (i in 1 until vals.size) if (vals[i] < m) m = vals[i]
                m
            }
            AggregateFunc.MAX -> {
                var m = vals[0]
                for (i in 1 until vals.size) if (vals[i] > m) m = vals[i]
                m
            }
            AggregateFunc.MEDIAN -> {
                val sorted = vals.copyOf()
                Arrays.sort(sorted)
                val mid = sorted.size / 2
                if (sorted.size % 2 == 1) sorted[mid] else 0.5 * (sorted[mid - 1] + sorted[mid])
            }
            AggregateFunc.SD -> {
                if (vals.size < 2) return Double.NaN
                val mean = vals.sum() / vals.size
                var ssq = 0.0
                for (v in vals) {
                    val d = v - mean
                    ssq += d * d
                }
                sqrt(ssq / (vals.size - 1))
            }
            AggregateFunc.N -> vals.size.toDouble()
        }
    }

    /** Data > Restructure... */
    fun runRestructure(
        dataset: Dataset,
        mode: RestructureMode,
        idVarName: String?,
        wideVars: List<String>,
        longIndexVarName: String,
        longValueVarName: String,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val activeIdx = dataset.getActiveIndices()

        val restructuredDs = when (mode) {
            RestructureMode.WIDE_TO_LONG -> {
                val targets = wideVars.mapNotNull { dataset.getVariable(it) }
                require(targets.isNotEmpty()) { "Select at least one variable to restructure." }
                val targetSet = targets.map { it.name }.toSet()
                val carryVars = dataset.variables.filter { it.name !in targetSet }
                val estRows = activeIdx.size.toLong() * targets.size.toLong()
                val estCols = carryVars.size + 2
                val estBytes = MemoryResourceGuard.estimateOperationMemoryBytes(
                    rows = estRows.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    cols = estCols,
                    bytesPerCell = 28.0
                )
                require(MemoryResourceGuard.canSafelyAllocate(estBytes) && estRows <= 250_000L) {
                    "Restructured dataset ($estRows rows) exceeds safe memory budget on this device."
                }

                val idxVar = uniqueVarName(longIndexVarName.ifBlank { "Index1" }, carryVars)
                val valVar = uniqueVarName(longValueVarName.ifBlank { "Value" }, carryVars + VariableDef(idxVar))
                val idxDef = VariableDef(idxVar, VariableType.STRING, 24, 0, "Restructured Variable Index", measure = MeasurementLevel.NOMINAL)
                val allNumeric = targets.all { it.type.isNumericLike }
                val valDef = VariableDef(
                    name = valVar,
                    type = if (allNumeric) VariableType.NUMERIC else VariableType.STRING,
                    width = if (allNumeric) 10 else 24,
                    decimals = if (allNumeric) 2 else 0,
                    label = "Restructured Value",
                    measure = if (allNumeric) MeasurementLevel.SCALE else MeasurementLevel.NOMINAL
                )
                val newVars = carryVars + idxDef + valDef
                val newVarNames = newVars.map { it.name }
                val colIndex = CompactRowMap.buildIndex(newVarNames)
                val newCases = ArrayList<Map<String, String>>(estRows.toInt())

                for (k in activeIdx.indices) {
                    EngineCancellation.checkInterrupt(k)
                    val row = dataset.cases[activeIdx[k]]
                    for (tv in targets) {
                        val vals = Array(newVarNames.size) { cIdx ->
                            when {
                                cIdx < carryVars.size -> row[carryVars[cIdx].name].orEmpty()
                                cIdx == carryVars.size -> tv.name
                                else -> row[tv.name].orEmpty()
                            }
                        }
                        newCases.add(CompactRowMap(colIndex, vals))
                    }
                }
                Dataset(
                    id = UUID.randomUUID().toString(),
                    name = "${dataset.name}_long",
                    fileName = "${dataset.fileName.substringBeforeLast('.')}_long.sav",
                    description = "Restructured (Wide to Long) from ${dataset.fileName}",
                    variables = newVars,
                    cases = newCases,
                    activeFilterFlags = CompactFilterFlags.allTrue(newCases.size)
                )
            }

            RestructureMode.LONG_TO_WIDE -> {
                val idV = idVarName?.let { dataset.getVariable(it) }
                    ?: error("Identifier variable is required for Cases-to-Variables restructure.")
                val idxV = dataset.getVariable(longIndexVarName)
                    ?: error("Index variable is required for Cases-to-Variables restructure.")
                val valV = dataset.getVariable(longValueVarName)
                    ?: error("Value variable is required for Cases-to-Variables restructure.")

                val distinctIdx = LinkedHashSet<String>()
                val grouped = LinkedHashMap<String, MutableMap<String, String>>()
                for (k in activeIdx.indices) {
                    EngineCancellation.checkInterrupt(k)
                    val row = dataset.cases[activeIdx[k]]
                    val idKey = row[idV.name]?.trim().orEmpty()
                    val idxKey = row[idxV.name]?.trim().orEmpty().ifBlank { "blank" }
                    if (distinctIdx.size < 120) distinctIdx.add(idxKey)
                    if (idxKey in distinctIdx) {
                        val map = grouped.getOrPut(idKey) { LinkedHashMap() }
                        map[idxKey] = row[valV.name].orEmpty()
                    }
                }

                val newVars = mutableListOf(idV)
                val idxToCol = LinkedHashMap<String, String>()
                for (ik in distinctIdx) {
                    val sanitized = "${valV.name}_${ik.replace(Regex("[^A-Za-z0-9_]"), "_")}".take(48)
                    val unique = uniqueVarName(sanitized, newVars)
                    idxToCol[ik] = unique
                    newVars.add(valV.copy(name = unique, label = "${valV.name} [$ik]"))
                }

                val colNames = newVars.map { it.name }
                val colIndex = CompactRowMap.buildIndex(colNames)
                val newCases = ArrayList<Map<String, String>>(grouped.size)
                val idxList = distinctIdx.toList()
                var gIdx = 0
                for ((idKey, map) in grouped) {
                    EngineCancellation.checkInterrupt(gIdx++)
                    val vals = Array(colNames.size) { c ->
                        if (c == 0) idKey else map[idxList[c - 1]].orEmpty()
                    }
                    newCases.add(CompactRowMap(colIndex, vals))
                }
                Dataset(
                    id = UUID.randomUUID().toString(),
                    name = "${dataset.name}_wide",
                    fileName = "${dataset.fileName.substringBeforeLast('.')}_wide.sav",
                    description = "Restructured (Long to Wide) from ${dataset.fileName}",
                    variables = newVars,
                    cases = newCases,
                    activeFilterFlags = CompactFilterFlags.allTrue(newCases.size)
                )
            }
        }

        val summaryRecords = listOf(
            PivotRecord(
                mapOf("Metric" to "Restructure Mode"),
                mapOf("Value" to mode.label)
            ),
            PivotRecord(
                mapOf("Metric" to "Input Active Cases / Vars"),
                mapOf("Value" to "${activeIdx.size} cases / ${dataset.variables.size} variables")
            ),
            PivotRecord(
                mapOf("Metric" to "Result Cases / Vars"),
                mapOf("Value" to "${restructuredDs.cases.size} cases / ${restructuredDs.variables.size} variables")
            )
        )

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Restructure Data"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Restructure Summary",
                title = "Restructure Summary",
                allDimensions = listOf("Metric"),
                rowDimensions = listOf("Metric"),
                colDimensions = emptyList(),
                metricColumns = listOf("Value"),
                records = summaryRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(OutputSection(title = "Restructure Data", nodes = nodes), restructuredDs)
    }

    /** Data > Validate Data... */
    fun runValidateData(
        dataset: Dataset,
        varNames: List<String>,
        idVarName: String?,
        outlierZCutoff: Double = 3.5,
        options: AppOptions,
        syntaxUsed: String
    ): OutputSection {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val activeIdx = dataset.getActiveIndices()
        val vars = varNames.mapNotNull { dataset.getVariable(it) }.ifEmpty { dataset.variables }
        val varRecords = ArrayList<PivotRecord>(vars.size)

        var totalMissingFlags = 0
        var totalInvalidNumFlags = 0
        var totalOutlierFlags = 0
        var constantVarCount = 0

        for (v in vars) {
            var missingCnt = 0
            var nonNumericCnt = 0
            var outlierCnt = 0
            val distinctSample = HashSet<String>(32)

            val numArr = if (v.type.isNumericLike) dataset.getNumericColumn(v.name) else null
            var sum = 0.0
            var sumSq = 0.0
            var validN = 0

            for (k in activeIdx.indices) {
                EngineCancellation.checkInterrupt(k)
                val rIdx = activeIdx[k]
                val raw = dataset.cases[rIdx][v.name]
                if (v.isMissingValue(raw)) {
                    missingCnt++
                    continue
                }
                val trimmed = raw?.trim().orEmpty()
                if (distinctSample.size < 32) distinctSample.add(trimmed)
                if (v.type.isNumericLike) {
                    val d = numArr!![rIdx]
                    if (d.isNaN()) {
                        nonNumericCnt++
                    } else {
                        validN++
                        sum += d
                        sumSq += d * d
                    }
                } else {
                    validN++
                }
            }

            if (validN >= 4 && numArr != null) {
                val mean = sum / validN
                val variance = ((sumSq - sum * sum / validN) / (validN - 1)).coerceAtLeast(0.0)
                val sd = sqrt(variance)
                if (sd > 1e-12) {
                    for (k in activeIdx.indices) {
                        val d = numArr[activeIdx[k]]
                        if (!d.isNaN() && abs(d - mean) / sd > outlierZCutoff) {
                            outlierCnt++
                        }
                    }
                }
            }

            val isConstant = distinctSample.size <= 1 && validN > 0
            if (isConstant) constantVarCount++
            totalMissingFlags += missingCnt
            totalInvalidNumFlags += nonNumericCnt
            totalOutlierFlags += outlierCnt

            val status = buildList {
                if (isConstant) add("Constant")
                if (nonNumericCnt > 0) add("Invalid numeric")
                if (missingCnt > activeIdx.size * 0.25) add("High missing >25%")
                if (outlierCnt > 0) add("Extreme values")
            }.ifEmpty { listOf("OK") }.joinToString("; ")

            varRecords.add(
                PivotRecord(
                    dimensions = mapOf("Variable" to v.displayHeader(options.outputVarDisplay)),
                    metrics = mapOf(
                        "Valid N" to validN.toString(),
                        "Missing" to missingCnt.toString(),
                        "Non-Numeric" to nonNumericCnt.toString(),
                        "Outliers (|Z|>${String.format(Locale.US, "%.1f", outlierZCutoff)})" to outlierCnt.toString(),
                        "Status" to status
                    )
                )
            )
        }

        // Optional Duplicate ID Check
        var dupIdCount = 0
        if (!idVarName.isNullOrBlank()) {
            val seen = HashSet<String>(activeIdx.size.coerceAtLeast(16))
            for (k in activeIdx.indices) {
                EngineCancellation.checkInterrupt(k)
                val raw = dataset.cases[activeIdx[k]][idVarName]?.trim().orEmpty()
                if (raw.isNotEmpty() && !seen.add(raw)) {
                    dupIdCount++
                }
            }
        }

        val overviewRecords = listOf(
            PivotRecord(mapOf("Validation Check" to "Active Cases Checked"), mapOf("Count" to activeIdx.size.toString())),
            PivotRecord(mapOf("Validation Check" to "Variables Audited"), mapOf("Count" to vars.size.toString())),
            PivotRecord(mapOf("Validation Check" to "Constant / Zero-Variance Variables"), mapOf("Count" to constantVarCount.toString())),
            PivotRecord(mapOf("Validation Check" to "Total Missing Cells"), mapOf("Count" to totalMissingFlags.toString())),
            PivotRecord(mapOf("Validation Check" to "Invalid Non-Numeric Cells"), mapOf("Count" to totalInvalidNumFlags.toString())),
            PivotRecord(mapOf("Validation Check" to "Extreme Values (|Z| > $outlierZCutoff)"), mapOf("Count" to totalOutlierFlags.toString())),
            PivotRecord(
                mapOf("Validation Check" to if (idVarName != null) "Duplicate IDs ($idVarName)" else "Duplicate IDs"),
                mapOf("Count" to if (idVarName != null) dupIdCount.toString() else "Not checked")
            )
        )

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Validate Data"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Validation Overview",
                title = "Data Validation Overview",
                allDimensions = listOf("Validation Check"),
                rowDimensions = listOf("Validation Check"),
                colDimensions = emptyList(),
                metricColumns = listOf("Count"),
                records = overviewRecords,
                tableLookStyle = look
            )
        )
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Variable Quality Summary",
                title = "Variable Quality Summary",
                allDimensions = listOf("Variable"),
                rowDimensions = listOf("Variable"),
                colDimensions = emptyList(),
                metricColumns = listOf("Valid N", "Missing", "Non-Numeric", "Outliers (|Z|>${String.format(Locale.US, "%.1f", outlierZCutoff)})", "Status"),
                records = varRecords,
                tableLookStyle = look
            )
        )
        MemoryResourceGuard.releaseAfterProcedure()
        return OutputSection(title = "Validate Data", nodes = nodes)
    }

    /** Transform > Count Values within Cases... */
    fun runCountValuesWithinCases(
        dataset: Dataset,
        targetVarName: String,
        targetLabel: String,
        sourceVars: List<String>,
        valuesSpec: String,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val cleanTarget = targetVarName.trim().replace(" ", "_").ifBlank { "count_var" }
        val resolvedSources = sourceVars.mapNotNull { dataset.getVariable(it) }
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(dataset.cases.size, dataset.variables.size + 1, 16.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            return ProcedureWithDatasetResult(
                OutputSection(title = "Count Values within Cases", nodes = listOf(OutputNode.TextNode(title = "Memory Guard", body = "Insufficient free memory (${MemoryResourceGuard.runtimeMemorySummary()})."))),
                null
            )
        }
        try {
            val tokens = valuesSpec.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }

            // Parse matchers: exact numbers, ranges like 1..5 or 1 thru 5, or exact string
            val matchers: List<(String?) -> Boolean> = tokens.map { tok ->
                val rangeParts = tok.split("..").takeIf { it.size == 2 }
                    ?: tok.lowercase(Locale.US).split("thru").takeIf { it.size == 2 }
                if (rangeParts != null) {
                    val lo = rangeParts[0].toLocalizedDoubleOrNull()
                    val hi = rangeParts[1].toLocalizedDoubleOrNull()
                    if (lo != null && hi != null) {
                        val a = minOf(lo, hi)
                        val b = maxOf(lo, hi)
                        val pred: (String?) -> Boolean = { raw ->
                            val d = raw.toLocalizedDoubleOrNull()
                            d != null && d >= a && d <= b
                        }
                        pred
                    } else {
                        val pred: (String?) -> Boolean = { raw -> raw?.trim() == tok }
                        pred
                    }
                } else {
                    val targetNum = tok.toLocalizedDoubleOrNull()
                    val pred: (String?) -> Boolean = { raw ->
                        if (raw == null) false
                        else if (targetNum != null) raw.toLocalizedDoubleOrNull() == targetNum
                        else raw.trim() == tok
                    }
                    pred
                }
            }

            val targetDef = VariableDef(
                name = cleanTarget,
                type = VariableType.NUMERIC,
                width = 6,
                decimals = 0,
                label = targetLabel.ifBlank { "Count of ($valuesSpec)" },
                measure = MeasurementLevel.SCALE
            )
            val newVars = if (dataset.variables.any { it.name.equals(cleanTarget, ignoreCase = true) }) {
                dataset.variables.map { if (it.name.equals(cleanTarget, ignoreCase = true)) targetDef.copy(name = it.name) else it }
            } else {
                dataset.variables + targetDef
            }
            val actualTargetName = newVars.first { it.name.equals(cleanTarget, ignoreCase = true) }.name
            var totalHits = 0L

            val updatedCases = CompactRowMap.updateColumnAcrossCases(
                cases = dataset.cases,
                variableNames = newVars.map { it.name },
                targetCol = actualTargetName
            ) { rIdx, row ->
                EngineCancellation.checkInterrupt(rIdx)
                var cnt = 0
                for (sv in resolvedSources) {
                    val raw = row[sv.name]
                    if (sv.isMissingValue(raw)) continue
                    if (matchers.any { it(raw) }) cnt++
                }
                totalHits += cnt
                cnt.toString()
            }

            val updatedDs = dataset.copy(variables = newVars, cases = updatedCases)
            val records = listOf(
                PivotRecord(mapOf("Summary" to "Target Variable"), mapOf("Value" to actualTargetName)),
                PivotRecord(mapOf("Summary" to "Variables Scanned"), mapOf("Value" to resolvedSources.joinToString(", ") { it.name })),
                PivotRecord(mapOf("Summary" to "Criteria"), mapOf("Value" to valuesSpec)),
                PivotRecord(mapOf("Summary" to "Cases Processed"), mapOf("Value" to dataset.cases.size.toString())),
                PivotRecord(mapOf("Summary" to "Total Matched Occurrences"), mapOf("Value" to totalHits.toString()))
            )
            val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Count Occurrences of Values within Cases"))
            if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Count Summary",
                    title = "Count Within Cases Summary",
                    allDimensions = listOf("Summary"),
                    rowDimensions = listOf("Summary"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Value"),
                    records = records,
                    tableLookStyle = look
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "Count Values within Cases", nodes = nodes), updatedDs)
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }
    }

    /** Transform > Automatic Recode... */
    fun runAutomaticRecode(
        dataset: Dataset,
        sourceVarNames: List<String>,
        targetVarNames: List<String>,
        ascendingOrder: Boolean,
        treatBlankStringAsMissing: Boolean,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val resolvedSrc = sourceVarNames.mapNotNull { dataset.getVariable(it) }
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(dataset.cases.size, dataset.variables.size + resolvedSrc.size, 18.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            return ProcedureWithDatasetResult(
                OutputSection(title = "Automatic Recode", nodes = listOf(OutputNode.TextNode(title = "Memory Guard", body = "Insufficient free memory (${MemoryResourceGuard.runtimeMemorySummary()})."))),
                null
            )
        }
        try {
            val newVars = dataset.variables.toMutableList()
            val columnUpdates = HashMap<String, Array<String>>()
            val mappingRecords = mutableListOf<PivotRecord>()
            val n = dataset.cases.size

            resolvedSrc.forEachIndexed { idx, srcVar ->
                val desiredTarget = targetVarNames.getOrNull(idx)?.trim()?.replace(" ", "_")?.takeIf { it.isNotBlank() }
                    ?: uniqueVarName("${srcVar.name}_rec", newVars)

                val distinctSet = LinkedHashSet<String>()
                for (rIdx in 0 until n) {
                    EngineCancellation.checkInterrupt(rIdx)
                    val raw = dataset.cases[rIdx][srcVar.name]
                    if (srcVar.isMissingValue(raw)) continue
                    val clean = raw.orEmpty().trim()
                    if (treatBlankStringAsMissing && clean.isEmpty()) continue
                    distinctSet.add(clean)
                }

                val sortedVals = EngineOptimizations.sortedWithNumericKeys(distinctSet).let {
                    if (ascendingOrder) it else it.reversed()
                }
                val codeMap = LinkedHashMap<String, Int>(sortedVals.size * 2)
                val valLabels = LinkedHashMap<String, String>(sortedVals.size * 2)
                sortedVals.forEachIndexed { cIdx, oldVal ->
                    val code = cIdx + 1
                    codeMap[oldVal] = code
                    val displayOld = srcVar.valueLabels[oldVal] ?: oldVal
                    valLabels[code.toString()] = displayOld
                    mappingRecords.add(
                        PivotRecord(
                            dimensions = mapOf(
                                "Source Variable" to srcVar.name,
                                "Old Value" to displayOld
                            ),
                            metrics = mapOf(
                                "New Variable" to desiredTarget,
                                "New Code" to code.toString()
                            )
                        )
                    )
                }

                val outArr = Array(n) { rIdx ->
                    EngineCancellation.checkInterrupt(rIdx)
                    val raw = dataset.cases[rIdx][srcVar.name]
                    if (srcVar.isMissingValue(raw)) {
                        ""
                    } else {
                        val clean = raw.orEmpty().trim()
                        if (treatBlankStringAsMissing && clean.isEmpty()) "" else (codeMap[clean]?.toString() ?: "")
                    }
                }
                columnUpdates[desiredTarget] = outArr
                val targetDef = VariableDef(
                    name = desiredTarget,
                    type = VariableType.NUMERIC,
                    width = 6,
                    decimals = 0,
                    label = if (srcVar.label.isNotBlank()) "${srcVar.label} (Recoded)" else "${srcVar.name} (Recoded)",
                    valueLabels = valLabels,
                    measure = if (srcVar.measure == MeasurementLevel.SCALE) MeasurementLevel.ORDINAL else srcVar.measure
                )
                val existingIdx = newVars.indexOfFirst { it.name.equals(desiredTarget, ignoreCase = true) }
                if (existingIdx >= 0) newVars[existingIdx] = targetDef else newVars.add(targetDef)
            }

            val allNames = newVars.map { it.name }
            val colIndex = CompactRowMap.buildIndex(allNames)
            val newCases = ArrayList<Map<String, String>>(n)
            for (rIdx in 0 until n) {
                EngineCancellation.checkInterrupt(rIdx)
                val row = dataset.cases[rIdx]
                val arr = Array(allNames.size) { cIdx ->
                    val vName = allNames[cIdx]
                    columnUpdates[vName]?.get(rIdx) ?: row[vName].orEmpty()
                }
                newCases.add(CompactRowMap(colIndex, arr))
            }

            val updatedDs = dataset.copy(variables = newVars, cases = newCases)
            val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Automatic Recode"))
            if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Recode Mapping",
                    title = "Automatic Recode Mapping",
                    allDimensions = listOf("Source Variable", "Old Value"),
                    rowDimensions = listOf("Source Variable", "Old Value"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("New Variable", "New Code"),
                    records = mappingRecords,
                    tableLookStyle = look
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "Automatic Recode", nodes = nodes), updatedDs)
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }
    }

    /** Transform > Rank Cases... */
    fun runRankCases(
        dataset: Dataset,
        varNames: List<String>,
        byVarName: String?,
        ascendingRank1Smallest: Boolean,
        tieMode: RankTieMode,
        rankTypes: Set<RankFunctionType>,
        options: AppOptions,
        syntaxUsed: String,
        customTargetNames: Map<RankFunctionType, String> = emptyMap()
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val resolved = varNames.mapNotNull { dataset.getVariable(it) }
        val byVar = byVarName?.let { dataset.getVariable(it) }
        val funcs = rankTypes.ifEmpty { setOf(RankFunctionType.RANK) }.toList()
        val n = dataset.cases.size
        val estMem = MemoryResourceGuard.estimateOperationMemoryBytes(n, dataset.variables.size + resolved.size * funcs.size, 20.0)
        if (!MemoryResourceGuard.canSafelyAllocate(estMem)) {
            return ProcedureWithDatasetResult(
                OutputSection(title = "Rank Cases", nodes = listOf(OutputNode.TextNode(title = "Memory Guard", body = "Insufficient free memory (${MemoryResourceGuard.runtimeMemorySummary()})."))),
                null
            )
        }
        try {
            val activeIdx = dataset.getActiveIndices()

            // Group active case indices by optional By variable
            val groups = LinkedHashMap<String, PrimitiveIntBuffer>()
            for (k in activeIdx.indices) {
                EngineCancellation.checkInterrupt(k)
                val rIdx = activeIdx[k]
                val gKey = byVar?.let { dataset.cases[rIdx][it.name]?.trim().orEmpty() } ?: "__ALL__"
                groups.getOrPut(gKey) { PrimitiveIntBuffer(32) }.add(rIdx)
            }

            val newVars = dataset.variables.toMutableList()
            val columnUpdates = HashMap<String, Array<String>>()
            val summaryRecords = mutableListOf<PivotRecord>()

            for (srcVar in resolved) {
                val col = dataset.getNumericColumn(srcVar.name)
                for (fn in funcs) {
                    val requestedName = if (resolved.size == 1) customTargetNames[fn]?.trim()?.replace(" ", "_")?.takeIf { it.isNotBlank() } else null
                    val targetName = uniqueVarName((requestedName ?: "${fn.prefix}${srcVar.name}").take(48), newVars)
                    val outArr = Array(n) { "" }
                    var rankedCount = 0

                    for ((_, buf) in groups) {
                        val gIndices = buf.toIntArray()
                        val validRows = PrimitiveIntBuffer(gIndices.size.coerceAtLeast(8))
                        for (rIdx in gIndices) {
                            if (!col[rIdx].isNaN()) validRows.add(rIdx)
                        }
                        val validArr = validRows.toIntArray()
                        val m = validArr.size
                        if (m == 0) continue
                        rankedCount += m

                        val order = Array(m) { it }
                        Arrays.sort(order) { a, b ->
                            val va = col[validArr[a]]
                            val vb = col[validArr[b]]
                            if (ascendingRank1Smallest) va.compareTo(vb) else vb.compareTo(va)
                        }

                        val ranks = DoubleArray(m)
                        var i = 0
                        while (i < m) {
                            EngineCancellation.checkInterrupt(i)
                            var j = i
                            while (j + 1 < m && col[validArr[order[j + 1]]] == col[validArr[order[i]]]) j++
                            val rVal = when (tieMode) {
                                RankTieMode.MEAN -> 0.5 * (i + j) + 1.0
                                RankTieMode.LOW -> (i + 1).toDouble()
                                RankTieMode.HIGH -> (j + 1).toDouble()
                                RankTieMode.SEQUENTIAL -> (i + 1).toDouble()
                            }
                            if (tieMode == RankTieMode.SEQUENTIAL) {
                                for (k in i..j) ranks[order[k]] = (k + 1).toDouble()
                            } else {
                                for (k in i..j) ranks[order[k]] = rVal
                            }
                            i = j + 1
                        }

                        for (k in 0 until m) {
                            val r = ranks[k]
                            val outVal = when (fn) {
                                RankFunctionType.RANK -> r
                                RankFunctionType.FRACTIONAL_PERCENT -> (r / m.toDouble()) * 100.0
                                RankFunctionType.NORMAL_BLOM -> {
                                    val p = ((r - 0.375) / (m + 0.25)).coerceIn(1e-6, 1.0 - 1e-6)
                                    ProbabilityDistributions.normalInv(p)
                                }
                            }
                            outArr[validArr[k]] = formatCleanDecimal(outVal, 4)
                        }
                    }

                    columnUpdates[targetName] = outArr
                    newVars.add(
                        VariableDef(
                            name = targetName,
                            type = VariableType.NUMERIC,
                            width = 10,
                            decimals = 3,
                            label = "${fn.label} of ${srcVar.name}",
                            measure = MeasurementLevel.SCALE
                        )
                    )
                    summaryRecords.add(
                        PivotRecord(
                            dimensions = mapOf("Source Variable" to srcVar.name, "Rank Type" to fn.label),
                            metrics = mapOf(
                                "New Variable" to targetName,
                                "Ranked Cases" to rankedCount.toString(),
                                "Direction" to if (ascendingRank1Smallest) "Smallest = 1" else "Largest = 1"
                            )
                        )
                    )
                }
            }

            val allNames = newVars.map { it.name }
            val colIndex = CompactRowMap.buildIndex(allNames)
            val newCases = ArrayList<Map<String, String>>(n)
            for (rIdx in 0 until n) {
                EngineCancellation.checkInterrupt(rIdx)
                val row = dataset.cases[rIdx]
                val arr = Array(allNames.size) { cIdx ->
                    val vName = allNames[cIdx]
                    columnUpdates[vName]?.get(rIdx) ?: row[vName].orEmpty()
                }
                newCases.add(CompactRowMap(colIndex, arr))
            }

            val updatedDs = dataset.copy(variables = newVars, cases = newCases)
            val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Rank Cases"))
            if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Created Rank Variables",
                    title = "Rank Cases Summary",
                    allDimensions = listOf("Source Variable", "Rank Type"),
                    rowDimensions = listOf("Source Variable", "Rank Type"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("New Variable", "Ranked Cases", "Direction"),
                    records = summaryRecords,
                    tableLookStyle = look
                )
            )
            return ProcedureWithDatasetResult(OutputSection(title = "Rank Cases", nodes = nodes), updatedDs)
        } finally {
            MemoryResourceGuard.releaseAfterProcedure()
        }
    }

    /** Transform > Random Number Generators... (Configure seed & optionally generate random column in dataset) */
    fun generateRandomVariable(
        dataset: Dataset,
        targetVarName: String,
        targetVarLabel: String,
        distribution: RandomDistributionType,
        param1: Double,
        param2: Double,
        useFixedSeed: Boolean,
        seed: Long,
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        SpssRandomState.useFixedSeed = useFixedSeed
        SpssRandomState.seed = seed

        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val rng = SpssRandomState.createRandom()
        val n = dataset.cases.size
        val cleanTarget = targetVarName.trim().replace(" ", "_").ifBlank { uniqueVarName("rand_var", dataset.variables) }
        val existingIdx = dataset.variables.indexOfFirst { it.name.equals(cleanTarget, ignoreCase = true) }

        val varDef = VariableDef(
            name = cleanTarget,
            type = VariableType.NUMERIC,
            width = 10,
            decimals = if (distribution.isIntegerOutput) 0 else 3,
            label = targetVarLabel.ifBlank { "${distribution.labelEn} (Seed: ${if (useFixedSeed) seed.toString() else "Random"})" },
            measure = MeasurementLevel.SCALE
        )
        val newVars = if (existingIdx >= 0) {
            dataset.variables.toMutableList().apply { set(existingIdx, varDef) }
        } else {
            dataset.variables + varDef
        }

        fun sampleNext(): Double = when (distribution) {
            RandomDistributionType.UNIFORM -> {
                val lo = minOf(param1, param2)
                val hi = maxOf(param1, param2)
                if (hi <= lo) lo else lo + rng.nextDouble() * (hi - lo)
            }
            RandomDistributionType.NORMAL -> {
                val mean = param1
                val sd = param2.coerceAtLeast(1e-6)
                val u1 = rng.nextDouble().coerceIn(1e-12, 1.0)
                val u2 = rng.nextDouble()
                val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
                mean + z * sd
            }
            RandomDistributionType.DISCRETE_INTEGER -> {
                val lo = minOf(param1.roundToInt(), param2.roundToInt())
                val hi = maxOf(param1.roundToInt(), param2.roundToInt())
                if (hi <= lo) lo.toDouble() else rng.nextInt(lo, hi + 1).toDouble()
            }
            RandomDistributionType.BINOMIAL -> {
                val trials = param1.roundToInt().coerceIn(1, 5000)
                val p = param2.coerceIn(0.0, 1.0)
                var successes = 0
                for (t in 0 until trials) {
                    if (rng.nextDouble() < p) successes++
                }
                successes.toDouble()
            }
            RandomDistributionType.POISSON -> {
                val lambda = param1.coerceIn(1e-6, 500.0)
                if (lambda > 30.0) {
                    // Normal approximation for large lambda to keep O(1) speed
                    val u1 = rng.nextDouble().coerceIn(1e-12, 1.0)
                    val u2 = rng.nextDouble()
                    val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
                    (lambda + sqrt(lambda) * z).roundToInt().coerceAtLeast(0).toDouble()
                } else {
                    val limit = exp(-lambda)
                    var k = 0
                    var prod = 1.0
                    do {
                        k++
                        prod *= rng.nextDouble().coerceAtLeast(1e-15)
                    } while (prod > limit)
                    (k - 1).toDouble()
                }
            }
        }

        val generated = DoubleArray(n)
        var sum = 0.0
        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        for (i in 0 until n) {
            EngineCancellation.checkInterrupt(i)
            val v = sampleNext()
            generated[i] = v
            sum += v
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }

        val newCases = CompactRowMap.updateColumnAcrossCases(
            cases = dataset.cases,
            variableNames = newVars.map { it.name },
            targetCol = cleanTarget
        ) { idx, _ ->
            val v = generated[idx]
            if (distribution.isIntegerOutput) v.roundToInt().toString()
            else formatCleanDecimal(v, 4)
        }

        val mean = if (n > 0) sum / n else 0.0
        var ss = 0.0
        for (i in 0 until n) {
            val d = generated[i] - mean
            ss += d * d
        }
        val sd = if (n > 1) sqrt(ss / (n - 1)) else 0.0

        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Random Number Generation ($cleanTarget)"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        nodes.add(
            OutputNode.PivotTableNode(
                label = "Random Variable Summary",
                title = "Random Number Generation Summary",
                allDimensions = listOf("Parameter"),
                rowDimensions = listOf("Parameter"),
                colDimensions = emptyList(),
                metricColumns = listOf("Value"),
                records = listOf(
                    PivotRecord(mapOf("Parameter" to "Target Variable"), mapOf("Value" to cleanTarget)),
                    PivotRecord(mapOf("Parameter" to "Distribution"), mapOf("Value" to distribution.labelEn)),
                    PivotRecord(mapOf("Parameter" to "Generator Seed Mode"), mapOf("Value" to if (useFixedSeed) "Fixed ($seed)" else "Automatic Random Clock")),
                    PivotRecord(mapOf("Parameter" to "Generated Cases (N)"), mapOf("Value" to n.toString())),
                    PivotRecord(mapOf("Parameter" to "Observed Mean"), mapOf("Value" to if (n > 0) formatCleanDecimal(mean, 3) else ".")),
                    PivotRecord(mapOf("Parameter" to "Observed Std. Dev."), mapOf("Value" to if (n > 1) formatCleanDecimal(sd, 3) else ".")),
                    PivotRecord(mapOf("Parameter" to "Minimum"), mapOf("Value" to if (n > 0) formatCleanDecimal(minVal, if (distribution.isIntegerOutput) 0 else 3) else ".")),
                    PivotRecord(mapOf("Parameter" to "Maximum"), mapOf("Value" to if (n > 0) formatCleanDecimal(maxVal, if (distribution.isIntegerOutput) 0 else 3) else "."))
                ),
                tableLookStyle = look
            )
        )
        return ProcedureWithDatasetResult(
            section = OutputSection(title = "Random Number Generation", nodes = nodes),
            updatedDataset = dataset.copy(variables = newVars, cases = newCases)
        )
    }

    enum class DummyReferenceMode(val label: String) {
        ALL_CATEGORIES("Create dummy variables for all categories"),
        OMIT_FIRST("Omit first category (lowest value)"),
        OMIT_LAST("Omit last category (highest value)"),
        OMIT_SPECIFIED("Omit specified value")
    }

    fun runCreateDummyVariables(
        dataset: Dataset,
        sourceVars: List<String>,
        rootNamesOrPrefix: String,
        referenceMode: DummyReferenceMode = DummyReferenceMode.ALL_CATEGORIES,
        referenceValue: String = "",
        options: AppOptions,
        syntaxUsed: String
    ): ProcedureWithDatasetResult {
        val look = PredefinedTableLooks.byId(options.defaultTableLookId)
        val vars = sourceVars.mapNotNull { dataset.getVariable(it) }
        val nodes = mutableListOf<OutputNode>(OutputNode.TitleNode(text = "Create Dummy Variables"))
        if (options.viewerShowLog) nodes.add(OutputNode.LogNode(syntax = syntaxUsed))
        if (vars.isEmpty()) {
            nodes.add(OutputNode.TextNode(title = "Warning", body = "Select at least one variable."))
            return ProcedureWithDatasetResult(OutputSection(title = "Create Dummy Variables", nodes = nodes), dataset)
        }

        val roots = rootNamesOrPrefix.split(Regex("[\\s,;]+")).map { it.trim() }.filter { it.isNotBlank() }
        val n = dataset.cases.size
        val currentVars = dataset.variables.toMutableList()
        val columnUpdates = LinkedHashMap<String, Array<String>>()
        val summaryRecords = mutableListOf<PivotRecord>()

        vars.forEachIndexed { vIdx, srcVar ->
            val root = roots.getOrNull(vIdx) ?: roots.firstOrNull()?.let { if (vars.size > 1) "${it}_${srcVar.name}" else it } ?: srcVar.name
            val rawKeys = LinkedHashSet<String>()
            for (rIdx in 0 until n) {
                EngineCancellation.checkInterrupt(rIdx)
                val raw = dataset.cases[rIdx][srcVar.name]
                if (!srcVar.isMissingValue(raw)) {
                    rawKeys.add(raw.orEmpty().trim())
                }
            }
            val sortedKeys = if (srcVar.type.isNumericLike) {
                EngineOptimizations.sortedWithNumericKeys(rawKeys)
            } else {
                rawKeys.sorted()
            }
            if (sortedKeys.isEmpty()) return@forEachIndexed

            val omittedKey: String? = when (referenceMode) {
                DummyReferenceMode.ALL_CATEGORIES -> null
                DummyReferenceMode.OMIT_FIRST -> sortedKeys.first()
                DummyReferenceMode.OMIT_LAST -> sortedKeys.last()
                DummyReferenceMode.OMIT_SPECIFIED -> {
                    val specTrim = referenceValue.trim()
                    val specNum = com.example.model.toLocalizedDoubleOrNull(specTrim)
                    sortedKeys.firstOrNull { k ->
                        k == specTrim || (specNum != null && com.example.model.toLocalizedDoubleOrNull(k) == specNum)
                    }
                }
            }

            val keysToCreate = sortedKeys.filterNot { it == omittedKey }
            keysToCreate.forEachIndexed { kIdx, catKey ->
                val dummyName = uniqueVarName("${root}_${kIdx + 1}", currentVars)
                val catLabel = srcVar.formatValue(catKey, true)
                val dummyDef = VariableDef(
                    name = dummyName,
                    type = VariableType.NUMERIC,
                    width = 4,
                    decimals = 0,
                    label = "${srcVar.name}=$catLabel",
                    valueLabels = mapOf("0" to "No / Other", "1" to catLabel),
                    measure = MeasurementLevel.NOMINAL
                )
                currentVars.add(dummyDef)
                val colArr = Array(n) { rIdx ->
                    EngineCancellation.checkInterrupt(rIdx)
                    val raw = dataset.cases[rIdx][srcVar.name]
                    if (srcVar.isMissingValue(raw)) "." else {
                        val trimmed = raw.orEmpty().trim()
                        val matches = if (srcVar.type.isNumericLike) {
                            val d1 = com.example.model.toLocalizedDoubleOrNull(trimmed)
                            val d2 = com.example.model.toLocalizedDoubleOrNull(catKey)
                            trimmed == catKey || (d1 != null && d2 != null && d1 == d2)
                        } else trimmed == catKey
                        if (matches) "1" else "0"
                    }
                }
                columnUpdates[dummyName] = colArr
                summaryRecords.add(
                    PivotRecord(
                        dimensions = mapOf("Source Variable" to srcVar.name, "Category" to catLabel),
                        metrics = mapOf("Dummy Variable" to dummyName, "Coded As 1" to catKey)
                    )
                )
            }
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

        if (summaryRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = "Created Dummy Variables",
                    title = "Created Dummy Variables",
                    allDimensions = listOf("Source Variable", "Category"),
                    rowDimensions = listOf("Source Variable", "Category"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Dummy Variable", "Coded As 1"),
                    records = summaryRecords,
                    tableLookStyle = look
                )
            )
        } else {
            nodes.add(OutputNode.TextNode(title = "Notice", body = "No dummy variables were created."))
        }

        MemoryResourceGuard.releaseAfterProcedure()
        return ProcedureWithDatasetResult(
            section = OutputSection(title = "Create Dummy Variables", nodes = nodes),
            updatedDataset = dataset.copy(variables = currentVars, cases = newCases)
        )
    }

    private fun uniqueVarName(base: String, existing: List<VariableDef>): String {
        val clean = base.replace(Regex("[^A-Za-z0-9_@#$.]"), "_").ifBlank { "var" }.take(56)
        if (existing.none { it.name.equals(clean, ignoreCase = true) }) return clean
        var suffix = 1
        while (existing.any { it.name.equals("${clean}_$suffix", ignoreCase = true) }) {
            suffix++
        }
        return "${clean}_$suffix"
    }
}
