package com.example.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import kotlin.math.min

import com.example.engine.EngineCancellation
import com.example.model.CellAlignment
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.normalizeDigits

enum class TextEncodingOption(val label: String, val charsetName: String?) {
    AUTO("Auto-Detect (UTF-8 / Persian ANSI)", null),
    UTF_8("UTF-8 (Unicode)", "UTF-8"),
    WINDOWS_1256("Windows-1256 (Persian / Arabic ANSI)", "windows-1256"),
    UTF_16LE("UTF-16 LE (Unicode Text)", "UTF-16LE"),
    UTF_16BE("UTF-16 BE", "UTF-16BE"),
    ISO_8859_6("ISO-8859-6 (Arabic)", "ISO-8859-6")
}

data class ExcelSheet(
    val name: String,
    val rows: List<List<String>>
)

data class ExcelSheetPreview(
    val index: Int,
    val name: String,
    val targetPath: String = "",
    val totalRows: Int,
    val colCount: Int,
    val previewRows: List<List<String>>
)

data class ExcelWorkbook(
    val fileName: String,
    val formatLabel: String,
    val sheets: List<ExcelSheet>,
    val sheetPreviews: List<ExcelSheetPreview> = sheets.mapIndexed { idx, s ->
        ExcelSheetPreview(
            index = idx,
            name = s.name,
            targetPath = "",
            totalRows = s.rows.size,
            colCount = s.rows.maxOfOrNull { it.size } ?: 0,
            previewRows = s.rows.take(50)
        )
    }
)

private class NonClosingInputStream(input: InputStream) : FilterInputStream(input) {
    override fun close() {
        // Leave underlying ZipInputStream open for subsequent entries
    }
}

object ExcelReader {

    private const val STREAM_BUFFER_SIZE = 128 * 1024
    private const val MAX_INTERN_POOL = 16_384

    private val xmlFactoryLocal = object : ThreadLocal<XmlPullParserFactory>() {
        override fun initialValue(): XmlPullParserFactory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
    }

    private fun internString(pool: HashMap<String, String>, value: String): String {
        if (value.isEmpty() || value.length > 96) return value
        val existing = pool[value]
        if (existing != null) return existing
        if (pool.size < MAX_INTERN_POOL) {
            pool[value] = value
        }
        return value
    }

    fun decodeTextBytes(bytes: ByteArray, option: TextEncodingOption = TextEncodingOption.AUTO): String {
        if (bytes.isEmpty()) return ""
        val chosen = option.charsetName
        if (chosen != null) {
            return stripBom(String(bytes, Charset.forName(chosen)))
        }
        // Check BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // Try strict UTF-8
        val strictUtf8 = runCatching {
            val dec = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strictUtf8 != null) return stripBom(strictUtf8)

        // Fallback to Windows-1256 (most common Excel Persian ANSI encoding)
        return runCatching {
            stripBom(String(bytes, Charset.forName("windows-1256")))
        }.getOrElse { stripBom(String(bytes, Charsets.UTF_8)) }
    }

    private fun stripBom(s: String): String = s.removePrefix("\uFEFF")

