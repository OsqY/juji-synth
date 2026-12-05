package com.jujidaw.ui.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.data.PresetEntity
import com.jujidaw.data.factoryPresets
import com.jujidaw.model.PresetCategory
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.components.SootSlidePanel
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.SootTrackHues
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val SheetItemShape = RoundedCornerShape(RadiusSm)

private const val CATALOGUE_SOURCE_ALL = "__all__"
private const val CATALOGUE_SOURCE_SYNTH = "__synth__"
private const val CATALOGUE_SOURCE_FELUCCA = "__felucca__"

private fun moduleSourceKey(moduleId: String): String = "module:$moduleId"

private data class CatalogueSourceChip(
    val key: String,
    val label: String,
    val tag: String,
)

/**
 * Shared overlay host (scrim + slide panel + LIFO BackHandler) for [SoundCatalogueSheet]
 * so MainScreen and standalone SynthScreen share identical dismissal and gesture safety.
 */
@Composable
internal fun SoundCatalogueHost(
    visible: Boolean,
    presets: List<PresetEntity>,
    activePresetName: String,
    activePresetId: Long? = null,
    selectedCategory: String,
    targetLabel: String,
    suppressBackHandling: Boolean = false,
    onSelectCategory: (String) -> Unit,
    onSelectPreset: (PresetEntity) -> Unit,
    onDeleteUserPreset: ((PresetEntity) -> Unit)? = null,
    onRequestSavePreset: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    feluccaItems: List<FeluccaCatalogueItem> = emptyList(),
    activeFeluccaEngine: FeluccaEngine? = null,
    activeFeluccaPresetIndex: Int = -1,
    onSelectFeluccaItem: ((FeluccaCatalogueItem) -> Unit)? = null,
    moduleItems: List<ModuleCatalogueItem> = emptyList(),
    activeModuleId: String? = null,
    activeModuleProgram: Int = -1,
    onSelectModuleItem: ((ModuleCatalogueItem) -> Unit)? = null,
) {
    BackHandler(enabled = visible && !suppressBackHandling) {
        onDismiss()
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (visible) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x99000000))
                        .semantics { contentDescription = "Dismiss sound catalogue" }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                        .testTag("sound-catalogue-scrim"),
            )
        }

        SoundCatalogueSheet(
            visible = visible,
            presets = presets,
            activePresetName = activePresetName,
            activePresetId = activePresetId,
            selectedCategory = selectedCategory,
            targetLabel = targetLabel,
            onSelectCategory = onSelectCategory,
            onSelectPreset = onSelectPreset,
            onDeleteUserPreset = onDeleteUserPreset,
            onRequestSavePreset = onRequestSavePreset,
            onDismiss = onDismiss,
            feluccaItems = feluccaItems,
            activeFeluccaEngine = activeFeluccaEngine,
            activeFeluccaPresetIndex = activeFeluccaPresetIndex,
            onSelectFeluccaItem = onSelectFeluccaItem,
            moduleItems = moduleItems,
            activeModuleId = activeModuleId,
            activeModuleProgram = activeModuleProgram,
            onSelectModuleItem = onSelectModuleItem,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
internal fun SoundCatalogueSheet(
    visible: Boolean,
    presets: List<PresetEntity>,
    activePresetName: String,
    activePresetId: Long? = null,
    selectedCategory: String,
    targetLabel: String,
    onSelectCategory: (String) -> Unit,
    onSelectPreset: (PresetEntity) -> Unit,
    onDeleteUserPreset: ((PresetEntity) -> Unit)? = null,
    onRequestSavePreset: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    feluccaItems: List<FeluccaCatalogueItem> = emptyList(),
    activeFeluccaEngine: FeluccaEngine? = null,
    activeFeluccaPresetIndex: Int = -1,
    onSelectFeluccaItem: ((FeluccaCatalogueItem) -> Unit)? = null,
    moduleItems: List<ModuleCatalogueItem> = emptyList(),
    activeModuleId: String? = null,
    activeModuleProgram: Int = -1,
    onSelectModuleItem: ((ModuleCatalogueItem) -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sourceFilterKey by rememberSaveable { mutableStateOf(CATALOGUE_SOURCE_ALL) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    var wasVisible by remember { mutableStateOf(visible) }

    val supportsFelucca = feluccaItems.isNotEmpty() && onSelectFeluccaItem != null
    val moduleGroups =
        remember(moduleItems, onSelectModuleItem) {
            if (onSelectModuleItem != null && moduleItems.isNotEmpty()) {
                moduleItems.groupBy { it.moduleId }
            } else {
                emptyMap()
            }
        }
    val supportsModules = moduleGroups.isNotEmpty()
    val hasExtraSources = supportsFelucca || supportsModules
    val activeSourceKey =
        when {
            !hasExtraSources -> CATALOGUE_SOURCE_SYNTH
            sourceFilterKey == CATALOGUE_SOURCE_FELUCCA && !supportsFelucca -> CATALOGUE_SOURCE_ALL
            sourceFilterKey.startsWith("module:") &&
                moduleGroups[sourceFilterKey.removePrefix("module:")] == null -> CATALOGUE_SOURCE_ALL
            else -> sourceFilterKey
        }
    val sourceChips =
        remember(supportsFelucca, moduleGroups) {
            buildList {
                add(CatalogueSourceChip(CATALOGUE_SOURCE_ALL, "All", "sound-catalogue-source-all"))
                add(CatalogueSourceChip(CATALOGUE_SOURCE_SYNTH, "Juji Synth", "sound-catalogue-source-synth"))
                if (supportsFelucca) {
                    add(CatalogueSourceChip(CATALOGUE_SOURCE_FELUCCA, "Felucca", "sound-catalogue-source-felucca"))
                }
                moduleGroups.forEach { (modId, entries) ->
                    add(
                        CatalogueSourceChip(
                            key = moduleSourceKey(modId),
                            label = entries.first().moduleName,
                            tag = "sound-catalogue-source-module-$modId",
                        ),
                    )
                }
            }
        }

    val effectivePresets = remember(presets) { presets.ifEmpty { factoryPresets } }
    val synthCounts = remember(effectivePresets) { presetCategoryCounts(effectivePresets) }
    val feluccaCounts =
        remember(feluccaItems) {
            val map = linkedMapOf<String, Int>()
            map["All"] = feluccaItems.size
            for (item in feluccaItems) {
                map[item.category] = (map[item.category] ?: 0) + 1
            }
            map
        }
    val moduleCountsById =
        remember(moduleGroups) {
            moduleGroups.mapValues { (_, entries) ->
                val map = linkedMapOf<String, Int>()
                map["All"] = entries.size
                for (item in entries) {
                    map[item.category] = (map[item.category] ?: 0) + 1
                }
                map
            }
        }
    val counts =
        remember(synthCounts, feluccaCounts, moduleCountsById, activeSourceKey, supportsFelucca) {
            when {
                activeSourceKey == CATALOGUE_SOURCE_SYNTH -> synthCounts
                activeSourceKey == CATALOGUE_SOURCE_FELUCCA -> feluccaCounts
                activeSourceKey.startsWith("module:") -> {
                    val modId = activeSourceKey.removePrefix("module:")
                    moduleCountsById[modId].orEmpty()
                }
                else ->
                    SOUND_CATALOGUE_CATEGORIES.associateWith { cat ->
                        val feluccaCount = if (supportsFelucca) feluccaCounts[cat] ?: 0 else 0
                        val modulesCount = moduleCountsById.values.sumOf { it[cat] ?: 0 }
                        (synthCounts[cat] ?: 0) + feluccaCount + modulesCount
                    }
            }
        }
    val filteredSynth =
        remember(effectivePresets, selectedCategory, searchQuery, activeSourceKey) {
            if (activeSourceKey == CATALOGUE_SOURCE_ALL || activeSourceKey == CATALOGUE_SOURCE_SYNTH) {
                filterCataloguePresets(effectivePresets, selectedCategory, searchQuery)
            } else {
                emptyList()
            }
        }
    val filteredFelucca =
        remember(feluccaItems, selectedCategory, searchQuery, activeSourceKey, supportsFelucca) {
            if (!supportsFelucca ||
                (activeSourceKey != CATALOGUE_SOURCE_ALL && activeSourceKey != CATALOGUE_SOURCE_FELUCCA)
            ) {
                emptyList()
            } else {
                filterFeluccaCatalogue(feluccaItems, selectedCategory, searchQuery)
            }
        }
    val filteredModules =
        remember(moduleItems, moduleGroups, selectedCategory, searchQuery, activeSourceKey, supportsModules) {
            when {
                !supportsModules -> emptyList()
                activeSourceKey == CATALOGUE_SOURCE_ALL ->
                    filterModuleCatalogue(moduleItems, selectedCategory, searchQuery)
                activeSourceKey.startsWith("module:") -> {
                    val modId = activeSourceKey.removePrefix("module:")
                    filterModuleCatalogue(moduleGroups[modId].orEmpty(), selectedCategory, searchQuery)
                }
                else -> emptyList()
            }
        }
    val totalCount =
        when {
            activeSourceKey == CATALOGUE_SOURCE_SYNTH -> effectivePresets.size
            activeSourceKey == CATALOGUE_SOURCE_FELUCCA -> feluccaItems.size
            activeSourceKey.startsWith("module:") -> {
                val modId = activeSourceKey.removePrefix("module:")
                moduleGroups[modId]?.size ?: 0
            }
            else ->
                effectivePresets.size +
                    (if (supportsFelucca) feluccaItems.size else 0) +
                    (if (supportsModules) moduleItems.size else 0)
        }

    LaunchedEffect(visible) {
        if (wasVisible && !visible) {
            pendingDeleteId = null
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        wasVisible = visible
    }

    SootSlidePanel(
        visible = visible,
        title = "Sound Catalogue",
        onDismiss = onDismiss,
        modifier =
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxHeight()
                .widthIn(max = 440.dp)
                .fillMaxWidth(0.92f),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("sound-catalogue-sheet"),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = targetLabel,
                        style = LabelSmall,
                        color = colors.amber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activePresetName,
                        style = BodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onRequestSavePreset != null) {
                    Row(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(SheetItemShape)
                                .background(colors.soot1)
                                .border(BorderHairline, colors.amber.copy(alpha = 0.7f), SheetItemShape)
                                .clickable(enabled = visible, role = Role.Button, onClick = onRequestSavePreset)
                                .padding(horizontal = Spacing.md)
                                .testTag("sound-catalogue-save"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdd,
                            contentDescription = null,
                            tint = colors.amber,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(text = "Save", style = LabelSmall, color = colors.amber, maxLines = 1)
                    }
                }
            }

            // Search bar styled in Soot surfaces (minimum 44dp height)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .clip(SheetItemShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairline, SheetItemShape)
                        .padding(horizontal = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search $totalCount factory & user sounds...",
                            style = BodyMedium,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        enabled = visible,
                        textStyle = BodyMedium.copy(color = colors.textPrimary),
                        cursorBrush = SolidColor(colors.amber),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.sm)
                                .testTag("sound-catalogue-search"),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .size(TouchTargetMin)
                                .clip(SheetItemShape)
                                .clickable(enabled = visible, role = Role.Button) { searchQuery = "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear search",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Source filter chips (All | Juji Synth | Felucca | <registered modules>)
            if (hasExtraSources) {
                val useCompactChips = sourceChips.size <= 3
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .then(if (useCompactChips) Modifier else Modifier.horizontalScroll(rememberScrollState())),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sourceChips.forEach { chip ->
                        val isSelected = activeSourceKey == chip.key
                        Box(
                            modifier =
                                Modifier
                                    .then(
                                        if (useCompactChips) {
                                            Modifier.weight(1f)
                                        } else {
                                            Modifier.defaultMinSize(minWidth = TouchTargetMin)
                                        },
                                    )
                                    .defaultMinSize(minHeight = TouchTargetMin)
                                    .clip(SheetItemShape)
                                    .background(if (isSelected) colors.amberSubtle else colors.soot1)
                                    .border(
                                        BorderHairline,
                                        if (isSelected) colors.amber else colors.hairlineSubtle,
                                        SheetItemShape,
                                    )
                                    .selectable(
                                        selected = isSelected,
                                        enabled = visible,
                                        role = Role.Tab,
                                    ) {
                                        pendingDeleteId = null
                                        sourceFilterKey = chip.key
                                    }
                                    .semantics { this.selected = isSelected }
                                    .padding(horizontal = Spacing.sm)
                                    .testTag(chip.tag),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = chip.label,
                                style = LabelSmall,
                                color = if (isSelected) colors.amber else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Category chips rail
            LazyRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("sound-catalogue-categories"),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                items(SOUND_CATALOGUE_CATEGORIES, key = { it }) { category ->
                    val isSelected = selectedCategory == category
                    val count = counts[category] ?: 0
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(SheetItemShape)
                                .background(if (isSelected) colors.amberSubtle else colors.soot1)
                                .border(
                                    BorderHairline,
                                    if (isSelected) colors.amber else colors.hairlineSubtle,
                                    SheetItemShape,
                                )
                                .semantics { this.selected = isSelected }
                                .clickable(enabled = visible, role = Role.Tab) {
                                    pendingDeleteId = null
                                    onSelectCategory(category)
                                }
                                .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                                .testTag("sound-catalogue-cat-$category"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        ) {
                            Text(
                                text = category,
                                style = LabelSmall,
                                color = if (isSelected) colors.amber else colors.textPrimary,
                                maxLines = 1,
                            )
                            Text(
                                text = "$count",
                                style = MonoMedium,
                                color = if (isSelected) colors.amber else colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (filteredSynth.isEmpty() && filteredFelucca.isEmpty() && filteredModules.isEmpty()) {
                SootSectionCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = "No Matching Sounds",
                ) {
                    Text(
                        text = "Try clearing the search query or switching to All.",
                        style = BodyMedium,
                        color = colors.textSecondary,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(SheetItemShape)
                                .background(colors.soot2)
                                .border(BorderHairline, colors.amber, SheetItemShape)
                                .clickable(enabled = visible, role = Role.Button) {
                                    searchQuery = ""
                                    sourceFilterKey = CATALOGUE_SOURCE_ALL
                                    onSelectCategory("All")
                                }
                                .padding(horizontal = Spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "Reset Filters", style = LabelSmall, color = colors.amber)
                    }
                }
            } else {
                LazyColumn(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("sound-catalogue-list"),
                    contentPadding = PaddingValues(bottom = Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    items(filteredSynth, key = { "synth-${it.id}-${it.name}" }) { preset ->
                        val isActive =
                            activeFeluccaEngine == null &&
                                activeModuleId == null &&
                                if (activePresetId != null && preset.id > 0L) {
                                    preset.id == activePresetId
                                } else {
                                    preset.name == activePresetName
                                }
                        val itemTagSuffix = if (preset.id > 0L) "${preset.id}" else preset.name
                        val confirmingDelete = pendingDeleteId == preset.id
                        val categoryIndex =
                            SOUND_CATALOGUE_CATEGORIES.indexOf(preset.category).coerceAtLeast(1)
                        val categoryHue = SootTrackHues[categoryIndex % SootTrackHues.size]

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = TouchTargetMin)
                                    .clip(SheetItemShape)
                                    .background(if (isActive) colors.soot3 else colors.soot1)
                                    .border(
                                        BorderHairline,
                                        if (isActive) colors.amber else colors.hairlineSubtle,
                                        SheetItemShape,
                                    )
                                    .clickable(enabled = visible, role = Role.Button) {
                                        pendingDeleteId = null
                                        onSelectPreset(preset)
                                        onDismiss()
                                    }
                                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                                    .testTag("sound-catalogue-item-$itemTagSuffix"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(width = 4.dp, height = 28.dp)
                                        .clip(SheetItemShape)
                                        .background(categoryHue),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                ) {
                                    Text(
                                        text = preset.name,
                                        style = BodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = if (isActive) colors.amber else colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (preset.isFactory) preset.category.uppercase() else "USER",
                                        style = CaptionSmall,
                                        color = if (preset.isFactory) categoryHue else colors.signalTeal,
                                        maxLines = 1,
                                    )
                                }
                                if (preset.description.isNotBlank()) {
                                    Text(
                                        text = preset.description,
                                        style = CaptionSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (!preset.isFactory && onDeleteUserPreset != null) {
                                Box(
                                    modifier =
                                        Modifier
                                            .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                            .clip(SheetItemShape)
                                            .background(if (confirmingDelete) colors.stateRecord else colors.soot0)
                                            .border(
                                                BorderHairline,
                                                if (confirmingDelete) colors.stateRecord else colors.hairline,
                                                SheetItemShape,
                                            )
                                            .clickable(enabled = visible, role = Role.Button) {
                                                if (confirmingDelete) {
                                                    pendingDeleteId = null
                                                    onDeleteUserPreset(preset)
                                                } else {
                                                    pendingDeleteId = preset.id
                                                }
                                            }
                                            .padding(horizontal = Spacing.sm),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (confirmingDelete) {
                                        Text(
                                            text = "Delete?",
                                            style = LabelSmall,
                                            color = colors.onStateRecord,
                                            maxLines = 1,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete preset ${preset.name}",
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (filteredFelucca.isNotEmpty() && onSelectFeluccaItem != null) {
                        items(
                            filteredFelucca,
                            key = { "felucca-${it.engine.name}-${it.presetIndex}" },
                        ) { item ->
                            val isActive =
                                activeFeluccaEngine == item.engine &&
                                    activeFeluccaPresetIndex == item.presetIndex
                            val categoryIndex =
                                SOUND_CATALOGUE_CATEGORIES.indexOf(item.category).coerceAtLeast(1)
                            val categoryHue = SootTrackHues[categoryIndex % SootTrackHues.size]

                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = TouchTargetMin)
                                        .clip(SheetItemShape)
                                        .background(if (isActive) colors.soot3 else colors.soot1)
                                        .border(
                                            BorderHairline,
                                            if (isActive) colors.amber else colors.hairlineSubtle,
                                            SheetItemShape,
                                        )
                                        .clickable(enabled = visible, role = Role.Button) {
                                            pendingDeleteId = null
                                            onSelectFeluccaItem(item)
                                            onDismiss()
                                        }
                                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                                        .testTag(
                                            "sound-catalogue-felucca-${item.engine.name.lowercase()}-${item.presetIndex}",
                                        ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(width = 4.dp, height = 28.dp)
                                            .clip(SheetItemShape)
                                            .background(colors.amber),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = BodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = if (isActive) colors.amber else colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Text(
                                            text = item.source.uppercase(),
                                            style = CaptionSmall,
                                            color = colors.amber,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = "${item.engineName} · ${item.category.uppercase()}",
                                        style = CaptionSmall,
                                        color = categoryHue,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (filteredModules.isNotEmpty() && onSelectModuleItem != null) {
                        items(
                            filteredModules,
                            key = { "module-${it.moduleId}-${it.bank}-${it.program}" },
                        ) { item ->
                            val isActive =
                                activeModuleId == item.moduleId &&
                                    activeModuleProgram == item.program
                            val categoryIndex =
                                SOUND_CATALOGUE_CATEGORIES.indexOf(item.category).coerceAtLeast(1)
                            val categoryHue = SootTrackHues[categoryIndex % SootTrackHues.size]

                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = TouchTargetMin)
                                        .clip(SheetItemShape)
                                        .background(if (isActive) colors.soot3 else colors.soot1)
                                        .border(
                                            BorderHairline,
                                            if (isActive) colors.amber else colors.hairlineSubtle,
                                            SheetItemShape,
                                        )
                                        .clickable(enabled = visible, role = Role.Button) {
                                            pendingDeleteId = null
                                            onSelectModuleItem(item)
                                            onDismiss()
                                        }
                                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                                        .testTag(
                                            if (item.bank == 0) {
                                                "sound-catalogue-module-${item.moduleId}-${item.program}"
                                            } else {
                                                "sound-catalogue-module-${item.moduleId}-${item.bank}-${item.program}"
                                            },
                                        ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(width = 4.dp, height = 28.dp)
                                            .clip(SheetItemShape)
                                            .background(colors.signalTeal),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = BodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = if (isActive) colors.amber else colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Text(
                                            text = item.moduleName.uppercase(),
                                            style = CaptionSmall,
                                            color = colors.signalTeal,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = "PRG ${item.program + 1} · ${item.category.uppercase()}",
                                        style = CaptionSmall,
                                        color = categoryHue,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SootSavePresetDialog(
    name: String,
    category: String,
    onNameChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    val saveCategories = remember { PresetCategory.all.filterNot { it == PresetCategory.AMBIENT } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = RoundedCornerShape(RadiusMd),
        title = {
            Text(
                text = "Save Sound Preset",
                style = BodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.amber,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(text = "Preset Name", style = LabelSmall, color = colors.textSecondary)
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = TouchTargetMin)
                            .clip(SheetItemShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.hairline, SheetItemShape)
                            .padding(horizontal = Spacing.sm),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) {
                        Text("Enter sound name...", style = BodyMedium, color = colors.textSecondary)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = onNameChange,
                        singleLine = true,
                        textStyle = BodyMedium.copy(color = colors.textPrimary),
                        cursorBrush = SolidColor(colors.amber),
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.sm),
                    )
                }

                Text(text = "Category", style = LabelSmall, color = colors.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    saveCategories.forEach { cat ->
                        val isSelected = category == cat
                        Box(
                            modifier =
                                Modifier
                                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                    .clip(SheetItemShape)
                                    .background(if (isSelected) colors.amberSubtle else colors.soot0)
                                    .border(
                                        BorderHairline,
                                        if (isSelected) colors.amber else colors.hairline,
                                        SheetItemShape,
                                    )
                                    .clickable(role = Role.RadioButton) { onCategoryChange(cat) }
                                    .padding(horizontal = Spacing.md),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = cat,
                                style = LabelSmall,
                                color = if (isSelected) colors.amber else colors.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = name.isNotBlank()) {
                Text("Save", style = LabelSmall, color = if (name.isNotBlank()) colors.amber else colors.textDisabled)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = LabelSmall, color = colors.textSecondary)
            }
        },
    )
}
