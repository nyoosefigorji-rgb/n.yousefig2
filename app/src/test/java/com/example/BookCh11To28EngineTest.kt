package com.example

import com.example.engine.CaseSummaryAndMdsEngine
import com.example.engine.CaseSummaryStat
import com.example.engine.ClusterAndGlmEngine
import com.example.engine.CorrCoefficient
import com.example.engine.CurveModelType
import com.example.engine.ExtendedProceduresEngine
import com.example.engine.GenLogDistribution
import com.example.engine.GenLogModelScope
import com.example.engine.HierarchicalDistance
import com.example.engine.HierarchicalLinkage
import com.example.engine.HierarchicalTransform
import com.example.engine.HilogDesignScope
import com.example.engine.HilogModelBuilding
import com.example.engine.InferentialAndScaleEngine
import com.example.engine.LogLinearEngine
import com.example.engine.LogisticMethod
import com.example.engine.MdsConditionality
import com.example.engine.MdsCreateMeasure
import com.example.engine.MdsDistanceMode
import com.example.engine.MdsLevel
import com.example.engine.MdsShape
import com.example.engine.PsychStatsAdvancedEngine
import com.example.engine.SyntaxCommandBlock
import com.example.engine.SyntaxEngine
import com.example.model.AppOptions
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

class BookCh11To28EngineTest {

    private val defaultOpts = AppOptions(viewerShowLog = true)

    private fun buildCh11To28Dataset(): Dataset {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 6, 0, "ID", measure = MeasurementLevel.NOMINAL),
            VariableDef("f1", VariableType.NUMERIC, 4, 0, "Factor 1", measure = MeasurementLevel.NOMINAL),
            VariableDef("f2", VariableType.NUMERIC, 4, 0, "Factor 2", measure = MeasurementLevel.NOMINAL),
            VariableDef("f3", VariableType.NUMERIC, 4, 0, "Factor 3", measure = MeasurementLevel.NOMINAL),
            VariableDef("bin_y", VariableType.NUMERIC, 4, 0, "Binary Outcome", measure = MeasurementLevel.NOMINAL),
            VariableDef("cov1", VariableType.NUMERIC, 8, 2, "Covariate 1", measure = MeasurementLevel.SCALE),
            VariableDef("y1", VariableType.NUMERIC, 8, 2, "Outcome 1", measure = MeasurementLevel.SCALE),
            VariableDef("y2", VariableType.NUMERIC, 8, 2, "Outcome 2", measure = MeasurementLevel.SCALE),
            VariableDef("t1", VariableType.NUMERIC, 8, 2, "A1 B1", measure = MeasurementLevel.SCALE),
            VariableDef("t2", VariableType.NUMERIC, 8, 2, "A1 B2", measure = MeasurementLevel.SCALE),
            VariableDef("t3", VariableType.NUMERIC, 8, 2, "A2 B1", measure = MeasurementLevel.SCALE),
            VariableDef("t4", VariableType.NUMERIC, 8, 2, "A2 B2", measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val rows = listOf(
            arrayOf("1", "1", "1", "1", "0", "10.0", "21.0", "30.0", "12.0", "14.0", "16.0", "19.0"),
            arrayOf("2", "1", "1", "2", "0", "11.5", "23.0", "31.5", "13.0", "15.0", "18.0", "21.0"),
            arrayOf("3", "1", "2", "1", "0", "12.0", "24.5", "33.0", "14.0", "16.5", "19.0", "22.5"),
            arrayOf("4", "1", "2", "2", "0", "13.0", "26.0", "35.0", "15.0", "18.0", "20.0", "24.0"),
            arrayOf("5", "2", "1", "1", "0", "14.5", "27.0", "36.5", "16.0", "18.5", "21.0", "24.5"),
            arrayOf("6", "2", "1", "2", "1", "16.0", "31.0", "41.0", "18.0", "21.0", "24.0", "28.0"),
            arrayOf("7", "2", "2", "1", "1", "17.5", "34.0", "44.0", "20.0", "23.0", "26.0", "30.0"),
            arrayOf("8", "2", "2", "2", "1", "19.0", "37.0", "47.0", "21.0", "24.5", "28.0", "32.5"),
            arrayOf("9", "1", "1", "1", "0", "10.8", "22.0", "31.0", "12.5", "14.5", "17.0", "20.0"),
            arrayOf("10", "2", "2", "2", "1", "20.5", "40.0", "51.0", "22.0", "26.0", "30.0", "35.0"),
            arrayOf("11", "1", "2", "1", "1", "15.2", "29.0", "39.0", "17.0", "20.0", "22.5", "26.0"),
            arrayOf("12", "2", "1", "2", "1", "18.4", "36.0", "46.0", "20.5", "24.0", "27.5", "31.5")
        )
        return Dataset(
            id = "ch11_28_ds",
            name = "BookCh11To28",
            fileName = "BookCh11To28.sav",
            variables = vars,
            cases = rows.map { CompactRowMap(idx, it) }
        )
    }

