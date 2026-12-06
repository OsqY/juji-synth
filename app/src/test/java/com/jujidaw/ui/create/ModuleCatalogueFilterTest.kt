package com.jujidaw.ui.create

import com.jujidaw.model.PresetCategory
import com.jujidaw.project.ModulePageDescriptor
import com.jujidaw.project.ModuleParamDescriptor
import com.jujidaw.project.ModulePresetEntry
import com.jujidaw.project.SoundModuleDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleCatalogueFilterTest {
    private val descriptors =
        listOf(
            SoundModuleDescriptor(
                moduleId = "jiant",
                displayName = "JIANT FM",
                shortName = "JIANT",
                channelCount = 6,
                pages = listOf(ModulePageDescriptor("main", "Tone")),
                parameters = listOf(ModuleParamDescriptor(cc = 16, label = "E1")),
                presets =
                    listOf(
                        ModulePresetEntry(program = 0, name = "FM Sub Zero", category = "Bass"),
                        ModulePresetEntry(program = 1, name = "DX Glass Piano", category = "EP / Keys"),
                        ModulePresetEntry(program = 2, name = "Industrial Kick", category = "Percussion"),
                        ModulePresetEntry(program = 3, name = "Brass Ensemble", category = "Custom"),
                    ),
            ),
            SoundModuleDescriptor(
                moduleId = "acid",
                displayName = "TB Box",
                shortName = "TB",
                channelCount = 1,
                presets =
                    listOf(
                        ModulePresetEntry(program = 0, name = "Squish 303", category = "Bass", bank = 0),
                        ModulePresetEntry(program = 0, name = "Acid Bank 2", category = "Leads", bank = 1),
                    ),
            ),
        )

    @Test
    fun buildModuleCataloguePreservesAllEntriesAndNormalizesCategories() {
        val items = buildModuleCatalogue(descriptors)
        assertEquals(6, items.size)
        assertEquals(PresetCategory.BASS, items[0].category)
        assertEquals(PresetCategory.KEYS, items[1].category)
        assertEquals(PresetCategory.DRUMS, items[2].category)
        assertEquals(PresetCategory.LEADS, items[3].category)
        assertEquals("acid", items[4].moduleId)
        assertEquals("TB Box", items[4].moduleName)
        assertEquals(0, items[4].bank)
        assertEquals(1, items[5].bank)
    }

    @Test
    fun filterModuleCatalogueFiltersByCategoryUserAndQuery() {
        val items = buildModuleCatalogue(descriptors)

        val bassItems = filterModuleCatalogue(items, PresetCategory.BASS, "")
        assertEquals(listOf("FM Sub Zero", "Squish 303"), bassItems.map { it.name })

        val userItems = filterModuleCatalogue(items, PresetCategory.USER, "")
        assertTrue(userItems.isEmpty())

        val queryByModule = filterModuleCatalogue(items, "All", "jiant")
        assertEquals(4, queryByModule.size)

        val querySpecific = filterModuleCatalogue(items, PresetCategory.KEYS, "glass")
        assertEquals(listOf(1), querySpecific.map { it.program })
    }
}
