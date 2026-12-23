package com.genesis.extensions

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a real test on the owner's phone (0.33.0, Dec 19) found, kept so it stays fixed. */
class PhoneRoundTest {
    private class Says(vararg turns: ModelTurn) : ToolChatModel {
        override val label = "t"
        private val q = ArrayDeque(turns.toList())
        val users = mutableListOf<String>()
        val offered = mutableListOf<List<String>>()
        override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
            (history.last() as? Msg.User)?.let { users += it.text }
            offered += tools.map { it.name }
            return q.removeFirstOrNull() ?: ModelTurn("تم.", emptyList())
        }
    }
    private object Quiet : LoopListener { override suspend fun approve(tool: ToolSpec, args: JsonObject) = true }
    private fun tool(name: String, source: String, out: String) =
        BoundTool(ToolSpec(name, name, buildJsonObject { put("type", "object") }, needsApproval = false, source = source)) { ToolResult(out) }
    private fun call(name: String) = ToolCall("c-$name", name, JsonObject(emptyMap()))

    private val ask = "ابحث في الإنترنت عن سعر جرام الذهب في السودان اليوم، وشوف تقويمي عندي شنو بكرة، واضبط مؤقت ربع ساعة، وقول لي نسبة البطارية كم"

    @Test fun aBareTamAfterOnlyOnePartAsksForTheRest() = runTest {
        val timer = tool("set_timer", ToolLoop.BUILT_IN, "DONE: شغّلتُ مؤقتاً لمدة 15 دقيقة")
        val battery = tool("device_status", ToolLoop.BUILT_IN, "DONE: البطارية 68٪")
        val m = Says(
            ModelTurn("", listOf(call("set_timer"))), ModelTurn("تم.", emptyList()),
            ModelTurn("", listOf(call("device_status"))), ModelTurn("- **المؤقت:** 15 دقيقة\n- **البطارية:** 68٪", emptyList()),
        )
        val r = ToolLoop(m).run(ask, listOf(timer, battery), emptyList(), Quiet)
        assertEquals("- **المؤقت:** 15 دقيقة\n- **البطارية:** 68٪", r.text)
        assertTrue(m.users.any { it.startsWith("You only did: set_timer") })
    }

    @Test fun aSecondBareTamBecomesWhatWasReallyDone() = runTest {
        val timer = tool("set_timer", ToolLoop.BUILT_IN, "DONE: شغّلتُ مؤقتاً لمدة 15 دقيقة")
        val m = Says(ModelTurn("", listOf(call("set_timer"))), ModelTurn("تم.", emptyList()), ModelTurn("تم", emptyList()))
        val r = ToolLoop(m).run(ask, listOf(timer), emptyList(), Quiet)
        assertEquals("شغّلتُ مؤقتاً لمدة 15 دقيقة.", r.text)
    }

    @Test fun webSearchIsNeverRoutedAway() = runTest {
        val builtIns = (1..20).map { tool("b$it", ToolLoop.BUILT_IN, "ok") }
        val web = tool("web_search", WebTools.SOURCE, "r")
        val video = tool("find_videos", YouTube.SOURCE, "v")
        val mcp = (1..6).map { tool("gh_$it", "GitHub", "x") }
        // The router answers nothing usable (rate limit, weak model).
        val m = Says(ModelTurn("sorry", emptyList()), ModelTurn("الطقس 31°", emptyList()))
        ToolLoop(m).run("ابحث عن سعر الذهب", builtIns + web + video + mcp, emptyList(), Quiet)
        val offered = m.offered.last()
        assertTrue("web_search" in offered && "find_videos" in offered)
        assertTrue(offered.none { it.startsWith("gh_") })
    }

    @Test fun manyPartsSeesCommasAndAnd() {
        assertTrue(ToolLoop.manyParts(ask))
        assertTrue(!ToolLoop.manyParts("الطقس كم"))
    }

    @Test fun calendarAndStatusTools() {
        val now = LocalDateTime.of(2026, 12, 19, 15, 0)
        val tomorrow = DeviceActions.build("read_calendar", JsonObject(mapOf("day" to JsonPrimitive("tomorrow"))), now) as DeviceAction.ReadCalendar
        assertEquals(LocalDateTime.of(2026, 12, 20, 0, 0), tomorrow.from)
        assertEquals(LocalDateTime.of(2026, 12, 21, 0, 0), tomorrow.to)
        assertEquals("بكرة", tomorrow.label)
        val week = DeviceActions.build("read_calendar", JsonObject(mapOf("day" to JsonPrimitive("2026-12-21"), "days" to JsonPrimitive(7))), now) as DeviceAction.ReadCalendar
        assertEquals(LocalDateTime.of(2026, 12, 28, 0, 0), week.to)
        assertEquals(DeviceAction.Status, DeviceActions.build("device_status", JsonObject(emptyMap()), now))
        assertTrue("read_calendar" in DeviceActions.NAMES && "device_status" in DeviceActions.NAMES)
    }

    @Test fun youTubeLayoutsAndWebFallback() {
        val mobile = """{"videoWithContextRenderer":{"videoId":"abcdefghijk","headline":{"runs":[{"text":"شرح Compose"}]},"shortBylineText":{"runs":[{"text":"قناة"}]}}}"""
        val v = YouTube.parse(mobile)
        assertEquals(listOf("abcdefghijk"), v.map { it.id })
        assertEquals("شرح Compose", v[0].title)
        assertEquals("قناة", v[0].channel)
        val web = "Jetpack Compose بالعربي - YouTube\nhttps://www.youtube.com/watch?v=ABCDEFGHIJK\nدرس أول\n\nصفحة أخرى\nhttps://example.com\nلا"
        val w = YouTube.fromWebResults(web)
        assertEquals(listOf("ABCDEFGHIJK"), w.map { it.id })
        assertEquals("Jetpack Compose بالعربي", w[0].title)
    }
}
