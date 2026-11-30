package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.i18n.LocalAppStrings
import com.example.model.VariableDef
import com.example.ui.components.MeasurementIcon
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic

@Composable
fun SpssDialogShell(
    title: String,
    subtitle: String = "",
    onDismiss: () -> Unit,
    onOk: (() -> Unit)? = null,
    okEnabled: Boolean = true,
    okLabel: String? = null,
    onPaste: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    onHelp: (() -> Unit)? = null,
    scrollableContent: Boolean = true,
    content: @Composable () -> Unit
) {
    val s = LocalAppStrings.current
    val resolvedOkLabel = okLabel ?: s.ok
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 720.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header with subtle Swiss-IBM gradient depth
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f)
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }

                // Body
                val bodyMod = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .then(if (scrollableContent) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(14.dp)

                Column(modifier = bodyMod) {
                    content()
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // Standard SPSS Dialog Button Bar: OK | Paste | Reset | Cancel | Help
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onHelp != null) {
                        TextButton(onClick = onHelp, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(s.help)
                        }
                    }
                    if (onReset != null) {
                        TextButton(onClick = onReset, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(s.reset)
                        }
                    }
                    TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(s.cancel)
                    }
                    if (onPaste != null) {
                        OutlinedButton(
                            onClick = onPaste,
                            enabled = okEnabled,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("dialog_paste_button")
                        ) {
                            Text(s.paste)
                        }
                    }
                    if (onOk != null) {
                        Button(
                            onClick = onOk,
                            enabled = okEnabled,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("dialog_ok_button")
                        ) {
                            Text(resolvedOkLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VariableRowItem(
    variable: VariableDef,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val s = LocalAppStrings.current
    val text = if (variable.label.isNotBlank()) "${variable.label} [${variable.name}]" else variable.name
    val fontFam = if (s.isPersian || containsPersianOrArabic(text)) VazirmatnFamily else MaterialTheme.typography.bodySmall.fontFamily
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MeasurementIcon(measure = variable.measure, type = variable.type, size = 16.dp)
        Text(
            text = text,
            fontFamily = fontFam,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun MultiVariableTransferBox(
    availableVariables: List<VariableDef>,
    selectedNames: List<String>,
    targetTitle: String = "Variable(s):",
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val sourceVars = availableVariables.filterNot { it.name in selectedNames }
    var highlightedSource by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var highlightedTarget by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }

    // Keep highlights valid as items transfer
    val activeSource = highlightedSource?.takeIf { sName -> sourceVars.any { it.name == sName } }
    val activeTarget = highlightedTarget?.takeIf { tName -> selectedNames.contains(tName) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Source List
        Column(modifier = Modifier.weight(1f)) {
            Text("Variables:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.heightIn(4.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 230.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    .padding(4.dp)
            ) {
                items(sourceVars, key = { it.name }) { v ->
                    VariableRowItem(v, selected = v.name == activeSource) {
                        if (activeSource == v.name) {
                            onAdd(v.name)
                            highlightedSource = null
                        } else {
                            highlightedSource = v.name
                            highlightedTarget = null
                        }
                    }
                }
            }
        }

        // Classic SPSS Transfer Buttons (▶ / ◀) with >=48dp touch targets
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (activeSource != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.border(
                    1.dp,
                    if (activeSource != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(8.dp)
                )
            ) {
                IconButton(
                    onClick = {
                        activeSource?.let {
                            onAdd(it)
                            highlightedSource = null
                        }
                    },
                    enabled = activeSource != null,
                    modifier = Modifier.size(48.dp).testTag("transfer_add_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Add selected variable",
                        tint = if (activeSource != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (activeTarget != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.border(
                    1.dp,
                    if (activeTarget != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(8.dp)
                )
            ) {
                IconButton(
                    onClick = {
                        activeTarget?.let {
                            onRemove(it)
                            highlightedTarget = null
                        }
                    },
                    enabled = activeTarget != null,
                    modifier = Modifier.size(48.dp).testTag("transfer_remove_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Remove selected variable",
                        tint = if (activeTarget != null) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Target List
        Column(modifier = Modifier.weight(1f)) {
            Text(targetTitle, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.heightIn(4.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 230.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    .padding(4.dp)
            ) {
                items(selectedNames, key = { it }) { name ->
                    val v = availableVariables.firstOrNull { it.name == name }
                    if (v != null) {
                        VariableRowItem(v, selected = name == activeTarget) {
                            if (activeTarget == name) {
                                onRemove(name)
                                highlightedTarget = null
                            } else {
                                highlightedTarget = name
                                highlightedSource = null
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SingleVariableSelector(
    label: String,
    variables: List<VariableDef>,
    selectedName: String?,
    allowNone: Boolean = false,
    onSelect: (String?) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            if (allowNone && selectedName != null) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.clickable { onSelect(null) }.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.heightIn(4.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp, max = 140.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(4.dp)
        ) {
            items(variables, key = { it.name }) { v ->
                VariableRowItem(v, selected = v.name == selectedName) {
                    onSelect(if (allowNone && v.name == selectedName) null else v.name)
                }
            }
        }
    }
}

@Composable
fun DialogCheckboxRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clickable { onCheckedChange(!checked) }
    ) {
        androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SpssSubDialogButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    enabled: Boolean = true,
    testTag: String? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = if (!badge.isNullOrBlank()) "$label ($badge)" else label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SpssSubDialog(
    title: String,
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
    continueEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val s = LocalAppStrings.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .heightIn(max = 620.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    content()
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(s.cancel)
                    }
                    Button(
                        onClick = onContinue,
                        enabled = continueEnabled,
                        modifier = Modifier.testTag("subdialog_continue_button")
                    ) {
                        Text("Continue")
                    }
                }
            }
        }
    }
}

@Composable
fun SpssAlphaCiSelector(
    alpha: Double,
    onAlphaChange: (Double) -> Unit,
    showAsConfidence: Boolean = false
) {
    val cleanAlpha = alpha.coerceIn(0.001, 0.50)
    val ciPct = (1.0 - cleanAlpha) * 100.0
    var customStr by androidx.compose.runtime.remember(cleanAlpha, showAsConfidence) {
        androidx.compose.runtime.mutableStateOf(
            if (showAsConfidence) {
                if (kotlin.math.abs(ciPct - kotlin.math.round(ciPct)) < 1e-4) "${ciPct.toInt()}" else String.format(java.util.Locale.US, "%.1f", ciPct)
            } else {
                String.format(java.util.Locale.US, "%.3f", cleanAlpha).trimEnd('0').trimEnd('.')
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = if (showAsConfidence) {
                "Confidence Interval Percentage (α = ${String.format(java.util.Locale.US, "%.3f", cleanAlpha).trimEnd('0').trimEnd('.')}):"
            } else {
                "Significance Level α (Confidence = ${String.format(java.util.Locale.US, "%.1f", ciPct).removeSuffix(".0")}%):"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.05 to "α=.05 (95%)", 0.01 to "α=.01 (99%)", 0.001 to "α=.001").forEach { (presetA, lbl) ->
                val active = kotlin.math.abs(cleanAlpha - presetA) < 1e-4
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .border(
                            if (active) 1.5.dp else 1.dp,
                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onAlphaChange(presetA) }
                ) {
                    Text(
                        text = lbl,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                    )
                }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            value = customStr,
            onValueChange = { txt ->
                customStr = txt
                val num = com.example.model.toLocalizedDoubleOrNull(txt)
                if (num != null) {
                    if (showAsConfidence && num in 50.0..99.9) {
                        onAlphaChange((1.0 - num / 100.0).coerceIn(0.001, 0.50))
                    } else if (!showAsConfidence && num in 0.001..0.50) {
                        onAlphaChange(num)
                    }
                }
            },
            label = { Text(if (showAsConfidence) "Custom Confidence % (50–99.9)" else "Custom Alpha α (0.001–0.50)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

