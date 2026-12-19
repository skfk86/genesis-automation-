package com.genesis.extensions

import com.genesis.automation.ui.ActionRisk
import com.genesis.automation.ui.AppEntry
import com.genesis.automation.ui.Bounds
import com.genesis.automation.ui.OpResult
import com.genesis.automation.ui.Role
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.UiElement
import com.genesis.automation.ui.UiOp
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private var k = 0
private fun c(name: String, vararg args: Pair<String, String>) = ToolCall("p${k++}", name, JsonObject(args.associate { it.first to JsonPrimitive(it.second) }))

/** Answers from a script and records what it was sent. */
private class Scripted(override val vision: Boolean = false, private val refuseImages: Boolean = false, vararg turns: ModelTurn) : ToolChatModel {
    override val label = "test"
    private val queue = ArrayDeque(turns.toList())
    val images = mutableListOf<ByteArray?>()
    val offered = mutableListOf<List<String>>()
    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        offered += tools.map { it.name }
        val img = (history.last() as? Msg.User)?.image
        if (img != null && refuseImages) throw ModelException("no images", "400")
        images += img
        return queue.removeFirstOrNull() ?: ModelTurn("انتهيت", emptyList())
    }
}

private class Recorder : LoopListener {
    val plans = mutableListOf<List<PlanStep>>()
    val steps = mutableListOf<String>()
    override fun onPlan(steps: List<PlanStep>) { plans += steps }
    override fun onStep(label: String, tool: ToolSpec?) { steps += label }
    override suspend fun approve(tool: ToolSpec, args: JsonObject) = true
}

private fun echo(name: String) = BoundTool(ToolSpec(name, "test tool", buildJsonObject { put("type", "object") }, needsApproval = false, source = ToolLoop.BUILT_IN)) {
    ToolResult("ok $name")
}

class PlanVisionTest {

    @Test fun parsesMarksNumbersAndArabicDigits() {
        val p = Plan.parse("1. ✓ أفتح واتساب\n2. → أبحث عن عثمان\n3. أرسل الرسالة\n\n٤- [ ] أتأكد\n✔ 5) شي تاني\n- الاجتماع الساعة 10:30")
        assertEquals(listOf("أفتح واتساب", "أبحث عن عثمان", "أرسل الرسالة", "أتأكد", "شي تاني", "الاجتماع الساعة 10:30"), p.map { it.text })
        assertEquals(listOf(PlanState.DONE, PlanState.DOING, PlanState.TODO, PlanState.TODO, PlanState.DONE, PlanState.TODO), p.map { it.state })
        assertEquals("✓ أفتح واتساب\n→ أبحث عن عثمان", Plan.render(p.take(2)))
        assertTrue(Plan.parse("   \n").isEmpty())
        assertEquals(Plan.MAX_STEPS, Plan.parse((1..20).joinToString("\n") { "خطوة $it" }).size)
    }

    @Test fun loopShowsThePlanWithoutCountingItAsAStep() = runTest {
        val model = Scripted(false, false,
            ModelTurn("أخطط", listOf(c(Plan.TOOL, "plan" to "→ أبحث\nأرسل"), c("search"))),
            ModelTurn("", listOf(c(Plan.TOOL, "plan" to "✓ أبحث\n→ أرسل"), c("send"))),
            ModelTurn("", listOf(c(Plan.TOOL, "plan" to "✓ أبحث\n✓ أرسل"))),
            ModelTurn("تم الإرسال", emptyList()),
        )
        val rec = Recorder()
        val r = ToolLoop(model, maxSteps = 4).run("ابحث وأرسل", listOf(echo("search"), echo("send")), emptyList(), rec)
        assertEquals("تم الإرسال", r.text)
        assertEquals(2, r.steps, "plan calls are not steps")
        assertEquals(listOf("search", "send"), r.toolsUsed)
        assertEquals(3, rec.plans.size)
        assertTrue(rec.plans.last().all { it.state == PlanState.DONE })
        assertTrue(Plan.TOOL in model.offered.first())
        assertEquals(2, rec.steps.size, "no step row for the plan")
    }

    @Test fun aModelThatOnlyPlansStillStops() = runTest {
        val turns = Array(30) { ModelTurn("", listOf(c(Plan.TOOL, "plan" to "→ خطوة"))) }
        val r = ToolLoop(Scripted(false, false, *turns), maxSteps = 3).run("x", listOf(echo("a")), emptyList(), Recorder())
        assertEquals(0, r.steps)
    }

    @Test fun planCanBeTurnedOff() = runTest {
        val model = Scripted(false, false, ModelTurn("جواب", emptyList()))
        ToolLoop(model, showPlan = false).run("x", listOf(echo("a")), emptyList(), Recorder())
        assertFalse(Plan.TOOL in model.offered.first())
    }

