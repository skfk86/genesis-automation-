package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.extensions.Markdown

/**
 * Shows an agent reply as formatted text: headings, bold, lists, quotes, code and tappable links
 * that show only their title. Each block takes its own direction: Arabic lines read right to left,
 * English-only lines left to right, and emails, links and code inside Arabic stay in one piece.
 */
@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier, fontSize: Int = 15) {
    val blocks = remember(text) { Markdown.parse(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEachIndexed { i, b ->
            when (b) {
                is Markdown.Block.Heading -> {
                    if (i > 0) Spacer(Modifier.height(4.dp))
                    Line(b.rtl) {
                        Text(
                            spans(b.spans, b.rtl), color = Calm.Text,
                            style = style(b.rtl).copy(
                                fontSize = if (b.level <= 1) (fontSize + 4).sp else if (b.level == 2) (fontSize + 2).sp else (fontSize + 1).sp,
                                lineHeight = (fontSize + 13).sp, fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
                is Markdown.Block.Paragraph -> Line(b.rtl) {
                    Text(spans(b.spans, b.rtl), color = color, style = style(b.rtl).copy(fontSize = fontSize.sp, lineHeight = (fontSize + 10).sp))
                }
                is Markdown.Block.Item -> Line(b.rtl) {
                    Row(Modifier.fillMaxWidth().padding(start = (b.depth * 18).dp)) {
                        Text(
                            b.marker, color = if (b.marker == "•") Calm.Accent else Calm.Muted,
                            style = style(b.rtl).copy(fontSize = fontSize.sp, lineHeight = (fontSize + 10).sp, fontWeight = FontWeight.Medium),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(spans(b.spans, b.rtl), color = color, style = style(b.rtl).copy(fontSize = fontSize.sp, lineHeight = (fontSize + 10).sp))
                    }
                }
                is Markdown.Block.Quote -> Line(b.rtl) {
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.width(3.dp).height(22.dp).background(Calm.Accent.copy(alpha = 0.5f), RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(10.dp))
                        Text(spans(b.spans, b.rtl), color = Calm.Muted, style = style(b.rtl).copy(fontSize = fontSize.sp, lineHeight = (fontSize + 10).sp))
                    }
                }
                is Markdown.Block.CodeBlock -> Line(false) {
                    Box(
                        Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(12.dp))
                            .horizontalScroll(rememberScrollState()).padding(12.dp),
                    ) {
                        Text(b.text, color = Calm.Text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = (fontSize - 2).sp, lineHeight = (fontSize + 6).sp, textDirection = TextDirection.Ltr))
                    }
                }
                Markdown.Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Calm.Border))
                is Markdown.Block.Table -> Line(b.rtl) {
                    // A real table: header row on a tinted band, striped rows, scrolls sideways when wide.
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Calm.Border, RoundedCornerShape(12.dp))
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        Column {
                            (listOf(b.header) + b.rows).forEachIndexed { r, row ->
                                Row(Modifier.background(when { r == 0 -> Calm.Surface2; r % 2 == 0 -> Calm.Surface.copy(alpha = 0.6f); else -> Color.Transparent })) {
                                    row.forEach { cell ->
                                        Text(
                                            spans(cell, b.rtl), color = if (r == 0) Calm.Text else color,
                                            style = style(b.rtl).copy(fontSize = (fontSize - 1).sp, lineHeight = (fontSize + 7).sp,
                                                fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal),
                                            modifier = Modifier.widthIn(min = 72.dp, max = 220.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Lays the block out in its own direction so bullets and markers sit on the correct side. */
@Composable
private fun Line(rtl: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, content = content)

private fun style(rtl: Boolean) = TextStyle(fontFamily = Calm.Font, textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr)

private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
private val LTR_RUN = Regex("[A-Za-z0-9][A-Za-z0-9 ./:_@#%+-]*[A-Za-z0-9]")

/** First-strong isolate: keeps a Latin run (email, date, name) whole inside an Arabic line. */
private fun iso(s: String) = "\u2068$s\u2069"

private fun isolateLatin(s: String, rtl: Boolean): String {
    if (!rtl) return s
    val emails = EMAIL.replace(s) { iso(it.value) }
    return if (emails != s) emails else LTR_RUN.replace(s) { if (it.value.any { c -> c == '@' || c == '/' || c == ':' || c == '-' }) iso(it.value) else it.value }
}

private fun spans(list: List<Markdown.Span>, rtl: Boolean): AnnotatedString = buildAnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = Calm.Accent, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline))
    for (s in list) when (s) {
        is Markdown.Span.Plain -> append(isolateLatin(s.text, rtl))
        is Markdown.Span.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Calm.Text)) { append(isolateLatin(s.text, rtl)) }
        is Markdown.Span.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Calm.Surface2, color = Calm.Text)) {
            append(if (rtl) iso(s.text) else s.text)
        }
        is Markdown.Span.Link -> withLink(LinkAnnotation.Url(s.url, linkStyle)) { append(if (rtl) iso(s.title) else s.title) }
    }
}
