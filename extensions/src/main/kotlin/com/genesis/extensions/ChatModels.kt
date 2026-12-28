package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    /** [image] is a JPEG (a screenshot), sent only to models that can see ([ToolChatModel.vision]). */
    class User(val text: String, val image: ByteArray? = null) : Msg() {
        override fun equals(other: Any?) = other is User && other.text == text && other.image.contentEquals(image)
        override fun hashCode() = text.hashCode() * 31 + (image?.contentHashCode() ?: 0)
        override fun toString() = "User(text=$text${image?.let { ", image=${it.size} bytes" } ?: ""})"
    }
    data class Assistant(val text: String, val calls: List<ToolCall>) : Msg()
    data class Results(val results: List<Pair<ToolCall, ToolResult>>) : Msg()
}

class ModelTurn(val text: String, val calls: List<ToolCall>)

/** A model failure with a short Arabic explanation; [code] is the HTTP status or the provider's error code. */
class ModelException(val userMessage: String, val code: String? = null, cause: Throwable? = null) : Exception(userMessage, cause)

/** A model that can call tools. The AI is replaceable: each provider only translates the messages. */
interface ToolChatModel {
    val label: String
    /** True when the model reads images: the phone operator then sends a screenshot with each screen. */
    val vision: Boolean get() = false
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

/**
 * Provider errors in plain Arabic. The provider's own English text is shown only when nothing
 * better is known: a rate limit or a bad key says what to do, not the raw message.
 */
object ModelErrors {
    fun text(label: String, code: Int, apiMessage: String?): String {
        val m = apiMessage.orEmpty()
        return when {
            code == 401 && ("Malformed" in m || "invisible" in m || "unicode" in m) ->
                "مفتاح $label فيه مسافة أو حرف مخفي التصق معه. احذفه من الإعدادات ← الذكاء الاصطناعي والصقه مرة أخرى."
            code == 401 -> "مفتاح $label غير صالح أو محذوف. انسخ مفتاحاً جديداً من موقع $label والصقه في الإعدادات ← الذكاء الاصطناعي."
            code == 429 && ("per day" in m || "(TPD)" in m || "(RPD)" in m) ->
                "انتهى استخدامك المجاني اليومي في $label لهذا النموذج. جرّب غداً، أو اختر نموذجاً آخر من الإعدادات ← الذكاء الاصطناعي."
            code == 429 || (code == 413 && "rate_limit" in m) ->
                "وصلتَ لحد $label المجاني في هذه الدقيقة. انتظر دقيقة وأعد الطلب."
            code in setOf(403, 404, 413) || code >= 500 -> httpWhy(label, code)
            m.isBlank() -> httpWhy(label, code)
            else -> httpWhy(label, code) + "\n" + m.take(160)
        }
    }

    /** "Please try again in 7.5s" / "in 1m2.3s" / "in 450ms" → seconds, or null. */
    fun retryAfterSeconds(message: String?): Double? {
        val m = Regex("""try again in\s+(?:(\d+)m)?(?:([\d.]+)s|(\d+)ms)""").find(message ?: return null) ?: return null
        val min = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val sec = m.groupValues[2].toDoubleOrNull() ?: 0.0
        val ms = m.groupValues[3].toDoubleOrNull() ?: 0.0
        return min * 60 + sec + ms / 1000
    }

    /**
     * Other Groq models to try when this one hits its limit: each Groq model has its own free
     * per-minute and per-day allowance, so the next one usually answers at once.
     */
    fun groqFallbacks(model: String): List<String> =
        listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.3-70b-versatile")
            .let { all -> if (model in all) all.drop(all.indexOf(model) + 1) + all.take(all.indexOf(model)) else all.drop(1).filter { it != model } }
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
    /** Models of the same provider tried in turn when [model] is over its rate limit. */
    private val fallbackModels: List<String> = emptyList(),
    override val vision: Boolean = false,
) : ToolChatModel {

    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        var limited: ModelException? = null
        for (m in listOf(model) + fallbackModels) {
            try {
                return turnWith(m, system, history, tools, maxTokens)
            } catch (e: ModelException) {
                // Only a rate limit moves on to the next model; any other failure is real.
                if (e.code != "429" && e.code != "413") throw e
                limited = limited ?: e
            }
        }
        throw limited!!
    }

    private suspend fun turnWith(m: String, system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        // Reasoning fields are for gpt-oss only; other models reject them.
        val fields = if (m == model || m.startsWith("openai/gpt-oss")) extra else JsonObject(emptyMap())
        // Fallback models of the same provider may not read images: only the chosen one gets them.
        val body = requestBody(m, system, history, tools, maxTokens, fields, vision = vision && m == model)
        val auth = mapOf("Authorization" to "Bearer $apiKey")
        var (code, text) = post(http, endpoint, auth, body, label)
        // Groq answers 400 tool_use_failed when the model wrote a broken tool call: one retry.
        if (code == 400 && "tool_use_failed" in text) {
            val again = post(http, endpoint, auth, body, label)
            code = again.first; text = again.second
        }
        // A short per-minute wait ("try again in 6s") is cheaper than a weaker model: wait once.
        if (code == 429) ModelErrors.retryAfterSeconds(fullMessage(text))?.takeIf { it <= MAX_WAIT_S }?.let { s ->
            delay((s * 1000).toLong() + 300)
            val again = post(http, endpoint, auth, body, label)
            code = again.first; text = again.second
        }
        if (code !in 200..299) throw ModelException(ModelErrors.text(label, code, fullMessage(text)), code.toString())
        return parse(text)
    }

