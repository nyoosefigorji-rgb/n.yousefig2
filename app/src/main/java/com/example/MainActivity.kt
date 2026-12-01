package com.example

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.engine.ExtendedDataTransformEngine
import com.example.engine.MemoryResourceGuard
import com.example.engine.PivotTableBuilder
import com.example.export.ExportFormat
import com.example.export.ExportOptions
import com.example.export.ExportScope
import com.example.i18n.LocalAppStrings
import com.example.i18n.stringsFor
import com.example.model.AppLanguage
import com.example.model.DatasetSaveFormat
import com.example.model.OutputNode
import com.example.model.WorkspaceWindow
import com.example.ui.components.SpssMenuAndToolbar
import com.example.ui.dialogs.AboutSoftwareDialog
import com.example.ui.dialogs.AggregateDataDialog
import com.example.ui.dialogs.AutoRecodeDialog
import com.example.ui.dialogs.AutocorrelationsDialog
import com.example.ui.dialogs.BinaryLogisticDialog
import com.example.ui.dialogs.CountValuesWithinCasesDialog
import com.example.ui.dialogs.CoxRegressionDialog
import com.example.ui.dialogs.CreateDummyVariablesDialog
import com.example.ui.dialogs.CurveEstimationDialog
import com.example.ui.dialogs.DistancesDialog
import com.example.ui.dialogs.HierarchicalClusterDialog
import com.example.ui.dialogs.LifeTablesDialog
import com.example.ui.dialogs.RankCasesDialog
import com.example.ui.dialogs.RatioStatsDialog
import com.example.ui.dialogs.RestructureDataDialog
import com.example.ui.dialogs.RngSettingsDialog
import com.example.ui.dialogs.RocCurveDialog
import com.example.ui.dialogs.ValidateDataDialog
import com.example.ui.dialogs.BivariateCorrDialog
import com.example.ui.dialogs.CaseStudiesHelpDialog
import com.example.ui.dialogs.CaseSummariesDialog
import com.example.ui.dialogs.ChartBuilderDialog
import com.example.ui.dialogs.ComputeVariableDialog
import com.example.ui.dialogs.CopyDatasetDialog
import com.example.ui.dialogs.CrosstabsDialog
import com.example.ui.dialogs.DatabaseWizardDialog
import com.example.ui.dialogs.DatasetPathInfoDialog
import com.example.ui.dialogs.DateTimeWizardDialog
import com.example.ui.dialogs.DefineDatesDialog
import com.example.ui.dialogs.DescriptivesDialog
import com.example.ui.dialogs.DiscriminantAnalysisDialog
import com.example.ui.dialogs.DuplicateCasesDialog
import com.example.ui.dialogs.ExcelImportWizardDialog
import com.example.ui.dialogs.ExploreDialog
import com.example.ui.dialogs.ExportOutputDialog
import com.example.ui.dialogs.FactorAnalysisDialog
import com.example.ui.dialogs.FindReplaceDialog
import com.example.ui.dialogs.FrequenciesDialog
import com.example.ui.dialogs.GeneralLoglinearDialog
import com.example.ui.dialogs.GlmMultivariateDialog
import com.example.ui.dialogs.GlmUnivariateDialog
import com.example.ui.dialogs.GlossaryHelpDialog
import com.example.ui.dialogs.GoToCaseVarDialog
import com.example.ui.dialogs.HiloglinearDialog
import com.example.ui.dialogs.IndependentTDialog
import com.example.ui.dialogs.KMeansClusterDialog
import com.example.ui.dialogs.KaplanMeierDialog
import com.example.ui.dialogs.LinearRegressionDialog
import com.example.ui.dialogs.MdsAlscalDialog
import com.example.ui.dialogs.MeansSubgroupsDialog
import com.example.ui.dialogs.MediationSobelDialog
import com.example.ui.dialogs.MemoryManagerDialog
import com.example.ui.dialogs.MergeFilesDialog
import com.example.ui.dialogs.MissingValuesDialog
import com.example.ui.dialogs.MultipleResponseDialog
import com.example.ui.dialogs.NonlinearRegressionDialog
import com.example.ui.dialogs.Nonparam2IndepDialog
import com.example.ui.dialogs.Nonparam2RelDialog
import com.example.ui.dialogs.NonparamBinomialDialog
import com.example.ui.dialogs.NonparamChiSquareDialog
import com.example.ui.dialogs.NonparamKIndepDialog
import com.example.ui.dialogs.NonparamKRelDialog
import com.example.ui.dialogs.NonparamKsDialog
import com.example.ui.dialogs.NonparamRunsDialog
import com.example.ui.dialogs.OneSampleTDialog
import com.example.ui.dialogs.OneWayAnovaDialog
import com.example.ui.dialogs.OptionsDialog
import com.example.ui.dialogs.PairedTDialog
import com.example.ui.dialogs.PartialCorrDialog
import com.example.ui.dialogs.PivotingTraysDialog
import com.example.ui.dialogs.ProbabilityPlotsDialog
import com.example.ui.dialogs.RecentFilesDialog
import com.example.ui.dialogs.RecodeVariablesDialog
import com.example.ui.dialogs.ReliabilityDialog
import com.example.ui.dialogs.RepeatedMeasuresDialog
import com.example.ui.dialogs.ReplaceMissingValuesDialog
import com.example.ui.dialogs.SampleFilesDialog
import com.example.ui.dialogs.SampleSizeCalculatorDialog
import com.example.ui.dialogs.SaveDataAsDialog
import com.example.ui.dialogs.SelectCasesDialog
import com.example.ui.dialogs.SortCasesDialog
import com.example.ui.dialogs.SortVariablesDialog
import com.example.ui.dialogs.SplitFileDialog
import com.example.ui.dialogs.TableLooksAndEditDialog
import com.example.ui.dialogs.TextImportWizardDialog
import com.example.ui.dialogs.TransposeDialog
import com.example.ui.dialogs.TwoStepClusterDialog
import com.example.ui.dialogs.UnusualCasesDialog
import com.example.ui.dialogs.ValueLabelsDialog
import com.example.ui.dialogs.VariableInfoDialog
import com.example.ui.dialogs.VariableTypeDialog
import com.example.ui.dialogs.VisualBinningDialog
import com.example.ui.dialogs.WeightCasesDialog
import com.example.ui.dialogs.WhatsThisDialog
import com.example.ui.screens.DataEditorScreen
import com.example.ui.screens.LegalAgreementScreen
import com.example.ui.screens.OutputViewerScreen
import com.example.ui.screens.SyntaxEditorScreen
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatLabTheme
import com.example.viewmodel.ActiveDialog
import com.example.viewmodel.BusyUiState
import com.example.viewmodel.StatLabViewModel
import com.example.viewmodel.StatusBarUiState
import kotlinx.coroutines.flow.StateFlow

