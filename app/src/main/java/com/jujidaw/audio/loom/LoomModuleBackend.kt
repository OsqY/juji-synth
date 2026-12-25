package com.jujidaw.audio.loom

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.model.PresetCategory
import com.jujidaw.project.ModuleChannelState
import com.jujidaw.project.ModulePageDescriptor
import com.jujidaw.project.ModuleParamDescriptor
import com.jujidaw.project.ModulePresetEntry
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.SoundModuleDescriptor
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * [SoundModuleBackend] bridging LOOM-8 (charlesvestal/fm1-loom) into Juji DAW.
 *
 * Exposes 8 independent track channels with per-track audio stems via `renderMultiBus`
 * and Quick CCs matching `app/midicc.c`.
 */
object LoomModuleBackend : SoundModuleBackend {
    const val MODULE_ID = "loom"
    const val CHANNEL_COUNT = 8
    const val MAX_TRACKS = 16

    override val moduleId: String = MODULE_ID
    override val displayName: String = "LOOM-8"
    override val fm1Config: Fm1DeviceConfig = LOOM_FM1_CONFIG

    override fun saveBinaryState(): ByteArray? = Fm1NativeBridge.saveBinaryState(MODULE_ID)

    override fun loadBinaryState(data: ByteArray): Boolean = Fm1NativeBridge.loadBinaryState(MODULE_ID, data)

    override fun isClockSyncEnabled(): Boolean = Fm1NativeBridge.isClockSyncEnabled(MODULE_ID)

    override fun setClockSync(enabled: Boolean): Boolean = Fm1NativeBridge.setClockSync(MODULE_ID, enabled)

    override fun isPlaying(): Boolean = Fm1NativeBridge.pollTelemetry(MODULE_ID)?.playing ?: false

    override fun stopPlayback() {
        Fm1NativeBridge.setPlay(MODULE_ID, false)
    }

    private val lock = Any()
    private val attachedChannelsByTrack = linkedMapOf<Int, Int>()
    private val programByChannel = IntArray(CHANNEL_COUNT) { 0 }
    private val ccByChannel = Array(CHANNEL_COUNT) { linkedMapOf<Int, Int>() }
    private var cachedNativeDescriptor: SoundModuleDescriptor? = null

    private val _stateRevision = MutableStateFlow(0L)
    override val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private val pages =
        listOf(
            ModulePageDescriptor(id = "mix", title = "Mix & Filter"),
            ModulePageDescriptor(id = "env", title = "Env & LFO"),
            ModulePageDescriptor(id = "fx", title = "FX Sends"),
        )

