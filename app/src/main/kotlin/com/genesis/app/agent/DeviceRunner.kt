package com.genesis.app.agent

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.genesis.extensions.DeviceAction

/**
 * Runs a [DeviceAction] with Android's official calls: an Intent to the app that owns the job
 * (clock, calendar, maps, dialer, YouTube, settings), or the system service itself (torch,
 * volume, Do Not Disturb). No screen control. Returns one line for the model and the chat.
 */
class DeviceRunner(private val c: Context) {

    /** [pkg] is the app that was asked to open, so the caller can check it really came to the front. */
    data class Outcome(val ok: Boolean, val text: String, val pkg: String? = null)

    fun run(action: DeviceAction): Outcome = try {
        when (action) {
            is DeviceAction.Intent -> intent(action)
            is DeviceAction.Torch -> torch(action.on)
            is DeviceAction.Volume -> volume(action.stream, action.percent)
            is DeviceAction.DoNotDisturb -> dnd(action.on)
            is DeviceAction.OpenApp -> openApp(action.name)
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
