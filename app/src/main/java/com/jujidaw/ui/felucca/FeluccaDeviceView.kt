package com.jujidaw.ui.felucca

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jujidaw.JujiDawApp
import com.jujidaw.audio.felucca.FeluccaEngine
import com.jujidaw.audio.felucca.FeluccaEngineDescriptor
import com.jujidaw.audio.felucca.FeluccaParam
import com.jujidaw.audio.felucca.FeluccaParamDescriptor
import com.jujidaw.audio.felucca.FeluccaParamFormat
import com.jujidaw.audio.felucca.denormalizeParamValue
import com.jujidaw.audio.felucca.normalizeParamValue
import com.jujidaw.data.MIDI_BANK_FELUCCA
import com.jujidaw.data.MidiMapping
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.ui.components.SootBipolarDial
import com.jujidaw.ui.components.SootChipWaveView
import com.jujidaw.ui.components.SootDial
import com.jujidaw.ui.components.SootDrawbarStrip
import com.jujidaw.ui.components.SootEnumSelector
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.BorderFocus
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin

private val FeluccaControlShape = RoundedCornerShape(RadiusSm)
private val LocalFeluccaMappedBadges = compositionLocalOf<Map<FeluccaParam, String>> { emptyMap() }
private val PAGE_0_PARAMS = listOf(FeluccaParam.E0, FeluccaParam.E1, FeluccaParam.E2, FeluccaParam.E3)
private val PAGE_1_PARAMS = listOf(FeluccaParam.E4, FeluccaParam.E5, FeluccaParam.E6, FeluccaParam.E7)
private val ENVELOPE_PARAMS = listOf(
    FeluccaParam.ATK,
    FeluccaParam.DEC,
    FeluccaParam.SUS,
    FeluccaParam.REL,
    FeluccaParam.FENV,
)
private val ON_OFF_OPTIONS = listOf("OFF", "ON")
private val FTYPE_FALLBACK_OPTIONS = listOf("LP", "BP", "HP")

/**
 * Data-driven Deep Soot + Warm Ableton Amber Engine Device UI serving all 6 Felucca synthesis
 * engines directly from [FeluccaEngineDescriptor].
 */
