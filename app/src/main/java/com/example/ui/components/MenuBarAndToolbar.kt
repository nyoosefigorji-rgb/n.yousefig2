package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.GroupWork
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.ScatterPlot
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.SampleDatasets
import com.example.i18n.LocalAppStrings
import com.example.model.ChartType
import com.example.model.DataEditorTab
import com.example.model.DialogProcedure
import com.example.model.RecentFileEntry
import com.example.model.WorkspaceWindow
import com.example.viewmodel.ActiveDialog
import com.example.viewmodel.StatLabUiState

private enum class TopMenuCategory(val tagKey: String) {
    FILE("file"),
    EDIT("edit"),
    VIEW("view"),
    DATA("data"),
    TRANSFORM("transform"),
    ANALYZE("analyze"),
    GRAPHS("graphs"),
    UTILITIES("utilities"),
    WINDOW("window"),
    HELP("help")
}

private enum class FileSubmenu {
    OPEN,
    IMPORT
}

private enum class AnalyzeSubmenu {
    REPORTS,
    DESCRIPTIVE,
    COMPARE_MEANS,
    GLM,
    CORRELATE,
    REGRESSION,
    LOGLINEAR,
    CLASSIFY,
    DIMENSION,
    SCALE,
    NONPARAMETRIC,
    MULT_RESPONSE,
    SURVIVAL,
    FORECASTING
}

private enum class GraphsSubmenu {
    LEGACY_DIALOGS
}

