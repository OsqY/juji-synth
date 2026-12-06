package com.jujidaw.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.jujidaw.model.PPQ
import com.jujidaw.model.TransportState
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.RadiusXs
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val BarChipShape = RoundedCornerShape(RadiusSm)
private val BandShape = RoundedCornerShape(RadiusMd)
private val TinyButtonShape = RoundedCornerShape(RadiusXs)
private val WIDE_ACTION_BAR_MIN_WIDTH = 460.dp

/**
 * Single merged Soot action bar for the Arrange workspace (replaces the old stacked
 * SectionVisibilityBar + toolbar row), paired with the compact source strip.
 */
@Composable
internal fun TimelineActionChrome(
    tool: TimelineTool,
    padIndex: Int,
    patternId: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    showControls: Boolean,
    allowControls: Boolean,
    showAutomation: Boolean,
    onToolChange: (TimelineTool) -> Unit,
    onPadSelect: (Int) -> Unit,
    onPatternSelect: (Int) -> Unit,
    onPadPreviewStart: (Int) -> Unit,
    onPadPreviewEnd: (Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleControls: () -> Unit,
    onToggleAutomation: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onToggleFullscreen: (() -> Unit)?,
) {
    val colors = SootTheme.colors
    var sourceMode by rememberSaveable {
        mutableStateOf(if (tool == TimelineTool.DRAW_PATTERN) TimelineTool.DRAW_PATTERN else TimelineTool.DRAW_PAD)
    }
    val padListState = rememberLazyListState()
    val patternListState = rememberLazyListState()
    var previousPadIndex by remember { mutableIntStateOf(padIndex) }
    var previousPatternId by remember { mutableIntStateOf(patternId) }

    LaunchedEffect(tool) {
        if (tool == TimelineTool.DRAW_PAD || tool == TimelineTool.DRAW_PATTERN) sourceMode = tool
    }
    LaunchedEffect(padIndex) {
        val selectionChanged = padIndex != previousPadIndex
        previousPadIndex = padIndex
        if (selectionChanged && sourceMode == TimelineTool.DRAW_PAD) {
            padListState.animateScrollToItem((padIndex - 2).coerceAtLeast(0))
        }
    }
    LaunchedEffect(patternId) {
        val selectionChanged = patternId != previousPatternId
        previousPatternId = patternId
        if (selectionChanged && sourceMode == TimelineTool.DRAW_PATTERN) {
            patternListState.animateScrollToItem((patternId - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.soot1),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = Spacing.xs),
        ) {
            val wideActionBar = maxWidth >= WIDE_ACTION_BAR_MIN_WIDTH
            Row(
                modifier =
                    Modifier
                        .widthIn(min = maxWidth)
                        .fillMaxHeight()
                        .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionIconButton(
                    icon = Icons.Outlined.TouchApp,
                    description = "Select clips",
                    selected = tool == TimelineTool.SELECT,
                    accent = colors.amber,
                    tag = "timeline-tool-Select",
                    onClick = { onToolChange(TimelineTool.SELECT) },
                )
                ActionIconButton(
                    icon = Icons.Outlined.Delete,
                    description = "Delete clips",
                    selected = tool == TimelineTool.DELETE,
                    accent = colors.stateRecord,
                    tag = "timeline-delete-tool-button",
                    onClick = { onToolChange(TimelineTool.DELETE) },
                )
                ActionIconButton(
                    icon = Icons.Outlined.Dashboard,
                    description = "Draw pads",
                    selected = sourceMode == TimelineTool.DRAW_PAD && tool == TimelineTool.DRAW_PAD,
                    accent = colors.signalTeal,
                    tag = "timeline-tool-Pads",
                    onClick = {
                        sourceMode = TimelineTool.DRAW_PAD
                        onToolChange(TimelineTool.DRAW_PAD)
                    },
                )
                ActionIconButton(
                    icon = Icons.Outlined.GridOn,
                    description = "Draw patterns",
                    selected = sourceMode == TimelineTool.DRAW_PATTERN && tool == TimelineTool.DRAW_PATTERN,
                    accent = colors.amber,
                    tag = "timeline-tool-Patterns",
                    onClick = {
                        sourceMode = TimelineTool.DRAW_PATTERN
                        onToolChange(TimelineTool.DRAW_PATTERN)
                    },
                )

                Spacer(Modifier.weight(1f))

                if (wideActionBar) {
                    ActionIconButton(
                        icon = Icons.Outlined.Add,
                        description = "Open clips and patterns drawer",
                        selected = false,
                        accent = colors.amber,
                        tag = "timeline-source-drawer-toggle",
                        onClick = onOpenSourceDrawer,
                    )
                    ActionIconButton(
                        icon = Icons.AutoMirrored.Outlined.ShowChart,
                        description = "Show automation",
                        selected = showAutomation,
                        accent = colors.amber,
                        tag = "timeline-automation-toggle",
                        onClick = onToggleAutomation,
                    )
                }

                ActionIconButton(
                    icon = Icons.AutoMirrored.Outlined.Undo,
                    description = "Undo (Ctrl+Z)",
                    selected = false,
                    accent = colors.textPrimary,
                    enabled = canUndo,
                    onClick = onUndo,
                )
                ActionIconButton(
                    icon = Icons.AutoMirrored.Outlined.Redo,
                    description = "Redo (Ctrl+Y)",
                    selected = false,
                    accent = colors.textPrimary,
                    enabled = canRedo,
                    onClick = onRedo,
                )

                if (allowControls) {
                    ActionIconButton(
                        icon = Icons.Outlined.Tune,
                        description = "Show Timeline controls",
                        selected = showControls,
                        accent = colors.amber,
                        tag = "timeline-controls-toggle",
                        onClick = onToggleControls,
                    )
                }

                if (onToggleFullscreen != null) {
                    ActionIconButton(
                        icon = Icons.Outlined.Fullscreen,
                        description = "Enter fullscreen",
                        selected = false,
                        accent = colors.amber,
                        tag = "timeline-fullscreen-toggle",
                        onClick = onToggleFullscreen,
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(BorderHairline)
                    .background(colors.hairlineSubtle),
        )

        // Quick source strip (5 visible items) + compact Drawer/Automation buttons on narrow portrait screens
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        ) {
            val wideActionBar = maxWidth >= WIDE_ACTION_BAR_MIN_WIDTH
            val padIndices = remember { (0 until 32).toList() }
            val patternIds = remember { (0 until 16).toList() }
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                BoxWithConstraints(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(BarChipShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.hairlineSubtle, BarChipShape)
                            .padding(horizontal = Spacing.xs, vertical = 2.dp),
                ) {
                    val itemWidth = ((maxWidth - Spacing.xs * 4) / 5).coerceAtLeast(36.dp)
                    val sourceIndexes =
                        if (sourceMode == TimelineTool.DRAW_PAD) padIndices else patternIds
                    val sourceListState =
                        if (sourceMode == TimelineTool.DRAW_PAD) padListState else patternListState
                    LazyRow(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .testTag(
                                    if (sourceMode == TimelineTool.DRAW_PAD) {
                                        "timeline-pad-selector"
                                    } else {
                                        "timeline-pattern-selector"
                                    },
                                ),
                        state = sourceListState,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        items(sourceIndexes, key = { it }) { index ->
                            val isPad = sourceMode == TimelineTool.DRAW_PAD
                            val chipLabel =
                                if (isPad) {
                                    if (index < 16) "A${index + 1}" else "B${index - 15}"
                                } else {
                                    "P${index + 1}"
                                }
                            TimelineSourceChip(
                                label = chipLabel,
                                selected =
                                    if (isPad) {
                                        padIndex == index && tool == TimelineTool.DRAW_PAD
                                    } else {
                                        patternId == index && tool == TimelineTool.DRAW_PATTERN
                                    },
                                accent = if (isPad) colors.signalTeal else colors.amber,
                                modifier =
                                    Modifier
                                        .width(itemWidth)
                                        .testTag("timeline-source-chip-$chipLabel"),
                                onPreviewStart = { if (isPad) onPadPreviewStart(index) },
                                onPreviewEnd = { if (isPad) onPadPreviewEnd(index) },
                                onClick = { if (isPad) onPadSelect(index) else onPatternSelect(index) },
                            )
                        }
                    }
                }

                if (!wideActionBar) {
                    ActionIconButton(
                        icon = Icons.Outlined.Add,
                        description = "Open clips and patterns drawer",
                        selected = false,
                        accent = colors.amber,
                        tag = "timeline-source-drawer-toggle",
                        onClick = onOpenSourceDrawer,
                    )
                    ActionIconButton(
                        icon = Icons.AutoMirrored.Outlined.ShowChart,
                        description = "Show automation",
                        selected = showAutomation,
                        accent = colors.amber,
                        tag = "timeline-automation-toggle",
                        onClick = onToggleAutomation,
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(BorderHairline)
                    .background(colors.hairline),
        )
    }
}

@Composable
internal fun TimelineControlsBand(
    transport: TransportState,
    loopStartTick: Long = 0L,
    loopEndTick: Long = PPQ * 4L,
    snap: TimelineViewModel.Snap,
    zoom: Float,
    deletedClipCount: Int,
    followPlayhead: Boolean,
    onToggleLoop: () -> Unit,
    onTogglePunch: () -> Unit,
    onLoopStart: () -> Unit,
    onLoopEnd: () -> Unit,
    onResetLoop: () -> Unit,
    onPunchIn: () -> Unit,
    onPunchOut: () -> Unit,
    onSwingChange: (Float) -> Unit,
    onNudge: (Long) -> Unit,
    onSnapChange: (TimelineViewModel.Snap) -> Unit,
    onZoomChange: (Float) -> Unit,
    onFollowPlayheadChange: (Boolean) -> Unit,
    onRestoreDeleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .clip(BandShape)
                .background(colors.soot2)
                .border(BorderHairline, colors.hairline, BandShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        // Row 1 (scrollable): Loop, Punch, Playhead Nudge, Swing
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            val startBarBeat = "${loopStartTick / (PPQ * 4L) + 1}:${(loopStartTick % (PPQ * 4L)) / PPQ + 1}"
            val endBarBeat = "${loopEndTick / (PPQ * 4L) + 1}:${(loopEndTick % (PPQ * 4L)) / PPQ + 1}"
            SootTooltipBox(tooltipText = "Toggle loop playback ($startBarBeat–$endBarBeat)") {
                BandToggleChip(
                    label = if (transport.loopEnabled) "Loop $startBarBeat–$endBarBeat" else "Loop: Off",
                    active = transport.loopEnabled,
                    activeColor = colors.amber,
                    onClick = onToggleLoop,
                    modifier = Modifier.height(36.dp).testTag("timeline-loop-toggle"),
                )
            }
            BandTinyButton("Start", onLoopStart, width = 44.dp)
            BandTinyButton("End", onLoopEnd, width = 40.dp)
            BandTinyButton("Reset", onResetLoop, width = 46.dp)

            BandToggleChip(
                label = if (transport.punchEnabled) "Punch: On" else "Punch: Off",
                active = transport.punchEnabled,
                activeColor = colors.signalTeal,
                onClick = onTogglePunch,
                modifier = Modifier.height(36.dp),
            )
            BandTinyButton("In", onPunchIn, width = 34.dp)
            BandTinyButton("Out", onPunchOut, width = 38.dp)

            ActionIconButton(
                icon = Icons.Outlined.ChevronLeft,
                description = "Nudge playhead back",
                selected = false,
                accent = colors.textPrimary,
                onClick = { onNudge(-snap.ticks) },
            )
            ActionIconButton(
                icon = Icons.Outlined.ChevronRight,
                description = "Nudge playhead forward",
                selected = false,
                accent = colors.textPrimary,
                onClick = { onNudge(snap.ticks) },
            )
            SwingChip(swing = transport.swing, onSwingChange = onSwingChange)
        }

        // Row 2 (guaranteed <= 352dp on 360dp portrait so Follow & Zoom never clip)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            SnapChip(snap = snap, onSnapChange = onSnapChange)

            ActionIconButton(
                icon = Icons.Outlined.ZoomOut,
                description = "Zoom out",
                selected = false,
                accent = colors.textPrimary,
                onClick = { onZoomChange(zoom - 0.2f) },
            )
            Text(
                text = "${(zoom * 100).toInt()}%",
                color = colors.textSecondary,
                style = MonoMedium,
                maxLines = 1,
                modifier = Modifier.testTag("timeline-zoom-indicator"),
            )
            ActionIconButton(
                icon = Icons.Outlined.ZoomIn,
                description = "Zoom in",
                selected = false,
                accent = colors.textPrimary,
                onClick = { onZoomChange(zoom + 0.2f) },
            )

            Spacer(Modifier.weight(1f))

            BandToggleChip(
                label = if (followPlayhead) "Follow: On" else "Follow: Off",
                active = followPlayhead,
                activeColor = colors.amber,
                onClick = { onFollowPlayheadChange(!followPlayhead) },
                modifier = Modifier.height(36.dp).testTag("timeline-follow-playhead"),
            )
            RestoreClipButton(deletedClipCount = deletedClipCount, onRestoreDeleted = onRestoreDeleted)
        }
    }
}

@Composable
internal fun TimelineSelectionStrip(
    selectedCount: Int,
    canExplode: Boolean = false,
    onExplode: () -> Unit = {},
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onDuplicate: () -> Unit,
    onMute: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(colors.soot2)
                .border(BorderHairline, colors.hairline)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text("$selectedCount selected", color = colors.amber, style = CaptionSmall)
        if (canExplode) {
            SootTooltipBox(tooltipText = "Decompose pattern clip into editable pad or note clips") {
                SelectionChip(
                    label = "Explode",
                    onClick = onExplode,
                    color = colors.amber,
                    modifier = Modifier.testTag("timeline-selection-explode"),
                )
            }
        }
        SelectionChip("Copy", onCopy, colors.textPrimary)
        SelectionChip("Paste", onPaste, colors.textPrimary)
        SelectionChip("Duplicate", onDuplicate, colors.textPrimary)
        SelectionChip("Mute", onMute, colors.textPrimary)
        SelectionChip("Delete", onDelete, colors.stateRecord)
        SelectionChip("Clear", onClear, colors.textSecondary)
    }
}

@Composable
private fun SelectionChip(
    label: String,
    onClick: () -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = 0.dp),
    ) {
        Text(label, color = color, style = CaptionSmall)
    }
}

