package com.jujidaw.audio.jiant

import com.jujidaw.audio.SynthEngine

/** Raw factory preset tuple read from native JIANT firmware core. */
data class JiantNativePreset(
    val program: Int,
    val name: String,
    val engineName: String,
)

/** Live hardware LED & transport telemetry snapshot from JIANT core. */
data class JiantTelemetry(
    val ledButtons: Int = 0,
    val ledKeys: Int = 0,
    val playing: Boolean = false,
    val bpm: Int = 120,
    val voicesSounding: Int = 0,
    val selectedTrack: Int = 0,
)

/**
 * Low-level JNI bridge to C++ `JiantModuleHost` and JIANT FM-1 firmware core.
 *
 * Every call guards on [SynthEngine.isLoaded] so pure-JVM unit tests run safely
 * with zero native `.so` dependency.
 */
object JiantNativeBridge {
    const val SCREEN_WIDTH = 240
    const val SCREEN_HEIGHT = 240
    const val SCREEN_PIXELS = SCREEN_WIDTH * SCREEN_HEIGHT
    const val KEY_COUNT = 27

    // Button bit indices matching upstream `enum jiant_button` in jiant_core.h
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

    // Encoder roles matching upstream `enum jiant_encoder` in jiant_core.h
    const val ENC_SELECT = 0
    const val ENC_ALGO = 1
    const val ENC_PRESET = 2
    const val ENC_K1 = 3
    const val ENC_K2 = 4
    const val ENC_K3 = 5
    const val ENC_K4 = 6

    private val ready: Boolean
        get() = SynthEngine.isLoaded

    fun isBooted(): Boolean = ready && runCatching { nativeIsBooted() }.getOrDefault(false)

    fun firmwareVersion(): String =
        if (!ready) "JVM-STUB" else runCatching { nativeVersion() }.getOrNull().orEmpty()

    fun presetCount(): Int = if (!ready) 0 else runCatching { nativePresetCount() }.getOrDefault(0)

    fun presetName(index: Int): String =
        if (!ready) "" else runCatching { nativePresetName(index) }.getOrNull().orEmpty()

    fun presetEngineName(index: Int): String =
        if (!ready) "" else runCatching { nativePresetEngineName(index) }.getOrNull().orEmpty()

    fun loadPresets(): List<JiantNativePreset> {
        if (!ready) return emptyList()
        val count = presetCount().coerceIn(0, 128)
        if (count == 0) return emptyList()
        return buildList(count) {
            for (index in 0 until count) {
                val name = presetName(index).ifBlank { "PRG ${index + 1}" }
                val engine = presetEngineName(index).ifBlank { "JIANT" }
                add(JiantNativePreset(program = index, name = name, engineName = engine))
            }
        }
    }

    fun attachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean = ready && nativeAttachTrack(trackIndex, channel)

    fun detachTrack(trackIndex: Int) {
        if (ready) nativeDetachTrack(trackIndex)
    }

    fun noteOn(
        channel: Int,
        note: Int,
        velocity: Int,
    ): Boolean = ready && nativeNoteOn(channel, note, velocity)

    fun noteOff(
        channel: Int,
        note: Int,
    ): Boolean = ready && nativeNoteOff(channel, note)

    fun controlChange(
        channel: Int,
        ccNumber: Int,
        value7Bit: Int,
    ): Boolean = ready && nativeControlChange(channel, ccNumber, value7Bit)

    fun pitchBend(
        channel: Int,
        valueMinus1To1: Float,
    ): Boolean = ready && nativePitchBend(channel, valueMinus1To1)

    fun programChange(
        channel: Int,
        program: Int,
    ): Boolean = ready && nativeProgramChange(channel, program)

    fun allNotesOff(channel: Int): Boolean = ready && nativeAllNotesOff(channel)

    fun panicAll() {
        if (ready) nativePanicAll()
    }

    fun setButtons(heldMask: Int): Boolean = ready && nativeSetButtons(heldMask)

    fun setKeys(heldMask: Int): Boolean = ready && nativeSetKeys(heldMask)

    fun turnEncoder(
        role: Int,
        steps: Int,
    ): Boolean = ready && nativeTurnEncoder(role, steps)

    fun setMaster(level: Int): Boolean = ready && nativeSetMaster(level)

    fun setPlay(on: Boolean): Boolean = ready && nativeSetPlay(on)

    fun setClockSync(on: Boolean): Boolean = ready && nativeSetClockSync(on)

    fun isClockSyncEnabled(): Boolean = ready && runCatching { nativeIsClockSyncEnabled() }.getOrDefault(false)

    fun generate(
        genre: Int,
        seed: Int,
        energy: Int,
        form: Int,
    ): Boolean = ready && nativeGenerate(genre, seed, energy, form)

    fun selectSong(songIndex: Int): Boolean = ready && nativeSelectSong(songIndex)

    fun selectTrack(channel: Int): Boolean = ready && nativeSelectTrack(channel)

    fun resetChannelDefault(channel: Int): Boolean = ready && nativeResetChannelDefault(channel)

    fun channelProgram(channel: Int): Int =
        if (!ready) -1 else runCatching { nativeChannelProgram(channel) }.getOrDefault(-1)

    fun selectedTrack(): Int =
        if (!ready) -1 else runCatching { nativeSelectedTrack() }.getOrDefault(-1)

    fun loadGenres(): List<String> {
        if (!ready) return listOf("Random")
        val count = runCatching { nativeGenreCount() }.getOrDefault(0).coerceIn(0, 64)
        if (count == 0) return listOf("Random")
        return buildList(count) {
            for (i in 0 until count) {
                add(runCatching { nativeGenreName(i) }.getOrNull().orEmpty().ifBlank { "Genre $i" })
            }
        }
    }

