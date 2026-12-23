package com.genesis.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatItem
import com.genesis.extensions.Markdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Live voice conversation: GENESIS listens, does what was asked with the same agent as the chat
 * (so every approval and safety rule stays), answers aloud, and listens again, until the person
 * says «خلاص» or taps stop. Questions that need a yes/no are answered by voice too.
 * Speech-to-text and text-to-speech are Android's own services; no extra model is downloaded.
 */
class VoiceChat(private val context: Context, private val agent: Agent) {

    enum class Phase { IDLE, LISTENING, WORKING, SPEAKING }

    var phase by mutableStateOf(Phase.IDLE)
        private set
    /** What was heard so far (shown while listening). */
    var heard by mutableStateOf("")
        private set
    var level by mutableStateOf(0f)
        private set
    /** A problem to show (no Arabic voice, no speech service). */
    var note by mutableStateOf<String?>(null)
        private set
    val active: Boolean get() = phase != Phase.IDLE

    private var job: Job? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var arabicVoice = false

    fun start(scope: CoroutineScope) {
        if (active) return
        note = null
        phase = Phase.WORKING
        job = scope.launch { try { loop() } finally { cleanUp() } }
    }

    fun stop() {
        job?.cancel()
        cleanUp()
    }

    private fun cleanUp() {
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
        tts?.stop()
        phase = Phase.IDLE
        heard = ""
        level = 0f
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }

