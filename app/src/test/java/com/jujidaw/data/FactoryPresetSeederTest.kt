package com.jujidaw.data

import com.jujidaw.model.SynthState
import com.jujidaw.ui.fallbackPresets
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FactoryPresetSeederTest {
    @Test
    fun `factory catalog covers a complete song palette`() {
        val names = factoryPresets.map { it.name }
        val categories = factoryPresets.map { it.category }.toSet()
        val drumNames = factoryPresets.filter { it.category == "Drums" }.map { it.name }.toSet()

        assertTrue(factoryPresets.size >= 50)
        assertTrue(factoryPresets.all { it.isFactory })
        assertSame(factoryPresets, fallbackPresets)
        assertEquals(names.size, names.toSet().size)
        assertTrue(categories.containsAll(setOf("Leads", "Pads", "Bass", "Drums", "Keys", "Plucks", "FX")))
        assertTrue(
            drumNames.containsAll(
                setOf(
                    "808 Kick", "Punch Kick", "Soft Kick", "Tight Snare", "Noise Snare",
                    "Hand Clap", "Closed Hi-Hat", "Open Hi-Hat", "Shaker", "Rimshot",
                    "Low Tom", "Crash Cymbal"
                )
            )
        )
        factoryPresets.forEach { Json.decodeFromString(SynthState.serializer(), it.parametersJson) }
    }

    @Test
    fun `seeding selects only missing factory names`() {
        assertEquals(factoryPresets.size, missingFactoryPresets(emptySet()).size)

        val existing = setOf("Bright Lead", "808 Kick", "My User Sound")
        val missing = missingFactoryPresets(existing)
        assertTrue(missing.none { it.name in existing })
        assertEquals(factoryPresets.size - 2, missing.size)

        val allExisting = factoryPresets.map { it.name }.toSet() + "My User Sound"
        assertTrue(missingFactoryPresets(allExisting).isEmpty())
    }
}
