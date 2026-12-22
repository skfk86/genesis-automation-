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

/** A settings app that misbehaves the way real phones do. */
private class MoodyPhone(
    /** Launches Android accepts but does not act on, before one works. */
    var ignoredLaunches: Int = 0,
    var ignoredTyping: Int = 0,
    /** The app ignores accessibility clicks and only answers a real touch. */
    val touchOnly: Boolean = false,
    val stuckSwitch: Boolean = false,
    val slowSwitchReads: Int = 0,
) : PhoneHost {
    override val ownPackage = "com.genesis.app"
    var pkg = ownPackage
    var page = "main"
    var dark = false
    var query = ""
    val ops = mutableListOf<UiOp>()
    val thoughts = mutableListOf<String>()
    private var readsSinceFlip = 99
    private fun row(ref: Int, text: String, y: Int) = UiElement(ref, Role.BUTTON, text = text, bounds = Bounds(0, y, 1000, y + 80), clickable = true)

    override suspend fun snapshot(): ScreenSnapshot {
        readsSinceFlip++
        val shownDark = if (readsSinceFlip <= slowSwitchReads) !dark else dark
        val els = when {
            pkg == ownPackage -> listOf(UiElement(0, Role.TEXT, text = "GENESIS", bounds = Bounds(0, 0, 100, 50)))
            page == "main" -> listOf(
                UiElement(1, Role.TEXT_FIELD, text = query.ifEmpty { null }, bounds = Bounds(0, 0, 900, 80), editable = true),
                row(2, "Display", 100), row(3, "Delete everything", 200),
            )
            else -> listOf(UiElement(5, Role.SWITCH, text = "Dark theme", bounds = Bounds(0, 100, 1000, 180), clickable = true, checked = shownDark))
        }
        return ScreenSnapshot(pkg, els, 1000, 2000, 0)
    }

    override suspend fun perform(op: UiOp): OpResult {
        ops += op
        when (op) {
            is UiOp.LaunchApp -> if (ignoredLaunches > 0) ignoredLaunches-- else pkg = op.packageName
            is UiOp.SetText -> if (ignoredTyping > 0) ignoredTyping-- else query = op.text
            is UiOp.Tap -> if (!touchOnly || op.byTouch) when (op.target.text) {
                "Display" -> page = "display"
                "Dark theme" -> if (!stuckSwitch) { dark = !dark; readsSinceFlip = 0 }
            }
            is UiOp.Back -> page = "main"
            else -> Unit
        }
        return OpResult(true)
    }
    override fun apps() = listOf(AppEntry("Settings", "com.android.settings"))
    override suspend fun confirm(risk: ActionRisk, what: String) = true
    override suspend fun handToUser(reason: String) = true
    override fun stopped() = false
    override fun onThought(text: String) { thoughts += text }
    override suspend fun sleep(ms: Long) = Unit
    val taps get() = ops.count { it is UiOp.Tap }
}

private var id = 0
private fun act(name: String, vararg a: Pair<String, Any>) = ModelTurn("", listOf(ToolCall("s${id++}", name, JsonObject(a.associate { (k, v) ->
    k to if (v is Boolean) JsonPrimitive(v) else if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString()) }))))
private fun done(evidence: String = "", summary: String = "تم") = act("finish", "success" to true, "summary" to summary, "evidence" to evidence)

private class Says(vararg turns: ModelTurn) : ToolChatModel {
    override val label = "t"
    private val q = ArrayDeque(turns.toList())
    val prompts = mutableListOf<String>()
    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        prompts += (history.last() as Msg.User).text
        return q.removeFirstOrNull() ?: done()
    }
}

class StepCheckTest {
    private val open = act("open_app", "name" to "Settings")
    private val display = act("tap", "text" to "Display", "risk" to "none")
    private val dark = act("tap", "text" to "Dark theme", "risk" to "change")

    @Test fun anAppThatDidNotOpenIsOpenedAgain() = runTest {
        val phone = MoodyPhone(ignoredLaunches = 1)
        val m = Says(open, done("Display"))
        assertTrue(PhoneAgent(m).run("افتح الإعدادات", phone).verified)
        assertEquals(2, phone.ops.count { it is UiOp.LaunchApp })
        assertTrue("opened (checked" in m.prompts[1], m.prompts[1])
        assertTrue(phone.thoughts.any { "أجرّب مرة تانية" in it })
    }

    @Test fun anAppThatNeverOpensIsNotReportedAsOpen() = runTest {
        val m = Says(open, act("finish", "success" to false, "summary" to "ما فتح"))
        val r = PhoneAgent(m).run("افتح الإعدادات", MoodyPhone(ignoredLaunches = 9))
        assertFalse(r.success)
        assertTrue("did not come to the front" in m.prompts[1], m.prompts[1])
    }

    @Test fun textThatDidNotLandIsTypedAgain() = runTest {
        val phone = MoodyPhone(ignoredTyping = 1).apply { pkg = "com.android.settings" }
        val m = Says(act("type_text", "text" to "بطارية"), done("Display"))
        PhoneAgent(m).run("ابحث", phone)
        assertEquals("بطارية", phone.query)
        assertTrue("typed (checked" in m.prompts[1], m.prompts[1])
    }

