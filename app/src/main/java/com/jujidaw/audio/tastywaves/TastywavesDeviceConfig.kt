package com.jujidaw.audio.tastywaves

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

val TASTYWAVES_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "tastywaves",
        displayName = "TastyWaves",
        shortName = "TWW",
        subtitle = "12-Voice Wavetable Synth (2 Osc, SVF, Arp/Seq)",
        channelCount = 1,
        channelLabels = listOf("SYN"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "POS", "tastywaves-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "TABLE", "tastywaves-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESET", "tastywaves-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("tastywaves"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "tastywaves",
                labels = mapOf(Fm1NativeBridge.BTN_SCL to "SEL"),
            ),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "tastywaves",
        category = Fm1Category.SYNTH,
    )
