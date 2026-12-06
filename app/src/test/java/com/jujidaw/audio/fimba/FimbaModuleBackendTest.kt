package com.jujidaw.audio.fimba

import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.project.FeluccaTrackManager
import com.jujidaw.project.ModuleChannelState
import com.jujidaw.project.TrackInstrumentCoordinator
import com.jujidaw.project.TrackSoundSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FimbaModuleBackendTest {
    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesSingleChannelTwoPagesSixMaterialsAndUniqueValidCcs() {
        val desc = FimbaModuleBackend.descriptor()
        assertEquals("fimba", desc.moduleId)
        assertEquals("FiMba-1", desc.displayName)
        assertEquals(1, desc.channelCount)
        assertEquals(2, desc.pages.size)
        assertEquals(6, desc.presets.size)
        assertEquals("Alumin.", desc.presets[3].name)
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(desc.parameters.all { it.cc in 0..127 })
        assertNotNull(FimbaModuleBackend.fm1Config)
        assertFalse(FimbaModuleBackend.fm1Config!!.supportsTrackSelect)
    }

    @Test
    fun singleChannelExclusivityAndMidiStateTrackingOnJvm() {
        assertFalse(FimbaModuleBackend.attachTrack(-1, 0))
        assertFalse(FimbaModuleBackend.attachTrack(16, 0))
        assertFalse(FimbaModuleBackend.attachTrack(0, 1))
        assertFalse(FimbaModuleBackend.noteOn(0, 60, 100, channel = 1))
        assertFalse(FimbaModuleBackend.sendCc(0, 74, 0.5f, channel = 1))
        assertFalse(FimbaModuleBackend.sendCc(0, 128, 0.5f, channel = 0))
        assertFalse(FimbaModuleBackend.programChange(0, 2, channel = 1))

        assertTrue(FimbaModuleBackend.attachTrack(3, 0))
        assertTrue(FimbaModuleBackend.isChannelOccupied(0))
        assertFalse(FimbaModuleBackend.isChannelOccupied(0, excludingTrackIndex = 3))
        assertFalse(FimbaModuleBackend.attachTrack(4, 0))
        assertNull(FimbaModuleBackend.availableChannel(4, excludingTrackIndex = 4))

        assertTrue(FimbaModuleBackend.programChange(3, 2, channel = 0))
        assertTrue(FimbaModuleBackend.sendCc(3, 91, 0.5f, channel = 0))
        assertTrue(FimbaModuleBackend.programChange(3, 4, channel = 0))
        assertEquals(4, FimbaModuleBackend.currentProgram(3, channel = 0))
        assertEquals(64, FimbaModuleBackend.currentCcValues(3, channel = 0)[91])

        val snapshot = FimbaModuleBackend.snapshotChannelStates()
        assertEquals(ModuleChannelState(program = 4, ccValues = mapOf(91 to 64)), snapshot[0])

        FimbaModuleBackend.restoreChannelStates(emptyMap())
        assertEquals(0, FimbaModuleBackend.currentProgram(3, channel = 0))
        assertTrue(FimbaModuleBackend.currentCcValues(3, channel = 0).isEmpty())

        FimbaModuleBackend.restoreChannelStates(snapshot)
        assertEquals(4, FimbaModuleBackend.currentProgram(3, channel = 0))
        assertEquals(64, FimbaModuleBackend.currentCcValues(3, channel = 0)[91])

        FimbaModuleBackend.detachTrack(3)
        assertFalse(FimbaModuleBackend.isChannelOccupied(0))
        assertEquals(0, FimbaModuleBackend.availableChannel(4, excludingTrackIndex = 4))
    }

    @Test
    fun coordinatorRunsJiantAndFimbaSimultaneouslyAcrossSeparateTracks() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager())
        coordinator.registerModule(JiantModuleBackend)
        coordinator.registerModule(FimbaModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("fimba", 0)))
        assertEquals(TrackSoundSource.FirmwareModule("jiant", 0), coordinator.sourceForTrack(0))
        assertEquals(TrackSoundSource.FirmwareModule("fimba", 0), coordinator.sourceForTrack(1))

        assertTrue(coordinator.programChange(0, 5))
        assertTrue(coordinator.programChange(1, 3))
        assertTrue(coordinator.noteOn(0, 60, 100))
        assertTrue(coordinator.noteOn(1, 67, 110))

        assertEquals(5, JiantModuleBackend.currentProgram(0, channel = 0))
        assertEquals(3, FimbaModuleBackend.currentProgram(1, channel = 0))

        val allSnapshots = coordinator.snapshotModuleStates()
        assertEquals(5, allSnapshots["jiant"]?.get(0)?.program)
        assertEquals(3, allSnapshots["fimba"]?.get(0)?.program)
    }
}
