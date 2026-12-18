package com.genesis.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Draws a 24x24 SVG path (from [AppIcons]) at [size], in [color]. */
@Composable
internal fun Glyph(path: String, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val parsed = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, this.size.height / 24f, pivot = Offset.Zero) { drawPath(parsed, color) }
    }
}

/**
 * The icon of a connector, skill or bundle: the service's real logo on its brand colour when we
 * have it, otherwise a real icon on a soft tile, otherwise a monogram on a gradient.
 */
@Composable
internal fun LogoTile(id: String?, mark: String, color: Long, size: Dp = 48.dp, glyph: String? = null) {
    val shape = RoundedCornerShape(size * 0.3f)
    val brand = id?.let { AppIcons.brands[it] }
    val icon = glyph?.let { it to color } ?: id?.let { AppIcons.glyphs[it] }
    when {
        brand != null -> Box(
            Modifier.size(size).background(Color(brand.second), shape).border(1.dp, Color.White.copy(alpha = 0.08f), shape),
            contentAlignment = Alignment.Center,
        ) { Glyph(brand.first, Color(brand.third), size * 0.56f) }
        icon != null -> {
            val c = Color(icon.second)
            Box(
                Modifier.size(size).background(Brush.linearGradient(listOf(c.copy(alpha = 0.26f), c.copy(alpha = 0.08f))), shape)
                    .border(1.dp, c.copy(alpha = 0.32f), shape),
                contentAlignment = Alignment.Center,
            ) { Glyph(icon.first, c, size * 0.52f) }
        }
        else -> {
            val c = Color(color)
            Box(
                Modifier.size(size).background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.55f))), shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(mark, color = Color.White, fontSize = if (mark.length > 2) (size.value * 0.24f).sp else (size.value * 0.36f).sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}
