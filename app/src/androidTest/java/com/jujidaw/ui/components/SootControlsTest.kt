package com.jujidaw.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SootControlsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun sootToggle_togglesState_andDisabledIgnoresClick() {
        var disabledClicks = 0

        composeTestRule.setContent {
            JujiDawTheme {
                var checked by remember { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SootToggle(
                        checked = checked,
                        onCheckedChange = { checked = it },
                        label = "SOLO",
                        role = SootToggleRole.Solo,
                        modifier = Modifier.testTag("toggle-solo"),
                    )
                    SootToggle(
                        checked = false,
                        onCheckedChange = { disabledClicks++ },
                        label = "REC",
                        role = SootToggleRole.Record,
                        enabled = false,
                        modifier = Modifier.testTag("toggle-rec-disabled"),
                    )
                }
            }
        }

        val solo = composeTestRule.onNodeWithTag("toggle-solo")
        solo.assertWidthIsAtLeast(44.dp)
        solo.assertHeightIsAtLeast(44.dp)
        solo.assertIsOff()
        solo.performClick()
        solo.assertIsOn()

        val disabled = composeTestRule.onNodeWithTag("toggle-rec-disabled")
        disabled.assertIsNotEnabled()
        disabled.performClick()
        composeTestRule.runOnIdle {
            assertEquals(0, disabledClicks)
        }
    }

    @Test
    fun sootSegmentedControl_selectsOption_disabledIgnoresClick_andHandlesEdgeCases() {
        var disabledSelections = 0

        composeTestRule.setContent {
            JujiDawTheme {
                var selected by remember { mutableIntStateOf(0) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SootSegmentedControl(
                        options = listOf("Perform", "Shape", "Sequence"),
                        selectedIndex = selected,
                        onSelect = { selected = it },
                        modifier = Modifier.testTag("seg-create"),
                    )
                    SootSegmentedControl(
                        options = listOf("Locked A", "Locked B"),
                        selectedIndex = 0,
                        onSelect = { disabledSelections++ },
                        enabled = false,
                        modifier = Modifier.testTag("seg-disabled"),
                    )
                    // Edge cases: empty list and out-of-range selectedIndex must not crash
                    SootSegmentedControl(
                        options = emptyList(),
                        selectedIndex = 0,
                        onSelect = {},
                    )
                    SootSegmentedControl(
                        options = listOf("OutA", "OutB"),
                        selectedIndex = 99,
                        onSelect = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Perform").assertIsSelected()
        composeTestRule.onNodeWithText("Sequence").performClick()
        composeTestRule.onNodeWithText("Sequence").assertIsSelected()

        composeTestRule.onNodeWithText("Locked B").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Locked B").performClick()
        composeTestRule.runOnIdle {
            assertEquals(0, disabledSelections)
        }
    }

    @Test
    fun sootValueScrubber_verticalDragStepsValue_doubleTapResets_andDisabledIgnoresDrag() {
        var latestBpm = 120f
        var disabledCalls = 0

        composeTestRule.setContent {
            JujiDawTheme {
                var bpm by remember { mutableFloatStateOf(120f) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SootValueScrubber(
                        label = "BPM",
                        value = bpm,
                        valueRange = 30f..300f,
                        step = 1f,
                        defaultValue = 128f,
                        onValueChange = {
                            bpm = it
                            latestBpm = it
                        },
                        valueFormatter = { "${it.toInt()}" },
                        modifier = Modifier.testTag("scrubber-bpm"),
                    )
                    SootValueScrubber(
                        label = "BARS",
                        value = 4f,
                        valueRange = 1f..16f,
                        step = 1f,
                        onValueChange = { disabledCalls++ },
                        valueFormatter = { "${it.toInt()}" },
                        enabled = false,
                        modifier = Modifier.testTag("scrubber-disabled"),
                    )
                }
            }
        }

        val bpmNode = composeTestRule.onNodeWithTag("scrubber-bpm")
        bpmNode.assertWidthIsAtLeast(44.dp)
        bpmNode.assertHeightIsAtLeast(44.dp)
        bpmNode.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 72f)
        }
        composeTestRule.runOnIdle {
            assertTrue("Expected BPM drag up > 120, got $latestBpm", latestBpm > 120f)
        }

        bpmNode.performTouchInput {
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.runOnIdle {
            assertEquals(128f, latestBpm, 1e-3f)
        }

        val disabledNode = composeTestRule.onNodeWithTag("scrubber-disabled")
        disabledNode.assertIsNotEnabled()
        disabledNode.performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 60f)
        }
        composeTestRule.runOnIdle {
            assertEquals(0, disabledCalls)
        }
    }
}
