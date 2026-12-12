package com.jujidaw.project

import android.content.Context
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.jiant.JiantModuleBackend
import com.jujidaw.audio.jiant.JiantNativeBridge
import com.jujidaw.data.SettingsDataStore
import com.jujidaw.engine.LivePatternRecorder
import com.jujidaw.engine.TransportController
import com.jujidaw.model.Arrangement
import com.jujidaw.model.AudioClip
import com.jujidaw.model.SynthState
import com.jujidaw.model.TimeSignature
import com.jujidaw.model.defaultTrackSynthState
import com.jujidaw.model.toParamsArray
import com.jujidaw.ui.pads.PadParamIds
import com.jujidaw.ui.synth.SynthViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Auto-save / auto-load helpers so the user never loses their work on app
 * close. A single implicit "autosave" project is persisted under the standard
 * projects dir, and its name is remembered in [SettingsDataStore].
 *
 * MixerSessionStore is the persistence authority for control state. Native
 * mixer commands are asynchronous, so reading C++ fields during a save can
 * race the audio thread and capture an older value.
 */
object ProjectAutosave {
    const val AUTOSAVE_NAME = "autosave"

    /**
     * Debounce window for change-triggered auto-save. Rapid edits (toggling many
     * sequencer steps, dragging clips) coalesce into a single disk write.
     */
    private const val AUTOSAVE_DEBOUNCE_MS = 1500L

    /** Dedicated scope for debounced saves; outlives individual ViewModels. */
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Outstanding debounce job; replaced on every new schedule. */
    private var debounceJob: Job? = null

    /** Serialize disk saves with project loads so a stale snapshot cannot win. */
    private val projectIoMutex = Mutex()

    /**
     * True while [autoLoad] is applying a saved project to the engine. Prevents
     * a change-triggered save from clobbering the autosave file with pre-load
     * (often empty) state during startup.
     */
    private val loadInProgress = AtomicBoolean(false)

    /** Build a [MixerState] snapshot from the serializable session store. */
    fun captureMixerState(): MixerState = StudioSessionStore.snapshot().mixer

    /** Pure conversion from a persisted [Project] to a normalized [StudioSessionDocument]. */
    fun documentFromProject(
        project: Project,
        existingActiveTrack: Int = 0,
        projectDirectory: File? = null,
    ): StudioSessionDocument {
        val normalizedTrackSynth = project.trackSynthStates.filterKeys { it in 0 until NUM_TRACKS }
        val effectiveTrackSynth = normalizedTrackSynth + (0 to (normalizedTrackSynth[0] ?: defaultTrackSynthState()))
        val normalizedPads =
            normalizePads(project.pads).map { pad ->
                if (pad.samplePath.isBlank() || projectDirectory == null) {
                    pad
                } else {
                    pad.copy(
                        samplePath = ProjectPathPolicy.audioFile(projectDirectory, pad.samplePath)?.absolutePath.orEmpty(),
                    )
                }
            }
        val enabledPads = normalizedPads.mapIndexedNotNull { index, pad -> index.takeIf { pad.params.synthMode } }.toSet()
        val normalizedPadSynth = project.padSynthStates.filterKeys { it in 0 until NUM_PADS && it in enabledPads }
        return StudioSessionDocument(
            activeTrack = existingActiveTrack.coerceIn(0, NUM_TRACKS - 1),
            preferTrackTarget = true,
            mixer = project.mixerState,
            pads = normalizedPads,
            padSynthStates = normalizedPadSynth,
            trackSynthStates = effectiveTrackSynth,
            trackFeluccaInstruments = project.trackInstruments,
            trackFeluccaStates = project.trackFeluccaStates,
            padFeluccaStates = project.padFeluccaStates,
            timeline = TimelineDocumentState(arrangement = project.arrangement),
        )
    }

