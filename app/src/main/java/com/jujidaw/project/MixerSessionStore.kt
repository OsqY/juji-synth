package com.jujidaw.project

import kotlinx.coroutines.flow.StateFlow

/** App-level bridge for mixer controls that the native engine cannot bulk-read. */
object MixerSessionStore {
    val state: StateFlow<MixerState>
        get() = StudioSessionStore.mixer

    fun snapshot(): MixerState = StudioSessionStore.snapshot().mixer

    fun set(state: MixerState) {
        StudioSessionStore.mutateSilent { it.copy(mixer = state) }
    }

    fun update(transform: (MixerState) -> MixerState) {
        StudioSessionStore.mutateSilent { it.copy(mixer = transform(it.mixer)) }
    }

    /** Atomically updates the store and returns `(previous, next)` snapshots. */
    fun updateAndGetTransition(transform: (MixerState) -> MixerState): Pair<MixerState, MixerState> {
        val (before, after) = StudioSessionStore.mutateSilent { it.copy(mixer = transform(it.mixer)) }
        return before.mixer to after.mixer
    }

    fun updateTrack(
        trackIndex: Int,
        transform: (TrackState) -> TrackState,
    ) {
        if (trackIndex !in 0 until 16) return
        update { state ->
            state.copy(
                tracks = state.tracks.mapIndexed { index, track ->
                    if (index == trackIndex) transform(track) else track
                },
            )
        }
    }

    fun updateBus(
        busIndex: Int,
        transform: (BusState) -> BusState,
    ) {
        update { state ->
            when (busIndex) {
                0 -> state.copy(busA = transform(state.busA))
                1 -> state.copy(busB = transform(state.busB))
                else -> state
            }
        }
    }

    fun updateInsertParam(
        trackIndex: Int,
        slotIndex: Int,
        paramId: Int,
        value: Float,
    ) {
        updateTrack(trackIndex) { track ->
            track.copy(
                insertFx = track.insertFx.map { slot ->
                    if (slot.slotIndex == slotIndex) {
                        slot.copy(params = slot.params + (paramId to value))
                    } else {
                        slot
                    }
                },
            )
        }
    }

    fun clear() {
        StudioSessionStore.mutateSilent { it.copy(mixer = MixerState()) }
    }
}
