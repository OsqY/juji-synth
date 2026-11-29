package com.jujidaw.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Juji DAW color tokens — Deep Soot + Warm Ableton Amber palette.
 *
 * Canonical immutable tokens live in [DefaultSootColors] (`SootTokens.kt`).
 * Top-level symbols here delegate to [DefaultSootColors] so existing un-migrated
 * screens immediately inherit the Deep Soot palette while preserving compile
 * compatibility across refactor phases.
 */

// ── Backgrounds (3 levels) — the Deep Soot surface ramp ─────────────

/** Deepest: screen root, timeline well, recessed control slots. */
val Bg0 = DefaultSootColors.soot0

/** Base workspace: timeline grid, sequencer grid, mixer backdrop. */
val Bg1 = DefaultSootColors.soot1

/** Raised panel: transport bar, toolbars, device chrome, drawers. */
val Bg2 = DefaultSootColors.soot2

// ── Surfaces — tonal container steps (lighter = more elevated) ──────

/** = Bg1. Default container. */
val Surface = DefaultSootColors.soot1

/** Recessed strip / secondary container. */
val SurfaceContainerLow = Color(0xFF191C20)

/** Device panels, mixer channel strips. */
val SurfaceContainer = DefaultSootColors.soot2

/** Popovers, dropdown menus, slide-over sheets. */
val SurfaceContainerHigh = Color(0xFF22262C)

/** Active/pressed container, focused cells. */
val SurfaceContainerHighest = DefaultSootColors.soot3

/** Primary body text (>15:1 on soot1). */
val OnSurface = DefaultSootColors.textPrimary

/** Secondary labels, axis labels, muted readouts (~7:1 on soot1). */
val OnSurfaceVariant = DefaultSootColors.textSecondary

/** Visible 1dp hairline dividers and borders. */
val Outline = DefaultSootColors.hairline

/** Subtle recessed separators. */
val OutlineVariant = DefaultSootColors.hairlineSubtle

// ── Primary / Secondary / Accent ────────────────────────────────────

/** Single focal accent — Warm Ableton Amber. */
val Primary = DefaultSootColors.amber
val OnPrimary = DefaultSootColors.onAmber

/** Functional signal accent — audio/filter curves only. */
val Secondary = DefaultSootColors.signalTeal
val OnSecondary = DefaultSootColors.onSignalTeal

/** Soft amber halo — low-alpha selection/active tint only. */
val Accent = DefaultSootColors.amber
val OnAccent = DefaultSootColors.onAmber

// ── State colors (functional only) ──────────────────────────────────

/** Recording / record-arm / error warning. */
val StateRecording = DefaultSootColors.stateRecord
val OnStateRecording = DefaultSootColors.onStateRecord

/** Playback active / metronome-on / launch indicator. */
val StateActive = DefaultSootColors.statePlay
val OnStateActive = DefaultSootColors.onStatePlay

/** Solo toggle — warm amber. */
val StateSolo = DefaultSootColors.stateSolo
val OnStateSolo = DefaultSootColors.onStateSolo

/** MIDI-learn indicator. */
val MidiLearn = DefaultSootColors.midiLearn
val OnMidiLearn = DefaultSootColors.onMidiLearn

// ── Text (primary / secondary / disabled) ───────────────────────────

val TextPrimary = DefaultSootColors.textPrimary

val TextSecondary = DefaultSootColors.textSecondary

val TextDisabled = DefaultSootColors.textDisabled

// ── Disabled control treatments ─────────────────────────────────────
val DisabledFill = OnSurface.copy(alpha = 0.08f)
val DisabledText = OnSurface.copy(alpha = 0.36f)

// ── Keyboard ────────────────────────────────────────────────────────
val KeyWhite = Color(0xFFD6DAE0)
val KeyBlack = Color(0xFF121418)

// ── Pad bank colors ─────────────────────────────────────────────────

/** Bank A pads (Muted Teal). */
val PadBankA = DefaultSootColors.signalTeal

/** Bank B pads (Muted Violet). */
val PadBankB = Color(0xFF8C73D9)

/** Struck/selected pad ring = focal amber. */
val PadActiveRing = Primary

