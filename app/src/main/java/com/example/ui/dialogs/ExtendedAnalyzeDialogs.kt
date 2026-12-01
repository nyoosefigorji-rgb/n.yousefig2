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
import com.example.engine.HierarchicalTransform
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

data class CurveEstimationUiConfig(
    val depVarName: String,
    val indepVarName: String?,
    val models: Set<CurveModelType>,
    val includePlot: Boolean = true,
    val includeConstant: Boolean = true,
    val displayAnovaTable: Boolean = false,
    val savePredicted: Boolean = false,
    val saveResiduals: Boolean = false
)

data class HierarchicalClusterUiConfig(
    val varNames: List<String>,
    val numClusters: Int = 3,
    val linkage: HierarchicalLinkage = HierarchicalLinkage.BETWEEN_GROUPS,
    val distance: HierarchicalDistance = HierarchicalDistance.SQUARED_EUCLIDEAN,
    val transformMode: HierarchicalTransform = HierarchicalTransform.Z_SCORES,
    val saveClusterMembership: Boolean = false,
    val clusterVariables: Boolean = false,
    val labelCasesVar: String? = null,
    val maxClustersRange: Int? = null,
    val includeDendrogram: Boolean = true,
    val includeIcicle: Boolean = true
)

@Composable
fun CurveEstimationDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (CurveEstimationUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(numVars.firstOrNull()?.name) }
    var indepVar by remember { mutableStateOf<String?>(numVars.getOrNull(1)?.name) }
    var selectedModels by remember {
        mutableStateOf(setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL))
    }
    var includePlot by remember { mutableStateOf(true) }
    var includeConstant by remember { mutableStateOf(true) }
    var displayAnova by remember { mutableStateOf(false) }
    var savePredicted by remember { mutableStateOf(false) }
    var saveResiduals by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Curve Estimation",
        subtitle = "Analyze > Regression > Curve Estimation...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && selectedModels.isNotEmpty(),
        onOk = {
            onRun(
                CurveEstimationUiConfig(
                    depVarName = depVar!!,
                    indepVarName = indepVar,
                    models = selectedModels,
                    includePlot = includePlot,
                    includeConstant = includeConstant,
                    displayAnovaTable = displayAnova,
                    savePredicted = savePredicted,
                    saveResiduals = saveResiduals
                )
            )
        },
        onPaste = {
            val withPart = indepVar?.let { " WITH $it" }.orEmpty()
            val constTok = if (includeConstant) " /CONSTANT" else " /NOCONSTANT"
            val printTok = if (displayAnova) " /PRINT=ANOVA" else ""
            val saveToks = buildList { if (savePredicted) add("PRED"); if (saveResiduals) add("RESID") }
            val saveLine = if (saveToks.isNotEmpty()) " /SAVE=${saveToks.joinToString(" ")}" else ""
            onPasteSyntax("CURVEFIT /VARIABLES=${depVar ?: ""}$withPart /MODEL=${selectedModels.joinToString(" ") { it.name }}$constTok$printTok$saveLine.")
        },
        onReset = {
            depVar = numVars.firstOrNull()?.name
            indepVar = numVars.getOrNull(1)?.name
            selectedModels = setOf(CurveModelType.LINEAR, CurveModelType.QUADRATIC, CurveModelType.EXPONENTIAL)
            includePlot = true; includeConstant = true; displayAnova = false
            savePredicted = false; saveResiduals = false
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            DialogCheckboxRow("Include constant in equation", includeConstant, Modifier.fillMaxWidth()) { includeConstant = it }
            DialogCheckboxRow("Plot models", includePlot, Modifier.fillMaxWidth()) { includePlot = it }
            DialogCheckboxRow("Display ANOVA table", displayAnova, Modifier.fillMaxWidth()) { displayAnova = it }
            SpssSubDialogButton(
                label = "Save...",
                badge = if (savePredicted || saveResiduals) "On" else null,
                onClick = { showSave = true },
                modifier = Modifier.fillMaxWidth(),
                testTag = "curve_est_save_btn"
            )
        }
    }

    if (showSave) {
        var dPred by remember(savePredicted) { mutableStateOf(savePredicted) }
        var dRes by remember(saveResiduals) { mutableStateOf(saveResiduals) }
        SpssSubDialog(
            title = "Curve Estimation: Save",
            onDismiss = { showSave = false },
            onContinue = {
                savePredicted = dPred; saveResiduals = dRes
                showSave = false
            }
        ) {
            Text("Save Variables (Best Model):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Predicted values (PRE_1)", dPred) { dPred = it }
            DialogCheckboxRow("Residuals (RES_1)", dRes) { dRes = it }
        }
    }
}

