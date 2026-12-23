package com.genesis.extensions

/** The parts of a long text that are about some words, in their original order, so a small model reads what matters. */
object Excerpts {
    private const val CHUNK = 320

    fun best(text: String, about: String, max: Int): String {
        val clean = text.trim()
        if (clean.length <= max) return clean
        val words = MemoryRank.tokens(about).map(ArabicStem::of).toSet()
        val parts = chunks(clean)
        val scored = parts.mapIndexed { i, p ->
            val has = MemoryRank.tokens(p).map(ArabicStem::of).toSet()
            // The words asked for first; numbers (prices, dates) and the start of the page break ties.
            i to words.count { it in has } * 10 + (if (p.any(Char::isDigit)) 2 else 0) + (if (i < 2) 1 else 0)
        }
        val keep = sortedSetOf<Int>()
        var size = 0
        for ((i, _) in scored.sortedWith(compareByDescending<Pair<Int, Int>> { it.second }.thenBy { it.first })) {
            if (size + parts[i].length + 3 > max) { if (size == 0) return parts[i].take(max); continue }
            keep += i
            size += parts[i].length + 3
        }
        return buildString {
            var last = -1
            for (i in keep) {
                if (isNotEmpty()) append(if (i == last + 1) "\n" else "\n…\n")
                append(parts[i])
                last = i
            }
        }.take(max)
    }

    private fun chunks(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.isNotBlank()) out += cur.toString().trim(); cur.setLength(0) }
        for (line in text.lines()) {
            if (cur.length + line.length > CHUNK) flush()
            if (line.length <= CHUNK) { if (cur.isNotEmpty()) cur.append('\n'); cur.append(line); continue }
            line.chunked(CHUNK).forEach { out += it.trim() }
        }
        flush()
        return out.filter { it.isNotEmpty() }
    }
}