    fun isExcelFile(bytes: ByteArray, fileName: String): Boolean {
        val lower = fileName.lowercase()
        if (isZipHeader(bytes) || isOle2Header(bytes)) return true
        if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) return true
        val head = decodeTextBytes(bytes.copyOf(min(bytes.size, 1024))).trimStart().lowercase()
        return head.contains("<workbook") && head.contains("worksheet") ||
            (head.contains("<html") && head.contains("<table"))
    }

    fun isZipStream(openStream: () -> InputStream?): Boolean {
        return openStream()?.use { raw ->
            val hdr = ByteArray(4)
            val read = raw.read(hdr)
            read >= 4 && isZipHeader(hdr)
        } ?: false
    }

    fun parseWorkbookFromStream(openStream: () -> InputStream?, fileName: String): ExcelWorkbook {
        val header = ByteArray(8)
        var hdrLen = 0
        openStream()?.use { raw ->
            BufferedInputStream(raw, 8192).use { bis ->
                hdrLen = bis.read(header)
            }
        } ?: throw IllegalArgumentException("Unable to open Excel stream")

        if (hdrLen >= 4 && isZipHeader(header)) {
            return parseXlsxFromStream(openStream, fileName)
        }
        val allBytes = openStream()?.use { raw ->
            BufferedInputStream(raw, STREAM_BUFFER_SIZE).readBytes()
        } ?: throw IllegalArgumentException("Unable to read Excel file")
        return parseWorkbook(allBytes, fileName)
    }

    /**
     * Memory-safe Excel preview: for `.xlsx`, streams each sheet collecting only [maxPreviewRows]
     * plus total row/column counts instead of materializing all sheets in RAM.
     */
    fun parseWorkbookPreviewFromStream(
        openStream: () -> InputStream?,
        fileName: String,
        maxPreviewRows: Int = 50
    ): ExcelWorkbook {
        val header = ByteArray(8)
        var hdrLen = 0
        openStream()?.use { raw ->
            BufferedInputStream(raw, 8192).use { bis ->
                hdrLen = bis.read(header)
            }
        } ?: throw IllegalArgumentException("Unable to open Excel stream")

        if (hdrLen >= 4 && isZipHeader(header)) {
            return parseXlsxPreviewFromStream(openStream, fileName, maxPreviewRows.coerceAtLeast(1))
        }
        val full = parseWorkbookFromStream(openStream, fileName)
        return full.copy(
            sheetPreviews = full.sheets.mapIndexed { idx, s ->
                ExcelSheetPreview(
                    index = idx,
                    name = s.name,
                    targetPath = "",
                    totalRows = s.rows.size,
                    colCount = s.rows.maxOfOrNull { it.size } ?: 0,
                    previewRows = s.rows.take(maxPreviewRows)
                )
            }
        )
    }

    fun parseWorkbook(bytes: ByteArray, fileName: String): ExcelWorkbook {
        return when {
            isZipHeader(bytes) -> parseXlsxFromStream({ ByteArrayInputStream(bytes) }, fileName)
            isOle2Header(bytes) -> parseOle2Xls(bytes, fileName)
            else -> {
                val text = decodeTextBytes(bytes)
                val trimmed = text.trimStart().lowercase()
                when {
                    trimmed.contains("<worksheet") -> parseSpreadsheetXml(text, fileName)
                    trimmed.contains("<table") -> parseHtmlTables(text, fileName)
                    else -> throw IllegalArgumentException("Unsupported Excel file format")
                }
            }
        }
    }

    private fun isZipHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()

    private fun isOle2Header(bytes: ByteArray): Boolean =
        bytes.size >= 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte() &&
            bytes[4] == 0xA1.toByte() && bytes[5] == 0xB1.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0xE1.toByte()

    // -------------------- Streaming OOXML (.xlsx) --------------------
    private fun parseXlsxFromStream(openStream: () -> InputStream?, fileName: String): ExcelWorkbook {
        val internPool = HashMap<String, String>(1024)
        var sharedStrings: List<String> = emptyList()
        var rels: Map<String, String> = emptyMap()
        var sheetRefs: List<Pair<String, String>> = emptyList()
        val sheetPathsInOrder = mutableListOf<String>()

        // Pass 1: Stream only workbook metadata (workbook.xml, rels, sharedStrings.xml).
        // Worksheet XML entries are skipped via closeEntry() without allocating ByteArrays.
        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val norm = entry.name.trimStart('/').lowercase()
                        when {
                            norm == "xl/sharedstrings.xml" -> {
                                sharedStrings = parseSharedStringsStream(NonClosingInputStream(zis), internPool)
                            }
                            norm == "xl/_rels/workbook.xml.rels" -> {
                                rels = parseWorkbookRelsStream(NonClosingInputStream(zis))
                            }
                            norm == "xl/workbook.xml" -> {
                                sheetRefs = parseWorkbookSheetsStream(NonClosingInputStream(zis))
                            }
                            norm.startsWith("xl/worksheets/") && norm.endsWith(".xml") -> {
                                sheetPathsInOrder.add(norm)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalArgumentException("Unable to open Excel zip stream")

        val wantedTargetToMeta = linkedMapOf<String, Pair<Int, String>>()
        if (sheetRefs.isNotEmpty()) {
            sheetRefs.forEachIndexed { idx, (name, rid) ->
                val target = rels[rid]?.trimStart('/')?.let { t ->
                    if (t.startsWith("xl/", ignoreCase = true)) t.lowercase() else "xl/${t.lowercase()}"
                } ?: "xl/worksheets/sheet${idx + 1}.xml"
                wantedTargetToMeta[target] = idx to name.ifBlank { "Sheet${idx + 1}" }
            }
        } else {
            sheetPathsInOrder.sorted().forEachIndexed { idx, path ->
                wantedTargetToMeta[path] = idx to "Sheet${idx + 1}"
            }
        }

        val parsedByIndex = arrayOfNulls<ExcelSheet>(wantedTargetToMeta.size)

        // Pass 2: Stream only target worksheet XML entries directly through XmlPullParser (zero whole-file ByteArray).
        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val norm = entry.name.trimStart('/').lowercase()
                        val meta = wantedTargetToMeta[norm]
                        if (meta != null) {
                            val rows = parseSheetStream(NonClosingInputStream(zis), sharedStrings, internPool)
                            parsedByIndex[meta.first] = ExcelSheet(meta.second, rows)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val sheets = parsedByIndex.filterNotNull()
        val previews = sheets.mapIndexed { idx, s ->
            val path = wantedTargetToMeta.entries.firstOrNull { it.value.first == idx }?.key.orEmpty()
            ExcelSheetPreview(
                index = idx,
                name = s.name,
                targetPath = path,
                totalRows = s.rows.size,
                colCount = s.rows.maxOfOrNull { it.size } ?: 0,
                previewRows = s.rows.take(50)
            )
        }
        return ExcelWorkbook(fileName, "Excel (.xlsx)", sheets, previews)
    }

    private fun parseXlsxPreviewFromStream(
        openStream: () -> InputStream?,
        fileName: String,
        maxPreviewRows: Int
    ): ExcelWorkbook {
        val internPool = HashMap<String, String>(512)
        var sharedStrings: List<String> = emptyList()
        var rels: Map<String, String> = emptyMap()
        var sheetRefs: List<Pair<String, String>> = emptyList()
        val sheetPathsInOrder = mutableListOf<String>()

        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    EngineCancellation.checkNow()
                    if (!entry.isDirectory) {
                        val norm = entry.name.trimStart('/').lowercase()
                        when {
                            norm == "xl/sharedstrings.xml" -> {
                                sharedStrings = parseSharedStringsStream(NonClosingInputStream(zis), internPool)
                            }
                            norm == "xl/_rels/workbook.xml.rels" -> {
                                rels = parseWorkbookRelsStream(NonClosingInputStream(zis))
                            }
                            norm == "xl/workbook.xml" -> {
                                sheetRefs = parseWorkbookSheetsStream(NonClosingInputStream(zis))
                            }
                            norm.startsWith("xl/worksheets/") && norm.endsWith(".xml") -> {
                                sheetPathsInOrder.add(norm)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalArgumentException("Unable to open Excel zip stream")

        val wantedTargetToMeta = linkedMapOf<String, Pair<Int, String>>()
        if (sheetRefs.isNotEmpty()) {
            sheetRefs.forEachIndexed { idx, (name, rid) ->
                val target = rels[rid]?.trimStart('/')?.let { t ->
                    if (t.startsWith("xl/", ignoreCase = true)) t.lowercase() else "xl/${t.lowercase()}"
                } ?: "xl/worksheets/sheet${idx + 1}.xml"
                wantedTargetToMeta[target] = idx to name.ifBlank { "Sheet${idx + 1}" }
            }
        } else {
            sheetPathsInOrder.sorted().forEachIndexed { idx, path ->
                wantedTargetToMeta[path] = idx to "Sheet${idx + 1}"
            }
        }

        val previewsByIdx = arrayOfNulls<ExcelSheetPreview>(wantedTargetToMeta.size)
        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    EngineCancellation.checkNow()
                    if (!entry.isDirectory) {
                        val norm = entry.name.trimStart('/').lowercase()
                        val meta = wantedTargetToMeta[norm]
                        if (meta != null) {
                            val stats = parseSheetPreviewStream(
                                NonClosingInputStream(zis),
                                sharedStrings,
                                internPool,
                                maxPreviewRows
                            )
                            previewsByIdx[meta.first] = ExcelSheetPreview(
                                index = meta.first,
                                name = meta.second,
                                targetPath = norm,
                                totalRows = stats.totalRows,
                                colCount = stats.colCount,
                                previewRows = stats.previewRows
                            )
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val previews = previewsByIdx.filterNotNull()
        val shallowSheets = previews.map { ExcelSheet(it.name, it.previewRows) }
        return ExcelWorkbook(fileName, "Excel (.xlsx)", shallowSheets, previews)
    }

    /**
     * Streams ONLY the confirmed worksheet [targetPath] into a Dataset via two lightweight passes
     * over the single target sheet entry, never reading other sheets or keeping duplicate raw row lists.
     */
    fun parseSingleXlsxSheetToDataset(
        openStream: () -> InputStream?,
        targetPath: String,
        sheetName: String,
        workbookFileName: String,
        hasHeaderRow: Boolean,
        normalizePersianDigits: Boolean,
        sanitizeVarName: (String) -> String,
        onProgress: ((String) -> Unit)? = null
    ): Dataset {
        val internPool = HashMap<String, String>(1024)
        var sharedStrings: List<String> = emptyList()
        val normalizedTarget = targetPath.trimStart('/').lowercase()

        // Pass 1: Read sharedStrings + Pass 2A on ONLY the selected sheet to infer schema
        var headerRow: List<String> = emptyList()
        var colCount = 0
        var totalNonEmptyRows = 0
        val nonEmptyCounts = ArrayList<Int>()
        val numericCounts = ArrayList<Int>()
        val hasDollarFlags = ArrayList<Boolean>()
        val hasDecimalFlags = ArrayList<Boolean>()
        val maxLens = ArrayList<Int>()

        fun processSchemaRow(rowIdx: Int, cells: List<String>) {
            EngineCancellation.checkInterrupt(rowIdx)
            if (rowIdx == 0 && hasHeaderRow) {
                headerRow = cells.toList()
                if (cells.size > colCount) colCount = cells.size
                return
            }
            if (cells.size > colCount) colCount = cells.size
            for (c in cells.indices) {
                while (nonEmptyCounts.size <= c) {
                    nonEmptyCounts.add(0)
                    numericCounts.add(0)
                    hasDollarFlags.add(false)
                    hasDecimalFlags.add(false)
                    maxLens.add(8)
                }
                val raw = cells[c].trim()
                if (raw.isEmpty()) continue
                nonEmptyCounts[c] = nonEmptyCounts[c] + 1
                if (raw.length > maxLens[c]) maxLens[c] = raw.length
                if (raw.startsWith("$")) hasDollarFlags[c] = true
                val cand = (if (normalizePersianDigits) normalizeDigits(raw) else raw)
                    .replace("$", "").replace(",", "")
                if (cand.toDoubleOrNull() != null) {
                    numericCounts[c] = numericCounts[c] + 1
                    if (cand.contains('.')) hasDecimalFlags[c] = true
                }
            }
        }

        // First stream sharedStrings
        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    EngineCancellation.checkNow()
                    val norm = entry.name.trimStart('/').lowercase()
                    if (!entry.isDirectory && norm == "xl/sharedstrings.xml") {
                        sharedStrings = parseSharedStringsStream(NonClosingInputStream(zis), internPool)
                        break
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalArgumentException("Unable to open Excel file")

        onProgress?.invoke("Inspecting sheet schema...")
        // Stream ONLY targetPath for schema pass
        var foundTarget = false
        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    EngineCancellation.checkNow()
                    val norm = entry.name.trimStart('/').lowercase()
                    if (!entry.isDirectory && (norm == normalizedTarget || (normalizedTarget.isBlank() && norm.startsWith("xl/worksheets/")))) {
                        foundTarget = true
                        streamSheetRows(NonClosingInputStream(zis), sharedStrings, internPool) { rowIdx, rowCells ->
                            totalNonEmptyRows = rowIdx + 1
                            processSchemaRow(rowIdx, rowCells)
                        }
                        break
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        if (!foundTarget || colCount == 0 || totalNonEmptyRows == 0) {
            return Dataset(
                name = "${workbookFileName} [$sheetName]",
                fileName = "${workbookFileName} ($sheetName)",
                description = "Empty Excel sheet '$sheetName'",
                variables = listOf(VariableDef("VAR00001")),
                cases = emptyList()
            )
        }

        val usedNames = HashSet<String>(colCount * 2)
        val variables = ArrayList<VariableDef>(colCount)
        for (c in 0 until colCount) {
            val rawHdr = headerRow.getOrNull(c)?.trim().orEmpty()
            var baseName = sanitizeVarName(rawHdr.ifBlank { "V${c + 1}" })
            while (!usedNames.add(baseName)) {
                baseName += "_1"
            }
            val ne = nonEmptyCounts.getOrElse(c) { 0 }
            val nc = numericCounts.getOrElse(c) { 0 }
            val isNumeric = ne > 0 && nc * 100 >= ne * 85
            val hasDollar = hasDollarFlags.getOrElse(c) { false }
            val hasDec = hasDecimalFlags.getOrElse(c) { false }
            val maxL = maxLens.getOrElse(c) { 8 }
            val inferred = when {
                isNumeric && hasDollar -> VariableType.DOLLAR
                isNumeric -> VariableType.NUMERIC
                else -> VariableType.STRING
            }
            variables.add(
                VariableDef(
                    name = baseName,
                    type = inferred,
                    width = if (inferred == VariableType.STRING) maxL.coerceIn(8, 64) else 8,
                    decimals = if (inferred == VariableType.STRING) 0 else if (hasDec) 2 else 0,
                    label = rawHdr.ifBlank { baseName },
                    align = if (inferred == VariableType.STRING) CellAlignment.LEFT else CellAlignment.RIGHT,
                    measure = if (inferred == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE
                )
            )
        }

        onProgress?.invoke("Streaming $totalNonEmptyRows rows into workspace...")
        val dataStartIdx = if (hasHeaderRow) 1 else 0
        val colIndex = CompactRowMap.buildIndex(variables.map { it.name })
        val cases = ArrayList<Map<String, String>>((totalNonEmptyRows - dataStartIdx).coerceAtLeast(16))

        openStream()?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, STREAM_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    EngineCancellation.checkNow()
                    val norm = entry.name.trimStart('/').lowercase()
                    if (!entry.isDirectory && (norm == normalizedTarget || (normalizedTarget.isBlank() && norm.startsWith("xl/worksheets/")))) {
                        streamSheetRows(NonClosingInputStream(zis), sharedStrings, internPool) { rowIdx, rowCells ->
                            EngineCancellation.checkInterrupt(rowIdx)
                            if (rowIdx >= dataStartIdx) {
                                val vals = Array(colCount) { c ->
                                    val v = variables[c]
                                    val rawCell = rowCells.getOrNull(c).orEmpty().trim()
                                    val cellVal = if (v.type == VariableType.STRING) {
                                        rawCell
                                    } else {
                                        val normNum = (if (normalizePersianDigits) normalizeDigits(rawCell) else rawCell)
                                            .replace("$", "").replace(",", "").trim()
                                        if (normNum.toDoubleOrNull() != null) normNum else ""
                                    }
                                    internString(internPool, cellVal)
                                }
                                cases.add(CompactRowMap(colIndex, vals))
                                if (rowIdx % 2000 == 0) {
                                    onProgress?.invoke("Imported ${cases.size} rows from '$sheetName'...")
                                }
                            }
                        }
                        break
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        internPool.clear()
        sharedStrings = emptyList()
        return Dataset(
            name = "${workbookFileName} [$sheetName]",
            fileName = "${workbookFileName} ($sheetName)",
            description = "Excel sheet '$sheetName' from $workbookFileName (${cases.size} cases, ${variables.size} variables)",
            variables = variables,
            cases = cases
        )
    }

    private fun parseSharedStringsStream(stream: InputStream, internPool: HashMap<String, String>): List<String> {
        val out = ArrayList<String>(256)
        val parser = newXmlParser(stream)
        var inSi = false
        var inPhonetic = false
        var inText = false
        val current = StringBuilder(64)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> { inSi = true; current.clear() }
                    "rPh" -> inPhonetic = true
                    "t" -> if (inSi && !inPhonetic) inText = true
                }
                XmlPullParser.TEXT -> if (inSi && inText && !inPhonetic) {
                    current.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "rPh" -> inPhonetic = false
                    "si" -> {
                        inSi = false
                        EngineCancellation.checkInterrupt(out.size)
                        out.add(internString(internPool, current.toString()))
                    }
                }
            }
            event = parser.next()
        }
        return out
    }

    private fun parseWorkbookRelsStream(stream: InputStream): Map<String, String> {
        val map = HashMap<String, String>(16)
        val parser = newXmlParser(stream)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = target
                }
            }
            event = parser.next()
        }
        return map
    }

    private fun parseWorkbookSheetsStream(stream: InputStream): List<Pair<String, String>> {
        val list = ArrayList<Pair<String, String>>(8)
        val parser = newXmlParser(stream)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                val name = parser.getAttributeValue(null, "name").orEmpty()
                val rid = parser.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                    ?: (0 until parser.attributeCount).firstOrNull { parser.getAttributeName(it) == "r:id" || parser.getAttributeName(it) == "id" }
                        ?.let { parser.getAttributeValue(it) }
                    .orEmpty()
                list.add(name to rid)
            }
            event = parser.next()
        }
        return list
    }

    private data class SheetPreviewStats(
        val totalRows: Int,
        val colCount: Int,
        val previewRows: List<List<String>>
    )

    private fun parseSheetPreviewStream(
        stream: InputStream,
        sst: List<String>,
        internPool: HashMap<String, String>,
        maxPreviewRows: Int
    ): SheetPreviewStats {
        val previewRows = ArrayList<ArrayList<String>>(min(maxPreviewRows, 64))
        var maxCols = 0
        var totalRows = 0
        streamSheetRows(stream, sst, internPool) { rowIdx, row ->
            EngineCancellation.checkInterrupt(rowIdx)
            totalRows++
            if (row.size > maxCols) maxCols = row.size
            if (previewRows.size < maxPreviewRows) {
                previewRows.add(ArrayList(row))
            }
        }
        if (maxCols == 0) return SheetPreviewStats(0, 0, emptyList())
        for (i in previewRows.indices) {
            val r = previewRows[i]
            while (r.size < maxCols) r.add("")
        }
        return SheetPreviewStats(totalRows, maxCols, previewRows)
    }

    private fun parseSheetStream(
        stream: InputStream,
        sst: List<String>,
        internPool: HashMap<String, String>
    ): List<List<String>> {
        val rawRows = ArrayList<ArrayList<String>>(256)
        var maxCols = 0
        streamSheetRows(stream, sst, internPool) { rowIdx, row ->
            EngineCancellation.checkInterrupt(rowIdx)
            if (row.size > maxCols) maxCols = row.size
            rawRows.add(ArrayList(row))
        }
        if (maxCols == 0) return emptyList()
        for (i in rawRows.indices) {
            val r = rawRows[i]
            while (r.size < maxCols) r.add("")
        }
        return rawRows
    }

    private fun streamSheetRows(
        stream: InputStream,
        sst: List<String>,
        internPool: HashMap<String, String>,
        onRow: (rowIdx: Int, row: List<String>) -> Unit
    ) {
        val parser = newXmlParser(stream)
        val currentRow = ArrayList<String>(16)
        var rowCounter = 0
        var inRow = false
        var cellType = ""
        var cellColIdx = -1
        var lastColIdx = -1
        var inV = false
        var inInlineT = false
        val valueBuf = StringBuilder(64)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> {
                        inRow = true
                        currentRow.clear()
                        lastColIdx = -1
                    }
                    "c" -> if (inRow) {
                        val ref = parser.getAttributeValue(null, "r").orEmpty()
                        val parsedIdx = colRefToIndex(ref)
                        cellColIdx = if (parsedIdx >= 0) parsedIdx else lastColIdx + 1
                        lastColIdx = cellColIdx
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        valueBuf.clear()
                    }
                    "v" -> if (inRow) { inV = true; valueBuf.clear() }
                    "t" -> if (inRow && cellType == "inlineStr") { inInlineT = true }
                }
                XmlPullParser.TEXT -> if (inRow && (inV || inInlineT)) {
                    valueBuf.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> inV = false
                    "t" -> inInlineT = false
                    "c" -> if (inRow && cellColIdx >= 0) {
                        val raw = valueBuf.toString()
                        val resolved = when (cellType) {
                            "s" -> raw.trim().toIntOrNull()?.let { sst.getOrNull(it) }.orEmpty()
                            "b" -> if (raw.trim() == "1") "TRUE" else "FALSE"
                            else -> internString(internPool, formatExcelNumericString(raw))
                        }
                        if (resolved.isNotEmpty()) {
                            while (currentRow.size <= cellColIdx) currentRow.add("")
                            currentRow[cellColIdx] = resolved
                        }
                        cellColIdx = -1
                    }
                    "row" -> {
                        inRow = false
                        if (currentRow.any { it.isNotEmpty() }) {
                            onRow(rowCounter++, currentRow)
                        }
                    }
                }
            }
            event = parser.next()
        }
    }

    private fun colRefToIndex(ref: String): Int {
        var col = 0
        var seenLetter = false
        for (ch in ref) {
            if (ch in 'A'..'Z' || ch in 'a'..'z') {
                seenLetter = true
                col = col * 26 + (ch.uppercaseChar().code - 'A'.code + 1)
            } else break
        }
        return if (seenLetter) col - 1 else -1
    }

    // -------------------- Binary OLE2 BIFF8 (.xls) --------------------
    private fun parseOle2Xls(bytes: ByteArray, fileName: String): ExcelWorkbook {
        val stream = extractOle2WorkbookStream(bytes)
            ?: throw IllegalArgumentException("Workbook stream not found inside .xls file")
        val records = parseBiffRecords(stream)

        val sheetsMeta = mutableListOf<Pair<Int, String>>()
        var sst = emptyList<String>()

        var idx = 0
        while (idx < records.size) {
            val (recId, data) = records[idx]
            when (recId) {
                0x0085 -> { // BOUNDSHEET
                    if (data.size >= 8) {
                        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                        val offset = bb.getInt(0)
                        val nameLen = data[6].toInt() and 0xFF
                        val flags = data[7].toInt() and 0xFF
                        val isUtf16 = (flags and 0x01) != 0
                        val sheetName = if (isUtf16) {
                            val byteLen = min(nameLen * 2, data.size - 8)
                            String(data, 8, byteLen, Charsets.UTF_16LE)
                        } else {
                            val byteLen = min(nameLen, data.size - 8)
                            String(data, 8, byteLen, Charset.forName("windows-1256"))
                        }
                        sheetsMeta.add(offset to sheetName)
                    }
                }
                0x00FC -> { // SST (+ possible CONTINUE 0x003C records)
                    val chunks = mutableListOf(data)
                    while (idx + 1 < records.size && records[idx + 1].first == 0x003C) {
                        idx++
                        chunks.add(records[idx].second)
                    }
                    sst = parseBiff8Sst(chunks)
                }
            }
            idx++
        }
        records.clear()

        val sheets = if (sheetsMeta.isNotEmpty()) {
            sheetsMeta.mapIndexed { sIdx, (bofOffset, sName) ->
                val rows = parseBiff8WorksheetAtOffset(stream, bofOffset, sst)
                ExcelSheet(sName.ifBlank { "Sheet${sIdx + 1}" }, rows)
            }
        } else {
            listOf(ExcelSheet("Sheet1", parseBiff8WorksheetAtOffset(stream, 0, sst)))
        }
        return ExcelWorkbook(fileName, "Excel 97-2003 (.xls)", sheets)
    }

    private fun extractOle2WorkbookStream(fileBytes: ByteArray): ByteArray? {
        if (fileBytes.size < 512) return null
        val hdr = ByteBuffer.wrap(fileBytes, 0, 512).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = hdr.getShort(30).toInt() and 0xFFFF
        val miniSectorShift = hdr.getShort(32).toInt() and 0xFFFF
        val sectorSize = 1 shl sectorShift
        val miniSectorSize = 1 shl miniSectorShift
        val firstDirSector = hdr.getInt(48)
        val miniStreamCutoff = hdr.getInt(56)
        val firstMiniFatSector = hdr.getInt(60)
        val numMiniFatSectors = hdr.getInt(64)
        val firstDifatSector = hdr.getInt(68)

        fun sectorOffset(sect: Int): Int = (sect + 1) * sectorSize
        fun readSector(sect: Int): ByteArray {
            val off = sectorOffset(sect)
            if (off < 0 || off + sectorSize > fileBytes.size) return ByteArray(0)
            return fileBytes.copyOfRange(off, off + sectorSize)
        }

        // Build DIFAT -> FAT sector list
        val fatSectors = mutableListOf<Int>()
        for (i in 0 until 109) {
            val s = hdr.getInt(76 + i * 4)
            if (s >= 0) fatSectors.add(s)
        }
        var curDifat = firstDifatSector
        while (curDifat >= 0) {
            val sec = readSector(curDifat)
            if (sec.size < sectorSize) break
            val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
            val entriesPerSec = sectorSize / 4 - 1
            for (i in 0 until entriesPerSec) {
                val s = bb.getInt(i * 4)
                if (s >= 0) fatSectors.add(s)
            }
            curDifat = bb.getInt(entriesPerSec * 4)
        }

        val fat = IntArray(fatSectors.size * (sectorSize / 4)) { -1 }
        fatSectors.forEachIndexed { fIdx, sect ->
            val sec = readSector(sect)
            if (sec.size == sectorSize) {
                val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until sectorSize / 4) {
                    fat[fIdx * (sectorSize / 4) + i] = bb.getInt(i * 4)
                }
            }
        }

        fun readChain(startSector: Int, maxLen: Int = Int.MAX_VALUE): ByteArray {
            val out = ByteArrayOutputStream()
            var cur = startSector
            var safety = 0
            while (cur >= 0 && cur < fat.size && safety++ < 200_000) {
                val sec = readSector(cur)
                if (sec.isEmpty()) break
                out.write(sec)
                cur = fat[cur]
            }
            val arr = out.toByteArray()
            return if (maxLen < arr.size) arr.copyOf(maxLen) else arr
        }

        val dirBytes = readChain(firstDirSector)
        val dirCount = dirBytes.size / 128
        var rootStart = -1
        var rootSize = 0
        var wbStart = -1
        var wbSize = 0

        for (i in 0 until dirCount) {
            val off = i * 128
            val nameBytesLen = (ByteBuffer.wrap(dirBytes, off + 64, 2).order(ByteOrder.LITTLE_ENDIAN).getShort(0).toInt() and 0xFFFF)
            if (nameBytesLen < 2) continue
            val name = String(dirBytes, off, min(nameBytesLen - 2, 64), Charsets.UTF_16LE)
            val objType = dirBytes[off + 66].toInt() and 0xFF
            val startSec = ByteBuffer.wrap(dirBytes, off + 116, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
            val streamSize = ByteBuffer.wrap(dirBytes, off + 120, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
            if (objType == 5) {
                rootStart = startSec
                rootSize = streamSize
            } else if (name.equals("Workbook", true) || name.equals("Book", true)) {
                wbStart = startSec
                wbSize = streamSize
            }
        }
        if (wbStart < 0 || wbSize <= 0) return null
        if (wbSize >= miniStreamCutoff || firstMiniFatSector < 0 || rootStart < 0) {
            return readChain(wbStart, wbSize)
        }

        val miniStream = readChain(rootStart, rootSize)
        val miniFatBytes = readChain(firstMiniFatSector, numMiniFatSectors * sectorSize)
        val miniFatBb = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
        val miniFat = IntArray(miniFatBytes.size / 4) { miniFatBb.getInt(it * 4) }

        val out = ByteArrayOutputStream()
        var cur = wbStart
        var safety = 0
        while (cur >= 0 && cur < miniFat.size && safety++ < 200_000) {
            val mOff = cur * miniSectorSize
            if (mOff + miniSectorSize <= miniStream.size) {
                out.write(miniStream, mOff, miniSectorSize)
            }
            cur = miniFat[cur]
        }
        val res = out.toByteArray()
        return if (wbSize < res.size) res.copyOf(wbSize) else res
    }

    private fun parseBiffRecords(stream: ByteArray): MutableList<Pair<Int, ByteArray>> {
        val list = mutableListOf<Pair<Int, ByteArray>>()
        var pos = 0
        while (pos + 4 <= stream.size) {
            val id = (stream[pos].toInt() and 0xFF) or ((stream[pos + 1].toInt() and 0xFF) shl 8)
            val len = (stream[pos + 2].toInt() and 0xFF) or ((stream[pos + 3].toInt() and 0xFF) shl 8)
            pos += 4
            if (pos + len > stream.size) break
            list.add(id to stream.copyOfRange(pos, pos + len))
            pos += len
        }
        return list
    }

    private fun parseBiff8Sst(chunks: List<ByteArray>): List<String> {
        if (chunks.isEmpty() || chunks[0].size < 8) return emptyList()
        val totalStrings = ByteBuffer.wrap(chunks[0], 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(0).coerceAtMost(200_000)
        var chunkIdx = 0
        var pos = 8

        fun ensureBytes(need: Int): Boolean {
            while (pos >= chunks[chunkIdx].size) {
                if (chunkIdx + 1 >= chunks.size) return false
                chunkIdx++
                pos = 0
            }
            return pos + need <= chunks[chunkIdx].size
        }

        fun readU8(): Int {
            if (!ensureBytes(1)) return 0
            return chunks[chunkIdx][pos++].toInt() and 0xFF
        }

        fun readU16(): Int {
            val lo = readU8()
            val hi = readU8()
            return lo or (hi shl 8)
        }

        fun readS32(): Int {
            val b0 = readU8()
            val b1 = readU8()
            val b2 = readU8()
            val b3 = readU8()
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        fun skipBytes(count: Int) {
            var rem = count
            while (rem > 0 && chunkIdx < chunks.size) {
                val avail = chunks[chunkIdx].size - pos
                if (avail <= 0) {
                    chunkIdx++; pos = 0; continue
                }
                val take = min(rem, avail)
                pos += take
                rem -= take
            }
        }

        val out = ArrayList<String>(totalStrings.coerceAtLeast(0))
        val cp1256 = Charset.forName("windows-1256")

        for (i in 0 until totalStrings) {
            if (chunkIdx >= chunks.size) break
            if (!ensureBytes(3)) break
            val charCount = readU16()
            val flags = readU8()
            var isUtf16 = (flags and 0x01) != 0
            val hasRich = (flags and 0x08) != 0
            val hasExt = (flags and 0x04) != 0
            val richRuns = if (hasRich) readU16() else 0
            val extLen = if (hasExt) readS32() else 0

            val sb = StringBuilder(charCount)
            var remaining = charCount
            while (remaining > 0 && chunkIdx < chunks.size) {
                if (pos >= chunks[chunkIdx].size) {
                    if (chunkIdx + 1 >= chunks.size) break
                    chunkIdx++
                    pos = 0
                    // BIFF8 CONTINUE chunk starts with 1-byte compression flag for split string
                    val contFlag = chunks[chunkIdx][pos++].toInt() and 0xFF
                    isUtf16 = (contFlag and 0x01) != 0
                }
                val bytesPerChar = if (isUtf16) 2 else 1
                val availChars = (chunks[chunkIdx].size - pos) / bytesPerChar
                if (availChars <= 0) {
                    pos = chunks[chunkIdx].size
                    continue
                }
                val takeChars = min(remaining, availChars)
                val byteLen = takeChars * bytesPerChar
                val piece = if (isUtf16) {
                    String(chunks[chunkIdx], pos, byteLen, Charsets.UTF_16LE)
                } else {
                    String(chunks[chunkIdx], pos, byteLen, cp1256)
                }
                sb.append(piece)
                pos += byteLen
                remaining -= takeChars
            }
            if (richRuns > 0) skipBytes(richRuns * 4)
            if (extLen > 0) skipBytes(extLen)
            out.add(sb.toString())
        }
        return out
    }

    private fun parseBiff8WorksheetAtOffset(stream: ByteArray, startOffset: Int, sst: List<String>): List<List<String>> {
        val rowsMap = sortedMapOf<Int, MutableMap<Int, String>>()
        var maxCols = 0
        var pos = startOffset.coerceIn(0, stream.size)
        var lastFormulaRow = -1
        var lastFormulaCol = -1
        var bofDepth = 0

        while (pos + 4 <= stream.size) {
            val id = (stream[pos].toInt() and 0xFF) or ((stream[pos + 1].toInt() and 0xFF) shl 8)
            val len = (stream[pos + 2].toInt() and 0xFF) or ((stream[pos + 3].toInt() and 0xFF) shl 8)
            pos += 4
            if (pos + len > stream.size) break
            val bb = ByteBuffer.wrap(stream, pos, len).order(ByteOrder.LITTLE_ENDIAN)

            when (id) {
                0x0809 -> bofDepth++
                0x000A -> {
                    bofDepth--
                    if (bofDepth <= 0) break
                }
                0x00FD -> if (len >= 10) { // LABELSST
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val sstIdx = bb.getInt(6)
                    val s = sst.getOrNull(sstIdx).orEmpty()
                    if (s.isNotEmpty()) {
                        rowsMap.getOrPut(r) { mutableMapOf() }[c] = s
                        if (c + 1 > maxCols) maxCols = c + 1
                    }
                }
                0x0204 -> if (len >= 9) { // LABEL
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val strLen = bb.getShort(6).toInt() and 0xFFFF
                    val isUtf16 = (stream[pos + 8].toInt() and 0x01) != 0
                    val s = if (isUtf16) {
                        String(stream, pos + 9, min(strLen * 2, len - 9), Charsets.UTF_16LE)
                    } else {
                        String(stream, pos + 9, min(strLen, len - 9), Charset.forName("windows-1256"))
                    }
                    if (s.isNotEmpty()) {
                        rowsMap.getOrPut(r) { mutableMapOf() }[c] = s
                        if (c + 1 > maxCols) maxCols = c + 1
                    }
                }
                0x0203 -> if (len >= 14) { // NUMBER
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val num = bb.getDouble(6)
                    rowsMap.getOrPut(r) { mutableMapOf() }[c] = formatExcelDouble(num)
                    if (c + 1 > maxCols) maxCols = c + 1
                }
                0x027E -> if (len >= 10) { // RK
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    val rk = bb.getInt(6)
                    rowsMap.getOrPut(r) { mutableMapOf() }[c] = formatExcelDouble(decodeRk(rk))
                    if (c + 1 > maxCols) maxCols = c + 1
                }
                0x00BD -> if (len >= 6) { // MULRK
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val firstCol = bb.getShort(2).toInt() and 0xFFFF
                    val count = (len - 6) / 6
                    for (k in 0 until count) {
                        val c = firstCol + k
                        val rk = bb.getInt(4 + k * 6 + 2)
                        rowsMap.getOrPut(r) { mutableMapOf() }[c] = formatExcelDouble(decodeRk(rk))
                        if (c + 1 > maxCols) maxCols = c + 1
                    }
                }
                0x0006 -> if (len >= 14) { // FORMULA cached value
                    val r = bb.getShort(0).toInt() and 0xFFFF
                    val c = bb.getShort(2).toInt() and 0xFFFF
                    lastFormulaRow = r
                    lastFormulaCol = c
                    val marker = bb.getShort(12).toInt() and 0xFFFF
                    if (marker != 0xFFFF) {
                        val num = bb.getDouble(6)
                        rowsMap.getOrPut(r) { mutableMapOf() }[c] = formatExcelDouble(num)
                        if (c + 1 > maxCols) maxCols = c + 1
                    } else if (stream[pos + 6].toInt() == 1) {
                        rowsMap.getOrPut(r) { mutableMapOf() }[c] = if (stream[pos + 8].toInt() != 0) "TRUE" else "FALSE"
                        if (c + 1 > maxCols) maxCols = c + 1
                    }
                }
                0x0207 -> if (len >= 3 && lastFormulaRow >= 0 && lastFormulaCol >= 0) { // FORMULA STRING
                    val strLen = bb.getShort(0).toInt() and 0xFFFF
                    val isUtf16 = (stream[pos + 2].toInt() and 0x01) != 0
                    val s = if (isUtf16) {
                        String(stream, pos + 3, min(strLen * 2, len - 3), Charsets.UTF_16LE)
                    } else {
                        String(stream, pos + 3, min(strLen, len - 3), Charset.forName("windows-1256"))
                    }
                    rowsMap.getOrPut(lastFormulaRow) { mutableMapOf() }[lastFormulaCol] = s
                    if (lastFormulaCol + 1 > maxCols) maxCols = lastFormulaCol + 1
                }
            }
            pos += len
        }
        if (maxCols == 0) return emptyList()
        return rowsMap.values.map { r -> List(maxCols) { c -> r[c].orEmpty() } }
    }

    private fun decodeRk(rk: Int): Double {
        val div100 = (rk and 0x01) != 0
        val isInt = (rk and 0x02) != 0
        val base = if (isInt) {
            (rk shr 2).toDouble()
        } else {
            val bits = ((rk and -4).toLong() shl 32)
            Double.fromBits(bits)
        }
        return if (div100) base / 100.0 else base
    }

    // -------------------- XML Spreadsheet 2003 & HTML .xls --------------------
    private fun parseSpreadsheetXml(xmlText: String, fileName: String): ExcelWorkbook {
        val sheets = mutableListOf<ExcelSheet>()
        val parser = newXmlParser(xmlText.toByteArray(Charsets.UTF_8))

        var curSheetName = "Sheet1"
        var curRows = mutableListOf<List<String>>()
        var curRow = mutableListOf<String>()
        var inData = false
        val buf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "Worksheet" -> {
                        curSheetName = (0 until parser.attributeCount)
                            .firstOrNull { parser.getAttributeName(it).endsWith("Name") }
                            ?.let { parser.getAttributeValue(it) } ?: "Sheet${sheets.size + 1}"
                        curRows = mutableListOf()
                    }
                    "Row" -> curRow = mutableListOf()
                    "Data" -> { inData = true; buf.clear() }
                }
                XmlPullParser.TEXT -> if (inData) buf.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> when (parser.name) {
                    "Data" -> { inData = false; curRow.add(buf.toString().trim()) }
                    "Row" -> if (curRow.any { it.isNotBlank() }) curRows.add(curRow)
                    "Worksheet" -> sheets.add(ExcelSheet(curSheetName, padRows(curRows)))
                }
            }
            event = parser.next()
        }
        return ExcelWorkbook(fileName, "Excel XML (.xls)", sheets)
    }

    private fun parseHtmlTables(html: String, fileName: String): ExcelWorkbook {
        val tableRegex = Regex("<table[\\s\\S]*?</table>", RegexOption.IGNORE_CASE)
        val trRegex = Regex("<tr[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
        val cellRegex = Regex("<t[hd][^>]*>([\\s\\S]*?)</t[hd]>", RegexOption.IGNORE_CASE)
        val stripTags = Regex("<[^>]+>")

        val tables = tableRegex.findAll(html).toList()
        val sheets = tables.mapIndexed { idx, tMatch ->
            val rows = trRegex.findAll(tMatch.value).map { tr ->
                cellRegex.findAll(tr.groupValues[1]).map { td ->
                    td.groupValues[1].replace(stripTags, "").replace("&nbsp;", " ").trim()
                }.toList()
            }.filter { it.any { c -> c.isNotBlank() } }.toList()
            ExcelSheet("Sheet${idx + 1}", padRows(rows))
        }.ifEmpty {
            listOf(ExcelSheet("Sheet1", emptyList()))
        }
        return ExcelWorkbook(fileName, "Excel HTML (.xls)", sheets)
    }

    private fun padRows(rows: List<List<String>>): List<List<String>> {
        val maxC = rows.maxOfOrNull { it.size } ?: return emptyList()
        return rows.map { r -> List(maxC) { i -> r.getOrElse(i) { "" } } }
    }

    private fun formatExcelNumericString(raw: String): String {
        val d = com.example.model.toLocalizedDoubleOrNull(raw) ?: return raw
        return formatExcelDouble(d)
    }

    private fun formatExcelDouble(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return ""
        val clean = com.example.model.normalizeNegativeZero(d, 8)
        return if (clean % 1.0 == 0.0 && clean in -9e15..9e15) clean.toLong().toString() else clean.toString()
    }

    private fun newXmlParser(stream: InputStream): XmlPullParser {
        val factory = xmlFactoryLocal.get()!!
        return factory.newPullParser().apply {
            setInput(stream, "UTF-8")
        }
    }

    private fun newXmlParser(bytes: ByteArray): XmlPullParser =
        newXmlParser(ByteArrayInputStream(bytes))
}
