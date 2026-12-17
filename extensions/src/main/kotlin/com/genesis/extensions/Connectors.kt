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
    /** Per tool (its server name): allowed without asking, ask first, or never offered to the model. */
    val permissions: Map<String, Permission> = emptyMap(),
)

/** What the agent may do with one tool, like OpenCode's allow / ask / deny. */
@Serializable
enum class Permission { ALLOW, ASK, DENY }

/**
 * The permission a tool gets when the person has not chosen one: writing asks. Reading is allowed
 * without asking only on library connectors ([ConnectorConfig.preset]): "read-only" is the server's
 * own claim, and a server the person typed in could label a writing tool that way.
 */
fun ConnectorConfig.permissionFor(tool: McpTool): Permission =
    permissions[tool.name] ?: if ((tool.readOnly && preset != null) || autoApprove) Permission.ALLOW else Permission.ASK

object Connectors {
    /** The connector's tools, named so they are unique across connectors. */
    fun bind(config: ConnectorConfig, client: McpClient, tools: List<McpTool>): List<BoundTool> =
        tools.filter { config.permissionFor(it) != Permission.DENY }.map { t ->
        val spec = ToolSpec(
            name = ToolNames.make(config.label, t.name),
            description = listOfNotNull(t.title?.takeIf { it != t.name }, t.description.ifBlank { null }).joinToString(": ").ifBlank { t.name },
            inputSchema = ToolNames.schema(t.inputSchema),
            needsApproval = config.permissionFor(t) == Permission.ASK,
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