    @Test
    fun `case summaries and mds alscal produce authentic spss outputs`() {
        val ds = buildCh11To28Dataset()
        val cs = CaseSummaryAndMdsEngine.runCaseSummaries(
            dataset = ds,
            varNames = listOf("y1", "y2"),
            groupingVarNames = listOf("f1"),
            displayCases = true,
            limitCases = true,
            maxCasesLimit = 8,
            selectedStats = setOf(CaseSummaryStat.N, CaseSummaryStat.MEAN, CaseSummaryStat.STD_DEV, CaseSummaryStat.MEDIAN),
            options = defaultOpts,
            syntaxUsed = "SUMMARIZE /TABLES=y1 y2 BY f1."
        )
        val csTables = cs.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(csTables.any { it.contains("Case Processing Summary") })
        assertTrue(csTables.any { it.contains("Case Summaries") })

        val mds = CaseSummaryAndMdsEngine.runMdsAlscal(
            dataset = ds,
            varNames = listOf("y1", "y2", "t1", "t2"),
            distanceMode = MdsDistanceMode.CREATE_FROM_DATA,
            shape = MdsShape.SQUARE_SYMMETRIC,
            level = MdsLevel.ORDINAL,
            conditionality = MdsConditionality.MATRIX,
            createMeasure = MdsCreateMeasure.EUCLIDEAN,
            createBetweenVariables = true,
            minDimensions = 2,
            maxDimensions = 2,
            includeGroupPlot = true,
            includeDataMatrix = true,
            options = defaultOpts,
            syntaxUsed = "ALSCAL /VARIABLES=y1 y2 t1 t2."
        )
        val mdsTables = mds.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(mdsTables.any { it.contains("Stimulus Coordinates") })
        assertTrue(mdsTables.any { it.contains("Model Fit") || it.contains("Stress") })
        assertTrue(mds.nodes.any { it is OutputNode.ChartNode })
    }

