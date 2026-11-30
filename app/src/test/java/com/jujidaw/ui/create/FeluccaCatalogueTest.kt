package com.jujidaw.ui.create

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaEngineDescriptor
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaPresetDescriptor
import com.jujidaw.model.PresetCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeluccaCatalogueTest {
    private val sampleDescriptors = listOf(
        FeluccaEngineDescriptor(
            engine = FeluccaEngine.ANALOG,
            name = "ANALOG",
            pageTitles = listOf("OSC", "FLT"),
            homeKnobs = listOf(FeluccaParam.E4, FeluccaParam.E5, FeluccaParam.ATK, FeluccaParam.REL),
            params = emptyList(),
            presets = listOf(
                FeluccaPresetDescriptor(0, "SAW LEAD", listOf(0, 0, 10, 35)),
                FeluccaPresetDescriptor(1, "SOFT PAD", listOf(0, 20, 15, 50)),
                FeluccaPresetDescriptor(2, "SQR BASS", listOf(10, 0, 0, 0)),
                FeluccaPresetDescriptor(3, "STEP LEAD", listOf(0, 0, 0, 0)),
                FeluccaPresetDescriptor(4, "PWM STR", listOf(0, 20, 10, 40)),
                FeluccaPresetDescriptor(5, "CHIP CHOIR", listOf(0, 15, 10, 40)),
            ),
        ),
        FeluccaEngineDescriptor(
            engine = FeluccaEngine.WHEEL,
            name = "WHEEL",
            pageTitles = listOf("BARS", "TONE"),
            homeKnobs = listOf(FeluccaParam.E0, FeluccaParam.E4, FeluccaParam.E6, FeluccaParam.E7),
            params = emptyList(),
            presets = listOf(
                FeluccaPresetDescriptor(0, "FULL ORGAN", listOf(0, 0, 10, 35)),
            ),
        ),
        FeluccaEngineDescriptor(
            engine = FeluccaEngine.NOISE,
            name = "NOISE",
            pageTitles = listOf("SRC", "MOVE"),
            homeKnobs = listOf(FeluccaParam.E2, FeluccaParam.E3, FeluccaParam.E1, FeluccaParam.REL),
            params = emptyList(),
            presets = listOf(
                FeluccaPresetDescriptor(0, "WIND", listOf(0, 0, 15, 60)),
            ),
        ),
    )

    @Test
    fun buildsCategoryTaggedEntriesAndFiltersByCategoryAndQuery() {
        val entries = buildFeluccaCatalogue(sampleDescriptors)
        assertEquals(8, entries.size)
        assertTrue(entries.all { it.source == FELUCCA_SOURCE_TAG })

        assertEquals(PresetCategory.LEADS, entries[0].category)
        assertEquals(PresetCategory.PADS, entries[1].category)
        assertEquals(PresetCategory.BASS, entries[2].category)
        assertEquals(PresetCategory.LEADS, entries[3].category) // STEP LEAD must not match EP -> KEYS
        assertEquals(PresetCategory.PADS, entries[4].category)  // PWM STR -> PADS
        assertEquals(PresetCategory.PADS, entries[5].category)  // CHIP CHOIR -> PADS
        assertEquals(PresetCategory.KEYS, entries[6].category)
        assertEquals(PresetCategory.FX, entries[7].category)

        assertEquals(listOf(entries[2]), filterFeluccaCatalogue(entries, PresetCategory.BASS, ""))
        assertEquals(listOf(entries[6]), filterFeluccaCatalogue(entries, "All", "wheel"))
        assertEquals(listOf(entries[1]), filterFeluccaCatalogue(entries, "All", "soft"))
        assertTrue(filterFeluccaCatalogue(entries, PresetCategory.USER, "").isEmpty())
    }
}
