package com.genesis.automation.ui

/**
 * Follow-up commands that point back at the last one: "أرسل لها مرة أخرى" means the same message
 * to the same person, "اقرأ محادثته" means the last person. Resolved before anything runs, so the
 * engine never searches WhatsApp for a pronoun like «ها».
 */
object Followups {

    private val PRONOUNS = setOf(
        "ه", "ها", "هم", "هما", "هن", "هو", "هي", "هـ", "هاا",
        // Sudanese and Egyptian «ليها، ليهو، ليهم»: the parser takes the «ل» off first.
        "يها", "يهو", "يه", "يهم", "ليها", "ليهو", "ليه", "ليهم",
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

    /** The one person a command is about, or null. */
    fun contactOf(c: AgentCommand): String? = when (c) {
        is AgentCommand.SendMessage -> c.contact
        is AgentCommand.ReadChat -> c.contact
        is AgentCommand.AutoReply -> c.contact
        is AgentCommand.SuggestReplies -> c.contact
        is AgentCommand.SendMedia -> c.contact
        is AgentCommand.SendVoice -> c.contact
        is AgentCommand.StopAutoReplyFor -> c.contact
        else -> null
    }

    /** The pronoun a command uses instead of a name, or null. */
    fun pronounIn(c: AgentCommand): String? = contactOf(c)?.takeIf(::isPronoun)

    /** [c] for [name] instead of the pronoun or relation it was written with. */
    fun withContact(c: AgentCommand, name: String): AgentCommand = when (c) {
        is AgentCommand.SendMessage -> c.copy(contact = name, guessed = false)
        is AgentCommand.ReadChat -> c.copy(contact = name)
        is AgentCommand.AutoReply -> c.copy(contact = name)
        is AgentCommand.SuggestReplies -> c.copy(contact = name)
        is AgentCommand.SendMedia -> c.copy(contact = name)
        is AgentCommand.SendVoice -> c.copy(contact = name)
        is AgentCommand.StopAutoReplyFor -> c.copy(contact = name)
        else -> c
    }

    /** The same command for [name], written the way the parser reads it back (a tappable choice, a scheduled task). */
    fun say(c: AgentCommand, name: String): String? = when (c) {
        is AgentCommand.SendMessage -> "أرسل لـ $name: ${c.message}"
        is AgentCommand.ReadChat -> "اقرأ محادثة $name"
        is AgentCommand.AutoReply -> "رد على $name لمدة ${c.minutes} دقيقة"
        is AgentCommand.SuggestReplies -> "اقترح رد على $name"
        is AgentCommand.StopAutoReplyFor -> "أوقف الرد التلقائي على $name"
        is AgentCommand.SendVoice -> "أرسل رسالة صوتية لـ $name: ${c.text}"
        is AgentCommand.SendMedia -> {
            val one = c.count == 1
            val what = when (c.kind) {
                MediaKind.PHOTO -> if (one) "صورة" else "صور"
                MediaKind.SCREENSHOT -> if (one) "لقطة شاشة" else "لقطات شاشة"
                MediaKind.VIDEO -> if (one) "فيديو" else "فيديوهات"
            }
            "أرسل آخر ${if (one) "" else "${c.count} "}$what لـ $name" + (c.caption?.let { ": $it" } ?: "")
        }
        else -> null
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
            is AgentCommand.StopAutoReplyFor -> who(c.contact)?.let { c.copy(contact = it) }
            else -> c
        }
    }
}
