package com.genesis.extensions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Where the access token for a connector comes from, and how to renew it. */
interface TokenSource {
    fun authorization(): String?
    /** Called after a 401: renew the token if possible. True if a new one is ready. */
    suspend fun refresh(): Boolean = false
}

/** What one-tap sign-in saved for a connector (kept encrypted by the app). */
@Serializable
data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    /** Epoch millis, or 0 when the server did not say. */
    val expiresAt: Long = 0,
    val tokenEndpoint: String,
    val clientId: String,
    val clientSecret: String? = null,
    val resource: String,
)

/** The server's sign-in endpoints, found from the MCP URL. */
data class AuthServer(
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val registrationEndpoint: String?,
    val scopes: List<String>,
)

/** A sign-in that has started: open [url] in the browser, then wait for the code. */
class PendingSignIn(
    val url: String,
    val redirectUri: String,
    val state: String,
    val verifier: String,
    val server: AuthServer,
    val clientId: String,
    val clientSecret: String?,
    val resource: String,
)

/**
 * One-tap sign-in for MCP servers, as the MCP authorization spec describes: OAuth 2.1 with PKCE,
 * the server's protected-resource metadata to find its sign-in server, and dynamic client
 * registration so GENESIS needs no account with each service. The browser comes back to a
 * one-time loopback address on the phone (http://127.0.0.1:port), the way native apps sign in.
 * Nothing goes through any GENESIS server.
 */
class McpOAuth(private val http: HttpTransport = UrlConnectionTransport(20_000)) {

    private val json = Json { ignoreUnknownKeys = true }

