package com.example.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.example.engine.FactorRotation
import com.example.engine.ReliabilityModel
import com.example.engine.TwoStepCriterion
import com.example.engine.TwoStepDistance
import com.example.model.AppOptions
import com.example.model.Dataset
import java.util.Locale

private enum class FactorSub { NONE, DESCRIPTIVES, EXTRACTION, ROTATION, SCORES, OPTIONS }

@Composable
fun ReliabilityDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, ReliabilityModel, Boolean, Boolean, Boolean, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var items by remember { mutableStateOf(listOf<String>()) }
    var model by remember { mutableStateOf(ReliabilityModel.ALPHA) }
    var scaleIfDeleted by remember { mutableStateOf(true) }
    var interItemCorr by remember { mutableStateOf(false) }
    var summaryItemStats by remember { mutableStateOf(true) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var includeIcc by remember { mutableStateOf(false) }
    var includeAnovaTable by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Reliability Analysis",
        subtitle = "Analyze > Scale > Reliability Analysis...",
        onDismiss = onDismiss,
        okEnabled = items.size >= 2,
        onOk = {
            onRun(items, model, scaleIfDeleted, interItemCorr, summaryItemStats, alpha, includeIcc, includeAnovaTable)
        },
        onPaste = {
            val summaryToks = buildList { if (scaleIfDeleted) add("TOTAL"); if (summaryItemStats) add("MEANS VARIANCE") }
            val statsToks = buildList { if (interItemCorr) add("CORR") }
            onPasteSyntax(
                "RELIABILITY\n  /VARIABLES=${items.joinToString(" ")}\n  /SCALE('ALL VARIABLES') ALL\n  /MODEL=${model.name}" +
                    (if (statsToks.isNotEmpty()) "\n  /STATISTICS=${statsToks.joinToString(" ")}" else "") +
                    (if (summaryToks.isNotEmpty()) "\n  /SUMMARY=${summaryToks.joinToString(" ")}" else "") +
                    (if (includeIcc) "\n  /ICC=MODEL(MIXED) TYPE(CONSISTENCY) CIN(${((1.0 - alpha) * 100.0).toInt()})" else "") +
                    "."
            )
        },
        onReset = {
            items = emptyList(); model = ReliabilityModel.ALPHA
            scaleIfDeleted = true; interItemCorr = false; summaryItemStats = true
            alpha = options.defaultAlpha; includeIcc = false; includeAnovaTable = false
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = items,
            targetTitle = "Items (>=2):",
            onAdd = { items = items + it },
            onRemove = { items = items - it }
        )
        Spacer(Modifier.height(8.dp))
        Text("Model:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ReliabilityModel.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { model = m }) {
                RadioButton(selected = model == m, onClick = { model = m })
                Text(m.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Statistics...",
            onClick = { showStats = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "reliability_statistics_btn"
        )
    }

    if (showStats) {
        var dSid by remember(scaleIfDeleted) { mutableStateOf(scaleIfDeleted) }
        var dIic by remember(interItemCorr) { mutableStateOf(interItemCorr) }
        var dSum by remember(summaryItemStats) { mutableStateOf(summaryItemStats) }
        var dAnova by remember(includeAnovaTable) { mutableStateOf(includeAnovaTable) }
        var dIcc by remember(includeIcc) { mutableStateOf(includeIcc) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Reliability Analysis: Statistics",
            onDismiss = { showStats = false },
            onContinue = {
                scaleIfDeleted = dSid; interItemCorr = dIic; summaryItemStats = dSum
                includeAnovaTable = dAnova; includeIcc = dIcc; alpha = dAlpha
                showStats = false
            }
        ) {
            Text("Descriptives for", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Scale if item deleted (Alpha if Deleted)", dSid) { dSid = it }
            DialogCheckboxRow("Inter-Item correlations matrix", dIic) { dIic = it }
            DialogCheckboxRow("Summary item statistics (Means / Variances)", dSum) { dSum = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("ANOVA & Intraclass Correlation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("ANOVA F-test table (Cochran/Friedman test)", dAnova) { dAnova = it }
            DialogCheckboxRow("Intraclass Correlation Coefficient (ICC)", dIcc) { dIcc = it }
            if (dIcc || dAnova) {
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
            }
        }
    }
}

@Composable
fun FactorAnalysisDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, Int?, FactorRotation, Double, Boolean, Boolean, Boolean, Boolean, Double, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var useFixed by remember { mutableStateOf(false) }
    var fixedCountStr by remember { mutableStateOf("2") }
    var eigenCutoffStr by remember { mutableStateOf("1.0") }
    var rotation by remember { mutableStateOf(FactorRotation.VARIMAX) }
    var suppressStr by remember { mutableStateOf("0.30") }
    var sortBySize by remember { mutableStateOf(true) }
    var screePlot by remember { mutableStateOf(true) }
    var incDesc by remember { mutableStateOf(false) }
    var incKmo by remember { mutableStateOf(true) }
    var saveScores by remember { mutableStateOf(false) }
    var activeSub by remember { mutableStateOf(FactorSub.NONE) }

    SpssDialogShell(
        title = "Factor Analysis (PCA & Rotation)",
        subtitle = "Analyze > Dimension Reduction > Factor...",
        onDismiss = onDismiss,
        okEnabled = vars.size >= 2,
        onOk = {
            val fixed = if (useFixed) com.example.model.toLocalizedIntOrNull(fixedCountStr)?.coerceIn(1, vars.size) else null
            val eigen = (com.example.model.toLocalizedDoubleOrNull(eigenCutoffStr) ?: 1.0).coerceAtLeast(0.01)
            val sup = com.example.model.toLocalizedDoubleOrNull(suppressStr)?.coerceIn(0.0, 0.99) ?: 0.0
            onRun(vars, fixed, rotation, sup, sortBySize, screePlot, incDesc, incKmo, eigen, saveScores)
        },
        onPaste = {
            val rotTok = when (rotation) {
                FactorRotation.NONE -> "NOROTATE"
                FactorRotation.VARIMAX -> "VARIMAX"
                FactorRotation.QUARTIMAX -> "QUARTIMAX"
                FactorRotation.EQUAMAX -> "EQUAMAX"
                FactorRotation.OBLIMIN -> "OBLIMIN"
                FactorRotation.PROMAX -> "PROMAX"
            }
            val printToks = buildList {
                if (incDesc) add("UNIVARIATE")
                add("INITIAL")
                if (incKmo) add("KMO")
                add("EXTRACTION")
                add("ROTATION")
            }.joinToString(" ")
            val saveLine = if (saveScores) "\n  /SAVE REG(ALL)" else ""
            val plotLine = if (screePlot) "\n  /PLOT EIGEN" else ""
            val eigVal = com.example.model.toLocalizedDoubleOrNull(eigenCutoffStr) ?: 1.0
            onPasteSyntax(
                "FACTOR\n  /VARIABLES ${vars.joinToString(" ")}\n  /PRINT $printToks$plotLine\n  /CRITERIA ${if (useFixed) "FACTORS(${com.example.model.toLocalizedIntOrNull(fixedCountStr) ?: 2})" else "MINEIGEN($eigVal)"}\n  /ROTATION $rotTok$saveLine."
            )
        },
        onReset = {
            vars = emptyList(); useFixed = false; fixedCountStr = "2"; eigenCutoffStr = "1.0"
            rotation = FactorRotation.VARIMAX; suppressStr = "0.30"
            sortBySize = true; screePlot = true; incDesc = false; incKmo = true; saveScores = false
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = vars,
            targetTitle = "Variables (>=2):",
            onAdd = { vars = vars + it },
            onRemove = { vars = vars - it }
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Descriptives...",
                onClick = { activeSub = FactorSub.DESCRIPTIVES },
                modifier = Modifier.weight(1f),
                testTag = "factor_descriptives_btn"
            )
            SpssSubDialogButton(
                label = "Extraction...",
                badge = if (useFixed) "F=${fixedCountStr}" else "λ>${eigenCutoffStr}",
                onClick = { activeSub = FactorSub.EXTRACTION },
                modifier = Modifier.weight(1f),
                testTag = "factor_extraction_btn"
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Rotation...",
                badge = rotation.name.take(4),
                onClick = { activeSub = FactorSub.ROTATION },
                modifier = Modifier.weight(1f),
                testTag = "factor_rotation_btn"
            )
            SpssSubDialogButton(
                label = "Scores...",
                badge = if (saveScores) "Save" else null,
                onClick = { activeSub = FactorSub.SCORES },
                modifier = Modifier.weight(1f),
                testTag = "factor_scores_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                onClick = { activeSub = FactorSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "factor_options_btn"
            )
        }
    }

    when (activeSub) {
        FactorSub.DESCRIPTIVES -> {
            var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
            var dKmo by remember(incKmo) { mutableStateOf(incKmo) }
            SpssSubDialog(
                title = "Factor Analysis: Descriptives",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    incDesc = dDesc; incKmo = dKmo
                    activeSub = FactorSub.NONE
                }
            ) {
                DialogCheckboxRow("Univariate descriptives (Mean, SD, Analysis N)", dDesc) { dDesc = it }
                DialogCheckboxRow("KMO and Bartlett's test of sphericity", dKmo) { dKmo = it }
            }
        }
        FactorSub.EXTRACTION -> {
            var dFixed by remember(useFixed) { mutableStateOf(useFixed) }
            var dFixedStr by remember(fixedCountStr) { mutableStateOf(fixedCountStr) }
            var dEigenStr by remember(eigenCutoffStr) { mutableStateOf(eigenCutoffStr) }
            var dScree by remember(screePlot) { mutableStateOf(screePlot) }
            SpssSubDialog(
                title = "Factor Analysis: Extraction",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    useFixed = dFixed; fixedCountStr = dFixedStr; eigenCutoffStr = dEigenStr; screePlot = dScree
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Extract", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dFixed = false }) {
                    RadioButton(selected = !dFixed, onClick = { dFixed = false })
                    Text("Based on Eigenvalue greater than:", style = MaterialTheme.typography.bodySmall)
                }
                if (!dFixed) {
                    OutlinedTextField(value = dEigenStr, onValueChange = { dEigenStr = it }, label = { Text("Eigenvalue cutoff (default 1.0)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dFixed = true }) {
                    RadioButton(selected = dFixed, onClick = { dFixed = true })
                    Text("Fixed number of factors:", style = MaterialTheme.typography.bodySmall)
                }
                if (dFixed) {
                    OutlinedTextField(value = dFixedStr, onValueChange = { dFixedStr = it }, label = { Text("Factors to extract") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DialogCheckboxRow("Display Scree plot", dScree) { dScree = it }
            }
        }
        FactorSub.ROTATION -> {
            var dRot by remember(rotation) { mutableStateOf(rotation) }
            SpssSubDialog(
                title = "Factor Analysis: Rotation",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    rotation = dRot
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Method", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FactorRotation.entries.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dRot = r }) {
                        RadioButton(selected = dRot == r, onClick = { dRot = r })
                        Text(r.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        FactorSub.SCORES -> {
            var dSave by remember(saveScores) { mutableStateOf(saveScores) }
            SpssSubDialog(
                title = "Factor Analysis: Factor Scores",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    saveScores = dSave
                    activeSub = FactorSub.NONE
                }
            ) {
                DialogCheckboxRow("Save as variables (Regression factor scores FAC1_1, ...)", dSave) { dSave = it }
            }
        }
        FactorSub.OPTIONS -> {
            var dSort by remember(sortBySize) { mutableStateOf(sortBySize) }
            var dSupStr by remember(suppressStr) { mutableStateOf(suppressStr) }
            SpssSubDialog(
                title = "Factor Analysis: Options",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    sortBySize = dSort; suppressStr = dSupStr
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Coefficient Display Format", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Sorted by size", dSort) { dSort = it }
                OutlinedTextField(
                    value = dSupStr,
                    onValueChange = { dSupStr = it },
                    label = { Text("Suppress small coefficients (absolute value below)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        FactorSub.NONE -> {}
    }
}

@Composable
fun KMeansClusterDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, Int, Int, Boolean, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var kStr by remember { mutableStateOf("3") }
    var maxIterStr by remember { mutableStateOf("25") }
    var showAnova by remember { mutableStateOf(true) }
    var showMembership by remember { mutableStateOf(false) }
    var saveClusterVar by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "K-Means Cluster Analysis",
        subtitle = "Analyze > Classify > K-Means Cluster...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty() && (com.example.model.toLocalizedIntOrNull(kStr) ?: 0) >= 2,
        onOk = {
            onRun(
                vars,
                (com.example.model.toLocalizedIntOrNull(kStr) ?: 3).coerceIn(2, 15),
                (com.example.model.toLocalizedIntOrNull(maxIterStr) ?: 25).coerceIn(1, 200),
                showAnova,
                showMembership,
                saveClusterVar
            )
        },
        onPaste = {
            onPasteSyntax("QUICK CLUSTER ${vars.joinToString(" ")}\n  /CRITERIA=CLUSTER(${com.example.model.toLocalizedIntOrNull(kStr) ?: 3}) MXITER(${com.example.model.toLocalizedIntOrNull(maxIterStr) ?: 25})\n  /PRINT ${if (showAnova) "ANOVA" else "INITIAL"}.")
        },
        onReset = { vars = emptyList(); kStr = "3"; maxIterStr = "25"; showAnova = true; showMembership = false; saveClusterVar = true }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = vars,
            onAdd = { vars = vars + it },
            onRemove = { vars = vars - it }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = kStr, onValueChange = { kStr = it }, label = { Text("Number of Clusters (k)") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = maxIterStr, onValueChange = { maxIterStr = it }, label = { Text("Max Iterations") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        DialogCheckboxRow("ANOVA table (variable F-values)", showAnova) { showAnova = it }
        DialogCheckboxRow("Cluster membership for each case", showMembership) { showMembership = it }
        DialogCheckboxRow("Save Cluster Membership as new variable (QCL_1)", saveClusterVar) { saveClusterVar = it }
    }
}

@Composable
fun TwoStepClusterDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, List<String>, TwoStepDistance, TwoStepCriterion, Boolean, Int, Int, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val contPool = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var contVars by remember { mutableStateOf(listOf<String>()) }
    var catVars by remember { mutableStateOf(listOf<String>()) }
    var distance by remember { mutableStateOf(TwoStepDistance.LOG_LIKELIHOOD) }
    var criterion by remember { mutableStateOf(TwoStepCriterion.BIC) }
    var autoClusters by remember { mutableStateOf(true) }
    var maxClustersStr by remember { mutableStateOf("6") }
    var fixedClustersStr by remember { mutableStateOf("3") }
    var saveVar by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }

    SpssDialogShell(
        title = "TwoStep Cluster Analysis",
        subtitle = "Analyze > Classify > TwoStep Cluster...",
        onDismiss = onDismiss,
        okEnabled = contVars.isNotEmpty() || catVars.isNotEmpty(),
        onOk = {
            onRun(
                contVars,
                catVars,
                distance,
                criterion,
                autoClusters,
                (com.example.model.toLocalizedIntOrNull(maxClustersStr) ?: 6).coerceIn(2, 15),
                (com.example.model.toLocalizedIntOrNull(fixedClustersStr) ?: 3).coerceIn(2, 15),
                saveVar
            )
        },
        onPaste = {
            val cClause = if (catVars.isNotEmpty()) "/CATEGORICAL=${catVars.joinToString(" ")} " else ""
            val nClause = if (contVars.isNotEmpty()) "/CONTINUOUS=${contVars.joinToString(" ")} " else ""
            onPasteSyntax("TWOSTEP CLUSTER\n  $cClause\n  $nClause\n  /CRITERIA CLUSTERS=${if (autoClusters) "AUTO(${com.example.model.toLocalizedIntOrNull(maxClustersStr) ?: 6})" else fixedClustersStr}.")
        },
        onReset = { contVars = emptyList(); catVars = emptyList(); distance = TwoStepDistance.LOG_LIKELIHOOD; criterion = TwoStepCriterion.BIC; autoClusters = true; maxClustersStr = "6"; fixedClustersStr = "3"; saveVar = true }
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Continuous") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Categorical") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Options") })
        }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> MultiVariableTransferBox(
                availableVariables = contPool.filterNot { it.name in catVars },
                selectedNames = contVars,
                targetTitle = "Continuous Variables:",
                onAdd = { contVars = contVars + it },
                onRemove = { contVars = contVars - it }
            )
            1 -> MultiVariableTransferBox(
                availableVariables = dataset.variables.filterNot { it.name in contVars },
                selectedNames = catVars,
                targetTitle = "Categorical Variables:",
                onAdd = { catVars = catVars + it },
                onRemove = { catVars = catVars - it }
            )
            else -> {
                Text("Distance Measure:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                TwoStepDistance.entries.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { distance = d }) {
                        RadioButton(selected = distance == d, onClick = { distance = d })
                        Text(d.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Clustering Criterion:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    TwoStepCriterion.entries.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { criterion = c }) {
                            RadioButton(selected = criterion == c, onClick = { criterion = c })
                            Text(c.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { autoClusters = true }) {
                    RadioButton(selected = autoClusters, onClick = { autoClusters = true })
                    Text("Determine automatically (max clusters):", style = MaterialTheme.typography.bodySmall)
                }
                if (autoClusters) {
                    OutlinedTextField(value = maxClustersStr, onValueChange = { maxClustersStr = it }, label = { Text("Max clusters") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { autoClusters = false }) {
                    RadioButton(selected = !autoClusters, onClick = { autoClusters = false })
                    Text("Fixed number of clusters:", style = MaterialTheme.typography.bodySmall)
                }
                if (!autoClusters) {
                    OutlinedTextField(value = fixedClustersStr, onValueChange = { fixedClustersStr = it }, label = { Text("Fixed clusters") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                DialogCheckboxRow("Save Cluster Membership variable (TSC_1)", saveVar) { saveVar = it }
            }
        }
    }
}
