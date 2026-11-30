package com.example.ui.dialogs

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.CrosstabsCellsConfig
import com.example.engine.DescriptivesConfig
import com.example.engine.DescriptivesSortOrder
import com.example.engine.FreqSortOrder
import com.example.engine.FrequenciesChartConfig
import com.example.engine.FrequenciesChartType
import com.example.engine.FrequenciesStatsConfig
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.VariableDef

private enum class FreqSub { NONE, STATISTICS, CHARTS }
private enum class CrossSub { NONE, STATISTICS, CELLS }

@Composable
fun FrequenciesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, Boolean, FrequenciesStatsConfig, FrequenciesChartConfig) -> Unit,
    onPaste: (List<String>, Boolean, FrequenciesStatsConfig, FrequenciesChartConfig) -> Unit
) {
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var displayTables by remember { mutableStateOf(true) }
    var statsCfg by remember { mutableStateOf(FrequenciesStatsConfig()) }
    var chartCfg by remember { mutableStateOf(FrequenciesChartConfig()) }
    var activeSub by remember { mutableStateOf(FreqSub.NONE) }

    SpssDialogShell(
        title = "Frequencies",
        subtitle = "Analyze > Descriptive Statistics > Frequencies...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = { onRun(selectedVars, displayTables, statsCfg, chartCfg) },
        onPaste = { onPaste(selectedVars, displayTables, statsCfg, chartCfg) },
        onReset = {
            selectedVars = emptyList()
            displayTables = true
            statsCfg = FrequenciesStatsConfig()
            chartCfg = FrequenciesChartConfig()
        }
    ) {
        Text(
            "Select variables using the transfer arrows (▶ / ◀) or double-tap:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        MultiVariableTransferBox(
            availableVariables = dataset.variables,
            selectedNames = selectedVars,
            targetTitle = "Variable(s):",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { displayTables = !displayTables }
        ) {
            Checkbox(checked = displayTables, onCheckedChange = { displayTables = it })
            Text("Display frequency tables", style = MaterialTheme.typography.bodyMedium)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable {
                statsCfg = statsCfg.copy(createApaStyleTables = !statsCfg.createApaStyleTables)
            }
        ) {
            Checkbox(
                checked = statsCfg.createApaStyleTables,
                onCheckedChange = { statsCfg = statsCfg.copy(createApaStyleTables = it) }
            )
            Text("Create APA style tables", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpssSubDialogButton(
                label = "Statistics...",
                badge = if (statsCfg.anySelected) "On" else null,
                onClick = { activeSub = FreqSub.STATISTICS },
                modifier = Modifier.weight(1f),
                testTag = "freq_statistics_btn"
            )
            SpssSubDialogButton(
                label = "Charts...",
                badge = if (chartCfg.type != FrequenciesChartType.NONE) chartCfg.type.name else null,
                onClick = { activeSub = FreqSub.CHARTS },
                modifier = Modifier.weight(1f),
                testTag = "freq_charts_btn"
            )
        }
    }

    when (activeSub) {
        FreqSub.STATISTICS -> {
            var draft by remember(statsCfg) { mutableStateOf(statsCfg) }
            var pctStr by remember(statsCfg) { mutableStateOf(statsCfg.customPercentiles.joinToString(", ")) }
            var useCutPoints by remember(statsCfg) { mutableStateOf(statsCfg.cutPointsEqualGroups != null) }
            var cutPointsText by remember(statsCfg) { mutableStateOf((statsCfg.cutPointsEqualGroups ?: 10).toString()) }
            SpssSubDialog(
                title = "Frequencies: Statistics",
                onDismiss = { activeSub = FreqSub.NONE },
                onContinue = {
                    val customPcts = pctStr.split(',', ' ', ';')
                        .mapNotNull { com.example.model.toLocalizedDoubleOrNull(it) }
                        .filter { it > 0.0 && it < 100.0 }
                        .distinct()
                        .sorted()
                    val cutN = if (useCutPoints) {
                        com.example.model.toLocalizedIntOrNull(cutPointsText)?.coerceIn(2, 25) ?: 10
                    } else null
                    statsCfg = draft.copy(
                        customPercentiles = customPcts,
                        cutPointsEqualGroups = cutN
                    )
                    activeSub = FreqSub.NONE
                }
            ) {
                Text("Central Tendency", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Mean", draft.mean, Modifier.weight(1f)) { draft = draft.copy(mean = it) }
                    CheckOption("Median", draft.median, Modifier.weight(1f)) { draft = draft.copy(median = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Mode", draft.mode, Modifier.weight(1f)) { draft = draft.copy(mode = it) }
                    CheckOption("Sum", draft.sum, Modifier.weight(1f)) { draft = draft.copy(sum = it) }
                }
                CheckOption("Values are group midpoints", draft.valuesAreGroupMidpoints, Modifier.fillMaxWidth()) {
                    draft = draft.copy(valuesAreGroupMidpoints = it)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Dispersion & Distribution", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Std. deviation", draft.stdDev, Modifier.weight(1f)) { draft = draft.copy(stdDev = it) }
                    CheckOption("Variance", draft.variance, Modifier.weight(1f)) { draft = draft.copy(variance = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Minimum", draft.minimum, Modifier.weight(1f)) { draft = draft.copy(minimum = it) }
                    CheckOption("Maximum", draft.maximum, Modifier.weight(1f)) { draft = draft.copy(maximum = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Range", draft.range, Modifier.weight(1f)) { draft = draft.copy(range = it) }
                    CheckOption("S.E. mean", draft.seMean, Modifier.weight(1f)) { draft = draft.copy(seMean = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Skewness", draft.skewness, Modifier.weight(1f)) { draft = draft.copy(skewness = it) }
                    CheckOption("Kurtosis", draft.kurtosis, Modifier.weight(1f)) { draft = draft.copy(kurtosis = it) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Percentile Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                CheckOption("Quartiles (25th, 50th, 75th)", draft.quartiles, Modifier.fillMaxWidth()) { draft = draft.copy(quartiles = it) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CheckOption("Cut points for equal groups:", useCutPoints, Modifier.weight(1.3f)) { useCutPoints = it }
                    if (useCutPoints) {
                        OutlinedTextField(
                            value = cutPointsText,
                            onValueChange = { cutPointsText = it },
                            singleLine = true,
                            label = { Text("Groups") },
                            modifier = Modifier.weight(0.7f)
                        )
                    }
                }
                OutlinedTextField(
                    value = pctStr,
                    onValueChange = { pctStr = it },
                    label = { Text("Custom percentiles (e.g. 10, 90)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Table Sort Order", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FreqSortOrder.entries.forEach { ord ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { draft = draft.copy(sortOrder = ord) }) {
                        RadioButton(selected = draft.sortOrder == ord, onClick = { draft = draft.copy(sortOrder = ord) })
                        Text(ord.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        FreqSub.CHARTS -> {
            var draft by remember(chartCfg) { mutableStateOf(chartCfg) }
            SpssSubDialog(
                title = "Frequencies: Charts",
                onDismiss = { activeSub = FreqSub.NONE },
                onContinue = {
                    chartCfg = draft
                    activeSub = FreqSub.NONE
                }
            ) {
                Text("Chart Type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FrequenciesChartType.entries.forEach { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { draft = draft.copy(type = t) }
                    ) {
                        RadioButton(selected = draft.type == t, onClick = { draft = draft.copy(type = t) })
                        Text(
                            when (t) {
                                FrequenciesChartType.NONE -> "None"
                                FrequenciesChartType.BAR -> "Bar charts"
                                FrequenciesChartType.PIE -> "Pie charts"
                                FrequenciesChartType.HISTOGRAM -> "Histograms"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (draft.type == FrequenciesChartType.HISTOGRAM) {
                    CheckOption("Show normal curve on histogram", draft.showNormalCurve, Modifier.fillMaxWidth()) {
                        draft = draft.copy(showNormalCurve = it)
                    }
                } else if (draft.type == FrequenciesChartType.BAR || draft.type == FrequenciesChartType.PIE) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Chart Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { draft = draft.copy(usePercentages = false) }) {
                            RadioButton(selected = !draft.usePercentages, onClick = { draft = draft.copy(usePercentages = false) })
                            Text("Frequencies", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { draft = draft.copy(usePercentages = true) }) {
                            RadioButton(selected = draft.usePercentages, onClick = { draft = draft.copy(usePercentages = true) })
                            Text("Percentages", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        FreqSub.NONE -> {}
    }
}

@Composable
fun DescriptivesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, DescriptivesConfig) -> Unit,
    onPaste: (List<String>, DescriptivesConfig) -> Unit
) {
    val scaleVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var cfg by remember { mutableStateOf(DescriptivesConfig()) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Descriptives",
        subtitle = "Analyze > Descriptive Statistics > Descriptives...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = { onRun(selectedVars, cfg) },
        onPaste = { onPaste(selectedVars, cfg) },
        onReset = { selectedVars = emptyList(); cfg = DescriptivesConfig() }
    ) {
        MultiVariableTransferBox(
            availableVariables = scaleVars,
            selectedNames = selectedVars,
            targetTitle = "Variable(s):",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(8.dp))
        CheckOption(
            label = "Save standardized values as variables (Z-scores)",
            checked = cfg.saveZScores,
            modifier = Modifier.fillMaxWidth()
        ) { cfg = cfg.copy(saveZScores = it) }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "descriptives_options_btn"
        )
    }

    if (showOptions) {
        var draft by remember(cfg) { mutableStateOf(cfg) }
        SpssSubDialog(
            title = "Descriptives: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                cfg = draft
                showOptions = false
            }
        ) {
            Text("Statistics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                CheckOption("Mean", draft.mean, Modifier.weight(1f)) { draft = draft.copy(mean = it) }
                CheckOption("Sum", draft.sum, Modifier.weight(1f)) { draft = draft.copy(sum = it) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Dispersion", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                CheckOption("Std. deviation", draft.stdDev, Modifier.weight(1f)) { draft = draft.copy(stdDev = it) }
                CheckOption("Variance", draft.variance, Modifier.weight(1f)) { draft = draft.copy(variance = it) }
            }
            Row(Modifier.fillMaxWidth()) {
                CheckOption("Range", draft.range, Modifier.weight(1f)) { draft = draft.copy(range = it) }
                CheckOption("S.E. mean", draft.seMean, Modifier.weight(1f)) { draft = draft.copy(seMean = it) }
            }
            Row(Modifier.fillMaxWidth()) {
                CheckOption("Minimum", draft.minimum, Modifier.weight(1f)) { draft = draft.copy(minimum = it) }
                CheckOption("Maximum", draft.maximum, Modifier.weight(1f)) { draft = draft.copy(maximum = it) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Distribution", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                CheckOption("Kurtosis", draft.kurtosis, Modifier.weight(1f)) { draft = draft.copy(kurtosis = it) }
                CheckOption("Skewness", draft.skewness, Modifier.weight(1f)) { draft = draft.copy(skewness = it) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Display Order", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DescriptivesSortOrder.entries.forEach { ord ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { draft = draft.copy(sortOrder = ord) }) {
                    RadioButton(selected = draft.sortOrder == ord, onClick = { draft = draft.copy(sortOrder = ord) })
                    Text(ord.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun CrosstabsDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (String, String, String?, CrosstabsCellsConfig) -> Unit,
    onPaste: (String, String, String?, CrosstabsCellsConfig) -> Unit
) {
    var rowVar by remember { mutableStateOf<String?>(null) }
    var colVar by remember { mutableStateOf<String?>(null) }
    var layerVar by remember { mutableStateOf<String?>(null) }
    var activeSlot by remember { mutableIntStateOf(0) } // 0 = Row, 1 = Column, 2 = Layer
    var cellsCfg by remember(options.defaultAlpha) {
        mutableStateOf(CrosstabsCellsConfig(alpha = options.defaultAlpha))
    }
    var activeSub by remember { mutableStateOf(CrossSub.NONE) }

    SpssDialogShell(
        title = "Crosstabs",
        subtitle = "Analyze > Descriptive Statistics > Crosstabs...",
        onDismiss = onDismiss,
        okEnabled = rowVar != null && colVar != null,
        onOk = { onRun(rowVar!!, colVar!!, layerVar, cellsCfg) },
        onPaste = { onPaste(rowVar!!, colVar!!, layerVar, cellsCfg) },
        onReset = {
            rowVar = null; colVar = null; layerVar = null
            cellsCfg = CrosstabsCellsConfig(alpha = options.defaultAlpha)
        }
    ) {
        Text(
            "1. Tap a target box below, then tap a variable to assign:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            SlotPill("Row(s)", rowVar, activeSlot == 0, Modifier.weight(1f), { activeSlot = 0 }) { rowVar = null }
            SlotPill("Column(s)", colVar, activeSlot == 1, Modifier.weight(1f), { activeSlot = 1 }) { colVar = null }
            SlotPill("Layer 1", layerVar, activeSlot == 2, Modifier.weight(1f), { activeSlot = 2 }) { layerVar = null }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(4.dp)
        ) {
            dataset.variables.forEach { v: VariableDef ->
                VariableRowItem(v, selected = v.name == rowVar || v.name == colVar || v.name == layerVar) {
                    when (activeSlot) {
                        0 -> { rowVar = v.name; if (colVar == null) activeSlot = 1 }
                        1 -> { colVar = v.name; if (layerVar == null) activeSlot = 2 }
                        2 -> layerVar = v.name
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        CheckOption("Display clustered bar charts", cellsCfg.displayClusteredBarCharts, Modifier.fillMaxWidth()) {
            cellsCfg = cellsCfg.copy(displayClusteredBarCharts = it)
        }
        CheckOption("Suppress tables", cellsCfg.suppressTables, Modifier.fillMaxWidth()) {
            cellsCfg = cellsCfg.copy(suppressTables = it)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpssSubDialogButton(
                label = "Statistics...",
                onClick = { activeSub = CrossSub.STATISTICS },
                modifier = Modifier.weight(1f),
                testTag = "crosstabs_stats_btn"
            )
            SpssSubDialogButton(
                label = "Cells...",
                onClick = { activeSub = CrossSub.CELLS },
                modifier = Modifier.weight(1f),
                testTag = "crosstabs_cells_btn"
            )
        }
    }

    when (activeSub) {
        CrossSub.STATISTICS -> {
            var draft by remember(cellsCfg) { mutableStateOf(cellsCfg) }
            SpssSubDialog(
                title = "Crosstabs: Statistics",
                onDismiss = { activeSub = CrossSub.NONE },
                onContinue = {
                    cellsCfg = draft
                    activeSub = CrossSub.NONE
                }
            ) {
                CheckOption("Chi-square (Pearson, Likelihood Ratio, Linear-by-Linear)", draft.includeChiSquare, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeChiSquare = it)
                }
                CheckOption("Continuity Correction & Fisher's Exact (2x2 tables)", draft.includeContinuityAndFisher, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeContinuityAndFisher = it)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Nominal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Contingency coeff.", draft.includeContingency, Modifier.weight(1f)) { draft = draft.copy(includeContingency = it) }
                    CheckOption("Phi & Cramér's V", draft.includePhiCramer, Modifier.weight(1f)) { draft = draft.copy(includePhiCramer = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Lambda", draft.includeLambda, Modifier.weight(1f)) { draft = draft.copy(includeLambda = it) }
                    CheckOption("Uncertainty coeff.", draft.includeUncertaintyCoeff, Modifier.weight(1f)) { draft = draft.copy(includeUncertaintyCoeff = it) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Ordinal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Gamma", draft.includeGamma, Modifier.weight(1f)) { draft = draft.copy(includeGamma = it) }
                    CheckOption("Somers' d", draft.includeSomersD, Modifier.weight(1f)) { draft = draft.copy(includeSomersD = it) }
                }
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Kendall's tau-b", draft.includeKendallTauB, Modifier.weight(1f)) { draft = draft.copy(includeKendallTauB = it) }
                    CheckOption("Kendall's tau-c", draft.includeKendallTauC, Modifier.weight(1f)) { draft = draft.copy(includeKendallTauC = it) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Nominal by Interval & Rank", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Spearman correlation", draft.includeSpearman, Modifier.weight(1f)) { draft = draft.copy(includeSpearman = it) }
                    CheckOption("Eta", draft.includeEta, Modifier.weight(1f)) { draft = draft.copy(includeEta = it) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                CheckOption("Kappa (Cohen's Kappa agreement)", draft.includeKappa, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeKappa = it)
                }
                CheckOption("Risk (Odds Ratio & Relative Risk, 2x2)", draft.includeRisk, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeRisk = it)
                }
                CheckOption("McNemar (2x2 paired test)", draft.includeMcNemar, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeMcNemar = it)
                }
                CheckOption("Cochran's and Mantel-Haenszel statistics", draft.includeCochranMantelHaenszel, Modifier.fillMaxWidth()) {
                    draft = draft.copy(includeCochranMantelHaenszel = it)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = draft.alpha, onAlphaChange = { draft = draft.copy(alpha = it) }, showAsConfidence = false)
            }
        }
        CrossSub.CELLS -> {
            var draft by remember(cellsCfg) { mutableStateOf(cellsCfg) }
            var hideSmall by remember(cellsCfg) { mutableStateOf(cellsCfg.hideSmallCountsLessThan != null) }
            var hideThreshText by remember(cellsCfg) { mutableStateOf((cellsCfg.hideSmallCountsLessThan ?: 5).toString()) }
            SpssSubDialog(
                title = "Crosstabs: Cell Display",
                onDismiss = { activeSub = CrossSub.NONE },
                onContinue = {
                    val thresh = if (hideSmall) {
                        com.example.model.toLocalizedIntOrNull(hideThreshText)?.coerceIn(2, 1000) ?: 5
                    } else null
                    cellsCfg = draft.copy(hideSmallCountsLessThan = thresh)
                    activeSub = CrossSub.NONE
                }
            ) {
                Text("Counts", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    CheckOption("Observed", draft.observedCount, Modifier.weight(1f)) { draft = draft.copy(observedCount = it) }
                    CheckOption("Expected", draft.expectedCount, Modifier.weight(1f)) { draft = draft.copy(expectedCount = it) }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CheckOption("Hide small counts (< N):", hideSmall, Modifier.weight(1.3f)) { hideSmall = it }
                    if (hideSmall) {
                        OutlinedTextField(
                            value = hideThreshText,
                            onValueChange = { hideThreshText = it },
                            singleLine = true,
                            label = { Text("Less than") },
                            modifier = Modifier.weight(0.7f)
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Percentages", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                CheckOption("Row (% within Row)", draft.rowPercent, Modifier.fillMaxWidth()) { draft = draft.copy(rowPercent = it) }
                CheckOption("Column (% within Column)", draft.colPercent, Modifier.fillMaxWidth()) { draft = draft.copy(colPercent = it) }
                CheckOption("Total (% of Total)", draft.totalPercent, Modifier.fillMaxWidth()) { draft = draft.copy(totalPercent = it) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Residuals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                CheckOption("Unstandardized", draft.residualsUnstd, Modifier.fillMaxWidth()) { draft = draft.copy(residualsUnstd = it) }
                CheckOption("Standardized", draft.residualsStd, Modifier.fillMaxWidth()) { draft = draft.copy(residualsStd = it) }
                CheckOption("Adjusted standardized", draft.residualsAdjStd, Modifier.fillMaxWidth()) { draft = draft.copy(residualsAdjStd = it) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                CheckOption("Compare column proportions (z-tests, Bonferroni)", draft.compareColProps, Modifier.fillMaxWidth()) {
                    draft = draft.copy(compareColProps = it)
                }
                CheckOption("Create APA style table", draft.createApaStyleTable, Modifier.fillMaxWidth()) {
                    draft = draft.copy(createApaStyleTable = it)
                }
            }
        }
        CrossSub.NONE -> {}
    }
}

@Composable
private fun SlotPill(
    label: String,
    value: String?,
    active: Boolean,
    modifier: Modifier,
    onSelectSlot: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .border(
                if (active) 1.5.dp else 1.dp,
                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onSelectSlot)
    ) {
        Column(Modifier.padding(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value ?: "(tap var)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1)
            if (value != null) {
                Text("Clear", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.clickable(onClick = onClear))
            }
        }
    }
}

@Composable
fun CheckOption(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clickable { onCheckedChange(!checked) }
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
