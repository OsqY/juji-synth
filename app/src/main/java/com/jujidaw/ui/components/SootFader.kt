package com.jujidaw.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import kotlin.math.max
import kotlin.math.roundToInt

enum class SootFaderOrientation {
    Vertical,
    Horizontal,
}

private const val DEFAULT_UNITY_NORMALIZED = 5f / 6f
private const val METER_WARN_THRESHOLD = 0.78f
private const val METER_CLIP_THRESHOLD = 0.94f
private val FADER_CAP_LENGTH = 14.dp
private val FADER_CAP_BREADTH = 24.dp
private val FADER_END_MARGIN = 2.dp
private val FADER_TOTAL_INSET = FADER_CAP_LENGTH + FADER_END_MARGIN * 2 // 18.dp total (9.dp each end)
private val FADER_MIN_TRACK_LENGTH = 140.dp
private val FADER_DEFAULT_TRACK_LENGTH = 160.dp

/**
 * Custom studio fader with an integrated draw-phase hairline peak meter.
 *
 * `[peakLevel]` is invoked strictly inside the Canvas draw pass so 60fps audio meter
 * updates redraw cleanly without triggering Compose recomposition. Automatically expands
 * to fill bounded caller constraints (e.g. `Modifier.height(...)` / `fillMaxHeight()`) and
 * falls back to `[trackLength]` inside unbounded scroll containers.
 */
