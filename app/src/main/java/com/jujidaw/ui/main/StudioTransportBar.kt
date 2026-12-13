package com.jujidaw.ui.main

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.jujidaw.data.RecordingPrefsStore
import com.jujidaw.engine.LivePatternRecorder
import com.jujidaw.engine.TransportController
import com.jujidaw.model.TransportPosition
import com.jujidaw.model.TransportState
import com.jujidaw.project.StudioSessionStore
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.components.SootValueScrubber
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.MonoMedium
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

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.soot2),
    ) {
        val compact = useCompactTransportLayout(maxWidth.value.toInt())

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .heightIn(min = TransportHeight)
                    .padding(horizontal = if (compact) Spacing.xs else Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else Spacing.xs),
        ) {
            if (leadingContent != null) {
                leadingContent()
                TransportDivider()
                Spacer(modifier = Modifier.weight(1f))
            }

            TransportControlsCluster(
                transportController = transportController,
                compact = compact,
                modifier = if (leadingContent == null) Modifier.weight(1f) else Modifier,
            )

            TransportDivider()

            StudioUndoRedoCluster(compact = compact)

            TransportDivider()

            SootTooltipBox(tooltipText = "Studio menu: Projects, Settings & Help") {
                TransportIconChip(
                    icon = Icons.Outlined.Menu,
                    contentDescription = "Open studio menu",
                    active = false,
                    activeColor = colors.amber,
                    onClick = onOpenUtility,
                    compact = compact,
                    modifier = Modifier.testTag("studio-utility-button"),
                )
            }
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
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val countInBeat by LivePatternRecorder.countInBeat.collectAsState()
    val recorderActive by LivePatternRecorder.isRecordingActive.collectAsState()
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

    fun finishLiveRecordingIfActive(showFeedback: Boolean) {
        val tc = transportController ?: return
        val wasCountingIn = LivePatternRecorder.countInBeat.value != null
        val take = LivePatternRecorder.stopAndCommit(tc)
        if (tc.transportState.recording || wasCountingIn) {
            tc.setRecording(false)
        }
        transportState = tc.transportState
        if (showFeedback && take != null) {
            Toast.makeText(
                context,
                "Recorded ${take.pattern.name} (${take.pattern.notes.size} notes) — open Sequence to edit",
                Toast.LENGTH_SHORT,
            ).show()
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
        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else Spacing.xs),
    ) {
        SootTooltipBox(tooltipText = "Play playback") {
            TransportIconChip(
                icon = Icons.Outlined.PlayArrow,
                contentDescription = "Play",
                active = transportState.playing,
                activeColor = colors.statePlay,
                compact = compact,
                onClick = {
                    if (transportController != null && !transportState.playing) {
                        LivePatternRecorder.cancelCountIn()
                        transportController.play()
                        transportState = transportController.transportState
                    }
                },
            )
        }
        SootTooltipBox(tooltipText = "Stop playback (tap twice to return to bar 1)") {
            TransportIconChip(
                icon = Icons.Outlined.Stop,
                contentDescription = "Stop",
                active = false,
                activeColor = colors.amber,
                compact = compact,
                onClick = {
                    if (transportController != null) {
                        val wasActive =
                            transportController.transportState.playing ||
                                transportController.transportState.recording ||
                                recorderActive ||
                                countInBeat != null
                        finishLiveRecordingIfActive(showFeedback = true)
                        if (wasActive) {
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
        SootTooltipBox(tooltipText = "Record live Keys or Pads into an editable Pattern") {
            TransportRecordChip(
                recording = transportState.recording || recorderActive,
                countInBeat = countInBeat,
                compact = compact,
                onClick = {
                    if (transportController != null) {
                        if (countInBeat != null) {
                            LivePatternRecorder.cancelCountIn()
                        } else if (transportState.recording || recorderActive) {
                            finishLiveRecordingIfActive(showFeedback = true)
                        } else {
                            val bars = if (RecordingPrefsStore.countInEnabled.value) 1 else 0
                            LivePatternRecorder.start(
                                transportController = transportController,
                                countInBars = bars,
                                onRecordingArmed = {
                                    transportState = transportController.transportState
                                },
                            )
                        }
                        transportState = transportController.transportState
                    }
                },
            )
        }

        if (!compact) TransportDivider()

        // Tabular Bar.Beat.Step readout — tap stops and returns to bar 1
        SootTooltipBox(tooltipText = "Tap to stop and return to bar 1") {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .clip(TransportChipShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairlineSubtle, TransportChipShape)
                        .clickable(role = Role.Button) {
                            if (transportController != null) {
                                finishLiveRecordingIfActive(showFeedback = true)
                                transportController.stop()
                                transportController.seek(TransportPosition())
                                transportState = transportController.transportState
                            }
                        }
                        .semantics {
                            contentDescription = "Return to start. Position $formattedPosition"
                        }
                        .padding(horizontal = if (compact) Spacing.xs else Spacing.md, vertical = Spacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formattedPosition,
                    color = colors.amber,
                    style = if (compact) MonoMedium else MonoLarge,
                    maxLines = 1,
                )
            }
        }

        if (!compact) TransportDivider()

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
private fun StudioUndoRedoCluster(
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val canUndo by StudioSessionStore.canUndo.collectAsState()
    val canRedo by StudioSessionStore.canRedo.collectAsState()

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else Spacing.xs),
    ) {
        SootTooltipBox(tooltipText = "Undo") {
            TransportIconChip(
                icon = Icons.AutoMirrored.Outlined.Undo,
                contentDescription = "Undo",
                active = false,
                activeColor = colors.amber,
                enabled = canUndo,
                compact = compact,
                onClick = { StudioSessionStore.undo() },
                modifier = Modifier.testTag("studio-undo-button"),
            )
        }
        SootTooltipBox(tooltipText = "Redo") {
            TransportIconChip(
                icon = Icons.AutoMirrored.Outlined.Redo,
                contentDescription = "Redo",
                active = false,
                activeColor = colors.amber,
                enabled = canRedo,
                compact = compact,
                onClick = { StudioSessionStore.redo() },
                modifier = Modifier.testTag("studio-redo-button"),
            )
        }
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
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    val colors = SootTheme.colors
    val touchWidth = if (compact) 34.dp else TouchTargetMin
    val chipSize = if (compact) 30.dp else 36.dp
    val iconSize = if (compact) 18.dp else 20.dp
    val iconTint =
        when {
            !enabled -> colors.textSecondary.copy(alpha = 0.38f)
            active -> activeColor
            else -> colors.textPrimary
        }
    Box(
        modifier =
            modifier
                .size(width = touchWidth, height = TouchTargetMin)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(chipSize)
                    .clip(TransportChipShape)
                    .background(if (active && enabled) activeColor.copy(alpha = 0.16f) else colors.soot1)
                    .border(
                        BorderHairline,
                        if (active && enabled) activeColor else colors.hairline,
                        TransportChipShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun TransportRecordChip(
    recording: Boolean,
    countInBeat: Int? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = SootTheme.colors
    val isCountingIn = countInBeat != null
    val touchWidth = if (compact) 34.dp else TouchTargetMin
    val chipSize = if (compact) 30.dp else 36.dp
    Box(
        modifier =
            modifier
                .size(width = touchWidth, height = TouchTargetMin)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription =
                        when {
                            isCountingIn -> "Cancel count-in"
                            recording -> "Stop recording"
                            else -> "Record"
                        }
                    stateDescription =
                        when {
                            isCountingIn -> "Count-in $countInBeat"
                            recording -> "Recording"
                            else -> "Not recording"
                        }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(chipSize)
                    .clip(TransportChipShape)
                    .background(
                        when {
                            isCountingIn -> colors.amberSubtle
                            recording -> colors.stateRecord.copy(alpha = 0.18f)
                            else -> colors.soot1
                        },
                    )
                    .border(
                        BorderHairline,
                        when {
                            isCountingIn -> colors.amber
                            recording -> colors.stateRecord
                            else -> colors.hairline
                        },
                        TransportChipShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                countInBeat != null -> {
                    Text(
                        text = countInBeat.toString(),
                        color = colors.amber,
                        style = MonoLarge,
                    )
                }
                recording -> {
                    Box(
                        modifier =
                            Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(colors.stateRecord),
                    )
                }
                else -> {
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
