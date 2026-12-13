package com.jujidaw.ui.main

import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionDocument
import com.jujidaw.project.StudioSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioShellStateTest {

    @Test
    fun `studio exposes exactly three top-level workspaces and complete sub-modes`() {
        assertEquals(
            listOf("Arrange", "Create", "Mix"),
            StudioWorkspace.entries.map { it.label },
        )
        assertEquals(
            listOf("Perform", "Shape", "Sequence", "Boxes"),
            CreateSubMode.entries.map { it.label },
        )
        assertEquals(
            listOf("Pads", "Keys"),
            PerformMode.entries.map { it.label },
        )
        assertEquals(
            listOf("Project", "Settings", "Help"),
            UtilityDestination.entries.map { it.label },
        )
    }

    @Test
    fun `formatTransportPosition zero-pads bars and sanitizes negative or degenerate inputs`() {
        assertEquals("001.1.1", formatTransportPosition(bar = 0, beat = 0, tick = 0L))
        assertEquals("012.4.4", formatTransportPosition(bar = 11, beat = 3, tick = 720L, ticksPerStep = 240))
        assertEquals("001.1.1", formatTransportPosition(bar = -5, beat = -2, tick = -100L))
        assertEquals("001.1.1", formatTransportPosition(bar = 0, beat = 0, tick = 480L, ticksPerStep = 0))
        assertEquals("${Int.MAX_VALUE}.${Int.MAX_VALUE}.1", formatTransportPosition(bar = Int.MAX_VALUE, beat = Int.MAX_VALUE, tick = 0L))
    }

    @Test
    fun `clampStudioBpm and formatStudioBpm enforce 30 to 300 BPM and sanitize non-finite inputs`() {
        assertEquals(30f, clampStudioBpm(10f), 1e-4f)
        assertEquals(300f, clampStudioBpm(450f), 1e-4f)
        assertEquals(128f, clampStudioBpm(128f), 1e-4f)
        assertEquals(STUDIO_DEFAULT_BPM, clampStudioBpm(Float.NaN), 1e-4f)
        assertEquals(STUDIO_DEFAULT_BPM, clampStudioBpm(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals("128", formatStudioBpm(128.4f))
        assertEquals("120", formatStudioBpm(Float.NaN))
    }

    @Test
    fun `useUnifiedTopBar activates only on wide landscape viewports`() {
        assertTrue(useUnifiedTopBar(screenWidthDp = 720, isLandscape = true))
        assertTrue(useUnifiedTopBar(screenWidthDp = 640, isLandscape = true))
        assertFalse(useUnifiedTopBar(screenWidthDp = 639, isLandscape = true))
        assertFalse(useUnifiedTopBar(screenWidthDp = 720, isLandscape = false))
        assertFalse(useUnifiedTopBar(screenWidthDp = 412, isLandscape = false))
    }

    @Test
    fun `useCompactTransportLayout activates at or below 440dp`() {
        assertTrue(useCompactTransportLayout(screenWidthDp = 412))
        assertTrue(useCompactTransportLayout(screenWidthDp = COMPACT_TRANSPORT_MAX_WIDTH_DP))
        assertFalse(useCompactTransportLayout(screenWidthDp = COMPACT_TRANSPORT_MAX_WIDTH_DP + 1))
    }

    @Test
    fun `stepActiveTrack clamps to valid track range and swipeDeltaToTrackStep caps to one step`() {
        assertEquals(0, stepActiveTrack(currentTrack = 0, delta = -1))
        assertEquals(1, stepActiveTrack(currentTrack = 0, delta = 1))
        assertEquals(STUDIO_TRACK_COUNT - 1, stepActiveTrack(currentTrack = STUDIO_TRACK_COUNT - 1, delta = 1))
        assertEquals(STUDIO_TRACK_COUNT - 2, stepActiveTrack(currentTrack = STUDIO_TRACK_COUNT - 1, delta = -1))

        assertEquals(0, swipeDeltaToTrackStep(dragAmountPx = 10f, thresholdPx = 40f))
        assertEquals(1, swipeDeltaToTrackStep(dragAmountPx = -40f, thresholdPx = 40f))
        assertEquals(-1, swipeDeltaToTrackStep(dragAmountPx = 120f, thresholdPx = 40f))
        assertEquals(0, swipeDeltaToTrackStep(dragAmountPx = -50f, thresholdPx = 0f))
    }

    @Test
    fun `StudioSessionStore undo and redo update canUndo canRedo and mixer state`() {
        StudioSessionStore.replaceDocument(StudioSessionDocument(), clearHistory = true)
        assertFalse(StudioSessionStore.canUndo.value)
        assertFalse(StudioSessionStore.canRedo.value)

        val beforeMute = StudioSessionStore.document.value.mixer.tracks[0].mute
        assertTrue(
            StudioSessionStore.commitEdit(
                kind = StudioEditKind.MIXER,
                label = "Mute T1",
            ) { doc ->
                val updatedTracks =
                    doc.mixer.tracks.mapIndexed { index, track ->
                        if (index == 0) track.copy(mute = !beforeMute) else track
                    }
                doc.copy(mixer = doc.mixer.copy(tracks = updatedTracks))
            },
        )
        assertTrue(StudioSessionStore.canUndo.value)
        assertFalse(StudioSessionStore.canRedo.value)
        assertEquals(!beforeMute, StudioSessionStore.document.value.mixer.tracks[0].mute)

        assertNotNull(StudioSessionStore.undo())
        assertFalse(StudioSessionStore.canUndo.value)
        assertTrue(StudioSessionStore.canRedo.value)
        assertEquals(beforeMute, StudioSessionStore.document.value.mixer.tracks[0].mute)

        assertNotNull(StudioSessionStore.redo())
        assertTrue(StudioSessionStore.canUndo.value)
        assertFalse(StudioSessionStore.canRedo.value)
        assertEquals(!beforeMute, StudioSessionStore.document.value.mixer.tracks[0].mute)

        StudioSessionStore.replaceDocument(StudioSessionDocument(), clearHistory = true)
    }

    @Test
    fun `ActiveTrackStore selectTrack updates StudioSessionStore activeTrack`() {
        StudioSessionStore.replaceDocument(StudioSessionDocument(), clearHistory = true)
        ActiveTrackStore.selectTrack(5, focusTrack = true)
        assertEquals(5, ActiveTrackStore.activeTrack.value)
        assertEquals(5, StudioSessionStore.activeTrack.value)
        assertEquals(5, StudioSessionStore.document.value.activeTrack)
        assertTrue(StudioSessionStore.document.value.preferTrackTarget)
        StudioSessionStore.replaceDocument(StudioSessionDocument(), clearHistory = true)
    }
}
