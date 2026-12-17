package com.genesis.extensions

import kotlinx.serialization.Serializable

/** A connector the person added: a remote MCP server, its sign-in header, and their choices. */
@Serializable
data class ConnectorConfig(
    val id: String,
    val label: String,
    val url: String,
    /** Which preset it came from ("github"), or null for a server the person typed in. */
    val preset: String? = null,
    val enabled: Boolean = true,
    /** Run this connector's writing tools without asking. Off by default. */
    val autoApprove: Boolean = false,
)

/** Ready connectors: the person only pastes a key. */
enum class ConnectorPreset(
    val id: String,
    val label: String,
    val url: String,
    val keyLabel: String,
    val keyUrl: String,
    val about: String,
) {
    GITHUB(
        id = "github",
        label = "GitHub",
        // GitHub's official remote MCP server; the default toolsets (repositories, issues, pull requests, users).
        url = "https://api.githubcopilot.com/mcp/",
        keyLabel = "مفتاح وصول شخصي (Personal Access Token)",
        keyUrl = "https://github.com/settings/personal-access-tokens/new",
        about = "المستودعات، الـ Issues، طلبات الدمج (Pull Requests)، والبحث في الكود",
    ),
    ;

    companion object { fun byId(id: String?) = entries.firstOrNull { it.id == id } }
}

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
