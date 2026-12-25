package com.jujidaw.audio.zp12

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1InputMode
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored zvenson ZP-12 sampling drum machine firmware. */
val ZP12_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "zp12",
        displayName = "ZP-12",
        shortName = "ZP12",
        subtitle = "12-Bit Sampling Drum Machine (32 Pads, 8 Channels)",
        channelCount = 1,
        channelLabels = listOf("KIT"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "BPM", "zp12-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "PAD", "zp12-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "WAVE", "zp12-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("zp12"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "zp12",
                labels = mapOf(Fm1NativeBridge.BTN_SCL to "SEL"),
            ),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "zp12",
        category = Fm1Category.DRUMS,
        defaultInputMode = Fm1InputMode.PADS,
        padGridUsesWhiteKeys = true,
    )
