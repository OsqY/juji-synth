package com.jujidaw.engine

import com.jujidaw.audio.SynthEngine
import com.jujidaw.model.NoteEvent
import com.jujidaw.model.Pattern
import com.jujidaw.model.TICKS_PER_STEP
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.NotePerformanceEvent
import com.jujidaw.project.NotePerformanceEventBus
import com.jujidaw.project.PadPerformanceEvent
import com.jujidaw.project.PadPerformanceEventBus
import com.jujidaw.project.PatternSelectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RecordedTake(
    val pattern: Pattern,
    val clipStartTick: Long,
    val targetTrack: Int,
    val preferPianoRoll: Boolean,
    val takeId: Long = System.nanoTime(),
)

/**
 * Pure state machine capturing live melodic Keys/MIDI notes and Pad hits into a bar-aligned
 * canonical [Pattern], flushing any held notes cleanly when recording stops.
 */
internal class LivePatternRecorderSession(
    val originTick: Long,
    val targetTrack: Int,
) {
    private data class OpenMelodicNote(
        val startTick: Long,
        val velocity: Float,
        val trackIndex: Int,
    )

    private data class OpenPadHit(
        val startTick: Long,
        val velocity: Float,
        val padIndex: Int,
    )

    private val openMelodic = linkedMapOf<Pair<Int, Int>, OpenMelodicNote>()
    private val openPads = linkedMapOf<Int, OpenPadHit>()
    private val completedNotes = mutableListOf<NoteEvent>()
    private var melodicCount = 0
    private var padCount = 0

    @Synchronized
    fun onMelodicNoteOn(
        note: Int,
        velocity: Int,
        trackIndex: Int,
        currentTick: Long,
    ) {
        val safeNote = note.coerceIn(0, 127)
        val safeTrack = trackIndex.coerceIn(0, 15)
        val relStart = (currentTick - originTick).coerceAtLeast(0L)
        val key = safeNote to safeTrack
        // Close any overlapping instance cleanly before opening the new note.
        openMelodic.remove(key)?.let { prev ->
            appendMelodicNote(safeNote, prev, relStart)
        }
        openMelodic[key] =
            OpenMelodicNote(
                startTick = relStart,
                velocity = (velocity.coerceIn(1, 127) / 127f).coerceIn(0f, 1f),
                trackIndex = safeTrack,
            )
    }

    @Synchronized
    fun onMelodicNoteOff(
        note: Int,
        trackIndex: Int,
        currentTick: Long,
    ) {
        val safeNote = note.coerceIn(0, 127)
        val safeTrack = trackIndex.coerceIn(0, 15)
        val relEnd = (currentTick - originTick).coerceAtLeast(0L)
        val prev = openMelodic.remove(safeNote to safeTrack) ?: return
        appendMelodicNote(safeNote, prev, relEnd)
    }

    @Synchronized
    fun onPadHitOn(
        padIndex: Int,
        velocity: Int,
        currentTick: Long,
    ) {
        val safePad = padIndex.coerceIn(0, 31)
        val relStart = (currentTick - originTick).coerceAtLeast(0L)
        openPads.remove(safePad)?.let { prev ->
            appendPadNote(prev, relStart)
        }
        openPads[safePad] =
            OpenPadHit(
                startTick = relStart,
                velocity = (velocity.coerceIn(1, 127) / 127f).coerceIn(0f, 1f),
                padIndex = safePad,
            )
    }

    @Synchronized
    fun onPadHitOff(
        padIndex: Int,
        currentTick: Long,
    ) {
        val safePad = padIndex.coerceIn(0, 31)
        val relEnd = (currentTick - originTick).coerceAtLeast(0L)
        val prev = openPads.remove(safePad) ?: return
        appendPadNote(prev, relEnd)
    }

    @Synchronized
    fun finish(
        endTick: Long,
        existingPatterns: List<Pattern>,
        preferredPatternId: Int,
    ): RecordedTake? {
        val relEnd = (endTick - originTick).coerceAtLeast(1L)
        val remainingMelodic = openMelodic.entries.toList()
        openMelodic.clear()
        remainingMelodic.forEach { (key, open) ->
            appendMelodicNote(key.first, open, relEnd)
        }
        val remainingPads = openPads.values.toList()
        openPads.clear()
        remainingPads.forEach { open ->
            appendPadNote(open, relEnd)
        }

        if (completedNotes.isEmpty()) return null

        val sorted = completedNotes.sortedBy { it.startTick }
        val maxEndTick = sorted.maxOf { it.startTick + it.durationTicks }
        val stepsNeeded = ((maxEndTick + TICKS_PER_STEP - 1) / TICKS_PER_STEP).toInt().coerceAtLeast(1)
        val barRoundedSteps = (((stepsNeeded + 15) / 16) * 16).coerceIn(16, 64)
        val patternLengthTicks = barRoundedSteps * TICKS_PER_STEP.toLong()
        val boundedNotes =
            sorted.mapNotNull { note ->
                if (note.startTick >= patternLengthTicks) {
                    null
                } else {
                    val clampedDuration =
                        note.durationTicks.coerceAtMost(patternLengthTicks - note.startTick)
                    if (clampedDuration > 0L) note.copy(durationTicks = clampedDuration) else null
                }
            }
        if (boundedNotes.isEmpty()) return null

        val patternSlot = selectTargetPatternId(existingPatterns, preferredPatternId)
        val pattern =
            Pattern(
                id = patternSlot,
                name = "Rec ${patternSlot + 1}",
                trackIndex = targetTrack.coerceIn(0, 15),
                lengthSteps = barRoundedSteps,
                lengthTicks = patternLengthTicks,
                notes = boundedNotes,
            )
        return RecordedTake(
            pattern = pattern,
            clipStartTick = originTick.coerceAtLeast(0L),
            targetTrack = targetTrack.coerceIn(0, 15),
            preferPianoRoll = melodicCount >= padCount && melodicCount > 0,
        )
    }

    private fun appendMelodicNote(
        midiNote: Int,
        open: OpenMelodicNote,
        relEnd: Long,
    ) {
        val minDur = (TICKS_PER_STEP / 4L).coerceAtLeast(1L)
        val duration = (relEnd - open.startTick).coerceAtLeast(minDur)
        completedNotes +=
            NoteEvent(
                note = midiNote,
                velocity = open.velocity,
                startTick = open.startTick,
                durationTicks = duration,
                trackIndex = open.trackIndex,
                padIndex = -1,
                isMelodic = true,
            )
        melodicCount++
    }

    private fun appendPadNote(
        open: OpenPadHit,
        relEnd: Long,
    ) {
        val minDur = (TICKS_PER_STEP / 4L).coerceAtLeast(1L)
        val duration = (relEnd - open.startTick).coerceAtLeast(minDur)
        completedNotes +=
            NoteEvent(
                note = 60,
                velocity = open.velocity,
                startTick = open.startTick,
                durationTicks = duration,
                trackIndex = open.padIndex % 16,
                padIndex = open.padIndex,
                isMelodic = false,
            )
        padCount++
    }

    private fun selectTargetPatternId(
        existingPatterns: List<Pattern>,
        preferredPatternId: Int,
    ): Int {
        val safePreferred = preferredPatternId.coerceIn(0, 15)
        val byId = existingPatterns.associateBy { it.id }
        val preferred = byId[safePreferred]
        if (preferred == null || preferred.notes.isEmpty()) return safePreferred
        val firstEmpty = (0..15).firstOrNull { id -> byId[id]?.notes.isNullOrEmpty() }
        return firstEmpty ?: safePreferred
    }
}

