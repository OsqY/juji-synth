package com.jujidaw.ui.create

import com.jujidaw.data.PresetEntity
import com.jujidaw.model.PresetCategory

/** Canonical category chips shown in [SoundCatalogueSheet] in EDM / Hip-Hop browsing order. */
val SOUND_CATALOGUE_CATEGORIES: List<String> =
    listOf(
        "All",
        PresetCategory.DRUMS,
        PresetCategory.BASS,
        PresetCategory.LEADS,
        PresetCategory.PADS,
        PresetCategory.PLUCKS,
        PresetCategory.KEYS,
        PresetCategory.FX,
        PresetCategory.USER,
    )

/**
 * Pure deterministic filter for presets across category and free-text query.
 * Preserves input ordering and handles duplicate names without collapsing entries.
 */
fun filterCataloguePresets(
    presets: List<PresetEntity>,
    category: String,
    query: String,
): List<PresetEntity> {
    val trimmedQuery = query.trim()
    val hasQuery = trimmedQuery.isNotEmpty()
    return presets.filter { preset ->
        val matchesCategory =
            when (category) {
                "All" -> true
                PresetCategory.USER -> !preset.isFactory
                else -> preset.category.equals(category, ignoreCase = true)
            }
        if (!matchesCategory) return@filter false
        if (!hasQuery) return@filter true
        preset.name.contains(trimmedQuery, ignoreCase = true) ||
            preset.category.contains(trimmedQuery, ignoreCase = true) ||
            preset.description.contains(trimmedQuery, ignoreCase = true)
    }
}

/** Counts presets per category chip key in [SOUND_CATALOGUE_CATEGORIES]. */
fun presetCategoryCounts(presets: List<PresetEntity>): Map<String, Int> {
    val counts = LinkedHashMap<String, Int>(SOUND_CATALOGUE_CATEGORIES.size + 2)
    counts["All"] = presets.size
    var userCount = 0
    for (preset in presets) {
        if (!preset.isFactory) userCount++
        counts[preset.category] = (counts[preset.category] ?: 0) + 1
    }
    counts[PresetCategory.USER] = userCount
    return counts
}