    @Test
    fun `hiloglinear general loglinear and logit loglinear execute accurately`() {
        val ds = buildCh11To28Dataset()
        val hi = LogLinearEngine.runHiloglinear(
            dataset = ds,
            factorVarNames = listOf("f1", "f2", "f3"),
            modelBuilding = HilogModelBuilding.BACKWARD,
            designScope = HilogDesignScope.SATURATED,
            showFrequencies = true,
            showResiduals = true,
            showParameters = true,
            showAssociationTable = true,
            options = defaultOpts,
            syntaxUsed = "HILOGLINEAR f1 f2 f3 /METHOD=BACKWARD."
        )
        val hiTables = hi.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(hiTables.any { it.contains("K-Way") })
        assertTrue(hiTables.any { it.contains("Partial Associations") })
        assertTrue(hiTables.any { it.contains("Goodness-of-Fit") })

        val gen = LogLinearEngine.runGeneralOrLogitLoglinear(
            dataset = ds,
            isLogitMode = false,
            factorVarNames = listOf("f1", "f2"),
            covariateVarNames = listOf("cov1"),
            distribution = GenLogDistribution.POISSON,
            modelScope = GenLogModelScope.MAIN_EFFECTS,
            saveResiduals = true,
            options = defaultOpts,
            syntaxUsed = "GENLOG f1 f2 WITH cov1 /MODEL=POISSON."
        )
        assertNotNull(gen.updatedDataset)
        assertTrue(gen.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Parameter Estimates") })

        val logit = LogLinearEngine.runGeneralOrLogitLoglinear(
            dataset = ds,
            isLogitMode = true,
            dependentVarName = "bin_y",
            factorVarNames = listOf("f1", "f2"),
            distribution = GenLogDistribution.MULTINOMIAL,
            modelScope = GenLogModelScope.MAIN_EFFECTS,
            options = defaultOpts,
            syntaxUsed = "LOGIT bin_y BY f1 f2 /MODEL=MULTINOMIAL."
        )
        assertTrue(logit.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Goodness-of-Fit") })
    }

    @Test
    fun `upgraded glm mancova two-within repeated measures bivariate with means curve cluster logistic and discriminant work`() {
        val ds = buildCh11To28Dataset()

        val mancova = ClusterAndGlmEngine.runGlmMultivariate(
            dataset = ds,
            depVars = listOf("y1", "y2"),
            fixedFactors = listOf("f1", "f2"),
            covariates = listOf("cov1"),
            includeParameterEstimates = true,
            includeEmMeans = true,
            options = defaultOpts,
            syntaxUsed = "GLM y1 y2 BY f1 f2 WITH cov1."
        )
        val mTables = mancova.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(mTables.any { it.contains("Multivariate Tests") })
        assertTrue(mTables.any { it.contains("Parameter Estimates") })
        assertTrue(mTables.any { it.contains("Estimated Marginal Means") })

        val rm2 = ClusterAndGlmEngine.runRepeatedMeasuresAnova(
            dataset = ds,
            withinFactorName = "time",
            withinVars = listOf("t1", "t2", "t3", "t4"),
            betweenFactorName = "f1",
            secondWithinFactorName = "cond",
            secondWithinLevels = 2,
            covariateNames = listOf("cov1"),
            includeWithinContrasts = true,
            options = defaultOpts,
            syntaxUsed = "GLM t1 t2 t3 t4 BY f1 WITH cov1 /WSFACTOR=time 2 cond 2."
        )
        val rmTables = rm2.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.label }
        assertTrue(rmTables.any { it.contains("Tests of Within-Subjects Contrasts") })

        val corrWith = InferentialAndScaleEngine.runBivariateCorrelation(
            dataset = ds,
            varNames = listOf("y1", "y2"),
            withVarNames = listOf("cov1", "t1"),
            coefficients = setOf(CorrCoefficient.PEARSON, CorrCoefficient.SPEARMAN),
            twoTailed = true,
            flagSignificant = true,
            options = defaultOpts,
            syntaxUsed = "CORRELATIONS /VARIABLES=y1 y2 WITH cov1 t1."
        )
        assertTrue(corrWith.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Correlations") })

        val meansL2 = InferentialAndScaleEngine.runCompareMeansSubgroups(
            dataset = ds,
            depVarNames = listOf("y1"),
            groupVarName = "f1",
            secondGroupVarName = "f2",
            selectedStats = setOf("MEAN", "N", "STDDEV", "RANGE"),
            includeAnova = true,
            includeLinearity = true,
            options = defaultOpts,
            syntaxUsed = "MEANS TABLES=y1 BY f1 BY f2."
        )
        assertTrue(meansL2.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label == "Report" })

        val curveSave = ExtendedProceduresEngine.runCurveEstimationWithSave(
            dataset = ds,
            depVarName = "y1",
            indepVarName = "cov1",
            models = setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC),
            includePlot = true,
            includeConstant = false,
            displayAnovaTable = true,
            savePredicted = true,
            saveResiduals = true,
            options = defaultOpts,
            syntaxUsed = "CURVEFIT /VARIABLES=y1 WITH cov1."
        )
        assertNotNull(curveSave.updatedDataset)
        assertTrue(curveSave.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("ANOVA") })

