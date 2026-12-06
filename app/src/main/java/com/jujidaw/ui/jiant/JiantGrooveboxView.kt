package com.jujidaw.ui.jiant

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jujidaw.audio.fm1.JIANT_FM1_CONFIG
import com.jujidaw.ui.fm1.FM1_MINI_KEYS
import com.jujidaw.ui.fm1.Fm1GrooveboxView
import com.jujidaw.ui.fm1.Fm1MiniKeySpec
import com.jujidaw.ui.fm1.computeFm1ResampleDurationTicks
import com.jujidaw.ui.fm1.computeFm1ResampleTargetFrames

/** Selectable surface modes when an FM-1 hardware box module is active in Shape or Boxes. */
enum class JiantSurfaceMode { GROOVEBOX, QUICK_CCS }

internal typealias JiantMiniKeySpec = Fm1MiniKeySpec

internal val JIANT_MINI_KEYS: List<JiantMiniKeySpec>
    get() = FM1_MINI_KEYS

internal fun computeResampleTargetFrames(
    bars: Int,
    bpm: Float,
    beatsPerBar: Int,
    sampleRate: Int,
): Int = computeFm1ResampleTargetFrames(bars, bpm, beatsPerBar, sampleRate)

internal fun computeResampleDurationTicks(
    frames: Int,
    bpm: Float,
    sampleRate: Int,
): Long = computeFm1ResampleDurationTicks(frames, bpm, sampleRate)

/**
 * Compatibility facade preserving `JiantGrooveboxView(...)` on top of the shared [Fm1GrooveboxView].
 */
@Composable
fun JiantGrooveboxView(
    trackIndex: Int,
    assignedChannel: Int,
    onAssignChannel: (Int) -> Unit,
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Fm1GrooveboxView(
        config = JIANT_FM1_CONFIG,
        trackIndex = trackIndex,
        assignedChannel = assignedChannel,
        onAssignChannel = onAssignChannel,
        onResampleToArrange = onResampleToArrange,
        modifier = modifier,
    )
}
