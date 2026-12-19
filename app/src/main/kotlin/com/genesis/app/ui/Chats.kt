package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
internal fun ChatsSheet(agent: Agent, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirm by remember { mutableStateOf<ChatHistory.Info?>(null) }
    val current = remember(agent.chats.toList()) { agent.currentChatId() }
    fun busyNote() = android.widget.Toast.makeText(context, "انتظر حتى تنتهي المهمة الحالية أو أوقفها", android.widget.Toast.LENGTH_SHORT).show()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(24.dp)).background(Calm.Surface)
                .border(1.dp, Calm.Border, RoundedCornerShape(24.dp)).padding(vertical = 14.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("الدردشات", color = Calm.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                HeaderButton(AppIcons.CLOSE, "إغلاق", onDismiss)
            }
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Calm.Accent.copy(alpha = 0.12f)).border(1.dp, Calm.Accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .clickable { if (agent.newChat()) onDismiss() else busyNote() }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(AppIcons.NEW_CHAT, Calm.Accent, 20.dp)
                Spacer(Modifier.width(10.dp))
                Text("دردشة جديدة", color = Calm.Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            if (agent.chats.isEmpty()) {
                Text("لا توجد دردشات محفوظة بعد.", color = Calm.Muted, fontSize = 13.sp, modifier = Modifier.padding(18.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(agent.chats.toList(), key = { it.id }) { chat ->
                    val shown = chat.id == current
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (shown) Calm.Surface2 else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { if (shown) onDismiss() else if (agent.openChat(chat.id)) onDismiss() else busyNote() }
                            .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(chat.title, color = Calm.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (shown) FontWeight.Medium else FontWeight.Normal)
                            Text(whenText(chat.updatedAt) + " · " + com.genesis.extensions.ArabicCount.of(chat.count, com.genesis.extensions.ArabicCount.MESSAGE),
                                color = Calm.Muted, fontSize = 12.sp)
                        }
                        HeaderButton(AppIcons.TRASH, "حذف «${chat.title}»") { confirm = chat }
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