    private suspend fun loop() {
        initTts()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            note = "لا توجد خدمة تعرّف على الصوت في هذا الهاتف (ثبّت تطبيق Google)."
            return
        }
        say("تفضّل، أسمعك.")
        var misses = 0
        while (true) {
            val text = listen()
            if (text.isNullOrBlank()) {
                if (++misses >= 3) { say("لم أسمع شيئاً، سأتوقف الآن. اضغط زر المحادثة متى أردت."); return }
                continue
            }
            misses = 0
            if (STOP.containsMatchIn(text.trim())) { say("تمام، مع السلامة."); return }
            phase = Phase.WORKING
            val reply = submit(text) ?: continue
            follow(reply)
            say(spoken(reply.text))
        }
    }

    /** Sends [text] like a typed message; null when the agent was busy. */
    private suspend fun submit(text: String): ChatItem? {
        if (agent.busy) { say("ما زلت أعمل على الطلب السابق، لحظة."); snapshotFlow { agent.busy }.first { !it } }
        val before = agent.items.size
        agent.submit(text)
        return agent.items.drop(before).lastOrNull { !it.fromUser }
    }

    /** Waits for the reply to finish; a yes/no question on the way is asked and answered by voice. */
    private suspend fun follow(reply: ChatItem) {
        // Without voice replies a question is answered on screen (its buttons), like a typed request.
        if (!Prefs.speakReplies(context)) { phase = Phase.WORKING; snapshotFlow { agent.busy }.first { !it }; return }
        var handled: ((Boolean) -> Unit)? = null
        while (true) {
            val (decide, busy) = snapshotFlow { reply.approval to agent.busy }
                .first { (a, b) -> (a != null && a !== handled) || !b }
            if (decide != null && decide !== handled) {
                handled = decide
                say(spoken(reply.text) + "، قل نعم أو لا.")
                val answer = listen().orEmpty()
                // Only a clear yes counts: anything else (silence, unclear words) is no.
                if (reply.approval === decide) decide(YES.containsMatchIn(answer) && !NO.containsMatchIn(answer))
                phase = Phase.WORKING
                continue
            }
            if (!busy) return
        }
    }

    private suspend fun listen(): String? = suspendCancellableCoroutine { cont ->
        phase = Phase.LISTENING
        heard = ""
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        fun done(text: String?) {
            level = 0f
            runCatching { r.destroy() }
            if (recognizer === r) recognizer = null
            if (cont.isActive) cont.resume(text)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { first(b)?.let { heard = it } }
            override fun onResults(b: Bundle?) { done(first(b) ?: heard.ifBlank { null }) }
            override fun onError(code: Int) {
                if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) note = "اسمح لـ GENESIS باستخدام الميكروفون."
                if (code == SpeechRecognizer.ERROR_NETWORK || code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) note = "التعرّف على الصوت يحتاج إنترنت."
                done(heard.ifBlank { null })
            }
            override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onReadyForSpeech(p: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() { level = 0f }
            override fun onEvent(t: Int, p: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        runCatching { r.startListening(intent) }.onFailure { done(null) }
        cont.invokeOnCancellation { runCatching { r.cancel(); r.destroy() } }
    }

    private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private suspend fun initTts() {
        if (ttsReady) return
        withTimeoutOrNull(4_000) {
            suspendCancellableCoroutine { cont ->
                tts = TextToSpeech(context) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
        val t = tts ?: return
        if (!ttsReady) { note = "خدمة نطق النص غير متاحة؛ سأكتب الردود فقط."; return }
        val lang = t.setLanguage(Locale.forLanguageTag("ar"))
        arabicVoice = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
        if (!arabicVoice && natural() == null) note = "لا يوجد صوت عربي في الهاتف. ثبّته من الإعدادات ← اللغة والإدخال ← تحويل النص إلى كلام، وحتى ذلك أكتب الردود فقط."
        t.setSpeechRate(Prefs.voiceRate(context))
    }

    /**
     * The natural voice (Groq Orpheus) when chosen and a Groq key is saved. After a failure the
     * phone's voice speaks for a minute, then the natural voice is tried again: a rate limit or a
     * dropped connection passes, and terms accepted meanwhile take effect without a restart.
     */
    private var naturalFailedAt = 0L
    private var lastVoiceError = ""
    private fun natural(): NaturalVoice? {
        if (System.currentTimeMillis() - naturalFailedAt < RETRY_NATURAL_MS || Prefs.voiceEngine(context) != "natural") return null
        val key = com.genesis.app.security.SecretStore(context).get(com.genesis.app.security.SecretStore.GROQ_KEY) ?: return null
        return NaturalVoice(context, key, Prefs.voiceName(context))
    }

    /** Speaks and waits until done (silently skipped when there is no voice at all, or voice replies are off). */
    private suspend fun say(text: String) {
        if (text.isBlank() || !Prefs.speakReplies(context)) return
        natural()?.let { v ->
            phase = Phase.SPEAKING
            try { v.speak(text); naturalFailedAt = 0; return } catch (e: NaturalVoice.VoiceException) {
                naturalFailedAt = System.currentTimeMillis()
                // Say it once per kind of error, not on every reply.
                if (e.userMessage != lastVoiceError) note = e.userMessage + " أستعمل صوت الهاتف الآن."
                lastVoiceError = e.userMessage
                if (!arabicVoice) return
            }
        }
        val t = tts
        if (text.isBlank() || t == null || !ttsReady || !arabicVoice) return
        phase = Phase.SPEAKING
        withTimeoutOrNull(60_000) {
            suspendCancellableCoroutine { cont ->
                val id = "g${System.nanoTime()}"
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { if (cont.isActive) cont.resume(Unit) }
                    override fun onError(utteranceId: String?, errorCode: Int) { if (cont.isActive) cont.resume(Unit) }
                })
                t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
                cont.invokeOnCancellation { t.stop() }
            }
        }
    }

    companion object {
        private const val RETRY_NATURAL_MS = 60_000L
        private val STOP = Regex("^(?:خلاص|توقف|وقف|أوقف|اوقف|انتهى|انهي المحادثة|أنهِ المحادثة|باي|مع السلامة|سلام|stop|bye)[.!،\\s]*$", RegexOption.IGNORE_CASE)
        private val YES = Regex("(?:^|\\s)(?:نعم|أيوه|ايوه|أيوا|ايوا|اي|أي|آه|اه|تمام|موافق|اوكي|أوكي|طيب|نفّذ|نفذ|أرسل|ارسل|yes|ok)(?:\\s|$)", RegexOption.IGNORE_CASE)
        private val NO = Regex("(?:^|\\s)(?:لا|لأ|كلا|بلاش|no)(?:\\s|$|[.!،])|(?:^|\\s)(?:ما\\s|ماف|مافي|ألغ|الغ)", RegexOption.IGNORE_CASE)

        /** The answer as plain speech: no Markdown, no links, not too long. */
        fun spoken(text: String): String {
            val plain = Markdown.plain(text)
                .replace(Regex("https?://\\S+"), "")
                .replace(Regex("[*_#`>•✓⚠️🔧📋💾⏰⚡]"), " ")
                .replace(Regex("\\s+"), " ").trim()
            return if (plain.length <= 600) plain else plain.take(580).substringBeforeLast(' ') + "… والباقي مكتوب في الشاشة."
        }
    }
}