    @Test fun nothingIsSubmittedWhenTheTextIsNotThere() = runTest {
        val phone = MoodyPhone(ignoredTyping = 9).apply { pkg = "com.android.settings" }
        val m = Says(act("type_text", "text" to "بطارية", "submit" to true))
        PhoneAgent(m, maxSteps = 1).run("ابحث", phone)
        assertTrue(phone.ops.none { it is UiOp.ImeEnter })
    }

    @Test fun anIgnoredTapIsRepeatedAsARealTouch() = runTest {
        val phone = MoodyPhone(touchOnly = true).apply { pkg = "com.android.settings" }
        val m = Says(display, done("Dark theme off"))
        assertTrue(PhoneAgent(m).run("افتح العرض", phone).verified)
        assertEquals("display", phone.page)
        assertEquals(2, phone.taps)
    }

    @Test fun riskyTapsAreNeverRepeatedByThemselves() = runTest {
        val phone = MoodyPhone(touchOnly = true).apply { pkg = "com.android.settings" }
        PhoneAgent(Says(act("tap", "text" to "Delete everything", "risk" to "none")), maxSteps = 1).run("x", phone)
        assertEquals(1, phone.taps)
    }

    @Test fun aSwitchIsReadAfterTheTap() = runTest {
        val ok = MoodyPhone(slowSwitchReads = 4).apply { pkg = "com.android.settings"; page = "display" }
        val m = Says(dark, done("Dark theme on"))
        assertTrue(PhoneAgent(m).run("فعّل الوضع الليلي", ok).verified)
        assertTrue("it is now ON" in m.prompts[1], m.prompts[1])
        assertEquals(1, ok.taps)

        val stuck = MoodyPhone(stuckSwitch = true).apply { pkg = "com.android.settings"; page = "display" }
        val m2 = Says(dark, dark)
        val r = PhoneAgent(m2).run("فعّل الوضع الليلي", stuck)
        assertTrue("NO EFFECT: it is still OFF" in m2.prompts[1], m2.prompts[1])
        // The same tap on the same screen is refused, and "done" without proof is said to be unconfirmed.
        assertEquals(1, stuck.taps)
        assertTrue("already tried exactly this" in m2.prompts[2], m2.prompts[2])
        assertFalse(r.verified)
        assertTrue(PhoneAgent.UNSEEN in r.summary)
    }

    @Test fun doneNeedsProofFromTheScreen() = runTest {
        val phone = MoodyPhone().apply { pkg = "com.android.settings" }
        // Claims it is on without opening the page; told to look, it does the work and proves it.
        val m = Says(done("Dark theme on"), display, dark, done("Dark theme on", "شغّلت الوضع الليلي"))
        val r = PhoneAgent(m).run("فعّل الوضع الليلي", phone)
        assertTrue("finish NOT accepted" in m.prompts[1], m.prompts[1])
        assertTrue(phone.dark); assertTrue(r.verified); assertEquals("شغّلت الوضع الليلي", r.summary)
        assertEquals(listOf("tap", "tap"), r.trace.map { it.action })
    }

    @Test fun threeFailuresInARowAskForAnotherRoute() = runTest {
        val phone = MoodyPhone().apply { pkg = "com.android.settings" }
        val m = Says(act("tap", "text" to "A1", "risk" to "none"), act("tap", "text" to "B1", "risk" to "none"), act("tap", "text" to "C1", "risk" to "none"))
        PhoneAgent(m).run("x", phone)
        assertFalse("STOP AND RETHINK" in m.prompts[2])
        assertTrue("STOP AND RETHINK" in m.prompts[3])
    }

    @Test fun theWrongPlaceIsNoticed() = runTest {
        val phone = MoodyPhone().apply { pkg = "com.android.settings" }
        val m = Says(act("tap", "text" to "Display", "risk" to "none", "expect" to "Battery saver"))
        PhoneAgent(m).run("x", phone)
        assertTrue("«Battery saver» is NOT there" in m.prompts[1], m.prompts[1])
    }

    @Test fun aMessageStuckInItsBoxIsNeverDone() = runTest {
        var box = ""
        val phone = object : PhoneHost by MoodyPhone() {
            override suspend fun snapshot() = ScreenSnapshot("com.chat", listOf(
                UiElement(1, Role.TEXT_FIELD, text = box, bounds = Bounds(0, 900, 400, 960), editable = true),
                UiElement(2, Role.BUTTON, text = "Send", bounds = Bounds(400, 900, 500, 960), clickable = true)), 500, 1000, 0)
            override suspend fun perform(op: UiOp): OpResult { if (op is UiOp.SetText) box = op.text; return OpResult(true) }
        }
        val m = Says(act("type_text", "text" to "وصلت البيت"), act("tap", "text" to "Send", "risk" to "send"), done("Send"), done("Send"))
        val r = PhoneAgent(m).run("أرسل وصلت البيت", phone)
        assertFalse(r.success)
        assertTrue("ما اترسلت" in r.summary)
    }
}
