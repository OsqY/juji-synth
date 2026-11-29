package com.jujidaw.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.model.Pattern
import com.jujidaw.ui.components.SootSegmentedControl
import com.jujidaw.ui.components.SootSlidePanel
import com.jujidaw.ui.theme.BorderFocus
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.PadBankA
import com.jujidaw.ui.theme.PadBankB
import com.jujidaw.ui.theme.PadMinSize
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.SootTrackHues
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val DrawerActionShape = RoundedCornerShape(RadiusSm)

/**
 * Slide-over Clip & Pattern Source Drawer for the Timeline (`SootSlidePanel`-backed).
 *
 * Isolates scrolling from the arrangement viewport and supports 1-tap pattern placement
 * at the playhead (committing as 1 atomic undoable transaction) or arming draw mode.
 */
@Composable
internal fun TimelineSourceDrawer(
    visible: Boolean,
    selectedTrack: Int,
    selectedPad: Int,
    selectedPatternId: Int,
    patterns: List<Pattern>,
    onSelectPadAndArmDraw: (Int) -> Unit,
    onSelectPatternAndArmDraw: (Int) -> Unit,
    onPlacePatternAtPlayhead: (Int) -> Unit,
    onPadPreviewStart: (Int) -> Unit,
    onPadPreviewEnd: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    var activeTab by rememberSaveable { mutableIntStateOf(0) }
    val tabLabels = remember { listOf("Pads", "Patterns") }
    val patternsById = remember(patterns) { patterns.associateBy { it.id } }

    SootSlidePanel(
        visible = visible,
        title = "Clips & Patterns",
        onDismiss = onDismiss,
        modifier =
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxHeight()
                .widthIn(max = 380.dp)
                .fillMaxWidth(0.88f),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("timeline-source-drawer"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SootSegmentedControl(
                options = tabLabels,
                selectedIndex = activeTab,
                onSelect = { activeTab = it },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("timeline-source-drawer-tabs"),
            )

            Text(
                text =
                    if (activeTab == 0) {
                        "Hold to preview • Tap to arm Draw Pad on Track ${selectedTrack + 1}"
                    } else {
                        "Place on Track ${selectedTrack + 1} at playhead, or arm Pattern Draw"
                    },
                style = CaptionSmall,
                color = colors.textSecondary,
            )

            if (activeTab == 0) {
                val padIndices = remember { (0 until 32).toList() }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("timeline-source-drawer-pads"),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    items(padIndices, key = { it }) { index ->
                        val isBankA = index < 16
                        val padLabel = if (isBankA) "A${index + 1}" else "B${index - 15}"
                        DrawerPadTile(
                            label = padLabel,
                            sublabel = if (isBankA) "Bank A" else "Bank B",
                            accentColor = if (isBankA) PadBankA else PadBankB,
                            isSelected = index == selectedPad,
                            onPreviewStart = { if (visible) onPadPreviewStart(index) },
                            onPreviewEnd = { onPadPreviewEnd(index) },
                            enabled = visible,
                            onClick = {
                                onSelectPadAndArmDraw(index)
                                onDismiss()
                            },
                            modifier = Modifier.testTag("timeline-drawer-pad-$padLabel"),
                        )
                    }
                }
            } else {
                val patternIds = remember { (0 until 16).toList() }
                LazyColumn(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("timeline-source-drawer-patterns"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    items(patternIds, key = { it }) { patternId ->
                        val pattern = patternsById[patternId]
                        val isSelected = patternId == selectedPatternId
                        val hue = SootTrackHues[patternId % SootTrackHues.size]
                        val patternTitle = pattern?.name?.takeIf { it.isNotBlank() } ?: "Pattern ${patternId + 1}"
                        val stepCount = pattern?.lengthSteps ?: 16
                        val noteCount = pattern?.notes?.size ?: 0

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(DrawerActionShape)
                                    .background(if (isSelected) colors.soot3 else colors.soot1)
                                    .border(
                                        BorderHairline,
                                        if (isSelected) colors.amber else colors.hairlineSubtle,
                                        DrawerActionShape,
                                    )
                                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(width = 6.dp, height = 28.dp)
                                        .clip(DrawerActionShape)
                                        .background(hue),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "P${patternId + 1} • $patternTitle",
                                    style = LabelSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$stepCount steps • $noteCount notes",
                                    style = CaptionSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                )
                            }

                            DrawerMiniAction(
                                label = "Draw",
                                accent = colors.textSecondary,
                                fill = colors.soot2,
                                textColor = colors.textPrimary,
                                enabled = visible,
                                onClick = {
                                    onSelectPatternAndArmDraw(patternId)
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("timeline-drawer-draw-pattern-$patternId"),
                            )
                            DrawerMiniAction(
                                label = "Place",
                                accent = colors.amber,
                                fill = colors.amber,
                                textColor = colors.onAmber,
                                enabled = visible,
                                onClick = {
                                    onPlacePatternAtPlayhead(patternId)
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("timeline-drawer-place-pattern-$patternId"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerPadTile(
    label: String,
    sublabel: String,
    accentColor: Color,
    isSelected: Boolean,
    enabled: Boolean,
    onPreviewStart: () -> Unit,
    onPreviewEnd: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val latestPreviewStart by rememberUpdatedState(onPreviewStart)
    val latestPreviewEnd by rememberUpdatedState(onPreviewEnd)

    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = PadMinSize, minHeight = PadMinSize)
                .clip(DrawerActionShape)
                .background(if (isSelected) colors.soot3 else colors.soot1)
                .border(
                    if (isSelected) BorderFocus else BorderHairline,
                    if (isSelected) colors.amber else accentColor.copy(alpha = 0.45f),
                    DrawerActionShape,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = "$label $sublabel"
                    selected = isSelected
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        latestPreviewStart()
                        try {
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.firstOrNull { it.id == down.id }?.pressed == true
                            } while (pressed)
                        } finally {
                            latestPreviewEnd()
                        }
                    }
                }
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(Spacing.sm),
    ) {
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor),
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = LabelSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sublabel,
                style = CaptionSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DrawerMiniAction(
    label: String,
    accent: Color,
    fill: Color,
    textColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(DrawerActionShape)
                .background(fill)
                .border(BorderHairline, accent, DrawerActionShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = LabelSmall, color = textColor, maxLines = 1)
    }
}
