package com.genesis.app.agent

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.genesis.app.R
import com.genesis.app.ui.MainActivity

/**
 * GENESIS's own notifications, so work that runs while the person is away is never silent: a
 * scheduled command waiting for the phone to be unlocked, one that needs a "yes", and how it ended.
 * Tapping opens GENESIS. Nothing is shown without Android's notification permission.
 */
object Notices {
    private const val CHANNEL = "genesis_tasks"
    private const val ID_SCHEDULED = 7001

    private fun ready(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val nm = c.getSystemService(NotificationManager::class.java) ?: return false
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "مهام GENESIS", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "المهام المجدولة: متى تنتظرك، ومتى تنتهي"
            })
        }
        return true
    }

    private fun show(c: Context, title: String, text: String) {
        if (!ready(c)) return
        val open = PendingIntent.getActivity(c, 0,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // checked in ready()
        runCatching { NotificationManagerCompat.from(c).notify(ID_SCHEDULED, n) }
    }

    fun waitingForUnlock(c: Context, command: String) =
        show(c, "مهمة مجدولة تنتظر فتح القفل", "افتح قفل الهاتف لأنفّذ: «${command.take(120)}»")

    fun needsYou(c: Context, question: String) =
        show(c, "مهمة مجدولة تنتظر موافقتك", question.take(300) + "\nافتح GENESIS خلال دقيقتين للموافقة.")

    fun scheduledDone(c: Context, command: String, result: String, status: Status) {
        val title = when (status) {
            Status.DONE -> "تمت المهمة المجدولة ✓"
            Status.STOPPED -> "توقفت المهمة المجدولة"
            Status.NEEDS_YOU -> "المهمة المجدولة تحتاجك"
            else -> "لم تكتمل المهمة المجدولة"
        }
        show(c, title, "«${command.removePrefix("⏰ ").take(100)}»\n${com.genesis.extensions.RichText.plain(result).take(300)}")
    }
}
