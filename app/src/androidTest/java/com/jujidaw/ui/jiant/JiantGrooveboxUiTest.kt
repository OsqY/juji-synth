package com.jujidaw.ui.jiant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.jujidaw.audio.fimba.FimbaModuleBackend
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.ui.synth.SynthScreen
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class JiantGrooveboxUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        TrackInstrumentRegistry.clear()
        FeluccaTrackSessionStore.clear()
        TrackInstrumentRegistry.registerModule(JiantModuleBackend)
        TrackInstrumentRegistry.registerModule(FimbaModuleBackend)
        ActiveTrackStore.selectTrack(0, focusTrack = true)
    }

    @After
    fun tearDown() {
        TrackInstrumentRegistry.clear()
        FeluccaTrackSessionStore.clear()
        TrackInstrumentRegistry.registerModule(JiantModuleBackend)
        TrackInstrumentRegistry.registerModule(FimbaModuleBackend)
    }

    @Test
    fun synthScreen_jiantDefaultsToGrooveboxAndMidiLearnSwitchesToQuickCcs() {
        composeRule.setContent {
            JujiDawTheme {
                SynthScreen()
            }
        }

        composeRule.onNodeWithTag("shape-instrument-fm1-picker").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("shape-instrument-module-jiant").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("shape-instrument-fm1-picker").assertIsSelected()

        composeRule.onNodeWithTag("jiant-mode-groovebox").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("jiant-groovebox-root").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-oled-display").assertIsDisplayed()

        // Tapping MIDI in Groovebox seamlessly opens Quick CCs in Learn mode.
        composeRule.onNodeWithTag("synth-midi").performClick()
        composeRule.onNodeWithTag("jiant-mode-ccs").assertIsSelected()
        composeRule.onNodeWithTag("module-device-root").assertIsDisplayed()

        composeRule.onNodeWithTag("jiant-mode-groovebox").performClick()
        composeRule.onNodeWithTag("jiant-mode-groovebox").assertIsSelected()
        composeRule.onNodeWithTag("jiant-groovebox-root").assertIsDisplayed()

        // Tapping Quick CCs directly opens the bottom mini-keyboard for immediate auditioning.
        composeRule.onNodeWithTag("jiant-mode-ccs").performClick()
        composeRule.onNodeWithTag("jiant-mode-ccs").assertIsSelected()
        composeRule.onNodeWithTag("module-device-root").assertIsDisplayed()
        composeRule.onNodeWithTag("shape-mini-keyboard").assertIsDisplayed()
    }

    @Test
    fun jiantGroovebox_controlsDialogsTouchTargetsAndPortrait360dpLayout() {
        var channel by mutableIntStateOf(0)

        composeRule.setContent {
            JujiDawTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 760.dp)) {
                    JiantGrooveboxView(
                        trackIndex = 0,
                        assignedChannel = channel,
                        onAssignChannel = { channel = it },
                        onResampleToArrange = { _, _, _ -> },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("jiant-daw-bridge").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-clock-sync-toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-gene-button").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-resample-button").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-oled-display").assertIsDisplayed()

        val interactiveTags =
            listOf(
                "jiant-clock-sync-toggle",
                "jiant-gene-button",
                "jiant-resample-button",
                "jiant-enc-select",
                "jiant-enc-k1",
                "jiant-enc-k4",
                "jiant-tab-panel",
                "jiant-keys-scroll-left",
                "jiant-keys-scroll-right",
                "jiant-keys-toggle",
                "jiant-key-0",
            )

        interactiveTags.forEach { tag ->
            if (tag == "jiant-key-0") {
                // Ensure the outer verticalScroll reveals the entire mini-keyboard card before inner-key checks.
                composeRule.onNodeWithTag("jiant-mini-keyboard").performScrollTo()
            }
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            val bounds = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            assertTrue("$tag right edge ${bounds.right} exceeds 360dp", bounds.right <= 360.dp)
            assertTrue("$tag left edge ${bounds.left} < 0dp", bounds.left >= 0.dp)
            val width = bounds.right - bounds.left
            val height = bounds.bottom - bounds.top
            assertTrue("$tag width $width < 44dp", width >= 44.dp)
            assertTrue("$tag height $height < 44dp", height >= 44.dp)
        }

        // Exercise encoder drag, encoder swipe, panel button tap, and mini-key tap safely.
        composeRule.onNodeWithTag("jiant-enc-select").performScrollTo().performTouchInput {
            swipeUp()
            swipeLeft()
        }
        composeRule.onNodeWithTag("jiant-tab-panel").performScrollTo().performClick()
        composeRule.onNodeWithTag("jiant-btn-play").performScrollTo().performTouchInput { click() }
        composeRule.onNodeWithTag("jiant-mini-keyboard").performScrollTo()
        composeRule.onNodeWithTag("jiant-key-0").performScrollTo().performTouchInput { click() }

        // Toggle keyboard visibility cleanly.
        composeRule.onNodeWithTag("jiant-keys-toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("jiant-keys-toggle").performClick()

        composeRule.onNodeWithTag("jiant-gene-button").performScrollTo().performClick()
        composeRule.onNodeWithTag("jiant-gene-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-gene-seed-roll").performClick()
        composeRule.onNodeWithTag("jiant-gene-confirm").performClick()

        composeRule.onNodeWithTag("jiant-resample-button").performScrollTo().performClick()
        composeRule.onNodeWithTag("jiant-resample-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-resample-len-1").performClick()
        composeRule.onNodeWithTag("jiant-resample-dest-pad").assertIsDisplayed()
        composeRule.onNodeWithTag("jiant-resample-dest-arrange").performClick()
        composeRule.onNodeWithTag("jiant-resample-autoplay").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("jiant-resample-start").performClick()
    }
}
