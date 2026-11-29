package com.jujidaw.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Immutable Deep Soot + Warm Ableton Amber color tokens for Juji DAW.
 *
 * Surface hierarchy lifts monotonically from [soot0] (deep canvas well) to [soot3]
 * (active/pressed control). Structure relies on 1dp hairlines ([hairline], [hairlineSubtle])
 * rather than drop shadows or decorative glows. [amber] is the single focal control accent;
 * track/clip hues are applied only to musical entities (clips, pads, track bars).
 */
@Immutable
data class SootColors(
    val soot0: Color,
    val soot1: Color,
    val soot2: Color,
    val soot3: Color,
    val hairline: Color,
    val hairlineSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val amber: Color,
    val onAmber: Color,
    val amberSubtle: Color,
    val signalTeal: Color,
    val onSignalTeal: Color,
    val statePlay: Color,
    val onStatePlay: Color,
    val stateRecord: Color,
    val onStateRecord: Color,
    val stateSolo: Color,
    val onStateSolo: Color,
    val stateMute: Color,
    val midiLearn: Color,
    val onMidiLearn: Color,
)

val DefaultSootColors =
    SootColors(
        soot0 = Color(0xFF0E0F11),
        soot1 = Color(0xFF15171A),
        soot2 = Color(0xFF1D2025),
        soot3 = Color(0xFF262A31),
        hairline = Color(0xFF2E333C),
        hairlineSubtle = Color(0xFF22262E),
        textPrimary = Color(0xFFEAECEF),
        textSecondary = Color(0xFF9BA3AF),
        textDisabled = Color(0xFF5E6673),
        amber = Color(0xFFF2B84B),
        onAmber = Color(0xFF12100A),
        amberSubtle = Color(0x2EF2B84B),
        signalTeal = Color(0xFF2DD4BF),
        onSignalTeal = Color(0xFF06211E),
        statePlay = Color(0xFF4ADE80),
        onStatePlay = Color(0xFF051A0D),
        stateRecord = Color(0xFFF85149),
        onStateRecord = Color(0xFF1E0706),
        stateSolo = Color(0xFFF2B84B),
        onStateSolo = Color(0xFF12100A),
        stateMute = Color(0xFF4B525C),
        midiLearn = Color(0xFFF472B6),
        onMidiLearn = Color(0xFF220815),
    )

/**
 * Muted studio track/clip hues tuned for high legibility against matte soot surfaces.
 */
val SootTrackHues: List<Color> =
    listOf(
        Color(0xFFE05D5D), // Crimson Coral
        Color(0xFFE58A47), // Warm Tangerine
        Color(0xFFD9A648), // Ochre Brass
        Color(0xFFC4B84A), // Olive Gold
        Color(0xFF83BF54), // Studio Moss
        Color(0xFF43B57B), // Emerald Mint
        Color(0xFF39B5B5), // Deep Teal
        Color(0xFF4BA3D9), // Slate Sky
        Color(0xFF5C82D9), // Cobalt Blue
        Color(0xFF8C73D9), // Muted Violet
        Color(0xFFC272C4), // Orchid Plum
        Color(0xFFD96B98), // Dusty Rose
    )

val LocalSootColors = staticCompositionLocalOf { DefaultSootColors }

/**
 * Accessor for Juji DAW's Soot design tokens inside any composable wrapped by [JujiDawTheme].
 */
object SootTheme {
    val colors: SootColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSootColors.current
}
