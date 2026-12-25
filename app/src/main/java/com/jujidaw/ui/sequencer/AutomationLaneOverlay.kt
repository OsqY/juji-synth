package com.jujidaw.ui.sequencer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jujidaw.project.AutomationPoint
import com.jujidaw.ui.theme.BgGunmetal
import com.jujidaw.ui.theme.BgPanel
import com.jujidaw.ui.theme.KnobAmber
import com.jujidaw.ui.theme.TextSecondary
import kotlin.math.abs

/** Height of one automated lane for a single parameter. */
private const val LANE_HEIGHT_DP = 48

internal fun automationPointFromTouch(
    touchX: Float,
    touchY: Float,
    widthPx: Float,
    heightPx: Float,
    numSteps: Int,
): AutomationPoint? {
    if (numSteps <= 0 || !widthPx.isFinite() || widthPx <= 0f || !heightPx.isFinite() || heightPx <= 0f) {
        return null
    }
    val stepWidth = widthPx / numSteps
    val col = (touchX / stepWidth).toInt().coerceIn(0, numSteps - 1)
    val value = ((heightPx - touchY) / heightPx).coerceIn(0f, 1f)
    return AutomationPoint(position = col.toLong(), value = value)
}

internal fun findNearestAutomationPointIndex(
    points: List<AutomationPoint>,
    touchX: Float,
    touchY: Float,
    widthPx: Float,
    heightPx: Float,
    numSteps: Int,
    hitRadiusPx: Float,
): Int {
    if (
        points.isEmpty() ||
        numSteps <= 0 ||
        !widthPx.isFinite() || widthPx <= 0f ||
        !heightPx.isFinite() || heightPx <= 0f ||
        !hitRadiusPx.isFinite() || hitRadiusPx <= 0f
    ) {
        return -1
    }
    var bestIdx = -1
    var bestDistSq = Float.POSITIVE_INFINITY
    for (i in points.indices) {
        val p = points[i]
        val px = (p.position.toFloat() / numSteps) * widthPx
        val py = (1f - p.value) * heightPx
        val dx = touchX - px
        val dy = touchY - py
        if (abs(dx) <= hitRadiusPx && abs(dy) <= hitRadiusPx) {
            val distSq = dx * dx + dy * dy
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestIdx = i
            }
        }
    }
    return bestIdx
}

internal fun upsertSortedAutomationPoint(
    points: List<AutomationPoint>,
    newPoint: AutomationPoint,
): List<AutomationPoint> {
    val updated = points.filterNot { it.position == newPoint.position }.toMutableList()
    updated.add(newPoint)
    updated.sortBy { it.position }
    return updated
}

/**
 * An automation lane overlay showing points and connecting lines for a set
 * of AutomationPoints. Supports:
 * - Tap on empty space → create/replace point at tapped position and value
 * - Tap or long-press existing point → delete it
 * - Drag existing point → move it (emits once on release, restores on cancel)
 */
