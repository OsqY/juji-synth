package com.jujidaw.audio.screw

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
 * [SoundModuleBackend] bridging SCREW-1 (MIT Chopped & Screwed Sampler + 808 Groovebox) into Juji DAW.
 *
 * MIDI Notes:
 * - 36..51: Slices 1..16
 * - 52..59: 8 Screw Performance FX (Double-Chop, Stutter 1/4/1/8/1/16, Tape Brake, Reverse, Drop, Half-Time)
 * - 60..62: 808 Boom, Screw Snare, Hi-Hat
 */
object ScrewModuleBackend : SoundModuleBackend {
    const val MODULE_ID = "screw"
    const val CHANNEL_COUNT = 1
    const val MAX_TRACKS = 16

    override val moduleId: String = MODULE_ID
    override val displayName: String = "SCREW-1"
    override val fm1Config: Fm1DeviceConfig = SCREW_FM1_CONFIG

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
            ModulePageDescriptor(id = "tape", title = "Tape & Chop"),
            ModulePageDescriptor(id = "drums", title = "808 & Lo-Fi"),
            ModulePageDescriptor(id = "fx", title = "Syrup & Echo"),
        )

    private val parameters =
        listOf(
            ModuleParamDescriptor(cc = 16, label = "Screw Speed", shortLabel = "SCREW", pageId = "tape", defaultValue = 40),
            ModuleParamDescriptor(cc = 74, label = "Tape Warmth", shortLabel = "TAPE", pageId = "tape", defaultValue = 96),
            ModuleParamDescriptor(cc = 17, label = "Chop Size", shortLabel = "CHOP", pageId = "tape", defaultValue = 50),
            ModuleParamDescriptor(cc = 20, label = "Brake Speed", shortLabel = "BRAKE", pageId = "tape", defaultValue = 64),
            ModuleParamDescriptor(cc = 22, label = "Playback Mode (Chop, Melody, Song)", shortLabel = "MODE", pageId = "tape", defaultValue = 0),
            ModuleParamDescriptor(cc = 23, label = "Auto-Slice Mode (Even or Transient)", shortLabel = "SLICE", pageId = "tape", defaultValue = 0),
            ModuleParamDescriptor(cc = 24, label = "Sample Mute", shortLabel = "SAMPLE", pageId = "tape", defaultValue = 0),
            ModuleParamDescriptor(cc = 7, label = "808 & Drum Mix", shortLabel = "808", pageId = "drums", defaultValue = 96),
            ModuleParamDescriptor(cc = 25, label = "Drum Mute", shortLabel = "DRUMS", pageId = "drums", defaultValue = 0),
            ModuleParamDescriptor(cc = 72, label = "808 Decay", shortLabel = "DECAY", pageId = "drums", defaultValue = 90),
            ModuleParamDescriptor(cc = 18, label = "Tape Wow", shortLabel = "WOW", pageId = "drums", defaultValue = 34),
            ModuleParamDescriptor(cc = 19, label = "12-Bit Crunch", shortLabel = "CRUNCH", pageId = "drums", defaultValue = 22),
            ModuleParamDescriptor(
                cc = 91,
                label = "Syrup Wash",
                shortLabel = "SYRUP",
                pageId = "fx",
                defaultValue = 56,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 94,
                label = "Echo Feedback",
                shortLabel = "ECHO",
                pageId = "fx",
                defaultValue = 62,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 93,
                label = "Echo Time",
                shortLabel = "TIME",
                pageId = "fx",
                defaultValue = 78,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 21,
                label = "Vinyl Crackle",
                shortLabel = "VINYL",
                pageId = "fx",
                defaultValue = 18,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
        )

    private val fallbackPresets =
        listOf(
            "H-TOWN BOUNCE",
            "DOUBLE CHOP",
            "SYRUP SLOW JAM",
            "MEMPHIS STUT",
            "BRAKE & DROP",
            "TRILL 808 ROLL",
            "REVERSE SWIRL",
            "FREE CHOP BLANK",
            "PURPLE LEAN",
            "SCREW TAPE CUT",
            "CANDY PAINT",
            "SWANG & BANG",
            "DIRTY SOUTH 3/4",
            "PHONK CHOPPER",
            "PHANTOM BRAKE",
            "CHOPPED OUTRO",
        ).mapIndexed { i, name ->
            ModulePresetEntry(program = i, name = name, category = PresetCategory.DRUMS)
        }

    private val baseDescriptor =
        SoundModuleDescriptor(
            moduleId = MODULE_ID,
            displayName = displayName,
            shortName = "SCREW",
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
                                category = p.engineName.ifBlank { PresetCategory.DRUMS },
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
    ): String = "SCREW ${SCREW_FM1_CONFIG.channelBadgeLabel(channel)}"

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
