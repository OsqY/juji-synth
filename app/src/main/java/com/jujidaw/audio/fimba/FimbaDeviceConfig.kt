package com.jujidaw.audio.fimba

import com.jujidaw.audio.fm1.Fm1ButtonSpec
import com.jujidaw.audio.fm1.Fm1Category
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.audio.fm1.Fm1EncoderSpec
import com.jujidaw.audio.fm1.Fm1NativeBridge
import com.jujidaw.audio.fm1.defaultFm1PerfEncoders

private fun fimbaPanelButtons(): List<Fm1ButtonSpec> =
    listOf(
        Fm1ButtonSpec(Fm1NativeBridge.BTN_HOME, "HOME", "fimba-btn-home"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_EDIT, "EDIT", "fimba-btn-edit"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_ENV, "ENV", "fimba-btn-env"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_LFO, "LFO", "fimba-btn-lfo"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_FX, "FX", "fimba-btn-fx"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SCL, "SEL", "fimba-btn-scl"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_GLO, "GLO", "fimba-btn-glo"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SEQ, "SEQ", "fimba-btn-seq"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_ARP, "ARP", "fimba-btn-arp"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SAVE, "SAVE", "fimba-btn-save"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_OCTDN, "OCT-", "fimba-btn-octdn"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_OCTUP, "OCT+", "fimba-btn-octup"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_REC, "REC", "fimba-btn-rec"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_PLAY, "PLAY", "fimba-btn-play"),
    )

/** Hardware control descriptor for the vendored FiMba-1 M-VAVE FM-1 firmware core. */
val FIMBA_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "fimba",
        displayName = "FiMba-1",
        shortName = "FIMBA",
        subtitle = "Modal Kalimba & Granular Cloud",
        channelCount = 1,
        channelLabels = listOf("KALIMBA"),
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "MATERIAL", "fimba-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "SCALE", "fimba-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "KEY", "fimba-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("fimba"),
        buttons = fimbaPanelButtons(),
        supportsGene = false,
        supportsTrackSelect = false,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "fimba",
        category = Fm1Category.AMBIENT,
    )