@Composable
fun FeluccaDeviceView(
    trackIndex: Int,
    modifier: Modifier = Modifier,
    store: FeluccaDeviceStore = FeluccaDeviceStore.Session,
    midiLearnMode: Boolean = false,
    onMidiLearnModeChange: ((Boolean) -> Unit)? = null,
    viewModel: FeluccaDeviceViewModel =
        viewModel(
            key = if (store === FeluccaDeviceStore.Pads) "felucca-pad" else "felucca-track",
            factory = FeluccaDeviceViewModel.factory(trackIndex, store),
        ),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val midiRouter: MidiRouter? = remember(context) {
        (context.applicationContext as? JujiDawApp)?.midiRouter
    }
    val allMidiMappings by (
        midiRouter?.mappings?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyList<MidiMapping>()) }
        )
    val feluccaMappedBadges =
        remember(allMidiMappings, trackIndex) {
            buildMap {
                allMidiMappings.forEach { mapping ->
                    val target = mapping.effectiveTarget()
                    if (mapping.effectiveBankId() == MIDI_BANK_FELUCCA &&
                        target is MidiTarget.FeluccaParamTarget &&
                        target.track != trackIndex
                    ) {
                        FeluccaParam.fromNativeId(target.paramId)?.let { param ->
                            put(param, mapping.inputBadge())
                        }
                    }
                }
                allMidiMappings.forEach { mapping ->
                    val target = mapping.effectiveTarget()
                    if (mapping.effectiveBankId() == MIDI_BANK_FELUCCA &&
                        target is MidiTarget.FeluccaParamTarget &&
                        target.track == trackIndex
                    ) {
                        FeluccaParam.fromNativeId(target.paramId)?.let { param ->
                            put(param, mapping.inputBadge())
                        }
                    }
                }
            }
        }

    LaunchedEffect(trackIndex, viewModel) {
        if (midiRouter?.learnTarget is MidiTarget.FeluccaParamTarget) {
            midiRouter.stopLearn()
        }
        viewModel.setTrack(trackIndex)
    }

    LaunchedEffect(midiLearnMode) {
        viewModel.setMidiLearnMode(midiLearnMode)
        if (!midiLearnMode && midiRouter?.learnTarget is MidiTarget.FeluccaParamTarget) {
            midiRouter.stopLearn()
        }
    }

    // Stop any armed Felucca learn target when the active engine changes (including via catalogue/restore).
    LaunchedEffect(uiState.activeEngine) {
        if (midiRouter?.learnTarget is MidiTarget.FeluccaParamTarget) {
            midiRouter.stopLearn()
        }
    }

    val latestOnLearnModeChange by rememberUpdatedState(onMidiLearnModeChange)
    LaunchedEffect(uiState.learnCaptureCount) {
        if (uiState.learnCaptureCount > 0) {
            latestOnLearnModeChange?.invoke(false)
        }
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    val latestViewModel by rememberUpdatedState(viewModel)
    val latestTrackIndex by rememberUpdatedState(trackIndex)
    val midiLearnEnabled = store.supportsMidiLearn
    DisposableEffect(midiRouter, midiLearnEnabled) {
        val router = midiRouter
        if (midiLearnEnabled && router != null) {
            val listener: (Int, MidiTarget, Float) -> Unit = { ccNumber, target, _ ->
                if (target is MidiTarget.FeluccaParamTarget && target.track == latestTrackIndex) {
                    val param = FeluccaParam.fromNativeId(target.paramId)
                    if (param != null) {
                        // Thread-safe StateFlow update; LaunchedEffect(learnCaptureCount) notifies Compose on main.
                        latestViewModel.onMidiLearnCaptured(ccNumber, param)
                    }
                }
            }
            router.addLearnCapturedListener(listener)
            onDispose {
                if (router.learnTarget is MidiTarget.FeluccaParamTarget) {
                    router.stopLearn()
                }
                router.removeLearnCapturedListener(listener)
            }
        } else {
            onDispose {}
        }
    }

    CompositionLocalProvider(LocalFeluccaMappedBadges provides feluccaMappedBadges) {
        FeluccaDeviceContent(
            uiState = uiState,
            onSelectEngine = { engine ->
                if (midiRouter?.learnTarget is MidiTarget.FeluccaParamTarget) {
                    midiRouter.stopLearn()
                }
                viewModel.selectEngine(engine)
            },
            onStepPreset = viewModel::stepPreset,
            onToggleMono = viewModel::toggleMono,
            onSelectPage = viewModel::selectPage,
            onSetParam = viewModel::setParam,
            onParamDragEnd = viewModel::commitParamGesture,
            onSetParamRaw = viewModel::setParamRaw,
            onSelectParamForLearn = { param ->
                if (midiLearnEnabled) {
                    viewModel.selectParamForLearn(param)
                    midiRouter?.startLearn(MidiTarget.FeluccaParamTarget(trackIndex, param.nativeId))
                }
            },
            modifier = modifier,
        )
    }
}

@Composable
internal fun FeluccaDeviceContent(
    uiState: FeluccaDeviceUiState,
    onSelectEngine: (FeluccaEngine) -> Unit,
    onStepPreset: (Int) -> Unit,
    onToggleMono: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onSetParam: (FeluccaParam, Float) -> Unit,
    onParamDragEnd: (FeluccaParam) -> Unit = {},
    onSetParamRaw: (FeluccaParam, Int) -> Unit,
    onSelectParamForLearn: (FeluccaParam) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val descriptor = uiState.activeDescriptor

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("felucca-device-root"),
    ) {
        val isCompactWidth = maxWidth < 460.dp
        val isWideEditRow = maxWidth >= 680.dp
        val knobSize = if (isCompactWidth) 48.dp else 56.dp

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            FeluccaEngineSelectorBar(
                activeEngine = uiState.activeEngine,
                onSelectEngine = onSelectEngine,
            )

            if (descriptor == null) {
                SootSectionCard(title = "FELUCCA ENGINE") {
                    Text(
                        text = "Native Felucca synthesis bank unavailable on this build.",
                        style = LabelSmall,
                        color = colors.textSecondary,
                    )
                }
            } else {
                FeluccaPresetAndVoiceBar(
                    descriptor = descriptor,
                    presetIndex = uiState.presetIndex,
                    presetName = uiState.presetName,
                    isMono = uiState.paramValue(FeluccaParam.MONO) >= 0.5f,
                    onPrevPreset = { onStepPreset(-1) },
                    onNextPreset = { onStepPreset(1) },
                    onToggleMono = onToggleMono,
                )

                FeluccaHomeStrip(
                    descriptor = descriptor,
                    uiState = uiState,
                    knobSize = knobSize,
                    onSetParam = onSetParam,
                    onParamDragEnd = onParamDragEnd,
                    onSelectParamForLearn = onSelectParamForLearn,
                )

                FeluccaContextualVisual(
                    descriptor = descriptor,
                    uiState = uiState,
                )

                FeluccaEditPageCard(
                    descriptor = descriptor,
                    uiState = uiState,
                    isWideRow = isWideEditRow,
                    knobSize = knobSize,
                    onSelectPage = onSelectPage,
                    onSetParam = onSetParam,
                    onParamDragEnd = onParamDragEnd,
                    onSetParamRaw = onSetParamRaw,
                )

                FeluccaEnvelopeCard(
                    descriptor = descriptor,
                    uiState = uiState,
                    isCompactWidth = isCompactWidth,
                    onSetParam = onSetParam,
                    onParamDragEnd = onParamDragEnd,
                    onSetParamRaw = onSetParamRaw,
                )
            }
        }
    }
}

