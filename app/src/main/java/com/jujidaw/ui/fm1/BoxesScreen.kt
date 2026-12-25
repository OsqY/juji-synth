package com.jujidaw.ui.fm1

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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.midi.MidiController
import com.jujidaw.midi.MidiRouter
import com.jujidaw.project.ActiveTrackStore
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.project.TrackSoundSource
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.jiant.JiantSurfaceMode
import com.jujidaw.ui.modules.ModuleDeviceView
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleSmall
import com.jujidaw.ui.theme.TouchTargetMin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val BoxPillShape = RoundedCornerShape(RadiusSm)

/**
 * Dedicated hardware-rack workspace (`Create -> Boxes`) hosting all registered FM-1
 * firmware grooveboxes (`JIANT`, `FiMba-1`, `X0X`, `Hortator`, `sloopDX`).
 * Allows running multiple boxes simultaneously on separate DAW tracks while keeping
 * unattached boxes at zero idle CPU.
 */
@Composable
fun BoxesScreen(
    selectedTrack: Int,
    onSelectTrack: (Int) -> Unit,
    onResampleToArrange: ((trackIndex: Int, wavPath: String, durationTicks: Long) -> Unit)? = null,
    midiRouter: MidiRouter? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? JujiDawApp }
    val resolvedRouter =
        midiRouter ?: remember(app) { app?.midiRouter }
    val resolvedController: MidiController? = remember(app) { app?.midiController }
    val connectedMidiNames by (
        resolvedController?.connectedDeviceNames?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyList()) }
        )
    val registeredModules by TrackInstrumentRegistry.registeredModulesFlow.collectAsStateWithLifecycle()
    val trackSources by TrackInstrumentRegistry.trackSources.collectAsStateWithLifecycle()
    val fm1Modules =
        remember(registeredModules) {
            registeredModules.mapNotNull { backend -> backend.fm1Config?.let { backend to it } }
        }

    var selectedModuleId by rememberSaveable { mutableStateOf("") }
    var surfaceMode by rememberSaveable { mutableStateOf(JiantSurfaceMode.GROOVEBOX) }
    var midiLearnMode by rememberSaveable { mutableStateOf(false) }
    var fullscreenMode by rememberSaveable { mutableStateOf(false) }
    var playingMap by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    val activeTrackModule =
        (trackSources[selectedTrack] as? TrackSoundSource.FirmwareModule)
            ?.takeIf { src -> fm1Modules.any { it.second.moduleId == src.moduleId } }

    LaunchedEffect(fm1Modules, activeTrackModule?.moduleId) {
        if (selectedModuleId.isBlank() || fm1Modules.none { it.second.moduleId == selectedModuleId }) {
            selectedModuleId =
                activeTrackModule?.moduleId
                    ?: fm1Modules.firstOrNull()?.second?.moduleId.orEmpty()
        }
    }

    LaunchedEffect(fm1Modules) {
        while (true) {
            if (SynthEngine.isLoaded && fm1Modules.isNotEmpty()) {
                val nextMap =
                    withContext(Dispatchers.Default) {
                        fm1Modules.associate { (backend, _) ->
                            val playing =
                                if (Fm1NativeBridge.isBooted(backend.moduleId)) {
                                    backend.isPlaying()
                                } else {
                                    false
                                }
                            backend.moduleId to playing
                        }
                    }
                if (nextMap != playingMap) {
                    playingMap = nextMap
                }
            }
            delay(500L)
        }
    }

    val currentPair =
        fm1Modules.firstOrNull { it.second.moduleId == selectedModuleId }
            ?: fm1Modules.firstOrNull()
    val focusedModuleId = currentPair?.second?.moduleId.orEmpty()

    DisposableEffect(focusedModuleId) {
        if (focusedModuleId.isNotBlank()) {
            Fm1NativeBridge.beginUiFocus(focusedModuleId)
        }
        onDispose {
            if (focusedModuleId.isNotBlank()) {
                Fm1NativeBridge.clearUiFocus(focusedModuleId)
            }
        }
    }

    LaunchedEffect(focusedModuleId) {
        if (focusedModuleId.isNotBlank()) {
            withContext(Dispatchers.IO) {
                Fm1NativeBridge.activateUiFocusAfterBoot(focusedModuleId)
            }
        }
    }
    val boundEntry =
        currentPair?.let { (_, selectedConfig) ->
            val boundForSelectedTrack =
                (trackSources[selectedTrack] as? TrackSoundSource.FirmwareModule)
                    ?.takeIf { it.moduleId == selectedConfig.moduleId }
                    ?.let { selectedTrack to it }
            boundForSelectedTrack
                ?: trackSources.entries
                    .firstOrNull { (_, src) ->
                        src is TrackSoundSource.FirmwareModule && src.moduleId == selectedConfig.moduleId
                    }?.let { (t, src) -> t to (src as TrackSoundSource.FirmwareModule) }
        }

    DisposableEffect(resolvedRouter, boundEntry?.first, boundEntry?.second?.moduleId) {
        if (resolvedRouter != null) {
            resolvedRouter.focusedModuleBankId = boundEntry?.second?.moduleId
            resolvedRouter.focusedTrackIndex = boundEntry?.first
        }
        onDispose {
            if (resolvedRouter != null) {
                resolvedRouter.focusedModuleBankId = null
                resolvedRouter.focusedTrackIndex = null
            }
        }
    }

    LaunchedEffect(selectedModuleId) {
        midiLearnMode = false
        fullscreenMode = false
        resolvedRouter?.stopLearn()
    }

    LaunchedEffect(boundEntry == null, surfaceMode) {
        if (boundEntry == null) {
            fullscreenMode = false
            midiLearnMode = false
        } else if (surfaceMode != JiantSurfaceMode.GROOVEBOX) {
            fullscreenMode = false
        }
    }

    val showingFullscreen =
        fullscreenMode && boundEntry != null && surfaceMode == JiantSurfaceMode.GROOVEBOX

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("boxes-root"),
    ) {
        if (currentPair == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(Spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No FM-1 hardware boxes registered",
                    style = BodyMedium,
                    color = colors.textSecondary,
                )
            }
            return
        }

        val (selectedBackend, selectedConfig) = currentPair
        var boxMenuExpanded by remember { mutableStateOf(false) }

        val stepModule: (Int) -> Unit = { delta ->
            if (fm1Modules.size > 1) {
                val idx = fm1Modules.indexOfFirst { it.second.moduleId == selectedConfig.moduleId }.coerceAtLeast(0)
                val nextIdx = (idx + delta + fm1Modules.size) % fm1Modules.size
                selectedModuleId = fm1Modules[nextIdx].second.moduleId
            }
        }

        val attachModuleToSelectedTrack: (SoundModuleBackend, Fm1DeviceConfig) -> Unit = { backend, cfg ->
            val nextCh =
                backend.availableChannel(
                    preferredTrackIndex = selectedTrack,
                    excludingTrackIndex = selectedTrack,
                )
            if (nextCh == null) {
                Toast.makeText(
                    context,
                    "No free channels on ${cfg.displayName}",
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                val ok =
                    TrackInstrumentRegistry.setTrackSource(
                        selectedTrack,
                        TrackSoundSource.FirmwareModule(cfg.moduleId, nextCh),
                    )
                if (ok) {
                    onSelectTrack(selectedTrack)
                    ActiveTrackStore.selectTrack(selectedTrack, focusTrack = true)
                    selectedModuleId = cfg.moduleId
                    boxMenuExpanded = false
                } else {
                    Toast.makeText(
                        context,
                        "Unable to attach ${cfg.shortName}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        val boxPickerSlot: @Composable () -> Unit = {
            BoxPickerPill(
                currentCfg = selectedConfig,
                isRunning = playingMap[selectedConfig.moduleId] == true,
                isBound = boundEntry != null,
                expanded = boxMenuExpanded,
                onExpandedChange = { boxMenuExpanded = it },
                fm1Modules = fm1Modules,
                selectedTrack = selectedTrack,
                playingMap = playingMap,
                trackSources = trackSources,
                connectedMidiNames = connectedMidiNames,
                resolvedController = resolvedController,
                onSelectModule = { moduleId ->
                    selectedModuleId = moduleId
                    boxMenuExpanded = false
                },
                onAttachModule = attachModuleToSelectedTrack,
            )
        }

        val boxPickerWithSteppers: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (fm1Modules.size > 1) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 30.dp, minHeight = TouchTargetMin)
                                .clip(BoxPillShape)
                                .background(colors.soot2)
                                .border(BorderHairline, colors.hairline, BoxPillShape)
                                .clickable(role = Role.Button) { stepModule(-1) }
                                .semantics { contentDescription = "Previous FM-1 box" }
                                .padding(horizontal = 4.dp)
                                .testTag("boxes-prev-module"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "‹", style = LabelSmall, color = colors.textSecondary)
                    }
                }
                boxPickerSlot()
                if (fm1Modules.size > 1) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 30.dp, minHeight = TouchTargetMin)
                                .clip(BoxPillShape)
                                .background(colors.soot2)
                                .border(BorderHairline, colors.hairline, BoxPillShape)
                                .clickable(role = Role.Button) { stepModule(1) }
                                .semantics { contentDescription = "Next FM-1 box" }
                                .padding(horizontal = 4.dp)
                                .testTag("boxes-next-module"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "›", style = LabelSmall, color = colors.textSecondary)
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val landscapeRail = useFm1LandscapeRail(maxWidth.value.toInt(), maxHeight.value.toInt())

            if (boundEntry == null) {
                val attachCard: @Composable (Modifier) -> Unit = { cardMod ->
                    Column(
                        modifier =
                            cardMod
                                .verticalScroll(rememberScrollState())
                                .padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        SootSectionCard(title = selectedConfig.displayName) {
                            Text(
                                text = selectedConfig.subtitle,
                                style = TitleSmall,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "Not currently attached to any Timeline track (idle, 0% CPU). Attach it to route notes, transport clock, mixer FX, and Resample-to-Timeline clips.",
                                style = BodyMedium,
                                color = colors.textSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .defaultMinSize(minHeight = TouchTargetMin)
                                            .clip(BoxPillShape)
                                            .background(colors.amber)
                                            .clickable(role = Role.Button) {
                                                val nextCh =
                                                    selectedBackend.availableChannel(
                                                        preferredTrackIndex = selectedTrack,
                                                        excludingTrackIndex = selectedTrack,
                                                    )
                                                if (nextCh == null) {
                                                    Toast.makeText(
                                                        context,
                                                        "No free channels on ${selectedConfig.displayName}",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                    return@clickable
                                                }
                                                val ok =
                                                    TrackInstrumentRegistry.setTrackSource(
                                                        selectedTrack,
                                                        TrackSoundSource.FirmwareModule(selectedConfig.moduleId, nextCh),
                                                    )
                                                if (ok) {
                                                    onSelectTrack(selectedTrack)
                                                    ActiveTrackStore.selectTrack(selectedTrack, focusTrack = true)
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "Unable to attach ${selectedConfig.shortName}",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                            .padding(horizontal = Spacing.md)
                                            .testTag("boxes-attach-button"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Attach to T${selectedTrack + 1}",
                                        style = LabelSmall,
                                        color = colors.onAmber,
                                    )
                                }
                                Text(
                                    text = "${selectedConfig.channelCount} ch max",
                                    style = CaptionSmall,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    }
                }

                if (landscapeRail) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Fm1LandscapeControlRail(
                            config = null,
                            boundTrack = selectedTrack,
                            assignedChannel = 0,
                            surfaceMode = null,
                            onSelectSurfaceMode = null,
                            headerSlot = {
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    boxPickerSlot()
                                    Text(
                                        text = "Idle · 0% CPU",
                                        style = CaptionSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                            },
                        )
                        attachCard(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(colors.soot1)
                                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            boxPickerWithSteppers()
                            Text(
                                text = "Idle · 0% CPU",
                                style = CaptionSmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(BorderHairline)
                                    .background(colors.hairline),
                        )
                        attachCard(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            } else {
                val (boundTrack, boundSource) = boundEntry
                val assignChannel: (Int) -> Unit = { nextCh ->
                    if (nextCh != boundSource.channel) {
                        val updated =
                            TrackInstrumentRegistry.setTrackSource(
                                boundTrack,
                                TrackSoundSource.FirmwareModule(boundSource.moduleId, nextCh),
                            )
                        if (!updated) {
                            Toast.makeText(
                                context,
                                "Channel ${selectedConfig.channelBadgeLabel(nextCh)} unavailable",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else if (selectedConfig.supportsTrackSelect) {
                            Fm1NativeBridge.selectTrack(selectedConfig.moduleId, nextCh)
                        }
                    }
                }

                val loadScrewWav = rememberScrewWavLoader(slot = 0)
                val deviceContent: @Composable (Modifier) -> Unit = { contentMod ->
                    if (surfaceMode == JiantSurfaceMode.GROOVEBOX) {
                        Fm1GrooveboxView(
                            config = selectedConfig,
                            trackIndex = boundTrack,
                            assignedChannel = boundSource.channel,
                            onAssignChannel = assignChannel,
                            onResampleToArrange = onResampleToArrange,
                            onCustomAction = if (selectedConfig.moduleId == "screw") loadScrewWav else null,
                            midiLearnMode = midiLearnMode,
                            onMidiLearnModeChange = { midiLearnMode = it },
                            fullscreenMode = fullscreenMode,
                            onFullscreenChange = { fullscreenMode = it },
                            midiRouter = resolvedRouter,
                            showChannelStrip = false,
                            modifier = contentMod,
                        )
                    } else {
                        ModuleDeviceView(
                            trackIndex = boundTrack,
                            moduleId = boundSource.moduleId,
                            assignedChannel = boundSource.channel,
                            onAssignChannel = assignChannel,
                            midiLearnMode = midiLearnMode,
                            onMidiLearnModeChange = { midiLearnMode = it },
                            midiRouter = resolvedRouter,
                            modifier = contentMod,
                        )
                    }
                }

                if (showingFullscreen) {
                    deviceContent(Modifier.fillMaxSize())
                } else if (landscapeRail) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Fm1LandscapeControlRail(
                            config = selectedConfig,
                            boundTrack = boundTrack,
                            assignedChannel = boundSource.channel,
                            surfaceMode = surfaceMode,
                            onSelectSurfaceMode = { surfaceMode = it },
                            grooveboxTag = "boxes-mode-groovebox",
                            quickCcsTag = "boxes-mode-ccs",
                            midiLearnMode = midiLearnMode,
                            onToggleMidiLearn = { midiLearnMode = !midiLearnMode },
                            midiLearnTag = "boxes-midi-learn-toggle",
                            isChannelOccupied = { ch ->
                                selectedBackend.isChannelOccupied(ch, excludingTrackIndex = boundTrack)
                            },
                            onAssignChannel = assignChannel,
                            headerSlot = boxPickerSlot,
                        )
                        deviceContent(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    val p = selectedConfig.testTagPrefix
                    val maxChannels = selectedConfig.channelCount.coerceAtLeast(1)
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
                            boxPickerWithSteppers()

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
                                for (ch in 0 until maxChannels) {
                                    val selected = ch == boundSource.channel
                                    val ownerTrack =
                                        trackSources.entries.firstOrNull { (tIdx, src) ->
                                            tIdx != boundTrack &&
                                                src is TrackSoundSource.FirmwareModule &&
                                                src.moduleId == selectedConfig.moduleId &&
                                                src.channel == ch
                                        }?.key
                                    val occupied = ownerTrack != null || selectedBackend.isChannelOccupied(ch, excludingTrackIndex = boundTrack)
                                    val chLabel =
                                        if (maxChannels == 1) {
                                            "T${boundTrack + 1}"
                                        } else {
                                            selectedConfig.channelBadgeLabel(ch)
                                        }
                                    Column(
                                        modifier =
                                            Modifier
                                                .defaultMinSize(minWidth = 34.dp, minHeight = TouchTargetMin)
                                                .clip(BoxPillShape)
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
                                                    BoxPillShape,
                                                )
                                                .clickable(enabled = !occupied && !selected, role = Role.Button) {
                                                    assignChannel(ch)
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                                .testTag("$p-ch-${ch + 1}"),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text =
                                                when {
                                                    ownerTrack != null && !selected -> "$chLabel·T${ownerTrack + 1}"
                                                    occupied && !selected -> "$chLabel*"
                                                    else -> chLabel
                                                },
                                            style = LabelSmall,
                                            color =
                                                when {
                                                    selected -> colors.onAmber
                                                    occupied -> colors.textDisabled
                                                    else -> colors.textPrimary
                                                },
                                            maxLines = 1,
                                        )
                                        if (selected) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .padding(top = 2.dp)
                                                        .size(4.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.onAmber),
                                            )
                                        }
                                    }
                                }
                            }

                            if (selectedTrack != boundTrack && maxChannels > 1) {
                                val firstFreeCh =
                                    (0 until maxChannels).firstOrNull { ch ->
                                        !selectedBackend.isChannelOccupied(ch, excludingTrackIndex = selectedTrack)
                                    }
                                if (firstFreeCh != null) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .defaultMinSize(minHeight = TouchTargetMin)
                                                .clip(BoxPillShape)
                                                .background(colors.soot2)
                                                .border(BorderHairline, colors.amber, BoxPillShape)
                                                .clickable(role = Role.Button) {
                                                    TrackInstrumentRegistry.setTrackSource(
                                                        selectedTrack,
                                                        TrackSoundSource.FirmwareModule(selectedConfig.moduleId, firstFreeCh),
                                                    )
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                .testTag("boxes-route-active-track"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "+ T${selectedTrack + 1}",
                                            style = LabelSmall,
                                            color = colors.amber,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier =
                                    Modifier
                                        .clip(BoxPillShape)
                                        .background(colors.soot0)
                                        .border(BorderHairline, colors.hairline, BoxPillShape),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(
                                    JiantSurfaceMode.GROOVEBOX to "Box",
                                    JiantSurfaceMode.QUICK_CCS to "CCs",
                                ).forEach { (candidate, label) ->
                                    val isSelected = candidate == surfaceMode
                                    Column(
                                        modifier =
                                            Modifier
                                                .defaultMinSize(minHeight = TouchTargetMin)
                                                .background(if (isSelected) colors.soot2 else colors.soot0)
                                                .clickable(role = Role.Button) { surfaceMode = candidate }
                                                .padding(horizontal = Spacing.xs)
                                                .testTag(
                                                    if (candidate == JiantSurfaceMode.GROOVEBOX) {
                                                        "boxes-mode-groovebox"
                                                    } else {
                                                        "boxes-mode-ccs"
                                                    },
                                                ),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = label,
                                            style = LabelSmall,
                                            color = if (isSelected) colors.amber else colors.textSecondary,
                                            maxLines = 1,
                                        )
                                        if (isSelected) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .padding(top = 2.dp)
                                                        .size(width = 18.dp, height = 2.dp)
                                                        .background(colors.amber),
                                            )
                                        }
                                    }
                                }
                                Box(
                                    modifier =
                                        Modifier
                                            .defaultMinSize(minHeight = TouchTargetMin)
                                            .background(if (midiLearnMode) colors.midiLearn.copy(alpha = 0.22f) else colors.soot0)
                                            .clickable(role = Role.Button) { midiLearnMode = !midiLearnMode }
                                            .padding(horizontal = Spacing.xs)
                                            .testTag("boxes-midi-learn-toggle"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "MIDI",
                                        style = LabelSmall,
                                        color = if (midiLearnMode) colors.midiLearn else colors.textPrimary,
                                        maxLines = 1,
                                    )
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
                        deviceContent(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxPickerPill(
    currentCfg: Fm1DeviceConfig,
    isRunning: Boolean,
    isBound: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    fm1Modules: List<Pair<SoundModuleBackend, Fm1DeviceConfig>>,
    selectedTrack: Int,
    playingMap: Map<String, Boolean>,
    trackSources: Map<Int, TrackSoundSource>,
    connectedMidiNames: List<String>,
    resolvedController: MidiController?,
    onSelectModule: (String) -> Unit,
    onAttachModule: (SoundModuleBackend, Fm1DeviceConfig) -> Unit,
) {
    val colors = SootTheme.colors
    val pillDotColor =
        when {
            isRunning -> colors.statePlay
            isBound -> colors.amber
            else -> colors.textSecondary
        }

    Row(
        modifier =
            Modifier
                .defaultMinSize(minHeight = TouchTargetMin)
                .clip(BoxPillShape)
                .background(colors.soot2)
                .border(BorderHairline, colors.hairline, BoxPillShape)
                .clickable(role = Role.Button) { onExpandedChange(true) }
                .padding(horizontal = Spacing.xs)
                .testTag("boxes-module-selector"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(pillDotColor),
        )
        Text(
            text = "${currentCfg.shortName} ▾",
            style = LabelSmall,
            color = colors.textPrimary,
            maxLines = 1,
        )
    }

    if (expanded) {
        Fm1FirmwarePickerDialog(
            currentModuleId = currentCfg.moduleId,
            fm1Modules = fm1Modules,
            selectedTrack = selectedTrack,
            playingMap = playingMap,
            trackSources = trackSources,
            connectedMidiNames = connectedMidiNames,
            resolvedController = resolvedController,
            onDismiss = { onExpandedChange(false) },
            onSelectModule = onSelectModule,
            onAttachModule = onAttachModule,
        )
    }
}

@Composable
private fun Fm1FirmwarePickerDialog(
    currentModuleId: String,
    fm1Modules: List<Pair<SoundModuleBackend, Fm1DeviceConfig>>,
    selectedTrack: Int,
    playingMap: Map<String, Boolean>,
    trackSources: Map<Int, TrackSoundSource>,
    connectedMidiNames: List<String>,
    resolvedController: MidiController?,
    onDismiss: () -> Unit,
    onSelectModule: (String) -> Unit,
    onAttachModule: (SoundModuleBackend, Fm1DeviceConfig) -> Unit,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    var activeFilter by remember { mutableStateOf(Fm1PickerFilter.ALL) }

    val boundTrackByModule =
        remember(trackSources) {
            buildMap<String, Int> {
                trackSources.entries.forEach { (trackIdx, src) ->
                    if (src is TrackSoundSource.FirmwareModule && !containsKey(src.moduleId)) {
                        put(src.moduleId, trackIdx)
                    }
                }
            }
        }

    val filteredModules =
        remember(fm1Modules, activeFilter, boundTrackByModule, playingMap) {
            filterFm1Modules(
                modules = fm1Modules,
                filter = activeFilter,
                boundModuleIds = boundTrackByModule.keys,
                playingMap = playingMap,
            )
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.sm, vertical = Spacing.md)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.soot1)
                    .border(BorderHairline, colors.hairline, RoundedCornerShape(8.dp))
                    .testTag("boxes-picker-dialog"),
        ) {
            // Header
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(colors.soot0)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    text = "FM-1 HARDWARE RACK",
                    style = TitleSmall,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(
                    text = "${filteredModules.size}/${fm1Modules.size}",
                    style = CaptionSmall,
                    color = colors.textSecondary,
                )
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minHeight = TouchTargetMin)
                            .clip(BoxPillShape)
                            .background(colors.soot2)
                            .border(BorderHairline, colors.hairline, BoxPillShape)
                            .clickable(role = Role.Button, onClick = onDismiss)
                            .semantics { contentDescription = "Close firmware rack picker" }
                            .padding(horizontal = Spacing.sm)
                            .testTag("boxes-picker-close"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "CLOSE", style = LabelSmall, color = colors.textPrimary)
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(BorderHairline)
                        .background(colors.hairline),
            )

            // Category filter strip
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Fm1PickerFilter.entries.forEach { filter ->
                    val selected = filter == activeFilter
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(BoxPillShape)
                                .background(if (selected) colors.amberSubtle else colors.soot0)
                                .border(
                                    BorderHairline,
                                    if (selected) colors.amber else colors.hairline,
                                    BoxPillShape,
                                )
                                .clickable(role = Role.Button) { activeFilter = filter }
                                .padding(horizontal = Spacing.sm)
                                .testTag("boxes-filter-${filter.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = filter.label,
                            style = LabelSmall,
                            color = if (selected) colors.amber else colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(BorderHairline)
                        .background(colors.hairlineSubtle),
            )

            // Scannable card grid
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.sm),
            ) {
                val twoColumns = maxWidth >= 340.dp
                if (filteredModules.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.lg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No boxes in ${activeFilter.label}",
                            style = BodyMedium,
                            color = colors.textSecondary,
                        )
                    }
                } else {
                    val rows = if (twoColumns) filteredModules.chunked(2) else filteredModules.chunked(1)
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        rows.forEach { rowPairs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                rowPairs.forEach { (backend, cfg) ->
                                    val isSelected = cfg.moduleId == currentModuleId
                                    val modRunning = playingMap[cfg.moduleId] == true
                                    val boundTrack = boundTrackByModule[cfg.moduleId]
                                    val statusColor =
                                        when {
                                            modRunning -> colors.statePlay
                                            boundTrack != null -> colors.amber
                                            else -> colors.soot3
                                        }
                                    val statusText =
                                        when {
                                            modRunning && boundTrack != null -> "PLAY · T${boundTrack + 1}"
                                            modRunning -> "PLAY"
                                            boundTrack != null -> "T${boundTrack + 1}"
                                            else -> "IDLE"
                                        }
                                    Column(
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .clip(BoxPillShape)
                                                .background(if (isSelected) colors.soot2 else colors.soot0)
                                                .border(
                                                    BorderHairline,
                                                    if (isSelected) colors.amber else colors.hairline,
                                                    BoxPillShape,
                                                )
                                                .clickable(role = Role.Button) { onSelectModule(cfg.moduleId) }
                                                .padding(Spacing.xs)
                                                .testTag("boxes-tab-${cfg.moduleId}"),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(statusColor),
                                            )
                                            Text(
                                                text = cfg.displayName,
                                                style = LabelSmall,
                                                color = if (isSelected) colors.amber else colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = statusText,
                                                style = CaptionSmall,
                                                color = if (modRunning) colors.statePlay else if (boundTrack != null) colors.amber else colors.textSecondary,
                                                maxLines = 1,
                                            )
                                        }
                                        Text(
                                            text = cfg.subtitle,
                                            style = CaptionSmall,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "${cfg.category.label} · ${cfg.channelCount}CH",
                                                style = CaptionSmall,
                                                color = colors.signalTeal,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (boundTrack == null) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .clip(BoxPillShape)
                                                            .background(colors.amberSubtle)
                                                            .border(BorderHairline, colors.amber, BoxPillShape)
                                                            .clickable(role = Role.Button) {
                                                                onAttachModule(backend, cfg)
                                                            }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                            .testTag("boxes-attach-from-picker-${cfg.moduleId}"),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "+ T${selectedTrack + 1}",
                                                        style = CaptionSmall,
                                                        color = colors.amber,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                if (twoColumns && rowPairs.size == 1) {
                                    Box(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Pinned USB MIDI footer
            if (resolvedController != null) {
                val hasMidi = connectedMidiNames.isNotEmpty()
                val midiLabel =
                    if (hasMidi) {
                        "USB MIDI: ${connectedMidiNames.joinToString(", ")}"
                    } else {
                        "USB MIDI · TAP TO SCAN"
                    }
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
                            .background(colors.soot0)
                            .clickable(role = Role.Button) {
                                resolvedController.rescanAndConnect()
                                val openNames = resolvedController.connectedDeviceNames.value
                                val attached = resolvedController.connectedDevices.value.size
                                val message =
                                    when {
                                        openNames.isNotEmpty() -> "Connected: ${openNames.joinToString()}"
                                        attached > 0 -> "Opening USB MIDI device..."
                                        else -> "No USB MIDI input device detected"
                                    }
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                            .padding(horizontal = Spacing.sm, vertical = Spacing.sm)
                            .testTag("boxes-usb-midi-status"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hasMidi) colors.signalTeal else colors.soot3),
                    )
                    Text(
                        text = midiLabel,
                        style = CaptionSmall,
                        color = if (hasMidi) colors.signalTeal else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "SCAN",
                        style = LabelSmall,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}
