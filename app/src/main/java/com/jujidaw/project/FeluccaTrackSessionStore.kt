package com.jujidaw.project

import com.jujidaw.audio.felucca.FeluccaController
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaEngineDescriptor
import com.jujidaw.audio.felucca.FeluccaNative
import com.jujidaw.audio.felucca.FeluccaNativeBridge
import com.jujidaw.audio.felucca.FeluccaParam
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Coordinates per-track [FeluccaController] native leases (up to 8 parts across 16 tracks)
 * and serializable [FeluccaTrackState] snapshots.
 *
 * Injectable [native] and [onApplyPresetFx] let JVM unit tests exercise full lease,
 * preset, and restore behavior deterministically without loading `libjujisynth.so`.
 */
class FeluccaTrackManager(
    private val native: FeluccaNative = FeluccaNativeBridge,
    private val onApplyPresetFx: (trackIndex: Int, fxSends: List<Int>) -> Unit = { _, _ -> },
    private val onClearPresetFx: (trackIndex: Int) -> Unit = { _ -> },
    private val onResetFxTracking: () -> Unit = {},
    private val onTrackInstrumentsChanged: (Map<Int, TrackInstrumentKind>) -> Unit = {},
    private val onStateChanged: ((Map<Int, TrackInstrumentKind>, Map<Int, FeluccaTrackState>) -> Unit)? = null,
) {
    private val lock = Any()
    private val controllers = mutableMapOf<Int, FeluccaController>()

    private val _trackInstruments = MutableStateFlow<Map<Int, TrackInstrumentKind>>(emptyMap())
    val trackInstruments: StateFlow<Map<Int, TrackInstrumentKind>> = _trackInstruments.asStateFlow()

    private val _trackStates = MutableStateFlow<Map<Int, FeluccaTrackState>>(emptyMap())
    val trackStates: StateFlow<Map<Int, FeluccaTrackState>> = _trackStates.asStateFlow()

    fun descriptors(): List<FeluccaEngineDescriptor> = FeluccaController.loadDescriptors(native)

    fun instrumentForTrack(trackIndex: Int): TrackInstrumentKind =
        _trackInstruments.value[trackIndex] ?: TrackInstrumentKind.SUBTRACTIVE

    fun stateForTrack(trackIndex: Int): FeluccaTrackState? = _trackStates.value[trackIndex]

    fun setTrackInstrument(trackIndex: Int, kind: TrackInstrumentKind): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        var shouldClearFx = false
        var instrumentsSnapshot: Map<Int, TrackInstrumentKind> = emptyMap()
        val result = synchronized(lock) {
            val ok =
                when (kind) {
                    TrackInstrumentKind.SUBTRACTIVE -> {
                        val wasFelucca = controllers.remove(trackIndex)?.let {
                            it.close()
                            true
                        } == true || _trackInstruments.value[trackIndex] == TrackInstrumentKind.FELUCCA
                        _trackInstruments.update { it - trackIndex }
                        shouldClearFx = wasFelucca
                        true
                    }
                    TrackInstrumentKind.FELUCCA -> {
                        if (controllers.containsKey(trackIndex)) {
                            _trackInstruments.update { it + (trackIndex to TrackInstrumentKind.FELUCCA) }
                            true
                        } else {
                            val controller = FeluccaController.acquire(trackIndex, native)
                            if (controller == null) {
                                false
                            } else {
                                controllers[trackIndex] = controller
                                val existing = _trackStates.value[trackIndex]
                                val state = existing ?: defaultStateForEngine(FeluccaEngine.ANALOG)
                                applyStateToController(controller, state)
                                _trackInstruments.update { it + (trackIndex to TrackInstrumentKind.FELUCCA) }
                                _trackStates.update { it + (trackIndex to state) }
                                true
                            }
                        }
                    }
                }
            instrumentsSnapshot = _trackInstruments.value
            ok
        }
        if (shouldClearFx) {
            onClearPresetFx(trackIndex)
        }
        onTrackInstrumentsChanged(instrumentsSnapshot)
        onStateChanged?.invoke(instrumentsSnapshot, _trackStates.value)
        return result
    }

    fun selectEngine(
        trackIndex: Int,
        engine: FeluccaEngine,
        presetIndex: Int = 0,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT) return false
        var fxToApply: List<Int>? = null
        val ok = synchronized(lock) {
            val controller = controllers[trackIndex] ?: return@synchronized false
            if (!controller.selectEngine(engine)) return@synchronized false

            val desc = descriptors().firstOrNull { it.engine == engine }
            val preset = desc?.presets?.getOrNull(presetIndex)
            if (preset != null) {
                controller.loadPreset(preset.index)
                fxToApply = preset.fxSends
            }
            val newState = FeluccaTrackState(
                engine = engine,
                presetIndex = preset?.index ?: -1,
                presetName = preset?.name.orEmpty(),
                params = emptyMap(),
            )
            _trackStates.update { it + (trackIndex to newState) }
            true
        }
        if (ok) {
            fxToApply?.let { onApplyPresetFx(trackIndex, it) }
            onStateChanged?.invoke(_trackInstruments.value, _trackStates.value)
        }
        return ok
    }

    fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT || presetIndex < 0) return false
        var fxToApply: List<Int>? = null
        val ok = synchronized(lock) {
            val controller = controllers[trackIndex] ?: return@synchronized false
            val current = _trackStates.value[trackIndex] ?: defaultStateForEngine(FeluccaEngine.ANALOG)
            val desc = descriptors().firstOrNull { it.engine == current.engine } ?: return@synchronized false
            val preset = desc.presets.getOrNull(presetIndex) ?: return@synchronized false
            if (!controller.loadPreset(presetIndex)) return@synchronized false

            val updated = current.copy(
                presetIndex = presetIndex,
                presetName = preset.name,
                params = emptyMap(),
            )
            _trackStates.update { it + (trackIndex to updated) }
            fxToApply = preset.fxSends
            true
        }
        if (ok) {
            fxToApply?.let { onApplyPresetFx(trackIndex, it) }
            onStateChanged?.invoke(_trackInstruments.value, _trackStates.value)
        }
        return ok
    }

    fun setParam(
        trackIndex: Int,
        param: FeluccaParam,
        normalized: Float,
        fromUser: Boolean = false,
    ): Boolean {
        if (trackIndex !in 0 until TRACK_COUNT || !normalized.isFinite()) return false
        val clamped = normalized.coerceIn(0f, 1f)
        val ok = synchronized(lock) {
            val controller = controllers[trackIndex] ?: return@synchronized false
            if (!controller.setParam(param, clamped)) return@synchronized false
            _trackStates.update { states ->
                val current = states[trackIndex] ?: defaultStateForEngine(FeluccaEngine.ANALOG)
                states + (trackIndex to current.copy(params = current.params + (param.nativeId to clamped)))
            }
            true
        }
        if (ok) {
            if (fromUser) {
                com.jujidaw.engine.AutomationRecorderHub.recordSample(
                    com.jujidaw.engine.AutomationParamCatalog.feluccaParamId(trackIndex, param.nativeId),
                    clamped,
                )
            }
            onStateChanged?.invoke(_trackInstruments.value, _trackStates.value)
        }
        return ok
    }

    fun noteOn(trackIndex: Int, note: Int, velocity: Int = 100): Boolean =
        synchronized(lock) { controllers[trackIndex]?.noteOn(note, velocity) == true }

    fun noteOff(trackIndex: Int, note: Int): Boolean =
        synchronized(lock) { controllers[trackIndex]?.noteOff(note) == true }

    fun allNotesOff(trackIndex: Int, hard: Boolean = false): Boolean =
        synchronized(lock) { controllers[trackIndex]?.allNotesOff(hard) == true }

    fun snapshotInstruments(): Map<Int, TrackInstrumentKind> =
        synchronized(lock) {
            _trackInstruments.value.filterValues { it == TrackInstrumentKind.FELUCCA }
        }

    fun snapshotStates(): Map<Int, FeluccaTrackState> =
        synchronized(lock) {
            val activeTracks = _trackInstruments.value
                .filterValues { it == TrackInstrumentKind.FELUCCA }
                .keys
            _trackStates.value.filterKeys { it in activeTracks }
        }

    fun snapshotPair(): Pair<Map<Int, TrackInstrumentKind>, Map<Int, FeluccaTrackState>> =
        synchronized(lock) {
            val instruments = _trackInstruments.value.filterValues { it == TrackInstrumentKind.FELUCCA }
            val states = _trackStates.value.filterKeys { it in instruments.keys }
            instruments to states
        }

    fun restore(
        instruments: Map<Int, TrackInstrumentKind>,
        states: Map<Int, FeluccaTrackState>,
    ) {
        onResetFxTracking()
        synchronized(lock) {
            controllers.values.forEach { it.close() }
            controllers.clear()

            val nextInstruments = linkedMapOf<Int, TrackInstrumentKind>()
            val nextStates = linkedMapOf<Int, FeluccaTrackState>()

            val feluccaTracks = instruments
                .filter { (track, kind) -> track in 0 until TRACK_COUNT && kind == TrackInstrumentKind.FELUCCA }
                .keys
                .sorted()

            for (track in feluccaTracks) {
                val controller = FeluccaController.acquire(track, native) ?: continue
                controllers[track] = controller
                val state = states[track] ?: defaultStateForEngine(FeluccaEngine.ANALOG)
                applyStateToController(controller, state)
                nextInstruments[track] = TrackInstrumentKind.FELUCCA
                nextStates[track] = state
            }

            _trackInstruments.value = nextInstruments
            _trackStates.value = nextStates
        }
        onTrackInstrumentsChanged(snapshotInstruments())
        onStateChanged?.invoke(_trackInstruments.value, _trackStates.value)
    }

    fun clear() {
        synchronized(lock) {
            controllers.values.forEach { it.close() }
            controllers.clear()
            _trackInstruments.value = emptyMap()
            _trackStates.value = emptyMap()
        }
        onTrackInstrumentsChanged(emptyMap())
        onStateChanged?.invoke(emptyMap(), emptyMap())
    }

    private fun defaultStateForEngine(engine: FeluccaEngine): FeluccaTrackState {
        val desc = descriptors().firstOrNull { it.engine == engine }
        val firstPreset = desc?.presets?.firstOrNull()
        return FeluccaTrackState(
            engine = engine,
            presetIndex = firstPreset?.index ?: -1,
            presetName = firstPreset?.name.orEmpty(),
            params = emptyMap(),
        )
    }

    /**
     * Silently synchronize native Felucca controllers from a [StudioSessionDocument] transition
     * without re-emitting [onStateChanged].
     */
    fun syncFromDocument(
        prevInstruments: Map<Int, TrackInstrumentKind>,
        prevStates: Map<Int, FeluccaTrackState>,
        nextInstruments: Map<Int, TrackInstrumentKind>,
        nextStates: Map<Int, FeluccaTrackState>,
    ) {
        val clearedTracks = mutableListOf<Int>()
        var instrumentsSnapshot: Map<Int, TrackInstrumentKind> = emptyMap()
        synchronized(lock) {
            for (track in 0 until TRACK_COUNT) {
                val prevKind = prevInstruments[track] ?: TrackInstrumentKind.SUBTRACTIVE
                val nextKind = nextInstruments[track] ?: TrackInstrumentKind.SUBTRACTIVE
                val prevState = prevStates[track]
                val nextState = nextStates[track]
                if (prevKind == nextKind && prevState == nextState) continue

                if (nextKind == TrackInstrumentKind.SUBTRACTIVE) {
                    if (controllers.remove(track)?.also { it.close() } != null || prevKind == TrackInstrumentKind.FELUCCA) {
                        clearedTracks.add(track)
                    }
                } else {
                    val controller = controllers[track] ?: FeluccaController.acquire(track, native)
                    if (controller != null) {
                        controllers[track] = controller
                        val state = nextState ?: defaultStateForEngine(FeluccaEngine.ANALOG)
                        applyStateToController(controller, state)
                    }
                }
            }
            _trackInstruments.value = nextInstruments.filterKeys { it in 0 until TRACK_COUNT }
            _trackStates.value = nextStates.filterKeys { it in 0 until TRACK_COUNT }
            instrumentsSnapshot = _trackInstruments.value
        }
        clearedTracks.forEach { onClearPresetFx(it) }
        onTrackInstrumentsChanged(instrumentsSnapshot)
    }

    private fun applyStateToController(controller: FeluccaController, state: FeluccaTrackState) {
        controller.selectEngine(state.engine)
        if (state.presetIndex >= 0) {
            controller.loadPreset(state.presetIndex)
        }
        for ((paramId, value) in state.params) {
            val param = FeluccaParam.fromNativeId(paramId) ?: continue
            if (value.isFinite()) {
                controller.setParam(param, value.coerceIn(0f, 1f))
            }
        }
    }

    companion object {
        private const val TRACK_COUNT = 16
    }
}

