package com.genesis.automation.ui

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WhatsAppRecipesTest {

    private class Harness(val app: FakeWhatsApp) {
        val clock = FakeClock()
        val approvals = mutableListOf<ApprovalRequest>()
        val progress = mutableListOf<StepProgress>()
        val runner = UiRunner(app, clock, MutableStopSignal(), ApprovalGate { approvals += it; ApprovalDecision.Approved },
            EffectLedger(InMemoryEffectStore(), clock), Pacer(clock, random = { 0.0 }), progress = { progress += it })
    }

    private fun send(contact: String, msg: String = "سأتأخر ربع ساعة") =
        WhatsAppRecipes.sendMessage("t", contact, msg, "k-$contact")

    @Test
    fun `finds the exact contact, verifies the chat and sends once`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("أحمد علي", "سارة"), lastOpen = "سارة"))
        val r = h.runner.run(send("أحمد علي"))
        assertEquals(RunResult.SUCCESS, r.result, r.summary)
        assertEquals(listOf("أحمد علي" to "سأتأخر ربع ساعة"), h.app.sent)
        assertEquals("إرسال رسالة إلى أحمد علي", h.approvals.single().title)
        // Opened fresh on the chat list, never on the conversation left open (سارة).
        assertTrue((h.app.performed.first() as UiOp.LaunchApp).fresh)
    }

    @Test
    fun `a unique partial name is accepted`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("أحمد علي", "سارة")))
        val r = h.runner.run(send("أحمد"))
        assertEquals(RunResult.SUCCESS, r.result, r.summary)
        assertEquals("أحمد علي", h.app.sent.single().first)
    }

    @Test
    fun `an ambiguous name stops before typing anything`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("أحمد علي", "أحمد سعيد")))
        val r = h.runner.run(send("أحمد"))
        assertEquals(RunResult.FAILED, r.result)
        assertTrue(h.app.sent.isEmpty())
        assertTrue(h.approvals.isEmpty())
        assertEquals(WhatsAppRecipes.STEP_PICK, r.steps.last().label)
    }

    @Test
    fun `an unknown contact stops and sends nothing`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("سارة")))
        val r = h.runner.run(send("خالد"))
        assertEquals(RunResult.FAILED, r.result)
        assertTrue(h.app.sent.isEmpty())
        assertEquals(WhatsAppRecipes.STEP_PICK, r.steps.last().label)
    }

    @Test
    fun `progress is reported for every step`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("سارة")))
        val task = send("سارة")
        h.runner.run(task)
        assertEquals(task.steps.map { it.label }, h.progress.map { it.label })
        assertTrue(h.progress.all { it.total == task.steps.size })
    }

    @Test
    fun `exact match wins over a longer name containing it`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("علي", "علي حسن")))
        val r = h.runner.run(send("علي"))
        assertEquals(RunResult.SUCCESS, r.result, r.summary)
        assertEquals("علي", h.app.sent.single().first)
    }

    @Test
    fun candidateNamesListsTheMatchingContactsOnly() {
        var ref = 0
        fun el(text: String, editable: Boolean = false) = UiElement(ref++, if (editable) Role.TEXT_FIELD else Role.TEXT, text = text, bounds = Bounds(0, ref * 100, 500, ref * 100 + 80), editable = editable)
        val screen = ScreenSnapshot("com.whatsapp", listOf(
            el("أحمد", editable = true), el("أحمد علي"), el("أحمد سالم"), el("أحمد علي"), el("سارة"),
            el("قال لي أحمد إنه سيأتي غداً بعد الظهر إن شاء الله ومعه الأوراق"),
        ), 1080, 2400, 0)
        assertEquals(listOf("أحمد علي", "أحمد سالم"), WhatsAppRecipes.candidateNames(screen, "أحمد"))
    }
}
