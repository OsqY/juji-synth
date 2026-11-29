package com.jujidaw.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jujidaw.JujiDawApp
import com.jujidaw.engine.TransportController
import com.jujidaw.model.TransportPosition
import com.jujidaw.model.TransportState
import com.jujidaw.ui.components.SootValueScrubber
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import com.jujidaw.ui.theme.TransportHeight
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val TransportChipShape = RoundedCornerShape(RadiusSm)

/**
 * Compact 48dp+ Soot transport bar with edge-to-edge top/horizontal safe-drawing insets.
 *
 * Isolates the 50ms transport clock poll inside [TransportControlsCluster] so
 * [leadingContent] (the unified landscape workspace switcher) and active DAW canvases
 * never recompose at 20Hz.
 */
@Composable
fun StudioTransportBar(
    onOpenUtility: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val transportController =
        remember(context) {
            (context.applicationContext as? JujiDawApp)?.transportController
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.soot2),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .heightIn(min = TransportHeight)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (leadingContent != null) {
                leadingContent()
                TransportDivider()
                Spacer(modifier = Modifier.weight(1f))
            }

            TransportControlsCluster(
                transportController = transportController,
                modifier = if (leadingContent == null) Modifier.weight(1f) else Modifier,
            )

            TransportDivider()

            TransportIconChip(
                icon = Icons.Outlined.Menu,
                contentDescription = "Open studio menu",
                active = false,
                activeColor = colors.amber,
                onClick = onOpenUtility,
                modifier = Modifier.testTag("studio-utility-button"),
            )
        }

        // Bottom 1dp hairline separator
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(BorderHairline)
                    .background(colors.hairline),
        )
    }
}

@Composable
private fun TransportControlsCluster(
    transportController: TransportController?,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    var transportState by remember(transportController) {
        mutableStateOf(transportController?.transportState ?: TransportState())
    }

    LaunchedEffect(transportController) {
        if (transportController == null) return@LaunchedEffect
        while (isActive) {
            transportState = transportController.transportState
            delay(50)
        }
    }

    val formattedPosition =
        formatTransportPosition(
            bar = transportState.position.bar,
            beat = transportState.position.beat,
            tick = transportState.position.tick.toLong(),
        )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        TransportIconChip(
            icon = Icons.Outlined.PlayArrow,
            contentDescription = "Play",
            active = transportState.playing,
            activeColor = colors.statePlay,
            onClick = {
                if (transportController != null && !transportState.playing) {
                    transportController.play()
                    transportState = transportController.transportState
                }
            },
        )
        TransportIconChip(
            icon = Icons.Outlined.Stop,
            contentDescription = "Stop",
            active = false,
            activeColor = colors.amber,
            onClick = {
                if (transportController != null) {
                    transportController.stop()
                    transportState = transportController.transportState
                }
            },
        )
        TransportRecordChip(
            recording = transportState.recording,
            onClick = {
                if (transportController != null) {
                    transportController.setRecording(!transportState.recording)
                    transportState = transportController.transportState
                }
            },
        )

        TransportDivider()

        // Tabular Bar.Beat.Step readout — tap stops and returns to bar 1
        Box(
            modifier =
                Modifier
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(TransportChipShape)
                    .background(colors.soot0)
                    .border(BorderHairline, colors.hairlineSubtle, TransportChipShape)
                    .clickable(role = Role.Button) {
                        if (transportController != null) {
                            transportController.stop()
                            transportController.seek(TransportPosition())
                            transportState = transportController.transportState
                        }
                    }
                    .semantics {
                        contentDescription = "Return to start. Position $formattedPosition"
                    }
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formattedPosition,
                color = colors.amber,
                style = MonoLarge,
                maxLines = 1,
            )
        }

        TransportDivider()

        SootValueScrubber(
            label = "BPM",
            value = clampStudioBpm(transportState.tempoBpm),
            valueRange = STUDIO_MIN_BPM..STUDIO_MAX_BPM,
            step = 1f,
            defaultValue = STUDIO_DEFAULT_BPM,
            onValueChange = { bpm ->
                val clamped = clampStudioBpm(bpm)
                transportController?.setTempo(clamped)
                transportState = transportState.copy(tempoBpm = clamped)
            },
            valueFormatter = ::formatStudioBpm,
            modifier = Modifier.testTag("studio-bpm-scrubber"),
        )
    }
}

@Composable
private fun TransportIconChip(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .size(TouchTargetMin)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(TransportChipShape)
                    .background(if (active) activeColor.copy(alpha = 0.16f) else colors.soot1)
                    .border(
                        BorderHairline,
                        if (active) activeColor else colors.hairline,
                        TransportChipShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) activeColor else colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun TransportRecordChip(
    recording: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .size(TouchTargetMin)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = if (recording) "Stop recording" else "Record"
                    stateDescription = if (recording) "Recording" else "Not recording"
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(TransportChipShape)
                    .background(if (recording) colors.stateRecord.copy(alpha = 0.18f) else colors.soot1)
                    .border(
                        BorderHairline,
                        if (recording) colors.stateRecord else colors.hairline,
                        TransportChipShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (recording) {
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(colors.stateRecord),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.RadioButtonChecked,
                    contentDescription = null,
                    tint = colors.stateRecord,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TransportDivider() {
    Box(
        modifier =
            Modifier
                .width(BorderHairline)
                .height(20.dp)
                .background(SootTheme.colors.hairline),
    )
}
