package com.jujidaw.project

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.model.Arrangement
import com.jujidaw.model.PatternClip
import com.jujidaw.model.defaultTrackSynthState
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

class StudioSessionStoreTest {
    private class FakeStudioEngineSync(
        private val controllerProvider: () -> StudioSessionController,
    ) : StudioEngineSync {
        data class Transition(
            val before: StudioSessionDocument,
            val after: StudioSessionDocument,
            val wasApplyingSync: Boolean,
            val snapshotFromWorkerThread: StudioSessionDocument,
        )

        val transitions = mutableListOf<Transition>()
        private val executor = Executors.newSingleThreadExecutor()

        override fun onDocumentTransition(
            before: StudioSessionDocument,
            after: StudioSessionDocument,
        ) {
            val controller = controllerProvider()
            // Verify Guardrail #1: lock is NOT held during onDocumentTransition, so another
            // thread can read snapshot() without deadlocking, and ThreadLocal sync flag is true.
            val workerSnapshot = executor.submit<StudioSessionDocument> { controller.snapshot() }.get()
            transitions.add(
                Transition(
                    before = before,
                    after = after,
                    wasApplyingSync = controller.isApplyingEngineSync,
                    snapshotFromWorkerThread = workerSnapshot,
                ),
            )
        }

        fun shutdown() {
            executor.shutdownNow()
        }
    }

    @Test
    fun interleavedUndoAndRedoAcrossTimelineMixerAndPadSynth() {
        lateinit var controller: StudioSessionController
        val fakeSync = FakeStudioEngineSync { controller }
        controller = StudioSessionController(engineSync = fakeSync)
        try {
            val clip = PatternClip(id = "c1", trackIndex = 0, startTick = 0L, durationTicks = 480L, patternId = 0)
            assertTrue(
                controller.commitEdit(StudioEditKind.TIMELINE, "Add clip") { doc ->
                    doc.copy(timeline = doc.timeline.copy(arrangement = doc.timeline.arrangement.copy(clips = listOf(clip))))
                },
            )
            assertTrue(
                controller.commitEdit(StudioEditKind.MIXER, "Mute track 0") { doc ->
                    doc.copy(
                        mixer = doc.mixer.copy(
                            tracks = doc.mixer.tracks.mapIndexed { idx, t -> if (idx == 0) t.copy(mute = true) else t },
                        ),
                    )
                },
            )
            val synthState = defaultTrackSynthState().copy(filterCutoff = 0.25f)
            assertTrue(
                controller.commitEdit(StudioEditKind.TRACK_SYNTH, "Set cutoff") { doc ->
                    doc.copy(trackSynthStates = doc.trackSynthStates + (0 to synthState))
                },
            )
            val padSettings = PadSettings(params = PadParamValues(volume = 0.6f, synthMode = true))
            assertTrue(
                controller.commitEdit(StudioEditKind.PAD_SETTINGS, "Enable pad 0 synth") { doc ->
                    val list = doc.pads.toMutableList()
                    list[0] = padSettings
                    doc.copy(pads = list)
                },
            )

            assertEquals(4, controller.undoCount)
            assertFalse(controller.isApplyingEngineSync)

            // Undo 4 -> 3 -> 2 -> 1 -> 0
            controller.undo()
            assertFalse(controller.snapshot().pads[0].params.synthMode)
            assertEquals(synthState, controller.snapshot().trackSynthStates[0])

            controller.undo()
            assertTrue(controller.snapshot().trackSynthStates.isEmpty())
            assertTrue(controller.snapshot().mixer.tracks[0].mute)

            controller.undo()
            assertFalse(controller.snapshot().mixer.tracks[0].mute)
            assertEquals(listOf(clip), controller.snapshot().timeline.arrangement.clips)

            controller.undo()
            assertTrue(controller.snapshot().timeline.arrangement.clips.isEmpty())
            assertFalse(controller.canUndo.value)
            assertTrue(controller.canRedo.value)
            assertNull(controller.undo())

            // Verify ThreadLocal sync guard and lock-free transition dispatch
            assertEquals(4, fakeSync.transitions.size)
            assertTrue(fakeSync.transitions.all { it.wasApplyingSync })
            assertFalse(controller.isApplyingEngineSync)

            // Redo all 4
            repeat(4) { controller.redo() }
            assertEquals(listOf(clip), controller.snapshot().timeline.arrangement.clips)
            assertTrue(controller.snapshot().mixer.tracks[0].mute)
            assertEquals(synthState, controller.snapshot().trackSynthStates[0])
            assertTrue(controller.snapshot().pads[0].params.synthMode)
            assertFalse(controller.canRedo.value)
        } finally {
            fakeSync.shutdown()
        }
    }

