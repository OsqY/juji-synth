package com.jujidaw.project

import com.jujidaw.ui.keyboard.KeyboardTarget
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared process-wide selection of the active studio instrument track (`0..15`),
 * keeping Shape, Keys, and MIDI input aligned on the same track and letting track-level
 * actions release any stale [KeyboardTarget.SelectedPad] hijack.
 */
object ActiveTrackStore {
    private val _activeTrack = MutableStateFlow(0)
    val activeTrack: StateFlow<Int> = _activeTrack.asStateFlow()

    private val _preferTrackTarget = MutableStateFlow(true)
    val preferTrackTarget: StateFlow<Boolean> = _preferTrackTarget.asStateFlow()

    private val _trackFocusEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val trackFocusEvents: SharedFlow<Int> = _trackFocusEvents.asSharedFlow()

    fun selectTrack(
        trackIndex: Int,
        focusTrack: Boolean = true,
    ) {
        if (trackIndex !in 0 until 16) return
        _activeTrack.value = trackIndex
        if (focusTrack) {
            _preferTrackTarget.value = true
            _trackFocusEvents.tryEmit(trackIndex)
        }
    }

    fun onSynthPadSelected() {
        _preferTrackTarget.value = false
    }

    fun reset() {
        _activeTrack.value = 0
        _preferTrackTarget.value = true
    }
}

sealed interface ResolvedNoteDestination {
    data class SubtractiveTrack(val trackIndex: Int) : ResolvedNoteDestination

    data class FeluccaTrack(val trackIndex: Int) : ResolvedNoteDestination

    data class SamplerPad(val padIndex: Int) : ResolvedNoteDestination

    data class SynthPad(val padIndex: Int) : ResolvedNoteDestination
}

/**
 * Pure note routing resolver shared by live keyboard touch input and external MIDI note input.
 */
fun resolveNoteDestination(
    target: KeyboardTarget,
    activeTrack: Int,
    instrumentForTrack: (Int) -> TrackInstrumentKind,
    note: Int = 60,
): ResolvedNoteDestination =
    when (target) {
        is KeyboardTarget.Synth -> {
            val safeTrack = activeTrack.coerceIn(0, 15)
            if (instrumentForTrack(safeTrack) == TrackInstrumentKind.FELUCCA) {
                ResolvedNoteDestination.FeluccaTrack(safeTrack)
            } else {
                ResolvedNoteDestination.SubtractiveTrack(safeTrack)
            }
        }
        is KeyboardTarget.Track -> {
            val safeTrack = target.index.coerceIn(0, 15)
            if (instrumentForTrack(safeTrack) == TrackInstrumentKind.FELUCCA) {
                ResolvedNoteDestination.FeluccaTrack(safeTrack)
            } else {
                ResolvedNoteDestination.SubtractiveTrack(safeTrack)
            }
        }
        is KeyboardTarget.SamplerA -> ResolvedNoteDestination.SamplerPad(Math.floorMod(note, 16))
        is KeyboardTarget.SamplerB -> ResolvedNoteDestination.SamplerPad(16 + Math.floorMod(note, 16))
        is KeyboardTarget.SelectedPad -> ResolvedNoteDestination.SynthPad(target.padIndex.coerceIn(0, 31))
    }
