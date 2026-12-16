package com.genesis.app.agent

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.genesis.app.ai.AiModel
import com.genesis.app.ai.AiException
import com.genesis.app.ai.ClaudeModel
import com.genesis.app.ai.GroqModel
import com.genesis.app.engine.Engine
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService
import com.genesis.app.ui.MainActivity
import com.genesis.automation.ui.AgentCommand
import com.genesis.automation.ui.ChatScreenReader
import com.genesis.automation.ui.CommandParser
import com.genesis.automation.ui.Direction
import com.genesis.automation.ui.RunReport
import com.genesis.automation.ui.RunResult
import com.genesis.automation.ui.Step
import com.genesis.automation.ui.UiTask
import com.genesis.automation.ui.WhatsAppRecipes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

enum class StepState { PENDING, RUNNING, DONE, FAILED }

class StepLine(val label: String) {
    var state by mutableStateOf(StepState.PENDING)
}

enum class Status { THINKING, WORKING, DONE, NEEDS_YOU, FAILED, STOPPED }

/** One bubble in the conversation with the agent. */
class ChatItem(val id: Long, val fromUser: Boolean, text: String, status: Status? = null) {
    var text by mutableStateOf(text)
    var status by mutableStateOf(status)
    var progress by mutableStateOf(0f)
    val steps = mutableStateListOf<StepLine>()
    /** Offer a shortcut to the setup screen (for example when the accessibility service is off). */
    var offerSetup by mutableStateOf(false)
}

/**
 * The agent: turns what the user typed into an engine task, runs it, and reports back in plain
 * Arabic. Understanding is offline first (CommandParser); the AI model, if the user added a key,
 * is only a fallback. The AI never acts on its own.
 */
class Agent(private val appContext: Context) {

    val items = mutableStateListOf<ChatItem>()
    var busy by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private val secrets = SecretStore(appContext)
    private var nextId = 1L

    /** The user's AI (BYOK): Groq if its key is saved, else Claude, else none (offline parser only). */
    private fun model(): AiModel? =
        secrets.get(SecretStore.GROQ_KEY)?.let { GroqModel(it) }
            ?: secrets.get(SecretStore.CLAUDE_KEY)?.let { ClaudeModel(it) }

    fun submit(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        busy = true
        items += ChatItem(nextId++, fromUser = true, text = text)
        val reply = ChatItem(nextId++, fromUser = false, text = "أفهم طلبك…", status = Status.THINKING)
        items += reply
        scope.launch {
            try {
                handle(text, reply)
            } catch (e: Exception) {
                reply.text = "حدث خطأ غير متوقع، ولم أرسل شيئاً. (${e.javaClass.simpleName})"
                reply.status = Status.FAILED
            } finally {
                busy = false
            }
        }
    }

    private suspend fun handle(text: String, reply: ChatItem) {
        var command = CommandParser.parse(text)
        if (command == AgentCommand.Unknown) {
            val ai = model()
            if (ai != null) {
                reply.text = "أفهم طلبك بالذكاء الاصطناعي…"
                command = runCatching { ai.understand(text) }.getOrElse {
                    val why = (it as? AiException)?.userMessage ?: "تعذّر الاتصال بالذكاء الاصطناعي (${it.javaClass.simpleName})."
                    reply.text = "$why\nجرّب صيغة مثل: أرسل لأحمد: مرحبا"
                    reply.status = Status.FAILED
                    return
                }
            }
        }
        if (command == AgentCommand.Unknown) {
            reply.text = "لم أفهم الطلب بشكل مؤكد. جرّب مثلاً:\n• أرسل لأحمد: سأتأخر ربع ساعة\n• اقرأ محادثة أحمد\n• افتح واتساب"
            reply.status = Status.NEEDS_YOU
            return
        }
        val pkg = whatsAppPackage()
        if (pkg == null) {
            reply.text = "واتساب غير مثبّت على هذا الهاتف."
            reply.status = Status.FAILED
            return
        }
        if (GenesisAccessibilityService.instance == null) {
            reply.text = "أحتاج تفعيل «خدمة تسهيل الاستخدام» لأعمل داخل واتساب. اضغط «الإعداد» وسأرشدك."
            reply.status = Status.NEEDS_YOU
            reply.offerSetup = true
            return
        }
        when (command) {
            is AgentCommand.SendMessage -> send(command, pkg, reply)
            is AgentCommand.ReadChat -> read(command, pkg, reply)
            AgentCommand.OpenWhatsApp -> open(pkg, reply)
            AgentCommand.Unknown -> Unit
        }
    }

    private suspend fun send(c: AgentCommand.SendMessage, pkg: String, reply: ChatItem) {
        val task = WhatsAppRecipes.sendMessage("wa-send-${System.currentTimeMillis()}", c.contact, c.message,
            effectKey = "wa:send:${System.currentTimeMillis()}", pkg = pkg)
        reply.text = "أرسل لـ ${c.contact}: «${c.message}»"
        val r = runTask(task, reply)
        reply.text = when (r.result) {
            RunResult.SUCCESS -> "تم. أرسلتُ لـ ${c.contact}: «${c.message}» وتأكدت أنها ظهرت في المحادثة."
            RunResult.REJECTED_BY_USER -> "لم أرسل شيئاً، كما طلبت."
            RunResult.STOPPED -> "أوقفتُ المهمة. لم يُرسل شيء."
            RunResult.NEEDS_USER -> "لم أستطع التأكد هل أُرسلت الرسالة، ولن أعيد الإرسال حتى لا تتكرر. افتح محادثة ${c.contact} وتحقق."
            RunResult.FAILED -> failureText(r, c.contact)
        }
        finish(r, reply)
    }