    /** Pure conversion from a [StudioSessionDocument] snapshot into a serializable [Project]. */
    fun buildProjectFromDocument(
        name: String,
        doc: StudioSessionDocument,
        bpm: Float = 120f,
        timeSignature: TimeSignature = TimeSignature(),
        swing: Float = 0f,
        patterns: List<com.jujidaw.model.Pattern> = List(16) { com.jujidaw.model.Pattern(id = it) },
        automation: List<AutomationClip> = emptyList(),
        midiMappings: List<com.jujidaw.data.MidiMapping> = emptyList(),
        trackSoundSources: Map<Int, TrackSoundSource> = emptyMap(),
        moduleChannelStates: Map<String, Map<Int, ModuleChannelState>> = emptyMap(),
        jiantClockSync: Boolean = false,
        moduleClockSync: Map<String, Boolean> = emptyMap(),
    ): Project =
        Project(
            name = name,
            bpm = bpm,
            timeSignature = timeSignature,
            swing = swing,
            patterns = patterns,
            arrangement = doc.timeline.arrangement,
            mixerState = doc.mixer,
            midiMappings = midiMappings,
            automation = automation,
            trackSynthStates = doc.trackSynthStates,
            pads = normalizePads(doc.pads),
            padSynthStates = doc.padSynthStates,
            trackInstruments = doc.trackFeluccaInstruments,
            trackSoundSources = trackSoundSources,
            trackFeluccaStates = doc.trackFeluccaStates,
            padFeluccaStates = doc.padFeluccaStates,
            moduleChannelStates = moduleChannelStates,
            jiantClockSync = jiantClockSync,
            moduleClockSync = moduleClockSync,
        )

    /** Build a full [Project] from the live transport + engine state. */
    fun buildProjectFromEngine(
        name: String,
        tc: TransportController,
    ): Project {
        val doc = StudioSessionStore.snapshot()
        val effectiveDoc =
            if (doc.timeline.arrangement != tc.arrangement && tc.arrangement.clips.isNotEmpty() && doc.timeline.arrangement.clips.isEmpty()) {
                doc.copy(timeline = doc.timeline.copy(arrangement = tc.arrangement))
            } else {
                doc
            }
        return buildProjectFromDocument(
            name = name,
            doc = effectiveDoc,
            bpm = tc.transportState.tempoBpm,
            timeSignature = tc.transportState.timeSignature,
            swing = tc.transportState.swing,
            patterns = tc.patterns,
            automation = tc.automationClips.toList(),
            midiMappings = JujiDawApp.instance.midiRouter.mappings.value,
            trackSoundSources = TrackInstrumentRegistry.snapshotSources(),
            moduleChannelStates = TrackInstrumentRegistry.snapshotModuleStates(),
            jiantClockSync = JiantNativeBridge.isClockSyncEnabled(),
            moduleClockSync =
                TrackInstrumentRegistry.registeredModules()
                    .filter { it.fm1Config != null }
                    .associate { it.moduleId to it.isClockSyncEnabled() },
        )
    }

