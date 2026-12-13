package com.jujidaw.project

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Isolated per-pad hit counter bus (32 independent StateFlows) so triggering a pad
 * by touch, USB MIDI, or sequencer/arrangement playback flashes only that pad's
 * composable without recomposing sibling pads.
 */
object PadHitVisualBus {
    private val hitCounters = Array(32) { MutableStateFlow(0L) }

    fun hitCountFlow(globalPadIndex: Int): StateFlow<Long> =
        hitCounters[globalPadIndex.coerceIn(0, 31)].asStateFlow()

    fun pulse(globalPadIndex: Int) {
        if (globalPadIndex in 0 until 32) {
            hitCounters[globalPadIndex].update { it + 1L }
        }
    }

    fun resetForTesting() {
        for (i in 0 until 32) {
            hitCounters[i].value = 0L
        }
    }
}
