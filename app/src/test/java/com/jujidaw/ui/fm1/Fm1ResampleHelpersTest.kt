package com.jujidaw.ui.fm1

import com.jujidaw.model.AudioClip
import com.jujidaw.project.NoOpStudioEngineSync
import com.jujidaw.project.PadParamValues
import com.jujidaw.project.PadSettings
import com.jujidaw.project.StudioEditKind
import com.jujidaw.project.StudioSessionController
import com.jujidaw.project.StudioSessionDocument
import com.jujidaw.project.TrackSoundSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fm1ResampleHelpersTest {
    @Test
    fun `resolveNextEmptyPadIndex finds first empty slot across banks and falls back with overwrite`() {
        val emptyPads = List(32) { PadSettings() }
        assertEquals(PadTargetResolution(0, false), resolveNextEmptyPadIndex(emptyPads, selectedPad = 5))

        val partialBankA =
            List(32) { idx ->
                if (idx < 3) PadSettings(samplePath = "/tmp/s$idx.wav") else PadSettings()
            }
        assertEquals(PadTargetResolution(3, false), resolveNextEmptyPadIndex(partialBankA, selectedPad = 0))

        val bankAFull =
            List(32) { idx ->
                if (idx < 16) PadSettings(params = PadParamValues(synthMode = true)) else PadSettings()
            }
        assertEquals(PadTargetResolution(16, false), resolveNextEmptyPadIndex(bankAFull, selectedPad = 2))

        val allFull = List(32) { idx -> PadSettings(samplePath = "/tmp/s$idx.wav") }
        assertEquals(PadTargetResolution(11, true), resolveNextEmptyPadIndex(allFull, selectedPad = 11))
    }

    @Test
    fun `computeTrimmedFrameRange enforces non-zero window and WavTrimWriter slices stereo WAV cleanly`() {
        val collapsed = computeTrimmedFrameRange(totalFrames = 4800, startFraction = 0.9f, endFraction = 0.2f, minFrames = 256)
        assertTrue(collapsed.endFrame > collapsed.startFrame)
        assertEquals(256, collapsed.frameCount)

        val dir = createTempDirectory("wav_trim_test").toFile()
        try {
            val src = File(dir, "src.wav")
            val dst = File(dir, "dst.wav")
            val totalFrames = 1000
            val sampleRate = 48000
            val dataSize = totalFrames * 4
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(2)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 4)
            header.putShort(4)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)

            val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (f in 0 until totalFrames) {
                pcm.putShort((f % 1000).toShort())
                pcm.putShort((-f % 1000).toShort())
            }
            src.outputStream().use {
                it.write(header.array())
                it.write(pcm.array())
            }

            assertTrue(WavTrimWriter.trimStereoWav(src, dst, startFrame = 100, endFrame = 350))
            val meta = WavTrimWriter.readMetadata(dst)
            assertNotNull(meta)
            assertEquals(48000, meta!!.sampleRate)
            assertEquals(2, meta.channels)
            assertEquals(250, meta.totalFrames)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `computeFm1ResampleDurationTicks scales across BPMs and formatResampleDuration formats bars`() {
        assertEquals(1920L, computeFm1ResampleDurationTicks(frames = 96000, bpm = 120f, sampleRate = 48000))
        assertEquals(1440L, computeFm1ResampleDurationTicks(frames = 96000, bpm = 90f, sampleRate = 48000))
        assertEquals("2.00s · 1.0 bars", formatResampleDuration(frames = 96000, sampleRate = 48000, bpm = 120f, beatsPerBar = 4))
    }

    @Test
    fun `resolveResampleTimelineTrack avoids FM-1 bound active track and falls back cleanly`() {
        val sources =
            mapOf(
                0 to TrackSoundSource.FirmwareModule("coral", 0),
                1 to TrackSoundSource.Felucca,
                2 to TrackSoundSource.Subtractive,
            )
        assertEquals(2, resolveResampleTimelineTrack(activeTrack = 0, trackSources = sources))
        assertEquals(2, resolveResampleTimelineTrack(activeTrack = 2, trackSources = sources))

        val allModules = (0 until 16).associateWith { TrackSoundSource.FirmwareModule("coral", 0) }
        assertEquals(4, resolveResampleTimelineTrack(activeTrack = 4, trackSources = allModules))
    }

    @Test
    fun `StudioSessionController undo and redo round-trip pad assignment and timeline AudioClip`() {
        val controller = StudioSessionController(StudioSessionDocument(), engineSync = NoOpStudioEngineSync)

        assertTrue(
            commitResampleToPad(
                controller = controller,
                padIndex = 3,
                wavAbsolutePath = "/tmp/coral_resample_01.wav",
                clipName = "coral_resample_01",
            ),
        )
        assertEquals("/tmp/coral_resample_01.wav", controller.snapshot().pads[3].samplePath)
        assertEquals("coral_resample_01", controller.snapshot().pads[3].name)
        assertFalse(controller.snapshot().pads[3].params.synthMode)

        assertNotNull(controller.undo())
        assertEquals("", controller.snapshot().pads[3].samplePath)

        assertNotNull(controller.redo())
        assertEquals("/tmp/coral_resample_01.wav", controller.snapshot().pads[3].samplePath)

        val clip =
            AudioClip(
                id = "clip_resample_1",
                trackIndex = 2,
                startTick = 480L,
                durationTicks = 1920L,
                audioFilePath = "samples/coral_resample_01.wav",
            )
        assertTrue(
            controller.commitEdit(StudioEditKind.TIMELINE, "Drop resample on Timeline") { doc ->
                val nextArr = doc.timeline.arrangement.copy(clips = doc.timeline.arrangement.clips + clip)
                doc.copy(timeline = doc.timeline.copy(arrangement = nextArr))
            },
        )
        assertEquals(1, controller.snapshot().timeline.arrangement.clips.size)

        assertNotNull(controller.undo())
        assertEquals(0, controller.snapshot().timeline.arrangement.clips.size)

        assertNotNull(controller.redo())
        assertEquals(1, controller.snapshot().timeline.arrangement.clips.size)
    }

    @Test
    fun `WavTrimWriter rejects unsupported bit depth and writes trimmed WAV atomically`() {
        val dir = kotlin.io.path.createTempDirectory("wavtrim-test").toFile()
        try {
            // 12-bit PCM WAV header must be rejected
            val bad12Bit = java.io.File(dir, "bad12.wav")
            val badHdr = java.nio.ByteBuffer.allocate(48).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            badHdr.put("RIFF".toByteArray(Charsets.US_ASCII))
            badHdr.putInt(40)
            badHdr.put("WAVE".toByteArray(Charsets.US_ASCII))
            badHdr.put("fmt ".toByteArray(Charsets.US_ASCII))
            badHdr.putInt(16)
            badHdr.putShort(1) // PCM
            badHdr.putShort(2) // stereo
            badHdr.putInt(44100)
            badHdr.putInt(44100 * 4)
            badHdr.putShort(4)
            badHdr.putShort(12) // unsupported non-byte-aligned bit depth
            badHdr.put("data".toByteArray(Charsets.US_ASCII))
            badHdr.putInt(4)
            badHdr.putInt(0)
            bad12Bit.writeBytes(badHdr.array())
            assertEquals(null, WavTrimWriter.readMetadata(bad12Bit))

            // Valid 16-bit stereo WAV with 4 frames
            val src = java.io.File(dir, "src.wav")
            val pcm = ByteArray(16) // 4 frames * 2 ch * 2 bytes
            val hdr = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
            hdr.putInt(36 + pcm.size)
            hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
            hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
            hdr.putInt(16)
            hdr.putShort(1)
            hdr.putShort(2)
            hdr.putInt(48000)
            hdr.putInt(48000 * 4)
            hdr.putShort(4)
            hdr.putShort(16)
            hdr.put("data".toByteArray(Charsets.US_ASCII))
            hdr.putInt(pcm.size)
            hdr.put(pcm)
            src.writeBytes(hdr.array())

            val dst = java.io.File(dir, "trimmed.wav")
            assertTrue(WavTrimWriter.trimStereoWav(src, dst, startFrame = 1, endFrame = 3))
            assertEquals(44L + 8L, dst.length())
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })

            // Invalid source must leave existing dst untouched
            val existingContent = byteArrayOf(1, 2, 3, 4)
            val sentinelDst = java.io.File(dir, "keep.wav")
            sentinelDst.writeBytes(existingContent)
            assertEquals(false, WavTrimWriter.trimStereoWav(bad12Bit, sentinelDst, 0, 1))
            assertEquals(existingContent.toList(), sentinelDst.readBytes().toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