    /** Apply a [Project] to the live engine (BPM, patterns, arrangement, mixer, audio clips). */
    fun applyProjectToEngine(
        project: Project,
        tc: TransportController,
        context: Context,
    ) {
        val projectsBase =
            ProjectPathPolicy.projectDirectory(
                (context.getExternalFilesDir(null) ?: context.filesDir).resolve("projects"),
                project.name,
            ) ?: return
        LivePatternRecorder.reset()
        if (SynthEngine.isLoaded) {
            TrackInstrumentRegistry.registeredModules().forEach { backend ->
                if (backend.fm1Config != null) {
                    backend.stopPlayback()
                }
            }
            tc.arrangement.clips.filterIsInstance<AudioClip>().forEach { oldClip ->
                SynthEngine.unloadAudioClip(oldClip.id)
            }
        }
        (context.applicationContext as? JujiDawApp)?.currentProjectName = project.name
        tc.setTempo(project.bpm)
        tc.setTimeSignature(project.timeSignature)
        tc.setSwing(project.swing)
        tc.loadPatterns(project.patterns)
        tc.loadArrangement(project.arrangement)
        tc.loadAutomation(project.automation)
        val loopStartSample = tickToSample(project.arrangement.loopStartTick, project.bpm)
        val loopEndSample = tickToSample(project.arrangement.loopEndTick, project.bpm)
        SynthEngine.setLoop(project.arrangement.loopEnabled, loopStartSample, loopEndSample)
        applyMixerState(project.mixerState)
        // MIDI controller banks persist app-wide in MidiMappingStore across projects and sessions.
        applyTrackSynthStates(project.trackSynthStates)
        TrackInstrumentRegistry.restore(
            sources = project.trackSoundSources,
            legacyInstruments = project.trackInstruments,
            feluccaStates = project.trackFeluccaStates,
        )
        // Restore Kotlin UI mirrors & fallback module state first, then overlay each active
        // FM-1 firmware binary snapshot so restoreModuleStates never overwrites patches/patterns.
        TrackInstrumentRegistry.restoreModuleStates(project.moduleChannelStates)
        TrackInstrumentRegistry.registeredModules().forEach { backend ->
            if (backend.fm1Config != null) {
                ProjectRepository.readModuleStateFile(projectsBase, backend.moduleId)?.let { bytes ->
                    backend.loadBinaryState(bytes)
                }
                val syncEnabled =
                    project.moduleClockSync[backend.moduleId]
                        ?: if (backend.moduleId == JiantModuleBackend.MODULE_ID) project.jiantClockSync else false
                backend.setClockSync(syncEnabled)
            }
        }
        for (clip in project.arrangement.clips) {
            if (clip is AudioClip) {
                val full = ProjectPathPolicy.audioFile(projectsBase, clip.audioFilePath)
                if (full?.isFile == true) SynthEngine.loadAudioClip(clip.id, full.absolutePath)
            }
        }
        // Make the incoming snapshots authoritative before mode restoration.
        // This prevents a synth state from the previously open project being
        // used as the fallback for an older project with no padSynthStates.
        PadSynthSessionStore.replace(project.padSynthStates)
        // Re-hydrate pad samplers + cached params so pads survive restart.
        applyPadSettings(project.pads, projectsBase)
        applyPadSynthStates(project.padSynthStates)
        PadFeluccaSessionStore.restore(project.padFeluccaStates, normalizePads(project.pads))
        StudioSessionStore.replaceDocument(
            document =
                documentFromProject(
                    project = project,
                    existingActiveTrack = StudioSessionStore.snapshot().activeTrack,
                    projectDirectory = projectsBase,
                ),
            clearHistory = true,
        )
        ProjectSessionEpoch.bump()
    }

    /**
     * Stop transport, unload every audio buffer and native pad, wipe all UI/session stores,
     * and persist a genuinely blank project named [name] without cloning the prior session.
     */
    suspend fun resetToBlankProject(
        name: String,
        tc: TransportController,
        context: Context,
    ): Result<Unit> {
        val appContext = context.applicationContext
        cancelPendingAutoSave()
        loadInProgress.set(true)
        return try {
            withContext(Dispatchers.IO) {
                projectIoMutex.withLock {
                    val blankProject =
                        Project(
                            name = name,
                            bpm = 120f,
                            timeSignature = TimeSignature(),
                            swing = 0f,
                            patterns = List(16) { com.jujidaw.model.Pattern(id = it) },
                            arrangement = Arrangement(),
                            automation = emptyList(),
                            mixerState = MixerState(),
                            midiMappings = emptyList(),
                            pads = List(NUM_PADS) { PadSettings() },
                            padSynthStates = emptyMap(),
                            trackSynthStates = emptyMap(),
                            trackInstruments = emptyMap(),
                            trackFeluccaStates = emptyMap(),
                            padFeluccaStates = emptyMap(),
                        )

                    // Validate target name & persist blank project BEFORE wiping live engine/session state.
                    val repo = ProjectRepository(appContext)
                    val saveRes =
                        repo.saveProject(
                            blankProject,
                            sourceProjectName = null,
                            captureLiveJiantState = false,
                        )
                    if (saveRes.isFailure) return@withLock saveRes

                    LivePatternRecorder.reset()
                    tc.restart()
                    tc.clearPatternLauncher()
                    tc.setTempo(120f)
                    tc.setTimeSignature(TimeSignature())
                    tc.setSwing(0f)

                    if (SynthEngine.isLoaded) {
                        tc.arrangement.clips.filterIsInstance<AudioClip>().forEach { clip ->
                            SynthEngine.unloadAudioClip(clip.id)
                        }
                        SynthEngine.panic()
                        SynthEngine.resetEffects()
                        SynthEngine.setLoop(false, 0L, 0L)
                        for (i in 0 until NUM_PADS) {
                            SynthEngine.releasePad(i)
                            SynthEngine.clearPad(i)
                            SynthEngine.setPadSynthEnabled(i, false)
                            SynthEngine.setPadParam(i, PadParamIds.SYNTH_MODE, 0f)
                        }
                    }

                    PadSessionStore.clear()
                    PadSynthSessionStore.clear()
                    TrackSynthSessionStore.clear()
                    MixerSessionStore.set(MixerState())
                    TrackInstrumentRegistry.clear()
                    TrackInstrumentRegistry.registeredModules().forEach { backend ->
                        if (backend.fm1Config != null) {
                            backend.stopPlayback()
                            backend.setClockSync(false)
                        }
                    }
                    JiantNativeBridge.panicAll()
                    PadFeluccaSessionStore.clear()
                    PadSelectionStore.select(0)
                    PatternSelectionStore.select(0)
                    ActiveTrackStore.reset()
                    // App-wide MIDI mapping banks intentionally survive resetting to a blank project.

                    applyProjectToEngine(blankProject, tc, appContext)
                    SettingsDataStore(appContext).setLastProjectName(name)
                    Result.success(Unit)
                }
            }
        } finally {
            loadInProgress.set(false)
        }
    }

