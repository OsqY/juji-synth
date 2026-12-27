package com.jujidaw.audio.screw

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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScrewModuleBackendTest {
    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        ScrewModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        ScrewModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesSingleTapeChannelThreePagesSixteenPatternsAndUniqueValidCcs() {
        val desc = ScrewModuleBackend.descriptor()
        assertEquals("screw", desc.moduleId)
        assertEquals("SCREW-1", desc.displayName)
        assertEquals(1, desc.channelCount)
        assertEquals(3, desc.pages.size)
        assertEquals(16, desc.presets.size)
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(ccs.all { it in 0..127 })
        assertTrue(22 in ccs)
        assertTrue(23 in ccs)
        assertTrue(24 in ccs)
        assertTrue(25 in ccs)
        assertNotNull(ScrewModuleBackend.fm1Config)
        assertEquals("SCREW TAPE", ScrewModuleBackend.trackBadgeLabel(0, 0))
    }

    @Test
    fun singleChannelOwnershipAndStateSnapshotOnJvm() {
        assertFalse(ScrewModuleBackend.attachTrack(-1, 0))
        assertFalse(ScrewModuleBackend.attachTrack(0, 1))
        assertFalse(ScrewModuleBackend.noteOn(0, 36, 100, channel = 1))
        assertFalse(ScrewModuleBackend.sendCc(0, 16, 0.5f, channel = 1))
        assertFalse(ScrewModuleBackend.programChange(0, 1, channel = 1))

        assertTrue(ScrewModuleBackend.attachTrack(0, 0))
        assertFalse(ScrewModuleBackend.attachTrack(1, 0))
        assertTrue(ScrewModuleBackend.isChannelOccupied(0))

        assertTrue(ScrewModuleBackend.programChange(0, 5, channel = 0))
        assertTrue(ScrewModuleBackend.sendCc(0, 16, 0.5f, channel = 0))
        assertTrue(ScrewModuleBackend.sendCc(0, 22, Float.NaN, channel = 0))
        assertTrue(ScrewModuleBackend.sendCc(0, 74, Float.POSITIVE_INFINITY, channel = 0))
        assertEquals(0, ScrewModuleBackend.currentCcValues(0, channel = 0)[22])
        assertEquals(0, ScrewModuleBackend.currentCcValues(0, channel = 0)[74])

        val snap = ScrewModuleBackend.snapshotChannelStates()
        assertEquals(
            ModuleChannelState(program = 5, ccValues = mapOf(16 to 64, 22 to 0, 74 to 0)),
            snap[0],
        )

        ScrewModuleBackend.restoreChannelStates(emptyMap())
        assertEquals(0, ScrewModuleBackend.currentProgram(0, channel = 0))
        assertTrue(ScrewModuleBackend.currentCcValues(0, channel = 0).isEmpty())

        ScrewModuleBackend.restoreChannelStates(snap)
        assertEquals(5, ScrewModuleBackend.currentProgram(0, channel = 0))
        assertEquals(64, ScrewModuleBackend.currentCcValues(0, channel = 0)[16])

        ScrewModuleBackend.detachTrack(0)
        assertFalse(ScrewModuleBackend.isChannelOccupied(0))
    }

    @Test
    fun coordinatorRunsScrewAlongsideOtherFm1Modules() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager())
        coordinator.registerModule(JiantModuleBackend)
        coordinator.registerModule(FimbaModuleBackend)
        coordinator.registerModule(ScrewModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("fimba", 0)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("screw", 0)))

        assertTrue(coordinator.programChange(0, 3))
        assertTrue(coordinator.programChange(1, 2))
        assertTrue(coordinator.programChange(2, 9))
        assertTrue(ScrewModuleBackend.sendCc(2, 16, 0.25f, channel = 0))

        val snaps = coordinator.snapshotModuleStates()
        assertEquals(3, snaps["jiant"]?.get(0)?.program)
        assertEquals(2, snaps["fimba"]?.get(0)?.program)
        assertEquals(9, snaps["screw"]?.get(0)?.program)
        assertEquals(32, snaps["screw"]?.get(0)?.ccValues?.get(16))
    }
}
