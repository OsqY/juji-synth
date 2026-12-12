package com.jujidaw.project

import com.jujidaw.model.Arrangement
import com.jujidaw.model.SynthState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe controller for [StudioSessionDocument], derived slice [StateFlow]s,
 * gesture-coalesced [StudioEditHistory], and lock-free [StudioEngineSync] dispatch.
 */
class StudioSessionController(
    initialDocument: StudioSessionDocument = StudioSessionDocument(),
    historyCapacity: Int = 100,
    private val engineSync: StudioEngineSync = NoOpStudioEngineSync,
) {
    private data class OpenGesture(
        val key: String,
        val kind: StudioEditKind,
        val label: String,
        val before: StudioSessionDocument,
    )

    private val lock = Any()
    private val history = StudioEditHistory(capacity = historyCapacity)
    private var openGesture: OpenGesture? = null
    private val syncDepth = ThreadLocal.withInitial { 0 }

    val isApplyingEngineSync: Boolean
        get() = syncDepth.get() > 0

    private val _document = MutableStateFlow(initialDocument)
    val document: StateFlow<StudioSessionDocument> = _document.asStateFlow()

    private val _activeTrack = MutableStateFlow(initialDocument.activeTrack)
    val activeTrack: StateFlow<Int> = _activeTrack.asStateFlow()

    private val _preferTrackTarget = MutableStateFlow(initialDocument.preferTrackTarget)
    val preferTrackTarget: StateFlow<Boolean> = _preferTrackTarget.asStateFlow()

    private val _mixer = MutableStateFlow(initialDocument.mixer)
    val mixer: StateFlow<MixerState> = _mixer.asStateFlow()

    private val _pads = MutableStateFlow(initialDocument.pads)
    val pads: StateFlow<List<PadSettings>> = _pads.asStateFlow()

    private val _padSynthStates = MutableStateFlow(initialDocument.padSynthStates)
    val padSynthStates: StateFlow<Map<Int, SynthState>> = _padSynthStates.asStateFlow()

    private val _trackSynthStates = MutableStateFlow(initialDocument.trackSynthStates)
    val trackSynthStates: StateFlow<Map<Int, SynthState>> = _trackSynthStates.asStateFlow()

    private val _trackFeluccaInstruments = MutableStateFlow(initialDocument.trackFeluccaInstruments)
    val trackFeluccaInstruments: StateFlow<Map<Int, TrackInstrumentKind>> =
        _trackFeluccaInstruments.asStateFlow()

    private val _trackFeluccaStates = MutableStateFlow(initialDocument.trackFeluccaStates)
    val trackFeluccaStates: StateFlow<Map<Int, FeluccaTrackState>> = _trackFeluccaStates.asStateFlow()

    private val _padFeluccaStates = MutableStateFlow(initialDocument.padFeluccaStates)
    val padFeluccaStates: StateFlow<Map<Int, FeluccaTrackState>> = _padFeluccaStates.asStateFlow()

    private val _timeline = MutableStateFlow(initialDocument.timeline)
    val timeline: StateFlow<TimelineDocumentState> = _timeline.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    val undoCount: Int
        get() = synchronized(lock) { history.undoCount }

    val redoCount: Int
        get() = synchronized(lock) { history.redoCount }

    fun snapshot(): StudioSessionDocument = _document.value

    /**
     * Mutate the document silently without recording an undo/redo entry or dispatching
     * [StudioEngineSync]. Used by hardware MIDI CC streams and legacy store mirrors.
     */
    fun mutateSilent(
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ): Pair<StudioSessionDocument, StudioSessionDocument> {
        synchronized(lock) {
            val before = _document.value
            val after = transform(before)
            if (before != after) {
                applyDocumentLocked(before, after)
            }
            return before to after
        }
    }

    /**
     * Apply a discrete edit and record one [StudioEditCommand] in [StudioEditHistory].
     * Any open gesture is auto-committed first.
     */
    fun commitEdit(
        kind: StudioEditKind,
        label: String,
        syncEngine: Boolean = false,
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ): Boolean {
        val transition: Pair<StudioSessionDocument, StudioSessionDocument>? =
            synchronized(lock) {
                commitOpenGestureLocked()
                val before = _document.value
                val after = transform(before)
                if (before == after) {
                    null
                } else {
                    applyDocumentLocked(before, after)
                    history.record(createStudioEditCommand(kind, label, before, after))
                    updateHistoryFlagsLocked()
                    before to after
                }
            }
        if (transition != null && syncEngine) {
            dispatchEngineSync(transition.first, transition.second)
        }
        return transition != null
    }

    /**
     * Record a command whose [after] state was already prepared externally (e.g. TimelineViewModel).
     */
    fun recordExternalEdit(
        kind: StudioEditKind,
        label: String,
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    ): Boolean {
        if (before == after) return false
        synchronized(lock) {
            commitOpenGestureLocked()
            val current = _document.value
            if (current != after) {
                applyDocumentLocked(current, after)
            }
            val recorded = history.record(createStudioEditCommand(kind, label, before, after))
            updateHistoryFlagsLocked()
            return recorded
        }
    }

    fun beginGesture(
        key: String,
        kind: StudioEditKind,
        label: String,
    ) {
        synchronized(lock) {
            val existing = openGesture
            if (existing != null && existing.key == key) return
            if (existing != null) {
                commitOpenGestureLocked()
            }
            openGesture = OpenGesture(key = key, kind = kind, label = label, before = _document.value)
        }
    }

    fun updateGesture(
        key: String,
        kind: StudioEditKind,
        label: String,
        syncEngine: Boolean = false,
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ) {
        val transition: Pair<StudioSessionDocument, StudioSessionDocument>? =
            synchronized(lock) {
                val existing = openGesture
                if (existing != null && existing.key != key) {
                    commitOpenGestureLocked()
                }
                if (openGesture == null) {
                    openGesture = OpenGesture(key = key, kind = kind, label = label, before = _document.value)
                }
                val prev = _document.value
                val next = transform(prev)
                if (prev == next) {
                    null
                } else {
                    applyDocumentLocked(prev, next)
                    prev to next
                }
            }
        if (transition != null && syncEngine) {
            dispatchEngineSync(transition.first, transition.second)
        }
    }

    fun commitGesture(key: String): Boolean {
        synchronized(lock) {
            val existing = openGesture ?: return false
            if (existing.key != key) return false
            openGesture = null
            val current = _document.value
            val recorded =
                if (existing.before != current) {
                    history.record(
                        createStudioEditCommand(
                            kind = existing.kind,
                            label = existing.label,
                            before = existing.before,
                            after = current,
                        ),
                    )
                } else {
                    false
                }
            updateHistoryFlagsLocked()
            return recorded
        }
    }

    fun cancelGesture(
        key: String,
        revert: Boolean = false,
    ) {
        val revertTransition: Pair<StudioSessionDocument, StudioSessionDocument>? =
            synchronized(lock) {
                val existing = openGesture ?: return
                if (existing.key != key) return
                openGesture = null
                if (revert && _document.value != existing.before) {
                    val current = _document.value
                    applyDocumentLocked(current, existing.before)
                    current to existing.before
                } else {
                    null
                }
            }
        if (revertTransition != null) {
            dispatchEngineSync(revertTransition.first, revertTransition.second)
        }
    }

    fun undo(): StudioEditCommand? {
        val result: Triple<StudioEditCommand, StudioSessionDocument, StudioSessionDocument>? =
            synchronized(lock) {
                commitOpenGestureLocked()
                val command = history.undo() ?: return@synchronized null
                val current = _document.value
                applyDocumentLocked(current, command.before)
                updateHistoryFlagsLocked()
                Triple(command, current, command.before)
            }
        if (result != null) {
            dispatchEngineSync(result.second, result.third)
        }
        return result?.first
    }

    fun redo(): StudioEditCommand? {
        val result: Triple<StudioEditCommand, StudioSessionDocument, StudioSessionDocument>? =
            synchronized(lock) {
                commitOpenGestureLocked()
                val command = history.redo() ?: return@synchronized null
                val current = _document.value
                applyDocumentLocked(current, command.after)
                updateHistoryFlagsLocked()
                Triple(command, current, command.after)
            }
        if (result != null) {
            dispatchEngineSync(result.second, result.third)
        }
        return result?.first
    }

    fun replaceDocument(
        document: StudioSessionDocument,
        clearHistory: Boolean = true,
    ) {
        synchronized(lock) {
            openGesture = null
            val current = _document.value
            applyDocumentLocked(current, document)
            if (clearHistory) {
                history.clear()
            }
            updateHistoryFlagsLocked()
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            openGesture = null
            history.clear()
            updateHistoryFlagsLocked()
        }
    }

    private fun commitOpenGestureLocked() {
        val existing = openGesture ?: return
        openGesture = null
        val current = _document.value
        if (existing.before != current) {
            history.record(
                createStudioEditCommand(
                    kind = existing.kind,
                    label = existing.label,
                    before = existing.before,
                    after = current,
                ),
            )
            updateHistoryFlagsLocked()
        }
    }

    private fun applyDocumentLocked(
        previous: StudioSessionDocument,
        next: StudioSessionDocument,
    ) {
        _document.value = next
        if (previous.activeTrack != next.activeTrack) _activeTrack.value = next.activeTrack
        if (previous.preferTrackTarget != next.preferTrackTarget) _preferTrackTarget.value = next.preferTrackTarget
        if (previous.mixer != next.mixer) _mixer.value = next.mixer
        if (previous.pads != next.pads) _pads.value = next.pads
        if (previous.padSynthStates != next.padSynthStates) _padSynthStates.value = next.padSynthStates
        if (previous.trackSynthStates != next.trackSynthStates) _trackSynthStates.value = next.trackSynthStates
        if (previous.trackFeluccaInstruments != next.trackFeluccaInstruments) {
            _trackFeluccaInstruments.value = next.trackFeluccaInstruments
        }
        if (previous.trackFeluccaStates != next.trackFeluccaStates) {
            _trackFeluccaStates.value = next.trackFeluccaStates
        }
        if (previous.padFeluccaStates != next.padFeluccaStates) {
            _padFeluccaStates.value = next.padFeluccaStates
        }
        if (previous.timeline != next.timeline) _timeline.value = next.timeline
    }

    private fun updateHistoryFlagsLocked() {
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
    }

    private fun dispatchEngineSync(
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    ) {
        syncDepth.set(syncDepth.get() + 1)
        try {
            engineSync.onDocumentTransition(before, after)
        } finally {
            syncDepth.set((syncDepth.get() - 1).coerceAtLeast(0))
        }
    }
}

