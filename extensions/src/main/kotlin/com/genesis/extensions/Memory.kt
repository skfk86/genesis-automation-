package com.genesis.extensions

import com.genesis.automation.ui.normalizedForMatch
import kotlinx.serialization.Serializable

/**
 * One thing the owner asked GENESIS to remember ("أحمد هو أخي", "أفضّل الردود القصيرة").
 * [about] groups facts by person or topic, so they can be found and shown together.
 */
@Serializable
data class MemoryFact(val id: Long, val text: String, val about: String? = null, val createdAt: Long = 0, val uses: Int = 0)

object MemoryRank {
    /** Facts sent with every request while they are this short together; past it, only the relevant ones. */
    const val ALL_BELOW_CHARS = 1_500
    const val MAX_FACTS = 200

    /** The facts worth giving the model for [request]: all when few, else the best matches (then the newest). */
    fun relevant(request: String, facts: List<MemoryFact>, max: Int = 12): List<MemoryFact> {
        if (facts.sumOf { it.text.length + (it.about?.length ?: 0) } <= ALL_BELOW_CHARS) return facts
        val words = tokens(request)
        return facts
            .map { f -> f to score(words, f) }
            .sortedWith(compareByDescending<Pair<MemoryFact, Int>> { it.second }.thenByDescending { it.first.createdAt })
            .take(max)
            .filter { it.second > 0 || facts.size <= max }
            .map { it.first }
    }

    fun search(query: String, facts: List<MemoryFact>, max: Int = 8): List<MemoryFact> {
        val words = tokens(query)
        return facts.map { it to score(words, it) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(max).map { it.first }
    }

    private fun score(words: Set<String>, f: MemoryFact): Int {
        val fw = tokens(f.text + " " + (f.about ?: ""))
        var s = 0
        for (w in words) if (fw.any { it == w || (w.length >= 4 && (it.startsWith(w) || w.startsWith(it) && it.length >= 4)) }) s += 2
        if (f.about != null && words.any { tokens(f.about).contains(it) }) s += 3
        return s
    }

    /** Words worth matching: normalized, without the article "ال" and short filler words. */
    internal fun tokens(s: String): Set<String> = s.normalizedForMatch()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .map { if (it.startsWith("ال") && it.length > 4) it.drop(2) else it }
        .filter { it.length >= 3 && it !in STOP }
        .toSet()

    /** Normalized like the text (ى→ي, أ→ا); words under 3 letters are dropped anyway. */
    private val STOP = setOf("the", "and", "for", "you", "that", "this", "with", "الي", "انا", "انت", "كان", "هذا", "هذه", "التي", "الذي", "ماذا", "كيف", "اريد", "عايز", "عاوز")
}

/**
 * Learning from mistakes: a lesson is written when a task fails or the owner corrects the agent
 * ("لا، قصدي…"), and the relevant lessons go with later requests so the same mistake is not made twice.
 */
object Lessons {
    private val CORRECTION = Regex(
        "^(?:لا|لأ|لاء|مش كده|مش كدا|مو كذا|ما كذا|ما قصدت|ماقصدت|ما قصدي|قصدي|قصدت|اقصد|أقصد|غلط|خطأ|خطا|لم أقصد|مو هيك|مش هيك|no,|no |i meant|wrong)(?:[\\s،,.:!]|$)",
        RegexOption.IGNORE_CASE,
    )

    /** The owner's message corrects the agent's last answer. */
    fun isCorrection(text: String): Boolean = CORRECTION.containsMatchIn(text.trim())

    fun fromCorrection(previousRequest: String, previousAnswer: String, correction: String): String =
        "When the owner asked «${previousRequest.take(140)}», you answered «${previousAnswer.replace('\n', ' ').take(140)}» " +
            "and the owner said that was wrong: «${correction.take(160)}». Next time understand it that way."

    fun fromFailure(request: String, why: String): String =
        "«${request.take(140)}» failed last time: ${why.replace('\n', ' ').take(200)}. Try a different way (an official tool first)."
}