@Composable
fun SpssMenuAndToolbar(
    state: StatLabUiState,
    onNewData: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit,
    onOpenProcedure: (DialogProcedure) -> Unit,
    onOpenDataFromDevice: () -> Unit,
    onOpenRecentFile: (RecentFileEntry) -> Unit,
    onPickExcelFile: () -> Unit,
    onPickTextOrCsvFile: () -> Unit,
    onPickSyntaxFile: () -> Unit,
    onSaveData: () -> Unit,
    onSaveAsData: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCutCell: () -> Unit,
    onCopyCell: () -> Unit,
    onPasteCell: () -> Unit,
    onDeleteSelectedCase: () -> Unit,
    onDeleteSelectedVariable: () -> Unit,
    onInsertCase: () -> Unit,
    onInsertVariable: () -> Unit,
    onCopyOutput: () -> Unit,
    onToggleValueLabels: () -> Unit,
    onToggleGridLines: () -> Unit,
    onToggleToolbar: () -> Unit,
    onShowAllOutput: () -> Unit,
    onSwitchWindow: (WorkspaceWindow) -> Unit,
    onSwitchDataTab: (DataEditorTab) -> Unit,
    onRunSyntax: () -> Unit
) {
    val s = LocalAppStrings.current
    var openMenu by remember { mutableStateOf<TopMenuCategory?>(null) }
    var expandedFileSubmenu by remember { mutableStateOf<FileSubmenu?>(null) }
    var expandedAnalyzeSubmenu by remember { mutableStateOf<AnalyzeSubmenu?>(null) }
    var expandedGraphsSubmenu by remember { mutableStateOf<GraphsSubmenu?>(null) }
    var showDialogRecall by remember { mutableStateOf(false) }

    LaunchedEffect(state.openFileMenuSignal) {
        if (state.openFileMenuSignal > 0) {
            expandedFileSubmenu = null
            expandedAnalyzeSubmenu = null
            expandedGraphsSubmenu = null
            openMenu = TopMenuCategory.FILE
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Window Title Banner with polished gradient depth + Author + Language Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary
                        )
                    )
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenDialog(ActiveDialog.AboutSoftware) }
                        .padding(5.dp)
                        .testTag("toolbar_app_icon"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app_logo),
                        contentDescription = s.helpAboutSoftware,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.appTitle,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("toolbar_app_title")
                    )
                    Text(
                        text = formatHeaderFileName(state.dataset.fileName, state.hasUnsavedChanges),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onOpenDialog(ActiveDialog.DatasetPathInfo) }
                            .padding(vertical = 1.dp)
                            .testTag("toolbar_file_path")
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.dataset.weightVariable != null) {
                    StatusChip(s.weightOnChip)
                }
                if (state.dataset.splitFileConfig.isActive) {
                    StatusChip(s.splitOnChip)
                }
                if (state.dataset.selectCasesConfig.isFiltering) {
                    StatusChip(s.filterOnChip)
                }
            }
        }

        // Authentic SPSS Menu Bar: File Edit View Data Transform Analyze Graphs Utilities Window Help
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopMenuCategory.entries.forEach { cat ->
                val catTitle = when (cat) {
                    TopMenuCategory.FILE -> s.menuFile
                    TopMenuCategory.EDIT -> s.menuEdit
                    TopMenuCategory.VIEW -> s.menuView
                    TopMenuCategory.DATA -> s.menuData
                    TopMenuCategory.TRANSFORM -> s.menuTransform
                    TopMenuCategory.ANALYZE -> s.menuAnalyze
                    TopMenuCategory.GRAPHS -> s.menuGraphs
                    TopMenuCategory.UTILITIES -> s.menuUtilities
                    TopMenuCategory.WINDOW -> s.menuWindow
                    TopMenuCategory.HELP -> s.menuHelp
                }
                Box {
                    Text(
                        text = catTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (openMenu == cat) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (openMenu == cat) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                expandedFileSubmenu = null
                                expandedAnalyzeSubmenu = null
                                expandedGraphsSubmenu = null
                                openMenu = if (openMenu == cat) null else cat
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("menu_${cat.tagKey}")
                    )

                    DropdownMenu(
                        expanded = openMenu == cat,
                        onDismissRequest = {
                            expandedFileSubmenu = null
                            expandedAnalyzeSubmenu = null
                            expandedGraphsSubmenu = null
                            openMenu = null
                        },
                        modifier = Modifier.heightIn(max = 520.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (s.isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            when (cat) {
                            TopMenuCategory.FILE -> {
                                MenuEntry(s.fileNewData, Icons.Default.NoteAdd) {
                                    expandedFileSubmenu = null; openMenu = null; onNewData()
                                }

                                CascadingSubmenuParent(
                                    title = s.fileOpenMenu,
                                    icon = Icons.Default.FolderOpen,
                                    expanded = expandedFileSubmenu == FileSubmenu.OPEN,
                                    tag = "file_submenu_open"
                                ) {
                                    expandedFileSubmenu = if (expandedFileSubmenu == FileSubmenu.OPEN) null else FileSubmenu.OPEN
                                }
                                AnimatedVisibility(visible = expandedFileSubmenu == FileSubmenu.OPEN) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.fileOpenData, Icons.Default.FolderOpen, tag = "menu_open_data") {
                                            expandedFileSubmenu = null; openMenu = null; onOpenDataFromDevice()
                                        }
                                        MenuEntry(s.fileOpenSample, Icons.Default.TableChart, tag = "menu_open_sample") {
                                            expandedFileSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.SampleFiles)
                                        }
                                        MenuEntry(s.fileOpenSyntax, Icons.Default.Code, tag = "menu_open_syntax") {
                                            expandedFileSubmenu = null; openMenu = null; onPickSyntaxFile()
                                        }
                                    }
                                }

                                CascadingSubmenuParent(
                                    title = s.fileImportMenu,
                                    icon = Icons.Default.UploadFile,
                                    expanded = expandedFileSubmenu == FileSubmenu.IMPORT,
                                    tag = "file_submenu_import"
                                ) {
                                    expandedFileSubmenu = if (expandedFileSubmenu == FileSubmenu.IMPORT) null else FileSubmenu.IMPORT
                                }
                                AnimatedVisibility(visible = expandedFileSubmenu == FileSubmenu.IMPORT) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.fileImportExcel, Icons.Default.TableChart, tag = "menu_import_excel") {
                                            expandedFileSubmenu = null; openMenu = null; onPickExcelFile()
                                        }
                                        MenuEntry(s.fileImportTextWizard, Icons.Default.Description, tag = "menu_import_text_wizard") {
                                            expandedFileSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.TextImportWizard(SampleDatasets.createSampleDelimitedText(), "demo.txt"))
                                        }
                                        MenuEntry(s.fileImportLocalCsv, Icons.Default.FolderOpen, tag = "menu_import_local_csv") {
                                            expandedFileSubmenu = null; openMenu = null; onPickTextOrCsvFile()
                                        }
                                        MenuEntry(s.fileImportDb, Icons.Default.Storage, tag = "menu_import_db") {
                                            expandedFileSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.DatabaseWizard)
                                        }
                                    }
                                }

                                HorizontalDivider()
                                MenuEntry(s.fileSaveData, Icons.Default.Save) {
                                    expandedFileSubmenu = null; openMenu = null; onSaveData()
                                }
                                MenuEntry(s.fileSaveAs, Icons.Default.SaveAs) {
                                    expandedFileSubmenu = null; openMenu = null; onSaveAsData()
                                }
                                MenuEntry(s.fileExportOutput, Icons.Default.PictureAsPdf) {
                                    expandedFileSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.ExportOutput)
                                }
                                HorizontalDivider()
                                Text(
                                    text = s.fileRecentFiles,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                )
                                if (state.recentFiles.isEmpty()) {
                                    MenuEntry(s.fileRecentEmpty, Icons.Default.History, enabled = false) {}
                                } else {
                                    state.recentFiles.take(5).forEachIndexed { idx, entry ->
                                        MenuEntry(
                                            title = "${idx + 1} ${entry.displayName}",
                                            icon = Icons.Default.History
                                        ) {
                                            expandedFileSubmenu = null; openMenu = null; onOpenRecentFile(entry)
                                        }
                                    }
                                    MenuEntry(s.fileViewAllRecent, Icons.Default.FolderOpen) {
                                        expandedFileSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.RecentFiles)
                                    }
                                }
                            }

                            TopMenuCategory.EDIT -> {
                                val canEditCell = state.activeWindow == WorkspaceWindow.DATA_EDITOR &&
                                    state.dataEditorTab == DataEditorTab.DATA_VIEW &&
                                    state.dataset.cases.isNotEmpty() &&
                                    state.dataset.variables.isNotEmpty()
                                MenuEntry(s.editUndo, Icons.AutoMirrored.Filled.Undo, enabled = state.undoAvailable) { openMenu = null; onUndo() }
                                MenuEntry(s.editRedo, Icons.AutoMirrored.Filled.Redo, enabled = state.redoAvailable) { openMenu = null; onRedo() }
                                HorizontalDivider()
                                MenuEntry(s.editCutCell, Icons.Default.ContentCut, enabled = canEditCell, tag = "menu_edit_cut_cell") { openMenu = null; onCutCell() }
                                MenuEntry(s.editCopyCell, Icons.Default.ContentCopy, enabled = canEditCell, tag = "menu_edit_copy_cell") { openMenu = null; onCopyCell() }
                                MenuEntry(s.editPasteCell, Icons.Default.ContentPaste, enabled = canEditCell && state.cellClipboard != null, tag = "menu_edit_paste_cell") { openMenu = null; onPasteCell() }
                                HorizontalDivider()
                                MenuEntry(s.editFindReplace, Icons.Default.FindReplace) { openMenu = null; onOpenDialog(ActiveDialog.FindReplace) }
                                MenuEntry(s.editGoToCaseVar, Icons.Default.CompareArrows) { openMenu = null; onOpenDialog(ActiveDialog.GoToCaseVar) }
                                MenuEntry(s.editInsertCase, Icons.Default.Add) { openMenu = null; onInsertCase() }
                                MenuEntry(s.editInsertVar, Icons.Default.Add) { openMenu = null; onInsertVariable() }
                                MenuEntry(s.editDeleteCase, Icons.Default.Delete, enabled = state.dataset.cases.isNotEmpty(), tag = "menu_edit_delete_case") { openMenu = null; onDeleteSelectedCase() }
                                MenuEntry(s.editDeleteVar, Icons.Default.Delete, enabled = state.dataset.variables.size > 1, tag = "menu_edit_delete_var") { openMenu = null; onDeleteSelectedVariable() }
                                HorizontalDivider()
                                MenuEntry(s.editCopyOutput, Icons.Default.ContentCopy) { openMenu = null; onCopyOutput() }
                                MenuEntry(s.editOptions, Icons.Default.Settings) { openMenu = null; onOpenDialog(ActiveDialog.Options(0)) }
                            }

                            TopMenuCategory.VIEW -> {
                                MenuEntry(s.viewValueLabels, Icons.Default.SwapHoriz, checked = state.options.showValueLabelsInEditor) { openMenu = null; onToggleValueLabels() }
                                MenuEntry(s.viewGridLines, Icons.Default.GridOn, checked = state.options.showGridLines) { openMenu = null; onToggleGridLines() }
                                MenuEntry(s.viewToolbar, Icons.Default.ViewSidebar, checked = state.showFormattingToolbar) { openMenu = null; onToggleToolbar() }
                                HorizontalDivider()
                                MenuEntry(s.viewShowAllOutput, Icons.Default.Visibility) { openMenu = null; onShowAllOutput() }
                            }

                            TopMenuCategory.DATA -> {
                                MenuEntry(s.dataSortCases, Icons.Default.Sort) { openMenu = null; onOpenDialog(ActiveDialog.SortCases) }
                                MenuEntry(s.dataSortVariables, Icons.Default.SwapVert) { openMenu = null; onOpenDialog(ActiveDialog.SortVariables) }
                                MenuEntry(s.dataTranspose, Icons.Default.SwapHoriz) { openMenu = null; onOpenDialog(ActiveDialog.Transpose) }
                                MenuEntry(s.dataAggregate, Icons.Default.Functions, tag = "menu_data_aggregate") { openMenu = null; onOpenDialog(ActiveDialog.AggregateData) }
                                MenuEntry(s.dataRestructure, Icons.Default.SwapHoriz, tag = "menu_data_restructure") { openMenu = null; onOpenDialog(ActiveDialog.RestructureData) }
                                MenuEntry(s.dataMergeFiles, Icons.Default.Merge) { openMenu = null; onOpenDialog(ActiveDialog.MergeFiles) }
                                MenuEntry(s.dataCopyDataset, Icons.Default.ContentCopy) { openMenu = null; onOpenDialog(ActiveDialog.CopyDataset) }
                                HorizontalDivider()
                                MenuEntry(s.dataValidate, Icons.Default.VerifiedUser, tag = "menu_data_validate") { openMenu = null; onOpenDialog(ActiveDialog.ValidateData) }
                                MenuEntry(s.dataSplitFile, Icons.Default.CallSplit) { openMenu = null; onOpenDialog(ActiveDialog.SplitFile) }
                                MenuEntry(s.dataSelectCases, Icons.Default.FilterAlt) { openMenu = null; onOpenDialog(ActiveDialog.SelectCases) }
                                MenuEntry(s.dataDuplicateCases, Icons.Default.Warning) { openMenu = null; onOpenDialog(ActiveDialog.DuplicateCases) }
                                MenuEntry(s.dataUnusualCases, Icons.Default.Analytics) { openMenu = null; onOpenDialog(ActiveDialog.UnusualCases) }
                                MenuEntry(s.dataDefineDates, Icons.Default.DateRange) { openMenu = null; onOpenDialog(ActiveDialog.DefineDates) }
                                HorizontalDivider()
                                MenuEntry(s.dataWeightCases, Icons.Default.Functions) { openMenu = null; onOpenDialog(ActiveDialog.WeightCases) }
                            }

                            TopMenuCategory.TRANSFORM -> {
                                MenuEntry(s.transformCompute, Icons.Default.Calculate) { openMenu = null; onOpenDialog(ActiveDialog.ComputeVariable) }
                                MenuEntry(s.transformCountValues, Icons.Default.Checklist, tag = "menu_transform_count") { openMenu = null; onOpenDialog(ActiveDialog.CountValuesWithinCases) }
                                MenuEntry(s.transformRecodeSame, Icons.Default.SwapHoriz) { openMenu = null; onOpenDialog(ActiveDialog.RecodeVariables(intoDifferent = false)) }
                                MenuEntry(s.transformRecodeDiff, Icons.Default.CompareArrows) { openMenu = null; onOpenDialog(ActiveDialog.RecodeVariables(intoDifferent = true)) }
                                MenuEntry(s.transformAutoRecode, Icons.Default.AutoFixHigh, tag = "menu_transform_autorecode") { openMenu = null; onOpenDialog(ActiveDialog.AutoRecode) }
                                MenuEntry(s.transformRankCases, Icons.Default.Sort, tag = "menu_transform_rank") { openMenu = null; onOpenDialog(ActiveDialog.RankCases) }
                                HorizontalDivider()
                                MenuEntry(s.transformReplaceMissing, Icons.Default.Healing) { openMenu = null; onOpenDialog(ActiveDialog.ReplaceMissing) }
                                MenuEntry(s.transformVisualBinning, Icons.Default.BarChart) { openMenu = null; onOpenDialog(ActiveDialog.VisualBinning) }
                                MenuEntry(s.transformCreateDummyVariables, Icons.Default.Add, tag = "menu_transform_dummy") { openMenu = null; onOpenDialog(ActiveDialog.CreateDummyVariables) }
                                MenuEntry(s.transformDateTimeWizard, Icons.Default.DateRange) { openMenu = null; onOpenDialog(ActiveDialog.DateTimeWizard) }
                                MenuEntry(s.transformRng, Icons.Default.Settings, tag = "menu_transform_rng") { openMenu = null; onOpenDialog(ActiveDialog.RngSettings) }
                            }

                            TopMenuCategory.ANALYZE -> {
                                fun toggleSub(sub: AnalyzeSubmenu) {
                                    expandedAnalyzeSubmenu = if (expandedAnalyzeSubmenu == sub) null else sub
                                }
                                fun launchAnalyze(dlg: ActiveDialog) {
                                    expandedAnalyzeSubmenu = null
                                    openMenu = null
                                    onOpenDialog(dlg)
                                }

                                // 0. Reports >
                                CascadingSubmenuParent(s.analyzeSubReports, Icons.Default.Description, expandedAnalyzeSubmenu == AnalyzeSubmenu.REPORTS, "analyze_sub_reports") { toggleSub(AnalyzeSubmenu.REPORTS) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.REPORTS) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeCaseSummaries, Icons.Default.TableChart, tag = "menu_analyze_case_summaries") { launchAnalyze(ActiveDialog.CaseSummaries) }
                                    }
                                }

                                // 1. Descriptive Statistics >
                                CascadingSubmenuParent(s.analyzeSubDescriptive, Icons.Default.TableChart, expandedAnalyzeSubmenu == AnalyzeSubmenu.DESCRIPTIVE, "analyze_sub_desc") { toggleSub(AnalyzeSubmenu.DESCRIPTIVE) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.DESCRIPTIVE) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeFrequencies, Icons.Default.TableChart) { launchAnalyze(ActiveDialog.Frequencies) }
                                        MenuEntry(s.analyzeDescriptives, Icons.Default.TableChart) { launchAnalyze(ActiveDialog.Descriptives) }
                                        MenuEntry(s.analyzeExplore, Icons.Default.Analytics) { launchAnalyze(ActiveDialog.Explore) }
                                        MenuEntry(s.analyzeCrosstabs, Icons.Default.GridOn) { launchAnalyze(ActiveDialog.Crosstabs) }
                                        MenuEntry(s.analyzeRatio, Icons.Default.Functions, tag = "menu_analyze_ratio") { launchAnalyze(ActiveDialog.RatioStats) }
                                        MenuEntry(s.analyzeProbPlots, Icons.Default.ShowChart) { launchAnalyze(ActiveDialog.ProbabilityPlots) }
                                    }
                                }

                                // 2. Compare Means >
                                CascadingSubmenuParent(s.analyzeSubCompareMeans, Icons.Default.CompareArrows, expandedAnalyzeSubmenu == AnalyzeSubmenu.COMPARE_MEANS, "analyze_sub_means") { toggleSub(AnalyzeSubmenu.COMPARE_MEANS) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.COMPARE_MEANS) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeMeansSubgroups, Icons.Default.TableChart) { launchAnalyze(ActiveDialog.CompareMeansSubgroups) }
                                        MenuEntry(s.analyzeOneSampleT, Icons.Default.Functions) { launchAnalyze(ActiveDialog.OneSampleT) }
                                        MenuEntry(s.analyzeIndependentT, Icons.Default.CompareArrows) { launchAnalyze(ActiveDialog.IndependentT) }
                                        MenuEntry(s.analyzePairedT, Icons.Default.SwapHoriz) { launchAnalyze(ActiveDialog.PairedT) }
                                        MenuEntry(s.analyzeOneWayAnova, Icons.Default.Assessment) { launchAnalyze(ActiveDialog.OneWayAnova) }
                                    }
                                }

                                // 3. General Linear Model >
                                CascadingSubmenuParent(s.analyzeSubGlm, Icons.Default.Functions, expandedAnalyzeSubmenu == AnalyzeSubmenu.GLM, "analyze_sub_glm") { toggleSub(AnalyzeSubmenu.GLM) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.GLM) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeGlmUnivariate, Icons.Default.Assessment) { launchAnalyze(ActiveDialog.GlmUnivariate) }
                                        MenuEntry(s.analyzeGlmMultivariate, Icons.Default.TableChart) { launchAnalyze(ActiveDialog.GlmMultivariate) }
                                        MenuEntry(s.analyzeGlmRepeated, Icons.Default.Timeline) { launchAnalyze(ActiveDialog.GlmRepeated) }
                                    }
                                }

                                // 4. Correlate >
                                CascadingSubmenuParent(s.analyzeSubCorrelate, Icons.Default.ScatterPlot, expandedAnalyzeSubmenu == AnalyzeSubmenu.CORRELATE, "analyze_sub_corr") { toggleSub(AnalyzeSubmenu.CORRELATE) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.CORRELATE) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeBivariateCorr, Icons.Default.ScatterPlot) { launchAnalyze(ActiveDialog.BivariateCorr) }
                                        MenuEntry(s.analyzePartialCorr, Icons.Default.ScatterPlot) { launchAnalyze(ActiveDialog.PartialCorr) }
                                        MenuEntry(s.analyzeDistances, Icons.Default.GridOn, tag = "menu_analyze_distances") { launchAnalyze(ActiveDialog.CorrelateDistances) }
                                    }
                                }

                                // 5. Regression >
                                CascadingSubmenuParent(s.analyzeSubRegression, Icons.Default.ShowChart, expandedAnalyzeSubmenu == AnalyzeSubmenu.REGRESSION, "analyze_sub_reg") { toggleSub(AnalyzeSubmenu.REGRESSION) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.REGRESSION) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeLinearReg, Icons.Default.ShowChart) { launchAnalyze(ActiveDialog.LinearRegression) }
                                        MenuEntry(s.analyzeCurveEstimation, Icons.Default.Timeline, tag = "menu_analyze_curve") { launchAnalyze(ActiveDialog.CurveEstimation) }
                                        MenuEntry(s.analyzeLogisticReg, Icons.Default.CallSplit) { launchAnalyze(ActiveDialog.BinaryLogistic) }
                                        MenuEntry(s.analyzeMediationSobel, Icons.Default.CallSplit) { launchAnalyze(ActiveDialog.MediationSobel) }
                                        MenuEntry(s.analyzeNonlinearReg, Icons.Default.Timeline) { launchAnalyze(ActiveDialog.NonlinearRegression) }
                                    }
                                }

                                // 5b. Loglinear >
                                CascadingSubmenuParent(s.analyzeSubLoglinear, Icons.Default.GridOn, expandedAnalyzeSubmenu == AnalyzeSubmenu.LOGLINEAR, "analyze_sub_loglinear") { toggleSub(AnalyzeSubmenu.LOGLINEAR) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.LOGLINEAR) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeLoglinearModel, Icons.Default.AutoFixHigh, tag = "menu_analyze_hiloglinear") { launchAnalyze(ActiveDialog.Hiloglinear) }
                                        MenuEntry(s.analyzeLoglinearGeneral, Icons.Default.TableChart, tag = "menu_analyze_genlog") { launchAnalyze(ActiveDialog.GeneralLoglinear(isLogitMode = false)) }
                                        MenuEntry(s.analyzeLoglinearLogit, Icons.Default.CallSplit, tag = "menu_analyze_logit") { launchAnalyze(ActiveDialog.GeneralLoglinear(isLogitMode = true)) }
                                    }
                                }

                                // 6. Classify >
                                CascadingSubmenuParent(s.analyzeSubClassify, Icons.Default.GroupWork, expandedAnalyzeSubmenu == AnalyzeSubmenu.CLASSIFY, "analyze_sub_classify") { toggleSub(AnalyzeSubmenu.CLASSIFY) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.CLASSIFY) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeDiscriminant, Icons.Default.Analytics) { launchAnalyze(ActiveDialog.DiscriminantAnalysis) }
                                        MenuEntry(s.analyzeKMeans, Icons.Default.BubbleChart) { launchAnalyze(ActiveDialog.KMeansCluster) }
                                        MenuEntry(s.analyzeHierarchicalCluster, Icons.Default.GroupWork, tag = "menu_analyze_hcl") { launchAnalyze(ActiveDialog.HierarchicalCluster) }
                                        MenuEntry(s.analyzeTwoStep, Icons.Default.GroupWork) { launchAnalyze(ActiveDialog.TwoStepCluster) }
                                    }
                                }

                                // 7. Dimension Reduction >
                                CascadingSubmenuParent(s.analyzeSubDimension, Icons.Default.BubbleChart, expandedAnalyzeSubmenu == AnalyzeSubmenu.DIMENSION, "analyze_sub_dim") { toggleSub(AnalyzeSubmenu.DIMENSION) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.DIMENSION) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeFactor, Icons.Default.Analytics) { launchAnalyze(ActiveDialog.FactorAnalysis) }
                                    }
                                }

                                // 8. Scale >
                                CascadingSubmenuParent(s.analyzeSubScale, Icons.Default.VerifiedUser, expandedAnalyzeSubmenu == AnalyzeSubmenu.SCALE, "analyze_sub_scale") { toggleSub(AnalyzeSubmenu.SCALE) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.SCALE) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeReliability, Icons.Default.VerifiedUser) { launchAnalyze(ActiveDialog.ReliabilityAnalysis) }
                                        MenuEntry(s.analyzeMdsAlscal, Icons.Default.ScatterPlot, tag = "menu_analyze_alscal") { launchAnalyze(ActiveDialog.MdsAlscal) }
                                    }
                                }

                                // 9. Nonparametric Tests >
                                CascadingSubmenuParent(s.analyzeSubNonparam, Icons.Default.Assessment, expandedAnalyzeSubmenu == AnalyzeSubmenu.NONPARAMETRIC, "analyze_sub_np") { toggleSub(AnalyzeSubmenu.NONPARAMETRIC) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.NONPARAMETRIC) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeNpChiSquare, Icons.Default.BarChart) { launchAnalyze(ActiveDialog.NpChiSquare) }
                                        MenuEntry(s.analyzeNpBinomial, Icons.Default.BarChart) { launchAnalyze(ActiveDialog.NpBinomial) }
                                        MenuEntry(s.analyzeNpRuns, Icons.Default.Timeline) { launchAnalyze(ActiveDialog.NpRuns) }
                                        MenuEntry(s.analyzeNpKs, Icons.Default.ShowChart) { launchAnalyze(ActiveDialog.NpKs) }
                                        MenuEntry(s.analyzeNp2Indep, Icons.Default.CompareArrows) { launchAnalyze(ActiveDialog.Np2Indep) }
                                        MenuEntry(s.analyzeNpKIndep, Icons.Default.Assessment) { launchAnalyze(ActiveDialog.NpKIndep) }
                                        MenuEntry(s.analyzeNp2Rel, Icons.Default.SwapHoriz) { launchAnalyze(ActiveDialog.Np2Rel) }
                                        MenuEntry(s.analyzeNpKRel, Icons.Default.TableChart) { launchAnalyze(ActiveDialog.NpKRel) }
                                    }
                                }

                                // 10. Multiple Response >
                                CascadingSubmenuParent(s.analyzeSubMultResp, Icons.Default.Checklist, expandedAnalyzeSubmenu == AnalyzeSubmenu.MULT_RESPONSE, "analyze_sub_mr") { toggleSub(AnalyzeSubmenu.MULT_RESPONSE) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.MULT_RESPONSE) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeMultRespFreq, Icons.Default.Checklist, tag = "menu_analyze_mr_freq") { launchAnalyze(ActiveDialog.MultipleResponse) }
                                        MenuEntry(s.analyzeMultRespCross, Icons.Default.GridOn, tag = "menu_analyze_mr_cross") { launchAnalyze(ActiveDialog.MultipleResponseCrosstabs) }
                                    }
                                }

                                // 11. Survival >
                                CascadingSubmenuParent(s.analyzeSubSurvival, Icons.Default.Timeline, expandedAnalyzeSubmenu == AnalyzeSubmenu.SURVIVAL, "analyze_sub_surv") { toggleSub(AnalyzeSubmenu.SURVIVAL) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.SURVIVAL) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeLifeTables, Icons.Default.TableChart, tag = "menu_analyze_lifetables") { launchAnalyze(ActiveDialog.LifeTables) }
                                        MenuEntry(s.analyzeKaplanMeier, Icons.Default.Timeline) { launchAnalyze(ActiveDialog.KaplanMeier) }
                                        MenuEntry(s.analyzeCoxRegression, Icons.Default.ShowChart, tag = "menu_analyze_cox") { launchAnalyze(ActiveDialog.CoxRegression) }
                                    }
                                }

                                // 12. Forecasting >
                                CascadingSubmenuParent(s.analyzeSubForecasting, Icons.Default.ShowChart, expandedAnalyzeSubmenu == AnalyzeSubmenu.FORECASTING, "analyze_sub_forecast") { toggleSub(AnalyzeSubmenu.FORECASTING) }
                                AnimatedVisibility(visible = expandedAnalyzeSubmenu == AnalyzeSubmenu.FORECASTING) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.analyzeAutocorrelations, Icons.Default.BarChart, tag = "menu_analyze_acf") { launchAnalyze(ActiveDialog.Autocorrelations) }
                                    }
                                }

                                // 13. ROC Curve...
                                MenuEntry(s.analyzeRocCurve, Icons.Default.ShowChart, tag = "menu_analyze_roc") { launchAnalyze(ActiveDialog.RocCurve) }
                            }

                            TopMenuCategory.GRAPHS -> {
                                fun launchLegacy(type: ChartType) {
                                    expandedGraphsSubmenu = null
                                    openMenu = null
                                    onOpenDialog(ActiveDialog.LegacyChart(type))
                                }
                                MenuEntry(s.graphsChartBuilder, Icons.Default.BarChart) {
                                    expandedGraphsSubmenu = null; openMenu = null; onOpenDialog(ActiveDialog.ChartBuilder)
                                }
                                CascadingSubmenuParent(
                                    title = s.graphsLegacyDialogs,
                                    icon = Icons.Default.PieChart,
                                    expanded = expandedGraphsSubmenu == GraphsSubmenu.LEGACY_DIALOGS,
                                    tag = "graphs_submenu_legacy"
                                ) {
                                    expandedGraphsSubmenu = if (expandedGraphsSubmenu == GraphsSubmenu.LEGACY_DIALOGS) null else GraphsSubmenu.LEGACY_DIALOGS
                                }
                                AnimatedVisibility(visible = expandedGraphsSubmenu == GraphsSubmenu.LEGACY_DIALOGS) {
                                    CascadingSubmenuContainer {
                                        MenuEntry(s.graphsLegacyBar, Icons.Default.BarChart) { launchLegacy(ChartType.SIMPLE_BAR) }
                                        MenuEntry(s.graphsLegacyLine, Icons.Default.ShowChart) { launchLegacy(ChartType.LINE) }
                                        MenuEntry(s.graphsLegacyArea, Icons.Default.Timeline) { launchLegacy(ChartType.AREA) }
                                        MenuEntry(s.graphsLegacyPie, Icons.Default.PieChart) { launchLegacy(ChartType.PIE) }
                                        MenuEntry(s.graphsLegacyBoxplot, Icons.Default.Assessment) { launchLegacy(ChartType.BOXPLOT) }
                                        MenuEntry(s.graphsLegacyScatter, Icons.Default.ScatterPlot) { launchLegacy(ChartType.SCATTER) }
                                        MenuEntry(s.graphsLegacyHistogram, Icons.Default.BarChart) { launchLegacy(ChartType.HISTOGRAM) }
                                    }
                                }
                            }

                            TopMenuCategory.UTILITIES -> {
                                MenuEntry(s.utilVarInfo, Icons.Default.Info) { openMenu = null; onOpenDialog(ActiveDialog.VariableInfo(null)) }
                                MenuEntry(s.utilSampleSize, Icons.Default.Calculate) { openMenu = null; onOpenDialog(ActiveDialog.SampleSizeCalc) }
                                MenuEntry(s.utilMemoryStatus, Icons.Default.Memory) { openMenu = null; onOpenDialog(ActiveDialog.MemoryManager) }
                                HorizontalDivider()
                                MenuEntry(s.utilSampleFiles, Icons.Default.FolderOpen) { openMenu = null; onOpenDialog(ActiveDialog.SampleFiles) }
                            }

                            TopMenuCategory.WINDOW -> {
                                MenuEntry(s.winDataView, Icons.Default.GridOn, checked = state.activeWindow == WorkspaceWindow.DATA_EDITOR && state.dataEditorTab == DataEditorTab.DATA_VIEW) {
                                    openMenu = null; onSwitchDataTab(DataEditorTab.DATA_VIEW)
                                }
                                MenuEntry(s.winVariableView, Icons.Default.TableChart, checked = state.activeWindow == WorkspaceWindow.DATA_EDITOR && state.dataEditorTab == DataEditorTab.VARIABLE_VIEW) {
                                    openMenu = null; onSwitchDataTab(DataEditorTab.VARIABLE_VIEW)
                                }
                                MenuEntry(s.winOutputViewer, Icons.Default.BarChart, checked = state.activeWindow == WorkspaceWindow.OUTPUT_VIEWER) {
                                    openMenu = null; onSwitchWindow(WorkspaceWindow.OUTPUT_VIEWER)
                                }
                                MenuEntry(s.winSyntaxEditor, Icons.Default.Code, checked = state.activeWindow == WorkspaceWindow.SYNTAX_EDITOR) {
                                    openMenu = null; onSwitchWindow(WorkspaceWindow.SYNTAX_EDITOR)
                                }
                            }

                            TopMenuCategory.HELP -> {
                                MenuEntry(s.helpCaseStudies, Icons.Default.HelpOutline) { openMenu = null; onOpenDialog(ActiveDialog.CaseStudiesHelp) }
                                MenuEntry(s.helpGlossary, Icons.Default.Info) { openMenu = null; onOpenDialog(ActiveDialog.GlossaryHelp) }
                                HorizontalDivider()
                                MenuEntry(s.helpLegalAgreement, Icons.Default.Gavel) { openMenu = null; onOpenDialog(ActiveDialog.LegalAgreementReview) }
                                MenuEntry(s.helpAboutSoftware, Icons.Default.Info, tag = "menu_help_about") { openMenu = null; onOpenDialog(ActiveDialog.AboutSoftware) }
                            }
                        }
                        }
                    }
                }
            }
        }

        // Quick Toolbar
        if (state.showFormattingToolbar) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ToolbarIconBtn(Icons.Default.FolderOpen, "Open Data", "toolbar_open") { onOpenDataFromDevice() }
                ToolbarIconBtn(Icons.Default.Save, "Save", "toolbar_save") { onSaveData() }
                ToolbarIconBtn(Icons.Default.SaveAs, "Save As", "toolbar_save_as") { onSaveAsData() }
                ToolbarIconBtn(Icons.Default.PictureAsPdf, "Export Output", "toolbar_export") { onOpenDialog(ActiveDialog.ExportOutput) }
                VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp))
                ToolbarIconBtn(Icons.AutoMirrored.Filled.Undo, "Undo", "toolbar_undo", enabled = state.undoAvailable) { onUndo() }
                ToolbarIconBtn(Icons.AutoMirrored.Filled.Redo, "Redo", "toolbar_redo", enabled = state.redoAvailable) { onRedo() }

                // Dialog Recall Button
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showDialogRecall = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("toolbar_dialog_recall"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.History, contentDescription = "Dialog Recall", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = showDialogRecall, onDismissRequest = { showDialogRecall = false }) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (s.isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            state.recentDialogs.forEach { proc ->
                                DropdownMenuItem(
                                    text = { Text(proc.title, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = { showDialogRecall = false; onOpenProcedure(proc) }
                                )
                            }
                        }
                    }
                }

                VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp))

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (state.options.showValueLabelsInEditor) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            1.dp,
                            if (state.options.showValueLabelsInEditor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { onToggleValueLabels() }
                        .testTag("toolbar_value_labels")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "1↔A",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.options.showValueLabelsInEditor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                VerticalDivider(modifier = Modifier.height(22.dp).padding(horizontal = 2.dp))
                ToolbarIconBtn(Icons.Default.FindReplace, "Find & Replace", "toolbar_find") { onOpenDialog(ActiveDialog.FindReplace) }
                ToolbarIconBtn(Icons.Default.Sort, "Sort Cases", "toolbar_sort") { onOpenDialog(ActiveDialog.SortCases) }
                ToolbarIconBtn(Icons.Default.CallSplit, "Split File", "toolbar_split") { onOpenDialog(ActiveDialog.SplitFile) }
                ToolbarIconBtn(Icons.Default.FilterAlt, "Select Cases", "toolbar_select") { onOpenDialog(ActiveDialog.SelectCases) }
                ToolbarIconBtn(Icons.Default.Calculate, "Compute Variable", "toolbar_compute") { onOpenDialog(ActiveDialog.ComputeVariable) }
                ToolbarIconBtn(Icons.Default.TableChart, "Frequencies", "toolbar_freq") { onOpenDialog(ActiveDialog.Frequencies) }
                ToolbarIconBtn(Icons.Default.BarChart, "Chart Builder", "toolbar_chart") { onOpenDialog(ActiveDialog.ChartBuilder) }
                ToolbarIconBtn(Icons.Default.PlayArrow, "Run Syntax", "toolbar_run_syntax") { onRunSyntax() }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun StatusChip(label: String) {
    Text(
        text = label,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.onPrimary)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun CascadingSubmenuParent(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (expanded) FontWeight.Bold else FontWeight.Normal,
                color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        modifier = Modifier
            .then(
                if (expanded) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                } else {
                    Modifier
                }
            )
            .testTag(tag),
        onClick = onClick
    )
}

@Composable
private fun CascadingSubmenuContainer(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
    ) {
        content()
    }
}

@Composable
private fun MenuEntry(
    title: String,
    icon: ImageVector,
    enabled: Boolean = true,
    checked: Boolean? = null,
    tag: String? = null,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(title, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = {
            if (checked == true) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        },
        enabled = enabled,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        onClick = onClick
    )
}

@Composable
private fun ToolbarIconBtn(
    icon: ImageVector,
    description: String,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(36.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(19.dp),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        )
    }
}

internal fun formatHeaderFileName(fileName: String, hasUnsavedChanges: Boolean = false): String {
    val dotIdx = fileName.lastIndexOf('.')
    val base = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
    val ext = if (dotIdx > 0) fileName.substring(dotIdx) else ""
    val shortBase = if (base.length > 7) "${base.take(7)}..." else base
    val star = if (hasUnsavedChanges) "*" else ""
    return "$shortBase$ext$star"
}

