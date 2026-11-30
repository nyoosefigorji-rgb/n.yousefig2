package com.example.engine

import com.example.model.Dataset
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import java.util.Locale
import kotlin.math.abs

enum class CompatibilityStatus(val code: String) {
    MATCHED("MATCHED"),
    PROBABLY_MATCHED("PROBABLY_MATCHED"),
    UNKNOWN("UNKNOWN"),
    CONFLICTED("CONFLICTED"),
    UNREADABLE("UNREADABLE")
}

enum class ExtractionConfidence(val label: String) {
    HIGH("HIGH (Structured Model)"),
    MEDIUM("MEDIUM (Parsed Report)"),
    LOW("LOW (Heuristic / Unstructured)")
}

data class ExtractedFinding(
    val findingId: String,
    val sourceId: String,
    val sourceType: String, // "OUTLINE" or "EXTERNAL_FILE"
    val sourceName: String,
    val originalText: String,
    val variableNames: List<String>,
    val sampleSize: String,
    val statisticalMethod: String,
    val statisticName: String,
    val statisticValue: String,
    val denominator: String,
    val groupInformation: String,
    val datasetCompatibility: CompatibilityStatus,
    val extractionConfidence: ExtractionConfidence,
    val warnings: List<String>,
    val locationRef: String
)

data class CompatibilityAuditResult(
    val sourceId: String,
    val sourceName: String,
    val status: CompatibilityStatus,
    val matchedVariables: List<String>,
    val missingOrExtraVariables: List<String>,
    val detectedSampleSizes: List<Int>,
    val detectedGroups: List<String>,
    val evidence: List<String>,
    val limitations: List<String>
)

data class FindingComparisonRow(
    val topic: String,
    val metric: String,
    val outlineValue: String,
    val externalValue: String,
    val status: String,
    val notes: String
)

data class ResearchSynthesisAuditResult(
    val compatibilities: List<CompatibilityAuditResult>,
    val findings: List<ExtractedFinding>,
    val comparisons: List<FindingComparisonRow>,
    val reportSection: OutputSection
)

object ResearchWorkflowEngine {

    private val P_VALUE_REGEX = Regex("""(?i)\bp\s*(?:value)?\s*([=<>])\s*(0?\.\d+|\.\d+|1\.0+)""")
    private val SAMPLE_N_REGEX = Regex("""(?i)\b(?:N|n|sample size)\s*=\s*(\d{1,7})\b""")
    private val STAT_VAL_REGEX = Regex("""(?i)\b(t|F|r|rho|chi2|chi-square|z|U|W|Mean|SD|Alpha|Cronbach|R2|R-square|Beta|B)\s*(?:\([^)]*\))?\s*=\s*([-+]?\d+(?:\.\d+)?)""")

