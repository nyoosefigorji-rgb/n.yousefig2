package com.example.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.AggregateFunc
import com.example.engine.ExtendedDataTransformEngine
import com.example.engine.RandomDistributionType
import com.example.engine.RankFunctionType
import com.example.engine.RankTieMode
import com.example.engine.RestructureMode
import com.example.engine.SpssRandomState
import com.example.i18n.LocalAppStrings
import com.example.model.Dataset
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedLongOrNull

@Composable
fun AggregateDataDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (breakVars: List<String>, summaryVars: List<String>, functions: Set<AggregateFunc>, replaceActiveDataset: Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var breakVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var summaryVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedFuncs by remember { mutableStateOf(setOf(AggregateFunc.MEAN, AggregateFunc.SD, AggregateFunc.N)) }
    var replaceActive by remember { mutableStateOf(false) }

    fun reset() {
        breakVars = emptyList()
        summaryVars = emptyList()
        selectedFuncs = setOf(AggregateFunc.MEAN, AggregateFunc.SD, AggregateFunc.N)
        replaceActive = false
    }

    SpssDialogShell(
        title = "Aggregate Data",
        subtitle = "Data > Aggregate...",
        onDismiss = onDismiss,
        okEnabled = summaryVars.isNotEmpty() && selectedFuncs.isNotEmpty(),
        onOk = { onRun(breakVars, summaryVars, selectedFuncs, replaceActive) },
        onPaste = {
            val brk = breakVars.ifEmpty { listOf("ALL") }.joinToString(" ")
            onPasteSyntax("AGGREGATE /BREAK=$brk /VARIABLES=${summaryVars.joinToString(" ")}.")
        },
        onReset = { reset() }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = dataset.variables,
                selectedNames = breakVars,
                targetTitle = "Break Variable(s):",
                onAdd = { v -> if (v !in breakVars) breakVars = breakVars + v },
                onRemove = { v -> breakVars = breakVars - v }
            )
            HorizontalDivider()
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = summaryVars,
                targetTitle = "Summaries of Variable(s):",
                onAdd = { v -> if (v !in summaryVars) summaryVars = summaryVars + v },
                onRemove = { v -> summaryVars = summaryVars - v }
            )
            HorizontalDivider()
            Text("Summary Functions:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            AggregateFunc.entries.chunked(2).forEach { rowFuncs ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowFuncs.forEach { fn ->
                        DialogCheckboxRow(
                            label = fn.label,
                            checked = fn in selectedFuncs,
                            modifier = Modifier.weight(1f).testTag("agg_fn_${fn.name.lowercase()}")
                        ) { chk ->
                            selectedFuncs = if (chk) selectedFuncs + fn else selectedFuncs - fn
                        }
                    }
                    if (rowFuncs.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            HorizontalDivider()
            DialogCheckboxRow(
                label = "Replace active dataset with aggregated file",
                checked = replaceActive,
                modifier = Modifier.fillMaxWidth().testTag("agg_replace_active")
            ) { replaceActive = it }
        }
    }
}

