package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.i18n.EnglishStrings
import com.example.i18n.LocalAppStrings
import com.example.model.AppOptions
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.ui.dialogs.BivariateCorrDialog
import com.example.ui.dialogs.CreateDummyVariablesDialog
import com.example.ui.dialogs.ExploreDialog
import com.example.ui.dialogs.FactorAnalysisDialog
import com.example.ui.dialogs.LinearRegressionDialog
import com.example.ui.dialogs.OneWayAnovaDialog
import com.example.ui.dialogs.ReliabilityDialog
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h900dp")
class BookCh1To10DialogsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleDataset(): Dataset {
        val vars = listOf(
            VariableDef("id", VariableType.NUMERIC, 6, 0, "ID", measure = MeasurementLevel.NOMINAL),
            VariableDef("grp", VariableType.NUMERIC, 4, 0, "Group", measure = MeasurementLevel.NOMINAL),
            VariableDef("x1", VariableType.NUMERIC, 8, 2, "X1", measure = MeasurementLevel.SCALE),
            VariableDef("x2", VariableType.NUMERIC, 8, 2, "X2", measure = MeasurementLevel.SCALE),
            VariableDef("y", VariableType.NUMERIC, 8, 2, "Y", measure = MeasurementLevel.SCALE)
        )
        val idx = CompactRowMap.buildIndex(vars.map { it.name })
        val rows = listOf(
            CompactRowMap(idx, arrayOf("1", "1", "10", "20", "30")),
            CompactRowMap(idx, arrayOf("2", "2", "15", "25", "35"))
        )
        return Dataset(
            id = "ui_ds",
            name = "Sample",
            fileName = "Sample.sav",
            variables = vars,
            cases = rows
        )
    }

    @Test
    fun `explore and dummy dialogs render controls without spss branding`() {
        val ds = sampleDataset()
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    CreateDummyVariablesDialog(
                        dataset = ds,
                        onDismiss = {},
                        onRun = { _, _, _, _ -> },
                        onPasteSyntax = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dummy_root_names_input").assertIsDisplayed()
        composeRule.onNodeWithText("SPSS", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun `explore dialog subdialogs open and expose plots plus percentiles`() {
        val ds = sampleDataset()
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    ExploreDialog(
                        dataset = ds,
                        options = AppOptions(),
                        onDismiss = {},
                        onRun = {},
                        onPasteSyntax = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_display_both").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("explore_statistics_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Percentiles", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_plots_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Histogram", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Power estimation", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `reliability anova bivariate factor and regression dialogs render cleanly without spss text`() {
        val ds = sampleDataset()
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppStrings provides EnglishStrings) {
                    ReliabilityDialog(ds, AppOptions(), {}, {}, {})
                    OneWayAnovaDialog(ds, AppOptions(), {}, { _, _, _, _, _, _, _, _, _, _, _, _ -> }, {})
                    BivariateCorrDialog(ds, AppOptions(), {}, {}, {})
                    FactorAnalysisDialog(ds, {}, {}, {})
                    LinearRegressionDialog(ds, AppOptions(), {}, {}, {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("SPSS", substring = true, ignoreCase = true).assertDoesNotExist()
        assertFalse(EnglishStrings.transformCreateDummyVariables.contains("SPSS", ignoreCase = true))
    }
}
