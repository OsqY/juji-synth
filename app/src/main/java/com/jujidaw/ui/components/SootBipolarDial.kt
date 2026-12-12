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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val BIPOLAR_START_ANGLE_DEG = 135f
private const val BIPOLAR_SWEEP_ANGLE_DEG = 270f
private val BIPOLAR_DRAG_SPAN_DP = 160.dp

/**
 * Centre-detent 270° rotary dial for signed synthesis parameters (`INT2`, `INT3`, `SUB/BODY/TOP`, `FENV`).
 *
 * The active arc fills outward from [centerValue] (typically `0.5f`, 12-o'clock) rather than from the
 * left stop. Supports vertical drag and double-tap reset to [defaultValue].
 */
@Composable
fun SootBipolarDial(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    valueText: String? = null,
    centerValue: Float = 0.5f,
    defaultValue: Float = centerValue,
    size: Dp = KnobDefaultSize,
    accentColor: Color = SootTheme.colors.amber,
    enabled: Boolean = true,
    isMidiLearning: Boolean = false,
    onDragEnd: () -> Unit = {},
) {
    val colors = SootTheme.colors
    val safeCenter = if (centerValue.isFinite()) centerValue.coerceIn(0f, 1f) else 0.5f
    val clampedValue = if (value.isFinite()) value.coerceIn(0f, 1f) else safeCenter
    val safeDefault = if (defaultValue.isFinite()) defaultValue.coerceIn(0f, 1f) else safeCenter
    val formattedValue =
        valueText ?: run {
            val delta = clampedValue - safeCenter
            val denom =
                if (delta >= 0f) {
                    (1f - safeCenter).coerceAtLeast(1e-4f)
                } else {
                    safeCenter.coerceAtLeast(1e-4f)
                }
            val pct = ((delta / denom) * 100f).roundToInt().coerceIn(-100, 100)
            if (pct > 0) "+$pct%" else "$pct%"
        }
    val dialSize = size.coerceAtLeast(TouchTargetMin)
    val density = LocalDensity.current
    val dragSpanPx = with(density) { BIPOLAR_DRAG_SPAN_DP.toPx() }
    val arcStroke = remember(density) { Stroke(width = with(density) { 2.5.dp.toPx() }, cap = StrokeCap.Round) }
    val ringStrokeNormal = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }
    val ringStrokeLearn = remember(density) { Stroke(width = with(density) { 1.5.dp.toPx() }) }

    val latestValue by rememberUpdatedState(clampedValue)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestDefault by rememberUpdatedState(safeDefault)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    Column(
        modifier =
            modifier.semantics(mergeDescendants = true) {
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

            // Matte dial body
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

            // Recessed 270° track
            drawArc(
                color = colors.hairline,
                startAngle = BIPOLAR_START_ANGLE_DEG,
                sweepAngle = BIPOLAR_SWEEP_ANGLE_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = arcStroke,
            )

            // Centre detent tick mark
            val centerAngleDeg = BIPOLAR_START_ANGLE_DEG + safeCenter * BIPOLAR_SWEEP_ANGLE_DEG
            val detentRad = centerAngleDeg * PI / 180.0
            val detentInner = radius - strokeWidth * 0.6f
            val detentOuter = radius + strokeWidth * 0.8f
            drawLine(
                color = colors.textSecondary,
                start = Offset(
                    center.x + (cos(detentRad) * detentInner).toFloat(),
                    center.y + (sin(detentRad) * detentInner).toFloat(),
                ),
                end = Offset(
                    center.x + (cos(detentRad) * detentOuter).toFloat(),
                    center.y + (sin(detentRad) * detentOuter).toFloat(),
                ),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // Bipolar active arc from centre to value
            val sweepFromCenter = (clampedValue - safeCenter) * BIPOLAR_SWEEP_ANGLE_DEG
            if (abs(sweepFromCenter) > 0.5f) {
                drawArc(
                    color = if (enabled) accentColor else colors.textDisabled,
                    startAngle = centerAngleDeg,
                    sweepAngle = sweepFromCenter,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = arcStroke,
                )
            }

            // Crisp pointer needle
            val needleAngleRad = (BIPOLAR_START_ANGLE_DEG + clampedValue * BIPOLAR_SWEEP_ANGLE_DEG) * PI / 180.0
            val innerLen = radius * 0.28f
            val outerLen = (radius - strokeWidth * 1.55f).coerceAtLeast(innerLen + 2f)
            drawLine(
                color = if (enabled) colors.textPrimary else colors.textDisabled,
                start = Offset(
                    center.x + (cos(needleAngleRad) * innerLen).toFloat(),
                    center.y + (sin(needleAngleRad) * innerLen).toFloat(),
                ),
                end = Offset(
                    center.x + (cos(needleAngleRad) * outerLen).toFloat(),
                    center.y + (sin(needleAngleRad) * outerLen).toFloat(),
                ),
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
