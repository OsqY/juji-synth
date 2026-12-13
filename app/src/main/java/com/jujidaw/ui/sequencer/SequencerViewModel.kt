package com.jujidaw.ui.sequencer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.engine.TransportController
import com.jujidaw.model.NoteEvent
import com.jujidaw.model.Pattern
import com.jujidaw.model.PianoRollNote
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.model.TimeSignature
import com.jujidaw.model.TransportPosition
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.AutomationPoint
import com.jujidaw.project.PatternSelectionStore
import com.jujidaw.project.ProjectAutosave
import com.jujidaw.project.ProjectSessionEpoch
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** View mode for the sequencer screen. */
enum class SequencerViewMode { STEP, PIANO_ROLL }

/** Automation parameters exposed to the sequencer automation lane. */
enum class AutomationParam(
    val id: Int,
    val label: String,
) {
    FILTER_CUTOFF(9, "Filter Cutoff"),
    FILTER_RES(10, "Filter Res"),
    AMP_RELEASE(16, "Amp Release"),
    REVERB_MIX(27, "Reverb Mix"),
    DELAY_MIX(29, "Delay Mix"),
    MASTER_VOLUME(38, "Master Vol"),
}

/** A single cell in the 16×16 step grid. */
data class StepCell(
    val active: Boolean = false,
    val velocity: Int = 100, // 0..127
    val gate: Float = 0.8f,
)

/** One track (row) in the step grid: 16 steps.
 *  Row R maps 1:1 to Pad R — [padIndex] determines which pad fires on step. */
data class StepTrack(
    val steps: List<StepCell> = List(16) { StepCell() },
    val defaultNote: Int = 60, // C4 (used for piano-roll only; step grid uses padIndex)
    val padIndex: Int = -1, // pad to trigger (-1 = set from track position)
)

/** Rich pattern model used by the sequencer UI.
 *  Holds both step-grid and piano-roll representations.
 *  The active view mode determines which representation is exported to [TransportController].
 */
data class SequencerPattern(
    val id: Int,
    val name: String = "Pattern ${id + 1}",
    val tracks: List<StepTrack> = List(16) { StepTrack(padIndex = it) },
    val pianoRollNotes: List<PianoRollNote> = emptyList(),
    val lengthSteps: Int = 16,
    val trackIndex: Int = 0,
    val preservedPadNotes: List<NoteEvent> = emptyList(),
)

/** UI state exposed by [SequencerViewModel]. */
data class SequencerUiState(
    val patterns: List<SequencerPattern> = List(16) { SequencerPattern(id = it) },
    val selectedPatternId: Int = 0,
    val viewMode: SequencerViewMode = SequencerViewMode.STEP,
    val isPlaying: Boolean = false,
    val isRecording: Boolean = false,
    val currentStep: Int = 0,
    val bpm: Float = 120f,
    val copyBufferPattern: SequencerPattern? = null,
    val showVelocityPopup: Boolean = false,
    val velocityEditTrack: Int = 0,
    val velocityEditStep: Int = 0,
    val showAutomation: Boolean = false,
    val selectedAutomationParam: AutomationParam = AutomationParam.FILTER_CUTOFF,
    val automationPoints: List<AutomationPoint> = emptyList(),
    val armedAutomationParams: Set<Int> = emptySet<Int>(),
)

/**
 * ViewModel for the pattern sequencer screen.
 *
 * Owns 16 patterns, each with a 16×16 step grid and an independent piano-roll note list.
 * Syncs the active pattern to [TransportController] for playback.
 *
 * ### Public API
 * - [uiState] – observable screen state
 * - [selectPattern], [toggleViewMode], [togglePlay], [toggleRecord], [setBpm]
 * - [toggleStep], [setStepVelocity] – step-grid editing
 * - [copyPattern], [pastePattern], [clearPattern] – pattern clipboard
 * - [updatePianoRollNotes] – piano-roll editing
 *
 * ### Assumptions
 * - The [TransportController] instance is either injected or created with defaults.
 *   For multi-screen usage the integrator should provide a singleton via a ViewModel
 *   factory (see TODO below).
 * - Step-grid notes use the per-track [StepTrack.defaultNote] (default C4=60).
 *   Track index maps to mixer channel via [NoteEvent.trackIndex].
 * - Only the **active view mode** representation is exported to the transport.
 *   Step mode exports the 16×16 grid; piano-roll mode exports [PianoRollNote]s.
 *   The other representation is preserved but silent until the mode is switched.
 */
