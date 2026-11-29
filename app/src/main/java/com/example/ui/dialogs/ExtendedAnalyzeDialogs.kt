package com.example.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.CurveModelType
import com.example.engine.DistanceMeasure
import com.example.engine.DistanceTarget
import com.example.engine.HierarchicalDistance
import com.example.engine.HierarchicalLinkage
import com.example.model.AppOptions
import com.example.model.Dataset

@Composable
fun RatioStatsDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (numeratorVar: String, denominatorVar: String, groupVar: String?, confidenceLevel: Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var numerator by remember { mutableStateOf<String?>(numVars.firstOrNull()?.name) }
    var denominator by remember { mutableStateOf<String?>(numVars.getOrNull(1)?.name) }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var alpha by remember { mutableDoubleStateOf(options.defaultAlpha) }

    SpssDialogShell(
        title = "Ratio Statistics",
        subtitle = "Analyze > Descriptive Statistics > Ratio...",
        onDismiss = onDismiss,
        okEnabled = numerator != null && denominator != null && numerator != denominator,
        onOk = { onRun(numerator!!, denominator!!, groupVar, 1.0 - alpha) },
        onPaste = {
            val grp = groupVar?.let { " BY $it" }.orEmpty()
            onPasteSyntax("RATIO STATISTICS ${numerator ?: ""} WITH ${denominator ?: ""}$grp.")
        },
        onReset = {
            numerator = numVars.firstOrNull()?.name
            denominator = numVars.getOrNull(1)?.name
            groupVar = null
            alpha = options.defaultAlpha
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleVariableSelector(
                label = "Numerator (Numeric):",
                variables = numVars,
                selectedName = numerator,
                onSelect = { numerator = it }
            )
            SingleVariableSelector(
                label = "Denominator (Positive Numeric):",
                variables = numVars,
                selectedName = denominator,
                onSelect = { denominator = it }
            )
            SingleVariableSelector(
                label = "Group Variable (Optional):",
                variables = dataset.variables,
                selectedName = groupVar,
                allowNone = true,
                onSelect = { groupVar = it }
            )
            HorizontalDivider()
            SpssAlphaCiSelector(
                alpha = alpha,
                onAlphaChange = { alpha = it },
                showAsConfidence = true
            )
        }
    }
}

