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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.LogisticMethod
import com.example.engine.PostHocMethod
import com.example.model.AppOptions
import com.example.model.Dataset
import java.util.Locale

private enum class GlmUnivarSub { NONE, POSTHOC, PLOTS, OPTIONS }
private enum class LogisticSub { NONE, CATEGORICAL, OPTIONS, SAVE }
private enum class DiscriminantSub { NONE, STATISTICS, CLASSIFY, SAVE }

@Composable
fun GlmUnivariateDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (
        depVar: String,
        fixedFactors: List<String>,
        covariates: List<String>,
        alpha: Double,
        includeDescriptives: Boolean,
        includeHomogeneity: Boolean,
        includeEffectSize: Boolean,
        includeObservedPower: Boolean,
        includeParameterEstimates: Boolean,
        includeEmMeans: Boolean,
        postHocMethods: Set<PostHocMethod>,
        includeProfilePlot: Boolean
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(null) }
    var fixedFactors by remember { mutableStateOf(listOf<String>()) }
    var covariates by remember { mutableStateOf(listOf<String>()) }

    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incDescriptives by remember { mutableStateOf(true) }
    var incHomogeneity by remember { mutableStateOf(true) }
    var incEffectSize by remember { mutableStateOf(true) }
    var incObservedPower by remember { mutableStateOf(true) }
    var incParamEstimates by remember { mutableStateOf(true) }
    var incEmMeans by remember { mutableStateOf(true) }
    var postHocMethods by remember { mutableStateOf(setOf(PostHocMethod.TUKEY)) }
    var incProfilePlot by remember { mutableStateOf(true) }
    var activeSub by remember { mutableStateOf(GlmUnivarSub.NONE) }

    val availablePool = remember(dataset.variables, depVar, fixedFactors, covariates) {
        dataset.variables.filter { it.name != depVar }
    }

    SpssDialogShell(
        title = "Univariate (GLM Factorial ANOVA & ANCOVA)",
        subtitle = "Analyze > General Linear Model > Univariate...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && (fixedFactors.isNotEmpty() || covariates.isNotEmpty()),
        onOk = {
            onRun(
                depVar!!,
                fixedFactors,
                covariates,
                alpha,
                incDescriptives,
                incHomogeneity,
                incEffectSize,
                incObservedPower,
                incParamEstimates,
                incEmMeans,
                postHocMethods,
                incProfilePlot
            )
        },
        onPaste = {
            val byClause = if (fixedFactors.isNotEmpty()) " BY ${fixedFactors.joinToString(" ")}" else ""
            val withClause = if (covariates.isNotEmpty()) " WITH ${covariates.joinToString(" ")}" else ""
            val phLine = if (fixedFactors.isNotEmpty() && postHocMethods.isNotEmpty()) {
                "\n  /POSTHOC=${fixedFactors.first()}(${postHocMethods.joinToString(" ") { it.name }})"
            } else ""
            val printToks = buildList {
                if (incDescriptives) add("DESCRIPTIVE")
                if (incEffectSize) add("ETASQ")
                if (incObservedPower) add("OPOWER")
                if (incHomogeneity) add("HOMOGENEITY")
                if (incParamEstimates) add("PARAMETER")
            }.joinToString(" ")
            onPasteSyntax(
                "UNIANOVA $depVar$byClause$withClause\n  /METHOD=SSTYPE(3)\n  /INTERCEPT=INCLUDE$phLine\n  /PRINT=$printToks\n  /CRITERIA=ALPHA(${String.format(Locale.US, "%.3f", alpha)})."
            )
        },
        onReset = {
            depVar = null
            fixedFactors = emptyList()
            covariates = emptyList()
            alpha = options.defaultAlpha
            incDescriptives = true
            incHomogeneity = true
            incEffectSize = true
            incObservedPower = true
            incParamEstimates = true
            incEmMeans = true
            postHocMethods = setOf(PostHocMethod.TUKEY)
            incProfilePlot = true
        }
    ) {
        SingleVariableSelector(
            label = "Dependent Variable:",
            variables = numVars,
            selectedName = depVar
        ) { picked ->
            depVar = picked
            if (picked != null) {
                fixedFactors = fixedFactors.filterNot { it == picked }
                covariates = covariates.filterNot { it == picked }
            }
        }
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = availablePool.filterNot { it.name in covariates },
            selectedNames = fixedFactors,
            targetTitle = "Fixed Factor(s):",
            onAdd = { fixedFactors = fixedFactors + it },
            onRemove = { fixedFactors = fixedFactors - it }
        )
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = numVars.filter { it.name != depVar && it.name !in fixedFactors },
            selectedNames = covariates,
            targetTitle = "Covariate(s) (ANCOVA):",
            onAdd = { covariates = covariates + it },
            onRemove = { covariates = covariates - it }
        )
        Spacer(Modifier.height(10.dp))
        Text("Model Sub-Dialogs:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Post Hoc...",
                badge = if (postHocMethods.isNotEmpty()) "${postHocMethods.size}" else null,
                onClick = { activeSub = GlmUnivarSub.POSTHOC },
                modifier = Modifier.weight(1f),
                testTag = "glm_univar_posthoc_btn"
            )
            SpssSubDialogButton(
                label = "Plots...",
                badge = if (incProfilePlot) "On" else "Off",
                onClick = { activeSub = GlmUnivarSub.PLOTS },
                modifier = Modifier.weight(1f),
                testTag = "glm_univar_plots_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
                onClick = { activeSub = GlmUnivarSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "glm_univar_options_btn"
            )
        }
    }

    when (activeSub) {
        GlmUnivarSub.POSTHOC -> {
            var draftMethods by remember(postHocMethods) { mutableStateOf(postHocMethods) }
            SpssSubDialog(
                title = "Univariate: Post Hoc Multiple Comparisons",
                onDismiss = { activeSub = GlmUnivarSub.NONE },
                onContinue = {
                    postHocMethods = draftMethods
                    activeSub = GlmUnivarSub.NONE
                }
            ) {
                Text(
                    "Post Hoc comparisons are computed for Fixed Factors with 3 or more levels:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PostHocMethod.entries.forEach { m ->
                    DialogCheckboxRow(m.label, m in draftMethods) { checked ->
                        draftMethods = if (checked) draftMethods + m else draftMethods - m
                    }
                }
            }
        }
        GlmUnivarSub.PLOTS -> {
            var draftPlot by remember(incProfilePlot) { mutableStateOf(incProfilePlot) }
            SpssSubDialog(
                title = "Univariate: Profile Plots",
                onDismiss = { activeSub = GlmUnivarSub.NONE },
                onContinue = {
                    incProfilePlot = draftPlot
                    activeSub = GlmUnivarSub.NONE
                }
            ) {
                DialogCheckboxRow("Estimated Marginal Means Profile Plot (Interaction line plot)", draftPlot) {
                    draftPlot = it
                }
            }
        }
        GlmUnivarSub.OPTIONS -> {
            var dAlpha by remember(alpha) { mutableStateOf(alpha) }
            var dDesc by remember(incDescriptives) { mutableStateOf(incDescriptives) }
            var dHom by remember(incHomogeneity) { mutableStateOf(incHomogeneity) }
            var dEta by remember(incEffectSize) { mutableStateOf(incEffectSize) }
            var dPow by remember(incObservedPower) { mutableStateOf(incObservedPower) }
            var dParam by remember(incParamEstimates) { mutableStateOf(incParamEstimates) }
            var dEm by remember(incEmMeans) { mutableStateOf(incEmMeans) }
            SpssSubDialog(
                title = "Univariate: Options",
                onDismiss = { activeSub = GlmUnivarSub.NONE },
                onContinue = {
                    alpha = dAlpha
                    incDescriptives = dDesc
                    incHomogeneity = dHom
                    incEffectSize = dEta
                    incObservedPower = dPow
                    incParamEstimates = dParam
                    incEmMeans = dEm
                    activeSub = GlmUnivarSub.NONE
                }
            ) {
                Text("Display", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Descriptive statistics (Cell Means, SD, N)", dDesc) { dDesc = it }
                DialogCheckboxRow("Estimated Marginal Means (EM Means)", dEm) { dEm = it }
                DialogCheckboxRow("Estimates of effect size (Partial Eta Squared)", dEta) { dEta = it }
                DialogCheckboxRow("Observed power", dPow) { dPow = it }
                DialogCheckboxRow("Parameter estimates (B, SE, t, CI)", dParam) { dParam = it }
                DialogCheckboxRow("Homogeneity tests (Levene's Test)", dHom) { dHom = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
            }
        }
        GlmUnivarSub.NONE -> {}
    }
}

data class BinaryLogisticUiConfig(
    val depVar: String,
    val covariates: List<String>,
    val categoricals: List<String> = emptyList(),
    val method: LogisticMethod = LogisticMethod.ENTER,
    val entryAlpha: Double = 0.05,
    val removalAlpha: Double = 0.10,
    val cutoff: Double = 0.50,
    val confidenceLevel: Double = 0.95,
    val includeHosmerLemeshow: Boolean = true,
    val savePredProb: Boolean = false,
    val savePredGroup: Boolean = false,
    val deviationContrast: Boolean = false,
    val referenceFirst: Boolean = false,
    val selectionVarName: String? = null,
    val selectionValue: String? = null,
    val includeCorrelationsOfEstimates: Boolean = false,
    val includeCasewiseResiduals: Boolean = false,
    val outlierStdCut: Double = 2.0,
    val includeClassificationPlot: Boolean = false,
    val saveResiduals: Boolean = false
)

data class DiscriminantAnalysisUiConfig(
    val groupVar: String,
    val groupMin: Double? = null,
    val groupMax: Double? = null,
    val indepVars: List<String>,
    val priorsEqual: Boolean = true,
    val includeDescriptives: Boolean = true,
    val includeAnova: Boolean = true,
    val includeBoxM: Boolean = true,
    val includeStructureMatrix: Boolean = true,
    val includeFisherCoeffs: Boolean = true,
    val leaveOneOutCrossVal: Boolean = true,
    val saveDiscScores: Boolean = false,
    val savePredGroup: Boolean = false,
    val alpha: Double = 0.05,
    val useStepwiseWilks: Boolean = false,
    val fEntry: Double = 3.84,
    val fRemoval: Double = 2.71,
    val selectionVarName: String? = null,
    val selectionValue: String? = null,
    val includeUnstandardizedCoeffs: Boolean = false,
    val includeSeparateGroupCov: Boolean = false,
    val includeCasewiseStats: Boolean = false,
    val includeCombinedPlot: Boolean = true
)

@Composable
fun BinaryLogisticDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (BinaryLogisticUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var depVar by remember { mutableStateOf<String?>(null) }
    var covariates by remember { mutableStateOf(listOf<String>()) }
    var categoricals by remember { mutableStateOf(listOf<String>()) }
    var deviationContrast by remember { mutableStateOf(false) }
    var referenceFirst by remember { mutableStateOf(false) }
    var selectionVar by remember { mutableStateOf<String?>(null) }
    var selectionVal by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(LogisticMethod.ENTER) }
    var entryAlpha by remember { mutableStateOf(0.05) }
    var removalAlpha by remember { mutableStateOf(0.10) }
    var cutoff by remember { mutableStateOf(0.50) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var incHL by remember { mutableStateOf(true) }
    var incCorrEst by remember { mutableStateOf(false) }
    var incCasewise by remember { mutableStateOf(false) }
    var outlierCut by remember { mutableStateOf(2.0) }
    var incClassPlot by remember { mutableStateOf(false) }
    var saveProb by remember { mutableStateOf(false) }
    var saveGrp by remember { mutableStateOf(false) }
    var saveResid by remember { mutableStateOf(false) }
    var activeSub by remember { mutableStateOf(LogisticSub.NONE) }

    SpssDialogShell(
        title = "Logistic Regression",
        subtitle = "Analyze > Regression > Binary Logistic...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && covariates.isNotEmpty(),
        onOk = {
            onRun(
                BinaryLogisticUiConfig(
                    depVar = depVar!!,
                    covariates = covariates,
                    categoricals = categoricals.filter { it in covariates },
                    method = method,
                    entryAlpha = entryAlpha,
                    removalAlpha = removalAlpha,
                    cutoff = cutoff,
                    confidenceLevel = ciLevel,
                    includeHosmerLemeshow = incHL,
                    savePredProb = saveProb,
                    savePredGroup = saveGrp,
                    deviationContrast = deviationContrast,
                    referenceFirst = referenceFirst,
                    selectionVarName = selectionVar,
                    selectionValue = selectionVal.takeIf { selectionVar != null && it.isNotBlank() },
                    includeCorrelationsOfEstimates = incCorrEst,
                    includeCasewiseResiduals = incCasewise,
                    outlierStdCut = outlierCut,
                    includeClassificationPlot = incClassPlot,
                    saveResiduals = saveResid
                )
            )
        },
        onPaste = {
            val catLine = if (categoricals.any { it in covariates }) {
                val cType = if (deviationContrast) "DEVIATION" else "INDICATOR"
                val refTok = if (referenceFirst) "(FIRST)" else "(LAST)"
                val cDefs = categoricals.filter { it in covariates }.joinToString(" ") { "/CONTRAST($it)=$cType$refTok" }
                "\n  /CATEGORICAL=${categoricals.filter { it in covariates }.joinToString(" ")}\n  $cDefs"
            } else ""
            val selLine = if (selectionVar != null && selectionVal.isNotBlank()) "\n  /SELECT=$selectionVar EQ '${selectionVal.trim()}'" else ""
            val saveToks = buildList { if (saveProb) add("PROB"); if (saveGrp) add("PGROUP"); if (saveResid) add("RESID LRESID SRESID ZRESID DEV") }
            val saveLine = if (saveToks.isNotEmpty()) "\n  /SAVE=${saveToks.joinToString(" ")}" else ""
            val printToks = buildList {
                if (incHL) add("GOODFIT")
                if (incCorrEst) add("CORR")
                if (incClassPlot) add("CLASSTABLE")
                add("CI(${(ciLevel * 100.0).toInt()})")
            }.joinToString(" ")
            val caseLine = if (incCasewise) "\n  /CASEWISE=OUTLIER($outlierCut)" else ""
            onPasteSyntax(
                "LOGISTIC REGRESSION VARIABLES $depVar$selLine\n  /METHOD=${method.syntaxKeyword} ${covariates.joinToString(" ")}$catLine$saveLine\n  /PRINT=$printToks$caseLine\n  /CRITERIA=PIN($entryAlpha) POUT($removalAlpha) CUT($cutoff)."
            )
        },
        onReset = {
            depVar = null; covariates = emptyList(); categoricals = emptyList()
            deviationContrast = false; referenceFirst = false
            selectionVar = null; selectionVal = ""
            method = LogisticMethod.ENTER; entryAlpha = 0.05; removalAlpha = 0.10; cutoff = 0.50
            ciLevel = 1.0 - options.defaultAlpha
            incHL = true; incCorrEst = false; incCasewise = false; outlierCut = 2.0; incClassPlot = false
            saveProb = false; saveGrp = false; saveResid = false
        }
    ) {
        SingleVariableSelector(
            label = "Dependent (Binary outcome):",
            variables = dataset.variables,
            selectedName = depVar
        ) { picked ->
            depVar = picked
            if (picked != null) {
                covariates = covariates.filterNot { it == picked }
                categoricals = categoricals.filterNot { it == picked }
            }
        }
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = dataset.variables.filter { it.name != depVar && it.name != selectionVar },
            selectedNames = covariates,
            targetTitle = "Covariates:",
            onAdd = { covariates = covariates + it },
            onRemove = {
                covariates = covariates - it
                categoricals = categoricals - it
            }
        )
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector(
            label = "Selection Variable (Optional split):",
            variables = dataset.variables.filter { it.name != depVar && it.name !in covariates },
            selectedName = selectionVar,
            allowNone = true
        ) { selectionVar = it }
        if (selectionVar != null) {
            OutlinedTextField(
                value = selectionVal,
                onValueChange = { selectionVal = it },
                label = { Text("Rule Value (Select cases where $selectionVar = value)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("Method:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LogisticMethod.entries.forEach { m ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).clickable { method = m }
                ) {
                    RadioButton(selected = method == m, onClick = { method = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Categorical...",
                badge = if (categoricals.isNotEmpty()) "${categoricals.size}" else null,
                onClick = { activeSub = LogisticSub.CATEGORICAL },
                modifier = Modifier.weight(1f),
                testTag = "logistic_categorical_btn"
            )
            SpssSubDialogButton(
                label = "Save...",
                badge = if (saveProb || saveGrp || saveResid) "On" else null,
                onClick = { activeSub = LogisticSub.SAVE },
                modifier = Modifier.weight(1f),
                testTag = "logistic_save_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "${(ciLevel * 100.0).toInt()}%",
                onClick = { activeSub = LogisticSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "logistic_options_btn"
            )
        }
    }

    when (activeSub) {
        LogisticSub.CATEGORICAL -> {
            var draftCats by remember(categoricals) { mutableStateOf(categoricals.filter { it in covariates }) }
            var dDev by remember(deviationContrast) { mutableStateOf(deviationContrast) }
            var dFirst by remember(referenceFirst) { mutableStateOf(referenceFirst) }
            val covVars = remember(dataset.variables, covariates) { dataset.variables.filter { it.name in covariates } }
            SpssSubDialog(
                title = "Logistic Regression: Define Categorical Variables",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    categoricals = draftCats
                    deviationContrast = dDev
                    referenceFirst = dFirst
                    activeSub = LogisticSub.NONE
                }
            ) {
                MultiVariableTransferBox(
                    availableVariables = covVars,
                    selectedNames = draftCats,
                    targetTitle = "Categorical Covariates:",
                    onAdd = { draftCats = draftCats + it },
                    onRemove = { draftCats = draftCats - it }
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Change Contrast:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dDev = false }) {
                        RadioButton(selected = !dDev, onClick = { dDev = false })
                        Text("Indicator", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dDev = true }) {
                        RadioButton(selected = dDev, onClick = { dDev = true })
                        Text("Deviation", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Reference Category:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dFirst = false }) {
                        RadioButton(selected = !dFirst, onClick = { dFirst = false })
                        Text("Last", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { dFirst = true }) {
                        RadioButton(selected = dFirst, onClick = { dFirst = true })
                        Text("First", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        LogisticSub.SAVE -> {
            var dProb by remember(saveProb) { mutableStateOf(saveProb) }
            var dGrp by remember(saveGrp) { mutableStateOf(saveGrp) }
            var dRes by remember(saveResid) { mutableStateOf(saveResid) }
            SpssSubDialog(
                title = "Logistic Regression: Save",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    saveProb = dProb
                    saveGrp = dGrp
                    saveResid = dRes
                    activeSub = LogisticSub.NONE
                }
            ) {
                Text("Predicted Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Probabilities (PRE_1)", dProb) { dProb = it }
                DialogCheckboxRow("Group membership (PGR_1)", dGrp) { dGrp = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Residuals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Unstandardized, Logit, Studentized, Standardized & Deviance (RES_1, LRE_1, SRE_1, ZRE_1, DEV_1)", dRes) { dRes = it }
            }
        }
        LogisticSub.OPTIONS -> {
            var dHL by remember(incHL) { mutableStateOf(incHL) }
            var dCorr by remember(incCorrEst) { mutableStateOf(incCorrEst) }
            var dCase by remember(incCasewise) { mutableStateOf(incCasewise) }
            var dOutStr by remember(outlierCut) { mutableStateOf(String.format(Locale.US, "%.1f", outlierCut)) }
            var dPlot by remember(incClassPlot) { mutableStateOf(incClassPlot) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            var dCutStr by remember(cutoff) { mutableStateOf(String.format(Locale.US, "%.2f", cutoff)) }
            var dPinStr by remember(entryAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", entryAlpha)) }
            var dPoutStr by remember(removalAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", removalAlpha)) }
            SpssSubDialog(
                title = "Logistic Regression: Options",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    incHL = dHL
                    incCorrEst = dCorr
                    incCasewise = dCase
                    outlierCut = (com.example.model.toLocalizedDoubleOrNull(dOutStr) ?: 2.0).coerceIn(1.0, 5.0)
                    incClassPlot = dPlot
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    cutoff = (com.example.model.toLocalizedDoubleOrNull(dCutStr) ?: 0.50).coerceIn(0.01, 0.99)
                    entryAlpha = (com.example.model.toLocalizedDoubleOrNull(dPinStr) ?: 0.05).coerceIn(0.001, 0.50)
                    removalAlpha = (com.example.model.toLocalizedDoubleOrNull(dPoutStr) ?: 0.10).coerceIn(0.001, 0.99)
                    activeSub = LogisticSub.NONE
                }
            ) {
                Text("Statistics and Plots", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Classification plots", dPlot) { dPlot = it }
                DialogCheckboxRow("Hosmer-Lemeshow goodness-of-fit", dHL) { dHL = it }
                DialogCheckboxRow("Casewise listing of residuals (Outliers)", dCase) { dCase = it }
                if (dCase) {
                    OutlinedTextField(
                        value = dOutStr,
                        onValueChange = { dOutStr = it },
                        label = { Text("Outliers outside (std dev)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                DialogCheckboxRow("Correlations of estimates", dCorr) { dCorr = it }
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                OutlinedTextField(
                    value = dCutStr,
                    onValueChange = { dCutStr = it },
                    label = { Text("Classification cutoff (0.01 - 0.99)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dPinStr,
                        onValueChange = { dPinStr = it },
                        label = { Text("Stepwise Entry (PIN)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dPoutStr,
                        onValueChange = { dPoutStr = it },
                        label = { Text("Removal (POUT)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        LogisticSub.NONE -> {}
    }
}

@Composable
fun DiscriminantAnalysisDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (DiscriminantAnalysisUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var minStr by remember { mutableStateOf("1") }
    var maxStr by remember { mutableStateOf("3") }
    var indepVars by remember { mutableStateOf(listOf<String>()) }
    var selectionVar by remember { mutableStateOf<String?>(null) }
    var selectionVal by remember { mutableStateOf("") }
    var useStepwise by remember { mutableStateOf(false) }
    var fEntryStr by remember { mutableStateOf("3.84") }
    var fRemStr by remember { mutableStateOf("2.71") }

    var priorsEqual by remember { mutableStateOf(true) }
    var incDesc by remember { mutableStateOf(true) }
    var incAnova by remember { mutableStateOf(true) }
    var incBoxM by remember { mutableStateOf(true) }
    var incStructure by remember { mutableStateOf(true) }
    var incFisher by remember { mutableStateOf(true) }
    var incUnstd by remember { mutableStateOf(false) }
    var incSepCov by remember { mutableStateOf(false) }
    var incCasewise by remember { mutableStateOf(false) }
    var incCombPlot by remember { mutableStateOf(true) }
    var looCv by remember { mutableStateOf(true) }
    var saveScores by remember { mutableStateOf(false) }
    var saveGrp by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var activeSub by remember { mutableStateOf(DiscriminantSub.NONE) }

    val fEntry = (com.example.model.toLocalizedDoubleOrNull(fEntryStr) ?: 3.84).coerceIn(0.5, 25.0)
    val fRemoval = (com.example.model.toLocalizedDoubleOrNull(fRemStr) ?: 2.71).coerceIn(0.1, fEntry)

    SpssDialogShell(
        title = "Discriminant Analysis",
        subtitle = "Analyze > Classify > Discriminant...",
        onDismiss = onDismiss,
        okEnabled = groupVar != null && indepVars.isNotEmpty(),
        onOk = {
            onRun(
                DiscriminantAnalysisUiConfig(
                    groupVar = groupVar!!,
                    groupMin = com.example.model.toLocalizedDoubleOrNull(minStr),
                    groupMax = com.example.model.toLocalizedDoubleOrNull(maxStr),
                    indepVars = indepVars,
                    priorsEqual = priorsEqual,
                    includeDescriptives = incDesc,
                    includeAnova = incAnova,
                    includeBoxM = incBoxM,
                    includeStructureMatrix = incStructure,
                    includeFisherCoeffs = incFisher,
                    leaveOneOutCrossVal = looCv,
                    saveDiscScores = saveScores,
                    savePredGroup = saveGrp,
                    alpha = alpha,
                    useStepwiseWilks = useStepwise,
                    fEntry = fEntry,
                    fRemoval = fRemoval,
                    selectionVarName = selectionVar,
                    selectionValue = selectionVal.takeIf { selectionVar != null && it.isNotBlank() },
                    includeUnstandardizedCoeffs = incUnstd,
                    includeSeparateGroupCov = incSepCov,
                    includeCasewiseStats = incCasewise,
                    includeCombinedPlot = incCombPlot
                )
            )
        },
        onPaste = {
            val rng = if (minStr.isNotBlank() && maxStr.isNotBlank()) "(${minStr.trim()} ${maxStr.trim()})" else "(1 3)"
            val methodLine = if (useStepwise) "\n  /METHOD=WILKS\n  /FIN=$fEntry\n  /FOUT=$fRemoval" else ""
            val selLine = if (selectionVar != null && selectionVal.isNotBlank()) "\n  /SELECT=$selectionVar(${selectionVal.trim()})" else ""
            val statsToks = buildList {
                if (incDesc) add("MEAN STDDEV")
                if (incAnova) add("UNIVF")
                if (incBoxM) add("BOXM")
                if (incFisher) add("COEFF")
                if (incUnstd) add("RAW")
                if (incCasewise) add("CASES")
                add("TABLE")
                if (looCv) add("CROSSVAL")
            }.joinToString(" ")
            val plotLine = if (incCombPlot) "\n  /PLOT=COMBINED" else ""
            val saveToks = buildList { if (saveGrp) add("CLASS"); if (saveScores) add("SCORES") }
            val saveLine = if (saveToks.isNotEmpty()) "\n  /SAVE=${saveToks.joinToString(" ")}" else ""
            onPasteSyntax(
                "DISCRIMINANT\n  /GROUPS=$groupVar$rng\n  /VARIABLES=${indepVars.joinToString(" ")}$selLine$methodLine\n  /PRIORS=${if (priorsEqual) "EQUAL" else "SIZE"}\n  /STATISTICS=$statsToks$plotLine$saveLine."
            )
        },
        onReset = {
            groupVar = null; minStr = "1"; maxStr = "3"; indepVars = emptyList()
            selectionVar = null; selectionVal = ""; useStepwise = false; fEntryStr = "3.84"; fRemStr = "2.71"
            priorsEqual = true; incDesc = true; incAnova = true; incBoxM = true
            incStructure = true; incFisher = true; incUnstd = false; incSepCov = false
            incCasewise = false; incCombPlot = true; looCv = true
            saveScores = false; saveGrp = false; alpha = options.defaultAlpha
        }
    ) {
        SingleVariableSelector(
            label = "Grouping Variable:",
            variables = dataset.variables,
            selectedName = groupVar
        ) { picked ->
            groupVar = picked
            if (picked != null) indepVars = indepVars.filterNot { it == picked }
        }
        Spacer(Modifier.height(6.dp))
        Text("Define Range (optional, leave blank to use all groups):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = minStr, onValueChange = { minStr = it }, label = { Text("Minimum") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = maxStr, onValueChange = { maxStr = it }, label = { Text("Maximum") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        MultiVariableTransferBox(
            availableVariables = numVars.filter { it.name != groupVar && it.name != selectionVar },
            selectedNames = indepVars,
            targetTitle = "Independents:",
            onAdd = { indepVars = indepVars + it },
            onRemove = { indepVars = indepVars - it }
        )
        Spacer(Modifier.height(6.dp))
        Text("Variable Selection Method:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { useStepwise = false }) {
                RadioButton(selected = !useStepwise, onClick = { useStepwise = false })
                Text("Enter independents together", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { useStepwise = true }) {
                RadioButton(selected = useStepwise, onClick = { useStepwise = true })
                Text("Use stepwise (Wilks)", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (useStepwise) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = fEntryStr, onValueChange = { fEntryStr = it }, label = { Text("F to Enter") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = fRemStr, onValueChange = { fRemStr = it }, label = { Text("F to Remove") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector(
            label = "Selection Variable (Optional split):",
            variables = dataset.variables.filter { it.name != groupVar && it.name !in indepVars },
            selectedName = selectionVar,
            allowNone = true
        ) { selectionVar = it }
        if (selectionVar != null) {
            OutlinedTextField(
                value = selectionVal,
                onValueChange = { selectionVal = it },
                label = { Text("Value ($selectionVar = value)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Statistics...",
                onClick = { activeSub = DiscriminantSub.STATISTICS },
                modifier = Modifier.weight(1f),
                testTag = "discriminant_stats_btn"
            )
            SpssSubDialogButton(
                label = "Classify...",
                badge = if (looCv) "LOO" else null,
                onClick = { activeSub = DiscriminantSub.CLASSIFY },
                modifier = Modifier.weight(1f),
                testTag = "discriminant_classify_btn"
            )
            SpssSubDialogButton(
                label = "Save...",
                badge = if (saveScores || saveGrp) "On" else null,
                onClick = { activeSub = DiscriminantSub.SAVE },
                modifier = Modifier.weight(1f),
                testTag = "discriminant_save_btn"
            )
        }
    }

    when (activeSub) {
        DiscriminantSub.STATISTICS -> {
            var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
            var dAnova by remember(incAnova) { mutableStateOf(incAnova) }
            var dBoxM by remember(incBoxM) { mutableStateOf(incBoxM) }
            var dStruct by remember(incStructure) { mutableStateOf(incStructure) }
            var dFisher by remember(incFisher) { mutableStateOf(incFisher) }
            var dUnstd by remember(incUnstd) { mutableStateOf(incUnstd) }
            var dAlpha by remember(alpha) { mutableStateOf(alpha) }
            SpssSubDialog(
                title = "Discriminant Analysis: Statistics",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    incDesc = dDesc; incAnova = dAnova; incBoxM = dBoxM
                    incStructure = dStruct; incFisher = dFisher; incUnstd = dUnstd; alpha = dAlpha
                    activeSub = DiscriminantSub.NONE
                }
            ) {
                Text("Descriptives", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Means and Std. Deviations", dDesc) { dDesc = it }
                DialogCheckboxRow("Univariate ANOVAs (Tests of Equality of Group Means)", dAnova) { dAnova = it }
                DialogCheckboxRow("Box's M (Homogeneity of covariance matrices)", dBoxM) { dBoxM = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Function Coefficients & Matrices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Fisher's linear discriminant functions", dFisher) { dFisher = it }
                DialogCheckboxRow("Unstandardized canonical coefficients", dUnstd) { dUnstd = it }
                DialogCheckboxRow("Structure matrix (pooled within-groups correlations)", dStruct) { dStruct = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
            }
        }
        DiscriminantSub.CLASSIFY -> {
            var dPriorsEq by remember(priorsEqual) { mutableStateOf(priorsEqual) }
            var dLoo by remember(looCv) { mutableStateOf(looCv) }
            var dSepCov by remember(incSepCov) { mutableStateOf(incSepCov) }
            var dCases by remember(incCasewise) { mutableStateOf(incCasewise) }
            var dPlot by remember(incCombPlot) { mutableStateOf(incCombPlot) }
            SpssSubDialog(
                title = "Discriminant Analysis: Classification",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    priorsEqual = dPriorsEq; looCv = dLoo
                    incSepCov = dSepCov; incCasewise = dCases; incCombPlot = dPlot
                    activeSub = DiscriminantSub.NONE
                }
            ) {
                Text("Prior Probabilities", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dPriorsEq = true }) {
                    RadioButton(selected = dPriorsEq, onClick = { dPriorsEq = true })
                    Text("All groups equal", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dPriorsEq = false }) {
                    RadioButton(selected = !dPriorsEq, onClick = { dPriorsEq = false })
                    Text("Compute from group sizes", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Use Covariance Matrix", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dSepCov = false }) {
                    RadioButton(selected = !dSepCov, onClick = { dSepCov = false })
                    Text("Within-groups", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dSepCov = true }) {
                    RadioButton(selected = dSepCov, onClick = { dSepCov = true })
                    Text("Separate-groups", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Display & Plots", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Casewise results", dCases) { dCases = it }
                DialogCheckboxRow("Leave-one-out classification (Cross-validation)", dLoo) { dLoo = it }
                DialogCheckboxRow("Combined-groups scatter plot", dPlot) { dPlot = it }
            }
        }
        DiscriminantSub.SAVE -> {
            var dGrp by remember(saveGrp) { mutableStateOf(saveGrp) }
            var dScores by remember(saveScores) { mutableStateOf(saveScores) }
            SpssSubDialog(
                title = "Discriminant Analysis: Save",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    saveGrp = dGrp; saveScores = dScores
                    activeSub = DiscriminantSub.NONE
                }
            ) {
                DialogCheckboxRow("Predicted group membership (DGR_1)", dGrp) { dGrp = it }
                DialogCheckboxRow("Discriminant scores (DIS1_1, DIS2_1, ...)", dScores) { dScores = it }
            }
        }
        DiscriminantSub.NONE -> {}
    }
}
