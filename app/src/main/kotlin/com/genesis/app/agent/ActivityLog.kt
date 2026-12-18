package com.genesis.app.agent

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** One thing the agent did: what was asked, when, and how it ended. Kept on the phone only. */
@Serializable
data class ActivityEntry(
    val at: Long,
    /** What the person typed (or "رد تلقائي" / "مهمة مجدولة: …"). */
    val request: String,
    /** DONE, FAILED, STOPPED, NEEDS_YOU (same names as [Status]). */
    val status: String,
    /** The agent's final answer, shortened. */
    val result: String,
    val scheduled: Boolean = false,
    /** The app version that ran it, how long it took, and what happened inside (see [com.genesis.extensions.TraceLog]). */
    val version: String = "",
    val durationMs: Long = 0,
    val trace: List<String> = emptyList(),
)

/** The task history page reads this. Newest last in the file; at most [MAX] entries. */
object ActivityLog {

    private const val FILE = "activity.jsonl"
    private const val MAX = 300
    /** Details are kept for the newest tasks only; older ones keep their request and result. */
    private const val MAX_WITH_TRACE = 60
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    @Synchronized
    fun add(context: Context, entry: ActivityEntry) {
        runCatching {
            val f = file(context)
            f.appendText(json.encodeToString(ActivityEntry.serializer(), entry.copy(result = entry.result.take(600))) + "\n")
            // Trim now and then, so the file never grows without end.
            if (f.length() > 4_000_000) {
                val keep = f.readLines().filter { it.isNotBlank() }.takeLast(MAX)
                val cut = keep.size - MAX_WITH_TRACE
                val slim = keep.mapIndexed { i, line ->
                    if (i >= cut) line
                    else runCatching { json.encodeToString(ActivityEntry.serializer(), json.decodeFromString(ActivityEntry.serializer(), line).copy(trace = emptyList())) }.getOrDefault(line)
                }
                f.writeText(slim.joinToString("\n", postfix = "\n"))
            }
        }
    }

    /** Newest first. */
    @Synchronized
    fun all(context: Context): List<ActivityEntry> = runCatching {
        val f = file(context)
        if (!f.exists()) emptyList()
        else f.readLines().takeLast(MAX).mapNotNull { line ->
            line.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(ActivityEntry.serializer(), it) }.getOrNull() }
        }.reversed()
    }.getOrDefault(emptyList())

    @Synchronized
    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
