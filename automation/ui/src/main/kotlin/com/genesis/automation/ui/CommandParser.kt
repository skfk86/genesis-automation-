package com.genesis.automation.ui

import kotlinx.serialization.Serializable

/** What the user asked for, in a form the engine can run. */
@Serializable
sealed interface AgentCommand {
    /**
     * [guessed]: the command had no separator between the name and the message, so the name was
     * taken as its first word. Such a send is always shown for approval, whatever the setting.
     */
    @Serializable data class SendMessage(val contact: String, val message: String, val guessed: Boolean = false) : AgentCommand
    @Serializable data class ReadChat(val contact: String) : AgentCommand
    @Serializable data object OpenWhatsApp : AgentCommand
    /** Answer [contact]'s WhatsApp messages for [minutes] (from the notification, never by navigating). */
    @Serializable data class AutoReply(val contact: String, val minutes: Int) : AgentCommand
    @Serializable data object StopAutoReply : AgentCommand
    /** Not a WhatsApp action (a greeting, a question): just answer with [reply]. */
    @Serializable data class Chat(val reply: String) : AgentCommand
    @Serializable data object Unknown : AgentCommand
}

/**
 * Understands common WhatsApp commands in Arabic and English without any AI model, so the agent
 * works offline and with weak models. Anything it cannot read with confidence is [AgentCommand.Unknown]
 * (then an AI model, if the user added a key, may try).
 *
 * Supported shapes, for example:
 *  - أرسل لأحمد في واتساب: سأتأخر ربع ساعة / ارسل رسالة إلى أحمد علي: مرحبا / قل لأحمد أن الاجتماع غداً
 *  - send Ahmed: running late / text Ahmed Ali on WhatsApp: hi / tell Ahmed that I'm on my way
 *  - اقرأ محادثة أحمد / لخص رسائل أحمد علي / read chat with Ahmed / summarize messages from Ahmed
 *  - افتح واتساب / open WhatsApp
 */
object CommandParser {

    private const val SEND_AR = "(?:أرسل|ارسل|إرسل|رسل|ابعث|إبعث|ابعت|إبعت|بعت|راسل|اكتب|قل|قول|بلغ|بلّغ|خبر|أخبر|اخبر|خبّر)"
    private const val TO_AR = "(?:إلى|الى|الي|إلي|لـ|ل)"
    private const val APP_AR = "(?:(?:في|على|علي|عبر|ب|بال|من)\\s*(?:ال)?(?:واتساب|واتس اب|واتس|الواتس))"
    private const val SEND_EN = "(?:send|text|message|msg|tell|whatsapp|write)"
    private const val APP_EN = "(?:(?:on|via|in|through|over)\\s+whats\\s?app)"

    private val SEPARATORS = Regex("\\s*[:：،,]\\s*|\\s+(?:بأن|بان|أن|ان|إن|إنه|انه|أنه|قائلا|قائلاً|that|saying)\\s+")

    fun parse(raw: String): AgentCommand {
        val text = clean(raw)
        if (text.isEmpty()) return AgentCommand.Unknown
        openApp(text)?.let { return it }
        autoReply(text)?.let { return it }
        readChat(text)?.let { return it }
        sendArabic(text)?.let { return it }
        sendEnglish(text)?.let { return it }
        return AgentCommand.Unknown
    }

