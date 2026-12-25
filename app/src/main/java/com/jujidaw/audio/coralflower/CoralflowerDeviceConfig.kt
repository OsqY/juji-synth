package com.jujidaw.audio.coralflower

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored FicusFicusov CoralFlower chord-instrument firmware. */
val CORALFLOWER_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "coralflower",
        displayName = "CoralFlower",
        shortName = "Coral",
        subtitle = "ChoralRoot Chord & Botanical FM-1 Instrument",
        channelCount = 4,
        channelLabels = listOf("CH1", "CH2", "CH3", "CH4"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "coralflower-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "CHORD", "coralflower-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESETS", "coralflower-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("coralflower"),
        buttons = defaultFm1PanelButtons(prefix = "coralflower"),
        supportsGene = false,
        supportsTrackSelect = true,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "coralflower",
        category = Fm1Category.SYNTH,
    )
