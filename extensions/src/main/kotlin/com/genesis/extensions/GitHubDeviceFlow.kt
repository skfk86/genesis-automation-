package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException

/**
 * Sign in to GitHub with one tap, the way GitHub's own CLI does on a phone or TV (OAuth "device flow").
 * GitHub does not let apps register themselves, so this needs the Client ID of GENESIS's GitHub
 * OAuth App ([Catalog.GITHUB_CLIENT_ID]). A Client ID is public: no secret ships in the app.
 *
 * 1. [start] asks GitHub for a short code (like "ABCD-1234").
 * 2. The person opens github.com/login/device, pastes the code and taps Authorize.
 * 3. [await] waits for GitHub to hand over the token.
 */
class GitHubDeviceFlow(
    private val clientId: String,
    private val http: HttpTransport = UrlConnectionTransport(20_000),
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    class Code(val userCode: String, val verificationUri: String, val deviceCode: String, val intervalSec: Long, val expiresAt: Long)

    suspend fun start(scope: String = SCOPE, now: Long = System.currentTimeMillis()): Code = withContext(Dispatchers.IO) {
        val o = post(DEVICE_URL, listOf("client_id" to clientId, "scope" to scope))
            ?: throw McpException("لم يقبل GitHub طلب تسجيل الدخول. تأكد أن خاصية Device Flow مفعّلة في تطبيق GitHub الخاص بـ GENESIS.")
        val user = o.str("user_code") ?: throw McpException("رد GitHub غير مفهوم (${o.str("error") ?: "بلا رمز"}).")
        Code(
            userCode = user,
            verificationUri = o.str("verification_uri") ?: "https://github.com/login/device",
            deviceCode = o.str("device_code") ?: throw McpException("رد GitHub غير مكتمل."),
            intervalSec = o["interval"]?.jsonPrimitive?.longOrNull ?: 5,
            expiresAt = now + (o["expires_in"]?.jsonPrimitive?.longOrNull ?: 900) * 1000,
        )
    }

    /** Waits until the person authorizes (or refuses, or the code runs out). [mcpUrl] is kept with the tokens. */
    suspend fun await(code: Code, mcpUrl: String, clock: () -> Long = System::currentTimeMillis): OAuthTokens {
        var interval = code.intervalSec.coerceAtLeast(1)
        while (clock() < code.expiresAt) {
            sleep(interval * 1000)
            val o = withContext(Dispatchers.IO) {
                post(TOKEN_URL, listOf("client_id" to clientId, "device_code" to code.deviceCode, "grant_type" to GRANT))
            } ?: continue
            o.str("access_token")?.let { token ->
                val expires = o["expires_in"]?.jsonPrimitive?.longOrNull?.let { clock() + it * 1000 } ?: 0
                return OAuthTokens(token, o.str("refresh_token"), expires, TOKEN_URL, clientId, null, mcpUrl)
            }
            when (o.str("error")) {
                "authorization_pending", null -> {}
                "slow_down" -> interval = (o["interval"]?.jsonPrimitive?.longOrNull ?: (interval + 5))
                "access_denied" -> throw McpException("ألغيتَ تسجيل الدخول إلى GitHub.")
                "expired_token" -> throw McpException("انتهت صلاحية الرمز قبل الموافقة. اضغط تسجيل الدخول مرة أخرى.")
                else -> throw McpException("رفض GitHub تسجيل الدخول (${o.str("error")}).")
            }
        }
        throw McpException("انتهت مهلة الرمز قبل الموافقة. اضغط تسجيل الدخول مرة أخرى.")
    }

    private fun post(url: String, params: List<Pair<String, String>>): JsonObject? {
        val (status, text) = try {
            http.send("POST", url, mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"), McpOAuth.form(params))
                .use { it.code to it.text() }
        } catch (e: IOException) { throw McpException("تعذّر الوصول إلى GitHub (${e.javaClass.simpleName}).", e) }
        if (status !in 200..299) return null
        return runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    companion object {
        const val DEVICE_URL = "https://github.com/login/device/code"
        const val TOKEN_URL = "https://github.com/login/oauth/access_token"
        const val GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        /** What the GitHub MCP server's tools need: repositories, issues, pull requests, and org membership. */
        const val SCOPE = "repo read:org read:user notifications"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
