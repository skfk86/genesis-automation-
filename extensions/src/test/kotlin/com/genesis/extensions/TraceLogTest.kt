package com.genesis.extensions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TraceLogTest {

    @Test
    fun `lines carry time and tag, on one line`() {
        var t = 1_000L
        val log = TraceLog { t }
        log.add("route", "agent loop")
        t += 2_500
        log.add("model", "send_message(\n{\"to\":\"مناهل\"})")
        val lines = log.lines()
        assertEquals("+0.0s [route] agent loop", lines[0])
        assertEquals("+2.5s [model] send_message( {\"to\":\"مناهل\"})", lines[1])
    }

    @Test
    fun `keys and tokens never reach the log`() {
        val log = TraceLog { 0 }
        log.add("error", "401 for gsk_abcdefghijklmnop1234 and sk-ant-api03-XYZxyz123456 Bearer abc.def.ghijkl api_key=\"hello12345\"")
        val line = log.lines().single()
        assertFalse(line.contains("gsk_abcdef"), line)
        assertFalse(line.contains("XYZxyz"), line)
        assertFalse(line.contains("abc.def"), line)
        assertFalse(line.contains("hello12345"), line)
        assertTrue(line.contains("•••"), line)
    }

    @Test
    fun `long lines are cut and the log stops growing`() {
        val log = TraceLog { 0 }
        log.add("result", "x".repeat(2_000))
        assertTrue(log.lines().single().length < TraceLog.MAX_LINE + 40)
        repeat(TraceLog.MAX_LINES + 10) { log.add("ui", "step $it") }
        val lines = log.lines()
        assertEquals(TraceLog.MAX_LINES + 1, lines.size)
        assertTrue(lines.last().contains("11 more lines"), lines.last())
    }

    @Test
    fun `report reads as plain text`() {
        val r = TraceLog.report("2026-12-18 19:30", "0.29.0", "رد على مناهل", "DONE", "**تم** الإرسال", 4_200, listOf("+0.0s [route] x"))
        assertTrue(r.startsWith("GENESIS 0.29.0 · 2026-12-18 19:30 · 4.2s"), r)
        assertTrue(r.contains("النتيجة (DONE): تم الإرسال"), r)
        assertTrue(r.endsWith("+0.0s [route] x"), r)
    }
}
