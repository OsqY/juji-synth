package com.jujidaw.ui.components

import com.jujidaw.engine.TransportController
import com.jujidaw.engine.collectCrossedPadTriggers
import com.jujidaw.project.PadHitVisualBus
import com.jujidaw.project.TrackSoundSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StudioLabelHelpersTest {
    @Test
    fun `formatTrackInstrumentTag resolves module, felucca, pads, and synth`() {
        assertEquals(
            "Coral",
            formatTrackInstrumentTag(
                source = TrackSoundSource.FirmwareModule("coral", 0),
                moduleShortName = "Coral",
                hasPadClips = false,
            ),
        )
        assertEquals(
            "zp12",
            formatTrackInstrumentTag(
                source = TrackSoundSource.FirmwareModule("zp12", 1),
                moduleShortName = null,
                hasPadClips = false,
            ),
        )
        assertEquals(
            "Felucca",
            formatTrackInstrumentTag(
                source = TrackSoundSource.Felucca,
                moduleShortName = null,
                hasPadClips = false,
            ),
        )
        assertEquals(
            "Pads",
            formatTrackInstrumentTag(
                source = TrackSoundSource.Subtractive,
                moduleShortName = null,
                hasPadClips = true,
            ),
        )
        assertEquals(
            "Synth",
            formatTrackInstrumentTag(
                source = TrackSoundSource.Subtractive,
                moduleShortName = null,
                hasPadClips = false,
            ),
        )
    }

    @Test
    fun `formatSampleBaseName strips extensions, replaces underscores, and ignores default Pad N`() {
        assertEquals("TR808 Kick", formatSampleBaseName("TR808_Kick.wav"))
        assertEquals("Snare Tight", formatSampleBaseName("Pad 1", "/sdcard/samples/Snare_Tight.flac"))
        assertEquals("HiHat Open", formatSampleBaseName("  HiHat__Open.AIFF "))
        assertEquals("", formatSampleBaseName("Pad 12", ""))
    }

    @Test
    fun `resolvePadDisplayLabel follows priority and keeps empty pads blank`() {
        assertEquals(
            "FM: Bell",
            resolvePadDisplayLabel(
                globalIndex = 0,
                padName = "Kick.wav",
                samplePath = "/tmp/Kick.wav",
                isSampleLoaded = true,
                isSynthMode = true,
                synthPresetName = "Init",
                feluccaLabel = "FM: Bell",
            ),
        )
        assertEquals(
            "Warm Lead",
            resolvePadDisplayLabel(
                globalIndex = 1,
                padName = "Pad 2",
                samplePath = "",
                isSampleLoaded = false,
                isSynthMode = true,
                synthPresetName = "Warm Lead",
            ),
        )
        assertEquals(
            "Clap 909",
            resolvePadDisplayLabel(
                globalIndex = 2,
                padName = "Clap_909.wav",
                samplePath = "",
                isSampleLoaded = true,
                isSynthMode = false,
                synthPresetName = "",
            ),
        )
        assertEquals(
            "",
            resolvePadDisplayLabel(
                globalIndex = 3,
                padName = "Pad 4",
                samplePath = "",
                isSampleLoaded = false,
                isSynthMode = false,
                synthPresetName = "",
            ),
        )
    }

    @Test
    fun `resolvePadGroupRole classifies keywords and falls back to 4-pad rows`() {
        assertEquals(PadGroupRole.DRUMS, resolvePadGroupRole(15, "808 Kick", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.PERC, resolvePadGroupRole(0, "Crash Cym", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.BASS, resolvePadGroupRole(0, "Sub Bass", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.MELODIC, resolvePadGroupRole(0, "Pad 1", isSynthMode = true, isFelucca = false))

        assertEquals(PadGroupRole.DRUMS, resolvePadGroupRole(0, "", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.PERC, resolvePadGroupRole(4, "", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.BASS, resolvePadGroupRole(8, "", isSynthMode = false, isFelucca = false))
        assertEquals(PadGroupRole.MELODIC, resolvePadGroupRole(12, "", isSynthMode = false, isFelucca = false))

        val colors = PadGroupRole.entries.map(::padGroupColor).toSet()
        assertEquals(4, colors.size)
        assertNotEquals(padGroupColor(PadGroupRole.DRUMS), padGroupColor(PadGroupRole.BASS))
    }

    @Test
    fun `PadHitVisualBus isolates pulses per pad`() {
        PadHitVisualBus.resetForTesting()
        PadHitVisualBus.pulse(3)
        PadHitVisualBus.pulse(3)
        assertEquals(2L, PadHitVisualBus.hitCountFlow(3).value)
        assertEquals(0L, PadHitVisualBus.hitCountFlow(0).value)
        assertEquals(0L, PadHitVisualBus.hitCountFlow(4).value)
        assertEquals(0L, PadHitVisualBus.hitCountFlow(31).value)
        PadHitVisualBus.resetForTesting()
    }

    @Test
    fun `collectCrossedPadTriggers handles start, advance, loop wrap, and non-looping seek`() {
        val snap =
            TransportController.NativeScheduleSnapshot(
                ticks = longArrayOf(0L, 120L, 240L, 480L),
                kinds = intArrayOf(2, 2, 0, 2),
                tracks = intArrayOf(1, 1, 0, 1),
                data1s = intArrayOf(0, 1, 60, 2),
                values = floatArrayOf(100f, 100f, 100f, 100f),
                triggerIds = longArrayOf(1L, 2L, 3L, 4L),
                audioOffsets = intArrayOf(0, 0, 0, 0),
                patternLoopLengthTicks = 960L,
            )

        val initial = mutableListOf<Int>()
        collectCrossedPadTriggers(snap, prevTick = -1L, currTick = 0L, loopStartTick = 0L, loopEndTick = 960L, loopEnabled = true) {
            initial.add(it)
        }
        assertEquals(listOf(0), initial)

        val advance = mutableListOf<Int>()
        collectCrossedPadTriggers(snap, prevTick = 0L, currTick = 500L, loopStartTick = 0L, loopEndTick = 960L, loopEnabled = true) {
            advance.add(it)
        }
        assertEquals(listOf(1, 2), advance)

        val wrapped = mutableListOf<Int>()
        collectCrossedPadTriggers(snap, prevTick = 400L, currTick = 10L, loopStartTick = 0L, loopEndTick = 960L, loopEnabled = true) {
            wrapped.add(it)
        }
        assertEquals(listOf(0, 2), wrapped)

        val seekBack = mutableListOf<Int>()
        collectCrossedPadTriggers(snap, prevTick = 500L, currTick = 0L, loopStartTick = 0L, loopEndTick = 960L, loopEnabled = false) {
            seekBack.add(it)
        }
        assertEquals(emptyList<Int>(), seekBack)
    }
}
