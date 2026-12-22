package com.genesis.extensions

import com.genesis.automation.ui.AgentCommand
import com.genesis.automation.ui.CommandParser
import com.genesis.automation.ui.Followups
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MIN = 60_000L
private const val NOW = 1_800_000_000_000L

class PeopleTest {
    private fun book(vararg p: Pair<String, Long>, worked: Boolean = true): List<Person> =
        p.fold(emptyList()) { acc, (n, ago) -> PeopleBook.note(acc, n, NOW - ago * MIN, worked) }
    private fun one(w: Who): String { assertIs<Who.One>(w); return w.person.name }

    @Test fun laHaIsTheLastWomanEvenAfterAMan() {
        val b = book("سناء" to 20, "أحمد" to 5)
        assertEquals("سناء", one(PeopleBook.resolve(b, "ها", NOW)))
        assertEquals("أحمد", one(PeopleBook.resolve(b, "ه", NOW)))
        assertTrue((PeopleBook.resolve(b, "ها", NOW) as Who.One).certain)
    }

    @Test fun sudanesePronounsAreUnderstood() {
        for (t in listOf("أرسل ليها: وصلت", "أرسل لها: وصلت", "أرسل ليهو: وصلت", "أرسل له: وصلت", "ابعت ليهم: وصلت")) {
            val c = CommandParser.parse(t)
            assertTrue(Followups.pronounIn(c) != null, "$t -> $c")
        }
        assertEquals(Gender.FEMALE, PeopleBook.genderOf(Followups.pronounIn(CommandParser.parse("أرسل ليها: وصلت"))!!))
        assertNull(Followups.pronounIn(CommandParser.parse("أرسل لهالة: وصلت")))
    }

    @Test fun twoUnclearPeopleIsAQuestion() {
        // «Rosy» says nothing about gender and is newer than سناء.
        assertIs<Who.Which>(PeopleBook.resolve(book("سناء" to 60, "Rosy" to 5), "ها", NOW))
        // Two women, both from yesterday.
        assertIs<Who.Which>(PeopleBook.resolve(book("سناء" to 1500, "سارة" to 1600), "ها", NOW))
        // Two women handled in the same request.
        assertIs<Who.Which>(PeopleBook.resolve(book("سناء" to 5, "سارة" to 5), "ها", NOW))
        // Two women today: the last one.
        assertEquals("سارة", one(PeopleBook.resolve(book("سناء" to 30, "سارة" to 5), "ها", NOW)))
        assertEquals(Who.Nobody, PeopleBook.resolve(book("أحمد" to 5), "ها", NOW))
    }

    @Test fun aPersonJustTalkedAboutComesFirst() {
        val b = book("سارة" to 5, "سناء" to 300)
        assertEquals("سناء", one(PeopleBook.resolve(b, "ها", NOW, PeopleBook.mentioned(b, listOf("سناء تعبانة الليلة")))))
        // Never handled before: understood from her name, but the send must be shown first.
        val w = PeopleBook.resolve(b, "ها", NOW, PeopleBook.mentioned(b, listOf("قابلت مريم في الجامعة")))
        assertEquals("مريم", one(w)); assertFalse((w as Who.One).certain)
        // A man named in between does not take «لها».
        assertEquals("سناء", one(PeopleBook.resolve(b, "ها", NOW, PeopleBook.mentioned(b, listOf("سناء مشت مع محمد")))))
    }

    @Test fun everydayWordsAreNotPeople() {
        val b = book("سارة" to 5, "أمل" to 9)
        assertEquals(emptyList(), PeopleBook.mentioned(b, listOf("كلام جميل وعندي أمل كبير على الله")))
        assertEquals(1, PeopleBook.mentioned(b, listOf("رسلت لسارة")).size)
    }

    @Test fun sharedFirstNameIsAQuestion() {
        val b = book("مناهل اختي" to 500, "مناهل الزين" to 400)
        assertIs<Who.Which>(PeopleBook.resolve(b, "ها", NOW, PeopleBook.mentioned(b, listOf("مناهل زعلانة"))))
    }

    @Test fun aNameThatFailedIsForgottenSoon() {
        assertEquals(Who.Nobody, PeopleBook.resolve(book("سناء" to 40, worked = false), "ها", NOW))
        assertEquals("سناء", one(PeopleBook.resolve(book("سناء" to 3, worked = false), "ها", NOW)))
    }

    @Test fun aRefusedGuessIsNotRepeated() {
        val before = book("سناء" to 300, "سارة" to 400)
        val after = PeopleBook.note(before, "سارة", NOW, worked = false)
        assertEquals("سارة", one(PeopleBook.resolve(after, "ها", NOW)))
        assertEquals("سناء", one(PeopleBook.resolve(PeopleBook.undo(after, before, listOf("سارة")), "ها", NOW)))
    }

