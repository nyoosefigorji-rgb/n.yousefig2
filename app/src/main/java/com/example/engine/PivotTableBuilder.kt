package com.example.engine

import com.example.model.OutputNode
import com.example.model.PivotRecord
import java.util.Locale

data class RenderedPivotGrid(
    val layerOptions: Map<String, List<String>>,
    val colHeaders: List<String>,
    val rows: List<RenderedPivotRow>,
    val rowDimCount: Int
)

data class RenderedPivotRow(
    val rowKey: String,
    val rowDimLabels: List<String>,
    val cellValues: List<String>,
    val isTotal: Boolean
)

private data class PivotCacheKey(
    val nodeId: String,
    val recordsIdentity: Int,
    val recordsCount: Int,
    val rowDims: List<String>,
    val colDims: List<String>,
    val layerDims: List<String>,
    val selectedLayers: Map<String, String>,
    val metricCols: List<String>,
    val hiddenRows: Set<String>,
    val hiddenCols: Set<String>,
    val metricDecimals: Map<String, Int>
)

object PivotTableBuilder {

    private const val MAX_CACHE_ENTRIES = 24
    private val cacheLock = Any()
    private var totalCachedBytes: Long = 0L

    private class CachedPivotGrid(
        val grid: RenderedPivotGrid,
        val bytes: Long
    )

    private val gridCache = LinkedHashMap<PivotCacheKey, CachedPivotGrid>(32, 0.75f, true)

    private fun estimateGridBytes(grid: RenderedPivotGrid): Long {
        var bytes = 96L
        for (h in grid.colHeaders) bytes += 40L + h.length * 2L
        for (r in grid.rows) {
            bytes += 64L
            for (lbl in r.rowDimLabels) bytes += 32L + lbl.length * 2L
            for (v in r.cellValues) bytes += 32L + v.length * 2L
        }
        return bytes
    }

    fun cachedBytes(): Long = synchronized(cacheLock) { totalCachedBytes }

    fun clearCache() {
        synchronized(cacheLock) {
            gridCache.clear()
            totalCachedBytes = 0L
        }
    }

