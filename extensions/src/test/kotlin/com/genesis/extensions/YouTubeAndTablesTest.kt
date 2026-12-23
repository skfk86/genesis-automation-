package com.genesis.extensions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YouTubeAndTablesTest {

    @Test fun findsVideoLinksInAReply() {
        val text = "شوف دي:\nhttps://youtu.be/dQw4w9WgXcQ\nو https://www.youtube.com/watch?v=abcDEF12345&t=30 و " +
            "https://m.youtube.com/shorts/ZZZZZZZZZZ1 وتكرار https://youtu.be/dQw4w9WgXcQ"
        assertEquals(listOf("dQw4w9WgXcQ", "abcDEF12345", "ZZZZZZZZZZ1"), YouTube.ids(text))
        assertTrue(YouTube.ids("https://youtube.com/channel/UC123").isEmpty())
    }

    @Test fun readsYouTubesResultsPage() {
        val html = """var ytInitialData = {"contents":[{"videoRenderer":{"videoId":"aaaaaaaaaa1","thumbnail":{},"title":{"runs":[{"text":"طريقة عمل \"الكسرة\""}]},"ownerText":{"runs":[{"text":"مطبخ سوداني"}]},"lengthText":{"accessibility":{},"simpleText":"7:05"}}},""" +
            """{"videoRenderer":{"videoId":"bbbbbbbbbb2","title":{"runs":[{"text":"Second \u0026 more"}]},"ownerText":{"runs":[{"text":"Ch"}]}}}]}"""
        val v = YouTube.parse(html)
        assertEquals(2, v.size)
        assertEquals("طريقة عمل \"الكسرة\"", v[0].title)
        assertEquals("مطبخ سوداني", v[0].channel)
        assertEquals("7:05", v[0].length)
        assertEquals("Second & more", v[1].title)
        assertEquals("https://youtu.be/aaaaaaaaaa1", v[0].link)
    }

    @Test fun readsTables() {
        val b = Markdown.parse("الأسعار:\n\n| العملة | السعر |\n|---|:---:|\n| دولار | 2500 |\n| ريال | 660 |\n\nتم")
        val t = b.filterIsInstance<Markdown.Block.Table>().single()
        assertEquals(2, t.header.size)
        assertEquals(2, t.rows.size)
        assertEquals("دولار", (t.rows[0][0].single() as Markdown.Span.Plain).text)
        assertTrue(t.rtl)
        assertTrue(Markdown.plain("| a | b |\n|---|---|\n| 1 | 2 |").contains("1 · 2"))
    }
}

class OpenAppToolTest {
    @Test fun openAppIsAnOfficialAction() {
        val a = DeviceActions.build("open_app", kotlinx.serialization.json.buildJsonObject { put("name", kotlinx.serialization.json.JsonPrimitive("الماسنجر")) })
        assertEquals(DeviceAction.OpenApp("الماسنجر"), a)
        assertEquals("open_app", DeviceActions.SPECS.first().name)
    }
}
