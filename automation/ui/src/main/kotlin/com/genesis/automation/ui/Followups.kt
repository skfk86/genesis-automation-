package com.genesis.automation.ui

/**
 * Follow-up commands that point back at the last one: "أرسل لها مرة أخرى" means the same message
 * to the same person, "اقرأ محادثته" means the last person. Resolved before anything runs, so the
 * engine never searches WhatsApp for a pronoun like «ها».
 */
object Followups {

    private val PRONOUNS = setOf(
        "ه", "ها", "هم", "هما", "هن", "هو", "هي", "هـ", "هاا",
        "him", "her", "them",
    )
    private val AGAIN = Regex(
        "^(?:مرة|مره|كمان\\s+مرة|كمان\\s+مره|تاني|ثاني)?\\s*(?:أخرى|اخرى|اخري|ثانية|ثانيه|تانية|تانيه|كمان|again|one\\s+more\\s+time)?\\s*$" +
            "|^(?:نفس\\s+(?:ال)?رسال[ةه]|the\\s+same(?:\\s+message)?)$",
        RegexOption.IGNORE_CASE,
    )

    fun isPronoun(name: String): Boolean = name.trim().removePrefix("ـ").lowercase() in PRONOUNS

    fun isAgain(message: String): Boolean {
        val m = message.trim().trimEnd('.', '!', '؟', '?')
        return m.isNotEmpty() && AGAIN.matches(m)
    }

    /**
     * [lastContact] / [lastMessage]: the last person and message GENESIS handled. Returns null when
     * the command points back but there is nothing to point at (the caller asks who is meant).
     */
    fun resolve(c: AgentCommand, lastContact: String?, lastMessage: String?): AgentCommand? {
        fun who(name: String): String? = if (isPronoun(name)) lastContact else name
        return when (c) {
            is AgentCommand.SendMessage -> {
                val to = who(c.contact) ?: return null
                val msg = if (isAgain(c.message)) lastMessage ?: return null else c.message
                c.copy(contact = to, message = msg, guessed = c.guessed && to == c.contact)
            }
            is AgentCommand.ReadChat -> who(c.contact)?.let { c.copy(contact = it) }
            is AgentCommand.AutoReply -> who(c.contact)?.let { c.copy(contact = it) }
            is AgentCommand.SuggestReplies -> who(c.contact)?.let { c.copy(contact = it) }
            is AgentCommand.SendMedia -> who(c.contact)?.let { c.copy(contact = it) }
            is AgentCommand.SendVoice -> who(c.contact)?.let { c.copy(contact = it) }
            else -> c
        }
    }
}
