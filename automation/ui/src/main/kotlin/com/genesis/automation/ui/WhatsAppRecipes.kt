package com.genesis.automation.ui

/**
 * WhatsApp tasks built from the generic steps. Every task opens WhatsApp fresh on its chat list,
 * finds the conversation through WhatsApp's own search and checks the open conversation is the
 * right one before anything is typed. A wrong or ambiguous contact stops the task; it never
 * guesses.
 *
 * Step labels are shown to the user while the task runs, so they are written in Arabic.
 */
object WhatsAppRecipes {

    const val PACKAGE = "com.whatsapp"
    const val BUSINESS_PACKAGE = "com.whatsapp.w4b"

    /** Labels the app maps to friendly failure messages. */
    const val STEP_OPEN = "أفتح واتساب"
    const val STEP_SEARCH = "أفتح البحث"
    const val STEP_TYPE_NAME = "أبحث عن جهة الاتصال"
    const val STEP_PICK = "أختار المحادثة"
    const val STEP_VERIFY = "أتأكد أنها المحادثة الصحيحة"
    const val STEP_TYPE_MESSAGE = "أكتب الرسالة"
    const val STEP_SEND = "أرسل بعد موافقتك"
    const val STEP_OPEN_DIRECT = "أفتح المحادثة مباشرة"

    private fun id(pkg: String, name: String) = "$pkg:id/$name"

    fun searchButton(pkg: String = PACKAGE) = Selector(
        resourceIds = listOf("menuitem_search", "my_search_bar", "search_bar", "search_bar_inner_layout").map { id(pkg, it) },
        // Exact labels only: a looser match could hit a chat row and open a real conversation.
        descriptions = listOf("Search", "بحث", "ابحث"),
        region = Region.TOP,
    )

    fun searchField(pkg: String = PACKAGE) = Selector(
        resourceIds = listOf("search_input", "search_src_text").map { id(pkg, it) },
        roles = setOf(Role.TEXT_FIELD), editable = true, region = Region.TOP, allowRoleOnly = true,
    )

    /** The search result whose name is exactly [name] (or uniquely contains it). Two matches = stop. */
    fun resultFor(name: String) = Selector(
        texts = listOf(name), textContains = listOf(name),
        editable = false, region = Region.TOP, requireUnique = true,
        // A chat row's description holds its last message, and search lists matching messages too:
        // only a short visible name may be picked, never a message that mentions the name.
        textOnly = true, maxTextLength = NAME_MAX,
    )

    /**
     * The distinct names on the search results screen that contain [name] (for "which one?").
     * Short, non-editable texts only, so message previews and the search field are left out.
     */
    fun candidateNames(screen: ScreenSnapshot, name: String, max: Int = 5): List<String> {
        val texts = screen.elements.filter { !it.editable && it.text != null }
        // WhatsApp marks the contact name in each result row; when those ids are there, trust only them,
        // so message previews ("Meta AI: …", "من Meta AI") never turn into fake people.
        val named = texts.filter { it.resourceId?.contains("contact_name") == true || it.resourceId?.endsWith("/conversations_row_contact_name") == true }
        val pool = (named.ifEmpty { texts.filter { it.resourceId?.contains("message") != true } })
        return pool.asSequence()
            .mapNotNull { it.text?.trim()?.trimEnd(':', '：')?.trim() }
            .filter { it.contains(name) && it.length <= 40 && '\n' !in it }
            .filter { t -> PREVIEW_PREFIXES.none { t.startsWith(it) } }
            .distinct()
            .take(max)
            .toList()
    }

    /** Words WhatsApp puts before a name in previews and system lines, never part of a contact name. */
    private val PREVIEW_PREFIXES = listOf("من ", "إلى ", "الى ", "أنت:", "You:", "From ", "To ")

    /** The open conversation shows [name] in its title bar. */
    fun conversationTitle(name: String) = Selector(
        texts = listOf(name), textContains = listOf(name), editable = false, region = Region.TOP,
        // The title bar only: a message bubble that mentions the name must never pass this check.
        textOnly = true, maxTextLength = NAME_MAX, topFraction = 0.14f,
    )

    private const val NAME_MAX = 60

    /**
     * The conversation with [name] is open. The search box (found by its id only) must be gone: while it
     * is on screen, its text field could pass for the message box and a result row for the chat title,
     * and the message would be typed into the search.
     */
    fun chatOpened(pkg: String, name: String): Verification = Verification.All(listOf(
        Verification.InApp(pkg),
        Verification.Not(Verification.ElementPresent(Selector(resourceIds = searchField(pkg).resourceIds, editable = true))),
        Verification.ElementPresent(profile(pkg).input),
        Verification.ElementPresent(conversationTitle(name)),
    ))

    fun profile(pkg: String): ChatProfile =
        if (pkg == PACKAGE) ChatProfile.WHATSAPP
        else ChatProfile.WHATSAPP.copy(
            name = "whatsapp-business", packageName = pkg,
            input = ChatProfile.WHATSAPP.input.copy(resourceIds = listOf(id(pkg, "entry"))),
            send = ChatProfile.WHATSAPP.send.copy(resourceIds = listOf(id(pkg, "send"))),
            messageTextIds = listOf(id(pkg, "message_text")),
        )

    /** Steps that leave the conversation with [contact] open and verified. */
    fun openChatSteps(contact: String, pkg: String = PACKAGE): List<Step> {
        require(contact.isNotBlank()) { "contact must not be blank" }
        val p = profile(pkg)
        return listOf(
            Step.Launch(pkg, STEP_OPEN, fresh = true),
            Step.Tap(searchButton(pkg), STEP_SEARCH),
            Step.TypeText(searchField(pkg), contact.trim(), STEP_TYPE_NAME),
            Step.Tap(resultFor(contact.trim()), STEP_PICK, expect = chatOpened(pkg, contact.trim())),
            Step.WaitFor(chatOpened(pkg, contact.trim()), STEP_VERIFY),
        )
    }

