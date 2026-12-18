package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

data class ToolCall(val id: String, val name: String, val args: JsonObject)

/** The conversation the loop keeps with the model, in a provider-neutral form. */
sealed class Msg {
    data class User(val text: String) : Msg()
    data class Assistant(val text: String, val calls: List<ToolCall>) : Msg()
    data class Results(val results: List<Pair<ToolCall, ToolResult>>) : Msg()
}

class ModelTurn(val text: String, val calls: List<ToolCall>)

/** A model failure with a short Arabic explanation; [code] is the HTTP status or the provider's error code. */
class ModelException(val userMessage: String, val code: String? = null, cause: Throwable? = null) : Exception(userMessage, cause)

/** A model that can call tools. The AI is replaceable: each provider only translates the messages. */
interface ToolChatModel {
    val label: String
    suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int = 1_500): ModelTurn
}

private fun parseArgs(raw: String?): JsonObject =
    runCatching { Json.parseToJsonElement(raw ?: "{}").jsonObject }.getOrDefault(JsonObject(emptyMap()))

private suspend fun post(http: HttpTransport, url: String, headers: Map<String, String>, body: String, label: String): Pair<Int, String> =
    withContext(Dispatchers.IO) {
        try {
            http.send("POST", url, headers + ("Content-Type" to "application/json"), body).use { it.code to it.text() }
        } catch (e: IOException) {
            throw ModelException("تعذّر الوصول إلى $label (${e.javaClass.simpleName}). تأكد من الإنترنت.", cause = e)
        }
    }

private fun httpWhy(label: String, code: Int): String = when (code) {
    401 -> "مفتاح $label غير صالح أو محذوف."
    403 -> "رفض $label الطلب (403). غالباً الخدمة غير متاحة من بلدك أو شبكتك، أو الحساب مقيّد."
    404 -> "النموذج غير متاح في $label حالياً."
    413 -> "الطلب طويل جداً على $label. قلّل الموصلات المفعّلة."
    429 -> "تجاوزت حد الاستخدام في $label. انتظر دقيقة ثم أعد المحاولة."
    in 500..599 -> "خدمة $label متعطلة مؤقتاً. حاول بعد قليل."
    else -> "خطأ من $label (رمز $code)."
}

/** OpenAI-style chat completions with tools (Groq, and any compatible provider). */
class OpenAiCompatChat(
    private val endpoint: String,
    private val apiKey: String,
    private val model: String,
    override val label: String,
    private val http: HttpTransport = UrlConnectionTransport(),
    /** Extra request fields for this provider (Groq's reasoning settings). */
    private val extra: JsonObject = JsonObject(emptyMap()),
) : ToolChatModel {

    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        val body = requestBody(model, system, history, tools, maxTokens, extra)
        var (code, text) = post(http, endpoint, mapOf("Authorization" to "Bearer $apiKey"), body, label)
        // Groq answers 400 tool_use_failed when the model wrote a broken tool call: one retry.
        if (code == 400 && "tool_use_failed" in text) {
            val again = post(http, endpoint, mapOf("Authorization" to "Bearer $apiKey"), body, label)
            code = again.first; text = again.second
        }
        if (code !in 200..299) throw ModelException(httpWhy(label, code) + apiMessage(text)?.let { "\n$it" }.orEmpty(), code.toString())
        return parse(text)
    }

    companion object {
        fun requestBody(model: String, system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int, extra: JsonObject = JsonObject(emptyMap())): String = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                for (m in history) when (m) {
                    is Msg.User -> addJsonObject { put("role", "user"); put("content", m.text) }
                    is Msg.Assistant -> addJsonObject {
                        put("role", "assistant")
                        put("content", m.text)
                        if (m.calls.isNotEmpty()) putJsonArray("tool_calls") {
                            m.calls.forEach { c ->
                                addJsonObject {
                                    put("id", c.id); put("type", "function")
                                    putJsonObject("function") { put("name", c.name); put("arguments", c.args.toString()) }
                                }
                            }
                        }
                    }
                    is Msg.Results -> m.results.forEach { (c, r) ->
                        addJsonObject { put("role", "tool"); put("tool_call_id", c.id); put("content", r.text) }
                    }
                }
            }
            if (tools.isNotEmpty()) {
                putJsonArray("tools") {
                    tools.forEach { t ->
                        addJsonObject {
                            put("type", "function")
                            putJsonObject("function") { put("name", t.name); put("description", t.description.take(1_000)); put("parameters", t.inputSchema) }
                        }
                    }
                }
                put("tool_choice", "auto")
            }
            put("max_completion_tokens", maxTokens)
            put("temperature", 0.2)
            extra.forEach { (k, v) -> put(k, v) }
        }.toString()

        fun parse(raw: String): ModelTurn {
            val msg = runCatching { Json.parseToJsonElement(raw).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject }
                .getOrNull() ?: throw ModelException("رد غير مفهوم من النموذج.")
            val text = msg["content"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty().trim()
            val calls = (msg["tool_calls"] as? JsonArray).orEmpty().mapIndexedNotNull { i, c ->
                val o = c as? JsonObject ?: return@mapIndexedNotNull null
                val f = o["function"] as? JsonObject ?: return@mapIndexedNotNull null
                val name = f["name"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
                ToolCall(o["id"]?.jsonPrimitive?.contentOrNull ?: "call_$i", name, parseArgs(f["arguments"]?.jsonPrimitive?.contentOrNull))
            }
            return ModelTurn(text, calls)
        }

        fun apiMessage(raw: String): String? = runCatching {
            Json.parseToJsonElement(raw).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.contentOrNull?.take(160)
        }.getOrNull()
    }
}

