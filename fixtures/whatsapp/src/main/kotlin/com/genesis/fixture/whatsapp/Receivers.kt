package com.genesis.fixture.whatsapp

import com.whatsapp.R

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Messages arriving "from other people", posted the way WhatsApp posts them: a MessagingStyle
 * notification per chat, with a "رد" action that has a reply box (RemoteInput). GENESIS reads these
 * for «ماذا فاتني؟», auto-reply and the fast send from a notification.
 */
object Notifier {
    private const val CHANNEL = "messages"
    const val KEY_REPLY = "reply_text"
    const val EXTRA_NAME = "name"

    private fun id(name: String) = 1000 + (Store.contacts.indexOfFirst { it.name == name }.takeIf { it >= 0 } ?: name.hashCode() and 0xfff)

    fun post(c: Context, name: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "الرسائل", NotificationManager.IMPORTANCE_HIGH))
        val me = Person.Builder().setName("أنت").build()
        val them = Person.Builder().setName(name).build()
        val style = Notification.MessagingStyle(me)
        // The unread tail of the chat: incoming messages after the last one the owner sent, plus the owner's own replies sent from the notification.
        val pending = c.getSharedPreferences("fake_whatsapp_notif", Context.MODE_PRIVATE).getString(name, "").orEmpty()
            .split('\u0001').filter { it.isNotEmpty() }
        if (pending.isEmpty()) { nm.cancel(id(name)); return }
        val now = System.currentTimeMillis()
        pending.forEachIndexed { i, line ->
            val outgoing = line.startsWith("<")
            style.addMessage(Notification.MessagingStyle.Message(line.drop(1), now - (pending.size - i) * 1000L, if (outgoing) null else them))
        }
        val replyIntent = Intent(c, ReplyReceiver::class.java).putExtra(EXTRA_NAME, name).setPackage(c.packageName)
        val pi = PendingIntent.getBroadcast(c, id(name), replyIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val action = Notification.Action.Builder(null, "رد", pi)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("رد").build())
            .setAllowGeneratedReplies(true)
            .build()
        val open = PendingIntent.getActivity(c, id(name), Intent(c, ConversationActivity::class.java).putExtra(ConversationActivity.NAME, name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(name)
            .setContentText(pending.last().drop(1))
            .setStyle(style)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .addAction(action)
            .build()
        nm.notify(id(name), n)
        android.util.Log.i("FakeWA", "notification posted for $name (${pending.size} lines), enabled=${nm.areNotificationsEnabled()}")
    }

    fun remember(c: Context, name: String, text: String, outgoing: Boolean) {
        val p = c.getSharedPreferences("fake_whatsapp_notif", Context.MODE_PRIVATE)
        val old = p.getString(name, "").orEmpty()
        p.edit().putString(name, old + (if (old.isEmpty()) "" else "\u0001") + (if (outgoing) "<" else ">") + text).commit()
    }

    fun clear(c: Context) {
        c.getSharedPreferences("fake_whatsapp_notif", Context.MODE_PRIVATE).edit().clear().commit()
        c.getSystemService(NotificationManager::class.java).cancelAll()
    }
}

/**
 * adb control for the tests (explicit component, so nothing else can reach it by accident):
 *   am broadcast -n com.whatsapp/com.genesis.fixture.whatsapp.ControlReceiver -a INCOMING --es from "سارة" --es text "وينك؟"
 *   (or from64/text64 with base64 UTF-8, for callers that cannot quote)
 *   am broadcast -n com.whatsapp/com.genesis.fixture.whatsapp.ControlReceiver -a CLEAR_NOTIFICATIONS
 */
class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        when (intent.action) {
            "INCOMING" -> {
                fun extra(k: String) = intent.getStringExtra(k) ?: intent.getStringExtra(k + "64")
                    ?.let { String(android.util.Base64.decode(it, android.util.Base64.DEFAULT)) }
                val from = extra("from") ?: return
                val text = extra("text") ?: return
                Store.add(c, from, Msg(text, outgoing = false))
                Notifier.remember(c, from, text, outgoing = false)
                Notifier.post(c, from)
            }
            "CLEAR_NOTIFICATIONS" -> Notifier.clear(c)
        }
    }
}

/** The owner answered from the notification's reply box: the message is sent and shows in the chat. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val name = intent.getStringExtra(Notifier.EXTRA_NAME) ?: return
        android.util.Log.i("FakeWA", "reply from notification for $name")
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()?.trim()
        if (text.isNullOrEmpty()) return
        Store.add(c, name, Msg(text, outgoing = true), how = "notification")
        // Like WhatsApp: the reply is added to the notification under the person's messages.
        Notifier.remember(c, name, text, outgoing = true)
        Notifier.post(c, name)
    }
}
