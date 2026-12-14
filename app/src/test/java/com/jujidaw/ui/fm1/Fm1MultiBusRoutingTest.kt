package com.jujidaw.ui.fm1

import com.jujidaw.audio.felucca.FeluccaNative
import com.jujidaw.project.FeluccaTrackManager
import com.jujidaw.project.Project
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.TrackInstrumentCoordinator
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.components.formatTrackInstrumentTag
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fm1MultiBusRoutingTest {
    private class FakeMultiBusBackend(
        override val moduleId: String = "zp12",
        override val displayName: String = "ZP-12",
        private val channelLimit: Int = 8,
    ) : SoundModuleBackend {
        private val trackToChannel = mutableMapOf<Int, Int>()

        override fun attachTrack(trackIndex: Int, channel: Int): Boolean {
            if (channel !in 0 until channelLimit) return false
            if (trackToChannel.any { (t, ch) -> ch == channel && t != trackIndex }) return false
            trackToChannel[trackIndex] = channel
            return true
        }

        override fun detachTrack(trackIndex: Int) {
            trackToChannel.remove(trackIndex)
        }

        override fun noteOn(trackIndex: Int, note: Int, velocity: Int, channel: Int): Boolean = true

        override fun noteOff(trackIndex: Int, note: Int, channel: Int): Boolean = true

        override fun sendCc(trackIndex: Int, ccNumber: Int, value: Float, channel: Int): Boolean = true

        override fun pitchBend(trackIndex: Int, value: Float, channel: Int): Boolean = true

        override fun programChange(trackIndex: Int, program: Int, channel: Int): Boolean = true

        override fun allNotesOff(trackIndex: Int, channel: Int) = Unit
    }

    private class StubFeluccaNative : FeluccaNative {
        override val isAvailable: Boolean = false
        override fun engineCount(): Int = 0
        override fun engineName(engine: Int): String? = null
        override fun enginePageTitle(engine: Int, page: Int): String? = null
        override fun engineHomeKnob(engine: Int, slot: Int): Int = 0
        override fun enginePresetCount(engine: Int): Int = 0
        override fun enginePresetName(engine: Int, preset: Int): String? = null
        override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = 0
        override fun paramLabel(engine: Int, paramId: Int): String? = null
        override fun paramFmt(engine: Int, paramId: Int): Int = 0
        override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? = null
        override fun paramUnit(engine: Int, paramId: Int): String? = null
        override fun paramMin(engine: Int, paramId: Int): Int = 0
        override fun paramMax(engine: Int, paramId: Int): Int = 127
        override fun paramDef(engine: Int, paramId: Int): Int = 64
        override fun acquirePart(trackIndex: Int): Long = 0L
        override fun releasePart(handle: Long) = Unit
        override fun bindTrack(handle: Long, trackIndex: Int): Boolean = false
        override fun selectEngine(handle: Long, engineId: Int): Boolean = false
        override fun loadPreset(handle: Long, presetIndex: Int): Boolean = false
        override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean = false
        override fun noteOn(handle: Long, note: Int, velocity: Int): Boolean = false
        override fun noteOff(handle: Long, note: Int): Boolean = false
        override fun allNotesOff(handle: Long, hard: Boolean): Boolean = false
        override fun getSampleRate(): Double = 48000.0
        override fun getBankSampleRate(): Int = 48000
        override fun isResampling(): Boolean = false
        override fun getDroppedEventCount(): Long = 0L
        override fun getActivePartCount(): Int = 0
    }

    @Test
    fun `multiple tracks can bind to distinct channels on same multi-bus box`() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager(native = StubFeluccaNative()))
        coordinator.registerModule(FakeMultiBusBackend("zp12", "ZP-12", channelLimit = 8))

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("zp12", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("zp12", 1)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("zp12", 2)))

        assertEquals(TrackSoundSource.FirmwareModule("zp12", 0), coordinator.sourceForTrack(0))
        assertEquals(TrackSoundSource.FirmwareModule("zp12", 1), coordinator.sourceForTrack(1))
        assertEquals(TrackSoundSource.FirmwareModule("zp12", 2), coordinator.sourceForTrack(2))
    }

    @Test
    fun `binding two tracks to the same channel is rejected`() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager(native = StubFeluccaNative()))
        coordinator.registerModule(FakeMultiBusBackend("zp12", "ZP-12", channelLimit = 8))

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("zp12", 0)))
        assertFalse(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("zp12", 0)))
        assertEquals(TrackSoundSource.Subtractive, coordinator.sourceForTrack(1))
    }

    @Test
    fun `project json round-trip preserves multi-track firmware channel bindings`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val project =
            Project(
                name = "MultiBus",
                trackSoundSources =
                    mapOf(
                        0 to TrackSoundSource.FirmwareModule("zp12", 0),
                        1 to TrackSoundSource.FirmwareModule("zp12", 1),
                        2 to TrackSoundSource.FirmwareModule("hortator", 3),
                    ),
            )
        val encoded = json.encodeToString(project)
        val decoded = json.decodeFromString<Project>(encoded)
        assertEquals(project.trackSoundSources, decoded.trackSoundSources)
    }

    @Test
    fun `formatTrackInstrumentTag includes channel suffix for multi-channel boxes`() {
        val src = TrackSoundSource.FirmwareModule("zp12", 1)
        assertEquals("ZP-12 CH2", formatTrackInstrumentTag(src, "ZP-12", hasPadClips = false, includeChannel = true))
        assertEquals("ZP-12", formatTrackInstrumentTag(src, "ZP-12", hasPadClips = false, includeChannel = false))
    }
}
