package com.jujidaw.ui.create

import com.jujidaw.data.PresetEntity
import com.jujidaw.data.factoryPresets
import com.jujidaw.model.PresetCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundCatalogueFilterTest {
    private val mixedPresets =
        listOf(
            PresetEntity(id = 1L, name = "808 Kick", category = PresetCategory.DRUMS, description = "Subby kick", isFactory = true, parametersJson = "{}"),
            PresetEntity(id = 2L, name = "808 Sub", category = PresetCategory.BASS, description = "Heavy 808 slide", isFactory = true, parametersJson = "{}"),
            PresetEntity(id = 3L, name = "Warm Keys", category = PresetCategory.KEYS, description = "Electric piano", isFactory = true, parametersJson = "{}"),
            PresetEntity(id = 4L, name = "Glass Pluck", category = PresetCategory.PLUCKS, description = "Bright pluck", isFactory = true, parametersJson = "{}"),
            PresetEntity(id = 5L, name = "My Lead", category = PresetCategory.LEADS, description = "Custom trance lead", isFactory = false, parametersJson = "{}"),
            PresetEntity(id = 6L, name = "My Lead", category = PresetCategory.USER, description = "Duplicate name user patch", isFactory = false, parametersJson = "{}"),
        )

    @Test
    fun canonicalCategoriesCoverAllFactoryPresets() {
        val factoryCategories = factoryPresets.map { it.category }.toSet()
        assertTrue(PresetCategory.factoryCategories.containsAll(factoryCategories))
        assertTrue(SOUND_CATALOGUE_CATEGORIES.containsAll(factoryCategories))
        assertEquals("All", SOUND_CATALOGUE_CATEGORIES.first())
        assertEquals("User", SOUND_CATALOGUE_CATEGORIES.last())
    }

    @Test
    fun filtersByCategoryAndUserOwnership() {
        assertEquals(6, filterCataloguePresets(mixedPresets, category = "All", query = "").size)
        assertEquals(listOf(1L), filterCataloguePresets(mixedPresets, category = PresetCategory.DRUMS, query = "").map { it.id })
        assertEquals(listOf(5L, 6L), filterCataloguePresets(mixedPresets, category = PresetCategory.USER, query = "").map { it.id })
    }

    @Test
    fun searchMatchesNameCategoryAndDescriptionCaseInsensitivelyAndPreservesDuplicates() {
        val matching808 = filterCataloguePresets(mixedPresets, category = "All", query = " 808 ")
        assertEquals(listOf(1L, 2L), matching808.map { it.id })

        val matchingPluck = filterCataloguePresets(mixedPresets, category = "All", query = "PLUCK")
        assertEquals(listOf(4L), matchingPluck.map { it.id })

        val matchingDuplicate = filterCataloguePresets(mixedPresets, category = "All", query = "my lead")
        assertEquals(listOf(5L, 6L), matchingDuplicate.map { it.id })
    }

    @Test
    fun categoryCountsIncludeAllUserAndEachPresentCategory() {
        val counts = presetCategoryCounts(mixedPresets)
        assertEquals(6, counts["All"])
        assertEquals(2, counts[PresetCategory.USER])
        assertEquals(1, counts[PresetCategory.DRUMS])
        assertEquals(1, counts[PresetCategory.KEYS])
        assertEquals(1, counts[PresetCategory.PLUCKS])
    }
}
