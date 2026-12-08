package com.jujidaw.ui.modules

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jujidaw.JujiDawApp
import com.jujidaw.data.MidiMapping
import com.jujidaw.data.formatMidiInputBadge
import com.jujidaw.midi.MidiRouter
import com.jujidaw.model.MidiTarget
import com.jujidaw.project.ModulePageDescriptor
import com.jujidaw.project.ModuleParamDescriptor
import com.jujidaw.project.SoundModuleBackend
import com.jujidaw.project.SoundModuleDescriptor
import com.jujidaw.project.TrackInstrumentRegistry
import com.jujidaw.ui.components.SootDial
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.components.SootTooltipBox
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private val ModuleControlShape = RoundedCornerShape(RadiusSm)

private data class ModuleLearnFeedback(
    val seq: Long,
    val sourceCc: Int,
    val label: String,
)

/**
 * Metadata-driven Shape device surface for any registered [SoundModuleBackend].
 * Renders MIDI channel assignment, preset/program stepper, page tabs, CC dials,
 * and thread-safe MIDI Learn feedback without hardcoding module-specific layouts.
 */
@Composable
fun ModuleDeviceView(
    trackIndex: Int,
    moduleId: String,
    assignedChannel: Int,
    onAssignChannel: (Int) -> Unit,
    midiLearnMode: Boolean,
    onMidiLearnModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    backend: SoundModuleBackend? = TrackInstrumentRegistry.moduleBackend(moduleId),
    midiRouter: MidiRouter? = null,
) {
    val colors = SootTheme.colors
    val context = LocalContext.current
    val resolvedRouter =
        midiRouter ?: remember(context) { (context.applicationContext as? JujiDawApp)?.midiRouter }

    if (backend == null) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(colors.soot0)
                    .padding(Spacing.sm)
                    .testTag("module-device-root"),
        ) {
            SootSectionCard(title = moduleId.uppercase()) {
                Text(
                    text = "Sound module '$moduleId' is unavailable on this build.",
                    style = BodyMedium,
                    color = colors.textSecondary,
                )
            }
        }
        return
    }

    val descriptor = remember(backend) { backend.descriptor() }
    val safeChannel = assignedChannel.coerceIn(0, (descriptor.channelCount - 1).coerceAtLeast(0))
    val pages =
        remember(descriptor) {
            if (descriptor.pages.isNotEmpty()) {
                descriptor.pages
            } else {
                listOf(ModulePageDescriptor(id = "main", title = "Controls"))
            }
        }
    var activePageId by rememberSaveable(moduleId, descriptor.moduleId) {
        mutableStateOf(pages.first().id)
    }
    if (pages.none { it.id == activePageId }) {
        activePageId = pages.first().id
    }

    val ccValues =
        remember(trackIndex, moduleId, safeChannel, descriptor) {
            mutableStateMapOf<Int, Int>().apply {
                descriptor.parameters.forEach { param -> put(param.cc, param.defaultValue) }
                putAll(backend.currentCcValues(trackIndex, safeChannel))
            }
        }
    var currentProgram by remember(trackIndex, moduleId, safeChannel) {
        mutableIntStateOf(backend.currentProgram(trackIndex, safeChannel).coerceIn(0, 127))
    }
    var armedLearnCc by remember(trackIndex, moduleId, safeChannel) {
        mutableStateOf<Int?>(null)
    }
    val backendRevision by backend.stateRevision.collectAsStateWithLifecycle()
    val registryRevision by TrackInstrumentRegistry.moduleStateRevision.collectAsStateWithLifecycle()
    val latestOnMidiLearnModeChange by rememberUpdatedState(onMidiLearnModeChange)
    val allMappings by (
        resolvedRouter?.mappings?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyList<MidiMapping>()) }
        )
    val mappedBadgeByParam =
        remember(allMappings, moduleId, safeChannel) {
            buildMap {
                // Populate module-wide bank fallbacks first, then prefer exact channel match.
                allMappings.forEach { mapping ->
                    val target = mapping.effectiveTarget()
                    if (target is MidiTarget.ModuleCcTarget && target.moduleId == moduleId) {
                        put(target.ccNumber, mapping.inputBadge())
                    }
                }
                allMappings.forEach { mapping ->
                    val target = mapping.effectiveTarget()
                    if (target is MidiTarget.ModuleCcTarget &&
                        target.moduleId == moduleId &&
                        target.channel == safeChannel
                    ) {
                        put(target.ccNumber, mapping.inputBadge())
                    }
                }
            }
        }

    val learnFeedbackSeq = remember { AtomicLong(0L) }
    val learnFeedbackFlow = remember { MutableStateFlow<ModuleLearnFeedback?>(null) }

    LaunchedEffect(trackIndex, moduleId, safeChannel, backendRevision, registryRevision) {
        val nextProgram = backend.currentProgram(trackIndex, safeChannel).coerceIn(0, 127)
        if (nextProgram != currentProgram) {
            descriptor.parameters.forEach { param -> ccValues[param.cc] = param.defaultValue }
        }
        currentProgram = nextProgram
        backend.currentCcValues(trackIndex, safeChannel).forEach { (cc, raw) ->
            ccValues[cc] = raw
        }
    }

    LaunchedEffect(Unit) {
        learnFeedbackFlow.collectLatest { event ->
            if (event != null) {
                armedLearnCc = null
                latestOnMidiLearnModeChange(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        "Mapped ${formatMidiInputBadge(event.sourceCc)} -> ${event.label}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    LaunchedEffect(midiLearnMode, trackIndex, moduleId, safeChannel, resolvedRouter) {
        if (!midiLearnMode) {
            armedLearnCc = null
            val active = resolvedRouter?.learnTarget
            if (active is MidiTarget.ModuleCcTarget &&
                active.moduleId == moduleId &&
                active.channel == safeChannel
            ) {
                resolvedRouter.stopLearn()
            }
        }
    }

    DisposableEffect(resolvedRouter, backend.moduleId, safeChannel, descriptor) {
        val router = resolvedRouter
        if (router != null) {
            val listener: (Int, MidiTarget, Float) -> Unit = { ccNumber, target, _ ->
                if (target is MidiTarget.ModuleCcTarget &&
                    target.moduleId == moduleId &&
                    target.channel == safeChannel
                ) {
                    val paramLabel =
                        descriptor.parameters.firstOrNull { it.cc == target.ccNumber }?.label
                            ?: "CC ${target.ccNumber}"
                    learnFeedbackFlow.value =
                        ModuleLearnFeedback(
                            seq = learnFeedbackSeq.incrementAndGet(),
                            sourceCc = ccNumber,
                            label = paramLabel,
                        )
                }
            }
            router.addLearnCapturedListener(listener)
            onDispose {
                router.removeLearnCapturedListener(listener)
                val active = router.learnTarget
                if (active is MidiTarget.ModuleCcTarget &&
                    active.moduleId == moduleId &&
                    active.channel == safeChannel
                ) {
                    router.stopLearn()
                }
            }
        } else {
            onDispose {}
        }
    }

    val pageParams =
        remember(descriptor, activePageId, pages) {
            val filtered =
                if (descriptor.pages.isEmpty()) {
                    descriptor.parameters
                } else {
                    descriptor.parameters.filter { it.pageId == activePageId }
                }
            if (filtered.isEmpty() && pages.size == 1) descriptor.parameters else filtered
        }

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.soot0)
                .testTag("module-device-root"),
    ) {
        val isCompactWidth = maxWidth < 460.dp
        val isWideGrid = maxWidth >= 680.dp
        val columns = if (isWideGrid) 4 else 2
        val knobSize = if (isCompactWidth) 48.dp else 56.dp

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ModuleChannelSelectorBar(
                descriptor = descriptor,
                trackIndex = trackIndex,
                assignedChannel = safeChannel,
                backend = backend,
                onAssignChannel = onAssignChannel,
            )

            ModulePresetStepperBar(
                descriptor = descriptor,
                currentProgram = currentProgram,
                onStepProgram = { delta ->
                    val nextProgram = stepProgramIndex(descriptor, currentProgram, delta)
                    if (backend.programChange(trackIndex, nextProgram, safeChannel)) {
                        currentProgram = nextProgram
                        descriptor.parameters.forEach { param -> ccValues[param.cc] = param.defaultValue }
                        backend.currentCcValues(trackIndex, safeChannel).forEach { (cc, raw) ->
                            ccValues[cc] = raw
                        }
                        TrackInstrumentRegistry.notifyModuleStateChanged()
                    }
                },
            )

            SootSectionCard(
                title = "${descriptor.displayName} · CH ${safeChannel + 1}",
            ) {
                if (pages.size > 1) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .selectableGroup()
                                .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        pages.forEach { page ->
                            val isSelected = page.id == activePageId
                            Box(
                                modifier =
                                    Modifier
                                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                        .clip(ModuleControlShape)
                                        .background(if (isSelected) colors.amberSubtle else colors.soot0)
                                        .border(
                                            BorderHairline,
                                            if (isSelected) colors.amber else colors.hairlineSubtle,
                                            ModuleControlShape,
                                        )
                                        .selectable(
                                            selected = isSelected,
                                            role = Role.Tab,
                                            onClick = { activePageId = page.id },
                                        )
                                        .semantics { this.selected = isSelected }
                                        .padding(horizontal = Spacing.sm)
                                        .testTag("module-device-page-${page.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = page.title,
                                    style = LabelSmall,
                                    color = if (isSelected) colors.amber else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (pageParams.isEmpty()) {
                    Text(
                        text = "No parameters defined for this page.",
                        style = BodyMedium,
                        color = colors.textSecondary,
                    )
                } else {
                    ModuleParameterGrid(
                        params = pageParams,
                        columns = columns,
                        knobSize = knobSize,
                        ccValues = ccValues,
                        midiLearnMode = midiLearnMode,
                        armedLearnCc = armedLearnCc,
                        mappedBadgeByParam = mappedBadgeByParam,
                        onSetParam = { param, norm ->
                            val span = (param.maxValue - param.minValue).coerceAtLeast(1)
                            val raw =
                                (param.minValue + norm.coerceIn(0f, 1f) * span)
                                    .roundToInt()
                                    .coerceIn(param.minValue, param.maxValue)
                            ccValues[param.cc] = raw
                            val scaled = raw / 127f
                            backend.sendCc(trackIndex, param.cc, scaled, safeChannel)
                        },
                        onSelectLearnTarget = { param ->
                            armedLearnCc = param.cc
                            resolvedRouter?.startLearn(
                                MidiTarget.ModuleCcTarget(
                                    moduleId = moduleId,
                                    channel = safeChannel,
                                    ccNumber = param.cc,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModuleChannelSelectorBar(
    descriptor: SoundModuleDescriptor,
    trackIndex: Int,
    assignedChannel: Int,
    backend: SoundModuleBackend,
    onAssignChannel: (Int) -> Unit,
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
        for (ch in 0 until descriptor.channelCount) {
            val isSelected = ch == assignedChannel
            val occupied = backend.isChannelOccupied(ch, excludingTrackIndex = trackIndex)
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clip(ModuleControlShape)
                        .background(if (isSelected) colors.amberSubtle else colors.soot1)
                        .border(
                            BorderHairline,
                            when {
                                isSelected -> colors.amber
                                occupied -> colors.hairline
                                else -> colors.hairlineSubtle
                            },
                            ModuleControlShape,
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onAssignChannel(ch) },
                        )
                        .semantics { this.selected = isSelected }
                        .padding(horizontal = Spacing.sm)
                        .testTag("module-device-ch-$ch"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (occupied && !isSelected) "CH${ch + 1}*" else "CH${ch + 1}",
                    style = LabelSmall,
                    color =
                        when {
                            isSelected -> colors.amber
                            occupied -> colors.textSecondary
                            else -> colors.textPrimary
                        },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ModulePresetStepperBar(
    descriptor: SoundModuleDescriptor,
    currentProgram: Int,
    onStepProgram: (Int) -> Unit,
) {
    val colors = SootTheme.colors
    val matchedPreset = descriptor.presets.firstOrNull { it.program == currentProgram }
    val presetCount = descriptor.presets.size
    val displayIndex =
        if (matchedPreset != null) {
            descriptor.presets.indexOf(matchedPreset) + 1
        } else {
            currentProgram + 1
        }
    val displayTotal = if (presetCount > 0) presetCount else 128
    val displayTitle = matchedPreset?.name ?: "Program ${currentProgram + 1}"

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = TouchTargetMin)
                .clip(ModuleControlShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, ModuleControlShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SootTooltipBox(tooltipText = "Previous patch") {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clickable(role = Role.Button) { onStepProgram(-1) }
                        .semantics { contentDescription = "Previous patch" }
                        .testTag("module-device-preset-prev"),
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
                    .testTag("module-device-preset-name"),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = displayTitle,
                style = MonoMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.size(Spacing.xs))
            Text(
                text = "$displayIndex/$displayTotal",
                style = CaptionSmall,
                color = colors.textSecondary,
                maxLines = 1,
            )
        }

        SootTooltipBox(tooltipText = "Next patch") {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                        .clickable(role = Role.Button) { onStepProgram(1) }
                        .semantics { contentDescription = "Next patch" }
                        .testTag("module-device-preset-next"),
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
}

@Composable
private fun ModuleParameterGrid(
    params: List<ModuleParamDescriptor>,
    columns: Int,
    knobSize: Dp,
    ccValues: Map<Int, Int>,
    midiLearnMode: Boolean,
    armedLearnCc: Int?,
    mappedBadgeByParam: Map<Int, String>,
    onSetParam: (ModuleParamDescriptor, Float) -> Unit,
    onSelectLearnTarget: (ModuleParamDescriptor) -> Unit,
) {
    val colors = SootTheme.colors
    val rows = params.chunked(columns.coerceAtLeast(1))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        rows.forEach { rowParams ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowParams.forEach { param ->
                    key(param.cc) {
                        val rawValue = (ccValues[param.cc] ?: param.defaultValue).coerceIn(param.minValue, param.maxValue)
                        val span = (param.maxValue - param.minValue).coerceAtLeast(1)
                        val norm = ((rawValue - param.minValue).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                        val defaultNorm =
                            ((param.defaultValue - param.minValue).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                        val isLearningThis = midiLearnMode && armedLearnCc == param.cc
                        val mappedSourceBadge = mappedBadgeByParam[param.cc]
                        val accentColor = accentForRole(param.accentRole, colors.amber, colors.amber.copy(alpha = 0.82f), colors.signalTeal)

                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .then(
                                        if (midiLearnMode) {
                                            Modifier
                                                .clip(ModuleControlShape)
                                                .clickable(role = Role.Button) { onSelectLearnTarget(param) }
                                        } else {
                                            Modifier
                                        },
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            SootDial(
                                value = norm,
                                onValueChange = { nextNorm -> onSetParam(param, nextNorm) },
                                label = param.shortLabel,
                                valueText =
                                    if (midiLearnMode && mappedSourceBadge != null) {
                                        mappedSourceBadge
                                    } else {
                                        rawValue.toString()
                                    },
                                defaultValue = defaultNorm,
                                size = knobSize,
                                accentColor = accentColor,
                                enabled = !midiLearnMode,
                                isMidiLearning = isLearningThis,
                                modifier = Modifier.testTag("module-device-cc-${param.cc}"),
                            )
                        }
                    }
                }
                repeat((columns - rowParams.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun accentForRole(
    role: ModuleParamDescriptor.AccentRole,
    amber: Color,
    amberDim: Color,
    teal: Color,
): Color =
    when (role) {
        ModuleParamDescriptor.AccentRole.PRIMARY -> amber
        ModuleParamDescriptor.AccentRole.SECONDARY -> teal
        ModuleParamDescriptor.AccentRole.MODULATION -> amberDim
        ModuleParamDescriptor.AccentRole.FX -> teal
    }

private fun stepProgramIndex(
    descriptor: SoundModuleDescriptor,
    currentProgram: Int,
    delta: Int,
): Int {
    val presets = descriptor.presets
    if (presets.isEmpty()) {
        return (currentProgram + delta + 128) % 128
    }
    val currentIdx = presets.indexOfFirst { it.program == currentProgram }
    val nextIdx =
        if (currentIdx >= 0) {
            (currentIdx + delta + presets.size) % presets.size
        } else {
            0
        }
    return presets[nextIdx].program
}