    fun setScreenActive(active: Boolean) {
        if (ready) nativeSetScreenActive(active)
    }

    fun copyScreenArgb(
        outPixels: IntArray,
        lastGeneration: Long,
    ): Long {
        if (!ready || outPixels.size < SCREEN_PIXELS) return 0L
        return runCatching { nativeCopyScreenArgb(outPixels, lastGeneration) }.getOrDefault(0L)
    }

    fun pollTelemetry(scratchSixInts: IntArray = IntArray(6)): JiantTelemetry? {
        if (!ready || scratchSixInts.size < 5) return null
        val ok = runCatching { nativeGetTelemetry(scratchSixInts) }.getOrDefault(false)
        if (!ok) return null
        return JiantTelemetry(
            ledButtons = scratchSixInts[0],
            ledKeys = scratchSixInts[1],
            playing = scratchSixInts[2] != 0,
            bpm = scratchSixInts[3],
            voicesSounding = scratchSixInts[4],
            selectedTrack = if (scratchSixInts.size >= 6) scratchSixInts[5] else 0,
        )
    }

    fun saveBinaryState(): ByteArray? =
        if (!ready) null else runCatching { nativeSaveBinaryState() }.getOrNull()

    fun loadBinaryState(data: ByteArray): Boolean =
        ready && data.isNotEmpty() && runCatching { nativeLoadBinaryState(data) }.getOrDefault(false)

    fun startResample(targetFrames: Int): Boolean =
        ready && nativeStartResample(targetFrames)

    fun stopResample() {
        if (ready) nativeStopResample()
    }

    fun isResampling(): Boolean = ready && runCatching { nativeIsResampling() }.getOrDefault(false)

    fun resampleProgressFrames(): Int =
        if (!ready) 0 else runCatching { nativeResampleProgressFrames() }.getOrDefault(0)

    fun resampleTargetFrames(): Int =
        if (!ready) 0 else runCatching { nativeResampleTargetFrames() }.getOrDefault(0)

    fun finishResampleToWav(path: String): Boolean =
        ready && path.isNotBlank() && runCatching { nativeFinishResampleToWav(path) }.getOrDefault(false)

    @JvmStatic
    private external fun nativeIsBooted(): Boolean

    @JvmStatic
    private external fun nativeVersion(): String?

    @JvmStatic
    private external fun nativePresetCount(): Int

    @JvmStatic
    private external fun nativePresetName(index: Int): String?

    @JvmStatic
    private external fun nativePresetEngineName(index: Int): String?

    @JvmStatic
    private external fun nativeAttachTrack(
        trackIndex: Int,
        channel: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeDetachTrack(trackIndex: Int)

    @JvmStatic
    private external fun nativeNoteOn(
        channel: Int,
        note: Int,
        velocity: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeNoteOff(
        channel: Int,
        note: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeControlChange(
        channel: Int,
        ccNumber: Int,
        value7Bit: Int,
    ): Boolean

    @JvmStatic
    private external fun nativePitchBend(
        channel: Int,
        valueMinus1To1: Float,
    ): Boolean

    @JvmStatic
    private external fun nativeProgramChange(
        channel: Int,
        program: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeAllNotesOff(channel: Int): Boolean

    @JvmStatic
    private external fun nativePanicAll()

    @JvmStatic
    private external fun nativeSetButtons(heldMask: Int): Boolean

    @JvmStatic
    private external fun nativeSetKeys(heldMask: Int): Boolean

    @JvmStatic
    private external fun nativeTurnEncoder(
        role: Int,
        steps: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeSetMaster(level: Int): Boolean

    @JvmStatic
    private external fun nativeSetPlay(on: Boolean): Boolean

    @JvmStatic
    private external fun nativeSetClockSync(on: Boolean): Boolean

    @JvmStatic
    private external fun nativeIsClockSyncEnabled(): Boolean

    @JvmStatic
    private external fun nativeGenerate(
        genre: Int,
        seed: Int,
        energy: Int,
        form: Int,
    ): Boolean

    @JvmStatic
    private external fun nativeSelectSong(song: Int): Boolean

    @JvmStatic
    private external fun nativeSelectTrack(channel: Int): Boolean

    @JvmStatic
    private external fun nativeResetChannelDefault(channel: Int): Boolean

    @JvmStatic
    private external fun nativeChannelProgram(channel: Int): Int

    @JvmStatic
    private external fun nativeSelectedTrack(): Int

    @JvmStatic
    private external fun nativeGenreCount(): Int

    @JvmStatic
    private external fun nativeGenreName(index: Int): String?

    @JvmStatic
    private external fun nativeSetScreenActive(active: Boolean)

    @JvmStatic
    private external fun nativeCopyScreenArgb(
        outPixels: IntArray,
        lastGeneration: Long,
    ): Long

    @JvmStatic
    private external fun nativeGetTelemetry(outFiveInts: IntArray): Boolean

    @JvmStatic
    private external fun nativeSaveBinaryState(): ByteArray?

    @JvmStatic
    private external fun nativeLoadBinaryState(data: ByteArray): Boolean

    @JvmStatic
    private external fun nativeStartResample(targetFrames: Int): Boolean

    @JvmStatic
    private external fun nativeStopResample()

    @JvmStatic
    private external fun nativeIsResampling(): Boolean

    @JvmStatic
    private external fun nativeResampleProgressFrames(): Int

    @JvmStatic
    private external fun nativeResampleTargetFrames(): Int

    @JvmStatic
    private external fun nativeFinishResampleToWav(path: String): Boolean
}