    fun auditExternalReport(dataset: Dataset, extract: ExternalReportExtract): CompatibilityAuditResult {
        if (!extract.readable || extract.extractedText.isBlank()) {
            return CompatibilityAuditResult(
                sourceId = extract.sourceId,
                sourceName = extract.fileName,
                status = CompatibilityStatus.UNREADABLE,
                matchedVariables = emptyList(),
                missingOrExtraVariables = emptyList(),
                detectedSampleSizes = emptyList(),
                detectedGroups = emptyList(),
                evidence = emptyList(),
                limitations = extract.warnings.ifEmpty {
                    listOf("External report could not be decoded into readable text.")
                }
            )
        }

        val textLower = extract.extractedText.lowercase(Locale.US)
        val matchedVars = mutableListOf<String>()
        val matchedLabels = mutableListOf<String>()
        val matchedValueLabels = mutableListOf<String>()

        for (v in dataset.variables) {
            val vNameLower = v.name.lowercase(Locale.US)
            val namePattern = Regex("\\b" + Regex.escape(vNameLower) + "\\b")
            if (namePattern.containsMatchIn(textLower)) {
                matchedVars.add(v.name)
            }
            if (v.label.length >= 4 && textLower.contains(v.label.lowercase(Locale.US))) {
                matchedLabels.add("${v.name}(${v.label})")
            }
            for ((_, lbl) in v.valueLabels) {
                if (lbl.length >= 3 && textLower.contains(lbl.lowercase(Locale.US))) {
                    matchedValueLabels.add("${v.name}:$lbl")
                }
            }
        }

        val detectedNs = SAMPLE_N_REGEX.findAll(extract.extractedText)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .distinct()
            .toList()
        val totalCases = dataset.cases.size
        val selectedCases = dataset.selectedCount()

        val nMatchesExact = detectedNs.any { it == totalCases || it == selectedCases }
        val nConflicted = detectedNs.isNotEmpty() && detectedNs.any { it > totalCases * 2 || (totalCases > 10 && it < totalCases / 4 && it != selectedCases) }

        val evidence = mutableListOf<String>()
        val limitations = mutableListOf<String>()

        if (matchedVars.isNotEmpty()) {
            evidence.add("Matched dataset variable names (${matchedVars.size}/${dataset.variables.size}): ${matchedVars.take(8).joinToString()}")
        }
        if (matchedLabels.isNotEmpty()) {
            evidence.add("Matched variable labels: ${matchedLabels.take(5).joinToString()}")
        }
        if (matchedValueLabels.isNotEmpty()) {
            evidence.add("Matched group/value labels: ${matchedValueLabels.take(6).joinToString()}")
        }
        if (detectedNs.isNotEmpty()) {
            evidence.add("Sample sizes in report: ${detectedNs.joinToString()} vs active Dataset N=$selectedCases (total $totalCases)")
        }
        if (dataset.selectCasesConfig.isFiltering) {
            evidence.add("Active dataset filter applied ($selectedCases of $totalCases cases active).")
        }
        if (dataset.splitFileConfig.isActive) {
            evidence.add("Active Split File grouping: ${dataset.splitFileConfig.groupingVars.joinToString()}")
        }
        if (dataset.weightVariable != null) {
            evidence.add("Active Weight variable: ${dataset.weightVariable}")
        }

        limitations.add("External reports do not carry cryptographic Dataset IDs; variable name or N similarity alone does not prove identical provenance.")
        limitations.addAll(extract.warnings)

        val status = when {
            nConflicted && matchedVars.isEmpty() -> CompatibilityStatus.CONFLICTED
            nConflicted && matchedVars.isNotEmpty() -> {
                limitations.add("Sample size(s) ${detectedNs.joinToString()} conflict with active Dataset N=$selectedCases/$totalCases.")
                CompatibilityStatus.CONFLICTED
            }
            (matchedVars.size >= 2 && nMatchesExact) ||
                (matchedVars.size >= 2 && (matchedLabels.isNotEmpty() || matchedValueLabels.isNotEmpty()) && detectedNs.isEmpty()) ->
                CompatibilityStatus.MATCHED
            matchedVars.isNotEmpty() || matchedLabels.isNotEmpty() ->
                CompatibilityStatus.PROBABLY_MATCHED
            else -> CompatibilityStatus.UNKNOWN
        }

        val missingOrExtra = dataset.variables.map { it.name }.filterNot { it in matchedVars }.take(8)
        return CompatibilityAuditResult(
            sourceId = extract.sourceId,
            sourceName = extract.fileName,
            status = status,
            matchedVariables = matchedVars,
            missingOrExtraVariables = missingOrExtra,
            detectedSampleSizes = detectedNs,
            detectedGroups = matchedValueLabels.distinct(),
            evidence = evidence,
            limitations = limitations.distinct()
        )
    }

