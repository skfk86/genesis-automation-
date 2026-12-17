package com.genesis.extensions

/**
 * The agent's answers come as light Markdown (bold, headings, lists, links). This turns them into
 * blocks the chat can draw, instead of showing "**" and "-" to the person, and keeps Arabic text
 * mixed with English, emails, numbers and dates in the right order on screen.
 *
 * Pure Kotlin (no Android), so it is tested on any JVM.
 */
object RichText {

    data class Span(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val code: Boolean = false,
        /** Only http(s) links are kept; anything else is shown as plain text. */
        val link: String? = null,
    )

    sealed class Block {
        abstract val rtl: Boolean
        data class Heading(val level: Int, val spans: List<Span>, override val rtl: Boolean) : Block()
        data class Paragraph(val spans: List<Span>, override val rtl: Boolean) : Block()
        data class Bullet(val spans: List<Span>, val depth: Int, override val rtl: Boolean) : Block()
        data class Numbered(val number: String, val spans: List<Span>, override val rtl: Boolean) : Block()
        data class Quote(val spans: List<Span>, override val rtl: Boolean) : Block()
        data class Code(val text: String) : Block() { override val rtl = false }
        data object Divider : Block() { override val rtl = false }
    }

    // Left-to-right isolate and its end (Unicode bidi). Default-ignorable: never drawn.
    const val LRI = '\u2066'
    const val PDI = '\u2069'

    private val HEADING = Regex("^(#{1,6})\\s+(.+?)\\s*#*\\s*$")
    private val BULLET = Regex("^(\\s*)(?:[-*+•▪◦]|\\u2013)\\s+(.*)$")
    private val NUMBERED = Regex("^\\s*([0-9\\u0660-\\u0669]{1,3})[.)\\-]\\s+(.*)$")
    private val DIVIDER = Regex("^\\s*(?:-{3,}|\\*{3,}|_{3,}|═{3,}|—{3,})\\s*$")
    private val QUOTE = Regex("^\\s*>\\s?(.*)$")
    private val ARABIC = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")
    private val LATIN = Regex("[A-Za-z]")

    /** True when the text should read right to left (it has Arabic letters). */
    fun isRtl(text: String): Boolean = ARABIC.containsMatchIn(text)

