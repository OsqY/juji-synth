@file:OptIn(ExperimentalFoundationApi::class)

package com.jujidaw.ui.sequencer

import androidx.compose.foundation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.model.PianoRollNote
import com.jujidaw.project.PadSessionStore
import com.jujidaw.ui.components.SootConfirmDialog
import com.jujidaw.project.FeluccaTrackState
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.ui.components.SootStepCell
import com.jujidaw.ui.components.padGroupColor
import com.jujidaw.ui.components.resolvePadDisplayLabel
import com.jujidaw.ui.components.resolvePadGroupRole
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.*
import kotlin.math.roundToInt

/**
 * Full-screen sequencer with pattern selector, step grid, and piano-roll editor.
 *
 * ### Usage
 * ```kotlin
 * SequencerScreen(
 *     viewModel = viewModel { SequencerViewModel(transportController) },
 *     modifier = Modifier.fillMaxSize()
 * )
 * ```
 *
 * ### TODO for integrator
 * - Provide a shared [TransportController] singleton when navigation wiring is added.
 * - Wire [SequencerScreen] into the bottom-navigation graph (Group 14).
 * - Per-track pitch assignment UI is not yet implemented; all tracks default to C4=60.
 * - Live keyboard/pad recording into the active pattern is not yet implemented.
 */
