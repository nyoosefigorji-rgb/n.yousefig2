package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalAppStrings
import com.example.model.ChartSpec
import com.example.model.ChartType
import com.example.ui.theme.ChartPalette
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic
import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val MAX_SCATTER_DRAW_POINTS = 1500

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartRenderer(
    spec: ChartSpec,
    modifier: Modifier = Modifier
) {
    val s = LocalAppStrings.current
    val textMeasurer = rememberTextMeasurer()
    val surfaceBg = MaterialTheme.colorScheme.surface
    val borderCol = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val titleColor = MaterialTheme.colorScheme.onSurface
    val reusableAreaPath = remember { Path() }
    val reusableNormalPath = remember { Path() }
    val sampledScatterPoints = remember(spec.scatterPoints) {
        val raw = spec.scatterPoints
        if (raw.size <= MAX_SCATTER_DRAW_POINTS) {
            raw
        } else {
            val out = ArrayList<com.example.model.ScatterPoint>(MAX_SCATTER_DRAW_POINTS)
            val step = raw.size.toDouble() / MAX_SCATTER_DRAW_POINTS
            var pos = 0.0
            while (out.size < MAX_SCATTER_DRAW_POINTS && pos.toInt() < raw.size) {
                out.add(raw[pos.toInt()])
                pos += step
            }
            out
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(surfaceBg)
            .border(1.dp, borderCol, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        if (spec.title.isNotBlank()) {
            Text(
                text = spec.title,
                fontFamily = if (containsPersianOrArabic(spec.title)) VazirmatnFamily else MaterialTheme.typography.titleMedium.fontFamily,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (spec.subtitle.isNotBlank()) {
            Text(
                text = spec.subtitle,
                fontFamily = if (containsPersianOrArabic(spec.subtitle)) VazirmatnFamily else MaterialTheme.typography.bodySmall.fontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = labelColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))

        if (spec.chartType == ChartType.PATH_DIAGRAM && spec.mediationData != null) {
            MediationPathDiagramView(spec.mediationData, titleColor, labelColor, borderCol)
            if (spec.footnote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(spec.footnote, style = MaterialTheme.typography.bodySmall, color = labelColor)
            }
            return@Column
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                val leftPad = 64f
                val rightPad = 24f
                val topPad = 18f
                val bottomPad = 48f
                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(40f)
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(40f)
                val plotLeft = leftPad
                val plotTop = topPad
                val plotBottom = topPad + plotH
                val plotRight = leftPad + plotW

                if (spec.chartType == ChartType.PIE) {
                    val vals = spec.series.firstOrNull()?.values.orEmpty()
                    val total = vals.sum().coerceAtLeast(1.0)
                    val radius = min(plotW, plotH) * 0.44f
                    val cx = plotLeft + plotW / 2f
                    val cy = plotTop + plotH / 2f
                    var start = -90f
                    vals.forEachIndexed { idx, v ->
                        val sweep = (v / total * 360.0).toFloat()
                        drawArc(
                            color = ChartPalette[idx % ChartPalette.size],
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(cx - radius, cy - radius),
                            size = Size(radius * 2f, radius * 2f)
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(cx - radius, cy - radius),
                            size = Size(radius * 2f, radius * 2f),
                            style = Stroke(width = 2f)
                        )
                        start += sweep
                    }
                    return@Canvas
                }

                // Axes & Grid
                drawLine(color = borderCol, start = Offset(plotLeft, plotTop), end = Offset(plotLeft, plotBottom), strokeWidth = 2f)
                drawLine(color = borderCol, start = Offset(plotLeft, plotBottom), end = Offset(plotRight, plotBottom), strokeWidth = 2f)

                if (spec.chartType == ChartType.SCATTER || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
                    val pts = sampledScatterPoints
                    if (pts.isEmpty()) return@Canvas
                    val minX = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.x }
                    val maxX = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.x }.let { if (it == minX) minX + 1.0 else it }
                    val minY = if (spec.chartType == ChartType.PP_PLOT) 0.0 else pts.minOf { it.y }
                    val maxY = if (spec.chartType == ChartType.PP_PLOT) 1.0 else pts.maxOf { it.y }.let { if (it == minY) minY + 1.0 else it }

                    for (tick in 0..4) {
                        val frac = tick / 4f
                        val yVal = minY + (maxY - minY) * frac
                        val py = plotBottom - frac * plotH
                        drawLine(color = borderCol.copy(alpha = 0.4f), start = Offset(plotLeft, py), end = Offset(plotRight, py), strokeWidth = 1f)
                        val lbl = textMeasurer.measure(formatAxisNum(yVal), TextStyle(fontSize = 9.sp, color = labelColor))
                        drawText(lbl, topLeft = Offset(plotLeft - lbl.size.width - 6f, py - lbl.size.height / 2f))

                        val xVal = minX + (maxX - minX) * frac
                        val px = plotLeft + frac * plotW
                        val xLbl = textMeasurer.measure(formatAxisNum(xVal), TextStyle(fontSize = 9.sp, color = labelColor))
                        drawText(xLbl, topLeft = Offset(px - xLbl.size.width / 2f, plotBottom + 6f))
                    }

                    if (spec.referenceLine || spec.chartType == ChartType.PP_PLOT || spec.chartType == ChartType.QQ_PLOT) {
                        drawLine(
                            color = Color(0xFFDC2626).copy(alpha = 0.85f),
                            start = Offset(plotLeft, plotBottom),
                            end = Offset(plotRight, plotTop),
                            strokeWidth = 2.4f
                        )
                    }

                    val xRange = (maxX - minX).coerceAtLeast(1e-12)
                    val yRange = (maxY - minY).coerceAtLeast(1e-12)
                    val groupedOffsets = LinkedHashMap<Int, ArrayList<Offset>>()
                    val groupIndexMap = HashMap<String, Int>()
                    pts.forEach { pt ->
                        val gIdx = groupIndexMap.getOrPut(pt.group) { groupIndexMap.size }
                        val colorIdx = gIdx % ChartPalette.size
                        val px = plotLeft + (((pt.x - minX) / xRange).toFloat().coerceIn(0f, 1f)) * plotW
                        val py = plotBottom - (((pt.y - minY) / yRange).toFloat().coerceIn(0f, 1f)) * plotH
                        groupedOffsets.getOrPut(colorIdx) { ArrayList() }.add(Offset(px, py))
                    }
                    groupedOffsets.forEach { (colorIdx, offsets) ->
                        drawPoints(
                            points = offsets,
                            pointMode = PointMode.Points,
                            color = ChartPalette[colorIdx].copy(alpha = 0.85f),
                            strokeWidth = 9.5f,
                            cap = StrokeCap.Round
                        )
                    }
                    return@Canvas
                }

                if (spec.chartType == ChartType.BOXPLOT) {
                    val boxes = spec.boxplotStats
                    if (boxes.isEmpty()) return@Canvas
                    val minY = boxes.minOf { it.min }
                    val maxY = boxes.maxOf { it.max }.let { if (it == minY) minY + 1.0 else it }
                    for (tick in 0..4) {
                        val frac = tick / 4f
                        val yVal = minY + (maxY - minY) * frac
                        val py = plotBottom - frac * plotH
                        drawLine(color = borderCol.copy(alpha = 0.4f), start = Offset(plotLeft, py), end = Offset(plotRight, py), strokeWidth = 1f)
                        val lbl = textMeasurer.measure(formatAxisNum(yVal), TextStyle(fontSize = 9.sp, color = labelColor))
                        drawText(lbl, topLeft = Offset(plotLeft - lbl.size.width - 6f, py - lbl.size.height / 2f))
                    }
                    val slotW = plotW / boxes.size
                    boxes.forEachIndexed { idx, b ->
                        val cx = plotLeft + idx * slotW + slotW / 2f
                        val boxW = (slotW * 0.45f).coerceAtMost(56f)
                        fun toY(v: Double) = plotBottom - ((v - minY) / (maxY - minY)).toFloat() * plotH
                        val yMin = toY(b.min)
                        val yQ1 = toY(b.q1)
                        val yMed = toY(b.median)
                        val yQ3 = toY(b.q3)
                        val yMax = toY(b.max)
                        drawLine(color = titleColor, start = Offset(cx, yMax), end = Offset(cx, yMin), strokeWidth = 2f)
                        drawLine(color = titleColor, start = Offset(cx - boxW * 0.3f, yMax), end = Offset(cx + boxW * 0.3f, yMax), strokeWidth = 2f)
                        drawLine(color = titleColor, start = Offset(cx - boxW * 0.3f, yMin), end = Offset(cx + boxW * 0.3f, yMin), strokeWidth = 2f)
                        drawRect(
                            color = ChartPalette[idx % ChartPalette.size].copy(alpha = 0.78f),
                            topLeft = Offset(cx - boxW / 2f, yQ3),
                            size = Size(boxW, (yQ1 - yQ3).coerceAtLeast(2f))
                        )
                        drawRect(
                            color = titleColor,
                            topLeft = Offset(cx - boxW / 2f, yQ3),
                            size = Size(boxW, (yQ1 - yQ3).coerceAtLeast(2f)),
                            style = Stroke(width = 1.5f)
                        )
                        drawLine(color = Color.White, start = Offset(cx - boxW / 2f, yMed), end = Offset(cx + boxW / 2f, yMed), strokeWidth = 3f)

                        val catTxt = b.category.take(10)
                        val catLbl = textMeasurer.measure(
                            catTxt,
                            TextStyle(
                                fontSize = 9.sp,
                                color = labelColor,
                                fontFamily = if (containsPersianOrArabic(catTxt)) VazirmatnFamily else null
                            )
                        )
                        drawText(catLbl, topLeft = Offset(cx - catLbl.size.width / 2f, plotBottom + 6f))
                    }
                    return@Canvas
                }

                if (spec.chartType == ChartType.DENDROGRAM) {
                    val leaves = spec.categories
                    val merges = spec.dendrogramMerges
                    if (leaves.isEmpty()) return@Canvas
                    val dendLeftPad = 92f
                    val dendW = (size.width - dendLeftPad - rightPad).coerceAtLeast(60f)
                    val dendTop = 28f
                    val dendBottom = size.height - 26f
                    val dendH = (dendBottom - dendTop).coerceAtLeast(60f)
                    val maxDist = merges.maxOfOrNull { it.distance }?.coerceAtLeast(1e-9) ?: 1.0

                    // Top rescaled distance axis 0 .. 25 (SPSS style)
                    drawLine(color = borderCol, start = Offset(dendLeftPad, dendTop), end = Offset(dendLeftPad + dendW, dendTop), strokeWidth = 1.8f)
                    for (tickVal in listOf(0, 5, 10, 15, 20, 25)) {
                        val tx = dendLeftPad + (tickVal / 25f) * dendW
                        drawLine(color = borderCol.copy(alpha = 0.35f), start = Offset(tx, dendTop), end = Offset(tx, dendBottom), strokeWidth = 1f)
                        val lbl = textMeasurer.measure(tickVal.toString(), TextStyle(fontSize = 9.sp, color = labelColor))
                        drawText(lbl, topLeft = Offset(tx - lbl.size.width / 2f, dendTop - lbl.size.height - 3f))
                    }

                    val stepY = dendH / leaves.size.coerceAtLeast(1)
                    val nodeX = HashMap<Int, Float>()
                    val nodeY = HashMap<Int, Float>()
                    leaves.forEachIndexed { idx, leafName ->
                        val ly = dendTop + (idx + 0.5f) * stepY
                        nodeX[idx] = dendLeftPad
                        nodeY[idx] = ly
                        val lblText = leafName.take(12)
                        val lbl = textMeasurer.measure(
                            lblText,
                            TextStyle(
                                fontSize = 9.sp,
                                color = labelColor,
                                fontFamily = if (containsPersianOrArabic(lblText)) VazirmatnFamily else null
                            )
                        )
                        drawText(lbl, topLeft = Offset((dendLeftPad - lbl.size.width - 6f).coerceAtLeast(2f), ly - lbl.size.height / 2f))
                    }

                    val branchColor = ChartPalette[0]
                    merges.forEach { m ->
                        val lx = nodeX[m.leftIndex] ?: dendLeftPad
                        val ly = nodeY[m.leftIndex] ?: dendTop
                        val rx = nodeX[m.rightIndex] ?: dendLeftPad
                        val ry = nodeY[m.rightIndex] ?: dendTop
                        val mx = dendLeftPad + ((m.distance / maxDist).toFloat().coerceIn(0f, 1f)) * dendW
                        drawLine(color = branchColor, start = Offset(lx, ly), end = Offset(mx, ly), strokeWidth = 2.2f)
                        drawLine(color = branchColor, start = Offset(rx, ry), end = Offset(mx, ry), strokeWidth = 2.2f)
                        drawLine(color = branchColor, start = Offset(mx, ly), end = Offset(mx, ry), strokeWidth = 2.2f)
                        nodeX[m.mergedIndex] = mx
                        nodeY[m.mergedIndex] = (ly + ry) / 2f
                    }
                    return@Canvas
                }

                if (spec.chartType == ChartType.ERROR_BAR) {
                    if (spec.categories.isEmpty() || spec.series.isEmpty()) return@Canvas
                    val allLow = spec.series.flatMap { ser ->
                        ser.values.mapIndexed { idx, v -> v - ser.errorValues.getOrElse(idx) { 0.0 } }
                    }
                    val allHigh = spec.series.flatMap { ser ->
                        ser.values.mapIndexed { idx, v -> v + ser.errorValues.getOrElse(idx) { 0.0 } }
                    }
                    val rawMin = allLow.minOrNull() ?: 0.0
                    val rawMax = allHigh.maxOrNull() ?: 1.0
                    val span = (rawMax - rawMin).let { if (it <= 1e-9) 1.0 else it }
                    val minY = rawMin - span * 0.08
                    val maxY = rawMax + span * 0.08
                    val yRange = (maxY - minY).coerceAtLeast(1e-9)

                    for (tick in 0..4) {
                        val frac = tick / 4f
                        val yVal = minY + yRange * frac
                        val py = plotBottom - frac * plotH
                        drawLine(color = borderCol.copy(alpha = 0.45f), start = Offset(plotLeft, py), end = Offset(plotRight, py), strokeWidth = 1f)
                        val lbl = textMeasurer.measure(formatAxisNum(yVal), TextStyle(fontSize = 9.sp, color = labelColor))
                        drawText(lbl, topLeft = Offset(plotLeft - lbl.size.width - 6f, py - lbl.size.height / 2f))
                    }

                    val catCount = spec.categories.size
                    val groupW = plotW / catCount
                    val sCount = spec.series.size
                    val innerW = groupW * 0.72f
                    val slotW = innerW / sCount.coerceAtLeast(1)

                    spec.categories.indices.forEach { cIdx ->
                        val gx = plotLeft + cIdx * groupW + groupW * 0.14f
                        spec.series.forEachIndexed { sIdx, ser ->
                            val v = ser.values.getOrElse(cIdx) { 0.0 }
                            val err = ser.errorValues.getOrElse(cIdx) { 0.0 }
                            val cx = gx + sIdx * slotW + slotW / 2f
                            val yMid = plotBottom - ((v - minY) / yRange).toFloat() * plotH
                            val yTop = (plotBottom - ((v + err - minY) / yRange).toFloat() * plotH).coerceIn(plotTop, plotBottom)
                            val yBot = (plotBottom - ((v - err - minY) / yRange).toFloat() * plotH).coerceIn(plotTop, plotBottom)
                            val col = ChartPalette[sIdx % ChartPalette.size]
                            val capW = min(10f, slotW * 0.32f).coerceAtLeast(4f)
                            drawLine(color = col, start = Offset(cx, yTop), end = Offset(cx, yBot), strokeWidth = 2.6f)
                            drawLine(color = col, start = Offset(cx - capW, yTop), end = Offset(cx + capW, yTop), strokeWidth = 2.6f)
                            drawLine(color = col, start = Offset(cx - capW, yBot), end = Offset(cx + capW, yBot), strokeWidth = 2.6f)
                            drawCircle(color = col, radius = 6f, center = Offset(cx, yMid))
                            drawCircle(color = Color.White, radius = 2.5f, center = Offset(cx, yMid))
                        }
                    }

                    val stepEvery = max(1, catCount / 6)
                    spec.categories.forEachIndexed { cIdx, cat ->
                        if (cIdx % stepEvery == 0) {
                            val cx = plotLeft + cIdx * groupW + groupW / 2f
                            val catTxt = cat.take(10)
                            val lbl = textMeasurer.measure(
                                catTxt,
                                TextStyle(
                                    fontSize = 9.sp,
                                    color = labelColor,
                                    fontFamily = if (containsPersianOrArabic(catTxt)) VazirmatnFamily else null
                                )
                            )
                            drawText(lbl, topLeft = Offset((cx - lbl.size.width / 2f).coerceIn(plotLeft, plotRight - lbl.size.width), plotBottom + 6f))
                        }
                    }
                    if (spec.xAxisLabel.isNotBlank()) {
                        val xTxt = spec.xAxisLabel.take(40)
                        val xTitle = textMeasurer.measure(
                            xTxt,
                            TextStyle(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = titleColor,
                                fontFamily = if (containsPersianOrArabic(xTxt)) VazirmatnFamily else null
                            )
                        )
                        drawText(xTitle, topLeft = Offset(plotLeft + plotW / 2f - xTitle.size.width / 2f, size.height - xTitle.size.height - 2f))
                    }
                    return@Canvas
                }

                // Bar / Stacked / Line / Area / Histogram / Scree Plot / Kaplan-Meier
                if (spec.categories.isEmpty() || spec.series.isEmpty()) return@Canvas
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

                for (tick in 0..4) {
                    val frac = tick / 4f
                    val yVal = maxY * frac
                    val py = plotBottom - frac * plotH
                    drawLine(color = borderCol.copy(alpha = 0.45f), start = Offset(plotLeft, py), end = Offset(plotRight, py), strokeWidth = 1f)
                    val lbl = textMeasurer.measure(formatAxisNum(yVal), TextStyle(fontSize = 9.sp, color = labelColor))
                    drawText(lbl, topLeft = Offset(plotLeft - lbl.size.width - 6f, py - lbl.size.height / 2f))
                }

                val catCount = spec.categories.size
                val groupW = plotW / catCount

                when (spec.chartType) {
                    ChartType.KAPLAN_MEIER -> {
                        spec.series.forEachIndexed { sIdx, ser ->
                            val col = ChartPalette[sIdx % ChartPalette.size]
                            val pts = ser.values.mapIndexed { cIdx, v ->
                                Offset(
                                    plotLeft + cIdx * groupW + groupW / 2f,
                                    plotBottom - (v / maxY).toFloat() * plotH
                                )
                            }
                            for (i in 0 until pts.lastIndex) {
                                // Step horizontal then vertical drop
                                val p1 = pts[i]
                                val p2 = pts[i + 1]
                                drawLine(color = col, start = p1, end = Offset(p2.x, p1.y), strokeWidth = 3f)
                                drawLine(color = col, start = Offset(p2.x, p1.y), end = p2, strokeWidth = 3f)
                            }
                        }
                    }
                    ChartType.LINE, ChartType.AREA, ChartType.SCREE_PLOT -> {
                        if (spec.chartType == ChartType.SCREE_PLOT && maxY >= 1.0) {
                            val cutY = plotBottom - (1.0 / maxY).toFloat() * plotH
                            drawLine(
                                color = Color(0xFFDC2626),
                                start = Offset(plotLeft, cutY),
                                end = Offset(plotRight, cutY),
                                strokeWidth = 2f,
                                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            )
                        }
                        spec.series.forEachIndexed { sIdx, ser ->
                            val col = ChartPalette[sIdx % ChartPalette.size]
                            val points = ser.values.mapIndexed { cIdx, v ->
                                Offset(
                                    plotLeft + cIdx * groupW + groupW / 2f,
                                    plotBottom - (v / maxY).toFloat() * plotH
                                )
                            }
                            if (spec.chartType == ChartType.AREA && points.size >= 2) {
                                reusableAreaPath.reset()
                                reusableAreaPath.moveTo(points.first().x, plotBottom)
                                points.forEach { reusableAreaPath.lineTo(it.x, it.y) }
                                reusableAreaPath.lineTo(points.last().x, plotBottom)
                                reusableAreaPath.close()
                                drawPath(reusableAreaPath, color = col.copy(alpha = 0.28f))
                            }
                            for (i in 0 until points.lastIndex) {
                                drawLine(color = col, start = points[i], end = points[i + 1], strokeWidth = 3.5f)
                            }
                            points.forEach { pt ->
                                drawCircle(color = col, radius = 5.5f, center = pt)
                                drawCircle(color = Color.White, radius = 2.5f, center = pt)
                            }
                        }
                    }
                    ChartType.STACKED_BAR -> {
                        spec.categories.indices.forEach { cIdx ->
                            val bx = plotLeft + cIdx * groupW + groupW * 0.18f
                            val bw = (groupW * 0.64f).coerceAtLeast(6f)
                            var curBottom = plotBottom
                            spec.series.forEachIndexed { sIdx, ser ->
                                val v = ser.values.getOrElse(cIdx) { 0.0 }
                                val bh = (v / maxY).toFloat() * plotH
                                drawRect(
                                    color = ChartPalette[sIdx % ChartPalette.size],
                                    topLeft = Offset(bx, curBottom - bh),
                                    size = Size(bw, bh)
                                )
                                curBottom -= bh
                            }
                        }
                    }
                    else -> {
                        val sCount = spec.series.size
                        val isHist = spec.chartType == ChartType.HISTOGRAM
                        val gapRatio = if (isHist) 0.02f else 0.14f
                        val innerW = groupW * (1f - gapRatio * 2f)
                        val barW = (innerW / sCount).coerceAtLeast(4f)
                        spec.categories.indices.forEach { cIdx ->
                            val gx = plotLeft + cIdx * groupW + groupW * gapRatio
                            spec.series.forEachIndexed { sIdx, ser ->
                                val v = ser.values.getOrElse(cIdx) { 0.0 }
                                val bh = (v / maxY).toFloat() * plotH
                                val bx = gx + sIdx * barW
                                val barColor = if (isHist) Color(0xFFD4C98E) else ChartPalette[sIdx % ChartPalette.size]
                                drawRect(
                                    color = barColor,
                                    topLeft = Offset(bx, plotBottom - bh),
                                    size = Size((barW - if (isHist) 1f else 3f).coerceAtLeast(2f), bh)
                                )
                                drawRect(
                                    color = if (isHist) Color(0xFF475569) else Color.Black.copy(alpha = 0.18f),
                                    topLeft = Offset(bx, plotBottom - bh),
                                    size = Size((barW - if (isHist) 1f else 3f).coerceAtLeast(2f), bh),
                                    style = Stroke(width = 1f)
                                )

                                val err = ser.errorValues.getOrElse(cIdx) { 0.0 }
                                if (err > 0.0) {
                                    val cx = bx + barW / 2f
                                    val yTop = (plotBottom - ((v + err) / maxY).toFloat() * plotH).coerceAtLeast(plotTop)
                                    val yBot = (plotBottom - ((v - err).coerceAtLeast(0.0) / maxY).toFloat() * plotH).coerceAtMost(plotBottom)
                                    drawLine(color = titleColor, start = Offset(cx, yTop), end = Offset(cx, yBot), strokeWidth = 2f)
                                    drawLine(color = titleColor, start = Offset(cx - 6f, yTop), end = Offset(cx + 6f, yTop), strokeWidth = 2f)
                                    drawLine(color = titleColor, start = Offset(cx - 6f, yBot), end = Offset(cx + 6f, yBot), strokeWidth = 2f)
                                }
                            }
                        }
                        if (isHist && spec.showNormalCurve && spec.normalStdDev != null && spec.normalStdDev > 0.0) {
                            val peakY = spec.series.first().values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
                            reusableNormalPath.reset()
                            val steps = 60
                            for (i in 0..steps) {
                                val frac = i.toFloat() / steps
                                val z = -3.0 + 6.0 * frac
                                val bell = exp(-0.5 * z * z)
                                val px = plotLeft + frac * plotW
                                val py = plotBottom - ((bell * peakY * 0.85) / maxY).toFloat() * plotH
                                if (i == 0) reusableNormalPath.moveTo(px, py) else reusableNormalPath.lineTo(px, py)
                            }
                            drawPath(reusableNormalPath, color = Color(0xFF0F172A), style = Stroke(width = 2.6f))
                        }
                    }
                }

                // Category labels on X-axis (thin out if dense)
                val stepEvery = max(1, catCount / 6)
                spec.categories.forEachIndexed { cIdx, cat ->
                    if (cIdx % stepEvery == 0) {
                        val cx = plotLeft + cIdx * groupW + groupW / 2f
                        val catTxt = cat.take(10)
                        val lbl = textMeasurer.measure(
                            catTxt,
                            TextStyle(
                                fontSize = 9.sp,
                                color = labelColor,
                                fontFamily = if (containsPersianOrArabic(catTxt)) VazirmatnFamily else null
                            )
                        )
                        drawText(lbl, topLeft = Offset((cx - lbl.size.width / 2f).coerceIn(plotLeft, plotRight - lbl.size.width), plotBottom + 6f))
                    }
                }

                // X-axis title
                if (spec.xAxisLabel.isNotBlank()) {
                    val xTxt = spec.xAxisLabel.take(40)
                    val xTitle = textMeasurer.measure(
                        xTxt,
                        TextStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = titleColor,
                            fontFamily = if (containsPersianOrArabic(xTxt)) VazirmatnFamily else null
                        )
                    )
                    drawText(xTitle, topLeft = Offset(plotLeft + plotW / 2f - xTitle.size.width / 2f, size.height - xTitle.size.height - 2f))
                }
            }
        }

        // Legend for clustered/stacked/pie or normal stats
        if (spec.chartType == ChartType.SCATTER && spec.sampleCount > sampledScatterPoints.size && sampledScatterPoints.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${s.sampledScatterNote} (${sampledScatterPoints.size} / ${spec.sampleCount})",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
        if (spec.chartType == ChartType.HISTOGRAM && spec.normalMean != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Mean = ${String.format(Locale.US, "%.2f", spec.normalMean)}  |  Std. Dev. = ${String.format(Locale.US, "%.2f", spec.normalStdDev ?: 0.0)}  |  N = ${spec.sampleCount}",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        } else if (spec.series.size > 1 || spec.chartType == ChartType.PIE) {
            Spacer(Modifier.height(8.dp))
            val legendItems = if (spec.chartType == ChartType.PIE) spec.categories else spec.series.map { it.seriesName }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                legendItems.forEachIndexed { idx, name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(ChartPalette[idx % ChartPalette.size], RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            name,
                            fontFamily = if (containsPersianOrArabic(name)) VazirmatnFamily else MaterialTheme.typography.labelMedium.fontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = labelColor
                        )
                    }
                }
            }
        }

        if (spec.footnote.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(spec.footnote, style = MaterialTheme.typography.bodySmall, color = labelColor)
        }
    }
}

