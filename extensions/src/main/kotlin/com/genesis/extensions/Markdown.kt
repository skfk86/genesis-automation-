package com.genesis.extensions

/**
 * A small, safe Markdown reader for the agent's replies. It only knows what models write in chat:
 * headings, **bold**, `code`, "-"/"•"/"1." lists, "> " quotes, "---" rules, ``` code blocks,
 * [title](url) links and bare https URLs. Anything else stays plain text. No HTML is ever produced.
 */
object Markdown {

    sealed interface Span {
        data class Plain(val text: String) : Span
        data class Bold(val text: String) : Span
        data class Code(val text: String) : Span
        /** [title] is what the person sees; [url] opens on tap. */
        data class Link(val title: String, val url: String) : Span
    }

    sealed interface Block {
        val rtl: Boolean
        data class Heading(val level: Int, val spans: List<Span>, override val rtl: Boolean) : Block
        data class Paragraph(val spans: List<Span>, override val rtl: Boolean) : Block
        /** [marker] is "•" for bullets or "3." for numbered items; [depth] 0 or 1. */
        data class Item(val marker: String, val depth: Int, val spans: List<Span>, override val rtl: Boolean) : Block
        data class Quote(val spans: List<Span>, override val rtl: Boolean) : Block
        data class CodeBlock(val text: String) : Block { override val rtl = false }
        data object Rule : Block { override val rtl = false }
        /** A "| a | b |" table: [header] then [rows], each a list of cells. */
        data class Table(val header: List<List<Span>>, val rows: List<List<List<Span>>>, override val rtl: Boolean) : Block
    }

    private val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    private val BULLET = Regex("^(\\s*)[-*•+]\\s+(.*)$")
    private val NUMBERED = Regex("^(\\s*)(\\d{1,3}|[٠-٩]{1,3})[.)]\\s+(.*)$")
    private val QUOTE = Regex("^>\\s?(.*)$")
    private val TABLE_ROW = Regex("^\\s*\\|.*\\|\\s*$")
    private val TABLE_SEP = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")
    private fun cells(line: String) = line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }
    private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val INLINE = Regex(
        "\\[([^\\]\\n]{1,300})]\\((https?://[^)\\s]{1,2000})\\)" +   // 1,2 link
            "|<(https?://[^>\\s]{1,2000})>" +                        // 3 <url>
            "|\\*\\*([^*\\n]{1,500}?)\\*\\*" +                        // 4 bold
            "|__([^_\\n]{1,500}?)__" +                                // 5 bold
            "|`([^`\\n]{1,500})`" +                                   // 6 code
            "|(https?://[^\\s<>()\\[\\]]{2,2000})",                   // 7 bare url
    )

    fun hasArabic(s: String): Boolean = s.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }

    fun parse(text: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) { val t = para.toString().trim(); out += Block.Paragraph(inline(t), hasArabic(t)) }
            para.setLength(0)
        }
        val lines = text.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) { code.appendLine(lines[i]); i++ }
                    out += Block.CodeBlock(code.toString().trimEnd())
                }
                trimmed.isEmpty() -> flush()
                TABLE_ROW.matches(line) && i + 1 < lines.size && TABLE_SEP.matches(lines[i + 1]) -> {
                    flush()
                    val head = cells(line)
                    i += 2
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && TABLE_ROW.matches(lines[i])) { rows += cells(lines[i]); i++ }
                    i--
                    val width = head.size
                    val all = (head + rows.flatten()).joinToString(" ")
                    out += Block.Table(head.map { inline(it) },
                        rows.map { r -> (0 until width).map { c -> inline(r.getOrElse(c) { "" }) } }, hasArabic(all))
                }
                RULE.matches(line) -> { flush(); out += Block.Rule }
                HEADING.matchEntire(trimmed) != null -> {
                    flush()
                    val m = HEADING.matchEntire(trimmed)!!
                    val t = m.groupValues[2]
                    out += Block.Heading(m.groupValues[1].length, inline(t), hasArabic(t))
                }
                BULLET.matchEntire(line) != null -> {
                    flush()
                    val m = BULLET.matchEntire(line)!!
                    val t = m.groupValues[2]
                    out += Block.Item("•", if (m.groupValues[1].length >= 2) 1 else 0, inline(t), hasArabic(t))
                }
                NUMBERED.matchEntire(line) != null -> {
                    flush()
                    val m = NUMBERED.matchEntire(line)!!
                    val t = m.groupValues[3]
                    out += Block.Item(m.groupValues[2] + ".", if (m.groupValues[1].length >= 2) 1 else 0, inline(t), hasArabic(t))
                }
                QUOTE.matchEntire(trimmed) != null -> {
                    flush()
                    val t = QUOTE.matchEntire(trimmed)!!.groupValues[1]
                    out += Block.Quote(inline(t), hasArabic(t))
                }
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(trimmed) }
            }
            i++
        }
        flush()
        return out
    }

    fun inline(text: String): List<Span> {
        val spans = ArrayList<Span>()
        var last = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > last) spans += Span.Plain(text.substring(last, m.range.first))
            val g = m.groups
            spans += when {
                g[1] != null -> Span.Link(cleanTitle(g[1]!!.value), g[2]!!.value)
                g[3] != null -> Span.Link(shortUrl(g[3]!!.value), g[3]!!.value)
                g[4] != null -> Span.Bold(g[4]!!.value)
                g[5] != null -> Span.Bold(g[5]!!.value)
                g[6] != null -> Span.Code(g[6]!!.value)
                else -> {
                    // A URL at the end of a sentence keeps its full stop out of the link.
                    val raw = g[7]!!.value
                    val url = raw.trimEnd('.', ',', '،', '؛', ':', '!', '؟', '?')
                    if (url.length < raw.length) {
                        spans += Span.Link(shortUrl(url), url)
                        Span.Plain(raw.substring(url.length))
                    } else Span.Link(shortUrl(url), url)
                }
            }
            last = m.range.last + 1
        }
        if (last < text.length) spans += Span.Plain(text.substring(last))
        // Stray markers a model left behind ("**" with no partner) are noise on a phone.
        return spans.map { if (it is Span.Plain) Span.Plain(it.text.replace("**", "")) else it }
    }

    private fun cleanTitle(t: String) = t.replace("**", "").replace("`", "").trim().ifEmpty { "رابط" }

    /** "https://www.notion.so/My-Page-1a2b3c…" → "notion.so/My-Page…" so a bare link stays short. */
    fun shortUrl(url: String): String {
        val noScheme = url.substringAfter("://").removePrefix("www.")
        return if (noScheme.length <= 32) noScheme.trimEnd('/') else noScheme.take(30) + "…"
    }

    /** Plain text with the Markdown taken out, for notifications and history previews. */
    fun plain(text: String): String = parse(text).joinToString("\n") { b ->
        fun s(spans: List<Span>) = spans.joinToString("") {
            when (it) { is Span.Plain -> it.text; is Span.Bold -> it.text; is Span.Code -> it.text; is Span.Link -> it.title }
        }
        when (b) {
            is Block.Heading -> s(b.spans)
            is Block.Paragraph -> s(b.spans)
            is Block.Item -> "${b.marker} ${s(b.spans)}"
            is Block.Quote -> s(b.spans)
            is Block.CodeBlock -> b.text
            Block.Rule -> "—"
            is Block.Table -> (listOf(b.header) + b.rows).joinToString("\n") { row -> row.joinToString(" · ") { s(it) } }
        }
    }
}
