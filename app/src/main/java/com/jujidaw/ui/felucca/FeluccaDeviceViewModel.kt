package com.jujidaw.ui.felucca

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaEngineDescriptor
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamDescriptor
import com.jujidaw.audio.felucca.normalizeParamValue
import com.jujidaw.project.FeluccaTrackManager
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.FeluccaTrackState
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Abstraction over [FeluccaTrackSessionStore] / [FeluccaTrackManager] so [FeluccaDeviceViewModel]
 * can be driven by the process store in production or an isolated manager in tests.
 */
interface FeluccaDeviceStore {
    val trackStates: StateFlow<Map<Int, FeluccaTrackState>>

    val maxSlotIndex: Int get() = 15

    val supportsMidiLearn: Boolean get() = true

    fun descriptors(): List<FeluccaEngineDescriptor>

    fun stateForTrack(trackIndex: Int): FeluccaTrackState?

    fun selectEngine(trackIndex: Int, engine: FeluccaEngine, presetIndex: Int = 0): Boolean

    fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean

    fun setParam(trackIndex: Int, param: FeluccaParam, normalized: Float): Boolean

    object Session : FeluccaDeviceStore {
        override val trackStates: StateFlow<Map<Int, FeluccaTrackState>>
            get() = FeluccaTrackSessionStore.trackStates

        override fun descriptors(): List<FeluccaEngineDescriptor> = FeluccaTrackSessionStore.descriptors()

        override fun stateForTrack(trackIndex: Int): FeluccaTrackState? =
            FeluccaTrackSessionStore.stateForTrack(trackIndex)

        override fun selectEngine(trackIndex: Int, engine: FeluccaEngine, presetIndex: Int): Boolean =
            FeluccaTrackSessionStore.selectEngine(trackIndex, engine, presetIndex)

        override fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean =
            FeluccaTrackSessionStore.loadPreset(trackIndex, presetIndex)

        override fun setParam(trackIndex: Int, param: FeluccaParam, normalized: Float): Boolean =
            FeluccaTrackSessionStore.setParam(trackIndex, param, normalized, fromUser = true)
    }

    object Pads : FeluccaDeviceStore {
        override val trackStates: StateFlow<Map<Int, FeluccaTrackState>>
            get() = PadFeluccaSessionStore.padStates

        override val maxSlotIndex: Int = 31

        override val supportsMidiLearn: Boolean = false

        override fun descriptors(): List<FeluccaEngineDescriptor> = PadFeluccaSessionStore.descriptors()

        override fun stateForTrack(trackIndex: Int): FeluccaTrackState? =
            PadFeluccaSessionStore.stateForPad(trackIndex)

        override fun selectEngine(trackIndex: Int, engine: FeluccaEngine, presetIndex: Int): Boolean {
            val currentVolume = PadSessionStore.snapshot().getOrNull(trackIndex)?.params?.volume ?: 1f
            val ok = PadFeluccaSessionStore.selectPreset(trackIndex, engine, presetIndex, outputGain = currentVolume)
            if (ok) syncPadPresetLabel(trackIndex)
            return ok
        }

        override fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean {
            val ok = PadFeluccaSessionStore.loadPreset(trackIndex, presetIndex)
            if (ok) syncPadPresetLabel(trackIndex)
            return ok
        }

        private fun syncPadPresetLabel(padIndex: Int) {
            val feluccaState = PadFeluccaSessionStore.stateForPad(padIndex) ?: return
            val existing = PadSessionStore.snapshot().getOrNull(padIndex) ?: PadSettings()
            val label = "${feluccaState.engine.displayName}: ${feluccaState.presetName.ifBlank { "INIT" }}"
            if (existing.synthPresetName != label) {
                PadSessionStore.setPad(padIndex, existing.copy(synthPresetName = label))
            }
        }

