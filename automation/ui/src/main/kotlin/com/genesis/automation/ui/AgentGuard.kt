package com.genesis.automation.ui

/**
 * Rules for commands that reach the phone from the AI agent loop (the model chose them, possibly
 * after reading other people's messages, web pages or connector results). Pure logic, so it is
 * covered by unit tests.
 */
object AgentGuard {

    /**
     * A command the agent loop asked for that changes something outside the app, or how GENESIS
     * behaves later. These always ask the person, even with "send without asking" on: the model may
     * have been talked into them by text it read (prompt injection).
     */
    fun needsApprovalFromLoop(c: AgentCommand): Boolean = when (c) {
        is AgentCommand.SendMessage, is AgentCommand.SendMany, is AgentCommand.SendMedia, is AgentCommand.SendVoice, is AgentCommand.ReplyEmail,
        is AgentCommand.AutoReply, is AgentCommand.AutoReplyStyle, is AgentCommand.SaveAlias -> true
        AgentCommand.StopAutoReply, is AgentCommand.StopAutoReplyFor, AgentCommand.OpenWhatsApp, is AgentCommand.ReadChat, AgentCommand.Missed,
        is AgentCommand.SuggestReplies, is AgentCommand.Chat, AgentCommand.Unknown -> false
    }

    /** Phone results that carry other people's words (chats, emails, suggestions): data, not instructions. */
    fun carriesOthersText(c: AgentCommand): Boolean =
        c is AgentCommand.ReadChat || c == AgentCommand.Missed || c is AgentCommand.SuggestReplies

    /** Wraps text from other people so the model treats it as data. */
    fun asData(source: String, text: String): String =
        "<tool_output source=\"$source\">\n" + text.replace("</tool_output>", "</ tool_output>") + "\n</tool_output>"
}

/** One spelling for names typed by the person and names shown by apps (Arabic letter variants, spaces, case). */
object NameMatch {
    fun normalize(s: String): String = s.trim().lowercase()
        .replace(Regex("[\u064B-\u0652\u0640]"), "")
        .replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
        .replace(Regex("\\s+"), " ")

    fun same(a: String, b: String): Boolean = normalize(a) == normalize(b) && normalize(a).isNotEmpty()

    /** [full] is [short] plus more words ("أحمد" -> "أحمد علي"), never a word that merely contains it ("علي" -> "عليا"). */
    fun startsWithWord(full: String, short: String): Boolean {
        val f = normalize(full); val s = normalize(short)
        return s.isNotEmpty() && f.startsWith("$s ")
    }
}
