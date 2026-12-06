package com.jujidaw.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val SelectorShape = RoundedCornerShape(RadiusSm)
private val DRAG_STEP_DP = 28.dp

/**
 * Stepped Deep Soot selector for enumerated synthesis parameters (`WAVE`, `CHIP`, `MODE`, `REG`, `ROTR`).
 *
 * Supports previous/next button taps (`>= 44.dp` targets) and horizontal scrub across the value well.
 */
@Composable
fun SootEnumSelector(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = SootTheme.colors
    val safeIndex = if (options.isEmpty()) 0 else selectedIndex.coerceIn(0, options.lastIndex)
    val currentText = options.getOrElse(safeIndex) { "—" }
    val canStep = enabled && options.size > 1

    val latestIndex by rememberUpdatedState(safeIndex)
    val latestCount by rememberUpdatedState(options.size)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val stepPx = with(LocalDensity.current) { DRAG_STEP_DP.toPx() }

    Column(
        modifier =
            modifier.semantics {
                contentDescription = label
                stateDescription = currentText
                if (!enabled) disabled()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(SelectorShape)
                    .background(if (enabled) colors.soot0 else colors.soot1)
                    .border(BorderHairline, colors.hairline, SelectorShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clickable(
                            enabled = canStep,
                            role = Role.Button,
                            onClickLabel = "Previous $label",
                            onClick = {
                                val prev = if (safeIndex > 0) safeIndex - 1 else options.lastIndex
                                onSelect(prev)
                            },
                        )
                        .semantics { contentDescription = "Previous $label" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChevronLeft,
                    contentDescription = null,
                    tint = if (canStep) colors.textSecondary else colors.textDisabled,
                    modifier = Modifier.size(18.dp),
                )
            }

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .then(
                            if (canStep) {
                                Modifier.pointerInput(stepPx) {
                                    var accum = 0f
                                    var dragIndex = 0
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            accum = 0f
                                            dragIndex = latestIndex
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            accum += dragAmount
                                            val steps = (accum / stepPx).toInt()
                                            if (steps != 0 && latestCount > 1) {
                                                accum -= steps * stepPx
                                                val next = (dragIndex + steps).coerceIn(0, latestCount - 1)
                                                if (next != dragIndex) {
                                                    dragIndex = next
                                                    latestOnSelect(next)
                                                }
                                            }
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = Spacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currentText,
                    style = MonoMedium,
                    color = if (enabled) colors.amber else colors.textDisabled,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clickable(
                            enabled = canStep,
                            role = Role.Button,
                            onClickLabel = "Next $label",
                            onClick = {
                                val next = if (safeIndex < options.lastIndex) safeIndex + 1 else 0
                                onSelect(next)
                            },
                        )
                        .semantics { contentDescription = "Next $label" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = if (canStep) colors.textSecondary else colors.textDisabled,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Text(
            text = label,
            style = LabelSmall,
            color = if (enabled) colors.textSecondary else colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
