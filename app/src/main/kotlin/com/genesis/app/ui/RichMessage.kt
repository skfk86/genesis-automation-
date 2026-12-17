package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.extensions.RichText
import com.genesis.extensions.RichText.Block

/**
 * An agent answer drawn from its Markdown: headings, bold, lists, numbered steps, quotes, code
 * and tappable links with short titles. Each line takes its own direction (Arabic right to left,
 * an English-only line left to right), and English, emails, numbers and dates inside Arabic keep
 * their order.
 */
@Composable
fun RichMessage(text: String, color: Color = Calm.Text, modifier: Modifier = Modifier) {
    val blocks = remember(text) { RichText.parse(text) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { i, b ->
            when (b) {
                is Block.Heading -> Directed(b.rtl) {
                    Text(
                        annotated(b.spans, b.rtl, color),
                        color = if (b.level <= 2) color else color.copy(alpha = 0.95f),
                        fontSize = when (b.level) { 1 -> 19.sp; 2 -> 17.sp; else -> 16.sp },
                        fontWeight = FontWeight.SemiBold, lineHeight = 26.sp,
                        style = dirStyle(b.rtl),
                        modifier = Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 6.dp),
                    )
                }
                is Block.Paragraph -> Directed(b.rtl) {
                    Text(annotated(b.spans, b.rtl, color), color = color, fontSize = 15.sp, lineHeight = 25.sp,
                        style = dirStyle(b.rtl), modifier = Modifier.fillMaxWidth())
                }
                is Block.Bullet -> Directed(b.rtl) {
                    Row(Modifier.fillMaxWidth().padding(start = (b.depth * 16).dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 10.dp).size(6.dp).background(if (b.depth == 0) Calm.Accent else Calm.Muted, CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text(annotated(b.spans, b.rtl, color), color = color, fontSize = 15.sp, lineHeight = 25.sp,
                            style = dirStyle(b.rtl), modifier = Modifier.weight(1f))
                    }
                }
                is Block.Numbered -> Directed(b.rtl) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.padding(top = 2.dp).size(22.dp).background(Calm.Accent.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Text(b.number, color = Calm.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        Spacer(Modifier.width(10.dp))
                        Text(annotated(b.spans, b.rtl, color), color = color, fontSize = 15.sp, lineHeight = 25.sp,
                            style = dirStyle(b.rtl), modifier = Modifier.weight(1f))
                    }
                }
                is Block.Quote -> Directed(b.rtl) {
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.width(3.dp).height(22.dp).background(Calm.Accent.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(10.dp))
                        Text(annotated(b.spans, b.rtl, Calm.Muted), color = Calm.Muted, fontSize = 15.sp, lineHeight = 25.sp,
                            style = dirStyle(b.rtl), modifier = Modifier.weight(1f))
                    }
                }
                is Block.Code -> Directed(false) {
                    Box(
                        Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(12.dp))
                            .horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                    ) { Text(b.text, color = Calm.Text, fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace) }
                }
                Block.Divider -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Calm.Border))
            }
        }
    }
}

/** Lays a block out in its own reading direction (bullets and numbers on the right side for Arabic). */
@Composable
private fun Directed(rtl: Boolean, content: @Composable () -> Unit) {
    val want = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    if (LocalLayoutDirection.current == want) content()
    else CompositionLocalProvider(LocalLayoutDirection provides want, content = content)
}

private fun dirStyle(rtl: Boolean) = androidx.compose.ui.text.TextStyle(
    textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr,
    fontFamily = Calm.Font,
)

private fun annotated(spans: List<RichText.Span>, rtl: Boolean, color: Color): AnnotatedString = buildAnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = Calm.Accent, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium))
    for (s in spans) {
        val shown = if (s.code) s.text else RichText.isolate(s.text, rtl)
        val style = SpanStyle(
            fontWeight = if (s.bold) FontWeight.SemiBold else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            fontFamily = if (s.code) FontFamily.Monospace else null,
            background = if (s.code) Calm.Surface2 else Color.Unspecified,
            color = if (s.bold) color else Color.Unspecified,
        )
        val link = s.link
        if (link != null) {
            // An address inside an Arabic line is isolated so it never swaps places with the words around it.
            val label = if (rtl && !RichText.isRtl(shown)) "${RichText.LRI}$shown${RichText.PDI}" else shown
            withLink(LinkAnnotation.Url(link, linkStyle)) { withStyle(style) { append(label) } }
        } else withStyle(style) { append(shown) }
    }
}

/** A person's own message: plain text, but with the same direction fixes. */
@Composable
fun DirectedText(text: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, lineHeight: androidx.compose.ui.unit.TextUnit) {
    val rtl = remember(text) { RichText.isRtl(text) || !text.any { it in 'A'..'Z' || it in 'a'..'z' } }
    val shown = remember(text, rtl) { text.lines().joinToString("\n") { RichText.isolate(it, rtl) } }
    Text(shown, color = color, fontSize = fontSize, lineHeight = lineHeight, style = dirStyle(rtl))
}
