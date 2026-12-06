package com.jujidaw.ui.main

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MainScreenLayoutTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setOrientation(requested: Int, expected: Int) {
        composeRule.activity.requestedOrientation = requested
        composeRule.waitUntil(5_000) {
            composeRule.activity.resources.configuration.orientation == expected
        }
    }

    @Test
    fun landscapeArrangeStartsWithThreeWorkspacesAndCollapsedTimelineControls() {
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        composeRule.setContent { JujiDawTheme { MainScreen() } }

        val screenWidth = composeRule.activity.resources.displayMetrics.widthPixels.toFloat()
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("studio-workspace-create").assertIsDisplayed()
        composeRule.onNodeWithTag("studio-workspace-mix").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline-controls-toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline-zoom-indicator").assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)

        val bpmBounds = composeRule.onNodeWithTag("studio-bpm-scrubber").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val menuBounds = composeRule.onNodeWithTag("studio-utility-button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("BPM scrubber clipped: $bpmBounds vs $screenWidth", bpmBounds.right <= screenWidth)
        assertTrue("Menu button clipped: $menuBounds vs $screenWidth", menuBounds.right <= screenWidth)
    }

    @Test
    fun allThreeWorkspacesAndCreateSubModesFitWithSingleTransportInLandscape() {
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        composeRule.setContent { JujiDawTheme { MainScreen() } }

        val screenWidth = composeRule.activity.resources.displayMetrics.widthPixels.toFloat()

        // 1. Arrange -> Timeline
        composeRule.onNodeWithTag("studio-workspace-arrange").performClick().assertIsSelected()
        val timelineBounds = composeRule.onNodeWithTag("timeline-viewport").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("arrange extends past screen: $timelineBounds", timelineBounds.right <= screenWidth)
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)

        // 2. Create -> Perform (Pads & Keys), Shape (Synth), Sequence (Sequencer)
        composeRule.onNodeWithTag("studio-workspace-create").performClick().assertIsSelected()
        val padsBounds = composeRule.onNodeWithTag("pads-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("pads extends past screen: $padsBounds", padsBounds.right <= screenWidth)

        composeRule.onNode(hasText("Keys") and hasAnyAncestor(hasTestTag("create-perform-selector"))).performClick()
        val keysBounds = composeRule.onNodeWithTag("keyboard-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("keyboard extends past screen: $keysBounds", keysBounds.right <= screenWidth)

        composeRule.onNode(hasText("Shape") and hasAnyAncestor(hasTestTag("create-submode-selector"))).performClick()
        val synthBounds = composeRule.onNodeWithTag("synth-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("synth extends past screen: $synthBounds", synthBounds.right <= screenWidth)

        composeRule.onNode(hasText("Sequence") and hasAnyAncestor(hasTestTag("create-submode-selector"))).performClick()
        val seqBounds = composeRule.onNodeWithTag("sequencer-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("sequencer extends past screen: $seqBounds", seqBounds.right <= screenWidth)
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)

        composeRule.onNode(hasText("Boxes") and hasAnyAncestor(hasTestTag("create-submode-selector"))).performClick()
        val boxesBounds = composeRule.onNodeWithTag("boxes-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("boxes extends past screen: $boxesBounds", boxesBounds.right <= screenWidth)

        // 3. Mix -> Mixer
        composeRule.onNodeWithTag("studio-workspace-mix").performClick().assertIsSelected()
        val mixerBounds = composeRule.onNodeWithTag("mixer-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("mixer extends past screen: $mixerBounds", mixerBounds.right <= screenWidth)
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)
    }

    @Test
    fun utilityDrawerOpensSwitchesDestinationsAndDismissesViaCloseAndScrim() {
        composeRule.setContent { JujiDawTheme { MainScreen() } }

        // Closed by default
        composeRule.onNodeWithTag("studio-utility-drawer").assertDoesNotExist()

        composeRule.onNodeWithTag("studio-utility-button").performClick()
        composeRule.onNodeWithTag("studio-utility-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("project-root").assertIsDisplayed()

        composeRule.onNode(hasText("Settings") and hasAnyAncestor(hasTestTag("studio-utility-tabs"))).performClick()
        composeRule.onNodeWithTag("settings-root").assertIsDisplayed()

        composeRule.onNode(hasText("Help") and hasAnyAncestor(hasTestTag("studio-utility-tabs"))).performClick()
        composeRule.onNodeWithTag("studio-quick-help").assertIsDisplayed()

        // Dismiss via Close button
        composeRule.onNodeWithContentDescription("Close Studio Menu").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio-utility-drawer").assertDoesNotExist()

        // Reopen and dismiss via exposed left edge of scrim without switching active Arrange workspace
        composeRule.onNodeWithTag("studio-utility-button").performClick()
        composeRule.onNodeWithTag("studio-utility-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("studio-utility-scrim").performTouchInput {
            click(Offset(x = 8f, y = centerY))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio-utility-drawer").assertDoesNotExist()
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsSelected()
    }

    @Test
    fun portraitShowsThreeWorkspaceBottomBarAndTransportWithoutClipping() {
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        composeRule.setContent { JujiDawTheme { MainScreen() } }

        val screenWidth = composeRule.activity.resources.displayMetrics.widthPixels.toFloat()
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("studio-workspace-create").assertIsDisplayed()
        composeRule.onNodeWithTag("studio-workspace-mix").assertIsDisplayed()

        val timelineBounds = composeRule.onNodeWithTag("timeline-viewport").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val bpmBounds = composeRule.onNodeWithTag("studio-bpm-scrubber").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val menuBounds = composeRule.onNodeWithTag("studio-utility-button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("portrait timeline clipped: $timelineBounds vs $screenWidth", timelineBounds.right <= screenWidth)
        assertTrue("portrait BPM scrubber clipped: $bpmBounds vs $screenWidth", bpmBounds.right <= screenWidth)
        assertTrue("portrait menu button clipped: $menuBounds vs $screenWidth", menuBounds.right <= screenWidth)
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)
    }
}
