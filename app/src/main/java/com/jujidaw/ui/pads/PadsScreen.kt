package com.jujidaw.ui.pads

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.project.FeluccaTrackState
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadHitVisualBus
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.ui.components.SootConfirmDialog
import com.jujidaw.ui.components.SootDial
import com.jujidaw.ui.components.SootSegmentedControl
import com.jujidaw.ui.components.SootToggle
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.components.padGroupColor
import com.jujidaw.ui.components.resolvePadDisplayLabel
import com.jujidaw.ui.components.resolvePadGroupRole
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildFeluccaCatalogue
import com.jujidaw.ui.keyboard.padVisualIntensityFromNormalizedY
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderFocus
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.PadBankA
import com.jujidaw.ui.theme.PadBankB
import com.jujidaw.ui.theme.RadiusLg
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin
import java.util.Locale
import kotlinx.coroutines.delay

private val PadTileShape = RoundedCornerShape(RadiusSm)

/**
 * Deep Soot 4x4 velocity-sensitive drum & synth pad surface with bank A/B toggle,
 * collapsible sample/synth edit tools, and full Sound Catalogue integration.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PadsScreen(
    modifier: Modifier = Modifier,
    viewModel: PadsViewModel = viewModel(),
    onOpenPadCatalogue: ((Int) -> Unit)? = null,
    onOpenPadShape: ((Int) -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val padFeluccaStates by PadFeluccaSessionStore.padStates.collectAsStateWithLifecycle()
    val padSessionList by PadSessionStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showEditTools by rememberSaveable { mutableStateOf(false) }
    var showPadCatalogue by rememberSaveable { mutableStateOf(false) }
    var catalogueCategory by rememberSaveable { mutableStateOf("All") }
    var pendingImportUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showChopConfirm by rememberSaveable { mutableStateOf(false) }
    var chopSliceCount by rememberSaveable { mutableIntStateOf(16) }
    var showClearBankConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearPadConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    val pickAudio =
        rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) {
                if (state.padLoaded.getOrElse(state.currentBank * 16 + state.selectedPad) { false }) {
                    pendingImportUri = uri
                } else {
                    viewModel.importSample(context, uri)
                }
            }
        }

    val globalSelectedPad = state.currentBank * 16 + state.selectedPad
    val selectedBankLabel = if (state.currentBank == 0) "A" else "B"

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(colors.soot0)
                    .padding(Spacing.sm)
                    .testTag("pads-root"),
        ) {
            PadsToolbar(
                currentBank = state.currentBank,
                selectedPad = state.selectedPad,
                fullVelocity = state.fullVelocity,
                onBankChange = viewModel::setBank,
                onToggleFullVelocity = viewModel::toggleFullVelocity,
                toolsVisible = showEditTools,
                onToggleTools = { showEditTools = !showEditTools },
            )

            if (showEditTools) {
                Spacer(modifier = Modifier.height(Spacing.sm))
                PadsEditTools(
                    onImportClick = { pickAudio.launch("audio/*") },
                    onChopClick = {
                        if (state.padLoaded.getOrElse(globalSelectedPad) { false }) {
                            showChopConfirm = true
                        } else {
                            Toast.makeText(context, "No sample on selected pad", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onTimeStretchClick = viewModel::showTimeStretchDialog,
                    onEditClick = viewModel::showEditSheet,
                    onSynthClick = viewModel::toggleSelectedSynthMode,
                    onClearBankClick = { showClearBankConfirm = true },
                    isTimeStretching = state.isTimeStretching,
                    synthEnabled = state.padParams[globalSelectedPad].synthMode,
                )
            }

            Spacer(modifier = Modifier.height(Spacing.sm))

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(RadiusMd))
                        .background(colors.soot1)
                        .border(BorderHairline, colors.hairlineSubtle, RoundedCornerShape(RadiusMd))
                        .testTag("pads-grid"),
            ) {
                PadsGrid(
                    selectedPad = state.selectedPad,
                    padNames = state.padNames,
                    padLoaded = state.padLoaded,
                    padParams = state.padParams,
                    padSessionList = padSessionList,
                    padFeluccaStates = padFeluccaStates,
                    synthPresetNames = state.synthPresetNames,
                    currentBank = state.currentBank,
                    onPadDown = viewModel::onPadDown,
                    onPadUp = viewModel::releasePad,
                    onPadSelect = viewModel::selectPad,
                )
            }
        }

        if (onOpenPadCatalogue == null) {
            val feluccaCatalogueItems =
                remember {
                    buildFeluccaCatalogue(PadFeluccaSessionStore.descriptors())
                }
            val activePadFelucca = padFeluccaStates[globalSelectedPad]
            SoundCatalogueHost(
                visible = showPadCatalogue,
                presets = presets,
                activePresetName =
                    activePadFelucca?.let { "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}" }
                        ?: state.synthPresetNames.getOrElse(globalSelectedPad) { "" }.ifBlank { "Default" },
                selectedCategory = catalogueCategory,
                targetLabel = "Pad $selectedBankLabel${state.selectedPad + 1}",
                onSelectCategory = { catalogueCategory = it },
                onSelectPreset = { preset ->
                    viewModel.loadPadPreset(state.selectedPad, preset)
                    showPadCatalogue = false
                },
                onDeleteUserPreset = null,
                onRequestSavePreset = null,
                onDismiss = { showPadCatalogue = false },
                feluccaItems = feluccaCatalogueItems,
                activeFeluccaEngine = activePadFelucca?.engine,
                activeFeluccaPresetIndex = activePadFelucca?.presetIndex ?: -1,
                onSelectFeluccaItem = { item ->
                    if (viewModel.loadPadFeluccaPreset(state.selectedPad, item.engine, item.presetIndex, item.name)) {
                        showPadCatalogue = false
                    }
                },
            )
        }
    }

    if (state.showTimeStretchDialog) {
        TimeStretchDialog(
            padName = state.padNames.getOrElse(globalSelectedPad) { "Pad" },
            bpm = state.timeStretchBpm,
            originalBpm = state.timeStretchOriginalBpm,
            onBpmChange = viewModel::setTimeStretchBpm,
            onOriginalBpmChange = viewModel::setTimeStretchOriginalBpm,
            onConfirm = viewModel::applyTimeStretch,
            onDismiss = viewModel::dismissTimeStretchDialog,
        )
    }

    pendingImportUri?.let { uri ->
        val padName = state.padNames.getOrElse(globalSelectedPad) { "Pad" }
        SootConfirmDialog(
            title = "Replace Sample?",
            message = "Replace '$padName' on Pad $selectedBankLabel${state.selectedPad + 1}?",
            confirmLabel = "Replace",
            onConfirm = {
                viewModel.importSample(context, uri)
                pendingImportUri = null
            },
            onDismiss = { pendingImportUri = null },
        )
    }

    if (showChopConfirm) {
        val padName = state.padNames.getOrElse(globalSelectedPad) { "Sample" }
        SootConfirmDialog(
            title = "Chop Sample to Bank?",
            message =
                "Chop '$padName' into $chopSliceCount slices across Bank $selectedBankLabel? " +
                    "Existing pads in those slots will be overwritten.",
            confirmLabel = "Chop ($chopSliceCount)",
            onConfirm = {
                viewModel.chopSelectedPad(chopSliceCount)
                showChopConfirm = false
            },
            onDismiss = { showChopConfirm = false },
            extraContent = {
                SootSegmentedControl(
                    options = listOf("4", "8", "16"),
                    selectedIndex =
                        when (chopSliceCount) {
                            4 -> 0
                            8 -> 1
                            else -> 2
                        },
                    onSelect = { idx ->
                        chopSliceCount =
                            when (idx) {
                                0 -> 4
                                1 -> 8
                                else -> 16
                            }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        )
    }

    if (showClearBankConfirm) {
        SootConfirmDialog(
            title = "Clear Bank $selectedBankLabel?",
            message = "Clear all 16 pads (samples, slices, and synth mode) in Bank $selectedBankLabel?",
            confirmLabel = "Clear Bank",
            onConfirm = {
                viewModel.clearBank()
                showClearBankConfirm = false
            },
            onDismiss = { showClearBankConfirm = false },
        )
    }

    if (showClearPadConfirm) {
        SootConfirmDialog(
            title = "Clear Pad $selectedBankLabel${state.selectedPad + 1}?",
            message = "Unload the sample and reset Pad $selectedBankLabel${state.selectedPad + 1}?",
            confirmLabel = "Clear Pad",
            onConfirm = {
                viewModel.clearPad(state.selectedPad)
                showClearPadConfirm = false
                viewModel.dismissEditSheet()
            },
            onDismiss = { showClearPadConfirm = false },
        )
    }

    if (state.showEditSheet) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissEditSheet,
            containerColor = colors.soot2,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(topStart = RadiusLg, topEnd = RadiusLg),
        ) {
            PadEditSheet(
                padIndex = state.selectedPad,
                globalPadIndex = globalSelectedPad,
                params = state.padParams.getOrElse(globalSelectedPad) { PadParams() },
                padName = state.padNames.getOrElse(globalSelectedPad) { "Pad" },
                selectedPresetName = state.synthPresetNames.getOrElse(globalSelectedPad) { "" },
                onParamChange = viewModel::setPadParam,
                onParamDragEnd = viewModel::onPadParamDragEnd,
                onSliceDragEnd = viewModel::onSliceDragEnd,
                onSliceStartChange = viewModel::setSliceStart,
                onSliceEndChange = viewModel::setSliceEnd,
                onChokeGroupChange = viewModel::setChokeGroup,
                onBrowseCatalogue = {
                    viewModel.dismissEditSheet()
                    if (onOpenPadCatalogue != null) {
                        onOpenPadCatalogue(globalSelectedPad)
                    } else {
                        catalogueCategory = "All"
                        showPadCatalogue = true
                    }
                },
                onOpenShape =
                    if (onOpenPadShape != null) {
                        {
                            viewModel.dismissEditSheet()
                            onOpenPadShape(globalSelectedPad)
                        }
                    } else {
                        null
                    },
                onClearPad = { showClearPadConfirm = true },
            )
        }
    }
}

@Composable
private fun PadsToolbar(
    currentBank: Int,
    selectedPad: Int,
    fullVelocity: Boolean,
    onBankChange: (Int) -> Unit,
    onToggleFullVelocity: () -> Unit,
    toolsVisible: Boolean,
    onToggleTools: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(TouchTargetMin)
                .clip(PadTileShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, PadTileShape)
                .padding(horizontal = Spacing.xs)
                .testTag("pads-toolbar"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            BankButton(
                label = "A",
                selected = currentBank == 0,
                accentColor = PadBankA,
                onClick = { onBankChange(0) },
                tooltipText = "Bank A (Pads 1-16)",
                modifier = Modifier.testTag("pads-bank-a"),
            )
            BankButton(
                label = "B",
                selected = currentBank == 1,
                accentColor = PadBankB,
                onClick = { onBankChange(1) },
                tooltipText = "Bank B (Pads 17-32)",
                modifier = Modifier.testTag("pads-bank-b"),
            )
        }

        Text(
            text = "${if (currentBank == 0) "A" else "B"}${(selectedPad + 1).toString().padStart(2, '0')}",
            color = colors.amber,
            style = MonoLarge,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BankButton(
                label = "127",
                selected = fullVelocity,
                accentColor = colors.amber,
                onClick = onToggleFullVelocity,
                tooltipText = "Full velocity (127)",
                modifier = Modifier.testTag("pads-full-vel"),
            )
            ToolbarButton(
                icon = Icons.Outlined.Tune,
                contentDescription = if (toolsVisible) "Hide pad tools" else "Show pad tools",
                onClick = onToggleTools,
                active = toolsVisible,
                modifier = Modifier.testTag("pads-tools-toggle"),
            )
        }
    }
}

@Composable
private fun PadsEditTools(
    onImportClick: () -> Unit,
    onChopClick: () -> Unit,
    onTimeStretchClick: () -> Unit,
    onEditClick: () -> Unit,
    onSynthClick: () -> Unit,
    onClearBankClick: () -> Unit,
    isTimeStretching: Boolean,
    synthEnabled: Boolean,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(PadTileShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, PadTileShape)
                .padding(horizontal = Spacing.xs)
                .testTag("pads-edit-tools"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarButton(
            icon = Icons.Outlined.FileUpload,
            contentDescription = "Import sample",
            onClick = onImportClick,
            modifier = Modifier.testTag("pads-import"),
        )
        ToolbarButton(
            icon = Icons.Outlined.ContentCut,
            contentDescription = "Chop sample across bank",
            onClick = onChopClick,
            modifier = Modifier.testTag("pads-chop"),
        )
        ToolbarButton(
            icon = Icons.Outlined.Timer,
            contentDescription = "Time-stretch pad",
            onClick = onTimeStretchClick,
            enabled = !isTimeStretching,
        )
        ToolbarButton(
            icon = Icons.Outlined.AutoAwesome,
            contentDescription = if (synthEnabled) "Disable synth pad" else "Enable synth pad",
            onClick = onSynthClick,
            active = synthEnabled,
            modifier = Modifier.testTag("pads-synth"),
        )
        ToolbarButton(
            icon = Icons.Outlined.Tune,
            contentDescription = "Edit pad parameters",
            onClick = onEditClick,
            modifier = Modifier.testTag("pads-edit"),
        )
        ToolbarButton(
            icon = Icons.Outlined.DeleteOutline,
            contentDescription = "Clear current bank",
            onClick = onClearBankClick,
            destructive = true,
            modifier = Modifier.testTag("pads-clear-bank"),
        )
    }
}

@Composable
private fun BankButton(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tooltipText: String? = null,
) {
    val colors = SootTheme.colors
    val button: @Composable () -> Unit = {
        Box(
            modifier =
                modifier
                    .size(TouchTargetMin)
                    .clip(PadTileShape)
                    .background(if (selected) accentColor.copy(alpha = 0.16f) else colors.soot0)
                    .border(BorderHairline, if (selected) accentColor else colors.hairline, PadTileShape)
                    .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) accentColor else colors.textPrimary,
                style = LabelSmall,
                fontWeight = FontWeight.Bold,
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
private fun ToolbarButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    destructive: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val highlight = if (destructive) colors.stateRecord else colors.amber
    SootTooltipBox(tooltipText = contentDescription) {
        Box(
            modifier =
                modifier
                    .size(TouchTargetMin)
                    .clip(PadTileShape)
                    .background(
                        when {
                            !enabled -> colors.soot0.copy(alpha = 0.5f)
                            active -> colors.amberSubtle
                            else -> colors.soot0
                        },
                    )
                    .border(
                        BorderHairline,
                        when {
                            !enabled -> colors.hairlineSubtle
                            active || destructive -> highlight
                            else -> colors.hairline
                        },
                        PadTileShape,
                    ).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint =
                    when {
                        !enabled -> colors.textDisabled
                        active || destructive -> highlight
                        else -> colors.textPrimary
                    },
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PadsGrid(
    selectedPad: Int,
    padNames: List<String>,
    padLoaded: List<Boolean>,
    padParams: List<PadParams>,
    padSessionList: List<PadSettings>,
    padFeluccaStates: Map<Int, FeluccaTrackState>,
    synthPresetNames: List<String>,
    currentBank: Int,
    onPadDown: (Int, Float) -> Unit,
    onPadUp: (Int) -> Unit,
    onPadSelect: (Int) -> Unit,
) {
    val bankPrefix = if (currentBank == 0) "A" else "B"

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        for (row in 0 until 4) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                for (col in 0 until 4) {
                    val padIndex = row * 4 + col
                    val globalIndex = currentBank * 16 + padIndex
                    val name = padNames.getOrElse(globalIndex) { "Pad ${globalIndex + 1}" }
                    val samplePath = padSessionList.getOrNull(globalIndex)?.samplePath.orEmpty()
                    val isSynth = padParams.getOrNull(globalIndex)?.synthMode == true
                    val isSampleLoaded = padLoaded.getOrNull(globalIndex) == true
                    val presetName = synthPresetNames.getOrElse(globalIndex) { "" }
                    val feluccaState = padFeluccaStates[globalIndex]
                    val feluccaLabel =
                        feluccaState?.let {
                            "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}"
                        }
                    val displayLabel =
                        resolvePadDisplayLabel(
                            globalIndex = globalIndex,
                            padName = name,
                            samplePath = samplePath,
                            isSampleLoaded = isSampleLoaded,
                            isSynthMode = isSynth,
                            synthPresetName = presetName,
                            feluccaLabel = feluccaLabel,
                        )
                    val groupRole =
                        resolvePadGroupRole(
                            localPadIndex = padIndex,
                            displayLabel = displayLabel,
                            isSynthMode = isSynth,
                            isFelucca = feluccaState != null,
                        )
                    val groupColor = padGroupColor(groupRole)
                    val slotLabel = "$bankPrefix${padIndex + 1}"
                    val badgeText =
                        when {
                            isSynth && feluccaState != null -> "FEL"
                            isSynth -> "SYN"
                            isSampleLoaded -> "WAV"
                            else -> null
                        }
                    SamplerPad(
                        globalIndex = globalIndex,
                        slotLabel = slotLabel,
                        displayLabel = displayLabel,
                        badge = badgeText,
                        description =
                            if (displayLabel.isNotBlank()) {
                                "Bank $bankPrefix pad ${padIndex + 1}: $displayLabel"
                            } else {
                                "Bank $bankPrefix pad ${padIndex + 1}"
                            },
                        isSelected = padIndex == selectedPad,
                        isPopulated = isSynth || isSampleLoaded,
                        groupColor = groupColor,
                        onDown = { normalizedY -> onPadDown(padIndex, normalizedY) },
                        onUp = { onPadUp(padIndex) },
                        onSelect = { onPadSelect(padIndex) },
                        modifier = Modifier.weight(1f).testTag("pads-pad-$padIndex"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SamplerPad(
    globalIndex: Int,
    slotLabel: String,
    displayLabel: String,
    badge: String?,
    description: String,
    isSelected: Boolean,
    isPopulated: Boolean,
    groupColor: Color,
    onDown: (Float) -> Unit,
    onUp: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    var isPressed by remember(globalIndex) { mutableStateOf(false) }

    val latestOnDown by rememberUpdatedState(onDown)
    val latestOnUp by rememberUpdatedState(onUp)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val hitCount by PadHitVisualBus.hitCountFlow(globalIndex).collectAsStateWithLifecycle()
    val flashAlpha = remember(globalIndex) { Animatable(0f) }
    var lastHandledHit by remember(globalIndex) { mutableLongStateOf(hitCount) }

    LaunchedEffect(hitCount) {
        if (hitCount > lastHandledHit) {
            lastHandledHit = hitCount
            flashAlpha.snapTo(1f)
            flashAlpha.animateTo(0f, animationSpec = tween(durationMillis = 110))
        }
    }

    val surfaceTintAlpha =
        when {
            isPressed -> 0.26f
            isPopulated -> 0.10f
            else -> 0.03f
        }
    val borderColor =
        when {
            isSelected || isPressed -> colors.amber
            else -> colors.hairline
        }
    val flashColor = colors.amber

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .clip(PadTileShape)
                .background(colors.soot2, PadTileShape)
                .background(groupColor.copy(alpha = surfaceTintAlpha), PadTileShape)
                .border(BorderHairline, borderColor, PadTileShape)
                .drawWithContent {
                    drawContent()
                    val f = flashAlpha.value
                    if (f > 0.005f) {
                        val radiusPx = RadiusSm.toPx()
                        val strokePx = BorderFocus.toPx()
                        drawRoundRect(
                            color = flashColor.copy(alpha = f * 0.28f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                        drawRoundRect(
                            color = flashColor.copy(alpha = f * 0.95f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx),
                        )
                    }
                }
                .semantics {
                    contentDescription = description
                    selected = isSelected
                    role = Role.Button
                    onClick(label = "Play pad") {
                        latestOnSelect()
                        latestOnDown(0.5f)
                        latestOnUp()
                        true
                    }
                }
                .pointerInput(globalIndex) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val normalizedY = if (size.height > 0) (down.position.y / size.height).coerceIn(0f, 1f) else 0.5f
                        isPressed = true
                        latestOnSelect()
                        latestOnDown(normalizedY)
                        down.consume()

                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.find { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                            }
                        } finally {
                            isPressed = false
                            latestOnUp()
                        }
                    }
                },
    ) {
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(if (isPopulated) groupColor else groupColor.copy(alpha = 0.45f)),
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(start = Spacing.xs, end = Spacing.xs, top = 6.dp, bottom = Spacing.xs),
        ) {
            Row(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = slotLabel,
                    color = if (isSelected || isPressed) colors.amber else colors.textSecondary,
                    style = MonoMedium,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (badge != null) {
                        Text(
                            text = badge,
                            color = if (isPressed) colors.amber else colors.textSecondary,
                            style = CaptionSmall,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier =
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isPressed -> colors.amber
                                        isPopulated -> groupColor
                                        else -> colors.hairline
                                    },
                                ),
                    )
                }
            }
            if (displayLabel.isNotBlank()) {
                Text(
                    text = displayLabel,
                    color = if (isSelected || isPressed) colors.textPrimary else colors.textSecondary,
                    style = LabelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }
    }
}

@Composable
private fun TimeStretchDialog(
    padName: String,
    bpm: String,
    originalBpm: String,
    onBpmChange: (String) -> Unit,
    onOriginalBpmChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SootTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.soot2,
        title = { Text("Time-Stretch Pad", color = colors.textPrimary, style = TitleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    "Stretches & replaces '$padName' in-place. Target BPM:",
                    color = colors.textSecondary,
                    style = CaptionSmall,
                )
                OutlinedTextField(
                    value = originalBpm,
                    onValueChange = onOriginalBpmChange,
                    label = { Text("Original BPM", color = colors.textSecondary) },
                    singleLine = true,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.amber,
                            unfocusedBorderColor = colors.hairline,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                )
                OutlinedTextField(
                    value = bpm,
                    onValueChange = onBpmChange,
                    label = { Text("Target BPM", color = colors.textSecondary) },
                    singleLine = true,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.amber,
                            unfocusedBorderColor = colors.hairline,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Apply", color = colors.amber, style = LabelSmall)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textSecondary, style = LabelSmall)
            }
        },
    )
}

@Composable
private fun PadEditSheet(
    padIndex: Int,
    globalPadIndex: Int,
    params: PadParams,
    padName: String,
    selectedPresetName: String,
    onParamChange: (Int, Int, Float) -> Unit,
    onParamDragEnd: (Int, Int) -> Unit = { _, _ -> },
    onSliceDragEnd: (Int) -> Unit = {},
    onSliceStartChange: (Int, Float) -> Unit,
    onSliceEndChange: (Int, Float) -> Unit,
    onChokeGroupChange: (Int, Int) -> Unit,
    onBrowseCatalogue: () -> Unit,
    onOpenShape: (() -> Unit)?,
    onClearPad: () -> Unit,
) {
    val colors = SootTheme.colors
    val modeOptions = remember { listOf("Sample", "Synth") }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(Spacing.lg)
                .testTag("pad-edit-sheet"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            text = "$padName (Pad ${globalPadIndex + 1})",
            color = colors.textPrimary,
            style = TitleLarge,
        )

        SootSegmentedControl(
            options = modeOptions,
            selectedIndex = if (params.synthMode) 1 else 0,
            onSelect = { idx -> onParamChange(padIndex, PadParamIds.SYNTH_MODE, if (idx == 1) 1f else 0f) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (params.synthMode) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .clip(PadTileShape)
                        .background(colors.soot0)
                        .border(BorderHairline, colors.amber.copy(alpha = 0.7f), PadTileShape)
                        .clickable(role = Role.Button, onClick = onBrowseCatalogue)
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                        .testTag("pad-edit-browse-catalogue"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Outlined.LibraryMusic,
                    contentDescription = null,
                    tint = colors.amber,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedPresetName.ifBlank { "Default Synth Sound" },
                        style = BodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Browse Juji & Felucca synth sounds",
                        style = CaptionSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                    )
                }
                Text("Browse", style = LabelSmall, color = colors.amber)
            }

            if (onOpenShape != null) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = TouchTargetMin)
                            .clip(PadTileShape)
                            .background(colors.soot0)
                            .border(BorderHairline, colors.hairline, PadTileShape)
                            .clickable(role = Role.Button, onClick = onOpenShape)
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                            .testTag("pad-edit-open-shape"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = colors.signalTeal,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Edit in Shape",
                            style = BodyMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = "Adjust synth knobs & parameters",
                            style = CaptionSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                    Text("Shape", style = LabelSmall, color = colors.signalTeal)
                }
            }
        }

        if (params.synthMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                SootDial(
                    value = params.volume.coerceIn(0f, 1f),
                    onValueChange = { onParamChange(padIndex, PadParamIds.VOLUME, it) },
                    onDragEnd = { onParamDragEnd(padIndex, PadParamIds.VOLUME) },
                    label = "Volume",
                    valueText = "${(params.volume.coerceIn(0f, 1f) * 100f).toInt()}%",
                    defaultValue = 1f,
                    accentColor = colors.amber,
                    modifier = Modifier.testTag("pad-edit-synth-volume"),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SootDial(
                        value = ((params.pitch + 24f) / 48f).coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.PITCH, it * 48f - 24f) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.PITCH) },
                        label = "Tune",
                        valueText = String.format(Locale.US, "%.1f", params.pitch),
                        defaultValue = 0.5f,
                        accentColor = colors.amber,
                    )
                    SootDial(
                        value = params.volume.coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.VOLUME, it) },
                    onDragEnd = { onParamDragEnd(padIndex, PadParamIds.VOLUME) },
                        label = "Volume",
                        valueText = "${(params.volume.coerceIn(0f, 1f) * 100f).toInt()}%",
                        defaultValue = 0.85f,
                        accentColor = colors.amber,
                    )
                    SootDial(
                        value = ((params.pan + 1f) / 2f).coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.PAN, it * 2f - 1f) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.PAN) },
                        label = "Pan",
                        valueText = "${(params.pan * 100f).toInt()}",
                        defaultValue = 0.5f,
                        accentColor = colors.signalTeal,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SootDial(
                        value = params.attack.coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.ATTACK, it) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.ATTACK) },
                        label = "Attack",
                        valueText = String.format(Locale.US, "%.2f", params.attack),
                        defaultValue = 0.01f,
                        accentColor = colors.amber,
                    )
                    SootDial(
                        value = params.release.coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.RELEASE, it) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.RELEASE) },
                        label = "Release",
                        valueText = String.format(Locale.US, "%.2f", params.release),
                        defaultValue = 0.25f,
                        accentColor = colors.amber,
                    )
                    SootDial(
                        value = params.filterCutoff.coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.FILTER_CUTOFF, it) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.FILTER_CUTOFF) },
                        label = "Filter",
                        valueText = "${(params.filterCutoff.coerceIn(0f, 1f) * 100f).toInt()}%",
                        defaultValue = 1f,
                        accentColor = colors.signalTeal,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SootDial(
                        value = params.filterResonance.coerceIn(0f, 1f),
                        onValueChange = { onParamChange(padIndex, PadParamIds.FILTER_RESONANCE, it) },
                        onDragEnd = { onParamDragEnd(padIndex, PadParamIds.FILTER_RESONANCE) },
                        label = "Resonance",
                        valueText = "${(params.filterResonance.coerceIn(0f, 1f) * 100f).toInt()}%",
                        defaultValue = 0f,
                        accentColor = colors.signalTeal,
                    )
                }
            }
        }

        if (!params.synthMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                SootToggle(
                    checked = params.reverse,
                    onCheckedChange = { onParamChange(padIndex, PadParamIds.REVERSE, if (it) 1f else 0f) },
                    label = "Reverse",
                    modifier = Modifier.weight(1f),
                )
                SootToggle(
                    checked = params.oneShot,
                    onCheckedChange = { onParamChange(padIndex, PadParamIds.ONE_SHOT, if (it) 1f else 0f) },
                    label = "One-Shot",
                    modifier = Modifier.weight(1f),
                )
                SootToggle(
                    checked = params.useFilter,
                    onCheckedChange = { onParamChange(padIndex, PadParamIds.USE_FILTER, if (it) 1f else 0f) },
                    label = "Filter",
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text("Sample Trim", color = colors.textSecondary, style = LabelSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Start", color = colors.textSecondary, style = CaptionSmall, modifier = Modifier.width(36.dp))
                    Slider(
                        value = params.sliceStart,
                        onValueChange = { onSliceStartChange(padIndex, it) },
                        onValueChangeFinished = { onSliceDragEnd(padIndex) },
                        modifier = Modifier.weight(1f),
                        colors =
                            SliderDefaults.colors(
                                thumbColor = colors.amber,
                                activeTrackColor = colors.amber,
                                inactiveTrackColor = colors.hairline,
                            ),
                    )
                    Text(
                        "${(params.sliceStart * 100f).toInt()}%",
                        color = colors.textPrimary,
                        style = MonoMedium,
                        modifier = Modifier.width(40.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("End", color = colors.textSecondary, style = CaptionSmall, modifier = Modifier.width(36.dp))
                    Slider(
                        value = params.sliceEnd.coerceAtLeast(params.sliceStart),
                        onValueChange = { onSliceEndChange(padIndex, it.coerceAtLeast(params.sliceStart)) },
                        onValueChangeFinished = { onSliceDragEnd(padIndex) },
                        modifier = Modifier.weight(1f),
                        colors =
                            SliderDefaults.colors(
                                thumbColor = colors.amber,
                                activeTrackColor = colors.amber,
                                inactiveTrackColor = colors.hairline,
                            ),
                    )
                    Text(
                        "${(params.sliceEnd * 100f).toInt()}%",
                        color = colors.textPrimary,
                        style = MonoMedium,
                        modifier = Modifier.width(40.dp),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Root Note", color = colors.textSecondary, style = LabelSmall)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepperBox(label = "-") {
                        val newNote = (params.synthRootNote - 1).coerceAtLeast(0)
                        onParamChange(padIndex, PadParamIds.SYNTH_ROOT_NOTE, newNote.toFloat())
                    }
                    Text(
                        text = midiNoteName(params.synthRootNote),
                        color = colors.textPrimary,
                        style = MonoMedium,
                        modifier = Modifier.width(48.dp),
                        maxLines = 1,
                    )
                    StepperBox(label = "+") {
                        val newNote = (params.synthRootNote + 1).coerceAtMost(127)
                        onParamChange(padIndex, PadParamIds.SYNTH_ROOT_NOTE, newNote.toFloat())
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Choke Group", color = colors.textSecondary, style = LabelSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepperBox(label = "-") {
                    onChokeGroupChange(padIndex, (params.chokeGroup - 1).coerceAtLeast(0))
                }
                Text(
                    text = if (params.chokeGroup == 0) "Off" else "${params.chokeGroup}",
                    color = colors.textPrimary,
                    style = MonoMedium,
                    modifier = Modifier.width(36.dp),
                    maxLines = 1,
                )
                StepperBox(label = "+") {
                    onChokeGroupChange(padIndex, params.chokeGroup + 1)
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(PadTileShape)
                    .background(colors.soot0)
                    .border(BorderHairline, colors.stateRecord.copy(alpha = 0.7f), PadTileShape)
                    .clickable(role = Role.Button, onClick = onClearPad)
                    .testTag("pad-edit-clear"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Clear Pad",
                color = colors.stateRecord,
                style = LabelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun StepperBox(
    label: String,
    onClick: () -> Unit,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            Modifier
                .size(TouchTargetMin)
                .clip(PadTileShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, PadTileShape)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = colors.textPrimary,
            style = BodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private fun midiNoteName(note: Int): String {
    val clamped = note.coerceIn(0, 127)
    val octave = (clamped / 12) - 1
    val name = noteNames[clamped % 12]
    return "$name$octave"
}
