package com.jujidaw.ui.synth

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jujidaw.model.ModulationRoute
import com.jujidaw.model.ParamIds
import com.jujidaw.model.SynthState
import com.jujidaw.ui.components.SootDial
import com.jujidaw.ui.components.SootSectionCard
import com.jujidaw.ui.components.SootSegmentedControl
import com.jujidaw.ui.components.SootToggle
import com.jujidaw.ui.components.SootToggleRole
import com.jujidaw.ui.theme.BorderFocus
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.CaptionSmall
import com.jujidaw.ui.theme.KnobDefaultSize
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoMedium
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TouchTargetMin
import java.util.Locale
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class SynthSectionTab(val label: String) {
    MACROS("Macros"),
    OSC("Osc"),
    FILTER("Filter"),
    ENV("Env"),
    LFO("LFO"),
    FX("FX"),
    MOD("Mod"),
}

private val ChipShape = RoundedCornerShape(RadiusSm)

/** Per-paramId MIDI badge labels (`CCxx`, `PB`, `AT`) provided by [SynthScreen] for subtractive knobs. */
internal val LocalSynthMappedBadges = compositionLocalOf<Map<Int, String>> { emptyMap() }
private val WAVEFORM_LABELS = listOf("Saw", "Sqr", "Tri", "Sine")
private val FILTER_MODE_LABELS = listOf("LPF", "HPF", "BPF")
private val LFO_SHAPE_LABELS = listOf("Sin", "Sqr", "Saw", "Tri", "Rnd")
private val MOD_SOURCE_LABELS = listOf("LFO1", "LFO2", "ENV1", "ENV2", "Vel", "Aft")
private val MOD_DEST_LABELS = listOf("Pitch", "Cut", "Res", "Amp", "Mix", "LFO")

