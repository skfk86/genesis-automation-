package com.genesis.extensions

import com.genesis.automation.ui.ActionRisk
import com.genesis.automation.ui.AppEntry
import com.genesis.automation.ui.Bounds
import com.genesis.automation.ui.OpResult
import com.genesis.automation.ui.Role
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.ScreenText
import com.genesis.automation.ui.UiElement
import com.genesis.automation.ui.UiOp
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A tiny chat app: a message box and a send button; a send moves the box's text into the chat. */
private class ChatApp(private val sendWorks: Boolean = true) : PhoneHost {
    override val ownPackage = "com.genesis.app"
    var box = ""
    val messages = mutableListOf<String>()
    var sendTaps = 0
    private fun els(): List<UiElement> = messages.mapIndexed { i, m -> UiElement(i + 1, Role.TEXT, text = m, bounds = Bounds(0, 100 + i * 50, 500, 140 + i * 50)) } +
        listOf(
            UiElement(50, Role.TEXT_FIELD, text = box, bounds = Bounds(0, 900, 400, 960), editable = true, focused = true),
            UiElement(51, Role.BUTTON, description = "إرسال", bounds = Bounds(400, 900, 500, 960), clickable = true),
        )
    override suspend fun snapshot() = ScreenSnapshot("com.chat", els(), 500, 1000, 0)
    override suspend fun perform(op: UiOp): OpResult {
        when (op) {
            is UiOp.SetText -> box = op.text
            is UiOp.Tap -> if (op.target.description == "إرسال") { sendTaps++; if (sendWorks) { messages += box; box = "" } }
            else -> {}
        }
        return OpResult(true)
    }
    override fun apps() = listOf(AppEntry("Chat", "com.chat"))
    override suspend fun confirm(risk: ActionRisk, what: String) = true
    override suspend fun handToUser(reason: String) = true
    override fun stopped() = false
    override suspend fun sleep(ms: Long) = Unit
}

private var n = 0
private fun call(name: String, vararg a: Pair<String, String>) = ToolCall("o${n++}", name, JsonObject(a.associate { it.first to JsonPrimitive(it.second) }))
private class Plays(vararg turns: ModelTurn) : ToolChatModel {
    override val label = "t"
    private val q = ArrayDeque(turns.toList())
    val prompts = mutableListOf<String>()
    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        prompts += (history.last() as Msg.User).text
        return q.removeFirstOrNull() ?: ModelTurn("", listOf(call("finish", "success" to "true", "summary" to "تم")))
    }
}

class OperatorV2Test {

    @Test fun tapsByWordsAndReportsASend() = runTest {
        val app = ChatApp()
        val m = Plays(
            ModelTurn("", listOf(call("type_text", "text" to "وصلت البيت"))),
            ModelTurn("", listOf(call("tap", "text" to "إرسال", "risk" to "send"))),
        )
        PhoneAgent(m).run("أرسل: وصلت البيت", app)
        assertEquals(listOf("وصلت البيت"), app.messages)
        assertTrue(m.prompts[2].contains("sent (the message now shows in the chat)"), m.prompts[2])
    }

    @Test fun aSameMessageIsNeverSentTwice() = runTest {
        val app = ChatApp()
        val m = Plays(
            ModelTurn("", listOf(call("type_text", "text" to "تمام"))),
            ModelTurn("", listOf(call("tap", "text" to "إرسال", "risk" to "send"))),
            ModelTurn("", listOf(call("type_text", "text" to "تمام"))),
            ModelTurn("", listOf(call("tap", "text" to "إرسال", "risk" to "send"))),
        )
        PhoneAgent(m).run("أرسل تمام", app)
        assertEquals(1, app.messages.size)
        assertEquals(1, app.sendTaps)
        assertTrue(m.prompts.last().contains("send refused"))
    }

    @Test fun aSendThatDidNotLeaveTheBoxIsNotSent() = runTest {
        val app = ChatApp(sendWorks = false)
        val m = Plays(
            ModelTurn("", listOf(call("type_text", "text" to "مرحبا يا أحمد"))),
            ModelTurn("", listOf(call("tap", "text" to "إرسال", "risk" to "send"))),
        )
        PhoneAgent(m).run("أرسل مرحبا", app)
        assertTrue(m.prompts[2].contains("not_sent"))
    }

    @Test fun selectorsAndUnnamedScreens() {
        val snap = ScreenSnapshot("x", listOf(
            UiElement(1, Role.TEXT, text = "الإعدادات العامة", bounds = Bounds(0, 0, 10, 10)),
            UiElement(2, Role.BUTTON, text = "الإعدادات", bounds = Bounds(0, 20, 10, 30), clickable = true),
            UiElement(3, Role.BUTTON, resourceId = "com.x:id/send_btn", bounds = Bounds(0, 40, 10, 50), clickable = true),
        ), 100, 100, 0)
        val view = ScreenText.render(snap)
        assertEquals(2, Selectors.find(view, "الإعدادات")?.ref)
        assertEquals(1, Selectors.find(view, "الإعدادات", index = 2)?.ref)
        assertEquals(3, Selectors.find(view, "send btn")?.ref)
        val icons = ScreenSnapshot("x", (1..5).map { UiElement(it, Role.BUTTON, bounds = Bounds(0, it * 20, 10, it * 20 + 10), clickable = true) }, 100, 100, 0)
        assertTrue(ScreenText.mostlyUnnamed(ScreenText.render(icons)))
    }
}