class SequencerViewModel(
    private val transportController: TransportController = JujiDawApp.instance.transportController,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SequencerUiState())
    val uiState: StateFlow<SequencerUiState> = _uiState.asStateFlow()

    init {
        // Hydrate the editor from the project's canonical patterns.  Keep the
        // fixed 16-slot launcher, but never discard patterns loaded by the
        // timeline/project loader.
        val hydrated = List(16) { id ->
            transportController.patterns.firstOrNull { it.id == id }?.toSequencerPattern()
                ?: SequencerPattern(id = id)
        }
        _uiState.value =
            _uiState.value.copy(
                patterns = hydrated,
                selectedPatternId = PatternSelectionStore.selectedPattern.value,
            )

        // Load initial patterns into the transport controller.
        syncActivePatternToTransport(saveToDisk = false)

        viewModelScope.launch {
            ProjectSessionEpoch.epoch.drop(1).collect {
                val freshPatterns =
                    List(16) { id ->
                        transportController.patterns.firstOrNull { it.id == id }?.toSequencerPattern()
                            ?: SequencerPattern(id = id)
                    }
                val selected = PatternSelectionStore.selectedPattern.value
                _uiState.value =
                    SequencerUiState(
                        patterns = freshPatterns,
                        selectedPatternId = selected,
                        viewMode = SequencerViewMode.STEP,
                        bpm = transportController.transportState.tempoBpm,
                    )
            }
        }

        // Poll transport position to derive current step and playing state.
        viewModelScope.launch {
            while (isActive) {
                val playing = transportController.transportState.playing
                val step = transportController.currentStep
                val bpm = transportController.transportState.tempoBpm
                _uiState.value =
                    _uiState.value.copy(
                        isPlaying = playing,
                        currentStep = step,
                        bpm = bpm,
                    )
                delay(33) // ~30 fps
            }
        }
    }

    fun enterSequencerMode() {
        val selectedId = PatternSelectionStore.selectedPattern.value
        val hydrated =
            List(16) { id ->
                transportController.patterns.firstOrNull { it.id == id }?.toSequencerPattern()
                    ?: SequencerPattern(id = id)
            }
        val activePat = hydrated.getOrNull(selectedId)
        val hasStepHits =
            activePat?.let { pat ->
                pat.tracks.any { t -> t.steps.any { it.active } } || pat.preservedPadNotes.isNotEmpty()
            } == true
        val hasMelodicNotes = activePat?.pianoRollNotes?.isNotEmpty() == true
        val preferredMode =
            when {
                hasMelodicNotes && !hasStepHits -> SequencerViewMode.PIANO_ROLL
                hasStepHits && !hasMelodicNotes -> SequencerViewMode.STEP
                else -> _uiState.value.viewMode
            }
        _uiState.value =
            _uiState.value.copy(
                patterns = hydrated,
                selectedPatternId = selectedId,
                viewMode = preferredMode,
            )
        syncActivePatternToTransport(saveToDisk = false)
        transportController.queuePattern(selectedId)
        transportController.isSequencerMode = true
    }

    fun leaveSequencerMode() {
        if (transportController.transportState.playing) transportController.stop()
        transportController.clearPatternLauncher()
        transportController.isSequencerMode = false
    }

    /** Switch the active pattern (0..15). */
    fun selectPattern(id: Int) {
        if (id !in 0..15) return
        _uiState.value = _uiState.value.copy(selectedPatternId = id)
        PatternSelectionStore.select(id)
        syncActivePatternToTransport()
        // Queue the pattern so the transport can switch on the next bar boundary.
        transportController.queuePattern(id)
    }

    /** Toggle the automation lane overlay on/off in piano-roll mode. */
    fun toggleAutomation() {
        _uiState.value = _uiState.value.copy(showAutomation = !_uiState.value.showAutomation)
    }

    /** Select which automation parameter to show. */
    fun selectAutomationParam(param: AutomationParam) {
        _uiState.value = _uiState.value.copy(selectedAutomationParam = param)
    }

    /** Replace the automation points for the currently selected param. */
    fun updateAutomationPoints(points: List<AutomationPoint>) {
        _uiState.value = _uiState.value.copy(automationPoints = points)
    }

    /**
     * Record an automation point if the given param is armed and the transport
     * is currently playing. Call this from knob/slider change handlers to
     * implement live touch recording.
     *
     * @return true if a point was recorded, false if ignored (not armed or stopped).
     */
    fun recordAutomationIfArmed(
        paramId: Int,
        value: Float,
    ): Boolean {
        if (paramId !in _uiState.value.armedAutomationParams) return false
        if (!transportController.transportState.playing) return false
        val tick =
            transportController.transportState.position.toTicks(
                transportController.transportState.timeSignature,
            )
        val updatedPoints = _uiState.value.automationPoints + AutomationPoint(tick, value)
        _uiState.value = _uiState.value.copy(automationPoints = updatedPoints)
        return true
    }

    /**
     * Toggle arm state for a parameter. When armed and the transport is playing,
     * knob movements on that param are recorded as automation points.
     */
    fun toggleAutomationArm(paramId: Int) {
        val current = _uiState.value.armedAutomationParams
        _uiState.value =
            _uiState.value.copy(
                armedAutomationParams = if (paramId in current) current - paramId else current + paramId,
            )
    }

    /** Toggle between step and piano-roll view. */
    fun toggleViewMode() {
        val newMode =
            when (_uiState.value.viewMode) {
                SequencerViewMode.STEP -> SequencerViewMode.PIANO_ROLL
                SequencerViewMode.PIANO_ROLL -> SequencerViewMode.STEP
            }
        _uiState.value = _uiState.value.copy(viewMode = newMode)
        syncActivePatternToTransport()
    }

    /** Toggle a step cell on/off in the active pattern. */
    fun toggleStep(
        track: Int,
        step: Int,
    ) {
        if (track !in 0..15 || step !in 0..15) return
        val patterns = _uiState.value.patterns.toMutableList()
        val pattern = patterns[_uiState.value.selectedPatternId]
        val tracks = pattern.tracks.toMutableList()
        val trackState = tracks[track]
        val steps = trackState.steps.toMutableList()
        val cell = steps[step]
        val activating = !cell.active
        steps[step] = cell.copy(active = activating)
        tracks[track] = trackState.copy(steps = steps)
        patterns[_uiState.value.selectedPatternId] = pattern.copy(tracks = tracks)
        _uiState.value = _uiState.value.copy(patterns = patterns)
        syncActivePatternToTransport()
        if (activating && SynthEngine.isLoaded) {
            val padIndex = if (trackState.padIndex in 0..31) trackState.padIndex else track
            auditionPadStep(padIndex, cell.velocity.coerceIn(1, 127))
        }
    }

    private fun auditionPadStep(
        padIndex: Int,
        velocity: Int,
    ) {
        viewModelScope.launch {
            com.jujidaw.project.PadHitVisualBus.pulse(padIndex)
            SynthEngine.triggerPad(padIndex, velocity)
            try {
                delay(180L)
            } finally {
                SynthEngine.releasePad(padIndex)
            }
        }
    }

    /** Set velocity for a specific step cell (0..127). */
    fun setStepVelocity(
        track: Int,
        step: Int,
        velocity: Int,
    ) {
        if (track !in 0..15 || step !in 0..15) return
        val patterns = _uiState.value.patterns.toMutableList()
        val pattern = patterns[_uiState.value.selectedPatternId]
        val tracks = pattern.tracks.toMutableList()
        val trackState = tracks[track]
        val steps = trackState.steps.toMutableList()
        val cell = steps[step]
        steps[step] =
            cell.copy(
                active = true,
                velocity = velocity.coerceIn(0, 127),
            )
        tracks[track] = trackState.copy(steps = steps)
        patterns[_uiState.value.selectedPatternId] = pattern.copy(tracks = tracks)
        _uiState.value = _uiState.value.copy(patterns = patterns)
        syncActivePatternToTransport()
    }

    /** Show the velocity popup for a step cell. */
    fun showVelocityEditor(
        track: Int,
        step: Int,
    ) {
        _uiState.value =
            _uiState.value.copy(
                showVelocityPopup = true,
                velocityEditTrack = track,
                velocityEditStep = step,
            )
    }

    /** Dismiss the velocity popup. */
    fun dismissVelocityEditor() {
        _uiState.value = _uiState.value.copy(showVelocityPopup = false)
    }

    /** Copy the active pattern to the internal clipboard. */
    fun copyPattern() {
        val pattern = _uiState.value.patterns[_uiState.value.selectedPatternId]
        _uiState.value = _uiState.value.copy(copyBufferPattern = pattern.copy(id = pattern.id))
    }

    /** Paste the clipboard pattern into the active pattern slot. */
    fun pastePattern() {
        val buffer = _uiState.value.copyBufferPattern ?: return
        val patterns = _uiState.value.patterns.toMutableList()
        val activeId = _uiState.value.selectedPatternId
        patterns[activeId] = buffer.copy(id = activeId, name = buffer.name)
        _uiState.value = _uiState.value.copy(patterns = patterns)
        syncActivePatternToTransport()
    }

    /** Clear all notes in the active pattern (both step grid and piano roll). */
    fun clearPattern() {
        val patterns = _uiState.value.patterns.toMutableList()
        val activeId = _uiState.value.selectedPatternId
        patterns[activeId] = SequencerPattern(id = activeId)
        _uiState.value = _uiState.value.copy(patterns = patterns)
        syncActivePatternToTransport()
    }

    /** Toggle transport play / stop. */
    fun togglePlay() {
        if (_uiState.value.isPlaying) {
            transportController.stop()
        } else {
            // Ensure the active pattern is queued before play.
            transportController.queuePattern(_uiState.value.selectedPatternId)
            transportController.play()
        }
    }

    /** Local transport controls keep Sequencer usable without the global shell. */
    fun stopPlayback() {
        transportController.stop()
        _uiState.value = _uiState.value.copy(isRecording = false)
    }

    fun restartPlayback() {
        transportController.restart()
        transportController.queuePattern(_uiState.value.selectedPatternId)
        transportController.play()
    }

    /** Toggle recording arm. */
    fun toggleRecord() {
        val newRecording = !_uiState.value.isRecording
        _uiState.value = _uiState.value.copy(isRecording = newRecording)
        transportController.setRecording(newRecording)
    }

    /** Update BPM (30..300). */
    fun setBpm(bpm: Float) {
        val clamped = bpm.coerceIn(30f, 300f)
        _uiState.value = _uiState.value.copy(bpm = clamped)
        transportController.setTempo(clamped)
        // Also sync to the legacy engine tempo parameter so other screens stay in sync.
        SynthEngine.setParam(60, clamped)
    }

    /** Replace piano-roll notes for the active pattern. */
    fun updatePianoRollNotes(notes: List<PianoRollNote>) {
        val patterns = _uiState.value.patterns.toMutableList()
        val activeId = _uiState.value.selectedPatternId
        val pattern = patterns[activeId]
        val previousNotes = pattern.pianoRollNotes
        val activeTrack = ActiveTrackStore.activeTrack.value
        val updatedTrackIndex =
            if (previousNotes.isEmpty() && notes.isNotEmpty()) activeTrack else pattern.trackIndex
        patterns[activeId] = pattern.copy(pianoRollNotes = notes, trackIndex = updatedTrackIndex)
        _uiState.value = _uiState.value.copy(patterns = patterns)
        syncActivePatternToTransport()
        if (SynthEngine.isLoaded && notes.size > previousNotes.size) {
            val added = notes.lastOrNull { it !in previousNotes } ?: notes.last()
            auditionMelodicNote(updatedTrackIndex, added.note, added.velocity)
        }
    }

    private fun auditionMelodicNote(
        trackIndex: Int,
        note: Int,
        velocity: Int,
    ) {
        val safeTrack = trackIndex.coerceIn(0, 15)
        val safeNote = note.coerceIn(0, 127)
        val safeVel = velocity.coerceIn(1, 127)
        viewModelScope.launch {
            val capturedSource = TrackInstrumentRegistry.sourceForTrack(safeTrack)
            if (capturedSource !is TrackSoundSource.Subtractive) {
                TrackInstrumentRegistry.noteOn(safeTrack, safeNote, safeVel)
                try {
                    delay(180L)
                } finally {
                    TrackInstrumentRegistry.noteOffForSource(safeTrack, capturedSource, safeNote)
                }
            } else {
                if (safeTrack == 0) SynthEngine.noteOn(safeNote, safeVel)
                else SynthEngine.scheduleNoteOn(safeTrack, safeNote, safeVel / 127f)
                try {
                    delay(180L)
                } finally {
                    if (safeTrack == 0) SynthEngine.noteOff(safeNote)
                    else SynthEngine.scheduleNoteOff(safeTrack, safeNote)
                }
            }
        }
    }

    /** Convert the active [SequencerPattern] to a canonical [Pattern] and push to transport. */
    private fun syncActivePatternToTransport(saveToDisk: Boolean = true) {
        val existingById = transportController.patterns.associateBy { it.id }
        val allPatterns =
            _uiState.value.patterns.map { it.toCanonicalPattern() } +
                existingById.filterKeys { it !in 0..15 }.values
        transportController.loadPatterns(allPatterns)
        if (saveToDisk) {
            scheduleAutosave()
        }
    }

    /**
     * Debounced auto-save so pattern edits survive a crash or forced kill
     * (the [com.jujidaw.MainActivity] onStop save only fires on background).
     */
    private fun scheduleAutosave() {
        ProjectAutosave.scheduleAutoSave(
            JujiDawApp.instance,
            transportController,
        )
    }

    override fun onCleared() {
        // The controller is app-scoped and shared with Timeline/Mixer.  Stop
        // this screen's playback ownership, but never release the singleton.
        leaveSequencerMode()
        super.onCleared()
    }
}

