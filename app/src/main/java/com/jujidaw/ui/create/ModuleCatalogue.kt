package com.jujidaw.ui.create

import com.jujidaw.model.PresetCategory
import com.jujidaw.project.SoundModuleDescriptor

/**
 * Browsable Sound Catalogue entry representing a factory program/patch on a
 * registered [SoundModuleDescriptor] backend.
 */
data class ModuleCatalogueItem(
    val moduleId: String,
    val moduleName: String,
    val program: Int,
    val name: String,
    val category: String,
    val bank: Int = 0,
)

/** Builds catalogue entries across all [SoundModuleDescriptor] factory presets. */
fun buildModuleCatalogue(descriptors: List<SoundModuleDescriptor>): List<ModuleCatalogueItem> =
    descriptors.flatMap { descriptor ->
        descriptor.presets.map { preset ->
            ModuleCatalogueItem(
                moduleId = descriptor.moduleId,
                moduleName = descriptor.displayName,
                program = preset.program,
                name = preset.name,
                category = normalizeModuleCategory(preset.category, preset.name),
                bank = preset.bank,
            )
        }
    }

/** Filters module catalogue entries by category chip and free-text query. */
fun filterModuleCatalogue(
    items: List<ModuleCatalogueItem>,
    category: String,
    query: String,
): List<ModuleCatalogueItem> {
    val trimmed = query.trim()
    val hasQuery = trimmed.isNotEmpty()
    return items.filter { item ->
        val matchesCategory =
            when (category) {
                "All" -> true
                PresetCategory.USER -> false
                else -> item.category.equals(category, ignoreCase = true)
            }
        if (!matchesCategory) return@filter false
        if (!hasQuery) return@filter true
        item.name.contains(trimmed, ignoreCase = true) ||
            item.moduleName.contains(trimmed, ignoreCase = true) ||
            item.category.contains(trimmed, ignoreCase = true)
    }
}

private fun normalizeModuleCategory(
    declaredCategory: String,
    presetName: String,
): String {
    val exact =
        SOUND_CATALOGUE_CATEGORIES.firstOrNull {
            it != "All" &&
                it != PresetCategory.USER &&
                it.equals(declaredCategory.trim(), ignoreCase = true)
        }
    if (exact != null) return exact

    val upper = "${declaredCategory.uppercase()} ${presetName.uppercase()}"
    return when {
        "DRUM" in upper || "KICK" in upper || "SNARE" in upper || "PERC" in upper -> PresetCategory.DRUMS
        "BASS" in upper -> PresetCategory.BASS
        "PAD" in upper || "STR" in upper || "CHOIR" in upper -> PresetCategory.PADS
        "PLUCK" in upper || "BELL" in upper || "MARIMBA" in upper || "MALLET" in upper -> PresetCategory.PLUCKS
        "KEY" in upper || "PIANO" in upper || "ORGAN" in upper || "EP" in upper -> PresetCategory.KEYS
        "FX" in upper || "NOISE" in upper || "SWEEP" in upper || "ATMOS" in upper -> PresetCategory.FX
        else -> PresetCategory.LEADS
    }
}
