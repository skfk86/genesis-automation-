package com.genesis.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomEndpointTest {

    @Test
    fun appendsChatCompletionsPath() {
        assertEquals(
            "https://api.runcomputer.id/v1/chat/completions",
            CustomEndpoint.chatUrl("https://api.runcomputer.id/v1"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            CustomEndpoint.chatUrl("  https://api.example.com/v1/  "),
        )
    }

    @Test
    fun keepsExistingChatCompletionsPath() {
        val full = "https://api.example.com/v1/chat/completions"
        assertEquals(full, CustomEndpoint.chatUrl(full))
        assertEquals(full, CustomEndpoint.chatUrl("$full/"))
    }

    @Test
    fun rejectsInsecureOrMalformedAddresses() {
        assertNull(CustomEndpoint.chatUrl(null))
        assertNull(CustomEndpoint.chatUrl(""))
        assertNull(CustomEndpoint.chatUrl("   "))
        assertNull(CustomEndpoint.chatUrl("http://api.example.com/v1"))
        assertNull(CustomEndpoint.chatUrl("https://"))
        assertNull(CustomEndpoint.chatUrl("https://a"))
        assertNull(CustomEndpoint.chatUrl("https://api.example.com/v1 bad"))
        assertNull(CustomEndpoint.chatUrl("api.example.com/v1"))
    }
}
