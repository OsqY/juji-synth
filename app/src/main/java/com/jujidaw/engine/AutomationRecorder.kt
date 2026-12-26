package com.jujidaw.engine

import com.jujidaw.audio.SynthEngine
import com.jujidaw.model.AutomationCurve
import com.jujidaw.model.AutomationPoint
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Pure, deterministic helpers for thinning dense gesture/MIDI automation streams,
 * splitting cleanly across loop wraps, and punch-overwriting touched spans.
 */
object AutomationLaneMath {
    data class AutomationSegment(
        val startTick: Long,
        val endTick: Long,
        val points: List<AutomationPoint>,
    )

    fun thinSegmentPoints(
        rawPoints: List<AutomationPoint>,
        minTickSpacing: Long = 24L,
        minValueDelta: Float = 0.02f,
    ): List<AutomationPoint> {
        if (rawPoints.size <= 2) return rawPoints
        val result = ArrayList<AutomationPoint>(rawPoints.size)
        var lastKept = rawPoints.first()
        result.add(lastKept)
        for (i in 1 until rawPoints.lastIndex) {
            val pt = rawPoints[i]
            val tickDelta = abs(pt.tick - lastKept.tick)
            val valDelta = abs(pt.value - lastKept.value)
            if (tickDelta >= minTickSpacing || valDelta >= minValueDelta || pt.curve == AutomationCurve.STEP) {
                result.add(pt)
                lastKept = pt
            }
        }
        val last = rawPoints.last()
        if (last.tick != lastKept.tick || abs(last.value - lastKept.value) >= 1e-4f || last.curve != lastKept.curve) {
            result.add(last)
        }
        return result
    }

    fun mergeRecordedSegments(
        existing: List<AutomationPoint>,
        paramId: String,
        segments: List<AutomationSegment>,
        minTickSpacing: Long = 24L,
        minValueDelta: Float = 0.02f,
    ): List<AutomationPoint> {
        if (segments.isEmpty()) return existing
        val preserved =
            existing.filter { pt ->
                if (pt.paramId != paramId) return@filter true
                segments.none { seg -> pt.tick in seg.startTick..seg.endTick }
            }
        val recorded =
            segments.flatMap { seg ->
                thinSegmentPoints(seg.points, minTickSpacing = minTickSpacing, minValueDelta = minValueDelta)
            }
        return (preserved + recorded).sortedBy { it.tick }
    }
}

/**
 * Coordinates live touch and USB MIDI automation capture while Transport is
 * playing and recording, batching each gesture into a single [StudioSessionStore]
 * undo transaction.
 */
