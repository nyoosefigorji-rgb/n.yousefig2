package com.example.viewmodel

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DatasetRepository
import com.example.data.ExcelReader
import com.example.data.ExcelSheet
import com.example.data.ExcelSheetPreview
import com.example.data.ExcelWorkbook
import com.example.data.SampleCatalogEntry
import com.example.data.SampleDatasets
import com.example.data.SavFileCodec
import com.example.data.SavedDatasetSummary
import com.example.data.TextEncodingOption
import com.example.data.TextImportConfig
import com.example.engine.AggregateFunc
import com.example.engine.CaseSummaryAndMdsEngine
import com.example.engine.CaseSummaryStat
import com.example.engine.ClusterAndGlmEngine
import com.example.engine.CorrCoefficient
import com.example.engine.CrosstabsCellsConfig
import com.example.engine.CurveModelType
import com.example.engine.DataManagementEngine
import com.example.engine.DescriptivesConfig
import com.example.engine.DistanceMeasure
import com.example.engine.DistanceTarget
import com.example.engine.ExtendedDataTransformEngine
import com.example.engine.ExtendedProceduresEngine
import com.example.engine.FactorRotation
import com.example.engine.FrequenciesChartConfig
import com.example.engine.FrequenciesStatsConfig
import com.example.engine.HierarchicalDistance
import com.example.engine.HierarchicalLinkage
import com.example.engine.HierarchicalTransform
import com.example.engine.InferentialAndScaleEngine
import com.example.engine.LinearRegressionSaveConfig
import com.example.engine.LogLinearEngine
import com.example.engine.LogisticMethod
import com.example.engine.MdsDistanceMode
import com.example.engine.MemoryResourceGuard
import com.example.engine.MissingReplaceMethod
import com.example.engine.MultivariateAndRegressionEngine
import com.example.engine.NonlinearPreset
import com.example.engine.NonparametricAndSurvivalEngine
import com.example.engine.PairedEffectSizeStandardizer
import com.example.engine.PivotTableBuilder
import com.example.engine.PostHocMethod
import com.example.engine.PowerTestType
import com.example.engine.PsychStatsAdvancedEngine
import com.example.engine.RandomDistributionType
import com.example.engine.RankFunctionType
import com.example.engine.RankTieMode
import com.example.engine.RecodeRule
import com.example.engine.RegressionMethod
import com.example.engine.ReliabilityModel
import com.example.engine.RestructureMode
import com.example.engine.SpssRandomState
import com.example.engine.StatisticsEngine
import com.example.engine.SyntaxCommandBlock
import com.example.engine.SyntaxEngine
import com.example.engine.TwoStepCriterion
import com.example.engine.TwoStepDistance
import com.example.engine.VariableSortCriterion
import com.example.ui.dialogs.BinaryLogisticUiConfig
import com.example.ui.dialogs.BivariateCorrUiConfig
import com.example.ui.dialogs.CaseSummariesUiConfig
import com.example.ui.dialogs.CurveEstimationUiConfig
import com.example.ui.dialogs.DiscriminantAnalysisUiConfig
import com.example.ui.dialogs.ExploreUiConfig
import com.example.ui.dialogs.FactorAnalysisUiConfig
import com.example.ui.dialogs.GeneralLoglinearUiConfig
import com.example.ui.dialogs.GlmMultivariateUiConfig
import com.example.ui.dialogs.HierarchicalClusterUiConfig
import com.example.ui.dialogs.HiloglinearUiConfig
import com.example.ui.dialogs.LinearRegressionUiConfig
import com.example.ui.dialogs.MdsAlscalUiConfig
import com.example.ui.dialogs.MeansSubgroupsUiConfig
import com.example.ui.dialogs.ReliabilityUiConfig
import com.example.ui.dialogs.RepeatedMeasuresUiConfig
import com.example.export.ExportFormat
import com.example.export.ExportOptions
import com.example.export.ExportScope
import com.example.export.OutputExporter
import com.example.i18n.stringsFor
import com.example.model.AppLanguage
import com.example.model.AppOptions
import com.example.model.ChartSpec
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.CompactFilterFlags
import com.example.model.CompactRowMap
import com.example.model.DataEditorTab
import com.example.model.Dataset
import com.example.model.DatasetSaveFormat
import com.example.model.DialogProcedure
import com.example.model.ErrorBarType
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.PredefinedTableLooks
import com.example.model.RecentFileEntry
import com.example.model.RecentFileSource
import com.example.model.SelectCasesConfig
import com.example.model.SelectCasesMode
import com.example.model.SortCriterion
import com.example.model.SplitFileConfig
import com.example.model.SplitFileMode
import com.example.model.TableLookStyle
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.WorkspaceWindow
import com.example.model.formatCleanDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors

sealed interface ActiveDialog {
    data object None : ActiveDialog
    data object SampleFiles : ActiveDialog
    data object RecentFiles : ActiveDialog
    data object SaveDataAs : ActiveDialog
    data class TextImportWizard(
        val initialText: String,
        val fileName: String,
        val rawBytes: ByteArray? = null,
        val sourceUriString: String? = null
    ) : ActiveDialog
    data class ExcelImportWizard(
        val workbook: ExcelWorkbook,
        val sourceUriString: String? = null
    ) : ActiveDialog
    data object DatasetPathInfo : ActiveDialog
    data object LegalAgreementReview : ActiveDialog
    data object DatabaseWizard : ActiveDialog
    data object CaseSummaries : ActiveDialog
    data object Frequencies : ActiveDialog
    data object Descriptives : ActiveDialog
    data object Explore : ActiveDialog
    data object Crosstabs : ActiveDialog
    data object ProbabilityPlots : ActiveDialog
    data object OneSampleT : ActiveDialog
    data object IndependentT : ActiveDialog
    data object PairedT : ActiveDialog
    data object OneWayAnova : ActiveDialog
    data object CompareMeansSubgroups : ActiveDialog
    data object GlmUnivariate : ActiveDialog
    data object GlmMultivariate : ActiveDialog
    data object GlmRepeated : ActiveDialog
    data object BivariateCorr : ActiveDialog
    data object PartialCorr : ActiveDialog
    data object LinearRegression : ActiveDialog
    data object BinaryLogistic : ActiveDialog
    data object MediationSobel : ActiveDialog
    data object NonlinearRegression : ActiveDialog
    data object Hiloglinear : ActiveDialog
    data class GeneralLoglinear(val isLogitMode: Boolean = false) : ActiveDialog
    data object DiscriminantAnalysis : ActiveDialog
    data object KMeansCluster : ActiveDialog
    data object TwoStepCluster : ActiveDialog
    data object FactorAnalysis : ActiveDialog
    data object ReliabilityAnalysis : ActiveDialog
    data object MdsAlscal : ActiveDialog
    data object NpChiSquare : ActiveDialog
    data object NpBinomial : ActiveDialog
    data object NpRuns : ActiveDialog
    data object NpKs : ActiveDialog
    data object Np2Indep : ActiveDialog
    data object NpKIndep : ActiveDialog
    data object Np2Rel : ActiveDialog
    data object NpKRel : ActiveDialog
    data object MultipleResponse : ActiveDialog
    data object MultipleResponseCrosstabs : ActiveDialog
    data object KaplanMeier : ActiveDialog
    data object LifeTables : ActiveDialog
    data object CoxRegression : ActiveDialog
    data object RatioStats : ActiveDialog
    data object CorrelateDistances : ActiveDialog
    data object CurveEstimation : ActiveDialog
    data object HierarchicalCluster : ActiveDialog
    data object Autocorrelations : ActiveDialog
    data object RocCurve : ActiveDialog
    data object ChartBuilder : ActiveDialog
    data class LegacyChart(val initialType: ChartType) : ActiveDialog
    data object SortCases : ActiveDialog
    data object SortVariables : ActiveDialog
    data object Transpose : ActiveDialog
    data object AggregateData : ActiveDialog
    data object RestructureData : ActiveDialog
    data object ValidateData : ActiveDialog
    data object CopyDataset : ActiveDialog
    data object MergeFiles : ActiveDialog
    data object SplitFile : ActiveDialog
    data object SelectCases : ActiveDialog
    data object WeightCases : ActiveDialog
    data object DuplicateCases : ActiveDialog
    data object UnusualCases : ActiveDialog
    data object DefineDates : ActiveDialog
    data object ComputeVariable : ActiveDialog
    data object CountValuesWithinCases : ActiveDialog
    data class RecodeVariables(val intoDifferent: Boolean) : ActiveDialog
    data object AutoRecode : ActiveDialog
    data object RankCases : ActiveDialog
    data object ReplaceMissing : ActiveDialog
    data object VisualBinning : ActiveDialog
    data object CreateDummyVariables : ActiveDialog
    data object DateTimeWizard : ActiveDialog
    data object RngSettings : ActiveDialog
    data object SampleSizeCalc : ActiveDialog
    data object FindReplace : ActiveDialog
    data object GoToCaseVar : ActiveDialog
    data object MemoryManager : ActiveDialog
    data object AboutSoftware : ActiveDialog
    data class Options(val initialTab: Int = 0) : ActiveDialog
    data object ExportOutput : ActiveDialog
    data class VariableInfo(val variableName: String? = null) : ActiveDialog
    data object CaseStudiesHelp : ActiveDialog
    data object GlossaryHelp : ActiveDialog
    data class VariableTypeEditor(val varIndex: Int) : ActiveDialog
    data class ValueLabelsEditor(val varIndex: Int) : ActiveDialog
    data class MissingValuesEditor(val varIndex: Int) : ActiveDialog
    data class PivotEditor(val sectionId: String, val nodeId: String) : ActiveDialog
    data class TableLooksEditor(val sectionId: String, val nodeId: String) : ActiveDialog
    data class WhatsThisPopup(val term: String, val definition: String) : ActiveDialog
    data class LargeFileWarning(
        val uriString: String,
        val fileName: String,
        val fileSizeBytes: Long,
        val estimatedNeedBytes: Long,
        val availableBudgetBytes: Long,
        val recentEntry: RecentFileEntry? = null
    ) : ActiveDialog
}

data class BusyUiState(
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val progress: Float? = null,
    val cancellable: Boolean = true,
    val startedAtMs: Long = 0L
)

data class StatusBarUiState(
    val statusMessage: String = "StatLab Processor is ready",
    val selectedCases: Int = 0,
    val totalCases: Int = 0,
    val splitActive: Boolean = false
)

data class DataEditorUiState(
    val dataset: Dataset = SampleDatasets.createDemoSav(),
    val dataEditorTab: DataEditorTab = DataEditorTab.DATA_VIEW,
    val selectedRow: Int = 0,
    val selectedCol: Int = 0,
    val showValueLabels: Boolean = true,
    val showGridLines: Boolean = true,
    val gridScrollNonce: Long = 0L,
    val editSelectedCellNonce: Long = 0L
)

data class OutputViewerUiState(
    val outputSections: List<OutputSection> = emptyList(),
    val selectedOutputSectionIds: Set<String> = emptySet(),
    val alignTitleCenter: Boolean = false
)

data class SyntaxEditorUiState(
    val syntaxText: String = StatLabUiState.DEFAULT_SYNTAX,
    val breakpoints: Set<Int> = emptySet(),
    val pausedAtLine: Int? = null,
    val progressStartLine: Int? = null,
    val progressEndLine: Int? = null,
    val variables: List<VariableDef> = emptyList(),
    val darkThemeOverride: Boolean? = null
)

data class StatLabUiState(
    val dataset: Dataset = SampleDatasets.createDemoSav(),
    val allDatasets: List<Dataset> = emptyList(),
    val savedDatasetSummaries: List<SavedDatasetSummary> = emptyList(),
    val activeWindow: WorkspaceWindow = WorkspaceWindow.DATA_EDITOR,
    val dataEditorTab: DataEditorTab = DataEditorTab.DATA_VIEW,
    val selectedRow: Int = 0,
    val selectedCol: Int = 0,
    val options: AppOptions = AppOptions(),
    val outputSections: List<OutputSection> = emptyList(),
    val selectedOutputSectionIds: Set<String> = emptySet(),
    val syntaxText: String = DEFAULT_SYNTAX,
    val breakpoints: Set<Int> = emptySet(),
    val pausedAtLine: Int? = null,
    val progressStartLine: Int? = null,
    val progressEndLine: Int? = null,
    val recentDialogs: List<DialogProcedure> = listOf(DialogProcedure.FREQUENCIES, DialogProcedure.CHART_BUILDER),
    val recentFiles: List<RecentFileEntry> = emptyList(),
    val activeSaveUri: String? = null,
    val activeSaveFormat: DatasetSaveFormat? = null,
    val isWorkspaceSaved: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val activeDialog: ActiveDialog = ActiveDialog.None,
    val statusMessage: String = "StatLab Processor is ready",
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val busyProgress: Float? = null,
    val busyCancellable: Boolean = true,
    val busyStartedAtMs: Long = 0L,
    val undoAvailable: Boolean = false,
    val redoAvailable: Boolean = false,
    val showFormattingToolbar: Boolean = true,
    val showStartupRecentPrompt: Boolean = false,
    val openFileMenuSignal: Int = 0,
    val gridScrollNonce: Long = 0L,
    val editSelectedCellNonce: Long = 0L,
    val cellClipboard: String? = null
) {
    companion object {
        val DEFAULT_SYNTAX = """
            * StatLab Studio Command Syntax.
            FREQUENCIES VARIABLES=marital
              /BARCHART FREQ
              /ORDER=ANALYSIS.
            CROSSTABS
              /TABLES=ownpda BY gender BY internet
              /FORMAT=AVALUE TABLES
              /CELLS=COUNT EXPECTED ROW.
        """.trimIndent()
    }
}

class StatLabViewModel(application: Application) : AndroidViewModel(application) {

    val repository = DatasetRepository(application.applicationContext)

    private sealed interface UndoCommand {
        data class CellEdit(
            val rowIndex: Int,
            val varName: String,
            val oldValue: String,
            val newValue: String
        ) : UndoCommand

        data class Snapshot(val dataset: Dataset) : UndoCommand
    }

    private val _uiState = MutableStateFlow(StatLabUiState())
    val uiState: StateFlow<StatLabUiState> = _uiState.asStateFlow()

    val busyState: StateFlow<BusyUiState> = _uiState
        .map { BusyUiState(it.isBusy, it.busyMessage, it.busyProgress, it.busyCancellable, it.busyStartedAtMs) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, BusyUiState())

