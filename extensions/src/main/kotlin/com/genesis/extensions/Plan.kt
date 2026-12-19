package com.genesis.extensions

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class PlanState { TODO, DOING, DONE }

data class PlanStep(val text: String, val state: PlanState)

/**
 * The plan the agent shows the person, like Manus's checklist: the model writes its steps once,
 * then marks them (✓ done, → the current one) as it works. Plain text in, so weak free models
 * can write it too: one step per line.
 */
object Plan {
    const val TOOL = "update_plan"
    const val MAX_STEPS = 8
    private const val MAX_TEXT = 120

    private val DONE = Regex("^(?:✓|✔|☑|✅|\\[x]|\\[X]|done[:：]|تم[:：])\\s*")
    private val DOING = Regex("^(?:→|➜|▶|►|⏵|\\[~]|\\[>]|>|now[:：]|الآن[:：])\\s*")
    private val TODO = Regex("^(?:○|◯|☐|•|·|\\*|-|\\[ ]|todo[:：])\\s*")
    private val NUMBER = Regex("^(?:\\d{1,2}|[٠-٩]{1,2})\\s*[.)\\-](?![\\d٠-٩])\\s*")

    /** "1. ✓ أفتح واتساب\n2. → أبحث عن عثمان\n3. أرسل" → three steps. Blank or unreadable lines are dropped. */
    fun parse(text: String): List<PlanStep> = text.lines().mapNotNull { raw ->
        var line = raw.trim()
        if (line.isEmpty()) return@mapNotNull null
        var state = PlanState.TODO
        // The mark can come before or after the number ("✓ 1. …" or "1. ✓ …").
        repeat(2) {
            line = line.replace(NUMBER, "")
            when {
                DONE.containsMatchIn(line) -> { state = PlanState.DONE; line = line.replace(DONE, "") }
                DOING.containsMatchIn(line) -> { state = PlanState.DOING; line = line.replace(DOING, "") }
                TODO.containsMatchIn(line) -> line = line.replace(TODO, "")
            }
        }
        line = line.trim().take(MAX_TEXT)
        if (line.isEmpty()) null else PlanStep(line, state)
    }.take(MAX_STEPS)

    /** Back to text, for the trace and for the model to see its own plan. */
    fun render(steps: List<PlanStep>): String = steps.joinToString("\n") {
        when (it.state) { PlanState.DONE -> "✓ "; PlanState.DOING -> "→ "; PlanState.TODO -> "○ " } + it.text
    }

    val SPEC = ToolSpec(
        name = TOOL,
        description = "Show the user your plan as a short checklist, and update it as you work. One step per line, in the " +
            "user's language; start finished steps with ✓ and the step you are doing now with →. It runs nothing: call it " +
            "together with your next action.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("plan") { put("type", "string"); put("description", "2 to 6 short steps, one per line, e.g. «✓ أفتح واتساب\\n→ أبحث عن عثمان\\nأرسل الرسالة»") }
            }
            put("required", JsonArray(listOf(JsonPrimitive("plan"))))
        },
        needsApproval = false,
        source = ToolLoop.BUILT_IN,
    )
}
