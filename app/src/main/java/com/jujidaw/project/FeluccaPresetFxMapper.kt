package com.jujidaw.project

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.SynthEngine.EffectType

private const val FELUCCA_FX_SCALE = 127f
private const val SLOT_DISTORTION = 0
private const val SLOT_CHORUS = 1
private const val BUS_DELAY = 0
private const val BUS_REVERB = 1

data class AppliedFeluccaFx(
    val slot0: InsertFxSlot? = null,
    val slot1: InsertFxSlot? = null,
    val sendALevel: Float = 0f,
    val sendBLevel: Float = 0f,
    val addedBusAEffect: Boolean = false,
    val addedBusBEffect: Boolean = false,
)

/**
 * Pure transformation applying Felucca preset FX send hints (`[DIST, CHORUS, DELAY, REVERB]`)
 * onto a [MixerState] snapshot without touching user insert slots 2..3 or non-empty bus chains,
 * returning both the next [MixerState] and the [AppliedFeluccaFx] record for safe teardown.
 */
fun applyFeluccaPresetFxWithSnapshot(
    currentMixer: MixerState,
    trackIndex: Int,
    fxSends: List<Int>,
): Pair<MixerState, AppliedFeluccaFx> {
    if (trackIndex !in currentMixer.tracks.indices) return currentMixer to AppliedFeluccaFx()

    val distRaw = fxSends.getOrElse(0) { -1 }
    val chorusRaw = fxSends.getOrElse(1) { -1 }
    val delayRaw = fxSends.getOrElse(2) { -1 }
    val reverbRaw = fxSends.getOrElse(3) { -1 }

    val distLevel = if (distRaw > 0) (distRaw.coerceAtMost(127) / FELUCCA_FX_SCALE) else 0f
    val chorusLevel = if (chorusRaw > 0) (chorusRaw.coerceAtMost(127) / FELUCCA_FX_SCALE) else 0f
    val sendA = if (delayRaw > 0) (delayRaw.coerceAtMost(127) / FELUCCA_FX_SCALE) else 0f
    val sendB = if (reverbRaw > 0) (reverbRaw.coerceAtMost(127) / FELUCCA_FX_SCALE) else 0f

    val oldTrack = currentMixer.tracks[trackIndex]
    val nextInserts = updatePresetInsertSlots(oldTrack.insertFx, distLevel, chorusLevel)
    val nextTrack = oldTrack.copy(
        sendALevel = sendA,
        sendBLevel = sendB,
        insertFx = nextInserts,
    )

    val addedBusA =
        sendA > 0f && currentMixer.busA.insertFx.none {
            it.slotIndex == 0 || it.effectType == EffectType.Delay.value
        }
    val nextBusA =
        if (addedBusA) {
            currentMixer.busA.copy(
                insertFx = currentMixer.busA.insertFx + defaultFeluccaDelayBusSlot(),
            )
        } else {
            currentMixer.busA
        }

    val addedBusB =
        sendB > 0f && currentMixer.busB.insertFx.none {
            it.slotIndex == 0 || it.effectType == EffectType.Reverb.value
        }
    val nextBusB =
        if (addedBusB) {
            currentMixer.busB.copy(
                insertFx = currentMixer.busB.insertFx + defaultFeluccaReverbBusSlot(),
            )
        } else {
            currentMixer.busB
        }

    val nextMixer =
        currentMixer.copy(
            tracks = currentMixer.tracks.mapIndexed { idx, track ->
                if (idx == trackIndex) nextTrack else track
            },
            busA = nextBusA,
            busB = nextBusB,
        )
    val applied =
        AppliedFeluccaFx(
            slot0 = if (distLevel > 0f) nextInserts.firstOrNull { it.slotIndex == SLOT_DISTORTION } else null,
            slot1 = if (chorusLevel > 0f) nextInserts.firstOrNull { it.slotIndex == SLOT_CHORUS } else null,
            sendALevel = sendA,
            sendBLevel = sendB,
            addedBusAEffect = addedBusA,
            addedBusBEffect = addedBusB,
        )
    return nextMixer to applied
}

/**
 * Pure transformation applying Felucca preset FX send hints (`[DIST, CHORUS, DELAY, REVERB]`)
 * onto a [MixerState] snapshot without touching user insert slots 2..3 or non-empty bus chains.
 */
fun mapFeluccaPresetFx(
    currentMixer: MixerState,
    trackIndex: Int,
    fxSends: List<Int>,
): MixerState = applyFeluccaPresetFxWithSnapshot(currentMixer, trackIndex, fxSends).first

/**
 * Pure transformation removing only the inserts, sends, and empty bus defaults previously seeded
 * by Felucca on [trackIndex], preserving any FX edited manually by the user or slots 2..3.
 */
