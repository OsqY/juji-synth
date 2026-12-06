package com.jujidaw.audio.felucca

/**
 * Abstraction over the native Felucca JNI surface so [FeluccaController] and descriptor
 * loaders are deterministic and testable on the JVM without loading `libjujisynth.so`.
 */
interface FeluccaNative {
    val isAvailable: Boolean

    fun engineCount(): Int
    fun engineName(engine: Int): String?
    fun enginePageTitle(engine: Int, page: Int): String?
    fun engineHomeKnob(engine: Int, slot: Int): Int
    fun enginePresetCount(engine: Int): Int
    fun enginePresetName(engine: Int, preset: Int): String?
    fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int

    fun paramLabel(engine: Int, paramId: Int): String?
    fun paramFmt(engine: Int, paramId: Int): Int
    fun paramEnumName(engine: Int, paramId: Int, index: Int): String?
    fun paramUnit(engine: Int, paramId: Int): String?
    fun paramMin(engine: Int, paramId: Int): Int
    fun paramMax(engine: Int, paramId: Int): Int
    fun paramDef(engine: Int, paramId: Int): Int

    fun acquirePart(trackIndex: Int): Long
    fun acquireDetachedPart(trackIndex: Int): Long = acquirePart(trackIndex)
    fun partIndexForHandle(handle: Long): Int = (handle and 0xFFFF_FFFFL).toInt()
    fun releasePart(handle: Long)
    fun bindTrack(handle: Long, trackIndex: Int): Boolean
    fun selectEngine(handle: Long, engineId: Int): Boolean
    fun loadPreset(handle: Long, presetIndex: Int): Boolean
    fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean
    fun setPartOutputGain(handle: Long, gain: Float): Boolean = true
    fun noteOn(handle: Long, note: Int, velocity: Int): Boolean
    fun noteOff(handle: Long, note: Int): Boolean
    fun allNotesOff(handle: Long, hard: Boolean): Boolean

    fun getSampleRate(): Double
    fun getBankSampleRate(): Int
    fun isResampling(): Boolean
    fun getDroppedEventCount(): Long
    fun getActivePartCount(): Int
}

internal object FeluccaNativeBridge : FeluccaNative {
    override val isAvailable: Boolean =
        try {
            System.loadLibrary("jujisynth")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }

    override fun engineCount(): Int = if (isAvailable) nativeEngineCount() else 0
    override fun engineName(engine: Int): String? = if (isAvailable) nativeEngineName(engine) else null
    override fun enginePageTitle(engine: Int, page: Int): String? =
        if (isAvailable) nativeEnginePageTitle(engine, page) else null
    override fun engineHomeKnob(engine: Int, slot: Int): Int =
        if (isAvailable) nativeEngineHomeKnob(engine, slot) else -1
    override fun enginePresetCount(engine: Int): Int =
        if (isAvailable) nativeEnginePresetCount(engine) else 0
    override fun enginePresetName(engine: Int, preset: Int): String? =
        if (isAvailable) nativeEnginePresetName(engine, preset) else null
    override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int =
        if (isAvailable) nativeEnginePresetFx(engine, preset, slot) else -1

    override fun paramLabel(engine: Int, paramId: Int): String? =
        if (isAvailable) nativeParamLabel(engine, paramId) else null
    override fun paramFmt(engine: Int, paramId: Int): Int =
        if (isAvailable) nativeParamFmt(engine, paramId) else -1
    override fun paramEnumName(engine: Int, paramId: Int, index: Int): String? =
        if (isAvailable) nativeParamEnumName(engine, paramId, index) else null
    override fun paramUnit(engine: Int, paramId: Int): String? =
        if (isAvailable) nativeParamUnit(engine, paramId) else null
    override fun paramMin(engine: Int, paramId: Int): Int =
        if (isAvailable) nativeParamMin(engine, paramId) else 0
    override fun paramMax(engine: Int, paramId: Int): Int =
        if (isAvailable) nativeParamMax(engine, paramId) else 0
    override fun paramDef(engine: Int, paramId: Int): Int =
        if (isAvailable) nativeParamDef(engine, paramId) else 0

