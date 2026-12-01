package com.jujidaw.ui.felucca

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.TrackInstrumentKind
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildFeluccaCatalogue
import com.jujidaw.ui.synth.SynthScreen
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FeluccaDeviceUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        FeluccaTrackSessionStore.clear()
        assertTrue(
            "Expected track 0 to acquire a Felucca part",
            FeluccaTrackSessionStore.setTrackInstrument(0, TrackInstrumentKind.FELUCCA),
        )
    }

    @After
    fun tearDown() {
        FeluccaTrackSessionStore.clear()
    }

    @Test
    fun switchingAllSixEnginesUpdatesPagesAndHomeKnobsFromDescriptors() {
        val descriptors = FeluccaTrackSessionStore.descriptors()
        assertEquals(6, descriptors.size)

        composeRule.setContent {
            JujiDawTheme {
                FeluccaDeviceView(trackIndex = 0)
            }
        }

        composeRule.onNodeWithTag("felucca-device-root").assertIsDisplayed()

        for (desc in descriptors) {
            val engineTag = "felucca-engine-${desc.engine.name.lowercase()}"
            composeRule.onNodeWithTag(engineTag).performScrollTo().performClick()
            composeRule.onNodeWithTag(engineTag).assertIsSelected()

            composeRule.onNodeWithTag("felucca-page-0")
                .performScrollTo()
                .assertTextContains(desc.pageTitles[0], substring = true)
            composeRule.onNodeWithTag("felucca-page-1")
                .performScrollTo()
                .assertTextContains(desc.pageTitles[1], substring = true)

            desc.homeKnobs.forEachIndexed { slot, param ->
                val expectedLabel = desc.params.first { it.param == param }.label
                composeRule.onNodeWithTag("felucca-home-knob-$slot")
                    .performScrollTo()
                    .assertTextContains(expectedLabel, substring = true)
            }
        }
    }

    @Test
    fun pageToggleSwapsEditParametersAndShowsContextualVisuals() {
        composeRule.setContent {
            JujiDawTheme {
                FeluccaDeviceView(trackIndex = 0)
            }
        }

        // Default ANALOG page 0 shows E0..E3, page 1 shows E4..E7
        composeRule.onNodeWithTag("felucca-param-e0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("felucca-page-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("felucca-param-e4").performScrollTo().assertIsDisplayed()

        // WHEEL displays 9-bar drawbar strip
        composeRule.onNodeWithTag("felucca-engine-wheel").performScrollTo().performClick()
        composeRule.onNodeWithTag("felucca-wheel-drawbars").performScrollTo().assertIsDisplayed()

        // LOFI preset 3 ("WAVE LEAD") immediately displays 32x4 chip wave view (VOXA) from preset defaults
        composeRule.onNodeWithTag("felucca-engine-lofi").performScrollTo().performClick()
        repeat(3) {
            composeRule.onNodeWithTag("felucca-preset-next").performScrollTo().performClick()
        }
        composeRule.onNodeWithTag("felucca-lofi-wave").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun presetStepperAndMonoTogglePropagateToSessionStore() {
        composeRule.setContent {
            JujiDawTheme {
                FeluccaDeviceView(trackIndex = 0)
            }
        }

        val initialPresetIndex = FeluccaTrackSessionStore.stateForTrack(0)?.presetIndex ?: 0
        composeRule.onNodeWithTag("felucca-preset-next").performScrollTo().performClick()
        composeRule.runOnIdle {
            val nextIndex = FeluccaTrackSessionStore.stateForTrack(0)?.presetIndex
            assertEquals(initialPresetIndex + 1, nextIndex)
        }

        composeRule.onNodeWithTag("felucca-preset-prev").performScrollTo().performClick()
        composeRule.runOnIdle {
            val prevIndex = FeluccaTrackSessionStore.stateForTrack(0)?.presetIndex
            assertEquals(initialPresetIndex, prevIndex)
        }

        // ANALOG preset 0 ("SAW LEAD") starts MONO (1); tapping toggles to POLY (0)
        composeRule.onNodeWithTag("felucca-mono-toggle").performScrollTo().performClick()
        composeRule.runOnIdle {
            val monoVal = FeluccaTrackSessionStore.stateForTrack(0)?.params?.get(FeluccaParam.MONO.nativeId)
            assertEquals(0f, monoVal ?: -1f, 0.01f)
        }
    }

    @Test
    fun synthScreenTrackInstrumentSwitcherSwapsToFeluccaAndBack() {
        FeluccaTrackSessionStore.clear()
        composeRule.setContent {
            JujiDawTheme {
                SynthScreen()
            }
        }

        composeRule.onNodeWithTag("shape-instrument-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("shape-instrument-subtractive").assertIsSelected()
        composeRule.onNodeWithTag("synth-section-tabs").assertIsDisplayed()

        composeRule.onNodeWithTag("shape-instrument-felucca").performClick()
        composeRule.onNodeWithTag("shape-instrument-felucca").assertIsSelected()
        composeRule.onNodeWithTag("felucca-device-root").assertIsDisplayed()
        composeRule.onNodeWithTag("synth-section-tabs").assertDoesNotExist()
        assertEquals(TrackInstrumentKind.FELUCCA, FeluccaTrackSessionStore.instrumentForTrack(0))

        composeRule.onNodeWithTag("shape-instrument-subtractive").performClick()
        composeRule.onNodeWithTag("shape-instrument-subtractive").assertIsSelected()
        composeRule.onNodeWithTag("synth-section-tabs").assertIsDisplayed()
        assertEquals(TrackInstrumentKind.SUBTRACTIVE, FeluccaTrackSessionStore.instrumentForTrack(0))
    }

    @Test
    fun synthScreenKeepsSubtractiveWhenAllEightFeluccaSlotsAreInUse() {
        FeluccaTrackSessionStore.clear()
        for (track in 1..8) {
            assertTrue(FeluccaTrackSessionStore.setTrackInstrument(track, TrackInstrumentKind.FELUCCA))
        }

        composeRule.setContent {
            JujiDawTheme {
                SynthScreen()
            }
        }

        composeRule.onNodeWithTag("shape-instrument-felucca").performClick()
        composeRule.runOnIdle {
            assertEquals(TrackInstrumentKind.SUBTRACTIVE, FeluccaTrackSessionStore.instrumentForTrack(0))
        }
        composeRule.onNodeWithTag("shape-instrument-subtractive").assertIsSelected()
        composeRule.onNodeWithTag("felucca-device-root").assertDoesNotExist()
    }

    @Test
    fun soundCatalogueFiltersAndLoadsFeluccaPreset() {
        FeluccaTrackSessionStore.clear()
        val feluccaItems = buildFeluccaCatalogue(FeluccaTrackSessionStore.descriptors())
        assertTrue("Expected non-empty Felucca catalogue", feluccaItems.isNotEmpty())
        var dismissed = false

        composeRule.setContent {
            JujiDawTheme {
                SoundCatalogueHost(
                    visible = true,
                    presets = emptyList(),
                    activePresetName = "Init",
                    selectedCategory = "All",
                    targetLabel = "Track 1",
                    onSelectCategory = {},
                    onSelectPreset = {},
                    onDismiss = { dismissed = true },
                    feluccaItems = feluccaItems,
                    onSelectFeluccaItem = { item ->
                        if (FeluccaTrackSessionStore.setTrackInstrument(0, TrackInstrumentKind.FELUCCA)) {
                            FeluccaTrackSessionStore.selectEngine(0, item.engine, item.presetIndex)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("sound-catalogue-source-all").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-synth").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-source-felucca").assertIsDisplayed().performClick()

        val firstItem = feluccaItems.first()
        val itemTag = "sound-catalogue-felucca-${firstItem.engine.name.lowercase()}-${firstItem.presetIndex}"
        composeRule.onNodeWithTag(itemTag).assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertTrue("Expected catalogue to dismiss on preset tap", dismissed)
            assertEquals(TrackInstrumentKind.FELUCCA, FeluccaTrackSessionStore.instrumentForTrack(0))
            assertEquals(firstItem.engine, FeluccaTrackSessionStore.stateForTrack(0)?.engine)
            assertEquals(firstItem.presetIndex, FeluccaTrackSessionStore.stateForTrack(0)?.presetIndex)
        }
    }

    @Test
    fun rendersUnclippedInPortrait360dp() {
        composeRule.setContent {
            JujiDawTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 800.dp)) {
                    FeluccaDeviceView(trackIndex = 0)
                }
            }
        }
        val rootBounds = composeRule.onNodeWithTag("felucca-device-root").assertIsDisplayed().getUnclippedBoundsInRoot()
        for (slot in 0..3) {
            val bounds = composeRule.onNodeWithTag("felucca-home-knob-$slot").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Portrait knob $slot right=${bounds.right} exceeded root=${rootBounds.right}", bounds.right <= rootBounds.right + 1.dp)
            assertTrue("Portrait knob $slot left=${bounds.left} < root=${rootBounds.left}", bounds.left >= rootBounds.left - 1.dp)
        }
        val presetBounds = composeRule.onNodeWithTag("felucca-preset-label").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Portrait preset label clipped", presetBounds.right <= rootBounds.right + 1.dp)

        // Verify page tabs and edit parameters stay within 360dp root bounds (no right overflow)
        for (pageIdx in 0..1) {
            val pageBounds = composeRule.onNodeWithTag("felucca-page-$pageIdx").performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Page tab $pageIdx right=${pageBounds.right} exceeded root=${rootBounds.right}", pageBounds.right <= rootBounds.right + 1.dp)
            assertTrue("Page tab $pageIdx left=${pageBounds.left} < root=${rootBounds.left}", pageBounds.left >= rootBounds.left - 1.dp)
        }
        for (paramTag in listOf("felucca-param-e0", "felucca-param-e1", "felucca-param-e2", "felucca-param-e3")) {
            val pBounds = composeRule.onNodeWithTag(paramTag).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$paramTag right=${pBounds.right} exceeded root=${rootBounds.right}", pBounds.right <= rootBounds.right + 1.dp)
        }
    }

    @Test
    fun rendersUnclippedInLandscape800x360dp() {
        composeRule.setContent {
            JujiDawTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    FeluccaDeviceView(trackIndex = 0)
                }
            }
        }
        val rootBounds = composeRule.onNodeWithTag("felucca-device-root").assertIsDisplayed().getUnclippedBoundsInRoot()
        for (slot in 0..3) {
            val bounds = composeRule.onNodeWithTag("felucca-home-knob-$slot").performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Landscape knob $slot right=${bounds.right} exceeded root=${rootBounds.right}", bounds.right <= rootBounds.right + 1.dp)
            assertTrue("Landscape knob $slot left=${bounds.left} < root=${rootBounds.left}", bounds.left >= rootBounds.left - 1.dp)
        }
        composeRule.onNodeWithTag("felucca-page-0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("felucca-param-e0").performScrollTo().assertIsDisplayed()
    }
}
