package com.jujidaw.engine

import com.jujidaw.model.Arrangement
import com.jujidaw.model.AutomationCurve
import com.jujidaw.model.AutomationPoint
import com.jujidaw.project.NoOpStudioEngineSync
import com.jujidaw.project.StudioSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationRecorderTest {
    @Test
    fun `thinSegmentPoints reduces dense stream while preserving endpoints and significant deltas`() {
        val raw =
            (0..99).map { i ->
                AutomationPoint(
                    paramId = "track.0.mixer.fader",
                    tick = i * 2L,
                    value = i / 99f,
                )
            }
        val thinned = AutomationLaneMath.thinSegmentPoints(raw, minTickSpacing = 24L, minValueDelta = 0.05f)
        assertTrue("Expected thinned size < 30, got ${thinned.size}", thinned.size < 30)
        assertEquals(raw.first(), thinned.first())
        assertEquals(raw.last().tick, thinned.last().tick)
        assertEquals(raw.last().value, thinned.last().value, 1e-4f)
    }

    @Test
    fun `punch overwrite replaces points inside touched span without clobbering outside points`() {
        val store = StudioSessionStore
        val initial =
            listOf(
                AutomationPoint("track.0.mixer.pan", 0L, 0.2f),
                AutomationPoint("track.0.mixer.pan", 240L, 0.3f),
                AutomationPoint("track.0.mixer.pan", 480L, 0.4f),
                AutomationPoint("track.0.mixer.pan", 960L, 0.5f),
                AutomationPoint("track.0.mixer.pan", 1440L, 0.6f),
                AutomationPoint("track.1.mixer.fader", 500L, 0.9f),
            )
        store.replaceDocument(
            store.document.value.copy(
                timeline = store.document.value.timeline.copy(
                    arrangement = Arrangement(automation = initial),
                ),
            ),
        )

        var currentTick = 300L
        val recorder =
            AutomationRecorder(
                sessionStore = store,
                tickProvider = { currentTick },
                isPlayingProvider = { true },
                isRecordingProvider = { true },
                writeTouchSink = { _, _, _ -> },
                clearTouchesSink = {},
                idleCommitMs = 0L,
            )

        recorder.beginGesture("track.0.mixer.pan", 0.7f)
        currentTick = 650L
        recorder.recordSample("track.0.mixer.pan", 0.8f)
        currentTick = 1000L
        recorder.recordSample("track.0.mixer.pan", 0.9f)
        recorder.endGesture("track.0.mixer.pan")

        val result = store.document.value.timeline.arrangement.automation
        val panPoints = result.filter { it.paramId == "track.0.mixer.pan" }
        assertTrue(panPoints.any { it.tick == 0L && it.value == 0.2f })
        assertTrue(panPoints.any { it.tick == 240L && it.value == 0.3f })
        assertTrue(panPoints.any { it.tick == 1440L && it.value == 0.6f })
        assertFalse(panPoints.any { it.tick == 480L })
        assertFalse(panPoints.any { it.tick == 960L })
        assertTrue(result.any { it.paramId == "track.1.mixer.fader" && it.tick == 500L && it.value == 0.9f })
    }

    @Test
    fun `loop wrap splits cleanly at loopEnd with STEP curve and preserves untouched middle`() {
        val store = StudioSessionStore
        val initial =
            listOf(
                AutomationPoint("track.0.mixer.fader", 800L, 0.25f),
            )
        store.replaceDocument(
            store.document.value.copy(
                timeline = store.document.value.timeline.copy(
                    arrangement = Arrangement(automation = initial, loopEnabled = true, loopStartTick = 0L, loopEndTick = 1920L),
                ),
            ),
        )

        var currentTick = 1600L
        val recorder =
            AutomationRecorder(
                sessionStore = store,
                tickProvider = { currentTick },
                isPlayingProvider = { true },
                isRecordingProvider = { true },
                loopRangeProvider = { Triple(true, 0L, 1920L) },
                writeTouchSink = { _, _, _ -> },
                clearTouchesSink = {},
                idleCommitMs = 0L,
            )

        recorder.beginGesture("track.0.mixer.fader", 0.5f)
        currentTick = 1850L
        recorder.recordSample("track.0.mixer.fader", 0.7f)
        // Transport wraps past 1920 -> 100
        currentTick = 100L
        recorder.recordSample("track.0.mixer.fader", 0.75f)
        currentTick = 400L
        recorder.recordSample("track.0.mixer.fader", 0.85f)
        recorder.endGesture("track.0.mixer.fader")

        val points = store.document.value.timeline.arrangement.automation
        val wrapPoint = points.firstOrNull { it.tick == 1920L }
        assertTrue("Expected STEP boundary point at loopEndTick=1920", wrapPoint != null && wrapPoint.curve == AutomationCurve.STEP)
        assertTrue("Untouched middle point at 800 should remain", points.any { it.tick == 800L && it.value == 0.25f })
    }

    @Test
    fun `gesture commits single StudioSessionStore undo transaction and suppresses write touch`() {
        val store = StudioSessionStore
        store.replaceDocument(
            store.document.value.copy(
                timeline = store.document.value.timeline.copy(arrangement = Arrangement()),
            ),
        )
        val touchLog = mutableListOf<Triple<Int, Int, Boolean>>()
        var tick = 0L
        val recorder =
            AutomationRecorder(
                sessionStore = store,
                tickProvider = { tick },
                isPlayingProvider = { true },
                isRecordingProvider = { true },
                writeTouchSink = { t, p, active -> touchLog += Triple(t, p, active) },
                clearTouchesSink = {},
                idleCommitMs = 0L,
            )

        recorder.beginGesture("track.0.felucca.p.2", 0.1f)
        tick = 100L
        recorder.recordSample("track.0.felucca.p.2", 0.5f)
        tick = 200L
        recorder.recordSample("track.0.felucca.p.2", 0.9f)
        assertEquals(0, store.document.value.timeline.arrangement.automation.size)
        recorder.endGesture("track.0.felucca.p.2")

        assertEquals(3, store.document.value.timeline.arrangement.automation.size)
        assertTrue(store.canUndo.value)
        assertEquals(listOf(Triple(0, 102, true), Triple(0, 102, false)), touchLog)

        store.undo()
        assertEquals(0, store.document.value.timeline.arrangement.automation.size)
        store.redo()
        assertEquals(3, store.document.value.timeline.arrangement.automation.size)
    }

    @Test
    fun `ignores non-finite values and balances touch sink across flushAll`() {
        val store = StudioSessionStore
        store.replaceDocument(
            store.document.value.copy(
                timeline = store.document.value.timeline.copy(arrangement = Arrangement()),
            ),
        )
        val touchLog = mutableListOf<Triple<Int, Int, Boolean>>()
        val recorder =
            AutomationRecorder(
                sessionStore = store,
                tickProvider = { 0L },
                isPlayingProvider = { true },
                isRecordingProvider = { true },
                writeTouchSink = { t, p, active -> touchLog += Triple(t, p, active) },
                clearTouchesSink = { touchLog += Triple(-1, -1, false) },
                idleCommitMs = 0L,
            )

        recorder.beginGesture("track.0.felucca.p.2", Float.NaN)
        recorder.recordSample("track.0.felucca.p.2", Float.POSITIVE_INFINITY)
        assertTrue(recorder.activeWritingParams.value.isEmpty())
        assertEquals(0, store.document.value.timeline.arrangement.automation.size)
        assertTrue(touchLog.isEmpty())

        recorder.beginGesture("track.0.felucca.p.2", 0.4f)
        recorder.flushAll()
        assertEquals(listOf(Triple(0, 102, true), Triple(-1, -1, false)), touchLog)
        assertTrue(recorder.activeWritingParams.value.isEmpty())
        assertEquals(1, store.document.value.timeline.arrangement.automation.size)
    }

    @Test
    fun `MIDI idle timer coalesces rapid samples into single undo transaction`() {
        val store = StudioSessionStore
        store.replaceDocument(
            store.document.value.copy(
                timeline = store.document.value.timeline.copy(arrangement = Arrangement()),
            ),
        )
        var tick = 0L
        val recorder =
            AutomationRecorder(
                sessionStore = store,
                tickProvider = { tick },
                isPlayingProvider = { true },
                isRecordingProvider = { true },
                writeTouchSink = { _, _, _ -> },
                clearTouchesSink = {},
                idleCommitMs = 60L,
            )

        recorder.recordSample("track.0.felucca.p.2", 0.1f, fromMidi = true)
        Thread.sleep(25L)
        tick = 120L
        recorder.recordSample("track.0.felucca.p.2", 0.5f, fromMidi = true)
        Thread.sleep(25L)
        tick = 240L
        recorder.recordSample("track.0.felucca.p.2", 0.9f, fromMidi = true)

        // Still active before idle window expires
        assertEquals(0, store.document.value.timeline.arrangement.automation.size)

        // Wait past idle window for single commit
        Thread.sleep(150L)
        assertTrue(recorder.activeWritingParams.value.isEmpty())
        assertEquals(3, store.document.value.timeline.arrangement.automation.size)
        store.undo()
        assertEquals(0, store.document.value.timeline.arrangement.automation.size)
    }
}
