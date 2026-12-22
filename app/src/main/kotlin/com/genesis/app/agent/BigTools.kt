package com.genesis.app.agent

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.genesis.app.miniapp.MiniAppActivity
import com.genesis.app.miniapp.MiniAppCheck
import com.genesis.app.service.WorkService
import com.genesis.app.ui.MainActivity
import com.genesis.app.ui.Prefs
import com.genesis.app.web.WebSession
import com.genesis.automation.ui.AgentGuard
import com.genesis.extensions.BoundTool
import com.genesis.extensions.DeepResearch
import com.genesis.extensions.MiniApps
import com.genesis.extensions.ModelException
import com.genesis.extensions.PlanStep
import com.genesis.extensions.ResearchFailed
import com.genesis.extensions.ResearchListener
import com.genesis.extensions.ToolChatModel
import com.genesis.extensions.ToolLoop
import com.genesis.extensions.ToolResult
import com.genesis.extensions.ToolSpec
import com.genesis.extensions.WebAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Shows a long tool's own steps inside the answer, under the step that started it. */
internal class BigEvents(private val name: String, private val reply: ChatItem, private val isStopped: () -> Boolean, private val showPlan: (List<PlanStep>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    fun onMain(block: () -> Unit) { main.post(block) }
    fun step(label: String) {
        reply.trace.add(name, label)
        main.post { reply.steps += StepLine(label, StepKind.ACTION).apply { state = StepState.RUNNING }; reply.text = "$label…" }
    }
    fun stepDone(ok: Boolean) {
        main.post { reply.steps.lastOrNull { it.kind == StepKind.ACTION && it.state == StepState.RUNNING && it.label !in LABELS }?.state = if (ok) StepState.DONE else StepState.FAILED }
    }
    fun thought(text: String) {
        reply.trace.add("$name-thinks", text)
        main.post { reply.steps += StepLine(text, StepKind.THOUGHT).apply { state = StepState.DONE } }
    }
    fun plan(steps: List<PlanStep>) = main.post { showPlan(steps) }.let { }
    fun trace(tag: String, text: String) = reply.trace.add("$name-$tag", text)
    fun stopped() = isStopped()

    fun research() = object : ResearchListener {
        override fun onStep(label: String) = step(label)
        override fun onStepDone(ok: Boolean) = stepDone(ok)
        override fun onThought(text: String) = thought(text)
        override fun onPlan(steps: List<PlanStep>) = plan(steps)
        override fun onTrace(tag: String, text: String) = trace(tag, text)
        override fun stopped() = isStopped()
        override suspend fun sleep(ms: Long) = delay(ms)
    }

    companion object {
        /** Labels of the tool steps that these steps sit under; those close when the tool ends. */
        val LABELS = BigTools.SPECS.map(ToolLoop::stepLabel).toSet()
    }
}

/** The three long jobs: use a website, research a topic, and write a small app. */
internal class BigTools(
    private val context: Context, private val ai: ToolChatModel, private val webModel: ToolChatModel, private val reply: ChatItem,
    private val scheduled: Boolean, private val stopped: () -> Boolean, private val showPlan: (List<PlanStep>) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private fun arg(a: JsonObject, k: String) = a[k]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    private fun events(name: String) = BigEvents(name, reply, stopped, showPlan)
    private fun fail(why: String) = ToolResult("FAILED: $why", isError = true)
    private fun offer(item: MadeItem) = main.post { reply.made.removeAll { it.id == item.id }; reply.made += item }

    fun tools(): List<BoundTool> = buildList {
        if (Prefs.webTools(context)) {
            add(tool(WebAgent.BROWSE_TOOL, "أتصفح الإنترنت من أجلك") { browse(it) })
            add(tool(DeepResearch.TOOL, "أبحث بعمق وأكتب تقريراً") { research(it) })
        }
        add(tool(MiniApps.TOOL, "أعمل على تطبيقك") { miniApp(it) })
    }

    private fun tool(spec: ToolSpec, notice: String, run: suspend (JsonObject) -> ToolResult) = BoundTool(spec) { args ->
        try {
            if (arg(args, "action") == "open") run(args) else WorkService.during(context, notice) { run(args) }
        } catch (e: ModelException) { fail(e.userMessage) }
    }

    private suspend fun browse(args: JsonObject): ToolResult {
        val goal = arg(args, "goal")
        if (goal.isEmpty()) return fail("goal is empty")
        val r = WebSession.run(context, webModel, goal, arg(args, "url").ifEmpty { null }, events("web"), scheduled)
        val head = when {
            r.stopped -> "STOPPED"
            r.success && r.verified -> "DONE (seen on the page)"
            r.success -> "DONE BUT NOT CONFIRMED on the page (tell the owner plainly)"
            else -> "FAILED"
        }
        return ToolResult("$head after ${r.steps} steps:\n" + AgentGuard.asData("مواقع الإنترنت", r.summary + if (r.url.isNotEmpty()) "\nآخر صفحة: ${r.url}" else ""), isError = !r.success)
    }

    private suspend fun research(args: JsonObject): ToolResult {
        val topic = arg(args, "topic")
        if (topic.isEmpty()) return fail("topic is empty")
        val r = try {
            withContext(Dispatchers.Default) { DeepResearch(ai).run(topic, events("research").research()) }
        } catch (e: ResearchFailed) { return fail(e.message.orEmpty()) }
        val saved = SavedReport(Library.newId("r"), r.title, System.currentTimeMillis(), r.markdown, r.sources.size)
        val kept = withContext(Dispatchers.IO) { Library.save(context, saved) }
        if (kept) offer(MadeItem(MadeItem.REPORT, saved.id, saved.title))
        if (!MainActivity.visible && !scheduled) Notices.ready(context, "التقرير جاهز ✓", r.title)
        // The report's own summary section is enough for the answer; the whole of it is behind the button.
        val short = r.markdown.substringBefore("\n## المصادر").let { if (kept) it.take(1_400) else it.take(6_000) }
        return ToolResult((if (kept) "DONE: the full report («${r.title}», ${r.sources.size} sources) is saved and its button is under your answer. Answer now with the " +
            "conclusion in 3-5 short lines and say the full report is below. Do not search again.\n" else "DONE, but the phone could not save it: write the main parts in your answer.\n") +
            AgentGuard.asData("تقرير من مواقع الإنترنت", short))
    }

    private suspend fun miniApp(args: JsonObject): ToolResult {
        val name = arg(args, "name").take(40)
        val details = arg(args, "details")
        val e = events("app")
        val mine = withContext(Dispatchers.IO) { Library.apps(context) }
        if (name.isEmpty()) return fail("name is empty")
        val names = mine.joinToString("، ") { it.name }.ifEmpty { "(none)" }
        return when (arg(args, "action").lowercase()) {
            "open" -> {
                val app = MiniApps.match(name, mine) { it.name } ?: return fail("no small app named «$name». Saved apps: $names")
                offer(MadeItem(MadeItem.APP, app.id, app.name, app.icon))
                if (MainActivity.visible) withContext(Dispatchers.Main) { context.startActivity(MiniAppActivity.intent(context, app.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                ToolResult("DONE: «${app.name}» is open")
            }
            "edit" -> {
                val app = MiniApps.match(name, mine) { it.name } ?: return fail("no small app named «$name». Saved apps: $names")
                if (details.isEmpty()) return fail("details is empty: say what to change")
                e.step("أعدّل «${app.name}»")
                val html = try { build(e) { MiniApps.edit(ai, app.html, details, it) } } catch (x: MiniApps.Failed) { e.stepDone(false); return fail(x.message.orEmpty()) }
                e.stepDone(true)
                val (good, problems) = tested(html, e)
                if (problems.isNotEmpty()) return fail("the changed app showed errors, so the app was left as it was: ${problems.first().take(200)}")
                if (!withContext(Dispatchers.IO) { Library.save(context, app.copy(html = good, previous = app.html, at = System.currentTimeMillis())) }) return fail("could not save it on the phone")
                offer(MadeItem(MadeItem.APP, app.id, app.name, app.icon))
                ToolResult("DONE: «${app.name}» is changed and opens without errors; what the owner saved in it stays. Its button is under your answer, and the " +
                    "change can be undone in «مكتبتي». Say in one or two lines what changed.")
            }
            else -> {
                if (details.isEmpty()) return fail("details is empty: say everything the app must do")
                if (mine.size >= Library.MAX_APPS) return fail("the library is full (${Library.MAX_APPS} apps): the owner must delete one in «مكتبتي» first")
                val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { n -> mine.none { it.name == n } }
                e.step("أكتب التطبيق «$free»")
                val html = try { build(e) { MiniApps.create(ai, free, details, it) } } catch (x: MiniApps.Failed) { e.stepDone(false); return fail(x.message.orEmpty()) }
                e.stepDone(true)
                val (good, problems) = tested(html, e)
                val app = MiniApp(Library.newId("a"), free, arg(args, "icon").take(8), System.currentTimeMillis(), good, details.take(600))
                if (!withContext(Dispatchers.IO) { Library.save(context, app) }) return fail("could not save it on the phone")
                offer(MadeItem(MadeItem.APP, app.id, app.name, app.icon))
                if (!MainActivity.visible && !scheduled) Notices.ready(context, "تطبيقك جاهز ✓", free)
                ToolResult("DONE: the app «$free» is saved and its button is under your answer. " +
                    (if (problems.isEmpty()) "It opened in a test without errors. " else "WARNING, tell the owner: in the test it still showed this error: ${problems.first().take(200)}. ") +
                    "Say in two or three lines what it does, that it works offline and keeps its data on the phone only, and that they can ask you to change anything in it.")
            }
        }
    }

    private suspend fun build(e: BigEvents, work: suspend (ResearchListener) -> String): String = withContext(Dispatchers.Default) { work(e.research()) }

    /** Opens the app out of sight and reads its errors; repairs them once. */
    private suspend fun tested(html: String, e: BigEvents): Pair<String, List<String>> {
        e.step("أختبر أنه يفتح بلا أخطاء")
        val first = MiniAppCheck.errors(context, html)
        e.trace("check", if (first.isEmpty()) "opens without errors" else first.joinToString(" | ").take(600))
        e.stepDone(first.isEmpty())
        if (first.isEmpty()) return html to first
        e.step("أصلح الخطأ الذي ظهر")
        val fixed = try {
            build(e) { MiniApps.edit(ai, html, "أصلح هذه الأخطاء التي ظهرت عند فتحه، ولا تغيّر غيرها:\n" + first.take(4).joinToString("\n") { it.take(300) }, it) }
        } catch (x: MiniApps.Failed) { e.stepDone(false); return html to first }
        val left = MiniAppCheck.errors(context, fixed)
        e.trace("check", "after repair: " + left.joinToString(" | ").take(400).ifEmpty { "no errors" })
        e.stepDone(left.isEmpty())
        return if (left.isEmpty() || left.size < first.size) fixed to left else html to first
    }

    companion object {
        val SPECS = listOf(WebAgent.BROWSE_TOOL, DeepResearch.TOOL, MiniApps.TOOL)

        /** What the main loop needs to know: the names of the small apps, so "open my debts" finds one. */
        fun context(c: Context): String = Library.apps(c).take(20).takeIf { it.isNotEmpty() }
            ?.let { "\n\nSmall apps you made for the owner (use mini_app to open or edit them, not open_app): " + it.joinToString("; ") { a -> a.name } }.orEmpty()
    }
}
