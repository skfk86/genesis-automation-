package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatHistory

/** A round icon button for the chat header. */
@Composable
internal fun HeaderButton(icon: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, Calm.Muted, 21.dp) }
}

/**
 * The person's chats, like any AI chat app: start a new one, open an old one, or delete one
 * (asked first, because it cannot be undone).
 */
@Composable
internal fun ChatsSheet(agent: Agent, onOpenLibrary: () -> Unit, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirm by remember { mutableStateOf<ChatHistory.Info?>(null) }
    val current = remember(agent.chats.toList()) { agent.currentChatId() }
    fun busyNote() = android.widget.Toast.makeText(context, "انتظر حتى تنتهي المهمة الحالية أو أوقفها", android.widget.Toast.LENGTH_SHORT).show()

    // A side panel from the right (Arabic reading side), like a messenger's chat list: new chat on top,
    // chats grouped by day, the open one marked with the accent, delete kept small and out of the way.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onDismiss() }) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)).background(Calm.Surface)
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { }
                    .padding(top = 22.dp, bottom = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("الدردشات", color = Calm.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text(com.genesis.extensions.ArabicCount.of(agent.chats.size, com.genesis.extensions.ArabicCount.CHAT), color = Calm.Muted, fontSize = 12.sp)
                    }
                    HeaderButton(AppIcons.CLOSE, "إغلاق", onDismiss)
                }
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(Calm.Accent)
                        .clickable { if (agent.newChat()) onDismiss() else busyNote() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(AppIcons.PLUS, Calm.OnAccent, 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("دردشة جديدة", color = Calm.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Surface2)
                        .clickable { onDismiss(); onOpenLibrary() }.padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(AppIcons.glyphs.getValue("projects").first, Calm.Accent, 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("مكتبتي", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("تطبيقاتي المصغّرة وتقارير البحث", color = Calm.Muted, fontSize = 12.sp)
                    }
                }
                if (agent.chats.isEmpty()) {
                    Text("لسه ما في دردشات محفوظة.", color = Calm.Muted, fontSize = 13.sp, modifier = Modifier.padding(18.dp))
                }
                val groups = agent.chats.toList().groupBy { dayGroup(it.updatedAt) }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp)) {
                    groups.forEach { (label, chats) ->
                        item(key = "h-$label") {
                            Text(label, color = Calm.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp))
                        }
                        items(chats, key = { it.id }) { chat ->
                            val shown = chat.id == current
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).clip(RoundedCornerShape(16.dp))
                                    .background(if (shown) Calm.Accent.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { if (shown) onDismiss() else if (agent.openChat(chat.id)) onDismiss() else busyNote() }
                                    .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).background(if (shown) Calm.Accent else Calm.Surface2),
                                    contentAlignment = Alignment.Center,
                                ) { Glyph(AppIcons.CHATS, if (shown) Calm.OnAccent else Calm.Muted, 18.dp) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(chat.title, color = Calm.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (shown) FontWeight.SemiBold else FontWeight.Medium)
                                    Text(whenText(chat.updatedAt) + " · " + com.genesis.extensions.ArabicCount.of(chat.count, com.genesis.extensions.ArabicCount.MESSAGE),
                                        color = Calm.Muted, fontSize = 12.sp, maxLines = 1)
                                }
                                HeaderButton(AppIcons.TRASH, "حذف «${chat.title}»") { confirm = chat }
                            }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { chat ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = Calm.Surface,
            title = { Text("أحذف هذه الدردشة؟", color = Calm.Text) },
            text = { Text("«${chat.title}» تُحذف من هاتفك ولا يمكن استرجاعها. سجل المهام وذاكرة الوكيل يبقيان.", color = Calm.Muted, lineHeight = 22.sp) },
            confirmButton = {
                Text("احذف", color = Calm.Danger, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                        if (!agent.deleteChat(chat.id)) busyNote()
                        confirm = null
                    }.padding(horizontal = 14.dp, vertical = 10.dp))
            },
            dismissButton = {
                Text("إلغاء", color = Calm.Muted,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirm = null }.padding(horizontal = 14.dp, vertical = 10.dp))
            },
        )
    }
}

/** The heading a chat is listed under: today, yesterday, this week, or older. */
private fun dayGroup(at: Long): String {
    val days = ((startOfToday() - startOfDay(at)) / 86_400_000L).toInt()
    return when { days <= 0 -> "اليوم"; days == 1 -> "أمس"; days < 7 -> "هذا الأسبوع"; else -> "أقدم" }
}

private fun startOfDay(at: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = at; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

private fun startOfToday(): Long = startOfDay(System.currentTimeMillis())

/** "اليوم ٣:٤٠ م", "أمس", or a date. */
private fun whenText(at: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = at }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) && now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }.let {
        it.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) && it.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    }
    val ar = java.util.Locale.forLanguageTag("ar")
    return when {
        sameDay -> "اليوم " + java.text.SimpleDateFormat("h:mm a", ar).format(java.util.Date(at))
        yesterday -> "أمس"
        else -> java.text.SimpleDateFormat("d MMM", ar).format(java.util.Date(at))
    }
}
