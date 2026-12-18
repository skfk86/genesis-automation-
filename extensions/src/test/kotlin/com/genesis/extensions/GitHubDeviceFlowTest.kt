package com.genesis.extensions

import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.StringReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GitHubDeviceFlowTest {
    private fun reply(body: String) = HttpResponse(200, mapOf("content-type" to "application/json"), BufferedReader(StringReader(body)))

    @Test fun pendingThenSlowDownThenToken() = runBlocking {
        val answers = ArrayDeque(listOf(
            """{"error":"authorization_pending"}""",
            """{"error":"slow_down","interval":10}""",
            """{"access_token":"gho_x","token_type":"bearer","scope":"repo"}""",
        ))
        val sent = mutableListOf<String>()
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val flow = GitHubDeviceFlow("cid", http = { _, url, _, body ->
            sent += body.orEmpty()
            if (url == GitHubDeviceFlow.DEVICE_URL)
                reply("""{"device_code":"dc","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}""")
            else reply(answers.removeFirst())
        }, sleep = { sleeps += it; now += it })
        val code = flow.start(now = 0)
        assertEquals("ABCD-1234", code.userCode)
        val t = flow.await(code, "https://api.githubcopilot.com/mcp/") { now }
        assertEquals("gho_x", t.accessToken)
        assertEquals(listOf(5000L, 5000L, 10000L), sleeps)
        assertEquals(true, sent[1].contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
    }

    @Test fun deniedStops() = runBlocking {
        val flow = GitHubDeviceFlow("cid", http = { _, _, _, _ -> reply("""{"error":"access_denied"}""") }, sleep = {})
        val code = GitHubDeviceFlow.Code("A", "u", "dc", 1, Long.MAX_VALUE)
        val e = assertFailsWith<McpException> { flow.await(code, "m") }
        assertEquals("ألغيتَ تسجيل الدخول إلى GitHub.", e.userMessage)
    }
}
