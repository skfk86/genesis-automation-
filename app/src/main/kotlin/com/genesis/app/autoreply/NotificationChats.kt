package com.genesis.app.autoreply

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.genesis.automation.ui.GmailRecipes
import com.genesis.automation.ui.WhatsAppRecipes
import kotlinx.coroutines.delay

/** One conversation (or email) that has a notification on the phone right now. */
data class NotificationChat(
    val title: String,
    val isGroup: Boolean,
    /** (sender, text), oldest first; sender null = the phone's owner. */
    val messages: List<Pair<String?, String>>,
    val reply: NotificationCompat.Action?,
    val postTime: Long,
    /** The app's package and its name as the person knows it ("واتساب", "Gmail", "Telegram"…). */
    val pkg: String = WhatsAppRecipes.PACKAGE,
    val app: String = "واتساب",
    val isEmail: Boolean = false,
    /** For an email without inline reply: the notification's own "Reply" button (opens Gmail's reply screen). */
    val openReply: PendingIntent? = null,
)

/**
 * Conversations currently in the notification shade, read through the notification listener (no
 * screen navigation). Used to send straight from a notification, for "ماذا فاتني؟" (all messaging
 * and email apps) and to reply to an email.
 */
object NotificationChats {

    private val WHATSAPP = setOf(WhatsAppRecipes.PACKAGE, WhatsAppRecipes.BUSINESS_PACKAGE)
    private val KNOWN_NAMES = mapOf(
        WhatsAppRecipes.PACKAGE to "واتساب", WhatsAppRecipes.BUSINESS_PACKAGE to "واتساب أعمال",
        GmailRecipes.PACKAGE to "Gmail", "com.google.android.apps.messaging" to "الرسائل",
        "org.telegram.messenger" to "Telegram", "com.facebook.orca" to "Messenger",
    )

    /** WhatsApp conversations only (sending and auto-reply never touch other apps). */
    fun list(): List<NotificationChat> = all(null).filter { it.pkg in WHATSAPP }

    /** Every messaging and email app (for "ماذا فاتني؟"), newest first. */
    fun everything(context: Context): List<NotificationChat> = all(context)

    /** Emails waiting in the notifications (Gmail first: it is the one GENESIS can reply in). */
    fun emails(context: Context): List<NotificationChat> = all(context).filter { it.isEmail }

    private fun all(context: Context?): List<NotificationChat> {
        val listener = GenesisNotificationListener.instance ?: return emptyList()
        val active = runCatching { listener.activeNotifications.toList() }.getOrDefault(emptyList())
        val own = listener.packageName
        return active.asSequence()
            .filter { it.packageName != own && !it.isOngoing }
            .filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .mapNotNull { read(it, context) }
            .sortedByDescending { it.postTime }
            .distinctBy { it.pkg + "\u0000" + it.title }
            .toList()
    }

    private fun read(sbn: StatusBarNotification, context: Context?): NotificationChat? {
        val n = sbn.notification
        val pkg = sbn.packageName
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val isEmail = n.category == Notification.CATEGORY_EMAIL || pkg == GmailRecipes.PACKAGE
        val isMessage = pkg in WHATSAPP || style != null || n.category == Notification.CATEGORY_MESSAGE
        if (!isEmail && !isMessage) return null
        val extras = n.extras
        val title = (style?.conversationTitle ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val messages = if (style != null && !isEmail) {
            style.messages.mapNotNull { m -> m.text?.toString()?.let { (m.person?.name?.toString()) to it } }
        } else {
            // Email: subject + start of the body (EXTRA_BIG_TEXT when expanded, else EXTRA_TEXT).
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
                ?.toString()?.trim()
            listOfNotNull(text?.takeIf { it.isNotEmpty() }?.let { title to it.take(400) })
        }
        if (messages.isEmpty()) return null
        val inline = AutoReply.replyAction(n)
        val open = if (isEmail && inline == null) replyButton(n) else null
        return NotificationChat(
            title, style?.isGroupConversation == true, messages, inline, sbn.postTime,
            pkg = pkg, app = appName(context, pkg), isEmail = isEmail, openReply = open,
        )
    }

    /** The notification button labelled Reply (not "Reply all"), for apps without inline reply. */
    private fun replyButton(n: Notification): PendingIntent? {
        val actions = (0 until NotificationCompat.getActionCount(n)).mapNotNull { NotificationCompat.getAction(n, it) }
        return actions.firstOrNull { a ->
            val t = a.title?.toString()?.trim()?.lowercase() ?: return@firstOrNull false
            t == "reply" || t == "رد" || t == "ردّ" || t == "الرد"
        }?.actionIntent
    }

    private fun appName(context: Context?, pkg: String): String = KNOWN_NAMES[pkg] ?: context?.let {
        runCatching { it.packageManager.getApplicationLabel(it.packageManager.getApplicationInfo(pkg, 0)).toString() }
            .getOrNull()
    } ?: pkg.substringAfterLast('.')

    /**
     * The WhatsApp conversation named [contact]: an exact title, else the only title containing it.
     * Two or more possible = null (the caller falls back to the on-screen path, which asks).
     */
    fun find(contact: String): NotificationChat? = pick(list().filter { it.reply != null }, contact)

    /** The email from [from] (sender name as shown in the notification); null when none or several. */
    fun findEmail(context: Context, from: String): NotificationChat? =
        pick(emails(context).filter { it.reply != null || it.openReply != null }, from)

    private fun pick(all: List<NotificationChat>, name: String): NotificationChat? {
        val key = name.normalized()
        all.filter { it.title.normalized() == key }.let { if (it.size == 1) return it[0]; if (it.size > 1) return null }
        return all.filter { it.title.normalized().contains(key) }.singleOrNull()
    }

    fun send(context: Context, chat: NotificationChat, text: String): Boolean =
        chat.reply?.let { AutoReply.send(context, it, text) } ?: false

    /** After a send, WhatsApp updates the notification with the sent text: wait briefly for it. */
    suspend fun confirmSent(title: String, text: String, timeoutMs: Long = 3_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val chat = list().firstOrNull { it.title == title }
            if (chat == null) return true // WhatsApp cleared the notification after the reply: it was taken
            if (chat.messages.any { (sender, t) -> sender == null && t.trim() == text.trim() }) return true
            delay(250)
        }
        return false
    }

    private fun String.normalized(): String =
        trim().lowercase().replace(Regex("\\s+"), " ")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه')
}
