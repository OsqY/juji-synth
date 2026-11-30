package com.jujidaw.audio.felucca

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.audio.SynthEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeluccaNativeSmokeTest {
    @Test
    fun descriptorsAndAllSixEnginesAuditionOverJni() {
        val descriptors = FeluccaController.loadDescriptors()
        assertEquals(6, descriptors.size)
        descriptors.forEach { desc ->
            assertEquals(FeluccaParam.entries.size, desc.params.size)
            assertTrue("Expected presets for ${desc.name}", desc.presets.isNotEmpty())
        }

        val wasRunning = SynthEngine.nativeIsRunning()
        if (!wasRunning) {
            assertTrue("SynthEngine failed to start: ${SynthEngine.nativeGetLastError()}", SynthEngine.nativeStart())
        }
        try {
            val track = 2
            SynthEngine.nativeSetChannelMute(track, false)
            val controller = FeluccaController.acquire(trackIndex = track)
            assertNotNull("Failed to acquire Felucca part on track $track", controller)
            controller!!.use { part ->
                val baselineDrops = FeluccaController.getDroppedEventCount()
                for (engine in FeluccaEngine.entries) {
                    assertTrue(part.selectEngine(engine))
                    assertTrue(part.loadPreset(0))
                    assertTrue(part.setParam(FeluccaParam.ATK, 0f))
                    assertTrue(part.setParam(FeluccaParam.SUS, 1f))
                    assertTrue(part.setParam(FeluccaParam.REL, 0f))
                    assertTrue(part.noteOn(60, 127))

                    var peak = 0f
                    repeat(25) {
                        Thread.sleep(20)
                        val level = SynthEngine.nativeGetChannelLevel(track)
                        if (level > peak) peak = level
                    }
                    assertTrue("Expected audible level for ${engine.displayName}, got $peak", peak > 0.001f)

                    assertTrue(part.noteOff(60))
                    var decayed = false
                    repeat(25) {
                        Thread.sleep(20)
                        if (SynthEngine.nativeGetChannelLevel(track) < peak * 0.5f) {
                            decayed = true
                            return@repeat
                        }
                    }
                    assertTrue("Expected level decay after noteOff for ${engine.displayName}", decayed)
                }
                assertEquals(baselineDrops, FeluccaController.getDroppedEventCount())
            }
            assertEquals(0, FeluccaController.getActivePartCount())
        } finally {
            if (!wasRunning) {
                SynthEngine.nativeStop()
            }
        }
    }
}
