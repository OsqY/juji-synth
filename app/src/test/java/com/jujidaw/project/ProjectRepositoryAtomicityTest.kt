package com.jujidaw.project

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ProjectRepositoryAtomicityTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun `writeFileAtomically writes new file and overwrites cleanly without temp leftovers`() {
        val dir = tempDir.newFolder("proj")
        val target = dir.resolve("project.json")

        ProjectRepository.writeFileAtomically(target) { it.writeText("""{"v":1}""") }
        assertEquals("""{"v":1}""", target.readText())
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })

        ProjectRepository.writeFileAtomically(target) { it.writeText("""{"v":2}""") }
        assertEquals("""{"v":2}""", target.readText())
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `writeFileAtomically preserves original file and deletes temp on write failure`() {
        val dir = tempDir.newFolder("proj-fail")
        val target = dir.resolve("project.json")
        target.writeText("""{"original":true}""")

        var threw = false
        try {
            ProjectRepository.writeFileAtomically(target) { tmp ->
                tmp.writeText("""{"corrupt":""")
                throw IOException("simulated disk full")
            }
        } catch (_: IOException) {
            threw = true
        }

        assertTrue(threw)
        assertEquals("""{"original":true}""", target.readText())
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `runWithEngineStoppedForExport always restarts engine across success, failure, IOException, and cancellation`() {
        var events = mutableListOf<String>()
        val ok =
            ProjectRepository.runWithEngineStoppedForExport(
                stop = { events += "stop" },
                start = { events += "start" },
                block = {
                    events += "work"
                    Result.success(Unit)
                },
            )
        assertTrue(ok.isSuccess)
        assertEquals(listOf("stop", "work", "start"), events)

        events = mutableListOf()
        val failed =
            ProjectRepository.runWithEngineStoppedForExport(
                stop = { events += "stop" },
                start = { events += "start" },
                block = { Result.failure(IOException("render failed")) },
            )
        assertTrue(failed.isFailure)
        assertEquals(listOf("stop", "start"), events)

        events = mutableListOf()
        var caughtIo = false
        try {
            ProjectRepository.runWithEngineStoppedForExport(
                stop = { events += "stop" },
                start = { events += "start" },
                block = { throw IOException("boom") },
            )
        } catch (_: IOException) {
            caughtIo = true
        }
        assertTrue(caughtIo)
        assertEquals(listOf("stop", "start"), events)

        events = mutableListOf()
        var caughtCancel = false
        try {
            ProjectRepository.runWithEngineStoppedForExport(
                stop = { events += "stop" },
                start = { events += "start" },
                block = { throw CancellationException("cancelled") },
            )
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue(caughtCancel)
        assertEquals(listOf("stop", "start"), events)
    }

    @Test
    fun `runStemExportLoop reports failing 1-based track and stops early`() {
        val rendered = mutableListOf<Int>()
        val progress = mutableListOf<Float>()
        val failResult =
            ProjectRepository.runStemExportLoop(
                trackCount = 16,
                renderTrack = { track ->
                    rendered += track
                    track != 2
                },
                onProgress = { progress += it },
            )
        assertFalse(failResult.isSuccess)
        assertTrue(failResult.exceptionOrNull()?.message?.contains("track 3") == true)
        assertEquals(listOf(0, 1, 2), rendered)
        assertEquals(2, progress.size)

        val okProgress = mutableListOf<Float>()
        val okResult =
            ProjectRepository.runStemExportLoop(
                trackCount = 16,
                renderTrack = { true },
                onProgress = { okProgress += it },
            )
        assertTrue(okResult.isSuccess)
        assertEquals(16, okProgress.size)
        assertEquals(1f, okProgress.last(), 1e-5f)
    }
}
