package com.genesis.app.agent

import android.content.Context
import android.content.Intent
import com.genesis.app.service.GenesisAccessibilityService
import com.genesis.automation.ui.ActionRisk
import com.genesis.automation.ui.AppEntry
import com.genesis.automation.ui.OpResult
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.UiOp
import com.genesis.extensions.PhoneAgent
import com.genesis.extensions.PlanStep
import com.genesis.extensions.PhoneHost
import com.genesis.extensions.PhoneResult
import com.genesis.extensions.Routine
import com.genesis.extensions.RoutinePlayer
import com.genesis.extensions.ToolChatModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Runs [PhoneAgent] on the real phone: the accessibility service reads and drives the screen
 * under the curtain, risky steps are asked on a card above the app, and a password step hides
 * the curtain so the person types it themselves.
 */
internal class PhoneDriver(private val context: Context) {

    /** Steps for the chat's thinking view, called from any thread. */
    interface Events {
        fun step(label: String)
        fun stepDone(ok: Boolean)
        fun thought(text: String)
        fun stopped(): Boolean
        /** The operator wrote or updated its checklist. */
        fun plan(steps: List<PlanStep>) {}
        /** A line for the request's details log. */
        fun trace(tag: String, text: String) {}
    }

    suspend fun run(goal: String, ai: ToolChatModel, ownerContext: String, events: Events): PhoneResult =
        drive(goal, events) { host -> PhoneAgent(ai).run(goal, host, ownerContext) }

    /** Replays a saved routine (no AI): risky steps still ask on screen. */
    suspend fun play(routine: Routine, events: Events): PhoneResult =
        drive(routine.goal, events) { host -> RoutinePlayer().play(routine, host) }

    private suspend fun drive(goal: String, events: Events, work: suspend (PhoneHost) -> PhoneResult): PhoneResult {
        val service = GenesisAccessibilityService.instance
            ?: return PhoneResult(false, "خدمة إمكانية الوصول لـ GENESIS متوقفة، فلا أستطيع استخدام التطبيقات. فعّلها من صفحة الإعداد ثم أعد الطلب.", 0)
        service.beginTask(title = "أشغّل هاتفك", goal = goal)
        val host = object : PhoneHost {
            override val ownPackage: String = context.packageName
            private var apps: List<AppEntry>? = null
            private var running = false

            override suspend fun snapshot(): ScreenSnapshot? = service.snapshot()
            override suspend fun perform(op: UiOp): OpResult = service.perform(op)

            override fun apps(): List<AppEntry> = apps ?: launcherApps().also { apps = it }

            override suspend fun confirm(risk: ActionRisk, what: String): Boolean = service.askOnScreen(
                title = what,
                header = "قبل أن أنفّذ · ${risk.arabic}",
                yes = "نعم، نفّذ",
                no = "لا",
                note = "لن أنفّذ هذه الخطوة قبل أن تضغط «نعم، نفّذ». بلا رد خلال دقيقتين أعتبرها «لا».",
                timeoutMs = 120_000,
            )

            override suspend fun handToUser(reason: String): Boolean = service.askOnScreen(
                title = reason,
                header = "دورك الآن",
                yes = "تم، تابع",
                no = "أوقف المهمة",
                note = "أكمل هذه الخطوة في التطبيق بنفسك ثم اضغط «تم، تابع». لا أكتب كلمات المرور ولا الرموز أبداً.",
                atTop = true,
                hideCurtain = true,
                timeoutMs = 5 * 60_000,
            )

            override fun stopped(): Boolean = service.stopSignal.stopRequested || events.stopped()

            override fun onStep(label: String, index: Int) {
                if (running) events.stepDone(true)
                running = true
                service.showProgress(label, index - 1, index)
                events.step(label)
            }

            override fun onStepDone(ok: Boolean) {
                if (!running) return
                running = false
                events.stepDone(ok)
            }

            override fun onThought(text: String) = events.thought(text)
            override fun onPlan(steps: List<PlanStep>) = events.plan(steps)
            override fun onTrace(tag: String, text: String) = events.trace(tag, text)
            override suspend fun screenshot(): ByteArray? =
                if (com.genesis.app.ui.Prefs.screenVision(context)) service.screenshotJpeg() else null
            private val notes by lazy { AppNoteStore.all(context).groupBy({ it.about }, { it.text }) }
            override fun learned(pkg: String): List<String> = notes[pkg].orEmpty()
            override fun onLearned(pkg: String, lesson: String) { AppNoteStore.add(context, lesson, pkg) }
            override suspend fun sleep(ms: Long) = delay(ms)
        }
        return try {
            withContext(Dispatchers.Default) { work(host) }
        } finally {
            withContext(NonCancellable) { service.endTask() }
        }
    }

    private fun launcherApps(): List<AppEntry> = runCatching {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
    }.getOrDefault(emptyList())
}
