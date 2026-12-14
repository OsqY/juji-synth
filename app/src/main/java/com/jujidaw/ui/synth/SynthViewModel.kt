package com.jujidaw.ui.synth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.data.PresetDao
import com.jujidaw.data.PresetEntity
import com.jujidaw.model.MidiLearnMode
import com.jujidaw.model.MidiLearnState
import com.jujidaw.model.ModulationRoute
import com.jujidaw.model.SynthState
import com.jujidaw.model.defaultTrackSynthState
import com.jujidaw.model.toParamsArray
import com.jujidaw.model.withParamValue
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSynthSessionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.ProjectSessionEpoch
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.project.TrackSynthSessionStore
import com.jujidaw.ui.pads.PadParamIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * UI state for the synth screen.
 */
data class SynthUiState(
    val synthState: SynthState = SynthState(),
    val selectedTrack: Int = 0,
    /** Index of the pad whose synth is being edited (-1 = global synth on channel 0). */
    val selectedPadIndex: Int = -1,
    val activePresetName: String = "Init",
    val activePresetId: Long? = null,
    val midiLearnState: MidiLearnState = MidiLearnState(),
    val showPresetBrowser: Boolean = false,
    val showSaveDialog: Boolean = false,
    val savePresetName: String = "",
    val savePresetCategory: String = "Leads",
    val presetCategory: String = "All",
    val toastMessage: String? = null,
)

/**
 * ViewModel for the synth screen.
 *
 * Owns the synthesizer parameter state and track selection.
 * All tracks currently share a single [SynthState]; per-track parameter
 * isolation is reserved for a future update.
 *
 * ### Public API
 * - [uiState] – observable screen state
 * - [selectTrack] – switch active synth track (0..15)
 * - [updateSynthState] – apply a new parameter snapshot
 * - [loadPreset], [savePreset] – preset I/O via Room
 * - [toggleMidiLearn], [selectParamForLearn], [clearMidiLearn] – MIDI learn flow
 */
