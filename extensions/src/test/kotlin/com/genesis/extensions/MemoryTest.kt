package com.genesis.extensions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryTest {
    @Test fun fewFactsAllGo() {
        val f = listOf(MemoryFact(1, "أحمد هو أخي"), MemoryFact(2, "أفضّل الردود القصيرة"))
        assertEquals(f, MemoryRank.relevant("أي شيء", f))
    }

    @Test fun manyFactsOnlyTheRelevant() {
        val filler = (1..60).map { MemoryFact(it.toLong(), "معلومة عامة رقم $it عن موضوع آخر تماماً لا علاقة له", createdAt = it.toLong()) }
        val target = MemoryFact(100, "رقم سيارة أحمد ١٢٣٤", about = "أحمد")
        val got = MemoryRank.relevant("وين سيارة احمد؟", filler + target)
        assertEquals(target, got.first())
        assertTrue(got.size <= 12)
        assertEquals(listOf(target), MemoryRank.search("سيارة", filler + target))
    }
}

class LessonsAndDeviceTest {
    @Test fun correctionsAreRecognised() {
        listOf("لا، قصدي أحمد الثاني", "قصدي بكرة", "غلط، المنبه 7", "مش كده").forEach { assertTrue(Lessons.isCorrection(it), it) }
        listOf("لازم ترسل له", "أرسل لأحمد", "قصيدة جميلة").forEach { assertTrue(!Lessons.isCorrection(it), it) }
    }

    private fun args(vararg p: Pair<String, Any>) = kotlinx.serialization.json.JsonObject(p.associate { (k, v) ->
        k to when (v) { is Int -> kotlinx.serialization.json.JsonPrimitive(v); is Boolean -> kotlinx.serialization.json.JsonPrimitive(v); else -> kotlinx.serialization.json.JsonPrimitive(v.toString()) } })

    @Test fun deviceActionsBuildOfficialIntents() {
        val alarm = DeviceActions.build("set_alarm", args("hour" to 6, "minute" to 30, "label" to "صلاة")) as DeviceAction.Intent
        assertEquals("android.intent.action.SET_ALARM", alarm.action)
        assertEquals(6, alarm.extras["android.intent.extra.alarm.HOUR"])
        assertTrue("06:30" in alarm.done)
        val yt = DeviceActions.build("youtube", args("query" to "تعليم الطبخ")) as DeviceAction.Intent
        assertTrue(yt.data!!.startsWith("https://www.youtube.com/results?search_query="))
        val dial = DeviceActions.build("dial", args("number" to "+249 ٩١٢ 345 678")) as DeviceAction.Intent
        assertEquals("tel:+249912345678", dial.data)
        val now = java.time.LocalDateTime.of(2026, 12, 18, 20, 0)
        val ev = DeviceActions.build("add_calendar_event", args("title" to "اجتماع", "start" to "09:00"), now) as DeviceAction.Intent
        val begin = java.time.Instant.ofEpochMilli(ev.extras["beginTime"] as Long).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        assertEquals(java.time.LocalDateTime.of(2026, 12, 19, 9, 0), begin)
        assertEquals(DeviceAction.Torch(false), DeviceActions.build("flashlight", args("on" to false)))
        kotlin.test.assertFailsWith<DeviceActions.Problem> { DeviceActions.build("set_alarm", args("hour" to 25)) }
        kotlin.test.assertFailsWith<DeviceActions.Problem> { DeviceActions.build("open_link", args("url" to "javascript:alert(1)")) }
        kotlin.test.assertFailsWith<DeviceActions.Problem> { DeviceActions.build("dial", args("number" to "أحمد")) }
    }
}
