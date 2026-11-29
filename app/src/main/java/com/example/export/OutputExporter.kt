package com.example.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.engine.PivotTableBuilder
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.model.OutputNode
import com.example.model.OutputSection
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.StringWriter
import java.io.Writer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    PDF("Portable Document Format (*.pdf)", "pdf", "application/pdf"),
    HTML("HTML Web Report (*.html)", "html", "text/html"),
    WORD_RTF("Word / RTF Document (*.rtf)", "rtf", "application/rtf"),
    EXCEL_CSV("Excel / CSV Spreadsheet (*.csv)", "csv", "text/csv"),
    PLAIN_TEXT("Plain Text (*.txt)", "txt", "text/plain")
}

enum class ExportScope(val label: String) {
    ALL("All"),
    ALL_VISIBLE("All visible"),
    SELECTED("Selected")
}

data class ExportOptions(
    val includeTableOfContents: Boolean = true,
    val includePageNumbers: Boolean = true
)

object OutputExporter {

    private const val STREAM_BUF = 64 * 1024
    private const val MAX_PDF_TABLE_ROWS = 500

    // Exact match to ChartPalette in ui/theme/Color.kt
    private val PALETTE_INTS = intArrayOf(
        0xFF1D63DC.toInt(),
        0xFF059669.toInt(),
        0xFFD97706.toInt(),
        0xFF7C3AED.toInt(),
        0xFFDC2626.toInt(),
        0xFF0891B2.toInt(),
        0xFFDB2777.toInt(),
        0xFF4F46E5.toInt()
    )

    private val PALETTE_CSS = arrayOf(
        "#1D63DC", "#059669", "#D97706", "#7C3AED",
        "#DC2626", "#0891B2", "#DB2777", "#4F46E5"
    )

    private val HIST_FILL_INT = Color.rgb(0xD4, 0xC9, 0x8E) // #D4C98E
    private val HIST_BORDER_INT = Color.rgb(0x47, 0x55, 0x69) // #475569
    private val HIST_CURVE_INT = Color.rgb(0x0F, 0x17, 0x2A) // #0F172A
    private const val HIST_FILL_CSS = "#D4C98E"
    private const val HIST_BORDER_CSS = "#475569"
    private const val HIST_CURVE_CSS = "#0F172A"

    fun filterSections(
        sections: List<OutputSection>,
        scope: ExportScope,
        selectedSectionIds: Set<String>
    ): List<OutputSection> {
        val targetSections = when (scope) {
            ExportScope.ALL -> sections
            ExportScope.ALL_VISIBLE -> sections.filter { it.isVisible }
            ExportScope.SELECTED -> sections.filter { it.id in selectedSectionIds }.ifEmpty { sections }
        }
        return targetSections.mapNotNull { sec ->
            val filteredNodes = when (scope) {
                ExportScope.ALL -> sec.nodes
                ExportScope.ALL_VISIBLE, ExportScope.SELECTED -> sec.nodes.filter { it.isVisible }
            }
            if (filteredNodes.isEmpty()) null else sec.copy(nodes = filteredNodes)
        }
    }

    fun filterNodes(
        sections: List<OutputSection>,
        scope: ExportScope,
        selectedSectionIds: Set<String>
    ): List<OutputNode> = filterSections(sections, scope, selectedSectionIds).flatMap { it.nodes }

    fun exportToStream(
        context: Context,
        nodes: List<OutputNode>,
        format: ExportFormat,
        outputStream: OutputStream
    ) {
        val synthetic = if (nodes.isEmpty()) emptyList() else listOf(
            OutputSection(title = "Output Report", nodes = nodes)
        )
        exportSectionsToStream(context, synthetic, format, outputStream, ExportOptions(includeTableOfContents = false, includePageNumbers = true))
    }

