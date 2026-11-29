package com.jujidaw.data

import androidx.room.withTransaction
import com.jujidaw.model.SynthState
import kotlinx.serialization.json.Json

private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

private fun se(
    name: String,
    category: String,
    description: String,
    state: SynthState
): PresetEntity {
    return PresetEntity(
        name = name,
        category = category,
        description = description,
        isFactory = true,
        parametersJson = json.encodeToString(SynthState.serializer(), state)
    )
}

internal val factoryPresets: List<PresetEntity> = run {
    // ── Leads (10) ──────────────────────────────────────────────────────────
    val leads = listOf(
        se("Bright Lead", "Leads", "Piercing bright lead with open filter",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 1, oscMix = 0.7f,
                filterCutoff = 0.95f, filterResonance = 0.15f,
                ampAttack = 0.005f, ampDecay = 0.2f, ampSustain = 0.6f, ampRelease = 0.1f,
                reverbMix = 0.1f
            )),
        se("Saw Lead", "Leads", "Aggressive detuned saw wave lead",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.3f, oscMix = 0.6f,
                filterCutoff = 0.85f, filterResonance = 0.1f,
                ampAttack = 0.01f, ampDecay = 0.25f, ampSustain = 0.7f, ampRelease = 0.15f
            )),
        se("Square Lead", "Leads", "Classic square wave lead with resonance",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 1, oscDetune = 0.15f,
                filterCutoff = 0.7f, filterResonance = 0.3f,
                ampAttack = 0.01f, ampDecay = 0.3f, ampSustain = 0.6f, ampRelease = 0.2f
            )),
        se("Analog Brass", "Leads", "Classic analog-style brass patch",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.1f, oscMix = 0.5f,
                filterCutoff = 0.6f, filterResonance = 0.25f, filterEnvAmount = 0.4f,
                ampAttack = 0.05f, ampDecay = 0.3f, ampSustain = 0.8f, ampRelease = 0.15f
            )),
        se("Resonant Pluck", "Leads", "Filtered pluck with high resonance peak",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscMix = 0.8f,
                filterCutoff = 0.5f, filterResonance = 0.7f, filterEnvAmount = 0.6f,
                ampAttack = 0.001f, ampDecay = 0.15f, ampSustain = 0.3f, ampRelease = 0.05f
            )),
        se("Acid Lead", "Leads", "Classic TB-303 style squelching lead",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 0, oscMix = 0.9f,
                filterCutoff = 0.4f, filterResonance = 0.85f, filterEnvAmount = 0.7f,
                ampAttack = 0.001f, ampDecay = 0.4f, ampSustain = 0.5f, ampRelease = 0.1f,
                distortionDrive = 0.2f, distortionMix = 0.3f
            )),
        se("Filtered Lead", "Leads", "Mellow lead with low-pass filter",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.2f,
                filterCutoff = 0.3f, filterResonance = 0.2f,
                ampAttack = 0.02f, ampDecay = 0.3f, ampSustain = 0.7f, ampRelease = 0.3f
            )),
        se("Sync Lead", "Leads", "Oscillator sync with detuned harmonics",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 1, oscSync = true, oscDetune = 0.4f,
                filterCutoff = 0.8f, filterResonance = 0.2f,
                ampAttack = 0.01f, ampDecay = 0.2f, ampSustain = 0.6f, ampRelease = 0.1f
            )),
        se("Soft Lead", "Leads", "Smooth triangle-based lead",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.5f,
                filterCutoff = 0.7f,
                ampAttack = 0.03f, ampDecay = 0.3f, ampSustain = 0.7f, ampRelease = 0.3f,
                reverbMix = 0.2f
            )),
        se("Wide Lead", "Leads", "Wide detuned saws with stereo effect",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.5f, oscMix = 0.6f,
                filterCutoff = 0.85f, filterResonance = 0.15f,
                ampAttack = 0.01f, ampDecay = 0.2f, ampSustain = 0.65f, ampRelease = 0.15f,
                reverbMix = 0.15f, delayMix = 0.1f
            ))
    )

    // ── Pads (10) ───────────────────────────────────────────────────────────
    val pads = listOf(
        se("Soft Pad", "Pads", "Warm evolving pad with slow attack",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscMix = 0.5f,
                filterCutoff = 0.6f, filterResonance = 0.1f,
                ampAttack = 0.5f, ampDecay = 0.5f, ampSustain = 0.8f, ampRelease = 0.5f,
                reverbMix = 0.3f, reverbDecay = 0.7f
            )),
        se("Warm Pad", "Pads", "Warm triangle-based pad",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 2, oscDetune = 0.1f,
                filterCutoff = 0.55f, filterResonance = 0.1f,
                ampAttack = 0.4f, ampDecay = 0.4f, ampSustain = 0.9f, ampRelease = 0.6f,
                reverbMix = 0.25f
            )),
        se("Motion Pad", "Pads", "Pad with LFO-modulated filter sweep",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscDetune = 0.2f,
                filterCutoff = 0.5f, filterResonance = 0.3f,
                lfo1Rate = 0.2f, lfo1Depth = 0.4f, lfo1Waveform = 0,
                ampAttack = 0.3f, ampDecay = 0.4f, ampSustain = 0.8f, ampRelease = 0.5f,
                reverbMix = 0.3f
            )),
        se("Dreamscape", "Pads", "Ethereal layered ambient pad",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscDetune = 0.4f, oscMix = 0.5f,
                subOscLevel = 0.2f,
                filterCutoff = 0.7f, filterResonance = 0.15f,
                ampAttack = 0.6f, ampDecay = 0.5f, ampSustain = 0.7f, ampRelease = 0.8f,
                reverbMix = 0.5f, reverbDecay = 0.9f, delayMix = 0.2f, delayTime = 0.4f
            )),
        se("Atmospheric", "Pads", "Evolving noise-based texture",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 3, oscMix = 0.3f,
                noiseLevel = 0.4f, subOscLevel = 0.1f,
                filterCutoff = 0.5f, filterResonance = 0.1f, filterEnvAmount = 0.2f,
                lfo1Rate = 0.1f, lfo1Depth = 0.3f, lfo1Waveform = 0,
                lfo2Rate = 0.05f, lfo2Depth = 0.2f, lfo2Waveform = 3,
                ampAttack = 1.0f, ampDecay = 0.5f, ampSustain = 0.8f, ampRelease = 1.0f,
                reverbMix = 0.6f, reverbDecay = 0.9f, delayMix = 0.3f
            )),
        se("Sweep Pad", "Pads", "Pad with envelope-controlled filter sweep",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscDetune = 0.15f,
                filterCutoff = 0.3f, filterResonance = 0.4f, filterEnvAmount = 0.5f,
                ampAttack = 0.5f, ampDecay = 0.4f, ampSustain = 0.8f, ampRelease = 0.5f,
                reverbMix = 0.3f
            )),
        se("Dark Pad", "Pads", "Deep dark pad with low filter cutoff",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 1, oscDetune = 0.1f,
                filterCutoff = 0.25f, filterResonance = 0.2f,
                ampAttack = 0.3f, ampDecay = 0.4f, ampSustain = 0.9f, ampRelease = 0.6f,
                reverbMix = 0.2f, reverbDecay = 0.6f, masterVolume = 0.7f
            )),
        se("Chorus Pad", "Pads", "Heavily detuned chorus-like pad",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.6f, oscMix = 0.5f,
                filterCutoff = 0.65f, filterResonance = 0.1f,
                lfo1Rate = 0.3f, lfo1Depth = 0.15f, lfo1Waveform = 0,
                ampAttack = 0.3f, ampDecay = 0.4f, ampSustain = 0.8f, ampRelease = 0.4f,
                reverbMix = 0.2f, delayMix = 0.15f, delayTime = 0.25f, delayFeedback = 0.2f
            )),
        se("Shimmer Pad", "Pads", "Bright shimmering pad with reverb",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 3, oscDetune = 0.2f,
                filterCutoff = 0.85f, filterResonance = 0.1f,
                ampAttack = 0.4f, ampDecay = 0.4f, ampSustain = 0.7f, ampRelease = 0.6f,
                reverbMix = 0.5f, reverbDecay = 0.8f
            )),
        se("Slow Pad", "Pads", "Very slow evolving pad with long release",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.5f,
                filterCutoff = 0.6f, filterResonance = 0.15f,
                ampAttack = 2.0f, ampDecay = 0.5f, ampSustain = 0.9f, ampRelease = 1.5f,
                reverbMix = 0.4f, reverbDecay = 0.8f
            ))
    )

    // ── Bass (5) ────────────────────────────────────────────────────────────
    val bass = listOf(
        se("Deep Sub", "Bass", "Heavy sub-bass with sub oscillator",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 3, oscMix = 0.8f,
                subOscLevel = 0.6f,
                filterCutoff = 0.3f, filterResonance = 0.05f,
                ampAttack = 0.005f, ampDecay = 0.2f, ampSustain = 0.9f, ampRelease = 0.05f
            )),
        se("Pulse Bass", "Bass", "Pulse wave bass with slight detune",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 1, oscDetune = 0.1f, oscMix = 0.7f,
                filterCutoff = 0.35f, filterResonance = 0.15f,
                ampAttack = 0.005f, ampDecay = 0.15f, ampSustain = 0.85f, ampRelease = 0.05f
            )),
        se("Resonant Bass", "Bass", "Resonant filtered bass tone",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 3, oscMix = 0.8f,
                subOscLevel = 0.3f,
                filterCutoff = 0.3f, filterResonance = 0.6f, filterEnvAmount = 0.3f,
                ampAttack = 0.005f, ampDecay = 0.2f, ampSustain = 0.7f, ampRelease = 0.05f
            )),
        se("Acid Bass", "Bass", "TB-303 style squelching bass",
            SynthState(
                osc1Waveform = 1, osc2Level = 0.0f, oscMix = 1.0f,
                filterCutoff = 0.25f, filterResonance = 0.8f, filterEnvAmount = 0.5f,
                ampAttack = 0.001f, ampDecay = 0.3f, ampSustain = 0.5f, ampRelease = 0.02f,
                distortionDrive = 0.15f, distortionMix = 0.2f
            )),
        se("Saw Bass", "Bass", "Aggressive saw wave bass",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 0, oscDetune = 0.05f,
                osc1Level = 0.8f, osc2Level = 0.3f, oscMix = 0.8f,
                filterCutoff = 0.4f, filterResonance = 0.2f,
                ampAttack = 0.005f, ampDecay = 0.15f, ampSustain = 0.8f, ampRelease = 0.05f
            ))
    )

    // ── FX (5) ──────────────────────────────────────────────────────────────
    val fx = listOf(
        se("Space Echo", "FX", "Effects patch with heavy delay and reverb",
            SynthState(
                osc1Waveform = 0, oscMix = 0.5f,
                filterCutoff = 0.7f, filterResonance = 0.1f,
                ampAttack = 0.01f, ampDecay = 0.3f, ampSustain = 0.5f, ampRelease = 0.5f,
                reverbMix = 0.5f, reverbDecay = 0.9f,
                delayMix = 0.5f, delayTime = 0.5f, delayFeedback = 0.6f,
                masterVolume = 0.7f
            )),
        se("Filter Sweep", "FX", "Extreme filter modulation effect",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 1, oscDetune = 0.3f,
                filterCutoff = 0.5f, filterResonance = 0.7f, filterEnvAmount = 0.8f,
                lfo1Rate = 0.15f, lfo1Depth = 0.5f, lfo1Waveform = 3,
                ampAttack = 0.01f, ampDecay = 0.3f, ampSustain = 0.6f, ampRelease = 0.3f,
                reverbMix = 0.2f
            )),
        se("Arp Bubble", "FX", "Plucky arpeggiated synth with delay",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 2, oscMix = 0.7f,
                filterCutoff = 0.6f, filterResonance = 0.3f,
                ampAttack = 0.001f, ampDecay = 0.1f, ampSustain = 0.1f, ampRelease = 0.05f,
                delayMix = 0.3f, delayTime = 0.16f, delayFeedback = 0.4f,
                reverbMix = 0.15f
            )),
        se("Noise Wash", "FX", "Washy noise-based texture",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 3, oscMix = 0.2f,
                noiseLevel = 0.7f,
                filterCutoff = 0.4f, filterResonance = 0.1f,
                lfo1Rate = 0.2f, lfo1Depth = 0.3f, lfo1Waveform = 0,
                ampAttack = 0.5f, ampDecay = 0.5f, ampSustain = 0.7f, ampRelease = 1.0f,
                reverbMix = 0.6f, reverbDecay = 0.9f, delayMix = 0.2f,
                distortionDrive = 0.1f, distortionMix = 0.2f
            )),
        se("Stab", "FX", "Short stabby chord with fast decay",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 1, oscDetune = 0.2f, oscMix = 0.7f,
                filterCutoff = 0.5f, filterResonance = 0.4f,
                ampAttack = 0.001f, ampDecay = 0.05f, ampSustain = 0.0f, ampRelease = 0.02f,
                reverbMix = 0.1f, masterVolume = 0.9f
            ))
    )

    // ── Drums (12) ─────────────────────────────────────────────────────────
    val drums = listOf(
        se("808 Kick", "Drums", "Deep sine kick with a long body",
            SynthState(
                osc1Waveform = 3, osc2Level = 0.0f, subOscLevel = 0.2f,
                filterCutoff = 0.22f, filterResonance = 0.1f, filterEnvAmount = 0.45f,
                filterAttack = 0.001f, filterDecay = 0.12f, filterSustain = 0.0f,
                ampAttack = 0.001f, ampDecay = 0.42f, ampSustain = 0.0f, ampRelease = 0.03f,
                masterVolume = 0.9f
            )),
        se("Punch Kick", "Drums", "Short punchy electronic kick",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 2, osc2Level = 0.35f, oscMix = 0.25f,
                noiseLevel = 0.04f, filterCutoff = 0.3f, filterEnvAmount = 0.65f,
                filterAttack = 0.001f, filterDecay = 0.08f, filterSustain = 0.0f,
                ampAttack = 0.001f, ampDecay = 0.22f, ampSustain = 0.0f, ampRelease = 0.02f,
                distortionDrive = 0.12f, distortionMix = 0.18f, masterVolume = 0.85f
            )),
        se("Soft Kick", "Drums", "Rounded low kick for softer grooves",
            SynthState(
                osc1Waveform = 3, osc2Level = 0.0f,
                filterCutoff = 0.18f, filterResonance = 0.05f,
                ampAttack = 0.003f, ampDecay = 0.3f, ampSustain = 0.0f, ampRelease = 0.04f,
                masterVolume = 0.82f
            )),
        se("Tight Snare", "Drums", "Tonal snare with a crisp noise snap",
            SynthState(
                osc1Waveform = 2, osc1Level = 0.35f, osc2Level = 0.0f, noiseLevel = 0.75f,
                filterMode = 2, filterCutoff = 0.58f, filterResonance = 0.28f,
                ampAttack = 0.001f, ampDecay = 0.16f, ampSustain = 0.0f, ampRelease = 0.035f,
                reverbMix = 0.08f, masterVolume = 0.78f
            )),
        se("Noise Snare", "Drums", "Wide electronic snare driven by filtered noise",
            SynthState(
                osc1Level = 0.12f, osc2Level = 0.0f, noiseLevel = 0.92f,
                filterMode = 2, filterCutoff = 0.5f, filterResonance = 0.18f,
                ampAttack = 0.001f, ampDecay = 0.24f, ampSustain = 0.0f, ampRelease = 0.06f,
                reverbMix = 0.12f, masterVolume = 0.72f
            )),
        se("Hand Clap", "Drums", "Bright filtered-noise clap",
            SynthState(
                osc1Level = 0.0f, osc2Level = 0.0f, noiseLevel = 1.0f,
                filterMode = 2, filterCutoff = 0.68f, filterResonance = 0.3f,
                ampAttack = 0.001f, ampDecay = 0.13f, ampSustain = 0.0f, ampRelease = 0.05f,
                reverbMix = 0.15f, masterVolume = 0.68f
            )),
        se("Closed Hi-Hat", "Drums", "Very short high-passed noise hat",
            SynthState(
                osc1Level = 0.0f, osc2Level = 0.0f, noiseLevel = 1.0f,
                filterMode = 1, filterCutoff = 0.76f, filterResonance = 0.12f,
                ampAttack = 0.001f, ampDecay = 0.035f, ampSustain = 0.0f, ampRelease = 0.012f,
                masterVolume = 0.58f
            )),
        se("Open Hi-Hat", "Drums", "Open high-passed noise hat with a longer tail",
            SynthState(
                osc1Level = 0.0f, osc2Level = 0.0f, noiseLevel = 1.0f,
                filterMode = 1, filterCutoff = 0.7f, filterResonance = 0.1f,
                ampAttack = 0.001f, ampDecay = 0.28f, ampSustain = 0.0f, ampRelease = 0.16f,
                masterVolume = 0.56f
            )),
        se("Shaker", "Drums", "Dry short shaker for groove detail",
            SynthState(
                osc1Level = 0.0f, osc2Level = 0.0f, noiseLevel = 0.88f,
                filterMode = 1, filterCutoff = 0.82f, filterResonance = 0.06f,
                ampAttack = 0.001f, ampDecay = 0.065f, ampSustain = 0.0f, ampRelease = 0.025f,
                masterVolume = 0.48f
            )),
        se("Rimshot", "Drums", "Sharp resonant rim click",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 2, osc1Level = 0.55f, osc2Level = 0.25f,
                noiseLevel = 0.12f, filterMode = 2, filterCutoff = 0.72f, filterResonance = 0.62f,
                ampAttack = 0.001f, ampDecay = 0.04f, ampSustain = 0.0f, ampRelease = 0.015f,
                masterVolume = 0.62f
            )),
        se("Low Tom", "Drums", "Rounded low electronic tom",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 2, osc2Level = 0.3f, oscMix = 0.25f,
                filterCutoff = 0.38f, filterResonance = 0.2f, filterEnvAmount = 0.35f,
                filterAttack = 0.001f, filterDecay = 0.15f, filterSustain = 0.0f,
                ampAttack = 0.001f, ampDecay = 0.26f, ampSustain = 0.0f, ampRelease = 0.04f,
                masterVolume = 0.75f
            )),
        se("Crash Cymbal", "Drums", "Long bright noise crash for transitions",
            SynthState(
                osc1Level = 0.0f, osc2Level = 0.0f, noiseLevel = 1.0f,
                filterMode = 1, filterCutoff = 0.55f, filterResonance = 0.12f,
                ampAttack = 0.001f, ampDecay = 0.72f, ampSustain = 0.0f, ampRelease = 0.42f,
                reverbMix = 0.18f, masterVolume = 0.5f
            ))
    )

    // ── Keys (6) ───────────────────────────────────────────────────────────
    val keys = listOf(
        se("Electric Piano", "Keys", "Soft tine-like keys with chorus",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.42f,
                filterCutoff = 0.62f, filterResonance = 0.12f,
                ampAttack = 0.004f, ampDecay = 0.48f, ampSustain = 0.28f, ampRelease = 0.3f,
                chorusRate = 0.22f, chorusDepth = 0.32f, chorusMix = 0.28f,
                reverbMix = 0.12f
            )),
        se("House Organ", "Keys", "Full sustained organ for chords and riffs",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 3, osc1Level = 0.55f, osc2Level = 0.7f,
                oscMix = 0.55f, subOscLevel = 0.18f, filterCutoff = 0.72f,
                ampAttack = 0.01f, ampDecay = 0.08f, ampSustain = 0.95f, ampRelease = 0.12f,
                chorusRate = 0.18f, chorusDepth = 0.22f, chorusMix = 0.2f
            )),
        se("Glass Bell", "Keys", "Bright glassy bell with a spacious tail",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 2, oscMix = 0.62f, oscDetune = 0.08f,
                filterCutoff = 0.88f, filterResonance = 0.25f,
                ampAttack = 0.001f, ampDecay = 0.78f, ampSustain = 0.0f, ampRelease = 0.38f,
                reverbMix = 0.32f, delayMix = 0.12f, delayTime = 0.3f
            )),
        se("Mellow Keys", "Keys", "Warm rounded keys for chord beds",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.45f,
                filterCutoff = 0.48f, filterResonance = 0.1f,
                ampAttack = 0.025f, ampDecay = 0.32f, ampSustain = 0.62f, ampRelease = 0.32f,
                reverbMix = 0.16f
            )),
        se("Digital Keys", "Keys", "Bright digital keys with light chorus",
            SynthState(
                osc1Waveform = 1, osc2Waveform = 3, oscMix = 0.65f, oscDetune = 0.06f,
                filterCutoff = 0.78f, filterResonance = 0.16f,
                ampAttack = 0.005f, ampDecay = 0.38f, ampSustain = 0.52f, ampRelease = 0.2f,
                chorusRate = 0.35f, chorusDepth = 0.18f, chorusMix = 0.2f
            )),
        se("Lo-Fi Keys", "Keys", "Muted dusty keys with subtle noise",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscMix = 0.38f, noiseLevel = 0.06f,
                filterCutoff = 0.36f, filterResonance = 0.14f,
                ampAttack = 0.012f, ampDecay = 0.42f, ampSustain = 0.45f, ampRelease = 0.28f,
                chorusRate = 0.12f, chorusDepth = 0.16f, chorusMix = 0.16f,
                masterVolume = 0.7f
            ))
    )

    // ── Plucks (6) ─────────────────────────────────────────────────────────
    val plucks = listOf(
        se("Clean Pluck", "Plucks", "Clean short pluck for melodies",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 3, oscMix = 0.35f,
                filterCutoff = 0.58f, filterResonance = 0.28f, filterEnvAmount = 0.45f,
                ampAttack = 0.001f, ampDecay = 0.2f, ampSustain = 0.08f, ampRelease = 0.08f,
                delayMix = 0.1f, delayTime = 0.22f
            )),
        se("Dance Pluck", "Plucks", "Bright resonant pluck for dance hooks",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 1, oscDetune = 0.12f, oscMix = 0.62f,
                filterCutoff = 0.45f, filterResonance = 0.42f, filterEnvAmount = 0.68f,
                filterAttack = 0.001f, filterDecay = 0.18f, filterSustain = 0.0f,
                ampAttack = 0.001f, ampDecay = 0.24f, ampSustain = 0.05f, ampRelease = 0.07f,
                delayMix = 0.18f, delayTime = 0.18f, delayFeedback = 0.24f
            )),
        se("Kalimba", "Plucks", "Soft hollow thumb-piano pluck",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.58f,
                filterMode = 2, filterCutoff = 0.62f, filterResonance = 0.38f,
                ampAttack = 0.001f, ampDecay = 0.34f, ampSustain = 0.0f, ampRelease = 0.11f,
                reverbMix = 0.16f
            )),
        se("Marimba", "Plucks", "Rounded wooden mallet tone",
            SynthState(
                osc1Waveform = 3, osc2Waveform = 1, osc1Level = 0.75f, osc2Level = 0.16f,
                oscMix = 0.2f, filterCutoff = 0.5f, filterResonance = 0.2f,
                ampAttack = 0.001f, ampDecay = 0.3f, ampSustain = 0.0f, ampRelease = 0.08f,
                masterVolume = 0.76f
            )),
        se("Muted Guitar", "Plucks", "Muted synthetic guitar-like pluck",
            SynthState(
                osc1Waveform = 0, osc2Waveform = 2, oscMix = 0.44f,
                filterCutoff = 0.4f, filterResonance = 0.18f, filterEnvAmount = 0.35f,
                ampAttack = 0.001f, ampDecay = 0.16f, ampSustain = 0.04f, ampRelease = 0.055f,
                distortionDrive = 0.06f, distortionMix = 0.1f
            )),
        se("Synth Harp", "Plucks", "Airy harp-like pluck with delay",
            SynthState(
                osc1Waveform = 2, osc2Waveform = 3, oscMix = 0.52f,
                filterCutoff = 0.74f, filterResonance = 0.12f,
                ampAttack = 0.001f, ampDecay = 0.5f, ampSustain = 0.0f, ampRelease = 0.2f,
                reverbMix = 0.22f, delayMix = 0.15f, delayTime = 0.28f, delayFeedback = 0.2f
            ))
    )

    leads + pads + bass + drums + keys + plucks + fx
}

internal fun missingFactoryPresets(existingNames: Set<String>): List<PresetEntity> =
    factoryPresets.filterNot { it.name in existingNames }

suspend fun seedFactoryPresets(database: PresetDatabase) {
    val dao = database.presetDao()
    database.withTransaction {
        val missing = missingFactoryPresets(dao.getPresetNames().toSet())
        if (missing.isNotEmpty()) {
            dao.insertPresets(missing)
        }
    }
}
