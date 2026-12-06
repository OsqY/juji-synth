package com.jujidaw.audio.fimba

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
 * [SoundModuleBackend] bridging the vendored FiMba-1 modal kalimba & granular cloud
 * firmware into Juji DAW's track registry, Boxes rack, Shape view, Sound Catalogue,
 * MIDI routing, and per-module project autosave.
 */
object FimbaModuleBackend : SoundModuleBackend {
    const val MODULE_ID = "fimba"
    const val CHANNEL_COUNT = 1
    const val MAX_TRACKS = 16

    override val moduleId: String = MODULE_ID
    override val displayName: String = "FiMba-1"
    override val fm1Config: Fm1DeviceConfig = FIMBA_FM1_CONFIG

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
    private var program: Int = 0
    private val ccValues = linkedMapOf<Int, Int>()
    private var cachedNativeDescriptor: SoundModuleDescriptor? = null

    private val _stateRevision = MutableStateFlow(0L)
    override val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private val pages =
        listOf(
            ModulePageDescriptor(id = "tine", title = "Tine & Body"),
            ModulePageDescriptor(id = "space", title = "Space & Grain"),
        )

    private val parameters =
        listOf(
            // Tine & Body (kalimba ui.c midi_cc map)
            ModuleParamDescriptor(cc = 73, label = "Hardness", shortLabel = "HARD", pageId = "tine", defaultValue = 57),
            ModuleParamDescriptor(cc = 72, label = "Decay", shortLabel = "DCY", pageId = "tine", defaultValue = 64),
            ModuleParamDescriptor(cc = 74, label = "Tone", shortLabel = "TONE", pageId = "tine", defaultValue = 70),
            ModuleParamDescriptor(cc = 1, label = "Sound Hole (Wah)", shortLabel = "HOLE", pageId = "tine", defaultValue = 0),
            // Space & Grain
            ModuleParamDescriptor(
                cc = 91,
                label = "Plate Reverb",
                shortLabel = "REV",
                pageId = "space",
                defaultValue = 38,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 94,
                label = "Echo Delay",
                shortLabel = "DLY",
                pageId = "space",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 93,
                label = "Granular Cloud",
                shortLabel = "GRN",
                pageId = "space",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 64,
                label = "Sustain Pedal",
                shortLabel = "SUS",
                pageId = "space",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
        )

    private val fallbackPresets =
        listOf(
            ModulePresetEntry(program = 0, name = "Steel", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 1, name = "Brass", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 2, name = "Bronze", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 3, name = "Alumin.", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 4, name = "Bamboo", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 5, name = "Glass", category = PresetCategory.KEYS),
        )

    private val baseDescriptor =
        SoundModuleDescriptor(
            moduleId = MODULE_ID,
            displayName = displayName,
            shortName = "FIMBA",
            channelCount = CHANNEL_COUNT,
            pages = pages,
            parameters = parameters,
            presets = fallbackPresets,
        )

    override fun descriptor(): SoundModuleDescriptor {
        synchronized(lock) {
            cachedNativeDescriptor?.let { return it }
            if (Fm1NativeBridge.isBooted(MODULE_ID)) {
                val nativePresets = Fm1NativeBridge.loadPresets(MODULE_ID)
                if (nativePresets.isNotEmpty()) {
                    val mapped =
                        nativePresets.map { p ->
                            ModulePresetEntry(
                                program = p.program,
                                name = p.name,
                                category = if (p.name.contains("Glass", ignoreCase = true)) PresetCategory.KEYS else PresetCategory.PLUCKS,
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

    override fun attachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean {
        if (trackIndex !in 0 until MAX_TRACKS || channel !in 0 until CHANNEL_COUNT) return false
        synchronized(lock) {
            if (attachedChannelsByTrack.any { (track, ch) -> ch == channel && track != trackIndex }) {
                return false
            }
            // Calls Fm1ModuleHost::ensureBooted() in native C++ when lazy-booted on first attach.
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
            if (Fm1NativeBridge.isBooted(MODULE_ID)) {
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
            ccValues[ccNumber] = raw7Bit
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
            this.program = program % fallbackPresets.size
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
            return ccValues.toMap()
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
            return program
        }
    }

    override fun snapshotChannelStates(): Map<Int, ModuleChannelState> {
        val liveProgram =
            if (Fm1NativeBridge.isBooted(MODULE_ID)) {
                Fm1NativeBridge.channelProgram(MODULE_ID, 0).takeIf { it >= 0 }
            } else {
                null
            }
        synchronized(lock) {
            val resolvedProgram = liveProgram ?: program
            if (resolvedProgram == 0 && ccValues.isEmpty()) return emptyMap()
            return mapOf(0 to ModuleChannelState(program = resolvedProgram, ccValues = ccValues.toMap()))
        }
    }

    override fun restoreChannelStates(states: Map<Int, ModuleChannelState>) {
        val state = states[0]
        synchronized(lock) {
            program = 0
            ccValues.clear()
            if (state != null) {
                program = state.program.coerceIn(0, 127) % fallbackPresets.size
                ccValues.putAll(
                    state.ccValues
                        .filterKeys { it in 0..127 }
                        .mapValues { (_, v) -> v.coerceIn(0, 127) },
                )
            }
        }
        if (Fm1NativeBridge.isBooted(MODULE_ID)) {
            if (state == null) {
                Fm1NativeBridge.resetChannelDefault(MODULE_ID, 0)
            } else {
                val safeProg = state.program.coerceIn(0, 127)
                Fm1NativeBridge.programChange(MODULE_ID, 0, safeProg)
                state.ccValues.forEach { (cc, raw) ->
                    if (cc in 0..127) {
                        Fm1NativeBridge.controlChange(MODULE_ID, 0, cc, raw.coerceIn(0, 127))
                    }
                }
            }
        }
        _stateRevision.update { it + 1L }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            attachedChannelsByTrack.clear()
            program = 0
            ccValues.clear()
            cachedNativeDescriptor = null
        }
        _stateRevision.update { it + 1L }
    }
}
