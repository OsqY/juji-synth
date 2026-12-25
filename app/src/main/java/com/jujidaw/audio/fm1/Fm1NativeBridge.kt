package com.jujidaw.audio.fm1

import com.jujidaw.audio.SynthEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Raw factory preset tuple read from any native FM-1 firmware module. */
data class Fm1NativePreset(
    val program: Int,
    val name: String,
    val engineName: String,
)

/** Live hardware LED, transport, & selected-track telemetry from any FM-1 firmware module. */
data class Fm1Telemetry(
    val ledButtons: Int = 0,
    val ledKeys: Int = 0,
    val playing: Boolean = false,
    val bpm: Int = 120,
    val voicesSounding: Int = 0,
    val selectedTrack: Int = 0,
)

/** Coalesced UI snapshot polled in a single JNI round-trip for [Fm1GrooveboxView]. */
data class Fm1UiSnapshot(
    val telemetry: Fm1Telemetry = Fm1Telemetry(),
    val channelProgram: Int = -1,
    val clockSyncEnabled: Boolean = false,
    val isResampling: Boolean = false,
    val resampleProgressFrames: Int = 0,
    val resampleTargetFrames: Int = 0,
)

/**
 * Parameterized JNI bridge to C++ `Fm1ModuleHost` instances keyed by `moduleId`.
 *
 * Every call guards on [SynthEngine.isLoaded] so pure-JVM unit tests run safely
 * without loading `libjujisynth.so`.
 */
object Fm1NativeBridge {
    const val SCREEN_WIDTH = 240
    const val SCREEN_HEIGHT = 240
    const val SCREEN_PIXELS = SCREEN_WIDTH * SCREEN_HEIGHT
    const val KEY_COUNT = 27

    // Standard Felucca/FM-1 hardware button bit indices (panel.c B_* enum order).
    const val BTN_FX = 0
    const val BTN_SCL = 1
    const val BTN_ENV = 2
    const val BTN_LFO = 3
    const val BTN_EDIT = 4
    const val BTN_GLO = 5
    const val BTN_HOME = 6
    const val BTN_SAVE = 7
    const val BTN_ARP = 8
    const val BTN_SEQ = 9
    const val BTN_PLAY = 10
    const val BTN_REC = 11
    const val BTN_OCTDN = 12
    const val BTN_OCTUP = 13

    // Standard Felucca/FM-1 encoder role indices (panel.c EN_* enum order).
    const val ENC_SELECT = 0
    const val ENC_ALGO = 1
    const val ENC_PRESET = 2
    const val ENC_K1 = 3
    const val ENC_K2 = 4
    const val ENC_K3 = 5
    const val ENC_K4 = 6

    private val buttonMaskLock = Any()
    private val touchButtonMasks = HashMap<String, Int>()
    private val midiButtonMasks = HashMap<String, Int>()
    private val _midiHeldButtonsFlow = MutableStateFlow<Map<String, Int>>(emptyMap())
    val midiHeldButtonsFlow: StateFlow<Map<String, Int>> = _midiHeldButtonsFlow.asStateFlow()

    private val encoderVisualLock = Any()
    private val encoderVisualAngles = HashMap<Pair<String, Int>, Float>()
    private val _encoderAnglesFlow = MutableStateFlow<Map<Pair<String, Int>, Float>>(emptyMap())
    val encoderAnglesFlow: StateFlow<Map<Pair<String, Int>, Float>> = _encoderAnglesFlow.asStateFlow()

    private val ready: Boolean
        get() = SynthEngine.isLoaded

    fun ensureBooted(moduleId: String): Boolean =
        ready && moduleId.isNotBlank() && runCatching { nativeEnsureBooted(moduleId) }.getOrDefault(false)

    fun isBooted(moduleId: String): Boolean =
        ready && moduleId.isNotBlank() && runCatching { nativeIsBooted(moduleId) }.getOrDefault(false)

    fun firmwareVersion(moduleId: String): String =
        if (!ready || moduleId.isBlank()) "JVM-STUB" else runCatching { nativeVersion(moduleId) }.getOrNull().orEmpty()

    fun presetCount(moduleId: String): Int =
        if (!ready || moduleId.isBlank()) 0 else runCatching { nativePresetCount(moduleId) }.getOrDefault(0)

    fun presetName(
        moduleId: String,
        index: Int,
    ): String =
        if (!ready || moduleId.isBlank()) "" else runCatching { nativePresetName(moduleId, index) }.getOrNull().orEmpty()

