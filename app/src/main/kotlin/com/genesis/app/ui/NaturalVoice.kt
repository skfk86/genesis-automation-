package com.genesis.app.ui

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * A natural Arabic voice: Canopy Labs' open-source Orpheus model (Arabic, Saudi accent), served by
 * Groq with the key the owner already added, so it costs nothing extra on the free plan. Groq
 * takes at most 200 characters per request, so the answer is cut at sentence ends and the next
 * part is fetched while the current one plays.
 */
class NaturalVoice(private val context: Context, private val apiKey: String, private val voice: String) {

    class VoiceException(val userMessage: String) : Exception(userMessage)

    suspend fun speak(text: String) = coroutineScope {
        val parts = chunks(text)
        if (parts.isEmpty()) return@coroutineScope
        var next: Deferred<File> = async(Dispatchers.IO) { fetch(parts[0], 0) }
        for (i in parts.indices) {
            val file = next.await()
            if (i + 1 < parts.size) next = async(Dispatchers.IO) { fetch(parts[i + 1], i + 1) }
            play(file)
            file.delete()
        }
    }

    private fun fetch(text: String, index: Int): File {
        val body = buildJsonObject {
            put("model", MODEL); put("voice", voice); put("input", text); put("response_format", "wav")
        }.toString()
        val c = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $apiKey")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = runCatching { c.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
                throw VoiceException(explain(code, err))
            }
            val f = File(context.cacheDir, "voice-${System.nanoTime()}-$index.wav")
            c.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } }
            return f
        } catch (e: java.io.IOException) {
            throw VoiceException("تعذّر الوصول إلى صوت Groq. تأكد من الإنترنت. (${e.javaClass.simpleName}: ${e.message.orEmpty().take(120)})")
        } finally {
            c.disconnect()
        }
    }

    private suspend fun play(file: File) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val p = MediaPlayer()
            fun end() { runCatching { p.release() }; if (cont.isActive) cont.resume(Unit) }
            runCatching {
                p.setDataSource(file.absolutePath)
                p.setOnCompletionListener { end() }
                p.setOnErrorListener { _, _, _ -> end(); true }
                p.prepare()
                p.start()
            }.onFailure { end() }
            cont.invokeOnCancellation { runCatching { p.stop(); p.release() } }
        }
    }

    companion object {
        const val ENDPOINT = "https://api.groq.com/openai/v1/audio/speech"
        const val MODEL = "canopylabs/orpheus-arabic-saudi"
        const val MAX = 190
        /** (id, Arabic name shown) */
        val VOICES = listOf("abdullah" to "عبدالله", "fahad" to "فهد", "sultan" to "سلطان", "noura" to "نورة", "lulwa" to "لولوة", "aisha" to "عائشة")

        /**
         * Groq's own error, in Arabic, always followed by Groq's exact words (so a wrong guess here can
         * never hide the real reason, as happened with "accept the terms").
         */
        fun explain(code: Int, body: String): String {
            val error = runCatching { (Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject)["error"] as? kotlinx.serialization.json.JsonObject }.getOrNull()
            fun field(k: String) = (error?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val message = field("message").ifEmpty { body }.replace(Regex("\\s+"), " ").trim().take(240)
            val kind = (field("code") + " " + field("type")).lowercase()
            val lower = message.lowercase()
            val arabic = when {
                "terms" in kind || "terms" in lower && ("accept" in lower || "agree" in lower) ->
                    "Groq يطلب الموافقة على شروط نموذج الصوت $MODEL. الموافقة تكون لنفس المؤسسة (Organization) التي أنشأت هذا المفتاح: افتح console.groq.com/playground وأنت داخل نفس الحساب، اختر $MODEL، ووافق، ثم جرّب بعد دقيقة."
                code == 401 || "invalid_api_key" in kind || "malformed" in lower -> "مفتاح Groq غير مقبول للصوت. احذفه والصقه من جديد من الإعدادات ← الذكاء الاصطناعي."
                code == 404 || "model_not_found" in kind || "does not exist" in lower -> "نموذج الصوت $MODEL غير متاح لهذا المفتاح."
                code == 429 -> "وصلتَ لحد الصوت في Groq الآن (الحد اليومي أو الدقيقة). جرّب لاحقاً."
                code == 402 || "billing" in lower || "payment" in lower || "credit" in lower -> "Groq يطلب تفعيل الدفع لهذا النموذج على حسابك."
                code == 400 -> "Groq رفض طلب الصوت."
                else -> "تعذّر الصوت الطبيعي."
            }
            return "$arabic\n(رسالة Groq، رمز $code: ${message.ifEmpty { "بدون تفاصيل" }})"
        }

        /** Cuts text into parts of at most [MAX] characters, at sentence ends, else commas, else spaces. */
        fun chunks(text: String): List<String> {
            val out = mutableListOf<String>()
            var rest = text.trim()
            while (rest.isNotEmpty()) {
                if (rest.length <= MAX) { out += rest; break }
                val window = rest.take(MAX)
                val cut = listOf(".", "!", "؟", "?", "\n").maxOf { window.lastIndexOf(it) }.takeIf { it > MAX / 3 }
                    ?: listOf("،", ",", "؛", ":").maxOf { window.lastIndexOf(it) }.takeIf { it > MAX / 3 }
                    ?: window.lastIndexOf(' ').takeIf { it > 0 }
                    ?: (MAX - 1)
                out += rest.take(cut + 1).trim()
                rest = rest.drop(cut + 1).trim()
            }
            return out.filter { it.isNotBlank() }
        }
    }
}