    fun extractOutlineFindings(dataset: Dataset, sections: List<OutputSection>): List<ExtractedFinding> {
        val findings = mutableListOf<ExtractedFinding>()
        var seq = 1
        val datasetVarSet = dataset.variables.map { it.name.lowercase(Locale.US) }.toSet()

        for ((secIdx, sec) in sections.withIndex()) {
            EngineCancellation.checkInterrupt(secIdx)
            var methodGuess = sec.title
            var nText = dataset.selectedCount().toString()
            val secVars = mutableSetOf<String>()

            for (node in sec.nodes) {
                when (node) {
                    is OutputNode.LogNode -> {
                        for (v in dataset.variables) {
                            if (Regex("\\b" + Regex.escape(v.name) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(node.syntax)) {
                                secVars.add(v.name)
                            }
                        }
                    }
                    is OutputNode.PivotTableNode -> {
                        // Extract from structured PivotRecord directly without scraping formatted HTML/PDF
                        for (rec in node.records) {
                            if (rec.isTotalRow && rec.dimensions.values.all { it.equals("Total", true) }) continue
                            val dimText = rec.dimensions.entries.joinToString(", ") { "${it.key}=${it.value}" }
                            for (token in rec.dimensions.values) {
                                if (token.lowercase(Locale.US) in datasetVarSet) secVars.add(token)
                            }
                            for ((mKey, mVal) in rec.metrics) {
                                if (mVal.isBlank() || mVal == ".") continue
                                val lowerKey = mKey.lowercase(Locale.US)
                                val isCoreMetric = lowerKey.contains("sig") || lowerKey == "p" || lowerKey == "t" ||
                                    lowerKey == "f" || lowerKey == "mean" || lowerKey.contains("std") ||
                                    lowerKey == "n" || lowerKey == "b" || lowerKey == "r" ||
                                    lowerKey.contains("chi") || lowerKey.contains("alpha") ||
                                    lowerKey.contains("value") || lowerKey.contains("beta")
                                if (!isCoreMetric) continue
                                if (lowerKey == "n") nText = mVal

                                findings.add(
                                    ExtractedFinding(
                                        findingId = "OUT-${seq++}",
                                        sourceId = sec.id,
                                        sourceType = "OUTLINE",
                                        sourceName = sec.title,
                                        originalText = "${node.title} | $dimText | $mKey = $mVal",
                                        variableNames = secVars.toList(),
                                        sampleSize = nText,
                                        statisticalMethod = methodGuess,
                                        statisticName = mKey,
                                        statisticValue = mVal,
                                        denominator = rec.metrics["df"] ?: rec.metrics["df1"] ?: "N/A",
                                        groupInformation = rec.dimensions.entries
                                            .filter { !it.key.equals("Statistic", true) }
                                            .joinToString("; ") { "${it.key}:${it.value}" }
                                            .ifBlank { "All Active Cases" },
                                        datasetCompatibility = CompatibilityStatus.MATCHED,
                                        extractionConfidence = ExtractionConfidence.HIGH,
                                        warnings = emptyList(),
                                        locationRef = "Outline[${sec.id}] -> Node[${node.id}: ${node.title}]"
                                    )
                                )
                                if (findings.size >= 250) return findings
                            }
                        }
                    }
                    is OutputNode.ChartNode -> {
                        val cs = node.chartSpec
                        findings.add(
                            ExtractedFinding(
                                findingId = "OUT-${seq++}",
                                sourceId = sec.id,
                                sourceType = "OUTLINE",
                                sourceName = sec.title,
                                originalText = "Chart: ${cs.title} (N=${cs.sampleCount})",
                                variableNames = secVars.toList(),
                                sampleSize = cs.sampleCount.toString(),
                                statisticalMethod = cs.chartType.name,
                                statisticName = if (cs.normalMean != null) "Mean / SD" else "Categories",
                                statisticValue = if (cs.normalMean != null) {
                                    String.format(Locale.US, "%.3f / %.3f", cs.normalMean, cs.normalStdDev ?: 0.0)
                                } else {
                                    "${cs.categories.size} groups"
                                },
                                denominator = cs.sampleCount.toString(),
                                groupInformation = cs.categories.take(4).joinToString(),
                                datasetCompatibility = CompatibilityStatus.MATCHED,
                                extractionConfidence = ExtractionConfidence.HIGH,
                                warnings = emptyList(),
                                locationRef = "Outline[${sec.id}] -> Chart[${node.id}: ${cs.title}]"
                            )
                        )
                    }
                    else -> Unit
                }
            }
        }
        return findings
    }

    fun extractExternalFindings(
        extract: ExternalReportExtract,
        compatibility: CompatibilityAuditResult
    ): List<ExtractedFinding> {
        if (!extract.readable) return emptyList()
        val findings = mutableListOf<ExtractedFinding>()
        var seq = 1
        val methodKeywords = listOf(
            "t-test", "independent samples", "paired samples", "anova", "manova",
            "regression", "logistic", "correlation", "pearson", "spearman",
            "chi-square", "mann-whitney", "kruskal", "wilcoxon", "friedman",
            "cronbach", "factor analysis", "kaplan-meier", "k-means", "descriptives", "frequencies"
        )
        val extProvenanceWarning = "External Source (${extract.fileName}) — Not computed by StatLab engine."

        for ((pageIdx, page) in extract.pages.withIndex()) {
            EngineCancellation.checkInterrupt(pageIdx)
            var currentMethod = "Unspecified Method"
            for ((lineIdx, line) in page.lines.withIndex()) {
                val lower = line.lowercase(Locale.US)
                val foundMethod = methodKeywords.firstOrNull { lower.contains(it) }
                if (foundMethod != null) currentMethod = foundMethod.uppercase(Locale.US)

                val pMatch = P_VALUE_REGEX.find(line)
                val statMatch = STAT_VAL_REGEX.find(line)
                val nMatch = SAMPLE_N_REGEX.find(line)
                if (pMatch == null && statMatch == null) continue

                val statName = when {
                    statMatch != null -> statMatch.groupValues[1]
                    pMatch != null -> "p"
                    else -> "Statistic"
                }
                val statVal = when {
                    statMatch != null && pMatch != null -> "${statMatch.groupValues[2]} (p${pMatch.groupValues[1]}${pMatch.groupValues[2]})"
                    statMatch != null -> statMatch.groupValues[2]
                    pMatch != null -> "${pMatch.groupValues[1]}${pMatch.groupValues[2]}"
                    else -> ""
                }
                val matchedLineVars = compatibility.matchedVariables.filter {
                    Regex("\\b" + Regex.escape(it) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)
                }

                findings.add(
                    ExtractedFinding(
                        findingId = "EXT-${extract.sourceId.take(6)}-${seq++}",
                        sourceId = extract.sourceId,
                        sourceType = "EXTERNAL_FILE",
                        sourceName = extract.fileName,
                        originalText = line.take(180),
                        variableNames = matchedLineVars.ifEmpty { compatibility.matchedVariables.take(4) },
                        sampleSize = nMatch?.groupValues?.get(1) ?: compatibility.detectedSampleSizes.firstOrNull()?.toString() ?: "Unknown",
                        statisticalMethod = currentMethod,
                        statisticName = statName,
                        statisticValue = statVal,
                        denominator = "Not explicitly parsed",
                        groupInformation = compatibility.detectedGroups.take(3).joinToString().ifBlank { "Unverified" },
                        datasetCompatibility = compatibility.status,
                        extractionConfidence = when (extract.fileKind) {
                            ReportFileKind.DOCX,
                            ReportFileKind.XLSX,
                            ReportFileKind.XLS,
                            ReportFileKind.CSV,
                            ReportFileKind.HTML,
                            ReportFileKind.RTF -> ExtractionConfidence.MEDIUM
                            else -> ExtractionConfidence.LOW
                        },
                        warnings = (listOf(extProvenanceWarning) + extract.warnings).distinct(),
                        locationRef = "${extract.fileName} | ${page.sectionLabel} | Line ${lineIdx + 1}"
                    )
                )
                if (findings.size >= 120) return findings
            }
        }
        return findings
    }

    fun synthesizeReport(
        dataset: Dataset,
        selectedSections: List<OutputSection>,
        externalExtracts: List<ExternalReportExtract>,
        isPersian: Boolean
    ): ResearchSynthesisAuditResult {
        val compatibilities = externalExtracts.map { auditExternalReport(dataset, it) }
        val outlineFindings = extractOutlineFindings(dataset, selectedSections)
        val externalFindings = externalExtracts.zip(compatibilities).flatMap { (ext, comp) ->
            extractExternalFindings(ext, comp)
        }
        val allFindings = outlineFindings + externalFindings

        // Cross-source comparisons (descriptive only; never merges contradictions or creates new stats)
        val comparisons = mutableListOf<FindingComparisonRow>()
        val outlineByStat = outlineFindings.groupBy { it.statisticName.lowercase(Locale.US) }
        for (ef in externalFindings.take(40)) {
            val matchList = outlineByStat[ef.statisticName.lowercase(Locale.US)]
                ?: outlineFindings.filter { o ->
                    o.variableNames.any { it in ef.variableNames } &&
                        o.statisticName.equals(ef.statisticName, ignoreCase = true)
                }
            val of = matchList.firstOrNull()
            if (of != null) {
                val oNum = com.example.model.toLocalizedDoubleOrNull(of.statisticValue)
                val eNum = com.example.model.toLocalizedDoubleOrNull(ef.statisticValue.substringBefore(" "))
                val status = when {
                    ef.datasetCompatibility == CompatibilityStatus.CONFLICTED ->
                        if (isPersian) "تعارض Dataset / حجم نمونه" else "Dataset / N Conflict"
                    oNum != null && eNum != null && abs(oNum - eNum) < 1e-3 ->
                        if (isPersian) "توافق مقادیر" else "Value Agreement"
                    oNum != null && eNum != null && (oNum * eNum < 0) ->
                        if (isPersian) "تناقض جهت نتیجه" else "Sign Contradiction"
                    oNum != null && eNum != null ->
                        if (isPersian) "تفاوت عددی (${String.format(Locale.US, "%.4f", abs(oNum - eNum))})" else "Numeric Diff (${String.format(Locale.US, "%.4f", abs(oNum - eNum))})"
                    else ->
                        if (isPersian) "نیازمند بررسی روش‌شناختی" else "Methodological Review Needed"
                }
                comparisons.add(
                    FindingComparisonRow(
                        topic = ef.variableNames.joinToString().ifBlank { ef.statisticalMethod },
                        metric = ef.statisticName,
                        outlineValue = "${of.statisticValue} (N=${of.sampleSize})",
                        externalValue = "${ef.statisticValue} (N=${ef.sampleSize})",
                        status = status,
                        notes = "${of.statisticalMethod} vs ${ef.statisticalMethod} | ${ef.datasetCompatibility.code}"
                    )
                )
            }
        }

        // Check active Dataset policies & metadata differences
        val missingPoliciesCount = dataset.variables.count { it.missing != com.example.model.MissingSpec.None }
        val policyNotes = buildList {
            add("Active Dataset: ${dataset.fileName} (N=${dataset.selectedCount()}/${dataset.cases.size}, Vars=${dataset.variables.size})")
            add("Missing-value policies defined on $missingPoliciesCount variable(s)")
            if (dataset.selectCasesConfig.isFiltering) add("Filter active: ${dataset.selectCasesConfig.mode.title}")
            if (dataset.splitFileConfig.isActive) add("Split File active: ${dataset.splitFileConfig.groupingVars.joinToString()}")
            if (dataset.weightVariable != null) add("Weight variable: ${dataset.weightVariable}")
        }

        val look = PredefinedTableLooks.SystemDefault
        val nodes = mutableListOf<OutputNode>()

        // Title
        val reportTitle = if (isPersian) "گزارش تلفیقی پژوهش (Research Synthesis Report)" else "Research Synthesis Report"
        nodes.add(OutputNode.TitleNode(text = reportTitle))

        // 1. Sources Used
        val sourceRecords = mutableListOf<PivotRecord>()
        selectedSections.forEachIndexed { idx, s ->
            sourceRecords.add(
                PivotRecord(
                    dimensions = mapOf("Source" to "OUTLINE #${idx + 1}: ${s.title}"),
                    metrics = mapOf(
                        "Type" to "StatLab Outline",
                        "Items" to "${s.nodes.size} nodes",
                        "Status" to "Verified StatLab Output"
                    )
                )
            )
        }
        externalExtracts.forEachIndexed { idx, ex ->
            val comp = compatibilities[idx]
            sourceRecords.add(
                PivotRecord(
                    dimensions = mapOf("Source" to "FILE #${idx + 1}: ${ex.fileName}"),
                    metrics = mapOf(
                        "Type" to "External ${ex.fileKind.label}",
                        "Items" to "${ex.pages.size} page/section blocks",
                        "Status" to comp.status.code
                    )
                )
            )
        }
        nodes.add(
            OutputNode.PivotTableNode(
                label = if (isPersian) "۱. منابع مورد استفاده" else "1. Sources Used",
                title = if (isPersian) "۱. منابع مورد استفاده" else "1. Sources Used",
                allDimensions = listOf("Source"),
                rowDimensions = listOf("Source"),
                colDimensions = emptyList(),
                metricColumns = listOf("Type", "Items", "Status"),
                records = sourceRecords,
                tableLookStyle = look
            )
        )

        // 2. Dataset Compatibility Audit
        if (compatibilities.isNotEmpty()) {
            val compRecords = compatibilities.map { c ->
                PivotRecord(
                    dimensions = mapOf("External File" to c.sourceName),
                    metrics = mapOf(
                        "Compatibility" to c.status.code,
                        "Matched Vars" to "${c.matchedVariables.size}/${dataset.variables.size}",
                        "Detected N" to c.detectedSampleSizes.joinToString().ifBlank { "Unspecified" },
                        "Evidence & Limits" to (c.evidence.firstOrNull() ?: c.limitations.firstOrNull() ?: "None")
                    )
                )
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = if (isPersian) "۲. وضعیت انطباق فایل‌ها با Dataset" else "2. Dataset Compatibility Audit",
                    title = if (isPersian) "۲. وضعیت انطباق فایل‌ها با Dataset" else "2. Dataset Compatibility Audit",
                    footnote = if (isPersian) {
                        "هشدار: صرف شباهت نام متغیرها یا حجم نمونه اثبات تعلق فایل به Dataset فعلی نیست."
                    } else {
                        "Note: Variable name or sample-size similarity alone does not prove identical Dataset provenance."
                    },
                    allDimensions = listOf("External File"),
                    rowDimensions = listOf("External File"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Compatibility", "Matched Vars", "Detected N", "Evidence & Limits"),
                    records = compRecords,
                    tableLookStyle = look
                )
            )
        } else {
            nodes.add(
                OutputNode.TextNode(
                    label = if (isPersian) "۲. وضعیت انطباق فایل‌ها" else "2. Dataset Compatibility Audit",
                    title = if (isPersian) "۲. وضعیت انطباق فایل‌ها با Dataset" else "2. Dataset Compatibility Audit",
                    body = if (isPersian) "فایل خارجی پیوست نشده است؛ تنها خروجی‌های انتخاب‌شده Outline بررسی شدند." else "No external report files attached; only selected Outline outputs were audited."
                )
            )
        }

        // 3. Outline Results Summary
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۳. خلاصه نتایج Outline" else "3. Outline Results Summary",
                title = if (isPersian) "۳. خلاصه نتایج Outline" else "3. Outline Results Summary",
                body = if (outlineFindings.isEmpty()) {
                    if (isPersian) "هیچ خروجی از Outline انتخاب نشده یا یافته ساختاریافته‌ای استخراج نشد." else "No Outline sections selected or no structured statistical records extracted."
                } else {
                    val sampleText = outlineFindings.take(6).joinToString("\n") {
                        "• [${it.findingId}] ${it.statisticalMethod}: ${it.statisticName} = ${it.statisticValue} (N=${it.sampleSize})"
                    }
                    "${outlineFindings.size} structured finding(s) extracted directly from Outline PivotTable/Chart models.\n$sampleText"
                }
            )
        )

