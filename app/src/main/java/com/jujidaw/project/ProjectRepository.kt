package com.jujidaw.project

import android.content.Context
import android.net.Uri
import com.jujidaw.audio.AudioConverter
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.engine.TransportController
import com.jujidaw.model.AudioClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import java.io.File
import java.io.IOException

/**
 * Summary of a saved project shown in the project browser list.
 */
data class ProjectInfo(
    val name: String,
    val lastModified: Long,
    val fileSize: Long
)

/**
 * Repository for project save/load/delete/rename and WAV export.
 *
 * Projects are stored on external files storage under
 * `getExternalFilesDir(null)/projects/<projectName>/project.json`.
 * Audio samples are copied to `projects/<projectName>/samples/`.
 *
 * ### Public API
 * - [listProjects] — scan the projects directory and return summaries.
 * - [saveProject] — serialise [Project] to JSON; copy referenced samples.
 * - [loadProject] — parse JSON and return a [Project] value.
 * - [deleteProject] — remove the project directory recursively.
 * - [renameProject] — rename the project directory and update JSON.
 * - [importAudioClip] — copy a content-URI audio file into the project samples dir.
 * - [exportMix] — render the full arrangement to a stereo WAV file.
 * - [exportStems] — render each track to a separate WAV file.
 *
 * ### Assumptions
 * - The project directory layout is: `projects/<name>/project.json` and
 *   `projects/<name>/samples/` with flat file names.
 * - All audio clips store paths relative to the project directory.
 * - `[SynthEngine]` is already initialised before calling [loadProject].
 * - [exportMix] and [exportStems] use deterministic offline rendering via
 *   `SynthEngine.renderOfflineToWav` and restart the engine in a `finally` block.
 */
class ProjectRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val projectsDir: File
        get() = (context.getExternalFilesDir(null) ?: context.filesDir)
            .resolve("projects")
            .apply { mkdirs() }

    private val appFilesDirectory: File
        get() = context.getExternalFilesDir(null) ?: context.filesDir

    // ── Project CRUD ────────────────────────────────────────────────

    /** Return all saved projects, newest first. */
    fun listProjects(): List<ProjectInfo> {
        val dir = projectsDir
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isDirectory && File(it, "project.json").exists() }
            ?.map { dir ->
                val jsonFile = File(dir, "project.json")
                ProjectInfo(
                    name = dir.name,
                    lastModified = jsonFile.lastModified(),
                    fileSize = jsonFile.length()
                )
            }
            ?.sortedByDescending { it.lastModified }
            ?: emptyList()
    }

    /**
     * Save [project] as JSON.
     *
     * Referenced audio samples are copied into the project's samples/
     * subdirectory. The [Project.samplePaths] list is updated with
     * relative paths.
     */
    suspend fun saveProject(
        project: Project,
        sourceProjectName: String? = null,
        jiantBinaryState: ByteArray? = null,
        captureLiveJiantState: Boolean = true,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val projectDir =
                ProjectPathPolicy.projectDirectory(projectsDir, project.name)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            projectDir.mkdirs()
            val sourceDir = if (sourceProjectName == null) {
                projectDir
            } else {
                ProjectPathPolicy.projectDirectory(projectsDir, sourceProjectName)
            }
            if (sourceDir == null || !sourceDir.isDirectory) {
                return@withContext Result.failure(IOException("Invalid source project name"))
            }
            val normalizedProject =
                normalizeAudioPaths(project, sourceDir, projectDir).getOrElse {
                    return@withContext Result.failure(it)
                }

            // Copy referenced samples into the project samples directory.
            projectDir.resolve("samples").mkdirs()
            for (clip in normalizedProject.arrangement.clips.filterIsInstance<AudioClip>()) {
                val srcFile = ProjectPathPolicy.audioFile(sourceDir, clip.audioFilePath)
                    ?: return@withContext Result.failure(IOException("Audio path is outside the source project"))
                val destFile = ProjectPathPolicy.audioFile(projectDir, clip.audioFilePath)
                    ?: return@withContext Result.failure(IOException("Audio path is outside the target project"))
                destFile.parentFile?.mkdirs()
                if (srcFile.canonicalFile != destFile.canonicalFile) {
                    srcFile.copyTo(destFile, overwrite = true)
                }
            }

            val jsonString = json.encodeToString(normalizedProject)
            writeFileAtomically(File(projectDir, "project.json")) { tmpFile ->
                tmpFile.writeText(jsonString)
            }
            val registeredIds =
                TrackInstrumentRegistry.registeredModules()
                    .filter { it.fm1Config != null }
                    .map { it.moduleId }
            val explicitStates =
                buildMap {
                    if (jiantBinaryState != null) {
                        put(JiantModuleBackend.MODULE_ID, jiantBinaryState)
                    }
                }
            syncModuleStateFiles(
                project = normalizedProject,
                sourceDir = sourceDir,
                projectDir = projectDir,
                moduleIds = registeredIds,
                explicitStates = explicitStates,
                captureLiveState = { id ->
                    if (!captureLiveJiantState) {
                        null
                    } else {
                        TrackInstrumentRegistry.moduleBackend(id)?.saveBinaryState()
                    }
                },
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Load a saved project by name. Returns [IOException] if not found. */
    suspend fun loadProject(name: String): Result<Project> = withContext(Dispatchers.IO) {
        try {
            val projectDir =
                ProjectPathPolicy.projectDirectory(projectsDir, name)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            val jsonFile = projectDir.resolve("project.json")
            if (!jsonFile.exists()) {
                return@withContext Result.failure(IOException("Project not found: $name"))
            }
            val jsonString = jsonFile.readText()
            val project = migrateLegacyPatternNotes(json.decodeFromString<Project>(jsonString))
            if (project.name != name) {
                return@withContext Result.failure(IOException("Project name does not match its directory"))
            }
            validateLoadedAudio(projectDir, project)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Delete a saved project and all its files. */
    suspend fun deleteProject(name: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val projectDir =
                ProjectPathPolicy.projectDirectory(projectsDir, name)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            if (projectDir.exists()) {
                projectDir.deleteRecursively()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Rename a project. Fails if a project with [newName] already exists. */
    suspend fun renameProject(oldName: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val oldDir =
                ProjectPathPolicy.projectDirectory(projectsDir, oldName)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            val newDir =
                ProjectPathPolicy.projectDirectory(projectsDir, newName)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            if (!oldDir.exists()) {
                return@withContext Result.failure(IOException("Project not found: $oldName"))
            }
            if (newDir.exists()) {
                return@withContext Result.failure(IOException("Project already exists: $newName"))
            }
            val oldJsonFile = oldDir.resolve("project.json")
            val originalJson = oldJsonFile.readBytes()
            val jsonString = originalJson.toString(Charsets.UTF_8)
            val project = json.decodeFromString<Project>(jsonString)
            val normalized =
                normalizeAudioPaths(project, oldDir, oldDir).getOrElse {
                    return@withContext Result.failure(it)
                }
            val suffix = System.nanoTime().toString()
            val stagedJson = oldDir.resolve("project.json.rename.$suffix.tmp")
            val backupJson = oldDir.resolve("project.json.rename.$suffix.bak")
            try {
                stagedJson.writeText(json.encodeToString(normalized.copy(name = newName)))
            } catch (e: Exception) {
                stagedJson.delete()
                throw e
            }
            if (!oldJsonFile.renameTo(backupJson)) {
                stagedJson.delete()
                return@withContext Result.failure(IOException("Unable to stage project metadata"))
            }
            if (!stagedJson.renameTo(oldJsonFile)) {
                val restored = backupJson.renameTo(oldJsonFile)
                stagedJson.delete()
                if (!restored) {
                    throw IOException("Rename failed and metadata rollback was unsuccessful")
                }
                return@withContext Result.failure(IOException("Unable to install renamed project metadata"))
            }
            if (!oldDir.renameTo(newDir)) {
                val restored = runCatching {
                    if (!oldJsonFile.delete() || !backupJson.renameTo(oldJsonFile)) {
                        throw IOException("Unable to restore original project metadata")
                    }
                }.isSuccess
                if (!restored) {
                    throw IOException("Rename failed and metadata rollback was unsuccessful")
                }
                return@withContext Result.failure(IOException("Unable to rename project"))
            }
            newDir.resolve(backupJson.name).delete()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ── Audio Import ────────────────────────────────────────────────

    /**
     * Copy an audio file from a content URI into the project's samples
     * directory and load it into the engine.
     *
     * @return the project-relative file path on success.
     */
    suspend fun importAudioClip(
        uri: Uri,
        projectName: String,
        clipId: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val projectDir =
                ProjectPathPolicy.projectDirectory(projectsDir, projectName)
                    ?: return@withContext Result.failure(IOException("Invalid project name"))
            val samplesDir = projectDir.resolve("samples").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val outFile = File(samplesDir, "clip_${stamp}.wav")
            val resolvedClipId = clipId ?: outFile.nameWithoutExtension
            if (!stageAudioAsWav(uri, outFile) { path -> SynthEngine.loadAudioClip(resolvedClipId, path) }) {
                return@withContext Result.failure(IOException("Audio clip could not be imported"))
            }

            Result.success(
                ProjectPathPolicy.relativeAudioPath(projectDir, outFile.absolutePath)
                    ?: return@withContext Result.failure(IOException("Cannot normalize imported audio path")),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Decode or directly copy WAV audio for a pad under the active project. */
    suspend fun importPadSample(uri: Uri, projectName: String, padIndex: Int): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                if (padIndex !in 0..31) return@withContext Result.failure(IOException("Invalid pad index"))
                val projectDir =
                    ProjectPathPolicy.projectDirectory(projectsDir, projectName)
                        ?: return@withContext Result.failure(IOException("Invalid project name"))
                val wavFile = projectDir.resolve("samples/pad_${padIndex}_${System.currentTimeMillis()}.wav")
                wavFile.parentFile?.mkdirs()
                if (!stageAudioAsWav(uri, wavFile) { path -> SynthEngine.loadSampleToPad(path, padIndex) }) {
                    return@withContext Result.failure(IOException("Audio file could not be imported"))
                }
                Result.success(
                    ProjectPathPolicy.relativeAudioPath(projectDir, wavFile.absolutePath)
                        ?: return@withContext Result.failure(IOException("Cannot normalize imported pad path")),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun isWavSource(uri: Uri): Boolean {
        val mimeType = context.contentResolver.getType(uri).orEmpty()
        if (mimeType.contains("wav", ignoreCase = true)) return true
        return uri.lastPathSegment?.endsWith(".wav", ignoreCase = true) == true
    }

    private fun stageAudioAsWav(
        uri: Uri,
        dest: File,
        loadNative: (String) -> Boolean,
    ): Boolean {
        if (isWavSource(uri)) {
            val copied =
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                        true
                    } ?: false
                } catch (_: Exception) {
                    dest.delete()
                    false
                }
            if (copied && loadNative(dest.absolutePath)) {
                return true
            }
            dest.delete()
        }
        if (!AudioConverter.convertToWav(context, uri, dest.absolutePath)) {
            dest.delete()
            return false
        }
        if (!loadNative(dest.absolutePath)) {
            dest.delete()
            return false
        }
        return true
    }

    private fun normalizeAudioPaths(
        project: Project,
        sourceDir: File,
        targetDir: File,
    ): Result<Project> {
        val relativePaths = mutableListOf<String>()
        val clips = project.arrangement.clips.map { clip ->
            if (clip !is AudioClip) return@map clip
            val relativePath = ProjectPathPolicy.relativeAudioPath(sourceDir, clip.audioFilePath)
                ?: return Result.failure(IOException("Audio path is outside the source project"))
            val sourceFile = ProjectPathPolicy.audioFile(sourceDir, relativePath)
                ?: return Result.failure(IOException("Audio path is outside the source project"))
            if (!sourceFile.isFile) return Result.failure(IOException("Audio file not found: $relativePath"))
            relativePaths += relativePath
            clip.copy(audioFilePath = relativePath)
        }
        val pads = project.pads.mapIndexed { index, pad ->
            if (pad.samplePath.isBlank()) return@mapIndexed pad
            val sourceFile = sequenceOf(
                ProjectPathPolicy.audioFile(sourceDir, pad.samplePath),
                ProjectPathPolicy.audioFile(appFilesDirectory, pad.samplePath)
                    ?.takeIf { File(pad.samplePath).isAbsolute },
            ).filterNotNull().firstOrNull { it.isFile }
                ?: return Result.failure(IOException("Pad sample not found: ${pad.samplePath}"))
            val relativePath = projectPadPath(index, sourceFile.name)
            val destination = ProjectPathPolicy.audioFile(targetDir, relativePath)
                ?: return Result.failure(IOException("Pad sample path is outside the target project"))
            destination.parentFile?.mkdirs()
            if (sourceFile.canonicalFile != destination.canonicalFile) {
                sourceFile.copyTo(destination, overwrite = true)
            }
            relativePaths += relativePath
            pad.copy(samplePath = relativePath)
        }
        return Result.success(
            project.copy(
                arrangement = project.arrangement.copy(clips = clips),
                pads = pads,
                samplePaths = relativePaths.distinct(),
            )
        )
    }

    private fun validateLoadedAudio(projectDir: File, project: Project): Result<Project> {
        val relativePaths = mutableListOf<String>()
        val clips = project.arrangement.clips.map { clip ->
            if (clip !is AudioClip) return@map clip
            val audioFile = ProjectPathPolicy.audioFile(projectDir, clip.audioFilePath)
                ?: return Result.failure(IOException("Audio path is outside the project"))
            if (!audioFile.isFile) {
                return Result.failure(IOException("Audio file not found: ${clip.audioFilePath}"))
            }
            val relativePath = ProjectPathPolicy.relativeAudioPath(projectDir, audioFile.absolutePath)
                ?: return Result.failure(IOException("Cannot normalize audio path: ${clip.audioFilePath}"))
            relativePaths += relativePath
            clip.copy(audioFilePath = relativePath)
        }
        val pads = project.pads.mapIndexed { index, pad ->
            if (pad.samplePath.isBlank()) return@mapIndexed pad
            val projectFile = ProjectPathPolicy.audioFile(projectDir, pad.samplePath)
                ?.takeIf { it.isFile }
            val legacyFile = if (File(pad.samplePath).isAbsolute) {
                ProjectPathPolicy.audioFile(appFilesDirectory, pad.samplePath)?.takeIf { it.isFile }
            } else {
                null
            }
            val sourceFile = projectFile ?: legacyFile
                ?: return Result.failure(IOException("Pad sample not found: ${pad.samplePath}"))
            val relativePath = if (projectFile != null) {
                ProjectPathPolicy.relativeAudioPath(projectDir, sourceFile.absolutePath)
            } else {
                val migratedPath = projectPadPath(index, sourceFile.name)
                val destination = ProjectPathPolicy.audioFile(projectDir, migratedPath)
                    ?: return Result.failure(IOException("Pad sample path is outside the project"))
                destination.parentFile?.mkdirs()
                if (sourceFile.canonicalFile != destination.canonicalFile) {
                    sourceFile.copyTo(destination, overwrite = true)
                }
                migratedPath
            } ?: return Result.failure(IOException("Cannot normalize pad sample: ${pad.samplePath}"))
            relativePaths += relativePath
            pad.copy(samplePath = relativePath)
        }
        return Result.success(
            project.copy(
                arrangement = project.arrangement.copy(clips = clips),
                pads = pads,
                samplePaths = relativePaths.distinct(),
            )
        )
    }

    private fun projectPadPath(index: Int, fileName: String): String =
        if (fileName.startsWith("pad_${index}_")) "samples/$fileName"
        else "samples/pad_${index}_$fileName"

    // ── WAV Export ──────────────────────────────────────────────────

    /**
     * Export the full arrangement mix to a stereo WAV file.
     *
     * Uses the engine's offline render path which processes audio at maximum
     * speed without real-time Oboe playback.
     */
    suspend fun exportMix(
        transportController: TransportController,
        outputPath: String,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val arrangement = transportController.arrangement
            val bpm = transportController.transportState.tempoBpm
            val timing = calculateProjectExportTiming(arrangement, bpm)
                .getOrElse { return@withContext Result.failure(it) }

            onProgress(0f)
            transportController.pushScheduleSnapshot()
            val result =
                runWithEngineStoppedForExport(
                    stop = SynthEngine::stop,
                    start = SynthEngine::start,
                ) {
                    onProgress(0.2f)
                    val ok = SynthEngine.renderOfflineToWav(outputPath, trackIndex = -1, totalSamples = timing.totalSamples)
                    onProgress(0.95f)
                    if (ok) Result.success(Unit) else Result.failure(IOException("Offline render failed"))
                }
            if (result.isSuccess) onProgress(1f)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Export each mixer track as a separate WAV stem.
     *
     * Uses the engine's per-track offline render which solos only the
     * target track during render.
     */
    suspend fun exportStems(
        transportController: TransportController,
        outputDir: String,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            File(outputDir).mkdirs()
            val trackCount = 16
            val arrangement = transportController.arrangement
            val bpm = transportController.transportState.tempoBpm
            val timing = calculateProjectExportTiming(arrangement, bpm)
                .getOrElse { return@withContext Result.failure(it) }

            transportController.pushScheduleSnapshot()
            val result =
                runWithEngineStoppedForExport(
                    stop = SynthEngine::stop,
                    start = SynthEngine::start,
                ) {
                    runStemExportLoop(
                        trackCount = trackCount,
                        renderTrack = { track ->
                            val stemPath = File(outputDir, "stem_track_${track + 1}.wav").absolutePath
                            SynthEngine.renderOfflineToWav(stemPath, trackIndex = track, totalSamples = timing.totalSamples)
                        },
                        onProgress = onProgress,
                    )
                }
            if (result.isSuccess) onProgress(1f)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val JIANT_STATE_FILE = "jiant_state.bin"
        const val MODULES_STATE_DIR = "modules"
        const val MODULE_STATE_FILE = "state.bin"
        private val SAFE_MODULE_ID_REGEX = Regex("^[a-z0-9_-]+$")

        internal fun hasModuleTrack(
            project: Project,
            moduleId: String,
        ): Boolean =
            project.trackSoundSources.values.any {
                it is TrackSoundSource.FirmwareModule && it.moduleId == moduleId
            }

        internal fun hasJiantTrack(project: Project): Boolean =
            hasModuleTrack(project, JiantModuleBackend.MODULE_ID)

        internal fun moduleStateFile(
            projectDir: File,
            moduleId: String,
        ): File? {
            if (!SAFE_MODULE_ID_REGEX.matches(moduleId)) return null
            return File(File(File(projectDir, MODULES_STATE_DIR), moduleId), MODULE_STATE_FILE)
        }

        internal fun readModuleStateFile(
            projectDir: File,
            moduleId: String,
        ): ByteArray? {
            moduleStateFile(projectDir, moduleId)
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.let { return it.readBytes() }
            if (moduleId == JiantModuleBackend.MODULE_ID) {
                return readJiantStateFile(projectDir)
            }
            return null
        }

        internal fun readJiantStateFile(projectDir: File): ByteArray? =
            File(projectDir, JIANT_STATE_FILE)
                .takeIf { it.isFile && it.length() > 0L }
                ?.readBytes()

        internal fun syncModuleStateFiles(
            project: Project,
            sourceDir: File,
            projectDir: File,
            moduleIds: Collection<String> = emptyList(),
            explicitStates: Map<String, ByteArray> = emptyMap(),
            captureLiveState: (String) -> ByteArray? = { null },
        ) {
            val activeIds =
                project.trackSoundSources.values
                    .filterIsInstance<TrackSoundSource.FirmwareModule>()
                    .map { it.moduleId }
            val allIds = (moduleIds + activeIds + explicitStates.keys).distinct()
            allIds.forEach { moduleId ->
                val targetFile = moduleStateFile(projectDir, moduleId) ?: return@forEach
                val active = hasModuleTrack(project, moduleId)
                val explicit = explicitStates[moduleId]
                if (!active && explicit == null) {
                    if (targetFile.exists()) {
                        targetFile.delete()
                        targetFile.parentFile?.takeIf { it.isDirectory && it.list()?.isEmpty() == true }?.delete()
                    }
                    if (moduleId == JiantModuleBackend.MODULE_ID) {
                        val legacyFile = File(projectDir, JIANT_STATE_FILE)
                        if (legacyFile.exists()) legacyFile.delete()
                    }
                    return@forEach
                }
                val bytes = explicit ?: captureLiveState(moduleId)
                if (bytes != null && bytes.isNotEmpty()) {
                    targetFile.parentFile?.mkdirs()
                    writeFileAtomically(targetFile) { tmpFile ->
                        tmpFile.writeBytes(bytes)
                    }
                } else if (active && sourceDir.canonicalFile != projectDir.canonicalFile) {
                    val srcFile =
                        moduleStateFile(sourceDir, moduleId)?.takeIf { it.isFile && it.length() > 0L }
                            ?: if (moduleId == JiantModuleBackend.MODULE_ID) {
                                File(sourceDir, JIANT_STATE_FILE).takeIf { it.isFile && it.length() > 0L }
                            } else {
                                null
                            }
                    if (srcFile != null) {
                        targetFile.parentFile?.mkdirs()
                        writeFileAtomically(targetFile) { tmpFile ->
                            srcFile.copyTo(tmpFile, overwrite = true)
                        }
                    }
                }
            }
        }

        internal fun syncJiantStateFile(
            project: Project,
            sourceDir: File,
            projectDir: File,
            explicitBytes: ByteArray? = null,
            captureLiveState: () -> ByteArray? = { null },
        ) {
            val targetFile = File(projectDir, JIANT_STATE_FILE)
            val hasJiant = hasJiantTrack(project)
            if (!hasJiant && explicitBytes == null) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                return
            }
            val bytes = explicitBytes ?: captureLiveState()
            if (bytes != null && bytes.isNotEmpty()) {
                writeFileAtomically(targetFile) { tmpFile ->
                    tmpFile.writeBytes(bytes)
                }
            } else if (hasJiant && sourceDir.canonicalFile != projectDir.canonicalFile) {
                val srcFile = File(sourceDir, JIANT_STATE_FILE)
                if (srcFile.isFile && srcFile.length() > 0L) {
                    writeFileAtomically(targetFile) { tmpFile ->
                        srcFile.copyTo(tmpFile, overwrite = true)
                    }
                }
            }
        }

        internal inline fun runWithEngineStoppedForExport(
            stop: () -> Unit,
            start: () -> Unit,
            block: () -> Result<Unit>,
        ): Result<Unit> {
            stop()
            return try {
                block()
            } finally {
                start()
            }
        }

        internal inline fun runStemExportLoop(
            trackCount: Int,
            renderTrack: (Int) -> Boolean,
            onProgress: (Float) -> Unit,
        ): Result<Unit> {
            for (track in 0 until trackCount) {
                if (!renderTrack(track)) {
                    return Result.failure(IOException("Offline stem render failed for track ${track + 1}"))
                }
                onProgress((track + 1).toFloat() / trackCount)
            }
            return Result.success(Unit)
        }

        internal inline fun writeFileAtomically(
            targetFile: File,
            writeToTmp: (File) -> Unit,
        ) {
            val tmpFile = File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.tmp")
            try {
                writeToTmp(tmpFile)
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
            } catch (e: Throwable) {
                tmpFile.delete()
                throw e
            }
        }
    }
}