@Composable
fun SequencerScreen(
    viewModel: SequencerViewModel = viewModel(),
    modifier: Modifier = Modifier,
    onPlacePatternOnTimeline: ((Int) -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val padSettings by PadSessionStore.state.collectAsStateWithLifecycle()
    val padFeluccaStates by PadFeluccaSessionStore.padStates.collectAsStateWithLifecycle()
    var showTools by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    var showPasteConfirm by rememberSaveable { mutableStateOf(false) }
    val activePattern = uiState.patterns[uiState.selectedPatternId]
    val activePatternHasNotes =
        activePattern.tracks.any { track -> track.steps.any { it.active } } ||
            activePattern.preservedPadNotes.isNotEmpty() ||
            activePattern.pianoRollNotes.isNotEmpty()

    DisposableEffect(viewModel) {
        viewModel.enterSequencerMode()
        onDispose { viewModel.leaveSequencerMode() }
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .padding(Spacing.sm)
                .testTag("sequencer-root"),
    ) {
        SequencerTopBar(
            uiState = uiState,
            onSelectPattern = viewModel::selectPattern,
            onToggleViewMode = viewModel::toggleViewMode,
            toolsVisible = showTools,
            onToggleTools = { showTools = !showTools },
            onPlaceOnTimeline =
                if (onPlacePatternOnTimeline != null) {
                    { onPlacePatternOnTimeline(uiState.selectedPatternId) }
                } else {
                    null
                },
        )

        if (showTools) {
            Spacer(Modifier.height(Spacing.sm))
            SequencerTools(
                onCopy = viewModel::copyPattern,
                onPaste = {
                    if (activePatternHasNotes) {
                        showPasteConfirm = true
                    } else {
                        viewModel.pastePattern()
                    }
                },
                onClear = { showClearConfirm = true },
                onToggleAutomation = viewModel::toggleAutomation,
                showAutomation = uiState.showAutomation,
                pasteEnabled = uiState.copyBufferPattern != null,
            )
        }

        Spacer(Modifier.height(Spacing.sm))

        Box(modifier = Modifier.weight(1f).testTag("sequencer-editor")) {
            when (uiState.viewMode) {
                SequencerViewMode.STEP -> {
                    StepSequencerGrid(
                        pattern = uiState.patterns[uiState.selectedPatternId],
                        padSettings = padSettings,
                        padFeluccaStates = padFeluccaStates,
                        currentStep = uiState.currentStep,
                        isPlaying = uiState.isPlaying,
                        onStepToggle = viewModel::toggleStep,
                        onStepLongPress = viewModel::showVelocityEditor,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                SequencerViewMode.PIANO_ROLL -> {
                    SequencerPianoRoll(
                        notes = uiState.patterns[uiState.selectedPatternId].pianoRollNotes,
                        onNotesChange = viewModel::updatePianoRollNotes,
                        currentStep = uiState.currentStep,
                        isPlaying = uiState.isPlaying,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Automation lane overlay (piano-roll only, toggled)
        if (uiState.showAutomation && uiState.viewMode == SequencerViewMode.PIANO_ROLL) {
            AutomationLaneOverlay(
                points = uiState.automationPoints,
                onPointsChange = viewModel::updateAutomationPoints,
                label = uiState.selectedAutomationParam.label,
                numSteps = 64,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(Spacing.sm))

        // ── BOTTOM STEP RAIL ──
        StepRail(
            numSteps = 16,
            currentStep = uiState.currentStep,
            isPlaying = uiState.isPlaying,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // ── VELOCITY POPUP ──
    if (uiState.showVelocityPopup) {
        val pattern = uiState.patterns[uiState.selectedPatternId]
        val cell =
            pattern.tracks
                .getOrNull(uiState.velocityEditTrack)
                ?.steps
                ?.getOrNull(uiState.velocityEditStep)
        VelocityPopup(
            initialVelocity = cell?.velocity ?: 100,
            onVelocityChange = { vel ->
                viewModel.setStepVelocity(uiState.velocityEditTrack, uiState.velocityEditStep, vel)
            },
            onDismiss = viewModel::dismissVelocityEditor,
        )
    }

    if (showClearConfirm) {
        SootConfirmDialog(
            title = "Clear Pattern ${uiState.selectedPatternId + 1}?",
            message = "Remove all steps and notes from Pattern ${uiState.selectedPatternId + 1}?",
            confirmLabel = "Clear Pattern",
            onConfirm = {
                viewModel.clearPattern()
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false },
        )
    }

    if (showPasteConfirm) {
        SootConfirmDialog(
            title = "Paste Pattern?",
            message = "Overwrite existing notes in Pattern ${uiState.selectedPatternId + 1}?",
            confirmLabel = "Overwrite",
            onConfirm = {
                viewModel.pastePattern()
                showPasteConfirm = false
            },
            onDismiss = { showPasteConfirm = false },
        )
    }
}

// ═══════════════════════════════════════════════════════════════════
// TOP BAR
// ═══════════════════════════════════════════════════════════════════

@Composable
private fun SequencerTopBar(
    uiState: SequencerUiState,
    onSelectPattern: (Int) -> Unit,
    onToggleViewMode: () -> Unit,
    toolsVisible: Boolean,
    onToggleTools: () -> Unit,
    onPlaceOnTimeline: (() -> Unit)?,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TouchTargetMin)
                .clip(RoundedCornerShape(RadiusSm))
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, RoundedCornerShape(RadiusSm))
                .padding(horizontal = Spacing.xs)
                .testTag("sequencer-toolbar"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PatternSelector(
            selectedId = uiState.selectedPatternId,
            onSelect = onSelectPattern,
            modifier = Modifier.weight(1f).clipToBounds(),
        )
        Box(
            modifier =
                Modifier
                    .width(BorderHairline)
                    .height(24.dp)
                    .background(colors.hairlineSubtle),
        )
        if (onPlaceOnTimeline != null) {
            SequencerIconButton(
                icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                contentDescription = "Place pattern on Timeline",
                selected = true,
                onClick = onPlaceOnTimeline,
                modifier = Modifier.testTag("sequencer-place-timeline"),
            )
        }
        SequencerIconButton(
            icon = Icons.Filled.Dashboard,
            contentDescription = "Step sequencer",
            selected = uiState.viewMode == SequencerViewMode.STEP,
            onClick = { if (uiState.viewMode != SequencerViewMode.STEP) onToggleViewMode() },
            modifier = Modifier.testTag("sequencer-view-step"),
            role = Role.RadioButton,
            selectionAware = true,
        )
        SequencerIconButton(
            icon = Icons.Filled.MusicNote,
            contentDescription = "Piano roll",
            selected = uiState.viewMode == SequencerViewMode.PIANO_ROLL,
            onClick = { if (uiState.viewMode != SequencerViewMode.PIANO_ROLL) onToggleViewMode() },
            modifier = Modifier.testTag("sequencer-view-piano"),
            role = Role.RadioButton,
            selectionAware = true,
        )
        SequencerIconButton(
            icon = Icons.Outlined.Tune,
            contentDescription = if (toolsVisible) "Hide pattern tools" else "Show pattern tools",
            selected = toolsVisible,
            onClick = onToggleTools,
            modifier = Modifier.testTag("sequencer-tools-toggle"),
            selectionAware = true,
        )
    }
}

@Composable
private fun SequencerTools(
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onToggleAutomation: () -> Unit,
    showAutomation: Boolean,
    pasteEnabled: Boolean,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TouchTargetMin)
                .clip(RoundedCornerShape(RadiusSm))
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, RoundedCornerShape(RadiusSm))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xs)
                .testTag("sequencer-tools"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SequencerIconButton(
            icon = Icons.Outlined.GridOn,
            contentDescription = if (showAutomation) "Hide automation" else "Show automation",
            selected = showAutomation,
            onClick = onToggleAutomation,
            selectionAware = true,
        )
        SequencerIconButton(
            icon = Icons.Outlined.ContentCopy,
            contentDescription = "Copy pattern",
            onClick = onCopy,
            modifier = Modifier.testTag("sequencer-copy"),
        )
        SequencerIconButton(
            icon = Icons.Outlined.ContentPaste,
            contentDescription = "Paste pattern",
            enabled = pasteEnabled,
            onClick = onPaste,
            modifier = Modifier.testTag("sequencer-paste"),
        )
        SequencerIconButton(
            icon = Icons.Outlined.Delete,
            contentDescription = "Clear current pattern",
            destructive = true,
            onClick = onClear,
            modifier = Modifier.testTag("sequencer-clear"),
        )
    }
}

@Composable
private fun PatternSelector(
    selectedId: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val listState = rememberLazyListState()
    LaunchedEffect(selectedId) {
        listState.animateScrollToItem((selectedId - 1).coerceAtLeast(0))
    }
    LazyRow(
        state = listState,
        modifier = modifier.clipToBounds(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(16) { id ->
            val isSelected = id == selectedId
            Box(
                // Touch target (≥44dp); visual is the inner 32dp chip.
                modifier =
                    Modifier
                        .size(TouchTargetMin)
                        .testTag("sequencer-pattern-$id")
                        .selectable(selected = isSelected, onClick = { onSelect(id) }, role = Role.RadioButton),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 32.dp, height = 32.dp)
                            .clip(RoundedCornerShape(RadiusSm))
                            .background(if (isSelected) colors.amberSubtle else colors.soot0)
                            .border(
                                BorderHairline,
                                if (isSelected) colors.amber else colors.hairline,
                                RoundedCornerShape(RadiusSm),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${id + 1}",
                        color = if (isSelected) colors.amber else colors.textPrimary,
                        style = MonoMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SequencerIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    role: Role = Role.Button,
    selectionAware: Boolean = false,
) {
    val colors = SootTheme.colors
    val accent = if (destructive) colors.stateRecord else colors.amber
    SootTooltipBox(tooltipText = contentDescription) {
        Box(
            modifier =
                modifier
                    .size(TouchTargetMin)
                    .clip(RoundedCornerShape(RadiusSm))
                    .background(if (selected) accent.copy(alpha = 0.16f) else colors.soot0)
                    .border(
                        BorderHairline,
                        if (selected || destructive) accent else colors.hairline,
                        RoundedCornerShape(RadiusSm),
                    ).then(
                        if (selectionAware) {
                            Modifier.selectable(selected = selected, enabled = enabled, onClick = onClick, role = role)
                        } else {
                            Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
                        },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint =
                    when {
                        !enabled -> colors.textDisabled
                        selected || destructive -> accent
                        else -> colors.textPrimary
                    },
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════
// STEP SEQUENCER GRID
// ═══════════════════════════════════════════════════════════════════

@Composable
private fun StepSequencerGrid(
    pattern: SequencerPattern,
    padSettings: List<com.jujidaw.project.PadSettings>,
    padFeluccaStates: Map<Int, FeluccaTrackState>,
    currentStep: Int,
    isPlaying: Boolean,
    onStepToggle: (Int, Int) -> Unit,
    onStepLongPress: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val cellSize = StepCellSize.coerceAtLeast(TouchTargetMin)
    val labelColWidth = 72.dp

    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(RadiusSm))
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, RoundedCornerShape(RadiusSm))
                .verticalScroll(vScroll),
    ) {
        Box(modifier = Modifier.horizontalScroll(hScroll)) {
            Column(
                modifier = Modifier.padding(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Header row with 1-indexed step numbers aligned to SootStepCell columns
                Row(
                    modifier = Modifier.padding(start = labelColWidth),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (step in 0 until 16) {
                        val isCurrent = isPlaying && step == (currentStep % 16)
                        val isBeatLead = step % 4 == 0
                        Box(
                            modifier =
                                Modifier
                                    .width(cellSize)
                                    .height(22.dp)
                                    .background(
                                        if (isCurrent) colors.amberSubtle else Color.Transparent,
                                        RoundedCornerShape(RadiusXs),
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${step + 1}",
                                color =
                                    when {
                                        isCurrent -> colors.amber
                                        isBeatLead -> colors.textPrimary
                                        else -> colors.textSecondary
                                    },
                                style = MonoMedium,
                            )
                        }
                    }
                }

                // Grid body
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (track in 0 until 16) {
                        val pad = padSettings.getOrNull(track)
                        val isSynth = pad?.params?.synthMode == true
                        val feluccaState = padFeluccaStates[track]
                        val feluccaLabel =
                            feluccaState?.let {
                                "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}"
                            }
                        val displayLabel =
                            resolvePadDisplayLabel(
                                globalIndex = track,
                                padName = pad?.name.orEmpty(),
                                samplePath = pad?.samplePath.orEmpty(),
                                isSampleLoaded = !pad?.samplePath.isNullOrBlank(),
                                isSynthMode = isSynth,
                                synthPresetName = pad?.synthPresetName.orEmpty(),
                                feluccaLabel = feluccaLabel,
                            )
                        val rowColor =
                            padGroupColor(
                                resolvePadGroupRole(
                                    localPadIndex = track,
                                    displayLabel = displayLabel,
                                    isSynthMode = isSynth,
                                    isFelucca = feluccaState != null,
                                ),
                            )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .width(labelColWidth)
                                        .height(cellSize)
                                        .padding(end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .width(2.dp)
                                            .height(cellSize - 8.dp)
                                            .background(
                                                if (displayLabel.isNotBlank()) rowColor else rowColor.copy(alpha = 0.45f),
                                            ),
                                )
                                Column(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .padding(start = 5.dp),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = "A${track + 1}",
                                        color = colors.textSecondary,
                                        style = CaptionSmall,
                                        maxLines = 1,
                                    )
                                    if (displayLabel.isNotBlank()) {
                                        Text(
                                            text = displayLabel,
                                            color = colors.textPrimary,
                                            style = CaptionSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            for (step in 0 until 16) {
                                val cell =
                                    pattern.tracks
                                        .getOrNull(track)
                                        ?.steps
                                        ?.getOrNull(step)
                                val isActive = cell?.active == true
                                val isCurrent = isPlaying && step == (currentStep % 16)
                                val velocityFraction = ((cell?.velocity ?: 100).coerceIn(1, 127)) / 127f

                                SootStepCell(
                                    active = isActive,
                                    isCurrentStep = isCurrent,
                                    accentColor = rowColor,
                                    velocity = velocityFraction,
                                    isBeatStart = (step / 4) % 2 == 0,
                                    onToggle = { onStepToggle(track, step) },
                                    onLongClick = { onStepLongPress(track, step) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════
// PIANO ROLL (64 steps, C2–C6)
// ═══════════════════════════════════════════════════════════════════

@Composable
private fun SequencerPianoRoll(
    notes: List<PianoRollNote>,
    onNotesChange: (List<PianoRollNote>) -> Unit,
    currentStep: Int,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val startNote = 36 // C2
    val endNote = 84 // C6
    val noteNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val totalNotes = endNote - startNote + 1
    val numSteps = 64
    val cellWidthDp = 28.dp
    val cellHeightDp = 14.dp
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    var dragOp by remember { mutableStateOf<PianoRollDragOp?>(null) }
    var dragAccumulated by remember { mutableStateOf(Offset.Zero) }
    var velEditNote by remember { mutableStateOf<PianoRollNote?>(null) }

    val currentNotes by rememberUpdatedState(notes)
    val currentOnNotesChange by rememberUpdatedState(onNotesChange)

    Box(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header row
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 44.dp)
                        .horizontalScroll(hScroll),
            ) {
                for (col in 0 until numSteps) {
                    val isCurrent = isPlaying && col == (currentStep % numSteps)
                    Box(
                        modifier =
                            Modifier
                                .width(cellWidthDp)
                                .height(18.dp)
                                .background(
                                    if (isCurrent) {
                                        Primary.copy(alpha = 0.15f)
                                    } else {
                                        SurfaceContainer.copy(alpha = 0.3f)
                                    },
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$col",
                            color = if (isCurrent) Primary else OnSurfaceVariant,
                            style = CaptionSmall,
                        )
                    }
                }
            }

            // Grid body
            Row(modifier = Modifier.fillMaxWidth().weight(1f).testTag("sequencer-piano-grid")) {
                // Note labels
                Column(
                    modifier =
                        Modifier
                            .width(44.dp)
                            .verticalScroll(vScroll),
                ) {
                    for (note in endNote downTo startNote) {
                        val name = noteNames[note % 12]
                        val octave = (note / 12) - 1
                        val isC = name == "C"
                        Box(
                            modifier =
                                Modifier
                                    .height(cellHeightDp)
                                    .width(44.dp)
                                    .background(
                                        if (isC) {
                                            SurfaceContainer.copy(alpha = 0.3f)
                                        } else {
                                            Bg0
                                        },
                                    ),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Text(
                                if (isC) "$name$octave" else "",
                                color = OnSurfaceVariant,
                                style = CaptionSmall,
                                modifier = Modifier.padding(end = Spacing.sm),
                            )
                        }
                    }
                }

                // Scrollable grid with gestures
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .horizontalScroll(hScroll)
                            .verticalScroll(vScroll),
                ) {
                    Canvas(
                        modifier =
                            Modifier
                                .width(cellWidthDp * numSteps)
                                .height(cellHeightDp * totalNotes)
                                .pointerInput(notes, numSteps) {
                                    detectTapGestures(
                                        onTap = { offset ->
                                            val cellWpx = cellWidthDp.toPx()
                                            val cellHpx = cellHeightDp.toPx()
                                            val col = (offset.x / cellWpx).toInt().coerceIn(0, numSteps - 1)
                                            val row = (offset.y / cellHpx).toInt()
                                            val note = endNote - row

                                            velEditNote = null

                                            val existing =
                                                currentNotes.find { n ->
                                                    n.note == note &&
                                                        col >= n.startStep &&
                                                        col < n.startStep + n.duration
                                                }
                                            if (existing != null) {
                                                currentOnNotesChange(currentNotes - existing)
                                            } else {
                                                val newNote =
                                                    PianoRollNote(
                                                        note = note,
                                                        startStep = col.toFloat(),
                                                        duration = 1f,
                                                        velocity = 100,
                                                    )
                                                currentOnNotesChange(currentNotes + newNote)
                                            }
                                        },
                                        onLongPress = { offset ->
                                            val cellWpx = cellWidthDp.toPx()
                                            val cellHpx = cellHeightDp.toPx()
                                            val col = (offset.x / cellWpx).toFloat()
                                            val row = (offset.y / cellHpx).toInt()
                                            val note = endNote - row
                                            val hit =
                                                currentNotes.find { n ->
                                                    n.note == note &&
                                                        col >= n.startStep &&
                                                        col < n.startStep + n.duration
                                                }
                                            if (hit != null) velEditNote = hit
                                        },
                                    )
                                }.pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val cellWpx = cellWidthDp.toPx()
                                            val cellHpx = cellHeightDp.toPx()
                                            val col = (offset.x / cellWpx).toFloat()
                                            val row = (offset.y / cellHpx).toInt()
                                            val note = endNote - row
                                            val hitIdx =
                                                currentNotes.indexOfFirst { n ->
                                                    n.note == note &&
                                                        col >= n.startStep &&
                                                        col < n.startStep + n.duration
                                                }
                                            if (hitIdx >= 0) {
                                                val hitNote = currentNotes[hitIdx]
                                                val isRightEdge = col > hitNote.startStep + hitNote.duration * 0.75f
                                                dragOp =
                                                    PianoRollDragOp(
                                                        idx = hitIdx,
                                                        mode = if (isRightEdge) PianoRollDragMode.RESIZE else PianoRollDragMode.MOVE,
                                                        startStep = hitNote.startStep,
                                                        startNote = hitNote.note,
                                                        origDuration = hitNote.duration,
                                                    )
                                                dragAccumulated = Offset.Zero
                                                velEditNote = null
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            val op = dragOp ?: return@detectDragGestures
                                            change.consume()
                                            dragAccumulated += dragAmount
                                            val cellWpx = cellWidthDp.toPx()
                                            val cellHpx = cellHeightDp.toPx()
                                            val curNotes = currentNotes
                                            val note = curNotes.getOrNull(op.idx) ?: return@detectDragGestures
                                            val stepSnap = 0.5f

                                            when (op.mode) {
                                                PianoRollDragMode.MOVE -> {
                                                    val (clampedStep, newNoteVal) =
                                                        computePianoRollMove(
                                                            startStep = op.startStep,
                                                            startNote = op.startNote,
                                                            deltaX = dragAccumulated.x,
                                                            deltaY = dragAccumulated.y,
                                                            cellWidthPx = cellWpx,
                                                            cellHeightPx = cellHpx,
                                                            numSteps = numSteps,
                                                            minNote = startNote,
                                                            maxNote = endNote,
                                                            stepSnap = stepSnap,
                                                        )
                                                    val updated = note.copy(startStep = clampedStep, note = newNoteVal)
                                                    currentOnNotesChange(curNotes.toMutableList().apply { set(op.idx, updated) })
                                                }

                                                PianoRollDragMode.RESIZE -> {
                                                    val maxDur = (numSteps - op.startStep).coerceAtLeast(stepSnap)
                                                    val clampedDur =
                                                        computePianoRollResize(
                                                            origDuration = op.origDuration,
                                                            deltaX = dragAccumulated.x,
                                                            cellWidthPx = cellWpx,
                                                            maxDuration = maxDur,
                                                            stepSnap = stepSnap,
                                                        )
                                                    val updated = note.copy(duration = clampedDur)
                                                    currentOnNotesChange(curNotes.toMutableList().apply { set(op.idx, updated) })
                                                }
                                            }
                                        },
                                        onDragEnd = { dragOp = null; dragAccumulated = Offset.Zero },
                                        onDragCancel = { dragOp = null; dragAccumulated = Offset.Zero },
                                    )
                                },
                    ) {
                        val cellW = cellWidthDp.toPx()
                        val cellH = cellHeightDp.toPx()
                        val totalH = totalNotes * cellH
                        val totalW = numSteps * cellW

                        // Vertical grid lines
                        for (col in 0..numSteps) {
                            val x = col * cellW
                            val isBeat = col % 4 == 0
                            drawLine(
                                color = OutlineVariant.copy(alpha = if (isBeat) 0.4f else 0.15f),
                                start = Offset(x, 0f),
                                end = Offset(x, totalH),
                                strokeWidth = if (isBeat) 1.5f else 0.5f,
                            )
                        }
                        // Horizontal grid lines
                        for (row in 0..totalNotes) {
                            val y = row * cellH
                            val note = endNote - row
                            val isC = note % 12 == 0
                            drawLine(
                                color = OutlineVariant.copy(alpha = if (isC) 0.3f else 0.1f),
                                start = Offset(0f, y),
                                end = Offset(totalW, y),
                                strokeWidth = if (isC) 1f else 0.5f,
                            )
                        }

                        // Notes
                        for (noteData in notes) {
                            val row = endNote - noteData.note
                            val x = noteData.startStep * cellW
                            val y = row * cellH
                            val w = noteData.duration * cellW
                            val isSelected = velEditNote == noteData

                            drawRect(
                                color =
                                    when {
                                        noteData.muted -> Secondary.copy(alpha = 0.35f)
                                        isSelected -> Secondary.copy(alpha = 1f)
                                        else -> Secondary.copy(alpha = 0.7f)
                                    },
                                topLeft = Offset(x, y + 1f),
                                size = Size(w, cellH - 2f),
                            )
                            // Velocity overlay
                            val velAlpha = noteData.velocity / 255f
                            drawRect(
                                color = OnSurface.copy(alpha = velAlpha * 0.25f),
                                topLeft = Offset(x, y + 1f),
                                size = Size(w, cellH - 2f),
                            )
                            // Resize handle
                            if (w > cellW * 1.5f) {
                                drawLine(
                                    color = OnSurface.copy(alpha = 0.4f),
                                    start = Offset(x + w - 2f, y + 3f),
                                    end = Offset(x + w - 2f, y + cellH - 3f),
                                    strokeWidth = 1.5f,
                                )
                            }
                        }

                        // Playhead
                        if (isPlaying && currentStep >= 0) {
                            val stepInPattern = currentStep % numSteps
                            val playheadX = stepInPattern * cellW
                            drawLine(
                                color = Primary,
                                start = Offset(playheadX, 0f),
                                end = Offset(playheadX, totalH),
                                strokeWidth = 2f,
                            )
                        }
                    }
                }
            }
        }

        // Velocity editor overlay
        if (velEditNote != null) {
            val colors = SootTheme.colors
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .background(colors.soot2.copy(alpha = 0.96f), RoundedCornerShape(topStart = RadiusLg, topEnd = RadiusLg))
                        .border(BorderHairline, colors.hairline, RoundedCornerShape(topStart = RadiusLg, topEnd = RadiusLg))
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Vel: ${velEditNote!!.velocity}",
                        color = colors.textPrimary,
                        style = MonoMedium,
                        modifier = Modifier.width(56.dp),
                    )
                    Slider(
                        value = velEditNote!!.velocity.toFloat(),
                        onValueChange = { v ->
                            val currentNote = velEditNote ?: return@Slider
                            val newNote = currentNote.copy(velocity = v.roundToInt().coerceIn(0, 127))
                            val newList = currentNotes.map { if (it == currentNote) newNote else it }
                            currentOnNotesChange(newList)
                            velEditNote = newNote
                        },
                        valueRange = 0f..127f,
                        modifier = Modifier.weight(1f).padding(horizontal = Spacing.sm),
                        colors =
                            SliderDefaults.colors(
                                thumbColor = colors.amber,
                                activeTrackColor = colors.amber,
                                inactiveTrackColor = colors.soot0,
                            ),
                    )
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(RoundedCornerShape(RadiusSm))
                                .background(colors.soot0)
                                .border(BorderHairline, colors.amber.copy(alpha = 0.7f), RoundedCornerShape(RadiusSm))
                                .clickable(role = Role.Button) { velEditNote = null }
                                .padding(horizontal = Spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Done",
                            color = colors.amber,
                            style = LabelSmall,
                        )
                    }
                }
            }
        }
    }
}

private data class PianoRollDragOp(
    val idx: Int,
    val mode: PianoRollDragMode,
    val startStep: Float,
    val startNote: Int,
    val origDuration: Float,
)

private enum class PianoRollDragMode { MOVE, RESIZE }

// ═══════════════════════════════════════════════════════════════════
// BOTTOM STEP RAIL
// ═══════════════════════════════════════════════════════════════════

@Composable
private fun StepRail(
    numSteps: Int,
    currentStep: Int,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (step in 0 until numSteps) {
            val isCurrent = isPlaying && step == (currentStep % numSteps)
            Box(
                modifier =
                    Modifier
                        .size(width = 18.dp, height = 18.dp)
                        .clip(RoundedCornerShape(RadiusXs))
                        .background(if (isCurrent) colors.amber else colors.soot2)
                        .border(
                            BorderHairline,
                            if (isCurrent) colors.amber else colors.hairlineSubtle,
                            RoundedCornerShape(RadiusXs),
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${step + 1}",
                    color = if (isCurrent) colors.onAmber else colors.textSecondary,
                    style = CaptionSmall,
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════
// VELOCITY POPUP
// ═══════════════════════════════════════════════════════════════════

@Composable
private fun VelocityPopup(
    initialVelocity: Int,
    onVelocityChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    var velocity by remember(initialVelocity) { mutableIntStateOf(initialVelocity) }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(280.dp)
                    .clip(RoundedCornerShape(RadiusMd))
                    .background(colors.soot2)
                    .border(BorderHairline, colors.hairline, RoundedCornerShape(RadiusMd))
                    .padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Step Velocity",
                color = colors.amber,
                style = TitleLarge,
            )
            Spacer(Modifier.height(Spacing.lg))
            Text(
                "$velocity",
                color = colors.textPrimary,
                style = MonoLarge,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(Spacing.sm))
            Slider(
                value = velocity.toFloat(),
                onValueChange = {
                    velocity = it.roundToInt().coerceIn(0, 127)
                    onVelocityChange(velocity)
                },
                valueRange = 0f..127f,
                colors =
                    SliderDefaults.colors(
                        thumbColor = colors.amber,
                        activeTrackColor = colors.amber,
                        inactiveTrackColor = colors.soot0,
                    ),
            )
            Spacer(Modifier.height(Spacing.lg))
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(TouchTargetMin)
                        .clip(RoundedCornerShape(RadiusSm))
                        .background(colors.amberSubtle)
                        .border(BorderHairline, colors.amber, RoundedCornerShape(RadiusSm))
                        .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("Done", color = colors.amber, style = LabelSmall)
            }
        }
    }
}