/**
 * App-scoped coordinator wiring Create performance events ([NotePerformanceEventBus] and
 * [PadPerformanceEventBus]) to editable [Pattern]s + atomic Timeline clip commits.
 */
object LivePatternRecorder {
    private val lock = Any()
    private val recorderScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeSession: LivePatternRecorderSession? = null
    private var collectJob: Job? = null
    private var countInJob: Job? = null
    private var countInGeneration: Long = 0L

    private val _isRecordingActive = MutableStateFlow(false)
    val isRecordingActive: StateFlow<Boolean> = _isRecordingActive.asStateFlow()

    private val _countInBeat = MutableStateFlow<Int?>(null)
    val countInBeat: StateFlow<Int?> = _countInBeat.asStateFlow()

    private val pendingTimelineTakes = ArrayDeque<RecordedTake>()
    private val _completedTakes = MutableSharedFlow<RecordedTake>(extraBufferCapacity = 8)
    val completedTakes: SharedFlow<RecordedTake> = _completedTakes.asSharedFlow()

    private fun safePlayheadSample(): Long =
        if (SynthEngine.isLoaded) SynthEngine.getPlayheadSample() else 0L

    fun drainPendingTakes(): List<RecordedTake> =
        synchronized(lock) {
            val drained = pendingTimelineTakes.toList()
            pendingTimelineTakes.clear()
            drained
        }

    fun consumePendingTake(take: RecordedTake): Boolean =
        synchronized(lock) {
            val idx = pendingTimelineTakes.indexOfFirst { it.takeId == take.takeId }
            if (idx >= 0) {
                pendingTimelineTakes.removeAt(idx)
                true
            } else {
                false
            }
        }

