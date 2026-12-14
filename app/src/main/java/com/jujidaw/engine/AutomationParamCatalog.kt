package com.jujidaw.engine

/**
 * Canonical mapping between dotted automation `paramId` strings, C++
 * `AutomationParamIds.h` indices, and human-readable UI labels.
 */
object AutomationParamCatalog {
    const val AUTOMATION_SYNTH_PARAM_MAX = 38
    const val AUTOMATION_FADER = 39
    const val AUTOMATION_PAN = 40
    const val AUTOMATION_MUTE = 41
    const val AUTOMATION_SOLO = 42
    const val AUTOMATION_ARM = 43
    const val AUTOMATION_SENDA = 44
    const val AUTOMATION_SENDB = 45
    const val AUTOMATION_FELUCCA_PARAM_BASE = 100
    const val AUTOMATION_FELUCCA_PARAM_MAX = 131
    const val AUTOMATION_MODULE_CC_BASE = 200
    const val AUTOMATION_MODULE_CC_MAX = 327
    const val AUTOMATION_FM1_ENCODER_BASE = 400
    const val AUTOMATION_FM1_ENCODER_MAX = 406

    private val trackPattern = Regex("^track\\.(\\d+)\\.(.+)$")
    private val feluccaPattern = Regex("^felucca\\.p\\.(\\d+)$")
    private val fm1CcPattern = Regex("^fm1\\.cc\\.(\\d+)$")
    private val fm1EncPattern = Regex("^fm1\\.enc\\.(\\d+)$")
    private val synthIdxPattern = Regex("^synth\\.p\\.(\\d+)$")

    fun mixerParamId(track: Int, name: String): String = "track.${track.coerceIn(0, 15)}.mixer.$name"

    fun synthParamId(track: Int, paramIndex: Int): String {
        val t = track.coerceIn(0, 15)
        val suffix =
            when (paramIndex) {
                com.jujidaw.model.ParamIds.FILTER_CUTOFF -> "filter.cutoff"
                com.jujidaw.model.ParamIds.MASTER_VOLUME -> "amp.level"
                com.jujidaw.model.ParamIds.LFO1_RATE -> "lfo1.rate"
                else -> "p.$paramIndex"
            }
        return "track.$t.synth.$suffix"
    }

    fun feluccaParamId(track: Int, paramId: Int): String =
        "track.${track.coerceIn(0, 15)}.felucca.p.${paramId.coerceIn(0, 31)}"

    fun fm1CcParamId(track: Int, cc: Int): String =
        "track.${track.coerceIn(0, 15)}.fm1.cc.${cc.coerceIn(0, 127)}"

    fun fm1EncoderParamId(track: Int, role: Int): String =
        "track.${track.coerceIn(0, 15)}.fm1.enc.${role.coerceIn(0, 6)}"

    fun resolveNativeTarget(paramId: String): Pair<Int, Int>? {
        val match = trackPattern.matchEntire(paramId) ?: return null
        val track = match.groupValues[1].toIntOrNull()?.takeIf { it in 0..15 } ?: return null
        val rest = match.groupValues[2]

        when (rest) {
            "mixer.fader" -> return track to AUTOMATION_FADER
            "mixer.pan" -> return track to AUTOMATION_PAN
            "mixer.mute" -> return track to AUTOMATION_MUTE
            "mixer.solo" -> return track to AUTOMATION_SOLO
            "mixer.arm" -> return track to AUTOMATION_ARM
            "mixer.sendA" -> return track to AUTOMATION_SENDA
            "mixer.sendB" -> return track to AUTOMATION_SENDB
            "synth.filter.cutoff" -> return track to com.jujidaw.model.ParamIds.FILTER_CUTOFF
            "synth.amp.level", "synth.master.volume" -> return track to com.jujidaw.model.ParamIds.MASTER_VOLUME
            "synth.lfo1.rate" -> return track to com.jujidaw.model.ParamIds.LFO1_RATE
        }

        synthIdxPattern.matchEntire(rest)?.let { m ->
            val idx = m.groupValues[1].toIntOrNull()?.takeIf { it in 0..AUTOMATION_SYNTH_PARAM_MAX } ?: return null
            return track to idx
        }
        feluccaPattern.matchEntire(rest)?.let { m ->
            val p = m.groupValues[1].toIntOrNull()?.takeIf { it in 0..31 } ?: return null
            return track to (AUTOMATION_FELUCCA_PARAM_BASE + p)
        }
        fm1CcPattern.matchEntire(rest)?.let { m ->
            val cc = m.groupValues[1].toIntOrNull()?.takeIf { it in 0..127 } ?: return null
            return track to (AUTOMATION_MODULE_CC_BASE + cc)
        }
        fm1EncPattern.matchEntire(rest)?.let { m ->
            val role = m.groupValues[1].toIntOrNull()?.takeIf { it in 0..6 } ?: return null
            return track to (AUTOMATION_FM1_ENCODER_BASE + role)
        }
        return null
    }

    fun displayLabel(paramId: String): String {
        val match = trackPattern.matchEntire(paramId) ?: return paramId
        val trackNum = (match.groupValues[1].toIntOrNull() ?: 0) + 1
        val rest = match.groupValues[2]
        val shortName =
            when {
                rest == "mixer.fader" -> "Fader"
                rest == "mixer.pan" -> "Pan"
                rest == "mixer.sendA" -> "Send A"
                rest == "mixer.sendB" -> "Send B"
                rest == "mixer.mute" -> "Mute"
                rest == "mixer.solo" -> "Solo"
                rest == "mixer.arm" -> "Arm"
                rest == "synth.filter.cutoff" -> "Filter Cutoff"
                rest == "synth.amp.level" || rest == "synth.master.volume" -> "Amp Level"
                rest == "synth.lfo1.rate" -> "LFO Rate"
                rest.startsWith("synth.p.") -> "Synth P${rest.removePrefix("synth.p.")}"
                rest.startsWith("felucca.p.") -> "Felucca P${rest.removePrefix("felucca.p.")}"
                rest.startsWith("fm1.cc.") -> "FM1 CC${rest.removePrefix("fm1.cc.")}"
                rest.startsWith("fm1.enc.") -> "FM1 Enc ${rest.removePrefix("fm1.enc.")}"
                else -> rest
            }
        return "T$trackNum $shortName"
    }
}
