package com.genesis.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * GENESIS design system: one set of sizes and building blocks so every screen looks like the same app.
 * Colours live in [Calm]; this file holds spacing, corner radii and the shared components.
 */
internal object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val screen = 18.dp
}

internal object Radius {
    val s = RoundedCornerShape(12.dp)
    val m = RoundedCornerShape(16.dp)
    val l = RoundedCornerShape(20.dp)
    val xl = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(50)
}

/** A surface card: the one container used for grouped content on every screen. */
@Composable
internal fun GCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlight: Color? = null,
    padding: PaddingValues = PaddingValues(Space.l),
    spacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(Radius.l).background(Calm.Surface)
            .border(1.dp, highlight?.copy(alpha = 0.45f) ?: Calm.Border.copy(alpha = 0.6f), Radius.l)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

internal enum class GKind { PRIMARY, TONAL, OUTLINE, GHOST, DANGER }

/** The one button. Primary for the main action of a screen, tonal or outline for the rest. */
@Composable
internal fun GButton(
    label: String,
    modifier: Modifier = Modifier,
    kind: GKind = GKind.PRIMARY,
    icon: String? = null,
    large: Boolean = false,
    fill: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "press")
    val (bg, fg, edge) = when (kind) {
        GKind.PRIMARY -> Triple(Calm.Accent, Calm.OnAccent, Color.Transparent)
        GKind.TONAL -> Triple(Calm.Accent.copy(alpha = 0.14f), Calm.Accent, Color.Transparent)
        GKind.OUTLINE -> Triple(Color.Transparent, Calm.Text, Calm.Border)
        GKind.GHOST -> Triple(Color.Transparent, Calm.Muted, Color.Transparent)
        GKind.DANGER -> Triple(Calm.Danger.copy(alpha = 0.12f), Calm.Danger, Color.Transparent)
    }
    val shape = if (large) RoundedCornerShape(29.dp) else RoundedCornerShape(22.dp)
    Row(
        modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier).scale(scale)
            .heightIn(min = if (large) 56.dp else 44.dp).clip(shape)
            .background(if (enabled) bg else Calm.Surface2)
            .border(1.dp, if (enabled) edge else Color.Transparent, shape)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = if (large) 24.dp else 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Glyph(icon, if (enabled) fg else Calm.Muted, if (large) 20.dp else 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            label, color = if (enabled) fg else Calm.Muted, fontSize = if (large) 16.sp else 14.sp,
            fontWeight = if (kind == GKind.GHOST) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A tinted rounded square holding an icon: how every list row and card shows what it is. */
@Composable
internal fun GIconTile(icon: String, tint: Color, size: Dp = 40.dp, iconSize: Dp = size * 0.5f) {
    Box(Modifier.size(size).background(tint.copy(alpha = 0.14f), RoundedCornerShape(size * 0.3f)), contentAlignment = Alignment.Center) {
        Glyph(icon, tint, iconSize)
    }
}

/** Two to four choices, one selected. */
@Composable
internal fun GSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Calm.Surface2, Radius.m).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(Radius.s).background(if (on) Calm.Accent else Color.Transparent)
                    .clickable { onSelect(i) }.semantics { role = Role.Tab }.padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Calm.OnAccent else Calm.Text, fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A small rounded tag that can be tapped; selected ones fill with the accent. */
@Composable
internal fun GChip(label: String, selected: Boolean = false, icon: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 38.dp).clip(Radius.pill)
            .background(if (selected) Calm.Accent else Calm.Surface)
            .border(1.dp, if (selected) Calm.Accent else Calm.Border, Radius.pill)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Glyph(icon, if (selected) Calm.OnAccent else Calm.Accent, 15.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = if (selected) Calm.OnAccent else Calm.Text.copy(alpha = 0.9f), fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** A quiet status line with a coloured dot (ready, needs attention, off). */
@Composable
internal fun GStatus(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(Radius.pill).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(color, RoundedCornerShape(50)))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Spacer helper for vertical rhythm. */
@Composable
internal fun Gap(h: Dp) = Spacer(Modifier.padding(top = h))
