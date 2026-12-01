package com.jujidaw.ui.timeline

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.JujiDawApp
import com.jujidaw.model.Arrangement
import com.jujidaw.model.PPQ
import com.jujidaw.model.TransportPosition
import com.jujidaw.ui.main.StudioTransportBar
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimelineLoopAndDoubleStopTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun invertedLoopSettersNormalizeSafelyAndExposeRulerLoopHandles() {
        val controller = JujiDawApp.instance.transportController
        val prevArrangement = controller.arrangement
        try {
            controller.loadArrangement(Arrangement(loopEnabled = true, loopStartTick = 0L, loopEndTick = PPQ * 4L))
            val vm = TimelineViewModel(controller)

            composeRule.setContent {
                JujiDawTheme { TimelineScreen(viewModel = vm) }
            }
            composeRule.waitForIdle()

            // Invoking setLoopStart past current loopEndTick must normalize instead of crashing.
            composeRule.runOnUiThread {
                vm.seekToTick(PPQ * 8L)
                vm.setLoopStartToPlayhead()
            }
            composeRule.waitForIdle()
            val afterStart = vm.arrangement.value
            assertTrue("Expected normalized start < end: $afterStart", afterStart.loopStartTick < afterStart.loopEndTick)

            // Invoking setLoopEnd before loopStartTick must normalize cleanly and be undoable in 1 step.
            composeRule.runOnUiThread {
                vm.seekToTick(PPQ * 2L)
                vm.setLoopEndToPlayhead()
            }
            composeRule.waitForIdle()
            val afterEnd = vm.arrangement.value
            assertTrue("Expected normalized start < end: $afterEnd", afterEnd.loopStartTick < afterEnd.loopEndTick)

            composeRule.onNodeWithTag("timeline-loop-handle-start").assertIsDisplayed()
            composeRule.onNodeWithTag("timeline-loop-handle-end").assertIsDisplayed()

            val beforeDragEnd = vm.arrangement.value.loopEndTick
            composeRule.onNodeWithTag("timeline-loop-handle-end").performTouchInput {
                swipeRight(startX = centerX, endX = centerX + 180f)
            }
            composeRule.waitForIdle()
            val afterDragEnd = vm.arrangement.value.loopEndTick
            assertTrue("Expected dragging end handle right to extend loopEndTick", afterDragEnd > beforeDragEnd)
            assertTrue(vm.canUndo.value)
            // Single undo restores the pre-drag loop range (1 gesture = 1 undo transaction)
            composeRule.runOnUiThread { vm.undo() }
            composeRule.waitForIdle()
            assertEquals(beforeDragEnd, vm.arrangement.value.loopEndTick)

            // Dragging end handle far past viewport edge must still commit cleanly and leave gestures responsive.
            composeRule.onNodeWithTag("timeline-loop-handle-end").performTouchInput {
                swipeRight(startX = centerX, endX = centerX + 2400f)
            }
            composeRule.waitForIdle()
            assertTrue(vm.arrangement.value.loopEndTick > beforeDragEnd)

            // Regression: loopEndTick < BAR minSpan + dragging L under BAR snap must NOT throw IllegalArgumentException.
            composeRule.runOnUiThread {
                vm.setSnap(TimelineViewModel.Snap.SIXTEENTH)
                vm.setLoopRange(0L, 480L)
                vm.setSnap(TimelineViewModel.Snap.BAR)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("timeline-loop-handle-start").performTouchInput {
                swipeLeft(startX = centerX, endX = centerX - 100f)
            }
            composeRule.waitForIdle()
            assertTrue(vm.arrangement.value.loopStartTick < vm.arrangement.value.loopEndTick)
        } finally {
            controller.loadArrangement(prevArrangement)
        }
    }

    @Test
    fun timelineFullscreenPillDoubleStopRewindsToBarOne() {
        val controller = JujiDawApp.instance.transportController
        try {
            composeRule.setContent {
                JujiDawTheme {
                    TimelineFullscreenPill(
                        tool = TimelineTool.SELECT,
                        onCycleTool = {},
                        onOpenSourceDrawer = {},
                        onExitFullscreen = {},
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.runOnUiThread {
                controller.seek(TransportPosition(bar = 1, beat = 2, tick = 0))
                controller.play()
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithContentDescription("Stop").performClick()
            composeRule.waitForIdle()
            assertFalse(controller.transportState.playing)

            composeRule.onNodeWithContentDescription("Stop").performClick()
            composeRule.waitForIdle()
            assertEquals(TransportPosition(0, 0, 0), controller.transportState.position)
        } finally {
            controller.restart()
        }
    }

    @Test
    fun studioTransportDoubleStopRewindsToBarOne() {
        val controller = JujiDawApp.instance.transportController
        try {
            composeRule.setContent {
                JujiDawTheme {
                    StudioTransportBar(onOpenUtility = {})
                }
            }
            composeRule.waitForIdle()

            composeRule.runOnUiThread {
                controller.seek(TransportPosition(bar = 2, beat = 3, tick = 0))
                controller.play()
            }
            composeRule.waitForIdle()

            // First Stop halts playback without losing current beat
            composeRule.onNodeWithContentDescription("Stop").performClick()
            composeRule.waitForIdle()
            assertFalse(controller.transportState.playing)

            // Second Stop rewinds to bar 1.1.0 (0-based 0.0.0)
            composeRule.onNodeWithContentDescription("Stop").performClick()
            composeRule.waitForIdle()
            assertEquals(TransportPosition(0, 0, 0), controller.transportState.position)
        } finally {
            controller.restart()
        }
    }
}
