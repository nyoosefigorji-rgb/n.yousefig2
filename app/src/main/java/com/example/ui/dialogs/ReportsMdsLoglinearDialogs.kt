package com.example.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import com.example.engine.CaseSummaryStat
import com.example.engine.GenLogDistribution
import com.example.engine.GenLogModelScope
import com.example.engine.HilogDesignScope
import com.example.engine.HilogModelBuilding
import com.example.engine.MdsConditionality
import com.example.engine.MdsCreateMeasure
import com.example.engine.MdsDistanceMode
import com.example.engine.MdsLevel
import com.example.engine.MdsShape
import com.example.engine.MdsTransformValues
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedIntOrNull
import java.util.Locale

private enum class CaseSumSub { NONE, STATISTICS }
private enum class MdsSub { NONE, MODEL, OPTIONS }
private enum class HilogSub { NONE, DEFINE_RANGE, MODEL, OPTIONS }
private enum class GenLogSub { NONE, MODEL, OPTIONS, SAVE }

data class CaseSummariesUiConfig(
    val varNames: List<String>,
    val groupingVarNames: List<String> = emptyList(),
    val displayCases: Boolean = true,
    val limitCases: Boolean = true,
    val maxCasesLimit: Int = 100,
    val showOnlyValidCases: Boolean = false,
    val showCaseNumbers: Boolean = true,
    val selectedStats: Set<CaseSummaryStat> = setOf(
        CaseSummaryStat.N,
        CaseSummaryStat.MEAN,
        CaseSummaryStat.STD_DEV,
        CaseSummaryStat.MEDIAN,
        CaseSummaryStat.MIN,
        CaseSummaryStat.MAX
    )
)

data class MdsAlscalUiConfig(
    val varNames: List<String>,
    val distanceMode: MdsDistanceMode = MdsDistanceMode.CREATE_FROM_DATA,
    val shape: MdsShape = MdsShape.SQUARE_SYMMETRIC,
    val level: MdsLevel = MdsLevel.ORDINAL,
    val conditionality: MdsConditionality = MdsConditionality.MATRIX,
    val createMeasure: MdsCreateMeasure = MdsCreateMeasure.EUCLIDEAN,
    val transformValues: MdsTransformValues = MdsTransformValues.NONE,
    val createBetweenVariables: Boolean = true,
    val minkP: Double = 2.0,
    val minDimensions: Int = 2,
    val maxDimensions: Int = 2,
    val sStressConvergence: Double = 0.001,
    val minSStress: Double = 0.005,
    val maxIterations: Int = 30,
    val includeGroupPlot: Boolean = true,
    val includeDataMatrix: Boolean = false,
    val includeModelSummary: Boolean = true
)

data class HiloglinearUiConfig(
    val factorVarNames: List<String>,
    val factorBounds: Map<String, Pair<Double?, Double?>> = emptyMap(),
    val modelBuilding: HilogModelBuilding = HilogModelBuilding.BACKWARD,
    val designScope: HilogDesignScope = HilogDesignScope.SATURATED,
    val pRemoval: Double = 0.05,
    val maxSteps: Int = 20,
    val maxIterations: Int = 20,
    val deltaForSaturated: Double = 0.5,
    val showFrequencies: Boolean = true,
    val showResiduals: Boolean = true,
    val showParameters: Boolean = true,
    val showAssociationTable: Boolean = true
)

data class GeneralLoglinearUiConfig(
    val isLogitMode: Boolean,
    val dependentVarName: String? = null,
    val factorVarNames: List<String>,
    val covariateVarNames: List<String> = emptyList(),
    val distribution: GenLogDistribution = GenLogDistribution.POISSON,
    val modelScope: GenLogModelScope = GenLogModelScope.MAIN_EFFECTS,
    val confidenceLevel: Double = 0.95,
    val showFrequencies: Boolean = true,
    val showResiduals: Boolean = true,
    val showEstimates: Boolean = true,
    val includeNormalQQPlot: Boolean = true,
    val includeDetrendedQQPlot: Boolean = false,
    val saveResiduals: Boolean = false
)

