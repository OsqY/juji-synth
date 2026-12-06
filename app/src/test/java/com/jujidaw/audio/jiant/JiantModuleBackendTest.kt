package com.jujidaw.audio.jiant

import com.jujidaw.project.FeluccaTrackManager
import com.jujidaw.project.ModuleChannelState
import com.jujidaw.project.Project
import com.jujidaw.project.TrackInstrumentCoordinator
import com.jujidaw.project.TrackSoundSource
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JiantModuleBackendTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    @Before
    fun setUp() {
        JiantModuleBackend.resetForTest()
    }

    @After
    fun tearDown() {
        JiantModuleBackend.resetForTest()
    }

    @Test
    fun descriptorExposesSixChannelsFourPagesAndValidUniqueCcs() {
        val desc = JiantModuleBackend.descriptor()
        assertEquals("jiant", desc.moduleId)
        assertEquals("JIANT FM", desc.displayName)
        assertEquals(6, desc.channelCount)
        assertEquals(4, desc.pages.size)
        assertTrue(desc.presets.isNotEmpty())
        val ccs = desc.parameters.map { it.cc }
        assertEquals(ccs.size, ccs.distinct().size)
        assertTrue(desc.parameters.all { it.cc in 0..127 })
    }

    @Test
    fun channelOwnershipEnforcesSixUniqueChannelsAndFreeLookup() {
        assertFalse(JiantModuleBackend.attachTrack(-1, 0))
        assertFalse(JiantModuleBackend.attachTrack(16, 0))
        assertFalse(JiantModuleBackend.attachTrack(0, -1))
        assertFalse(JiantModuleBackend.attachTrack(0, 6))
        assertFalse(JiantModuleBackend.noteOn(0, 60, 100, channel = -1))
        assertFalse(JiantModuleBackend.noteOn(0, 60, 100, channel = 6))
        assertFalse(JiantModuleBackend.noteOff(0, 60, channel = -1))
        assertFalse(JiantModuleBackend.noteOff(0, 60, channel = 6))
        assertFalse(JiantModuleBackend.sendCc(0, 74, 0.5f, channel = -1))
        assertFalse(JiantModuleBackend.sendCc(0, 74, 0.5f, channel = 6))
        assertFalse(JiantModuleBackend.sendCc(0, 128, 0.5f, channel = 0))
        assertFalse(JiantModuleBackend.pitchBend(0, 0.25f, channel = -1))
        assertFalse(JiantModuleBackend.pitchBend(0, 0.25f, channel = 6))
        assertFalse(JiantModuleBackend.programChange(0, 1, channel = -1))
        assertFalse(JiantModuleBackend.programChange(0, 1, channel = 6))
        assertFalse(JiantModuleBackend.programChange(0, 128, channel = 0))

        assertTrue(JiantModuleBackend.attachTrack(0, 0))
        assertTrue(JiantModuleBackend.isChannelOccupied(0))
        assertFalse(JiantModuleBackend.isChannelOccupied(0, excludingTrackIndex = 0))
        assertFalse(JiantModuleBackend.attachTrack(1, 0))
        assertEquals(1, JiantModuleBackend.availableChannel(1, excludingTrackIndex = 1))

        assertTrue(JiantModuleBackend.attachTrack(1, 5))
        assertEquals(1, JiantModuleBackend.availableChannel(0, excludingTrackIndex = 2))

        assertTrue(JiantModuleBackend.attachTrack(2, 1))
        assertTrue(JiantModuleBackend.attachTrack(3, 2))
        assertTrue(JiantModuleBackend.attachTrack(4, 3))
        assertTrue(JiantModuleBackend.attachTrack(5, 4))
        assertNull(JiantModuleBackend.availableChannel(6, excludingTrackIndex = 6))

        JiantModuleBackend.detachTrack(1)
        assertFalse(JiantModuleBackend.isChannelOccupied(5))
        assertEquals(5, JiantModuleBackend.availableChannel(6, excludingTrackIndex = 6))
    }

    @Test
    fun inPlaceRebindSwitchesChannelAndFreesPreviousChannel() {
        assertTrue(JiantModuleBackend.attachTrack(0, 0))
        assertTrue(JiantModuleBackend.isChannelOccupied(0))
        assertFalse(JiantModuleBackend.attachTrack(1, 0))

        assertTrue(JiantModuleBackend.attachTrack(0, 2))
        assertFalse(JiantModuleBackend.isChannelOccupied(0))
        assertTrue(JiantModuleBackend.isChannelOccupied(2))
        assertTrue(JiantModuleBackend.attachTrack(1, 0))
    }

    @Test
    fun ccProgramChangesAndCoordinatorSnapshotRestoreRoundTrip() {
        val felucca = FeluccaTrackManager()
        val coordinator = TrackInstrumentCoordinator(felucca)
        coordinator.registerModule(JiantModuleBackend)

        assertTrue(coordinator.setTrackSource(0, TrackSoundSource.FirmwareModule("jiant", 0)))
        assertTrue(coordinator.setTrackSource(2, TrackSoundSource.FirmwareModule("jiant", 4)))

        val revBefore = JiantModuleBackend.stateRevision.value
        assertTrue(coordinator.programChange(0, 3))
        assertTrue(coordinator.sendTrackCc(0, 74, 1f))
        assertTrue(coordinator.programChange(2, 5))
        assertTrue(coordinator.sendTrackCc(2, 91, 0.5f))
        assertTrue(JiantModuleBackend.stateRevision.value > revBefore)

        assertEquals(3, JiantModuleBackend.currentProgram(0, 0))
        assertEquals(127, JiantModuleBackend.currentCcValues(0, 0)[74])

        val moduleStates = coordinator.snapshotModuleStates()
        val project =
            Project(
                name = "JiantRoundTrip",
                trackSoundSources = coordinator.snapshotSources(),
                moduleChannelStates = moduleStates,
            )

        val encoded = json.encodeToString(Project.serializer(), project)
        val decoded = json.decodeFromString(Project.serializer(), encoded)

        coordinator.clear()
        assertEquals(0, JiantModuleBackend.currentProgram(0, 0))
        assertTrue(JiantModuleBackend.currentCcValues(0, 0).isEmpty())

        coordinator.restore(
            sources = decoded.trackSoundSources,
            legacyInstruments = decoded.trackInstruments,
            feluccaStates = decoded.trackFeluccaStates,
        )
        coordinator.restoreModuleStates(decoded.moduleChannelStates)

        assertEquals(TrackSoundSource.FirmwareModule("jiant", 0), coordinator.sourceForTrack(0))
        assertEquals(TrackSoundSource.FirmwareModule("jiant", 4), coordinator.sourceForTrack(2))
        assertEquals(3, JiantModuleBackend.currentProgram(0, 0))
        assertEquals(127, JiantModuleBackend.currentCcValues(0, 0)[74])
        assertEquals(5, JiantModuleBackend.currentProgram(2, 4))
        assertEquals(
            ModuleChannelState(program = 3, ccValues = mapOf(74 to 127)),
            decoded.moduleChannelStates["jiant"]?.get(0),
        )

        // Partial restore map must clear omitted channels (channel 4 here) back to program 0 + empty CCs.
        coordinator.restoreModuleStates(
            mapOf("jiant" to mapOf(0 to ModuleChannelState(program = 2, ccValues = mapOf(71 to 40)))),
        )
        assertEquals(2, JiantModuleBackend.currentProgram(0, 0))
        assertEquals(mapOf(71 to 40), JiantModuleBackend.currentCcValues(0, 0))
        assertEquals(0, JiantModuleBackend.currentProgram(2, 4))
        assertTrue(JiantModuleBackend.currentCcValues(2, 4).isEmpty())
    }
}
