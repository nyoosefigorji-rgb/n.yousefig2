package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.SelectCasesConfig
import com.example.model.SelectCasesMode
import com.example.model.SortCriterion
import com.example.model.SplitFileConfig
import com.example.model.SplitFileMode
import com.example.model.UnselectedTreatment
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun SortCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onApply: (List<SortCriterion>) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var sortList by remember { mutableStateOf(listOf<SortCriterion>()) }
    var defaultAscending by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "Sort Cases",
        subtitle = "Data > Sort Cases...",
        onDismiss = onDismiss,
        okEnabled = sortList.isNotEmpty(),
        onOk = { onApply(sortList) },
        onPaste = {
            val clause = sortList.joinToString(" ") { "${it.variableName}(${if (it.ascending) "A" else "D"})" }
            onPasteSyntax("SORT CASES BY $clause.")
        },
        onReset = { sortList = emptyList() }
    ) {
        MultiVariableTransferBox(
            availableVariables = dataset.variables,
            selectedNames = sortList.map { it.variableName },
            targetTitle = "Sort by:",
            onAdd = { vName -> sortList = sortList + SortCriterion(vName, defaultAscending) },
            onRemove = { vName -> sortList = sortList.filterNot { it.variableName == vName } }
        )
        Spacer(Modifier.height(10.dp))
        Text("Sort Order:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable {
                defaultAscending = true
                sortList = sortList.map { it.copy(ascending = true) }
            }) {
                RadioButton(selected = defaultAscending, onClick = {
                    defaultAscending = true
                    sortList = sortList.map { it.copy(ascending = true) }
                })
                Text("Ascending")
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable {
                defaultAscending = false
                sortList = sortList.map { it.copy(ascending = false) }
            }) {
                RadioButton(selected = !defaultAscending, onClick = {
                    defaultAscending = false
                    sortList = sortList.map { it.copy(ascending = false) }
                })
                Text("Descending")
            }
        }
    }
}

