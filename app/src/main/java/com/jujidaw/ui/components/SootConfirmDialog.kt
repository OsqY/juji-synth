package com.jujidaw.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.RadiusLg
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin

private val ConfirmDialogShape = RoundedCornerShape(RadiusLg)

/**
 * Reusable Deep Soot confirmation modal for destructive or workspace-resetting actions.
 */
@Composable
fun SootConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDestructive: Boolean = true,
    neutralLabel: String? = null,
    onNeutral: (() -> Unit)? = null,
    dismissLabel: String = "Cancel",
    extraContent: (@Composable () -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val confirmColor = if (isDestructive) colors.stateRecord else colors.amber

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        shape = ConfirmDialogShape,
        modifier =
            Modifier
                .border(BorderHairline, colors.hairline, ConfirmDialogShape)
                .testTag("soot-confirm-dialog"),
        title = {
            Text(
                text = title,
                color = confirmColor,
                style = TitleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = message,
                    color = colors.textPrimary,
                    style = BodyMedium,
                )
                extraContent?.invoke()
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (neutralLabel != null && onNeutral != null) {
                    TextButton(
                        onClick = onNeutral,
                        modifier = Modifier.defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin).testTag("soot-confirm-neutral"),
                    ) {
                        Text(neutralLabel, color = colors.amber, style = LabelSmall)
                    }
                }
                TextButton(
                    onClick = onConfirm,
                    modifier = Modifier.defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin).testTag("soot-confirm-accept"),
                ) {
                    Text(confirmLabel, color = confirmColor, style = LabelSmall)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin).testTag("soot-confirm-cancel"),
            ) {
                Text(dismissLabel, color = colors.textSecondary, style = LabelSmall)
            }
        },
    )
}
