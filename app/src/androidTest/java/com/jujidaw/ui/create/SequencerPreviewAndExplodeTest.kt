package com.jujidaw.ui.create

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.JujiDawApp
import com.jujidaw.model.Arrangement
import com.jujidaw.model.NoteEvent
import com.jujidaw.model.PadClip
import com.jujidaw.model.Pattern
import com.jujidaw.model.PatternClip
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.ui.sequencer.SequencerScreen
import com.jujidaw.ui.sequencer.SequencerViewModel
import com.jujidaw.ui.theme.JujiDawTheme
import com.jujidaw.ui.timeline.TimelineScreen
import com.jujidaw.ui.timeline.TimelineViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SequencerPreviewAndExplodeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun enteringSequencerQueuesSelectedPatternForPreviewAndLeavingClearsLauncher() {
        val controller = JujiDawApp.instance.transportController
        val prevPatterns = controller.patterns
        val prevArrangement = controller.arrangement
        val prevPatternSel = com.jujidaw.project.PatternSelectionStore.selectedPattern.value
        try {
            controller.loadPatterns(
                listOf(
                    Pattern(
                        id = 3,
                        name = "Test Pat",
                        notes = listOf(NoteEvent(note = 60, velocity = 0.9f, startTick = 0L, durationTicks = 120L, padIndex = -1, isMelodic = true)),
                    ),
                ),
            )
            com.jujidaw.project.PatternSelectionStore.select(3)

            var showSeq = androidx.compose.runtime.mutableStateOf(true)
            val vm = SequencerViewModel(controller)
            composeRule.setContent {
                JujiDawTheme {
                    if (showSeq.value) {
                        SequencerScreen(viewModel = vm)
                    }
                }
            }
            composeRule.waitForIdle()

            assertTrue(controller.isSequencerMode)
            assertTrue(controller.queuedPatternId == 3 || controller.activePatternId == 3)

            composeRule.runOnUiThread { showSeq.value = false }
            composeRule.waitForIdle()
            assertEquals(-1, controller.activePatternId)
            assertEquals(-1, controller.queuedPatternId)
        } finally {
            controller.clearPatternLauncher()
            controller.loadPatterns(prevPatterns)
            controller.loadArrangement(prevArrangement)
            com.jujidaw.project.PatternSelectionStore.select(prevPatternSel)
        }
    }

    @Test
    fun selectingPatternClipShowsExplodeChipAndUndoesAtomically() {
        val controller = JujiDawApp.instance.transportController
        val prevPatterns = controller.patterns
        val prevArrangement = controller.arrangement
        try {
            controller.loadPatterns(
                listOf(
                    Pattern(
                        id = 0,
                        lengthSteps = 16,
                        notes = listOf(
                            NoteEvent(note = 60, velocity = 1f, startTick = 0L, durationTicks = 120L, padIndex = 0),
                            NoteEvent(note = 62, velocity = 0.8f, startTick = TICKS_PER_STEP.toLong(), durationTicks = 120L, padIndex = 1),
                        ),
                    ),
                ),
            )
            val patClip = PatternClip(id = "pc-exp", trackIndex = 0, startTick = 0L, durationTicks = 4L * TICKS_PER_STEP, patternId = 0)
            controller.loadArrangement(Arrangement(clips = listOf(patClip)))
            val vm = TimelineViewModel(controller)
            composeRule.runOnUiThread {
                vm.selectClip(patClip.id)
            }

            composeRule.setContent {
                JujiDawTheme { TimelineScreen(viewModel = vm) }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("timeline-selection-explode").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.runOnIdle {
                val clips = vm.arrangement.value.clips
                assertEquals(2, clips.size)
                assertTrue(clips.all { it is PadClip })
            }

            vm.undo()
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                val clips = vm.arrangement.value.clips
                assertEquals(1, clips.size)
                assertTrue(clips.single() is PatternClip)
            }
        } finally {
            controller.loadPatterns(prevPatterns)
            controller.loadArrangement(prevArrangement)
        }
    }
}
