package com.genesis.app.engine

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.genesis.app.BuildConfig
import com.genesis.app.service.GenesisAccessibilityService
import com.genesis.automation.ui.EffectLedger
import com.genesis.automation.ui.EffectRecord
import com.genesis.automation.ui.EffectState
import com.genesis.automation.ui.EffectStore
import com.genesis.automation.ui.EngineClock
import com.genesis.automation.ui.Pacer
import com.genesis.automation.ui.RunReport
import com.genesis.automation.ui.RunResult
import com.genesis.automation.ui.StepProgress
import com.genesis.automation.ui.UiRunner
import com.genesis.automation.ui.UiTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

object SystemEngineClock : EngineClock {
    override fun nowMillis() = System.currentTimeMillis()
    override suspend fun sleep(millis: Long) = delay(millis)
}

/** Effect records on disk, so a crash between "tapped send" and "confirmed" can never cause a second send. */
class FileEffectStore(private val file: File) : EffectStore {
    private val serializer = ListSerializer(EffectRecord.serializer())
    private val map: LinkedHashMap<String, EffectRecord> = LinkedHashMap<String, EffectRecord>().apply {
        runCatching { Json.decodeFromString(serializer, file.readText()) }.getOrNull()?.forEach { put(it.key, it) }
    }

    @Synchronized override fun get(key: String) = map[key]

    @Synchronized override fun put(record: EffectRecord) {
        map[record.key] = record
        // Keep the file small: settled records older than a week can go (an unclear one stays until checked).
        val cutoff = record.updatedAtMillis - 7 * 24 * 60 * 60_000L
        map.values.removeAll { it.updatedAtMillis < cutoff && it.state != EffectState.UNKNOWN && it.state != EffectState.ATTEMPTED }
        while (map.size > 500) map.remove(map.keys.first())
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(Json.encodeToString(serializer, map.values.toList()))
        tmp.renameTo(file)
    }
}

@Serializable
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val genesisVersion: String,
    val appVersions: Map<String, String>,
)

@Serializable
data class ExportedReport(val device: DeviceInfo, val runs: List<RunReport>)

object Engine {

    private var pacer: Pacer? = null
    private var ledger: EffectLedger? = null
    private val runs = mutableListOf<RunReport>()

    val history: List<RunReport> get() = synchronized(runs) { runs.toList() }

    private fun ledger(context: Context): EffectLedger =
        ledger ?: EffectLedger(FileEffectStore(File(context.filesDir, "effects.json")), SystemEngineClock).also { ledger = it }

    /** Phone scenario tests only: each scenario gets the full safe-send allowance (5 per 10 minutes). */
    internal fun resetPacerForTest() { pacer = null }

    private fun pacer(): Pacer = pacer ?: Pacer(SystemEngineClock, minGapMillis = 120, jitterMillis = 80).also { pacer = it }

    /**
     * Runs a task through the accessibility service, with the curtain and stop button shown for
     * its whole duration. [onProgress] hears each step as it starts (any thread).
     */
    suspend fun run(
        context: Context,
        task: UiTask,
        autoApprove: Boolean = false,
        /** Runs while the curtain is still up (read the screen, bring GENESIS back) so WhatsApp never flashes. */
        beforeHide: suspend (RunReport) -> Unit = {},
        /** Runs once the curtain is up, before the first step (e.g. open Gmail's reply screen from its notification). */
        prelude: suspend () -> Unit = {},
        /** What the person asked, shown on the curtain. */
        goal: String? = null,
        onProgress: (StepProgress) -> Unit = {},
    ): RunReport {
        val service = GenesisAccessibilityService.instance
        val report = if (service == null) {
            val now = System.currentTimeMillis()
            RunReport(task.id, task.name, "none", now, now, RunResult.FAILED,
                "خدمة إمكانية الوصول غير مفعّلة", emptyList(), emptyList())
        } else {
            service.beginTask(autoApprove = autoApprove, goal = goal, steps = task.steps.map { it.label })
            try {
                runCatching { prelude() }
                withContext(Dispatchers.Default) {
                    UiRunner(service, SystemEngineClock, service.stopSignal, service.approvalGate, ledger(context), pacer(),
                        progress = { p -> service.showProgress(p.label, p.index, p.total); onProgress(p) }).run(task)
                }.let { it.copy(backend = it.backend + ";curtain=" + service.curtainCheck) }
                    .also { r -> runCatching { beforeHide(r) } }
            } finally {
                // Even when the request was cancelled (stop in chat), the curtain must come down.
                withContext(NonCancellable) { service.endTask() }
            }
        }
        record(context, report)
        return report
    }

    /** Adds a report produced outside the runner (for example the read-only screen test). */
    fun record(context: Context, report: RunReport) {
        synchronized(runs) { runs += report; while (runs.size > 100) runs.removeAt(0) }
        runCatching {
            val f = File(context.filesDir, "reports.jsonl")
            f.appendText(report.toJson().replace("\n", "") + "\n")
            if (f.length() > 500_000) f.writeText(f.readLines().takeLast(200).joinToString("\n", postfix = "\n"))
        }
    }

    /**
     * One budget for every send, whatever the path (screen, notification reply, email): at most 5 in
     * 10 minutes. False when it is used up.
     */
    fun reserveSend(): Boolean = pacer().tryReserveEffect()

    fun deviceInfo(context: Context): DeviceInfo {
        val pm = context.packageManager
        val apps = listOf("com.whatsapp", "com.whatsapp.w4b", "com.google.android.gm")
            .mapNotNull { pkg ->
                runCatching { pkg to (pm.getPackageInfo(pkg, 0).versionName ?: "?") }.getOrNull()
            }.toMap()
        return DeviceInfo(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, BuildConfig.VERSION_NAME, apps)
    }

    fun exportJson(context: Context): String =
        Json { prettyPrint = true; encodeDefaults = true }.encodeToString(ExportedReport.serializer(), ExportedReport(deviceInfo(context), history))

    fun isInstalled(context: Context, pkg: String): Boolean =
        try { context.packageManager.getPackageInfo(pkg, 0); true } catch (_: PackageManager.NameNotFoundException) { false }
}
