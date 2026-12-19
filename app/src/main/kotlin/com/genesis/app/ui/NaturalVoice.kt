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

    /** [groqSays] is Groq's own reason, kept so Settings can show it when the plain one isn't enough. */
    class VoiceException(val userMessage: String, val groqSays: String = "") : Exception(userMessage)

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

    /** Reads [text] into one WAV recording (all parts joined), for a voice message. */
    suspend fun record(text: String): ByteArray = withContext(Dispatchers.IO) {
        val parts = chunks(text)
        if (parts.isEmpty()) throw VoiceException("لا يوجد نص لأسجّله.")
        val wavs = parts.mapIndexed { i, p -> fetch(p, i).let { f -> f.readBytes().also { f.delete() } } }
        runCatching { com.genesis.extensions.WavJoin.join(wavs) }.getOrElse { throw VoiceException("تعذّر تجهيز التسجيل الصوتي.") }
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
                val msg = runCatching {
                    (Json.parseToJsonElement(err) as kotlinx.serialization.json.JsonObject)["error"]!!
                        .let { it as kotlinx.serialization.json.JsonObject }["message"]!!.let { (it as kotlinx.serialization.json.JsonPrimitive).content }
                }.getOrDefault(err).take(300)
                throw VoiceException(why(code, msg), msg)
            }
            val f = File(context.cacheDir, "voice-${System.nanoTime()}-$index.wav")
            c.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } }
            return f
        } catch (e: java.io.IOException) {
            throw VoiceException("تعذّر الوصول إلى صوت Groq. تأكد من الإنترنت.")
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
        const val TERMS_PAGE = "https://console.groq.com/playground?model=canopylabs%2Forpheus-arabic-saudi"

        /** Groq's error in plain Arabic, with what to do. */
        fun why(code: Int, msg: String): String = when {
            "terms" in msg.lowercase() ->
                "صوت Groq العربي يحتاج موافقة على شروط نموذج canopylabs/orpheus-arabic-saudi. " +
                    "الموافقة لازم تكون في نفس الحساب (المنظمة) اللي عملت منه مفتاح Groq المحفوظ في GENESIS، ومن مدير المنظمة. " +
                    "لو عندك أكثر من منظمة في Groq، بدّل المنظمة من أعلى يسار console.groq.com للمنظمة اللي فيها مفتاحك، " +
                    "ثم افتح $TERMS_PAGE ووافق. أو اعمل مفتاحاً جديداً من المنظمة اللي وافقت فيها والصقه في GENESIS."
            code == 401 -> "مفتاح Groq المحفوظ لا يصلح للصوت. احذفه من الإعدادات ← الذكاء الاصطناعي والصقه من جديد."
            code == 429 -> "وصلتَ لحد الصوت المجاني في Groq الآن. سأحاول مرة أخرى بعد دقيقة."
            code == 404 -> "نموذج الصوت العربي غير متاح لحسابك في Groq الآن."
            code == 403 -> "رفض Groq طلب الصوت (403). غالباً الحساب مقيّد أو الخدمة غير متاحة من شبكتك."
            else -> "تعذّر الصوت الطبيعي (رمز $code)."
        }
        const val MODEL = "canopylabs/orpheus-arabic-saudi"
        const val MAX = 190
        /** (id, Arabic name shown) */
        val VOICES = listOf("abdullah" to "عبدالله", "fahad" to "فهد", "sultan" to "سلطان", "noura" to "نورة", "lulwa" to "لولوة", "aisha" to "عائشة")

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
