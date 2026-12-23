package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.agent.ActivityEntry
import com.genesis.app.agent.ActivityLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Everything the agent did, newest first: what was asked, when, and whether it worked. */
@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // Read from disk off the main thread, so opening the page never stutters.
    var loaded by remember { mutableStateOf<List<com.genesis.app.agent.ActivityEntry>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ActivityLog.all(context) }
    }
    val entries = loaded.orEmpty()
    var filter by remember { mutableStateOf(0) } // 0 all, 1 done, 2 not done
    var confirmClear by remember { mutableStateOf(false) }
    val shown = when (filter) {
        1 -> entries.filter { it.status == "DONE" }
        2 -> entries.filter { it.status != "DONE" }
        else -> entries
    }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    // A day heading above the first task of each day.
    val rows = shown.mapIndexed { i, e ->
        val day = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
        val prev = shown.getOrNull(i - 1)?.let { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
        (if (day != prev) dayLabel(day, today) else null) to e
    }

    Column(Modifier.fillMaxSize()) {
        val ok = entries.count { it.status == "DONE" }
        // A short title: with the two buttons beside it, «سجل المهام» was cut to «سجل الم…» on a 720-px phone.
        ScreenHeader("السجل", "${entries.size} مهمة · نجح $ok", onBack = onBack,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            if (entries.isNotEmpty()) {
                Text(
                    "مشاركة",
                    color = Calm.Accent, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, Calm.Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable { shareRecent(context, shown, zone) }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (confirmClear) "تأكيد المسح" else "مسح",
                    color = Calm.Danger, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, Calm.Danger.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable {
                            if (confirmClear) { ActivityLog.clear(context); loaded = emptyList(); confirmClear = false } else confirmClear = true
                        }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(4.dp)) {
            listOf("الكل", "نجحت", "لم تكتمل").forEachIndexed { i, label ->
                val on = filter == i
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) Calm.Accent else Color.Transparent)
                        .clickable { filter = i }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) Calm.OnAccent else Calm.Text, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (loaded == null) "أحمّل السجل…" else if (entries.isEmpty()) "لا توجد مهام بعد.\nكل ما أفعله سيظهر هنا." else "لا شيء هنا.",
                    color = Calm.Muted, fontSize = 15.sp, lineHeight = 24.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(rows) { (header, e) ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        header?.let { Text(it, color = Calm.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 6.dp)) }
                        EntryCard(e, zone)
                    }
                }
            }
        }
    }
}

private fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "اليوم"
    today.minusDays(1) -> "أمس"
    else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.forLanguageTag("ar")))
}

@Composable
private fun EntryCard(e: ActivityEntry, zone: ZoneId) {
    var open by remember { mutableStateOf(false) }
    val (label, color) = when (e.status) {
        "DONE" -> "تم ✓" to Calm.Accent
        "STOPPED" -> "أوقفت" to Calm.Muted
        "NEEDS_YOU" -> "يحتاجك" to Calm.Amber
        else -> "لم ينجح" to Calm.Danger
    }
    val time = Instant.ofEpochMilli(e.at).atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a", Locale.forLanguageTag("ar")))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Surface)
            .border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .clickable { open = !open }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text((if (e.scheduled) "⏰ " else "") + (if (e.trace.isNotEmpty() && !open) "التفاصيل ▾  " else "") + time, color = Calm.Muted, fontSize = 12.sp)
        }
        Text(e.request, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis)
        if (open) {
            MarkdownText(e.result, color = Calm.Muted, fontSize = 13)
            if (e.trace.isNotEmpty()) TraceDetails(e, zone)
        } else Text(
            com.genesis.extensions.Markdown.plain(e.result), color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What happened inside the task, line by line, with a button to copy it (to send to whoever fixes the app). */
@Composable
private fun TraceDetails(e: ActivityEntry, zone: ZoneId) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Calm.Surface2).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ماذا حدث بالتفصيل", color = Calm.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (copied) "✓ نُسخ" else "نسخ",
                color = Calm.Accent, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, Calm.Accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .clickable { copyText(context, "GENESIS", traceReport(e, zone)); copied = true }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                e.trace.forEach { line ->
                    Text(
                        line, color = Calm.Muted, fontSize = 11.sp, lineHeight = 15.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    )
                }
            }
        }
    }
}

internal fun traceReport(e: ActivityEntry, zone: ZoneId): String = com.genesis.extensions.TraceLog.report(
    at = Instant.ofEpochMilli(e.at).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
    version = e.version.ifBlank { "?" }, request = e.request, status = e.status, result = e.result,
    durationMs = e.durationMs, trace = e.trace,
)

private fun copyText(context: android.content.Context, label: String, text: String) {
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

/** The newest tasks with their details, as one text, to the share sheet (WhatsApp, Gmail, Telegram…). */
private fun shareRecent(context: android.content.Context, entries: List<ActivityEntry>, zone: ZoneId) {
    val text = entries.take(SHARE_COUNT).joinToString("\n\n────────\n\n") { traceReport(it, zone) }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, "سجل GENESIS")
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    context.startActivity(android.content.Intent.createChooser(send, "مشاركة السجل").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

private const val SHARE_COUNT = 15
