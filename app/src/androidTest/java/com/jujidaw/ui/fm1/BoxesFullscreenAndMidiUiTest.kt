package com.jujidaw.ui.fm1

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.x0x.X0xModuleBackend
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class BoxesFullscreenAndMidiUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        TrackInstrumentRegistry.clear()
        TrackInstrumentRegistry.registerModule(X0xModuleBackend)
        TrackInstrumentRegistry.setTrackSource(0, TrackSoundSource.FirmwareModule("x0x", 0))
    }

    @After
    fun tearDown() {
        TrackInstrumentRegistry.clear()
    }

    @Test
    fun fullscreenCollapsesTopBoxesEncodersAndKeysAndKeepsOledAndPanel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val router = MidiRouter(MidiMappingStore(context))

        composeRule.setContent {
            JujiDawTheme {
                BoxesScreen(
                    selectedTrack = 0,
                    onSelectTrack = {},
                    midiRouter = router,
                )
            }
        }

        composeRule.onNodeWithTag("boxes-module-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-daw-bridge").assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-enc-k1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-mini-keyboard").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("x0x-fullscreen-toggle").performScrollTo().performClick()

        composeRule.onNodeWithTag("x0x-fullscreen-root").assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-oled-display").assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-btn-play").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("boxes-module-selector").assertDoesNotExist()
        composeRule.onNodeWithTag("x0x-daw-bridge").assertDoesNotExist()
        composeRule.onNodeWithTag("x0x-enc-k1").assertDoesNotExist()
        composeRule.onNodeWithTag("x0x-mini-keyboard").assertDoesNotExist()

        composeRule.onNodeWithTag("x0x-fullscreen-exit").performClick()
        composeRule.onNodeWithTag("boxes-module-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("x0x-enc-k1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun midiLearnArmsEncoderAndPanelButtonInBoxBank() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val router = MidiRouter(MidiMappingStore(context))

        composeRule.setContent {
            JujiDawTheme {
                BoxesScreen(
                    selectedTrack = 0,
                    onSelectTrack = {},
                    midiRouter = router,
                )
            }
        }

        composeRule.onNodeWithTag("boxes-midi-learn-toggle").performClick()
        composeRule.onNodeWithTag("x0x-midi-learn-banner").assertIsDisplayed()

        composeRule.onNodeWithTag("x0x-enc-k1").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1), router.learnTarget)
        }
        router.processCc(ccNumber = 21, value = 0.25f)

        composeRule.runOnIdle {
            assertTrue(
                router.mappings.value.any {
                    it.ccNumber == 21 &&
                        it.effectiveBankId() == "x0x" &&
                        it.effectiveTarget() == MidiTarget.Fm1EncoderTarget("x0x", Fm1NativeBridge.ENC_K1)
                },
            )
        }

        composeRule.onNodeWithTag("x0x-tab-panel").performScrollTo().performClick()
        composeRule.onNodeWithTag("x0x-btn-play").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY), router.learnTarget)
        }
        router.processCc(ccNumber = 22, value = 1.0f)

        composeRule.runOnIdle {
            assertTrue(
                router.mappings.value.any {
                    it.ccNumber == 22 &&
                        it.effectiveBankId() == "x0x" &&
                        it.effectiveTarget() == MidiTarget.Fm1ButtonTarget("x0x", Fm1NativeBridge.BTN_PLAY)
                },
            )
        }
    }
}
