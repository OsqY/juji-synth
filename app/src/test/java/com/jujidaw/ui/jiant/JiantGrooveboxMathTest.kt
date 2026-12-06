package com.jujidaw.ui.jiant

import com.jujidaw.model.TICKS_PER_STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JiantGrooveboxMathTest {
    @Test
    fun computeResampleTargetFrames_matchesBarsBpmTimeSigAndFreeSentinel() {
        assertEquals(96_000, computeResampleTargetFrames(bars = 1, bpm = 120f, beatsPerBar = 4, sampleRate = 48_000))
        assertEquals(192_000, computeResampleTargetFrames(bars = 2, bpm = 120f, beatsPerBar = 4, sampleRate = 48_000))
        assertEquals(384_000, computeResampleTargetFrames(bars = 4, bpm = 120f, beatsPerBar = 4, sampleRate = 48_000))
        assertEquals(72_000, computeResampleTargetFrames(bars = 1, bpm = 120f, beatsPerBar = 3, sampleRate = 48_000))
        assertEquals(0, computeResampleTargetFrames(bars = 0, bpm = 120f, beatsPerBar = 4, sampleRate = 48_000))
        assertEquals(0, computeResampleTargetFrames(bars = -1, bpm = 120f, beatsPerBar = 4, sampleRate = 48_000))
        // Upper 60s clamp at 48 kHz = 2,880,000 frames
        assertEquals(48_000 * 60, computeResampleTargetFrames(bars = 64, bpm = 30f, beatsPerBar = 4, sampleRate = 48_000))
    }

    @Test
    fun computeResampleDurationTicks_convertsFramesAndClampsMinimum() {
        // 2 seconds @ 120 BPM = 4 beats * 480 PPQ = 1920 ticks
        assertEquals(1_920L, computeResampleDurationTicks(frames = 96_000, bpm = 120f, sampleRate = 48_000))
        assertEquals(TICKS_PER_STEP.toLong(), computeResampleDurationTicks(frames = 0, bpm = 120f, sampleRate = 48_000))
        assertEquals(TICKS_PER_STEP.toLong(), computeResampleDurationTicks(frames = -5, bpm = 120f, sampleRate = 48_000))
    }

    @Test
    fun jiantMiniKeys_has27KeysFromF3ToG5With16WhiteAnd11Black() {
        assertEquals(27, JIANT_MINI_KEYS.size)
        val first = JIANT_MINI_KEYS.first()
        val last = JIANT_MINI_KEYS.last()
        assertEquals("F3", first.label)
        assertEquals(53, first.midiNote)
        assertEquals(false, first.isBlack)
        assertEquals(0, first.whiteSlot)

        assertEquals("G5", last.label)
        assertEquals(79, last.midiNote)
        assertEquals(false, last.isBlack)
        assertEquals(15, last.whiteSlot)

        assertEquals(16, JIANT_MINI_KEYS.count { !it.isBlack })
        assertEquals(11, JIANT_MINI_KEYS.count { it.isBlack })
        assertTrue(JIANT_MINI_KEYS.zipWithNext().all { (a, b) -> b.midiNote == a.midiNote + 1 })
    }
}
