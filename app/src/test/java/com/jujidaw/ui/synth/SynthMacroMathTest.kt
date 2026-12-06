package com.jujidaw.ui.synth

import com.jujidaw.model.SynthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SynthMacroMathTest {
    @Test
    fun cutoffHzAndFormattingCoverAudioSpectrum() {
        assertEquals(20f, cutoffNormalizedToHz(0f), 0.1f)
        assertEquals(20_000f, cutoffNormalizedToHz(1f), 1.0f)
        assertEquals(20f, cutoffNormalizedToHz(Float.NaN), 0.1f)
        assertEquals("20 Hz", formatFilterCutoff(0f))
        assertEquals("20.0 kHz", formatFilterCutoff(1f))
        assertTrue(formatFilterCutoff(0.5f).endsWith("Hz"))
    }

    @Test
    fun decayReleaseAndDriveMacrosReadAndWriteNormalizedBounds() {
        val initial = SynthState(ampAttack = 0.01f, ampDecay = 0.3f, ampRelease = 0.2f, distortionDrive = 0.2f, reverbMix = 0.1f, oscDetune = 0.5f, oscMix = 0.5f)

        val boostedDecay = withDecayReleaseMacro(initial, 0.8f)
        assertEquals(0.8f, decayReleaseMacroValue(boostedDecay), 0.001f)
        assertEquals(0.8f, boostedDecay.ampRelease, 0.001f)

        val driven = withDriveFxMacro(initial, 0.6f)
        assertEquals(0.6f, driven.distortionDrive, 0.001f)
        assertTrue(driven.distortionMix > 0f)
        assertEquals(0.6f, driveFxMacroValue(driven), 0.001f)

        val highReverb = SynthState(reverbMix = 0.8f, distortionDrive = 0f)
        val nudgedDrive = withDriveFxMacro(highReverb, 0.4f)
        assertEquals(0.8f, nudgedDrive.reverbMix, 0.001f)

        val detuned = withDetuneMixMacro(initial, 0.75f)
        assertEquals(0.5f, detuned.oscDetune, 0.001f)
        assertEquals(0.75f, detuned.oscMix, 0.001f)
        assertEquals(0.75f, detuneMixMacroValue(detuned), 0.001f)
    }

    @Test
    fun nonFiniteInputsClampSafelyWithoutNaNPropagation() {
        val updated = withDecayReleaseMacro(SynthState(), Float.POSITIVE_INFINITY)
        assertTrue(updated.ampDecay.isFinite())
        assertEquals(1f, updated.ampDecay, 0.001f)

        val detuned = withDetuneMixMacro(SynthState(), Float.NaN)
        assertTrue(detuned.oscDetune.isFinite())
        assertEquals(0f, detuned.oscMix, 0.001f)
    }

    @Test
    fun durationAndPercentageFormattingStayTabularSafe() {
        assertEquals("10 ms", formatEnvelopeSecondsAsMs(0.001f))
        assertEquals("10.0 s", formatEnvelopeSecondsAsMs(1f))
        assertEquals("50%", formatMacroPercent(0.5f))
        assertEquals("-50%", formatSignedPercent(-0.5f))
    }
}
