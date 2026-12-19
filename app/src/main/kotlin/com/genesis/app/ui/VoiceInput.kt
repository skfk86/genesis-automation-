package com.genesis.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Voice typing inside the input box itself: no Google pop-up. Words appear in the box while the
 * person speaks (partial results) and stay there to check before sending. Uses the phone's own
 * speech service through SpeechRecognizer; nothing is sent until the person presses send.
 */
class VoiceInput(private val context: Context) : RecognitionListener {

    var listening by mutableStateOf(false)
        private set
    /** 0..1, how loud the voice is now (for the pulsing ring). */
    var level by mutableStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var recognizer: SpeechRecognizer? = null
    private var before = ""
    private var onText: (String) -> Unit = {}
    /** Called once with the whole text when the person stops talking (the chat sends it at once). */
    private var onFinal: (String) -> Unit = {}
    private var last = ""

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Starts listening; [current] is what is already in the box (the words are added after it). */
    fun start(current: String, onText: (String) -> Unit, onFinal: (String) -> Unit = {}) {
        stop()
        this.onText = onText
        this.onFinal = onFinal
        last = ""
        before = current.trimEnd()
        error = null
        val r = SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        r.setRecognitionListener(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        listening = true
        runCatching { r.startListening(intent) }.onFailure { finish("لم يبدأ التسجيل") }
    }

    /** Stops listening; what was heard so far stays in the box. */
    fun stop() {
        recognizer?.let { runCatching { it.stopListening(); it.destroy() } }
        recognizer = null
        listening = false
        level = 0f
    }

    private fun finish(err: String?) {
        error = err
        stop()
    }

    private fun push(results: Bundle?) {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
        if (heard.isNotEmpty()) { last = if (before.isEmpty()) heard else "$before $heard"; onText(last) }
    }

    override fun onPartialResults(partialResults: Bundle?) = push(partialResults)
    override fun onResults(results: Bundle?) { push(results); finish(null); last.takeIf { it.isNotBlank() }?.let(onFinal) }
    override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
    override fun onError(code: Int) {
        finish(when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع شيئاً، جرّب مرة أخرى"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "اسمح لـ GENESIS باستخدام الميكروفون"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "التعرّف على الصوت يحتاج إنترنت"
            SpeechRecognizer.ERROR_CLIENT -> null // stopped by the person
            else -> "تعذّر التعرّف على الصوت"
        })
    }
    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() { level = 0f }
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
