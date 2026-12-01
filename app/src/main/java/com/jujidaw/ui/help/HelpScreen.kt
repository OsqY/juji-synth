package com.jujidaw.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jujidaw.ui.theme.BodyMedium
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.MonoLarge
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TouchTargetMin

private val HelpCloseShape = RoundedCornerShape(RadiusSm)
private val HelpCardShape = RoundedCornerShape(RadiusMd)

/** Global, offline workflow reference for the core music-making paths in Soot theme. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    val colors = SootTheme.colors
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(colors.soot0)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .verticalScroll(rememberScrollState())
                    .padding(Spacing.md)
                    .testTag("workflow-guide-root"),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("WORKFLOW GUIDE", color = colors.amber, style = LabelSmall)
                    Text("Make sound first. Arrange it second.", color = colors.textPrimary, style = TitleLarge)
                }
                Box(
                    modifier =
                        Modifier
                            .size(TouchTargetMin)
                            .clip(HelpCloseShape)
                            .background(colors.soot1)
                            .border(BorderHairline, colors.hairline, HelpCloseShape)
                            .clickable(role = Role.Button, onClick = onClose)
                            .testTag("workflow-guide-close"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close workflow help",
                        tint = colors.textPrimary,
                    )
                }
            }

            SignalFlow()

            HelpSection(
                index = "01",
                title = "Pads: samples or synth voices",
                accent = colors.signalTeal,
                text = "Import audio into a pad, then tap that pad to hear its sample. Turn on Synth for a pad to replace its sample voice with an independent synth. The Pad selector on the Synth screen edits that pad's synth voice.",
            )
            HelpSection(
                index = "02",
                title = "Patterns are sequencer content",
                accent = colors.amber,
                text = "Sequencer Pattern 1-16 chooses a pattern made in the Seq screen. Pattern 1 is not Pad 1: it plays every step or piano-roll note stored in Pattern 1. To make a beat, open Seq, select a pattern, activate pad rows, then place that pattern on the Timeline.",
            )
            HelpSection(
                index = "03",
                title = "Timeline: draw sources into rows",
                accent = colors.amber,
                text = "Choose a pad on Pads or a pattern on Seq, then open Timeline and activate Pad or Pattern draw. Tap any mixer row to place that source there; the row is also its mixer destination. Select mode lets you move, resize, copy, mute, or delete clips. Snap controls the grid, while Free keeps the exact position.",
            )
            HelpSection(
                index = "04",
                title = "Clip length, swing, punch, and loop",
                accent = colors.signalTeal,
                text = "Drag either clip edge to set its musical window. New pad clips reuse your last pad length. Swing delays alternating 1/16 positions without changing stored clips. Punch limits recording, not playback; Loop repeats playback between its start and end points.",
            )
            HelpSection(
                index = "05",
                title = "No sound? Check this order",
                accent = colors.stateRecord,
                text = "1. Confirm Play is moving. 2. For samples, load audio into the chosen pad. 3. For a synth pad, enable Synth on that pad. 4. Check mute/solo and master level. 5. In Keys, confirm the current target: Global Synth, sample bank, track, or selected synth pad.",
            )
            HelpSection(
                index = "06",
                title = "Open-source synthesis engines",
                accent = colors.amber,
                text = "Felucca-Engines (ANALOG, LOFI, TRIO, WHEEL, NOISE, PHASE) — © 2026 Leo Kuroshita (@kurogedelic) / Hügelton Instruments, MIT License.",
            )

            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@Composable
private fun SignalFlow() {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(HelpCardShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairline, HelpCardShape)
                .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        SignalNode("SOURCE", "Pads / Synth", Modifier.weight(1f))
        Text("->", color = colors.amber, style = TitleLarge)
        SignalNode("WRITE", "Seq / Timeline", Modifier.weight(1f))
        Text("->", color = colors.amber, style = TitleLarge)
        SignalNode("HEAR", "Transport", Modifier.weight(1f))
    }
}

@Composable
private fun SignalNode(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = colors.textSecondary, style = LabelSmall)
        Text(value, color = colors.textPrimary, style = BodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HelpSection(
    index: String,
    title: String,
    accent: Color,
    text: String,
) {
    val colors = SootTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(HelpCardShape)
                .background(colors.soot1)
                .border(BorderHairline, colors.hairlineSubtle, HelpCardShape)
                .padding(Spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Text(index, color = accent, style = MonoLarge)
        Spacer(Modifier.width(Spacing.md))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, color = colors.textPrimary, style = BodyMedium, fontWeight = FontWeight.SemiBold)
            Text(text, color = colors.textSecondary, style = BodyMedium)
        }
    }
}