@Composable
fun SplitFileDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onApply: (SplitFileConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var mode by remember { mutableStateOf(dataset.splitFileConfig.mode) }
    var groupVars by remember { mutableStateOf(dataset.splitFileConfig.groupingVars) }
    var sortBefore by remember { mutableStateOf(dataset.splitFileConfig.sortBeforeSplit) }

    SpssDialogShell(
        title = "Split File",
        subtitle = "Data > Split File...",
        onDismiss = onDismiss,
        okEnabled = mode == SplitFileMode.ANALYZE_ALL || groupVars.isNotEmpty(),
        onOk = { onApply(SplitFileConfig(mode, groupVars, sortBefore)) },
        onPaste = {
            val syn = when (mode) {
                SplitFileMode.ANALYZE_ALL -> "SPLIT FILE OFF."
                SplitFileMode.COMPARE_GROUPS -> "SORT CASES BY ${groupVars.joinToString(" ")}.\nSPLIT FILE LAYERED BY ${groupVars.joinToString(" ")}."
                SplitFileMode.ORGANIZE_BY_GROUPS -> "SORT CASES BY ${groupVars.joinToString(" ")}.\nSPLIT FILE SEPARATE BY ${groupVars.joinToString(" ")}."
            }
            onPasteSyntax(syn)
        },
        onReset = { mode = SplitFileMode.ANALYZE_ALL; groupVars = emptyList() }
    ) {
        SplitFileMode.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { mode = m }) {
                RadioButton(selected = mode == m, onClick = { mode = m })
                Text(m.title, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (mode != SplitFileMode.ANALYZE_ALL) {
            Spacer(Modifier.height(6.dp))
            MultiVariableTransferBox(
                availableVariables = dataset.variables,
                selectedNames = groupVars,
                targetTitle = "Groups Based on:",
                onAdd = { groupVars = groupVars + it },
                onRemove = { groupVars = groupVars - it }
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { sortBefore = !sortBefore }) {
                Checkbox(checked = sortBefore, onCheckedChange = { sortBefore = it })
                Text("Sort the file by grouping variables", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(
            text = "Current Status: ${if (dataset.splitFileConfig.isActive) "Split File on (${dataset.splitFileConfig.groupingVars.joinToString()})" else "Analysis by groups is off."}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
fun SelectCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onApply: (SelectCasesConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val cur = dataset.selectCasesConfig
    var mode by remember { mutableStateOf(cur.mode) }
    var ifExpr by remember { mutableStateOf(cur.ifExpression.ifBlank { "income > 50" }) }
    var randomIsExact by remember { mutableStateOf(cur.randomIsExact) }
    var approxPct by remember { mutableStateOf(cur.randomApproxPercent.toString()) }
    var exactCnt by remember { mutableStateOf(cur.randomExactCount.toString()) }
    var exactPool by remember { mutableStateOf(dataset.cases.size.toString()) }
    var rangeFirst by remember { mutableStateOf(cur.rangeFirstCase.toString()) }
    var rangeLast by remember { mutableStateOf(cur.rangeLastCase.coerceAtMost(dataset.cases.size).toString()) }
    var filterVar by remember { mutableStateOf(cur.filterVarName.ifBlank { dataset.variables.firstOrNull()?.name.orEmpty() }) }
    var treatment by remember { mutableStateOf(cur.treatment) }
    var newDsName by remember { mutableStateOf(cur.newDatasetName) }

    fun buildConfig() = SelectCasesConfig(
        mode = mode,
        ifExpression = ifExpr,
        randomIsExact = randomIsExact,
        randomApproxPercent = com.example.model.toLocalizedIntOrNull(approxPct)?.coerceIn(1, 100) ?: 50,
        randomExactCount = com.example.model.toLocalizedIntOrNull(exactCnt)?.coerceAtLeast(1) ?: 50,
        randomFromFirst = com.example.model.toLocalizedIntOrNull(exactPool)?.coerceAtLeast(1) ?: dataset.cases.size,
        rangeFirstCase = com.example.model.toLocalizedIntOrNull(rangeFirst)?.coerceAtLeast(1) ?: 1,
        rangeLastCase = com.example.model.toLocalizedIntOrNull(rangeLast)?.coerceAtLeast(1) ?: dataset.cases.size,
        filterVarName = filterVar,
        treatment = treatment,
        newDatasetName = newDsName
    )

    SpssDialogShell(
        title = "Select Cases",
        subtitle = "Data > Select Cases...",
        onDismiss = onDismiss,
        onOk = { onApply(buildConfig()) },
        onPaste = {
            val syn = when (mode) {
                SelectCasesMode.ALL_CASES -> "USE ALL."
                SelectCasesMode.IF_CONDITION -> "SELECT IF ($ifExpr)."
                SelectCasesMode.RANDOM_SAMPLE -> if (!randomIsExact) {
                    val frac = ((com.example.model.toLocalizedIntOrNull(approxPct) ?: 50).coerceIn(1, 100)) / 100.0
                    "SAMPLE $frac."
                } else {
                    val k = com.example.model.toLocalizedIntOrNull(exactCnt) ?: 50
                    val n = com.example.model.toLocalizedIntOrNull(exactPool) ?: dataset.cases.size
                    "SAMPLE $k FROM $n."
                }
                SelectCasesMode.TIME_OR_CASE_RANGE -> {
                    val f = com.example.model.toLocalizedIntOrNull(rangeFirst) ?: 1
                    val l = com.example.model.toLocalizedIntOrNull(rangeLast) ?: dataset.cases.size
                    "SELECT IF (\$CASENUM >= $f & \$CASENUM <= $l)."
                }
                SelectCasesMode.FILTER_VARIABLE -> "FILTER BY ${filterVar ?: "filter_\$"}."
            }
            onPasteSyntax(syn)
        },
        onReset = { mode = SelectCasesMode.ALL_CASES; treatment = UnselectedTreatment.FILTER_OUT }
    ) {
        Text("Select:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        SelectCasesMode.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { mode = m }) {
                RadioButton(selected = mode == m, onClick = { mode = m })
                Text(m.title, style = MaterialTheme.typography.bodyMedium)
            }
        }

        when (mode) {
            SelectCasesMode.IF_CONDITION -> {
                OutlinedTextField(
                    value = ifExpr,
                    onValueChange = { ifExpr = it },
                    label = { Text("Conditional Expression (e.g. age>=21 & income>50)") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("=", "~=", "<", "<=", ">", ">=", "&", "|", "(", ")").forEach { op ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)).clickable { ifExpr += " $op " }
                        ) {
                            Text(op, fontFamily = JetBrainsMonoFamily, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    dataset.variables.forEach { v ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.clickable { ifExpr += if (ifExpr.isBlank() || ifExpr.endsWith(" ")) v.name else " ${v.name}" }
                        ) {
                            Text(v.name, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                        }
                    }
                }
            }
            SelectCasesMode.RANDOM_SAMPLE -> {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { randomIsExact = false }) {
                    RadioButton(selected = !randomIsExact, onClick = { randomIsExact = false })
                    Text("Approximately ", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = approxPct, onValueChange = { approxPct = it }, singleLine = true, modifier = Modifier.width(74.dp))
                    Text(" % of all cases", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { randomIsExact = true }) {
                    RadioButton(selected = randomIsExact, onClick = { randomIsExact = true })
                    Text("Exactly ", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = exactCnt, onValueChange = { exactCnt = it }, singleLine = true, modifier = Modifier.width(64.dp))
                    Text(" from first ", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = exactPool, onValueChange = { exactPool = it }, singleLine = true, modifier = Modifier.width(68.dp))
                }
            }
            SelectCasesMode.TIME_OR_CASE_RANGE -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rangeFirst, onValueChange = { rangeFirst = it }, label = { Text("First Case") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = rangeLast, onValueChange = { rangeLast = it }, label = { Text("Last Case") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
            SelectCasesMode.FILTER_VARIABLE -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dataset.variables.filter { it.type.isNumericLike }.forEach { v ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (filterVar == v.name) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { filterVar = v.name }
                        ) {
                            Text(v.name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                        }
                    }
                }
            }
            SelectCasesMode.ALL_CASES -> {}
        }

        Spacer(Modifier.height(10.dp))
        Text("Output (Treatment of Unselected Cases):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        UnselectedTreatment.entries.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { treatment = t }) {
                RadioButton(selected = treatment == t, onClick = { treatment = t })
                Text(t.title, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (treatment == UnselectedTreatment.COPY_TO_NEW_DATASET) {
            OutlinedTextField(
                value = newDsName,
                onValueChange = { newDsName = it },
                label = { Text("Dataset name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun DefineDatesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onGenerateDateVar: (VariableDef, List<String>) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var pattern by remember { mutableStateOf("Weeks, Days") }
    var startYear by remember { mutableStateOf("2026") }
    var startWeek by remember { mutableStateOf("1") }

    SpssDialogShell(
        title = "Define Dates",
        subtitle = "Data > Define Dates...",
        onDismiss = onDismiss,
        onOk = {
            val varName = "DATE_"
            val w0 = com.example.model.toLocalizedIntOrNull(startWeek) ?: 1
            val y0 = com.example.model.toLocalizedIntOrNull(startYear) ?: 2026
            val values = List(dataset.cases.size) { i ->
                when (pattern) {
                    "Years" -> "${y0 + i}"
                    "Years, Quarters" -> "${y0 + i / 4} Q${(i % 4) + 1}"
                    "Years, Months" -> "${y0 + i / 12}-${String.format(java.util.Locale.US, "%02d", (i % 12) + 1)}"
                    else -> "W${w0 + i / 7} D${(i % 7) + 1}"
                }
            }
            val def = VariableDef(
                name = varName,
                type = VariableType.STRING,
                width = 12,
                decimals = 0,
                label = "Time series date ($pattern)",
                measure = MeasurementLevel.ORDINAL
            )
            onGenerateDateVar(def, values)
            onDismiss()
        },
        onPaste = {
            val dateCmd = when (pattern) {
                "Years" -> "DATE Y $startYear."
                "Years, Quarters" -> "DATE Y $startYear Q $startWeek."
                "Years, Months" -> "DATE Y $startYear M $startWeek."
                else -> "DATE W $startYear D $startWeek."
            }
            onPasteSyntax(dateCmd)
        }
    ) {
        Text("Cases Are:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        listOf("Years", "Years, Quarters", "Years, Months", "Weeks, Days").forEach { opt ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { pattern = opt }) {
                RadioButton(selected = pattern == opt, onClick = { pattern = opt })
                Text(opt, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = startYear, onValueChange = { startYear = it }, label = { Text("First Case Year") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = startWeek, onValueChange = { startWeek = it }, label = { Text("First Case Period") }, singleLine = true, modifier = Modifier.weight(1f))
        }
    }
}
