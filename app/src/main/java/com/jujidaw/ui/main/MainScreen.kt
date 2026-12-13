package com.jujidaw.ui.main

import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.audio.SynthEngine
import com.jujidaw.data.SettingsDataStore
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.SettingsScreen
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.components.SootSegmentedControl
import com.jujidaw.ui.components.SootSlidePanel
import com.jujidaw.ui.create.ModuleCatalogueItem
import com.jujidaw.ui.create.SootSavePresetDialog
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildFeluccaCatalogue
import com.jujidaw.ui.create.buildModuleCatalogue
import com.jujidaw.ui.fm1.BoxesScreen
import com.jujidaw.ui.help.HelpScreen
import com.jujidaw.ui.keyboard.KeyboardScreen
import com.jujidaw.ui.mixer.MixerScreen
import com.jujidaw.ui.pads.PadParamIds
import com.jujidaw.ui.pads.PadsScreen
import com.jujidaw.ui.project.ProjectScreen
import com.jujidaw.ui.sequencer.SequencerScreen
import com.jujidaw.ui.synth.SynthScreen
import com.jujidaw.ui.synth.SynthUiState
import com.jujidaw.ui.synth.SynthViewModel
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import com.jujidaw.ui.theme.TransportHeight
import com.jujidaw.ui.timeline.TimelineScreen
import com.jujidaw.ui.timeline.TimelineViewModel

private val WorkspacePillShape = RoundedCornerShape(RadiusSm)

private fun StudioWorkspace.icon(): ImageVector =
    when (this) {
        StudioWorkspace.ARRANGE -> Icons.AutoMirrored.Outlined.ViewList
        StudioWorkspace.CREATE -> Icons.Outlined.Tune
        StudioWorkspace.MIX -> Icons.Outlined.Equalizer
    }