// ── Conversion helpers ─────────────────────────────────────────────

/** Build a [Pattern] from the step-grid representation.
 *  Each row fires a PAD_TRIGGER for its mapped pad.
 */
private fun SequencerPattern.toStepPattern(): Pattern {
    val noteEvents = mutableListOf<NoteEvent>()
    tracks.forEachIndexed { trackIndex, track ->
        // Row R = Pad R; padIndex defaults to track position.
        val padIndex = if (track.padIndex in 0..31) track.padIndex else trackIndex
        track.steps.forEachIndexed { stepIndex, cell ->
            if (cell.active) {
                noteEvents.add(
                    NoteEvent(
                        note = track.defaultNote.coerceIn(0, 127),
                        velocity = cell.velocity / 127f,
                        startTick = stepIndex * TICKS_PER_STEP.toLong(),
                        durationTicks = (TICKS_PER_STEP * cell.gate).toLong().coerceAtLeast(1L),
                        trackIndex = trackIndex,
                        padIndex = padIndex,
                    ),
                )
            }
        }
    }
    return Pattern(
        id = id,
        name = name,
        trackIndex = 1,
        lengthSteps = lengthSteps,
        notes = noteEvents,
    )
}

/** Build a [Pattern] from the piano-roll representation. */
private fun SequencerPattern.toPianoRollPattern(): Pattern {
    val safeTrack = trackIndex.coerceIn(0, 15)
    val noteEvents =
        pianoRollNotes.filterNot { it.muted }.map { prn ->
            NoteEvent(
                note = prn.note.coerceIn(0, 127),
                velocity = prn.velocity / 127f,
                startTick = (prn.startStep * TICKS_PER_STEP).toLong(),
                durationTicks = (prn.duration * TICKS_PER_STEP).toLong().coerceAtLeast(1L),
                trackIndex = safeTrack,
                padIndex = -1,
                isMelodic = true,
            )
        }
    return Pattern(
        id = id,
        name = name,
        trackIndex = safeTrack,
        lengthSteps = 64,
        notes = noteEvents,
    )
}

