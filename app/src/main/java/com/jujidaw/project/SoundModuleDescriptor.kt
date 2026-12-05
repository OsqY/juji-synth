package com.jujidaw.project

import androidx.compose.runtime.Immutable

/**
 * Metadata describing a single continuous or stepped CC parameter exposed by an
 * external sound module backend so Shape can render knobs and wire MIDI Learn
 * without hardcoding per-firmware UI screens.
 */
@Immutable
data class ModuleParamDescriptor(
    val cc: Int,
    val label: String,
    val shortLabel: String = label,
    val pageId: String = "main",
    val minValue: Int = 0,
    val maxValue: Int = 127,
    val defaultValue: Int = 64,
    val accentRole: AccentRole = AccentRole.PRIMARY,
) {
    init {
        require(cc in 0..127) { "MIDI CC must be in 0..127, got $cc" }
        require(minValue in 0..127) { "minValue must be in 0..127, got $minValue" }
        require(maxValue in minValue..127) {
            "maxValue ($maxValue) must be in $minValue..127"
        }
        require(defaultValue in minValue..maxValue) {
            "defaultValue ($defaultValue) must be in $minValue..$maxValue"
        }
    }

    enum class AccentRole {
        PRIMARY,
        SECONDARY,
        MODULATION,
        FX,
    }
}

/**
 * Logical tab/page grouping parameters inside [com.jujidaw.ui.modules.ModuleDeviceView].
 */
@Immutable
data class ModulePageDescriptor(
    val id: String,
    val title: String,
)

/**
 * Built-in or firmware-provided program preset entry selectable via Program Change.
 */
@Immutable
data class ModulePresetEntry(
    val program: Int,
    val name: String,
    val category: String = "Patch",
    val bank: Int = 0,
) {
    init {
        require(program in 0..127) { "MIDI program must be in 0..127, got $program" }
    }
}

/**
 * Static + capability descriptor for a modular sound source (`SoundModuleBackend`).
 */
@Immutable
data class SoundModuleDescriptor(
    val moduleId: String,
    val displayName: String,
    val shortName: String = displayName,
    val channelCount: Int = 6,
    val maxActiveChannels: Int = channelCount,
    val pages: List<ModulePageDescriptor> = emptyList(),
    val parameters: List<ModuleParamDescriptor> = emptyList(),
    val presets: List<ModulePresetEntry> = emptyList(),
) {
    init {
        require(moduleId.isNotBlank()) { "moduleId must not be blank" }
        require(channelCount in 1..16) { "channelCount must be in 1..16, got $channelCount" }
        require(maxActiveChannels in 1..channelCount) {
            "maxActiveChannels ($maxActiveChannels) must be in 1..$channelCount"
        }
    }
}
