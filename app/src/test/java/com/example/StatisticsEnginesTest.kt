package com.example

import com.example.engine.CorrCoefficient
import com.example.engine.ClusterAndGlmEngine
import com.example.engine.DataManagementEngine
import com.example.engine.FactorRotation
import com.example.engine.InferentialAndScaleEngine
import com.example.engine.MissingReplaceMethod
import com.example.engine.MultivariateAndRegressionEngine
import com.example.engine.NonlinearPreset
import com.example.engine.NonparametricAndSurvivalEngine
import com.example.engine.PostHocMethod
import com.example.engine.ProbabilityDistributions
import com.example.engine.RegressionMethod
import com.example.engine.ReliabilityModel
import com.example.engine.SyntaxEngine
import com.example.engine.TwoStepCriterion
import com.example.engine.TwoStepDistance
import com.example.engine.VariableSortCriterion
import com.example.i18n.EnglishStrings
import com.example.i18n.PersianStrings
import com.example.model.AppOptions
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.VariableDef
import com.example.model.VariableType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsEnginesTest {

    private val defaultOpts = AppOptions(viewerShowLog = false)

    private fun buildNumericDataset(): Dataset {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 6, 0, "Participant ID", measure = MeasurementLevel.NOMINAL),
            VariableDef("grp", VariableType.NUMERIC, 4, 0, "Treatment Group", measure = MeasurementLevel.NOMINAL),
            VariableDef("grp3", VariableType.NUMERIC, 4, 0, "Three-Level Group", measure = MeasurementLevel.NOMINAL),
            VariableDef("x1", VariableType.NUMERIC, 8, 2, "Study Hours", measure = MeasurementLevel.SCALE),
            VariableDef("x2", VariableType.NUMERIC, 8, 2, "Motivation", measure = MeasurementLevel.SCALE),
            VariableDef("m", VariableType.NUMERIC, 8, 2, "Self Efficacy", measure = MeasurementLevel.SCALE),
            VariableDef("y1", VariableType.NUMERIC, 8, 2, "Exam Score", measure = MeasurementLevel.SCALE),
            VariableDef("y2", VariableType.NUMERIC, 8, 2, "Project Score", measure = MeasurementLevel.SCALE),
            VariableDef("t1", VariableType.NUMERIC, 8, 2, "Pre Score", measure = MeasurementLevel.SCALE),
            VariableDef("t2", VariableType.NUMERIC, 8, 2, "Mid Score", measure = MeasurementLevel.SCALE),
            VariableDef("t3", VariableType.NUMERIC, 8, 2, "Post Score", measure = MeasurementLevel.SCALE),
            VariableDef("time", VariableType.NUMERIC, 8, 1, "Follow-up Time", measure = MeasurementLevel.SCALE),
            VariableDef("status", VariableType.NUMERIC, 4, 0, "Event Status", measure = MeasurementLevel.NOMINAL),
            VariableDef("mr1", VariableType.NUMERIC, 4, 0, "Choice 1", measure = MeasurementLevel.NOMINAL),
            VariableDef("mr2", VariableType.NUMERIC, 4, 0, "Choice 2", measure = MeasurementLevel.NOMINAL)
        )
        val colIdx = CompactRowMap.buildIndex(vars.map { it.name })
        val rawRows = listOf(
            arrayOf("1", "1", "1", "2.0", "10.0", "4.0", "52.0", "55.0", "40.0", "45.0", "52.0", "4.0", "1", "1", "0"),
            arrayOf("2", "1", "1", "3.0", "12.0", "5.5", "58.0", "60.0", "42.0", "49.0", "57.0", "7.0", "1", "1", "1"),
            arrayOf("3", "1", "1", "4.0", "11.0", "6.2", "61.0", "64.0", "44.0", "50.0", "60.0", "10.0", "0", "0", "1"),
            arrayOf("4", "1", "2", "5.0", "14.0", "7.8", "68.0", "70.0", "48.0", "55.0", "66.0", "12.0", "1", "1", "1"),
            arrayOf("5", "1", "2", "6.0", "15.0", "9.0", "73.0", "76.0", "50.0", "58.0", "71.0", "15.0", "0", "1", "0"),
            arrayOf("6", "2", "2", "7.0", "18.0", "10.5", "79.0", "82.0", "55.0", "63.0", "77.0", "5.0", "1", "0", "1"),
            arrayOf("7", "2", "2", "8.0", "19.0", "12.0", "84.0", "87.0", "57.0", "67.0", "82.0", "9.0", "1", "1", "1"),
            arrayOf("8", "2", "3", "9.0", "21.0", "13.2", "88.0", "91.0", "60.0", "70.0", "87.0", "14.0", "0", "1", "1"),
            arrayOf("9", "2", "3", "10.0", "22.0", "14.8", "93.0", "95.0", "63.0", "75.0", "91.0", "18.0", "0", "0", "1"),
            arrayOf("10", "2", "3", "11.0", "24.0", "16.1", "97.0", "99.0", "65.0", "79.0", "96.0", "20.0", "1", "1", "0")
        )
        return Dataset(
            id = "test_ds",
            name = "TestDataset",
            fileName = "TestDataset.sav",
            variables = vars,
            cases = rawRows.map { CompactRowMap(colIdx, it) }
        )
    }

    @Test
    fun `probability distributions and matrix algebra accuracy`() {
        assertEquals(0.5, ProbabilityDistributions.normalCdf(0.0), 1e-6)
        assertEquals(0.975, ProbabilityDistributions.normalCdf(1.95996398), 1e-4)
        assertEquals(1.96, ProbabilityDistributions.normalInv(0.975), 1e-2)
        assertEquals(0.05, ProbabilityDistributions.pValueT(2.262, 9.0), 1e-3)
        assertEquals(0.05, ProbabilityDistributions.pValueChiSquare(3.841, 1.0), 1e-3)

        val mat = doubleArrayOf(4.0, 2.0, 2.0, 3.0)
        val inv = ProbabilityDistributions.invertMatrix(mat, 2)
        assertNotNull(inv)
        assertEquals(0.375, inv!![0], 1e-6)
        assertEquals(-0.25, inv[1], 1e-6)
        assertEquals(0.5, inv[3], 1e-6)

        val sorted = doubleArrayOf(10.0, 12.0, 14.0, 15.0, 17.0, 18.0, 20.0, 22.0)
        val (w, df, p) = ProbabilityDistributions.shapiroWilkTest(sorted, sorted.size)
        assertEquals(8, df)
        assertTrue("Expected high W for normal-like data, got $w", w in 0.85..1.0)
        assertTrue(p in 0.0..1.0)
    }

    @Test
    fun `inferential and scale procedures produce expected tables and charts`() {
        val ds = buildNumericDataset()

        val explore = InferentialAndScaleEngine.runExplore(
            ds, listOf("y1"), "grp",
            includeDescriptives = true, includeNormality = true, includeStemAndLeaf = true, includePlots = true,
            options = defaultOpts, syntaxUsed = "EXAMINE"
        )
        assertTrue(explore.nodes.any { it is OutputNode.PivotTableNode && it.label == "Tests of Normality" })
        assertTrue(explore.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.BOXPLOT })

        val qq = InferentialAndScaleEngine.runProbabilityPlots(ds, listOf("y1"), isQQPlot = true, options = defaultOpts, syntaxUsed = "PPLOT")
        assertTrue(qq.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.QQ_PLOT })

        val rel = InferentialAndScaleEngine.runReliability(
            ds, listOf("x1", "x2", "m", "y1"),
            model = ReliabilityModel.ALPHA, scaleIfDeleted = true, interItemCorr = true, summaryItemStats = true,
            options = defaultOpts, syntaxUsed = "RELIABILITY"
        )
        val relTable = rel.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Reliability Statistics" }
        val alphaVal = relTable.records.first().metrics["Cronbach's Alpha"]!!.toDouble()
        assertTrue("Expected positive high Cronbach's alpha, got $alphaVal", alphaVal > 0.7)

        val t1 = InferentialAndScaleEngine.runOneSampleTTest(
            ds, listOf("y1"), 70.0, confidenceLevel = 0.95, options = defaultOpts, syntaxUsed = "T-TEST"
        )
        assertTrue(t1.nodes.any { it is OutputNode.PivotTableNode && it.label == "One-Sample Test" })

        val tInd = InferentialAndScaleEngine.runIndependentSamplesTTest(
            ds, listOf("y1"), "grp", "1", "2", null, options = defaultOpts, syntaxUsed = "T-TEST"
        )
        val tIndRec = tInd.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Independent Samples Test" }.records.first()
        val pInd = tIndRec.metrics["Sig. (2-tailed)"]!!.replace("<", "").toDouble()
        assertTrue("Group 1 vs 2 exam score should be highly significant, p=$pInd", pInd < 0.01)

        val tPair = InferentialAndScaleEngine.runPairedSamplesTTest(
            ds, listOf("t1" to "t3"), options = defaultOpts, syntaxUsed = "T-TEST"
        )
        assertTrue(tPair.nodes.any { it is OutputNode.PivotTableNode && it.label == "Paired Samples Test" })

        val anova = InferentialAndScaleEngine.runOneWayAnova(
            ds, listOf("y1"), "grp3",
            includeDescriptives = true, includeHomogeneity = true, includeWelch = true,
            postHocMethods = setOf(PostHocMethod.TUKEY),
            includeBrownForsythe = true, contrastCoeffs = listOf(-1.0, 0.0, 1.0),
            options = defaultOpts, syntaxUsed = "ONEWAY"
        )
        assertTrue(anova.nodes.any { it is OutputNode.PivotTableNode && it.label == "ANOVA" })
        assertTrue(anova.nodes.any { it is OutputNode.PivotTableNode && it.label == "Multiple Comparisons" })
        assertTrue(anova.nodes.any { it is OutputNode.PivotTableNode && it.label == "Contrast Tests" })

        val corr = InferentialAndScaleEngine.runBivariateCorrelation(
            ds, listOf("x1", "x2", "y1"), setOf(CorrCoefficient.PEARSON, CorrCoefficient.SPEARMAN),
            twoTailed = true, flagSignificant = true, options = defaultOpts, syntaxUsed = "CORRELATIONS"
        )
        assertTrue(corr.nodes.any { it is OutputNode.PivotTableNode })

        val partial = InferentialAndScaleEngine.runPartialCorrelation(
            ds, listOf("x2", "y1"), listOf("x1"), true, options = defaultOpts, syntaxUsed = "PARTIAL CORR"
        )
        assertTrue(partial.nodes.any { it is OutputNode.PivotTableNode && it.label == "Partial Correlations" })
    }

    @Test
    fun `regression mediation nonlinear and factor analysis work cleanly`() {
        val ds = buildNumericDataset()

        val reg = MultivariateAndRegressionEngine.runLinearRegression(
            ds, "y1", listOf(listOf("x1"), listOf("x2")), RegressionMethod.ENTER,
            includeCollinearity = true, includeDurbinWatson = true, includeR2Change = true, includeConfidenceIntervals = true,
            includePartPartial = true, options = defaultOpts, syntaxUsed = "REGRESSION"
        )
        val sumTable = reg.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Model Summary" }
        assertEquals(2, sumTable.records.size)
        val r2 = sumTable.records.last().metrics["R Square"]!!.toDouble()
        assertTrue("Expected R^2 > 0.95 for strong linear trend, got $r2", r2 > 0.95)

        val regFwd = MultivariateAndRegressionEngine.runLinearRegression(
            ds, "y1", listOf(listOf("x1", "x2")), RegressionMethod.FORWARD,
            includeCollinearity = true, includeDurbinWatson = false, includeR2Change = false, includeConfidenceIntervals = true,
            options = defaultOpts, syntaxUsed = "REGRESSION /METHOD=FORWARD"
        )
        assertTrue(regFwd.nodes.any { it is OutputNode.PivotTableNode && it.label == "Coefficients" })

        val regBwd = MultivariateAndRegressionEngine.runLinearRegression(
            ds, "y1", listOf(listOf("x1", "x2")), RegressionMethod.BACKWARD,
            includeCollinearity = true, includeDurbinWatson = false, includeR2Change = false, includeConfidenceIntervals = true,
            options = defaultOpts, syntaxUsed = "REGRESSION /METHOD=BACKWARD"
        )
        assertTrue(regBwd.nodes.any { it is OutputNode.PivotTableNode && it.label == "Coefficients" })

        val med = MultivariateAndRegressionEngine.runMediationPathAnalysis(
            ds, "x1", "m", "y1", options = defaultOpts, syntaxUsed = "MEDIATION"
        )
        assertTrue(med.nodes.any { it is OutputNode.PivotTableNode && it.label.contains("Mediation Significance") })
        assertTrue(med.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.PATH_DIAGRAM })

        val nl = MultivariateAndRegressionEngine.runNonlinearRegression(
            ds, "y1", "x1", NonlinearPreset.POWER, doubleArrayOf(30.0, 0.5), options = defaultOpts, syntaxUsed = "NLR"
        )
        assertTrue(nl.nodes.any { it is OutputNode.PivotTableNode && it.label == "Parameter Estimates" })

        val fa = MultivariateAndRegressionEngine.runFactorAnalysis(
            ds, listOf("x1", "x2", "m", "y1"), fixedFactors = 1, rotation = FactorRotation.VARIMAX,
            suppressBelow = 0.2, sortBySize = true, includeScreePlot = true, options = defaultOpts, syntaxUsed = "FACTOR"
        )
        assertTrue(fa.nodes.any { it is OutputNode.PivotTableNode && it.label == "KMO and Bartlett's Test" })
        assertTrue(fa.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.SCREE_PLOT })
    }

    @Test
    fun `cluster glm repeated measures and nonparametric survival engines succeed`() {
        val ds = buildNumericDataset()

        val kmRes = ClusterAndGlmEngine.runKMeansCluster(
            ds, listOf("x1", "y1"), numClusters = 2, maxIterations = 20,
            showAnova = true, showCaseMembership = true, saveClusterVar = true,
            options = defaultOpts, syntaxUsed = "QUICK CLUSTER"
        )
        assertNotNull(kmRes.updatedDataset)
        assertTrue(kmRes.updatedDataset!!.variables.any { it.name == "QCL_1" })

        val tsRes = ClusterAndGlmEngine.runTwoStepCluster(
            ds, listOf("x1", "y1"), listOf("grp"), TwoStepDistance.LOG_LIKELIHOOD, TwoStepCriterion.BIC,
            autoClusters = true, maxClusters = 4, fixedClusters = 2, saveClusterVar = true,
            options = defaultOpts, syntaxUsed = "TWOSTEP CLUSTER"
        )
        assertNotNull(tsRes.updatedDataset)
        assertTrue(tsRes.updatedDataset!!.variables.any { it.name == "TSC_1" })

        val manova = ClusterAndGlmEngine.runGlmMultivariate(
            ds, listOf("y1", "y2"), "grp", options = defaultOpts, syntaxUsed = "GLM"
        )
        assertTrue(manova.nodes.any { it is OutputNode.PivotTableNode && it.label == "Multivariate Tests" })

        val rm = ClusterAndGlmEngine.runRepeatedMeasuresAnova(
            ds, "Time", listOf("t1", "t2", "t3"), "grp",
            includePairwiseBonferroni = true, options = defaultOpts, syntaxUsed = "GLM RM"
        )
        assertTrue(rm.nodes.any { it is OutputNode.PivotTableNode && it.label == "Mauchly's Test of Sphericity" })
        assertTrue(rm.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.LINE })

        assertTrue(NonparametricAndSurvivalEngine.runChiSquareGoodnessOfFit(ds, listOf("grp"), emptyMap(), options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        assertTrue(NonparametricAndSurvivalEngine.runBinomialTest(ds, listOf("grp"), null, 0.5, options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        assertTrue(NonparametricAndSurvivalEngine.runRunsTest(ds, listOf("y1"), "Median", null, options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        assertTrue(NonparametricAndSurvivalEngine.runOneSampleKS(ds, listOf("y1"), "Normal", options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        assertTrue(NonparametricAndSurvivalEngine.runTwoIndependentSamples(ds, listOf("y1"), "grp", "1", "2", true, true, true, options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        val kwSec = NonparametricAndSurvivalEngine.runKIndependentSamples(
            ds, listOf("y1"), "grp3", 1.0, 3.0, true, true,
            includePairwisePostHoc = true, options = defaultOpts, syntaxUsed = "NPAR"
        )
        assertTrue(kwSec.nodes.isNotEmpty())
        assertTrue(kwSec.nodes.any { it is OutputNode.PivotTableNode && it.label.contains("Pairwise") })
        assertTrue(NonparametricAndSurvivalEngine.runTwoRelatedSamples(ds, listOf("t1" to "t3"), true, true, false, options = defaultOpts, syntaxUsed = "NPAR").nodes.isNotEmpty())
        val frSec = NonparametricAndSurvivalEngine.runKRelatedSamples(
            ds, listOf("t1", "t2", "t3"), true, true, false,
            includePairwisePostHoc = true, options = defaultOpts, syntaxUsed = "NPAR"
        )
        assertTrue(frSec.nodes.isNotEmpty())
        assertTrue(frSec.nodes.any { it is OutputNode.PivotTableNode && it.label.contains("Pairwise") })
        assertTrue(NonparametricAndSurvivalEngine.runMultipleResponse(ds, "Choices", listOf("mr1", "mr2"), true, "1", 1.0, 2.0, defaultOpts, "MULT RESPONSE").nodes.isNotEmpty())

        val survival = NonparametricAndSurvivalEngine.runKaplanMeier(
            ds, "time", "status", "1", "grp", confidenceLevel = 0.99, options = defaultOpts, syntaxUsed = "KM"
        )
        assertTrue(survival.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.KAPLAN_MEIER })
    }

    @Test
    fun `data management tools syntax execution and team credits are accurate`() {
        val base = buildNumericDataset()

        // Replace missing values
        val firstVarCols = CompactRowMap.updateColumnAcrossCases(base.cases, base.variables.map { it.name }, "x1") { idx, row ->
            if (idx == 2) "" else row["x1"].orEmpty()
        }
        val withMissing = base.copy(cases = firstVarCols)
        val rmv = DataManagementEngine.replaceMissingValues(withMissing, listOf("x1"), MissingReplaceMethod.LINEAR_INTERP, 2, true, defaultOpts, "RMV")
        assertNotNull(rmv.updatedDataset)
        val imputed = rmv.updatedDataset!!.cases[2]["x1_1"]!!.toDouble()
        assertEquals(4.0, imputed, 1e-6)

        val dup = DataManagementEngine.identifyDuplicateCases(base, listOf("grp"), "PrimaryLast", "MatchSeq", true, defaultOpts, "MATCH")
        assertTrue(dup.updatedDataset!!.variables.any { it.name == "PrimaryLast" })

        val anom = DataManagementEngine.identifyUnusualCases(base, listOf("x1", "y1"), 2, defaultOpts, "DETECTANOMALY")
        assertTrue(anom.updatedDataset!!.variables.any { it.name == "AnomalyIndex" })

        val sortedVars = DataManagementEngine.sortVariables(base, VariableSortCriterion.NAME, true)
        assertTrue(sortedVars.variables.first().name <= sortedVars.variables[1].name)

        val transposed = DataManagementEngine.transposeDataset(base, listOf("x1", "y1"), "id")
        assertEquals(2, transposed.cases.size)

        val merged = DataManagementEngine.mergeFilesAddCases(base, base)
        assertEquals(base.cases.size * 2, merged.cases.size)

        val replaced = DataManagementEngine.findAndReplace(base, "52.0", "52.5", matchCase = true, wholeCell = true)
        assertTrue(replaced.matchCount >= 1)
        assertEquals("52.5", replaced.updatedDataset.cases[0]["y1"])

        val sampleSize = DataManagementEngine.computeSampleSizeCochranMorgan(1000, 95.0, 0.05, 0.5, defaultOpts)
        val ssTable = sampleSize.nodes.filterIsInstance<OutputNode.PivotTableNode>().first()
        assertTrue(ssTable.records.any { it.metrics["Value"] == "n = 278" })

        // Verify SyntaxEngine parses and executes new SPSS commands
        val blocks = SyntaxEngine.parseCommandBlocks(
            "T-TEST GROUPS=grp(1 2) /VARIABLES=y1.\nONEWAY y1 BY grp3.\nREGRESSION /DEPENDENT y1 /METHOD=ENTER x1 x2."
        )
        assertEquals(3, blocks.size)
        val sections = blocks.mapNotNull { SyntaxEngine.executeBlock(it, base, defaultOpts).newOutputSection }
        assertEquals(3, sections.size)

        // Verify exact required Persian and English project credits
        val faCredits = PersianStrings.teamMembers.joinToString("\n")
        assertTrue(faCredits.contains("دکتر نبی‌اله یوسفی گرجی (مدیر پروژه)"))
        assertTrue(faCredits.contains("خانم مهندس سوده کاظمی (تحلیلگر)"))
        assertTrue(faCredits.contains("آقای آرش یوسفی گرجی (تحلیلگر)"))
        assertTrue(faCredits.contains("آقای آریو یوسفی گرجی (تحلیلگر)"))

        val enCredits = EnglishStrings.teamMembers.joinToString("\n")
        assertTrue(enCredits.contains("Dr. Nabiollah Yousefi Gorji (Project Manager)"))
        assertTrue(enCredits.contains("Eng. Soudeh Kazemi (Analyst)"))
        assertTrue(enCredits.contains("Arash Yousefi Gorji (Analyst)"))
        assertTrue(enCredits.contains("Ario Yousefi Gorji (Analyst)"))
    }

    @Test
    fun `glm univariate binary logistic discriminant and textbook upgrades execute accurately`() {
        val ds = buildNumericDataset()

        // 1. Descriptives with Z-score saving & sorting
        val descRes = com.example.engine.StatisticsEngine.runDescriptivesAdvanced(
            ds,
            listOf("y1", "x1"),
            com.example.engine.DescriptivesConfig(
                skewness = true,
                kurtosis = true,
                sortOrder = com.example.engine.DescriptivesSortOrder.MEAN_DESC,
                saveZScores = true
            ),
            defaultOpts,
            "DESCRIPTIVES /SAVE"
        )
        assertNotNull(descRes.updatedDataset)
        assertTrue(descRes.updatedDataset!!.variables.any { it.name == "Zy1" })
        assertTrue(descRes.updatedDataset!!.variables.any { it.name == "Zx1" })

        // 2. Crosstabs with Risk / Phi / Fisher / Adjusted Standardized Residuals
        val ctSec = com.example.engine.StatisticsEngine.runCrosstabs(
            ds,
            "grp",
            "status",
            null,
            com.example.engine.CrosstabsCellsConfig(
                observedCount = true,
                expectedCount = true,
                includeChiSquare = true,
                includePhiCramer = true,
                includeKappa = true,
                includeRisk = true,
                includeContinuityAndFisher = true,
                residualsAdjStd = true,
                compareColProps = true
            ),
            defaultOpts,
            "CROSSTABS"
        )
        assertTrue(ctSec.nodes.any { it is OutputNode.PivotTableNode && it.label == "Chi-Square Tests" })
        assertTrue(ctSec.nodes.any { it is OutputNode.PivotTableNode && it.label == "Symmetric Measures" })
        assertTrue(ctSec.nodes.any { it is OutputNode.PivotTableNode && it.label == "Risk Estimate" })

        // 3. GLM Univariate (Factorial ANOVA + ANCOVA)
        val univar = com.example.engine.PsychStatsAdvancedEngine.runGlmUnivariate(
            dataset = ds,
            depVarName = "y1",
            fixedFactorNames = listOf("grp"),
            covariateNames = listOf("x1"),
            alpha = 0.05,
            includeDescriptives = true,
            includeHomogeneity = true,
            includeEffectSize = true,
            includeObservedPower = true,
            includeParameterEstimates = true,
            includeEmMeans = true,
            postHocMethods = emptySet(),
            includeProfilePlot = true,
            options = defaultOpts,
            syntaxUsed = "UNIANOVA"
        )
        assertTrue(univar.nodes.any { it is OutputNode.PivotTableNode && it.label == "Tests of Between-Subjects Effects" })
        assertTrue(univar.nodes.any { it is OutputNode.PivotTableNode && it.label == "Parameter Estimates" })
        assertTrue(univar.nodes.any { it is OutputNode.ChartNode && it.chartSpec.chartType == ChartType.LINE })

        // 4. Binary Logistic Regression + SAVING predicted prob & group
        val logRes = com.example.engine.PsychStatsAdvancedEngine.runBinaryLogisticRegression(
            dataset = ds,
            depVarName = "grp",
            covariateNames = listOf("x1", "x2"),
            method = com.example.engine.LogisticMethod.ENTER,
            includeHosmerLemeshow = true,
            savePredProb = true,
            savePredGroup = true,
            options = defaultOpts,
            syntaxUsed = "LOGISTIC REGRESSION"
        )
        assertNotNull(logRes.updatedDataset)
        assertTrue(logRes.updatedDataset!!.variables.any { it.name == "PRE_1" })
        assertTrue(logRes.updatedDataset!!.variables.any { it.name == "PGR_1" })
        assertTrue(logRes.section.nodes.any { it is OutputNode.PivotTableNode && it.label == "Model Summary" })
        assertTrue(logRes.section.nodes.any { it is OutputNode.PivotTableNode && it.label == "Variables in the Equation" })

        // 5. Linear Discriminant Function Analysis + Box's M + LOO + SAVING scores
        val discRes = com.example.engine.PsychStatsAdvancedEngine.runDiscriminantAnalysis(
            dataset = ds,
            groupVarName = "grp3",
            groupMin = 1.0,
            groupMax = 3.0,
            independentVars = listOf("x1", "y1"),
            leaveOneOutCrossVal = true,
            saveDiscScores = true,
            savePredGroup = true,
            options = defaultOpts,
            syntaxUsed = "DISCRIMINANT"
        )
        assertNotNull(discRes.updatedDataset)
        assertTrue(discRes.updatedDataset!!.variables.any { it.name == "DGR_1" })
        assertTrue(discRes.updatedDataset!!.variables.any { it.name == "DIS1_1" })
        assertTrue(discRes.section.nodes.any { it is OutputNode.PivotTableNode && it.label == "Wilks' Lambda" })
        assertTrue(discRes.section.nodes.any { it is OutputNode.PivotTableNode && it.label == "Classification Results" })

        // 6. Factor Analysis with saving FAC1_1
        val faSave = MultivariateAndRegressionEngine.runFactorAnalysisWithSave(
            ds, listOf("x1", "x2", "m", "y1"), fixedFactors = 1,
            rotation = FactorRotation.VARIMAX, suppressBelow = 0.2, sortBySize = true, includeScreePlot = false,
            saveFactorScores = true, options = defaultOpts, syntaxUsed = "FACTOR"
        )
        assertTrue(faSave.updatedDataset!!.variables.any { it.name == "FAC1_1" })

        // 7. SyntaxEngine parses and executes UNIANOVA, LOGISTIC REGRESSION, DISCRIMINANT
        val advBlocks = SyntaxEngine.parseCommandBlocks(
            "UNIANOVA y1 BY grp WITH x1.\nLOGISTIC REGRESSION VARIABLES grp /METHOD=ENTER x1.\nDISCRIMINANT /GROUPS=grp3(1 3) /VARIABLES=x1 y1."
        )
        assertEquals(3, advBlocks.size)
        val advResults = advBlocks.mapNotNull { SyntaxEngine.executeBlock(it, ds, defaultOpts).newOutputSection }
        assertEquals(3, advResults.size)
    }

    @Test
    fun `weighted frequencies recode compare means power analysis custom chi2 km and syntax work`() {
        val base = buildNumericDataset()

        // 1. Weight Cases in Frequencies and Crosstabs
        val weightedColIdx = CompactRowMap.buildIndex(base.variables.map { it.name } + "wt")
        val weightedVars = base.variables + VariableDef("wt", VariableType.NUMERIC, 4, 0, "Case Weight", measure = MeasurementLevel.SCALE)
        val weightedCases = base.cases.mapIndexed { idx, row ->
            val arr = Array(weightedVars.size) { c ->
                if (c < base.variables.size) row[base.variables[c].name].orEmpty()
                else if (idx < 5) "2" else "1"
            }
            CompactRowMap(weightedColIdx, arr)
        }
        val weightedDs = base.copy(variables = weightedVars, cases = weightedCases, weightVariable = "wt")
        val wFreq = com.example.engine.StatisticsEngine.runFrequencies(
            weightedDs, listOf("grp"), displayFrequencyTables = true,
            statsConfig = com.example.engine.FrequenciesStatsConfig(mean = true),
            chartConfig = com.example.engine.FrequenciesChartConfig(),
            options = defaultOpts, syntaxUsed = "FREQUENCIES grp"
        )
        val freqTable = wFreq.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.title.contains("Treatment Group") }
        val totalRec = freqTable.records.first { it.dimensions["Category"] == "Total" }
        assertEquals("15", totalRec.metrics["Frequency"])

        val wCross = com.example.engine.StatisticsEngine.runCrosstabs(
            weightedDs, "grp", "status", null,
            com.example.engine.CrosstabsCellsConfig(observedCount = true, includeChiSquare = true),
            defaultOpts, "CROSSTABS"
        )
        assertTrue(wCross.nodes.any { it is OutputNode.PivotTableNode && it.label == "Chi-Square Tests" })

        // 2. Recode into Different and Same Variables
        val recDiff = DataManagementEngine.recodeVariables(
            dataset = base,
            varNames = listOf("y1"),
            targetVarNames = listOf("y_band"),
            targetVarLabels = listOf("Exam Band"),
            intoDifferent = true,
            rules = listOf(
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.LOWEST_TO, value1 = "65", targetValue = "1"),
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.RANGE, value1 = "66", value2 = "85", targetValue = "2"),
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.ELSE, targetValue = "3")
            )
        )
        assertTrue(recDiff.variables.any { it.name == "y_band" })
        assertEquals("1", recDiff.cases[0]["y_band"])
        assertEquals("2", recDiff.cases[3]["y_band"])
        assertEquals("3", recDiff.cases[8]["y_band"])

        val recSame = DataManagementEngine.recodeVariables(
            dataset = base,
            varNames = listOf("grp"),
            intoDifferent = false,
            rules = listOf(
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.EXACT, value1 = "1", targetValue = "10"),
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.EXACT, value1 = "2", copyOriginal = true)
            )
        )
        assertEquals("10", recSame.cases[0]["grp"])
        assertEquals("2", recSame.cases[6]["grp"])

        // 3. Compare Means > Means... with ANOVA Table & Test for Linearity
        val meansSec = InferentialAndScaleEngine.runCompareMeansSubgroups(
            dataset = base,
            depVarNames = listOf("y1"),
            groupVarName = "grp3",
            alpha = 0.05,
            includeAnova = true,
            includeLinearity = true,
            options = defaultOpts,
            syntaxUsed = "MEANS TABLES=y1 BY grp3 /STATISTICS=ANOVA LINEARITY"
        )
        assertTrue(meansSec.nodes.any { it is OutputNode.PivotTableNode && it.label == "Report" })
        val anovaNode = meansSec.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "ANOVA Table" }
        assertTrue(anovaNode.records.any { it.dimensions["Source"] == "Linearity" })
        assertTrue(anovaNode.records.any { it.dimensions["Source"] == "Deviation from Linearity" })
        assertTrue(meansSec.nodes.any { it is OutputNode.PivotTableNode && it.label == "Measures of Association" })

        // 4. Power & Sample Size Analysis (A Priori)
        val pwrInd = DataManagementEngine.computePowerAndSampleSize(
            testType = com.example.engine.PowerTestType.INDEPENDENT_T,
            effectSize = 0.50,
            alpha = 0.05,
            targetPower = 0.80,
            twoTailed = true,
            options = defaultOpts
        )
        val pwrTable = pwrInd.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "A Priori Sample Size Estimate" }
        assertTrue(pwrTable.records.any { it.dimensions["Parameter"] == "Required Total Sample Size (N)" })

        val pwrAnova = DataManagementEngine.computePowerAndSampleSize(
            testType = com.example.engine.PowerTestType.ONE_WAY_ANOVA,
            effectSize = 0.25,
            alpha = 0.05,
            targetPower = 0.80,
            numGroups = 3,
            options = defaultOpts
        )
        assertTrue(pwrAnova.nodes.any { it is OutputNode.PivotTableNode })

        val pwrReg = DataManagementEngine.computePowerAndSampleSize(
            testType = com.example.engine.PowerTestType.MULTIPLE_REGRESSION,
            effectSize = 0.15,
            alpha = 0.05,
            targetPower = 0.80,
            numPredictors = 4,
            options = defaultOpts
        )
        assertTrue(pwrReg.nodes.any { it is OutputNode.PivotTableNode })

        // 5. Nonparametric Chi-Square with custom expected weights & Kaplan-Meier comparison toggles
        val chiCustom = NonparametricAndSurvivalEngine.runChiSquareGoodnessOfFit(
            dataset = base,
            varNames = listOf("grp3"),
            expectedCustom = mapOf("1" to 3.0, "2" to 4.0, "3" to 3.0),
            alpha = 0.05,
            options = defaultOpts,
            syntaxUsed = "NPAR TESTS /CHISQUARE=grp3 /EXPECTED=3 4 3."
        )
        val chiFreqs = chiCustom.nodes.filterIsInstance<OutputNode.PivotTableNode>().first()
        assertTrue(chiFreqs.records.any { it.metrics["Expected N"] == "4.0" })

        val kmSelective = NonparametricAndSurvivalEngine.runKaplanMeier(
            dataset = base,
            timeVarName = "time",
            statusVarName = "status",
            eventValue = "1",
            factorVarName = "grp",
            confidenceLevel = 0.95,
            includeLogRank = true,
            includeBreslow = false,
            includeTaroneWare = false,
            options = defaultOpts,
            syntaxUsed = "KM"
        )
        val kmComp = kmSelective.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Overall Comparisons" }
        assertEquals(1, kmComp.records.size)
        assertTrue(kmComp.records.first().dimensions["Test"]!!.contains("Log Rank"))

        // 6. SyntaxEngine WEIGHT, RECODE, MEANS
        val synBlocks = SyntaxEngine.parseCommandBlocks(
            "WEIGHT BY grp.\nWEIGHT OFF.\nRECODE grp3 (1=1) (2 thru 3=2) INTO grp_bin.\nMEANS TABLES=y1 BY grp3 /STATISTICS=ANOVA LINEARITY."
        )
        assertEquals(4, synBlocks.size)
        var curDs = base
        val synOutputs = mutableListOf<com.example.model.OutputSection>()
        synBlocks.forEach { block ->
            val step = SyntaxEngine.executeBlock(block, curDs, defaultOpts)
            curDs = step.updatedDataset
            step.newOutputSection?.let { synOutputs.add(it) }
        }
        assertTrue(curDs.variables.any { it.name == "grp_bin" })
        assertTrue(synOutputs.any { it.title == "Means" })
    }
}
