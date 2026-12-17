package com.genesis.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.genesis.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** What the release says about the newest APK (version.json, written by CI next to genesis.apk). */
@Serializable
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val sha256: String,
    val size: Long = 0,
    val notes: String = "",
)

/**
 * Updates GENESIS from inside the app, from the project's own GitHub release only:
 * 1) reads version.json; 2) downloads genesis.apk; 3) checks its SHA-256 against version.json
 * and deletes it if it differs; 4) hands it to Android's installer, which shows its own
 * confirmation and also refuses an APK not signed with the same key as the installed app.
 * Nothing installs without the person pressing "Install".
 */
object Updater {

    private const val BASE = "https://github.com/skfk86/genesis-automation-/releases/download/prototype/"
    private const val META = BASE + "version.json"
    private const val APK = BASE + "genesis.apk"
    private const val PREFS = "genesis_update"
    private const val CHECK_EVERY_MS = 6 * 60 * 60_000L
    private val json = Json { ignoreUnknownKeys = true }

    enum class Phase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, VERIFYING, INSTALLING, FAILED }

    var phase by mutableStateOf(Phase.IDLE)
        private set
    var available by mutableStateOf<UpdateInfo?>(null)
        private set
    /** 0..1 while downloading. */
    var progress by mutableStateOf(0f)
        private set
    var message by mutableStateOf<String?>(null)
        internal set

    /** Checks at most every few hours (app start); [force] for the "check now" button. */
    suspend fun check(context: Context, force: Boolean = false): UpdateInfo? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong("last_check", 0)
        if (!force && System.currentTimeMillis() - last < CHECK_EVERY_MS) return available
        if (phase == Phase.DOWNLOADING || phase == Phase.VERIFYING || phase == Phase.INSTALLING) return available
        phase = Phase.CHECKING
        message = null
        val info = runCatching { withContext(Dispatchers.IO) { json.decodeFromString(UpdateInfo.serializer(), get(META).decodeToString()) } }
            .getOrElse {
                phase = Phase.FAILED
                message = "تعذّر الوصول لصفحة التحديثات. تأكد من الإنترنت وحاول لاحقاً."
                return null
            }
        prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
        available = info.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        phase = if (available != null) Phase.AVAILABLE else Phase.UP_TO_DATE
        return available
    }

    /** Android's "install unknown apps" switch for GENESIS (asked once). */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionScreen(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Download, verify, install. Returns when Android's installer has been asked. */
    suspend fun downloadAndInstall(context: Context) {
        val info = available ?: return
        phase = Phase.DOWNLOADING
        progress = 0f
        message = null
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val file = File(dir, "genesis-${info.versionCode}.apk")
        val ok = runCatching { withContext(Dispatchers.IO) { download(APK, file, info.size) } }.isSuccess
        if (!ok) { fail("انقطع التنزيل. حاول مرة أخرى."); file.delete(); return }
        phase = Phase.VERIFYING
        val sha = withContext(Dispatchers.IO) { sha256(file) }
        if (!sha.equals(info.sha256, ignoreCase = true)) {
            file.delete()
            fail("الملف الذي نزل لا يطابق النسخة المنشورة، فحذفته ولم أثبّته (حماية لك). حاول مرة أخرى لاحقاً.")
            return
        }
        phase = Phase.INSTALLING
        runCatching { withContext(Dispatchers.IO) { install(context, file) } }
            .onFailure { fail("لم يبدأ التثبيت: ${it.message ?: it.javaClass.simpleName}") }
    }

    /** The installer's answer (from [UpdateResultReceiver]). */
    internal fun finished(text: String, ok: Boolean) {
        message = text
        phase = if (ok) Phase.UP_TO_DATE else if (available != null) Phase.AVAILABLE else Phase.FAILED
    }

    private fun fail(text: String) {
        phase = Phase.FAILED
        message = text
    }

    private fun open(url: String): HttpURLConnection {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true // GitHub serves release files from its download host
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "GENESIS-updater")
        return c
    }

    private fun get(url: String): ByteArray {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun download(url: String, to: File, expected: Long) {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: expected
            to.outputStream().use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                    }
                }
            }
        } finally { c.disconnect() }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("genesis.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent(context, UpdateResultReceiver::class.java).setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(context, id, intent, flags)
            session.commit(pi.intentSender)
        }
    }
}

/** Android reports the install here: first "needs the person's OK" (we show its screen), then the result. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Updater.finished("افتح GENESIS ثم اضغط «تحديث» مرة أخرى لإكمال التثبيت.", ok = false) }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.finished("تم التحديث ✓", ok = true)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.finished("ألغيتَ التثبيت. يمكنك التحديث لاحقاً.", ok = false)
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Updater.finished("لم يقبل Android التحديث فوق النسخة الحالية لأنها موقّعة بمفتاح مختلف. " +
                    "الحل الآن: احذف GENESIS ثم ثبّت النسخة الجديدة من الرابط. وبعد تفعيل «مفتاح التوقيع الثابت» لن يتكرر هذا.", ok = false)
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.finished("لا توجد مساحة كافية على الهاتف للتحديث.", ok = false)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> Updater.finished("منع الهاتف التثبيت (قد يكون Play Protect). أوقف الفحص مؤقتاً ثم حاول.", ok = false)
            else -> Updater.finished("لم يكتمل التحديث: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "سبب غير معروف"}", ok = false)
        }
    }
}
