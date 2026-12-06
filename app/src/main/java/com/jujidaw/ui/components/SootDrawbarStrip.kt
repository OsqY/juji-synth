package com.jujidaw.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.felucca.WHEEL_DRAWBAR_LABELS
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing

private val DrawbarWellShape = RoundedCornerShape(RadiusSm)

/**
 * Draw-phase 9-drawbar visualiser for the Felucca `WHEEL` tonewheel organ engine.
 *
 * Expects 9 integer levels (`0..8`) representing drawbar pulls (`16'` down to `1'`).
 */
@Composable
fun SootDrawbarStrip(
    levels: List<Int>,
    modifier: Modifier = Modifier,
    labels: List<String> = WHEEL_DRAWBAR_LABELS,
) {
    val colors = SootTheme.colors
    val safeLevels = remember(levels) { List(9) { idx -> (levels.getOrNull(idx) ?: 0).coerceIn(0, 8) } }
    val semanticsSummary = remember(safeLevels) { "WHEEL drawbars ${safeLevels.joinToString("")}" }

    Column(
        modifier =
            modifier
                .clip(DrawbarWellShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, DrawbarWellShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .semantics(mergeDescendants = true) {
                    contentDescription = semanticsSummary
                },
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(52.dp),
        ) {
            val barCount = 9
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(4f)
            val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())

            for (i in 0 until barCount) {
                val x = i * (barWidth + gap)
                // Recessed vertical track
                drawRoundRect(
                    color = colors.soot2,
                    topLeft = Offset(x, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = corner,
                )
                val level = safeLevels[i]
                if (level > 0) {
                    val fillHeight = size.height * (level / 8f)
                    // Organ drawbars pull downward from top rail
                    val barColor = when {
                        i < 2 -> colors.amber
                        i < 4 -> colors.textPrimary
                        else -> colors.signalTeal
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, 0f),
                        size = Size(barWidth, fillHeight),
                        cornerRadius = corner,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0 until 9) {
                Text(
                    text = labels.getOrElse(i) { "${i + 1}" },
                    style = CaptionSmall,
                    color = if (safeLevels[i] > 0) colors.textPrimary else colors.textDisabled,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