@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val colors = SootTheme.colors
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val unifiedTopBar = useUnifiedTopBar(screenWidthDp = config.screenWidthDp, isLandscape = isLandscape)

    var selectedWorkspace by rememberSaveable { mutableStateOf(StudioWorkspace.ARRANGE) }
    var createSubMode by rememberSaveable { mutableStateOf(CreateSubMode.PERFORM) }
    var performMode by rememberSaveable { mutableStateOf(PerformMode.PADS) }
    var showUtilityDrawer by rememberSaveable { mutableStateOf(false) }
    var utilityDestination by rememberSaveable { mutableStateOf(UtilityDestination.PROJECT) }
    var showFullHelp by rememberSaveable { mutableStateOf(false) }
    // Seam reserved for Phase 3 Timeline Fullscreen Focus Mode.
    var isTimelineFullscreen by rememberSaveable { mutableStateOf(false) }
    var padCatalogueReturnTrack by rememberSaveable { mutableStateOf<Int?>(null) }

    val chromeHidden = selectedWorkspace == StudioWorkspace.ARRANGE && isTimelineFullscreen
    val timelineViewModel: TimelineViewModel = viewModel { TimelineViewModel() }
    val synthViewModel: SynthViewModel = viewModel { SynthViewModel() }
    val synthUiState by synthViewModel.uiState.collectAsStateWithLifecycle()
    val presets by synthViewModel.presets.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val registeredModules by TrackInstrumentRegistry.registeredModulesFlow.collectAsStateWithLifecycle()
    val moduleStateRevision by TrackInstrumentRegistry.moduleStateRevision.collectAsStateWithLifecycle()
    val trackFeluccaStates by FeluccaTrackSessionStore.trackStates.collectAsStateWithLifecycle()
    val padFeluccaStates by PadFeluccaSessionStore.padStates.collectAsStateWithLifecycle()
    val feluccaCatalogueItems = remember { buildFeluccaCatalogue(FeluccaTrackSessionStore.descriptors()) }
    val moduleCatalogueItems = remember(registeredModules) { buildModuleCatalogue(registeredModules.map { it.descriptor() }) }
    val isTrackTarget = synthUiState.selectedPadIndex < 0
    val activeTrackSource =
        if (isTrackTarget) {
            trackSources[synthUiState.selectedTrack] ?: TrackInstrumentRegistry.sourceForTrack(synthUiState.selectedTrack)
        } else {
            null
        }
    val activeModuleSource = activeTrackSource as? TrackSoundSource.FirmwareModule
    val activeModuleBackend = activeModuleSource?.let { TrackInstrumentRegistry.moduleBackend(it.moduleId) }
    val activeBackendRevision =
        activeModuleBackend?.stateRevision?.collectAsStateWithLifecycle()?.value ?: 0L
    val activeModuleProgram =
        if (activeModuleSource != null && activeModuleBackend != null) {
            @Suppress("UNUSED_EXPRESSION")
            moduleStateRevision + activeBackendRevision
            activeModuleBackend.currentProgram(synthUiState.selectedTrack, activeModuleSource.channel)
        } else {
            -1
        }
    val activeModuleLabel =
        if (activeModuleSource != null && activeModuleBackend != null) {
            val descriptor = activeModuleBackend.descriptor()
            val patchName =
                descriptor.presets.firstOrNull { it.program == activeModuleProgram }?.name
                    ?: "PRG ${activeModuleProgram + 1}"
            "${descriptor.displayName} CH${activeModuleSource.channel + 1}: $patchName"
        } else {
            null
        }
    val activeFeluccaState =
        if (isTrackTarget) {
            if (activeTrackSource is TrackSoundSource.Felucca) {
                trackFeluccaStates[synthUiState.selectedTrack]
            } else {
                null
            }
        } else {
            padFeluccaStates[synthUiState.selectedPadIndex]
        }
    val activeSoundName =
        activeFeluccaState?.let { "· ${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}" }
            ?: activeModuleLabel?.let { "· $it" }
            ?: synthUiState.activePresetName
    val showSoundCatalogue = selectedWorkspace == StudioWorkspace.CREATE && synthUiState.showPresetBrowser
    val appContext = LocalContext.current

    BackHandler(enabled = chromeHidden && !showUtilityDrawer && !showFullHelp) {
        isTimelineFullscreen = false
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.soot0,
            topBar = {
                if (!chromeHidden) {
                    StudioTransportBar(
                        onOpenUtility = { showUtilityDrawer = true },
                        leadingContent =
                            if (unifiedTopBar) {
                                {
                                    StudioWorkspaceInlineSwitcher(
                                        selected = selectedWorkspace,
                                        onSelect = { workspace ->
                                            selectedWorkspace = workspace
                                            if (workspace != StudioWorkspace.ARRANGE) {
                                                isTimelineFullscreen = false
                                            }
                                            if (workspace != StudioWorkspace.CREATE) {
                                                synthViewModel.showPresetBrowser(false)
                                                padCatalogueReturnTrack?.let { returnTrack ->
                                                    padCatalogueReturnTrack = null
                                                    synthViewModel.selectTrack(returnTrack, focusTrack = false)
                                                }
                                            }
                                        },
                                    )
                                }
                            } else {
                                null
                            },
                    )
                }
            },
            bottomBar = {
                if (!chromeHidden && !unifiedTopBar) {
                    StudioBottomBar(
                        selected = selectedWorkspace,
                        onSelect = { workspace ->
                            selectedWorkspace = workspace
                            if (workspace != StudioWorkspace.ARRANGE) {
                                isTimelineFullscreen = false
                            }
                            if (workspace != StudioWorkspace.CREATE) {
                                synthViewModel.showPresetBrowser(false)
                                padCatalogueReturnTrack?.let { returnTrack ->
                                    padCatalogueReturnTrack = null
                                    synthViewModel.selectTrack(returnTrack, focusTrack = false)
                                }
                            }
                        },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .background(colors.soot0),
            ) {
                when (selectedWorkspace) {
                    StudioWorkspace.ARRANGE ->
                        TimelineScreen(
                            viewModel = timelineViewModel,
                            isFullscreen = isTimelineFullscreen,
                            suppressBackHandling = showSoundCatalogue || showUtilityDrawer || showFullHelp,
                            onToggleFullscreen = { isTimelineFullscreen = !isTimelineFullscreen },
                        )
                    StudioWorkspace.CREATE -> {
                        val context = LocalContext.current
                        CreateWorkspaceHost(
                            subMode = createSubMode,
                            performMode = performMode,
                            synthViewModel = synthViewModel,
                            synthUiState = synthUiState,
                            activeSoundName = activeSoundName,
                            trackLabels =
                                remember(trackSources, registeredModules, moduleStateRevision, trackFeluccaStates) {
                                    List(STUDIO_TRACK_COUNT) { index ->
                                        val source = trackSources[index] ?: TrackInstrumentRegistry.sourceForTrack(index)
                                        when (source) {
                                            is TrackSoundSource.FirmwareModule -> {
                                                val displayName =
                                                    TrackInstrumentRegistry.moduleBackend(source.moduleId)
                                                        ?.descriptor()
                                                        ?.displayName
                                                        ?: source.moduleId
                                                "$displayName CH${source.channel + 1}"
                                            }
                                            is TrackSoundSource.Felucca ->
                                                trackFeluccaStates[index]?.let {
                                                    "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}"
                                                } ?: "Felucca"
                                            else -> "Synth"
                                        }
                                    }
                                },
                            onSelectTrack = { trackIndex ->
                                padCatalogueReturnTrack = null
                                synthViewModel.selectTrack(trackIndex, focusTrack = true)
                            },
                            onOpenSoundCatalogue = { synthViewModel.showPresetBrowser(true) },
                            onOpenPadCatalogue = { globalPadIndex ->
                                if (padCatalogueReturnTrack == null && synthUiState.selectedPadIndex < 0) {
                                    padCatalogueReturnTrack = synthUiState.selectedTrack
                                }
                                synthViewModel.selectPad(globalPadIndex)
                                synthViewModel.setPresetCategory("All")
                                synthViewModel.showPresetBrowser(true)
                            },
                            onOpenPadShape = { globalPadIndex ->
                                padCatalogueReturnTrack = null
                                synthViewModel.selectPad(globalPadIndex)
                                createSubMode = CreateSubMode.SHAPE
                            },
                            onPlacePatternOnTimeline = { patternId ->
                                val targetTrack = timelineViewModel.selectedTrack.value
                                val transport = timelineViewModel.transportState.value
                                val targetTick = transport.position.toTicks(transport.timeSignature)
                                timelineViewModel.addPatternClip(
                                    trackIndex = targetTrack,
                                    startTick = targetTick,
                                    patternId = patternId,
                                )
                                Toast.makeText(
                                    context,
                                    "Placed P${patternId + 1} on Track ${targetTrack + 1}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onResampleToArrange = { trackIndex, wavPath, durationTicks ->
                                val wavFile = java.io.File(wavPath)
                                if (wavPath.isNotBlank() && wavFile.isFile) {
                                    val beforeCount = timelineViewModel.arrangement.value.clips.size
                                    val transport = timelineViewModel.transportState.value
                                    val targetTick = transport.position.toTicks(transport.timeSignature)
                                    timelineViewModel.addAudioClip(
                                        trackIndex = trackIndex,
                                        startTick = targetTick,
                                        path = wavPath,
                                        durationTicks = durationTicks,
                                    )
                                    val afterCount = timelineViewModel.arrangement.value.clips.size
                                    val message =
                                        if (afterCount > beforeCount) {
                                            "Placed audio clip on Track ${trackIndex + 1}"
                                        } else {
                                            "Could not add audio clip to Arrange"
                                        }
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onSelectSubMode = { createSubMode = it },
                            onSelectPerformMode = { performMode = it },
                        )
                    }
                    StudioWorkspace.MIX -> MixerScreen()
                }
            }
        }

        val catalogueTargetLabel =
            if (synthUiState.selectedPadIndex < 0) {
                "Track ${synthUiState.selectedTrack + 1}"
            } else {
                val bank = if (synthUiState.selectedPadIndex < 16) "A" else "B"
                "Pad $bank${synthUiState.selectedPadIndex % 16 + 1}"
            }

        SoundCatalogueHost(
            visible = showSoundCatalogue,
            presets = presets,
            activePresetName =
                activeFeluccaState?.let { "${it.engine.displayName}: ${it.presetName.ifBlank { "INIT" }}" }
                    ?: activeModuleLabel
                    ?: synthUiState.activePresetName,
            activePresetId = if (activeFeluccaState != null || activeModuleSource != null) null else synthUiState.activePresetId,
            selectedCategory = synthUiState.presetCategory,
            targetLabel = catalogueTargetLabel,
            suppressBackHandling = showUtilityDrawer || showFullHelp,
            onSelectCategory = synthViewModel::setPresetCategory,
            onSelectPreset = { preset ->
                val returnTrack = padCatalogueReturnTrack
                synthViewModel.releaseAllPreviewNotes()
                if (isTrackTarget && (activeFeluccaState != null || activeModuleSource != null)) {
                    TrackInstrumentRegistry.setTrackSource(
                        synthUiState.selectedTrack,
                        TrackSoundSource.Subtractive,
                    )
                }
                synthViewModel.loadPreset(preset)
                if (returnTrack != null) {
                    padCatalogueReturnTrack = null
                    synthViewModel.selectTrack(returnTrack, focusTrack = false)
                } else if (isTrackTarget) {
                    ActiveTrackStore.selectTrack(synthUiState.selectedTrack, focusTrack = true)
                }
            },
            onDeleteUserPreset = synthViewModel::deleteUserPreset,
            onRequestSavePreset =
                if (activeFeluccaState != null || activeModuleSource != null) {
                    null
                } else {
                    { synthViewModel.showSaveDialog(true) }
                },
            onDismiss = {
                synthViewModel.showPresetBrowser(false)
                padCatalogueReturnTrack?.let { returnTrack ->
                    padCatalogueReturnTrack = null
                    synthViewModel.selectTrack(returnTrack, focusTrack = false)
                }
            },
            feluccaItems = feluccaCatalogueItems,
            activeFeluccaEngine = activeFeluccaState?.engine,
            activeFeluccaPresetIndex = activeFeluccaState?.presetIndex ?: -1,
            moduleItems = if (isTrackTarget) moduleCatalogueItems else emptyList(),
            activeModuleId = activeModuleSource?.moduleId,
            activeModuleProgram = activeModuleProgram,
            onSelectModuleItem =
                if (!isTrackTarget) {
                    null
                } else {
                    { item: ModuleCatalogueItem ->
                        synthViewModel.releaseAllPreviewNotes()
                        val backend = TrackInstrumentRegistry.moduleBackend(item.moduleId)
                        if (backend == null) {
                            Toast.makeText(appContext, "Module ${item.moduleName} unavailable", Toast.LENGTH_SHORT).show()
                        } else {
                            val track = synthUiState.selectedTrack
                            val targetChannel =
                                if (activeModuleSource != null && activeModuleSource.moduleId == item.moduleId) {
                                    activeModuleSource.channel
                                } else {
                                    backend.availableChannel(track, excludingTrackIndex = track)
                                }
                            if (targetChannel == null) {
                                Toast.makeText(
                                    appContext,
                                    "No free channels on ${item.moduleName}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                val acquired =
                                    TrackInstrumentRegistry.setTrackSource(
                                        track,
                                        TrackSoundSource.FirmwareModule(item.moduleId, targetChannel),
                                    )
                                if (acquired) {
                                    TrackInstrumentRegistry.programChange(track, item.program)
                                    synthViewModel.showPresetBrowser(false)
                                    ActiveTrackStore.selectTrack(track, focusTrack = true)
                                } else {
                                    Toast.makeText(
                                        appContext,
                                        "No free channels on ${item.moduleName}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    }
                },
            onSelectFeluccaItem = { item ->
                synthViewModel.releaseAllPreviewNotes()
                if (isTrackTarget) {
                    val track = synthUiState.selectedTrack
                    val acquired =
                        TrackInstrumentRegistry.setTrackSource(
                            track,
                            TrackSoundSource.Felucca,
                        )
                    if (acquired) {
                        FeluccaTrackSessionStore.selectEngine(track, item.engine, item.presetIndex)
                        synthViewModel.showPresetBrowser(false)
                        ActiveTrackStore.selectTrack(track, focusTrack = true)
                    } else {
                        Toast.makeText(appContext, "All 8 Felucca slots in use", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val padIdx = synthUiState.selectedPadIndex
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
                        synthViewModel.showPresetBrowser(false)
                        padCatalogueReturnTrack?.let { returnTrack ->
                            padCatalogueReturnTrack = null
                            synthViewModel.selectTrack(returnTrack, focusTrack = false)
                        }
                    } else {
                        Toast.makeText(appContext, "All 8 Felucca slots in use", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )

        if (showUtilityDrawer) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x99000000))
                        .semantics { contentDescription = "Dismiss studio menu" }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showUtilityDrawer = false },
                        )
                        .testTag("studio-utility-scrim"),
            )
        }

        StudioUtilityDrawer(
            visible = showUtilityDrawer,
            destination = utilityDestination,
            onSelectDestination = { utilityDestination = it },
            onDismiss = { showUtilityDrawer = false },
            onOpenFullHelp = {
                showUtilityDrawer = false
                showFullHelp = true
            },
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .fillMaxHeight()
                    .widthIn(max = 440.dp)
                    .fillMaxWidth(0.92f),
        )

        // Registered after Scaffold/TimelineScreen and SoundCatalogueHost so utility drawer wins LIFO Back priority.
        BackHandler(enabled = showUtilityDrawer && !showFullHelp) {
            showUtilityDrawer = false
        }

        if (synthUiState.showSaveDialog) {
            SootSavePresetDialog(
                name = synthUiState.savePresetName,
                category = synthUiState.savePresetCategory,
                onNameChange = synthViewModel::setSavePresetName,
                onCategoryChange = synthViewModel::setSavePresetCategory,
                onConfirm = { synthViewModel.savePreset(synthUiState.savePresetName, synthUiState.savePresetCategory) },
                onDismiss = { synthViewModel.showSaveDialog(false) },
            )
        }

        if (showFullHelp) {
            HelpScreen(onClose = { showFullHelp = false })
        }
    }
}

@Composable
private fun StudioWorkspaceInlineSwitcher(
    selected: StudioWorkspace,
    onSelect: (StudioWorkspace) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .clip(WorkspacePillShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, WorkspacePillShape)
                .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StudioWorkspace.entries.forEachIndexed { index, workspace ->
            val isSelected = workspace == selected
            if (index > 0) {
                Box(
                    modifier =
                        Modifier
                            .width(BorderHairline)
                            .height(24.dp)
                            .background(colors.hairline),
                )
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .background(if (isSelected) colors.soot3 else Color.Transparent)
                        .drawBehind {
                            if (isSelected) {
                                val barHeight = 2.dp.toPx()
                                drawRect(
                                    color = colors.amber,
                                    topLeft = Offset(0f, size.height - barHeight),
                                    size = Size(size.width, barHeight),
                                )
                            }
                        }
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(workspace) },
                        )
                        .testTag("studio-workspace-${workspace.testTagSuffix}"),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Icon(
                        imageVector = workspace.icon(),
                        contentDescription = null,
                        tint = if (isSelected) colors.amber else colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = workspace.label,
                        style = LabelSmall,
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioBottomBar(
    selected: StudioWorkspace,
    onSelect: (StudioWorkspace) -> Unit,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.soot2)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(BorderHairline)
                    .background(colors.hairline),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TransportHeight)
                    .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioWorkspace.entries.forEach { workspace ->
                val isSelected = workspace == selected
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = TransportHeight)
                            .background(if (isSelected) colors.soot3 else Color.Transparent)
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = { onSelect(workspace) },
                            )
                            .testTag("studio-workspace-${workspace.testTagSuffix}"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(colors.amber),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Icon(
                            imageVector = workspace.icon(),
                            contentDescription = null,
                            tint = if (isSelected) colors.amber else colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = workspace.label,
                            style = LabelSmall,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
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
private fun CreateWorkspaceHost(
    subMode: CreateSubMode,
    performMode: PerformMode,
    synthViewModel: SynthViewModel,
    synthUiState: SynthUiState,
    activeSoundName: String,
    trackLabels: List<String>,
    onSelectTrack: (Int) -> Unit,
    onOpenSoundCatalogue: () -> Unit,
    onOpenPadCatalogue: (Int) -> Unit,
    onOpenPadShape: (Int) -> Unit,
    onPlacePatternOnTimeline: (Int) -> Unit,
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
    onSelectSubMode: (CreateSubMode) -> Unit,
    onSelectPerformMode: (PerformMode) -> Unit,
) {
    val colors = SootTheme.colors
    val subModeLabels = remember { CreateSubMode.entries.map { it.label } }
    val performLabels = remember { PerformMode.entries.map { it.label } }
    val targetChip =
        if (synthUiState.selectedPadIndex < 0) {
            "T${synthUiState.selectedTrack + 1}"
        } else {
            val bank = if (synthUiState.selectedPadIndex < 16) "A" else "B"
            "$bank${synthUiState.selectedPadIndex % 16 + 1}"
        }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("create-workspace-root"),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(colors.soot1),
        ) {
            val wideHeader = maxWidth >= 520.dp
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = Spacing.sm,
                                vertical = if (wideHeader) Spacing.xs else Spacing.sm,
                            ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    SootSegmentedControl(
                        options = subModeLabels,
                        selectedIndex = subMode.ordinal,
                        onSelect = { onSelectSubMode(CreateSubMode.entries[it]) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .testTag("create-submode-selector"),
                    )
                    if (wideHeader && subMode == CreateSubMode.PERFORM) {
                        SootSegmentedControl(
                            options = performLabels,
                            selectedIndex = performMode.ordinal,
                            onSelect = { onSelectPerformMode(PerformMode.entries[it]) },
                            modifier =
                                Modifier
                                    .width(112.dp)
                                    .testTag("create-perform-selector"),
                        )
                    }
                    if (wideHeader) {
                        CreateSoundPill(
                            targetChip = targetChip,
                            soundName = activeSoundName,
                            selectedTrack = synthUiState.selectedTrack,
                            trackLabels = trackLabels,
                            onSelectTrack = onSelectTrack,
                            onOpenCatalogue = onOpenSoundCatalogue,
                            modifier = Modifier.widthIn(min = 152.dp, max = 236.dp),
                        )
                    }
                }
                if (!wideHeader) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(BorderHairline)
                                .background(colors.hairlineSubtle),
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        CreateSoundPill(
                            targetChip = targetChip,
                            soundName = activeSoundName,
                            selectedTrack = synthUiState.selectedTrack,
                            trackLabels = trackLabels,
                            onSelectTrack = onSelectTrack,
                            onOpenCatalogue = onOpenSoundCatalogue,
                            modifier = Modifier.weight(1f),
                        )
                        if (subMode == CreateSubMode.PERFORM) {
                            SootSegmentedControl(
                                options = performLabels,
                                selectedIndex = performMode.ordinal,
                                onSelect = { onSelectPerformMode(PerformMode.entries[it]) },
                                modifier =
                                    Modifier
                                        .width(112.dp)
                                        .testTag("create-perform-selector"),
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(BorderHairline)
                    .background(colors.hairline),
        )
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            when (subMode) {
                CreateSubMode.PERFORM ->
                    when (performMode) {
                        PerformMode.PADS ->
                            PadsScreen(
                                onOpenPadCatalogue = onOpenPadCatalogue,
                                onOpenPadShape = onOpenPadShape,
                            )
                        PerformMode.KEYS -> KeyboardScreen()
                    }
                CreateSubMode.SHAPE ->
                    SynthScreen(
                        viewModel = synthViewModel,
                        onOpenSoundCatalogue = onOpenSoundCatalogue,
                        onResampleToArrange = onResampleToArrange,
                    )
                CreateSubMode.SEQUENCE ->
                    SequencerScreen(
                        onPlacePatternOnTimeline = onPlacePatternOnTimeline,
                    )
                CreateSubMode.BOXES ->
                    BoxesScreen(
                        selectedTrack = synthUiState.selectedTrack,
                        onSelectTrack = { trackIndex -> synthViewModel.selectTrack(trackIndex) },
                        onResampleToArrange = onResampleToArrange,
                    )
            }
        }
    }
}

@Composable
private fun CreateSoundPill(
    targetChip: String,
    soundName: String,
    selectedTrack: Int,
    trackLabels: List<String>,
    onSelectTrack: (Int) -> Unit,
    onOpenCatalogue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 28.dp.toPx() } }
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(TouchTargetMin)
                    .clip(WorkspacePillShape)
                    .background(colors.soot0)
                    .border(BorderHairline, colors.hairline, WorkspacePillShape)
                    .testTag("create-sound-pill"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(role = Role.Button, onClick = { menuExpanded = true })
                        .pointerInput(selectedTrack, swipeThresholdPx) {
                            var accumulatedDrag = 0f
                            var steppedThisGesture = false
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    accumulatedDrag = 0f
                                    steppedThisGesture = false
                                },
                                onDragEnd = {
                                    accumulatedDrag = 0f
                                    steppedThisGesture = false
                                },
                                onDragCancel = {
                                    accumulatedDrag = 0f
                                    steppedThisGesture = false
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    if (steppedThisGesture) return@detectHorizontalDragGestures
                                    accumulatedDrag += dragAmount
                                    val step = swipeDeltaToTrackStep(accumulatedDrag, swipeThresholdPx)
                                    if (step != 0) {
                                        steppedThisGesture = true
                                        val nextTrack = stepActiveTrack(selectedTrack, step, trackLabels.size)
                                        if (nextTrack != selectedTrack) {
                                            onSelectTrack(nextTrack)
                                        }
                                    }
                                },
                            )
                        }
                        .padding(start = Spacing.sm, end = Spacing.xs)
                        .testTag("create-track-switcher"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = targetChip,
                    style = MonoMedium,
                    color = colors.amber,
                    maxLines = 1,
                )
                Text(
                    text = soundName,
                    style = LabelSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = "Switch active track",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            Box(
                modifier =
                    Modifier
                        .width(BorderHairline)
                        .fillMaxHeight()
                        .background(colors.hairline),
            )

            Box(
                modifier =
                    Modifier
                        .size(width = 40.dp, height = TouchTargetMin)
                        .clickable(role = Role.Button, onClick = onOpenCatalogue)
                        .testTag("create-sound-catalogue-button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.LibraryMusic,
                    contentDescription = "Open sound catalogue",
                    tint = colors.amber,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier =
                Modifier
                    .background(colors.soot1)
                    .border(BorderHairline, colors.hairline)
                    .heightIn(max = 320.dp)
                    .testTag("create-track-dropdown"),
        ) {
            trackLabels.forEachIndexed { index, label ->
                val isSelected = index == selectedTrack
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Text(
                                text = "T${index + 1}",
                                style = MonoMedium,
                                color = if (isSelected) colors.amber else colors.textSecondary,
                            )
                            Text(
                                text = label,
                                style = LabelSmall,
                                color = if (isSelected) colors.textPrimary else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    onClick = {
                        menuExpanded = false
                        onSelectTrack(index)
                    },
                    modifier =
                        Modifier
                            .background(if (isSelected) colors.amber.copy(alpha = 0.12f) else colors.soot1)
                            .testTag("create-track-option-${index + 1}"),
                )
            }
        }
    }
}

@Composable
private fun StudioUtilityDrawer(
    visible: Boolean,
    destination: UtilityDestination,
    onSelectDestination: (UtilityDestination) -> Unit,
    onDismiss: () -> Unit,
    onOpenFullHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val settingsDataStore = remember(context) { SettingsDataStore(context.applicationContext) }
    val destinationLabels = remember { UtilityDestination.entries.map { it.label } }

    SootSlidePanel(
        visible = visible,
        title = "Studio Menu",
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("studio-utility-drawer"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SootSegmentedControl(
                options = destinationLabels,
                selectedIndex = destination.ordinal,
                onSelect = { onSelectDestination(UtilityDestination.entries[it]) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("studio-utility-tabs"),
            )
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                when (destination) {
                    UtilityDestination.PROJECT -> ProjectScreen()
                    UtilityDestination.SETTINGS ->
                        SettingsScreen(
                            onDismiss = onDismiss,
                            settingsDataStore = settingsDataStore,
                            modifier = Modifier.fillMaxSize(),
                        )
                    UtilityDestination.HELP ->
                        StudioQuickHelpContent(onOpenFullHelp = onOpenFullHelp)
                }
            }
        }
    }
}

@Composable
private fun StudioQuickHelpContent(onOpenFullHelp: () -> Unit) {
    val colors = SootTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .testTag("studio-quick-help"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        SootSectionCard(title = "Studio Flow") {
            Text(
                text = "1. Create — pick a preset, play Pads or Keys, shape Synth controls, and build a Sequence pattern.",
                style = BodyMedium,
                color = colors.textPrimary,
            )
            Text(
                text = "2. Arrange — place patterns and drum hits onto the Timeline, zoom, resize, and structure your track.",
                style = BodyMedium,
                color = colors.textPrimary,
            )
            Text(
                text = "3. Mix — balance channel faders, pan, solo/mute, and master levels.",
                style = BodyMedium,
                color = colors.textPrimary,
            )
        }
        SootSectionCard(title = "Transport Shortcuts") {
            Text(
                text = "Drag the BPM pill vertically to scrub tempo, or double-tap to reset to 120 BPM. Tap the bar readout to stop and return to 001.1.1.",
                style = BodyMedium,
                color = colors.textSecondary,
            )
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(WorkspacePillShape)
                    .background(colors.soot3)
                    .border(BorderHairline, colors.amber, WorkspacePillShape)
                    .clickable(role = Role.Button, onClick = onOpenFullHelp)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md)
                    .testTag("studio-open-full-help"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = null,
                tint = colors.amber,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Open Full Workflow Guide",
                style = LabelSmall,
                color = colors.textPrimary,
            )
        }
        Spacer(modifier = Modifier.height(Spacing.sm))
    }
}
