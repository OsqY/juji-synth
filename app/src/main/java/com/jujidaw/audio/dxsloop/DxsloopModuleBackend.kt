package com.jujidaw.audio.dxsloop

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
 * [SoundModuleBackend] bridging sloopDX (3 polyphonic 6-op DX7 tracks CH1..CH3 +
 * 16-sound FM drum machine CH4) into Juji DAW.
 */
object DxsloopModuleBackend : SoundModuleBackend {
    const val MODULE_ID = "dxsloop"
    const val CHANNEL_COUNT = 4
    const val MAX_TRACKS = 16

    override val moduleId: String = MODULE_ID
    override val displayName: String = "sloopDX"
    override val fm1Config: Fm1DeviceConfig = DXSLOOP_FM1_CONFIG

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
            ModulePageDescriptor(id = "dx7", title = "DX7 Timbre"),
            ModulePageDescriptor(id = "env", title = "Env & Filter"),
            ModulePageDescriptor(id = "mix", title = "Track Mix & FX"),
        )

    private val parameters =
        listOf(
            ModuleParamDescriptor(cc = 16, label = "Brightness", shortLabel = "BRT", pageId = "dx7", defaultValue = 64),
            ModuleParamDescriptor(cc = 17, label = "Feedback", shortLabel = "FBK", pageId = "dx7", defaultValue = 64),
            ModuleParamDescriptor(cc = 74, label = "Filter Cutoff", shortLabel = "CUT", pageId = "dx7", defaultValue = 127),
            ModuleParamDescriptor(cc = 71, label = "Filter Reso", shortLabel = "RES", pageId = "dx7", defaultValue = 0),
            ModuleParamDescriptor(
                cc = 73,
                label = "Attack Rate",
                shortLabel = "ATK",
                pageId = "env",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 75,
                label = "Decay Rate",
                shortLabel = "DEC",
                pageId = "env",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 72,
                label = "Release Rate",
                shortLabel = "REL",
                pageId = "env",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 5,
                label = "Portamento",
                shortLabel = "GLD",
                pageId = "env",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(cc = 7, label = "Part Level", shortLabel = "LVL", pageId = "mix", defaultValue = 104),
            ModuleParamDescriptor(cc = 10, label = "Part Pan", shortLabel = "PAN", pageId = "mix", defaultValue = 64),
            ModuleParamDescriptor(cc = 91, label = "Reverb Send", shortLabel = "REV", pageId = "mix", defaultValue = 36),
            ModuleParamDescriptor(cc = 94, label = "Delay Send", shortLabel = "DLY", pageId = "mix", defaultValue = 28),
        )

    private val fallbackPresets =
        listOf(
            ModulePresetEntry(program = 0, name = "EPIANO 1", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 1, name = "EPIANO 2", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 2, name = "FM BASS", category = PresetCategory.BASS),
            ModulePresetEntry(program = 3, name = "SLAP BASS", category = PresetCategory.BASS),
            ModulePresetEntry(program = 4, name = "SUB BASS", category = PresetCategory.BASS),
            ModulePresetEntry(program = 5, name = "BRASS", category = PresetCategory.LEADS),
            ModulePresetEntry(program = 6, name = "STRINGS", category = PresetCategory.PADS),
            ModulePresetEntry(program = 7, name = "GLASS PAD", category = PresetCategory.PADS),
            ModulePresetEntry(program = 8, name = "BELLS", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 9, name = "MARIMBA", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 10, name = "ORGAN", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 11, name = "CLAV", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 12, name = "PLUCK", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 13, name = "FLUTE", category = PresetCategory.LEADS),
            ModulePresetEntry(program = 14, name = "SAW LEAD", category = PresetCategory.LEADS),
            ModulePresetEntry(program = 15, name = "KOTO", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 16, name = "DEEP SUB", category = PresetCategory.BASS),
            ModulePresetEntry(program = 17, name = "808 SUB", category = PresetCategory.BASS),
            ModulePresetEntry(program = 18, name = "REESE", category = PresetCategory.BASS),
            ModulePresetEntry(program = 19, name = "INIT VOICE", category = PresetCategory.FX),
        )

    private val baseDescriptor =
        SoundModuleDescriptor(
            moduleId = MODULE_ID,
            displayName = displayName,
            shortName = "DXS",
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
                                category = p.engineName.ifBlank { PresetCategory.KEYS },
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
    ): String = "DXS ${DXSLOOP_FM1_CONFIG.channelBadgeLabel(channel)}"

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
