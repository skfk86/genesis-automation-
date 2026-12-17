package com.genesis.app.autoreply

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import com.genesis.automation.ui.WhatsAppRecipes
import kotlinx.coroutines.delay

/** One WhatsApp conversation that has a notification on the phone right now. */
data class NotificationChat(
    val title: String,
    val isGroup: Boolean,
    /** (sender, text), oldest first; sender null = the phone's owner. */
    val messages: List<Pair<String?, String>>,
    val reply: NotificationCompat.Action?,
    val postTime: Long,
)

/**
 * The WhatsApp conversations currently in the notification shade, read through the notification
 * listener (no screen navigation). Used to send straight from a notification and for "ماذا فاتني؟".
 */
object NotificationChats {

    fun list(): List<NotificationChat> {
        val listener = GenesisNotificationListener.instance ?: return emptyList()
        val active = runCatching { listener.activeNotifications.toList() }.getOrDefault(emptyList())
        return active.asSequence()
            .filter { it.packageName == WhatsAppRecipes.PACKAGE || it.packageName == WhatsAppRecipes.BUSINESS_PACKAGE }
            .filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .mapNotNull { sbn ->
                val n = sbn.notification
                val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
                val title = (style?.conversationTitle ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim()
                    ?: return@mapNotNull null
                val messages = style?.messages?.mapNotNull { m ->
                    m.text?.toString()?.let { (m.person?.name?.toString()) to it }
                } ?: listOfNotNull(n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let { title to it })
                NotificationChat(title, style?.isGroupConversation == true, messages, AutoReply.replyAction(n), sbn.postTime)
            }
            .sortedByDescending { it.postTime }
            .distinctBy { it.title }
            .toList()
    }

    /**
     * The conversation named [contact]: an exact title, else the only title containing it.
     * Two or more possible = null (the caller falls back to the on-screen path, which asks).
     */
    fun find(contact: String): NotificationChat? {
        val all = list().filter { it.reply != null }
        val key = contact.normalized()
        all.filter { it.title.normalized() == key }.let { if (it.size == 1) return it[0]; if (it.size > 1) return null }
        val partial = all.filter { it.title.normalized().contains(key) }
        return partial.singleOrNull()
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
