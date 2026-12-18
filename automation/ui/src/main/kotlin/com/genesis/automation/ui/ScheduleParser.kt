package com.genesis.automation.ui

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** A command to run later: [command] is the rest of the text, without the time. */
data class ScheduledCommand(val at: ZonedDateTime, val command: String, val repeatDays: Int = 0)

/**
 * Reads a time at the START of a command, offline:
 *  - بعد 10 دقائق أرسل لأحمد: … / بعد ساعة / بعد ساعتين / بعد نص ساعة / بعد ربع ساعة
 *  - الساعة 9 مساءً أرسل … / الساعة 9:30 الصبح … / غداً الساعة 8 …
 *  - in 10 minutes send … / at 9pm send … / tomorrow at 8:15 send …
 * Only the start counts: a time inside the message ("أرسل لأحمد: سأصل بعد ساعة") is message text.
 * Without am/pm the nearest coming occurrence is taken (9 → 9:00 or 21:00, whichever is next).
 */
object ScheduleParser {

    private const val SEP = "\\s*[,،:]?\\s+"

    fun extract(raw: String, now: ZonedDateTime): ScheduledCommand? {
        val t = normalizeDigits(raw).replace(Regex("\\s+"), " ").trim()
        return recurring(t, now) ?: relative(t, now) ?: clock(t, now)
    }

    private val WEEKDAYS = mapOf(
        "سبت" to DayOfWeek.SATURDAY, "أحد" to DayOfWeek.SUNDAY, "احد" to DayOfWeek.SUNDAY,
        "اثنين" to DayOfWeek.MONDAY, "إثنين" to DayOfWeek.MONDAY, "ثلاثاء" to DayOfWeek.TUESDAY,
        "أربعاء" to DayOfWeek.WEDNESDAY, "اربعاء" to DayOfWeek.WEDNESDAY, "خميس" to DayOfWeek.THURSDAY,
        "جمعة" to DayOfWeek.FRIDAY, "جمعه" to DayOfWeek.FRIDAY,
    )

    /** "كل يوم الساعة 8 صباحاً …", "يومياً الساعة 9 …", "كل جمعة الساعة 10 …", "every day at 8am …". */
    private fun recurring(t: String, now: ZonedDateTime): ScheduledCommand? {
        Regex("^كل\\s+(?:يوم\\s+)?(?:ال)?(${WEEKDAYS.keys.joinToString("|")})$SEP(.+)$").find(t)?.let { m ->
            val day = WEEKDAYS.getValue(m.groupValues[1])
            val c = clock(m.groupValues[2], now) ?: return null
            var at = c.at.with(java.time.temporal.TemporalAdjusters.nextOrSame(day))
            if (!at.isAfter(now)) at = at.plusWeeks(1)
            return ScheduledCommand(at, c.command, repeatDays = 7)
        }
        Regex("^(?:كل\\s+يوم|يومياً|يوميا|يوميًا|every\\s+day|daily)$SEP(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val c = clock(m.groupValues[1], now) ?: return null
            return c.copy(repeatDays = 1)
        }
        return null
    }

    private fun relative(t: String, now: ZonedDateTime): ScheduledCommand? {
        Regex("^بعد\\s+(نص|نصف|ربع)\\s+ساع[ةه]$SEP(.+)$").find(t)?.let { m ->
            val minutes = if (m.groupValues[1] == "ربع") 15L else 30L
            return ScheduledCommand(now.plusMinutes(minutes), m.groupValues[2])
        }
        Regex("^بعد\\s+(ساعتين|ساعتان|دقيقتين|دقيقتان|ساع[ةه]|دقيق[ةه])$SEP(.+)$").find(t)?.let { m ->
            val d = when (m.groupValues[1]) {
                "ساعتين", "ساعتان" -> Duration.ofHours(2)
                "دقيقتين", "دقيقتان" -> Duration.ofMinutes(2)
                "ساعة", "ساعه" -> Duration.ofHours(1)
                else -> Duration.ofMinutes(1)
            }
            return ScheduledCommand(now.plus(d), m.groupValues[2])
        }
        Regex("^بعد\\s+(\\d{1,4})\\s*(دقيقة|دقيقه|دقائق|دقايق|د|ساعة|ساعه|ساعات)$SEP(.+)$").find(t)?.let { m ->
            val n = m.groupValues[1].toLong()
            val hours = m.groupValues[2].startsWith("ساع")
            return validDelay(now, if (hours) Duration.ofHours(n) else Duration.ofMinutes(n), m.groupValues[3])
        }
        Regex("^in\\s+(an?|\\d{1,4})\\s*(minutes?|mins?|hours?|hrs?|h|m)$SEP(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val hours = m.groupValues[2].lowercase().startsWith("h")
            return validDelay(now, if (hours) Duration.ofHours(n) else Duration.ofMinutes(n), m.groupValues[3])
        }
        return null
    }

