package com.genesis.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.BuildConfig
import com.genesis.app.agent.Scheduler
import com.genesis.app.autoreply.AutoReply
import com.genesis.app.contacts.ContactsLookup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import com.genesis.app.engine.Engine
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    var provider by remember { mutableStateOf(AiProvider.active(store)) }
    val serviceOn = GenesisAccessibilityService.instance != null

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الإعدادات", color = Calm.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Row2("خدمة تسهيل الاستخدام", if (serviceOn) "مفعّلة" else "غير مفعّلة", "الإعداد") { onOpenSetup() }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("الذكاء الاصطناعي", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(provider?.let { "${it.label}: المفتاح محفوظ ومشفّر على الهاتف" } ?: "غير مضاف (الأوامر الأساسية تعمل بدونه)", color = Calm.Muted, fontSize = 13.sp)
            AiKeySection(onChanged = { provider = AiProvider.active(store) })
        }
        var auto by remember { mutableStateOf(Prefs.autoApprove(context)) }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الموافقة قبل الإرسال", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Choice("اسأل كل مرة (موصى به)", !auto) { auto = false; Prefs.setAutoApprove(context, false) }
            Choice("أرسل تلقائياً بدون سؤال", auto) { auto = true; Prefs.setAutoApprove(context, true) }
            Text(
                if (auto) "سأرسل بدون سؤال. للأمان: أفتح المحادثة فقط إذا وجدت اسماً واحداً مطابقاً، وأتأكد من اسم المحادثة قبل الكتابة. اكتب الاسم ثم «:» ثم الرسالة لأدق نتيجة. يبقى زر الإيقاف وخفض الصوت فعّالين."
                else "تظهر لك الرسالة والمستلم قبل كل إرسال، ولا يُرسل شيء إلا بعد «نعم، أرسل».",
                color = Calm.Muted, fontSize = 13.sp,
            )
        }
        var contactsOn by remember { mutableStateOf(ContactsLookup.hasAccess(context)) }
        val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("الإرسال السريع", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                if (contactsOn) "مفعّل: أفتح محادثة واتساب مباشرة برقم جهة الاتصال بدل البحث داخل واتساب، فيصبح الإرسال أسرع وأدق."
                else "اسمح لي بقراءة جهات الاتصال لأفتح المحادثة مباشرة بالرقم بدل البحث (أسرع وأدق). تبقى الأرقام على هاتفك ولا تُرسل لأي مكان.",
                color = Calm.Muted, fontSize = 13.sp,
            )
            if (!contactsOn) Text("السماح", color = Calm.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }.padding(vertical = 6.dp))
        }
        var session by remember { mutableStateOf(AutoReply.current(context)) }
        var owner by remember { mutableStateOf(Prefs.ownerName(context).takeIf { it != "صاحب الرقم" }.orEmpty()) }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الرد التلقائي", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                session?.let { "يعمل الآن: ${it.matchedName ?: it.contact} حتى ${Scheduler.describe(it.endMillis)} (${it.sent} من ${it.maxReplies} ردود)" }
                    ?: "متوقف. اكتب في المحادثة مثلاً: رد على أحمد لمدة ساعة",
                color = Calm.Muted, fontSize = 13.sp,
            )
            session?.let {
                Text("إيقاف الآن", color = Calm.Danger, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { AutoReply.stop(context); session = null }.padding(vertical = 6.dp))
            }
            val access = AutoReply.hasAccess(context)
            Text(if (access) "الوصول إلى الإشعارات: مفعّل" else "الوصول إلى الإشعارات: غير مفعّل (مطلوب للرد التلقائي)", color = Calm.Muted, fontSize = 13.sp)
            if (!access) Text("تفعيل", color = Calm.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable { open(context, AutoReply.accessSettings()) }.padding(vertical = 6.dp))
            Text("اسمك في الردود (مثلاً: «علوش مشغول الآن…»)", color = Calm.Muted, fontSize = 13.sp)
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(12.dp)) {
                if (owner.isEmpty()) Text("اكتب اسمك", color = Calm.Muted, fontSize = 14.sp)
                BasicTextField(
                    value = owner, onValueChange = { owner = it.take(30); Prefs.setOwnerName(context, owner) }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اسمك في الردود" },
                )
            }
        }
        var aliases by remember { mutableStateOf(Prefs.aliases(context)) }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الأسماء المختصرة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (aliases.isEmpty()) Text("لا توجد. اكتب في المحادثة مثلاً: اختصار: أبوي = الوالد الغالي", color = Calm.Muted, fontSize = 13.sp)
            aliases.forEach { (short, full) ->
                Text("«$short» ← $full", color = Calm.Text, fontSize = 13.sp)
                Text("حذف", color = Calm.Danger, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { Prefs.removeAlias(context, short); aliases = Prefs.aliases(context) }.padding(vertical = 4.dp))
            }
        }
        var scheduled by remember { mutableStateOf(Scheduler.all(context)) }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("المهام المجدولة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (scheduled.isEmpty()) Text("لا توجد مهام. اكتب مثلاً: بعد ساعة أرسل لأحمد: وصلت", color = Calm.Muted, fontSize = 13.sp)
            scheduled.forEach { t ->
                Text("${Scheduler.describe(t.atMillis)}\n${t.command}", color = Calm.Text, fontSize = 13.sp)
                Text("إلغاء", color = Calm.Danger, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { Scheduler.cancel(context, t.id); scheduled = Scheduler.all(context) }.padding(vertical = 6.dp))
            }
        }
        Row2("تقرير الأداء", "${Engine.history.size} مهمة. بلا نصوص رسائل، للنتائج والخطوات فقط", "مشاركة") {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "GENESIS report")
                .putExtra(Intent.EXTRA_TEXT, Engine.exportJson(context))
            open(context, Intent.createChooser(send, "مشاركة التقرير"))
        }
        Text("الإصدار ${BuildConfig.VERSION_NAME}", color = Calm.Muted, fontSize = 12.sp)
        Secondary("رجوع", onBack)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        (if (selected) "◉  " else "○  ") + label,
        color = if (selected) Calm.Accent else Calm.Text, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
    )
}

@Composable
private fun Row2(title: String, value: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(value, color = Calm.Muted, fontSize = 13.sp)
        Text(action, color = Calm.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(vertical = 8.dp))
    }
}