    @Test
    fun continuousGesturesCoalesceAndMidiSilentUpdatesDoNotFloodHistory() {
        val controller = StudioSessionController()

        // 20-frame fader drag -> 1 undo entry
        for (step in 1..20) {
            val db = -20f + step * 0.5f
            controller.updateGesture("mixer:fader:0", StudioEditKind.MIXER, "Fader 0") { doc ->
                doc.copy(
                    mixer = doc.mixer.copy(
                        tracks = doc.mixer.tracks.mapIndexed { idx, t -> if (idx == 0) t.copy(faderDb = db) else t },
                    ),
                )
            }
        }
        assertTrue(controller.commitGesture("mixer:fader:0"))
        assertEquals(1, controller.undoCount)
        assertEquals(-10f, controller.snapshot().mixer.tracks[0].faderDb, 1e-4f)

        // Switching to another control auto-commits the open gesture
        controller.updateGesture("synth:track:0", StudioEditKind.TRACK_SYNTH, "Synth 0") { doc ->
            doc.copy(trackSynthStates = doc.trackSynthStates + (0 to defaultTrackSynthState().copy(filterCutoff = 0.4f)))
        }
        controller.updateGesture("mixer:pan:0", StudioEditKind.MIXER, "Pan 0") { doc ->
            doc.copy(
                mixer = doc.mixer.copy(
                    tracks = doc.mixer.tracks.mapIndexed { idx, t -> if (idx == 0) t.copy(pan = 0.5f) else t },
                ),
            )
        }
        assertTrue(controller.commitGesture("mixer:pan:0"))
        assertEquals(3, controller.undoCount)

        // Hardware MIDI CC stream via mutateSilent must NOT push history entries
        repeat(50) { i ->
            controller.mutateSilent { doc ->
                doc.copy(
                    mixer = doc.mixer.copy(
                        tracks = doc.mixer.tracks.mapIndexed { idx, t ->
                            if (idx == 1) t.copy(faderDb = -10f + i * 0.1f) else t
                        },
                    ),
                )
            }
        }
        assertEquals(3, controller.undoCount)

        // Cancel with revert restores pre-gesture value without pushing history
        controller.updateGesture("mixer:fader:2", StudioEditKind.MIXER, "Fader 2") { doc ->
            doc.copy(
                mixer = doc.mixer.copy(
                    tracks = doc.mixer.tracks.mapIndexed { idx, t -> if (idx == 2) t.copy(faderDb = -30f) else t },
                ),
            )
        }
        controller.cancelGesture("mixer:fader:2", revert = true)
        assertEquals(0f, controller.snapshot().mixer.tracks[2].faderDb, 1e-4f)
        assertEquals(3, controller.undoCount)
    }

    @Test
    fun projectAutosaveRoundTripParityAndHistoryReset() {
        val controller = StudioSessionController()
        val clip = PatternClip(id = "p1", trackIndex = 1, startTick = 480L, durationTicks = 960L, patternId = 2)
        val doc =
            StudioSessionDocument(
                activeTrack = 0,
                preferTrackTarget = true,
                mixer = MixerState(
                    tracks = List(16) { idx -> if (idx == 0) TrackState(faderDb = -4.5f, mute = true) else TrackState() },
                    masterFaderDb = -1.5f,
                ),
                pads = List(32) { idx ->
                    if (idx == 0) PadSettings(params = PadParamValues(volume = 0.8f, synthMode = true)) else PadSettings()
                },
                padSynthStates = mapOf(0 to defaultTrackSynthState().copy(filterCutoff = 0.33f)),
                trackSynthStates = mapOf(0 to defaultTrackSynthState().copy(filterResonance = 0.72f)),
                trackFeluccaInstruments = mapOf(2 to TrackInstrumentKind.FELUCCA),
                trackFeluccaStates = mapOf(2 to FeluccaTrackState(engine = FeluccaEngine.PHASE, presetIndex = 1, presetName = "BELL")),
                padFeluccaStates = mapOf(3 to FeluccaTrackState(engine = FeluccaEngine.ANALOG, presetIndex = 0, presetName = "INIT")),
                timeline = TimelineDocumentState(arrangement = Arrangement(clips = listOf(clip))),
            )

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            classDiscriminator = "type"
        }
        val project = ProjectAutosave.buildProjectFromDocument(name = "roundtrip", doc = doc)
        val decoded = json.decodeFromString<Project>(json.encodeToString(project))
        val restoredDoc = ProjectAutosave.documentFromProject(decoded)

        assertEquals(doc, restoredDoc)

        controller.commitEdit(StudioEditKind.MIXER, "Pre-load edit") { it.copy(activeTrack = 3) }
        assertTrue(controller.canUndo.value)

        controller.replaceDocument(restoredDoc, clearHistory = true)
        assertEquals(restoredDoc, controller.snapshot())
        assertFalse(controller.canUndo.value)
        assertFalse(controller.canRedo.value)
    }
}
