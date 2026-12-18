package com.genesis.extensions

/**
 * Short commands the person saves, like OpenCode's custom commands: "/صباح" runs a longer
 * request. In the template, {النص} or $ARGUMENTS is replaced by what follows the name;
 * without a placeholder, that text is added at the end.
 */
object Commands {
    /** The plan-first command built in: "/خطة <task>". */
    const val PLAN = "خطة"
    private val NAME = Regex("^[\\p{L}\\p{N}_-]{1,24}$")

    fun validName(name: String): Boolean = NAME.matches(name.trim()) && name.trim() != PLAN

    /** "/name rest" split into (name, rest); null when [text] is not a slash command. */
    fun split(text: String): Pair<String, String>? {
        val t = text.trim()
        if (!t.startsWith("/") || t.length < 2) return null
        val body = t.drop(1)
        val name = body.substringBefore(' ').substringBefore('\n').trim()
        if (name.isEmpty()) return null
        return name to body.drop(name.length).trim()
    }

    /** The request a saved command stands for, or null when [text] names none of [commands]. */
    fun expand(text: String, commands: Map<String, String>): String? {
        val (name, rest) = split(text) ?: return null
        val template = commands.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: return null
        val placeholder = listOf("{النص}", "\$ARGUMENTS").firstOrNull { it in template }
        return if (placeholder != null) template.replace(placeholder, rest).trim()
        else listOf(template.trim(), rest).filter { it.isNotBlank() }.joinToString(" ")
    }
}
