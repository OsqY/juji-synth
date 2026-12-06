package com.jujidaw.ui.synth

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SynthScreenLayoutTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun macroViewStartsUpFrontAndAllDeepTabsMeetTouchTargets() {
        setSynthContent()

        composeRule.onNodeWithTag("synth-target-picker").assertDoesNotExist()
        composeRule.onNodeWithTag("synth-section-tabs").assertIsDisplayed()
        composeRule.onNodeWithTag("synth-macro-view").assertIsDisplayed()
        listOf("Cutoff", "Resonance", "Attack", "Decay/Rel", "Drive/FX", "Detune/Mix").forEach { macro ->
            composeRule.onNodeWithText(macro).assertIsDisplayed()
        }

        val minimumPx = 44f * composeRule.activity.resources.displayMetrics.density
        listOf(
            "synth-midi",
            "synth-presets",
            "synth-save",
            "synth-panic",
            "synth-tab-Macros",
            "synth-tab-Osc",
            "synth-tab-Mod",
        ).forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag width", bounds.width >= minimumPx)
            assertTrue("$tag height", bounds.height >= minimumPx)
        }

        val expectedTabs =
            listOf(
                Triple("synth-tab-Osc", "OSCILLATORS", "synth-panel-oscillators"),
                Triple("synth-tab-Filter", "FILTER", "synth-panel-filter"),
                Triple("synth-tab-Env", "ENVELOPES", "synth-panel-envelopes"),
                Triple("synth-tab-LFO", "LFO", "synth-panel-lfo"),
                Triple("synth-tab-FX", "EFFECTS", "synth-panel-effects"),
                Triple("synth-tab-Mod", "MODULATION", "synth-panel-modulation"),
            )
        expectedTabs.forEach { (tabTag, title, panelTag) ->
            composeRule.onNodeWithTag(tabTag).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(panelTag).assertIsDisplayed()
            composeRule.onNode(hasText(title) and hasAnyAncestor(hasTestTag(panelTag))).assertIsDisplayed()
        }
    }

    @Test
    fun targetPickerAndStandaloneCatalogueRevealCleanly() {
        setSynthContent()

        composeRule.onNodeWithTag("synth-target-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("synth-target-picker").assertIsDisplayed()

        val minimumPx = 44f * composeRule.activity.resources.displayMetrics.density
        listOf("synth-track-0", "synth-source-global", "synth-source-pad-0").forEach { tag ->
            val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag width", bounds.width >= minimumPx)
            assertTrue("$tag height", bounds.height >= minimumPx)
        }

        composeRule.onNodeWithTag("synth-presets").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertIsDisplayed()
    }

    private fun setSynthContent() {
        composeRule.setContent {
            JujiDawTheme { SynthScreen(viewModel = SynthViewModel()) }
        }
        composeRule.waitForIdle()
    }
}
