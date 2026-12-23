package com.genesis.extensions

/**
 * Light Arabic stemming, so a memory about «سيارتي» or «سيارة» is found by «السيارات»: takes off the attached
 * article, conjunction and prepositions, then common endings.
 *
 * Kotlin port of Apache Lucene's ArabicStemmer (org.apache.lucene.analysis.ar), Apache License 2.0,
 * Copyright The Apache Software Foundation. Changed for GENESIS: works on Strings already normalized by
 * normalizedForMatch (ة is ه there), strips «ت» left by a feminine word with a pronoun, and keeps at least 3 letters.
 */
object ArabicStem {
    private val PREFIXES = listOf("وال", "بال", "كال", "فال", "ال", "لل", "و")
    private val SUFFIXES = listOf("ها", "ان", "ات", "ون", "ين", "يه", "ه", "ي")
    private const val KEEP = 3

    fun of(word: String): String {
        if (word.none { it in '\u0621'..'\u064A' }) return word
        var w = word
        PREFIXES.firstOrNull { w.startsWith(it) && w.length - it.length >= KEEP }?.let { w = w.drop(it.length) }
        for (s in SUFFIXES) if (w.endsWith(s) && w.length - s.length >= KEEP) {
            w = w.dropLast(s.length)
            // سيارتي / سيارتها: the ت is the ة of سيارة.
            if (s in PRONOUNS && w.endsWith("ت") && w.length > KEEP) w = w.dropLast(1)
        }
        return w
    }

    private val PRONOUNS = setOf("ها", "ه", "ي")
}
