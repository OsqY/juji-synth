package com.jujidaw.audio.x0x

import com.jujidaw.audio.fimba.FimbaModuleBackend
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

class X0xModuleBackendTest {
    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesFivePartsThreePagesThirtyTwoPatternsAndUniqueValidCcs() {
        val desc = X0xModuleBackend.descriptor()
        assertEquals("x0x", desc.moduleId)
        assertEquals("X0X", desc.displayName)
        assertEquals(5, desc.channelCount)
        assertEquals(3, desc.pages.size)
        assertEquals(32, desc.presets.size)
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(desc.parameters.all { it.cc in 0..127 })
        assertNotNull(X0xModuleBackend.fm1Config)
        assertEquals("X0X 909", X0xModuleBackend.trackBadgeLabel(0, 0))
        assertEquals("X0X 303A", X0xModuleBackend.trackBadgeLabel(2, 2))
    }

    @Test
    fun fivePartChannelOwnershipAndStateSnapshotOnJvm() {
        assertFalse(X0xModuleBackend.attachTrack(-1, 0))
        assertFalse(X0xModuleBackend.attachTrack(0, 5))
        assertFalse(X0xModuleBackend.noteOn(0, 36, 100, channel = 5))
        assertFalse(X0xModuleBackend.sendCc(0, 16, 0.5f, channel = 5))
        assertFalse(X0xModuleBackend.programChange(0, 1, channel = 5))

        assertTrue(X0xModuleBackend.attachTrack(0, 0))
        assertTrue(X0xModuleBackend.attachTrack(1, 1))
        assertTrue(X0xModuleBackend.attachTrack(2, 2))
        assertTrue(X0xModuleBackend.attachTrack(3, 3))
        assertTrue(X0xModuleBackend.attachTrack(4, 4))
        assertFalse(X0xModuleBackend.attachTrack(5, 0))
        assertNull(X0xModuleBackend.availableChannel(5, excludingTrackIndex = 5))

        assertTrue(X0xModuleBackend.programChange(2, 7, channel = 2))
        assertTrue(X0xModuleBackend.sendCc(2, 16, 0.5f, channel = 2))
        val snap = X0xModuleBackend.snapshotChannelStates()
        assertEquals(ModuleChannelState(program = 7, ccValues = mapOf(16 to 64)), snap[2])

        X0xModuleBackend.restoreChannelStates(emptyMap())
        assertEquals(0, X0xModuleBackend.currentProgram(2, channel = 2))
        assertTrue(X0xModuleBackend.currentCcValues(2, channel = 2).isEmpty())

        X0xModuleBackend.restoreChannelStates(snap)
        assertEquals(7, X0xModuleBackend.currentProgram(2, channel = 2))
        assertEquals(64, X0xModuleBackend.currentCcValues(2, channel = 2)[16])

        X0xModuleBackend.detachTrack(1)
        assertFalse(X0xModuleBackend.isChannelOccupied(1))
        assertEquals(1, X0xModuleBackend.availableChannel(5, excludingTrackIndex = 5))
    }

    @Test
    fun coordinatorRunsJiantFimbaAndX0xSimultaneously() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager())
        coordinator.registerModule(JiantModuleBackend)
        coordinator.registerModule(FimbaModuleBackend)
        coordinator.registerModule(X0xModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("fimba", 0)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("x0x", 0)))
        assertTrue(coordinator.setTrackSource(3, TrackSoundSource.FirmwareModule("x0x", 2)))

        assertTrue(coordinator.programChange(0, 4))
        assertTrue(coordinator.programChange(1, 2))
        assertTrue(coordinator.programChange(3, 11))

        val snaps = coordinator.snapshotModuleStates()
        assertEquals(4, snaps["jiant"]?.get(0)?.program)
        assertEquals(2, snaps["fimba"]?.get(0)?.program)
        assertEquals(11, snaps["x0x"]?.get(2)?.program)
    }
}