private enum class HclSub { NONE, STATISTICS, PLOTS, METHOD, SAVE }

@Composable
fun HierarchicalClusterDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (HierarchicalClusterUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf<List<String>>(emptyList()) }
    var clusterVariables by remember { mutableStateOf(false) }
    var labelCasesVar by remember { mutableStateOf<String?>(null) }
    var useRange by remember { mutableStateOf(false) }
    var numClustersStr by remember { mutableStateOf("3") }
    var maxClustersStr by remember { mutableStateOf("4") }
    var linkage by remember { mutableStateOf(HierarchicalLinkage.BETWEEN_GROUPS) }
    var distance by remember { mutableStateOf(HierarchicalDistance.SQUARED_EUCLIDEAN) }
    var transformMode by remember { mutableStateOf(HierarchicalTransform.Z_SCORES) }
    var saveMembership by remember { mutableStateOf(false) }
    var incDendrogram by remember { mutableStateOf(true) }
    var incIcicle by remember { mutableStateOf(true) }
    var activeSub by remember { mutableStateOf(HclSub.NONE) }

    val kVal = (com.example.model.toLocalizedIntOrNull(numClustersStr) ?: 3).coerceIn(2, 15)
    val kMax = if (useRange) (com.example.model.toLocalizedIntOrNull(maxClustersStr) ?: (kVal + 1)).coerceIn(kVal, 15) else null

    SpssDialogShell(
        title = "Hierarchical Cluster Analysis",
        subtitle = "Analyze > Classify > Hierarchical Cluster...",
        onDismiss = onDismiss,
        okEnabled = if (clusterVariables) selectedVars.size >= 3 else selectedVars.isNotEmpty(),
        onOk = {
            onRun(
                HierarchicalClusterUiConfig(
                    varNames = selectedVars,
                    numClusters = kVal,
                    linkage = linkage,
                    distance = distance,
                    transformMode = transformMode,
                    saveClusterMembership = saveMembership,
                    clusterVariables = clusterVariables,
                    labelCasesVar = labelCasesVar,
                    maxClustersRange = kMax,
                    includeDendrogram = incDendrogram,
                    includeIcicle = incIcicle
                )
            )
        },
        onPaste = {
            val clRange = if (kMax != null && kMax > kVal) "$kVal,$kMax" else "$kVal"
            val plotToks = buildList { if (incDendrogram) add("DENDROGRAM"); if (incIcicle) add("VICICLE") }.joinToString(" ").ifEmpty { "NONE" }
            val idLine = labelCasesVar?.let { " /ID=$it" }.orEmpty()
            val saveLine = if (saveMembership && !clusterVariables) " /SAVE=CLUSTER($clRange)" else ""
            onPasteSyntax("CLUSTER ${selectedVars.joinToString(" ")}$idLine /METHOD=${linkage.name} /MEASURE=${distance.name} /PRINT SCHEDULE CLUSTER($clRange) /PLOT=$plotToks$saveLine.")
        },
        onReset = {
            selectedVars = emptyList(); clusterVariables = false; labelCasesVar = null
            useRange = false; numClustersStr = "3"; maxClustersStr = "4"
            linkage = HierarchicalLinkage.BETWEEN_GROUPS
            distance = HierarchicalDistance.SQUARED_EUCLIDEAN
            transformMode = HierarchicalTransform.Z_SCORES
            saveMembership = false; incDendrogram = true; incIcicle = true
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = selectedVars,
                targetTitle = if (clusterVariables) "Variables (min 3):" else "Variable(s):",
                onAdd = { v -> if (v !in selectedVars) selectedVars = selectedVars + v },
                onRemove = { v -> selectedVars = selectedVars - v }
            )
            if (!clusterVariables) {
                SingleVariableSelector(
                    label = "Label Cases by (Optional):",
                    variables = dataset.variables.filterNot { it.name in selectedVars },
                    selectedName = labelCasesVar,
                    allowNone = true
                ) { labelCasesVar = it }
            }
            Text("Cluster:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { clusterVariables = false }) {
                    RadioButton(selected = !clusterVariables, onClick = { clusterVariables = false })
                    Text("Cases", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { clusterVariables = true }) {
                    RadioButton(selected = clusterVariables, onClick = { clusterVariables = true })
                    Text("Variables", style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SpssSubDialogButton(
                    label = "Statistics...",
                    badge = if (kMax != null) "$kVal–$kMax" else "$kVal",
                    onClick = { activeSub = HclSub.STATISTICS },
                    modifier = Modifier.weight(1f),
                    testTag = "hcl_stats_btn"
                )
                SpssSubDialogButton(
                    label = "Plots...",
                    badge = if (incDendrogram || incIcicle) "On" else "Off",
                    onClick = { activeSub = HclSub.PLOTS },
                    modifier = Modifier.weight(1f),
                    testTag = "hcl_plots_btn"
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SpssSubDialogButton(
                    label = "Method...",
                    badge = linkage.name.take(5),
                    onClick = { activeSub = HclSub.METHOD },
                    modifier = Modifier.weight(1f),
                    testTag = "hcl_method_btn"
                )
                SpssSubDialogButton(
                    label = "Save...",
                    badge = if (saveMembership && !clusterVariables) "On" else null,
                    onClick = { activeSub = HclSub.SAVE },
                    modifier = Modifier.weight(1f),
                    testTag = "hcl_save_btn"
                )
            }
        }
    }

    when (activeSub) {
        HclSub.STATISTICS -> {
            var dUseRange by remember(useRange) { mutableStateOf(useRange) }
            var dK by remember(numClustersStr) { mutableStateOf(numClustersStr) }
            var dKMax by remember(maxClustersStr) { mutableStateOf(maxClustersStr) }
            SpssSubDialog(
                title = "Hierarchical Cluster: Statistics",
                onDismiss = { activeSub = HclSub.NONE },
                onContinue = {
                    useRange = dUseRange; numClustersStr = dK; maxClustersStr = dKMax
                    activeSub = HclSub.NONE
                }
            ) {
                Text("Cluster Membership Solution:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dUseRange = false }) {
                    RadioButton(selected = !dUseRange, onClick = { dUseRange = false })
                    Text("Single solution", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dUseRange = true }) {
                    RadioButton(selected = dUseRange, onClick = { dUseRange = true })
                    Text("Range of solutions", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dK,
                        onValueChange = { dK = it },
                        label = { Text(if (dUseRange) "Minimum (2–15)" else "Number of clusters") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("hcl_clusters_input")
                    )
                    if (dUseRange) {
                        OutlinedTextField(
                            value = dKMax,
                            onValueChange = { dKMax = it },
                            label = { Text("Maximum (<=15)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        HclSub.PLOTS -> {
            var dDend by remember(incDendrogram) { mutableStateOf(incDendrogram) }
            var dIcic by remember(incIcicle) { mutableStateOf(incIcicle) }
            SpssSubDialog(
                title = "Hierarchical Cluster: Plots",
                onDismiss = { activeSub = HclSub.NONE },
                onContinue = {
                    incDendrogram = dDend; incIcicle = dIcic
                    activeSub = HclSub.NONE
                }
            ) {
                DialogCheckboxRow("Dendrogram", dDend) { dDend = it }
                DialogCheckboxRow("Icicle (Vertical Icicle)", dIcic) { dIcic = it }
            }
        }
        HclSub.METHOD -> {
            var dLnk by remember(linkage) { mutableStateOf(linkage) }
            var dDist by remember(distance) { mutableStateOf(distance) }
            var dTr by remember(transformMode) { mutableStateOf(transformMode) }
            SpssSubDialog(
                title = "Hierarchical Cluster: Method",
                onDismiss = { activeSub = HclSub.NONE },
                onContinue = {
                    linkage = dLnk; distance = dDist; transformMode = dTr
                    activeSub = HclSub.NONE
                }
            ) {
                Text("Cluster Method (Linkage):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                HierarchicalLinkage.entries.forEach { lnk ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dLnk = lnk }) {
                        RadioButton(selected = dLnk == lnk, onClick = { dLnk = lnk })
                        Text(lnk.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Measure:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                HierarchicalDistance.entries.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dDist = d }) {
                        RadioButton(selected = dDist == d, onClick = { dDist = d })
                        Text(d.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Transform Values (Standardize):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                HierarchicalTransform.entries.forEach { tr ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dTr = tr }) {
                        RadioButton(selected = dTr == tr, onClick = { dTr = tr })
                        Text(tr.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        HclSub.SAVE -> {
            var dSave by remember(saveMembership) { mutableStateOf(saveMembership) }
            SpssSubDialog(
                title = "Hierarchical Cluster: Save",
                onDismiss = { activeSub = HclSub.NONE },
                onContinue = {
                    saveMembership = dSave
                    activeSub = HclSub.NONE
                }
            ) {
                DialogCheckboxRow("Cluster membership (HCL_$kVal)", dSave) { dSave = it }
            }
        }
        HclSub.NONE -> {}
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