// ── Clip colors per track — the 14-hue × 5-shade grid ───────────────
// 14 columns (col 0..13) × 5 rows. Row index semantics (JSON natural order):
//   0 pastel (dim/ghost), 1 saturated representative (track color),
//   2 midtint, 3 muted mid (inactive), 4 deep (hover/active-fill).
// Column 13 is the Neutral grey ramp (white → black); excluded from clip cycling.
// Source: docs/research/ableton-color-palette.json (70 colors verbatim).
val ClipColors: List<List<Color>> =
    listOf(
        listOf(Color(0xFFFD95A7), Color(0xFFFC393D), Color(0xFFE0685D), Color(0xFFC5928C), Color(0xFFAD3436)),
        listOf(Color(0xFFFDA43A), Color(0xFFF46C20), Color(0xFFFDA378), Color(0xFFB68259), Color(0xFFA75135)),
        listOf(Color(0xFFCB9834), Color(0xFF98714E), Color(0xFFD2AC75), Color(0xFF98836B), Color(0xFF714F42)),
        listOf(Color(0xFFF7F384), Color(0xFFFEEE4A), Color(0xFFEDFEB2), Color(0xFFBFB96E), Color(0xFFDAC229)),
        listOf(Color(0xFFC0F932), Color(0xFF8BFD70), Color(0xFFD2E39C), Color(0xFFA6BC25), Color(0xFF85952B)),
        listOf(Color(0xFF32FD42), Color(0xFF44C121), Color(0xFFBACF79), Color(0xFF7EAF52), Color(0xFF559E38)),
        listOf(Color(0xFF39FDAA), Color(0xFF1EBEAF), Color(0xFF9CC38F), Color(0xFF8AC2BA), Color(0xFF1B9B8E)),
        listOf(Color(0xFF65FEE8), Color(0xFF31E9FD), Color(0xFFD5FDE2), Color(0xFF9CB3C3), Color(0xFF266383)),
        listOf(Color(0xFF8DC6FD), Color(0xFF22A5EB), Color(0xFFCEF1F8), Color(0xFF86A5C1), Color(0xFF1B3393)),
        listOf(Color(0xFF5682E1), Color(0xFF127EBE), Color(0xFFB9C2E2), Color(0xFF8494CA), Color(0xFF3154A0)),
        listOf(Color(0xFF93A9FC), Color(0xFF8870E1), Color(0xFFCDBCE3), Color(0xFFA596B4), Color(0xFF624EAB)),
        listOf(Color(0xFFD670E2), Color(0xFFB579C4), Color(0xFFAE9AE3), Color(0xFFBEA0BD), Color(0xFFA24EAB)),
        listOf(Color(0xFFE3569F), Color(0xFFFD42D2), Color(0xFFE5DCE1), Color(0xFFBB7296), Color(0xFFCA326E)),
        listOf(Color(0xFFFFFFFF), Color(0xFFD0D0D0), Color(0xFFA9A9A9), Color(0xFF7B7B7B), Color(0xFF3C3C3C)),
    )

/**
 * Representative studio track-color hue per track index, tuned for matte soot surfaces.
 */
val ClipHueAnchors: List<Color> = SootTrackHues

/** Default track/clip color: safely wraps any track index (including negative / Int.MIN_VALUE). */
fun clipHue(trackIndex: Int): Color = ClipHueAnchors[Math.floorMod(trackIndex, ClipHueAnchors.size)]

// ══════════════════════════════════════════════════════════════════════
// DEPRECATED ALIASES — old "hardware synth" tokens, mapped to new tokens.
// Kept so un-migrated components still compile during the phase-by-phase overhaul.
// Each points to its replacement per the plan's mapping table. Do not use in new code.
// ══════════════════════════════════════════════════════════════════════

// ── Chassis / Background ─────────────────────────────────────────────
@Deprecated("Use Bg0", ReplaceWith("Bg0"))
val BgGunmetal = Bg0

@Deprecated("Use SurfaceContainer", ReplaceWith("SurfaceContainer"))
val BgPanel = SurfaceContainer

@Deprecated("Use OutlineVariant", ReplaceWith("OutlineVariant"))
val PanelHighlight = OutlineVariant

@Deprecated("Removed: depth = lighter surface, not dark bevel. Use Bg0.", ReplaceWith("Bg0"))
val PanelShadow = Bg0

@Deprecated("Use OutlineVariant", ReplaceWith("OutlineVariant"))
val PanelDivider = OutlineVariant

// ── Screw heads (hardware styling removed) ───────────────────────────
@Deprecated("Removed: no screw chrome. Use Outline.", ReplaceWith("Outline"))
val ScrewHead = Outline

@Deprecated("Removed: no screw chrome. Use SurfaceContainerHighest.", ReplaceWith("SurfaceContainerHighest"))
val ScrewHighlight = SurfaceContainerHighest

