package com.jujidaw.midi

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.data.CHANNEL_PRESSURE_VIRTUAL_CC
import com.jujidaw.data.MIDI_BANK_FELUCCA
import com.jujidaw.data.MIDI_BANK_GLOBAL
import com.jujidaw.data.MIDI_BANK_SUBTRACTIVE
import com.jujidaw.data.MidiMapping
import com.jujidaw.data.MidiMappingRepository
import com.jujidaw.data.PITCH_BEND_VIRTUAL_CC
import com.jujidaw.data.formatMidiInputBadge
import com.jujidaw.data.midiBankForTarget
import com.jujidaw.model.MidiTarget
import com.jujidaw.model.ParamIds
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.MixerSessionStore
import com.jujidaw.project.NotePerformanceEventBus
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadPerformanceEventBus
import com.jujidaw.project.ResolvedNoteDestination
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.project.TrackSynthSessionStore
import com.jujidaw.project.resolveNoteDestination
import com.jujidaw.ui.keyboard.KeyboardTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Converts 0–1 normalized MIDI CC sweeps into discrete signed encoder steps (`stepSize = 2`
 * raw MIDI units per detent) without jumping on initial learn capture.
 */
internal class Fm1EncoderDeltaTracker(
    private val stepSize: Int = 2,
) {
    private data class Key(
        val moduleId: String,
        val role: Int,
        val ccNumber: Int,
        val channel: Int,
    )

    private data class State(var lastRaw: Int, var remainder: Int = 0)

    private val lock = Any()
    private val states = HashMap<Key, State>()

    fun prime(
        moduleId: String,
        role: Int,
        ccNumber: Int,
        normalizedValue: Float,
        channel: Int = 0,
    ) {
        if (!normalizedValue.isFinite()) return
        val raw = (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
        synchronized(lock) {
            states[Key(moduleId, role, ccNumber, channel)] = State(lastRaw = raw, remainder = 0)
        }
    }

    fun consumeSteps(
        moduleId: String,
        role: Int,
        ccNumber: Int,
        normalizedValue: Float,
        channel: Int = 0,
    ): Int {
        if (!normalizedValue.isFinite()) return 0
        val raw = (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
        synchronized(lock) {
            val key = Key(moduleId, role, ccNumber, channel)
            val prev = states[key]
            if (prev == null) {
                states[key] = State(lastRaw = raw, remainder = 0)
                return 0
            }
            val accum = prev.remainder + (raw - prev.lastRaw)
            prev.lastRaw = raw
            val safeStep = stepSize.coerceAtLeast(1)
            val steps = accum / safeStep
            prev.remainder = accum % safeStep
            return steps
        }
    }

    fun clearModule(moduleId: String? = null) {
        synchronized(lock) {
            if (moduleId == null) {
                states.clear()
            } else {
                states.keys.removeAll { it.moduleId == moduleId }
            }
        }
    }
}

/**
 * Central MIDI router — receives note/CC/pitch-bend events from [MidiController]
 * and dispatches them to the correct engine call based on the active
 * [keyboardTarget], active engine bank ([activeEngineBankId]), and the
 * app-wide persisted banked [mappings].
 *
 * ### Per-engine mapping banks
 * Each engine (`subtractive`, `felucca`, `jiant`, `fimba`, `x0x`, `hortator`, `dxsloop`)
 * owns its own independent CC bank stored app-wide in [MidiMappingRepository], plus a
 * `"global"` Mixer/FX bank consulted when the active engine bank has no claim on a CC.
 *
 * ### Learn mode
 * Call [startLearn] with a [MidiTarget] to capture the next incoming CC.
 * When captured the mapping is persisted into that target's engine bank and [onLearnCaptured] fires.
 *
 * ### Thread safety
 * All public methods are safe to call from any thread.  State-flow emissions
 * happen on the caller's thread; persistence kicks off on [Dispatchers.IO].
 */
class MidiRouter(
    private val mappingStore: MidiMappingRepository,
    private val activeTrackProvider: () -> Int = { ActiveTrackStore.activeTrack.value },
    private val trackSourceProvider: (Int) -> TrackSoundSource = TrackInstrumentRegistry::sourceForTrack,
    private val trackCcSender: (Int, Int, Float) -> Boolean = TrackInstrumentRegistry::sendTrackCc,
    private val moduleCcSender: (String, Int, Int, Float) -> Boolean = TrackInstrumentRegistry::sendModuleCc,
    private val pitchBendSender: (Int, Float) -> Boolean = TrackInstrumentRegistry::pitchBend,
    private val programChangeSender: (Int, Int) -> Boolean = TrackInstrumentRegistry::programChange,
    private val fm1EncoderTurner: (String, Int, Int) -> Boolean = Fm1NativeBridge::turnEncoder,
    private val fm1ButtonSetter: (String, Int, Boolean) -> Boolean = Fm1NativeBridge::setMidiButtonPressed,
    private val noteOnHook: ((trackIndex: Int, note: Int, velocity: Int) -> Boolean)? = null,
    private val noteOffHook: ((trackIndex: Int, note: Int) -> Boolean)? = null,
    private val clockTimeMs: () -> Long = { System.currentTimeMillis() },
    private val pulseDurationMs: Long = 40L,
) {
    // ── scope ──────────────────────────────────────────────────────────────
    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val pulseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ── Keyboard target & active engine focus ──────────────────────────────

    /** Current note-routing target.  Set by [KeyboardViewModel] on change. */
    @Volatile
    var keyboardTarget: KeyboardTarget = KeyboardTarget.Synth

    /** Optional explicit FM-1 engine focus (e.g. while browsing a box in `Create -> Boxes`). */
    @Volatile
    var focusedModuleBankId: String? = null
        set(value) {
            val prevBank = activeEngineBankId()
            field = value
            val nextBank = activeEngineBankId()
            if (prevBank != nextBank) {
                releaseHeldMidiButtons(prevBank)
            }
        }

    /** Optional track index paired with [focusedModuleBankId] for pass-through CC/PC/PB. */
    @Volatile
    var focusedTrackIndex: Int? = null

    private val activeNoteDestinations = ConcurrentHashMap<Pair<Int, Int>, ResolvedNoteDestination>()
    private val activeNoteButtonTargets = ConcurrentHashMap<Pair<Int, Int>, MidiTarget.Fm1ButtonTarget>()
    private val encoderDeltaTracker = Fm1EncoderDeltaTracker()
    private val heldButtonsLock = Any()
    private val heldMidiButtons = HashSet<MidiTarget.Fm1ButtonTarget>()
    private data class ContinuousInputKey(
        val ccNumber: Int,
        val channel: Int,
    )

    private data class LearnSettlingSnapshot(
        val key: ContinuousInputKey,
        val baselineRaw: Int,
        val atMs: Long,
    )

    private data class ButtonNoteLearnSnapshot(
        val channel: Int,
        val note: Int,
        val atMs: Long,
    )

    private data class ButtonCcLearnSnapshot(
        val channel: Int,
        val ccNumber: Int,
        val wasHigh: Boolean,
        val atMs: Long,
    )

    private val activePulseTokens = HashMap<MidiTarget.Fm1ButtonTarget, Long>()
    private val activePulseJobs = HashMap<MidiTarget.Fm1ButtonTarget, Job>()
    private val nextPulseToken = AtomicLong(0L)
    private val lastDispatchedBank = AtomicReference<String?>(null)
    private val lastContinuousLearn = AtomicReference<LearnSettlingSnapshot?>(null)
    private val lastButtonNoteLearn = AtomicReference<ButtonNoteLearnSnapshot?>(null)
    private val lastButtonCcLearn = AtomicReference<ButtonCcLearnSnapshot?>(null)
    private val liveContinuousRaw = ConcurrentHashMap<ContinuousInputKey, Pair<Int, Long>>()
    private val learnArmBaselineRaw = ConcurrentHashMap<ContinuousInputKey, Int>()
    private val learnArmAtMs = AtomicLong(0L)
    private val activeLearnSessionModules = ConcurrentHashMap.newKeySet<String>()

    // ── Mappings ───────────────────────────────────────────────────────────
    private val mappingsLock = Any()
    private val mutationEpoch = AtomicLong(0L)
    private var initialLoadCompleted = false
    private var replacedBeforeLoad = false
    private val clearedBanksBeforeLoad = HashSet<String>()
    private val removedTargetsBeforeLoad = HashSet<MidiTarget>()
    private val _mappings = MutableStateFlow<List<MidiMapping>>(emptyList())

    /** Reactive stream of all active app-wide MIDI CC→target mappings across all engine banks. */
    val mappings: StateFlow<List<MidiMapping>> = _mappings.asStateFlow()

    private val _lastIncomingMidiEvent = MutableStateFlow<String?>(null)

    /** Human-readable description of the most recent incoming MIDI control/trigger message for live UI feedback. */
    val lastIncomingMidiEvent: StateFlow<String?> = _lastIncomingMidiEvent.asStateFlow()

    // ── Learn mode ─────────────────────────────────────────────────────────
    private val _learnTarget = AtomicReference<MidiTarget?>(null)
    private val _learnTargetFlow = MutableStateFlow<MidiTarget?>(null)

    /** Reactive stream of the currently armed MIDI Learn target (`null` when idle). */
    val learnTargetFlow: StateFlow<MidiTarget?> = _learnTargetFlow.asStateFlow()

    /** Whether the router is waiting for the next CC to capture. */
    val isLearning: Boolean get() = _learnTarget.get() != null

    /** The target that will be assigned to the next CC (null when idle). */
    val learnTarget: MidiTarget? get() = _learnTarget.get()

    private fun setLearnTarget(next: MidiTarget?) {
        _learnTarget.set(next)
        _learnTargetFlow.value = next
        syncNativeRouting()
    }

    private fun claimLearnTarget(expected: MidiTarget): Boolean {
        if (!_learnTarget.compareAndSet(expected, null)) return false
        _learnTargetFlow.compareAndSet(expected, null)
        syncNativeRouting()
        return true
    }

    /** Mark whether [moduleId] currently has MIDI Learn mode open so mapped buttons do not fire live. */
    fun setLearnSessionActive(
        moduleId: String,
        active: Boolean,
    ) {
        if (moduleId.isBlank()) return
        if (active) {
            activeLearnSessionModules.add(moduleId)
        } else {
            activeLearnSessionModules.remove(moduleId)
        }
        releaseHeldMidiButtons(moduleId)
    }

    private fun isButtonDispatchSuppressed(target: MidiTarget.Fm1ButtonTarget): Boolean =
        target.moduleId in activeLearnSessionModules

    /**
     * Callback fired when a CC is captured during learn mode.
     * Prefer [addLearnCapturedListener] / [removeLearnCapturedListener] so multiple UI screens never overwrite each other.
     */
    var onLearnCaptured: ((ccNumber: Int, target: MidiTarget, value: Float) -> Unit)? = null
    private val learnListeners = CopyOnWriteArrayList<(ccNumber: Int, target: MidiTarget, value: Float) -> Unit>()
    private val learnBadgeListeners = CopyOnWriteArrayList<(badge: String, target: MidiTarget) -> Unit>()

    fun addLearnCapturedListener(listener: (ccNumber: Int, target: MidiTarget, value: Float) -> Unit) {
        learnListeners.addIfAbsent(listener)
    }

    fun removeLearnCapturedListener(listener: (ccNumber: Int, target: MidiTarget, value: Float) -> Unit) {
        learnListeners.remove(listener)
    }

    fun addLearnBadgeListener(listener: (badge: String, target: MidiTarget) -> Unit) {
        learnBadgeListeners.addIfAbsent(listener)
    }

    fun removeLearnBadgeListener(listener: (badge: String, target: MidiTarget) -> Unit) {
        learnBadgeListeners.remove(listener)
    }

    // ── Default CCs (when no explicit mapping exists) ──────────────────────
    private val defaultCcMappings =
        mapOf(
            1 to DefaultCc(modWheelDest, "Mod Wheel", false),
            7 to DefaultCc(volumeDest, "Volume", false),
            10 to DefaultCc(panDest, "Pan", false),
            64 to DefaultCc(sustainDest, "Sustain Pedal", true),
            74 to DefaultCc(filterCutoffDest, "Filter Cutoff", false),
        )

    private data class DefaultCc(
        val paramId: Int,
        val label: String,
        val isSustain: Boolean,
    )

    companion object {
        // Synth param IDs for default CCs (must match ParamIds constants)
        const val modWheelDest = 52
        const val volumeDest = 50
        const val panDest = -1 // Not yet implemented as a single param
        const val sustainDest = -1 // Handled separately
        const val filterCutoffDest = 10
    }

    // ── Initialisation ─────────────────────────────────────────────────────

    /** Load persisted mappings from [MidiMappingRepository] on the ordered persistence executor. */
    fun load() {
        persistScope.launch {
            val initial = mappingStore.loadMappings()
            synchronized(mappingsLock) {
                initialLoadCompleted = true
                if (mutationEpoch.get() == 0L) {
                    _mappings.value = initial
                } else if (!replacedBeforeLoad) {
                    val inMemory = _mappings.value
                    val preservedFromDisk =
                        initial.filter { diskItem ->
                            diskItem.effectiveBankId() !in clearedBanksBeforeLoad &&
                                diskItem.effectiveTarget() !in removedTargetsBeforeLoad &&
                                inMemory.none { it.conflictsInSameBankWith(diskItem) }
                        }
                    _mappings.value = preservedFromDisk + inMemory
                }
            }
        }
    }

    /** Replace mappings and persist the new snapshot. */
    fun replaceMappings(mappings: List<MidiMapping>) {
        releaseHeldMidiButtons()
        synchronized(mappingsLock) {
            mutationEpoch.incrementAndGet()
            if (!initialLoadCompleted) {
                replacedBeforeLoad = true
            }
            _mappings.value = mappings
        }
        persistScope.launch {
            mappingStore.saveMappings(mappings)
        }
    }

    /** Resolve the currently active engine bank key from Boxes focus or the active track instrument. */
    fun activeEngineBankId(): String {
        val focused = focusedModuleBankId?.takeIf { it.isNotBlank() }
        if (focused != null) return focused
        return when (val source = trackSourceProvider(activeTrackProvider())) {
            TrackSoundSource.Subtractive -> MIDI_BANK_SUBTRACTIVE
            TrackSoundSource.Felucca -> MIDI_BANK_FELUCCA
            is TrackSoundSource.FirmwareModule -> source.moduleId
        }
    }

    /** Release any momentary MIDI-mapped FM-1 panel buttons currently held (scoped to [moduleId] when given). */
    fun releaseHeldMidiButtons(moduleId: String? = null) {
        synchronized(heldButtonsLock) {
            val matching =
                heldMidiButtons.filter { moduleId == null || it.moduleId == moduleId }
            heldMidiButtons.removeAll(matching.toSet())
            activeNoteButtonTargets.entries.removeAll { moduleId == null || it.value.moduleId == moduleId }
            matching.forEach { target ->
                activePulseTokens.remove(target)
                activePulseJobs.remove(target)?.cancel()
                fm1ButtonSetter(target.moduleId, target.bit, false)
            }
        }
    }

    /** Remove any mapping pointing to [target] across both memory and DataStore. */
    fun removeMappingForTarget(target: MidiTarget) {
        synchronized(mappingsLock) {
            mutationEpoch.incrementAndGet()
            if (!initialLoadCompleted) {
                removedTargetsBeforeLoad.add(target)
            }
            _mappings.value = _mappings.value.filterNot { it.effectiveTarget() == target }
        }
        if (target is MidiTarget.Fm1ButtonTarget) {
            releaseSingleMidiButtonHold(target)
        }
        persistScope.launch {
            mappingStore.removeMappingByTarget(target)
        }
    }

    /** Clear every mapping stored inside [bankId] across both memory and DataStore. */
    fun clearBankMappings(bankId: String) {
        synchronized(mappingsLock) {
            mutationEpoch.incrementAndGet()
            if (!initialLoadCompleted) {
                clearedBanksBeforeLoad.add(bankId)
            }
            _mappings.value = _mappings.value.filterNot { it.effectiveBankId() == bankId }
        }
        releaseHeldMidiButtons(bankId)
        encoderDeltaTracker.clearModule(bankId)
        persistScope.launch {
            mappingStore.clearBankMappings(bankId)
        }
    }

    private fun releaseSingleMidiButtonHold(target: MidiTarget.Fm1ButtonTarget) {
        synchronized(heldButtonsLock) {
            activeNoteButtonTargets.entries.removeAll { it.value == target }
            activePulseTokens.remove(target)
            activePulseJobs.remove(target)?.cancel()
            if (heldMidiButtons.remove(target)) {
                fm1ButtonSetter(target.moduleId, target.bit, false)
            }
        }
    }

    /** Toggle `pulseOnAnyCcEdge` on an already-mapped CC button target for hardware toggle switches. */
    fun toggleButtonPulseMode(target: MidiTarget.Fm1ButtonTarget) {
        val updated =
            synchronized(mappingsLock) {
                val current = _mappings.value
                val existing = current.firstOrNull { it.effectiveTarget() == target } ?: return
                if (!existing.isContinuousCcMapping()) {
                    return
                }
                val flipped = existing.copy(pulseOnAnyCcEdge = !existing.pulseOnAnyCcEdge)
                mutationEpoch.incrementAndGet()
                _mappings.value = current.map { if (it == existing) flipped else it }
                flipped
            }
        releaseSingleMidiButtonHold(target)
        persistScope.launch {
            mappingStore.addMapping(updated)
        }
    }

    private fun pulseFm1Button(target: MidiTarget.Fm1ButtonTarget) {
        synchronized(heldButtonsLock) {
            activePulseJobs.remove(target)?.cancel()
            activeNoteButtonTargets.entries.removeAll { it.value == target }
            if (heldMidiButtons.contains(target)) {
                fm1ButtonSetter(target.moduleId, target.bit, false)
            }
            heldMidiButtons.add(target)
            fm1ButtonSetter(target.moduleId, target.bit, true)
            val token = nextPulseToken.incrementAndGet()
            activePulseTokens[target] = token
            activePulseJobs[target] =
                pulseScope.launch {
                    delay(pulseDurationMs.coerceAtLeast(10L))
                    synchronized(heldButtonsLock) {
                        if (activePulseTokens[target] == token) {
                            activePulseTokens.remove(target)
                            activePulseJobs.remove(target)
                            if (heldMidiButtons.remove(target)) {
                                fm1ButtonSetter(target.moduleId, target.bit, false)
                            }
                        }
                    }
                }
        }
    }

    private fun upsertMappingInMemory(mapping: MidiMapping) {
        val bank = mapping.effectiveBankId()
        val normalized = mapping.copy(bankId = bank)
        val replacedTargets =
            synchronized(mappingsLock) {
                mutationEpoch.incrementAndGet()
                val matching = _mappings.value.filter { it.conflictsInSameBankWith(normalized) }
                val next = _mappings.value.filterNot { it in matching } + normalized
                _mappings.value = next
                matching.map { it.effectiveTarget() }
            }
        replacedTargets
            .filterIsInstance<MidiTarget.Fm1ButtonTarget>()
            .forEach { oldButton -> releaseSingleMidiButtonHold(oldButton) }
    }

    // ── Note routing ───────────────────────────────────────────────────────

    /**
     * Route a MIDI Note On to an armed/mapped panel button or the active/focused instrument track.
     */
    fun processNoteOn(
        note: Int,
        velocity: Int,
        channel: Int = 0,
    ) {
        _lastIncomingMidiEvent.value = "N$note ch${channel + 1} ($velocity)"
        // Allow mapping hardware drum pads or transport notes directly to FM-1 panel buttons during MIDI Learn.
        val candidateLearn = _learnTarget.get()
        if (candidateLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(candidateLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = velocity / 127f,
                triggerNote = note,
                triggerChannel = channel,
                capturedTarget = candidateLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val prevBank = lastDispatchedBank.getAndSet(activeBank)
        if (prevBank != null && prevBank != activeBank) {
            releaseHeldMidiButtons(prevBank)
        }
        val padButtonMapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank &&
                    it.triggerNote == note &&
                    (it.triggerChannel == null || it.triggerChannel == channel)
            }
        val mappedButton = padButtonMapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null) {
            if (isButtonDispatchSuppressed(mappedButton)) {
                return
            }
            synchronized(heldButtonsLock) {
                activePulseTokens.remove(mappedButton)
                activePulseJobs.remove(mappedButton)?.cancel()
                activeNoteButtonTargets[channel to note] = mappedButton
                heldMidiButtons.add(mappedButton)
                fm1ButtonSetter(mappedButton.moduleId, mappedButton.bit, true)
            }
            return
        }

        val focusedTrack = focusedTrackIndex
        val effectiveTrack = focusedTrack ?: activeTrackProvider()
        val effectiveKeyboardTarget = if (focusedTrack != null) KeyboardTarget.Synth else keyboardTarget
        val dest =
            resolveNoteDestination(
                target = effectiveKeyboardTarget,
                activeTrack = effectiveTrack,
                sourceForTrack = trackSourceProvider,
                note = note,
            )
        val key = channel to note
        activeNoteDestinations.remove(key)?.let { prev ->
            if (prev != dest) dispatchResolvedNoteOff(prev, note)
        }
        activeNoteDestinations[key] = dest
        if (dest is ResolvedNoteDestination.ModuleTrack && noteOnHook != null) {
            if (noteOnHook.invoke(dest.trackIndex, note, velocity)) return
        }
        val sampleTime = if (SynthEngine.isLoaded) SynthEngine.getPlayheadSample() else 0L
        when (dest) {
            is ResolvedNoteDestination.FeluccaTrack -> {
                FeluccaTrackSessionStore.noteOn(dest.trackIndex, note, velocity)
                NotePerformanceEventBus.emitNoteOn(note, velocity, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.ModuleTrack -> {
                TrackInstrumentRegistry.noteOn(dest.trackIndex, note, velocity)
                NotePerformanceEventBus.emitNoteOn(note, velocity, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SubtractiveTrack -> {
                if (noteOnHook != null && noteOnHook.invoke(dest.trackIndex, note, velocity)) return
                if (dest.trackIndex == 0) {
                    SynthEngine.noteOn(note, velocity)
                } else {
                    SynthEngine.scheduleNoteOn(dest.trackIndex, note, velocity / 127f)
                }
                NotePerformanceEventBus.emitNoteOn(note, velocity, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SamplerPad -> {
                SynthEngine.triggerPad(dest.padIndex, velocity)
                PadPerformanceEventBus.emitNoteOn(dest.padIndex, velocity, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SynthPad -> {
                if (PadFeluccaSessionStore.hasFelucca(dest.padIndex)) {
                    PadFeluccaSessionStore.noteOn(dest.padIndex, note, velocity)
                } else {
                    SynthEngine.synthNoteOn(dest.padIndex, note, velocity / 127f)
                }
                NotePerformanceEventBus.emitNoteOn(note, velocity, dest.padIndex % 16, padIndex = dest.padIndex, sampleTime = sampleTime)
            }
        }
    }

    /** Route a MIDI Note Off. */
    fun processNoteOff(
        note: Int,
        channel: Int = 0,
    ) {
        val handledButton =
            synchronized(heldButtonsLock) {
                val mappedButton = activeNoteButtonTargets.remove(channel to note)
                if (mappedButton != null) {
                    activeNoteButtonTargets.entries.removeAll { it.value == mappedButton }
                    activePulseTokens.remove(mappedButton)
                    activePulseJobs.remove(mappedButton)?.cancel()
                    if (heldMidiButtons.remove(mappedButton)) {
                        fm1ButtonSetter(mappedButton.moduleId, mappedButton.bit, false)
                    }
                    true
                } else {
                    false
                }
            }
        if (handledButton) {
            return
        }
        val recentNoteLearn = lastButtonNoteLearn.get()
        if (recentNoteLearn != null &&
            recentNoteLearn.channel == channel &&
            recentNoteLearn.note == note &&
            clockTimeMs() - recentNoteLearn.atMs in 0L..2000L
        ) {
            lastButtonNoteLearn.compareAndSet(recentNoteLearn, null)
            return
        }
        val focusedTrack = focusedTrackIndex
        val effectiveTrack = focusedTrack ?: activeTrackProvider()
        val effectiveKeyboardTarget = if (focusedTrack != null) KeyboardTarget.Synth else keyboardTarget
        val dest =
            activeNoteDestinations.remove(channel to note) ?: resolveNoteDestination(
                target = effectiveKeyboardTarget,
                activeTrack = effectiveTrack,
                sourceForTrack = trackSourceProvider,
                note = note,
            )
        dispatchResolvedNoteOff(dest, note)
    }

    private fun dispatchResolvedNoteOff(
        dest: ResolvedNoteDestination,
        note: Int,
    ) {
        if (noteOffHook != null && (dest is ResolvedNoteDestination.ModuleTrack || dest is ResolvedNoteDestination.SubtractiveTrack)) {
            val trk =
                when (dest) {
                    is ResolvedNoteDestination.ModuleTrack -> dest.trackIndex
                    is ResolvedNoteDestination.SubtractiveTrack -> dest.trackIndex
                    else -> 0
                }
            if (noteOffHook.invoke(trk, note)) return
        }
        val sampleTime = if (SynthEngine.isLoaded) SynthEngine.getPlayheadSample() else 0L
        when (dest) {
            is ResolvedNoteDestination.FeluccaTrack -> {
                FeluccaTrackSessionStore.noteOff(dest.trackIndex, note)
                NotePerformanceEventBus.emitNoteOff(note, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.ModuleTrack -> {
                TrackInstrumentRegistry.noteOff(dest.trackIndex, note)
                NotePerformanceEventBus.emitNoteOff(note, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SubtractiveTrack -> {
                if (dest.trackIndex == 0) {
                    SynthEngine.noteOff(note)
                } else {
                    SynthEngine.scheduleNoteOff(dest.trackIndex, note)
                }
                NotePerformanceEventBus.emitNoteOff(note, dest.trackIndex, padIndex = -1, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SamplerPad -> {
                PadPerformanceEventBus.emitNoteOff(dest.padIndex, sampleTime = sampleTime)
            }
            is ResolvedNoteDestination.SynthPad -> {
                if (PadFeluccaSessionStore.hasFelucca(dest.padIndex)) {
                    PadFeluccaSessionStore.noteOff(dest.padIndex, note)
                } else {
                    SynthEngine.synthNoteOff(dest.padIndex, note)
                }
                NotePerformanceEventBus.emitNoteOff(note, dest.padIndex % 16, padIndex = dest.padIndex, sampleTime = sampleTime)
            }
        }
    }

    // ── CC routing ─────────────────────────────────────────────────────────

    /**
     * Route a MIDI Control Change.
     *
     * 1. If learn mode is active, capture the CC into the target's engine bank and persist.
     * 2. Look up an explicit mapping for [ccNumber] in [activeEngineBankId].
     * 3. Fall back to any `"global"` (Mixer/FX) mapping for [ccNumber].
     * 4. Pass unmapped CCs through when a firmware module is active, or use Subtractive defaults.
     */
    private fun normalizedToRaw(normalizedValue: Float): Int =
        (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)

    private fun canonicalContinuousChannel(
        inputKey: Int,
        channel: Int,
    ): Int =
        if (inputKey == PITCH_BEND_VIRTUAL_CC || inputKey == CHANNEL_PRESSURE_VIRTUAL_CC) {
            0
        } else {
            channel
        }

    private fun recordLiveContinuous(
        inputKey: Int,
        channel: Int,
        normalizedValue: Float,
    ) {
        if (!normalizedValue.isFinite()) return
        val key = ContinuousInputKey(inputKey, canonicalContinuousChannel(inputKey, channel))
        liveContinuousRaw[key] = normalizedToRaw(normalizedValue) to clockTimeMs()
    }

    private fun findContinuousMapping(
        snapshot: List<MidiMapping>,
        inputKey: Int,
        channel: Int,
        activeBank: String,
    ): MidiMapping? {
        val isVirtual = inputKey == PITCH_BEND_VIRTUAL_CC || inputKey == CHANNEL_PRESSURE_VIRTUAL_CC
        fun findInBank(bank: String): MidiMapping? {
            if (!isVirtual) {
                snapshot.firstOrNull {
                    it.isContinuousCcMapping() &&
                        it.ccNumber == inputKey &&
                        it.effectiveBankId() == bank &&
                        it.triggerChannel == channel
                }?.let { return it }
            }
            return snapshot.firstOrNull {
                it.isContinuousCcMapping() &&
                    it.ccNumber == inputKey &&
                    it.effectiveBankId() == bank &&
                    it.triggerChannel == null
            }
        }
        return findInBank(activeBank) ?: findInBank(MIDI_BANK_GLOBAL)
    }

    private fun shouldIgnoreLearnJitter(
        ccNumber: Int,
        channel: Int,
        normalizedValue: Float,
        armedTarget: MidiTarget,
    ): Boolean {
        if (!normalizedValue.isFinite()) return true
        val raw = normalizedToRaw(normalizedValue)
        val now = clockTimeMs()
        val key = ContinuousInputKey(ccNumber, canonicalContinuousChannel(ccNumber, channel))

        if (armedTarget is MidiTarget.Fm1ButtonTarget) {
            if (ccNumber == CHANNEL_PRESSURE_VIRTUAL_CC) {
                val recentNote = lastButtonNoteLearn.get()
                if (raw < 32) return true
                if (recentNote != null && now - recentNote.atMs in 0L..1000L) return true
                return false
            }
            if (ccNumber in 0..127) {
                val recentCc = lastButtonCcLearn.get()
                if (recentCc != null &&
                    recentCc.channel == channel &&
                    recentCc.ccNumber == ccNumber &&
                    recentCc.wasHigh &&
                    raw < 64 &&
                    now - recentCc.atMs in 0L..1500L
                ) {
                    return true
                }
                if (raw in 1..126) {
                    val armBaseline = learnArmBaselineRaw[key]
                    if (armBaseline != null && now - learnArmAtMs.get() in 0L until 5000L && abs(raw - armBaseline) <= 3) {
                        return true
                    }
                }
            }
            return false
        }

        // Guard against the previously-learned control stealing the next armed encoder/dial.
        val snap = lastContinuousLearn.get()
        if (snap != null && key == snap.key) {
            val elapsed = now - snap.atMs
            if (elapsed in 0L until 10_000L) {
                val baseline = learnArmBaselineRaw[key] ?: snap.baselineRaw
                if (abs(raw - baseline) < 8) {
                    return true
                }
            }
        }

        // Ignore passive Channel Aftertouch release/noise (< 8) when learning a continuous control
        // so lifting a pad with aftertouch does not steal an armed dial.
        if (ccNumber == CHANNEL_PRESSURE_VIRTUAL_CC && raw < 8) {
            return true
        }

        // Guard against small (+/-3 LSB) resting ADC drift on non-PitchBend CCs that were active before arming.
        if (ccNumber != PITCH_BEND_VIRTUAL_CC) {
            val armBaseline = learnArmBaselineRaw[key]
            if (armBaseline != null && now - learnArmAtMs.get() in 0L until 5000L && abs(raw - armBaseline) <= 3) {
                return true
            }
        }
        return false
    }

    fun processCc(
        ccNumber: Int,
        value: Float,
        channel: Int = 0,
    ) {
        recordLiveContinuous(ccNumber, channel, value)
        if (value.isFinite()) {
            _lastIncomingMidiEvent.value = "CC$ccNumber=${normalizedToRaw(value)} ch${channel + 1}"
        }

        // ── Learn capture (with trailing-pot jitter protection) ─────────
        val armedTarget = _learnTarget.get()
        if (armedTarget != null && value.isFinite() && !shouldIgnoreLearnJitter(ccNumber, channel, value, armedTarget)) {
            if (claimLearnTarget(armedTarget)) {
                val pulseOnEdge =
                    armedTarget is MidiTarget.Fm1ButtonTarget && value < 0.5f
                completeLearnCapture(
                    ccNumber = ccNumber,
                    normalizedValue = value,
                    triggerChannel = if (ccNumber in 0..127) channel else null,
                    capturedTarget = armedTarget,
                    pulseOnAnyCcEdge = pulseOnEdge,
                )
                return
            }
        }

        // ── Banked mapping lookup (active engine bank -> global bank) ───
        val activeBank = activeEngineBankId()
        val prevBank = lastDispatchedBank.getAndSet(activeBank)
        if (prevBank != null && prevBank != activeBank) {
            releaseHeldMidiButtons(prevBank)
        }
        val mapped = findContinuousMapping(_mappings.value, ccNumber, channel, activeBank)
        if (mapped != null) {
            applyMapping(mapped, value, sourceChannel = channel)
            return
        }

        // ── Active firmware module CC pass-through ─────────────────────
        val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
        if (trackSourceProvider(effectiveTrack) is TrackSoundSource.FirmwareModule) {
            if (trackCcSender(effectiveTrack, ccNumber, value.coerceIn(0f, 1f))) {
                return
            }
        }

        // ── Default CC fallback ────────────────────────────────────────
        val default = defaultCcMappings[ccNumber] ?: return
        if (default.isSustain) {
            // Sustain pedal is handled in MidiController directly
            // (it affects note-off timing); do not send the sentinel -1
            // parameter to the native engine.
        } else if (default.paramId >= 0) {
            applyValueToTarget(MidiTarget.SynthParam(default.paramId), value, ccNumber)
        }
    }

    // ── Program change ─────────────────────────────────────────────────────

    /**
     * Route a MIDI Program Change (`0..127`) either to an armed/mapped panel button (pulse)
     * or to the active/focused firmware module track as preset change.
     */
    fun processProgramChange(
        program: Int,
        channel: Int = 0,
    ) {
        val clampedProgram = program.coerceIn(0, 127)
        _lastIncomingMidiEvent.value = "PC$clampedProgram ch${channel + 1}"
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = 1f,
                triggerChannel = channel,
                triggerProgram = clampedProgram,
                capturedTarget = armedLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val pcMapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank &&
                    it.triggerProgram == clampedProgram &&
                    (it.triggerChannel == null || it.triggerChannel == channel)
            }
        val mappedButton = pcMapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null) {
            if (!isButtonDispatchSuppressed(mappedButton)) {
                pulseFm1Button(mappedButton)
            }
            return
        }

        val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
        programChangeSender(effectiveTrack, clampedProgram)
    }

    // ── MMC, SysEx, Song Select & Real-time transport buttons ───────────────

    /** Route MIDI Machine Control (`F0 7F <dev> 06 <cmd> F7`) button presses to armed/mapped panel buttons. */
    fun processMmc(command: Int) {
        val cmd = command and 0x7F
        _lastIncomingMidiEvent.value = "MMC 0x${cmd.toString(16).uppercase()}"
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = 1f,
                triggerMmc = cmd,
                capturedTarget = armedLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val mapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank && it.triggerMmc == cmd
            }
        val mappedButton = mapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null && !isButtonDispatchSuppressed(mappedButton)) {
            pulseFm1Button(mappedButton)
        }
    }

    /** Route compact non-MMC SysEx messages (`F0 ... F7`) to armed/mapped panel buttons. */
    fun processSysEx(hexPayload: String) {
        val cleanHex = hexPayload.trim().uppercase()
        if (cleanHex.isEmpty()) return
        _lastIncomingMidiEvent.value = "SYX ${cleanHex.take(12)}"
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = 1f,
                triggerSysEx = cleanHex,
                capturedTarget = armedLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val mapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank && it.triggerSysEx == cleanHex
            }
        val mappedButton = mapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null && !isButtonDispatchSuppressed(mappedButton)) {
            pulseFm1Button(mappedButton)
        }
    }

    /** Route single-byte MIDI System Real-Time/Common transport (`0xFA` Start, `0xFB` Continue, `0xFC` Stop, `0xF6` Tune). */
    fun processSystemTransport(status: Int) {
        if (status !in 0xFA..0xFC && status != 0xF6) return
        _lastIncomingMidiEvent.value = "RT 0x${status.toString(16).uppercase()}"
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = 1f,
                triggerRealtime = status,
                capturedTarget = armedLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val mapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank && it.triggerRealtime == status
            }
        val mappedButton = mapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null && !isButtonDispatchSuppressed(mappedButton)) {
            pulseFm1Button(mappedButton)
        }
    }

    /** Route MIDI Song Select (`0xF3 <song>`) to armed/mapped panel buttons. */
    fun processSongSelect(song: Int) {
        val safeSong = song.coerceIn(0, 127)
        _lastIncomingMidiEvent.value = "SG$safeSong"
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = 1f,
                triggerSong = safeSong,
                capturedTarget = armedLearn,
            )
            return
        }

        val activeBank = activeEngineBankId()
        val mapping =
            _mappings.value.firstOrNull {
                it.effectiveBankId() == activeBank && it.triggerSong == safeSong
            }
        val mappedButton = mapping?.effectiveTarget() as? MidiTarget.Fm1ButtonTarget
        if (mappedButton != null && !isButtonDispatchSuppressed(mappedButton)) {
            pulseFm1Button(mappedButton)
        }
    }

    /** Route Polyphonic Aftertouch (`0xA0 <note> <pressure>`) for monitoring and mapped pad buttons. */
    fun processPolyAftertouch(
        note: Int,
        pressure: Int,
        channel: Int = 0,
    ) {
        _lastIncomingMidiEvent.value = "P-AT N$note=$pressure ch${channel + 1}"
        if (pressure <= 0) return
        val recentNote = lastButtonNoteLearn.get()
        if (recentNote != null &&
            recentNote.channel == channel &&
            recentNote.note == note &&
            clockTimeMs() - recentNote.atMs in 0L..1000L
        ) {
            return
        }
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && claimLearnTarget(armedLearn)) {
            completeLearnCapture(
                ccNumber = -1,
                normalizedValue = pressure / 127f,
                triggerNote = note,
                triggerChannel = channel,
                capturedTarget = armedLearn,
            )
        }
    }

    /** Route Channel Pressure / Aftertouch (`0xD0 <val>`). */
    fun processChannelPressure(
        value: Float,
        channel: Int = 0,
    ) {
        val clamped = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        recordLiveContinuous(CHANNEL_PRESSURE_VIRTUAL_CC, channel, clamped)
        if (value.isFinite()) {
            _lastIncomingMidiEvent.value = "CH-AT ${normalizedToRaw(clamped)} ch${channel + 1}"
        }
        val armedTarget = _learnTarget.get()
        if (armedTarget != null && value.isFinite() && !shouldIgnoreLearnJitter(CHANNEL_PRESSURE_VIRTUAL_CC, channel, clamped, armedTarget)) {
            if (claimLearnTarget(armedTarget)) {
                val pulseOnEdge = armedTarget is MidiTarget.Fm1ButtonTarget && clamped < 0.5f
                completeLearnCapture(
                    ccNumber = CHANNEL_PRESSURE_VIRTUAL_CC,
                    normalizedValue = clamped,
                    capturedTarget = armedTarget,
                    pulseOnAnyCcEdge = pulseOnEdge,
                )
                return
            }
        }
        val mapped = findContinuousMapping(_mappings.value, CHANNEL_PRESSURE_VIRTUAL_CC, channel, activeEngineBankId())
        if (mapped != null) {
            applyMapping(mapped, clamped, sourceChannel = channel)
        }
    }

    // ── Pitch bend ─────────────────────────────────────────────────────────

    /** Route MIDI Pitch Bend (-1 … +1), or capture it as [PITCH_BEND_VIRTUAL_CC] during learn. */
    fun processPitchBend(
        value: Float,
        channel: Int = 0,
    ) {
        val clamped = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
        val normalized01 = (clamped + 1f) * 0.5f
        recordLiveContinuous(PITCH_BEND_VIRTUAL_CC, channel, normalized01)
        if (value.isFinite()) {
            _lastIncomingMidiEvent.value = "PB=${normalizedToRaw(normalized01)} ch${channel + 1}"
        }

        val armedTarget = _learnTarget.get()
        if (armedTarget != null && value.isFinite() && !shouldIgnoreLearnJitter(PITCH_BEND_VIRTUAL_CC, channel, normalized01, armedTarget)) {
            if (claimLearnTarget(armedTarget)) {
                completeLearnCapture(
                    ccNumber = PITCH_BEND_VIRTUAL_CC,
                    normalizedValue = normalized01,
                    capturedTarget = armedTarget,
                )
                return
            }
        }

        val pbMapping = findContinuousMapping(_mappings.value, PITCH_BEND_VIRTUAL_CC, channel, activeEngineBankId())
        if (pbMapping != null) {
            applyMapping(pbMapping, normalized01, sourceChannel = channel)
            return
        }

        val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
        if (trackSourceProvider(effectiveTrack) is TrackSoundSource.FirmwareModule) {
            pitchBendSender(effectiveTrack, clamped)
            return
        }
        SynthEngine.setParam(ParamIds.PITCH_BEND, clamped)
        TrackSynthSessionStore.updateParam(effectiveTrack, ParamIds.PITCH_BEND, clamped)
    }

    private fun completeLearnCapture(
        ccNumber: Int,
        normalizedValue: Float,
        triggerNote: Int? = null,
        triggerChannel: Int? = null,
        triggerMmc: Int? = null,
        triggerRealtime: Int? = null,
        triggerProgram: Int? = null,
        triggerSysEx: String? = null,
        triggerSong: Int? = null,
        pulseOnAnyCcEdge: Boolean = false,
        capturedTarget: MidiTarget,
    ) {
        val dummyMapping =
            MidiMapping(
                ccNumber = ccNumber,
                triggerNote = triggerNote,
                triggerMmc = triggerMmc,
                triggerRealtime = triggerRealtime,
                triggerProgram = triggerProgram,
                triggerSysEx = triggerSysEx,
                triggerSong = triggerSong,
            )
        val now = clockTimeMs()
        if (capturedTarget !is MidiTarget.Fm1ButtonTarget && ccNumber >= 0 && dummyMapping.isContinuousCcMapping()) {
            val raw =
                if (normalizedValue.isFinite()) {
                    normalizedToRaw(normalizedValue)
                } else {
                    0
                }
            val key = ContinuousInputKey(ccNumber, canonicalContinuousChannel(ccNumber, triggerChannel ?: 0))
            lastContinuousLearn.set(
                LearnSettlingSnapshot(
                    key = key,
                    baselineRaw = raw,
                    atMs = now,
                ),
            )
            liveContinuousRaw[key] = raw to now
            lastButtonNoteLearn.set(null)
            lastButtonCcLearn.set(null)
        } else {
            lastContinuousLearn.set(null)
            if (capturedTarget is MidiTarget.Fm1ButtonTarget) {
                if (triggerNote != null) {
                    lastButtonNoteLearn.set(ButtonNoteLearnSnapshot(triggerChannel ?: 0, triggerNote, now))
                } else {
                    lastButtonNoteLearn.set(null)
                }
                if (ccNumber in 0..127 && dummyMapping.isContinuousCcMapping()) {
                    val wasHigh = normalizedValue.isFinite() && normalizedToRaw(normalizedValue) >= 64
                    lastButtonCcLearn.set(
                        ButtonCcLearnSnapshot(
                            channel = triggerChannel ?: 0,
                            ccNumber = ccNumber,
                            wasHigh = wasHigh,
                            atMs = now,
                        ),
                    )
                } else {
                    lastButtonCcLearn.set(null)
                }
            }
        }

        val bankId = midiBankForTarget(capturedTarget)
        val mapping =
            MidiMapping(
                ccNumber = ccNumber,
                target = capturedTarget,
                minValue = 0f,
                maxValue = 1f,
                bankId = bankId,
                triggerNote = triggerNote,
                triggerChannel = triggerChannel,
                triggerMmc = triggerMmc,
                triggerRealtime = triggerRealtime,
                triggerProgram = triggerProgram,
                triggerSysEx = triggerSysEx,
                triggerSong = triggerSong,
                pulseOnAnyCcEdge = pulseOnAnyCcEdge,
            )
        upsertMappingInMemory(mapping)
        persistScope.launch {
            mappingStore.addMapping(mapping)
        }

        when (capturedTarget) {
            is MidiTarget.Fm1EncoderTarget -> {
                encoderDeltaTracker.prime(
                    capturedTarget.moduleId,
                    capturedTarget.role,
                    ccNumber,
                    normalizedValue,
                    channel = triggerChannel ?: 0,
                )
            }
            is MidiTarget.Fm1ButtonTarget -> {
                // Avoid firing momentary hardware actions (SAVE, PLAY, REC) on learn capture.
            }
            else -> {
                applyValueToTarget(capturedTarget, normalizedValue, ccNumber)
            }
        }

        val badge = mapping.inputBadge()
        val listenerCode = if (triggerNote != null) -(triggerNote + 1) else ccNumber
        onLearnCaptured?.invoke(listenerCode, capturedTarget, normalizedValue)
        learnListeners.forEach { it.invoke(listenerCode, capturedTarget, normalizedValue) }
        learnBadgeListeners.forEach { it.invoke(badge, capturedTarget) }
    }

    // ── Learn control ──────────────────────────────────────────────────────

    /** Enter learn mode for the given [target], snapshotting active continuous baselines before arming. */
    fun startLearn(target: MidiTarget) {
        val now = clockTimeMs()
        learnArmAtMs.set(now)
        learnArmBaselineRaw.clear()
        liveContinuousRaw.forEach { (key, pair) ->
            val (raw, atMs) = pair
            if (now - atMs >= 0L && now - atMs <= 60_000L) {
                learnArmBaselineRaw[key] = raw
            }
        }
        if (target !is MidiTarget.Fm1ButtonTarget) {
            lastContinuousLearn.get()?.let { snap ->
                if (now - snap.atMs in 0L..10_000L && !learnArmBaselineRaw.containsKey(snap.key)) {
                    learnArmBaselineRaw[snap.key] = snap.baselineRaw
                }
            }
        }
        setLearnTarget(target)
    }

    /** Cancel learn mode without capturing. */
    fun stopLearn() {
        learnArmBaselineRaw.clear()
        setLearnTarget(null)
    }

    // ── Mapping helpers ────────────────────────────────────────────────────

    /** Apply a [MidiMapping] (including its range clamping) to the engine. */
    fun applyMapping(
        mapping: MidiMapping,
        rawValue: Float,
        sourceChannel: Int = mapping.triggerChannel ?: 0,
    ) {
        val target = mapping.effectiveTarget()
        if (target is MidiTarget.Fm1ButtonTarget) {
            if (isButtonDispatchSuppressed(target)) {
                return
            }
            if (mapping.pulseOnAnyCcEdge) {
                pulseFm1Button(target)
                return
            }
        }
        val clamped = if (rawValue.isFinite()) rawValue.coerceIn(0f, 1f) else 0f
        val scaled = mapping.minValue + clamped * (mapping.maxValue - mapping.minValue)
        applyValueToTarget(target, scaled, mapping.ccNumber, sourceChannel)
    }

    /**
     * Apply a normalised [value] (0…1 unless otherwise specified) directly
     * to the given [target] without any mapping table lookup.
     */
    fun applyValueToTarget(
        target: MidiTarget,
        value: Float,
        sourceCc: Int = -1,
        sourceChannel: Int = 0,
    ) {
        when (target) {
            is MidiTarget.SynthParam -> {
                val clamped = value.coerceIn(0f, 1f)
                SynthEngine.setParam(target.paramId, clamped)
                TrackSynthSessionStore.updateParam(ActiveTrackStore.activeTrack.value, target.paramId, clamped)
            }

            is MidiTarget.ChannelFader -> {
                // Map 0…1 → -60…+12 dB
                val db = (value * 72f - 60f).coerceIn(-60f, 12f)
                SynthEngine.setChannelFader(target.track, db)
                MixerSessionStore.updateTrack(target.track) { it.copy(faderDb = db) }
            }

            is MidiTarget.ChannelPan -> {
                // Map 0…1 → -1…+1
                val pan = (value * 2f - 1f).coerceIn(-1f, 1f)
                SynthEngine.setChannelPan(target.track, pan)
                MixerSessionStore.updateTrack(target.track) { it.copy(pan = pan) }
            }

            is MidiTarget.ChannelMute -> {
                val mute = value > 0.5f
                SynthEngine.setChannelMute(target.track, mute)
                MixerSessionStore.updateTrack(target.track) { it.copy(mute = mute) }
            }

            is MidiTarget.ChannelSolo -> {
                val solo = value > 0.5f
                SynthEngine.setChannelSolo(target.track, solo)
                MixerSessionStore.updateTrack(target.track) { it.copy(solo = solo) }
            }

            is MidiTarget.ChannelArm -> {
                val arm = value > 0.5f
                SynthEngine.setChannelArm(target.track, arm)
                MixerSessionStore.updateTrack(target.track) { it.copy(arm = arm) }
            }

            is MidiTarget.SendLevel -> {
                val level = value.coerceIn(0f, 1f)
                SynthEngine.setSendLevel(target.track, target.bus, level)
                MixerSessionStore.updateTrack(target.track) {
                    when (target.bus) {
                        0 -> it.copy(sendALevel = level)
                        1 -> it.copy(sendBLevel = level)
                        else -> it
                    }
                }
            }

            is MidiTarget.BusFader -> {
                // Map 0…1 → -60…+12 dB
                val db = (value * 72f - 60f).coerceIn(-60f, 12f)
                SynthEngine.setBusFader(target.bus, db)
                MixerSessionStore.updateBus(target.bus) { it.copy(faderDb = db) }
            }

            is MidiTarget.MasterFader -> {
                val db = (value * 72f - 60f).coerceIn(-60f, 12f)
                SynthEngine.setMasterFader(db)
                MixerSessionStore.update { it.copy(masterFaderDb = db) }
            }

            is MidiTarget.InsertParam -> {
                val clamped = value.coerceIn(0f, 1f)
                SynthEngine.setInsertParam(target.track, target.slot, target.paramId, clamped)
                MixerSessionStore.updateInsertParam(target.track, target.slot, target.paramId, clamped)
            }

            is MidiTarget.PerformFx -> {
                // Perform FX are toggled through MixerViewModel;
                // direct MIDI control is a future enhancement.
            }

                is MidiTarget.FeluccaParamTarget -> {
                    val param = FeluccaParam.fromNativeId(target.paramId) ?: return
                    val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
                    val resolvedTrack =
                        if (trackSourceProvider(effectiveTrack) is TrackSoundSource.Felucca) {
                            effectiveTrack
                        } else {
                            target.track
                        }
                    val clamped = value.coerceIn(0f, 1f)
                    FeluccaTrackSessionStore.setParam(resolvedTrack, param, clamped)
                    com.jujidaw.engine.AutomationRecorderHub.recordSample(
                        com.jujidaw.engine.AutomationParamCatalog.feluccaParamId(resolvedTrack, param.nativeId),
                        clamped,
                        fromMidi = true,
                    )
                }

                is MidiTarget.ModuleCcTarget -> {
                    val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
                    val activeSource = trackSourceProvider(effectiveTrack) as? TrackSoundSource.FirmwareModule
                    val resolvedChannel =
                        if (activeSource != null && activeSource.moduleId == target.moduleId) {
                            activeSource.channel
                        } else {
                            target.channel
                        }
                    val clamped = value.coerceIn(0f, 1f)
                    moduleCcSender(
                        target.moduleId,
                        resolvedChannel,
                        target.ccNumber,
                        clamped,
                    )
                    com.jujidaw.engine.AutomationRecorderHub.recordSample(
                        com.jujidaw.engine.AutomationParamCatalog.fm1CcParamId(effectiveTrack.coerceIn(0, 15), target.ccNumber),
                        clamped,
                        fromMidi = true,
                    )
                }

                is MidiTarget.Fm1EncoderTarget -> {
                    val steps =
                        encoderDeltaTracker.consumeSteps(
                            moduleId = target.moduleId,
                            role = target.role,
                            ccNumber = sourceCc,
                            normalizedValue = value,
                            channel = sourceChannel,
                        )
                    if (steps != 0) {
                        fm1EncoderTurner(target.moduleId, target.role, steps)
                        val effectiveTrack = (focusedTrackIndex ?: activeTrackProvider()).coerceIn(0, 15)
                        com.jujidaw.engine.AutomationRecorderHub.recordFm1EncoderStep(
                            trackIndex = effectiveTrack,
                            role = target.role,
                            steps = steps,
                            fromMidi = true,
                        )
                    }
                }

            is MidiTarget.Fm1ButtonTarget -> {
                val pressed = value.isFinite() && value >= 0.5f
                var shouldPulse = false
                synchronized(heldButtonsLock) {
                    if (pressed) {
                        if (heldMidiButtons.contains(target)) {
                            // Repeated >=0.5f without release (single-shot trigger CC button): re-pulse!
                            shouldPulse = true
                        } else {
                            heldMidiButtons.add(target)
                            fm1ButtonSetter(target.moduleId, target.bit, true)
                        }
                    } else {
                        activePulseTokens.remove(target)
                        activePulseJobs.remove(target)?.cancel()
                        heldMidiButtons.remove(target)
                        fm1ButtonSetter(target.moduleId, target.bit, false)
                    }
                }
                if (shouldPulse) {
                    pulseFm1Button(target)
                }
            }
        }
    }

    // ── Native AMidi Routing Sync & Telemetry Mirror ───────────────────────

    data class NativeRoutingPayload(
        val noteTargetKind: Int,
        val activeTrack: Int,
        val activePad: Int,
        val activeModuleId: String?,
        val learnActive: Boolean,
        val mappingInts: IntArray,
        val mappingFloats: FloatArray,
    )

    fun buildNativeRoutingPayload(): NativeRoutingPayload {
        val activeTrack = (focusedTrackIndex ?: activeTrackProvider()).coerceIn(0, 15)
        val source = trackSourceProvider(activeTrack)
        val noteTargetKind =
            when {
                focusedTrackIndex != null -> when (source) {
                    is TrackSoundSource.Felucca -> 1
                    is TrackSoundSource.FirmwareModule -> 2
                    is TrackSoundSource.Subtractive -> 0
                }
                keyboardTarget is KeyboardTarget.SamplerA || keyboardTarget is KeyboardTarget.SamplerB -> 3
                keyboardTarget is KeyboardTarget.SelectedPad -> 4
                else -> when (source) {
                    is TrackSoundSource.Felucca -> 1
                    is TrackSoundSource.FirmwareModule -> 2
                    is TrackSoundSource.Subtractive -> 0
                }
            }
        val activePad =
            when (val kt = keyboardTarget) {
                is KeyboardTarget.SelectedPad -> kt.padIndex.coerceIn(0, 31)
                is KeyboardTarget.SamplerB -> 16
                else -> 0
            }
        val activeModuleId = (source as? TrackSoundSource.FirmwareModule)?.moduleId
        val activeBank = activeEngineBankId()
        val bankMappings =
            _mappings.value
                .filter { it.effectiveBankId() == activeBank || it.effectiveBankId() == com.jujidaw.data.MIDI_BANK_GLOBAL }
                .take(256)

        val ints = IntArray(bankMappings.size * 7)
        val floats = FloatArray(bankMappings.size * 2)
        bankMappings.forEachIndexed { idx, m ->
            val target = m.effectiveTarget()
            val inputKind =
                when {
                    m.triggerNote != null -> 1
                    m.ccNumber >= 0 -> 0
                    else -> 0
                }
            val ccOrNote = (m.triggerNote ?: m.ccNumber).coerceIn(0, 127)
            val channel = m.triggerChannel ?: -1
            val (tKind, tTrackOrMod, tParamOrBit, flags) =
                when (target) {
                    is MidiTarget.SynthParam -> listOf(0, activeTrack, target.paramId, 0)
                    is MidiTarget.ChannelFader -> listOf(1, target.track, 0, 0)
                    is MidiTarget.ChannelPan -> listOf(2, target.track, 0, 0)
                    is MidiTarget.ChannelMute -> listOf(3, target.track, 0, 0)
                    is MidiTarget.ChannelSolo -> listOf(4, target.track, 0, 0)
                    is MidiTarget.ChannelArm -> listOf(5, target.track, 0, 0)
                    is MidiTarget.SendLevel -> listOf(if (target.bus == 0) 6 else 7, target.track, 0, 0)
                    is MidiTarget.MasterFader -> listOf(8, 0, 0, 0)
                    is MidiTarget.FeluccaParamTarget -> listOf(9, target.track, target.paramId, 0)
                    is MidiTarget.Fm1EncoderTarget -> listOf(10, 0, target.role, 1)
                    is MidiTarget.Fm1ButtonTarget -> listOf(11, 0, target.bit, if (m.pulseOnAnyCcEdge) 2 else 0)
                    else -> listOf(0, activeTrack, -1, 0)
                }
            val base = idx * 7
            ints[base + 0] = inputKind
            ints[base + 1] = channel
            ints[base + 2] = ccOrNote
            ints[base + 3] = tKind
            ints[base + 4] = tTrackOrMod
            ints[base + 5] = tParamOrBit
            ints[base + 6] = flags
            floats[idx * 2] = m.minValue
            floats[idx * 2 + 1] = m.maxValue
        }

        return NativeRoutingPayload(
            noteTargetKind = noteTargetKind,
            activeTrack = activeTrack,
            activePad = activePad,
            activeModuleId = activeModuleId,
            learnActive = _learnTarget.get() != null,
            mappingInts = ints,
            mappingFloats = floats,
        )
    }

    fun syncNativeRouting() {
        if (!SynthEngine.isLoaded) return
        val payload = buildNativeRoutingPayload()
        SynthEngine.syncMidiRouting(
            noteTargetKind = payload.noteTargetKind,
            activeTrack = payload.activeTrack,
            activePad = payload.activePad,
            activeModuleId = payload.activeModuleId,
            learnActive = payload.learnActive,
            mappingInts = payload.mappingInts,
            mappingFloats = payload.mappingFloats,
        )
    }

    fun processNativeTelemetryEvent(
        kind: Int,
        channel: Int,
        data1: Int,
        data2: Int,
        pitchBend14: Int,
        handledNatively: Boolean,
        sysExLen: Int = 0,
        sysExBytes: ByteArray? = null,
        sysExOffset: Int = 0,
    ) {
        if (handledNatively) {
            when (kind) {
                0 -> _lastIncomingMidiEvent.value = "N$data1 ch${channel + 1} ($data2)"
                2 -> {
                    val norm = (data2 / 127.0f).coerceIn(0f, 1f)
                    _lastIncomingMidiEvent.value = "CC$data1=$data2 ch${channel + 1}"
                    recordLiveContinuous(data1, channel, norm)
                }
                4 -> {
                    val norm = ((pitchBend14 - 8192) / 8192.0f).coerceIn(-1f, 1f)
                    _lastIncomingMidiEvent.value = "PB ch${channel + 1}"
                    recordLiveContinuous(-2, channel, (norm + 1f) * 0.5f)
                }
            }
            return
        }

        when (kind) {
            0 -> processNoteOn(data1, data2, channel)
            1 -> processNoteOff(data1, channel)
            2 -> processCc(data1, (data2 / 127.0f).coerceIn(0f, 1f), channel)
            3 -> processProgramChange(data1, channel)
            4 -> processPitchBend(((pitchBend14 - 8192) / 8192.0f).coerceIn(-1f, 1f), channel)
            5 -> processChannelPressure((data1 / 127.0f).coerceIn(0f, 1f), channel)
            6 -> processPolyAftertouch(data1, data2, channel)
            8 -> processSystemTransport(0xFA)
            9 -> processSystemTransport(0xFB)
            10 -> processSystemTransport(0xFC)
            11 -> processSystemTransport(0xF6)
            12 -> processSongSelect(data1)
            13 -> processMmc(data1)
            14 -> if (sysExBytes != null && sysExLen > 0) {
                val hex = buildString(sysExLen * 2) {
                    for (i in 0 until sysExLen) {
                        val v = sysExBytes[sysExOffset + i].toInt() and 0x7F
                        append("0123456789ABCDEF"[v ushr 4])
                        append("0123456789ABCDEF"[v and 0x0F])
                    }
                }
                processSysEx(hex)
            }
        }
    }
}
