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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A tiny "Clock" app: home screen → alarm list with a + button → time field and Save. */
private class FakeClockHost(var confirmAnswer: Boolean = true) : PhoneHost {
    override val ownPackage = "com.genesis.app"
    var screen = "genesis"
    var typed = ""
    val alarms = mutableListOf<String>()
    val performed = mutableListOf<UiOp>()
    val confirms = mutableListOf<Pair<ActionRisk, String>>()
    var handed = 0

    private fun el(ref: Int, role: Role, text: String?, y: Int, clickable: Boolean = true, editable: Boolean = false, password: Boolean = false) =
        UiElement(ref, role, text = text, bounds = Bounds(100, y, 900, y + 100), clickable = clickable, editable = editable, password = password)

    override suspend fun snapshot(): ScreenSnapshot = when (screen) {
        "genesis" -> ScreenSnapshot(ownPackage, listOf(el(0, Role.TEXT, "GENESIS", 100, clickable = false)), 1000, 2000, 0)
        "clock" -> ScreenSnapshot("com.android.deskclock", listOf(
            el(0, Role.TEXT, "Alarms: ${alarms.joinToString().ifEmpty { "none" }}", 100, clickable = false),
            el(1, Role.BUTTON, "Add alarm", 1800),
            el(2, Role.BUTTON, "Delete all alarms", 1600),
        ), 1000, 2000, 0)
        "new" -> ScreenSnapshot("com.android.deskclock", listOf(
            el(0, Role.TEXT_FIELD, typed.ifEmpty { null }, 300, editable = true),
            el(1, Role.BUTTON, "Save", 1800),
        ), 1000, 2000, 0)
        "bank" -> ScreenSnapshot("com.example.bank", listOf(el(0, Role.BUTTON, "Transfer", 500)), 1000, 2000, 0)
        else -> ScreenSnapshot("x", emptyList(), 1000, 2000, 0)
    }

    override suspend fun perform(op: UiOp): OpResult {
        performed += op
        when (op) {
            is UiOp.LaunchApp -> screen = when (op.packageName) { "com.android.deskclock" -> "clock"; "com.example.bank" -> "bank"; else -> screen }
            is UiOp.Tap -> when (op.target.text) {
                "Add alarm" -> screen = "new"
                "Save" -> { alarms += typed; typed = ""; screen = "clock" }
                "Delete all alarms" -> alarms.clear()
            }
            is UiOp.SetText -> typed = op.text
            else -> Unit
        }
        return OpResult(true)
    }

    override fun apps() = listOf(AppEntry("الساعة", "com.android.deskclock"), AppEntry("YouTube", "com.google.android.youtube"), AppEntry("Bank", "com.example.bank"))
    override suspend fun confirm(risk: ActionRisk, what: String): Boolean { confirms += risk to what; return confirmAnswer }
    override suspend fun handToUser(reason: String): Boolean { handed++; return true }
    override fun stopped() = false
    override suspend fun sleep(ms: Long) = Unit
}

/** A model that answers from a script, and records the prompts it saw. */
private class Script(vararg turns: ModelTurn) : ToolChatModel {
    override val label = "test"
    private val queue = ArrayDeque(turns.toList())
    val prompts = mutableListOf<String>()
    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        prompts += (history.last() as Msg.User).text
        return queue.removeFirstOrNull() ?: ModelTurn("", listOf(call("finish", "success" to JsonPrimitive(false), "summary" to JsonPrimitive("out of script"))))
    }
}

private var n = 0
private fun call(name: String, vararg args: Pair<String, JsonPrimitive>) = ToolCall("c${n++}", name, JsonObject(args.toMap()))
private fun turn(text: String, name: String, vararg args: Pair<String, JsonPrimitive>) = ModelTurn(text, listOf(call(name, *args)))

class PhoneAgentTest {

