package com.example

import com.example.engine.CorrCoefficient
import com.example.engine.CrosstabsCellsConfig
import com.example.engine.DataManagementEngine
import com.example.engine.ExploreBoxplotMode
import com.example.engine.ExploreDisplayMode
import com.example.engine.ExploreSpreadLevelMode
import com.example.engine.ExploreTransformType
import com.example.engine.ExtendedDataTransformEngine
import com.example.engine.FactorAnalyzeMatrix
import com.example.engine.FactorExtractionMethod
import com.example.engine.FactorMissingMode
import com.example.engine.FactorRotation
import com.example.engine.FactorScoreMethod
import com.example.engine.FrequenciesChartConfig
import com.example.engine.FrequenciesStatsConfig
import com.example.engine.IccModel
import com.example.engine.IccType
import com.example.engine.InferentialAndScaleEngine
import com.example.engine.LinearRegressionSaveConfig
import com.example.engine.MissingReplaceMethod
import com.example.engine.MultivariateAndRegressionEngine
import com.example.engine.PairedEffectSizeStandardizer
import com.example.engine.PostHocMethod
import com.example.engine.RegressionMethod
import com.example.engine.ReliabilityAnovaMode
import com.example.engine.ReliabilityModel
import com.example.engine.SpearmanCiMethod
import com.example.engine.StatisticsEngine
import com.example.engine.SyntaxEngine
import com.example.model.AppOptions
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.VariableDef
import com.example.model.VariableType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCh1To10EngineTest {

    private val defaultOpts = AppOptions(viewerShowLog = true)

    private fun buildRichDataset(): Dataset {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 6, 0, "Case ID", measure = MeasurementLevel.NOMINAL),
            VariableDef("gender", VariableType.NUMERIC, 4, 0, "Gender", measure = MeasurementLevel.NOMINAL),
            VariableDef("major", VariableType.NUMERIC, 4, 0, "Major Group", measure = MeasurementLevel.NOMINAL),
            VariableDef("x1", VariableType.NUMERIC, 8, 2, "Item 1", measure = MeasurementLevel.SCALE),
            VariableDef("x2", VariableType.NUMERIC, 8, 2, "Item 2", measure = MeasurementLevel.SCALE),
            VariableDef("x3", VariableType.NUMERIC, 8, 2, "Item 3", measure = MeasurementLevel.SCALE),
            VariableDef("x4", VariableType.NUMERIC, 8, 2, "Item 4", measure = MeasurementLevel.SCALE),
            VariableDef("y", VariableType.NUMERIC, 8, 2, "Outcome Y", measure = MeasurementLevel.SCALE),
            VariableDef("pre", VariableType.NUMERIC, 8, 2, "Pre Score", measure = MeasurementLevel.SCALE),
            VariableDef("post", VariableType.NUMERIC, 8, 2, "Post Score", measure = MeasurementLevel.SCALE),
            VariableDef("series_miss", VariableType.NUMERIC, 8, 2, "Series With Missing", measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val rows = listOf(
            arrayOf("1", "1", "1", "2.0", "2.2", "5.1", "5.0", "51.0", "40.0", "48.0", "10.0"),
            arrayOf("2", "1", "1", "2.5", "2.7", "5.4", "5.2", "54.0", "42.0", "49.0", ""),
            arrayOf("3", "1", "1", "3.0", "3.1", "5.8", "5.5", "57.0", "44.0", "52.0", "20.0"),
            arrayOf("4", "1", "2", "4.0", "4.2", "6.2", "6.1", "62.0", "47.0", "56.0", "25.0"),
            arrayOf("5", "1", "2", "4.5", "4.4", "6.5", "6.4", "66.0", "49.0", "58.0", ""),
            arrayOf("6", "2", "2", "5.2", "5.0", "7.0", "7.1", "71.0", "52.0", "62.0", "35.0"),
            arrayOf("7", "2", "2", "5.8", "5.9", "7.4", "7.3", "74.0", "55.0", "65.0", "40.0"),
            arrayOf("8", "2", "3", "6.5", "6.3", "8.0", "8.1", "80.0", "58.0", "70.0", "45.0"),
            arrayOf("9", "2", "3", "7.1", "7.2", "8.6", "8.4", "86.0", "61.0", "73.0", "50.0"),
            arrayOf("10", "2", "3", "8.0", "7.9", "9.1", "9.0", "91.0", "64.0", "78.0", "55.0"),
            arrayOf("11", "1", "3", "8.4", "8.2", "9.4", "9.2", "93.0", "66.0", "80.0", "60.0"),
            arrayOf("12", "2", "1", "3.2", "3.0", "5.9", "5.7", "59.0", "45.0", "53.0", "65.0")
        )
        return Dataset(
            id = "ch1_10_ds",
            name = "BookCh1To10",
            fileName = "BookCh1To10.sav",
            variables = vars,
            cases = rows.map { CompactRowMap(idx, it) }
        )
    }

    @Test
    fun `ch1 explore produces percentiles hinges extremes qq histogram 4-row levene and spread-vs-level`() {
        val ds = buildRichDataset()
        val sec = InferentialAndScaleEngine.runExplore(
            dataset = ds,
            depVarNames = listOf("y"),
            factorVarName = "major",
            includeDescriptives = true,
            includeNormality = true,
            includeStemAndLeaf = true,
            includePlots = true,
            confidenceLevel = 0.95,
            includeMEstimators = true,
            includeOutliers = true,
            labelCasesVar = "id",
            displayMode = ExploreDisplayMode.BOTH,
            includePercentiles = true,
            boxplotMode = ExploreBoxplotMode.FACTOR_TOGETHER,
            includeHistogram = true,
            spreadLevelMode = ExploreSpreadLevelMode.POWER_ESTIMATION,
            spreadTransform = ExploreTransformType.NATURAL_LOG,
            options = defaultOpts,
            syntaxUsed = "EXAMINE VARIABLES=y BY major."
        )
        val labels = sec.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(labels.any { it.contains("Percentiles") })
        assertTrue(labels.any { it.contains("Extreme Values") })
        assertTrue(labels.any { it.contains("Homogeneity of Variance") })
        assertTrue(labels.any { it.contains("Spread-versus-Level") })

        val leveneTable = sec.nodes.filterIsInstance<OutputNode.PivotTableNode>()
            .first { it.label.contains("Homogeneity of Variance") }
        assertEquals(4, leveneTable.records.size)

        val charts = sec.nodes.filterIsInstance<OutputNode.ChartNode>().map { it.chartSpec.chartType }
        assertTrue(ChartType.BOXPLOT in charts)
        assertTrue(ChartType.HISTOGRAM in charts)
        assertTrue(ChartType.QQ_PLOT in charts)
        assertTrue(ChartType.SCATTER in charts)
    }

    @Test
    fun `ch2 create dummy variables and replace missing with custom prefix and all span work`() {
        val ds = buildRichDataset()
        val dummyRes = ExtendedDataTransformEngine.runCreateDummyVariables(
            dataset = ds,
            sourceVars = listOf("major"),
            rootNamesOrPrefix = "maj_d",
            referenceMode = ExtendedDataTransformEngine.DummyReferenceMode.OMIT_FIRST,
            referenceValue = "",
            options = defaultOpts,
            syntaxUsed = "CREATE DUMMY VARIABLES /VARIABLES=major /ROOTNAME=maj_d /REFERENCE=FIRST."
        )
        val outDs = dummyRes.updatedDataset!!
        // major has 3 categories (1,2,3); omitting first leaves 2 dummy columns
        val dummyCols = outDs.variables.filter { it.name.startsWith("maj_d_") }
        assertEquals(2, dummyCols.size)
        assertEquals("0", outDs.cases[0][dummyCols[0].name])
        assertEquals("1", outDs.cases[3][dummyCols[0].name])

        val rmvRes = DataManagementEngine.replaceMissingValues(
            dataset = outDs,
            varNames = listOf("series_miss"),
            method = MissingReplaceMethod.NEARBY_MEAN,
            span = 0, // All
            createNewVariables = true,
            options = defaultOpts,
            syntaxUsed = "RMV /clean_ser=MEAN(series_miss, ALL).",
            customNamePrefix = "clean_ser"
        )
        val rmvDs = rmvRes.updatedDataset!!
        assertTrue(rmvDs.variables.any { it.name == "clean_ser" })
        assertFalse(rmvDs.cases[1]["clean_ser"].isNullOrBlank())
    }

    @Test
    fun `ch3 reliability supports guttman friedman cochran hotelling tukey and icc`() {
        val ds = buildRichDataset()
        val sec = InferentialAndScaleEngine.runReliability(
            dataset = ds,
            itemNames = listOf("x1", "x2", "x3", "x4"),
            model = ReliabilityModel.GUTTMAN,
            scaleIfDeleted = true,
            interItemCorr = true,
            summaryItemStats = true,
            alpha = 0.05,
            includeIcc = true,
            includeAnovaTable = true,
            scaleLabel = "Academic Scale",
            descriptivesItem = true,
            descriptivesScale = true,
            interItemCovariances = true,
            summaryMeans = true,
            summaryVariances = true,
            summaryCovariances = true,
            summaryCorrelations = true,
            anovaMode = ReliabilityAnovaMode.FRIEDMAN,
            hotellingT2 = true,
            tukeyAdditivity = true,
            iccModel = IccModel.TWOWAY_MIXED,
            iccType = IccType.ABSOLUTE_AGREEMENT,
            iccTestValue = 0.0,
            options = defaultOpts,
            syntaxUsed = "RELIABILITY /VARIABLES=x1 x2 x3 x4 /MODEL=GUTTMAN."
        )
        val nodes = sec.nodes.filterIsInstance<OutputNode.PivotTableNode>()
        val labels = nodes.map { it.label }
        val titles = nodes.map { it.title }
        assertTrue(labels.any { it.contains("Reliability Statistics") })
        assertTrue(labels.any { it.contains("Hotelling") })
        assertTrue(titles.any { it.contains("ANOVA with Friedman") || it.contains("Tukey") })
        assertTrue(labels.any { it.contains("Intraclass Correlation") })
    }

    @Test
    fun `ch4 frequencies and ch7 crosstabs advanced options work`() {
        val ds = buildRichDataset()
        val freqSec = StatisticsEngine.runFrequencies(
            dataset = ds,
            variableNames = listOf("y"),
            displayFrequencyTables = true,
            statsConfig = FrequenciesStatsConfig(
                mean = true,
                cutPointsEqualGroups = 4,
                valuesAreGroupMidpoints = true,
                createApaStyleTables = true
            ),
            chartConfig = FrequenciesChartConfig(),
            options = defaultOpts,
            syntaxUsed = "FREQUENCIES VARIABLES=y /NTILES=4 /GROUPED=y /STYLE=APA."
        )
        assertTrue(freqSec.nodes.filterIsInstance<OutputNode.PivotTableNode>().isNotEmpty())

        val crossSec = StatisticsEngine.runCrosstabs(
            dataset = ds,
            rowVarName = "gender",
            colVarName = "major",
            layerVarName = null,
            cells = CrosstabsCellsConfig(
                observedCount = true,
                includeChiSquare = true,
                includeLambda = true,
                includeUncertaintyCoeff = true,
                includeMcNemar = true,
                includeCochranMantelHaenszel = true,
                displayClusteredBarCharts = true,
                suppressTables = false,
                createApaStyleTable = true,
                hideSmallCountsLessThan = 2
            ),
            options = defaultOpts,
            syntaxUsed = "CROSSTABS /TABLES=gender BY major /STATISTICS=CHISQ LAMBDA UC MCNEMAR CMH."
        )
        val labels = crossSec.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(labels.any { it.contains("Directional Measures") })
        assertTrue(crossSec.nodes.filterIsInstance<OutputNode.ChartNode>().isNotEmpty())
    }

    @Test
    fun `ch5 paired t standardizers and ch6 oneway posthoc 4-row levene and omega random work`() {
        val ds = buildRichDataset()
        val pt = InferentialAndScaleEngine.runPairedSamplesTTest(
            dataset = ds,
            pairs = listOf("pre" to "post"),
            confidenceLevel = 0.95,
            includeEffectSizes = true,
            excludeListwise = true,
            effectSizeStandardizer = PairedEffectSizeStandardizer.AVERAGE_OF_VARIANCES,
            options = defaultOpts,
            syntaxUsed = "T-TEST PAIRS=pre WITH post (PAIRED)."
        )
        assertTrue(pt.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Effect Sizes") })

        val aov = InferentialAndScaleEngine.runOneWayAnova(
            dataset = ds,
            dependentVars = listOf("y"),
            factorVarName = "major",
            includeDescriptives = true,
            includeHomogeneity = true,
            includeWelch = true,
            postHocMethods = setOf(
                PostHocMethod.SIDAK,
                PostHocMethod.SNK,
                PostHocMethod.DUNNETT_T3,
                PostHocMethod.DUNNETT_C
            ),
            confidenceLevel = 0.95,
            includeBrownForsythe = true,
            includeMeansPlot = true,
            includeEffectSize = true,
            options = defaultOpts,
            syntaxUsed = "ONEWAY y BY major."
        )
        val levene = aov.nodes.filterIsInstance<OutputNode.PivotTableNode>()
            .first { it.label.contains("Homogeneity of Variance") }
        assertEquals(4, levene.records.size)
        val esTable = aov.nodes.filterIsInstance<OutputNode.PivotTableNode>()
            .first { it.label.contains("ANOVA Effect Sizes") }
        assertTrue(esTable.records.any { (it.dimensions["Effect Size"] ?: "").contains("Random") })
    }

    @Test
    fun `ch8 bivariate corr lower triangle and CIs plus ch9 factor PAF-ML-Oblimin-Promax and ch10 reg 16 saves work`() {
        val ds = buildRichDataset()
        val corr = InferentialAndScaleEngine.runBivariateCorrelation(
            dataset = ds,
            varNames = listOf("x1", "x2", "x3", "y"),
            coefficients = setOf(CorrCoefficient.PEARSON, CorrCoefficient.SPEARMAN),
            twoTailed = true,
            flagSignificant = true,
            alpha = 0.05,
            showLowerTriangleOnly = true,
            showDiagonal = false,
            estimateConfidenceIntervals = true,
            ciLevel = 0.95,
            pearsonBiasAdjustment = true,
            spearmanCiMethod = SpearmanCiMethod.BONETT_WRIGHT,
            options = defaultOpts,
            syntaxUsed = "CORRELATIONS /VARIABLES=x1 x2 x3 y /CI."
        )
        val corrLabels = corr.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(corrLabels.any { it.contains("Confidence Intervals") })

        val fa = MultivariateAndRegressionEngine.runFactorAnalysisWithSave(
            dataset = ds,
            varNames = listOf("x1", "x2", "x3", "x4", "y"),
            fixedFactors = 2,
            rotation = FactorRotation.OBLIMIN,
            suppressBelow = 0.2,
            sortBySize = true,
            includeScreePlot = true,
            includeDescriptives = true,
            includeKmoBartlett = true,
            saveFactorScores = true,
            extractionMethod = FactorExtractionMethod.ML,
            analyzeMatrix = FactorAnalyzeMatrix.CORRELATION,
            includeLoadingPlot = true,
            includeCorrCoefficients = true,
            includeCorrSigLevels = true,
            includeDeterminant = true,
            includeInverse = true,
            includeReproduced = true,
            includeAntiImage = true,
            scoreMethod = FactorScoreMethod.BARTLETT,
            displayFactorScoreMatrix = true,
            missingMode = FactorMissingMode.MEANSUB,
            options = defaultOpts,
            syntaxUsed = "FACTOR /VARIABLES x1 x2 x3 x4 /EXTRACTION ML /ROTATION OBLIMIN."
        )
        val faNodes = fa.section.nodes.filterIsInstance<OutputNode.PivotTableNode>()
        val faLabels = faNodes.map { it.label }
        val faTitles = faNodes.map { it.title }
        assertTrue(faLabels.any { it.contains("Goodness-of-fit") })
        assertTrue(faLabels.any { it.contains("Pattern Matrix") })
        assertTrue(faLabels.any { it.contains("Structure Matrix") })
        assertTrue(faLabels.any { it.contains("Factor Correlation Matrix") })
        assertTrue(faLabels.any { it.contains("Anti-image") })
        assertTrue(faTitles.any { it.contains("Factor Score Coefficient Matrix") })
        assertTrue(fa.updatedDataset!!.variables.any { it.name == "FAC1_1" })

        val fullSave = LinearRegressionSaveConfig(
            saveUnstdPred = true,
            saveStdPred = true,
            saveAdjPred = true,
            saveSeMeanPred = true,
            saveUnstdResid = true,
            saveStdResid = true,
            saveStudentizedResid = true,
            saveDeletedResid = true,
            saveStudDeletedResid = true,
            saveMahalanobis = true,
            saveCooks = true,
            saveLeverage = true,
            saveDfBeta = true,
            saveSdfBeta = true,
            saveDfFit = true,
            saveSdfFit = true
        )
        val reg = MultivariateAndRegressionEngine.runLinearRegressionWithSave(
            dataset = ds,
            depVarName = "y",
            blocks = listOf(listOf("x1", "x3")),
            method = RegressionMethod.ENTER,
            includeCollinearity = true,
            includeDurbinWatson = true,
            includeR2Change = true,
            includeConfidenceIntervals = true,
            saveConfig = fullSave,
            caseLabelsVar = "id",
            includeModelFit = true,
            includeEstimates = true,
            includeCovarianceMatrix = true,
            includeCollinearityDiagnostics = true,
            includeScatterZresidZpred = true,
            includeHistPlot = true,
            includeNormalPpPlot = true,
            options = defaultOpts,
            syntaxUsed = "REGRESSION /DEPENDENT y /METHOD=ENTER x1 x3."
        )
        val regDs = reg.updatedDataset!!
        listOf("PRE_1", "ZPR_1", "ADJ_1", "SEP_1", "RES_1", "ZRE_1", "SRE_1", "DRE_1", "SDR_1", "MAH_1", "COO_1", "LEV_1", "DFF_1", "SDF_1")
            .forEach { col -> assertTrue("Missing $col", regDs.variables.any { it.name == col }) }
        val regLabels = reg.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(regLabels.any { it.contains("Collinearity Diagnostics") })
        assertTrue(regLabels.any { it.contains("Coefficient Correlations") })
        val allText = reg.section.nodes.filterIsInstance<OutputNode.PivotTableNode>()
            .flatMap { t -> t.records.flatMap { it.metrics.values } }
        assertFalse("Must never output -0 or -0.000", allText.any { it == "-0" || it == "-0.0" || it == "-0.00" || it == "-0.000" })
    }

    @Test
    fun `syntax engine executes new book commands cleanly`() {
        val ds = buildRichDataset()
        val script = """
            CREATE DUMMY VARIABLES /VARIABLES=major /ROOTNAME=dm /REFERENCE=LAST.
            EXAMINE VARIABLES=y BY major /PLOT HISTOGRAM NPPLOT SPREADLEVEL /STATISTICS DESCRIPTIVES PERCENTILES EXTREME /CINTERVAL 95.
            RELIABILITY /VARIABLES=x1 x2 x3 x4 /MODEL=GUTTMAN /STATISTICS=DESCRIPTIVES SCALE CORR COV HOTELLING TUKEY FRIEDMAN /ICC=MODEL(TWOWAY_MIXED) TYPE(CONSISTENCY) CIN(95) TESTVAL(0).
            CORRELATIONS /VARIABLES=x1 x2 y /PRINT=TWOTAIL SIG PEARSON SPEARMAN LOWER NODIAG /CI CILEVEL(95).
            FACTOR /VARIABLES x1 x2 x3 x4 /EXTRACTION PAF /ROTATION PROMAX /PRINT KMO CORRELATION DET INV REPR AIC FSCORE /SAVE BART(ALL).
        """.trimIndent()
        val blocks = SyntaxEngine.parseCommandBlocks(script)
        assertEquals(5, blocks.size)
        var curDs = ds
        var sections = 0
        for (b in blocks) {
            val res = SyntaxEngine.executeBlock(b, curDs, defaultOpts)
            curDs = res.updatedDataset
            if (res.newOutputSection != null) sections++
        }
        assertEquals(5, sections)
        assertTrue(curDs.variables.any { it.name.startsWith("dm_") })
        assertTrue(curDs.variables.any { it.name == "FAC1_1" })
    }
}
