package com.genesis.extensions

/**
 * A skill: written instructions (a SKILL.md file, the same format Claude's Agent Skills use) that
 * teach the agent how to do one kind of task. Only [name] and [description] go to the model every
 * time; the [body] is loaded when the model decides the skill fits the request.
 */
data class Skill(val name: String, val description: String, val body: String)

class SkillException(val userMessage: String) : Exception(userMessage)

object Skills {
    const val MAX_SIZE = 60_000
    private val NAME_OK = Regex("[^\\p{L}\\p{N}_ -]")

    /**
     * Reads a SKILL.md: a front matter block between `---` lines with `name:` and `description:`
     * (simple YAML: plain, quoted or folded `>` / `|` values), then the instructions.
     */
    fun parse(text: String, fallbackName: String? = null): Skill {
        if (text.length > MAX_SIZE) throw SkillException("ملف المهارة كبير جداً (أكثر من ${MAX_SIZE / 1000} ألف حرف).")
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").lines()
        var fields = emptyMap<String, String>()
        var bodyStart = 0
        if (lines.firstOrNull()?.trim() == "---") {
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" }
            if (end >= 0) {
                fields = frontMatter(lines.subList(1, end + 1))
                bodyStart = end + 2
            }
        }
        val body = lines.drop(bodyStart).joinToString("\n").trim()
        val name = clean(fields["name"] ?: fallbackName ?: firstHeading(body)
            ?: throw SkillException("لا يوجد اسم للمهارة (name) في الملف."))
        val description = fields["description"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw SkillException("المهارة بلا وصف (description). الوصف يخبر الوكيل متى يستخدمها.")
        if (body.isEmpty()) throw SkillException("المهارة فارغة: لا توجد تعليمات بعد الوصف.")
        if (name.isEmpty()) throw SkillException("اسم المهارة غير صالح.")
        return Skill(name, description.take(1_024), body)
    }

    /** A GitHub page link becomes the raw file; a folder link points at its SKILL.md. */
    fun rawUrl(url: String): String {
        val u = url.trim()
        val blob = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$").find(u)
        if (blob != null) {
            val (owner, repo, rest) = blob.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$rest"
        }
        val tree = Regex("^https://github\\.com/([^/]+)/([^/]+)/tree/(.+?)/?$").find(u)
        if (tree != null) {
            val (owner, repo, rest) = tree.destructured
            return "https://raw.githubusercontent.com/$owner/$repo/$rest/SKILL.md"
        }
        return u
    }

    private fun clean(name: String) = NAME_OK.replace(name.trim().trim('"', '\''), "").trim().take(64)

    private fun firstHeading(body: String) = body.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ")

    private fun frontMatter(lines: List<String>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val m = Regex("^([A-Za-z_][A-Za-z0-9_-]*):\\s*(.*)$").find(line)
            if (m == null) { i++; continue }
            val key = m.groupValues[1]
            var value = m.groupValues[2].trim()
            if (value in setOf(">", "|", ">-", "|-", ">+", "|+")) {
                val folded = value.startsWith(">")
                val block = mutableListOf<String>()
                i++
                while (i < lines.size && (lines[i].startsWith(" ") || lines[i].startsWith("\t") || lines[i].isBlank())) {
                    block += lines[i].trim(); i++
                }
                value = if (folded) block.filter { it.isNotEmpty() }.joinToString(" ") else block.joinToString("\n").trim()
                out[key] = value
                continue
            }
            // A plain value may continue on more-indented lines.
            i++
            while (i < lines.size && lines[i].startsWith("  ") && !lines[i].trim().startsWith("-")) {
                value += " " + lines[i].trim(); i++
            }
            if (value.length >= 2 && (value.first() == '"' && value.last() == '"' || value.first() == '\'' && value.last() == '\'')) {
                value = value.substring(1, value.length - 1).replace("\\\"", "\"").replace("''", "'")
            }
            out[key] = value
        }
        return out
    }
}
