package com.jujidaw.ui.pads

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.TimeStretchListener
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.project.PadParamValues
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadPerformanceEventBus
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.PadSynthSessionStore
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.ProjectRepository
import com.jujidaw.project.ProjectSessionEpoch
import com.jujidaw.JujiDawApp
import kotlinx.serialization.json.Json
import com.jujidaw.model.defaultTrackSynthState
import com.jujidaw.model.toParamsArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt

private const val NUM_PADS = 32
private val padPresetJson = Json { ignoreUnknownKeys = true }

internal data class ReconciledPadsResult(
    val changed: Boolean,
    val padLoaded: List<Boolean>,
    val padNames: List<String>,
    val synthPresetNames: List<String>,
    val padParams: List<PadParams>,
)

internal fun fromPadParamValues(v: PadParamValues): PadParams =
    PadParams(
        pitch = v.pitch,
        pan = v.pan,
        volume = v.volume,
        attack = v.attack,
        release = v.release,
        filterCutoff = v.filterCutoff,
        filterResonance = v.filterResonance,
        reverse = v.reverse,
        loop = v.loop,
        oneShot = v.oneShot,
        useFilter = v.useFilter,
        synthMode = v.synthMode,
        synthRootNote = v.synthRootNote,
        sliceStart = v.sliceStart,
        sliceEnd = v.sliceEnd,
        chokeGroup = v.chokeGroup,
    )

/**
 * Pure reconciliation helper shared between [PadsViewModel] and unit tests.
 * Resets `padLoaded[i]` back to `false` whenever both `samplePath` and `name` are empty.
 */
internal fun computeReconciledPadsState(
    currentLoaded: List<Boolean>,
    currentNames: List<String>,
    currentPresets: List<String>,
    currentParams: List<PadParams>,
    incomingStore: List<PadSettings>,
    loadNativeSample: (path: String, globalIndex: Int) -> Unit = { _, _ -> },
): ReconciledPadsResult {
    var changed = false
    val loaded = currentLoaded.toMutableList()
    val names = currentNames.toMutableList()
    val presetNames = currentPresets.toMutableList()
    val params = currentParams.toMutableList()
    for (i in 0 until NUM_PADS) {
        val s = incomingStore.getOrNull(i) ?: PadSettings()
        if (s.samplePath.isNotEmpty()) {
            if (!loaded[i]) {
                loadNativeSample(s.samplePath, i)
                loaded[i] = true
                names[i] = s.name.ifEmpty { "Pad ${i + 1}" }
                changed = true
            } else if (names[i] != s.name && s.name.isNotEmpty()) {
                names[i] = s.name
                changed = true
            }
        } else if (s.name.isEmpty()) {
            if (loaded[i]) {
                loaded[i] = false
                changed = true
            }
            val defaultName = "Pad ${i + 1}"
            if (names[i] != defaultName) {
                names[i] = defaultName
                changed = true
            }
        } else if (!loaded[i] || names[i] != s.name) {
            // In-memory slice without persisted samplePath keeps loaded flag & name.
            loaded[i] = true
            names[i] = s.name
            changed = true
        }
        if (presetNames[i] != s.synthPresetName) {
            presetNames[i] = s.synthPresetName
            changed = true
        }
        val newParams = fromPadParamValues(s.params)
        if (params[i] != newParams) {
            params[i] = newParams
            changed = true
        }
    }
    return ReconciledPadsResult(changed, loaded, names, presetNames, params)
}

/**
 * Pad parameter IDs (must match JniBridge.cpp nativeSetPadParam switch).
 */
object PadParamIds {
    const val PITCH = 0
    const val PAN = 1
    const val VOLUME = 2
    const val ATTACK = 3
    const val RELEASE = 4
    const val FILTER_CUTOFF = 5
    const val FILTER_RESONANCE = 6
    const val REVERSE = 7
    const val LOOP = 8
    const val ONE_SHOT = 9
    const val USE_FILTER = 10
    const val SYNTH_MODE = 11
    const val SYNTH_ROOT_NOTE = 12

    // TODO: Engine does not yet support slice start/end or choke group.
    // Add these constants (and corresponding JNI/C++ fields) when available.
    // const val SLICE_START = 13
    // const val SLICE_END = 14
    // const val CHOKE_GROUP = 15
}

/**
 * Cached per-pad parameters kept in the ViewModel because the engine has no getters.
 */