fun clearFeluccaPresetFx(
    currentMixer: MixerState,
    trackIndex: Int,
    applied: AppliedFeluccaFx,
): MixerState {
    if (trackIndex !in currentMixer.tracks.indices) return currentMixer

    val oldTrack = currentMixer.tracks[trackIndex]
    val nextInserts =
        oldTrack.insertFx.filterNot { slot ->
            (slot.slotIndex == SLOT_DISTORTION && applied.slot0 != null && slot == applied.slot0) ||
                (slot.slotIndex == SLOT_CHORUS && applied.slot1 != null && slot == applied.slot1)
        }
    val nextSendA =
        if (applied.sendALevel > 0f && kotlin.math.abs(oldTrack.sendALevel - applied.sendALevel) < 1e-4f) {
            0f
        } else {
            oldTrack.sendALevel
        }
    val nextSendB =
        if (applied.sendBLevel > 0f && kotlin.math.abs(oldTrack.sendBLevel - applied.sendBLevel) < 1e-4f) {
            0f
        } else {
            oldTrack.sendBLevel
        }
    val nextTrack =
        oldTrack.copy(
            sendALevel = nextSendA,
            sendBLevel = nextSendB,
            insertFx = nextInserts,
        )
    val nextTracks =
        currentMixer.tracks.mapIndexed { idx, track ->
            if (idx == trackIndex) nextTrack else track
        }

    val nextBusA =
        if (applied.addedBusAEffect &&
            nextTracks.all { it.sendALevel <= 1e-4f } &&
            currentMixer.busA.insertFx.any { it == defaultFeluccaDelayBusSlot() }
        ) {
            currentMixer.busA.copy(
                insertFx = currentMixer.busA.insertFx.filterNot { it == defaultFeluccaDelayBusSlot() },
            )
        } else {
            currentMixer.busA
        }

    val nextBusB =
        if (applied.addedBusBEffect &&
            nextTracks.all { it.sendBLevel <= 1e-4f } &&
            currentMixer.busB.insertFx.any { it == defaultFeluccaReverbBusSlot() }
        ) {
            currentMixer.busB.copy(
                insertFx = currentMixer.busB.insertFx.filterNot { it == defaultFeluccaReverbBusSlot() },
            )
        } else {
            currentMixer.busB
        }

    return currentMixer.copy(
        tracks = nextTracks,
        busA = nextBusA,
        busB = nextBusB,
    )
}

private fun defaultFeluccaDelayBusSlot(): InsertFxSlot =
    InsertFxSlot(
        slotIndex = 0,
        effectType = EffectType.Delay.value,
        bypass = false,
        params = mapOf(0 to 1.0f, 1 to 0.35f, 2 to 0.35f),
    )

private fun defaultFeluccaReverbBusSlot(): InsertFxSlot =
    InsertFxSlot(
        slotIndex = 0,
        effectType = EffectType.Reverb.value,
        bypass = false,
        params = mapOf(0 to 1.0f, 1 to 0.55f),
    )

private fun updatePresetInsertSlots(
    existing: List<InsertFxSlot>,
    distLevel: Float,
    chorusLevel: Float,
): List<InsertFxSlot> {
    val preservedOther = existing.filter { it.slotIndex != SLOT_DISTORTION && it.slotIndex != SLOT_CHORUS }
    val oldSlot0 = existing.firstOrNull { it.slotIndex == SLOT_DISTORTION }
    val oldSlot1 = existing.firstOrNull { it.slotIndex == SLOT_CHORUS }

    val nextSlot0: InsertFxSlot? =
        if (distLevel > 0f) {
            InsertFxSlot(
                slotIndex = SLOT_DISTORTION,
                effectType = EffectType.Distortion.value,
                bypass = false,
                params = mapOf(0 to distLevel, 1 to (distLevel * 1.2f).coerceAtMost(1f)),
            )
        } else if (oldSlot0 != null && oldSlot0.effectType != EffectType.Distortion.value) {
            oldSlot0
        } else {
            null
        }

    val nextSlot1: InsertFxSlot? =
        if (chorusLevel > 0f) {
            InsertFxSlot(
                slotIndex = SLOT_CHORUS,
                effectType = EffectType.Chorus.value,
                bypass = false,
                params = mapOf(0 to 0.35f, 1 to 0.45f, 2 to chorusLevel),
            )
        } else if (oldSlot1 != null && oldSlot1.effectType != EffectType.Chorus.value) {
            oldSlot1
        } else {
            null
        }

    return (listOfNotNull(nextSlot0, nextSlot1) + preservedOther).sortedBy { it.slotIndex }
}

/**
 * Applies Felucca preset FX hints to both [MixerSessionStore] and the native [SynthEngine] mixer,
 * recording which inserts/sends were auto-seeded so returning a track to Juji Synth can cleanly
 * strip them without clobbering user FX.
 */
object FeluccaPresetFxMapper {
    private val appliedByTrack = mutableMapOf<Int, AppliedFeluccaFx>()
    private var busAAutoSeeded = false
    private var busBAutoSeeded = false

