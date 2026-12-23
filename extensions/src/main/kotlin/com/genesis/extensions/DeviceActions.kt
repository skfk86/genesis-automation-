package com.genesis.extensions

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * What one official Android action does, without Android classes (so it can be tested): an
 * Intent (action, data, extras), or a direct system call the app makes itself (torch, volume,
 * Do Not Disturb). The app turns it into the real call.
 */
sealed interface DeviceAction {
    data class Intent(
        val action: String,
        val data: String? = null,
        val extras: Map<String, Any> = emptyMap(),
        val pkg: String? = null,
        /** Arabic line for the chat: what was done. */
        val done: String,
    ) : DeviceAction
    data class Torch(val on: Boolean) : DeviceAction
    data class Volume(val stream: String, val percent: Int) : DeviceAction
    data class DoNotDisturb(val on: Boolean) : DeviceAction
    /** Opens an installed app by the name the owner used ("الماسنجر", "تلغرام"), from its launcher icon. */
    data class OpenApp(val name: String) : DeviceAction
    /** Battery, charging, network and free storage, read from Android (nothing opens). */
    object Status : DeviceAction
    /** The owner's calendar events from [from] to [to] (local times), read from Android's calendar. [label] is Arabic ("بكرة"). */
    data class ReadCalendar(val from: LocalDateTime, val to: LocalDateTime, val label: String) : DeviceAction
}

/**
 * The phone's official abilities as tools: alarms, timers, calendar, maps, calls, SMS, links,
 * YouTube, settings panels, torch, volume and Do Not Disturb. They need no screen control, so
 * the agent tries them before [PhoneAgent]. Every one that could reach another person (call, SMS)
 * only OPENS the screen with everything filled in: the owner presses call or send.
 */
object DeviceActions {

    const val SOURCE = ToolLoop.BUILT_IN

    // Android constant values (copied, so this file needs no Android classes).
    private const val SET_ALARM = "android.intent.action.SET_ALARM"
    private const val SET_TIMER = "android.intent.action.SET_TIMER"
    private const val SHOW_ALARMS = "android.intent.action.SHOW_ALARMS"
    private const val VIEW = "android.intent.action.VIEW"
    private const val INSERT = "android.intent.action.INSERT"
    private const val DIAL = "android.intent.action.DIAL"
    private const val SENDTO = "android.intent.action.SENDTO"

    class Problem(message: String) : Exception(message)

