package com.example.ui.dialogs

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.unit.sp
import com.example.data.DatasetRepository
import com.example.data.DbTableSchema
import com.example.data.ExcelReader
import com.example.data.SampleCatalogEntry
import com.example.data.SampleDatasets
import com.example.data.SavedDatasetSummary
import com.example.data.TextEncodingOption
import com.example.data.TextImportConfig
import com.example.export.ExportFormat
import com.example.export.ExportScope
import com.example.i18n.LocalAppStrings
import com.example.model.Dataset
import com.example.model.DatasetSaveFormat
import com.example.model.RecentFileEntry
import com.example.model.RecentFileSource
import com.example.model.VariableType
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SampleFilesDialog(
    savedSummaries: List<SavedDatasetSummary>,
    activeDatasetId: String,
    onDismiss: () -> Unit,
    onOpenSample: (SampleCatalogEntry) -> Unit,
    onOpenSavedId: (String) -> Unit
) {
    val s = LocalAppStrings.current
    SpssDialogShell(
        title = s.utilSampleFiles,
        subtitle = if (s.isPersian) "انتخاب فایل‌های نمونه یا داده‌های ذخیره‌شده" else "Select a bundled sample dataset or saved workspace file",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (s.isPersian) "فایل‌های نمونه آماده:" else "Sample Files Catalog:",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            SampleDatasets.catalog.forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable { onOpenSample(entry) }
                        .testTag("sample_${entry.fileName}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${entry.fileName} — ${entry.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(entry.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${entry.casesCount} cases • ${entry.varsCount} variables", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            val userFiles = savedSummaries.filterNot { it.id.startsWith("sample_") }
            if (userFiles.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    if (s.isPersian) "فایل‌های ذخیره‌شده یا واردشده:" else "Saved / Imported Workspace Datasets:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                userFiles.forEach { summary ->
                    val isCur = summary.id == activeDatasetId
                    val fontFam = if (s.isPersian || containsPersianOrArabic(summary.fileName)) VazirmatnFamily else MaterialTheme.typography.bodyMedium.fontFamily
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isCur) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onOpenSavedId(summary.id) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(summary.fileName, fontFamily = fontFam, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text("${summary.caseCount} cases • ${summary.varCount} variables", style = MaterialTheme.typography.labelSmall)
                        }
                        if (isCur) Text(if (s.isPersian) "فعال" else "Active", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun TextImportWizardDialog(
    initialText: String,
    initialFileName: String,
    rawBytes: ByteArray? = null,
    sourceUriString: String? = null,
    repository: DatasetRepository,
    onPickFile: () -> Unit,
    onDismiss: () -> Unit,
    onFinish: (TextImportConfig, TextEncodingOption) -> Unit
) {
    val s = LocalAppStrings.current
    var step by remember { mutableIntStateOf(1) }
    var selectedEncoding by remember(rawBytes, sourceUriString) { mutableStateOf(TextEncodingOption.AUTO) }
    var rawText by remember(initialText) { mutableStateOf(initialText) }
    var fileName by remember(initialFileName) { mutableStateOf(initialFileName) }
    var hasHeaderRow by remember { mutableStateOf(true) }
    var firstDataRowStr by remember { mutableStateOf("2") }
    var useTab by remember { mutableStateOf(true) }
    var useComma by remember { mutableStateOf(initialText.lines().firstOrNull()?.contains(',') == true) }
    var useSemicolon by remember { mutableStateOf(false) }
    var useSpace by remember { mutableStateOf(false) }
    var customDelim by remember { mutableStateOf("") }
    var qualifier by remember { mutableStateOf<Char?>(null) }
    var trimLeading by remember { mutableStateOf(true) }
    var trimTrailing by remember { mutableStateOf(false) }
    var numericThreshold by remember { mutableIntStateOf(95) }
    val overrides = remember { mutableStateMapOf<Int, Pair<String, VariableType>>() }

    LaunchedEffect(initialText) {
        val nlIdx = initialText.indexOf('\n')
        val firstLine = if (nlIdx >= 0) initialText.substring(0, nlIdx) else initialText
        if (!firstLine.contains('\t')) {
            when {
                firstLine.contains(',') -> { useTab = false; useComma = true }
                firstLine.contains(';') -> { useTab = false; useSemicolon = true }
            }
        }
    }

    LaunchedEffect(selectedEncoding, sourceUriString) {
        if (sourceUriString != null && rawBytes == null) {
            val rePeeked = withContext(Dispatchers.IO) {
                repository.peekTextFromUri(Uri.parse(sourceUriString), selectedEncoding)
            }
            if (rePeeked != null) {
                rawText = rePeeked
            }
        }
    }

    val currentConfig = remember(
        rawText, fileName, hasHeaderRow, firstDataRowStr, useTab, useComma, useSemicolon,
        useSpace, customDelim, qualifier, trimLeading, trimTrailing, numericThreshold, overrides.toMap()
    ) {
        val delims = buildSet {
            if (useTab) add('\t')
            if (useComma) add(',')
            if (useSemicolon) add(';')
            if (useSpace) add(' ')
        }
        TextImportConfig(
            rawText = rawText,
            fileName = fileName,
            hasHeaderRow = hasHeaderRow,
            firstDataRow = com.example.model.toLocalizedIntOrNull(firstDataRowStr)?.coerceAtLeast(1) ?: 2,
            delimiters = delims,
            customDelimiter = customDelim.firstOrNull(),
            textQualifier = qualifier,
            trimLeadingSpaces = trimLeading,
            trimTrailingSpaces = trimTrailing,
            numericThresholdPercent = numericThreshold,
            columnOverrides = overrides.toMap()
        )
    }

    // Parse only first 60 lines in-memory for instant wizard preview without allocating all rows on UI thread
    val previewDataset = remember(currentConfig) { repository.parseDelimitedPreview(currentConfig, maxLines = 60) }

    SpssDialogShell(
        title = if (s.isPersian) "ویزارد ورود فایل متنی / CSV — گام $step از ۶" else "Text Import Wizard — Step $step of 6",
        subtitle = "$fileName",
        onDismiss = onDismiss,
        onOk = if (step == 6) ({ onFinish(currentConfig, selectedEncoding) }) else ({ step++ }),
        okLabel = if (step == 6) s.finish else s.next,
        onReset = if (step > 1) ({ step-- }) else null
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Step $step / 6", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(
                    onClick = onPickFile,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (s.isPersian) "انتخاب CSV / Excel" else "Browse CSV/TXT/XLS", style = MaterialTheme.typography.labelSmall)
                }
            }

            when (step) {
                1 -> {
                    if ((rawBytes != null && rawBytes.isNotEmpty()) || sourceUriString != null) {
                        Text("${s.textEncodingLabel}:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TextEncodingOption.entries.forEach { enc ->
                                val active = selectedEncoding == enc
                                OutlinedButton(
                                    onClick = {
                                        selectedEncoding = enc
                                        if (rawBytes != null) {
                                            rawText = ExcelReader.decodeTextBytes(rawBytes, enc)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text(
                                        text = enc.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    val isLargeRaw = rawText.length > 20_000
                    val displaySnippet = remember(rawText) {
                        if (rawText.length > 20_000) rawText.substring(0, 20_000) else rawText
                    }
                    Text(
                        if (s.isPersian) "پیش‌نمایش متن ورودی (پشتیبانی کامل از فارسی و UTF-8 / Windows-1256):"
                        else "Source text preview (Persian & Unicode supported):",
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (isLargeRaw) {
                        Text(
                            if (s.isPersian) "فایل بزرگ است (${rawText.length} کاراکتر). ۲۰ هزار کاراکتر اول جهت پیش‌نمایش نمایش داده شده و کل فایل وارد می‌شود."
                            else "Large file (${rawText.length} chars) — showing first 20,000 chars preview; full file will be imported.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val textFont = if (s.isPersian || containsPersianOrArabic(displaySnippet)) VazirmatnFamily else JetBrainsMonoFamily
                    OutlinedTextField(
                        value = displaySnippet,
                        onValueChange = { if (!isLargeRaw) rawText = it },
                        readOnly = isLargeRaw,
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = textFont)
                    )
                }
                2 -> {
                    Text("How are your variables arranged?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("• Delimited (characters such as commas or tabs separate each field)", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("Are variable names included at the top of your file?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { hasHeaderRow = true; firstDataRowStr = "2" }) {
                            RadioButton(selected = hasHeaderRow, onClick = { hasHeaderRow = true; firstDataRowStr = "2" })
                            Text("Yes")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { hasHeaderRow = false; firstDataRowStr = "1" }) {
                            RadioButton(selected = !hasHeaderRow, onClick = { hasHeaderRow = false; firstDataRowStr = "1" })
                            Text("No")
                        }
                    }
                }
                3 -> {
                    Text("Which line number contains the first case of data?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = firstDataRowStr,
                        onValueChange = { firstDataRowStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("First data line number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("How are your cases represented? Each line represents a case.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                4 -> {
                    Text("Which delimiters appear between variables?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CheckOption("Tab", useTab, Modifier.weight(1f)) { useTab = it }
                        CheckOption("Comma", useComma, Modifier.weight(1f)) { useComma = it }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CheckOption("Semicolon", useSemicolon, Modifier.weight(1f)) { useSemicolon = it }
                        CheckOption("Space", useSpace, Modifier.weight(1f)) { useSpace = it }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customDelim,
                            onValueChange = { customDelim = it.take(1) },
                            label = { Text("Other delimiter") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Text qualifier:", style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(null to "None", '"' to "\"", '\'' to "'").forEach { (q, lbl) ->
                                    OutlinedButton(
                                        onClick = { qualifier = q },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text(lbl, fontSize = 11.sp, fontWeight = if (qualifier == q) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                    CheckOption("Remove leading spaces from string values", trimLeading) { trimLeading = it }
                    CheckOption("Remove trailing spaces from string values", trimTrailing) { trimTrailing = it }
                    PreviewMiniGrid(previewDataset)
                }
                5 -> {
                    Text("Specifications for Variables (${numericThreshold}% numeric rule):", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("Minimum % numeric values to treat column as Numeric: $numericThreshold%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = numericThreshold.toFloat(),
                        onValueChange = { numericThreshold = it.roundToInt() },
                        valueRange = 50f..100f
                    )
                    previewDataset.variables.forEachIndexed { idx, v ->
                        val curName = overrides[idx]?.first ?: v.name
                        val curType = overrides[idx]?.second ?: v.type
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = curName,
                                onValueChange = { n -> overrides[idx] = n to curType },
                                label = { Text("Col ${idx + 1}") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    val next = if (curType == VariableType.STRING) VariableType.NUMERIC else VariableType.STRING
                                    overrides[idx] = curName to next
                                },
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(curType.displayName, fontSize = 11.sp)
                            }
                        }
                    }
                }
                6 -> {
                    Text("Ready to Import Delimited Text File", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Preview detected ${previewDataset.variables.size} variables (showing up to ${previewDataset.cases.size} preview rows). " +
                            "Non-numeric entries in numeric columns (like 'no answer') will be converted to system-missing (.).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    PreviewMiniGrid(previewDataset)
                }
            }
        }
    }
}

@Composable
private fun PreviewMiniGrid(dataset: Dataset) {
    val s = LocalAppStrings.current
    Text(
        if (s.isPersian) "پیش‌نمایش داده‌ها (۵ ردیف اول):" else "Data Preview (first 5 rows):",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
            .horizontalScroll(rememberScrollState())
            .padding(6.dp)
    ) {
        Column {
            Row(modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                dataset.variables.forEach { v ->
                    val hdrFont = if (s.isPersian || containsPersianOrArabic(v.name)) VazirmatnFamily else MaterialTheme.typography.labelSmall.fontFamily
                    Text(
                        text = v.name,
                        fontFamily = hdrFont,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(92.dp).padding(4.dp)
                    )
                }
            }
            dataset.cases.take(5).forEach { row ->
                Row {
                    dataset.variables.forEach { v ->
                        val cellText = v.formatValue(row[v.name], false)
                        val cellFont = if (s.isPersian || containsPersianOrArabic(cellText)) VazirmatnFamily else JetBrainsMonoFamily
                        Text(
                            text = cellText,
                            fontFamily = cellFont,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(92.dp).padding(4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DatabaseWizardDialog(
    repository: DatasetRepository,
    externalDbUri: Uri?,
    onPickDbFile: () -> Unit,
    onDismiss: () -> Unit,
    onFinish: (Dataset) -> Unit
) {
    var activeDbFile by remember { mutableStateOf<File?>(null) }
    var schemas by remember { mutableStateOf<List<DbTableSchema>>(emptyList()) }
    var selectedTable by remember { mutableStateOf<DbTableSchema?>(null) }
    val selectedCols = remember { mutableStateListOf<String>() }
    val recodeToNumeric = remember { mutableStateListOf<String>() }
    var whereClause by remember { mutableStateOf("") }
    var limitStr by remember { mutableStateOf("100") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(externalDbUri) {
        val file = if (externalDbUri != null) {
            repository.copyUriToTempDb(externalDbUri) ?: repository.ensureSampleSqliteDb()
        } else {
            repository.ensureSampleSqliteDb()
        }
        activeDbFile = file
        runCatching { repository.inspectSqliteDatabase(file) }
            .onSuccess { list ->
                schemas = list
                val first = list.firstOrNull()
                selectedTable = first
                selectedCols.clear()
                first?.columns?.forEach { selectedCols.add(it.first) }
                errorMsg = null
            }
            .onFailure { errorMsg = "Could not inspect SQLite database: ${it.message}" }
    }

    val sqlPreview = remember(selectedTable, selectedCols.toList(), whereClause, limitStr) {
        val tbl = selectedTable?.tableName ?: "demo"
        val cols = selectedCols.ifEmpty { listOf("*") }.joinToString(", ")
        buildString {
            append("SELECT $cols\nFROM \"$tbl\"")
            if (whereClause.isNotBlank()) append("\nWHERE $whereClause")
            val lim = com.example.model.toLocalizedIntOrNull(limitStr)
            if (lim != null && lim > 0) append("\nLIMIT $lim")
            append(";")
        }
    }

    SpssDialogShell(
        title = "Database Wizard (SQLite Query)",
        subtitle = "Source: ${activeDbFile?.name ?: "demo_sample.db"}",
        onDismiss = onDismiss,
        okEnabled = activeDbFile != null && selectedTable != null && selectedCols.isNotEmpty(),
        okLabel = "Finish",
        onOk = {
            val f = activeDbFile ?: return@SpssDialogShell
            val t = selectedTable ?: return@SpssDialogShell
            runCatching {
                repository.importFromSqlite(
                    dbFile = f,
                    tableName = t.tableName,
                    selectedColumns = selectedCols.toList(),
                    renamedColumns = emptyMap(),
                    recodeStringToNumeric = recodeToNumeric.toSet(),
                    whereClause = whereClause.trim(),
                    limitRows = com.example.model.toLocalizedIntOrNull(limitStr)
                )
            }.onSuccess { ds ->
                onFinish(ds)
            }.onFailure {
                errorMsg = "SQL error: ${it.message}"
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("SQLite Source: ${activeDbFile?.name ?: "Built-in"}", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(onClick = onPickDbFile, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text("Browse .db", fontSize = 11.sp)
                }
            }

            if (errorMsg != null) {
                Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (schemas.isNotEmpty()) {
                Text("Select Table:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    schemas.forEach { tbl ->
                        val isSel = selectedTable?.tableName == tbl.tableName
                        OutlinedButton(
                            onClick = {
                                selectedTable = tbl
                                selectedCols.clear()
                                tbl.columns.forEach { selectedCols.add(it.first) }
                            },
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(tbl.tableName, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal, fontSize = 12.sp)
                        }
                    }
                }
            }

            selectedTable?.let { tbl ->
                Text("Select Fields & Recode String to Numeric:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                tbl.columns.forEach { (colName, colType) ->
                    val included = colName in selectedCols
                    val isText = colType.uppercase().contains("TEXT") || colType.uppercase().contains("CHAR")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Checkbox(checked = included, onCheckedChange = { c ->
                                if (c && colName !in selectedCols) selectedCols.add(colName)
                                else if (!c) selectedCols.remove(colName)
                            })
                            Text("$colName ($colType)", style = MaterialTheme.typography.bodySmall)
                        }
                        if (isText && included) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = colName in recodeToNumeric, onCheckedChange = { r ->
                                    if (r && colName !in recodeToNumeric) recodeToNumeric.add(colName)
                                    else if (!r) recodeToNumeric.remove(colName)
                                })
                                Text("Recode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = whereClause,
                    onValueChange = { whereClause = it },
                    label = { Text("WHERE filter (optional)") },
                    placeholder = { Text("AGE > 25") },
                    singleLine = true,
                    modifier = Modifier.weight(0.68f)
                )
                OutlinedTextField(
                    value = limitStr,
                    onValueChange = { limitStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text("LIMIT") },
                    singleLine = true,
                    modifier = Modifier.weight(0.32f)
                )
            }

            Text("Generated SQL Preview:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
            ) {
                Text(
                    text = sqlPreview,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
fun SaveDataAsDialog(
    currentDataset: Dataset,
    initialFormat: DatasetSaveFormat,
    onDismiss: () -> Unit,
    onSaveToDevice: (String, DatasetSaveFormat) -> Unit,
    onSaveToWorkspace: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val defaultBase = remember(currentDataset.fileName) {
        currentDataset.fileName
            .substringBefore(" [")
            .removeSuffix(".sav")
            .removeSuffix(".json")
            .removeSuffix(".csv")
            .removeSuffix(".xlsx")
            .removeSuffix(".xls")
            .ifBlank { "StatLab_Data" }
    }
    var baseName by remember(defaultBase) { mutableStateOf(defaultBase) }
    var selectedFormat by remember(initialFormat) { mutableStateOf(initialFormat) }

    SpssDialogShell(
        title = if (s.isPersian) "ذخیره فایل داده (Save / Save As)" else "Save Data As",
        subtitle = "${currentDataset.cases.size} cases • ${currentDataset.variables.size} variables",
        onDismiss = onDismiss,
        okLabel = if (s.isPersian) "ذخیره در حافظه گوشی" else "Save to Device...",
        okEnabled = baseName.isNotBlank(),
        onOk = { onSaveToDevice(baseName.trim(), selectedFormat) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val nameFont = if (s.isPersian || containsPersianOrArabic(baseName)) VazirmatnFamily else MaterialTheme.typography.bodyMedium.fontFamily
            OutlinedTextField(
                value = baseName,
                onValueChange = { baseName = it },
                label = { Text(if (s.isPersian) "نام فایل (بدون پسوند)" else "File Name (without extension)") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = nameFont),
                modifier = Modifier.fillMaxWidth().testTag("save_as_filename_input")
            )

            Text(
                text = if (s.isPersian) "فرمت ذخیره‌سازی (Save as type):" else "Save as type:",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DatasetSaveFormat.entries.forEach { fmt ->
                    val isSel = selectedFormat == fmt
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isSel) 1.5.dp else 1.dp,
                                color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { selectedFormat = fmt }
                            .testTag("save_format_${fmt.extension}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSel, onClick = { selectedFormat = fmt })
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (s.isPersian) fmt.labelFa else fmt.labelEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onSaveToWorkspace(baseName.trim()) },
                    enabled = baseName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("save_as_workspace_btn")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (s.isPersian) "ذخیره سریع در فضای داخلی برنامه (Workspace)" else "Quick Save in App Workspace",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun RecentFilesDialog(
    recentFiles: List<RecentFileEntry>,
    onDismiss: () -> Unit,
    onOpenRecent: (RecentFileEntry) -> Unit,
    onClearRecent: () -> Unit,
    onBrowseDevice: () -> Unit
) {
    val s = LocalAppStrings.current
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    SpssDialogShell(
        title = s.fileRecentFiles,
        subtitle = if (s.isPersian) "فایل‌هایی که اخیراً باز یا ذخیره شده‌اند" else "Recently opened and saved datasets",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBrowseDevice,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (s.isPersian) "باز کردن از گوشی..." else "Browse Device...", style = MaterialTheme.typography.labelMedium)
                }

                if (recentFiles.isNotEmpty()) {
                    TextButton(onClick = onClearRecent) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.fileClearRecent, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (recentFiles.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(s.fileRecentEmpty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                recentFiles.forEachIndexed { idx, entry ->
                    val nameFont = if (s.isPersian || containsPersianOrArabic(entry.displayName)) VazirmatnFamily else MaterialTheme.typography.titleSmall.fontFamily
                    val sourceBadge = when (entry.sourceType) {
                        RecentFileSource.DEVICE_URI -> if (s.isPersian) "فایل گوشی" else "Device"
                        RecentFileSource.WORKSPACE -> if (s.isPersian) "فضای برنامه" else "Workspace"
                        RecentFileSource.SAMPLE -> if (s.isPersian) "نمونه" else "Sample"
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .clickable { onOpenRecent(entry) }
                            .testTag("recent_file_${idx}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = when (entry.sourceType) {
                                    RecentFileSource.DEVICE_URI -> Icons.Default.PhoneAndroid
                                    RecentFileSource.WORKSPACE -> Icons.Default.Save
                                    RecentFileSource.SAMPLE -> Icons.Default.TableChart
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}. ${entry.displayName}",
                                    fontFamily = nameFont,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.caseCount} cases • ${entry.varCount} vars • ${entry.formatExtension.uppercase()} • $sourceBadge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (entry.lastOpenedMillis > 0L) {
                                    Text(
                                        text = dateFmt.format(Date(entry.lastOpenedMillis)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

