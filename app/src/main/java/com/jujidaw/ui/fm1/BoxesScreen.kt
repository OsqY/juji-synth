package com.jujidaw.ui.fm1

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.SynthEngine
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.midi.MidiController
import com.jujidaw.midi.MidiRouter
import com.jujidaw.project.ActiveTrackStore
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
import kotlinx.coroutines.delay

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
                playingMap = fm1Modules.associate { (backend, _) -> backend.moduleId to backend.isPlaying() }
            }
            delay(200L)
        }
    }

    val currentPair =
        fm1Modules.firstOrNull { it.second.moduleId == selectedModuleId }
            ?: fm1Modules.firstOrNull()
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

        if (!showingFullscreen) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(colors.soot1)
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .horizontalScroll(rememberScrollState())
                            .testTag("boxes-module-selector"),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    fm1Modules.forEach { (_, cfg) ->
                        val isSelected = cfg.moduleId == currentPair.second.moduleId
                        val isRunning = playingMap[cfg.moduleId] == true
                        val boundTrack =
                            trackSources.entries
                                .firstOrNull { (_, src) ->
                                    src is TrackSoundSource.FirmwareModule && src.moduleId == cfg.moduleId
                                }?.key
                        Box(
                            modifier =
                                Modifier
                                    .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                    .clip(BoxPillShape)
                                    .background(if (isSelected) colors.amberSubtle else colors.soot0)
                                    .border(
                                        BorderHairline,
                                        if (isSelected) colors.amber else colors.hairlineSubtle,
                                        BoxPillShape,
                                    )
                                    .selectable(
                                        selected = isSelected,
                                        role = Role.Tab,
                                        onClick = { selectedModuleId = cfg.moduleId },
                                    )
                                    .semantics { this.selected = isSelected }
                                    .padding(horizontal = Spacing.sm)
                                    .testTag("boxes-tab-${cfg.moduleId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                if (isRunning || boundTrack != null) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (isRunning) colors.statePlay else colors.amber),
                                    )
                                }
                                Text(
                                    text =
                                        if (boundTrack != null) {
                                            "${cfg.shortName} · T${boundTrack + 1}"
                                        } else {
                                            cfg.shortName
                                        },
                                    style = LabelSmall,
                                    color = if (isSelected) colors.amber else colors.textPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                if (resolvedController != null) {
                    val hasMidi = connectedMidiNames.isNotEmpty()
                    val midiBadge =
                        if (hasMidi) {
                            connectedMidiNames.joinToString(", ")
                        } else {
                            "USB MIDI: SCAN"
                        }
                    Fm1BridgeActionButton(
                        label = midiBadge,
                        active = hasMidi,
                        activeFill = colors.signalTeal.copy(alpha = 0.18f),
                        activeBorder = colors.signalTeal,
                        activeText = colors.signalTeal,
                        testTag = "boxes-usb-midi-status",
                        onClick = {
                            resolvedController.rescanAndConnect()
                            val openNames = resolvedController.connectedDeviceNames.value
                            val attached = resolvedController.connectedDevices.value.size
                            val message =
                                when {
                                    openNames.isNotEmpty() -> "Connected: ${openNames.joinToString()}"
                                    attached > 0 -> "Opening USB MIDI device..."
                                    else -> "No USB MIDI input device detected"
                                }
                            Toast.makeText(
                                context,
                                message,
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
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

        val (selectedBackend, selectedConfig) = currentPair

        if (boundEntry == null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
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
        } else {
            val (boundTrack, boundSource) = boundEntry
            if (!showingFullscreen) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(colors.soot1)
                            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "T${boundTrack + 1}",
                        style = LabelSmall,
                        color = colors.amber,
                    )
                    listOf(
                        JiantSurfaceMode.GROOVEBOX to "Groovebox",
                        JiantSurfaceMode.QUICK_CCS to "Quick CCs",
                    ).forEach { (candidate, label) ->
                        val isSelected = candidate == surfaceMode
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = TouchTargetMin)
                                    .clip(BoxPillShape)
                                    .background(if (isSelected) colors.amberSubtle else colors.soot0)
                                    .border(
                                        BorderHairline,
                                        if (isSelected) colors.amber else colors.hairlineSubtle,
                                        BoxPillShape,
                                    )
                                    .clickable(role = Role.Button) { surfaceMode = candidate }
                                    .padding(horizontal = Spacing.sm)
                                    .testTag(
                                        if (candidate == JiantSurfaceMode.GROOVEBOX) {
                                            "boxes-mode-groovebox"
                                        } else {
                                            "boxes-mode-ccs"
                                        },
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = LabelSmall,
                                color = if (isSelected) colors.amber else colors.textPrimary,
                            )
                        }
                    }
                    Fm1BridgeActionButton(
                        label = "MIDI",
                        active = midiLearnMode,
                        activeFill = colors.midiLearn.copy(alpha = 0.22f),
                        activeBorder = colors.midiLearn,
                        activeText = colors.midiLearn,
                        testTag = "boxes-midi-learn-toggle",
                        onClick = { midiLearnMode = !midiLearnMode },
                    )
                }
            }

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

            if (surfaceMode == JiantSurfaceMode.GROOVEBOX) {
                Fm1GrooveboxView(
                    config = selectedConfig,
                    trackIndex = boundTrack,
                    assignedChannel = boundSource.channel,
                    onAssignChannel = assignChannel,
                    onResampleToArrange = onResampleToArrange,
                    midiLearnMode = midiLearnMode,
                    onMidiLearnModeChange = { midiLearnMode = it },
                    fullscreenMode = fullscreenMode,
                    onFullscreenChange = { fullscreenMode = it },
                    midiRouter = resolvedRouter,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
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
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}