    /**
     * Reload pad sample files + cached params into the engine and publish
     * the snapshot to [PadSessionStore] so [PadsViewModel] can sync its UI
     * state (including when it is created after this load).
     */
    fun applyPadSettings(
        pads: List<PadSettings>,
        projectDirectory: File? = null,
    ) {
        val normalized = normalizePads(pads).map { pad ->
            if (pad.samplePath.isBlank() || projectDirectory == null) {
                pad
            } else {
                pad.copy(
                    samplePath = ProjectPathPolicy.audioFile(projectDirectory, pad.samplePath)?.absolutePath.orEmpty(),
                )
            }
        }
        for ((globalIndex, pad) in normalized.withIndex()) {
            if (SynthEngine.isLoaded) {
                SynthEngine.releasePad(globalIndex)
                SynthEngine.clearPad(globalIndex)
            }
            val path = pad.samplePath
            if (path.isNotEmpty() && File(path).isFile) {
                SynthEngine.loadSampleToPad(path, globalIndex)
            }
            val params = pad.params
            applyPadParam(globalIndex, PadParamIds.PITCH, params.pitch)
            applyPadParam(globalIndex, PadParamIds.PAN, params.pan)
            applyPadParam(globalIndex, PadParamIds.VOLUME, params.volume)
            applyPadParam(globalIndex, PadParamIds.ATTACK, params.attack)
            applyPadParam(globalIndex, PadParamIds.RELEASE, params.release)
            applyPadParam(globalIndex, PadParamIds.FILTER_CUTOFF, params.filterCutoff)
            applyPadParam(globalIndex, PadParamIds.FILTER_RESONANCE, params.filterResonance)
            applyPadParam(globalIndex, PadParamIds.REVERSE, if (params.reverse) 1f else 0f)
            applyPadParam(globalIndex, PadParamIds.LOOP, if (params.loop) 1f else 0f)
            applyPadParam(globalIndex, PadParamIds.ONE_SHOT, if (params.oneShot) 1f else 0f)
            applyPadParam(globalIndex, PadParamIds.USE_FILTER, if (params.useFilter) 1f else 0f)
            applyPadParam(globalIndex, PadParamIds.SYNTH_MODE, if (params.synthMode) 1f else 0f)
            applyPadParam(globalIndex, PadParamIds.SYNTH_ROOT_NOTE, params.synthRootNote.toFloat())
        }
        PadSessionStore.set(normalized)
    }