    val statusBarState: StateFlow<StatusBarUiState> = _uiState
        .map {
            StatusBarUiState(
                statusMessage = it.statusMessage,
                selectedCases = it.dataset.selectedCount(),
                totalCases = it.dataset.cases.size,
                splitActive = it.dataset.splitFileConfig.isActive
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, StatusBarUiState())

    val dataEditorState: StateFlow<DataEditorUiState> = _uiState
        .map {
            DataEditorUiState(
                dataset = it.dataset,
                dataEditorTab = it.dataEditorTab,
                selectedRow = it.selectedRow,
                selectedCol = it.selectedCol,
                showValueLabels = it.options.showValueLabelsInEditor,
                showGridLines = it.options.showGridLines,
                gridScrollNonce = it.gridScrollNonce,
                editSelectedCellNonce = it.editSelectedCellNonce
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, DataEditorUiState())

    val outputViewerState: StateFlow<OutputViewerUiState> = _uiState
        .map {
            OutputViewerUiState(
                outputSections = it.outputSections,
                selectedOutputSectionIds = it.selectedOutputSectionIds,
                alignTitleCenter = it.options.viewerAlignTitleCenter
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, OutputViewerUiState())

    val syntaxEditorState: StateFlow<SyntaxEditorUiState> = _uiState
        .map {
            SyntaxEditorUiState(
                syntaxText = it.syntaxText,
                breakpoints = it.breakpoints,
                pausedAtLine = it.pausedAtLine,
                progressStartLine = it.progressStartLine,
                progressEndLine = it.progressEndLine,
                variables = it.dataset.variables,
                darkThemeOverride = it.options.darkThemeOverride
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, SyntaxEditorUiState())

    private val undoStack = ArrayDeque<UndoCommand>()
    private val redoStack = ArrayDeque<UndoCommand>()
    private var untitledCounter = 1
    private var lastProgressUpdateMs = 0L

    private var pendingBlocks: List<SyntaxCommandBlock> = emptyList()
    private var nextBlockIndex: Int = 0
    private var activeWorkJob: Job? = null

    private val computeExecutor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "StatLab-Compute").apply { isDaemon = true }
    }
    private val computeDispatcher = computeExecutor.asCoroutineDispatcher()

    init {
        val savedOpts = repository.loadOptions()
        val demo = SampleDatasets.createDemoSav()
        val recents = repository.loadRecentFiles()
        _uiState.update {
            it.copy(
                dataset = demo,
                allDatasets = listOf(demo),
                options = savedOpts,
                recentFiles = recents,
                showStartupRecentPrompt = recents.isNotEmpty()
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val summaries = repository.listSavedDatasetSummaries()
            repository.ensureSampleSqliteDb()
            _uiState.update { state ->
                state.copy(savedDatasetSummaries = summaries)
            }
        }
    }

    override fun onCleared() {
        _uiState.value.dataset.releaseColumnCaches()
        clearUndoHistory()
        computeExecutor.shutdownNow()
        PivotTableBuilder.clearCache()
        super.onCleared()
    }

    private fun clearUndoHistory() {
        undoStack.forEach { if (it is UndoCommand.Snapshot) it.dataset.releaseColumnCaches() }
        redoStack.forEach { if (it is UndoCommand.Snapshot) it.dataset.releaseColumnCaches() }
        undoStack.clear()
        redoStack.clear()
    }

    private fun clearRedoHistory() {
        redoStack.forEach { if (it is UndoCommand.Snapshot) it.dataset.releaseColumnCaches() }
        redoStack.clear()
    }

    private fun historySnapshotBytes(stack: ArrayDeque<UndoCommand>): Long {
        var total = 0L
        for (cmd in stack) {
            if (cmd is UndoCommand.Snapshot) {
                total += cmd.dataset.estimateFootprintBytes()
            }
        }
        return total
    }

    private fun isStructurallySameDataset(a: Dataset, b: Dataset): Boolean {
        if (a === b) return true
        return a.id == b.id &&
            a.variables == b.variables &&
            a.cases === b.cases &&
            a.activeFilterFlags == b.activeFilterFlags &&
            a.splitFileConfig == b.splitFileConfig &&
            a.weightVariable == b.weightVariable
    }

    private fun enforceUndoRedoBudget(budgetBytes: Long = MemoryResourceGuard.undoBudgetBytes()) {
        while (historySnapshotBytes(undoStack) + historySnapshotBytes(redoStack) > budgetBytes) {
            val redoSnapIdx = redoStack.indexOfFirst { it is UndoCommand.Snapshot }
            if (redoSnapIdx >= 0) {
                val removed = redoStack.removeAt(redoSnapIdx)
                if (removed is UndoCommand.Snapshot) removed.dataset.releaseColumnCaches()
                continue
            }
            val undoSnapIdx = undoStack.indexOfFirst { it is UndoCommand.Snapshot }
            if (undoSnapIdx >= 0) {
                val removed = undoStack.removeAt(undoSnapIdx)
                if (removed is UndoCommand.Snapshot) removed.dataset.releaseColumnCaches()
            } else {
                break
            }
        }
    }

    private fun maxUndoDepthFor(ds: Dataset): Int {
        val lowRam = MemoryResourceGuard.isLowRamDevice()
        return when {
            ds.cases.size > 25_000 -> 0
            ds.cases.size > 5_000 -> if (lowRam) 1 else 2
            else -> if (lowRam) 3 else 5
        }
    }

    private fun pushSnapshotUndo(prev: Dataset) {
        val lastSnap = undoStack.lastOrNull() as? UndoCommand.Snapshot
        if (lastSnap != null && isStructurallySameDataset(lastSnap.dataset, prev)) {
            return
        }
        val budget = MemoryResourceGuard.undoBudgetBytes()
        val prevFootprint = prev.estimateFootprintBytes()
        val limit = maxUndoDepthFor(prev)
        if (limit <= 0 || prevFootprint > budget) {
            clearUndoHistory()
            return
        }
        prev.releaseColumnCaches()
        while (undoStack.count { it is UndoCommand.Snapshot } >= limit) {
            val idx = undoStack.indexOfFirst { it is UndoCommand.Snapshot }
            if (idx >= 0) {
                val removed = undoStack.removeAt(idx)
                if (removed is UndoCommand.Snapshot) removed.dataset.releaseColumnCaches()
            } else {
                break
            }
        }
        undoStack.addLast(UndoCommand.Snapshot(prev))
        clearRedoHistory()
        enforceUndoRedoBudget(budget)
    }

    private fun pushCellUndo(rowIndex: Int, varName: String, oldValue: String, newValue: String) {
        while (undoStack.size >= 50) {
            val removed = undoStack.removeFirst()
            if (removed is UndoCommand.Snapshot) removed.dataset.releaseColumnCaches()
        }
        undoStack.addLast(UndoCommand.CellEdit(rowIndex, varName, oldValue, newValue))
        clearRedoHistory()
    }

    private fun applySingleCellUpdate(ds: Dataset, rowIndex: Int, varName: String, value: String): Dataset {
        if (rowIndex !in ds.cases.indices) return ds
        val newCases = ds.cases.toMutableList()
        val curRow = newCases[rowIndex]
        newCases[rowIndex] = if (curRow is CompactRowMap) {
            curRow.withUpdated(varName, value)
        } else {
            curRow + (varName to value)
        }
        ds.releaseColumnCaches()
        return ds.copy(cases = newCases)
    }

    private fun updateDataset(mutated: Dataset, status: String? = null) {
        val current = _uiState.value.dataset
        pushSnapshotUndo(current)
        _uiState.update { state ->
            state.copy(
                dataset = mutated,
                allDatasets = listOf(mutated),
                hasUnsavedChanges = true,
                undoAvailable = undoStack.isNotEmpty(),
                redoAvailable = redoStack.isNotEmpty(),
                statusMessage = status ?: state.statusMessage
            )
        }
    }

    fun cancelActiveWork() {
        activeWorkJob?.cancel()
    }

    fun confirmReopenLastFile() {
        val latest = _uiState.value.recentFiles.firstOrNull()
        _uiState.update { it.copy(showStartupRecentPrompt = false) }
        if (latest != null) {
            openRecentFile(latest)
        }
    }

    fun declineReopenLastFile() {
        _uiState.update {
            it.copy(
                showStartupRecentPrompt = false,
                openFileMenuSignal = it.openFileMenuSignal + 1
            )
        }
    }

    private fun reportBusyProgress(msg: String, progress: Float? = null) {
        val now = System.currentTimeMillis()
        if (now - lastProgressUpdateMs < 250L) return
        lastProgressUpdateMs = now
        _uiState.update { st ->
            if (st.isBusy) st.copy(busyMessage = msg, busyProgress = progress ?: st.busyProgress) else st
        }
    }

    private fun runBusyWork(
        message: String,
        cancellable: Boolean = true,
        block: suspend () -> Unit
    ) {
        if (activeWorkJob?.isActive == true) {
            val s = stringsFor(_uiState.value.options.language)
            _uiState.update { it.copy(statusMessage = s.operationStillRunning) }
            return
        }
        val startedAt = System.currentTimeMillis()
        lastProgressUpdateMs = startedAt
        activeWorkJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = message,
                    busyProgress = null,
                    busyCancellable = cancellable,
                    busyStartedAtMs = startedAt
                )
            }
            try {
                block()
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        statusMessage = if (it.options.language == AppLanguage.FA) "عملیات لغو شد" else "Operation cancelled"
                    )
                }
                throw e
            } finally {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        busyProgress = null,
                        busyCancellable = true,
                        busyStartedAtMs = 0L
                    )
                }
            }
        }
    }

    fun undo() {
        val cmd = undoStack.removeLastOrNull() ?: return
        val current = _uiState.value.dataset
        val nextDataset = when (cmd) {
            is UndoCommand.CellEdit -> {
                redoStack.addLast(cmd)
                applySingleCellUpdate(current, cmd.rowIndex, cmd.varName, cmd.oldValue)
            }
            is UndoCommand.Snapshot -> {
                current.releaseColumnCaches()
                redoStack.addLast(UndoCommand.Snapshot(current))
                enforceUndoRedoBudget()
                cmd.dataset
            }
        }
        _uiState.update {
            it.copy(
                dataset = nextDataset,
                allDatasets = listOf(nextDataset),
                undoAvailable = undoStack.isNotEmpty(),
                redoAvailable = redoStack.isNotEmpty(),
                statusMessage = "Undid last data change"
            )
        }
    }

    fun redo() {
        val cmd = redoStack.removeLastOrNull() ?: return
        val current = _uiState.value.dataset
        val nextDataset = when (cmd) {
            is UndoCommand.CellEdit -> {
                undoStack.addLast(cmd)
                applySingleCellUpdate(current, cmd.rowIndex, cmd.varName, cmd.newValue)
            }
            is UndoCommand.Snapshot -> {
                current.releaseColumnCaches()
                undoStack.addLast(UndoCommand.Snapshot(current))
                enforceUndoRedoBudget()
                cmd.dataset
            }
        }
        _uiState.update {
            it.copy(
                dataset = nextDataset,
                allDatasets = listOf(nextDataset),
                undoAvailable = undoStack.isNotEmpty(),
                redoAvailable = redoStack.isNotEmpty(),
                statusMessage = "Redid data change"
            )
        }
    }

    fun setWorkspaceWindow(window: WorkspaceWindow) {
        _uiState.update { it.copy(activeWindow = window) }
    }

    fun setDataEditorTab(tab: DataEditorTab) {
        _uiState.update { it.copy(activeWindow = WorkspaceWindow.DATA_EDITOR, dataEditorTab = tab) }
    }

    fun selectCell(row: Int, col: Int) {
        _uiState.update { it.copy(selectedRow = row, selectedCol = col) }
    }

    fun openDialog(dialog: ActiveDialog) {
        val proc = when (dialog) {
            ActiveDialog.CaseSummaries -> DialogProcedure.CASE_SUMMARIES
            ActiveDialog.Frequencies -> DialogProcedure.FREQUENCIES
            ActiveDialog.Descriptives -> DialogProcedure.DESCRIPTIVES
            ActiveDialog.Explore -> DialogProcedure.EXPLORE
            ActiveDialog.Crosstabs -> DialogProcedure.CROSSTABS
            ActiveDialog.ProbabilityPlots -> DialogProcedure.PROBABILITY_PLOTS
            ActiveDialog.OneSampleT -> DialogProcedure.ONE_SAMPLE_T
            ActiveDialog.IndependentT -> DialogProcedure.INDEPENDENT_T
            ActiveDialog.PairedT -> DialogProcedure.PAIRED_T
            ActiveDialog.OneWayAnova -> DialogProcedure.ONE_WAY_ANOVA
            ActiveDialog.CompareMeansSubgroups -> DialogProcedure.COMPARE_MEANS_SUBGROUPS
            ActiveDialog.GlmUnivariate -> DialogProcedure.GLM_UNIVARIATE
            ActiveDialog.GlmMultivariate -> DialogProcedure.GLM_MULTIVARIATE
            ActiveDialog.GlmRepeated -> DialogProcedure.GLM_REPEATED
            ActiveDialog.BivariateCorr -> DialogProcedure.CORRELATE_BIVARIATE
            ActiveDialog.PartialCorr -> DialogProcedure.CORRELATE_PARTIAL
            ActiveDialog.LinearRegression -> DialogProcedure.REGRESSION_LINEAR
            ActiveDialog.BinaryLogistic -> DialogProcedure.REGRESSION_LOGISTIC
            ActiveDialog.MediationSobel -> DialogProcedure.MEDIATION_SOBEL
            ActiveDialog.NonlinearRegression -> DialogProcedure.REGRESSION_NONLINEAR
            ActiveDialog.Hiloglinear -> DialogProcedure.LOGLINEAR_MODEL
            is ActiveDialog.GeneralLoglinear -> if (dialog.isLogitMode) DialogProcedure.LOGLINEAR_LOGIT else DialogProcedure.LOGLINEAR_GENERAL
            ActiveDialog.DiscriminantAnalysis -> DialogProcedure.CLASSIFY_DISCRIMINANT
            ActiveDialog.KMeansCluster -> DialogProcedure.CLUSTER_KMEANS
            ActiveDialog.TwoStepCluster -> DialogProcedure.CLUSTER_TWOSTEP
            ActiveDialog.FactorAnalysis -> DialogProcedure.FACTOR_ANALYSIS
            ActiveDialog.ReliabilityAnalysis -> DialogProcedure.RELIABILITY_ANALYSIS
            ActiveDialog.MdsAlscal -> DialogProcedure.MDS_ALSCAL
            ActiveDialog.NpChiSquare -> DialogProcedure.NONPARAM_CHI_SQUARE
            ActiveDialog.NpBinomial -> DialogProcedure.NONPARAM_BINOMIAL
            ActiveDialog.NpRuns -> DialogProcedure.NONPARAM_RUNS
            ActiveDialog.NpKs -> DialogProcedure.NONPARAM_KS
            ActiveDialog.Np2Indep -> DialogProcedure.NONPARAM_2INDEP
            ActiveDialog.NpKIndep -> DialogProcedure.NONPARAM_KINDEP
            ActiveDialog.Np2Rel -> DialogProcedure.NONPARAM_2REL
            ActiveDialog.NpKRel -> DialogProcedure.NONPARAM_KREL
            ActiveDialog.MultipleResponse -> DialogProcedure.MULTIPLE_RESPONSE
            ActiveDialog.MultipleResponseCrosstabs -> DialogProcedure.MULTIPLE_RESPONSE_CROSSTABS
            ActiveDialog.KaplanMeier -> DialogProcedure.KAPLAN_MEIER
            ActiveDialog.LifeTables -> DialogProcedure.LIFE_TABLES
            ActiveDialog.CoxRegression -> DialogProcedure.COX_REGRESSION
            ActiveDialog.RatioStats -> DialogProcedure.RATIO_STATS
            ActiveDialog.CorrelateDistances -> DialogProcedure.CORRELATE_DISTANCES
            ActiveDialog.CurveEstimation -> DialogProcedure.CURVE_ESTIMATION
            ActiveDialog.HierarchicalCluster -> DialogProcedure.HIERARCHICAL_CLUSTER
            ActiveDialog.Autocorrelations -> DialogProcedure.AUTOCORRELATIONS
            ActiveDialog.RocCurve -> DialogProcedure.ROC_CURVE
            ActiveDialog.ChartBuilder -> DialogProcedure.CHART_BUILDER
            is ActiveDialog.LegacyChart -> DialogProcedure.CHART_BUILDER
            ActiveDialog.SortCases -> DialogProcedure.SORT_CASES
            ActiveDialog.SortVariables -> DialogProcedure.SORT_VARIABLES
            ActiveDialog.Transpose -> DialogProcedure.TRANSPOSE
            ActiveDialog.AggregateData -> DialogProcedure.AGGREGATE
            ActiveDialog.RestructureData -> DialogProcedure.RESTRUCTURE
            ActiveDialog.ValidateData -> DialogProcedure.VALIDATE_DATA
            ActiveDialog.DuplicateCases -> DialogProcedure.DUPLICATE_CASES
            ActiveDialog.UnusualCases -> DialogProcedure.UNUSUAL_CASES
            ActiveDialog.MergeFiles -> DialogProcedure.MERGE_FILES
            ActiveDialog.SplitFile -> DialogProcedure.SPLIT_FILE
            ActiveDialog.SelectCases -> DialogProcedure.SELECT_CASES
            ActiveDialog.WeightCases -> DialogProcedure.WEIGHT_CASES
            ActiveDialog.ComputeVariable -> DialogProcedure.COMPUTE_VARIABLE
            ActiveDialog.CountValuesWithinCases -> DialogProcedure.COUNT_VALUES
            is ActiveDialog.RecodeVariables -> if (dialog.intoDifferent) DialogProcedure.RECODE_DIFF else DialogProcedure.RECODE_SAME
            ActiveDialog.AutoRecode -> DialogProcedure.AUTO_RECODE
            ActiveDialog.RankCases -> DialogProcedure.RANK_CASES
            ActiveDialog.ReplaceMissing -> DialogProcedure.REPLACE_MISSING
            ActiveDialog.VisualBinning -> DialogProcedure.VISUAL_BINNING
            ActiveDialog.CreateDummyVariables -> DialogProcedure.CREATE_DUMMY_VARIABLES
            ActiveDialog.DateTimeWizard -> DialogProcedure.DATE_TIME_WIZARD
            ActiveDialog.RngSettings -> DialogProcedure.RNG_SETTINGS
            ActiveDialog.SampleSizeCalc -> DialogProcedure.SAMPLE_SIZE_CALC
            else -> null
        }
        _uiState.update { state ->
            val recents = if (proc != null) {
                (listOf(proc) + state.recentDialogs.filterNot { it == proc }).take(8)
            } else state.recentDialogs
            state.copy(activeDialog = dialog, recentDialogs = recents)
        }
    }

    fun closeDialog() {
        _uiState.update { it.copy(activeDialog = ActiveDialog.None) }
    }

    fun openProcedure(proc: DialogProcedure) {
        val dlg = when (proc) {
            DialogProcedure.CASE_SUMMARIES -> ActiveDialog.CaseSummaries
            DialogProcedure.FREQUENCIES -> ActiveDialog.Frequencies
            DialogProcedure.DESCRIPTIVES -> ActiveDialog.Descriptives
            DialogProcedure.EXPLORE -> ActiveDialog.Explore
            DialogProcedure.CROSSTABS -> ActiveDialog.Crosstabs
            DialogProcedure.RATIO_STATS -> ActiveDialog.RatioStats
            DialogProcedure.PROBABILITY_PLOTS -> ActiveDialog.ProbabilityPlots
            DialogProcedure.ONE_SAMPLE_T -> ActiveDialog.OneSampleT
            DialogProcedure.INDEPENDENT_T -> ActiveDialog.IndependentT
            DialogProcedure.PAIRED_T -> ActiveDialog.PairedT
            DialogProcedure.ONE_WAY_ANOVA -> ActiveDialog.OneWayAnova
            DialogProcedure.COMPARE_MEANS_SUBGROUPS -> ActiveDialog.CompareMeansSubgroups
            DialogProcedure.GLM_UNIVARIATE -> ActiveDialog.GlmUnivariate
            DialogProcedure.GLM_MULTIVARIATE -> ActiveDialog.GlmMultivariate
            DialogProcedure.GLM_REPEATED -> ActiveDialog.GlmRepeated
            DialogProcedure.CORRELATE_BIVARIATE -> ActiveDialog.BivariateCorr
            DialogProcedure.CORRELATE_PARTIAL -> ActiveDialog.PartialCorr
            DialogProcedure.CORRELATE_DISTANCES -> ActiveDialog.CorrelateDistances
            DialogProcedure.REGRESSION_LINEAR -> ActiveDialog.LinearRegression
            DialogProcedure.CURVE_ESTIMATION -> ActiveDialog.CurveEstimation
            DialogProcedure.REGRESSION_LOGISTIC -> ActiveDialog.BinaryLogistic
            DialogProcedure.MEDIATION_SOBEL -> ActiveDialog.MediationSobel
            DialogProcedure.REGRESSION_NONLINEAR -> ActiveDialog.NonlinearRegression
            DialogProcedure.LOGLINEAR_MODEL -> ActiveDialog.Hiloglinear
            DialogProcedure.LOGLINEAR_GENERAL -> ActiveDialog.GeneralLoglinear(isLogitMode = false)
            DialogProcedure.LOGLINEAR_LOGIT -> ActiveDialog.GeneralLoglinear(isLogitMode = true)
            DialogProcedure.CLASSIFY_DISCRIMINANT -> ActiveDialog.DiscriminantAnalysis
            DialogProcedure.CLUSTER_KMEANS -> ActiveDialog.KMeansCluster
            DialogProcedure.HIERARCHICAL_CLUSTER -> ActiveDialog.HierarchicalCluster
            DialogProcedure.CLUSTER_TWOSTEP -> ActiveDialog.TwoStepCluster
            DialogProcedure.FACTOR_ANALYSIS -> ActiveDialog.FactorAnalysis
            DialogProcedure.RELIABILITY_ANALYSIS -> ActiveDialog.ReliabilityAnalysis
            DialogProcedure.MDS_ALSCAL -> ActiveDialog.MdsAlscal
            DialogProcedure.NONPARAM_CHI_SQUARE -> ActiveDialog.NpChiSquare
            DialogProcedure.NONPARAM_BINOMIAL -> ActiveDialog.NpBinomial
            DialogProcedure.NONPARAM_RUNS -> ActiveDialog.NpRuns
            DialogProcedure.NONPARAM_KS -> ActiveDialog.NpKs
            DialogProcedure.NONPARAM_2INDEP -> ActiveDialog.Np2Indep
            DialogProcedure.NONPARAM_KINDEP -> ActiveDialog.NpKIndep
            DialogProcedure.NONPARAM_2REL -> ActiveDialog.Np2Rel
            DialogProcedure.NONPARAM_KREL -> ActiveDialog.NpKRel
            DialogProcedure.MULTIPLE_RESPONSE -> ActiveDialog.MultipleResponse
            DialogProcedure.MULTIPLE_RESPONSE_CROSSTABS -> ActiveDialog.MultipleResponseCrosstabs
            DialogProcedure.KAPLAN_MEIER -> ActiveDialog.KaplanMeier
            DialogProcedure.LIFE_TABLES -> ActiveDialog.LifeTables
            DialogProcedure.COX_REGRESSION -> ActiveDialog.CoxRegression
            DialogProcedure.AUTOCORRELATIONS -> ActiveDialog.Autocorrelations
            DialogProcedure.ROC_CURVE -> ActiveDialog.RocCurve
            DialogProcedure.CHART_BUILDER -> ActiveDialog.ChartBuilder
            DialogProcedure.SORT_CASES -> ActiveDialog.SortCases
            DialogProcedure.SORT_VARIABLES -> ActiveDialog.SortVariables
            DialogProcedure.TRANSPOSE -> ActiveDialog.Transpose
            DialogProcedure.AGGREGATE -> ActiveDialog.AggregateData
            DialogProcedure.RESTRUCTURE -> ActiveDialog.RestructureData
            DialogProcedure.VALIDATE_DATA -> ActiveDialog.ValidateData
            DialogProcedure.DUPLICATE_CASES -> ActiveDialog.DuplicateCases
            DialogProcedure.UNUSUAL_CASES -> ActiveDialog.UnusualCases
            DialogProcedure.MERGE_FILES -> ActiveDialog.MergeFiles
            DialogProcedure.SPLIT_FILE -> ActiveDialog.SplitFile
            DialogProcedure.SELECT_CASES -> ActiveDialog.SelectCases
            DialogProcedure.WEIGHT_CASES -> ActiveDialog.WeightCases
            DialogProcedure.COMPUTE_VARIABLE -> ActiveDialog.ComputeVariable
            DialogProcedure.COUNT_VALUES -> ActiveDialog.CountValuesWithinCases
            DialogProcedure.RECODE_SAME -> ActiveDialog.RecodeVariables(intoDifferent = false)
            DialogProcedure.RECODE_DIFF -> ActiveDialog.RecodeVariables(intoDifferent = true)
            DialogProcedure.AUTO_RECODE -> ActiveDialog.AutoRecode
            DialogProcedure.RANK_CASES -> ActiveDialog.RankCases
            DialogProcedure.REPLACE_MISSING -> ActiveDialog.ReplaceMissing
            DialogProcedure.VISUAL_BINNING -> ActiveDialog.VisualBinning
            DialogProcedure.CREATE_DUMMY_VARIABLES -> ActiveDialog.CreateDummyVariables
            DialogProcedure.DATE_TIME_WIZARD -> ActiveDialog.DateTimeWizard
            DialogProcedure.RNG_SETTINGS -> ActiveDialog.RngSettings
            DialogProcedure.SAMPLE_SIZE_CALC -> ActiveDialog.SampleSizeCalc
        }
        openDialog(dlg)
    }

    fun toggleValueLabelsInEditor() {
        updateOptions(_uiState.value.options.copy(showValueLabelsInEditor = !_uiState.value.options.showValueLabelsInEditor))
    }

    fun toggleGridLines() {
        updateOptions(_uiState.value.options.copy(showGridLines = !_uiState.value.options.showGridLines))
    }

    fun toggleFormattingToolbar() {
        _uiState.update { it.copy(showFormattingToolbar = !it.showFormattingToolbar) }
    }

    fun updateOptions(newOptions: AppOptions) {
        repository.saveOptions(newOptions)
        _uiState.update { it.copy(options = newOptions, statusMessage = "Display options updated") }
    }

    fun setLanguage(lang: AppLanguage) {
        updateOptions(_uiState.value.options.copy(language = lang))
    }

    fun toggleLanguage() {
        val next = if (_uiState.value.options.language == AppLanguage.EN) AppLanguage.FA else AppLanguage.EN
        setLanguage(next)
    }

    fun acceptLegalTerms() {
        val updated = _uiState.value.options.copy(legalAccepted = true)
        repository.saveOptions(updated)
        _uiState.update { it.copy(options = updated, statusMessage = "Legal terms accepted") }
    }

    fun newBlankDataset() {
        val prev = _uiState.value.dataset
        prev.releaseColumnCaches()
        val blank = SampleDatasets.createEmptyDataset("Untitled${untitledCounter++}")
        clearUndoHistory()
        _uiState.update {
            it.copy(
                dataset = blank,
                allDatasets = listOf(blank),
                activeWindow = WorkspaceWindow.DATA_EDITOR,
                dataEditorTab = DataEditorTab.VARIABLE_VIEW,
                selectedRow = 0,
                selectedCol = 0,
                activeSaveUri = null,
                activeSaveFormat = null,
                isWorkspaceSaved = false,
                hasUnsavedChanges = false,
                undoAvailable = false,
                redoAvailable = false,
                statusMessage = "Created new dataset ${blank.name}"
            )
        }
    }

    fun loadSampleDataset(entry: SampleCatalogEntry) {
        runBusyWork("Loading ${entry.fileName}...") {
            val ds = if (entry.assetPath != null) {
                withContext(Dispatchers.IO) {
                    SampleDatasets.loadAssetXlsx(getApplication(), entry.assetPath, entry.fileName)
                }
            } else {
                runInterruptible(computeDispatcher) { entry.builder() }
            }
            val ext = if (entry.fileName.endsWith(".xlsx", ignoreCase = true)) "xlsx" else "sav"
            switchDataset(
                ds = ds,
                status = "Opened ${ds.fileName} (${ds.cases.size} cases)",
                workspaceSaved = false,
                recordRecent = RecentFileEntry(
                    id = "sample_${entry.fileName}",
                    displayName = entry.fileName,
                    sourceType = RecentFileSource.SAMPLE,
                    workspaceDatasetId = ds.id,
                    formatExtension = ext,
                    caseCount = ds.cases.size,
                    varCount = ds.variables.size
                )
            )
        }
    }

    fun openSavedDatasetById(datasetId: String) {
        if (datasetId == _uiState.value.dataset.id) {
            closeDialog()
            return
        }
        runBusyWork("Loading saved dataset...") {
            val loaded = withContext(Dispatchers.IO) { repository.loadSavedDatasetById(datasetId) }
            if (loaded != null) {
                switchDataset(
                    ds = loaded,
                    status = "Opened ${loaded.fileName} (${loaded.cases.size} cases)",
                    workspaceSaved = true
                )
            } else {
                _uiState.update {
                    it.copy(
                        activeDialog = ActiveDialog.None,
                        statusMessage = "Saved dataset not found"
                    )
                }
            }
        }
    }

    suspend fun loadDatasetForMerge(summaryId: String): Dataset? {
        return withContext(Dispatchers.IO) {
            repository.loadSavedDatasetById(summaryId)
        }
    }

    fun switchDataset(
        ds: Dataset,
        status: String = "Active dataset: ${ds.name}",
        saveUri: String? = null,
        saveFormat: DatasetSaveFormat? = null,
        workspaceSaved: Boolean = !ds.id.startsWith("sample_"),
        recordRecent: RecentFileEntry? = null
    ) {
        val prev = _uiState.value.dataset
        if (prev.id != ds.id) prev.releaseColumnCaches()
        clearUndoHistory()
        viewModelScope.launch {
            val updatedRecents = if (recordRecent != null) {
                withContext(Dispatchers.IO) { repository.recordRecentFile(recordRecent) }
            } else {
                _uiState.value.recentFiles
            }
            _uiState.update { state ->
                state.copy(
                    dataset = ds,
                    allDatasets = listOf(ds),
                    recentFiles = updatedRecents,
                    activeWindow = WorkspaceWindow.DATA_EDITOR,
                    selectedRow = 0,
                    selectedCol = 0,
                    activeSaveUri = saveUri,
                    activeSaveFormat = saveFormat,
                    isWorkspaceSaved = workspaceSaved,
                    hasUnsavedChanges = false,
                    undoAvailable = false,
                    redoAvailable = false,
                    activeDialog = ActiveDialog.None,
                    statusMessage = status
                )
            }
        }
    }

    fun saveCurrentDataset(context: Context) {
        val state = _uiState.value
        val ds = state.dataset
        val uriStr = state.activeSaveUri
        val fmt = state.activeSaveFormat

        // Direct save if dataset already has a bound device URI or was already saved to workspace
        if (uriStr != null && fmt != null) {
            runBusyWork("Saving ${ds.fileName}...") {
                val ok = withContext(Dispatchers.IO) {
                    val uri = Uri.parse(uriStr)
                    val wroteUri = runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                            repository.saveDatasetToStream(ds, fmt, out)
                        } != null
                    }.getOrDefault(false)
                    if (wroteUri) {
                        repository.saveDataset(ds)
                    }
                    wroteUri
                }
                if (ok) {
                    val (recent, summaries) = withContext(Dispatchers.IO) {
                        val rec = repository.recordRecentFile(
                            RecentFileEntry(
                                id = uriStr,
                                displayName = ds.fileName,
                                sourceType = RecentFileSource.DEVICE_URI,
                                uriString = uriStr,
                                workspaceDatasetId = ds.id,
                                formatExtension = fmt.extension,
                                caseCount = ds.cases.size,
                                varCount = ds.variables.size
                            )
                        )
                        rec to repository.listSavedDatasetSummaries()
                    }
                    _uiState.update {
                        it.copy(
                            hasUnsavedChanges = false,
                            recentFiles = recent,
                            savedDatasetSummaries = summaries,
                            statusMessage = "Saved ${ds.fileName}"
                        )
                    }
                } else {
                    // Fallback to Save As if the OS denied overwriting the external URI
                    openDialog(ActiveDialog.SaveDataAs)
                }
            }
            return
        }

        if (state.isWorkspaceSaved) {
            runBusyWork("Saving ${ds.fileName}...") {
                val (recent, summaries) = withContext(Dispatchers.IO) {
                    repository.saveDataset(ds)
                    val rec = repository.recordRecentFile(
                        RecentFileEntry(
                            id = "ws_${ds.id}",
                            displayName = ds.fileName,
                            sourceType = RecentFileSource.WORKSPACE,
                            workspaceDatasetId = ds.id,
                            formatExtension = "json",
                            caseCount = ds.cases.size,
                            varCount = ds.variables.size
                        )
                    )
                    rec to repository.listSavedDatasetSummaries()
                }
                _uiState.update {
                    it.copy(
                        hasUnsavedChanges = false,
                        recentFiles = recent,
                        savedDatasetSummaries = summaries,
                        statusMessage = "Saved ${ds.fileName} to workspace"
                    )
                }
            }
        } else {
            // Unsaved / sample dataset: open Save As dialog so user chooses filename & format
            openDialog(ActiveDialog.SaveDataAs)
        }
    }

    fun saveDatasetAsToDevice(
        context: Context,
        uri: Uri,
        baseFileName: String,
        format: DatasetSaveFormat
    ) {
        val currentDs = _uiState.value.dataset
        val cleanBase = baseFileName.trim().ifBlank { "StatLab_Data" }
            .removeSuffix(".sav").removeSuffix(".json").removeSuffix(".csv").removeSuffix(".xlsx")
        val finalFileName = "$cleanBase.${format.extension}"

        runBusyWork("Saving $finalFileName...") {
            val savedDs = currentDs.copy(
                id = if (currentDs.id.startsWith("sample_")) UUID.randomUUID().toString() else currentDs.id,
                name = cleanBase,
                fileName = finalFileName
            )
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        repository.saveDatasetToStream(savedDs, format, out)
                    } ?: error("Cannot open destination stream")
                    repository.saveDataset(savedDs)
                }
            }
            result.onSuccess {
                val uriStr = uri.toString()
                val (recents, summaries) = withContext(Dispatchers.IO) {
                    val rec = repository.recordRecentFile(
                        RecentFileEntry(
                            id = uriStr,
                            displayName = finalFileName,
                            sourceType = RecentFileSource.DEVICE_URI,
                            uriString = uriStr,
                            workspaceDatasetId = savedDs.id,
                            formatExtension = format.extension,
                            caseCount = savedDs.cases.size,
                            varCount = savedDs.variables.size
                        )
                    )
                    rec to repository.listSavedDatasetSummaries()
                }
                _uiState.update { st ->
                    st.copy(
                        dataset = savedDs,
                        allDatasets = listOf(savedDs),
                        savedDatasetSummaries = summaries,
                        recentFiles = recents,
                        activeSaveUri = uriStr,
                        activeSaveFormat = format,
                        isWorkspaceSaved = true,
                        hasUnsavedChanges = false,
                        activeDialog = ActiveDialog.None,
                        statusMessage = "Saved as $finalFileName"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeDialog = ActiveDialog.None,
                        statusMessage = "Save failed: ${err.message}"
                    )
                }
            }
        }
    }

    fun saveDatasetAsToWorkspace(newBaseName: String) {
        val currentDs = _uiState.value.dataset
        val cleanBase = newBaseName.trim().ifBlank { "StatLab_Data" }
            .removeSuffix(".json").removeSuffix(".sav")
        val finalName = if (cleanBase.contains('.')) cleanBase else "$cleanBase.sav"
        val isRenameCopy = cleanBase != currentDs.name || currentDs.id.startsWith("sample_")
        val newId = if (isRenameCopy) UUID.randomUUID().toString() else currentDs.id

        runBusyWork("Saving $finalName to workspace...") {
            val savedDs = currentDs.copy(
                id = newId,
                name = cleanBase,
                fileName = finalName
            )
            val (recents, summaries) = withContext(Dispatchers.IO) {
                repository.saveDataset(savedDs)
                val rec = repository.recordRecentFile(
                    RecentFileEntry(
                        id = "ws_${savedDs.id}",
                        displayName = finalName,
                        sourceType = RecentFileSource.WORKSPACE,
                        workspaceDatasetId = savedDs.id,
                        formatExtension = "json",
                        caseCount = savedDs.cases.size,
                        varCount = savedDs.variables.size
                    )
                )
                rec to repository.listSavedDatasetSummaries()
            }
            _uiState.update { st ->
                st.copy(
                    dataset = savedDs,
                    allDatasets = listOf(savedDs),
                    savedDatasetSummaries = summaries,
                    recentFiles = recents,
                    activeSaveUri = null,
                    activeSaveFormat = null,
                    isWorkspaceSaved = true,
                    hasUnsavedChanges = false,
                    activeDialog = ActiveDialog.None,
                    statusMessage = "Saved as $finalName in app workspace"
                )
            }
        }
    }

    private fun estimateImportNeedBytes(fileSizeBytes: Long, fileName: String): Long {
        val lower = fileName.lowercase()
        val factor = when {
            lower.endsWith(".xlsx") || lower.endsWith(".xls") -> 4.0
            lower.endsWith(".sav") -> 3.5
            else -> 2.5
        }
        return (fileSizeBytes * factor).toLong()
    }

    private fun shouldWarnLargeImport(fileSizeBytes: Long?, estimatedNeedBytes: Long): Boolean {
        if (fileSizeBytes == null || fileSizeBytes <= 0L) return false
        return fileSizeBytes >= 12L * 1024L * 1024L ||
            !MemoryResourceGuard.canSafelyAllocate(estimatedNeedBytes, 0.75)
    }

    fun dismissLargeFileWarning() {
        closeDialog()
    }

    fun confirmProceedLargeImport(dialog: ActiveDialog.LargeFileWarning) {
        closeDialog()
        if (dialog.recentEntry != null) {
            openRecentFile(dialog.recentEntry, bypassLargeFileCheck = true)
        } else {
            importFromUri(
                context = getApplication(),
                uri = Uri.parse(dialog.uriString),
                fileName = dialog.fileName,
                bypassLargeFileCheck = true
            )
        }
    }

    fun openRecentFile(entry: RecentFileEntry, bypassLargeFileCheck: Boolean = false) {
        if (entry.sourceType == RecentFileSource.SAMPLE) {
            val catalogEntry = SampleDatasets.catalog.firstOrNull {
                it.fileName.equals(entry.displayName, ignoreCase = true) || "sample_${it.fileName}" == entry.id
            }
            if (catalogEntry != null) {
                loadSampleDataset(catalogEntry)
                return
            }
        }

        runBusyWork("Opening ${entry.displayName}...") {
            val wsId = entry.workspaceDatasetId
            val wsDataset = if (!wsId.isNullOrBlank()) {
                withContext(Dispatchers.IO) { repository.loadSavedDatasetById(wsId) }
            } else null

            if (entry.sourceType == RecentFileSource.DEVICE_URI && entry.uriString != null) {
                val uri = Uri.parse(entry.uriString)
                if (!bypassLargeFileCheck && wsDataset == null) {
                    val fileSize = withContext(Dispatchers.IO) { repository.queryUriFileSizeBytes(uri) }
                    val estNeed = estimateImportNeedBytes(fileSize ?: 0L, entry.displayName)
                    if (shouldWarnLargeImport(fileSize, estNeed)) {
                        openDialog(
                            ActiveDialog.LargeFileWarning(
                                uriString = entry.uriString,
                                fileName = entry.displayName,
                                fileSizeBytes = fileSize ?: 0L,
                                estimatedNeedBytes = estNeed,
                                availableBudgetBytes = MemoryResourceGuard.safeImportBudgetBytes(),
                                recentEntry = entry
                            )
                        )
                        return@runBusyWork
                    }
                }
                val header = withContext(Dispatchers.IO) { repository.readHeaderBytesFromUri(uri, 512) }
                if (header != null) {
                    val isSavHeader = SavFileCodec.isSavFile(header, entry.displayName)
                    val isJsonHeader = entry.displayName.lowercase().endsWith(".json") || header.firstOrNull() == '{'.code.toByte()
                    val isExcelHeader = !isSavHeader && ExcelReader.isExcelFile(header, entry.displayName)

                    if (wsDataset == null && isExcelHeader) {
                        val parsed = runInterruptible(computeDispatcher) {
                            runCatching { repository.parseExcelFromUri(uri, entry.displayName) }
                        }
                        parsed.onSuccess { wb ->
                            if (wb.sheetPreviews.isNotEmpty() || wb.sheets.isNotEmpty()) {
                                openDialog(ActiveDialog.ExcelImportWizard(wb, entry.uriString))
                                return@runBusyWork
                            }
                        }
                    } else if (isSavHeader) {
                        val bytes = withContext(Dispatchers.IO) { repository.readBytesFromUri(uri) }
                        val savDs = if (bytes != null) {
                            runInterruptible(computeDispatcher) { repository.tryParseSpssSav(bytes, entry.displayName) }
                        } else null
                        if (savDs != null) {
                            val refreshed = entry.copy(
                                caseCount = savDs.cases.size,
                                varCount = savDs.variables.size,
                                lastOpenedMillis = System.currentTimeMillis()
                            )
                            switchDataset(
                                ds = savDs,
                                status = "Opened ${entry.displayName} (${savDs.cases.size} cases)",
                                saveUri = entry.uriString,
                                saveFormat = DatasetSaveFormat.SPSS_SAV,
                                workspaceSaved = false,
                                recordRecent = refreshed
                            )
                            return@runBusyWork
                        }
                    } else if (isJsonHeader) {
                        val jsonDs = runInterruptible(computeDispatcher) {
                            repository.openStreamForUri(uri)?.use { repository.tryParseStatLabJsonStream(it) }
                                ?: repository.readBytesFromUri(uri)?.let { repository.tryParseStatLabJson(it) }
                        }
                        if (jsonDs != null) {
                            val refreshed = entry.copy(
                                caseCount = jsonDs.cases.size,
                                varCount = jsonDs.variables.size,
                                lastOpenedMillis = System.currentTimeMillis()
                            )
                            switchDataset(
                                ds = jsonDs,
                                status = "Opened ${entry.displayName} (${jsonDs.cases.size} cases)",
                                saveUri = entry.uriString,
                                saveFormat = DatasetSaveFormat.STATLAB_JSON,
                                workspaceSaved = false,
                                recordRecent = refreshed
                            )
                            return@runBusyWork
                        }
                    } else if (wsDataset == null) {
                        val preview = withContext(Dispatchers.IO) {
                            repository.peekTextFromUri(uri, TextEncodingOption.AUTO)
                        }
                        if (preview != null) {
                            openDialog(ActiveDialog.TextImportWizard(preview, entry.displayName, null, entry.uriString))
                            return@runBusyWork
                        }
                    }
                }
            }

            if (wsDataset != null) {
                val restoredFmt = when (entry.formatExtension.lowercase()) {
                    "sav" -> DatasetSaveFormat.SPSS_SAV
                    "json" -> DatasetSaveFormat.STATLAB_JSON
                    "csv" -> DatasetSaveFormat.CSV_UTF8
                    "xlsx" -> DatasetSaveFormat.EXCEL_XLSX
                    else -> null
                }
                val refreshed = entry.copy(
                    caseCount = wsDataset.cases.size,
                    varCount = wsDataset.variables.size,
                    lastOpenedMillis = System.currentTimeMillis()
                )
                switchDataset(
                    ds = wsDataset,
                    status = "Opened ${wsDataset.fileName} (${wsDataset.cases.size} cases)",
                    saveUri = if (restoredFmt != null) entry.uriString else null,
                    saveFormat = if (entry.uriString != null) restoredFmt else null,
                    workspaceSaved = true,
                    recordRecent = refreshed
                )
            } else {
                _uiState.update {
                    it.copy(
                        activeDialog = ActiveDialog.None,
                        statusMessage = "File '${entry.displayName}' is no longer accessible"
                    )
                }
            }
        }
    }

    fun clearRecentFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val empty = repository.clearRecentFiles()
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(recentFiles = empty, statusMessage = "Cleared recent files list") }
            }
        }
    }

    fun importDelimitedText(
        config: TextImportConfig,
        encoding: TextEncodingOption = TextEncodingOption.AUTO,
        sourceUriString: String? = null
    ) {
        runBusyWork("Importing ${config.fileName}...") {
            val imported = runInterruptible(computeDispatcher) {
                if (sourceUriString != null) {
                    repository.parseDelimitedFromUri(
                        uri = Uri.parse(sourceUriString),
                        encoding = encoding,
                        config = config,
                        onProgress = { reportBusyProgress(it) }
                    )
                } else {
                    repository.parseDelimitedText(config)
                }
            }
            val recent = RecentFileEntry(
                id = sourceUriString ?: "ws_${imported.id}",
                displayName = config.fileName,
                sourceType = if (sourceUriString != null) RecentFileSource.DEVICE_URI else RecentFileSource.WORKSPACE,
                uriString = sourceUriString,
                workspaceDatasetId = imported.id,
                formatExtension = config.fileName.substringAfterLast('.', "csv"),
                caseCount = imported.cases.size,
                varCount = imported.variables.size
            )
            switchDataset(
                ds = imported,
                status = "Imported ${imported.cases.size} cases from ${config.fileName}",
                workspaceSaved = false,
                recordRecent = recent
            )
        }
    }

    fun importExcelSheet(
        workbookFileName: String,
        sheet: ExcelSheet,
        hasHeaderRow: Boolean,
        normalizeDigits: Boolean,
        sourceUriString: String? = null
    ) {
        importExcelSheet(
            workbookFileName = workbookFileName,
            sheetPreview = ExcelSheetPreview(
                index = 0,
                name = sheet.name,
                targetPath = "",
                totalRows = sheet.rows.size,
                colCount = sheet.rows.maxOfOrNull { it.size } ?: 0,
                previewRows = sheet.rows
            ),
            fallbackSheet = sheet,
            hasHeaderRow = hasHeaderRow,
            normalizeDigits = normalizeDigits,
            sourceUriString = sourceUriString
        )
    }

    fun importExcelSheet(
        workbookFileName: String,
        sheetPreview: ExcelSheetPreview,
        fallbackSheet: ExcelSheet? = null,
        hasHeaderRow: Boolean,
        normalizeDigits: Boolean,
        sourceUriString: String? = null
    ) {
        runBusyWork("Importing sheet '${sheetPreview.name}'...") {
            val imported = runInterruptible(computeDispatcher) {
                if (sourceUriString != null) {
                    repository.importExcelSheetFromUri(
                        uri = Uri.parse(sourceUriString),
                        workbookFileName = workbookFileName,
                        targetPath = sheetPreview.targetPath,
                        sheetName = sheetPreview.name,
                        hasHeaderRow = hasHeaderRow,
                        normalizePersianDigits = normalizeDigits,
                        onProgress = { reportBusyProgress(it) }
                    )
                } else if (fallbackSheet != null) {
                    repository.datasetFromExcelSheet(workbookFileName, fallbackSheet, hasHeaderRow, normalizeDigits)
                } else {
                    SampleDatasets.createEmptyDataset(sheetPreview.name)
                }
            }
            val recent = RecentFileEntry(
                id = sourceUriString?.let { "$it#${sheetPreview.name}" } ?: "ws_${imported.id}",
                displayName = "$workbookFileName [${sheetPreview.name}]",
                sourceType = if (sourceUriString != null) RecentFileSource.DEVICE_URI else RecentFileSource.WORKSPACE,
                uriString = sourceUriString,
                workspaceDatasetId = imported.id,
                formatExtension = workbookFileName.substringAfterLast('.', "xlsx"),
                caseCount = imported.cases.size,
                varCount = imported.variables.size
            )
            switchDataset(
                ds = imported,
                status = "Imported sheet '${sheetPreview.name}' (${imported.cases.size} cases)",
                workspaceSaved = false,
                recordRecent = recent
            )
        }
    }

    fun importFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        bypassLargeFileCheck: Boolean = false
    ) {
        runBusyWork("Opening $fileName...") {
            val uriStr = uri.toString()
            if (!bypassLargeFileCheck) {
                val fileSize = withContext(Dispatchers.IO) { repository.queryUriFileSizeBytes(uri) }
                val estNeed = estimateImportNeedBytes(fileSize ?: 0L, fileName)
                if (shouldWarnLargeImport(fileSize, estNeed)) {
                    openDialog(
                        ActiveDialog.LargeFileWarning(
                            uriString = uriStr,
                            fileName = fileName,
                            fileSizeBytes = fileSize ?: 0L,
                            estimatedNeedBytes = estNeed,
                            availableBudgetBytes = MemoryResourceGuard.safeImportBudgetBytes()
                        )
                    )
                    return@runBusyWork
                }
            }
            val header = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                repository.readHeaderBytesFromUri(uri, 512)
            }
            if (header == null) {
                _uiState.update { it.copy(statusMessage = "Could not read selected file") }
                return@runBusyWork
            }

            // Fast streaming path for Excel (.xlsx) without buffering the whole archive into memory
            if (!SavFileCodec.isSavFile(header, fileName) && ExcelReader.isExcelFile(header, fileName)) {
                val parsed = runInterruptible(computeDispatcher) {
                    runCatching { repository.parseExcelFromUri(uri, fileName) }
                }
                parsed.onSuccess { wb ->
                    if (wb.sheetPreviews.isEmpty() && wb.sheets.isEmpty()) {
                        _uiState.update { it.copy(statusMessage = "No worksheets found in $fileName") }
                    } else {
                        openDialog(ActiveDialog.ExcelImportWizard(wb, uriStr))
                    }
                }.onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Excel parse error: ${err.message}") }
                }
                return@runBusyWork
            }

            if (SavFileCodec.isSavFile(header, fileName)) {
                val bytes = withContext(Dispatchers.IO) { repository.readBytesFromUri(uri) }
                if (bytes == null) {
                    _uiState.update { it.copy(statusMessage = "Could not read selected file") }
                    return@runBusyWork
                }
                val savDs = runInterruptible(computeDispatcher) {
                    repository.tryParseSpssSav(bytes, fileName)
                }
                if (savDs != null) {
                    val recent = RecentFileEntry(
                        id = uriStr,
                        displayName = fileName.ifBlank { savDs.fileName },
                        sourceType = RecentFileSource.DEVICE_URI,
                        uriString = uriStr,
                        workspaceDatasetId = savDs.id,
                        formatExtension = "sav",
                        caseCount = savDs.cases.size,
                        varCount = savDs.variables.size
                    )
                    switchDataset(
                        ds = savDs,
                        status = "Opened .sav file $fileName (${savDs.cases.size} cases)",
                        saveUri = uriStr,
                        saveFormat = DatasetSaveFormat.SPSS_SAV,
                        workspaceSaved = false,
                        recordRecent = recent
                    )
                    return@runBusyWork
                }
            }

            if (fileName.lowercase().endsWith(".json") || header.firstOrNull() == '{'.code.toByte()) {
                val jsonDs = runInterruptible(computeDispatcher) {
                    repository.openStreamForUri(uri)?.use { repository.tryParseStatLabJsonStream(it) }
                        ?: repository.readBytesFromUri(uri)?.let { repository.tryParseStatLabJson(it) }
                }
                if (jsonDs != null) {
                    val recent = RecentFileEntry(
                        id = uriStr,
                        displayName = fileName.ifBlank { jsonDs.fileName },
                        sourceType = RecentFileSource.DEVICE_URI,
                        uriString = uriStr,
                        workspaceDatasetId = jsonDs.id,
                        formatExtension = "json",
                        caseCount = jsonDs.cases.size,
                        varCount = jsonDs.variables.size
                    )
                    switchDataset(
                        ds = jsonDs,
                        status = "Opened $fileName (${jsonDs.cases.size} cases)",
                        saveUri = uriStr,
                        saveFormat = DatasetSaveFormat.STATLAB_JSON,
                        workspaceSaved = false,
                        recordRecent = recent
                    )
                    return@runBusyWork
                }
            }

            // Streaming text preview: peek only first ~24 KB instead of reading the full CSV/TXT file into RAM
            val previewText = withContext(Dispatchers.IO) {
                repository.peekTextFromUri(uri, TextEncodingOption.AUTO)
            }
            if (previewText == null) {
                _uiState.update { it.copy(statusMessage = "Could not read selected file") }
                return@runBusyWork
            }
            openDialog(ActiveDialog.TextImportWizard(previewText, fileName, null, uriStr))
        }
    }

    fun importSyntaxFromUri(uri: Uri) {
        runBusyWork("Opening syntax file...") {
            val txt = withContext(Dispatchers.IO) { repository.readTextFromUri(uri) }
            if (txt != null) {
                _uiState.update {
                    it.copy(
                        syntaxText = txt,
                        activeWindow = WorkspaceWindow.SYNTAX_EDITOR,
                        statusMessage = "Loaded syntax script"
                    )
                }
            } else {
                _uiState.update { it.copy(statusMessage = "Could not read syntax file") }
            }
        }
    }

    // Data Editor Cell & Variable mutations
    fun updateDataCell(rowIndex: Int, varName: String, newValue: String) {
        val ds = _uiState.value.dataset
        if (rowIndex !in ds.cases.indices) return
        val oldValue = ds.cases[rowIndex][varName].orEmpty()
        if (oldValue == newValue) return

        val applyAndCommit: (Dataset) -> Unit = { updated ->
            pushCellUndo(rowIndex, varName, oldValue, newValue)
            _uiState.update { st ->
                st.copy(
                    dataset = updated,
                    allDatasets = listOf(updated),
                    hasUnsavedChanges = true,
                    undoAvailable = undoStack.isNotEmpty(),
                    redoAvailable = redoStack.isNotEmpty(),
                    statusMessage = "Updated $varName at case ${rowIndex + 1}"
                )
            }
        }

        if (ds.cases.size > 15_000) {
            runBusyWork("Updating cell...") {
                val updated = runInterruptible(computeDispatcher) {
                    applySingleCellUpdate(ds, rowIndex, varName, newValue)
                }
                applyAndCommit(updated)
            }
        } else {
            applyAndCommit(applySingleCellUpdate(ds, rowIndex, varName, newValue))
        }
    }

    fun copySelectedCell() {
        val st = _uiState.value
        val ds = st.dataset
        if (st.dataEditorTab != DataEditorTab.DATA_VIEW) return
        val row = st.selectedRow
        val col = st.selectedCol
        if (row !in ds.cases.indices || col !in ds.variables.indices) return
        val varName = ds.variables[col].name
        val value = ds.cases[row][varName].orEmpty()
        runCatching {
            val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("StatLab Cell", value))
        }
        _uiState.update { it.copy(cellClipboard = value, statusMessage = "Copied $varName[${row + 1}]") }
    }

    fun cutSelectedCell() {
        val st = _uiState.value
        val ds = st.dataset
        if (st.dataEditorTab != DataEditorTab.DATA_VIEW) return
        val row = st.selectedRow
        val col = st.selectedCol
        if (row !in ds.cases.indices || col !in ds.variables.indices) return
        val varName = ds.variables[col].name
        val value = ds.cases[row][varName].orEmpty()
        runCatching {
            val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("StatLab Cell", value))
        }
        _uiState.update { it.copy(cellClipboard = value) }
        updateDataCell(row, varName, "")
        _uiState.update { it.copy(statusMessage = "Cut $varName[${row + 1}]") }
    }

    fun pasteToSelectedCell() {
        val st = _uiState.value
        val ds = st.dataset
        if (st.dataEditorTab != DataEditorTab.DATA_VIEW) return
        val row = st.selectedRow
        val col = st.selectedCol
        if (row !in ds.cases.indices || col !in ds.variables.indices) return
        val clipText = st.cellClipboard ?: runCatching {
            val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString()
        }.getOrNull() ?: return
        val varName = ds.variables[col].name
        updateDataCell(row, varName, clipText)
    }

    fun deleteSelectedCase() {
        val st = _uiState.value
        val ds = st.dataset
        if (ds.cases.isEmpty()) return
        val row = st.selectedRow.coerceIn(0, ds.cases.lastIndex)
        val newCases = ArrayList<Map<String, String>>(ds.cases.size - 1).apply {
            for (i in ds.cases.indices) {
                if (i != row) add(ds.cases[i])
            }
        }
        val oldFlags = ds.activeFilterFlags
        val newFlags = if (oldFlags is CompactFilterFlags && oldFlags.isAllTrue()) {
            CompactFilterFlags.allTrue(newCases.size)
        } else {
            val list = ArrayList<Boolean>(newCases.size)
            for (i in ds.cases.indices) {
                if (i != row) list.add(oldFlags.getOrElse(i) { true })
            }
            CompactFilterFlags.fromFlags(list)
        }
        ds.releaseColumnCaches()
        val nextRow = row.coerceAtMost((newCases.size - 1).coerceAtLeast(0))
        updateDataset(ds.copy(cases = newCases, activeFilterFlags = newFlags), "Deleted case #${row + 1}")
        _uiState.update { it.copy(selectedRow = nextRow) }
    }

    fun deleteSelectedVariable() {
        val st = _uiState.value
        val ds = st.dataset
        if (ds.variables.size <= 1) return
        val targetIdx = if (st.dataEditorTab == DataEditorTab.VARIABLE_VIEW) {
            st.selectedRow.coerceIn(0, ds.variables.lastIndex)
        } else {
            st.selectedCol.coerceIn(0, ds.variables.lastIndex)
        }
        val removedVar = ds.variables[targetIdx]
        val newVars = ds.variables.filterIndexed { i, _ -> i != targetIdx }
        val newVarNames = newVars.map { it.name }
        val newIndex = CompactRowMap.buildIndex(newVarNames)
        val newCases = ArrayList<Map<String, String>>(ds.cases.size)
        for (row in ds.cases) {
            val vals = Array(newVarNames.size) { i -> row[newVarNames[i]].orEmpty() }
            newCases.add(CompactRowMap(newIndex, vals))
        }
        ds.releaseColumnCaches()
        val nextWeight = if (ds.weightVariable?.equals(removedVar.name, true) == true) null else ds.weightVariable
        val nextSelRow = if (st.dataEditorTab == DataEditorTab.VARIABLE_VIEW) {
            targetIdx.coerceAtMost((newVars.size - 1).coerceAtLeast(0))
        } else st.selectedRow
        val nextSelCol = if (st.dataEditorTab == DataEditorTab.DATA_VIEW) {
            targetIdx.coerceAtMost((newVars.size - 1).coerceAtLeast(0))
        } else st.selectedCol
        updateDataset(
            ds.copy(variables = newVars, cases = newCases, weightVariable = nextWeight),
            "Deleted variable ${removedVar.name}"
        )
        _uiState.update { it.copy(selectedRow = nextSelRow, selectedCol = nextSelCol) }
    }

    fun addNewCase() {
        val ds = _uiState.value.dataset
        val varNames = ds.variables.map { it.name }
        val colIndex = CompactRowMap.buildIndex(varNames)
        val blankRow: Map<String, String> = CompactRowMap(colIndex, Array(varNames.size) { "" })
        val commit: (List<Map<String, String>>, List<Boolean>) -> Unit = { newCases, newFlags ->
            val targetRow = (newCases.size - 1).coerceAtLeast(0)
            val targetCol = 0.coerceAtMost((ds.variables.size - 1).coerceAtLeast(0))
            updateDataset(ds.copy(cases = newCases, activeFilterFlags = newFlags), "Added case #${newCases.size}")
            _uiState.update { st ->
                st.copy(
                    activeWindow = WorkspaceWindow.DATA_EDITOR,
                    dataEditorTab = DataEditorTab.DATA_VIEW,
                    selectedRow = targetRow,
                    selectedCol = targetCol,
                    gridScrollNonce = st.gridScrollNonce + 1L,
                    editSelectedCellNonce = if (ds.variables.isNotEmpty()) st.editSelectedCellNonce + 1L else st.editSelectedCellNonce
                )
            }
        }
        if (ds.cases.size > 15_000) {
            runBusyWork("Adding case...") {
                val (newCases, newFlags) = runInterruptible(computeDispatcher) {
                    val casesList = ArrayList<Map<String, String>>(ds.cases.size + 1).apply {
                        addAll(ds.cases)
                        add(blankRow)
                    }
                    val flags = (ds.activeFilterFlags as? CompactFilterFlags)?.withAppended(true)
                        ?: CompactFilterFlags.fromFlags(ds.activeFilterFlags + true)
                    casesList to flags
                }
                commit(newCases, newFlags)
            }
        } else {
            val newCases = ds.cases + blankRow
            val newFlags = (ds.activeFilterFlags as? CompactFilterFlags)?.withAppended(true)
                ?: CompactFilterFlags.fromFlags(ds.activeFilterFlags + true)
            commit(newCases, newFlags)
        }
    }

    fun addOrUpdateVariable(index: Int?, variableDef: VariableDef) {
        val ds = _uiState.value.dataset
        val cleanName = variableDef.name.trim().replace(" ", "_")
        if (cleanName.isBlank()) return
        val fixedDef = variableDef.copy(name = cleanName)

        if (index == null || index !in ds.variables.indices) {
            if (ds.variables.any { it.name.equals(cleanName, true) }) return
            val newVars = ds.variables + fixedDef
            updateDataset(ds.copy(variables = newVars), "Added variable $cleanName")
        } else {
            val oldName = ds.variables[index].name
            val newVars = ds.variables.toMutableList().apply { set(index, fixedDef) }
            if (oldName != cleanName) {
                runBusyWork("Renaming variable $oldName...") {
                    val newCases = runInterruptible(computeDispatcher) {
                        val newVarNames = newVars.map { it.name }
                        val newColIndex = CompactRowMap.buildIndex(newVarNames)
                        val oldColIndex = newVarNames.indexOf(cleanName)
                        ds.cases.map { row ->
                            val vals = Array(newVarNames.size) { i ->
                                if (i == oldColIndex) row[oldName] ?: ""
                                else row[newVarNames[i]] ?: ""
                            }
                            CompactRowMap(newColIndex, vals)
                        }
                    }
                    updateDataset(ds.copy(variables = newVars, cases = newCases), "Updated variable $cleanName")
                }
            } else {
                updateDataset(ds.copy(variables = newVars), "Updated variable $cleanName")
            }
        }
    }

    fun updateVariablePartial(index: Int, transform: (VariableDef) -> VariableDef) {
        val ds = _uiState.value.dataset
        if (index !in ds.variables.indices) return
        addOrUpdateVariable(index, transform(ds.variables[index]))
    }

    // Statistical Procedures
    fun runFrequencies(
        varNames: List<String>,
        displayTables: Boolean,
        statsConfig: FrequenciesStatsConfig,
        chartConfig: FrequenciesChartConfig
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Frequencies...") {
            val syntax = buildFrequenciesSyntax(varNames, displayTables, statsConfig, chartConfig)
            val section = runInterruptible(computeDispatcher) {
                StatisticsEngine.runFrequencies(
                    dataset = ds,
                    variableNames = varNames,
                    displayFrequencyTables = displayTables,
                    statsConfig = statsConfig,
                    chartConfig = chartConfig,
                    options = opts,
                    syntaxUsed = syntax
                )
            }
            appendOutputSection(section, "Frequencies completed for ${varNames.joinToString()}")
        }
    }

    fun buildFrequenciesSyntax(
        varNames: List<String>,
        displayTables: Boolean,
        statsConfig: FrequenciesStatsConfig,
        chartConfig: FrequenciesChartConfig
    ): String = buildString {
        append("FREQUENCIES VARIABLES=${varNames.joinToString(" ")}")
        if (!displayTables) append("\n  /FORMAT=NOTABLE")
        val statsTokens = buildList {
            if (statsConfig.mean) add("MEAN")
            if (statsConfig.median) add("MEDIAN")
            if (statsConfig.mode) add("MODE")
            if (statsConfig.stdDev) add("STDDEV")
            if (statsConfig.variance) add("VARIANCE")
            if (statsConfig.minimum) add("MINIMUM")
            if (statsConfig.maximum) add("MAXIMUM")
            if (statsConfig.sum) add("SUM")
            if (statsConfig.range) add("RANGE")
            if (statsConfig.seMean) add("SEMEAN")
            if (statsConfig.skewness) add("SKEWNESS")
            if (statsConfig.kurtosis) add("KURTOSIS")
            if (statsConfig.quartiles) add("QUARTILES")
        }
        if (statsTokens.isNotEmpty()) append("\n  /STATISTICS=${statsTokens.joinToString(" ")}")
        if (statsConfig.customPercentiles.isNotEmpty()) {
            append("\n  /PERCENTILES=${statsConfig.customPercentiles.joinToString(" ")}")
        }
        statsConfig.cutPointsEqualGroups?.let { k ->
            if (k >= 2) append("\n  /NTILES=$k")
        }
        if (statsConfig.valuesAreGroupMidpoints) {
            append("\n  /GROUPED=${varNames.joinToString(" ")}")
        }
        if (statsConfig.createApaStyleTables) {
            append("\n  /STYLE=APA")
        }
        when (chartConfig.type) {
            com.example.engine.FrequenciesChartType.BAR -> append("\n  /BARCHART ${if (chartConfig.usePercentages) "PERCENT" else "FREQ"}")
            com.example.engine.FrequenciesChartType.PIE -> append("\n  /PIECHART ${if (chartConfig.usePercentages) "PERCENT" else "FREQ"}")
            com.example.engine.FrequenciesChartType.HISTOGRAM -> append("\n  /HISTOGRAM${if (chartConfig.showNormalCurve) " NORMAL" else ""}")
            else -> {}
        }
        val orderTok = when (statsConfig.sortOrder) {
            com.example.engine.FreqSortOrder.ASC_VALUE -> "AVALUE"
            com.example.engine.FreqSortOrder.DESC_VALUE -> "DVALUE"
            com.example.engine.FreqSortOrder.ASC_COUNT -> "AFREQ"
            com.example.engine.FreqSortOrder.DESC_COUNT -> "DFREQ"
        }
        append("\n  /ORDER=$orderTok.")
    }

    fun runDescriptives(varNames: List<String>) {
        runDescriptivesAdvanced(varNames, DescriptivesConfig())
    }

    fun runDescriptivesAdvanced(varNames: List<String>, config: DescriptivesConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Descriptives...") {
            val statsTokens = buildList {
                if (config.mean) add("MEAN")
                if (config.stdDev) add("STDDEV")
                if (config.minimum) add("MIN")
                if (config.maximum) add("MAX")
                if (config.variance) add("VARIANCE")
                if (config.range) add("RANGE")
                if (config.sum) add("SUM")
                if (config.seMean) add("SEMEAN")
                if (config.skewness) add("SKEWNESS")
                if (config.kurtosis) add("KURTOSIS")
            }.ifEmpty { listOf("MEAN", "STDDEV") }
            val syntax = buildString {
                append("DESCRIPTIVES VARIABLES=${varNames.joinToString(" ")}")
                if (config.saveZScores) append("\n  /SAVE")
                append("\n  /STATISTICS=${statsTokens.joinToString(" ")}.")
            }
            val res = runInterruptible(computeDispatcher) {
                StatisticsEngine.runDescriptivesAdvanced(ds, varNames, config, opts, syntax)
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Z-score variable(s)") }
            appendOutputSection(res.section, "Descriptives completed")
        }
    }

    fun runCrosstabs(
        rowVar: String,
        colVar: String,
        layerVar: String?,
        cells: CrosstabsCellsConfig
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Crosstabs...") {
            val syntax = buildCrosstabsSyntax(rowVar, colVar, layerVar, cells)
            val section = runInterruptible(computeDispatcher) {
                StatisticsEngine.runCrosstabs(ds, rowVar, colVar, layerVar, cells, opts, syntax)
            }
            appendOutputSection(section, "Crosstabs completed: $rowVar * $colVar")
        }
    }

    fun buildCrosstabsSyntax(rowVar: String, colVar: String, layerVar: String?, cells: CrosstabsCellsConfig): String {
        val tbl = if (layerVar != null) "$rowVar BY $colVar BY $layerVar" else "$rowVar BY $colVar"
        val cellTokens = buildList {
            if (cells.observedCount) add("COUNT")
            if (cells.expectedCount) add("EXPECTED")
            if (cells.rowPercent) add("ROW")
            if (cells.colPercent) add("COLUMN")
            if (cells.totalPercent) add("TOTAL")
            if (cells.residualsUnstd) add("RESID")
            if (cells.residualsStd) add("SRESID")
            if (cells.residualsAdjStd) add("ASRESID")
            if (cells.compareColProps) add("BPROP")
        }.ifEmpty { listOf("COUNT") }
        val statTokens = buildList {
            if (cells.includeChiSquare) add("CHISQ")
            if (cells.includePhiCramer) add("PHI")
            if (cells.includeContingency) add("CC")
            if (cells.includeLambda) add("LAMBDA")
            if (cells.includeUncertaintyCoeff) add("UC")
            if (cells.includeKappa) add("KAPPA")
            if (cells.includeRisk) add("RISK")
            if (cells.includeMcNemar) add("MCNEMAR")
            if (cells.includeCochranMantelHaenszel) add("CMH")
            if (cells.includeGamma) add("GAMMA")
            if (cells.includeSomersD) add("SOMERSD")
            if (cells.includeKendallTauB) add("BTAU")
            if (cells.includeKendallTauC) add("CTAU")
            if (cells.includeSpearman) add("CORR")
            if (cells.includeEta) add("ETA")
        }
        return buildString {
            val fmt = if (cells.suppressTables) "AVALUE NOTABLES" else "AVALUE TABLES"
            append("CROSSTABS\n  /TABLES=$tbl\n  /FORMAT=$fmt\n  /CELLS=${cellTokens.joinToString(" ")}")
            if (statTokens.isNotEmpty()) append("\n  /STATISTICS=${statTokens.joinToString(" ")}")
            if (cells.displayClusteredBarCharts) append("\n  /BARCHART")
            cells.hideSmallCountsLessThan?.let { if (it > 0) append("\n  /HIDESMALL=$it") }
            if (cells.createApaStyleTable) append("\n  /STYLE=APA")
            append(".")
        }
    }

    fun runChartBuilder(
        chartType: ChartType,
        xVar: String?,
        yVar: String?,
        clusterVar: String?,
        statistic: ChartStatistic,
        errorBarType: ErrorBarType,
        title: String,
        subtitle: String,
        footnote: String,
        showNormalCurve: Boolean
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Building ${chartType.label}...") {
            val section = runInterruptible(computeDispatcher) {
                val spec = StatisticsEngine.buildChart(
                    dataset = ds,
                    chartType = chartType,
                    xVarName = xVar,
                    yVarName = yVar,
                    clusterVarName = clusterVar,
                    statistic = statistic,
                    errorBarType = errorBarType,
                    title = title,
                    subtitle = subtitle,
                    footnote = footnote,
                    showNormalCurve = showNormalCurve,
                    options = opts
                )
                val syntax = buildChartSyntax(chartType, xVar, yVar, clusterVar, title)
                val nodes = buildList {
                    add(OutputNode.TitleNode(text = "Graph"))
                    if (opts.viewerShowLog) add(OutputNode.LogNode(syntax = syntax))
                    add(OutputNode.ChartNode(label = spec.title.ifBlank { chartType.label }, chartSpec = spec))
                }
                OutputSection(title = "GGraph: ${chartType.label}", nodes = nodes)
            }
            appendOutputSection(section, "Generated ${chartType.label}")
        }
    }

    fun buildChartSyntax(chartType: ChartType, xVar: String?, yVar: String?, clusterVar: String?, title: String): String {
        val x = xVar ?: "var1"
        val byClause = if (clusterVar != null) "$x BY $clusterVar" else x
        return when (chartType) {
            ChartType.HISTOGRAM -> "GRAPH\n  /HISTOGRAM(NORMAL)=$x\n  /TITLE='$title'."
            ChartType.PIE -> "GRAPH\n  /PIE=COUNT BY $x\n  /TITLE='$title'."
            ChartType.SCATTER -> "GRAPH\n  /SCATTERPLOT(BIVAR)=$x WITH ${yVar ?: x}\n  /TITLE='$title'."
            else -> "GGRAPH\n  /* ${chartType.label} */\n  /GRAPHSPEC SOURCE=INLINE.\nGRAPH /BAR(${if (clusterVar != null) "GROUPED" else "SIMPLE"})=${if (yVar != null) "MEAN($yVar)" else "COUNT"} BY $byClause."
        }
    }

    // Data Transformations
    fun applySortCases(criteria: List<SortCriterion>) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Sorting cases...") {
            val sorted = runInterruptible(computeDispatcher) { StatisticsEngine.sortCases(ds, criteria) }
            updateDataset(sorted, "Sorted cases by ${criteria.joinToString { it.variableName }}")
        }
    }

    fun applySplitFile(config: SplitFileConfig) {
        val origDs = _uiState.value.dataset
        closeDialog()
        runBusyWork("Applying Split File...") {
            val updated = runInterruptible(computeDispatcher) {
                var ds = origDs
                if (config.isActive && config.sortBeforeSplit) {
                    ds = StatisticsEngine.sortCases(ds, config.groupingVars.map { SortCriterion(it, true) })
                }
                ds.copy(splitFileConfig = config)
            }
            updateDataset(updated, if (config.isActive) "Split File ON (${config.groupingVars.joinToString()})" else "Split File OFF")
        }
    }

    fun applySelectCases(config: SelectCasesConfig) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Selecting cases...") {
            val (updated, copied) = runInterruptible(computeDispatcher) {
                StatisticsEngine.applySelectCases(ds, config)
            }
            if (copied != null) {
                switchDataset(copied, "Copied ${copied.cases.size} selected cases to ${copied.name}")
            } else {
                updateDataset(updated, "Select Cases: ${updated.selectedCount()} of ${updated.cases.size} cases active")
            }
        }
    }

    fun applyWeightCases(weightVarName: String?) {
        val ds = _uiState.value.dataset
        closeDialog()
        val cleanVar = weightVarName?.takeIf { ds.getVariable(it) != null }
        updateDataset(
            ds.copy(weightVariable = cleanVar),
            if (cleanVar != null) "Weight Cases ON ($cleanVar)" else "Weight Cases OFF"
        )
    }

    fun applyComputeVariable(
        targetVar: String,
        label: String,
        type: VariableType,
        expression: String,
        ifCondition: String?
    ) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Computing $targetVar...") {
            val updated = runInterruptible(computeDispatcher) {
                StatisticsEngine.computeVariable(ds, targetVar, label, type, expression, ifCondition)
            }
            updateDataset(updated, "Computed variable $targetVar")
        }
    }

    fun applyRecodeVariables(
        srcVars: List<String>,
        targetNames: List<String>,
        targetLabels: List<String>,
        intoDifferent: Boolean,
        rules: List<RecodeRule>,
        copyUnmatched: Boolean,
        convertNumericStrings: Boolean
    ) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Recoding ${srcVars.joinToString()}...") {
            val updated = runInterruptible(computeDispatcher) {
                DataManagementEngine.recodeVariables(
                    dataset = ds,
                    varNames = srcVars,
                    targetVarNames = targetNames,
                    targetVarLabels = targetLabels,
                    intoDifferent = intoDifferent,
                    rules = rules,
                    copyUnmatched = copyUnmatched,
                    convertNumericStrings = convertNumericStrings
                )
            }
            updateDataset(updated, "Recoded ${srcVars.joinToString()}")
        }
    }

    fun applyVisualBinning(
        sourceVar: String,
        newVarName: String,
        newVarLabel: String,
        cutpoints: List<Double>,
        upperIncluded: Boolean,
        labels: List<String>
    ) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Binning $sourceVar...") {
            val updated = runInterruptible(computeDispatcher) {
                StatisticsEngine.applyVisualBinning(ds, sourceVar, newVarName, newVarLabel, cutpoints, upperIncluded, labels)
            }
            updateDataset(updated, "Created binned variable $newVarName")
        }
    }

    fun applyDateBetween(
        date1Var: String,
        date2Var: String,
        unit: String,
        treatment: String,
        resultVar: String,
        resultLabel: String
    ) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Computing date duration...") {
            val updated = runInterruptible(computeDispatcher) {
                StatisticsEngine.computeDateDurationBetween(ds, date1Var, date2Var, unit, treatment, resultVar, resultLabel)
            }
            updateDataset(updated, "Created date duration variable $resultVar")
        }
    }

    fun applyDateAddDuration(
        dateVar: String,
        durationVar: String?,
        durationConst: Double?,
        unit: String,
        isSubtraction: Boolean,
        resultVar: String,
        resultLabel: String
    ) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Adding date duration...") {
            val updated = runInterruptible(computeDispatcher) {
                StatisticsEngine.addDurationToDate(ds, dateVar, durationVar, durationConst, unit, isSubtraction, resultVar, resultLabel)
            }
            updateDataset(updated, "Created date variable $resultVar")
        }
    }

    fun applyDefineDates(varDef: VariableDef, values: List<String>) {
        val ds = _uiState.value.dataset
        closeDialog()
        runBusyWork("Defining date variable ${varDef.name}...") {
            val updated = runInterruptible(computeDispatcher) {
                val newVars = if (ds.variables.any { it.name.equals(varDef.name, true) }) {
                    ds.variables.map { if (it.name.equals(varDef.name, true)) varDef else it }
                } else {
                    ds.variables + varDef
                }
                val newCases = CompactRowMap.updateColumnAcrossCases(
                    cases = ds.cases,
                    variableNames = newVars.map { it.name },
                    targetCol = varDef.name
                ) { idx, _ -> values.getOrElse(idx) { "" } }
                ds.copy(variables = newVars, cases = newCases)
            }
            updateDataset(updated, "Defined date variable ${varDef.name}")
        }
    }

    // -------------------------------------------------------------------------
    // New Inferential, Multivariate, Nonparametric, Survival & Data Procedures
    // -------------------------------------------------------------------------
    fun insertNewVariable() {
        val ds = _uiState.value.dataset
        var idx = ds.variables.size + 1
        while (ds.variables.any { it.name.equals("VAR$idx", true) }) idx++
        val newVar = VariableDef(name = "VAR$idx")
        val newVars = ds.variables + newVar
        updateDataset(ds.copy(variables = newVars), "Inserted variable ${newVar.name}")
        _uiState.update { st ->
            st.copy(
                activeWindow = WorkspaceWindow.DATA_EDITOR,
                dataEditorTab = DataEditorTab.VARIABLE_VIEW,
                selectedRow = (newVars.size - 1).coerceAtLeast(0),
                selectedCol = 0,
                gridScrollNonce = st.gridScrollNonce + 1L
            )
        }
    }

    fun goToCaseVar(caseIndex: Int, varIndex: Int) {
        val ds = _uiState.value.dataset
        val safeRow = caseIndex.coerceIn(0, (ds.cases.size - 1).coerceAtLeast(0))
        val safeCol = varIndex.coerceIn(0, (ds.variables.size - 1).coerceAtLeast(0))
        val targetVarName = ds.variables.getOrNull(safeCol)?.name
        _uiState.update {
            it.copy(
                activeWindow = WorkspaceWindow.DATA_EDITOR,
                dataEditorTab = DataEditorTab.DATA_VIEW,
                selectedRow = safeRow,
                selectedCol = safeCol,
                gridScrollNonce = it.gridScrollNonce + 1L,
                statusMessage = if (targetVarName != null) {
                    "Jumped to Case #${safeRow + 1}, Variable $targetVarName"
                } else {
                    "Jumped to Case #${safeRow + 1}"
                }
            )
        }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            PivotTableBuilder.clearCache()
            _uiState.value.dataset.releaseColumnCaches()
            MemoryResourceGuard.trimRegisteredCaches()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            clearRedoHistory()
            enforceUndoRedoBudget((MemoryResourceGuard.undoBudgetBytes() / 2L).coerceAtLeast(1024L * 1024L))
            _uiState.update { st ->
                st.copy(
                    undoAvailable = undoStack.isNotEmpty(),
                    redoAvailable = redoStack.isNotEmpty()
                )
            }
        }
    }

    fun releaseUnusedResources() {
        clearUndoHistory()
        PivotTableBuilder.clearCache()
        MemoryResourceGuard.trimRegisteredCaches()
        _uiState.update { st ->
            st.dataset.releaseColumnCaches()
            val s = stringsFor(st.options.language)
            val baseMsg = "Freed cached memory (${MemoryResourceGuard.runtimeMemorySummary()})"
            val fullMsg = if (st.outputSections.size > 30) "$baseMsg • ${s.highOutputCountWarning}" else baseMsg
            st.copy(
                allDatasets = listOf(st.dataset),
                undoAvailable = false,
                redoAvailable = false,
                statusMessage = fullMsg
            )
        }
    }

    fun runExplore(config: ExploreUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Explore...") {
            val by = if (config.factorVar != null) " BY ${config.factorVar}" else ""
            val idClause = if (config.labelCasesVar != null) "\n  /ID=${config.labelCasesVar}" else ""
            val plotTokens = buildList {
                when (config.boxplotMode) {
                    com.example.engine.ExploreBoxplotMode.FACTOR_TOGETHER -> add("BOXPLOT")
                    com.example.engine.ExploreBoxplotMode.DEPENDENTS_TOGETHER -> add("BOXPLOT")
                    com.example.engine.ExploreBoxplotMode.NONE -> {}
                }
                if (config.includeStemAndLeaf) add("STEMLEAF")
                if (config.includeHistogram) add("HISTOGRAM")
                if (config.includeNormality) add("NPPLOT")
                when (config.spreadLevelMode) {
                    com.example.engine.ExploreSpreadLevelMode.POWER_ESTIMATION -> add("SPREADLEVEL")
                    com.example.engine.ExploreSpreadLevelMode.TRANSFORMED -> add("SPREADLEVEL(${config.spreadTransform.syntaxKeyword})")
                    com.example.engine.ExploreSpreadLevelMode.UNTRANSFORMED -> add("SPREADLEVEL(1)")
                    com.example.engine.ExploreSpreadLevelMode.NONE -> {}
                }
            }
            val statTokens = buildList {
                if (config.includeDescriptives) add("DESCRIPTIVES")
                if (config.includeMEstimators) add("MESTIMATORS")
                if (config.includeOutliers) add("EXTREME")
                if (config.includePercentiles) add("PERCENTILES")
            }
            val syn = buildString {
                append("EXAMINE VARIABLES=${config.depVars.joinToString(" ")}$by$idClause")
                append("\n  /PLOT ${if (plotTokens.isEmpty()) "NONE" else plotTokens.joinToString(" ")}")
                if (statTokens.isNotEmpty()) append("\n  /STATISTICS ${statTokens.joinToString(" ")}")
                append("\n  /CINTERVAL ${formatCleanDecimal(config.confidenceLevel * 100.0, 1)}.")
            }
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runExplore(
                    dataset = ds,
                    depVarNames = config.depVars,
                    factorVarName = config.factorVar,
                    includeDescriptives = config.includeDescriptives,
                    includeNormality = config.includeNormality,
                    includeStemAndLeaf = config.includeStemAndLeaf,
                    includePlots = config.displayMode != com.example.engine.ExploreDisplayMode.STATISTICS,
                    confidenceLevel = config.confidenceLevel,
                    includeMEstimators = config.includeMEstimators,
                    includeOutliers = config.includeOutliers,
                    labelCasesVar = config.labelCasesVar,
                    displayMode = config.displayMode,
                    includePercentiles = config.includePercentiles,
                    boxplotMode = config.boxplotMode,
                    includeHistogram = config.includeHistogram,
                    spreadLevelMode = config.spreadLevelMode,
                    spreadTransform = config.spreadTransform,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Explore completed")
        }
    }

    fun runProbabilityPlots(vars: List<String>, isQQ: Boolean) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Generating Probability Plots...") {
            val syn = "PPLOT /VARIABLES=${vars.joinToString(" ")} /TYPE=${if (isQQ) "Q-Q" else "P-P"} /DIST=NORMAL."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runProbabilityPlots(ds, vars, isQQ, opts, syn)
            }
            appendOutputSection(sec, "Probability plots completed")
        }
    }

    fun runOneSampleTTest(
        vars: List<String>,
        testVal: Double,
        ciLevel: Double,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running One-Sample T Test...") {
            val syn = "T-TEST /TESTVAL=$testVal /VARIABLES=${vars.joinToString(" ")} /CRITERIA=CI(${String.format(java.util.Locale.US, "%.3f", ciLevel)})."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runOneSampleTTest(
                    dataset = ds,
                    testVars = vars,
                    testValue = testVal,
                    confidenceLevel = ciLevel,
                    includeEffectSizes = includeEffectSizes,
                    excludeListwise = excludeListwise,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "One-Sample T Test completed")
        }
    }

    fun runIndependentSamplesTTest(
        vars: List<String>,
        groupVar: String,
        g1: String,
        g2: String,
        cutPoint: Double?,
        confidenceLevel: Double? = null,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Independent-Samples T Test...") {
            val gStr = if (cutPoint != null) "$groupVar($cutPoint)" else "$groupVar($g1 $g2)"
            val syn = "T-TEST GROUPS=$gStr /VARIABLES=${vars.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runIndependentSamplesTTest(
                    dataset = ds,
                    testVars = vars,
                    groupVarName = groupVar,
                    group1Val = g1,
                    group2Val = g2,
                    cutPoint = cutPoint,
                    confidenceLevel = confidenceLevel,
                    includeEffectSizes = includeEffectSizes,
                    excludeListwise = excludeListwise,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Independent-Samples T Test completed")
        }
    }

    fun runPairedSamplesTTest(
        pairs: List<Pair<String, String>>,
        confidenceLevel: Double? = null,
        includeEffectSizes: Boolean = true,
        excludeListwise: Boolean? = null,
        effectSizeStandardizer: PairedEffectSizeStandardizer = PairedEffectSizeStandardizer.SD_DIFFERENCE
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Paired-Samples T Test...") {
            val esClause = if (includeEffectSizes) "\n  /ES DISPLAY(TRUE) STANDARDIZER(${effectSizeStandardizer.name})" else ""
            val syn = "T-TEST PAIRS=${pairs.joinToString(" ") { it.first }} WITH ${pairs.joinToString(" ") { it.second }} (PAIRED)$esClause."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runPairedSamplesTTest(
                    dataset = ds,
                    pairs = pairs,
                    confidenceLevel = confidenceLevel,
                    includeEffectSizes = includeEffectSizes,
                    excludeListwise = excludeListwise,
                    effectSizeStandardizer = effectSizeStandardizer,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Paired-Samples T Test completed")
        }
    }

    fun runOneWayAnova(
        depVars: List<String>,
        factorVar: String,
        desc: Boolean,
        homog: Boolean,
        welch: Boolean,
        postHoc: Set<PostHocMethod>,
        confidenceLevel: Double? = null,
        includeBrownForsythe: Boolean = false,
        includeMeansPlot: Boolean = false,
        contrastCoeffs: List<Double> = emptyList(),
        includeEffectSize: Boolean = true,
        excludeListwise: Boolean? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running One-Way ANOVA...") {
            val syn = "ONEWAY ${depVars.joinToString(" ")} BY $factorVar."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runOneWayAnova(
                    dataset = ds,
                    dependentVars = depVars,
                    factorVarName = factorVar,
                    includeDescriptives = desc,
                    includeHomogeneity = homog,
                    includeWelch = welch,
                    postHocMethods = postHoc,
                    confidenceLevel = confidenceLevel,
                    includeBrownForsythe = includeBrownForsythe,
                    includeMeansPlot = includeMeansPlot,
                    contrastCoeffs = contrastCoeffs,
                    includeEffectSize = includeEffectSize,
                    excludeListwise = excludeListwise,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "One-Way ANOVA completed")
        }
    }

    fun runCompareMeansSubgroups(config: MeansSubgroupsUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Means...") {
            val stats = buildList {
                if (config.includeAnova || config.includeLinearity) add("ANOVA")
                if (config.includeLinearity) add("LINEARITY")
            }
            val statLine = if (stats.isNotEmpty()) "\n  /STATISTICS=${stats.joinToString(" ")}" else ""
            val layer2 = config.secondGroupVar?.takeIf { it.isNotBlank() }?.let { " BY $it" }.orEmpty()
            val cells = config.selectedStats.ifEmpty { setOf("MEAN", "N", "STDDEV") }.joinToString(" ")
            val syn = "MEANS TABLES=${config.depVars.joinToString(" ")} BY ${config.groupVar}$layer2\n  /CELLS=$cells$statLine."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runCompareMeansSubgroups(
                    dataset = ds,
                    depVarNames = config.depVars,
                    groupVarName = config.groupVar,
                    alpha = config.alpha,
                    includeAnova = config.includeAnova,
                    includeLinearity = config.includeLinearity,
                    options = opts,
                    syntaxUsed = syn,
                    secondGroupVarName = config.secondGroupVar,
                    selectedStats = config.selectedStats
                )
            }
            appendOutputSection(sec, "Means comparison completed")
        }
    }

    fun runGlmUnivariate(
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
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running GLM Univariate (Factorial ANOVA / ANCOVA)...") {
            val byClause = if (fixedFactors.isNotEmpty()) " BY ${fixedFactors.joinToString(" ")}" else ""
            val withClause = if (covariates.isNotEmpty()) " WITH ${covariates.joinToString(" ")}" else ""
            val syn = "UNIANOVA $depVar$byClause$withClause\n  /METHOD=SSTYPE(3)\n  /CRITERIA=ALPHA(${String.format(java.util.Locale.US, "%.3f", alpha)})."
            val sec = runInterruptible(computeDispatcher) {
                PsychStatsAdvancedEngine.runGlmUnivariate(
                    dataset = ds,
                    depVarName = depVar,
                    fixedFactorNames = fixedFactors,
                    covariateNames = covariates,
                    alpha = alpha,
                    includeDescriptives = includeDescriptives,
                    includeHomogeneity = includeHomogeneity,
                    includeEffectSize = includeEffectSize,
                    includeObservedPower = includeObservedPower,
                    includeParameterEstimates = includeParameterEstimates,
                    includeEmMeans = includeEmMeans,
                    postHocMethods = postHocMethods,
                    includeProfilePlot = includeProfilePlot,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "GLM Univariate completed")
        }
    }

    fun runGlmMultivariate(config: GlmMultivariateUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running GLM MANOVA / MANCOVA...") {
            val byClause = if (config.fixedFactors.isNotEmpty()) " BY ${config.fixedFactors.joinToString(" ")}" else ""
            val withClause = if (config.covariates.isNotEmpty()) " WITH ${config.covariates.joinToString(" ")}" else ""
            val printToks = buildList {
                if (config.includeDescriptives) add("DESCRIPTIVE")
                if (config.includeEffectSize) add("ETASQ")
                if (config.includeObservedPower) add("OPOWER")
                if (config.includeHomogeneity) add("HOMOGENEITY")
                if (config.includeParameterEstimates) add("PARAMETER")
            }.joinToString(" ")
            val emLine = if (config.includeEmMeans && config.fixedFactors.isNotEmpty()) {
                "\n  /EMMEANS=TABLES(${config.fixedFactors.first()}) COMPARE ADJ(BONFERRONI)"
            } else ""
            val syn = "GLM ${config.depVars.joinToString(" ")}$byClause$withClause\n  /METHOD=SSTYPE(3)\n  /PRINT=$printToks$emLine\n  /CRITERIA=ALPHA(${formatCleanDecimal(config.alpha, 3)})."
            val sec = runInterruptible(computeDispatcher) {
                ClusterAndGlmEngine.runGlmMultivariate(
                    dataset = ds,
                    depVars = config.depVars,
                    fixedFactors = config.fixedFactors,
                    covariates = config.covariates,
                    alpha = config.alpha,
                    includeDescriptives = config.includeDescriptives,
                    includeEffectSize = config.includeEffectSize,
                    includeObservedPower = config.includeObservedPower,
                    includeHomogeneity = config.includeHomogeneity,
                    includeParameterEstimates = config.includeParameterEstimates,
                    includeEmMeans = config.includeEmMeans,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "GLM Multivariate completed")
        }
    }

    fun runRepeatedMeasuresAnova(config: RepeatedMeasuresUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Repeated Measures ANOVA...") {
            val byClause = config.betweenFactorName?.takeIf { it.isNotBlank() }?.let { " BY $it" }.orEmpty()
            val withClause = if (config.covariateNames.isNotEmpty()) " WITH ${config.covariateNames.joinToString(" ")}" else ""
            val ws2 = config.secondWithinFactorName?.takeIf { it.isNotBlank() && config.secondWithinLevels >= 2 }
                ?.let { "${it}(${config.secondWithinLevels}) " }.orEmpty()
            val ws1Levels = if (ws2.isNotEmpty() && config.secondWithinLevels >= 2) {
                (config.withinVars.size / config.secondWithinLevels).coerceAtLeast(2)
            } else config.withinVars.size
            val syn = "GLM ${config.withinVars.joinToString(" ")}$byClause$withClause\n  /WSFACTOR=${config.withinFactorName} $ws1Levels $ws2 Polynomial\n  /CRITERIA=ALPHA(${formatCleanDecimal(config.alpha, 3)})."
            val sec = runInterruptible(computeDispatcher) {
                ClusterAndGlmEngine.runRepeatedMeasuresAnova(
                    dataset = ds,
                    withinFactorName = config.withinFactorName,
                    withinVars = config.withinVars,
                    betweenFactorName = config.betweenFactorName,
                    alpha = config.alpha,
                    includeDescriptives = config.includeDescriptives,
                    includeEffectSize = config.includeEffectSize,
                    includeObservedPower = config.includeObservedPower,
                    includePairwiseBonferroni = config.includePairwiseBonferroni,
                    options = opts,
                    syntaxUsed = syn,
                    secondWithinFactorName = config.secondWithinFactorName,
                    secondWithinLevels = config.secondWithinLevels,
                    covariateNames = config.covariateNames,
                    includeWithinContrasts = config.includeWithinContrasts
                )
            }
            appendOutputSection(sec, "Repeated Measures ANOVA completed")
        }
    }

    fun runBivariateCorrelation(config: BivariateCorrUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Computing Correlations...") {
            val coefToks = config.coefficients.joinToString(" ") { it.name }
            val withClause = if (config.withVars.isNotEmpty()) " WITH ${config.withVars.joinToString(" ")}" else ""
            val syn = buildString {
                append("CORRELATIONS /VARIABLES=${config.vars.joinToString(" ")}$withClause")
                if (coefToks.isNotBlank()) append("\n  /PRINT=${if (config.twoTailed) "TWOTAIL" else "ONETAIL"} ${if (config.flagSignificant) "SIG" else "NOSIG"} $coefToks")
                if (config.showLowerTriangleOnly) append(" LOWER")
                if (!config.showDiagonal) append(" NODIAG")
                if (config.estimateConfidenceIntervals) append("\n  /CI CILEVEL(${formatCleanDecimal(config.ciLevel * 100.0, 1)})")
                append(".")
            }
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runBivariateCorrelation(
                    dataset = ds,
                    varNames = config.vars,
                    coefficients = config.coefficients,
                    twoTailed = config.twoTailed,
                    flagSignificant = config.flagSignificant,
                    alpha = config.alpha,
                    excludeListwise = config.excludeListwise,
                    includeDescriptives = config.includeDescriptives,
                    includeCovariances = config.includeCovariances,
                    showLowerTriangleOnly = config.showLowerTriangleOnly,
                    showDiagonal = config.showDiagonal,
                    estimateConfidenceIntervals = config.estimateConfidenceIntervals,
                    ciLevel = config.ciLevel,
                    pearsonBiasAdjustment = config.pearsonBiasAdjustment,
                    spearmanCiMethod = config.spearmanCiMethod,
                    options = opts,
                    syntaxUsed = syn,
                    withVarNames = config.withVars
                )
            }
            appendOutputSection(sec, "Bivariate Correlation completed")
        }
    }

    fun runPartialCorrelation(
        vars: List<String>,
        controls: List<String>,
        twoTailed: Boolean,
        alpha: Double? = null,
        includeDescriptives: Boolean = false,
        includeZeroOrder: Boolean = false
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Computing Partial Correlations...") {
            val syn = "PARTIAL CORR /VARIABLES=${vars.joinToString(" ")} BY ${controls.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runPartialCorrelation(
                    dataset = ds,
                    varNames = vars,
                    controlVarNames = controls,
                    twoTailed = twoTailed,
                    alpha = alpha,
                    includeDescriptives = includeDescriptives,
                    includeZeroOrder = includeZeroOrder,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Partial Correlation completed")
        }
    }

    fun runLinearRegression(config: LinearRegressionUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Fitting Linear Regression...") {
            val sc = config.saveConfig
            val saveTokens = buildList {
                if (sc.saveUnstdPred) add("PRED")
                if (sc.saveStdPred) add("ZPRED")
                if (sc.saveAdjPred) add("ADJPRED")
                if (sc.saveSeMeanPred) add("SEPRED")
                if (sc.saveUnstdResid) add("RESID")
                if (sc.saveStdResid) add("ZRESID")
                if (sc.saveStudentizedResid) add("SRESID")
                if (sc.saveDeletedResid) add("DRESID")
                if (sc.saveStudDeletedResid) add("SDRESID")
                if (sc.saveMahalanobis) add("MAHAL")
                if (sc.saveCooks) add("COOK")
                if (sc.saveLeverage) add("LEVER")
                if (sc.saveDfBeta) add("DFBETA")
                if (sc.saveSdfBeta) add("SDBETA")
                if (sc.saveDfFit) add("DFFIT")
                if (sc.saveSdfFit) add("SDFIT")
            }
            val statTokens = buildList {
                if (config.includeEstimates) add("COEFF")
                if (config.ci) add("CI(${formatCleanDecimal(config.confidenceLevel * 100.0, 1)})")
                if (config.includeCovarianceMatrix) add("BCOV")
                if (config.includeModelFit) add("R")
                add("ANOVA")
                if (config.r2Change) add("CHANGE")
                if (config.includePartPartial) add("ZPP")
                if (config.vif) add("TOL")
                if (config.includeCollinearityDiagnostics) add("COLLIN")
            }
            val syn = buildString {
                append("REGRESSION")
                if (config.includeDescriptives) append("\n  /DESCRIPTIVES MEAN STDDEV CORR SIG N")
                append("\n  /MISSING ${config.missingMode}")
                append("\n  /STATISTICS ${statTokens.joinToString(" ")}")
                append("\n  /CRITERIA=PIN(${config.entryAlpha}) POUT(${config.removalAlpha})")
                if (!config.includeConstant) append("\n  /NOORIGIN")
                append("\n  /DEPENDENT ${config.depVar}")
                config.blocks.filter { it.isNotEmpty() }.forEach { blk ->
                    append("\n  /METHOD=${config.method.name} ${blk.joinToString(" ")}")
                }
                if (config.dw || config.includeCasewiseOutliers) append("\n  /RESIDUALS=${if (config.dw) "DURBIN " else ""}${if (config.includeHistPlot) "HISTOGRAM(ZRESID) " else ""}${if (config.includeNormalPpPlot) "NORMPROB(ZRESID)" else ""}".trim())
                if (config.includeScatterZresidZpred) append("\n  /SCATTERPLOT=(*ZRESID ,*ZPRED)")
                if (saveTokens.isNotEmpty()) append("\n  /SAVE ${saveTokens.joinToString(" ")}")
                append(".")
            }
            val res = runInterruptible(computeDispatcher) {
                MultivariateAndRegressionEngine.runLinearRegressionWithSave(
                    dataset = ds,
                    depVarName = config.depVar,
                    blocks = config.blocks,
                    method = config.method,
                    includeCollinearity = config.vif,
                    includeDurbinWatson = config.dw,
                    includeR2Change = config.r2Change,
                    includeConfidenceIntervals = config.ci,
                    entryAlpha = config.entryAlpha,
                    removalAlpha = config.removalAlpha,
                    confidenceLevel = config.confidenceLevel,
                    includeConstant = config.includeConstant,
                    includeDescriptives = config.includeDescriptives,
                    includePartPartial = config.includePartPartial,
                    includeResidualPlots = config.includeScatterZresidZpred || config.includeHistPlot || config.includeNormalPpPlot,
                    includeCasewiseOutliers = config.includeCasewiseOutliers,
                    missingMode = config.missingMode,
                    saveConfig = config.saveConfig,
                    caseLabelsVar = config.caseLabelsVar,
                    includeModelFit = config.includeModelFit,
                    includeEstimates = config.includeEstimates,
                    includeCovarianceMatrix = config.includeCovarianceMatrix,
                    includeCollinearityDiagnostics = config.includeCollinearityDiagnostics,
                    includeScatterZresidZpred = config.includeScatterZresidZpred,
                    includeHistPlot = config.includeHistPlot,
                    includeNormalPpPlot = config.includeNormalPpPlot,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved regression variables") }
            appendOutputSection(res.section, "Linear Regression completed")
        }
    }

    fun runBinaryLogistic(config: BinaryLogisticUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Fitting Binary Logistic Regression...") {
            val catPart = if (config.categoricals.isNotEmpty()) {
                val cType = if (config.deviationContrast) "DEVIATION" else "INDICATOR"
                val ref = if (config.referenceFirst) "(first)" else "(last)"
                "\n  /CATEGORICAL=${config.categoricals.joinToString(" ")}\n  /CONTRAST (${config.categoricals.first()})=$cType$ref"
            } else ""
            val selPart = if (!config.selectionVarName.isNullOrBlank() && !config.selectionValue.isNullOrBlank()) {
                "\n  /SELECT=${config.selectionVarName} EQ ${config.selectionValue}"
            } else ""
            val syn = "LOGISTIC REGRESSION VARIABLES ${config.depVar}$selPart\n  /METHOD=${config.method.syntaxKeyword} ${config.covariates.joinToString(" ")}$catPart\n  /CRITERIA=PIN(${config.entryAlpha}) POUT(${config.removalAlpha}) CUT(${config.cutoff})."
            val res = runInterruptible(computeDispatcher) {
                PsychStatsAdvancedEngine.runBinaryLogisticRegression(
                    dataset = ds,
                    depVarName = config.depVar,
                    covariateNames = config.covariates,
                    categoricalNames = config.categoricals,
                    method = config.method,
                    entryAlpha = config.entryAlpha,
                    removalAlpha = config.removalAlpha,
                    cutoff = config.cutoff,
                    confidenceLevel = config.confidenceLevel,
                    includeHosmerLemeshow = config.includeHosmerLemeshow,
                    savePredProb = config.savePredProb,
                    savePredGroup = config.savePredGroup,
                    options = opts,
                    syntaxUsed = syn,
                    deviationContrast = config.deviationContrast,
                    referenceFirst = config.referenceFirst,
                    selectionVarName = config.selectionVarName,
                    selectionValue = config.selectionValue,
                    includeCorrelationsOfEstimates = config.includeCorrelationsOfEstimates,
                    includeCasewiseResiduals = config.includeCasewiseResiduals,
                    outlierStdCut = config.outlierStdCut,
                    includeClassificationPlot = config.includeClassificationPlot,
                    saveResiduals = config.saveResiduals
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Logistic predictions") }
            appendOutputSection(res.section, "Binary Logistic Regression completed")
        }
    }

    fun runDiscriminantAnalysis(config: DiscriminantAnalysisUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Discriminant Function Analysis...") {
            val rangeStr = if (config.groupMin != null && config.groupMax != null) "(${config.groupMin.toInt()} ${config.groupMax.toInt()})" else "(1 3)"
            val selPart = if (!config.selectionVarName.isNullOrBlank() && !config.selectionValue.isNullOrBlank()) {
                "\n  /SELECT=${config.selectionVarName}(${config.selectionValue})"
            } else ""
            val methodPart = if (config.useStepwiseWilks) "\n  /METHOD=WILKS /FIN=${config.fEntry} /FOUT=${config.fRemoval}" else ""
            val syn = "DISCRIMINANT\n  /GROUPS=${config.groupVar}$rangeStr$selPart\n  /VARIABLES=${config.indepVars.joinToString(" ")}$methodPart\n  /PRIORS=${if (config.priorsEqual) "EQUAL" else "SIZE"}."
            val res = runInterruptible(computeDispatcher) {
                PsychStatsAdvancedEngine.runDiscriminantAnalysis(
                    dataset = ds,
                    groupVarName = config.groupVar,
                    groupMin = config.groupMin,
                    groupMax = config.groupMax,
                    independentVars = config.indepVars,
                    priorsEqual = config.priorsEqual,
                    includeDescriptives = config.includeDescriptives,
                    includeAnova = config.includeAnova,
                    includeBoxM = config.includeBoxM,
                    includeStructureMatrix = config.includeStructureMatrix,
                    includeFisherCoeffs = config.includeFisherCoeffs,
                    leaveOneOutCrossVal = config.leaveOneOutCrossVal,
                    saveDiscScores = config.saveDiscScores,
                    savePredGroup = config.savePredGroup,
                    alpha = config.alpha,
                    options = opts,
                    syntaxUsed = syn,
                    useStepwiseWilks = config.useStepwiseWilks,
                    fEntry = config.fEntry,
                    fRemoval = config.fRemoval,
                    selectionVarName = config.selectionVarName,
                    selectionValue = config.selectionValue,
                    includeUnstandardizedCoeffs = config.includeUnstandardizedCoeffs,
                    includeSeparateGroupCov = config.includeSeparateGroupCov,
                    includeCasewiseStats = config.includeCasewiseStats,
                    includeCombinedPlot = config.includeCombinedPlot
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Discriminant scores/class") }
            appendOutputSection(res.section, "Discriminant Analysis completed")
        }
    }

    fun runMediationSobel(xVar: String, mVar: String, yVar: String, confidenceLevel: Double? = null) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Mediation & Sobel Path Analysis...") {
            val syn = "* Mediation Path: $xVar -> $mVar -> $yVar."
            val sec = runInterruptible(computeDispatcher) {
                MultivariateAndRegressionEngine.runMediationPathAnalysis(
                    dataset = ds,
                    xVarName = xVar,
                    mVarName = mVar,
                    yVarName = yVar,
                    confidenceLevel = confidenceLevel,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Mediation & Path Analysis completed")
        }
    }

    fun runNonlinearRegression(
        depVar: String,
        indepVar: String,
        preset: NonlinearPreset,
        initialParams: DoubleArray,
        confidenceLevel: Double? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Fitting Nonlinear Model...") {
            val syn = "NLR $depVar WITH $indepVar /* ${preset.label} */."
            val sec = runInterruptible(computeDispatcher) {
                MultivariateAndRegressionEngine.runNonlinearRegression(
                    dataset = ds,
                    depVarName = depVar,
                    indepVarName = indepVar,
                    preset = preset,
                    initialParams = initialParams,
                    confidenceLevel = confidenceLevel,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Nonlinear Regression completed")
        }
    }

    fun runKMeansCluster(vars: List<String>, k: Int, maxIter: Int, showAnova: Boolean, showMember: Boolean, saveVar: Boolean) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running K-Means Cluster...") {
            val syn = "QUICK CLUSTER ${vars.joinToString(" ")} /CRITERIA=CLUSTER($k) MXITER($maxIter)."
            val res = runInterruptible(computeDispatcher) {
                ClusterAndGlmEngine.runKMeansCluster(ds, vars, k, maxIter, showAnova, showMember, saveVar, opts, syn)
            }
            res.updatedDataset?.let { updateDataset(it) }
            appendOutputSection(res.section, "K-Means Cluster completed ($k clusters)")
        }
    }

    fun runTwoStepCluster(contVars: List<String>, catVars: List<String>, dist: TwoStepDistance, crit: TwoStepCriterion, auto: Boolean, maxC: Int, fixedC: Int, saveVar: Boolean) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running TwoStep Cluster...") {
            val syn = "TWOSTEP CLUSTER /CONTINUOUS=${contVars.joinToString(" ")} /CATEGORICAL=${catVars.joinToString(" ")}."
            val res = runInterruptible(computeDispatcher) {
                ClusterAndGlmEngine.runTwoStepCluster(ds, contVars, catVars, dist, crit, auto, maxC, fixedC, saveVar, opts, syn)
            }
            res.updatedDataset?.let { updateDataset(it) }
            appendOutputSection(res.section, "TwoStep Cluster completed")
        }
    }

    fun runFactorAnalysis(config: FactorAnalysisUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Factor Analysis...") {
            val printTokens = buildList {
                if (config.includeDescriptives) add("UNIVARIATE")
                add("INITIAL")
                if (config.includeCorrCoefficients) add("CORRELATION")
                if (config.includeCorrSigLevels) add("SIG")
                if (config.includeDeterminant) add("DET")
                if (config.includeKmoBartlett) add("KMO")
                if (config.includeInverse) add("INV")
                if (config.includeReproduced) add("REPR")
                if (config.includeAntiImage) add("AIC")
                if (config.includeUnrotatedSolution) add("EXTRACTION")
                if (config.rotation != FactorRotation.NONE) add("ROTATION")
                if (config.displayFactorScoreMatrix) add("FSCORE")
            }
            val syn = buildString {
                append("FACTOR /VARIABLES ${config.vars.joinToString(" ")}")
                if (!config.selectionVar.isNullOrBlank() && !config.selectionValue.isNullOrBlank()) {
                    append("\n  /SELECT=${config.selectionVar}(${config.selectionValue})")
                }
                append("\n  /MISSING ${config.missingMode.syntaxKeyword}")
                append("\n  /ANALYSIS ${config.vars.joinToString(" ")}")
                append("\n  /PRINT ${printTokens.joinToString(" ")}")
                val crit = config.fixedFactors?.let { "FACTORS($it)" } ?: "MINEIGEN(${config.eigenCutoff})"
                append("\n  /CRITERIA $crit ITERATE(${config.maxExtractionIterations})")
                append("\n  /EXTRACTION ${config.extractionMethod.syntaxKeyword}")
                if (config.analyzeMatrix == com.example.engine.FactorAnalyzeMatrix.COVARIANCE) append("\n  /METHOD=COVARIANCE")
                val rotTok = when (config.rotation) {
                    FactorRotation.NONE -> "NOROTATE"
                    FactorRotation.OBLIMIN -> "OBLIMIN(${config.obliminDelta})"
                    FactorRotation.PROMAX -> "PROMAX(${config.promaxKappa})"
                    else -> config.rotation.name
                }
                append("\n  /ROTATION $rotTok")
                if (config.includeScreePlot || config.includeLoadingPlot) {
                    val plots = buildList {
                        if (config.includeScreePlot) add("EIGEN")
                        if (config.includeLoadingPlot) add("ROTATION")
                    }
                    append("\n  /PLOT ${plots.joinToString(" ")}")
                }
                if (config.saveFactorScores) append("\n  /SAVE ${config.scoreMethod.syntaxKeyword}(ALL)")
                append(".")
            }
            val res = runInterruptible(computeDispatcher) {
                MultivariateAndRegressionEngine.runFactorAnalysisWithSave(
                    dataset = ds,
                    varNames = config.vars,
                    fixedFactors = config.fixedFactors,
                    rotation = config.rotation,
                    suppressBelow = config.suppressBelow,
                    sortBySize = config.sortBySize,
                    includeScreePlot = config.includeScreePlot,
                    includeDescriptives = config.includeDescriptives,
                    includeKmoBartlett = config.includeKmoBartlett,
                    eigenCutoff = config.eigenCutoff,
                    saveFactorScores = config.saveFactorScores,
                    extractionMethod = config.extractionMethod,
                    analyzeMatrix = config.analyzeMatrix,
                    includeUnrotatedSolution = config.includeUnrotatedSolution,
                    maxExtractionIterations = config.maxExtractionIterations,
                    obliminDelta = config.obliminDelta,
                    promaxKappa = config.promaxKappa,
                    maxRotationIterations = config.maxRotationIterations,
                    applyKaiserNormalization = config.applyKaiserNormalization,
                    includeLoadingPlot = config.includeLoadingPlot,
                    includeCorrCoefficients = config.includeCorrCoefficients,
                    includeCorrSigLevels = config.includeCorrSigLevels,
                    includeDeterminant = config.includeDeterminant,
                    includeInverse = config.includeInverse,
                    includeReproduced = config.includeReproduced,
                    includeAntiImage = config.includeAntiImage,
                    scoreMethod = config.scoreMethod,
                    displayFactorScoreMatrix = config.displayFactorScoreMatrix,
                    missingMode = config.missingMode,
                    selectionVar = config.selectionVar,
                    selectionValue = config.selectionValue,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Factor Score variable(s)") }
            appendOutputSection(res.section, "Factor Analysis completed")
        }
    }

    fun runReliabilityAnalysis(config: ReliabilityUiConfig) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Computing Reliability Analysis...") {
            val scaleTxt = if (config.scaleLabel.isBlank()) "ALL VARIABLES" else "'${config.scaleLabel.trim()}'"
            val statTokens = buildList {
                if (config.descriptivesItem) add("DESCRIPTIVES")
                if (config.descriptivesScale) add("SCALE")
                if (config.interItemCorr) add("CORR")
                if (config.interItemCovariances) add("COV")
                if (config.hotellingT2) add("HOTELLING")
                if (config.tukeyAdditivity) add("TUKEY")
                when (config.anovaMode) {
                    com.example.engine.ReliabilityAnovaMode.F_TEST -> add("ANOVA")
                    com.example.engine.ReliabilityAnovaMode.FRIEDMAN -> add("FRIEDMAN")
                    com.example.engine.ReliabilityAnovaMode.COCHRAN_Q -> add("COCHRAN")
                    com.example.engine.ReliabilityAnovaMode.NONE -> {}
                }
            }
            val sumTokens = buildList {
                if (config.summaryMeans) add("MEANS")
                if (config.summaryVariances) add("VARIANCE")
                if (config.summaryCovariances) add("COV")
                if (config.summaryCorrelations) add("CORR")
                if (config.scaleIfDeleted) add("TOTAL")
            }
            val syn = buildString {
                append("RELIABILITY /VARIABLES=${config.items.joinToString(" ")}")
                append("\n  /SCALE($scaleTxt) ALL")
                append("\n  /MODEL=${config.model.name}")
                if (statTokens.isNotEmpty()) append("\n  /STATISTICS=${statTokens.joinToString(" ")}")
                if (sumTokens.isNotEmpty()) append("\n  /SUMMARY=${sumTokens.joinToString(" ")}")
                if (config.includeIcc) {
                    append("\n  /ICC=MODEL(${config.iccModel.name}) TYPE(${config.iccType.name}) CIN(${formatCleanDecimal((1.0 - config.alpha) * 100.0, 1)}) TESTVAL(${config.iccTestValue})")
                }
                append(".")
            }
            val sec = runInterruptible(computeDispatcher) {
                InferentialAndScaleEngine.runReliability(
                    dataset = ds,
                    itemNames = config.items,
                    model = config.model,
                    scaleIfDeleted = config.scaleIfDeleted,
                    interItemCorr = config.interItemCorr,
                    summaryItemStats = config.summaryMeans || config.summaryVariances || config.summaryCovariances || config.summaryCorrelations,
                    alpha = config.alpha,
                    includeIcc = config.includeIcc,
                    includeAnovaTable = config.anovaMode != com.example.engine.ReliabilityAnovaMode.NONE,
                    scaleLabel = config.scaleLabel,
                    descriptivesItem = config.descriptivesItem,
                    descriptivesScale = config.descriptivesScale,
                    interItemCovariances = config.interItemCovariances,
                    summaryMeans = config.summaryMeans,
                    summaryVariances = config.summaryVariances,
                    summaryCovariances = config.summaryCovariances,
                    summaryCorrelations = config.summaryCorrelations,
                    anovaMode = config.anovaMode,
                    hotellingT2 = config.hotellingT2,
                    tukeyAdditivity = config.tukeyAdditivity,
                    iccModel = config.iccModel,
                    iccType = config.iccType,
                    iccTestValue = config.iccTestValue,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Reliability Analysis completed")
        }
    }

    fun runNpChiSquare(
        vars: List<String>,
        expectedCustom: Map<String, Double> = emptyMap(),
        alpha: Double? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Chi-Square Test...") {
            val expLine = if (expectedCustom.isEmpty()) "/EXPECTED=EQUAL"
            else "/EXPECTED=${expectedCustom.entries.joinToString(" ") { "${it.key}=${it.value}" }}"
            val syn = "NPAR TESTS /CHISQUARE=${vars.joinToString(" ")} $expLine."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runChiSquareGoodnessOfFit(
                    dataset = ds,
                    varNames = vars,
                    expectedCustom = expectedCustom,
                    alpha = alpha,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Chi-Square Test completed")
        }
    }

    fun runNpBinomial(vars: List<String>, cutPoint: Double?, prop: Double, alpha: Double? = null) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Binomial Test...") {
            val syn = "NPAR TESTS /BINOMIAL($prop)=${vars.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runBinomialTest(ds, vars, cutPoint, prop, alpha = alpha, options = opts, syntaxUsed = syn)
            }
            appendOutputSection(sec, "Binomial Test completed")
        }
    }

    fun runNpRuns(vars: List<String>, cutMode: String, customCut: Double?, alpha: Double? = null) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Runs Test...") {
            val syn = "NPAR TESTS /RUNS(${cutMode.uppercase()})=${vars.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runRunsTest(ds, vars, cutMode, customCut, alpha = alpha, options = opts, syntaxUsed = syn)
            }
            appendOutputSection(sec, "Runs Test completed")
        }
    }

    fun runNpKs(vars: List<String>, dist: String, alpha: Double? = null) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running 1-Sample K-S Test...") {
            val syn = "NPAR TESTS /K-S(${dist.uppercase()})=${vars.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runOneSampleKS(ds, vars, dist, alpha = alpha, options = opts, syntaxUsed = syn)
            }
            appendOutputSection(sec, "One-Sample K-S Test completed")
        }
    }

    fun runNp2Indep(
        testVars: List<String>,
        groupVar: String,
        g1: String,
        g2: String,
        mw: Boolean,
        ks: Boolean,
        ww: Boolean,
        alpha: Double? = null,
        includeQuartiles: Boolean = false,
        includeEffectSize: Boolean = true
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running 2-Independent-Samples Test...") {
            val syn = "NPAR TESTS /M-W=${testVars.joinToString(" ")} BY $groupVar($g1 $g2)."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runTwoIndependentSamples(
                    dataset = ds,
                    testVarNames = testVars,
                    groupVarName = groupVar,
                    group1Val = g1,
                    group2Val = g2,
                    includeMannWhitney = mw,
                    includeKS = ks,
                    includeWaldWolfowitz = ww,
                    alpha = alpha,
                    includeDescriptivesQuartiles = includeQuartiles,
                    includeEffectSize = includeEffectSize,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Two-Independent-Samples test completed")
        }
    }

    fun runNpKIndep(
        testVars: List<String>,
        groupVar: String,
        minG: Double?,
        maxG: Double?,
        kw: Boolean,
        med: Boolean,
        alpha: Double? = null,
        includeQuartiles: Boolean = false,
        includeEffectSize: Boolean = true,
        includePairwisePostHoc: Boolean = true
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running K-Independent-Samples Test...") {
            val syn = "NPAR TESTS /K-W=${testVars.joinToString(" ")} BY $groupVar."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runKIndependentSamples(
                    dataset = ds,
                    testVarNames = testVars,
                    groupVarName = groupVar,
                    minGroup = minG,
                    maxGroup = maxG,
                    includeKruskalWallis = kw,
                    includeMedian = med,
                    alpha = alpha,
                    includeDescriptivesQuartiles = includeQuartiles,
                    includeEffectSize = includeEffectSize,
                    includePairwisePostHoc = includePairwisePostHoc,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "K-Independent-Samples test completed")
        }
    }

    fun runNp2Rel(
        pairs: List<Pair<String, String>>,
        wilcoxon: Boolean,
        sign: Boolean,
        mcnemar: Boolean,
        alpha: Double? = null,
        includeEffectSize: Boolean = true
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running 2-Related-Samples Test...") {
            val syn = "NPAR TESTS /WILCOXON=${pairs.joinToString(" ") { it.first }} WITH ${pairs.joinToString(" ") { it.second }}."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runTwoRelatedSamples(
                    dataset = ds,
                    pairs = pairs,
                    includeWilcoxon = wilcoxon,
                    includeSign = sign,
                    includeMcNemar = mcnemar,
                    alpha = alpha,
                    includeEffectSize = includeEffectSize,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Two-Related-Samples test completed")
        }
    }

    fun runNpKRel(
        vars: List<String>,
        friedman: Boolean,
        kendallW: Boolean,
        cochranQ: Boolean,
        alpha: Double? = null,
        includePairwisePostHoc: Boolean = true
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running K-Related-Samples Test...") {
            val syn = "NPAR TESTS /FRIEDMAN=${vars.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runKRelatedSamples(
                    dataset = ds,
                    varNames = vars,
                    includeFriedman = friedman,
                    includeKendallW = kendallW,
                    includeCochranQ = cochranQ,
                    alpha = alpha,
                    includePairwisePostHoc = includePairwisePostHoc,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "K-Related-Samples test completed")
        }
    }

    fun runMultipleResponse(setName: String, vars: List<String>, dichMode: Boolean, countedVal: String, catMin: Double, catMax: Double) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Multiple Response...") {
            val syn = "MULT RESPONSE GROUPS=$setName (${vars.joinToString(" ")}) /FREQUENCIES=$setName."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runMultipleResponse(ds, setName, vars, dichMode, countedVal, catMin, catMax, opts, syn)
            }
            appendOutputSection(sec, "Multiple Response completed")
        }
    }

    fun runMultipleResponseCrosstabs(
        setName: String,
        vars: List<String>,
        dichMode: Boolean,
        countedVal: String,
        catMin: Double,
        catMax: Double,
        groupVar: String
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Multiple Response Crosstabs...") {
            val syn = "MULT RESPONSE GROUPS=$setName (${vars.joinToString(" ")}) /TABLES=$setName BY $groupVar."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runMultipleResponseCrosstabs(ds, setName, vars, dichMode, countedVal, catMin, catMax, groupVar, opts, syn)
            }
            appendOutputSection(sec, "Multiple Response Crosstabs completed")
        }
    }

    fun runKaplanMeier(
        timeVar: String,
        statusVar: String,
        eventVal: String,
        factorVar: String?,
        confidenceLevel: Double? = null,
        includeLogRank: Boolean = true,
        includeBreslow: Boolean = true,
        includeTaroneWare: Boolean = true
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Kaplan-Meier Survival...") {
            val syn = "KM $timeVar${if (factorVar != null) " BY $factorVar" else ""} /STATUS=$statusVar EVENT($eventVal)."
            val sec = runInterruptible(computeDispatcher) {
                NonparametricAndSurvivalEngine.runKaplanMeier(
                    dataset = ds,
                    timeVarName = timeVar,
                    statusVarName = statusVar,
                    eventValue = eventVal,
                    factorVarName = factorVar,
                    confidenceLevel = confidenceLevel,
                    includeLogRank = includeLogRank,
                    includeBreslow = includeBreslow,
                    includeTaroneWare = includeTaroneWare,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Kaplan-Meier completed")
        }
    }

    fun runReplaceMissing(
        vars: List<String>,
        method: MissingReplaceMethod,
        span: Int,
        createNew: Boolean,
        customNamePrefix: String? = null
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Replacing Missing Values...") {
            val syn = "RMV /* ${method.label} */ ${vars.joinToString(" ")}."
            val res = runInterruptible(computeDispatcher) {
                DataManagementEngine.replaceMissingValues(
                    dataset = ds,
                    varNames = vars,
                    method = method,
                    span = span,
                    createNewVariables = createNew,
                    options = opts,
                    syntaxUsed = syn,
                    customNamePrefix = customNamePrefix
                )
            }
            res.updatedDataset?.let { updateDataset(it) }
            appendOutputSection(res.section, "Missing values replaced")
        }
    }

    fun runCreateDummyVariables(
        sourceVars: List<String>,
        rootNamesOrPrefix: String,
        referenceMode: ExtendedDataTransformEngine.DummyReferenceMode,
        referenceValue: String
    ) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Creating Dummy Variables...") {
            val refClause = when (referenceMode) {
                ExtendedDataTransformEngine.DummyReferenceMode.ALL_CATEGORIES -> ""
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_FIRST -> "\n  /REFERENCE=FIRST"
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_LAST -> "\n  /REFERENCE=LAST"
                ExtendedDataTransformEngine.DummyReferenceMode.OMIT_SPECIFIED -> "\n  /REFERENCE='$referenceValue'"
            }
            val syn = "CREATE DUMMY VARIABLES\n  /VARIABLES=${sourceVars.joinToString(" ")}\n  /ROOTNAME=$rootNamesOrPrefix$refClause."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runCreateDummyVariables(
                    dataset = ds,
                    sourceVars = sourceVars,
                    rootNamesOrPrefix = rootNamesOrPrefix,
                    referenceMode = referenceMode,
                    referenceValue = referenceValue,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Created dummy variables") }
            appendOutputSection(res.section, "Dummy variables created")
        }
    }

    fun runDuplicateCases(matchVars: List<String>, indicator: String, seqVar: String?, keepLast: Boolean) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Identifying Duplicate Cases...") {
            val syn = "MATCH FILES /FILE=* /BY ${matchVars.joinToString(" ")} /LAST=$indicator."
            val res = runInterruptible(computeDispatcher) {
                DataManagementEngine.identifyDuplicateCases(ds, matchVars, indicator, seqVar, keepLast, opts, syn)
            }
            res.updatedDataset?.let { updateDataset(it) }
            appendOutputSection(res.section, "Duplicate cases identified")
        }
    }

    fun runUnusualCases(vars: List<String>, numPeers: Int) {
        val ds = _uiState.value.dataset; val opts = _uiState.value.options; closeDialog()
        runBusyWork("Detecting Unusual Cases...") {
            val syn = "DETECTANOMALY /VARIABLES=${vars.joinToString(" ")}."
            val res = runInterruptible(computeDispatcher) {
                DataManagementEngine.identifyUnusualCases(ds, vars, numPeers, opts, syn)
            }
            res.updatedDataset?.let { updateDataset(it) }
            appendOutputSection(res.section, "Unusual cases analysis completed")
        }
    }

    fun applySortVariables(criterion: VariableSortCriterion, ascending: Boolean) {
        val ds = _uiState.value.dataset; closeDialog()
        runBusyWork("Sorting Variables...") {
            val updated = runInterruptible(computeDispatcher) {
                DataManagementEngine.sortVariables(ds, criterion, ascending)
            }
            updateDataset(updated, "Sorted variables by ${criterion.label}")
        }
    }

    fun applyTranspose(vars: List<String>, nameVar: String?) {
        val ds = _uiState.value.dataset; closeDialog()
        runBusyWork("Transposing Dataset...") {
            val updated = runInterruptible(computeDispatcher) {
                DataManagementEngine.transposeDataset(ds, vars, nameVar)
            }
            switchDataset(updated, "Transposed dataset (${updated.cases.size} rows x ${updated.variables.size} cols)")
        }
    }

    fun applyCopyDataset(newName: String) {
        val ds = _uiState.value.dataset; closeDialog()
        val copied = DataManagementEngine.copyDataset(ds, newName)
        switchDataset(copied, "Created dataset copy '${copied.name}'")
    }

    fun applyMergeFiles(other: Dataset, addCases: Boolean, keyVar: String?) {
        val ds = _uiState.value.dataset; closeDialog()
        runBusyWork("Merging Files...") {
            val merged = runInterruptible(computeDispatcher) {
                if (addCases) DataManagementEngine.mergeFilesAddCases(ds, other)
                else DataManagementEngine.mergeFilesAddVariables(ds, other, keyVar)
            }
            switchDataset(merged, "Merged with ${other.fileName} (${merged.cases.size} cases)")
        }
    }

    fun runFindReplace(findText: String, replaceText: String?, matchCase: Boolean, wholeCell: Boolean, targetVar: String?) {
        val ds = _uiState.value.dataset; closeDialog()
        runBusyWork("Searching dataset...") {
            val res = runInterruptible(computeDispatcher) {
                DataManagementEngine.findAndReplace(ds, findText, replaceText, matchCase, wholeCell, targetVar)
            }
            if (replaceText != null) {
                updateDataset(res.updatedDataset, "Replaced ${res.matchCount} occurrence(s)")
            } else {
                val r = res.firstMatchRow; val c = res.firstMatchCol
                if (r != null && c != null) {
                    _uiState.update {
                        it.copy(
                            activeWindow = WorkspaceWindow.DATA_EDITOR,
                            dataEditorTab = DataEditorTab.DATA_VIEW,
                            selectedRow = r,
                            selectedCol = c,
                            statusMessage = "Found '${findText}' at Case ${r + 1} (${res.matchCount} total matches)"
                        )
                    }
                } else {
                    _uiState.update { it.copy(statusMessage = "No matches found for '$findText'") }
                }
            }
        }
    }

    fun runSampleSizeCalculator(popSize: Int?, confLevel: Double, margin: Double, prop: Double) {
        val opts = _uiState.value.options; closeDialog()
        runBusyWork("Calculating Sample Size...") {
            val sec = runInterruptible(computeDispatcher) {
                DataManagementEngine.computeSampleSizeCochranMorgan(popSize, confLevel, margin, prop, opts)
            }
            appendOutputSection(sec, "Sample size computed")
        }
    }

    fun runPowerAnalysis(
        testType: PowerTestType,
        effectSize: Double,
        alpha: Double,
        targetPower: Double,
        twoTailed: Boolean,
        numGroups: Int,
        numPredictors: Int
    ) {
        val opts = _uiState.value.options; closeDialog()
        runBusyWork("Running Power & Sample Size Analysis...") {
            val sec = runInterruptible(computeDispatcher) {
                DataManagementEngine.computePowerAndSampleSize(
                    testType = testType,
                    effectSize = effectSize,
                    alpha = alpha,
                    targetPower = targetPower,
                    twoTailed = twoTailed,
                    numGroups = numGroups,
                    numPredictors = numPredictors,
                    options = opts
                )
            }
            appendOutputSection(sec, "Power analysis completed")
        }
    }

    // Syntax Editor
    fun pasteSyntax(snippet: String) {
        _uiState.update { state ->
            val combined = if (state.syntaxText.isBlank()) snippet else state.syntaxText.trimEnd() + "\n" + snippet
            state.copy(
                syntaxText = combined,
                activeWindow = WorkspaceWindow.SYNTAX_EDITOR,
                activeDialog = ActiveDialog.None,
                statusMessage = "Pasted syntax into Syntax Editor"
            )
        }
    }

    fun updateSyntaxText(newText: String) {
        _uiState.update { it.copy(syntaxText = newText) }
    }

    fun toggleBreakpoint(lineIndex: Int) {
        _uiState.update { state ->
            val next = if (lineIndex in state.breakpoints) state.breakpoints - lineIndex else state.breakpoints + lineIndex
            state.copy(breakpoints = next)
        }
    }

    fun runSyntax(selectionText: String? = null) {
        val code = if (!selectionText.isNullOrBlank()) selectionText else _uiState.value.syntaxText
        runBusyWork("Running syntax...") {
            val blocks = runInterruptible(computeDispatcher) { SyntaxEngine.parseCommandBlocks(code) }
            if (blocks.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "No executable syntax commands found") }
                return@runBusyWork
            }
            pendingBlocks = blocks
            nextBlockIndex = 0
            executePendingSyntaxBlocks(honorBreakpoints = selectionText == null)
        }
    }

    fun continueSyntaxExecution() {
        if (pendingBlocks.isEmpty() || nextBlockIndex >= pendingBlocks.size) {
            _uiState.update { it.copy(pausedAtLine = null, progressStartLine = null, progressEndLine = null) }
            return
        }
        runBusyWork("Continuing syntax...") {
            executePendingSyntaxBlocks(honorBreakpoints = true, skipBreakpointOnFirst = true)
        }
    }

    private suspend fun executePendingSyntaxBlocks(honorBreakpoints: Boolean, skipBreakpointOnFirst: Boolean = false) {
        val initialDs = _uiState.value.dataset
        val opts = _uiState.value.options
        val bps = _uiState.value.breakpoints

        var currentDs = initialDs
        val newSections = mutableListOf<OutputSection>()
        var first = true

        while (nextBlockIndex < pendingBlocks.size) {
            val block = pendingBlocks[nextBlockIndex]
            val hasBp = honorBreakpoints && !(first && skipBreakpointOnFirst) &&
                (block.startLine..block.endLine).any { it in bps }
            if (hasBp) {
                if (currentDs != initialDs) {
                    updateDataset(currentDs)
                }
                if (newSections.isNotEmpty()) {
                    _uiState.update { it.copy(outputSections = it.outputSections + newSections) }
                }
                _uiState.update {
                    it.copy(
                        pausedAtLine = block.startLine,
                        progressStartLine = pendingBlocks.first().startLine,
                        progressEndLine = block.startLine,
                        statusMessage = "Paused at breakpoint on line ${block.startLine + 1} (${block.commandName}). Tap Continue."
                    )
                }
                return
            }
            first = false
            val blockStartMs = System.currentTimeMillis()
            val res = runInterruptible(computeDispatcher) {
                SyntaxEngine.executeBlock(block, currentDs, opts)
            }
            currentDs = res.updatedDataset
            res.newOutputSection?.let { sec ->
                newSections.add(stampOutputSection(sec, blockStartMs, System.currentTimeMillis(), opts.language == AppLanguage.FA))
            }
            nextBlockIndex++
        }

        if (currentDs != initialDs) {
            updateDataset(currentDs)
        }
        val totalCmds = pendingBlocks.size
        val firstStart = pendingBlocks.firstOrNull()?.startLine
        val lastEnd = pendingBlocks.lastOrNull()?.endLine
        _uiState.update { state ->
            state.copy(
                outputSections = state.outputSections + newSections,
                pausedAtLine = null,
                progressStartLine = firstStart,
                progressEndLine = lastEnd,
                activeWindow = if (newSections.isNotEmpty()) WorkspaceWindow.OUTPUT_VIEWER else state.activeWindow,
                statusMessage = "Syntax execution completed ($totalCmds command(s))"
            )
        }
        pendingBlocks = emptyList()
        nextBlockIndex = 0
    }

    // Output Viewer Operations
    private fun stampOutputSection(
        section: OutputSection,
        startedAtMs: Long,
        completedAtMs: Long,
        isPersian: Boolean
    ): OutputSection {
        val safeStart = if (startedAtMs > 0L) startedAtMs else section.startedAtMs.takeIf { it > 0L } ?: completedAtMs
        val safeEnd = maxOf(safeStart, completedAtMs)
        val hasTimestamp = section.nodes.any { it.id.startsWith("exec_ts_") }
        val updatedNodes = if (hasTimestamp) {
            section.nodes
        } else {
            val tsBody = OutputSection.formatExecutionTimestamp(safeStart, safeEnd, isPersian)
            val tsNode = OutputNode.TextNode(
                id = "exec_ts_${UUID.randomUUID()}",
                label = if (isPersian) "زمان اجرا" else "Execution Time",
                title = if (isPersian) "زمان اجرا" else "Execution Timestamp",
                body = tsBody
            )
            val insertIdx = section.nodes.indexOfFirst { it is OutputNode.PivotTableNode || it is OutputNode.ChartNode }
            if (insertIdx >= 0) {
                section.nodes.toMutableList().apply { add(insertIdx, tsNode) }
            } else {
                section.nodes + tsNode
            }
        }
        return section.copy(
            nodes = updatedNodes,
            startedAtMs = safeStart,
            completedAtMs = safeEnd
        )
    }

    private fun appendOutputSection(section: OutputSection, status: String) {
        val completedAt = System.currentTimeMillis()
        _uiState.update {
            val stamped = stampOutputSection(
                section = section,
                startedAtMs = it.busyStartedAtMs,
                completedAtMs = completedAt,
                isPersian = it.options.language == AppLanguage.FA
            )
            it.copy(
                outputSections = it.outputSections + stamped,
                activeWindow = WorkspaceWindow.OUTPUT_VIEWER,
                activeDialog = ActiveDialog.None,
                statusMessage = status
            )
        }
    }

    fun toggleSectionExpanded(sectionId: String) {
        _uiState.update { state ->
            state.copy(outputSections = state.outputSections.map { if (it.id == sectionId) it.copy(isExpanded = !it.isExpanded) else it })
        }
    }

    fun setAllSectionsExpanded(expanded: Boolean) {
        _uiState.update { state ->
            state.copy(outputSections = state.outputSections.map { it.copy(isExpanded = expanded) })
        }
    }

    fun toggleSectionVisible(sectionId: String) {
        _uiState.update { state ->
            state.copy(outputSections = state.outputSections.map { if (it.id == sectionId) it.copy(isVisible = !it.isVisible) else it })
        }
    }

    fun toggleNodeVisible(sectionId: String, nodeId: String) {
        _uiState.update { state ->
            state.copy(outputSections = state.outputSections.map { sec ->
                if (sec.id != sectionId) sec else sec.copy(nodes = sec.nodes.map { n ->
                    if (n.id != nodeId) n else when (n) {
                        is OutputNode.TitleNode -> n.copy(isVisible = !n.isVisible)
                        is OutputNode.LogNode -> n.copy(isVisible = !n.isVisible)
                        is OutputNode.TextNode -> n.copy(isVisible = !n.isVisible)
                        is OutputNode.PivotTableNode -> n.copy(isVisible = !n.isVisible)
                        is OutputNode.ChartNode -> n.copy(isVisible = !n.isVisible)
                    }
                })
            })
        }
    }

    fun moveSection(sectionId: String, delta: Int) {
        _uiState.update { state ->
            val list = state.outputSections.toMutableList()
            val idx = list.indexOfFirst { it.id == sectionId }
            val target = idx + delta
            if (idx >= 0 && target in list.indices) {
                val item = list.removeAt(idx)
                list.add(target, item)
            }
            state.copy(outputSections = list)
        }
    }

    fun deleteOutputSection(sectionId: String) {
        _uiState.update { state ->
            val next = state.outputSections.filterNot { it.id == sectionId }
            if (next.size == state.outputSections.size) return@update state
            if (next.isEmpty()) PivotTableBuilder.clearCache()
            val s = stringsFor(state.options.language)
            state.copy(
                outputSections = next,
                selectedOutputSectionIds = state.selectedOutputSectionIds - sectionId,
                statusMessage = s.deletedSectionMsg
            )
        }
    }

    fun ensureSectionVisible(sectionId: String) {
        _uiState.update { state ->
            val target = state.outputSections.firstOrNull { it.id == sectionId } ?: return@update state
            if (target.isVisible) return@update state
            state.copy(
                outputSections = state.outputSections.map { sec ->
                    if (sec.id == sectionId) sec.copy(isVisible = true) else sec
                }
            )
        }
    }

    fun ensureNodeVisible(sectionId: String, nodeId: String) {
        _uiState.update { state ->
            val targetSec = state.outputSections.firstOrNull { it.id == sectionId } ?: return@update state
            val targetNode = targetSec.nodes.firstOrNull { it.id == nodeId }
            if (targetSec.isVisible && (targetNode == null || targetNode.isVisible)) return@update state
            state.copy(
                outputSections = state.outputSections.map { sec ->
                    if (sec.id != sectionId) sec
                    else sec.copy(
                        isVisible = true,
                        nodes = sec.nodes.map { n ->
                            if (n.id != nodeId || n.isVisible) n else when (n) {
                                is OutputNode.TitleNode -> n.copy(isVisible = true)
                                is OutputNode.LogNode -> n.copy(isVisible = true)
                                is OutputNode.TextNode -> n.copy(isVisible = true)
                                is OutputNode.PivotTableNode -> n.copy(isVisible = true)
                                is OutputNode.ChartNode -> n.copy(isVisible = true)
                            }
                        }
                    )
                }
            )
        }
    }

    fun toggleSectionSelected(sectionId: String) {
        _uiState.update { state ->
            val next = if (sectionId in state.selectedOutputSectionIds) state.selectedOutputSectionIds - sectionId else state.selectedOutputSectionIds + sectionId
            state.copy(selectedOutputSectionIds = next)
        }
    }

    fun updatePivotTableNode(sectionId: String, nodeId: String, transform: (OutputNode.PivotTableNode) -> OutputNode.PivotTableNode) {
        _uiState.update { state ->
            state.copy(outputSections = state.outputSections.map { sec ->
                if (sec.id != sectionId) sec else sec.copy(nodes = sec.nodes.map { n ->
                    if (n.id == nodeId && n is OutputNode.PivotTableNode) transform(n) else n
                })
            })
        }
    }

    fun showAllHiddenInOutput() {
        _uiState.update { state ->
            state.copy(
                outputSections = state.outputSections.map { sec ->
                    sec.copy(
                        isVisible = true,
                        nodes = sec.nodes.map { n ->
                            when (n) {
                                is OutputNode.PivotTableNode -> n.copy(isVisible = true, hiddenRowKeys = emptySet(), hiddenMetricCols = emptySet())
                                is OutputNode.TitleNode -> n.copy(isVisible = true)
                                is OutputNode.LogNode -> n.copy(isVisible = true)
                                is OutputNode.TextNode -> n.copy(isVisible = true)
                                is OutputNode.ChartNode -> n.copy(isVisible = true)
                            }
                        }
                    )
                },
                statusMessage = "Show All applied in Output Viewer"
            )
        }
    }

    fun clearOutput() {
        PivotTableBuilder.clearCache()
        _uiState.update { it.copy(outputSections = emptyList(), statusMessage = "Output Viewer cleared") }
    }

    fun copyOutputToClipboard(context: Context) {
        val sections = _uiState.value.outputSections
        val selected = _uiState.value.selectedOutputSectionIds
        viewModelScope.launch {
            val text = runInterruptible(computeDispatcher) {
                val nodes = OutputExporter.filterNodes(sections, ExportScope.ALL_VISIBLE, selected)
                OutputExporter.buildPlainText(nodes)
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("StatLab Output", text))
            _uiState.update { it.copy(statusMessage = "Copied visible output tables to clipboard") }
        }
    }

    fun exportOutputToUri(
        context: Context,
        uri: Uri,
        format: ExportFormat,
        scope: ExportScope,
        exportOptions: ExportOptions = ExportOptions()
    ) {
        val sections = _uiState.value.outputSections
        val selectedIds = _uiState.value.selectedOutputSectionIds
        runBusyWork("Exporting ${format.extension.uppercase()} report...") {
            val filteredSections = runInterruptible(computeDispatcher) {
                OutputExporter.filterSections(sections, scope, selectedIds)
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        OutputExporter.exportSectionsToStream(context, filteredSections, format, out, exportOptions)
                    } ?: error("Unable to open output stream")
                }
            }
            _uiState.update {
                it.copy(
                    activeDialog = ActiveDialog.None,
                    statusMessage = if (result.isSuccess) {
                        "Exported ${format.extension.uppercase()} report successfully"
                    } else {
                        "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                    }
                )
            }
        }
    }

    fun shareExportedOutput(
        context: Context,
        format: ExportFormat,
        scope: ExportScope,
        exportOptions: ExportOptions = ExportOptions()
    ) {
        val sections = _uiState.value.outputSections
        val selectedIds = _uiState.value.selectedOutputSectionIds
        runBusyWork("Preparing ${format.extension.uppercase()} share file...") {
            val filteredSections = runInterruptible(computeDispatcher) {
                OutputExporter.filterSections(sections, scope, selectedIds)
            }
            val fileResult = withContext(Dispatchers.IO) {
                runCatching { OutputExporter.exportSectionsToCacheFile(context, filteredSections, format, exportOptions) }
            }
            val file = fileResult.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        activeDialog = ActiveDialog.None,
                        statusMessage = "Share export failed: ${err.message ?: "unknown error"}"
                    )
                }
                return@runBusyWork
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${format.extension.uppercase()} Report"))
            _uiState.update { it.copy(activeDialog = ActiveDialog.None, statusMessage = "Ready to share ${file.name}") }
        }
    }

    // Extended Data, Transform & Analytical Procedures

    fun runAggregateData(
        breakVars: List<String>,
        summaryVars: List<String>,
        functions: Set<AggregateFunc>,
        replaceActiveDataset: Boolean
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Aggregating Data...") {
            val syn = "AGGREGATE /BREAK=${breakVars.ifEmpty { listOf("ALL") }.joinToString(" ")} /VARIABLES=${summaryVars.joinToString(" ")}."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runAggregate(
                    dataset = ds,
                    breakVars = breakVars,
                    summaryVars = summaryVars,
                    functions = functions,
                    replaceActiveDataset = replaceActiveDataset,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Active dataset replaced with aggregated cases (${it.cases.size})") }
            appendOutputSection(res.section, "Aggregate Data completed")
        }
    }

    fun runRestructureData(
        mode: RestructureMode,
        idVarName: String?,
        wideVars: List<String>,
        longIndexVarName: String,
        longValueVarName: String
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Restructuring Data...") {
            val syn = "VARSTOCASES /ID=${idVarName ?: "AUTO"} /INDEX=$longIndexVarName /MAKE=$longValueVarName."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runRestructure(
                    dataset = ds,
                    mode = mode,
                    idVarName = idVarName,
                    wideVars = wideVars,
                    longIndexVarName = longIndexVarName,
                    longValueVarName = longValueVarName,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Restructured dataset (${it.cases.size} cases, ${it.variables.size} vars)") }
            appendOutputSection(res.section, "Restructure Data completed")
        }
    }

    fun runValidateData(
        varNames: List<String>,
        idVarName: String?,
        outlierZCutoff: Double
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Validating Data...") {
            val syn = "VALIDATE DATA /VARIABLES=${varNames.ifEmpty { listOf("ALL") }.joinToString(" ")} /OUTLIERZ=$outlierZCutoff."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runValidateData(
                    dataset = ds,
                    varNames = varNames,
                    idVarName = idVarName,
                    outlierZCutoff = outlierZCutoff,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Validate Data completed")
        }
    }

    fun runCountValuesWithinCases(
        targetVarName: String,
        targetLabel: String,
        sourceVars: List<String>,
        valuesSpec: String
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Counting Values within Cases...") {
            val syn = "COUNT $targetVarName = ${sourceVars.joinToString(" ")} ($valuesSpec)."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runCountValuesWithinCases(
                    dataset = ds,
                    targetVarName = targetVarName,
                    targetLabel = targetLabel,
                    sourceVars = sourceVars,
                    valuesSpec = valuesSpec,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Computed count variable $targetVarName") }
            appendOutputSection(res.section, "Count Values within Cases completed")
        }
    }

    fun runAutoRecode(
        sourceVars: List<String>,
        targetVars: List<String>,
        ascendingOrder: Boolean,
        treatBlankAsMissing: Boolean
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Automatic Recode...") {
            val syn = "AUTORECODE VARIABLES=${sourceVars.joinToString(" ")} /INTO ${targetVars.joinToString(" ")}."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runAutomaticRecode(
                    dataset = ds,
                    sourceVarNames = sourceVars,
                    targetVarNames = targetVars,
                    ascendingOrder = ascendingOrder,
                    treatBlankStringAsMissing = treatBlankAsMissing,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Automatic Recode added ${targetVars.size} variable(s)") }
            appendOutputSection(res.section, "Automatic Recode completed")
        }
    }

    fun runRankCases(
        varNames: List<String>,
        byVarName: String?,
        ascendingRank1Smallest: Boolean,
        tieMode: RankTieMode,
        rankTypes: Set<RankFunctionType>
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Ranking Cases...") {
            val byClause = byVarName?.let { " BY $it" }.orEmpty()
            val syn = "RANK VARIABLES=${varNames.joinToString(" ")}$byClause /TIES=${tieMode.name}."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.runRankCases(
                    dataset = ds,
                    varNames = varNames,
                    byVarName = byVarName,
                    ascendingRank1Smallest = ascendingRank1Smallest,
                    tieMode = tieMode,
                    rankTypes = rankTypes,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Created ranked variable(s)") }
            appendOutputSection(res.section, "Rank Cases completed")
        }
    }

    fun applyRngSettings(useFixedSeed: Boolean, seed: Long) {
        SpssRandomState.useFixedSeed = useFixedSeed
        SpssRandomState.seed = seed
        closeDialog()
        _uiState.update {
            it.copy(
                statusMessage = if (useFixedSeed) "RNG fixed seed set to $seed" else "RNG set to automatic random seed"
            )
        }
    }

    fun runRngGenerateVariable(
        targetVarName: String,
        targetVarLabel: String,
        distribution: RandomDistributionType,
        param1: Double,
        param2: Double,
        useFixedSeed: Boolean,
        seed: Long
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Generating random variable $targetVarName...") {
            val seedSyntax = if (useFixedSeed) "SET RNG=MT MTINDEX=$seed." else "SET RNG=MT MTINDEX=RANDOM."
            val distSyntax = when (distribution) {
                RandomDistributionType.UNIFORM -> "RV.UNIFORM($param1, $param2)"
                RandomDistributionType.NORMAL -> "RV.NORMAL($param1, $param2)"
                RandomDistributionType.DISCRETE_INTEGER -> "TRUNC(RV.UNIFORM($param1, ${param2 + 1.0}))"
                RandomDistributionType.BINOMIAL -> "RV.BINOM($param1, $param2)"
                RandomDistributionType.POISSON -> "RV.POISSON($param1)"
            }
            val cleanName = targetVarName.trim().replace(" ", "_").ifBlank { "rand_var" }
            val syn = "$seedSyntax\nCOMPUTE $cleanName = $distSyntax.\nEXECUTE."
            val res = runInterruptible(computeDispatcher) {
                ExtendedDataTransformEngine.generateRandomVariable(
                    dataset = ds,
                    targetVarName = cleanName,
                    targetVarLabel = targetVarLabel,
                    distribution = distribution,
                    param1 = param1,
                    param2 = param2,
                    useFixedSeed = useFixedSeed,
                    seed = seed,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            val updatedDs = res.updatedDataset ?: ds
            val newColIdx = updatedDs.variables.indexOfFirst { it.name.equals(cleanName, true) }
                .takeIf { it >= 0 } ?: (updatedDs.variables.size - 1).coerceAtLeast(0)
            updateDataset(updatedDs, "Generated variable $cleanName (${updatedDs.cases.size} cases)")
            val completedAt = System.currentTimeMillis()
            _uiState.update { st ->
                val stamped = stampOutputSection(
                    section = res.section,
                    startedAtMs = st.busyStartedAtMs,
                    completedAtMs = completedAt,
                    isPersian = st.options.language == AppLanguage.FA
                )
                st.copy(
                    outputSections = st.outputSections + stamped,
                    activeWindow = WorkspaceWindow.DATA_EDITOR,
                    dataEditorTab = DataEditorTab.DATA_VIEW,
                    selectedRow = 0,
                    selectedCol = newColIdx,
                    gridScrollNonce = st.gridScrollNonce + 1L
                )
            }
        }
    }

    fun runRatioStats(
        numeratorVar: String,
        denominatorVar: String,
        groupVar: String?,
        confidenceLevel: Double
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Computing Ratio Statistics...") {
            val grp = groupVar?.let { " BY $it" }.orEmpty()
            val syn = "RATIO STATISTICS $numeratorVar WITH $denominatorVar$grp /CI(${(confidenceLevel * 100).toInt()})."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runRatioStatistics(
                    dataset = ds,
                    numeratorVar = numeratorVar,
                    denominatorVar = denominatorVar,
                    groupVar = groupVar,
                    confidenceLevel = confidenceLevel,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Ratio Statistics completed")
        }
    }

    fun runDistances(
        varNames: List<String>,
        target: DistanceTarget,
        measure: DistanceMeasure,
        standardizeZ: Boolean
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Computing Proximity Matrix...") {
            val syn = "PROXIMITIES ${varNames.joinToString(" ")} /VIEW=${target.name} /MEASURE=${measure.name}."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runDistances(
                    dataset = ds,
                    varNames = varNames,
                    target = target,
                    measure = measure,
                    standardizeZ = standardizeZ,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Distances completed")
        }
    }

    fun runCurveEstimation(config: CurveEstimationUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Estimating Regression Curves...") {
            val withPart = config.indepVarName?.let { " WITH $it" }.orEmpty()
            val constPart = if (config.includeConstant) "" else " /CONSTANT=NO"
            val anovaPart = if (config.displayAnovaTable) " /PRINT=ANOVA" else ""
            val saveToks = buildList {
                if (config.savePredicted) add("PRED")
                if (config.saveResiduals) add("RESID")
            }.joinToString(" ")
            val savePart = if (saveToks.isNotEmpty()) " /SAVE=$saveToks" else ""
            val syn = "CURVEFIT /VARIABLES=${config.depVarName}$withPart /MODEL=${config.models.joinToString(" ") { it.name }}$constPart$anovaPart$savePart."
            val res = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runCurveEstimationWithSave(
                    dataset = ds,
                    depVarName = config.depVarName,
                    indepVarName = config.indepVarName,
                    models = config.models,
                    includePlot = config.includePlot,
                    options = opts,
                    syntaxUsed = syn,
                    includeConstant = config.includeConstant,
                    displayAnovaTable = config.displayAnovaTable,
                    savePredicted = config.savePredicted,
                    saveResiduals = config.saveResiduals
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Curve Estimation variables") }
            appendOutputSection(res.section, "Curve Estimation completed")
        }
    }

    fun runHierarchicalCluster(config: HierarchicalClusterUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Hierarchical Cluster...") {
            val clusterPart = if (config.clusterVariables) " /CLUSTER=VARIABLES" else " /CLUSTER=CASES"
            val idPart = config.labelCasesVar?.let { " /ID=$it" }.orEmpty()
            val savePart = if (config.saveClusterMembership) {
                val rangeStr = config.maxClustersRange?.let { "${config.numClusters},$it" } ?: "${config.numClusters}"
                " /SAVE=CLUSTER($rangeStr)"
            } else ""
            val syn = "CLUSTER ${config.varNames.joinToString(" ")}$clusterPart$idPart /METHOD=${config.linkage.name} /MEASURE=${config.distance.name}$savePart."
            val res = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runHierarchicalCluster(
                    dataset = ds,
                    varNames = config.varNames,
                    numClusters = config.numClusters,
                    linkage = config.linkage,
                    distance = config.distance,
                    standardizeZ = config.transformMode == HierarchicalTransform.Z_SCORES,
                    saveClusterMembership = config.saveClusterMembership,
                    options = opts,
                    syntaxUsed = syn,
                    clusterVariables = config.clusterVariables,
                    labelCasesVar = config.labelCasesVar,
                    transformMode = config.transformMode,
                    maxClustersRange = config.maxClustersRange,
                    includeDendrogram = config.includeDendrogram,
                    includeIcicle = config.includeIcicle
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Hierarchical Cluster membership") }
            appendOutputSection(res.section, "Hierarchical Cluster completed")
        }
    }

    fun runCaseSummaries(config: CaseSummariesUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Summarizing Cases...") {
            val byClause = if (config.groupingVarNames.isNotEmpty()) " BY ${config.groupingVarNames.joinToString(" ")}" else ""
            val fmt = buildList {
                if (config.displayCases) add("LIST") else add("NOLIST")
                if (config.limitCases) add("LIMIT(${config.maxCasesLimit})")
                if (config.showOnlyValidCases) add("VALIDLIST")
                if (!config.showCaseNumbers) add("NOCASENUM")
            }.joinToString(" ")
            val cells = config.selectedStats.ifEmpty { setOf(CaseSummaryStat.N, CaseSummaryStat.MEAN) }
                .joinToString(" ") { it.syntaxKeyword }
            val syn = "SUMMARIZE\n  /TABLES=${config.varNames.joinToString(" ")}$byClause\n  /FORMAT=$fmt\n  /CELLS=$cells."
            val sec = runInterruptible(computeDispatcher) {
                CaseSummaryAndMdsEngine.runCaseSummaries(
                    dataset = ds,
                    varNames = config.varNames,
                    groupingVarNames = config.groupingVarNames,
                    displayCases = config.displayCases,
                    limitCases = config.limitCases,
                    maxCasesLimit = config.maxCasesLimit,
                    showOnlyValidCases = config.showOnlyValidCases,
                    showCaseNumbers = config.showCaseNumbers,
                    selectedStats = config.selectedStats,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Case Summaries completed")
        }
    }

    fun runMdsAlscal(config: MdsAlscalUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Multidimensional Scaling (ALSCAL)...") {
            val measLine = if (config.distanceMode == MdsDistanceMode.CREATE_FROM_DATA) {
                "\n  /MEASURE=${config.createMeasure.syntaxKeyword}(${if (config.createBetweenVariables) "VARIABLES" else "CASES"})"
            } else ""
            val syn = "ALSCAL\n  /VARIABLES=${config.varNames.joinToString(" ")}\n  /SHAPE=${config.shape.syntaxKeyword}\n  /LEVEL=${config.level.syntaxKeyword}\n  /CONDITION=${config.conditionality.syntaxKeyword}$measLine\n  /CRITERIA=CONVERGE(${config.sStressConvergence}) STRESSMIN(${config.minSStress}) ITER(${config.maxIterations}) DIM(${config.minDimensions},${config.maxDimensions})."
            val sec = runInterruptible(computeDispatcher) {
                CaseSummaryAndMdsEngine.runMdsAlscal(
                    dataset = ds,
                    varNames = config.varNames,
                    distanceMode = config.distanceMode,
                    shape = config.shape,
                    level = config.level,
                    conditionality = config.conditionality,
                    createMeasure = config.createMeasure,
                    transformValues = config.transformValues,
                    createBetweenVariables = config.createBetweenVariables,
                    minkP = config.minkP,
                    minDimensions = config.minDimensions,
                    maxDimensions = config.maxDimensions,
                    sStressConvergence = config.sStressConvergence,
                    minSStress = config.minSStress,
                    maxIterations = config.maxIterations,
                    includeGroupPlot = config.includeGroupPlot,
                    includeDataMatrix = config.includeDataMatrix,
                    includeModelSummary = config.includeModelSummary,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Multidimensional Scaling (ALSCAL) completed")
        }
    }

    fun runHiloglinear(config: HiloglinearUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Running Hierarchical Loglinear Analysis...") {
            val facClause = config.factorVarNames.joinToString(" ") { fn ->
                val b = config.factorBounds[fn]
                if (b != null && (b.first != null || b.second != null)) {
                    "$fn(${b.first?.toInt() ?: 1} ${b.second?.toInt() ?: 2})"
                } else fn
            }
            val syn = "HILOGLINEAR $facClause\n  /METHOD=${config.modelBuilding.syntaxKeyword}\n  /CRITERIA MAXSTEPS(${config.maxSteps}) P(${config.pRemoval}) ITERATE(${config.maxIterations}) DELTA(${config.deltaForSaturated})\n  /DESIGN."
            val sec = runInterruptible(computeDispatcher) {
                LogLinearEngine.runHiloglinear(
                    dataset = ds,
                    factorVarNames = config.factorVarNames,
                    factorBounds = config.factorBounds,
                    modelBuilding = config.modelBuilding,
                    designScope = config.designScope,
                    pRemoval = config.pRemoval,
                    maxSteps = config.maxSteps,
                    maxIterations = config.maxIterations,
                    deltaForSaturated = config.deltaForSaturated,
                    showFrequencies = config.showFrequencies,
                    showResiduals = config.showResiduals,
                    showParameters = config.showParameters,
                    showAssociationTable = config.showAssociationTable,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Hierarchical Loglinear completed")
        }
    }

    fun runGeneralLoglinear(config: GeneralLoglinearUiConfig) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork(if (config.isLogitMode) "Running Logit Loglinear Analysis..." else "Running General Loglinear Analysis...") {
            val cmd = if (config.isLogitMode) "LOGIT" else "GENLOG"
            val headVars = if (config.isLogitMode) "${config.dependentVarName} BY ${config.factorVarNames.joinToString(" ")}" else config.factorVarNames.joinToString(" ")
            val withPart = if (config.covariateVarNames.isNotEmpty()) " WITH ${config.covariateVarNames.joinToString(" ")}" else ""
            val syn = "$cmd $headVars$withPart\n  /MODEL=${config.distribution.syntaxKeyword}\n  /CRITERIA=CIN(${(config.confidenceLevel * 100.0).toInt()})\n  /DESIGN."
            val res = runInterruptible(computeDispatcher) {
                LogLinearEngine.runGeneralOrLogitLoglinear(
                    dataset = ds,
                    isLogitMode = config.isLogitMode,
                    dependentVarName = config.dependentVarName,
                    factorVarNames = config.factorVarNames,
                    covariateVarNames = config.covariateVarNames,
                    distribution = config.distribution,
                    modelScope = config.modelScope,
                    confidenceLevel = config.confidenceLevel,
                    showFrequencies = config.showFrequencies,
                    showResiduals = config.showResiduals,
                    showEstimates = config.showEstimates,
                    includeNormalQQPlot = config.includeNormalQQPlot,
                    includeDetrendedQQPlot = config.includeDetrendedQQPlot,
                    saveResiduals = config.saveResiduals,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            res.updatedDataset?.let { updateDataset(it, "Saved Loglinear residuals") }
            appendOutputSection(res.section, if (config.isLogitMode) "Logit Loglinear completed" else "General Loglinear completed")
        }
    }

    fun runLifeTables(
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        factorVarName: String?,
        intervalWidth: Double
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Computing Life Tables...") {
            val byPart = factorVarName?.let { " /BY $it" }.orEmpty()
            val syn = "SURVIVAL TABLE=$timeVarName /INTERVAL=THRU BY $intervalWidth /STATUS=$statusVarName($eventValue)$byPart."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runLifeTables(
                    dataset = ds,
                    timeVarName = timeVarName,
                    statusVarName = statusVarName,
                    eventValue = eventValue,
                    factorVarName = factorVarName,
                    intervalWidth = intervalWidth,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Life Tables completed")
        }
    }

    fun runCoxRegression(
        timeVarName: String,
        statusVarName: String,
        eventValue: String,
        covariateNames: List<String>,
        confidenceLevel: Double
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Fitting Cox Regression...") {
            val syn = "COXREG $timeVarName /STATUS=$statusVarName($eventValue) /METHOD=ENTER ${covariateNames.joinToString(" ")}."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runCoxRegression(
                    dataset = ds,
                    timeVarName = timeVarName,
                    statusVarName = statusVarName,
                    eventValue = eventValue,
                    covariateNames = covariateNames,
                    confidenceLevel = confidenceLevel,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Cox Regression completed")
        }
    }

    fun runAutocorrelations(
        varNames: List<String>,
        maxLag: Int,
        diffOrder: Int
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Computing Autocorrelations (ACF/PACF)...") {
            val syn = "ACF VARIABLES=${varNames.joinToString(" ")} /MXAUTO=$maxLag /DIFF=$diffOrder."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runAutocorrelations(
                    dataset = ds,
                    varNames = varNames,
                    maxLag = maxLag,
                    diffOrder = diffOrder,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "Autocorrelations completed")
        }
    }

    fun runRocCurve(
        testVarNames: List<String>,
        stateVarName: String,
        positiveStateValue: String,
        largerMeansPositive: Boolean,
        confidenceLevel: Double,
        includeDiagonalRef: Boolean,
        includeCoordinatesTable: Boolean
    ) {
        val ds = _uiState.value.dataset
        val opts = _uiState.value.options
        closeDialog()
        runBusyWork("Computing ROC Curve...") {
            val syn = "ROC ${testVarNames.joinToString(" ")} BY $stateVarName($positiveStateValue)."
            val sec = runInterruptible(computeDispatcher) {
                ExtendedProceduresEngine.runRocCurve(
                    dataset = ds,
                    testVarNames = testVarNames,
                    stateVarName = stateVarName,
                    positiveStateValue = positiveStateValue,
                    largerMeansPositive = largerMeansPositive,
                    confidenceLevel = confidenceLevel,
                    includeDiagonalRef = includeDiagonalRef,
                    includeCoordinatesTable = includeCoordinatesTable,
                    options = opts,
                    syntaxUsed = syn
                )
            }
            appendOutputSection(sec, "ROC Curve completed")
        }
    }
}
