package com.genesis.app.agent

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The conversation with the agent survives the app being closed: the last [MAX] bubbles are kept on
 * the phone (same private folder as the task history, never backed up).
 */
object ChatHistory {
    private const val FILE = "chat.json"
    /** Bubbles kept on disk, and the most the chat holds in memory. */
    const val MAX = 60

    @Serializable
    private data class Saved(val id: Long, val fromUser: Boolean, val text: String, val status: String? = null, val at: Long = 0)

    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(Saved.serializer())

    @Synchronized
    fun save(context: Context, items: List<ChatItem>) {
        // Work still running is not saved half-done; an approval card is saved as its question only.
        val keep = items.filter { it.status != Status.THINKING && it.status != Status.WORKING }.takeLast(MAX)
            .map { Saved(it.id, it.fromUser, it.text.take(4_000), it.status?.name, it.startedAt) }
        runCatching {
            val f = File(context.filesDir, FILE)
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(json.encodeToString(ser, keep))
            tmp.renameTo(f)
        }
    }

    fun load(context: Context): List<ChatItem> = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return emptyList()
        json.decodeFromString(ser, f.readText()).map { s ->
            ChatItem(s.id, s.fromUser, s.text, s.status?.let { runCatching { Status.valueOf(it) }.getOrNull() }, startedAt = s.at)
        }
    }.getOrDefault(emptyList())

    fun clear(context: Context) { runCatching { File(context.filesDir, FILE).delete() } }
}