class SynthViewModel(
    private val presetDao: PresetDao = JujiDawApp.instance.database.presetDao(),
) : ViewModel() {
    private val initialTrack = ActiveTrackStore.activeTrack.value.coerceIn(0, 15)
    private val _uiState = MutableStateFlow(SynthUiState(selectedTrack = initialTrack))
    val uiState: StateFlow<SynthUiState> = _uiState.asStateFlow()

    private val _presets = MutableStateFlow<List<PresetEntity>>(emptyList())
    val presets: StateFlow<List<PresetEntity>> = _presets.asStateFlow()

    private val presetJson = Json { encodeDefaults = true }

    /** Per-track SynthState map for multi-timbral routing. */
    var trackStates: MutableMap<Int, SynthState> =
        TrackSynthSessionStore.snapshot().toMutableMap().ifEmpty {
            mutableMapOf(0 to defaultTrackSynthState())
        }

    private val trackPresetNames = mutableMapOf<Int, String>()
    private val padPresetNames = mutableMapOf<Int, String>()
    private val trackPresetIds = mutableMapOf<Int, Long?>()
    private val padPresetIds = mutableMapOf<Int, Long?>()
    private val activePreviewEntries = mutableMapOf<Int, Pair<ResolvedPreviewDestination, Int>>()

    private sealed interface ResolvedPreviewDestination {
        data class PadSynth(val padIndex: Int) : ResolvedPreviewDestination

        data class FeluccaTrack(val trackIndex: Int) : ResolvedPreviewDestination

        data class ModuleTrack(
            val trackIndex: Int,
            val moduleId: String,
            val channel: Int,
        ) : ResolvedPreviewDestination

        data class SubtractiveTrack(val trackIndex: Int) : ResolvedPreviewDestination
    }

    /** External MIDI mapping store; injected from the UI layer because it needs a [Context]. */
    var midiMappingStore: MidiMappingStore? = null
        private set

    init {
        viewModelScope.launch {
            presetDao.getAllPresets().collect { _presets.value = it }
        }
        viewModelScope.launch {
            TrackSynthSessionStore.state.collect { states ->
                trackStates = states.toMutableMap().ifEmpty {
                    mutableMapOf(0 to defaultTrackSynthState())
                }
                if (_uiState.value.selectedPadIndex < 0) {
                    trackStates[_uiState.value.selectedTrack]?.let { state ->
                        _uiState.value = _uiState.value.copy(synthState = state)
                    }
                }
            }
        }
        viewModelScope.launch {
            ProjectSessionEpoch.epoch.drop(1).collect {
                releaseAllPreviewNotes()
                trackPresetNames.clear()
                padPresetNames.clear()
                trackPresetIds.clear()
                padPresetIds.clear()
                val restoredStates =
                    TrackSynthSessionStore.snapshot().toMutableMap().ifEmpty {
                        mutableMapOf(0 to defaultTrackSynthState())
                    }
                trackStates = restoredStates
                _uiState.value =
                    SynthUiState(
                        synthState = restoredStates[0] ?: defaultTrackSynthState(),
                        selectedTrack = ActiveTrackStore.activeTrack.value.coerceIn(0, 15),
                        selectedPadIndex = -1,
                        activePresetName = "Init",
                        activePresetId = null,
                    )
            }
        }
    }

    fun setMidiMappingStore(store: MidiMappingStore) {
        midiMappingStore = store
    }

    /** Switch the active synth track (0..15). */
    fun selectTrack(
        index: Int,
        focusTrack: Boolean = true,
    ) {
        if (index !in 0..15) return
        releaseAllPreviewNotes()
        ActiveTrackStore.selectTrack(index, focusTrack = focusTrack)
        val state = trackStates.getOrPut(index) { defaultTrackSynthState() }
        TrackSynthSessionStore.setState(index, state)
        _uiState.value =
            _uiState.value.copy(
                selectedTrack = index,
                selectedPadIndex = -1, // switch back to global synth
                activePresetName = trackPresetNames[index] ?: "Track ${index + 1}",
                activePresetId = trackPresetIds[index],
                synthState = state,
            )
        applySynthStateToEngine(state, resetEffects = true)
    }

    /** Select a pad's synth for editing (0..31 across Banks A and B). */
    fun selectPad(padIndex: Int) {
        if (padIndex !in 0..31) return
        releaseAllPreviewNotes()
        val state = PadSynthSessionStore.snapshot()[padIndex] ?: defaultTrackSynthState()
        PadSynthSessionStore.setPadState(padIndex, state)
        // Selecting a pad in the Synth screen is an explicit request to use
        // its synth voice, not merely inspect an otherwise disconnected DSP
        // instance. Keep native and persisted pad mode in sync.
        SynthEngine.setPadParam(padIndex, PadParamIds.SYNTH_MODE, 1f)
        val existing = PadSessionStore.snapshot().getOrNull(padIndex)
            ?: com.jujidaw.project.PadSettings()
        PadSessionStore.setPad(
            padIndex,
            existing.copy(params = existing.params.copy(synthMode = true)),
        )
        val bankLabel = if (padIndex < 16) "A${padIndex + 1}" else "B${padIndex - 15}"
        val feluccaLabel =
            PadFeluccaSessionStore.stateForPad(padIndex)?.let {
                "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}"
            }
        _uiState.value =
            _uiState.value.copy(
                selectedPadIndex = padIndex,
                activePresetName = feluccaLabel ?: padPresetNames[padIndex] ?: existing.synthPresetName.ifBlank { "Pad $bankLabel" },
                activePresetId = if (feluccaLabel != null) null else padPresetIds[padIndex],
                synthState = state,
            )
        // Push the state to the per-pad synth via the full-state API.
        if (!PadFeluccaSessionStore.hasFelucca(padIndex)) {
            SynthEngine.applyPadSynthState(padIndex, state.toParamsArray())
            SynthEngine.setPadSynthEnabled(padIndex, true)
        }
    }

    /** Replace the current synth state (skipping effect tail resets during live drags). */
    fun updateSynthState(
        newState: SynthState,
        resetEffects: Boolean = false,
    ) {
        val padIdx = _uiState.value.selectedPadIndex
        val prevState = _uiState.value.synthState
        _uiState.value = _uiState.value.copy(synthState = newState)
        if (padIdx >= 0) {
            // Route to per-pad synth
            StudioSessionStore.updateGesture(
                key = synthGestureKey(padIdx, _uiState.value.selectedTrack),
                kind = StudioEditKind.PAD_SYNTH,
                label = "Pad ${padIdx + 1} synth",
            ) { doc ->
                doc.copy(padSynthStates = doc.padSynthStates + (padIdx to newState))
            }
            SynthEngine.applyPadSynthState(padIdx, newState.toParamsArray())
        } else {
            // Route to global synth (channel 0)
            val track = _uiState.value.selectedTrack
            trackStates[track] = newState
            val oldParams = prevState.toParamsArray()
            val newParams = newState.toParamsArray()
            for (i in 0..com.jujidaw.engine.AutomationParamCatalog.AUTOMATION_SYNTH_PARAM_MAX) {
                if (i < oldParams.size && i < newParams.size &&
                    newParams[i] in 0f..1f &&
                    kotlin.math.abs(newParams[i] - oldParams[i]) > 1e-5f
                ) {
                    val paramId = com.jujidaw.engine.AutomationParamCatalog.synthParamId(track, i)
                    activeAutoSynthParams.add(paramId)
                    com.jujidaw.engine.AutomationRecorderHub.recordSample(paramId, newParams[i])
                }
            }
            StudioSessionStore.updateGesture(
                key = synthGestureKey(padIdx, track),
                kind = StudioEditKind.TRACK_SYNTH,
                label = "Track ${track + 1} synth",
            ) { doc ->
                doc.copy(trackSynthStates = doc.trackSynthStates + (track to newState))
            }
            applySynthStateToEngine(newState, resetEffects = resetEffects)
        }
    }

    private val activeAutoSynthParams = mutableSetOf<String>()

    fun commitSynthGesture() {
        val state = _uiState.value
        for (paramId in activeAutoSynthParams) {
            com.jujidaw.engine.AutomationRecorderHub.endGesture(paramId)
        }
        activeAutoSynthParams.clear()
        StudioSessionStore.commitGesture(synthGestureKey(state.selectedPadIndex, state.selectedTrack))
    }

    private fun synthGestureKey(
        padIndex: Int,
        trackIndex: Int,
    ): String = if (padIndex >= 0) "synth:pad:$padIndex" else "synth:track:$trackIndex"

    /** Load a specific [PresetEntity] by ID (collision-safe) and apply it to the engine. */
    fun loadPreset(preset: PresetEntity) {
        if (preset.parametersJson == "{}") {
            showToast("Preset not found")
            return
        }
        try {
            val loadedState = presetJson.decodeFromString(SynthState.serializer(), preset.parametersJson)
            val current = _uiState.value
            if (current.selectedPadIndex >= 0) {
                val padIdx = current.selectedPadIndex
                PadFeluccaSessionStore.clearPad(padIdx)
                padPresetNames[padIdx] = preset.name
                padPresetIds[padIdx] = preset.id
                val existing = PadSessionStore.snapshot().getOrNull(padIdx) ?: com.jujidaw.project.PadSettings()
                PadSessionStore.setPad(
                    padIdx,
                    existing.copy(
                        synthPresetName = preset.name,
                        params = existing.params.copy(synthMode = true),
                    ),
                )
                SynthEngine.setPadSynthEnabled(padIdx, true)
                SynthEngine.setPadParam(padIdx, PadParamIds.SYNTH_MODE, 1f)
            } else {
                trackPresetNames[current.selectedTrack] = preset.name
                trackPresetIds[current.selectedTrack] = preset.id
            }
            _uiState.value =
                current.copy(
                    activePresetName = preset.name,
                    activePresetId = preset.id,
                    showPresetBrowser = false,
                )
            updateSynthState(loadedState, resetEffects = true)
            showToast("Loaded: ${preset.name}")
        } catch (_: Exception) {
            showToast("Failed to load preset")
        }
    }

    /** Load a preset by name from loaded/factory presets and apply it to the engine. */
    fun loadPreset(name: String) {
        val pool = _presets.value.ifEmpty { com.jujidaw.data.factoryPresets }
        val preset = pool.find { it.name == name }
        if (preset == null) {
            showToast("Preset not found")
            return
        }
        loadPreset(preset)
    }

    /** Delete a user-created preset (factory presets are immutable). */
    fun deleteUserPreset(preset: PresetEntity) {
        if (preset.isFactory) return
        viewModelScope.launch {
            presetDao.deletePreset(preset)
        }
        showToast("Deleted: ${preset.name}")
    }

    /** Save the current synth state as a new user preset. */
    fun savePreset(
        name: String,
        category: String = _uiState.value.savePresetCategory,
    ) {
        if (name.isBlank()) return
        val trimmed = name.trim()
        val state = _uiState.value.synthState
        val jsonStr = presetJson.encodeToString(SynthState.serializer(), state)
        viewModelScope.launch {
            presetDao.insertPreset(
                PresetEntity(
                    name = trimmed,
                    category = category,
                    description = "User preset",
                    isFactory = false,
                    parametersJson = jsonStr,
                ),
            )
        }
        val current = _uiState.value
        if (current.selectedPadIndex >= 0) {
            val padIdx = current.selectedPadIndex
            padPresetNames[padIdx] = trimmed
            val existing = PadSessionStore.snapshot().getOrNull(padIdx) ?: com.jujidaw.project.PadSettings()
            PadSessionStore.setPad(padIdx, existing.copy(synthPresetName = trimmed))
        } else {
            trackPresetNames[current.selectedTrack] = trimmed
        }
        _uiState.value =
            current.copy(
                activePresetName = trimmed,
                showSaveDialog = false,
                savePresetName = "",
            )
        showToast("Saved: $trimmed")
    }

    /** Toggle the MIDI learn workflow. */
    fun toggleMidiLearn() {
        val current = _uiState.value.midiLearnState
        val nextMode =
            when (current.mode) {
                MidiLearnMode.IDLE -> MidiLearnMode.LEARN_ACTIVE
                else -> MidiLearnMode.IDLE
            }
        _uiState.value =
            _uiState.value.copy(
                midiLearnState = MidiLearnState(mode = nextMode, selectedParamId = null),
            )
    }

    /** Mark a parameter as selected and await a MIDI CC message. */
    fun selectParamForLearn(paramId: Int) {
        _uiState.value =
            _uiState.value.copy(
                midiLearnState =
                    MidiLearnState(
                        mode = MidiLearnMode.CONTROL_SELECTED,
                        selectedParamId = paramId,
                    ),
            )
    }

    /** Clear MIDI learn state. */
    fun clearMidiLearn() {
        _uiState.value =
            _uiState.value.copy(
                midiLearnState = MidiLearnState(mode = MidiLearnMode.IDLE, selectedParamId = null),
            )
    }

    /** Apply an incoming value captured by `MidiRouter` learn mode on the main thread without duplicating persistence. */
    fun onMidiLearnCaptured(
        ccNumber: Int,
        paramId: Int,
        value: Float,
    ) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val currentState = _uiState.value
            val learnState = currentState.midiLearnState
            if (learnState.mode != MidiLearnMode.CONTROL_SELECTED || learnState.selectedParamId != paramId) {
                return@launch
            }
            val updated = currentState.synthState.withParamValue(paramId, value) ?: return@launch
            updateSynthState(updated)
            _uiState.value =
                _uiState.value.copy(
                    midiLearnState = MidiLearnState(mode = MidiLearnMode.LEARN_ACTIVE, selectedParamId = null),
                    toastMessage = "${com.jujidaw.data.formatMidiInputBadge(ccNumber)} mapped",
                )
        }
    }

    /** Persist a MIDI mapping and apply the incoming value. */
    fun confirmMidiLearn(
        ccNumber: Int,
        value: Float,
    ) {
        val paramId = _uiState.value.midiLearnState.selectedParamId ?: return
        viewModelScope.launch {
            midiMappingStore?.addMapping(
                com.jujidaw.data.MidiMapping(ccNumber = ccNumber, paramId = paramId),
            )
        }
        val updated = _uiState.value.synthState.withParamValue(paramId, value) ?: return
        updateSynthState(updated)
        _uiState.value =
            _uiState.value.copy(
                midiLearnState = MidiLearnState(mode = MidiLearnMode.LEARN_ACTIVE, selectedParamId = null),
            )
    }

    /** Update a single modulation route and sync it to the engine. */
    fun updateModulationRoute(
        index: Int,
        route: ModulationRoute,
    ) {
        val current = _uiState.value.synthState
        val newRoutes = current.modulationRoutes.toMutableList().apply { set(index, route) }
        val newState = current.copy(modulationRoutes = newRoutes)
        _uiState.value = _uiState.value.copy(synthState = newState)
        val padIdx = _uiState.value.selectedPadIndex
        if (padIdx >= 0) {
            PadSynthSessionStore.setPadState(padIdx, newState)
            SynthEngine.applyPadSynthState(padIdx, newState.toParamsArray())
        } else {
            val track = _uiState.value.selectedTrack
            trackStates[track] = newState
            TrackSynthSessionStore.setState(track, newState)
            SynthEngine.setModulationRoute(index, route.source, route.destination, route.amount, route.active)
        }
    }

    // -- UI visibility helpers --

    fun showPresetBrowser(show: Boolean) {
        _uiState.value = _uiState.value.copy(showPresetBrowser = show)
    }

    fun showSaveDialog(show: Boolean) {
        _uiState.value = _uiState.value.copy(showSaveDialog = show)
    }

    fun setSavePresetName(name: String) {
        _uiState.value = _uiState.value.copy(savePresetName = name)
    }

    fun setSavePresetCategory(category: String) {
        _uiState.value = _uiState.value.copy(savePresetCategory = category)
    }

    fun setPresetCategory(category: String) {
        _uiState.value = _uiState.value.copy(presetCategory = category)
    }

    fun clearToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun previewNoteOn(
        note: Int,
        velocity: Int = 100,
        channelOverride: Int? = null,
    ) {
        val clampedNote = note.coerceIn(0, 127)
        val clampedVel = velocity.coerceIn(1, 127)
        val dest = currentPreviewDestination(channelOverride)
        val prev = activePreviewEntries[clampedNote]
        if (prev != null && prev.first != dest) {
            dispatchPreviewNoteOff(prev.first, clampedNote)
            activePreviewEntries.remove(clampedNote)
        }
        val nextCount = if (prev != null && prev.first == dest) prev.second + 1 else 1
        activePreviewEntries[clampedNote] = dest to nextCount
        when (dest) {
            is ResolvedPreviewDestination.PadSynth ->
                if (PadFeluccaSessionStore.hasFelucca(dest.padIndex)) {
                    PadFeluccaSessionStore.noteOn(dest.padIndex, clampedNote, clampedVel)
                } else {
                    SynthEngine.synthNoteOn(dest.padIndex, clampedNote, clampedVel / 127f)
                }
            is ResolvedPreviewDestination.FeluccaTrack ->
                FeluccaTrackSessionStore.noteOn(dest.trackIndex, clampedNote, clampedVel)
            is ResolvedPreviewDestination.ModuleTrack ->
                TrackInstrumentRegistry.noteOnForSource(
                    dest.trackIndex,
                    TrackSoundSource.FirmwareModule(dest.moduleId, dest.channel),
                    clampedNote,
                    clampedVel,
                )
            is ResolvedPreviewDestination.SubtractiveTrack ->
                if (dest.trackIndex == 0) {
                    SynthEngine.noteOn(clampedNote, clampedVel)
                } else {
                    SynthEngine.scheduleNoteOn(dest.trackIndex, clampedNote, clampedVel / 127f)
                }
        }
    }

    fun previewNoteOff(
        note: Int,
        channelOverride: Int? = null,
    ) {
        val clampedNote = note.coerceIn(0, 127)
        val entry = activePreviewEntries[clampedNote]
        if (entry == null) {
            dispatchPreviewNoteOff(currentPreviewDestination(channelOverride), clampedNote)
            return
        }
        if (entry.second > 1) {
            activePreviewEntries[clampedNote] = entry.first to (entry.second - 1)
            return
        }
        activePreviewEntries.remove(clampedNote)
        dispatchPreviewNoteOff(entry.first, clampedNote)
    }

    fun releaseAllPreviewNotes() {
        if (activePreviewEntries.isEmpty()) return
        val toRelease = activePreviewEntries.entries.toList()
        activePreviewEntries.clear()
        toRelease.forEach { (note, entry) ->
            dispatchPreviewNoteOff(entry.first, note)
        }
    }

    private fun currentPreviewDestination(channelOverride: Int? = null): ResolvedPreviewDestination {
        val state = _uiState.value
        val padIdx = state.selectedPadIndex
        return when {
            padIdx >= 0 -> ResolvedPreviewDestination.PadSynth(padIdx)
            else -> when (val source = TrackInstrumentRegistry.sourceForTrack(state.selectedTrack)) {
                is TrackSoundSource.Felucca -> ResolvedPreviewDestination.FeluccaTrack(state.selectedTrack)
                is TrackSoundSource.FirmwareModule -> {
                    val effectiveChannel =
                        channelOverride?.takeIf { it in 0 until TrackInstrumentRegistry.MIDI_CHANNEL_COUNT }
                            ?: source.channel
                    ResolvedPreviewDestination.ModuleTrack(state.selectedTrack, source.moduleId, effectiveChannel)
                }
                is TrackSoundSource.Subtractive -> ResolvedPreviewDestination.SubtractiveTrack(state.selectedTrack)
            }
        }
    }

    private fun dispatchPreviewNoteOff(
        dest: ResolvedPreviewDestination,
        note: Int,
    ) {
        when (dest) {
            is ResolvedPreviewDestination.PadSynth ->
                if (PadFeluccaSessionStore.hasFelucca(dest.padIndex)) {
                    PadFeluccaSessionStore.noteOff(dest.padIndex, note)
                } else {
                    SynthEngine.synthNoteOff(dest.padIndex, note)
                }
            is ResolvedPreviewDestination.FeluccaTrack -> FeluccaTrackSessionStore.noteOff(dest.trackIndex, note)
            is ResolvedPreviewDestination.ModuleTrack ->
                TrackInstrumentRegistry.noteOffForSource(
                    dest.trackIndex,
                    TrackSoundSource.FirmwareModule(dest.moduleId, dest.channel),
                    note,
                )
            is ResolvedPreviewDestination.SubtractiveTrack ->
                if (dest.trackIndex == 0) {
                    SynthEngine.noteOff(note)
                } else {
                    SynthEngine.scheduleNoteOff(dest.trackIndex, note)
                }
        }
    }

    override fun onCleared() {
        releaseAllPreviewNotes()
        super.onCleared()
    }

    private fun showToast(message: String) {
        _uiState.value = _uiState.value.copy(toastMessage = message)
    }

    companion object {
        /** Apply a complete [SynthState] to the native engine. */
        fun applySynthStateToEngine(
            state: SynthState,
            resetEffects: Boolean = true,
        ) {
            if (resetEffects) {
                SynthEngine.resetEffects()
            }
            SynthEngine.applySynthState(state.toParamsArray())
            state.modulationRoutes.forEachIndexed { idx, route ->
                SynthEngine.setModulationRoute(idx, route.source, route.destination, route.amount, route.active)
            }
        }
    }
}
