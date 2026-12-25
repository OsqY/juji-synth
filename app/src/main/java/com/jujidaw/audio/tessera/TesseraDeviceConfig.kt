package com.jujidaw.audio.tessera

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

val TESSERA_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "tessera",
        displayName = "Tessera",
        shortName = "TESS",
        subtitle = "4-Track Generative Groovebox (FM6, Phys, Plaits/Drum)",
        channelCount = 4,
        channelLabels = listOf("T1", "T2", "T3", "T4"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "tessera-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "ENGINE", "tessera-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESET", "tessera-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("tessera"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "tessera",
                labels = mapOf(Fm1NativeBridge.BTN_SCL to "SEL"),
            ),
        supportsGene = true,
        supportsTrackSelect = true,
        supportsProgramChange = false,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "tessera",
        category = Fm1Category.GROOVE,
    )