/** Canonical pattern keeps both editor subsets so switching views cannot erase notes. */
internal fun SequencerPattern.toCanonicalPattern(): Pattern {
    val step = toStepPattern()
    val piano = toPianoRollPattern()
    val maxPianoEndStep =
        pianoRollNotes
            .filterNot { it.muted }
            .maxOfOrNull { kotlin.math.ceil(it.startStep + it.duration).toInt() }
            ?: 0
    val barRoundedPiano =
        if (maxPianoEndStep <= 0) 0 else (((maxPianoEndStep + 15) / 16) * 16)
    val maxPreservedStep =
        preservedPadNotes.maxOfOrNull {
            kotlin.math.ceil((it.startTick + it.durationTicks).toDouble() / TICKS_PER_STEP).toInt()
        } ?: 0
    val barRoundedPreserved =
        if (maxPreservedStep <= 0) 0 else (((maxPreservedStep + 15) / 16) * 16)
    val effectiveSteps = maxOf(lengthSteps, barRoundedPiano, barRoundedPreserved).coerceIn(1, 64)
    val effectiveTrack =
        if (piano.notes.isEmpty() && trackIndex == 0) 1 else trackIndex.coerceIn(0, 15)
    return step.copy(
        trackIndex = effectiveTrack,
        lengthSteps = effectiveSteps,
        lengthTicks = effectiveSteps * TICKS_PER_STEP.toLong(),
        notes = (step.notes + preservedPadNotes + piano.notes).sortedBy { it.startTick },
    )
}

