package com.jujidaw.project

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * App-scoped live melodic / per-pad-synth performance event captured at the current audio
 * playhead sample so [com.jujidaw.engine.LivePatternRecorder] can build editable patterns from
 * Keys or external MIDI input.
 */
sealed interface NotePerformanceEvent {
    val note: Int
    val trackIndex: Int
    val padIndex: Int
    val sampleTime: Long

    data class On(
        override val note: Int,
        val velocity: Int,
        override val trackIndex: Int,
        override val padIndex: Int = -1,
        override val sampleTime: Long,
    ) : NotePerformanceEvent

    data class Off(
        override val note: Int,
        override val trackIndex: Int,
        override val padIndex: Int = -1,
        override val sampleTime: Long,
    ) : NotePerformanceEvent
}

object NotePerformanceEventBus {
    private val _events =
        MutableSharedFlow<NotePerformanceEvent>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val events: SharedFlow<NotePerformanceEvent> = _events.asSharedFlow()

    fun emitNoteOn(
        note: Int,
        velocity: Int,
        trackIndex: Int,
        padIndex: Int = -1,
        sampleTime: Long,
    ) {
        if (padIndex >= 0) {
            PadHitVisualBus.pulse(padIndex)
        }
        _events.tryEmit(NotePerformanceEvent.On(note, velocity, trackIndex, padIndex, sampleTime))
    }

    fun emitNoteOff(
        note: Int,
        trackIndex: Int,
        padIndex: Int = -1,
        sampleTime: Long,
    ) {
        _events.tryEmit(NotePerformanceEvent.Off(note, trackIndex, padIndex, sampleTime))
    }
}