    fun parse(markdown: String): List<Block> {
        val out = mutableListOf<Block>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) {
                val t = para.toString().trim()
                out += Block.Paragraph(inline(t), rtl(t))
            }
            para.clear()
        }
        val lines = markdown.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.trimStart().startsWith("```")) {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i]); i++
                }
                out += Block.Code(code.toString())
                i++
                continue
            }
            when {
                line.isBlank() -> flush()
                DIVIDER.matches(line) -> { flush(); out += Block.Divider }
                HEADING.matches(line) -> {
                    flush()
                    val m = HEADING.find(line)!!
                    val t = m.groupValues[2]
                    out += Block.Heading(m.groupValues[1].length, inline(t), rtl(t))
                }
                NUMBERED.matches(line) -> {
                    flush()
                    val m = NUMBERED.find(line)!!
                    val t = m.groupValues[2]
                    out += Block.Numbered(m.groupValues[1], inline(t), rtl(t))
                }
                BULLET.matches(line) -> {
                    flush()
                    val m = BULLET.find(line)!!
                    val t = m.groupValues[2]
                    out += Block.Bullet(inline(t), (m.groupValues[1].replace("\t", "  ").length / 2).coerceAtMost(3), rtl(t))
                }
                QUOTE.matches(line) -> {
                    flush()
                    val t = QUOTE.find(line)!!.groupValues[1]
                    out += Block.Quote(inline(t), rtl(t))
                }
                // A whole line in bold ("**ملخص**") reads as a short heading.
                isBoldLine(line) -> {
                    flush()
                    val t = line.trim().removeSurrounding("**").removeSurrounding("__").trim()
                    out += Block.Heading(3, inline(t), rtl(t))
                }
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line.trim()) }
            }
            i++
        }
        flush()
        return out
    }

    private fun isBoldLine(line: String): Boolean {
        val t = line.trim()
        if (t.length < 5) return false
        val inner = when {
            t.startsWith("**") && t.endsWith("**") -> t.substring(2, t.length - 2)
            t.startsWith("__") && t.endsWith("__") -> t.substring(2, t.length - 2)
            else -> return false
        }
        return inner.isNotBlank() && "**" !in inner && inner.length <= 80
    }

    /** RTL when the text has Arabic; an all-English line stays left to right. */
    private fun rtl(text: String) = isRtl(text) || !LATIN.containsMatchIn(text)

    /** Bold, italic, code, links and bare web addresses inside one line. */
    fun inline(text: String): List<Span> {
        val spans = mutableListOf<Span>()
        var bold = false
        var italic = false
        val buf = StringBuilder()
        fun emit() {
            if (buf.isNotEmpty()) { spans += Span(buf.toString(), bold = bold, italic = italic); buf.clear() }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            // `code`
            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) { emit(); spans += Span(text.substring(i + 1, end), code = true); i = end + 1; continue }
            }
            // [title](url)
            if (c == '[') {
                val close = text.indexOf("](", i + 1)
                val urlEnd = if (close > 0) matchingParen(text, close + 1) else -1
                if (close > i && urlEnd > close) {
                    val title = text.substring(i + 1, close).replace("**", "").trim()
                    val url = text.substring(close + 2, urlEnd).trim().substringBefore(' ')
                    emit()
                    if (safeUrl(url)) spans += Span(title.ifEmpty { shortUrl(url) }, bold = bold, link = url)
                    else spans += Span(title, bold = bold)
                    i = urlEnd + 1
                    continue
                }
            }
            // A bare address: shown short, opens the full one.
            if ((c == 'h' || c == 'H') && (text.startsWith("http://", i, true) || text.startsWith("https://", i, true))) {
                var end = i
                while (end < text.length && !text[end].isWhitespace() && text[end] !in "<>\"«»") end++
                var url = text.substring(i, end)
                url = trimUrl(url)
                emit()
                spans += Span(shortUrl(url), bold = bold, link = url)
                i += url.length
                continue
            }
            if (text.startsWith("**", i) || text.startsWith("__", i)) {
                emit(); bold = !bold; i += 2; continue
            }
            // *italic* only with a closing star on the same line (a lone "*" stays as it is).
            if (c == '*' && i + 1 < text.length && !text[i + 1].isWhitespace() && (italic || text.indexOf('*', i + 1) > i + 1)) {
                emit(); italic = !italic; i += 1; continue
            }
            buf.append(c); i++
        }
        emit()
        return merge(spans)
    }

    private fun merge(spans: List<Span>): List<Span> {
        val out = mutableListOf<Span>()
        for (s in spans) {
            val last = out.lastOrNull()
            if (last != null && last.link == null && s.link == null && last.bold == s.bold && last.italic == s.italic && last.code == s.code) {
                out[out.size - 1] = last.copy(text = last.text + s.text)
            } else out += s
        }
        return out.filter { it.text.isNotEmpty() }
    }

    /** The ")" that closes the "(" at [open], allowing balanced "(" ")" inside a web address. */
    private fun matchingParen(text: String, open: Int): Int {
        if (open >= text.length || text[open] != '(') return -1
        var depth = 0
        for (j in open until text.length) {
            when (text[j]) {
                '(' -> depth++
                ')' -> { depth--; if (depth == 0) return j }
                '\n' -> return -1
            }
        }
        return -1
    }

    /** Punctuation after an address belongs to the sentence, and a ")" only if it has no "(" in the address. */
    private fun trimUrl(url: String): String {
        var u = url
        while (u.isNotEmpty()) {
            val last = u.last()
            u = when {
                last in ".,;:!?،؛؟'\"*" -> u.dropLast(1)
                last == ')' && u.count { it == '(' } < u.count { it == ')' } -> u.dropLast(1)
                last == ']' -> u.dropLast(1)
                else -> return u
            }
        }
        return u
    }

    fun safeUrl(url: String): Boolean = url.startsWith("https://", true) || url.startsWith("http://", true)

    /** "https://www.notion.so/abc/very-long…" -> "notion.so/abc…" */
    fun shortUrl(url: String): String {
        val rest = url.substringAfter("://").removePrefix("www.")
        val host = rest.substringBefore('/').substringBefore('?')
        val path = rest.removePrefix(host).substringBefore('?').substringBefore('#').trimEnd('/')
        return when {
            path.isEmpty() -> host
            path.length <= 18 -> host + path
            else -> host + path.take(14) + "…"
        }
    }

    private const val LTR_CHARS = "A-Za-z0-9@._\\-/:+#%&=~'’"
    private val LTR_RUN = Regex(
        "(?:[A-Za-z0-9][$LTR_CHARS]*|\\([A-Za-z0-9][^()\\n\\u0600-\\u06FF]*\\))" +
            "(?:[ \\t]+(?:[A-Za-z0-9][$LTR_CHARS]*|\\([A-Za-z0-9][^()\\n\\u0600-\\u06FF]*\\)))*",
    )

    /**
     * In a right-to-left line, wraps each English word group, email, web address, number or date in a
     * left-to-right isolate, so "(ly@gmail.com)" keeps its brackets, "17/12/2026" its order and
     * "Notion (Gmail):" its punctuation. Sentence punctuation after the run stays outside it.
     */
    fun isolate(text: String, rtl: Boolean = isRtl(text)): String {
        if (!rtl || !LATIN.containsMatchIn(text) && !text.any { it in '0'..'9' }) return text
        return LTR_RUN.replace(text) { m ->
            val run = m.value
            val core = run.trimEnd('.', ',', ':', ';', '!', '?', '،', '؛', '؟', '\'', '’')
            // A lone number between Arabic words is already shown in order.
            if (core.isEmpty() || (core.all { it.isDigit() })) run
            else "$LRI$core$PDI${run.substring(core.length)}"
        }
    }

    /** The text without Markdown marks, for one-line previews (history, notifications). */
    fun plain(markdown: String): String = parse(markdown).joinToString("\n") { b ->
        fun s(spans: List<Span>) = spans.joinToString("") { it.text }
        when (b) {
            is Block.Heading -> s(b.spans)
            is Block.Paragraph -> s(b.spans)
            is Block.Bullet -> "• " + s(b.spans)
            is Block.Numbered -> "${b.number}. " + s(b.spans)
            is Block.Quote -> s(b.spans)
            is Block.Code -> b.text
            Block.Divider -> ""
        }
    }.replace(Regex("\n{2,}"), "\n").trim()
}
