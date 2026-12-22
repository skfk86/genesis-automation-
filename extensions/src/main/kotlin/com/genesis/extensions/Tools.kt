package com.genesis.extensions

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * One action the AI model may ask for. [name] is unique and safe for every provider's API
 * (letters, digits, `_` and `-`, at most 64). [needsApproval]: the loop asks the person before
 * running it (anything that writes, sends or deletes). [source] is shown to the person
 * ("GitHub", "GENESIS", "مهارة").
 */
data class ToolSpec(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val needsApproval: Boolean,
    val source: String,
    /** The name the tool has on its own server (for MCP), when [name] had to be changed. */
    val originalName: String = name,
)

class ToolResult(val text: String, val isError: Boolean = false)

/** A tool together with the code that runs it. */
class BoundTool(val spec: ToolSpec, val run: suspend (JsonObject) -> ToolResult)

object ToolNames {
    private val UNSAFE = Regex("[^A-Za-z0-9_-]")

    /** "GitHub" + "create_issue" -> "github__create_issue", cut to 64 characters. */
    fun make(prefix: String, name: String): String {
        val p = UNSAFE.replace(prefix.lowercase(), "_").trim('_').ifEmpty { "mcp" }.take(20)
        return (p + "__" + UNSAFE.replace(name, "_")).take(64)
    }

    /** A schema the providers accept: always an object with properties. */
    fun schema(raw: JsonObject?): JsonObject {
        if (raw == null || raw["type"]?.toString()?.trim('"') != "object") {
            return buildJsonObject { put("type", "object"); putJsonObject("properties") {} }
        }
        return if ("properties" in raw) raw else JsonObject(raw + ("properties" to JsonObject(emptyMap())))
    }
}

/** Short way to write a schema whose fields are all text. */
internal object Schemas {
    fun obj(props: Map<String, String>, required: List<String>): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { props.forEach { (k, d) -> putJsonObject(k) { put("type", "string"); put("description", d) } } }
        put("required", kotlinx.serialization.json.JsonArray(required.map { kotlinx.serialization.json.JsonPrimitive(it) }))
    }
}