@Composable
fun AutomationLaneOverlay(
    points: List<AutomationPoint>,
    onPointsChange: (List<AutomationPoint>) -> Unit,
    label: String = "",
    numSteps: Int = 64,
    modifier: Modifier = Modifier
) {
    val pointRadius = 6.dp
    val lineColor = KnobAmber.copy(alpha = 0.7f)
    val pointColor = KnobAmber
    val gridColor = BgPanel.copy(alpha = 0.4f)
    val bgColor = BgGunmetal

    val latestOnPointsChange by rememberUpdatedState(onPointsChange)
    val latestPoints by rememberUpdatedState(points)

    // Working copy for gesture edit
    val currentPoints = remember { mutableStateListOf<AutomationPoint>() }
    var draggedIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(points) {
        if (draggedIndex < 0) {
            currentPoints.clear()
            currentPoints.addAll(points)
        }
    }

    val laneDescription = if (label.isNotBlank()) "$label automation lane" else "Automation lane"

    Column(modifier = modifier.fillMaxWidth().height((LANE_HEIGHT_DP + 8).dp)) {
        // Lane header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp, bottom = 2.dp)
        ) {
            Text(
                label,
                color = TextSecondary,
                fontSize = 7.sp,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(LANE_HEIGHT_DP.dp)
                .background(bgColor)
                .padding(start = 44.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = laneDescription }
                    .pointerInput(numSteps) {
                        detectTapGestures(
                            onTap = { offset ->
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val hitIdx =
                                    findNearestAutomationPointIndex(
                                        points = currentPoints,
                                        touchX = offset.x,
                                        touchY = offset.y,
                                        widthPx = w,
                                        heightPx = h,
                                        numSteps = numSteps,
                                        hitRadiusPx = 12.dp.toPx(),
                                    )
                                if (hitIdx >= 0) {
                                    currentPoints.removeAt(hitIdx)
                                    latestOnPointsChange(currentPoints.toList())
                                } else {
                                    val newPoint =
                                        automationPointFromTouch(
                                            touchX = offset.x,
                                            touchY = offset.y,
                                            widthPx = w,
                                            heightPx = h,
                                            numSteps = numSteps,
                                        ) ?: return@detectTapGestures
                                    val sorted = upsertSortedAutomationPoint(currentPoints, newPoint)
                                    currentPoints.clear()
                                    currentPoints.addAll(sorted)
                                    latestOnPointsChange(sorted)
                                }
                            },
                            onLongPress = { offset ->
                                val hitIdx =
                                    findNearestAutomationPointIndex(
                                        points = currentPoints,
                                        touchX = offset.x,
                                        touchY = offset.y,
                                        widthPx = size.width.toFloat(),
                                        heightPx = size.height.toFloat(),
                                        numSteps = numSteps,
                                        hitRadiusPx = 12.dp.toPx(),
                                    )
                                if (hitIdx >= 0) {
                                    currentPoints.removeAt(hitIdx)
                                    latestOnPointsChange(currentPoints.toList())
                                }
                            },
                        )
                    }
                    .pointerInput(numSteps) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                draggedIndex =
                                    findNearestAutomationPointIndex(
                                        points = currentPoints,
                                        touchX = offset.x,
                                        touchY = offset.y,
                                        widthPx = size.width.toFloat(),
                                        heightPx = size.height.toFloat(),
                                        numSteps = numSteps,
                                        hitRadiusPx = 20.dp.toPx(),
                                    )
                            },
                            onDrag = { change, _ ->
                                val idx = draggedIndex
                                if (idx !in currentPoints.indices) return@detectDragGestures
                                change.consume()
                                val moved =
                                    automationPointFromTouch(
                                        touchX = change.position.x,
                                        touchY = change.position.y,
                                        widthPx = size.width.toFloat(),
                                        heightPx = size.height.toFloat(),
                                        numSteps = numSteps,
                                    ) ?: return@detectDragGestures
                                currentPoints[idx] = moved
                            },
                            onDragEnd = {
                                val idx = draggedIndex
                                draggedIndex = -1
                                if (idx in currentPoints.indices) {
                                    val sorted = currentPoints.sortedBy { it.position }
                                    currentPoints.clear()
                                    currentPoints.addAll(sorted)
                                    latestOnPointsChange(sorted)
                                }
                            },
                            onDragCancel = {
                                draggedIndex = -1
                                currentPoints.clear()
                                currentPoints.addAll(latestPoints)
                            },
                        )
                    }
            ) {
                val laneHeight = size.height

                // Horizontal guide lines at 0%, 25%, 50%, 75%, 100%
                for (pct in listOf(0.0f, 0.25f, 0.5f, 0.75f, 1.0f)) {
                    val y = laneHeight * (1f - pct)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }

                // Draw connection lines between points
                val sortedPoints = currentPoints.sortedBy { it.position }
                for (i in 0 until sortedPoints.size - 1) {
                    val p1 = sortedPoints[i]
                    val p2 = sortedPoints[i + 1]
                    val x1 = p1.position.toFloat() / numSteps * size.width
                    val y1 = (1f - p1.value) * laneHeight
                    val x2 = p2.position.toFloat() / numSteps * size.width
                    val y2 = (1f - p2.value) * laneHeight
                    drawLine(
                        color = lineColor,
                        start = Offset(x1, y1),
                        end = Offset(x2, y2),
                        strokeWidth = 2f
                    )
                }

                // Draw automation points
                for (p in sortedPoints) {
                    val x = p.position.toFloat() / numSteps * size.width
                    val y = (1f - p.value) * laneHeight
                    drawCircle(
                        color = pointColor,
                        radius = pointRadius.toPx(),
                        center = Offset(x, y)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = (pointRadius / 2).toPx(),
                        center = Offset(x, y)
                    )
                }
            }
        }
    }
}
