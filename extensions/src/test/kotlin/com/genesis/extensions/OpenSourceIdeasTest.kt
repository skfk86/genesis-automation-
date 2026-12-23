package com.genesis.extensions

import com.genesis.automation.ui.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenSourceIdeasTest {
    private fun fact(id: Long, text: String, about: String? = null) = MemoryFact(id, text, about, createdAt = id)

    @Test fun wordsOfOneFamilyShareAStem() {
        val car = ArabicStem.of("سياره")
        listOf("السياره", "سيارتي", "سيارتها", "والسيارات", "سيارات").forEach { assertEquals(car, ArabicStem.of(it), it) }
        assertEquals("osman", ArabicStem.of("osman"))
        // Short names stay whole, and different people stay different.
        listOf("علي", "نهي", "احمد").forEach { assertEquals(it, ArabicStem.of(it)) }
        assertNotEquals(ArabicStem.of("سناء"), ArabicStem.of("سهام"))
    }

    @Test fun memoryIsFoundByAnotherFormOfTheWord() {
        val facts = listOf(fact(1, "سيارتي لونها أبيض"), fact(2, "أفضّل الردود القصيرة"))
        assertEquals(listOf(1L), MemoryRank.search("السيارات", facts).map { it.id })
    }

    @Test fun aNewNumberReplacesTheOldOne() {
        val facts = listOf(fact(1, "رقم سيارة أحمد ١٢٣٤"), fact(2, "رقم سيارة سناء ٩٩"))
        assertEquals(1L, MemoryUpdate.outdated("رقم سيارة احمد 5678", facts)?.id)
        assertEquals(1L, MemoryUpdate.same("رقم سيارة أحمد: 1234", facts)?.id)
        assertNull(MemoryUpdate.outdated("رقم سيارة عثمان 5", facts))
        assertNull(MemoryUpdate.outdated("أحمد يسكن في بحري", facts))
        // Two numbers: not clear which one changed, so nothing is replaced silently.
        assertNull(MemoryUpdate.outdated("دوام أحمد من 8 إلى 5", listOf(fact(3, "دوام أحمد من 9 إلى 5"))))
    }

    @Test fun factsAboutTheSameThingAreShownToTheModel() {
        val facts = listOf(fact(1, "سناء تسكن في بحري", "سناء"), fact(2, "أفضّل الردود القصيرة"))
        assertEquals(listOf(1L), MemoryUpdate.similar("سناء تسكن في أم درمان", "سناء", facts).map { it.id })
    }

    @Test fun onlyTheAppInFrontHasItsCard() {
        assertTrue("microphone" in AppCards.section("com.whatsapp", emptyList()))
        assertEquals("", AppCards.section("com.example.unknown", emptyList()))
        assertTrue("LEARNED" in AppCards.section("com.example.unknown", listOf("x")))
    }

    @Test fun codesAndRiskyTapsAreNotLearned() {
        val l = AppLearner()
        l.tapped("a", 1, "رمزك 482913", worked = false, harmless = true); l.tapped("a", 1, "متابعة", worked = true, harmless = true)
        l.tapped("a", 1, "Send", worked = false, harmless = false); l.tapped("a", 1, "Menu", worked = true, harmless = true)
        l.tapped("a", 1, "Menu", worked = false, harmless = true); l.tapped("a", 2, "Other", worked = true, harmless = true)
        assertEquals(emptyList(), l.lessons())
    }

    /** "Title" does nothing, "Open" shows the page. */
    private class Host : PhoneHost {
        override val ownPackage = "own"
        var open = false
        val learned = mutableListOf<Pair<String, String>>()
        override suspend fun snapshot() = ScreenSnapshot("com.google.android.youtube", (if (open) listOf("Page ready") else listOf("Title", "Open"))
            .mapIndexed { i, t -> UiElement(i, Role.BUTTON, text = t, bounds = Bounds(0, i * 200, 900, i * 200 + 100), clickable = true) }, 1000, 2000, 0)
        override suspend fun perform(op: UiOp): OpResult { if (op is UiOp.Tap && op.target.text == "Open") open = true; return OpResult(true) }
        override fun apps() = emptyList<AppEntry>()
        override suspend fun confirm(risk: ActionRisk, what: String) = true
        override suspend fun handToUser(reason: String) = true
        override fun stopped() = false
        override suspend fun sleep(ms: Long) = Unit
        override fun onLearned(pkg: String, lesson: String) { learned += pkg to lesson }
    }

    private class Turns(val evidence: String) : ToolChatModel {
        override val label = "test"
        val prompts = mutableListOf<String>()
        override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
            prompts += (history.last() as Msg.User).text
            fun call(n: String, vararg a: Pair<String, String>) = ModelTurn("", listOf(ToolCall("1", n, JsonObject(a.associate { it.first to JsonPrimitive(it.second) }))))
            return when (prompts.size) {
                1 -> call("tap", "text" to "Title", "risk" to "none")
                2 -> call("tap", "text" to "Open", "risk" to "none")
                else -> call("finish", "success" to "true", "summary" to "تم", "evidence" to evidence)
            }
        }
    }

    @Test fun aSeenResultTeachesWhichButtonWorks() = runTest {
        val host = Host(); val ai = Turns("Page ready")
        assertTrue(PhoneAgent(ai).run("افتح الصفحة", host).verified)
        assertEquals(1, host.learned.size)
        assertEquals("«Title» ما اشتغل، و«Open» اشتغل.", AppLearner.arabic(host.learned.single().second))
        assertTrue("ABOUT THIS APP" in ai.prompts.first())
    }

    @Test fun anUnseenResultTeachesNothing() = runTest {
        val host = Host()
        PhoneAgent(Turns("Something else")).run("افتح الصفحة", host)
        assertEquals(0, host.learned.size)
    }
}
