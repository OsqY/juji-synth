package com.jujidaw.ui.pads

import com.jujidaw.project.PadParamValues
import com.jujidaw.project.PadSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadsReconcileTest {
    @Test
    fun reconcileClearsLoadedFlagWhenSessionPadCleared() {
        val loaded = MutableList(32) { it in 0..15 }
        val names = MutableList(32) { if (it in 0..15) "Slice ${it + 1}" else "Pad ${it + 1}" }
        val presets = MutableList(32) { "" }
        val params = MutableList(32) { PadParams(synthMode = it == 3) }

        val clearedBank = List(32) { PadSettings() }
        val result =
            computeReconciledPadsState(
                currentLoaded = loaded,
                currentNames = names,
                currentPresets = presets,
                currentParams = params,
                incomingStore = clearedBank,
            )

        assertTrue(result.changed)
        assertTrue(result.padLoaded.none { it })
        assertEquals("Pad 1", result.padNames[0])
        assertEquals("Pad 16", result.padNames[15])
        assertFalse(result.padParams[3].synthMode)
    }

    @Test
    fun reconcileKeepsPopulatedSliceNamesWhenStoreHasNameWithoutSamplePath() {
        val loaded = MutableList(32) { it == 0 }
        val names = MutableList(32) { if (it == 0) "Slice 1" else "Pad ${it + 1}" }
        val presets = MutableList(32) { "" }
        val params = MutableList(32) { PadParams() }

        val storeWithSliceName =
            List(32) { idx ->
                if (idx == 0) PadSettings(samplePath = "", name = "Slice 1") else PadSettings()
            }
        val result =
            computeReconciledPadsState(
                currentLoaded = loaded,
                currentNames = names,
                currentPresets = presets,
                currentParams = params,
                incomingStore = storeWithSliceName,
            )

        assertTrue(result.padLoaded[0])
        assertEquals("Slice 1", result.padNames[0])
    }

    @Test
    fun reconcileWithNoOpLoaderPopulatesLoadedStateForEpochResetWithoutReDecoding() {
        val fresh = PadsUiState()
        val store =
            List(32) { idx ->
                if (idx == 2) PadSettings(samplePath = "/tmp/kick.wav", name = "Kick") else PadSettings()
            }
        var decodeCalls = 0
        val result =
            computeReconciledPadsState(
                currentLoaded = fresh.padLoaded,
                currentNames = fresh.padNames,
                currentPresets = fresh.synthPresetNames,
                currentParams = fresh.padParams,
                incomingStore = store,
                loadNativeSample = { _, _ ->
                    // Epoch collector passes a no-op loader returning true cleanly
                    decodeCalls++
                    true
                },
            )
        assertTrue(result.changed)
        assertTrue(result.padLoaded[2])
        assertEquals("Kick", result.padNames[2])
        assertEquals(1, decodeCalls)
    }

    @Test
    fun padVelocityCurveMatchesSequencerAndTimelineCenterDefault() {
        assertEquals(127, padVelocityFromNormalizedY(0.0f))
        assertEquals(100, padVelocityFromNormalizedY(0.5f))
        assertEquals(100, padVelocityFromNormalizedY(Float.NaN))
        assertEquals(1, padVelocityFromNormalizedY(1.0f))
        assertTrue(padVelocityFromNormalizedY(0.25f) > padVelocityFromNormalizedY(0.5f))
        assertTrue(padVelocityFromNormalizedY(0.5f) > padVelocityFromNormalizedY(0.75f))
        assertEquals(
            100,
            kotlin.math.round(com.jujidaw.ui.timeline.DEFAULT_PAD_CLIP_VELOCITY * 127f).toInt(),
        )
    }
}