        override fun setParam(trackIndex: Int, param: FeluccaParam, normalized: Float): Boolean =
            PadFeluccaSessionStore.setParam(trackIndex, param, normalized)
    }

    class FromManager(private val manager: FeluccaTrackManager) : FeluccaDeviceStore {
        override val trackStates: StateFlow<Map<Int, FeluccaTrackState>>
            get() = manager.trackStates

        override fun descriptors(): List<FeluccaEngineDescriptor> = manager.descriptors()

        override fun stateForTrack(trackIndex: Int): FeluccaTrackState? = manager.stateForTrack(trackIndex)

        override fun selectEngine(trackIndex: Int, engine: FeluccaEngine, presetIndex: Int): Boolean =
            manager.selectEngine(trackIndex, engine, presetIndex)

        override fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean =
            manager.loadPreset(trackIndex, presetIndex)

        override fun setParam(trackIndex: Int, param: FeluccaParam, normalized: Float): Boolean =
            manager.setParam(trackIndex, param, normalized)
    }
}

@Immutable
data class FeluccaDeviceUiState(
    val trackIndex: Int = 0,
    val descriptors: List<FeluccaEngineDescriptor> = emptyList(),
    val activeEngine: FeluccaEngine = FeluccaEngine.ANALOG,
    val presetIndex: Int = 0,
    val presetName: String = "",
    val paramValues: Map<FeluccaParam, Float> = emptyMap(),
    val activePageIndex: Int = 0,
    val midiLearnMode: Boolean = false,
    val selectedLearnParam: FeluccaParam? = null,
    val learnCaptureCount: Int = 0,
    val toastMessage: String? = null,
) {
    val activeDescriptor: FeluccaEngineDescriptor?
        get() = descriptors.firstOrNull { it.engine == activeEngine } ?: descriptors.firstOrNull()

    fun descriptorFor(param: FeluccaParam): FeluccaParamDescriptor? =
        activeDescriptor?.params?.firstOrNull { it.param == param }

    fun paramValue(param: FeluccaParam): Float {
        paramValues[param]?.let { return it }
        val desc = descriptorFor(param) ?: return 0f
        val presetRaw = feluccaPresetRawValue(activeEngine, presetIndex, param)
        return normalizeParamValue(presetRaw ?: desc.defaultValue, desc.min, desc.max)
    }
}

/**
 * State holder for [FeluccaDeviceView], observing [FeluccaTrackSessionStore] for the active track
 * and dispatching engine selection, preset stepping, parameter edits, and MIDI learn bindings.
 */
