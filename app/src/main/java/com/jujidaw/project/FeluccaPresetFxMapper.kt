package com.jujidaw.project

import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.SynthEngine.EffectType

private const val FELUCCA_FX_SCALE = 127f
private const val SLOT_DISTORTION = 0
private const val SLOT_CHORUS = 1
private const val BUS_DELAY = 0
private const val BUS_REVERB = 1

/**
 * Pure transformation applying Felucca preset FX send hints (`[DIST, CHORUS, DELAY, REVERB]`)
 * onto a [MixerState] snapshot without touching user insert slots 2..3 or non-empty bus chains.
 */
fun mapFeluccaPresetFx(
    currentMixer: MixerState,
    trackIndex: Int,
    fxSends: List<Int>,
): MixerState {
    if (trackIndex !in currentMixer.tracks.indices) return currentMixer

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

    val nextBusA =
        if (sendA > 0f && currentMixer.busA.insertFx.none {
                it.slotIndex == 0 || it.effectType == EffectType.Delay.value
            }
        ) {
            currentMixer.busA.copy(
                insertFx = currentMixer.busA.insertFx + InsertFxSlot(
                    slotIndex = 0,
                    effectType = EffectType.Delay.value,
                    bypass = false,
                    params = mapOf(0 to 1.0f, 1 to 0.35f, 2 to 0.35f),
                ),
            )
        } else {
            currentMixer.busA
        }

    val nextBusB =
        if (sendB > 0f && currentMixer.busB.insertFx.none {
                it.slotIndex == 0 || it.effectType == EffectType.Reverb.value
            }
        ) {
            currentMixer.busB.copy(
                insertFx = currentMixer.busB.insertFx + InsertFxSlot(
                    slotIndex = 0,
                    effectType = EffectType.Reverb.value,
                    bypass = false,
                    params = mapOf(0 to 1.0f, 1 to 0.55f),
                ),
            )
        } else {
            currentMixer.busB
        }

    return currentMixer.copy(
        tracks = currentMixer.tracks.mapIndexed { idx, track ->
            if (idx == trackIndex) nextTrack else track
        },
        busA = nextBusA,
        busB = nextBusB,
    )
}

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
 * Applies Felucca preset FX hints to both [MixerSessionStore] and the native [SynthEngine] mixer.
 */
object FeluccaPresetFxMapper {
    fun apply(trackIndex: Int, fxSends: List<Int>) {
        if (trackIndex !in 0 until 16) return
        val (before, after) = MixerSessionStore.updateAndGetTransition { current ->
            mapFeluccaPresetFx(current, trackIndex, fxSends)
        }

        if (!SynthEngine.isLoaded) return

        val beforeTrack = before.tracks.getOrNull(trackIndex) ?: return
        val afterTrack = after.tracks.getOrNull(trackIndex) ?: return

        syncTrackSlot(trackIndex, SLOT_DISTORTION, beforeTrack, afterTrack)
        syncTrackSlot(trackIndex, SLOT_CHORUS, beforeTrack, afterTrack)
        SynthEngine.setSendLevel(trackIndex, BUS_DELAY, afterTrack.sendALevel)
        SynthEngine.setSendLevel(trackIndex, BUS_REVERB, afterTrack.sendBLevel)

        if (before.busA != after.busA) {
            after.busA.insertFx.firstOrNull { it.slotIndex == 0 }?.let { slot ->
                applyBusSlot(BUS_DELAY, slot)
            }
        }
        if (before.busB != after.busB) {
            after.busB.insertFx.firstOrNull { it.slotIndex == 0 }?.let { slot ->
                applyBusSlot(BUS_REVERB, slot)
            }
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
