package com.genesis.app.agent

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The person's conversations with the agent, like any AI chat app: several chats, a new one at any
 * time, each can be opened again or deleted. Each keeps its last [MAX] bubbles on the phone (same
 * private folder as the task history, never backed up). The chat that was open comes back when the
 * app starts.
 */
object ChatHistory {
    private const val OLD_FILE = "chat.json"
    private const val DIR = "chats"
    private const val INDEX = "index.json"
    /** Bubbles kept on disk per chat, and the most the chat holds in memory. */
    const val MAX = 60
    /** Chats kept in the list; the oldest beyond this are removed. */
    const val MAX_CHATS = 50

    @Serializable
    private data class Saved(val id: Long, val fromUser: Boolean, val text: String, val status: String? = null, val at: Long = 0,
        val made: List<MadeItem> = emptyList())

    /** One chat in the list: its title is the start of the first thing the person asked. */
    @Serializable
    data class Info(val id: String, val title: String, val updatedAt: Long, val count: Int = 0)

    @Serializable
    private data class Index(val current: String? = null, val chats: List<Info> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(Saved.serializer())

    private fun dir(c: Context) = File(c.filesDir, DIR).apply { mkdirs() }
    private fun file(c: Context, id: String) = File(dir(c), "${id.filter { it.isLetterOrDigit() }}.json")

    private fun write(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    @Synchronized
    private fun index(c: Context): Index {
        val f = File(dir(c), INDEX)
        val idx = runCatching { if (f.exists()) json.decodeFromString(Index.serializer(), f.readText()) else null }.getOrNull()
        if (idx != null) return idx
        // First run of this version: the single old chat becomes the first chat in the list.
        val old = File(c.filesDir, OLD_FILE)
        val start = if (old.exists()) {
            val id = newId()
            runCatching {
                val text = old.readText()
                val items = json.decodeFromString(ser, text)
                write(file(c, id), text)
                old.delete()
                Index(id, if (items.isEmpty()) emptyList() else
                    listOf(Info(id, titleOf(items.firstOrNull { it.fromUser }?.text), items.maxOf { it.at }.takeIf { it > 0 } ?: System.currentTimeMillis(), items.size)))
            }.getOrElse { Index() }
        } else Index()
        saveIndex(c, start)
        return start
    }

    @Synchronized
    private fun saveIndex(c: Context, idx: Index) {
        runCatching { write(File(dir(c), INDEX), json.encodeToString(Index.serializer(), idx)) }
    }

    private fun newId() = System.currentTimeMillis().toString(36) + (100..999).random()

    /** A chat's title: the start of the first message, on one line. */
    fun titleOf(firstMessage: String?): String =
        firstMessage?.replace(Regex("\\s+"), " ")?.trim()?.take(48)?.takeIf { it.isNotEmpty() } ?: "دردشة جديدة"

    /** All saved chats, newest first. */
    fun list(context: Context): List<Info> = index(context).chats.sortedByDescending { it.updatedAt }

    /** The chat shown now (made on first use). */
    @Synchronized
    fun currentId(context: Context): String {
        val idx = index(context)
        idx.current?.let { return it }
        val id = newId()
        saveIndex(context, idx.copy(current = id))
        return id
    }

    /** Saves the shown chat. A chat with no message yet is not listed. */
    @Synchronized
    fun save(context: Context, items: List<ChatItem>) {
        // Work still running is not saved half-done; an approval card is saved as its question only.
        val keep = items.filter { it.status != Status.THINKING && it.status != Status.WORKING }.takeLast(MAX)
            .map { Saved(it.id, it.fromUser, it.text.take(4_000), it.status?.name, it.startedAt, it.made.toList()) }
        val id = currentId(context)
        runCatching { write(file(context, id), json.encodeToString(ser, keep)) }
        if (keep.isEmpty()) return
        val idx = index(context)
        val old = idx.chats.firstOrNull { it.id == id }
        val info = Info(id, old?.title ?: titleOf(keep.firstOrNull { it.fromUser }?.text), System.currentTimeMillis(), keep.size)
        val chats = listOf(info) + idx.chats.filter { it.id != id }.sortedByDescending { it.updatedAt }
        chats.drop(MAX_CHATS).forEach { runCatching { file(context, it.id).delete() } }
        saveIndex(context, idx.copy(current = id, chats = chats.take(MAX_CHATS)))
    }

    /** The shown chat's bubbles. */
    fun load(context: Context): List<ChatItem> = read(context, currentId(context))

    private fun read(context: Context, id: String): List<ChatItem> = runCatching {
        val f = file(context, id)
        if (!f.exists()) return emptyList()
        json.decodeFromString(ser, f.readText()).map { s ->
            ChatItem(s.id, s.fromUser, s.text, s.status?.let { runCatching { Status.valueOf(it) }.getOrNull() }).apply { made += s.made }
        }
    }.getOrDefault(emptyList())

    /** Starts an empty chat and makes it the shown one. */
    @Synchronized
    fun startNew(context: Context): String {
        val id = newId()
        saveIndex(context, index(context).copy(current = id))
        return id
    }

    /** Makes [id] the shown chat and returns its bubbles (the shown chat's when [id] is unknown). */
    @Synchronized
    fun open(context: Context, id: String): List<ChatItem> {
        val idx = index(context)
        if (idx.chats.none { it.id == id }) return load(context)
        saveIndex(context, idx.copy(current = id))
        return read(context, id)
    }

    /** Deletes one chat for good. Deleting the shown chat leaves an empty new one. */
    @Synchronized
    fun delete(context: Context, id: String) {
        runCatching { file(context, id).delete() }
        val idx = index(context)
        saveIndex(context, idx.copy(current = if (idx.current == id) newId() else idx.current, chats = idx.chats.filter { it.id != id }))
    }

    /** Deletes every chat. */
    @Synchronized
    fun clear(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
        runCatching { File(context.filesDir, OLD_FILE).delete() }
        saveIndex(context, Index(current = newId()))
    }
}