@Composable
private fun FeluccaEngineSelectorBar(
    activeEngine: FeluccaEngine,
    onSelectEngine: (FeluccaEngine) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeluccaEngine.entries.forEach { engine ->
            val isSelected = engine == activeEngine
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(FeluccaControlShape)
                        .background(if (isSelected) colors.amberSubtle else colors.soot1)
                        .border(
                            BorderHairline,
                            if (isSelected) colors.amber else colors.hairlineSubtle,
                            FeluccaControlShape,
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelectEngine(engine) },
                        )
                        .semantics { this.selected = isSelected }
                        .padding(horizontal = Spacing.md)
                        .testTag("felucca-engine-${engine.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = engine.displayName,
                    style = LabelSmall,
                    color = if (isSelected) colors.amber else colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FeluccaPresetAndVoiceBar(
    descriptor: FeluccaEngineDescriptor,
    presetIndex: Int,
    presetName: String,
    isMono: Boolean,
    onPrevPreset: () -> Unit,
    onNextPreset: () -> Unit,
    onToggleMono: () -> Unit,
) {
    val colors = SootTheme.colors
    val presetCount = descriptor.presets.size.coerceAtLeast(1)
    val displayNumber = (presetIndex + 1).coerceIn(1, presetCount)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = TouchTargetMin)
                    .clip(FeluccaControlShape)
                    .background(colors.soot1)
                    .border(BorderHairline, colors.hairline, FeluccaControlShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SootTooltipBox(tooltipText = "Previous preset") {
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                            .clickable(role = Role.Button, onClick = onPrevPreset)
                            .semantics { contentDescription = "Previous preset" }
                            .testTag("felucca-preset-prev"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChevronLeft,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = Spacing.xs)
                        .semantics(mergeDescendants = true) {}
                        .testTag("felucca-preset-label"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = presetName,
                    style = MonoMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.size(Spacing.xs))
                Text(
                    text = "$displayNumber/$presetCount",
                    style = CaptionSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }

            SootTooltipBox(tooltipText = "Next preset") {
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                            .clickable(role = Role.Button, onClick = onNextPreset)
                            .semantics { contentDescription = "Next preset" }
                            .testTag("felucca-preset-next"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        SootTooltipBox(tooltipText = if (isMono) "Switch to polyphonic voices" else "Switch to monophonic voice") {
            Box(
                modifier =
                    Modifier
                        .height(TouchTargetMin)
                        .widthIn(min = 64.dp)
                        .clip(FeluccaControlShape)
                        .background(if (isMono) colors.amberSubtle else colors.soot1)
                        .border(
                            BorderHairline,
                            if (isMono) colors.amber else colors.hairline,
                            FeluccaControlShape,
                        )
                        .toggleable(
                            value = isMono,
                            role = Role.Switch,
                            onValueChange = { onToggleMono() },
                        )
                        .semantics {
                            contentDescription = "Voice mode"
                            stateDescription = if (isMono) "Mono" else "Poly"
                        }
                        .padding(horizontal = Spacing.sm)
                        .testTag("felucca-mono-toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isMono) "MONO" else "POLY",
                    style = LabelSmall,
                    color = if (isMono) colors.amber else colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FeluccaHomeStrip(
    descriptor: FeluccaEngineDescriptor,
    uiState: FeluccaDeviceUiState,
    knobSize: Dp,
    onSetParam: (FeluccaParam, Float) -> Unit,
    onParamDragEnd: (FeluccaParam) -> Unit = {},
    onSelectParamForLearn: (FeluccaParam) -> Unit,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        title = "HOME",
        headerTrailing =
            if (uiState.midiLearnMode) {
                {
                    Text(
                        text =
                            if (uiState.selectedLearnParam != null) {
                                "MOVE MIDI CC"
                            } else {
                                "TAP KNOB TO LEARN"
                            },
                        style = CaptionSmall,
                        color = colors.midiLearn,
                        maxLines = 1,
                    )
                }
            } else {
                null
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.Top,
        ) {
            descriptor.homeKnobs.take(4).forEachIndexed { slot, param ->
                val paramDesc = descriptor.params.firstOrNull { it.param == param }
                if (paramDesc != null) {
                    val value = uiState.paramValue(param)
                    val effectiveLabel = effectiveParamLabel(descriptor, paramDesc, uiState)
                    val effectiveDesc =
                        if (effectiveLabel == paramDesc.label) paramDesc else paramDesc.copy(label = effectiveLabel)
                    val formatted = formatEffectiveValue(descriptor, paramDesc, uiState, value)
                    val isLearnSelected = uiState.midiLearnMode && uiState.selectedLearnParam == param
                    val mappedBadge = LocalFeluccaMappedBadges.current[param]
                    val displayValueText = if (uiState.midiLearnMode && mappedBadge != null) mappedBadge else formatted

                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .then(
                                    if (uiState.midiLearnMode) {
                                        Modifier
                                            .clip(FeluccaControlShape)
                                            .border(
                                                if (isLearnSelected) BorderFocus else BorderHairline,
                                                if (!isLearnSelected && mappedBadge != null) colors.signalTeal else colors.midiLearn,
                                                FeluccaControlShape,
                                            )
                                            .padding(2.dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                .testTag("felucca-home-knob-$slot"),
                        contentAlignment = Alignment.Center,
                    ) {
                        FeluccaDialControl(
                            descriptor = effectiveDesc,
                            value = value,
                            valueText = displayValueText,
                            size = knobSize,
                            accentColor =
                                if (uiState.midiLearnMode && !isLearnSelected && mappedBadge != null) {
                                    colors.signalTeal
                                } else {
                                    colors.amber
                                },
                            enabled = true,
                            isMidiLearning = isLearnSelected,
                            onValueChange = { if (!uiState.midiLearnMode) onSetParam(param, it) },
                            onDragEnd = { if (!uiState.midiLearnMode) onParamDragEnd(param) },
                        )
                        if (uiState.midiLearnMode) {
                            Box(
                                modifier =
                                    Modifier
                                        .matchParentSize()
                                        .semantics {
                                            contentDescription = "Learn MIDI CC for $effectiveLabel"
                                            stateDescription =
                                                if (isLearnSelected) "Listening for MIDI CC" else "Ready to learn"
                                        }
                                        .clickable(role = Role.Button) {
                                            onSelectParamForLearn(param)
                                        },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeluccaContextualVisual(
    descriptor: FeluccaEngineDescriptor,
    uiState: FeluccaDeviceUiState,
) {
    when (descriptor.engine) {
        FeluccaEngine.WHEEL -> {
            val reg = rawValueFor(descriptor, uiState, FeluccaParam.E0)
            val sub = rawValueFor(descriptor, uiState, FeluccaParam.E1)
            val body = rawValueFor(descriptor, uiState, FeluccaParam.E2)
            val top = rawValueFor(descriptor, uiState, FeluccaParam.E3)
            val perc = rawValueFor(descriptor, uiState, FeluccaParam.E4)
            val levels =
                remember(reg, sub, body, top, perc) {
                    computeWheelDrawbarLevels(reg, sub, body, top, perc)
                }
            SootDrawbarStrip(
                levels = levels,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("felucca-wheel-drawbars"),
            )
        }
        FeluccaEngine.LOFI -> {
            val waveMode = rawValueFor(descriptor, uiState, FeluccaParam.E1)
            // RW_WRAM = 4 in eng_lofi.c
            if (waveMode == 4) {
                val dutyRaw = rawValueFor(descriptor, uiState, FeluccaParam.E2)
                val tableIdx = (dutyRaw / 8).coerceIn(0, LOFI_WRAM_NAMES.lastIndex)
                val samples = remember(tableIdx) { decodeLofiWaveRam(tableIdx) }
                SootChipWaveView(
                    samples = samples,
                    waveName = LOFI_WRAM_NAMES[tableIdx],
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("felucca-lofi-wave"),
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun FeluccaEditPageCard(
    descriptor: FeluccaEngineDescriptor,
    uiState: FeluccaDeviceUiState,
    isWideRow: Boolean,
    knobSize: Dp,
    onSelectPage: (Int) -> Unit,
    onSetParam: (FeluccaParam, Float) -> Unit,
    onParamDragEnd: (FeluccaParam) -> Unit = {},
    onSetParamRaw: (FeluccaParam, Int) -> Unit,
) {
    val colors = SootTheme.colors
    val pageTitles =
        remember(descriptor) {
            listOf(
                descriptor.pageTitles.getOrElse(0) { "EDIT 1" },
                descriptor.pageTitles.getOrElse(1) { "EDIT 2" },
            )
        }
    val activePage = uiState.activePageIndex.coerceIn(0, 1)
    val pageParams = if (activePage == 0) PAGE_0_PARAMS else PAGE_1_PARAMS

    SootSectionCard(title = null, headerTrailing = null) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            pageTitles.forEachIndexed { idx, title ->
                val isSelected = idx == activePage
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = TouchTargetMin)
                            .clip(FeluccaControlShape)
                            .background(if (isSelected) colors.amberSubtle else colors.soot0)
                            .border(
                                BorderHairline,
                                if (isSelected) colors.amber else colors.hairlineSubtle,
                                FeluccaControlShape,
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = { onSelectPage(idx) },
                            )
                            .semantics { this.selected = isSelected }
                            .padding(horizontal = Spacing.sm)
                            .testTag("felucca-page-$idx"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        style = LabelSmall,
                        color = if (isSelected) colors.amber else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (isWideRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pageParams.forEach { param ->
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        FeluccaParamControl(
                            engineDescriptor = descriptor,
                            param = param,
                            uiState = uiState,
                            knobSize = knobSize,
                            onSetParam = onSetParam,
                    onParamDragEnd = onParamDragEnd,
                            onSetParamRaw = onSetParamRaw,
                        )
                    }
                }
            }
        } else {
            // 2x2 grid keeps SootEnumSelector (>= 88dp chevrons + text) cleanly unclipped on 360dp widths.
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                for (rowStart in 0..2 step 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (col in 0..1) {
                            val param = pageParams[rowStart + col]
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                FeluccaParamControl(
                                    engineDescriptor = descriptor,
                                    param = param,
                                    uiState = uiState,
                                    knobSize = knobSize,
                                    onSetParam = onSetParam,
                    onParamDragEnd = onParamDragEnd,
                                    onSetParamRaw = onSetParamRaw,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeluccaEnvelopeCard(
    descriptor: FeluccaEngineDescriptor,
    uiState: FeluccaDeviceUiState,
    isCompactWidth: Boolean,
    onSetParam: (FeluccaParam, Float) -> Unit,
    onParamDragEnd: (FeluccaParam) -> Unit = {},
    onSetParamRaw: (FeluccaParam, Int) -> Unit,
) {
    val colors = SootTheme.colors
    val dialSize = if (isCompactWidth) 44.dp else 48.dp

    SootSectionCard(title = "ENVELOPE") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.Top,
        ) {
            ENVELOPE_PARAMS.forEach { param ->
                val paramDesc = descriptor.params.firstOrNull { it.param == param }
                if (paramDesc != null) {
                    val value = uiState.paramValue(param)
                    val accent = if (param == FeluccaParam.FENV) colors.signalTeal else colors.amber
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .testTag("felucca-param-${param.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        FeluccaDialControl(
                            descriptor = paramDesc,
                            value = value,
                            valueText = formatFeluccaParamValue(paramDesc, value),
                            size = dialSize,
                            accentColor = accent,
                            enabled = true,
                            isMidiLearning = false,
                            onValueChange = { onSetParam(param, it) },
                            onDragEnd = { onParamDragEnd(param) },
                        )
                    }
                }
            }
        }

        if (descriptor.engine == FeluccaEngine.ANALOG) {
            val ftypeDesc = descriptor.params.firstOrNull { it.param == FeluccaParam.FTYPE }
            if (ftypeDesc != null) {
                val raw = rawValueFor(descriptor, uiState, FeluccaParam.FTYPE)
                val options = ftypeDesc.enumNames.ifEmpty { FTYPE_FALLBACK_OPTIONS }
                SootEnumSelector(
                    label = ftypeDesc.label,
                    options = options,
                    selectedIndex = (raw - ftypeDesc.min).coerceIn(0, options.lastIndex),
                    onSelect = { idx -> onSetParamRaw(FeluccaParam.FTYPE, ftypeDesc.min + idx) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("felucca-param-ftype"),
                )
            }
        }
    }
}

@Composable
private fun FeluccaParamControl(
    engineDescriptor: FeluccaEngineDescriptor,
    param: FeluccaParam,
    uiState: FeluccaDeviceUiState,
    knobSize: Dp,
    onSetParam: (FeluccaParam, Float) -> Unit,
    onParamDragEnd: (FeluccaParam) -> Unit = {},
    onSetParamRaw: (FeluccaParam, Int) -> Unit,
) {
    val paramDesc = engineDescriptor.params.firstOrNull { it.param == param } ?: return
    val value = uiState.paramValue(param)
    val tag = "felucca-param-${param.name.lowercase()}"
    val effectiveLabel = effectiveParamLabel(engineDescriptor, paramDesc, uiState)

    when {
        paramDesc.format == FeluccaParamFormat.ENUM && paramDesc.enumNames.isNotEmpty() -> {
            val raw = denormalizeParamValue(value, paramDesc.min, paramDesc.max)
            val idx = (raw - paramDesc.min).coerceIn(0, paramDesc.enumNames.lastIndex)
            SootEnumSelector(
                label = effectiveLabel,
                options = paramDesc.enumNames,
                selectedIndex = idx,
                onSelect = { nextIdx -> onSetParamRaw(param, paramDesc.min + nextIdx) },
                modifier = Modifier.fillMaxWidth().testTag(tag),
            )
        }
        paramDesc.format == FeluccaParamFormat.ONOFF -> {
            val raw = denormalizeParamValue(value, paramDesc.min, paramDesc.max)
            SootEnumSelector(
                label = effectiveLabel,
                options = ON_OFF_OPTIONS,
                selectedIndex = if (raw > 0) 1 else 0,
                onSelect = { nextIdx -> onSetParam(param, if (nextIdx > 0) 1f else 0f) },
                modifier = Modifier.fillMaxWidth().testTag(tag),
            )
        }
        else -> {
            val effectiveDesc =
                if (effectiveLabel == paramDesc.label) paramDesc else paramDesc.copy(label = effectiveLabel)
            FeluccaDialControl(
                descriptor = effectiveDesc,
                value = value,
                valueText = formatEffectiveValue(engineDescriptor, paramDesc, uiState, value),
                size = knobSize,
                accentColor = SootTheme.colors.amber,
                enabled = true,
                isMidiLearning = false,
                onValueChange = { onSetParam(param, it) },
                modifier = Modifier.testTag(tag),
            )
        }
    }
}

@Composable
private fun FeluccaDialControl(
    descriptor: FeluccaParamDescriptor,
    value: Float,
    valueText: String,
    size: Dp,
    accentColor: Color,
    enabled: Boolean,
    isMidiLearning: Boolean,
    onValueChange: (Float) -> Unit,
    onDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val defaultNorm = normalizeParamValue(descriptor.defaultValue, descriptor.min, descriptor.max)
    val isBipolar = descriptor.min < 0 || descriptor.format == FeluccaParamFormat.BIPCT
    if (isBipolar) {
        val centerNorm =
            if (descriptor.min < 0 && descriptor.max > 0) {
                normalizeParamValue(0, descriptor.min, descriptor.max)
            } else {
                0.5f
            }
        SootBipolarDial(
            value = value,
            onValueChange = onValueChange,
            onDragEnd = onDragEnd,
            label = descriptor.label,
            valueText = valueText,
            centerValue = centerNorm,
            defaultValue = defaultNorm,
            size = size,
            accentColor = accentColor,
            enabled = enabled,
            isMidiLearning = isMidiLearning,
            modifier = modifier,
        )
    } else {
        SootDial(
            value = value,
            onValueChange = onValueChange,
            onDragEnd = onDragEnd,
            label = descriptor.label,
            valueText = valueText,
            defaultValue = defaultNorm,
            size = size,
            accentColor = accentColor,
            enabled = enabled,
            isMidiLearning = isMidiLearning,
            modifier = modifier,
        )
    }
}

private fun rawValueFor(
    descriptor: FeluccaEngineDescriptor,
    uiState: FeluccaDeviceUiState,
    param: FeluccaParam,
): Int {
    val pDesc = descriptor.params.firstOrNull { it.param == param } ?: return 0
    return denormalizeParamValue(uiState.paramValue(param), pDesc.min, pDesc.max)
}

internal fun effectiveParamLabel(
    engineDescriptor: FeluccaEngineDescriptor,
    paramDesc: FeluccaParamDescriptor,
    uiState: FeluccaDeviceUiState,
): String =
    when (engineDescriptor.engine) {
        FeluccaEngine.ANALOG ->
            when {
                paramDesc.param == FeluccaParam.E1 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E0) == 5 ->
                    "SYNC"
                paramDesc.param == FeluccaParam.E2 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E0) == 6 ->
                    "SUB"
                else -> paramDesc.label
            }
        FeluccaEngine.LOFI ->
            when {
                paramDesc.param == FeluccaParam.E2 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E1) == 4 ->
                    "WAV#"
                paramDesc.param == FeluccaParam.E3 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E0) == 4 ->
                    "DCY"
                else -> paramDesc.label
            }
        FeluccaEngine.NOISE -> {
            val mode = rawValueFor(engineDescriptor, uiState, FeluccaParam.E0)
            when {
                paramDesc.param == FeluccaParam.E5 && mode >= 2 -> "LEN"
                paramDesc.param == FeluccaParam.E7 && mode >= 2 -> "CLK"
                else -> paramDesc.label
            }
        }
        else -> paramDesc.label
    }

internal fun formatEffectiveValue(
    engineDescriptor: FeluccaEngineDescriptor,
    paramDesc: FeluccaParamDescriptor,
    uiState: FeluccaDeviceUiState,
    normalized: Float,
): String {
    val raw = denormalizeParamValue(normalized, paramDesc.min, paramDesc.max)
    return when (engineDescriptor.engine) {
        FeluccaEngine.ANALOG ->
            if (paramDesc.param == FeluccaParam.E1 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E0) == 5) {
                raw.toString()
            } else {
                formatFeluccaParamValue(paramDesc, normalized)
            }
        FeluccaEngine.LOFI ->
            when {
                paramDesc.param == FeluccaParam.E2 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E1) == 4 ->
                    LOFI_WRAM_NAMES[(raw / 8).coerceIn(0, LOFI_WRAM_NAMES.lastIndex)]
                paramDesc.param == FeluccaParam.E3 && rawValueFor(engineDescriptor, uiState, FeluccaParam.E0) == 4 ->
                    LOFI_DCY_NAMES[(raw / 4).coerceIn(0, LOFI_DCY_NAMES.lastIndex)]
                else -> formatFeluccaParamValue(paramDesc, normalized)
            }
        FeluccaEngine.NOISE -> {
            val mode = rawValueFor(engineDescriptor, uiState, FeluccaParam.E0)
            when {
                paramDesc.param == FeluccaParam.E5 && mode == 2 ->
                    NOISE_LONG_NAMES[(raw / 16).coerceIn(0, NOISE_LONG_NAMES.lastIndex)]
                paramDesc.param == FeluccaParam.E5 && mode == 3 ->
                    NOISE_META_NAMES[(raw / 16).coerceIn(0, NOISE_META_NAMES.lastIndex)]
                paramDesc.param == FeluccaParam.E7 && mode >= 2 -> "${raw}st"
                else -> formatFeluccaParamValue(paramDesc, normalized)
            }
        }
        else -> formatFeluccaParamValue(paramDesc, normalized)
    }
}
