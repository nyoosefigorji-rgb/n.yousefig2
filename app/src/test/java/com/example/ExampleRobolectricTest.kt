package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.DatasetRepository
import com.example.data.ExcelReader
import com.example.data.SavFileCodec
import com.example.data.TextEncodingOption
import com.example.model.AppLanguage
import com.example.model.AppOptions
import com.example.model.CellAlignment
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.DatasetSaveFormat
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.RecentFileEntry
import com.example.model.RecentFileSource
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.normalizeDigits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `default options use english and require legal acceptance`() {
        val opts = AppOptions()
        assertEquals(AppLanguage.EN, opts.language)
        assertFalse(opts.legalAccepted)
        assertEquals(0.05, opts.defaultAlpha, 1e-6)
        assertTrue(opts.defaultMissingPairwise)
        assertTrue(opts.highlightSigAtAlpha)
    }

    @Test
    fun `statistical alpha and missing options persist across repository reloads`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)
        val custom = AppOptions(
            defaultAlpha = 0.01,
            defaultMissingPairwise = false,
            highlightSigAtAlpha = false
        )
        repo.saveOptions(custom)
        val reloaded = repo.loadOptions()
        assertEquals(0.01, reloaded.defaultAlpha, 1e-6)
        assertFalse(reloaded.defaultMissingPairwise)
        assertFalse(reloaded.highlightSigAtAlpha)
    }

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("StatLab Studio", appName)
    }

    @Test
    fun `persian digits normalize to ascii numbers`() {
        assertEquals("1234.5", normalizeDigits("۱۲۳۴٫۵"))
        assertEquals("987", normalizeDigits("٩٨٧"))
    }

    @Test
    fun `windows 1256 persian csv bytes decode accurately`() {
        val persianCsv = "نام,شهر,سن\r\nپروين,تهران,28\r\nگلاب,شيراز,35"
        val cp1256Bytes = persianCsv.toByteArray(Charset.forName("windows-1256"))
        val decoded = ExcelReader.decodeTextBytes(cp1256Bytes, TextEncodingOption.AUTO)
        assertTrue("Expected نام in $decoded", decoded.contains("نام"))
        assertTrue("Expected تهران in $decoded", decoded.contains("تهران"))
        assertTrue("Expected گلاب in $decoded", decoded.contains("گلاب"))
        assertTrue("Expected شيراز in $decoded", decoded.contains("شيراز"))

        // Also verify UTF-16LE BOM (Excel Unicode Text export)
        val utf16Csv = "\uFEFFنام\tشهر\nسارا\tتهران"
        val utf16Decoded = ExcelReader.decodeTextBytes(utf16Csv.toByteArray(Charsets.UTF_16LE), TextEncodingOption.AUTO)
        assertTrue(utf16Decoded.contains("سارا"))
        assertTrue(utf16Decoded.contains("تهران"))
    }

    @Test
    fun `multi sheet xlsx with persian sheet names and cells parses completely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)
        val xlsxBytes = buildSampleMultiSheetXlsx()

        assertTrue(ExcelReader.isExcelFile(xlsxBytes, "گزارش.xlsx"))
        val workbook = ExcelReader.parseWorkbook(xlsxBytes, "گزارش.xlsx")

        assertEquals(2, workbook.sheets.size)
        assertEquals("داده‌های_اول", workbook.sheets[0].name)
        assertEquals("نتایج_دوم", workbook.sheets[1].name)

        val secondSheetDs = repo.datasetFromExcelSheet("گزارش.xlsx", workbook.sheets[1], hasHeaderRow = true, normalizePersianDigits = true)
        assertEquals(2, secondSheetDs.variables.size)
        assertEquals("شهر", secondSheetDs.variables[0].name)
        assertEquals("امتیاز", secondSheetDs.variables[1].name)
        assertEquals(VariableType.NUMERIC, secondSheetDs.variables[1].type)
        assertEquals("تهران", secondSheetDs.cases[0]["شهر"])
        assertEquals("95.5", secondSheetDs.cases[0]["امتیاز"])
    }

    @Test
    fun `save dataset as json csv and xlsx round trips cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)

        val vars = listOf(
            VariableDef(
                name = "نام",
                type = VariableType.STRING,
                width = 24,
                decimals = 0,
                label = "نام شرکت‌کننده",
                align = CellAlignment.LEFT,
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "نمره",
                type = VariableType.NUMERIC,
                width = 8,
                decimals = 2,
                label = "نمره آزمون",
                valueLabels = mapOf("100" to "عالی"),
                missing = MissingSpec.Discrete(listOf("999")),
                align = CellAlignment.RIGHT,
                measure = MeasurementLevel.SCALE
            )
        )
        val colIdx = CompactRowMap.buildIndex(vars.map { it.name })
        val ds = Dataset(
            id = "test_roundtrip_1",
            name = "آزمون_نهایی",
            fileName = "آزمون_نهایی.json",
            description = "Test Persian dataset",
            variables = vars,
            cases = listOf(
                CompactRowMap(colIdx, arrayOf("دکتر یوسفی", "98.5")),
                CompactRowMap(colIdx, arrayOf("سارا, احمدی", "84"))
            )
        )

        // 1. STATLAB_JSON round-trip preserves metadata + cases
        val jsonOut = ByteArrayOutputStream()
        repo.saveDatasetToStream(ds, DatasetSaveFormat.STATLAB_JSON, jsonOut)
        val parsedJsonDs = repo.tryParseStatLabJson(jsonOut.toByteArray())
        assertNotNull(parsedJsonDs)
        assertEquals("آزمون_نهایی", parsedJsonDs!!.name)
        assertEquals("عالی", parsedJsonDs.variables[1].valueLabels["100"])
        assertTrue(parsedJsonDs.variables[1].missing is MissingSpec.Discrete)
        assertEquals("دکتر یوسفی", parsedJsonDs.cases[0]["نام"])
        assertEquals("84", parsedJsonDs.cases[1]["نمره"])

        // 2. CSV_UTF8 starts with UTF-8 BOM and decodes escaped Persian commas cleanly
        val csvOut = ByteArrayOutputStream()
        repo.saveDatasetToStream(ds, DatasetSaveFormat.CSV_UTF8, csvOut)
        val csvBytes = csvOut.toByteArray()
        assertEquals(0xEF.toByte(), csvBytes[0])
        assertEquals(0xBB.toByte(), csvBytes[1])
        assertEquals(0xBF.toByte(), csvBytes[2])
        val decodedCsv = ExcelReader.decodeTextBytes(csvBytes, TextEncodingOption.AUTO)
        assertTrue(decodedCsv.contains("\"سارا, احمدی\""))
        assertTrue(decodedCsv.contains("دکتر یوسفی"))

        // 3. EXCEL_XLSX export parses cleanly back via ExcelReader
        val xlsxOut = ByteArrayOutputStream()
        repo.saveDatasetToStream(ds, DatasetSaveFormat.EXCEL_XLSX, xlsxOut)
        val xlsxBytes = xlsxOut.toByteArray()
        assertTrue(ExcelReader.isExcelFile(xlsxBytes, "آزمون.xlsx"))
        val wb = ExcelReader.parseWorkbook(xlsxBytes, "آزمون.xlsx")
        assertEquals(1, wb.sheets.size)
        val reimported = repo.datasetFromExcelSheet("آزمون.xlsx", wb.sheets[0], hasHeaderRow = true, normalizePersianDigits = true)
        assertEquals(2, reimported.cases.size)
        assertEquals("دکتر یوسفی", reimported.cases[0]["نام"])
        assertEquals("98.5", reimported.cases[0]["نمره"])
        assertEquals("سارا, احمدی", reimported.cases[1]["نام"])
        assertEquals("84", reimported.cases[1]["نمره"])

        // 4. Standard SPSS_SAV is first/default in DatasetSaveFormat and writes genuine binary $FL2 .sav
        assertEquals(DatasetSaveFormat.SPSS_SAV, DatasetSaveFormat.entries.first())
        val savOut = ByteArrayOutputStream()
        repo.saveDatasetToStream(ds, DatasetSaveFormat.SPSS_SAV, savOut)
        val savBytes = savOut.toByteArray()
        assertTrue(SavFileCodec.isSavFile(savBytes, "آزمون_نهایی.sav"))
        assertEquals("\$FL2", String(savBytes, 0, 4, Charsets.US_ASCII))

        val parsedSavDs = repo.tryParseSpssSav(savBytes, "آزمون_نهایی.sav")
        assertNotNull(parsedSavDs)
        assertEquals(2, parsedSavDs!!.variables.size)
        assertEquals("نام", parsedSavDs.variables[0].name)
        assertEquals("نام شرکت‌کننده", parsedSavDs.variables[0].label)
        assertEquals(VariableType.STRING, parsedSavDs.variables[0].type)
        assertEquals("نمره", parsedSavDs.variables[1].name)
        assertEquals("نمره آزمون", parsedSavDs.variables[1].label)
        assertEquals("عالی", parsedSavDs.variables[1].valueLabels["100"])
        assertTrue(parsedSavDs.variables[1].missing is MissingSpec.Discrete)
        assertEquals(2, parsedSavDs.cases.size)
        assertEquals("دکتر یوسفی", parsedSavDs.cases[0]["نام"])
        assertEquals("98.5", parsedSavDs.cases[0]["نمره"])
        assertEquals("سارا, احمدی", parsedSavDs.cases[1]["نام"])
        assertEquals("84", parsedSavDs.cases[1]["نمره"])
    }

    @Test
    fun `sav reader decodes compressed bytecode spss file cleanly`() {
        val baos = ByteArrayOutputStream()
        fun writeI32(v: Int) {
            baos.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeF64(v: Double) {
            baos.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array())
        }
        baos.write("\$FL2".toByteArray(Charsets.US_ASCII))
        baos.write("@(#) SPSS STATISTICS 64-bit".padEnd(60, ' ').toByteArray(Charsets.US_ASCII))
        writeI32(2) // layout
        writeI32(2) // nominal_case_size = 2 slots (1 numeric + 1 short string)
        writeI32(1) // compression = 1 (bytecode)
        writeI32(0) // weight_index
        writeI32(2) // ncases
        writeF64(100.0) // bias
        baos.write("23 Nov 26".toByteArray(Charsets.US_ASCII))
        baos.write("21:45:00".toByteArray(Charsets.US_ASCII))
        baos.write("Compressed Test File".padEnd(64, ' ').toByteArray(Charsets.US_ASCII))
        baos.write(ByteArray(3))

        // Var 1: numeric AGE
        writeI32(2); writeI32(0); writeI32(0); writeI32(0)
        writeI32((5 shl 16) or (8 shl 8) or 0)
        writeI32((5 shl 16) or (8 shl 8) or 0)
        baos.write("AGE     ".toByteArray(Charsets.US_ASCII))

        // Var 2: string CITY (width 8)
        writeI32(2); writeI32(8); writeI32(0); writeI32(0)
        writeI32((1 shl 16) or (8 shl 8))
        writeI32((1 shl 16) or (8 shl 8))
        baos.write("CITY    ".toByteArray(Charsets.US_ASCII))

        // Encoding UTF-8
        writeI32(7); writeI32(20); writeI32(1); writeI32(5)
        baos.write("UTF-8".toByteArray(Charsets.US_ASCII))

        // End dictionary
        writeI32(999); writeI32(0)

        // Compressed opcodes: [125 (age=25), 253 (literal string), 255 (sysmis age), 254 (8 spaces), 252 (eof), 0, 0, 0]
        baos.write(byteArrayOf(125.toByte(), 253.toByte(), 255.toByte(), 254.toByte(), 252.toByte(), 0, 0, 0))
        // Literal 8-byte string for 253: "Tehran  "
        baos.write("Tehran  ".toByteArray(Charsets.UTF_8))

        val ds = SavFileCodec.readSav(baos.toByteArray(), "compressed.sav")
        assertNotNull(ds)
        assertEquals(2, ds!!.variables.size)
        assertEquals("AGE", ds.variables[0].name)
        assertEquals("CITY", ds.variables[1].name)
        assertEquals(2, ds.cases.size)
        assertEquals("25", ds.cases[0]["AGE"])
        assertEquals("Tehran", ds.cases[0]["CITY"])
        assertEquals("", ds.cases[1]["AGE"]) // SYSMIS -> empty missing
        assertEquals("", ds.cases[1]["CITY"]) // 8 spaces -> trimmed empty
    }

    @Test
    fun `recent files persistence deduplicates reorders limits and clears`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)
        repo.clearRecentFiles()
        assertTrue(repo.loadRecentFiles().isEmpty())

        repeat(12) { idx ->
            repo.recordRecentFile(
                RecentFileEntry(
                    id = "ws_$idx",
                    displayName = "dataset_$idx.sav",
                    sourceType = RecentFileSource.WORKSPACE,
                    workspaceDatasetId = "id_$idx",
                    formatExtension = "json",
                    caseCount = idx * 10,
                    varCount = 4
                ),
                maxItems = 10
            )
        }
        val listAfter12 = repo.loadRecentFiles()
        assertEquals(10, listAfter12.size)
        assertEquals("dataset_11.sav", listAfter12.first().displayName)
        assertEquals("dataset_2.sav", listAfter12.last().displayName)

        // Re-recording an existing entry promotes it to top without duplicate
        val afterReorder = repo.recordRecentFile(
            RecentFileEntry(
                id = "ws_5",
                displayName = "dataset_5.sav",
                sourceType = RecentFileSource.WORKSPACE,
                workspaceDatasetId = "id_5",
                formatExtension = "json",
                caseCount = 50,
                varCount = 4
            ),
            maxItems = 10
        )
        assertEquals(10, afterReorder.size)
        assertEquals("dataset_5.sav", afterReorder.first().displayName)
        assertEquals(1, afterReorder.count { it.workspaceDatasetId == "id_5" })

        val cleared = repo.clearRecentFiles()
        assertTrue(cleared.isEmpty())
        assertTrue(repo.loadRecentFiles().isEmpty())
    }

    @Test
    fun `output exporter renders wysiwyg histogram normal curve table styles and valid pdf`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val histNode = com.example.model.OutputNode.ChartNode(
            label = "Histogram of Income",
            chartSpec = com.example.model.ChartSpec(
                chartType = com.example.model.ChartType.HISTOGRAM,
                title = "Income Distribution",
                subtitle = "N = 100",
                footnote = "Source: Survey",
                xAxisLabel = "Income",
                yAxisLabel = "Frequency",
                categories = listOf("10", "20", "30", "40", "50"),
                series = listOf(com.example.model.ChartBarSeries("Freq", listOf(8.0, 22.0, 40.0, 20.0, 10.0))),
                showNormalCurve = true,
                normalMean = 50.0,
                normalStdDev = 10.0,
                sampleCount = 100
            )
        )
        val tableNode = com.example.model.OutputNode.PivotTableNode(
            label = "Descriptives",
            title = "Descriptive Statistics",
            footnote = "Computed cleanly",
            allDimensions = listOf("Var"),
            rowDimensions = listOf("Var"),
            colDimensions = emptyList(),
            metricColumns = listOf("Mean", "Std. Dev."),
            records = listOf(
                com.example.model.PivotRecord(
                    dimensions = mapOf("Var" to "Income"),
                    metrics = mapOf("Mean" to "50.00", "Std. Dev." to "10.00")
                )
            ),
            tableLookStyle = com.example.model.PredefinedTableLooks.BlueYellowContrast
        )
        val extraCharts = listOf(
            com.example.model.OutputNode.ChartNode(
                label = "Box",
                chartSpec = com.example.model.ChartSpec(
                    chartType = com.example.model.ChartType.BOXPLOT,
                    title = "Boxplot",
                    boxplotStats = listOf(com.example.model.BoxplotStats("G1", 10.0, 20.0, 30.0, 40.0, 50.0, 31.0))
                )
            ),
            com.example.model.OutputNode.ChartNode(
                label = "Scatter",
                chartSpec = com.example.model.ChartSpec(
                    chartType = com.example.model.ChartType.SCATTER,
                    title = "Scatter",
                    scatterPoints = listOf(
                        com.example.model.ScatterPoint(1.0, 2.0, "A"),
                        com.example.model.ScatterPoint(3.0, 5.0, "B")
                    )
                )
            ),
            com.example.model.OutputNode.ChartNode(
                label = "PP",
                chartSpec = com.example.model.ChartSpec(
                    chartType = com.example.model.ChartType.PP_PLOT,
                    title = "Normal P-P Plot",
                    scatterPoints = listOf(
                        com.example.model.ScatterPoint(0.1, 0.12),
                        com.example.model.ScatterPoint(0.5, 0.48),
                        com.example.model.ScatterPoint(0.9, 0.89)
                    )
                )
            ),
            com.example.model.OutputNode.ChartNode(
                label = "KM",
                chartSpec = com.example.model.ChartSpec(
                    chartType = com.example.model.ChartType.KAPLAN_MEIER,
                    title = "Survival Functions",
                    categories = listOf("0.0", "5.0", "10.0"),
                    series = listOf(com.example.model.ChartBarSeries("Group 1", listOf(1.0, 0.8, 0.6)))
                )
            ),
            com.example.model.OutputNode.ChartNode(
                label = "Path",
                chartSpec = com.example.model.ChartSpec(
                    chartType = com.example.model.ChartType.PATH_DIAGRAM,
                    title = "Mediation Path",
                    mediationData = com.example.model.MediationDiagramData(
                        xLabel = "X",
                        mLabel = "M",
                        yLabel = "Y",
                        pathA = "0.520",
                        pathB = "0.410",
                        pathC = "0.413",
                        pathCPrime = "0.200",
                        indirectEffect = "0.213",
                        sobelZ = "3.12",
                        sobelP = ".002"
                    )
                )
            )
        )
        val nodes = listOf(histNode, tableNode) + extraCharts

        val html = com.example.export.OutputExporter.buildHtml(nodes)
        assertTrue(html.contains("#D4C98E"))
        assertTrue(html.contains("#475569"))
        assertTrue(html.contains("#0F172A"))
        assertTrue(html.contains("Mean = 50.00"))
        assertTrue(html.contains("Std. Dev. = 10.00"))
        assertTrue(html.contains("N = 100"))
        assertTrue(html.contains("#0F3A7D")) // BlueYellowContrast header background
        assertTrue(html.contains("Sobel Z = 3.12"))

        val bmp = android.graphics.Bitmap.createBitmap(560, 260, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val rect = android.graphics.RectF(0f, 0f, 560f, 260f)
        nodes.filterIsInstance<com.example.model.OutputNode.ChartNode>().forEach { chartNode ->
            com.example.export.OutputExporter.renderChartOnCanvas(context, chartNode.chartSpec, canvas, rect)
        }
        bmp.recycle()

        val rtf = com.example.export.OutputExporter.buildRtf(nodes)
        assertTrue(rtf.contains("{\\rtf1"))
        val csv = com.example.export.OutputExporter.buildCsv(nodes)
        assertTrue(csv.contains("Descriptive Statistics"))
        val plain = com.example.export.OutputExporter.buildPlainText(nodes)
        assertTrue(plain.contains("Income"))
    }

    @Test
    fun `streaming xlsx parser matches byte array parser for multi sheet persian workbook`() {
        val xlsxBytes = buildSampleMultiSheetXlsx()
        val streamed = ExcelReader.parseWorkbookFromStream(
            openStream = { java.io.ByteArrayInputStream(xlsxBytes) },
            fileName = "گزارش.xlsx"
        )
        val buffered = ExcelReader.parseWorkbook(xlsxBytes, "گزارش.xlsx")
        assertEquals(buffered.sheets.size, streamed.sheets.size)
        for (i in buffered.sheets.indices) {
            assertEquals(buffered.sheets[i].name, streamed.sheets[i].name)
            assertEquals(buffered.sheets[i].rows, streamed.sheets[i].rows)
        }
    }

    @Test
    fun `startup recent prompt shows when recent files exist and decline opens file menu`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = DatasetRepository(app)
        repo.clearRecentFiles()

        val vmNoRecent = com.example.viewmodel.StatLabViewModel(app)
        assertFalse(vmNoRecent.uiState.value.showStartupRecentPrompt)
        assertEquals(0, vmNoRecent.uiState.value.openFileMenuSignal)

        repo.recordRecentFile(
            RecentFileEntry(
                id = "sample_EmployeeData.sav",
                displayName = "EmployeeData.sav",
                sourceType = RecentFileSource.SAMPLE,
                formatExtension = "sav",
                caseCount = 120,
                varCount = 6
            )
        )

        val vmWithRecent = com.example.viewmodel.StatLabViewModel(app)
        assertTrue(vmWithRecent.uiState.value.showStartupRecentPrompt)
        assertEquals("EmployeeData.sav", vmWithRecent.uiState.value.recentFiles.first().displayName)

        vmWithRecent.declineReopenLastFile()
        assertFalse(vmWithRecent.uiState.value.showStartupRecentPrompt)
        assertEquals(1, vmWithRecent.uiState.value.openFileMenuSignal)

        vmWithRecent.confirmReopenLastFile()
        assertFalse(vmWithRecent.uiState.value.showStartupRecentPrompt)
        repo.clearRecentFiles()
    }

    @Test
    fun `streaming excel preview caps at 50 rows and single sheet stream imports target sheet only`() {
        val xlsxBytes = buildLargeFirstSheetMultiSheetXlsx(firstSheetRowCount = 75)
        val previewWb = ExcelReader.parseWorkbookPreviewFromStream(
            openStream = { java.io.ByteArrayInputStream(xlsxBytes) },
            fileName = "large_report.xlsx",
            maxPreviewRows = 50
        )
        assertEquals(2, previewWb.sheetPreviews.size)
        val sheet1 = previewWb.sheetPreviews[0]
        val sheet2 = previewWb.sheetPreviews[1]
        assertEquals(75, sheet1.totalRows)
        assertEquals(50, sheet1.previewRows.size)
        assertEquals("نتایج_دوم", sheet2.name)
        assertEquals("xl/worksheets/sheet2.xml", sheet2.targetPath)

        val importedSheet2 = ExcelReader.parseSingleXlsxSheetToDataset(
            openStream = { java.io.ByteArrayInputStream(xlsxBytes) },
            targetPath = sheet2.targetPath,
            sheetName = sheet2.name,
            workbookFileName = "large_report.xlsx",
            hasHeaderRow = true,
            normalizePersianDigits = true,
            sanitizeVarName = { raw -> raw.trim().ifBlank { "var" } }
        )
        assertEquals(2, importedSheet2.variables.size)
        assertEquals("شهر", importedSheet2.variables[0].name)
        assertEquals("امتیاز", importedSheet2.variables[1].name)
        assertEquals(1, importedSheet2.cases.size)
        assertEquals("تهران", importedSheet2.cases[0]["شهر"])
        assertEquals("95.5", importedSheet2.cases[0]["امتیاز"])
    }

    @Test
    fun `dataset repository summary index json streaming and csv uri streaming work end to end`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DatasetRepository(context)

        val vars = listOf(
            VariableDef(name = "id", type = VariableType.NUMERIC, measure = MeasurementLevel.SCALE),
            VariableDef(name = "city", type = VariableType.STRING, measure = MeasurementLevel.NOMINAL)
        )
        val idx = CompactRowMap.buildIndex(listOf("id", "city"))
        val ds1 = Dataset(
            id = "summary_test_1",
            name = "SurveyAlpha",
            fileName = "alpha.sav",
            variables = vars,
            cases = listOf(
                CompactRowMap(idx, arrayOf("1", "Tehran")),
                CompactRowMap(idx, arrayOf("2", "Shiraz"))
            )
        )
        val ds2 = Dataset(
            id = "summary_test_2",
            name = "SurveyBeta",
            fileName = "beta.sav",
            variables = vars,
            cases = listOf(CompactRowMap(idx, arrayOf("10", "Tabriz")))
        )
        repo.saveDataset(ds1)
        repo.saveDataset(ds2)

        val summaries = repo.listSavedDatasetSummaries()
        val s1 = summaries.firstOrNull { it.id == "summary_test_1" }
        val s2 = summaries.firstOrNull { it.id == "summary_test_2" }
        assertNotNull(s1)
        assertNotNull(s2)
        assertEquals("SurveyAlpha", s1!!.name)
        assertEquals(2, s1.caseCount)
        assertEquals(2, s1.varCount)
        assertEquals(1, s2!!.caseCount)

        val loaded1 = repo.loadSavedDatasetById("summary_test_1")
        assertNotNull(loaded1)
        assertEquals("Tehran", loaded1!!.cases[0]["city"])
        assertEquals("Shiraz", loaded1.cases[1]["city"])

        // Streaming CSV import via file Uri with Windows-1256 Persian encoding
        val tempCsv = java.io.File(context.cacheDir, "persian_stream_test.csv")
        val csvContent = "نام,شهر,نمره\r\nپروين,تهران,92\r\nمريم,شيراز,88\r\n"
        tempCsv.writeBytes(csvContent.toByteArray(Charset.forName("windows-1256")))
        val uri = android.net.Uri.fromFile(tempCsv)
        val peeked = repo.peekTextFromUri(uri, TextEncodingOption.AUTO)
        assertNotNull(peeked)
        assertTrue(peeked!!.contains("پروين"))

        val parsedCsv = repo.parseDelimitedFromUri(
            uri = uri,
            encoding = TextEncodingOption.WINDOWS_1256,
            config = com.example.data.TextImportConfig(
                rawText = "",
                delimiters = setOf(',')
            )
        )
        assertEquals(3, parsedCsv.variables.size)
        assertEquals(2, parsedCsv.cases.size)
        assertEquals("پروين", parsedCsv.cases[0][parsedCsv.variables[0].name])
        assertEquals("88", parsedCsv.cases[1][parsedCsv.variables[2].name])
        tempCsv.delete()
    }

    @Test
    fun `viewmodel outline delete unhide reorder and delta cell undo redo work properly`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = DatasetRepository(app)
        repo.clearRecentFiles()
        val vm = com.example.viewmodel.StatLabViewModel(app)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Generate 2 output sections via public procedures
        vm.runFrequencies(
            varNames = listOf("marital"),
            displayTables = true,
            statsConfig = com.example.engine.FrequenciesStatsConfig(mean = true),
            chartConfig = com.example.engine.FrequenciesChartConfig()
        )
        waitUntil { !vm.uiState.value.isBusy && vm.uiState.value.outputSections.size == 1 }

        vm.runDescriptives(listOf("age"))
        waitUntil { !vm.uiState.value.isBusy && vm.uiState.value.outputSections.size == 2 }

        val sec0 = vm.uiState.value.outputSections[0]
        val sec1 = vm.uiState.value.outputSections[1]

        // Hide -> ensureSectionVisible restores visibility
        vm.toggleSectionVisible(sec0.id)
        assertFalse(vm.uiState.value.outputSections.first { it.id == sec0.id }.isVisible)
        vm.ensureSectionVisible(sec0.id)
        assertTrue(vm.uiState.value.outputSections.first { it.id == sec0.id }.isVisible)

        // Reorder sec1 up to index 0
        vm.moveSection(sec1.id, -1)
        assertEquals(sec1.id, vm.uiState.value.outputSections[0].id)

        // Delete sec1
        vm.deleteOutputSection(sec1.id)
        assertEquals(1, vm.uiState.value.outputSections.size)
        assertEquals(sec0.id, vm.uiState.value.outputSections[0].id)

        // Delta cell undo/redo
        val origAge = vm.uiState.value.dataset.cases[0]["age"].orEmpty()
        vm.updateDataCell(0, "age", "99")
        assertEquals("99", vm.uiState.value.dataset.cases[0]["age"])
        assertTrue(vm.uiState.value.undoAvailable)

        vm.undo()
        assertEquals(origAge, vm.uiState.value.dataset.cases[0]["age"].orEmpty())
        assertTrue(vm.uiState.value.redoAvailable)

        vm.redo()
        assertEquals("99", vm.uiState.value.dataset.cases[0]["age"])
    }

    @Test
    fun `viewmodel weight cases recode means power analysis and about dialog work end to end`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val repo = DatasetRepository(app)
        repo.clearRecentFiles()
        val vm = com.example.viewmodel.StatLabViewModel(app)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Weight Cases ON & OFF
        vm.applyWeightCases("age")
        assertEquals("age", vm.uiState.value.dataset.weightVariable)
        vm.applyWeightCases(null)
        assertEquals(null, vm.uiState.value.dataset.weightVariable)

        // Recode into Different Variables
        vm.applyRecodeVariables(
            srcVars = listOf("age"),
            targetNames = listOf("age_grp"),
            targetLabels = listOf("Age Group"),
            intoDifferent = true,
            rules = listOf(
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.LOWEST_TO, value1 = "35", targetValue = "1"),
                com.example.engine.RecodeRule(com.example.engine.RecodeMatchType.ELSE, targetValue = "2")
            ),
            copyUnmatched = false,
            convertNumericStrings = true
        )
        waitUntil { !vm.uiState.value.isBusy && vm.uiState.value.dataset.variables.any { it.name == "age_grp" } }

        // Compare Means > Means...
        vm.runCompareMeansSubgroups(
            com.example.ui.dialogs.MeansSubgroupsUiConfig(
                depVars = listOf("income"),
                groupVar = "age_grp",
                alpha = 0.05,
                includeAnova = true,
                includeLinearity = true
            )
        )
        waitUntil { !vm.uiState.value.isBusy && vm.uiState.value.outputSections.any { it.title == "Means" } }

        // Utilities > Power & Sample Size Analysis
        vm.runPowerAnalysis(
            testType = com.example.engine.PowerTestType.INDEPENDENT_T,
            effectSize = 0.50,
            alpha = 0.05,
            targetPower = 0.80,
            twoTailed = true,
            numGroups = 2,
            numPredictors = 1
        )
        waitUntil { !vm.uiState.value.isBusy && vm.uiState.value.outputSections.any { it.title.contains("Power") } }

        // Open About Software Dialog
        vm.openDialog(com.example.viewmodel.ActiveDialog.AboutSoftware)
        assertTrue(vm.uiState.value.activeDialog is com.example.viewmodel.ActiveDialog.AboutSoftware)
        vm.closeDialog()
        assertTrue(vm.uiState.value.activeDialog is com.example.viewmodel.ActiveDialog.None)

        // Ensure hidden subsection node becomes visible together with its parent section
        val sec = vm.uiState.value.outputSections.first()
        val firstNode = sec.nodes.first()
        vm.toggleNodeVisible(sec.id, firstNode.id)
        vm.toggleSectionVisible(sec.id)
        assertFalse(vm.uiState.value.outputSections.first { it.id == sec.id }.isVisible)
        assertFalse(vm.uiState.value.outputSections.first { it.id == sec.id }.nodes.first { it.id == firstNode.id }.isVisible)
        vm.ensureNodeVisible(sec.id, firstNode.id)
        assertTrue(vm.uiState.value.outputSections.first { it.id == sec.id }.isVisible)
        assertTrue(vm.uiState.value.outputSections.first { it.id == sec.id }.nodes.first { it.id == firstNode.id }.isVisible)
    }

    private fun waitUntil(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (predicate()) return
            if (System.currentTimeMillis() >= deadline) break
            Thread.sleep(20)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private fun buildLargeFirstSheetMultiSheetXlsx(firstSheetRowCount: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun putXml(path: String, xml: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putXml(
                "xl/workbook.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="BulkSheet" sheetId="1" r:id="rId1"/>
                    <sheet name="نتایج_دوم" sheetId="2" r:id="rId2"/>
                  </sheets>
                </workbook>
                """.trimIndent()
            )
            putXml(
                "xl/_rels/workbook.xml.rels",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                </Relationships>
                """.trimIndent()
            )
            putXml(
                "xl/sharedStrings.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="4" uniqueCount="4">
                  <si><t>شهر</t></si>
                  <si><t>امتیاز</t></si>
                  <si><t>تهران</t></si>
                  <si><t>۹۵٫۵</t></si>
                </sst>
                """.trimIndent()
            )
            val sheet1Rows = buildString {
                append("""<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                for (r in 1..firstSheetRowCount) {
                    append("""<row r="$r"><c r="A$r"><v>$r</v></c></row>""")
                }
                append("</sheetData></worksheet>")
            }
            putXml("xl/worksheets/sheet1.xml", sheet1Rows)
            putXml(
                "xl/worksheets/sheet2.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>0</v></c>
                      <c r="B1" t="s"><v>1</v></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="s"><v>2</v></c>
                      <c r="B2" t="s"><v>3</v></c>
                    </row>
                  </sheetData>
                </worksheet>
                """.trimIndent()
            )
        }
        return baos.toByteArray()
    }

    private fun buildSampleMultiSheetXlsx(): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun putXml(path: String, xml: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            putXml(
                "xl/workbook.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="داده‌های_اول" sheetId="1" r:id="rId1"/>
                    <sheet name="نتایج_دوم" sheetId="2" r:id="rId2"/>
                  </sheets>
                </workbook>
                """.trimIndent()
            )
            putXml(
                "xl/_rels/workbook.xml.rels",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                </Relationships>
                """.trimIndent()
            )
            putXml(
                "xl/sharedStrings.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="6" uniqueCount="6">
                  <si><t>نام</t></si>
                  <si><t>مریم</t></si>
                  <si><t>شهر</t></si>
                  <si><t>امتیاز</t></si>
                  <si><t>تهران</t></si>
                  <si><t>۹۵٫۵</t></si>
                </sst>
                """.trimIndent()
            )
            putXml(
                "xl/worksheets/sheet1.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1"><c r="A1" t="s"><v>0</v></c></row>
                    <row r="2"><c r="A2" t="s"><v>1</v></c></row>
                  </sheetData>
                </worksheet>
                """.trimIndent()
            )
            putXml(
                "xl/worksheets/sheet2.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>2</v></c>
                      <c r="B1" t="s"><v>3</v></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="s"><v>4</v></c>
                      <c r="B2" t="s"><v>5</v></c>
                    </row>
                  </sheetData>
                </worksheet>
                """.trimIndent()
            )
        }
        return baos.toByteArray()
    }
}