class AutomationRecorder(
    private val sessionStore: StudioSessionStore = StudioSessionStore,
    private val tickProvider: () -> Long,
    private val isPlayingProvider: () -> Boolean,
    private val isRecordingProvider: () -> Boolean,
    private val loopRangeProvider: () -> Triple<Boolean, Long, Long> = { Triple(false, 0L, 0L) },
    private val writeTouchSink: (Int, Int, Boolean) -> Unit = SynthEngine::setAutomationWriteTouch,
    private val clearTouchesSink: () -> Unit = SynthEngine::clearAutomationWriteTouches,
    private val idleCommitMs: Long = 350L,
) {
    private data class ActiveGesture(
        val paramId: String,
        val segments: MutableList<MutableSegment>,
        var lastTick: Long,
        var lastValue: Float,
        var idleGeneration: Long = 0L,
    )

    private data class MutableSegment(
        var startTick: Long,
        var endTick: Long,
        val points: MutableList<AutomationPoint> = mutableListOf(),
    )

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activeGestures = LinkedHashMap<String, ActiveGesture>()
    private val idleJobs = ConcurrentHashMap<String, Job>()
    private val encoderAccumulators = ConcurrentHashMap<String, Float>()

    private val _writeArmed = MutableStateFlow(true)
    val writeArmed: StateFlow<Boolean> = _writeArmed.asStateFlow()

    private val _activeWritingParams = MutableStateFlow<Set<String>>(emptySet())
    val activeWritingParams: StateFlow<Set<String>> = _activeWritingParams.asStateFlow()

    private val _lastRecordedParamId = MutableStateFlow<String?>(null)
    val lastRecordedParamId: StateFlow<String?> = _lastRecordedParamId.asStateFlow()

    fun setWriteArmed(armed: Boolean) {
        _writeArmed.value = armed
        if (!armed) {
            flushAll()
        }
    }

    fun toggleWriteArmed() {
        setWriteArmed(!_writeArmed.value)
    }

    private fun canCapture(): Boolean =
        _writeArmed.value && isPlayingProvider() && isRecordingProvider()

    fun beginGesture(paramId: String, initialValue: Float) {
        if (!canCapture() || !initialValue.isFinite()) return
        val clamped = initialValue.coerceIn(0f, 1f)
        val tick = tickProvider().coerceAtLeast(0L)
        synchronized(lock) {
            if (activeGestures.containsKey(paramId)) return
            AutomationParamCatalog.resolveNativeTarget(paramId)?.let { (tr, pi) ->
                writeTouchSink(tr, pi, true)
            }
            val seg =
                MutableSegment(
                    startTick = tick,
                    endTick = tick,
                    points = mutableListOf(AutomationPoint(paramId, tick, clamped)),
                )
            activeGestures[paramId] =
                ActiveGesture(
                    paramId = paramId,
                    segments = mutableListOf(seg),
                    lastTick = tick,
                    lastValue = clamped,
                )
            _activeWritingParams.value = activeGestures.keys.toSet()
        }
    }

    fun recordSample(
        paramId: String,
        normalizedValue: Float,
        fromMidi: Boolean = false,
    ) {
        if (!canCapture() || !normalizedValue.isFinite()) return
        val clamped = normalizedValue.coerceIn(0f, 1f)
        val tick = tickProvider().coerceAtLeast(0L)
        val (loopEnabled, loopStart, loopEnd) = loopRangeProvider()

        synchronized(lock) {
            var gesture = activeGestures[paramId]
            if (gesture == null) {
                AutomationParamCatalog.resolveNativeTarget(paramId)?.let { (tr, pi) ->
                    writeTouchSink(tr, pi, true)
                }
                val seg =
                    MutableSegment(
                        startTick = tick,
                        endTick = tick,
                        points = mutableListOf(AutomationPoint(paramId, tick, clamped)),
                    )
                gesture =
                    ActiveGesture(
                        paramId = paramId,
                        segments = mutableListOf(seg),
                        lastTick = tick,
                        lastValue = clamped,
                    )
                activeGestures[paramId] = gesture
                _activeWritingParams.value = activeGestures.keys.toSet()
            } else {
                val curSeg = gesture.segments.last()
                if (loopEnabled && loopEnd > loopStart && tick < gesture.lastTick) {
                    // Close outgoing segment cleanly at loopEnd with STEP so no diagonal wraps back.
                    curSeg.endTick = loopEnd
                    if (curSeg.points.lastOrNull()?.tick != loopEnd) {
                        curSeg.points.add(
                            AutomationPoint(
                                paramId = paramId,
                                tick = loopEnd,
                                value = gesture.lastValue,
                                curve = AutomationCurve.STEP,
                            ),
                        )
                    } else {
                        val lastIdx = curSeg.points.lastIndex
                        curSeg.points[lastIdx] = curSeg.points[lastIdx].copy(curve = AutomationCurve.STEP)
                    }
                    val nextSeg =
                        MutableSegment(
                            startTick = loopStart,
                            endTick = tick.coerceAtLeast(loopStart),
                            points = mutableListOf(AutomationPoint(paramId, tick.coerceAtLeast(loopStart), clamped)),
                        )
                    gesture.segments.add(nextSeg)
                } else {
                    curSeg.endTick = maxOf(curSeg.endTick, tick)
                    curSeg.points.add(AutomationPoint(paramId, tick, clamped))
                }
                gesture.lastTick = tick
                gesture.lastValue = clamped
            }

            if (fromMidi && idleCommitMs > 0L) {
                val scheduledGen = ++gesture.idleGeneration
                idleJobs.remove(paramId)?.cancel()
                idleJobs[paramId] =
                    scope.launch {
                        delay(idleCommitMs)
                        endGestureIfGenerationMatches(paramId, scheduledGen)
                    }
            }
        }
    }

    fun recordFm1EncoderStep(
        trackIndex: Int,
        role: Int,
        steps: Int,
        fromMidi: Boolean = false,
    ) {
        if (steps == 0 || !canCapture()) return
        val paramId = AutomationParamCatalog.fm1EncoderParamId(trackIndex, role)
        val next =
            encoderAccumulators.compute(paramId) { _, prev ->
                ((prev ?: 0.5f) + steps / 127.0f).coerceIn(0f, 1f)
            } ?: 0.5f
        recordSample(paramId, next, fromMidi = fromMidi)
    }

    fun endGesture(paramId: String) {
        val finished =
            synchronized(lock) {
                idleJobs.remove(paramId)?.cancel()
                val g = activeGestures.remove(paramId) ?: return@synchronized null
                _activeWritingParams.value = activeGestures.keys.toSet()
                AutomationParamCatalog.resolveNativeTarget(paramId)?.let { (tr, pi) ->
                    writeTouchSink(tr, pi, false)
                }
                g
            } ?: return

        commitGestures(listOf(finished))
    }

    private fun endGestureIfGenerationMatches(paramId: String, expectedGen: Long) {
        val finished =
            synchronized(lock) {
                val active = activeGestures[paramId] ?: return@synchronized null
                if (active.idleGeneration != expectedGen) return@synchronized null
                idleJobs.remove(paramId)
                activeGestures.remove(paramId)
                _activeWritingParams.value = activeGestures.keys.toSet()
                AutomationParamCatalog.resolveNativeTarget(paramId)?.let { (tr, pi) ->
                    writeTouchSink(tr, pi, false)
                }
                active
            } ?: return

        commitGestures(listOf(finished))
    }

    fun flushAll() {
        val all =
            synchronized(lock) {
                idleJobs.values.forEach { it.cancel() }
                idleJobs.clear()
                if (activeGestures.isEmpty()) return@synchronized emptyList()
                val copy = activeGestures.values.toList()
                activeGestures.clear()
                _activeWritingParams.value = emptySet()
                clearTouchesSink()
                copy
            }
        if (all.isNotEmpty()) {
            commitGestures(all)
        }
    }

    private fun commitGestures(gestures: List<ActiveGesture>) {
        if (gestures.isEmpty()) return
        sessionStore.commitEdit(StudioEditKind.TIMELINE, "Record Automation") { doc ->
            var updated = doc.timeline.arrangement.automation
            for (g in gestures) {
                val segs =
                    g.segments.map { s ->
                        AutomationLaneMath.AutomationSegment(s.startTick, s.endTick, s.points.toList())
                    }
                updated = AutomationLaneMath.mergeRecordedSegments(updated, g.paramId, segs)
            }
            doc.copy(
                timeline = doc.timeline.copy(
                    arrangement = doc.timeline.arrangement.copy(automation = updated),
                ),
            )
        }
        _lastRecordedParamId.value = gestures.last().paramId
    }
}

