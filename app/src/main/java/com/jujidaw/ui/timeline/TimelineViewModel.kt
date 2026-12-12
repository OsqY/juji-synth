package com.jujidaw.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.engine.LivePatternRecorder
import com.jujidaw.engine.RecordedTake
import com.jujidaw.engine.TransportController
import com.jujidaw.model.*
import com.jujidaw.project.ProjectAutosave
import com.jujidaw.project.MixerSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PatternSelectionStore
import com.jujidaw.project.PadPerformanceEvent
import com.jujidaw.project.PadPerformanceEventBus
import com.jujidaw.project.ProjectPathPolicy
import com.jujidaw.project.ProjectSessionEpoch
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.project.TimelineDocumentState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * ViewModel for the Arrangement Timeline screen.
 *
 * Bridges UI interactions to the [TransportController] and keeps UI state
 * (zoom, snap, track mixer, selected pattern, automation editing).
 *
 * TODO(integrator): Provide a singleton [TransportController] via a custom
 * ViewModelProvider.Factory if other screens also need to share transport state.
 */
class TimelineViewModel(
    val transportController: TransportController = JujiDawApp.instance.transportController,
) : ViewModel() {
    private val _transportState = MutableStateFlow(transportController.transportState)
    val transportState: StateFlow<TransportState> = _transportState.asStateFlow()

    private val _arrangement = MutableStateFlow(transportController.arrangement)
    val arrangement: StateFlow<Arrangement> = _arrangement.asStateFlow()

    private val _patterns = MutableStateFlow(transportController.patterns)
    val patterns: StateFlow<List<Pattern>> = _patterns.asStateFlow()

    private val _deletedClips = MutableStateFlow<List<Clip>>(emptyList())
    val deletedClips: StateFlow<List<Clip>> = _deletedClips.asStateFlow()

    private val _selectedPatternId = MutableStateFlow(0)
    val selectedPatternId: StateFlow<Int> = _selectedPatternId.asStateFlow()

    private val _zoom = MutableStateFlow(1f)
    val zoom: StateFlow<Float> = _zoom.asStateFlow()

    private val _followPlayhead = MutableStateFlow(true)
    val followPlayhead: StateFlow<Boolean> = _followPlayhead.asStateFlow()

    // A sixteenth is the most useful starting unit for drum programming and
    // keeps newly placed pads adjacent by default.
    private val _snap = MutableStateFlow(Snap.SIXTEENTH)
    val snap: StateFlow<Snap> = _snap.asStateFlow()

    private val _tool = MutableStateFlow(TimelineTool.SELECT)
    val tool: StateFlow<TimelineTool> = _tool.asStateFlow()

    private val _selectedClipIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedClipIds: StateFlow<Set<String>> = _selectedClipIds.asStateFlow()

    val canUndo: StateFlow<Boolean> = StudioSessionStore.canUndo
    val canRedo: StateFlow<Boolean> = StudioSessionStore.canRedo

    /** Reused by the draw tools so repeated entry does not require a resize every time. */
    private var lastPadDurationTicks: Long = TICKS_PER_STEP.toLong()
    private var lastPatternDurationTicks: Long? = null
    private var clipboard: List<Clip> = emptyList()
    private val recordedPadStarts = mutableMapOf<Int, RecordedPadStart>()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun clearToast() {
        _toastMessage.value = null
    }

    private val _selectedTrack = MutableStateFlow(0)
    val selectedTrack: StateFlow<Int> = _selectedTrack.asStateFlow()

    private val _selectedAutomationParam = MutableStateFlow<String?>(null)
    val selectedAutomationParam: StateFlow<String?> = _selectedAutomationParam.asStateFlow()

    /** Track mixer UI state. Engine wiring pending JNI mixer API. */
    data class TrackUiState(
        val mute: Boolean = false,
        val solo: Boolean = false,
        val arm: Boolean = false,
        val level: Float = 0f,
    )

    private val _trackStates = MutableStateFlow(List(16) { TrackUiState() })
    val trackStates: StateFlow<List<TrackUiState>> = _trackStates.asStateFlow()

    /** Stable wrapper for automation point editing. */
    data class UiAutomationPoint(
        val id: Long,
        val point: AutomationPoint,
    )

    private data class TimelineSnapshot(
        val arrangement: Arrangement,
        val deletedClips: List<Clip>,
        val selectedClipIds: Set<String>,
    )

    private val _automationPoints = MutableStateFlow<List<UiAutomationPoint>>(emptyList())
    val automationPoints: StateFlow<List<UiAutomationPoint>> = _automationPoints.asStateFlow()

    private var pollJob: Job? = null

    private fun resolveAudioClipPath(path: String): String? {
        val app = JujiDawApp.instance
        val appFilesDirectory = app.getExternalFilesDir(null) ?: app.filesDir
        return ProjectPathPolicy
            .appAudioFile(appFilesDirectory, app.currentProjectName, path)
            ?.takeIf(File::isFile)
            ?.absolutePath
    }

    private fun currentProjectDirectory(): File? {
        val app = JujiDawApp.instance
        val appFilesDirectory = app.getExternalFilesDir(null) ?: app.filesDir
        return app.currentProjectName?.let {
            ProjectPathPolicy.projectDirectory(appFilesDirectory.resolve("projects"), it)
        }
    }

    init {
        StudioSessionStore.registerTimelineSync { previous, next ->
            reconcileAudioClips(previous.clips, next.clips)
            transportController.loadArrangement(next)
            val bpm = transportController.transportState.tempoBpm
            SynthEngine.setLoop(
                next.loopEnabled,
                transportController.tickToSample(next.loopStartTick, bpm),
                transportController.tickToSample(next.loopEndTick, bpm),
            )
            transportController.setRecording(transportController.transportState.recording)
        }
        viewModelScope.launch {
            StudioSessionStore.timeline.collect { timelineState ->
                if (_arrangement.value != timelineState.arrangement ||
                    _deletedClips.value != timelineState.deletedClips ||
                    _selectedClipIds.value != timelineState.selectedClipIds
                ) {
                    _arrangement.value = timelineState.arrangement
                    _deletedClips.value = timelineState.deletedClips
                    _selectedClipIds.value = timelineState.selectedClipIds
                    _transportState.value = transportController.transportState
                    refreshAutomationPoints()
                }
            }
        }
        viewModelScope.launch {
            PatternSelectionStore.selectedPattern.collect { selected ->
                _selectedPatternId.value = selected
            }
        }
        viewModelScope.launch {
            PadPerformanceEventBus.events.collect(::recordPadPerformanceEvent)
        }
        LivePatternRecorder.drainPendingTakes().forEach(::commitRecordedPatternTake)
        viewModelScope.launch {
            LivePatternRecorder.completedTakes.collect { take ->
                if (LivePatternRecorder.consumePendingTake(take)) {
                    commitRecordedPatternTake(take)
                }
            }
        }
        viewModelScope.launch {
            ProjectSessionEpoch.epoch.drop(1).collect {
                clipboard = emptyList()
                recordedPadStarts.clear()
                _deletedClips.value = emptyList()
                _selectedClipIds.value = emptySet()
                _selectedTrack.value = 0
                _zoom.value = 1f
                _followPlayhead.value = true
                _arrangement.value = transportController.arrangement
                _patterns.value = transportController.patterns
                _transportState.value = transportController.transportState
                refreshAutomationPoints()
            }
        }
        startPolling()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob =
            viewModelScope.launch {
                while (isActive) {
                    val sample = SynthEngine.getPlayheadSample()
                    // The controller is shared with the global transport and
                    // project loader. Read it on every tick so a Timeline VM
                    // created before auto-load never keeps an empty snapshot.
                    val controllerState = transportController.transportState
                    val tick = transportController.sampleToTick(sample, controllerState.tempoBpm)
                    _transportState.value =
                        controllerState.copy(
                            position = TransportPosition.fromTicks(tick, controllerState.timeSignature),
                        )
                    val controllerArrangement = transportController.arrangement
                    if (_arrangement.value != controllerArrangement) {
                        _arrangement.value = controllerArrangement
                        _deletedClips.value = emptyList()
                        _selectedClipIds.value = emptySet()
                        StudioSessionStore.mutateSilent { doc ->
                            doc.copy(
                                timeline =
                                    TimelineDocumentState(
                                        arrangement = controllerArrangement,
                                        deletedClips = emptyList(),
                                        selectedClipIds = emptySet(),
                                    ),
                            )
                        }
                        refreshAutomationPoints()
                    }
                    _patterns.value = transportController.patterns
                    if (SynthEngine.isLoaded) {
                        val mixerState = MixerSessionStore.snapshot()
                        _trackStates.value =
                            List(16) { index ->
                                val track = mixerState.tracks.getOrNull(index)
                                TrackUiState(
                                    mute = track?.mute ?: false,
                                    solo = track?.solo ?: false,
                                    arm = track?.arm ?: false,
                                    level = SynthEngine.getChannelLevel(index).coerceIn(0f, 1f),
                                )
                            }
                    }
                    delay(100)
                }
            }
    }

    override fun onCleared() {
        pollJob?.cancel()
        // The controller belongs to JujiDawApp and is shared by the global
        // transport bar. Releasing it here would permanently cancel its
        // scheduler whenever the user navigates away from Timeline.
        super.onCleared()
    }

    // ---- Transport ----

    fun play() {
        transportController.play()
        _transportState.value = _transportState.value.copy(playing = true)
    }

    fun stop() {
        transportController.stop()
        _transportState.value = _transportState.value.copy(playing = false)
    }

    fun toggleRecording() {
        val recording = !_transportState.value.recording
        transportController.setRecording(recording)
        _transportState.value = _transportState.value.copy(recording = recording)
    }

    fun setTempo(bpm: Float) {
        val clamped = bpm.coerceIn(30f, 300f)
        transportController.setTempo(clamped)
        _transportState.value = _transportState.value.copy(tempoBpm = clamped)
    }

    fun setSwing(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        transportController.setSwing(clamped)
        _transportState.value = _transportState.value.copy(swing = clamped)
    }

    fun seekToTick(tick: Long) {
        val ts = _transportState.value.timeSignature
        val pos = TransportPosition.fromTicks(tick.coerceAtLeast(0), ts)
        transportController.seek(pos)
        _transportState.value = _transportState.value.copy(position = pos)
    }

    fun nudgePlayhead(ticks: Long) {
        val current = _transportState.value.position.toTicks()
        seekToTick(timelineSaturatingAdd(current, ticks))
    }

    fun resetLoop() {
        val (safeStart, safeEnd) = normalizeLoopRange(0L, PPQ * 4L)
        val newArr =
            _arrangement.value.copy(
                loopEnabled = false,
                loopStartTick = safeStart,
                loopEndTick = safeEnd,
            )
        updateArrangement(
            newArr,
            commandFactory = { before, after -> ArrangementEditCommand("reset_loop", before, after) },
        )
        SynthEngine.setLoop(false, 0L, 0L)
    }

    // ---- Loop ----

    fun toggleLoop() {
        val enabled = !_transportState.value.loopEnabled
        val (safeStart, safeEnd) =
            normalizeLoopRange(
                _arrangement.value.loopStartTick,
                _arrangement.value.loopEndTick,
                minSpanTicks = minimumDuration(),
            )
        _transportState.value = _transportState.value.copy(loopEnabled = enabled)
        val newArr =
            _arrangement.value.copy(
                loopEnabled = enabled,
                loopStartTick = safeStart,
                loopEndTick = safeEnd,
            )
        updateArrangement(
            newArr,
            commandFactory = { before, after -> ArrangementEditCommand("toggle_loop", before, after) },
        )
        val bpm = _transportState.value.tempoBpm
        val startSample = transportController.tickToSample(newArr.loopStartTick, bpm)
        val endSample = transportController.tickToSample(newArr.loopEndTick, bpm)
        SynthEngine.setLoop(enabled, startSample, endSample)
    }

    fun setLoopStartToPlayhead() {
        val tick = _transportState.value.position.toTicks()
        setLoopStart(tick)
    }

    fun setLoopEndToPlayhead() {
        val tick = _transportState.value.position.toTicks()
        setLoopEnd(tick)
    }

    fun setLoopRange(
        startTick: Long,
        endTick: Long,
    ) {
        val minSpan = minimumDuration()
        val (safeStart, safeEnd) = normalizeLoopRange(snapTick(startTick), snapTick(endTick), minSpan)
        val newArr = _arrangement.value.copy(loopStartTick = safeStart, loopEndTick = safeEnd)
        if (newArr == _arrangement.value) return
        updateArrangement(
            newArr,
            commandFactory = { before, after -> ArrangementEditCommand("loop_range", before, after) },
        )
        if (_transportState.value.loopEnabled) {
            val bpm = _transportState.value.tempoBpm
            SynthEngine.setLoop(
                true,
                transportController.tickToSample(safeStart, bpm),
                transportController.tickToSample(safeEnd, bpm),
            )
        }
    }

    private fun setLoopStart(tick: Long) {
        val minSpan = minimumDuration()
        val snapped = snapTick(tick.coerceAtLeast(0L))
        val currentEnd = _arrangement.value.loopEndTick
        val candidateEnd =
            if (snapped >= currentEnd) {
                timelineSaturatingAdd(snapped, PPQ * 4L)
            } else {
                currentEnd
            }
        val (safeStart, safeEnd) = normalizeLoopRange(snapped, candidateEnd, minSpan)
        setLoopRange(safeStart, safeEnd)
    }

    private fun setLoopEnd(tick: Long) {
        val minSpan = minimumDuration()
        val snappedEnd = snapTick(tick.coerceAtLeast(minSpan))
        val currentStart = _arrangement.value.loopStartTick
        val candidateStart =
            if (snappedEnd <= currentStart) {
                (snappedEnd - PPQ * 4L).coerceAtLeast(0L)
            } else {
                currentStart
            }
        val (safeStart, safeEnd) = normalizeLoopRange(candidateStart, snappedEnd, minSpan)
        setLoopRange(safeStart, safeEnd)
    }

    // ---- Punch ----

    fun togglePunch() {
        val state = _transportState.value
        val enabling = !state.punchEnabled
        val current = _arrangement.value
        val oneBarTicks = PPQ * state.timeSignature.numerator.toLong()
        val newArr =
            if (enabling) {
                enablePunchArrangement(current, state.position.toTicks(), oneBarTicks)
            } else {
                current.copy(punchEnabled = false)
            }
        updateArrangement(newArr)
        _transportState.value = transportController.transportState
        transportController.setRecording(_transportState.value.recording)
    }

    fun setPunchInToPlayhead() {
        val tick = _transportState.value.position.toTicks()
        val oneBarTicks = PPQ * _transportState.value.timeSignature.numerator.toLong()
        val newArr = setPunchInArrangement(_arrangement.value, tick, oneBarTicks)
        updateArrangement(newArr)
        if (_transportState.value.recording) transportController.setRecording(true)
    }

    fun setPunchOutToPlayhead() {
        val tick = _transportState.value.position.toTicks()
        val oneBarTicks = PPQ * _transportState.value.timeSignature.numerator.toLong()
        val newArr =
            _arrangement.value.copy(
                punchInTick = minOf(_arrangement.value.punchInTick, (tick - oneBarTicks).coerceAtLeast(0L)),
                punchOutTick = tick.coerceAtLeast(1L),
            )
        updateArrangement(newArr)
        if (_transportState.value.recording) transportController.setRecording(true)
    }

    // ---- Zoom / Snap ----

    fun setZoom(z: Float) {
        _zoom.value = sanitizeTimelineZoom(z, fallback = _zoom.value)
    }

    fun setFollowPlayhead(enabled: Boolean) {
        _followPlayhead.value = enabled
    }

    fun disableFollowPlayhead() {
        _followPlayhead.value = false
    }

    fun setSnap(s: Snap) {
        _snap.value = s
    }

    fun setTool(tool: TimelineTool) {
        _tool.value = tool
        if (tool != TimelineTool.SELECT) _selectedClipIds.value = emptySet()
    }

    fun undo() {
        StudioSessionStore.undo() ?: return
        scheduleAutosave()
    }

    fun redo() {
        StudioSessionStore.redo() ?: return
        scheduleAutosave()
    }

    // ---- Tracks ----

    fun selectTrack(index: Int) {
        _selectedTrack.value = index.coerceIn(0, 15)
    }

    fun selectPattern(id: Int) {
        PatternSelectionStore.select(id)
    }

    fun selectPad(index: Int) {
        PadSelectionStore.select(index)
    }

    fun toggleMuteTrack(index: Int) {
        val target = index.coerceIn(0, 15)
        val mute = !_trackStates.value[target].mute
        if (SynthEngine.isLoaded) SynthEngine.setChannelMute(target, mute)
        StudioSessionStore.commitEdit(
            kind = StudioEditKind.MIXER,
            label = "Toggle track ${target + 1} mute",
        ) { doc ->
            doc.copy(
                mixer =
                    doc.mixer.copy(
                        tracks =
                            doc.mixer.tracks.mapIndexed { i, track ->
                                if (i == target) track.copy(mute = mute) else track
                            },
                    ),
            )
        }
        _trackStates.value =
            _trackStates.value.mapIndexed { i, s ->
                if (i == target) s.copy(mute = mute) else s
            }
    }

    fun toggleSoloTrack(index: Int) {
        val target = index.coerceIn(0, 15)
        val solo = !_trackStates.value[target].solo
        if (SynthEngine.isLoaded) SynthEngine.setChannelSolo(target, solo)
        MixerSessionStore.updateTrack(target) { it.copy(solo = solo) }
        _trackStates.value =
            _trackStates.value.mapIndexed { i, s ->
                if (i == target) s.copy(solo = solo) else s
            }
    }

    fun toggleArmTrack(index: Int) {
        val target = index.coerceIn(0, 15)
        val arm = !_trackStates.value[target].arm
        if (SynthEngine.isLoaded) {
            for (track in 0 until 16) SynthEngine.setChannelArm(track, arm && track == target)
        }
        MixerSessionStore.update { state ->
            state.copy(
                tracks = state.tracks.mapIndexed { index, track ->
                    track.copy(arm = arm && index == target)
                },
            )
        }
        _trackStates.value =
            _trackStates.value.mapIndexed { i, s ->
                s.copy(arm = arm && i == target)
            }
    }

    /** Recording follows the single armed mixer row, or the last row touched by the user. */
    fun recordingTrack(): Int = _trackStates.value.indexOfFirst { it.arm }.takeIf { it >= 0 } ?: _selectedTrack.value

    // ---- Clips ----

    /** Base ID for cached pad-trigger patterns (pad 0..31 → id 1000..1031). */
    companion object {
        const val PAD_PATTERN_ID_BASE = 1000
    }

    fun addPatternClip(
        trackIndex: Int,
        startTick: Long,
        patternId: Int = _selectedPatternId.value,
        durationTicks: Long = lastPatternDurationTicks
            ?: _patterns.value.firstOrNull { it.id == patternId }?.lengthTicks
            ?: PPQ * 4L,
    ) {
        val isCanonicalTimelinePattern = patternId in 0..15
        if (!isCanonicalTimelinePattern && _patterns.value.none { it.id == patternId }) return
        val safeTrackIndex = trackIndex.coerceIn(0, 15)
        val snapped = snapTick(startTick.coerceAtLeast(0))
        val duration = normalizeDuration(durationTicks)
        val newClip =
            PatternClip(
                id = "clip_${System.nanoTime()}",
                trackIndex = safeTrackIndex,
                startTick = snapped,
                durationTicks = duration,
                patternId = patternId,
            )
        val before = timelineSnapshot()
        _selectedClipIds.value = setOf(newClip.id)
        updateClips(
            _arrangement.value.clips + newClip,
            historyBefore = before,
            commandFactory = { previous, after -> AddClipCommand(setOf(newClip.id), previous, after) },
        )
    }

    fun addAudioClip(
        trackIndex: Int,
        startTick: Long,
        path: String,
        durationTicks: Long,
    ) {
        if (path.isBlank()) return
        val safePath = resolveAudioClipPath(path) ?: return
        val projectDirectory = currentProjectDirectory() ?: return
        val relativePath = ProjectPathPolicy.relativeAudioPath(projectDirectory, safePath) ?: return
        val safeTrackIndex = trackIndex.coerceIn(0, 15)
        val snapped = snapTick(startTick.coerceAtLeast(0))
        val newClip =
            AudioClip(
                id = "clip_${System.nanoTime()}",
                trackIndex = safeTrackIndex,
                startTick = snapped,
                durationTicks = durationTicks.coerceAtLeast(TICKS_PER_STEP.toLong()),
                audioFilePath = relativePath,
            )
        updateClips(
            _arrangement.value.clips + newClip,
            commandFactory = { previous, after -> AddClipCommand(setOf(newClip.id), previous, after) },
        )
        SynthEngine.loadAudioClip(newClip.id, safePath)
    }

    /** Place a pad on the timeline: creates a pad-trigger clip at [startTick]. */
    fun addPadClip(
        trackIndex: Int,
        startTick: Long,
        padIndex: Int,
        durationTicks: Long = lastPadDurationTicks,
    ) {
        if (padIndex !in 0..31) return
        val safeTrackIndex = trackIndex.coerceIn(0, 15)
        val snapped = snapTick(startTick.coerceAtLeast(0))
        val newClip =
            PadClip(
                id = "padClip_${System.nanoTime()}",
                trackIndex = safeTrackIndex,
                startTick = snapped,
                durationTicks = normalizeDuration(durationTicks),
                padIndex = padIndex,
                velocity = DEFAULT_PAD_CLIP_VELOCITY,
                gateMode = PadGateMode.TIMELINE_GATE,
            )
        val before = timelineSnapshot()
        _selectedClipIds.value = setOf(newClip.id)
        updateClips(
            _arrangement.value.clips + newClip,
            historyBefore = before,
            commandFactory = { previous, after -> AddClipCommand(setOf(newClip.id), previous, after) },
        )
    }

    private fun commitRecordedPatternTake(take: RecordedTake) {
        _patterns.value = transportController.patterns
        _selectedPatternId.value = take.pattern.id
        val newClip =
            PatternClip(
                id = "rec_${take.pattern.id}_${take.takeId}",
                trackIndex = take.targetTrack.coerceIn(0, 15),
                startTick = take.clipStartTick.coerceAtLeast(0L),
                durationTicks = take.pattern.lengthTicks.coerceAtLeast(TICKS_PER_STEP.toLong()),
                patternId = take.pattern.id,
            )
        val before = timelineSnapshot()
        _selectedClipIds.value = setOf(newClip.id)
        updateClips(
            _arrangement.value.clips + newClip,
            historyBefore = before,
            commandFactory = { previous, after -> AddClipCommand(setOf(newClip.id), previous, after) },
        )
    }

    private fun recordPadPerformanceEvent(event: PadPerformanceEvent) {
        if (LivePatternRecorder.isRecordingActive.value) return
        val state = transportController.transportState
        val tick = transportController.sampleToTick(event.sampleTime, state.tempoBpm).coerceAtLeast(0L)
        when (event) {
            is PadPerformanceEvent.On -> {
                if (!state.playing || !state.recording || !isInsidePunch(tick)) return
                recordedPadStarts[event.padIndex] =
                    RecordedPadStart(
                        startTick = snapTick(tick),
                        trackIndex = recordingTrack(),
                        velocity = (event.velocity / 127f).coerceIn(0f, 1f),
                    )
            }

            is PadPerformanceEvent.Off -> {
                val started = recordedPadStarts.remove(event.padIndex) ?: return
                if (!state.playing || !state.recording) return
                val endTick = if (_arrangement.value.punchEnabled) {
                    tick.coerceAtMost(_arrangement.value.punchOutTick)
                } else {
                    tick
                }
                val duration = normalizeDuration(endTick - started.startTick)
                val newClip =
                    PadClip(
                        id = "padClip_${System.nanoTime()}",
                        trackIndex = started.trackIndex,
                        startTick = started.startTick,
                        durationTicks = duration,
                        padIndex = event.padIndex,
                        velocity = started.velocity,
                        gateMode = PadGateMode.TIMELINE_GATE,
                    )
                val before = timelineSnapshot()
                _selectedClipIds.value = setOf(newClip.id)
                updateClips(
                    _arrangement.value.clips + newClip,
                    historyBefore = before,
                    commandFactory = { previous, after -> AddClipCommand(setOf(newClip.id), previous, after) },
                )
            }
        }
    }

    private fun isInsidePunch(tick: Long): Boolean =
        !_arrangement.value.punchEnabled || tick in _arrangement.value.punchInTick until _arrangement.value.punchOutTick

    /** Insert the current source onto the row that was tapped by the user. */
    fun placeSelectedSource(trackIndex: Int, startTick: Long) {
        when (_tool.value) {
            TimelineTool.DRAW_PAD -> addPadClip(trackIndex, startTick, PadSelectionStore.selectedPad.value)
            TimelineTool.DRAW_PATTERN -> addPatternClip(trackIndex, startTick, PatternSelectionStore.selectedPattern.value)
            TimelineTool.SELECT -> selectTrack(trackIndex)
            TimelineTool.DELETE -> Unit
        }
    }

    /**
     * Get or create a cached [Pattern] whose sole note triggers [padIndex].
     */
    private fun getOrCreatePadTriggerPattern(padIndex: Int): Pattern {
        val id = PAD_PATTERN_ID_BASE + padIndex.coerceIn(0, 31)
        return _patterns.value.find { it.id == id } ?: createPadPattern(id, padIndex)
    }

    private fun createPadPattern(
        id: Int,
        padIndex: Int,
    ): Pattern {
        val p =
            Pattern(
                id = id,
                lengthSteps = 4,
                lengthTicks = TICKS_PER_STEP * 4L,
                trackIndex = 1,
                notes =
                    listOf(
                        NoteEvent(
                            note = 60,
                            velocity = 1.0f,
                            startTick = 0L,
                            durationTicks = TICKS_PER_STEP.toLong(),
                            trackIndex = 1,
                            padIndex = padIndex,
                        ),
                    ),
            )
        _patterns.value = _patterns.value + p
        transportController.loadPatterns(_patterns.value)
        scheduleAutosave()
        return p
    }

    fun moveClip(
        clipId: String,
        newStartTick: Long,
        newTrackIndex: Int,
    ) {
        val snapped = snapTick(newStartTick.coerceAtLeast(0))
        val track = newTrackIndex.coerceIn(0, 15)
        if (_arrangement.value.clips.none { it.id == clipId }) return
        updateClips(
            _arrangement.value.clips.map {
                when (it) {
                    is PatternClip -> if (it.id == clipId) it.copy(startTick = snapped, trackIndex = track) else it
                    is PadClip -> if (it.id == clipId) it.copy(startTick = snapped, trackIndex = track) else it
                    is AudioClip -> if (it.id == clipId) it.copy(startTick = snapped, trackIndex = track) else it
                    is NoteClip -> if (it.id == clipId) it.copy(startTick = snapped, trackIndex = track) else it
                }
            },
            commandFactory = { previous, after ->
                MoveClipsCommand(setOf(clipId), previous, after)
            },
        )
    }

    /** Moves the clip IDs captured when a drag gesture began as one transaction. */
    fun moveClips(
        clipIds: Set<String>,
        anchorClipId: String,
        newStartTick: Long,
        newTrackIndex: Int,
    ) {
        val selected = _arrangement.value.clips.filter { it.id in clipIds }.mapTo(linkedSetOf()) { it.id }
        val anchor = _arrangement.value.clips.firstOrNull { it.id == anchorClipId } ?: return
        if (selected.size != clipIds.size || anchorClipId !in selected) return
        val minStart = _arrangement.value.clips.filter { it.id in selected }.minOfOrNull { it.startTick } ?: anchor.startTick
        val minTrack = _arrangement.value.clips.filter { it.id in selected }.minOfOrNull { it.trackIndex } ?: anchor.trackIndex
        val maxTrack = _arrangement.value.clips.filter { it.id in selected }.maxOfOrNull { it.trackIndex } ?: anchor.trackIndex
        val deltaTick = (snapTick(newStartTick) - anchor.startTick).coerceAtLeast(-minStart)
        val safeTrackIndex = newTrackIndex.coerceIn(0, 15)
        val deltaTrack = (safeTrackIndex - anchor.trackIndex).coerceIn(-minTrack, 15 - maxTrack)
        updateClips(
            _arrangement.value.clips.map { clip ->
                if (clip.id !in selected) return@map clip
                moveClipValue(clip, timelineSaturatingAdd(clip.startTick, deltaTick), clip.trackIndex + deltaTrack)
            },
            commandFactory = { previous, after -> MoveClipsCommand(selected, previous, after) },
        )
    }

    fun trimClip(
        clipId: String,
        newDurationTicks: Long,
    ) {
        val d = normalizeDuration(newDurationTicks)
        val changed = _arrangement.value.clips.find { it.id == clipId }
        if (changed == null) return
        if (changed is PadClip) lastPadDurationTicks = d
        if (changed is PatternClip) lastPatternDurationTicks = d
        updateClips(
            _arrangement.value.clips.map {
                when (it) {
                    is PatternClip -> if (it.id == clipId) it.copy(durationTicks = d) else it
                    is PadClip -> if (it.id == clipId) it.copy(durationTicks = d) else it
                    is AudioClip -> if (it.id == clipId) it.copy(durationTicks = d) else it
                    is NoteClip -> if (it.id == clipId) it.copy(durationTicks = d) else it
                }
            },
            commandFactory = { previous, after ->
                ResizeClipCommand(
                    clipId = clipId,
                    previousStart = changed.startTick,
                    previousDuration = changed.durationTicks,
                    newStart = changed.startTick,
                    newDuration = d,
                    before = previous,
                    after = after,
                )
            },
        )
    }

    /** Keep the right edge fixed while changing a clip's left edge. */
    fun trimClipFromLeft(clipId: String, requestedStartTick: Long) {
        val clip = _arrangement.value.clips.find { it.id == clipId } ?: return
        val end = timelineClipEndTick(clip)
        val minDuration = minimumDuration()
        val start = snapTick(requestedStartTick.coerceAtLeast(0)).coerceAtMost(end - minDuration)
        val duration = (end - start).coerceAtLeast(minDuration)
        if (clip is PadClip) lastPadDurationTicks = duration
        if (clip is PatternClip) lastPatternDurationTicks = duration
        updateClips(
            _arrangement.value.clips.map {
                if (it.id != clipId) it else resizeClipValue(it, start, duration)
            },
            commandFactory = { previous, after ->
                ResizeClipCommand(
                    clipId = clipId,
                    previousStart = clip.startTick,
                    previousDuration = clip.durationTicks,
                    newStart = start,
                    newDuration = duration,
                    before = previous,
                    after = after,
                )
            },
        )
    }

    fun selectClip(clipId: String, addToSelection: Boolean = false) {
        _selectedClipIds.value =
            if (addToSelection) {
                _selectedClipIds.value.toggle(clipId)
            } else {
                setOf(clipId)
            }
    }

    fun selectClipsInRange(
        startTick: Long,
        endTick: Long,
        startTrack: Int,
        endTrack: Int,
    ) {
        val left = minOf(startTick, endTick)
        val right = maxOf(startTick, endTick)
        val top = minOf(startTrack, endTrack)
        val bottom = maxOf(startTrack, endTrack)
        _selectedClipIds.value =
            _arrangement.value.clips
                .filter { it.trackIndex in top..bottom && it.startTick < right && timelineClipEndTick(it) > left }
                .mapTo(linkedSetOf()) { it.id }
    }

    fun clearClipSelection() {
        _selectedClipIds.value = emptySet()
    }

    fun copySelectedClips() {
        clipboard = _arrangement.value.clips.filter { it.id in _selectedClipIds.value }
    }

    fun pasteClipboard(anchorTick: Long, anchorTrack: Int) {
        if (clipboard.isEmpty()) return
        val minTick = clipboard.minOf { it.startTick }
        val minTrack = clipboard.minOf { it.trackIndex }
        val maxTrack = clipboard.maxOf { it.trackIndex }
        val trackOffset = anchorTrack.coerceIn(0, 15 - (maxTrack - minTrack)) - minTrack
        val tickOffset = snapTick(anchorTick.coerceAtLeast(0)) - minTick
        val pasted = clipboard.map { clip ->
            copyClipWithNewId(clip, timelineSaturatingAdd(clip.startTick, tickOffset), clip.trackIndex + trackOffset)
        }
        val before = timelineSnapshot()
        _selectedClipIds.value = pasted.mapTo(linkedSetOf()) { it.id }
        updateClips(
            _arrangement.value.clips + pasted,
            historyBefore = before,
            commandFactory = { previous, after -> PasteClipsCommand(pasted.mapTo(linkedSetOf()) { it.id }, previous, after) },
        )
    }

    fun duplicateSelectedClips() {
        val selected = _arrangement.value.clips.filter { it.id in _selectedClipIds.value }
        if (selected.isEmpty()) return
        val minTick = selected.minOf { it.startTick }
        val maxEnd = selected.maxOf(::timelineClipEndTick)
        val offset = normalizeDuration(maxEnd - minTick)
        val duplicated = selected.map { copyClipWithNewId(it, timelineSaturatingAdd(it.startTick, offset), it.trackIndex) }
        val before = timelineSnapshot()
        _selectedClipIds.value = duplicated.mapTo(linkedSetOf()) { it.id }
        updateClips(
            _arrangement.value.clips + duplicated,
            historyBefore = before,
            commandFactory = { previous, after -> DuplicateClipsCommand(duplicated.mapTo(linkedSetOf()) { it.id }, previous, after) },
        )
    }

    fun deleteSelectedClips() {
        val selected = _selectedClipIds.value
        if (selected.isEmpty()) return
        deleteClips(selected)
    }

    /** Explode any selected [PatternClip]s into individual editable [PadClip]/[NoteClip]s as 1 undo transaction. */
    fun explodeSelectedPatterns() {
        val selected = _selectedClipIds.value
        if (selected.isEmpty()) return
        val patternsById = _patterns.value.associateBy { it.id }
        val before = timelineSnapshot()
        val replacements = linkedMapOf<String, List<Clip>>()
        val explodedIds = linkedSetOf<String>()
        var seed = System.nanoTime()
        var sawPatternClip = false

        for (clip in _arrangement.value.clips) {
            if (clip.id !in selected || clip !is PatternClip) continue
            sawPatternClip = true
            val pattern = patternsById[clip.patternId] ?: continue
            val exploded = explodePatternClip(clip, pattern, idSeed = seed++)
            if (exploded.isNotEmpty()) {
                replacements[clip.id] = exploded
                exploded.forEach { explodedIds += it.id }
            }
        }
        if (!sawPatternClip) return
        if (replacements.isEmpty()) {
            _toastMessage.value = "Pattern has no notes in this clip window"
            return
        }

        val nextClips =
            buildList {
                for (clip in _arrangement.value.clips) {
                    val items = replacements[clip.id]
                    if (items != null) addAll(items) else add(clip)
                }
            }
        _selectedClipIds.value = explodedIds
        updateClips(
            newClips = nextClips,
            historyBefore = before,
            commandFactory = { previous, after ->
                ExplodePatternClipsCommand(
                    sourcePatternClipIds = replacements.keys.toSet(),
                    explodedClipIds = explodedIds,
                    before = previous,
                    after = after,
                )
            },
        )
    }

    fun deleteClips(clipIds: Set<String>) {
        if (clipIds.isEmpty()) return
        val removed = _arrangement.value.clips.filter { it.id in clipIds }
        if (removed.isEmpty()) return
        val before = timelineSnapshot()
        removed.filterIsInstance<AudioClip>().forEach { SynthEngine.unloadAudioClip(it.id) }
        _deletedClips.value = _deletedClips.value + removed
        _selectedClipIds.value = _selectedClipIds.value - clipIds
        updateClips(
            _arrangement.value.clips.filterNot { it.id in clipIds },
            historyBefore = before,
            commandFactory = { previous, after -> DeleteClipsCommand(removed.mapTo(linkedSetOf()) { it.id }, previous, after) },
        )
    }

    fun toggleMuteSelectedClips() {
        val selected = _selectedClipIds.value
        if (selected.isEmpty()) return
        val mute = _arrangement.value.clips.any { it.id in selected && !it.mute }
        updateClips(
            _arrangement.value.clips.map { clip ->
                if (clip.id !in selected) clip else copyClipWithMute(clip, mute)
            },
            commandFactory = { previous, after -> MuteClipsCommand(selected, previous, after) },
        )
    }

    fun toggleMuteClip(clipId: String) {
        if (_arrangement.value.clips.none { it.id == clipId }) return
        updateClips(
            _arrangement.value.clips.map {
                val mute = if (it.id == clipId) !it.mute else it.mute
                when (it) {
                    is PatternClip -> it.copy(mute = mute)
                    is PadClip -> it.copy(mute = mute)
                    is AudioClip -> it.copy(mute = mute)
                    is NoteClip -> it.copy(mute = mute)
                }
            },
            commandFactory = { previous, after -> MuteClipsCommand(setOf(clipId), previous, after) },
        )
    }

    fun deleteClip(clipId: String) {
        deleteClips(setOf(clipId))
    }

    fun restoreLastDeletedClip() {
        val clip = _deletedClips.value.lastOrNull() ?: return
        val before = timelineSnapshot()
        _deletedClips.value = _deletedClips.value.dropLast(1)
        updateClips(
            _arrangement.value.clips + clip,
            historyBefore = before,
            commandFactory = { previous, after -> RestoreTrashClipCommand(clip.id, previous, after) },
        )
        if (clip is AudioClip) {
            resolveAudioClipPath(clip.audioFilePath)?.let { SynthEngine.loadAudioClip(clip.id, it) }
        }
    }

    private fun updateClips(
        newClips: List<Clip>,
        historyBefore: TimelineSnapshot = timelineSnapshot(),
        commandFactory: (TimelineSnapshot, TimelineSnapshot) -> TimelineEditCommand<TimelineSnapshot> =
            { before, after -> ArrangementEditCommand("clips", before, after) },
    ) {
        val newArr = _arrangement.value.copy(clips = newClips)
        updateArrangement(newArr, historyBefore, commandFactory)
    }

    private fun updateArrangement(
        newArr: Arrangement,
        historyBefore: TimelineSnapshot = timelineSnapshot(),
        commandFactory: (TimelineSnapshot, TimelineSnapshot) -> TimelineEditCommand<TimelineSnapshot> =
            { before, after -> ArrangementEditCommand("arrangement", before, after) },
    ) {
        if (newArr == _arrangement.value && historyBefore == timelineSnapshot()) return
        val baseDoc = StudioSessionStore.snapshot()
        transportController.loadArrangement(newArr)
        _arrangement.value = transportController.arrangement
        _transportState.value = transportController.transportState
        refreshAutomationPoints()
        val after = timelineSnapshot()
        if (historyBefore == after) return
        val beforeTimeline =
            TimelineDocumentState(
                arrangement = historyBefore.arrangement,
                deletedClips = historyBefore.deletedClips,
                selectedClipIds = historyBefore.selectedClipIds,
            )
        val afterTimeline =
            TimelineDocumentState(
                arrangement = after.arrangement,
                deletedClips = after.deletedClips,
                selectedClipIds = after.selectedClipIds,
            )
        StudioSessionStore.recordExternalEdit(
            kind = StudioEditKind.TIMELINE,
            label = commandFactory(historyBefore, after)::class.simpleName ?: "TimelineEdit",
            before = baseDoc.copy(timeline = beforeTimeline),
            after = baseDoc.copy(timeline = afterTimeline),
        )
        scheduleAutosave()
    }

    private fun timelineSnapshot(): TimelineSnapshot =
        TimelineSnapshot(
            arrangement = _arrangement.value,
            deletedClips = _deletedClips.value,
            selectedClipIds = _selectedClipIds.value,
        )

    private fun reconcileAudioClips(
        previousClips: List<Clip>,
        nextClips: List<Clip>,
    ) {
        val previous = previousClips.filterIsInstance<AudioClip>().associateBy { it.id }
        val next = nextClips.filterIsInstance<AudioClip>().associateBy { it.id }
        previous.values
            .filter { old -> next[old.id]?.audioFilePath != old.audioFilePath }
            .forEach { SynthEngine.unloadAudioClip(it.id) }
        next.values
            .filter { new -> previous[new.id]?.audioFilePath != new.audioFilePath }
            .forEach { clip ->
                resolveAudioClipPath(clip.audioFilePath)?.let { path ->
                    SynthEngine.loadAudioClip(clip.id, path)
                }
            }
    }

    /**
     * Debounced auto-save so timeline edits survive a crash or forced kill
     * (the [com.jujidaw.MainActivity] onStop save only fires on background).
     */
    private fun scheduleAutosave() {
        ProjectAutosave.scheduleAutoSave(
            JujiDawApp.instance,
            transportController,
        )
    }

    // ---- Automation ----

    fun selectAutomationParam(paramId: String?) {
        _selectedAutomationParam.value = paramId
        refreshAutomationPoints()
    }

    private fun refreshAutomationPoints() {
        val param = _selectedAutomationParam.value
        val pts =
            if (param == null) {
                emptyList()
            } else {
                _arrangement.value.automation.filter { it.paramId == param }
            }
        _automationPoints.value =
            pts.mapIndexed { idx, p ->
                UiAutomationPoint(id = idx.toLong(), point = p)
            }
    }

    fun addAutomationPoint(
        paramId: String,
        tick: Long,
        value: Float,
        curve: AutomationCurve = AutomationCurve.LINEAR,
    ) {
        val newPoint = AutomationPoint(paramId, tick.coerceAtLeast(0), value.coerceIn(0f, 1f), curve)
        val newArr =
            _arrangement.value.copy(
                automation = _arrangement.value.automation + newPoint,
            )
        updateArrangement(newArr)
        refreshAutomationPoints()
    }

    fun moveAutomationPoint(
        id: Long,
        newTick: Long,
        newValue: Float,
    ) {
        val ui = _automationPoints.value.find { it.id == id } ?: return
        val oldList = _arrangement.value.automation.toMutableList()
        val idx =
            oldList.indexOfFirst {
                it === ui.point || (it.paramId == ui.point.paramId && it.tick == ui.point.tick && it.value == ui.point.value)
            }
        if (idx >= 0) {
            oldList[idx] =
                ui.point.copy(
                    tick = newTick.coerceAtLeast(0),
                    value = newValue.coerceIn(0f, 1f),
                )
            updateArrangement(_arrangement.value.copy(automation = oldList))
            refreshAutomationPoints()
        }
    }

    fun deleteAutomationPoint(id: Long) {
        val ui = _automationPoints.value.find { it.id == id } ?: return
        val newList =
            _arrangement.value.automation.filterNot {
                it.paramId == ui.point.paramId && it.tick == ui.point.tick && it.value == ui.point.value
            }
        updateArrangement(_arrangement.value.copy(automation = newList))
        refreshAutomationPoints()
    }

    // ---- Patterns ----

    fun loadPatterns(patterns: List<Pattern>) {
        _patterns.value = patterns
        transportController.loadPatterns(patterns)
    }

    // ---- Helpers ----

    fun snapTick(tick: Long): Long {
        if (_snap.value == Snap.FREE) return tick.coerceAtLeast(0)
        return snapTimelineTick(tick, _snap.value.ticks)
    }

    private fun minimumDuration(): Long = if (_snap.value == Snap.FREE) 1L else _snap.value.ticks

    private fun normalizeDuration(duration: Long): Long {
        return normalizeTimelineDuration(duration, _snap.value.ticks, _snap.value == Snap.FREE)
    }

    private fun moveClipValue(clip: Clip, start: Long, track: Int): Clip =
        when (clip) {
            is PatternClip -> clip.copy(startTick = start, trackIndex = track)
            is PadClip -> clip.copy(startTick = start, trackIndex = track)
            is AudioClip -> clip.copy(startTick = start, trackIndex = track)
            is NoteClip -> clip.copy(startTick = start, trackIndex = track)
        }

    private fun resizeClipValue(clip: Clip, start: Long, duration: Long): Clip =
        when (clip) {
            is PatternClip -> {
                val patternLength = _patterns.value.firstOrNull { it.id == clip.patternId }?.lengthTicks ?: 1L
                val offset =
                    timelinePatternContentOffset(
                        contentOffsetTicks = clip.contentOffsetTicks,
                        newStartTick = start,
                        previousStartTick = clip.startTick,
                        patternLengthTicks = patternLength,
                    )
                clip.copy(startTick = start, durationTicks = duration, contentOffsetTicks = offset)
            }
            is PadClip -> clip.copy(startTick = start, durationTicks = duration)
            is AudioClip -> clip.copy(startTick = start, durationTicks = duration)
            is NoteClip -> clip.copy(startTick = start, durationTicks = duration)
        }

    private fun copyClipWithMute(clip: Clip, mute: Boolean): Clip =
        when (clip) {
            is PatternClip -> clip.copy(mute = mute)
            is PadClip -> clip.copy(mute = mute)
            is AudioClip -> clip.copy(mute = mute)
            is NoteClip -> clip.copy(mute = mute)
        }

    private fun copyClipWithNewId(clip: Clip, start: Long, track: Int): Clip {
        val id = "clip_${System.nanoTime()}_${clip.id.hashCode()}"
        return when (clip) {
            is PatternClip -> clip.copy(id = id, startTick = start, trackIndex = track)
            is PadClip -> clip.copy(id = id, startTick = start, trackIndex = track)
            is AudioClip -> clip.copy(id = id, startTick = start, trackIndex = track)
            is NoteClip -> clip.copy(id = id, startTick = start, trackIndex = track)
        }
    }

    private data class RecordedPadStart(
        val startTick: Long,
        val trackIndex: Int,
        val velocity: Float,
    )

    enum class Snap(
        val ticks: Long,
        val label: String,
    ) {
        FREE(1L, "Free"),
        BAR(PPQ * 4L, "Bar"),
        QUARTER(PPQ.toLong(), "1/4"),
        EIGHTH((PPQ / 2).toLong(), "1/8"),
        SIXTEENTH((PPQ / 4).toLong(), "1/16"),
    }
}