@Composable
private fun ActionIconButton(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tag: String? = null,
) {
    val colors = SootTheme.colors
    SootTooltipBox(tooltipText = description) {
        Box(
            modifier =
                Modifier
                    .size(TouchTargetMin)
                    .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                    .semantics { this.selected = selected }
                    .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(BarChipShape)
                        .background(if (selected) accent.copy(alpha = 0.16f) else colors.soot2)
                        .border(
                            BorderHairline,
                            when {
                                !enabled -> colors.hairlineSubtle
                                selected -> accent
                                else -> colors.hairline
                            },
                            BarChipShape,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = description,
                    tint =
                        when {
                            !enabled -> colors.textDisabled
                            selected -> accent
                            else -> colors.textPrimary
                        },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun TimelineSourceChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onPreviewStart: () -> Unit,
    onPreviewEnd: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = SootTheme.colors
    val currentOnPreviewStart by rememberUpdatedState(onPreviewStart)
    val currentOnPreviewEnd by rememberUpdatedState(onPreviewEnd)

    Box(
        modifier =
            modifier
                .fillMaxHeight()
                .clip(BarChipShape)
                .background(if (selected) accent.copy(alpha = 0.18f) else colors.soot2)
                .border(BorderHairline, if (selected) accent else colors.hairline, BarChipShape)
                .semantics { this.selected = selected }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentOnPreviewStart()
                        try {
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.firstOrNull { it.id == down.id }?.pressed == true
                            } while (pressed)
                        } finally {
                            currentOnPreviewEnd()
                        }
                    }
                }
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) accent else colors.textPrimary,
            style = LabelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun SnapChip(
    snap: TimelineViewModel.Snap,
    onSnapChange: (TimelineViewModel.Snap) -> Unit,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .height(36.dp)
                .clip(BarChipShape)
                .background(colors.amberSubtle)
                .border(BorderHairline, colors.amber.copy(alpha = 0.7f), BarChipShape)
                .testTag("timeline-snap-indicator")
                .clickable {
                    val values = TimelineViewModel.Snap.entries
                    onSnapChange(values[(snap.ordinal + 1) % values.size])
                }
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text("Snap ${snap.label}", color = colors.amber, style = LabelSmall, maxLines = 1)
    }
}

