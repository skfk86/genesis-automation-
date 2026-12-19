package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder

/**
 * YouTube in the chat: a free search tool (YouTube's own results page, no key) and the video ids
 * in a reply, so the chat can show each video as a card that plays right there.
 */
object YouTube {
    const val SOURCE = "يوتيوب"
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"

    data class Video(val id: String, val title: String, val channel: String, val length: String) {
        val link get() = "https://youtu.be/$id"
    }

    private val ID = "([A-Za-z0-9_-]{11})"
    private val LINK = Regex(
        "https?://(?:www\\.|m\\.|music\\.)?(?:youtube\\.com/(?:watch\\?(?:[^\\s)]*&)?v=|shorts/|embed/|live/)|youtu\\.be/)$ID(?![A-Za-z0-9_-])",
    )

    /** The YouTube videos a text links to, in order, without repeats (at most [max]). */
    fun ids(text: String, max: Int = 3): List<String> = LINK.findAll(text).map { it.groupValues[1] }.distinct().take(max).toList()

    fun thumbnail(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

    val TOOL_SPEC = ToolSpec(
        name = "find_videos",
        description = "Find YouTube videos (free, no key). Returns up to 5: title, channel, length and link. " +
            "Put the links of the best 1–3 in your answer on their own lines: the chat shows each one as a video that plays inside the chat.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { putJsonObject("query") { put("type", "string"); put("description", "What to look for, in the owner's words") } }
            put("required", JsonArray(listOf(JsonPrimitive("query"))))
        },
        needsApproval = false, source = SOURCE, originalName = "find_videos",
    )

    fun tool(http: HttpTransport = UrlConnectionTransport(readTimeoutMs = 20_000)) = BoundTool(TOOL_SPEC) { args ->
        val q = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (q.isEmpty()) ToolResult("query is empty", isError = true) else withContext(Dispatchers.IO) { search(http, q) }
    }

    fun search(http: HttpTransport, query: String): ToolResult {
        val url = "https://www.youtube.com/results?hl=ar&search_query=" + URLEncoder.encode(query, "UTF-8")
        val html = runCatching {
            http.send("GET", url, mapOf("User-Agent" to UA, "Accept-Language" to "ar,en;q=0.8"), null).use { r -> if (r.code in 200..299) r.text() else null }
        }.getOrNull() ?: return ToolResult("تعذّر البحث في يوتيوب الآن.", isError = true)
        val videos = parse(html)
        if (videos.isEmpty()) return ToolResult("لا فيديوهات لـ «$query».")
        return ToolResult(videos.joinToString("\n\n") { v ->
            v.title + (if (v.channel.isNotEmpty()) " — ${v.channel}" else "") + (if (v.length.isNotEmpty()) " (${v.length})" else "") + "\n" + v.link
        })
    }

    /** Videos from YouTube's results page (its embedded data), up to [max]. */
    fun parse(html: String, max: Int = 5): List<Video> {
        val out = ArrayList<Video>()
        val starts = Regex("\"videoRenderer\":\\{\"videoId\":\"$ID\"").findAll(html).toList()
        for ((i, m) in starts.withIndex()) {
            val end = starts.getOrNull(i + 1)?.range?.first ?: minOf(html.length, m.range.last + 6_000)
            val part = html.substring(m.range.first, end)
            val id = m.groupValues[1]
            val title = Regex("\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(part)?.groupValues?.get(1)?.let(::unescape) ?: continue
            val channel = Regex("\"ownerText\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(part)?.groupValues?.get(1)?.let(::unescape).orEmpty()
            val length = Regex("\"lengthText\":\\{.{0,600}?\"simpleText\":\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL).find(part)?.groupValues?.get(1).orEmpty()
            if (out.none { it.id == id }) out += Video(id, title, channel, length)
            if (out.size >= max) break
        }
        return out
    }

    private fun unescape(s: String): String = s
        .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace("\\\"", "\"").replace("\\/", "/").replace("\\\\", "\\").replace("\\n", " ")
}