@Composable
internal fun SynthMacroView(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val filterModeLabel = FILTER_MODE_LABELS.getOrElse(state.filterMode) { "LPF" }
    val decayRelValue = decayReleaseMacroValue(state)
    val driveFxValue = driveFxMacroValue(state)
    val detuneMixValue = detuneMixMacroValue(state)

    Column(
        modifier = modifier.fillMaxWidth().testTag("synth-macro-view"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        SootSectionCard(
            modifier = Modifier.fillMaxWidth(),
            title = "TONE & MOTION",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("FILTER $filterModeLabel", style = LabelSmall, color = colors.signalTeal)
                        Text(formatFilterCutoff(state.filterCutoff), style = MonoMedium, color = colors.textPrimary)
                    }
                    SootFilterResponseView(
                        cutoff = state.filterCutoff,
                        resonance = state.filterResonance,
                        mode = state.filterMode,
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${WAVEFORM_LABELS.getOrElse(state.osc1Waveform) { "Saw" }} / ${WAVEFORM_LABELS.getOrElse(state.osc2Waveform) { "Saw" }}",
                            style = LabelSmall,
                            color = colors.amber,
                        )
                        Text(formatMacroPercent(state.oscMix), style = MonoMedium, color = colors.textPrimary)
                    }
                    SootEnvelopeCurveView(
                        attack = state.ampAttack,
                        decay = state.ampDecay,
                        sustain = state.ampSustain,
                        release = state.ampRelease,
                        filterDecay = state.filterDecay,
                        accentColor = colors.amber,
                        secondaryColor = colors.signalTeal,
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                    )
                }
            }
        }

        SootSectionCard(
            modifier = Modifier.fillMaxWidth(),
            title = "MACROS",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SynthParamDial(
                        value = state.filterCutoff,
                        onValueChange = { onStateChange(state.copy(filterCutoff = it)) },
                        label = "Cutoff",
                        valueText = formatFilterCutoff(state.filterCutoff),
                        defaultValue = 0.8f,
                        accentColor = colors.amber,
                        paramId = ParamIds.FILTER_CUTOFF,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                    SynthParamDial(
                        value = state.filterResonance,
                        onValueChange = { onStateChange(state.copy(filterResonance = it)) },
                        label = "Resonance",
                        valueText = formatMacroPercent(state.filterResonance),
                        defaultValue = 0f,
                        accentColor = colors.signalTeal,
                        paramId = ParamIds.FILTER_RESONANCE,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                    SynthParamDial(
                        value = state.ampAttack,
                        onValueChange = { onStateChange(state.copy(ampAttack = it)) },
                        label = "Attack",
                        valueText = formatEnvelopeSecondsAsMs(state.ampAttack),
                        defaultValue = 0.01f,
                        accentColor = colors.amber,
                        paramId = ParamIds.AMP_ATTACK,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SynthParamDial(
                        value = decayRelValue,
                        onValueChange = { onStateChange(withDecayReleaseMacro(state, it)) },
                        label = "Decay/Rel",
                        valueText = formatEnvelopeSecondsAsMs(decayRelValue),
                        defaultValue = 0.25f,
                        accentColor = colors.amber,
                        paramId = ParamIds.AMP_DECAY,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                    SynthParamDial(
                        value = driveFxValue,
                        onValueChange = { onStateChange(withDriveFxMacro(state, it)) },
                        label = "Drive/FX",
                        valueText = formatMacroPercent(driveFxValue),
                        defaultValue = 0f,
                        accentColor = colors.signalTeal,
                        paramId = ParamIds.DIST_DRIVE,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                    SynthParamDial(
                        value = detuneMixValue,
                        onValueChange = { onStateChange(withDetuneMixMacro(state, it)) },
                        label = "Detune/Mix",
                        valueText = formatMacroPercent(detuneMixValue),
                        defaultValue = 0.5f,
                        accentColor = colors.amber,
                        paramId = ParamIds.OSC_MIX,
                        learnMode = learnMode,
                        selectedParamId = selectedParamId,
                        onLearnSelect = onLearnSelect,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SynthOscTab(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-oscillators"),
        title = "OSCILLATORS",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            OscChannelRow(
                title = "OSC 1",
                waveform = state.osc1Waveform,
                level = state.osc1Level,
                accentColor = colors.amber,
                paramId = ParamIds.OSC1_LEVEL,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
                onSelectWave = { onStateChange(state.copy(osc1Waveform = it)) },
                onLevelChange = { onStateChange(state.copy(osc1Level = it)) },
            )
            OscChannelRow(
                title = "OSC 2",
                waveform = state.osc2Waveform,
                level = state.osc2Level,
                accentColor = colors.signalTeal,
                paramId = ParamIds.OSC2_LEVEL,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
                onSelectWave = { onStateChange(state.copy(osc2Waveform = it)) },
                onLevelChange = { onStateChange(state.copy(osc2Level = it)) },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SynthParamDial(
                    value = state.subOscLevel,
                    onValueChange = { onStateChange(state.copy(subOscLevel = it)) },
                    label = "Sub",
                    valueText = formatMacroPercent(state.subOscLevel),
                    defaultValue = 0f,
                    accentColor = colors.amber,
                    paramId = ParamIds.SUB_OSC_LEVEL,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
                SynthParamDial(
                    value = state.noiseLevel,
                    onValueChange = { onStateChange(state.copy(noiseLevel = it)) },
                    label = "Noise",
                    valueText = formatMacroPercent(state.noiseLevel),
                    defaultValue = 0f,
                    accentColor = colors.textSecondary,
                    paramId = ParamIds.NOISE_LEVEL,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
                SynthParamDial(
                    value = (state.oscDetune + 1f) * 0.5f,
                    onValueChange = { onStateChange(state.copy(oscDetune = it * 2f - 1f)) },
                    label = "Detune",
                    valueText = formatSignedPercent(state.oscDetune),
                    defaultValue = 0.5f,
                    accentColor = colors.signalTeal,
                    paramId = ParamIds.OSC_DETUNE,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
                SynthParamDial(
                    value = state.oscMix,
                    onValueChange = { onStateChange(state.copy(oscMix = it)) },
                    label = "Mix",
                    valueText = formatMacroPercent(state.oscMix),
                    defaultValue = 0.5f,
                    accentColor = colors.amber,
                    paramId = ParamIds.OSC_MIX,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
            }
            SootToggle(
                checked = state.oscSync,
                onCheckedChange = { onStateChange(state.copy(oscSync = it)) },
                label = "Osc Sync",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun OscChannelRow(
    title: String,
    waveform: Int,
    level: Float,
    accentColor: Color,
    paramId: Int,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    onSelectWave: (Int) -> Unit,
    onLevelChange: (Float) -> Unit,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ChipShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairlineSubtle, ChipShape)
                .padding(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(title, style = LabelSmall, color = accentColor)
                SootOscWaveformView(
                    waveform = waveform,
                    accentColor = accentColor,
                    modifier = Modifier.size(width = 76.dp, height = 24.dp),
                )
            }
            SootSegmentedControl(
                options = WAVEFORM_LABELS,
                selectedIndex = waveform.coerceIn(0, WAVEFORM_LABELS.lastIndex),
                onSelect = onSelectWave,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SynthParamDial(
            value = level,
            onValueChange = onLevelChange,
            label = "Level",
            valueText = formatMacroPercent(level),
            defaultValue = 1f,
            accentColor = accentColor,
            size = 48.dp,
            paramId = paramId,
            learnMode = learnMode,
            selectedParamId = selectedParamId,
            onLearnSelect = onLearnSelect,
        )
    }
}

@Composable
internal fun SynthFilterTab(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-filter"),
        title = "FILTER",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SootSegmentedControl(
                options = FILTER_MODE_LABELS,
                selectedIndex = state.filterMode.coerceIn(0, FILTER_MODE_LABELS.lastIndex),
                onSelect = { onStateChange(state.copy(filterMode = it)) },
                modifier = Modifier.fillMaxWidth(),
            )
            SootFilterResponseView(
                cutoff = state.filterCutoff,
                resonance = state.filterResonance,
                mode = state.filterMode,
                modifier = Modifier.fillMaxWidth().height(84.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SynthParamDial(
                    value = state.filterCutoff,
                    onValueChange = { onStateChange(state.copy(filterCutoff = it)) },
                    label = "Cutoff",
                    valueText = formatFilterCutoff(state.filterCutoff),
                    defaultValue = 0.8f,
                    accentColor = colors.amber,
                    paramId = ParamIds.FILTER_CUTOFF,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
                SynthParamDial(
                    value = state.filterResonance,
                    onValueChange = { onStateChange(state.copy(filterResonance = it)) },
                    label = "Resonance",
                    valueText = formatMacroPercent(state.filterResonance),
                    defaultValue = 0f,
                    accentColor = colors.signalTeal,
                    paramId = ParamIds.FILTER_RESONANCE,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
                SynthParamDial(
                    value = (state.filterEnvAmount + 1f) * 0.5f,
                    onValueChange = { onStateChange(state.copy(filterEnvAmount = it * 2f - 1f)) },
                    label = "Env Amt",
                    valueText = formatSignedPercent(state.filterEnvAmount),
                    defaultValue = 0.5f,
                    accentColor = colors.amber,
                    paramId = ParamIds.FILTER_ENV_AMOUNT,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
            }
        }
    }
}

@Composable
internal fun SynthEnvTab(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-envelopes"),
        title = "ENVELOPES",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SootEnvelopeCurveView(
                attack = state.ampAttack,
                decay = state.ampDecay,
                sustain = state.ampSustain,
                release = state.ampRelease,
                filterDecay = state.filterDecay,
                accentColor = colors.amber,
                secondaryColor = colors.signalTeal,
                modifier = Modifier.fillMaxWidth().height(72.dp),
            )
            Text("AMP ADSR", style = LabelSmall, color = colors.amber)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SynthParamDial(state.ampAttack, { onStateChange(state.copy(ampAttack = it)) }, "Attack", formatEnvelopeSecondsAsMs(state.ampAttack), 0.01f, colors.amber, 48.dp, ParamIds.AMP_ATTACK, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.ampDecay, { onStateChange(state.copy(ampDecay = it)) }, "Decay", formatEnvelopeSecondsAsMs(state.ampDecay), 0.3f, colors.amber, 48.dp, ParamIds.AMP_DECAY, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.ampSustain, { onStateChange(state.copy(ampSustain = it)) }, "Sustain", formatMacroPercent(state.ampSustain), 0.7f, colors.amber, 48.dp, ParamIds.AMP_SUSTAIN, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.ampRelease, { onStateChange(state.copy(ampRelease = it)) }, "Release", formatEnvelopeSecondsAsMs(state.ampRelease), 0.2f, colors.amber, 48.dp, ParamIds.AMP_RELEASE, learnMode, selectedParamId, onLearnSelect)
            }
            Text("FILTER ADSR", style = LabelSmall, color = colors.signalTeal)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SynthParamDial(state.filterAttack, { onStateChange(state.copy(filterAttack = it)) }, "F.Atk", formatEnvelopeSecondsAsMs(state.filterAttack), 0.01f, colors.signalTeal, 48.dp, ParamIds.FILTER_ATTACK, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.filterDecay, { onStateChange(state.copy(filterDecay = it)) }, "F.Dec", formatEnvelopeSecondsAsMs(state.filterDecay), 0.3f, colors.signalTeal, 48.dp, ParamIds.FILTER_DECAY, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.filterSustain, { onStateChange(state.copy(filterSustain = it)) }, "F.Sus", formatMacroPercent(state.filterSustain), 0.7f, colors.signalTeal, 48.dp, ParamIds.FILTER_SUSTAIN, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.filterRelease, { onStateChange(state.copy(filterRelease = it)) }, "F.Rel", formatEnvelopeSecondsAsMs(state.filterRelease), 0.2f, colors.signalTeal, 48.dp, ParamIds.FILTER_RELEASE, learnMode, selectedParamId, onLearnSelect)
            }
        }
    }
}

@Composable
internal fun SynthLfoTab(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-lfo"),
        title = "LFO",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            LfoChannelCard(
                title = "LFO 1",
                waveform = state.lfo1Waveform,
                rate = state.lfo1Rate,
                depth = state.lfo1Depth,
                accentColor = colors.amber,
                rateParamId = ParamIds.LFO1_RATE,
                depthParamId = ParamIds.LFO1_DEPTH,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
                onWaveSelect = { onStateChange(state.copy(lfo1Waveform = it)) },
                onRateChange = { onStateChange(state.copy(lfo1Rate = it)) },
                onDepthChange = { onStateChange(state.copy(lfo1Depth = it)) },
            )
            LfoChannelCard(
                title = "LFO 2",
                waveform = state.lfo2Waveform,
                rate = state.lfo2Rate,
                depth = state.lfo2Depth,
                accentColor = colors.signalTeal,
                rateParamId = ParamIds.LFO2_RATE,
                depthParamId = ParamIds.LFO2_DEPTH,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
                onWaveSelect = { onStateChange(state.copy(lfo2Waveform = it)) },
                onRateChange = { onStateChange(state.copy(lfo2Rate = it)) },
                onDepthChange = { onStateChange(state.copy(lfo2Depth = it)) },
            )
        }
    }
}

@Composable
private fun LfoChannelCard(
    title: String,
    waveform: Int,
    rate: Float,
    depth: Float,
    accentColor: Color,
    rateParamId: Int,
    depthParamId: Int,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    onWaveSelect: (Int) -> Unit,
    onRateChange: (Float) -> Unit,
    onDepthChange: (Float) -> Unit,
) {
    val colors = SootTheme.colors
    val rateHz = 0.01f + 49.99f * rate * rate
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ChipShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairlineSubtle, ChipShape)
                .padding(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = LabelSmall, color = accentColor)
            SootOscWaveformView(
                waveform = waveform,
                accentColor = if (depth > 0.01f) accentColor else colors.textSecondary,
                amplitudeScale = (0.25f + depth * 0.75f).coerceIn(0.25f, 1f),
                modifier = Modifier.size(width = 96.dp, height = 28.dp),
            )
        }
        SootSegmentedControl(
            options = LFO_SHAPE_LABELS,
            selectedIndex = waveform.coerceIn(0, LFO_SHAPE_LABELS.lastIndex),
            onSelect = onWaveSelect,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            SynthParamDial(
                value = rate,
                onValueChange = onRateChange,
                label = "Rate",
                valueText = String.format(Locale.US, "%.1fHz", rateHz),
                defaultValue = 0.3f,
                accentColor = accentColor,
                size = 48.dp,
                paramId = rateParamId,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
            )
            SynthParamDial(
                value = depth,
                onValueChange = onDepthChange,
                label = "Depth",
                valueText = formatMacroPercent(depth),
                defaultValue = 0f,
                accentColor = accentColor,
                size = 48.dp,
                paramId = depthParamId,
                learnMode = learnMode,
                selectedParamId = selectedParamId,
                onLearnSelect = onLearnSelect,
            )
        }
    }
}

@Composable
internal fun SynthFxTab(
    state: SynthState,
    onStateChange: (SynthState) -> Unit,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-effects"),
        title = "EFFECTS",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SootToggle(
                checked = state.effectsBypass,
                onCheckedChange = { onStateChange(state.copy(effectsBypass = it)) },
                label = "Bypass All FX",
                role = SootToggleRole.Record,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("REVERB", style = LabelSmall, color = colors.signalTeal)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SynthParamDial(state.reverbMix, { onStateChange(state.copy(reverbMix = it)) }, "Rev Mix", formatMacroPercent(state.reverbMix), 0f, colors.signalTeal, 48.dp, ParamIds.REVERB_MIX, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.reverbDecay, { onStateChange(state.copy(reverbDecay = it)) }, "Rev Dec", formatMacroPercent(state.reverbDecay), 0.5f, colors.signalTeal, 48.dp, ParamIds.REVERB_DECAY, learnMode, selectedParamId, onLearnSelect)
            }
            Text("DELAY", style = LabelSmall, color = colors.amber)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SynthParamDial(state.delayMix, { onStateChange(state.copy(delayMix = it)) }, "Dly Mix", formatMacroPercent(state.delayMix), 0f, colors.amber, 48.dp, ParamIds.DELAY_MIX, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.delayTime, { onStateChange(state.copy(delayTime = it)) }, "Time", "${(state.delayTime * 2000f).roundToInt()}ms", 0.3f, colors.amber, 48.dp, ParamIds.DELAY_TIME, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.delayFeedback, { onStateChange(state.copy(delayFeedback = it)) }, "Fdbk", formatMacroPercent(state.delayFeedback), 0.3f, colors.amber, 48.dp, ParamIds.DELAY_FEEDBACK, learnMode, selectedParamId, onLearnSelect)
            }
            Text("DISTORTION & CHORUS", style = LabelSmall, color = colors.textPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SynthParamDial(state.distortionDrive, { onStateChange(state.copy(distortionDrive = it)) }, "Drive", formatMacroPercent(state.distortionDrive), 0f, colors.stateRecord, 48.dp, ParamIds.DIST_DRIVE, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.distortionMix, { onStateChange(state.copy(distortionMix = it)) }, "Dist Mix", formatMacroPercent(state.distortionMix), 0f, colors.stateRecord, 48.dp, ParamIds.DIST_MIX, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.chorusDepth, { onStateChange(state.copy(chorusDepth = it)) }, "Chr Dep", formatMacroPercent(state.chorusDepth), 0f, colors.signalTeal, 48.dp, ParamIds.CHORUS_DEPTH, learnMode, selectedParamId, onLearnSelect)
                SynthParamDial(state.chorusMix, { onStateChange(state.copy(chorusMix = it)) }, "Chr Mix", formatMacroPercent(state.chorusMix), 0f, colors.signalTeal, 48.dp, ParamIds.CHORUS_MIX, learnMode, selectedParamId, onLearnSelect)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SynthParamDial(
                    value = state.chorusRate,
                    onValueChange = { onStateChange(state.copy(chorusRate = it)) },
                    label = "Chr Rate",
                    valueText = String.format(Locale.US, "%.1fHz", 0.01f + 19.99f * state.chorusRate),
                    defaultValue = 0.3f,
                    accentColor = colors.signalTeal,
                    size = 48.dp,
                    paramId = ParamIds.CHORUS_RATE,
                    learnMode = learnMode,
                    selectedParamId = selectedParamId,
                    onLearnSelect = onLearnSelect,
                )
            }
        }
    }
}

@Composable
internal fun SynthModTab(
    routes: List<ModulationRoute>,
    onRouteChange: (Int, ModulationRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    SootSectionCard(
        modifier = modifier.fillMaxWidth().testTag("synth-panel-modulation"),
        title = "MODULATION",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            routes.forEachIndexed { index, route ->
                val srcLabel = MOD_SOURCE_LABELS.getOrElse(route.source) { "LFO1" }
                val dstLabel = MOD_DEST_LABELS.getOrElse(route.destination) { "Pitch" }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(ChipShape)
                            .background(if (route.active) colors.soot2 else colors.soot0)
                            .border(
                                BorderHairline,
                                if (route.active) colors.amber.copy(alpha = 0.6f) else colors.hairlineSubtle,
                                ChipShape,
                            )
                            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MonoMedium,
                        color = if (route.active) colors.amber else colors.textSecondary,
                        modifier = Modifier.width(18.dp),
                    )
                    ModCycleChip(
                        label = srcLabel,
                        active = route.active,
                        accent = colors.signalTeal,
                        onClick = {
                            onRouteChange(index, route.copy(source = (route.source + 1) % MOD_SOURCE_LABELS.size))
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    ModCycleChip(
                        label = dstLabel,
                        active = route.active,
                        accent = colors.amber,
                        onClick = {
                            onRouteChange(index, route.copy(destination = (route.destination + 1) % MOD_DEST_LABELS.size))
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SynthParamDial(
                        value = (route.amount + 1f) * 0.5f,
                        onValueChange = { onRouteChange(index, route.copy(amount = it * 2f - 1f, active = true)) },
                        label = "Amt",
                        valueText = formatSignedPercent(route.amount),
                        defaultValue = 0.5f,
                        accentColor = if (route.active) colors.amber else colors.textSecondary,
                        size = TouchTargetMin,
                        paramId = null,
                        learnMode = false,
                        selectedParamId = null,
                        onLearnSelect = null,
                    )
                    SootToggle(
                        checked = route.active,
                        onCheckedChange = { onRouteChange(index, route.copy(active = it)) },
                        label = if (route.active) "On" else "Off",
                    )
                }
            }
        }
    }
}

@Composable
private fun ModCycleChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Box(
        modifier =
            modifier
                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                .clip(ChipShape)
                .background(colors.soot1)
                .border(BorderHairline, if (active) accent.copy(alpha = 0.7f) else colors.hairline, ChipShape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LabelSmall,
            color = if (active) accent else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SynthParamDial(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    valueText: String,
    defaultValue: Float,
    accentColor: Color,
    size: Dp = KnobDefaultSize,
    paramId: Int?,
    learnMode: Boolean,
    selectedParamId: Int?,
    onLearnSelect: ((Int) -> Unit)?,
) {
    val learnTarget = learnMode && paramId != null && onLearnSelect != null
    val isLearnSelected = learnTarget && selectedParamId == paramId
    val mappedBadge = if (paramId != null) LocalSynthMappedBadges.current[paramId] else null
    val hasMappedBadge = mappedBadge != null
    Box(
        modifier =
            Modifier
                .then(
                    if (learnTarget) {
                        Modifier
                            .clip(ChipShape)
                            .border(
                                if (isLearnSelected) BorderFocus else BorderHairline,
                                when {
                                    isLearnSelected -> SootTheme.colors.midiLearn
                                    hasMappedBadge -> SootTheme.colors.signalTeal
                                    else -> SootTheme.colors.midiLearn
                                },
                                ChipShape,
                            )
                            .clickable(role = Role.Button) { onLearnSelect?.invoke(paramId!!) }
                            .padding(2.dp)
                    } else {
                        Modifier
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        SootDial(
            value = value,
            onValueChange = onValueChange,
            onDragEnd = { com.jujidaw.project.StudioSessionStore.commitGesture("synth:pad:${com.jujidaw.project.PadSelectionStore.selectedPad.value}") .also {
                com.jujidaw.project.StudioSessionStore.commitGesture("synth:track:${com.jujidaw.project.ActiveTrackStore.activeTrack.value}")
            } },
            label = label,
            valueText = if (learnMode && mappedBadge != null) mappedBadge else valueText,
            defaultValue = defaultValue,
            size = size,
            accentColor = if (learnMode && hasMappedBadge && !isLearnSelected) SootTheme.colors.signalTeal else accentColor,
            enabled = !learnTarget,
            isMidiLearning = isLearnSelected,
        )
    }
}

/** Cached-Path live filter magnitude response visualizer in Deep Soot styling. */
@Composable
private fun SootFilterResponseView(
    cutoff: Float,
    resonance: Float,
    mode: Int,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val path = remember { Path() }
    val fillPath = remember { Path() }
    val strokeStyle = remember { Stroke(width = 2.5f, cap = StrokeCap.Round) }

    Box(
        modifier =
            modifier
                .clip(ChipShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairlineSubtle, ChipShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val cutoffHz = 20f * 1000f.pow(sanitizeUnit(cutoff).coerceAtLeast(0.01f))
            val q = 0.707f + sanitizeUnit(resonance) * 14f
            path.reset()
            fillPath.reset()
            fillPath.moveTo(0f, h)

            val steps = 48
            for (i in 0..steps) {
                val frac = i.toFloat() / steps
                val freq = 20f * 1000f.pow(frac)
                val ratio = freq / cutoffHz
                val ratioSq = ratio * ratio
                val denom = sqrt((1f - ratioSq) * (1f - ratioSq) + (ratio / q) * (ratio / q)).coerceAtLeast(0.01f)
                val mag =
                    when (mode) {
                        1 -> (ratioSq / denom).coerceIn(0.01f, 4f)
                        2 -> ((ratio / q) / denom).coerceIn(0.01f, 4f)
                        else -> (1f / denom).coerceIn(0.01f, 4f)
                    }
                val db = 20f * log10(mag)
                val yNorm = ((24f - db) / 48f).coerceIn(0.06f, 0.94f)
                val x = frac * w
                val y = yNorm * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            fillPath.lineTo(w, h)
            fillPath.close()

            drawLine(colors.hairlineSubtle, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)
            drawPath(fillPath, color = colors.signalTeal.copy(alpha = 0.14f))
            drawPath(path, color = colors.signalTeal, style = strokeStyle)
        }
    }
}

/** Cached-Path waveform preview (Oscillator & LFO) with zero infinite animation allocations. */
@Composable
private fun SootOscWaveformView(
    waveform: Int,
    accentColor: Color,
    modifier: Modifier = Modifier,
    amplitudeScale: Float = 0.85f,
) {
    val colors = SootTheme.colors
    val path = remember { Path() }
    val strokeStyle = remember { Stroke(width = 2f, cap = StrokeCap.Round) }

    Box(
        modifier =
            modifier
                .clip(ChipShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, ChipShape)
                .padding(horizontal = Spacing.xs, vertical = 2.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas
            val midY = h * 0.5f
            val amp = h * 0.4f * (if (amplitudeScale.isFinite()) amplitudeScale else 0.85f).coerceIn(0.2f, 1f)
            path.reset()
            val steps = 40
            for (i in 0..steps) {
                val p = (i.toFloat() / steps) * 2f % 1f
                val sample =
                    when (waveform) {
                        1 -> if (p < 0.5f) 1f else -1f
                        2 -> if (p < 0.25f) p * 4f else if (p < 0.75f) 2f - p * 4f else p * 4f - 4f
                        3 -> sin(p * 2f * PI).toFloat()
                        4 -> ((i * 37 % 11) / 5f - 1f)
                        else -> 2f * p - 1f
                    }
                val x = (i.toFloat() / steps) * w
                val y = midY - sample * amp
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawLine(colors.hairlineSubtle, Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)
            drawPath(path, color = accentColor, style = strokeStyle)
        }
    }
}

@Composable
private fun SootEnvelopeCurveView(
    attack: Float,
    decay: Float,
    sustain: Float,
    release: Float,
    filterDecay: Float,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    val ampPath = remember { Path() }
    val filterPath = remember { Path() }
    val ampStroke = remember { Stroke(width = 2.2f, cap = StrokeCap.Round) }
    val filterStroke = remember { Stroke(width = 1.5f, cap = StrokeCap.Round) }

    Box(
        modifier =
            modifier
                .clip(ChipShape)
                .background(colors.soot0)
                .border(BorderHairline, colors.hairlineSubtle, ChipShape)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = 4f
            if (w <= pad * 2f + 1f || h <= pad * 2f + 1f) return@Canvas
            val a = sanitizeUnit(attack).coerceAtLeast(0.01f) * 0.18f
            val d = sanitizeUnit(decay).coerceAtLeast(0.01f) * 0.26f
            val fd = sanitizeUnit(filterDecay).coerceAtLeast(0.01f) * 0.26f
            val r = sanitizeUnit(release).coerceAtLeast(0.01f) * 0.26f
            val hold = 0.25f
            val total = a + maxOf(d, fd) + hold + r

            val aX = pad + (w - pad * 2) * (a / total)
            val dX = pad + (w - pad * 2) * ((a + d) / total)
            val fdX = pad + (w - pad * 2) * ((a + fd) / total)
            val sY = h - pad - sanitizeUnit(sustain) * (h - pad * 2) * 0.78f
            val rStart = pad + (w - pad * 2) * ((a + maxOf(d, fd) + hold) / total)

            ampPath.reset()
            ampPath.moveTo(pad, h - pad)
            ampPath.lineTo(aX, pad)
            ampPath.lineTo(dX, sY)
            ampPath.lineTo(rStart, sY)
            ampPath.lineTo(w - pad, h - pad)

            filterPath.reset()
            filterPath.moveTo(pad, h - pad)
            filterPath.lineTo(aX, pad + 3f)
            filterPath.lineTo(fdX, (sY + h - pad) * 0.5f)
            filterPath.lineTo(rStart, (sY + h - pad) * 0.5f)
            filterPath.lineTo(w - pad, h - pad)

            drawPath(filterPath, color = secondaryColor.copy(alpha = 0.65f), style = filterStroke)
            drawPath(ampPath, color = accentColor, style = ampStroke)
        }
    }
}
