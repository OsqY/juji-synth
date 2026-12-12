package com.jujidaw.project

import com.jujidaw.audio.SynthEngine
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
 * Coordinates optional Felucca engine/preset leases for synth-mode pads (`0..31`),
 * sharing the 8-part native Felucca pool with [FeluccaTrackManager] via detached parts
 * that route pad audio to Mixer Row 2 (`PADS`, trackIndex = 1).
 */
class PadFeluccaManager(
    private val native: FeluccaNative = FeluccaNativeBridge,
    private val onStateChanged: ((Map<Int, FeluccaTrackState>) -> Unit)? = null,
    private val onBindPadPart: (padIndex: Int, partIndex: Int) -> Unit = { padIndex, partIndex ->
        SynthEngine.setPadFeluccaPart(padIndex, partIndex)
    },
) {
    private val lock = Any()
    private val controllers = mutableMapOf<Int, FeluccaController>()

    private val _padStates = MutableStateFlow<Map<Int, FeluccaTrackState>>(emptyMap())
    val padStates: StateFlow<Map<Int, FeluccaTrackState>> = _padStates.asStateFlow()

    fun descriptors(): List<FeluccaEngineDescriptor> = FeluccaController.loadDescriptors(native)

    fun hasFelucca(padIndex: Int): Boolean =
        synchronized(lock) { padIndex in controllers }

    fun stateForPad(padIndex: Int): FeluccaTrackState? = _padStates.value[padIndex]

    fun selectPreset(
        padIndex: Int,
        engine: FeluccaEngine,
        presetIndex: Int = 0,
        outputGain: Float = 1f,
    ): Boolean {
        if (padIndex !in 0 until NUM_PADS) return false
        val ok = synchronized(lock) {
            val existing = controllers[padIndex]
            val controller =
                existing
                    ?: FeluccaController.acquireDetached(outputTrack = PAD_MIXER_TRACK, native = native)
                    ?: return@synchronized false

            if (!controller.selectEngine(engine)) {
                if (existing == null) controller.close()
                return@synchronized false
            }
            val desc = descriptors().firstOrNull { it.engine == engine }
            val preset = desc?.presets?.getOrNull(presetIndex) ?: desc?.presets?.firstOrNull()
            if (preset != null) {
                controller.loadPreset(preset.index)
            }
            controller.setOutputGain(outputGain.coerceIn(0f, 1f))
            controllers[padIndex] = controller
            onBindPadPart(padIndex, controller.partIndex)

            val newState =
                FeluccaTrackState(
                    engine = engine,
                    presetIndex = preset?.index ?: -1,
                    presetName = preset?.name.orEmpty(),
                    params = emptyMap(),
                )
            _padStates.update { it + (padIndex to newState) }
            true
        }
        if (ok) {
            onStateChanged?.invoke(_padStates.value)
        }
        return ok
    }

    fun loadPreset(padIndex: Int, presetIndex: Int): Boolean {
        if (padIndex !in 0 until NUM_PADS || presetIndex < 0) return false
        val ok = synchronized(lock) {
            val controller = controllers[padIndex] ?: return@synchronized false
            val current = _padStates.value[padIndex] ?: return@synchronized false
            val desc = descriptors().firstOrNull { it.engine == current.engine } ?: return@synchronized false
            val preset = desc.presets.getOrNull(presetIndex) ?: return@synchronized false
            if (!controller.loadPreset(presetIndex)) return@synchronized false
            val updated =
                current.copy(
                    presetIndex = presetIndex,
                    presetName = preset.name,
                    params = emptyMap(),
                )
            _padStates.update { it + (padIndex to updated) }
            true
        }
        if (ok) {
            onStateChanged?.invoke(_padStates.value)
        }
        return ok
    }

    fun setParam(padIndex: Int, param: FeluccaParam, normalized: Float): Boolean {
        if (padIndex !in 0 until NUM_PADS || !normalized.isFinite()) return false
        val clamped = normalized.coerceIn(0f, 1f)
        val ok = synchronized(lock) {
            val controller = controllers[padIndex] ?: return@synchronized false
            if (!controller.setParam(param, clamped)) return@synchronized false
            _padStates.update { states ->
                val current = states[padIndex] ?: return@synchronized true
                states + (padIndex to current.copy(params = current.params + (param.nativeId to clamped)))
            }
            true
        }
        if (ok) {
            onStateChanged?.invoke(_padStates.value)
        }
        return ok
    }

    fun setOutputGain(padIndex: Int, gain: Float) {
        if (padIndex !in 0 until NUM_PADS || !gain.isFinite()) return
        synchronized(lock) {
            controllers[padIndex]?.setOutputGain(gain.coerceIn(0f, 1f))
        }
    }

    fun noteOn(padIndex: Int, note: Int, velocity: Int = 100): Boolean =
        synchronized(lock) { controllers[padIndex]?.noteOn(note, velocity) == true }

    fun noteOff(padIndex: Int, note: Int): Boolean =
        synchronized(lock) { controllers[padIndex]?.noteOff(note) == true }

    fun clearPad(padIndex: Int) {
        if (padIndex !in 0 until NUM_PADS) return
        synchronized(lock) {
            // Unbind SamplerInstrument before freeing the pool slot so no trigger can reuse a stale part index.
            onBindPadPart(padIndex, -1)
            controllers.remove(padIndex)?.close()
            _padStates.update { it - padIndex }
        }
        onStateChanged?.invoke(_padStates.value)
    }

    fun clearBank(bank: Int) {
        val start = bank.coerceIn(0, 1) * 16
        synchronized(lock) {
            for (i in 0 until 16) {
                val padIndex = start + i
                onBindPadPart(padIndex, -1)
                controllers.remove(padIndex)?.close()
            }
            _padStates.update { current ->
                current.filterKeys { it !in start until (start + 16) }
            }
        }
        onStateChanged?.invoke(_padStates.value)
    }

    fun snapshotStates(): Map<Int, FeluccaTrackState> =
        synchronized(lock) { _padStates.value.toMap() }

    fun restore(
        states: Map<Int, FeluccaTrackState>,
        padSettings: List<PadSettings> = emptyList(),
    ) {
        synchronized(lock) {
            for (pad in 0 until NUM_PADS) {
                onBindPadPart(pad, -1)
            }
            controllers.values.forEach { it.close() }
            controllers.clear()

            val restored = linkedMapOf<Int, FeluccaTrackState>()
            for ((padIndex, state) in states.toSortedMap()) {
                if (padIndex !in 0 until NUM_PADS) continue
                val padConfig = padSettings.getOrNull(padIndex)
                if (padConfig != null && !padConfig.params.synthMode) continue
                val controller =
                    FeluccaController.acquireDetached(outputTrack = PAD_MIXER_TRACK, native = native)
                        ?: continue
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
                controller.setOutputGain((padConfig?.params?.volume ?: 1f).coerceIn(0f, 1f))
                controllers[padIndex] = controller
                onBindPadPart(padIndex, controller.partIndex)
                restored[padIndex] = state
            }
            _padStates.value = restored
        }
        onStateChanged?.invoke(_padStates.value)
    }

    fun clear() {
        synchronized(lock) {
            for (pad in 0 until NUM_PADS) {
                onBindPadPart(pad, -1)
            }
            controllers.values.forEach { it.close() }
            controllers.clear()
            _padStates.value = emptyMap()
        }
        onStateChanged?.invoke(emptyMap())
    }

    /**
     * Silently synchronize native pad Felucca controllers from a [StudioSessionDocument] transition
     * without re-emitting [onStateChanged].
     */
    fun syncFromDocument(
        prevStates: Map<Int, FeluccaTrackState>,
        nextStates: Map<Int, FeluccaTrackState>,
        pads: List<PadSettings>,
    ) {
        synchronized(lock) {
            for (padIndex in 0 until NUM_PADS) {
                val prev = prevStates[padIndex]
                val next = nextStates[padIndex]
                if (prev == next) continue
                if (next == null) {
                    onBindPadPart(padIndex, -1)
                    controllers.remove(padIndex)?.close()
                } else {
                    val controller = controllers[padIndex]
                        ?: FeluccaController.acquireDetached(outputTrack = PAD_MIXER_TRACK, native = native)
                    if (controller != null) {
                        controller.selectEngine(next.engine)
                        if (next.presetIndex >= 0) {
                            controller.loadPreset(next.presetIndex)
                        }
                        for ((paramId, value) in next.params) {
                            val param = FeluccaParam.fromNativeId(paramId) ?: continue
                            if (value.isFinite()) {
                                controller.setParam(param, value.coerceIn(0f, 1f))
                            }
                        }
                        val gain = pads.getOrNull(padIndex)?.params?.volume ?: 1f
                        controller.setOutputGain(gain.coerceIn(0f, 1f))
                        controllers[padIndex] = controller
                        onBindPadPart(padIndex, controller.partIndex)
                    }
                }
            }
            _padStates.value = nextStates.filterKeys { it in 0 until NUM_PADS }
        }
    }

    companion object {
        private const val NUM_PADS = 32
        private const val PAD_MIXER_TRACK = 1
    }
}

