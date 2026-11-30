package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import com.example.i18n.EnglishStrings
import com.example.i18n.LocalAppStrings
import com.example.model.AppOptions
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.ui.components.SpssMenuAndToolbar
import com.example.ui.components.formatHeaderFileName
import com.example.ui.dialogs.ChartBuilderDialog
import com.example.ui.dialogs.ExportOutputDialog
import com.example.ui.screens.OutputViewerScreen
import com.example.viewmodel.ActiveDialog
import com.example.viewmodel.BusyUiState
import com.example.viewmodel.OutputViewerUiState
import com.example.viewmodel.StatLabUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h900dp")
class UiComposeRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `toolbar omits author credit truncates long filenames opens path dialog and chart builder scrolls`() {
        assertEquals("salespe....sav", formatHeaderFileName("salespeople.sav", false))
        assertEquals("demo.sav*", formatHeaderFileName("demo.sav", true))

        val vars = (1..12).map { i ->
            VariableDef(name = "v$i", type = VariableType.NUMERIC, label = "Field $i", measure = MeasurementLevel.SCALE)
        }
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val ds = Dataset(
            id = "chart_ui_ds",
            name = "WideData",
            fileName = "clinical_trial_500.xlsx",
            variables = vars,
            cases = listOf(CompactRowMap(idx, Array(12) { (it + 1).toString() }))
        )