    private fun applyPadParam(
        globalIndex: Int,
        paramId: Int,
        value: Float,
    ) {
        if (!SynthEngine.isLoaded) return
        SynthEngine.setPadParam(globalIndex, paramId, value)
        // Mirror PadsViewModel.setPadParam's synth-mode side effect.
        if (paramId == PadParamIds.SYNTH_MODE) {
            if (value > 0.5f) {
                val state = PadSynthSessionStore.snapshot()[globalIndex] ?: defaultTrackSynthState()
                PadSynthSessionStore.setPadState(globalIndex, state)
                SynthEngine.setPadSynthEnabled(globalIndex, true)
                SynthEngine.applyPadSynthState(globalIndex, state.toParamsArray())
            } else {
                SynthEngine.setPadSynthEnabled(globalIndex, false)
            }
        }
    }

    fun applyMixerState(state: MixerState) {
        MixerSessionStore.set(state)
        if (!SynthEngine.isLoaded) return
        for (i in 0 until 16) {
            repeat(MAX_INSERTS) { slot -> SynthEngine.removeInsertEffect(i, slot) }
            val track = state.tracks.getOrNull(i) ?: continue
            SynthEngine.setChannelFader(i, track.faderDb)
            SynthEngine.setChannelPan(i, track.pan)
            SynthEngine.setChannelMute(i, track.mute)
            SynthEngine.setChannelSolo(i, track.solo)
            SynthEngine.setChannelArm(i, track.arm)
            SynthEngine.setSendLevel(i, 0, track.sendALevel)
            SynthEngine.setSendLevel(i, 1, track.sendBLevel)
            applyInsertChain(i, track.insertFx)
        }
        repeat(MAX_INSERTS) { slot ->
            SynthEngine.removeBusInsertEffect(0, slot)
            SynthEngine.removeBusInsertEffect(1, slot)
            SynthEngine.removeInsertEffect(MASTER_INSERT_TRACK, slot)
        }
        applyBusInsertChain(0, state.busA.insertFx)
        applyBusInsertChain(1, state.busB.insertFx)
        applyMasterInsertChain(state.masterInsertFx)
        SynthEngine.setMasterFader(state.masterFaderDb)
        SynthEngine.setBusFader(0, state.busA.faderDb)
        SynthEngine.setBusFader(1, state.busB.faderDb)
    }

    private fun applyInsertChain(trackIndex: Int, inserts: List<InsertFxSlot>) {
        inserts.forEach { slot ->
            val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                ?: return@forEach
            if (type == SynthEngine.EffectType.None) return@forEach
            SynthEngine.addInsertEffect(trackIndex, slot.slotIndex, type)
            slot.params.forEach { (paramId, value) ->
                SynthEngine.setInsertParam(trackIndex, slot.slotIndex, paramId, value)
            }
            SynthEngine.setInsertBypass(trackIndex, slot.slotIndex, slot.bypass)
        }
    }

    private fun applyBusInsertChain(busIndex: Int, inserts: List<InsertFxSlot>) {
        inserts.forEach { slot ->
            val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                ?: return@forEach
            if (type == SynthEngine.EffectType.None) return@forEach
            SynthEngine.addBusInsertEffect(busIndex, slot.slotIndex, type)
            slot.params.forEach { (paramId, value) ->
                SynthEngine.setBusInsertParam(busIndex, slot.slotIndex, paramId, value)
            }
            SynthEngine.setBusInsertBypass(busIndex, slot.slotIndex, slot.bypass)
        }
    }

    private fun applyMasterInsertChain(inserts: List<InsertFxSlot>) {
        inserts.forEach { slot ->
            val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                ?: return@forEach
            if (type == SynthEngine.EffectType.None) return@forEach
            SynthEngine.addInsertEffect(MASTER_INSERT_TRACK, slot.slotIndex, type)
            slot.params.forEach { (paramId, value) ->
                SynthEngine.setInsertParam(MASTER_INSERT_TRACK, slot.slotIndex, paramId, value)
            }
            SynthEngine.setInsertBypass(MASTER_INSERT_TRACK, slot.slotIndex, slot.bypass)
        }
    }

    /** Restore the active track synth and native modulation snapshots. */
    fun applyTrackSynthStates(states: Map<Int, SynthState>) {
        val normalized = states.filterKeys { it in 0 until NUM_TRACKS }
        val effective = normalized + (0 to (normalized[0] ?: defaultTrackSynthState()))
        TrackSynthSessionStore.replace(effective)
        if (SynthEngine.isLoaded) {
            SynthViewModel.applySynthStateToEngine(effective.getValue(0))
        }
    }

