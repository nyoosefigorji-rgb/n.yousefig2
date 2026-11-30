package com.example.ui.dialogs

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.PostHocMethod
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import java.util.Locale

private enum class IndepTSub { NONE, DEFINE_GROUPS, OPTIONS }
private enum class OneWaySub { NONE, CONTRASTS, POSTHOC, OPTIONS }

@Composable
fun OneSampleTDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, Double, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var testValueStr by remember { mutableStateOf("0") }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var includeEffectSizes by remember { mutableStateOf(true) }
    var excludeListwise by remember(options.defaultMissingPairwise) { mutableStateOf(!options.defaultMissingPairwise) }
    var showOptions by remember { mutableStateOf(false) }

    val testVal = testValueStr.toLocalizedDoubleOrNull()

    SpssDialogShell(
        title = "One-Sample T Test",
        subtitle = "Analyze > Compare Means > One-Sample T Test...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty() && testVal != null,
        onOk = { onRun(selectedVars, testVal!!, ciLevel, includeEffectSizes, excludeListwise) },
        onPaste = {
            val esTok = if (includeEffectSizes) "\n  /ES DISPLAY(TRUE)" else ""
            val missTok = if (excludeListwise) "LISTWISE" else "ANALYSIS"
            onPasteSyntax(
                "T-TEST\n  /TESTVAL=${testVal ?: 0.0}\n  /MISSING=$missTok\n  /VARIABLES=${selectedVars.joinToString(" ")}$esTok\n  /CRITERIA=CI(${String.format(Locale.US, "%.3f", ciLevel)})."
            )
        },
        onReset = {
            selectedVars = emptyList()
            testValueStr = "0"
            ciLevel = 1.0 - options.defaultAlpha
            includeEffectSizes = true
            excludeListwise = !options.defaultMissingPairwise
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = selectedVars,
            targetTitle = "Test Variable(s):",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = testValueStr,
            onValueChange = { testValueStr = it },
            label = { Text("Test Value") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        DialogCheckboxRow("Estimate effect sizes (Cohen's d & Hedges' correction)", includeEffectSizes) {
            includeEffectSizes = it
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "${(ciLevel * 100.0).toInt()}%",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "one_sample_t_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
        var dListwise by remember(excludeListwise) { mutableStateOf(excludeListwise) }
        SpssSubDialog(
            title = "One-Sample T Test: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                excludeListwise = dListwise
                showOptions = false
            }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = false }) {
                RadioButton(selected = !dListwise, onClick = { dListwise = false })
                Text("Exclude cases analysis by analysis (Pairwise)", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = true }) {
                RadioButton(selected = dListwise, onClick = { dListwise = true })
                Text("Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun IndependentTDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, String, String, Double?, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var testVars by remember { mutableStateOf(listOf<String>()) }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var useCutPoint by remember { mutableStateOf(false) }
    var group1 by remember { mutableStateOf("1") }
    var group2 by remember { mutableStateOf("2") }
    var cutPointStr by remember { mutableStateOf("0") }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var includeEffectSizes by remember { mutableStateOf(true) }
    var excludeListwise by remember(options.defaultMissingPairwise) { mutableStateOf(!options.defaultMissingPairwise) }
    var activeSub by remember { mutableStateOf(IndepTSub.NONE) }

    val validGroups = if (useCutPoint) cutPointStr.toLocalizedDoubleOrNull() != null else (group1.isNotBlank() && group2.isNotBlank())
    val groupBadge = if (useCutPoint) "≥${cutPointStr.trim()}" else "${group1.trim()}, ${group2.trim()}"

    SpssDialogShell(
        title = "Independent-Samples T Test",
        subtitle = "Analyze > Compare Means > Independent-Samples T Test...",
        onDismiss = onDismiss,
        okEnabled = testVars.isNotEmpty() && groupVar != null && validGroups,
        onOk = {
            onRun(
                testVars,
                groupVar!!,
                group1.trim(),
                group2.trim(),
                if (useCutPoint) cutPointStr.toLocalizedDoubleOrNull() else null,
                ciLevel,
                includeEffectSizes,
                excludeListwise
            )
        },
        onPaste = {
            val gClause = if (useCutPoint) "$groupVar(${cutPointStr.trim()})" else "$groupVar(${group1.trim()} ${group2.trim()})"
            val missTok = if (excludeListwise) "LISTWISE" else "ANALYSIS"
            onPasteSyntax(
                "T-TEST GROUPS=$gClause\n  /MISSING=$missTok\n  /VARIABLES=${testVars.joinToString(" ")}\n  /ES DISPLAY(${if (includeEffectSizes) "TRUE" else "FALSE"})\n  /CRITERIA=CI(${String.format(Locale.US, "%.3f", ciLevel)})."
            )
        },
        onReset = {
            testVars = emptyList()
            groupVar = null
            useCutPoint = false
            group1 = "1"
            group2 = "2"
            cutPointStr = "0"
            ciLevel = 1.0 - options.defaultAlpha
            includeEffectSizes = true
            excludeListwise = !options.defaultMissingPairwise
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = testVars,
            targetTitle = "Test Variable(s):",
            onAdd = { testVars = testVars + it },
            onRemove = { testVars = testVars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Grouping Variable:",
            variables = dataset.variables.filterNot { it.name in testVars },
            selectedName = groupVar,
            onSelect = { groupVar = it }
        )
        Spacer(Modifier.height(6.dp))
        DialogCheckboxRow("Estimate effect sizes (Cohen's d, Hedges' g, Glass's delta)", includeEffectSizes) {
            includeEffectSizes = it
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpssSubDialogButton(
                label = "Define Groups...",
                badge = groupBadge,
                onClick = { activeSub = IndepTSub.DEFINE_GROUPS },
                modifier = Modifier.weight(1f),
                testTag = "indep_t_define_groups_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "${(ciLevel * 100.0).toInt()}%",
                onClick = { activeSub = IndepTSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "indep_t_options_btn"
            )
        }
    }

    when (activeSub) {
        IndepTSub.DEFINE_GROUPS -> {
            var dCut by remember(useCutPoint) { mutableStateOf(useCutPoint) }
            var dG1 by remember(group1) { mutableStateOf(group1) }
            var dG2 by remember(group2) { mutableStateOf(group2) }
            var dCutStr by remember(cutPointStr) { mutableStateOf(cutPointStr) }
            val subValid = if (dCut) dCutStr.toLocalizedDoubleOrNull() != null else (dG1.isNotBlank() && dG2.isNotBlank())
            SpssSubDialog(
                title = "Define Groups",
                onDismiss = { activeSub = IndepTSub.NONE },
                continueEnabled = subValid,
                onContinue = {
                    useCutPoint = dCut
                    group1 = dG1
                    group2 = dG2
                    cutPointStr = dCutStr
                    activeSub = IndepTSub.NONE
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dCut = false }) {
                    RadioButton(selected = !dCut, onClick = { dCut = false })
                    Text("Use specified values", style = MaterialTheme.typography.bodySmall)
                }
                if (!dCut) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = dG1, onValueChange = { dG1 = it }, label = { Text("Group 1") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = dG2, onValueChange = { dG2 = it }, label = { Text("Group 2") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dCut = true }) {
                    RadioButton(selected = dCut, onClick = { dCut = true })
                    Text("Cut point (>= cut vs < cut)", style = MaterialTheme.typography.bodySmall)
                }
                if (dCut) {
                    OutlinedTextField(value = dCutStr, onValueChange = { dCutStr = it }, label = { Text("Cut point") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        IndepTSub.OPTIONS -> {
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            var dListwise by remember(excludeListwise) { mutableStateOf(excludeListwise) }
            SpssSubDialog(
                title = "Independent-Samples T Test: Options",
                onDismiss = { activeSub = IndepTSub.NONE },
                onContinue = {
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    excludeListwise = dListwise
                    activeSub = IndepTSub.NONE
                }
            ) {
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = false }) {
                    RadioButton(selected = !dListwise, onClick = { dListwise = false })
                    Text("Exclude cases analysis by analysis (Pairwise)", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = true }) {
                    RadioButton(selected = dListwise, onClick = { dListwise = true })
                    Text("Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        IndepTSub.NONE -> {}
    }
}

@Composable
fun PairedTDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<Pair<String, String>>, Double, Boolean, Boolean, com.example.engine.PairedEffectSizeStandardizer) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var var1 by remember { mutableStateOf<String?>(null) }
    var var2 by remember { mutableStateOf<String?>(null) }
    var pairs by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var includeEffectSizes by remember { mutableStateOf(true) }
    var esStandardizer by remember { mutableStateOf(com.example.engine.PairedEffectSizeStandardizer.SD_DIFFERENCE) }
    var excludeListwise by remember(options.defaultMissingPairwise) { mutableStateOf(!options.defaultMissingPairwise) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Paired-Samples T Test",
        subtitle = "Analyze > Compare Means > Paired-Samples T Test...",
        onDismiss = onDismiss,
        okEnabled = pairs.isNotEmpty(),
        onOk = { onRun(pairs, ciLevel, includeEffectSizes, excludeListwise, esStandardizer) },
        onPaste = {
            val v1 = pairs.joinToString(" ") { it.first }
            val v2 = pairs.joinToString(" ") { it.second }
            val missTok = if (excludeListwise) "LISTWISE" else "ANALYSIS"
            val stdTok = when (esStandardizer) {
                com.example.engine.PairedEffectSizeStandardizer.SD_DIFFERENCE -> "SD"
                com.example.engine.PairedEffectSizeStandardizer.CORRECTED_SD_DIFFERENCE -> "CORRECTED_SD"
                com.example.engine.PairedEffectSizeStandardizer.AVERAGE_OF_VARIANCES -> "VARIANCE"
            }
            onPasteSyntax(
                "T-TEST PAIRS=$v1 WITH $v2 (PAIRED)\n  /ES DISPLAY(${if (includeEffectSizes) "TRUE" else "FALSE"}) STANDARDIZER($stdTok)\n  /CRITERIA=CI(${String.format(Locale.US, "%.3f", ciLevel)})\n  /MISSING=$missTok."
            )
        },
        onReset = {
            var1 = null; var2 = null; pairs = emptyList()
            ciLevel = 1.0 - options.defaultAlpha
            includeEffectSizes = true
            esStandardizer = com.example.engine.PairedEffectSizeStandardizer.SD_DIFFERENCE
            excludeListwise = !options.defaultMissingPairwise
        }
    ) {
        Text("Select Variable 1 and Variable 2, then tap Add Pair:", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { SingleVariableSelector("Variable 1:", numVars, var1) { var1 = it } }
            Column(Modifier.weight(1f)) { SingleVariableSelector("Variable 2:", numVars, var2) { var2 = it } }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val a = var1; val b = var2
                    if (a != null && b != null && a != b) pairs = (pairs + (a to b)).distinct()
                },
                enabled = var1 != null && var2 != null && var1 != var2,
                modifier = Modifier.weight(1f)
            ) { Text("Add Pair") }
            OutlinedButton(onClick = { pairs = emptyList() }, enabled = pairs.isNotEmpty()) { Text("Clear Pairs") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Paired Variables (${pairs.size}):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp, max = 140.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (pairs.isEmpty()) {
                item {
                    Text("No pairs added yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                itemsIndexed(pairs) { idx, (a, b) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Pair ${idx + 1}: $a — $b", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text("Remove", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.clickable { pairs = pairs - (a to b) })
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        DialogCheckboxRow("Estimate effect sizes", includeEffectSizes) {
            includeEffectSizes = it
        }
        if (includeEffectSizes) {
            Text("Standardizer:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            com.example.engine.PairedEffectSizeStandardizer.entries.forEach { st ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { esStandardizer = st }) {
                    RadioButton(selected = esStandardizer == st, onClick = { esStandardizer = st })
                    Text(st.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "${(ciLevel * 100.0).toInt()}%",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "paired_t_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
        var dListwise by remember(excludeListwise) { mutableStateOf(excludeListwise) }
        SpssSubDialog(
            title = "Paired-Samples T Test: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                excludeListwise = dListwise
                showOptions = false
            }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = false }) {
                RadioButton(selected = !dListwise, onClick = { dListwise = false })
                Text("Exclude cases analysis by analysis (Pairwise)", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = true }) {
                RadioButton(selected = dListwise, onClick = { dListwise = true })
                Text("Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun OneWayAnovaDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (
        depVars: List<String>,
        factorVar: String,
        desc: Boolean,
        homog: Boolean,
        welch: Boolean,
        postHoc: Set<PostHocMethod>,
        confidenceLevel: Double,
        brownForsythe: Boolean,
        meansPlot: Boolean,
        contrastCoeffs: List<Double>,
        includeEffectSize: Boolean,
        excludeListwise: Boolean
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVars by remember { mutableStateOf(listOf<String>()) }
    var factorVar by remember { mutableStateOf<String?>(null) }
    var includeDesc by remember { mutableStateOf(true) }
    var includeHomog by remember { mutableStateOf(true) }
    var includeWelch by remember { mutableStateOf(false) }
    var includeBrownForsythe by remember { mutableStateOf(false) }
    var includeMeansPlot by remember { mutableStateOf(false) }
    var includeEffectSize by remember { mutableStateOf(true) }
    var excludeListwise by remember(options.defaultMissingPairwise) { mutableStateOf(!options.defaultMissingPairwise) }
    var postHocs by remember { mutableStateOf(setOf(PostHocMethod.TUKEY)) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var contrastStr by remember { mutableStateOf("") }
    var activeSub by remember { mutableStateOf(OneWaySub.NONE) }

    val parsedContrasts = remember(contrastStr) {
        contrastStr.split(',', ' ', ';')
            .mapNotNull { it.toLocalizedDoubleOrNull() }
    }

    SpssDialogShell(
        title = "One-Way ANOVA",
        subtitle = "Analyze > Compare Means > One-Way ANOVA...",
        onDismiss = onDismiss,
        okEnabled = depVars.isNotEmpty() && factorVar != null,
        onOk = {
            onRun(
                depVars, factorVar!!, includeDesc, includeHomog, includeWelch,
                postHocs, ciLevel, includeBrownForsythe, includeMeansPlot,
                parsedContrasts, includeEffectSize, excludeListwise
            )
        },
        onPaste = {
            val alpha = (1.0 - ciLevel).coerceIn(0.001, 0.50)
            val statToks = buildList {
                if (includeDesc) add("DESCRIPTIVES")
                if (includeHomog) add("HOMOGENEITY")
                if (includeBrownForsythe) add("BROWNFORSYTHE")
                if (includeWelch) add("WELCH")
            }.joinToString(" ")
            val contLine = if (parsedContrasts.isNotEmpty()) "\n  /CONTRAST=${parsedContrasts.joinToString(" ")}" else ""
            val ph = if (postHocs.isNotEmpty()) "\n  /POSTHOC=${postHocs.joinToString(" ") { it.name }} ALPHA(${String.format(Locale.US, "%.3f", alpha)})" else ""
            val plotLine = if (includeMeansPlot) "\n  /PLOT MEANS" else ""
            val missTok = if (excludeListwise) "LISTWISE" else "ANALYSIS"
            onPasteSyntax(
                "ONEWAY ${depVars.joinToString(" ")} BY $factorVar$contLine\n  /ES=${if (includeEffectSize) "OVERALL" else "NONE"}\n  /STATISTICS=$statToks$plotLine\n  /MISSING=$missTok$ph."
            )
        },
        onReset = {
            depVars = emptyList(); factorVar = null
            includeDesc = true; includeHomog = true; includeWelch = false
            includeBrownForsythe = false; includeMeansPlot = false; includeEffectSize = true
            excludeListwise = !options.defaultMissingPairwise
            postHocs = setOf(PostHocMethod.TUKEY)
            ciLevel = 1.0 - options.defaultAlpha
            contrastStr = ""
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = depVars,
            targetTitle = "Dependent List:",
            onAdd = { depVars = depVars + it },
            onRemove = { depVars = depVars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Factor:",
            variables = dataset.variables.filterNot { it.name in depVars },
            selectedName = factorVar
        ) { factorVar = it }
        Spacer(Modifier.height(6.dp))
        DialogCheckboxRow("Estimate effect sizes (Eta-squared & Omega-squared)", includeEffectSize) {
            includeEffectSize = it
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Contrasts...",
                badge = if (parsedContrasts.isNotEmpty()) "${parsedContrasts.size}" else null,
                onClick = { activeSub = OneWaySub.CONTRASTS },
                modifier = Modifier.weight(1f),
                testTag = "oneway_contrasts_btn"
            )
            SpssSubDialogButton(
                label = "Post Hoc...",
                badge = if (postHocs.isNotEmpty()) "${postHocs.size}" else null,
                onClick = { activeSub = OneWaySub.POSTHOC },
                modifier = Modifier.weight(1f),
                testTag = "oneway_posthoc_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                onClick = { activeSub = OneWaySub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "oneway_options_btn"
            )
        }
    }

    when (activeSub) {
        OneWaySub.CONTRASTS -> {
            var dContrast by remember(contrastStr) { mutableStateOf(contrastStr) }
            val draftCoeffs = dContrast.split(',', ' ', ';').mapNotNull { it.toLocalizedDoubleOrNull() }
            val sumZero = if (draftCoeffs.isEmpty()) true else kotlin.math.abs(draftCoeffs.sum()) < 1e-4
            SpssSubDialog(
                title = "One-Way ANOVA: Contrasts",
                onDismiss = { activeSub = OneWaySub.NONE },
                onContinue = {
                    contrastStr = dContrast
                    activeSub = OneWaySub.NONE
                }
            ) {
                Text(
                    "Specify planned contrast coefficients across ordered factor levels (should sum to 0, e.g. -1, 0, 1 or 1, -0.5, -0.5):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = dContrast,
                    onValueChange = { dContrast = it },
                    label = { Text("Coefficients (comma or space separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (draftCoeffs.isNotEmpty()) {
                    Text(
                        text = "Coefficient sum = ${formatCleanDecimal(draftCoeffs.sum(), 3)}" + if (!sumZero) " (Note: Contrast sum must equal 0)" else " (Valid)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sumZero) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        OneWaySub.POSTHOC -> {
            var dPh by remember(postHocs) { mutableStateOf(postHocs) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            SpssSubDialog(
                title = "One-Way ANOVA: Post Hoc Multiple Comparisons",
                onDismiss = { activeSub = OneWaySub.NONE },
                onContinue = {
                    postHocs = dPh
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    activeSub = OneWaySub.NONE
                }
            ) {
                Text("Equal Variances Assumed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                PostHocMethod.entries.filter { it.equalVariancesAssumed }.forEach { m ->
                    DialogCheckboxRow(m.label, m in dPh) { checked ->
                        dPh = if (checked) dPh + m else dPh - m
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Equal Variances Not Assumed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                PostHocMethod.entries.filter { !it.equalVariancesAssumed }.forEach { m ->
                    DialogCheckboxRow(m.label, m in dPh) { checked ->
                        dPh = if (checked) dPh + m else dPh - m
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
            }
        }
        OneWaySub.OPTIONS -> {
            var dDesc by remember(includeDesc) { mutableStateOf(includeDesc) }
            var dHom by remember(includeHomog) { mutableStateOf(includeHomog) }
            var dWelch by remember(includeWelch) { mutableStateOf(includeWelch) }
            var dBf by remember(includeBrownForsythe) { mutableStateOf(includeBrownForsythe) }
            var dPlot by remember(includeMeansPlot) { mutableStateOf(includeMeansPlot) }
            var dListwise by remember(excludeListwise) { mutableStateOf(excludeListwise) }
            SpssSubDialog(
                title = "One-Way ANOVA: Options",
                onDismiss = { activeSub = OneWaySub.NONE },
                onContinue = {
                    includeDesc = dDesc
                    includeHomog = dHom
                    includeWelch = dWelch
                    includeBrownForsythe = dBf
                    includeMeansPlot = dPlot
                    excludeListwise = dListwise
                    activeSub = OneWaySub.NONE
                }
            ) {
                Text("Statistics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Descriptive", dDesc) { dDesc = it }
                DialogCheckboxRow("Homogeneity of variance test (Levene)", dHom) { dHom = it }
                DialogCheckboxRow("Brown-Forsythe", dBf) { dBf = it }
                DialogCheckboxRow("Welch", dWelch) { dWelch = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DialogCheckboxRow("Means plot", dPlot) { dPlot = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = false }) {
                    RadioButton(selected = !dListwise, onClick = { dListwise = false })
                    Text("Exclude cases analysis by analysis", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = true }) {
                    RadioButton(selected = dListwise, onClick = { dListwise = true })
                    Text("Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OneWaySub.NONE -> {}
    }
}

@Composable
fun GlmMultivariateDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, Double, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVars by remember { mutableStateOf(listOf<String>()) }
    var factorVar by remember { mutableStateOf<String?>(null) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incDesc by remember { mutableStateOf(true) }
    var incEta by remember { mutableStateOf(true) }
    var incPower by remember { mutableStateOf(true) }
    var incHom by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "GLM Multivariate (MANOVA)",
        subtitle = "Analyze > General Linear Model > Multivariate...",
        onDismiss = onDismiss,
        okEnabled = depVars.size >= 2 && factorVar != null,
        onOk = { onRun(depVars, factorVar!!, alpha, incDesc, incEta, incPower, incHom) },
        onPaste = {
            onPasteSyntax(
                "GLM ${depVars.joinToString(" ")} BY $factorVar\n  /METHOD=SSTYPE(3)\n  /PRINT=ETASQ OPOWER HOMOGENEITY\n  /CRITERIA=ALPHA(${String.format(Locale.US, "%.3f", alpha)})\n  /DESIGN=$factorVar."
            )
        },
        onReset = {
            depVars = emptyList(); factorVar = null
            alpha = options.defaultAlpha; incDesc = true; incEta = true; incPower = true; incHom = true
        }
    ) {
        Text("Select at least 2 Dependent Variables and 1 Fixed Factor:", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = depVars,
            targetTitle = "Dependent Variables (>=2):",
            onAdd = { depVars = depVars + it },
            onRemove = { depVars = depVars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector("Fixed Factor:", dataset.variables.filterNot { it.name in depVars }, factorVar) { factorVar = it }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "manova_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
        var dEta by remember(incEta) { mutableStateOf(incEta) }
        var dPow by remember(incPower) { mutableStateOf(incPower) }
        var dHom by remember(incHom) { mutableStateOf(incHom) }
        SpssSubDialog(
            title = "Multivariate: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                alpha = dAlpha; incDesc = dDesc; incEta = dEta; incPower = dPow; incHom = dHom
                showOptions = false
            }
        ) {
            DialogCheckboxRow("Descriptive statistics", dDesc) { dDesc = it }
            DialogCheckboxRow("Estimates of effect size (Partial Eta Squared)", dEta) { dEta = it }
            DialogCheckboxRow("Observed power", dPow) { dPow = it }
            DialogCheckboxRow("Homogeneity tests (Box's M & Levene)", dHom) { dHom = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun RepeatedMeasuresDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (String, List<String>, String?, Double, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var factorName by remember { mutableStateOf("Time") }
    var withinVars by remember { mutableStateOf(listOf<String>()) }
    var betweenFactor by remember { mutableStateOf<String?>(null) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incDesc by remember { mutableStateOf(true) }
    var incEta by remember { mutableStateOf(true) }
    var incPower by remember { mutableStateOf(true) }
    var incPairwise by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Repeated Measures ANOVA",
        subtitle = "Analyze > General Linear Model > Repeated Measures...",
        onDismiss = onDismiss,
        okEnabled = factorName.isNotBlank() && withinVars.size >= 2,
        onOk = { onRun(factorName.trim(), withinVars, betweenFactor, alpha, incDesc, incEta, incPower, incPairwise) },
        onPaste = {
            val byClause = if (betweenFactor != null) " BY $betweenFactor" else ""
            val bonf = if (incPairwise) "\n  /EMMEANS=TABLES(${factorName.trim()}) COMPARE ADJ(BONFERRONI)" else ""
            onPasteSyntax(
                "GLM ${withinVars.joinToString(" ")}$byClause\n  /WSFACTOR=${factorName.trim()} ${withinVars.size} Polynomial$bonf\n  /PRINT=DESCRIPTIVE ETASQ OPOWER\n  /CRITERIA=ALPHA(${String.format(Locale.US, "%.3f", alpha)})\n  /WSDESIGN=${factorName.trim()}."
            )
        },
        onReset = {
            factorName = "Time"; withinVars = emptyList(); betweenFactor = null
            alpha = options.defaultAlpha; incDesc = true; incEta = true; incPower = true; incPairwise = true
        }
    ) {
        OutlinedTextField(
            value = factorName,
            onValueChange = { factorName = it },
            label = { Text("Within-Subject Factor Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = withinVars,
            targetTitle = "Within-Subjects Variables (>=2):",
            onAdd = { withinVars = withinVars + it },
            onRemove = { withinVars = withinVars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Between-Subjects Factor (Optional):",
            variables = dataset.variables.filterNot { it.name in withinVars },
            selectedName = betweenFactor,
            allowNone = true
        ) { betweenFactor = it }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "rm_anova_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
        var dEta by remember(incEta) { mutableStateOf(incEta) }
        var dPow by remember(incPower) { mutableStateOf(incPower) }
        var dPair by remember(incPairwise) { mutableStateOf(incPairwise) }
        SpssSubDialog(
            title = "Repeated Measures: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                alpha = dAlpha; incDesc = dDesc; incEta = dEta; incPower = dPow; incPairwise = dPair
                showOptions = false
            }
        ) {
            DialogCheckboxRow("Descriptive statistics", dDesc) { dDesc = it }
            DialogCheckboxRow("Estimates of effect size (Partial Eta Squared)", dEta) { dEta = it }
            DialogCheckboxRow("Observed power", dPow) { dPow = it }
            DialogCheckboxRow("Compare main effects (Pairwise Bonferroni)", dPair) { dPair = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun MeansSubgroupsDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVars by remember { mutableStateOf(listOf<String>()) }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var includeAnova by remember { mutableStateOf(true) }
    var includeLinearity by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Means (Subgroup Comparison)",
        subtitle = "Analyze > Compare Means > Means...",
        onDismiss = onDismiss,
        okEnabled = depVars.isNotEmpty() && groupVar != null,
        onOk = { onRun(depVars, groupVar!!, alpha, includeAnova, includeLinearity) },
        onPaste = {
            val stats = buildList {
                if (includeAnova || includeLinearity) add("ANOVA")
                if (includeLinearity) add("LINEARITY")
            }
            val statLine = if (stats.isNotEmpty()) "\n  /STATISTICS=${stats.joinToString(" ")}" else ""
            onPasteSyntax("MEANS TABLES=${depVars.joinToString(" ")} BY $groupVar\n  /CELLS=MEAN COUNT STDDEV$statLine.")
        },
        onReset = {
            depVars = emptyList()
            groupVar = null
            alpha = options.defaultAlpha
            includeAnova = true
            includeLinearity = false
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = depVars,
            targetTitle = "Dependent List:",
            onAdd = { depVars = depVars + it },
            onRemove = { depVars = depVars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Independent List (Grouping Factor):",
            variables = dataset.variables.filterNot { it.name in depVars },
            selectedName = groupVar
        ) { groupVar = it }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = buildString {
                if (includeAnova) append("ANOVA")
                if (includeLinearity) append(if (isNotEmpty()) "+Lin" else "Lin")
                if (isNotEmpty()) append(" • ")
                append("α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}")
            },
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "means_subgroups_options_btn"
        )
    }

    if (showOptions) {
        var dAnova by remember(includeAnova) { mutableStateOf(includeAnova) }
        var dLin by remember(includeLinearity) { mutableStateOf(includeLinearity) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Means: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                includeAnova = dAnova
                includeLinearity = dLin
                alpha = dAlpha
                showOptions = false
            }
        ) {
            Text("Statistics for First Layer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("ANOVA table and Eta (R, R², Eta, Eta²)", dAnova) { dAnova = it }
            DialogCheckboxRow("Test for linearity (Linearity & Deviation from Linearity)", dLin) { dLin = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

