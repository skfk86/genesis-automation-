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
    @Serializable data class AutoReplyStyle(val instruction: String, val guessed: Boolean = false) : AgentCommand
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
    /**
     * "أرسل آخر 3 صور لأحمد: من الرحلة": the newest [count] pictures, screenshots or videos on the
     * phone, shared to [contact]'s WhatsApp chat with an optional [caption].
     */
    @Serializable data class SendMedia(val contact: String, val kind: MediaKind, val count: Int = 1, val caption: String? = null) : AgentCommand
    /**
     * "أرسل رسالة صوتية لأحمد: سأتأخر ربع ساعة": GENESIS reads [text] aloud with its Arabic voice
     * and shares the recording to [contact]'s WhatsApp chat, after the owner approves.
     */
    @Serializable data class SendVoice(val contact: String, val text: String) : AgentCommand
    /** Not a WhatsApp action (a greeting, a question): just answer with [reply]. */
    @Serializable data class Chat(val reply: String) : AgentCommand
    @Serializable data object Unknown : AgentCommand
}

/** Which of the phone's newest files [AgentCommand.SendMedia] means. */
@Serializable
enum class MediaKind { PHOTO, SCREENSHOT, VIDEO }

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

    private val SEPARATORS = Regex("\\s*[:：،,]\\s*|\\s+(?:بإنو|بانو|بأنو|إنو|انو|أنو|بأن|بان|أن|ان|إن|إنه|انه|أنه|قائلا|قائلاً|that|saying)\\s+")

    /**
     * True when [c] can run without the AI: understood, and not a guess. A guessed name ("أرسل لأحمد
     * سأتأخر") or a reply wish that may be a one-off message ("رد عليهو قول ليهو تمام") goes to the
     * agent loop when there is an AI key, which reads the chat and asks.
     */
    fun sure(c: AgentCommand): Boolean = c != AgentCommand.Unknown &&
        (c as? AgentCommand.SendMessage)?.guessed != true && (c as? AgentCommand.AutoReplyStyle)?.guessed != true

    fun parse(raw: String): AgentCommand {
        val text = clean(raw)
        if (text.isEmpty()) return AgentCommand.Unknown
        // GENESIS's own commands are for WhatsApp: a request about Messenger, Telegram… goes to the agent.
        if (otherApp(text) != null) return AgentCommand.Unknown
        openApp(text)?.let { return it }
        missed(text)?.let { return it }
        email(text)?.let { return it }
        alias(text)?.let { return it }
        suggest(text)?.let { return it }
        replyStyle(text)?.let { return it }
        autoReply(text)?.let { return it }
        readChat(text)?.let { return it }
        sendMedia(text)?.let { return it }
        sendVoice(text)?.let { return it }
        sendArabic(text)?.let { return it }
        sendEnglish(text)?.let { return it }
        return AgentCommand.Unknown
    }

    /**
     * The chat app other than WhatsApp that [text] names ("في الماسنجر", "افتح تلغرام"), as its
     * usual name, or null. The offline commands only drive WhatsApp, so such a request must not
     * become a WhatsApp send or "open WhatsApp".
     */
    fun otherApp(text: String): String? {
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val joined = words.joinToString(" ")
        OTHER_APPS.forEach { (name, forms) ->
            forms.forEach { f ->
                if (" " in f) { if (" $joined ".contains(" $f ")) return name }
                else if (words.any { w -> w == f || PREFIXES.any { p -> w == p + f } }) return name
            }
        }
        return null
    }

    /**
     * The app the owner means when the agent picked a WhatsApp command [command] for [request]:
     * another chat app named in either, unless the owner asked for WhatsApp itself ("في الواتساب",
     * but not "ليس الواتساب"). Null means WhatsApp is right.
     */
    fun otherAppMeant(request: String, command: String): String? {
        val app = otherApp(command) ?: otherApp(request) ?: return null
        val both = "$request $command"
        val wantsWhatsApp = WHATSAPP.containsMatchIn(both) && !NOT_WHATSAPP.containsMatchIn(request)
        return if (wantsWhatsApp) null else app
    }

    private val WHATSAPP = Regex("واتس|whats\\s?app", RegexOption.IGNORE_CASE)
    private val NOT_WHATSAPP = Regex("(?:ليس|ليست|مش|موش|ما|ماهو|مو|not|بدل|بدون|غير)\\s+(?:في\\s+|فى\\s+|على\\s+|علي\\s+|من\\s+|the\\s+)?(?:ال)?(?:واتس|whats\\s?app)", RegexOption.IGNORE_CASE)

    private val PREFIXES = listOf("ال", "بال", "فال", "وال", "لل", "و", "ب", "ف", "ل", "وب", "وفي")
    private val OTHER_APPS: List<Pair<String, List<String>>> = listOf(
        "Messenger" to listOf("ماسنجر", "مسنجر", "ماسينجر", "مسينجر", "messenger"),
        "Telegram" to listOf("تلغرام", "تليجرام", "تيليجرام", "تلجرام", "telegram"),
        "Instagram" to listOf("انستغرام", "انستقرام", "إنستغرام", "انستجرام", "انستا", "instagram"),
        "Facebook" to listOf("فيسبوك", "فيس بوك", "facebook"),
        "imo" to listOf("ايمو", "إيمو", "imo"),
        "Snapchat" to listOf("سناب", "سنابشات", "سناب شات", "snapchat"),
        "Viber" to listOf("فايبر", "viber"),
        "Signal" to listOf("سيجنال", "سيقنال", "signal"),
        "X" to listOf("تويتر", "twitter"),
    )

    /** Only spacing is normalised: the message itself must reach WhatsApp exactly as written. */
    private fun clean(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    private fun openApp(t: String): AgentCommand? {
        val ar = Regex("^(?:افتح|إفتح|شغل|شغّل)\\s+(?:ال)?(?:واتساب|واتس اب|واتس)$")
        val en = Regex("^(?:open|launch|start)\\s+whats\\s?app$", RegexOption.IGNORE_CASE)
        return if (ar.matches(t) || en.matches(t)) AgentCommand.OpenWhatsApp else null
    }

    const val MAX_MANY = 5

    private fun missed(t: String): AgentCommand? {
        val ar = Regex("^(?:(?:ماذا|ايش|إيش|وش|شو|شنو|شن|ما\\s+الذي|ما\\s+اللي)\\s+(?:ال)?فات(?:ني|نى)|(?:ملخص|لخص|لخّص)(?:\\s+لي)?\\s+(?:ال)?رسائل(?:\\s+(?:ال)?جديدة|\\s+(?:غير\\s+المقروءة))?|(?:ال)?رسائل\\s+(?:ال)?جديدة|(?:من|منو|مين)\\s+(?:ال)?(?:راسلني|رسل\\s+لي|كلمني|اتصل\\s+بي|أرسل\\s+لي))[\\s؟?!.]*$")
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
        // "اكتب لسارة بانو الحفلة الساعة 8" is a message to Sara, not a reply style.
        if (Regex("^$SEND_AR\\s+$TO_AR\\s*\\S+").containsMatchIn(t) && !Regex("^$SEND_AR\\s+(?:ليه|ليها|ليهو|له|لها|ليهم|لهم)(?:\\s|$)").containsMatchIn(t)) return null
        // Only "what to say" words ("قول ليهو تمام", "بأني جاي") and no style word: maybe a one-off message.
        val how = Regex("(?:بشكل|بأسلوب|باسلوب|أسلوب|اسلوب|بطريقة|طبيعي|بصفتي|كأنك|كانك|وكأنك|وكانك|بلهجتي|لهجة|بلهجة|رسمي|ودود|مختصر|بدون\\s+رسمية|naturally|as\\s+me|like\\s+me|style|tone)", RegexOption.IGNORE_CASE)
        return AgentCommand.AutoReplyStyle(t, guessed = !how.containsMatchIn(t))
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
            "ساعة ونص", "ساعه ونص", "ساعة ونصف", "ساعه ونصف", "ساعة ونصّ" -> 90
            "ساعتين ونص", "ساعتين ونصف" -> 150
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

    const val MAX_MEDIA = 10

    // The media word, with its kind; a dual ("صورتين") means two.
    private const val MEDIA_AR = "(لقطات\\s+(?:ال)?شاشة|لقطات\\s+(?:ال)?شاشه|لقطة\\s+(?:ال)?شاشة|لقطه\\s+(?:ال)?شاشه|لقطة\\s+(?:ال)?شاشه|لقطه\\s+(?:ال)?شاشة|لقطتين|سكرين\\s*شوت|سكرينات|سكرين|صورة\\s+(?:ال)?شاشة|صوره\\s+(?:ال)?شاشه|صورتين|صورة|صوره|صور|فيديوهين|فيديوهات|فيديو|مقطعين|مقاطع|مقطع)"
    private const val COUNT_AR = "(\\d{1,2}|[٠-٩]{1,2}|اثنين|اثنتين|إثنين|تنين|ثلاث|ثلاثة|ثلاثه|تلات|تلاتة|أربع|اربع|أربعة|اربعة|خمس|خمسة|خمسه|ست|ستة|سبع|سبعة|ثمان|ثماني|ثمانية|تسع|تسعة|عشر|عشرة)"
    private const val LAST_AR = "(?:آخر|اخر|أخر|أحدث|احدث)"
    private const val MEDIA_EN = "(screenshots?|photos?|pictures?|pics?|images?|videos?|clips?)"

    /**
     * "أرسل آخر صورة لأحمد", "ابعث لأحمد آخر 3 صور: من الرحلة", "أرسل آخر لقطة شاشة لأمي",
     * "send the last 2 photos to Ahmed". Always needs «آخر» (or a screenshot word), so a plain
     * message that mentions a picture ("أرسل لأحمد: الصورة حلوة") stays a message.
     */
    private fun sendMedia(t: String): AgentCommand? {
        val caption = Regex("\\s*[:：]\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val c = caption.find(t)
        val head = if (c != null) t.substring(0, c.range.first).trim() else t
        val cap = c?.groupValues?.get(1)?.trim()?.ifBlank { null }
        val media = "(?:$LAST_AR\\s+)(?:$COUNT_AR\\s+)?$MEDIA_AR(?:\\s+(?:لي|عندي|في\\s+(?:ال)?(?:جوال|هاتف|تلفون|موبايل|معرض|استوديو)|من\\s+(?:ال)?(?:جوال|هاتف|تلفون|موبايل|معرض|استوديو)|التقطتها|التقطتهم|التقطها|صورتها|صورتهم|اللي\\s+\\S+|التي\\s+\\S+|الي\\s+\\S+))*"
        val shot = "(?:$LAST_AR\\s+)?(لقطة\\s+(?:ال)?شاشة|لقطه\\s+(?:ال)?شاشه|سكرين\\s*شوت|صورة\\s+(?:ال)?شاشة|صوره\\s+(?:ال)?شاشه)"
        val verb = "^$SEND_AR(?:\\s+لي)?\\s+"
        val forms = listOf(
            // verb + media + to + name
            Regex("$verb$media\\s+$TO_AR\\s*(.+)$") to Triple(1, 2, 3),
            // verb + to + name + media
            Regex("$verb$TO_AR\\s*(.+?)\\s+$media$") to Triple(2, 3, 1),
            // a screenshot without «آخر»: "أرسل لقطة الشاشة لأحمد"
            Regex("$verb$shot\\s+$TO_AR\\s*(.+)$") to Triple(0, 1, 2),
            Regex("$verb$TO_AR\\s*(.+?)\\s+$shot$") to Triple(0, 2, 1),
        )
        for ((re, idx) in forms) {
            val m = re.find(head) ?: continue
            val g = m.groupValues
            val word = g[idx.second]
            val kind = kindOf(word) ?: continue
            val count = (if (idx.first > 0) g[idx.first] else "").let { n -> if (n.isEmpty()) dual(word) else countOf(n) } ?: continue
            val contact = stripApp(g[idx.third]).trim()
            // "ابعت لي آخر صورة": «لي» is "to me", not a person called «ي».
            if (contact.length < 2) return AgentCommand.Unknown
            if (contact.isEmpty() || contact.split(' ').size > 4 || count !in 1..MAX_MEDIA) return if (count > MAX_MEDIA) AgentCommand.Unknown else null
            return AgentCommand.SendMedia(contact, kind, count, cap)
        }
        val en = Regex("^(?:send|share|forward)\\s+(?:me\\s+)?(?:the\\s+|my\\s+)?(?:last|latest|newest|most\\s+recent)\\s+(?:(\\d{1,2})\\s+)?$MEDIA_EN\\s+to\\s+(.+?)(?:\\s+(?:on|via)\\s+whats\\s?app)?$", RegexOption.IGNORE_CASE).find(head)
            ?: return null
        val n = en.groupValues[1].toIntOrNull() ?: 1
        val w = en.groupValues[2].lowercase()
        val kind = when { w.startsWith("screen") -> MediaKind.SCREENSHOT; w.startsWith("video") || w.startsWith("clip") -> MediaKind.VIDEO; else -> MediaKind.PHOTO }
        val who = en.groupValues[3].trim()
        if (who.isEmpty() || who.split(' ').size > 4) return null
        if (n !in 1..MAX_MEDIA) return AgentCommand.Unknown
        return AgentCommand.SendMedia(who, kind, n, cap)
    }

    private const val VOICE_AR = "(?:(?:رسالة|رساله|رسالتي)\\s+(?:صوتية|صوتيه|بصوتك|بالصوت)|فويس|ريكورد|تسجيل\\s+صوتي|بصمة\\s+صوتية|بصمه\\s+صوتيه)"

    /** "أرسل رسالة صوتية لأحمد: نص" / "ابعث لأحمد فويس: نص" / "send a voice message to Ahmed: text". */
    private fun sendVoice(t: String): AgentCommand? {
        val verb = "^$SEND_AR(?:\\s+لي)?\\s+"
        val forms = listOf(
            Regex("$verb$VOICE_AR\\s+$TO_AR\\s*(.+?)\\s*[:：]\\s*(.+)$", RegexOption.DOT_MATCHES_ALL),
            Regex("$verb$TO_AR\\s*(.+?)\\s+$VOICE_AR\\s*[:：]\\s*(.+)$", RegexOption.DOT_MATCHES_ALL),
            Regex("^(?:send|record)\\s+(?:a\\s+)?voice\\s+(?:message|note)\\s+to\\s+(.+?)\\s*[:：]\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
        )
        for (re in forms) {
            val m = re.find(t) ?: continue
            val who = stripApp(m.groupValues[1]).trim()
            val text = m.groupValues[2].trim()
            if (who.isEmpty() || who.split(' ').size > 4 || text.isEmpty()) return null
            return AgentCommand.SendVoice(who, text)
        }
        return null
    }

    private fun kindOf(w: String): MediaKind? = when {
        w.contains("شاش") || w.startsWith("سكرين") || w == "لقطتين" -> MediaKind.SCREENSHOT
        w.startsWith("صور") -> MediaKind.PHOTO
        w.startsWith("فيديو") || w.startsWith("مقط") || w == "مقاطع" -> MediaKind.VIDEO
        else -> null
    }

    /** No number written: a dual ("صورتين") is two, anything else one. */
    private fun dual(w: String): Int = if (w in setOf("صورتين", "لقطتين", "فيديوهين", "مقطعين")) 2 else 1

    private fun countOf(n: String): Int? {
        val digits = n.map { ch -> if (ch in '٠'..'٩') '0' + (ch - '٠') else ch }.joinToString("")
        digits.toIntOrNull()?.let { return it }
        return when (n) {
            "اثنين", "اثنتين", "إثنين", "تنين" -> 2
            "ثلاث", "ثلاثة", "ثلاثه", "تلات", "تلاتة" -> 3
            "أربع", "اربع", "أربعة", "اربعة" -> 4
            "خمس", "خمسة", "خمسه" -> 5
            "ست", "ستة" -> 6
            "سبع", "سبعة" -> 7
            "ثمان", "ثماني", "ثمانية" -> 8
            "تسع", "تسعة" -> 9
            "عشر", "عشرة" -> 10
            else -> null
        }
    }

    private fun sendArabic(t: String): AgentCommand? {
        val head = Regex("^$SEND_AR(?:\\s+(?:لي|رسالة|رساله)(?=\\s|$))*\\s*(.*)$").find(t) ?: return null
        var rest = head.groupValues[1].trim()
        // "رسالة" may come after the verb ("أرسل رسالة إلى ..").
        rest = rest.removePrefix("رسالة ").removePrefix("رساله ").trim()
        val toMatch = Regex("^$TO_AR\\s*(.+)$").find(rest) ?: return null
        rest = toMatch.groupValues[1].trim()
        // "لـ" and "ل" stick to the name; "لل" means the name itself starts with "ل" (لليلى -> ليلى),
        // or ل + «ال» with the alef dropped (للمدير -> المدير): common titles and relatives are known.
        if (toMatch.value.startsWith("لل")) {
            val word = rest.split(Regex("[\\s:：،,]"), limit = 2).first()
            if ("ا$word" in DEFINITE) rest = "ا$rest"
        }
        return splitContactAndMessage(stripApp(rest))
    }

    private fun sendEnglish(t: String): AgentCommand? {
        val m = Regex("^$SEND_EN\\s+(?:a\\s+)?(?:message\\s+|msg\\s+|text\\s+)?(?:to\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        return splitContactAndMessage(stripApp(m.groupValues[1]))
    }

    /** Words written «لل…» after «ل» that mean «ال…» (للمدير = to the manager). */
    private val DEFINITE = setOf(
        "المدير", "المديرة", "الوالد", "الوالدة", "الوالدين", "الحاج", "الحاجة", "الحاجه", "الأستاذ", "الاستاذ", "الأستاذة", "الاستاذة",
        "الدكتور", "الدكتورة", "الشيخ", "الخال", "الخالة", "العم", "العمة", "المعلم", "المعلمة", "السواق", "الجماعة", "الجماعه",
        "القروب", "المجموعة", "الشغل", "البيت", "الأسرة", "الاسرة", "العيلة", "الأولاد", "الاولاد", "البنات", "الزول", "الريس", "الرئيس",
    )

    private fun splitContactAndMessage(s: String): AgentCommand? {
        many(s)?.let { return it }
        // Without a separator the name's end is a guess: take the first word, and mark it so the
        // send is always shown for approval ("أرسل لأحمد سأتأخر").
        val sep = SEPARATORS.find(s) ?: return guessFirstWord(s)
        val contact = stripApp(s.substring(0, sep.range.first)).trim()
        val message = s.substring(sep.range.last + 1).trim()
        if (contact.isEmpty() || message.isEmpty() || contact.split(' ').size > 4) return null
        // "لأبوي وأمي" may be two people, or one name that starts with «و» ("أحمد وداعة"). Only the
        // contacts can tell, so it is a guess: the AI (which sees the contacts) splits it or asks.
        // «ود» alone is part of a Sudanese name ("عثمان ود الزين").
        val twoPeople = Regex("\\s+و(?!د(?:\\s|$))\\S").containsMatchIn(contact)
        return AgentCommand.SendMessage(contact, message, guessed = twoPeople)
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
