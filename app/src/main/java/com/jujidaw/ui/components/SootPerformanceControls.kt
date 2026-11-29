package com.jujidaw.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderFocus
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.PadMinSize
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.RadiusXs
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.StepCellSize
import com.jujidaw.ui.theme.TouchTargetMin

private val PadShape = RoundedCornerShape(RadiusSm)
private val StepShape = RoundedCornerShape(RadiusXs)
private const val ACCESSIBLE_PAD_VELOCITY = 0.85f

/**
 * Low-latency performance drum/sample pad built on raw pointer down/up events.
 *
 * Emits MIDI-style velocity in `0.05f..1f` derived from vertical hit position via
 * [padVelocityFromY] and guarantees [onRelease] fires when the pointer lifts or cancels.
 */
@Composable
fun SootPad(
    label: String,
    accentColor: Color,
    isPressed: Boolean,
    onPress: (velocity: Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    isSelected: Boolean = false,
) {
    val colors = SootTheme.colors
    val latestOnPress by rememberUpdatedState(onPress)
    val latestOnRelease by rememberUpdatedState(onRelease)

    val fillColor =
        when {
            isPressed -> accentColor.copy(alpha = 0.24f)
            isSelected -> colors.soot3
            else -> colors.soot2
        }
    val borderColor =
        when {
            isSelected -> colors.amber
            isPressed -> accentColor
            else -> accentColor.copy(alpha = 0.48f)
        }
    val borderWidth = if (isSelected || isPressed) BorderFocus else BorderHairline

    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = PadMinSize, minHeight = PadMinSize)
                .clip(PadShape)
                .background(fillColor)
                .border(borderWidth, borderColor, PadShape)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    role = Role.Button
                    selected = isSelected
                    stateDescription = if (isPressed) "Pressed" else "Idle"
                    onClick(label = "Trigger $label") {
                        latestOnPress(ACCESSIBLE_PAD_VELOCITY)
                        latestOnRelease()
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val velocity = padVelocityFromY(down.position.y, size.height.toFloat())
                        latestOnPress(velocity)
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            latestOnRelease()
                        }
                    }
                }
                .padding(Spacing.md),
    ) {
        // Subtle geometric bank/role indicator dot in top-end corner
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isPressed) colors.textPrimary else accentColor),
        )

        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                text = label,
                style = LabelSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sublabel != null) {
                Text(
                    text = sublabel,
                    style = CaptionSmall,
                    color = if (isPressed) colors.textPrimary.copy(alpha = 0.85f) else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Tight step-sequencer cell with beat-group shading, draw-phase velocity bar,
 * and live playhead highlight.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SootStepCell(
    active: Boolean,
    isCurrentStep: Boolean,
    accentColor: Color,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    velocity: Float = 0.8f,
    isBeatStart: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val clampedVelocity = if (velocity.isFinite()) velocity.coerceIn(0.15f, 1f) else 0.8f
    val baseFill = if (isBeatStart) colors.soot2 else colors.soot1
    val borderColor =
        when {
            isCurrentStep -> colors.amber
            active -> accentColor.copy(alpha = 0.75f)
            else -> colors.hairlineSubtle
        }
    val borderWidth = if (isCurrentStep) BorderFocus else BorderHairline
    val minCellSize = StepCellSize.coerceAtLeast(TouchTargetMin)

    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = minCellSize, minHeight = minCellSize)
                .clip(StepShape)
                .background(baseFill)
                .drawBehind {
                    if (active) {
                        val inset = 3.dp.toPx()
                        val usableWidth = (size.width - inset * 2f).coerceAtLeast(1f)
                        val usableHeight = (size.height - inset * 2f).coerceAtLeast(1f)
                        val barHeight = (usableHeight * clampedVelocity).coerceAtLeast(4.dp.toPx())
                        drawRoundRect(
                            color = accentColor.copy(alpha = if (isCurrentStep) 0.95f else 0.75f),
                            topLeft = Offset(inset, size.height - inset - barHeight),
                            size = Size(usableWidth, barHeight),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                    } else if (isCurrentStep) {
                        drawRect(color = colors.amberSubtle)
                    }
                }
                .border(borderWidth, borderColor, StepShape)
                .semantics {
                    stateDescription =
                        when {
                            active && isCurrentStep -> "Active, Playing"
                            active -> "Active"
                            isCurrentStep -> "Inactive, Playing"
                            else -> "Inactive"
                        }
                    if (onLongClick != null) {
                        toggleableState = ToggleableState(active)
                    }
                }
                .then(
                    if (onLongClick != null) {
                        Modifier.combinedClickable(
                            role = Role.Checkbox,
                            onClick = onToggle,
                            onLongClick = onLongClick,
                        )
                    } else {
                        Modifier.toggleable(
                            value = active,
                            role = Role.Checkbox,
                            onValueChange = { onToggle() },
                        )
                    },
                ),
    )
}
