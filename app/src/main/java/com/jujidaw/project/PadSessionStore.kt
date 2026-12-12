package com.jujidaw.project

import com.jujidaw.model.SynthState
import com.jujidaw.model.defaultTrackSynthState
import com.jujidaw.model.withParamValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * App-level bridge for pad runtime state between [PadsViewModel]
 * (which owns the cached pad params because the engine has no getters) and
 * [ProjectAutosave] (which captures/loads state from the UI thread without
 * a ViewModel reference).
 *
 * The store holds a 32-entry list (bank A then bank B). PadsViewModel writes
 * the authoritative snapshot whenever a pad is imported/edited; ProjectAutosave
 * reads it when saving and writes it when loading so the ViewModel can sync
 * (including after a fresh ViewModel is created post-autoLoad).
 */
object PadSessionStore {
    val state: StateFlow<List<PadSettings>>
        get() = StudioSessionStore.pads

    fun snapshot(): List<PadSettings> = StudioSessionStore.snapshot().pads

    /** Replace the whole 32-entry list. */
    fun set(pads: List<PadSettings>) {
        StudioSessionStore.mutateSilent { it.copy(pads = normalizePadList(pads)) }
    }

    /** Update a single pad by global index (0..31), growing the list as needed. */
    fun setPad(
        globalIndex: Int,
        settings: PadSettings,
    ) {
        if (globalIndex !in 0 until NUM_PADS) return
        StudioSessionStore.mutateSilent { doc ->
            val list = normalizePadList(doc.pads).toMutableList()
            list[globalIndex] = settings
            doc.copy(pads = list)
        }
    }

    fun clear() {
        StudioSessionStore.mutateSilent { it.copy(pads = List(NUM_PADS) { PadSettings() }) }
    }

    private const val NUM_PADS = 32
}

/**
 * App-level bridge for the complete state of synth-mode pads. Native pad
 * synths deliberately have no bulk getter because the audio thread owns their
 * live DSP state, so the UI keeps the authoritative serializable snapshots.
 *
 * Keys are global pad indexes (0..31): Bank A occupies 0..15 and Bank B
 * occupies 16..31.
 */
object PadSynthSessionStore {
    private const val NUM_PADS = 32

    val state: StateFlow<Map<Int, SynthState>>
        get() = StudioSessionStore.padSynthStates

    fun snapshot(): Map<Int, SynthState> = StudioSessionStore.snapshot().padSynthStates

    fun setPadState(globalIndex: Int, synthState: SynthState) {
        if (globalIndex !in 0 until NUM_PADS) return
        StudioSessionStore.mutateSilent { doc ->
            doc.copy(padSynthStates = doc.padSynthStates + (globalIndex to synthState))
        }
    }

    fun replace(states: Map<Int, SynthState>) {
        StudioSessionStore.mutateSilent { doc ->
            doc.copy(padSynthStates = states.filterKeys { it in 0 until NUM_PADS })
        }
    }

    fun clear() {
        StudioSessionStore.mutateSilent { it.copy(padSynthStates = emptyMap()) }
    }
}

/** App-level bridge for the serializable synth snapshot of each MIDI track. */
object TrackSynthSessionStore {
    val state: StateFlow<Map<Int, SynthState>>
        get() = StudioSessionStore.trackSynthStates

    fun snapshot(): Map<Int, SynthState> = StudioSessionStore.snapshot().trackSynthStates

    fun setState(trackIndex: Int, synthState: SynthState) {
        if (trackIndex !in 0 until 16) return
        StudioSessionStore.mutateSilent { doc ->
            doc.copy(trackSynthStates = doc.trackSynthStates + (trackIndex to synthState))
        }
    }

    fun updateParam(
        trackIndex: Int,
        paramId: Int,
        value: Float,
    ) {
        if (trackIndex !in 0 until 16) return
        StudioSessionStore.mutateSilent { doc ->
            val current = doc.trackSynthStates[trackIndex] ?: defaultTrackSynthState()
            val updated = current.withParamValue(paramId, value)
            if (updated == null) doc else doc.copy(trackSynthStates = doc.trackSynthStates + (trackIndex to updated))
        }
    }

    fun replace(states: Map<Int, SynthState>) {
        StudioSessionStore.mutateSilent { doc ->
            doc.copy(trackSynthStates = states.filterKeys { it in 0 until 16 })
        }
    }

    fun clear() {
        StudioSessionStore.mutateSilent { it.copy(trackSynthStates = emptyMap()) }
    }
}

/** The pad currently selected for performance/editing, addressed globally (0..31). */
object PadSelectionStore {
    private val _selectedPad = MutableStateFlow(0)
    val selectedPad: StateFlow<Int> = _selectedPad
    private val _selectionEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val selectionEvents = _selectionEvents.asSharedFlow()
    private val _synthDisabledEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val synthDisabledEvents = _synthDisabledEvents.asSharedFlow()

    fun select(globalIndex: Int) {
        if (globalIndex in 0 until 32) {
            _selectedPad.value = globalIndex
            _selectionEvents.tryEmit(globalIndex)
        }
    }

    fun notifySynthDisabled(globalIndex: Int) {
        if (globalIndex in 0 until 32) {
            _synthDisabledEvents.tryEmit(globalIndex)
        }
    }
}

/** The pattern currently selected for arrangement placement, addressed 0..15. */
object PatternSelectionStore {
    private val _selectedPattern = MutableStateFlow(0)
    val selectedPattern: StateFlow<Int> = _selectedPattern
    private val _selectionEvents = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val selectionEvents = _selectionEvents.asSharedFlow()

    fun select(patternId: Int) {
        if (patternId in 0..15) {
            _selectedPattern.value = patternId
            _selectionEvents.tryEmit(patternId)
        }
    }
}