    @Test fun relationsAreLearnedFromPlainStatements() {
        val none = { _: String -> false }
        fun s(t: String, known: (String) -> Boolean = none) = Relations.stated(t, known)?.let { it.name to it.kind.label }
        assertEquals("سناء" to "أخت", s("سناء أختي"))
        assertEquals("سناء" to "أخت", s("سناء هي أختي"))
        assertEquals("سناء" to "أخت", s("أختي اسمها سناء"))
        assertEquals("أبو محمد" to "جار", s("أبو محمد هو جاري"))
        assertEquals("عثمان" to "أخ", s("تذكر أن عثمان أخوي"))
        assertEquals("سوسو" to "بنت", s("سوسو بنتي") { it == "سوسو" })
        listOf("بحب أختي", "وين أختي", "عيد ميلاد أختي", "أنا مع أختي", "سناء أختي؟", "أرسل لأختي: مرحبا", "رقم أمي", "كلم أختي", "البيت خالي", "أمي أختي")
            .forEach { assertNull(s(it), it) }
    }

    @Test fun relationFindsThePerson() {
        var b = book("سناء" to 5, "أحمد" to 2)
        b = PeopleBook.relate(b, "سناء", Relations.of("أختي")!!)
        assertEquals(listOf("سناء"), PeopleBook.related(b, "أختي").map { it.name })
        assertEquals(2, b.size)
        b = PeopleBook.note(b, "مناهل اختي", NOW, true)
        assertEquals(2, PeopleBook.related(b, "اختي").size)
    }

    @Test fun genders() {
        mapOf("سناء" to Gender.FEMALE, "علاء" to Gender.MALE, "أسامة" to Gender.MALE, "فاطمة الزهراء" to Gender.FEMALE, "عبد الله" to Gender.MALE,
            "أبو القاسم" to Gender.MALE, "أم محمد" to Gender.FEMALE, "الوالدة" to Gender.FEMALE, "مناهل اختي" to Gender.FEMALE)
            .forEach { (n, g) -> assertEquals(g, Genders.guess(n), n) }
        listOf("قروب العيلة", "شركة النور", "Rosy", "بنك الخرطوم").forEach { assertNull(Genders.guess(it), it) }
    }

    @Test fun theOperatorsGoalNamesThePerson() {
        assertEquals("سناء" to "وصلت البيت", PeopleBook.inGoal("افتح ماسنجر وأرسل لسناء: وصلت البيت"))
        assertEquals("سناء" to "وصلت", PeopleBook.inGoal("أرسل لسناء في الماسنجر: وصلت"))
        assertNull(PeopleBook.inGoal("فعّل الوضع الليلي"))
    }

    @Test fun whatTheAiIsToldHasNoMessageText() {
        val b = PeopleBook.relate(PeopleBook.note(emptyList(), "سناء", NOW - 5 * MIN, true, "WhatsApp", "كلام خاص"), "سناء", Relations.of("أختي")!!)
        val l = PeopleBook.lines(b, "أرسل لها", NOW).single()
        assertEquals("سناء, the owner's أخت, she, WhatsApp, last 5 min ago", l)
        assertFalse("خاص" in l)
    }

    @Test fun earlierRequestsComeBack() {
        val past = listOf(PastRequest(NOW - 30 * MIN, "أرسل لسناء: الاجتماع بكرة", "DONE"), PastRequest(NOW - 9_000 * MIN, "قديم جداً", "DONE"))
        assertEquals(1, Recall.lines(past, NOW).size)
        assertTrue(Recall.lines(past, NOW, skip = setOf(past[0].request)).isEmpty())
        assertTrue(Recall.pointsBack("كمّل الطلب بتاع امبارح"))
        assertFalse(Recall.pointsBack("كم الساعة"))
        assertEquals(past[0], Recall.search("الاجتماع", past) { it.request }.single())
        assertEquals(past[0], Recall.search("سناء", past) { it.request }.single())
    }

    @Test fun onlyTheOwnersOwnWordsAreSavedWithoutAsking() {
        assertTrue(Grounded.inOwnersWords("سيارتي في الورشة", "سيارتي في الورشة لحد الخميس"))
        assertFalse(Grounded.inOwnersWords("رقم حساب أحمد الجديد 12345", "اقرأ محادثة أحمد"))
    }

    @Test fun theBookStaysSmallAndKeepsFamily() {
        var b = PeopleBook.relate(emptyList(), "سناء", Relations.of("أختي")!!)
        repeat(260) { b = PeopleBook.note(b, "شخص رقم$it", NOW + it, true) }
        assertEquals(PeopleBook.MAX, b.size)
        assertTrue(b.any { it.name == "سناء" })
    }
}
