package com.jujidaw.ui.synth

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.TrackInstrumentKind
import com.jujidaw.ui.main.MainScreen
import com.jujidaw.ui.pads.PadsScreen
import com.jujidaw.ui.pads.PadsViewModel
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShapeFlowAndPreviewTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sparkleTogglesSynthModeWithoutOpeningSheetAndTuneOpensSheet() {
        composeRule.setContent {
            JujiDawTheme { PadsScreen(viewModel = PadsViewModel()) }
        }
        composeRule.onNodeWithTag("pads-tools-toggle").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pads-synth").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        // Sparkle must toggle Synth Mode cleanly without popping up PadEditSheet.
        composeRule.onNodeWithTag("pad-edit-sheet").assertDoesNotExist()

        composeRule.onNodeWithTag("pads-edit").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pad-edit-sheet").assertIsDisplayed()
    }

    @Test
    fun padCatalogueRestoresTrackTargetAndKeepsFeluccaVisibleInShape() {
        ActiveTrackStore.reset()
        FeluccaTrackSessionStore.clear()
        composeRule.setContent {
            JujiDawTheme { MainScreen() }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio-workspace-create").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pads-tools-toggle").performClick()
        composeRule.onNodeWithTag("pads-synth").performClick()
        composeRule.onNodeWithTag("pads-edit").performClick()
        composeRule.waitForIdle()

        // Open Sound Catalogue specifically for the Pad, then close it.
        composeRule.onNodeWithTag("pad-edit-browse-catalogue").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-felucca").assertDoesNotExist()

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertDoesNotExist()

        // Switching to Shape must still expose the Juji Synth | Felucca switcher.
        composeRule.onNode(hasText("Shape") and hasAnyAncestor(hasTestTag("create-submode-selector"))).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shape-instrument-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("shape-instrument-felucca").assertIsDisplayed()

        // Reopening Sound Catalogue from the Create pill must expose Felucca filter chips again.
        composeRule.onNodeWithTag("create-sound-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-source-felucca").assertIsDisplayed()
    }

    @Test
    fun shapeBackToTrackChipReturnsFromPadTargetToTrackFeluccaAndPreviewsInBothEngines() {
        ActiveTrackStore.reset()
        FeluccaTrackSessionStore.clear()
        composeRule.setContent {
            JujiDawTheme { SynthScreen(viewModel = SynthViewModel()) }
        }
        composeRule.waitForIdle()

        // Expand Target Picker and choose Pad A1.
        composeRule.onNodeWithTag("synth-target-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("synth-source-pad-0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shape-back-to-track").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Back on Track target: Juji | Felucca switcher is visible again and switching to Felucca works.
        composeRule.onNodeWithTag("shape-instrument-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("shape-instrument-felucca").performClick().assertIsSelected()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("felucca-device-root").assertIsDisplayed()
        assertTrue(FeluccaTrackSessionStore.instrumentForTrack(0) == TrackInstrumentKind.FELUCCA)

        // Preview + mini-keyboard toggle meet touch targets, respond to tap/hold, and expand cleanly on Felucca too.
        val minPx = 44f * composeRule.activity.resources.displayMetrics.density
        val previewBounds = composeRule.onNodeWithTag("shape-preview-button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val keysToggleBounds = composeRule.onNodeWithTag("shape-mini-keys-toggle").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(previewBounds.width >= minPx && previewBounds.height >= minPx)
        assertTrue(keysToggleBounds.width >= minPx && keysToggleBounds.height >= minPx)

        // Exercise tap preview cleanly.
        composeRule.onNodeWithTag("shape-preview-button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shape-mini-keys-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shape-mini-keyboard").assertIsDisplayed()
        composeRule.onNodeWithTag("shape-mini-hold").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("shape-mini-oct-up").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("shape-mini-keys-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("shape-mini-keyboard").assertDoesNotExist()
    }
}
