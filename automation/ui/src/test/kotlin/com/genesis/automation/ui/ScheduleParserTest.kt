package com.genesis.automation.ui

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScheduleParserTest {

    // Wednesday 16 Dec 2026, 20:30 local time.
    private val now = ZonedDateTime.of(2026, 12, 16, 20, 30, 0, 0, ZoneId.of("Asia/Riyadh"))
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, ZoneId.of("Asia/Riyadh"))

    @Test
    fun relativeArabic() {
        assertEquals(ScheduledCommand(now.plusMinutes(10), "أرسل لأحمد: مرحبا"), ScheduleParser.extract("بعد 10 دقائق أرسل لأحمد: مرحبا", now))
        assertEquals(ScheduledCommand(now.plusHours(1), "أرسل لأحمد: مرحبا"), ScheduleParser.extract("بعد ساعة، أرسل لأحمد: مرحبا", now))
        assertEquals(ScheduledCommand(now.plusHours(2), "ابعت لمحمد وصلت"), ScheduleParser.extract("بعد ساعتين ابعت لمحمد وصلت", now))
        assertEquals(ScheduledCommand(now.plusMinutes(30), "أرسل لأمي: أنا جاي"), ScheduleParser.extract("بعد نص ساعة أرسل لأمي: أنا جاي", now))
        assertEquals(ScheduledCommand(now.plusMinutes(5), "أرسل لأحمد: هلا"), ScheduleParser.extract("بعد ٥ دقايق أرسل لأحمد: هلا", now))
    }

    @Test
    fun clockArabic() {
        assertEquals(ScheduledCommand(at(16, 21), "أرسل لأحمد: تصبح على خير"), ScheduleParser.extract("الساعة 9 مساءً أرسل لأحمد: تصبح على خير", now))
        assertEquals(ScheduledCommand(at(17, 8, 15), "أرسل لأحمد: صباح الخير"), ScheduleParser.extract("الساعة 8:15 الصبح أرسل لأحمد: صباح الخير", now))
        assertEquals(ScheduledCommand(at(16, 21), "أرسل لأحمد: هلا"), ScheduleParser.extract("الساعة 9 أرسل لأحمد: هلا", now))
        assertEquals(ScheduledCommand(at(17, 9), "أرسل لأحمد: هلا"), ScheduleParser.extract("غداً الساعة 9 أرسل لأحمد: هلا", now))
        assertEquals(ScheduledCommand(at(17, 7), "أرسل لأحمد: هلا"), ScheduleParser.extract("الساعة 7 أرسل لأحمد: هلا", now))
        assertEquals(ScheduledCommand(at(17, 18), "أرسل لأحمد: هلا"), ScheduleParser.extract("الساعة 6 م أرسل لأحمد: هلا", now))
    }

    @Test
    fun english() {
        assertEquals(ScheduledCommand(now.plusMinutes(15), "send Ahmed: hi"), ScheduleParser.extract("in 15 minutes send Ahmed: hi", now))
        assertEquals(ScheduledCommand(at(16, 22), "send Ahmed: hi"), ScheduleParser.extract("at 10pm send Ahmed: hi", now))
        assertEquals(ScheduledCommand(at(17, 8, 30), "text Sara: morning"), ScheduleParser.extract("tomorrow at 8:30 text Sara: morning", now))
    }

    @Test
    fun aTimeInsideTheMessageIsNotASchedule() {
        assertNull(ScheduleParser.extract("أرسل لأحمد: سأصل بعد ساعة", now))
        assertNull(ScheduleParser.extract("أرسل لأحمد: الساعة 9 الاجتماع", now))
        assertNull(ScheduleParser.extract("بعد ساعة", now))
        assertNull(ScheduleParser.extract("الساعة 25 أرسل لأحمد: هلا", now))
    }

    @Test fun recurring() {
        // Wednesday 17 Dec 2025, 10:00
        val now = java.time.ZonedDateTime.of(2025, 12, 17, 10, 0, 0, 0, java.time.ZoneId.of("Africa/Khartoum"))
        val daily = ScheduleParser.extract("كل يوم الساعة 8 صباحاً /صباح", now)!!
        kotlin.test.assertEquals(1, daily.repeatDays)
        kotlin.test.assertEquals("/صباح", daily.command)
        kotlin.test.assertEquals(18, daily.at.dayOfMonth); kotlin.test.assertEquals(8, daily.at.hour)
        val d2 = ScheduleParser.extract("يومياً الساعة 9 مساءً ماذا فاتني؟", now)!!
        kotlin.test.assertEquals(17, d2.at.dayOfMonth); kotlin.test.assertEquals(21, d2.at.hour)
        val weekly = ScheduleParser.extract("كل جمعة الساعة 10 صباحاً أرسل لأمي: جمعة مباركة", now)!!
        kotlin.test.assertEquals(7, weekly.repeatDays)
        kotlin.test.assertEquals(java.time.DayOfWeek.FRIDAY, weekly.at.dayOfWeek)
        kotlin.test.assertEquals(19, weekly.at.dayOfMonth)
        kotlin.test.assertEquals("أرسل لأمي: جمعة مباركة", weekly.command)
        val wed = ScheduleParser.extract("كل يوم أربعاء الساعة 9 صباحاً ماذا فاتني؟", now)!!
        kotlin.test.assertEquals(24, wed.at.dayOfMonth)
        kotlin.test.assertEquals(0, ScheduleParser.extract("بعد ساعة أرسل لأحمد: هلا", now)!!.repeatDays)
    }
}
