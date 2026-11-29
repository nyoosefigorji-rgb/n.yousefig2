package com.example.engine

import com.example.model.AppOptions
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.Dataset
import com.example.model.ErrorBarType
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.SelectCasesConfig
import com.example.model.SelectCasesMode
import com.example.model.SortCriterion
import com.example.model.SplitFileConfig
import com.example.model.SplitFileMode
import com.example.model.VariableType
import java.util.Locale

data class SyntaxCommandBlock(
    val startLine: Int, // 0-indexed line
    val endLine: Int,
    val commandName: String,
    val text: String
)

data class SyntaxRunStepResult(
    val updatedDataset: Dataset,
    val newOutputSection: OutputSection? = null,
    val message: String = ""
)

object SyntaxEngine {

    val knownCommands = setOf(
        "FREQUENCIES", "DESCRIPTIVES", "CROSSTABS", "EXAMINE", "PPLOT", "RELIABILITY",
        "MEANS", "T-TEST", "ONEWAY", "CORRELATIONS", "PARTIAL", "REGRESSION", "FACTOR",
        "UNIANOVA", "LOGISTIC", "DISCRIMINANT",
        "QUICK", "TWOSTEP", "NPAR", "RMV", "KM", "GLM",
        "SORT", "SPLIT", "SELECT", "FILTER", "USE", "WEIGHT", "RECODE", "COMPUTE", "IF", "EXECUTE",
        "GGRAPH", "GRAPH", "TITLE", "COMMENT", "*"
    )

    val knownSubcommands = setOf(
        "VARIABLES", "BARCHART", "PIECHART", "HISTOGRAM", "FORMAT", "ORDER",
        "STATISTICS", "NTILES", "PERCENTILES", "MISSING", "GROUPED",
        "TABLES", "CELLS", "COUNT", "BY", "LAYERED", "SEPARATE", "OFF", "ALL", "CASES", "IF",
        "TESTVAL", "GROUPS", "PAIRS", "WITH", "POSTHOC", "DEPENDENT", "METHOD", "RESIDUALS",
        "ROTATION", "CRITERIA", "MODEL", "STATUS", "EVENT", "CONTINUOUS", "CATEGORICAL",
        "SAVE", "SORT", "PLOT", "EMMEANS", "CONTRAST", "CLASSIFY", "PRIORS", "ORIGIN", "NOORIGIN",
        "INTO"
    )

    val knownKeywords = setOf(
        "FREQ", "PERCENT", "NORMAL", "MEAN", "MEDIAN", "MODE", "STDDEV", "VARIANCE",
        "MINIMUM", "MAXIMUM", "SUM", "RANGE", "ANALYSIS", "AVALUE", "NOTABLE",
        "EXPECTED", "ROW", "COLUMN", "TOTAL", "CHISQ", "ROUND", "A", "D", "ALL",
        "ENTER", "STEPWISE", "FORWARD", "BACKWARD", "FSTEP", "BSTEP",
        "VARIMAX", "QUARTIMAX", "ALPHA", "DURBIN", "TUKEY", "BONFERRONI",
        "ZSCORES", "PROFILE", "LOO", "BOXM", "CUT", "PIN", "POUT", "CIN",
        "LISTWISE", "PAIRWISE", "MEANSUB", "PRED", "PGROUP", "SCORES", "CLASS",
        "EQUAL", "SIZE", "ETASQ", "OPOWER", "ANOVA", "LINEARITY",
        "LOWEST", "HIGHEST", "THRU", "ELSE", "COPY", "SYSMIS"
    )

    val subcommandSuggestions: Map<String, List<String>> = mapOf(
        "FREQUENCIES" to listOf("/VARIABLES=", "/BARCHART FREQ", "/BARCHART PERCENT", "/PIECHART", "/HISTOGRAM NORMAL", "/FORMAT=NOTABLE", "/ORDER=ANALYSIS", "/STATISTICS=MEAN MEDIAN STDDEV MIN MAX", "/NTILES=4"),
        "CROSSTABS" to listOf("/TABLES=", "/FORMAT=AVALUE TABLES", "/CELLS=COUNT EXPECTED ROW COLUMN TOTAL", "/STATISTICS=CHISQ"),
        "DESCRIPTIVES" to listOf("/VARIABLES=", "/SAVE", "/STATISTICS=MEAN STDDEV MIN MAX"),
        "EXAMINE" to listOf("VARIABLES=", "/PLOT BOXPLOT NPPLOT", "/STATISTICS=DESCRIPTIVES"),
        "MEANS" to listOf("TABLES=", " BY ", "/CELLS=MEAN COUNT STDDEV MEDIAN", "/STATISTICS=ANOVA LINEARITY"),
        "T-TEST" to listOf("/TESTVAL=0", "GROUPS=", "PAIRS=", "/VARIABLES="),
        "ONEWAY" to listOf(" BY ", "/STATISTICS=DESCRIPTIVES HOMOGENEITY", "/POSTHOC=TUKEY BONFERRONI"),
        "UNIANOVA" to listOf(" BY ", " WITH ", "/POSTHOC=TUKEY", "/PLOT=PROFILE", "/CRITERIA=ALPHA(.05)", "/PRINT=ETASQ OPOWER DESCRIPTIVE HOMOGENEITY"),
        "CORRELATIONS" to listOf("/VARIABLES=", "/PRINT=TWOTAIL SIG"),
        "REGRESSION" to listOf("/STATISTICS=COEFF OUTS R ANOVA COLLIN CHANGE", "/DEPENDENT ", "/METHOD=ENTER ", "/METHOD=STEPWISE ", "/CRITERIA=PIN(.05) POUT(.10)"),
        "LOGISTIC" to listOf("REGRESSION VARIABLES ", "/METHOD=ENTER ", "/METHOD=FSTEP ", "/CRITERIA=PIN(.05) POUT(.10) CUT(.5)", "/SAVE=PRED PGROUP"),
        "DISCRIMINANT" to listOf("/GROUPS=", "/VARIABLES=", "/STATISTICS=MEAN UNIVF BOXM", "/CLASSIFY=NONMISSING POOLED LOO", "/SAVE=CLASS SCORES"),
        "FACTOR" to listOf("/VARIABLES ", "/CRITERIA MINEIGEN(1)", "/ROTATION VARIMAX", "/PLOT EIGEN", "/SAVE REG(ALL)"),
        "RELIABILITY" to listOf("/VARIABLES=", "/MODEL=ALPHA", "/SUMMARY=TOTAL"),
        "NPAR" to listOf("TESTS /CHISQUARE=", "TESTS /M-W=", "TESTS /K-W=", "TESTS /WILCOXON=", "TESTS /FRIEDMAN="),
        "SORT" to listOf("CASES BY "),
        "SPLIT" to listOf("FILE OFF.", "FILE LAYERED BY ", "FILE SEPARATE BY "),
        "WEIGHT" to listOf("BY ", "OFF."),
        "RECODE" to listOf(" (1=1) (2=2) INTO "),
        "SELECT" to listOf("IF (", "ALL."),
        "COMPUTE" to listOf(" = "),
        "GRAPH" to listOf("/BAR(SIMPLE)=COUNT BY ", "/BAR(GROUPED)=COUNT BY ", "/HISTOGRAM(NORMAL)=", "/PIE=COUNT BY ")
    )