    companion object {
        fun requestBody(
            model: String, system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int,
            extra: JsonObject = JsonObject(emptyMap()), vision: Boolean = false,
        ): String = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                for (m in history) when (m) {
                    is Msg.User -> addJsonObject {
                        put("role", "user")
                        val img = m.image
                        if (vision && img != null) putJsonArray("content") {
                            addJsonObject { put("type", "text"); put("text", m.text) }
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(img)) }
                            }
                        } else put("content", m.text)
                    }
                    is Msg.Assistant -> addJsonObject {
                        put("role", "assistant")
                        put("content", m.text)
                        if (m.calls.isNotEmpty()) putJsonArray("tool_calls") {
                            m.calls.forEach { c ->
                                addJsonObject {
                                    put("id", ToolIds.short(c.id)); put("type", "function")
                                    putJsonObject("function") { put("name", c.name); put("arguments", c.args.toString()) }
                                }
                            }
                        }
                    }
                    is Msg.Results -> m.results.forEach { (c, r) ->
                        addJsonObject { put("role", "tool"); put("tool_call_id", ToolIds.short(c.id)); put("content", r.text) }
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

        fun apiMessage(raw: String): String? = fullMessage(raw)?.take(160)

        fun fullMessage(raw: String): String? = runCatching {
            Json.parseToJsonElement(raw).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.contentOrNull
        }.getOrNull()

        /** The longest a rate limit is waited out before trying another model. */
        const val MAX_WAIT_S = 12.0
    }
}

/** Anthropic's Messages API with tools (Claude). */
class AnthropicChat(
    private val apiKey: String,
    private val model: String,
    private val http: HttpTransport = UrlConnectionTransport(),
) : ToolChatModel {
    override val label = "Claude"
    override val vision = true

    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        val (code, text) = post(http, ENDPOINT, mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
            requestBody(model, system, history, tools, maxTokens), label)
        if (code !in 200..299) throw ModelException(ModelErrors.text(label, code, OpenAiCompatChat.fullMessage(text)), code.toString())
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
                    is Msg.User -> addJsonObject {
                        put("role", "user")
                        val img = m.image
                        if (img != null) putJsonArray("content") {
                            addJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64"); put("media_type", "image/jpeg")
                                    put("data", java.util.Base64.getEncoder().encodeToString(img))
                                }
                            }
                            addJsonObject { put("type", "text"); put("text", m.text) }
                        } else put("content", m.text)
                    }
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

/**
 * Which models read images, by name: Gemini, Claude, GPT-4o/4.1/5, Llama 4, Qwen-VL, Pixtral, and any
 * name that says vision or "-vl". Unknown models count as text-only, so they never get an image they
 * would refuse.
 */
object VisionModels {
    private val SEES = Regex(
        "gemini|claude|gpt-4o|gpt-4\\.1|gpt-5|o4-mini|llama-4|llama4|vision|[-_/.]vl\\b|-vl-|qwen2\\.5-vl|qwen-vl|qwen3-vl|pixtral|mistral-small-3|gemma-3|kimi-vl|glm-4\\.\\dv|internvl|molmo",
        RegexOption.IGNORE_CASE,
    )
    private val TEXT_ONLY = Regex("gpt-oss|deepseek|-coder|embed|whisper|tts", RegexOption.IGNORE_CASE)

    fun supports(model: String): Boolean = SEES.containsMatchIn(model) && !TEXT_ONLY.containsMatchIn(model)
}

/**
 * Tool-call ids as every OpenAI-style provider accepts them. Mistral demands exactly 9 letters or
 * digits, and after an automatic switch the history holds ids another provider made ("call_abc…",
 * "fc_…"). The same id always maps to the same short id, so calls and their results still match.
 */
object ToolIds {
    private val OK = Regex("^[A-Za-z0-9]{9}$")
    fun short(id: String): String {
        if (OK.matches(id)) return id
        val h = id.hashCode().toLong() and 0xffffffffL
        return "t" + h.toString(36).padStart(8, '0')
    }
}

/** Builds and validates the chat completions URL of a user-configured OpenAI-compatible provider. */
object CustomEndpoint {
    const val RUNCOMPUTER_URL = "https://api.runcomputer.id/v1"
    const val RUNCOMPUTER_MODEL = "deepseek-v4.1-flash"

    /** "https://api.x.com/v1" -> ".../v1/chat/completions"; only https addresses without whitespace are accepted. */
    fun chatUrl(base: String?): String? {
        val b = base?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://") && it.length > 10 && !it.any(Char::isWhitespace) } ?: return null
        return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
    }
}
