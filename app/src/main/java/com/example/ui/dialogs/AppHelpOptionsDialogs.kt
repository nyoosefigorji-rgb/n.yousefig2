package com.example.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.StatisticsEngine
import com.example.export.ExportFormat
import com.example.export.ExportOptions
import com.example.export.ExportScope
import com.example.i18n.LocalAppStrings
import com.example.model.AppLanguage
import com.example.model.AppOptions
import com.example.model.Dataset
import com.example.model.OutputLabelDisplayMode
import com.example.model.OutputValueDisplayMode
import com.example.model.PredefinedTableLooks
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic
import com.example.viewmodel.ActiveDialog

@Composable
fun OptionsDialog(
    initialTab: Int,
    currentOptions: AppOptions,
    onDismiss: () -> Unit,
    onSave: (AppOptions) -> Unit,
    onOpenLegalReview: () -> Unit = {}
) {
    val s = LocalAppStrings.current
    var tab by remember { mutableIntStateOf(initialTab.coerceIn(0, 4)) }
    var opts by remember(currentOptions) { mutableStateOf(currentOptions) }

    SpssDialogShell(
        title = s.editOptions,
        subtitle = if (s.isPersian) "تنظیم جداول، نمایشگر، برچسب‌ها، آلفا و ظاهر" else "Configure Pivot Tables, Viewer, Labels, Alpha/Missing, and Theme",
        onDismiss = onDismiss,
        onOk = { onSave(opts); onDismiss() },
        onReset = { opts = AppOptions(legalAccepted = currentOptions.legalAccepted) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (s.isPersian) "جدول" else "Pivot", fontSize = 10.sp) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (s.isPersian) "نمایشگر" else "Viewer", fontSize = 10.sp) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(if (s.isPersian) "برچسب" else "Labels", fontSize = 10.sp) })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text(if (s.isPersian) "ظاهر" else "Theme", fontSize = 10.sp) })
                Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text(if (s.isPersian) "آمار / α" else "Stats / α", fontSize = 10.sp) })
            }

            when (tab) {
                0 -> {
                    Text("Default TableLook Style:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    PredefinedTableLooks.all.forEach { look ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(defaultTableLookId = look.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opts.defaultTableLookId == look.id, onClick = { opts = opts.copy(defaultTableLookId = look.id) })
                            Text(look.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                1 -> {
                    Text("Initial Output State:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    CheckOption("Center-align procedure titles", opts.viewerAlignTitleCenter) {
                        opts = opts.copy(viewerAlignTitleCenter = it)
                    }
                    CheckOption("Display commands in the log (Syntax log)", opts.viewerShowLog) {
                        opts = opts.copy(viewerShowLog = it)
                    }
                    CheckOption("Display notes and warning messages", opts.viewerShowWarnings) {
                        opts = opts.copy(viewerShowWarnings = it)
                    }
                    CheckOption("Show Value Labels in Data Editor (1 ↔ A)", opts.showValueLabelsInEditor) {
                        opts = opts.copy(showValueLabelsInEditor = it)
                    }
                    CheckOption("Show grid lines in Data Editor", opts.showGridLines) {
                        opts = opts.copy(showGridLines = it)
                    }
                }
                2 -> {
                    Text("Outline & Pivot Table Variable Display:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    OutputLabelDisplayMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(outputVarDisplay = mode) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opts.outputVarDisplay == mode, onClick = { opts = opts.copy(outputVarDisplay = mode) })
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    HorizontalDivider()
                    Text("Variable Values in Pivot Tables:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    OutputValueDisplayMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(outputValDisplay = mode) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opts.outputValDisplay == mode, onClick = { opts = opts.copy(outputValDisplay = mode) })
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                3 -> {
                    Text(
                        if (s.isPersian) "زبان برنامه (پیش‌فرض انگلیسی):" else "Interface Language (Default English):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    AppLanguage.entries.forEach { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { opts = opts.copy(language = lang) }
                                .testTag("option_lang_${lang.code}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opts.language == lang, onClick = { opts = opts.copy(language = lang) })
                            Text(
                                text = lang.displayName,
                                fontFamily = if (lang == AppLanguage.FA) VazirmatnFamily else MaterialTheme.typography.bodyMedium.fontFamily,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    HorizontalDivider()
                    Text(
                        if (s.isPersian) "پوسته نمایشی برنامه:" else "Application Appearance:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    listOf(
                        null to (if (s.isPersian) "هماهنگ با سیستم" else "Follow System Default"),
                        false to (if (s.isPersian) "حالت روشن (کلاسیک)" else "Light Mode (Classic Workspace)"),
                        true to (if (s.isPersian) "حالت تاریک (کنتراست بالا)" else "Dark Mode (High Contrast)")
                    ).forEach { (v, lbl) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(darkThemeOverride = v) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = opts.darkThemeOverride == v, onClick = { opts = opts.copy(darkThemeOverride = v) })
                            Text(lbl, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    HorizontalDivider()
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = s.authorCreditFull,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedButton(
                                onClick = {
                                    onSave(opts)
                                    onDismiss()
                                    onOpenLegalReview()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(s.helpLegalAgreement)
                            }
                        }
                    }
                }
                4 -> {
                    Text(
                        if (s.isPersian) "سطح خطای نوع اول (α) و بازه اطمینان پیش‌فرض:" else "Default Significance Level (α) & Confidence Interval:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    SpssAlphaCiSelector(
                        alpha = opts.defaultAlpha,
                        onAlphaChange = { newAlpha -> opts = opts.copy(defaultAlpha = newAlpha) }
                    )
                    HorizontalDivider()
                    Text(
                        if (s.isPersian) "نحوه برخورد پیش‌فرض با داده‌های گمشده:" else "Default Missing Values Exclusion:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(defaultMissingPairwise = true) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = opts.defaultMissingPairwise, onClick = { opts = opts.copy(defaultMissingPairwise = true) })
                        Text(if (s.isPersian) "حذف جفتی (Pairwise — تحلیل به تحلیل، توصیه‌شده)" else "Exclude cases analysis by analysis (Pairwise)", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { opts = opts.copy(defaultMissingPairwise = false) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = !opts.defaultMissingPairwise, onClick = { opts = opts.copy(defaultMissingPairwise = false) })
                        Text(if (s.isPersian) "حذف فهرستی (Listwise)" else "Exclude cases listwise", style = MaterialTheme.typography.bodySmall)
                    }
                    CheckOption(
                        if (s.isPersian) "برجسته‌سازی تصمیم رد H0 بر اساس آلفا (p < α)" else "Show Decision (α) & significance flags at default α",
                        opts.highlightSigAtAlpha
                    ) {
                        opts = opts.copy(highlightSigAtAlpha = it)
                    }
                }
            }
        }
    }
}

@Composable
fun VariableInfoDialog(
    dataset: Dataset,
    initialVarName: String?,
    onDismiss: () -> Unit
) {
    var selectedName by remember(dataset, initialVarName) {
        mutableStateOf(initialVarName ?: dataset.variables.firstOrNull()?.name.orEmpty())
    }
    val selectedVar = dataset.getVariable(selectedName) ?: dataset.variables.firstOrNull()

    SpssDialogShell(
        title = "Variable Information (Utilities)",
        subtitle = "Active dataset: ${dataset.fileName}",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Variables (${dataset.variables.size}):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 210.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(dataset.variables, key = { it.name }) { v ->
                    VariableRowItem(v, selected = v.name == selectedVar?.name) { selectedName = v.name }
                }
            }

            selectedVar?.let { v ->
                HorizontalDivider()
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Name: ${v.name}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                        Text("Label: ${v.label.ifBlank { "(None)" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Type: ${v.type.displayName} (Width ${v.width}, Decimals ${v.decimals})", style = MaterialTheme.typography.bodySmall)
                        Text("Measurement Level: ${v.measure.displayName}", style = MaterialTheme.typography.bodySmall)
                        Text("Missing Values: ${v.missing.summary()}", style = MaterialTheme.typography.bodySmall)
                        if (v.valueLabels.isNotEmpty()) {
                            Text("Value Labels:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                            v.valueLabels.forEach { (k, lbl) ->
                                Text("  $k = $lbl", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CaseStudiesHelpDialog(
    onDismiss: () -> Unit,
    onLaunchDialog: (ActiveDialog) -> Unit
) {
    val tutorials = remember {
        listOf(
            Triple("Frequencies & Bar Charts", "Analyze > Descriptive Statistics > Frequencies... Select categorical variables and enable Bar/Pie/Histogram charts.", ActiveDialog.Frequencies),
            Triple("Descriptives & Explore (Normality)", "Analyze > Descriptive Statistics > Explore... Compute Shapiro-Wilk, Kolmogorov-Smirnov, M-Estimators & Boxplots.", ActiveDialog.Explore),
            Triple("Crosstabs & Chi-Square", "Analyze > Descriptive Statistics > Crosstabs... Test independence between categorical variables with Row/Expected counts.", ActiveDialog.Crosstabs),
            Triple("Building Charts & P-P / Q-Q Plots", "Graphs > Chart Builder or Analyze > Descriptive Statistics > P-P / Q-Q Plots to inspect distribution fit.", ActiveDialog.ChartBuilder),
            Triple("Subgroup Means & One-Way ANOVA", "Analyze > Compare Means... Run Means, One-Sample, Independent (with Levene & Welch), Paired T, or One-Way ANOVA with Tukey/Bonferroni.", ActiveDialog.OneWayAnova),
            Triple("GLM Univariate (Factorial ANOVA & ANCOVA)", "Analyze > General Linear Model > Univariate... Factorial Type III SS, Interactions, Covariates, EM Means, Partial Eta² & Profile Plots.", ActiveDialog.GlmUnivariate),
            Triple("GLM MANOVA & Repeated Measures", "Analyze > General Linear Model... Multivariate MANOVA (Wilks' Lambda, Pillai's Trace) and Repeated Measures with Greenhouse-Geisser.", ActiveDialog.GlmRepeated),
            Triple("Correlation, Regression & Mediation", "Analyze > Regression... Hierarchical Linear Regression (VIF, Durbin-Watson), Nonlinear Curve Fit, and Sobel Mediation Path Diagram.", ActiveDialog.LinearRegression),
            Triple("Binary Logistic Regression", "Analyze > Regression > Binary Logistic... Hosmer-Lemeshow, Nagelkerke R², Odds Ratio Exp(B) & Classification Table.", ActiveDialog.BinaryLogistic),
            Triple("Discriminant Function Analysis", "Analyze > Classify > Discriminant... Box's M, Wilks' Lambda, Structure Matrix, Fisher Functions & Leave-One-Out Cross-Validation.", ActiveDialog.DiscriminantAnalysis),
            Triple("Case Summaries & Reports", "Analyze > Reports > Case Summaries... Group cases, choose summary statistics, and limit case listings.", ActiveDialog.CaseSummaries),
            Triple("Reliability (Cronbach) & Factor Analysis", "Analyze > Scale / Dimension Reduction... Cronbach's Alpha if Deleted, KMO, Bartlett, PCA & Varimax Scree Plot.", ActiveDialog.FactorAnalysis),
            Triple("Multidimensional Scaling (ALSCAL)", "Analyze > Scale > Multidimensional Scaling (ALSCAL)... Euclidean/Minkowski stimulus coordinates, S-stress & R².", ActiveDialog.MdsAlscal),
            Triple("Loglinear & Logit Models", "Analyze > Loglinear... Hierarchical Model Selection (HILOGLINEAR), General Loglinear & Logit frequency modeling.", ActiveDialog.Hiloglinear),
            Triple("K-Means & TwoStep Cluster Analysis", "Analyze > Classify... Segment cases automatically with BIC/AIC TwoStep or K-Means F-ratios.", ActiveDialog.TwoStepCluster),
            Triple("Nonparametric & Kaplan-Meier Survival", "Analyze > Nonparametric / Survival... Mann-Whitney, Kruskal-Wallis, Wilcoxon, Friedman, and Kaplan-Meier Log-Rank curves.", ActiveDialog.KaplanMeier),
            Triple("Recode, Visual Binning & Replace Missing", "Transform > Recode, Visual Binning or Replace Missing Values (SMEAN/Linear Interpolation) for clean scale preparation.", ActiveDialog.VisualBinning),
            Triple("Sort, Split, Select, Weight & Data Tools", "Data > Sort Cases/Variables, Transpose, Merge Files, Weight Cases, Identify Duplicate & Unusual Cases.", ActiveDialog.DuplicateCases)
        )
    }

    SpssDialogShell(
        title = "Procedure Guide & Walkthroughs",
        subtitle = "Interactive reference covering all statistical procedures",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tutorials.forEach { (title, desc, targetDialog) ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = { onLaunchDialog(targetDialog) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text("Try", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlossaryHelpDialog(onDismiss: () -> Unit) {
    SpssDialogShell(
        title = "Statistical Terms Glossary",
        subtitle = "Tap any highlighted table header in Output Viewer for contextual help",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatisticsEngine.glossaryDefinitions.forEach { (term, def) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp)
                ) {
                    Text(term, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(2.dp))
                    Text(def, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun ExportOutputDialog(
    hasOutput: Boolean,
    onDismiss: () -> Unit,
    onSaveToDevice: (ExportFormat, ExportScope, ExportOptions) -> Unit,
    onShareReport: (ExportFormat, ExportScope, ExportOptions) -> Unit
) {
    val s = LocalAppStrings.current
    var selectedFormat by remember { mutableStateOf(ExportFormat.PDF) }
    var selectedScope by remember { mutableStateOf(ExportScope.ALL_VISIBLE) }
    var includeToc by remember { mutableStateOf(true) }
    var includePageNumbers by remember { mutableStateOf(true) }

    // Accordions collapsed by default
    var objectsExpanded by remember { mutableStateOf(false) }
    var formatExpanded by remember { mutableStateOf(false) }
    var reportOptionsExpanded by remember { mutableStateOf(false) }

    val currentExportOptions = ExportOptions(
        includeTableOfContents = includeToc,
        includePageNumbers = includePageNumbers
    )

    SpssDialogShell(
        title = s.fileExportOutput,
        subtitle = if (s.isPersian) "خروجی جداول و نمودارها با پشتیبانی کامل از فونت فارسی" else "Export Pivot Tables and Charts to PDF, HTML, Word, Excel, or Text",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!hasOutput) {
                Text(
                    if (s.isPersian) "هنوز خروجی‌ای تولید نشده است. ابتدا یک تحلیل یا نمودار اجرا کنید." else "No output sections exist yet. Run an analysis or chart first before exporting.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // 1. Objects to Export (collapsed accordion)
            ExportAccordionCard(
                title = s.exportObjectsLabel,
                summary = selectedScope.label,
                expanded = objectsExpanded,
                tag = "export_acc_objects",
                onToggle = { objectsExpanded = !objectsExpanded }
            ) {
                ExportScope.entries.forEach { sc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { selectedScope = sc }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedScope == sc, onClick = { selectedScope = sc })
                        Text(sc.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // 2. Document Type (collapsed accordion)
            ExportAccordionCard(
                title = s.exportDocTypeLabel,
                summary = selectedFormat.label,
                expanded = formatExpanded,
                tag = "export_acc_format",
                onToggle = { formatExpanded = !formatExpanded }
            ) {
                ExportFormat.entries.forEach { fmt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selectedFormat == fmt) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface)
                            .clickable { selectedFormat = fmt }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedFormat == fmt, onClick = { selectedFormat = fmt })
                        Text(fmt.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // 3. Pagination & Table of Contents Options (collapsed accordion, both checked by default)
            val optsSummary = buildString {
                if (includeToc) append(if (s.isPersian) "فهرست مطالب" else "TOC")
                if (includeToc && includePageNumbers) append(" + ")
                if (includePageNumbers) append(if (s.isPersian) "شماره صفحه" else "Pages")
                if (!includeToc && !includePageNumbers) append(if (s.isPersian) "ساده" else "Plain")
            }
            ExportAccordionCard(
                title = s.exportReportOptionsLabel,
                summary = optsSummary,
                expanded = reportOptionsExpanded,
                tag = "export_acc_options",
                onToggle = { reportOptionsExpanded = !reportOptionsExpanded }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { includeToc = !includeToc }
                        .padding(vertical = 2.dp)
                        .testTag("export_checkbox_toc"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = includeToc, onCheckedChange = { includeToc = it })
                    Text(s.exportIncludeToc, style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { includePageNumbers = !includePageNumbers }
                        .padding(vertical = 2.dp)
                        .testTag("export_checkbox_pages"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = includePageNumbers, onCheckedChange = { includePageNumbers = it })
                    Text(s.exportIncludePageNumbers, style = MaterialTheme.typography.bodyMedium)
                }
            }

            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onSaveToDevice(selectedFormat, selectedScope, currentExportOptions) },
                    enabled = hasOutput,
                    modifier = Modifier.weight(1f).testTag("export_save_as")
                ) {
                    Text(if (s.isPersian) "ذخیره فایل..." else "Save As...")
                }
                OutlinedButton(
                    onClick = { onShareReport(selectedFormat, selectedScope, currentExportOptions) },
                    enabled = hasOutput,
                    modifier = Modifier.weight(1f).testTag("export_share")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (s.isPersian) "اشتراک‌گذاری" else "Share")
                }
            }
        }
    }
}

@Composable
private fun ExportAccordionCard(
    title: String,
    summary: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun DatasetPathInfoDialog(
    fileName: String,
    locationPath: String?,
    caseCount: Int,
    varCount: Int,
    onDismiss: () -> Unit,
    onSaveAs: () -> Unit
) {
    val s = LocalAppStrings.current
    val ctx = LocalContext.current
    val resolvedPath = locationPath?.takeIf { it.isNotBlank() } ?: s.filePathUnsavedMemory

    SpssDialogShell(
        title = s.filePathDialogTitle,
        subtitle = "$caseCount cases • $varCount variables",
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(s.filePathFullNameLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = fileName,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp).testTag("dataset_path_filename")
                )
            }

            Text(s.filePathLocationLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = resolvedPath,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp).testTag("dataset_path_uri")
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("File Path", resolvedPath))
                    },
                    modifier = Modifier.weight(1f).testTag("dataset_path_copy")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.filePathCopyPath, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (!locationPath.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    data = Uri.parse(locationPath)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(Intent.createChooser(intent, s.filePathOpenLocation))
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("dataset_path_open")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.filePathOpenLocation, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Button(
                        onClick = {
                            onDismiss()
                            onSaveAs()
                        },
                        modifier = Modifier.weight(1f).testTag("dataset_path_save_as")
                    ) {
                        Icon(Icons.Default.SaveAs, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.fileSaveAs, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

