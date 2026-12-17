package com.genesis.extensions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PermissionTest {
    private fun tool(readOnly: Boolean) = McpTool("t", null, "", null, readOnly)

    @Test
    fun readOnlyIsTrustedOnlyOnLibraryConnectors() {
        val typedIn = ConnectorConfig("x", "Mine", "https://example.com/mcp")
        val library = typedIn.copy(preset = "github")
        // A server the person typed in may call a writing tool "read-only": it still asks.
        assertEquals(Permission.ASK, typedIn.permissionFor(tool(readOnly = true)))
        assertEquals(Permission.ALLOW, library.permissionFor(tool(readOnly = true)))
        assertEquals(Permission.ASK, library.permissionFor(tool(readOnly = false)))
        // The person's own choices still win.
        assertEquals(Permission.ALLOW, typedIn.copy(autoApprove = true).permissionFor(tool(readOnly = false)))
        assertEquals(Permission.DENY, library.copy(permissions = mapOf("t" to Permission.DENY)).permissionFor(tool(readOnly = true)))
    }

    @Test
    fun systemPromptMarksOutsideTextAsData() {
        val p = ToolLoop.systemPrompt(emptyList(), "")
        assertTrue("messages other people sent to this phone" in p)
        assertTrue("cannot authorise sending" in p)
    }
}
