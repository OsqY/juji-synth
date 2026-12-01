package com.jujidaw.ui.workflow

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.JujiDawApp
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.pads.PadsScreen
import com.jujidaw.ui.pads.PadsViewModel
import com.jujidaw.ui.sequencer.SequencerScreen
import com.jujidaw.ui.sequencer.SequencerViewModel
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DestructiveConfirmationsAndTooltipsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sequencerClearShowsConfirmationDialogBeforeWipingPattern() {
        val controller = JujiDawApp.instance.transportController
        val vm = SequencerViewModel(controller)
        composeRule.runOnUiThread {
            vm.toggleStep(0, 0)
        }

        composeRule.setContent {
            JujiDawTheme { SequencerScreen(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sequencer-tools-toggle").performClick()
        composeRule.onNodeWithTag("sequencer-clear").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("soot-confirm-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("soot-confirm-cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("soot-confirm-dialog").assertDoesNotExist()
        // Cancelled -> pattern still intact!
        assertEquals(true, vm.uiState.value.patterns[0].tracks[0].steps[0].active)

        composeRule.onNodeWithTag("sequencer-clear").performClick()
        composeRule.onNodeWithTag("soot-confirm-accept").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.patterns[0].tracks[0].steps[0].active)
    }

    @Test
    fun sequencerPasteOverNonEmptyPatternRequiresConfirmation() {
        val controller = JujiDawApp.instance.transportController
        val vm = SequencerViewModel(controller)
        composeRule.runOnUiThread {
            vm.selectPattern(0)
            vm.toggleStep(0, 0)
            vm.copyPattern()
            vm.selectPattern(1)
            vm.toggleStep(0, 4)
        }

        composeRule.setContent {
            JujiDawTheme { SequencerScreen(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sequencer-tools-toggle").performClick()
        composeRule.onNodeWithTag("sequencer-paste").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("soot-confirm-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("soot-confirm-accept").performClick()
        composeRule.waitForIdle()
        assertEquals(true, vm.uiState.value.patterns[1].tracks[0].steps[0].active)
        assertFalse(vm.uiState.value.patterns[1].tracks[0].steps[4].active)
    }

    @Test
    fun padsClearBankRequiresConfirmAndResetsBlueLoadedTiles() {
        val prevPads = PadSessionStore.snapshot()
        try {
            PadSessionStore.set(List(32) { idx -> if (idx < 4) PadSettings(name = "Slice ${idx + 1}") else PadSettings() })
            val vm = PadsViewModel()
            composeRule.setContent {
                JujiDawTheme { PadsScreen(viewModel = vm) }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("pads-tools-toggle").performClick()
            composeRule.onNodeWithTag("pads-clear-bank").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("soot-confirm-dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("soot-confirm-accept").performClick()
            composeRule.waitForIdle()

            assertFalse(vm.uiState.value.padLoaded.any { it })
        } finally {
            PadSessionStore.set(prevPads)
        }
    }

    @Test
    fun sootTooltipBoxShowsTooltipOnLongPressWithoutTriggeringOnClick() {
        var clicks = 0
        composeRule.setContent {
            JujiDawTheme {
                SootTooltipBox(tooltipText = "Explodes pattern into timeline clips") {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clickable { clicks++ }
                                .testTag("tooltip-target"),
                    ) {
                        Text("EXP")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tooltip-target").performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Explodes pattern into timeline clips").assertIsDisplayed()
        assertEquals(0, clicks)
    }
}
