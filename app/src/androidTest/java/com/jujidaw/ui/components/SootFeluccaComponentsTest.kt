package com.jujidaw.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SootFeluccaComponentsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun enumSelectorStepsWrapsScrubsAndMeetsTouchTargets() {
        var selected = 0
        composeRule.setContent {
            JujiDawTheme {
                var idx by remember { mutableIntStateOf(0) }
                SootEnumSelector(
                    label = "WAVE",
                    options = listOf("SAW", "SQR", "TRI"),
                    selectedIndex = idx,
                    onSelect = {
                        idx = it
                        selected = it
                    },
                    modifier = Modifier.padding(8.dp).testTag("enum-wave"),
                )
            }
        }

        composeRule.onNodeWithText("SAW").assertIsDisplayed()
        composeRule.onNodeWithTag("enum-wave")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "SAW"))

        // Wrap backward from 0 -> 2
        composeRule.onNodeWithContentDescription("Previous WAVE")
            .assertWidthIsAtLeast(44.dp)
            .assertHeightIsAtLeast(44.dp)
            .performClick()
        composeRule.onNodeWithText("TRI").assertIsDisplayed()
        assertEquals(2, selected)

        // Wrap forward from 2 -> 0
        composeRule.onNodeWithContentDescription("Next WAVE")
            .assertWidthIsAtLeast(44.dp)
            .assertHeightIsAtLeast(44.dp)
            .performClick()
        composeRule.onNodeWithText("SAW").assertIsDisplayed()
        assertEquals(0, selected)

        // Horizontal scrub across value well advances past 0
        composeRule.onNodeWithText("SAW").performTouchInput {
            swipeRight(startX = left + 4f, endX = right + 120f, durationMillis = 150)
        }
        composeRule.runOnIdle {
            assertTrue("Expected horizontal scrub to advance index > 0, got $selected", selected > 0)
        }
    }

    @Test
    fun bipolarDialRespondsToUpDownDragDoubleTapResetAndExposesRangeSemantics() {
        var latest = 0.5f
        composeRule.setContent {
            JujiDawTheme {
                var value by remember { mutableFloatStateOf(0.5f) }
                SootBipolarDial(
                    value = value,
                    onValueChange = {
                        value = it
                        latest = it
                    },
                    label = "INT2",
                    valueText = "0st",
                    centerValue = 0.5f,
                    defaultValue = 0.5f,
                    modifier = Modifier.padding(8.dp).testTag("bipolar-int2"),
                )
            }
        }

        // Target the upper 48.dp Canvas region explicitly (above label/valueText)
        composeRule.onNodeWithTag("bipolar-int2")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(44.dp)
            .assertHeightIsAtLeast(44.dp)
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ProgressBarRangeInfo,
                    ProgressBarRangeInfo(0.5f, 0f..1f),
                ),
            )
            .performTouchInput {
                val canvasBottom = top + 40.dp.toPx()
                val canvasTop = top + 6.dp.toPx()
                swipeUp(startY = canvasBottom, endY = canvasTop, durationMillis = 150)
            }
        composeRule.runOnIdle {
            assertTrue("Expected upward drag to increase value above 0.5, got $latest", latest > 0.5f)
        }

        // Double-tap resets to centre
        composeRule.onNodeWithTag("bipolar-int2").performTouchInput {
            doubleClick(Offset(centerX, top + 24.dp.toPx()))
        }
        composeRule.runOnIdle {
            assertEquals("Expected double-tap to reset to centre", 0.5f, latest, 0.001f)
        }

        // Downward drag moves below centre
        composeRule.onNodeWithTag("bipolar-int2").performTouchInput {
            val canvasTop = top + 8.dp.toPx()
            val canvasBottom = top + 42.dp.toPx()
            swipeDown(startY = canvasTop, endY = canvasBottom, durationMillis = 150)
        }
        composeRule.runOnIdle {
            assertTrue("Expected downward drag to decrease value below 0.5, got $latest", latest < 0.5f)
        }
    }

    @Test
    fun drawbarStripAndChipWaveViewRenderCleanlyAndHandleEdgeInputs() {
        composeRule.setContent {
            JujiDawTheme {
                Column {
                    SootDrawbarStrip(
                        levels = listOf(8, 8, 8, 4, 0, 0, 2, 0, 0),
                        modifier = Modifier.padding(8.dp).testTag("wheel-drawbars"),
                    )
                    SootDrawbarStrip(
                        levels = emptyList(),
                        modifier = Modifier.padding(8.dp).testTag("wheel-drawbars-empty"),
                    )
                    SootChipWaveView(
                        samples = List(32) { i -> if (i < 16) 1f else 0f },
                        waveName = "SQ50",
                        modifier = Modifier.padding(8.dp).testTag("lofi-wave"),
                    )
                    SootChipWaveView(
                        samples = listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f, 2f),
                        waveName = "EDGE",
                        modifier = Modifier.padding(8.dp).testTag("lofi-wave-edge"),
                    )
                }
            }
        }

        composeRule.onNodeWithTag("wheel-drawbars").assertIsDisplayed()
        composeRule.onNodeWithTag("wheel-drawbars-empty").assertIsDisplayed()
        composeRule.onNodeWithTag("lofi-wave").assertIsDisplayed()
        composeRule.onNodeWithTag("lofi-wave-edge").assertIsDisplayed()
        composeRule.onNodeWithText("SQ50").assertIsDisplayed()
    }
}
