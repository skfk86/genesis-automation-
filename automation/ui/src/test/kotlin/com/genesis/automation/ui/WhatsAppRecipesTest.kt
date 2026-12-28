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
    fun `a result tap lost while the list refilled is tapped again`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("عثمان محمد", "أحمد سعيد"), lostResultTaps = 1))
        val r = h.runner.run(send("أحمد"))
        assertEquals(RunResult.SUCCESS, r.result, r.summary)
        assertEquals(listOf("أحمد سعيد" to "سأتأخر ربع ساعة"), h.app.sent)
        assertTrue(r.steps.single { it.label == WhatsAppRecipes.STEP_PICK }.detail.contains("tapped again"))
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

    @Test
    fun candidateNamesIgnoresPreviewsAndColons() {
        var ref = 0
        val pkg = WhatsAppRecipes.PACKAGE
        val screen = ScreenSnapshot(pkg, listOf(
            UiElement(ref++, Role.TEXT_FIELD, text = "Meta", bounds = Bounds(120, 60, 1000, 180), editable = true),
            UiElement(ref++, Role.TEXT, text = "Meta AI", resourceId = "$pkg:id/conversations_row_contact_name", bounds = Bounds(200, 310, 900, 380)),
            UiElement(ref++, Role.TEXT, text = "Meta AI:", bounds = Bounds(200, 390, 900, 450)),
            UiElement(ref++, Role.TEXT, text = "من Meta AI", bounds = Bounds(200, 500, 900, 560)),
        ), 1080, 2400, 0)
        assertEquals(listOf("Meta AI"), WhatsAppRecipes.candidateNames(screen, "Meta"))
        val noIds = ScreenSnapshot(pkg, screen.elements.map { it.copy(resourceId = null) }, 1080, 2400, 0)
        assertEquals(listOf("Meta AI"), WhatsAppRecipes.candidateNames(noIds, "Meta"))
    }

    @Test
    fun `a chat whose messages mention the name is never taken for that contact`() {
        var ref = 0
        val pkg = WhatsAppRecipes.PACKAGE
        // Search results for "ميتا": no contact by that name, only a row of محمد اسماعيل whose
        // description and message preview mention it.
        val results = ScreenSnapshot(pkg, listOf(
            UiElement(ref++, Role.TEXT_FIELD, text = "ميتا", resourceId = "$pkg:id/search_input", bounds = Bounds(120, 60, 1000, 180), editable = true),
            UiElement(ref++, Role.CONTAINER, description = "محمد اسماعيل، شفت إعلان ميتا الجديد؟", bounds = Bounds(0, 300, 1080, 460), clickable = true),
            UiElement(ref++, Role.TEXT, text = "محمد اسماعيل", resourceId = "$pkg:id/conversations_row_contact_name", bounds = Bounds(200, 310, 900, 380)),
            UiElement(ref++, Role.TEXT, text = "شفت إعلان ميتا الجديد عن الذكاء الاصطناعي في واتساب؟ قل لي رأيك", bounds = Bounds(200, 390, 900, 450)),
        ), 1080, 2400, 0)
        assertEquals(null, Locator.find(results, WhatsAppRecipes.resultFor("ميتا")))
        // Inside محمد اسماعيل's chat a bubble says "ميتا": the title check must still fail.
        val chat = ScreenSnapshot(pkg, listOf(
            UiElement(ref++, Role.TEXT, text = "محمد اسماعيل", resourceId = "$pkg:id/conversation_contact_name", bounds = Bounds(200, 60, 800, 160)),
            UiElement(ref++, Role.TEXT, text = "ميتا", resourceId = "$pkg:id/message_text", bounds = Bounds(300, 900, 1040, 1000)),
        ), 1080, 2400, 0)
        assertEquals(null, Locator.find(chat, WhatsAppRecipes.conversationTitle("ميتا")))
        assertEquals("محمد اسماعيل", Locator.find(chat, WhatsAppRecipes.conversationTitle("محمد"))?.element?.text)
    }

    @Test
    fun `direct link by phone opens the chat, checks the title and sends once`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("أحمد علي", "سارة"), phones = mapOf("249912345678" to "أحمد علي")))
        val r = h.runner.run(WhatsAppRecipes.sendByPhone("t", "أحمد علي", "+249 91 234 5678", "وصلت 🚗", "k1"))
        assertEquals(RunResult.SUCCESS, r.result, r.summary)
        assertEquals(listOf("أحمد علي" to "وصلت 🚗"), h.app.sent)
    }

    @Test
    fun `direct link to the wrong person stops before typing`() = runTest {
        val h = Harness(FakeWhatsApp(listOf("أحمد علي", "سارة"), phones = mapOf("249912345678" to "سارة")))
        val r = h.runner.run(WhatsAppRecipes.sendByPhone("t", "أحمد علي", "249912345678", "سر", "k2"))
        assertEquals(RunResult.FAILED, r.result)
        assertTrue(h.app.sent.isEmpty())
    }
}