class FeluccaDeviceViewModel(
    private val store: FeluccaDeviceStore = FeluccaDeviceStore.Session,
    initialTrackIndex: Int = 0,
    coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val cachedDescriptors: List<FeluccaEngineDescriptor> = store.descriptors()
    private val paramDescMaps: Map<FeluccaEngine, Map<FeluccaParam, FeluccaParamDescriptor>> =
        cachedDescriptors.associate { desc ->
            desc.engine to desc.params.associateBy { it.param }
        }
    private val safeInitialTrack = initialTrackIndex.coerceIn(0, store.maxSlotIndex)
    private val _uiState = MutableStateFlow(buildUiState(safeInitialTrack, store.stateForTrack(safeInitialTrack)))
    val uiState: StateFlow<FeluccaDeviceUiState> = _uiState.asStateFlow()

    init {
        (coroutineScope ?: viewModelScope).launch {
            store.trackStates.collect { states ->
                _uiState.update { prev ->
                    applyTrackState(prev, prev.trackIndex, states[prev.trackIndex])
                }
            }
        }
    }

    fun setTrack(trackIndex: Int) {
        if (trackIndex !in 0..store.maxSlotIndex) return
        val trackState = store.stateForTrack(trackIndex)
        _uiState.update { prev ->
            val changed = prev.trackIndex != trackIndex
            val base =
                if (changed) {
                    prev.copy(
                        trackIndex = trackIndex,
                        activePageIndex = 0,
                        selectedLearnParam = null,
                    )
                } else {
                    prev.copy(trackIndex = trackIndex)
                }
            applyTrackState(base, trackIndex, trackState)
        }
    }

    fun selectEngine(engine: FeluccaEngine) {
        val track = _uiState.value.trackIndex
        val isSessionStore = store === FeluccaDeviceStore.Session || store === FeluccaDeviceStore.Pads
        val beforeDoc = if (isSessionStore) StudioSessionStore.snapshot() else null
        if (store.selectEngine(track, engine, presetIndex = 0)) {
            if (beforeDoc != null) {
                val kind = if (store === FeluccaDeviceStore.Pads) StudioEditKind.COMPOSITE else StudioEditKind.FELUCCA_TRACK
                StudioSessionStore.recordExternalEdit(
                    kind = kind,
                    label = "Felucca engine ${engine.displayName}",
                    before = beforeDoc,
                    after = StudioSessionStore.snapshot(),
                )
            }
            _uiState.update { prev ->
                applyTrackState(
                    prev.copy(activePageIndex = 0, selectedLearnParam = null),
                    track,
                    store.stateForTrack(track),
                )
            }
        }
    }

    fun stepPreset(delta: Int) {
        val current = _uiState.value
        val presets = current.activeDescriptor?.presets ?: return
        if (presets.isEmpty()) return
        val currentIdx = current.presetIndex.coerceIn(0, presets.lastIndex)
        val nextIdx = Math.floorMod(currentIdx + delta, presets.size)
        loadPreset(nextIdx)
    }

    fun loadPreset(presetIndex: Int) {
        val track = _uiState.value.trackIndex
        if (store.loadPreset(track, presetIndex)) {
            _uiState.update { prev ->
                applyTrackState(prev, track, store.stateForTrack(track))
            }
        }
    }

    fun setParam(param: FeluccaParam, normalized: Float) {
        if (!normalized.isFinite()) return
        val clamped = normalized.coerceIn(0f, 1f)
        val track = _uiState.value.trackIndex
        if (store === FeluccaDeviceStore.Session || store === FeluccaDeviceStore.Pads) {
            val kind = if (store === FeluccaDeviceStore.Pads) StudioEditKind.PAD_FELUCCA else StudioEditKind.FELUCCA_TRACK
            StudioSessionStore.beginGesture(
                key = feluccaGestureKey(track, param),
                kind = kind,
                label = "Felucca ${param.name}",
            )
        }
        if (store.setParam(track, param, clamped)) {
            _uiState.update { prev ->
                prev.copy(paramValues = prev.paramValues + (param to clamped))
            }
        }
    }

    fun commitParamGesture(param: FeluccaParam) {
        if (store === FeluccaDeviceStore.Session || store === FeluccaDeviceStore.Pads) {
            StudioSessionStore.commitGesture(feluccaGestureKey(_uiState.value.trackIndex, param))
        }
    }

    private fun feluccaGestureKey(
        trackIndex: Int,
        param: FeluccaParam,
    ): String {
        val scope = if (store === FeluccaDeviceStore.Pads) "pad" else "track"
        return "felucca:$scope:$trackIndex:${param.name}"
    }

    fun setParamRaw(param: FeluccaParam, rawValue: Int) {
        val desc = _uiState.value.descriptorFor(param) ?: return
        val normalized = normalizeParamValue(rawValue, desc.min, desc.max)
        setParam(param, normalized)
    }

    fun toggleMono() {
        val isMono = _uiState.value.paramValue(FeluccaParam.MONO) >= 0.5f
        setParam(FeluccaParam.MONO, if (isMono) 0f else 1f)
    }

    fun selectPage(pageIndex: Int) {
        _uiState.update { it.copy(activePageIndex = pageIndex.coerceIn(0, 1)) }
    }

    fun setMidiLearnMode(enabled: Boolean) {
        _uiState.update { prev ->
            prev.copy(
                midiLearnMode = enabled,
                selectedLearnParam = if (enabled) prev.selectedLearnParam else null,
            )
        }
    }

    fun toggleMidiLearn() {
        setMidiLearnMode(!_uiState.value.midiLearnMode)
    }

    fun selectParamForLearn(param: FeluccaParam) {
        _uiState.update { prev ->
            if (!prev.midiLearnMode) prev else prev.copy(selectedLearnParam = param)
        }
    }

    fun onMidiLearnCaptured(ccNumber: Int, param: FeluccaParam) {
        _uiState.update { prev ->
            val label = prev.descriptorFor(param)?.label ?: param.name
            val sourceLabel =
                when (ccNumber) {
                    com.jujidaw.data.PITCH_BEND_VIRTUAL_CC -> "PB"
                    com.jujidaw.data.CHANNEL_PRESSURE_VIRTUAL_CC -> "AT"
                    else -> "CC $ccNumber"
                }
            prev.copy(
                midiLearnMode = false,
                selectedLearnParam = null,
                learnCaptureCount = prev.learnCaptureCount + 1,
                toastMessage = "$sourceLabel mapped to $label",
            )
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun buildUiState(trackIndex: Int, trackState: FeluccaTrackState?): FeluccaDeviceUiState =
        applyTrackState(
            FeluccaDeviceUiState(trackIndex = trackIndex, descriptors = cachedDescriptors),
            trackIndex,
            trackState,
        )

    private fun applyTrackState(
        previous: FeluccaDeviceUiState,
        trackIndex: Int,
        trackState: FeluccaTrackState?,
    ): FeluccaDeviceUiState {
        val descriptors = previous.descriptors.ifEmpty { store.descriptors() }
        val engine = trackState?.engine ?: FeluccaEngine.ANALOG
        val descriptor = descriptors.firstOrNull { it.engine == engine } ?: descriptors.firstOrNull()
        val rawPresetIdx = trackState?.presetIndex ?: 0
        val presetIdx = rawPresetIdx.coerceAtLeast(0)
        val presetName =
            trackState?.presetName?.takeIf { it.isNotBlank() }
                ?: descriptor?.presets?.getOrNull(rawPresetIdx)?.name
                ?: "INIT"

        val descByParam =
            paramDescMaps[engine]
                ?: descriptor?.params?.associateBy { it.param }.orEmpty()
        val resolvedParams = LinkedHashMap<FeluccaParam, Float>(FeluccaParam.entries.size)
        val overrides = trackState?.params.orEmpty()
        for (param in FeluccaParam.entries) {
            val override = overrides[param.nativeId]
            if (override != null && override.isFinite()) {
                resolvedParams[param] = override.coerceIn(0f, 1f)
            } else {
                val desc = descByParam[param]
                resolvedParams[param] =
                    if (desc != null) {
                        val baseRaw =
                            if (rawPresetIdx >= 0) {
                                feluccaPresetRawValue(engine, rawPresetIdx, param) ?: desc.defaultValue
                            } else {
                                desc.defaultValue
                            }
                        normalizeParamValue(baseRaw, desc.min, desc.max)
                    } else {
                        0f
                    }
            }
        }

        val engineChanged = previous.activeEngine != engine
        return previous.copy(
            trackIndex = trackIndex,
            descriptors = descriptors,
            activeEngine = engine,
            presetIndex = presetIdx,
            presetName = presetName,
            paramValues = resolvedParams,
            activePageIndex = if (engineChanged) 0 else previous.activePageIndex,
            selectedLearnParam = if (engineChanged) null else previous.selectedLearnParam,
        )
    }

    companion object {
        fun factory(
            initialTrackIndex: Int,
            store: FeluccaDeviceStore = FeluccaDeviceStore.Session,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    FeluccaDeviceViewModel(store = store, initialTrackIndex = initialTrackIndex) as T
            }
    }
}