    fun openChat(taskId: String, contact: String, pkg: String = PACKAGE): UiTask =
        UiTask(taskId, "whatsapp: open chat", setOf(pkg), openChatSteps(contact, pkg))

    /**
     * The fast path: WhatsApp's official click-to-chat link opens the conversation with [phone]
     * (digits with country code) directly, no search. [contact] is the name WhatsApp shows in the
     * title bar, checked before anything is typed.
     */
    fun sendByPhone(taskId: String, contact: String, phone: String, message: String, effectKey: String, pkg: String = PACKAGE): UiTask {
        require(message.isNotBlank()) { "message must not be blank" }
        val digits = phone.filter { it.isDigit() }
        require(digits.length in 7..15) { "phone must have a country code" }
        val p = profile(pkg)
        val link = "https://api.whatsapp.com/send?phone=$digits&text=" +
            java.net.URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return UiTask(
            id = taskId,
            name = "whatsapp: send message (direct)",
            allowedPackages = setOf(pkg),
            steps = listOf(
                Step.Launch(pkg, STEP_OPEN_DIRECT, fresh = true, uri = link),
                Step.WaitFor(
                    Verification.All(listOf(
                        Verification.InApp(pkg),
                        Verification.ElementPresent(p.input),
                        Verification.ElementPresent(conversationTitle(contact.trim())),
                    )),
                    STEP_VERIFY,
                ),
                // The link already filled the box; typing it again makes the text exact.
                Step.TypeText(p.input, message, STEP_TYPE_MESSAGE),
                Step.Effect(
                    key = effectKey,
                    action = p.send,
                    app = "واتساب",
                    title = "إرسال رسالة إلى ${contact.trim()}",
                    content = message,
                    proof = OutgoingTextProof(ChatScreenReader(p), message),
                    notDeliveredEvidence = Verification.FieldContains(p.input, message),
                    label = STEP_SEND,
                ),
            ),
        )
    }

    /** Opens the conversation with [contact], types [message] and sends it once after approval. */
    fun sendMessage(taskId: String, contact: String, message: String, effectKey: String, pkg: String = PACKAGE): UiTask {
        require(message.isNotBlank()) { "message must not be blank" }
        val p = profile(pkg)
        val reader = ChatScreenReader(p)
        return UiTask(
            id = taskId,
            name = "whatsapp: send message",
            allowedPackages = setOf(pkg),
            steps = openChatSteps(contact, pkg) + listOf(
                Step.TypeText(p.input, message, STEP_TYPE_MESSAGE),
                Step.Effect(
                    key = effectKey,
                    action = p.send,
                    app = "واتساب",
                    title = "إرسال رسالة إلى ${contact.trim()}",
                    content = message,
                    proof = OutgoingTextProof(reader, message),
                    notDeliveredEvidence = Verification.FieldContains(p.input, message),
                    label = STEP_SEND,
                ),
            ),
        )
    }

    /** WhatsApp's send button on the media preview, or "Send" in the document dialog. */
    fun mediaSend(pkg: String) = Selector(
        resourceIds = listOf(id(pkg, "send"), "android:id/button1"),
        descriptions = listOf("Send", "إرسال", "ارسال"),
        texts = listOf("Send", "SEND", "إرسال", "ارسال"),
        roles = setOf(Role.BUTTON, Role.IMAGE),
    )

    /**
     * Sends a picture or file to [phone] (digits with country code): Android's share to WhatsApp
     * with the chat's number opens the send preview for that one chat, then send is tapped once
     * after approval. Proof: WhatsApp is back in the conversation (its message box shows).
     */
    fun sendMediaByPhone(taskId: String, contact: String, phone: String, file: ShareSpec, effectKey: String, pkg: String = PACKAGE): UiTask {
        val digits = phone.filter { it.isDigit() }
        require(digits.length in 7..15) { "phone must have a country code" }
        val p = profile(pkg)
        val send = mediaSend(pkg)
        return UiTask(
            id = taskId,
            name = "whatsapp: send file (direct)",
            allowedPackages = setOf(pkg),
            steps = listOf(
                Step.Launch(pkg, STEP_OPEN_DIRECT, share = file.copy(jid = "$digits@s.whatsapp.net")),
                Step.WaitFor(Verification.All(listOf(Verification.InApp(pkg), Verification.ElementPresent(send))), STEP_VERIFY),
                Step.Effect(
                    key = effectKey,
                    action = send,
                    app = "واتساب",
                    title = "إرسال ${file.label} إلى ${contact.trim()}",
                    content = listOfNotNull(file.label, file.caption).joinToString(" · "),
                    proof = BackInChatProof(p),
                    notDeliveredEvidence = Verification.ElementPresent(send),
                    label = STEP_SEND,
                    confirmTimeoutMillis = 12_000,
                ),
            ),
        )
    }
}

/**
 * Files to hand to an app with Android's share: content [uri] (and [more] for several, sent together),
 * their [mime] type, optional chat and caption.
 */
data class ShareSpec(val uri: String, val mime: String, val label: String, val caption: String? = null, val jid: String? = null, val more: List<String> = emptyList())

/** After sending from the preview, WhatsApp returns to the conversation: its message box shows again. */
class BackInChatProof(private val p: ChatProfile) : EffectProof {
    override val label = "back in the conversation after sending"
    override fun count(s: ScreenSnapshot) = if (Verification.ElementPresent(p.input).check(s)) 1 else 0
}