@Composable
private fun SwingChip(
    swing: Float,
    onSwingChange: (Float) -> Unit,
) {
    val colors = SootTheme.colors
    val next =
        when {
            swing < 0.125f -> 0.25f
            swing < 0.375f -> 0.5f
            swing < 0.625f -> 0.75f
            else -> 0f
        }
    Box(
        modifier =
            Modifier
                .height(36.dp)
                .clip(BarChipShape)
                .background(if (swing > 0f) colors.signalTeal.copy(alpha = 0.14f) else colors.soot1)
                .border(BorderHairline, if (swing > 0f) colors.signalTeal else colors.hairline, BarChipShape)
                .clickable { onSwingChange(next) }
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Swing ${(swing * 100).toInt()}%",
            color = if (swing > 0f) colors.signalTeal else colors.textSecondary,
            style = CaptionSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun RestoreClipButton(
    deletedClipCount: Int,
    onRestoreDeleted: () -> Unit,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .height(36.dp)
                .clip(BarChipShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, BarChipShape)
                .semantics { contentDescription = "Restore last deleted clip ($deletedClipCount)" }
                .clickable(enabled = deletedClipCount > 0, onClick = onRestoreDeleted)
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = null,
                tint = if (deletedClipCount > 0) colors.textPrimary else colors.textDisabled,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "$deletedClipCount",
                color = if (deletedClipCount > 0) colors.textPrimary else colors.textDisabled,
                style = MonoMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BandToggleChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .clip(BarChipShape)
                .background(if (active) activeColor.copy(alpha = 0.2f) else colors.soot1)
                .border(BorderHairline, if (active) activeColor else colors.hairline, BarChipShape)
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) activeColor else colors.textPrimary,
            style = LabelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun BandTinyButton(
    label: String,
    onClick: () -> Unit,
    width: Dp,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .size(width = width, height = 32.dp)
                .clip(TinyButtonShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, TinyButtonShape)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = colors.textSecondary, style = CaptionSmall, maxLines = 1)
    }
}
