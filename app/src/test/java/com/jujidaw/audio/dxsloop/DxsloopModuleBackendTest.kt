package com.jujidaw.audio.dxsloop

import com.jujidaw.audio.fimba.FimbaModuleBackend
import com.jujidaw.audio.hortator.HortatorModuleBackend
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

class DxsloopModuleBackendTest {
    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
        HortatorModuleBackend.resetForTest()
        DxsloopModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
        FimbaModuleBackend.resetForTest()
        X0xModuleBackend.resetForTest()
        HortatorModuleBackend.resetForTest()
        DxsloopModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesFourPartsThreePagesTwentyVoicesAndUniqueValidCcs() {
        val desc = DxsloopModuleBackend.descriptor()
        assertEquals("dxsloop", desc.moduleId)
        assertEquals("sloopDX", desc.displayName)
        assertEquals(4, desc.channelCount)
        assertEquals(3, desc.pages.size)
        assertEquals(20, desc.presets.size)
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(desc.parameters.all { it.cc in 0..127 })
        assertNotNull(DxsloopModuleBackend.fm1Config)
        assertEquals("DXS DX1", DxsloopModuleBackend.trackBadgeLabel(0, 0))
        assertEquals("DXS DRM", DxsloopModuleBackend.trackBadgeLabel(3, 3))
    }

    @Test
    fun fourChannelOwnershipAndStateSnapshotOnJvm() {
        assertFalse(DxsloopModuleBackend.attachTrack(-1, 0))
        assertFalse(DxsloopModuleBackend.attachTrack(0, 4))
        assertFalse(DxsloopModuleBackend.noteOn(0, 60, 100, channel = 4))
        assertFalse(DxsloopModuleBackend.sendCc(0, 16, 0.5f, channel = 4))
        assertFalse(DxsloopModuleBackend.programChange(0, 1, channel = 4))

        for (i in 0 until 4) {
            assertTrue(DxsloopModuleBackend.attachTrack(i, i))
        }
        assertFalse(DxsloopModuleBackend.attachTrack(4, 0))
        assertNull(DxsloopModuleBackend.availableChannel(4, excludingTrackIndex = 4))

        assertTrue(DxsloopModuleBackend.programChange(1, 7, channel = 1))
        assertTrue(DxsloopModuleBackend.sendCc(1, 74, 0.5f, channel = 1))
        val snap = DxsloopModuleBackend.snapshotChannelStates()
        assertEquals(ModuleChannelState(program = 7, ccValues = mapOf(74 to 64)), snap[1])

        DxsloopModuleBackend.restoreChannelStates(emptyMap())
        assertEquals(0, DxsloopModuleBackend.currentProgram(1, channel = 1))
        assertTrue(DxsloopModuleBackend.currentCcValues(1, channel = 1).isEmpty())

        DxsloopModuleBackend.restoreChannelStates(snap)
        assertEquals(7, DxsloopModuleBackend.currentProgram(1, channel = 1))
        assertEquals(64, DxsloopModuleBackend.currentCcValues(1, channel = 1)[74])

        DxsloopModuleBackend.detachTrack(2)
        assertFalse(DxsloopModuleBackend.isChannelOccupied(2))
        assertEquals(2, DxsloopModuleBackend.availableChannel(4, excludingTrackIndex = 4))
    }

    @Test
    fun coordinatorRunsAllFiveFm1BoxesSimultaneously() {
        val coordinator = TrackInstrumentCoordinator(FeluccaTrackManager())
        coordinator.registerModule(JiantModuleBackend)
        coordinator.registerModule(FimbaModuleBackend)
        coordinator.registerModule(X0xModuleBackend)
        coordinator.registerModule(HortatorModuleBackend)
        coordinator.registerModule(DxsloopModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(1, TrackSoundSource.FirmwareModule("fimba", 0)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("x0x", 0)))
        assertTrue(coordinator.setTrackSource(3, TrackSoundSource.FirmwareModule("hortator", 0)))
        assertTrue(coordinator.setTrackSource(4, TrackSoundSource.FirmwareModule("dxsloop", 0)))

        assertTrue(coordinator.programChange(0, 2))
        assertTrue(coordinator.programChange(1, 3))
        assertTrue(coordinator.programChange(2, 9))
        assertTrue(coordinator.programChange(3, 12))
        assertTrue(coordinator.programChange(4, 14))

        val snaps = coordinator.snapshotModuleStates()
        assertEquals(2, snaps["jiant"]?.get(0)?.program)
        assertEquals(3, snaps["fimba"]?.get(0)?.program)
        assertEquals(9, snaps["x0x"]?.get(0)?.program)
        assertEquals(12, snaps["hortator"]?.get(0)?.program)
        assertEquals(14, snaps["dxsloop"]?.get(0)?.program)
    }
}