    /** Only spacing is normalised: the message itself must reach WhatsApp exactly as written. */
    private fun clean(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    private fun openApp(t: String): AgentCommand? {
        val ar = Regex("^(?:افتح|إفتح|شغل|شغّل)\\s+(?:ال)?(?:واتساب|واتس اب|واتس)$")
        val en = Regex("^(?:open|launch|start)\\s+whats\\s?app$", RegexOption.IGNORE_CASE)
        return if (ar.matches(t) || en.matches(t)) AgentCommand.OpenWhatsApp else null
    }

    private fun autoReply(t: String): AgentCommand? {
        val n = ScheduleParser.normalizeDigits(t)
        if (Regex("^(?:أوقف|اوقف|إيقاف|ايقاف|وقف|وقّف|ألغ|الغ|إلغاء|الغاء)\\s+(?:ال)?رد(?:ود)?\\s*(?:ال)?(?:تلقائي|آلي|الي)?\\.?$").matches(n) ||
            Regex("^(?:stop|cancel|end)\\s+auto[- ]?reply(?:ing)?\\.?$", RegexOption.IGNORE_CASE).matches(n)
        ) return AgentCommand.StopAutoReply
        val ar = Regex("^(?:رد|ردّ|رُد|تولّى|تولى)\\s+(?:(?:ال)?تلقائي(?:اً|ا)?\\s+)?(?:على|علي|عن)\\s+(.+?)(?:\\s+(?:لمدة|لمده|مدة)\\s*(.+))?$")
        val en = Regex("^(?:auto[- ]?reply|reply)\\s+(?:to\\s+)?(.+?)(?:\\s+for\\s+(.+))?$", RegexOption.IGNORE_CASE)
        val m = ar.find(n) ?: en.find(n) ?: return null
        var contact = stripApp(m.groupValues[1]).trim()
        var durationText = m.groupValues[2].trim()
        // "رد على أحمد: تمام" is a one-off message, not an auto-reply session.
        if (Regex("[:：،,]").containsMatchIn(contact)) {
            val one = splitContactAndMessage(stripApp(m.groupValues[0].substringAfter(' ').replaceFirst(Regex("^(?:(?:ال)?تلقائي(?:اً|ا)?\\s+)?(?:على|علي|عن)\\s+"), "")))
            return (one as? AgentCommand.SendMessage)?.takeIf { durationText.isEmpty() }
        }
        // "رد على أحمد ساعتين": the duration may follow the name without "لمدة".
        if (durationText.isEmpty()) {
            val tail = Regex("\\s+((?:\\d+\\s*(?:دقيقة|دقيقه|دقائق|دقايق|ساعة|ساعه|ساعات))|ساعة|ساعه|ساعتين|نص ساعة|نصف ساعة|ربع ساعة)$").find(contact)
            if (tail != null) { durationText = tail.groupValues[1]; contact = contact.substring(0, tail.range.first).trim() }
        }
        val minutes = if (durationText.isEmpty()) 60 else minutes(durationText) ?: return null
        if (contact.isEmpty() || contact.split(' ').size > 4 || minutes !in 1..720) return null
        return AgentCommand.AutoReply(contact, minutes)
    }

    private fun minutes(s: String): Int? {
        val t = s.trim().removePrefix("ال")
        return when (t) {
            "ساعة", "ساعه", "an hour", "hour", "one hour" -> 60
            "ساعتين", "ساعتان", "two hours" -> 120
            "نص ساعة", "نص ساعه", "نصف ساعة", "نصف ساعه", "half an hour" -> 30
            "ربع ساعة", "ربع ساعه" -> 15
            else -> {
                val m = Regex("^(\\d{1,3})\\s*(دقيقة|دقيقه|دقائق|دقايق|د|ساعة|ساعه|ساعات|minutes?|mins?|hours?|hrs?|h|m)$", RegexOption.IGNORE_CASE).find(t) ?: return null
                val n = m.groupValues[1].toInt()
                val unit = m.groupValues[2].lowercase()
                if (unit.startsWith("ساع") || unit.startsWith("h")) n * 60 else n
            }
        }
    }

    private fun readChat(t: String): AgentCommand? {
        val ar = Regex("^(?:اقرأ|اقرا|إقرأ|افتح|إفتح|لخص|لخّص|ما\\s+(?:هي\\s+)?آخر|شوف|اعرض)\\s+(?:لي\\s+)?(?:آخر\\s+)?(?:محادثة|محادثه|رسائل|دردشة|دردشه|شات)\\s+(?:مع\\s+|من\\s+)?(.+)$")
        val en = Regex("^(?:read|open|summari[sz]e|show)\\s+(?:my\\s+|the\\s+)?(?:last\\s+)?(?:chat|messages|conversation)\\s+(?:with|from)\\s+(.+)$", RegexOption.IGNORE_CASE)
        val m = ar.find(t) ?: en.find(t) ?: return null
        val contact = stripApp(m.groupValues[1]).trim()
        return if (contact.isNotEmpty()) AgentCommand.ReadChat(contact) else null
    }

    private fun sendArabic(t: String): AgentCommand? {
        val head = Regex("^$SEND_AR(?:\\s+(?:لي|رسالة|رساله))*\\s*(.*)$").find(t) ?: return null
        var rest = head.groupValues[1].trim()
        // "رسالة" may come after the verb ("أرسل رسالة إلى ..").
        rest = rest.removePrefix("رسالة ").removePrefix("رساله ").trim()
        val toMatch = Regex("^$TO_AR\\s*(.+)$").find(rest) ?: return null
        rest = toMatch.groupValues[1].trim()
        // "لـ" and "ل" stick to the name; "لل" means the name itself starts with "ل" (لليلى -> ليلى).
        return splitContactAndMessage(stripApp(rest))
    }

    private fun sendEnglish(t: String): AgentCommand? {
        val m = Regex("^$SEND_EN\\s+(?:a\\s+)?(?:message\\s+|msg\\s+|text\\s+)?(?:to\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        return splitContactAndMessage(stripApp(m.groupValues[1]))
    }

    private fun splitContactAndMessage(s: String): AgentCommand? {
        // Without a separator the name's end is a guess: take the first word, and mark it so the
        // send is always shown for approval ("أرسل لأحمد سأتأخر").
        val sep = SEPARATORS.find(s) ?: return guessFirstWord(s)
        val contact = stripApp(s.substring(0, sep.range.first)).trim()
        val message = s.substring(sep.range.last + 1).trim()
        if (contact.isEmpty() || message.isEmpty() || contact.split(' ').size > 4) return null
        return AgentCommand.SendMessage(contact, message)
    }

    private fun guessFirstWord(s: String): AgentCommand? {
        val parts = s.trim().split(' ', limit = 2)
        if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return AgentCommand.SendMessage(parts[0], parts[1].trim(), guessed = true)
    }

    /** Removes "في واتساب" / "on WhatsApp" wherever it sits next to the name. */
    private fun stripApp(s: String): String =
        s.replace(Regex("\\s*$APP_AR\\s*"), " ")
            .replace(Regex("\\s*$APP_EN\\s*", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ").trim()
}