@Deprecated("Removed: no screw chrome. Use OutlineVariant.", ReplaceWith("OutlineVariant"))
val ScrewSlot = OutlineVariant

// ── Text ─────────────────────────────────────────────────────────────
// (TextPrimary / TextSecondary are redefined to new hex above, not deprecated.)
@Deprecated("Use TextDisabled", ReplaceWith("TextDisabled"))
val TextMuted = TextDisabled

// ── Knob accents (collapse 6 decorative accents → 1 amber + functional state) ─
@Deprecated("Use Primary", ReplaceWith("Primary"))
val KnobAmber = Primary

@Deprecated("Use Secondary", ReplaceWith("Secondary"))
val KnobCyan = Secondary

@Deprecated("Use StateActive", ReplaceWith("StateActive"))
val KnobGreen = StateActive

@Deprecated("Use MidiLearn", ReplaceWith("MidiLearn"))
val KnobPink = MidiLearn

@Deprecated("Fold into StateSolo", ReplaceWith("StateSolo"))
val KnobOrange = StateSolo

@Deprecated("Use StateRecording", ReplaceWith("StateRecording"))
val KnobRed = StateRecording

// ── LED ring glows → single Accent halo, low-alpha ───────────────────
@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedAmber = Accent.copy(alpha = 0.25f)

@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedCyan = Accent.copy(alpha = 0.25f)

@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedGreen = Accent.copy(alpha = 0.25f)

@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedPink = Accent.copy(alpha = 0.25f)

@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedOrange = Accent.copy(alpha = 0.25f)

@Deprecated("Use Accent (low-alpha only)", ReplaceWith("Accent"))
val LedRed = Accent.copy(alpha = 0.25f)

// ── Knob metal ───────────────────────────────────────────────────────
@Deprecated("Use SurfaceContainer", ReplaceWith("SurfaceContainer"))
val KnobFace = SurfaceContainer

@Deprecated("Use Outline", ReplaceWith("Outline"))
val KnobRim = Outline

@Deprecated("Use OnSurface", ReplaceWith("OnSurface"))
val KnobIndicator = OnSurface

// ── LCD Display ──────────────────────────────────────────────────────
@Deprecated("Use SurfaceContainerLow", ReplaceWith("SurfaceContainerLow"))
val LcdBackground = SurfaceContainerLow

@Deprecated("Use OnSurface (mono)", ReplaceWith("OnSurface"))
val LcdText = OnSurface

@Deprecated("Removed: no glow", ReplaceWith("Color.Transparent"))
val LcdGlow = Color.Transparent

// ── Keyboard ──────────────────────────────────────────────────────────
@Deprecated("Use Primary", ReplaceWith("Primary"))
val KeyPressed = Primary

@Deprecated("Use Primary", ReplaceWith("Primary"))
val KeyPlaying = Primary

@Deprecated("Use OutlineVariant", ReplaceWith("OutlineVariant"))
val KeyBorder = OutlineVariant

// ── Sequencer ────────────────────────────────────────────────────────
@Deprecated("Use Primary or clip hue", ReplaceWith("Primary"))
val SeqStepActive = Primary

@Deprecated("Use SurfaceContainerLow", ReplaceWith("SurfaceContainerLow"))
val SeqStepInactive = SurfaceContainerLow

@Deprecated("Use Primary", ReplaceWith("Primary"))
val SeqStepCurrent = Primary

// ── Oscilloscope ─────────────────────────────────────────────────────
@Deprecated("Use SurfaceContainerLow", ReplaceWith("SurfaceContainerLow"))
val ScopeBackground = SurfaceContainerLow

@Deprecated("Use Secondary", ReplaceWith("Secondary"))
val ScopeTrace = Secondary

@Deprecated("Use OutlineVariant", ReplaceWith("OutlineVariant"))
val ScopeGrid = OutlineVariant

// ── Transport / buttons ───────────────────────────────────────────────
@Deprecated("Use StateActive", ReplaceWith("StateActive"))
val TransportGreen = StateActive

@Deprecated("Use StateRecording", ReplaceWith("StateRecording"))
val TransportRed = StateRecording

@Deprecated("Use StateSolo", ReplaceWith("StateSolo"))
val TransportAmber = StateSolo

// ── MIDI learn ───────────────────────────────────────────────────────
@Deprecated("Use MidiLearn (low-alpha glow)", ReplaceWith("MidiLearn"))
val MidiLearnGlow = MidiLearn.copy(alpha = 0.25f)
