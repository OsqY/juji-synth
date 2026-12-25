package com.jujidaw.audio.loom

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored Charles Vestal LOOM-8 FM-1 groovebox firmware. */
val LOOM_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "loom",
        displayName = "LOOM-8",
        shortName = "LOOM",
        subtitle = "8-Track Groovebox, Sampler, Slicer & 14 Engines",
        channelCount = 8,
        channelLabels = listOf("T1", "T2", "T3", "T4", "T5", "T6", "T7", "T8"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "loom-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "TRACK", "loom-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESETS", "loom-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("loom"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "loom",
                labels =
                    mapOf(
                        Fm1NativeBridge.BTN_HOME to "ARR",
                        Fm1NativeBridge.BTN_EDIT to "ENG",
                        Fm1NativeBridge.BTN_FX to "FILT",
                        Fm1NativeBridge.BTN_SCL to "SEL",
                        Fm1NativeBridge.BTN_GLO to "MIX",
                        Fm1NativeBridge.BTN_SEQ to "STEP",
                        Fm1NativeBridge.BTN_ARP to "PLAY",
                    ),
            ),
        supportsGene = false,
        supportsTrackSelect = true,
        supportsProgramChange = false,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "loom",
        category = Fm1Category.GROOVE,
    )
