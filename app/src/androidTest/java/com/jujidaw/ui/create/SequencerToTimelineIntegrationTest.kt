package com.jujidaw.ui.create

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.JujiDawApp
import com.jujidaw.model.PatternClip
import com.jujidaw.ui.main.MainScreen
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SequencerToTimelineIntegrationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sequencerPlacesPatternOnTimelineAsOneUndoableTransaction() {
        composeRule.setContent {
            JujiDawTheme {
                MainScreen()
            }
        }
        composeRule.waitForIdle()

        val initialClips = composeRule.runOnIdle { JujiDawApp.instance.transportController.arrangement.clips.size }

        composeRule.onNodeWithTag("studio-workspace-create").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule
            .onNode(hasText("Sequence") and hasAnyAncestor(hasTestTag("create-submode-selector")))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Single Play button across app shell + unclipped >= 44dp Place on Timeline control
        composeRule.onAllNodesWithContentDescription("Play").assertCountEquals(1)
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val minimumPx = 44f * composeRule.activity.resources.displayMetrics.density
        val placeBounds =
            composeRule.onNodeWithTag("sequencer-place-timeline").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Place on Timeline width < 44dp: $placeBounds", placeBounds.width >= minimumPx)
        assertTrue("Place on Timeline height < 44dp: $placeBounds", placeBounds.height >= minimumPx)
        assertTrue("Place on Timeline clipped: $placeBounds vs $rootBounds", placeBounds.right <= rootBounds.right)

        composeRule.onNodeWithTag("sequencer-pattern-0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sequencer-place-timeline").performClick()
        composeRule.waitForIdle()

        val afterPlaceClips = composeRule.runOnIdle { JujiDawApp.instance.transportController.arrangement.clips }
        assertEquals(initialClips + 1, afterPlaceClips.size)
        val placedClip = afterPlaceClips.last() as PatternClip
        assertEquals(0, placedClip.patternId)

        // Switching to Arrange and tapping Undo once removes the placed clip in 1 atomic transaction.
        composeRule.onNodeWithTag("studio-workspace-arrange").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Undo (Ctrl+Z)").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        val afterUndoClips = composeRule.runOnIdle { JujiDawApp.instance.transportController.arrangement.clips }
        assertEquals(initialClips, afterUndoClips.size)
    }
}
