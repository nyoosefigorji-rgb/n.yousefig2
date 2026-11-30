package com.example.ui.dialogs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ExpressionEvaluator
import com.example.engine.RecodeMatchType
import com.example.engine.RecodeRule
import com.example.engine.StatisticsEngine
import com.example.model.Dataset
import com.example.model.VariableType
import com.example.model.formatCleanDecimal
import com.example.model.toLocalizedDoubleOrNull
import com.example.model.toLocalizedIntOrNull
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComputeVariableDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onCompute: (String, String, VariableType, String, String?) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var targetVar by remember { mutableStateOf("jobstart") }
    var targetLabel by remember { mutableStateOf("") }
    var targetType by remember { mutableStateOf(VariableType.NUMERIC) }
    var expression by remember { mutableStateOf("") }
    var ifCondition by remember { mutableStateOf("") }
    var selectedFnGroup by remember { mutableStateOf("All") }
    var subTab by remember { mutableIntStateOf(0) } // 0 = Expression, 1 = Functions, 2 = Type & If

    SpssDialogShell(
        title = "Compute Variable",
        subtitle = "Transform > Compute Variable...",
        onDismiss = onDismiss,
        okEnabled = targetVar.isNotBlank() && expression.isNotBlank(),
        onOk = {
            onCompute(
                targetVar.trim().replace(" ", "_"),
                targetLabel.ifBlank { targetVar.trim() },
                targetType,
                expression,
                ifCondition.takeIf { it.isNotBlank() }
            )
        },
        onPaste = {
            val clean = targetVar.trim().replace(" ", "_")
            val syn = if (ifCondition.isNotBlank()) "IF ($ifCondition) $clean = $expression.\nEXECUTE."
            else "COMPUTE $clean = $expression.\nEXECUTE."
            onPasteSyntax(syn)
        },
        onReset = {
            targetVar = ""
            targetLabel = ""
            expression = ""
            ifCondition = ""
        }
    ) {
        OutlinedTextField(
            value = targetVar,
            onValueChange = { targetVar = it },
            label = { Text("Target Variable (e.g. jobstart)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = expression,
            onValueChange = { expression = it },
            label = { Text("Numeric / String Expression (e.g. age - employ)") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Vars & Pad") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Functions") })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Type & If") })
        }
        Spacer(Modifier.height(8.dp))

        when (subTab) {
            0 -> {
                Text("Calculator Pad:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("+", "-", "*", "/", "**", "(", ")", "<", ">", "<=", ">=", "=", "~=", "&", "|", "~", "7", "8", "9", "4", "5", "6", "1", "2", "3", "0", ".").forEach { key ->
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(5.dp))
                                .clickable {
                                    expression += if (key in listOf("+", "-", "*", "/", "<", ">", "<=", ">=", "=", "~=", "&", "|")) " $key " else key
                                }
                        ) {
                            Text(
                                text = key,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Tap Variable to insert:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 180.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(4.dp)
                        .testTag("compute_var_list")
                ) {
                    items(dataset.variables, key = { it.name }) { v ->
                        VariableRowItem(v) {
                            expression += if (expression.isBlank() || expression.endsWith(" ") || expression.endsWith("(")) v.name else " ${v.name}"
                        }
                    }
                }
            }
            1 -> {
                Text("Function Group:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExpressionEvaluator.functionGroups.forEach { grp ->
                        val isSel = selectedFnGroup == grp
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { selectedFnGroup = grp }
                        ) {
                            Text(grp, style = MaterialTheme.typography.labelSmall, color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                        }
                    }
                }
                val fns = ExpressionEvaluator.builtInFunctions.filter { selectedFnGroup == "All" || it.group == selectedFnGroup }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 110.dp, max = 200.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(4.dp)
                        .testTag("compute_fn_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(fns, key = { it.name }) { fn ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expression += fn.template }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(fn.template, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(fn.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            2 -> {
                OutlinedTextField(
                    value = targetLabel,
                    onValueChange = { targetLabel = it },
                    label = { Text("Target Variable Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(VariableType.NUMERIC, VariableType.STRING, VariableType.DATE).forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { targetType = t }) {
                            RadioButton(selected = targetType == t, onClick = { targetType = t })
                            Text(t.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = ifCondition,
                    onValueChange = { ifCondition = it },
                    label = { Text("Optional If Condition (e.g. age >= 21)") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun VisualBinningDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onApplyBinning: (String, String, String, List<Double>, Boolean, List<String>) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    val numericVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var step by remember { mutableIntStateOf(1) } // 1 = select var, 2 = main visual binning
    var selectedVarName by remember { mutableStateOf(numericVars.firstOrNull { it.name == "income" }?.name ?: numericVars.firstOrNull()?.name.orEmpty()) }
    var binnedVarName by remember(selectedVarName) { mutableStateOf("${selectedVarName}_bin") }
    var binnedVarLabel by remember(selectedVarName) { mutableStateOf("$selectedVarName (Binned)") }
    var upperIncluded by remember { mutableStateOf(false) } // Upper endpoints excluded (<) by default
    var cutMode by remember { mutableIntStateOf(0) } // 0 = Equal Width, 1 = Equal Percentiles, 2 = Mean +/- SD
    var firstCutpoint by remember { mutableStateOf("25") }
    var numCutpoints by remember { mutableStateOf("3") }
    var cutWidth by remember { mutableStateOf("25") }
    var pctGroups by remember { mutableStateOf("4") }
    var cutpoints by remember { mutableStateOf(listOf(25.0, 50.0, 75.0)) }
    var binLabels by remember { mutableStateOf(listOf("< 25", "25 - 49", "50 - 74", "75+")) }

    var scannedValues by remember { mutableStateOf<List<Double>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }

    LaunchedEffect(selectedVarName, dataset) {
        if (selectedVarName.isBlank()) {
            scannedValues = emptyList()
            isScanning = false
            return@LaunchedEffect
        }
        isScanning = true
        scannedValues = withContext(Dispatchers.Default) {
            val v = dataset.getVariable(selectedVarName)
            val list = ArrayList<Double>(dataset.cases.size)
            for (row in dataset.cases) {
                val raw = row[selectedVarName]
                if (v == null || !v.isMissingValue(raw)) {
                    raw?.toLocalizedDoubleOrNull()?.let { list.add(it) }
                }
            }
            list.sort()
            list
        }
        isScanning = false
    }

    SpssDialogShell(
        title = if (step == 1) "Visual Binning — Select Variable" else "Visual Binning",
        subtitle = "Transform > Visual Binning...",
        onDismiss = onDismiss,
        okLabel = if (step == 1) "Continue" else "OK",
        okEnabled = selectedVarName.isNotBlank() && (step == 1 || (binnedVarName.isNotBlank() && cutpoints.isNotEmpty())),
        onOk = {
            if (step == 1) {
                step = 2
            } else {
                onApplyBinning(selectedVarName, binnedVarName.trim(), binnedVarLabel.trim(), cutpoints, upperIncluded, binLabels)
            }
        },
        onPaste = if (step == 2 && selectedVarName.isNotBlank() && cutpoints.isNotEmpty()) {
            {
                val rules = buildList {
                    cutpoints.forEachIndexed { idx, cp ->
                        val cpStr = formatCleanDecimal(cp, 4)
                        if (idx == 0) add("(LOWEST THRU $cpStr = 1)")
                        else {
                            val prevStr = formatCleanDecimal(cutpoints[idx - 1], 4)
                            add("($prevStr THRU $cpStr = ${idx + 1})")
                        }
                    }
                    add("(${formatCleanDecimal(cutpoints.last(), 4)} THRU HIGHEST = ${cutpoints.size + 1})")
                }
                onPasteSyntax(
                    "RECODE $selectedVarName ${rules.joinToString(" ")} INTO ${binnedVarName.trim()}.\nVARIABLE LABELS ${binnedVarName.trim()} '${binnedVarLabel.trim()}'."
                )
            }
        } else null
    ) {
        if (step == 1) {
            Text("Select a Scale or Ordinal variable to scan and bin into categories:", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 260.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    .padding(4.dp)
                    .testTag("visual_binning_var_list")
            ) {
                items(numericVars, key = { it.name }) { v ->
                    VariableRowItem(v, selected = v.name == selectedVarName) {
                        selectedVarName = v.name
                    }
                }
            }
        } else {
            if (isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
            }
            val minV = scannedValues.firstOrNull() ?: 0.0
            val maxV = scannedValues.lastOrNull() ?: 100.0
            Text(
                text = "Current: $selectedVarName  |  Cases Scanned: ${scannedValues.size}  |  Min: ${formatCleanDecimal(minV, 2)}  |  Max: ${formatCleanDecimal(maxV, 2)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = binnedVarName, onValueChange = { binnedVarName = it }, label = { Text("Binned Variable") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = binnedVarLabel, onValueChange = { binnedVarLabel = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.weight(1.3f))
            }
            Spacer(Modifier.height(8.dp))

            // Scanned Distribution Histogram with vertical Cutpoint lines
            if (scannedValues.isNotEmpty()) {
                val bins = 18
                val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
                val counts = MutableList(bins) { 0 }
                scannedValues.forEach { valNum ->
                    val b = (((valNum - minV) / span) * bins).toInt().coerceIn(0, bins - 1)
                    counts[b]++
                }
                val maxCnt = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                        .padding(6.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(86.dp)) {
                        val bw = size.width / bins
                        counts.forEachIndexed { i, c ->
                            val bh = (c.toFloat() / maxCnt) * size.height
                            drawRect(
                                color = Color(0xFFFACC15),
                                topLeft = Offset(i * bw, size.height - bh),
                                size = Size((bw - 1f).coerceAtLeast(2f), bh)
                            )
                        }
                        cutpoints.forEach { cp ->
                            val frac = ((cp - minV) / span).toFloat().coerceIn(0f, 1f)
                            val cx = frac * size.width
                            drawLine(Color(0xFFDC2626), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.5f)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Make Cutpoints Method:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Equal Width", "Equal Percentiles", "Mean ± SD").forEachIndexed { idx, lbl ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (cutMode == idx) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .border(1.dp, if (cutMode == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                            .clickable { cutMode = idx }
                    ) {
                        Text(lbl, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            when (cutMode) {
                0 -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = firstCutpoint, onValueChange = { firstCutpoint = it }, label = { Text("First") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = numCutpoints, onValueChange = { numCutpoints = it }, label = { Text("Count") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = cutWidth, onValueChange = { cutWidth = it }, label = { Text("Width") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val f = firstCutpoint.toLocalizedDoubleOrNull() ?: 25.0
                            val n = (numCutpoints.toLocalizedIntOrNull() ?: 3).coerceIn(1, 20)
                            val w = cutWidth.toLocalizedDoubleOrNull() ?: 25.0
                            val nextCuts = List(n) { idx -> f + idx * w }
                            cutpoints = nextCuts
                            binLabels = (0..nextCuts.size).map { i -> StatisticsEngine.defaultBinLabel(nextCuts, i, upperIncluded) }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text("Apply") }
                }
                1 -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = pctGroups, onValueChange = { pctGroups = it }, label = { Text("Equal Groups (e.g. 4 = Quartiles)") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        enabled = scannedValues.size >= 2,
                        onClick = {
                            val g = (pctGroups.toLocalizedIntOrNull() ?: 4).coerceIn(2, 20)
                            val nextCuts = (1 until g).map { k ->
                                val pos = k.toDouble() / g * (scannedValues.size - 1)
                                val lo = pos.toInt().coerceIn(0, scannedValues.lastIndex)
                                val hi = (lo + 1).coerceIn(0, scannedValues.lastIndex)
                                val frac = pos - lo
                                scannedValues[lo] * (1.0 - frac) + scannedValues[hi] * frac
                            }.distinct().sorted()
                            if (nextCuts.isNotEmpty()) {
                                cutpoints = nextCuts
                                binLabels = (0..nextCuts.size).map { i -> StatisticsEngine.defaultBinLabel(nextCuts, i, upperIncluded) }
                            }
                        }
                    ) { Text("Apply") }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(1, 2, 3).forEach { maxSd ->
                        OutlinedButton(
                            enabled = scannedValues.size >= 2,
                            onClick = {
                                val mean = scannedValues.average()
                                val ss = scannedValues.sumOf { (it - mean) * (it - mean) }
                                val sd = kotlin.math.sqrt(ss / (scannedValues.size - 1).coerceAtLeast(1))
                                val nextCuts = (-maxSd..maxSd).map { k -> mean + k * sd }.distinct().sorted()
                                if (nextCuts.isNotEmpty()) {
                                    cutpoints = nextCuts
                                    binLabels = (0..nextCuts.size).map { i -> StatisticsEngine.defaultBinLabel(nextCuts, i, upperIncluded) }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("±$maxSd SD", fontSize = 11.sp) }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Upper Endpoints: ", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { upperIncluded = true }) {
                        RadioButton(selected = upperIncluded, onClick = { upperIncluded = true })
                        Text("<=", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { upperIncluded = false }) {
                        RadioButton(selected = !upperIncluded, onClick = { upperIncluded = false })
                        Text("<", style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(
                    onClick = {
                        binLabels = (0..cutpoints.size).map { i -> StatisticsEngine.defaultBinLabel(cutpoints, i, upperIncluded) }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp)
                ) { Text("Make Labels", fontSize = 11.sp) }
            }

            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 170.dp)
                    .verticalScroll(rememberScrollState())
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                    .padding(6.dp)
            ) {
                Text("Cutpoint Grid:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                (0..cutpoints.size).forEach { i ->
                    val cpText = if (i < cutpoints.size) formatCleanDecimal(cutpoints[i], 2) else "HIGH"
                    val lblText = binLabels.getOrElse(i) { "" }
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(24.dp))
                        Text(cpText, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(lblText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.5f))
                    }
                }
            }
        }
    }
}

@Composable
fun DateTimeWizardDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onComputeBetween: (String, String, String, String, String, String) -> Unit,
    onAddDuration: (String, String?, Double?, String, Boolean, String, String) -> Unit,
    onPasteSyntax: (String) -> Unit = {}
) {
    val dateVars = remember(dataset.variables) { dataset.variables.filter { it.type == VariableType.DATE } }
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }

    var step by remember { mutableIntStateOf(0) } // 0=intro, 1=between/add, 2=result name
    var mainTask by remember { mutableIntStateOf(0) } // 0=learn, 1=between two dates, 2=add/subtract duration
    var date1 by remember(dateVars) { mutableStateOf(dateVars.getOrNull(2)?.name ?: dateVars.firstOrNull()?.name ?: "\$TIME") }
    var date2 by remember(dateVars) { mutableStateOf(dateVars.getOrNull(1)?.name ?: dateVars.firstOrNull()?.name ?: "\$TIME") }
    var durationVar by remember(numVars) { mutableStateOf(numVars.lastOrNull()?.name.orEmpty()) }
    var durationConst by remember { mutableStateOf("") }
    var isSubtraction by remember { mutableStateOf(false) }
    var unit by remember { mutableStateOf("Years") }
    var treatment by remember { mutableStateOf("truncate") }
    var resultVarName by remember { mutableStateOf("YearsLastUp") }
    var resultVarLabel by remember { mutableStateOf("Years since last upgrade") }

    SpssDialogShell(
        title = "Date and Time Wizard — Step ${step + 1}",
        subtitle = "Transform > Date and Time Wizard...",
        onDismiss = onDismiss,
        okLabel = when {
            step == 0 && mainTask == 0 -> "Close"
            step < 2 -> "Next >"
            else -> "Finish"
        },
        onOk = {
            when {
                step == 0 && mainTask == 0 -> onDismiss()
                step == 0 -> {
                    if (mainTask == 2) {
                        resultVarName = "SupEndDate"
                        resultVarLabel = "End date for support"
                        date1 = dateVars.firstOrNull()?.name ?: "\$TIME"
                    } else {
                        resultVarName = "YearsLastUp"
                        resultVarLabel = "Years since last upgrade"
                    }
                    step = 1
                }
                step == 1 -> step = 2
                else -> {
                    if (mainTask == 1) {
                        onComputeBetween(date1, date2, unit, treatment, resultVarName.trim(), resultVarLabel.trim())
                    } else {
                        val cVal = durationConst.toLocalizedDoubleOrNull()
                        onAddDuration(date1, if (cVal == null) durationVar.takeIf { it.isNotBlank() } else null, cVal, unit, isSubtraction, resultVarName.trim(), resultVarLabel.trim())
                    }
                    onDismiss()
                }
            }
        },
        onPaste = if (step >= 1 && mainTask != 0) {
            {
                val expr = if (mainTask == 1) {
                    val diff = "DATEDIFF($date1, $date2, '${unit.lowercase()}')"
                    when (treatment) {
                        "truncate" -> "TRUNC($diff)"
                        "round" -> "RND($diff)"
                        else -> diff
                    }
                } else {
                    val durExpr = durationConst.toLocalizedDoubleOrNull()?.toString() ?: durationVar.ifBlank { "1" }
                    val signedDur = if (isSubtraction) "-($durExpr)" else durExpr
                    "DATESUM($date1, $signedDur, '${unit.lowercase()}')"
                }
                onPasteSyntax("COMPUTE ${resultVarName.trim()} = $expr.\nVARIABLE LABELS ${resultVarName.trim()} '${resultVarLabel.trim()}'.\nEXECUTE.")
            }
        } else null
    ) {
        when (step) {
            0 -> {
                Text("What would you like to do?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { mainTask = 0 }) {
                    RadioButton(selected = mainTask == 0, onClick = { mainTask = 0 })
                    Text("Learn how dates and times are represented", style = MaterialTheme.typography.bodySmall)
                }
                if (mainTask == 0) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.padding(8.dp)) {
                        Text(
                            "Date variables store calendar dates (e.g. 15-Nov-2026). Use the wizard to compute durations between dates or add/subtract years, months, weeks, or days. Tip: Load upgrade.xlsx from Utilities > Sample Files to test!",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { mainTask = 1 }) {
                    RadioButton(selected = mainTask == 1, onClick = { mainTask = 1 })
                    Text("Calculate the number of time units between two dates", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { mainTask = 2 }) {
                    RadioButton(selected = mainTask == 2, onClick = { mainTask = 2 })
                    Text("Add or subtract a duration from a date", style = MaterialTheme.typography.bodySmall)
                }
            }
            1 -> {
                val allDateChoices = dateVars.map { it.name } + "\$TIME"
                if (mainTask == 1) {
                    Text("Date1:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(allDateChoices, date1) { date1 = it }
                    Spacer(Modifier.height(6.dp))
                    Text("minus Date2:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(allDateChoices, date2) { date2 = it }
                    Spacer(Modifier.height(6.dp))
                    Text("Unit:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(listOf("Years", "Months", "Weeks", "Days"), unit) { unit = it }
                    Spacer(Modifier.height(6.dp))
                    Text("Result Treatment:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    listOf("truncate" to "Truncate to integer", "round" to "Round to integer", "retain" to "Retain fractional part").forEach { (k, lbl) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { treatment = k }) {
                            RadioButton(selected = treatment == k, onClick = { treatment = k })
                            Text(lbl, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("Date Variable:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(allDateChoices, date1) { date1 = it }
                    Spacer(Modifier.height(6.dp))
                    Text("Duration Variable (numeric):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(numVars.map { it.name }, durationVar) { durationVar = it; durationConst = "" }
                    OutlinedTextField(
                        value = durationConst,
                        onValueChange = { durationConst = it },
                        label = { Text("Or enter Duration Constant (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Units:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    VarChipRow(listOf("Years", "Months", "Weeks", "Days"), unit) { unit = it }
                    Row(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { isSubtraction = false }) {
                            RadioButton(selected = !isSubtraction, onClick = { isSubtraction = false })
                            Text("Addition")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { isSubtraction = true }) {
                            RadioButton(selected = isSubtraction, onClick = { isSubtraction = true })
                            Text("Subtraction")
                        }
                    }
                }
            }
            2 -> {
                OutlinedTextField(
                    value = resultVarName,
                    onValueChange = { resultVarName = it },
                    label = { Text("Result Variable Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = resultVarLabel,
                    onValueChange = { resultVarLabel = it },
                    label = { Text("Variable Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun VarChipRow(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            val isSel = item == selected
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .border(1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                    .clickable { onSelect(item) }
            ) {
                Text(item, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
            }
        }
    }
}

@Composable
fun ReplaceMissingValuesDialog(
    dataset: Dataset,
    onDismiss: () -> Unit,
    onRun: (List<String>, com.example.engine.MissingReplaceMethod, Int, Boolean, String?) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    val numVars = remember(dataset.variables) { dataset.variables.filter { it.type.isNumericLike } }
    var vars by remember { mutableStateOf(listOf<String>()) }
    var method by remember { mutableStateOf(com.example.engine.MissingReplaceMethod.SERIES_MEAN) }
    var spanAll by remember { mutableStateOf(false) }
    var spanStr by remember { mutableStateOf("2") }
    var createNewVars by remember { mutableStateOf(true) }
    var customName by remember { mutableStateOf("") }

    SpssDialogShell(
        title = "Replace Missing Values",
        subtitle = "Transform > Replace Missing Values...",
        onDismiss = onDismiss,
        okEnabled = vars.isNotEmpty(),
        onOk = {
            val resolvedSpan = if (spanAll) Int.MAX_VALUE else (spanStr.toLocalizedIntOrNull() ?: 2).coerceIn(1, 500)
            onRun(vars, method, resolvedSpan, createNewVars, customName.trim().ifBlank { null })
        },
        onPaste = {
            val fn = when (method) {
                com.example.engine.MissingReplaceMethod.SERIES_MEAN -> "SMEAN"
                com.example.engine.MissingReplaceMethod.NEARBY_MEAN -> "MEAN"
                com.example.engine.MissingReplaceMethod.NEARBY_MEDIAN -> "MEDIAN"
                com.example.engine.MissingReplaceMethod.LINEAR_INTERP -> "LINT"
                com.example.engine.MissingReplaceMethod.LINEAR_TREND -> "TREND"
            }
            val spanArg = if (method == com.example.engine.MissingReplaceMethod.NEARBY_MEAN || method == com.example.engine.MissingReplaceMethod.NEARBY_MEDIAN) {
                if (spanAll) ",ALL" else ",${spanStr.toLocalizedIntOrNull() ?: 2}"
            } else ""
            val targetOut = customName.trim().ifBlank { "${vars.firstOrNull() ?: "var"}_1" }
            onPasteSyntax("RMV /$targetOut=$fn(${vars.joinToString(" ")}$spanArg).")
        },
        onReset = {
            vars = emptyList()
            method = com.example.engine.MissingReplaceMethod.SERIES_MEAN
            spanAll = false
            spanStr = "2"
            createNewVars = true
            customName = ""
        }
    ) {
        MultiVariableTransferBox(numVars, vars, "New Variable(s) Source:", { vars = vars + it }, { vars = vars - it })
        Spacer(Modifier.height(8.dp))
        Text("Name and Method:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (createNewVars) {
            OutlinedTextField(
                value = customName,
                onValueChange = { customName = it },
                label = { Text("New Variable Name(s) (opt., default: <var>_1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
        }
        com.example.engine.MissingReplaceMethod.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { method = m }) {
                RadioButton(selected = method == m, onClick = { method = m })
                Text(m.label, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (method == com.example.engine.MissingReplaceMethod.NEARBY_MEAN || method == com.example.engine.MissingReplaceMethod.NEARBY_MEDIAN) {
            Spacer(Modifier.height(4.dp))
            Text("Span of nearby points:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { spanAll = false }) {
                RadioButton(selected = !spanAll, onClick = { spanAll = false })
                Text("Number:", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(0.1f))
                OutlinedTextField(
                    value = spanStr,
                    onValueChange = { spanStr = it },
                    enabled = !spanAll,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { spanAll = true }) {
                RadioButton(selected = spanAll, onClick = { spanAll = true })
                Text("All", style = MaterialTheme.typography.bodySmall)
            }
        }
        DialogCheckboxRow("Create new imputed variables instead of overwriting", createNewVars) { createNewVars = it }
    }
}

@Composable
fun RecodeVariablesDialog(
    dataset: Dataset,
    intoDifferent: Boolean,
    onDismiss: () -> Unit,
    onRun: (List<String>, List<String>, List<String>, List<RecodeRule>, Boolean, Boolean) -> Unit,
    onPasteSyntax: (String) -> Unit
) {
    var selectedVars by remember { mutableStateOf(listOf<String>()) }
    var targetNamesText by remember { mutableStateOf("") }
    var targetLabelsText by remember { mutableStateOf("") }
    var rules by remember { mutableStateOf(listOf<RecodeRule>()) }
    var copyUnmatched by remember(intoDifferent) { mutableStateOf(!intoDifferent) }
    var convertStrings by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }

    val parsedTargets = remember(selectedVars, targetNamesText, intoDifferent) {
        if (!intoDifferent) emptyList()
        else {
            val entered = targetNamesText.split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
            selectedVars.mapIndexed { idx, src ->
                entered.getOrNull(idx) ?: "${src}_rec"
            }
        }
    }
    val parsedLabels = remember(selectedVars, targetLabelsText, intoDifferent) {
        if (!intoDifferent) emptyList()
        else {
            val entered = targetLabelsText.split(',').map { it.trim() }
            selectedVars.mapIndexed { idx, src ->
                entered.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "$src (Recoded)"
            }
        }
    }

    fun formatRuleSyntax(r: RecodeRule): String {
        val lhs = when (r.matchType) {
            RecodeMatchType.EXACT -> r.value1
            RecodeMatchType.RANGE -> "${r.value1} THRU ${r.value2}"
            RecodeMatchType.LOWEST_TO -> "LOWEST THRU ${r.value1}"
            RecodeMatchType.TO_HIGHEST -> "${r.value1} THRU HIGHEST"
            RecodeMatchType.MISSING -> "MISSING"
            RecodeMatchType.ELSE -> "ELSE"
        }
        val rhs = when {
            r.setSystemMissing -> "SYSMIS"
            r.copyOriginal -> "COPY"
            else -> r.targetValue
        }
        return "($lhs = $rhs)"
    }

    SpssDialogShell(
        title = if (intoDifferent) "Recode into Different Variables" else "Recode into Same Variables",
        subtitle = if (intoDifferent) "Transform > Recode into Different Variables..." else "Transform > Recode into Same Variables...",
        onDismiss = onDismiss,
        okEnabled = selectedVars.isNotEmpty() && rules.isNotEmpty(),
        onOk = {
            onRun(
                selectedVars,
                parsedTargets,
                parsedLabels,
                rules,
                copyUnmatched,
                convertStrings
            )
        },
        onPaste = {
            val ruleStr = rules.joinToString(" ") { formatRuleSyntax(it) }
            val intoStr = if (intoDifferent && parsedTargets.isNotEmpty()) " INTO ${parsedTargets.joinToString(" ")}" else ""
            onPasteSyntax("RECODE ${selectedVars.joinToString(" ")} $ruleStr$intoStr.\nEXECUTE.")
        },
        onReset = {
            selectedVars = emptyList()
            targetNamesText = ""
            targetLabelsText = ""
            rules = emptyList()
            copyUnmatched = !intoDifferent
            convertStrings = false
        }
    ) {
        MultiVariableTransferBox(
            availableVariables = dataset.variables,
            selectedNames = selectedVars,
            targetTitle = if (intoDifferent) "Input Variable -> Output Variable:" else "Variables:",
            onAdd = { selectedVars = selectedVars + it },
            onRemove = { selectedVars = selectedVars - it }
        )
        if (intoDifferent) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = targetNamesText,
                onValueChange = { targetNamesText = it },
                label = { Text("Output Variable Name(s) (comma-separated, opt.)") },
                placeholder = { Text(selectedVars.joinToString(", ") { "${it}_rec" }.ifBlank { "var_rec" }) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = targetLabelsText,
                onValueChange = { targetLabelsText = it },
                label = { Text("Output Label(s) (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))
        SpssSubDialogButton(
            label = "Old and New Values...",
            badge = if (rules.isNotEmpty()) "${rules.size} rule(s)" else null,
            onClick = { showRulesDialog = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "recode_old_new_btn"
        )
        if (rules.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp, max = 140.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(rules) { idx, r ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(formatRuleSyntax(r), fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Remove",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { rules = rules.filterIndexed { i, _ -> i != idx } }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (intoDifferent) {
            DialogCheckboxRow("Copy unmatched values (retain original if no rule matches)", copyUnmatched) {
                copyUnmatched = it
            }
        }
        DialogCheckboxRow("Convert numeric strings to numbers", convertStrings) {
            convertStrings = it
        }
    }

    if (showRulesDialog) {
        var matchType by remember { mutableStateOf(RecodeMatchType.EXACT) }
        var val1 by remember { mutableStateOf("") }
        var val2 by remember { mutableStateOf("") }
        var newMode by remember { mutableIntStateOf(0) } // 0=Value, 1=SYSMIS, 2=COPY
        var newValue by remember { mutableStateOf("") }
        var draftRules by remember(rules) { mutableStateOf(rules) }

        val canAdd = when (matchType) {
            RecodeMatchType.EXACT, RecodeMatchType.LOWEST_TO, RecodeMatchType.TO_HIGHEST -> val1.isNotBlank()
            RecodeMatchType.RANGE -> val1.isNotBlank() && val2.isNotBlank()
            RecodeMatchType.MISSING, RecodeMatchType.ELSE -> true
        } && (newMode != 0 || newValue.isNotBlank())

        SpssSubDialog(
            title = "Recode: Old and New Values",
            onDismiss = { showRulesDialog = false },
            onContinue = {
                rules = draftRules
                showRulesDialog = false
            }
        ) {
            Text("Old Value:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            RecodeMatchType.entries.forEach { mt ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { matchType = mt }) {
                    RadioButton(selected = matchType == mt, onClick = { matchType = mt })
                    Text(mt.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            when (matchType) {
                RecodeMatchType.EXACT, RecodeMatchType.LOWEST_TO, RecodeMatchType.TO_HIGHEST -> {
                    OutlinedTextField(
                        value = val1,
                        onValueChange = { val1 = it },
                        label = {
                            Text(
                                when (matchType) {
                                    RecodeMatchType.LOWEST_TO -> "Lowest through value"
                                    RecodeMatchType.TO_HIGHEST -> "Value through highest"
                                    else -> "Value"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                RecodeMatchType.RANGE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = val1, onValueChange = { val1 = it }, label = { Text("Low") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = val2, onValueChange = { val2 = it }, label = { Text("High") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                else -> {}
            }

            Spacer(Modifier.height(6.dp))
            Text("New Value:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                listOf(0 to "Value", 1 to "SYSMIS", 2 to "Copy old").forEach { (m, lbl) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clickable { newMode = m }) {
                        RadioButton(selected = newMode == m, onClick = { newMode = m })
                        Text(lbl, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (newMode == 0) {
                OutlinedTextField(
                    value = newValue,
                    onValueChange = { newValue = it },
                    label = { Text("New Value") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    val rule = RecodeRule(
                        matchType = matchType,
                        value1 = val1.trim(),
                        value2 = val2.trim(),
                        targetValue = if (newMode == 0) newValue.trim() else "",
                        copyOriginal = newMode == 2,
                        setSystemMissing = newMode == 1
                    )
                    draftRules = draftRules + rule
                    val1 = ""
                    val2 = ""
                    newValue = ""
                },
                enabled = canAdd,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add Rule")
            }
            if (draftRules.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp, max = 130.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    itemsIndexed(draftRules) { idx, r ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(formatRuleSyntax(r), fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Remove",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.clickable { draftRules = draftRules.filterIndexed { i, _ -> i != idx } }
                            )
                        }
                    }
                }
            }
        }
    }
}