    fun buildGrid(node: OutputNode.PivotTableNode): RenderedPivotGrid {
        val cacheKey = PivotCacheKey(
            nodeId = node.id,
            recordsIdentity = System.identityHashCode(node.records),
            recordsCount = node.records.size,
            rowDims = node.rowDimensions,
            colDims = node.colDimensions,
            layerDims = node.layerDimensions,
            selectedLayers = node.selectedLayerValues,
            metricCols = node.metricColumns,
            hiddenRows = node.hiddenRowKeys,
            hiddenCols = node.hiddenMetricCols,
            metricDecimals = node.metricDecimals
        )
        synchronized(cacheLock) {
            gridCache[cacheKey]?.grid
        }?.let { return it }

        // 1. Collect layer dropdown options
        val layerOptions = node.layerDimensions.associateWith { dim ->
            node.records.mapNotNull { it.dimensions[dim] }.distinct()
        }
        val activeLayerSelection = node.layerDimensions.associateWith { dim ->
            node.selectedLayerValues[dim] ?: layerOptions[dim]?.firstOrNull().orEmpty()
        }

        // 2. Filter records by active layer
        val layerFiltered = node.records.filter { rec ->
            activeLayerSelection.all { (dim, wanted) ->
                wanted.isEmpty() || rec.dimensions[dim] == wanted
            }
        }

        // 3. Filter metric columns that aren't hidden
        val visibleMetrics = node.metricColumns.filterNot { it in node.hiddenMetricCols }
        if (visibleMetrics.isEmpty()) {
            return RenderedPivotGrid(layerOptions, emptyList(), emptyList(), node.rowDimensions.size)
        }

        // 4. Determine distinct column tuple keys
        val colTuples: List<List<String>> = if (node.colDimensions.isEmpty()) {
            listOf(emptyList())
        } else {
            layerFiltered.map { rec -> node.colDimensions.map { dim -> rec.dimensions[dim].orEmpty() } }.distinct()
        }

        val colHeaders = mutableListOf<String>()
        val colLookupPairs = mutableListOf<Pair<List<String>, String>>()
        colTuples.forEach { tuple ->
            visibleMetrics.forEach { metric ->
                val header = when {
                    tuple.isEmpty() -> metric
                    visibleMetrics.size == 1 -> tuple.joinToString(" / ")
                    else -> "${tuple.joinToString(" / ")}\n$metric"
                }
                if (header !in node.hiddenMetricCols) {
                    colHeaders.add(header)
                    colLookupPairs.add(tuple to metric)
                }
            }
        }

        // 5. Group rows by rowDimensions
        val rowGroups = linkedMapOf<List<String>, MutableList<PivotRecord>>()
        layerFiltered.forEach { rec ->
            val rTuple = node.rowDimensions.map { dim -> rec.dimensions[dim].orEmpty() }
            rowGroups.getOrPut(rTuple) { ArrayList(4) }.add(rec)
        }

        val renderedRows = ArrayList<RenderedPivotRow>(rowGroups.size)
        val colDims = node.colDimensions
        rowGroups.forEach { (rTuple, grpRecords) ->
            val rowKey = rTuple.joinToString(" | ")
            if (rowKey in node.hiddenRowKeys) return@forEach

            val isTotal = grpRecords.any { it.isTotalRow }
            val byColTuple = if (colDims.isEmpty()) {
                null
            } else {
                HashMap<List<String>, PivotRecord>(grpRecords.size * 2).apply {
                    for (rec in grpRecords) {
                        val key = colDims.map { dim -> rec.dimensions[dim].orEmpty() }
                        putIfAbsent(key, rec)
                    }
                }
            }
            val firstRecord = grpRecords.firstOrNull()

            val cellValues = ArrayList<String>(colLookupPairs.size)
            for ((cTuple, metric) in colLookupPairs) {
                val match = if (byColTuple == null) firstRecord else byColTuple[cTuple]
                val raw = match?.metrics?.get(metric).orEmpty()
                val decOverride = node.metricDecimals[metric]
                val cellText = if (decOverride != null && raw.isNotEmpty()) {
                    val num = com.example.model.toLocalizedDoubleOrNull(raw)
                    if (num != null) com.example.model.formatCleanDecimal(num, decOverride) else raw
                } else raw
                cellValues.add(cellText)
            }
            renderedRows.add(
                RenderedPivotRow(
                    rowKey = rowKey,
                    rowDimLabels = if (rTuple.isEmpty()) listOf("Result") else rTuple,
                    cellValues = cellValues,
                    isTotal = isTotal
                )
            )
        }

        val result = RenderedPivotGrid(
            layerOptions = layerOptions,
            colHeaders = colHeaders,
            rows = renderedRows,
            rowDimCount = node.rowDimensions.size.coerceAtLeast(1)
        )
        val estBytes = estimateGridBytes(result)
        val byteBudget = MemoryResourceGuard.pivotCacheBudgetBytes()
        if (estBytes <= byteBudget) {
            synchronized(cacheLock) {
                val existing = gridCache.remove(cacheKey)
                if (existing != null) {
                    totalCachedBytes = (totalCachedBytes - existing.bytes).coerceAtLeast(0L)
                }
                gridCache[cacheKey] = CachedPivotGrid(result, estBytes)
                totalCachedBytes += estBytes
                val it = gridCache.entries.iterator()
                while ((gridCache.size > MAX_CACHE_ENTRIES || totalCachedBytes > byteBudget) && it.hasNext()) {
                    val eldest = it.next()
                    totalCachedBytes = (totalCachedBytes - eldest.value.bytes).coerceAtLeast(0L)
                    it.remove()
                }
            }
        }
        return result
    }

    fun formatAsPlainText(node: OutputNode.PivotTableNode): String {
        val grid = buildGrid(node)
        val sb = StringBuilder()
        sb.appendLine(node.title)
        if (node.subtitle.isNotBlank()) sb.appendLine(node.subtitle)
        val rowHeaders = if (node.rowDimensions.isEmpty()) listOf("") else node.rowDimensions
        sb.appendLine((rowHeaders + grid.colHeaders).joinToString("\t"))
        grid.rows.forEach { row ->
            sb.appendLine((row.rowDimLabels + row.cellValues).joinToString("\t") { it.replace("\n", " ") })
        }
        if (node.footnote.isNotBlank()) sb.appendLine(node.footnote)
        return sb.toString()
    }
}
