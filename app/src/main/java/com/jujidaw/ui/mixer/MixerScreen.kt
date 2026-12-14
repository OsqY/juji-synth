package com.jujidaw.ui.mixer

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.AutomationPoint
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.ui.components.SootConfirmDialog
import com.jujidaw.ui.components.SootDial
import com.jujidaw.ui.components.SootFader
import com.jujidaw.ui.components.SootToggle
import com.jujidaw.ui.components.SootToggleRole
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.components.dbToNormalizedFader
import com.jujidaw.ui.components.normalizedFaderToDb
import com.jujidaw.ui.sequencer.AutomationLaneOverlay
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusLg
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.RadiusXs
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.SootTrackHues
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin
import java.util.Locale
import kotlin.math.roundToInt

private val MixerStripShape = RoundedCornerShape(RadiusSm)
private val MixerPanelShape = RoundedCornerShape(RadiusMd)
private val MixerButtonShape = RoundedCornerShape(RadiusSm)
private val MixerSmallShape = RoundedCornerShape(RadiusXs)
private val MixerSheetShape = RoundedCornerShape(topStart = RadiusLg, topEnd = RadiusLg)
private val PerformFxRows = PerformFxType.entries.chunked(4)
private val AutomationParams =
    listOf(
        "fader_0" to "Track 1 Fader",
        "pan_0" to "Track 1 Pan",
        "cutoff_0" to "Cutoff",
        "res_0" to "Resonance",
        "master" to "Master Vol",
    )

private val UNITY_FADER_NORMALIZED = dbToNormalizedFader(0f)