enum class TimelineTool {
    SELECT,
    DELETE,
    DRAW_PAD,
    DRAW_PATTERN,
}

internal const val DEFAULT_PAD_CLIP_VELOCITY = 100f / 127f

private fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

/** Build a valid punch range without making UI state briefly invalid. */
internal fun enablePunchArrangement(
    arrangement: Arrangement,
    currentTick: Long,
    oneBarTicks: Long,
): Arrangement =
    if (arrangement.punchInTick < arrangement.punchOutTick) {
        arrangement.copy(punchEnabled = true)
    } else {
        val punchIn = currentTick.coerceIn(0L, Long.MAX_VALUE - 1L)
        arrangement.copy(
            punchEnabled = true,
            punchInTick = punchIn,
            punchOutTick = timelineSaturatingAdd(punchIn, oneBarTicks.coerceAtLeast(1L)),
        )
    }

internal fun setPunchInArrangement(
    arrangement: Arrangement,
    currentTick: Long,
    oneBarTicks: Long,
): Arrangement {
    val punchIn = currentTick.coerceIn(0L, Long.MAX_VALUE - 1L)
    val minimumPunchOut = timelineSaturatingAdd(punchIn, 1L)
    val requestedPunchOut = timelineSaturatingAdd(punchIn, oneBarTicks.coerceAtLeast(1L))
    return arrangement.copy(
        punchInTick = punchIn,
        punchOutTick = maxOf(arrangement.punchOutTick, minimumPunchOut, requestedPunchOut),
    )
}
