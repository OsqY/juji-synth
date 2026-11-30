package com.jujidaw.audio.felucca

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.audio.SynthEngine
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.MixerSessionStore
import com.jujidaw.project.TrackInstrumentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class FeluccaTransportIntegrationTest {
    @Test
    fun scheduledTransportNotesDriveFeluccaTrackAndPresetFxSyncsMixer() {
        val wasRunning = SynthEngine.nativeIsRunning()
        if (!wasRunning) {
            assertTrue("SynthEngine failed to start: ${SynthEngine.nativeGetLastError()}", SynthEngine.nativeStart())
        }
        val track = 3
        val priorMixer = MixerSessionStore.snapshot()
        try {
            SynthEngine.nativeSetChannelMute(track, false)
            FeluccaTrackSessionStore.clear()
            assertTrue(FeluccaTrackSessionStore.setTrackInstrument(track, TrackInstrumentKind.FELUCCA))
            assertTrue(FeluccaTrackSessionStore.selectEngine(track, FeluccaEngine.WHEEL, presetIndex = 0))
            assertTrue(FeluccaTrackSessionStore.setParam(track, FeluccaParam.ATK, 0f))
            assertTrue(FeluccaTrackSessionStore.setParam(track, FeluccaParam.SUS, 1f))
            assertTrue(FeluccaTrackSessionStore.setParam(track, FeluccaParam.REL, 0f))

            // Preset 0 on WHEEL has FX(0, 0, 10, 35) -> Send B = 35/127.
            val expectedSendB = 35f / 127f
            assertEquals(expectedSendB, MixerSessionStore.snapshot().tracks[track].sendBLevel, 1e-4f)
            var observedSendB = 0f
            repeat(25) {
                observedSendB = SynthEngine.getSendLevel(track, 1)
                if (abs(observedSendB - expectedSendB) < 1e-3f) return@repeat
                Thread.sleep(20)
            }
            assertEquals(expectedSendB, observedSendB, 1e-3f)

            // Scheduled EventQueue note-on/off routed via Transport.cpp -> audioPartForTrack(track).
            assertTrue(SynthEngine.scheduleNoteOn(track, 60, 1.0f))
            var peak = 0f
            repeat(25) {
                Thread.sleep(20)
                val level = SynthEngine.nativeGetChannelLevel(track)
                if (level > peak) peak = level
            }
            assertTrue("Expected scheduled Felucca audio on track $track, got $peak", peak > 0.001f)

            assertTrue(SynthEngine.scheduleNoteOff(track, 60))
            var decayed = false
            repeat(25) {
                Thread.sleep(20)
                if (SynthEngine.nativeGetChannelLevel(track) < peak * 0.5f) {
                    decayed = true
                    return@repeat
                }
            }
            assertTrue("Expected level decay after scheduled noteOff on track $track", decayed)

            // Switching back to SUBTRACTIVE releases the Felucca part.
            assertTrue(FeluccaTrackSessionStore.setTrackInstrument(track, TrackInstrumentKind.SUBTRACTIVE))
            assertEquals(0, FeluccaController.getActivePartCount())
        } finally {
            FeluccaTrackSessionStore.clear()
            MixerSessionStore.set(priorMixer)
            val priorTrack = priorMixer.tracks.getOrNull(track)
            SynthEngine.nativeSetChannelMute(track, priorTrack?.mute == true)
            SynthEngine.setSendLevel(track, 0, priorTrack?.sendALevel ?: 0f)
            SynthEngine.setSendLevel(track, 1, priorTrack?.sendBLevel ?: 0f)
            SynthEngine.removeInsertEffect(track, 0)
            SynthEngine.removeInsertEffect(track, 1)
            if (priorMixer.busA.insertFx.none { it.slotIndex == 0 }) {
                SynthEngine.removeBusInsertEffect(0, 0)
            }
            if (priorMixer.busB.insertFx.none { it.slotIndex == 0 }) {
                SynthEngine.removeBusInsertEffect(1, 0)
            }
            if (!wasRunning) {
                SynthEngine.nativeStop()
            }
        }
    }
}
