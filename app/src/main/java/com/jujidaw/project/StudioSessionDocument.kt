package com.jujidaw.project

import androidx.compose.runtime.Immutable
import com.jujidaw.model.Arrangement
import com.jujidaw.model.Clip
import com.jujidaw.model.SynthState

internal const val STUDIO_PAD_COUNT = 32

/** Normalize a pad list to exactly [STUDIO_PAD_COUNT] entries. */
fun normalizePadList(pads: List<PadSettings>): List<PadSettings> =
    List(STUDIO_PAD_COUNT) { index -> pads.getOrNull(index) ?: PadSettings() }

/**
 * Immutable snapshot of timeline arrangement and transient selection/trash state
 * included in [StudioSessionDocument] so undo/redo restores clip edits atomically.
 */
@Immutable
data class TimelineDocumentState(
    val arrangement: Arrangement = Arrangement(),
    val deletedClips: List<Clip> = emptyList(),
    val selectedClipIds: Set<String> = emptySet(),
)

/**
 * Single immutable source of truth for the active studio session state.
 */
@Immutable
data class StudioSessionDocument(
    val activeTrack: Int = 0,
    val preferTrackTarget: Boolean = true,
    val mixer: MixerState = MixerState(),
    val pads: List<PadSettings> = List(STUDIO_PAD_COUNT) { PadSettings() },
    val padSynthStates: Map<Int, SynthState> = emptyMap(),
    val trackSynthStates: Map<Int, SynthState> = emptyMap(),
    val trackFeluccaInstruments: Map<Int, TrackInstrumentKind> = emptyMap(),
    val trackFeluccaStates: Map<Int, FeluccaTrackState> = emptyMap(),
    val padFeluccaStates: Map<Int, FeluccaTrackState> = emptyMap(),
    val timeline: TimelineDocumentState = TimelineDocumentState(),
)
