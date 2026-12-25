package com.jujidaw.audio.x0x

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored X0X M-VAVE FM-1 groovebox firmware. */
val X0X_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "x0x",
        displayName = "X0X",
        shortName = "X0X",
        subtitle = "909 + 808 Drums, Dual 303 Bass & Break Slicer",
        channelCount = 5,
        channelLabels = listOf("909", "808", "303A", "303B", "BRK"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "x0x-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "PART", "x0x-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PATTERN", "x0x-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("x0x"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "x0x",
                labels = mapOf(Fm1NativeBridge.BTN_SCL to "SEL"),
            ),
        supportsGene = false,
        supportsTrackSelect = true,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "x0x",
        category = Fm1Category.GROOVE,
    )
