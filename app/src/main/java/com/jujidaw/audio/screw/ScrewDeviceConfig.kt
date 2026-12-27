package com.jujidaw.audio.screw

import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the MIT-licensed SCREW-1 Chopped & Screwed sampler firmware. */
val SCREW_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "screw",
        displayName = "SCREW-1",
        shortName = "SCREW",
        subtitle = "Chopped & Screwed Sampler + 808 Groovebox",
        channelCount = 1,
        channelLabels = listOf("TAPE"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SCREW", "screw-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "BANK", "screw-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PATTERN", "screw-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("screw", listOf("TAPE", "CHOP", "DRUMS", "SYRUP")),
        buttons =
            defaultFm1PanelButtons(
                prefix = "screw",
                labels =
                    mapOf(
                        Fm1NativeBridge.BTN_SCL to "MODE",
                        Fm1NativeBridge.BTN_ARP to "AUTO",
                        Fm1NativeBridge.BTN_LFO to "WOW",
                    ),
            ),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        customActionLabel = "Songs & Presets",
        testTagPrefix = "screw",
    )
