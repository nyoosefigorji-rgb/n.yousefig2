package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.PivotTableBuilder
import com.example.model.CellAlignment
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.OutputNode
import com.example.model.PredefinedTableLooks
import com.example.model.TableLookStyle
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedIntOrNull
import com.example.ui.theme.JetBrainsMonoFamily
import kotlin.math.roundToInt

@Composable
fun VariableTypeDialog(
    variable: VariableDef,
    onDismiss: () -> Unit,
    onApply: (VariableDef) -> Unit
) {
    var selectedType by remember(variable) { mutableStateOf(variable.type) }
    var widthStr by remember(variable) { mutableStateOf(variable.width.toString()) }
    var decimalsStr by remember(variable) { mutableStateOf(variable.decimals.toString()) }
    var dateFmt by remember(variable) { mutableStateOf(variable.dateFormat) }
    var dollarFmt by remember(variable) { mutableStateOf(variable.dollarFormat) }

    SpssDialogShell(
        title = "Variable Type",
        subtitle = "Variable: ${variable.name}",
        onDismiss = onDismiss,
        onOk = {
            val w = (widthStr.toLocalizedIntOrNull() ?: selectedType.defaultWidth).coerceIn(1, 64)
            val d = if (selectedType == VariableType.STRING || selectedType == VariableType.DATE) 0
            else (decimalsStr.toLocalizedIntOrNull() ?: selectedType.defaultDecimals).coerceIn(0, 8)
            val align = if (selectedType == VariableType.STRING) CellAlignment.LEFT else variable.align
            val measure = if (selectedType == VariableType.STRING) MeasurementLevel.NOMINAL else variable.measure
            onApply(
                variable.copy(
                    type = selectedType,
                    width = w,
                    decimals = d,
                    align = align,
                    measure = measure,
                    dateFormat = dateFmt,
                    dollarFormat = dollarFmt
                )
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VariableType.entries.forEach { t ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            selectedType = t
                            widthStr = t.defaultWidth.toString()
                            decimalsStr = t.defaultDecimals.toString()
                        }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = selectedType == t, onClick = {
                        selectedType = t
                        widthStr = t.defaultWidth.toString()
                        decimalsStr = t.defaultDecimals.toString()
                    })
                    Text(t.displayName, style = MaterialTheme.typography.bodyMedium)
                }
            }

            HorizontalDivider()

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = widthStr,
                    onValueChange = { widthStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Width") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = decimalsStr,
                    onValueChange = { decimalsStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Decimal Places") },
                    enabled = selectedType != VariableType.STRING && selectedType != VariableType.DATE,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (selectedType == VariableType.DATE) {
                Text("Date Format:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                listOf("dd-MMM-yyyy", "MM/dd/yyyy", "yyyy-MM-dd", "dd.MM.yyyy").forEach { fmt ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { dateFmt = fmt },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = dateFmt == fmt, onClick = { dateFmt = fmt })
                        Text(fmt, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (selectedType == VariableType.DOLLAR) {
                Text("Currency Format:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                listOf("$#,##0", "$#,##0.00", "$###,###").forEach { fmt ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { dollarFmt = fmt },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = dollarFmt == fmt, onClick = { dollarFmt = fmt })
                        Text(fmt, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun ValueLabelsDialog(
    variable: VariableDef,
    onDismiss: () -> Unit,
    onApply: (Map<String, String>) -> Unit
) {
    val entries = remember(variable) {
        mutableStateMapOf<String, String>().apply { putAll(variable.valueLabels) }
    }
    var valInput by remember { mutableStateOf("") }
    var lblInput by remember { mutableStateOf("") }

    SpssDialogShell(
        title = "Value Labels",
        subtitle = "Variable: ${variable.name} (${variable.label.ifBlank { variable.type.displayName }})",
        onDismiss = onDismiss,
        onOk = { onApply(entries.toMap()) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = valInput,
                    onValueChange = { valInput = it },
                    label = { Text("Value") },
                    singleLine = true,
                    modifier = Modifier.weight(0.35f)
                )
                OutlinedTextField(
                    value = lblInput,
                    onValueChange = { lblInput = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.weight(0.65f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (valInput.isNotBlank() && lblInput.isNotBlank()) {
                            entries[valInput.trim()] = lblInput.trim()
                            valInput = ""
                            lblInput = ""
                        }
                    },
                    enabled = valInput.isNotBlank() && lblInput.isNotBlank(),
                    modifier = Modifier.testTag("value_label_add")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add / Change")
                }
                TextButton(onClick = { entries.clear() }) { Text("Remove All") }
            }

            HorizontalDivider()
            Text("Defined Value Labels:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            if (entries.isEmpty()) {
                Text("No value labels defined.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    entries.toList().forEach { (k, v) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable {
                                    valInput = k
                                    lblInput = v
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$k = \"$v\"",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { entries.remove(k) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete label", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MissingValuesDialog(
    variable: VariableDef,
    onDismiss: () -> Unit,
    onApply: (MissingSpec) -> Unit
) {
    val initMode = when (variable.missing) {
        is MissingSpec.None -> 0
        is MissingSpec.Discrete -> 1
        is MissingSpec.RangePlusDiscrete -> 2
    }
    var mode by remember(variable) { mutableIntStateOf(initMode) }
    val initDisc = (variable.missing as? MissingSpec.Discrete)?.values.orEmpty()
    var d1 by remember(variable) { mutableStateOf(initDisc.getOrElse(0) { "" }) }
    var d2 by remember(variable) { mutableStateOf(initDisc.getOrElse(1) { "" }) }
    var d3 by remember(variable) { mutableStateOf(initDisc.getOrElse(2) { "" }) }

    val initRange = variable.missing as? MissingSpec.RangePlusDiscrete
    var lowStr by remember(variable) { mutableStateOf(initRange?.low?.toString() ?: "") }
    var highStr by remember(variable) { mutableStateOf(initRange?.high?.toString() ?: "") }
    var rangeDisc by remember(variable) { mutableStateOf(initRange?.discrete ?: "") }

    SpssDialogShell(
        title = "Missing Values",
        subtitle = "Variable: ${variable.name} (${variable.type.displayName})",
        onDismiss = onDismiss,
        onOk = {
            val spec = when (mode) {
                1 -> MissingSpec.Discrete(listOf(d1, d2, d3).filter { it.isNotEmpty() })
                2 -> {
                    val l = lowStr.toLocalizedDoubleOrNull()
                    val h = highStr.toLocalizedDoubleOrNull()
                    if (l != null && h != null) {
                        MissingSpec.RangePlusDiscrete(minOf(l, h), maxOf(l, h), rangeDisc.takeIf { it.isNotBlank() })
                    } else MissingSpec.None
                }
                else -> MissingSpec.None
            }
            onApply(spec)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { mode = 0 }) {
                RadioButton(selected = mode == 0, onClick = { mode = 0 })
                Text("No missing values", style = MaterialTheme.typography.bodyMedium)
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { mode = 1 }) {
                RadioButton(selected = mode == 1, onClick = { mode = 1 })
                Text("Discrete missing values (up to 3)", style = MaterialTheme.typography.bodyMedium)
            }
            if (mode == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(d1, { d1 = it }, label = { Text("Val 1") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(d2, { d2 = it }, label = { Text("Val 2") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(d3, { d3 = it }, label = { Text("Val 3") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                if (variable.type == VariableType.STRING) {
                    Text(
                        "Note: String missing values are case-sensitive (up to 8 characters).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (variable.type != VariableType.STRING) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { mode = 2 }) {
                    RadioButton(selected = mode == 2, onClick = { mode = 2 })
                    Text("Range plus one optional discrete missing value", style = MaterialTheme.typography.bodyMedium)
                }
                if (mode == 2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(lowStr, { lowStr = it }, label = { Text("Low") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(highStr, { highStr = it }, label = { Text("High") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(rangeDisc, { rangeDisc = it }, label = { Text("Discrete value (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun PivotingTraysDialog(
    node: OutputNode.PivotTableNode,
    onDismiss: () -> Unit,
    onApply: (rowDims: List<String>, colDims: List<String>, layerDims: List<String>) -> Unit
) {
    val rows = remember(node) { mutableStateListOf<String>().apply { addAll(node.rowDimensions) } }
    val cols = remember(node) { mutableStateListOf<String>().apply { addAll(node.colDimensions) } }
    val layers = remember(node) { mutableStateListOf<String>().apply { addAll(node.layerDimensions) } }

    fun moveDim(dim: String, target: String) {
        rows.remove(dim)
        cols.remove(dim)
        layers.remove(dim)
        when (target) {
            "ROW" -> rows.add(dim)
            "COL" -> cols.add(dim)
            "LAYER" -> layers.add(dim)
        }
    }

    SpssDialogShell(
        title = "Pivoting Trays",
        subtitle = "Rearrange row, column, and layer dimensions",
        onDismiss = onDismiss,
        onOk = { onApply(rows.toList(), cols.toList(), layers.toList()) },
        onReset = {
            rows.clear(); rows.addAll(node.rowDimensions)
            cols.clear(); cols.addAll(node.colDimensions)
            layers.clear(); layers.addAll(node.layerDimensions)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TraySection("LAYER Tray (Dropdowns)", layers, currentTray = "LAYER", onMove = ::moveDim)
            TraySection("COLUMN Tray (Horizontal)", cols, currentTray = "COL", onMove = ::moveDim)
            TraySection("ROW Tray (Vertical)", rows, currentTray = "ROW", onMove = ::moveDim)
        }
    }
}

@Composable
private fun TraySection(
    title: String,
    items: MutableList<String>,
    currentTray: String,
    onMove: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        if (items.isEmpty()) {
            Text("(Empty tray)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            items.forEachIndexed { idx, dim ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(dim, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (idx > 0) {
                            IconButton(onClick = {
                                val item = items.removeAt(idx)
                                items.add(idx - 1, item)
                            }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(14.dp))
                            }
                        }
                        if (idx < items.lastIndex) {
                            IconButton(onClick = {
                                val item = items.removeAt(idx)
                                items.add(idx + 1, item)
                            }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(14.dp))
                            }
                        }
                        listOf("ROW", "COL", "LAYER").filterNot { it == currentTray }.forEach { dest ->
                            OutlinedButton(
                                onClick = { onMove(dim, dest) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(26.dp)
                            ) {
                                Text("→ $dest", fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TableLooksAndEditDialog(
    node: OutputNode.PivotTableNode,
    onDismiss: () -> Unit,
    onApply: (OutputNode.PivotTableNode) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var selectedLook by remember(node) { mutableStateOf(node.tableLookStyle) }
    var tableTitle by remember(node) { mutableStateOf(node.title) }
    var titleFontSp by remember(node) { mutableIntStateOf(node.titleFontSp ?: 15) }
    var titleColorHex by remember(node) { mutableStateOf(node.titleColorHex ?: node.tableLookStyle.titleTextHex) }
    val hiddenRows = remember(node) { mutableStateListOf<String>().apply { addAll(node.hiddenRowKeys) } }
    val hiddenCols = remember(node) { mutableStateListOf<String>().apply { addAll(node.hiddenMetricCols) } }
    val decimalsMap = remember(node) { mutableStateMapOf<String, Int>().apply { putAll(node.metricDecimals) } }

    val grid = remember(node.records, node.rowDimensions, node.colDimensions, node.layerDimensions, node.selectedLayerValues) {
        PivotTableBuilder.buildGrid(node.copy(hiddenRowKeys = emptySet(), hiddenMetricCols = emptySet()))
    }

    SpssDialogShell(
        title = "TableLooks & Cell Formatting",
        subtitle = node.title,
        onDismiss = onDismiss,
        onOk = {
            onApply(
                node.copy(
                    title = tableTitle.ifBlank { node.title },
                    tableLookStyle = selectedLook,
                    hiddenRowKeys = hiddenRows.toSet(),
                    hiddenMetricCols = hiddenCols.toSet(),
                    metricDecimals = decimalsMap.toMap(),
                    titleColorHex = titleColorHex,
                    titleFontSp = titleFontSp
                )
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("TableLooks", fontSize = 11.sp) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Hide", fontSize = 11.sp) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Decimals", fontSize = 11.sp) })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Title", fontSize = 11.sp) })
            }

            when (tab) {
                0 -> {
                    Text("TableLook Styles:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    PredefinedTableLooks.all.forEach { look ->
                        val isSel = selectedLook.id == look.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .border(if (isSel) 2.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                .clickable {
                                    selectedLook = look
                                    titleColorHex = look.titleTextHex
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(18.dp).background(Color(look.headerBgHex), RoundedCornerShape(4.dp)).border(1.dp, Color(look.borderHex), RoundedCornerShape(4.dp)))
                                Box(Modifier.size(18.dp).background(Color(look.dataBgHex), RoundedCornerShape(4.dp)).border(1.dp, Color(look.borderHex), RoundedCornerShape(4.dp)))
                                Text(look.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                            }
                            RadioButton(selected = isSel, onClick = {
                                selectedLook = look
                                titleColorHex = look.titleTextHex
                            })
                        }
                    }
                }
                1 -> {
                    Text("Metric Columns Visibility:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    node.metricColumns.forEach { m ->
                        val isHidden = m in hiddenCols
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (isHidden) hiddenCols.remove(m) else hiddenCols.add(m)
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = !isHidden, onCheckedChange = { vis ->
                                if (vis) hiddenCols.remove(m) else if (m !in hiddenCols) hiddenCols.add(m)
                            })
                            Icon(if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(m, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider()
                    Text("Rows Visibility:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    grid.rows.forEach { r ->
                        val isHidden = r.rowKey in hiddenRows
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (isHidden) hiddenRows.remove(r.rowKey) else hiddenRows.add(r.rowKey)
                            }.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = !isHidden, onCheckedChange = { vis ->
                                if (vis) hiddenRows.remove(r.rowKey) else if (r.rowKey !in hiddenRows) hiddenRows.add(r.rowKey)
                            })
                            Text(r.rowDimLabels.joinToString(" | "), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                2 -> {
                    Text("Cell Decimal Places by Column:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    node.metricColumns.forEach { m ->
                        val dec = decimalsMap[m] ?: 1
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(m, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0, 1, 2, 3, 4).forEach { d ->
                                    OutlinedButton(
                                        onClick = { decimalsMap[m] = d },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("$d", fontWeight = if (dec == d) FontWeight.Bold else FontWeight.Normal, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                3 -> {
                    OutlinedTextField(
                        value = tableTitle,
                        onValueChange = { tableTitle = it },
                        label = { Text("Table Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Title Font Size: ${titleFontSp}sp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = titleFontSp.toFloat(),
                        onValueChange = { titleFontSp = it.roundToInt() },
                        valueRange = 12f..22f,
                        steps = 9
                    )
                    Text("Title Color:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(0xFF0F4C81L, 0xFF111827L, 0xFFDC2626L, 0xFF059669L, 0xFF7C3AEDL).forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(hex))
                                    .border(if (titleColorHex == hex) 3.dp else 1.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp))
                                    .clickable { titleColorHex = hex }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WhatsThisDialog(
    term: String,
    definition: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("What's This? — $term", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = { Text(definition, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { Button(onClick = onDismiss) { Text("Close") } }
    )
}
