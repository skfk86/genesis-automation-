package com.genesis.automation.ui

/** A simulated WhatsApp: chat list with a search button, a search screen, and conversations. */
class FakeWhatsApp(
    val contacts: List<String>,
    /** Whether the app reopens the last conversation when launched without "fresh". */
    var lastOpen: String? = null,
    /** Phone digits -> contact name, for click-to-chat links. */
    val phones: Map<String, String> = emptyMap(),
    /** Taps on a search result that land while the list refills (accepted, but nothing opens). */
    var lostResultTaps: Int = 0,
) : UiBackend {
    override val id = "fake-wa"
    private val pkg = WhatsAppRecipes.PACKAGE
    private var screen = "home"
    private var query = ""
    private var openChat: String? = null
    /** Each lost tap refills the results (the screen visibly changes, but no chat opens). */
    private var refills = 0
    var draft = ""
    val sent = mutableListOf<Pair<String, String>>()
    val performed = mutableListOf<UiOp>()
    private val w = 1080
    private val h = 2340

    private fun id(n: String) = "$pkg:id/$n"

    override suspend fun snapshot(): ScreenSnapshot {
        val els = mutableListOf<UiElement>()
        var ref = 0
        when (screen) {
            "home" -> {
                els += UiElement(ref++, Role.BUTTON, description = "Search", resourceId = id("menuitem_search"), bounds = Bounds(900, 60, 1040, 180), clickable = true)
                contacts.forEachIndexed { i, c ->
                    els += UiElement(ref++, Role.TEXT, text = c, resourceId = id("conversations_row_contact_name"), bounds = Bounds(200, 300 + i * 160, 900, 380 + i * 160))
                }
            }
            "search" -> {
                els += UiElement(ref++, Role.TEXT_FIELD, text = query.ifEmpty { null }, resourceId = id("search_input"), bounds = Bounds(120, 60, 1000, 180), editable = true, clickable = true)
                if (refills > 0) els += UiElement(ref++, Role.TEXT, text = "Chats", bounds = Bounds(40, 200, 400, 260))
                if (query.isNotEmpty()) contacts.filter { it.contains(query) }.forEachIndexed { i, c ->
                    els += UiElement(ref++, Role.TEXT, text = c, resourceId = id("conversations_row_contact_name"), bounds = Bounds(200, 300 + i * 160, 900, 380 + i * 160), clickable = true)
                }
            }
            "chat" -> {
                val name = openChat!!
                els += UiElement(ref++, Role.TEXT, text = name, resourceId = id("conversation_contact_name"), bounds = Bounds(200, 60, 800, 160))
                var top = 400
                sent.filter { it.first == name }.forEach { (_, m) ->
                    els += UiElement(ref++, Role.TEXT, text = m, resourceId = id("message_text"), bounds = Bounds(w - 700, top, w - 40, top + 100)); top += 160
                }
                els += UiElement(ref++, Role.TEXT_FIELD, text = draft.ifEmpty { null }, resourceId = id("entry"), bounds = Bounds(40, 2150, w - 200, 2280), editable = true, clickable = true)
                els += UiElement(ref, Role.BUTTON, description = "Send", resourceId = id("send"), bounds = Bounds(w - 180, 2150, w - 40, 2280), clickable = true)
            }
        }
        return ScreenSnapshot(pkg, els, w, h, 0)
    }

    override suspend fun perform(op: UiOp): OpResult {
        performed += op
        when (op) {
            is UiOp.LaunchApp -> when {
                op.uri != null -> {
                    val phone = Regex("phone=(\\d+)").find(op.uri)!!.groupValues[1]
                    val name = phones[phone]
                    if (name != null) { screen = "chat"; openChat = name; draft = java.net.URLDecoder.decode(op.uri.substringAfter("text="), "UTF-8") } else screen = "home"
                }
                !op.fresh && lastOpen != null -> { screen = "chat"; openChat = lastOpen }
                else -> { screen = "home"; query = "" }
            }
            is UiOp.SetText -> if (screen == "search") query = op.text else if (screen == "chat") draft = op.text
            is UiOp.Tap -> when {
                op.target.resourceId == id("menuitem_search") -> screen = "search"
                op.target.resourceId == id("conversations_row_contact_name") && lostResultTaps > 0 -> { lostResultTaps--; refills++ }
                op.target.resourceId == id("conversations_row_contact_name") -> { screen = "chat"; openChat = op.target.text; draft = "" }
                op.target.resourceId == id("send") && draft.isNotEmpty() -> { sent += openChat!! to draft; draft = "" }
            }
            else -> Unit
        }
        return OpResult(true)
    }
}