        var chosenX: String? = null
        var openedDialog: ActiveDialog? = null
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    Column {
                        SpssMenuAndToolbar(
                            state = StatLabUiState(dataset = ds),
                            onNewData = {},
                            onOpenDialog = { openedDialog = it },
                            onOpenProcedure = {},
                            onOpenDataFromDevice = {},
                            onOpenRecentFile = {},
                            onPickExcelFile = {},
                            onPickTextOrCsvFile = {},
                            onPickSyntaxFile = {},
                            onSaveData = {},
                            onSaveAsData = {},
                            onUndo = {},
                            onRedo = {},
                            onCutCell = {},
                            onCopyCell = {},
                            onPasteCell = {},
                            onDeleteSelectedCase = {},
                            onDeleteSelectedVariable = {},
                            onInsertCase = {},
                            onInsertVariable = {},
                            onCopyOutput = {},
                            onToggleValueLabels = {},
                            onToggleGridLines = {},
                            onToggleToolbar = {},
                            onShowAllOutput = {},
                            onSwitchWindow = {},
                            onSwitchDataTab = {},
                            onRunSyntax = {}
                        )
                        ChartBuilderDialog(
                            dataset = ds,
                            options = AppOptions(),
                            onDismiss = {},
                            onCreateChart = { _, x, _, _, _, _, _, _, _, _ -> chosenX = x },
                            onPasteSyntax = { _, _, _, _, _ -> }
                        )
                    }
                }
            }
        }

        // FA/EN language toggle and author credit removed from top header bar
        composeRule.onNodeWithTag("toolbar_language_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("Dr. Nabiollah Yousefi", substring = true).assertDoesNotExist()

        // Truncated filename is displayed and clicking it triggers DatasetPathInfo dialog
        composeRule.onNodeWithText("clinica....xlsx").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_file_path").performClick()
        assertEquals(ActiveDialog.DatasetPathInfo, openedDialog)

        // ChartBuilder Variables tab exposes all 12 variables via LazyColumn scroll
        composeRule.onNodeWithText("Variables").performClick()
        composeRule.onNodeWithTag("chart_variables_list").performScrollTo()
        composeRule.onNodeWithTag("chart_variables_list").performScrollToKey("v12")
        composeRule.onNodeWithTag("chart_var_item_v12").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("dialog_ok_button").performClick()
        assertEquals("v12", chosenX)
    }

    @Test
    fun `output viewer toggles outline on wide tablet and collapse-all collapses all sections`() {
        val n1 = OutputNode.TitleNode(id = "n_title", text = "Long Section Header For Horizontal Scroll Check")
        val n2 = OutputNode.LogNode(id = "n_log", syntax = "MEANS TABLES=income BY age /STATISTICS=ANOVA LINEARITY.")
        val n3 = OutputNode.TextNode(id = "n_text", title = "Subsection Note", body = "Detailed finding body")
        val sec = OutputSection(
            id = "sec_1",
            title = "Very Long Test Title That Scrolls Horizontally In Outline",
            isExpanded = true,
            nodes = listOf(n1, n2, n3)
        )
        var jumpedNode: Pair<String, String>? = null
        var collapseAllCalledWith: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    var sections by remember { mutableStateOf(listOf(sec)) }
                    Box(modifier = Modifier.fillMaxSize()) {
                        OutputViewerScreen(
                            state = OutputViewerUiState(outputSections = sections),
                            onToggleSectionExpanded = {},
                            onSetAllSectionsExpanded = { exp ->
                                collapseAllCalledWith = exp
                                sections = sections.map { it.copy(isExpanded = exp) }
                            },
                            onToggleSectionVisible = {},
                            onToggleNodeVisible = { _, _ -> },
                            onMoveSection = { _, _ -> },
                            onDeleteSection = {},
                            onEnsureSectionVisible = {},
                            onEnsureNodeVisible = { sId, nId -> jumpedNode = sId to nId },
                            onToggleSectionSelected = {},
                            onUpdatePivotNode = { _, _, _ -> },
                            onShowAllHidden = {},
                            onClearOutput = {},
                            onCopyOutput = {},
                            onOpenDialog = {}
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("outline_pane_list").assertIsDisplayed()
        composeRule.onNodeWithTag("output_elevator_top").assertIsDisplayed()
        composeRule.onNodeWithTag("output_elevator_bottom").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_jump_node_n_text").performClick()
        assertEquals("sec_1" to "n_text", jumpedNode)

        // Collapse All button collapses all sections
        composeRule.onNodeWithTag("outline_collapse_all_toggle").assertIsDisplayed().performClick()
        assertEquals(false, collapseAllCalledWith)

        // Wide tablet Outline toggle hides and re-shows OutlinePane
        composeRule.onNodeWithTag("viewer_outline_toggle").performClick()
        composeRule.onNodeWithTag("outline_pane_list").assertDoesNotExist()
        composeRule.onNodeWithTag("viewer_outline_toggle").performClick()
        composeRule.onNodeWithTag("outline_pane_list").assertIsDisplayed()
    }

    @Test
    fun `export dialog accordions start collapsed and TOC plus page numbers default checked`() {
        var capturedToc = false
        var capturedPages = false
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    ExportOutputDialog(
                        hasOutput = true,
                        onDismiss = {},
                        onSaveToDevice = { _, _, opts ->
                            capturedToc = opts.includeTableOfContents
                            capturedPages = opts.includePageNumbers
                        },
                        onShareReport = { _, _, _ -> }
                    )
                }
            }
        }

        // Checkboxes are inside collapsed accordion initially
        composeRule.onNodeWithTag("export_checkbox_toc").assertDoesNotExist()
        composeRule.onNodeWithTag("export_acc_options").performClick()
        composeRule.onNodeWithTag("export_checkbox_toc").assertIsDisplayed()
        composeRule.onNodeWithTag("export_checkbox_pages").assertIsDisplayed()
        composeRule.onNodeWithTag("export_save_as").performClick()
        assertTrue(capturedToc)
        assertTrue(capturedPages)
    }

    @Test
    fun `busy progress host shows elapsed timer without estimate and depleting crimson circle with progress`() {
        val busyFlow = MutableStateFlow(
            BusyUiState(
                isBusy = true,
                busyMessage = "Fitting model...",
                progress = null,
                cancellable = true,
                startedAtMs = System.currentTimeMillis()
            )
        )
        var underlyingClicks = 0
        var cancelled = false

        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Button(
                            onClick = { underlyingClicks++ },
                            modifier = Modifier.testTag("underlying_btn")
                        ) {
                            Text("Underlying")
                        }
                        BusyProgressHost(
                            busyStateFlow = busyFlow,
                            isPersian = false,
                            cancelLabel = "Cancel",
                            onCancel = { cancelled = true }
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("busy_touch_blocker").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("busy_progress_card").assertIsDisplayed()
        composeRule.onNodeWithTag("busy_elapsed_timer").assertIsDisplayed()

        // Switch to determinate progress -> shows crimson depleting circle
        busyFlow.value = busyFlow.value.copy(progress = 0.4f)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("busy_depleting_circle").assertIsDisplayed()

        composeRule.onNodeWithTag("cancel_busy_work").assertIsDisplayed().performClick()
        assertEquals(true, cancelled)
        assertEquals(0, underlyingClicks)
    }

    @Test
    fun `compute variable list scrolls to all variables and rng dialog generates variable`() {
        val vars = (1..15).map { i ->
            VariableDef(name = "item_$i", type = VariableType.NUMERIC, measure = MeasurementLevel.SCALE)
        }
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val ds = Dataset(
            id = "scroll_rng_ds",
            name = "TestDs",
            fileName = "test.xlsx",
            variables = vars,
            cases = listOf(CompactRowMap(idx, Array(15) { "10" }))
        )
        var generatedName: String? = null
        var generatedDist: com.example.engine.RandomDistributionType? = null

        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    Column {
                        com.example.ui.dialogs.ComputeVariableDialog(
                            dataset = ds,
                            onDismiss = {},
                            onCompute = { _, _, _, _, _ -> },
                            onPasteSyntax = {}
                        )
                        com.example.ui.dialogs.RngSettingsDialog(
                            dataset = ds,
                            onDismiss = {},
                            onApplySeedOnly = { _, _ -> },
                            onGenerateVariable = { name, _, dist, _, _, _, _ ->
                                generatedName = name
                                generatedDist = dist
                            },
                            onPasteSyntax = {}
                        )
                    }
                }
            }
        }

        // Compute Variable Vars list is vertically scrollable via LazyColumn to the last item
        composeRule.onNodeWithTag("compute_var_list").performScrollToKey("item_15")
        composeRule.onNodeWithText("item_15").assertIsDisplayed()

        // RngSettingsDialog has variable name input and generates variable by default
        composeRule.onNodeWithTag("rng_target_var_input").assertIsDisplayed()
        composeRule.onNodeWithTag("rng_dist_normal").performClick()
        composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("dialog_ok_button"))[1].performClick()
        assertEquals("rand_1", generatedName)
        assertEquals(com.example.engine.RandomDistributionType.NORMAL, generatedDist)
    }

    @Test
    fun `viewmodel cut copy paste delete case and variable support undo and variable view renders Columns and Role`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = com.example.viewmodel.StatLabViewModel(app)
        val initialVarCount = vm.uiState.value.dataset.variables.size
        val initialCaseCount = vm.uiState.value.dataset.cases.size
        val firstVarName = vm.uiState.value.dataset.variables.first().name
        val origVal = vm.uiState.value.dataset.cases[0][firstVarName].orEmpty()

        vm.selectCell(0, 0)
        vm.copySelectedCell()
        assertEquals(origVal, vm.uiState.value.cellClipboard)

        vm.cutSelectedCell()
        assertEquals("", vm.uiState.value.dataset.cases[0][firstVarName])
        vm.selectCell(1, 0)
        vm.pasteToSelectedCell()
        assertEquals(origVal, vm.uiState.value.dataset.cases[1][firstVarName])

        vm.deleteSelectedCase()
        assertEquals(initialCaseCount - 1, vm.uiState.value.dataset.cases.size)
        vm.undo()
        assertEquals(initialCaseCount, vm.uiState.value.dataset.cases.size)

        vm.deleteSelectedVariable()
        assertEquals(initialVarCount - 1, vm.uiState.value.dataset.variables.size)
        vm.undo()
        assertEquals(initialVarCount, vm.uiState.value.dataset.variables.size)

        val roleUpdatedDs = vm.uiState.value.dataset
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    com.example.ui.screens.DataEditorScreen(
                        state = com.example.viewmodel.DataEditorUiState(
                            dataset = roleUpdatedDs,
                            dataEditorTab = com.example.model.DataEditorTab.VARIABLE_VIEW
                        ),
                        onSwitchTab = {},
                        onSelectCell = { _, _ -> },
                        onUpdateCell = { _, _, _ -> },
                        onAddCase = {},
                        onAddVariable = {},
                        onUpdateVariable = { _, _ -> },
                        onOpenDialog = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Columns").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Role").performScrollTo().assertIsDisplayed()
    }
}


