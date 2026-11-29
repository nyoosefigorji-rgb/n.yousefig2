package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.DatasetRepository
import com.example.data.SampleDatasets
import com.example.engine.AggregateFunc
import com.example.engine.ClusterAndGlmEngine
import com.example.engine.CompatibilityStatus
import com.example.engine.CurveModelType
import com.example.engine.DistanceMeasure
import com.example.engine.DistanceTarget
import com.example.engine.EngineOptimizations
import com.example.engine.ExtendedDataTransformEngine
import com.example.engine.ExtendedProceduresEngine
import com.example.engine.FrequenciesChartConfig
import com.example.engine.FrequenciesStatsConfig
import com.example.engine.HierarchicalDistance
import com.example.engine.HierarchicalLinkage
import com.example.engine.MemoryResourceGuard
import com.example.engine.MultivariateAndRegressionEngine
import com.example.engine.PivotTableBuilder
import com.example.engine.RankFunctionType
import com.example.engine.RankTieMode
import com.example.engine.RegressionMethod
import com.example.engine.ReportFileExtractor
import com.example.engine.ReportFileKind
import com.example.engine.ResearchWorkflowEngine
import com.example.engine.RestructureMode
import com.example.engine.StatisticsEngine
import com.example.engine.TwoStepCriterion
import com.example.engine.TwoStepDistance
import com.example.export.ExportFormat
import com.example.export.ExportOptions
import com.example.export.OutputExporter
import com.example.model.AppOptions
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.ErrorBarType
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PivotRecord
import com.example.model.PredefinedTableLooks
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.viewmodel.StatLabViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResourceAndStabilityTest {

    @Test
    fun `memory resource guard reports bounded budgets and triggers trimmers safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryResourceGuard.init(context)

        val snap = MemoryResourceGuard.currentSnapshot()
        assertTrue(snap.maxBytes > 0L)
        assertTrue(snap.memoryClassMb >= 16)
        assertTrue(MemoryResourceGuard.columnCacheBudgetBytes() >= 8L * 1024L * 1024L)
        assertTrue(MemoryResourceGuard.pivotCacheBudgetBytes() >= 3L * 1024L * 1024L)
        assertTrue(MemoryResourceGuard.undoBudgetBytes() >= 4L * 1024L * 1024L)
        assertTrue(MemoryResourceGuard.adaptiveChunkSize(2048) in 256..2048)
        assertFalse(MemoryResourceGuard.canSafelyAllocate(Long.MAX_VALUE / 4L))

        var trimmed = false
        MemoryResourceGuard.registerCacheTrimmer("test_trimmer") { trimmed = true }
        try {
            MemoryResourceGuard.releaseAfterProcedure(triggerLightTrim = true)
            assertTrue(trimmed)
        } finally {
            MemoryResourceGuard.unregisterCacheTrimmer("test_trimmer")
        }
    }

    @Test
    fun `dataset column cache tracks bytes enforces thread safety and releases cleanly`() {
        val vars = listOf(
            VariableDef("x", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("grp", VariableType.STRING, 16, 0, measure = MeasurementLevel.NOMINAL)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = (0 until 500).map { i ->
            CompactRowMap(idx, arrayOf((i * 1.5).toString(), "G_${i % 5}"))
        }
        val ds = Dataset(id = "cache_ds", name = "Cache", fileName = "cache.sav", variables = vars, cases = cases)

        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 8).map {
                pool.submit(Callable {
                    val col = ds.getNumericColumn("x")
                    val sCol = ds.getStringDictColumn("grp")
                    col.size to sCol.dictionary.size
                })
            }
            for (f in futures) {
                val (nLen, dSize) = f.get()
                assertEquals(500, nLen)
                assertEquals(5, dSize)
            }
        } finally {
            pool.shutdownNow()
        }

        assertTrue(ds.cachedColumnBytes() > 0L)
        assertTrue(ds.estimateFootprintBytes() >= ds.cachedColumnBytes())
        ds.releaseColumnCaches()
        assertEquals(0L, ds.cachedColumnBytes())
    }

    @Test
    fun `pivot table cache tracks byte footprint and resets on clear`() {
        PivotTableBuilder.clearCache()
        assertEquals(0L, PivotTableBuilder.cachedBytes())
        val node = OutputNode.PivotTableNode(
            label = "Test Table",
            title = "Test Table",
            allDimensions = listOf("Row"),
            rowDimensions = listOf("Row"),
            colDimensions = emptyList(),
            metricColumns = listOf("N", "Mean"),
            records = (1..40).map {
                PivotRecord(mapOf("Row" to "R$it"), mapOf("N" to "$it", "Mean" to "${it * 1.25}"))
            },
            tableLookStyle = PredefinedTableLooks.byId("default")
        )
        val grid = PivotTableBuilder.buildGrid(node)
        assertEquals(40, grid.rows.size)
        assertTrue(PivotTableBuilder.cachedBytes() > 0L)
        PivotTableBuilder.clearCache()
        assertEquals(0L, PivotTableBuilder.cachedBytes())
    }

    @Test
    fun `weighted percentiles with ties match exact cumulative weights without Pair boxing`() {
        val vars = listOf(
            VariableDef(
                "score",
                VariableType.NUMERIC,
                8,
                2,
                missing = MissingSpec.Discrete(listOf("999")),
                measure = MeasurementLevel.SCALE
            ),
            VariableDef("wt", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        // Weighted observations: 10 (w=1), 20 (w=3), 30 (w=2), 999 (missing, ignored), 30 (w=4) -> totalW=10
        // Sorted values: 10(w=1, cum=1), 20(w=3, cum=4), 30(w=2, cum=6), 30(w=4, cum=10)
        // P25 -> 2.5 -> 20.0; Median (P50) -> 5.0 -> 30.0; P75 -> 7.5 -> 30.0
        val rows = listOf(
            CompactRowMap(idx, arrayOf("30", "2")),
            CompactRowMap(idx, arrayOf("10", "1")),
            CompactRowMap(idx, arrayOf("999", "5")),
            CompactRowMap(idx, arrayOf("20", "3")),
            CompactRowMap(idx, arrayOf("30", "4"))
        )
        val ds = Dataset(
            id = "wt_ds",
            name = "Weighted",
            fileName = "wt.sav",
            variables = vars,
            cases = rows,
            weightVariable = "wt"
        )
        val sec = StatisticsEngine.runFrequencies(
            dataset = ds,
            variableNames = listOf("score"),
            displayFrequencyTables = false,
            statsConfig = FrequenciesStatsConfig(mean = true, median = true, quartiles = true),
            chartConfig = FrequenciesChartConfig(),
            options = AppOptions(viewerShowLog = false),
            syntaxUsed = "FREQUENCIES score."
        )
        val statsNode = sec.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Statistics" }
        val byStat = statsNode.records.associate { it.dimensions["Statistic"] to it.metrics["Value"] }
        assertEquals("10", byStat["N Valid"])
        assertEquals("5", byStat["N Missing"])
        assertEquals("20.0000", byStat["Percentiles 25"])
        assertEquals("30.0000", byStat["Median"])
        assertEquals("30.0000", byStat["Percentiles 75"])

        // Also test primitive stable sort stability directly on equal keys
        val k = doubleArrayOf(5.0, 2.0, 5.0, 1.0, 2.0)
        val w = doubleArrayOf(10.0, 20.0, 30.0, 40.0, 50.0)
        EngineOptimizations.sortParallelDoublesStable(k, w, k.size)
        assertEquals(listOf(1.0, 2.0, 2.0, 5.0, 5.0), k.toList())
        assertEquals(listOf(40.0, 20.0, 50.0, 10.0, 30.0), w.toList())
    }

    @Test
    fun `scatter chart uses bounded reservoir sampling while keeping exact sampleCount`() {
        val vars = listOf(
            VariableDef("x", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("y", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = (1..4200).map { i ->
            CompactRowMap(idx, arrayOf(i.toString(), (i * 2.0).toString()))
        }
        val ds = Dataset(id = "scat_ds", name = "Scatter5k", fileName = "scat.sav", variables = vars, cases = cases)

        val chart = StatisticsEngine.buildChart(
            dataset = ds,
            chartType = ChartType.SCATTER,
            xVarName = "x",
            yVarName = "y",
            clusterVarName = null,
            statistic = ChartStatistic.COUNT,
            errorBarType = ErrorBarType.NONE,
            title = "Scatter",
            subtitle = "",
            footnote = "",
            showNormalCurve = false,
            options = AppOptions(viewerShowLog = false)
        )
        assertEquals(1500, chart.scatterPoints.size)
        assertEquals(4200, chart.sampleCount)
    }

    @Test
    fun `linear regression direct column builder matches exact analytical coefficients`() {
        val vars = listOf(
            VariableDef("x1", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("x2", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("y", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        // y = 3 + 2*x1 - 1*x2 + small exact orthogonal noise (mean zero)
        val raw = listOf(
            arrayOf("1", "0", "5"),
            arrayOf("2", "1", "6"),
            arrayOf("3", "0", "9"),
            arrayOf("4", "2", "9"),
            arrayOf("5", "1", "12"),
            arrayOf("6", "3", "12"),
            arrayOf("7", "2", "15"),
            arrayOf("8", "4", "15")
        )
        val ds = Dataset(
            id = "reg_ds",
            name = "RegExact",
            fileName = "reg.sav",
            variables = vars,
            cases = raw.map { CompactRowMap(idx, it) }
        )

        val sec = MultivariateAndRegressionEngine.runLinearRegression(
            dataset = ds,
            depVarName = "y",
            blocks = listOf(listOf("x1", "x2")),
            method = RegressionMethod.ENTER,
            includeCollinearity = true,
            includeDurbinWatson = true,
            includeR2Change = false,
            includeConfidenceIntervals = false,
            includeConstant = true,
            options = AppOptions(viewerShowLog = false),
            syntaxUsed = "REGRESSION /DEPENDENT y /METHOD=ENTER x1 x2."
        )
        val coeff = sec.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Coefficients" }
        val byPred = coeff.records.associateBy { it.dimensions["Predictor"] }
        assertEquals(3.0, byPred["(Constant)"]!!.metrics["B"]!!.toDouble(), 1e-2)
        assertEquals(2.0, byPred["x1"]!!.metrics["B"]!!.toDouble(), 1e-2)
        assertEquals(-1.0, byPred["x2"]!!.metrics["B"]!!.toDouble(), 1e-2)
    }

    @Test
    fun `json reader parses both variables-first and cases-first into CompactRowMap identically`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)

        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 4, 0, measure = MeasurementLevel.NOMINAL),
            VariableDef("city", VariableType.STRING, 16, 0, measure = MeasurementLevel.NOMINAL)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val ds = Dataset(
            id = "json_stream_ds",
            name = "StreamTest",
            fileName = "stream.json",
            variables = vars,
            cases = listOf(
                CompactRowMap(idx, arrayOf("1", "Tehran")),
                CompactRowMap(idx, arrayOf("2", "Shiraz"))
            )
        )
        val baos = ByteArrayOutputStream()
        repo.writeDatasetJsonStream(ds, baos)
        val parsedDirect = repo.tryParseStatLabJsonStream(ByteArrayInputStream(baos.toByteArray()))!!
        assertEquals(2, parsedDirect.cases.size)
        assertTrue(parsedDirect.cases.first() is CompactRowMap)
        assertEquals("Tehran", parsedDirect.cases[0]["city"])
        assertEquals("2", parsedDirect.cases[1]["id"])

        val casesFirstJson = """
            {
              "id": "cf_1",
              "name": "CasesFirst",
              "cases": [{"id": "10", "city": "Tabriz"}],
              "variables": [
                {"name": "id", "type": "NUMERIC", "width": 4, "decimals": 0},
                {"name": "city", "type": "STRING", "width": 16, "decimals": 0}
              ]
            }
        """.trimIndent()
        val parsedFallback = repo.tryParseStatLabJsonStream(casesFirstJson.byteInputStream())!!
        assertEquals(1, parsedFallback.cases.size)
        assertTrue(parsedFallback.cases.first() is CompactRowMap)
        assertEquals("Tabriz", parsedFallback.cases[0]["city"])
    }

    @Test
    fun `viewModel releaseUnusedResources and onTrimMemory never delete output sections`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = StatLabViewModel(app)
        vm.runFrequencies(
            varNames = listOf("marital"),
            displayTables = true,
            statsConfig = FrequenciesStatsConfig(mean = true),
            chartConfig = FrequenciesChartConfig()
        )
        // Wait briefly for compute executor and drain MainLooper for viewModelScope continuation
        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.outputSections.isEmpty() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val initialSections = vm.uiState.value.outputSections.size
        assertTrue("Expected at least 1 output section", initialSections >= 1)

        vm.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(initialSections, vm.uiState.value.outputSections.size)

        vm.releaseUnusedResources()
        assertEquals(initialSections, vm.uiState.value.outputSections.size)
    }

    @Test
    fun `cluster and glm engines complete cleanly with memory guards enabled`() {
        val vars = listOf(
            VariableDef("g", VariableType.NUMERIC, 4, 0, measure = MeasurementLevel.NOMINAL),
            VariableDef("a", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("b", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = listOf(
            CompactRowMap(idx, arrayOf("1", "1.0", "2.0")),
            CompactRowMap(idx, arrayOf("1", "1.5", "2.5")),
            CompactRowMap(idx, arrayOf("1", "2.0", "3.0")),
            CompactRowMap(idx, arrayOf("2", "8.0", "9.0")),
            CompactRowMap(idx, arrayOf("2", "8.5", "9.5")),
            CompactRowMap(idx, arrayOf("2", "9.0", "10.0"))
        )
        val ds = Dataset(id = "cg_ds", name = "CG", fileName = "cg.sav", variables = vars, cases = cases)
        val km = ClusterAndGlmEngine.runKMeansCluster(ds, listOf("a", "b"), 2, options = AppOptions(viewerShowLog = false), syntaxUsed = "QUICK CLUSTER")
        assertTrue(km.section.nodes.any { it is OutputNode.PivotTableNode })
        val ts = ClusterAndGlmEngine.runTwoStepCluster(ds, listOf("a", "b"), emptyList(), TwoStepDistance.EUCLIDEAN, TwoStepCriterion.BIC, true, 4, 2, false, AppOptions(viewerShowLog = false), "TWOSTEP CLUSTER")
        assertTrue(ts.section.nodes.any { it is OutputNode.PivotTableNode })
    }

    @Test
    fun `five english xlsx sample datasets load cleanly within limits`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(5, SampleDatasets.catalog.size)
        assertTrue(SampleDatasets.catalog.all { it.fileName.endsWith(".xlsx") && it.assetPath != null })
        SampleDatasets.catalog.forEach { entry ->
            val ds = SampleDatasets.loadAssetXlsx(context, entry.assetPath!!, entry.fileName)
            assertEquals(entry.casesCount, ds.cases.size)
            assertEquals(entry.varsCount, ds.variables.size)
            assertTrue(ds.cases.size <= 500)
            assertTrue(ds.variables.size <= 20)
        }
    }

    @Test
    fun `execution timestamp rule prints start plus end within 60s and only end over 60s`() {
        val t0 = 1_750_000_000_000L
        val shortRun = OutputSection.formatExecutionTimestamp(t0, t0 + 15_000L, isPersian = false)
        assertTrue(shortRun.contains("Start:") && shortRun.contains("End:"))
        val longRun = OutputSection.formatExecutionTimestamp(t0, t0 + 95_000L, isPersian = false)
        assertFalse(longRun.contains("Start:"))
        assertTrue(longRun.contains("End Time:"))
    }

    @Test
    fun `export sections generates PDF and HTML with book-style TOC and page numbers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sec = OutputSection(
            id = "sec_exp",
            title = "Descriptive Analysis",
            nodes = listOf(
                OutputNode.TitleNode(id = "t1", text = "Descriptive Analysis"),
                OutputNode.TextNode(id = "txt1", title = "Note", body = "Sample N=240")
            )
        )
        val html = OutputExporter.buildHtml(listOf(sec), ExportOptions(includeTableOfContents = true, includePageNumbers = true))
        assertTrue(html.contains("Table of Contents"))
        assertTrue(html.contains("1. Descriptive Analysis"))
        assertTrue(html.contains("#node_sec_exp_txt1"))

        val rtfOut = ByteArrayOutputStream()
        OutputExporter.exportSectionsToStream(context, listOf(sec), ExportFormat.WORD_RTF, rtfOut, ExportOptions(true, true))
        val rtfStr = rtfOut.toString(Charsets.UTF_8.name())
        assertTrue(rtfStr.contains("Table of Contents"))
        assertTrue(rtfStr.contains("Page "))

        val txtOut = ByteArrayOutputStream()
        OutputExporter.exportSectionsToStream(context, listOf(sec), ExportFormat.PLAIN_TEXT, txtOut, ExportOptions(true, true))
        val txtStr = txtOut.toString(Charsets.UTF_8.name())
        assertTrue(txtStr.contains("TABLE OF CONTENTS"))
        assertTrue(txtStr.contains("Page 1"))

        val pdfLayout = OutputExporter.computePdfTocLayout(context, listOf(sec), ExportOptions(includeTableOfContents = true, includePageNumbers = true))
        assertEquals(1, pdfLayout.tocPageCount)
        assertTrue(pdfLayout.totalPages >= 2)
        assertTrue(pdfLayout.tocEntries.any { it.isSectionHeader && it.pageNumber == 2 })
    }

    @Test
    fun `research workflow extractor and engine audit docx report and produce 10 part synthesis in memory`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)
        val beforeSummaries = repo.listSavedDatasetSummaries().size
        val ds = SampleDatasets.createDemoSav()

        // Create a valid DOCX stream in memory mentioning demo variables and a conflicting N
        val docxStream = ByteArrayOutputStream()
        ZipOutputStream(docxStream).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>Independent Samples T Test on income and age (N = 240)</w:t></w:r></w:p>
                    <w:p><w:r><w:t>t = 2.450, p = 0.015, Mean = 58.20</w:t></w:r></w:p>
                  </w:body>
                </w:document>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }

        val extract = ReportFileExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(docxStream.toByteArray()),
            fileName = "clinical_report.docx",
            sourceId = "EXT-1"
        )
        assertTrue(extract.readable)
        assertTrue(extract.extractedText.contains("t = 2.450"))

        val outlineSec = StatisticsEngine.runFrequencies(
            dataset = ds,
            variableNames = listOf("marital"),
            displayFrequencyTables = false,
            statsConfig = FrequenciesStatsConfig(mean = true),
            chartConfig = FrequenciesChartConfig(),
            options = AppOptions(viewerShowLog = false),
            syntaxUsed = "FREQUENCIES marital."
        )

        val result = ResearchWorkflowEngine.synthesizeReport(
            dataset = ds,
            selectedSections = listOf(outlineSec),
            externalExtracts = listOf(extract),
            isPersian = false
        )
        assertEquals(CompatibilityStatus.MATCHED, result.compatibilities.first().status)
        assertEquals("Research Synthesis Report", result.reportSection.title)
        assertTrue(result.reportSection.nodes.size >= 10)
        // Confirm zero permanent DB writes occurred
        assertEquals(beforeSummaries, repo.listSavedDatasetSummaries().size)
    }

    @Test
    fun `extended data transform procedures compute accurate aggregate recode rank count validate and restructure`() {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 4, 0, measure = MeasurementLevel.NOMINAL),
            VariableDef("grp", VariableType.STRING, 8, 0, measure = MeasurementLevel.NOMINAL),
            VariableDef("x1", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("x2", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = listOf(
            CompactRowMap(idx, arrayOf("1", "B", "10", "2")),
            CompactRowMap(idx, arrayOf("2", "A", "20", "4")),
            CompactRowMap(idx, arrayOf("3", "A", "30", "4")),
            CompactRowMap(idx, arrayOf("4", "B", "40", "2"))
        )
        val ds = Dataset(id = "ext_dt", name = "ExtDt", fileName = "ext.sav", variables = vars, cases = cases)
        val opts = AppOptions(viewerShowLog = false)

        val agg = ExtendedDataTransformEngine.runAggregate(
            ds, listOf("grp"), listOf("x1"), setOf(AggregateFunc.MEAN, AggregateFunc.N), true, opts, "AGGREGATE"
        )
        assertEquals(2, agg.updatedDataset!!.cases.size)

        val autoRec = ExtendedDataTransformEngine.runAutomaticRecode(
            ds, listOf("grp"), listOf("grp_rec"), ascendingOrder = true, treatBlankStringAsMissing = true, options = opts, syntaxUsed = "AUTORECODE"
        )
        val recDs = autoRec.updatedDataset!!
        assertEquals("2", recDs.cases[0]["grp_rec"])
        assertEquals("1", recDs.cases[1]["grp_rec"])

        val ranked = ExtendedDataTransformEngine.runRankCases(
            ds, listOf("x1"), null, ascendingRank1Smallest = true, tieMode = RankTieMode.MEAN, rankTypes = setOf(RankFunctionType.RANK), options = opts, syntaxUsed = "RANK"
        )
        assertEquals("1.0000", ranked.updatedDataset!!.cases[0]["Rx1"])

        val counted = ExtendedDataTransformEngine.runCountValuesWithinCases(
            ds, "cnt4", "", listOf("x1", "x2"), "4..10", opts, "COUNT"
        )
        assertEquals("1", counted.updatedDataset!!.cases[0]["cnt4"])
        assertEquals("1", counted.updatedDataset.cases[1]["cnt4"])

        val validated = ExtendedDataTransformEngine.runValidateData(ds, listOf("x1", "x2"), "id", 3.0, opts, "VALIDATE")
        assertTrue(validated.nodes.filterIsInstance<OutputNode.PivotTableNode>().size >= 2)

        val longRes = ExtendedDataTransformEngine.runRestructure(
            ds, RestructureMode.WIDE_TO_LONG, "id", listOf("x1", "x2"), "time", "score", opts, "VARSTOCASES"
        )
        assertEquals(8, longRes.updatedDataset!!.cases.size)

        val wideRes = ExtendedDataTransformEngine.runRestructure(
            longRes.updatedDataset, RestructureMode.LONG_TO_WIDE, "id", emptyList(), "time", "score", opts, "CASESTOVARS"
        )
        assertEquals(4, wideRes.updatedDataset!!.cases.size)
    }

    @Test
    fun `extended analytical procedures compute accurate outputs and enforce cluster cap`() {
        val vars = listOf(
            VariableDef("num", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("den", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("time", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE),
            VariableDef("status", VariableType.NUMERIC, 4, 0, measure = MeasurementLevel.NOMINAL),
            VariableDef("score", VariableType.NUMERIC, 8, 2, measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val cases = (1..24).map { i ->
            val st = if (i % 2 == 0) "1" else "0"
            val sc = if (i % 2 == 0) (80.0 + i).toString() else (30.0 + i).toString()
            CompactRowMap(idx, arrayOf((i * 2.5).toString(), (i * 1.25).toString(), (i * 1.5).toString(), st, sc))
        }
        val ds = Dataset(id = "ext_an", name = "ExtAn", fileName = "ext_an.sav", variables = vars, cases = cases)
        val opts = AppOptions(viewerShowLog = false)

        val ratio = ExtendedProceduresEngine.runRatioStatistics(ds, "num", "den", null, 0.95, opts, "RATIO")
        assertTrue(ratio.nodes.any { it is OutputNode.PivotTableNode })

        val dist = ExtendedProceduresEngine.runDistances(ds, listOf("num", "den", "score"), DistanceTarget.VARIABLES, DistanceMeasure.EUCLIDEAN, true, opts, "PROXIMITIES")
        assertTrue(dist.nodes.any { it is OutputNode.PivotTableNode })

        val curve = ExtendedProceduresEngine.runCurveEstimation(ds, "num", "den", setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC), true, opts, "CURVEFIT")
        assertTrue(curve.nodes.any { it is OutputNode.ChartNode })

        val hcl = ExtendedProceduresEngine.runHierarchicalCluster(ds, listOf("num", "score"), 3, HierarchicalLinkage.WARD, HierarchicalDistance.SQUARED_EUCLIDEAN, true, true, opts, "CLUSTER")
        assertEquals(24, hcl.updatedDataset!!.cases.size)
        assertTrue(hcl.section.nodes.filterIsInstance<OutputNode.PivotTableNode>().size >= 2)

        val life = ExtendedProceduresEngine.runLifeTables(ds, "time", "status", "1", null, 5.0, opts, "SURVIVAL")
        assertTrue(life.nodes.any { it is OutputNode.ChartNode })

        val cox = ExtendedProceduresEngine.runCoxRegression(ds, "time", "status", "1", listOf("score"), 0.95, opts, "COXREG")
        assertTrue(cox.nodes.filterIsInstance<OutputNode.PivotTableNode>().size >= 2)

        val acf = ExtendedProceduresEngine.runAutocorrelations(ds, listOf("score"), 6, 0, opts, "ACF")
        assertTrue(acf.nodes.any { it is OutputNode.ChartNode })

        val roc = ExtendedProceduresEngine.runRocCurve(ds, listOf("score"), "status", "1", true, 0.95, true, true, opts, "ROC")
        val aucTable = roc.nodes.filterIsInstance<OutputNode.PivotTableNode>().first { it.label == "Area Under the Curve" }
        assertTrue(aucTable.records.first().metrics["Area"]!!.toDouble() > 0.9)
    }

    @Test
    fun `research workflow wizard accepts txt word excel csv html rtf and rejects pdf`() {
        assertFalse(ReportFileExtractor.SUPPORTED_MIME_TYPES.contains("application/pdf"))
        assertTrue(ReportFileExtractor.SUPPORTED_MIME_TYPES.contains("text/html"))
        assertTrue(ReportFileExtractor.SUPPORTED_MIME_TYPES.contains("application/rtf"))
        assertTrue(ReportFileExtractor.isSupportedSelection("notes.txt"))
        assertTrue(ReportFileExtractor.isSupportedSelection("table.csv"))
        assertTrue(ReportFileExtractor.isSupportedSelection("report.doc"))
        assertTrue(ReportFileExtractor.isSupportedSelection("report.docx"))
        assertTrue(ReportFileExtractor.isSupportedSelection("sheet.xls"))
        assertTrue(ReportFileExtractor.isSupportedSelection("sheet.xlsx"))
        assertTrue(ReportFileExtractor.isSupportedSelection("output.html"))
        assertTrue(ReportFileExtractor.isSupportedSelection("output.htm"))
        assertTrue(ReportFileExtractor.isSupportedSelection("output.rtf"))
        assertFalse(ReportFileExtractor.isSupportedSelection("paper.pdf", "application/pdf"))
        assertFalse(ReportFileExtractor.isSupportedSelection("photo.png", "image/png"))

        val txtExtract = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream("Independent Samples T Test\nt = 3.12, p = 0.002, N = 120".toByteArray()),
            "summary.txt",
            "EXT-TXT"
        )
        assertEquals(ReportFileKind.TXT, txtExtract.fileKind)
        assertTrue(txtExtract.readable)
        assertTrue(txtExtract.extractedText.contains("t = 3.12"))

        val csvExtract = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream("Variable,Mean,p\nage,34.5,0.012\n".toByteArray()),
            "results.csv",
            "EXT-CSV"
        )
        assertEquals(ReportFileKind.CSV, csvExtract.fileKind)
        assertTrue(csvExtract.readable)
        assertTrue(csvExtract.extractedText.contains("Variable=age"))
        assertTrue(csvExtract.extractedText.contains("Mean=34.5"))
        assertTrue(csvExtract.extractedText.contains("p=0.012"))

        val htmlBytes = """
            <html><head><style>body{color:#000}</style><script>var x=1;</script></head>
            <body><h2>ANOVA Output</h2><table><tr><th>Factor</th><th>F</th><th>p</th></tr>
            <tr><td>group</td><td>4.56</td><td>0.014</td></tr></table></body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val htmlExtract = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream(htmlBytes),
            "anova_export.html",
            "EXT-HTML"
        )
        assertEquals(ReportFileKind.HTML, htmlExtract.fileKind)
        assertTrue(htmlExtract.readable)
        assertTrue(htmlExtract.extractedText.contains("ANOVA Output"))
        assertTrue(htmlExtract.extractedText.contains("group | 4.56 | 0.014"))
        assertFalse(htmlExtract.extractedText.contains("var x=1"))

        val rtfContent = """{\rtf1\ansi\ansicpg1256{\fonttbl{\f0 Arial;}}Independent T-Test\par t = 2.89, p = 0.005, N = 90\par}"""
        val rtfExtract = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream(rtfContent.toByteArray(Charsets.ISO_8859_1)),
            "report.rtf",
            "EXT-RTF"
        )
        assertEquals(ReportFileKind.RTF, rtfExtract.fileKind)
        assertTrue(rtfExtract.readable)
        assertTrue(rtfExtract.extractedText.contains("t = 2.89"))
        assertFalse(rtfExtract.extractedText.contains("Arial"))

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val xlsxExtract = ctx.assets.open("samples/clinical_trial_500.xlsx").use { stream ->
            ReportFileExtractor.extractFromStream(stream, "clinical_trial_500.xlsx", "EXT-XLSX")
        }
        assertEquals(ReportFileKind.XLSX, xlsxExtract.fileKind)
        assertTrue(xlsxExtract.readable)
        assertTrue(xlsxExtract.pages.isNotEmpty())

        val pdfExtract = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream("%PDF-1.4 dummy".toByteArray()),
            "blocked.pdf",
            "EXT-PDF"
        )
        assertEquals(ReportFileKind.UNSUPPORTED, pdfExtract.fileKind)
        assertFalse(pdfExtract.readable)
    }

    @Test
    fun `persian unicode and fonts export cleanly in rtf html csv and plain text`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val faTitle = "گزارش تحلیل آماری"
        val faBody = "میانگین نمرات برابر با ۴۵.۲۰ است."
        val sec = OutputSection(
            id = "sec_fa",
            title = faTitle,
            nodes = listOf(
                OutputNode.TitleNode(id = "t_fa", text = faTitle),
                OutputNode.TextNode(id = "txt_fa", title = "توضیح", body = faBody)
            )
        )

        val rtfBytes = ByteArrayOutputStream()
        OutputExporter.exportSectionsToStream(context, listOf(sec), ExportFormat.WORD_RTF, rtfBytes, ExportOptions(false, false))
        val rtfRaw = rtfBytes.toString(Charsets.US_ASCII.name())
        assertTrue(rtfRaw.contains("\\ansicpg1256"))
        assertTrue(rtfRaw.contains("\\fcharset178 Vazirmatn"))
        assertTrue(rtfRaw.contains("\\u1711?")) // 'گ'
        assertTrue(rtfRaw.contains("\\rtlpar"))
        val rtfRoundTrip = ReportFileExtractor.extractFromStream(
            ByteArrayInputStream(rtfBytes.toByteArray()),
            "persian_export.rtf",
            "RTF-FA"
        )
        assertTrue(rtfRoundTrip.readable)
        assertTrue(rtfRoundTrip.extractedText.contains(faTitle))
        assertTrue(rtfRoundTrip.extractedText.contains("میانگین"))

        val htmlBytes = ByteArrayOutputStream()
        OutputExporter.exportSectionsToStream(context, listOf(sec), ExportFormat.HTML, htmlBytes, ExportOptions(false, false))
        val htmlArr = htmlBytes.toByteArray()
        assertEquals(0xEF.toByte(), htmlArr[0])
        assertEquals(0xBB.toByte(), htmlArr[1])
        assertEquals(0xBF.toByte(), htmlArr[2])
        val htmlStr = String(htmlArr, Charsets.UTF_8)
        assertTrue(htmlStr.contains("Vazirmatn"))
        assertTrue(htmlStr.contains(faTitle))

        val txtBytes = ByteArrayOutputStream()
        OutputExporter.exportSectionsToStream(context, listOf(sec), ExportFormat.PLAIN_TEXT, txtBytes, ExportOptions(false, false))
        val txtArr = txtBytes.toByteArray()
        assertEquals(0xEF.toByte(), txtArr[0])
        assertEquals(0xBB.toByte(), txtArr[1])
        assertEquals(0xBF.toByte(), txtArr[2])
        assertTrue(String(txtArr, Charsets.UTF_8).contains(faBody))
    }
}
