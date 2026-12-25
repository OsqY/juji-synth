package com.jujidaw.audio.fmini

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored Ruppert FMini-1 Minimoog firmware. */
val FMINI_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "fmini",
        displayName = "FMini-1",
        shortName = "FMini",
        subtitle = "Minimoog 12-Voice Poly/Mono Synth + ARP/SEQ/FX",
        channelCount = 1,
        channelLabels = listOf("CH1"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "fmini-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "VALUE", "fmini-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESETS", "fmini-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("fmini"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "fmini",
                labels =
                    mapOf(
                        Fm1NativeBridge.BTN_HOME to "FILT",
                        Fm1NativeBridge.BTN_SCL to "OSC",
                        Fm1NativeBridge.BTN_ENV to "ENV",
                        Fm1NativeBridge.BTN_LFO to "CTRL",
                        Fm1NativeBridge.BTN_EDIT to "FILT",
                        Fm1NativeBridge.BTN_FX to "FX",
                    ),
            ),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "fmini",
        category = Fm1Category.SYNTH,
    )
