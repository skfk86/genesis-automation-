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
    fun candidateNames(screen: ScreenSnapshot, name: String, max: Int = 5): List<String> =
        screen.elements.asSequence()
            .filter { !it.editable }
            .mapNotNull { it.text?.trim() }
            .filter { it.contains(name) && it.length <= 40 && '\n' !in it }
            .distinct()
            .take(max)
            .toList()

    /** The open conversation shows [name] in its title bar. */
    fun conversationTitle(name: String) = Selector(
        texts = listOf(name), textContains = listOf(name), editable = false, region = Region.TOP,
        // The title bar only: a message bubble that mentions the name must never pass this check.
        textOnly = true, maxTextLength = NAME_MAX, topFraction = 0.14f,
    )

    private const val NAME_MAX = 60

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
            Step.Tap(resultFor(contact.trim()), STEP_PICK),
            Step.WaitFor(
                Verification.All(listOf(
                    Verification.InApp(pkg),
                    Verification.ElementPresent(p.input),
                    Verification.ElementPresent(conversationTitle(contact.trim())),
                )),
                STEP_VERIFY,
            ),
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
}
