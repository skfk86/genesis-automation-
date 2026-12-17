package com.genesis.extensions

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A fake service with MCP auth: protected-resource metadata, auth-server metadata, registration and tokens. */
private class FakeAuthServer : HttpTransport {
    val seen = mutableListOf<String>()
    var lastForm = ""
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
        seen += "$method $url"
        fun ok(b: String) = HttpResponse(200, mapOf("content-type" to "application/json"), b.reader().buffered())
        return when {
            url == "https://mcp.example.com/mcp" && method == "POST" ->
                HttpResponse(401, mapOf("www-authenticate" to "Bearer resource_metadata=\"https://mcp.example.com/.well-known/oauth-protected-resource/mcp\""), "".reader().buffered())
            url == "https://mcp.example.com/.well-known/oauth-protected-resource/mcp" ->
                ok("""{"resource":"https://mcp.example.com/mcp","authorization_servers":["https://auth.example.com"],"scopes_supported":["read","write"]}""")
            url == "https://auth.example.com/.well-known/oauth-authorization-server" ->
                ok("""{"authorization_endpoint":"https://auth.example.com/authorize","token_endpoint":"https://auth.example.com/token","registration_endpoint":"https://auth.example.com/register"}""")
            url == "https://auth.example.com/register" -> { assertTrue("\"token_endpoint_auth_method\":\"none\"" in body!!); ok("""{"client_id":"cid-1"}""") }
            url == "https://auth.example.com/token" -> {
                lastForm = body!!
                if ("grant_type=refresh_token" in body) ok("""{"access_token":"at-2","expires_in":3600}""")
                else ok("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":60}""")
            }
            else -> HttpResponse(404, emptyMap(), "".reader().buffered())
        }
    }
}

class OAuthAndCatalogTest {

    @Test fun signInFlow() = runTest {
        val server = FakeAuthServer()
        val oauth = McpOAuth(server)
        val auth = assertNotNull(oauth.discover("https://mcp.example.com/mcp"))
        assertEquals("https://auth.example.com/token", auth.tokenEndpoint)
        assertEquals(listOf("read", "write"), auth.scopes)
        val p = oauth.start("https://mcp.example.com/mcp", auth, "http://127.0.0.1:5555/callback")
        val q = LoopbackReceiver.parseQuery(URI(p.url).rawQuery)
        assertEquals("cid-1", q["client_id"]); assertEquals("S256", q["code_challenge_method"])
        assertEquals(McpOAuth.challenge(p.verifier), q["code_challenge"]); assertEquals("https://mcp.example.com/mcp", q["resource"])
        assertEquals("read write", q["scope"])
        val t = oauth.finish(p, "the-code", now = 1_000)
        assertEquals("at-1", t.accessToken); assertEquals(61_000, t.expiresAt)
        assertTrue("code_verifier=" in server.lastForm)
        val r = assertNotNull(oauth.refresh(t, now = 0))
        assertEquals("at-2", r.accessToken); assertEquals("rt-1", r.refreshToken)
    }

    @Test fun loopbackReceivesTheCode() = runTest {
        val rx = LoopbackReceiver()
        rx.use {
            val got = async(Dispatchers.IO) { rx.await(10_000) }
            val code = withContext(Dispatchers.IO) {
                (URI(rx.redirectUri + "?code=abc%20d&state=s1").toURL().openConnection() as HttpURLConnection).run {
                    val c = responseCode; inputStream.close(); c
                }
            }
            assertEquals(200, code)
            assertEquals(mapOf("code" to "abc d", "state" to "s1"), got.await())
        }
    }

    @Test fun clientRefreshesTokenOn401() = runTest {
        var token = "old"
        val transport = HttpTransport { _, _, headers, body ->
            val m = Regex("\"method\":\"([^\"]+)\"").find(body!!)!!.groupValues[1]
            val id = Regex("\"id\":(\\d+)").find(body)?.groupValues?.get(1)
            if (headers["Authorization"] != "Bearer new") HttpResponse(401, emptyMap(), "".reader().buffered())
            else if (id == null) HttpResponse(202, emptyMap(), "".reader().buffered())
            else HttpResponse(200, mapOf("content-type" to "application/json"),
                (if (m == "initialize") """{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":"x"}}""" else """{"jsonrpc":"2.0","id":$id,"result":{"tools":[]}}""").reader().buffered())
        }
        val client = McpClient("https://x/mcp", http = transport, auth = object : TokenSource {
            override fun authorization() = "Bearer $token"
            override suspend fun refresh(): Boolean { token = "new"; return true }
        })
        assertEquals(emptyList(), client.listTools())
    }

    @Test fun catalogIsConsistent() {
        Catalog.skills.forEach { e ->
            val s = Skills.parse(e.markdown)
            assertEquals(e.id, s.name)
            assertTrue(s.description.length > 40)
        }
        Catalog.bundles.forEach { b ->
            b.connectors.forEach { assertNotNull(Catalog.connector(it), it) }
            b.skills.forEach { assertNotNull(Catalog.skill(it), it) }
        }
        assertEquals(Catalog.connectors.size, Catalog.connectors.map { it.id }.toSet().size)
        assertTrue(Catalog.connectors.all { it.url.startsWith("https://") && it.auth.isNotEmpty() })
    }
}

