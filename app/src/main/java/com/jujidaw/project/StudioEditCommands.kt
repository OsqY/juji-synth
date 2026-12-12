package com.jujidaw.project

/**
 * Category of a [StudioEditCommand] for diagnostics, filtering, and targeted sync.
 */
enum class StudioEditKind {
    TIMELINE,
    MIXER,
    TRACK_SYNTH,
    PAD_SETTINGS,
    PAD_SYNTH,
    FELUCCA_TRACK,
    PAD_FELUCCA,
    COMPOSITE,
}

/**
 * Atomic, reversible studio transaction holding exact before/after [StudioSessionDocument] snapshots.
 */
sealed interface StudioEditCommand {
    val label: String
    val before: StudioSessionDocument
    val after: StudioSessionDocument
}

data class TimelineEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class MixerEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class TrackSynthEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class PadSettingsEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class PadSynthEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class FeluccaTrackEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class PadFeluccaEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

data class CompositeEdit(
    override val label: String,
    override val before: StudioSessionDocument,
    override val after: StudioSessionDocument,
) : StudioEditCommand

fun createStudioEditCommand(
    kind: StudioEditKind,
    label: String,
    before: StudioSessionDocument,
    after: StudioSessionDocument,
): StudioEditCommand =
    when (kind) {
        StudioEditKind.TIMELINE -> TimelineEdit(label, before, after)
        StudioEditKind.MIXER -> MixerEdit(label, before, after)
        StudioEditKind.TRACK_SYNTH -> TrackSynthEdit(label, before, after)
        StudioEditKind.PAD_SETTINGS -> PadSettingsEdit(label, before, after)
        StudioEditKind.PAD_SYNTH -> PadSynthEdit(label, before, after)
        StudioEditKind.FELUCCA_TRACK -> FeluccaTrackEdit(label, before, after)
        StudioEditKind.PAD_FELUCCA -> PadFeluccaEdit(label, before, after)
        StudioEditKind.COMPOSITE -> CompositeEdit(label, before, after)
    }
