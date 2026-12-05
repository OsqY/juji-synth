package com.jujidaw.project

import com.jujidaw.ui.keyboard.KeyboardTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveTrackRoutingTest {
    @Test
    fun synthTargetFollowsActiveTrackAndFeluccaVsSubtractiveRouting() {
        val instruments = mapOf(2 to TrackInstrumentKind.FELUCCA)
        val lookup: (Int) -> TrackInstrumentKind = { track ->
            instruments[track] ?: TrackInstrumentKind.SUBTRACTIVE
        }

        assertEquals(
            ResolvedNoteDestination.SubtractiveTrack(0),
            resolveNoteDestination(KeyboardTarget.Synth, activeTrack = 0, instrumentForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.SubtractiveTrack(4),
            resolveNoteDestination(KeyboardTarget.Synth, activeTrack = 4, instrumentForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.FeluccaTrack(2),
            resolveNoteDestination(KeyboardTarget.Synth, activeTrack = 2, instrumentForTrack = lookup),
        )
    }

    @Test
    fun explicitTrackTargetAlsoHonorsFeluccaOnThatTrack() {
        val instruments = mapOf(5 to TrackInstrumentKind.FELUCCA)
        val lookup: (Int) -> TrackInstrumentKind = { track ->
            instruments[track] ?: TrackInstrumentKind.SUBTRACTIVE
        }

        assertEquals(
            ResolvedNoteDestination.FeluccaTrack(5),
            resolveNoteDestination(KeyboardTarget.Track(5), activeTrack = 0, instrumentForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.SubtractiveTrack(3),
            resolveNoteDestination(KeyboardTarget.Track(3), activeTrack = 5, instrumentForTrack = lookup),
        )
    }

    @Test
    fun firmwareModuleSourcesRouteActiveAndExplicitTracksWithChannel() {
        val sources =
            mapOf(
                1 to TrackSoundSource.Felucca,
                4 to TrackSoundSource.FirmwareModule(moduleId = "jiant", channel = 3),
            )
        val lookup: (Int) -> TrackSoundSource = { track -> sources[track] ?: TrackSoundSource.Subtractive }

        assertEquals(
            ResolvedNoteDestination.ModuleTrack(trackIndex = 4, moduleId = "jiant", channel = 3),
            resolveNoteDestination(KeyboardTarget.Synth, activeTrack = 4, sourceForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.ModuleTrack(trackIndex = 4, moduleId = "jiant", channel = 3),
            resolveNoteDestination(KeyboardTarget.Track(4), activeTrack = 0, sourceForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.FeluccaTrack(trackIndex = 1),
            resolveNoteDestination(KeyboardTarget.Track(1), activeTrack = 4, sourceForTrack = lookup),
        )
    }

    @Test
    fun padAndSamplerTargetsResolveDirectly() {
        val lookup: (Int) -> TrackInstrumentKind = { TrackInstrumentKind.FELUCCA }

        assertEquals(
            ResolvedNoteDestination.SynthPad(17),
            resolveNoteDestination(KeyboardTarget.SelectedPad(17), activeTrack = 0, instrumentForTrack = lookup),
        )
        assertEquals(
            ResolvedNoteDestination.SamplerPad(6),
            resolveNoteDestination(KeyboardTarget.SamplerA, activeTrack = 0, instrumentForTrack = lookup, note = 38),
        )
        assertEquals(
            ResolvedNoteDestination.SamplerPad(22),
            resolveNoteDestination(KeyboardTarget.SamplerB, activeTrack = 0, instrumentForTrack = lookup, note = 38),
        )
    }

    @Test
    fun activeTrackStoreClampsAndPublishesTrackUpdates() {
        ActiveTrackStore.reset()
        assertEquals(0, ActiveTrackStore.activeTrack.value)

        ActiveTrackStore.selectTrack(6)
        assertEquals(6, ActiveTrackStore.activeTrack.value)

        // Out-of-range track indices are ignored safely
        ActiveTrackStore.selectTrack(-1)
        ActiveTrackStore.selectTrack(16)
        assertEquals(6, ActiveTrackStore.activeTrack.value)

        ActiveTrackStore.reset()
        assertEquals(0, ActiveTrackStore.activeTrack.value)
        assertEquals(true, ActiveTrackStore.preferTrackTarget.value)

        // Selecting a synth pad yields preference until track/Shape re-focuses a track.
        ActiveTrackStore.onSynthPadSelected()
        assertEquals(false, ActiveTrackStore.preferTrackTarget.value)

        ActiveTrackStore.selectTrack(0, focusTrack = true)
        assertEquals(true, ActiveTrackStore.preferTrackTarget.value)
    }
}