class CommandsTest {
    @Test fun expandsSavedCommands() {
        val cmds = mapOf("صباح" to "ماذا فاتني؟ ثم لخص مهامي", "ترجم" to "ترجم إلى الإنجليزية: {النص}", "gh" to "Issues in \$ARGUMENTS")
        kotlin.test.assertEquals("ماذا فاتني؟ ثم لخص مهامي", Commands.expand("/صباح", cmds))
        kotlin.test.assertEquals("ترجم إلى الإنجليزية: كيف حالك", Commands.expand("/ترجم كيف حالك", cmds))
        kotlin.test.assertEquals("Issues in a/b", Commands.expand("/GH a/b", cmds))
        kotlin.test.assertEquals(null, Commands.expand("/غير_موجود", cmds))
        kotlin.test.assertEquals(null, Commands.expand("أرسل لأحمد", cmds))
        kotlin.test.assertEquals("خطة" to "رتب يومي", Commands.split("/خطة رتب يومي"))
        kotlin.test.assertTrue(Commands.validName("صباح_الخير"))
        kotlin.test.assertFalse(Commands.validName("خطة"))
        kotlin.test.assertFalse(Commands.validName("a b"))
    }
}

class CompactTest {
    @Test fun oldToolOutputIsShortened() {
        val call = ToolCall("1", "t", kotlinx.serialization.json.JsonObject(emptyMap()))
        val big = "x".repeat(5_000)
        val h = mutableListOf<Msg>(Msg.User("a"), Msg.Results(listOf(call to ToolResult(big))), Msg.Results(listOf(call to ToolResult(big))))
        val model = object : ToolChatModel {
            override val label = "t"
            override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int) = ModelTurn("", emptyList())
        }
        ToolLoop(model).compact(h)
        assertTrue((h[1] as Msg.Results).results.single().second.text.length < 1_600)
        assertEquals(5_000, (h[2] as Msg.Results).results.single().second.text.length)
    }
}

class WebToolsTest {
    private fun fake(body: String, type: String = "text/html") = HttpTransport { _, _, _, _ ->
        HttpResponse(200, mapOf("content-type" to type), body.reader().buffered())
    }

    @Test fun searchParsesResults() {
        val html = """<div><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa&amp;rut=x">Example <b>A</b></a>
            <a class="result__snippet" href="x">First &amp; best</a></div>
            <div><a class="result__a" href="https://b.org/">B</a><div class="result__snippet">Second</div></div>"""
        val r = WebTools.search(fake(html), "test").text
        assertTrue(r.contains("Example A\nhttps://example.com/a\nFirst & best"))
        assertTrue(r.contains("B\nhttps://b.org/\nSecond"))
    }

    @Test fun readPageStripsHtmlAndBlocksPrivate() {
        val r = WebTools.read(fake("<html><title>T</title><script>x()</script><p>Hello</p><p>World</p></html>"), "https://a.com")
        assertEquals("# T\nHello\nWorld", r.text)
        assertTrue(WebTools.read(fake(""), "https://192.168.1.1/x").isError)
        assertTrue(WebTools.read(fake(""), "http://a.com").isError)
    }
}

class ContextTest {
    @Test fun previousTurnsReachTheModel() = kotlinx.coroutines.test.runTest {
        var seen: List<Msg> = emptyList()
        val model = object : ToolChatModel {
            override val label = "t"
            override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn { seen = history.toList(); return ModelTurn("تم", emptyList()) }
        }
        val l = object : LoopListener { override suspend fun approve(tool: ToolSpec, args: kotlinx.serialization.json.JsonObject) = true }
        ToolLoop(model).run("كلام فقط", emptyList(), emptyList(), l, previous = listOf("اكتب ملاحظات في Notion عن الحب" to "هل تريد نصاً أم جدولاً؟"))
        assertEquals(3, seen.size)
        assertEquals("اكتب ملاحظات في Notion عن الحب", (seen[0] as Msg.User).text)
        assertEquals("كلام فقط", (seen[2] as Msg.User).text)
    }
}