    /** Finds the sign-in server for [mcpUrl]; null when the server does not offer OAuth. */
    suspend fun discover(mcpUrl: String): AuthServer? = withContext(Dispatchers.IO) {
        val uri = URI(mcpUrl)
        val origin = "${uri.scheme}://${uri.authority}"
        // 1. The server names its metadata in the 401 answer.
        val fromHeader = runCatching {
            http.send("POST", mcpUrl, mapOf("Content-Type" to "application/json", "Accept" to "application/json, text/event-stream"),
                """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"${McpClient.PROTOCOL_VERSION}","capabilities":{},"clientInfo":{"name":"GENESIS","version":"1.0"}}}""")
                .use { r -> if (r.code == 401) resourceMetadataUrl(r.headers["www-authenticate"]) else null }
        }.getOrNull()
        val path = uri.path.trimEnd('/')
        val prmUrls = listOfNotNull(fromHeader, "$origin/.well-known/oauth-protected-resource$path", "$origin/.well-known/oauth-protected-resource").distinct()
        var prm: JsonObject? = null
        for (u in prmUrls) { prm = getJson(u); if (prm != null) break }
        val issuer = prm?.get("authorization_servers")?.let { runCatching { it.jsonArray.first().jsonPrimitive.contentOrNull }.getOrNull() } ?: origin
        val prmScopes = prm?.get("scopes_supported")?.let { runCatching { it.jsonArray.mapNotNull { s -> s.jsonPrimitive.contentOrNull } }.getOrNull() }
        val asMeta = authServerMetadata(issuer) ?: return@withContext null
        val authz = asMeta["authorization_endpoint"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val token = asMeta["token_endpoint"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        AuthServer(
            authorizationEndpoint = authz,
            tokenEndpoint = token,
            registrationEndpoint = asMeta["registration_endpoint"]?.jsonPrimitive?.contentOrNull,
            scopes = prmScopes ?: asMeta["scopes_supported"]?.let { runCatching { it.jsonArray.mapNotNull { s -> s.jsonPrimitive.contentOrNull } }.getOrNull() }.orEmpty(),
        )
    }

    /** Registers GENESIS with the server (dynamic client registration) and builds the sign-in link. */
    suspend fun start(mcpUrl: String, server: AuthServer, redirectUri: String): PendingSignIn = withContext(Dispatchers.IO) {
        val reg = server.registrationEndpoint
            ?: throw McpException("هذه الخدمة لا تسمح بتسجيل التطبيقات تلقائياً، فلا يمكن الدخول بضغطة. استخدم مفتاحاً بدلاً من ذلك.")
        val body = buildJsonObject {
            put("client_name", "GENESIS")
            putJsonArray("redirect_uris") { add(kotlinx.serialization.json.JsonPrimitive(redirectUri)) }
            putJsonArray("grant_types") { add(kotlinx.serialization.json.JsonPrimitive("authorization_code")); add(kotlinx.serialization.json.JsonPrimitive("refresh_token")) }
            putJsonArray("response_types") { add(kotlinx.serialization.json.JsonPrimitive("code")) }
            put("token_endpoint_auth_method", "none")
            put("application_type", "native")
        }.toString()
        val (code, text) = try {
            http.send("POST", reg, mapOf("Content-Type" to "application/json", "Accept" to "application/json"), body).use { it.code to it.text() }
        } catch (e: IOException) { throw McpException("تعذّر الوصول إلى خادم تسجيل الدخول (${e.javaClass.simpleName}).", e) }
        if (code !in 200..299) throw McpException("رفضت الخدمة تسجيل GENESIS (رمز $code).")
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: throw McpException("رد غير مفهوم من خادم تسجيل الدخول.")
        val clientId = o["client_id"]?.jsonPrimitive?.contentOrNull ?: throw McpException("لم تُرجع الخدمة رقم تطبيق (client_id).")
        val secret = o["client_secret"]?.jsonPrimitive?.contentOrNull
        val verifier = random(48)
        val state = random(24)
        val params = buildList {
            add("response_type" to "code"); add("client_id" to clientId); add("redirect_uri" to redirectUri)
            add("code_challenge" to challenge(verifier)); add("code_challenge_method" to "S256")
            add("state" to state); add("resource" to mcpUrl)
            if (server.scopes.isNotEmpty()) add("scope" to server.scopes.joinToString(" "))
        }
        val sep = if ('?' in server.authorizationEndpoint) "&" else "?"
        PendingSignIn(server.authorizationEndpoint + sep + form(params), redirectUri, state, verifier, server, clientId, secret, mcpUrl)
    }

    /** Trades the code the browser brought back for tokens. */
    suspend fun finish(p: PendingSignIn, code: String, now: Long = System.currentTimeMillis()): OAuthTokens = withContext(Dispatchers.IO) {
        val params = buildList {
            add("grant_type" to "authorization_code"); add("code" to code); add("redirect_uri" to p.redirectUri)
            add("client_id" to p.clientId); add("code_verifier" to p.verifier); add("resource" to p.resource)
            p.clientSecret?.let { add("client_secret" to it) }
        }
        tokenRequest(p.server.tokenEndpoint, params, now)?.let { t ->
            OAuthTokens(t.first, t.second, t.third, p.server.tokenEndpoint, p.clientId, p.clientSecret, p.resource)
        } ?: throw McpException("لم يكتمل تسجيل الدخول: رفضت الخدمة الرمز.")
    }

    /** New tokens from the refresh token, or null if the person must sign in again. */
    suspend fun refresh(t: OAuthTokens, now: Long = System.currentTimeMillis()): OAuthTokens? = withContext(Dispatchers.IO) {
        val rt = t.refreshToken ?: return@withContext null
        val params = buildList {
            add("grant_type" to "refresh_token"); add("refresh_token" to rt); add("client_id" to t.clientId); add("resource" to t.resource)
            t.clientSecret?.let { add("client_secret" to it) }
        }
        tokenRequest(t.tokenEndpoint, params, now)?.let { n -> t.copy(accessToken = n.first, refreshToken = n.second ?: rt, expiresAt = n.third) }
    }

    private fun tokenRequest(endpoint: String, params: List<Pair<String, String>>, now: Long): Triple<String, String?, Long>? {
        val (code, text) = try {
            http.send("POST", endpoint, mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"), form(params))
                .use { it.code to it.text() }
        } catch (e: IOException) { throw McpException("تعذّر الوصول إلى خادم تسجيل الدخول (${e.javaClass.simpleName}).", e) }
        if (code !in 200..299) return null
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val access = o["access_token"]?.jsonPrimitive?.contentOrNull ?: return null
        val expires = o["expires_in"]?.jsonPrimitive?.longOrNull?.let { now + it * 1000 } ?: 0
        return Triple(access, o["refresh_token"]?.jsonPrimitive?.contentOrNull, expires)
    }

    private fun authServerMetadata(issuer: String): JsonObject? {
        val u = URI(issuer)
        val origin = "${u.scheme}://${u.authority}"
        val path = u.path.trimEnd('/')
        val candidates = if (path.isEmpty()) listOf("$origin/.well-known/oauth-authorization-server", "$origin/.well-known/openid-configuration")
        else listOf("$origin/.well-known/oauth-authorization-server$path", "$origin/.well-known/openid-configuration$path", "$issuer/.well-known/openid-configuration")
        return candidates.firstNotNullOfOrNull { getJson(it) }
    }

    private fun getJson(url: String): JsonObject? = runCatching {
        http.send("GET", url, mapOf("Accept" to "application/json"), null).use { r ->
            if (r.code in 200..299) json.parseToJsonElement(r.text()).jsonObject else null
        }
    }.getOrNull()

    companion object {
        private val rng = SecureRandom()

        fun random(bytes: Int): String = ByteArray(bytes).also { rng.nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

        fun challenge(verifier: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun form(params: List<Pair<String, String>>) = params.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** `Bearer resource_metadata="https://…"` -> the URL. */
        fun resourceMetadataUrl(header: String?): String? =
            header?.let { Regex("resource_metadata=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
    }
}

/**
 * A one-time web address on the phone itself (http://127.0.0.1:port/callback) that the browser
 * returns to after sign-in. Only this app listens there, and only until one answer arrives.
 */
class LoopbackReceiver : AutoCloseable {
    private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    val redirectUri: String = "http://127.0.0.1:${server.localPort}/callback"

    /** Waits for the browser; returns the query parameters (code, state, or error). */
    suspend fun await(timeoutMs: Int = 5 * 60_000): Map<String, String> = withContext(Dispatchers.IO) {
        server.soTimeout = timeoutMs
        var result: Map<String, String>? = null
        while (result == null) {
            val socket = try { server.accept() } catch (e: SocketTimeoutException) {
                throw McpException("انتهى وقت تسجيل الدخول. حاول مرة أخرى.", e)
            }
            socket.use { s ->
                s.soTimeout = 10_000
                val line = s.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                val target = line.split(' ').getOrNull(1).orEmpty()
                val ok = target.startsWith("/callback")
                val q = if (ok) parseQuery(target.substringAfter('?', "")) else emptyMap()
                val done = ok && ("code" in q || "error" in q)
                val page = if (done && "code" in q) PAGE_OK else if (done) PAGE_FAIL else "not found"
                val bytes = page.toByteArray(Charsets.UTF_8)
                s.getOutputStream().write(("HTTP/1.1 ${if (ok) 200 else 404} OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes)
                s.getOutputStream().flush()
                if (done) result = q
            }
        }
        result
    }

    override fun close() { runCatching { server.close() } }

    companion object {
        fun parseQuery(q: String): Map<String, String> = q.split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

        private const val STYLE = "body{background:#141311;color:#F4F1EC;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:90vh;text-align:center}" +
            "b{color:#5EDBA6;font-size:22px}"
        private val PAGE_OK = "<!doctype html><html dir=rtl><meta name=viewport content='width=device-width'><style>$STYLE</style>" +
            "<body><div><b>تم تسجيل الدخول ✓</b><p>ارجع إلى GENESIS، يمكنك إغلاق هذه الصفحة.</p></div></body></html>"
        private val PAGE_FAIL = "<!doctype html><html dir=rtl><meta name=viewport content='width=device-width'><style>$STYLE</style>" +
            "<body><div><b>لم يكتمل تسجيل الدخول</b><p>ارجع إلى GENESIS وحاول مرة أخرى.</p></div></body></html>"
    }
}