    private suspend fun read(c: AgentCommand.ReadChat, pkg: String, reply: ChatItem) {
        val task = WhatsAppRecipes.openChat("wa-read-${System.currentTimeMillis()}", c.contact, pkg)
        reply.text = "أقرأ محادثة ${c.contact}…"
        val r = runTask(task, reply, bringBack = false)
        if (r.result != RunResult.SUCCESS) {
            reply.text = if (r.result == RunResult.STOPPED) "أوقفتُ المهمة." else failureText(r, c.contact)
            finish(r, reply)
            return
        }
        val snap = GenesisAccessibilityService.instance?.snapshot()
        bringBack()
        val messages = snap?.let { ChatScreenReader(WhatsAppRecipes.profile(pkg)).read(it).messages }.orEmpty()
        if (messages.isEmpty()) {
            reply.text = "فتحتُ محادثة ${c.contact} لكن لم أجد رسائل ظاهرة على الشاشة."
            reply.status = Status.DONE
            return
        }
        val ai = model()
        reply.text = if (ai != null) {
            runCatching { ai.summarize(c.contact, messages) }.getOrElse { lastMessages(c.contact, messages) }
        } else lastMessages(c.contact, messages)
        reply.status = Status.DONE
    }

    private suspend fun open(pkg: String, reply: ChatItem) {
        val task = UiTask("wa-open-${System.currentTimeMillis()}", "whatsapp: open", setOf(pkg), listOf(Step.Launch(pkg, WhatsAppRecipes.STEP_OPEN)))
        val r = runTask(task, reply, bringBack = false)
        reply.text = if (r.result == RunResult.SUCCESS) "فتحتُ واتساب." else "لم يفتح واتساب."
        reply.status = if (r.result == RunResult.SUCCESS) Status.DONE else Status.FAILED
    }

    private suspend fun runTask(task: UiTask, reply: ChatItem, bringBack: Boolean = true): RunReport {
        reply.status = Status.WORKING
        reply.steps.clear()
        task.steps.forEach { reply.steps += StepLine(it.label) }
        val r = Engine.run(appContext, task) { p ->
            main.post {
                reply.steps.forEachIndexed { i, s -> s.state = if (i < p.index) StepState.DONE else if (i == p.index) StepState.RUNNING else StepState.PENDING }
                reply.progress = p.index.toFloat() / p.total
            }
        }
        reply.steps.forEachIndexed { i, s ->
            s.state = when {
                r.result == RunResult.SUCCESS -> StepState.DONE
                i < r.steps.size - 1 -> StepState.DONE
                i == r.steps.size - 1 -> if (r.steps.last().outcome.name == "OK") StepState.DONE else StepState.FAILED
                else -> StepState.PENDING
            }
        }
        reply.progress = if (r.result == RunResult.SUCCESS) 1f else reply.progress
        if (bringBack) bringBack()
        return r
    }

    private fun finish(r: RunReport, reply: ChatItem) {
        reply.status = when (r.result) {
            RunResult.SUCCESS -> Status.DONE
            RunResult.REJECTED_BY_USER, RunResult.STOPPED -> Status.STOPPED
            RunResult.NEEDS_USER -> Status.NEEDS_YOU
            RunResult.FAILED -> Status.FAILED
        }
    }

    private fun failureText(r: RunReport, contact: String): String = when (r.steps.lastOrNull()?.label) {
        WhatsAppRecipes.STEP_OPEN -> "لم يفتح واتساب. تأكد أنه مثبّت ويعمل."
        WhatsAppRecipes.STEP_SEARCH -> "لم أجد زر البحث في واتساب، فتوقفت دون أن أكتب شيئاً."
        WhatsAppRecipes.STEP_TYPE_NAME -> "لم أستطع الكتابة في بحث واتساب، فتوقفت."
        WhatsAppRecipes.STEP_PICK -> "لم أجد «$contact» بشكل مؤكد في واتساب (غير موجود أو يوجد أكثر من اسم مشابه). اكتب الاسم كما هو محفوظ عندك بالضبط."
        WhatsAppRecipes.STEP_VERIFY -> "فتحتُ محادثة لكني لم أتأكد أنها مع «$contact»، فتوقفت دون أن أكتب أي شيء."
        WhatsAppRecipes.STEP_TYPE_MESSAGE -> "لم أستطع كتابة الرسالة في محادثة $contact. لم يُرسل شيء."
        else -> "لم تكتمل المهمة: ${r.summary}"
    }

    private fun lastMessages(contact: String, messages: List<com.genesis.automation.ui.ChatMessage>): String = buildString {
        appendLine("آخر الرسائل مع $contact:")
        messages.takeLast(6).forEach { m ->
            val who = when (m.direction) { Direction.INCOMING -> contact; Direction.OUTGOING -> "أنت"; Direction.UNKNOWN -> "؟" }
            appendLine("• $who: ${m.text}")
        }
    }.trim()

    private fun whatsAppPackage(): String? = listOf(WhatsAppRecipes.PACKAGE, WhatsAppRecipes.BUSINESS_PACKAGE)
        .firstOrNull { Engine.isInstalled(appContext, it) }

    private fun bringBack() {
        val i = Intent(appContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { (GenesisAccessibilityService.instance ?: appContext).startActivity(i) }
    }

    companion object {
        @Volatile private var instance: Agent? = null
        fun get(context: Context): Agent = instance ?: synchronized(this) {
            instance ?: Agent(context.applicationContext).also { instance = it }
        }
    }
}