@Composable
fun DistancesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (varNames: List<String>, target: DistanceTarget, measure: DistanceMeasure, standardizeZ: Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var target by remember { mutableStateOf(DistanceTarget.VARIABLES) }
    var measure by remember { mutableStateOf(DistanceMeasure.EUCLIDEAN) }
    var standardizeZ by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Distances",
        subtitle = "Analyze > Correlate > Distances...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.size >= 2,
        onOk = { onRun(selectedVars, target, measure, standardizeZ) },
        onPaste = {
            onPasteSyntax("PROXIMITIES ${selectedVars.joinToString(" ")} /VIEW=${target.name} /MEASURE=${measure.name}.")
        },
        onReset = {
            selectedVars = emptyList()
            target = DistanceTarget.VARIABLES
            measure = DistanceMeasure.EUCLIDEAN
            standardizeZ = false
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = selectedVars,
                targetTitle = "Variables (min 2):",
                onAdd = { v -> if (v !in selectedVars) selectedVars = selectedVars + v },
                onRemove = { v -> selectedVars = selectedVars - v }
            )
            HorizontalDivider()
            Text("Compute Distances:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            DistanceTarget.entries.forEach { tgt ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { target = tgt }) {
                    RadioButton(selected = target == tgt, onClick = { target = tgt })
                    Text(tgt.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Text("Measure:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            DistanceMeasure.entries.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { measure = m }) {
                    RadioButton(selected = measure == m, onClick = { measure = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            DialogCheckboxRow(
                label = "Standardize values to Z scores",
                checked = standardizeZ,
                modifier = Modifier.fillMaxWidth()
            ) { standardizeZ = it }
        }
    }
}

@Composable
fun CurveEstimationDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (depVarName: String, indepVarName: String?, models: Set<CurveModelType>, includePlot: Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(numVars.firstOrNull()?.name) }
    var indepVar by remember { mutableStateOf<String?>(numVars.getOrNull(1)?.name) }
    var selectedModels by remember {
        mutableStateOf(setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL))
    }
    var includePlot by remember { mutableStateOf(true) }

    SpssDialogShell(
        title = "Curve Estimation",
        subtitle = "Analyze > Regression > Curve Estimation...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && selectedModels.isNotEmpty(),
        onOk = { onRun(depVar!!, indepVar, selectedModels, includePlot) },
        onPaste = {
            val withPart = indepVar?.let { " WITH $it" }.orEmpty()
            onPasteSyntax("CURVEFIT /VARIABLES=${depVar ?: ""}$withPart /MODEL=${selectedModels.joinToString(" ") { it.name }}.")
        },
        onReset = {
            depVar = numVars.firstOrNull()?.name
            indepVar = numVars.getOrNull(1)?.name
            selectedModels = setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL)
            includePlot = true
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleVariableSelector(
                label = "Dependent Variable:",
                variables = numVars,
                selectedName = depVar,
                onSelect = { depVar = it }
            )
            SingleVariableSelector(
                label = "Independent Variable (Optional — leave empty for Case Time):",
                variables = numVars.filterNot { it.name == depVar },
                selectedName = indepVar,
                allowNone = true,
                onSelect = { indepVar = it }
            )
            HorizontalDivider()
            Text("Models:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            CurveModelType.entries.chunked(2).forEach { rowModels ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowModels.forEach { mdl ->
                        DialogCheckboxRow(
                            label = mdl.label,
                            checked = mdl in selectedModels,
                            modifier = Modifier.weight(1f)
                        ) { chk ->
                            selectedModels = if (chk) selectedModels + mdl else selectedModels - mdl
                        }
                    }
                    if (rowModels.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            DialogCheckboxRow(
                label = "Plot fitted models comparison chart",
                checked = includePlot,
                modifier = Modifier.fillMaxWidth()
            ) { includePlot = it }
        }
    }
}

@Composable
fun HierarchicalClusterDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (
        varNames: List<String>,
        numClusters: Int,
        linkage: HierarchicalLinkage,
        distance: HierarchicalDistance,
        standardizeZ: Boolean,
        saveClusterMembership: Boolean
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var numClustersStr by remember { mutableStateOf("3") }
    var linkage by remember { mutableStateOf(HierarchicalLinkage.BETWEEN_GROUPS) }
    var distance by remember { mutableStateOf(HierarchicalDistance.SQUARED_EUCLIDEAN) }
    var standardizeZ by remember { mutableStateOf(true) }
    var saveMembership by remember { mutableStateOf(false) }

    val kVal = com.example.model.toLocalizedIntOrNull(numClustersStr)?.coerceIn(2, 15) ?: 3

    SpssDialogShell(
        title = "Hierarchical Cluster Analysis",
        subtitle = "Analyze > Classify > Hierarchical Cluster...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = { onRun(selectedVars, kVal, linkage, distance, standardizeZ, saveMembership) },
        onPaste = {
            onPasteSyntax("CLUSTER ${selectedVars.joinToString(" ")} /METHOD=${linkage.name} /PRINT SCHEDULE CLUSTER($kVal).")
        },
        onReset = {
            selectedVars = emptyList()
            numClustersStr = "3"
            linkage = HierarchicalLinkage.BETWEEN_GROUPS
            distance = HierarchicalDistance.SQUARED_EUCLIDEAN
            standardizeZ = true
            saveMembership = false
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
            OutlinedTextField(
                value = numClustersStr,
                onValueChange = { numClustersStr = it },
                label = { Text("Single Solution: Number of Clusters (2–15)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("hcl_clusters_input")
            )
            HorizontalDivider()
            Text("Cluster Method (Linkage):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            HierarchicalLinkage.entries.forEach { lnk ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { linkage = lnk }) {
                    RadioButton(selected = linkage == lnk, onClick = { linkage = lnk })
                    Text(lnk.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Text("Measure:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            HierarchicalDistance.entries.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { distance = d }) {
                    RadioButton(selected = distance == d, onClick = { distance = d })
                    Text(d.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            DialogCheckboxRow(
                label = "Transform values to Z scores",
                checked = standardizeZ,
                modifier = Modifier.fillMaxWidth()
            ) { standardizeZ = it }
            DialogCheckboxRow(
                label = "Save cluster membership variable (HCL_$kVal)",
                checked = saveMembership,
                modifier = Modifier.fillMaxWidth()
            ) { saveMembership = it }
        }
    }
}

@Composable
fun LifeTablesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (timeVarName: String, statusVarName: String, eventValue: String, factorVarName: String?, intervalWidth: Double) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var timeVar by remember { mutableStateOf<String?>(numVars.firstOrNull()?.name) }
    var statusVar by remember { mutableStateOf<String?>(numVars.getOrNull(1)?.name) }
    var eventValue by remember { mutableStateOf("1") }
    var factorVar by remember { mutableStateOf<String?>(null) }
    var intervalWidthStr by remember { mutableStateOf("5") }
    val intervalWidth = com.example.model.toLocalizedDoubleOrNull(intervalWidthStr)?.coerceAtLeast(0.1) ?: 5.0

    SpssDialogShell(
        title = "Life Tables",
        subtitle = "Analyze > Survival > Life Tables...",
        onDismiss = onDismiss,
        okEnabled = timeVar != null && statusVar != null && eventValue.isNotBlank(),
        onOk = { onRun(timeVar!!, statusVar!!, eventValue.trim(), factorVar, intervalWidth) },
        onPaste = {
            val byPart = factorVar?.let { " /BY $it" }.orEmpty()
            onPasteSyntax("SURVIVAL TABLE=${timeVar ?: ""} /INTERVAL=THRU BY $intervalWidth /STATUS=${statusVar ?: ""}(${eventValue.trim()})$byPart.")
        },
        onReset = {
            timeVar = numVars.firstOrNull()?.name
            statusVar = numVars.getOrNull(1)?.name
            eventValue = "1"
            factorVar = null
            intervalWidthStr = "5"
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleVariableSelector("Time Variable:", numVars, timeVar) { timeVar = it }
            OutlinedTextField(
                value = intervalWidthStr,
                onValueChange = { intervalWidthStr = it },
                label = { Text("Display Time Intervals — Width (By):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("lifetables_width_input")
            )
            SingleVariableSelector("Status Variable:", dataset.variables, statusVar) { statusVar = it }
            OutlinedTextField(
                value = eventValue,
                onValueChange = { eventValue = it },
                label = { Text("Define Event Value (Single Value):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("lifetables_event_input")
            )
            SingleVariableSelector("Factor Variable (Optional):", dataset.variables, factorVar, allowNone = true) { factorVar = it }
        }
    }
}

@Composable
fun CoxRegressionDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        covariateNames: List<String>,
        confidenceLevel: Double
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var timeVar by remember { mutableStateOf<String?>(numVars.firstOrNull()?.name) }
    var statusVar by remember { mutableStateOf<String?>(numVars.getOrNull(1)?.name) }
    var eventValue by remember { mutableStateOf("1") }
    var covariates by remember { mutableStateOf<List<String>>(emptyList()) }
    var alpha by remember { mutableDoubleStateOf(options.defaultAlpha) }

    SpssDialogShell(
        title = "Cox Regression",
        subtitle = "Analyze > Survival > Cox Regression...",
        onDismiss = onDismiss,
        okEnabled = timeVar != null && statusVar != null && eventValue.isNotBlank() && covariates.isNotEmpty(),
        onOk = { onRun(timeVar!!, statusVar!!, eventValue.trim(), covariates, 1.0 - alpha) },
        onPaste = {
            onPasteSyntax("COXREG ${timeVar ?: ""} /STATUS=${statusVar ?: ""}(${eventValue.trim()}) /METHOD=ENTER ${covariates.joinToString(" ")}.")
        },
        onReset = {
            timeVar = numVars.firstOrNull()?.name
            statusVar = numVars.getOrNull(1)?.name
            eventValue = "1"
            covariates = emptyList()
            alpha = options.defaultAlpha
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleVariableSelector("Time Variable:", numVars, timeVar) { timeVar = it }
            SingleVariableSelector("Status Variable:", dataset.variables, statusVar) { statusVar = it }
            OutlinedTextField(
                value = eventValue,
                onValueChange = { eventValue = it },
                label = { Text("Define Event Value:") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("cox_event_input")
            )
            MultiVariableTransferBox(
                availableVariables = numVars.filterNot { it.name == timeVar || it.name == statusVar },
                selectedNames = covariates,
                targetTitle = "Covariates:",
                onAdd = { v -> if (v !in covariates) covariates = covariates + v },
                onRemove = { v -> covariates = covariates - v }
            )
            HorizontalDivider()
            SpssAlphaCiSelector(alpha = alpha, onAlphaChange = { alpha = it }, showAsConfidence = true)
        }
    }
}

@Composable
fun AutocorrelationsDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (varNames: List<String>, maxLag: Int, diffOrder: Int) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var maxLagStr by remember { mutableStateOf("16") }
    var diffOrder by remember { mutableStateOf(0) }
    val maxLag = com.example.model.toLocalizedIntOrNull(maxLagStr)?.coerceIn(1, 32) ?: 16

    SpssDialogShell(
        title = "Autocorrelations (ACF / PACF)",
        subtitle = "Analyze > Forecasting > Autocorrelations...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = { onRun(selectedVars, maxLag, diffOrder) },
        onPaste = {
            onPasteSyntax("ACF VARIABLES=${selectedVars.joinToString(" ")} /MXAUTO=$maxLag /DIFF=$diffOrder.")
        },
        onReset = {
            selectedVars = emptyList()
            maxLagStr = "16"
            diffOrder = 0
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = selectedVars,
                targetTitle = "Variables (Time Series):",
                onAdd = { v -> if (v !in selectedVars) selectedVars = selectedVars + v },
                onRemove = { v -> selectedVars = selectedVars - v }
            )
            OutlinedTextField(
                value = maxLagStr,
                onValueChange = { maxLagStr = it },
                label = { Text("Maximum Number of Lags (1–32):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("acf_max_lag")
            )
            Text("Transform (Differencing):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(0 to "None (0)", 1 to "Diff 1", 2 to "Diff 2").forEach { (ord, lbl) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { diffOrder = ord }) {
                        RadioButton(selected = diffOrder == ord, onClick = { diffOrder = ord })
                        Text(lbl, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun RocCurveDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (
        testVarNames: List<String>,
        stateVarName: String,
        positiveStateValue: String,
        largerMeansPositive: Boolean,
        confidenceLevel: Double,
        includeDiagonalRef: Boolean,
        includeCoordinatesTable: Boolean
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var testVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var stateVar by remember { mutableStateOf<String?>(dataset.variables.firstOrNull()?.name) }
    var posValue by remember { mutableStateOf("1") }
    var largerPositive by remember { mutableStateOf(true) }
    var diagRef by remember { mutableStateOf(true) }
    var coordsTable by remember { mutableStateOf(true) }
    var alpha by remember { mutableDoubleStateOf(options.defaultAlpha) }

    SpssDialogShell(
        title = "ROC Curve",
        subtitle = "Analyze > ROC Curve...",
        onDismiss = onDismiss,
        okEnabled = testVars.isNotEmpty() && stateVar != null && posValue.isNotBlank(),
        onOk = { onRun(testVars, stateVar!!, posValue.trim(), largerPositive, 1.0 - alpha, diagRef, coordsTable) },
        onPaste = {
            onPasteSyntax("ROC ${testVars.joinToString(" ")} BY ${stateVar ?: ""}(${posValue.trim()}) /PLOT=CURVE(REFERENCE).")
        },
        onReset = {
            testVars = emptyList()
            stateVar = dataset.variables.firstOrNull()?.name
            posValue = "1"
            largerPositive = true
            diagRef = true
            coordsTable = true
            alpha = options.defaultAlpha
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = testVars,
                targetTitle = "Test Variable(s):",
                onAdd = { v -> if (v !in testVars) testVars = testVars + v },
                onRemove = { v -> testVars = testVars - v }
            )
            SingleVariableSelector("State Variable:", dataset.variables, stateVar) { stateVar = it }
            OutlinedTextField(
                value = posValue,
                onValueChange = { posValue = it },
                label = { Text("Value of State Variable (Positive Class):") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("roc_state_value")
            )
            Text("Test Direction:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { largerPositive = true }) {
                    RadioButton(selected = largerPositive, onClick = { largerPositive = true })
                    Text("Larger test result = more positive", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { largerPositive = false }) {
                    RadioButton(selected = !largerPositive, onClick = { largerPositive = false })
                    Text("Smaller test result = more positive", style = MaterialTheme.typography.bodySmall)
                }
            }
            DialogCheckboxRow("With diagonal reference line", diagRef, Modifier.fillMaxWidth()) { diagRef = it }
            DialogCheckboxRow("Coordinate points of the ROC Curve", coordsTable, Modifier.fillMaxWidth()) { coordsTable = it }
            HorizontalDivider()
            SpssAlphaCiSelector(alpha = alpha, onAlphaChange = { alpha = it }, showAsConfidence = true)
        }
    }
}