/**
 * Process-wide singleton facade over [StudioSessionController].
 */
object StudioSessionStore {
    private val nativeSync = NativeStudioEngineSync()
    val controller = StudioSessionController(engineSync = nativeSync)

    val isApplyingEngineSync: Boolean get() = controller.isApplyingEngineSync
    val document: StateFlow<StudioSessionDocument> get() = controller.document
    val activeTrack: StateFlow<Int> get() = controller.activeTrack
    val preferTrackTarget: StateFlow<Boolean> get() = controller.preferTrackTarget
    val mixer: StateFlow<MixerState> get() = controller.mixer
    val pads: StateFlow<List<PadSettings>> get() = controller.pads
    val padSynthStates: StateFlow<Map<Int, SynthState>> get() = controller.padSynthStates
    val trackSynthStates: StateFlow<Map<Int, SynthState>> get() = controller.trackSynthStates
    val trackFeluccaInstruments: StateFlow<Map<Int, TrackInstrumentKind>> get() = controller.trackFeluccaInstruments
    val trackFeluccaStates: StateFlow<Map<Int, FeluccaTrackState>> get() = controller.trackFeluccaStates
    val padFeluccaStates: StateFlow<Map<Int, FeluccaTrackState>> get() = controller.padFeluccaStates
    val timeline: StateFlow<TimelineDocumentState> get() = controller.timeline
    val canUndo: StateFlow<Boolean> get() = controller.canUndo
    val canRedo: StateFlow<Boolean> get() = controller.canRedo