    private fun validDelay(now: ZonedDateTime, d: Duration, rest: String): ScheduledCommand? =
        if (d.isZero || d > Duration.ofDays(7)) null else ScheduledCommand(now.plus(d), rest)

    private val AM = setOf("ص", "صباحا", "صباحاً", "الصبح", "الصباح", "فجرا", "فجراً", "am", "a.m.")
    private val PM = setOf("م", "مساء", "مساءً", "مساءا", "المساء", "بالليل", "الليل", "ليلا", "ليلاً", "العصر", "عصرا", "عصراً", "الظهر", "ظهرا", "ظهراً", "pm", "p.m.")

    private fun clock(t: String, now: ZonedDateTime): ScheduledCommand? {
        val ar = Regex("^(?:(غدا|غداً|غدًا|بكرة|بكره|بكرا)\\s+)?(?:على\\s+)?الساع[ةه]\\s+(\\d{1,2})(?::(\\d{2}))?(?:\\s*(صباحاً|صباحا|الصبح|الصباح|فجراً|فجرا|مساءً|مساءا|مساء|المساء|بالليل|الليل|ليلاً|ليلا|العصر|عصراً|عصرا|الظهر|ظهراً|ظهرا|ص|م)(?=[\\s,،:]))?(?:\\s+(غدا|غداً|غدًا|بكرة|بكره|بكرا))?$SEP(.+)$")
        val en = Regex("^(?:(tomorrow)\\s+)?at\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?(?:\\s+(tomorrow))?$SEP(.+)$", RegexOption.IGNORE_CASE)
        val m = ar.find(t) ?: en.find(t) ?: return null
        val g = m.groupValues
        val tomorrow = g[1].isNotEmpty() || g[5].isNotEmpty()
        var hour = g[2].toInt()
        val minute = g[3].ifEmpty { "0" }.toInt()
        if (hour > 23 || minute > 59) return null
        val suffix = g[4].lowercase()
        val half = when {
            suffix in AM -> "am"
            suffix in PM -> "pm"
            else -> ""
        }
        if (half.isNotEmpty() && (hour < 1 || hour > 12)) return null
        if (half == "pm" && hour < 12) hour += 12
        if (half == "am" && hour == 12) hour = 0
        val rest = g[6]
        val day = if (tomorrow) now.plusDays(1) else now
        fun at(h: Int) = day.with(LocalTime.of(h, minute)).truncatedTo(ChronoUnit.MINUTES)
        val chosen = when {
            tomorrow || half.isNotEmpty() || hour == 0 || hour > 12 -> at(hour)
            else -> {
                // "9" alone: 9:00 or 21:00, whichever comes first.
                val options = listOf(at(hour % 12), at(hour % 12 + 12))
                options.filter { it.isAfter(now) }.minOrNull() ?: options.min().plusDays(1)
            }
        }
        if (!chosen.isAfter(now)) return ScheduledCommand(chosen.plusDays(1), rest)
        return ScheduledCommand(chosen, rest)
    }

    /** Arabic-Indic and Persian digits to ASCII, so "٩" reads as 9. */
    fun normalizeDigits(s: String): String = buildString(s.length) {
        for (c in s) append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                else -> c
            },
        )
    }
}
