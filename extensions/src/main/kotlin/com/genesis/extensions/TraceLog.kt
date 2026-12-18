package com.genesis.extensions

/**
 * What happened inside one request, step by step: how it was understood, which path it took,
 * what the model asked for, what each tool answered, what the person approved. Kept on the phone
 * only (in the task history) so a wrong result can be traced to the step that went wrong.
 *
 * Lines are short, keys and tokens are masked, and the log stops growing at [MAX_LINES].
 */
class TraceLog(private val now: () -> Long = System::currentTimeMillis) {

    private val start = now()
    private val lines = mutableListOf<String>()
    private var dropped = 0

    /** [tag] is a short English word (route, model, tool, result, ask, error…); [text] is anything. */
    @Synchronized
    fun add(tag: String, text: String) {
        if (lines.size >= MAX_LINES) { dropped++; return }
        val secs = (now() - start).coerceAtLeast(0) / 100 / 10.0
        lines += "+${secs}s [$tag] " + clean(text)
    }

    @Synchronized
    fun lines(): List<String> = if (dropped == 0) lines.toList() else lines + "… ($dropped more lines not kept)"

    companion object {
        const val MAX_LINES = 150
        const val MAX_LINE = 400

        private val SECRETS = listOf(
            Regex("""gsk_[A-Za-z0-9]{8,}"""),
            Regex("""sk-(?:ant-)?[A-Za-z0-9_\-]{8,}"""),
            Regex("""AIza[0-9A-Za-z_\-]{20,}"""),
            Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-]{8,}"""),
            Regex("""(?i)((?:api[_-]?key|token|secret|password)["']?\s*[:=]\s*["']?)[^\s"',}]{6,}"""),
        )

        /** One line, no secrets, at most [MAX_LINE] characters. */
        fun clean(text: String): String {
            var t = text.replace('\n', ' ').replace('\r', ' ').replace(Regex("\\s{2,}"), " ").trim()
            for (r in SECRETS) t = r.replace(t) { m -> (if (m.groupValues.size > 1) m.groupValues[1] else "") + "•••" }
            return if (t.length > MAX_LINE) t.take(MAX_LINE) + "…" else t
        }

        /** The whole request as plain text, to copy or share. */
        fun report(
            at: String, version: String, request: String, status: String, result: String,
            durationMs: Long, trace: List<String>,
        ): String = buildString {
            appendLine("GENESIS $version · $at · ${durationMs / 100 / 10.0}s")
            appendLine("الطلب: $request")
            appendLine("النتيجة ($status): ${Markdown.plain(result).replace('\n', ' ').take(600)}")
            if (trace.isNotEmpty()) {
                appendLine("الخطوات:")
                trace.forEach { appendLine(it) }
            }
        }.trimEnd()
    }
}
