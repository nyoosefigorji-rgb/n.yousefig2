package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.i18n.EnglishStrings
import com.example.i18n.LocalAppStrings
import com.example.model.AppOptions
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.ui.dialogs.BinaryLogisticDialog
import com.example.ui.dialogs.CaseSummariesDialog
import com.example.ui.dialogs.CurveEstimationDialog
import com.example.ui.dialogs.DiscriminantAnalysisDialog
import com.example.ui.dialogs.GeneralLoglinearDialog
import com.example.ui.dialogs.GlmMultivariateDialog
import com.example.ui.dialogs.HierarchicalClusterDialog
import com.example.ui.dialogs.HiloglinearDialog
import com.example.ui.dialogs.MdsAlscalDialog
import com.example.ui.dialogs.MeansSubgroupsDialog
import com.example.ui.dialogs.RepeatedMeasuresDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h900dp")
class BookCh11To28DialogsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleDataset(): Dataset {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 6, 0, "ID", measure = MeasurementLevel.NOMINAL),
            VariableDef("f1", VariableType.NUMERIC, 4, 0, "F1", measure = MeasurementLevel.NOMINAL),
            VariableDef("f2", VariableType.NUMERIC, 4, 0, "F2", measure = MeasurementLevel.NOMINAL),
            VariableDef("x1", VariableType.NUMERIC, 8, 2, "X1", measure = MeasurementLevel.SCALE),
            VariableDef("y1", VariableType.NUMERIC, 8, 2, "Y1", measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val rows = listOf(
            CompactRowMap(idx, arrayOf("1", "1", "1", "10", "20")),
            CompactRowMap(idx, arrayOf("2", "2", "2", "15", "25"))
        )
        return Dataset(
            id = "ui_11_28",
            name = "Sample",
            fileName = "Sample.sav",
            variables = vars,
            cases = rows
        )
    }

    @Test
    fun `new and upgraded ch11 to 28 dialogs render cleanly without spss branding`() {
        val ds = sampleDataset()
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    CaseSummariesDialog(ds, {}, {}, {})
                    MdsAlscalDialog(ds, {}, {}, {})
                    HiloglinearDialog(ds, {}, {}, {})
                    GeneralLoglinearDialog(ds, AppOptions(), isLogitMode = true, {}, {}, {})
                    GlmMultivariateDialog(ds, AppOptions(), {}, {}, {})
                    RepeatedMeasuresDialog(ds, AppOptions(), {}, {}, {})
                    MeansSubgroupsDialog(ds, AppOptions(), {}, {}, {})
                    CurveEstimationDialog(ds, {}, {}, {})
                    HierarchicalClusterDialog(ds, {}, {}, {})
                    BinaryLogisticDialog(ds, AppOptions(), {}, {}, {})
                    DiscriminantAnalysisDialog(ds, AppOptions(), {}, {}, {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("case_sum_vars_box").assertIsDisplayed()
        composeRule.onNodeWithTag("mds_vars_box").assertIsDisplayed()
        composeRule.onNodeWithTag("hilog_factors_box").assertIsDisplayed()
        composeRule.onNodeWithText("SPSS", substring = true, ignoreCase = true).assertDoesNotExist()
    }
}
