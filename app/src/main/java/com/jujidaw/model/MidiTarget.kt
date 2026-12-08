package com.jujidaw.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Describes the destination of a MIDI CC mapping or note routing.
 *
 * New mappings should use these sealed subtypes. Legacy mappings that only
 * stored a raw [paramId] are interpreted as [SynthParam] during migration.
 */
@Serializable
sealed class MidiTarget {

    /** A synth engine parameter (legacy default). */
    @Serializable
    @SerialName("synthParam")
    data class SynthParam(val paramId: Int) : MidiTarget()

    /** Mixer channel fader level (dB). */
    @Serializable
    @SerialName("chFader")
    data class ChannelFader(val track: Int) : MidiTarget()

    /** Mixer channel pan (-1 … 1). */
    @Serializable
    @SerialName("chPan")
    data class ChannelPan(val track: Int) : MidiTarget()

    /** Mixer channel mute toggle. */
    @Serializable
    @SerialName("chMute")
    data class ChannelMute(val track: Int) : MidiTarget()

    /** Mixer channel solo toggle. */
    @Serializable
    @SerialName("chSolo")
    data class ChannelSolo(val track: Int) : MidiTarget()

    /** Mixer channel record-arm toggle. */
    @Serializable
    @SerialName("chArm")
    data class ChannelArm(val track: Int) : MidiTarget()

    /** Send level to a bus on a given track. */
    @Serializable
    @SerialName("sendLevel")
    data class SendLevel(val track: Int, val bus: Int) : MidiTarget()

    /** Bus (return) fader level. */
    @Serializable
    @SerialName("busFader")
    data class BusFader(val bus: Int) : MidiTarget()

    /** Master channel fader. */
    @Serializable
    @SerialName("masterFader")
    data object MasterFader : MidiTarget()

    /** A parameter of an insert effect. */
    @Serializable
    @SerialName("insertParam")
    data class InsertParam(val track: Int, val slot: Int, val paramId: Int) : MidiTarget()

    /** A live performance FX pad (stutter, gate, …). */
    @Serializable
    @SerialName("performFx")
    data class PerformFx(@SerialName("fxType") val type: String) : MidiTarget()

    /** A Felucca engine parameter on a track. */
    @Serializable
    @SerialName("feluccaParam")
    data class FeluccaParamTarget(val track: Int, val paramId: Int) : MidiTarget()

    /** A MIDI CC targeting a registered external/firmware sound module channel. */
    @Serializable
    @SerialName("moduleCc")
    data class ModuleCcTarget(val moduleId: String, val channel: Int, val ccNumber: Int) : MidiTarget()

    /** A MIDI CC mapped to a relative/delta FM-1 hardware rotary encoder (`0..6`). */
    @Serializable
    @SerialName("fm1Encoder")
    data class Fm1EncoderTarget(val moduleId: String, val role: Int) : MidiTarget()

    /** A MIDI CC mapped to an FM-1 hardware panel button bit (`0..13`). */
    @Serializable
    @SerialName("fm1Button")
    data class Fm1ButtonTarget(val moduleId: String, val bit: Int) : MidiTarget()

    // ── Helpers ────────────────────────────────────────────────────────

    /** Human-readable label for UI display. */
    val displayLabel: String
        get() = when (this) {
            is SynthParam -> "Synth Param $paramId"
            is ChannelFader -> "Track ${track + 1} Fader"
            is ChannelPan -> "Track ${track + 1} Pan"
            is ChannelMute -> "Track ${track + 1} Mute"
            is ChannelSolo -> "Track ${track + 1} Solo"
            is ChannelArm -> "Track ${track + 1} Arm"
            is SendLevel -> "Track ${track + 1} Send ${'A' + bus}"
            is BusFader -> "Bus ${bus + 1} Fader"
            is MasterFader -> "Master Fader"
            is InsertParam -> "Track ${track + 1} FX$slot P$paramId"
            is PerformFx -> "FX: $type"
            is FeluccaParamTarget -> "Track ${track + 1} Felucca P$paramId"
            is ModuleCcTarget -> "${moduleId.uppercase()} Ch${channel + 1} CC$ccNumber"
            is Fm1EncoderTarget -> "${moduleId.uppercase()} ${fm1EncoderRoleLabel(role)}"
            is Fm1ButtonTarget -> "${moduleId.uppercase()} ${fm1ButtonBitLabel(bit)}"
        }
}

private fun fm1EncoderRoleLabel(role: Int): String =
    when (role) {
        0 -> "SELECT"
        1 -> "ALGO"
        2 -> "PRESET"
        3 -> "K1"
        4 -> "K2"
        5 -> "K3"
        6 -> "K4"
        else -> "ENC$role"
    }

private fun fm1ButtonBitLabel(bit: Int): String =
    when (bit) {
        0 -> "FX"
        1 -> "SCL"
        2 -> "ENV"
        3 -> "LFO"
        4 -> "EDIT"
        5 -> "GLO"
        6 -> "HOME"
        7 -> "SAVE"
        8 -> "ARP"
        9 -> "SEQ"
        10 -> "PLAY"
        11 -> "REC"
        12 -> "OCT-"
        13 -> "OCT+"
        else -> "BTN$bit"
    }
