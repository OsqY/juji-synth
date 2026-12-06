package com.jujidaw.project

import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectJiantPersistenceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
            classDiscriminator = "type"
        }

    @Test
    fun projectJsonRoundTripsJiantClockSyncAndLegacyDefaultsFalse() {
        val synced = Project(name = "JiantSync", jiantClockSync = true)
        val encoded = json.encodeToString(synced)
        val decoded = json.decodeFromString<Project>(encoded)
        assertTrue(decoded.jiantClockSync)

        val legacyJson = """{"name":"LegacySong","bpm":120.0}"""
        val legacyDecoded = json.decodeFromString<Project>(legacyJson)
        assertFalse(legacyDecoded.jiantClockSync)
    }

    @Test
    fun syncJiantStateFile_writesAtomicallyAndReadsBack() {
        val projectDir = tempFolder.newFolder("projA")
        val payload = byteArrayOf(0x4A, 0x49, 0x41, 0x4E, 0x54, 1, 2, 3, 4)
        val project =
            Project(
                name = "projA",
                trackSoundSources = mapOf(0 to TrackSoundSource.FirmwareModule("jiant", 0)),
            )

        ProjectRepository.syncJiantStateFile(
            project = project,
            sourceDir = projectDir,
            projectDir = projectDir,
            explicitBytes = payload,
        )

        val binFile = File(projectDir, ProjectRepository.JIANT_STATE_FILE)
        val tmpFile = File(projectDir, "${ProjectRepository.JIANT_STATE_FILE}.tmp")
        assertTrue(binFile.isFile)
        assertFalse(tmpFile.exists())
        assertArrayEquals(payload, ProjectRepository.readJiantStateFile(projectDir))
    }

    @Test
    fun syncJiantStateFile_copiesFromSourceProjectOnSaveAsWhenLiveCaptureUnavailable() {
        val sourceDir = tempFolder.newFolder("sourceProj")
        val targetDir = tempFolder.newFolder("copyProj")
        val payload = byteArrayOf(10, 20, 30, 40, 50)
        File(sourceDir, ProjectRepository.JIANT_STATE_FILE).writeBytes(payload)

        val project =
            Project(
                name = "copyProj",
                trackSoundSources = mapOf(2 to TrackSoundSource.FirmwareModule("jiant", 1)),
            )

        ProjectRepository.syncJiantStateFile(
            project = project,
            sourceDir = sourceDir,
            projectDir = targetDir,
            explicitBytes = null,
            captureLiveState = { null },
        )

        assertArrayEquals(payload, ProjectRepository.readJiantStateFile(targetDir))
    }

    @Test
    fun syncJiantStateFile_deletesStaleFileWhenProjectHasNoJiantTracks() {
        val projectDir = tempFolder.newFolder("projNoJiant")
        val staleFile = File(projectDir, ProjectRepository.JIANT_STATE_FILE)
        staleFile.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(staleFile.exists())

        val project =
            Project(
                name = "projNoJiant",
                trackSoundSources = mapOf(0 to TrackSoundSource.Subtractive),
            )

        ProjectRepository.syncJiantStateFile(
            project = project,
            sourceDir = projectDir,
            projectDir = projectDir,
        )

        assertFalse(staleFile.exists())
        assertNull(ProjectRepository.readJiantStateFile(projectDir))
    }

    @Test
    fun hasJiantTrack_onlyMatchesJiantFirmwareModule() {
        assertFalse(Project(name = "Empty").let(ProjectRepository::hasJiantTrack))
        assertFalse(
            Project(
                name = "FeluccaOnly",
                trackSoundSources = mapOf(0 to TrackSoundSource.Felucca),
            ).let(ProjectRepository::hasJiantTrack),
        )
        assertFalse(
            Project(
                name = "OtherModule",
                trackSoundSources = mapOf(0 to TrackSoundSource.FirmwareModule("other-synth", 0)),
            ).let(ProjectRepository::hasJiantTrack),
        )
        val withJiant =
            Project(
                name = "WithJiant",
                trackSoundSources =
                    mapOf(
                        0 to TrackSoundSource.Subtractive,
                        3 to TrackSoundSource.FirmwareModule("jiant", 2),
                    ),
            )
        assertTrue(ProjectRepository.hasJiantTrack(withJiant))
        assertEquals("jiant_state.bin", ProjectRepository.JIANT_STATE_FILE)
    }
}
