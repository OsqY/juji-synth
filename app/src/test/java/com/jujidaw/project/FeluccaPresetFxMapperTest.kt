package com.jujidaw.project

import com.jujidaw.audio.SynthEngine.EffectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeluccaPresetFxMapperTest {
    @Test
    fun mapsDistChorusDelayReverbAndSeedsEmptyBuses() {
        val initial = MixerState()
        val updated = mapFeluccaPresetFx(
            currentMixer = initial,
            trackIndex = 2,
            fxSends = listOf(35, 20, 10, 40),
        )

        val track = updated.tracks[2]
        val dist = track.insertFx.firstOrNull { it.slotIndex == 0 }
        val chorus = track.insertFx.firstOrNull { it.slotIndex == 1 }
        assertEquals(EffectType.Distortion.value, dist?.effectType)
        assertEquals(35f / 127f, dist?.params?.get(0) ?: -1f, 1e-5f)
        assertEquals(EffectType.Chorus.value, chorus?.effectType)
        assertEquals(20f / 127f, chorus?.params?.get(2) ?: -1f, 1e-5f)
        assertEquals(10f / 127f, track.sendALevel, 1e-5f)
        assertEquals(40f / 127f, track.sendBLevel, 1e-5f)

        assertEquals(EffectType.Delay.value, updated.busA.insertFx.single().effectType)
        assertEquals(1.0f, updated.busA.insertFx.single().params[0] ?: 0f, 1e-5f)
        assertEquals(EffectType.Reverb.value, updated.busB.insertFx.single().effectType)
        assertEquals(1.0f, updated.busB.insertFx.single().params[0] ?: 0f, 1e-5f)
    }

    @Test
    fun preservesUserSlotsTwoAndThreeAndNonEmptyBusChains() {
        val userSlot2 = InsertFxSlot(slotIndex = 2, effectType = EffectType.Compressor.value, params = mapOf(0 to 0.6f))
        val userSlot3 = InsertFxSlot(slotIndex = 3, effectType = EffectType.Eq.value, params = mapOf(0 to 0.5f))
        val userBusA = BusState(
            faderDb = -3f,
            insertFx = listOf(InsertFxSlot(slotIndex = 0, effectType = EffectType.Filter.value, params = mapOf(0 to 0.4f))),
        )
        val initial = MixerState(
            tracks = List(16) { idx ->
                if (idx == 1) TrackState(insertFx = listOf(userSlot2, userSlot3)) else TrackState()
            },
            busA = userBusA,
        )

        val updated = mapFeluccaPresetFx(initial, trackIndex = 1, fxSends = listOf(50, 0, 25, 0))
        val track = updated.tracks[1]
        assertEquals(userSlot2, track.insertFx.first { it.slotIndex == 2 })
        assertEquals(userSlot3, track.insertFx.first { it.slotIndex == 3 })
        assertEquals(EffectType.Distortion.value, track.insertFx.first { it.slotIndex == 0 }.effectType)
        assertNull(track.insertFx.firstOrNull { it.slotIndex == 1 })
        assertEquals(userBusA, updated.busA)
        assertTrue(updated.busB.insertFx.isEmpty())
    }

    @Test
    fun subsequentDryPresetRemovesPresetDistChorusWithoutTouchingUnrelatedSlotZero() {
        val withFx = mapFeluccaPresetFx(MixerState(), trackIndex = 0, fxSends = listOf(64, 64, 30, 30))
        val cleared = mapFeluccaPresetFx(withFx, trackIndex = 0, fxSends = listOf(0, 0, 0, 0))
        assertTrue(cleared.tracks[0].insertFx.isEmpty())
        assertEquals(0f, cleared.tracks[0].sendALevel, 1e-5f)
        assertEquals(0f, cleared.tracks[0].sendBLevel, 1e-5f)

        // If user manually placed an EQ in slot 0, a dry Felucca preset does not remove it.
        val userEq = InsertFxSlot(slotIndex = 0, effectType = EffectType.Eq.value)
        val manual = MixerState(
            tracks = List(16) { idx -> if (idx == 0) TrackState(insertFx = listOf(userEq)) else TrackState() },
        )
        val kept = mapFeluccaPresetFx(manual, trackIndex = 0, fxSends = listOf(-1, -1, 0, 0))
        assertEquals(listOf(userEq), kept.tracks[0].insertFx)
    }

    @Test
    fun updateAndGetTransitionAppliesAtomicallyWithoutDroppingConcurrentTrackEdits() {
        val prior = MixerSessionStore.snapshot()
        try {
            MixerSessionStore.set(MixerState())
            MixerSessionStore.updateTrack(5) { it.copy(faderDb = -6.0f, mute = true) }
            val (before, after) = MixerSessionStore.updateAndGetTransition { state ->
                mapFeluccaPresetFx(state, trackIndex = 2, fxSends = listOf(40, 0, 20, 30))
            }
            assertEquals(-6.0f, before.tracks[5].faderDb, 1e-5f)
            assertEquals(-6.0f, after.tracks[5].faderDb, 1e-5f)
            assertTrue(after.tracks[5].mute)
            assertEquals(20f / 127f, after.tracks[2].sendALevel, 1e-5f)
        } finally {
            MixerSessionStore.set(prior)
        }
    }

    @Test
    fun clearingTrackRemovesOnlyAutoAppliedFeluccaFxAndPreservesUserSlots() {
        val userSlot2 = InsertFxSlot(slotIndex = 2, effectType = EffectType.Eq.value, params = mapOf(0 to 0.7f))
        val initial = MixerState(
            tracks = List(16) { idx ->
                if (idx == 1) TrackState(insertFx = listOf(userSlot2)) else TrackState()
            },
        )
        val (withFelucca, applied) = applyFeluccaPresetFxWithSnapshot(
            currentMixer = initial,
            trackIndex = 1,
            fxSends = listOf(48, 32, 24, 16),
        )
        assertTrue(withFelucca.tracks[1].insertFx.any { it.slotIndex == 0 && it.effectType == EffectType.Distortion.value })
        assertTrue(withFelucca.tracks[1].insertFx.any { it.slotIndex == 1 && it.effectType == EffectType.Chorus.value })
        assertTrue(withFelucca.tracks[1].sendALevel > 0f)
        assertTrue(withFelucca.tracks[1].sendBLevel > 0f)

        val cleared = clearFeluccaPresetFx(withFelucca, trackIndex = 1, applied = applied)
        val track = cleared.tracks[1]
        assertEquals(listOf(userSlot2), track.insertFx)
        assertEquals(0f, track.sendALevel, 1e-5f)
        assertEquals(0f, track.sendBLevel, 1e-5f)
        assertTrue(cleared.busA.insertFx.isEmpty())
        assertTrue(cleared.busB.insertFx.isEmpty())
    }

    @Test
    fun mapperClearTrackStripsSharedBusDefaultsOnceLastFeluccaTrackExits() {
        val prior = MixerSessionStore.snapshot()
        try {
            MixerSessionStore.set(MixerState())
            FeluccaPresetFxMapper.resetTracking()

            FeluccaPresetFxMapper.apply(trackIndex = 0, fxSends = listOf(40, 0, 25, 30))
            FeluccaPresetFxMapper.apply(trackIndex = 1, fxSends = listOf(0, 35, 20, 15))
            assertTrue(MixerSessionStore.snapshot().busA.insertFx.isNotEmpty())
            assertTrue(MixerSessionStore.snapshot().busB.insertFx.isNotEmpty())

            // Track 0 exits first -> bus defaults must stay because Track 1 still sends to them.
            FeluccaPresetFxMapper.clearTrack(0)
            assertEquals(0f, MixerSessionStore.snapshot().tracks[0].sendALevel, 1e-5f)
            assertTrue(MixerSessionStore.snapshot().busA.insertFx.isNotEmpty())
            assertTrue(MixerSessionStore.snapshot().busB.insertFx.isNotEmpty())

            // Last track exits -> shared auto-seeded bus defaults are stripped too.
            FeluccaPresetFxMapper.clearTrack(1)
            assertEquals(0f, MixerSessionStore.snapshot().tracks[1].sendBLevel, 1e-5f)
            assertTrue(MixerSessionStore.snapshot().busA.insertFx.isEmpty())
            assertTrue(MixerSessionStore.snapshot().busB.insertFx.isEmpty())
        } finally {
            FeluccaPresetFxMapper.resetTracking()
            MixerSessionStore.set(prior)
        }
    }
}
