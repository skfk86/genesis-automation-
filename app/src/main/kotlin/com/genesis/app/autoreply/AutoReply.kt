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
 * Reply agents: "رد على أحمد لمدة ساعة" starts an agent for that one person (up to [MAX_AGENTS] people at
 * once, each with its own conversation and instructions). Answers from the notification itself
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

    const val DEFAULT_MAX = 10
    /** How many people can have their own agent at the same time. */
    const val MAX_AGENTS = 5
    private const val PREFS = "genesis_autoreply"
    private const val KEY = "sessions"
    private const val OLD_KEY = "session"
    /** Wait for a short quiet moment, so a burst of messages gets one reply. */
    private const val QUIET_MS = 4_000L
    private val json = Json { ignoreUnknownKeys = true }
    private val LIST = kotlinx.serialization.builtins.ListSerializer(AutoReplySession.serializer())

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** One agent's memory while it runs: its conversation, what it sent, its pending reply. */
    private class Runtime {
        val history = mutableListOf<Pair<Boolean, String>>()
        /** What this agent sent, so its own messages (marker or not) are never mistaken for the owner's. */
        val sentTexts = ArrayDeque<String>()
        var pending: Runnable? = null
    }
    private val runtimes = mutableMapOf<String, Runtime>()
    private fun rt(s: AutoReplySession) = synchronized(runtimes) { runtimes.getOrPut(s.contact) { Runtime() } }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun accessSettings(): Intent =
        Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Every agent running now, oldest first. Ended ones (time up) are closed on the way. */
    @Synchronized
    fun sessions(context: Context): List<AutoReplySession> {
        val all = load(context)
        val now = System.currentTimeMillis()
        all.filter { now >= it.endMillis }.forEach { end(context, it.contact, "انتهت المدة") }
        return all.filter { now < it.endMillis }
    }

    /** The most recently started agent (for commands that don't name a person). */
    fun current(context: Context): AutoReplySession? = sessions(context).maxByOrNull { it.startMillis }

    /**
     * Starts an agent for [contact], or restarts it if one already runs for them. Null when
     * [MAX_AGENTS] other people already have one.
     */
    @Synchronized
    fun start(context: Context, contact: String, minutes: Int, owner: String): AutoReplySession? {
        val now = System.currentTimeMillis()
        val others = sessions(context).filterNot { same(it, contact) }
        if (others.size >= MAX_AGENTS) return null
        val keepStyle = sessions(context).firstOrNull { same(it, contact) }?.style
        val s = AutoReplySession(contact.trim(), owner, now, now + minutes * 60_000L, DEFAULT_MAX, style = keepStyle)
        synchronized(runtimes) { runtimes.remove(s.contact)?.pending?.let { main.removeCallbacks(it) } }
        write(context, others + s)
        main.postDelayed({ sessions(context) }, minutes * 60_000L + 1_000) // ends it on time while the app lives
        // Ask Android to (re)connect our listener in case HyperOS unbound it.
        runCatching { NotificationListenerService.requestRebind(ComponentName(context, GenesisNotificationListener::class.java)) }
        return s
    }

    /**
     * Gives an agent the owner's instruction ("قول ليها بجيك بعد المغرب"). Goes to the agent whose
     * person the instruction names, else to the most recent one. Null when none runs.
     */
    @Synchronized
    fun setStyle(context: Context, instruction: String): AutoReplySession? {
        val all = sessions(context)
        val s = all.firstOrNull { a -> listOfNotNull(a.matchedName, a.contact).any { n -> instruction.contains(n) } }
            ?: all.maxByOrNull { it.startMillis } ?: return null
        val updated = s.copy(style = listOfNotNull(s.style, instruction.trim()).joinToString("\n").takeLast(600))
        write(context, all.map { if (it.contact == s.contact) updated else it })
        return updated
    }

    /** Stops the agent for [contact], or every agent when null. Returns the ones stopped. */
    @Synchronized
    fun stop(context: Context, contact: String? = null): List<AutoReplySession> {
        val all = load(context)
        val (gone, kept) = all.partition { contact == null || same(it, contact) }
        write(context, kept)
        synchronized(runtimes) { gone.forEach { g -> runtimes.remove(g.contact)?.pending?.let { main.removeCallbacks(it) } } }
        return gone
    }

    private fun same(s: AutoReplySession, name: String) =
        NameMatch.same(s.contact, name) || s.matchedName?.let { NameMatch.same(it, name) } == true

    private fun end(context: Context, contact: String, why: String) {
        val all = load(context)
        val s = all.firstOrNull { it.contact == contact } ?: return
        write(context, all - s)
        synchronized(runtimes) { runtimes.remove(contact)?.pending?.let { main.removeCallbacks(it) } }
        Agent.get(context).log("انتهى وكيل الرد على ${s.matchedName ?: s.contact} ($why). أرسل ${s.sent} ${if (s.sent == 1) "رد" else "ردود"}.")
    }

    private fun update(context: Context, contact: String, f: (AutoReplySession) -> AutoReplySession): AutoReplySession? = synchronized(this) {
        val all = load(context)
        val s = all.firstOrNull { it.contact == contact } ?: return null
        val n = f(s)
        write(context, all.map { if (it.contact == contact) n else it })
        n
    }

    private fun load(context: Context): List<AutoReplySession> {
        val p = prefs(context)
        p.getString(KEY, null)?.let { raw -> return runCatching { json.decodeFromString(LIST, raw) }.getOrDefault(emptyList()) }
        // Before multi-agent: one session under the old key.
        val old = p.getString(OLD_KEY, null)?.let { runCatching { json.decodeFromString(AutoReplySession.serializer(), it) }.getOrNull() }
        return listOfNotNull(old).also { write(context, it); p.edit().remove(OLD_KEY).apply() }
    }

    private fun write(context: Context, list: List<AutoReplySession>) =
        prefs(context).edit().putString(KEY, json.encodeToString(LIST, list)).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- from the notification listener ----

    internal fun onNotification(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName != WhatsAppRecipes.PACKAGE && sbn.packageName != WhatsAppRecipes.BUSINESS_PACKAGE) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val running = sessions(context).ifEmpty { return }
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) ?: return
        if (style.isGroupConversation) return
        val messages = style.messages.ifEmpty { return }
        val last = messages.last()
        val sender = last.person?.name?.toString()?.trim()
        val title = (sender ?: n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())?.trim() ?: return
        // Each person has their own agent; this message belongs to the one whose person it is.
        val session = running.firstOrNull { matches(it, title) } ?: return
        val rt = rt(session)

        if (last.person == null || sender == null) {
            // The newest message is ours. If this agent did not send it, the owner wrote: hand over.
            val text = last.text?.toString()?.trim().orEmpty()
            if (rt.sentTexts.isNotEmpty() && text.isNotEmpty() && rt.sentTexts.none { it.trim() == text }) end(context, session.contact, "رددتَ بنفسك")
            return
        }
        val fresh = messages.filter { it.person != null && it.timestamp > maxOf(session.lastHandled, session.startMillis - 60_000) }
        if (fresh.isEmpty()) return
        // First reply: take the earlier messages the notification carries (both sides) as context,
        // so the reply follows the conversation instead of a single line.
        if (rt.history.isEmpty()) {
            messages.filter { it !in fresh }.forEach { m ->
                val t = m.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) rt.history += (m.person != null) to t.removePrefix(PREFIX.trim()).removeSuffix("🤖").trim()
            }
        }
        val action = replyAction(n) ?: return

        // Debounce: answer once after a short quiet moment.
        rt.pending?.let { main.removeCallbacks(it) }
        val r = Runnable {
            fresh.forEach { m -> m.text?.toString()?.let { rt.history += true to it } }
            respond(context, session.contact, title, fresh.maxOf { it.timestamp }, action)
        }
        rt.pending = r
        main.postDelayed(r, QUIET_MS)
    }

    private fun matches(s: AutoReplySession, title: String): Boolean =
        // Whole names only: "علي" answers "علي محمد" (when that is who was meant) but never "عليا".
        s.matchedName?.let { it == title } ?: (NameMatch.same(title, s.contact) || NameMatch.startsWithWord(title, s.contact))

    private fun respond(context: Context, contact: String, title: String, newest: Long, action: NotificationCompat.Action) {
        val session = sessions(context).firstOrNull { it.contact == contact } ?: return
        if (session.sent >= session.maxReplies) { end(context, contact, "وصل للحد الأقصى للردود"); return }
        update(context, contact) { it.copy(lastHandled = newest, matchedName = it.matchedName ?: title) }
        val rt = rt(session)
        scope.launch {
            val ai = Agent.get(context).aiModel(Agent.JOB_REPLY)
            val text = if (ai != null) {
                runCatching { ai.autoReply(session.owner, title, rt.history.toList(), session.style?.ifBlank { null } /* never the owner's private memory: this text answers someone else */, com.genesis.app.ui.Prefs.replyDialect(context)) }
                    .onFailure { e -> Agent.get(context).log("لم يعمل الذكاء الاصطناعي في الرد التلقائي: ${(e as? com.genesis.app.ai.AiException)?.userMessage ?: e.javaClass.simpleName}", failed = true) }
                    .getOrNull()?.takeIf { it.isNotBlank() }
            } else null
            val body = text ?: if (session.sent == 0) "${session.owner} مشغول الآن وسيرد عليك قريباً." else return@launch
            val full = marked(body, com.genesis.app.ui.Prefs.replyMarker(context))
            if (send(context, action, full)) {
                rt.sentTexts.addLast(full); while (rt.sentTexts.size > 20) rt.sentTexts.removeFirst()
                rt.history += false to body
                val now = update(context, contact) { it.copy(sent = it.sent + 1) } ?: return@launch
                Agent.get(context).log("↩️ رددتُ على $title: «$body»")
                if (now.sent >= now.maxReplies) end(context, contact, "وصل للحد الأقصى للردود")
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
    override fun onListenerConnected() { instance = this; runCatching { com.genesis.app.agent.TriggerHub.start(applicationContext) } }
    override fun onListenerDisconnected() { if (instance === this) instance = null; runCatching { com.genesis.app.agent.TriggerHub.stop(applicationContext) } }
    override fun onDestroy() { if (instance === this) instance = null; runCatching { com.genesis.app.agent.TriggerHub.stop(applicationContext) }; super.onDestroy() }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { AutoReply.onNotification(applicationContext, sbn) }
        runCatching { com.genesis.app.agent.TriggerHub.onNotification(applicationContext, sbn) }
    }

    companion object {
        @Volatile var instance: GenesisNotificationListener? = null
            private set
    }
}
