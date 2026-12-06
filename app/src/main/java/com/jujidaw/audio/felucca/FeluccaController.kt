package com.jujidaw.audio.felucca

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lifecycle-safe controller for one leased Felucca native synth part.
 *
 * Holds an opaque generation-stamped native lease handle instead of raw pointers.
 * Calling [close] is idempotent; every method becomes a safe no-op once closed.
 */
class FeluccaController internal constructor(
    private val native: FeluccaNative,
    private val handle: Long,
    initialTrackIndex: Int,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    @Volatile
    var trackIndex: Int = initialTrackIndex
        private set

    val isClosed: Boolean
        get() = closed.get()

    val partIndex: Int
        get() = if (closed.get()) -1 else native.partIndexForHandle(handle)

    fun setOutputGain(gain: Float): Boolean {
        if (closed.get() || !gain.isFinite()) return false
        return native.setPartOutputGain(handle, gain.coerceIn(0f, 1f))
    }

    fun bindTrack(trackIndex: Int): Boolean {
        if (closed.get() || trackIndex < 0) return false
        val ok = native.bindTrack(handle, trackIndex)
        if (ok) {
            this.trackIndex = trackIndex
        }
        return ok
    }

    fun selectEngine(engine: FeluccaEngine): Boolean {
        if (closed.get()) return false
        return native.selectEngine(handle, engine.nativeId)
    }

    fun loadPreset(presetIndex: Int): Boolean {
        if (closed.get() || presetIndex < 0) return false
        return native.loadPreset(handle, presetIndex)
    }

    fun setParam(param: FeluccaParam, normalized: Float): Boolean {
        if (closed.get() || !normalized.isFinite()) return false
        return native.setParam(handle, param.nativeId, normalized.coerceIn(0f, 1f))
    }

    fun setParamRaw(param: FeluccaParam, rawValue: Int, descriptor: FeluccaParamDescriptor): Boolean =
        setParam(param, normalizeParamValue(rawValue, descriptor.min, descriptor.max))

    fun noteOn(note: Int, velocity: Int = 100): Boolean {
        if (closed.get() || note !in 0..127) return false
        return native.noteOn(handle, note, velocity.coerceIn(1, 127))
    }

    fun noteOff(note: Int): Boolean {
        if (closed.get() || note !in 0..127) return false
        return native.noteOff(handle, note)
    }

    fun allNotesOff(hard: Boolean = false): Boolean {
        if (closed.get()) return false
        return native.allNotesOff(handle, hard)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            native.releasePart(handle)
        }
    }

    companion object {
        @Volatile
        private var cachedBridgeDescriptors: List<FeluccaEngineDescriptor>? = null

        fun acquire(
            trackIndex: Int,
            native: FeluccaNative = FeluccaNativeBridge,
        ): FeluccaController? {
            if (!native.isAvailable || trackIndex < 0) return null
            val handle = native.acquirePart(trackIndex)
            if (handle == 0L) return null
            return FeluccaController(native, handle, trackIndex)
        }

        fun acquireDetached(
            outputTrack: Int = 1,
            native: FeluccaNative = FeluccaNativeBridge,
        ): FeluccaController? {
            if (!native.isAvailable || outputTrack < 0) return null
            val handle = native.acquireDetachedPart(outputTrack)
            if (handle == 0L) return null
            return FeluccaController(native, handle, outputTrack)
        }

        fun loadDescriptors(native: FeluccaNative = FeluccaNativeBridge): List<FeluccaEngineDescriptor> {
            if (native === FeluccaNativeBridge) {
                cachedBridgeDescriptors?.let { return it }
                synchronized(this) {
                    cachedBridgeDescriptors?.let { return it }
                    val built = buildDescriptors(native)
                    if (built.isNotEmpty()) {
                        cachedBridgeDescriptors = built
                    }
                    return built
                }
            }
            return buildDescriptors(native)
        }

        fun getSampleRate(native: FeluccaNative = FeluccaNativeBridge): Double =
            native.getSampleRate()

        fun getBankSampleRate(native: FeluccaNative = FeluccaNativeBridge): Int =
            native.getBankSampleRate()

        fun isResampling(native: FeluccaNative = FeluccaNativeBridge): Boolean =
            native.isResampling()

        fun getDroppedEventCount(native: FeluccaNative = FeluccaNativeBridge): Long =
            native.getDroppedEventCount()

        fun getActivePartCount(native: FeluccaNative = FeluccaNativeBridge): Int =
            native.getActivePartCount()

        private fun buildDescriptors(native: FeluccaNative): List<FeluccaEngineDescriptor> {
            if (!native.isAvailable) return emptyList()
            val count = native.engineCount()
            if (count <= 0) return emptyList()

            return (0 until count).mapNotNull { engineId ->
                val engine = FeluccaEngine.fromNativeId(engineId) ?: return@mapNotNull null
                val name = native.engineName(engineId) ?: engine.displayName
                val pageTitles = (0..1).map { page ->
                    native.enginePageTitle(engineId, page) ?: "EDIT ${page + 1}"
                }
                val homeKnobs = (0..3).mapNotNull { slot ->
                    FeluccaParam.fromNativeId(native.engineHomeKnob(engineId, slot))
                }
                val params = FeluccaParam.entries.map { param ->
                    val id = param.nativeId
                    val format = FeluccaParamFormat.fromNativeId(native.paramFmt(engineId, id))
                    val min = native.paramMin(engineId, id)
                    val max = native.paramMax(engineId, id)
                    val enumNames = if (format == FeluccaParamFormat.ENUM && max >= min) {
                        (0..(max - min)).mapNotNull { idx -> native.paramEnumName(engineId, id, idx) }
                    } else {
                        emptyList()
                    }
                    FeluccaParamDescriptor(
                        param = param,
                        label = native.paramLabel(engineId, id) ?: param.name,
                        format = format,
                        min = min,
                        max = max,
                        defaultValue = native.paramDef(engineId, id),
                        unit = native.paramUnit(engineId, id),
                        enumNames = enumNames,
                    )
                }
                val presetCount = native.enginePresetCount(engineId).coerceAtLeast(0)
                val presets = (0 until presetCount).map { presetIndex ->
                    val fxSends = (0..3).map { slot ->
                        native.enginePresetFx(engineId, presetIndex, slot)
                    }
                    FeluccaPresetDescriptor(
                        index = presetIndex,
                        name = native.enginePresetName(engineId, presetIndex) ?: "PRESET ${presetIndex + 1}",
                        fxSends = fxSends,
                    )
                }
                FeluccaEngineDescriptor(
                    engine = engine,
                    name = name,
                    pageTitles = pageTitles,
                    homeKnobs = homeKnobs,
                    params = params,
                    presets = presets,
                )
            }
        }
    }
}
