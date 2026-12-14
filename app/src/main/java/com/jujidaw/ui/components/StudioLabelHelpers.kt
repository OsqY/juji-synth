package com.jujidaw.ui.components

import androidx.compose.ui.graphics.Color
import com.jujidaw.project.TrackSoundSource
import java.util.Locale

enum class PadGroupRole {
    DRUMS,
    PERC,
    BASS,
    MELODIC,
}

private val DEFAULT_PAD_NAME_REGEX = Regex("^Pad\\s+\\d+$", RegexOption.IGNORE_CASE)
private val AUDIO_EXT_REGEX = Regex("\\.(wav|mp3|flac|ogg|m4a|aif|aiff|opus)$", RegexOption.IGNORE_CASE)
private val WHITESPACE_REGEX = Regex("\\s+")

private val DRUMS_KEYWORDS = listOf("kick", "bd", "snare", "sd", "hat", "hh", "clap", "cp", "rim")
private val PERC_KEYWORDS = listOf("tom", "perc", "shaker", "conga", "cowbell", "cym", "crash", "ride", "clave", "tamb")
private val BASS_KEYWORDS = listOf("bass", "808", "sub")
private val MELODIC_KEYWORDS = listOf("chord", "lead", "pad", "keys", "arp", "pluck", "piano", "organ", "synth", "string", "bell")

fun formatTrackInstrumentTag(
    source: TrackSoundSource,
    moduleShortName: String?,
    hasPadClips: Boolean,
    includeChannel: Boolean = false,
): String =
    when (source) {
        is TrackSoundSource.FirmwareModule -> {
            val base = moduleShortName?.takeIf { it.isNotBlank() } ?: source.moduleId
            if (includeChannel) "$base CH${source.channel + 1}" else base
        }
        is TrackSoundSource.Felucca -> "Felucca"
        is TrackSoundSource.Subtractive -> if (hasPadClips) "Pads" else "Synth"
    }

fun formatSampleBaseName(
    rawName: String,
    samplePath: String = "",
): String {
    val trimmedRaw = rawName.trim()
    val candidate =
        if (trimmedRaw.isNotEmpty() && !DEFAULT_PAD_NAME_REGEX.matches(trimmedRaw)) {
            trimmedRaw
        } else {
            samplePath.trim().substringAfterLast('/').substringAfterLast('\\')
        }
    if (candidate.isBlank() || DEFAULT_PAD_NAME_REGEX.matches(candidate)) {
        return ""
    }
    return candidate
        .replace(AUDIO_EXT_REGEX, "")
        .replace('_', ' ')
        .replace(WHITESPACE_REGEX, " ")
        .trim()
}

fun resolvePadDisplayLabel(
    globalIndex: Int,
    padName: String,
    samplePath: String,
    isSampleLoaded: Boolean,
    isSynthMode: Boolean,
    synthPresetName: String,
    feluccaLabel: String? = null,
    fm1DrumLabel: String? = null,
): String {
    @Suppress("UNUSED_PARAMETER")
    val ignoredIndex = globalIndex
    if (isSynthMode && !feluccaLabel.isNullOrBlank()) {
        return feluccaLabel.trim()
    }
    if (isSynthMode && synthPresetName.isNotBlank()) {
        return synthPresetName.trim()
    }
    if (isSampleLoaded) {
        return formatSampleBaseName(padName, samplePath)
    }
    if (!fm1DrumLabel.isNullOrBlank()) {
        return fm1DrumLabel.trim()
    }
    return ""
}

fun resolvePadGroupRole(
    localPadIndex: Int,
    displayLabel: String,
    isSynthMode: Boolean,
    isFelucca: Boolean,
): PadGroupRole {
    val lower = displayLabel.lowercase(Locale.US)
    if (lower.isNotBlank()) {
        if (DRUMS_KEYWORDS.any { lower.contains(it) }) return PadGroupRole.DRUMS
        if (PERC_KEYWORDS.any { lower.contains(it) }) return PadGroupRole.PERC
        if (BASS_KEYWORDS.any { lower.contains(it) }) return PadGroupRole.BASS
        if (MELODIC_KEYWORDS.any { lower.contains(it) }) return PadGroupRole.MELODIC
    }
    if (isSynthMode || isFelucca) return PadGroupRole.MELODIC
    return when ((localPadIndex.coerceIn(0, 15)) / 4) {
        0 -> PadGroupRole.DRUMS
        1 -> PadGroupRole.PERC
        2 -> PadGroupRole.BASS
        else -> PadGroupRole.MELODIC
    }
}

fun padGroupColor(role: PadGroupRole): Color =
    when (role) {
        PadGroupRole.DRUMS -> Color(0xFFD98A2B)
        PadGroupRole.PERC -> Color(0xFFC96A5B)
        PadGroupRole.BASS -> Color(0xFF3FA69B)
        PadGroupRole.MELODIC -> Color(0xFF8C73D9)
    }
