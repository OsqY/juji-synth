package com.jujidaw.audio.hortator

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored DeadActive Hortator M-VAVE FM-1 drum machine firmware. */
val HORTATOR_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "hortator",
        displayName = "Hortator",
        shortName = "HRT",
        subtitle = "8-Track Drum & ACID Groovebox (MD / Modern / Classic / Samples)",
        channelCount = 8,
        channelLabels = listOf("T1", "T2", "T3", "T4", "T5", "T6", "T7", "T8"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "hortator-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "MODEL", "hortator-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESETS", "hortator-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("hortator"),
        buttons = defaultFm1PanelButtons(prefix = "hortator"),
        supportsGene = false,
        supportsTrackSelect = true,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "hortator",
        category = Fm1Category.DRUMS,
    )
