package com.genesis.extensions

/**
 * Small apps the owner asks for in words («اعمل لي تطبيق أسجل فيه الديون»): the AI writes one HTML file, GENESIS
 * tests it, and it runs offline in a closed box on the phone. The idea is Google AI Edge Gallery's JavaScript skills
 * (github.com/google-ai-edge/gallery, Apache 2.0); edits are asked for as find/replace blocks, like Aider's
 * (github.com/Aider-AI/aider, Apache 2.0). No code of either is copied.
 */
object MiniApps {
    const val MAX_CHARS = 60_000

    class Failed(message: String) : Exception(message)

    /** Writes a new app. [log] gets one line per model call. */
    suspend fun create(model: ToolChatModel, name: String, idea: String, l: ResearchListener): String {
        var text = ask(model, WRITER, "اسم التطبيق: $name\nالمطلوب: $idea", 5_500, l)
        // A long answer is cut at the token limit: ask for the rest, at most twice.
        repeat(2) {
            if (complete(text)) return@repeat
            if (html(text) == null) return@repeat
            l.onTrace("mini-app", "answer cut after ${text.length} characters: asking for the rest")
            val rest = ask(model, CONTINUE, "المطلوب: $idea\n\nالملف حتى الآن:\n$text", 3_000, l)
            text = join(text, rest)
        }
        val out = html(text) ?: throw Failed("لم يكتب الذكاء الاصطناعي تطبيقاً صالحاً. جرّب وصفاً أبسط، أو نموذجاً أقوى من الإعدادات.")
        if (!complete(text)) throw Failed("التطبيق المطلوب أكبر من حد النموذج الحالي. اطلب نسخة أبسط، أو اختر نموذجاً أقوى من الإعدادات.")
        return guard(out)
    }

    /** Changes [code] as [change] asks (or repairs an error). Small edits first; the whole file again only if they do not fit. */
    suspend fun edit(model: ToolChatModel, code: String, change: String, l: ResearchListener): String {
        val plain = unguard(code)
        val answer = ask(model, EDITOR, "التعديل المطلوب: $change\n\nالملف:\n$plain", 2_500, l)
        apply(plain, answer)?.let { return guard(it) }
        html(answer)?.takeIf { complete(answer) }?.let { return guard(it) }
        l.onTrace("mini-app", "edit blocks did not match; asking once more")
        val again = ask(model, EDITOR, "التعديل المطلوب: $change\nانسخ أسطر FIND كما هي في الملف حرفياً، ومن مكان واحد فقط.\n\nالملف:\n$plain", 2_500, l)
        return guard(apply(plain, again) ?: throw Failed("لم أستطع تطبيق التعديل، والتطبيق باقٍ كما كان. جرّب وصف التعديل بكلمات أوضح."))
    }

    private suspend fun ask(model: ToolChatModel, system: String, text: String, max: Int, l: ResearchListener): String =
        retryWhenLimited(l::stopped, l::sleep, { l.onThought("وصلتُ لحد الاستخدام في الدقيقة، أنتظر $it ثوانٍ…") }) {
            model.turn(system, listOf(Msg.User(text)), emptyList(), maxTokens = max).text
        }

    internal fun complete(text: String) = text.contains("</html>", ignoreCase = true)

    /** The HTML file inside the answer (models add ``` fences and words around it). */
    internal fun html(text: String): String? {
        val start = Regex("(?i)<!doctype html|<html").find(text)?.range?.first ?: return null
        val end = Regex("(?i)</html>").findAll(text).lastOrNull()?.range?.last ?: text.length - 1
        return text.substring(start, end + 1).trim().takeIf { it.length in 80..MAX_CHARS }
    }

    /** Puts the continuation after the cut, without repeating what both have. */
    internal fun join(first: String, rest: String): String {
        val r = rest.trimStart().removePrefix("```html").removePrefix("```").trimStart('\n')
        html(r)?.takeIf { complete(r) && it.length > first.length / 2 }?.let { return it }
        val head = first.trimEnd().removeSuffix("```")
        for (n in minOf(400, head.length, r.length) downTo 8) if (head.endsWith(r.substring(0, n))) return head + r.substring(n)
        return head + r
    }

    private val BLOCK = Regex("<{5,}\\s*FIND\\s*\\n(.*?)\\n?={5,}\\s*\\n(.*?)\\n?>{5,}\\s*REPLACE", RegexOption.DOT_MATCHES_ALL)

