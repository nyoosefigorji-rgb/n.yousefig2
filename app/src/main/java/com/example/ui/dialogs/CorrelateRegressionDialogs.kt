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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import com.example.engine.CorrCoefficient
import com.example.engine.LinearRegressionSaveConfig
import com.example.engine.NonlinearPreset
import com.example.engine.RegressionMethod
import com.example.engine.SpearmanCiMethod
import com.example.model.AppOptions
import com.example.model.Dataset
import java.util.Locale

private enum class LinRegSub { NONE, STATISTICS, PLOTS, SAVE, OPTIONS }
private enum class BivCorrSub { NONE, OPTIONS, CI }

data class BivariateCorrUiConfig(
    val vars: List<String>,
    val coefficients: Set<CorrCoefficient>,
    val twoTailed: Boolean = true,
    val flagSignificant: Boolean = true,
    val alpha: Double = 0.05,
    val excludeListwise: Boolean = false,
    val includeDescriptives: Boolean = false,
    val includeCovariances: Boolean = false,
    val showLowerTriangleOnly: Boolean = false,
    val showDiagonal: Boolean = true,
    val estimateConfidenceIntervals: Boolean = false,
    val ciLevel: Double = 0.95,
    val pearsonBiasAdjustment: Boolean = false,
    val spearmanCiMethod: SpearmanCiMethod = SpearmanCiMethod.FIELLER,
    val withVars: List<String> = emptyList()
)