        // 4. External Reports Summary
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۴. خلاصه گزارش‌های خارجی" else "4. External Reports Summary",
                title = if (isPersian) "۴. خلاصه گزارش‌های خارجی" else "4. External Reports Summary",
                body = if (externalFindings.isEmpty()) {
                    if (isPersian) "یافته آماری قابل استخراج از فایل‌های خارجی یافت نشد یا فایل خارجی انتخاب نشده بود." else "No parseable statistical findings extracted from external report files."
                } else {
                    val sampleText = externalFindings.take(6).joinToString("\n") {
                        "• [${it.findingId}] (${it.sourceName} — NOT computed by StatLab) ${it.statisticalMethod}: ${it.statisticName}=${it.statisticValue} [${it.datasetCompatibility.code}]"
                    }
                    "${externalFindings.size} external finding(s) parsed (strictly tagged as non-StatLab sources).\n$sampleText"
                }
            )
        )

        // 5. Descriptive Synthesis
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۵. تحلیل توصیفی ترکیبی" else "5. Descriptive Synthesis",
                title = if (isPersian) "۵. تحلیل توصیفی ترکیبی" else "5. Descriptive Synthesis",
                body = buildString {
                    appendLine(policyNotes.joinToString(" | "))
                    appendLine(
                        if (isPersian) {
                            "این لایه بدون محاسبه آماره‌های جدید از روی خلاصه‌ها، یافته‌های انتخاب‌شده Outline (${outlineFindings.size}) و گزارش‌های خارجی (${externalFindings.size}) را بر مبنای شواهد تطبیق داده است."
                        } else {
                            "This in-memory synthesis compares ${outlineFindings.size} Outline finding(s) with ${externalFindings.size} external finding(s) descriptively without inventing or pooling raw statistics."
                        }
                    )
                }.trim()
            )
        )

        // 6. Cross-Source Comparison
        if (comparisons.isNotEmpty()) {
            val cmpRecords = comparisons.map { r ->
                PivotRecord(
                    dimensions = mapOf("Item" to "${r.topic} (${r.metric})"),
                    metrics = mapOf(
                        "Outline" to r.outlineValue,
                        "External" to r.externalValue,
                        "Comparison" to r.status,
                        "Method / Audit" to r.notes
                    )
                )
            }
            nodes.add(
                OutputNode.PivotTableNode(
                    label = if (isPersian) "۶. مقایسه یافته‌ها" else "6. Findings Comparison",
                    title = if (isPersian) "۶. مقایسه یافته‌ها" else "6. Findings Comparison",
                    allDimensions = listOf("Item"),
                    rowDimensions = listOf("Item"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Outline", "External", "Comparison", "Method / Audit"),
                    records = cmpRecords,
                    tableLookStyle = look
                )
            )
        } else {
            nodes.add(
                OutputNode.TextNode(
                    label = if (isPersian) "۶. مقایسه یافته‌ها" else "6. Findings Comparison",
                    title = if (isPersian) "۶. مقایسه یافته‌ها" else "6. Findings Comparison",
                    body = if (isPersian) {
                        "تطابق متقابل مستقیمی با هم‌نامی شاخص و متغیر یافت نشد؛ عدم قطعیت اعلام می‌شود و ادغام خودکار انجام نشد."
                    } else {
                        "No direct variable+metric cross-match found across selected sources; uncertainty is explicitly retained without auto-merging."
                    }
                )
            )
        }

        // 7. Conflicts & Limitations
        val allWarnings = (compatibilities.flatMap { c -> c.limitations.map { "${c.sourceName}: $it" } } +
            allFindings.flatMap { it.warnings }).distinct()
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۷. تعارض‌ها و محدودیت‌ها" else "7. Conflicts & Limitations",
                title = if (isPersian) "۷. تعارض‌ها و محدودیت‌ها" else "7. Conflicts & Limitations",
                body = if (allWarnings.isEmpty()) {
                    if (isPersian) "تعارض ساختاری یا محدودیت استخراجی گزارش نشد." else "No structural conflicts or extraction limitations flagged."
                } else {
                    allWarnings.take(12).joinToString("\n") { "• $it" }
                }
            )
        )

        // 8. Evidence-Based Interpretation
        val conflictedCount = compatibilities.count { it.status == CompatibilityStatus.CONFLICTED }
        val unreadableCount = compatibilities.count { it.status == CompatibilityStatus.UNREADABLE }
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۸. تفسیر مستند" else "8. Evidence-Based Interpretation",
                title = if (isPersian) "۸. تفسیر مستند" else "8. Evidence-Based Interpretation",
                body = if (isPersian) {
                    "از ${compatibilities.size} فایل خارجی بررسی‌شده، $conflictedCount مورد دارای تعارض و $unreadableCount مورد غیرقابل‌خواندن بودند. نتایج متناقض حفظ شده و هیچ نتیجه‌گیری جدیدی فراتر از شواهد مستقیم استخراج‌شده تولید نشده است."
                } else {
                    "Across ${compatibilities.size} audited external file(s), $conflictedCount showed compatibility conflicts and $unreadableCount were unreadable. Contradictions are preserved explicitly and no inferential claims beyond extracted evidence are asserted."
                }
            )
        )

        // 9. Conclusions & Recommendations
        nodes.add(
            OutputNode.TextNode(
                label = if (isPersian) "۹. جمع‌بندی و پیشنهادها" else "9. Conclusions & Next Steps",
                title = if (isPersian) "۹. جمع‌بندی و پیشنهادها" else "9. Conclusions & Next Steps",
                body = if (isPersian) {
                    "۱) برای هر فایل با وضعیت CONFLICTED یا UNKNOWN، نسخه Dataset و فیلتر مشاهدات را بررسی کنید.\n۲) برای ارجاع قطعی علمی، تنها شاخص‌های تاییدشده از خروجی Outline موتور StatLab مبنا قرار گیرند.\n۳) این گزارش صرفاً در حافظه ساخته شده و از منوی Export قابل خروجی‌گیری است."
                } else {
                    "1) Verify Dataset version and active case filters for any CONFLICTED or UNKNOWN external report.\n2) Rely on verified StatLab Outline results for authoritative inferential statistics.\n3) This report resides purely in memory and can be exported immediately via Export Output."
                }
            )
        )

        // 10. Source Traceability Registry
        val traceRecords = allFindings.take(60).map { f ->
            PivotRecord(
                dimensions = mapOf("Finding ID" to f.findingId),
                metrics = mapOf(
                    "Source" to "${f.sourceType}: ${f.sourceName}",
                    "Reference" to f.locationRef,
                    "Metric" to "${f.statisticName}=${f.statisticValue}",
                    "Confidence" to f.extractionConfidence.name
                )
            )
        }
        if (traceRecords.isNotEmpty()) {
            nodes.add(
                OutputNode.PivotTableNode(
                    label = if (isPersian) "۱۰. شناسنامه ردیابی منابع" else "10. Source Traceability Registry",
                    title = if (isPersian) "۱۰. شناسنامه ردیابی منابع" else "10. Source Traceability Registry",
                    allDimensions = listOf("Finding ID"),
                    rowDimensions = listOf("Finding ID"),
                    colDimensions = emptyList(),
                    metricColumns = listOf("Source", "Reference", "Metric", "Confidence"),
                    records = traceRecords,
                    tableLookStyle = look
                )
            )
        }

        val section = OutputSection(
            title = if (isPersian) "گزارش تلفیقی پژوهش" else "Research Synthesis Report",
            nodes = nodes
        )
        return ResearchSynthesisAuditResult(
            compatibilities = compatibilities,
            findings = allFindings,
            comparisons = comparisons,
            reportSection = section
        )
    }
}
