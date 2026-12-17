package com.genesis.extensions

import kotlinx.serialization.Serializable

/** A connector the person added: a remote MCP server, its sign-in header, and their choices. */
@Serializable
data class ConnectorConfig(
    val id: String,
    val label: String,
    val url: String,
    /** Which library entry it came from ("github"), or null for a server the person typed in. */
    val preset: String? = null,
    val enabled: Boolean = true,
    /** Run this connector's writing tools without asking. Off by default. */
    val autoApprove: Boolean = false,
    /** How it signs in: no account, a pasted key, or one-tap sign-in. */
    val auth: AuthKind = AuthKind.KEY,
)

object Connectors {
    /** The connector's tools, named so they are unique across connectors. */
    fun bind(config: ConnectorConfig, client: McpClient, tools: List<McpTool>): List<BoundTool> = tools.map { t ->
        val spec = ToolSpec(
            name = ToolNames.make(config.label, t.name),
            description = listOfNotNull(t.title?.takeIf { it != t.name }, t.description.ifBlank { null }).joinToString(": ").ifBlank { t.name },
            inputSchema = ToolNames.schema(t.inputSchema),
            needsApproval = !t.readOnly && !config.autoApprove,
            source = config.label,
            originalName = t.name,
        )
        BoundTool(spec) { args -> client.callTool(t.name, args) }
    }

    /** Authorization header from a key the person pasted ("Bearer …" added when missing). */
    fun authHeaders(key: String?): Map<String, String> {
        val k = key?.trim().orEmpty()
        if (k.isEmpty()) return emptyMap()
        return mapOf("Authorization" to if (k.startsWith("Bearer ", ignoreCase = true)) k else "Bearer $k")
    }
}
