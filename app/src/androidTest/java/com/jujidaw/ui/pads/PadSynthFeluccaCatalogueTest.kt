package com.jujidaw.ui.pads

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PadSynthFeluccaCatalogueTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun synthModePadEditShowsLiveVolumeShapeAndJujiAndFeluccaCatalogue() {
        composeRule.setContent {
            JujiDawTheme {
                PadsScreen(
                    viewModel = PadsViewModel(),
                    onOpenPadShape = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pads-tools-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pads-edit").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pad-edit-sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Synth").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pad-edit-browse-catalogue").assertIsDisplayed()
        composeRule.onNodeWithTag("pad-edit-open-shape").assertIsDisplayed()
        composeRule.onNodeWithTag("pad-edit-synth-volume").assertIsDisplayed()

        // Sample-only dials must not appear in Synth Mode.
        composeRule.onNodeWithText("Tune").assertDoesNotExist()
        composeRule.onNodeWithText("Resonance").assertDoesNotExist()

        composeRule.onNodeWithTag("pad-edit-browse-catalogue").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sound-catalogue-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-synth").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-felucca").assertIsDisplayed()
    }
}
