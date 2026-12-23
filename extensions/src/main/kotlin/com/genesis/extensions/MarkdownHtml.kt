package com.genesis.extensions

/** A Markdown text as one clean, printable HTML page (for "save as PDF"). Everything from the text is escaped. */
object MarkdownHtml {
    fun page(title: String, markdown: String): String {
        val rtl = Markdown.hasArabic(title + markdown.take(500))
        return """<!DOCTYPE html><html lang="${if (rtl) "ar" else "en"}" dir="${if (rtl) "rtl" else "ltr"}"><head><meta charset="utf-8"><title>${esc(title)}</title><style>
@page{margin:18mm 16mm}body{font-family:sans-serif;color:#1c1b19;font-size:12pt;line-height:1.75;margin:0}
h1{font-size:21pt;line-height:1.35;margin:0 0 10pt;color:#10241c}h2{font-size:15pt;margin:18pt 0 6pt;padding-bottom:3pt;border-bottom:1.5pt solid #5edba6;break-after:avoid}
h3{font-size:12.5pt;margin:12pt 0 4pt;break-after:avoid}p{margin:0 0 8pt}.i{display:flex;gap:7pt;margin:0 0 5pt}.i b.m{color:#14543f;flex:none}.d{margin-inline-start:16pt}
table{border-collapse:collapse;width:100%;margin:8pt 0;font-size:10.5pt}th,td{border:.75pt solid #cfcac1;padding:5pt 7pt;text-align:start;vertical-align:top}th{background:#eef7f2}tr{break-inside:avoid}
blockquote{margin:6pt 0;padding-inline-start:9pt;border-inline-start:2.5pt solid #5edba6;color:#555}code,pre{font-family:monospace;background:#f4f2ee}pre{padding:7pt;white-space:pre-wrap;direction:ltr}
a{color:#14543f;overflow-wrap:anywhere}footer{margin-top:20pt;color:#8a857c;font-size:9pt}</style></head><body>
${body(markdown)}
<footer>${if (rtl) "أعدّه GENESIS" else "Made with GENESIS"}</footer></body></html>"""
    }

    internal fun body(markdown: String) = Markdown.parse(markdown).joinToString("\n") { b ->
        val dir = " dir=\"${if (b.rtl) "rtl" else "ltr"}\""
        when (b) {
            is Markdown.Block.Heading -> b.level.coerceIn(1, 3).let { "<h$it$dir>${spans(b.spans)}</h$it>" }
            is Markdown.Block.Paragraph -> "<p$dir>${spans(b.spans).replace("\n", "<br>")}</p>"
            is Markdown.Block.Item -> "<div class=\"i${if (b.depth > 0) " d" else ""}\"$dir><b class=\"m\">${esc(b.marker)}</b><span>${spans(b.spans)}</span></div>"
            is Markdown.Block.Quote -> "<blockquote$dir>${spans(b.spans)}</blockquote>"
            is Markdown.Block.CodeBlock -> "<pre>${esc(b.text)}</pre>"
            Markdown.Block.Rule -> "<hr>"
            is Markdown.Block.Table -> "<table$dir><tr>${b.header.joinToString("") { "<th>${spans(it)}</th>" }}</tr>" +
                b.rows.joinToString("") { r -> "<tr>${r.joinToString("") { "<td>${spans(it)}</td>" }}</tr>" } + "</table>"
        }
    }

    private fun spans(list: List<Markdown.Span>) = list.joinToString("") {
        when (it) {
            is Markdown.Span.Plain -> esc(it.text)
            is Markdown.Span.Bold -> "<b>${esc(it.text)}</b>"
            is Markdown.Span.Code -> "<code>${esc(it.text)}</code>"
            is Markdown.Span.Link -> "<a href=\"${esc(it.url)}\">${esc(it.title)}</a>"
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
