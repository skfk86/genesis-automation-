package com.genesis.app.agent

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class ScheduledTask(
    val id: Long, val atMillis: Long, val command: String,
    /** 0 = once, 1 = every day, 7 = every week (same local time). */
    val repeatDays: Int = 0,
)

/**
 * Commands to run later ("بعد ساعة أرسل لأحمد: …"). Kept on the phone only, armed with
 * AlarmManager, re-armed after a reboot or an app update. When the time comes the command runs
 * like a typed one: the same understanding, curtain, approval setting and verification.
 */
object Scheduler {

    private const val PREFS = "genesis_schedule"
    private const val KEY = "tasks"
    private val json = Json { ignoreUnknownKeys = true }
    private val listSer = ListSerializer(ScheduledTask.serializer())

    @Synchronized
    fun all(context: Context): List<ScheduledTask> = runCatching {
        json.decodeFromString(listSer, prefs(context).getString(KEY, null) ?: return emptyList())
    }.getOrDefault(emptyList()).sortedBy { it.atMillis }

    @Synchronized
    fun add(context: Context, atMillis: Long, command: String, repeatDays: Int = 0): ScheduledTask {
        val task = ScheduledTask(System.currentTimeMillis(), atMillis, command, repeatDays)
        save(context, all(context) + task)
        arm(context, task)
        return task
    }

    @Synchronized
    fun cancel(context: Context, id: Long) {
        save(context, all(context).filterNot { it.id == id })
        alarms(context).cancel(pending(context, id))
    }

    /**
     * The task whose alarm fired, if it is still due. Nothing is removed yet: the agent may have to
     * wait for the phone to be unlocked, and Android can close GENESIS meanwhile. A retry alarm ten
     * minutes later brings it back, so a due task is never lost; [claim] removes it when it starts.
     */
    @Synchronized
    fun take(context: Context, id: Long): ScheduledTask? {
        val task = all(context).firstOrNull { it.id == id } ?: return null
        if (task.atMillis > System.currentTimeMillis() + 5_000) { arm(context, task); return null } // moved meanwhile
        arm(context, task.copy(atMillis = System.currentTimeMillis() + RETRY_MS))
        return task
    }

    /**
     * Marks a due task as started: a one-time task is removed, a repeating one moves to its next time.
     * False when it already started (two alarms raced) or was cancelled: then it must not run.
     */
    @Synchronized
    fun claim(context: Context, id: Long): Boolean {
        val list = all(context)
        val task = list.firstOrNull { it.id == id } ?: return false
        val now = System.currentTimeMillis()
        if (task.atMillis > now + 5_000) return false
        if (task.repeatDays > 0) {
            // Same local hour on the next day or week (daylight saving keeps the hour).
            var next = Instant.ofEpochMilli(task.atMillis).atZone(ZoneId.systemDefault())
            while (next.toInstant().toEpochMilli() <= now) next = next.plusDays(task.repeatDays.toLong())
            val moved = task.copy(atMillis = next.toInstant().toEpochMilli())
            save(context, list.map { if (it.id == id) moved else it })
            arm(context, moved)
        } else {
            save(context, list - task)
            alarms(context).cancel(pending(context, id))
        }
        return true
    }

    /** After a reboot or an update alarms are gone: arm them again (missed ones run now). */
    fun rearmAll(context: Context) = all(context).forEach { arm(context, it) }

    /** "🔁 يومياً · غداً الساعة 8:00 صباحاً" for a repeating task, else just the time. */
    fun describe(task: ScheduledTask): String = when (task.repeatDays) {
        1 -> "🔁 يومياً · التالي ${describe(task.atMillis)}"
        7 -> "🔁 أسبوعياً · التالي ${describe(task.atMillis)}"
        else -> describe(task.atMillis)
    }

    fun describe(atMillis: Long): String {
        val t = Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault())
        val today = java.time.LocalDate.now()
        val day = when (t.toLocalDate()) {
            today -> "اليوم"
            today.plusDays(1) -> "غداً"
            else -> t.format(DateTimeFormatter.ofPattern("d/M", Locale.ROOT))
        }
        val h = t.hour % 12
        val half = if (t.hour < 12) "صباحاً" else "مساءً"
        return "$day الساعة ${if (h == 0) 12 else h}:${"%02d".format(Locale.ROOT, t.minute)} $half"
    }

    private fun arm(context: Context, task: ScheduledTask) {
        val am = alarms(context)
        val at = maxOf(task.atMillis, System.currentTimeMillis() + 3_000)
        val pi = pending(context, task.id)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun pending(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, id.hashCode(),
        Intent(context, ScheduleAlarmReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun save(context: Context, list: List<ScheduledTask>) =
        prefs(context).edit().putString(KEY, json.encodeToString(listSer, list)).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    const val EXTRA_ID = "genesis.schedule.id"
    private const val RETRY_MS = 10 * 60_000L
}

/** The alarm for one scheduled command (explicit intent, not exported). */
class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Scheduler.EXTRA_ID, -1)
        val task = Scheduler.take(context, id) ?: return
        Agent.get(context).runScheduled(task)
    }
}

/** Re-arms scheduled commands after a reboot or an app update. */
class ScheduleBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> { Scheduler.rearmAll(context); PrayerAlarms.armNext(context) }
        }
    }
}

/** The agent can only work on an awake, unlocked screen; scheduled commands wait for it. */
object ScreenState {

    private val waiting = mutableListOf<() -> Unit>()
    private var receiver: BroadcastReceiver? = null

    fun ready(context: Context): Boolean {
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        val awake = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        return awake && !locked
    }

    /** Runs [action] (on the main thread) the next time the user unlocks the phone. */
    @Synchronized
    fun whenReady(context: Context, action: () -> Unit) {
        waiting += action
        if (receiver != null) return
        val app = context.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (!ready(app)) return
                val toRun = synchronized(this@ScreenState) {
                    val copy = waiting.toList()
                    waiting.clear()
                    receiver?.let { runCatching { app.unregisterReceiver(it) } }
                    receiver = null
                    copy
                }
                toRun.forEach { it() }
            }
        }
        receiver = r
        val filter = IntentFilter().apply { addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(r, filter)
    }
}
