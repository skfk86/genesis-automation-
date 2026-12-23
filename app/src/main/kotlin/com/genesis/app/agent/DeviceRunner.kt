package com.genesis.app.agent

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.time.Instant
import java.time.ZoneId
import com.genesis.extensions.DeviceAction

/**
 * Runs a [DeviceAction] with Android's official calls: an Intent to the app that owns the job
 * (clock, calendar, maps, dialer, YouTube, settings), or the system service itself (torch,
 * volume, Do Not Disturb). No screen control. Returns one line for the model and the chat.
 */
class DeviceRunner(private val c: Context) {

    /** [pkg] is the app that was asked to open, so the caller can check it really came to the front. */
    data class Outcome(val ok: Boolean, val text: String, val pkg: String? = null, val needsCalendar: Boolean = false)

    fun run(action: DeviceAction): Outcome = try {
        when (action) {
            is DeviceAction.Intent -> intent(action)
            is DeviceAction.Torch -> torch(action.on)
            is DeviceAction.Volume -> volume(action.stream, action.percent)
            is DeviceAction.DoNotDisturb -> dnd(action.on)
            is DeviceAction.OpenApp -> openApp(action.name)
            DeviceAction.Status -> status()
            is DeviceAction.ReadCalendar -> calendar(action)
        }
    } catch (e: SecurityException) {
        Outcome(false, "Android refused it (${e.message ?: "permission"}).")
    }

    private fun intent(a: DeviceAction.Intent): Outcome {
        fun build(withPkg: Boolean) = Intent(a.action).apply {
            a.data?.let { data = Uri.parse(it) }
            if (withPkg) a.pkg?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            a.extras.forEach { (k, v) ->
                when (v) {
                    is Int -> putExtra(k, v)
                    is Long -> putExtra(k, v)
                    is Boolean -> putExtra(k, v)
                    is ArrayList<*> -> putIntegerArrayListExtra(k, ArrayList(v.filterIsInstance<Int>()))
                    else -> putExtra(k, v.toString())
                }
            }
        }
        return try {
            c.startActivity(build(true)); Outcome(true, a.done)
        } catch (_: ActivityNotFoundException) {
            // The named app (Google Maps, YouTube) is missing: any app that can handle it.
            if (a.pkg == null) return Outcome(false, "No app on this phone can do this.")
            try { c.startActivity(build(false)); Outcome(true, a.done) } catch (_: ActivityNotFoundException) {
                Outcome(false, "No app on this phone can do this.")
            }
        }
    }

    private fun openApp(name: String): Outcome {
        val pm = c.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { com.genesis.automation.ui.AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
        val app = com.genesis.automation.ui.AppMatcher.find(name, apps).firstOrNull()
            ?: return Outcome(false, "No app called «$name» is installed on this phone.")
        val launch = pm.getLaunchIntentForPackage(app.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return Outcome(false, "«${app.label}» cannot be opened from outside.")
        return try {
            c.startActivity(launch)
            Outcome(true, "فتحتُ «${app.label}»", app.packageName)
        } catch (_: ActivityNotFoundException) {
            Outcome(false, "«${app.label}» did not open.")
        }
    }

    private fun status(): Outcome {
        val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val net = when {
            caps == null -> "غير متصل بالإنترنت"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "واي فاي"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "بيانات الجوال"
            else -> "متصل"
        }
        val free = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes / 1_000_000_000.0 }.getOrNull()
        return Outcome(true, buildString {
            append(if (pct in 0..100) "البطارية $pct٪" else "لم أستطع قراءة نسبة البطارية")
            if (charging) append(" وتشحن الآن")
            append(" · الشبكة: $net")
            free?.let { append(" · المساحة الفاضية: ${String.format(java.util.Locale.US, "%.1f", it)} جيجا") }
        })
    }

    private fun calendar(a: DeviceAction.ReadCalendar): Outcome {
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED)
            return Outcome(false, "NEEDS_PERMISSION: GENESIS may not read the calendar yet. A button «السماح بقراءة التقويم» is shown " +
                "under your answer: tell the owner in one line to press it, and I will read the calendar right after.", needsCalendar = true)
        val zone = ZoneId.systemDefault()
        val from = a.from.atZone(zone).toInstant().toEpochMilli()
        val to = a.to.atZone(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val cols = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION)
        val lines = mutableListOf<String>()
        c.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { cur ->
            while (cur.moveToNext() && lines.size < 30) {
                val title = cur.getString(0)?.trim().orEmpty().ifEmpty { "(بدون عنوان)" }.take(80)
                val begin = Instant.ofEpochMilli(cur.getLong(1)).atZone(zone).toLocalDateTime()
                val end = Instant.ofEpochMilli(cur.getLong(2)).atZone(zone).toLocalDateTime()
                val allDay = cur.getInt(3) == 1
                val place = cur.getString(4)?.trim().orEmpty().take(60)
                val day = if (a.to.toLocalDate().minusDays(1) != a.from.toLocalDate()) "${begin.dayOfMonth}/${begin.monthValue} " else ""
                val time = if (allDay) "طوال اليوم" else "${clock(begin.hour, begin.minute)} – ${clock(end.hour, end.minute)}"
                lines += "- $day$time: $title" + (if (place.isNotEmpty()) " ($place)" else "")
            }
        } ?: return Outcome(false, "Android did not return the calendar.")
        return Outcome(true, if (lines.isEmpty()) "لا توجد مواعيد في تقويمك ${a.label}." else "مواعيدك ${a.label} (${lines.size}):\n" + lines.joinToString("\n"))
    }

    private fun clock(h: Int, m: Int): String {
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:${String.format(java.util.Locale.US, "%02d", m)} ${if (h < 12) "صباحاً" else "مساءً"}"
    }

    private fun torch(on: Boolean): Outcome {
        val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return Outcome(false, "This phone has no flashlight.")
        cm.setTorchMode(id, on)
        return Outcome(true, if (on) "شغّلتُ الكشاف" else "أطفأتُ الكشاف")
    }

    private fun volume(stream: String, percent: Int): Outcome {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val (s, label) = when (stream) {
            "ring" -> AudioManager.STREAM_RING to "الرنين"
            "alarm" -> AudioManager.STREAM_ALARM to "المنبه"
            "notification" -> AudioManager.STREAM_NOTIFICATION to "الإشعارات"
            else -> AudioManager.STREAM_MUSIC to "الوسائط"
        }
        val max = am.getStreamMaxVolume(s)
        am.setStreamVolume(s, (max * percent + 50) / 100, AudioManager.FLAG_SHOW_UI)
        return Outcome(true, "ضبطتُ صوت $label على $percent٪")
    }

    private fun dnd(on: Boolean): Outcome {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            runCatching { c.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return Outcome(false, "GENESIS needs the «Do Not Disturb access» permission first. I opened that screen: " +
                "tell the owner to allow GENESIS there, then ask again.")
        }
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        return Outcome(true, if (on) "فعّلتُ وضع عدم الإزعاج" else "أوقفتُ وضع عدم الإزعاج")
    }
}