/**
 * App-wide hub delegating to the active [AutomationRecorder] (wired by [com.jujidaw.JujiDawApp]).
 * Safe no-op in isolated unit tests unless explicitly bound.
 */
object AutomationRecorderHub {
    @Volatile
    var instance: AutomationRecorder? = null

    private val fallbackWriteArmed = MutableStateFlow(true)
    private val fallbackActiveParams = MutableStateFlow<Set<String>>(emptySet())
    private val fallbackLastRecorded = MutableStateFlow<String?>(null)

    val writeArmed: StateFlow<Boolean>
        get() = instance?.writeArmed ?: fallbackWriteArmed

    val activeWritingParams: StateFlow<Set<String>>
        get() = instance?.activeWritingParams ?: fallbackActiveParams

    val lastRecordedParamId: StateFlow<String?>
        get() = instance?.lastRecordedParamId ?: fallbackLastRecorded

    fun setWriteArmed(armed: Boolean) {
        instance?.setWriteArmed(armed) ?: run { fallbackWriteArmed.value = armed }
    }

    fun toggleWriteArmed() {
        instance?.toggleWriteArmed() ?: run { fallbackWriteArmed.value = !fallbackWriteArmed.value }
    }

    fun beginGesture(paramId: String, initialValue: Float) {
        instance?.beginGesture(paramId, initialValue)
    }

    fun recordSample(paramId: String, normalizedValue: Float, fromMidi: Boolean = false) {
        instance?.recordSample(paramId, normalizedValue, fromMidi)
    }

    fun recordFm1EncoderStep(trackIndex: Int, role: Int, steps: Int, fromMidi: Boolean = false) {
        instance?.recordFm1EncoderStep(trackIndex, role, steps, fromMidi)
    }

    fun endGesture(paramId: String) {
        instance?.endGesture(paramId)
    }

    fun flushAll() {
        instance?.flushAll()
    }
}
