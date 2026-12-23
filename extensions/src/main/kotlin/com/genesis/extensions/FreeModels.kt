package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder

/**
 * "Start free" with one tap: OpenRouter's official sign-in for apps (OAuth PKCE). The person
 * signs in on openrouter.ai (Google works), the browser comes back to the phone, and OpenRouter
 * hands GENESIS a key that belongs to that person. Nobody copies or pastes anything, and the
 * free models (openrouter/free) cost nothing.
 * Docs: https://openrouter.ai/docs/guides/overview/auth/oauth
 */
class OpenRouterSignIn(private val http: HttpTransport = UrlConnectionTransport()) {

    class Pending(val url: String, val verifier: String)

    /** The sign-in page for [callbackUrl] (a one-time address on the phone). */
    fun start(callbackUrl: String): Pending {
        val verifier = McpOAuth.random(48)
        val url = "$AUTH_URL?callback_url=${enc(callbackUrl)}&code_challenge=${McpOAuth.challenge(verifier)}&code_challenge_method=S256"
        return Pending(url, verifier)
    }

    /** Trades the code the browser brought back for the person's own key. */
    suspend fun finish(p: Pending, code: String): String = withContext(Dispatchers.IO) {
        if (code.isBlank()) throw ModelException("لم يكتمل تسجيل الدخول في OpenRouter. حاول مرة أخرى.")
        val body = buildJsonObject {
            put("code", code); put("code_verifier", p.verifier); put("code_challenge_method", "S256")
        }.toString()
        val (status, text) = try {
            http.send("POST", KEYS_URL, mapOf("Content-Type" to "application/json", "Accept" to "application/json"), body)
                .use { it.code to it.text() }
        } catch (e: IOException) {
            throw ModelException("تعذّر الوصول إلى OpenRouter (${e.javaClass.simpleName}). تأكد من الإنترنت.", cause = e)
        }
        if (status !in 200..299) throw ModelException("رفض OpenRouter إكمال تسجيل الدخول (رمز $status). حاول مرة أخرى.", status.toString())
        runCatching { Json.parseToJsonElement(text).jsonObject["key"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: throw ModelException("لم يُرجع OpenRouter مفتاحاً. حاول مرة أخرى.")
    }

    companion object {
        const val AUTH_URL = "https://openrouter.ai/auth"
        const val KEYS_URL = "https://openrouter.ai/api/v1/auth/keys"
        /** OpenRouter's router over its free models; it only picks ones that support the tools sent. */
        const val FREE_MODEL = "openrouter/free"
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }
}

/**
 * Several providers in a row (the person's main one first, then every other saved key): when one
 * is over its free limit, down, or refuses the key, the next one answers the same turn. Any other
 * failure (a bad request) is real and stops here.
 */
class FailoverChat(
    val chain: List<ToolChatModel>,
    /** Called when a backup answered instead of the main provider: (main label, backup label). */
    private val onSwitch: (String, String) -> Unit = { _, _ -> },
) : ToolChatModel {
    init { require(chain.isNotEmpty()) }

    val primary: ToolChatModel get() = chain.first()
    override val label: String get() = primary.label
    /** Screenshots are taken for the main provider; a text-only backup simply leaves the image out. */
    override val vision: Boolean get() = primary.vision

    override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
        var first: ModelException? = null
        for ((i, m) in chain.withIndex()) {
            try {
                val r = m.turn(system, history, tools, maxTokens)
                if (i > 0) onSwitch(primary.label, m.label)
                return r
            } catch (e: ModelException) {
                if (!switchable(e.code)) throw e
                first = first ?: e
            }
        }
        throw first!!
    }

    companion object {
        /** No answer (network), a key problem, not available here, too long, rate limit, or provider down. */
        fun switchable(code: String?): Boolean {
            val n = code?.toIntOrNull() ?: return code == null
            return n in setOf(401, 402, 403, 404, 408, 413, 429) || n >= 500
        }
    }
}