/** Anthropic's Messages API with tools (Claude). */
class AnthropicChat(
    private val apiKey: String,
    private val model: String,
    private val http: HttpTransport = UrlConnectionTransport(),
) : ToolChatModel {
    override val label = "Claude"

    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        val (code, text) = post(http, ENDPOINT, mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
            requestBody(model, system, history, tools, maxTokens), label)
        if (code !in 200..299) throw ModelException(httpWhy(label, code) + OpenAiCompatChat.apiMessage(text)?.let { "\n$it" }.orEmpty(), code.toString())
        return parse(text)
    }

    companion object {
        const val ENDPOINT = "https://api.anthropic.com/v1/messages"

        fun requestBody(model: String, system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): String = buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("system", system)
            if (tools.isNotEmpty()) putJsonArray("tools") {
                tools.forEach { t -> addJsonObject { put("name", t.name); put("description", t.description.take(1_000)); put("input_schema", t.inputSchema) } }
            }
            putJsonArray("messages") {
                for (m in history) when (m) {
                    is Msg.User -> addJsonObject { put("role", "user"); put("content", m.text) }
                    is Msg.Assistant -> addJsonObject {
                        put("role", "assistant")
                        put("content", buildJsonArray {
                            if (m.text.isNotBlank()) addJsonObject { put("type", "text"); put("text", m.text) }
                            m.calls.forEach { c -> addJsonObject { put("type", "tool_use"); put("id", c.id); put("name", c.name); put("input", c.args) } }
                        })
                    }
                    is Msg.Results -> addJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            m.results.forEach { (c, r) ->
                                addJsonObject { put("type", "tool_result"); put("tool_use_id", c.id); put("content", r.text); if (r.isError) put("is_error", true) }
                            }
                        })
                    }
                }
            }
        }.toString()

        fun parse(raw: String): ModelTurn {
            val blocks = runCatching { Json.parseToJsonElement(raw).jsonObject["content"]!!.jsonArray }.getOrNull()
                ?: throw ModelException("رد غير مفهوم من Claude.")
            val text = StringBuilder()
            val calls = mutableListOf<ToolCall>()
            blocks.forEach { b ->
                val o = b as? JsonObject ?: return@forEach
                when (o["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> text.append(o["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    "tool_use" -> calls += ToolCall(
                        o["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        (o["input"] as? JsonObject) ?: JsonObject(emptyMap()),
                    )
                }
            }
            return ModelTurn(text.toString().trim(), calls)
        }
    }
}
