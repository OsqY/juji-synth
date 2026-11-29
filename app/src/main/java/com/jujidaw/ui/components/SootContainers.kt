package com.jujidaw.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jujidaw.ui.theme.BorderHairline
import com.jujidaw.ui.theme.RadiusMd
import com.jujidaw.ui.theme.RadiusSheet
import com.jujidaw.ui.theme.SootTheme
import com.jujidaw.ui.theme.Spacing
import com.jujidaw.ui.theme.TitleLarge
import com.jujidaw.ui.theme.TitleSmall
import com.jujidaw.ui.theme.TouchTargetMin

private val PanelEaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val CardShape = RoundedCornerShape(RadiusMd)
private val SlidePanelShape =
    RoundedCornerShape(
        topStart = RadiusSheet,
        bottomStart = RadiusSheet,
        topEnd = 0.dp,
        bottomEnd = 0.dp,
    )

/**
 * Flat 1dp-hairline studio container card (`Soot2`) with optional uppercase header
 * and trailing action slot.
 */
@Composable
fun SootSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    headerTrailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SootTheme.colors

    Column(
        modifier =
            modifier
                .clip(CardShape)
                .background(colors.soot2)
                .border(BorderHairline, colors.hairline, CardShape)
                .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (title != null || headerTrailing != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (title != null) {
                    Text(
                        text = title.uppercase(),
                        style = TitleSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                if (headerTrailing != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        content = headerTrailing,
                    )
                }
            }
        }
        content()
    }
}

/**
 * Reusable slide-over studio drawer/sheet for the Timeline Pattern Drawer,
 * Sound Catalogue Sheet, and Utility (Project/Settings/Help) Drawer.
 *
 * Consumes stray pointer events on its panel surface so drags or taps never bleed
 * through into underlying canvases (such as Timeline or Pads).
 */
@Composable
fun SootSlidePanel(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SootTheme.colors

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter =
            slideInHorizontally(
                animationSpec = tween(durationMillis = 220, easing = PanelEaseOut),
                initialOffsetX = { it },
            ) + fadeIn(animationSpec = tween(durationMillis = 160)),
        exit =
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = PanelEaseOut),
                targetOffsetX = { it },
            ) + fadeOut(animationSpec = tween(durationMillis = 120)),
    ) {
        Column(
            modifier =
                Modifier
                    .clip(SlidePanelShape)
                    .background(colors.soot2)
                    .border(BorderHairline, colors.hairline, SlidePanelShape)
                    .pointerInput(Unit) {
                        // Hit-test barrier: intercept pointer events so nothing bleeds through
                        // to lower siblings in a Box, without consuming in Main pass (preserving
                        // child taps/scrolls under touchscreen micro-jitter).
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Final)
                            }
                        }
                    },
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = TitleLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (headerActions != null) {
                        headerActions()
                    }
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = TouchTargetMin, minHeight = TouchTargetMin)
                                .clip(CardShape)
                                .semantics { contentDescription = "Close $title" }
                                .clickable(role = Role.Button, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            tint = colors.textSecondary,
                        )
                    }
                }
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(BorderHairline)
                        .background(colors.hairline),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                content = content,
            )
        }
    }
}
