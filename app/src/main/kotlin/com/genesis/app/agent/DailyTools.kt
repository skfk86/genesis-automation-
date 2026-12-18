package com.genesis.app.agent

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.genesis.app.R
import com.genesis.app.ui.MainActivity
import com.genesis.app.ui.Prefs
import com.genesis.extensions.BoundTool
import com.genesis.extensions.DailyInfo
import com.genesis.extensions.Place
import com.genesis.extensions.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Prayer times, weather, exchange rates and adhan reminders as agent tools. The owner's city is
 * remembered the first time they name one, so "مواقيت الصلاة" works on its own afterwards.
 */
object DailyTools {

    fun tools(c: Context, info: DailyInfo = DailyInfo()): List<BoundTool> = DailyInfo.SPECS.map { spec ->
        BoundTool(spec) { args ->
            try {
                ToolResult(run(c, info, spec.name, args))
            } catch (e: DailyInfo.Problem) {
                ToolResult(e.message.orEmpty(), isError = true)
            }
        }
    }

    private suspend fun run(c: Context, info: DailyInfo, tool: String, a: JsonObject): String {
        fun s(k: String) = a[k]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val zone = ZoneId.systemDefault()
        return when (tool) {
            "prayer_times" -> {
                val date = s("date").takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: LocalDate.now(zone)
                info.prayerText(place(c, s("city")), date, zone, s("method").ifEmpty { "egyptian" })
            }
            "weather" -> info.weather(place(c, s("city")), zone)
            "exchange_rates" -> info.exchangeRates(s("base"), s("targets").split(',', '،', ' ').filter { it.isNotBlank() })
            "prayer_alerts" -> {
                val on = a["on"]?.jsonPrimitive?.booleanOrNull ?: s("on").equals("true", true)
                if (!on) { PrayerAlarms.disable(c); "DONE: adhan reminders are off." }
                else {
                    val p = place(c, s("city"))
                    PrayerAlarms.enable(c, p)
                    val next = info.nextPrayer(p, ZonedDateTime.now(zone))
                    "DONE: a notification will come at every prayer time in ${p.name}. Next: ${next.arabic} at ${next.at.toLocalTime().withSecond(0).withNano(0)}." +
                        if (!PrayerAlarms.canNotify(c)) " WARNING: notifications are not allowed for GENESIS; ask the owner to allow them." else ""
                }
            }
            else -> throw DailyInfo.Problem("unknown tool $tool")
        }
    }

    /** The named city (saved as home the first time), or the saved home city. */
    suspend fun place(c: Context, city: String): Place {
        if (city.isEmpty()) return Prefs.homeCity(c)?.let { decode(it) }
            ?: throw DailyInfo.Problem("no city: ask the owner which city they are in, then call again with it")
        val p = KNOWN[norm(city)] ?: geocode(c, city) ?: throw DailyInfo.Problem("could not find the city \"$city\"; ask the owner for a nearby bigger city")
        if (Prefs.homeCity(c) == null) Prefs.setHomeCity(c, encode(p))
        return p
    }

    @Suppress("DEPRECATION") // the listener form needs API 33; this runs off the main thread
    private suspend fun geocode(c: Context, city: String): Place? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        runCatching { Geocoder(c, Locale.forLanguageTag("ar")).getFromLocationName(city, 1)?.firstOrNull() }.getOrNull()
            ?.let { Place(city, it.latitude, it.longitude) }
    }

    fun encode(p: Place) = "${p.name}|${p.lat}|${p.lng}"
    fun decode(v: String): Place? = v.split('|').takeIf { it.size == 3 }?.let { Place(it[0], it[1].toDoubleOrNull() ?: return null, it[2].toDoubleOrNull() ?: return null) }

    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT).removePrefix("ال").replace('ة', 'ه').replace('أ', 'ا').replace('إ', 'ا')

    /** Big cities known offline (Geocoder needs Google services and the internet). */
    private val KNOWN: Map<String, Place> = listOf(
        Place("الخرطوم", 15.5007, 32.5599) to listOf("خرطوم", "khartoum"),
        Place("أم درمان", 15.6445, 32.4777) to listOf("ام درمان", "امدرمان", "omdurman"),
        Place("الخرطوم بحري", 15.6400, 32.5300) to listOf("خرطوم بحري", "بحري", "bahri"),
        Place("بورتسودان", 19.6158, 37.2164) to listOf("بورتسودان", "بورت سودان", "port sudan"),
        Place("ود مدني", 14.4012, 33.5199) to listOf("ود مدني", "مدني", "wad madani"),
        Place("كسلا", 15.4510, 36.4000) to listOf("كسلا", "kassala"),
        Place("الأبيض", 13.1843, 30.2167) to listOf("ابيض", "el obeid"),
        Place("عطبرة", 17.7022, 33.9867) to listOf("عطبره", "atbara"),
        Place("القضارف", 14.0349, 35.3834) to listOf("قضارف", "gedaref"),
        Place("القاهرة", 30.0444, 31.2357) to listOf("قاهره", "cairo"),
        Place("الرياض", 24.7136, 46.6753) to listOf("رياض", "riyadh"),
        Place("جدة", 21.4858, 39.1925) to listOf("جده", "jeddah"),
        Place("مكة", 21.3891, 39.8579) to listOf("مكه", "مكه المكرمه", "makkah", "mecca"),
        Place("دبي", 25.2048, 55.2708) to listOf("دبي", "dubai"),
        Place("الدوحة", 25.2854, 51.5310) to listOf("دوحه", "doha"),
    ).flatMap { (p, names) -> names.map { norm(it) to p } }.toMap()
}

/** A notification at every prayer time; each one arms the next. Re-armed after a reboot. */
object PrayerAlarms {
    private const val CHANNEL = "genesis_prayer"

    fun enable(c: Context, p: Place) { Prefs.setPrayerAlerts(c, DailyTools.encode(p)); armNext(c) }

    fun disable(c: Context) {
        Prefs.setPrayerAlerts(c, null)
        c.getSystemService(AlarmManager::class.java)?.cancel(pending(c, ""))
    }

    fun canNotify(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun armNext(c: Context) {
        val place = Prefs.prayerAlerts(c)?.let { DailyTools.decode(it) } ?: return
        val next = DailyInfo().nextPrayer(place, ZonedDateTime.now(ZoneId.systemDefault()))
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(c, "${next.arabic}|${place.name}")
        val at = next.at.toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun pending(c: Context, what: String): PendingIntent = PendingIntent.getBroadcast(
        c, 7301, Intent(c, PrayerAlarmReceiver::class.java).putExtra("what", what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notifyNow(c: Context, what: String) {
        if (!canNotify(c)) return
        val (prayer, city) = what.split('|').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        if (prayer.isEmpty()) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "مواقيت الصلاة", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "تنبيه عند دخول وقت كل صلاة"
            })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle("حان الآن وقت صلاة $prayer")
            .setContentText(if (city.isNotEmpty()) "حسب توقيت $city" else "")
            .setContentIntent(open).setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // checked in canNotify()
        runCatching { NotificationManagerCompat.from(c).notify(7302, n) }
    }
}

class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs.prayerAlerts(context) == null) return
        PrayerAlarms.notifyNow(context, intent.getStringExtra("what").orEmpty())
        // The next prayer is at least a few minutes away; arm it now.
        PrayerAlarms.armNext(context)
    }
}
