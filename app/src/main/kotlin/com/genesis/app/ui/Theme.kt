package com.genesis.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.genesis.app.R

/** The "Calm" design: warm charcoal, one mint accent, Readex Pro, one thing per screen. */
object Calm {
    val Bg = Color(0xFF141311)
    val Surface = Color(0xFF1B1A18)
    val Surface2 = Color(0xFF22201D)
    val Border = Color(0xFF34312D)
    val Text = Color(0xFFF4F1EC)
    val Muted = Color(0xFFB3ADA3)
    val Accent = Color(0xFF5EDBA6)
    val OnAccent = Color(0xFF10241C)
    val OrbEdge = Color(0xFF14543F)
    val Amber = Color(0xFFF5C26B)
    val Stop = Color(0xFFE5484D)
    val Danger = Color(0xFFF59E8B)
    val Online = Color(0xFF34C76F)

    val Font = FontFamily(
        Font(R.font.readex_regular, FontWeight.Normal),
        Font(R.font.readex_medium, FontWeight.Medium),
        Font(R.font.readex_semibold, FontWeight.SemiBold),
    )
}

@Composable
fun CalmTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.calm() = copy(fontFamily = Calm.Font)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Calm.Accent, onPrimary = Calm.OnAccent, background = Calm.Bg, surface = Calm.Surface,
            onBackground = Calm.Text, onSurface = Calm.Text, error = Calm.Stop,
        ),
        typography = Typography(
            displaySmall = base.displaySmall.calm(), headlineMedium = base.headlineMedium.calm(),
            headlineSmall = base.headlineSmall.calm(), titleLarge = base.titleLarge.calm(),
            titleMedium = base.titleMedium.calm(), bodyLarge = base.bodyLarge.calm(),
            bodyMedium = base.bodyMedium.calm(), bodySmall = base.bodySmall.calm(),
            labelLarge = base.labelLarge.calm(), labelMedium = base.labelMedium.calm(), labelSmall = base.labelSmall.calm(),
        ),
        content = content,
    )
}

/** The living orb that stands for the agent. It breathes while [active]. */
@Composable
fun Orb(size: Dp, modifier: Modifier = Modifier, active: Boolean = true) {
    val t = rememberInfiniteTransition(label = "orb")
    val pulse by t.animateFloat(
        initialValue = 0.92f, targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse",
    )
    val s = if (active) pulse else 1f
    Box(
        modifier.size(size).scale(s).drawBehind {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.White, 0.42f to Calm.Accent, 1f to Calm.OrbEdge,
                    center = Offset(this.size.width * 0.35f, this.size.height * 0.3f), radius = this.size.width * 0.8f,
                ),
            )
        },
    )
}
