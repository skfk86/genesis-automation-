package com.genesis.automation.ui

/** Proof for chat sends: how many outgoing bubbles show exactly this text. */
class OutgoingTextProof(private val reader: ChatScreenReader, private val text: String) : EffectProof {
    override val label = "outgoing bubble with the message"
    private val wanted = text.normalizedForMatch()

    /**
     * Bubbles that show the message, on either side. The side is not trusted here: it is read from where
     * the send button is, and WhatsApp swaps that button for the microphone the moment the text is sent,
     * so right after sending an outgoing bubble could be read as incoming (the phone said "could not
     * confirm" although the message was sent). The check is "one more than before pressing send", so
     * only the bubble that appeared after the tap can make it pass. WhatsApp may add the time or a mark
     * after the text in the same view, so a short tail after the exact message is allowed.
     */
    override fun count(s: ScreenSnapshot) =
        reader.read(s).messages.count { matches(it.text.normalizedForMatch()) }

    private fun matches(shown: String): Boolean =
        shown == wanted || (shown.startsWith(wanted) && shown.length - wanted.length <= 12 && !shown[wanted.length].isLetter())
}

/**
 * Generic chat recipes. The same steps work for WhatsApp, the fixture app, or any app the
 * generic profile can read; only the [ChatProfile] differs.
 */
object ChatRecipes {

    /**
     * Type [message] into the open conversation and send it once, with approval.
     * Starts from the conversation screen already open (the user or a previous step opened it).
     */
    fun sendInOpenChat(
        taskId: String,
        profile: ChatProfile,
        appPackage: String,
        conversationLabel: String,
        message: String,
        effectKey: String,
    ): UiTask {
        require(message.isNotBlank()) { "message must not be blank" }
        val reader = ChatScreenReader(profile)
        return UiTask(
            id = taskId,
            name = "send message (${profile.name})",
            allowedPackages = setOf(appPackage),
            steps = listOf(
                Step.WaitFor(Verification.InApp(appPackage), "conversation is open in $appPackage"),
                Step.WaitFor(Verification.ElementPresent(profile.input), "message field visible"),
                Step.TypeText(profile.input, message, "type the reply"),
                Step.Effect(
                    key = effectKey,
                    action = profile.send,
                    app = appPackage,
                    title = "إرسال رسالة إلى $conversationLabel",
                    content = message,
                    proof = OutgoingTextProof(reader, message),
                    notDeliveredEvidence = Verification.FieldContains(profile.input, message),
                    label = "press send once and confirm the bubble",
                ),
            ),
        )
    }
}