    fun presetEngineName(
        moduleId: String,
        index: Int,
    ): String =
        if (!ready || moduleId.isBlank()) {
            ""
        } else {
            runCatching { nativePresetEngineName(moduleId, index) }.getOrNull().orEmpty()
        }

    fun loadPresets(moduleId: String): List<Fm1NativePreset> {
        if (!ready || moduleId.isBlank()) return emptyList()
        val count = presetCount(moduleId).coerceIn(0, 128)
        if (count == 0) return emptyList()
        return buildList(count) {
            for (index in 0 until count) {
                val name = presetName(moduleId, index).ifBlank { "PRG ${index + 1}" }
                val engine = presetEngineName(moduleId, index).ifBlank { moduleId.uppercase() }
                add(Fm1NativePreset(program = index, name = name, engineName = engine))
            }
        }
    }

    fun attachTrack(
        moduleId: String,
        trackIndex: Int,
        channel: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeAttachTrack(moduleId, trackIndex, channel)

    fun detachTrack(
        moduleId: String,
        trackIndex: Int,
    ) {
        if (ready && moduleId.isNotBlank()) nativeDetachTrack(moduleId, trackIndex)
    }

    fun noteOn(
        moduleId: String,
        channel: Int,
        note: Int,
        velocity: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeNoteOn(moduleId, channel, note, velocity)

    fun noteOff(
        moduleId: String,
        channel: Int,
        note: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeNoteOff(moduleId, channel, note)

    fun controlChange(
        moduleId: String,
        channel: Int,
        ccNumber: Int,
        value7Bit: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeControlChange(moduleId, channel, ccNumber, value7Bit)

    fun pitchBend(
        moduleId: String,
        channel: Int,
        valueMinus1To1: Float,
    ): Boolean = ready && moduleId.isNotBlank() && nativePitchBend(moduleId, channel, valueMinus1To1)

    fun programChange(
        moduleId: String,
        channel: Int,
        program: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeProgramChange(moduleId, channel, program)

    fun allNotesOff(
        moduleId: String,
        channel: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeAllNotesOff(moduleId, channel)

    fun panicAll(moduleId: String) {
        synchronized(buttonMaskLock) {
            touchButtonMasks.remove(moduleId)
            midiButtonMasks.remove(moduleId)
            _midiHeldButtonsFlow.value = midiButtonMasks.toMap()
        }
        if (ready && moduleId.isNotBlank()) nativePanicAll(moduleId)
    }

    fun setButtons(
        moduleId: String,
        heldMask: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSetButtons(moduleId, heldMask)

    /** Update held panel buttons from the touch UI while preserving active MIDI-mapped button holds. */
    fun setTouchButtons(
        moduleId: String,
        touchMask: Int,
    ): Boolean {
        if (moduleId.isBlank()) return false
        synchronized(buttonMaskLock) {
            touchButtonMasks[moduleId] = touchMask
            val combined = touchMask or (midiButtonMasks[moduleId] ?: 0)
            return setButtons(moduleId, combined)
        }
    }

    /** Press or release a single FM-1 panel button bit from MIDI while preserving touch button holds. */
    fun setMidiButtonPressed(
        moduleId: String,
        bit: Int,
        pressed: Boolean,
    ): Boolean {
        if (moduleId.isBlank() || bit !in 0 until 32) return false
        val bitMask = 1 shl bit
        synchronized(buttonMaskLock) {
            val curMidi = midiButtonMasks[moduleId] ?: 0
            val nextMidi = if (pressed) curMidi or bitMask else curMidi and bitMask.inv()
            if (nextMidi != curMidi) {
                if (nextMidi == 0) {
                    midiButtonMasks.remove(moduleId)
                } else {
                    midiButtonMasks[moduleId] = nextMidi
                }
                _midiHeldButtonsFlow.value = midiButtonMasks.toMap()
            }
            val combined = (touchButtonMasks[moduleId] ?: 0) or nextMidi
            return setButtons(moduleId, combined)
        }
    }

    /** Release MIDI-held panel button bits (all modules when [moduleId] is null). */
    fun clearMidiButtons(moduleId: String? = null) {
        synchronized(buttonMaskLock) {
            if (moduleId != null) {
                if (midiButtonMasks.remove(moduleId) != null) {
                    _midiHeldButtonsFlow.value = midiButtonMasks.toMap()
                    setButtons(moduleId, touchButtonMasks[moduleId] ?: 0)
                }
            } else {
                val keys = midiButtonMasks.keys.toList()
                keys.forEach { id ->
                    midiButtonMasks.remove(id)
                    setButtons(id, touchButtonMasks[id] ?: 0)
                }
                if (keys.isNotEmpty()) {
                    _midiHeldButtonsFlow.value = emptyMap()
                }
            }
        }
    }

    fun setKeys(
        moduleId: String,
        heldMask: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSetKeys(moduleId, heldMask)

    fun turnEncoder(
        moduleId: String,
        role: Int,
        steps: Int,
    ): Boolean {
        if (moduleId.isNotBlank() && role >= 0 && steps != 0) {
            synchronized(encoderVisualLock) {
                val key = moduleId to role
                val next = (encoderVisualAngles[key] ?: -90f) + steps * 18f
                encoderVisualAngles[key] = next
                _encoderAnglesFlow.value = encoderVisualAngles.toMap()
            }
        }
        return ready && moduleId.isNotBlank() && nativeTurnEncoder(moduleId, role, steps)
    }

    fun setMaster(
        moduleId: String,
        level: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSetMaster(moduleId, level)

    fun setPlay(
        moduleId: String,
        on: Boolean,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSetPlay(moduleId, on)

    fun setClockSync(
        moduleId: String,
        on: Boolean,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSetClockSync(moduleId, on)

    fun isClockSyncEnabled(moduleId: String): Boolean =
        ready && moduleId.isNotBlank() && runCatching { nativeIsClockSyncEnabled(moduleId) }.getOrDefault(false)

    fun generate(
        moduleId: String,
        genre: Int,
        seed: Int,
        energy: Int,
        form: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeGenerate(moduleId, genre, seed, energy, form)

    fun selectSong(
        moduleId: String,
        songIndex: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSelectSong(moduleId, songIndex)

    fun selectTrack(
        moduleId: String,
        channel: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeSelectTrack(moduleId, channel)

    fun resetChannelDefault(
        moduleId: String,
        channel: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeResetChannelDefault(moduleId, channel)

    fun channelProgram(
        moduleId: String,
        channel: Int,
    ): Int = if (!ready || moduleId.isBlank()) -1 else runCatching { nativeChannelProgram(moduleId, channel) }.getOrDefault(-1)

    fun selectedTrack(moduleId: String): Int =
        if (!ready || moduleId.isBlank()) -1 else runCatching { nativeSelectedTrack(moduleId) }.getOrDefault(-1)

    fun loadGenres(moduleId: String): List<String> {
        if (!ready || moduleId.isBlank()) return listOf("Random")
        val count = runCatching { nativeGenreCount(moduleId) }.getOrDefault(0).coerceIn(0, 64)
        if (count == 0) return listOf("Random")
        return buildList(count) {
            for (i in 0 until count) {
                add(runCatching { nativeGenreName(moduleId, i) }.getOrNull().orEmpty().ifBlank { "Genre $i" })
            }
        }
    }

    private val uiFocusLock = Any()
    @Volatile
    private var desiredFocusedModuleId: String? = null

    fun setScreenActive(
        moduleId: String,
        active: Boolean,
    ) {
        if (ready && moduleId.isNotBlank()) nativeSetScreenActive(moduleId, active)
    }

    /** Synchronously claim UI focus for [moduleId] on the UI thread, clearing any prior box's focus. */
    fun beginUiFocus(moduleId: String) {
        if (moduleId.isBlank()) return
        synchronized(uiFocusLock) {
            val prev = desiredFocusedModuleId
            desiredFocusedModuleId = moduleId
            if (ready && prev != null && prev != moduleId) {
                nativeSetUiFocused(prev, false)
            }
        }
    }

    /** Lazily boot [moduleId] off the main/audio thread, then atomically activate focus if still current. */
    fun activateUiFocusAfterBoot(moduleId: String): Boolean {
        if (!ready || moduleId.isBlank()) return false
        if (!ensureBooted(moduleId)) return false
        synchronized(uiFocusLock) {
            if (desiredFocusedModuleId != moduleId) return false
            nativeSetUiFocused(moduleId, true)
            return true
        }
    }

    /** Synchronously clear UI focus when leaving [moduleId] or disposing the Boxes screen. */
    fun clearUiFocus(moduleId: String) {
        if (moduleId.isBlank()) return
        synchronized(uiFocusLock) {
            if (desiredFocusedModuleId == moduleId) {
                desiredFocusedModuleId = null
            }
            if (ready) {
                nativeSetUiFocused(moduleId, false)
            }
        }
    }

    fun copyScreenArgb(
        moduleId: String,
        outPixels: IntArray,
        lastGeneration: Long,
    ): Long {
        if (!ready || moduleId.isBlank() || outPixels.size < SCREEN_PIXELS) return 0L
        return runCatching { nativeCopyScreenArgb(moduleId, outPixels, lastGeneration) }.getOrDefault(0L)
    }

    fun pollTelemetry(
        moduleId: String,
        scratchSixInts: IntArray = IntArray(6),
    ): Fm1Telemetry? {
        if (!ready || moduleId.isBlank() || scratchSixInts.size < 5) return null
        val ok = runCatching { nativeGetTelemetry(moduleId, scratchSixInts) }.getOrDefault(false)
        if (!ok) return null
        return Fm1Telemetry(
            ledButtons = scratchSixInts[0],
            ledKeys = scratchSixInts[1],
            playing = scratchSixInts[2] != 0,
            bpm = scratchSixInts[3],
            voicesSounding = scratchSixInts[4],
            selectedTrack = if (scratchSixInts.size >= 6) scratchSixInts[5] else 0,
        )
    }

    fun pollUiSnapshot(
        moduleId: String,
        channel: Int,
        scratchElevenInts: IntArray = IntArray(11),
    ): Fm1UiSnapshot? {
        if (!ready || moduleId.isBlank() || scratchElevenInts.size < 11) return null
        val ok = runCatching { nativePollUiSnapshot(moduleId, channel, scratchElevenInts) }.getOrDefault(false)
        if (!ok) return null
        return Fm1UiSnapshot(
            telemetry =
                Fm1Telemetry(
                    ledButtons = scratchElevenInts[0],
                    ledKeys = scratchElevenInts[1],
                    playing = scratchElevenInts[2] != 0,
                    bpm = scratchElevenInts[3],
                    voicesSounding = scratchElevenInts[4],
                    selectedTrack = scratchElevenInts[5],
                ),
            channelProgram = scratchElevenInts[6],
            clockSyncEnabled = scratchElevenInts[7] != 0,
            isResampling = scratchElevenInts[8] != 0,
            resampleProgressFrames = scratchElevenInts[9],
            resampleTargetFrames = scratchElevenInts[10],
        )
    }

    fun saveBinaryState(moduleId: String): ByteArray? =
        if (!ready || moduleId.isBlank()) null else runCatching { nativeSaveBinaryState(moduleId) }.getOrNull()

    fun loadBinaryState(
        moduleId: String,
        data: ByteArray,
    ): Boolean =
        ready && moduleId.isNotBlank() && data.isNotEmpty() &&
            runCatching { nativeLoadBinaryState(moduleId, data) }.getOrDefault(false)

    fun startResample(
        moduleId: String,
        targetFrames: Int,
    ): Boolean = ready && moduleId.isNotBlank() && nativeStartResample(moduleId, targetFrames)

    fun stopResample(moduleId: String) {
        if (ready && moduleId.isNotBlank()) nativeStopResample(moduleId)
    }

    fun isResampling(moduleId: String): Boolean =
        ready && moduleId.isNotBlank() && runCatching { nativeIsResampling(moduleId) }.getOrDefault(false)

    fun resampleProgressFrames(moduleId: String): Int =
        if (!ready || moduleId.isBlank()) 0 else runCatching { nativeResampleProgressFrames(moduleId) }.getOrDefault(0)

    fun resampleTargetFrames(moduleId: String): Int =
        if (!ready || moduleId.isBlank()) 0 else runCatching { nativeResampleTargetFrames(moduleId) }.getOrDefault(0)

    fun finishResampleToWav(
        moduleId: String,
        path: String,
    ): Boolean =
        ready && moduleId.isNotBlank() && path.isNotBlank() &&
            runCatching { nativeFinishResampleToWav(moduleId, path) }.getOrDefault(false)

    fun loadUserWav(
        moduleId: String,
        slot: Int,
        filePath: String,
        displayName: String,
    ): Boolean =
        ready && moduleId.isNotBlank() && filePath.isNotBlank() &&
            runCatching { nativeLoadUserWav(moduleId, slot, filePath, displayName) }.getOrDefault(false)

    @JvmStatic private external fun nativeEnsureBooted(moduleId: String): Boolean
    @JvmStatic private external fun nativeIsBooted(moduleId: String): Boolean
    @JvmStatic private external fun nativeVersion(moduleId: String): String?
    @JvmStatic private external fun nativePresetCount(moduleId: String): Int
    @JvmStatic private external fun nativePresetName(moduleId: String, index: Int): String?
    @JvmStatic private external fun nativePresetEngineName(moduleId: String, index: Int): String?
    @JvmStatic private external fun nativeAttachTrack(moduleId: String, trackIndex: Int, channel: Int): Boolean
    @JvmStatic private external fun nativeDetachTrack(moduleId: String, trackIndex: Int)
    @JvmStatic private external fun nativeNoteOn(moduleId: String, channel: Int, note: Int, velocity: Int): Boolean
    @JvmStatic private external fun nativeNoteOff(moduleId: String, channel: Int, note: Int): Boolean
    @JvmStatic private external fun nativeControlChange(moduleId: String, channel: Int, ccNumber: Int, value7Bit: Int): Boolean
    @JvmStatic private external fun nativePitchBend(moduleId: String, channel: Int, valueMinus1To1: Float): Boolean
    @JvmStatic private external fun nativeProgramChange(moduleId: String, channel: Int, program: Int): Boolean
    @JvmStatic private external fun nativeAllNotesOff(moduleId: String, channel: Int): Boolean
    @JvmStatic private external fun nativePanicAll(moduleId: String)
    @JvmStatic private external fun nativeSetButtons(moduleId: String, heldMask: Int): Boolean
    @JvmStatic private external fun nativeSetKeys(moduleId: String, heldMask: Int): Boolean
    @JvmStatic private external fun nativeTurnEncoder(moduleId: String, role: Int, steps: Int): Boolean
    @JvmStatic private external fun nativeSetMaster(moduleId: String, level: Int): Boolean
    @JvmStatic private external fun nativeSetPlay(moduleId: String, on: Boolean): Boolean
    @JvmStatic private external fun nativeSetClockSync(moduleId: String, on: Boolean): Boolean
    @JvmStatic private external fun nativeIsClockSyncEnabled(moduleId: String): Boolean
    @JvmStatic private external fun nativeGenerate(moduleId: String, genre: Int, seed: Int, energy: Int, form: Int): Boolean
    @JvmStatic private external fun nativeSelectSong(moduleId: String, song: Int): Boolean
    @JvmStatic private external fun nativeSelectTrack(moduleId: String, channel: Int): Boolean
    @JvmStatic private external fun nativeResetChannelDefault(moduleId: String, channel: Int): Boolean
    @JvmStatic private external fun nativeChannelProgram(moduleId: String, channel: Int): Int
    @JvmStatic private external fun nativeSelectedTrack(moduleId: String): Int
    @JvmStatic private external fun nativeGenreCount(moduleId: String): Int
    @JvmStatic private external fun nativeGenreName(moduleId: String, index: Int): String?
    @JvmStatic private external fun nativeSetScreenActive(moduleId: String, active: Boolean)
    @JvmStatic private external fun nativeSetUiFocused(moduleId: String, focused: Boolean)
    @JvmStatic private external fun nativeCopyScreenArgb(moduleId: String, outPixels: IntArray, lastGeneration: Long): Long
    @JvmStatic private external fun nativeGetTelemetry(moduleId: String, outInts: IntArray): Boolean
    @JvmStatic private external fun nativePollUiSnapshot(moduleId: String, channel: Int, outInts: IntArray): Boolean
    @JvmStatic private external fun nativeSaveBinaryState(moduleId: String): ByteArray?
    @JvmStatic private external fun nativeLoadBinaryState(moduleId: String, data: ByteArray): Boolean
    @JvmStatic private external fun nativeStartResample(moduleId: String, targetFrames: Int): Boolean
    @JvmStatic private external fun nativeStopResample(moduleId: String)
    @JvmStatic private external fun nativeIsResampling(moduleId: String): Boolean
    @JvmStatic private external fun nativeResampleProgressFrames(moduleId: String): Int
    @JvmStatic private external fun nativeResampleTargetFrames(moduleId: String): Int
    @JvmStatic private external fun nativeFinishResampleToWav(moduleId: String, path: String): Boolean
    @JvmStatic private external fun nativeLoadUserWav(
        moduleId: String,
        slot: Int,
        filePath: String,
        displayName: String,
    ): Boolean
}
