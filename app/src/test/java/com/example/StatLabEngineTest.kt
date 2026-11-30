package com.example

import com.example.data.SampleDatasets
import com.example.engine.CrosstabsCellsConfig
import com.example.engine.ExpressionEvaluator
import com.example.engine.FrequenciesChartConfig
import com.example.engine.FrequenciesStatsConfig
import com.example.engine.PivotTableBuilder
import com.example.engine.StatisticsEngine
import com.example.engine.SyntaxEngine
import com.example.model.AppOptions
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.ErrorBarType
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.SortCriterion
import com.example.model.VariableDef
import com.example.model.VariableType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatLabEngineTest {

    @Test
    fun `frequencies and crosstabs produce pivot tables and support pivoting layers`() {
        val demo = SampleDatasets.createDemoSav()
        val freqSection = StatisticsEngine.runFrequencies(
            dataset = demo,
            variableNames = listOf("marital", "income"),
            displayFrequencyTables = true,
            statsConfig = FrequenciesStatsConfig(mean = true, median = true, stdDev = true),
            chartConfig = FrequenciesChartConfig(),
            options = AppOptions(),
            syntaxUsed = "FREQUENCIES VARIABLES=marital income."
        )
        assertTrue(freqSection.nodes.any { it is OutputNode.PivotTableNode })

        val crossSection = StatisticsEngine.runCrosstabs(
            dataset = demo,
            rowVarName = "ownpda",
            colVarName = "gender",
            layerVarName = "internet",
            cells = CrosstabsCellsConfig(
                observedCount = true,
                expectedCount = true,
                rowPercent = true,
                includeChiSquare = true
            ),
            options = AppOptions(),
            syntaxUsed = "CROSSTABS /TABLES=ownpda BY gender BY internet."
        )
        val crossTables = crossSection.nodes.filterIsInstance<OutputNode.PivotTableNode>()
        assertTrue(crossTables.size >= 3) // Summary + Crosstab + Chi-Square
        val crosstab = crossTables[1]
        val pivotedToLayer = crosstab.copy(
            rowDimensions = crosstab.rowDimensions.drop(1),
            layerDimensions = listOf(crosstab.rowDimensions.first())
        )
        val grid = PivotTableBuilder.buildGrid(pivotedToLayer)
        assertTrue(grid.rows.isNotEmpty())
        assertTrue(grid.layerOptions.isNotEmpty())
    }

    @Test
    fun `expression evaluator and compute variable handle arithmetic and if condition`() {
        val demo = SampleDatasets.createDemoSav()
        val row = demo.cases.first()
        val age = row["age"]!!.toDouble()
        val employ = row["employ"]!!.toDouble()
        val result = ExpressionEvaluator.evaluate("age - employ", row, demo).asDouble()
        assertNotNull(result)
        assertEquals(age - employ, result!!, 1e-6)

        val updated = StatisticsEngine.computeVariable(
            dataset = demo,
            targetVarName = "jobstart",
            targetVarLabel = "Age at job start",
            targetType = VariableType.NUMERIC,
            expression = "age - employ",
            ifCondition = "age >= 25"
        )
        assertTrue(updated.variables.any { it.name == "jobstart" })
    }

    @Test
    fun `syntax engine parses multi-command script and executes`() {
        val demo = SampleDatasets.createDemoSav()
        val script = """
            * Sample command syntax.
            FREQUENCIES VARIABLES=marital
              /BARCHART FREQ.
            DESCRIPTIVES VARIABLES=age income.
        """.trimIndent()
        val blocks = SyntaxEngine.parseCommandBlocks(script)
        assertEquals(3, blocks.size)
        val rComment = SyntaxEngine.executeBlock(blocks[0], demo, AppOptions())
        assertEquals(null, rComment.newOutputSection)
        val rFreq = SyntaxEngine.executeBlock(blocks[1], demo, AppOptions())
        assertNotNull(rFreq.newOutputSection)
    }

    @Test
    fun `large 10k case dataset runs analytics, transforms, charts, and pivot grid quickly`() {
        val vars = listOf(
            VariableDef(name = "id", type = VariableType.NUMERIC, decimals = 0, measure = MeasurementLevel.SCALE),
            VariableDef(name = "group", type = VariableType.NUMERIC, decimals = 0, measure = MeasurementLevel.NOMINAL, valueLabels = mapOf("1" to "A", "2" to "B", "3" to "C")),
            VariableDef(name = "score", type = VariableType.NUMERIC, decimals = 2, measure = MeasurementLevel.SCALE),
            VariableDef(name = "region", type = VariableType.STRING, measure = MeasurementLevel.NOMINAL)
        )
        val colIndex = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = ArrayList<Map<String, String>>(10_000)
        for (i in 0 until 10_000) {
            cases.add(
                CompactRowMap(
                    colIndex,
                    arrayOf(
                        (i + 1).toString(),
                        ((i % 3) + 1).toString(),
                        ((i % 100) + 0.5).toString(),
                        if (i % 2 == 0) "North" else "South"
                    )
                )
            )
        }
        val ds = Dataset(name = "Big10K", fileName = "big10k.sav", variables = vars, cases = cases)

        val startMs = System.currentTimeMillis()
        val freq = StatisticsEngine.runFrequencies(
            dataset = ds,
            variableNames = listOf("group", "score"),
            displayFrequencyTables = true,
            statsConfig = FrequenciesStatsConfig(mean = true, median = true, stdDev = true),
            chartConfig = FrequenciesChartConfig(),
            options = AppOptions(),
            syntaxUsed = "FREQUENCIES VARIABLES=group score."
        )
        assertTrue(freq.nodes.any { it is OutputNode.PivotTableNode })

        val desc = StatisticsEngine.runDescriptives(ds, listOf("score"), AppOptions(), "DESCRIPTIVES VARIABLES=score.")
        assertTrue(desc.nodes.any { it is OutputNode.PivotTableNode })

        val cross = StatisticsEngine.runCrosstabs(
            ds,
            "group",
            "region",
            null,
            CrosstabsCellsConfig(observedCount = true, expectedCount = true, rowPercent = true, includeChiSquare = true),
            AppOptions(),
            "CROSSTABS /TABLES=group BY region."
        )
        val pivotNode = cross.nodes.filterIsInstance<OutputNode.PivotTableNode>()[1]
        val grid = PivotTableBuilder.buildGrid(pivotNode)
        assertTrue(grid.rows.isNotEmpty())

        val scatter = StatisticsEngine.buildChart(
            dataset = ds,
            chartType = ChartType.SCATTER,
            xVarName = "id",
            yVarName = "score",
            clusterVarName = "region",
            statistic = ChartStatistic.COUNT,
            errorBarType = ErrorBarType.NONE,
            title = "Scatter 10k",
            subtitle = "",
            footnote = "",
            showNormalCurve = false,
            options = AppOptions()
        )
        assertTrue(scatter.scatterPoints.size <= 1500)

        val computed = StatisticsEngine.computeVariable(ds, "score2", "Doubled", VariableType.NUMERIC, "score * 2", "group >= 2")
        assertTrue(computed.cases[0] is CompactRowMap)
        assertEquals("", computed.cases[0]["score2"])
        assertNotNull(computed.cases[1]["score2"]?.toDoubleOrNull())

        val sorted = StatisticsEngine.sortCases(ds, listOf(SortCriterion("score", ascending = false)))
        assertEquals(10_000, sorted.cases.size)
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Expected < 5000ms for 10k dataset pipeline, took ${elapsedMs}ms", elapsedMs < 5000L)
    }

    @Test
    fun `compact filter flags and dataset lazy columnar caches work accurately`() {
        val allFlags = com.example.model.CompactFilterFlags.allTrue(5)
        assertTrue(allFlags.isAllTrue())
        assertEquals(5, allFlags.size)
        assertEquals(5, allFlags.countTrue())

        val appendedFalse = allFlags.withAppended(false)
        assertEquals(6, appendedFalse.size)
        assertEquals(false, appendedFalse.isAllTrue())
        assertEquals(5, appendedFalse.countTrue())
        assertEquals(false, appendedFalse[5])

        val mixed = com.example.model.CompactFilterFlags.fromBooleanArray(booleanArrayOf(true, false, true, true))
        assertEquals(3, mixed.countTrue())
        assertEquals(true, mixed[0])
        assertEquals(false, mixed[1])

        val vars = listOf(
            VariableDef(name = "score", type = VariableType.NUMERIC, measure = MeasurementLevel.SCALE),
            VariableDef(name = "region", type = VariableType.STRING, measure = MeasurementLevel.NOMINAL)
        )
        val colIdx = CompactRowMap.buildIndex(vars.map { it.name })
        val ds = Dataset(
            name = "CacheTest",
            fileName = "cache.sav",
            variables = vars,
            cases = listOf(
                CompactRowMap(colIdx, arrayOf("10.5", "North")),
                CompactRowMap(colIdx, arrayOf("", "South")),
                CompactRowMap(colIdx, arrayOf("bad", "North")),
                CompactRowMap(colIdx, arrayOf("25.0", ""))
            ),
            activeFilterFlags = mixed
        )

        val activeIndices = ds.getActiveIndices()
        assertEquals(3, activeIndices.size)
        assertEquals(0, activeIndices[0])
        assertEquals(2, activeIndices[1])
        assertEquals(3, activeIndices[2])

        val numCol = ds.getNumericColumn("score")
        assertEquals(4, numCol.size)
        assertEquals(10.5, numCol[0], 1e-6)
        assertTrue(numCol[1].isNaN())
        assertTrue(numCol[2].isNaN())
        assertEquals(25.0, numCol[3], 1e-6)

        val dictCol = ds.getStringDictColumn("region")
        assertEquals(4, dictCol.codes.size)
        assertEquals(dictCol.codes[0], dictCol.codes[2]) // "North" deduplicated
        assertTrue(dictCol.codes[0] != dictCol.codes[1])

        ds.releaseColumnCaches()
        val numColAfterRelease = ds.getNumericColumn("score")
        assertEquals(25.0, numColAfterRelease[3], 1e-6)
    }

    @Test
    fun `engine optimizations numeric sort, sampling, average ranks, and kendall tau-b are exact`() {
        val sorted = com.example.engine.EngineOptimizations.sortedWithNumericKeys(
            listOf("10", "2", "1.5", "alpha", "2")
        )
        assertEquals(listOf("1.5", "2", "2", "10", "alpha"), sorted)

        val flags = com.example.engine.EngineOptimizations.sampleFlags(100, 80, 15, kotlin.random.Random(42))
        assertEquals(15, flags.count { it })
        for (i in 80 until 100) {
            assertEquals(false, flags[i])
        }

        val (ranks, tieCorr) = com.example.engine.EngineOptimizations.averageRanksWithTies(
            doubleArrayOf(10.0, 20.0, 20.0, 30.0)
        )
        assertEquals(1.0, ranks[0], 1e-6)
        assertEquals(2.5, ranks[1], 1e-6)
        assertEquals(2.5, ranks[2], 1e-6)
        assertEquals(4.0, ranks[3], 1e-6)
        assertEquals(6.0, tieCorr, 1e-6)

        val (tau, pVal) = com.example.engine.EngineOptimizations.kendallTauBFast(
            x = doubleArrayOf(1.0, 2.0, 2.0, 3.0),
            y = doubleArrayOf(1.0, 2.0, 3.0, 4.0),
            twoTailed = true
        )
        val expectedTau = 5.0 / kotlin.math.sqrt(30.0)
        assertEquals(expectedTau, tau, 1e-6)
        assertTrue(pVal in 0.0..1.0)
    }

    @Test
    fun `negative zero is eliminated across formatting and expression evaluation`() {
        val demo = SampleDatasets.createDemoSav()
        assertEquals("0.00", com.example.model.formatCleanDecimal(-0.0, 2))
        assertEquals("0.00", com.example.model.formatCleanDecimal(-0.0001, 2))
        assertEquals("0.000", com.example.model.formatCleanDecimal(-0.00001, 3))
        assertEquals("-0.01", com.example.model.formatCleanDecimal(-0.01, 2))

        val numVar = VariableDef(name = "x", type = VariableType.NUMERIC, decimals = 2)
        assertEquals("0.00", numVar.formatValue("-0.0001", showValueLabels = false))
        assertEquals("0.00", numVar.formatValue("-0.0", showValueLabels = false))
        assertEquals("0", ExpressionEvaluator.evaluate("-0", emptyMap(), demo).asDisplayString())
        assertEquals("0", ExpressionEvaluator.evaluate("0 - 0", emptyMap(), demo).asDisplayString())
    }

    @Test
    fun `persian and arabic digits and separators parse cleanly across helpers, expressions, and recode`() {
        assertEquals(12.5, com.example.model.toLocalizedDoubleOrNull("۱۲٫۵")!!, 1e-6)
        assertEquals(-3.25, com.example.model.toLocalizedDoubleOrNull("−۳.۲۵")!!, 1e-6)
        assertEquals(42, com.example.model.toLocalizedIntOrNull("۴۲"))
        assertEquals(108, com.example.model.toLocalizedIntOrNull("١٠٨"))

        val demo = SampleDatasets.createDemoSav()
        val res = ExpressionEvaluator.evaluate("۱۲ + ۳٫۵", emptyMap(), demo).asDouble()
        assertNotNull(res)
        assertEquals(15.5, res!!, 1e-6)

        val rules = listOf(
            com.example.engine.RecodeRule(
                matchType = com.example.engine.RecodeMatchType.RANGE,
                value1 = "۲۰",
                value2 = "۶۰",
                targetValue = "۱"
            )
        )
        val recRes = com.example.engine.DataManagementEngine.recodeVariables(
            dataset = demo,
            varNames = listOf("age"),
            targetVarNames = listOf("age_fa_rec"),
            targetVarLabels = listOf("Age FA Recode"),
            intoDifferent = true,
            rules = rules,
            copyUnmatched = false,
            convertNumericStrings = false
        )
        assertTrue(recRes.variables.any { it.name == "age_fa_rec" })
        assertTrue(recRes.cases.any { it["age_fa_rec"] == "1" })
    }

    @Test
    fun `random number generator creates reproducible new variable column in dataset`() {
        val demo = SampleDatasets.createDemoSav()
        val r1 = com.example.engine.ExtendedDataTransformEngine.generateRandomVariable(
            dataset = demo,
            targetVarName = "sim_u",
            targetVarLabel = "Simulated Uniform",
            distribution = com.example.engine.RandomDistributionType.UNIFORM,
            param1 = 10.0,
            param2 = 20.0,
            useFixedSeed = true,
            seed = 123456L,
            options = AppOptions(),
            syntaxUsed = "COMPUTE sim_u = RV.UNIFORM(10, 20)."
        )
        val r2 = com.example.engine.ExtendedDataTransformEngine.generateRandomVariable(
            dataset = demo,
            targetVarName = "sim_u",
            targetVarLabel = "Simulated Uniform",
            distribution = com.example.engine.RandomDistributionType.UNIFORM,
            param1 = 10.0,
            param2 = 20.0,
            useFixedSeed = true,
            seed = 123456L,
            options = AppOptions(),
            syntaxUsed = "COMPUTE sim_u = RV.UNIFORM(10, 20)."
        )
        val ds1 = r1.updatedDataset!!
        val ds2 = r2.updatedDataset!!
        assertTrue(ds1.variables.any { it.name == "sim_u" })
        assertEquals(demo.cases.size, ds1.cases.size)
        val vals1 = ds1.cases.map { it["sim_u"]!!.toDouble() }
        val vals2 = ds2.cases.map { it["sim_u"]!!.toDouble() }
        assertTrue(vals1.all { it in 10.0..20.0 })
        assertEquals(vals1, vals2)
        assertTrue(r1.section.nodes.any { it is OutputNode.PivotTableNode })
    }

    @Test
    fun `seeded rng determinism and RV plus IDF functions work in compute and syntax`() {
        val demo = SampleDatasets.createDemoSav()
        val rngCmd1 = SyntaxEngine.parseCommandBlocks("SET RNG=MT MTINDEX=777.").first()
        val compCmd = SyntaxEngine.parseCommandBlocks("COMPUTE sim_u = RV.UNIFORM(0, 100).").first()
        SyntaxEngine.executeBlock(rngCmd1, demo, AppOptions())
        val dsRun1 = SyntaxEngine.executeBlock(compCmd, demo, AppOptions()).updatedDataset!!

        SyntaxEngine.executeBlock(rngCmd1, demo, AppOptions())
        val dsRun2 = SyntaxEngine.executeBlock(compCmd, demo, AppOptions()).updatedDataset!!

        val run1Vals = dsRun1.cases.map { it["sim_u"]!!.toDouble() }
        val run2Vals = dsRun2.cases.map { it["sim_u"]!!.toDouble() }
        assertEquals(run1Vals, run2Vals)
        assertTrue(run1Vals.all { it in 0.0..100.0 })

        val idfNorm = ExpressionEvaluator.evaluate("IDF.NORMAL(0.975, 0, 1)", emptyMap(), demo).asDouble()!!
        assertEquals(1.95996, idfNorm, 1e-3)

        val rvNorm = ExpressionEvaluator.evaluate("RV.NORMAL(۱۰, ۲)", emptyMap(), demo).asDouble()
        assertNotNull(rvNorm)
    }

    @Test
    fun `weighted descriptives, crosstabs ordinal measures, tamhane t2, regression save, and MR crosstabs work accurately`() {
        val demo = SampleDatasets.createDemoSav()
        val weightedDs = demo.copy(weightVariable = "ownpda")
        val descRes = StatisticsEngine.runDescriptivesAdvanced(
            dataset = weightedDs,
            variableNames = listOf("age", "income"),
            config = com.example.engine.DescriptivesConfig(),
            options = AppOptions(),
            syntaxUsed = "DESCRIPTIVES VARIABLES=age income."
        )
        assertTrue(descRes.section.nodes.any { it is OutputNode.PivotTableNode })

        val crossSec = StatisticsEngine.runCrosstabs(
            dataset = demo,
            rowVarName = "ownpda",
            colVarName = "internet",
            layerVarName = null,
            cells = CrosstabsCellsConfig(
                observedCount = true,
                includeChiSquare = true,
                includeGamma = true,
                includeSomersD = true,
                includeKendallTauB = true,
                includeKendallTauC = true,
                includeSpearman = true,
                includeEta = true
            ),
            options = AppOptions(),
            syntaxUsed = "CROSSTABS /TABLES=ownpda BY internet /STATISTICS=CHISQ GAMMA SOMERSD BTAU CTAU CORR ETA."
        )
        val crossTitles = crossSec.nodes.filterIsInstance<OutputNode.PivotTableNode>().map { it.title }
        assertTrue(crossTitles.any { it.contains("Symmetric Measures") })
        assertTrue(crossTitles.any { it.contains("Directional Measures") })

        val anovaSec = com.example.engine.InferentialAndScaleEngine.runOneWayAnova(
            dataset = demo,
            dependentVars = listOf("income"),
            factorVarName = "ed",
            includeDescriptives = false,
            includeHomogeneity = true,
            includeWelch = true,
            postHocMethods = setOf(com.example.engine.PostHocMethod.TAMHANE_T2),
            confidenceLevel = 0.95,
            options = AppOptions(),
            syntaxUsed = "ONEWAY income BY ed /POSTHOC=T2."
        )
        val anovaPivots = anovaSec.nodes.filterIsInstance<OutputNode.PivotTableNode>()
        assertTrue(anovaPivots.any { p -> p.records.any { r -> (r.dimensions["Method"] ?: "").contains("Tamhane") } })

        val regRes = com.example.engine.MultivariateAndRegressionEngine.runLinearRegressionWithSave(
            dataset = demo,
            depVarName = "income",
            blocks = listOf(listOf("age", "employ")),
            method = com.example.engine.RegressionMethod.ENTER,
            includeCollinearity = true,
            includeDurbinWatson = true,
            includeR2Change = false,
            includeConfidenceIntervals = true,
            saveConfig = com.example.engine.LinearRegressionSaveConfig(
                saveUnstdPred = true,
                saveStdPred = true,
                saveUnstdResid = true,
                saveStdResid = true,
                saveCooks = true,
                saveLeverage = true
            ),
            options = AppOptions(),
            syntaxUsed = "REGRESSION /DEPENDENT income /METHOD=ENTER age employ /SAVE PRED ZPRED RESID ZRESID COOK LEVER."
        )
        val savedDs = regRes.updatedDataset!!
        listOf("PRE_1", "ZPR_1", "RES_1", "ZRE_1", "COO_1", "LEV_1").forEach { col ->
            assertTrue("Missing saved column $col", savedDs.variables.any { it.name == col })
        }

        val mrCross = com.example.engine.NonparametricAndSurvivalEngine.runMultipleResponseCrosstabs(
            dataset = demo,
            setName = "\$Tech",
            varNames = listOf("ownpda", "internet"),
            dichotomiesMode = true,
            countedValue = "1",
            groupVarName = "gender",
            options = AppOptions(),
            syntaxUsed = "MULT RESPONSE GROUPS=\$Tech (ownpda internet (1)) /TABLES=\$Tech BY gender."
        )
        assertTrue(mrCross.nodes.filterIsInstance<OutputNode.PivotTableNode>().size >= 2)
    }

    @Test
    fun `expanded syntax engine executes IF, COUNT, AUTORECODE, RANK, NPAR TESTS, and GLM`() {
        val demo = SampleDatasets.createDemoSav()
        val script = """
            IF (age >= 40) senior_flag = 1.
            COUNT tech_cnt = ownpda internet (1).
            AUTORECODE VARIABLES=marital /INTO marital_code.
            RANK VARIABLES=income /RANK INTO r_income.
            NPAR TESTS /BINOMIAL (0.50)=gender.
            GLM age income BY gender.
        """.trimIndent()
        val blocks = SyntaxEngine.parseCommandBlocks(script)
        assertEquals(6, blocks.size)

        var curDs = demo
        val outputs = mutableListOf<OutputSection>()
        for (blk in blocks) {
            val res = SyntaxEngine.executeBlock(blk, curDs, AppOptions())
            res.updatedDataset?.let { curDs = it }
            res.newOutputSection?.let { outputs.add(it) }
        }
        assertTrue(curDs.variables.any { it.name == "senior_flag" })
        assertTrue(curDs.variables.any { it.name == "tech_cnt" })
        assertTrue(curDs.variables.any { it.name == "marital_code" })
        assertTrue(curDs.variables.any { it.name == "r_income" })
        assertTrue(outputs.any { it.title.contains("Binomial") })
        assertTrue(outputs.any { it.title.contains("GLM") })
    }
}

