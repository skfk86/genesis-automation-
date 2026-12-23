package com.genesis.app.ui

import android.content.Context
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.togetherWith
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.genesis.app.agent.Agent

class MainActivity : ComponentActivity() {
    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { visible = false; super.onStop() }

    companion object {
        /** GENESIS is on screen now; when it is not, a question or a finished job also shows as a notification. */
        @Volatile internal var visible = false
            private set
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the clock and battery are drawn light even when the phone is in light mode.
        val bar = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        askForNotificationsOnce()
        setContent {
            CalmTheme {
                // Every word in the app is Arabic, so it reads right-to-left even on a phone set to English.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.fillMaxSize().background(Calm.Bg).safeDrawingPadding()) { AppRoot() }
                }
            }
        }
    }
}

/** Android 13+: GENESIS may only notify after the person allows it. Asked once; Settings can change it later. */
private fun ComponentActivity.askForNotificationsOnce() {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
    val prefs = getSharedPreferences("genesis", Context.MODE_PRIVATE)
    if (prefs.getBoolean("asked_notifications", false)) return
    prefs.edit().putBoolean("asked_notifications", true).apply()
    registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        .launch(android.Manifest.permission.POST_NOTIFICATIONS)
}

private enum class Screen { SETUP, CHAT, SETTINGS, HISTORY, EXTENSIONS, LIBRARY, REPORT }