/** Process-wide Felucca session store for synth-mode pads (`0..31`). */
object PadFeluccaSessionStore {
    private val manager = PadFeluccaManager(
        onStateChanged = { states ->
            StudioSessionStore.mutateSilent { it.copy(padFeluccaStates = states) }
        },
    )

    val padStates: StateFlow<Map<Int, FeluccaTrackState>> get() = StudioSessionStore.padFeluccaStates

    fun descriptors(): List<FeluccaEngineDescriptor> = manager.descriptors()
    fun hasFelucca(padIndex: Int): Boolean = manager.hasFelucca(padIndex)
    fun stateForPad(padIndex: Int): FeluccaTrackState? = manager.stateForPad(padIndex)
    fun selectPreset(
        padIndex: Int,
        engine: FeluccaEngine,
        presetIndex: Int = 0,
        outputGain: Float = 1f,
    ): Boolean = manager.selectPreset(padIndex, engine, presetIndex, outputGain)
    fun loadPreset(padIndex: Int, presetIndex: Int): Boolean = manager.loadPreset(padIndex, presetIndex)
    fun setParam(padIndex: Int, param: FeluccaParam, normalized: Float): Boolean =
        manager.setParam(padIndex, param, normalized)
    fun setOutputGain(padIndex: Int, gain: Float) = manager.setOutputGain(padIndex, gain)
    fun noteOn(padIndex: Int, note: Int, velocity: Int = 100): Boolean =
        manager.noteOn(padIndex, note, velocity)
    fun noteOff(padIndex: Int, note: Int): Boolean = manager.noteOff(padIndex, note)
    fun clearPad(padIndex: Int) = manager.clearPad(padIndex)
    fun clearBank(bank: Int) = manager.clearBank(bank)
    fun snapshotStates(): Map<Int, FeluccaTrackState> = manager.snapshotStates()
    fun restore(states: Map<Int, FeluccaTrackState>, padSettings: List<PadSettings> = emptyList()) =
        manager.restore(states, padSettings)
    fun syncFromDocument(
        prevStates: Map<Int, FeluccaTrackState>,
        nextStates: Map<Int, FeluccaTrackState>,
        pads: List<PadSettings>,
    ) = manager.syncFromDocument(prevStates, nextStates, pads)
    fun clear() = manager.clear()
}