@Composable
fun SootFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float = DEFAULT_UNITY_NORMALIZED,
    peakLevel: () -> Float = { 0f },
    orientation: SootFaderOrientation = SootFaderOrientation.Vertical,
    trackLength: Dp = FADER_DEFAULT_TRACK_LENGTH,
    label: String? = null,
    valueText: String? = null,
    accentColor: Color = SootTheme.colors.amber,
    enabled: Boolean = true,
    onDragEnd: () -> Unit = {},
    showBuiltInMeter: Boolean = true,
    accessibilityLabel: String? = null,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val totalInsetPx = with(density) { FADER_TOTAL_INSET.toPx() }
    val capBorderStroke = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }

    val clampedValue = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    val safeDefault = if (defaultValue.isFinite()) defaultValue.coerceIn(0f, 1f) else DEFAULT_UNITY_NORMALIZED
    val formattedState = valueText ?: "${(clampedValue * 100f).roundToInt()}%"

    val latestValue by rememberUpdatedState(clampedValue)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestDefault by rememberUpdatedState(safeDefault)
    val latestOrientation by rememberUpdatedState(orientation)
    var canvasAxisPx by remember { mutableFloatStateOf(160f) }
    var trackSpanPx by remember { mutableFloatStateOf(160f) }

    val effectiveDefaultLength = trackLength.coerceAtLeast(FADER_MIN_TRACK_LENGTH)

    Layout(
        modifier =
            modifier.semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel ?: label ?: "Fader"
                stateDescription = formattedState
                progressBarRangeInfo = ProgressBarRangeInfo(clampedValue, 0f..1f)
                if (!enabled) disabled()
            },
        content = {
            Canvas(
                modifier =
                    Modifier
                        .onSizeChanged { measured ->
                            val axisPx =
                                if (orientation == SootFaderOrientation.Vertical) {
                                    measured.height.toFloat()
                                } else {
                                    measured.width.toFloat()
                                }
                            canvasAxisPx = axisPx
                            trackSpanPx = (axisPx - totalInsetPx).coerceAtLeast(1f)
                        }
                        .then(
                            if (enabled) {
                                Modifier
                                    .pointerInput(Unit) {
                                        val tapSlop = viewConfiguration.touchSlop
                                        val doubleTapSlop = tapSlop * 2f
                                        val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
                                        var lastTapUptime = -1L
                                        var lastTapPos = Offset.Zero
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = true)
                                            val startPos = down.position
                                            var cancelled = false
                                            var upPos = startPos
                                            var upTime = down.uptimeMillis
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                if (change == null) {
                                                    cancelled = true
                                                    break
                                                }
                                                if (change.isConsumed || (change.position - startPos).getDistance() > tapSlop) {
                                                    cancelled = true
                                                    break
                                                }
                                                if (!change.pressed) {
                                                    upPos = change.position
                                                    upTime = change.uptimeMillis
                                                    break
                                                }
                                            }
                                            if (!cancelled) {
                                                val isDoubleTap =
                                                    lastTapUptime >= 0L &&
                                                        (upTime - lastTapUptime) <= doubleTapTimeout &&
                                                        (upPos - lastTapPos).getDistance() <= doubleTapSlop
                                                if (isDoubleTap) {
                                                    lastTapUptime = -1L
                                                    latestOnValueChange(latestDefault)
                                                    latestOnDragEnd()
                                                } else {
                                                    lastTapUptime = upTime
                                                    lastTapPos = upPos
                                                    val isVertical = latestOrientation == SootFaderOrientation.Vertical
                                                    val pos = if (isVertical) upPos.y else upPos.x
                                                    latestOnValueChange(
                                                        faderValueFromTap(
                                                            positionPx = pos,
                                                            totalLengthPx = canvasAxisPx,
                                                            insetPx = totalInsetPx / 2f,
                                                            vertical = isVertical,
                                                        ),
                                                    )
                                                    latestOnDragEnd()
                                                }
                                            }
                                        }
                                    }
                                    .pointerInput(orientation) {
                                        var dragAccumulator = 0f
                                        var isDragging = false
                                        try {
                                            if (orientation == SootFaderOrientation.Vertical) {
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
                                                        val updated = applyDialDrag(dragAccumulator, dragAmount, trackSpanPx)
                                                        dragAccumulator = updated
                                                        latestOnValueChange(updated)
                                                    },
                                                )
                                            } else {
                                                detectHorizontalDragGestures(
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
                                                    onHorizontalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        val updated =
                                                            applyHorizontalDrag(dragAccumulator, dragAmount, trackSpanPx)
                                                        dragAccumulator = updated
                                                        latestOnValueChange(updated)
                                                    },
                                                )
                                            }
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
                val peak = meterFillFraction(peakLevel())
                val meterColor =
                    when {
                        peak >= METER_CLIP_THRESHOLD -> colors.stateRecord
                        peak >= METER_WARN_THRESHOLD -> colors.amber
                        else -> colors.statePlay
                    }

                val capLengthPx = FADER_CAP_LENGTH.toPx()
                val capBreadthPx = FADER_CAP_BREADTH.toPx()
                val paddingPx = capLengthPx / 2f + FADER_END_MARGIN.toPx()
                val slotThickness = 4.dp.toPx()
                val meterThickness = 3.dp.toPx()

                if (orientation == SootFaderOrientation.Vertical) {
                    val usableHeight = (size.height - paddingPx * 2f).coerceAtLeast(1f)
                    val slotCenterX =
                        if (showBuiltInMeter) {
                            size.width / 2f - 3.dp.toPx()
                        } else {
                            size.width / 2f
                        }
                    val meterLeft = slotCenterX + slotThickness / 2f + 4.dp.toPx()

                    drawRoundRect(
                        color = colors.soot0,
                        topLeft = Offset(slotCenterX - slotThickness / 2f, paddingPx),
                        size = Size(slotThickness, usableHeight),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )

                    val unityY = paddingPx + (1f - safeDefault) * usableHeight
                    drawLine(
                        color = colors.hairline,
                        start = Offset(slotCenterX - 9.dp.toPx(), unityY),
                        end = Offset(slotCenterX - slotThickness / 2f - 2.dp.toPx(), unityY),
                        strokeWidth = 1.dp.toPx(),
                    )

                    val capCenterY = paddingPx + (1f - clampedValue) * usableHeight
                    val fillHeight = (paddingPx + usableHeight - capCenterY).coerceAtLeast(0f)
                    if (fillHeight > 0.5f) {
                        drawRoundRect(
                            color = if (enabled) accentColor.copy(alpha = 0.7f) else colors.textDisabled,
                            topLeft = Offset(slotCenterX - slotThickness / 2f, capCenterY),
                            size = Size(slotThickness, fillHeight),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                    }

                    if (showBuiltInMeter) {
                        drawRoundRect(
                            color = colors.soot0,
                            topLeft = Offset(meterLeft, paddingPx),
                            size = Size(meterThickness, usableHeight),
                            cornerRadius = CornerRadius(1.5.dp.toPx()),
                        )
                        if (peak > 0.005f) {
                            val meterHeight = peak * usableHeight
                            drawRoundRect(
                                color = meterColor,
                                topLeft = Offset(meterLeft, paddingPx + usableHeight - meterHeight),
                                size = Size(meterThickness, meterHeight),
                                cornerRadius = CornerRadius(1.5.dp.toPx()),
                            )
                        }
                    }

                    val capTopLeft = Offset(slotCenterX - capBreadthPx / 2f, capCenterY - capLengthPx / 2f)
                    drawRoundRect(
                        color = if (enabled) colors.soot3 else colors.soot2,
                        topLeft = capTopLeft,
                        size = Size(capBreadthPx, capLengthPx),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = colors.hairline,
                        topLeft = capTopLeft,
                        size = Size(capBreadthPx, capLengthPx),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                        style = capBorderStroke,
                    )
                    drawLine(
                        color = if (enabled) accentColor else colors.textDisabled,
                        start = Offset(capTopLeft.x + 4.dp.toPx(), capCenterY),
                        end = Offset(capTopLeft.x + capBreadthPx - 4.dp.toPx(), capCenterY),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                } else {
                    val usableWidth = (size.width - paddingPx * 2f).coerceAtLeast(1f)
                    val slotCenterY = size.height / 2f - 3.dp.toPx()
                    val meterTop = slotCenterY + slotThickness / 2f + 4.dp.toPx()

                    drawRoundRect(
                        color = colors.soot0,
                        topLeft = Offset(paddingPx, slotCenterY - slotThickness / 2f),
                        size = Size(usableWidth, slotThickness),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )

                    val unityX = paddingPx + safeDefault * usableWidth
                    drawLine(
                        color = colors.hairline,
                        start = Offset(unityX, slotCenterY - 9.dp.toPx()),
                        end = Offset(unityX, slotCenterY - slotThickness / 2f - 2.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )

                    val capCenterX = paddingPx + clampedValue * usableWidth
                    val fillWidth = (capCenterX - paddingPx).coerceAtLeast(0f)
                    if (fillWidth > 0.5f) {
                        drawRoundRect(
                            color = if (enabled) accentColor.copy(alpha = 0.7f) else colors.textDisabled,
                            topLeft = Offset(paddingPx, slotCenterY - slotThickness / 2f),
                            size = Size(fillWidth, slotThickness),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                    }

                    drawRoundRect(
                        color = colors.soot0,
                        topLeft = Offset(paddingPx, meterTop),
                        size = Size(usableWidth, meterThickness),
                        cornerRadius = CornerRadius(1.5.dp.toPx()),
                    )
                    if (peak > 0.005f) {
                        drawRoundRect(
                            color = meterColor,
                            topLeft = Offset(paddingPx, meterTop),
                            size = Size(peak * usableWidth, meterThickness),
                            cornerRadius = CornerRadius(1.5.dp.toPx()),
                        )
                    }

                    val capTopLeft = Offset(capCenterX - capLengthPx / 2f, slotCenterY - capBreadthPx / 2f)
                    drawRoundRect(
                        color = if (enabled) colors.soot3 else colors.soot2,
                        topLeft = capTopLeft,
                        size = Size(capLengthPx, capBreadthPx),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = colors.hairline,
                        topLeft = capTopLeft,
                        size = Size(capLengthPx, capBreadthPx),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                        style = capBorderStroke,
                    )
                    drawLine(
                        color = if (enabled) accentColor else colors.textDisabled,
                        start = Offset(capCenterX, capTopLeft.y + 4.dp.toPx()),
                        end = Offset(capCenterX, capTopLeft.y + capBreadthPx - 4.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
            }

            if (valueText != null) {
                Text(
                    text = valueText,
                    style = MonoMedium,
                    color = if (enabled) colors.textPrimary else colors.textDisabled,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (label != null) {
                Text(
                    text = label,
                    style = LabelSmall,
                    color = if (enabled) colors.textSecondary else colors.textDisabled,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) { measurables, constraints ->
        val gapPx = Spacing.xs.roundToPx()
        val touchMinPx = TouchTargetMin.roundToPx()
        val defaultLengthPx = effectiveDefaultLength.roundToPx()

        val looseChildConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val textPlaceables = measurables.drop(1).map { it.measure(looseChildConstraints) }
        val textTotalHeight =
            if (textPlaceables.isEmpty()) {
                0
            } else {
                textPlaceables.sumOf { it.height } + gapPx * textPlaceables.size
            }

        val canvasPlaceable =
            if (orientation == SootFaderOrientation.Vertical) {
                val maxAvailableH =
                    if (constraints.hasBoundedHeight) {
                        (constraints.maxHeight - textTotalHeight).coerceAtLeast(0)
                    } else {
                        Int.MAX_VALUE
                    }
                val desiredH =
                    if (constraints.minHeight > 0) {
                        (constraints.minHeight - textTotalHeight).coerceAtLeast(0)
                    } else {
                        defaultLengthPx
                    }
                val targetHeight = desiredH.coerceAtMost(maxAvailableH)
                val targetWidth =
                    if (constraints.minWidth > 0) {
                        constraints.minWidth.coerceAtMost(constraints.maxWidth)
                    } else {
                        touchMinPx.coerceAtMost(constraints.maxWidth)
                    }
                measurables.first().measure(Constraints.fixed(targetWidth, targetHeight))
            } else {
                val maxAvailableW =
                    if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
                val desiredW =
                    if (constraints.minWidth > 0) constraints.minWidth else defaultLengthPx
                val targetWidth = desiredW.coerceAtMost(maxAvailableW)
                val maxAvailableH =
                    if (constraints.hasBoundedHeight) {
                        (constraints.maxHeight - textTotalHeight).coerceAtLeast(0)
                    } else {
                        Int.MAX_VALUE
                    }
                val targetHeight = touchMinPx.coerceAtMost(maxAvailableH)
                measurables.first().measure(Constraints.fixed(targetWidth, targetHeight))
            }

        val contentWidth = max(canvasPlaceable.width, textPlaceables.maxOfOrNull { it.width } ?: 0)
        val layoutWidth = contentWidth.coerceIn(constraints.minWidth, constraints.maxWidth)
        val contentHeight = canvasPlaceable.height + textTotalHeight
        val layoutHeight = contentHeight.coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(layoutWidth, layoutHeight) {
            var y = 0
            canvasPlaceable.placeRelative(x = (layoutWidth - canvasPlaceable.width) / 2, y = y)
            y += canvasPlaceable.height
            textPlaceables.forEach { placeable ->
                y += gapPx
                placeable.placeRelative(x = (layoutWidth - placeable.width) / 2, y = y)
                y += placeable.height
            }
        }
    }
}