    fun exportSectionsToStream(
        context: Context,
        sections: List<OutputSection>,
        format: ExportFormat,
        outputStream: OutputStream,
        exportOptions: ExportOptions = ExportOptions()
    ) {
        val nodes = sections.flatMap { it.nodes }
        when (format) {
            ExportFormat.PDF -> writePdfSections(context, sections, outputStream, exportOptions)
            ExportFormat.HTML -> BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8), STREAM_BUF).use { w ->
                w.write("\uFEFF")
                streamHtmlSections(sections, w, exportOptions)
                w.flush()
            }
            ExportFormat.WORD_RTF -> BufferedWriter(OutputStreamWriter(outputStream, Charsets.US_ASCII), STREAM_BUF).use { w ->
                streamRtfSections(sections, w, exportOptions)
                w.flush()
            }
            ExportFormat.EXCEL_CSV -> BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8), STREAM_BUF).use { w ->
                w.write("\uFEFF")
                streamCsv(nodes, w)
                w.flush()
            }
            ExportFormat.PLAIN_TEXT -> BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8), STREAM_BUF).use { w ->
                w.write("\uFEFF")
                streamPlainTextSections(sections, w, exportOptions)
                w.flush()
            }
        }
        outputStream.flush()
    }

    fun exportToCacheFile(
        context: Context,
        nodes: List<OutputNode>,
        format: ExportFormat,
        fileNamePrefix: String = "StatLab_Output"
    ): File {
        val synthetic = if (nodes.isEmpty()) emptyList() else listOf(
            OutputSection(title = "Output Report", nodes = nodes)
        )
        return exportSectionsToCacheFile(context, synthetic, format, ExportOptions(includeTableOfContents = false, includePageNumbers = true), fileNamePrefix)
    }

    fun exportSectionsToCacheFile(
        context: Context,
        sections: List<OutputSection>,
        format: ExportFormat,
        exportOptions: ExportOptions = ExportOptions(),
        fileNamePrefix: String = "StatLab_Output"
    ): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp")) f.delete()
        }
        val target = File(dir, "${fileNamePrefix}.${format.extension}")
        val tmpFile = File(dir, "${fileNamePrefix}.${format.extension}.tmp")
        try {
            tmpFile.outputStream().use { exportSectionsToStream(context, sections, format, it, exportOptions) }
            if (target.exists()) target.delete()
            if (!tmpFile.renameTo(target)) {
                tmpFile.copyTo(target, overwrite = true)
                tmpFile.delete()
            }
            return target
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        }
    }

    // -------------------------------------------------------------------------
    // PDF Export (100% WYSIWYG + Pre-allocated Paint/Path objects)
    // -------------------------------------------------------------------------
    private class PdfPaintBundle(
        val regularFont: Typeface,
        val boldFont: Typeface
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 76, 129)
            textSize = 15f
            typeface = boldFont
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 9.5f
            typeface = regularFont
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 9f
            typeface = regularFont
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 8.5f
            typeface = regularFont
        }
        val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            textSize = 8.5f
            typeface = Typeface.MONOSPACE
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val dashedRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 38, 38)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
        }
        val chartTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11f
            typeface = boldFont
            textAlign = Paint.Align.CENTER
        }
        val chartSubtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 8.5f
            typeface = regularFont
            textAlign = Paint.Align.CENTER
        }
        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 7.8f
            typeface = regularFont
        }
        val scratchPath = Path()
        val scratchRect = RectF()
    }

    internal data class PdfTocEntry(
        val id: String,
        val title: String,
        val isSectionHeader: Boolean,
        val pageNumber: Int
    )

    internal data class PdfLayoutSummary(
        val tocPageCount: Int,
        val totalPages: Int,
        val tocEntries: List<PdfTocEntry>,
        val targetPageMap: Map<String, Int>
    )

    private fun buildSectionTocEntries(sections: List<OutputSection>): List<Triple<String, String, Boolean>> {
        val list = ArrayList<Triple<String, String, Boolean>>(sections.size * 4)
        sections.forEach { sec ->
            list.add(Triple("sec_${sec.id}", sec.title, true))
            sec.nodes.forEach { n ->
                val nodeTitle = when (n) {
                    is OutputNode.TitleNode -> n.text
                    is OutputNode.LogNode -> "Syntax Log"
                    is OutputNode.TextNode -> n.title.ifBlank { n.label }
                    is OutputNode.PivotTableNode -> n.title.ifBlank { n.label }
                    is OutputNode.ChartNode -> n.chartSpec.title.ifBlank { n.label }
                }
                list.add(Triple("node_${sec.id}_${n.id}", nodeTitle, false))
            }
        }
        return list
    }

    private fun countPdfTocPages(entryCount: Int, pageHeight: Int, margin: Float): Int {
        if (entryCount == 0) return 0
        var pages = 1
        var y = margin + 44f
        val rowStep = 14.5f
        val bottomLimit = pageHeight - margin - 20f
        repeat(entryCount) {
            if (y + rowStep > bottomLimit) {
                pages++
                y = margin + 20f
            }
            y += rowStep
        }
        return pages
    }

    internal fun computePdfTocLayout(
        context: Context,
        sections: List<OutputSection>,
        exportOptions: ExportOptions
    ): PdfLayoutSummary {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        val contentWidth = pageWidth - margin * 2
        val footerReserved = if (exportOptions.includePageNumbers) 18f else 0f
        val vazirFont = runCatching { ResourcesCompat.getFont(context, R.font.vazirmatn) }.getOrNull() ?: Typeface.SANS_SERIF
        val boldVazirFont = Typeface.create(vazirFont, Typeface.BOLD)
        val paints = PdfPaintBundle(vazirFont, boldVazirFont)
        val rawTocDefs = if (exportOptions.includeTableOfContents) buildSectionTocEntries(sections) else emptyList()
        val tocPageCount = if (exportOptions.includeTableOfContents && rawTocDefs.isNotEmpty()) {
            countPdfTocPages(rawTocDefs.size, pageHeight, margin)
        } else 0
        val dryResult = renderPdfContentPass(
            doc = null,
            sections = sections,
            paints = paints,
            vazirFont = vazirFont,
            boldVazirFont = boldVazirFont,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            margin = margin,
            contentWidth = contentWidth,
            footerReserved = footerReserved,
            startPageNum = tocPageCount + 1,
            totalPageCountHint = 1,
            includePageNumbers = false
        )
        val tocEntries = rawTocDefs.map { (id, title, isSec) ->
            val pNum = dryResult.targetPageMap[id] ?: (tocPageCount + 1)
            PdfTocEntry(id, title, isSec, pNum)
        }
        return PdfLayoutSummary(
            tocPageCount = tocPageCount,
            totalPages = dryResult.lastPageNum,
            tocEntries = tocEntries,
            targetPageMap = dryResult.targetPageMap
        )
    }

    private fun writePdfSections(
        context: Context,
        sections: List<OutputSection>,
        out: OutputStream,
        exportOptions: ExportOptions
    ) {
        val pageWidth = 595 // A4 pt
        val pageHeight = 842
        val margin = 36f
        val contentWidth = pageWidth - margin * 2
        val footerReserved = if (exportOptions.includePageNumbers) 18f else 0f

        val vazirFont = runCatching { ResourcesCompat.getFont(context, R.font.vazirmatn) }.getOrNull() ?: Typeface.SANS_SERIF
        val boldVazirFont = Typeface.create(vazirFont, Typeface.BOLD)
        val paints = PdfPaintBundle(vazirFont, boldVazirFont)

        // Pass 1 (dry-run in memory, zero PdfDocument pages allocated) to compute exact page numbers
        val layoutSummary = computePdfTocLayout(context, sections, exportOptions)
        val tocPageCount = layoutSummary.tocPageCount
        val totalPages = layoutSummary.totalPages
        val tocEntries = layoutSummary.tocEntries

        val doc = PdfDocument()
        try {
            // Render Book-style Table of Contents pages at start if requested
            if (exportOptions.includeTableOfContents && tocEntries.isNotEmpty()) {
                var tocPageIdx = 1
                var tocPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, tocPageIdx).create())
                var tocCanvas = tocPage.canvas
                var ty = margin + 12f

                fun drawFooter(c: Canvas, pNum: Int) {
                    if (!exportOptions.includePageNumbers) return
                    paints.axisLabelPaint.textAlign = Paint.Align.CENTER
                    val label = "Page $pNum of $totalPages"
                    c.drawText(label, pageWidth / 2f, pageHeight - 16f, paints.axisLabelPaint)
                    paints.axisLabelPaint.textAlign = Paint.Align.LEFT
                }

                paints.titlePaint.color = Color.rgb(15, 76, 129)
                paints.titlePaint.textSize = 15f
                tocCanvas.drawText("Table of Contents", margin, ty, paints.titlePaint)
                ty += 16f
                paints.strokePaint.color = Color.rgb(203, 213, 225)
                paints.strokePaint.strokeWidth = 0.8f
                tocCanvas.drawLine(margin, ty, pageWidth - margin, ty, paints.strokePaint)
                ty += 16f

                val bottomLimit = pageHeight - margin - 20f
                tocEntries.forEach { entry ->
                    if (ty + 14.5f > bottomLimit) {
                        drawFooter(tocCanvas, tocPageIdx)
                        doc.finishPage(tocPage)
                        tocPageIdx++
                        tocPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, tocPageIdx).create())
                        tocCanvas = tocPage.canvas
                        ty = margin + 20f
                    }
                    val indent = if (entry.isSectionHeader) 0f else 14f
                    paints.bodyPaint.typeface = if (entry.isSectionHeader) boldVazirFont else vazirFont
                    paints.bodyPaint.textSize = if (entry.isSectionHeader) 9.5f else 8.5f
                    paints.bodyPaint.color = if (entry.isSectionHeader) Color.rgb(15, 76, 129) else Color.rgb(51, 65, 85)

                    val pageStr = if (exportOptions.includePageNumbers) "${entry.pageNumber}" else ""
                    val pageW = if (pageStr.isNotEmpty()) paints.bodyPaint.measureText(pageStr) + 8f else 0f
                    val maxTitleW = (contentWidth - indent - pageW - 14f).coerceAtLeast(40f)
                    val titleTxt = fitText(entry.title, maxTitleW, paints.bodyPaint)
                    tocCanvas.drawText(titleTxt, margin + indent, ty, paints.bodyPaint)

                    if (pageStr.isNotEmpty()) {
                        val titleEnd = margin + indent + paints.bodyPaint.measureText(titleTxt) + 4f
                        val numStart = pageWidth - margin - paints.bodyPaint.measureText(pageStr)
                        if (numStart - titleEnd > 8f) {
                            paints.strokePaint.color = Color.rgb(203, 213, 225)
                            paints.strokePaint.strokeWidth = 0.6f
                            tocCanvas.drawLine(titleEnd, ty - 2f, numStart - 4f, ty - 2f, paints.strokePaint)
                        }
                        tocCanvas.drawText(pageStr, numStart, ty, paints.bodyPaint)
                    }
                    ty += 14.5f
                }
                drawFooter(tocCanvas, tocPageIdx)
                doc.finishPage(tocPage)
            }

            // Pass 2: Render detailed report pages
            renderPdfContentPass(
                doc = doc,
                sections = sections,
                paints = paints,
                vazirFont = vazirFont,
                boldVazirFont = boldVazirFont,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                margin = margin,
                contentWidth = contentWidth,
                footerReserved = footerReserved,
                startPageNum = tocPageCount + 1,
                totalPageCountHint = totalPages,
                includePageNumbers = exportOptions.includePageNumbers
            )
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    private data class PdfPassResult(
        val lastPageNum: Int,
        val targetPageMap: Map<String, Int>
    )

    private fun renderPdfContentPass(
        doc: PdfDocument?,
        sections: List<OutputSection>,
        paints: PdfPaintBundle,
        vazirFont: Typeface,
        boldVazirFont: Typeface,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        contentWidth: Float,
        footerReserved: Float,
        startPageNum: Int,
        totalPageCountHint: Int,
        includePageNumbers: Boolean
    ): PdfPassResult {
        var pageNum = startPageNum
        var page = doc?.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page?.canvas
        var y = margin + 12f
        val targetPages = HashMap<String, Int>(sections.size * 4)

        fun drawPageFooter(c: Canvas?, num: Int) {
            if (!includePageNumbers || c == null) return
            paints.axisLabelPaint.textAlign = Paint.Align.CENTER
            c.drawText("Page $num of $totalPageCountHint", pageWidth / 2f, pageHeight - 16f, paints.axisLabelPaint)
            paints.axisLabelPaint.textAlign = Paint.Align.LEFT
        }

        fun nextPage() {
            drawPageFooter(canvas, pageNum)
            if (doc != null && page != null) doc.finishPage(page)
            pageNum++
            page = doc?.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page?.canvas
            y = margin + 12f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - margin - footerReserved) {
                nextPage()
            }
        }

        // Report banner
        paints.titlePaint.color = Color.rgb(15, 76, 129)
        paints.titlePaint.textSize = 14.5f
        canvas?.drawText("StatLab Studio — Output Report", margin, y, paints.titlePaint)
        y += 16f
        paints.strokePaint.color = Color.rgb(203, 213, 225)
        paints.strokePaint.strokeWidth = 0.8f
        canvas?.drawLine(margin, y, pageWidth - margin, y, paints.strokePaint)
        y += 14f

        sections.forEach { sec ->
            targetPages["sec_${sec.id}"] = pageNum
            sec.nodes.forEach { node ->
                when (node) {
                    is OutputNode.TitleNode -> {
                        ensureSpace(24f)
                        targetPages["node_${sec.id}_${node.id}"] = pageNum
                        targetPages["sec_${sec.id}"] = minOf(targetPages["sec_${sec.id}"] ?: pageNum, pageNum)
                        paints.titlePaint.color = Color.rgb(15, 76, 129)
                        paints.titlePaint.textSize = 13f
                        val isFa = containsPersian(node.text)
                        paints.titlePaint.textAlign = if (isFa) Paint.Align.RIGHT else Paint.Align.LEFT
                        canvas?.drawText(fitText(node.text, contentWidth, paints.titlePaint), if (isFa) pageWidth - margin else margin, y, paints.titlePaint)
                        paints.titlePaint.textAlign = Paint.Align.LEFT
                        y += 18f
                    }
                    is OutputNode.LogNode -> {
                        val lines = node.syntax.split("\n")
                        ensureSpace(lines.size * 11.5f + 12f)
                        targetPages["node_${sec.id}_${node.id}"] = pageNum
                        paints.fillPaint.color = Color.rgb(241, 245, 249)
                        paints.scratchRect.set(margin, y - 9f, pageWidth - margin, y + lines.size * 11.5f - 2f)
                        canvas?.drawRect(paints.scratchRect, paints.fillPaint)
                        lines.forEach { line ->
                            paints.monoPaint.typeface = if (containsPersian(line)) vazirFont else Typeface.MONOSPACE
                            canvas?.drawText(fitText(line, contentWidth - 8f, paints.monoPaint), margin + 4f, y, paints.monoPaint)
                            y += 11.5f
                        }
                        paints.monoPaint.typeface = Typeface.MONOSPACE
                        y += 6f
                    }
                    is OutputNode.TextNode -> {
                        val bodyLines = node.body.split("\n")
                        ensureSpace(20f + bodyLines.size * 11.5f)
                        targetPages["node_${sec.id}_${node.id}"] = pageNum
                        paints.bodyPaint.typeface = boldVazirFont
                        paints.bodyPaint.color = Color.rgb(30, 41, 59)
                        paints.bodyPaint.textSize = 9f
                        val titleFa = containsPersian(node.title)
                        paints.bodyPaint.textAlign = if (titleFa) Paint.Align.RIGHT else Paint.Align.LEFT
                        canvas?.drawText(fitText(node.title, contentWidth, paints.bodyPaint), if (titleFa) pageWidth - margin else margin, y, paints.bodyPaint)
                        y += 12f
                        paints.bodyPaint.typeface = vazirFont
                        bodyLines.forEach { bl ->
                            ensureSpace(12f)
                            val lineFa = containsPersian(bl)
                            paints.bodyPaint.textAlign = if (lineFa) Paint.Align.RIGHT else Paint.Align.LEFT
                            canvas?.drawText(fitText(bl, contentWidth, paints.bodyPaint), if (lineFa) pageWidth - margin else margin, y, paints.bodyPaint)
                            y += 11.5f
                        }
                        paints.bodyPaint.textAlign = Paint.Align.LEFT
                        y += 4f
                    }
                    is OutputNode.PivotTableNode -> {
                        val grid = PivotTableBuilder.buildGrid(node)
                        val rowDimCount = grid.rowDimCount
                        val colCount = grid.colHeaders.size
                        val totalCols = rowDimCount + colCount
                        if (totalCols == 0) return@forEach

                        val look = node.tableLookStyle
                        val rowColTotalW = min(contentWidth * 0.42f, rowDimCount * 105f)
                        val rowDimW = if (rowDimCount > 0) rowColTotalW / rowDimCount else 0f
                        val metricColW = if (colCount > 0) (contentWidth - rowColTotalW) / colCount else 0f

                        fun colLeft(cIdx: Int): Float =
                            if (cIdx < rowDimCount) margin + cIdx * rowDimW
                            else margin + rowColTotalW + (cIdx - rowDimCount) * metricColW

                        fun colWidth(cIdx: Int): Float = if (cIdx < rowDimCount) rowDimW else metricColW

                        val rowH = 17.5f
                        ensureSpace(56f)
                        targetPages["node_${sec.id}_${node.id}"] = pageNum

                        // Table Title (matching TableLook / titleColorHex)
                        paints.titlePaint.color = ((node.titleColorHex ?: look.titleTextHex) and 0xFFFFFFFFL).toInt()
                        paints.titlePaint.textSize = (node.titleFontSp ?: 11).toFloat().coerceIn(9.5f, 15f)
                        val tblTitleFa = containsPersian(node.title)
                        paints.titlePaint.textAlign = if (tblTitleFa) Paint.Align.RIGHT else Paint.Align.LEFT
                        canvas?.drawText(fitText(node.title, contentWidth, paints.titlePaint), if (tblTitleFa) pageWidth - margin else margin, y, paints.titlePaint)
                        paints.titlePaint.textAlign = Paint.Align.LEFT
                        y += 12f
                        if (node.subtitle.isNotBlank()) {
                            val subFa = containsPersian(node.subtitle)
                            paints.subtitlePaint.textAlign = if (subFa) Paint.Align.RIGHT else Paint.Align.LEFT
                            canvas?.drawText(fitText(node.subtitle, contentWidth, paints.subtitlePaint), if (subFa) pageWidth - margin else margin, y, paints.subtitlePaint)
                            paints.subtitlePaint.textAlign = Paint.Align.LEFT
                            y += 11f
                        }

                        val borderColorInt = (look.borderHex and 0xFFFFFFFFL).toInt()
                        val headerBgInt = (look.headerBgHex and 0xFFFFFFFFL).toInt()
                        val headerTextInt = (look.headerTextHex and 0xFFFFFFFFL).toInt()
                        val rowLabelBgInt = (look.rowLabelBgHex and 0xFFFFFFFFL).toInt()
                        val rowLabelTextInt = (look.rowLabelTextHex and 0xFFFFFFFFL).toInt()
                        val dataBgInt = (look.dataBgHex and 0xFFFFFFFFL).toInt()
                        val altBgInt = ((look.alternateRowBgHex ?: look.dataBgHex) and 0xFFFFFFFFL).toInt()
                        val dataTextInt = (look.dataTextHex and 0xFFFFFFFFL).toInt()

                        fun drawTableHeader() {
                            val rowDimHeaders = if (node.rowDimensions.isEmpty()) listOf("Item") else node.rowDimensions
                            val allHeaders = rowDimHeaders + grid.colHeaders.map { it.replace("\n", " ") }
                            val c = canvas
                            if (c != null) {
                                paints.fillPaint.color = headerBgInt
                                c.drawRect(margin, y, pageWidth - margin, y + rowH, paints.fillPaint)
                                paints.strokePaint.color = borderColorInt
                                paints.strokePaint.strokeWidth = look.borderWidthDp.coerceAtMost(1.5f)
                                c.drawRect(margin, y, pageWidth - margin, y + rowH, paints.strokePaint)

                                paints.cellTextPaint.color = headerTextInt
                                paints.cellTextPaint.typeface = boldVazirFont
                                paints.cellTextPaint.textSize = 8f
                                allHeaders.forEachIndexed { cIdx, h ->
                                    val left = colLeft(cIdx)
                                    val cw = colWidth(cIdx)
                                    c.drawLine(left, y, left, y + rowH, paints.strokePaint)
                                    paints.cellTextPaint.textAlign = if (cIdx < rowDimCount) Paint.Align.LEFT else Paint.Align.CENTER
                                    val tx = if (cIdx < rowDimCount) left + 3f else left + cw / 2f
                                    c.drawText(fitText(h, cw - 6f, paints.cellTextPaint), tx, y + 12f, paints.cellTextPaint)
                                }
                            }
                            y += rowH
                        }

                        drawTableHeader()

                        val pdfRows = if (grid.rows.size > MAX_PDF_TABLE_ROWS) grid.rows.subList(0, MAX_PDF_TABLE_ROWS) else grid.rows
                        val truncatedPdfRows = grid.rows.size - pdfRows.size

                        pdfRows.forEachIndexed { rIdx, row ->
                            if (y + rowH + 6f > pageHeight - margin - footerReserved) {
                                nextPage()
                                drawTableHeader()
                            }

                            val c = canvas
                            if (c != null) {
                                val cells = row.rowDimLabels + row.cellValues
                                val bgColor = if (rIdx % 2 == 1) altBgInt else dataBgInt

                                if (rowDimCount > 0) {
                                    paints.fillPaint.color = rowLabelBgInt
                                    c.drawRect(margin, y, margin + rowColTotalW, y + rowH, paints.fillPaint)
                                }
                                if (colCount > 0) {
                                    paints.fillPaint.color = bgColor
                                    c.drawRect(margin + rowColTotalW, y, pageWidth - margin, y + rowH, paints.fillPaint)
                                }

                                paints.strokePaint.color = borderColorInt
                                paints.strokePaint.strokeWidth = 0.6f
                                c.drawRect(margin, y, pageWidth - margin, y + rowH, paints.strokePaint)

                                paints.cellTextPaint.textSize = 8f
                                paints.cellTextPaint.typeface = if (row.isTotal) boldVazirFont else vazirFont
                                cells.forEachIndexed { cIdx, cell ->
                                    val left = colLeft(cIdx)
                                    val cw = colWidth(cIdx)
                                    c.drawLine(left, y, left, y + rowH, paints.strokePaint)
                                    if (cIdx < rowDimCount) {
                                        paints.cellTextPaint.color = rowLabelTextInt
                                        val cellFa = containsPersian(cell)
                                        paints.cellTextPaint.textAlign = if (cellFa) Paint.Align.RIGHT else Paint.Align.LEFT
                                        val tx = if (cellFa) left + cw - 3f else left + 3f
                                        c.drawText(fitText(cell, cw - 6f, paints.cellTextPaint), tx, y + 12f, paints.cellTextPaint)
                                    } else {
                                        paints.cellTextPaint.color = dataTextInt
                                        paints.cellTextPaint.textAlign = Paint.Align.RIGHT
                                        c.drawText(fitText(cell, cw - 6f, paints.cellTextPaint), left + cw - 3f, y + 12f, paints.cellTextPaint)
                                    }
                                }
                            }
                            y += rowH
                        }

                        val pdfFootNote = buildString {
                            if (node.footnote.isNotBlank()) append(node.footnote)
                            if (truncatedPdfRows > 0) {
                                if (isNotEmpty()) append("  |  ")
                                append("PDF view capped at $MAX_PDF_TABLE_ROWS rows ($truncatedPdfRows more rows available in HTML/CSV export).")
                            }
                        }
                        if (pdfFootNote.isNotBlank()) {
                            ensureSpace(14f)
                            y += 9f
                            val fnFa = containsPersian(pdfFootNote)
                            paints.subtitlePaint.textAlign = if (fnFa) Paint.Align.RIGHT else Paint.Align.LEFT
                            canvas?.drawText(fitText(pdfFootNote, contentWidth, paints.subtitlePaint), if (fnFa) pageWidth - margin else margin, y, paints.subtitlePaint)
                            paints.subtitlePaint.textAlign = Paint.Align.LEFT
                            y += 6f
                        }
                        y += 12f
                    }
                    is OutputNode.ChartNode -> {
                        val hasLegend = node.chartSpec.series.size > 1 || node.chartSpec.chartType == ChartType.PIE
                        val hasFooter = (node.chartSpec.chartType == ChartType.HISTOGRAM && node.chartSpec.normalMean != null) ||
                            node.chartSpec.footnote.isNotBlank()
                        val chartH = if (node.chartSpec.chartType == ChartType.PATH_DIAGRAM) 185f else {
                            225f + (if (hasLegend) 16f else 0f) + (if (hasFooter) 14f else 0f)
                        }
                        ensureSpace(chartH + 14f)
                        targetPages["node_${sec.id}_${node.id}"] = pageNum
                        val c = canvas
                        if (c != null) {
                            paints.scratchRect.set(margin, y, pageWidth - margin, y + chartH)
                            drawChartOnPdfCanvas(c, node.chartSpec, paints.scratchRect, paints)
                        }
                        y += chartH + 14f
                    }
                }
            }
            y += 6f
        }

        drawPageFooter(canvas, pageNum)
        if (doc != null && page != null) {
            doc.finishPage(page)
        }
        return PdfPassResult(pageNum, targetPages)
    }

    internal fun renderChartOnCanvas(context: Context, spec: ChartSpec, canvas: Canvas, rect: RectF) {
        val vazirFont = runCatching { ResourcesCompat.getFont(context, R.font.vazirmatn) }.getOrNull() ?: Typeface.SANS_SERIF
        val boldVazirFont = Typeface.create(vazirFont, Typeface.BOLD)
        drawChartOnPdfCanvas(canvas, spec, rect, PdfPaintBundle(vazirFont, boldVazirFont))
    }

    private fun drawChartOnPdfCanvas(
        canvas: Canvas,
        spec: ChartSpec,
        rect: RectF,
        paints: PdfPaintBundle
    ) {
        paints.fillPaint.color = Color.WHITE
        canvas.drawRect(rect, paints.fillPaint)
        paints.strokePaint.color = Color.rgb(203, 213, 225)
        paints.strokePaint.strokeWidth = 1f
        canvas.drawRect(rect, paints.strokePaint)

        var headerBottom = rect.top + 8f
        if (spec.title.isNotBlank()) {
            headerBottom += 11f
            canvas.drawText(fitText(spec.title, rect.width() - 20f, paints.chartTitlePaint), rect.centerX(), headerBottom, paints.chartTitlePaint)
        }
        if (spec.subtitle.isNotBlank()) {
            headerBottom += 11f
            canvas.drawText(fitText(spec.subtitle, rect.width() - 20f, paints.chartSubtitlePaint), rect.centerX(), headerBottom, paints.chartSubtitlePaint)
        }

        if (spec.chartType == ChartType.PATH_DIAGRAM && spec.mediationData != null) {
            drawMediationDiagramPdf(canvas, spec, rect, headerBottom + 8f, paints)
            return
        }

        val hasLegendOrHistStats = (spec.chartType == ChartType.HISTOGRAM && spec.normalMean != null) ||
            spec.series.size > 1 || spec.chartType == ChartType.PIE
        val footerSpace = (if (hasLegendOrHistStats) 18f else 0f) +
            (if (spec.footnote.isNotBlank()) 12f else 0f) +
            (if (spec.xAxisLabel.isNotBlank()) 12f else 0f)

        val plot = RectF(
            rect.left + 48f,
            headerBottom + 12f,
            rect.right - 18f,
            rect.bottom - 26f - footerSpace
        )

        if (spec.chartType == ChartType.PIE && spec.series.isNotEmpty()) {
            val vals = spec.series.first().values
            val total = vals.sum().coerceAtLeast(1.0)
            val r = min(plot.width(), plot.height()) * 0.42f
            val oval = RectF(plot.centerX() - r, plot.centerY() - r, plot.centerX() + r, plot.centerY() + r)
            var startAngle = -90f
            vals.forEachIndexed { idx, v ->
                val sweep = (v / total * 360.0).toFloat()
                paints.fillPaint.color = PALETTE_INTS[idx % PALETTE_INTS.size]
                canvas.drawArc(oval, startAngle, sweep, true, paints.fillPaint)
                paints.strokePaint.color = Color.WHITE
                paints.strokePaint.strokeWidth = 1.4f
                canvas.drawArc(oval, startAngle, sweep, true, paints.strokePaint)
                startAngle += sweep
            }
            drawPdfChartFooterAndLegend(canvas, spec, rect, plot, paints)
            return
        }

        // Draw Axes
        paints.strokePaint.color = Color.rgb(100, 116, 139)
        paints.strokePaint.strokeWidth = 1.2f
        canvas.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, paints.strokePaint)
        canvas.drawLine(plot.left, plot.top, plot.left, plot.bottom, paints.strokePaint)

        // Scatter / P-P / Q-Q
        if (spec.chartType == ChartType.SCATTER || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
            val pts = spec.scatterPoints
            if (pts.isNotEmpty()) {
                val minX = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.x }
                val maxX = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.x }.let { if (it == minX) minX + 1.0 else it }
                val minY = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.y }
                val maxY = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.y }.let { if (it == minY) minY + 1.0 else it }

                paints.axisLabelPaint.textAlign = Paint.Align.RIGHT
                for (tick in 0..4) {
                    val frac = tick / 4f
                    val py = plot.bottom - frac * plot.height()
                    paints.strokePaint.color = Color.argb(90, 203, 213, 225)
                    paints.strokePaint.strokeWidth = 0.7f
                    canvas.drawLine(plot.left, py, plot.right, py, paints.strokePaint)
                    canvas.drawText(formatAxisNum(minY + (maxY - minY) * frac), plot.left - 5f, py + 3f, paints.axisLabelPaint)
                }
                paints.axisLabelPaint.textAlign = Paint.Align.CENTER
                for (tick in 0..4) {
                    val frac = tick / 4f
                    val px = plot.left + frac * plot.width()
                    canvas.drawText(formatAxisNum(minX + (maxX - minX) * frac), px, plot.bottom + 11f, paints.axisLabelPaint)
                }

                if (spec.referenceLine || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
                    paints.strokePaint.color = Color.argb(215, 220, 38, 38)
                    paints.strokePaint.strokeWidth = 1.8f
                    canvas.drawLine(plot.left, plot.bottom, plot.right, plot.top, paints.strokePaint)
                }

                val groups = pts.map { it.group }.distinct()
                for (pt in pts) {
                    val gIdx = groups.indexOf(pt.group).coerceAtLeast(0)
                    val px = plot.left + (((pt.x - minX) / (maxX - minX)).toFloat().coerceIn(0f, 1f)) * plot.width()
                    val py = plot.bottom - (((pt.y - minY) / (maxY - minY)).toFloat().coerceIn(0f, 1f)) * plot.height()
                    val baseCol = PALETTE_INTS[gIdx % PALETTE_INTS.size]
                    paints.fillPaint.color = Color.argb(216, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
                    canvas.drawCircle(px, py, 3.2f, paints.fillPaint)
                }
            }
            drawPdfChartFooterAndLegend(canvas, spec, rect, plot, paints)
            return
        }

        // Boxplot
        if (spec.chartType == ChartType.BOXPLOT) {
            val boxes = spec.boxplotStats
            if (boxes.isNotEmpty()) {
                val minY = boxes.minOf { it.min }
                val maxY = boxes.maxOf { it.max }.let { if (it == minY) minY + 1.0 else it }
                paints.axisLabelPaint.textAlign = Paint.Align.RIGHT
                for (tick in 0..4) {
                    val frac = tick / 4f
                    val py = plot.bottom - frac * plot.height()
                    paints.strokePaint.color = Color.argb(90, 203, 213, 225)
                    paints.strokePaint.strokeWidth = 0.7f
                    canvas.drawLine(plot.left, py, plot.right, py, paints.strokePaint)
                    canvas.drawText(formatAxisNum(minY + (maxY - minY) * frac), plot.left - 5f, py + 3f, paints.axisLabelPaint)
                }

                val slotW = plot.width() / boxes.size
                paints.axisLabelPaint.textAlign = Paint.Align.CENTER
                boxes.forEachIndexed { idx, b ->
                    val cx = plot.left + idx * slotW + slotW / 2f
                    val boxW = min(slotW * 0.45f, 36f)
                    fun toY(v: Double) = plot.bottom - ((v - minY) / (maxY - minY)).toFloat() * plot.height()
                    val yMin = toY(b.min)
                    val yQ1 = toY(b.q1)
                    val yMed = toY(b.median)
                    val yQ3 = toY(b.q3)
                    val yMax = toY(b.max)

                    paints.strokePaint.color = Color.rgb(15, 23, 42)
                    paints.strokePaint.strokeWidth = 1.4f
                    canvas.drawLine(cx, yMax, cx, yMin, paints.strokePaint)
                    canvas.drawLine(cx - boxW * 0.3f, yMax, cx + boxW * 0.3f, yMax, paints.strokePaint)
                    canvas.drawLine(cx - boxW * 0.3f, yMin, cx + boxW * 0.3f, yMin, paints.strokePaint)

                    val baseCol = PALETTE_INTS[idx % PALETTE_INTS.size]
                    paints.fillPaint.color = Color.argb(200, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
                    canvas.drawRect(cx - boxW / 2f, yQ3, cx + boxW / 2f, max(yQ1, yQ3 + 2f), paints.fillPaint)

                    paints.strokePaint.color = Color.rgb(15, 23, 42)
                    paints.strokePaint.strokeWidth = 1f
                    canvas.drawRect(cx - boxW / 2f, yQ3, cx + boxW / 2f, max(yQ1, yQ3 + 2f), paints.strokePaint)

                    paints.strokePaint.color = Color.WHITE
                    paints.strokePaint.strokeWidth = 2.2f
                    canvas.drawLine(cx - boxW / 2f, yMed, cx + boxW / 2f, yMed, paints.strokePaint)

                    canvas.drawText(b.category.take(10), cx, plot.bottom + 11f, paints.axisLabelPaint)
                }
            }
            drawPdfChartFooterAndLegend(canvas, spec, rect, plot, paints)
            return
        }

        // Bar / Stacked / Line / Area / Histogram / Scree / Kaplan-Meier
        if (spec.categories.isEmpty() || spec.series.isEmpty()) {
            drawPdfChartFooterAndLegend(canvas, spec, rect, plot, paints)
            return
        }

        val maxY = when {
            spec.chartType == ChartType.KAPLAN_MEIER -> 1.05
            spec.chartType == ChartType.STACKED_BAR -> {
                spec.categories.indices.maxOf { i -> spec.series.sumOf { it.values.getOrElse(i) { 0.0 } } }.coerceAtLeast(1.0) * 1.08
            }
            else -> {
                (spec.series.flatMapIndexed { _, s ->
                    s.values.mapIndexed { idx, v -> v + s.errorValues.getOrElse(idx) { 0.0 } }
                }.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0) * 1.08
            }
        }

        // 5 horizontal Y gridlines + labels
        paints.axisLabelPaint.textAlign = Paint.Align.RIGHT
        for (tick in 0..4) {
            val frac = tick / 4f
            val py = plot.bottom - frac * plot.height()
            paints.strokePaint.color = Color.argb(110, 203, 213, 225)
            paints.strokePaint.strokeWidth = 0.7f
            canvas.drawLine(plot.left, py, plot.right, py, paints.strokePaint)
            canvas.drawText(formatAxisNum(maxY * frac), plot.left - 5f, py + 3f, paints.axisLabelPaint)
        }

        val catCount = spec.categories.size
        val groupW = plot.width() / catCount

        when (spec.chartType) {
            ChartType.KAPLAN_MEIER -> {
                spec.series.forEachIndexed { sIdx, ser ->
                    paints.strokePaint.color = PALETTE_INTS[sIdx % PALETTE_INTS.size]
                    paints.strokePaint.strokeWidth = 2.0f
                    var prevX = plot.left + groupW / 2f
                    var prevY = plot.bottom - ((ser.values.firstOrNull() ?: 1.0) / maxY).toFloat() * plot.height()
                    for (cIdx in 1 until ser.values.size) {
                        val nx = plot.left + cIdx * groupW + groupW / 2f
                        val ny = plot.bottom - (ser.values[cIdx] / maxY).toFloat() * plot.height()
                        canvas.drawLine(prevX, prevY, nx, prevY, paints.strokePaint)
                        canvas.drawLine(nx, prevY, nx, ny, paints.strokePaint)
                        prevX = nx
                        prevY = ny
                    }
                }
            }
            ChartType.LINE, ChartType.AREA, ChartType.SCREE_PLOT -> {
                if (spec.chartType == ChartType.SCREE_PLOT && maxY >= 1.0) {
                    val cutY = plot.bottom - (1.0 / maxY).toFloat() * plot.height()
                    canvas.drawLine(plot.left, cutY, plot.right, cutY, paints.dashedRedPaint)
                }
                spec.series.forEachIndexed { sIdx, ser ->
                    val col = PALETTE_INTS[sIdx % PALETTE_INTS.size]
                    val nPts = ser.values.size
                    if (spec.chartType == ChartType.AREA && nPts >= 2) {
                        val areaPath = paints.scratchPath.apply {
                            reset()
                            moveTo(plot.left + groupW / 2f, plot.bottom)
                            for (cIdx in 0 until nPts) {
                                val px = plot.left + cIdx * groupW + groupW / 2f
                                val py = plot.bottom - (ser.values[cIdx] / maxY).toFloat() * plot.height()
                                lineTo(px, py)
                            }
                            lineTo(plot.left + (nPts - 1) * groupW + groupW / 2f, plot.bottom)
                            close()
                        }
                        paints.fillPaint.color = Color.argb(72, Color.red(col), Color.green(col), Color.blue(col))
                        canvas.drawPath(areaPath, paints.fillPaint)
                    }
                    paints.strokePaint.color = col
                    paints.strokePaint.strokeWidth = 2.2f
                    for (cIdx in 0 until nPts - 1) {
                        val x1 = plot.left + cIdx * groupW + groupW / 2f
                        val y1 = plot.bottom - (ser.values[cIdx] / maxY).toFloat() * plot.height()
                        val x2 = plot.left + (cIdx + 1) * groupW + groupW / 2f
                        val y2 = plot.bottom - (ser.values[cIdx + 1] / maxY).toFloat() * plot.height()
                        canvas.drawLine(x1, y1, x2, y2, paints.strokePaint)
                    }
                    for (cIdx in 0 until nPts) {
                        val px = plot.left + cIdx * groupW + groupW / 2f
                        val py = plot.bottom - (ser.values[cIdx] / maxY).toFloat() * plot.height()
                        paints.fillPaint.color = col
                        canvas.drawCircle(px, py, 3.6f, paints.fillPaint)
                        paints.fillPaint.color = Color.WHITE
                        canvas.drawCircle(px, py, 1.6f, paints.fillPaint)
                    }
                }
            }
            ChartType.STACKED_BAR -> {
                for (cIdx in 0 until catCount) {
                    val bx = plot.left + cIdx * groupW + groupW * 0.18f
                    val bw = max(groupW * 0.64f, 4f)
                    var curBottom = plot.bottom
                    spec.series.forEachIndexed { sIdx, ser ->
                        val v = ser.values.getOrElse(cIdx) { 0.0 }
                        val bh = ((v / maxY) * plot.height()).toFloat()
                        paints.fillPaint.color = PALETTE_INTS[sIdx % PALETTE_INTS.size]
                        canvas.drawRect(bx, curBottom - bh, bx + bw, curBottom, paints.fillPaint)
                        curBottom -= bh
                    }
                }
            }
            else -> {
                val isHist = spec.chartType == ChartType.HISTOGRAM
                val sCount = spec.series.size
                val gapRatio = if (isHist) 0.02f else 0.14f
                val innerW = groupW * (1f - gapRatio * 2f)
                val barW = max(innerW / sCount, 3f)
                val barGap = if (isHist) 0.6f else 2f

                for (cIdx in 0 until catCount) {
                    val gx = plot.left + cIdx * groupW + groupW * gapRatio
                    spec.series.forEachIndexed { sIdx, ser ->
                        val v = ser.values.getOrElse(cIdx) { 0.0 }
                        val bh = ((v / maxY) * plot.height()).toFloat()
                        val bx = gx + sIdx * barW
                        val drawW = max(barW - barGap, 2f)

                        paints.fillPaint.color = if (isHist) HIST_FILL_INT else PALETTE_INTS[sIdx % PALETTE_INTS.size]
                        canvas.drawRect(bx, plot.bottom - bh, bx + drawW, plot.bottom, paints.fillPaint)

                        paints.strokePaint.color = if (isHist) HIST_BORDER_INT else Color.argb(46, 0, 0, 0)
                        paints.strokePaint.strokeWidth = 0.8f
                        canvas.drawRect(bx, plot.bottom - bh, bx + drawW, plot.bottom, paints.strokePaint)

                        val err = ser.errorValues.getOrElse(cIdx) { 0.0 }
                        if (err > 0.0) {
                            val cx = bx + drawW / 2f
                            val yTop = max(plot.top, plot.bottom - ((v + err) / maxY).toFloat() * plot.height())
                            val yBot = min(plot.bottom, plot.bottom - ((v - err).coerceAtLeast(0.0) / maxY).toFloat() * plot.height())
                            paints.strokePaint.color = Color.rgb(15, 23, 42)
                            paints.strokePaint.strokeWidth = 1.2f
                            canvas.drawLine(cx, yTop, cx, yBot, paints.strokePaint)
                            canvas.drawLine(cx - 4f, yTop, cx + 4f, yTop, paints.strokePaint)
                            canvas.drawLine(cx - 4f, yBot, cx + 4f, yBot, paints.strokePaint)
                        }
                    }
                }

                // Normal Curve Overlay (matches ChartRenderer.kt 1:1)
                if (isHist && spec.showNormalCurve && spec.normalStdDev != null && spec.normalStdDev > 0.0) {
                    val peakY = spec.series.first().values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
                    val path = paints.scratchPath.apply { reset() }
                    val steps = 60
                    for (i in 0..steps) {
                        val frac = i.toFloat() / steps
                        val z = -3.0 + 6.0 * frac
                        val bell = exp(-0.5 * z * z)
                        val px = plot.left + frac * plot.width()
                        val py = plot.bottom - ((bell * peakY * 0.85) / maxY).toFloat() * plot.height()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    paints.strokePaint.color = HIST_CURVE_INT
                    paints.strokePaint.strokeWidth = 2.0f
                    canvas.drawPath(path, paints.strokePaint)
                }
            }
        }

        // X-Axis Category Labels (thinned if dense)
        val stepEvery = max(1, catCount / 6)
        paints.axisLabelPaint.textAlign = Paint.Align.CENTER
        spec.categories.forEachIndexed { cIdx, cat ->
            if (cIdx % stepEvery == 0) {
                val cx = (plot.left + cIdx * groupW + groupW / 2f).coerceIn(plot.left + 14f, plot.right - 14f)
                canvas.drawText(cat.take(10), cx, plot.bottom + 11f, paints.axisLabelPaint)
            }
        }

        drawPdfChartFooterAndLegend(canvas, spec, rect, plot, paints)
    }

    private fun drawPdfChartFooterAndLegend(
        canvas: Canvas,
        spec: ChartSpec,
        rect: RectF,
        plot: RectF,
        paints: PdfPaintBundle
    ) {
        var curY = plot.bottom + 22f
        if (spec.xAxisLabel.isNotBlank()) {
            paints.chartSubtitlePaint.color = Color.rgb(15, 23, 42)
            canvas.drawText(fitText(spec.xAxisLabel, plot.width(), paints.chartSubtitlePaint), plot.centerX(), curY, paints.chartSubtitlePaint)
            curY += 12f
        }
        if (spec.chartType == ChartType.HISTOGRAM && spec.normalMean != null) {
            paints.chartSubtitlePaint.color = Color.rgb(71, 85, 105)
            val statsLine = "Mean = ${com.example.model.formatCleanDecimal(spec.normalMean, 2)}  |  Std. Dev. = ${com.example.model.formatCleanDecimal(spec.normalStdDev ?: 0.0, 2)}  |  N = ${spec.sampleCount}"
            canvas.drawText(statsLine, rect.centerX(), curY, paints.chartSubtitlePaint)
            curY += 12f
        } else if (spec.series.size > 1 || spec.chartType == ChartType.PIE) {
            val legendItems = if (spec.chartType == ChartType.PIE) spec.categories else spec.series.map { it.seriesName }
            var lx = rect.left + 18f
            paints.axisLabelPaint.textAlign = Paint.Align.LEFT
            legendItems.take(6).forEachIndexed { idx, name ->
                paints.fillPaint.color = PALETTE_INTS[idx % PALETTE_INTS.size]
                canvas.drawRect(lx, curY - 7f, lx + 8f, curY + 1f, paints.fillPaint)
                val shortName = name.take(14)
                canvas.drawText(shortName, lx + 11f, curY, paints.axisLabelPaint)
                lx += paints.axisLabelPaint.measureText(shortName) + 22f
                if (lx > rect.right - 50f) {
                    lx = rect.left + 18f
                    curY += 11f
                }
            }
            curY += 12f
        }
        if (spec.footnote.isNotBlank()) {
            paints.chartSubtitlePaint.color = Color.rgb(71, 85, 105)
            canvas.drawText(fitText(spec.footnote, rect.width() - 24f, paints.chartSubtitlePaint), rect.centerX(), min(rect.bottom - 5f, curY), paints.chartSubtitlePaint)
        }
    }

    private fun drawMediationDiagramPdf(
        canvas: Canvas,
        spec: ChartSpec,
        rect: RectF,
        topY: Float,
        paints: PdfPaintBundle
    ) {
        val data = spec.mediationData ?: return
        val boxW = 130f
        val boxH = 26f
        val mLeft = rect.centerX() - boxW / 2f
        val mTop = topY + 4f

        // Mediator box
        paints.fillPaint.color = Color.rgb(226, 232, 240)
        canvas.drawRoundRect(mLeft, mTop, mLeft + boxW, mTop + boxH, 6f, 6f, paints.fillPaint)
        paints.strokePaint.color = Color.rgb(51, 65, 85)
        paints.strokePaint.strokeWidth = 1.2f
        canvas.drawRoundRect(mLeft, mTop, mLeft + boxW, mTop + boxH, 6f, 6f, paints.strokePaint)
        paints.chartTitlePaint.textSize = 9f
        canvas.drawText("M: ${data.mLabel.take(16)}", rect.centerX(), mTop + 16f, paints.chartTitlePaint)

        val rowY = mTop + 62f
        val xLeft = rect.left + 26f
        val yRight = rect.right - 26f - boxW

        // X -> M & M -> Y arrows + labels
        paints.strokePaint.color = PALETTE_INTS[0]
        canvas.drawLine(xLeft + boxW / 2f, rowY, mLeft + 10f, mTop + boxH, paints.strokePaint)
        paints.strokePaint.color = PALETTE_INTS[1]
        canvas.drawLine(mLeft + boxW - 10f, mTop + boxH, yRight + boxW / 2f, rowY, paints.strokePaint)

        paints.chartSubtitlePaint.color = PALETTE_INTS[0]
        canvas.drawText("a = ${data.pathA}", (xLeft + boxW / 2f + mLeft) / 2f - 10f, rowY - 18f, paints.chartSubtitlePaint)
        paints.chartSubtitlePaint.color = PALETTE_INTS[1]
        canvas.drawText("b = ${data.pathB}", (mLeft + boxW + yRight + boxW / 2f) / 2f + 10f, rowY - 18f, paints.chartSubtitlePaint)

        // X box
        paints.fillPaint.color = Color.rgb(219, 234, 254)
        canvas.drawRoundRect(xLeft, rowY, xLeft + boxW, rowY + boxH, 6f, 6f, paints.fillPaint)
        paints.strokePaint.color = PALETTE_INTS[0]
        canvas.drawRoundRect(xLeft, rowY, xLeft + boxW, rowY + boxH, 6f, 6f, paints.strokePaint)
        canvas.drawText("X: ${data.xLabel.take(16)}", xLeft + boxW / 2f, rowY + 16f, paints.chartTitlePaint)

        // Y box
        paints.fillPaint.color = Color.rgb(209, 250, 229)
        canvas.drawRoundRect(yRight, rowY, yRight + boxW, rowY + boxH, 6f, 6f, paints.fillPaint)
        paints.strokePaint.color = PALETTE_INTS[1]
        canvas.drawRoundRect(yRight, rowY, yRight + boxW, rowY + boxH, 6f, 6f, paints.strokePaint)
        canvas.drawText("Y: ${data.yLabel.take(16)}", yRight + boxW / 2f, rowY + 16f, paints.chartTitlePaint)

        // Direct arrow X -> Y
        paints.strokePaint.color = Color.rgb(15, 23, 42)
        canvas.drawLine(xLeft + boxW, rowY + boxH / 2f, yRight, rowY + boxH / 2f, paints.strokePaint)
        paints.chartSubtitlePaint.color = Color.rgb(15, 23, 42)
        canvas.drawText("c' = ${data.pathCPrime}", rect.centerX(), rowY + 8f, paints.chartSubtitlePaint)
        canvas.drawText("Total c = ${data.pathC}", rect.centerX(), rowY + 24f, paints.chartSubtitlePaint)

        val summary = "Indirect Effect (a × b) = ${data.indirectEffect}  |  Sobel Z = ${data.sobelZ}  |  p = ${data.sobelP}"
        paints.chartSubtitlePaint.color = PALETTE_INTS[0]
        canvas.drawText(summary, rect.centerX(), rowY + boxH + 22f, paints.chartSubtitlePaint)
        paints.chartTitlePaint.textSize = 11f
    }

    private fun fitText(text: String, maxWidth: Float, paint: Paint): String {
        if (text.isEmpty() || maxWidth <= 4f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val count = paint.breakText(text, true, maxWidth - paint.measureText("…"), null)
        return if (count <= 0) "" else text.substring(0, count) + "…"
    }

    // -------------------------------------------------------------------------
    // HTML & SVG Export (100% WYSIWYG + Streamed to Writer)
    // -------------------------------------------------------------------------
    fun buildHtml(nodes: List<OutputNode>): String =
        StringWriter(4096).also { streamHtml(nodes, it) }.toString()

    fun buildHtml(sections: List<OutputSection>, exportOptions: ExportOptions = ExportOptions()): String =
        StringWriter(4096).also { streamHtmlSections(sections, it, exportOptions) }.toString()

    private fun streamHtml(nodes: List<OutputNode>, out: Writer) {
        val synthetic = if (nodes.isEmpty()) emptyList() else listOf(OutputSection(title = "Output Report", nodes = nodes))
        streamHtmlSections(synthetic, out, ExportOptions(includeTableOfContents = false, includePageNumbers = false))
    }

    private fun streamHtmlSections(sections: List<OutputSection>, out: Writer, exportOptions: ExportOptions) {
        out.write("<!DOCTYPE html><html dir='auto'><head><meta charset='UTF-8'><meta http-equiv='Content-Type' content='text/html; charset=UTF-8'>\n")
        out.write("<title>StatLab Studio Output</title>\n")
        out.write("<style>body{font-family:'Vazirmatn','IRANSans','B Nazanin','Tahoma','Segoe UI',sans-serif;unicode-bidi:plaintext;margin:24px;color:#0f172a;background:#f8fafc;}h1{color:#0f4c81;font-size:20px;}h2{color:#1e3a8a;font-size:15px;margin-top:22px;}h3{margin:14px 0 4px;font-size:14px;}p,h2,h3,li,th,td{unicode-bidi:plaintext;}p.sub,p.foot{margin:2px 0 6px;font-size:12px;color:#475569;}table{border-collapse:collapse;margin:8px 0 14px;background:#fff;box-shadow:0 1px 3px rgba(0,0,0,.08);}th,td{padding:6px 10px;font-size:13px;}pre{font-family:'JetBrains Mono','Vazirmatn','Tahoma',monospace;background:#eff6ff;padding:10px;border-radius:6px;font-size:12px;direction:ltr;text-align:left;}.toc{background:#fff;border:1px solid #cbd5e1;border-radius:8px;padding:14px 18px;margin-bottom:20px;}.toc ul{list-style:none;padding-left:0;margin:6px 0;}.toc li{margin:4px 0;}.toc li.sub{padding-inline-start:18px;font-size:13px;color:#334155;}.toc a{color:#0f4c81;text-decoration:none;}.toc a:hover{text-decoration:underline;}</style>\n")
        out.write("</head><body><h1>StatLab Studio Output Report</h1>\n")

        if (exportOptions.includeTableOfContents && sections.isNotEmpty()) {
            out.write("<nav class='toc'><h2>Table of Contents</h2><ul>\n")
            sections.forEachIndexed { sIdx, sec ->
                out.write("<li><a href='#sec_${escHtml(sec.id)}'><strong>${sIdx + 1}. ${escHtml(sec.title)}</strong></a></li>\n")
                sec.nodes.forEach { n ->
                    val label = when (n) {
                        is OutputNode.TitleNode -> n.text
                        is OutputNode.LogNode -> "Syntax Log"
                        is OutputNode.TextNode -> n.title.ifBlank { n.label }
                        is OutputNode.PivotTableNode -> n.title.ifBlank { n.label }
                        is OutputNode.ChartNode -> n.chartSpec.title.ifBlank { n.label }
                    }
                    out.write("<li class='sub'><a href='#node_${escHtml(sec.id)}_${escHtml(n.id)}'>• ${escHtml(label)}</a></li>\n")
                }
            }
            out.write("</ul></nav>\n")
        }

        sections.forEach { sec ->
            out.write("<section id='sec_${escHtml(sec.id)}'>\n")
            sec.nodes.forEach { node ->
                val anchorId = "node_${escHtml(sec.id)}_${escHtml(node.id)}"
                when (node) {
                    is OutputNode.TitleNode -> out.write("<h2 id='$anchorId' dir='auto'>${escHtml(node.text)}</h2>\n")
                    is OutputNode.LogNode -> out.write("<pre id='$anchorId'>${escHtml(node.syntax)}</pre>\n")
                    is OutputNode.TextNode -> out.write("<p id='$anchorId' dir='auto'><strong>${escHtml(node.title)}:</strong> ${escHtml(node.body)}</p>\n")
                    is OutputNode.PivotTableNode -> {
                        val grid = PivotTableBuilder.buildGrid(node)
                        val look = node.tableLookStyle
                        val titleCss = cssHex(node.titleColorHex ?: look.titleTextHex)
                        val hBg = cssHex(look.headerBgHex)
                        val hTxt = cssHex(look.headerTextHex)
                        val rBg = cssHex(look.rowLabelBgHex)
                        val rTxt = cssHex(look.rowLabelTextHex)
                        val dBg = cssHex(look.dataBgHex)
                        val aBg = cssHex(look.alternateRowBgHex ?: look.dataBgHex)
                        val dTxt = cssHex(look.dataTextHex)
                        val brd = cssHex(look.borderHex)
                        val bW = look.borderWidthDp

                        out.write("<h3 id='$anchorId' style='color:$titleCss;'>${escHtml(node.title)}</h3>\n")
                        if (node.subtitle.isNotBlank()) out.write("<p class='sub'>${escHtml(node.subtitle)}</p>\n")
                        out.write("<table style='border:${bW}px solid $brd;'><thead><tr>")
                        val rowDimHeaders = if (node.rowDimensions.isEmpty()) listOf("Item") else node.rowDimensions
                        rowDimHeaders.forEach {
                            out.write("<th style='background:$hBg;color:$hTxt;border:1px solid $brd;text-align:start;'>${escHtml(it)}</th>")
                        }
                        grid.colHeaders.forEach {
                            out.write("<th style='background:$hBg;color:$hTxt;border:1px solid $brd;text-align:center;'>${escHtml(it.replace("\n", " "))}</th>")
                        }
                        out.write("</tr></thead><tbody>\n")
                        grid.rows.forEachIndexed { rIdx, r ->
                            val rowDataBg = if (rIdx % 2 == 1) aBg else dBg
                            val fw = if (r.isTotal) "font-weight:bold;" else ""
                            out.write("<tr>")
                            r.rowDimLabels.forEach {
                                out.write("<td style='background:$rBg;color:$rTxt;border:1px solid $brd;text-align:start;$fw'>${escHtml(it)}</td>")
                            }
                            r.cellValues.forEach {
                                out.write("<td style='background:$rowDataBg;color:$dTxt;border:1px solid $brd;text-align:right;$fw'>${escHtml(it)}</td>")
                            }
                            out.write("</tr>\n")
                        }
                        out.write("</tbody></table>\n")
                        if (node.footnote.isNotBlank()) out.write("<p class='foot'>${escHtml(node.footnote)}</p>\n")
                    }
                    is OutputNode.ChartNode -> {
                        out.write("<div id='$anchorId'>")
                        writeSvgChart(node.chartSpec, out)
                        out.write("</div>\n")
                    }
                }
            }
            out.write("</section>\n")
        }
        out.write("</body></html>\n")
    }

    private fun writeSvgChart(spec: ChartSpec, out: Writer) {
        if (spec.chartType == ChartType.PATH_DIAGRAM && spec.mediationData != null) {
            val d = spec.mediationData
            out.write("<div style='background:#fff;border:1px solid #cbd5e1;border-radius:8px;padding:14px;max-width:560px;margin:10px 0;'>")
            out.write("<div style='text-align:center;font-weight:bold;color:#0f172a;margin-bottom:8px;'>${escHtml(spec.title)}</div>")
            out.write("<svg width='520' height='190' viewBox='0 0 520 190' font-family='Vazirmatn, Tahoma, Arial, sans-serif'>")
            out.write("<rect x='185' y='12' width='150' height='34' rx='6' fill='#e2e8f0' stroke='#334155' stroke-width='1.5'/>")
            out.write("<text x='260' y='33' font-size='12' font-weight='bold' text-anchor='middle' fill='#0f172a'>M: ${escHtml(d.mLabel.take(18))}</text>")
            out.write("<line x1='95' y1='96' x2='205' y2='46' stroke='#1D63DC' stroke-width='2'/>")
            out.write("<line x1='315' y1='46' x2='425' y2='96' stroke='#059669' stroke-width='2'/>")
            out.write("<text x='132' y='66' font-size='11' font-weight='bold' fill='#1D63DC'>a = ${escHtml(d.pathA)}</text>")
            out.write("<text x='388' y='66' font-size='11' font-weight='bold' text-anchor='end' fill='#059669'>b = ${escHtml(d.pathB)}</text>")
            out.write("<rect x='24' y='96' width='140' height='36' rx='6' fill='#dbeafe' stroke='#1D63DC' stroke-width='1.5'/>")
            out.write("<text x='94' y='118' font-size='12' font-weight='bold' text-anchor='middle' fill='#0f172a'>X: ${escHtml(d.xLabel.take(16))}</text>")
            out.write("<rect x='356' y='96' width='140' height='36' rx='6' fill='#d1fae5' stroke='#059669' stroke-width='1.5'/>")
            out.write("<text x='426' y='118' font-size='12' font-weight='bold' text-anchor='middle' fill='#0f172a'>Y: ${escHtml(d.yLabel.take(16))}</text>")
            out.write("<line x1='164' y1='114' x2='356' y2='114' stroke='#0f172a' stroke-width='2'/>")
            out.write("<text x='260' y='107' font-size='11' font-weight='bold' text-anchor='middle' fill='#0f172a'>Direct c' = ${escHtml(d.pathCPrime)}</text>")
            out.write("<text x='260' y='130' font-size='10' text-anchor='middle' fill='#475569'>Total c = ${escHtml(d.pathC)}</text>")
            out.write("<text x='260' y='168' font-size='11' font-weight='bold' text-anchor='middle' fill='#1D63DC'>Indirect (a × b) = ${escHtml(d.indirectEffect)} | Sobel Z = ${escHtml(d.sobelZ)} | p = ${escHtml(d.sobelP)}</text>")
            out.write("</svg></div>")
            return
        }

        val w = 560.0
        val hasLegendOrStats = (spec.chartType == ChartType.HISTOGRAM && spec.normalMean != null) ||
            spec.series.size > 1 || spec.chartType == ChartType.PIE
        val h = 268.0 + (if (hasLegendOrStats) 24.0 else 0.0) + (if (spec.footnote.isNotBlank()) 16.0 else 0.0)

        out.write("<svg width='${w.toInt()}' height='${h.toInt()}' viewBox='0 0 ${w.toInt()} ${h.toInt()}' font-family='Vazirmatn, Tahoma, Arial, sans-serif' style='background:#fff;border:1px solid #cbd5e1;border-radius:8px;margin:10px 0;display:block;'>")
        var curTop = 20.0
        if (spec.title.isNotBlank()) {
            out.write("<text x='${w / 2}' y='$curTop' font-size='13' font-weight='bold' text-anchor='middle' fill='#0f172a'>${escHtml(spec.title)}</text>")
            curTop += 15.0
        }
        if (spec.subtitle.isNotBlank()) {
            out.write("<text x='${w / 2}' y='$curTop' font-size='10.5' text-anchor='middle' fill='#475569'>${escHtml(spec.subtitle)}</text>")
            curTop += 13.0
        }

        val left = 58.0
        val top = curTop + 6.0
        val plotW = 476.0
        val plotH = 176.0
        val plotBottom = top + plotH
        val plotRight = left + plotW

        if (spec.chartType == ChartType.PIE && spec.series.isNotEmpty()) {
            val vals = spec.series.first().values
            val total = vals.sum().coerceAtLeast(1.0)
            val cx = left + plotW / 2.0
            val cy = top + plotH / 2.0
            val r = min(plotW, plotH) * 0.42
            var angle = -Math.PI / 2.0
            vals.forEachIndexed { idx, v ->
                val frac = v / total
                val sweep = frac * 2.0 * Math.PI
                val x1 = cx + r * kotlin.math.cos(angle)
                val y1 = cy + r * kotlin.math.sin(angle)
                val x2 = cx + r * kotlin.math.cos(angle + sweep)
                val y2 = cy + r * kotlin.math.sin(angle + sweep)
                val largeArc = if (sweep > Math.PI) 1 else 0
                val col = PALETTE_CSS[idx % PALETTE_CSS.size]
                if (frac >= 0.9999) {
                    out.write("<circle cx='$cx' cy='$cy' r='$r' fill='$col' stroke='#ffffff' stroke-width='2'/>")
                } else if (v > 0.0) {
                    out.write("<path d='M $cx $cy L $x1 $y1 A $r $r 0 $largeArc 1 $x2 $y2 Z' fill='$col' stroke='#ffffff' stroke-width='2'/>")
                }
                angle += sweep
            }
            writeSvgFooterAndLegend(spec, w, plotBottom, out)
            out.write("</svg>")
            return
        }

        // Axes
        out.write("<line x1='$left' y1='$plotBottom' x2='$plotRight' y2='$plotBottom' stroke='#475569' stroke-width='1.4'/>")
        out.write("<line x1='$left' y1='$top' x2='$left' y2='$plotBottom' stroke='#475569' stroke-width='1.4'/>")

        if (spec.chartType == ChartType.SCATTER || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
            val pts = spec.scatterPoints
            if (pts.isNotEmpty()) {
                val minX = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.x }
                val maxX = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.x }.let { if (it == minX) minX + 1.0 else it }
                val minY = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.y }
                val maxY = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.y }.let { if (it == minY) minY + 1.0 else it }
                for (tick in 0..4) {
                    val frac = tick / 4.0
                    val py = plotBottom - frac * plotH
                    out.write("<line x1='$left' y1='$py' x2='$plotRight' y2='$py' stroke='#cbd5e1' stroke-width='0.7'/>")
                    out.write("<text x='${left - 6}' y='${py + 3}' font-size='9.5' text-anchor='end' fill='#475569'>${formatAxisNum(minY + (maxY - minY) * frac)}</text>")
                    val px = left + frac * plotW
                    out.write("<text x='$px' y='${plotBottom + 14}' font-size='9.5' text-anchor='middle' fill='#475569'>${formatAxisNum(minX + (maxX - minX) * frac)}</text>")
                }
                if (spec.referenceLine || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
                    out.write("<line x1='$left' y1='$plotBottom' x2='$plotRight' y2='$top' stroke='#dc2626' stroke-width='2' stroke-opacity='0.85'/>")
                }
                val groups = pts.map { it.group }.distinct()
                for (pt in pts) {
                    val gIdx = groups.indexOf(pt.group).coerceAtLeast(0)
                    val px = left + ((pt.x - minX) / (maxX - minX)).coerceIn(0.0, 1.0) * plotW
                    val py = plotBottom - ((pt.y - minY) / (maxY - minY)).coerceIn(0.0, 1.0) * plotH
                    out.write("<circle cx='$px' cy='$py' r='4' fill='${PALETTE_CSS[gIdx % PALETTE_CSS.size]}' fill-opacity='0.85'/>")
                }
            }
            writeSvgFooterAndLegend(spec, w, plotBottom, out)
            out.write("</svg>")
            return
        }

        if (spec.chartType == ChartType.BOXPLOT) {
            val boxes = spec.boxplotStats
            if (boxes.isNotEmpty()) {
                val minY = boxes.minOf { it.min }
                val maxY = boxes.maxOf { it.max }.let { if (it == minY) minY + 1.0 else it }
                for (tick in 0..4) {
                    val frac = tick / 4.0
                    val py = plotBottom - frac * plotH
                    out.write("<line x1='$left' y1='$py' x2='$plotRight' y2='$py' stroke='#cbd5e1' stroke-width='0.7'/>")
                    out.write("<text x='${left - 6}' y='${py + 3}' font-size='9.5' text-anchor='end' fill='#475569'>${formatAxisNum(minY + (maxY - minY) * frac)}</text>")
                }
                val slotW = plotW / boxes.size
                boxes.forEachIndexed { idx, b ->
                    val cx = left + idx * slotW + slotW / 2.0
                    val boxW = min(slotW * 0.45, 48.0)
                    fun toY(v: Double) = plotBottom - ((v - minY) / (maxY - minY)) * plotH
                    val yMin = toY(b.min); val yQ1 = toY(b.q1); val yMed = toY(b.median); val yQ3 = toY(b.q3); val yMax = toY(b.max)
                    out.write("<line x1='$cx' y1='$yMax' x2='$cx' y2='$yMin' stroke='#0f172a' stroke-width='1.6'/>")
                    out.write("<line x1='${cx - boxW * 0.3}' y1='$yMax' x2='${cx + boxW * 0.3}' y2='$yMax' stroke='#0f172a' stroke-width='1.6'/>")
                    out.write("<line x1='${cx - boxW * 0.3}' y1='$yMin' x2='${cx + boxW * 0.3}' y2='$yMin' stroke='#0f172a' stroke-width='1.6'/>")
                    out.write("<rect x='${cx - boxW / 2}' y='$yQ3' width='$boxW' height='${max(2.0, yQ1 - yQ3)}' fill='${PALETTE_CSS[idx % PALETTE_CSS.size]}' fill-opacity='0.78' stroke='#0f172a' stroke-width='1.2'/>")
                    out.write("<line x1='${cx - boxW / 2}' y1='$yMed' x2='${cx + boxW / 2}' y2='$yMed' stroke='#ffffff' stroke-width='2.6'/>")
                    out.write("<text x='$cx' y='${plotBottom + 14}' font-size='9.5' text-anchor='middle' fill='#475569'>${escHtml(b.category.take(10))}</text>")
                }
            }
            writeSvgFooterAndLegend(spec, w, plotBottom, out)
            out.write("</svg>")
            return
        }

        if (spec.series.isNotEmpty() && spec.categories.isNotEmpty()) {
            val maxV = when {
                spec.chartType == ChartType.KAPLAN_MEIER -> 1.05
                spec.chartType == ChartType.STACKED_BAR -> {
                    spec.categories.indices.maxOf { i -> spec.series.sumOf { it.values.getOrElse(i) { 0.0 } } }.coerceAtLeast(1.0) * 1.08
                }
                else -> {
                    (spec.series.flatMap { s ->
                        s.values.mapIndexed { idx, v -> v + s.errorValues.getOrElse(idx) { 0.0 } }
                    }.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0) * 1.08
                }
            }

            for (tick in 0..4) {
                val frac = tick / 4.0
                val py = plotBottom - frac * plotH
                out.write("<line x1='$left' y1='$py' x2='$plotRight' y2='$py' stroke='#cbd5e1' stroke-width='0.7'/>")
                out.write("<text x='${left - 6}' y='${py + 3}' font-size='9.5' text-anchor='end' fill='#475569'>${formatAxisNum(maxV * frac)}</text>")
            }

            val catCount = spec.categories.size
            val grpW = plotW / catCount

            when (spec.chartType) {
                ChartType.KAPLAN_MEIER -> {
                    spec.series.forEachIndexed { sIdx, ser ->
                        val col = PALETTE_CSS[sIdx % PALETTE_CSS.size]
                        val sb = StringBuilder()
                        ser.values.forEachIndexed { cIdx, v ->
                            val px = left + cIdx * grpW + grpW / 2.0
                            val py = plotBottom - (v / maxV) * plotH
                            if (cIdx == 0) {
                                sb.append("M $px $py ")
                            } else {
                                val prevPy = plotBottom - (ser.values[cIdx - 1] / maxV) * plotH
                                sb.append("L $px $prevPy L $px $py ")
                            }
                        }
                        out.write("<path d='$sb' fill='none' stroke='$col' stroke-width='2.4'/>")
                    }
                }
                ChartType.LINE, ChartType.AREA, ChartType.SCREE_PLOT -> {
                    if (spec.chartType == ChartType.SCREE_PLOT && maxV >= 1.0) {
                        val cutY = plotBottom - (1.0 / maxV) * plotH
                        out.write("<line x1='$left' y1='$cutY' x2='$plotRight' y2='$cutY' stroke='#dc2626' stroke-width='1.8' stroke-dasharray='6,5'/>")
                    }
                    spec.series.forEachIndexed { sIdx, ser ->
                        val col = PALETTE_CSS[sIdx % PALETTE_CSS.size]
                        val pts = ser.values.mapIndexed { cIdx, v ->
                            (left + cIdx * grpW + grpW / 2.0) to (plotBottom - (v / maxV) * plotH)
                        }
                        if (spec.chartType == ChartType.AREA && pts.size >= 2) {
                            val areaD = buildString {
                                append("M ${pts.first().first} $plotBottom ")
                                pts.forEach { (px, py) -> append("L $px $py ") }
                                append("L ${pts.last().first} $plotBottom Z")
                            }
                            out.write("<path d='$areaD' fill='$col' fill-opacity='0.28'/>")
                        }
                        if (pts.isNotEmpty()) {
                            val lineD = pts.joinToString(" ") { (px, py) -> "${if (px == pts.first().first && py == pts.first().second) "M" else "L"} $px $py" }
                            out.write("<path d='$lineD' fill='none' stroke='$col' stroke-width='2.6'/>")
                            pts.forEach { (px, py) ->
                                out.write("<circle cx='$px' cy='$py' r='4.2' fill='$col'/><circle cx='$px' cy='$py' r='1.8' fill='#fff'/>")
                            }
                        }
                    }
                }
                ChartType.STACKED_BAR -> {
                    spec.categories.indices.forEach { cIdx ->
                        val bx = left + cIdx * grpW + grpW * 0.18
                        val bw = max(4.0, grpW * 0.64)
                        var curBottom = plotBottom
                        spec.series.forEachIndexed { sIdx, ser ->
                            val v = ser.values.getOrElse(cIdx) { 0.0 }
                            val bh = (v / maxV) * plotH
                            out.write("<rect x='$bx' y='${curBottom - bh}' width='$bw' height='$bh' fill='${PALETTE_CSS[sIdx % PALETTE_CSS.size]}'/>")
                            curBottom -= bh
                        }
                    }
                }
                else -> {
                    val isHist = spec.chartType == ChartType.HISTOGRAM
                    val gapRatio = if (isHist) 0.02 else 0.14
                    val innerW = grpW * (1.0 - gapRatio * 2.0)
                    val barW = max(3.0, innerW / spec.series.size)
                    val barGap = if (isHist) 0.8 else 2.0
                    spec.categories.indices.forEach { cIdx ->
                        val gx = left + cIdx * grpW + grpW * gapRatio
                        spec.series.forEachIndexed { sIdx, ser ->
                            val v = ser.values.getOrElse(cIdx) { 0.0 }
                            val bh = (v / maxV) * plotH
                            val bx = gx + sIdx * barW
                            val by = plotBottom - bh
                            val drawW = max(2.0, barW - barGap)
                            val fillCol = if (isHist) HIST_FILL_CSS else PALETTE_CSS[sIdx % PALETTE_CSS.size]
                            val strokeCol = if (isHist) HIST_BORDER_CSS else "rgba(0,0,0,0.18)"
                            out.write("<rect x='$bx' y='$by' width='$drawW' height='$bh' fill='$fillCol' stroke='$strokeCol' stroke-width='1'/>")

                            val err = ser.errorValues.getOrElse(cIdx) { 0.0 }
                            if (err > 0.0) {
                                val cx = bx + drawW / 2.0
                                val yTop = max(top, plotBottom - ((v + err) / maxV) * plotH)
                                val yBot = min(plotBottom, plotBottom - ((v - err).coerceAtLeast(0.0) / maxV) * plotH)
                                out.write("<line x1='$cx' y1='$yTop' x2='$cx' y2='$yBot' stroke='#0f172a' stroke-width='1.5'/>")
                                out.write("<line x1='${cx - 4}' y1='$yTop' x2='${cx + 4}' y2='$yTop' stroke='#0f172a' stroke-width='1.5'/>")
                                out.write("<line x1='${cx - 4}' y1='$yBot' x2='${cx + 4}' y2='$yBot' stroke='#0f172a' stroke-width='1.5'/>")
                            }
                        }
                    }

                    // Normal Curve Overlay (matches ChartRenderer.kt 1:1)
                    if (isHist && spec.showNormalCurve && spec.normalStdDev != null && spec.normalStdDev > 0.0) {
                        val peakY = spec.series.first().values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
                        val steps = 60
                        val d = buildString {
                            for (i in 0..steps) {
                                val frac = i.toDouble() / steps
                                val z = -3.0 + 6.0 * frac
                                val bell = exp(-0.5 * z * z)
                                val px = left + frac * plotW
                                val py = plotBottom - ((bell * peakY * 0.85) / maxV) * plotH
                                append(if (i == 0) "M $px $py " else "L $px $py ")
                            }
                        }
                        out.write("<path d='$d' fill='none' stroke='$HIST_CURVE_CSS' stroke-width='2.4'/>")
                    }
                }
            }

            val stepEvery = max(1, catCount / 6)
            spec.categories.forEachIndexed { cIdx, cat ->
                if (cIdx % stepEvery == 0) {
                    val cx = left + cIdx * grpW + grpW / 2.0
                    out.write("<text x='$cx' y='${plotBottom + 14}' font-size='9.5' text-anchor='middle' fill='#334155'>${escHtml(cat.take(10))}</text>")
                }
            }
        }

        writeSvgFooterAndLegend(spec, w, plotBottom, out)
        out.write("</svg>")
    }

    private fun writeSvgFooterAndLegend(spec: ChartSpec, w: Double, plotBottom: Double, out: Writer) {
        var curY = plotBottom + 28.0
        if (spec.xAxisLabel.isNotBlank()) {
            out.write("<text x='${w / 2}' y='$curY' font-size='10.5' font-weight='bold' text-anchor='middle' fill='#0f172a'>${escHtml(spec.xAxisLabel.take(40))}</text>")
            curY += 14.0
        }
        if (spec.chartType == ChartType.HISTOGRAM && spec.normalMean != null) {
            val statsLine = "Mean = ${com.example.model.formatCleanDecimal(spec.normalMean, 2)}  |  Std. Dev. = ${com.example.model.formatCleanDecimal(spec.normalStdDev ?: 0.0, 2)}  |  N = ${spec.sampleCount}"
            out.write("<text x='${w / 2}' y='$curY' font-size='10.5' text-anchor='middle' fill='#475569'>$statsLine</text>")
            curY += 14.0
        } else if (spec.series.size > 1 || spec.chartType == ChartType.PIE) {
            val items = if (spec.chartType == ChartType.PIE) spec.categories else spec.series.map { it.seriesName }
            var lx = 58.0
            items.take(6).forEachIndexed { idx, name ->
                val col = PALETTE_CSS[idx % PALETTE_CSS.size]
                out.write("<rect x='$lx' y='${curY - 8}' width='9' height='9' rx='2' fill='$col'/>")
                out.write("<text x='${lx + 13}' y='$curY' font-size='10' fill='#475569'>${escHtml(name.take(14))}</text>")
                lx += 82.0
            }
            curY += 14.0
        }
        if (spec.footnote.isNotBlank()) {
            out.write("<text x='${w / 2}' y='$curY' font-size='9.5' text-anchor='middle' fill='#64748b'>${escHtml(spec.footnote)}</text>")
        }
    }

    // -------------------------------------------------------------------------
    // Streamed RTF, CSV & Plain Text
    // -------------------------------------------------------------------------
    fun buildRtf(nodes: List<OutputNode>): String =
        StringWriter(2048).also { streamRtf(nodes, it) }.toString()

    private fun streamRtf(nodes: List<OutputNode>, out: Writer) {
        val synthetic = if (nodes.isEmpty()) emptyList() else listOf(OutputSection(title = "Output Report", nodes = nodes))
        streamRtfSections(synthetic, out, ExportOptions(includeTableOfContents = false, includePageNumbers = true))
    }

    private fun streamRtfSections(sections: List<OutputSection>, out: Writer, exportOptions: ExportOptions) {
        out.write("{\\rtf1\\ansi\\ansicpg1256\\deff0\\uc1{\\fonttbl{\\f0\\fnil\\fcharset178 Vazirmatn;}{\\f1\\fmodern\\fcharset0 Courier New;}{\\f2\\fswiss\\fcharset178 Tahoma;}{\\f3\\fswiss\\fcharset178 Arial;}}\n")
        if (exportOptions.includePageNumbers) {
            out.write("{\\footer\\pard\\qc\\fs16 Page {\\field{\\*\\fldinst PAGE}} of {\\field{\\*\\fldinst NUMPAGES}}\\par}\n")
        }
        out.write("\\pard\\ltrpar\\f0\\fs28\\b StatLab Studio Output\\b0\\fs20\\par\\par\n")
        if (exportOptions.includeTableOfContents && sections.isNotEmpty()) {
            out.write("\\pard\\ltrpar\\fs24\\b Table of Contents\\b0\\fs20\\par\n")
            sections.forEachIndexed { idx, sec ->
                val secDir = rtfParagraphPrefix(sec.title)
                out.write("$secDir\\b ${idx + 1}. ${escRtf(sec.title)}\\b0\\par\n")
                sec.nodes.forEach { n ->
                    val lbl = when (n) {
                        is OutputNode.TitleNode -> n.text
                        is OutputNode.LogNode -> "Syntax Log"
                        is OutputNode.TextNode -> n.title.ifBlank { n.label }
                        is OutputNode.PivotTableNode -> n.title.ifBlank { n.label }
                        is OutputNode.ChartNode -> n.chartSpec.title.ifBlank { n.label }
                    }
                    val lblDir = rtfParagraphPrefix(lbl)
                    out.write("$lblDir    - ${escRtf(lbl)}\\par\n")
                }
            }
            out.write("\\page\n")
        }
        sections.flatMap { it.nodes }.forEach { node ->
            when (node) {
                is OutputNode.TitleNode -> {
                    out.write("${rtfParagraphPrefix(node.text)}\\fs24\\b ${escRtf(node.text)}\\b0\\fs20\\par\n")
                }
                is OutputNode.LogNode -> {
                    val logFont = if (containsPersian(node.syntax)) "\\f0" else "\\f1"
                    out.write("\\pard\\ltrpar$logFont\\fs18 ${escRtf(node.syntax)}\\f0\\fs20\\par\n")
                }
                is OutputNode.TextNode -> {
                    val dir = rtfParagraphPrefix(node.title + node.body)
                    out.write("$dir\\b ${escRtf(node.title)}:\\b0  ${escRtf(node.body)}\\par\n")
                }
                is OutputNode.PivotTableNode -> {
                    val grid = PivotTableBuilder.buildGrid(node)
                    out.write("\\par${rtfParagraphPrefix(node.title)}\\b ${escRtf(node.title)}\\b0\\par\n")
                    val headers = node.rowDimensions.ifEmpty { listOf("Item") } + grid.colHeaders.map { it.replace("\n", " ") }
                    emitRtfRow(out, headers, bold = true)
                    grid.rows.forEach { r ->
                        emitRtfRow(out, r.rowDimLabels + r.cellValues, bold = r.isTotal)
                    }
                    out.write("\\pard\\ltrpar\\par\n")
                }
                is OutputNode.ChartNode -> {
                    out.write("\\par${rtfParagraphPrefix(node.chartSpec.title)}\\b [Chart] ${escRtf(node.chartSpec.title)}\\b0\\par\n")
                }
            }
        }
        out.write("}\n")
    }

    private fun emitRtfRow(out: Writer, cells: List<String>, bold: Boolean) {
        val rowHasPersian = cells.any { containsPersian(it) }
        out.write("\\trowd\\trgaph108\\trleft-108")
        if (rowHasPersian) out.write("\\rtlrow")
        cells.forEachIndexed { idx, _ -> out.write("\\cellx${(idx + 1) * 1800}") }
        out.write("\n")
        cells.forEach { c ->
            if (containsPersian(c)) out.write("\\rtlch\\lang1065 ") else out.write("\\ltrch ")
            if (bold) out.write("\\b ")
            out.write(escRtf(c))
            if (bold) out.write("\\b0")
            out.write("\\cell ")
        }
        out.write("\\row\n")
    }

    fun buildCsv(nodes: List<OutputNode>): String =
        StringWriter(2048).also { streamCsv(nodes, it) }.toString()

    private fun streamCsv(nodes: List<OutputNode>, out: Writer) {
        nodes.forEach { node ->
            when (node) {
                is OutputNode.TitleNode -> out.write("${csvCell(node.text)}\n")
                is OutputNode.PivotTableNode -> {
                    val grid = PivotTableBuilder.buildGrid(node)
                    out.write("${csvCell(node.title)}\n")
                    val headers = node.rowDimensions.ifEmpty { listOf("Item") } + grid.colHeaders.map { it.replace("\n", " ") }
                    out.write(headers.joinToString(",") { csvCell(it) })
                    out.write("\n")
                    grid.rows.forEach { r ->
                        out.write((r.rowDimLabels + r.cellValues).joinToString(",") { csvCell(it) })
                        out.write("\n")
                    }
                    out.write("\n")
                }
                is OutputNode.ChartNode -> {
                    out.write("${csvCell(node.chartSpec.title)}\n")
                    if (node.chartSpec.categories.isNotEmpty()) {
                        out.write((listOf("Category") + node.chartSpec.series.map { it.seriesName }).joinToString(",") { csvCell(it) })
                        out.write("\n")
                        node.chartSpec.categories.forEachIndexed { idx, cat ->
                            val vals = node.chartSpec.series.map { com.example.model.formatCleanDecimal(it.values.getOrElse(idx) { 0.0 }, 2) }
                            out.write((listOf(cat) + vals).joinToString(",") { csvCell(it) })
                            out.write("\n")
                        }
                    }
                    out.write("\n")
                }
                else -> {}
            }
        }
    }

    fun buildPlainText(nodes: List<OutputNode>): String =
        StringWriter(2048).also { streamPlainText(nodes, it) }.toString()

    private fun streamPlainText(nodes: List<OutputNode>, out: Writer) {
        val synthetic = if (nodes.isEmpty()) emptyList() else listOf(OutputSection(title = "Output Report", nodes = nodes))
        streamPlainTextSections(synthetic, out, ExportOptions(includeTableOfContents = false, includePageNumbers = false))
    }

    private fun streamPlainTextSections(sections: List<OutputSection>, out: Writer, exportOptions: ExportOptions) {
        if (exportOptions.includeTableOfContents && sections.isNotEmpty()) {
            out.write("=== TABLE OF CONTENTS ===\n")
            sections.forEachIndexed { idx, sec ->
                val pageSuffix = if (exportOptions.includePageNumbers) " .... Page ${idx + 1}" else ""
                out.write("${idx + 1}. ${sec.title}$pageSuffix\n")
                sec.nodes.forEach { n ->
                    val lbl = when (n) {
                        is OutputNode.TitleNode -> n.text
                        is OutputNode.LogNode -> "Syntax Log"
                        is OutputNode.TextNode -> n.title.ifBlank { n.label }
                        is OutputNode.PivotTableNode -> n.title.ifBlank { n.label }
                        is OutputNode.ChartNode -> n.chartSpec.title.ifBlank { n.label }
                    }
                    out.write("   - $lbl\n")
                }
            }
            out.write("\n----------------------------------------\n\n")
        }
        sections.forEachIndexed { secIdx, sec ->
            if (exportOptions.includePageNumbers) {
                out.write("--- Page ${secIdx + 1} ---\n")
            }
            sec.nodes.forEach { node ->
                when (node) {
                    is OutputNode.TitleNode -> out.write("=== ${node.text} ===\n\n")
                    is OutputNode.LogNode -> out.write("${node.syntax}\n\n")
                    is OutputNode.TextNode -> out.write("${node.title}: ${node.body}\n\n")
                    is OutputNode.PivotTableNode -> {
                        out.write(PivotTableBuilder.formatAsPlainText(node))
                        out.write("\n")
                    }
                    is OutputNode.ChartNode -> out.write("[Chart: ${node.chartSpec.title}]\n\n")
                }
            }
        }
    }

    private fun formatAxisNum(v: Double): String {
        val clean = com.example.model.normalizeNegativeZero(v, 1)
        return if (abs(clean) >= 100 || clean % 1.0 == 0.0) {
            com.example.model.formatCleanDecimal(clean, 0)
        } else {
            com.example.model.formatCleanDecimal(clean, 1)
        }
    }

    private fun containsPersian(v: String): Boolean {
        for (ch in v) {
            val code = ch.code
            if (code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF) {
                return true
            }
        }
        return false
    }

    private fun rtfParagraphPrefix(v: String): String =
        if (containsPersian(v)) "\\pard\\rtlpar\\qr\\rtlch\\lang1065\\f0 " else "\\pard\\ltrpar\\ql\\ltrch\\f0 "

    private fun cssHex(argb: Long): String = String.format(Locale.US, "#%06X", argb and 0xFFFFFFL)
    private fun csvCell(v: String): String = "\"" + v.replace("\"", "\"\"") + "\""
    private fun escHtml(v: String): String = v
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun escRtf(v: String): String {
        val sb = StringBuilder(v.length + 16)
        for (ch in v) {
            when {
                ch == '\\' -> sb.append("\\\\")
                ch == '{' -> sb.append("\\{")
                ch == '}' -> sb.append("\\}")
                ch == '\r' -> {}
                ch == '\n' -> sb.append(" ")
                ch == '\t' -> sb.append("\\tab ")
                ch.code in 32..126 -> sb.append(ch)
                ch.code < 32 -> sb.append(' ')
                else -> {
                    val signed = ch.code.toShort().toInt()
                    sb.append("\\u").append(signed).append('?')
                }
            }
        }
        return sb.toString()
    }
}
