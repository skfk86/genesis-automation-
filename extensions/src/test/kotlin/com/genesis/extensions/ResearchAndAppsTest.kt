package com.genesis.extensions

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun reply(code: Int, body: String) = HttpResponse(code, mapOf("content-type" to "text/html"), body.reader().buffered())

private class Quiet(var stop: Boolean = false) : ResearchListener {
    val plans = mutableListOf<List<PlanStep>>()
    override fun onPlan(steps: List<PlanStep>) { plans += steps }
    override fun stopped() = stop
    override suspend fun sleep(ms: Long) {}
}

class ResearchAndAppsTest {
    private val filler = "تفاصيل كثيرة عن الألواح الشمسية وأسعارها في السوق. ".repeat(12)

    /** Two results per search; one site never opens. */
    private val web = HttpTransport { _, url, _, _ ->
        if ("duckduckgo" in url) reply(200, listOf("a", "b", "c").joinToString("") {
            "<a class=\"result__a\" href=\"https://$it.example.com/${url.hashCode()}\">عنوان $it</a><div class=\"result__snippet\">ملخص</div>" })
        else if ("https://c." in url) reply(500, "") else reply(200, "<html><title>صفحة</title><p>$filler السعر 120 دولار</p></html>")
    }

    private val plan = """خطة: {"parts":[{"question":"كم السعر؟","search":"solar price"},{"question":"ما الأفضل؟","search":"best solar"}]}"""

    @Test fun everySourceIsRealAndRenumbered() = runTest {
        val model = ScriptModel(plan, "- السعر 120 دولار [2]", "- الأفضل كذا [3]", """{"parts":[]}""",
            "# ألواح الطاقة\n## الخلاصة\n- الأفضل كذا [3]\n- السعر 120 [٢] وأيضاً [3, 9]\n- [رابط مخترع](https://fake.example.com/x)\n\n## المصادر\n1. https://fake.example.com")
        val l = Quiet()
        val r = DeepResearch(model, web).run("أفضل ألواح شمسية", l)
        assertEquals("ألواح الطاقة", r.title)
        assertEquals(2, r.sources.size)
        assertFalse("fake.example.com" in r.markdown, r.markdown)
        assertTrue("الأفضل كذا [1]" in r.markdown && "السعر 120 [2]" in r.markdown && "[9]" !in r.markdown, r.markdown)
        assertTrue(r.sources.all { it.url in r.markdown })
        assertTrue(l.plans.last().all { it.state == PlanState.DONE })
        assertTrue("<source id=" in model.asked[1] && "120 دولار" in model.asked[1])
    }

    @Test fun studiesAGapOnce() = runTest {
        val model = ScriptModel(plan, "- أ [1]", "- ب [3]", """{"parts":[{"question":"الضمان؟","search":"warranty"}]}""", "- ج [5]", "# ت\nنص [5]")
        val r = DeepResearch(model, web).run("ألواح", Quiet())
        assertEquals(3, r.questions.size)
        assertEquals(1, r.sources.size)
    }

    @Test fun saysPlainlyWhenNothingWasFoundOrItWasStopped() = runTest {
        val none = HttpTransport { _, _, _, _ -> reply(500, "") }
        assertFailsWith<ResearchFailed> { DeepResearch(ScriptModel(plan), none).run("x", Quiet()) }
        assertTrue(assertFailsWith<ResearchFailed> { DeepResearch(ScriptModel(plan), web).run("x", Quiet(stop = true)) }.stopped)
    }

    private val app = "<!DOCTYPE html>\n<html lang=\"ar\" dir=\"rtl\">\n<head><title>ديون</title></head>\n<body>\n  <button id=\"add\">أضف</button>\n  <p>المجموع</p>\n<script>let x = 1;</script>\n</body>\n</html>"

    @Test fun anAppIsOneFileWithNoNetwork() = runTest {
        val html = MiniApps.create(ScriptModel("تفضل:\n```html\n$app\n```\nبالتوفيق"), "ديون", "سجل ديون", Quiet())
        assertTrue(html.startsWith("<!DOCTYPE html>") && html.endsWith("</html>"))
        assertTrue(html.indexOf(MiniApps.CSP) in 1 until html.indexOf("<title>"))
        assertEquals(html, MiniApps.guard(html), "guarding twice changes nothing")
        assertTrue(MiniApps.guard("<html><body>x</body></html>").contains("<head>${MiniApps.CSP}</head>"))
    }

    @Test fun aCutAnswerIsContinued() = runTest {
        val cut = app.indexOf("<p>المجموع") + 8
        val html = MiniApps.create(ScriptModel(app.take(cut), app.substring(cut - 20)), "ديون", "سجل", Quiet())
        assertEquals(app, MiniApps.unguard(html))
        assertFailsWith<MiniApps.Failed> { MiniApps.create(ScriptModel("آسف لا أستطيع"), "x", "y", Quiet()) }
        assertFailsWith<MiniApps.Failed> { MiniApps.create(ScriptModel(app.take(cut), "a".repeat(50), "b".repeat(50)), "x", "y", Quiet()) }
    }

    private fun block(find: String, new: String) = "<<<<<<< FIND\n$find\n=======\n$new\n>>>>>>> REPLACE"

    @Test fun editsChangeOnlyWhatTheyName() = runTest {
        assertEquals(app.replace("أضف", "إضافة دين"), MiniApps.apply(app, block("  <button id=\"add\">أضف</button>", "  <button id=\"add\">إضافة دين</button>")))
        assertTrue(MiniApps.apply(app, block("<p>المجموع</p>\n<script>let x = 1;</script>", "<p>$1 الكل</p>"))!!.contains("<p>$1 الكل</p>"), "a dollar sign stays a dollar sign")
        assertNull(MiniApps.apply(app, block("<p>غير موجود</p>", "x")))
        assertNull(MiniApps.apply(app, block("<", "x")), "found more than once")
        assertNull(MiniApps.apply(app, "لا تعديل"))
        val out = MiniApps.edit(ScriptModel(block("nope", "x"), block("let x = 1;", "let x = 2;")), MiniApps.guard(app), "غيّر", Quiet())
        assertTrue("let x = 2;" in out && MiniApps.CSP in out)
        assertFailsWith<MiniApps.Failed> { MiniApps.edit(ScriptModel("a", "b"), app, "غيّر", Quiet()) }
    }

    @Test fun findsTheAppMeant() {
        val names = listOf("ديون العملاء", "المصاريف")
        assertEquals("المصاريف", MiniApps.match("تطبيق المصاريف", names) { it })
        assertEquals("ديون العملاء", MiniApps.match("ديون", names) { it })
        assertNull(MiniApps.match("الصلاة", names) { it })
    }

    @Test fun thePrintedReportIsSafeHtml() {
        val html = MarkdownHtml.page("تقرير", "# عنوان\n- نقطة **مهمة** <script>x</script>\n\n| أ | ب |\n|---|---|\n| 1 | 2 |\n\n[رابط](https://a.example.com/?a=1&b=2)")
        assertTrue("dir=\"rtl\"" in html && "<th>أ</th>" in html && "<b>مهمة</b>" in html)
        assertFalse("<script>" in html)
        assertTrue("href=\"https://a.example.com/?a=1&amp;b=2\"" in html)
    }

    @Test fun theBigToolsAreBuiltIn() {
        for (t in listOf(WebAgent.BROWSE_TOOL, DeepResearch.TOOL, MiniApps.TOOL)) {
            assertEquals(ToolLoop.BUILT_IN, t.source)
            assertNotNull(t.inputSchema["required"])
        }
    }
}
