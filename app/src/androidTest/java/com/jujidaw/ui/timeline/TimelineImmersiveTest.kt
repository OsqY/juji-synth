package com.jujidaw.ui.timeline

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.model.PatternClip
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PatternSelectionStore
import com.jujidaw.ui.main.MainScreen
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimelineImmersiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fullscreenToggleHidesStudioChromeAndExitsCleanly() {
        composeRule.setContent {
            JujiDawTheme {
                MainScreen()
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed()
        composeRule.onNodeWithTag("studio-bpm-scrubber").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline-fullscreen-toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio-workspace-arrange").assertDoesNotExist()
        composeRule.onNodeWithTag("studio-bpm-scrubber").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline-viewport").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline-fullscreen-pill").assertIsDisplayed()

        composeRule.onNodeWithTag("timeline-fullscreen-tool").assertIsDisplayed().assertTextEquals("Select").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-fullscreen-tool").assertTextEquals("Pads")

        composeRule.onNodeWithTag("timeline-fullscreen-exit").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("timeline-fullscreen-pill").assertDoesNotExist()
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed()
        composeRule.onNodeWithTag("studio-bpm-scrubber").assertIsDisplayed()
    }

    @Test
    fun hardwareBackDismissesUtilityAndSourceDrawerBeforeExitingFullscreen() {
        composeRule.setContent {
            JujiDawTheme {
                MainScreen()
            }
        }
        composeRule.waitForIdle()

        // LIFO Back precedence in non-fullscreen: utility drawer closes first, then timeline source drawer.
        composeRule.onNodeWithTag("timeline-source-drawer-toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("studio-utility-button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio-utility-drawer").assertIsDisplayed()

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio-utility-drawer").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline-source-drawer").assertIsDisplayed()

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()

        // LIFO Back precedence in fullscreen: source drawer closes first while keeping fullscreen, then Back exits fullscreen.
        composeRule.onNodeWithTag("timeline-fullscreen-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-fullscreen-drawer").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertIsDisplayed()

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline-fullscreen-pill").assertIsDisplayed()

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-fullscreen-pill").assertDoesNotExist()
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed()
    }

    @Test
    fun controlsBandFitsWidthAndSourceDrawerPlacesOrArmsWithScrollIsolation() {
        val viewModel = TimelineViewModel()
        composeRule.setContent {
            JujiDawTheme {
                TimelineScreen(viewModel = viewModel)
            }
        }

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("timeline-controls-toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        val zoomBounds = composeRule.onNodeWithTag("timeline-zoom-indicator").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val followBounds = composeRule.onNodeWithTag("timeline-follow-playhead").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Zoom indicator clipped: $zoomBounds vs $rootBounds", zoomBounds.right <= rootBounds.right)
        assertTrue("Follow playhead clipped: $followBounds vs $rootBounds", followBounds.right <= rootBounds.right)

        composeRule.onNodeWithTag("timeline-viewport").performTouchInput {
            swipeLeft(startX = width * 0.85f, endX = width * 0.25f, durationMillis = 200L)
        }
        composeRule.waitForIdle()

        val initialClips = composeRule.runOnIdle { viewModel.arrangement.value.clips }
        val expectedTrack = composeRule.runOnIdle { viewModel.selectedTrack.value }
        val scrollBeforeDrawer =
            composeRule
                .onNodeWithTag("timeline-viewport")
                .fetchSemanticsNode()
                .config[TimelineScrollPxSemanticsKey]
        assertTrue("Expected viewport to scroll horizontally before opening drawer", scrollBeforeDrawer > 0f)

        composeRule.onNodeWithTag("timeline-source-drawer-toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertIsDisplayed()

        composeRule
            .onNode(hasText("Patterns") and hasAnyAncestor(hasTestTag("timeline-source-drawer-tabs")))
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("timeline-drawer-place-pattern-0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()
        val afterPlaceClips = composeRule.runOnIdle { viewModel.arrangement.value.clips }
        assertEquals(initialClips.size + 1, afterPlaceClips.size)
        val addedClip = afterPlaceClips.last() as PatternClip
        assertEquals(expectedTrack, addedClip.trackIndex)
        assertEquals(0, addedClip.patternId)

        composeRule.onNodeWithContentDescription("Undo (Ctrl+Z)").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        val afterUndoClips = composeRule.runOnIdle { viewModel.arrangement.value.clips }
        assertEquals(initialClips.size, afterUndoClips.size)

        // Tap-to-arm Pad Draw from drawer + verify scroll isolation inside drawer grid
        composeRule.onNodeWithTag("timeline-source-drawer-toggle").performClick()
        composeRule.waitForIdle()
        composeRule
            .onNode(hasText("Pads") and hasAnyAncestor(hasTestTag("timeline-source-drawer-tabs")))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer-pads").performTouchInput {
            swipeUp(startY = height * 0.8f, endY = height * 0.2f, durationMillis = 200L)
            swipeLeft(startX = width * 0.85f, endX = width * 0.15f, durationMillis = 200L)
        }
        composeRule.waitForIdle()

        val scrollAfterDrawerInteraction =
            composeRule
                .onNodeWithTag("timeline-viewport")
                .fetchSemanticsNode()
                .config[TimelineScrollPxSemanticsKey]
        assertEquals(scrollBeforeDrawer, scrollAfterDrawerInteraction, 0.5f)

        composeRule.onNodeWithTag("timeline-source-drawer-scrim").performTouchInput {
            click(Offset(x = 8f, y = centerY))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()

        composeRule.onNodeWithTag("timeline-source-drawer-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-drawer-pad-A2").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(TimelineTool.DRAW_PAD, viewModel.tool.value)
            assertEquals(1, PadSelectionStore.selectedPad.value)
        }
        composeRule.onNodeWithTag("timeline-source-chip-A2").assertIsSelected()

        composeRule.onNodeWithTag("timeline-source-drawer-toggle").performClick()
        composeRule.waitForIdle()
        composeRule
            .onNode(hasText("Patterns") and hasAnyAncestor(hasTestTag("timeline-source-drawer-tabs")))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-drawer-draw-pattern-1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline-source-drawer").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(TimelineTool.DRAW_PATTERN, viewModel.tool.value)
            assertEquals(1, PatternSelectionStore.selectedPattern.value)
        }
        composeRule.onNodeWithTag("timeline-source-chip-P2").assertIsSelected()
    }
}