    private val parameters =
        listOf(
            ModuleParamDescriptor(cc = 7, label = "Level", shortLabel = "LVL", pageId = "mix", defaultValue = 100),
            ModuleParamDescriptor(cc = 10, label = "Pan", shortLabel = "PAN", pageId = "mix", defaultValue = 64),
            ModuleParamDescriptor(cc = 74, label = "Cutoff", shortLabel = "CUT", pageId = "mix", defaultValue = 100),
            ModuleParamDescriptor(cc = 71, label = "Resonance", shortLabel = "RES", pageId = "mix", defaultValue = 0),
            ModuleParamDescriptor(cc = 73, label = "Attack", shortLabel = "ATK", pageId = "env", defaultValue = 2),
            ModuleParamDescriptor(cc = 75, label = "Decay", shortLabel = "DEC", pageId = "env", defaultValue = 40),
            ModuleParamDescriptor(cc = 72, label = "Release", shortLabel = "REL", pageId = "env", defaultValue = 40),
            ModuleParamDescriptor(cc = 1, label = "LFO Amt", shortLabel = "LFO", pageId = "env", defaultValue = 0),
            ModuleParamDescriptor(cc = 76, label = "LFO Speed", shortLabel = "SPD", pageId = "env", defaultValue = 32),
            ModuleParamDescriptor(
                cc = 91,
                label = "Send 1 (FX I)",
                shortLabel = "FX1",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 93,
                label = "Send 2 (FX II)",
                shortLabel = "FX2",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 94,
                label = "Insert 1 Mix",
                shortLabel = "IN1",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 95,
                label = "Insert 2 Mix",
                shortLabel = "IN2",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
        )

    private val fallbackPresets =
        listOf(
            ModulePresetEntry(program = 0, name = "KNIT", category = PresetCategory.LEADS),
            ModulePresetEntry(program = 1, name = "RAYON", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 2, name = "JACQUARD", category = PresetCategory.PADS),
            ModulePresetEntry(program = 3, name = "ACID", category = PresetCategory.BASS),
        )

    private val baseDescriptor =
        SoundModuleDescriptor(
            moduleId = MODULE_ID,
            displayName = displayName,
            shortName = "LOOM",
            channelCount = CHANNEL_COUNT,
            pages = pages,
            parameters = parameters,
            presets = fallbackPresets,
        )

    override fun descriptor(): SoundModuleDescriptor {
        val booted = Fm1NativeBridge.isBooted(MODULE_ID)
        synchronized(lock) {
            cachedNativeDescriptor?.let { return it }
            if (booted) {
                val nativePresets = Fm1NativeBridge.loadPresets(MODULE_ID)
                if (nativePresets.isNotEmpty()) {
                    val mapped =
                        nativePresets.map { p ->
                            ModulePresetEntry(
                                program = p.program,
                                name = p.name,
                                category = p.engineName.ifBlank { PresetCategory.PADS },
                            )
                        }
                    val built = baseDescriptor.copy(presets = mapped)
                    cachedNativeDescriptor = built
                    return built
                }
            }
            return baseDescriptor
        }
    }

    override fun trackBadgeLabel(
        trackIndex: Int,
        channel: Int,
    ): String = "LOOM ${LOOM_FM1_CONFIG.channelBadgeLabel(channel)}"

    override fun attachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean {
        if (trackIndex !in 0 until MAX_TRACKS || channel !in 0 until CHANNEL_COUNT) return false
        synchronized(lock) {
            if (attachedChannelsByTrack.any { (track, ch) -> ch == channel && track != trackIndex }) {
                return false
            }
            if (SynthEngine.isLoaded && !Fm1NativeBridge.attachTrack(MODULE_ID, trackIndex, channel)) {
                return false
            }
            attachedChannelsByTrack[trackIndex] = channel
        }
        _stateRevision.update { it + 1L }
        return true
    }

    override fun detachTrack(trackIndex: Int) {
        synchronized(lock) {
            if (attachedChannelsByTrack.remove(trackIndex) == null) return
            if (SynthEngine.isLoaded) {
                Fm1NativeBridge.detachTrack(MODULE_ID, trackIndex)
            }
        }
        _stateRevision.update { it + 1L }
    }

    override fun isChannelOccupied(
        channel: Int,
        excludingTrackIndex: Int?,
    ): Boolean =
        if (channel !in 0 until CHANNEL_COUNT) {
            true
        } else {
            synchronized(lock) {
                attachedChannelsByTrack.any { (track, ch) -> ch == channel && track != excludingTrackIndex }
            }
        }

    override fun noteOn(
        trackIndex: Int,
        note: Int,
        velocity: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT) return false
        if (!Fm1NativeBridge.isBooted(MODULE_ID)) return true
        return Fm1NativeBridge.noteOn(MODULE_ID, channel, note.coerceIn(0, 127), velocity.coerceIn(0, 127))
    }

