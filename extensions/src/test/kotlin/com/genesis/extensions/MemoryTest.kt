package com.genesis.extensions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryTest {
    @Test fun fewFactsAllGo() {
        val f = listOf(MemoryFact(1, "أحمد هو أخي"), MemoryFact(2, "أفضّل الردود القصيرة"))
        assertEquals(f, MemoryRank.relevant("أي شيء", f))
    }

    @Test fun manyFactsOnlyTheRelevant() {
        val filler = (1..60).map { MemoryFact(it.toLong(), "معلومة عامة رقم $it عن موضوع آخر تماماً لا علاقة له", createdAt = it.toLong()) }
        val target = MemoryFact(100, "رقم سيارة أحمد ١٢٣٤", about = "أحمد")
        val got = MemoryRank.relevant("وين سيارة احمد؟", filler + target)
        assertEquals(target, got.first())
        assertTrue(got.size <= 12)
        assertEquals(listOf(target), MemoryRank.search("سيارة", filler + target))
    }
}
