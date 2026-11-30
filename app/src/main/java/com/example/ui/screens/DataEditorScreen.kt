package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import com.example.engine.MemoryResourceGuard
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalAppStrings
import com.example.model.CellAlignment
import com.example.model.DataEditorTab
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.ui.components.MeasurementIcon
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic
import com.example.viewmodel.ActiveDialog
import com.example.viewmodel.DataEditorUiState
import kotlin.math.roundToInt

@Composable
fun DataEditorScreen(
    state: DataEditorUiState,
    onSwitchTab: (DataEditorTab) -> Unit,
    onSelectCell: (Int, Int) -> Unit,
    onUpdateCell: (Int, String, String) -> Unit,
    onAddCase: () -> Unit,
    onAddVariable: (VariableDef) -> Unit,
    onUpdateVariable: (Int, (VariableDef) -> VariableDef) -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit
) {
    val s = LocalAppStrings.current
    val dataset = state.dataset

    var editingDataCell by remember { mutableStateOf<Pair<Int, VariableDef>?>(null) }
    var headerInfoVar by remember { mutableStateOf<VariableDef?>(null) }
    var showAddVarDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.editSelectedCellNonce) {
        if (state.editSelectedCellNonce > 0L && state.dataEditorTab == DataEditorTab.DATA_VIEW) {
            val safeRow = state.selectedRow.coerceIn(0, (dataset.cases.size - 1).coerceAtLeast(0))
            val v = dataset.variables.getOrNull(state.selectedCol) ?: dataset.variables.firstOrNull()
            if (v != null && dataset.cases.isNotEmpty()) {
                editingDataCell = safeRow to v
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FormulaBarSection(
            dataset = dataset,
            dataEditorTab = state.dataEditorTab,
            selectedRow = state.selectedRow,
            selectedCol = state.selectedCol,
            onOpenCellEdit = { rowIdx, varDef -> editingDataCell = rowIdx to varDef },
            onAddCase = onAddCase,
            onOpenAddVar = { showAddVarDialog = true }
        )

        headerInfoVar?.let { hv ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${hv.name}: ${hv.label.ifBlank { "No label" }}  •  ${hv.type.displayName} (${hv.measure.displayName})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium
                )
                TextButton(onClick = { headerInfoVar = null; onOpenDialog(ActiveDialog.VariableInfo(hv.name)) }) {
                    Text("Info")
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Main Spreadsheet Area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (state.dataEditorTab == DataEditorTab.DATA_VIEW) {
                DataViewGrid(
                    dataset = dataset,
                    selectedRow = state.selectedRow,
                    selectedCol = state.selectedCol,
                    focusNonce = state.gridScrollNonce,
                    showValueLabels = state.showValueLabels,
                    showGridLines = state.showGridLines,
                    onHeaderTap = { colIdx, v ->
                        onSelectCell(state.selectedRow, colIdx)
                        headerInfoVar = v
                    },
                    onCellTap = { rowIdx, colIdx, v ->
                        onSelectCell(rowIdx, colIdx)
                        editingDataCell = rowIdx to v
                    }
                )
            } else {
                VariableViewGrid(
                    dataset = dataset,
                    selectedRow = state.selectedRow,
                    focusNonce = state.gridScrollNonce,
                    showGridLines = state.showGridLines,
                    onSelectRow = { rowIdx -> onSelectCell(rowIdx, 0) },
                    onUpdateVariable = onUpdateVariable,
                    onOpenDialog = onOpenDialog
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SheetTabChip(
                    label = s.tabDataView,
                    selected = state.dataEditorTab == DataEditorTab.DATA_VIEW,
                    tag = "tab_data_view",
                    onClick = { onSwitchTab(DataEditorTab.DATA_VIEW) }
                )
                SheetTabChip(
                    label = s.tabVariableView,
                    selected = state.dataEditorTab == DataEditorTab.VARIABLE_VIEW,
                    tag = "tab_variable_view",
                    onClick = { onSwitchTab(DataEditorTab.VARIABLE_VIEW) }
                )
            }
            Text(
                text = "${dataset.selectedCount()}/${dataset.cases.size} cases  •  ${dataset.variables.size} vars",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    editingDataCell?.let { (rowIdx, varDef) ->
        val currentRaw = dataset.cases.getOrNull(rowIdx)?.get(varDef.name).orEmpty()
        var textVal by remember(rowIdx, varDef.name) { mutableStateOf(currentRaw) }
        AlertDialog(
            onDismissRequest = { editingDataCell = null },
            title = {
                Text("Edit Case #${rowIdx + 1} — ${varDef.name}", style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (varDef.label.isNotBlank()) {
                        Text(varDef.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedTextField(
                        value = textVal,
                        onValueChange = { textVal = it },
                        label = { Text("Value (${varDef.type.displayName})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (varDef.valueLabels.isNotEmpty()) {
                        Text("Defined Value Labels (tap to assign):", style = MaterialTheme.typography.labelMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            varDef.valueLabels.entries.take(6).forEach { (k, lbl) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (textVal == k) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable { textVal = k }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(k, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    Text(lbl, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateCell(rowIdx, varDef.name, textVal)
                    editingDataCell = null
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { editingDataCell = null }) { Text("Cancel") }
            }
        )
    }

    if (showAddVarDialog) {
        var varName by remember { mutableStateOf("var${dataset.variables.size + 1}") }
        var varLabel by remember { mutableStateOf("") }
        var varType by remember { mutableStateOf(VariableType.NUMERIC) }
        var varMeasure by remember { mutableStateOf(MeasurementLevel.SCALE) }

        AlertDialog(
            onDismissRequest = { showAddVarDialog = false },
            title = { Text("New Variable", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = varName,
                        onValueChange = { varName = it },
                        label = { Text("Name (no spaces)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = varLabel,
                        onValueChange = { varLabel = it },
                        label = { Text("Variable Label (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(VariableType.NUMERIC, VariableType.STRING, VariableType.DOLLAR, VariableType.DATE).forEach { t ->
                            OutlinedButton(
                                onClick = {
                                    varType = t
                                    if (t == VariableType.STRING) varMeasure = MeasurementLevel.NOMINAL
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)
                            ) {
                                Text(
                                    t.displayName.take(7),
                                    fontSize = 11.sp,
                                    fontWeight = if (varType == t) FontWeight.Bold else FontWeight.Normal,
                                    color = if (varType == t) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onAddVariable(
                        VariableDef(
                            name = varName.trim(),
                            type = varType,
                            width = varType.defaultWidth,
                            decimals = if (varType == VariableType.STRING || varType == VariableType.DATE) 0 else 2,
                            label = varLabel.trim(),
                            measure = varMeasure
                        )
                    )
                    showAddVarDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showAddVarDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private fun Modifier.gridCellBorder(
    borderColor: Color,
    isSelected: Boolean = false,
    selectedColor: Color = Color.Transparent
): Modifier = this.drawBehind {
    val lineStroke = 0.5.dp.toPx()
    if (borderColor != Color.Transparent) {
        drawLine(
            color = borderColor,
            start = Offset(0f, size.height - lineStroke / 2f),
            end = Offset(size.width, size.height - lineStroke / 2f),
            strokeWidth = lineStroke
        )
        drawLine(
            color = borderColor,
            start = Offset(size.width - lineStroke / 2f, 0f),
            end = Offset(size.width - lineStroke / 2f, size.height),
            strokeWidth = lineStroke
        )
    }
    if (isSelected) {
        drawRect(
            color = selectedColor,
            style = Stroke(width = 1.5.dp.toPx())
        )
    }
}

private class CellDisplayEntry(
    val display: String,
    val isRtlText: Boolean
)

private class BoundedCellDisplayCache(private val maxEntries: Int = 4096) {
    private val map = object : LinkedHashMap<Long, CellDisplayEntry>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CellDisplayEntry>?): Boolean =
            size > maxEntries
    }

    fun getOrCompute(
        rowIdx: Int,
        colIdx: Int,
        v: VariableDef,
        raw: String?,
        showValueLabels: Boolean
    ): CellDisplayEntry {
        val key = (rowIdx.toLong() shl 24) xor (colIdx.toLong() and 0xFFFFFFL)
        synchronized(map) {
            map[key]?.let { return it }
        }
        val display = v.formatValue(raw, showValueLabels)
        val entry = CellDisplayEntry(display, containsPersianOrArabic(display))
        synchronized(map) {
            map[key] = entry
        }
        return entry
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }
}

@Composable
private fun FormulaBarSection(
    dataset: Dataset,
    dataEditorTab: DataEditorTab,
    selectedRow: Int,
    selectedCol: Int,
    onOpenCellEdit: (Int, VariableDef) -> Unit,
    onAddCase: () -> Unit,
    onOpenAddVar: () -> Unit
) {
    val s = LocalAppStrings.current
    val activeVar = dataset.variables.getOrNull(selectedCol)
    val activeRawVal = dataset.cases.getOrNull(selectedRow)?.get(activeVar?.name).orEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
        ) {
            Text(
                text = "${selectedRow + 1} : ${activeVar?.name ?: "-"}",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = if (s.isPersian || containsPersianOrArabic(activeVar?.name.orEmpty())) VazirmatnFamily else JetBrainsMonoFamily,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .weight(1f)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                .clickable(enabled = activeVar != null && dataEditorTab == DataEditorTab.DATA_VIEW) {
                    if (activeVar != null) onOpenCellEdit(selectedRow, activeVar)
                }
        ) {
            val formattedHint = remember(activeVar, activeRawVal) {
                if (activeVar != null && activeVar.valueLabels.isNotEmpty()) {
                    val lbl = activeVar.formatValue(activeRawVal, true)
                    if (lbl != activeRawVal && activeRawVal.isNotEmpty()) "$activeRawVal ($lbl)" else activeRawVal
                } else activeRawVal
            }
            Text(
                text = formattedHint.ifEmpty { if (s.isPersian) "(خالی)" else "(empty)" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (s.isPersian || containsPersianOrArabic(formattedHint)) VazirmatnFamily else JetBrainsMonoFamily,
                color = if (activeRawVal.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        if (dataEditorTab == DataEditorTab.DATA_VIEW) {
            OutlinedButton(
                onClick = onAddCase,
                modifier = Modifier.height(32.dp).testTag("add_case_button"),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.addCase, style = MaterialTheme.typography.labelMedium)
            }
        } else {
            OutlinedButton(
                onClick = onOpenAddVar,
                modifier = Modifier.height(32.dp).testTag("add_variable_button"),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.addVariable, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun DataViewGrid(
    dataset: Dataset,
    selectedRow: Int,
    selectedCol: Int,
    focusNonce: Long,
    showValueLabels: Boolean,
    showGridLines: Boolean,
    onHeaderTap: (Int, VariableDef) -> Unit,
    onCellTap: (Int, Int, VariableDef) -> Unit
) {
    val hScroll = rememberScrollState()
    val vListState = rememberLazyListState()
    val headerBorderColor = MaterialTheme.colorScheme.outline
    val borderColor = if (showGridLines) headerBorderColor else Color.Transparent
    val rowNumW = 48.dp
    val colW = 104.dp
    val rowH = 34.dp
    val varCount = dataset.variables.size
    val density = LocalDensity.current
    val cellDisplayCache = remember { BoundedCellDisplayCache(4096) }

    LaunchedEffect(dataset, showValueLabels) {
        cellDisplayCache.clear()
    }
    DisposableEffect(Unit) {
        MemoryResourceGuard.registerCacheTrimmer("data_grid_cell_cache") { cellDisplayCache.clear() }
        onDispose {
            MemoryResourceGuard.unregisterCacheTrimmer("data_grid_cell_cache")
            cellDisplayCache.clear()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportColsPx = with(density) { (maxWidth - rowNumW).coerceAtLeast(0.dp).toPx() }
        val colWPx = with(density) { colW.toPx() }.coerceAtLeast(1f)

        val visibleColRange by remember(varCount, viewportColsPx, colWPx) {
            derivedStateOf {
                if (varCount <= 0) {
                    IntRange.EMPTY
                } else {
                    val startX = hScroll.value.toFloat()
                    val endX = startX + viewportColsPx
                    val first = ((startX / colWPx).toInt() - 1).coerceIn(0, varCount - 1)
                    val last = ((endX / colWPx).toInt() + 1).coerceIn(first, varCount - 1)
                    first..last
                }
            }
        }
        val leadingSpacerW = if (visibleColRange.isEmpty()) 0.dp else colW * visibleColRange.first
        val trailingSpacerW = if (visibleColRange.isEmpty()) 0.dp else colW * (varCount - 1 - visibleColRange.last).coerceAtLeast(0)

        LaunchedEffect(focusNonce) {
            if (focusNonce > 0L) {
                if (dataset.cases.isNotEmpty()) {
                    vListState.scrollToItem(selectedRow.coerceIn(0, dataset.cases.lastIndex))
                }
                if (varCount > 0) {
                    val targetX = ((selectedCol.coerceIn(0, varCount - 1) * colWPx) - viewportColsPx * 0.25f)
                        .coerceAtLeast(0f)
                        .roundToInt()
                    hScroll.scrollTo(targetX)
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .width(rowNumW)
                        .height(38.dp)
                        .gridCellBorder(headerBorderColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text("#", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                Row(modifier = Modifier.horizontalScroll(hScroll)) {
                    if (leadingSpacerW > 0.dp) Spacer(Modifier.width(leadingSpacerW))
                    for (colIdx in visibleColRange) {
                        val v = dataset.variables[colIdx]
                        Row(
                            modifier = Modifier
                                .width(colW)
                                .height(38.dp)
                                .background(if (colIdx == selectedCol) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant)
                                .gridCellBorder(headerBorderColor)
                                .clickable { onHeaderTap(colIdx, v) }
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            MeasurementIcon(measure = v.measure, type = v.type, size = 15.dp)
                            Text(
                                text = v.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = if (containsPersianOrArabic(v.name)) VazirmatnFamily else MaterialTheme.typography.labelMedium.fontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (trailingSpacerW > 0.dp) Spacer(Modifier.width(trailingSpacerW))
                }
            }

            // Data Rows
            LazyColumn(state = vListState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(dataset.cases, key = { idx, _ -> idx }) { rowIdx, row ->
                    val isSelectedCase = dataset.activeFilterFlags.getOrElse(rowIdx) { true }
                    val isRowSelected = rowIdx == selectedRow
                    DataGridRow(
                        rowIdx = rowIdx,
                        row = row,
                        variables = dataset.variables,
                        isSelectedCase = isSelectedCase,
                        selectedColInRow = if (isRowSelected) selectedCol else -1,
                        visibleColRange = visibleColRange,
                        leadingSpacerW = leadingSpacerW,
                        trailingSpacerW = trailingSpacerW,
                        showValueLabels = showValueLabels,
                        rowNumW = rowNumW,
                        colW = colW,
                        rowH = rowH,
                        headerBorderColor = headerBorderColor,
                        cellBorderColor = borderColor,
                        hScroll = hScroll,
                        cellDisplayCache = cellDisplayCache,
                        onCellTap = onCellTap
                    )
                }
            }
        }
    }
}

@Composable
private fun DataGridRow(
    rowIdx: Int,
    row: Map<String, String>,
    variables: List<VariableDef>,
    isSelectedCase: Boolean,
    selectedColInRow: Int,
    visibleColRange: IntRange,
    leadingSpacerW: Dp,
    trailingSpacerW: Dp,
    showValueLabels: Boolean,
    rowNumW: Dp,
    colW: Dp,
    rowH: Dp,
    headerBorderColor: Color,
    cellBorderColor: Color,
    hScroll: ScrollState,
    cellDisplayCache: BoundedCellDisplayCache,
    onCellTap: (Int, Int, VariableDef) -> Unit
) {
    val primaryCol = MaterialTheme.colorScheme.primary
    val primaryContainerBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    val excludedBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val surfaceBg = MaterialTheme.colorScheme.surface
    val dotTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val normalTextColor = MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowH)
    ) {
        Box(
            modifier = Modifier
                .width(rowNumW)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .gridCellBorder(headerBorderColor),
            contentAlignment = Alignment.Center
        ) {
            if (!isSelectedCase) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = Color(0xFFDC2626),
                        start = Offset(4f, size.height - 4f),
                        end = Offset(size.width - 4f, 4f),
                        strokeWidth = 2.2f
                    )
                }
            }
            Text(
                text = "${rowIdx + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelectedCase) normalTextColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }

        Row(modifier = Modifier.horizontalScroll(hScroll)) {
            if (leadingSpacerW > 0.dp) Spacer(Modifier.width(leadingSpacerW))
            for (colIdx in visibleColRange) {
                val v = variables[colIdx]
                val raw = row[v.name]
                val cached = cellDisplayCache.getOrCompute(rowIdx, colIdx, v, raw, showValueLabels)
                val display = cached.display
                val isSelectedCell = colIdx == selectedColInRow
                val bg = when {
                    isSelectedCell -> primaryContainerBg
                    !isSelectedCase -> excludedBg
                    else -> surfaceBg
                }
                val cellFont = when {
                    cached.isRtlText -> VazirmatnFamily
                    !showValueLabels && v.type.isNumericLike -> JetBrainsMonoFamily
                    else -> MaterialTheme.typography.bodySmall.fontFamily
                }
                Box(
                    modifier = Modifier
                        .width(colW)
                        .fillMaxHeight()
                        .background(bg)
                        .gridCellBorder(cellBorderColor, isSelectedCell, primaryCol)
                        .clickable { onCellTap(rowIdx, colIdx, v) }
                        .padding(horizontal = 6.dp),
                    contentAlignment = when {
                        cached.isRtlText -> Alignment.CenterStart
                        v.align == CellAlignment.LEFT -> Alignment.CenterStart
                        v.align == CellAlignment.CENTER -> Alignment.Center
                        else -> if (showValueLabels && v.valueLabels.isNotEmpty()) Alignment.CenterStart else Alignment.CenterEnd
                    }
                ) {
                    Text(
                        text = display,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = cellFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (display == ".") dotTextColor else normalTextColor
                    )
                }
            }
            if (trailingSpacerW > 0.dp) Spacer(Modifier.width(trailingSpacerW))
        }
    }
}

@Composable
private fun VariableViewGrid(
    dataset: Dataset,
    selectedRow: Int,
    focusNonce: Long,
    showGridLines: Boolean,
    onSelectRow: (Int) -> Unit,
    onUpdateVariable: (Int, (VariableDef) -> VariableDef) -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit
) {
    val hScroll = rememberScrollState()
    val vListState = rememberLazyListState()

    LaunchedEffect(focusNonce) {
        if (focusNonce > 0L && dataset.variables.isNotEmpty()) {
            vListState.scrollToItem(selectedRow.coerceIn(0, dataset.variables.lastIndex))
        }
    }
    val headerBorderCol = MaterialTheme.colorScheme.outline
    val borderCol = if (showGridLines) headerBorderCol else Color.Transparent
    val rowH = 40.dp
    val cols = listOf(
        "Name" to 108.dp,
        "Type" to 112.dp,
        "Width" to 64.dp,
        "Decimals" to 76.dp,
        "Label" to 170.dp,
        "Values" to 130.dp,
        "Missing" to 108.dp,
        "Columns" to 72.dp,
        "Align" to 78.dp,
        "Measure" to 108.dp,
        "Role" to 88.dp
    )

    var inlineEditTarget by remember { mutableStateOf<Triple<Int, String, String>?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(36.dp)
                    .gridCellBorder(headerBorderCol),
                contentAlignment = Alignment.Center
            ) {
                Text("#", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                cols.forEach { (title, w) ->
                    Box(
                        modifier = Modifier
                            .width(w)
                            .height(36.dp)
                            .gridCellBorder(headerBorderCol),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        LazyColumn(state = vListState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(dataset.variables, key = { idx, v -> "${idx}_${v.name}" }) { idx, v ->
                val isSel = idx == selectedRow
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .background(if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface)
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .fillMaxHeight()
                            .background(if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .gridCellBorder(headerBorderCol, isSel, MaterialTheme.colorScheme.primary)
                            .clickable { onSelectRow(idx) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${idx + 1}", style = MaterialTheme.typography.labelSmall)
                    }

                    Row(modifier = Modifier.horizontalScroll(hScroll)) {
                        VarCell(cols[0].second, borderCol, onClick = { onSelectRow(idx); inlineEditTarget = Triple(idx, "Name", v.name) }) {
                            Text(
                                v.name,
                                fontFamily = if (containsPersianOrArabic(v.name)) VazirmatnFamily else JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        VarCell(cols[1].second, borderCol, onClick = { onSelectRow(idx); onOpenDialog(ActiveDialog.VariableTypeEditor(idx)) }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(v.type.displayName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.MoreHoriz, contentDescription = "Edit Type", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        VarCell(cols[2].second, borderCol, onClick = { onSelectRow(idx); inlineEditTarget = Triple(idx, "Width", v.width.toString()) }) {
                            Text("${v.width}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                        }
                        VarCell(cols[3].second, borderCol, onClick = { onSelectRow(idx); inlineEditTarget = Triple(idx, "Decimals", v.decimals.toString()) }) {
                            Text("${v.decimals}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                        }
                        VarCell(cols[4].second, borderCol, onClick = { onSelectRow(idx); inlineEditTarget = Triple(idx, "Label", v.label) }) {
                            Text(
                                v.label.ifBlank { "" },
                                fontFamily = if (containsPersianOrArabic(v.label)) VazirmatnFamily else MaterialTheme.typography.bodySmall.fontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        VarCell(cols[5].second, borderCol, onClick = { onSelectRow(idx); onOpenDialog(ActiveDialog.ValueLabelsEditor(idx)) }) {
                            val summary = if (v.valueLabels.isEmpty()) "None" else v.valueLabels.entries.take(2).joinToString { "${it.key}=${it.value}" }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.MoreHoriz, contentDescription = "Value Labels", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        VarCell(cols[6].second, borderCol, onClick = { onSelectRow(idx); onOpenDialog(ActiveDialog.MissingValuesEditor(idx)) }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(v.missing.summary(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.MoreHoriz, contentDescription = "Missing Values", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        VarCell(cols[7].second, borderCol, onClick = { onSelectRow(idx); inlineEditTarget = Triple(idx, "Columns", v.columns.toString()) }) {
                            Text("${v.columns}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                        }
                        VarCell(cols[8].second, borderCol, onClick = {
                            onSelectRow(idx)
                            val nextAlign = CellAlignment.entries[(v.align.ordinal + 1) % CellAlignment.entries.size]
                            onUpdateVariable(idx) { it.copy(align = nextAlign) }
                        }) {
                            Text(v.align.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                        VarCell(cols[9].second, borderCol, onClick = {
                            onSelectRow(idx)
                            val nextM = MeasurementLevel.entries[(v.measure.ordinal + 1) % MeasurementLevel.entries.size]
                            onUpdateVariable(idx) { it.copy(measure = nextM) }
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MeasurementIcon(measure = v.measure, type = v.type, size = 15.dp)
                                Text(v.measure.displayName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        VarCell(cols[10].second, borderCol, onClick = {
                            onSelectRow(idx)
                            val nextRole = com.example.model.VariableRole.entries[(v.role.ordinal + 1) % com.example.model.VariableRole.entries.size]
                            onUpdateVariable(idx) { it.copy(role = nextRole) }
                        }) {
                            Text(v.role.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    inlineEditTarget?.let { (varIdx, field, initial) ->
        var txt by remember(varIdx, field) { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { inlineEditTarget = null },
            title = { Text("Edit $field", style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = txt,
                    onValueChange = { txt = it },
                    label = { Text(field) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateVariable(varIdx) { v ->
                        when (field) {
                            "Name" -> v.copy(name = txt.trim().replace(" ", "_").ifBlank { v.name })
                            "Width" -> v.copy(width = com.example.model.toLocalizedIntOrNull(txt)?.coerceIn(1, 64) ?: v.width)
                            "Decimals" -> v.copy(decimals = com.example.model.toLocalizedIntOrNull(txt)?.coerceIn(0, 8) ?: v.decimals)
                            "Columns" -> v.copy(columns = com.example.model.toLocalizedIntOrNull(txt)?.coerceIn(1, 64) ?: v.columns)
                            "Label" -> v.copy(label = txt)
                            else -> v
                        }
                    }
                    inlineEditTarget = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { inlineEditTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun VarCell(
    width: Dp,
    borderColor: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .gridCellBorder(borderColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        content()
    }
}

@Composable
private fun SheetTabChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        tonalElevation = if (selected) 2.dp else 0.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)) else Modifier)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}