internal object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("genesis", Context.MODE_PRIVATE)
    fun setupDone(c: Context) = p(c).getBoolean("setup_done", false)
    fun markSetupDone(c: Context) = p(c).edit().putBoolean("setup_done", true).apply()
    /** Send without the approval card (only for clear offline commands). Off by default. */
    fun autoApprove(c: Context) = p(c).getBoolean("auto_approve", false)
    fun setAutoApprove(c: Context, on: Boolean) = p(c).edit().putBoolean("auto_approve", on).apply()
    /** How auto-replies name the phone's owner ("علوش مشغول الآن…"). */
    fun ownerName(c: Context) = p(c).getString("owner_name", null)?.takeIf { it.isNotBlank() } ?: "صاحب الرقم"
    fun setOwnerName(c: Context, name: String) = p(c).edit().putString("owner_name", name.trim()).apply()
    /** Dialect of AI auto-replies: Sudanese by default (the owner's own), plain Arabic, or the contact's. */
    fun replyDialect(c: Context) = p(c).getString("reply_dialect", null) ?: com.genesis.app.ai.AiModel.DIALECT_SUDANESE
    fun setReplyDialect(c: Context, d: String) = p(c).edit().putString("reply_dialect", d).apply()
    /** Auto-reply marker: "prefix" = (رد آلي) at the start, "robot" = 🤖 at the end, "none" (owner's choice, 2026-12-18). */
    fun replyMarker(c: Context) = p(c).getString("reply_marker", null) ?: com.genesis.app.autoreply.AutoReply.MARK_NONE
    fun setReplyMarker(c: Context, m: String) = p(c).edit().putString("reply_marker", m).apply()
    /** The model chosen for an AI provider (by enum name); null = its default. */
    fun aiModel(c: Context, provider: String): String? = p(c).getString("ai_model_$provider", null)?.takeIf { it.isNotBlank() }
    fun setAiModel(c: Context, provider: String, model: String) = p(c).edit().putString("ai_model_$provider", model.trim()).apply()
    /** The provider the person chose as main; the other saved keys are backups (in [AiProvider] order). */
    fun primaryProvider(c: Context): String? = p(c).getString("primary_provider", null)
    fun setPrimaryProvider(c: Context, provider: String?) = p(c).edit().putString("primary_provider", provider).apply()
    /** Last resort with no key at all: Pollinations' free keyless lane, short requests only. Off by default. */
    /** The owner's city for prayer times and weather ("name|lat|lng"), saved the first time they name one. */
    fun homeCity(c: Context): String? = p(c).getString("home_city", null)
    fun setHomeCity(c: Context, v: String?) = p(c).edit().putString("home_city", v).apply()
    /** Adhan reminders: the city ("name|lat|lng") they are for, or null when off. */
    fun prayerAlerts(c: Context): String? = p(c).getString("prayer_alerts", null)
    fun setPrayerAlerts(c: Context, v: String?) = p(c).edit().putString("prayer_alerts", v).apply()
    /** Base URL of the person's own OpenAI-compatible provider, e.g. https://api.runcomputer.id/v1. */
    fun customBaseUrl(c: Context): String? = p(c).getString("custom_base_url", null)?.takeIf { it.isNotBlank() }
    fun setCustomBaseUrl(c: Context, v: String) = p(c).edit().putString("custom_base_url", v.trim()).apply()
    fun keylessFallback(c: Context): Boolean = p(c).getBoolean("keyless_fallback", false)
    fun setKeylessFallback(c: Context, on: Boolean) = p(c).edit().putBoolean("keyless_fallback", on).apply()
    /** How fast replies are spoken in voice conversation (1.0 = normal). */
    fun voiceRate(c: Context): Float = p(c).getFloat("voice_rate", 1.0f)
    fun setVoiceRate(c: Context, rate: Float) = p(c).edit().putFloat("voice_rate", rate).apply()
    /** "natural" = Groq's Orpheus Arabic voice (needs the Groq key), "phone" = Android's own voice. */
    fun voiceEngine(c: Context): String = p(c).getString("voice_engine", "natural") ?: "natural"
    fun setVoiceEngine(c: Context, v: String) = p(c).edit().putString("voice_engine", v).apply()
    /** Speak answers in the live voice chat. Off by default: the owner talks, GENESIS acts and writes. */
    fun speakReplies(c: Context): Boolean = p(c).getBoolean("speak_replies", false)
    fun setSpeakReplies(c: Context, on: Boolean) = p(c).edit().putBoolean("speak_replies", on).apply()
    fun voiceName(c: Context): String = p(c).getString("voice_name", "abdullah") ?: "abdullah"
    fun setVoiceName(c: Context, v: String) = p(c).edit().putString("voice_name", v).apply()
    /**
     * A different model of the same provider for one kind of work ("phone" = using apps, "reply" =
     * auto-replies and summaries). Null = the main model. Groq counts its limits per model, so a
     * second model also doubles the free budget.
     */
    fun jobModel(c: Context, job: String, provider: String): String? = p(c).getString("job_model_${job}_$provider", null)?.takeIf { it.isNotBlank() }
    fun setJobModel(c: Context, job: String, provider: String, model: String) = p(c).edit().putString("job_model_${job}_$provider", model.trim()).apply()
    /** Plan mode (like OpenCode's plan agent): show the plan and wait for "go" before doing anything. */
    /** The agent may search the web and read pages (read-only). On by default. */
    /** Screen control (operate_phone): "off", "ask" (asks before each use, default) or "on". */
    fun screenControl(c: Context): String = p(c).getString("screen_control", "ask") ?: "ask"
    fun setScreenControl(c: Context, v: String) = p(c).edit().putString("screen_control", v).apply()
    fun webTools(c: Context) = p(c).getBoolean("web_tools", true)
    fun setWebTools(c: Context, on: Boolean) = p(c).edit().putBoolean("web_tools", on).apply()
    /** Send a small picture of the screen to AI models that can see pictures (Gemini, Claude…). */
    fun screenVision(c: Context) = p(c).getBoolean("screen_vision", true)
    fun setScreenVision(c: Context, on: Boolean) = p(c).edit().putBoolean("screen_vision", on).apply()
    fun planMode(c: Context) = p(c).getBoolean("plan_mode", false)
    /** How a task shows while it drives another app: "curtain" (covers the screen, default: owner chose it 2026-12-18) or "panel" (floating card). */
    fun workView(c: Context) = p(c).getString("work_view", null) ?: "curtain"
    fun setWorkView(c: Context, v: String) = p(c).edit().putString("work_view", v).apply()
    fun setPlanMode(c: Context, on: Boolean) = p(c).edit().putBoolean("plan_mode", on).apply()
    /** Standing instructions the agent follows every time (like OpenCode's AGENTS.md). */
    fun instructions(c: Context): String = p(c).getString("instructions", null).orEmpty()
    fun setInstructions(c: Context, text: String) = p(c).edit().putString("instructions", text.take(1500)).apply()
    /** Saved short commands: "/name" -> the request it stands for. */
    fun commands(c: Context): Map<String, String> = runCatching {
        kotlinx.serialization.json.Json.decodeFromString(ALIASES, p(c).getString("commands", null) ?: "{}")
    }.getOrDefault(emptyMap())
    fun saveCommand(c: Context, name: String, template: String) {
        val m = commands(c).toMutableMap().apply { put(name.trim().removePrefix("/"), template.trim()) }
        p(c).edit().putString("commands", kotlinx.serialization.json.Json.encodeToString(ALIASES, m.toMap())).apply()
    }
    fun removeCommand(c: Context, name: String) {
        val m = commands(c) - name
        p(c).edit().putString("commands", kotlinx.serialization.json.Json.encodeToString(ALIASES, m)).apply()
    }
    private val ALIASES = MapSerializer(String.serializer(), String.serializer())
    /** Short names: "أبوي" -> the contact as saved in WhatsApp. */
    /** The last person (and message) handled, for "أرسل لها مرة أخرى". Stays on the phone. */
    fun lastContact(c: Context): String? = p(c).getString("last_contact", null)
    fun lastMessage(c: Context): String? = p(c).getString("last_message", null)
    fun setLast(c: Context, contact: String, message: String?) {
        val e = p(c).edit().putString("last_contact", contact.trim())
        if (message != null) e.putString("last_message", message)
        e.apply()
    }
    /**
     * After "which عثمان?" the person's pick is kept for six hours, so the next "رد على عثمان" or
     * the agent's own follow-up goes to the same person without asking again.
     */
    fun pickedContact(c: Context, short: String): String? {
        val v = p(c).getString("picked_${short.trim()}", null) ?: return null
        val full = v.substringBefore('\u0001')
        val at = v.substringAfter('\u0001', "0").toLongOrNull() ?: 0L
        return full.takeIf { it.isNotBlank() && System.currentTimeMillis() - at < PICK_KEEP_MS }
    }
    fun setPendingPick(c: Context, short: String, names: List<String>) =
        p(c).edit().putString("pending_pick", (listOf(short.trim()) + names).joinToString("\u0001")).apply()
    /** Called with every contact a command names: if it answers the last "which one?", keep it. */
    fun notePick(c: Context, contact: String) {
        val parts = p(c).getString("pending_pick", null)?.split('\u0001') ?: return
        if (parts.size < 2 || contact.trim() !in parts.drop(1)) return
        p(c).edit().putString("picked_${parts[0]}", contact.trim() + '\u0001' + System.currentTimeMillis()).remove("pending_pick").apply()
    }
    private const val PICK_KEEP_MS = 6 * 60 * 60 * 1000L
    fun aliases(c: Context): Map<String, String> = runCatching {
        kotlinx.serialization.json.Json.decodeFromString(ALIASES, p(c).getString("aliases", null) ?: "{}")
    }.getOrDefault(emptyMap())
    fun saveAlias(c: Context, short: String, full: String) {
        val m = aliases(c).toMutableMap().apply { put(short.trim(), full.trim()) }
        p(c).edit().putString("aliases", kotlinx.serialization.json.Json.encodeToString(ALIASES, m.toMap())).apply()
    }
    fun removeAlias(c: Context, short: String) {
        val m = aliases(c) - short
        p(c).edit().putString("aliases", kotlinx.serialization.json.Json.encodeToString(ALIASES, m)).apply()
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val agent = remember { Agent.get(context) }
    var screen by remember { mutableStateOf(if (Prefs.setupDone(context)) Screen.CHAT else Screen.SETUP) }
    // Where the library and a report go back to, and which report is open.
    var libraryFrom by remember { mutableStateOf(Screen.CHAT) }
    var reportFrom by remember { mutableStateOf(Screen.LIBRARY) }
    var report by remember { mutableStateOf("") }
    fun openLibrary(from: Screen) { libraryFrom = from; screen = Screen.LIBRARY }
    fun openReport(id: String, from: Screen) { report = id; reportFrom = from; screen = Screen.REPORT }
    // Look for a new version when the app opens (at most every few hours; nothing installs without the person).
    androidx.compose.runtime.LaunchedEffect(Unit) { com.genesis.app.update.Updater.check(context.applicationContext) }
    // Screens slide in from the reading side and fade, so moving between them feels like one app.
    androidx.compose.animation.AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            val enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(260)) { w -> if (forward) -w / 5 else w / 5 } +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220))
            val exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160))
            enter togetherWith exit
        },
        label = "screen",
    ) { current ->
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Calm.Bg)) {
    when (current) {
        Screen.SETUP -> SetupScreen(onDone = { Prefs.markSetupDone(context); screen = Screen.CHAT })
        Screen.CHAT -> ChatScreen(agent, onOpenSettings = { screen = Screen.SETTINGS }, onOpenSetup = { screen = Screen.SETUP },
            onOpenLibrary = { openLibrary(Screen.CHAT) }, onOpenReport = { openReport(it, Screen.CHAT) })
        Screen.LIBRARY -> {
            BackHandler { screen = libraryFrom }
            LibraryScreen(onBack = { screen = libraryFrom }, onOpenReport = { openReport(it, Screen.LIBRARY) }, onAsk = { agent.draft = it; screen = Screen.CHAT })
        }
        Screen.REPORT -> {
            BackHandler { screen = reportFrom }
            ReportScreen(report, onBack = { screen = reportFrom })
        }
        Screen.SETTINGS -> {
            BackHandler { screen = Screen.CHAT }
            SettingsScreen(onBack = { screen = Screen.CHAT }, onOpenSetup = { screen = Screen.SETUP }, onOpenHistory = { screen = Screen.HISTORY },
                onOpenExtensions = { screen = Screen.EXTENSIONS }, onOpenLibrary = { openLibrary(Screen.SETTINGS) })
        }
        Screen.EXTENSIONS -> {
            BackHandler { screen = Screen.SETTINGS }
            ExtensionsScreen(onBack = { screen = Screen.SETTINGS })
        }
        Screen.HISTORY -> {
            BackHandler { screen = Screen.SETTINGS }
            HistoryScreen(onBack = { screen = Screen.SETTINGS })
        }
    }
    }
    }
    // Over every screen: the web operator, while it works.
    BrowserPanel(agent)
}
