package com.jujidaw.ui.synth

import com.jujidaw.model.SynthState
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MIN_CUTOFF_HZ = 20f
private const val MAX_CUTOFF_HZ = 20_000f

internal fun sanitizeUnit(value: Float): Float = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)

/** Logarithmic filter cutoff display frequency (`20 Hz`..`20.0 kHz`) from normalized `0f..1f`. */
fun cutoffNormalizedToHz(normalized: Float): Float {
    val t = sanitizeUnit(normalized)
    return MIN_CUTOFF_HZ * (MAX_CUTOFF_HZ / MIN_CUTOFF_HZ).pow(t)
}

fun formatFilterCutoff(normalized: Float): String {
    val hz = cutoffNormalizedToHz(normalized)
    return if (hz >= 1000f) {
        String.format(Locale.US, "%.1f kHz", hz / 1000f)
    } else {
        "${hz.roundToInt()} Hz"
    }
}

/** Formats normalized envelope times (`0f..1f`, representing `0..10.0 s` in `SynthEngine`) safely. */
fun formatEnvelopeSecondsAsMs(normalized: Float): String {
    val ms = (sanitizeUnit(normalized) * 10_000f).roundToInt()
    return if (ms >= 1000) {
        String.format(Locale.US, "%.1f s", ms / 1000f)
    } else {
        "$ms ms"
    }
}

fun formatMacroPercent(normalized: Float): String = "${(sanitizeUnit(normalized) * 100f).roundToInt()}%"

fun formatSignedPercent(signedNormalized: Float): String {
    val safe = if (signedNormalized.isFinite()) signedNormalized.coerceIn(-1f, 1f) else 0f
    return "${(safe * 100f).roundToInt()}%"
}

/** Coupled Decay/Release macro read (`0f..1f`). */
fun decayReleaseMacroValue(state: SynthState): Float =
    sanitizeUnit((state.ampDecay + state.ampRelease) * 0.5f)

fun withDecayReleaseMacro(
    state: SynthState,
    macro: Float,
): SynthState {
    val t = sanitizeUnit(macro)
    return state.copy(
        ampDecay = t,
        ampRelease = t,
        filterDecay = t,
    )
}

/** Drive/FX macro read reflecting distortion drive (`0f..1f`). */
fun driveFxMacroValue(state: SynthState): Float = sanitizeUnit(state.distortionDrive)

fun withDriveFxMacro(
    state: SynthState,
    macro: Float,
): SynthState {
    val t = sanitizeUnit(macro)
    val existingReverb = sanitizeUnit(state.reverbMix)
    return state.copy(
        distortionDrive = t,
        distortionMix = (t * 0.65f).coerceIn(0f, 1f),
        reverbMix = maxOf(existingReverb, (t * 0.35f).coerceIn(0f, 1f)),
        effectsBypass = if (t > 0f) false else state.effectsBypass,
    )
}

/** Detune/Mix macro balancing oscillator mix (`0f..1f`) while preserving detune direction or widening spread. */
fun detuneMixMacroValue(state: SynthState): Float = sanitizeUnit(state.oscMix)

fun withDetuneMixMacro(
    state: SynthState,
    macro: Float,
): SynthState {
    val t = sanitizeUnit(macro)
    return state.copy(oscMix = t)
}
