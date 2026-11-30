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
import com.example.engine.FactorAnalyzeMatrix
import com.example.engine.FactorExtractionMethod
import com.example.engine.FactorMissingMode
import com.example.engine.FactorRotation
import com.example.engine.FactorScoreMethod
import com.example.engine.IccModel
import com.example.engine.IccType
import com.example.engine.ReliabilityAnovaMode
import com.example.engine.ReliabilityModel
import com.example.engine.TwoStepCriterion
import com.example.engine.TwoStepDistance
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedIntOrNull
import java.util.Locale

private enum class FactorSub { NONE, DESCRIPTIVES, EXTRACTION, ROTATION, SCORES, OPTIONS }

data class ReliabilityUiConfig(
    val items: List<String>,
    val model: ReliabilityModel = ReliabilityModel.ALPHA,
    val scaleLabel: String = "",
    val descriptivesItem: Boolean = false,
    val descriptivesScale: Boolean = true,
    val scaleIfDeleted: Boolean = true,
    val interItemCorr: Boolean = false,
    val interItemCovariances: Boolean = false,
    val summaryMeans: Boolean = false,
    val summaryVariances: Boolean = false,
    val summaryCovariances: Boolean = false,
    val summaryCorrelations: Boolean = false,
    val anovaMode: ReliabilityAnovaMode = ReliabilityAnovaMode.NONE,
    val hotellingT2: Boolean = false,
    val tukeyAdditivity: Boolean = false,
    val includeIcc: Boolean = false,
    val iccModel: IccModel = IccModel.TWOWAY_MIXED,
    val iccType: IccType = IccType.CONSISTENCY,
    val alpha: Double = 0.05,
    val iccTestValue: Double = 0.0
)

