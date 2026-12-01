package com.jujidaw.ui.felucca

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaNative
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamFormat
import com.jujidaw.audio.felucca.denormalizeParamValue
import com.jujidaw.project.FeluccaTrackManager
import com.jujidaw.project.TrackInstrumentKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeluccaDeviceViewModelTest {
    @Test
    fun initializesFromSpecifiedTrackAndReflectsFactoryPresetValues() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val manager = FeluccaTrackManager(native = FakeFeluccaUiNative())
            assertTrue(manager.setTrackInstrument(3, TrackInstrumentKind.FELUCCA))
            assertTrue(manager.selectEngine(3, FeluccaEngine.LOFI, presetIndex = 3)) // WAVE LEAD

            val vm =
                FeluccaDeviceViewModel(
                    store = FeluccaDeviceStore.FromManager(manager),
                    initialTrackIndex = 3,
                    coroutineScope = scope,
                )

            val state = vm.uiState.value
            assertEquals(3, state.trackIndex)
            assertEquals(FeluccaEngine.LOFI, state.activeEngine)
            assertEquals(3, state.presetIndex)
            // WAVE LEAD has E1=4 (WRAM), E2=92 (VOXA), MONO=1
            val waveDesc = state.descriptorFor(FeluccaParam.E1)!!
            assertEquals(4, denormalizeParamValue(state.paramValue(FeluccaParam.E1), waveDesc.min, waveDesc.max))
            val dutyDesc = state.descriptorFor(FeluccaParam.E2)!!
            assertEquals(92, denormalizeParamValue(state.paramValue(FeluccaParam.E2), dutyDesc.min, dutyDesc.max))
            assertEquals(1f, state.paramValue(FeluccaParam.MONO), 0.01f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun externalEngineSwitchResetsPageAndLearnSelectionWithoutClobberingTrack() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val manager = FeluccaTrackManager(native = FakeFeluccaUiNative())
            assertTrue(manager.setTrackInstrument(0, TrackInstrumentKind.FELUCCA))
            assertTrue(manager.setTrackInstrument(2, TrackInstrumentKind.FELUCCA))

            val vm =
                FeluccaDeviceViewModel(
                    store = FeluccaDeviceStore.FromManager(manager),
                    initialTrackIndex = 0,
                    coroutineScope = scope,
                )

            vm.setTrack(2)
            vm.selectPage(1)
            vm.setMidiLearnMode(true)
            vm.selectParamForLearn(FeluccaParam.E4)
            assertEquals(1, vm.uiState.value.activePageIndex)
            assertEquals(FeluccaParam.E4, vm.uiState.value.selectedLearnParam)

            // External catalogue switch on track 2 updates UI and resets page/learn while preserving trackIndex=2
            assertTrue(manager.selectEngine(2, FeluccaEngine.WHEEL, presetIndex = 2))

            val state = vm.uiState.value
            assertEquals(2, state.trackIndex)
            assertEquals(FeluccaEngine.WHEEL, state.activeEngine)
            assertEquals(2, state.presetIndex)
            assertEquals(0, state.activePageIndex)
            assertNull(state.selectedLearnParam)

            // WHEEL preset 2 (GOSPEL) has REG=6, PERC=1
            val regDesc = state.descriptorFor(FeluccaParam.E0)!!
            assertEquals(6, denormalizeParamValue(state.paramValue(FeluccaParam.E0), regDesc.min, regDesc.max))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun midiLearnCaptureIncrementsCountAndClearsLearnMode() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val manager = FeluccaTrackManager(native = FakeFeluccaUiNative())
            assertTrue(manager.setTrackInstrument(0, TrackInstrumentKind.FELUCCA))

            val vm =
                FeluccaDeviceViewModel(
                    store = FeluccaDeviceStore.FromManager(manager),
                    initialTrackIndex = 0,
                    coroutineScope = scope,
                )

            vm.setMidiLearnMode(true)
            vm.selectParamForLearn(FeluccaParam.E4)
            assertTrue(vm.uiState.value.midiLearnMode)
            assertEquals(0, vm.uiState.value.learnCaptureCount)

            vm.onMidiLearnCaptured(ccNumber = 74, param = FeluccaParam.E4)
            assertFalse(vm.uiState.value.midiLearnMode)
            assertNull(vm.uiState.value.selectedLearnParam)
            assertEquals(1, vm.uiState.value.learnCaptureCount)
            assertTrue(vm.uiState.value.toastMessage!!.contains("CC 74"))
        } finally {
            scope.cancel()
        }
    }
}

