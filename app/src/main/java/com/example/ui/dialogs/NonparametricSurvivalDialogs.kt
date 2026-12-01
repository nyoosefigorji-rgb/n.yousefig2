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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.platform.testTag
import com.example.engine.ExploreBoxplotMode
import com.example.engine.ExploreDisplayMode
import com.example.engine.ExploreSpreadLevelMode
import com.example.engine.ExploreTransformType
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.toLocalizedDoubleOrNull
import java.util.Locale

data class ExploreUiConfig(
    val depVars: List<String>,
    val factorVar: String?,
    val labelCasesVar: String?,
    val displayMode: ExploreDisplayMode,
    val includeDescriptives: Boolean,
    val confidenceLevel: Double,
    val includeMEstimators: Boolean,
    val includeOutliers: Boolean,
    val includePercentiles: Boolean,
    val boxplotMode: ExploreBoxplotMode,
    val includeStemAndLeaf: Boolean,
    val includeHistogram: Boolean,
    val includeNormality: Boolean,
    val spreadLevelMode: ExploreSpreadLevelMode,
    val spreadTransform: ExploreTransformType
)

private enum class ExploreSub { NONE, STATISTICS, PLOTS }

@Composable
fun ExploreDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (ExploreUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVars by remember { mutableStateOf(listOf<String>()) }
    var factorVar by remember { mutableStateOf<String?>(null) }
    var labelCasesVar by remember { mutableStateOf<String?>(null) }
    var displayMode by remember { mutableStateOf(ExploreDisplayMode.BOTH) }

    var incDesc by remember { mutableStateOf(true) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var incMEstimators by remember { mutableStateOf(false) }
    var incOutliers by remember { mutableStateOf(false) }
    var incPercentiles by remember { mutableStateOf(false) }

    var boxplotMode by remember { mutableStateOf(ExploreBoxplotMode.FACTOR_TOGETHER) }
    var incStem by remember { mutableStateOf(true) }
    var incHistogram by remember { mutableStateOf(false) }
    var incNorm by remember { mutableStateOf(false) }
    var spreadLevelMode by remember { mutableStateOf(ExploreSpreadLevelMode.NONE) }
    var spreadTransform by remember { mutableStateOf(ExploreTransformType.NATURAL_LOG) }

    var activeSub by remember { mutableStateOf(ExploreSub.NONE) }

    SpssDialogShell(
        title = "Explore",
        subtitle = "Analyze > Descriptive Statistics > Explore...",
        onDismiss = onDismiss,
        okEnabled = depVars.isNotEmpty(),
        onOk = {
            onRun(
                ExploreUiConfig(
                    depVars = depVars,
                    factorVar = factorVar,
                    labelCasesVar = labelCasesVar,
                    displayMode = displayMode,
                    includeDescriptives = incDesc,
                    confidenceLevel = ciLevel,
                    includeMEstimators = incMEstimators,
                    includeOutliers = incOutliers,
                    includePercentiles = incPercentiles,
                    boxplotMode = boxplotMode,
                    includeStemAndLeaf = incStem,
                    includeHistogram = incHistogram,
                    includeNormality = incNorm,
                    spreadLevelMode = spreadLevelMode,
                    spreadTransform = spreadTransform
                )
            )
        },
        onPaste = {
            val byClause = if (factorVar != null) " BY $factorVar" else ""
            val idClause = if (labelCasesVar != null) "\n  /ID=$labelCasesVar" else ""
            val statToks = buildList {
                if (incDesc) add("DESCRIPTIVES")
                if (incMEstimators) add("MESTIMATORS")
                if (incOutliers) add("EXTREME")
                if (incPercentiles) add("PERCENTILES")
            }.ifEmpty { listOf("NONE") }.joinToString(" ")
            val plotToks = buildList {
                when (boxplotMode) {
                    ExploreBoxplotMode.FACTOR_TOGETHER -> add("BOXPLOT")
                    ExploreBoxplotMode.DEPENDENTS_TOGETHER -> add("BOXPLOT")
                    ExploreBoxplotMode.NONE -> {}
                }
                if (incStem) add("STEMLEAF")
                if (incHistogram) add("HISTOGRAM")
                if (incNorm) add("NPPLOT")
                when (spreadLevelMode) {
                    ExploreSpreadLevelMode.POWER_ESTIMATION -> add("SPREADLEVEL")
                    ExploreSpreadLevelMode.TRANSFORMED -> add("SPREADLEVEL(${spreadTransform.syntaxKeyword})")
                    ExploreSpreadLevelMode.UNTRANSFORMED -> add("SPREADLEVEL(1)")
                    ExploreSpreadLevelMode.NONE -> {}
                }
            }.ifEmpty { listOf("NONE") }.joinToString(" ")
            onPasteSyntax(
                "EXAMINE VARIABLES=${depVars.joinToString(" ")}$byClause$idClause\n  /PLOT $plotToks\n  /STATISTICS $statToks\n  /CINTERVAL ${String.format(Locale.US, "%.1f", ciLevel * 100.0)}\n  /MISSING LISTWISE\n  /NOTOTAL."
            )
        },
        onReset = {
            depVars = emptyList(); factorVar = null; labelCasesVar = null
            displayMode = ExploreDisplayMode.BOTH
            incDesc = true; incNorm = false; incStem = true; incHistogram = false
            boxplotMode = ExploreBoxplotMode.FACTOR_TOGETHER
            ciLevel = 1.0 - options.defaultAlpha; incMEstimators = false; incOutliers = false; incPercentiles = false
            spreadLevelMode = ExploreSpreadLevelMode.NONE
            spreadTransform = ExploreTransformType.NATURAL_LOG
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
            label = "Factor List (Optional):",
            variables = dataset.variables.filterNot { it.name in depVars },
            selectedName = factorVar,
            allowNone = true
        ) { factorVar = it }
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector(
            label = "Label Cases by (Optional):",
            variables = dataset.variables.filterNot { it.name in depVars },
            selectedName = labelCasesVar,
            allowNone = true
        ) { labelCasesVar = it }
        Spacer(Modifier.height(8.dp))
        Text("Display", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ExploreDisplayMode.entries.forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { displayMode = mode }
                        .testTag("explore_display_${mode.name.lowercase(Locale.US)}")
                ) {
                    RadioButton(selected = displayMode == mode, onClick = { displayMode = mode })
                    Text(mode.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpssSubDialogButton(
                label = "Statistics...",
                badge = "${(ciLevel * 100.0).toInt()}%",
                enabled = displayMode != ExploreDisplayMode.PLOTS,
                onClick = { activeSub = ExploreSub.STATISTICS },
                modifier = Modifier.weight(1f),
                testTag = "explore_statistics_btn"
            )
            SpssSubDialogButton(
                label = "Plots...",
                enabled = displayMode != ExploreDisplayMode.STATISTICS,
                onClick = { activeSub = ExploreSub.PLOTS },
                modifier = Modifier.weight(1f),
                testTag = "explore_plots_btn"
            )
        }
    }

    when (activeSub) {
        ExploreSub.STATISTICS -> {
            var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
            var dM by remember(incMEstimators) { mutableStateOf(incMEstimators) }
            var dOut by remember(incOutliers) { mutableStateOf(incOutliers) }
            var dPct by remember(incPercentiles) { mutableStateOf(incPercentiles) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            SpssSubDialog(
                title = "Explore: Statistics",
                onDismiss = { activeSub = ExploreSub.NONE },
                onContinue = {
                    incDesc = dDesc; incMEstimators = dM; incOutliers = dOut; incPercentiles = dPct
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    activeSub = ExploreSub.NONE
                }
            ) {
                DialogCheckboxRow("Descriptives", dDesc) { dDesc = it }
                if (dDesc) {
                    SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                }
                DialogCheckboxRow("M-estimators", dM) { dM = it }
                DialogCheckboxRow("Outliers", dOut) { dOut = it }
                DialogCheckboxRow("Percentiles", dPct) { dPct = it }
            }
        }
        ExploreSub.PLOTS -> {
            var dBox by remember(boxplotMode) { mutableStateOf(boxplotMode) }
            var dStem by remember(incStem) { mutableStateOf(incStem) }
            var dHist by remember(incHistogram) { mutableStateOf(incHistogram) }
            var dNorm by remember(incNorm) { mutableStateOf(incNorm) }
            var dSpread by remember(spreadLevelMode) { mutableStateOf(spreadLevelMode) }
            var dTrans by remember(spreadTransform) { mutableStateOf(spreadTransform) }
            SpssSubDialog(
                title = "Explore: Plots",
                onDismiss = { activeSub = ExploreSub.NONE },
                onContinue = {
                    boxplotMode = dBox; incStem = dStem; incHistogram = dHist; incNorm = dNorm
                    spreadLevelMode = dSpread; spreadTransform = dTrans
                    activeSub = ExploreSub.NONE
                }
            ) {
                Text("Boxplots", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                ExploreBoxplotMode.entries.forEach { m ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { dBox = m }
                    ) {
                        RadioButton(selected = dBox == m, onClick = { dBox = m })
                        Text(m.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Descriptive", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                DialogCheckboxRow("Stem-and-leaf", dStem) { dStem = it }
                DialogCheckboxRow("Histogram", dHist) { dHist = it }
                DialogCheckboxRow("Normality plots with tests", dNorm) { dNorm = it }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Spread vs. Level with Levene Test", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                ExploreSpreadLevelMode.entries.forEach { sm ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { dSpread = sm }
                    ) {
                        RadioButton(selected = dSpread == sm, onClick = { dSpread = sm })
                        Text(sm.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (dSpread == ExploreSpreadLevelMode.TRANSFORMED) {
                    Text("Power transformation:", style = MaterialTheme.typography.labelSmall)
                    ExploreTransformType.entries.forEach { tr ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { dTrans = tr }
                        ) {
                            RadioButton(selected = dTrans == tr, onClick = { dTrans = tr })
                            Text(tr.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        ExploreSub.NONE -> {}
    }
}

@Composable
fun ProbabilityPlotsDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var isQQ by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "Normal P-P / Q-Q Probability Plots",
        subtitle = "Analyze > Descriptive Statistics > P-P / Q-Q Plots...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty(),
        onOk = { onRun(vars, isQQ) },
        onPaste = {
            onPasteSyntax("PPLOT\n  /VARIABLES=${vars.joinToString(" ")}\n  /TYPE=${if (isQQ) "Q-Q" else "P-P"}\n  /DIST=NORMAL.")
        },
        onReset = { vars = emptyList(); isQQ = true }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = vars,
            onAdd = { vars = vars + it },
            onRemove = { vars = vars - it }
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { isQQ = true }) {
                RadioButton(selected = isQQ, onClick = { isQQ = true })
                Text("Q-Q Plot", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { isQQ = false }) {
                RadioButton(selected = !isQQ, onClick = { isQQ = false })
                Text("P-P Plot", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun NonparamChiSquareDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, Map<String, Double>, Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var vars by remember { mutableStateOf(listOf<String>()) }
    var expectedEqual by remember { mutableStateOf(true) }
    var expectedValuesText by remember { mutableStateOf("") }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    fun buildExpectedMap(): Map<String, Double> {
        if (expectedEqual || expectedValuesText.isBlank() || vars.isEmpty()) return emptyMap()
        val rawTokens = expectedValuesText.split(',', ';', ' ').map { it.trim() }.filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return emptyMap()
        val keyedPairs = rawTokens.mapNotNull { tok ->
            val eqIdx = tok.indexOf('=')
            if (eqIdx > 0) {
                val k = tok.substring(0, eqIdx).trim()
                val v = tok.substring(eqIdx + 1).toLocalizedDoubleOrNull()
                if (k.isNotEmpty() && v != null && v > 0.0) k to v else null
            } else null
        }
        if (keyedPairs.size == rawTokens.size) {
            return keyedPairs.toMap()
        }
        val weights = rawTokens.mapNotNull { it.toLocalizedDoubleOrNull() }.filter { it > 0.0 }
        if (weights.isEmpty()) return emptyMap()
        val firstVar = dataset.getVariable(vars.first()) ?: return emptyMap()
        val uniqueKeys = LinkedHashSet<String>()
        for (row in dataset.activeCases()) {
            val raw = row[firstVar.name]
            if (!firstVar.isMissingValue(raw)) {
                uniqueKeys.add(raw.orEmpty().trim())
            }
        }
        val sortedKeys = if (firstVar.type.isNumericLike) {
            uniqueKeys.sortedWith(compareBy({ it.toLocalizedDoubleOrNull() ?: Double.MAX_VALUE }, { it }))
        } else {
            uniqueKeys.sorted()
        }
        val out = linkedMapOf<String, Double>()
        sortedKeys.forEachIndexed { idx, key ->
            if (idx < weights.size) out[key] = weights[idx]
        }
        return out
    }

    val expectedMap = remember(expectedEqual, expectedValuesText, vars, dataset) { buildExpectedMap() }
    val customValid = expectedEqual || expectedMap.isNotEmpty()

    SpssDialogShell(
        title = "Chi-Square Test (Goodness-of-Fit)",
        subtitle = "Analyze > Nonparametric Tests > Chi-Square...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty() && customValid,
        onOk = { onRun(vars, expectedMap, alpha) },
        onPaste = {
            val expLine = if (expectedEqual || expectedValuesText.isBlank()) "/EXPECTED=EQUAL."
            else "/EXPECTED=${expectedValuesText.trim().replace(',', ' ')}."
            onPasteSyntax("NPAR TESTS\n  /CHISQUARE=${vars.joinToString(" ")}\n  $expLine")
        },
        onReset = {
            vars = emptyList(); expectedEqual = true; expectedValuesText = ""
            alpha = options.defaultAlpha
        }
    ) {
        MultiVariableTransferBox(dataset.variables, vars, "Test Variable List:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(6.dp))
        Text("Expected Values:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { expectedEqual = true }) {
            RadioButton(selected = expectedEqual, onClick = { expectedEqual = true })
            Text("All categories equal", style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { expectedEqual = false }) {
            RadioButton(selected = !expectedEqual, onClick = { expectedEqual = false })
            Text("Values (ordered or category=weight):", style = MaterialTheme.typography.bodySmall)
        }
        if (!expectedEqual) {
            OutlinedTextField(
                value = expectedValuesText,
                onValueChange = { expectedValuesText = it },
                label = { Text("Expected weights (e.g. 1, 2, 1 or 1=0.25, 2=0.75)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Chi-Square Test: Options",
            onDismiss = { showOptions = false },
            onContinue = { alpha = dAlpha; showOptions = false }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun NonparamBinomialDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, Double?, Double, Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var useCutPoint by remember { mutableStateOf(false) }
    var cutStr by remember { mutableStateOf("0") }
    var propStr by remember { mutableStateOf("0.50") }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Binomial Test",
        subtitle = "Analyze > Nonparametric Tests > Binomial...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty() && (propStr.toLocalizedDoubleOrNull()?.let { it in 0.01..0.99 } == true),
        onOk = {
            val cut = if (useCutPoint) cutStr.toLocalizedDoubleOrNull() else null
            onRun(vars, cut, (propStr.toLocalizedDoubleOrNull() ?: 0.5).coerceIn(0.01, 0.99), alpha)
        },
        onPaste = { onPasteSyntax("NPAR TESTS\n  /BINOMIAL(${propStr.trim()})=${vars.joinToString(" ")}.") },
        onReset = { vars = emptyList(); useCutPoint = false; cutStr = "0"; propStr = "0.50"; alpha = options.defaultAlpha }
    ) {
        MultiVariableTransferBox(numVars, vars, "Test Variable List:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = propStr, onValueChange = { propStr = it }, label = { Text("Test Proportion (0.01 - 0.99)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        DialogCheckboxRow("Use numeric cut point instead of 2 distinct values", useCutPoint) { useCutPoint = it }
        if (useCutPoint) {
            OutlinedTextField(value = cutStr, onValueChange = { cutStr = it }, label = { Text("Cut point") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Binomial Test: Options",
            onDismiss = { showOptions = false },
            onContinue = { alpha = dAlpha; showOptions = false }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun NonparamRunsDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, Double?, Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var cutMode by remember { mutableStateOf("Median") }
    var customCut by remember { mutableStateOf("0") }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Runs Test",
        subtitle = "Analyze > Nonparametric Tests > Runs...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty() && (cutMode != "Custom" || customCut.toLocalizedDoubleOrNull() != null),
        onOk = { onRun(vars, cutMode, if (cutMode == "Custom") customCut.toLocalizedDoubleOrNull() else null, alpha) },
        onPaste = { onPasteSyntax("NPAR TESTS\n  /RUNS(${cutMode.uppercase()})=${vars.joinToString(" ")}.") },
        onReset = { vars = emptyList(); cutMode = "Median"; customCut = "0"; alpha = options.defaultAlpha }
    ) {
        MultiVariableTransferBox(numVars, vars, "Test Variable List:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        Text("Cut Point:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) {
            listOf("Median", "Mean", "Mode", "Custom").forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { cutMode = mode }) {
                    RadioButton(selected = cutMode == mode, onClick = { cutMode = mode })
                    Text(mode, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (cutMode == "Custom") {
            OutlinedTextField(value = customCut, onValueChange = { customCut = it }, label = { Text("Custom Cut Value") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Runs Test: Options",
            onDismiss = { showOptions = false },
            onContinue = { alpha = dAlpha; showOptions = false }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun NonparamKsDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var dist by remember { mutableStateOf("Normal") }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "One-Sample Kolmogorov-Smirnov Test",
        subtitle = "Analyze > Nonparametric Tests > 1-Sample K-S...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty(),
        onOk = { onRun(vars, dist, alpha) },
        onPaste = { onPasteSyntax("NPAR TESTS\n  /K-S(${dist.uppercase()})=${vars.joinToString(" ")}.") },
        onReset = { vars = emptyList(); dist = "Normal"; alpha = options.defaultAlpha }
    ) {
        MultiVariableTransferBox(numVars, vars, "Test Variable List:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        Text("Test Distribution:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        listOf(listOf("Normal", "Uniform"), listOf("Exponential", "Poisson")).forEach { pair ->
            Row(Modifier.fillMaxWidth()) {
                pair.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dist = d }) {
                        RadioButton(selected = dist == d, onClick = { dist = d })
                        Text(d, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showOptions) {
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "1-Sample K-S Test: Options",
            onDismiss = { showOptions = false },
            onContinue = { alpha = dAlpha; showOptions = false }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun Nonparam2IndepDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, String, String, Boolean, Boolean, Boolean, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var testVars by remember { mutableStateOf(listOf<String>()) }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var g1 by remember { mutableStateOf("1") }
    var g2 by remember { mutableStateOf("2") }
    var mw by remember { mutableStateOf(true) }
    var ks by remember { mutableStateOf(false) }
    var ww by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incQuartiles by remember { mutableStateOf(true) }
    var incEffectSize by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Two-Independent-Samples Tests",
        subtitle = "Analyze > Nonparametric Tests > 2 Independent Samples...",
        onDismiss = onDismiss,
        okEnabled = testVars.isNotEmpty() && groupVar != null && g1.isNotBlank() && g2.isNotBlank() && (mw || ks || ww),
        onOk = { onRun(testVars, groupVar!!, g1.trim(), g2.trim(), mw, ks, ww, alpha, incQuartiles, incEffectSize) },
        onPaste = {
            val statsLine = if (incQuartiles) "\n  /STATISTICS=QUARTILES" else ""
            onPasteSyntax("NPAR TESTS\n  /M-W=${testVars.joinToString(" ")} BY $groupVar(${g1.trim()} ${g2.trim()})$statsLine.")
        },
        onReset = {
            testVars = emptyList(); groupVar = null; g1 = "1"; g2 = "2"
            mw = true; ks = false; ww = false
            alpha = options.defaultAlpha; incQuartiles = true; incEffectSize = true
        }
    ) {
        MultiVariableTransferBox(numVars, testVars, "Test Variable List:", { testVars = testVars + it }, { testVars = testVars - it })
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector("Grouping Variable:", dataset.variables.filterNot { it.name in testVars }, groupVar) { groupVar = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = g1, onValueChange = { g1 = it }, label = { Text("Group 1") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = g2, onValueChange = { g2 = it }, label = { Text("Group 2") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        DialogCheckboxRow("Mann-Whitney U", mw) { mw = it }
        DialogCheckboxRow("Kolmogorov-Smirnov Z", ks) { ks = it }
        DialogCheckboxRow("Wald-Wolfowitz runs", ww) { ww = it }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "npar_2indep_options_btn"
        )
    }

    if (showOptions) {
        var dQ by remember(incQuartiles) { mutableStateOf(incQuartiles) }
        var dEs by remember(incEffectSize) { mutableStateOf(incEffectSize) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Two-Independent-Samples: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                incQuartiles = dQ; incEffectSize = dEs; alpha = dAlpha
                showOptions = false
            }
        ) {
            DialogCheckboxRow("Quartiles & Group Medians (25th, 50th, 75th)", dQ) { dQ = it }
            DialogCheckboxRow("Effect size r (z / √N)", dEs) { dEs = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun NonparamKIndepDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, String, Double?, Double?, Boolean, Boolean, Double, Boolean, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var testVars by remember { mutableStateOf(listOf<String>()) }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var minStr by remember { mutableStateOf("") }
    var maxStr by remember { mutableStateOf("") }
    var kw by remember { mutableStateOf(true) }
    var med by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incQuartiles by remember { mutableStateOf(true) }
    var incEffectSize by remember { mutableStateOf(true) }
    var incPostHoc by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Tests for Several Independent Samples",
        subtitle = "Analyze > Nonparametric Tests > K Independent Samples...",
        onDismiss = onDismiss,
        okEnabled = testVars.isNotEmpty() && groupVar != null && (kw || med),
        onOk = {
            onRun(
                testVars, groupVar!!, minStr.toLocalizedDoubleOrNull(), maxStr.toLocalizedDoubleOrNull(),
                kw, med, alpha, incQuartiles, incEffectSize, incPostHoc
            )
        },
        onPaste = { onPasteSyntax("NPAR TESTS\n  /K-W=${testVars.joinToString(" ")} BY $groupVar(${minStr.ifBlank { "1" }} ${maxStr.ifBlank { "5" }}).") },
        onReset = {
            testVars = emptyList(); groupVar = null; minStr = ""; maxStr = ""; kw = true; med = false
            alpha = options.defaultAlpha; incQuartiles = true; incEffectSize = true; incPostHoc = true
        }
    ) {
        MultiVariableTransferBox(numVars, testVars, "Test Variable List:", { testVars = testVars + it }, { testVars = testVars - it })
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector("Grouping Variable:", dataset.variables.filterNot { it.name in testVars }, groupVar) { groupVar = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = minStr, onValueChange = { minStr = it }, label = { Text("Range Min (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = maxStr, onValueChange = { maxStr = it }, label = { Text("Range Max (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        DialogCheckboxRow("Kruskal-Wallis H", kw) { kw = it }
        DialogCheckboxRow("Median test", med) { med = it }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "npar_kindep_options_btn"
        )
    }

    if (showOptions) {
        var dQ by remember(incQuartiles) { mutableStateOf(incQuartiles) }
        var dEs by remember(incEffectSize) { mutableStateOf(incEffectSize) }
        var dPh by remember(incPostHoc) { mutableStateOf(incPostHoc) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "K-Independent-Samples: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                incQuartiles = dQ; incEffectSize = dEs; incPostHoc = dPh; alpha = dAlpha
                showOptions = false
            }
        ) {
            DialogCheckboxRow("Quartiles & Group Medians", dQ) { dQ = it }
            DialogCheckboxRow("Effect size (Epsilon-squared / Eta-H squared)", dEs) { dEs = it }
            DialogCheckboxRow("Pairwise post-hoc comparisons (Dunn-Bonferroni)", dPh) { dPh = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun Nonparam2RelDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<Pair<String, String>>, Boolean, Boolean, Boolean, Double, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var var1 by remember { mutableStateOf<String?>(null) }
    var var2 by remember { mutableStateOf<String?>(null) }
    var pairs by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var wilcoxon by remember { mutableStateOf(true) }
    var sign by remember { mutableStateOf(false) }
    var mcnemar by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incEffectSize by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Two-Related-Samples Tests",
        subtitle = "Analyze > Nonparametric Tests > 2 Related Samples...",
        onDismiss = onDismiss,
        okEnabled = pairs.isNotEmpty() && (wilcoxon || sign || mcnemar),
        onOk = { onRun(pairs, wilcoxon, sign, mcnemar, alpha, incEffectSize) },
        onPaste = {
            onPasteSyntax("NPAR TESTS\n  /WILCOXON=${pairs.joinToString(" ") { it.first }} WITH ${pairs.joinToString(" ") { it.second }} (PAIRED).")
        },
        onReset = {
            var1 = null; var2 = null; pairs = emptyList()
            wilcoxon = true; sign = false; mcnemar = false
            alpha = options.defaultAlpha; incEffectSize = true
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { SingleVariableSelector("Variable 1:", numVars, var1) { var1 = it } }
            Column(Modifier.weight(1f)) { SingleVariableSelector("Variable 2:", numVars, var2) { var2 = it } }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { val a = var1; val b = var2; if (a != null && b != null && a != b) pairs = (pairs + (a to b)).distinct() },
                enabled = var1 != null && var2 != null && var1 != var2,
                modifier = Modifier.weight(1f)
            ) { Text("Add Pair") }
            OutlinedButton(onClick = { pairs = emptyList() }, enabled = pairs.isNotEmpty()) { Text("Clear") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 50.dp, max = 110.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)).padding(6.dp)) {
            if (pairs.isEmpty()) {
                item { Text("No pairs added.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(pairs) { (a, b) -> Text("$a — $b", style = MaterialTheme.typography.bodySmall) }
            }
        }
        DialogCheckboxRow("Wilcoxon Signed-Ranks", wilcoxon) { wilcoxon = it }
        DialogCheckboxRow("Sign test", sign) { sign = it }
        DialogCheckboxRow("McNemar test (binary 0/1 or 2-category)", mcnemar) { mcnemar = it }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "npar_2rel_options_btn"
        )
    }

    if (showOptions) {
        var dEs by remember(incEffectSize) { mutableStateOf(incEffectSize) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Two-Related-Samples: Options",
            onDismiss = { showOptions = false },
            onContinue = { incEffectSize = dEs; alpha = dAlpha; showOptions = false }
        ) {
            DialogCheckboxRow("Effect size (r = Z/√N & Matched Rank-Biserial)", dEs) { dEs = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun NonparamKRelDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, Boolean, Boolean, Boolean, Double, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var friedman by remember { mutableStateOf(true) }
    var kendallW by remember { mutableStateOf(false) }
    var cochranQ by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incPostHoc by remember { mutableStateOf(true) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Tests for Several Related Samples",
        subtitle = "Analyze > Nonparametric Tests > K Related Samples...",
        onDismiss = onDismiss,
        okEnabled = vars.size >= 2 && (friedman || kendallW || cochranQ),
        onOk = { onRun(vars, friedman, kendallW, cochranQ, alpha, incPostHoc) },
        onPaste = { onPasteSyntax("NPAR TESTS\n  /FRIEDMAN=${vars.joinToString(" ")}.") },
        onReset = {
            vars = emptyList(); friedman = true; kendallW = false; cochranQ = false
            alpha = options.defaultAlpha; incPostHoc = true
        }
    ) {
        MultiVariableTransferBox(numVars, vars, "Test Variables (>=2):", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(6.dp))
        DialogCheckboxRow("Friedman ANOVA", friedman) { friedman = it }
        DialogCheckboxRow("Kendall's W", kendallW) { kendallW = it }
        DialogCheckboxRow("Cochran's Q (dichotomous)", cochranQ) { cochranQ = it }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "npar_krel_options_btn"
        )
    }

    if (showOptions) {
        var dPh by remember(incPostHoc) { mutableStateOf(incPostHoc) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "K-Related-Samples: Options",
            onDismiss = { showOptions = false },
            onContinue = { incPostHoc = dPh; alpha = dAlpha; showOptions = false }
        ) {
            DialogCheckboxRow("Pairwise post-hoc comparisons (Friedman Bonferroni)", dPh) { dPh = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

@Composable
fun MultipleResponseDialog(
    dataset: Dataset,
    crosstabsMode: Boolean = false,
    onDismiss: () -> Unit,
    onRun: (String, List<String>, Boolean, String, Double, Double) -> Unit,
    onRunCrosstabs: (String, List<String>, Boolean, String, Double, Double, String) -> Unit = { _, _, _, _, _, _, _ -> },
    onPasteSyntax: (String) -> Unit = {}
) {
    var setName by remember { mutableStateOf("\$MultiResp") }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var dichMode by remember { mutableStateOf(true) }
    var countedVal by remember { mutableStateOf("1") }
    var catMin by remember { mutableStateOf("1") }
    var catMax by remember { mutableStateOf("10") }
    var groupVar by remember { mutableStateOf<String?>(null) }

    SpssDialogShell(
        title = if (crosstabsMode) "Multiple Response Crosstabs" else "Multiple Response Frequencies",
        subtitle = if (crosstabsMode) "Analyze > Multiple Response > Crosstabs..." else "Analyze > Multiple Response > Frequencies...",
        onDismiss = onDismiss,
        okEnabled = setName.isNotBlank() && vars.size >= 2 && (!crosstabsMode || groupVar != null),
        onOk = {
            val minC = catMin.toLocalizedDoubleOrNull() ?: 1.0
            val maxC = catMax.toLocalizedDoubleOrNull() ?: 10.0
            if (crosstabsMode && groupVar != null) {
                onRunCrosstabs(setName.trim(), vars, dichMode, countedVal.trim(), minC, maxC, groupVar!!)
            } else {
                onRun(setName.trim(), vars, dichMode, countedVal.trim(), minC, maxC)
            }
        },
        onPaste = {
            val cleanSet = setName.trim().let { if (it.startsWith("\$")) it else "\$$it" }
            val defClause = if (dichMode) "${vars.joinToString(" ")} ($countedVal)" else "${vars.joinToString(" ")} ($catMin,$catMax)"
            val cmdClause = if (crosstabsMode && groupVar != null) "/TABLES=$cleanSet BY $groupVar." else "/FREQUENCIES=$cleanSet."
            onPasteSyntax("MULT RESPONSE GROUPS=$cleanSet ($defClause)\n  $cmdClause")
        },
        onReset = {
            setName = "\$MultiResp"; vars = emptyList(); dichMode = true; countedVal = "1"
            catMin = "1"; catMax = "10"; groupVar = null
        }
    ) {
        OutlinedTextField(value = setName, onValueChange = { setName = it }, label = { Text("Multiple Response Set Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        MultiVariableTransferBox(dataset.variables, vars, "Variables in Set (>=2):", { vars = vars + it }, { vars = vars - it })
        if (crosstabsMode) {
            Spacer(Modifier.height(6.dp))
            SingleVariableSelector("Column Grouping Variable:", dataset.variables.filter { it.name !in vars }, groupVar) { groupVar = it }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dichMode = true }) {
                RadioButton(selected = dichMode, onClick = { dichMode = true })
                Text("Dichotomies", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dichMode = false }) {
                RadioButton(selected = !dichMode, onClick = { dichMode = false })
                Text("Categories", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (dichMode) {
            OutlinedTextField(value = countedVal, onValueChange = { countedVal = it }, label = { Text("Counted Value (e.g. 1 or Yes)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = catMin, onValueChange = { catMin = it }, label = { Text("Range Min") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = catMax, onValueChange = { catMax = it }, label = { Text("Range Max") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun KaplanMeierDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (String, String, String, String?, Double, Boolean, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var timeVar by remember { mutableStateOf<String?>(null) }
    var statusVar by remember { mutableStateOf<String?>(null) }
    var factorVar by remember { mutableStateOf<String?>(null) }
    var eventVal by remember { mutableStateOf("1") }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var includeLogRank by remember { mutableStateOf(true) }
    var includeBreslow by remember { mutableStateOf(true) }
    var includeTaroneWare by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Kaplan-Meier Survival Analysis",
        subtitle = "Analyze > Survival > Kaplan-Meier...",
        onDismiss = onDismiss,
        okEnabled = timeVar != null && statusVar != null && eventVal.isNotBlank(),
        onOk = {
            onRun(
                timeVar!!,
                statusVar!!,
                eventVal.trim(),
                factorVar,
                ciLevel,
                includeLogRank,
                includeBreslow,
                includeTaroneWare
            )
        },
        onPaste = {
            val byClause = if (factorVar != null) " BY $factorVar" else ""
            val tests = buildList {
                if (includeLogRank) add("LOGRANK")
                if (includeBreslow) add("BRESLOW")
                if (includeTaroneWare) add("TARONE")
            }
            val testLine = if (factorVar != null && tests.isNotEmpty()) "\n  /TEST=${tests.joinToString(" ")}" else ""
            onPasteSyntax("KM $timeVar$byClause\n  /STATUS=$statusVar EVENT(${eventVal.trim()})\n  /PLOT SURVIVAL$testLine.")
        },
        onReset = {
            timeVar = null; statusVar = null; factorVar = null; eventVal = "1"
            ciLevel = 1.0 - options.defaultAlpha
            includeLogRank = true; includeBreslow = true; includeTaroneWare = true
        }
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Time & Status") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Compare Factor") })
        }
        Spacer(Modifier.height(8.dp))
        if (tab == 0) {
            SingleVariableSelector("Time Variable:", numVars, timeVar) { timeVar = it }
            Spacer(Modifier.height(6.dp))
            SingleVariableSelector("Status Variable:", dataset.variables.filter { it.name != timeVar }, statusVar) { statusVar = it }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = eventVal, onValueChange = { eventVal = it }, label = { Text("Single Event Value (e.g. 1)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else {
            SingleVariableSelector("Factor Variable (Optional, for stratum comparison):", dataset.variables.filter { it.name != timeVar && it.name != statusVar }, factorVar, allowNone = true) { factorVar = it }
            Spacer(Modifier.height(8.dp))
            Text("Test Statistics (Compare Factor):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Log Rank (Mantel-Cox)", includeLogRank) { includeLogRank = it }
            DialogCheckboxRow("Breslow (Generalized Wilcoxon)", includeBreslow) { includeBreslow = it }
            DialogCheckboxRow("Tarone-Ware", includeTaroneWare) { includeTaroneWare = it }
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "${(ciLevel * 100.0).toInt()}%",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "kaplan_meier_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
        SpssSubDialog(
            title = "Kaplan-Meier: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                showOptions = false
            }
        ) {
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
        }
    }
}
