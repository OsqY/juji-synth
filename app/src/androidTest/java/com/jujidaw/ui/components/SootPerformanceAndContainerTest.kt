package com.jujidaw.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.theme.JujiDawTheme
import com.jujidaw.ui.theme.SootTrackHues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SootPerformanceAndContainerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun sootPad_pressEmitsClampedVelocityAndReleaseFires() {
        var lastVelocity = -1f
        var releaseCount = 0

        composeTestRule.setContent {
            JujiDawTheme {
                SootPad(
                    label = "808 Kick",
                    sublabel = "C1",
                    accentColor = SootTrackHues.first(),
                    isPressed = false,
                    onPress = { velocity -> lastVelocity = velocity },
                    onRelease = { releaseCount++ },
                    modifier = Modifier.testTag("pad-kick"),
                )
            }
        }

        val pad = composeTestRule.onNodeWithTag("pad-kick")
        pad.assertWidthIsAtLeast(64.dp)
        pad.assertHeightIsAtLeast(64.dp)
        pad.performTouchInput { click() }

        composeTestRule.runOnIdle {
            assertTrue("Expected clamped velocity in 0.05..1.0, got $lastVelocity", lastVelocity in 0.05f..1f)
            assertEquals(1, releaseCount)
        }
    }

    @Test
    fun sootStepCell_togglesAndExposesMinimumTouchTarget() {
        composeTestRule.setContent {
            JujiDawTheme {
                var active by remember { mutableStateOf(false) }
                SootStepCell(
                    active = active,
                    isCurrentStep = true,
                    accentColor = SootTrackHues[1],
                    onToggle = { active = !active },
                    isBeatStart = true,
                    modifier = Modifier.testTag("step-0"),
                )
            }
        }

        val cell = composeTestRule.onNodeWithTag("step-0")
        cell.assertWidthIsAtLeast(44.dp)
        cell.assertHeightIsAtLeast(44.dp)
        cell.assertIsOff()
        cell.performClick()
        cell.assertIsOn()
    }

    @Test
    fun sootSectionCard_rendersOptionalTitleTrailingAndContent() {
        composeTestRule.setContent {
            JujiDawTheme {
                SootSectionCard(
                    title = "Filter",
                    headerTrailing = { Text("LPF") },
                ) {
                    Text("Cutoff Controls")
                }
            }
        }

        composeTestRule.onNodeWithText("FILTER").assertIsDisplayed()
        composeTestRule.onNodeWithText("LPF").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cutoff Controls").assertIsDisplayed()
    }

    @Test
    fun sootSlidePanel_showsWhenVisible_blocksBackgroundClicks_andDismissesViaCloseAction() {
        var backgroundClicks = 0

        composeTestRule.setContent {
            JujiDawTheme {
                var visible by remember { mutableStateOf(true) }
                Box {
                    Box(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .testTag("behind-panel")
                                .clickable { backgroundClicks++ },
                    )
                    SootSlidePanel(
                        visible = visible,
                        title = "Sound Catalogue",
                        onDismiss = { visible = false },
                        modifier = Modifier.testTag("slide-panel"),
                    ) {
                        Text("808 Kick")
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Sound Catalogue").assertIsDisplayed()
        composeTestRule.onNodeWithText("808 Kick").assertIsDisplayed()
        // Clicking non-interactive area on the panel must not bleed through to background
        composeTestRule.onNodeWithText("808 Kick").performClick()
        composeTestRule.runOnIdle {
            assertEquals(0, backgroundClicks)
        }
        // Pressing Close with real-touch micro-jitter (down -> moveBy 2px -> up) must still dismiss
        composeTestRule.onNodeWithContentDescription("Close Sound Catalogue").performTouchInput {
            down(center)
            moveBy(Offset(2f, 2f))
            up()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Sound Catalogue").assertDoesNotExist()
        assertEquals(0, backgroundClicks)
    }
}
