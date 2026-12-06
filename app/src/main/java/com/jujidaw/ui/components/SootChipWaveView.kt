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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing

private val WaveWellShape = RoundedCornerShape(RadiusSm)

/**
 * Draw-phase 32×4-bit stepped wavetable display for the Felucca `LOFI` engine (`WRAM` mode).
 */
@Composable
fun SootChipWaveView(
    samples: List<Float>,
    waveName: String,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val waveStroke = remember(density) {
        Stroke(
            width = with(density) { 1.75.dp.toPx() },
            cap = StrokeCap.Square,
            join = StrokeJoin.Miter,
        )
    }
    val wavePath = remember { Path() }

    Column(
        modifier =
            modifier
                .clip(WaveWellShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, WaveWellShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .semantics(mergeDescendants = true) {
                    contentDescription = "LOFI wave table $waveName"
                },
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "WRAM 32x4", style = LabelSmall, color = colors.textSecondary)
            Text(text = waveName, style = MonoMedium, color = colors.signalTeal)
        }

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(44.dp),
        ) {
            // Subtle center reference line
            val midY = size.height * 0.5f
            drawLine(
                color = colors.hairlineSubtle,
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 1.dp.toPx(),
            )
            if (samples.isEmpty()) return@Canvas

            val padY = 3.dp.toPx()
            val usableH = (size.height - padY * 2f).coerceAtLeast(2f)
            val stepW = size.width / samples.size.toFloat()

            wavePath.reset()
            for (i in samples.indices) {
                val raw = samples[i]
                val s = if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0.5f
                val y = padY + (1f - s) * usableH
                val x0 = i * stepW
                val x1 = (i + 1) * stepW
                if (i == 0) {
                    wavePath.moveTo(x0, y)
                } else {
                    wavePath.lineTo(x0, y)
                }
                wavePath.lineTo(x1, y)
            }
            drawPath(
                path = wavePath,
                color = colors.signalTeal,
                style = waveStroke,
            )
        }
    }
}