data class PadParams(
    val pitch: Float = 0f, // semitones
    val pan: Float = 0f, // -1..1
    val volume: Float = 1f, // 0..1
    val attack: Float = 0f, // 0..1
    val release: Float = 0f, // 0..1
    val filterCutoff: Float = 1f, // 0..1
    val filterResonance: Float = 0f, // 0..1
    val reverse: Boolean = false,
    val loop: Boolean = false,
    val oneShot: Boolean = true,
    val useFilter: Boolean = false,
    val synthMode: Boolean = false,
    val synthRootNote: Int = 60, // C4
    val sliceStart: Float = 0f, // TODO: engine support
    val sliceEnd: Float = 1f, // TODO: engine support
    val chokeGroup: Int = 0, // TODO: engine support
)

data class PadsUiState(
    val currentBank: Int = 0, // 0 = Bank A, 1 = Bank B
    val selectedPad: Int = 0, // 0..15 within current bank
    val activePads: Set<Int> = emptySet(), // 0..15 within current bank (visually held)
    val padLoaded: List<Boolean> = List(32) { false },
    val padNames: List<String> = List(32) { "Pad ${it + 1}" },
    val synthPresetNames: List<String> = List(32) { "" },
    val showEditSheet: Boolean = false,
    val showTimeStretchDialog: Boolean = false,
    val timeStretchBpm: String = "120",
    val timeStretchOriginalBpm: String = "120",
    val isTimeStretching: Boolean = false,
    val fullVelocity: Boolean = false,
    val toastMessage: String? = null,
    val padParams: List<PadParams> = List(32) { PadParams() },
)

