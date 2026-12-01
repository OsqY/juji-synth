package com.jujidaw.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme

private val TooltipShape = RoundedCornerShape(RadiusSm)

/**
 * Wraps interactive studio action icons/buttons with a Soot-styled long-press/hover tooltip
 * without altering click/selection semantics or stealing touch focus from musical controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SootTooltipBox(
    tooltipText: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = SootTheme.colors
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(
                containerColor = colors.soot3,
                contentColor = colors.textPrimary,
                shape = TooltipShape,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier.border(BorderHairline, colors.amber.copy(alpha = 0.6f), TooltipShape),
            ) {
                Text(
                    text = tooltipText,
                    style = LabelSmall,
                    color = colors.textPrimary,
                )
            }
        },
        state = rememberTooltipState(),
        modifier = modifier,
        content = content,
    )
}
