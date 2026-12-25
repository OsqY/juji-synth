package com.jujidaw.ui.fm1

import com.jujidaw.audio.amb.AMB_FM1_CONFIG
import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1InputMode
import com.jujidaw.audio.fm1.JIANT_FM1_CONFIG
import com.jujidaw.audio.fmini.FMINI_FM1_CONFIG
import com.jujidaw.audio.loom.LOOM_FM1_CONFIG
import com.jujidaw.audio.zp12.ZP12_FM1_CONFIG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Fm1PadGridAndPickerTest {
    @Test
    fun `white-key MPC grid orders pads bottom-left to top-right across all 16 white keys`() {
        val rows = buildFm1MpcPadRows(useWhiteKeys = true, bankIndex = 0)
        assertEquals(4, rows.size)
        rows.forEach { assertEquals(4, it.size) }

        // Bottom row (row 3): Pads 1..4 = A1..A4
        assertEquals(listOf("A1", "A2", "A3", "A4"), rows[3].map { it.label })
        assertEquals(listOf(0, 2, 4, 6), rows[3].map { it.keyIndex })
        // Top row (row 0): Pads 13..16 = B5..B8
        assertEquals(listOf("B5", "B6", "B7", "B8"), rows[0].map { it.label })
        assertEquals(listOf(21, 23, 24, 26), rows[0].map { it.keyIndex })

        val allKeys = rows.flatten().map { it.keyIndex }.toSet()
        assertEquals(16, allKeys.size)
    }

    @Test
    fun `chromatic MPC grid covers all 27 keys cleanly across banks A and B`() {
        val bankA = buildFm1MpcPadRows(useWhiteKeys = false, bankIndex = 0)
        val bankB = buildFm1MpcPadRows(useWhiteKeys = false, bankIndex = 1)
        val keysA = bankA.flatten().map { it.keyIndex }.toSet()
        val keysB = bankB.flatten().map { it.keyIndex }.toSet()

        assertEquals((0..15).toSet(), keysA)
        assertEquals((11..26).toSet(), keysB)
        assertEquals((0..26).toSet(), keysA union keysB)
    }

    @Test
    fun `black-key loop strip covers all 11 black keys`() {
        val loops = buildFm1BlackKeyLoops()
        assertEquals(11, loops.size)
        assertEquals(listOf(1, 3, 5, 8, 10, 13, 15, 17, 20, 22, 25), loops.map { it.keyIndex })
        assertEquals("L1", loops.first().label)
        assertEquals("L11", loops.last().label)
    }

    @Test
    fun `ZP12 defaults to white-key MPC pads and LOOM-8 is registered as 8-ch groovebox`() {
        assertEquals(Fm1InputMode.PADS, ZP12_FM1_CONFIG.defaultInputMode)
        assertTrue(ZP12_FM1_CONFIG.padGridUsesWhiteKeys)
        assertEquals(Fm1Category.DRUMS, ZP12_FM1_CONFIG.category)

        assertEquals("loom", LOOM_FM1_CONFIG.moduleId)
        assertEquals(8, LOOM_FM1_CONFIG.channelCount)
        assertEquals(Fm1Category.GROOVE, LOOM_FM1_CONFIG.category)
    }

    @Test
    fun `filterFm1Modules filters accurately by category and active state`() {
        val list =
            listOf(
                "j" to JIANT_FM1_CONFIG,
                "z" to ZP12_FM1_CONFIG,
                "f" to FMINI_FM1_CONFIG,
                "a" to AMB_FM1_CONFIG,
                "l" to LOOM_FM1_CONFIG,
            )
        val bound = setOf("zp12")
        val playing = mapOf("amb" to true)

        assertEquals(5, filterFm1Modules(list, Fm1PickerFilter.ALL, bound, playing).size)
        assertEquals(
            setOf("zp12", "amb"),
            filterFm1Modules(list, Fm1PickerFilter.ACTIVE, bound, playing).map { it.second.moduleId }.toSet(),
        )
        assertEquals(
            setOf("jiant", "loom"),
            filterFm1Modules(list, Fm1PickerFilter.GROOVE, bound, playing).map { it.second.moduleId }.toSet(),
        )
        assertEquals(
            setOf("zp12"),
            filterFm1Modules(list, Fm1PickerFilter.DRUMS, bound, playing).map { it.second.moduleId }.toSet(),
        )
        assertEquals(
            setOf("fmini"),
            filterFm1Modules(list, Fm1PickerFilter.SYNTH, bound, playing).map { it.second.moduleId }.toSet(),
        )
        assertEquals(
            setOf("amb"),
            filterFm1Modules(list, Fm1PickerFilter.AMBIENT, bound, playing).map { it.second.moduleId }.toSet(),
        )
    }

    @Test
    fun `filterFm1Modules ACTIVE returns empty when nothing is bound or playing`() {
        val list = listOf("j" to JIANT_FM1_CONFIG, "z" to ZP12_FM1_CONFIG)
        assertTrue(filterFm1Modules(list, Fm1PickerFilter.ACTIVE, emptySet(), emptyMap()).isEmpty())
    }

    @Test
    fun `chromatic MPC grid note labels span F3 to G5 boundaries`() {
        val bankA = buildFm1MpcPadRows(useWhiteKeys = false, bankIndex = 0)
        val bankB = buildFm1MpcPadRows(useWhiteKeys = false, bankIndex = 1)
        assertEquals("F3", bankA[3][0].sublabel)
        assertEquals("G#4", bankA[0][3].sublabel)
        assertEquals("E4", bankB[3][0].sublabel)
        assertEquals("G5", bankB[0][3].sublabel)
    }
}
