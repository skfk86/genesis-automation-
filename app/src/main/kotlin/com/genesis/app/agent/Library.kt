package com.genesis.app.agent

import android.content.Context
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Something the agent made that an answer can open: a report or a small app. Saved with the chat. */
@Serializable
data class MadeItem(val kind: String, val id: String, val title: String, val icon: String = "") {
    companion object { const val REPORT = "report"; const val APP = "app" }
}

/** A finished research report. */
@Serializable
data class SavedReport(val id: String, val title: String, val at: Long, val markdown: String, val sources: Int = 0)

/** A small app the AI wrote: one HTML file. [previous] is the version before the last change, for "undo". */
@Serializable
data class MiniApp(val id: String, val name: String, val icon: String, val at: Long, val html: String, val idea: String = "", val previous: String? = null) {
    /** Its own web origin, so each app sees only its own saved data. Nothing is ever loaded from it. */
    val origin: String get() = "https://$id.genesis-app.invalid/"
}

/** One JSON file per item in the app's private folder; nothing leaves the phone. */
internal class ItemStore<T>(private val folder: String, private val max: Int, private val ser: KSerializer<T>, private val id: (T) -> String, private val at: (T) -> Long) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun dir(c: Context) = File(c.filesDir, folder).apply { mkdirs() }
    private fun file(c: Context, id: String) = File(dir(c), id.filter { it.isLetterOrDigit() } + ".json")

    @Synchronized
    fun save(c: Context, item: T): Boolean = runCatching {
        val f = file(c, id(item))
        if (!f.exists() && all(c).size >= max) return false
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(ser, item))
        tmp.renameTo(f)
    }.getOrDefault(false)

    @Synchronized
    fun get(c: Context, id: String): T? = file(c, id).takeIf { it.exists() }?.let { read(it) }

    /** Newest first. */
    @Synchronized
    fun all(c: Context): List<T> = dir(c).listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { read(it) }.sortedByDescending { at(it) }

    @Synchronized
    fun delete(c: Context, id: String) { file(c, id).delete() }

    private fun read(f: File): T? = runCatching { json.decodeFromString(ser, f.readText()) }.getOrNull()
}

/** «مكتبتي»: the reports and small apps the agent made. */
object Library {
    const val MAX_REPORTS = 100
    const val MAX_APPS = 60
    private val reports = ItemStore("reports", MAX_REPORTS, SavedReport.serializer(), { it.id }, { it.at })
    private val apps = ItemStore("miniapps", MAX_APPS, MiniApp.serializer(), { it.id }, { it.at })

    /** Changes with every save and delete, so open screens show the new list. */
    var version by mutableStateOf(0)
        private set

    fun newId(prefix: String) = prefix + System.currentTimeMillis().toString(36) + (100..999).random()

    fun reports(c: Context): List<SavedReport> = reports.all(c)
    fun report(c: Context, id: String): SavedReport? = reports.get(c, id)
    fun save(c: Context, r: SavedReport): Boolean {
        // A full shelf drops its oldest report rather than losing the new one.
        reports.all(c).drop(MAX_REPORTS - 1).forEach { reports.delete(c, it.id) }
        return reports.save(c, r).also { version++ }
    }
    fun deleteReport(c: Context, id: String) { reports.delete(c, id); version++ }

    fun apps(c: Context): List<MiniApp> = apps.all(c)
    fun app(c: Context, id: String): MiniApp? = apps.get(c, id)
    fun save(c: Context, a: MiniApp): Boolean = apps.save(c, a).also { version++ }

    /** Removes the app, what was typed into it, and its home-screen button. */
    fun deleteApp(c: Context, a: MiniApp) {
        apps.delete(c, a.id)
        runCatching { WebStorage.getInstance().deleteOrigin(a.origin.trimEnd('/')) }
        com.genesis.app.miniapp.MiniAppShortcut.remove(c, a)
        version++
    }
}