    @Test fun imagesGoOnlyToModelsThatSee() {
        val img = byteArrayOf(1, 2, 3)
        val history = listOf(Msg.User("الشاشة", img))
        val text = Json.parseToJsonElement(OpenAiCompatChat.requestBody("m", "s", history, emptyList(), 100)).jsonObject
        assertEquals("الشاشة", text["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content)
        val seen = Json.parseToJsonElement(OpenAiCompatChat.requestBody("m", "s", history, emptyList(), 100, vision = true)).jsonObject
        val parts = seen["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content.startsWith("data:image/jpeg;base64,AQID"))
        val claude = Json.parseToJsonElement(AnthropicChat.requestBody("m", "s", history, emptyList(), 100)).jsonObject
        val blocks = claude["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("image", blocks[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("AQID", blocks[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
    }

    @Test fun knowsWhichModelsSee() {
        listOf("gemini-2.5-flash", "claude-opus-5-5", "meta-llama/llama-4-scout-17b-16e-instruct", "qwen/qwen2.5-vl-72b-instruct:free",
            "google/gemma-3-27b-it:free", "openai/gpt-4o-mini").forEach { assertTrue(VisionModels.supports(it), it) }
        listOf("openai/gpt-oss-120b", "llama-3.3-70b-versatile", "deepseek-chat", "deepseek/deepseek-r1:free").forEach { assertFalse(VisionModels.supports(it), it) }
    }

    @Test fun operatorSendsTheScreenshotAndShowsItsPlan() = runTest {
        val host = OneScreen(shot = byteArrayOf(9))
        val model = Scripted(true, false,
            ModelTurn("أفتح", listOf(c("update_plan", "plan" to "→ أفتح الساعة\nأقرأ الوقت"), c("open_app", "name" to "الساعة"))),
            ModelTurn("أحتاج أشوف", listOf(c("look"))),
            ModelTurn("", listOf(c("finish", "success" to "true", "summary" to "الساعة 8"))),
        )
        val r = PhoneAgent(model).run("كم الساعة", host)
        assertTrue(r.success)
        // The picture is a fallback: none on the first turn, one after the model asked to look.
        assertNull(model.images[0])
        assertTrue(model.images.any { it?.contentEquals(byteArrayOf(9)) == true })
        assertEquals("أفتح الساعة", host.plans.single().first().text)
        assertTrue(host.traces.any { it.startsWith("vision screenshot sent") })
    }

    @Test fun operatorFallsBackToTextWhenTheModelRefusesImages() = runTest {
        val host = OneScreen(shot = byteArrayOf(9))
        val model = Scripted(true, true, ModelTurn("", listOf(c("look"))), ModelTurn("", listOf(c("finish", "success" to "true", "summary" to "تم"))))
        val r = PhoneAgent(model).run("x", host)
        assertTrue(r.success)
        assertTrue(model.images.all { it == null })
        assertEquals(1, host.shots, "no more screenshots after a refusal")
    }

    @Test fun textOnlyModelsGetNoScreenshot() = runTest {
        val host = OneScreen(shot = byteArrayOf(9))
        PhoneAgent(Scripted(false, false, ModelTurn("", listOf(c("finish", "success" to "true", "summary" to "تم"))))).run("x", host)
        assertEquals(0, host.shots)
    }
}

private class OneScreen(private val shot: ByteArray?) : PhoneHost {
    override val ownPackage = "com.genesis.app"
    val plans = mutableListOf<List<PlanStep>>()
    val traces = mutableListOf<String>()
    var shots = 0
    override suspend fun snapshot() = ScreenSnapshot("com.android.deskclock",
        listOf(UiElement(0, Role.TEXT, text = "8:00", bounds = Bounds(0, 0, 100, 100))), 1000, 2000, 0)
    override suspend fun perform(op: UiOp) = OpResult(true)
    override fun apps() = listOf(AppEntry("الساعة", "com.android.deskclock"))
    override suspend fun confirm(risk: ActionRisk, what: String) = true
    override suspend fun handToUser(reason: String) = true
    override fun stopped() = false
    override fun onPlan(steps: List<PlanStep>) { plans += steps }
    override fun onTrace(tag: String, text: String) { traces += "$tag $text" }
    override suspend fun screenshot(): ByteArray? { shots++; return shot }
    override suspend fun sleep(ms: Long) = Unit
}

class BareAnswerTest {
    private class Says(vararg turns: ModelTurn) : ToolChatModel {
        override val label = "t"
        private val q = ArrayDeque(turns.toList())
        val users = mutableListOf<String>()
        override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
            (history.last() as? Msg.User)?.let { users += it.text }
            return q.removeFirstOrNull() ?: ModelTurn("تم.", emptyList())
        }
    }
    private object Quiet : LoopListener { override suspend fun approve(tool: ToolSpec, args: JsonObject) = true }
    private val tool = BoundTool(ToolSpec("weather", "w", buildJsonObject { put("type", "object") }, needsApproval = false, source = ToolLoop.BUILT_IN)) { ToolResult("31°") }

    @Test fun aBareTamIsRetriedThenReportedHonestly() = runTest {
        val r = ToolLoop(Says(ModelTurn("تم.", emptyList()), ModelTurn("تم", emptyList()))).run("قول لي الطقس واضبط مؤقت ربع ساعة", listOf(tool), emptyList(), Quiet)
        assertEquals(ToolLoop.NOTHING_DONE, r.text)
    }

    @Test fun theRetryCanDoTheWork() = runTest {
        val m = Says(ModelTurn("تم.", emptyList()), ModelTurn("", listOf(ToolCall("w1", "weather", JsonObject(emptyMap())))), ModelTurn("الطقس 31°", emptyList()))
        val r = ToolLoop(m).run("قول لي الطقس في الخرطوم اليوم", listOf(tool), emptyList(), Quiet)
        assertEquals("الطقس 31°", r.text)
        assertEquals(1, r.steps)
    }

    @Test fun shortRequestsAndRealAnswersAreLeftAlone() {
        assertFalse(ToolLoop.bare("أهلاً بك!", "مرحبا"))
        assertFalse(ToolLoop.bare("تم", "شكراً"))
        assertTrue(ToolLoop.bare("تم.", "ابحث عن سعر الذهب وافتح الإعدادات"))
        assertFalse(ToolLoop.bare("سعر الجرام 120 ألف", "ابحث عن سعر الذهب وافتح الإعدادات"))
    }
}
