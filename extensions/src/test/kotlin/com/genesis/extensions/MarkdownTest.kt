package com.genesis.extensions

import com.genesis.extensions.Markdown.Block
import com.genesis.extensions.Markdown.Span
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownTest {
    @Test fun headingsListsAndBold() {
        val b = Markdown.parse("## ماذا فاتك\n\n- **سناء**: أرسلت صورة\n- أحمد: سلام\n1. أولاً\n\nنص عادي")
        assertTrue(b[0] is Block.Heading && (b[0] as Block.Heading).rtl)
        val item = b[1] as Block.Item
        assertEquals("•", item.marker)
        assertEquals(Span.Bold("سناء"), item.spans[0])
        assertEquals("1.", (b[3] as Block.Item).marker)
        assertTrue(b.last() is Block.Paragraph)
    }

    @Test fun notionLinkShowsTitleOnly() {
        val s = Markdown.inline("افتح [ملاحظات الحب](https://www.notion.so/abc-123) الآن")
        assertEquals(Span.Link("ملاحظات الحب", "https://www.notion.so/abc-123"), s[1])
        assertEquals("افتح ملاحظات الحب الآن", Markdown.plain("افتح [ملاحظات الحب](https://www.notion.so/abc-123) الآن"))
    }

    @Test fun bareUrlShortenedAndPunctuationKeptOut() {
        val s = Markdown.inline("الرابط https://github.com/skfk86/genesis-automation-/pull/4.")
        val link = s[1] as Span.Link
        assertEquals("https://github.com/skfk86/genesis-automation-/pull/4", link.url)
        assertTrue(link.title.endsWith("…"))
        assertEquals(Span.Plain("."), s[2])
    }

    @Test fun mixedDirection() {
        assertTrue(Markdown.parse("Gmail: رسالة من ali@example.com")[0].rtl)
        assertTrue(!Markdown.parse("Build passed")[0].rtl)
    }

    @Test fun codeBlockAndStrayStars() {
        val b = Markdown.parse("```\nval x = 1\n```\nهذا **غير مغلق")
        assertEquals(Block.CodeBlock("val x = 1"), b[0])
        assertEquals("هذا غير مغلق", Markdown.plain("هذا **غير مغلق"))
    }
}
