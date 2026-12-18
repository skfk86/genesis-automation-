package com.genesis.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URI

/** An AI failure with a short Arabic explanation for the user. */
class AiException(val userMessage: String, cause: Throwable? = null, val apiCode: String? = null, val httpCode: Int? = null) : Exception(userMessage, cause)

/**
 * Groq (very fast inference) with the user's own key, through its OpenAI-compatible
 * chat completions endpoint. Plain HttpURLConnection over HTTPS: no extra library.
 */
class GroqModel(
    private val apiKey: String,
    private val model: String = DEFAULT_MODEL,
    /** Any OpenAI-compatible chat endpoint: Groq, OpenRouter, Gemini, DeepSeek. */
    private val endpoint: String = ENDPOINT,
    private val label: String = "Groq",
) : PromptedModel() {

    override suspend fun ask(system: String, user: String, maxTokens: Long, json: Boolean): String {
        // Each Groq model has its own free per-minute allowance: when one is full, the next answers.
        val models = listOf(model) + if (endpoint == ENDPOINT) com.genesis.extensions.ModelErrors.groqFallbacks(model) else emptyList()
        var limited: AiException? = null
        for (m in models) {
            try {
                return askWith(m, system, user, maxTokens, json)
            } catch (e: AiException) {
                if (e.httpCode != 429) throw e
                limited = limited ?: e
            }
        }
        throw limited!!
    }

    private suspend fun askWith(m: String, system: String, user: String, maxTokens: Long, json: Boolean): String = try {
        call(requestBody(m, system, user, maxTokens, json))
    } catch (e: AiException) {
        // JSON mode rejects an answer that is not valid JSON (400 json_validate_failed): retry once
        // without it; the command parser still finds the JSON object in plain text.
        if (json && (e.apiCode == "json_validate_failed" || e.httpCode == 400)) call(requestBody(m, system, user, maxTokens, false)) else throw e
    }

    private suspend fun call(body: String): String = withContext(Dispatchers.IO) {
        val conn = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 30_000
            doOutput = true
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey") // keyless lane: none
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching { conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull().orEmpty()
                val (apiCode, apiMessage) = apiError(err)
                throw AiException(errorMessage(code, apiMessage, label), apiCode = apiCode, httpCode = code)
            }
            parseAnswer(label, conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } catch (e: AiException) {
            throw e
        } catch (e: java.io.IOException) {
            throw AiException("تعذّر الوصول إلى $label (${e.javaClass.simpleName}). تأكد من الإنترنت.", e)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
        /** Groq's recommended general model (successor of Llama 3.3 70B), with JSON mode. */
        const val DEFAULT_MODEL = "openai/gpt-oss-120b"

        fun requestBody(model: String, system: String, user: String, maxTokens: Long, json: Boolean): String = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", user) }
            }
            // Reasoning tokens count against this limit on gpt-oss, so leave room.
            put("max_completion_tokens", maxTokens * 2)
            put("temperature", 0.2)
            put("reasoning_effort", "low") // gpt-oss: low, medium (default) or high
            put("include_reasoning", false) // only the answer comes back: smaller and faster
            if (json) putJsonObject("response_format") { put("type", "json_object") }
        }.toString()

        fun parseAnswer(label: String, raw: String): String {
            val o: JsonObject = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw AiException("رد غير مفهوم من $label.")
            val text = runCatching {
                o["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.contentOrNull
            }.getOrNull()?.trim()
            if (text.isNullOrEmpty()) throw AiException("رد فارغ من $label.")
            return text
        }

        /** Groq errors look like {"error":{"message":"…","type":"…","code":"…"}}. */
        fun apiError(raw: String): Pair<String?, String?> = runCatching {
            val e = Json.parseToJsonElement(raw).jsonObject["error"]!!.jsonObject
            e["code"]?.jsonPrimitive?.contentOrNull to e["message"]?.jsonPrimitive?.contentOrNull
        }.getOrDefault(null to raw.take(200).ifBlank { null })

        fun errorMessage(code: Int, apiMessage: String? = null, label: String = "Groq"): String =
            com.genesis.extensions.ModelErrors.text(label, code, apiMessage)
    }
}