private class FakeFeluccaUiNative : FeluccaNative {
    private var nextHandle = 1L
    private val activeHandles = mutableSetOf<Long>()

    override val isAvailable: Boolean = true
    override fun engineCount(): Int = FeluccaEngine.entries.size
    override fun engineName(engine: Int): String? = FeluccaEngine.fromNativeId(engine)?.displayName
    override fun enginePageTitle(engine: Int, page: Int): String = if (page == 0) "PAGE1" else "PAGE2"
    override fun engineHomeKnob(engine: Int, slot: Int): Int = FeluccaParam.E4.nativeId + (slot % 4)
    override fun enginePresetCount(engine: Int): Int = 5
    override fun enginePresetName(engine: Int, preset: Int): String = "PRESET_${engine}_$preset"
    override fun enginePresetFx(engine: Int, preset: Int, slot: Int): Int = 0
    override fun paramLabel(engine: Int, paramId: Int): String =
        FeluccaParam.fromNativeId(paramId)?.name ?: "P$paramId"
    override fun paramFmt(engine: Int, paramId: Int): Int =
        when (FeluccaParam.fromNativeId(paramId)) {
            FeluccaParam.MONO -> FeluccaParamFormat.ONOFF.nativeId
            FeluccaParam.E0, FeluccaParam.E1 -> FeluccaParamFormat.ENUM.nativeId
            else -> FeluccaParamFormat.INT.nativeId
        }
    override fun paramEnumName(engine: Int, paramId: Int, index: Int): String = "OPT$index"
    override fun paramUnit(engine: Int, paramId: Int): String? = null
    override fun paramMin(engine: Int, paramId: Int): Int = 0
    override fun paramMax(engine: Int, paramId: Int): Int =
        when (FeluccaParam.fromNativeId(paramId)) {
            FeluccaParam.MONO -> 1
            FeluccaParam.E0 -> 15
            FeluccaParam.E1 -> 4
            else -> 127
        }
    override fun paramDef(engine: Int, paramId: Int): Int = 0
    override fun acquirePart(trackIndex: Int): Long {
        if (activeHandles.size >= 8) return 0L
        val h = nextHandle++
        activeHandles.add(h)
        return h
    }
    override fun releasePart(handle: Long) {
        activeHandles.remove(handle)
    }
    override fun bindTrack(handle: Long, trackIndex: Int): Boolean = handle in activeHandles
    override fun selectEngine(handle: Long, engineId: Int): Boolean = handle in activeHandles
    override fun loadPreset(handle: Long, presetIndex: Int): Boolean = handle in activeHandles
    override fun setParam(handle: Long, paramId: Int, normalized: Float): Boolean = handle in activeHandles
    override fun noteOn(handle: Long, note: Int, velocity: Int): Boolean = handle in activeHandles
    override fun noteOff(handle: Long, note: Int): Boolean = handle in activeHandles
    override fun allNotesOff(handle: Long, hard: Boolean): Boolean = handle in activeHandles
    override fun getSampleRate(): Double = 48000.0
    override fun getBankSampleRate(): Int = 48000
    override fun isResampling(): Boolean = false
    override fun getDroppedEventCount(): Long = 0L
    override fun getActivePartCount(): Int = activeHandles.size
}