    /** Builds the action for [tool]; throws [Problem] with a short English reason for the model. */
    fun build(tool: String, a: JsonObject, now: LocalDateTime = LocalDateTime.now(), zone: ZoneId = ZoneId.systemDefault()): DeviceAction {
        fun s(k: String) = a[k]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        fun i(k: String) = a[k]?.jsonPrimitive?.intOrNull ?: a[k]?.jsonPrimitive?.contentOrNull?.trim()?.toIntOrNull()
        return when (tool) {
            "set_alarm" -> {
                val h = i("hour") ?: throw Problem("hour missing")
                val m = i("minute") ?: 0
                if (h !in 0..23 || m !in 0..59) throw Problem("hour 0-23 and minute 0-59 (24-hour clock)")
                val days = s("days").split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }
                val extras = buildMap<String, Any> {
                    put("android.intent.extra.alarm.HOUR", h); put("android.intent.extra.alarm.MINUTES", m)
                    put("android.intent.extra.alarm.SKIP_UI", true)
                    s("label").takeIf { it.isNotEmpty() }?.let { put("android.intent.extra.alarm.MESSAGE", it.take(60)) }
                    if (days.isNotEmpty()) put("android.intent.extra.alarm.DAYS", ArrayList(days))
                }
                DeviceAction.Intent(SET_ALARM, extras = extras, done = "ضبطتُ منبهاً الساعة ${"%02d:%02d".format(h, m)}" +
                    (if (days.isNotEmpty()) " (يتكرر)" else "") + s("label").let { if (it.isEmpty()) "" else " باسم «$it»" })
            }
            "set_timer" -> {
                val sec = i("seconds") ?: throw Problem("seconds missing")
                if (sec !in 1..86_400) throw Problem("seconds 1-86400")
                val extras = buildMap<String, Any> {
                    put("android.intent.extra.alarm.LENGTH", sec); put("android.intent.extra.alarm.SKIP_UI", true)
                    s("label").takeIf { it.isNotEmpty() }?.let { put("android.intent.extra.alarm.MESSAGE", it.take(60)) }
                }
                DeviceAction.Intent(SET_TIMER, extras = extras, done = "شغّلتُ مؤقتاً لمدة ${duration(sec)}")
            }
            "show_alarms" -> DeviceAction.Intent(SHOW_ALARMS, done = "فتحتُ قائمة المنبهات")
            "add_calendar_event" -> {
                val title = s("title").ifEmpty { throw Problem("title missing") }
                val start = parseTime(s("start"), now) ?: throw Problem("start must be ISO local time like 2026-12-20T18:30")
                val end = parseTime(s("end"), now) ?: start.plusHours(1)
                val extras = buildMap<String, Any> {
                    put("title", title.take(120))
                    put("beginTime", start.atZone(zone).toInstant().toEpochMilli())
                    put("endTime", end.atZone(zone).toInstant().toEpochMilli())
                    s("location").takeIf { it.isNotEmpty() }?.let { put("eventLocation", it.take(120)) }
                }
                DeviceAction.Intent(INSERT, data = "content://com.android.calendar/events", extras = extras,
                    done = "فتحتُ التقويم بحدث «$title» جاهز؛ اضغط «حفظ» لتثبيته")
            }
            "navigate" -> {
                val to = s("destination").ifEmpty { throw Problem("destination missing") }
                val mode = when (s("mode").lowercase()) { "walk", "walking" -> "w"; "bike", "bicycle" -> "b"; else -> "d" }
                DeviceAction.Intent(VIEW, data = "google.navigation:q=${enc(to)}&mode=$mode", pkg = "com.google.android.apps.maps",
                    done = "بدأتُ الملاحة إلى «$to» في خرائط جوجل")
            }
            "show_on_map" -> {
                val q = s("query").ifEmpty { throw Problem("query missing") }
                DeviceAction.Intent(VIEW, data = "geo:0,0?q=${enc(q)}", done = "فتحتُ الخريطة على «$q»")
            }
            "dial" -> {
                val n = phone(s("number"))
                DeviceAction.Intent(DIAL, data = "tel:$n", done = "فتحتُ الاتصال بالرقم $n؛ اضغط زر الاتصال لتبدأ المكالمة")
            }
            "compose_sms" -> {
                val n = phone(s("number"))
                DeviceAction.Intent(SENDTO, data = "smsto:$n", extras = mapOf("sms_body" to s("text").take(600)),
                    done = "جهّزتُ رسالة نصية إلى $n؛ اضغط «إرسال» إن أردت")
            }
            "open_link" -> {
                val url = s("url")
                if (!url.startsWith("https://") && !url.startsWith("http://")) throw Problem("only http(s) links")
                DeviceAction.Intent(VIEW, data = url, done = "فتحتُ الرابط")
            }
            "youtube" -> {
                val q = s("query").ifEmpty { throw Problem("query missing") }
                DeviceAction.Intent(VIEW, data = "https://www.youtube.com/results?search_query=${enc(q)}", pkg = "com.google.android.youtube",
                    done = "فتحتُ يوتيوب على نتائج «$q»")
            }
            "open_settings" -> {
                val (action, label) = PANELS[s("panel").lowercase()] ?: throw Problem("panel must be one of ${PANELS.keys}")
                DeviceAction.Intent(action, done = "فتحتُ $label")
            }
            "flashlight" -> DeviceAction.Torch(a["on"]?.jsonPrimitive?.booleanOrNull ?: true)
            "set_volume" -> {
                val p = i("percent") ?: throw Problem("percent missing")
                val stream = s("stream").lowercase().ifEmpty { "media" }
                if (stream !in setOf("media", "ring", "alarm", "notification")) throw Problem("stream: media, ring, alarm or notification")
                DeviceAction.Volume(stream, p.coerceIn(0, 100))
            }
            "do_not_disturb" -> DeviceAction.DoNotDisturb(a["on"]?.jsonPrimitive?.booleanOrNull ?: true)
            "open_app" -> DeviceAction.OpenApp(s("name").ifEmpty { throw Problem("name missing") }.take(60))
            "device_status" -> DeviceAction.Status
            "read_calendar" -> {
                val today = now.toLocalDate()
                val day = when (val d = s("day").lowercase()) {
                    "", "today", "اليوم", "النهارده" -> today
                    "tomorrow", "بكرة", "بكره", "غدا", "غداً" -> today.plusDays(1)
                    "yesterday", "امس", "أمس" -> today.minusDays(1)
                    else -> runCatching { java.time.LocalDate.parse(d.take(10)) }.getOrNull()
                        ?: throw Problem("day must be today, tomorrow or a date like 2026-12-21")
                }
                val days = (i("days") ?: 1).coerceIn(1, 14)
                val label = when {
                    days > 1 -> "من ${day.dayOfMonth}/${day.monthValue} لمدة $days أيام"
                    day == today -> "اليوم"
                    day == today.plusDays(1) -> "بكرة"
                    day == today.minusDays(1) -> "أمس"
                    else -> "يوم ${day.dayOfMonth}/${day.monthValue}"
                }
                DeviceAction.ReadCalendar(day.atStartOfDay(), day.plusDays(days.toLong()).atStartOfDay(), label)
            }
            else -> throw Problem("unknown device tool $tool")
        }
    }

    private val PANELS = mapOf(
        "wifi" to ("android.settings.panel.action.WIFI" to "لوحة الواي فاي"),
        "internet" to ("android.settings.panel.action.INTERNET_CONNECTIVITY" to "لوحة الإنترنت"),
        "bluetooth" to ("android.settings.BLUETOOTH_SETTINGS" to "إعدادات البلوتوث"),
        "volume" to ("android.settings.panel.action.VOLUME" to "لوحة الصوت"),
        "nfc" to ("android.settings.panel.action.NFC" to "لوحة NFC"),
        "display" to ("android.settings.DISPLAY_SETTINGS" to "إعدادات الشاشة (السطوع والوضع الليلي)"),
        "battery" to ("android.intent.action.POWER_USAGE_SUMMARY" to "إعدادات البطارية"),
        "location" to ("android.settings.LOCATION_SOURCE_SETTINGS" to "إعدادات الموقع"),
        "sound" to ("android.settings.SOUND_SETTINGS" to "إعدادات الصوت"),
        "airplane" to ("android.settings.AIRPLANE_MODE_SETTINGS" to "إعدادات وضع الطيران"),
        "data" to ("android.settings.DATA_ROAMING_SETTINGS" to "إعدادات بيانات الجوال"),
        "hotspot" to ("android.settings.WIRELESS_SETTINGS" to "إعدادات الشبكات ونقطة الاتصال"),
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun phone(raw: String): String {
        val n = raw.replace(Regex("[\\s\\-()]"), "").map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else c }.joinToString("")
        if (!Regex("^\\+?\\d{3,15}$").matches(n)) throw Problem("number must be digits (use the contact's number; ask the owner if unknown)")
        return n
    }

    private fun duration(sec: Int): String = buildString {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        if (h > 0) append("$h ساعة ")
        if (m > 0) append("$m دقيقة ")
        if (s > 0 && h == 0) append("$s ثانية")
    }.trim()

    private fun parseTime(s: String, now: LocalDateTime): LocalDateTime? {
        if (s.isBlank()) return null
        return try { LocalDateTime.parse(s.removeSuffix("Z").take(19)) } catch (_: DateTimeParseException) {
            Regex("^(\\d{1,2}):(\\d{2})$").find(s)?.let { m ->
                now.withHour(m.groupValues[1].toInt()).withMinute(m.groupValues[2].toInt()).withSecond(0).withNano(0)
                    .let { if (it.isBefore(now)) it.plusDays(1) else it }
            }
        }
    }

    private fun spec(name: String, description: String, props: Map<String, Pair<String, String>>, required: List<String> = emptyList()) = ToolSpec(
        name = name, description = description, needsApproval = false, source = SOURCE,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { props.forEach { (k, v) -> putJsonObject(k) { put("type", v.first); put("description", v.second) } } }
            putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
        },
    )

    /** The tools, in the order the model should prefer them. */
    val SPECS: List<ToolSpec> = listOf(
        spec("open_app", "Open an installed app by its name, in Arabic or English (Messenger, Telegram, Facebook, the camera, the calculator…). " +
            "Official Android launch: no screen control and no accessibility service needed. Use it whenever the owner only wants an app opened; " +
            "use operate_phone only when something must be done inside the app.",
            mapOf("name" to ("string" to "The app's name as the owner said it")), listOf("name")),
        spec("device_status", "Read the phone's battery level (%), whether it is charging, the network (Wi-Fi or mobile data) and free storage. " +
            "Use it for «البطارية كم», «الشحن كم», «فاضل كم مساحة»; never open settings or drive the screen for this.", emptyMap()),
        spec("read_calendar", "Read the owner's calendar events (title, time, place) for a day or a few days, without opening any app. " +
            "Use it for «عندي شنو بكرة», «مواعيدي اليوم», «الأسبوع ده عندي شنو». Never open the calendar app to read it.",
            mapOf("day" to ("string" to "today, tomorrow, or a date like 2026-12-21"), "days" to ("integer" to "How many days from that day, 1-14 (default 1)"))),
        spec("set_alarm", "Set an alarm in the phone's clock (official Android action, no screen control).",
            mapOf("hour" to ("integer" to "0-23"), "minute" to ("integer" to "0-59"), "label" to ("string" to "Optional name"),
                "days" to ("string" to "Optional repeat days, comma list 1=Sunday..7=Saturday")), listOf("hour")),
        spec("set_timer", "Start a countdown timer.", mapOf("seconds" to ("integer" to "Length in seconds"), "label" to ("string" to "Optional name")), listOf("seconds")),
        spec("show_alarms", "Open the list of alarms (to review or delete one by hand).", emptyMap()),
        spec("add_calendar_event", "Open the calendar with a new event filled in (the owner taps save).",
            mapOf("title" to ("string" to "Event title"), "start" to ("string" to "Local start time ISO, e.g. 2026-12-20T18:30"),
                "end" to ("string" to "Optional end time ISO"), "location" to ("string" to "Optional place")), listOf("title", "start")),
        spec("navigate", "Start turn-by-turn navigation in Google Maps.", mapOf("destination" to ("string" to "Place or address"), "mode" to ("string" to "drive | walk | bike")), listOf("destination")),
        spec("show_on_map", "Show a place or search (e.g. 'pharmacies near me') on the map.", mapOf("query" to ("string" to "What to show")), listOf("query")),
        spec("youtube", "Open the YouTube app on a search page. When the owner wants a video found, picked or shown («اعرض لي أحسن فيديو», «لقيني شرح»), " +
            "use find_videos instead and answer with the best one; use this only to open YouTube itself.", mapOf("query" to ("string" to "What to search")), listOf("query")),
        spec("open_link", "Open a web link in the browser or its app.", mapOf("url" to ("string" to "https link")), listOf("url")),
        spec("dial", "Open the phone dialer with a number filled in (the owner presses call).", mapOf("number" to ("string" to "Phone number")), listOf("number")),
        spec("compose_sms", "Open an SMS ready to send (the owner presses send).", mapOf("number" to ("string" to "Phone number"), "text" to ("string" to "Message")), listOf("number", "text")),
        spec("open_settings", "Open a system settings panel where the owner can switch it: wifi, internet, bluetooth, volume, nfc, display (brightness, dark mode), battery, location, sound, airplane, data, hotspot.",
            mapOf("panel" to ("string" to "Panel name")), listOf("panel")),
        spec("flashlight", "Turn the flashlight on or off.", mapOf("on" to ("boolean" to "true = on")), listOf("on")),
        spec("set_volume", "Set a volume level.", mapOf("stream" to ("string" to "media | ring | alarm | notification"), "percent" to ("integer" to "0-100")), listOf("percent")),
        spec("do_not_disturb", "Turn Do Not Disturb (silent mode) on or off.", mapOf("on" to ("boolean" to "true = on")), listOf("on")),
    )

    val NAMES: Set<String> = SPECS.map { it.name }.toSet()
}
