package com.jujidaw.ui.synth

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.model.MidiLearnMode
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.TrackInstrumentKind
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.create.SootSavePresetDialog
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildFeluccaCatalogue
import com.jujidaw.ui.felucca.FeluccaDeviceStore
import com.jujidaw.ui.felucca.FeluccaDeviceView
import com.jujidaw.ui.pads.PadParamIds
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val SynthControlShape = RoundedCornerShape(RadiusSm)
private val SHAPE_INSTRUMENT_OPTIONS =
    listOf(
        Triple(TrackInstrumentKind.SUBTRACTIVE, "Juji Synth", "shape-instrument-subtractive"),
        Triple(TrackInstrumentKind.FELUCCA, "Felucca", "shape-instrument-felucca"),
    )

/**
 * Synth shape screen hosting Macro View up front plus structured deep synthesis sub-tabs
 * (`Macros`, `Osc`, `Filter`, `Env`, `LFO`, `FX`, `Mod`) in Deep Soot + Warm Amber styling.
 */
@Composable
fun SynthScreen(
    viewModel: SynthViewModel = viewModel(),
    modifier: Modifier = Modifier,
    onOpenSoundCatalogue: (() -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val trackFeluccaStates by FeluccaTrackSessionStore.trackStates.collectAsStateWithLifecycle()
    val padFeluccaStates by PadFeluccaSessionStore.padStates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showTargetPicker by rememberSaveable { mutableStateOf(false) }
    var activeTab by rememberSaveable { mutableStateOf(SynthSectionTab.MACROS) }
    var feluccaLearnMode by rememberSaveable { mutableStateOf(false) }
    var miniKeysExpanded by rememberSaveable { mutableStateOf(false) }

    val isTrackTarget = uiState.selectedPadIndex < 0
    val activeSource =
        if (isTrackTarget) {
            trackSources[uiState.selectedTrack] ?: TrackInstrumentRegistry.sourceForTrack(uiState.selectedTrack)
        } else {
            if (padFeluccaStates.containsKey(uiState.selectedPadIndex)) {
                TrackSoundSource.Felucca
            } else {
                TrackSoundSource.Subtractive
            }
        }
    val activeInstrument =
        if (activeSource is TrackSoundSource.Felucca) {
            TrackInstrumentKind.FELUCCA
        } else {
            TrackInstrumentKind.SUBTRACTIVE
        }
    val isFelucca = activeInstrument == TrackInstrumentKind.FELUCCA
    val activeFeluccaState =
        when {
            !isFelucca -> null
            isTrackTarget -> trackFeluccaStates[uiState.selectedTrack]
            else -> padFeluccaStates[uiState.selectedPadIndex]
        }

    LaunchedEffect(uiState.selectedTrack, uiState.selectedPadIndex, isFelucca) {
        feluccaLearnMode = false
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.releaseAllPreviewNotes() }
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.setMidiMappingStore(MidiMappingStore(context))
    }

    val midiRouter = remember(context) { (context.applicationContext as? JujiDawApp)?.midiRouter }

    LaunchedEffect(midiRouter, isFelucca, uiState.midiLearnState) {
        val router = midiRouter ?: return@LaunchedEffect
        val learnState = uiState.midiLearnState
        val selectedParam = learnState.selectedParamId
        if (!isFelucca && learnState.mode == MidiLearnMode.CONTROL_SELECTED && selectedParam != null) {
            router.startLearn(MidiTarget.SynthParam(selectedParam))
        } else if (router.learnTarget is MidiTarget.SynthParam) {
            router.stopLearn()
        }
    }

    val currentLearnState by rememberUpdatedState(uiState.midiLearnState)
    val latestIsFelucca by rememberUpdatedState(isFelucca)
    DisposableEffect(midiRouter) {
        val router = midiRouter
        if (router != null) {
            val listener: (Int, MidiTarget, Float) -> Unit = { ccNumber, target, value ->
                if (!latestIsFelucca && target is MidiTarget.SynthParam) {
                    val learnState = currentLearnState
                    if (learnState.mode == MidiLearnMode.CONTROL_SELECTED && learnState.selectedParamId == target.paramId) {
                        viewModel.onMidiLearnCaptured(ccNumber, target.paramId, value)
                    }
                }
            }
            router.addLearnCapturedListener(listener)
            onDispose {
                if (router.learnTarget is MidiTarget.SynthParam) {
                    router.stopLearn()
                }
                router.removeLearnCapturedListener(listener)
            }
        } else {
            onDispose {}
        }
    }

    val feluccaSupportsMidiLearn = isTrackTarget
    val learnMode =
        if (isFelucca) {
            feluccaLearnMode && feluccaSupportsMidiLearn
        } else {
            uiState.midiLearnState.mode != MidiLearnMode.IDLE
        }
    val selectedParamId = uiState.midiLearnState.selectedParamId
    val targetLabel =
        if (isTrackTarget) {
            "Track ${uiState.selectedTrack + 1}"
        } else {
            val bank = if (uiState.selectedPadIndex < 16) "A" else "B"
            "Pad $bank${uiState.selectedPadIndex % 16 + 1}"
        }
    val feluccaCatalogueItems =
        remember {
            buildFeluccaCatalogue(FeluccaTrackSessionStore.descriptors())
        }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("synth-root"),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(colors.soot1)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                SynthToolbar(
                    selectedTrack = uiState.selectedTrack,
                    selectedPadIndex = uiState.selectedPadIndex,
                    learnMode = learnMode,
                    targetsVisible = showTargetPicker,
                    saveEnabled = !isFelucca,
                    onToggleTargets = { showTargetPicker = !showTargetPicker },
                    onToggleMidiLearn = {
                        if (isFelucca) {
                            if (uiState.midiLearnState.mode != MidiLearnMode.IDLE) {
                                viewModel.clearMidiLearn()
                            }
                            feluccaLearnMode =
                                if (feluccaSupportsMidiLearn) !feluccaLearnMode else false
                        } else {
                            feluccaLearnMode = false
                            viewModel.toggleMidiLearn()
                        }
                    },
                    onShowPresets = {
                        if (onOpenSoundCatalogue != null) {
                            onOpenSoundCatalogue()
                        } else {
                            viewModel.showPresetBrowser(true)
                        }
                    },
                    onShowSave = {
                        if (!isFelucca) {
                            viewModel.showSaveDialog(true)
                        }
                    },
                    onPanic = {
                        SynthEngine.panic()
                        for (track in 0 until 16) {
                            FeluccaTrackSessionStore.allNotesOff(track, hard = true)
                        }
                        TrackInstrumentRegistry.panicAll()
                        Toast.makeText(context, "Panic! All sound stopped", Toast.LENGTH_SHORT).show()
                    },
                )

                if (showTargetPicker) {
                    SynthTargetPicker(
                        selectedTrack = uiState.selectedTrack,
                        selectedPadIndex = uiState.selectedPadIndex,
                        onSelectTrack = viewModel::selectTrack,
                        onSelectGlobal = { viewModel.selectTrack(uiState.selectedTrack) },
                        onSelectPad = viewModel::selectPad,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (isTrackTarget) {
                            ShapeInstrumentSwitcher(
                                activeInstrument = activeInstrument,
                                onSelectInstrument = { kind ->
                                    if (kind == activeInstrument) return@ShapeInstrumentSwitcher
                                    viewModel.releaseAllPreviewNotes()
                                    if (kind == TrackInstrumentKind.FELUCCA) {
                                        val acquired =
                                            TrackInstrumentRegistry.setTrackSource(
                                                uiState.selectedTrack,
                                                TrackSoundSource.Felucca,
                                            )
                                        if (acquired) {
                                            if (uiState.midiLearnState.mode != MidiLearnMode.IDLE) {
                                                viewModel.clearMidiLearn()
                                            }
                                            feluccaLearnMode = false
                                            ActiveTrackStore.selectTrack(uiState.selectedTrack, focusTrack = true)
                                        } else {
                                            Toast.makeText(context, "All 8 Felucca slots in use", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        feluccaLearnMode = false
                                        TrackInstrumentRegistry.setTrackSource(
                                            uiState.selectedTrack,
                                            TrackSoundSource.Subtractive,
                                        )
                                        ActiveTrackStore.selectTrack(uiState.selectedTrack, focusTrack = true)
                                    }
                                },
                            )
                        } else {
                            ShapePadTargetBanner(
                                targetLabel = targetLabel,
                                trackIndex = uiState.selectedTrack,
                                onBackToTrack = { viewModel.selectTrack(uiState.selectedTrack) },
                            )
                        }
                    }
                    ShapePreviewToolbarControls(
                        miniKeysExpanded = miniKeysExpanded,
                        onToggleMiniKeys = {
                            if (miniKeysExpanded) {
                                viewModel.releaseAllPreviewNotes()
                            }
                            miniKeysExpanded = !miniKeysExpanded
                        },
                        onNoteOn = viewModel::previewNoteOn,
                        onNoteOff = viewModel::previewNoteOff,
                    )
                }

                if (!isFelucca) {
                    SynthSectionTabStrip(
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it },
                    )
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(BorderHairline)
                        .background(colors.hairline),
            )

            if (isFelucca) {
                FeluccaDeviceView(
                    trackIndex = if (isTrackTarget) uiState.selectedTrack else uiState.selectedPadIndex,
                    store = if (isTrackTarget) FeluccaDeviceStore.Session else FeluccaDeviceStore.Pads,
                    midiLearnMode = if (isTrackTarget) feluccaLearnMode else false,
                    onMidiLearnModeChange = { feluccaLearnMode = it },
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                )
            } else {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    when (activeTab) {
                        SynthSectionTab.MACROS ->
                            SynthMacroView(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.OSC ->
                            SynthOscTab(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.FILTER ->
                            SynthFilterTab(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.ENV ->
                            SynthEnvTab(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.LFO ->
                            SynthLfoTab(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.FX ->
                            SynthFxTab(
                                state = uiState.synthState,
                                onStateChange = viewModel::updateSynthState,
                                learnMode = learnMode,
                                selectedParamId = selectedParamId,
                                onLearnSelect = viewModel::selectParamForLearn,
                            )
                        SynthSectionTab.MOD ->
                            SynthModTab(
                                routes = uiState.synthState.modulationRoutes,
                                onRouteChange = viewModel::updateModulationRoute,
                            )
                    }
                }
            }

            if (miniKeysExpanded) {
                ShapeMiniKeyboardStrip(
                    resetKey =
                        listOf(
                            uiState.selectedTrack,
                            uiState.selectedPadIndex,
                            activeInstrument,
                            uiState.activePresetName,
                            activeFeluccaState?.presetIndex,
                        ),
                    onNoteOn = viewModel::previewNoteOn,
                    onNoteOff = viewModel::previewNoteOff,
                    onClose = {
                        viewModel.releaseAllPreviewNotes()
                        miniKeysExpanded = false
                    },
                )
            }
        }

        // Standalone catalogue & save fallback when SynthScreen is mounted outside MainScreen (e.g. unit/UI harnesses).
        if (onOpenSoundCatalogue == null) {
            SoundCatalogueHost(
                visible = uiState.showPresetBrowser,
                presets = presets,
                activePresetName =
                    activeFeluccaState?.let { "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}" }
                        ?: uiState.activePresetName,
                activePresetId = if (isFelucca) null else uiState.activePresetId,
                selectedCategory = uiState.presetCategory,
                targetLabel = targetLabel,
                onSelectCategory = viewModel::setPresetCategory,
                onSelectPreset = { preset ->
                    viewModel.releaseAllPreviewNotes()
                    if (isTrackTarget && isFelucca) {
                        TrackInstrumentRegistry.setTrackSource(
                            uiState.selectedTrack,
                            TrackSoundSource.Subtractive,
                        )
                    }
                    viewModel.loadPreset(preset)
                    if (isTrackTarget) {
                        ActiveTrackStore.selectTrack(uiState.selectedTrack, focusTrack = true)
                    }
                },
                onDeleteUserPreset = viewModel::deleteUserPreset,
                onRequestSavePreset = if (isFelucca) null else { { viewModel.showSaveDialog(true) } },
                onDismiss = { viewModel.showPresetBrowser(false) },
                feluccaItems = feluccaCatalogueItems,
                activeFeluccaEngine = activeFeluccaState?.engine,
                activeFeluccaPresetIndex = activeFeluccaState?.presetIndex ?: -1,
                onSelectFeluccaItem = { item ->
                    viewModel.releaseAllPreviewNotes()
                    if (isTrackTarget) {
                        val acquired =
                            TrackInstrumentRegistry.setTrackSource(
                                uiState.selectedTrack,
                                TrackSoundSource.Felucca,
                            )
                        if (acquired) {
                            FeluccaTrackSessionStore.selectEngine(
                                uiState.selectedTrack,
                                item.engine,
                                item.presetIndex,
                            )
                            ActiveTrackStore.selectTrack(uiState.selectedTrack, focusTrack = true)
                        } else {
                            Toast.makeText(context, "All 8 Felucca slots in use", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val padIdx = uiState.selectedPadIndex
                        val existing = PadSessionStore.snapshot().getOrNull(padIdx) ?: PadSettings()
                        val acquired =
                            PadFeluccaSessionStore.selectPreset(
                                padIndex = padIdx,
                                engine = item.engine,
                                presetIndex = item.presetIndex,
                                outputGain = existing.params.volume,
                            )
                        if (acquired) {
                            if (SynthEngine.isLoaded) {
                                SynthEngine.setPadSynthEnabled(padIdx, false)
                                SynthEngine.setPadParam(padIdx, PadParamIds.SYNTH_MODE, 1f)
                            }
                            val label = "${item.engine.displayName}: ${item.name.ifBlank { "INIT" }}"
                            PadSessionStore.setPad(
                                padIdx,
                                existing.copy(
                                    synthPresetName = label,
                                    params = existing.params.copy(synthMode = true),
                                ),
                            )
                            PadSelectionStore.select(padIdx)
                            ActiveTrackStore.onSynthPadSelected()
                        } else {
                            Toast.makeText(context, "All 8 Felucca slots in use", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )

            if (uiState.showSaveDialog) {
                SootSavePresetDialog(
                    name = uiState.savePresetName,
                    category = uiState.savePresetCategory,
                    onNameChange = viewModel::setSavePresetName,
                    onCategoryChange = viewModel::setSavePresetCategory,
                    onConfirm = { viewModel.savePreset(uiState.savePresetName, uiState.savePresetCategory) },
                    onDismiss = { viewModel.showSaveDialog(false) },
                )
            }
        }
    }
}

@Composable
private fun ShapePadTargetBanner(
    targetLabel: String,
    trackIndex: Int,
    onBackToTrack: () -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = TouchTargetMin)
                .clip(SynthControlShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.amber.copy(alpha = 0.6f), SynthControlShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$targetLabel · Per-Pad Synth",
            style = CaptionSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = Spacing.xs),
        )
        Box(
            modifier =
                Modifier
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(SynthControlShape)
                    .background(colors.amberSubtle)
                    .border(BorderHairline, colors.amber, SynthControlShape)
                    .clickable(role = Role.Button, onClick = onBackToTrack)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                    .testTag("shape-back-to-track"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Back to T${trackIndex + 1}",
                style = LabelSmall,
                color = colors.amber,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ShapeInstrumentSwitcher(
    activeInstrument: TrackInstrumentKind,
    onSelectInstrument: (TrackInstrumentKind) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .testTag("shape-instrument-selector"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SHAPE_INSTRUMENT_OPTIONS.forEach { (kind, label, tag) ->
            val isSelected = activeInstrument == kind
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .clip(SynthControlShape)
                        .background(if (isSelected) colors.amberSubtle else colors.soot0)
                        .border(
                            BorderHairline,
                            if (isSelected) colors.amber else colors.hairlineSubtle,
                            SynthControlShape,
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelectInstrument(kind) },
                        )
                        .semantics { this.selected = isSelected }
                        .padding(horizontal = Spacing.sm)
                        .testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = LabelSmall,
                    color = if (isSelected) colors.amber else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SynthSectionTabStrip(
    activeTab: SynthSectionTab,
    onSelectTab: (SynthSectionTab) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .testTag("synth-section-tabs"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SynthSectionTab.entries.forEach { tab ->
            val isSelected = tab == activeTab
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(SynthControlShape)
                        .background(if (isSelected) colors.amberSubtle else colors.soot0)
                        .border(
                            BorderHairline,
                            if (isSelected) colors.amber else colors.hairlineSubtle,
                            SynthControlShape,
                        )
                        .selectable(selected = isSelected, role = Role.Tab) { onSelectTab(tab) }
                        .padding(horizontal = Spacing.md)
                        .testTag("synth-tab-${tab.label}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    style = LabelSmall,
                    color = if (isSelected) colors.amber else colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SynthToolbar(
    selectedTrack: Int,
    selectedPadIndex: Int,
    learnMode: Boolean,
    targetsVisible: Boolean,
    saveEnabled: Boolean = true,
    onToggleTargets: () -> Unit,
    onToggleMidiLearn: () -> Unit,
    onShowPresets: () -> Unit,
    onShowSave: () -> Unit,
    onPanic: () -> Unit,
) {
    val colors = SootTheme.colors
    val source =
        if (selectedPadIndex < 0) {
            "GLOBAL"
        } else {
            "${if (selectedPadIndex < 16) "A" else "B"}${selectedPadIndex % 16 + 1}"
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("synth-toolbar"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .height(TouchTargetMin)
                    .clip(SynthControlShape)
                    .background(if (targetsVisible) colors.amberSubtle else colors.soot0)
                    .border(BorderHairline, if (targetsVisible) colors.amber else colors.hairline, SynthControlShape)
                    .clickable(onClick = onToggleTargets)
                    .semantics {
                        contentDescription = "Change synth target"
                        stateDescription = if (targetsVisible) "Expanded" else "Collapsed"
                    }.padding(horizontal = Spacing.sm)
                    .testTag("synth-target-toggle"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "T${(selectedTrack + 1).toString().padStart(2, '0')} · $source",
                color = if (targetsVisible) colors.amber else colors.textPrimary,
                style = LabelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SynthToolbarAction("MIDI", "MIDI learn", onToggleMidiLearn, "synth-midi", active = learnMode)
        SynthToolbarAction("CAT", "Open preset library", onShowPresets, "synth-presets")
        SynthToolbarAction("SAVE", "Save preset", onShowSave, "synth-save", enabled = saveEnabled)
        SynthToolbarAction("!", "Panic: stop all sound", onPanic, "synth-panic", danger = true)
    }
}

@Composable
private fun SynthToolbarAction(
    label: String,
    description: String,
    onClick: () -> Unit,
    tag: String,
    active: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = SootTheme.colors
    val accent =
        when {
            danger -> colors.stateRecord
            description == "MIDI learn" && active -> colors.midiLearn
            else -> colors.amber
        }
    SootTooltipBox(tooltipText = description) {
        Box(
            modifier =
                Modifier
                    .height(TouchTargetMin)
                    .widthIn(min = TouchTargetMin)
                    .clip(SynthControlShape)
                    .background(if (enabled && (active || danger)) accent.copy(alpha = 0.16f) else colors.soot0)
                    .border(
                        BorderHairline,
                        when {
                            !enabled -> colors.hairlineSubtle
                            active || danger -> accent
                            else -> colors.hairline
                        },
                        SynthControlShape,
                    )
                    .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    .semantics {
                        contentDescription = description
                        if (description == "MIDI learn") stateDescription = if (active) "On" else "Off"
                    }.testTag(tag)
                    .padding(horizontal = Spacing.sm),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color =
                    when {
                        !enabled -> colors.textDisabled
                        active || danger -> accent
                        else -> colors.textPrimary
                    },
                style = LabelSmall,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SynthTargetPicker(
    selectedTrack: Int,
    selectedPadIndex: Int,
    onSelectTrack: (Int) -> Unit,
    onSelectGlobal: () -> Unit,
    onSelectPad: (Int) -> Unit,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(SynthControlShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairline, SynthControlShape)
                .padding(Spacing.sm)
                .testTag("synth-target-picker"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        TrackSelectorRow(selectedTrack = selectedTrack, onSelectTrack = onSelectTrack)
        PadSynthSelectorRow(
            selectedPadIndex = selectedPadIndex,
            onSelectGlobal = onSelectGlobal,
            onSelectPad = onSelectPad,
        )
    }
}

@Composable
private fun TrackSelectorRow(
    selectedTrack: Int,
    onSelectTrack: (Int) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("TRACK", color = colors.textSecondary, style = CaptionSmall, modifier = Modifier.width(52.dp))
        repeat(16) { track ->
            SelectorButton(
                label = "${track + 1}",
                selected = track == selectedTrack,
                onClick = { onSelectTrack(track) },
                modifier = Modifier.testTag("synth-track-$track"),
            )
        }
    }
}

@Composable
private fun PadSynthSelectorRow(
    selectedPadIndex: Int,
    onSelectGlobal: () -> Unit,
    onSelectPad: (Int) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("SOURCE", color = colors.textSecondary, style = CaptionSmall, modifier = Modifier.width(52.dp))
        SelectorButton(
            label = "G",
            selected = selectedPadIndex < 0,
            onClick = onSelectGlobal,
            modifier = Modifier.testTag("synth-source-global"),
        )
        repeat(32) { padIndex ->
            SelectorButton(
                label = "${if (padIndex < 16) "A" else "B"}${padIndex % 16 + 1}",
                selected = selectedPadIndex == padIndex,
                onClick = { onSelectPad(padIndex) },
                modifier = Modifier.testTag("synth-source-pad-$padIndex"),
            )
        }
    }
}

@Composable
private fun SelectorButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .height(TouchTargetMin)
                .widthIn(min = TouchTargetMin)
                .clip(SynthControlShape)
                .background(if (selected) colors.amberSubtle else colors.soot2)
                .border(BorderHairline, if (selected) colors.amber else colors.hairline, SynthControlShape)
                .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
                .semantics { this.selected = selected }
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) colors.amber else colors.textPrimary, style = LabelSmall, maxLines = 1)
    }
}
