package com.example.engine

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.data.ExcelReader
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream

enum class ReportFileKind(val label: String) {
    TXT("TXT"),
    CSV("CSV"),
    DOCX("DOCX"),
    DOC("DOC"),
    XLSX("XLSX"),
    XLS("XLS"),
    HTML("HTML"),
    RTF("RTF"),
    UNSUPPORTED("UNSUPPORTED")
}

data class ExtractedReportPage(
    val pageNumber: Int,
    val sectionLabel: String,
    val lines: List<String>
)

data class ExternalReportExtract(
    val sourceId: String,
    val fileName: String,
    val fileKind: ReportFileKind,
    val fileSizeBytes: Long,
    val pages: List<ExtractedReportPage>,
    val extractedText: String,
    val readable: Boolean,
    val warnings: List<String>
)

object ReportFileExtractor {

    private const val MAX_REPORT_READ_BYTES = 12 * 1024 * 1024 // 12 MB safe hard cap per external report
    private const val MAX_EXTRACTED_CHARS = 180_000
    private const val IO_BUF = 32 * 1024

    val SUPPORTED_MIME_TYPES: Array<String> = arrayOf(
        "text/plain",
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/html",
        "application/xhtml+xml",
        "application/rtf",
        "text/rtf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    )

    private val SUPPORTED_MIME_SET = SUPPORTED_MIME_TYPES.toSet()

    fun extractFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        sourceId: String,
        reportedSizeBytes: Long = -1L
    ): ExternalReportExtract {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val kind = resolveKind(fileName, mime)
        if (kind == ReportFileKind.UNSUPPORTED) {
            return unsupportedExtract(sourceId, fileName, reportedSizeBytes)
        }
        val safeBudget = minOf(MAX_REPORT_READ_BYTES.toLong(), MemoryResourceGuard.safeImportBudgetBytes())
        if (reportedSizeBytes > safeBudget) {
            return ExternalReportExtract(
                sourceId = sourceId,
                fileName = fileName,
                fileKind = kind,
                fileSizeBytes = reportedSizeBytes,
                pages = emptyList(),
                extractedText = "",
                readable = false,
                warnings = listOf(
                    "File size (${reportedSizeBytes / (1024 * 1024)} MB) exceeds safe in-memory extraction budget (${safeBudget / (1024 * 1024)} MB)."
                )
            )
        }
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                extractFromStream(stream, fileName, sourceId, safeBudget.toInt(), mime)
            } ?: ExternalReportExtract(
                sourceId = sourceId,
                fileName = fileName,
                fileKind = kind,
                fileSizeBytes = reportedSizeBytes,
                pages = emptyList(),
                extractedText = "",
                readable = false,
                warnings = listOf("Unable to open input stream for external file.")
            )
        } catch (t: Throwable) {
            ExternalReportExtract(
                sourceId = sourceId,
                fileName = fileName,
                fileKind = kind,
                fileSizeBytes = reportedSizeBytes,
                pages = emptyList(),
                extractedText = "",
                readable = false,
                warnings = listOf("Extraction failed: ${t.message ?: t.javaClass.simpleName}")
            )
        }
    }

    fun extractFromStream(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int = MAX_REPORT_READ_BYTES,
        mimeType: String? = null
    ): ExternalReportExtract {
        val kind = resolveKind(fileName, mimeType)
        return when (kind) {
            ReportFileKind.TXT -> extractTxt(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.CSV -> extractCsv(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.DOCX -> extractDocx(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.DOC -> extractDocBinary(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.XLSX, ReportFileKind.XLS -> extractExcel(inputStream, fileName, sourceId, kind, maxBytes)
            ReportFileKind.HTML -> extractHtml(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.RTF -> extractRtf(inputStream, fileName, sourceId, maxBytes)
            ReportFileKind.UNSUPPORTED -> unsupportedExtract(sourceId, fileName, 0L)
        }
    }

    fun detectKind(fileName: String): ReportFileKind {
        val lower = fileName.lowercase(Locale.US).trim()
        return when {
            lower.endsWith(".txt") -> ReportFileKind.TXT
            lower.endsWith(".csv") -> ReportFileKind.CSV
            lower.endsWith(".docx") -> ReportFileKind.DOCX
            lower.endsWith(".doc") -> ReportFileKind.DOC
            lower.endsWith(".xlsx") -> ReportFileKind.XLSX
            lower.endsWith(".xls") -> ReportFileKind.XLS
            lower.endsWith(".html") || lower.endsWith(".htm") -> ReportFileKind.HTML
            lower.endsWith(".rtf") -> ReportFileKind.RTF
            else -> ReportFileKind.UNSUPPORTED
        }
    }

    fun resolveKind(fileName: String, mimeType: String? = null): ReportFileKind {
        val byExt = detectKind(fileName)
        if (byExt != ReportFileKind.UNSUPPORTED) return byExt
        // If filename has an explicit extension that isn't supported (e.g., .pdf, .png), reject immediately
        val base = fileName.substringAfterLast('/')
        if (base.contains('.')) return ReportFileKind.UNSUPPORTED
        return when (mimeType?.lowercase(Locale.US)?.substringBefore(';')?.trim()) {
            "text/plain" -> ReportFileKind.TXT
            "text/csv", "text/comma-separated-values", "application/csv" -> ReportFileKind.CSV
            "text/html", "application/xhtml+xml" -> ReportFileKind.HTML
            "application/rtf", "text/rtf" -> ReportFileKind.RTF
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> ReportFileKind.DOCX
            "application/msword" -> ReportFileKind.DOC
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> ReportFileKind.XLSX
            "application/vnd.ms-excel" -> ReportFileKind.XLS
            else -> ReportFileKind.UNSUPPORTED
        }
    }

    fun isSupportedSelection(fileName: String, mimeType: String? = null): Boolean {
        val resolved = resolveKind(fileName, mimeType)
        if (resolved != ReportFileKind.UNSUPPORTED) return true
        val base = fileName.substringAfterLast('/')
        return !base.contains('.') && mimeType != null && mimeType.lowercase(Locale.US) in SUPPORTED_MIME_SET
    }

    private fun unsupportedExtract(sourceId: String, fileName: String, sizeBytes: Long): ExternalReportExtract =
        ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.UNSUPPORTED,
            fileSizeBytes = sizeBytes,
            pages = emptyList(),
            extractedText = "",
            readable = false,
            warnings = listOf("Unsupported file format ($fileName). Only TXT, Word (DOC/DOCX), Excel (XLS/XLSX), CSV, HTML, and RTF files are accepted.")
        )

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
        val baos = ByteArrayOutputStream(32 * 1024)
        val buf = ByteArray(IO_BUF)
        var total = 0
        var truncated = false
        var readIter = 0
        try {
            while (true) {
                EngineCancellation.checkInterrupt(readIter++)
                val read = input.read(buf)
                if (read <= 0) break
                val allowed = minOf(read, maxBytes - total)
                if (allowed > 0) {
                    baos.write(buf, 0, allowed)
                    total += allowed
                }
                if (total >= maxBytes) {
                    truncated = input.read() != -1
                    break
                }
            }
            return baos.toByteArray() to truncated
        } finally {
            baos.reset()
        }
    }

    private fun extractTxt(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val text = ExcelReader.decodeTextBytes(bytes).take(MAX_EXTRACTED_CHARS)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("TXT file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val pages = lines.chunked(80).mapIndexed { idx, chunk ->
            val start = idx * 80 + 1
            val end = start + chunk.size - 1
            ExtractedReportPage(idx + 1, "TXT Lines $start–$end", chunk)
        }
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.TXT,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = lines.joinToString("\n").take(MAX_EXTRACTED_CHARS),
            readable = lines.isNotEmpty(),
            warnings = warnings
        )
    }

    private fun extractHtml(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("HTML file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")

        val rawHtml = ExcelReader.decodeTextBytes(bytes).take(MAX_EXTRACTED_CHARS * 2)
        val noScripts = rawHtml
            .replace(Regex("(?is)<script\\b[^>]*>.*?</script>"), "\n")
            .replace(Regex("(?is)<style\\b[^>]*>.*?</style>"), "\n")
            .replace(Regex("(?s)<!--.*?-->"), "")
        val withBreaks = noScripts
            .replace(Regex("(?i)</t[dh]>"), " | ")
            .replace(Regex("(?i)<(?:br|hr)\\s*/?>|</(?:tr|p|div|li|h[1-6]|section|article|blockquote|pre|table)>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        val unescaped = decodeHtmlEntities(withBreaks)

        val lines = unescaped.lines()
            .map { ln ->
                ln.replace(Regex("[ \\t\\u00A0]+"), " ")
                    .replace(Regex("\\s*\\|\\s*$"), "")
                    .trim()
            }
            .filter { it.isNotEmpty() }

        val pages = lines.chunked(80).mapIndexed { idx, chunk ->
            val start = idx * 80 + 1
            val end = start + chunk.size - 1
            ExtractedReportPage(idx + 1, "HTML Lines $start–$end", chunk)
        }
        val joined = lines.joinToString("\n").take(MAX_EXTRACTED_CHARS)
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.HTML,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = joined,
            readable = joined.isNotBlank(),
            warnings = warnings
        )
    }

    private fun decodeHtmlEntities(input: String): String {
        val basic = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        return Regex("&#(x?[0-9a-fA-F]+);").replace(basic) { m ->
            val token = m.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (code != null && code in 1..0x10FFFF) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
    }

    private fun extractRtf(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("RTF file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")

        val raw = String(bytes, Charsets.ISO_8859_1)
        if (!raw.trimStart().startsWith("{\\rtf", ignoreCase = true)) {
            return ExternalReportExtract(
                sourceId = sourceId,
                fileName = fileName,
                fileKind = ReportFileKind.RTF,
                fileSizeBytes = bytes.size.toLong(),
                pages = emptyList(),
                extractedText = "",
                readable = false,
                warnings = warnings + "File does not start with a valid {\\rtf header."
            )
        }

        val cpgMatch = Regex("""\\ansicpg(\d+)""").find(raw.take(1024))
        val charset = when (cpgMatch?.groupValues?.get(1)?.toIntOrNull()) {
            1256 -> runCatching { Charset.forName("windows-1256") }.getOrElse { Charsets.UTF_8 }
            1252 -> Charsets.ISO_8859_1
            65001 -> Charsets.UTF_8
            else -> runCatching { Charset.forName("windows-1256") }.getOrElse { Charsets.ISO_8859_1 }
        }

        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "object",
            "header", "footer", "headerl", "headerr", "headerf", "footerl",
            "footerr", "footerf", "fldinst", "listtable", "listoverridetable",
            "revtbl", "rsidtbl", "generator", "xmlnstbl", "datastore", "themedata"
        )
        val out = StringBuilder()
        val hexBuf = ByteArrayOutputStream()
        val ucStack = ArrayDeque<Int>().apply { addLast(1) }
        var depth = 0
        var skipAtDepth = Int.MAX_VALUE
        var skipCharsRemaining = 0
        var i = 0
        val n = raw.length

        fun flushHex() {
            if (hexBuf.size() > 0) {
                if (depth < skipAtDepth) {
                    out.append(String(hexBuf.toByteArray(), charset))
                }
                hexBuf.reset()
            }
        }

        var iter = 0
        while (i < n && out.length < MAX_EXTRACTED_CHARS) {
            EngineCancellation.checkInterrupt(iter++)
            val c = raw[i]
            when (c) {
                '{' -> {
                    flushHex()
                    depth++
                    ucStack.addLast(ucStack.lastOrNull() ?: 1)
                    i++
                }
                '}' -> {
                    flushHex()
                    if (depth == skipAtDepth) skipAtDepth = Int.MAX_VALUE
                    if (ucStack.size > 1) ucStack.removeLast()
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    if (i + 1 >= n) break
                    val next = raw[i + 1]
                    when {
                        next == '\'' && i + 3 < n -> {
                            val bVal = raw.substring(i + 2, i + 4).toIntOrNull(16)
                            if (skipCharsRemaining > 0) {
                                skipCharsRemaining--
                            } else if (bVal != null && depth < skipAtDepth) {
                                hexBuf.write(bVal)
                            }
                            i += 4
                        }
                        next == '*' -> {
                            flushHex()
                            if (depth < skipAtDepth) skipAtDepth = depth
                            i += 2
                        }
                        next == '\\' || next == '{' || next == '}' -> {
                            flushHex()
                            if (skipCharsRemaining > 0) {
                                skipCharsRemaining--
                            } else if (depth < skipAtDepth) {
                                out.append(next)
                            }
                            i += 2
                        }
                        next == '~' -> {
                            flushHex()
                            if (depth < skipAtDepth) out.append(' ')
                            i += 2
                        }
                        next == '-' || next == '_' -> {
                            flushHex()
                            if (depth < skipAtDepth && next == '_') out.append('-')
                            i += 2
                        }
                        next == '\n' || next == '\r' -> {
                            flushHex()
                            if (depth < skipAtDepth) out.append('\n')
                            i += 2
                        }
                        next.isLetter() -> {
                            flushHex()
                            var j = i + 1
                            while (j < n && raw[j].isLetter()) j++
                            val word = raw.substring(i + 1, j)
                            var param: Int? = null
                            if (j < n && (raw[j] == '-' || raw[j].isDigit())) {
                                val pStart = j
                                if (raw[j] == '-') j++
                                while (j < n && raw[j].isDigit()) j++
                                param = raw.substring(pStart, j).toIntOrNull()
                            }
                            if (j < n && raw[j] == ' ') j++

                            if (word in skipDestinations && depth < skipAtDepth) {
                                skipAtDepth = depth
                            } else if (depth < skipAtDepth) {
                                when (word) {
                                    "uc" -> {
                                        val ucVal = (param ?: 1).coerceAtLeast(0)
                                        if (ucStack.isNotEmpty()) ucStack.removeLast()
                                        ucStack.addLast(ucVal)
                                    }
                                    "u" -> if (param != null) {
                                        val code = if (param < 0) param + 65536 else param
                                        if (code in 1..0xFFFF) out.append(code.toChar())
                                        skipCharsRemaining = ucStack.lastOrNull() ?: 1
                                    }
                                    "par", "line", "row" -> out.append('\n')
                                    "tab" -> out.append(' ')
                                    "cell" -> out.append(" | ")
                                    "emdash" -> out.append('—')
                                    "endash" -> out.append('–')
                                    "lquote", "rquote" -> out.append('\'')
                                    "ldblquote", "rdblquote" -> out.append('"')
                                }
                            }
                            i = j
                        }
                        else -> {
                            flushHex()
                            i += 2
                        }
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    flushHex()
                    if (skipCharsRemaining > 0) {
                        skipCharsRemaining--
                    } else if (depth < skipAtDepth) {
                        out.append(c)
                    }
                    i++
                }
            }
        }
        flushHex()

        val lines = out.toString().lines()
            .map { ln ->
                ln.replace(Regex("[ \\t\\u00A0]+"), " ")
                    .replace(Regex("\\s*\\|\\s*$"), "")
                    .trim()
            }
            .filter { it.isNotEmpty() }

        val pages = lines.chunked(80).mapIndexed { idx, chunk ->
            val start = idx * 80 + 1
            val end = start + chunk.size - 1
            ExtractedReportPage(idx + 1, "RTF Lines $start–$end", chunk)
        }
        val joined = lines.joinToString("\n").take(MAX_EXTRACTED_CHARS)
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.RTF,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = joined,
            readable = joined.isNotBlank(),
            warnings = warnings
        )
    }

    private fun extractCsv(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val rawText = ExcelReader.decodeTextBytes(bytes).take(MAX_EXTRACTED_CHARS)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("CSV file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")

        val rawLines = rawText.lines().filter { it.isNotBlank() }
        if (rawLines.isEmpty()) {
            return ExternalReportExtract(
                sourceId = sourceId,
                fileName = fileName,
                fileKind = ReportFileKind.CSV,
                fileSizeBytes = bytes.size.toLong(),
                pages = emptyList(),
                extractedText = "",
                readable = false,
                warnings = warnings + "CSV file is empty."
            )
        }

        val delimiter = detectCsvDelimiter(rawLines.first())
        val parsedRows = rawLines.mapIndexed { idx, line ->
            EngineCancellation.checkInterrupt(idx)
            parseCsvLine(line, delimiter)
        }
        val headers = parsedRows.firstOrNull().orEmpty().map { it.trim() }
        val formattedLines = mutableListOf<String>()
        var charCount = 0
        if (headers.isNotEmpty()) {
            val headerLine = "[Columns] " + headers.joinToString(" | ")
            formattedLines.add(headerLine)
            charCount += headerLine.length
        }
        for (rIdx in 1 until parsedRows.size) {
            EngineCancellation.checkInterrupt(rIdx)
            val row = parsedRows[rIdx]
            if (row.all { it.isBlank() }) continue
            val rowLine = if (headers.isNotEmpty() && headers.size <= 16) {
                "[Row $rIdx] " + row.mapIndexed { cIdx, cell ->
                    val h = headers.getOrNull(cIdx)?.takeIf { it.isNotBlank() } ?: "C${cIdx + 1}"
                    "$h=${cell.trim()}"
                }.joinToString(" | ")
            } else {
                "[Row $rIdx] " + row.joinToString(" | ") { it.trim() }
            }
            if (charCount + rowLine.length + 1 > MAX_EXTRACTED_CHARS) {
                warnings.add("CSV rows truncated at $MAX_EXTRACTED_CHARS character in-memory budget.")
                break
            }
            formattedLines.add(rowLine)
            charCount += rowLine.length + 1
        }
        val pages = formattedLines.chunked(80).mapIndexed { idx, chunk ->
            ExtractedReportPage(idx + 1, "CSV Block ${idx + 1}", chunk)
        }
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.CSV,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = formattedLines.joinToString("\n").take(MAX_EXTRACTED_CHARS),
            readable = formattedLines.isNotEmpty(),
            warnings = warnings
        )
    }

    private fun detectCsvDelimiter(firstLine: String): Char {
        val candidates = listOf(',', ';', '\t')
        return candidates.maxByOrNull { delim -> firstLine.count { it == delim } } ?: ','
    }

    private fun parseCsvLine(line: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delimiter && !inQuotes -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    private fun extractExcel(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        kind: ReportFileKind,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("Excel file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")

        val pages = mutableListOf<ExtractedReportPage>()
        val allText = StringBuilder()
        try {
            val workbook = ExcelReader.parseWorkbook(bytes, fileName)
            for ((sheetIdx, sheet) in workbook.sheets.withIndex()) {
                EngineCancellation.checkInterrupt(sheetIdx)
                val nonEmptyRows = sheet.rows.filter { row -> row.any { it.isNotBlank() } }
                if (nonEmptyRows.isEmpty()) continue
                val sheetLines = mutableListOf<String>()
                val headers = nonEmptyRows.first().map { it.trim() }
                val headerLine = "[Sheet: ${sheet.name}] " + headers.joinToString(" | ")
                sheetLines.add(headerLine)
                if (allText.length < MAX_EXTRACTED_CHARS) {
                    allText.append(headerLine).append('\n')
                }
                for (rIdx in 1 until nonEmptyRows.size) {
                    EngineCancellation.checkInterrupt(rIdx)
                    val row = nonEmptyRows[rIdx]
                    val rowLine = if (headers.isNotEmpty() && headers.size <= 16) {
                        "[Row $rIdx] " + row.mapIndexed { cIdx, cell ->
                            val h = headers.getOrNull(cIdx)?.takeIf { it.isNotBlank() } ?: "C${cIdx + 1}"
                            "$h=${cell.trim()}"
                        }.joinToString(" | ")
                    } else {
                        "[Row $rIdx] " + row.joinToString(" | ") { it.trim() }
                    }
                    sheetLines.add(rowLine)
                    if (allText.length + rowLine.length + 1 <= MAX_EXTRACTED_CHARS) {
                        allText.append(rowLine).append('\n')
                    } else {
                        warnings.add("Excel text truncated at $MAX_EXTRACTED_CHARS character in-memory budget.")
                        break
                    }
                }
                pages.add(ExtractedReportPage(sheetIdx + 1, "Sheet: ${sheet.name}", sheetLines))
                if (allText.length >= MAX_EXTRACTED_CHARS) break
            }
        } catch (t: Throwable) {
            warnings.add("Excel parse error: ${t.message ?: t.javaClass.simpleName}")
        }

        val joined = allText.toString().trim().take(MAX_EXTRACTED_CHARS)
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = kind,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = joined,
            readable = joined.isNotBlank(),
            warnings = warnings
        )
    }

    private fun extractDocx(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val warnings = mutableListOf<String>()
        val pages = mutableListOf<ExtractedReportPage>()
        val allLines = mutableListOf<String>()
        var currentPageLines = mutableListOf<String>()
        var pageNum = 1
        var foundDocumentXml = false
        var byteCount = 0L

        try {
            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                var entryIdx = 0
                while (entry != null) {
                    EngineCancellation.checkInterrupt(entryIdx++)
                    val name = entry.name.lowercase(Locale.US)
                    if (name == "word/document.xml") {
                        foundDocumentXml = true
                        val (bytes, truncated) = readBoundedBytes(zis, maxBytes)
                        byteCount = bytes.size.toLong()
                        if (truncated) {
                            warnings.add("DOCX document.xml exceeded $maxBytes bytes; truncated to fit memory budget.")
                        }
                        val parser = Xml.newPullParser()
                        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

                        val paraBuf = StringBuilder()
                        val cellBuf = StringBuilder()
                        val rowCells = mutableListOf<String>()
                        var inTable = false
                        var inCell = false
                        var inText = false
                        var event = parser.eventType
                        var xmlStep = 0

                        while (event != XmlPullParser.END_DOCUMENT) {
                            EngineCancellation.checkInterrupt(xmlStep++)
                            val tag = parser.name?.substringAfter(':') ?: ""
                            when (event) {
                                XmlPullParser.START_TAG -> {
                                    when (tag) {
                                        "tbl" -> inTable = true
                                        "tr" -> if (inTable) rowCells.clear()
                                        "tc" -> if (inTable) {
                                            inCell = true
                                            cellBuf.setLength(0)
                                        }
                                        "p" -> if (!inTable) paraBuf.setLength(0)
                                        "t" -> inText = true
                                        "tab" -> if (inCell) cellBuf.append(' ') else paraBuf.append(' ')
                                        "br" -> {
                                            val typeAttr = parser.getAttributeValue(null, "w:type")
                                                ?: parser.getAttributeValue(null, "type")
                                            if (typeAttr == "page") {
                                                if (currentPageLines.isNotEmpty()) {
                                                    pages.add(ExtractedReportPage(pageNum, "Section / Page $pageNum", currentPageLines.toList()))
                                                    currentPageLines = mutableListOf()
                                                }
                                                pageNum++
                                            }
                                        }
                                    }
                                }
                                XmlPullParser.TEXT -> if (inText) {
                                    val txt = parser.text ?: ""
                                    if (inCell) cellBuf.append(txt) else paraBuf.append(txt)
                                }
                                XmlPullParser.END_TAG -> {
                                    when (tag) {
                                        "t" -> inText = false
                                        "p" -> if (inCell) {
                                            if (cellBuf.isNotEmpty() && !cellBuf.endsWith(" ")) cellBuf.append(' ')
                                        } else {
                                            val line = paraBuf.toString().trim()
                                            if (line.isNotEmpty()) {
                                                allLines.add(line)
                                                currentPageLines.add(line)
                                            }
                                        }
                                        "tc" -> {
                                            inCell = false
                                            rowCells.add(cellBuf.toString().trim())
                                        }
                                        "tr" -> if (inTable && rowCells.any { it.isNotBlank() }) {
                                            val rowLine = "[Table] " + rowCells.joinToString(" | ")
                                            allLines.add(rowLine)
                                            currentPageLines.add(rowLine)
                                        }
                                        "tbl" -> inTable = false
                                    }
                                }
                            }
                            event = parser.next()
                        }
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (t: Throwable) {
            warnings.add("DOCX parse error: ${t.message ?: t.javaClass.simpleName}")
        }

        if (currentPageLines.isNotEmpty()) {
            pages.add(ExtractedReportPage(pageNum, if (pageNum == 1) "Document Body (explicit page breaks absent)" else "Section / Page $pageNum", currentPageLines))
        }
        if (!foundDocumentXml) {
            warnings.add("Missing word/document.xml inside DOCX archive.")
        }
        if (pageNum == 1 && pages.isNotEmpty()) {
            warnings.add("DOCX pagination is inferred locally without Word layout engine; exact rendered page numbers may differ.")
        }

        val joined = allLines.joinToString("\n").take(MAX_EXTRACTED_CHARS)
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.DOCX,
            fileSizeBytes = byteCount,
            pages = pages,
            extractedText = joined,
            readable = foundDocumentXml && joined.isNotBlank(),
            warnings = warnings
        )
    }

    private fun extractDocBinary(
        inputStream: InputStream,
        fileName: String,
        sourceId: String,
        maxBytes: Int
    ): ExternalReportExtract {
        val (bytes, truncated) = readBoundedBytes(inputStream, maxBytes)
        val warnings = mutableListOf<String>()
        if (truncated) warnings.add("DOC file exceeded ${maxBytes / (1024 * 1024)} MB cap and was truncated.")

        val chunks = mutableListOf<String>()
        val asciiRun = StringBuilder()
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v in 32..126 || v == 10 || v == 13 || v == 9) {
                asciiRun.append(v.toChar())
            } else {
                if (asciiRun.length >= 12) {
                    val clean = asciiRun.toString().replace(Regex("\\s+"), " ").trim()
                    if (clean.any { it.isLetterOrDigit() } && !clean.startsWith("Microsoft") && !clean.startsWith("Root Entry")) {
                        chunks.add(clean)
                    }
                }
                asciiRun.setLength(0)
            }
            if (chunks.sumOf { it.length } >= MAX_EXTRACTED_CHARS) break
        }
        if (asciiRun.length >= 12) {
            chunks.add(asciiRun.toString().trim())
        }

        // Also scan UTF-16LE runs for Persian / Unicode DOC text if ASCII chunks were sparse
        if (chunks.sumOf { it.length } < 120 && bytes.size >= 4) {
            val u16 = String(bytes, Charset.forName("UTF-16LE"))
            val sb = StringBuilder()
            for (c in u16) {
                if (c.code in 32..126 || c.code in 0x0600..0x06FF) {
                    sb.append(c)
                } else {
                    if (sb.length >= 10) chunks.add(sb.toString().trim())
                    sb.setLength(0)
                }
                if (chunks.sumOf { it.length } >= MAX_EXTRACTED_CHARS) break
            }
        }

        val joined = chunks.distinct().joinToString("\n").take(MAX_EXTRACTED_CHARS)
        warnings.add("Legacy binary .doc files do not expose reliable page or table cell boundaries without a full Word parser.")
        val pages = if (joined.isNotBlank()) {
            listOf(ExtractedReportPage(1, "Legacy DOC Text Stream (page boundaries unknown)", joined.lines().filter { it.isNotBlank() }))
        } else {
            emptyList()
        }
        return ExternalReportExtract(
            sourceId = sourceId,
            fileName = fileName,
            fileKind = ReportFileKind.DOC,
            fileSizeBytes = bytes.size.toLong(),
            pages = pages,
            extractedText = joined,
            readable = joined.length >= 20,
            warnings = warnings
        )
    }
}