    @Test fun setsAnAlarmInAnyApp() = runTest {
        val host = FakeClockHost()
        val model = Script(
            turn("أفتح الساعة", "open_app", "name" to JsonPrimitive("المنبه")),
            turn("أضيف منبهاً", "tap", "id" to JsonPrimitive(2), "risk" to JsonPrimitive("none")),
            turn("أكتب الوقت", "type_text", "id" to JsonPrimitive(1), "text" to JsonPrimitive("06:30")),
            turn("أحفظ", "tap", "id" to JsonPrimitive(2), "risk" to JsonPrimitive("change")),
            turn("", "finish", "success" to JsonPrimitive(true), "summary" to JsonPrimitive("ضبطتُ منبه 6:30"), "evidence" to JsonPrimitive("Alarms: 06:30")),
        )
        val r = PhoneAgent(model).run("اضبط منبه 6:30", host)
        assertTrue(r.success, r.summary)
        assertEquals(listOf("06:30"), host.alarms)
        assertTrue(host.confirms.isEmpty())
        // The first screen is GENESIS itself: the model is told to open an app.
        assertTrue("this is GENESIS itself" in model.prompts[0])
        assertTrue("[2] button \"Add alarm\"" in model.prompts[1], model.prompts[1])
        assertTrue("1. open_app الساعة: opened" in model.prompts[2])
    }

    @Test fun deleteAsksEvenWhenTheModelSaysNone() = runTest {
        val host = FakeClockHost(confirmAnswer = false).apply { screen = "clock"; alarms += "07:00" }
        val model = Script(turn("أحذف", "tap", "id" to JsonPrimitive(3), "risk" to JsonPrimitive("none")))
        PhoneAgent(model, maxSteps = 2).run("نظف", host)
        assertEquals(ActionRisk.DELETE, host.confirms.single().first)
        assertEquals(listOf("07:00"), host.alarms, "refused: nothing deleted")
        assertTrue(host.performed.none { it is UiOp.Tap })
        assertTrue("REFUSED" in model.prompts[1])
    }

    @Test fun bankAppsAreBlocked() = runTest {
        val host = FakeClockHost().apply { screen = "clock" }
        val model = Script(turn("", "open_app", "name" to JsonPrimitive("Bank")))
        PhoneAgent(model, maxSteps = 1).run("حول فلوس", host)
        assertTrue(host.performed.none { it is UiOp.LaunchApp })
    }

    @Test fun neverActsInsideGenesis() = runTest {
        val host = FakeClockHost()
        host.screen = "genesis"
        val model = Script(turn("", "tap", "id" to JsonPrimitive(1), "risk" to JsonPrimitive("none")))
        PhoneAgent(model, maxSteps = 1).run("x", host)
        assertTrue(host.performed.isEmpty())
    }

    @Test fun passwordsGoToTheOwner() = runTest {
        val host = object : PhoneHost by FakeClockHost() {
            override suspend fun snapshot() = ScreenSnapshot("com.example.app", listOf(
                UiElement(0, Role.TEXT_FIELD, bounds = Bounds(0, 0, 500, 100), editable = true, password = true)), 1000, 2000, 0)
        }
        val model = Script(turn("", "type_text", "id" to JsonPrimitive(1), "text" to JsonPrimitive("secret")))
        PhoneAgent(model, maxSteps = 2).run("سجل دخول", host)
        assertTrue("password field" in model.prompts[1])
        assertTrue("(password: never type here)" in model.prompts[0])
    }

