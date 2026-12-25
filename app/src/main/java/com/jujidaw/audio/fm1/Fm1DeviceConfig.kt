package com.jujidaw.audio.fm1

/** Category grouping used by the Boxes firmware rack picker. */
enum class Fm1Category(val label: String) {
    GROOVE("GROOVE"),
    DRUMS("DRUMS"),
    SYNTH("SYNTH"),
    AMBIENT("AMBIENT"),
}

/** Playable surface mode for the bottom input deck in [Fm1GrooveboxView]. */
enum class Fm1InputMode(val label: String) {
    KEYS("KEYS"),
    PADS("PADS"),
}

/** Rotary encoder metadata for a M-VAVE FM-1 firmware module surface. */
data class Fm1EncoderSpec(
    val role: Int,
    val label: String,
    val testTag: String,
)

/** Tactile LED button metadata for a M-VAVE FM-1 firmware module surface. */
data class Fm1ButtonSpec(
    val bit: Int,
    val label: String,
    val testTag: String,
)

/**
 * UI & hardware capability descriptor shared across all FM-1 firmware boxes
 * (`JIANT`, `FiMba-1`, `X0X`, `Hortator`, `sloopDX`).
 */
data class Fm1DeviceConfig(
    val moduleId: String,
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val channelCount: Int,
    val channelLabels: List<String> = (1..channelCount).map { "CH$it" },
    val topEncoders: List<Fm1EncoderSpec>,
    val perfEncoders: List<Fm1EncoderSpec>,
    val buttons: List<Fm1ButtonSpec>,
    val supportsGene: Boolean = false,
    val supportsTrackSelect: Boolean = true,
    val supportsProgramChange: Boolean = true,
    val supportsClockSync: Boolean = true,
    val supportsResample: Boolean = true,
    val customActionLabel: String? = null,
    val testTagPrefix: String = moduleId,
    val category: Fm1Category = Fm1Category.GROOVE,
    val defaultInputMode: Fm1InputMode = Fm1InputMode.KEYS,
    val padGridUsesWhiteKeys: Boolean = false,
) {
    fun channelBadgeLabel(channel: Int): String =
        channelLabels.getOrElse(channel) { "CH${channel + 1}" }
}

/** Standard FM-1 14-button hardware panel factory using [prefix] for Compose test tags. */
fun defaultFm1PanelButtons(
    prefix: String,
    labels: Map<Int, String> = emptyMap(),
): List<Fm1ButtonSpec> =
    listOf(
        Fm1ButtonSpec(Fm1NativeBridge.BTN_HOME, labels[Fm1NativeBridge.BTN_HOME] ?: "HOME", "$prefix-btn-home"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_EDIT, labels[Fm1NativeBridge.BTN_EDIT] ?: "EDIT", "$prefix-btn-edit"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_ENV, labels[Fm1NativeBridge.BTN_ENV] ?: "ENV", "$prefix-btn-env"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_LFO, labels[Fm1NativeBridge.BTN_LFO] ?: "LFO", "$prefix-btn-lfo"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_FX, labels[Fm1NativeBridge.BTN_FX] ?: "FX", "$prefix-btn-fx"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SCL, labels[Fm1NativeBridge.BTN_SCL] ?: "SCL", "$prefix-btn-scl"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_GLO, labels[Fm1NativeBridge.BTN_GLO] ?: "GLO", "$prefix-btn-glo"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SEQ, labels[Fm1NativeBridge.BTN_SEQ] ?: "SEQ", "$prefix-btn-seq"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_ARP, labels[Fm1NativeBridge.BTN_ARP] ?: "ARP", "$prefix-btn-arp"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_SAVE, labels[Fm1NativeBridge.BTN_SAVE] ?: "SAVE", "$prefix-btn-save"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_OCTDN, labels[Fm1NativeBridge.BTN_OCTDN] ?: "OCT-", "$prefix-btn-octdn"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_OCTUP, labels[Fm1NativeBridge.BTN_OCTUP] ?: "OCT+", "$prefix-btn-octup"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_REC, labels[Fm1NativeBridge.BTN_REC] ?: "REC", "$prefix-btn-rec"),
        Fm1ButtonSpec(Fm1NativeBridge.BTN_PLAY, labels[Fm1NativeBridge.BTN_PLAY] ?: "PLAY", "$prefix-btn-play"),
    )

/** Standard FM-1 K1..K4 encoder row using [prefix] for Compose test tags. */
fun defaultFm1PerfEncoders(
    prefix: String,
    labels: List<String> = listOf("K1", "K2", "K3", "K4"),
): List<Fm1EncoderSpec> =
    listOf(
        Fm1EncoderSpec(Fm1NativeBridge.ENC_K1, labels.getOrElse(0) { "K1" }, "$prefix-enc-k1"),
        Fm1EncoderSpec(Fm1NativeBridge.ENC_K2, labels.getOrElse(1) { "K2" }, "$prefix-enc-k2"),
        Fm1EncoderSpec(Fm1NativeBridge.ENC_K3, labels.getOrElse(2) { "K3" }, "$prefix-enc-k3"),
        Fm1EncoderSpec(Fm1NativeBridge.ENC_K4, labels.getOrElse(3) { "K4" }, "$prefix-enc-k4"),
    )

/** Canonical JIANT FM-1 hardware configuration preserving all existing `jiant-*` tags. */
val JIANT_FM1_CONFIG =
    Fm1DeviceConfig(
        moduleId = "jiant",
        displayName = "JIANT FM-1",
        shortName = "JIANT",
        subtitle = "6-Track FM, Analog, Drum-X & Vocal Groovebox",
        channelCount = 6,
        topEncoders =
            listOf(
                Fm1EncoderSpec(Fm1NativeBridge.ENC_SELECT, "SELECT", "jiant-enc-select"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_ALGO, "TRK/ALGO", "jiant-enc-algo"),
                Fm1EncoderSpec(Fm1NativeBridge.ENC_PRESET, "PRESET", "jiant-enc-preset"),
            ),
        perfEncoders = defaultFm1PerfEncoders("jiant"),
        buttons = defaultFm1PanelButtons("jiant"),
        supportsGene = true,
        supportsTrackSelect = true,
        supportsProgramChange = true,
        supportsClockSync = true,
        supportsResample = true,
        testTagPrefix = "jiant",
        category = Fm1Category.GROOVE,
    )