/** Process-wide Felucca track session store backed by [FeluccaNativeBridge]. */
object FeluccaTrackSessionStore {
    internal val manager: FeluccaTrackManager = FeluccaTrackManager(
        onApplyPresetFx = { trackIndex, fxSends -> FeluccaPresetFxMapper.apply(trackIndex, fxSends) },
        onClearPresetFx = { trackIndex -> FeluccaPresetFxMapper.clearTrack(trackIndex) },
        onResetFxTracking = { FeluccaPresetFxMapper.resetTracking() },
        onTrackInstrumentsChanged = { instruments -> TrackInstrumentRegistry.syncFromFelucca(instruments) },
        onStateChanged = { instruments, states ->
            StudioSessionStore.mutateSilent { doc ->
                doc.copy(trackFeluccaInstruments = instruments, trackFeluccaStates = states)
            }
        },
    )

    val trackInstruments: StateFlow<Map<Int, TrackInstrumentKind>> get() = StudioSessionStore.trackFeluccaInstruments
    val trackStates: StateFlow<Map<Int, FeluccaTrackState>> get() = StudioSessionStore.trackFeluccaStates

    fun descriptors(): List<FeluccaEngineDescriptor> = manager.descriptors()
    fun instrumentForTrack(trackIndex: Int): TrackInstrumentKind = manager.instrumentForTrack(trackIndex)
    fun stateForTrack(trackIndex: Int): FeluccaTrackState? = manager.stateForTrack(trackIndex)
    fun setTrackInstrument(trackIndex: Int, kind: TrackInstrumentKind): Boolean =
        manager.setTrackInstrument(trackIndex, kind)
    fun selectEngine(trackIndex: Int, engine: FeluccaEngine, presetIndex: Int = 0): Boolean =
        manager.selectEngine(trackIndex, engine, presetIndex)
    fun loadPreset(trackIndex: Int, presetIndex: Int): Boolean =
        manager.loadPreset(trackIndex, presetIndex)
    fun setParam(
        trackIndex: Int,
        param: FeluccaParam,
        normalized: Float,
        fromUser: Boolean = false,
    ): Boolean = manager.setParam(trackIndex, param, normalized, fromUser)
    fun noteOn(trackIndex: Int, note: Int, velocity: Int = 100): Boolean =
        manager.noteOn(trackIndex, note, velocity)
    fun noteOff(trackIndex: Int, note: Int): Boolean = manager.noteOff(trackIndex, note)
    fun allNotesOff(trackIndex: Int, hard: Boolean = false): Boolean = manager.allNotesOff(trackIndex, hard)
    fun snapshotInstruments(): Map<Int, TrackInstrumentKind> = manager.snapshotInstruments()
    fun snapshotStates(): Map<Int, FeluccaTrackState> = manager.snapshotStates()
    fun snapshotPair(): Pair<Map<Int, TrackInstrumentKind>, Map<Int, FeluccaTrackState>> =
        manager.snapshotPair()
    fun restore(instruments: Map<Int, TrackInstrumentKind>, states: Map<Int, FeluccaTrackState>) =
        manager.restore(instruments, states)
    fun syncFromDocument(
        prevInstruments: Map<Int, TrackInstrumentKind>,
        prevStates: Map<Int, FeluccaTrackState>,
        nextInstruments: Map<Int, TrackInstrumentKind>,
        nextStates: Map<Int, FeluccaTrackState>,
    ) = manager.syncFromDocument(prevInstruments, prevStates, nextInstruments, nextStates)
    fun clear() {
        manager.clear()
        FeluccaPresetFxMapper.resetTracking()
    }
}
