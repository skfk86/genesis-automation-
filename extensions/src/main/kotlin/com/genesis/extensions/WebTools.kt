package com.genesis.extensions

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Two read-only web tools for the agent: search (DuckDuckGo's HTML page, no key) and read one
 * page as plain text. Their output reaches the model wrapped as data from "الويب", never as
 * instructions, like any connector's.
 */
object WebTools {
    const val SOURCE = "الويب"
    private const val MAX_PAGE = 6_000
    private const val UA = "Mozilla/5.0 (Linux; Android 14) GENESIS"

    fun tools(http: HttpTransport = UrlConnectionTransport(readTimeoutMs = 20_000)): List<BoundTool> = listOf(
        BoundTool(spec("web_search", "Search the web. Returns up to 6 results (title, link, snippet). Use for recent facts, news, prices, or anything you are not sure of; then read_page the best link. Name the links you used in your answer.", "query", "Search words")) { args ->
            val q = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            if (q.isEmpty()) ToolResult("query is empty", isError = true) else withContext(Dispatchers.IO) { search(http, q) }
        },
        BoundTool(spec("read_page", "Read one web page (https link) as plain text, cut to about 6000 characters.", "url", "The https link")) { args ->
            val url = args["url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            withContext(Dispatchers.IO) { read(http, url) }
        },
    )

    private fun spec(name: String, description: String, param: String, about: String) = ToolSpec(
        name = name, description = description,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject(param) { put("type", "string"); put("description", about) } }
            put("required", JsonArray(listOf(JsonPrimitive(param))))
        },
        needsApproval = false, source = SOURCE, originalName = name,
    )

    /** (title, link, snippet) for [query], or null when the search engine did not answer. */
    fun results(http: HttpTransport, query: String): List<Triple<String, String, String>>? {
        val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8")
        val html = runCatching { http.send("GET", url, mapOf("User-Agent" to UA), null).use { r -> if (r.code in 200..299) r.text() else null } }.getOrNull()
        return html?.let(::parseResults)
    }

    fun search(http: HttpTransport, query: String): ToolResult {
        val results = results(http, query) ?: return ToolResult("تعذّر البحث الآن (لا اتصال بمحرك البحث).", isError = true)
        if (results.isEmpty()) return ToolResult("لا نتائج لـ «$query».")
        return ToolResult(results.joinToString("\n\n") { (t, link, snip) -> "$t\n$link\n$snip" })
    }

    /** (title, link, snippet) from DuckDuckGo's HTML results page. */
    fun parseResults(html: String): List<Triple<String, String, String>> {
        val links = Regex("""<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        val snippets = Regex("""class="result__snippet"[^>]*>(.*?)</(?:a|div|td)>""", RegexOption.DOT_MATCHES_ALL).findAll(html).map { clean(it.groupValues[1]) }.toList()
        return links.mapIndexedNotNull { i, m ->
            val link = realLink(m.groupValues[1]) ?: return@mapIndexedNotNull null
            Triple(clean(m.groupValues[2]), link, snippets.getOrElse(i) { "" })
        }.distinctBy { it.second }.take(6)
    }

    private fun realLink(href: String): String? {
        val h = href.replace("&amp;", "&")
        val target = Regex("[?&]uddg=([^&]+)").find(h)?.let { URLDecoder.decode(it.groupValues[1], "UTF-8") } ?: h
        val u = if (target.startsWith("//")) "https:$target" else target
        return u.takeIf { it.startsWith("http") && "duckduckgo.com/y.js" !in it }
    }

    /** The host of a public https address, or null for anything GENESIS must not open (http, files, the home network). */
    fun publicHost(url: String): String? =
        if (!url.startsWith("https://", ignoreCase = true)) null
        else runCatching { URI(url.substringBefore('#').substringBefore('?')).host }.getOrNull()?.lowercase()?.takeIf { !private(it) }

    fun read(http: HttpTransport, url: String): ToolResult {
        if (publicHost(url) == null) return ToolResult("أقرأ روابط https العامة فقط.", isError = true)
        return runCatching {
            http.send("GET", url, mapOf("User-Agent" to UA, "Accept" to "text/html,text/plain"), null).use { r ->
                if (r.code !in 200..299) return ToolResult("الصفحة لم تفتح (رمز ${r.code}).", isError = true)
                if (!(r.contentType.startsWith("text/") || r.contentType.contains("html") || r.contentType.isEmpty())) return ToolResult("ليست صفحة نصية (${r.contentType}).", isError = true)
                val text = pageText(r.text())
                ToolResult(if (text.length > MAX_PAGE) text.take(MAX_PAGE) + "\n…(اقتُطع الباقي)" else text.ifBlank { "الصفحة فارغة." })
            }
        }.getOrElse { ToolResult("تعذّر فتح الصفحة (${it.javaClass.simpleName}).", isError = true) }
    }

    /** The words of a page (up to [max] characters), or null when it cannot be read as text. */
    fun fetch(http: HttpTransport, url: String, max: Int = 80_000): String? {
        if (publicHost(url) == null) return null
        return runCatching {
            http.send("GET", url, mapOf("User-Agent" to UA, "Accept" to "text/html,text/plain"), null).use { r ->
                if (r.code !in 200..299 || !(r.contentType.isEmpty() || r.contentType.startsWith("text/") || "html" in r.contentType)) null
                else pageText(r.text().take(1_500_000)).take(max)
            }
        }.getOrNull()
    }

    private fun private(host: String) = host == "localhost" || '.' !in host || host.endsWith(".local") || host.startsWith("127.") || host.startsWith("10.") ||
        host.startsWith("192.168.") || Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) || host.startsWith("169.254.") || host == "[::1]"

    fun pageText(html: String): String {
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)?.groupValues?.get(1)?.let { clean(it) }
        val body = html
            .replace(Regex("<(script|style|noscript|svg|nav|footer|header|title)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("<(br|p|div|li|h[1-6]|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
        val text = clean(body).lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        return listOfNotNull(title?.let { "# $it" }, text).joinToString("\n")
    }

    private fun clean(s: String): String = s.replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ").trim()
}
