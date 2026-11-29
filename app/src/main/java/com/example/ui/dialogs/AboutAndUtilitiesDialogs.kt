package com.example.ui.dialogs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedIntOrNull
import com.example.R
import com.example.engine.MemoryResourceGuard
import com.example.engine.PowerTestType
import com.example.i18n.LocalAppStrings
import com.example.model.Dataset
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import java.util.Locale

@Composable
fun AboutSoftwareDialog(
    onDismiss: () -> Unit,
    onOpenLegalAgreement: () -> Unit
) {
    val s = LocalAppStrings.current
    val memSummary = remember { MemoryResourceGuard.runtimeMemorySummary() }
    val bodyFont = if (s.isPersian) VazirmatnFamily else MaterialTheme.typography.bodyMedium.fontFamily

    SpssDialogShell(
        title = s.helpAboutSoftware,
        subtitle = s.appTitle,
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_app_logo),
                        contentDescription = s.appTitle,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .testTag("about_app_logo")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = s.appTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (s.isPersian) "نسخه حرفه‌ای تحلیل آماری اندروید (سازگار با فایل‌های .sav و اکسل)"
                            else "Professional Android Statistical Suite (.sav & Excel Compatible)",
                            fontFamily = bodyFont,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(
                            text = s.aboutProjectTeamTitle,
                            fontFamily = bodyFont,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    HorizontalDivider()
                    s.teamMembers.forEachIndexed { idx, member ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("about_team_member_$idx"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Text(
                                text = member,
                                fontFamily = bodyFont,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (s.isPersian) "وضعیت حافظه زنده (Heap):" else "Runtime Memory (Heap):",
                        fontFamily = bodyFont,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = memSummary,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenLegalAgreement()
                },
                modifier = Modifier.fillMaxWidth().testTag("about_open_legal")
            ) {
                Icon(Icons.Default.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(s.helpLegalAgreement, fontFamily = bodyFont)
            }
        }
    }
}

@Composable
fun SampleSizeCalculatorDialog(
    onDismiss: () -> Unit,
    onRun: (Int?, Double, Double, Double) -> Unit,
    onRunPower: (PowerTestType, Double, Double, Double, Boolean, Int, Int) -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Power Analysis, 1 = Cochran & Krejcie-Morgan

    // Power analysis state
    var powerTest by remember { mutableStateOf(PowerTestType.INDEPENDENT_T) }
    var effectSizeStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", PowerTestType.INDEPENDENT_T.defaultEs)) }
    var alphaVal by remember { mutableStateOf(0.05) }
    var powerStr by remember { mutableStateOf("0.80") }
    var twoTailed by remember { mutableStateOf(true) }
    var groupsStr by remember { mutableStateOf("3") }
    var predictorsStr by remember { mutableStateOf("3") }

    // Cochran / Krejcie-Morgan state
    var finitePop by remember { mutableStateOf(true) }
    var popStr by remember { mutableStateOf("1000") }
    var confLevel by remember { mutableStateOf(95.0) }
    var marginStr by remember { mutableStateOf("0.05") }
    var propStr by remember { mutableStateOf("0.50") }

    val esVal = effectSizeStr.toLocalizedDoubleOrNull()?.takeIf { it in 0.02..5.0 }
    val pwrVal = powerStr.toLocalizedDoubleOrNull()?.takeIf { it in 0.50..0.995 }
    val grpCount = groupsStr.toLocalizedIntOrNull()?.takeIf { it in 2..20 }
    val predCount = predictorsStr.toLocalizedIntOrNull()?.takeIf { it in 1..30 }

    val popVal = if (finitePop) popStr.toLocalizedIntOrNull()?.takeIf { it > 0 } else null
    val margin = marginStr.toLocalizedDoubleOrNull()?.takeIf { it in 0.001..0.49 }
    val prop = propStr.toLocalizedDoubleOrNull()?.takeIf { it in 0.01..0.99 }

    val powerValid = esVal != null && pwrVal != null &&
        (powerTest != PowerTestType.ONE_WAY_ANOVA || grpCount != null) &&
        (powerTest != PowerTestType.MULTIPLE_REGRESSION || predCount != null)
    val surveyValid = (!finitePop || popVal != null) && margin != null && prop != null

    SpssDialogShell(
        title = "Power & Sample Size Analysis",
        subtitle = "Utilities > Power & Sample Size Analysis...",
        onDismiss = onDismiss,
        okEnabled = if (activeTab == 0) powerValid else surveyValid,
        onOk = {
            if (activeTab == 0) {
                onRunPower(
                    powerTest,
                    esVal!!,
                    alphaVal,
                    pwrVal!!,
                    twoTailed,
                    grpCount ?: 3,
                    predCount ?: 3
                )
            } else {
                onRun(popVal, confLevel, margin!!, prop!!)
            }
        },
        onReset = {
            if (activeTab == 0) {
                powerTest = PowerTestType.INDEPENDENT_T
                effectSizeStr = String.format(Locale.US, "%.2f", PowerTestType.INDEPENDENT_T.defaultEs)
                alphaVal = 0.05
                powerStr = "0.80"
                twoTailed = true
                groupsStr = "3"
                predictorsStr = "3"
            } else {
                finitePop = true; popStr = "1000"; confLevel = 95.0; marginStr = "0.05"; propStr = "0.50"
            }
        }
    ) {
        TabRow(selectedTabIndex = activeTab) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Power Analysis") })
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Survey (Cochran/K-M)") })
        }
        Spacer(Modifier.height(8.dp))

        if (activeTab == 0) {
            Text("Statistical Test:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            PowerTestType.entries.forEach { t ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        powerTest = t
                        effectSizeStr = String.format(Locale.US, "%.2f", t.defaultEs)
                    }
                ) {
                    RadioButton(
                        selected = powerTest == t,
                        onClick = {
                            powerTest = t
                            effectSizeStr = String.format(Locale.US, "%.2f", t.defaultEs)
                        }
                    )
                    Text("${t.label} (${t.esSymbol})", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = effectSizeStr,
                    onValueChange = { effectSizeStr = it },
                    label = { Text("Effect Size (${powerTest.esSymbol})") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = powerStr,
                    onValueChange = { powerStr = it },
                    label = { Text("Power (1 - β)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            SpssAlphaCiSelector(alpha = alphaVal, onAlphaChange = { alphaVal = it }, showAsConfidence = false)
            if (powerTest == PowerTestType.ONE_SAMPLE_T ||
                powerTest == PowerTestType.INDEPENDENT_T ||
                powerTest == PowerTestType.PAIRED_T ||
                powerTest == PowerTestType.CORRELATION_R
            ) {
                DialogCheckboxRow("Two-tailed hypothesis test", twoTailed) { twoTailed = it }
            }
            if (powerTest == PowerTestType.ONE_WAY_ANOVA) {
                OutlinedTextField(
                    value = groupsStr,
                    onValueChange = { groupsStr = it },
                    label = { Text("Number of Groups (k >= 2)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (powerTest == PowerTestType.MULTIPLE_REGRESSION) {
                OutlinedTextField(
                    value = predictorsStr,
                    onValueChange = { predictorsStr = it },
                    label = { Text("Number of Predictors (m >= 1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            DialogCheckboxRow("Known Finite Population Size (N)", finitePop) { finitePop = it }
            if (finitePop) {
                OutlinedTextField(value = popStr, onValueChange = { popStr = it }, label = { Text("Population Size (N)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(6.dp))
            Text("Confidence Level:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                listOf(90.0 to "90%", 95.0 to "95%", 99.0 to "99%").forEach { (v, lbl) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { confLevel = v }) {
                        RadioButton(selected = confLevel == v, onClick = { confLevel = v })
                        Text(lbl, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = marginStr, onValueChange = { marginStr = it }, label = { Text("Margin of Error (d)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = propStr, onValueChange = { propStr = it }, label = { Text("Proportion (p)") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun FindReplaceDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (String, String?, Boolean, Boolean, String?) -> Unit
) {
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var doReplace by remember { mutableStateOf(false) }
    var matchCase by remember { mutableStateOf(false) }
    var wholeCell by remember { mutableStateOf(false) }
    var targetVar by remember { mutableStateOf<String?>(null) }

    SpssDialogShell(
        title = "Find & Replace",
        subtitle = "Edit > Find & Replace...",
        onDismiss = onDismiss,
        okEnabled = findText.isNotEmpty(),
        okLabel = if (doReplace) "Replace All" else "Find First",
        onOk = { onRun(findText, if (doReplace) replaceText else null, matchCase, wholeCell, targetVar) },
        onReset = { findText = ""; replaceText = ""; doReplace = false; matchCase = false; wholeCell = false; targetVar = null }
    ) {
        OutlinedTextField(value = findText, onValueChange = { findText = it }, label = { Text("Find What") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        DialogCheckboxRow("Replace with new value", doReplace) { doReplace = it }
        if (doReplace) {
            OutlinedTextField(value = replaceText, onValueChange = { replaceText = it }, label = { Text("Replace With") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        DialogCheckboxRow("Match case", matchCase) { matchCase = it }
        DialogCheckboxRow("Match entire cell contents", wholeCell) { wholeCell = it }
        Spacer(Modifier.height(6.dp))
        SingleVariableSelector("Limit to Variable (Optional — all if none):", dataset.variables, targetVar, allowNone = true) { targetVar = it }
    }
}

@Composable
fun GoToCaseVarDialog(
    dataset: Dataset,
    currentRow: Int,
    currentCol: Int,
    onDismiss: () -> Unit,
    onGoTo: (Int, Int) -> Unit
) {
    var caseStr by remember { mutableStateOf("${currentRow + 1}") }
    var selectedVar by remember { mutableStateOf(dataset.variables.getOrNull(currentCol)?.name ?: dataset.variables.firstOrNull()?.name) }
    val targetRow = (caseStr.toLocalizedIntOrNull() ?: 1) - 1
    val targetCol = dataset.variables.indexOfFirst { it.name == selectedVar }.coerceAtLeast(0)

    SpssDialogShell(
        title = "Go to Case / Variable",
        subtitle = "Edit > Go to Case / Variable...",
        onDismiss = onDismiss,
        okEnabled = dataset.cases.isNotEmpty() && dataset.variables.isNotEmpty(),
        onOk = {
            onGoTo(targetRow.coerceIn(0, (dataset.cases.size - 1).coerceAtLeast(0)), targetCol)
            onDismiss()
        }
    ) {
        OutlinedTextField(
            value = caseStr,
            onValueChange = { caseStr = it },
            label = { Text("Case Number (1 - ${dataset.cases.size})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        SingleVariableSelector("Jump to Variable:", dataset.variables, selectedVar) { selectedVar = it }
    }
}

@Composable
fun MemoryManagerDialog(
    datasetCount: Int,
    outputCount: Int,
    onDismiss: () -> Unit,
    onFreeResources: () -> Unit
) {
    val s = LocalAppStrings.current
    var memInfo by remember { mutableStateOf(MemoryResourceGuard.runtimeMemorySummary()) }

    SpssDialogShell(
        title = s.utilMemoryStatus,
        subtitle = "Utilities > Memory & Resource Optimizer...",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("JVM Heap Usage: $memInfo", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                    }
                    Text("Cached workspace datasets in RAM: $datasetCount", style = MaterialTheme.typography.bodySmall)
                    Text("Output sections in Viewer: $outputCount", style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(
                onClick = {
                    onFreeResources()
                    memInfo = MemoryResourceGuard.runtimeMemorySummary()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (s.isPersian) "آزادسازی فوری حافظه و کش موقت" else "Free Cached Datasets, Undo Buffers & GC")
            }
        }
    }
}
