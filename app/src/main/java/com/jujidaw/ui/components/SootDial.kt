package com.jujidaw.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.KnobDefaultSize
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DIAL_START_ANGLE_DEG = 135f
private const val DIAL_SWEEP_ANGLE_DEG = 270f
private val DIAL_DRAG_SPAN_DP = 160.dp

/**
 * Custom Ableton/Soot-inspired 270° vector rotary dial.
 *
 * Supports vertical drag to adjust `[value]` (normalized `0f..1f`) and double-tap
 * to reset to `[defaultValue]`. Enforces a minimum `44.dp` interactive touch surface
 * and exposes full accessibility progress semantics.
 */
@Composable
fun SootDial(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    valueText: String? = null,
    defaultValue: Float = 0.5f,
    size: Dp = KnobDefaultSize,
    accentColor: Color = SootTheme.colors.amber,
    enabled: Boolean = true,
    isMidiLearning: Boolean = false,
    onDragEnd: () -> Unit = {},
) {
    val colors = SootTheme.colors
    val clampedValue = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    val safeDefault = if (defaultValue.isFinite()) defaultValue.coerceIn(0f, 1f) else 0.5f
    val formattedValue = valueText ?: "${(clampedValue * 100f).roundToInt()}%"
    val dialSize = size.coerceAtLeast(TouchTargetMin)
    val density = LocalDensity.current
    val dragSpanPx = with(density) { DIAL_DRAG_SPAN_DP.toPx() }
    val arcStroke = remember(density) { Stroke(width = with(density) { 2.5.dp.toPx() }, cap = StrokeCap.Round) }
    val ringStrokeNormal = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }
    val ringStrokeLearn = remember(density) { Stroke(width = with(density) { 1.5.dp.toPx() }) }

    val latestValue by rememberUpdatedState(clampedValue)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestDefault by rememberUpdatedState(safeDefault)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    Column(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    stateDescription = formattedValue
                    progressBarRangeInfo = ProgressBarRangeInfo(clampedValue, 0f..1f)
                    if (!enabled) disabled()
                },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Canvas(
            modifier =
                Modifier
                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                    .size(dialSize)
                    .then(
                        if (enabled) {
                            Modifier
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            latestOnValueChange(latestDefault)
                                            latestOnDragEnd()
                                        },
                                    )
                                }
                                .pointerInput(dragSpanPx) {
                                    var dragAccumulator = 0f
                                    var isDragging = false
                                    try {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                isDragging = true
                                                dragAccumulator = latestValue
                                            },
                                            onDragEnd = {
                                                if (isDragging) {
                                                    isDragging = false
                                                    latestOnDragEnd()
                                                }
                                            },
                                            onDragCancel = {
                                                if (isDragging) {
                                                    isDragging = false
                                                    latestOnDragEnd()
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                val updated = applyDialDrag(dragAccumulator, dragAmount, dragSpanPx)
                                                dragAccumulator = updated
                                                latestOnValueChange(updated)
                                            },
                                        )
                                    } finally {
                                        if (isDragging) {
                                            isDragging = false
                                            latestOnDragEnd()
                                        }
                                    }
                                }
                        } else {
                            Modifier
                        },
                    ),
        ) {
            val strokeWidth = arcStroke.width
            val inset = strokeWidth + 2.dp.toPx()
            val arcDiameter = (this.size.minDimension - inset * 2f).coerceAtLeast(4f)
            val topLeft = Offset((this.size.width - arcDiameter) / 2f, (this.size.height - arcDiameter) / 2f)
            val arcSize = Size(arcDiameter, arcDiameter)
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = arcDiameter / 2f

            // Matte recessed dial body
            drawCircle(
                color = if (enabled) colors.soot2 else colors.soot1,
                radius = (radius - strokeWidth * 1.15f).coerceAtLeast(2f),
                center = center,
            )
            drawCircle(
                color = if (isMidiLearning) colors.midiLearn else colors.hairline,
                radius = (radius - strokeWidth * 1.15f).coerceAtLeast(2f),
                center = center,
                style = if (isMidiLearning) ringStrokeLearn else ringStrokeNormal,
            )

            // Recessed 270° background track
            drawArc(
                color = colors.hairline,
                startAngle = DIAL_START_ANGLE_DEG,
                sweepAngle = DIAL_SWEEP_ANGLE_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = arcStroke,
            )

            // Active value arc
            val sweep = clampedValue * DIAL_SWEEP_ANGLE_DEG
            if (sweep > 0.5f) {
                drawArc(
                    color = if (enabled) accentColor else colors.textDisabled,
                    startAngle = DIAL_START_ANGLE_DEG,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = arcStroke,
                )
            }

            // Crisp radial pointer needle
            val angleRad = ((DIAL_START_ANGLE_DEG + sweep) * PI / 180.0)
            val innerLen = (radius * 0.28f)
            val outerLen = (radius - strokeWidth * 1.55f).coerceAtLeast(innerLen + 2f)
            val startOffset =
                Offset(
                    x = center.x + (cos(angleRad) * innerLen).toFloat(),
                    y = center.y + (sin(angleRad) * innerLen).toFloat(),
                )
            val endOffset =
                Offset(
                    x = center.x + (cos(angleRad) * outerLen).toFloat(),
                    y = center.y + (sin(angleRad) * outerLen).toFloat(),
                )
            drawLine(
                color = if (enabled) colors.textPrimary else colors.textDisabled,
                start = startOffset,
                end = endOffset,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        Text(
            text = label,
            style = LabelSmall,
            color = if (enabled) colors.textSecondary else colors.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (valueText != null) {
            Text(
                text = valueText,
                style = MonoMedium,
                color = if (enabled) colors.textPrimary else colors.textDisabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
