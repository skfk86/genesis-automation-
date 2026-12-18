package com.genesis.app.agent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.service.notification.StatusBarNotification
import com.genesis.extensions.Routine
import com.genesis.extensions.Trigger
import com.genesis.extensions.TriggerEvent
import com.genesis.extensions.Triggers
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Saved routines (tasks the phone operator learned), in the app's private files. */
object RoutineStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Routine.serializer())
    const val MAX = 30

    private fun file(c: Context) = File(c.filesDir, "routines.json")

    @Synchronized fun all(c: Context): List<Routine> =
        runCatching { json.decodeFromString(serializer, file(c).readText()) }.getOrDefault(emptyList())

    @Synchronized fun save(c: Context, routine: Routine): Boolean {
        val list = all(c).filterNot { it.name == routine.name }
        if (list.size >= MAX) return false
        write(c, list + routine)
        return true
    }

    @Synchronized fun delete(c: Context, name: String) = write(c, all(c).filterNot { it.name == name })

    @Synchronized fun countRun(c: Context, name: String) =
        write(c, all(c).map { if (it.name == name) it.copy(runs = it.runs + 1) else it })

    private fun write(c: Context, list: List<Routine>) {
        val f = file(c)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        tmp.renameTo(f)
    }
}

/** "When X happens, do Y", kept in the app's private files. */
object TriggerStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Trigger.serializer())

    private fun file(c: Context) = File(c.filesDir, "triggers.json")

    @Synchronized fun all(c: Context): List<Trigger> =
        runCatching { json.decodeFromString(serializer, file(c).readText()) }.getOrDefault(emptyList())

    @Synchronized fun add(c: Context, t: Trigger): Trigger? {
        val list = all(c)
        if (list.size >= Triggers.MAX) return null
        val saved = t.copy(id = (list.maxOfOrNull { it.id } ?: 0L) + 1)
        write(c, list + saved)
        return saved
    }

    @Synchronized fun delete(c: Context, id: Long) = write(c, all(c).filterNot { it.id == id })

    @Synchronized fun setEnabled(c: Context, id: Long, on: Boolean) =
        write(c, all(c).map { if (it.id == id) it.copy(enabled = on) else it })

    @Synchronized fun fired(c: Context, ids: Set<Long>, now: Long) =
        write(c, all(c).map { if (it.id in ids) it.copy(lastFired = now) else it })

    private fun write(c: Context, list: List<Trigger>) {
        val f = file(c)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        tmp.renameTo(f)
    }
}

/**
 * Listens for the events triggers wait for. It lives inside the notification listener (the part
 * of GENESIS Android keeps running), so it costs nothing while no trigger is saved.
 */
object TriggerHub {
    private var receiver: BroadcastReceiver? = null
    private var network: ConnectivityManager.NetworkCallback? = null
    /** The first callback after registering reports the current Wi-Fi, which is not a new connection. */
    @Volatile private var wifiSeenAt = 0L

    fun onNotification(c: Context, sbn: StatusBarNotification) {
        if (sbn.packageName == c.packageName || sbn.isOngoing) return
        val title = sbn.notification.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        fire(c, TriggerEvent.NOTIFICATION, sbn.packageName, title)
    }

    fun start(c: Context) {
        val app = c.applicationContext
        if (receiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    when (intent.action) {
                        Intent.ACTION_POWER_CONNECTED -> fire(app, TriggerEvent.CHARGING)
                        Intent.ACTION_POWER_DISCONNECTED -> fire(app, TriggerEvent.UNPLUGGED)
                        Intent.ACTION_BATTERY_LOW -> fire(app, TriggerEvent.BATTERY_LOW)
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED); addAction(Intent.ACTION_BATTERY_LOW)
            }
            runCatching {
                androidx.core.content.ContextCompat.registerReceiver(app, r, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
                receiver = r
            }
        }
        if (network == null) {
            val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) {
                    val first = wifiSeenAt == 0L
                    wifiSeenAt = System.currentTimeMillis()
                    if (!first) fire(app, TriggerEvent.WIFI_CONNECTED)
                }
            }
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            runCatching { cm.registerNetworkCallback(req, cb); network = cb }
            // If Wi-Fi is off when we start, no callback comes: the next connection is a real one.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (wifiSeenAt == 0L) wifiSeenAt = 1L }, 3_000)
        }
    }

    fun stop(c: Context) {
        val app = c.applicationContext
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver = null
        network?.let { cb -> runCatching { app.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        network = null
        wifiSeenAt = 0L
    }

    private fun fire(c: Context, event: TriggerEvent, pkg: String? = null, title: String? = null) {
        val now = System.currentTimeMillis()
        val hits = Triggers.firing(TriggerStore.all(c), event, now, pkg, title)
        if (hits.isEmpty()) return
        TriggerStore.fired(c, hits.map { it.id }.toSet(), now)
        // Only the owner's saved words run, never the notification's text.
        hits.forEach { Agent.get(c).runTriggered(it) }
    }
}

/** Facts kept in one private JSON file: what the owner asked to remember, or lessons from mistakes. */
open class FactFile(private val name: String, private val dropOldestWhenFull: Boolean = false) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(com.genesis.extensions.MemoryFact.serializer())

    private fun file(c: Context) = File(c.filesDir, name)

    @Synchronized fun all(c: Context): List<com.genesis.extensions.MemoryFact> =
        runCatching { json.decodeFromString(serializer, file(c).readText()) }.getOrDefault(emptyList())

    /** Null when full. A fact already saved (same words) is not saved twice. */
    @Synchronized fun add(c: Context, text: String, about: String? = null): com.genesis.extensions.MemoryFact? {
        var list = all(c)
        val clean = text.trim().take(400)
        list.firstOrNull { it.text == clean }?.let { return it }
        if (list.size >= com.genesis.extensions.MemoryRank.MAX_FACTS) {
            if (!dropOldestWhenFull) return null
            list = list.sortedBy { it.createdAt }.drop(1)
        }
        val fact = com.genesis.extensions.MemoryFact((list.maxOfOrNull { it.id } ?: 0L) + 1, clean, about?.trim()?.take(40)?.takeIf { it.isNotEmpty() }, System.currentTimeMillis())
        write(c, list + fact)
        return fact
    }

    @Synchronized fun delete(c: Context, id: Long) = write(c, all(c).filterNot { it.id == id })

    private fun write(c: Context, list: List<com.genesis.extensions.MemoryFact>) {
        val f = file(c)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        tmp.renameTo(f)
    }
}

/** What the owner asked GENESIS to remember (never sent to other people). */
object MemoryStore : FactFile("memory.json")

/** Lessons from failed tasks and the owner's corrections; the oldest go when it is full. */
object LessonStore : FactFile("lessons.json", dropOldestWhenFull = true)
