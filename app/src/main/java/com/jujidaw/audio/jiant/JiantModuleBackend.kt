package com.jujidaw.audio.jiant

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.JIANT_FM1_CONFIG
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
 * [SoundModuleBackend] bridging the vendored JIANT FM-1 sound module (6 multitimbral
 * MIDI channels) into Juji DAW's track registry, Shape device view, Sound Catalogue,
 * MIDI controller routing, and project autosave/load.
 */
object JiantModuleBackend : SoundModuleBackend {
    const val MODULE_ID = "jiant"
    const val CHANNEL_COUNT = 6
    const val MAX_TRACKS = 16

    override val moduleId: String = MODULE_ID
    override val displayName: String = "JIANT FM"
    override val fm1Config: Fm1DeviceConfig = JIANT_FM1_CONFIG

    override fun saveBinaryState(): ByteArray? = JiantNativeBridge.saveBinaryState()

    override fun loadBinaryState(data: ByteArray): Boolean = JiantNativeBridge.loadBinaryState(data)

    override fun isClockSyncEnabled(): Boolean = JiantNativeBridge.isClockSyncEnabled()

    override fun setClockSync(enabled: Boolean): Boolean = JiantNativeBridge.setClockSync(enabled)

    override fun isPlaying(): Boolean = JiantNativeBridge.pollTelemetry()?.playing ?: false

    override fun stopPlayback() {
        JiantNativeBridge.setPlay(false)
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
            ModulePageDescriptor(id = "edit1", title = "Engine 1"),
            ModulePageDescriptor(id = "edit2", title = "Engine 2"),
            ModulePageDescriptor(id = "tone", title = "Filter & Env"),
            ModulePageDescriptor(id = "fx", title = "FX & Mix"),
        )

