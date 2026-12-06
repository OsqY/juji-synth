package com.jujidaw.project

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.model.MidiTarget
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectFeluccaPersistenceTest {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        classDiscriminator = "type"
    }

    @Test
    fun projectRoundTripsFeluccaTrackInstrumentsAndStates() {
        val project = Project(
            name = "FeluccaDemo",
            trackInstruments = mapOf(
                0 to TrackInstrumentKind.SUBTRACTIVE,
                2 to TrackInstrumentKind.FELUCCA,
                5 to TrackInstrumentKind.FELUCCA,
            ),
            trackFeluccaStates = mapOf(
                2 to FeluccaTrackState(
                    engine = FeluccaEngine.LOFI,
                    presetIndex = 1,
                    presetName = "WAVE BASS",
                    params = mapOf(FeluccaParam.E2.nativeId to 0.35f, FeluccaParam.REL.nativeId to 0.8f),
                ),
                5 to FeluccaTrackState(
                    engine = FeluccaEngine.PHASE,
                    presetIndex = 0,
                    presetName = "BRASS",
                ),
            ),
        )

        val encoded = json.encodeToString(project)
        val decoded = json.decodeFromString<Project>(encoded)

        assertEquals(project.trackInstruments, decoded.trackInstruments)
        assertEquals(project.trackFeluccaStates, decoded.trackFeluccaStates)
    }

    @Test
    fun projectRoundTripsPadFeluccaStates() {
        val project = Project(
            name = "FeluccaPadDemo",
            padFeluccaStates = mapOf(
                3 to FeluccaTrackState(
                    engine = FeluccaEngine.ANALOG,
                    presetIndex = 2,
                    presetName = "SUB PAD",
                    params = mapOf(FeluccaParam.E4.nativeId to 0.62f),
                ),
            ),
        )

        val encoded = json.encodeToString(project)
        val decoded = json.decodeFromString<Project>(encoded)

        assertEquals(project.padFeluccaStates, decoded.padFeluccaStates)
    }

    @Test
    fun legacyProjectJsonWithoutFeluccaFieldsDefaultsToSubtractive() {
        val legacyJson = """{"name":"LegacySong","bpm":128.0}"""
        val decoded = json.decodeFromString<Project>(legacyJson)

        assertEquals("LegacySong", decoded.name)
        assertTrue(decoded.trackInstruments.isEmpty())
        assertTrue(decoded.trackSoundSources.isEmpty())
        assertTrue(decoded.trackFeluccaStates.isEmpty())
        assertTrue(decoded.padFeluccaStates.isEmpty())
    }

    @Test
    fun projectRoundTripsTrackSoundSourcesAndModuleCcTarget() {
        val project = Project(
            name = "ModularDemo",
            trackSoundSources = mapOf(
                1 to TrackSoundSource.Felucca,
                3 to TrackSoundSource.FirmwareModule(moduleId = "jiant", channel = 2),
            ),
        )
        val encoded = json.encodeToString(project)
        val decoded = json.decodeFromString<Project>(encoded)
        assertEquals(project.trackSoundSources, decoded.trackSoundSources)

        val target: MidiTarget = MidiTarget.ModuleCcTarget(moduleId = "jiant", channel = 2, ccNumber = 74)
        val encodedTarget = json.encodeToString(target)
        val decodedTarget = json.decodeFromString<MidiTarget>(encodedTarget)
        assertEquals(target, decodedTarget)
        assertEquals("JIANT Ch3 CC74", decodedTarget.displayLabel)
    }

    @Test
    fun feluccaMidiTargetSerializesAndFormatsLabelCleanly() {
        val target: MidiTarget = MidiTarget.FeluccaParamTarget(track = 2, paramId = FeluccaParam.E4.nativeId)
        val encoded = json.encodeToString(target)
        val decoded = json.decodeFromString<MidiTarget>(encoded)

        assertEquals(target, decoded)
        assertEquals("Track 3 Felucca P11", decoded.displayLabel)
    }
}
