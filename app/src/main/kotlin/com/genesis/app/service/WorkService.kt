package com.genesis.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.genesis.app.R
import com.genesis.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Keeps GENESIS awake while a long job (research, a website, writing an app) runs and the person is in another
 * app: without it Android freezes the app within a minute. Shows one quiet notification and ends with the job.
 */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(TITLE) ?: "أعمل على طلبك"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "عمل جارٍ", NotificationManager.IMPORTANCE_LOW).apply {
            description = "يظهر فقط أثناء مهمة طويلة مثل البحث العميق"
        })
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentTitle(title)
            .setContentText("اضغط لفتح GENESIS ومتابعة الخطوات أو إيقافها").setContentIntent(open).setOngoing(true).setProgress(0, 0, true).build()
        val started = runCatching {
            ServiceCompat.startForeground(this, ID, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.isSuccess
        running = this
        // The job may have ended before Android started this service.
        if (!started || jobs == 0) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() { if (running === this) running = null; super.onDestroy() }

    /** Android 15 ends this kind of service after its daily limit: the job itself goes on while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    companion object {
        private const val CHANNEL = "genesis_working"
        private const val ID = 7002
        private const val TITLE = "title"

        /** Both are touched on the main thread only. */
        private var jobs = 0
        private var running: WorkService? = null

        /** Runs [work] with the notification up. When Android refuses the service, the work runs all the same. */
        suspend fun <T> during(context: Context, title: String, work: suspend () -> T): T {
            withContext(Dispatchers.Main) {
                jobs++
                runCatching { context.startForegroundService(Intent(context, WorkService::class.java).putExtra(TITLE, title)) }
            }
            try { return work() } finally {
                withContext(NonCancellable + Dispatchers.Main) { if (--jobs == 0) running?.stopSelf() }
            }
        }
    }
}