    fun apply(trackIndex: Int, fxSends: List<Int>) {
        if (trackIndex !in 0 until 16) return
        var applied = AppliedFeluccaFx()
        val (before, after) = MixerSessionStore.updateAndGetTransition { current ->
            val (next, snapshot) = applyFeluccaPresetFxWithSnapshot(current, trackIndex, fxSends)
            applied = snapshot
            next
        }
        synchronized(appliedByTrack) {
            if (applied.addedBusAEffect) busAAutoSeeded = true
            if (applied.addedBusBEffect) busBAutoSeeded = true
            appliedByTrack[trackIndex] =
                applied.copy(
                    addedBusAEffect = busAAutoSeeded,
                    addedBusBEffect = busBAutoSeeded,
                )
        }
        syncMixerTransitionToNative(trackIndex, before, after)
    }

    fun clearTrack(trackIndex: Int) {
        if (trackIndex !in 0 until 16) return
        val applied = synchronized(appliedByTrack) {
            val entry = appliedByTrack.remove(trackIndex) ?: return
            entry.copy(
                addedBusAEffect = busAAutoSeeded,
                addedBusBEffect = busBAutoSeeded,
            )
        }
        val (before, after) = MixerSessionStore.updateAndGetTransition { current ->
            clearFeluccaPresetFx(current, trackIndex, applied)
        }
        synchronized(appliedByTrack) {
            if (after.busA.insertFx.none { it == defaultFeluccaDelayBusSlot() }) {
                busAAutoSeeded = false
            }
            if (after.busB.insertFx.none { it == defaultFeluccaReverbBusSlot() }) {
                busBAutoSeeded = false
            }
        }
        syncMixerTransitionToNative(trackIndex, before, after)
    }

    fun resetTracking() {
        synchronized(appliedByTrack) {
            appliedByTrack.clear()
            busAAutoSeeded = false
            busBAutoSeeded = false
        }
    }

    private fun syncMixerTransitionToNative(
        trackIndex: Int,
        before: MixerState,
        after: MixerState,
    ) {
        if (!SynthEngine.isLoaded) return

        val beforeTrack = before.tracks.getOrNull(trackIndex) ?: return
        val afterTrack = after.tracks.getOrNull(trackIndex) ?: return

        syncTrackSlot(trackIndex, SLOT_DISTORTION, beforeTrack, afterTrack)
        syncTrackSlot(trackIndex, SLOT_CHORUS, beforeTrack, afterTrack)
        SynthEngine.setSendLevel(trackIndex, BUS_DELAY, afterTrack.sendALevel)
        SynthEngine.setSendLevel(trackIndex, BUS_REVERB, afterTrack.sendBLevel)

        syncBusSlotTransition(BUS_DELAY, before.busA, after.busA)
        syncBusSlotTransition(BUS_REVERB, before.busB, after.busB)
    }

    private fun syncBusSlotTransition(
        busIndex: Int,
        beforeBus: BusState,
        afterBus: BusState,
    ) {
        if (beforeBus == afterBus) return
        val beforeSlot = beforeBus.insertFx.firstOrNull { it.slotIndex == 0 }
        val afterSlot = afterBus.insertFx.firstOrNull { it.slotIndex == 0 }
        if (beforeSlot != null && afterSlot == null) {
            SynthEngine.removeBusInsertEffect(busIndex, 0)
        } else if (afterSlot != null && afterSlot != beforeSlot) {
            applyBusSlot(busIndex, afterSlot)
        }
    }

    private fun syncTrackSlot(
        trackIndex: Int,
        slotIndex: Int,
        before: TrackState,
        after: TrackState,
    ) {
        val oldSlot = before.insertFx.firstOrNull { it.slotIndex == slotIndex }
        val newSlot = after.insertFx.firstOrNull { it.slotIndex == slotIndex }
        if (oldSlot == newSlot) return

        if (newSlot == null) {
            SynthEngine.removeInsertEffect(trackIndex, slotIndex)
            return
        }
        val type = EffectType.entries.firstOrNull { it.value == newSlot.effectType } ?: return
        SynthEngine.addInsertEffect(trackIndex, slotIndex, type)
        SynthEngine.setInsertBypass(trackIndex, slotIndex, newSlot.bypass)
        for ((paramId, value) in newSlot.params) {
            SynthEngine.setInsertParam(trackIndex, slotIndex, paramId, value)
        }
    }

    private fun applyBusSlot(busIndex: Int, slot: InsertFxSlot) {
        val type = EffectType.entries.firstOrNull { it.value == slot.effectType } ?: return
        SynthEngine.addBusInsertEffect(busIndex, slot.slotIndex, type)
        SynthEngine.setBusInsertBypass(busIndex, slot.slotIndex, slot.bypass)
        for ((paramId, value) in slot.params) {
            SynthEngine.setBusInsertParam(busIndex, slot.slotIndex, paramId, value)
        }
    }
}
