package com.jujidaw.audio.dxsloop

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored sloopDX M-VAVE FM-1 firmware. */
val DXSLOOP_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "dxsloop",
        displayName = "sloopDX",
        shortName = "DXS",
        subtitle = "Triple 6-Op DX7 FM Synth + 16-Sound FM Drum Machine",
        channelCount = 4,
        channelLabels = listOf("DX1", "DX2", "DX3", "DRM"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "dxsloop-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "VOICE", "dxsloop-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESETS", "dxsloop-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("dxsloop"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "dxsloop",
                labels = mapOf(Fm1NativeBridge.BTN_SCL to "SEL"),
            ),
        supportsGene = false,
        supportsTrackSelect = true,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "dxsloop",
        category = Fm1Category.SYNTH,
    )