    override fun noteOff(
        trackIndex: Int,
        note: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT) return false
        if (!Fm1NativeBridge.isBooted(MODULE_ID)) return true
        return Fm1NativeBridge.noteOff(MODULE_ID, channel, note.coerceIn(0, 127))
    }

    override fun sendCc(
        trackIndex: Int,
        ccNumber: Int,
        value: Float,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT || ccNumber !in 0..127) return false
        val clamped = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        val raw7Bit = (clamped * 127f).roundToInt().coerceIn(0, 127)
        val delivered =
            if (Fm1NativeBridge.isBooted(MODULE_ID)) {
                Fm1NativeBridge.controlChange(MODULE_ID, channel, ccNumber, raw7Bit)
            } else {
                true
            }
        if (!delivered) return false
        synchronized(lock) {
            ccByChannel[channel][ccNumber] = raw7Bit
        }
        _stateRevision.update { it + 1L }
        return true
    }

    override fun pitchBend(
        trackIndex: Int,
        value: Float,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT) return false
        val clamped = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
        if (!Fm1NativeBridge.isBooted(MODULE_ID)) return true
        return Fm1NativeBridge.pitchBend(MODULE_ID, channel, clamped)
    }

    override fun programChange(
        trackIndex: Int,
        program: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT || program !in 0..127) return false
        val delivered =
            if (Fm1NativeBridge.isBooted(MODULE_ID)) {
                Fm1NativeBridge.programChange(MODULE_ID, channel, program)
            } else {
                true
            }
        if (!delivered) return false
        synchronized(lock) {
            programByChannel[channel] = program
        }
        _stateRevision.update { it + 1L }
        return true
    }

    override fun allNotesOff(
        trackIndex: Int,
        channel: Int,
    ) {
        if (!SynthEngine.isLoaded) return
        if (channel in 0 until CHANNEL_COUNT) {
            Fm1NativeBridge.allNotesOff(MODULE_ID, channel)
        } else {
            Fm1NativeBridge.panicAll(MODULE_ID)
        }
    }

    override fun currentCcValues(
        trackIndex: Int,
        channel: Int,
    ): Map<Int, Int> {
        if (channel !in 0 until CHANNEL_COUNT) return emptyMap()
        synchronized(lock) {
            return ccByChannel[channel].toMap()
        }
    }

    override fun currentProgram(
        trackIndex: Int,
        channel: Int,
    ): Int {
        if (channel !in 0 until CHANNEL_COUNT) return 0
        if (Fm1NativeBridge.isBooted(MODULE_ID)) {
            val live = Fm1NativeBridge.channelProgram(MODULE_ID, channel)
            if (live >= 0) return live
        }
        synchronized(lock) {
            return programByChannel[channel]
        }
    }

    override fun snapshotChannelStates(): Map<Int, ModuleChannelState> {
        val booted = Fm1NativeBridge.isBooted(MODULE_ID)
        val livePrograms =
            if (booted) {
                IntArray(CHANNEL_COUNT) { ch -> Fm1NativeBridge.channelProgram(MODULE_ID, ch) }
            } else {
                null
            }
        synchronized(lock) {
            return buildMap {
                for (ch in 0 until CHANNEL_COUNT) {
                    val prog = livePrograms?.get(ch)?.takeIf { it >= 0 } ?: programByChannel[ch]
                    val ccs = ccByChannel[ch]
                    if (prog != 0 || ccs.isNotEmpty()) {
                        put(ch, ModuleChannelState(program = prog, ccValues = ccs.toMap()))
                    }
                }
            }
        }
    }

    override fun restoreChannelStates(states: Map<Int, ModuleChannelState>) {
        val replay = mutableListOf<Pair<Int, ModuleChannelState>>()
        val resetDefaults = mutableListOf<Int>()
        synchronized(lock) {
            for (ch in 0 until CHANNEL_COUNT) {
                programByChannel[ch] = 0
                ccByChannel[ch].clear()
                val state = states[ch]
                if (state != null) {
                    val safeProg = state.program.coerceIn(0, 127)
                    val safeCcs =
                        state.ccValues
                            .filterKeys { it in 0..127 }
                            .mapValues { (_, v) -> v.coerceIn(0, 127) }
                    programByChannel[ch] = safeProg
                    ccByChannel[ch].putAll(safeCcs)
                    replay.add(ch to ModuleChannelState(program = safeProg, ccValues = safeCcs))
                } else {
                    resetDefaults.add(ch)
                }
            }
        }
        if (Fm1NativeBridge.isBooted(MODULE_ID)) {
            resetDefaults.forEach { ch -> Fm1NativeBridge.resetChannelDefault(MODULE_ID, ch) }
            replay.forEach { (ch, state) ->
                Fm1NativeBridge.programChange(MODULE_ID, ch, state.program)
                state.ccValues.forEach { (cc, raw) ->
                    Fm1NativeBridge.controlChange(MODULE_ID, ch, cc, raw)
                }
            }
        }
        _stateRevision.update { it + 1L }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            attachedChannelsByTrack.clear()
            for (ch in 0 until CHANNEL_COUNT) {
                programByChannel[ch] = 0
                ccByChannel[ch].clear()
            }
            cachedNativeDescriptor = null
        }
        _stateRevision.update { it + 1L }
    }
}
