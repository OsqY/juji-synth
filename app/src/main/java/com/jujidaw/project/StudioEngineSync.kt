package com.jujidaw.project

import com.jujidaw.audio.SynthEngine
import com.jujidaw.model.Arrangement
import com.jujidaw.model.defaultTrackSynthState
import com.jujidaw.model.toParamsArray
import com.jujidaw.ui.pads.PadParamIds
import com.jujidaw.ui.synth.SynthViewModel
import java.io.File

/**
 * Deterministic diff-based bridge that pushes only changed [StudioSessionDocument] slices
 * to the native audio engine and transport without triggering recursive store writes.
 */
interface StudioEngineSync {
    fun onDocumentTransition(
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    )
}

object NoOpStudioEngineSync : StudioEngineSync {
    override fun onDocumentTransition(
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    ) = Unit
}

class NativeStudioEngineSync : StudioEngineSync {
    @Volatile
    var timelineSyncHandler: ((previous: Arrangement, next: Arrangement) -> Unit)? = null

    override fun onDocumentTransition(
        before: StudioSessionDocument,
        after: StudioSessionDocument,
    ) {
        if (before == after) return

        if (before.timeline.arrangement != after.timeline.arrangement) {
            timelineSyncHandler?.invoke(before.timeline.arrangement, after.timeline.arrangement)
        }

        if (before.mixer != after.mixer && SynthEngine.isLoaded) {
            syncMixerDiff(before.mixer, after.mixer)
        }

        if ((before.trackSynthStates != after.trackSynthStates || before.activeTrack != after.activeTrack) &&
            SynthEngine.isLoaded
        ) {
            val track = after.activeTrack.coerceIn(0, 15)
            val prevState = before.trackSynthStates[track]
            val nextState = after.trackSynthStates[track] ?: defaultTrackSynthState()
            if (before.activeTrack != after.activeTrack || prevState != nextState) {
                SynthViewModel.applySynthStateToEngine(nextState)
            }
        }

        if (before.pads != after.pads && SynthEngine.isLoaded) {
            syncPadsDiff(before.pads, after.pads, after.padSynthStates)
        }

        if (before.padSynthStates != after.padSynthStates && SynthEngine.isLoaded) {
            syncPadSynthDiff(before.padSynthStates, after.padSynthStates, after.pads)
        }

        if (before.trackFeluccaInstruments != after.trackFeluccaInstruments ||
            before.trackFeluccaStates != after.trackFeluccaStates
        ) {
            FeluccaTrackSessionStore.syncFromDocument(
                prevInstruments = before.trackFeluccaInstruments,
                prevStates = before.trackFeluccaStates,
                nextInstruments = after.trackFeluccaInstruments,
                nextStates = after.trackFeluccaStates,
            )
        }

        if (before.padFeluccaStates != after.padFeluccaStates) {
            PadFeluccaSessionStore.syncFromDocument(
                prevStates = before.padFeluccaStates,
                nextStates = after.padFeluccaStates,
                pads = after.pads,
            )
        }
    }

    private fun syncMixerDiff(
        prev: MixerState,
        next: MixerState,
    ) {
        for (i in 0 until 16) {
            val p = prev.tracks.getOrNull(i) ?: TrackState()
            val n = next.tracks.getOrNull(i) ?: TrackState()
            if (p == n) continue
            if (p.faderDb != n.faderDb) SynthEngine.setChannelFader(i, n.faderDb)
            if (p.pan != n.pan) SynthEngine.setChannelPan(i, n.pan)
            if (p.mute != n.mute) SynthEngine.setChannelMute(i, n.mute)
            if (p.solo != n.solo) SynthEngine.setChannelSolo(i, n.solo)
            if (p.arm != n.arm) SynthEngine.setChannelArm(i, n.arm)
            if (p.sendALevel != n.sendALevel) SynthEngine.setSendLevel(i, 0, n.sendALevel)
            if (p.sendBLevel != n.sendBLevel) SynthEngine.setSendLevel(i, 1, n.sendBLevel)
            if (p.insertFx != n.insertFx) {
                repeat(MAX_INSERTS) { slot -> SynthEngine.removeInsertEffect(i, slot) }
                n.insertFx.forEach { slot ->
                    val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                    if (type != null && type != SynthEngine.EffectType.None) {
                        SynthEngine.addInsertEffect(i, slot.slotIndex, type)
                        slot.params.forEach { (paramId, value) ->
                            SynthEngine.setInsertParam(i, slot.slotIndex, paramId, value)
                        }
                        SynthEngine.setInsertBypass(i, slot.slotIndex, slot.bypass)
                    }
                }
            }
        }
        if (prev.busA.faderDb != next.busA.faderDb) SynthEngine.setBusFader(0, next.busA.faderDb)
        if (prev.busB.faderDb != next.busB.faderDb) SynthEngine.setBusFader(1, next.busB.faderDb)
        if (prev.masterFaderDb != next.masterFaderDb) SynthEngine.setMasterFader(next.masterFaderDb)
        if (prev.busA.insertFx != next.busA.insertFx) {
            repeat(MAX_INSERTS) { slot -> SynthEngine.removeBusInsertEffect(0, slot) }
            next.busA.insertFx.forEach { slot ->
                val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                if (type != null && type != SynthEngine.EffectType.None) {
                    SynthEngine.addBusInsertEffect(0, slot.slotIndex, type)
                    slot.params.forEach { (paramId, value) -> SynthEngine.setBusInsertParam(0, slot.slotIndex, paramId, value) }
                    SynthEngine.setBusInsertBypass(0, slot.slotIndex, slot.bypass)
                }
            }
        }
        if (prev.busB.insertFx != next.busB.insertFx) {
            repeat(MAX_INSERTS) { slot -> SynthEngine.removeBusInsertEffect(1, slot) }
            next.busB.insertFx.forEach { slot ->
                val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                if (type != null && type != SynthEngine.EffectType.None) {
                    SynthEngine.addBusInsertEffect(1, slot.slotIndex, type)
                    slot.params.forEach { (paramId, value) -> SynthEngine.setBusInsertParam(1, slot.slotIndex, paramId, value) }
                    SynthEngine.setBusInsertBypass(1, slot.slotIndex, slot.bypass)
                }
            }
        }
        if (prev.masterInsertFx != next.masterInsertFx) {
            repeat(MAX_INSERTS) { slot -> SynthEngine.removeInsertEffect(MASTER_INSERT_TRACK, slot) }
            next.masterInsertFx.forEach { slot ->
                val type = SynthEngine.EffectType.values().firstOrNull { it.value == slot.effectType }
                if (type != null && type != SynthEngine.EffectType.None) {
                    SynthEngine.addInsertEffect(MASTER_INSERT_TRACK, slot.slotIndex, type)
                    slot.params.forEach { (paramId, value) -> SynthEngine.setInsertParam(MASTER_INSERT_TRACK, slot.slotIndex, paramId, value) }
                    SynthEngine.setInsertBypass(MASTER_INSERT_TRACK, slot.slotIndex, slot.bypass)
                }
            }
        }
    }

