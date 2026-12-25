package com.jujidaw.ui.synth

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clipToBounds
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
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.data.MIDI_BANK_SUBTRACTIVE
import com.jujidaw.data.MidiMapping
import com.jujidaw.data.MidiMappingStore
import com.jujidaw.model.MidiLearnMode
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.FeluccaTrackSessionStore
import com.jujidaw.project.PadFeluccaSessionStore
import com.jujidaw.project.PadSelectionStore
import com.jujidaw.project.PadSessionStore
import com.jujidaw.project.PadSettings
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.TrackInstrumentKind
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.create.ModuleCatalogueItem
import com.jujidaw.ui.create.SootSavePresetDialog
import com.jujidaw.ui.create.SoundCatalogueHost
import com.jujidaw.ui.create.buildFeluccaCatalogue
import com.jujidaw.ui.create.buildModuleCatalogue
import com.jujidaw.ui.felucca.FeluccaDeviceStore
import com.jujidaw.ui.felucca.FeluccaDeviceView
import com.jujidaw.ui.fm1.Fm1GrooveboxView
import com.jujidaw.ui.fm1.Fm1LandscapeControlRail
import com.jujidaw.ui.fm1.useFm1LandscapeRail
import com.jujidaw.ui.jiant.JiantSurfaceMode
import com.jujidaw.ui.modules.ModuleDeviceView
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
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
) {
    val colors = SootTheme.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val registeredModules by TrackInstrumentRegistry.registeredModulesFlow.collectAsStateWithLifecycle()
    val moduleStateRevision by TrackInstrumentRegistry.moduleStateRevision.collectAsStateWithLifecycle()
    val trackFeluccaStates by FeluccaTrackSessionStore.trackStates.collectAsStateWithLifecycle()
    val padFeluccaStates by PadFeluccaSessionStore.padStates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showTargetPicker by rememberSaveable { mutableStateOf(false) }
    var activeTab by rememberSaveable { mutableStateOf(SynthSectionTab.MACROS) }
    var feluccaLearnMode by rememberSaveable { mutableStateOf(false) }
    var moduleLearnMode by rememberSaveable { mutableStateOf(false) }
    var moduleFullscreenMode by rememberSaveable { mutableStateOf(false) }
    var jiantSurfaceMode by rememberSaveable { mutableStateOf(JiantSurfaceMode.GROOVEBOX) }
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
    val activeModuleSource = activeSource as? TrackSoundSource.FirmwareModule
    val activeInstrument =
        if (activeSource is TrackSoundSource.Felucca) {
            TrackInstrumentKind.FELUCCA
        } else {
            TrackInstrumentKind.SUBTRACTIVE
        }
    val isFelucca = activeSource is TrackSoundSource.Felucca
    val isModule = activeModuleSource != null
    val isSubtractive = !isFelucca && !isModule
    val activeFeluccaState =
        when {
            !isFelucca -> null
            isTrackTarget -> trackFeluccaStates[uiState.selectedTrack]
            else -> padFeluccaStates[uiState.selectedPadIndex]
        }
    val activeModuleBackend =
        activeModuleSource?.let { TrackInstrumentRegistry.moduleBackend(it.moduleId) }
    val activeFm1Config = if (isTrackTarget) activeModuleBackend?.fm1Config else null
    val isFm1Module = activeFm1Config != null
    val showingFm1Groovebox = isFm1Module && jiantSurfaceMode == JiantSurfaceMode.GROOVEBOX
    val resolveFm1PreviewChannel: () -> Int? = {
        val cfg = activeFm1Config
        if (cfg != null && jiantSurfaceMode == JiantSurfaceMode.GROOVEBOX && cfg.supportsTrackSelect) {
            Fm1NativeBridge.selectedTrack(cfg.moduleId).takeIf { it in 0 until cfg.channelCount }
        } else {
            null
        }
    }
    val activeBackendRevision =
        activeModuleBackend?.stateRevision?.collectAsStateWithLifecycle()?.value ?: 0L
    val activeModuleProgram =
        if (activeModuleSource != null && activeModuleBackend != null) {
            @Suppress("UNUSED_EXPRESSION")
            moduleStateRevision + activeBackendRevision
            activeModuleBackend.currentProgram(uiState.selectedTrack, activeModuleSource.channel)
        } else {
            -1
        }
    val activeModulePresetLabel =
        if (activeModuleSource != null && activeModuleBackend != null) {
            val descriptor = activeModuleBackend.descriptor()
            val patchName =
                descriptor.presets.firstOrNull { it.program == activeModuleProgram }?.name
                    ?: "PRG ${activeModuleProgram + 1}"
            "${descriptor.displayName} CH${activeModuleSource.channel + 1}: $patchName"
        } else {
            null
        }

    val activeSourceIdentity =
        when (activeSource) {
            is TrackSoundSource.FirmwareModule -> "fw:${activeSource.moduleId}"
            is TrackSoundSource.Felucca -> "felucca"
            TrackSoundSource.Subtractive -> "subtractive"
        }

    LaunchedEffect(uiState.selectedTrack, uiState.selectedPadIndex, activeSourceIdentity) {
        feluccaLearnMode = false
        moduleLearnMode = false
        moduleFullscreenMode = false
    }

    LaunchedEffect(showingFm1Groovebox) {
        if (showingFm1Groovebox) {
            miniKeysExpanded = false
        } else {
            moduleFullscreenMode = false
        }
    }

    LaunchedEffect(moduleFullscreenMode, showingFm1Groovebox) {
        if (showingFm1Groovebox && moduleFullscreenMode) {
            viewModel.releaseAllPreviewNotes()
            miniKeysExpanded = false
        }
    }

    LaunchedEffect(activeFm1Config?.moduleId, activeModuleSource?.channel) {
        val cfg = activeFm1Config
        val ch = activeModuleSource?.channel
        if (cfg != null && cfg.supportsTrackSelect && ch != null) {
            Fm1NativeBridge.selectTrack(cfg.moduleId, ch)
        }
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
        val store = (context.applicationContext as? JujiDawApp)?.midiMappingStore ?: MidiMappingStore(context)
        viewModel.setMidiMappingStore(store)
    }

    val midiRouter = remember(context) { (context.applicationContext as? JujiDawApp)?.midiRouter }
    val allMidiMappings by (
        midiRouter?.mappings?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyList<MidiMapping>()) }
        )
    val subtractiveMappedBadges =
        remember(allMidiMappings) {
            buildMap {
                allMidiMappings.forEach { mapping ->
                    val target = mapping.effectiveTarget()
                    if (mapping.effectiveBankId() == MIDI_BANK_SUBTRACTIVE && target is MidiTarget.SynthParam) {
                        put(target.paramId, mapping.inputBadge())
                    }
                }
            }
        }

    LaunchedEffect(midiRouter, isSubtractive, uiState.midiLearnState) {
        val router = midiRouter ?: return@LaunchedEffect
        val learnState = uiState.midiLearnState
        val selectedParam = learnState.selectedParamId
        if (isSubtractive && learnState.mode == MidiLearnMode.CONTROL_SELECTED && selectedParam != null) {
            router.startLearn(MidiTarget.SynthParam(selectedParam))
        } else if (router.learnTarget is MidiTarget.SynthParam) {
            router.stopLearn()
        }
    }

    val currentLearnState by rememberUpdatedState(uiState.midiLearnState)
    val latestIsSubtractive by rememberUpdatedState(isSubtractive)
    DisposableEffect(midiRouter) {
        val router = midiRouter
        if (router != null) {
            val listener: (Int, MidiTarget, Float) -> Unit = { ccNumber, target, value ->
                if (latestIsSubtractive && target is MidiTarget.SynthParam) {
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
        when {
            isFelucca -> feluccaLearnMode && feluccaSupportsMidiLearn
            isModule -> moduleLearnMode && isTrackTarget
            else -> uiState.midiLearnState.mode != MidiLearnMode.IDLE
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
    val moduleCatalogueItems =
        remember(registeredModules) {
            buildModuleCatalogue(registeredModules.map { it.descriptor() })
        }

    val showingGrooveboxFullscreen = showingFm1Groovebox && moduleFullscreenMode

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
            if (!showingGrooveboxFullscreen) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(colors.soot1),
                ) {
                    val onSelectSourceHandler: (TrackSoundSource) -> Unit = { nextSource ->
                        val sameKind =
                            (nextSource is TrackSoundSource.Subtractive && activeSource is TrackSoundSource.Subtractive) ||
                                (nextSource is TrackSoundSource.Felucca && activeSource is TrackSoundSource.Felucca) ||
                                (nextSource is TrackSoundSource.FirmwareModule &&
                                    activeSource is TrackSoundSource.FirmwareModule &&
                                    nextSource.moduleId == activeSource.moduleId)
                        if (!sameKind) {
                            viewModel.releaseAllPreviewNotes()
                            val acquired =
                                TrackInstrumentRegistry.setTrackSource(
                                    uiState.selectedTrack,
                                    nextSource,
                                )
                            if (acquired) {
                                if (uiState.midiLearnState.mode != MidiLearnMode.IDLE) {
                                    viewModel.clearMidiLearn()
                                }
                                feluccaLearnMode = false
                                moduleLearnMode = false
                                ActiveTrackStore.selectTrack(uiState.selectedTrack, focusTrack = true)
                            } else {
                                val message =
                                    when (nextSource) {
                                        is TrackSoundSource.Felucca -> "All 8 Felucca slots in use"
                                        is TrackSoundSource.FirmwareModule -> {
                                            val modName =
                                                TrackInstrumentRegistry
                                                    .moduleBackend(nextSource.moduleId)
                                                    ?.displayName ?: nextSource.moduleId
                                            "No free channels on $modName"
                                        }
                                        is TrackSoundSource.Subtractive -> "Unable to switch track source"
                                    }
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }

                    BoxWithConstraints(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.xs, vertical = Spacing.xs)
                                .testTag("synth-toolbar"),
                    ) {
                        val wideToolbar = maxWidth >= 600.dp
                        val targetChipText =
                            if (uiState.selectedPadIndex < 0) {
                                "T${(uiState.selectedTrack + 1).toString().padStart(2, '0')}"
                            } else {
                                "${if (uiState.selectedPadIndex < 16) "A" else "B"}${uiState.selectedPadIndex % 16 + 1}"
                            }
                        val utilityCluster: @Composable () -> Unit = {
                            Box(
                                modifier =
                                    Modifier
                                        .height(TouchTargetMin)
                                        .clip(SynthControlShape)
                                        .background(if (showTargetPicker) colors.amberSubtle else colors.soot0)
                                        .border(
                                            BorderHairline,
                                            if (showTargetPicker) colors.amber else colors.hairline,
                                            SynthControlShape,
                                        )
                                        .clickable { showTargetPicker = !showTargetPicker }
                                        .semantics {
                                            contentDescription = "Change synth target"
                                            stateDescription = if (showTargetPicker) "Expanded" else "Collapsed"
                                        }
                                        .padding(horizontal = Spacing.sm)
                                        .testTag("synth-target-toggle"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = targetChipText,
                                    color = if (showTargetPicker) colors.amber else colors.textPrimary,
                                    style = LabelSmall,
                                    maxLines = 1,
                                )
                            }
                            ShapePreviewToolbarControls(
                                miniKeysExpanded = miniKeysExpanded,
                                onToggleMiniKeys = {
                                    if (miniKeysExpanded) {
                                        viewModel.releaseAllPreviewNotes()
                                    }
                                    miniKeysExpanded = !miniKeysExpanded
                                },
                                onNoteOn = { note, vel ->
                                    viewModel.previewNoteOn(note, vel, channelOverride = resolveFm1PreviewChannel())
                                },
                                onNoteOff = { note ->
                                    viewModel.previewNoteOff(note, channelOverride = resolveFm1PreviewChannel())
                                },
                            )
                            SynthToolbarAction(
                                label = "MIDI",
                                description = "MIDI learn",
                                onClick = {
                                    when {
                                        isFelucca -> {
                                            if (uiState.midiLearnState.mode != MidiLearnMode.IDLE) {
                                                viewModel.clearMidiLearn()
                                            }
                                            moduleLearnMode = false
                                            feluccaLearnMode =
                                                if (feluccaSupportsMidiLearn) !feluccaLearnMode else false
                                        }
                                        isModule -> {
                                            if (uiState.midiLearnState.mode != MidiLearnMode.IDLE) {
                                                viewModel.clearMidiLearn()
                                            }
                                            feluccaLearnMode = false
                                            moduleLearnMode = if (isTrackTarget) !moduleLearnMode else false
                                            if (moduleLearnMode) {
                                                viewModel.releaseAllPreviewNotes()
                                                miniKeysExpanded = false
                                            }
                                        }
                                        else -> {
                                            feluccaLearnMode = false
                                            moduleLearnMode = false
                                            viewModel.toggleMidiLearn()
                                        }
                                    }
                                },
                                tag = "synth-midi",
                                active = learnMode,
                            )
                            SynthToolbarAction(
                                label = "CAT",
                                description = "Open preset library",
                                onClick = {
                                    if (onOpenSoundCatalogue != null) {
                                        onOpenSoundCatalogue()
                                    } else {
                                        viewModel.showPresetBrowser(true)
                                    }
                                },
                                tag = "synth-presets",
                            )
                            SynthToolbarAction(
                                label = "SAVE",
                                description = "Save preset",
                                onClick = {
                                    if (isSubtractive) {
                                        viewModel.showSaveDialog(true)
                                    }
                                },
                                tag = "synth-save",
                                enabled = isSubtractive,
                            )
                            SynthToolbarAction(
                                label = "!",
                                description = "Panic: stop all sound",
                                onClick = {
                                    SynthEngine.panic()
                                    for (track in 0 until 16) {
                                        FeluccaTrackSessionStore.allNotesOff(track, hard = true)
                                    }
                                    TrackInstrumentRegistry.panicAll()
                                    Toast.makeText(context, "Panic! All sound stopped", Toast.LENGTH_SHORT).show()
                                },
                                tag = "synth-panic",
                                danger = true,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier =
                                    if (wideToolbar) {
                                        Modifier.clipToBounds()
                                    } else {
                                        Modifier.weight(1.1f).clipToBounds()
                                    },
                            ) {
                                if (isTrackTarget) {
                                    ShapeInstrumentSwitcher(
                                        activeSource = activeSource,
                                        selectedTrack = uiState.selectedTrack,
                                        modules = registeredModules,
                                        onModuleUnavailable = { modName ->
                                            Toast.makeText(
                                                context,
                                                "No free channels on $modName",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                        onSelectSource = onSelectSourceHandler,
                                    )
                                } else {
                                    ShapePadTargetBanner(
                                        targetLabel = targetLabel,
                                        trackIndex = uiState.selectedTrack,
                                        onBackToTrack = { viewModel.selectTrack(uiState.selectedTrack) },
                                    )
                                }
                            }

                            if (wideToolbar) {
                                Spacer(modifier = Modifier.weight(1f))
                            } else {
                                Box(
                                    modifier =
                                        Modifier
                                            .width(BorderHairline)
                                            .height(24.dp)
                                            .background(colors.hairlineSubtle),
                                )
                            }

                            Row(
                                modifier =
                                    if (wideToolbar) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .weight(1f)
                                            .clipToBounds()
                                            .horizontalScroll(rememberScrollState())
                                    },
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                utilityCluster()
                            }
                        }
                    }

                    if (showTargetPicker) {
                        Box(modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                            SynthTargetPicker(
                                selectedTrack = uiState.selectedTrack,
                                selectedPadIndex = uiState.selectedPadIndex,
                                onSelectTrack = viewModel::selectTrack,
                                onSelectGlobal = { viewModel.selectTrack(uiState.selectedTrack) },
                                onSelectPad = viewModel::selectPad,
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
                }
            }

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
            } else if (activeModuleSource != null) {
                val assignModuleChannel: (Int) -> Unit = { nextCh ->
                    if (nextCh != activeModuleSource.channel) {
                        viewModel.releaseAllPreviewNotes()
                        val updated =
                            TrackInstrumentRegistry.setTrackSource(
                                uiState.selectedTrack,
                                TrackSoundSource.FirmwareModule(activeModuleSource.moduleId, nextCh),
                            )
                        if (!updated) {
                            Toast.makeText(
                                context,
                                "Channel CH${nextCh + 1} unavailable",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else if (activeFm1Config?.supportsTrackSelect == true) {
                            Fm1NativeBridge.selectTrack(activeModuleSource.moduleId, nextCh)
                        }
                    }
                }
                val selectSurfaceMode: (JiantSurfaceMode) -> Unit = { nextMode ->
                    jiantSurfaceMode = nextMode
                    if (nextMode == JiantSurfaceMode.QUICK_CCS) {
                        miniKeysExpanded = true
                    } else {
                        viewModel.releaseAllPreviewNotes()
                        miniKeysExpanded = false
                    }
                }
                if (activeFm1Config != null) {
                    val loadScrewWav =
                        if (activeFm1Config.moduleId == "screw") {
                            com.jujidaw.ui.fm1.rememberScrewWavLoader(slot = 0)
                        } else {
                            null
                        }
                    val fm1Content: @Composable (Modifier) -> Unit = { contentMod ->
                        if (showingFm1Groovebox) {
                            Fm1GrooveboxView(
                                config = activeFm1Config,
                                trackIndex = uiState.selectedTrack,
                                assignedChannel = activeModuleSource.channel,
                                onAssignChannel = assignModuleChannel,
                                onResampleToArrange = onResampleToArrange,
                                onCustomAction = loadScrewWav,
                                midiLearnMode = if (isTrackTarget) moduleLearnMode else false,
                                onMidiLearnModeChange = { moduleLearnMode = it },
                                fullscreenMode = moduleFullscreenMode,
                                onFullscreenChange = { moduleFullscreenMode = it },
                                midiRouter = midiRouter,
                                showChannelStrip = false,
                                modifier = contentMod,
                            )
                        } else {
                            ModuleDeviceView(
                                trackIndex = uiState.selectedTrack,
                                moduleId = activeModuleSource.moduleId,
                                assignedChannel = activeModuleSource.channel,
                                onAssignChannel = assignModuleChannel,
                                midiLearnMode = if (isTrackTarget) moduleLearnMode else false,
                                onMidiLearnModeChange = { moduleLearnMode = it },
                                modifier = contentMod,
                            )
                        }
                    }
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val landscapeRail = useFm1LandscapeRail(maxWidth.value.toInt(), maxHeight.value.toInt())
                        if (showingGrooveboxFullscreen) {
                            fm1Content(Modifier.fillMaxSize())
                        } else if (landscapeRail) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Fm1LandscapeControlRail(
                                    config = activeFm1Config,
                                    boundTrack = uiState.selectedTrack,
                                    assignedChannel = activeModuleSource.channel,
                                    surfaceMode = jiantSurfaceMode,
                                    onSelectSurfaceMode = selectSurfaceMode,
                                    grooveboxTag = "jiant-mode-groovebox",
                                    quickCcsTag = "jiant-mode-ccs",
                                    isChannelOccupied = { ch ->
                                        activeModuleBackend?.isChannelOccupied(ch, excludingTrackIndex = uiState.selectedTrack)
                                            ?: false
                                    },
                                    onAssignChannel = assignModuleChannel,
                                    railTestTag = "shape-fm1-landscape-rail",
                                )
                                fm1Content(Modifier.weight(1f).fillMaxHeight())
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .background(colors.soot1)
                                            .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    JiantSurfaceModeStrip(
                                        mode = jiantSurfaceMode,
                                        onSelectMode = selectSurfaceMode,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    val maxChannels = activeFm1Config.channelCount.coerceAtLeast(1)
                                    if (maxChannels > 1) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .width(BorderHairline)
                                                    .height(24.dp)
                                                    .background(colors.hairlineSubtle),
                                        )
                                        Row(
                                            modifier =
                                                Modifier
                                                    .weight(1f)
                                                    .clipToBounds()
                                                    .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val p = activeFm1Config.testTagPrefix
                                            for (ch in 0 until maxChannels) {
                                                val selected = ch == activeModuleSource.channel
                                                val occupied =
                                                    activeModuleBackend?.isChannelOccupied(
                                                        ch,
                                                        excludingTrackIndex = uiState.selectedTrack,
                                                    ) ?: false
                                                val chLabel = activeFm1Config.channelBadgeLabel(ch)
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .defaultMinSize(minWidth = 34.dp, minHeight = TouchTargetMin)
                                                            .clip(SynthControlShape)
                                                            .background(
                                                                when {
                                                                    selected -> colors.amber
                                                                    occupied -> colors.soot0
                                                                    else -> colors.soot2
                                                                },
                                                            )
                                                            .border(
                                                                BorderHairline,
                                                                if (selected) colors.amber else colors.hairline,
                                                                SynthControlShape,
                                                            )
                                                            .clickable(enabled = !occupied && !selected, role = Role.Button) {
                                                                assignModuleChannel(ch)
                                                            }
                                                            .padding(horizontal = 6.dp)
                                                            .testTag("$p-ch-${ch + 1}"),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = if (occupied && !selected) "$chLabel*" else chLabel,
                                                        style = LabelSmall,
                                                        color =
                                                            when {
                                                                selected -> colors.onAmber
                                                                occupied -> colors.textDisabled
                                                                else -> colors.textPrimary
                                                            },
                                                        maxLines = 1,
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
                                fm1Content(Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                    }
                } else {
                    ModuleDeviceView(
                        trackIndex = uiState.selectedTrack,
                        moduleId = activeModuleSource.moduleId,
                        assignedChannel = activeModuleSource.channel,
                        onAssignChannel = assignModuleChannel,
                        midiLearnMode = if (isTrackTarget) moduleLearnMode else false,
                        onMidiLearnModeChange = { moduleLearnMode = it },
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                    )
                }
            } else {
                SynthSectionTabStrip(
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it },
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(BorderHairline)
                            .background(colors.hairlineSubtle),
                )
                CompositionLocalProvider(LocalSynthMappedBadges provides subtractiveMappedBadges) {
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
            }

            if (miniKeysExpanded && !showingGrooveboxFullscreen) {
                ShapeMiniKeyboardStrip(
                    resetKey =
                        listOf(
                            uiState.selectedTrack,
                            uiState.selectedPadIndex,
                            activeSource,
                            uiState.activePresetName,
                            activeFeluccaState?.presetIndex,
                            activeModuleProgram,
                        ),
                    onNoteOn = { note, vel ->
                        viewModel.previewNoteOn(note, vel, channelOverride = resolveFm1PreviewChannel())
                    },
                    onNoteOff = { note ->
                        viewModel.previewNoteOff(note, channelOverride = resolveFm1PreviewChannel())
                    },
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
                        ?: activeModulePresetLabel
                        ?: uiState.activePresetName,
                activePresetId = if (isSubtractive) uiState.activePresetId else null,
                selectedCategory = uiState.presetCategory,
                targetLabel = targetLabel,
                onSelectCategory = viewModel::setPresetCategory,
                onSelectPreset = { preset ->
                    viewModel.releaseAllPreviewNotes()
                    if (isTrackTarget && !isSubtractive) {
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
                onRequestSavePreset = if (isSubtractive) { { viewModel.showSaveDialog(true) } } else null,
                onDismiss = { viewModel.showPresetBrowser(false) },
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
                            viewModel.releaseAllPreviewNotes()
                            val backend = TrackInstrumentRegistry.moduleBackend(item.moduleId)
                            if (backend == null) {
                                Toast.makeText(context, "Module ${item.moduleName} unavailable", Toast.LENGTH_SHORT).show()
                            } else {
                                val track = uiState.selectedTrack
                                val targetChannel =
                                    if (activeModuleSource != null && activeModuleSource.moduleId == item.moduleId) {
                                        activeModuleSource.channel
                                    } else {
                                        backend.availableChannel(track, excludingTrackIndex = track)
                                    }
                                if (targetChannel == null) {
                                    Toast.makeText(
                                        context,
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
                                        ActiveTrackStore.selectTrack(track, focusTrack = true)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "No free channels on ${item.moduleName}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            }
                        }
                    },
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
    activeSource: TrackSoundSource,
    selectedTrack: Int,
    modules: List<SoundModuleBackend>,
    onSelectSource: (TrackSoundSource) -> Unit,
    onModuleUnavailable: (String) -> Unit,
) {
    val colors = SootTheme.colors
    val useCompactTabs = modules.isEmpty()
    val fm1Modules = modules.filter { it.fm1Config != null }
    val otherModules = modules.filter { it.fm1Config == null }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .then(if (useCompactTabs) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                .testTag("shape-instrument-selector"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SHAPE_INSTRUMENT_OPTIONS.forEach { (kind, label, tag) ->
            val isSelected =
                when (kind) {
                    TrackInstrumentKind.SUBTRACTIVE -> activeSource is TrackSoundSource.Subtractive
                    TrackInstrumentKind.FELUCCA -> activeSource is TrackSoundSource.Felucca
                }
            val nextSource =
                when (kind) {
                    TrackInstrumentKind.SUBTRACTIVE -> TrackSoundSource.Subtractive
                    TrackInstrumentKind.FELUCCA -> TrackSoundSource.Felucca
                }
            Box(
                modifier =
                    Modifier
                        .then(
                            if (useCompactTabs) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.defaultMinSize(minWidth = TouchTargetMin)
                            },
                        )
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
                            onClick = { onSelectSource(nextSource) },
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

        otherModules.forEach { backend ->
            ShapeModuleTab(
                backend = backend,
                activeSource = activeSource,
                selectedTrack = selectedTrack,
                onSelectSource = onSelectSource,
                onModuleUnavailable = onModuleUnavailable,
            )
        }

        if (fm1Modules.size <= 1) {
            fm1Modules.forEach { backend ->
                ShapeModuleTab(
                    backend = backend,
                    activeSource = activeSource,
                    selectedTrack = selectedTrack,
                    onSelectSource = onSelectSource,
                    onModuleUnavailable = onModuleUnavailable,
                )
            }
        } else {
            var menuExpanded by remember { mutableStateOf(false) }
            val activeModule =
                (activeSource as? TrackSoundSource.FirmwareModule)?.let { fw ->
                    fm1Modules.firstOrNull { it.moduleId == fw.moduleId }
                }
            val isSelected = activeModule != null
            val chipLabel = activeModule?.descriptor()?.shortName?.let { "$it ▾" } ?: "FM-1 ▾"
            Box {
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
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = { menuExpanded = true },
                            )
                            .semantics { this.selected = isSelected }
                            .padding(horizontal = Spacing.sm)
                            .testTag("shape-instrument-fm1-picker"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = chipLabel,
                        style = LabelSmall,
                        color = if (isSelected) colors.amber else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(colors.soot1),
                ) {
                    fm1Modules.forEach { backend ->
                        val descriptor = backend.descriptor()
                        val itemSelected =
                            activeSource is TrackSoundSource.FirmwareModule &&
                                activeSource.moduleId == backend.moduleId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = descriptor.displayName,
                                    style = LabelSmall,
                                    color = if (itemSelected) colors.amber else colors.textPrimary,
                                )
                            },
                            modifier = Modifier.testTag("shape-instrument-module-${backend.moduleId}"),
                            onClick = {
                                menuExpanded = false
                                val targetChannel =
                                    if (activeSource is TrackSoundSource.FirmwareModule &&
                                        activeSource.moduleId == backend.moduleId
                                    ) {
                                        activeSource.channel
                                    } else {
                                        backend.availableChannel(selectedTrack, excludingTrackIndex = selectedTrack)
                                    }
                                if (targetChannel != null) {
                                    onSelectSource(
                                        TrackSoundSource.FirmwareModule(
                                            moduleId = backend.moduleId,
                                            channel = targetChannel,
                                        ),
                                    )
                                } else {
                                    onModuleUnavailable(descriptor.displayName)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeModuleTab(
    backend: SoundModuleBackend,
    activeSource: TrackSoundSource,
    selectedTrack: Int,
    onSelectSource: (TrackSoundSource) -> Unit,
    onModuleUnavailable: (String) -> Unit,
) {
    val colors = SootTheme.colors
    val descriptor = backend.descriptor()
    val isSelected =
        activeSource is TrackSoundSource.FirmwareModule &&
            activeSource.moduleId == backend.moduleId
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
                .selectable(
                    selected = isSelected,
                    role = Role.Tab,
                    onClick = {
                        val targetChannel =
                            if (activeSource is TrackSoundSource.FirmwareModule &&
                                activeSource.moduleId == backend.moduleId
                            ) {
                                activeSource.channel
                            } else {
                                backend.availableChannel(selectedTrack, excludingTrackIndex = selectedTrack)
                            }
                        if (targetChannel != null) {
                            onSelectSource(
                                TrackSoundSource.FirmwareModule(
                                    moduleId = backend.moduleId,
                                    channel = targetChannel,
                                ),
                            )
                        } else {
                            onModuleUnavailable(descriptor.displayName)
                        }
                    },
                )
                .semantics { this.selected = isSelected }
                .padding(horizontal = Spacing.sm)
                .testTag("shape-instrument-module-${backend.moduleId}"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = descriptor.shortName,
            style = LabelSmall,
            color = if (isSelected) colors.amber else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
                .background(colors.soot1)
                .padding(horizontal = Spacing.xs, vertical = Spacing.xs)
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
private fun JiantSurfaceModeStrip(
    mode: JiantSurfaceMode,
    onSelectMode: (JiantSurfaceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val options =
        listOf(
            Triple(JiantSurfaceMode.GROOVEBOX, "Box", "jiant-mode-groovebox"),
            Triple(JiantSurfaceMode.QUICK_CCS, "CCs", "jiant-mode-ccs"),
        )
    Row(
        modifier =
            modifier
                .selectableGroup()
                .testTag("jiant-surface-mode-strip"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (candidate, label, tag) ->
            val isSelected = candidate == mode
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minHeight = TouchTargetMin)
                        .clip(SynthControlShape)
                        .background(if (isSelected) colors.amberSubtle else colors.soot0)
                        .border(
                            BorderHairline,
                            if (isSelected) colors.amber else colors.hairlineSubtle,
                            SynthControlShape,
                        )
                        .selectable(selected = isSelected, role = Role.Tab) { onSelectMode(candidate) }
                        .padding(horizontal = Spacing.md)
                        .testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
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
