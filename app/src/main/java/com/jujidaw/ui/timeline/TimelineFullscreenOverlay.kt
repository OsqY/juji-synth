package com.jujidaw.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.ui.unit.dp
import com.jujidaw.JujiDawApp
import com.jujidaw.engine.LivePatternRecorder
import com.jujidaw.model.TransportState
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.main.formatTransportPosition
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val PillShape = RoundedCornerShape(RadiusMd)
private val PillItemShape = RoundedCornerShape(RadiusSm)

/**
 * Translucent floating control pill displayed during Timeline Fullscreen Focus Mode.
 *
 * Isolates its 50ms transport clock poll internally so [TimelineScreen] clips never
 * recompose from the pill readout, and pads safely inside [WindowInsets.safeDrawing].
 */
@Composable
internal fun TimelineFullscreenPill(
    tool: TimelineTool,
    onCycleTool: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onExitFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val transportController =
        remember(context) {
            (context.applicationContext as? JujiDawApp)?.transportController
        }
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

    val toolLabel =
        when (tool) {
            TimelineTool.SELECT -> "Select"
            TimelineTool.DRAW_PAD -> "Pads"
            TimelineTool.DRAW_PATTERN -> "Patterns"
            TimelineTool.DELETE -> "Delete"
        }
    val toolColor =
        when (tool) {
            TimelineTool.SELECT -> colors.amber
            TimelineTool.DRAW_PAD -> colors.signalTeal
            TimelineTool.DRAW_PATTERN -> colors.amber
            TimelineTool.DELETE -> colors.stateRecord
        }

    Row(
        modifier =
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(Spacing.md)
                .clip(PillShape)
                .background(colors.soot2.copy(alpha = 0.94f))
                .border(BorderHairline, colors.hairline, PillShape)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xs, vertical = Spacing.xs)
                .testTag("timeline-fullscreen-pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        SootTooltipBox(tooltipText = "Play playback") {
            PillIconAction(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = "Play",
                tint = if (transportState.playing) colors.statePlay else colors.textPrimary,
                onClick = {
                    if (transportController != null && !transportState.playing) {
                        LivePatternRecorder.cancelCountIn()
                        transportController.play()
                        transportState = transportController.transportState
                    }
                },
            )
        }

        SootTooltipBox(tooltipText = "Stop (tap twice to return to bar 1)") {
            PillIconAction(
                icon = Icons.Outlined.Stop,
                contentDescription = "Stop",
                tint = colors.amber,
                onClick = {
                    if (transportController != null) {
                        val wasCountIn = LivePatternRecorder.countInBeat.value != null
                        val wasRecording =
                            transportController.transportState.recording ||
                                LivePatternRecorder.isRecordingActive.value
                        val wasPlaying = transportController.transportState.playing
                        LivePatternRecorder.cancelCountIn()
                        LivePatternRecorder.stopAndCommit(transportController)
                        if (wasCountIn || wasRecording || wasPlaying) {
                            if (transportController.transportState.playing ||
                                transportController.transportState.recording
                            ) {
                                transportController.stopOrReturnToStart()
                            }
                        } else {
                            transportController.stopOrReturnToStart()
                        }
                        transportState = transportController.transportState
                    }
                },
            )
        }

        Text(
            text =
                formatTransportPosition(
                    bar = transportState.position.bar,
                    beat = transportState.position.beat,
                    tick = transportState.position.tick.toLong(),
                ),
            style = MonoMedium,
            color = colors.amber,
            maxLines = 1,
            modifier =
                Modifier
                    .clickable(role = Role.Button) {
                        if (transportController != null) {
                            LivePatternRecorder.stopAndCommit(transportController)
                            transportController.stop()
                            transportController.seek(com.jujidaw.model.TransportPosition())
                            transportState = transportController.transportState
                        }
                    }
                    .padding(horizontal = Spacing.xs),
        )

        PillDivider()

        SootTooltipBox(tooltipText = "Cycle draw / select tool") {
            Box(
                modifier =
                    Modifier
                        .height(TouchTargetMin)
                        .clip(PillItemShape)
                        .background(toolColor.copy(alpha = 0.14f))
                        .border(BorderHairline, toolColor, PillItemShape)
                        .clickable(role = Role.Button, onClick = onCycleTool)
                        .semantics { contentDescription = "Active tool $toolLabel. Tap to switch" }
                        .padding(horizontal = Spacing.md)
                        .testTag("timeline-fullscreen-tool"),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = toolLabel, style = LabelSmall, color = toolColor, maxLines = 1)
            }
        }

        SootTooltipBox(tooltipText = "Open clips & patterns drawer") {
            PillIconAction(
                icon = Icons.Outlined.Add,
                contentDescription = "Open clips and patterns drawer",
                tint = colors.textPrimary,
                onClick = onOpenSourceDrawer,
                modifier = Modifier.testTag("timeline-fullscreen-drawer"),
            )
        }

        PillDivider()

        SootTooltipBox(tooltipText = "Exit fullscreen timeline") {
            PillIconAction(
                icon = Icons.Outlined.FullscreenExit,
                contentDescription = "Exit fullscreen",
                tint = colors.amber,
                onClick = onExitFullscreen,
                modifier = Modifier.testTag("timeline-fullscreen-exit"),
            )
        }
    }
}

@Composable
private fun PillIconAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .size(TouchTargetMin)
                .clip(PillItemShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, PillItemShape)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun PillDivider() {
    Box(
        modifier =
            Modifier
                .width(BorderHairline)
                .height(22.dp)
                .background(SootTheme.colors.hairline),
    )
}