    private fun syncPadsDiff(
        prevPads: List<PadSettings>,
        nextPads: List<PadSettings>,
        padSynthStates: Map<Int, com.jujidaw.model.SynthState>,
    ) {
        for (i in 0 until STUDIO_PAD_COUNT) {
            val prev = prevPads.getOrNull(i) ?: PadSettings()
            val next = nextPads.getOrNull(i) ?: PadSettings()
            if (prev == next) continue

            if (prev.samplePath != next.samplePath) {
                SynthEngine.releasePad(i)
                SynthEngine.clearPad(i)
                if (next.samplePath.isNotEmpty() && File(next.samplePath).isFile) {
                    SynthEngine.loadSampleToPad(next.samplePath, i)
                }
            }

            val pp = prev.params
            val np = next.params
            if (pp != np) {
                if (pp.pitch != np.pitch) SynthEngine.setPadParam(i, PadParamIds.PITCH, np.pitch)
                if (pp.pan != np.pan) SynthEngine.setPadParam(i, PadParamIds.PAN, np.pan)
                if (pp.volume != np.volume) SynthEngine.setPadParam(i, PadParamIds.VOLUME, np.volume)
                if (pp.attack != np.attack) SynthEngine.setPadParam(i, PadParamIds.ATTACK, np.attack)
                if (pp.release != np.release) SynthEngine.setPadParam(i, PadParamIds.RELEASE, np.release)
                if (pp.filterCutoff != np.filterCutoff) SynthEngine.setPadParam(i, PadParamIds.FILTER_CUTOFF, np.filterCutoff)
                if (pp.filterResonance != np.filterResonance) SynthEngine.setPadParam(i, PadParamIds.FILTER_RESONANCE, np.filterResonance)
                if (pp.reverse != np.reverse) SynthEngine.setPadParam(i, PadParamIds.REVERSE, if (np.reverse) 1f else 0f)
                if (pp.loop != np.loop) SynthEngine.setPadParam(i, PadParamIds.LOOP, if (np.loop) 1f else 0f)
                if (pp.oneShot != np.oneShot) SynthEngine.setPadParam(i, PadParamIds.ONE_SHOT, if (np.oneShot) 1f else 0f)
                if (pp.useFilter != np.useFilter) SynthEngine.setPadParam(i, PadParamIds.USE_FILTER, if (np.useFilter) 1f else 0f)
                if (pp.synthRootNote != np.synthRootNote) SynthEngine.setPadParam(i, PadParamIds.SYNTH_ROOT_NOTE, np.synthRootNote.toFloat())
                if (pp.synthMode != np.synthMode) {
                    SynthEngine.setPadParam(i, PadParamIds.SYNTH_MODE, if (np.synthMode) 1f else 0f)
                    SynthEngine.setPadSynthEnabled(i, np.synthMode)
                    if (np.synthMode) {
                        val state = padSynthStates[i] ?: defaultTrackSynthState()
                        SynthEngine.applyPadSynthState(i, state.toParamsArray())
                    }
                }
            }
        }
    }

    private fun syncPadSynthDiff(
        prevStates: Map<Int, com.jujidaw.model.SynthState>,
        nextStates: Map<Int, com.jujidaw.model.SynthState>,
        pads: List<PadSettings>,
    ) {
        for (i in 0 until STUDIO_PAD_COUNT) {
            val prev = prevStates[i]
            val next = nextStates[i]
            if (prev == next) continue
            val synthMode = pads.getOrNull(i)?.params?.synthMode == true
            if (synthMode && next != null) {
                SynthEngine.setPadSynthEnabled(i, true)
                SynthEngine.applyPadSynthState(i, next.toParamsArray())
            }
        }
    }

    private companion object {
        private const val MAX_INSERTS = 4
        private const val MASTER_INSERT_TRACK = 16
    }
}
