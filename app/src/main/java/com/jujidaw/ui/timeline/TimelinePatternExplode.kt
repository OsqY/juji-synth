package com.jujidaw.ui.timeline

import com.jujidaw.model.Clip
import com.jujidaw.model.NoteClip
import com.jujidaw.model.PadClip
import com.jujidaw.model.PadGateMode
import com.jujidaw.model.Pattern
import com.jujidaw.model.PatternClip
import com.jujidaw.model.TICKS_PER_STEP

/**
 * Pure decomposition of a [PatternClip] into editable Timeline clips ([PadClip]s spread across
 * sequential lanes per drum pad, and [NoteClip]s for melodic synth/Felucca notes), honoring loop
 * repetitions, `contentOffsetTicks`, and `[clip.startTick, clipEndTick)` boundary clamping.
 */
fun explodePatternClip(
    clip: PatternClip,
    pattern: Pattern,
    idSeed: Long = System.nanoTime(),
): List<Clip> {
    if (pattern.notes.isEmpty()) return emptyList()

    val patternLength = pattern.lengthTicks.coerceAtLeast(TICKS_PER_STEP.toLong())
    val contentOffset = clip.contentOffsetTicks % patternLength
    val clipEndTick = clip.startTick + clip.durationTicks
    val padLaneMap = linkedMapOf<Int, Int>()
    val result = mutableListOf<Clip>()
    var counter = 0

    var cycleStartTick = clip.startTick - contentOffset
    while (cycleStartTick < clipEndTick) {
        val cycleEndTick = cycleStartTick + patternLength
        val windowEndTick = minOf(cycleEndTick, clipEndTick)

        for (note in pattern.notes) {
            val noteStartTick = cycleStartTick + note.startTick
            if (noteStartTick < clip.startTick || noteStartTick >= windowEndTick) continue
            val noteEndTick = minOf(noteStartTick + note.durationTicks, windowEndTick)
            val durationTicks = noteEndTick - noteStartTick
            if (durationTicks <= 0L) continue

            if (note.isMelodic) {
                result +=
                    NoteClip(
                        id = "exp_note_${idSeed}_${counter++}",
                        trackIndex = clip.trackIndex,
                        startTick = noteStartTick,
                        durationTicks = durationTicks,
                        mute = clip.mute,
                        midiNote = (note.note + clip.transpose).coerceIn(0, 127),
                        velocity = note.velocity.coerceIn(0f, 1f),
                    )
            } else {
                val effectivePad =
                    when {
                        note.padIndex >= 0 -> note.padIndex
                        clip.padIndex >= 0 -> clip.padIndex
                        else -> note.note % 16
                    }.coerceIn(0, 31)
                val laneTrack =
                    padLaneMap.getOrPut(effectivePad) {
                        (clip.trackIndex + padLaneMap.size) % 16
                    }
                result +=
                    PadClip(
                        id = "exp_pad_${idSeed}_${counter++}",
                        trackIndex = laneTrack,
                        startTick = noteStartTick,
                        durationTicks = durationTicks,
                        mute = clip.mute,
                        padIndex = effectivePad,
                        velocity = note.velocity.coerceIn(0f, 1f),
                        gateMode = PadGateMode.TIMELINE_GATE,
                    )
            }
        }
        cycleStartTick = cycleEndTick
    }
    return result
}
