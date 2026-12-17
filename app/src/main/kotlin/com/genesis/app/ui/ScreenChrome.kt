package com.genesis.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The one back button every inner screen uses: a real arrow that points back in the reading direction. */
@Composable
fun BackButton(onBack: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "back")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.size(44.dp).scale(scale).clip(CircleShape)
            .background(if (pressed) Calm.Border else Calm.Surface2)
            .border(1.dp, Calm.Border, CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onBack)
            .semantics { contentDescription = "رجوع"; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        // AppIcons.BACK points right, which is "back" in Arabic; mirror it for English layouts.
        Glyph(AppIcons.BACK, Calm.Text, 22.dp, Modifier.graphicsLayer { scaleX = if (rtl) 1f else -1f })
    }
}

/** Header shared by Settings, Extensions and History: back, title, a short status line, optional actions. */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = Calm.Muted,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Calm.Text, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = subtitleColor, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        actions()
    }
}

/** A clear section title with a short accent bar, used to split long screens into readable parts. */
@Composable
fun SectionTitle(text: String, hint: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(16.dp).background(Calm.Accent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
            Text(text, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        hint?.let { Text(it, color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 11.dp, top = 2.dp)) }
    }
}