@Composable
fun ReliabilityDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (ReliabilityUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var items by remember { mutableStateOf(listOf<String>()) }
    var model by remember { mutableStateOf(ReliabilityModel.ALPHA) }
    var scaleLabel by remember { mutableStateOf("") }
    var descItem by remember { mutableStateOf(false) }
    var descScale by remember { mutableStateOf(true) }
    var scaleIfDeleted by remember { mutableStateOf(true) }
    var interItemCorr by remember { mutableStateOf(false) }
    var interItemCov by remember { mutableStateOf(false) }
    var sumMeans by remember { mutableStateOf(false) }
    var sumVariances by remember { mutableStateOf(false) }
    var sumCovariances by remember { mutableStateOf(false) }
    var sumCorrelations by remember { mutableStateOf(false) }
    var anovaMode by remember { mutableStateOf(ReliabilityAnovaMode.NONE) }
    var hotellingT2 by remember { mutableStateOf(false) }
    var tukeyAdditivity by remember { mutableStateOf(false) }
    var includeIcc by remember { mutableStateOf(false) }
    var iccModel by remember { mutableStateOf(IccModel.TWOWAY_MIXED) }
    var iccType by remember { mutableStateOf(IccType.CONSISTENCY) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var iccTestValueStr by remember { mutableStateOf("0") }
    var showStats by remember { mutableStateOf(false) }

    fun currentConfig(): ReliabilityUiConfig = ReliabilityUiConfig(
        items = items,
        model = model,
        scaleLabel = scaleLabel.trim(),
        descriptivesItem = descItem,
        descriptivesScale = descScale,
        scaleIfDeleted = scaleIfDeleted,
        interItemCorr = interItemCorr,
        interItemCovariances = interItemCov,
        summaryMeans = sumMeans,
        summaryVariances = sumVariances,
        summaryCovariances = sumCovariances,
        summaryCorrelations = sumCorrelations,
        anovaMode = anovaMode,
        hotellingT2 = hotellingT2,
        tukeyAdditivity = tukeyAdditivity,
        includeIcc = includeIcc,
        iccModel = iccModel,
        iccType = iccType,
        alpha = alpha,
        iccTestValue = toLocalizedDoubleOrNull(iccTestValueStr) ?: 0.0
    )

    SpssDialogShell(
        title = "Reliability Analysis",
        subtitle = "Analyze > Scale > Reliability Analysis...",
        onDismiss = onDismiss,
        okEnabled = items.size >= 2,
        onOk = { onRun(currentConfig()) },
        onPaste = {
            val cfg = currentConfig()
            val statsToks = buildList {
                if (cfg.descriptivesItem) add("DESCRIPTIVE")
                if (cfg.descriptivesScale) add("SCALE")
                if (cfg.interItemCorr) add("CORR")
                if (cfg.interItemCovariances) add("COV")
                if (cfg.hotellingT2) add("HOTELLING")
                if (cfg.tukeyAdditivity) add("TUKEY")
                when (cfg.anovaMode) {
                    ReliabilityAnovaMode.NONE -> {}
                    ReliabilityAnovaMode.F_TEST -> add("ANOVA")
                    ReliabilityAnovaMode.FRIEDMAN -> add("FRIEDMAN")
                    ReliabilityAnovaMode.COCHRAN_Q -> add("COCHRAN")
                }
            }
            val summaryToks = buildList {
                if (cfg.scaleIfDeleted) add("TOTAL")
                if (cfg.summaryMeans) add("MEANS")
                if (cfg.summaryVariances) add("VARIANCE")
                if (cfg.summaryCovariances) add("COV")
                if (cfg.summaryCorrelations) add("CORR")
            }
            val lblArg = cfg.scaleLabel.ifBlank { "ALL VARIABLES" }.replace("'", "")
            val iccLine = if (cfg.includeIcc) {
                val cinPct = String.format(Locale.US, "%.0f", (1.0 - cfg.alpha) * 100.0)
                "\n  /ICC=MODEL(${cfg.iccModel.syntaxKeyword}) TYPE(${cfg.iccType.syntaxKeyword}) CIN($cinPct) TESTVAL(${cfg.iccTestValue})"
            } else ""
            onPasteSyntax(
                "RELIABILITY\n  /VARIABLES=${items.joinToString(" ")}\n  /SCALE('$lblArg') ALL\n  /MODEL=${model.syntaxKeyword}" +
                    (if (statsToks.isNotEmpty()) "\n  /STATISTICS=${statsToks.joinToString(" ")}" else "") +
                    (if (summaryToks.isNotEmpty()) "\n  /SUMMARY=${summaryToks.joinToString(" ")}" else "") +
                    iccLine + "."
            )
        },
        onReset = {
            items = emptyList(); model = ReliabilityModel.ALPHA; scaleLabel = ""
            descItem = false; descScale = true; scaleIfDeleted = true
            interItemCorr = false; interItemCov = false
            sumMeans = false; sumVariances = false; sumCovariances = false; sumCorrelations = false
            anovaMode = ReliabilityAnovaMode.NONE; hotellingT2 = false; tukeyAdditivity = false
            includeIcc = false; iccModel = IccModel.TWOWAY_MIXED; iccType = IccType.CONSISTENCY
            alpha = options.defaultAlpha; iccTestValueStr = "0"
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
        OutlinedTextField(
            value = scaleLabel,
            onValueChange = { scaleLabel = it },
            label = { Text("Scale label (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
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
        var dItem by remember(descItem) { mutableStateOf(descItem) }
        var dScale by remember(descScale) { mutableStateOf(descScale) }
        var dSid by remember(scaleIfDeleted) { mutableStateOf(scaleIfDeleted) }
        var dIic by remember(interItemCorr) { mutableStateOf(interItemCorr) }
        var dIicCov by remember(interItemCov) { mutableStateOf(interItemCov) }
        var dSumMean by remember(sumMeans) { mutableStateOf(sumMeans) }
        var dSumVar by remember(sumVariances) { mutableStateOf(sumVariances) }
        var dSumCov by remember(sumCovariances) { mutableStateOf(sumCovariances) }
        var dSumCorr by remember(sumCorrelations) { mutableStateOf(sumCorrelations) }
        var dAnovaMode by remember(anovaMode) { mutableStateOf(anovaMode) }
        var dHotelling by remember(hotellingT2) { mutableStateOf(hotellingT2) }
        var dTukey by remember(tukeyAdditivity) { mutableStateOf(tukeyAdditivity) }
        var dIcc by remember(includeIcc) { mutableStateOf(includeIcc) }
        var dIccModel by remember(iccModel) { mutableStateOf(iccModel) }
        var dIccType by remember(iccType) { mutableStateOf(iccType) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        var dTestVal by remember(iccTestValueStr) { mutableStateOf(iccTestValueStr) }
        SpssSubDialog(
            title = "Reliability Analysis: Statistics",
            onDismiss = { showStats = false },
            onContinue = {
                descItem = dItem; descScale = dScale; scaleIfDeleted = dSid
                interItemCorr = dIic; interItemCov = dIicCov
                sumMeans = dSumMean; sumVariances = dSumVar; sumCovariances = dSumCov; sumCorrelations = dSumCorr
                anovaMode = dAnovaMode; hotellingT2 = dHotelling; tukeyAdditivity = dTukey
                includeIcc = dIcc; iccModel = dIccModel; iccType = dIccType
                alpha = dAlpha; iccTestValueStr = dTestVal
                showStats = false
            }
        ) {
            Text("Descriptives for", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Item", dItem) { dItem = it }
            DialogCheckboxRow("Scale", dScale) { dScale = it }
            DialogCheckboxRow("Scale if item deleted", dSid) { dSid = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Inter-Item", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Correlations", dIic) { dIic = it }
            DialogCheckboxRow("Covariances", dIicCov) { dIicCov = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("Summaries", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DialogCheckboxRow("Means", dSumMean) { dSumMean = it }
            DialogCheckboxRow("Variances", dSumVar) { dSumVar = it }
            DialogCheckboxRow("Covariances", dSumCov) { dSumCov = it }
            DialogCheckboxRow("Correlations", dSumCorr) { dSumCorr = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("ANOVA Table", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            ReliabilityAnovaMode.entries.forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dAnovaMode = mode }) {
                    RadioButton(selected = dAnovaMode == mode, onClick = { dAnovaMode = mode })
                    Text(mode.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DialogCheckboxRow("Hotelling's T-square", dHotelling) { dHotelling = it }
            DialogCheckboxRow("Tukey's test of additivity", dTukey) { dTukey = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DialogCheckboxRow("Intraclass correlation coefficient", dIcc) { dIcc = it }
            if (dIcc) {
                Text("Model:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                IccModel.entries.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dIccModel = m }) {
                        RadioButton(selected = dIccModel == m, onClick = { dIccModel = m })
                        Text(m.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Type:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                IccType.entries.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dIccType = t }) {
                        RadioButton(selected = dIccType == t, onClick = { dIccType = t })
                        Text(t.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                OutlinedTextField(
                    value = dTestVal,
                    onValueChange = { dTestVal = it },
                    label = { Text("Test value (0)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

data class FactorAnalysisUiConfig(
    val vars: List<String>,
    val fixedFactors: Int? = null,
    val rotation: FactorRotation = FactorRotation.VARIMAX,
    val suppressBelow: Double = 0.30,
    val sortBySize: Boolean = true,
    val includeScreePlot: Boolean = true,
    val includeDescriptives: Boolean = false,
    val includeKmoBartlett: Boolean = true,
    val eigenCutoff: Double = 1.0,
    val saveFactorScores: Boolean = false,
    val extractionMethod: FactorExtractionMethod = FactorExtractionMethod.PCA,
    val analyzeMatrix: FactorAnalyzeMatrix = FactorAnalyzeMatrix.CORRELATION,
    val includeUnrotatedSolution: Boolean = true,
    val maxExtractionIterations: Int = 25,
    val obliminDelta: Double = 0.0,
    val promaxKappa: Double = 4.0,
    val maxRotationIterations: Int = 25,
    val applyKaiserNormalization: Boolean = true,
    val includeLoadingPlot: Boolean = false,
    val includeCorrCoefficients: Boolean = false,
    val includeCorrSigLevels: Boolean = false,
    val includeDeterminant: Boolean = false,
    val includeInverse: Boolean = false,
    val includeReproduced: Boolean = false,
    val includeAntiImage: Boolean = false,
    val scoreMethod: FactorScoreMethod = FactorScoreMethod.REGRESSION,
    val displayFactorScoreMatrix: Boolean = false,
    val missingMode: FactorMissingMode = FactorMissingMode.LISTWISE,
    val selectionVar: String? = null,
    val selectionValue: String? = null
)

@Composable
fun FactorAnalysisDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (FactorAnalysisUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var selectionVar by remember { mutableStateOf<String?>(null) }
    var selectionValue by remember { mutableStateOf("") }

    // Descriptives
    var incDesc by remember { mutableStateOf(false) }
    var incCorrCoeff by remember { mutableStateOf(false) }
    var incCorrSig by remember { mutableStateOf(false) }
    var incDet by remember { mutableStateOf(false) }
    var incKmo by remember { mutableStateOf(true) }
    var incInverse by remember { mutableStateOf(false) }
    var incReproduced by remember { mutableStateOf(false) }
    var incAntiImage by remember { mutableStateOf(false) }

    // Extraction
    var extractionMethod by remember { mutableStateOf(FactorExtractionMethod.PCA) }
    var analyzeMatrix by remember { mutableStateOf(FactorAnalyzeMatrix.CORRELATION) }
    var includeUnrotated by remember { mutableStateOf(true) }
    var screePlot by remember { mutableStateOf(true) }
    var useFixed by remember { mutableStateOf(false) }
    var fixedCountStr by remember { mutableStateOf("2") }
    var eigenCutoffStr by remember { mutableStateOf("1.0") }
    var maxExtIterStr by remember { mutableStateOf("25") }

    // Rotation
    var rotation by remember { mutableStateOf(FactorRotation.VARIMAX) }
    var obliminDeltaStr by remember { mutableStateOf("0") }
    var promaxKappaStr by remember { mutableStateOf("4") }
    var loadingPlot by remember { mutableStateOf(false) }
    var maxRotIterStr by remember { mutableStateOf("25") }

    // Scores
    var saveScores by remember { mutableStateOf(false) }
    var scoreMethod by remember { mutableStateOf(FactorScoreMethod.REGRESSION) }
    var displayScoreMatrix by remember { mutableStateOf(false) }

    // Options
    var missingMode by remember { mutableStateOf(FactorMissingMode.LISTWISE) }
    var sortBySize by remember { mutableStateOf(true) }
    var suppressStr by remember { mutableStateOf("0.30") }

    var activeSub by remember { mutableStateOf(FactorSub.NONE) }

    fun currentConfig(): FactorAnalysisUiConfig {
        val fixed = if (useFixed) toLocalizedIntOrNull(fixedCountStr)?.coerceIn(1, vars.size.coerceAtLeast(1)) else null
        val eigen = (toLocalizedDoubleOrNull(eigenCutoffStr) ?: 1.0).coerceAtLeast(0.01)
        val sup = toLocalizedDoubleOrNull(suppressStr)?.coerceIn(0.0, 0.99) ?: 0.0
        return FactorAnalysisUiConfig(
            vars = vars,
            fixedFactors = fixed,
            rotation = rotation,
            suppressBelow = sup,
            sortBySize = sortBySize,
            includeScreePlot = screePlot,
            includeDescriptives = incDesc,
            includeKmoBartlett = incKmo,
            eigenCutoff = eigen,
            saveFactorScores = saveScores,
            extractionMethod = extractionMethod,
            analyzeMatrix = analyzeMatrix,
            includeUnrotatedSolution = includeUnrotated,
            maxExtractionIterations = (toLocalizedIntOrNull(maxExtIterStr) ?: 25).coerceIn(1, 200),
            obliminDelta = (toLocalizedDoubleOrNull(obliminDeltaStr) ?: 0.0).coerceIn(-4.0, 0.8),
            promaxKappa = (toLocalizedDoubleOrNull(promaxKappaStr) ?: 4.0).coerceIn(1.5, 8.0),
            maxRotationIterations = (toLocalizedIntOrNull(maxRotIterStr) ?: 25).coerceIn(1, 200),
            applyKaiserNormalization = true,
            includeLoadingPlot = loadingPlot,
            includeCorrCoefficients = incCorrCoeff,
            includeCorrSigLevels = incCorrSig,
            includeDeterminant = incDet,
            includeInverse = incInverse,
            includeReproduced = incReproduced,
            includeAntiImage = incAntiImage,
            scoreMethod = scoreMethod,
            displayFactorScoreMatrix = displayScoreMatrix,
            missingMode = missingMode,
            selectionVar = selectionVar,
            selectionValue = selectionValue.trim().takeIf { it.isNotEmpty() }
        )
    }

    SpssDialogShell(
        title = "Factor Analysis",
        subtitle = "Analyze > Dimension Reduction > Factor...",
        onDismiss = onDismiss,
        okEnabled = vars.size >= 2,
        onOk = { onRun(currentConfig()) },
        onPaste = {
            val cfg = currentConfig()
            val rotTok = when (cfg.rotation) {
                FactorRotation.NONE -> "NOROTATE"
                FactorRotation.VARIMAX -> "VARIMAX"
                FactorRotation.QUARTIMAX -> "QUARTIMAX"
                FactorRotation.EQUAMAX -> "EQUAMAX"
                FactorRotation.OBLIMIN -> "OBLIMIN(${cfg.obliminDelta})"
                FactorRotation.PROMAX -> "PROMAX(${cfg.promaxKappa})"
            }
            val printToks = buildList {
                if (cfg.includeDescriptives) add("UNIVARIATE")
                add("INITIAL")
                if (cfg.includeCorrCoefficients) add("CORRELATION")
                if (cfg.includeCorrSigLevels) add("SIG")
                if (cfg.includeDeterminant) add("DET")
                if (cfg.includeKmoBartlett) add("KMO")
                if (cfg.includeInverse) add("INV")
                if (cfg.includeReproduced) add("REPR")
                if (cfg.includeAntiImage) add("AIC")
                if (cfg.includeUnrotatedSolution) add("EXTRACTION")
                add("ROTATION")
                if (cfg.displayFactorScoreMatrix) add("FSCORE")
            }.joinToString(" ")
            val plotToks = buildList {
                if (cfg.includeScreePlot) add("EIGEN")
                if (cfg.includeLoadingPlot) add("ROTATION")
            }
            val plotLine = if (plotToks.isNotEmpty()) "\n  /PLOT ${plotToks.joinToString(" ")}" else ""
            val saveLine = if (cfg.saveFactorScores) "\n  /SAVE ${cfg.scoreMethod.syntaxKeyword}(ALL)" else ""
            val selectLine = if (!cfg.selectionVar.isNullOrBlank() && !cfg.selectionValue.isNullOrBlank()) {
                "\n  /SELECT=${cfg.selectionVar}(${cfg.selectionValue})"
            } else ""
            val formatToks = buildList {
                if (cfg.sortBySize) add("SORT")
                if (cfg.suppressBelow > 0.0) add("BLANK(${cfg.suppressBelow})")
            }
            val formatLine = if (formatToks.isNotEmpty()) "\n  /FORMAT ${formatToks.joinToString(" ")}" else ""
            onPasteSyntax(
                "FACTOR\n  /VARIABLES ${vars.joinToString(" ")}\n  /MISSING ${cfg.missingMode.syntaxKeyword}\n  /ANALYSIS ${vars.joinToString(" ")}$selectLine\n  /PRINT $printToks$formatLine$plotLine\n  /CRITERIA ${if (useFixed) "FACTORS(${cfg.fixedFactors ?: 2})" else "MINEIGEN(${cfg.eigenCutoff})"} ITERATE(${cfg.maxExtractionIterations})\n  /EXTRACTION ${cfg.extractionMethod.syntaxKeyword}\n  /METHOD=${cfg.analyzeMatrix.syntaxKeyword}\n  /ROTATION $rotTok$saveLine."
            )
        },
        onReset = {
            vars = emptyList(); selectionVar = null; selectionValue = ""
            incDesc = false; incCorrCoeff = false; incCorrSig = false; incDet = false
            incKmo = true; incInverse = false; incReproduced = false; incAntiImage = false
            extractionMethod = FactorExtractionMethod.PCA; analyzeMatrix = FactorAnalyzeMatrix.CORRELATION
            includeUnrotated = true; screePlot = true; useFixed = false; fixedCountStr = "2"; eigenCutoffStr = "1.0"; maxExtIterStr = "25"
            rotation = FactorRotation.VARIMAX; obliminDeltaStr = "0"; promaxKappaStr = "4"; loadingPlot = false; maxRotIterStr = "25"
            saveScores = false; scoreMethod = FactorScoreMethod.REGRESSION; displayScoreMatrix = false
            missingMode = FactorMissingMode.LISTWISE; sortBySize = true; suppressStr = "0.30"
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars.filter { it.name != selectionVar },
            selectedNames = vars,
            targetTitle = "Variables (>=2):",
            onAdd = { vars = vars + it },
            onRemove = { vars = vars - it }
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Selection Variable (optional):",
            variables = dataset.variables.filterNot { it.name in vars },
            selectedName = selectionVar
        ) { selectionVar = it }
        if (selectionVar != null) {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = selectionValue,
                onValueChange = { selectionValue = it },
                label = { Text("Selection Value (=)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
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
                badge = "${extractionMethod.syntaxKeyword}/${if (useFixed) "F=$fixedCountStr" else "λ>$eigenCutoffStr"}",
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
            var dCoeff by remember(incCorrCoeff) { mutableStateOf(incCorrCoeff) }
            var dSig by remember(incCorrSig) { mutableStateOf(incCorrSig) }
            var dDet by remember(incDet) { mutableStateOf(incDet) }
            var dKmo by remember(incKmo) { mutableStateOf(incKmo) }
            var dInv by remember(incInverse) { mutableStateOf(incInverse) }
            var dRepr by remember(incReproduced) { mutableStateOf(incReproduced) }
            var dAnti by remember(incAntiImage) { mutableStateOf(incAntiImage) }
            SpssSubDialog(
                title = "Factor Analysis: Descriptives",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    incDesc = dDesc; incCorrCoeff = dCoeff; incCorrSig = dSig; incDet = dDet
                    incKmo = dKmo; incInverse = dInv; incReproduced = dRepr; incAntiImage = dAnti
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Statistics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Univariate descriptives", dDesc) { dDesc = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Correlation Matrix", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Coefficients", dCoeff) { dCoeff = it }
                DialogCheckboxRow("Significance levels", dSig) { dSig = it }
                DialogCheckboxRow("Determinant", dDet) { dDet = it }
                DialogCheckboxRow("KMO and Bartlett's test of sphericity", dKmo) { dKmo = it }
                DialogCheckboxRow("Inverse", dInv) { dInv = it }
                DialogCheckboxRow("Reproduced", dRepr) { dRepr = it }
                DialogCheckboxRow("Anti-image", dAnti) { dAnti = it }
            }
        }
        FactorSub.EXTRACTION -> {
            var dMethod by remember(extractionMethod) { mutableStateOf(extractionMethod) }
            var dMatrix by remember(analyzeMatrix) { mutableStateOf(analyzeMatrix) }
            var dUnrot by remember(includeUnrotated) { mutableStateOf(includeUnrotated) }
            var dScree by remember(screePlot) { mutableStateOf(screePlot) }
            var dFixed by remember(useFixed) { mutableStateOf(useFixed) }
            var dFixedStr by remember(fixedCountStr) { mutableStateOf(fixedCountStr) }
            var dEigenStr by remember(eigenCutoffStr) { mutableStateOf(eigenCutoffStr) }
            var dIterStr by remember(maxExtIterStr) { mutableStateOf(maxExtIterStr) }
            SpssSubDialog(
                title = "Factor Analysis: Extraction",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    extractionMethod = dMethod; analyzeMatrix = dMatrix
                    includeUnrotated = dUnrot; screePlot = dScree
                    useFixed = dFixed; fixedCountStr = dFixedStr; eigenCutoffStr = dEigenStr; maxExtIterStr = dIterStr
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Method", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FactorExtractionMethod.entries.forEach { em ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dMethod = em }) {
                        RadioButton(selected = dMethod == em, onClick = { dMethod = em })
                        Text(em.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Analyze", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FactorAnalyzeMatrix.entries.forEach { am ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dMatrix = am }) {
                        RadioButton(selected = dMatrix == am, onClick = { dMatrix = am })
                        Text(am.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Display", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Unrotated factor solution", dUnrot) { dUnrot = it }
                DialogCheckboxRow("Scree plot", dScree) { dScree = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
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
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = dIterStr, onValueChange = { dIterStr = it }, label = { Text("Maximum Iterations for Convergence") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        FactorSub.ROTATION -> {
            var dRot by remember(rotation) { mutableStateOf(rotation) }
            var dDelta by remember(obliminDeltaStr) { mutableStateOf(obliminDeltaStr) }
            var dKappa by remember(promaxKappaStr) { mutableStateOf(promaxKappaStr) }
            var dLoadPlot by remember(loadingPlot) { mutableStateOf(loadingPlot) }
            var dRotIter by remember(maxRotIterStr) { mutableStateOf(maxRotIterStr) }
            SpssSubDialog(
                title = "Factor Analysis: Rotation",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    rotation = dRot; obliminDeltaStr = dDelta; promaxKappaStr = dKappa
                    loadingPlot = dLoadPlot; maxRotIterStr = dRotIter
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
                if (dRot == FactorRotation.OBLIMIN) {
                    OutlinedTextField(value = dDelta, onValueChange = { dDelta = it }, label = { Text("Delta (default 0)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                } else if (dRot == FactorRotation.PROMAX) {
                    OutlinedTextField(value = dKappa, onValueChange = { dKappa = it }, label = { Text("Kappa (default 4)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Display", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Loading plot(s)", dLoadPlot) { dLoadPlot = it }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = dRotIter, onValueChange = { dRotIter = it }, label = { Text("Maximum Iterations for Convergence") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        FactorSub.SCORES -> {
            var dSave by remember(saveScores) { mutableStateOf(saveScores) }
            var dMethod by remember(scoreMethod) { mutableStateOf(scoreMethod) }
            var dShowMat by remember(displayScoreMatrix) { mutableStateOf(displayScoreMatrix) }
            SpssSubDialog(
                title = "Factor Analysis: Factor Scores",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    saveScores = dSave; scoreMethod = dMethod; displayScoreMatrix = dShowMat
                    activeSub = FactorSub.NONE
                }
            ) {
                DialogCheckboxRow("Save as variables (FAC1_1, ...)", dSave) { dSave = it }
                if (dSave || dShowMat) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Method", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FactorScoreMethod.entries.forEach { sm ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dMethod = sm }) {
                            RadioButton(selected = dMethod == sm, onClick = { dMethod = sm })
                            Text(sm.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DialogCheckboxRow("Display factor score coefficient matrix", dShowMat) { dShowMat = it }
            }
        }
        FactorSub.OPTIONS -> {
            var dMiss by remember(missingMode) { mutableStateOf(missingMode) }
            var dSort by remember(sortBySize) { mutableStateOf(sortBySize) }
            var dSupStr by remember(suppressStr) { mutableStateOf(suppressStr) }
            SpssSubDialog(
                title = "Factor Analysis: Options",
                onDismiss = { activeSub = FactorSub.NONE },
                onContinue = {
                    missingMode = dMiss; sortBySize = dSort; suppressStr = dSupStr
                    activeSub = FactorSub.NONE
                }
            ) {
                Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FactorMissingMode.entries.forEach { mm ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dMiss = mm }) {
                        RadioButton(selected = dMiss == mm, onClick = { dMiss = mm })
                        Text(mm.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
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
