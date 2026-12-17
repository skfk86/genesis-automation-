package com.genesis.extensions

import com.genesis.extensions.RichText.Block
import com.genesis.extensions.RichText.LRI
import com.genesis.extensions.RichText.PDI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RichTextTest {

    @Test
    fun boldLineBecomesHeadingWithoutStars() {
        val blocks = RichText.parse("**ملخص الرسائل غير المقروءة**\n\nنص عادي")
        val h = blocks[0] as Block.Heading
        assertEquals("ملخص الرسائل غير المقروءة", h.spans.joinToString("") { it.text })
        assertTrue(h.rtl)
        assertTrue(blocks[1] is Block.Paragraph)
    }

    @Test
    fun bulletsWithBoldLabels() {
        val blocks = RichText.parse("- **Notion (Gmail):** تنبيه بتسجيل دخول جديد\n- **OpenRouter:** جهاز غير معروف")
        assertEquals(2, blocks.size)
        val b = blocks[0] as Block.Bullet
        assertTrue(b.spans.first().bold)
        assertEquals("Notion (Gmail):", b.spans.first().text)
        assertFalse(b.spans.last().bold)
        assertFalse(blocks.joinToString { it.toString() }.contains("**"))
    }

    @Test
    fun markdownLinkShowsTitleAndKeepsWholeAddress() {
        val url = "https://app.notion.com/p/2ea247af9077808f8772c1117d22fb81?pvs=204"
        val b = RichText.parse("- [البدء على الهاتف المحمول]($url)")[0] as Block.Bullet
        val link = b.spans.single { it.link != null }
        assertEquals("البدء على الهاتف المحمول", link.text)
        assertEquals(url, link.link)
    }

    @Test
    fun linkWithParenthesesInsideAddress() {
        val s = RichText.inline("[ويكي](https://en.wikipedia.org/wiki/Nile_(river)) نهر")
        assertEquals("https://en.wikipedia.org/wiki/Nile_(river)", s.first().link)
        assertEquals(" نهر", s.last().text)
    }

    @Test
    fun bareAddressIsShortenedAndTrailingPunctuationDropped() {
        val s = RichText.inline("افتح https://www.notion.so/workspace/abcdefghijklmnopqrstuvwxyz. شكراً")
        val link = s.single { it.link != null }
        assertEquals("https://www.notion.so/workspace/abcdefghijklmnopqrstuvwxyz", link.link)
        assertTrue(link.text.startsWith("notion.so/"))
        assertTrue(link.text.endsWith("…"))
        assertTrue(s.last().text.startsWith(". "))
    }

    @Test
    fun unsafeLinksAreNotLinks() {
        val s = RichText.inline("[اضغط](javascript:alert(1))")
        assertTrue(s.all { it.link == null })
        assertEquals("اضغط", s.joinToString("") { it.text })
    }

    @Test
    fun numberedListsHeadingsCodeAndDivider() {
        val blocks = RichText.parse("## العنوان\n1. أول\n2) ثاني\n---\n```\nval x = 1\n```")
        assertEquals(2, (blocks[0] as Block.Heading).level)
        assertEquals("1", (blocks[1] as Block.Numbered).number)
        assertEquals("2", (blocks[2] as Block.Numbered).number)
        assertEquals(Block.Divider, blocks[3])
        assertEquals("val x = 1", (blocks[4] as Block.Code).text)
    }

    @Test
    fun loneStarIsNotItalic() {
        val s = RichText.inline("5 * 3 = 15")
        assertEquals("5 * 3 = 15", s.joinToString("") { it.text })
        assertFalse(s.any { it.italic })
    }

    @Test
    fun englishOnlyLineIsLeftToRight() {
        val b = RichText.parse("Weekly study schedule")[0]
        assertFalse(b.rtl)
        assertTrue(RichText.parse("جدولي")[0].rtl)
    }

    @Test
    fun isolatesEmailInBracketsAndDates() {
        val t = RichText.isolate("إلى حسابك (ly2666257@gmail.com) بتاريخ 17/12/2026 الساعة 07:58 م GMT.")
        assertTrue("$LRI(ly2666257@gmail.com)$PDI" in t, t)
        assertTrue("${LRI}17/12/2026$PDI" in t, t)
        assertTrue("${LRI}07:58$PDI" in t, t)
        assertTrue(t.endsWith("${LRI}GMT$PDI."), t)
    }

    @Test
    fun isolatesWordGroupsWithBrackets() {
        val t = RichText.isolate("تنبيه من Notion (Gmail): دخول جديد")
        assertTrue("${LRI}Notion (Gmail)$PDI:" in t, t)
    }

    @Test
    fun leavesEnglishLinesAndPlainNumbersAlone() {
        assertEquals("Hello (world) 2026", RichText.isolate("Hello (world) 2026"))
        assertEquals("لقيت 8 صفحات", RichText.isolate("لقيت 8 صفحات"))
    }

    @Test
    fun plainDropsMarks() {
        val p = RichText.plain("**ملخص**\n- **أحمد:** كيف الحال؟\n[رابط](https://x.com)")
        assertEquals("ملخص\n• أحمد: كيف الحال؟\nرابط", p)
        assertNull(Regex("\\*\\*").find(p))
    }
}
