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
        "FREQUENCIES", "DESCRIPTIVES", "CROSSTABS", "EXAMINE", "PPLOT", "RELIABILITY", "RATIO", "SUMMARIZE",
        "MEANS", "T-TEST", "ONEWAY", "CORRELATIONS", "NONPAR", "PARTIAL", "REGRESSION", "FACTOR", "CURVEFIT",
        "UNIANOVA", "LOGISTIC", "DISCRIMINANT", "PROXIMITIES", "CLUSTER", "QUICK", "TWOSTEP", "ALSCAL",
        "HILOGLINEAR", "GENLOG", "LOGIT",
        "NPAR", "RMV", "CREATE", "DUMMY", "KM", "SURVIVAL", "COXREG", "GLM", "ACF", "ROC", "MULT", "ANOMALY",
        "SORT", "SPLIT", "SELECT", "FILTER", "USE", "WEIGHT", "RECODE", "AUTORECODE", "COUNT", "RANK",
        "COMPUTE", "IF", "AGGREGATE", "VARSTOCASES", "CASESTOVARS", "VALIDATE", "FLIP", "SET", "EXECUTE",
        "GGRAPH", "GRAPH", "TITLE", "COMMENT", "*"
    )

    val knownSubcommands = setOf(
        "VARIABLES", "BARCHART", "PIECHART", "HISTOGRAM", "FORMAT", "ORDER",
        "STATISTICS", "NTILES", "PERCENTILES", "MISSING", "GROUPED", "STYLE", "HIDESMALL",
        "TABLES", "CELLS", "COUNT", "BY", "LAYERED", "SEPARATE", "OFF", "ALL", "CASES", "IF",
        "TESTVAL", "GROUPS", "PAIRS", "WITH", "POSTHOC", "DEPENDENT", "METHOD", "RESIDUALS",
        "ROTATION", "EXTRACTION", "ANALYSIS", "PRINT", "CRITERIA", "MODEL", "SCALE", "SUMMARY", "ICC",
        "STATUS", "EVENT", "CONTINUOUS", "CATEGORICAL", "ES", "DISPLAY", "STANDARDIZER", "CI", "CILEVEL",
        "SAVE", "SORT", "PLOT", "EMMEANS", "CONTRAST", "CLASSIFY", "PRIORS", "ORIGIN", "NOORIGIN",
        "INTO", "WSFACTOR", "MEASURE", "BREAK", "FROM", "MAKE", "INDEX", "ID", "INTERVALS",
        "MAXLAG", "DIFF", "TIES", "RANK", "PERCENT", "NORMAL", "RNG", "MTINDEX", "DESCENDING", "BLANK",
        "ROOTNAME", "REFERENCE"
    )

    val knownKeywords = setOf(
        "FREQ", "PERCENT", "NORMAL", "MEAN", "MEDIAN", "MODE", "STDDEV", "VARIANCE",
        "MINIMUM", "MAXIMUM", "SUM", "RANGE", "QUARTILES", "SEMEAN", "SKEWNESS", "KURTOSIS",
        "ANALYSIS", "AVALUE", "DVALUE", "AFREQ", "DFREQ", "NOTABLE",
        "EXPECTED", "ROW", "COLUMN", "TOTAL", "CHISQ", "GAMMA", "SOMERSD", "BTAU", "CTAU",
        "CORR", "ETA", "PHI", "CC", "KAPPA", "RISK", "RESID", "SRESID", "ASRESID", "BPROP",
        "ROUND", "A", "D", "ALL", "ENTER", "STEPWISE", "FORWARD", "BACKWARD", "FSTEP", "BSTEP",
        "VARIMAX", "QUARTIMAX", "ALPHA", "DURBIN", "TUKEY", "BONFERRONI", "TAMHANE", "GAMES", "DUNCAN",
        "ZSCORES", "PROFILE", "LOO", "BOXM", "CUT", "PIN", "POUT", "CIN",
        "LISTWISE", "PAIRWISE", "MEANSUB", "PRED", "ZPRED", "RESID", "ZRESID", "COOK", "LEVER",
        "PGROUP", "SCORES", "CLASS", "EQUAL", "SIZE", "ETASQ", "OPOWER", "ANOVA", "LINEARITY",
        "LOWEST", "HIGHEST", "THRU", "ELSE", "COPY", "SYSMIS", "RANDOM", "MT"
    )

    val subcommandSuggestions: Map<String, List<String>> = mapOf(
        "FREQUENCIES" to listOf("/VARIABLES=", "/BARCHART FREQ", "/BARCHART PERCENT", "/PIECHART", "/HISTOGRAM NORMAL", "/FORMAT=NOTABLE", "/ORDER=AVALUE", "/STATISTICS=MEAN MEDIAN STDDEV QUARTILES", "/NTILES=4", "/PERCENTILES=10 90"),
        "CROSSTABS" to listOf("/TABLES=", "/FORMAT=AVALUE TABLES", "/CELLS=COUNT EXPECTED ROW COLUMN TOTAL RESID ASRESID", "/STATISTICS=CHISQ PHI GAMMA BTAU CTAU CORR SOMERSD ETA KAPPA RISK"),
        "DESCRIPTIVES" to listOf("/VARIABLES=", "/SAVE", "/STATISTICS=MEAN STDDEV MIN MAX SEMEAN SKEWNESS KURTOSIS"),
        "EXAMINE" to listOf("VARIABLES=", "/PLOT BOXPLOT NPPLOT", "/STATISTICS=DESCRIPTIVES EXTREME MESTIMATORS"),
        "MEANS" to listOf("TABLES=", " BY ", "/CELLS=MEAN COUNT STDDEV MEDIAN", "/STATISTICS=ANOVA LINEARITY"),
        "T-TEST" to listOf("/TESTVAL=0", "GROUPS=", "PAIRS=", "/VARIABLES="),
        "ONEWAY" to listOf(" BY ", "/STATISTICS=DESCRIPTIVES HOMOGENEITY WELCH BROWNFORSYTHE", "/POSTHOC=TUKEY BONFERRONI TAMHANE GAMES DUNCAN"),
        "UNIANOVA" to listOf(" BY ", " WITH ", "/POSTHOC=TUKEY", "/PLOT=PROFILE", "/CRITERIA=ALPHA(.05)", "/PRINT=ETASQ OPOWER DESCRIPTIVE HOMOGENEITY"),
        "GLM" to listOf(" BY ", "/WSFACTOR=time 3", "/PRINT=DESCRIPTIVE ETASQ OPOWER HOMOGENEITY"),
        "CORRELATIONS" to listOf("/VARIABLES=", "/PRINT=TWOTAIL SIG"),
        "REGRESSION" to listOf("/STATISTICS=COEFF OUTS R ANOVA COLLIN CHANGE", "/DEPENDENT ", "/METHOD=ENTER ", "/METHOD=STEPWISE ", "/SAVE PRED ZPRED RESID ZRESID COOK LEVER"),
        "LOGISTIC" to listOf("REGRESSION VARIABLES ", "/METHOD=ENTER ", "/METHOD=FSTEP ", "/CRITERIA=PIN(.05) POUT(.10) CUT(.5)", "/SAVE=PRED PGROUP"),
        "DISCRIMINANT" to listOf("/GROUPS=", "/VARIABLES=", "/STATISTICS=MEAN UNIVF BOXM", "/CLASSIFY=NONMISSING POOLED LOO", "/SAVE=CLASS SCORES"),
        "FACTOR" to listOf("/VARIABLES ", "/CRITERIA MINEIGEN(1)", "/ROTATION VARIMAX", "/PLOT EIGEN", "/SAVE REG(ALL)"),
        "RELIABILITY" to listOf("/VARIABLES=", "/MODEL=ALPHA", "/SUMMARY=TOTAL"),
        "NPAR" to listOf("TESTS /CHISQUARE=", "TESTS /BINOMIAL=", "TESTS /RUNS(MEDIAN)=", "TESTS /K-S(NORMAL)=", "TESTS /M-W=", "TESTS /K-W=", "TESTS /WILCOXON=", "TESTS /SIGN=", "TESTS /MCNEMAR=", "TESTS /FRIEDMAN=", "TESTS /KENDALL=", "TESTS /COCHRAN="),
        "SORT" to listOf("CASES BY ", "VARIABLES BY NAME (A)."),
        "SPLIT" to listOf("FILE OFF.", "FILE LAYERED BY ", "FILE SEPARATE BY "),
        "WEIGHT" to listOf("BY ", "OFF."),
        "RECODE" to listOf(" (1=1) (2=2) INTO "),
        "AUTORECODE" to listOf("VARIABLES= /INTO "),
        "COUNT" to listOf(" = (1)."),
        "RANK" to listOf("VARIABLES= /RANK /PERCENT /NORMAL"),
        "SELECT" to listOf("IF (", "ALL."),
        "COMPUTE" to listOf(" = "),
        "IF" to listOf(" ( ) = "),
        "SET" to listOf("RNG=MT MTINDEX=20250101.", "RNG=RANDOM."),
        "AGGREGATE" to listOf("/OUTFILE=* /BREAK= /mean_x=MEAN(x)"),
        "SUMMARIZE" to listOf("/TABLES=", " BY ", "/FORMAT=LIST LIMIT(100)", "/CELLS=COUNT MEAN STDDEV MEDIAN MIN MAX"),
        "ALSCAL" to listOf("/VARIABLES=", "/SHAPE=SYMMETRIC", "/LEVEL=ORDINAL", "/CONDITION=MATRIX", "/CRITERIA=CONVERGE(.001) STRESSMIN(.005) ITER(30) DIM(2,2)"),
        "HILOGLINEAR" to listOf("/METHOD=BACKWARD", "/CRITERIA MAXSTEPS(20) P(.05) ITERATE(20) DELTA(.5)", "/PRINT=FREQ RESID ESTIM ASSOCIATION", "/DESIGN."),
        "GENLOG" to listOf(" WITH ", "/MODEL=POISSON", "/MODEL=MULTINOMIAL", "/PRINT=FREQ RESID ESTIM", "/DESIGN."),
        "LOGIT" to listOf(" BY ", " WITH ", "/MODEL=MULTINOMIAL", "/PRINT=FREQ RESID ESTIM", "/DESIGN."),
        "GRAPH" to listOf("/BAR(SIMPLE)=COUNT BY ", "/BAR(GROUPED)=COUNT BY ", "/HISTOGRAM(NORMAL)=", "/PIE=COUNT BY ", "/BOXPLOT=", "/LINE=", "/AREA=")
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
                val customPctList = mutableListOf<Double>()
                Regex("/NTILES\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toIntOrNull()?.let { nTile ->
                    if (nTile in 2..20) {
                        for (k in 1 until nTile) customPctList.add(k * 100.0 / nTile)
                    }
                }
                Regex("/PERCENTILES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { pStr ->
                    pStr.split(Regex("[\\s,]+")).mapNotNull { com.example.model.toLocalizedDoubleOrNull(it) }.forEach {
                        if (it in 0.1..99.9) customPctList.add(it)
                    }
                }
                val sortOrd = when {
                    upper.contains("DVALUE") -> FreqSortOrder.DESC_VALUE
                    upper.contains("AFREQ") -> FreqSortOrder.ASC_COUNT
                    upper.contains("DFREQ") -> FreqSortOrder.DESC_COUNT
                    else -> FreqSortOrder.ASC_VALUE
                }
                val cutPts = Regex("/NTILES\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..20 }
                val statsCfg = FrequenciesStatsConfig(
                    mean = statsSection.contains("MEAN") || statsSection.contains("ALL"),
                    median = statsSection.contains("MEDIAN") || statsSection.contains("ALL"),
                    mode = statsSection.contains("MODE") || statsSection.contains("ALL"),
                    stdDev = statsSection.contains("STDDEV") || statsSection.contains("ALL"),
                    variance = statsSection.contains("VARIANCE") || statsSection.contains("ALL"),
                    minimum = statsSection.contains("MIN") || statsSection.contains("ALL"),
                    maximum = statsSection.contains("MAX") || statsSection.contains("ALL"),
                    sum = statsSection.contains("SUM") || statsSection.contains("ALL"),
                    range = statsSection.contains("RANGE") || statsSection.contains("ALL"),
                    quartiles = statsSection.contains("QUARTILES") || statsSection.contains("ALL"),
                    seMean = statsSection.contains("SEMEAN") || statsSection.contains("ALL"),
                    skewness = statsSection.contains("SKEWNESS") || statsSection.contains("ALL"),
                    kurtosis = statsSection.contains("KURTOSIS") || statsSection.contains("ALL"),
                    cutPointsEqualGroups = cutPts,
                    valuesAreGroupMidpoints = upper.contains("/GROUPED"),
                    createApaStyleTables = upper.contains("APA"),
                    customPercentiles = customPctList.distinct().sorted(),
                    sortOrder = sortOrd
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
                val cellsPart = Regex("/CELLS\\s*=?\\s*([^/]+)", RegexOption.IGNORE_CASE).find(upper)?.groupValues?.get(1) ?: ""
                val statsPart = Regex("/STATISTICS\\s*=?\\s*([^/]+)", RegexOption.IGNORE_CASE).find(upper)?.groupValues?.get(1) ?: ""
                val hasStats = upper.contains("/STATISTICS")
                val hasAllStats = statsPart.contains("ALL")
                val alphaVal = com.example.model.toLocalizedDoubleOrNull(Regex("ALPHA\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))
                    ?: options.defaultAlpha
                val hideSmall = Regex("/HIDESMALL\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toIntOrNull()
                val cellsCfg = CrosstabsCellsConfig(
                    observedCount = cellsPart.contains("COUNT") || !upper.contains("/CELLS"),
                    expectedCount = cellsPart.contains("EXPECTED"),
                    rowPercent = cellsPart.contains("ROW"),
                    colPercent = cellsPart.contains("COLUMN"),
                    totalPercent = cellsPart.contains("TOTAL"),
                    includeChiSquare = statsPart.contains("CHISQ") || hasAllStats || !hasStats,
                    includePhiCramer = statsPart.contains("PHI") || hasAllStats,
                    includeContingency = statsPart.contains("CC") || hasAllStats,
                    includeLambda = statsPart.contains("LAMBDA") || hasAllStats,
                    includeUncertaintyCoeff = statsPart.contains("UC") || hasAllStats,
                    includeKappa = statsPart.contains("KAPPA") || hasAllStats,
                    includeRisk = statsPart.contains("RISK") || hasAllStats,
                    includeMcNemar = statsPart.contains("MCNEMAR") || hasAllStats,
                    includeCochranMantelHaenszel = statsPart.contains("CMH") || hasAllStats,
                    includeGamma = statsPart.contains("GAMMA") || hasAllStats,
                    includeSomersD = statsPart.contains("SOMERSD") || hasAllStats,
                    includeKendallTauB = statsPart.contains("BTAU") || hasAllStats,
                    includeKendallTauC = statsPart.contains("CTAU") || hasAllStats,
                    includeSpearman = statsPart.contains("CORR") || hasAllStats,
                    includeEta = statsPart.contains("ETA") || hasAllStats,
                    residualsUnstd = Regex("\\bRESID\\b").containsMatchIn(cellsPart),
                    residualsStd = cellsPart.contains("SRESID") && !cellsPart.contains("ASRESID") || Regex("\\bSRESID\\b").containsMatchIn(cellsPart),
                    residualsAdjStd = cellsPart.contains("ASRESID"),
                    compareColProps = cellsPart.contains("BPROP"),
                    displayClusteredBarCharts = upper.contains("/BARCHART"),
                    suppressTables = upper.contains("NOTABLES"),
                    createApaStyleTable = upper.contains("APA"),
                    hideSmallCountsLessThan = hideSmall,
                    alpha = alphaVal
                )
                if (rVar != null && cVar != null) {
                    val out = StatisticsEngine.runCrosstabs(dataset, rVar, cVar, lVar, cellsCfg, options, block.text)
                    SyntaxRunStepResult(dataset, out, "Ran CROSSTABS")
                } else {
                    SyntaxRunStepResult(dataset, OutputSection(title = "Syntax Warning", nodes = listOf(OutputNode.TextNode(title = "Crosstabs", body = "Could not resolve row/column variables in: $tablesPart"))), "Variable not found")
                }
            }

            upper.startsWith("SORT VARIABLES") -> {
                val byPart = raw.substringAfter("BY", "").trim()
                val tokens = byPart.split(Regex("\\s+")).filter { it.isNotBlank() }
                val critTok = tokens.firstOrNull().orEmpty().uppercase(Locale.US)
                val criterion = when {
                    critTok.startsWith("TYPE") -> VariableSortCriterion.TYPE
                    critTok.startsWith("WIDTH") -> VariableSortCriterion.WIDTH
                    critTok.startsWith("DEC") -> VariableSortCriterion.DECIMALS
                    critTok.startsWith("LAB") -> VariableSortCriterion.LABEL
                    critTok.startsWith("MEAS") -> VariableSortCriterion.MEASURE
                    critTok.startsWith("ALIGN") -> VariableSortCriterion.ALIGN
                    else -> VariableSortCriterion.NAME
                }
                val asc = !upper.contains("(D)")
                val updated = DataManagementEngine.sortVariables(dataset, criterion, asc)
                SyntaxRunStepResult(updated, OutputSection(title = "Sort Variables", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Sorted variables by ${criterion.label}")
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
                    activeFilterFlags = com.example.model.CompactFilterFlags.allTrue(dataset.cases.size)
                )
                SyntaxRunStepResult(updated, OutputSection(title = "Filter", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "All cases selected")
            }

            upper.startsWith("FILTER BY") -> {
                val fVar = raw.substringAfter("BY", "").trim().split(Regex("\\s+")).firstOrNull()?.let { dataset.getVariable(it)?.name }
                if (fVar != null) {
                    val (updated, _) = StatisticsEngine.applySelectCases(
                        dataset,
                        SelectCasesConfig(mode = SelectCasesMode.FILTER_VARIABLE, filterVarName = fVar)
                    )
                    SyntaxRunStepResult(updated, OutputSection(title = "Filter", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Filtered by $fVar")
                } else {
                    SyntaxRunStepResult(dataset, null, "Filter variable not found")
                }
            }

            upper.startsWith("SELECT IF") -> {
                val expr = raw.substringAfter("IF", "").trim().removeSurrounding("(", ")")
                val (updated, _) = StatisticsEngine.applySelectCases(
                    dataset,
                    SelectCasesConfig(mode = SelectCasesMode.IF_CONDITION, ifExpression = expr)
                )
                SyntaxRunStepResult(updated, OutputSection(title = "Select Cases", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Applied SELECT IF")
            }

            upper.startsWith("SAMPLE") -> {
                val spec = raw.substringAfter("SAMPLE", "").trim()
                val frac = com.example.model.toLocalizedDoubleOrNull(spec.substringBefore(" "))
                val updated = if (frac != null && !spec.contains("FROM", ignoreCase = true)) {
                    val pct = (frac * 100.0).toInt().coerceIn(1, 99)
                    StatisticsEngine.applySelectCases(dataset, SelectCasesConfig(mode = SelectCasesMode.RANDOM_SAMPLE, randomIsExact = false, randomApproxPercent = pct)).first
                } else {
                    val m = Regex("(\\d+)\\s+FROM\\s+(\\d+)", RegexOption.IGNORE_CASE).find(spec)
                    val cnt = m?.groupValues?.get(1)?.toIntOrNull() ?: 50
                    val frm = m?.groupValues?.get(2)?.toIntOrNull() ?: dataset.cases.size.coerceAtLeast(1)
                    StatisticsEngine.applySelectCases(dataset, SelectCasesConfig(mode = SelectCasesMode.RANDOM_SAMPLE, randomIsExact = true, randomExactCount = cnt, randomFromFirst = frm)).first
                }
                SyntaxRunStepResult(updated, OutputSection(title = "Sample", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Applied SAMPLE")
            }

            upper.startsWith("COMPUTE") -> {
                val assign = raw.substringAfter("COMPUTE", "").trim()
                val target = assign.substringBefore("=").trim()
                val expr = assign.substringAfter("=", "").trim()
                val updated = if (target.isNotBlank() && expr.isNotBlank()) {
                    val existingType = dataset.getVariable(target)?.type
                    val inferredType = existingType ?: run {
                        val compiled = ExpressionEvaluator.compile(expr, dataset)
                        val sampleRow = dataset.cases.firstOrNull() ?: emptyMap()
                        if (compiled.evaluate(sampleRow, 0) is ExprValue.Str) VariableType.STRING else VariableType.NUMERIC
                    }
                    StatisticsEngine.computeVariable(dataset, target, target, inferredType, expr)
                } else dataset
                SyntaxRunStepResult(updated, OutputSection(title = "Compute", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Computed $target")
            }

            upper.startsWith("IF") && Regex("^IF\\s*\\(", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> {
                val afterIf = raw.substringAfter("(", "")
                var depth = 1
                var closeIdx = -1
                for (i in afterIf.indices) {
                    when (afterIf[i]) {
                        '(' -> depth++
                        ')' -> {
                            depth--
                            if (depth == 0) { closeIdx = i; break }
                        }
                    }
                }
                if (closeIdx > 0) {
                    val cond = afterIf.substring(0, closeIdx).trim()
                    val assign = afterIf.substring(closeIdx + 1).trim()
                    val target = assign.substringBefore("=").trim()
                    val expr = assign.substringAfter("=", "").trim()
                    if (target.isNotBlank() && expr.isNotBlank()) {
                        val existingType = dataset.getVariable(target)?.type ?: VariableType.NUMERIC
                        val updated = StatisticsEngine.computeVariable(dataset, target, target, existingType, expr, ifCondition = cond)
                        SyntaxRunStepResult(updated, OutputSection(title = "Conditional Compute", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Applied IF ($cond) $target")
                    } else {
                        SyntaxRunStepResult(dataset, null, "Invalid IF assignment syntax")
                    }
                } else {
                    SyntaxRunStepResult(dataset, null, "Unmatched parentheses in IF command")
                }
            }

            upper.startsWith("COUNT") -> {
                val body = raw.substringAfter("COUNT", "").trim()
                val eqIdx = body.indexOf('=')
                if (eqIdx > 0) {
                    val target = body.substring(0, eqIdx).trim()
                    val rhs = body.substring(eqIdx + 1).trim()
                    val firstParen = rhs.indexOf('(')
                    val srcPart = if (firstParen > 0) rhs.substring(0, firstParen).trim() else rhs
                    val specPart = if (firstParen >= 0) rhs.substring(firstParen + 1).substringBeforeLast(')').trim() else "1"
                    val srcVars = srcPart.split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                    if (target.isNotBlank() && srcVars.isNotEmpty()) {
                        val res = ExtendedDataTransformEngine.runCountValuesWithinCases(
                            dataset = dataset,
                            targetVarName = target,
                            targetLabel = target,
                            sourceVars = srcVars,
                            valuesSpec = specPart,
                            options = options,
                            syntaxUsed = block.text
                        )
                        SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran COUNT $target")
                    } else {
                        SyntaxRunStepResult(dataset, null, "Invalid COUNT source variables")
                    }
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid COUNT syntax")
                }
            }

            upper.startsWith("AUTORECODE") -> {
                val srcVars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val intoVars = Regex("/INTO\\s*=??\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.trim()?.split(Regex("[\\s,]+"))?.filter { it.isNotBlank() }.orEmpty()
                val asc = !upper.contains("DESCENDING")
                val blankMissing = upper.contains("BLANK=MISSING")
                if (srcVars.isNotEmpty()) {
                    val res = ExtendedDataTransformEngine.runAutomaticRecode(
                        dataset = dataset,
                        sourceVarNames = srcVars,
                        targetVarNames = intoVars,
                        ascendingOrder = asc,
                        treatBlankStringAsMissing = blankMissing,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran AUTORECODE")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid AUTORECODE syntax")
                }
            }

            upper.startsWith("RANK") -> {
                val varPart = Regex("VARIABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1).orEmpty()
                val bySplit = varPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val vars = bySplit.getOrNull(0).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val byVar = bySplit.getOrNull(1)?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.let { dataset.getVariable(it)?.name }
                val asc = !upper.contains("(D)")
                val tieMode = when {
                    upper.contains("TIES=LOW") -> RankTieMode.LOW
                    upper.contains("TIES=HIGH") -> RankTieMode.HIGH
                    upper.contains("TIES=CONDENSE") -> RankTieMode.SEQUENTIAL
                    else -> RankTieMode.MEAN
                }
                val types = buildSet {
                    if (upper.contains("/RANK") || (!upper.contains("/PERCENT") && !upper.contains("/NORMAL"))) add(RankFunctionType.RANK)
                    if (upper.contains("/PERCENT")) add(RankFunctionType.FRACTIONAL_PERCENT)
                    if (upper.contains("/NORMAL")) add(RankFunctionType.NORMAL_BLOM)
                }
                val customTargets = buildMap<RankFunctionType, String> {
                    Regex("/RANK\\s+INTO\\s+(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let {
                        put(RankFunctionType.RANK, it)
                    }
                    Regex("/PERCENT\\s+INTO\\s+(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let {
                        put(RankFunctionType.FRACTIONAL_PERCENT, it)
                    }
                    Regex("/NORMAL\\s+INTO\\s+(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let {
                        put(RankFunctionType.NORMAL_BLOM, it)
                    }
                }
                if (vars.isNotEmpty()) {
                    val res = ExtendedDataTransformEngine.runRankCases(
                        dataset = dataset,
                        varNames = vars,
                        byVarName = byVar,
                        ascendingRank1Smallest = asc,
                        tieMode = tieMode,
                        rankTypes = types,
                        options = options,
                        syntaxUsed = block.text,
                        customTargetNames = customTargets
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran RANK")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid RANK syntax")
                }
            }

            upper.startsWith("SET") && (upper.contains("RNG=") || upper.contains("MTINDEX")) -> {
                val idxStr = Regex("MTINDEX\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                if (upper.contains("RNG=RANDOM")) {
                    SpssRandomState.useFixedSeed = false
                } else if (idxStr != null) {
                    SpssRandomState.useFixedSeed = true
                    SpssRandomState.seed = idxStr.toLongOrNull() ?: 2000000L
                }
                SyntaxRunStepResult(dataset, OutputSection(title = "Random Number State", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Updated RNG state")
            }

            upper.startsWith("RMV") -> {
                val method = when {
                    upper.contains("MEAN(") && !upper.contains("SMEAN(") -> MissingReplaceMethod.NEARBY_MEAN
                    upper.contains("MEDIAN(") -> MissingReplaceMethod.NEARBY_MEDIAN
                    upper.contains("LINT(") -> MissingReplaceMethod.LINEAR_INTERP
                    upper.contains("TREND(") -> MissingReplaceMethod.LINEAR_TREND
                    else -> MissingReplaceMethod.SERIES_MEAN
                }
                val insideParens = Regex("\\(([^)]+)\\)").findAll(raw).map { it.groupValues[1] }.toList()
                val srcVars = insideParens.flatMap { it.split(Regex("[\\s,]+")) }
                    .mapNotNull { tok -> tok.takeIf { it.toIntOrNull() == null }?.let { dataset.getVariable(it)?.name } }
                    .distinct()
                val span = if (upper.contains("ALL")) 0 else {
                    insideParens.flatMap { it.split(Regex("[\\s,]+")) }
                        .mapNotNull { com.example.model.toLocalizedIntOrNull(it) }.firstOrNull() ?: 2
                }
                if (srcVars.isNotEmpty()) {
                    val res = DataManagementEngine.replaceMissingValues(
                        dataset = dataset,
                        varNames = srcVars,
                        method = method,
                        span = span,
                        createNewVariables = true,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran RMV")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid RMV syntax")
                }
            }

            upper.startsWith("CREATE DUMMY") || upper.startsWith("DUMMY VARIABLES") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val root = Regex("/ROOTNAME\\s*=\\s*([^/\\s]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trim()
                    ?: "dummy"
                val refRaw = Regex("/REFERENCE\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trim().orEmpty()
                val (refMode, refVal) = when {
                    refRaw.equals("FIRST", true) -> ExtendedDataTransformEngine.DummyReferenceMode.OMIT_FIRST to ""
                    refRaw.equals("LAST", true) -> ExtendedDataTransformEngine.DummyReferenceMode.OMIT_LAST to ""
                    refRaw.isNotEmpty() -> ExtendedDataTransformEngine.DummyReferenceMode.OMIT_SPECIFIED to refRaw.trim('\'', '"')
                    else -> ExtendedDataTransformEngine.DummyReferenceMode.ALL_CATEGORIES to ""
                }
                if (vars.isNotEmpty()) {
                    val res = ExtendedDataTransformEngine.runCreateDummyVariables(
                        dataset = dataset,
                        sourceVars = vars,
                        rootNamesOrPrefix = root,
                        referenceMode = refMode,
                        referenceValue = refVal,
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Created dummy variables")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid CREATE DUMMY VARIABLES syntax")
                }
            }

            upper.startsWith("AGGREGATE") -> {
                val breakVars = Regex("/BREAK\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val fnMatches = Regex("(\\w+)\\s*\\(\\s*([^)]+)\\)", RegexOption.IGNORE_CASE).findAll(raw).toList()
                val funcs = buildSet {
                    fnMatches.forEach { m ->
                        when (m.groupValues[1].uppercase(Locale.US)) {
                            "MEAN" -> add(AggregateFunc.MEAN)
                            "MEDIAN" -> add(AggregateFunc.MEDIAN)
                            "SUM" -> add(AggregateFunc.SUM)
                            "SD" -> add(AggregateFunc.SD)
                            "MIN" -> add(AggregateFunc.MIN)
                            "MAX" -> add(AggregateFunc.MAX)
                            "N" -> add(AggregateFunc.N)
                        }
                    }
                }.ifEmpty { setOf(AggregateFunc.MEAN, AggregateFunc.N) }
                val sumVars = fnMatches.flatMap { it.groupValues[2].split(Regex("[\\s,]+")) }
                    .mapNotNull { dataset.getVariable(it)?.name }.distinct()
                if (sumVars.isNotEmpty()) {
                    val res = ExtendedDataTransformEngine.runAggregate(
                        dataset = dataset,
                        breakVars = breakVars,
                        summaryVars = sumVars,
                        functions = funcs,
                        replaceActiveDataset = upper.contains("OUTFILE=*"),
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran AGGREGATE")
                } else {
                    SyntaxRunStepResult(dataset, null, "Invalid AGGREGATE syntax")
                }
            }

            upper.startsWith("VARSTOCASES") || upper.startsWith("CASESTOVARS") -> {
                val isWideToLong = upper.startsWith("VARSTOCASES")
                val idVar = Regex("/ID\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.let { dataset.getVariable(it)?.name } ?: dataset.variables.firstOrNull()?.name.orEmpty()
                val wideVars = Regex("/MAKE\\s+\\S+\\s+FROM\\s+([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val idxVar = Regex("/INDEX\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1) ?: "TimeIndex"
                val valVar = Regex("/MAKE\\s+(\\S+)\\s+FROM", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1) ?: "MeasureValue"
                val res = ExtendedDataTransformEngine.runRestructure(
                    dataset = dataset,
                    mode = if (isWideToLong) RestructureMode.WIDE_TO_LONG else RestructureMode.LONG_TO_WIDE,
                    idVarName = idVar,
                    wideVars = wideVars,
                    longIndexVarName = idxVar,
                    longValueVarName = valVar,
                    options = options,
                    syntaxUsed = block.text
                )
                SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran ${block.commandName}")
            }

            upper.startsWith("VALIDATE DATA") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }.ifEmpty { dataset.variables.map { it.name } }
                val idVar = Regex("/ID\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val out = ExtendedDataTransformEngine.runValidateData(dataset, vars, idVar, 3.5, options, block.text)
                SyntaxRunStepResult(dataset, out, "Ran VALIDATE DATA")
            }

            upper.startsWith("FLIP") -> {
                val vars = extractVarsAfter(raw, "VARIABLES")
                    .ifEmpty { raw.substringAfter("FLIP", "").substringBefore("/").trim().split(Regex("[\\s,]+")) }
                    .mapNotNull { dataset.getVariable(it)?.name }
                    .ifEmpty { dataset.variables.map { it.name } }
                val newNamesVar = Regex("/NEWNAMES\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.let { dataset.getVariable(it)?.name }
                val updated = DataManagementEngine.transposeDataset(dataset, vars, newNamesVar)
                SyntaxRunStepResult(updated, OutputSection(title = "Transpose", nodes = listOf(OutputNode.LogNode(syntax = block.text))), "Transposed dataset")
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
                val fallbackVars = raw.substringAfter("=", "").substringBefore("/").trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                val xVar = byVars.getOrNull(0)?.let { dataset.getVariable(it)?.name }
                    ?: fallbackVars.getOrNull(0)?.let { dataset.getVariable(it)?.name }
                    ?: dataset.variables.firstOrNull()?.name
                val cVar = byVars.getOrNull(1)?.let { dataset.getVariable(it)?.name }
                val cType = when {
                    upper.contains("BOXPLOT") -> ChartType.BOXPLOT
                    upper.contains("AREA") -> ChartType.AREA
                    upper.contains("STACKED") -> ChartType.STACKED_BAR
                    upper.contains("HISTOGRAM") -> ChartType.HISTOGRAM
                    upper.contains("PIE") -> ChartType.PIE
                    upper.contains("LINE") -> ChartType.LINE
                    upper.contains("SCATTER") -> ChartType.SCATTER
                    cVar != null -> ChartType.CLUSTERED_BAR
                    else -> ChartType.SIMPLE_BAR
                }
                val errType = if (upper.contains("ERRORBAR")) ErrorBarType.CI_95 else ErrorBarType.NONE
                val spec = StatisticsEngine.buildChart(
                    dataset = dataset,
                    chartType = cType,
                    xVarName = xVar,
                    yVarName = null,
                    clusterVarName = cVar,
                    statistic = ChartStatistic.COUNT,
                    errorBarType = errType,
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
                val idVar = Regex("/ID\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val ciMatch = Regex("CINTERVAL\\s*[(\\s=]+([0-9.]+)", RegexOption.IGNORE_CASE).find(raw)
                val ciVal = com.example.model.toLocalizedDoubleOrNull(ciMatch?.groupValues?.get(1))?.let { (it / 100.0).coerceIn(0.5, 0.999) }
                val plotSec = upper.substringAfter("/PLOT", "")
                val hasPlotNone = plotSec.contains("NONE")
                val spreadMode = when {
                    upper.contains("SPREADLEVEL(1)") -> ExploreSpreadLevelMode.UNTRANSFORMED
                    upper.contains("SPREADLEVEL(") -> ExploreSpreadLevelMode.TRANSFORMED
                    upper.contains("SPREADLEVEL") -> ExploreSpreadLevelMode.POWER_ESTIMATION
                    else -> ExploreSpreadLevelMode.NONE
                }
                val spreadTf = when {
                    upper.contains("SPREADLEVEL(1/SQRT") -> ExploreTransformType.ONE_OVER_SQRT
                    upper.contains("SPREADLEVEL(POWER") || upper.contains("SPREADLEVEL(SQRT") -> ExploreTransformType.SQRT
                    upper.contains("SPREADLEVEL(RECIPROCAL") -> ExploreTransformType.RECIPROCAL
                    upper.contains("SPREADLEVEL(SQUARE") -> ExploreTransformType.SQUARE
                    upper.contains("SPREADLEVEL(CUBE") -> ExploreTransformType.CUBE
                    else -> ExploreTransformType.NATURAL_LOG
                }
                if (deps.isEmpty()) SyntaxRunStepResult(dataset, null, "No valid variables for EXAMINE")
                else SyntaxRunStepResult(
                    dataset,
                    InferentialAndScaleEngine.runExplore(
                        dataset = dataset,
                        depVarNames = deps,
                        factorVarName = fac,
                        includeDescriptives = !upper.contains("/STATISTICS") || upper.contains("DESCRIPTIVES") || upper.contains("ALL"),
                        includeNormality = !hasPlotNone && (!upper.contains("/PLOT") || upper.contains("NPPLOT")),
                        includeStemAndLeaf = !hasPlotNone && (!upper.contains("/PLOT") || upper.contains("STEMLEAF")),
                        includePlots = !hasPlotNone,
                        confidenceLevel = ciVal,
                        includeMEstimators = upper.contains("MESTIMATORS") || upper.contains("ALL"),
                        includeOutliers = upper.contains("EXTREME") || upper.contains("ALL"),
                        labelCasesVar = idVar,
                        displayMode = if (hasPlotNone) ExploreDisplayMode.STATISTICS else ExploreDisplayMode.BOTH,
                        includePercentiles = upper.contains("PERCENTILES") || upper.contains("ALL"),
                        boxplotMode = if (hasPlotNone) ExploreBoxplotMode.NONE else ExploreBoxplotMode.FACTOR_TOGETHER,
                        includeHistogram = !hasPlotNone && upper.contains("HISTOGRAM"),
                        spreadLevelMode = spreadMode,
                        spreadTransform = spreadTf,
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
                val mdl = when {
                    upper.contains("SPLIT") -> ReliabilityModel.SPLIT_HALF
                    upper.contains("GUTTMAN") -> ReliabilityModel.GUTTMAN
                    upper.contains("STRICT") -> ReliabilityModel.STRICT_PARALLEL
                    upper.contains("PARALLEL") -> ReliabilityModel.PARALLEL
                    else -> ReliabilityModel.ALPHA
                }
                val anovaMode = when {
                    upper.contains("FRIEDMAN") -> ReliabilityAnovaMode.FRIEDMAN
                    upper.contains("COCHRAN") -> ReliabilityAnovaMode.COCHRAN_Q
                    upper.contains("ANOVA") -> ReliabilityAnovaMode.F_TEST
                    else -> ReliabilityAnovaMode.NONE
                }
                val iccModel = when {
                    upper.contains("ONEWAY") -> IccModel.ONEWAY_RANDOM
                    upper.contains("TWOWAY_RANDOM") || upper.contains("RANDOM") -> IccModel.TWOWAY_RANDOM
                    else -> IccModel.TWOWAY_MIXED
                }
                val iccType = if (upper.contains("ABSOLUTE")) IccType.ABSOLUTE_AGREEMENT else IccType.CONSISTENCY
                val iccCin = Regex("CIN\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { com.example.model.toLocalizedDoubleOrNull(it) }
                val iccTestVal = Regex("TESTVAL\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let { com.example.model.toLocalizedDoubleOrNull(it) } ?: 0.0
                val scaleLabel = Regex("/SCALE\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trim('\'', '"', ' ')?.takeUnless { it.equals("ALL VARIABLES", true) }.orEmpty()
                if (vars.size < 2) SyntaxRunStepResult(dataset, null, "Need >=2 variables for RELIABILITY")
                else SyntaxRunStepResult(
                    dataset,
                    InferentialAndScaleEngine.runReliability(
                        dataset = dataset,
                        itemNames = vars,
                        model = mdl,
                        scaleIfDeleted = upper.contains("TOTAL") || !upper.contains("/SUMMARY"),
                        interItemCorr = upper.contains("CORR"),
                        summaryItemStats = upper.contains("/SUMMARY"),
                        alpha = iccCin?.let { (1.0 - it / 100.0).coerceIn(0.001, 0.5) },
                        includeIcc = upper.contains("/ICC"),
                        includeAnovaTable = anovaMode != ReliabilityAnovaMode.NONE,
                        scaleLabel = scaleLabel,
                        descriptivesItem = upper.contains("DESCRIPTIVES"),
                        descriptivesScale = upper.contains("SCALE") || !upper.contains("/STATISTICS"),
                        interItemCovariances = upper.contains("COV"),
                        summaryMeans = upper.contains("MEANS"),
                        summaryVariances = upper.contains("VARIANCE"),
                        summaryCovariances = upper.contains("/SUMMARY") && upper.contains("COV"),
                        summaryCorrelations = upper.contains("/SUMMARY") && upper.contains("CORR"),
                        anovaMode = anovaMode,
                        hotellingT2 = upper.contains("HOTELLING"),
                        tukeyAdditivity = upper.contains("TUKEY"),
                        iccModel = iccModel,
                        iccType = iccType,
                        iccTestValue = iccTestVal,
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
                        val esStd = when {
                            upper.contains("AVERAGE") || upper.contains("AVOID") || upper.contains("AVG") -> PairedEffectSizeStandardizer.AVERAGE_OF_VARIANCES
                            upper.contains("CORRECTED") -> PairedEffectSizeStandardizer.CORRECTED_SD_DIFFERENCE
                            else -> PairedEffectSizeStandardizer.SD_DIFFERENCE
                        }
                        if (pairs.isNotEmpty()) {
                            SyntaxRunStepResult(
                                dataset,
                                InferentialAndScaleEngine.runPairedSamplesTTest(
                                    dataset = dataset,
                                    pairs = pairs,
                                    confidenceLevel = ciVal,
                                    includeEffectSizes = !upper.contains("DISPLAY(FALSE)"),
                                    excludeListwise = if (upper.contains("/MISSING")) listwise else null,
                                    effectSizeStandardizer = esStd,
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
                    if (upper.contains("SIDAK")) add(PostHocMethod.SIDAK)
                    if (upper.contains("LSD")) add(PostHocMethod.LSD)
                    if (upper.contains("SCHEFFE")) add(PostHocMethod.SCHEFFE)
                    if (upper.contains("SNK")) add(PostHocMethod.SNK)
                    if (upper.contains("DUNCAN")) add(PostHocMethod.DUNCAN)
                    if (upper.contains("GAMES")) add(PostHocMethod.GAMES_HOWELL)
                    if (upper.contains("TAMHANE") || Regex("\\bT2\\b").containsMatchIn(upper)) add(PostHocMethod.TAMHANE_T2)
                    if (upper.contains("DUNNETT_T3") || Regex("\\bT3\\b").containsMatchIn(upper)) add(PostHocMethod.DUNNETT_T3)
                    if (upper.contains("DUNNETT_C") || Regex("\\bDUNNETTC\\b").containsMatchIn(upper)) add(PostHocMethod.DUNNETT_C)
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
                    if (upper.contains("DUNCAN")) add(PostHocMethod.DUNCAN)
                    if (upper.contains("GAMES")) add(PostHocMethod.GAMES_HOWELL)
                    if (upper.contains("TAMHANE") || Regex("\\bT2\\b").containsMatchIn(upper)) add(PostHocMethod.TAMHANE_T2)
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

            upper.startsWith("GLM") -> {
                val headerPart = raw.substringAfter("GLM").substringBefore("/").trim()
                val bySplit = headerPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val withSplit = bySplit.getOrNull(0).orEmpty().split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                val dvs = withSplit.getOrNull(0).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val covs = withSplit.getOrNull(1).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val factors = bySplit.getOrNull(1).orEmpty().substringBefore("WITH", bySplit.getOrNull(1).orEmpty())
                    .trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val alphaVal = com.example.model.toLocalizedDoubleOrNull(Regex("ALPHA\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))
                    ?: options.defaultAlpha
                val wsMatch = Regex("/WSFACTOR\\s*=\\s*(\\S+)", RegexOption.IGNORE_CASE).find(raw)
                when {
                    wsMatch != null && dvs.size >= 2 -> {
                        val wsName = wsMatch.groupValues[1]
                        val out = ClusterAndGlmEngine.runRepeatedMeasuresAnova(
                            dataset = dataset,
                            withinFactorName = wsName,
                            withinVars = dvs,
                            betweenFactorName = factors.firstOrNull(),
                            alpha = alphaVal,
                            includeDescriptives = true,
                            includeEffectSize = true,
                            includeObservedPower = true,
                            includePairwiseBonferroni = upper.contains("BONFERRONI") || upper.contains("EMMEANS"),
                            options = options,
                            syntaxUsed = block.text
                        )
                        SyntaxRunStepResult(dataset, out, "Ran GLM Repeated Measures")
                    }
                    dvs.size >= 2 && factors.isNotEmpty() -> {
                        val out = ClusterAndGlmEngine.runGlmMultivariate(
                            dataset = dataset,
                            depVars = dvs,
                            factorVarName = factors.first(),
                            alpha = alphaVal,
                            includeDescriptives = true,
                            includeEffectSize = true,
                            includeObservedPower = true,
                            includeHomogeneity = true,
                            options = options,
                            syntaxUsed = block.text
                        )
                        SyntaxRunStepResult(dataset, out, "Ran GLM Multivariate")
                    }
                    dvs.size == 1 && (factors.isNotEmpty() || covs.isNotEmpty()) -> {
                        val out = PsychStatsAdvancedEngine.runGlmUnivariate(
                            dataset = dataset,
                            depVarName = dvs.first(),
                            fixedFactorNames = factors,
                            covariateNames = covs,
                            alpha = alphaVal,
                            includeDescriptives = true,
                            includeHomogeneity = true,
                            includeEffectSize = true,
                            includeObservedPower = true,
                            includeParameterEstimates = true,
                            includeEmMeans = upper.contains("EMMEANS") || factors.isNotEmpty(),
                            postHocMethods = emptySet(),
                            includeProfilePlot = upper.contains("PROFILE") || factors.isNotEmpty(),
                            options = options,
                            syntaxUsed = block.text
                        )
                        SyntaxRunStepResult(dataset, out, "Ran GLM Univariate")
                    }
                    else -> SyntaxRunStepResult(dataset, null, "Invalid GLM syntax")
                }
            }

            upper.startsWith("CORRELATIONS") || upper.startsWith("NONPAR CORR") -> {
                val varBlock = Regex("VARIABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1).orEmpty()
                val withSplit = varBlock.split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                val vars = withSplit.getOrNull(0).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val withVars = withSplit.getOrNull(1).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val coefs = buildSet {
                    if (upper.contains("PEARSON") || (!upper.contains("SPEARMAN") && !upper.contains("KENDALL"))) add(CorrCoefficient.PEARSON)
                    if (upper.contains("SPEARMAN")) add(CorrCoefficient.SPEARMAN)
                    if (upper.contains("KENDALL")) add(CorrCoefficient.KENDALL)
                }
                val ciLvl = Regex("CILEVEL\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                    ?.let { com.example.model.toLocalizedDoubleOrNull(it) }?.let { if (it > 1.0) it / 100.0 else it }
                if ((withVars.isNotEmpty() && vars.isNotEmpty()) || vars.size >= 2) {
                    SyntaxRunStepResult(
                        dataset,
                        InferentialAndScaleEngine.runBivariateCorrelation(
                            dataset = dataset,
                            varNames = vars,
                            coefficients = coefs,
                            twoTailed = !upper.contains("ONETAIL"),
                            flagSignificant = !upper.contains("NOSIG"),
                            excludeListwise = if (upper.contains("LISTWISE")) true else null,
                            includeDescriptives = upper.contains("DESCRIPTIVES"),
                            includeCovariances = upper.contains("XPROD"),
                            showLowerTriangleOnly = upper.contains("LOWER"),
                            showDiagonal = !upper.contains("NODIAG"),
                            estimateConfidenceIntervals = upper.contains("/CI"),
                            ciLevel = ciLvl,
                            pearsonBiasAdjustment = upper.contains("BIAS"),
                            options = options,
                            syntaxUsed = block.text,
                            withVarNames = withVars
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
                val methRegex = Regex("/METHOD\\s*=\\s*(ENTER|STEPWISE|REMOVE|FORWARD|BACKWARD)\\s+([^/]+)", RegexOption.IGNORE_CASE)
                val matches = methRegex.findAll(raw).toList()
                val blocks = matches.map { m -> m.groupValues[2].trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name } }.filter { it.isNotEmpty() }
                val meth = when {
                    upper.contains("STEPWISE") -> RegressionMethod.STEPWISE
                    upper.contains("REMOVE") -> RegressionMethod.REMOVE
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
                val savePart = Regex("/SAVE\\s*=?\\s*([^/]+)", RegexOption.IGNORE_CASE).find(upper)?.groupValues?.get(1) ?: ""
                val saveCfg = LinearRegressionSaveConfig(
                    saveUnstdPred = Regex("\\bPRED\\b").containsMatchIn(savePart),
                    saveStdPred = savePart.contains("ZPRED"),
                    saveAdjPred = savePart.contains("ADJPRED"),
                    saveSeMeanPred = savePart.contains("SEPRED"),
                    saveUnstdResid = Regex("\\bRESID\\b").containsMatchIn(savePart),
                    saveStdResid = savePart.contains("ZRESID"),
                    saveStudentizedResid = savePart.contains("SRESID"),
                    saveDeletedResid = savePart.contains("DRESID"),
                    saveStudDeletedResid = savePart.contains("SDRESID"),
                    saveMahalanobis = savePart.contains("MAHAL"),
                    saveCooks = savePart.contains("COOK"),
                    saveLeverage = savePart.contains("LEVER"),
                    saveDfBeta = savePart.contains("DFBETA"),
                    saveSdfBeta = savePart.contains("SDBETA"),
                    saveDfFit = savePart.contains("DFFIT"),
                    saveSdfFit = savePart.contains("SDFIT")
                )
                if (dep != null && blocks.isNotEmpty()) {
                    val res = MultivariateAndRegressionEngine.runLinearRegressionWithSave(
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
                        includeResidualPlots = upper.contains("HIST") || upper.contains("SCATTERPLOT") || upper.contains("NORMPROB"),
                        includeCasewiseOutliers = upper.contains("CASEWISE"),
                        missingMode = missingMode,
                        saveConfig = saveCfg,
                        includeCovarianceMatrix = upper.contains("BCOV"),
                        includeCollinearityDiagnostics = upper.contains("COLLIN"),
                        includeScatterZresidZpred = upper.contains("SCATTERPLOT"),
                        includeHistPlot = upper.contains("HIST"),
                        includeNormalPpPlot = upper.contains("NORMPROB"),
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran REGRESSION")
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
                val extMethod = when {
                    upper.contains("/EXTRACTION PAF") || upper.contains("/EXTRACTION=PAF") -> FactorExtractionMethod.PAF
                    upper.contains("/EXTRACTION ML") || upper.contains("/EXTRACTION=ML") -> FactorExtractionMethod.ML
                    else -> FactorExtractionMethod.PCA
                }
                val analyzeMat = if (upper.contains("COVARIANCE")) FactorAnalyzeMatrix.COVARIANCE else FactorAnalyzeMatrix.CORRELATION
                val missMode = when {
                    upper.contains("PAIRWISE") -> FactorMissingMode.PAIRWISE
                    upper.contains("MEANSUB") -> FactorMissingMode.MEANSUB
                    else -> FactorMissingMode.LISTWISE
                }
                val scoreMethod = when {
                    upper.contains("BART") -> FactorScoreMethod.BARTLETT
                    Regex("\\bAR\\b").containsMatchIn(upper) -> FactorScoreMethod.ANDERSON_RUBIN
                    else -> FactorScoreMethod.REGRESSION
                }
                val selMatch = Regex("/SELECT\\s*=\\s*(\\S+)\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val selVar = selMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val selVal = selMatch?.groupValues?.get(2)?.trim()
                val fixN = com.example.model.toLocalizedIntOrNull(Regex("FACTORS\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1))
                val minEig = com.example.model.toLocalizedDoubleOrNull(Regex("MINEIGEN\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 1.0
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
                        includeDescriptives = upper.contains("UNIVARIATE"),
                        includeKmoBartlett = upper.contains("KMO") || !upper.contains("/PRINT"),
                        eigenCutoff = minEig,
                        saveFactorScores = saveScores,
                        extractionMethod = extMethod,
                        analyzeMatrix = analyzeMat,
                        includeLoadingPlot = upper.contains("/PLOT") && upper.contains("ROTATION"),
                        includeCorrCoefficients = upper.contains("CORRELATION"),
                        includeCorrSigLevels = upper.contains("SIG"),
                        includeDeterminant = upper.contains("DET"),
                        includeInverse = upper.contains("INV"),
                        includeReproduced = upper.contains("REPR"),
                        includeAntiImage = upper.contains("AIC"),
                        scoreMethod = scoreMethod,
                        displayFactorScoreMatrix = upper.contains("FSCORE"),
                        missingMode = missMode,
                        selectionVar = selVar,
                        selectionValue = selVal,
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
                    upper.contains("/BINOMIAL") -> {
                        val prop = com.example.model.toLocalizedDoubleOrNull(Regex("/BINOMIAL\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0.5
                        val eqPart = raw.substringAfter("/BINOMIAL", "").substringAfter("=", "").substringBefore("/").trim()
                        val cutM = Regex("\\(([^)]+)\\)").find(eqPart)?.groupValues?.get(1)
                        val cut = com.example.model.toLocalizedDoubleOrNull(cutM)
                        val vars = eqPart.substringBefore("(").trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty()) NonparametricAndSurvivalEngine.runBinomialTest(dataset, vars, cut, prop, options = options, syntaxUsed = block.text) else null
                    }
                    upper.contains("/RUNS") -> {
                        val cutMode = when {
                            upper.contains("MEAN") -> "Mean"
                            upper.contains("MODE") -> "Mode"
                            upper.contains("MEDIAN") -> "Median"
                            else -> "Custom"
                        }
                        val cutVal = if (cutMode == "Custom") com.example.model.toLocalizedDoubleOrNull(Regex("/RUNS\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) else null
                        val vars = raw.substringAfter("/RUNS", "").substringAfter("=", "").substringBefore("/").trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty()) NonparametricAndSurvivalEngine.runRunsTest(dataset, vars, cutMode, cutVal, options = options, syntaxUsed = block.text) else null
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
                    upper.contains("/K-W") || upper.contains("/MEDIAN") -> {
                        val kwKey = if (upper.contains("/K-W")) "/K-W" else "/MEDIAN"
                        val part = raw.substringAfter(kwKey).removePrefix("=").substringBefore("/").trim()
                        val byP = part.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                        val vars = byP.getOrNull(0)?.split(Regex("\\s+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val gv = byP.getOrNull(1)?.substringBefore("(")?.trim()?.let { dataset.getVariable(it)?.name }
                        if (vars.isNotEmpty() && gv != null) {
                            NonparametricAndSurvivalEngine.runKIndependentSamples(dataset, vars, gv, null, null, upper.contains("/K-W"), upper.contains("/MEDIAN"), options = options, syntaxUsed = block.text)
                        } else null
                    }
                    upper.contains("/WILCOXON") || upper.contains("/SIGN") || upper.contains("/MCNEMAR") -> {
                        val key = when {
                            upper.contains("/WILCOXON") -> "/WILCOXON"
                            upper.contains("/SIGN") -> "/SIGN"
                            else -> "/MCNEMAR"
                        }
                        val part = raw.substringAfter(key).removePrefix("=").substringBefore("/").trim()
                        val sides = part.split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                        val left = sides.getOrNull(0)?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val right = sides.getOrNull(1)?.trim()?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                        val pairs = left.zip(right)
                        if (pairs.isNotEmpty()) {
                            NonparametricAndSurvivalEngine.runTwoRelatedSamples(
                                dataset, pairs,
                                includeWilcoxon = upper.contains("/WILCOXON"),
                                includeSign = upper.contains("/SIGN"),
                                includeMcNemar = upper.contains("/MCNEMAR"),
                                options = options,
                                syntaxUsed = block.text
                            )
                        } else null
                    }
                    upper.contains("/FRIEDMAN") || upper.contains("/KENDALL") || upper.contains("/COCHRAN") -> {
                        val key = when {
                            upper.contains("/FRIEDMAN") -> "FRIEDMAN"
                            upper.contains("/KENDALL") -> "KENDALL"
                            else -> "COCHRAN"
                        }
                        val vars = extractVarsAfter(raw, key).mapNotNull { dataset.getVariable(it)?.name }
                        if (vars.size >= 2) {
                            NonparametricAndSurvivalEngine.runKRelatedSamples(
                                dataset, vars,
                                includeFriedman = upper.contains("/FRIEDMAN"),
                                includeKendallW = upper.contains("/KENDALL") || upper.contains("/FRIEDMAN"),
                                includeCochranQ = upper.contains("/COCHRAN"),
                                options = options,
                                syntaxUsed = block.text
                            )
                        } else null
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

            upper.startsWith("RATIO") -> {
                val ofMatch = Regex("(\\S+)\\s+WITH\\s+(\\S+)(?:\\s+BY\\s+(\\S+))?", RegexOption.IGNORE_CASE).find(raw.substringBefore("/"))
                val num = ofMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val den = ofMatch?.groupValues?.get(2)?.let { dataset.getVariable(it)?.name }
                val grp = ofMatch?.groupValues?.get(3)?.takeIf { it.isNotBlank() }?.let { dataset.getVariable(it)?.name }
                if (num != null && den != null) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runRatioStatistics(dataset, num, den, grp, 1.0 - options.defaultAlpha, options, block.text), "Ran RATIO")
                } else SyntaxRunStepResult(dataset, null, "Invalid RATIO syntax")
            }

            upper.startsWith("PROXIMITIES") -> {
                val vars = raw.substringAfter("PROXIMITIES", "").substringBefore("/").trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val target = if (upper.contains("VIEW=VARIABLE")) DistanceTarget.VARIABLES else DistanceTarget.CASES
                val measure = when {
                    upper.contains("SEUCLID") -> DistanceMeasure.SQUARED_EUCLIDEAN
                    upper.contains("CORR") -> DistanceMeasure.PEARSON_CORR
                    upper.contains("COSINE") -> DistanceMeasure.COSINE
                    upper.contains("CHEBYCHEV") || upper.contains("CHEBYSHEV") -> DistanceMeasure.CHEBYSHEV
                    else -> DistanceMeasure.EUCLIDEAN
                }
                if (vars.size >= 2) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runDistances(dataset, vars, target, measure, upper.contains("STANDARDIZE"), options, block.text), "Ran PROXIMITIES")
                } else SyntaxRunStepResult(dataset, null, "Need >=2 variables for PROXIMITIES")
            }

            upper.startsWith("CURVEFIT") -> {
                val main = extractVarsAfter(raw, "VARIABLES")
                val bySplit = raw.substringAfter("=", "").substringBefore("/").split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                val dep = (main.firstOrNull() ?: bySplit.getOrNull(0)?.trim())?.let { dataset.getVariable(it)?.name }
                val ind = bySplit.getOrNull(1)?.trim()?.split(Regex("[\\s,]+"))?.firstOrNull()?.let { dataset.getVariable(it)?.name }
                val models = buildSet {
                    if (upper.contains("LINEAR")) add(CurveModelType.LINEAR)
                    if (upper.contains("LOGARITHMIC")) add(CurveModelType.LOGARITHMIC)
                    if (upper.contains("INVERSE")) add(CurveModelType.INVERSE)
                    if (upper.contains("QUADRATIC")) add(CurveModelType.QUADRATIC)
                    if (upper.contains("CUBIC")) add(CurveModelType.CUBIC)
                    if (upper.contains("POWER")) add(CurveModelType.POWER)
                    if (upper.contains("EXPONENTIAL")) add(CurveModelType.EXPONENTIAL)
                }.ifEmpty { setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL) }
                if (dep != null) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runCurveEstimation(dataset, dep, ind, models, !upper.contains("NOPLOT"), options, block.text), "Ran CURVEFIT")
                } else SyntaxRunStepResult(dataset, null, "Invalid CURVEFIT syntax")
            }

            upper.startsWith("CLUSTER") -> {
                val vars = raw.substringAfter("CLUSTER", "").substringBefore("/").trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val k = com.example.model.toLocalizedIntOrNull(Regex("CLUSTER\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 3
                val linkage = when {
                    upper.contains("SINGLE") -> HierarchicalLinkage.NEAREST_NEIGHBOR
                    upper.contains("COMPLETE") -> HierarchicalLinkage.FURTHEST_NEIGHBOR
                    upper.contains("WARD") -> HierarchicalLinkage.WARD
                    else -> HierarchicalLinkage.BETWEEN_GROUPS
                }
                val dist = if (upper.contains("SEUCLID")) HierarchicalDistance.SQUARED_EUCLIDEAN else HierarchicalDistance.EUCLIDEAN
                if (vars.isNotEmpty()) {
                    val res = ExtendedProceduresEngine.runHierarchicalCluster(dataset, vars, k, linkage, dist, upper.contains("ZSCORE"), upper.contains("/SAVE"), options, block.text)
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran CLUSTER")
                } else SyntaxRunStepResult(dataset, null, "Invalid CLUSTER syntax")
            }

            upper.startsWith("SURVIVAL") -> {
                val main = Regex("TABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1) ?: ""
                val byP = main.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val tVar = byP.getOrNull(0)?.trim()?.let { dataset.getVariable(it)?.name }
                val fVar = byP.getOrNull(1)?.trim()?.let { dataset.getVariable(it)?.name }
                val sMatch = Regex("STATUS\\s*=\\s*(\\S+)\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val sVar = sMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val evVal = sMatch?.groupValues?.get(2)?.trim() ?: "1"
                val width = com.example.model.toLocalizedDoubleOrNull(Regex("INTERVALS\\s*=\\s*THRU\\s+\\S+\\s+BY\\s+(\\S+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 5.0
                if (tVar != null && sVar != null) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runLifeTables(dataset, tVar, sVar, evVal, fVar, width, options, block.text), "Ran SURVIVAL")
                } else SyntaxRunStepResult(dataset, null, "Invalid SURVIVAL syntax")
            }

            upper.startsWith("COXREG") -> {
                val tVar = raw.substringAfter("COXREG", "").substringBefore("/").trim().split(Regex("\\s+")).firstOrNull()?.let { dataset.getVariable(it)?.name }
                val sMatch = Regex("STATUS\\s*=\\s*(\\S+)\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val sVar = sMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val evVal = sMatch?.groupValues?.get(2)?.trim() ?: "1"
                val covs = extractVarsAfter(raw, "ENTER").ifEmpty {
                    Regex("/METHOD\\s*=\\s*\\S+\\s+([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.trim()?.split(Regex("[\\s,]+")).orEmpty()
                }.mapNotNull { dataset.getVariable(it)?.name }
                if (tVar != null && sVar != null && covs.isNotEmpty()) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runCoxRegression(dataset, tVar, sVar, evVal, covs, 1.0 - options.defaultAlpha, options, block.text), "Ran COXREG")
                } else SyntaxRunStepResult(dataset, null, "Invalid COXREG syntax")
            }

            upper.startsWith("ACF") -> {
                val vars = extractVarsAfter(raw, "VARIABLES")
                    .ifEmpty { raw.substringAfter("ACF", "").substringBefore("/").trim().split(Regex("[\\s,]+")) }
                    .mapNotNull { dataset.getVariable(it)?.name }
                val mxLag = com.example.model.toLocalizedIntOrNull(Regex("MXAUTO\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 16
                val diff = com.example.model.toLocalizedIntOrNull(Regex("DIFF\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)) ?: 0
                if (vars.isNotEmpty()) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runAutocorrelations(dataset, vars, mxLag, diff, options, block.text), "Ran ACF")
                } else SyntaxRunStepResult(dataset, null, "Invalid ACF syntax")
            }

            upper.startsWith("ROC") -> {
                val main = raw.substringAfter("ROC", "").substringBefore("/").trim()
                val byP = main.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val testVars = byP.getOrNull(0)?.split(Regex("[\\s,]+"))?.mapNotNull { dataset.getVariable(it)?.name }.orEmpty()
                val stMatch = Regex("(\\S+)\\(([^)]+)\\)").find(byP.getOrNull(1).orEmpty())
                val stVar = stMatch?.groupValues?.get(1)?.let { dataset.getVariable(it)?.name }
                val posVal = stMatch?.groupValues?.get(2)?.trim() ?: "1"
                if (testVars.isNotEmpty() && stVar != null) {
                    SyntaxRunStepResult(dataset, ExtendedProceduresEngine.runRocCurve(dataset, testVars, stVar, posVal, !upper.contains("SMALLER"), 1.0 - options.defaultAlpha, !upper.contains("NOREFERENCE"), upper.contains("COORDINATES"), options, block.text), "Ran ROC")
                } else SyntaxRunStepResult(dataset, null, "Invalid ROC syntax")
            }

            upper.startsWith("MULT RESPONSE") -> {
                val grpMatch = Regex("GROUPS\\s*=\\s*(\\$\\w+)\\s*[^(]*\\(([^)]+)\\)\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(raw)
                val setName = grpMatch?.groupValues?.get(1)
                    ?: Regex("(\\$\\w+)").find(raw)?.groupValues?.get(1) ?: "\$multset"
                val countedVal = grpMatch?.groupValues?.get(3)?.trim() ?: "1"
                val varsPart = Regex("GROUPS\\s*=\\s*\\$\\w+\\s+[^(]+", RegexOption.IGNORE_CASE).find(raw)?.value?.substringAfter(setName, "")?.trim().orEmpty()
                val setVars = varsPart.split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                    .ifEmpty { dataset.variables.take(3).map { it.name } }
                val tblMatch = Regex("/TABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                val groupVar = tblMatch?.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))?.getOrNull(1)?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.let { dataset.getVariable(it)?.name }
                val out = if (groupVar != null) {
                    NonparametricAndSurvivalEngine.runMultipleResponseCrosstabs(dataset, setName, setVars, true, countedVal, 1.0, 10.0, groupVar, options, block.text)
                } else {
                    NonparametricAndSurvivalEngine.runMultipleResponse(dataset, setName, setVars, true, countedVal, 1.0, 10.0, options, block.text)
                }
                SyntaxRunStepResult(dataset, out, "Ran MULT RESPONSE")
            }

            upper.startsWith("ANOMALY") -> {
                val vars = extractVarsAfter(raw, "VARIABLES")
                    .ifEmpty { raw.substringAfter("ANOMALY", "").substringBefore("/").trim().split(Regex("[\\s,]+")) }
                    .mapNotNull { dataset.getVariable(it)?.name }
                    .ifEmpty { dataset.variables.filter { it.type.isNumericLike }.map { it.name } }
                val res = DataManagementEngine.identifyUnusualCases(dataset, vars, 3, options, block.text)
                SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, "Ran ANOMALY")
            }

            upper.startsWith("SUMMARIZE") -> {
                val tblPart = Regex("TABLES\\s*=\\s*([^/]+)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1).orEmpty()
                val bySplit = tblPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val vars = bySplit.getOrNull(0).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val grps = bySplit.getOrNull(1).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val limitM = Regex("LIMIT\\s*\\(\\s*(\\d+)\\s*\\)", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toIntOrNull()
                if (vars.isNotEmpty()) {
                    SyntaxRunStepResult(
                        dataset,
                        CaseSummaryAndMdsEngine.runCaseSummaries(
                            dataset = dataset,
                            varNames = vars,
                            groupingVarNames = grps,
                            displayCases = !upper.contains("NOLIST"),
                            limitCases = limitM != null,
                            maxCasesLimit = limitM ?: 100,
                            showOnlyValidCases = upper.contains("VALIDLIST"),
                            showCaseNumbers = !upper.contains("NOCASENUM"),
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran SUMMARIZE"
                    )
                } else SyntaxRunStepResult(dataset, null, "Invalid SUMMARIZE syntax")
            }

            upper.startsWith("ALSCAL") -> {
                val vars = extractVarsAfter(raw, "VARIABLES").mapNotNull { dataset.getVariable(it)?.name }
                val lvl = when {
                    upper.contains("INTERVAL") -> MdsLevel.INTERVAL
                    upper.contains("RATIO") -> MdsLevel.RATIO
                    else -> MdsLevel.ORDINAL
                }
                val shp = if (upper.contains("ASYMMETRIC")) MdsShape.SQUARE_ASYMMETRIC else MdsShape.SQUARE_SYMMETRIC
                val distMode = if (upper.contains("/MEASURE")) MdsDistanceMode.CREATE_FROM_DATA else MdsDistanceMode.DATA_ARE_DISTANCES
                if (vars.size >= 2) {
                    SyntaxRunStepResult(
                        dataset,
                        CaseSummaryAndMdsEngine.runMdsAlscal(
                            dataset = dataset,
                            varNames = vars,
                            distanceMode = distMode,
                            shape = shp,
                            level = lvl,
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran ALSCAL"
                    )
                } else SyntaxRunStepResult(dataset, null, "Invalid ALSCAL syntax")
            }

            upper.startsWith("HILOGLINEAR") -> {
                val headPart = raw.substringAfter("HILOGLINEAR", "").substringBefore("/").trim()
                val bounds = mutableMapOf<String, Pair<Double?, Double?>>()
                val factors = Regex("([^\\s(]+)(?:\\s*\\(([^)]+)\\))?").findAll(headPart).mapNotNull { m ->
                    val vName = m.groupValues[1].trim()
                    val resolved = dataset.getVariable(vName)?.name ?: return@mapNotNull null
                    val rangeStr = m.groupValues[2].trim()
                    if (rangeStr.isNotEmpty()) {
                        val nums = rangeStr.split(Regex("[\\s,]+")).mapNotNull { com.example.model.toLocalizedDoubleOrNull(it) }
                        if (nums.size >= 2) bounds[resolved] = nums[0] to nums[1]
                    }
                    resolved
                }.toList()
                val mb = if (upper.contains("ENTER")) HilogModelBuilding.ENTER else HilogModelBuilding.BACKWARD
                if (factors.size in 2..5) {
                    SyntaxRunStepResult(
                        dataset,
                        LogLinearEngine.runHiloglinear(
                            dataset = dataset,
                            factorVarNames = factors,
                            factorBounds = bounds,
                            modelBuilding = mb,
                            options = options,
                            syntaxUsed = block.text
                        ),
                        "Ran HILOGLINEAR"
                    )
                } else SyntaxRunStepResult(dataset, null, "HILOGLINEAR requires 2 to 5 factors")
            }

            upper.startsWith("GENLOG") || upper.startsWith("LOGIT") -> {
                val isLogit = upper.startsWith("LOGIT")
                val headPart = raw.substringAfter(if (isLogit) "LOGIT" else "GENLOG", "").substringBefore("/").trim()
                val withSplit = headPart.split(Regex("\\s+WITH\\s+", RegexOption.IGNORE_CASE))
                val covs = withSplit.getOrNull(1).orEmpty().trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val mainPart = withSplit.getOrNull(0).orEmpty().trim()
                val bySplit = mainPart.split(Regex("\\s+BY\\s+", RegexOption.IGNORE_CASE))
                val depVar = if (isLogit && bySplit.size >= 2) dataset.getVariable(bySplit[0].trim())?.name else null
                val facs = (if (isLogit && bySplit.size >= 2) bySplit[1] else mainPart)
                    .trim().split(Regex("[\\s,]+")).mapNotNull { dataset.getVariable(it)?.name }
                val dist = if (upper.contains("MULTINOMIAL")) GenLogDistribution.MULTINOMIAL else GenLogDistribution.POISSON
                if (facs.isNotEmpty() && (!isLogit || depVar != null)) {
                    val res = LogLinearEngine.runGeneralOrLogitLoglinear(
                        dataset = dataset,
                        isLogitMode = isLogit,
                        dependentVarName = depVar,
                        factorVarNames = facs,
                        covariateVarNames = covs,
                        distribution = dist,
                        saveResiduals = upper.contains("/SAVE"),
                        options = options,
                        syntaxUsed = block.text
                    )
                    SyntaxRunStepResult(res.updatedDataset ?: dataset, res.section, if (isLogit) "Ran LOGIT" else "Ran GENLOG")
                } else SyntaxRunStepResult(dataset, null, "Invalid ${if (isLogit) "LOGIT" else "GENLOG"} syntax")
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