    fun registerTimelineSync(handler: (previous: Arrangement, next: Arrangement) -> Unit) {
        nativeSync.timelineSyncHandler = handler
    }

    fun snapshot(): StudioSessionDocument = controller.snapshot()

    fun mutateSilent(
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ): Pair<StudioSessionDocument, StudioSessionDocument> = controller.mutateSilent(transform)

    fun commitEdit(
        kind: StudioEditKind,
        label: String,
        syncEngine: Boolean = false,
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ): Boolean = controller.commitEdit(kind, label, syncEngine, transform)

    fun recordExternalEdit(
        kind: StudioEditKind,
        label: String,
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    ): Boolean = controller.recordExternalEdit(kind, label, before, after)

    fun beginGesture(
        key: String,
        kind: StudioEditKind,
        label: String,
    ) = controller.beginGesture(key, kind, label)

    fun updateGesture(
        key: String,
        kind: StudioEditKind,
        label: String,
        syncEngine: Boolean = false,
        transform: (StudioSessionDocument) -> StudioSessionDocument,
    ) = controller.updateGesture(key, kind, label, syncEngine, transform)

    fun commitGesture(key: String): Boolean = controller.commitGesture(key)

    fun cancelGesture(
        key: String,
        revert: Boolean = false,
    ) = controller.cancelGesture(key, revert)

    fun undo(): StudioEditCommand? = controller.undo()

    fun redo(): StudioEditCommand? = controller.redo()

    fun replaceDocument(
        document: StudioSessionDocument,
        clearHistory: Boolean = true,
    ) = controller.replaceDocument(document, clearHistory)

    fun clearHistory() = controller.clearHistory()
}