/** Hydrate the rich editor model from canonical project data, preserving multi-bar and Bank-B pad hits. */
internal fun Pattern.toSequencerPattern(): SequencerPattern {
    val indexedStepNotes =
        notes.withIndex().filter { (_, ev) -> !ev.isMelodic }
    val capturedIndices = mutableSetOf<Int>()
    val tracks = List(16) { rowIndex ->
        val matchingTrackNotes = indexedStepNotes.filter { (_, ev) -> ev.trackIndex == rowIndex && ev.padIndex >= 0 }
        val pad = matchingTrackNotes.firstOrNull()?.value?.padIndex ?: rowIndex
        val samePadNotes = matchingTrackNotes.filter { (_, ev) -> ev.padIndex == pad }
        val steps = List(16) { stepIndex ->
            val match = samePadNotes.firstOrNull { (_, ev) ->
                val snappedStep = ((ev.startTick + TICKS_PER_STEP / 2) / TICKS_PER_STEP).toInt()
                snappedStep == stepIndex
            }
            if (match != null) {
                capturedIndices += match.index
            }
            val event = match?.value
            StepCell(
                active = event != null,
                velocity = ((event?.velocity ?: 0.78f) * 127f).roundToInt().coerceIn(0, 127),
                gate = ((event?.durationTicks ?: (TICKS_PER_STEP * 0.8f).toLong()).toFloat() /
                    TICKS_PER_STEP).coerceIn(0.05f, 1f),
            )
        }
        StepTrack(
            steps = steps,
            defaultNote = matchingTrackNotes.firstOrNull()?.value?.note ?: 60,
            padIndex = pad,
        )
    }
    val preservedExtra =
        indexedStepNotes
            .filter { (idx, _) -> idx !in capturedIndices }
            .map { it.value }
    val piano = notes.filter { it.isMelodic }.map { event ->
        PianoRollNote(
            note = event.note,
            startStep = event.startTick.toFloat() / TICKS_PER_STEP,
            duration = event.durationTicks.toFloat() / TICKS_PER_STEP,
            velocity = (event.velocity * 127f).roundToInt().coerceIn(0, 127),
        )
    }
    return SequencerPattern(
        id = id,
        name = name,
        tracks = tracks,
        pianoRollNotes = piano,
        lengthSteps = lengthSteps,
        trackIndex = trackIndex,
        preservedPadNotes = preservedExtra,
    )
}