class MainActivity : ComponentActivity() {
    private val appViewModel: StatLabViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MemoryResourceGuard.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            StatLabApp(viewModel = appViewModel)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        appViewModel.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            PivotTableBuilder.clearCache()
            MemoryResourceGuard.releaseAfterProcedure(triggerLightTrim = level >= TRIM_MEMORY_RUNNING_LOW)
        }
    }
}

@Composable
fun StatLabApp(viewModel: StatLabViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val darkTheme = state.options.darkThemeOverride ?: isSystemInDarkTheme()
    val isPersian = state.options.language == AppLanguage.FA
    val strings = remember(state.options.language) { stringsFor(state.options.language) }
    val layoutDir = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr

    var pendingExportFormat by remember { mutableStateOf(ExportFormat.PDF) }
    var pendingExportScope by remember { mutableStateOf(ExportScope.ALL_VISIBLE) }
    var pendingExportOptions by remember { mutableStateOf(ExportOptions()) }
    var pendingSaveBaseName by remember { mutableStateOf("StatLab_Data") }
    var pendingSaveFormat by remember { mutableStateOf(DatasetSaveFormat.SPSS_SAV) }
    var externalDbUri by remember { mutableStateOf<Uri?>(null) }

    val spreadsheetAndTextMimes = remember {
        arrayOf(
            "application/x-spss-sav",
            "application/octet-stream",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel",
            "text/csv",
            "text/comma-separated-values",
            "text/tab-separated-values",
            "text/plain",
            "application/json",
            "*/*"
        )
    }

    val openTextLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val fileName = resolveFileName(context, uri) ?: "imported_data.txt"
            viewModel.importFromUri(context, uri, fileName)
        }
    }

    val openSyntaxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importSyntaxFromUri(uri)
        }
    }

    val openDbLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            externalDbUri = uri
            viewModel.openDialog(ActiveDialog.DatabaseWizard)
        }
    }

    val createExportDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) {
            viewModel.exportOutputToUri(context, uri, pendingExportFormat, pendingExportScope, pendingExportOptions)
        }
    }

    val createSaveDatasetLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) {
            viewModel.saveDatasetAsToDevice(context, uri, pendingSaveBaseName, pendingSaveFormat)
        }
    }

    StatLabTheme(darkTheme = darkTheme, isPersian = isPersian) {
        CompositionLocalProvider(
            LocalAppStrings provides strings,
            LocalLayoutDirection provides layoutDir
        ) {
            if (!state.options.legalAccepted) {
                LegalAgreementScreen(
                    currentLanguage = state.options.language,
                    isReadOnlyReview = false,
                    onSwitchLanguage = { viewModel.setLanguage(it) },
                    onAccept = { viewModel.acceptLegalTerms() },
                    onDecline = { (context as? Activity)?.finish() }
                )
            } else {
                // Back handler returns from secondary windows (Output Viewer / Syntax Editor) to Data Editor
                BackHandler(enabled = state.activeWindow != WorkspaceWindow.DATA_EDITOR) {
                    viewModel.setWorkspaceWindow(WorkspaceWindow.DATA_EDITOR)
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 720.dp

                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            if (!useRail) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    StatusBarHost(viewModel.statusBarState)
                                    NavigationBar {
                                        WorkspaceNavItems(
                                            activeWindow = state.activeWindow,
                                            outputCount = state.outputSections.size,
                                            onSelect = { viewModel.setWorkspaceWindow(it) }
                                        ).forEach { item ->
                                            NavigationBarItem(
                                                selected = item.selected,
                                                onClick = item.onClick,
                                                icon = item.icon,
                                                label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                modifier = Modifier.testTag(item.tag)
                                            )
                                        }
                                    }
                                }
                            } else {
                                StatusBarHost(viewModel.statusBarState)
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useRail) {
                                NavigationRail(
                                    modifier = Modifier.fillMaxHeight(),
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    WorkspaceNavItems(
                                        activeWindow = state.activeWindow,
                                        outputCount = state.outputSections.size,
                                        onSelect = { viewModel.setWorkspaceWindow(it) }
                                    ).forEach { item ->
                                        NavigationRailItem(
                                            selected = item.selected,
                                            onClick = item.onClick,
                                            icon = item.icon,
                                            label = { Text(item.label, maxLines = 1) },
                                            modifier = Modifier.testTag(item.tag)
                                        )
                                    }
                                }
                                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                            }

                            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                SpssMenuAndToolbar(
                                    state = state,
                                    onNewData = { viewModel.newBlankDataset() },
                                    onOpenDialog = { viewModel.openDialog(it) },
                                    onOpenProcedure = { viewModel.openProcedure(it) },
                                    onOpenDataFromDevice = { openTextLauncher.launch(spreadsheetAndTextMimes) },
                                    onOpenRecentFile = { entry -> viewModel.openRecentFile(entry) },
                                    onPickExcelFile = { openTextLauncher.launch(spreadsheetAndTextMimes) },
                                    onPickTextOrCsvFile = { openTextLauncher.launch(spreadsheetAndTextMimes) },
                                    onPickSyntaxFile = { openSyntaxLauncher.launch(arrayOf("text/plain", "*/*")) },
                                    onSaveData = { viewModel.saveCurrentDataset(context) },
                                    onSaveAsData = { viewModel.openDialog(ActiveDialog.SaveDataAs) },
                                    onUndo = { viewModel.undo() },
                                    onRedo = { viewModel.redo() },
                                    onCutCell = { viewModel.cutSelectedCell() },
                                    onCopyCell = { viewModel.copySelectedCell() },
                                    onPasteCell = { viewModel.pasteToSelectedCell() },
                                    onDeleteSelectedCase = { viewModel.deleteSelectedCase() },
                                    onDeleteSelectedVariable = { viewModel.deleteSelectedVariable() },
                                    onInsertCase = { viewModel.addNewCase() },
                                    onInsertVariable = { viewModel.insertNewVariable() },
                                    onCopyOutput = { viewModel.copyOutputToClipboard(context) },
                                    onToggleValueLabels = { viewModel.toggleValueLabelsInEditor() },
                                    onToggleGridLines = { viewModel.toggleGridLines() },
                                    onToggleToolbar = { viewModel.toggleFormattingToolbar() },
                                    onShowAllOutput = { viewModel.showAllHiddenInOutput() },
                                    onSwitchWindow = { viewModel.setWorkspaceWindow(it) },
                                    onSwitchDataTab = { viewModel.setDataEditorTab(it) },
                                    onRunSyntax = {
                                        viewModel.setWorkspaceWindow(WorkspaceWindow.SYNTAX_EDITOR)
                                        viewModel.runSyntax()
                                    }
                                )

                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    when (state.activeWindow) {
                                        WorkspaceWindow.DATA_EDITOR -> {
                                            val dataState by viewModel.dataEditorState.collectAsStateWithLifecycle()
                                            DataEditorScreen(
                                                state = dataState,
                                                onSwitchTab = { viewModel.setDataEditorTab(it) },
                                                onSelectCell = { r, c -> viewModel.selectCell(r, c) },
                                                onUpdateCell = { r, varName, v -> viewModel.updateDataCell(r, varName, v) },
                                                onAddCase = { viewModel.addNewCase() },
                                                onAddVariable = { vDef -> viewModel.addOrUpdateVariable(null, vDef) },
                                                onUpdateVariable = { idx, tr -> viewModel.updateVariablePartial(idx, tr) },
                                                onOpenDialog = { viewModel.openDialog(it) }
                                            )
                                        }
                                        WorkspaceWindow.OUTPUT_VIEWER -> {
                                            val outputState by viewModel.outputViewerState.collectAsStateWithLifecycle()
                                            OutputViewerScreen(
                                                state = outputState,
                                                onToggleSectionExpanded = { viewModel.toggleSectionExpanded(it) },
                                                onSetAllSectionsExpanded = { viewModel.setAllSectionsExpanded(it) },
                                                onToggleSectionVisible = { viewModel.toggleSectionVisible(it) },
                                                onToggleNodeVisible = { sId, nId -> viewModel.toggleNodeVisible(sId, nId) },
                                                onMoveSection = { sId, delta -> viewModel.moveSection(sId, delta) },
                                                onDeleteSection = { sId -> viewModel.deleteOutputSection(sId) },
                                                onEnsureSectionVisible = { sId -> viewModel.ensureSectionVisible(sId) },
                                                onEnsureNodeVisible = { sId, nId -> viewModel.ensureNodeVisible(sId, nId) },
                                                onToggleSectionSelected = { viewModel.toggleSectionSelected(it) },
                                                onUpdatePivotNode = { sId, nId, tr -> viewModel.updatePivotTableNode(sId, nId, tr) },
                                                onShowAllHidden = { viewModel.showAllHiddenInOutput() },
                                                onClearOutput = { viewModel.clearOutput() },
                                                onCopyOutput = { viewModel.copyOutputToClipboard(context) },
                                                onOpenDialog = { viewModel.openDialog(it) }
                                            )
                                        }
                                        WorkspaceWindow.SYNTAX_EDITOR -> {
                                            val syntaxState by viewModel.syntaxEditorState.collectAsStateWithLifecycle()
                                            SyntaxEditorScreen(
                                                state = syntaxState,
                                                onUpdateSyntax = { viewModel.updateSyntaxText(it) },
                                                onToggleBreakpoint = { viewModel.toggleBreakpoint(it) },
                                                onRunAll = { viewModel.runSyntax() },
                                                onRunSelection = { sel -> viewModel.runSyntax(sel) },
                                                onContinue = { viewModel.continueSyntaxExecution() },
                                                onShowSyntaxHelp = { viewModel.openDialog(ActiveDialog.CaseStudiesHelp) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BusyProgressHost(
                        busyStateFlow = viewModel.busyState,
                        isPersian = isPersian,
                        cancelLabel = strings.cancel,
                        onCancel = { viewModel.cancelActiveWork() }
                    )
                }

            // Active SPSS Dialog Dispatcher
            when (val dlg = state.activeDialog) {
                ActiveDialog.None -> Unit
                ActiveDialog.SampleFiles -> SampleFilesDialog(
                    savedSummaries = state.savedDatasetSummaries,
                    activeDatasetId = state.dataset.id,
                    onDismiss = { viewModel.closeDialog() },
                    onOpenSample = { viewModel.loadSampleDataset(it) },
                    onOpenSavedId = { viewModel.openSavedDatasetById(it) }
                )
                ActiveDialog.RecentFiles -> RecentFilesDialog(
                    recentFiles = state.recentFiles,
                    onDismiss = { viewModel.closeDialog() },
                    onOpenRecent = { entry -> viewModel.openRecentFile(entry) },
                    onClearRecent = { viewModel.clearRecentFiles() },
                    onBrowseDevice = {
                        viewModel.closeDialog()
                        openTextLauncher.launch(spreadsheetAndTextMimes)
                    }
                )
                ActiveDialog.SaveDataAs -> SaveDataAsDialog(
                    currentDataset = state.dataset,
                    initialFormat = state.activeSaveFormat ?: DatasetSaveFormat.SPSS_SAV,
                    onDismiss = { viewModel.closeDialog() },
                    onSaveToDevice = { baseName, fmt ->
                        pendingSaveBaseName = baseName
                        pendingSaveFormat = fmt
                        createSaveDatasetLauncher.launch("$baseName.${fmt.extension}")
                    },
                    onSaveToWorkspace = { baseName ->
                        viewModel.saveDatasetAsToWorkspace(baseName)
                    }
                )
                is ActiveDialog.TextImportWizard -> TextImportWizardDialog(
                    initialText = dlg.initialText,
                    initialFileName = dlg.fileName,
                    rawBytes = dlg.rawBytes,
                    sourceUriString = dlg.sourceUriString,
                    repository = viewModel.repository,
                    onPickFile = {
                        openTextLauncher.launch(spreadsheetAndTextMimes)
                    },
                    onDismiss = { viewModel.closeDialog() },
                    onFinish = { cfg, enc -> viewModel.importDelimitedText(cfg, enc, dlg.sourceUriString) }
                )
                is ActiveDialog.ExcelImportWizard -> ExcelImportWizardDialog(
                    workbook = dlg.workbook,
                    onPickFile = { openTextLauncher.launch(spreadsheetAndTextMimes) },
                    onDismiss = { viewModel.closeDialog() },
                    onFinish = { preview, fallbackSheet, hasHeader, normDigits ->
                        viewModel.importExcelSheet(
                            workbookFileName = dlg.workbook.fileName,
                            sheetPreview = preview,
                            fallbackSheet = fallbackSheet,
                            hasHeaderRow = hasHeader,
                            normalizeDigits = normDigits,
                            sourceUriString = dlg.sourceUriString
                        )
                    }
                )
                ActiveDialog.LegalAgreementReview -> Dialog(
                    onDismissRequest = { viewModel.closeDialog() },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    LegalAgreementScreen(
                        currentLanguage = state.options.language,
                        isReadOnlyReview = true,
                        onSwitchLanguage = { viewModel.setLanguage(it) },
                        onAccept = { viewModel.closeDialog() },
                        onDecline = { viewModel.closeDialog() }
                    )
                }
                ActiveDialog.DatabaseWizard -> DatabaseWizardDialog(
                    repository = viewModel.repository,
                    externalDbUri = externalDbUri,
                    onPickDbFile = { openDbLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                    onDismiss = { viewModel.closeDialog() },
                    onFinish = { ds -> viewModel.switchDataset(ds, "Imported ${ds.cases.size} rows from database") }
                )
                ActiveDialog.Frequencies -> FrequenciesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, disp, stats, chart -> viewModel.runFrequencies(vars, disp, stats, chart) },
                    onPaste = { vars, disp, stats, chart ->
                        viewModel.pasteSyntax(viewModel.buildFrequenciesSyntax(vars, disp, stats, chart))
                    }
                )
                ActiveDialog.Descriptives -> DescriptivesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, cfg -> viewModel.runDescriptivesAdvanced(vars, cfg) },
                    onPaste = { vars, cfg ->
                        val statsTokens = buildList {
                            if (cfg.mean) add("MEAN")
                            if (cfg.stdDev) add("STDDEV")
                            if (cfg.minimum) add("MIN")
                            if (cfg.maximum) add("MAX")
                            if (cfg.variance) add("VARIANCE")
                            if (cfg.range) add("RANGE")
                            if (cfg.sum) add("SUM")
                            if (cfg.seMean) add("SEMEAN")
                            if (cfg.skewness) add("SKEWNESS")
                            if (cfg.kurtosis) add("KURTOSIS")
                        }.ifEmpty { listOf("MEAN", "STDDEV") }
                        val saveLine = if (cfg.saveZScores) "\n  /SAVE" else ""
                        viewModel.pasteSyntax("DESCRIPTIVES VARIABLES=${vars.joinToString(" ")}$saveLine\n  /STATISTICS=${statsTokens.joinToString(" ")}.")
                    }
                )
                ActiveDialog.Crosstabs -> CrosstabsDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { r, c, l, cells -> viewModel.runCrosstabs(r, c, l, cells) },
                    onPaste = { r, c, l, cells ->
                        viewModel.pasteSyntax(viewModel.buildCrosstabsSyntax(r, c, l, cells))
                    }
                )
                ActiveDialog.ChartBuilder -> ChartBuilderDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onCreateChart = { type, x, y, cl, stat, err, title, sub, foot, norm ->
                        viewModel.runChartBuilder(type, x, y, cl, stat, err, title, sub, foot, norm)
                    },
                    onPasteSyntax = { type, x, y, cl, title ->
                        viewModel.pasteSyntax(viewModel.buildChartSyntax(type, x, y, cl, title))
                    }
                )
                is ActiveDialog.LegacyChart -> ChartBuilderDialog(
                    dataset = state.dataset,
                    options = state.options,
                    initialChartType = dlg.initialType,
                    onDismiss = { viewModel.closeDialog() },
                    onCreateChart = { type, x, y, cl, stat, err, title, sub, foot, norm ->
                        viewModel.runChartBuilder(type, x, y, cl, stat, err, title, sub, foot, norm)
                    },
                    onPasteSyntax = { type, x, y, cl, title ->
                        viewModel.pasteSyntax(viewModel.buildChartSyntax(type, x, y, cl, title))
                    }
                )
                ActiveDialog.SortCases -> SortCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onApply = { criteria -> viewModel.applySortCases(criteria) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.SplitFile -> SplitFileDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onApply = { cfg -> viewModel.applySplitFile(cfg) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.SelectCases -> SelectCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onApply = { cfg -> viewModel.applySelectCases(cfg) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.WeightCases -> WeightCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { wVar -> viewModel.applyWeightCases(wVar) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.DefineDates -> DefineDatesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onGenerateDateVar = { def, vals -> viewModel.applyDefineDates(def, vals) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.ComputeVariable -> ComputeVariableDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onCompute = { target, lbl, type, expr, ifCond ->
                        viewModel.applyComputeVariable(target, lbl, type, expr, ifCond)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                is ActiveDialog.RecodeVariables -> RecodeVariablesDialog(
                    dataset = state.dataset,
                    intoDifferent = dlg.intoDifferent,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { src, tgt, lbls, rules, copyUnmatched, convStr ->
                        viewModel.applyRecodeVariables(src, tgt, lbls, dlg.intoDifferent, rules, copyUnmatched, convStr)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.VisualBinning -> VisualBinningDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onApplyBinning = { src, newName, newLbl, cuts, upper, lbls ->
                        viewModel.applyVisualBinning(src, newName, newLbl, cuts, upper, lbls)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CreateDummyVariables -> CreateDummyVariablesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, root, refMode, refVal ->
                        viewModel.runCreateDummyVariables(vars, root, refMode, refVal)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.DateTimeWizard -> DateTimeWizardDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onComputeBetween = { d1, d2, unit, tr, res, lbl ->
                        viewModel.applyDateBetween(d1, d2, unit, tr, res, lbl)
                    },
                    onAddDuration = { dv, durV, durC, unit, sub, res, lbl ->
                        viewModel.applyDateAddDuration(dv, durV, durC, unit, sub, res, lbl)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.AggregateData -> AggregateDataDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { brk, sum, fns, rep -> viewModel.runAggregateData(brk, sum, fns, rep) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.RestructureData -> RestructureDataDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { mode, idV, wideV, idxN, valN -> viewModel.runRestructureData(mode, idV, wideV, idxN, valN) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.ValidateData -> ValidateDataDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, idV, zCut -> viewModel.runValidateData(vars, idV, zCut) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CountValuesWithinCases -> CountValuesWithinCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tgt, lbl, src, spec -> viewModel.runCountValuesWithinCases(tgt, lbl, src, spec) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.AutoRecode -> AutoRecodeDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { src, tgt, asc, blk -> viewModel.runAutoRecode(src, tgt, asc, blk) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.RankCases -> RankCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, byV, asc, tie, types -> viewModel.runRankCases(vars, byV, asc, tie, types) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.RngSettings -> RngSettingsDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onApplySeedOnly = { fixed, seed -> viewModel.applyRngSettings(fixed, seed) },
                    onGenerateVariable = { name, lbl, dist, p1, p2, fixed, seed ->
                        viewModel.runRngGenerateVariable(name, lbl, dist, p1, p2, fixed, seed)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.RatioStats -> RatioStatsDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { numV, denV, grpV, ci -> viewModel.runRatioStats(numV, denV, grpV, ci) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CorrelateDistances -> DistancesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, tgt, meas, z -> viewModel.runDistances(vars, tgt, meas, z) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CaseSummaries -> CaseSummariesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runCaseSummaries(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.MdsAlscal -> MdsAlscalDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runMdsAlscal(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.Hiloglinear -> HiloglinearDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runHiloglinear(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                is ActiveDialog.GeneralLoglinear -> GeneralLoglinearDialog(
                    dataset = state.dataset,
                    options = state.options,
                    isLogitMode = dlg.isLogitMode,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runGeneralLoglinear(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CurveEstimation -> CurveEstimationDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runCurveEstimation(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.HierarchicalCluster -> HierarchicalClusterDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runHierarchicalCluster(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.LifeTables -> LifeTablesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tv, sv, ev, fv, w -> viewModel.runLifeTables(tv, sv, ev, fv, w) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CoxRegression -> CoxRegressionDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tv, sv, ev, covs, ci -> viewModel.runCoxRegression(tv, sv, ev, covs, ci) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.Autocorrelations -> AutocorrelationsDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, lag, diff -> viewModel.runAutocorrelations(vars, lag, diff) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.RocCurve -> RocCurveDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tests, stV, posV, lgPos, ci, diag, crd -> viewModel.runRocCurve(tests, stV, posV, lgPos, ci, diag, crd) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                is ActiveDialog.Options -> OptionsDialog(
                    initialTab = dlg.initialTab,
                    currentOptions = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onSave = { viewModel.updateOptions(it) },
                    onOpenLegalReview = { viewModel.openDialog(ActiveDialog.LegalAgreementReview) }
                )
                ActiveDialog.ExportOutput -> ExportOutputDialog(
                    hasOutput = state.outputSections.isNotEmpty(),
                    onDismiss = { viewModel.closeDialog() },
                    onSaveToDevice = { fmt, scope, exportOpts ->
                        pendingExportFormat = fmt
                        pendingExportScope = scope
                        pendingExportOptions = exportOpts
                        createExportDocLauncher.launch("StatLab_Output.${fmt.extension}")
                    },
                    onShareReport = { fmt, scope, exportOpts ->
                        viewModel.shareExportedOutput(context, fmt, scope, exportOpts)
                    }
                )
                ActiveDialog.DatasetPathInfo -> DatasetPathInfoDialog(
                    fileName = state.dataset.fileName,
                    locationPath = state.activeSaveUri ?: state.recentFiles.firstOrNull { it.displayName == state.dataset.fileName }?.uriString,
                    caseCount = state.dataset.cases.size,
                    varCount = state.dataset.variables.size,
                    onDismiss = { viewModel.closeDialog() },
                    onSaveAs = { viewModel.openDialog(ActiveDialog.SaveDataAs) }
                )
                is ActiveDialog.VariableInfo -> VariableInfoDialog(
                    dataset = state.dataset,
                    initialVarName = dlg.variableName,
                    onDismiss = { viewModel.closeDialog() }
                )
                ActiveDialog.CaseStudiesHelp -> CaseStudiesHelpDialog(
                    onDismiss = { viewModel.closeDialog() },
                    onLaunchDialog = { target -> viewModel.openDialog(target) }
                )
                ActiveDialog.GlossaryHelp -> GlossaryHelpDialog(
                    onDismiss = { viewModel.closeDialog() }
                )
                is ActiveDialog.VariableTypeEditor -> {
                    val v = state.dataset.variables.getOrNull(dlg.varIndex)
                    if (v != null) {
                        VariableTypeDialog(
                            variable = v,
                            onDismiss = { viewModel.closeDialog() },
                            onApply = { updated ->
                                viewModel.addOrUpdateVariable(dlg.varIndex, updated)
                                viewModel.closeDialog()
                            }
                        )
                    } else {
                        viewModel.closeDialog()
                    }
                }
                is ActiveDialog.ValueLabelsEditor -> {
                    val v = state.dataset.variables.getOrNull(dlg.varIndex)
                    if (v != null) {
                        ValueLabelsDialog(
                            variable = v,
                            onDismiss = { viewModel.closeDialog() },
                            onApply = { map ->
                                viewModel.updateVariablePartial(dlg.varIndex) { it.copy(valueLabels = map) }
                                viewModel.closeDialog()
                            }
                        )
                    } else {
                        viewModel.closeDialog()
                    }
                }
                is ActiveDialog.MissingValuesEditor -> {
                    val v = state.dataset.variables.getOrNull(dlg.varIndex)
                    if (v != null) {
                        MissingValuesDialog(
                            variable = v,
                            onDismiss = { viewModel.closeDialog() },
                            onApply = { spec ->
                                viewModel.updateVariablePartial(dlg.varIndex) { it.copy(missing = spec) }
                                viewModel.closeDialog()
                            }
                        )
                    } else {
                        viewModel.closeDialog()
                    }
                }
                is ActiveDialog.PivotEditor -> {
                    val pivot = state.outputSections
                        .firstOrNull { it.id == dlg.sectionId }
                        ?.nodes
                        ?.filterIsInstance<OutputNode.PivotTableNode>()
                        ?.firstOrNull { it.id == dlg.nodeId }
                    if (pivot != null) {
                        PivotingTraysDialog(
                            node = pivot,
                            onDismiss = { viewModel.closeDialog() },
                            onApply = { rows, cols, layers ->
                                viewModel.updatePivotTableNode(dlg.sectionId, dlg.nodeId) { cur ->
                                    cur.copy(
                                        rowDimensions = rows,
                                        colDimensions = cols,
                                        layerDimensions = layers
                                    )
                                }
                                viewModel.closeDialog()
                            }
                        )
                    } else {
                        viewModel.closeDialog()
                    }
                }
                is ActiveDialog.TableLooksEditor -> {
                    val pivot = state.outputSections
                        .firstOrNull { it.id == dlg.sectionId }
                        ?.nodes
                        ?.filterIsInstance<OutputNode.PivotTableNode>()
                        ?.firstOrNull { it.id == dlg.nodeId }
                    if (pivot != null) {
                        TableLooksAndEditDialog(
                            node = pivot,
                            onDismiss = { viewModel.closeDialog() },
                            onApply = { updatedNode ->
                                viewModel.updatePivotTableNode(dlg.sectionId, dlg.nodeId) { updatedNode }
                                viewModel.closeDialog()
                            }
                        )
                    } else {
                        viewModel.closeDialog()
                    }
                }
                is ActiveDialog.WhatsThisPopup -> WhatsThisDialog(
                    term = dlg.term,
                    definition = dlg.definition,
                    onDismiss = { viewModel.closeDialog() }
                )
                ActiveDialog.Explore -> ExploreDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runExplore(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.ProbabilityPlots -> ProbabilityPlotsDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, qq -> viewModel.runProbabilityPlots(vars, qq) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.OneSampleT -> OneSampleTDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, tv, ci, es, lw -> viewModel.runOneSampleTTest(vars, tv, ci, es, lw) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.IndependentT -> IndependentTDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, gv, g1, g2, cut, ci, es, lw ->
                        viewModel.runIndependentSamplesTTest(vars, gv, g1, g2, cut, ci, es, lw)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.PairedT -> PairedTDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { pairs, ci, es, lw, std ->
                        viewModel.runPairedSamplesTTest(pairs, ci, es, lw, std)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.OneWayAnova -> OneWayAnovaDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { deps, fac, desc, hom, welch, ph, ci, bf, mp, con, es, lw ->
                        viewModel.runOneWayAnova(deps, fac, desc, hom, welch, ph, ci, bf, mp, con, es, lw)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CompareMeansSubgroups -> MeansSubgroupsDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runCompareMeansSubgroups(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.GlmUnivariate -> GlmUnivariateDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { dv, fFac, covs, alp, desc, hom, eta, pwr, par, em, ph, plt ->
                        viewModel.runGlmUnivariate(dv, fFac, covs, alp, desc, hom, eta, pwr, par, em, ph, plt)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.GlmMultivariate -> GlmMultivariateDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runGlmMultivariate(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.GlmRepeated -> RepeatedMeasuresDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runRepeatedMeasuresAnova(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.BivariateCorr -> BivariateCorrDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runBivariateCorrelation(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.PartialCorr -> PartialCorrDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, ctrls, twoTail, alp, desc, zero ->
                        viewModel.runPartialCorrelation(vars, ctrls, twoTail, alp, desc, zero)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.LinearRegression -> LinearRegressionDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runLinearRegression(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.BinaryLogistic -> BinaryLogisticDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runBinaryLogistic(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.DiscriminantAnalysis -> DiscriminantAnalysisDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runDiscriminantAnalysis(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.MediationSobel -> MediationSobelDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { x, m, y, ci -> viewModel.runMediationSobel(x, m, y, ci) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NonlinearRegression -> NonlinearRegressionDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { dv, iv, pre, initP, ci -> viewModel.runNonlinearRegression(dv, iv, pre, initP, ci) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.KMeansCluster -> KMeansClusterDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, k, iter, anova, mem, save -> viewModel.runKMeansCluster(vars, k, iter, anova, mem, save) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.TwoStepCluster -> TwoStepClusterDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { cont, cat, dist, crit, auto, maxC, fixC, save -> viewModel.runTwoStepCluster(cont, cat, dist, crit, auto, maxC, fixC, save) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.FactorAnalysis -> FactorAnalysisDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runFactorAnalysis(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.ReliabilityAnalysis -> ReliabilityDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { config -> viewModel.runReliabilityAnalysis(config) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpChiSquare -> NonparamChiSquareDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, expMap, alp -> viewModel.runNpChiSquare(vars, expMap, alp) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpBinomial -> NonparamBinomialDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, cut, prop, alp -> viewModel.runNpBinomial(vars, cut, prop, alp) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpRuns -> NonparamRunsDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, mode, cut, alp -> viewModel.runNpRuns(vars, mode, cut, alp) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpKs -> NonparamKsDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, dist, alp -> viewModel.runNpKs(vars, dist, alp) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.Np2Indep -> Nonparam2IndepDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tv, gv, g1, g2, mw, ks, ww, alp, q, es ->
                        viewModel.runNp2Indep(tv, gv, g1, g2, mw, ks, ww, alp, q, es)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpKIndep -> NonparamKIndepDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tv, gv, minG, maxG, kw, med, alp, q, es, ph ->
                        viewModel.runNpKIndep(tv, gv, minG, maxG, kw, med, alp, q, es, ph)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.Np2Rel -> Nonparam2RelDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { pairs, wil, sig, mc, alp, es ->
                        viewModel.runNp2Rel(pairs, wil, sig, mc, alp, es)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.NpKRel -> NonparamKRelDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, fr, kw, cq, alp, ph ->
                        viewModel.runNpKRel(vars, fr, kw, cq, alp, ph)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.MultipleResponse -> MultipleResponseDialog(
                    dataset = state.dataset,
                    crosstabsMode = false,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { setN, vars, dich, cnt, minC, maxC -> viewModel.runMultipleResponse(setN, vars, dich, cnt, minC, maxC) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.MultipleResponseCrosstabs -> MultipleResponseDialog(
                    dataset = state.dataset,
                    crosstabsMode = true,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { setN, vars, dich, cnt, minC, maxC -> viewModel.runMultipleResponse(setN, vars, dich, cnt, minC, maxC) },
                    onRunCrosstabs = { setN, vars, dich, cnt, minC, maxC, grp ->
                        viewModel.runMultipleResponseCrosstabs(setN, vars, dich, cnt, minC, maxC, grp)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.KaplanMeier -> KaplanMeierDialog(
                    dataset = state.dataset,
                    options = state.options,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { tv, sv, ev, fac, ci, lr, br, tw ->
                        viewModel.runKaplanMeier(tv, sv, ev, fac, ci, lr, br, tw)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.ReplaceMissing -> ReplaceMissingValuesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, meth, span, crt, customPref ->
                        viewModel.runReplaceMissing(vars, meth, span, crt, customPref)
                    },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.DuplicateCases -> DuplicateCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { mv, ind, seq, last -> viewModel.runDuplicateCases(mv, ind, seq, last) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.UnusualCases -> UnusualCasesDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, peers -> viewModel.runUnusualCases(vars, peers) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.SortVariables -> SortVariablesDialog(
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { crit, asc -> viewModel.applySortVariables(crit, asc) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.Transpose -> TransposeDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { vars, nv -> viewModel.applyTranspose(vars, nv) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.CopyDataset -> CopyDatasetDialog(
                    currentName = state.dataset.name,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { name -> viewModel.applyCopyDataset(name) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.MergeFiles -> MergeFilesDialog(
                    activeDataset = state.dataset,
                    otherSummaries = state.savedDatasetSummaries.filterNot { it.id == state.dataset.id },
                    onLoadDataset = { viewModel.loadDatasetForMerge(it) },
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { other, addC, keyV -> viewModel.applyMergeFiles(other, addC, keyV) },
                    onPasteSyntax = { viewModel.pasteSyntax(it) }
                )
                ActiveDialog.SampleSizeCalc -> SampleSizeCalculatorDialog(
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { pop, conf, mar, prop -> viewModel.runSampleSizeCalculator(pop, conf, mar, prop) },
                    onRunPower = { tt, es, alp, pwr, twoT, k, m ->
                        viewModel.runPowerAnalysis(tt, es, alp, pwr, twoT, k, m)
                    }
                )
                ActiveDialog.FindReplace -> FindReplaceDialog(
                    dataset = state.dataset,
                    onDismiss = { viewModel.closeDialog() },
                    onRun = { f, r, mc, wc, tv -> viewModel.runFindReplace(f, r, mc, wc, tv) }
                )
                ActiveDialog.GoToCaseVar -> GoToCaseVarDialog(
                    dataset = state.dataset,
                    currentRow = state.selectedRow,
                    currentCol = state.selectedCol,
                    onDismiss = { viewModel.closeDialog() },
                    onGoTo = { r, c -> viewModel.goToCaseVar(r, c) }
                )
                ActiveDialog.MemoryManager -> MemoryManagerDialog(
                    datasetCount = state.allDatasets.size,
                    outputCount = state.outputSections.size,
                    onDismiss = { viewModel.closeDialog() },
                    onFreeResources = { viewModel.releaseUnusedResources() }
                )
                ActiveDialog.AboutSoftware -> AboutSoftwareDialog(
                    onDismiss = { viewModel.closeDialog() },
                    onOpenLegalAgreement = { viewModel.openDialog(ActiveDialog.LegalAgreementReview) }
                )
                is ActiveDialog.LargeFileWarning -> AlertDialog(
                    onDismissRequest = { viewModel.dismissLargeFileWarning() },
                    modifier = Modifier.testTag("large_file_warning_dialog"),
                    title = {
                        Text(
                            text = strings.largeFileWarningTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = strings.largeFileWarningBody,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = dlg.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    val sizeMb = dlg.fileSizeBytes / (1024.0 * 1024.0)
                                    val estMb = dlg.estimatedNeedBytes / (1024.0 * 1024.0)
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "File: %.1f MB  •  Est. RAM: %.1f MB",
                                            sizeMb,
                                            estMb
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.confirmProceedLargeImport(dlg) },
                            modifier = Modifier.testTag("large_file_proceed_btn")
                        ) {
                            Text(strings.largeFileProceed)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { viewModel.dismissLargeFileWarning() },
                            modifier = Modifier.testTag("large_file_cancel_btn")
                        ) {
                            Text(strings.cancel)
                        }
                    }
                )
            }

            if (state.showStartupRecentPrompt && state.recentFiles.isNotEmpty()) {
                val latestFile = state.recentFiles.first()
                AlertDialog(
                    onDismissRequest = { viewModel.declineReopenLastFile() },
                    modifier = Modifier.testTag("startup_reopen_dialog"),
                    title = {
                        Text(
                            text = strings.startupRecentTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column {
                            Text(
                                text = strings.startupRecentPrompt,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = latestFile.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (latestFile.caseCount > 0 || latestFile.varCount > 0) {
                                        Text(
                                            text = if (isPersian) {
                                                "${latestFile.caseCount} ردیف • ${latestFile.varCount} متغیر"
                                            } else {
                                                "${latestFile.caseCount} cases • ${latestFile.varCount} variables"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.confirmReopenLastFile() },
                            modifier = Modifier.testTag("startup_reopen_confirm")
                        ) {
                            Text(strings.startupRecentConfirm)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { viewModel.declineReopenLastFile() },
                            modifier = Modifier.testTag("startup_reopen_decline")
                        ) {
                            Text(strings.startupRecentDecline)
                        }
                    }
                )
            }
            }
        }
    }
}

private data class WorkspaceNavItem(
    val label: String,
    val selected: Boolean,
    val tag: String,
    val onClick: () -> Unit,
    val icon: @Composable () -> Unit
)

@Composable
private fun WorkspaceNavItems(
    activeWindow: WorkspaceWindow,
    outputCount: Int,
    onSelect: (WorkspaceWindow) -> Unit
): List<WorkspaceNavItem> {
    val s = LocalAppStrings.current
    return listOf(
        WorkspaceNavItem(
            label = s.navData,
            selected = activeWindow == WorkspaceWindow.DATA_EDITOR,
            tag = "nav_data_editor",
            onClick = { onSelect(WorkspaceWindow.DATA_EDITOR) },
            icon = { Icon(Icons.Default.TableView, contentDescription = s.navData, modifier = Modifier.size(20.dp)) }
        ),
        WorkspaceNavItem(
            label = s.navOutput,
            selected = activeWindow == WorkspaceWindow.OUTPUT_VIEWER,
            tag = "nav_output_viewer",
            onClick = { onSelect(WorkspaceWindow.OUTPUT_VIEWER) },
            icon = {
                BadgedBox(
                    badge = {
                        if (outputCount > 0) {
                            Badge { Text("$outputCount") }
                        }
                    }
                ) {
                    Icon(Icons.Default.BarChart, contentDescription = s.navOutput, modifier = Modifier.size(20.dp))
                }
            }
        ),
        WorkspaceNavItem(
            label = s.navSyntax,
            selected = activeWindow == WorkspaceWindow.SYNTAX_EDITOR,
            tag = "nav_syntax_editor",
            onClick = { onSelect(WorkspaceWindow.SYNTAX_EDITOR) },
            icon = { Icon(Icons.Default.Code, contentDescription = s.navSyntax, modifier = Modifier.size(20.dp)) }
        )
    )
}

@Composable
fun BusyProgressHost(
    busyStateFlow: StateFlow<BusyUiState>,
    isPersian: Boolean,
    cancelLabel: String,
    onCancel: () -> Unit
) {
    val busy by busyStateFlow.collectAsStateWithLifecycle()
    var showVisualCard by remember { mutableStateOf(false) }
    var shownAtMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableLongStateOf(0L) }

    LaunchedEffect(busy.isBusy) {
        if (busy.isBusy) {
            if (!showVisualCard) {
                delay(350L)
                showVisualCard = true
                shownAtMs = System.currentTimeMillis()
            }
        } else if (showVisualCard) {
            val elapsed = System.currentTimeMillis() - shownAtMs
            val remaining = (600L - elapsed).coerceAtLeast(0L)
            if (remaining > 0L) delay(remaining)
            showVisualCard = false
        }
    }

    LaunchedEffect(busy.isBusy, busy.startedAtMs) {
        if (!busy.isBusy) {
            elapsedSec = 0L
            return@LaunchedEffect
        }
        val base = if (busy.startedAtMs > 0L) busy.startedAtMs else System.currentTimeMillis()
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - base) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    if (busy.isBusy) {
        BackHandler(enabled = true) {
            if (busy.cancellable) onCancel()
        }
    }

    if (!busy.isBusy && !showVisualCard) return

    val statusDesc = busy.busyMessage.ifBlank {
        if (isPersian) "در حال پردازش..." else "Processing..."
    }
    val crimson = Color(0xFFC62828)
    val crimsonTrack = Color(0xFFFEE2E2)
    val jigarCrimson = Color(0xFF8B1E24)

    // Touch blocking is active immediately from t=0ms while busy.isBusy is true;
    // visible scrim & card appear only after 350ms to prevent flicker on fast tasks.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (busy.isBusy) {
                    Modifier
                        .semantics { contentDescription = statusDesc }
                        .testTag("busy_touch_blocker")
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    ev.changes.forEach { it.consume() }
                                }
                            }
                        }
                } else {
                    Modifier
                }
            )
            .then(
                if (showVisualCard) {
                    Modifier.background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (showVisualCard) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .testTag("busy_progress_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val p = busy.progress
                        if (p != null) {
                            val clamped = p.coerceIn(0f, 1f)
                            val remainingFrac = (1f - clamped).coerceIn(0f, 1f)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(54.dp)
                                    .testTag("busy_depleting_circle")
                            ) {
                                CircularProgressIndicator(
                                    progress = { remainingFrac },
                                    modifier = Modifier.size(54.dp),
                                    color = crimson,
                                    trackColor = crimsonTrack,
                                    strokeWidth = 5.dp
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.HourglassBottom,
                                        contentDescription = null,
                                        tint = crimson,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "${(remainingFrac * 100f).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = crimson
                                    )
                                }
                            }
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(48.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(44.dp),
                                    color = jigarCrimson,
                                    trackColor = crimsonTrack,
                                    strokeWidth = 4.dp
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = statusDesc,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (p == null) {
                                val startRef = if (busy.startedAtMs > 0L) busy.startedAtMs else System.currentTimeMillis()
                                val startClock = remember(startRef) {
                                    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(startRef))
                                }
                                val mins = elapsedSec / 60L
                                val secs = elapsedSec % 60L
                                val hrs = mins / 60L
                                val durFormatted = if (hrs > 0L) {
                                    String.format(Locale.US, "%02d:%02d:%02d", hrs, mins % 60L, secs)
                                } else {
                                    String.format(Locale.US, "%02d:%02d", mins, secs)
                                }
                                val timerMsg = if (isPersian) {
                                    "شروع: $startClock  •  $durFormatted از شروع محاسبات گذشته است"
                                } else {
                                    "Started: $startClock  •  $durFormatted elapsed since start"
                                }
                                Text(
                                    text = timerMsg,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = jigarCrimson,
                                    modifier = Modifier.testTag("busy_elapsed_timer")
                                )
                            }
                        }
                    }

                    if (busy.cancellable) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.testTag("cancel_busy_work")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = cancelLabel,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(cancelLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBarHost(stateFlow: StateFlow<StatusBarUiState>) {
    val st by stateFlow.collectAsStateWithLifecycle()
    SpssStatusBar(
        statusMessage = st.statusMessage,
        selectedCases = st.selectedCases,
        totalCases = st.totalCases,
        splitActive = st.splitActive
    )
}

@Composable
private fun SpssStatusBar(
    statusMessage: String,
    selectedCases: Int,
    totalCases: Int,
    splitActive: Boolean
) {
    val s = LocalAppStrings.current
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = buildString {
                    if (splitActive) append("${s.splitOnChip}  •  ")
                    if (selectedCases < totalCases) append("${s.filterOnChip} ($selectedCases/$totalCases)")
                    else append(if (s.isPersian) "تعداد: $totalCases" else "Cases: $totalCases")
                },
                fontFamily = if (s.isPersian) MaterialTheme.typography.labelSmall.fontFamily else JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun resolveFileName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
