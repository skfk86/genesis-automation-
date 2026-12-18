package com.genesis.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.BuildConfig
import com.genesis.app.agent.Scheduler
import com.genesis.app.autoreply.AutoReply
import com.genesis.app.contacts.ContactsLookup
import com.genesis.app.engine.Engine
import com.genesis.app.ai.AiModel
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit, onOpenHistory: () -> Unit, onOpenExtensions: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    var provider by remember { mutableStateOf(AiProvider.active(store)) }

    // Permissions can change in Android's own screens: refresh while this page is open.
    var serviceOn by remember { mutableStateOf(GenesisAccessibilityService.instance != null) }
    var notifOn by remember { mutableStateOf(AutoReply.hasAccess(context)) }
    var contactsOn by remember { mutableStateOf(ContactsLookup.hasAccess(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            serviceOn = GenesisAccessibilityService.instance != null
            notifOn = AutoReply.hasAccess(context)
            contactsOn = ContactsLookup.hasAccess(context)
            delay(1_500)
        }
    }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header
        val ready = listOf(serviceOn, notifOn, contactsOn).count { it }
        ScreenHeader(
            "الإعدادات", if (ready == 3) "كل شيء جاهز ✓" else "$ready من 3 أذونات مفعّلة",
            subtitleColor = if (ready == 3) Calm.Accent else Calm.Amber, onBack = onBack,
        )

        // A new version (or an update in progress) goes first, so the chat banner lands right on it.
        val updateOnTop = com.genesis.app.update.Updater.available != null
        if (updateOnTop) Card { UpdatePanel() }

        // Task history: one tap from the top of settings.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Calm.Surface)
                .border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .clickable(onClick = onOpenHistory).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("سجل المهام", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("كل ما فعلتُه، ومتى، وهل نجح", color = Calm.Muted, fontSize = 13.sp)
            }
            Text("←", color = Calm.Accent, fontSize = 18.sp)
        }

        // Skills and connectors (GitHub, any MCP server).
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Calm.Surface)
                .border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .clickable(onClick = onOpenExtensions).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("المهارات والموصلات", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("اربط GitHub وأي خادم MCP، وأضف مهارات جديدة", color = Calm.Muted, fontSize = 13.sp)
            }
            Text("←", color = Calm.Accent, fontSize = 18.sp)
        }

        SectionLabel("الأذونات")
        Card {
            PermissionRow("خدمة تسهيل الاستخدام", "لأعمل داخل واتساب وGmail تحت الستارة", serviceOn, "تفعيل") { onOpenSetup() }
            Divider()
            PermissionRow("الوصول إلى الإشعارات", "للإرسال من الإشعار، «ماذا فاتني؟» والرد التلقائي", notifOn, "تفعيل") {
                open(context, AutoReply.accessSettings())
            }
            Divider()
            PermissionRow("جهات الاتصال", "لأفتح المحادثة مباشرة بالرقم: أسرع وأدق. تبقى على هاتفك", contactsOn, "السماح") {
                askContacts.launch(android.Manifest.permission.READ_CONTACTS)
            }
        }

        SectionLabel("الذكاء الاصطناعي")
        Card {
            StatusChip(provider != null, provider?.let { "${it.label}: المفتاح محفوظ ومشفّر على الهاتف" } ?: "غير مضاف (الأوامر الأساسية تعمل بدونه)")
            AiKeySection(onChanged = { provider = AiProvider.active(store) })
        }

        SectionLabel("الإرسال")
        var auto by remember { mutableStateOf(Prefs.autoApprove(context)) }
        Card {
            Text("الموافقة قبل الإرسال", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Segmented(
                listOf("اسأل كل مرة", "أرسل تلقائياً"), if (auto) 1 else 0,
            ) { i -> auto = i == 1; Prefs.setAutoApprove(context, auto) }
            Text(
                if (auto) "أرسل بدون سؤال. للأمان: أفتح المحادثة فقط عند تطابق اسم واحد، وأتأكد من اسم المحادثة قبل الكتابة. زر الإيقاف وخفض الصوت يبقيان فعّالين."
                else "تظهر لك الرسالة والمستلم قبل كل إرسال، ولا يُرسل شيء إلا بعد «نعم، أرسل». (موصى به)",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
            )
        }

        SectionLabel("وكلاء الرد")
        var agents by remember { mutableStateOf(AutoReply.sessions(context)) }
        LaunchedEffect(Unit) { while (true) { delay(5_000); agents = AutoReply.sessions(context) } }
        var owner by remember { mutableStateOf(Prefs.ownerName(context).takeIf { it != "صاحب الرقم" }.orEmpty()) }
        Card {
            if (agents.isEmpty()) {
                StatusChip(false, "لا يعمل أي وكيل الآن", neutral = true)
                Text(
                    "لكل شخص وكيل خاص يرد عليه بسياق محادثته (حتى ${AutoReply.MAX_AGENTS} أشخاص معاً). اكتب في المحادثة مثلاً:\nرد على سناء لمدة ساعة\nثم وجّهه: رد على سناء بأني بجيها بعد المغرب",
                    color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
                )
            } else {
                StatusChip(true, "${agents.size} ${if (agents.size == 1) "وكيل يعمل" else "وكلاء يعملون"} الآن")
                agents.forEach { s ->
                    Column(
                        Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🤖 ${s.matchedName ?: s.contact}", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Pill("إيقاف", danger = true) { AutoReply.stop(context, s.contact); agents = AutoReply.sessions(context) }
                        }
                        Text("حتى ${Scheduler.describe(s.endMillis)} · ${s.sent} من ${s.maxReplies} ردود", color = Calm.Muted, fontSize = 12.sp)
                        s.style?.let { Text("تعليماته: «$it»", color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp) }
                    }
                }
                if (agents.size > 1) Pill("إيقاف الكل", danger = true) { AutoReply.stop(context); agents = emptyList() }
            }
            Divider()
            Text("اسمك في الردود", color = Calm.Text, fontSize = 14.sp)
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (owner.isEmpty()) Text("مثلاً: علوش", color = Calm.Muted, fontSize = 14.sp)
                BasicTextField(
                    value = owner, onValueChange = { owner = it.take(30); Prefs.setOwnerName(context, owner) }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اسمك في الردود" },
                )
            }
            Text("لهجة الردود", color = Calm.Text, fontSize = 14.sp)
            val dialects = listOf(AiModel.DIALECT_SUDANESE, AiModel.DIALECT_MSA, AiModel.DIALECT_MIRROR)
            var dialect by remember { mutableStateOf(Prefs.replyDialect(context)) }
            Segmented(listOf("سودانية", "فصحى بسيطة", "مثل الطرف الآخر"), dialects.indexOf(dialect).coerceAtLeast(0)) { i ->
                dialect = dialects[i]; Prefs.setReplyDialect(context, dialect)
            }
            Text("علامة الرد الآلي", color = Calm.Text, fontSize = 14.sp)
            val marks = listOf(com.genesis.app.autoreply.AutoReply.MARK_NONE, com.genesis.app.autoreply.AutoReply.MARK_ROBOT, com.genesis.app.autoreply.AutoReply.MARK_PREFIX)
            var mark by remember { mutableStateOf(Prefs.replyMarker(context)) }
            Segmented(listOf("بدون علامة", "🤖 بالنهاية", "(رد آلي)"), marks.indexOf(mark).coerceAtLeast(0)) { i ->
                mark = marks[i]; Prefs.setReplyMarker(context, mark)
            }
        }

        SectionLabel("طريقة عمل الوكيل")
        var planMode by remember { mutableStateOf(Prefs.planMode(context)) }
        var instructions by remember { mutableStateOf(Prefs.instructions(context)) }
        var commands by remember { mutableStateOf(Prefs.commands(context)) }
        var cmdName by remember { mutableStateOf("") }
        var cmdText by remember { mutableStateOf("") }
        Card {
            Text("قبل تنفيذ الطلبات الحرة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Segmented(listOf("نفّذ مباشرة", "اعرض الخطة أولاً"), if (planMode) 1 else 0) { i ->
                planMode = i == 1; Prefs.setPlanMode(context, planMode)
            }
            Text("أثناء العمل داخل واتساب", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            var workView by remember { mutableStateOf(Prefs.workView(context)) }
            Segmented(listOf("نافذة عائمة", "غطاء كامل"), if (workView == "curtain") 1 else 0) { i ->
                workView = if (i == 1) "curtain" else "panel"; Prefs.setWorkView(context, workView)
            }
            Text(
                if (workView == "curtain") "يُغطّى الهاتف أثناء التنفيذ حتى لا تلمس شيئاً بالخطأ."
                else "ترى واتساب يتحرك مع بطاقة صغيرة فيها الخطوات وزر الإيقاف. لمسك للشاشة يوقف المهمة بأمان.",
                color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp,
            )
            Text(
                if (planMode) "يكتب الوكيل خطة مرقّمة ولا ينفّذ شيئاً حتى تضغط «نفّذ الخطة»."
                else "ينفّذ مباشرة، وتبقى الموافقة قبل أي إرسال أو تعديل. لخطة لمرة واحدة اكتب: /خطة ثم طلبك.",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
            )
            Divider()
            var web by remember { mutableStateOf(Prefs.webTools(context)) }
            Text("البحث في الإنترنت", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Segmented(listOf("مفعّل", "متوقف"), if (web) 0 else 1) { i -> web = i == 0; Prefs.setWebTools(context, web) }
            Text("يبحث الوكيل ويقرأ الصفحات ليجيبك بمعلومات حديثة مع الروابط. لا يرسل شيئاً ولا يسجّل الدخول في أي موقع.",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Divider()
            Text("تعليمات دائمة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("يتبعها الوكيل في كل طلب وفي الرد التلقائي. مثلاً: أنا من السودان، أخاطب الناس بلطف، أبوي اسمه في الهاتف «الوالد».",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(14.dp)) {
                if (instructions.isEmpty()) Text("اكتب تعليماتك هنا…", color = Calm.Muted, fontSize = 14.sp)
                BasicTextField(
                    value = instructions, onValueChange = { instructions = it.take(1500); Prefs.setInstructions(context, instructions) },
                    textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp, lineHeight = 21.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = "تعليمات دائمة" },
                )
            }
            Divider()
            Text("أوامر مختصرة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("احفظ طلباً طويلاً باسم قصير ثم اكتب /الاسم في المحادثة. استخدم {النص} لمكان ما تكتبه بعد الاسم.",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            commands.forEach { (name, template) ->
                ListRow("/$name\n$template", "حذف") { Prefs.removeCommand(context, name); commands = Prefs.commands(context) }
            }
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (cmdName.isEmpty()) Text("الاسم، مثلاً: صباح", color = Calm.Muted, fontSize = 14.sp)
                BasicTextField(value = cmdName, onValueChange = { cmdName = it.trim().removePrefix("/").take(24) }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اسم الأمر" })
            }
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (cmdText.isEmpty()) Text("الطلب، مثلاً: ماذا فاتني؟ ثم لخّص أهم 3 أشياء", color = Calm.Muted, fontSize = 14.sp)
                BasicTextField(value = cmdText, onValueChange = { cmdText = it.take(600) },
                    textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "نص الأمر" })
            }
            val nameOk = com.genesis.extensions.Commands.validName(cmdName)
            if (cmdName.isNotEmpty() && !nameOk) Text("الاسم كلمة واحدة بلا مسافات (وليس «خطة»).", color = Calm.Danger, fontSize = 12.sp)
            if (nameOk && cmdText.isNotBlank()) Pill("حفظ الأمر /$cmdName", danger = false) {
                Prefs.saveCommand(context, cmdName, cmdText); commands = Prefs.commands(context); cmdName = ""; cmdText = ""
            }
        }

        SectionLabel("الأسماء المختصرة والمهام")
        var aliases by remember { mutableStateOf(Prefs.aliases(context)) }
        var scheduled by remember { mutableStateOf(Scheduler.all(context)) }
        Card {
            Text("الأسماء المختصرة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (aliases.isEmpty()) Text("لا توجد. اكتب مثلاً: اختصار: أبوي = الوالد الغالي", color = Calm.Muted, fontSize = 13.sp)
            aliases.forEach { (short, full) ->
                ListRow("«$short» ← $full", "حذف") { Prefs.removeAlias(context, short); aliases = Prefs.aliases(context) }
            }
            Divider()
            Text("المهام المجدولة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (scheduled.isEmpty()) Text("لا توجد. اكتب مثلاً: بعد ساعة أرسل لأحمد: وصلت", color = Calm.Muted, fontSize = 13.sp)
            scheduled.forEach { t ->
                ListRow("${Scheduler.describe(t)}\n${t.command}", "إلغاء") { Scheduler.cancel(context, t.id); scheduled = Scheduler.all(context) }
            }
        }

        SectionLabel("حول")
        Card {
            ListRow("تقرير الأداء\n${Engine.history.size} مهمة. النتائج والخطوات فقط، بلا نصوص رسائل", "مشاركة", danger = false) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "GENESIS report")
                    .putExtra(Intent.EXTRA_TEXT, Engine.exportJson(context))
                open(context, Intent.createChooser(send, "مشاركة التقرير"))
            }
            if (!updateOnTop) { Divider(); UpdatePanel() }
            Divider()
            Text("GENESIS · الإصدار ${BuildConfig.VERSION_NAME}", color = Calm.Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    SectionTitle(text)
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(20.dp)).border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Calm.Border.copy(alpha = 0.6f)))
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(9.dp).background(color, CircleShape))
}

@Composable
private fun StatusChip(on: Boolean, text: String, neutral: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(if (on) Calm.Online else if (neutral) Calm.Muted else Calm.Amber)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Calm.Text.copy(alpha = 0.9f), fontSize = 13.sp)
    }
}

@Composable
private fun PermissionRow(title: String, why: String, on: Boolean, action: String, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Dot(if (on) Calm.Online else Calm.Amber)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(why, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Spacer(Modifier.width(8.dp))
        if (on) Text("مفعّل", color = Calm.Accent, fontSize = 13.sp) else Pill(action, onClick = onAction)
    }
}

@Composable
private fun ListRow(text: String, action: String, danger: Boolean = true, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, color = Calm.Text, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Pill(action, danger = danger, onClick = onAction)
    }
}

@Composable
private fun Pill(label: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Calm.Danger else Calm.Accent
    Box(
        Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) Calm.Accent else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) Calm.OnAccent else Calm.Text, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}