@Composable
fun RestructureDataDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (
        mode: RestructureMode,
        idVarName: String?,
        wideVars: List<String>,
        longIndexVarName: String,
        longValueVarName: String
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var mode by remember { mutableStateOf(RestructureMode.WIDE_TO_LONG) }
    var idVar by remember { mutableStateOf<String?>(dataset.variables.firstOrNull()?.name) }
    var wideVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var indexVarName by remember { mutableStateOf("Index1") }
    var valueVarName by remember { mutableStateOf("Value") }
    var longIndexVar by remember { mutableStateOf<String?>(dataset.variables.getOrNull(1)?.name ?: dataset.variables.firstOrNull()?.name) }
    var longValueVar by remember { mutableStateOf<String?>(dataset.variables.getOrNull(2)?.name ?: dataset.variables.firstOrNull()?.name) }

    val canRun = when (mode) {
        RestructureMode.WIDE_TO_LONG -> wideVars.isNotEmpty() && indexVarName.isNotBlank() && valueVarName.isNotBlank()
        RestructureMode.LONG_TO_WIDE -> idVar != null && longIndexVar != null && longValueVar != null && longIndexVar != longValueVar
    }

    SpssDialogShell(
        title = "Restructure Data Wizard",
        subtitle = "Data > Restructure...",
        onDismiss = onDismiss,
        okEnabled = canRun,
        onOk = {
            if (mode == RestructureMode.WIDE_TO_LONG) {
                onRun(mode, idVar, wideVars, indexVarName.trim(), valueVarName.trim())
            } else {
                onRun(mode, idVar, emptyList(), longIndexVar.orEmpty(), longValueVar.orEmpty())
            }
        },
        onPaste = {
            if (mode == RestructureMode.WIDE_TO_LONG) {
                onPasteSyntax("VARSTOCASES /MAKE $valueVarName FROM ${wideVars.joinToString(" ")} /INDEX=$indexVarName.")
            } else {
                onPasteSyntax("CASESTOVARS /ID=${idVar ?: ""} /INDEX=${longIndexVar ?: ""}.")
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Restructure Direction:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            RestructureMode.entries.forEach { m ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { mode = m }
                        .padding(vertical = 2.dp)
                ) {
                    RadioButton(selected = mode == m, onClick = { mode = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            if (mode == RestructureMode.WIDE_TO_LONG) {
                MultiVariableTransferBox(
                    availableVariables = dataset.variables,
                    selectedNames = wideVars,
                    targetTitle = "Variables to Transpose:",
                    onAdd = { v -> if (v !in wideVars) wideVars = wideVars + v },
                    onRemove = { v -> wideVars = wideVars - v }
                )
                OutlinedTextField(
                    value = indexVarName,
                    onValueChange = { indexVarName = it },
                    label = { Text("New Index Variable Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("restructure_index_input")
                )
                OutlinedTextField(
                    value = valueVarName,
                    onValueChange = { valueVarName = it },
                    label = { Text("New Target Value Variable Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("restructure_value_input")
                )
            } else {
                SingleVariableSelector(
                    label = "Case Identifier Variable:",
                    variables = dataset.variables,
                    selectedName = idVar,
                    onSelect = { idVar = it }
                )
                SingleVariableSelector(
                    label = "Index Variable (Becomes Column Suffixes):",
                    variables = dataset.variables,
                    selectedName = longIndexVar,
                    onSelect = { longIndexVar = it }
                )
                SingleVariableSelector(
                    label = "Value Variable (Populates Wide Columns):",
                    variables = dataset.variables,
                    selectedName = longValueVar,
                    onSelect = { longValueVar = it }
                )
            }
        }
    }
}

@Composable
fun ValidateDataDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (varNames: List<String>, idVarName: String?, outlierZCutoff: Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var selectedVars by remember { mutableStateOf(dataset.variables.map { it.name }) }
    var idVar by remember { mutableStateOf<String?>(null) }
    var zCutoffStr by remember { mutableStateOf("3.5") }
    val zVal = zCutoffStr.toLocalizedDoubleOrNull()?.coerceIn(1.5, 10.0) ?: 3.5

    SpssDialogShell(
        title = "Validate Data",
        subtitle = "Data > Validate Data...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = { onRun(selectedVars, idVar, zVal) },
        onPaste = {
            onPasteSyntax("VALIDATE DATA /VARIABLES=${selectedVars.joinToString(" ")} /OUTLIERZ=$zVal.")
        },
        onReset = {
            selectedVars = dataset.variables.map { it.name }
            idVar = null
            zCutoffStr = "3.5"
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = dataset.variables,
                selectedNames = selectedVars,
                targetTitle = "Analysis Variables:",
                onAdd = { v -> if (v !in selectedVars) selectedVars = selectedVars + v },
                onRemove = { v -> selectedVars = selectedVars - v }
            )
            SingleVariableSelector(
                label = "Case Identifier Variable (Optional Duplicate Check):",
                variables = dataset.variables,
                selectedName = idVar,
                allowNone = true,
                onSelect = { idVar = it }
            )
            OutlinedTextField(
                value = zCutoffStr,
                onValueChange = { zCutoffStr = it },
                label = { Text("Extreme Outlier Cutoff |Z| (e.g., 3.0 or 3.5)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("validate_z_input")
            )
        }
    }
}

@Composable
fun CountValuesWithinCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (targetVarName: String, targetLabel: String, sourceVars: List<String>, valuesSpec: String) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var targetVar by remember { mutableStateOf("count_score") }
    var targetLabel by remember { mutableStateOf("") }
    var sourceVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var valuesSpec by remember { mutableStateOf("1, 2") }

    SpssDialogShell(
        title = "Count Occurrences of Values within Cases",
        subtitle = "Transform > Count Values within Cases...",
        onDismiss = onDismiss,
        okEnabled = targetVar.isNotBlank() && sourceVars.isNotEmpty() && valuesSpec.isNotBlank(),
        onOk = { onRun(targetVar.trim(), targetLabel.trim(), sourceVars, valuesSpec.trim()) },
        onPaste = {
            onPasteSyntax("COUNT ${targetVar.trim()} = ${sourceVars.joinToString(" ")} (${valuesSpec.trim()}).")
        },
        onReset = {
            targetVar = "count_score"
            targetLabel = ""
            sourceVars = emptyList()
            valuesSpec = "1, 2"
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = targetVar,
                onValueChange = { targetVar = it },
                label = { Text("Target Variable:") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("count_target_var")
            )
            OutlinedTextField(
                value = targetLabel,
                onValueChange = { targetLabel = it },
                label = { Text("Target Label (Optional):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            MultiVariableTransferBox(
                availableVariables = dataset.variables,
                selectedNames = sourceVars,
                targetTitle = "Numeric / String Variables:",
                onAdd = { v -> if (v !in sourceVars) sourceVars = sourceVars + v },
                onRemove = { v -> sourceVars = sourceVars - v }
            )
            OutlinedTextField(
                value = valuesSpec,
                onValueChange = { valuesSpec = it },
                label = { Text("Values to Count (e.g. 1, 3..5, 10 thru 20):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("count_values_spec")
            )
        }
    }
}

@Composable
fun AutoRecodeDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (sourceVars: List<String>, targetVars: List<String>, ascendingOrder: Boolean, treatBlankAsMissing: Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var sourceVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var targetSuffix by remember { mutableStateOf("_rec") }
    var ascending by remember { mutableStateOf(true) }
    var blankMissing by remember { mutableStateOf(true) }

    val targets = remember(sourceVars, targetSuffix) {
        val suf = targetSuffix.trim().replace(" ", "_").ifBlank { "_rec" }
        sourceVars.map { "${it}$suf" }
    }

    SpssDialogShell(
        title = "Automatic Recode",
        subtitle = "Transform > Automatic Recode...",
        onDismiss = onDismiss,
        okEnabled = sourceVars.isNotEmpty(),
        onOk = { onRun(sourceVars, targets, ascending, blankMissing) },
        onPaste = {
            onPasteSyntax("AUTORECODE VARIABLES=${sourceVars.joinToString(" ")} /INTO ${targets.joinToString(" ")}.")
        },
        onReset = {
            sourceVars = emptyList()
            targetSuffix = "_rec"
            ascending = true
            blankMissing = true
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = dataset.variables,
                selectedNames = sourceVars,
                targetTitle = "Variable -> New Name:",
                onAdd = { v -> if (v !in sourceVars) sourceVars = sourceVars + v },
                onRemove = { v -> sourceVars = sourceVars - v }
            )
            OutlinedTextField(
                value = targetSuffix,
                onValueChange = { targetSuffix = it },
                label = { Text("New Variable Name Suffix (e.g. _rec):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("autorecode_suffix")
            )
            Text("Recode Starting from:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { ascending = true }) {
                    RadioButton(selected = ascending, onClick = { ascending = true })
                    Text("Lowest value", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { ascending = false }) {
                    RadioButton(selected = !ascending, onClick = { ascending = false })
                    Text("Highest value", style = MaterialTheme.typography.bodySmall)
                }
            }
            DialogCheckboxRow(
                label = "Treat blank string values as user-missing",
                checked = blankMissing,
                modifier = Modifier.fillMaxWidth()
            ) { blankMissing = it }
        }
    }
}

@Composable
fun RankCasesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (
        varNames: List<String>,
        byVarName: String?,
        ascendingRank1Smallest: Boolean,
        tieMode: RankTieMode,
        rankTypes: Set<RankFunctionType>
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var byVar by remember { mutableStateOf<String?>(null) }
    var smallestRank1 by remember { mutableStateOf(true) }
    var tieMode by remember { mutableStateOf(RankTieMode.MEAN) }
    var rankTypes by remember { mutableStateOf(setOf(RankFunctionType.RANK)) }

    SpssDialogShell(
        title = "Rank Cases",
        subtitle = "Transform > Rank Cases...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty() && rankTypes.isNotEmpty(),
        onOk = { onRun(selectedVars, byVar, smallestRank1, tieMode, rankTypes) },
        onPaste = {
            val byClause = byVar?.let { " BY $it" }.orEmpty()
            onPasteSyntax("RANK VARIABLES=${selectedVars.joinToString(" ")}$byClause /TIES=${tieMode.name}.")
        },
        onReset = {
            selectedVars = emptyList()
            byVar = null
            smallestRank1 = true
            tieMode = RankTieMode.MEAN
            rankTypes = setOf(RankFunctionType.RANK)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = selectedVars,
                targetTitle = "Variable(s):",
                onAdd = { v -> if (v !in selectedVars) selectedVars = selectedVars + v },
                onRemove = { v -> selectedVars = selectedVars - v }
            )
            SingleVariableSelector(
                label = "By (Grouping Variable, Optional):",
                variables = dataset.variables,
                selectedName = byVar,
                allowNone = true,
                onSelect = { byVar = it }
            )
            Text("Assign Rank 1 to:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { smallestRank1 = true }) {
                    RadioButton(selected = smallestRank1, onClick = { smallestRank1 = true })
                    Text("Smallest value", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { smallestRank1 = false }) {
                    RadioButton(selected = !smallestRank1, onClick = { smallestRank1 = false })
                    Text("Largest value", style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Text("Rank Types:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            RankFunctionType.entries.forEach { fn ->
                DialogCheckboxRow(
                    label = fn.label,
                    checked = fn in rankTypes,
                    modifier = Modifier.fillMaxWidth()
                ) { chk ->
                    rankTypes = if (chk) rankTypes + fn else rankTypes - fn
                }
            }
            HorizontalDivider()
            Text("Rank Assigned to Ties:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            RankTieMode.entries.forEach { tm ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { tieMode = tm }
                ) {
                    RadioButton(selected = tieMode == tm, onClick = { tieMode = tm })
                    Text(tm.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun RngSettingsDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onApplySeedOnly: (useFixedSeed: Boolean, seed: Long) -> Unit,
    onGenerateVariable: (
        targetVarName: String,
        targetVarLabel: String,
        distribution: RandomDistributionType,
        param1: Double,
        param2: Double,
        useFixedSeed: Boolean,
        seed: Long
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val defaultName = remember(dataset.variables) {
        val existing = dataset.variables.map { it.name.lowercase() }.toSet()
        var idx = 1
        while ("rand_$idx" in existing) idx++
        "rand_$idx"
    }
    var useFixed by remember { mutableStateOf(SpssRandomState.useFixedSeed) }
    var seedStr by remember { mutableStateOf(SpssRandomState.seed.toString()) }
    var generateVar by remember { mutableStateOf(true) }
    var targetVarName by remember(defaultName) { mutableStateOf(defaultName) }
    var targetVarLabel by remember { mutableStateOf("") }
    var distribution by remember { mutableStateOf(RandomDistributionType.UNIFORM) }
    var param1Str by remember { mutableStateOf(distribution.defaultP1) }
    var param2Str by remember { mutableStateOf(distribution.defaultP2) }

    val parsedSeed = seedStr.toLocalizedLongOrNull()
    val parsedP1 = param1Str.toLocalizedDoubleOrNull()
    val parsedP2 = param2Str.toLocalizedDoubleOrNull()
    val cleanTarget = targetVarName.trim().replace(" ", "_")
    val seedOk = !useFixed || (parsedSeed != null && parsedSeed > 0L)
    val paramsOk = if (!generateVar) true else {
        cleanTarget.isNotBlank() && parsedP1 != null && when (distribution) {
            RandomDistributionType.POISSON -> parsedP1 > 0.0
            RandomDistributionType.NORMAL -> parsedP2 != null && parsedP2 > 0.0
            RandomDistributionType.UNIFORM -> parsedP2 != null && parsedP2 >= parsedP1
            RandomDistributionType.DISCRETE_INTEGER -> parsedP2 != null && parsedP2 >= parsedP1
            RandomDistributionType.BINOMIAL -> parsedP1 >= 1.0 && parsedP2 != null && parsedP2 in 0.0..1.0
        }
    }

    SpssDialogShell(
        title = "Random Number Generators",
        subtitle = "Transform > Random Number Generators...",
        onDismiss = onDismiss,
        okEnabled = seedOk && paramsOk,
        onOk = {
            val safeSeed = parsedSeed ?: 2000000L
            if (generateVar) {
                val p1 = parsedP1 ?: distribution.defaultP1.toLocalizedDoubleOrNull() ?: 0.0
                val p2 = parsedP2 ?: distribution.defaultP2.toLocalizedDoubleOrNull() ?: 1.0
                onGenerateVariable(cleanTarget, targetVarLabel.trim(), distribution, p1, p2, useFixed, safeSeed)
            } else {
                onApplySeedOnly(useFixed, safeSeed)
            }
        },
        onPaste = {
            val safeSeed = parsedSeed ?: 2000000L
            val seedCmd = if (useFixed) "SET RNG=MT MTINDEX=$safeSeed." else "SET RNG=MT MTINDEX=RANDOM."
            val genCmd = if (generateVar && cleanTarget.isNotBlank()) {
                val p1 = formatCleanDecimal(parsedP1 ?: (distribution.defaultP1.toLocalizedDoubleOrNull() ?: 0.0), 2)
                val p2 = formatCleanDecimal(parsedP2 ?: (distribution.defaultP2.toLocalizedDoubleOrNull() ?: 1.0), 2)
                val fn = when (distribution) {
                    RandomDistributionType.UNIFORM -> "RV.UNIFORM($p1, $p2)"
                    RandomDistributionType.NORMAL -> "RV.NORMAL($p1, $p2)"
                    RandomDistributionType.DISCRETE_INTEGER -> "TRUNC(RV.UNIFORM($p1, $p2 + 1))"
                    RandomDistributionType.BINOMIAL -> "RV.BINOM($p1, $p2)"
                    RandomDistributionType.POISSON -> "RV.POISSON($p1)"
                }
                "\nCOMPUTE $cleanTarget = $fn.\nEXECUTE."
            } else ""
            onPasteSyntax(seedCmd + genCmd)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Seed & Generator State (Mersenne Twister):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { useFixed = false }) {
                RadioButton(selected = !useFixed, onClick = { useFixed = false })
                Text("Random starting point (automatic clock seed)", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { useFixed = true }) {
                RadioButton(selected = useFixed, onClick = { useFixed = true })
                Text("Fixed value (reproducible sampling & simulation)", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(
                value = seedStr,
                onValueChange = { seedStr = it },
                enabled = useFixed,
                label = { Text("Seed Value (positive integer, default 2000000)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("rng_seed_input")
            )
            HorizontalDivider()
            DialogCheckboxRow(
                label = "Create & populate new random variable in Data table (${dataset.cases.size} cases)",
                checked = generateVar,
                modifier = Modifier.fillMaxWidth().testTag("rng_generate_var_checkbox")
            ) { generateVar = it }

            if (generateVar) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetVarName,
                        onValueChange = { targetVarName = it },
                        label = { Text("New Variable Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("rng_target_var_input")
                    )
                    OutlinedTextField(
                        value = targetVarLabel,
                        onValueChange = { targetVarLabel = it },
                        label = { Text("Variable Label (opt.)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                }
                Text(
                    "Distribution:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RandomDistributionType.entries.forEach { d ->
                        val isSel = d == distribution
                        OutlinedButton(
                            onClick = {
                                distribution = d
                                param1Str = d.defaultP1
                                param2Str = d.defaultP2
                            },
                            modifier = Modifier.testTag("rng_dist_${d.name.lowercase()}")
                        ) {
                            Text(
                                if (s.isPersian) d.labelFa else d.labelEn,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                val p1Label = if (s.isPersian) distribution.p1LabelFa else distribution.p1LabelEn
                val p2Label = if (s.isPersian) distribution.p2LabelFa else distribution.p2LabelEn
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = param1Str,
                        onValueChange = { param1Str = it },
                        label = { Text(p1Label) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("rng_param1_input")
                    )
                    if (!p2Label.isNullOrEmpty()) {
                        OutlinedTextField(
                            value = param2Str,
                            onValueChange = { param2Str = it },
                            label = { Text(p2Label) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("rng_param2_input")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CreateDummyVariablesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, ExtendedDataTransformEngine.DummyReferenceMode, String) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var rootNames by remember { mutableStateOf("dummy") }
    var refMode by remember { mutableStateOf(ExtendedDataTransformEngine.DummyReferenceMode.ALL_CATEGORIES) }
    var specifiedRefVal by remember { mutableStateOf("") }

    SpssDialogShell(
        title = "Create Dummy Variables",
        subtitle = "Transform > Create Dummy Variables...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty() && rootNames.isNotBlank() &&
            (refMode != ExtendedDataTransformEngine.DummyReferenceMode.OMIT_SPECIFIED || specifiedRefVal.isNotBlank()),
        onOk = { onRun(selectedVars, rootNames, refMode, specifiedRefVal) },
        onPaste = {
            val valClause = when (refMode) {
                ExtendedDataTransformEngine.DummyReferenceMode.ALL_CATEGORIES -> ""
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_FIRST -> "\n  /REFERENCE=FIRST"
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_LAST -> "\n  /REFERENCE=LAST"
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_SPECIFIED -> "\n  /REFERENCE='$specifiedRefVal'"
            }
            onPasteSyntax(
                "CREATE DUMMY VARIABLES\n  /VARIABLES=${selectedVars.joinToString(" ")}\n  /ROOTNAME=$rootNames$valClause."
            )
        },
        onReset = {
            selectedVars = emptyList()
            rootNames = "dummy"
            refMode = ExtendedDataTransformEngine.DummyReferenceMode.ALL_CATEGORIES
            specifiedRefVal = ""
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = dataset.variables,
            selectedNames = selectedVars,
            targetTitle = "Create Dummy Variables for:",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = rootNames,
            onValueChange = { rootNames = it },
            label = { Text("Root Names (One Name per Selected Variable)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("dummy_root_names_input")
        )
        Spacer(Modifier.height(8.dp))
        Text("Reference Category Handling:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ExtendedDataTransformEngine.DummyReferenceMode.entries.forEach { m ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { refMode = m }
            ) {
                RadioButton(selected = refMode == m, onClick = { refMode = m })
                Text(m.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (refMode == ExtendedDataTransformEngine.DummyReferenceMode.OMIT_SPECIFIED) {
            OutlinedTextField(
                value = specifiedRefVal,
                onValueChange = { specifiedRefVal = it },
                label = { Text("Value to Omit (Reference Category)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("dummy_omit_value_input")
            )
        }
    }
}

