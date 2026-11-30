package com.jujidaw.ui.create

import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaEngineDescriptor
import com.jujidaw.model.PresetCategory

const val FELUCCA_SOURCE_TAG = "Felucca"

/**
 * Browsable catalogue entry representing a built-in Felucca engine factory preset.
 */
data class FeluccaCatalogueItem(
    val engine: FeluccaEngine,
    val presetIndex: Int,
    val name: String,
    val engineName: String,
    val category: String,
    val source: String = FELUCCA_SOURCE_TAG,
)

/** Builds category-tagged catalogue items for all Felucca engine presets. */
fun buildFeluccaCatalogue(descriptors: List<FeluccaEngineDescriptor>): List<FeluccaCatalogueItem> =
    descriptors.flatMap { descriptor ->
        descriptor.presets.map { preset ->
            FeluccaCatalogueItem(
                engine = descriptor.engine,
                presetIndex = preset.index,
                name = preset.name,
                engineName = descriptor.name,
                category = inferFeluccaPresetCategory(descriptor.engine, preset.name),
            )
        }
    }

/** Filters Felucca catalogue entries by category chip and free-text query. */
fun filterFeluccaCatalogue(
    items: List<FeluccaCatalogueItem>,
    category: String,
    query: String,
): List<FeluccaCatalogueItem> {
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
            item.engineName.contains(trimmed, ignoreCase = true) ||
            item.category.contains(trimmed, ignoreCase = true)
    }
}

private val EP_WORD_REGEX = Regex("""\bEP\b""")

private fun inferFeluccaPresetCategory(
    engine: FeluccaEngine,
    presetName: String,
): String {
    val upper = presetName.uppercase()
    return when {
        "BASS" in upper -> PresetCategory.BASS
        "PAD" in upper || "STR" in upper || "CHOIR" in upper || "CHOR" in upper -> PresetCategory.PADS
        "PLUCK" in upper || "ARP" in upper || "BELL" in upper || "KOTO" in upper -> PresetCategory.PLUCKS
        "ORGAN" in upper || "FLUTE" in upper || "GOSPEL" in upper || "JAZZ" in upper ||
            "KEY" in upper || EP_WORD_REGEX.containsMatchIn(upper) || "CLAV" in upper -> PresetCategory.KEYS
        "WIND" in upper || "RAIN" in upper || "FX" in upper || "SIREN" in upper ||
            "DRONE" in upper || engine == FeluccaEngine.NOISE -> PresetCategory.FX
        "DRUM" in upper || "KICK" in upper || "SNARE" in upper -> PresetCategory.DRUMS
        engine == FeluccaEngine.WHEEL -> PresetCategory.KEYS
        else -> PresetCategory.LEADS
    }
}
