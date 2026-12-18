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
    /** [note]: what the owner wants this agent to tell or how to talk, given when starting it. */
    @Serializable data class AutoReply(val contact: String, val minutes: Int, val note: String? = null) : AgentCommand
    @Serializable data object StopAutoReply : AgentCommand
    /** Stops one person's reply agent: "أوقف الرد التلقائي على سناء". */
    @Serializable data class StopAutoReplyFor(val contact: String) : AgentCommand
    /** "رد لها بشكل طبيعي وكأنك أنا": how the running auto-reply should talk from now on. */
    @Serializable data class AutoReplyStyle(val instruction: String) : AgentCommand
    /** The same message to a few people (at most [MAX_MANY]), each sent and checked like one send. */
    @Serializable data class SendMany(val contacts: List<String>, val message: String) : AgentCommand
    /** "ماذا فاتني؟": summarise the unread WhatsApp messages from the notifications. */
    @Serializable data object Missed : AgentCommand
    /** "اقترح رد على أحمد": suggest short replies to [contact]'s latest messages. */
    @Serializable data class SuggestReplies(val contact: String) : AgentCommand
    /** "اختصار: أبوي = الوالد": [short] in a command means the saved contact [full]. */
    @Serializable data class SaveAlias(val short: String, val full: String) : AgentCommand
    /** "رد على إيميل أحمد: …": reply in Gmail to the email from [from] that is in the notifications. */
    @Serializable data class ReplyEmail(val from: String, val message: String) : AgentCommand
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
        missed(text)?.let { return it }
        email(text)?.let { return it }
        alias(text)?.let { return it }
        suggest(text)?.let { return it }
        replyStyle(text)?.let { return it }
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

    const val MAX_MANY = 5

    private fun missed(t: String): AgentCommand? {
        val ar = Regex("^(?:(?:ماذا|ايش|إيش|وش|شو|ما\\s+الذي|ما\\s+اللي)\\s+فات(?:ني|نى)|(?:ملخص|لخص|لخّص)(?:\\s+لي)?\\s+(?:ال)?رسائل(?:\\s+(?:ال)?جديدة|\\s+(?:غير\\s+المقروءة))?|(?:ال)?رسائل\\s+(?:ال)?جديدة|من\\s+(?:راسلني|كلمني|أرسل\\s+لي))[\\s؟?!.]*$")
        val en = Regex("^(?:what\\s+did\\s+i\\s+miss|unread(?:\\s+messages)?|summari[sz]e\\s+(?:my\\s+)?(?:new|unread)\\s+messages)[\\s?!.]*$", RegexOption.IGNORE_CASE)
        return if (ar.matches(t) || en.matches(t)) AgentCommand.Missed else null
    }

    private fun email(t: String): AgentCommand? {
        val m = Regex("^(?:رد|ردّ|جاوب|أجب|اجب)\\s+(?:على|علي)\\s+(?:ال)?(?:إيميل|ايميل|بريد|رسالة\\s+(?:ال)?بريد|إيميلات|ايميلات|الإيميل|الايميل)\\s+(?:من\\s+)?(.+?)\\s*[:：]\\s*(.+)$").find(t)
            ?: Regex("^reply\\s+to\\s+(?:the\\s+)?e-?mail\\s+from\\s+(.+?)\\s*:\\s*(.+)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        val from = m.groupValues[1].trim(); val msg = m.groupValues[2].trim()
        return if (from.isNotEmpty() && msg.isNotEmpty() && from.split(' ').size <= 5) AgentCommand.ReplyEmail(from, msg) else null
    }

    /**
     * An instruction about HOW to reply, not a message to send: "رد لها بشكل طبيعي", "تكلم بصفتي أنا",
     * "خلي الردود بلهجتي". Needs a style word and no ":" (with ":" it is a message).
     */
    private fun replyStyle(t: String): AgentCommand? {
        if (t.contains(':') || t.contains('：')) return null
        val starts = Regex("^(?:رد|ردي|ردّ|ردود|الردود|خلي|خلّي|اجعل|إجعل|تكلم|تكلّم|اتكلم|كلمه|كلمها|كلّمها|كلّمه|خاطب|جاوب|اكتب|reply|talk|speak)(?:\\s|$)", RegexOption.IGNORE_CASE)
        val style = Regex("(?:بشكل|بأسلوب|باسلوب|أسلوب|اسلوب|بطريقة|طبيعي|بصفتي|كأنك|كانك|وكأنك|وكانك|بلهجتي|لهجة|بلهجة|رسمي|ودود|مختصر|بدون\\s+رسمية|naturally|as\\s+me|like\\s+me|style|tone|بأني|بإني|باني|بأنو|بانو|بأنه|بانه|قول\\s+ليه|قول\\s+ليها|عرّفه|عرفه|عرّفها|عرفها)", RegexOption.IGNORE_CASE)
        if (!starts.containsMatchIn(t) || !style.containsMatchIn(t)) return null
        if (Regex("(?:لمدة|مدة)\\s").containsMatchIn(t)) return null // "رد على أحمد لمدة ساعة" starts a session
        return AgentCommand.AutoReplyStyle(t)
    }

    private fun alias(t: String): AgentCommand? {
        val m = Regex("^(?:اختصار|اسم\\s+مختصر|احفظ\\s+اختصار|alias)\\s*[:：]?\\s*(.+?)\\s*[=＝]\\s*(.+)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        val short = m.groupValues[1].trim(); val full = m.groupValues[2].trim()
        return if (short.isNotEmpty() && full.isNotEmpty() && short.length <= 30 && full.length <= 60) AgentCommand.SaveAlias(short, full) else null
    }

    private fun suggest(t: String): AgentCommand? {
        val m = Regex("^(?:اقترح|إقترح|اقترحي)\\s+(?:لي\\s+)?(?:رد|ردود|ردًا|رداً|ردا)\\s+(?:على|علي|ل|لـ)\\s*(.+)$").find(t)
            ?: Regex("^suggest\\s+(?:a\\s+)?repl(?:y|ies)\\s+(?:to|for)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        val c = stripApp(m.groupValues[1]).trim().trimEnd('؟', '?', '.')
        return if (c.isNotEmpty() && c.split(' ').size <= 4) AgentCommand.SuggestReplies(c) else null
    }

    private fun autoReply(t: String): AgentCommand? {
        val n = ScheduleParser.normalizeDigits(t)
        if (Regex("^(?:أوقف|اوقف|إيقاف|ايقاف|وقف|وقّف|ألغ|الغ|إلغاء|الغاء)\\s+(?:ال)?رد(?:ود)?\\s*(?:ال)?(?:تلقائي|آلي|الي)?\\.?$").matches(n) ||
            Regex("^(?:stop|cancel|end)\\s+auto[- ]?reply(?:ing)?\\.?$", RegexOption.IGNORE_CASE).matches(n)
        ) return AgentCommand.StopAutoReply
        Regex("^(?:أوقف|اوقف|إيقاف|ايقاف|وقف|وقّف|ألغ|الغ|إلغاء|الغاء)\\s+(?:ال)?رد(?:ود)?\\s*(?:(?:ال)?(?:تلقائي|آلي|الي)\\s+)?(?:على|علي|عن|ل|لـ)\\s*(.+?)\\.?$").find(n)?.let { m ->
            val who = stripApp(m.groupValues[1]).trim()
            if (who.isNotEmpty() && who.split(' ').size <= 4) return AgentCommand.StopAutoReplyFor(who)
        }
        Regex("^(?:stop|cancel|end)\\s+auto[- ]?reply(?:ing)?\\s+(?:to|for)\\s+(.+?)\\.?$", RegexOption.IGNORE_CASE).find(n)?.let { m ->
            return AgentCommand.StopAutoReplyFor(m.groupValues[1].trim())
        }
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
        val ar = Regex("^(?:اقرأ|اقرا|إقرأ|افتح|إفتح|لخص|لخّص|ما\\s+(?:هي\\s+)?آخر|شوف|شوفي|اعرض|خش|ادخل|أدخل)\\s+(?:لي\\s+)?(?:على\\s+)?(?:آخر\\s+|اخر\\s+)?(?:محادثة|محادثه|رسائل|رسايل|الرسائل|دردشة|دردشه|شات)\\s+(?:مع\\s+|من\\s+)?(.+)$")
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
        many(s)?.let { return it }
        // Without a separator the name's end is a guess: take the first word, and mark it so the
        // send is always shown for approval ("أرسل لأحمد سأتأخر").
        val sep = SEPARATORS.find(s) ?: return guessFirstWord(s)
        val contact = stripApp(s.substring(0, sep.range.first)).trim()
        val message = s.substring(sep.range.last + 1).trim()
        if (contact.isEmpty() || message.isEmpty() || contact.split(' ').size > 4) return null
        return AgentCommand.SendMessage(contact, message)
    }

    /** "أحمد، محمد و سارة: الاجتماع الساعة 5": names before a colon, split on commas or a spaced «و». */
    private fun many(s: String): AgentCommand? {
        val colon = s.indexOfFirst { it == ':' || it == '：' }
        if (colon <= 0) return null
        val names = s.substring(0, colon).split(Regex("\\s*[،,]\\s*|\\s+و\\s+|\\s+(?:and|&)\\s+", RegexOption.IGNORE_CASE))
            .map { stripApp(it).trim().removePrefix("لـ").removePrefix("ل ").trim() }.filter { it.isNotEmpty() }
        val message = s.substring(colon + 1).trim()
        if (names.size < 2 || message.isEmpty()) return null
        if (names.size > MAX_MANY || names.any { it.split(" ").size > 4 }) return AgentCommand.Unknown
        return AgentCommand.SendMany(names.distinct(), message)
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
