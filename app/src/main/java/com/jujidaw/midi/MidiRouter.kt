package com.jujidaw.midi

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.fm1.Fm1NativeBridge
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
    private data class Key(val moduleId: String, val role: Int, val ccNumber: Int)

    private data class State(var lastRaw: Int, var remainder: Int = 0)

    private val lock = Any()
    private val states = HashMap<Key, State>()

    fun prime(
        moduleId: String,
        role: Int,
        ccNumber: Int,
        normalizedValue: Float,
    ) {
        if (!normalizedValue.isFinite()) return
        val raw = (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
        synchronized(lock) {
            states[Key(moduleId, role, ccNumber)] = State(lastRaw = raw, remainder = 0)
        }
    }

    fun consumeSteps(
        moduleId: String,
        role: Int,
        ccNumber: Int,
        normalizedValue: Float,
    ): Int {
        if (!normalizedValue.isFinite()) return 0
        val raw = (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
        synchronized(lock) {
            val key = Key(moduleId, role, ccNumber)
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
    private data class LearnSettlingSnapshot(
        val ccNumber: Int,
        val baselineRaw: Int,
        val atMs: Long,
    )

    private val activePulseTokens = HashMap<MidiTarget.Fm1ButtonTarget, Long>()
    private val activePulseJobs = HashMap<MidiTarget.Fm1ButtonTarget, Job>()
    private val nextPulseToken = AtomicLong(0L)
    private val lastDispatchedBank = AtomicReference<String?>(null)
    private val lastContinuousLearn = AtomicReference<LearnSettlingSnapshot?>(null)

    // ── Mappings ───────────────────────────────────────────────────────────
    private val mappingsLock = Any()
    private val mutationEpoch = AtomicLong(0L)
    private val _mappings = MutableStateFlow<List<MidiMapping>>(emptyList())

    /** Reactive stream of all active app-wide MIDI CC→target mappings across all engine banks. */
    val mappings: StateFlow<List<MidiMapping>> = _mappings.asStateFlow()

    // ── Learn mode ─────────────────────────────────────────────────────────
    private val _learnTarget = AtomicReference<MidiTarget?>(null)

    /** Whether the router is waiting for the next CC to capture. */
    val isLearning: Boolean get() = _learnTarget.get() != null

    /** The target that will be assigned to the next CC (null when idle). */
    val learnTarget: MidiTarget? get() = _learnTarget.get()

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
                if (mutationEpoch.get() == 0L) {
                    _mappings.value = initial
                }
            }
        }
    }

    /** Replace mappings and persist the new snapshot. */
    fun replaceMappings(mappings: List<MidiMapping>) {
        releaseHeldMidiButtons()
        synchronized(mappingsLock) {
            mutationEpoch.incrementAndGet()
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
                if (existing.triggerNote != null ||
                    existing.triggerMmc != null ||
                    existing.triggerRealtime != null ||
                    existing.triggerProgram != null
                ) {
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
        // Allow mapping hardware drum pads (Note On) directly to FM-1 panel buttons during MIDI Learn.
        val candidateLearn = _learnTarget.get()
        if (candidateLearn is MidiTarget.Fm1ButtonTarget && _learnTarget.compareAndSet(candidateLearn, null)) {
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
    private fun shouldIgnoreLearnJitter(
        ccNumber: Int,
        normalizedValue: Float,
        armedTarget: MidiTarget,
    ): Boolean {
        if (armedTarget is MidiTarget.Fm1ButtonTarget) return false
        val snap = lastContinuousLearn.get() ?: return false
        if (ccNumber != snap.ccNumber) return false
        val elapsed = clockTimeMs() - snap.atMs
        if (elapsed < 0L || elapsed >= 1500L) return false
        val raw =
            if (normalizedValue.isFinite()) {
                (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
            } else {
                return true
            }
        return abs(raw - snap.baselineRaw) <= 4
    }

    fun processCc(
        ccNumber: Int,
        value: Float,
        @Suppress("UNUSED_PARAMETER") channel: Int = 0,
    ) {
        // ── Learn capture (with trailing-pot jitter protection) ─────────
        val armedTarget = _learnTarget.get()
        if (armedTarget != null && value.isFinite() && !shouldIgnoreLearnJitter(ccNumber, value, armedTarget)) {
            if (_learnTarget.compareAndSet(armedTarget, null)) {
                val pulseOnEdge =
                    armedTarget is MidiTarget.Fm1ButtonTarget && value < 0.5f
                completeLearnCapture(
                    ccNumber = ccNumber,
                    normalizedValue = value,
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
        val snapshot = _mappings.value
        val engineMapping =
            snapshot.firstOrNull {
                it.triggerNote == null &&
                    it.triggerMmc == null &&
                    it.triggerRealtime == null &&
                    it.triggerProgram == null &&
                    it.ccNumber == ccNumber &&
                    it.effectiveBankId() == activeBank
            }
        if (engineMapping != null) {
            applyMapping(engineMapping, value)
            return
        }
        val globalMapping =
            snapshot.firstOrNull {
                it.triggerNote == null &&
                    it.triggerMmc == null &&
                    it.triggerRealtime == null &&
                    it.triggerProgram == null &&
                    it.ccNumber == ccNumber &&
                    it.effectiveBankId() == MIDI_BANK_GLOBAL
            }
        if (globalMapping != null) {
            applyMapping(globalMapping, value)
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
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && _learnTarget.compareAndSet(armedLearn, null)) {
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
            pulseFm1Button(mappedButton)
            return
        }

        val effectiveTrack = focusedTrackIndex ?: activeTrackProvider()
        programChangeSender(effectiveTrack, clampedProgram)
    }

    // ── MMC & Real-time transport buttons ──────────────────────────────────

    /** Route MIDI Machine Control (`F0 7F <dev> 06 <cmd> F7`) button presses to armed/mapped panel buttons. */
    fun processMmc(command: Int) {
        val cmd = command and 0x7F
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && _learnTarget.compareAndSet(armedLearn, null)) {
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
        if (mappedButton != null) {
            pulseFm1Button(mappedButton)
        }
    }

    /** Route single-byte MIDI System Real-Time transport (`0xFA` Start, `0xFB` Continue, `0xFC` Stop). */
    fun processSystemTransport(status: Int) {
        if (status !in 0xFA..0xFC) return
        val armedLearn = _learnTarget.get()
        if (armedLearn is MidiTarget.Fm1ButtonTarget && _learnTarget.compareAndSet(armedLearn, null)) {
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
        if (mappedButton != null) {
            pulseFm1Button(mappedButton)
        }
    }

    // ── Pitch bend ─────────────────────────────────────────────────────────

    /** Route MIDI Pitch Bend (-1 … +1), or capture it as [PITCH_BEND_VIRTUAL_CC] during learn. */
    fun processPitchBend(
        value: Float,
        @Suppress("UNUSED_PARAMETER") channel: Int = 0,
    ) {
        val clamped = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
        val normalized01 = (clamped + 1f) * 0.5f

        val armedTarget = _learnTarget.get()
        if (armedTarget != null && value.isFinite() && !shouldIgnoreLearnJitter(PITCH_BEND_VIRTUAL_CC, normalized01, armedTarget)) {
            if (_learnTarget.compareAndSet(armedTarget, null)) {
                completeLearnCapture(
                    ccNumber = PITCH_BEND_VIRTUAL_CC,
                    normalizedValue = normalized01,
                    capturedTarget = armedTarget,
                )
                return
            }
        }

        val activeBank = activeEngineBankId()
        val snapshot = _mappings.value
        val pbMapping =
            snapshot.firstOrNull {
                it.triggerNote == null &&
                    it.triggerMmc == null &&
                    it.triggerRealtime == null &&
                    it.triggerProgram == null &&
                    it.ccNumber == PITCH_BEND_VIRTUAL_CC &&
                    it.effectiveBankId() == activeBank
            } ?: snapshot.firstOrNull {
                it.triggerNote == null &&
                    it.triggerMmc == null &&
                    it.triggerRealtime == null &&
                    it.triggerProgram == null &&
                    it.ccNumber == PITCH_BEND_VIRTUAL_CC &&
                    it.effectiveBankId() == MIDI_BANK_GLOBAL
            }
        if (pbMapping != null) {
            applyMapping(pbMapping, normalized01)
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
        pulseOnAnyCcEdge: Boolean = false,
        capturedTarget: MidiTarget,
    ) {
        if (capturedTarget !is MidiTarget.Fm1ButtonTarget &&
            ccNumber >= 0 &&
            triggerNote == null &&
            triggerMmc == null &&
            triggerRealtime == null &&
            triggerProgram == null
        ) {
            val raw =
                if (normalizedValue.isFinite()) {
                    (normalizedValue.coerceIn(0f, 1f) * 127f).roundToInt().coerceIn(0, 127)
                } else {
                    0
                }
            lastContinuousLearn.set(
                LearnSettlingSnapshot(
                    ccNumber = ccNumber,
                    baselineRaw = raw,
                    atMs = clockTimeMs(),
                ),
            )
        } else {
            lastContinuousLearn.set(null)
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
                pulseOnAnyCcEdge = pulseOnAnyCcEdge,
            )
        upsertMappingInMemory(mapping)
        persistScope.launch {
            mappingStore.addMapping(mapping)
        }

        when (capturedTarget) {
            is MidiTarget.Fm1EncoderTarget -> {
                encoderDeltaTracker.prime(capturedTarget.moduleId, capturedTarget.role, ccNumber, normalizedValue)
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

    /** Enter learn mode for the given [target]. */
    fun startLearn(target: MidiTarget) {
        _learnTarget.set(target)
    }

    /** Cancel learn mode without capturing. */
    fun stopLearn() {
        _learnTarget.set(null)
    }

    // ── Mapping helpers ────────────────────────────────────────────────────

    /** Apply a [MidiMapping] (including its range clamping) to the engine. */
    fun applyMapping(
        mapping: MidiMapping,
        rawValue: Float,
    ) {
        val target = mapping.effectiveTarget()
        if (target is MidiTarget.Fm1ButtonTarget && mapping.pulseOnAnyCcEdge) {
            pulseFm1Button(target)
            return
        }
        val clamped = if (rawValue.isFinite()) rawValue.coerceIn(0f, 1f) else 0f
        val scaled = mapping.minValue + clamped * (mapping.maxValue - mapping.minValue)
        applyValueToTarget(target, scaled, mapping.ccNumber)
    }

    /**
     * Apply a normalised [value] (0…1 unless otherwise specified) directly
     * to the given [target] without any mapping table lookup.
     */
    fun applyValueToTarget(
        target: MidiTarget,
        value: Float,
        sourceCc: Int = -1,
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
                FeluccaTrackSessionStore.setParam(target.track, param, value.coerceIn(0f, 1f))
            }

            is MidiTarget.ModuleCcTarget -> {
                moduleCcSender(
                    target.moduleId,
                    target.channel,
                    target.ccNumber,
                    value.coerceIn(0f, 1f),
                )
            }

            is MidiTarget.Fm1EncoderTarget -> {
                val steps =
                    encoderDeltaTracker.consumeSteps(
                        moduleId = target.moduleId,
                        role = target.role,
                        ccNumber = sourceCc,
                        normalizedValue = value,
                    )
                if (steps != 0) {
                    fm1EncoderTurner(target.moduleId, target.role, steps)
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
}