        val hclVars = ExtendedProceduresEngine.runHierarchicalCluster(
            dataset = ds,
            varNames = listOf("y1", "y2", "t1", "t2"),
            numClusters = 2,
            linkage = HierarchicalLinkage.WARD,
            distance = HierarchicalDistance.SQUARED_EUCLIDEAN,
            standardizeZ = true,
            saveClusterMembership = false,
            clusterVariables = true,
            transformMode = HierarchicalTransform.Z_SCORES,
            includeDendrogram = true,
            includeIcicle = true,
            options = defaultOpts,
            syntaxUsed = "CLUSTER y1 y2 t1 t2 /CLUSTER=VARIABLES."
        )
        assertTrue(hclVars.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Icicle") })

        val logAdv = PsychStatsAdvancedEngine.runBinaryLogisticRegression(
            dataset = ds,
            depVarName = "bin_y",
            covariateNames = listOf("cov1", "f1"),
            categoricalNames = listOf("f1"),
            method = LogisticMethod.ENTER,
            deviationContrast = true,
            referenceFirst = true,
            includeCorrelationsOfEstimates = true,
            includeCasewiseResiduals = true,
            outlierStdCut = 1.5,
            includeClassificationPlot = true,
            saveResiduals = true,
            options = defaultOpts,
            syntaxUsed = "LOGISTIC REGRESSION VARIABLES bin_y /METHOD=ENTER cov1 f1."
        )
        assertNotNull(logAdv.updatedDataset)
        assertTrue(logAdv.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().any { it.label.contains("Correlation Matrix") })

        val discStep = PsychStatsAdvancedEngine.runDiscriminantAnalysis(
            dataset = ds,
            groupVarName = "f1",
            groupMin = 1.0,
            groupMax = 2.0,
            independentVars = listOf("cov1", "y1", "y2"),
            useStepwiseWilks = true,
            includeUnstandardizedCoeffs = true,
            includeSeparateGroupCov = true,
            options = defaultOpts,
            syntaxUsed = "DISCRIMINANT /GROUPS=f1(1 2) /VARIABLES=cov1 y1 y2 /METHOD=WILKS."
        )
        val discTables = discStep.section.nodes.filterIsInstance<OutputNode.PivotTableNode>()
        assertTrue(discTables.any { it.label.contains("Variables Entered") || it.title.contains("Stepwise") })
        assertTrue(discTables.any { it.title.contains("Unstandardized") || it.label.contains("Canonical Discriminant Function Coefficients") })
    }

    @Test
    fun `syntax engine executes summarize alscal hiloglinear genlog logit and correlations with`() {
        val ds = buildCh11To28Dataset()
        val cmds = listOf(
            "SUMMARIZE /TABLES=y1 y2 BY f1 /FORMAT=LIST LIMIT(5) /CELLS=COUNT MEAN.",
            "ALSCAL /VARIABLES=y1 y2 t1 t2 /LEVEL=ORDINAL /MEASURE=EUCLID.",
            "HILOGLINEAR f1(1 2) f2(1 2) /METHOD=BACKWARD /DESIGN.",
            "GENLOG f1 f2 WITH cov1 /MODEL=POISSON /DESIGN.",
            "LOGIT bin_y BY f1 f2 /MODEL=MULTINOMIAL /DESIGN.",
            "CORRELATIONS /VARIABLES=y1 y2 WITH cov1 t1."
        )
        cmds.forEach { cmd ->
            val res = SyntaxEngine.executeBlock(
                dataset = ds,
                block = SyntaxCommandBlock(0, 0, cmd.substringBefore(" "), cmd),
                options = defaultOpts
            )
            assertNotNull("Expected output for $cmd", res.newOutputSection)
            assertEquals(true, res.message.startsWith("Ran "))
        }
    }
}