    /** All blocks applied, or null when one of them is not found exactly once (then nothing is changed). */
    internal fun apply(code: String, answer: String): String? {
        val blocks = BLOCK.findAll(answer.replace("\r\n", "\n")).toList()
        if (blocks.isEmpty()) return null
        var out = code.replace("\r\n", "\n")
        for (b in blocks) {
            val find = b.groupValues[1]
            if (find.isBlank()) return null
            val at = out.indexOf(find)
            if (at >= 0) {
                if (out.indexOf(find, at + 1) >= 0) return null
                out = out.replaceRange(at, at + find.length, b.groupValues[2])
                continue
            }
            // Same lines with other indentation.
            val lines = out.split('\n')
            val want = find.trim('\n').split('\n').map { it.trim() }
            val hits = (0..lines.size - want.size).filter { i -> want.indices.all { lines[i + it].trim() == want[it] } }
            if (hits.size != 1) return null
            out = (lines.take(hits[0]) + b.groupValues[2].split('\n') + lines.drop(hits[0] + want.size)).joinToString("\n")
        }
        return out.takeIf { html(it) != null && complete(it) }
    }

    /** No network at all: whatever the AI wrote, an app cannot send what the owner types into it anywhere. */
    const val CSP = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; " +
        "img-src data: blob:; media-src data: blob:; font-src data:; form-action 'none'; base-uri 'none'\">"

    fun guard(html: String): String {
        val clean = unguard(html)
        val head = Regex("(?i)<head[^>]*>").find(clean)
        if (head != null) return clean.replaceRange(head.range.last + 1, head.range.last + 1, CSP)
        val root = Regex("(?i)<html[^>]*>").find(clean) ?: return "$CSP$clean"
        return clean.replaceRange(root.range.last + 1, root.range.last + 1, "<head>$CSP</head>")
    }

    fun unguard(html: String) = html.replace(CSP, "")

    /** The app a request means: its exact name, else the only one whose name holds the words. */
    fun <T> match(words: String, apps: List<T>, name: (T) -> String): T? {
        fun n(s: String) = Selectors.norm(s).removePrefix("تطبيق ").trim()
        val w = n(words)
        if (w.isEmpty()) return null
        return apps.firstOrNull { n(name(it)) == w } ?: apps.filter { n(name(it)).contains(w) || w.contains(n(name(it))) }.singleOrNull()
    }

    private val RULES = """
        - One file: all CSS in <style> and all code in <script>, plain JavaScript, no libraries.
        - It runs offline in a closed box: no internet, no external fonts, images, scripts or links, no fetch. Use emoji or inline SVG for icons.
        - Arabic interface, <html lang="ar" dir="rtl">, with a viewport meta tag. Phone screen first: big touch targets (44px or more), no hover.
        - Save the user's data in localStorage as JSON on every change and load it at start; the app must work when storage is empty.
        - Look: background #141311, cards #1B1A18 with border #34312D and radius 18px, text #F4F1EC, muted #B3ADA3, one accent #5EDBA6
          with dark text #10241C on it, danger #F59E8B. system-ui font. Clean spacing. An empty state that says how to start.
        - Put user text on the page with textContent, never innerHTML. Ask confirm() before deleting.
        - Every button must really work. Handle wrong input (empty, letters in a number). Accept Arabic digits ٠-٩ in number fields.
    """.trimIndent()

    private val WRITER = """
        You build one small, complete, polished web app as a single HTML file from the owner's request. Rules:
        $RULES
        - Think of what makes it truly useful (totals, search, edit, undo) but stay under about 230 lines: finished beats big.
        Answer with the HTML file only, from <!DOCTYPE html> to </html>. No explanation.
    """.trimIndent()

    private val CONTINUE = """
        The HTML file below was cut in the middle. Continue it from exactly where it stops and finish it, ending with </html>.
        Do not repeat anything already written and do not explain. Finish quickly and correctly.
    """.trimIndent()

    private val EDITOR = """
        You change a small single-file web app. Rules it must keep:
        $RULES
        Keep the data already saved: do not rename localStorage keys or fields; old data without a new field must still load.
        Answer only with edit blocks, as few and as small as possible:
        <<<<<<< FIND
        lines copied exactly from the file, found there only once
        =======
        the new lines
        >>>>>>> REPLACE
    """.trimIndent()

    val TOOL = ToolSpec(
        name = "mini_app",
        description = "Make, change or open a small app of the owner's own that you write yourself and that stays on the phone and works offline " +
            "(debts, expenses, habits, shopping list, calculator, quiz, timer, simple game…). action: create | edit | open. Use create when the owner says " +
            "«اعمل لي تطبيق…» or needs a tool to keep records. Takes 1-3 minutes. It has no internet and cannot reach other apps.",
        inputSchema = Schemas.obj(mapOf("action" to "create | edit | open", "name" to "Short Arabic name of the app",
"icon" to "create: one emoji for its icon",
            "details" to "create: everything the app must do, in Arabic, with sensible features you add. edit: the change wanted"), listOf("action", "name")),
        needsApproval = false, source = ToolLoop.BUILT_IN,
    )
}
