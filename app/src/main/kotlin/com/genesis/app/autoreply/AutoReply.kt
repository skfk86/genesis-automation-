package com.genesis.app.autoreply

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.genesis.app.agent.Agent
import com.genesis.automation.ui.NameMatch
import com.genesis.automation.ui.WhatsAppRecipes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One auto-reply session: answer [contact] until [endMillis], at most [maxReplies] times. */
@Serializable
data class AutoReplySession(
    val contact: String,
    val owner: String,
    val startMillis: Long,
    val endMillis: Long,
    val maxReplies: Int,
    val sent: Int = 0,
    /** WhatsApp's timestamp of the newest incoming message already answered. */
    val lastHandled: Long = 0,
    /** The name exactly as WhatsApp shows it, once the first message matched. */
    val matchedName: String? = null,
    /** The owner's own words about how to reply ("بشكل طبيعي وكأنك أنا"), given while it runs. */
    val style: String? = null,
)

/**
 * "رد على أحمد لمدة ساعة": answers one person's WhatsApp messages from the notification itself
 * (the same "Reply" a person uses in the notification shade). Nothing on screen moves, and it
 * works with the phone locked. The owner chooses in Settings whether replies carry "(رد آلي)", a 🤖, or no marker.
 * Ends on time, after [AutoReplySession.maxReplies], when the owner writes in that chat
 * themselves, or when stopped ("أوقف الرد التلقائي" or Settings).
 */
object AutoReply {

    const val PREFIX = "(رد آلي) "
    const val MARK_PREFIX = "prefix"
    const val MARK_ROBOT = "robot"
    const val MARK_NONE = "none"

    /** The reply as sent, with the marker the owner chose in Settings. */
    fun marked(body: String, mode: String): String = when (mode) {
        MARK_PREFIX -> PREFIX + body
        MARK_ROBOT -> "$body 🤖"
        else -> body
    }

    /** What we sent in this session, so our own messages (marker or not) are never mistaken for the owner's. */
    private val sentTexts = ArrayDeque<String>()
    const val DEFAULT_MAX = 10
    private const val PREFS = "genesis_autoreply"
    private const val KEY = "session"
    /** Wait for a short quiet moment, so a burst of messages gets one reply. */
    private const val QUIET_MS = 4_000L
    private val json = Json { ignoreUnknownKeys = true }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val history = mutableListOf<Pair<Boolean, String>>()
    private var lastSentText: String? = null
    private var pending: Runnable? = null

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun accessSettings(): Intent =
        Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @Synchronized
    fun current(context: Context): AutoReplySession? {
        val s = runCatching {
            json.decodeFromString(AutoReplySession.serializer(), prefs(context).getString(KEY, null) ?: return null)
        }.getOrNull() ?: return null
        if (System.currentTimeMillis() >= s.endMillis) { end(context, "انتهت المدة"); return null }
        return s
    }

    @Synchronized
    fun start(context: Context, contact: String, minutes: Int, owner: String): AutoReplySession {
        val now = System.currentTimeMillis()
        val s = AutoReplySession(contact.trim(), owner, now, now + minutes * 60_000L, DEFAULT_MAX)
        save(context, s)
        history.clear()
        lastSentText = null
        main.postDelayed({ current(context) }, minutes * 60_000L + 1_000) // ends it on time while the app lives
        // Ask Android to (re)connect our listener in case HyperOS unbound it.
        runCatching { NotificationListenerService.requestRebind(ComponentName(context, GenesisNotificationListener::class.java)) }
        return s
    }

    /** Changes how the running session talks; null when none is running. */
    @Synchronized
    fun setStyle(context: Context, instruction: String): AutoReplySession? {
        val s = current(context) ?: return null
        val updated = s.copy(style = listOfNotNull(s.style, instruction.trim()).joinToString("\n").takeLast(600))
        save(context, updated)
        return updated
    }

    @Synchronized
    fun stop(context: Context): AutoReplySession? {
        val s = runCatching { json.decodeFromString(AutoReplySession.serializer(), prefs(context).getString(KEY, null) ?: return null) }.getOrNull()
        prefs(context).edit().remove(KEY).apply()
        pending?.let { main.removeCallbacks(it) }
        history.clear()
        return s
    }

    private fun end(context: Context, why: String) {
        val s = stop(context) ?: return
        Agent.get(context).log("انتهى الرد التلقائي على ${s.matchedName ?: s.contact} ($why). أرسلتُ ${s.sent} ${if (s.sent == 1) "رد" else "ردود"}.")
    }

    private fun save(context: Context, s: AutoReplySession) =
        prefs(context).edit().putString(KEY, json.encodeToString(AutoReplySession.serializer(), s)).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- from the notification listener ----