@Composable
private fun MediationPathDiagramView(
    data: com.example.model.MediationDiagramData,
    titleColor: Color,
    labelColor: Color,
    borderColor: Color
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Mediator Top Box
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .border(1.5.dp, secondary, RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Mediator (M): ${data.mLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Text(
                text = "a = ${data.pathA}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = primary
            )
            Text(
                text = "b = ${data.pathB}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = tertiary
            )
        }

        // Bottom X ---> Y row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(1.5.dp, primary, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "X: ${data.xLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    textAlign = TextAlign.Center
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Direct c' = ${data.pathCPrime}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Text(
                    text = "────────▶",
                    style = MaterialTheme.typography.labelMedium,
                    color = primary
                )
                Text(
                    text = "Total c = ${data.pathC}",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .border(1.5.dp, tertiary, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Y: ${data.yLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    textAlign = TextAlign.Center
                )
            }
        }

        Text(
            text = "Indirect Effect (a × b) = ${data.indirectEffect}   |   Sobel Z = ${data.sobelZ}   |   p = ${data.sobelP}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = primary,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatAxisNum(v: Double): String {
    return if (kotlin.math.abs(v) >= 100 || v % 1.0 == 0.0) {
        String.format(Locale.US, "%.0f", v)
    } else {
        String.format(Locale.US, "%.1f", v)
    }
}