    private val parameters =
        listOf(
            // Page 1: EDIT 1 (E1-E4 -> CC16-19)
            ModuleParamDescriptor(cc = 16, label = "Engine E1", shortLabel = "E1", pageId = "edit1", defaultValue = 64),
            ModuleParamDescriptor(cc = 17, label = "Engine E2", shortLabel = "E2", pageId = "edit1", defaultValue = 64),
            ModuleParamDescriptor(cc = 18, label = "Engine E3", shortLabel = "E3", pageId = "edit1", defaultValue = 64),
            ModuleParamDescriptor(cc = 19, label = "Engine E4", shortLabel = "E4", pageId = "edit1", defaultValue = 64),
            // Page 2: EDIT 2 (E5-E8 -> CC20-23)
            ModuleParamDescriptor(
                cc = 20,
                label = "Engine E5",
                shortLabel = "E5",
                pageId = "edit2",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 21,
                label = "Engine E6",
                shortLabel = "E6",
                pageId = "edit2",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 22,
                label = "Engine E7",
                shortLabel = "E7",
                pageId = "edit2",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 23,
                label = "Engine E8",
                shortLabel = "E8",
                pageId = "edit2",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            // Page 3: Filter & Amp Envelope (JIANT fixed CCs 71-75, 102-103, 105)
            ModuleParamDescriptor(cc = 74, label = "Brightness", shortLabel = "CUT", pageId = "tone", defaultValue = 96),
            ModuleParamDescriptor(
                cc = 71,
                label = "Resonance",
                shortLabel = "RES",
                pageId = "tone",
                defaultValue = 16,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(cc = 102, label = "Post Cutoff", shortLabel = "FCUT", pageId = "tone", defaultValue = 110),
            ModuleParamDescriptor(
                cc = 103,
                label = "Post Res",
                shortLabel = "FRES",
                pageId = "tone",
                defaultValue = 16,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 73,
                label = "Attack",
                shortLabel = "ATK",
                pageId = "tone",
                defaultValue = 4,
                accentRole = ModuleParamDescriptor.AccentRole.MODULATION,
            ),
            ModuleParamDescriptor(
                cc = 75,
                label = "Decay",
                shortLabel = "DEC",
                pageId = "tone",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.MODULATION,
            ),
            ModuleParamDescriptor(
                cc = 105,
                label = "Sustain",
                shortLabel = "SUS",
                pageId = "tone",
                defaultValue = 96,
                accentRole = ModuleParamDescriptor.AccentRole.MODULATION,
            ),
            ModuleParamDescriptor(
                cc = 72,
                label = "Release",
                shortLabel = "REL",
                pageId = "tone",
                defaultValue = 48,
                accentRole = ModuleParamDescriptor.AccentRole.MODULATION,
            ),
            // Page 4: FX & Mix (JIANT fixed CCs 5, 7, 10, 91, 93, 94, 104)
            ModuleParamDescriptor(cc = 7, label = "Level", shortLabel = "LVL", pageId = "fx", defaultValue = 104),
            ModuleParamDescriptor(
                cc = 10,
                label = "Pan",
                shortLabel = "PAN",
                pageId = "fx",
                defaultValue = 64,
                accentRole = ModuleParamDescriptor.AccentRole.SECONDARY,
            ),
            ModuleParamDescriptor(
                cc = 5,
                label = "Glide",
                shortLabel = "GLID",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.MODULATION,
            ),
            ModuleParamDescriptor(
                cc = 104,
                label = "Drive",
                shortLabel = "DIST",
                pageId = "fx",
                defaultValue = 0,
                accentRole = ModuleParamDescriptor.AccentRole.FX,
            ),
            ModuleParamDescriptor(
                cc = 93,
                label = "Chorus",
                shortLabel = "CHOR",
                pageId = "fx",
                defaultValue = 24,
                accentRole = ModuleParamDescriptor.AccentRole.FX,
            ),
            ModuleParamDescriptor(
                cc = 94,
                label = "Delay",
                shortLabel = "DLY",
                pageId = "fx",
                defaultValue = 28,
                accentRole = ModuleParamDescriptor.AccentRole.FX,
            ),
            ModuleParamDescriptor(
                cc = 91,
                label = "Reverb",
                shortLabel = "REV",
                pageId = "fx",
                defaultValue = 36,
                accentRole = ModuleParamDescriptor.AccentRole.FX,
            ),
        )

    private val fallbackPresets =
        listOf(
            ModulePresetEntry(program = 0, name = "FM Init", category = PresetCategory.KEYS),
            ModulePresetEntry(program = 1, name = "Sub Bass", category = PresetCategory.BASS),
            ModulePresetEntry(program = 2, name = "Brass Lead", category = PresetCategory.LEADS),
            ModulePresetEntry(program = 3, name = "Glass Pad", category = PresetCategory.PADS),
            ModulePresetEntry(program = 4, name = "FM Marimba", category = PresetCategory.PLUCKS),
            ModulePresetEntry(program = 5, name = "Kit 01", category = PresetCategory.DRUMS),
        )

    private val baseDescriptor =
        SoundModuleDescriptor(
            moduleId = MODULE_ID,
            displayName = displayName,
            shortName = "JIANT",
            channelCount = CHANNEL_COUNT,
            maxActiveChannels = CHANNEL_COUNT,
            pages = pages,
            parameters = parameters,
            presets = fallbackPresets,
        )

    override fun descriptor(): SoundModuleDescriptor {
        synchronized(lock) {
            cachedNativeDescriptor?.let { return it }
            if (JiantNativeBridge.isBooted()) {
                val nativePresets = JiantNativeBridge.loadPresets()
                if (nativePresets.isNotEmpty()) {
                    val entries =
                        nativePresets.map { preset ->
                            ModulePresetEntry(
                                program = preset.program.coerceIn(0, 127),
                                name = preset.name,
                                category = inferCategory(preset.engineName, preset.name),
                            )
                        }
                    val built = baseDescriptor.copy(presets = entries)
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
            if (SynthEngine.isLoaded && !JiantNativeBridge.attachTrack(trackIndex, channel)) {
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
            JiantNativeBridge.detachTrack(trackIndex)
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
        if (!JiantNativeBridge.isBooted()) return true
        return JiantNativeBridge.noteOn(channel, note.coerceIn(0, 127), velocity.coerceIn(0, 127))
    }

    override fun noteOff(
        trackIndex: Int,
        note: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT) return false
        if (!JiantNativeBridge.isBooted()) return true
        return JiantNativeBridge.noteOff(channel, note.coerceIn(0, 127))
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
            if (JiantNativeBridge.isBooted()) {
                JiantNativeBridge.controlChange(channel, ccNumber, raw7Bit)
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
        if (!JiantNativeBridge.isBooted()) return true
        return JiantNativeBridge.pitchBend(channel, clamped)
    }

    override fun programChange(
        trackIndex: Int,
        program: Int,
        channel: Int,
    ): Boolean {
        if (channel !in 0 until CHANNEL_COUNT || program !in 0..127) return false
        val delivered =
            if (JiantNativeBridge.isBooted()) {
                JiantNativeBridge.programChange(channel, program)
            } else {
                true
            }
        if (!delivered) return false
        synchronized(lock) {
            programByChannel[channel] = program
            ccByChannel[channel].clear()
        }
        _stateRevision.update { it + 1L }
        return true
    }

    override fun allNotesOff(
        trackIndex: Int,
        channel: Int,
    ) {
        if (channel in 0 until CHANNEL_COUNT) {
            JiantNativeBridge.allNotesOff(channel)
        } else {
            JiantNativeBridge.panicAll()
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
        if (JiantNativeBridge.isBooted()) {
            val live = JiantNativeBridge.channelProgram(channel)
            if (live >= 0) return live
        }
        synchronized(lock) {
            return programByChannel[channel]
        }
    }

    override fun snapshotChannelStates(): Map<Int, ModuleChannelState> {
        synchronized(lock) {
            return buildMap {
                for (ch in 0 until CHANNEL_COUNT) {
                    val prog = programByChannel[ch]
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
                    // Reset omitted channels to their distinct per-channel factory defaults (T1..T6).
                    resetDefaults.add(ch)
                }
            }
        }
        if (JiantNativeBridge.isBooted()) {
            resetDefaults.forEach { ch ->
                JiantNativeBridge.resetChannelDefault(ch)
            }
            replay.forEach { (ch, state) ->
                JiantNativeBridge.programChange(ch, state.program)
                state.ccValues.forEach { (cc, raw) ->
                    JiantNativeBridge.controlChange(ch, cc, raw)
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

    private fun inferCategory(
        engineName: String,
        presetName: String,
    ): String {
        val upper = "${engineName.uppercase()} ${presetName.uppercase()}"
        return when {
            "DRUM" in upper || "KICK" in upper || "SNARE" in upper || "KIT" in upper -> PresetCategory.DRUMS
            "BASS" in upper -> PresetCategory.BASS
            "PAD" in upper || "STR" in upper || "CHOIR" in upper -> PresetCategory.PADS
            "PLUCK" in upper || "BELL" in upper || "MARIMBA" in upper || "KOTO" in upper || "STRING" in upper ->
                PresetCategory.PLUCKS
            "WHEEL" in upper || "ORGAN" in upper || "EP" in upper || "KEY" in upper || "PIANO" in upper ->
                PresetCategory.KEYS
            "NOISE" in upper || "FX" in upper || "ANIMAL" in upper -> PresetCategory.FX
            else -> PresetCategory.LEADS
        }
    }
}
