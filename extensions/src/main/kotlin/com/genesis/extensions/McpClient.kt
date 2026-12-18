package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** An MCP failure with a short Arabic explanation for the person. */
class McpException(val userMessage: String, cause: Throwable? = null) : Exception(userMessage, cause)

/** A tool as an MCP server describes it. */
data class McpTool(
    val name: String,
    val title: String?,
    val description: String,
    val inputSchema: JsonObject?,
    /** The server says the tool only reads (annotations.readOnlyHint). Anything else may write. */
    val readOnly: Boolean,
)

/**
 * A minimal MCP client over Streamable HTTP (the transport remote MCP servers use): JSON-RPC
 * messages POSTed to one URL, answered as JSON or as a short event stream. Only remote servers:
 * a phone cannot start the local (stdio) servers that run on a computer.
 *
 * Covers what an agent needs: initialize, tools/list (all pages) and tools/call. Requests the
 * server makes back (sampling, elicitation) are not supported and are ignored.
 */
class McpClient(
    val url: String,
    private val headers: Map<String, String> = emptyMap(),
    private val http: HttpTransport = UrlConnectionTransport(),
    /** Signed-in connectors: the token, renewed after a 401. */
    private val auth: TokenSource? = null,
) {
    private val lock = Mutex()
    private var sessionId: String? = null
    private var protocolVersion: String? = null
    private var nextId = 1
    var serverName: String? = null
        private set
    var instructions: String? = null
        private set
    private var connected = false

    suspend fun connect() = lock.withLock { ensureConnected() }

    suspend fun listTools(): List<McpTool> = lock.withLock {
        ensureConnected()
        val tools = mutableListOf<McpTool>()
        var cursor: String? = null
        repeat(20) { // at most 20 pages
            val params = buildJsonObject { if (cursor != null) put("cursor", cursor) }
            val result = request("tools/list", params)
            result["tools"]?.jsonArray?.forEach { t -> parseTool(t.jsonObject)?.let(tools::add) }
            cursor = result["nextCursor"]?.jsonPrimitive?.contentOrNull
            if (cursor.isNullOrEmpty()) return@withLock tools
        }
        tools
    }

    suspend fun callTool(name: String, arguments: JsonObject): ToolResult = lock.withLock {
        ensureConnected()
        val result = request("tools/call", buildJsonObject { put("name", name); put("arguments", arguments) })
        toolResult(result)
    }

    private suspend fun ensureConnected() {
        if (connected) return
        sessionId = null
        val result = request("initialize", buildJsonObject {
            put("protocolVersion", PROTOCOL_VERSION)
            putJsonObject("capabilities") {}
            putJsonObject("clientInfo") { put("name", "GENESIS"); put("version", "1.0") }
        }, initializing = true)
        protocolVersion = result["protocolVersion"]?.jsonPrimitive?.contentOrNull ?: PROTOCOL_VERSION
        serverName = result["serverInfo"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
        instructions = result["instructions"]?.jsonPrimitive?.contentOrNull
        notify("notifications/initialized")
        connected = true
    }

    private fun requestHeaders(): Map<String, String> = buildMap {
        putAll(headers)
        auth?.authorization()?.let { put("Authorization", it) }
        put("Content-Type", "application/json")
        put("Accept", "application/json, text/event-stream")
        sessionId?.let { put("Mcp-Session-Id", it) }
        protocolVersion?.let { put("MCP-Protocol-Version", it) }
    }

    private suspend fun notify(method: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("jsonrpc", "2.0"); put("method", method) }.toString()
        runCatching { http.send("POST", url, requestHeaders(), body).close() }
    }

    private suspend fun request(method: String, params: JsonObject, initializing: Boolean = false, retried: Boolean = false): JsonObject {
        val id = nextId++
        val body = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
        }.toString()
        val response = withContext(Dispatchers.IO) {
            try {
                http.send("POST", url, requestHeaders(), body)
            } catch (e: IOException) {
                throw McpException("تعذّر الوصول إلى الخادم (${e.javaClass.simpleName}). تأكد من الإنترنت والرابط.", e)
            } catch (e: IllegalArgumentException) {
                throw McpException("الرابط غير صالح. يجب أن يبدأ بـ https://", e)
            }
        }
        response.use { r ->
            if (initializing) r.headers["mcp-session-id"]?.let { sessionId = it }
            if (r.code == 404 && sessionId != null && !initializing && !retried) {
                // The server forgot our session: start a new one and try once more.
                connected = false
                ensureConnected()
                return request(method, params, retried = true)
            }
            if (r.code == 401 && auth != null && !retried && auth.refresh()) {
                return request(method, params, initializing, retried = true)
            }
            if (r.code == 401 && auth != null) throw McpException("انتهى تسجيل الدخول لهذا الموصل. اضغط «تسجيل الدخول» مرة أخرى.")
            if (r.code !in 200..299) throw McpException(httpError(r.code, runCatching { r.text() }.getOrDefault("")))
            val message = withContext(Dispatchers.IO) {
                if (r.contentType.startsWith("text/event-stream")) readStream(r, id) else parse(r.text())
            } ?: throw McpException("لم يرد الخادم على الطلب ($method).")
            message["error"]?.takeIf { it !is JsonNull }?.jsonObject?.let { e ->
                val text = e["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                throw McpException("رفض الخادم الطلب: ${text.take(200)}")
            }
            return message["result"]?.jsonObject ?: JsonObject(emptyMap())
        }
    }

    /** Reads server-sent events until the answer to request [id] arrives. */
    private fun readStream(r: HttpResponse, id: Int): JsonObject? {
        val data = StringBuilder()
        while (true) {
            val line = r.body.readLine() ?: break
            when {
                line.isEmpty() -> {
                    if (data.isNotEmpty()) {
                        val msg = parse(data.toString())
                        data.clear()
                        if (msg != null && msg["id"]?.jsonPrimitive?.intOrNull == id && ("result" in msg || "error" in msg)) return msg
                    }
                }
                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.removePrefix("data:").removePrefix(" "))
                }
            }
        }
        if (data.isNotEmpty()) parse(data.toString())?.let { if (it["id"]?.jsonPrimitive?.intOrNull == id) return it }
        return null
    }

    private fun parse(text: String): JsonObject? = runCatching {
        when (val e = Json.parseToJsonElement(text)) {
            is JsonObject -> e
            else -> e.jsonArray.firstOrNull { it is JsonObject && "id" in it.jsonObject }?.jsonObject
        }
    }.getOrNull()

    companion object {
        const val PROTOCOL_VERSION = "2025-11-25"
        private const val MAX_RESULT = 8_000

        fun parseTool(o: JsonObject): McpTool? {
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val ann = o["annotations"] as? JsonObject
            return McpTool(
                name = name,
                title = (o["title"] ?: ann?.get("title"))?.jsonPrimitive?.contentOrNull,
                description = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                inputSchema = o["inputSchema"] as? JsonObject,
                readOnly = ann?.get("readOnlyHint")?.jsonPrimitive?.booleanOrNull == true,
            )
        }

        /** The text the model sees: text parts joined, other parts named, structured data as JSON. */
        fun toolResult(result: JsonObject): ToolResult {
            val isError = result["isError"]?.jsonPrimitive?.booleanOrNull == true
            val parts = result["content"]?.let { c -> runCatching { c.jsonArray }.getOrNull() }.orEmpty().map { p ->
                val o = p as? JsonObject ?: return@map ""
                when (o["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> o["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    "image" -> "[صورة]"
                    "audio" -> "[صوت]"
                    "resource_link" -> "[رابط: ${o["uri"]?.jsonPrimitive?.contentOrNull.orEmpty()}]"
                    "resource" -> (o["resource"] as? JsonObject)?.let { r -> r["text"]?.jsonPrimitive?.contentOrNull ?: "[ملف: ${r["uri"]?.jsonPrimitive?.contentOrNull.orEmpty()}]" }.orEmpty()
                    else -> ""
                }
            }.filter { it.isNotBlank() }
            val text = parts.joinToString("\n").ifBlank { result["structuredContent"]?.toString().orEmpty() }.ifBlank { "(بلا نتيجة)" }
            return ToolResult(if (text.length > MAX_RESULT) text.take(MAX_RESULT) + "\n…(اقتُطع الباقي)" else text, isError)
        }

        fun httpError(code: Int, body: String): String = when (code) {
            401 -> "الخادم رفض المفتاح (401). تأكد من مفتاح الوصول وصلاحياته."
            403 -> "الخادم منع الوصول (403). قد تنقص المفتاح صلاحيات، أو الخدمة غير متاحة من بلدك."
            404 -> "لا يوجد خادم MCP على هذا الرابط (404)."
            405 -> "الرابط لا يقبل اتصال MCP (405). تأكد أنه رابط Streamable HTTP."
            429 -> "تجاوزت حد الطلبات على هذا الخادم. انتظر قليلاً."
            in 500..599 -> "الخادم متعطل مؤقتاً ($code)."
            else -> "خطأ من الخادم (رمز $code)."
        } + body.trim().take(120).let { if (it.isEmpty() || it.startsWith("<")) "" else "\n$it" }
    }
}
