package com.jujidaw.engine

import com.jujidaw.audio.SynthEngine

/**
 * Abstraction over the native C++ engine scheduling calls that
 * [TransportController] uses.  Production code uses [NativeSynthEngineScheduler]
 * which delegates directly to [SynthEngine] JNI methods.  Tests supply a fake
 * implementation that records calls and controls time.
 */
interface SynthEngineScheduler {
    /**
     * Schedule a note-on. [targetSample] is an absolute playhead sample at
     * which the event should fire (sample-accurate). When negative (the
     * default) the event fires on the next audio buffer, which is only
     * appropriate for immediate/legacy triggers, not lookahead scheduling.
     */
    fun scheduleNoteOn(
        trackIndex: Int,
        note: Int,
        velocity: Float,
        targetSample: Long = -1L,
    ): Boolean

    fun scheduleNoteOff(
        trackIndex: Int,
        note: Int,
        targetSample: Long = -1L,
    ): Boolean

    fun schedulePadTrigger(
        trackIndex: Int,
        padIndex: Int,
        velocity: Float,
        targetSample: Long = -1L,
        triggerId: Long = 0L,
    ): Boolean

    fun schedulePadRelease(
        trackIndex: Int,
        padIndex: Int,
        targetSample: Long = -1L,
        triggerId: Long = 0L,
    ): Boolean

    fun scheduleAutomation(
        trackIndex: Int,
        paramIndex: Int,
        value: Float,
        targetSample: Long,
    ): Boolean

    fun clearScheduledEvents()

    fun resetTransport(sample: Long, playing: Boolean, recording: Boolean)

    fun setTransport(
        playing: Boolean,
        recording: Boolean,
        tempoBpm: Float,
    )

    fun getPlayheadSample(): Long

    fun setPlayheadSample(sample: Long)

    fun setLoop(
        enabled: Boolean,
        startSample: Long,
        endSample: Long,
    )

    fun setPunchRange(
        enabled: Boolean,
        inSample: Long,
        outSample: Long,
    )

    fun setSequencerEnabled(enabled: Boolean)

    fun startAudioClip(
        clipId: String,
        trackIndex: Int,
        startOffsetInBuffer: Int,
    ): Boolean

    fun stopAudioClip(trackIndex: Int) = Unit

    val isNativeAuthoritative: Boolean
        get() = false

    fun loadArrangementSchedule(
        ticks: LongArray,
        kinds: IntArray,
        tracks: IntArray,
        data1s: IntArray,
        values: FloatArray,
        triggerIds: LongArray,
        audioOffsets: IntArray,
        patternLoopLengthTicks: Long,
        generation: Int,
    ) = Unit

    fun getAudioClipSlot(clipId: String): Int = -1

    fun setLoopTicks(
        enabled: Boolean,
        startTick: Long,
        endTick: Long,
    ) = Unit

    fun getCurrentTick(): Long = 0L
}

/**
 * Production implementation that delegates every call to [SynthEngine].
 * Safe to use only when the native library is loaded (Android device/emulator).
 */
class NativeSynthEngineScheduler : SynthEngineScheduler {
    override fun scheduleNoteOn(
        trackIndex: Int,
        note: Int,
        velocity: Float,
        targetSample: Long,
    ): Boolean = SynthEngine.scheduleNoteOn(trackIndex, note, velocity, targetSample)

    override fun scheduleNoteOff(
        trackIndex: Int,
        note: Int,
        targetSample: Long,
    ): Boolean = SynthEngine.scheduleNoteOff(trackIndex, note, targetSample)

    override fun schedulePadTrigger(
        trackIndex: Int,
        padIndex: Int,
        velocity: Float,
        targetSample: Long,
        triggerId: Long,
    ): Boolean = SynthEngine.schedulePadTrigger(trackIndex, padIndex, velocity, targetSample, triggerId)

    override fun schedulePadRelease(
        trackIndex: Int,
        padIndex: Int,
        targetSample: Long,
        triggerId: Long,
    ): Boolean = SynthEngine.schedulePadRelease(trackIndex, padIndex, targetSample, triggerId)

    override fun scheduleAutomation(
        trackIndex: Int,
        paramIndex: Int,
        value: Float,
        targetSample: Long,
    ): Boolean = SynthEngine.scheduleAutomation(trackIndex, paramIndex, value, targetSample)

    override fun clearScheduledEvents() = SynthEngine.clearScheduledEvents()

    override fun resetTransport(sample: Long, playing: Boolean, recording: Boolean) =
        SynthEngine.resetTransport(sample, playing, recording)

    override fun setTransport(
        playing: Boolean,
        recording: Boolean,
        tempoBpm: Float,
    ) = SynthEngine.setTransport(playing, recording, tempoBpm)

    override fun getPlayheadSample(): Long = SynthEngine.getPlayheadSample()

    override fun setPlayheadSample(sample: Long) = SynthEngine.setPlayheadSample(sample)

    override fun setLoop(
        enabled: Boolean,
        startSample: Long,
        endSample: Long,
    ) = SynthEngine.setLoop(enabled, startSample, endSample)

    override fun setPunchRange(
        enabled: Boolean,
        inSample: Long,
        outSample: Long,
    ) = SynthEngine.setPunchRange(enabled, inSample, outSample)

    override fun setSequencerEnabled(enabled: Boolean) = SynthEngine.setSequencerEnabled(enabled)

    override fun startAudioClip(
        clipId: String,
        trackIndex: Int,
        startOffsetInBuffer: Int,
    ): Boolean = SynthEngine.startAudioClip(clipId, trackIndex, startOffsetInBuffer)

    override fun stopAudioClip(trackIndex: Int) = SynthEngine.stopAudioClip(trackIndex)

    override val isNativeAuthoritative: Boolean = true

    override fun loadArrangementSchedule(
        ticks: LongArray,
        kinds: IntArray,
        tracks: IntArray,
        data1s: IntArray,
        values: FloatArray,
        triggerIds: LongArray,
        audioOffsets: IntArray,
        patternLoopLengthTicks: Long,
        generation: Int,
    ) = SynthEngine.loadArrangementSchedule(
        ticks,
        kinds,
        tracks,
        data1s,
        values,
        triggerIds,
        audioOffsets,
        patternLoopLengthTicks,
        generation,
    )

    override fun getAudioClipSlot(clipId: String): Int = SynthEngine.getAudioClipSlot(clipId)

    override fun setLoopTicks(
        enabled: Boolean,
        startTick: Long,
        endTick: Long,
    ) = SynthEngine.setLoopTicks(enabled, startTick, endTick)

    override fun getCurrentTick(): Long {
        val longs = LongArray(5)
        val floats = FloatArray(1)
        SynthEngine.getTransportSnapshot(longs, floats)
        return longs[1]
    }
}