    @Test fun retriesAfterRateLimit() = runTest {
        var calls = 0
        val model = object : ToolChatModel {
            override val label = "t"
            override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
                if (calls++ == 0) throw ModelException("limit", "429")
                return turn("", "finish", "success" to JsonPrimitive(true), "summary" to JsonPrimitive("ok"))
            }
        }
        assertTrue(PhoneAgent(model).run("x", FakeClockHost()).success)
    }

    @Test fun stuckScreenIsReported() = runTest {
        val host = FakeClockHost().apply { screen = "clock" }
        val model = Script(*Array(4) { turn("", "wait", "seconds" to JsonPrimitive(1)) })
        PhoneAgent(model, maxSteps = 4).run("x", host)
        assertTrue("has not changed" in model.prompts[3])
        assertFalse("has not changed" in model.prompts[1])
    }

    @Test fun aSuccessfulRunReplaysAsARoutineWithoutTheAi() = runTest {
        val model = Script(
            turn("", "open_app", "name" to JsonPrimitive("الساعة")),
            turn("", "tap", "id" to JsonPrimitive(2), "risk" to JsonPrimitive("none")),
            turn("", "tap", "id" to JsonPrimitive(9), "risk" to JsonPrimitive("none")), // a miss: not recorded
            turn("", "type_text", "id" to JsonPrimitive(1), "text" to JsonPrimitive("06:30")),
            turn("", "tap", "id" to JsonPrimitive(2), "risk" to JsonPrimitive("change")),
            turn("", "finish", "success" to JsonPrimitive(true), "summary" to JsonPrimitive("تم"), "evidence" to JsonPrimitive("06:30")),
        )
        val first = PhoneAgent(model).run("اضبط منبه 6:30", FakeClockHost())
        assertEquals(listOf("open_app", "tap", "type", "tap"), first.trace.map { it.action })
        val routine = Routine("منبه الصباح", "اضبط منبه 6:30", first.trace)

        val host = FakeClockHost()
        val replay = RoutinePlayer().play(routine, host)
        assertTrue(replay.success, replay.summary)
        assertEquals(listOf("06:30"), host.alarms)

        assertEquals(routine, Routines.match("اضبط منبه 6:30", listOf(routine)))
        assertEquals(routine, Routines.match("شغّل روتين منبه الصباح", listOf(routine)))
        assertEquals(null, Routines.match("اضبط منبه 7", listOf(routine)))
    }

    @Test fun routineStopsWhenAStepIsMissingAndStillAsksForRiskySteps() = runTest {
        val missing = Routine("x", "x", listOf(RoutineStep("open_app", app = "com.android.deskclock"), RoutineStep("tap", label = "Snooze")))
        val r = RoutinePlayer(tries = 2).play(missing, FakeClockHost())
        assertFalse(r.success)
        assertTrue("Snooze" in r.summary)

        val host = FakeClockHost(confirmAnswer = false).apply { alarms += "07:00" }
        val risky = Routine("y", "y", listOf(RoutineStep("open_app", app = "com.android.deskclock"), RoutineStep("tap", label = "Delete all alarms")))
        RoutinePlayer().play(risky, host)
        assertEquals(ActionRisk.DELETE, host.confirms.single().first)
        assertEquals(listOf("07:00"), host.alarms)
    }

    @Test fun triggersMatchTheirEventAndCoolDown() {
        val now = 10_000_000L
        val all = listOf(
            Trigger(1, TriggerEvent.NOTIFICATION, "شغّل الوضع الصامت", app = "com.whatsapp", from = "المدير"),
            Trigger(2, TriggerEvent.CHARGING, "شغّل الواي فاي"),
            Trigger(3, TriggerEvent.CHARGING, "x", lastFired = now - 1_000),
            Trigger(4, TriggerEvent.CHARGING, "y", enabled = false),
        )
        assertEquals(listOf(1L), Triggers.firing(all, TriggerEvent.NOTIFICATION, now, "com.whatsapp", "رسالة من المدير").map { it.id })
        assertTrue(Triggers.firing(all, TriggerEvent.NOTIFICATION, now, "com.whatsapp", "أحمد").isEmpty())
        assertTrue(Triggers.firing(all, TriggerEvent.NOTIFICATION, now, "org.telegram.messenger", "المدير").isEmpty())
        assertEquals(listOf(2L), Triggers.firing(all, TriggerEvent.CHARGING, now).map { it.id })
    }
}