    fun parseCommandBlocks(syntax: String): List<SyntaxCommandBlock> {
        val lines = syntax.split("\n")
        val blocks = mutableListOf<SyntaxCommandBlock>()
        var currentStart: Int? = null
        val sb = StringBuilder()

        lines.forEachIndexed { idx, line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() && currentStart == null) return@forEachIndexed
            if (currentStart == null) currentStart = idx
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(line)

            if (trimmed.endsWith(".")) {
                val fullText = sb.toString().trim()
                val cmdName = extractCommandName(fullText)
                blocks.add(
                    SyntaxCommandBlock(
                        startLine = currentStart!!,
                        endLine = idx,
                        commandName = cmdName,
                        text = fullText
                    )
                )
                currentStart = null
                sb.clear()
            }
        }
        if (currentStart != null && sb.isNotBlank()) {
            val fullText = sb.toString().trim()
            blocks.add(
                SyntaxCommandBlock(
                    startLine = currentStart!!,
                    endLine = lines.lastIndex,
                    commandName = extractCommandName(fullText),
                    text = fullText
                )
            )
        }
        return blocks
    }

    private fun extractCommandName(blockText: String): String {
        val firstWord = blockText.trimStart().split(Regex("\\s+|\\.")).firstOrNull().orEmpty()
        return firstWord.uppercase(Locale.US)
    }

    fun executeBlock(
        block: SyntaxCommandBlock,
        dataset: Dataset,
        options: AppOptions
    ): SyntaxRunStepResult {
        val raw = block.text.trim().removeSuffix(".").trim()
        val upper = raw.uppercase(Locale.US)

        return when {
            upper.startsWith("COMMENT") || upper.startsWith("*") || upper == "EXECUTE" -> {
                SyntaxRunStepResult(dataset, null, "Executed ${block.commandName}")
            }

            upper.startsWith("FREQUENCIES") -> {
                val vars = extractVarsAfter(raw, "VARIABLES")
                    .ifEmpty { raw.split(Regex("\\s+")).drop(1).takeWhile { !it.startsWith("/") } }
                    .mapNotNull { dataset.getVariable(it)?.name }
                val showTable = !upper.contains("NOTABLE")
                val statsSection = upper.substringAfter("/STATISTICS", "")
                val statsCfg = FrequenciesStatsConfig(
                    mean = statsSection.contains("MEAN") || statsSection.contains("ALL"),
                    median = statsSection.contains("MEDIAN") || statsSection.contains("ALL"),
                    mode = statsSection.contains("MODE") || statsSection.contains("ALL"),
                    stdDev = statsSection.contains("STDDEV") || statsSection.contains("ALL"),
                    variance = statsSection.contains("VARIANCE") || statsSection.contains("ALL"),
                    minimum = statsSection.contains("MIN") || statsSection.contains("ALL"),
                    maximum = statsSection.contains("MAX") || statsSection.contains("ALL"),
                    sum = statsSection.contains("SUM") || statsSection.contains("ALL"),
                    range = statsSection.contains("RANGE") || statsSection.contains("ALL")
                )
                val chartCfg = when {
                    upper.contains("/HISTOGRAM") -> FrequenciesChartConfig(FrequenciesChartType.HISTOGRAM, false, upper.contains("NORMAL"))
                    upper.contains("/PIECHART") -> FrequenciesChartConfig(FrequenciesChartType.PIE, upper.contains("PERCENT"), false)
                    upper.contains("/BARCHART") -> FrequenciesChartConfig(FrequenciesChartType.BAR, upper.contains("PERCENT"), false)
                    else -> FrequenciesChartConfig(FrequenciesChartType.NONE)
                }
                if (vars.isEmpty()) {
                    SyntaxRunStepResult(dataset, OutputSection(title = "Syntax Error", nodes = listOf(OutputNode.TextNode(title = "Frequencies Error", body = "No valid dataset variables specified in: $raw"))), "No valid variables")
                } else {
                    val out = StatisticsEngine.runFrequencies(dataset, vars, showTable, statsCfg, chartCfg, options, block.text)
                    SyntaxRunStepResult(dataset, out, "Ran FREQUENCIES on ${vars.joinToString()}")
                }
            }

            upper.startsWith("DESCRIPTIVES") -> {
                val vars = extractVarsAfter(raw, "VARIABLES")
                    .ifEmpty { raw.split(Regex("\\s+")).drop(1).takeWhile { !it.startsWith("/") } }
                    .mapNotNull { dataset.getVariable(it)?.name }
                if (vars.isEmpty()) {
                    SyntaxRunStepResult(dataset, null, "No valid variables for DESCRIPTIVES")
                } else {
                    val statsSec = upper.substringAfter("/STATISTICS", "")
                    val hasStats = upper.contains("/STATISTICS")
                    val sortOrder = when {
                        upper.contains("MEAN(A)") || upper.contains("SORT=MEAN (A)") -> DescriptivesSortOrder.MEAN_ASC
                        upper.contains("MEAN(D)") || upper.contains("SORT=MEAN (D)") -> DescriptivesSortOrder.MEAN_DESC
                        upper.contains("SORT=NAME") -> DescriptivesSortOrder.ALPHA
                        else -> DescriptivesSortOrder.VAR_LIST
                    }
                    val cfg = DescriptivesConfig(
                        mean = !hasStats || statsSec.contains("MEAN") || statsSec.contains("ALL"),
                        stdDev = !hasStats || statsSec.contains("STDDEV") || statsSec.contains("ALL"),
                        minimum = !hasStats || statsSec.contains("MIN") || statsSec.contains("ALL"),
                        maximum = !hasStats || statsSec.contains("MAX") || statsSec.contains("ALL"),
                        variance = statsSec.contains("VARIANCE") || statsSec.contains("ALL"),
                        range = statsSec.contains("RANGE") || statsSec.contains("ALL"),
                        sum = statsSec.contains("SUM") || statsSec.contains("ALL"),
                        seMean = statsSec.contains("SEMEAN") || statsSec.contains("ALL"),
                        skewness = statsSec.contains("SKEWNESS") || statsSec.contains("ALL"),
                        kurtosis = statsSec.contains("KURTOSIS") || statsSec.contains("ALL"),
                        sortOrder = sortOrder,
                        saveZScores = upper.contains("/SAVE") || upper.contains("ZSCORES")
                    )
                    val res = StatisticsEngine.runDescriptivesAdvanced(dataset, vars, cfg, options, block.text)
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran DESCRIPTIVES")
                }
            }

            upper.startsWith("CROSSTABS") -> {
                val tablesPart = Regex("/TABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trim().orEmpty()
                val parts = tablesPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE)).map { it.trim() }
                val rVar = parts.getOrNull(0)?.let { dataset.getVariable(it)?.name }
                val cVar = parts.getOrNull(1)?.let { dataset.getVariable(it)?.name }
                val lVar = parts.getOrNull(2)?.let { dataset.getVariable(it)?.name }
                val cellsPart = upper.substringAfter("/CELLS", "COUNT")
                val cellsCfg = CrosstabsCellsConfig(
                    observedCount = cellsPart.contains("COUNT") || !upper.contains("/CELLS"),
                    expectedCount = cellsPart.contains("EXPECTED"),
                    rowPercent = cellsPart.contains("ROW"),
                    colPercent = cellsPart.contains("COLUMN"),
                    totalPercent = cellsPart.contains("TOTAL"),
                    includeChiSquare = upper.contains("CHISQ") || !upper.contains("/STATISTICS")
                )
                if (rVar != null && cVar != null) {
                    val out = StatisticsEngine.runCrosstabs(dataset, rVar, cVar, lVar, cellsCfg, options, block.text)
                    SyntaxRunStepResult(dataset, out, "Ran CROSSTABS")
                } else {
                    SyntaxRunStepResult(dataset, OutputSection(title = "Syntax Warning", nodes = listOf(OutputNode.TextNode(title = "Crosstabs", body = "Could not resolve row/column variables in: $tablesPart"))), "Variable not found")
                }
            }

            upper.startsWith("SORT CASES") -> {
                val byPart = raw.substringAfter("BY", "").trim()
                val tokens = byPart.split(Regex("\\s+")).filter { it.isNotBlank() }
                val criteria = mutableListOf<SortCriterion>()
                var i = 0
                while (i < tokens.size) {
                    val tok = tokens[i]
                    val varName = tok.substringBefore("(")
                    val inlineDir = tok.substringAfter("(", "").substringBefore(")")
                    var asc = !inlineDir.equals("D", true)
                    if (inlineDir.isEmpty() && i + 1 < tokens.size && tokens[i + 1].startsWith("(")) {
                        asc = !tokens[i + 1].contains("D", true)
                        i++
                    }
                    dataset.getVariable(varName)?.let { criteria.add(SortCriterion(it.name, asc)) }
                    i++
                }
                val updated = StatisticsEngine.sortCases(dataset, criteria)
                SyntaxRunStepResult(updated, OutputSection(title = "Log", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Sorted cases")
            }

            upper.startsWith("SPLIT FILE") -> {
                val updated = when {
                    upper.contains("OFF") -> dataset.copy(splitFileConfig = SplitFileConfig(SplitFileMode.ANALYZE_ALL))
                    upper.contains("SEPARATE") -> {
                        val vars = raw.substringAfter("BY", "").trim().split(Regex("\\s+")).mapNotNull { dataset.getVariable(it)?.name }
                        val sortedDs = StatisticsEngine.sortCases(dataset, vars.map { SortCriterion(it, true) })
                        sortedDs.copy(splitFileConfig = SplitFileConfig(SplitFileMode.ORGANIZE_BY_GROUPS, vars))
                    }
                    else -> {
                        val vars = raw.substringAfter("BY", "").trim().split(Regex("\\s+")).mapNotNull { dataset.getVariable(it)?.name }
                        val sortedDs = StatisticsEngine.sortCases(dataset, vars.map { SortCriterion(it, true) })
                        sortedDs.copy(splitFileConfig = SplitFileConfig(SplitFileMode.COMPARE_GROUPS, vars))
                    }
                }
                SyntaxRunStepResult(updated, OutputSection(title = "Split File", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Updated Split File")
            }

            upper.startsWith("FILTER OFF") || upper.startsWith("USE ALL") -> {
                val updated = dataset.copy(
                    selectCasesConfig = SelectCasesConfig(SelectCasesMode.ALL_CASES),
                    activeFilterFlags = List(dataset.cases.size) { true }
                )
                SyntaxRunStepResult(updated, OutputSection(title = "Filter", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "All cases selected")
            }

            upper.startsWith("SELECT IF") -> {
                val expr = raw.substringAfter("IF", "").trim().removeSurrounding("(", ")")
                val (updated, _) = StatisticsEngine.applySelectCases(
                    dataset,
                    SelectCasesConfig(mode = SelectCasesMode.IF_CONDITION, ifExpression = expr)
                )
                SyntaxRunStepResult(updated, OutputSection(title = "Select Cases", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Applied SELECT IF")
            }

            upper.startsWith("COMPUTE") -> {
                val assign = raw.substringAfter("COMPUTE", "").trim()
                val target = assign.substringBefore("=").trim()
                val expr = assign.substringAfter("=", "").trim()
                val updated = if (target.isNotBlank() && expr.isNotBlank()) {
                    StatisticsEngine.computeVariable(dataset, target, target, VariableType.NUMERIC, expr)
                } else dataset
                SyntaxRunStepResult(updated, OutputSection(title = "Compute", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Computed $target")
            }

            upper.startsWith("WEIGHT") -> {
                val wVar = if (upper.contains("OFF")) null
                else raw.substringAfter("BY", raw.substringAfter("WEIGHT")).trim()
                    .split(Regex("\\s+")).firstOrNull()?.let { dataset.getVariable(it)?.name }
                val updated = dataset.copy(weightVariable = wVar)
                SyntaxRunStepResult(
                    updated,
                    OutputSection(title = "Weight Cases", nodes = listOf(OutputNode.LogNode(syntax = block.text))),
                    if (wVar != null) "Weighted cases by $wVar" else "Weighting turned OFF"
                )
            }

            upper.startsWith("RECODE") -> {
                val body = raw.substringAfter("RECODE", "").trim()
                val firstParen = body.indexOf('(')
                val srcNames = if (firstParen > 0) {
                    body.substring(0, firstParen).trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                } else emptyList()
                val intoSplit = Regex("\\bINTO\\b", RegexOption.IGNORE_CASE).split(body, limit = 2)
                val targetNames = if (intoSplit.size == 2) {
                    intoSplit[1].trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                } else emptyList()
                val ruleMatches = Regex("\\(([^)]+)\\)").findAll(intoSplit[0]).toList()
                val rules = ruleMatches.mapNotNull { m ->
                    val inside = m.groupValues[1]
                    val eqIdx = inside.indexOf('=')
                    if (eqIdx <= 0) return@mapNotNull null
                    val lhs = inside.substring(0, eqIdx).trim()
                    val rhs = inside.substring(eqIdx + 1).trim().removeSurrounding("'").removeSurrounding("\"")
                    val rhsUpper = rhs.uppercase(Locale.US)
                    val copy = rhsUpper == "COPY"
                    val sysmis = rhsUpper == "SYSMIS"
                    val lhsUpper = lhs.uppercase(Locale.US)
                    when {
                        lhsUpper == "ELSE" -> RecodeRule(RecodeMatchType.ELSE, targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                        lhsUpper == "MISSING" -> RecodeRule(RecodeMatchType.MISSING, targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                        lhsUpper.contains("THRU") -> {
                            val parts = Regex("\\bTHRU\\b", RegexOption.IGNORE_CASE).split(lhs, limit = 2)
                            val p1 = parts.getOrNull(0)?.trim().orEmpty()
                            val p2 = parts.getOrNull(1)?.trim().orEmpty()
                            when {
                                p1.equals("LOWEST", true) || p1.equals("LO", true) ->
                                    RecodeRule(RecodeMatchType.LOWEST_TO, value1 = p2, targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                                p2.equals("HIGHEST", true) || p2.equals("HI", true) ->
                                    RecodeRule(RecodeMatchType.TO_HIGHEST, value1 = p1, targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                                else ->
                                    RecodeRule(RecodeMatchType.RANGE, value1 = p1, value2 = p2, targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                            }
                        }
                        else -> RecodeRule(RecodeMatchType.EXACT, value1 = lhs.removeSurrounding("'").removeSurrounding("\""), targetValue = rhs, copyOriginal = copy, setSystemMissing = sysmis)
                    }
                }
                if (srcNames.isNotEmpty() && rules.isNotEmpty()) {
                    val updated = DataManagementEngine.recodeVariables(
                        dataset = dataset,
                        varNames = srcNames,
                        targetVarNames = targetNames,
                        intoDifferent = targetNames.isNotEmpty(),
                        rules = rules
                    )
                    SyntaxRunStepResult(updated, OutputSection(title = "Recode", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Recoded ${srcNames.joinToString()}")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid RECODE syntax")
                }
            }

            upper.startsWith("MEANS") -> {
                val mainPart = raw.substringAfter("MEANS").substringBefore("/").replace(Regex("^\\s*TABLES\\s*=\\s*", RegexOption.IGNORE_CASE), "").trim()
                val byParts = mainPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val deps = byParts.getOrNull(0)?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val fac = byParts.getOrNull(1)?.trim()?.split(Regex("[\\s,]+"))?.firstOrNull()?.let { dataset.getVariable(it)?.name }
                val incAnova = upper.contains("ANOVA") || upper.contains("ALL")
                val incLin = upper.contains("LINEARITY") || upper.contains("ALL")
                if (deps.isNotEmpty() && fac != null) {
                    val out = InferentialAndScaleEngine.runCompareMeansSubgroups(
                        dataset = dataset,
                        depVarNames = deps,
                        groupVarName = fac,
                        includeAnova = incAnova,
                        includeLinearity = incLin,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(dataset, out, "Ran MEANS")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid MEANS syntax")
                }
            }

            upper.startsWith("GRAPH") || upper.startsWith("GGRAPH") -> {
                val byVars = raw.substringAfter("BY", "").trim().split(Regex("\\s+")).filter { it.isNotBlank() && !it.startsWith("/") }
                val xVar = byVars.getOrNull(0)?.let { dataset.getVariable(it)?.name } ?: dataset.variables.firstOrNull()?.name
                val cVar = byVars.getOrNull(1)?.let { dataset.getVariable(it)?.name }
                val cType = when {
                    upper.contains("HISTOGRAM") -> ChartType.HISTOGRAM
                    upper.contains("PIE") -> ChartType.PIE
                    upper.contains("LINE") -> ChartType.LINE
                    upper.contains("SCATTER") -> ChartType.SCATTER
                    cVar != null -> ChartType.CLUSTERED_BAR
                    else -> ChartType.SIMPLE_BAR
                }
                val spec = StatisticsEngine.buildChart(
                    dataset = dataset,
                    chartType = cType,
                    xVarName = xVar,
                    yVarName = null,
                    clusterVarName = cVar,
                    statistic = ChartStatistic.COUNT,
                    errorBarType = ErrorBarType.NONE,
                    title = "",
                    subtitle = "",
                    footnote = "",
                    showNormalCurve = upper.contains("NORMAL"),
                    options = options
                )
                val out = OutputSection(
                    title = "Graph",
                    nodes = listOf(
                        OutputNode.TitleNode(text = "Graph"),
                        OutputNode.LogNode(syntax = block.text),
                        OutputNode.ChartNode(label = spec.title.ifBlank { "Chart" }, chartSpec = spec)
                    )
                )
                SyntaxRunStepResult(dataset, out, "Created Graph")
            }

            upper.startsWith("EXAMINE") -> {
                val mainPart = raw.substringBefore("/").substringAfter("VARIABLES", raw.substringAfter("EXAMINE")).removePrefix("=").trim()
                val byParts = mainPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val deps = byParts[0].split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val fac = byParts.getOrNull(1)?.trim()?.let { dataset.getVariable(it)?.name }
                val ciMatch = Regex("CINTERVAL\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val ciVal = com.example.model.toLocalizedDoubleOrNull(ciMatch?.groupValues?.get(1))?.let { (it / 100.0).coerceIn(0.5, 0.999) }
                if (deps.isEmpty()) SyntaxRunStepResult(dataset, null, "No valid variables for EXAMINE")
                else SyntaxRunStepResult(
                    dataset,
                    InferentialAndScaleEngine.runExplore(
                        dataset = dataset,
                        depVarNames = deps,
                        factorVarName = fac,
                        includeDescriptives = true,
                        includeNormality = true,
                        includeStemAndLeaf = true,
                        includePlots = true,
                        confidenceLevel = ciVal,
                        includeMEstimators = upper.contains("MESTIMATORS"),
                        includeOutliers = upper.contains("EXTREME"),
                        options = options,
                        syntaxUsed = block.text
                    ),
                    "Ran EXAMINE"
                )
            }

            upper.startsWith("PPLOT") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val isQQ = !upper.contains("P-P")
                if (vars.isEmpty()) SyntaxRunStepResult(dataset, null, "No valid variables for PPLOT")
                else SyntaxRunStepResult(dataset, InferentialAndScaleEngine.runProbabilityPlots(dataset, vars, isQQ, options, block.text), "Ran PPLOT")
            }

            upper.startsWith("RELIABILITY") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val mdl = if (upper.contains("SPLIT")) ReliabilityModel.SPLIT_HALF else ReliabilityModel.ALPHA
                if (vars.size < 2) SyntaxRunStepResult(dataset, null, "Need >=2 variables for RELIABILITY")
                else SyntaxRunStepResult(
                    dataset,
                    InferentialAndScaleEngine.runReliability(
                        dataset = dataset,
                        itemNames = vars,
                        model = mdl,
                        scaleIfDeleted = true,
                        interItemCorr = upper.contains("CORR"),
                        summaryItemStats = true,
                        includeIcc = upper.contains("/ICC"),
                        includeAnovaTable = upper.contains("ANOVA"),
                        options = options,
                        syntaxUsed = block.text
                    ),
                    "Ran RELIABILITY"
                )
            }

            upper.startsWith("T-TEST") -> {
                val ciMatch = Regex("CI\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val ciVal = com.example.model.toLocalizedDoubleOrNull(ciMatch?.groupValues?.get(1))?.let { if (it > 1.0) it / 100.0 else it }
                val listwise = upper.contains("LISTWISE")
                when {
                    upper.contains("GROUPS") -> {
                        val grpMatch = Regex("GROUPS\\s*=\\s*(\\S+)\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                        val gVar = grpMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                        val gVals = grpMatch?.groupValues?.get(2)?.trim()?.split(Regex("[\\s,]+")).orEmpty()
                        val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                        if (gVar != null && vars.isNotEmpty() && gVals.isNotEmpty()) {
                            val cut = if (gVals.size == 1) com.example.model.toLocalizedDoubleOrNull(gVals[0]) else null
                            val out = InferentialAndScaleEngine.runIndependentSamplesTTest(
                                dataset = dataset,
                                testVars = vars,
                                groupVarName = gVar,
                                group1Val = gVals.first(),
                                group2Val = gVals.getOrElse(1) { gVals.first() },
                                cutPoint = cut,
                                confidenceLevel = ciVal,
                                excludeListwise = if (upper.contains("/MISSING")) listwise else null,
                                options = options,
                                syntaxUsed = block.text
                            )
                            SyntaxRunStepResult(dataset, out, "Ran Independent T-TEST")
                        } else SyntaxRunStepResult(dataset, null, "Invalid GROUPS T-TEST syntax")
                    }
                    upper.contains("PAIRS") -> {
                        val pairsPart = raw.substringAfter("PAIRS", "").substringBefore("/").removePrefix("=").trim()
                        val sides = pairsPart.replace(Regex("\\([^)]*\\)"), "").split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                        val left = sides.getOrNull(0)?.trim()?.split(Regex("\\s+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val right = sides.getOrNull(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val pairs = left.zip(right)
                        if (pairs.isNotEmpty()) {
                            SyntaxRunStepResult(
                                dataset,
                                InferentialAndScaleEngine.runPairedSamplesTTest(
                                    dataset = dataset,
                                    pairs = pairs,
                                    confidenceLevel = ciVal,
                                    excludeListwise = if (upper.contains("/MISSING")) listwise else null,
                                    options = options,
                                    syntaxUsed = block.text
                                ),
                                "Ran Paired T-TEST"
                            )
                        } else SyntaxRunStepResult(dataset, null, "Invalid PAIRS T-TEST syntax")
                    }
                    else -> {
                        val tv = com.example.model.toLocalizedDoubleOrNull(Regex("TESTVAL\\s*=\\s*([^\\s/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.0
                        val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty()) {
                            SyntaxRunStepResult(
                                dataset,
                                InferentialAndScaleEngine.runOneSampleTTest(
                                    dataset = dataset,
                                    testVars = vars,
                                    testValue = tv,
                                    confidenceLevel = ciVal,
                                    excludeListwise = if (upper.contains("/MISSING")) listwise else null,
                                    options = options,
                                    syntaxUsed = block.text
                                ),
                                "Ran One-Sample T-TEST"
                            )
                        } else SyntaxRunStepResult(dataset, null, "Invalid One-Sample T-TEST syntax")
                    }
                }
            }

            upper.startsWith("ONEWAY") -> {
                val mainPart = raw.substringAfter("ONEWAY").substringBefore("/").trim()
                val parts = mainPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val deps = parts.getOrNull(0)?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val fac = parts.getOrNull(1)?.trim()?.let { dataset.getVariable(it)?.name }
                val postHocs = buildSet {
                    if (upper.contains("TUKEY")) add(PostHocMethod.TUKEY)
                    if (upper.contains("BONFERRONI")) add(PostHocMethod.BONFERRONI)
                    if (upper.contains("LSD")) add(PostHocMethod.LSD)
                    if (upper.contains("SCHEFFE")) add(PostHocMethod.SCHEFFE)
                }
                if (deps.isNotEmpty() && fac != null) {
                    SyntaxRunStepResult(
                        dataset,
                        InferentialAndScaleEngine.runOneWayAnova(
                            dataset = dataset,
                            dependentVars = deps,
                            factorVarName = fac,
                            includeDescriptives = true,
                            includeHomogeneity = true,
                            includeWelch = upper.contains("WELCH"),
                            postHocMethods = postHocs,
                            includeBrownForsythe = upper.contains("BROWNFORSYTHE"),
                            includeMeansPlot = upper.contains("/PLOT"),
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran ONEWAY"
                    )
                } else SyntaxRunStepResult(dataset, null, "Invalid ONEWAY syntax")
            }

            upper.startsWith("UNIANOVA") -> {
                val headerPart = raw.substringAfter("UNIANOVA").substringBefore("/").trim()
                val bySplit = headerPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val dv = bySplit.getOrNull(0)?.trim()?.let { dataset.getVariable(it)?.name }
                val rhs = bySplit.getOrNull(1).orEmpty()
                val withSplit = rhs.split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                val factors = withSplit.getOrNull(0).orEmpty().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val covs = withSplit.getOrNull(1).orEmpty().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val alphaVal = com.example.model.toLocalizedDoubleOrNull(Regex("ALPHA\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))
                    ?: options.defaultAlpha
                val postHocs = buildSet {
                    if (upper.contains("TUKEY")) add(PostHocMethod.TUKEY)
                    if (upper.contains("BONFERRONI")) add(PostHocMethod.BONFERRONI)
                    if (upper.contains("LSD")) add(PostHocMethod.LSD)
                    if (upper.contains("SCHEFFE")) add(PostHocMethod.SCHEFFE)
                }
                if (dv != null && (factors.isNotEmpty() || covs.isNotEmpty())) {
                    val out = PsychStatsAdvancedEngine.runGlmUnivariate(
                        dataset = dataset,
                        depVarName = dv,
                        fixedFactorNames = factors,
                        covariateNames = covs,
                        alpha = alphaVal,
                        includeDescriptives = true,
                        includeHomogeneity = true,
                        includeEffectSize = true,
                        includeObservedPower = true,
                        includeParameterEstimates = true,
                        includeEmMeans = upper.contains("EMMEANS") || factors.isNotEmpty(),
                        postHocMethods = postHocs,
                        includeProfilePlot = upper.contains("PROFILE") || factors.isNotEmpty(),
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(dataset, out, "Ran UNIANOVA")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid UNIANOVA syntax")
                }
            }

            upper.startsWith("CORRELATIONS") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                if (vars.size >= 2) {
                    SyntaxRunStepResult(
                        dataset,
                        InferentialAndScaleEngine.runBivariateCorrelation(
                            dataset = dataset,
                            varNames = vars,
                            coefficients = setOf(CorrCoefficient.PEARSON),
                            twoTailed = !upper.contains("ONETAIL"),
                            flagSignificant = !upper.contains("NOSIG"),
                            includeDescriptives = upper.contains("DESCRIPTIVES"),
                            includeCovariances = upper.contains("XPROD"),
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran CORRELATIONS"
                    )
                } else SyntaxRunStepResult(dataset, null, "Need >=2 variables for CORRELATIONS")
            }

            upper.startsWith("PARTIAL CORR") -> {
                val vRaw = raw.substringAfter("VARIABLES", "").removePrefix("=").substringBefore("/").trim()
                val parts = vRaw.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val main = parts.getOrNull(0)?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val ctrl = parts.getOrNull(1)?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                if (main.size >= 2 && ctrl.isNotEmpty()) {
                    SyntaxRunStepResult(
                        dataset,
                        InferentialAndScaleEngine.runPartialCorrelation(
                            dataset = dataset,
                            varNames = main,
                            controlVarNames = ctrl,
                            twoTailed = !upper.contains("ONETAIL"),
                            includeDescriptives = upper.contains("DESCRIPTIVES"),
                            includeZeroOrder = upper.contains("CORR"),
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran PARTIAL CORR"
                    )
                } else SyntaxRunStepResult(dataset, null, "Invalid PARTIAL CORR syntax")
            }

            upper.startsWith("REGRESSION") -> {
                val dep = Regex("/DEPENDENT\\s+(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val methRegex = Regex("/METHOD\\s*=\\s*(ENTER|STEPWISE|FORWARD|BACKWARD)\\s+([^/]+)", RegexOption.IGNORE_CASE)
                val matches = methRegex.findAll(raw).toList()
                val blocks = matches.map { m -> m.groupValues[2].trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name } }.filter { it.isNotEmpty() }
                val meth = when {
                    upper.contains("STEPWISE") -> RegressionMethod.STEPWISE
                    upper.contains("FORWARD") -> RegressionMethod.FORWARD
                    upper.contains("BACKWARD") -> RegressionMethod.BACKWARD
                    else -> RegressionMethod.ENTER
                }
                val pin = com.example.model.toLocalizedDoubleOrNull(Regex("PIN\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.05
                val pout = com.example.model.toLocalizedDoubleOrNull(Regex("POUT\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.10
                val cin = com.example.model.toLocalizedDoubleOrNull(Regex("CIN\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))?.let { (it / 100.0).coerceIn(0.5, 0.999) }
                val missingMode = when {
                    upper.contains("MEANSUB") -> "MEANSUB"
                    upper.contains("PAIRWISE") -> "PAIRWISE"
                    upper.contains("LISTWISE") -> "LISTWISE"
                    else -> null
                }
                if (dep != null && blocks.isNotEmpty()) {
                    SyntaxRunStepResult(
                        dataset,
                        MultivariateAndRegressionEngine.runLinearRegression(
                            dataset = dataset,
                            depVarName = dep,
                            blocks = blocks,
                            method = meth,
                            includeCollinearity = true,
                            includeDurbinWatson = true,
                            includeR2Change = true,
                            includeConfidenceIntervals = true,
                            entryAlpha = pin,
                            removalAlpha = pout,
                            confidenceLevel = cin,
                            includeConstant = !upper.contains("NOORIGIN") && !upper.contains("/ORIGIN"),
                            includeDescriptives = upper.contains("DESCRIPTIVES"),
                            includePartPartial = upper.contains("ZPP"),
                            includeResidualPlots = upper.contains("HIST") || upper.contains("SCATTERPLOT"),
                            includeCasewiseOutliers = upper.contains("CASEWISE"),
                            missingMode = missingMode,
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran REGRESSION"
                    )
                } else SyntaxRunStepResult(dataset, null, "Invalid REGRESSION syntax")
            }

            upper.startsWith("LOGISTIC REGRESSION") -> {
                val dvPart = Regex("(?:VARIABLES|DEPENDENT)\\s*=?\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                val dv = dvPart?.let { dataset.getVariable(it)?.name }
                val methMatch = Regex("/METHOD\\s*=\\s*(ENTER|FSTEP\\s*\\(\\s*LR\\s*\\)|FSTEP|BSTEP\\s*\\(\\s*LR\\s*\\)|BSTEP|FORWARD|BACKWARD)\\s+([^/]+)", RegexOption.IGNORE_CASE).find(raw)
                val covs = methMatch?.groupValues?.get(2)?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val meth = when {
                    upper.contains("FSTEP") || upper.contains("FORWARD") -> LogisticMethod.FORWARD_LR
                    upper.contains("BSTEP") || upper.contains("BACKWARD") -> LogisticMethod.BACKWARD_LR
                    else -> LogisticMethod.ENTER
                }
                val cats = Regex("/CONTRAST\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).findAll(raw)
                    .mapNotNull { dataset.getVariable(it.groupValues[1].trim())?.name }.toList()
                val pin = com.example.model.toLocalizedDoubleOrNull(Regex("PIN\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.05
                val pout = com.example.model.toLocalizedDoubleOrNull(Regex("POUT\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.10
                val cut = com.example.model.toLocalizedDoubleOrNull(Regex("CUT\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.50
                val savePred = upper.contains("/SAVE") && upper.contains("PRED")
                val saveGrp = upper.contains("/SAVE") && upper.contains("PGROUP")
                if (dv != null && covs.isNotEmpty()) {
                    val res = PsychStatsAdvancedEngine.runBinaryLogisticRegression(
                        dataset = dataset,
                        depVarName = dv,
                        covariateNames = covs,
                        categoricalNames = cats,
                        method = meth,
                        entryAlpha = pin,
                        removalAlpha = pout,
                        cutoff = cut,
                        confidenceLevel = 1.0 - options.defaultAlpha,
                        includeHosmerLemeshow = true,
                        savePredProb = savePred,
                        savePredGroup = saveGrp,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran LOGISTIC REGRESSION")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid LOGISTIC REGRESSION syntax")
                }
            }

            upper.startsWith("DISCRIMINANT") -> {
                val grpM = Regex("/GROUPS\\s*=\\s*(\\S+)\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val gVar = grpM?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val gBounds = grpM?.groupValues?.get(2)?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { com.example.model.toLocalizedDoubleOrNull(it) }.orEmpty()
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val priorsEqual = !upper.contains("PRIORS SIZE")
                val loo = upper.contains("LOO") || !upper.contains("/CLASSIFY")
                val saveScores = upper.contains("/SAVE") && upper.contains("SCORES")
                val saveClass = upper.contains("/SAVE") && upper.contains("CLASS")
                if (gVar != null && vars.isNotEmpty()) {
                    val res = PsychStatsAdvancedEngine.runDiscriminantAnalysis(
                        dataset = dataset,
                        groupVarName = gVar,
                        groupMin = gBounds.getOrNull(0),
                        groupMax = gBounds.getOrNull(1),
                        independentVars = vars,
                        priorsEqual = priorsEqual,
                        includeDescriptives = true,
                        includeAnova = true,
                        includeBoxM = true,
                        includeStructureMatrix = true,
                        includeFisherCoeffs = true,
                        leaveOneOutCrossVal = loo,
                        saveDiscScores = saveScores,
                        savePredGroup = saveClass,
                        alpha = options.defaultAlpha,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran DISCRIMINANT")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid DISCRIMINANT syntax")
                }
            }

            upper.startsWith("FACTOR") -> {
                val vStr = Regex("/VARIABLES\\s*=??\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1).orEmpty()
                val vars = vStr.trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val rot = when {
                    upper.contains("QUARTIMAX") -> FactorRotation.QUARTIMAX
                    upper.contains("EQUAMAX") -> FactorRotation.EQUAMAX
                    upper.contains("OBLIMIN") -> FactorRotation.OBLIMIN
                    upper.contains("PROMAX") -> FactorRotation.PROMAX
                    upper.contains("NOROTATE") -> FactorRotation.NONE
                    else -> FactorRotation.VARIMAX
                }
                val fixN = com.example.model.toLocalizedIntOrNull(Regex("FACTORS\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))
                val saveScores = upper.contains("/SAVE")
                if (vars.size >= 2) {
                    val res = MultivariateAndRegressionEngine.runFactorAnalysisWithSave(
                        dataset = dataset,
                        varNames = vars,
                        fixedFactors = fixN,
                        rotation = rot,
                        suppressBelow = 0.3,
                        sortBySize = true,
                        includeScreePlot = true,
                        includeDescriptives = upper.contains("INITIAL") || upper.contains("UNIVARIATE"),
                        includeKmoBartlett = true,
                        eigenCutoff = 1.0,
                        saveFactorScores = saveScores,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran FACTOR")
                } else SyntaxRunStepResult(dataset, null, "Need >=2 variables for FACTOR")
            }

            upper.startsWith("QUICK CLUSTER") -> {
                val vars = raw.substringAfter("QUICK CLUSTER").substringBefore("/").trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val k = com.example.model.toLocalizedIntOrNull(Regex("CLUSTER\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 3
                if (vars.isNotEmpty()) {
                    val res = ClusterAndGlmEngine.runKMeansCluster(dataset, vars, k, 25, true, false, false, options, block.text)
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran QUICK CLUSTER")
                } else SyntaxRunStepResult(dataset, null, "No valid variables for QUICK CLUSTER")
            }

            upper.startsWith("TWOSTEP CLUSTER") -> {
                val cont = extractVarsAfter(raw, "CONTINUOUS").mapNotNull { dataset.getVariable(it)?.name }
                val cat = extractVarsAfter(raw, "CATEGORICAL").mapNotNull { dataset.getVariable(it)?.name }
                if (cont.isNotEmpty() || cat.isNotEmpty()) {
                    val res = ClusterAndGlmEngine.runTwoStepCluster(dataset, cont, cat, TwoStepDistance.LOG_LIKELIHOOD, TwoStepCriterion.BIC, true, 6, 3, false, options, block.text)
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran TWOSTEP CLUSTER")
                } else SyntaxRunStepResult(dataset, null, "No valid variables for TWOSTEP CLUSTER")
            }

            upper.startsWith("NPAR TESTS") -> {
                val section = when {
                    upper.contains("/CHISQUARE") -> {
                        val vars = extractVarsAfter(raw, "CHISQUARE").mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty()) NonparametricAndSurvivalEngine.runChiSquareGoodnessOfFit(dataset, vars, emptyMap(), options = options, syntaxUsed = block.text) else null
                    }
                    upper.contains("/K-S") -> {
                        val vars = raw.substringAfter("=", "").substringBefore("/").trim().split(Regex("\\s+")).mapNotNull { dataset.getVariable(it)?.name }
                        val dist = when { upper.contains("UNIFORM") -> "Uniform"; upper.contains("EXPONENTIAL") -> "Exponential"; else -> "Normal" }
                        if (vars.isNotEmpty()) NonparametricAndSurvivalEngine.runOneSampleKS(dataset, vars, dist, options = options, syntaxUsed = block.text) else null
                    }
                    upper.contains("/M-W") -> {
                        val part = raw.substringAfter("/M-W").removePrefix("=").substringBefore("/").trim()
                        val byP = part.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                        val vars = byP.getOrNull(0)?.split(Regex("\\s+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val gm = Regex("(\\S+)\\((\\S+)\\s+(\\S+)\\)").find(byP.getOrNull(1).orEmpty())
                        val gv = gm?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty() && gv != null && gm != null) {
                            NonparametricAndSurvivalEngine.runTwoIndependentSamples(dataset, vars, gv, gm.groupValues[2], gm.groupValues[3], true, false, false, options = options, syntaxUsed = block.text)
                        } else null
                    }
                    upper.contains("/K-W") -> {
                        val part = raw.substringAfter("/K-W").removePrefix("=").substringBefore("/").trim()
                        val byP = part.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                        val vars = byP.getOrNull(0)?.split(Regex("\\s+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val gv = byP.getOrNull(1)?.substringBefore("(")?.trim()?.let { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty() && gv != null) {
                            NonparametricAndSurvivalEngine.runKIndependentSamples(dataset, vars, gv, null, null, true, false, options = options, syntaxUsed = block.text)
                        } else null
                    }
                    upper.contains("/FRIEDMAN") -> {
                        val vars = extractVarsAfter(raw, "FRIEDMAN").mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.size >= 2) NonparametricAndSurvivalEngine.runKRelatedSamples(dataset, vars, true, true, false, options = options, syntaxUsed = block.text) else null
                    }
                    else -> null
                }
                SyntaxRunStepResult(dataset, section, "Ran NPAR TESTS")
            }

            upper.startsWith("KM ") -> {
                val main = raw.substringAfter("KM ").substringBefore("/").trim()
                val byP = main.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val tVar = byP.getOrNull(0)?.trim()?.let { dataset.getVariable(it)?.name }
                val fVar = byP.getOrNull(1)?.trim()?.let { dataset.getVariable(it)?.name }
                val sMatch = Regex("STATUS\\s*=\\s*(\\S+)\\s+EVENT\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val sVar = sMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val evVal = sMatch?.groupValues?.get(2)?.trim() ?: "1"
                if (tVar != null && sVar != null) {
                    SyntaxRunStepResult(dataset, NonparametricAndSurvivalEngine.runKaplanMeier(dataset, tVar, sVar, evVal, fVar, options = options, syntaxUsed = block.text), "Ran Kaplan-Meier")
                } else SyntaxRunStepResult(dataset, null, "Invalid KM syntax")
            }

            else -> {
                val note = OutputSection(
                    title = "Syntax Log",
                    nodes = listOf(
                        OutputNode.LogNode(syntax = block.text),
                        OutputNode.TextNode(title = "Notice", body = "Command '${block.commandName}' logged.")
                    )
                )
                SyntaxRunStepResult(dataset, note, "Logged ${block.commandName}")
            }
        }
    }

    private fun extractVarsAfter(raw: String, keyword: String): List<String> {
        val m = Regex("$keyword\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw) ?: return emptyList()
        return m.groupValues[1].trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
    }
}