/**
 * Deep Soot + Warm Amber channel-first Mix Console.
 *
 * - 16 `LazyRow` channel strips + pinned `MasterStrip` separated by a 1dp hairline.
 * - Uses `SootFader` with draw-phase-only `peakLevel` reads so 20fps metering never recomposes strips.
 * - Uses `SootDial` for Pan / Send A / Send B and `SootToggle` for M / S / R.
 * - Supports collapsible Perform FX pad bay and Insert FX / Automation bottom sheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixerScreen(
    modifier: Modifier = Modifier,
    viewModel: MixerViewModel = viewModel(),
) {
    val colors = SootTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Intentional non-delegated State<StereoMeterSnapshot> holder so meter lambdas read values
    // strictly inside Canvas draw scope without triggering MixerScreen recomposition.
    val stereoMetersState = viewModel.stereoMeters.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showPerformFx by rememberSaveable { mutableStateOf(false) }
    var pendingRemoveInsert by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val verticalStripScroll = rememberScrollState()

    val app = remember { context.applicationContext as JujiDawApp }
    val router = remember { app.midiRouter }
    DisposableEffect(router) {
        viewModel.midiRouter = router
        val listener: (Int, MidiTarget, Float) -> Unit = { ccNumber, target, _ ->
            val armed = viewModel.uiState.value.midiLearnTarget
            if (armed != null && armed == target) {
                viewModel.onMidiLearnCaptured(ccNumber, target)
            }
        }
        router.addLearnCapturedListener(listener)
        onDispose {
            router.removeLearnCapturedListener(listener)
            if (viewModel.uiState.value.midiLearnTarget != null) {
                viewModel.stopLearn()
            }
        }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .padding(Spacing.sm)
                .testTag("mixer-root"),
    ) {
        MixerToolbar(
            masterFaderDb = state.master.faderDb,
            selectedChannel = state.selectedChannel,
            channelCount = state.channels.size,
            performFxVisible = showPerformFx,
            onTogglePerformFx = { showPerformFx = !showPerformFx },
            onShowAutomation = viewModel::showAutomationSheet,
            midiLearnTarget = state.midiLearnTarget,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(Spacing.sm))

        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("mixer-strip-viewport")
                    .then(if (isLandscape) Modifier.verticalScroll(verticalStripScroll) else Modifier),
        ) {
            Row(
                modifier = if (isLandscape) Modifier.fillMaxWidth().height(480.dp) else Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Top,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    items(
                        count = state.channels.size,
                        key = { index -> index },
                    ) { index ->
                        val ch = state.channels[index]
                        val roleLabel =
                            trackSources[index]?.let { TrackInstrumentRegistry.badgeLabelForTrack(index) }
                                ?: when (index) {
                                    0 -> "SYNTH"
                                    1 -> "PADS"
                                    else -> "TRK"
                                }
                        ChannelStrip(
                            trackIndex = index,
                            roleLabel = roleLabel,
                            channel = ch,
                            isSelected = state.selectedChannel == index,
                            isLandscape = isLandscape,
                            midiLearnTarget = state.midiLearnTarget,
                            leftLevel = { stereoMetersState.value.leftLevel(index) },
                            rightLevel = { stereoMetersState.value.rightLevel(index) },
                            leftClipped = { stereoMetersState.value.leftClipped(index) },
                            rightClipped = { stereoMetersState.value.rightClipped(index) },
                            onSelect = { viewModel.selectChannel(index) },
                            onFaderChange = { viewModel.setChannelFader(index, it) },
                            onFaderDragEnd = { viewModel.onFaderDragEnd(index) },
                            onPanChange = { viewModel.setChannelPan(index, it) },
                            onPanDragEnd = { viewModel.onPanDragEnd(index) },
                            onMuteToggle = { viewModel.toggleMute(index) },
                            onSoloToggle = { viewModel.toggleSolo(index) },
                            onArmToggle = { viewModel.toggleArm(index) },
                            onSendAChange = { viewModel.setSendLevel(index, 0, it) },
                            onSendADragEnd = { viewModel.onSendDragEnd(index, 0) },
                            onSendBChange = { viewModel.setSendLevel(index, 1, it) },
                            onSendBDragEnd = { viewModel.onSendDragEnd(index, 1) },
                            onShowInsertSheet = {
                                viewModel.selectChannel(index)
                                viewModel.showInsertSheet()
                            },
                            modifier = Modifier.fillParentMaxHeight(),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .padding(horizontal = Spacing.xs)
                            .width(BorderHairline)
                            .fillMaxHeight()
                            .background(colors.hairline),
                )

                MasterStrip(
                    masterFaderDb = state.master.faderDb,
                    isLandscape = isLandscape,
                    leftLevel = { stereoMetersState.value.masterLeft },
                    rightLevel = { stereoMetersState.value.masterRight },
                    leftClipped = { stereoMetersState.value.masterLeftClipped },
                    rightClipped = { stereoMetersState.value.masterRightClipped },
                    onFaderChange = viewModel::setMasterFader,
                    onFaderDragEnd = viewModel::onMasterFaderDragEnd,
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }

        if (showPerformFx) {
            Spacer(Modifier.height(Spacing.sm))
            PerformFxGrid(
                activeFx = state.activePerformFx,
                onToggle = viewModel::togglePerformFx,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (state.showInsertSheet) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissInsertSheet,
            containerColor = colors.soot2,
            tonalElevation = 0.dp,
            shape = MixerSheetShape,
        ) {
            InsertFxSheet(
                trackIndex = state.selectedChannel,
                channel = state.channels[state.selectedChannel],
                onAddEffect = viewModel::addInsertEffect,
                onRemoveEffect = { t, s -> pendingRemoveInsert = t to s },
                onToggleBypass = viewModel::toggleInsertBypass,
                onReorder = viewModel::reorderInsert,
            )
        }
    }

    pendingRemoveInsert?.let { (trackIndex, slot) ->
        val effectType = state.channels.getOrNull(trackIndex)?.inserts?.getOrNull(slot)?.type
        if (effectType == null) {
            pendingRemoveInsert = null
        } else {
            SootConfirmDialog(
                title = "Remove ${effectType.name}?",
                message = "Remove ${effectType.name} from Track ${trackIndex + 1} slot ${slot + 1}?",
                confirmLabel = "Remove",
                onConfirm = {
                    viewModel.removeInsertEffect(trackIndex, slot)
                    pendingRemoveInsert = null
                },
                onDismiss = { pendingRemoveInsert = null },
            )
        }
    }

    if (state.showAutomationSheet) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissAutomationSheet,
            containerColor = colors.soot2,
            tonalElevation = 0.dp,
            shape = MixerSheetShape,
        ) {
            AutomationMixerContent(
                selectedParam = state.selectedAutomationParam,
                automationPoints = state.automationPoints,
                onParamSelect = viewModel::selectAutomationParam,
                onPointsUpdate = viewModel::updateAutomationPoints,
                onDismiss = viewModel::dismissAutomationSheet,
            )
        }
    }
}

@Composable
private fun MixerToolbar(
    masterFaderDb: Float,
    selectedChannel: Int,
    channelCount: Int,
    performFxVisible: Boolean,
    onTogglePerformFx: () -> Unit,
    onShowAutomation: () -> Unit,
    midiLearnTarget: MidiTarget?,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            modifier
                .clip(MixerPanelShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, MixerPanelShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag("mixer-toolbar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = "CH ${(selectedChannel + 1).toString().padStart(2, '0')}/$channelCount",
            color = colors.amber,
            style = MonoLarge,
            maxLines = 1,
        )

        Text(
            text = "MST ${formatDb(masterFaderDb)}",
            color = colors.textSecondary,
            style = MonoMedium,
            maxLines = 1,
        )

        Spacer(Modifier.weight(1f))

        if (midiLearnTarget != null) {
            Text(
                text = "LEARN ${midiLearnTarget.displayLabel}",
                color = colors.midiLearn,
                style = CaptionSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        MixerPillButton(
            label = "FX",
            onClick = onTogglePerformFx,
            active = performFxVisible,
            tooltipText = "Toggle Perform FX bay",
            modifier = Modifier.testTag("mixer-perform-toggle"),
        )
        val writeArmed by com.jujidaw.engine.AutomationRecorderHub.writeArmed.collectAsStateWithLifecycle()
        MixerPillButton(
            label = "AUTO",
            onClick = onShowAutomation,
            active = writeArmed,
            tooltipText = "Open mixer automation",
            modifier = Modifier.testTag("mixer-automation-toggle"),
        )
    }
}

@Composable
private fun MixerPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tooltipText: String? = null,
) {
    val colors = SootTheme.colors
    val button: @Composable () -> Unit = {
        Box(
            modifier =
                modifier
                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                    .clip(MixerButtonShape)
                    .background(if (active) colors.amberSubtle else colors.soot0)
                    .border(BorderHairline, if (active) colors.amber else colors.hairline, MixerButtonShape)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = Spacing.md),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (active) colors.amber else colors.textPrimary,
                style = LabelSmall,
                maxLines = 1,
            )
        }
    }
    if (tooltipText != null) {
        SootTooltipBox(tooltipText = tooltipText, content = button)
    } else {
        button()
    }
}

@Composable
private fun ChannelStrip(
    trackIndex: Int,
    roleLabel: String,
    channel: ChannelState,
    isSelected: Boolean,
    isLandscape: Boolean,
    midiLearnTarget: MidiTarget?,
    leftLevel: () -> Float,
    rightLevel: () -> Float,
    leftClipped: () -> Boolean,
    rightClipped: () -> Boolean,
    onSelect: () -> Unit,
    onFaderChange: (Float) -> Unit,
    onFaderDragEnd: () -> Unit = {},
    onPanChange: (Float) -> Unit,
    onPanDragEnd: () -> Unit = {},
    onMuteToggle: () -> Unit,
    onSoloToggle: () -> Unit,
    onArmToggle: () -> Unit,
    onSendAChange: (Float) -> Unit,
    onSendADragEnd: () -> Unit = {},
    onSendBChange: (Float) -> Unit,
    onSendBDragEnd: () -> Unit = {},
    onShowInsertSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val trackHue = SootTrackHues[trackIndex % SootTrackHues.size]
    val faderNorm = dbToNormalizedFader(channel.faderDb)
    val stripWidth = mixerChannelStripWidthDp(isLandscape).dp
    val panSize = if (isLandscape) 44.dp else 36.dp
    val sendSize = if (isLandscape) 38.dp else 32.dp
    val fxHeight = if (isLandscape) 36.dp else 32.dp

    Column(
        modifier =
            modifier
                .width(stripWidth)
                .clip(MixerStripShape)
                .background(if (isSelected) colors.soot2 else colors.soot1)
                .border(
                    width = BorderHairline,
                    color = if (isSelected) colors.amber else colors.hairlineSubtle,
                    shape = MixerStripShape,
                ).clickable(onClick = onSelect)
                .padding(6.dp)
                .testTag("mixer-channel-$trackIndex"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(trackHue),
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "T${trackIndex + 1}·$roleLabel",
            color = if (isSelected) colors.amber else colors.textPrimary,
            style = LabelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = formatDb(channel.faderDb),
            color = colors.textSecondary,
            style = MonoMedium,
            maxLines = 1,
        )

        Spacer(Modifier.height(4.dp))

        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SootFader(
                value = faderNorm,
                onValueChange = { onFaderChange(normalizedFaderToDb(it)) },
                onDragEnd = onFaderDragEnd,
                defaultValue = UNITY_FADER_NORMALIZED,
                showBuiltInMeter = false,
                label = null,
                valueText = null,
                accessibilityLabel = "Track ${trackIndex + 1} fader",
                accentColor = trackHue,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("mixer-fader-$trackIndex"),
            )
            SootStereoMeter(
                leftLevel = leftLevel,
                rightLevel = rightLevel,
                leftClipped = leftClipped,
                rightClipped = rightClipped,
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .testTag("mixer-meter-$trackIndex"),
            )
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CompactStripToggle(
                label = "M",
                checked = channel.mute,
                activeColor = colors.stateMute,
                onActiveColor = colors.textPrimary,
                contentDescription = "Mute",
                onClick = onMuteToggle,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            CompactStripToggle(
                label = "S",
                checked = channel.solo,
                activeColor = colors.stateSolo,
                onActiveColor = colors.onStateSolo,
                contentDescription = "Solo",
                onClick = onSoloToggle,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            CompactStripToggle(
                label = "R",
                checked = channel.arm,
                activeColor = colors.stateRecord,
                onActiveColor = colors.onStateRecord,
                contentDescription = "Record arm",
                onClick = onArmToggle,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        Spacer(Modifier.height(4.dp))

        SootDial(
            value = ((channel.pan + 1f) / 2f).coerceIn(0f, 1f),
            onValueChange = { onPanChange(it * 2f - 1f) },
            onDragEnd = onPanDragEnd,
            label = "Pan",
            valueText = formatPan(channel.pan),
            defaultValue = 0.5f,
            size = panSize,
            accentColor = colors.signalTeal,
            isMidiLearning = midiLearnTarget == MidiTarget.ChannelPan(trackIndex),
            modifier = Modifier.testTag("mixer-pan-$trackIndex"),
        )

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            SootDial(
                value = channel.sendA.coerceIn(0f, 1f),
                onValueChange = onSendAChange,
                onDragEnd = onSendADragEnd,
                label = "A",
                valueText = "${(channel.sendA.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                defaultValue = 0f,
                size = sendSize,
                accentColor = colors.signalTeal,
                isMidiLearning = midiLearnTarget == MidiTarget.SendLevel(trackIndex, 0),
            )
            SootDial(
                value = channel.sendB.coerceIn(0f, 1f),
                onValueChange = onSendBChange,
                onDragEnd = onSendBDragEnd,
                label = "B",
                valueText = "${(channel.sendB.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                defaultValue = 0f,
                size = sendSize,
                accentColor = colors.signalTeal,
                isMidiLearning = midiLearnTarget == MidiTarget.SendLevel(trackIndex, 1),
            )
        }

        Spacer(Modifier.height(4.dp))

        val activeInsertCount = channel.inserts.count { it.type != SynthEngine.EffectType.None }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(fxHeight)
                    .clip(MixerButtonShape)
                    .background(if (activeInsertCount > 0) colors.amberSubtle else colors.soot0)
                    .border(
                        BorderHairline,
                        if (activeInsertCount > 0) colors.amber else colors.hairline,
                        MixerButtonShape,
                    ).clickable(role = Role.Button, onClick = onShowInsertSheet)
                    .testTag("mixer-channel-fx-$trackIndex"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (activeInsertCount == 0) "FX" else "FX ($activeInsertCount)",
                color = if (activeInsertCount > 0) colors.amber else colors.textPrimary,
                style = LabelSmall,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactStripToggle(
    label: String,
    checked: Boolean,
    activeColor: Color,
    onActiveColor: Color,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .clip(MixerSmallShape)
                .background(if (checked) activeColor else colors.soot0)
                .border(
                    BorderHairline,
                    if (checked) activeColor else colors.hairline,
                    MixerSmallShape,
                ).clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    this.contentDescription = contentDescription
                    this.stateDescription = if (checked) "On" else "Off"
                },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (checked) onActiveColor else colors.textSecondary,
            style = LabelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun MasterStrip(
    masterFaderDb: Float,
    isLandscape: Boolean,
    leftLevel: () -> Float,
    rightLevel: () -> Float,
    leftClipped: () -> Boolean,
    rightClipped: () -> Boolean,
    onFaderChange: (Float) -> Unit,
    onFaderDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val stripWidth = mixerMasterStripWidthDp(isLandscape).dp
    Column(
        modifier =
            modifier
                .width(stripWidth)
                .clip(MixerStripShape)
                .background(colors.soot2)
                .border(BorderHairline, colors.hairline, MixerStripShape)
                .padding(6.dp)
                .testTag("mixer-master"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(colors.amber),
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "MST",
            color = colors.amber,
            style = LabelSmall,
            maxLines = 1,
        )

        Text(
            text = formatDb(masterFaderDb),
            color = colors.textPrimary,
            style = MonoMedium,
            maxLines = 1,
        )

        Spacer(Modifier.height(4.dp))

        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SootFader(
                value = dbToNormalizedFader(masterFaderDb),
                onValueChange = { onFaderChange(normalizedFaderToDb(it)) },
                onDragEnd = onFaderDragEnd,
                defaultValue = UNITY_FADER_NORMALIZED,
                showBuiltInMeter = false,
                label = null,
                valueText = null,
                accessibilityLabel = "Master fader",
                accentColor = colors.amber,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
            )
            SootStereoMeter(
                leftLevel = leftLevel,
                rightLevel = rightLevel,
                leftClipped = leftClipped,
                rightClipped = rightClipped,
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .testTag("mixer-meter-master"),
            )
        }
    }
}

/**
 * Slim dual-bar (L/R) vertical peak meter reading values strictly inside [Canvas]
 * so 33 Hz meter updates never trigger Compose recomposition.
 */
