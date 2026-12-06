package com.jujidaw.audio.hortator

import com.jujidaw.audio.fimba.FimbaModuleBackend
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.audio.x0x.X0xModuleBackend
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

class HortatorModuleBackendTest {
    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
        HortatorModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
        HortatorModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesEightTracksThreePagesPresetsAndUniqueValidCcs() {
        val desc = HortatorModuleBackend.descriptor()
        assertEquals("hortator", desc.moduleId)
        assertEquals("Hortator", desc.displayName)
        assertEquals(8, desc.channelCount)
        assertEquals(3, desc.pages.size)
        assertTrue(desc.presets.isNotEmpty())
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(desc.parameters.all { it.cc in 0..127 })
        assertNotNull(HortatorModuleBackend.fm1Config)
        assertEquals("HRT T1", HortatorModuleBackend.trackBadgeLabel(0, 0))
        assertEquals("HRT T8", HortatorModuleBackend.trackBadgeLabel(7, 7))
    }

    @Test
    fun eightChannelOwnershipAndStateSnapshotOnJvm() {
        assertFalse(HortatorModuleBackend.attachTrack(-1, 0))
        assertFalse(HortatorModuleBackend.attachTrack(0, 8))
        assertFalse(HortatorModuleBackend.noteOn(0, 60, 100, channel = 8))
        assertFalse(HortatorModuleBackend.sendCc(0, 16, 0.5f, channel = 8))
        assertFalse(HortatorModuleBackend.programChange(0, 1, channel = 8))

        for (i in 0 until 8) {
            assertTrue(HortatorModuleBackend.attachTrack(i, i))
        }
        assertFalse(HortatorModuleBackend.attachTrack(8, 0))
        assertNull(HortatorModuleBackend.availableChannel(8, excludingTrackIndex = 8))

        assertTrue(HortatorModuleBackend.programChange(3, 14, channel = 3))
        assertTrue(HortatorModuleBackend.sendCc(3, 74, 0.5f, channel = 3))
        val snap = HortatorModuleBackend.snapshotChannelStates()
        assertEquals(ModuleChannelState(program = 14, ccValues = mapOf(74 to 64)), snap[3])

        HortatorModuleBackend.restoreChannelStates(emptyMap())
        assertEquals(0, HortatorModuleBackend.currentProgram(3, channel = 3))
        assertTrue(HortatorModuleBackend.currentCcValues(3, channel = 3).isEmpty())

        HortatorModuleBackend.restoreChannelStates(snap)
        assertEquals(14, HortatorModuleBackend.currentProgram(3, channel = 3))
        assertEquals(64, HortatorModuleBackend.currentCcValues(3, channel = 3)[74])

        HortatorModuleBackend.detachTrack(2)
        assertFalse(HortatorModuleBackend.isChannelOccupied(2))
        assertEquals(2, HortatorModuleBackend.availableChannel(8, excludingTrackIndex = 8))
    }

    @Test
    fun coordinatorRunsFourFm1BoxesSimultaneously() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager())
        coordinator.registerModule(JiantModuleBackend)
        coordinator.registerModule(FimbaModuleBackend)
        coordinator.registerModule(X0xModuleBackend)
        coordinator.registerModule(HortatorModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("fimba", 0)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("x0x", 0)))
        assertTrue(coordinator.setTrackSource(3, TrackSoundSource.FirmwareModule("hortator", 6)))

        assertTrue(coordinator.programChange(0, 2))
        assertTrue(coordinator.programChange(1, 3))
        assertTrue(coordinator.programChange(2, 9))
        assertTrue(coordinator.programChange(3, 12))

        val snaps = coordinator.snapshotModuleStates()
        assertEquals(2, snaps["jiant"]?.get(0)?.program)
        assertEquals(3, snaps["fimba"]?.get(0)?.program)
        assertEquals(9, snaps["x0x"]?.get(0)?.program)
        assertEquals(12, snaps["hortator"]?.get(6)?.program)
    }
}
