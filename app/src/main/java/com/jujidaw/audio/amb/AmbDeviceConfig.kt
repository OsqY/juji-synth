package com.jujidaw.audio.amb

import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PanelButtons
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

/** Hardware control descriptor for the vendored Charles Vestal AMB-1 generative ambient firmware. */
val AMB_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "amb",
        displayName = "AMB-1",
        shortName = "AMB-1",
        subtitle = "Generative Ambient Machine (Music for Airports)",
        channelCount = 1,
        channelLabels = listOf("CH1"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "TEMPO", "amb-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "MODE", "amb-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PIECE", "amb-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("amb"),
        buttons =
            defaultFm1PanelButtons(
                prefix = "amb",
                labels =
                    mapOf(
                        Fm1NativeBridge.BTN_HOME to "GRDN",
                        Fm1NativeBridge.BTN_ENV to "PAD",
                        Fm1NativeBridge.BTN_ARP to "BELL",
                        Fm1NativeBridge.BTN_LFO to "BASS",
                        Fm1NativeBridge.BTN_SEQ to "PULS",
                        Fm1NativeBridge.BTN_FX to "SPCE",
                        Fm1NativeBridge.BTN_GLO to "SET",
                        Fm1NativeBridge.BTN_REC to "FRZ",
                    ),
            ),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "amb",
        category = Fm1Category.AMBIENT,
    )
