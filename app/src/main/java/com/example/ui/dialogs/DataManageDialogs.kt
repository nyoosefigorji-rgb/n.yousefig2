package com.example.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.SavedDatasetSummary
import com.example.engine.VariableSortCriterion
import com.example.model.Dataset
import kotlinx.coroutines.launch

@Composable
fun DuplicateCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, String?, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var matchVars by remember { mutableStateOf(listOf<String>()) }
    var indicatorName by remember { mutableStateOf("PrimaryLast") }
    var createSeq by remember { mutableStateOf(true) }
    var seqName by remember { mutableStateOf("MatchSequence") }
    var keepLast by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "Identify Duplicate Cases",
        subtitle = "Data > Identify Duplicate Cases...",
        onDismiss = onDismiss,
        okEnabled = matchVars.isNotEmpty() && indicatorName.isNotBlank(),
        onOk = { onRun(matchVars, indicatorName.trim(), if (createSeq && seqName.isNotBlank()) seqName.trim() else null, keepLast) },
        onPaste = {
            val varsStr = matchVars.joinToString(" ")
            val seqLine = if (createSeq && seqName.isNotBlank()) "\n  /MATCHSEQUENCE=${seqName.trim()}" else ""
            onPasteSyntax(
                "SORT CASES BY $varsStr (A).\nMATCH FILES /FILE=* /BY $varsStr /${if (keepLast) "LAST" else "FIRST"}=${indicatorName.trim()}$seqLine."
            )
        },
        onReset = { matchVars = emptyList(); indicatorName = "PrimaryLast"; createSeq = true; seqName = "MatchSequence"; keepLast = true }
    ) {
        MultiVariableTransferBox(dataset.variables, matchVars, "Define matching cases by:", { matchVars = matchVars + it }, { matchVars = matchVars - it })
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = indicatorName, onValueChange = { indicatorName = it }, label = { Text("Primary Indicator Variable Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        DialogCheckboxRow("Sequential count of matching cases", createSeq) { createSeq = it }
        if (createSeq) {
            OutlinedTextField(value = seqName, onValueChange = { seqName = it }, label = { Text("Sequential Count Variable") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { keepLast = false }) {
                RadioButton(selected = !keepLast, onClick = { keepLast = false })
                Text("First case as Primary", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { keepLast = true }) {
                RadioButton(selected = keepLast, onClick = { keepLast = true })
                Text("Last case as Primary", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun UnusualCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, Int) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var peersStr by remember { mutableStateOf("3") }

    SpssDialogShell(
        title = "Identify Unusual Cases (Anomaly Detection)",
        subtitle = "Data > Identify Unusual Cases...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty(),
        onOk = { onRun(vars, (com.example.model.toLocalizedIntOrNull(peersStr) ?: 3).coerceIn(1, 10)) },
        onPaste = {
            val k = (com.example.model.toLocalizedIntOrNull(peersStr) ?: 3).coerceIn(1, 10)
            onPasteSyntax("DETECTANOMALY /VARIABLES=${vars.joinToString(" ")} /CRITERIA PEERGROUPS=$k.")
        },
        onReset = { vars = emptyList(); peersStr = "3" }
    ) {
        MultiVariableTransferBox(numVars, vars, "Analysis Variables:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = peersStr, onValueChange = { peersStr = it }, label = { Text("Number of Peer Groups (1 - 10)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun SortVariablesDialog(
    onDismiss: () -> Unit,
    onRun: (VariableSortCriterion, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var criterion by remember { mutableStateOf(VariableSortCriterion.NAME) }
    var ascending by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "Sort Variables",
        subtitle = "Data > Sort Variables...",
        onDismiss = onDismiss,
        onOk = { onRun(criterion, ascending) },
        onPaste = {
            onPasteSyntax("SORT VARIABLES BY ${criterion.name} (${if (ascending) "A" else "D"}). ")
        }
    ) {
        Text("Sort Variables By Attribute:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        VariableSortCriterion.entries.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { criterion = c }) {
                RadioButton(selected = criterion == c, onClick = { criterion = c })
                Text(c.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { ascending = true }) {
                RadioButton(selected = ascending, onClick = { ascending = true })
                Text("Ascending", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { ascending = false }) {
                RadioButton(selected = !ascending, onClick = { ascending = false })
                Text("Descending", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun TransposeDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, String?) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var vars by remember { mutableStateOf(dataset.variables.map { it.name }) }
    var nameVar by remember { mutableStateOf<String?>(null) }

    SpssDialogShell(
        title = "Transpose Cases and Variables",
        subtitle = "Data > Transpose...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty(),
        onOk = { onRun(vars, nameVar) },
        onPaste = {
            val nameClause = if (nameVar != null) " /NEWNAMES=$nameVar" else ""
            onPasteSyntax("FLIP VARIABLES=${vars.joinToString(" ")}$nameClause.")
        },
        onReset = { vars = dataset.variables.map { it.name }; nameVar = null }
    ) {
        MultiVariableTransferBox(dataset.variables, vars, "Variable(s) to Transpose:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector("Name Variable (Optional — becomes new column headers):", dataset.variables.filterNot { it.name in vars }, nameVar, allowNone = true) { nameVar = it }
    }
}

@Composable
fun CopyDatasetDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onRun: (String) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var newName by remember { mutableStateOf("${currentName}_Copy") }
    SpssDialogShell(
        title = "Copy Dataset",
        subtitle = "Data > Copy Dataset...",
        onDismiss = onDismiss,
        okEnabled = newName.isNotBlank(),
        onOk = { onRun(newName.trim()) },
        onPaste = { onPasteSyntax("DATASET COPY ${newName.trim()}.") }
    ) {
        Text("Create an independent copy of the active dataset in memory:", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("New Dataset Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun MergeFilesDialog(
    activeDataset: Dataset,
    otherSummaries: List<SavedDatasetSummary>,
    onLoadDataset: suspend (String) -> Dataset?,
    onDismiss: () -> Unit,
    onRun: (Dataset, Boolean, String?) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    var selectedOtherId by remember(otherSummaries) { mutableStateOf(otherSummaries.firstOrNull()?.id) }
    var addCasesMode by remember { mutableStateOf(true) }
    var keyVar by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    SpssDialogShell(
        title = "Merge Files",
        subtitle = "Data > Merge Files (Add Cases / Add Variables)...",
        onDismiss = onDismiss,
        okEnabled = selectedOtherId != null && !isLoading,
        onOk = {
            val targetId = selectedOtherId ?: return@SpssDialogShell
            isLoading = true
            loadError = null
            scope.launch {
                val loaded = onLoadDataset(targetId)
                isLoading = false
                if (loaded != null) {
                    onRun(loaded, addCasesMode, if (!addCasesMode) keyVar else null)
                } else {
                    loadError = "Failed to load selected saved dataset from storage."
                }
            }
        },
        onPaste = {
            val otherName = otherSummaries.firstOrNull { it.id == selectedOtherId }?.fileName ?: "secondary_dataset"
            val cmd = if (addCasesMode) {
                "ADD FILES /FILE=* /FILE='$otherName'."
            } else {
                val byClause = if (keyVar != null) " /BY $keyVar" else ""
                "MATCH FILES /FILE=* /FILE='$otherName'$byClause."
            }
            onPasteSyntax(cmd)
        }
    ) {
        if (otherSummaries.isEmpty()) {
            Text("No secondary saved datasets are available. Save or copy another dataset first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else {
            Text("Secondary Dataset to Merge with ${activeDataset.fileName}:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            otherSummaries.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { selectedOtherId = d.id }) {
                    RadioButton(selected = selectedOtherId == d.id, onClick = { selectedOtherId = d.id })
                    Text("${d.fileName} (${d.caseCount} cases, ${d.varCount} vars)", style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { addCasesMode = true }) {
                    RadioButton(selected = addCasesMode, onClick = { addCasesMode = true })
                    Text("Add Cases (Rows)", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { addCasesMode = false }) {
                    RadioButton(selected = !addCasesMode, onClick = { addCasesMode = false })
                    Text("Add Variables (Cols)", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!addCasesMode) {
                SingleVariableSelector("Key Variable (Optional 1:1 Match):", activeDataset.variables, keyVar, allowNone = true) { keyVar = it }
            }
            if (isLoading) {
                Text("Loading selected dataset...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (loadError != null) {
                Text(loadError!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun WeightCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (String?) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var weightEnabled by remember(dataset.weightVariable) { mutableStateOf(dataset.weightVariable != null) }
    var selectedVar by remember(dataset.weightVariable, numVars) {
        mutableStateOf(dataset.weightVariable ?: numVars.firstOrNull()?.name)
    }

    SpssDialogShell(
        title = "Weight Cases",
        subtitle = "Data > Weight Cases...",
        onDismiss = onDismiss,
        okEnabled = !weightEnabled || selectedVar != null,
        onOk = { onRun(if (weightEnabled) selectedVar else null) },
        onPaste = {
            onPasteSyntax(
                if (weightEnabled && selectedVar != null) "WEIGHT BY $selectedVar."
                else "WEIGHT OFF."
            )
        },
        onReset = {
            weightEnabled = false
            selectedVar = null
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { weightEnabled = false }
        ) {
            RadioButton(selected = !weightEnabled, onClick = { weightEnabled = false })
            Text("Do not weight cases", style = MaterialTheme.typography.bodyMedium)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable {
                if (numVars.isNotEmpty()) weightEnabled = true
            }
        ) {
            RadioButton(
                selected = weightEnabled,
                onClick = { if (numVars.isNotEmpty()) weightEnabled = true }
            )
            Text("Weight cases by:", style = MaterialTheme.typography.bodyMedium)
        }
        if (weightEnabled) {
            Spacer(Modifier.height(6.dp))
            SingleVariableSelector(
                label = "Frequency Variable:",
                variables = numVars,
                selectedName = selectedVar
            ) { selectedVar = it }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Cases with zero, negative, or missing weights are excluded from weighted analyses.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

