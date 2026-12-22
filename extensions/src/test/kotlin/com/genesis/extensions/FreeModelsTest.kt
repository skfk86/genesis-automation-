package com.genesis.extensions

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FreeModelsTest {
    private class Fake(override val label: String, private val fail: String? = null, private val failNull: Boolean = false) : ToolChatModel {
        var calls = 0
        override suspend fun turn(system: String, history: List<Msg>, tools: List<ToolSpec>, maxTokens: Int): ModelTurn {
            calls++
            if (failNull) throw ModelException("net")
            if (fail != null) throw ModelException("$label $fail", fail)
            return ModelTurn("from $label", emptyList())
        }
    }

    private fun resp(code: Int, body: String) = HttpResponse(code, emptyMap(), body.reader().buffered())

    private fun turn(m: ToolChatModel) = runBlocking { m.turn("s", listOf(Msg.User("hi")), emptyList(), 100) }

    @Test fun backupAnswersWhenMainIsOverItsLimit() {
        val switched = mutableListOf<Pair<String, String>>()
        val chat = FailoverChat(listOf(Fake("Groq", "429"), Fake("OpenRouter")), onSwitch = { a, b -> switched += a to b })
        assertEquals("from OpenRouter", turn(chat).text)
        assertEquals(listOf("Groq" to "OpenRouter"), switched)
        assertEquals("Groq", chat.label)
    }

    @Test fun networkFailureAndOutageAlsoMoveOn() {
        assertEquals("from C", turn(FailoverChat(listOf(Fake("A", failNull = true), Fake("B", "503"), Fake("C")))).text)
    }

    @Test fun aRealErrorStopsAtOnce() {
        val b = Fake("B")
        val e = assertFailsWith<ModelException> { turn(FailoverChat(listOf(Fake("A", "400"), b))) }
        assertEquals("400", e.code)
        assertEquals(0, b.calls)
    }

    @Test fun whenAllFailTheMainErrorIsShown() {
        val e = assertFailsWith<ModelException> { turn(FailoverChat(listOf(Fake("A", "429"), Fake("B", "401")))) }
        assertEquals("A 429", e.userMessage)
    }

    @Test fun signInLinkCarriesTheChallengeAndKeyIsReturned() {
        var sent: String? = null
        val http = HttpTransport { _, url, _, body ->
            sent = body
            assertEquals(OpenRouterSignIn.KEYS_URL, url)
            resp(200, """{"key":"sk-or-v1-abc","user_id":"u"}""")
        }
        val s = OpenRouterSignIn(http)
        val p = s.start("http://localhost:5123/callback")
        assertTrue(p.url.startsWith("https://openrouter.ai/auth?callback_url=http%3A%2F%2Flocalhost%3A5123%2Fcallback"))
        assertTrue("code_challenge=${McpOAuth.challenge(p.verifier)}" in p.url)
        assertTrue("code_challenge_method=S256" in p.url)
        assertEquals("sk-or-v1-abc", runBlocking { s.finish(p, "the-code") })
        assertTrue("\"code_verifier\":\"${p.verifier}\"" in sent!!)
    }

    @Test fun refusedCodeIsExplained() {
        val s = OpenRouterSignIn { _, _, _, _ -> resp(403, """{"error":"bad"}""") }
        val e = assertFailsWith<ModelException> { runBlocking { s.finish(s.start("http://localhost:1/callback"), "x") } }
        assertEquals("403", e.code)
    }

    @Test fun toolIdsAreNineLettersOrDigitsAndStable() {
        val a = ToolIds.short("call_8f2a9c1e5b7d4e8a")
        assertTrue(Regex("^[A-Za-z0-9]{9}$").matches(a), a)
        assertEquals(a, ToolIds.short("call_8f2a9c1e5b7d4e8a"))
        assertEquals("abc123XYZ", ToolIds.short("abc123XYZ"))
        val body = OpenAiCompatChat.requestBody("m", "s", listOf(
            Msg.User("hi"),
            Msg.Assistant("", listOf(ToolCall("fc_long-id-1", "t", kotlinx.serialization.json.JsonObject(emptyMap())))),
            Msg.Results(listOf(ToolCall("fc_long-id-1", "t", kotlinx.serialization.json.JsonObject(emptyMap())) to ToolResult("ok"))),
        ), emptyList(), 100)
        val id = ToolIds.short("fc_long-id-1")
        assertTrue("\"id\":\"$id\"" in body && "\"tool_call_id\":\"$id\"" in body, body)
    }
}