    internal fun onNotification(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName != WhatsAppRecipes.PACKAGE && sbn.packageName != WhatsAppRecipes.BUSINESS_PACKAGE) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val session = current(context) ?: return
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) ?: return
        if (style.isGroupConversation) return
        val messages = style.messages.ifEmpty { return }
        val last = messages.last()
        val sender = last.person?.name?.toString()?.trim()
        val title = (sender ?: n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())?.trim() ?: return
        if (!matches(session, title)) return

        if (last.person == null || sender == null) {
            // The newest message is ours. If it is not our auto-reply, the owner wrote: hand over.
            val text = last.text?.toString()?.trim().orEmpty()
            if (lastSentText != null && text.isNotEmpty() && sentTexts.none { it.trim() == text }) end(context, "رددتَ بنفسك")
            return
        }
        val fresh = messages.filter { it.person != null && it.timestamp > maxOf(session.lastHandled, session.startMillis - 60_000) }
        if (fresh.isEmpty()) return
        // First reply of the session: take the earlier messages the notification carries (both
        // sides) as context, so the reply follows the conversation instead of a single line.
        if (history.isEmpty()) {
            messages.filter { it !in fresh }.forEach { m ->
                val t = m.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) history += (m.person != null) to t.removePrefix(PREFIX.trim()).removeSuffix("🤖").trim()
            }
        }
        val action = replyAction(n) ?: return

        // Debounce: answer once after a short quiet moment.
        pending?.let { main.removeCallbacks(it) }
        val r = Runnable {
            fresh.forEach { m -> m.text?.toString()?.let { history += true to it } }
            respond(context, title, fresh.maxOf { it.timestamp }, action)
        }
        pending = r
        main.postDelayed(r, QUIET_MS)
    }

    private fun matches(s: AutoReplySession, title: String): Boolean =
        // Whole names only: "علي" answers "علي محمد" (when that is who was meant) but never "عليا".
        s.matchedName?.let { it == title } ?: (NameMatch.same(title, s.contact) || NameMatch.startsWithWord(title, s.contact))

    private fun respond(context: Context, title: String, newest: Long, action: NotificationCompat.Action) {
        val session = current(context) ?: return
        if (session.sent >= session.maxReplies) { end(context, "وصلتُ للحد الأقصى للردود"); return }
        save(context, session.copy(lastHandled = newest, matchedName = session.matchedName ?: title))
        scope.launch {
            val ai = Agent.get(context).aiModel()
            val text = if (ai != null) {
                runCatching { ai.autoReply(session.owner, title, history.toList(), session.style?.ifBlank { null } /* never the owner's private memory: this text answers someone else */, com.genesis.app.ui.Prefs.replyDialect(context)) }
                    .onFailure { e -> Agent.get(context).log("لم يعمل الذكاء الاصطناعي في الرد التلقائي: ${(e as? com.genesis.app.ai.AiException)?.userMessage ?: e.javaClass.simpleName}", failed = true) }
                    .getOrNull()?.takeIf { it.isNotBlank() }
            } else null
            val body = text ?: if (session.sent == 0) "${session.owner} مشغول الآن وسيرد عليك قريباً." else return@launch
            val full = marked(body, com.genesis.app.ui.Prefs.replyMarker(context))
            if (send(context, action, full)) {
                lastSentText = full
                sentTexts.addLast(full); while (sentTexts.size > 20) sentTexts.removeFirst()
                history += false to body
                val now = current(context) ?: return@launch
                save(context, now.copy(sent = now.sent + 1))
                Agent.get(context).log("↩️ رددتُ على $title: «$body»")
                if (now.sent + 1 >= now.maxReplies) end(context, "وصلتُ للحد الأقصى للردود")
            } else {
                Agent.get(context).log("لم أستطع الرد على $title من الإشعار.", failed = true)
            }
        }
    }

    /** WhatsApp's "Reply" action: the one that takes free text. */
    internal fun replyAction(n: Notification): NotificationCompat.Action? {
        val all = (0 until NotificationCompat.getActionCount(n)).mapNotNull { NotificationCompat.getAction(n, it) } +
            NotificationCompat.WearableExtender(n).actions
        return all.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
    }

    internal fun send(context: Context, action: NotificationCompat.Action, text: String): Boolean = runCatching {
        val inputs = action.remoteInputs!!.map { ri ->
            RemoteInput.Builder(ri.resultKey).setLabel(ri.label).setAllowFreeFormInput(true).build()
        }.toTypedArray()
        val intent = Intent()
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        RemoteInput.addResultsToIntent(inputs, intent, results)
        (action.actionIntent as PendingIntent).send(context, 0, intent)
        true
    }.getOrDefault(false)
}

/** Android delivers WhatsApp notifications here once the user grants "notification access". */
class GenesisNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { AutoReply.onNotification(applicationContext, sbn) }
    }

    companion object {
        @Volatile var instance: GenesisNotificationListener? = null
            private set
    }
}