@Composable
fun BivariateCorrDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (BivariateCorrUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var useWithMode by remember { mutableStateOf(false) }
    var withVars by remember { mutableStateOf(listOf<String>()) }
    var coefs by remember { mutableStateOf(setOf(CorrCoefficient.PEARSON)) }
    var twoTailed by remember { mutableStateOf(true) }
    var flagSig by remember(options.highlightSigAtAlpha) { mutableStateOf(options.highlightSigAtAlpha) }
    var showLowerTriangle by remember { mutableStateOf(false) }
    var showDiagonal by remember { mutableStateOf(true) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var excludeListwise by remember(options.defaultMissingPairwise) { mutableStateOf(!options.defaultMissingPairwise) }
    var incDesc by remember { mutableStateOf(false) }
    var incCov by remember { mutableStateOf(false) }
    var estCi by remember { mutableStateOf(false) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var biasAdj by remember { mutableStateOf(false) }
    var spearmanMethod by remember { mutableStateOf(SpearmanCiMethod.FIELLER) }
    var activeSub by remember { mutableStateOf(BivCorrSub.NONE) }

    fun currentConfig() = BivariateCorrUiConfig(
        vars = selectedVars,
        coefficients = coefs,
        twoTailed = twoTailed,
        flagSignificant = flagSig,
        alpha = alpha,
        excludeListwise = excludeListwise,
        includeDescriptives = incDesc,
        includeCovariances = incCov,
        showLowerTriangleOnly = showLowerTriangle,
        showDiagonal = if (showLowerTriangle) showDiagonal else true,
        estimateConfidenceIntervals = estCi,
        ciLevel = ciLevel,
        pearsonBiasAdjustment = biasAdj,
        spearmanCiMethod = spearmanMethod,
        withVars = if (useWithMode) withVars else emptyList()
    )

    val okValid = if (useWithMode) {
        selectedVars.isNotEmpty() && withVars.isNotEmpty() && coefs.isNotEmpty()
    } else {
        selectedVars.size >= 2 && coefs.isNotEmpty()
    }

    SpssDialogShell(
        title = "Bivariate Correlations",
        subtitle = "Analyze > Correlate > Bivariate...",
        onDismiss = onDismiss,
        okEnabled = okValid,
        onOk = { onRun(currentConfig()) },
        onPaste = {
            val statsToks = buildList { if (incDesc) add("DESCRIPTIVES"); if (incCov) add("XPROD") }
            val statsLine = if (statsToks.isNotEmpty()) "\n  /STATISTICS=${statsToks.joinToString(" ")}" else ""
            val ciLine = if (estCi) "\n  /CI CILEVEL(${String.format(Locale.US, "%.1f", ciLevel * 100.0)}) BIAS(${if (biasAdj) "TRUE" else "FALSE"})" else ""
            val triLine = if (showLowerTriangle && !useWithMode) "\n  /FORMAT=LOWER${if (showDiagonal) "" else " NODIAG"}" else ""
            val missLine = if (excludeListwise) "\n  /MISSING=LISTWISE." else "\n  /MISSING=PAIRWISE."
            val withClause = if (useWithMode && withVars.isNotEmpty()) " WITH ${withVars.joinToString(" ")}" else ""
            onPasteSyntax(
                "CORRELATIONS\n  /VARIABLES=${selectedVars.joinToString(" ")}$withClause\n  /PRINT=${if (twoTailed) "TWOTAIL" else "ONETAIL"} ${if (flagSig) "SIG" else "NOSIG"}$statsLine$ciLine$triLine$missLine"
            )
        },
        onReset = {
            selectedVars = emptyList()
            useWithMode = false
            withVars = emptyList()
            coefs = setOf(CorrCoefficient.PEARSON)
            twoTailed = true
            flagSig = options.highlightSigAtAlpha
            showLowerTriangle = false
            showDiagonal = true
            alpha = options.defaultAlpha
            excludeListwise = !options.defaultMissingPairwise
            incDesc = false
            incCov = false
            estCi = false
            ciLevel = 1.0 - options.defaultAlpha
            biasAdj = false
            spearmanMethod = SpearmanCiMethod.FIELLER
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = numVars,
            selectedNames = selectedVars,
            targetTitle = if (useWithMode) "Row Variables:" else "Variables:",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        DialogCheckboxRow("Correlate rectangular matrix (WITH column variables)", useWithMode) {
            useWithMode = it
        }
        if (useWithMode) {
            MultiVariableTransferBox(
                availableVariables = numVars,
                selectedNames = withVars,
                targetTitle = "WITH Column Variables:",
                onAdd = { withVars = withVars + it },
                onRemove = { withVars = withVars - it }
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("Correlation Coefficients", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) {
            CorrCoefficient.entries.forEach { c ->
                DialogCheckboxRow(c.label, c in coefs, Modifier.weight(1f)) { chk ->
                    coefs = if (chk) coefs + c else coefs - c
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Test of Significance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { twoTailed = true }) {
                RadioButton(selected = twoTailed, onClick = { twoTailed = true })
                Text("Two-tailed", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { twoTailed = false }) {
                RadioButton(selected = !twoTailed, onClick = { twoTailed = false })
                Text("One-tailed", style = MaterialTheme.typography.bodySmall)
            }
        }
        DialogCheckboxRow("Flag significant correlations (* p<.05, ** p<.01)", flagSig) { flagSig = it }
        DialogCheckboxRow("Show only the lower triangle", showLowerTriangle) { showLowerTriangle = it }
        if (showLowerTriangle) {
            DialogCheckboxRow("Show diagonal", showDiagonal) { showDiagonal = it }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Confidence Interval...",
                badge = if (estCi) "${(ciLevel * 100.0).toInt()}%" else null,
                onClick = { activeSub = BivCorrSub.CI },
                modifier = Modifier.weight(1f),
                testTag = "bivar_corr_ci_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
                onClick = { activeSub = BivCorrSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "bivar_corr_options_btn"
            )
        }
    }

    when (activeSub) {
        BivCorrSub.OPTIONS -> {
            var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
            var dCov by remember(incCov) { mutableStateOf(incCov) }
            var dListwise by remember(excludeListwise) { mutableStateOf(excludeListwise) }
            var dAlpha by remember(alpha) { mutableStateOf(alpha) }
            SpssSubDialog(
                title = "Bivariate Correlations: Options",
                onDismiss = { activeSub = BivCorrSub.NONE },
                onContinue = {
                    incDesc = dDesc; incCov = dCov; excludeListwise = dListwise; alpha = dAlpha
                    activeSub = BivCorrSub.NONE
                }
            ) {
                Text("Statistics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Means and standard deviations", dDesc) { dDesc = it }
                DialogCheckboxRow("Cross-product deviations and covariances", dCov) { dCov = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = false }) {
                    RadioButton(selected = !dListwise, onClick = { dListwise = false })
                    Text("Exclude cases pairwise", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dListwise = true }) {
                    RadioButton(selected = dListwise, onClick = { dListwise = true })
                    Text("Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
            }
        }
        BivCorrSub.CI -> {
            var dEst by remember(estCi) { mutableStateOf(estCi) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            var dBias by remember(biasAdj) { mutableStateOf(biasAdj) }
            var dSpearman by remember(spearmanMethod) { mutableStateOf(spearmanMethod) }
            SpssSubDialog(
                title = "Bivariate Correlations: Confidence Intervals",
                onDismiss = { activeSub = BivCorrSub.NONE },
                onContinue = {
                    estCi = dEst
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    biasAdj = dBias
                    spearmanMethod = dSpearman
                    activeSub = BivCorrSub.NONE
                }
            ) {
                DialogCheckboxRow("Estimate confidence intervals of bivariate correlation parameters", dEst) { dEst = it }
                if (dEst) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Pearson Correlation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    DialogCheckboxRow("Bias adjustment", dBias) { dBias = it }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Spearman's rho variance estimation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SpearmanCiMethod.entries.forEach { sm ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dSpearman = sm }) {
                            RadioButton(selected = dSpearman == sm, onClick = { dSpearman = sm })
                            Text(sm.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        BivCorrSub.NONE -> {}
    }
}

@Composable
fun PartialCorrDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (List<String>, List<String>, Boolean, Double, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var mainVars by remember { mutableStateOf(listOf<String>()) }
    var controlVars by remember { mutableStateOf(listOf<String>()) }
    var twoTailed by remember { mutableStateOf(true) }
    var alpha by remember(options.defaultAlpha) { mutableStateOf(options.defaultAlpha) }
    var incDesc by remember { mutableStateOf(false) }
    var incZeroOrder by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Partial Correlations",
        subtitle = "Analyze > Correlate > Partial...",
        onDismiss = onDismiss,
        okEnabled = mainVars.size >= 2 && controlVars.isNotEmpty(),
        onOk = { onRun(mainVars, controlVars, twoTailed, alpha, incDesc, incZeroOrder) },
        onPaste = {
            val statToks = buildList { if (incDesc) add("DESCRIPTIVES"); if (incZeroOrder) add("CORR") }
            val statLine = if (statToks.isNotEmpty()) "\n  /STATISTICS=${statToks.joinToString(" ")}" else ""
            onPasteSyntax(
                "PARTIAL CORR\n  /VARIABLES=${mainVars.joinToString(" ")} BY ${controlVars.joinToString(" ")}\n  /SIGNIFICANCE=${if (twoTailed) "TWOTAIL" else "ONETAIL"}$statLine\n  /MISSING=LISTWISE."
            )
        },
        onReset = {
            mainVars = emptyList(); controlVars = emptyList(); twoTailed = true
            alpha = options.defaultAlpha; incDesc = false; incZeroOrder = true
        }
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Variables (${mainVars.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Controlling for (${controlVars.size})") })
        }
        Spacer(Modifier.height(8.dp))
        if (tab == 0) {
            MultiVariableTransferBox(
                availableVariables = numVars.filterNot { it.name in controlVars },
                selectedNames = mainVars,
                targetTitle = "Variables (>=2):",
                onAdd = { mainVars = mainVars + it },
                onRemove = { mainVars = mainVars - it }
            )
        } else {
            MultiVariableTransferBox(
                availableVariables = numVars.filterNot { it.name in mainVars },
                selectedNames = controlVars,
                targetTitle = "Controlling for:",
                onAdd = { controlVars = controlVars + it },
                onRemove = { controlVars = controlVars - it }
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { twoTailed = true }) {
                RadioButton(selected = twoTailed, onClick = { twoTailed = true })
                Text("Two-tailed", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { twoTailed = false }) {
                RadioButton(selected = !twoTailed, onClick = { twoTailed = false })
                Text("One-tailed", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(6.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "α=${String.format(Locale.US, "%.2f", alpha).removePrefix("0")}",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "partial_corr_options_btn"
        )
    }

    if (showOptions) {
        var dDesc by remember(incDesc) { mutableStateOf(incDesc) }
        var dZero by remember(incZeroOrder) { mutableStateOf(incZeroOrder) }
        var dAlpha by remember(alpha) { mutableStateOf(alpha) }
        SpssSubDialog(
            title = "Partial Correlations: Options",
            onDismiss = { showOptions = false },
            onContinue = {
                incDesc = dDesc; incZeroOrder = dZero; alpha = dAlpha
                showOptions = false
            }
        ) {
            DialogCheckboxRow("Means and standard deviations", dDesc) { dDesc = it }
            DialogCheckboxRow("Zero-order correlations", dZero) { dZero = it }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = false)
        }
    }
}

data class LinearRegressionUiConfig(
    val depVar: String,
    val blocks: List<List<String>>,
    val method: RegressionMethod = RegressionMethod.ENTER,
    val caseLabelsVar: String? = null,
    val includeEstimates: Boolean = true,
    val includeModelFit: Boolean = true,
    val includeCovarianceMatrix: Boolean = false,
    val includeCollinearityDiagnostics: Boolean = false,
    val vif: Boolean = true,
    val dw: Boolean = true,
    val r2Change: Boolean = true,
    val ci: Boolean = true,
    val entryAlpha: Double = 0.05,
    val removalAlpha: Double = 0.10,
    val confidenceLevel: Double = 0.95,
    val includeConstant: Boolean = true,
    val includeDescriptives: Boolean = false,
    val includePartPartial: Boolean = true,
    val includeScatterZresidZpred: Boolean = false,
    val includeHistPlot: Boolean = false,
    val includeNormalPpPlot: Boolean = false,
    val includeCasewiseOutliers: Boolean = false,
    val missingMode: String = "LISTWISE",
    val saveConfig: LinearRegressionSaveConfig = LinearRegressionSaveConfig()
)

@Composable
fun LinearRegressionDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (LinearRegressionUiConfig) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(null) }
    var blocks by remember { mutableStateOf(listOf(emptyList<String>())) }
    var activeBlock by remember { mutableIntStateOf(0) }
    var method by remember { mutableStateOf(RegressionMethod.ENTER) }
    var caseLabelsVar by remember { mutableStateOf<String?>(null) }

    var incEstimates by remember { mutableStateOf(true) }
    var incModelFit by remember { mutableStateOf(true) }
    var incCovMat by remember { mutableStateOf(false) }
    var incCollinDiag by remember { mutableStateOf(false) }
    var showVif by remember { mutableStateOf(true) }
    var showDw by remember { mutableStateOf(true) }
    var showR2Change by remember { mutableStateOf(true) }
    var showCi by remember { mutableStateOf(true) }
    var incDescriptives by remember { mutableStateOf(false) }
    var incPartPartial by remember { mutableStateOf(true) }
    var incCasewise by remember { mutableStateOf(false) }
    var incScatterPlot by remember { mutableStateOf(false) }
    var incHistPlot by remember { mutableStateOf(false) }
    var incNormalPpPlot by remember { mutableStateOf(false) }
    var entryAlpha by remember { mutableStateOf(0.05) }
    var removalAlpha by remember { mutableStateOf(0.10) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var includeConstant by remember { mutableStateOf(true) }
    var missingMode by remember(options.defaultMissingPairwise) {
        mutableStateOf(if (options.defaultMissingPairwise) "PAIRWISE" else "LISTWISE")
    }
    var saveConfig by remember { mutableStateOf(LinearRegressionSaveConfig()) }
    var activeSub by remember { mutableStateOf(LinRegSub.NONE) }

    val nonEmptyBlocks = blocks.filter { it.isNotEmpty() }

    fun currentConfig() = LinearRegressionUiConfig(
        depVar = depVar!!,
        blocks = nonEmptyBlocks,
        method = method,
        caseLabelsVar = caseLabelsVar,
        includeEstimates = incEstimates,
        includeModelFit = incModelFit,
        includeCovarianceMatrix = incCovMat,
        includeCollinearityDiagnostics = incCollinDiag,
        vif = showVif,
        dw = showDw,
        r2Change = showR2Change,
        ci = showCi,
        entryAlpha = entryAlpha,
        removalAlpha = removalAlpha,
        confidenceLevel = ciLevel,
        includeConstant = includeConstant,
        includeDescriptives = incDescriptives,
        includePartPartial = incPartPartial,
        includeScatterZresidZpred = incScatterPlot,
        includeHistPlot = incHistPlot,
        includeNormalPpPlot = incNormalPpPlot,
        includeCasewiseOutliers = incCasewise,
        missingMode = missingMode,
        saveConfig = saveConfig
    )

    SpssDialogShell(
        title = "Linear Regression",
        subtitle = "Analyze > Regression > Linear...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && nonEmptyBlocks.isNotEmpty(),
        onOk = { onRun(currentConfig()) },
        onPaste = {
            val methodTok = method.name
            val enterLines = nonEmptyBlocks.joinToString("\n  ") { "/METHOD=$methodTok ${it.joinToString(" ")}" }
            val statsToks = buildList {
                if (incEstimates) add("COEFF")
                add("OUTS")
                if (incModelFit) { add("R"); add("ANOVA") }
                if (incCovMat) add("BCOV")
                if (showVif || incCollinDiag) add("COLLIN TOL")
                if (showR2Change) add("CHANGE")
                if (incDescriptives) add("DEFAULTS")
                if (incPartPartial) add("ZPP")
                if (showCi) add("CI(${(ciLevel * 100.0).toInt()})")
            }.joinToString(" ")
            val residToks = buildList {
                if (showDw) add("DURBIN")
                if (incCasewise) add("OUTLIERS(3)")
                val rPlots = buildList { if (incHistPlot) add("HISTOGRAM(ZRESID)"); if (incNormalPpPlot) add("NORMPROB(ZRESID)") }
                if (rPlots.isNotEmpty()) addAll(rPlots)
            }
            val residLine = if (residToks.isNotEmpty()) "\n  /RESIDUALS=${residToks.joinToString(" ")}" else ""
            val plotLine = if (incScatterPlot) "\n  /SCATTERPLOT=(*ZRESID ,*ZPRED)" else ""
            val caseLblLine = if (caseLabelsVar != null) "\n  /CASEWISE PLOT(ZRESID) OUTLIERS(3) ID($caseLabelsVar)" else ""
            val saveToks = buildList {
                if (saveConfig.saveUnstdPred) add("PRED")
                if (saveConfig.saveStdPred) add("ZPRED")
                if (saveConfig.saveAdjPred) add("ADJPRED")
                if (saveConfig.saveSeMeanPred) add("MCIN")
                if (saveConfig.saveUnstdResid) add("RESID")
                if (saveConfig.saveStdResid) add("ZRESID")
                if (saveConfig.saveStudentizedResid) add("SRESID")
                if (saveConfig.saveDeletedResid) add("DRESID")
                if (saveConfig.saveStudDeletedResid) add("SDRESID")
                if (saveConfig.saveMahalanobis) add("MAHAL")
                if (saveConfig.saveCooks) add("COOK")
                if (saveConfig.saveLeverage) add("LEVER")
                if (saveConfig.saveDfBeta) add("DFBETA")
                if (saveConfig.saveSdfBeta) add("SDBETA")
                if (saveConfig.saveDfFit) add("DFFIT")
                if (saveConfig.saveSdfFit) add("SDFIT")
            }
            val saveLine = if (saveToks.isNotEmpty()) "\n  /SAVE ${saveToks.joinToString(" ")}" else ""
            onPasteSyntax(
                "REGRESSION\n  /MISSING=$missingMode\n  /STATISTICS=$statsToks\n  /CRITERIA=PIN($entryAlpha) POUT($removalAlpha)\n  /${if (includeConstant) "ORIGIN" else "NOORIGIN"}\n  /DEPENDENT $depVar\n  $enterLines$residLine$caseLblLine$plotLine$saveLine."
            )
        },
        onReset = {
            depVar = null; blocks = listOf(emptyList()); activeBlock = 0
            method = RegressionMethod.ENTER; caseLabelsVar = null
            incEstimates = true; incModelFit = true; incCovMat = false; incCollinDiag = false
            showVif = true; showDw = true; showR2Change = true; showCi = true
            incDescriptives = false; incPartPartial = true; incCasewise = false
            incScatterPlot = false; incHistPlot = false; incNormalPpPlot = false
            entryAlpha = 0.05; removalAlpha = 0.10
            ciLevel = 1.0 - options.defaultAlpha
            includeConstant = true
            missingMode = if (options.defaultMissingPairwise) "PAIRWISE" else "LISTWISE"
            saveConfig = LinearRegressionSaveConfig()
        }
    ) {
        SingleVariableSelector("Dependent:", numVars, depVar) {
            depVar = it
            blocks = blocks.map { blk -> blk.filterNot { v -> v == it } }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Block ${activeBlock + 1} of ${blocks.size}:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { if (activeBlock > 0) activeBlock-- }, enabled = activeBlock > 0) { Text("< Previous") }
                Button(
                    onClick = {
                        if (activeBlock == blocks.lastIndex) blocks = blocks + listOf(emptyList())
                        activeBlock++
                    },
                    enabled = blocks[activeBlock].isNotEmpty()
                ) { Text(if (activeBlock == blocks.lastIndex) "Next Block >" else "Next >") }
            }
        }
        Spacer(Modifier.height(4.dp))
        val usedInOtherBlocks = blocks.flatMapIndexed { idx, list -> if (idx == activeBlock) emptyList() else list }.toSet()
        MultiVariableTransferBox(
            availableVariables = numVars.filter { it.name != depVar && it.name !in usedInOtherBlocks },
            selectedNames = blocks[activeBlock],
            targetTitle = "Independent(s) B${activeBlock + 1}:",
            onAdd = { name -> blocks = blocks.mapIndexed { idx, l -> if (idx == activeBlock) l + name else l } },
            onRemove = { name -> blocks = blocks.mapIndexed { idx, l -> if (idx == activeBlock) l - name else l } }
        )
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector(
            label = "Case Labels (optional):",
            variables = dataset.variables.filter { it.name != depVar },
            selectedName = caseLabelsVar
        ) { caseLabelsVar = it }
        Spacer(Modifier.height(8.dp))
        Text("Method:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RegressionMethod.entries.take(3).forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { method = m }) {
                    RadioButton(selected = method == m, onClick = { method = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RegressionMethod.entries.drop(3).forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { method = m }) {
                    RadioButton(selected = method == m, onClick = { method = m })
                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Statistics...",
                onClick = { activeSub = LinRegSub.STATISTICS },
                modifier = Modifier.weight(1f),
                testTag = "linreg_statistics_btn"
            )
            SpssSubDialogButton(
                label = "Plots...",
                badge = if (incScatterPlot || incHistPlot || incNormalPpPlot) "On" else null,
                onClick = { activeSub = LinRegSub.PLOTS },
                modifier = Modifier.weight(1f),
                testTag = "linreg_plots_btn"
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpssSubDialogButton(
                label = "Save...",
                badge = if (saveConfig.anySelected) "On" else null,
                onClick = { activeSub = LinRegSub.SAVE },
                modifier = Modifier.weight(1f),
                testTag = "linreg_save_btn"
            )
            SpssSubDialogButton(
                label = "Options...",
                badge = missingMode.take(4),
                onClick = { activeSub = LinRegSub.OPTIONS },
                modifier = Modifier.weight(1f),
                testTag = "linreg_options_btn"
            )
        }
    }

    when (activeSub) {
        LinRegSub.STATISTICS -> {
            var dEst by remember(incEstimates) { mutableStateOf(incEstimates) }
            var dFit by remember(incModelFit) { mutableStateOf(incModelFit) }
            var dCov by remember(incCovMat) { mutableStateOf(incCovMat) }
            var dColDiag by remember(incCollinDiag) { mutableStateOf(incCollinDiag) }
            var dR2c by remember(showR2Change) { mutableStateOf(showR2Change) }
            var dVif by remember(showVif) { mutableStateOf(showVif) }
            var dDw by remember(showDw) { mutableStateOf(showDw) }
            var dCi by remember(showCi) { mutableStateOf(showCi) }
            var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
            var dDesc by remember(incDescriptives) { mutableStateOf(incDescriptives) }
            var dPart by remember(incPartPartial) { mutableStateOf(incPartPartial) }
            var dOutliers by remember(incCasewise) { mutableStateOf(incCasewise) }
            SpssSubDialog(
                title = "Linear Regression: Statistics",
                onDismiss = { activeSub = LinRegSub.NONE },
                onContinue = {
                    incEstimates = dEst; incModelFit = dFit; incCovMat = dCov; incCollinDiag = dColDiag
                    showR2Change = dR2c; showVif = dVif; showDw = dDw; showCi = dCi
                    ciLevel = (1.0 - dAlpha).coerceIn(0.50, 0.999)
                    incDescriptives = dDesc; incPartPartial = dPart; incCasewise = dOutliers
                    activeSub = LinRegSub.NONE
                }
            ) {
                Text("Regression Coefficients", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Estimates", dEst) { dEst = it }
                DialogCheckboxRow("Confidence intervals for B", dCi) { dCi = it }
                if (dCi) {
                    SpssAlphaCiSelector(alpha = dAlpha, onAlphaChange = { dAlpha = it }, showAsConfidence = true)
                }
                DialogCheckboxRow("Covariance matrix (Correlations & Covariances)", dCov) { dCov = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DialogCheckboxRow("Model fit", dFit) { dFit = it }
                DialogCheckboxRow("R squared change", dR2c) { dR2c = it }
                DialogCheckboxRow("Descriptives", dDesc) { dDesc = it }
                DialogCheckboxRow("Part and partial correlations", dPart) { dPart = it }
                DialogCheckboxRow("Tolerance & VIF", dVif) { dVif = it }
                DialogCheckboxRow("Collinearity diagnostics", dColDiag) { dColDiag = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Residuals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Durbin-Watson", dDw) { dDw = it }
                DialogCheckboxRow("Casewise diagnostics (Outliers outside 3 SD)", dOutliers) { dOutliers = it }
            }
        }
        LinRegSub.PLOTS -> {
            var dScatter by remember(incScatterPlot) { mutableStateOf(incScatterPlot) }
            var dHist by remember(incHistPlot) { mutableStateOf(incHistPlot) }
            var dPp by remember(incNormalPpPlot) { mutableStateOf(incNormalPpPlot) }
            SpssSubDialog(
                title = "Linear Regression: Plots",
                onDismiss = { activeSub = LinRegSub.NONE },
                onContinue = {
                    incScatterPlot = dScatter; incHistPlot = dHist; incNormalPpPlot = dPp
                    activeSub = LinRegSub.NONE
                }
            ) {
                Text("Scatterplot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Y: *ZRESID vs X: *ZPRED", dScatter) { dScatter = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Standardized Residual Plots", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Histogram", dHist) { dHist = it }
                DialogCheckboxRow("Normal probability plot (P-P Plot)", dPp) { dPp = it }
            }
        }
        LinRegSub.OPTIONS -> {
            var dPinStr by remember(entryAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", entryAlpha)) }
            var dPoutStr by remember(removalAlpha) { mutableStateOf(String.format(Locale.US, "%.2f", removalAlpha)) }
            var dConst by remember(includeConstant) { mutableStateOf(includeConstant) }
            var dMiss by remember(missingMode) { mutableStateOf(missingMode) }
            SpssSubDialog(
                title = "Linear Regression: Options",
                onDismiss = { activeSub = LinRegSub.NONE },
                onContinue = {
                    entryAlpha = (com.example.model.toLocalizedDoubleOrNull(dPinStr) ?: 0.05).coerceIn(0.001, 0.50)
                    removalAlpha = (com.example.model.toLocalizedDoubleOrNull(dPoutStr) ?: 0.10).coerceIn(0.001, 0.99)
                    includeConstant = dConst
                    missingMode = dMiss
                    activeSub = LinRegSub.NONE
                }
            ) {
                Text("Stepping Method Criteria (F probability)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dPinStr, onValueChange = { dPinStr = it }, label = { Text("Entry (PIN)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dPoutStr, onValueChange = { dPoutStr = it }, label = { Text("Removal (POUT)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                DialogCheckboxRow("Include constant in equation (Intercept)", dConst) { dConst = it }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Missing Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                listOf("LISTWISE" to "Exclude cases listwise", "PAIRWISE" to "Exclude cases pairwise", "MEANSUB" to "Replace with mean").forEach { (code, lbl) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dMiss = code }) {
                        RadioButton(selected = dMiss == code, onClick = { dMiss = code })
                        Text(lbl, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        LinRegSub.SAVE -> {
            var draft by remember(saveConfig) { mutableStateOf(saveConfig) }
            SpssSubDialog(
                title = "Linear Regression: Save",
                onDismiss = { activeSub = LinRegSub.NONE },
                onContinue = {
                    saveConfig = draft
                    activeSub = LinRegSub.NONE
                }
            ) {
                Text("Predicted Values", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Unstandardized (PRE_1)", draft.saveUnstdPred) { draft = draft.copy(saveUnstdPred = it) }
                DialogCheckboxRow("Standardized (ZPR_1)", draft.saveStdPred) { draft = draft.copy(saveStdPred = it) }
                DialogCheckboxRow("Adjusted (ADJ_1)", draft.saveAdjPred) { draft = draft.copy(saveAdjPred = it) }
                DialogCheckboxRow("S.E. of mean predictions (SEP_1)", draft.saveSeMeanPred) { draft = draft.copy(saveSeMeanPred = it) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Residuals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Unstandardized (RES_1)", draft.saveUnstdResid) { draft = draft.copy(saveUnstdResid = it) }
                DialogCheckboxRow("Standardized (ZRE_1)", draft.saveStdResid) { draft = draft.copy(saveStdResid = it) }
                DialogCheckboxRow("Studentized (SRE_1)", draft.saveStudentizedResid) { draft = draft.copy(saveStudentizedResid = it) }
                DialogCheckboxRow("Deleted (DRE_1)", draft.saveDeletedResid) { draft = draft.copy(saveDeletedResid = it) }
                DialogCheckboxRow("Studentized deleted (SDR_1)", draft.saveStudDeletedResid) { draft = draft.copy(saveStudDeletedResid = it) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Distances", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("Mahalanobis (MAH_1)", draft.saveMahalanobis) { draft = draft.copy(saveMahalanobis = it) }
                DialogCheckboxRow("Cook's (COO_1)", draft.saveCooks) { draft = draft.copy(saveCooks = it) }
                DialogCheckboxRow("Leverage values (LEV_1)", draft.saveLeverage) { draft = draft.copy(saveLeverage = it) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Influence Statistics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DialogCheckboxRow("DfBeta(s)", draft.saveDfBeta) { draft = draft.copy(saveDfBeta = it) }
                DialogCheckboxRow("Standardized DfBeta(s)", draft.saveSdfBeta) { draft = draft.copy(saveSdfBeta = it) }
                DialogCheckboxRow("DfFit", draft.saveDfFit) { draft = draft.copy(saveDfFit = it) }
                DialogCheckboxRow("Standardized DfFit", draft.saveSdfFit) { draft = draft.copy(saveSdfFit = it) }
            }
        }
        LinRegSub.NONE -> {}
    }
}

@Composable
fun MediationSobelDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (String, String, String, Double) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var xVar by remember { mutableStateOf<String?>(null) }
    var mVar by remember { mutableStateOf<String?>(null) }
    var yVar by remember { mutableStateOf<String?>(null) }
    var slot by remember { mutableIntStateOf(0) }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Mediation & Path Analysis (Baron-Kenny / Sobel)",
        subtitle = "Analyze > Regression > Mediation & Path...",
        onDismiss = onDismiss,
        okEnabled = xVar != null && mVar != null && yVar != null && setOf(xVar, mVar, yVar).size == 3,
        onOk = { onRun(xVar!!, mVar!!, yVar!!, ciLevel) },
        onPaste = {
            onPasteSyntax(
                "* Mediation & Path Analysis (Baron-Kenny / Sobel, ${(ciLevel * 100.0).toInt()}% CI).\nREGRESSION /DEPENDENT $mVar /METHOD=ENTER $xVar.\nREGRESSION /DEPENDENT $yVar /METHOD=ENTER $xVar $mVar."
            )
        },
        onReset = { xVar = null; mVar = null; yVar = null; slot = 0; ciLevel = 1.0 - options.defaultAlpha }
    ) {
        Text("Model: X (Predictor) → M (Mediator) → Y (Outcome)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(Triple("X (Predictor)", xVar, 0), Triple("M (Mediator)", mVar, 1), Triple("Y (Outcome)", yVar, 2)).forEach { (lbl, valName, idx) ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (slot == idx) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                        .border(if (slot == idx) 1.5.dp else 1.dp, if (slot == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .clickable { slot = idx }
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text(lbl, style = MaterialTheme.typography.labelSmall)
                        Text(valName ?: "(tap var)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector(
            label = "Select variable for ${when (slot) { 0 -> "X"; 1 -> "M"; else -> "Y" }}:",
            variables = numVars,
            selectedName = when (slot) { 0 -> xVar; 1 -> mVar; else -> yVar }
        ) { picked ->
            when (slot) {
                0 -> { xVar = picked; if (mVar == null) slot = 1 }
                1 -> { mVar = picked; if (yVar == null) slot = 2 }
                else -> yVar = picked
            }
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "${(ciLevel * 100.0).toInt()}%",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "mediation_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
        SpssSubDialog(
            title = "Mediation Analysis: Options",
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

@Composable
fun NonlinearRegressionDialog(
    dataset: Dataset,
    options: AppOptions,
    onDismiss: () -> Unit,
    onRun: (String, String, NonlinearPreset, DoubleArray, Double) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var depVar by remember { mutableStateOf<String?>(null) }
    var indepVar by remember { mutableStateOf<String?>(null) }
    var preset by remember { mutableStateOf(NonlinearPreset.EXPONENTIAL) }
    var b1Str by remember { mutableStateOf("1.0") }
    var b2Str by remember { mutableStateOf("0.1") }
    var b3Str by remember { mutableStateOf("1.0") }
    var ciLevel by remember(options.defaultAlpha) { mutableStateOf(1.0 - options.defaultAlpha) }
    var showOptions by remember { mutableStateOf(false) }

    SpssDialogShell(
        title = "Nonlinear Regression (Levenberg-Marquardt)",
        subtitle = "Analyze > Regression > Nonlinear...",
        onDismiss = onDismiss,
        okEnabled = depVar != null && indepVar != null && depVar != indepVar,
        onOk = {
            val init = doubleArrayOf(
                com.example.model.toLocalizedDoubleOrNull(b1Str) ?: 1.0,
                com.example.model.toLocalizedDoubleOrNull(b2Str) ?: 0.1,
                com.example.model.toLocalizedDoubleOrNull(b3Str) ?: 1.0
            )
            onRun(depVar!!, indepVar!!, preset, init, ciLevel)
        },
        onPaste = {
            val expr = preset.formula.replace("x", indepVar ?: "x")
            val params = if (preset.paramNames.size >= 3) "b1=$b1Str b2=$b2Str b3=$b3Str" else "b1=$b1Str b2=$b2Str"
            onPasteSyntax("MODEL PROGRAM $params.\nCOMPUTE PRED_ = $expr.\nNLR $depVar /PRED=PRED_.")
        },
        onReset = {
            depVar = null; indepVar = null; preset = NonlinearPreset.EXPONENTIAL
            b1Str = "1.0"; b2Str = "0.1"; b3Str = "1.0"; ciLevel = 1.0 - options.defaultAlpha
        }
    ) {
        SingleVariableSelector("Dependent Variable (Y):", numVars, depVar) { depVar = it }
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector("Independent Variable (X):", numVars.filter { it.name != depVar }, indepVar) { indepVar = it }
        Spacer(Modifier.height(8.dp))
        Text("Model Expression:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        NonlinearPreset.entries.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { preset = p }) {
                RadioButton(selected = preset == p, onClick = { preset = p })
                Text("${p.label} — ${p.formula}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("Starting Parameter Values:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = b1Str, onValueChange = { b1Str = it }, label = { Text("b1") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = b2Str, onValueChange = { b2Str = it }, label = { Text("b2") }, singleLine = true, modifier = Modifier.weight(1f))
            if (preset.paramNames.size >= 3) {
                OutlinedTextField(value = b3Str, onValueChange = { b3Str = it }, label = { Text("b3") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Options...",
            badge = "${(ciLevel * 100.0).toInt()}%",
            onClick = { showOptions = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "nonlinear_options_btn"
        )
    }

    if (showOptions) {
        var dAlpha by remember(ciLevel) { mutableStateOf(1.0 - ciLevel) }
        SpssSubDialog(
            title = "Nonlinear Regression: Options",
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
