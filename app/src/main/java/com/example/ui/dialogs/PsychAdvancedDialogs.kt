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

@Composable
fun BinaryLogisticDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (
        depVar: String,
        covariates: List<String>,
        categoricals: List<String>,
        method: LogisticMethod,
        entryAlpha: Double,
        removalAlpha: Double,
        cutoff: Double,
        confidenceLevel: Double,
        includeHosmerLemeshow: Boolean,
        savePredProb: Boolean,
        savePredGroup: Boolean
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var depVar by remember { mutableStateOf<String?>(null) }
    var covariates by remember { mutableStateOf(listOf<String>()) }
    var categoricals by remember { mutableStateOf(listOf<String>()) }
    var method by remember { mutableStateOf(LogisticMethod.ENTER) }
    var entryAlpha by remember { mutableStateOf(0.05) }
    var removalAlpha by remember { mutableStateOf(0.10) }
    var cutoff by remember { mutableStateOf(0.50) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var incHL by remember { mutableStateOf(true) }
    var saveProb by remember { mutableStateOf(false) }
    var saveGrp by remember { mutableStateOf(false) }
    var activeSub by remember { mutableStateOf(LogisticSub.NONE) }

    SpssDialogShell(
        title = "Logistic Regression",
        subtitle = "Analyze > Regression > Binary Logistic...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && covariates.isNotEmpty(),
        onOk = {
            onRun(
                depVar!!,
                covariates,
                categoricals.filter { it in covariates },
                method,
                entryAlpha,
                removalAlpha,
                cutoff,
                ciLevel,
                incHL,
                saveProb,
                saveGrp
            )
        },
        onPaste = {
            val catLine = if (categoricals.any { it in covariates }) {
                "\n  /CATEGORICAL=${categoricals.filter { it in covariates }.joinToString(" ")}"
            } else ""
            val saveToks = buildList { if (saveProb) add("PROB"); if (saveGrp) add("PGROUP") }
            val saveLine = if (saveToks.isNotEmpty()) "\n  /SAVE=${saveToks.joinToString(" ")}" else ""
            val printLine = if (incHL) "\n  /PRINT=GOODFIT CI(${(ciLevel * 100.0).toInt()})" else "\n  /PRINT=CI(${(ciLevel * 100.0).toInt()})"
            onPasteSyntax(
                "LOGISTIC REGRESSION VARIABLES $depVar\n  /METHOD=${method.syntaxKeyword} ${covariates.joinToString(" ")}$catLine$saveLine$printLine\n  /CRITERIA=PIN($entryAlpha) POUT($removalAlpha) CUT($cutoff)."
            )
        },
        onReset = {
            depVar = null
            covariates = emptyList()
            categoricals = emptyList()
            method = LogisticMethod.ENTER
            entryAlpha = 0.05
            removalAlpha = 0.10
            cutoff = 0.50
            ciLevel = 1.0 - options.defaultAlpha
            incHL = true
            saveProb = false
            saveGrp = false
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
            availableVariables = dataset.variables.filter { it.name != depVar },
            selectedNames = covariates,
            targetTitle = "Covariates:",
            onAdd = { covariates = covariates + it },
            onRemove = {
                covariates = covariates - it
                categoricals = categoricals - it
            }
        )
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
                badge = if (saveProb || saveGrp) "On" else null,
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
            val covVars = remember(dataset.variables, covariates) { dataset.variables.filter { it.name in covariates } }
            SpssSubDialog(
                title = "Logistic Regression: Define Categorical Variables",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    categoricals = draftCats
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
            }
        }
        LogisticSub.SAVE -> {
            var dProb by remember(saveProb) { mutableStateOf(saveProb) }
            var dGrp by remember(saveGrp) { mutableStateOf(saveGrp) }
            SpssSubDialog(
                title = "Logistic Regression: Save",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    saveProb = dProb
                    saveGrp = dGrp
                    activeSub = LogisticSub.NONE
                }
            ) {
                Text("Predicted Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Probabilities (saves PRE_1 variable)", dProb) { dProb = it }
                DialogCheckboxRow("Group membership (saves PGR_1 variable)", dGrp) { dGrp = it }
            }
        }
        LogisticSub.OPTIONS -> {
            var dHL by remember(incHL) { mutableStateOf(incHL) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            var dCutStr by remember(cutoff) { mutableStateOf(String.format(Locale.US, "%.2f", cutoff)) }
            var dPinStr by remember(entryAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", entryAlpha)) }
            var dPoutStr by remember(removalAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", removalAlpha)) }
            SpssSubDialog(
                title = "Logistic Regression: Options",
                onDismiss = { activeSub = LogisticSub.NONE },
                onContinue = {
                    incHL = dHL
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    cutoff = (com.example.model.toLocalizedDoubleOrNull(dCutStr) ?: 0.50).coerceIn(0.01, 0.99)
                    entryAlpha = (com.example.model.toLocalizedDoubleOrNull(dPinStr) ?: 0.05).coerceIn(0.001, 0.50)
                    removalAlpha = (com.example.model.toLocalizedDoubleOrNull(dPoutStr) ?: 0.10).coerceIn(0.001, 0.99)
                    activeSub = LogisticSub.NONE
                }
            ) {
                Text("Statistics and Plots", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Hosmer-Lemeshow goodness-of-fit test", dHL) { dHL = it }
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
    onRun: (
        groupVar: String,
        groupMin: Double?,
        groupMax: Double?,
        indepVars: List<String>,
        priorsEqual: Boolean,
        includeDescriptives: Boolean,
        includeAnova: Boolean,
        includeBoxM: Boolean,
        includeStructureMatrix: Boolean,
        includeFisherCoeffs: Boolean,
        leaveOneOutCrossVal: Boolean,
        saveDiscScores: Boolean,
        savePredGroup: Boolean,
        alpha: Double
    ) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var groupVar by remember { mutableStateOf<String?>(null) }
    var minStr by remember { mutableStateOf("1") }
    var maxStr by remember { mutableStateOf("3") }
    var indepVars by remember { mutableStateOf(listOf<String>()) }

    var priorsEqual by remember { mutableStateOf(true) }
    var incDesc by remember { mutableStateOf(true) }
    var incAnova by remember { mutableStateOf(true) }
    var incBoxM by remember { mutableStateOf(true) }
    var incStructure by remember { mutableStateOf(true) }
    var incFisher by remember { mutableStateOf(true) }
    var looCv by remember { mutableStateOf(true) }
    var saveScores by remember { mutableStateOf(false) }
    var saveGrp by remember { mutableStateOf(false) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var activeSub by remember { mutableStateOf(DiscriminantSub.NONE) }

    SpssDialogShell(
        title = "Discriminant Analysis",
        subtitle = "Analyze > Classify > Discriminant...",
        onDismiss = onDismiss,
        okEnabled = groupVar != null && indepVars.isNotEmpty(),
        onOk = {
            onRun(
                groupVar!!,
                com.example.model.toLocalizedDoubleOrNull(minStr),
                com.example.model.toLocalizedDoubleOrNull(maxStr),
                indepVars,
                priorsEqual,
                incDesc,
                incAnova,
                incBoxM,
                incStructure,
                incFisher,
                looCv,
                saveScores,
                saveGrp,
                alpha
            )
        },
        onPaste = {
            val rng = if (minStr.isNotBlank() && maxStr.isNotBlank()) "(${minStr.trim()} ${maxStr.trim()})" else "(1 3)"
            val statsToks = buildList {
                if (incDesc) add("MEAN STDDEV")
                if (incAnova) add("UNIVF")
                if (incBoxM) add("BOXM")
                if (incFisher) add("COEFF")
                add("TABLE")
                if (looCv) add("CROSSVAL")
            }.joinToString(" ")
            val saveToks = buildList { if (saveGrp) add("CLASS"); if (saveScores) add("SCORES") }
            val saveLine = if (saveToks.isNotEmpty()) "\n  /SAVE=${saveToks.joinToString(" ")}" else ""
            onPasteSyntax(
                "DISCRIMINANT\n  /GROUPS=$groupVar$rng\n  /VARIABLES=${indepVars.joinToString(" ")}\n  /PRIORS=${if (priorsEqual) "EQUAL" else "SIZE"}\n  /STATISTICS=$statsToks$saveLine."
            )
        },
        onReset = {
            groupVar = null
            minStr = "1"
            maxStr = "3"
            indepVars = emptyList()
            priorsEqual = true
            incDesc = true
            incAnova = true
            incBoxM = true
            incStructure = true
            incFisher = true
            looCv = true
            saveScores = false
            saveGrp = false
            alpha = options.defaultAlpha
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
            availableVariables = numVars.filter { it.name != groupVar },
            selectedNames = indepVars,
            targetTitle = "Independents:",
            onAdd = { indepVars = indepVars + it },
            onRemove = { indepVars = indepVars - it }
        )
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
            var dAlpha by remember(alpha) { mutableStateOf(alpha) }
            SpssSubDialog(
                title = "Discriminant Analysis: Statistics",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    incDesc = dDesc
                    incAnova = dAnova
                    incBoxM = dBoxM
                    incStructure = dStruct
                    incFisher = dFisher
                    alpha = dAlpha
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
                DialogCheckboxRow("Structure matrix (pooled within-groups correlations)", dStruct) { dStruct = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
            }
        }
        DiscriminantSub.CLASSIFY -> {
            var dPriorsEq by remember(priorsEqual) { mutableStateOf(priorsEqual) }
            var dLoo by remember(looCv) { mutableStateOf(looCv) }
            SpssSubDialog(
                title = "Discriminant Analysis: Classification",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    priorsEqual = dPriorsEq
                    looCv = dLoo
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
                Text("Display", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Leave-one-out classification (Cross-validation)", dLoo) { dLoo = it }
            }
        }
        DiscriminantSub.SAVE -> {
            var dGrp by remember(saveGrp) { mutableStateOf(saveGrp) }
            var dScores by remember(saveScores) { mutableStateOf(saveScores) }
            SpssSubDialog(
                title = "Discriminant Analysis: Save",
                onDismiss = { activeSub = DiscriminantSub.NONE },
                onContinue = {
                    saveGrp = dGrp
                    saveScores = dScores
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