    /** Restore the complete synth snapshots only after pad modes are restored. */
    fun applyPadSynthStates(states: Map<Int, SynthState>) {
        val enabledPads =
            PadSessionStore.snapshot()
                .mapIndexedNotNull { index, pad -> index.takeIf { pad.params.synthMode } }
                .toSet()
        val normalized = states.filterKeys { it in 0 until NUM_PADS && it in enabledPads }
        PadSynthSessionStore.replace(normalized)
        if (!SynthEngine.isLoaded) return
        normalized.forEach { (globalIndex, state) ->
            SynthEngine.setPadSynthEnabled(globalIndex, true)
            SynthEngine.applyPadSynthState(globalIndex, state.toParamsArray())
        }
    }

    /**
     * Schedule a debounced auto-save of the current engine state. Each call
     * resets the timer so only the most recent edit batch is persisted; rapid
     * edits produce a single write.
     *
     * Skipped while a load is in progress, and the load cancels any pending job
     * on entry, so the just-loaded state is never overwritten by stale
     * pre-load state.
     */
    fun scheduleAutoSave(
        context: Context,
        tc: TransportController,
        name: String = AUTOSAVE_NAME,
        delayMs: Long = AUTOSAVE_DEBOUNCE_MS,
    ) {
        val app = context.applicationContext
        debounceJob?.cancel()
        debounceJob =
            saveScope.launch {
                delay(delayMs)
                // A load may have started after scheduling; never write over one.
                if (loadInProgress.get()) return@launch
                runCatching { autoSave(app, tc, name) }
            }
    }

    /** Cancel any pending debounced auto-save (e.g. before an immediate save). */
    fun cancelPendingAutoSave() {
        debounceJob?.cancel()
        debounceJob = null
    }

    /** Save the current engine state into the autosave project. */
    suspend fun autoSave(
        context: Context,
        tc: TransportController,
        name: String = AUTOSAVE_NAME,
    ): Result<Unit> {
        return withContext(Dispatchers.IO) {
            projectIoMutex.withLock {
                if (loadInProgress.get()) return@withLock Result.success(Unit)
                val repo = ProjectRepository(context.applicationContext)
                val project = buildProjectFromEngine(name, tc)
                val result = repo.saveProject(project, JujiDawApp.instance.currentProjectName)
                if (result.isSuccess) {
                    SettingsDataStore(context.applicationContext).setLastProjectName(name)
                }
                result
            }
        }
    }

    /**
     * Load the last project (if any) and apply it to the engine.
     * Returns the loaded project name, or null if there was nothing to load.
     * Failures are returned to the caller so startup can offer recovery.
     */
    suspend fun autoLoad(
        context: Context,
        tc: TransportController,
    ): Result<String?> {
        return withContext(Dispatchers.IO) {
            // Invalidate pending saves before waiting for an in-flight save.
            cancelPendingAutoSave()
            loadInProgress.set(true)
            try {
                projectIoMutex.withLock {
                    val settings = SettingsDataStore(context.applicationContext)
                    val lastName = settings.getLastProjectName()
                    val repo = ProjectRepository(context.applicationContext)
                    val nameToLoad =
                        lastName ?: run {
                            val list = repo.listProjects()
                            list.firstOrNull()?.name
                        } ?: return@withContext Result.success(null)
                    repo.loadProject(nameToLoad).map { project ->
                            applyProjectToEngine(project, tc, context.applicationContext)
                            settings.setLastProjectName(project.name)
                            nameToLoad
                        }
                }
            } finally {
                loadInProgress.set(false)
            }
        }
    }

    private const val NUM_PADS = 32
    private const val NUM_TRACKS = 16
    private const val MAX_INSERTS = 4
    private const val MASTER_INSERT_TRACK = 16

    private fun tickToSample(tick: Long, bpm: Float): Long =
        (tick * (60.0 / bpm) * 48000 / com.jujidaw.model.PPQ).toLong()

    private fun normalizePads(pads: List<PadSettings>): List<PadSettings> = (0 until NUM_PADS).map { pads.getOrNull(it) ?: PadSettings() }
}
