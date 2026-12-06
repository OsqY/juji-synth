package com.jujidaw.audio.jiant

import com.jujidaw.audio.SynthEngine

/** Raw factory preset tuple read from native JIANT firmware core. */
data class JiantNativePreset(
    val program: Int,
    val name: String,
    val engineName: String,
)

/**
 * Low-level JNI bridge to C++ `JiantModuleHost` and JIANT FM-1 firmware core.
 *
 * Every call guards on [SynthEngine.isLoaded] so pure-JVM unit tests run safely
 * with zero native `.so` dependency.
 */
object JiantNativeBridge {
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
}