@Composable
private fun SootStereoMeter(
    leftLevel: () -> Float,
    rightLevel: () -> Float,
    leftClipped: () -> Boolean,
    rightClipped: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Canvas(modifier = modifier.width(12.dp)) {
        val barWidth = 4.dp.toPx()
        val gapPx = 2.dp.toPx()
        val clipHeight = 2.dp.toPx()
        val trackTop = clipHeight + gapPx
        val trackHeight = (size.height - trackTop).coerceAtLeast(1f)
        val radius = CornerRadius(1.dp.toPx(), 1.dp.toPx())

        val bars = arrayOf(
            Triple(0f, leftLevel().coerceIn(0f, 1f), leftClipped()),
            Triple(barWidth + gapPx, rightLevel().coerceIn(0f, 1f), rightClipped()),
        )

        for ((x, level, clipped) in bars) {
            drawRoundRect(
                color = if (clipped) colors.stateRecord else colors.soot0,
                topLeft = Offset(x, 0f),
                size = Size(barWidth, clipHeight),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = colors.soot0,
                topLeft = Offset(x, trackTop),
                size = Size(barWidth, trackHeight),
                cornerRadius = radius,
            )
            if (level > 0.005f) {
                val fillH = level * trackHeight
                val fillColor =
                    when {
                        level >= 0.98f -> colors.stateRecord
                        level >= 0.80f -> colors.amber
                        else -> colors.signalTeal
                    }
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(x, trackTop + trackHeight - fillH),
                    size = Size(barWidth, fillH),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun PerformFxGrid(
    activeFx: Set<PerformFxType>,
    onToggle: (PerformFxType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            modifier
                .clip(MixerPanelShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, MixerPanelShape)
                .padding(Spacing.sm)
                .testTag("mixer-perform-fx-grid"),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        PerformFxRows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                row.forEach { fx ->
                    val active = fx in activeFx
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(TouchTargetMin)
                                .clip(MixerButtonShape)
                                .background(if (active) colors.amberSubtle else colors.soot0)
                                .border(
                                    BorderHairline,
                                    if (active) colors.amber else colors.hairline,
                                    MixerButtonShape,
                                ).clickable(role = Role.Switch) { onToggle(fx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = fx.label,
                            color = if (active) colors.amber else colors.textSecondary,
                            style = LabelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InsertFxSheet(
    trackIndex: Int,
    channel: ChannelState,
    onAddEffect: (Int, Int, SynthEngine.EffectType) -> Unit,
    onRemoveEffect: (Int, Int) -> Unit,
    onToggleBypass: (Int, Int) -> Unit,
    onReorder: (Int, Int, Int) -> Unit,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            text = "Inserts – Track ${trackIndex + 1}",
            color = colors.textPrimary,
            style = TitleLarge,
        )

        channel.inserts.forEachIndexed { slot, insert ->
            InsertSlotRow(
                slot = slot,
                insert = insert,
                onAdd = { type -> onAddEffect(trackIndex, slot, type) },
                onRemove = { onRemoveEffect(trackIndex, slot) },
                onBypass = { onToggleBypass(trackIndex, slot) },
                onMoveUp = if (slot > 0) ({ onReorder(trackIndex, slot, slot - 1) }) else null,
                onMoveDown = if (slot < 3) ({ onReorder(trackIndex, slot, slot + 1) }) else null,
            )
        }
    }
}

@Composable
private fun InsertSlotRow(
    slot: Int,
    insert: InsertSlot,
    onAdd: (SynthEngine.EffectType) -> Unit,
    onRemove: () -> Unit,
    onBypass: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    val colors = SootTheme.colors
    var expanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = "${slot + 1}",
            color = colors.textSecondary,
            style = MonoMedium,
            modifier = Modifier.width(20.dp),
        )

        if (insert.type == SynthEngine.EffectType.None) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(TouchTargetMin)
                        .clip(MixerButtonShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.hairline, MixerButtonShape)
                        .clickable(role = Role.Button) { expanded = true }
                        .padding(horizontal = Spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Add FX",
                        tint = colors.amber,
                        modifier = Modifier.size(16.dp),
                    )
                    Text("Add FX", color = colors.textPrimary, style = LabelSmall)
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = colors.soot2,
            ) {
                SynthEngine.EffectType.entries
                    .filter { it != SynthEngine.EffectType.None }
                    .forEach { type ->
                        DropdownMenuItem(
                            text = { Text(type.name, color = colors.textPrimary, style = BodyMedium) },
                            onClick = {
                                onAdd(type)
                                expanded = false
                            },
                        )
                    }
            }
        } else {
            Text(
                text = insert.type.name,
                color = if (insert.bypass) colors.textDisabled else colors.textPrimary,
                style = BodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            SootTooltipBox(tooltipText = "Bypass effect") {
                SootToggle(
                    checked = insert.bypass,
                    onCheckedChange = { onBypass() },
                    label = "Byp",
                    role = SootToggleRole.Mute,
                    modifier =
                        Modifier.semantics {
                            contentDescription = "Bypass effect"
                            stateDescription = if (insert.bypass) "On" else "Off"
                        },
                )
            }

            SootTooltipBox(tooltipText = "Remove effect") {
                Box(
                    modifier =
                        Modifier
                            .size(TouchTargetMin)
                            .clip(MixerSmallShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.hairline, MixerSmallShape)
                            .clickable(role = Role.Button, onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (onMoveUp != null) {
                SootTooltipBox(tooltipText = "Move effect up") {
                    Box(
                        modifier =
                            Modifier
                                .size(TouchTargetMin)
                                .clip(MixerSmallShape)
                                .background(colors.soot0)
                                .border(BorderHairline, colors.hairline, MixerSmallShape)
                                .clickable(role = Role.Button, onClick = onMoveUp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowUp,
                            contentDescription = "Move up",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (onMoveDown != null) {
                SootTooltipBox(tooltipText = "Move effect down") {
                    Box(
                        modifier =
                            Modifier
                                .size(TouchTargetMin)
                                .clip(MixerSmallShape)
                                .background(colors.soot0)
                                .border(BorderHairline, colors.hairline, MixerSmallShape)
                                .clickable(role = Role.Button, onClick = onMoveDown),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "Move down",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationMixerContent(
    selectedParam: String?,
    automationPoints: List<AutomationPoint>,
    onParamSelect: (String?) -> Unit,
    onPointsUpdate: (List<AutomationPoint>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    var chosen by remember { mutableStateOf(selectedParam) }
    val writeArmed by com.jujidaw.engine.AutomationRecorderHub.writeArmed.collectAsStateWithLifecycle()

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Automation",
                color = colors.textPrimary,
                style = TitleLarge,
            )
            Box(
                modifier =
                    Modifier
                        .clip(MixerPanelShape)
                        .background(if (writeArmed) colors.amberSubtle else colors.soot0)
                        .border(BorderHairline, if (writeArmed) colors.amber else colors.hairline, MixerPanelShape)
                        .clickable(role = Role.Button) {
                            com.jujidaw.engine.AutomationRecorderHub.toggleWriteArmed()
                        }
                        .padding(horizontal = Spacing.sm, vertical = 6.dp)
                        .testTag("mixer-auto-write-toggle"),
            ) {
                Text(
                    text = if (writeArmed) "AUTO WRITE: ON" else "AUTO WRITE: OFF",
                    color = if (writeArmed) colors.amber else colors.textSecondary,
                    style = LabelSmall,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            AutomationParams.forEach { (id, label) ->
                val isSelected = chosen == id
                Box(
                    modifier =
                        Modifier
                            .height(TouchTargetMin)
                            .clip(MixerPanelShape)
                            .background(if (isSelected) colors.amberSubtle else colors.soot0)
                            .border(
                                BorderHairline,
                                if (isSelected) colors.amber else colors.hairline,
                                MixerPanelShape,
                            ).clickable(role = Role.Tab) {
                                chosen = id
                                onParamSelect(id)
                            }.padding(horizontal = Spacing.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) colors.amber else colors.textSecondary,
                        style = LabelSmall,
                        maxLines = 1,
                    )
                }
            }
        }

        if (chosen != null) {
            AutomationLaneOverlay(
                points = automationPoints,
                onPointsChange = onPointsUpdate,
                label = chosen!!,
                numSteps = 64,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(TouchTargetMin)
                    .clip(MixerPanelShape)
                    .background(colors.soot0)
                    .border(BorderHairline, colors.hairline, MixerPanelShape)
                    .clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Text("Close", color = colors.textPrimary, style = LabelSmall)
        }
    }
}

private fun formatDb(db: Float): String {
    if (!db.isFinite()) return "0.0 dB"
    return if (db <= -59.95f) "-inf dB" else String.format(Locale.US, "%.1f dB", db)
}

private fun formatPan(pan: Float): String {
    val pct = (pan.coerceIn(-1f, 1f) * 100f).roundToInt()
    return when {
        pct == 0 -> "C"
        pct < 0 -> "L${-pct}"
        else -> "R$pct"
    }
}
