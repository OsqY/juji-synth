package com.jujidaw.ui.fm1

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.audio.fm1.Fm1DeviceConfig
import com.jujidaw.ui.jiant.JiantSurfaceMode
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.LabelSmall
import com.jujidaw.ui.theme.RadiusSm
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing

const val FM1_LANDSCAPE_RAIL_MIN_WIDTH_DP = 600
val FM1_LANDSCAPE_RAIL_WIDTH = 104.dp

private val RailChipShape = RoundedCornerShape(RadiusSm)

fun useFm1LandscapeRail(
    maxWidthDp: Int,
    maxHeightDp: Int,
): Boolean = maxWidthDp >= FM1_LANDSCAPE_RAIL_MIN_WIDTH_DP && maxWidthDp > maxHeightDp

fun computeFm1LandscapeOledDp(maxHeightDp: Int): Int =
    (maxHeightDp - 54).coerceIn(160, 240)

fun defaultFm1KeysExpanded(isLandscapeRail: Boolean): Boolean = !isLandscapeRail

/**
 * Slim 104dp vertical Soot side rail for FM-1 controls in landscape:
 * pinned header/mode toggles at the top + vertically scrollable channel chips below.
 */
@Composable
internal fun Fm1LandscapeControlRail(
    config: Fm1DeviceConfig?,
    boundTrack: Int,
    assignedChannel: Int,
    surfaceMode: JiantSurfaceMode?,
    onSelectSurfaceMode: ((JiantSurfaceMode) -> Unit)?,
    grooveboxTag: String = "boxes-mode-groovebox",
    quickCcsTag: String = "boxes-mode-ccs",
    midiLearnMode: Boolean? = null,
    onToggleMidiLearn: (() -> Unit)? = null,
    midiLearnTag: String = "boxes-midi-learn-toggle",
    isChannelOccupied: (Int) -> Boolean = { false },
    onAssignChannel: ((Int) -> Unit)? = null,
    railTestTag: String = "fm1-landscape-rail",
    headerSlot: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors

    Row(
        modifier =
            modifier
                .width(FM1_LANDSCAPE_RAIL_WIDTH)
                .fillMaxHeight()
                .background(colors.soot1)
                .testTag(railTestTag),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (headerSlot != null) {
                headerSlot()
            }

            if (surfaceMode != null && onSelectSurfaceMode != null) {
                listOf(
                    Triple(JiantSurfaceMode.GROOVEBOX, "Groovebox", grooveboxTag),
                    Triple(JiantSurfaceMode.QUICK_CCS, "Quick CCs", quickCcsTag),
                ).forEach { (candidate, label, tag) ->
                    val selected = candidate == surfaceMode
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RailChipShape)
                                .background(if (selected) colors.soot2 else colors.soot0)
                                .border(
                                    BorderHairline,
                                    if (selected) colors.amber else colors.hairline,
                                    RailChipShape,
                                )
                                .clickable(role = Role.Button) { onSelectSurfaceMode(candidate) }
                                .padding(horizontal = Spacing.xs, vertical = 6.dp)
                                .testTag(tag),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = LabelSmall,
                            color = if (selected) colors.amber else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (midiLearnMode != null && onToggleMidiLearn != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RailChipShape)
                            .background(if (midiLearnMode) colors.midiLearn.copy(alpha = 0.22f) else colors.soot0)
                            .border(
                                BorderHairline,
                                if (midiLearnMode) colors.midiLearn else colors.hairline,
                                RailChipShape,
                            )
                            .clickable(role = Role.Button, onClick = onToggleMidiLearn)
                            .padding(horizontal = Spacing.xs, vertical = 6.dp)
                            .testTag(midiLearnTag),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "MIDI",
                        style = LabelSmall,
                        color = if (midiLearnMode) colors.midiLearn else colors.textPrimary,
                        maxLines = 1,
                    )
                }
            }

            if (config != null && onAssignChannel != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(BorderHairline)
                            .background(colors.hairlineSubtle),
                )

                val p = config.testTagPrefix
                val maxChannels = config.channelCount.coerceAtLeast(1)
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (maxChannels <= 1) {
                        val selected = assignedChannel == 0
                        RailChannelChip(
                            label = "T${boundTrack + 1}",
                            selected = selected,
                            occupied = false,
                            onClick = { onAssignChannel(0) },
                            tag = "$p-ch-1",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        for (rowStart in 0 until maxChannels step 2) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (ch in rowStart until minOf(rowStart + 2, maxChannels)) {
                                    val selected = ch == assignedChannel
                                    val occupied = isChannelOccupied(ch)
                                    val label = config.channelBadgeLabel(ch)
                                    RailChannelChip(
                                        label = if (occupied && !selected) "$label*" else label,
                                        selected = selected,
                                        occupied = occupied,
                                        onClick = { onAssignChannel(ch) },
                                        tag = "$p-ch-${ch + 1}",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowStart + 1 >= maxChannels) {
                                    Box(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .width(BorderHairline)
                    .fillMaxHeight()
                    .background(colors.hairline),
        )
    }
}

@Composable
private fun RailChannelChip(
    label: String,
    selected: Boolean,
    occupied: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = SootTheme.colors
    Column(
        modifier =
            modifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(RailChipShape)
                .background(
                    when {
                        selected -> colors.amber
                        occupied -> colors.soot0
                        else -> colors.soot2
                    },
                )
                .border(
                    BorderHairline,
                    if (selected) colors.amber else colors.hairline,
                    RailChipShape,
                )
                .clickable(enabled = !occupied && !selected, role = Role.Button, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = LabelSmall,
            color =
                when {
                    selected -> colors.onAmber
                    occupied -> colors.textDisabled
                    else -> colors.textPrimary
                },
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .padding(top = 2.dp)
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(colors.onAmber),
            )
        }
    }
}
