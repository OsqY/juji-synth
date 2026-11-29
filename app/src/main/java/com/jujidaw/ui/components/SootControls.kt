package com.jujidaw.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import kotlin.math.abs
import kotlin.math.truncate

enum class SootToggleRole {
    Default,
    Play,
    Record,
    Solo,
    Mute,
}

private val ControlShapeSm = RoundedCornerShape(RadiusSm)

/**
 * Flat studio toggle button with semantic functional roles, WCAG AA foreground
 * contrast (including [leadingIcon] via [LocalContentColor]), and ≥44dp touch target.
 */
@Composable
fun SootToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    role: SootToggleRole = SootToggleRole.Default,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val activeAccent: Color =
        when (role) {
            SootToggleRole.Default -> colors.amber
            SootToggleRole.Play -> colors.statePlay
            SootToggleRole.Record -> colors.stateRecord
            SootToggleRole.Solo -> colors.stateSolo
            SootToggleRole.Mute -> colors.stateMute
        }
    val activeForeground: Color =
        when (role) {
            SootToggleRole.Default -> colors.onAmber
            SootToggleRole.Play -> colors.onStatePlay
            SootToggleRole.Record -> colors.onStateRecord
            SootToggleRole.Solo -> colors.onStateSolo
            SootToggleRole.Mute -> colors.textPrimary
        }

    val containerColor =
        when {
            !enabled -> colors.soot1
            checked -> activeAccent
            else -> colors.soot2
        }
    val borderColor =
        when {
            !enabled -> colors.hairlineSubtle
            checked -> activeAccent
            else -> colors.hairline
        }
    val textColor =
        when {
            !enabled -> colors.textDisabled
            checked -> activeForeground
            else -> colors.textPrimary
        }

    Row(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ControlShapeSm)
                .background(containerColor)
                .border(BorderHairline, borderColor, ControlShapeSm)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(
                text = label,
                style = LabelSmall,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Crisp 1dp hairline segmented selector with warm amber active indicator bar.
 * Gracefully handles empty option lists and out-of-range `[selectedIndex]`.
 */
@Composable
fun SootSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    val colors = SootTheme.colors

    Row(
        modifier =
            modifier
                .height(IntrinsicSize.Min)
                .clip(ControlShapeSm)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, ControlShapeSm)
                .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = index == selectedIndex
            if (index > 0) {
                Box(
                    modifier =
                        Modifier
                            .width(BorderHairline)
                            .fillMaxHeight()
                            .background(colors.hairline),
                )
            }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .background(if (isSelected && enabled) colors.soot3 else Color.Transparent)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = LabelSmall,
                    color =
                        when {
                            !enabled -> colors.textDisabled
                            isSelected -> colors.textPrimary
                            else -> colors.textSecondary
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                )
                if (isSelected) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (enabled) colors.amber else colors.textDisabled),
                    )
                }
            }
        }
    }
}

/**
 * Compact monospace tap/drag numeric scrubber (e.g., BPM, bar count, transpose).
 * Accumulates vertical pointer motion smoothly across frames so fine drags never stall.
 */
@Composable
fun SootValueScrubber(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    valueFormatter: (Float) -> String,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    pixelsPerStep: Float = with(LocalDensity.current) { 6.dp.toPx() },
    enabled: Boolean = true,
) {
    val colors = SootTheme.colors
    val min = valueRange.start
    val max = valueRange.endInclusive
    val validRange = min.isFinite() && max.isFinite() && min <= max
    val clamped =
        when {
            validRange && value.isFinite() -> value.coerceIn(min, max)
            validRange -> min
            value.isFinite() -> value
            else -> 0f
        }
    val formatted = valueFormatter(clamped)

    val latestValue by rememberUpdatedState(clamped)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestDefault by rememberUpdatedState(defaultValue)

    Column(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ControlShapeSm)
                .background(if (enabled) colors.soot2 else colors.soot1)
                .border(BorderHairline, if (enabled) colors.hairline else colors.hairlineSubtle, ControlShapeSm)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    stateDescription = formatted
                    if (!enabled) disabled()
                }
                .then(
                    if (enabled && validRange) {
                        Modifier
                            .pointerInput(min, max) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        val reset = latestDefault
                                        if (reset != null && reset.isFinite()) {
                                            latestOnValueChange(reset.coerceIn(min, max))
                                        }
                                    },
                                )
                            }
                            .pointerInput(min, max, step, pixelsPerStep) {
                                var currentDragValue = 0f
                                var residualDeltaY = 0f
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        currentDragValue = latestValue
                                        residualDeltaY = 0f
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        if (!pixelsPerStep.isFinite() || pixelsPerStep <= 0f || !dragAmount.isFinite()) {
                                            return@detectVerticalDragGestures
                                        }
                                        residualDeltaY += dragAmount
                                        if (abs(residualDeltaY) >= pixelsPerStep) {
                                            val wholeSteps = truncate(residualDeltaY / pixelsPerStep)
                                            val consumedPx = wholeSteps * pixelsPerStep
                                            residualDeltaY -= consumedPx
                                            val updated =
                                                applyScrubberDrag(
                                                    current = currentDragValue,
                                                    deltaY = consumedPx,
                                                    min = min,
                                                    max = max,
                                                    step = step,
                                                    pixelsPerStep = pixelsPerStep,
                                                )
                                            if (updated != currentDragValue) {
                                                currentDragValue = updated
                                                latestOnValueChange(updated)
                                            }
                                        }
                                    },
                                )
                            }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = LabelSmall,
            color = if (enabled) colors.textSecondary else colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatted,
            style = MonoMedium,
            color = if (enabled) colors.textPrimary else colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
