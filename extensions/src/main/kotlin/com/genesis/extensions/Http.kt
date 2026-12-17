package com.genesis.extensions

import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** An HTTP answer whose body is read line by line (for event streams) or all at once. */
class HttpResponse(
    val code: Int,
    /** Header names in lower case. */
    val headers: Map<String, String>,
    val body: BufferedReader,
    private val onClose: () -> Unit = {},
) : Closeable {
    val contentType: String get() = headers["content-type"].orEmpty().lowercase()
    fun text(): String = body.use { it.readText() }
    override fun close() { runCatching { body.close() }; onClose() }
}

/** Blocking HTTP; callers run it on an IO thread. Replaced by a fake in tests. */
fun interface HttpTransport {
    fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse
}

/** Plain HttpURLConnection over HTTPS: works on Android and on any JVM, no extra library. */
class UrlConnectionTransport(private val readTimeoutMs: Int = 60_000) : HttpTransport {
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
        val uri = URI(url)
        require(uri.scheme == "https" || uri.host == "localhost" || uri.host == "127.0.0.1") { "https only" }
        val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) doOutput = true
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = (if (code in 200..299) conn.inputStream else conn.errorStream) ?: "".byteInputStream()
            val h = conn.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(",") }
            return HttpResponse(code, h, stream.bufferedReader(Charsets.UTF_8)) { conn.disconnect() }
        } catch (e: IOException) {
            conn.disconnect()
            throw e
        }
    }
}