    fun start(
        transportController: TransportController,
        countInBars: Int = 0,
        scopeOverride: CoroutineScope? = null,
        onRecordingArmed: () -> Unit = {},
    ) {
        val hostScope = scopeOverride ?: recorderScope
        cancelCountIn()
        if (countInBars > 0 && !transportController.transportState.playing) {
            val token: Long
            val job: Job
            val beatsPerBar = transportController.transportState.timeSignature.numerator.coerceIn(1, 12)
            synchronized(lock) {
                token = ++countInGeneration
                job =
                    hostScope.launch {
                        try {
                            val bpm = transportController.transportState.tempoBpm.coerceAtLeast(20f)
                            val beatDelayMs = (60_000.0 / bpm).toLong().coerceIn(150L, 3000L)
                            for (beat in 1..(beatsPerBar * countInBars)) {
                                val cancelled = synchronized(lock) { countInGeneration != token }
                                if (!isActive || cancelled) return@launch
                                _countInBeat.value = ((beat - 1) % beatsPerBar) + 1
                                delay(beatDelayMs)
                            }
                            val shouldStart = synchronized(lock) {
                                _countInBeat.value = null
                                isActive && countInGeneration == token
                            }
                            if (shouldStart) {
                                beginCapture(hostScope, transportController)
                                onRecordingArmed()
                            }
                        } finally {
                            synchronized(lock) {
                                if (countInGeneration == token) {
                                    _countInBeat.value = null
                                    countInJob = null
                                }
                            }
                        }
                    }
                countInJob = job
            }
        } else {
            beginCapture(hostScope, transportController)
            onRecordingArmed()
        }
    }

    fun cancelCountIn() {
        val jobToCancel =
            synchronized(lock) {
                countInGeneration++
                _countInBeat.value = null
                val j = countInJob
                countInJob = null
                j
            }
        jobToCancel?.cancel()
    }

    private fun beginCapture(
        hostScope: CoroutineScope,
        transportController: TransportController,
    ) {
        synchronized(lock) {
            if (!transportController.transportState.playing) {
                transportController.play()
            }
            transportController.setRecording(true)
            val state = transportController.transportState
            val originSample = safePlayheadSample()
            val originTick = transportController.sampleToTick(originSample, state.tempoBpm).coerceAtLeast(0L)
            val session =
                LivePatternRecorderSession(
                    originTick = originTick,
                    targetTrack = ActiveTrackStore.activeTrack.value,
                )
            activeSession = session
            _isRecordingActive.value = true
            collectJob?.cancel()
            collectJob =
                hostScope.launch {
                    launch {
                        NotePerformanceEventBus.events.collect { ev ->
                            val tick =
                                transportController.sampleToTick(
                                    ev.sampleTime,
                                    transportController.transportState.tempoBpm,
                                )
                            when (ev) {
                                is NotePerformanceEvent.On ->
                                    session.onMelodicNoteOn(ev.note, ev.velocity, ev.trackIndex, tick)
                                is NotePerformanceEvent.Off ->
                                    session.onMelodicNoteOff(ev.note, ev.trackIndex, tick)
                            }
                        }
                    }
                    launch {
                        PadPerformanceEventBus.events.collect { ev ->
                            val tick =
                                transportController.sampleToTick(
                                    ev.sampleTime,
                                    transportController.transportState.tempoBpm,
                                )
                            when (ev) {
                                is PadPerformanceEvent.On -> session.onPadHitOn(ev.padIndex, ev.velocity, tick)
                                is PadPerformanceEvent.Off -> session.onPadHitOff(ev.padIndex, tick)
                            }
                        }
                    }
                }
        }
    }

    fun stopAndCommit(transportController: TransportController): RecordedTake? {
        cancelCountIn()
        val session =
            synchronized(lock) {
                collectJob?.cancel()
                collectJob = null
                val s = activeSession
                activeSession = null
                _isRecordingActive.value = false
                s
            } ?: return null

        val endSample = safePlayheadSample()
        val endTick =
            transportController.sampleToTick(
                endSample,
                transportController.transportState.tempoBpm,
            )
        val take =
            session.finish(
                endTick = endTick,
                existingPatterns = transportController.patterns,
                preferredPatternId = PatternSelectionStore.selectedPattern.value,
            ) ?: return null

        val byId = transportController.patterns.associateBy { it.id }.toMutableMap()
        byId[take.pattern.id] = take.pattern
        val updated =
            (0..15).map { id -> byId[id] ?: Pattern(id = id) } +
                transportController.patterns.filter { it.id !in 0..15 }
        transportController.loadPatterns(updated)
        PatternSelectionStore.select(take.pattern.id)

        synchronized(lock) {
            pendingTimelineTakes.addLast(take)
        }
        _completedTakes.tryEmit(take)
        return take
    }

    fun reset() {
        cancelCountIn()
        synchronized(lock) {
            collectJob?.cancel()
            collectJob = null
            activeSession = null
            pendingTimelineTakes.clear()
        }
        _isRecordingActive.value = false
    }
}