class PadsViewModel :
    ViewModel(),
    TimeStretchListener {
    private val _uiState = MutableStateFlow(PadsUiState())
    val uiState: StateFlow<PadsUiState> = _uiState

    private val _presets = MutableStateFlow<List<com.jujidaw.data.PresetEntity>>(emptyList())
    val presets: StateFlow<List<com.jujidaw.data.PresetEntity>> = _presets

    init {
        SynthEngine.setTimeStretchListener(this)
        viewModelScope.launch {
            JujiDawApp.instance.database.presetDao().getAllPresets().collect { _presets.value = it }
        }
        // Reconcile with any pad state restored by ProjectAutosave.autoLoad.
        // autoLoad loads samples into the engine and publishes paths/params to
        // PadSessionStore; this collector syncs UI and loads samples for pads
        // the store knows about that are not yet active here (handles both
        // orders: VM created before or after autoLoad runs).
        viewModelScope.launch {
            PadSessionStore.state.collect { pads ->
                reconcilePadStore(pads)
            }
        }
        viewModelScope.launch {
            PadFeluccaSessionStore.padStates.collect { padFeluccaStates ->
                padFeluccaStates.forEach { (globalIndex, feluccaState) ->
                    val label =
                        "${feluccaState.engine.displayName}: ${feluccaState.presetName.ifBlank { "INIT" }}"
                    val current = _uiState.value.synthPresetNames.getOrNull(globalIndex)
                    if (current != label) {
                        _uiState.update { state ->
                            val names = state.synthPresetNames.toMutableList()
                            names[globalIndex] = label
                            state.copy(synthPresetNames = names)
                        }
                        val existing = PadSessionStore.snapshot().getOrNull(globalIndex) ?: PadSettings()
                        if (existing.synthPresetName != label) {
                            PadSessionStore.setPad(globalIndex, existing.copy(synthPresetName = label))
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            ProjectSessionEpoch.epoch.drop(1).collect {
                val fresh = PadsUiState()
                val storeSnapshot = PadSessionStore.snapshot()
                // ProjectAutosave.applyProjectToEngine already decoded and loaded WAVs on Dispatchers.IO.
                val result =
                    computeReconciledPadsState(
                        currentLoaded = fresh.padLoaded,
                        currentNames = fresh.padNames,
                        currentPresets = fresh.synthPresetNames,
                        currentParams = fresh.padParams,
                        incomingStore = storeSnapshot,
                        loadNativeSample = { _, _ -> true },
                    )
                _uiState.value =
                    if (result.changed) {
                        fresh.copy(
                            padLoaded = result.padLoaded,
                            padNames = result.padNames,
                            synthPresetNames = result.synthPresetNames,
                            padParams = result.padParams,
                        )
                    } else {
                        fresh
                    }
            }
        }
    }

    private fun reconcilePadStore(pads: List<PadSettings>) {
        val cur = _uiState.value
        val result =
            computeReconciledPadsState(
                currentLoaded = cur.padLoaded,
                currentNames = cur.padNames,
                currentPresets = cur.synthPresetNames,
                currentParams = cur.padParams,
                incomingStore = pads,
                loadNativeSample = { path, idx -> SynthEngine.loadSampleToPad(path, idx) },
            )
        if (result.changed) {
            _uiState.update {
                it.copy(
                    padLoaded = result.padLoaded,
                    padNames = result.padNames,
                    synthPresetNames = result.synthPresetNames,
                    padParams = result.padParams,
                )
            }
        }
    }

    /** Publish the current UI pad state (path + params) for one pad to the store. */
    private fun publishPad(globalIndex: Int) {
        val cur = _uiState.value
        val existing = PadSessionStore.snapshot().getOrNull(globalIndex) ?: PadSettings()
        val params = cur.padParams.getOrNull(globalIndex) ?: PadParams()
        val name = cur.padNames.getOrNull(globalIndex) ?: "Pad ${globalIndex + 1}"
        PadSessionStore.setPad(
            globalIndex,
            PadSettings(existing.samplePath, name, toValues(params), existing.synthPresetName),
        )
    }

    private fun toValues(p: PadParams): PadParamValues =
        PadParamValues(
            pitch = p.pitch,
            pan = p.pan,
            volume = p.volume,
            attack = p.attack,
            release = p.release,
            filterCutoff = p.filterCutoff,
            filterResonance = p.filterResonance,
            reverse = p.reverse,
            loop = p.loop,
            oneShot = p.oneShot,
            useFilter = p.useFilter,
            synthMode = p.synthMode,
            synthRootNote = p.synthRootNote,
            sliceStart = p.sliceStart,
            sliceEnd = p.sliceEnd,
            chokeGroup = p.chokeGroup,
        )

    private fun fromValues(v: PadParamValues): PadParams = fromPadParamValues(v)

    override fun onCleared() {
        SynthEngine.setTimeStretchListener(null)
        super.onCleared()
    }

    override fun onTimeStretchComplete(
        padIndex: Int,
        success: Boolean,
    ) {
        _uiState.update { it.copy(isTimeStretching = false) }
        if (success) {
            showToast("Time-stretch complete")
        } else {
            showToast("Time-stretch failed")
        }
    }

    /** Switch sampler bank (0=A, 1=B) and sync to engine. */
    fun setBank(bank: Int) {
        val b = bank.coerceIn(0, 1)
        SynthEngine.setSamplerBank(b)
        _uiState.update {
            val selected = it.selectedPad.coerceIn(0, 15)
            val globalIndex = b * 16 + selected
            if (it.padParams.getOrNull(globalIndex)?.synthMode == true) {
                ActiveTrackStore.onSynthPadSelected()
            }
            PadSelectionStore.select(globalIndex)
            // A held pointer from the previous bank must not leave stale
            // highlights in the newly visible grid.
            it.copy(currentBank = b, selectedPad = selected, activePads = emptySet())
        }
    }

    /** Select a pad (0..15) within the current bank. */
    fun selectPad(padIndex: Int) {
        val localIndex = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + localIndex
        if (_uiState.value.padParams.getOrNull(globalIndex)?.synthMode == true) {
            ActiveTrackStore.onSynthPadSelected()
        }
        PadSelectionStore.select(globalIndex)
        _uiState.update { it.copy(selectedPad = localIndex) }
    }

    /** Trigger a pad with the given velocity (1..127). */
    fun triggerPad(
        padIndex: Int,
        velocity: Int,
    ) {
        val localIndex = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + localIndex
        val clampedVelocity = velocity.coerceIn(1, 127)
        SynthEngine.triggerPad(globalIndex, clampedVelocity)
        PadPerformanceEventBus.emitNoteOn(
            padIndex = globalIndex,
            velocity = clampedVelocity,
            sampleTime = SynthEngine.getPlayheadSample(),
        )
        _uiState.update { it.copy(activePads = it.activePads + localIndex) }
    }

    /** Release a pad. */
    fun releasePad(padIndex: Int) {
        val localIndex = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + localIndex
        SynthEngine.releasePad(globalIndex)
        PadPerformanceEventBus.emitNoteOff(
            padIndex = globalIndex,
            sampleTime = SynthEngine.getPlayheadSample(),
        )
        _uiState.update { it.copy(activePads = it.activePads - localIndex) }
    }

    /** Toggle the selected pad between sampler and synth mode from the main toolbar. */
    fun toggleSelectedSynthMode() {
        val state = _uiState.value
        val globalIndex = state.currentBank * 16 + state.selectedPad
        val current = state.padParams[globalIndex].synthMode
        val next = !current
        setPadParam(state.selectedPad, PadParamIds.SYNTH_MODE, if (next) 1f else 0f)
        val bankLabel = if (state.currentBank == 0) "A" else "B"
        val padLabel = "$bankLabel${state.selectedPad + 1}"
        showToast("Pad $padLabel: Synth Mode ${if (next) "ON" else "OFF"}")
    }

    fun toggleFullVelocity() {
        val next = !_uiState.value.fullVelocity
        _uiState.update { it.copy(fullVelocity = next) }
        showToast(if (next) "Full Velocity (127) ON" else "Touch Velocity ON")
    }

    /**
     * Pad touch down with Y-position for velocity (or fixed 127 when Full Velocity is enabled).
     * @param normalizedY 0.0 = top, 1.0 = bottom
     */
    fun onPadDown(
        padIndex: Int,
        normalizedY: Float,
    ) {
        val velocity =
            if (_uiState.value.fullVelocity) {
                127
            } else {
                padVelocityFromNormalizedY(normalizedY)
            }
        triggerPad(padIndex, velocity)
    }

    /** Import an audio file from a content URI into the selected pad. */
    fun importSample(
        context: Context,
        uri: Uri?,
    ) {
        if (uri == null) return
        viewModelScope.launch {
            try {
                val globalIndex = _uiState.value.currentBank * 16 + _uiState.value.selectedPad
                val projectName = JujiDawApp.instance.currentProjectName
                if (projectName == null) {
                    showToast("Save a project first")
                    return@launch
                }
                ProjectRepository(context.applicationContext)
                    .importPadSample(uri, projectName, globalIndex)
                    .onSuccess { relativePath ->
                    val dispName = relativePath.substringAfterLast('/').substringBeforeLast('.')
                    _uiState.update { state ->
                        val loaded = state.padLoaded.toMutableList().apply { set(globalIndex, true) }
                        val names =
                            state.padNames.toMutableList().apply {
                                set(globalIndex, dispName)
                            }
                        val params = state.padParams
                        state.copy(padLoaded = loaded, padNames = names, padParams = params)
                    }
                    val params0 = _uiState.value.padParams.getOrElse(globalIndex) { PadParams() }
                    val existing = PadSessionStore.snapshot().getOrNull(globalIndex) ?: PadSettings()
                    PadSessionStore.setPad(
                        globalIndex,
                        existing.copy(samplePath = relativePath, name = dispName, params = toValues(params0)),
                    )
                    showToast("Sample loaded")
                    }
                    .onFailure { e -> showToast("Import failed: ${e.message}") }
            } catch (e: Exception) {
                showToast("Import error: ${e.message}")
            }
        }
    }

    /**
     * Chop the selected pad's sample into [numSlices] equal slices (4, 8, or 16) across the current bank.
     * Clears any previous synthMode on overwritten pads and syncs names to [PadSessionStore].
     */
    fun chopSelectedPad(numSlices: Int = 16) {
        val safeSlices = numSlices.coerceIn(1, 16)
        val state = _uiState.value
        val globalIndex = state.currentBank * 16 + state.selectedPad
        if (!state.padLoaded[globalIndex]) {
            showToast("No sample on selected pad")
            return
        }
        val startPad = state.currentBank * 16
        if (SynthEngine.isLoaded) {
            SynthEngine.chopSample(globalIndex, startPad, safeSlices)
        }
        val loaded = state.padLoaded.toMutableList()
        val names = state.padNames.toMutableList()
        val presets = state.synthPresetNames.toMutableList()
        val clearedParams = state.padParams.toMutableList()
        for (i in 0 until safeSlices) {
            val dest = startPad + i
            if (dest < NUM_PADS) {
                loaded[dest] = true
                names[dest] = "Slice ${i + 1}"
                presets[dest] = ""
                clearedParams[dest] = clearedParams[dest].copy(synthMode = false)
            }
        }
        _uiState.update { s ->
            s.copy(
                padLoaded = loaded,
                padNames = names,
                synthPresetNames = presets,
                padParams = clearedParams,
            )
        }
        for (i in 0 until safeSlices) {
            val dest = startPad + i
            if (dest < NUM_PADS) {
                PadFeluccaSessionStore.clearPad(dest)
                if (SynthEngine.isLoaded) {
                    SynthEngine.setPadParam(dest, PadParamIds.SYNTH_MODE, 0f)
                    SynthEngine.setPadSynthEnabled(dest, false)
                }
                PadSelectionStore.notifySynthDisabled(dest)
                PadSessionStore.setPad(
                    dest,
                    PadSettings(
                        samplePath = "",
                        name = "Slice ${i + 1}",
                        params = toValues(clearedParams[dest]),
                        synthPresetName = "",
                    ),
                )
            }
        }
        showToast("Sample chopped into $safeSlices slices")
    }

    /** Clear a single pad in the active bank (sample + synth voice + params). */
    fun clearPad(padIndex: Int) {
        val localIndex = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + localIndex
        PadFeluccaSessionStore.clearPad(globalIndex)
        if (SynthEngine.isLoaded) {
            SynthEngine.releasePad(globalIndex)
            SynthEngine.clearPad(globalIndex)
            SynthEngine.setPadSynthEnabled(globalIndex, false)
            SynthEngine.setPadParam(globalIndex, PadParamIds.SYNTH_MODE, 0f)
        }
        PadSelectionStore.notifySynthDisabled(globalIndex)
        _uiState.update { s ->
            val loaded = s.padLoaded.toMutableList().apply { set(globalIndex, false) }
            val names = s.padNames.toMutableList().apply { set(globalIndex, "Pad ${globalIndex + 1}") }
            val presets = s.synthPresetNames.toMutableList().apply { set(globalIndex, "") }
            val params = s.padParams.toMutableList().apply { set(globalIndex, PadParams()) }
            s.copy(
                padLoaded = loaded,
                padNames = names,
                synthPresetNames = presets,
                padParams = params,
                activePads = s.activePads - localIndex,
            )
        }
        PadSessionStore.setPad(globalIndex, PadSettings())
        val bankLabel = if (_uiState.value.currentBank == 0) "A" else "B"
        showToast("Cleared Pad $bankLabel${localIndex + 1}")
    }

    /** Clear every pad in the active bank (16 pads). */
    fun clearBank() {
        val bank = _uiState.value.currentBank
        val startPad = bank * 16
        PadFeluccaSessionStore.clearBank(bank)
        for (i in 0 until 16) {
            val globalIndex = startPad + i
            if (SynthEngine.isLoaded) {
                SynthEngine.releasePad(globalIndex)
                SynthEngine.clearPad(globalIndex)
                SynthEngine.setPadSynthEnabled(globalIndex, false)
                SynthEngine.setPadParam(globalIndex, PadParamIds.SYNTH_MODE, 0f)
            }
            PadSelectionStore.notifySynthDisabled(globalIndex)
            PadSessionStore.setPad(globalIndex, PadSettings())
        }
        _uiState.update { s ->
            val loaded = s.padLoaded.toMutableList()
            val names = s.padNames.toMutableList()
            val presets = s.synthPresetNames.toMutableList()
            val params = s.padParams.toMutableList()
            for (i in 0 until 16) {
                val globalIndex = startPad + i
                loaded[globalIndex] = false
                names[globalIndex] = "Pad ${globalIndex + 1}"
                presets[globalIndex] = ""
                params[globalIndex] = PadParams()
            }
            s.copy(
                padLoaded = loaded,
                padNames = names,
                synthPresetNames = presets,
                padParams = params,
                activePads = emptySet(),
            )
        }
        showToast("Cleared Bank ${if (bank == 0) "A" else "B"}")
    }

    /** Show the time-stretch BPM dialog. */
    fun showTimeStretchDialog() {
        _uiState.update { it.copy(showTimeStretchDialog = true) }
    }

    fun dismissTimeStretchDialog() {
        _uiState.update { it.copy(showTimeStretchDialog = false) }
    }

    fun setTimeStretchBpm(bpm: String) {
        _uiState.update { it.copy(timeStretchBpm = bpm) }
    }

    fun setTimeStretchOriginalBpm(bpm: String) {
        _uiState.update { it.copy(timeStretchOriginalBpm = bpm) }
    }

    /** Apply time-stretch to the selected pad using the BPM ratio. */
    fun applyTimeStretch() {
        val state = _uiState.value
        val globalIndex = state.currentBank * 16 + state.selectedPad
        if (!state.padLoaded[globalIndex]) {
            showToast("No sample on selected pad")
            return
        }
        val bpm = state.timeStretchBpm.toFloatOrNull() ?: 120f
        val origBpm = state.timeStretchOriginalBpm.toFloatOrNull() ?: 120f
        if (origBpm <= 0f) {
            showToast("Invalid original BPM")
            return
        }
        val ratio = bpm / origBpm
        val tempoChangePercent = (ratio - 1f) * 100.0
        _uiState.update { it.copy(isTimeStretching = true, showTimeStretchDialog = false) }
        // Pitch preserved (0.0 semitones), rate follows tempo.
        SynthEngine.timeStretchPadAsync(globalIndex, tempoChangePercent, 0.0, 0.0)
    }

    /** Open the pad edit bottom sheet. */
    fun showEditSheet() {
        _uiState.update { it.copy(showEditSheet = true) }
    }

    fun dismissEditSheet() {
        _uiState.update { it.copy(showEditSheet = false) }
    }

    /** Set a pad parameter via JNI and mirror it into local state. */
    fun setPadParam(
        padIndex: Int,
        paramId: Int,
        value: Float,
    ) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        val gestureKey = "pad:$globalIndex:$paramId"
        val isDiscreteToggle =
            paramId == PadParamIds.REVERSE ||
                paramId == PadParamIds.LOOP ||
                paramId == PadParamIds.ONE_SHOT ||
                paramId == PadParamIds.USE_FILTER ||
                paramId == PadParamIds.SYNTH_MODE ||
                paramId == PadParamIds.SYNTH_ROOT_NOTE
        val beforeDoc = if (isDiscreteToggle) StudioSessionStore.snapshot() else null
        if (!isDiscreteToggle) {
            StudioSessionStore.beginGesture(
                key = gestureKey,
                kind = StudioEditKind.PAD_SETTINGS,
                label = "Pad ${globalIndex + 1} param",
            )
        }
        SynthEngine.setPadParam(globalIndex, paramId, value)
        _uiState.update { state ->
            val params = state.padParams.toMutableList()
            val old = params[globalIndex]
            params[globalIndex] =
                when (paramId) {
                    PadParamIds.PITCH -> old.copy(pitch = value)
                    PadParamIds.PAN -> old.copy(pan = value)
                    PadParamIds.VOLUME -> old.copy(volume = value)
                    PadParamIds.ATTACK -> old.copy(attack = value)
                    PadParamIds.RELEASE -> old.copy(release = value)
                    PadParamIds.FILTER_CUTOFF -> old.copy(filterCutoff = value)
                    PadParamIds.FILTER_RESONANCE -> old.copy(filterResonance = value)
                    PadParamIds.REVERSE -> old.copy(reverse = value > 0.5f)
                    PadParamIds.LOOP -> old.copy(loop = value > 0.5f)
                    PadParamIds.ONE_SHOT -> old.copy(oneShot = value > 0.5f)
                    PadParamIds.USE_FILTER -> old.copy(useFilter = value > 0.5f)
                    PadParamIds.SYNTH_MODE -> old.copy(synthMode = value > 0.5f)
                    PadParamIds.SYNTH_ROOT_NOTE -> old.copy(synthRootNote = value.toInt())
                    else -> old
                }
            state.copy(padParams = params)
        }

        if (paramId == PadParamIds.VOLUME) {
            PadFeluccaSessionStore.setOutputGain(globalIndex, value)
        }

        // Enable/disable per-pad synth engine on mode toggle.
        if (paramId == PadParamIds.SYNTH_MODE) {
            if (value > 0.5f) {
                if (!PadFeluccaSessionStore.hasFelucca(globalIndex)) {
                    val state = PadSynthSessionStore.snapshot()[globalIndex] ?: defaultTrackSynthState()
                    PadSynthSessionStore.setPadState(globalIndex, state)
                    SynthEngine.setPadSynthEnabled(globalIndex, true)
                    // Apply default synth params so the pad makes audible sound.
                    SynthEngine.applyPadSynthState(globalIndex, state.toParamsArray())
                }
            } else {
                val hadFelucca = PadFeluccaSessionStore.hasFelucca(globalIndex)
                PadFeluccaSessionStore.clearPad(globalIndex)
                SynthEngine.setPadSynthEnabled(globalIndex, false)
                if (hadFelucca) {
                    _uiState.update { state ->
                        val names = state.synthPresetNames.toMutableList()
                        names[globalIndex] = ""
                        state.copy(synthPresetNames = names)
                    }
                }
            }
        }
        publishPad(globalIndex)
        if (isDiscreteToggle && beforeDoc != null) {
            StudioSessionStore.recordExternalEdit(
                kind = StudioEditKind.COMPOSITE,
                label = "Pad ${globalIndex + 1} toggle",
                before = beforeDoc,
                after = StudioSessionStore.snapshot(),
            )
        }
        // Publish the synth-mode flag before notifying Keys, so a selected
        // synth pad is immediately recognised as a chromatic target.
        if (paramId == PadParamIds.SYNTH_MODE) {
            if (value > 0.5f) {
                ActiveTrackStore.onSynthPadSelected()
                PadSelectionStore.select(globalIndex)
            } else {
                PadSelectionStore.notifySynthDisabled(globalIndex)
            }
        }
    }

    fun onPadParamDragEnd(
        padIndex: Int,
        paramId: Int,
    ) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        StudioSessionStore.commitGesture("pad:$globalIndex:$paramId")
    }

    fun onSliceDragEnd(padIndex: Int) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        StudioSessionStore.commitGesture("pad:$globalIndex:slice")
    }

    /** Load and persist a specific [PresetEntity] snapshot for this synth pad. */
    fun loadPadPreset(
        padIndex: Int,
        preset: com.jujidaw.data.PresetEntity,
    ) {
        val safePad = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + safePad
        val synthState =
            runCatching {
                padPresetJson.decodeFromString(
                    com.jujidaw.model.SynthState.serializer(),
                    preset.parametersJson,
                )
            }.getOrElse {
                showToast("Could not load: ${preset.name}")
                return
            }
        PadFeluccaSessionStore.clearPad(globalIndex)
        PadSynthSessionStore.setPadState(globalIndex, synthState)
        val existing = PadSessionStore.snapshot().getOrNull(globalIndex) ?: PadSettings()
        PadSessionStore.setPad(globalIndex, existing.copy(synthPresetName = preset.name))
        _uiState.update { state ->
            val names = state.synthPresetNames.toMutableList()
            names[globalIndex] = preset.name
            state.copy(synthPresetNames = names)
        }
        setPadParam(safePad, PadParamIds.SYNTH_MODE, 1f)
        showToast("Loaded: ${preset.name}")
    }

    /** Load and persist a Felucca engine preset onto this synth pad. */
    fun loadPadFeluccaPreset(
        padIndex: Int,
        engine: FeluccaEngine,
        presetIndex: Int,
        presetName: String,
    ): Boolean {
        val safePad = padIndex.coerceIn(0, 15)
        val globalIndex = _uiState.value.currentBank * 16 + safePad
        val currentVol = _uiState.value.padParams.getOrElse(globalIndex) { PadParams() }.volume
        val ok = PadFeluccaSessionStore.selectPreset(globalIndex, engine, presetIndex, outputGain = currentVol)
        if (!ok) {
            showToast("All 8 Felucca slots in use")
            return false
        }
        SynthEngine.setPadSynthEnabled(globalIndex, false)
        val label = "${engine.displayName}: ${presetName.ifBlank { "INIT" }}"
        val existing = PadSessionStore.snapshot().getOrNull(globalIndex) ?: PadSettings()
        PadSessionStore.setPad(globalIndex, existing.copy(synthPresetName = label))
        _uiState.update { state ->
            val names = state.synthPresetNames.toMutableList()
            names[globalIndex] = label
            state.copy(synthPresetNames = names)
        }
        setPadParam(safePad, PadParamIds.SYNTH_MODE, 1f)
        showToast("Loaded: $label")
        return true
    }

    /** Load and persist the actual Room preset snapshot for this synth pad by name. */
    fun loadPadPreset(
        padIndex: Int,
        presetName: String,
    ) {
        viewModelScope.launch {
            val preset =
                JujiDawApp.instance.database.presetDao().getPresetByName(presetName)
                    ?: com.jujidaw.data.factoryPresets.find { it.name == presetName }
            if (preset == null) {
                showToast("Preset not found: $presetName")
                return@launch
            }
            loadPadPreset(padIndex, preset)
        }
    }

    /** Set slice start (0..1). TODO: wire to engine when setPadSlice is available. */
    fun setSliceStart(
        padIndex: Int,
        value: Float,
    ) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        _uiState.update { state ->
            val params = state.padParams.toMutableList()
            params[globalIndex] = params[globalIndex].copy(sliceStart = value.coerceIn(0f, 1f))
            state.copy(padParams = params)
        }
        publishPad(globalIndex)
    }

    /** Set slice end (0..1). TODO: wire to engine when setPadSlice is available. */
    fun setSliceEnd(
        padIndex: Int,
        value: Float,
    ) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        _uiState.update { state ->
            val params = state.padParams.toMutableList()
            val old = params[globalIndex]
            params[globalIndex] = old.copy(sliceEnd = value.coerceIn(old.sliceStart, 1f))
            state.copy(padParams = params)
        }
        publishPad(globalIndex)
    }

    /** Set choke group. TODO: wire to engine when choke group support is added. */
    fun setChokeGroup(
        padIndex: Int,
        group: Int,
    ) {
        val globalIndex = _uiState.value.currentBank * 16 + padIndex
        _uiState.update { state ->
            val params = state.padParams.toMutableList()
            params[globalIndex] = params[globalIndex].copy(chokeGroup = group.coerceAtLeast(0))
            state.copy(padParams = params)
        }
        publishPad(globalIndex)
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    companion object {
        /** Factory preset names available for pad synth loading. */
        val FACTORY_PRESETS: List<String> =
            listOf(
                "Saw Lead",
                "Bright Lead",
                "Square Lead",
                "Deep Sub",
                "Saw Bass",
                "Pulse Bass",
                "Soft Pad",
                "Warm Pad",
                "Dark Pad",
                "Resonant Pluck",
                "Acid Lead",
                "Analog Brass",
            )

        /**
         * Reads duration in milliseconds from a standard PCM WAV file header.
         * Returns null if the file is not a valid WAV or cannot be read.
         *
         * TODO: If the engine adds per-pad slice offsets (setPadSlice), this can be
         * used in Kotlin to precompute start/end frames and pass them via JNI.
         */
        fun readWavDurationMs(file: File): Long? {
            return try {
                file.inputStream().use { stream ->
                    val header = ByteArray(44)
                    if (stream.read(header) < 44) return null

                    // RIFF magic
                    if (header[0] != 'R'.code.toByte() || header[1] != 'I'.code.toByte()) return null
                    if (header[8] != 'W'.code.toByte() || header[9] != 'A'.code.toByte()) return null

                    val sampleRate = readLEInt(header, 24)
                    val numChannels = readLEShort(header, 22).toInt()
                    val bitsPerSample = readLEShort(header, 34).toInt()
                    val dataSize = readLEInt(header, 40)

                    if (sampleRate <= 0 || bitsPerSample <= 0 || numChannels <= 0) return null
                    val bytesPerFrame = numChannels * (bitsPerSample / 8)
                    val numFrames = dataSize / bytesPerFrame
                    (numFrames * 1000L) / sampleRate
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun readLEInt(
            buf: ByteArray,
            offset: Int,
        ): Int =
            (buf[offset].toInt() and 0xFF) or
                ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                ((buf[offset + 3].toInt() and 0xFF) shl 24)

        private fun readLEShort(
            buf: ByteArray,
            offset: Int,
        ): Short =
            (
                (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8)
            ).toShort()
    }
}

/**
 * Map vertical pad touch position (`0.0 = top`, `1.0 = bottom`) to MIDI velocity `1..127`
 * centered cleanly at `100` (`0.5f`) to align with Sequencer and Timeline pad hits.
 */
internal fun padVelocityFromNormalizedY(normalizedY: Float): Int {
    if (!normalizedY.isFinite()) return 100
    val clamped = normalizedY.coerceIn(0f, 1f)
    return ((1f - clamped).pow(0.3445f) * 127f).roundToInt().coerceIn(1, 127)
}