@Composable
fun CaseSummariesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (CaseSummariesUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var groupingVars by remember { mutableStateOf(listOf<String>()) }
    var displayCases by remember { mutableStateOf(true) }
    var limitCases by remember { mutableStateOf(true) }
    var maxCasesStr by remember { mutableStateOf("100") }
    var showOnlyValid by remember { mutableStateOf(false) }
    var showCaseNum by remember { mutableStateOf(true) }
    var selectedStats by remember {
        mutableStateOf(
            setOf(
                CaseSummaryStat.N,
                CaseSummaryStat.MEAN,
                CaseSummaryStat.STD_DEV,
                CaseSummaryStat.MEDIAN,
                CaseSummaryStat.MIN,
                CaseSummaryStat.MAX
            )
        )
    }
    var activeSub by remember { mutableStateOf(CaseSumSub.NONE) }
    val limitVal = (maxCasesStr.toLocalizedIntOrNull() ?: 100).coerceIn(1, 5000)

    SpssDialogShell(
        title = "Summarize Cases",
        subtitle = "Analyze > Reports > Case Summaries...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty(),
        onOk = {
            onRun(
                CaseSummariesUiConfig(
                    varNames = selectedVars,
                    groupingVarNames = groupingVars,
                    displayCases = displayCases,
                    limitCases = limitCases,
                    maxCasesLimit = limitVal,
                    showOnlyValidCases = showOnlyValid,
                    showCaseNumbers = showCaseNum,
                    selectedStats = selectedStats
                )
            )
        },
        onPaste = {
            val byClause = if (groupingVars.isNotEmpty()) " BY ${groupingVars.joinToString(" ")}" else ""
            val fmtList = buildList {
                if (displayCases) add("LIST") else add("NOLIST")
                if (limitCases && displayCases) add("LIMIT($limitVal)")
                if (showOnlyValid) add("VALIDLIST") else add("TOTAL")
                if (showCaseNum) add("CASENUM")
            }.joinToString(" ")
            val cells = selectedStats.joinToString(" ") { it.syntaxKeyword }.ifEmpty { "NONE" }
            onPasteSyntax(
                "SUMMARIZE\n  /TABLES=${selectedVars.joinToString(" ")}$byClause\n  /FORMAT=$fmtList\n  /CELLS=$cells."
            )
        },
        onReset = {
            selectedVars = emptyList()
            groupingVars = emptyList()
            displayCases = true
            limitCases = true
            maxCasesStr = "100"
            showOnlyValid = false
            showCaseNum = true
            selectedStats = setOf(
                CaseSummaryStat.N,
                CaseSummaryStat.MEAN,
                CaseSummaryStat.STD_DEV,
                CaseSummaryStat.MEDIAN,
                CaseSummaryStat.MIN,
                CaseSummaryStat.MAX
            )
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = dataset.variables.filter { it.name !in groupingVars },
            selectedNames = selectedVars,
            targetTitle = "Variables:",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = dataset.variables.filter { it.name !in selectedVars },
            selectedNames = groupingVars,
            targetTitle = "Grouping Variable(s) (optional):",
            onAdd = { groupingVars = groupingVars + it },
            onRemove = { groupingVars = groupingVars - it }
        )
        Spacer(Modifier.height(8.dp))
        DialogCheckboxRow("Display cases", displayCases, Modifier.testTag("cs_display_cases")) {
            displayCases = it
        }
        if (displayCases) {
            DialogCheckboxRow("Limit cases to first:", limitCases, Modifier.testTag("cs_limit_cases")) {
                limitCases = it
            }
            if (limitCases) {
                OutlinedTextField(
                    value = maxCasesStr,
                    onValueChange = { maxCasesStr = it },
                    label = { Text("Maximum number of cases") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cs_limit_input")
                )
            }
            DialogCheckboxRow("Show only valid cases", showOnlyValid) { showOnlyValid = it }
            DialogCheckboxRow("Show case numbers", showCaseNum) { showCaseNum = it }
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Statistics...",
            badge = "${selectedStats.size}",
            onClick = { activeSub = CaseSumSub.STATISTICS },
            modifier = Modifier.fillMaxWidth(),
            testTag = "case_summaries_stats_btn"
        )
    }

    if (activeSub == CaseSumSub.STATISTICS) {
        var draftStats by remember(selectedStats) { mutableStateOf(selectedStats) }
        SpssSubDialog(
            title = "Summary Report: Statistics",
            onDismiss = { activeSub = CaseSumSub.NONE },
            onContinue = {
                selectedStats = draftStats
                activeSub = CaseSumSub.NONE
            }
        ) {
            Text("Cell Statistics:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            CaseSummaryStat.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { st ->
                        DialogCheckboxRow(st.label, st in draftStats, Modifier.weight(1f)) { chk ->
                            draftStats = if (chk) draftStats + st else draftStats - st
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun MdsAlscalDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (MdsAlscalUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var distanceMode by remember { mutableStateOf(MdsDistanceMode.CREATE_FROM_DATA) }
    var shape by remember { mutableStateOf(MdsShape.SQUARE_SYMMETRIC) }
    var createMeasure by remember { mutableStateOf(MdsCreateMeasure.EUCLIDEAN) }
    var transformValues by remember { mutableStateOf(MdsTransformValues.NONE) }
    var createBetweenVars by remember { mutableStateOf(true) }
    var minkPStr by remember { mutableStateOf("2") }

    var level by remember { mutableStateOf(MdsLevel.ORDINAL) }
    var conditionality by remember { mutableStateOf(MdsConditionality.MATRIX) }
    var minDimStr by remember { mutableStateOf("2") }
    var maxDimStr by remember { mutableStateOf("2") }

    var convStr by remember { mutableStateOf("0.001") }
    var minStressStr by remember { mutableStateOf("0.005") }
    var maxIterStr by remember { mutableStateOf("30") }
    var incGroupPlot by remember { mutableStateOf(true) }
    var incDataMatrix by remember { mutableStateOf(false) }
    var incModelSummary by remember { mutableStateOf(true) }

    var activeSub by remember { mutableStateOf(MdsSub.NONE) }

    val minkP = (minkPStr.toLocalizedDoubleOrNull() ?: 2.0).coerceIn(1.0, 10.0)
    val dMin = (minDimStr.toLocalizedIntOrNull() ?: 2).coerceIn(1, 3)
    val dMax = (maxDimStr.toLocalizedIntOrNull() ?: 2).coerceIn(dMin, 3)
    val conv = (convStr.toLocalizedDoubleOrNull() ?: 0.001).coerceIn(1e-6, 0.1)
    val minStress = (minStressStr.toLocalizedDoubleOrNull() ?: 0.005).coerceIn(1e-6, 0.2)
    val maxIter = (maxIterStr.toLocalizedIntOrNull() ?: 30).coerceIn(5, 200)

    val isValid = if (distanceMode == MdsDistanceMode.DATA_ARE_DISTANCES) selectedVars.size >= 3 else selectedVars.size >= 2

    SpssDialogShell(
        title = "Multidimensional Scaling (ALSCAL)",
        subtitle = "Analyze > Scale > Multidimensional Scaling (ALSCAL)...",
        onDismiss = onDismiss,
        okEnabled = isValid,
        onOk = {
            onRun(
                MdsAlscalUiConfig(
                    varNames = selectedVars,
                    distanceMode = distanceMode,
                    shape = shape,
                    level = level,
                    conditionality = conditionality,
                    createMeasure = createMeasure,
                    transformValues = transformValues,
                    createBetweenVariables = createBetweenVars,
                    minkP = minkP,
                    minDimensions = dMin,
                    maxDimensions = dMax,
                    sStressConvergence = conv,
                    minSStress = minStress,
                    maxIterations = maxIter,
                    includeGroupPlot = incGroupPlot,
                    includeDataMatrix = incDataMatrix,
                    includeModelSummary = incModelSummary
                )
            )
        },
        onPaste = {
            val shapeTok = shape.syntaxKeyword
            val critLine = "/CRITERIA=CONVERGE($conv) STRESSMIN($minStress) ITER($maxIter) DIM($dMin,$dMax)"
            val measLine = if (distanceMode == MdsDistanceMode.CREATE_FROM_DATA) {
                "\n  /MEASURE=${createMeasure.syntaxKeyword}(${if (createBetweenVars) "VARIABLES" else "CASES"}) TRANSFORM=${transformValues.syntaxKeyword}"
            } else ""
            val plotLine = if (incGroupPlot) "\n  /PLOT=DEFAULT" else ""
            onPasteSyntax(
                "ALSCAL\n  /VARIABLES=${selectedVars.joinToString(" ")}\n  /SHAPE=$shapeTok\n  /LEVEL=${level.syntaxKeyword}\n  /CONDITION=${conditionality.syntaxKeyword}$measLine\n  $critLine$plotLine."
            )
        },
        onReset = {
            selectedVars = emptyList()
            distanceMode = MdsDistanceMode.CREATE_FROM_DATA
            shape = MdsShape.SQUARE_SYMMETRIC
            createMeasure = MdsCreateMeasure.EUCLIDEAN
            transformValues = MdsTransformValues.NONE
            createBetweenVars = true
            minkPStr = "2"
            level = MdsLevel.ORDINAL
            conditionality = MdsConditionality.MATRIX
            minDimStr = "2"; maxDimStr = "2"
            convStr = "0.001"; minStressStr = "0.005"; maxIterStr = "30"
            incGroupPlot = true; incDataMatrix = false; incModelSummary = true
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = selectedVars,
            targetTitle = "Variables:",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        Spacer(Modifier.height(8.dp))
        Text("Distances:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        MdsDistanceMode.entries.forEach { mode ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { distanceMode = mode }) {
                RadioButton(selected = distanceMode == mode, onClick = { distanceMode = mode })
                Text(mode.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (distanceMode == MdsDistanceMode.DATA_ARE_DISTANCES) {
            Text("Shape:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth()) {
                MdsShape.entries.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { shape = s }) {
                        RadioButton(selected = shape == s, onClick = { shape = s })
                        Text(s.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            Text("Measure & Transformation:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { createBetweenVars = true }) {
                    RadioButton(selected = createBetweenVars, onClick = { createBetweenVars = true })
                    Text("Between variables", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { createBetweenVars = false }) {
                    RadioButton(selected = !createBetweenVars, onClick = { createBetweenVars = false })
                    Text("Between cases", style = MaterialTheme.typography.bodySmall)
                }
            }
            MdsCreateMeasure.entries.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { createMeasure = m }) {
                    RadioButton(selected = createMeasure == m, onClick = { createMeasure = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (createMeasure == MdsCreateMeasure.MINKOWSKI) {
                OutlinedTextField(
                    value = minkPStr,
                    onValueChange = { minkPStr = it },
                    label = { Text("Minkowski power (p)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text("Transform Values:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            MdsTransformValues.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth()) {
                    pair.forEach { tr ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { transformValues = tr }) {
                            RadioButton(selected = transformValues == tr, onClick = { transformValues = tr })
                            Text(tr.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpssSubDialogButton(
                label = "Model...",
                badge = "${level.label.take(3)} ${dMin}–${dMax}D",
                onClick = { activeSub = MdsSub.MODEL },
                modifier = Modifier.weight(1f),
                testTag = "mds_model_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = if (incGroupPlot) "Plot" else null,
                onClick = { activeSub = MdsSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "mds_options_btn"
            )
        }
    }

    when (activeSub) {
        MdsSub.MODEL -> {
            var dLvl by remember(level) { mutableStateOf(level) }
            var dCond by remember(conditionality) { mutableStateOf(conditionality) }
            var dMinStr by remember(minDimStr) { mutableStateOf(minDimStr) }
            var dMaxStr by remember(maxDimStr) { mutableStateOf(maxDimStr) }
            SpssSubDialog(
                title = "Multidimensional Scaling: Model",
                onDismiss = { activeSub = MdsSub.NONE },
                onContinue = {
                    level = dLvl
                    conditionality = dCond
                    minDimStr = dMinStr
                    maxDimStr = dMaxStr
                    activeSub = MdsSub.NONE
                }
            ) {
                Text("Level of Measurement:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                MdsLevel.entries.forEach { lv ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dLvl = lv }) {
                        RadioButton(selected = dLvl == lv, onClick = { dLvl = lv })
                        Text(lv.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Conditionality:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                MdsConditionality.entries.forEach { cd ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dCond = cd }) {
                        RadioButton(selected = dCond == cd, onClick = { dCond = cd })
                        Text(cd.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Dimensions (1 to 3):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dMinStr, onValueChange = { dMinStr = it }, label = { Text("Minimum") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dMaxStr, onValueChange = { dMaxStr = it }, label = { Text("Maximum") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }
        MdsSub.OPTIONS -> {
            var dPlot by remember(incGroupPlot) { mutableStateOf(incGroupPlot) }
            var dMat by remember(incDataMatrix) { mutableStateOf(incDataMatrix) }
            var dMod by remember(incModelSummary) { mutableStateOf(incModelSummary) }
            var dConv by remember(convStr) { mutableStateOf(convStr) }
            var dMinS by remember(minStressStr) { mutableStateOf(minStressStr) }
            var dIter by remember(maxIterStr) { mutableStateOf(maxIterStr) }
            SpssSubDialog(
                title = "Multidimensional Scaling: Options",
                onDismiss = { activeSub = MdsSub.NONE },
                onContinue = {
                    incGroupPlot = dPlot
                    incDataMatrix = dMat
                    incModelSummary = dMod
                    convStr = dConv
                    minStressStr = dMinS
                    maxIterStr = dIter
                    activeSub = MdsSub.NONE
                }
            ) {
                Text("Display:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Group plots (Derived Stimulus Configuration)", dPlot) { dPlot = it }
                DialogCheckboxRow("Data matrix", dMat) { dMat = it }
                DialogCheckboxRow("Model and options summary", dMod) { dMod = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Criteria:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dConv, onValueChange = { dConv = it }, label = { Text("S-stress conv.") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dMinS, onValueChange = { dMinS = it }, label = { Text("Min S-stress") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = dIter, onValueChange = { dIter = it }, label = { Text("Maximum iterations") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        MdsSub.NONE -> {}
    }
}

@Composable
fun HiloglinearDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (HiloglinearUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var selectedFactors by remember { mutableStateOf(listOf<String>()) }
    var factorBounds by remember { mutableStateOf(mapOf<String, Pair<Double?, Double?>>()) }
    var modelBuilding by remember { mutableStateOf(HilogModelBuilding.BACKWARD) }
    var designScope by remember { mutableStateOf(HilogDesignScope.SATURATED) }
    var pRemStr by remember { mutableStateOf("0.05") }
    var maxStepStr by remember { mutableStateOf("20") }
    var maxIterStr by remember { mutableStateOf("20") }
    var deltaStr by remember { mutableStateOf("0.5") }
    var showFreq by remember { mutableStateOf(true) }
    var showResid by remember { mutableStateOf(true) }
    var showParam by remember { mutableStateOf(true) }
    var showAssoc by remember { mutableStateOf(true) }
    var activeSub by remember { mutableStateOf(HilogSub.NONE) }

    val pRemoval = (pRemStr.toLocalizedDoubleOrNull() ?: 0.05).coerceIn(0.001, 0.5)
    val maxSteps = (maxStepStr.toLocalizedIntOrNull() ?: 20).coerceIn(1, 50)
    val maxIter = (maxIterStr.toLocalizedIntOrNull() ?: 20).coerceIn(5, 100)
    val deltaVal = (deltaStr.toLocalizedDoubleOrNull() ?: 0.5).coerceIn(0.0, 2.0)

    SpssDialogShell(
        title = "Model Selection Loglinear Analysis",
        subtitle = "Analyze > Loglinear > Model Selection...",
        onDismiss = onDismiss,
        okEnabled = selectedFactors.size in 2..5,
        onOk = {
            onRun(
                HiloglinearUiConfig(
                    factorVarNames = selectedFactors,
                    factorBounds = factorBounds,
                    modelBuilding = modelBuilding,
                    designScope = designScope,
                    pRemoval = pRemoval,
                    maxSteps = maxSteps,
                    maxIterations = maxIter,
                    deltaForSaturated = deltaVal,
                    showFrequencies = showFreq,
                    showResiduals = showResid,
                    showParameters = showParam,
                    showAssociationTable = showAssoc
                )
            )
        },
        onPaste = {
            val facClause = selectedFactors.joinToString(" ") { f ->
                val b = factorBounds[f]
                if (b?.first != null && b.second != null) "$f(${b.first!!.toInt()} ${b.second!!.toInt()})" else f
            }
            val printToks = buildList {
                if (showFreq) add("FREQ")
                if (showResid) add("RESID")
                if (showParam) add("ESTIM")
                if (showAssoc) add("ASSOCIATION")
            }.joinToString(" ").ifEmpty { "DEFAULT" }
            onPasteSyntax(
                "HILOGLINEAR $facClause\n  /METHOD=${modelBuilding.syntaxKeyword}\n  /CRITERIA MAXSTEPS($maxSteps) P($pRemoval) ITERATE($maxIter) DELTA($deltaVal)\n  /PRINT=$printToks\n  /DESIGN."
            )
        },
        onReset = {
            selectedFactors = emptyList()
            factorBounds = emptyMap()
            modelBuilding = HilogModelBuilding.BACKWARD
            designScope = HilogDesignScope.SATURATED
            pRemStr = "0.05"; maxStepStr = "20"; maxIterStr = "20"; deltaStr = "0.5"
            showFreq = true; showResid = true; showParam = true; showAssoc = true
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = dataset.variables,
            selectedNames = selectedFactors,
            targetTitle = "Factor(s) (2–5 variables):",
            onAdd = { if (selectedFactors.size < 5) selectedFactors = selectedFactors + it },
            onRemove = { selectedFactors = selectedFactors - it }
        )
        Spacer(Modifier.height(8.dp))
        Text("Model Building:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        HilogModelBuilding.entries.forEach { mb ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { modelBuilding = mb }) {
                RadioButton(selected = modelBuilding == mb, onClick = { modelBuilding = mb })
                Text(mb.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Define Range...",
                badge = if (factorBounds.isNotEmpty()) "${factorBounds.size}" else null,
                onClick = { activeSub = HilogSub.DEFINE_RANGE },
                modifier = Modifier.weight(1f),
                testTag = "hilog_range_btn"
            )
            SpssSubDialogButton(
                label = "Model...",
                badge = designScope.name.take(4),
                onClick = { activeSub = HilogSub.MODEL },
                modifier = Modifier.weight(1f),
                testTag = "hilog_model_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "p=${String.format(Locale.US, "%.2f", pRemoval).removePrefix("0")}",
                onClick = { activeSub = HilogSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "hilog_options_btn"
            )
        }
    }

    when (activeSub) {
        HilogSub.DEFINE_RANGE -> {
            var draftBounds by remember(factorBounds, selectedFactors) {
                mutableStateOf(selectedFactors.associateWith { f ->
                    val b = factorBounds[f]
                    (b?.first?.toInt()?.toString() ?: "") to (b?.second?.toInt()?.toString() ?: "")
                })
            }
            SpssSubDialog(
                title = "Model Selection: Define Range",
                onDismiss = { activeSub = HilogSub.NONE },
                onContinue = {
                    factorBounds = draftBounds.mapValues { (_, pair) ->
                        pair.first.toLocalizedDoubleOrNull() to pair.second.toLocalizedDoubleOrNull()
                    }.filterValues { it.first != null || it.second != null }
                    activeSub = HilogSub.NONE
                }
            ) {
                if (selectedFactors.isEmpty()) {
                    Text("Select at least one Factor first.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Optional numeric min/max bounds per factor (leave blank for all values):", style = MaterialTheme.typography.bodySmall)
                    selectedFactors.forEach { fname ->
                        val pair = draftBounds[fname] ?: ("" to "")
                        Text(fname, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = pair.first,
                                onValueChange = { v -> draftBounds = draftBounds + (fname to (v to pair.second)) },
                                label = { Text("Minimum") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pair.second,
                                onValueChange = { v -> draftBounds = draftBounds + (fname to (pair.first to v)) },
                                label = { Text("Maximum") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        HilogSub.MODEL -> {
            var dScope by remember(designScope) { mutableStateOf(designScope) }
            SpssSubDialog(
                title = "Model Selection: Model",
                onDismiss = { activeSub = HilogSub.NONE },
                onContinue = {
                    designScope = dScope
                    activeSub = HilogSub.NONE
                }
            ) {
                Text("Specify Generating Class Terms:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                HilogDesignScope.entries.forEach { sc ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dScope = sc }) {
                        RadioButton(selected = dScope == sc, onClick = { dScope = sc })
                        Text(sc.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        HilogSub.OPTIONS -> {
            var dFreq by remember(showFreq) { mutableStateOf(showFreq) }
            var dResid by remember(showResid) { mutableStateOf(showResid) }
            var dParam by remember(showParam) { mutableStateOf(showParam) }
            var dAssoc by remember(showAssoc) { mutableStateOf(showAssoc) }
            var dPRem by remember(pRemStr) { mutableStateOf(pRemStr) }
            var dSteps by remember(maxStepStr) { mutableStateOf(maxStepStr) }
            var dIter by remember(maxIterStr) { mutableStateOf(maxIterStr) }
            var dDelta by remember(deltaStr) { mutableStateOf(deltaStr) }
            SpssSubDialog(
                title = "Model Selection: Options",
                onDismiss = { activeSub = HilogSub.NONE },
                onContinue = {
                    showFreq = dFreq; showResid = dResid; showParam = dParam; showAssoc = dAssoc
                    pRemStr = dPRem; maxStepStr = dSteps; maxIterStr = dIter; deltaStr = dDelta
                    activeSub = HilogSub.NONE
                }
            ) {
                Text("Display:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Frequencies", dFreq) { dFreq = it }
                DialogCheckboxRow("Residuals", dResid) { dResid = it }
                DialogCheckboxRow("Parameter estimates", dParam) { dParam = it }
                DialogCheckboxRow("Association table (K-way & Partial)", dAssoc) { dAssoc = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Model Criteria:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dPRem, onValueChange = { dPRem = it }, label = { Text("Prob. for Stepwise") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dSteps, onValueChange = { dSteps = it }, label = { Text("Max steps") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dIter, onValueChange = { dIter = it }, label = { Text("Max iterations") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dDelta, onValueChange = { dDelta = it }, label = { Text("Delta") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }
        HilogSub.NONE -> {}
    }
}

@Composable
fun GeneralLoglinearDialog(
    dataset: Dataset,
    options: AppOptions,
    isLogitMode: Boolean,
    onDismiss: () -> Unit,
    onRun: (GeneralLoglinearUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(null) }
    var factorVars by remember { mutableStateOf(listOf<String>()) }
    var covVars by remember { mutableStateOf(listOf<String>()) }
    var distribution by remember {
        mutableStateOf(if (isLogitMode) GenLogDistribution.MULTINOMIAL else GenLogDistribution.POISSON)
    }
    var modelScope by remember { mutableStateOf(GenLogModelScope.MAIN_EFFECTS) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var showFreq by remember { mutableStateOf(true) }
    var showResid by remember { mutableStateOf(true) }
    var showEst by remember { mutableStateOf(true) }
    var incQQ by remember { mutableStateOf(true) }
    var incDetrendQQ by remember { mutableStateOf(false) }
    var saveResid by remember { mutableStateOf(false) }
    var activeSub by remember { mutableStateOf(GenLogSub.NONE) }

    val okEnabled = if (isLogitMode) depVar != null && factorVars.isNotEmpty() else factorVars.isNotEmpty()

    SpssDialogShell(
        title = if (isLogitMode) "Logit Loglinear Analysis" else "General Loglinear Analysis",
        subtitle = if (isLogitMode) "Analyze > Loglinear > Logit..." else "Analyze > Loglinear > General...",
        onDismiss = onDismiss,
        okEnabled = okEnabled,
        onOk = {
            onRun(
                GeneralLoglinearUiConfig(
                    isLogitMode = isLogitMode,
                    dependentVarName = if (isLogitMode) depVar else null,
                    factorVarNames = factorVars,
                    covariateVarNames = covVars,
                    distribution = distribution,
                    modelScope = modelScope,
                    confidenceLevel = ciLevel,
                    showFrequencies = showFreq,
                    showResiduals = showResid,
                    showEstimates = showEst,
                    includeNormalQQPlot = incQQ,
                    includeDetrendedQQPlot = incDetrendQQ,
                    saveResiduals = saveResid
                )
            )
        },
        onPaste = {
            val cmd = if (isLogitMode) "LOGIT" else "GENLOG"
            val headVars = if (isLogitMode) "$depVar BY ${factorVars.joinToString(" ")}" else factorVars.joinToString(" ")
            val withPart = if (covVars.isNotEmpty()) " WITH ${covVars.joinToString(" ")}" else ""
            val plotToks = buildList {
                if (incQQ) add("NORMPROB(ADJRESID)")
                if (incDetrendQQ) add("DEV(ADJRESID)")
            }.joinToString(" ")
            val plotLine = if (plotToks.isNotEmpty()) "\n  /PLOT=$plotToks" else "\n  /PLOT=NONE"
            val saveLine = if (saveResid) "\n  /SAVE=RESID" else ""
            onPasteSyntax(
                "$cmd $headVars$withPart\n  /MODEL=${distribution.syntaxKeyword}\n  /PRINT=FREQ RESID ESTIM\n  /CRITERIA=CIN(${(ciLevel * 100.0).toInt()})$plotLine$saveLine\n  /DESIGN."
            )
        },
        onReset = {
            depVar = null
            factorVars = emptyList()
            covVars = emptyList()
            distribution = if (isLogitMode) GenLogDistribution.MULTINOMIAL else GenLogDistribution.POISSON
            modelScope = GenLogModelScope.MAIN_EFFECTS
            ciLevel = 1.0 - options.defaultAlpha
            showFreq = true; showResid = true; showEst = true
            incQQ = true; incDetrendQQ = false; saveResid = false
        }
    ) {
        if (isLogitMode) {
            SingleVariableSelector(
                label = "Dependent:",
                variables = dataset.variables.filter { it.name !in factorVars && it.name !in covVars },
                selectedName = depVar
            ) { picked ->
                depVar = picked
                if (picked != null) {
                    factorVars = factorVars.filterNot { it == picked }
                    covVars = covVars.filterNot { it == picked }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        MultiVariableTransferBox(
            availableVariables = dataset.variables.filter { it.name != depVar && it.name !in covVars },
            selectedNames = factorVars,
            targetTitle = "Factor(s):",
            onAdd = { factorVars = factorVars + it },
            onRemove = { factorVars = factorVars - it }
        )
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = numVars.filter { it.name != depVar && it.name !in factorVars },
            selectedNames = covVars,
            targetTitle = "Cell Covariate(s) (Optional):",
            onAdd = { covVars = covVars + it },
            onRemove = { covVars = covVars - it }
        )
        Spacer(Modifier.height(8.dp))
        Text("Distribution of Cell Counts:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) {
            GenLogDistribution.entries.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { distribution = d }) {
                    RadioButton(selected = distribution == d, onClick = { distribution = d })
                    Text(d.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Model...",
                badge = modelScope.name.take(4),
                onClick = { activeSub = GenLogSub.MODEL },
                modifier = Modifier.weight(1f),
                testTag = "genlog_model_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "${(ciLevel * 100.0).toInt()}%",
                onClick = { activeSub = GenLogSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "genlog_options_btn"
            )
            SpssSubDialogButton(
                label = "Save...",
                badge = if (saveResid) "On" else null,
                onClick = { activeSub = GenLogSub.SAVE },
                modifier = Modifier.weight(1f),
                testTag = "genlog_save_btn"
            )
        }
    }

    when (activeSub) {
        GenLogSub.MODEL -> {
            var dScope by remember(modelScope) { mutableStateOf(modelScope) }
            SpssSubDialog(
                title = if (isLogitMode) "Logit Loglinear: Model" else "General Loglinear: Model",
                onDismiss = { activeSub = GenLogSub.NONE },
                onContinue = {
                    modelScope = dScope
                    activeSub = GenLogSub.NONE
                }
            ) {
                Text("Specify Model:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                GenLogModelScope.entries.forEach { sc ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dScope = sc }) {
                        RadioButton(selected = dScope == sc, onClick = { dScope = sc })
                        Text(sc.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        GenLogSub.OPTIONS -> {
            var dFreq by remember(showFreq) { mutableStateOf(showFreq) }
            var dResid by remember(showResid) { mutableStateOf(showResid) }
            var dEst by remember(showEst) { mutableStateOf(showEst) }
            var dQQ by remember(incQQ) { mutableStateOf(incQQ) }
            var dDet by remember(incDetrendQQ) { mutableStateOf(incDetrendQQ) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            SpssSubDialog(
                title = if (isLogitMode) "Logit Loglinear: Options" else "General Loglinear: Options",
                onDismiss = { activeSub = GenLogSub.NONE },
                onContinue = {
                    showFreq = dFreq; showResid = dResid; showEst = dEst
                    incQQ = dQQ; incDetrendQQ = dDet
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    activeSub = GenLogSub.NONE
                }
            ) {
                Text("Display:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Cell Frequencies (Observed, Expected, %)", dFreq) { dFreq = it }
                DialogCheckboxRow("Residuals (Deviance & Adjusted)", dResid) { dResid = it }
                DialogCheckboxRow("Parameter Estimates", dEst) { dEst = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Plot:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Normal probability plot (Adjusted Residuals)", dQQ) { dQQ = it }
                DialogCheckboxRow("Detrended normal probability plot", dDet) { dDet = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
            }
        }
        GenLogSub.SAVE -> {
            var dSave by remember(saveResid) { mutableStateOf(saveResid) }
            SpssSubDialog(
                title = if (isLogitMode) "Logit Loglinear: Save" else "General Loglinear: Save",
                onDismiss = { activeSub = GenLogSub.NONE },
                onContinue = {
                    saveResid = dSave
                    activeSub = GenLogSub.NONE
                }
            ) {
                DialogCheckboxRow("Save Adjusted Residuals (LOG_RES)", dSave) { dSave = it }
            }
        }
        GenLogSub.NONE -> {}
    }
}
