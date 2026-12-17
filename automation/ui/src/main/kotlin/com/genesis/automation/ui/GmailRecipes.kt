package com.genesis.automation.ui

/**
 * Replying to an email in the Gmail app. The app opens the reply screen from the email's own
 * notification ("Reply"), so the recipient and subject are Gmail's, not guessed; the recipe only
 * types the body and presses Send after approval.
 */
object GmailRecipes {

    const val PACKAGE = "com.google.android.gm"
    const val STEP_WAIT = "أنتظر شاشة الرد في Gmail"
    const val STEP_TYPE = "أكتب الرد"
    const val STEP_SEND = "أرسل الإيميل بعد موافقتك"

    private fun id(name: String) = "$PACKAGE:id/$name"

    /** The body is the lowest editable field of the compose screen (From, To, Subject sit above it). */
    val body = Selector(
        resourceIds = listOf("wc_body", "body", "body_wrapper").map(::id),
        roles = setOf(Role.TEXT_FIELD), editable = true, region = Region.BOTTOM, allowRoleOnly = true,
    )

    val send = Selector(
        resourceIds = listOf(id("send")),
        descriptions = listOf("Send", "إرسال", "ارسال"),
        region = Region.TOP,
    )

    /** Sent = the compose screen closed (its Send button is gone). */
    private object ComposeClosed : EffectProof {
        override val label = "compose screen closed"
        override fun count(s: ScreenSnapshot) = if (s.packageName != PACKAGE || Locator.find(s, send) == null) 1 else 0
    }

    fun reply(taskId: String, to: String, message: String, effectKey: String): UiTask {
        require(message.isNotBlank()) { "message must not be blank" }
        return UiTask(
            id = taskId,
            name = "gmail: reply",
            allowedPackages = setOf(PACKAGE),
            steps = listOf(
                Step.WaitFor(
                    Verification.All(listOf(Verification.InApp(PACKAGE), Verification.ElementPresent(send), Verification.ElementPresent(body))),
                    STEP_WAIT, timeoutMillis = 8_000,
                ),
                Step.TypeText(body, message, STEP_TYPE),
                Step.Effect(
                    key = effectKey,
                    action = send,
                    app = "Gmail",
                    title = "الرد على إيميل $to",
                    content = message,
                    proof = ComposeClosed,
                    notDeliveredEvidence = Verification.FieldContains(body, message),
                    label = STEP_SEND,
                    confirmTimeoutMillis = 6_000,
                ),
            ),
        )
    }
}
