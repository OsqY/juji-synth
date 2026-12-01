package com.jujidaw.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SootContinuousControlsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun sootDial_dragUpIncreasesValue_andDoubleTapResetsToDefault() {
        var latestValue = 0.25f

        composeTestRule.setContent {
            JujiDawTheme {
                var value by remember { mutableFloatStateOf(0.25f) }
                SootDial(
                    value = value,
                    onValueChange = {
                        value = it
                        latestValue = it
                    },
                    label = "Cutoff",
                    defaultValue = 0.5f,
                    modifier = Modifier.testTag("dial-cutoff"),
                )
            }
        }

        val node = composeTestRule.onNodeWithTag("dial-cutoff")
        node.assertWidthIsAtLeast(44.dp)
        node.assertHeightIsAtLeast(44.dp)

        node.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 80f)
        }
        composeTestRule.runOnIdle {
            assertTrue("Expected upward drag to increase dial value above 0.25, got $latestValue", latestValue > 0.25f)
        }

        node.performTouchInput {
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.runOnIdle {
            assertEquals(0.5f, latestValue, 1e-3f)
        }
        node.assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f))
    }

    @Test
    fun sootDial_disabledIgnoresDragAndDoubleTap() {
        var calls = 0

        composeTestRule.setContent {
            JujiDawTheme {
                SootDial(
                    value = 0.3f,
                    onValueChange = { calls++ },
                    label = "Resonance",
                    defaultValue = 0.8f,
                    enabled = false,
                    modifier = Modifier.testTag("dial-disabled"),
                )
            }
        }

        val node = composeTestRule.onNodeWithTag("dial-disabled")
        node.assertIsNotEnabled()
        node.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 60f)
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.runOnIdle {
            assertEquals(0, calls)
        }
    }

    @Test
    fun sootFader_verticalDragChangesValue_andDoubleTapResetsToUnity() {
        var latestValue = 0.4f

        composeTestRule.setContent {
            JujiDawTheme {
                var value by remember { mutableFloatStateOf(0.4f) }
                SootFader(
                    value = value,
                    onValueChange = {
                        value = it
                        latestValue = it
                    },
                    defaultValue = 5f / 6f,
                    label = "CH 1",
                    modifier = Modifier.testTag("fader-ch1"),
                )
            }
        }

        val node = composeTestRule.onNodeWithTag("fader-ch1")
        node.assertWidthIsAtLeast(44.dp)

        node.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 60f)
        }
        composeTestRule.runOnIdle {
            assertTrue("Expected upward drag to raise fader above 0.4, got $latestValue", latestValue > 0.4f)
        }

        node.performTouchInput {
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.runOnIdle {
            assertEquals(5f / 6f, latestValue, 1e-3f)
        }
    }

    @Test
    fun sootFader_horizontalDragChangesValue_andDisabledIgnoresDrag() {
        var latestHorizontal = 0.2f
        var disabledCalls = 0

        composeTestRule.setContent {
            JujiDawTheme {
                var horizontal by remember { mutableFloatStateOf(0.2f) }
                Column {
                    SootFader(
                        value = horizontal,
                        onValueChange = {
                            horizontal = it
                            latestHorizontal = it
                        },
                        orientation = SootFaderOrientation.Horizontal,
                        label = "Send",
                        modifier = Modifier.width(200.dp).testTag("fader-horiz"),
                    )
                    SootFader(
                        value = 0.5f,
                        onValueChange = { disabledCalls++ },
                        label = "Locked",
                        enabled = false,
                        modifier = Modifier.testTag("fader-disabled"),
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("fader-horiz").performTouchInput {
            swipeRight(startX = centerX - 40f, endX = centerX + 60f)
        }
        composeTestRule.runOnIdle {
            assertTrue("Expected rightward drag to raise horizontal fader > 0.2, got $latestHorizontal", latestHorizontal > 0.2f)
        }

        val disabledNode = composeTestRule.onNodeWithTag("fader-disabled")
        disabledNode.assertIsNotEnabled()
        disabledNode.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 60f)
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.runOnIdle {
            assertEquals(0, disabledCalls)
        }
    }

    @Test
    fun sootFader_peakMeterReadsOnlyInDrawPhaseWithoutRecomposing() {
        val peakState = mutableFloatStateOf(0.1f)
        val compositions = mutableIntStateOf(0)
        var inComposition = false
        var readDuringComposition = false
        var peakReads = 0

        composeTestRule.setContent {
            JujiDawTheme {
                inComposition = true
                SideEffect {
                    inComposition = false
                    compositions.intValue += 1
                }
                SootFader(
                    value = 0.8f,
                    onValueChange = {},
                    peakLevel = {
                        if (inComposition) readDuringComposition = true
                        peakReads += 1
                        peakState.floatValue
                    },
                    label = "Master",
                    modifier = Modifier.testTag("fader-master"),
                )
            }
        }

        composeTestRule.waitForIdle()
        val initialCompositions = compositions.intValue
        val readsAfterInitialDraw = peakReads
        assertTrue("Expected peakLevel to be read during draw pass", readsAfterInitialDraw >= 1)
        assertFalse("peakLevel must not be read during composition", readDuringComposition)

        composeTestRule.runOnIdle { peakState.floatValue = 0.65f }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { peakState.floatValue = 0.96f }
        composeTestRule.waitForIdle()

        assertTrue("Expected peak meter redraw reads to increase across frames", peakReads > readsAfterInitialDraw)
        assertFalse("peakLevel must remain draw-phase only across updates", readDuringComposition)
        assertEquals(initialCompositions, compositions.intValue)
    }

    @Test
    fun sootFader_retainsMinimumHeightInsideScrollContainer_andRespectsBoundedHeight() {
        composeTestRule.setContent {
            JujiDawTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SootFader(
                        value = 0.5f,
                        onValueChange = {},
                        label = "Scrollable",
                        modifier = Modifier.testTag("fader-in-scroll"),
                    )
                    SootFader(
                        value = 0.5f,
                        onValueChange = {},
                        label = "Tall",
                        modifier = Modifier.height(240.dp).testTag("fader-tall"),
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("fader-in-scroll").assertHeightIsAtLeast(140.dp)
        composeTestRule.onNodeWithTag("fader-tall").assertHeightIsAtLeast(239.dp)
    }

    @Test
    fun sootFader_singleTapMovesToPosition_whileDoubleTapResetsToUnity() {
        var latestValue = 5f / 6f

        composeTestRule.setContent {
            JujiDawTheme {
                var value by remember { mutableFloatStateOf(5f / 6f) }
                SootFader(
                    value = value,
                    onValueChange = {
                        value = it
                        latestValue = it
                    },
                    defaultValue = 5f / 6f,
                    label = "CH 1",
                    modifier = Modifier.height(200.dp).testTag("fader-tap"),
                )
            }
        }

        val node = composeTestRule.onNodeWithTag("fader-tap")
        node.performTouchInput { click(position = Offset(centerX, height * 0.75f)) }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            assertTrue("Expected lower-half tap to move below unity (5/6), got $latestValue", latestValue < 0.5f)
        }

        node.performTouchInput { doubleClick(position = Offset(centerX, centerY)) }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            assertEquals(5f / 6f, latestValue, 1e-3f)
        }
    }
}
