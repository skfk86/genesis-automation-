package com.genesis.extensions

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RateLimitTest {
    private val ok = """{"choices":[{"message":{"role":"assistant","content":"تمام"}}]}"""
    private fun limit(wait: String) =
        """{"error":{"message":"Rate limit reached for model `openai/gpt-oss-120b` on tokens per minute (TPM): Limit 8000, Used 7900. Please try again in $wait. Need more tokens?","type":"tokens","code":"rate_limit_exceeded"}}"""

    /** Answers from a script per model; records which models were asked. */
    private class Scripted(val answers: Map<String, MutableList<Pair<Int, String>>>) : HttpTransport {
        val asked = mutableListOf<String>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
            val model = Regex("\"model\":\"([^\"]+)\"").find(body!!)!!.groupValues[1]
            asked += model
            val (code, text) = answers.getValue(model).removeAt(0)
            return HttpResponse(code, emptyMap(), text.reader().buffered())
        }
    }

    private fun chat(http: HttpTransport, fallbacks: List<String> = ModelErrors.groqFallbacks("openai/gpt-oss-120b")) =
        OpenAiCompatChat("https://x/chat", "k", "openai/gpt-oss-120b", "Groq", http, fallbackModels = fallbacks)

    @Test fun parsesWaitTimes() {
        assertEquals(7.5, ModelErrors.retryAfterSeconds("Please try again in 7.5s. Need more"))
        assertEquals(62.3, ModelErrors.retryAfterSeconds("Please try again in 1m2.3s.")!!, 0.001)
        assertEquals(0.45, ModelErrors.retryAfterSeconds("try again in 450ms")!!, 0.001)
        assertNull(ModelErrors.retryAfterSeconds("something else"))
    }

    @Test fun shortWaitIsWaitedOutOnTheSameModel() = runBlocking {
        val http = Scripted(mapOf("openai/gpt-oss-120b" to mutableListOf(429 to limit("10ms"), 200 to ok)))
        assertEquals("تمام", chat(http).turn("s", listOf(Msg.User("hi")), emptyList(), 100).text)
        assertEquals(listOf("openai/gpt-oss-120b", "openai/gpt-oss-120b"), http.asked)
    }

    @Test fun longWaitMovesToTheNextModel() = runBlocking {
        val http = Scripted(mapOf(
            "openai/gpt-oss-120b" to mutableListOf(429 to limit("40s")),
            "openai/gpt-oss-20b" to mutableListOf(200 to ok),
        ))
        assertEquals("تمام", chat(http).turn("s", listOf(Msg.User("hi")), emptyList(), 100).text)
        assertEquals(listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b"), http.asked)
    }

    @Test fun allLimitedGivesPlainArabic() = runBlocking {
        val http = Scripted(mapOf(
            "openai/gpt-oss-120b" to mutableListOf(429 to limit("40s")),
            "openai/gpt-oss-20b" to mutableListOf(429 to limit("40s")),
            "llama-3.3-70b-versatile" to mutableListOf(429 to limit("40s")),
        ))
        val e = assertFailsWith<ModelException> { chat(http).turn("s", listOf(Msg.User("hi")), emptyList(), 100) }
        assertFalse("Rate limit" in e.message!!, e.message)
        assertTrue("دقيقة" in e.message!!)
    }

    @Test fun otherErrorsDoNotFallBack() = runBlocking {
        val http = Scripted(mapOf("openai/gpt-oss-120b" to mutableListOf(401 to """{"error":{"message":"Invalid API Key"}}""")))
        val e = assertFailsWith<ModelException> { chat(http).turn("s", listOf(Msg.User("hi")), emptyList(), 100) }
        assertEquals(listOf("openai/gpt-oss-120b"), http.asked)
        assertTrue("الإعدادات" in e.message!!)
    }

    @Test fun reasoningFieldsOnlyGoToGptOss() = runBlocking {
        val bodies = mutableListOf<String>()
        val http = HttpTransport { _, _, _, body ->
            bodies += body!!
            if (bodies.size == 1) HttpResponse(429, emptyMap(), limit("40s").reader().buffered())
            else HttpResponse(200, emptyMap(), ok.reader().buffered())
        }
        val c = OpenAiCompatChat("https://x/chat", "k", "openai/gpt-oss-120b", "Groq", http,
            extra = kotlinx.serialization.json.buildJsonObject { put("reasoning_effort", kotlinx.serialization.json.JsonPrimitive("medium")) },
            fallbackModels = listOf("llama-3.3-70b-versatile"))
        c.turn("s", listOf(Msg.User("hi")), emptyList(), 100)
        assertTrue("reasoning_effort" in bodies[0])
        assertFalse("reasoning_effort" in bodies[1])
    }

    @Test fun malformedKeyAndDailyLimitMessages() {
        assertTrue("مخفي" in ModelErrors.text("Groq", 401, "Malformed authentication credential: invisible characters"))
        assertTrue("اليومي" in ModelErrors.text("Groq", 429, "Rate limit reached ... tokens per day (TPD) ..."))
        assertEquals(listOf("openai/gpt-oss-20b", "llama-3.3-70b-versatile"), ModelErrors.groqFallbacks("openai/gpt-oss-120b"))
        assertEquals(listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b"), ModelErrors.groqFallbacks("llama-3.3-70b-versatile"))
        assertEquals(listOf("openai/gpt-oss-20b", "llama-3.3-70b-versatile"), ModelErrors.groqFallbacks("qwen/qwen3-32b"))
    }

    @Test fun keyTextDropsHiddenMarks() {
        assertEquals("gsk_abc123", KeyText.clean("\u200f gsk_abc\u200b123\u00a0\n"))
    }
}

class ArabicCountTest {
    @Test fun stepsReadCorrectly() {
        val s = ArabicCount.STEP
        assertEquals("خطوة واحدة", ArabicCount.of(1, s))
        assertEquals("خطوتان", ArabicCount.of(2, s))
        assertEquals("٣ خطوات", ArabicCount.of(3, s))
        assertEquals("١٠ خطوات", ArabicCount.of(10, s))
        assertEquals("١١ خطوة", ArabicCount.of(11, s))
        assertEquals("١٠٣ خطوات", ArabicCount.of(103, s))
    }
}