    override fun acquirePart(trackIndex: Int): Long =
        if (isAvailable) nativeAcquirePart(trackIndex) else 0L
    override fun acquireDetachedPart(trackIndex: Int): Long =
        if (isAvailable) nativeAcquireDetachedPart(trackIndex) else 0L
    override fun partIndexForHandle(handle: Long): Int =
        if (isAvailable) nativePartIndexForHandle(handle) else -1
    override fun releasePart(handle: Long) {
        if (isAvailable) nativeReleasePart(handle)
    }
    override fun bindTrack(handle: Long, trackIndex: Int): Boolean =
        isAvailable && nativeBindTrack(handle, trackIndex)
    override fun selectEngine(handle: Long, engineId: Int): Boolean =
        isAvailable && nativeSelectEngine(handle, engineId)
    override fun loadPreset(handle: Long, presetIndex: Int): Boolean =
        isAvailable && nativeLoadPreset(handle, presetIndex)
    override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean =
        isAvailable && nativeSetParam(handle, paramId, normalized)
    override fun setPartOutputGain(handle: Long, gain: Float): Boolean =
        isAvailable && nativeSetPartOutputGain(handle, gain)
    override fun noteOn(handle: Long, note: Int, velocity: Int): Boolean =
        isAvailable && nativeNoteOn(handle, note, velocity)
    override fun noteOff(handle: Long, note: Int): Boolean =
        isAvailable && nativeNoteOff(handle, note)
    override fun allNotesOff(handle: Long, hard: Boolean): Boolean =
        isAvailable && nativeAllNotesOff(handle, hard)

    override fun getSampleRate(): Double = if (isAvailable) nativeGetSampleRate() else 0.0
    override fun getBankSampleRate(): Int = if (isAvailable) nativeGetBankSampleRate() else 0
    override fun isResampling(): Boolean = isAvailable && nativeIsResampling()
    override fun getDroppedEventCount(): Long =
        if (isAvailable) nativeGetDroppedEventCount() else 0L
    override fun getActivePartCount(): Int =
        if (isAvailable) nativeGetActivePartCount() else 0

    private external fun nativeEngineCount(): Int
    private external fun nativeEngineName(engine: Int): String?
    private external fun nativeEnginePageTitle(engine: Int, page: Int): String?
    private external fun nativeEngineHomeKnob(engine: Int, slot: Int): Int
    private external fun nativeEnginePresetCount(engine: Int): Int
    private external fun nativeEnginePresetName(engine: Int, preset: Int): String?
    private external fun nativeEnginePresetFx(engine: Int, preset: Int, slot: Int): Int

    private external fun nativeParamLabel(engine: Int, paramId: Int): String?
    private external fun nativeParamFmt(engine: Int, paramId: Int): Int
    private external fun nativeParamEnumName(engine: Int, paramId: Int, index: Int): String?
    private external fun nativeParamUnit(engine: Int, paramId: Int): String?
    private external fun nativeParamMin(engine: Int, paramId: Int): Int
    private external fun nativeParamMax(engine: Int, paramId: Int): Int
    private external fun nativeParamDef(engine: Int, paramId: Int): Int

    private external fun nativeAcquirePart(trackIndex: Int): Long
    private external fun nativeAcquireDetachedPart(trackIndex: Int): Long
    private external fun nativePartIndexForHandle(handle: Long): Int
    private external fun nativeReleasePart(handle: Long)
    private external fun nativeBindTrack(handle: Long, trackIndex: Int): Boolean
    private external fun nativeSelectEngine(handle: Long, engineId: Int): Boolean
    private external fun nativeLoadPreset(handle: Long, presetIndex: Int): Boolean
    private external fun nativeSetParam(handle: Long, paramId: Int, normalized: Float): Boolean
    private external fun nativeSetPartOutputGain(handle: Long, gain: Float): Boolean
    private external fun nativeNoteOn(handle: Long, note: Int, velocity: Int): Boolean
    private external fun nativeNoteOff(handle: Long, note: Int): Boolean
    private external fun nativeAllNotesOff(handle: Long, hard: Boolean): Boolean

    private external fun nativeGetSampleRate(): Double
    private external fun nativeGetBankSampleRate(): Int
    private external fun nativeIsResampling(): Boolean
    private external fun nativeGetDroppedEventCount(): Long
    private external fun nativeGetActivePartCount(): Int
}
