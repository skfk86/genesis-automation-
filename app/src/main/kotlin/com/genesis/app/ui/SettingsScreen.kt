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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.togetherWith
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
import kotlinx.coroutines.launch
import androidx.compose.foundation.horizontalScroll

/** The parts of Settings. The main page is a short list; each part opens on its own page. */
private enum class SettingsPage(val title: String) {
    PERMISSIONS("الأذونات"), AI("الذكاء الاصطناعي"), SENDING("الإرسال والموافقة"), AUTO_REPLY("وكلاء الرد"),
    AGENT("طريقة عمل الوكيل"), SHORTCUTS("الاختصارات والمهام"), ROUTINES("الروتينات والمحفّزات"), MEMORY("الذاكرة"), ABOUT("حول GENESIS"),
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit, onOpenHistory: () -> Unit, onOpenExtensions: () -> Unit = {}, onOpenLibrary: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    var provider by remember { mutableStateOf(AiProvider.active(store)) }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<SettingsPage?>(null) }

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
    val ready = listOf(serviceOn, notifOn, contactsOn).count { it }

    androidx.activity.compose.BackHandler(enabled = page != null) { page = null }
    androidx.compose.animation.AnimatedContent(
        targetState = page,
        transitionSpec = {
            val inward = targetState != null
            (androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240)) { w -> if (inward) -w / 6 else w / 6 } +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200))) togetherWith
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140))
        },
        label = "settings-page",
    ) { current ->
        Column(
            Modifier.fillMaxSize().background(Calm.Bg).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (current == null) {
                ScreenHeader(
                    "الإعدادات", if (ready == 3) "كل شيء جاهز ✓" else "$ready من 3 أذونات مفعّلة",
                    subtitleColor = if (ready == 3) Calm.Accent else Calm.Amber, onBack = onBack,
                )
                // A new version goes first, so the chat banner lands right on it.
                if (com.genesis.app.update.Updater.available != null) Card { UpdatePanel() }

                NavGroup {
                    NavRow(AppIcons.HISTORY, Calm.Accent, "سجل المهام", "كل ما فعلتُه، ومتى، وهل نجح", onClick = onOpenHistory)
                    NavDivider()
                    NavRow(AppIcons.glyphs.getValue("projects").first, 0xFF7FB2F0.toColorLong(), "مكتبتي", "تطبيقاتك المصغّرة وتقارير البحث", onClick = onOpenLibrary)
                    NavDivider()
                    NavRow(AppIcons.PUZZLE, 0xFFB49CFF.toColorLong(), "المهارات والموصلات", "GitHub وخوادم MCP ومهارات جديدة", onClick = onOpenExtensions)
                }

                GroupLabel("الأساسيات")
                NavGroup {
                    NavRow(AppIcons.SHIELD, if (ready == 3) Calm.Accent else Calm.Amber, "الأذونات",
                        if (ready == 3) "الثلاثة مفعّلة" else "$ready من 3 مفعّلة", warn = ready < 3) { page = SettingsPage.PERMISSIONS }
                    NavDivider()
                    NavRow(AppIcons.SPARKLES, 0xFF7FB2F0.toColorLong(), "الذكاء الاصطناعي",
                        provider?.let { "${it.label} · ${it.model(context)}" } ?: "غير مضاف (الأوامر الأساسية تعمل بدونه)") { page = SettingsPage.AI }
                    NavDivider()
                    NavRow(AppIcons.SEND, Calm.Accent, "الإرسال والموافقة",
                        if (Prefs.autoApprove(context)) "أرسل تلقائياً" else "اسأل قبل كل إرسال") { page = SettingsPage.SENDING }
                }

                GroupLabel("الوكيل")
                NavGroup {
                    val agents = AutoReply.sessions(context)
                    NavRow(AppIcons.glyphs.getValue("communication").first, Calm.Accent, "وكلاء الرد",
                        if (agents.isEmpty()) "متوقف" else "${agents.size} يعمل الآن: " + agents.joinToString("، ") { it.matchedName ?: it.contact }) { page = SettingsPage.AUTO_REPLY }
                    NavDivider()
                    NavRow(AppIcons.TUNE, 0xFFF5C26B.toColorLong(), "طريقة عمل الوكيل",
                        listOf(if (Prefs.planMode(context)) "الخطة أولاً" else "تنفيذ مباشر", if (Prefs.workView(context) == "curtain") "غطاء كامل" else "نافذة عائمة", if (Prefs.webTools(context)) "بحث" else "بلا بحث").joinToString(" · ")) {
                        page = SettingsPage.AGENT
                    }
                    NavDivider()
                    val counts = listOf(Prefs.commands(context).size to "أوامر", Prefs.aliases(context).size to "أسماء", Scheduler.all(context).size to "مجدولة")
                    NavRow(AppIcons.CLOCK, 0xFF6EA8FE.toColorLong(), "الاختصارات والمهام",
                        counts.joinToString(" · ") { (n, l) -> "$n $l" }) { page = SettingsPage.SHORTCUTS }
                    NavDivider()
                    NavRow(AppIcons.SPARKLES, 0xFF8BD8A8.toColorLong(), "الروتينات والمحفّزات",
                        "${com.genesis.app.agent.RoutineStore.all(context).size} روتين · ${com.genesis.app.agent.TriggerStore.all(context).size} محفّز") { page = SettingsPage.ROUTINES }
                    NavDivider()
                    NavRow(AppIcons.INFO, 0xFFB49CFF.toColorLong(), "الذاكرة",
                        "${com.genesis.app.agent.PeopleStore.all(context).size} من ناسك · ${com.genesis.app.agent.MemoryStore.all(context).size} معلومة") { page = SettingsPage.MEMORY }
                }

                GroupLabel("التطبيق")
                NavGroup {
                    NavRow(AppIcons.INFO, Calm.Muted, "حول والتحديثات", "الإصدار \u2066${BuildConfig.VERSION_NAME}\u2069") { page = SettingsPage.ABOUT }
                }
            } else {
                ScreenHeader(current.title, onBack = { page = null })
                when (current) {
                    SettingsPage.PERMISSIONS -> PermissionsPage(serviceOn, notifOn, contactsOn, onOpenSetup) {
                        askContacts.launch(android.Manifest.permission.READ_CONTACTS)
                    }
                    SettingsPage.AI -> {
                        Card {
                            StatusChip(provider != null, provider?.let { "${it.label}: المفتاح محفوظ ومشفّر على الهاتف" } ?: "غير مضاف (الأوامر الأساسية تعمل بدونه)")
                            AiKeySection(onChanged = { provider = AiProvider.active(store) })
                        }
                        provider?.let { JobModelsCard(it) }
                    }
                    SettingsPage.SENDING -> SendingPage()
                    SettingsPage.AUTO_REPLY -> AutoReplyPage()
                    SettingsPage.AGENT -> AgentPage()
                    SettingsPage.SHORTCUTS -> ShortcutsPage()
                    SettingsPage.ROUTINES -> RoutinesPage()
                    SettingsPage.MEMORY -> MemoryPage()
                    SettingsPage.ABOUT -> AboutPage()
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun Long.toColorLong() = Color(this)

@Composable
private fun PermissionsPage(serviceOn: Boolean, notifOn: Boolean, contactsOn: Boolean, onOpenSetup: () -> Unit, askContacts: () -> Unit) {
    val context = LocalContext.current
    PageHint("GENESIS يحتاج هذه الأذونات ليعمل داخل التطبيقات. كلها تبقى على هاتفك، ويمكنك إيقافها من إعدادات أندرويد في أي وقت.")
    Card {
        PermissionRow("خدمة تسهيل الاستخدام", "لأعمل داخل واتساب وGmail تحت الستارة", serviceOn, "تفعيل") { onOpenSetup() }
        Divider()
        PermissionRow("الوصول إلى الإشعارات", "للإرسال من الإشعار، «ماذا فاتني؟» والرد التلقائي", notifOn, "تفعيل") {
            open(context, AutoReply.accessSettings())
        }
        Divider()
        PermissionRow("جهات الاتصال", "لأفتح المحادثة مباشرة بالرقم: أسرع وأدق", contactsOn, "السماح", onAction = askContacts)
    }
}

@Composable
private fun SendingPage() {
    val context = LocalContext.current
    var auto by remember { mutableStateOf(Prefs.autoApprove(context)) }
    Card {
        Text("الموافقة قبل الإرسال", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Segmented(listOf("اسأل كل مرة", "أرسل تلقائياً"), if (auto) 1 else 0) { i -> auto = i == 1; Prefs.setAutoApprove(context, auto) }
        Text(
            if (auto) "أرسل بدون سؤال. للأمان: أفتح المحادثة فقط عند تطابق اسم واحد، وأتأكد من اسم المحادثة قبل الكتابة. زر الإيقاف وخفض الصوت يبقيان فعّالين."
            else "تظهر لك الرسالة والمستلم قبل كل إرسال، ولا يُرسل شيء إلا بعد «نعم، أرسل». (موصى به)",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
}

/** A lighter model of the same provider for using apps, and for replies and summaries. */
@Composable
private fun JobModelsCard(provider: AiProvider) {
    val context = LocalContext.current
    val hints = when (provider) {
        AiProvider.GROQ -> listOf("openai/gpt-oss-20b", "llama-3.3-70b-versatile")
        AiProvider.CLAUDE -> listOf("claude-sonnet-5-5", "claude-haiku-5-5")
        AiProvider.GEMINI -> listOf("gemini-2.5-flash-lite")
        else -> emptyList()
    }
    Card {
        Text("نموذج لكل مهمة", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        PageHint("اتركه فارغاً لاستعمال النموذج الرئيسي (${provider.model(context)}). نموذج أخف لتشغيل التطبيقات أو للردود يجعلها أسرع وأرخص، وفي Groq لكل نموذج حدّ استخدام مستقل، فيتضاعف الاستخدام المجاني.")
        listOf(com.genesis.app.agent.Agent.JOB_PHONE to "تشغيل التطبيقات", com.genesis.app.agent.Agent.JOB_REPLY to "الردود الآلية والملخّصات").forEach { (job, title) ->
            var value by remember(provider) { mutableStateOf(Prefs.jobModel(context, job, provider.name).orEmpty()) }
            Text(title, color = Calm.Muted, fontSize = 13.sp)
            InputBox(value, "مثلاً: ${hints.firstOrNull() ?: provider.model(context)}", title) { value = it.take(80); Prefs.setJobModel(context, job, provider.name, value) }
            // One line that scrolls sideways: long model names used to wrap a letter per line.
            if (hints.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hints.forEach { h -> Pill(h) { value = h; Prefs.setJobModel(context, job, provider.name, h) } }
                if (value.isNotEmpty()) Pill("الرئيسي", danger = true) { value = ""; Prefs.setJobModel(context, job, provider.name, "") }
            }
        }
    }
}

@Composable
private fun MemoryPage() {
    val context = LocalContext.current
    var facts by remember { mutableStateOf(com.genesis.app.agent.MemoryStore.all(context)) }
    var people by remember { mutableStateOf(com.genesis.app.agent.PeopleStore.all(context)) }
    Card {
        Text("ناسك", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("من تتعامل معهم، حتى أفهم «لها» و«له» و«أختي». محفوظون على هاتفك فقط. لتعرّفني بشخص اكتب في المحادثة: سناء أختي",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        people.filter { it.times > 0 || it.relation != null }.sortedWith(compareByDescending<com.genesis.extensions.Person> { it.relation != null }.thenByDescending { it.lastAt }).take(40).forEach { p ->
            Row(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(p.name, color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    val about = listOfNotNull(
                        com.genesis.extensions.Relations.labelled(p.relation)?.arabicOwner,
                        when (p.gender) { com.genesis.extensions.Gender.FEMALE -> "«لها»"; com.genesis.extensions.Gender.MALE -> "«له»"; null -> null },
                        p.lastAt.takeIf { it > 0 }?.let { "آخر تعامل " + android.text.format.DateUtils.getRelativeTimeSpanString(it) },
                    ).joinToString(" · ")
                    if (about.isNotEmpty()) Text(about, color = Calm.Muted, fontSize = 12.sp)
                }
                Pill("انسَ", danger = true) { com.genesis.app.agent.PeopleStore.delete(context, p.name); people = com.genesis.app.agent.PeopleStore.all(context) }
            }
        }
    }
    Card {
        Text("معلومات أتذكرها", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (facts.isEmpty()) {
            PageHint("لا شيء في ذاكرتي بعد. اكتب في المحادثة مثلاً:\nتذكّر أن أحمد هو أخي ورقمه في الواتساب باسم حمادة\nتذكّر أني أفضّل الردود القصيرة\nأستعمل هذه المعلومات متى احتجتها، ولا أرسلها لأحد، ولا تستطيع أن تأمرني بإرسال أو حذف.")
        }
        facts.sortedByDescending { it.createdAt }.forEach { f ->
            Row(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    f.about?.let { Text(it, color = Calm.Accent, fontSize = 12.sp) }
                    Text(f.text, color = Calm.Text, fontSize = 14.sp, lineHeight = 20.sp)
                }
                Pill("انسَ", danger = true) { com.genesis.app.agent.MemoryStore.delete(context, f.id); facts = com.genesis.app.agent.MemoryStore.all(context) }
            }
        }
    }
    var lessons by remember { mutableStateOf(com.genesis.app.agent.LessonStore.all(context)) }
    Card {
        Text("دروس من الأخطاء", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("حين تفشل مهمة أو تصحّحني («لا، قصدي…») أكتب درساً، وأقرؤه قبل الطلبات المشابهة حتى لا أكرر الخطأ.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        lessons.sortedByDescending { it.createdAt }.forEach { f ->
            Row(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(f.text, Modifier.weight(1f), color = Calm.Text, fontSize = 13.sp, lineHeight = 19.sp)
                Pill("احذف", danger = true) { com.genesis.app.agent.LessonStore.delete(context, f.id); lessons = com.genesis.app.agent.LessonStore.all(context) }
            }
        }
    }
    var notes by remember { mutableStateOf(com.genesis.app.agent.AppNoteStore.all(context)) }
    if (notes.isNotEmpty()) Card {
        Text("تعلّمتُ من التطبيقات", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("حين لا يعمل زر وينجح غيره أتذكّر ذلك، فأختار الصحيح من أول مرة.", color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        notes.sortedByDescending { it.createdAt }.take(40).forEach { f ->
            Row(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val app = remember(f.about) { runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(f.about.orEmpty(), 0)).toString() } }.getOrDefault(f.about.orEmpty()) }
                    Text(app, color = Calm.Accent, fontSize = 12.sp)
                    Text(com.genesis.extensions.AppLearner.arabic(f.text), color = Calm.Text, fontSize = 13.sp, lineHeight = 19.sp)
                }
                Pill("احذف", danger = true) { com.genesis.app.agent.AppNoteStore.delete(context, f.id); notes = com.genesis.app.agent.AppNoteStore.all(context) }
            }
        }
    }
}

@Composable
private fun RoutinesPage() {
    val context = LocalContext.current
    var routines by remember { mutableStateOf(com.genesis.app.agent.RoutineStore.all(context)) }
    var triggers by remember { mutableStateOf(com.genesis.app.agent.TriggerStore.all(context)) }
    Card {
        Text("الروتينات", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (routines.isEmpty()) {
            PageHint("الروتين مهمة نجحت مرة فحفظتُها، فأعيدها بعد ذلك بلا ذكاء اصطناعي: أسرع ومجانية. بعد أي مهمة ناجحة على الهاتف اضغط «💾 احفظها كروتين»، ثم اكتب مثلاً: شغّل روتين الوضع الليلي")
        }
        routines.forEach { r ->
            Column(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔁 ${r.name}", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Pill("حذف", danger = true) { com.genesis.app.agent.RoutineStore.delete(context, r.name); routines = com.genesis.app.agent.RoutineStore.all(context) }
                }
                Text("${com.genesis.extensions.ArabicCount.of(r.steps.size, com.genesis.extensions.ArabicCount.STEP)} · نُفّذ ${com.genesis.extensions.ArabicCount.of(r.runs.toLong(), com.genesis.extensions.ArabicCount.TIME)}", color = Calm.Muted, fontSize = 12.sp)
            }
        }
    }
    Card {
        Text("المحفّزات", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (triggers.isEmpty()) {
            PageHint("المحفّز يشغّل أمراً من أوامرك وحده عندما يحدث شيء. اكتب في المحادثة مثلاً:\nلما أوصل الشاحن شغّل الواي فاي\nلما تجيني رسالة واتساب من المدير فعّل الصوت\nلما تضعف البطارية فعّل توفير الطاقة")
        }
        triggers.forEach { t ->
            Column(
                Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("⚡ ${t.describe()}", color = if (t.enabled) Calm.Text else Calm.Muted, fontSize = 14.sp, lineHeight = 20.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (t.enabled) "إيقاف مؤقت" else "تشغيل") {
                        com.genesis.app.agent.TriggerStore.setEnabled(context, t.id, !t.enabled); triggers = com.genesis.app.agent.TriggerStore.all(context)
                    }
                    Pill("حذف", danger = true) { com.genesis.app.agent.TriggerStore.delete(context, t.id); triggers = com.genesis.app.agent.TriggerStore.all(context) }
                }
            }
        }
        PageHint("المحفّزات تحتاج إذن قراءة الإشعارات، وتعمل والشاشة مفتوحة القفل. لا يُنفّذ إلا كلامك المحفوظ، ولا يُقرأ نص الإشعار كأمر أبداً. وكل خطوة حساسة تسألك قبل تنفيذها.")
    }
}

@Composable
private fun AutoReplyPage() {
    val context = LocalContext.current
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
    }
    Card {
        Text("اسمك في الردود", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        InputBox(owner, "مثلاً: علوش", "اسمك في الردود") { owner = it.take(30); Prefs.setOwnerName(context, owner) }
        Divider()
        Text("لهجة الردود", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        val dialects = listOf(AiModel.DIALECT_SUDANESE, AiModel.DIALECT_MSA, AiModel.DIALECT_MIRROR)
        var dialect by remember { mutableStateOf(Prefs.replyDialect(context)) }
        Segmented(listOf("سودانية", "فصحى", "مثل الطرف الآخر"), dialects.indexOf(dialect).coerceAtLeast(0)) { i ->
            dialect = dialects[i]; Prefs.setReplyDialect(context, dialect)
        }
        Divider()
        Text("علامة الرد الآلي", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        val marks = listOf(AutoReply.MARK_NONE, AutoReply.MARK_ROBOT, AutoReply.MARK_PREFIX)
        var mark by remember { mutableStateOf(Prefs.replyMarker(context)) }
        Segmented(listOf("بدون", "🤖 بالنهاية", "(رد آلي)"), marks.indexOf(mark).coerceAtLeast(0)) { i ->
            mark = marks[i]; Prefs.setReplyMarker(context, mark)
        }
    }
}

@Composable
private fun AgentPage() {
    val context = LocalContext.current
    var planMode by remember { mutableStateOf(Prefs.planMode(context)) }
    var web by remember { mutableStateOf(Prefs.webTools(context)) }
    var instructions by remember { mutableStateOf(Prefs.instructions(context)) }
    Card {
        Text("قبل تنفيذ الطلبات الحرة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Segmented(listOf("نفّذ مباشرة", "الخطة أولاً"), if (planMode) 1 else 0) { i -> planMode = i == 1; Prefs.setPlanMode(context, planMode) }
        Text(
            if (planMode) "يكتب الوكيل خطة مرقّمة ولا ينفّذ شيئاً حتى تضغط «نفّذ الخطة»."
            else "ينفّذ مباشرة، وتبقى الموافقة قبل أي إرسال أو تعديل. لخطة لمرة واحدة اكتب: /خطة ثم طلبك.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
    Card {
        Text("التحكم بالشاشة (احتياط)", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        var screen by remember { mutableStateOf(Prefs.screenControl(context)) }
        val modes = listOf("off", "ask", "on")
        Segmented(listOf("متوقف", "اسألني", "مسموح"), modes.indexOf(screen).coerceAtLeast(1)) { i ->
            screen = modes[i]; Prefs.setScreenControl(context, screen)
        }
        Text(
            "يعمل الوكيل أولاً بأوامر أندرويد الرسمية (منبه، تقويم، خرائط، يوتيوب، اتصال، إعدادات) وبالإضافات. " +
                when (screen) {
                    "off" -> "التحكم بالشاشة مطفأ: إن لم توجد طريقة رسمية يخبرك بذلك ولا يلمس شيئاً."
                    "on" -> "إن لم توجد طريقة رسمية يتحكم بالشاشة مباشرة، وتبقى الموافقة قبل أي إرسال أو حذف."
                    else -> "إن لم توجد طريقة رسمية يسألك أولاً قبل أن يتحكم بالشاشة."
                },
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
    Card {
        Text("رؤية الشاشة بالصورة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        var vision by remember { mutableStateOf(Prefs.screenVision(context)) }
        Segmented(listOf("نص فقط", "صورة + نص"), if (vision) 1 else 0) { i -> vision = i == 1; Prefs.setScreenVision(context, vision) }
        Text(
            if (vision) "مع النماذج التي ترى الصور (Gemini وClaude وبعض نماذج OpenRouter) أرسل صورة صغيرة للتطبيق الذي أشغّله مع كل خطوة، فيفهم الأزرار والأيقونات أدق. الصورة تذهب لمزوّد الذكاء الذي اخترته فقط، ولا تشمل غطاء GENESIS. تحتاج أندرويد 14 أو أحدث."
            else "يقرأ الوكيل عناصر الشاشة كنص فقط، ولا تُرسل أي صورة.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
    Card {
        Text("أثناء العمل داخل واتساب", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        var workView by remember { mutableStateOf(Prefs.workView(context)) }
        Segmented(listOf("نافذة عائمة", "غطاء كامل"), if (workView == "curtain") 1 else 0) { i ->
            workView = if (i == 1) "curtain" else "panel"; Prefs.setWorkView(context, workView)
        }
        Text(
            if (workView == "curtain") "يُغطّى الهاتف أثناء التنفيذ حتى لا تلمس شيئاً بالخطأ."
            else "ترى واتساب يتحرك مع بطاقة صغيرة فيها الخطوات وزر الإيقاف. لمسك للشاشة يوقف المهمة بأمان.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
    Card {
        Text("البحث والتصفح في الإنترنت", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Segmented(listOf("مفعّل", "متوقف"), if (web) 0 else 1) { i -> web = i == 0; Prefs.setWebTools(context, web) }
        Text("يبحث ويقرأ الصفحات، ويكتب تقارير بمصادرها، ويستعمل المواقع في متصفحه الخاص وأنت تشاهده. يسألك قبل أي إرسال أو شراء، " +
            "ولا يكتب كلمات مرورك: تكتبها أنت. لا يفتح مواقع البنوك والمحافظ.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        Text("امسح بيانات المتصفح (تسجيل الدخول وملفات المواقع)", color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                val busy = com.genesis.app.web.WebSession.view != null
                if (!busy) com.genesis.app.web.WebSession.clearData(context)
                android.widget.Toast.makeText(context, if (busy) "المتصفح يعمل الآن. أوقف المهمة أولاً." else "مسحتُ بيانات المواقع. تطبيقاتك المصغّرة كما هي.", android.widget.Toast.LENGTH_LONG).show()
            }.padding(vertical = 10.dp))
    }
    Card {
        Text("تعليمات دائمة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("يتبعها الوكيل في كل طلب وفي الرد التلقائي. مثلاً: أنا من السودان، أخاطب الناس بلطف.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(14.dp)) {
            if (instructions.isEmpty()) Text("اكتب تعليماتك هنا…", color = Calm.Muted, fontSize = 14.sp)
            BasicTextField(
                value = instructions, onValueChange = { instructions = it.take(1500); Prefs.setInstructions(context, instructions) },
                textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp, lineHeight = 21.sp, fontFamily = Calm.Font), cursorBrush = SolidColor(Calm.Accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).semantics { contentDescription = "تعليمات دائمة" },
            )
        }
        Text("${instructions.length} / 1500", color = Calm.Muted, fontSize = 11.sp)
    }
    VoiceCard()
}

/** The voice of the live conversation: natural (Groq Orpheus) or the phone's own, which voice, how fast. */
@Composable
private fun VoiceCard() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var engine by remember { mutableStateOf(Prefs.voiceEngine(context)) }
    var name by remember { mutableStateOf(Prefs.voiceName(context)) }
    var rate by remember { mutableStateOf(Prefs.voiceRate(context)) }
    var testing by remember { mutableStateOf<String?>(null) }
    var speak by remember { mutableStateOf(Prefs.speakReplies(context)) }
    Card {
        Text("صوت المحادثة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("في المحادثة الصوتية: تتكلم، وأنا أفهم وأنفّذ طوالي. الرد بالصوت اختياري.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        Segmented(listOf("أنفّذ وأكتب بس", "أرد بالصوت كمان"), if (speak) 1 else 0) { i ->
            speak = i == 1; Prefs.setSpeakReplies(context, speak)
        }
        Segmented(listOf("طبيعي (Groq)", "صوت الهاتف"), if (engine == "natural") 0 else 1) { i ->
            engine = if (i == 0) "natural" else "phone"; Prefs.setVoiceEngine(context, engine)
        }
        if (engine == "natural") {
            Text("صوت بشري طبيعي بلهجة خليجية من نموذج Orpheus مفتوح المصدر، عبر مفتاح Groq نفسه وبلا تكلفة إضافية في الخطة المجانية.",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaturalVoice.VOICES.forEach { (id, label) ->
                    Pill(if (id == name) "✓ $label" else label) { name = id; Prefs.setVoiceName(context, id) }
                }
            }
        } else {
            Text("صوت الهاتف يعمل بلا إنترنت، ويحتاج صوتاً عربياً مثبتاً في إعدادات «تحويل النص إلى كلام».",
                color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            val rates = listOf(0.85f, 1.0f, 1.2f)
            Segmented(listOf("بطيء", "عادي", "سريع"), rates.indexOfFirst { kotlin.math.abs(it - rate) < 0.01f }.coerceAtLeast(1)) { i ->
                rate = rates[i]; Prefs.setVoiceRate(context, rate)
            }
        }
        if (engine == "natural") {
            Pill(if (testing == "أتكلم…") "أتكلم…" else "▶ جرّب الصوت") {
                if (testing == "أتكلم…") return@Pill
                val key = com.genesis.app.security.SecretStore(context).get(com.genesis.app.security.SecretStore.GROQ_KEY)
                if (key == null) { testing = "أضف مفتاح Groq أولاً من الإعدادات ← الذكاء الاصطناعي."; return@Pill }
                testing = "أتكلم…"
                scope.launch {
                    testing = try { NaturalVoice(context, key, name).speak("أهلاً، أنا جينيسيس. قل لي ماذا تريد، وأنا أنفّذه لك."); "✓ الصوت شغّال." }
                        catch (e: NaturalVoice.VoiceException) {
                            // Groq's own words too, small, so a stubborn case can be checked.
                            e.userMessage + e.groqSays.takeIf { it.isNotBlank() }?.let { "\n\nرد Groq: $it" }.orEmpty()
                        }
                }
            }
            testing?.takeIf { it != "أتكلم…" }?.let {
                Text(it, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun ShortcutsPage() {
    val context = LocalContext.current
    var commands by remember { mutableStateOf(Prefs.commands(context)) }
    var cmdName by remember { mutableStateOf("") }
    var cmdText by remember { mutableStateOf("") }
    var aliases by remember { mutableStateOf(Prefs.aliases(context)) }
    var scheduled by remember { mutableStateOf(Scheduler.all(context)) }

    SectionTitle("المهام المجدولة", "تُنفَّذ في وقتها حتى لو كان التطبيق مغلقاً.")
    Card {
        if (scheduled.isEmpty()) EmptyLine("لا توجد. اكتب مثلاً: بعد ساعة أرسل لأحمد: وصلت")
        scheduled.forEachIndexed { i, t ->
            if (i > 0) Divider()
            ListRow("${Scheduler.describe(t)}\n${t.command}", "إلغاء") { Scheduler.cancel(context, t.id); scheduled = Scheduler.all(context) }
        }
    }

    SectionTitle("الأسماء المختصرة", "اسم قصير تكتبه بدل اسم جهة الاتصال الكامل.")
    Card {
        if (aliases.isEmpty()) EmptyLine("لا توجد. اكتب في المحادثة: اختصار: أبوي = الوالد الغالي")
        aliases.entries.forEachIndexed { i, (short, full) ->
            if (i > 0) Divider()
            ListRow("«$short» ← $full", "حذف") { Prefs.removeAlias(context, short); aliases = Prefs.aliases(context) }
        }
    }

    SectionTitle("أوامر مختصرة", "احفظ طلباً طويلاً باسم قصير ثم اكتب /الاسم في المحادثة. {النص} مكان ما تكتبه بعد الاسم.")
    Card {
        commands.entries.forEachIndexed { i, (name, template) ->
            if (i > 0) Divider()
            ListRow("/$name\n$template", "حذف") { Prefs.removeCommand(context, name); commands = Prefs.commands(context) }
        }
        if (commands.isNotEmpty()) Divider()
        InputBox(cmdName, "الاسم، مثلاً: صباح", "اسم الأمر") { cmdName = it.trim().removePrefix("/").take(24) }
        InputBox(cmdText, "الطلب، مثلاً: ماذا فاتني؟ ثم لخّص أهم 3 أشياء", "نص الأمر", singleLine = false) { cmdText = it.take(600) }
        val nameOk = com.genesis.extensions.Commands.validName(cmdName)
        if (cmdName.isNotEmpty() && !nameOk) Text("الاسم كلمة واحدة بلا مسافات (وليس «خطة»).", color = Calm.Danger, fontSize = 12.sp)
        if (nameOk && cmdText.isNotBlank()) Pill("حفظ الأمر /$cmdName", danger = false) {
            Prefs.saveCommand(context, cmdName, cmdText); commands = Prefs.commands(context); cmdName = ""; cmdText = ""
        }
    }
}

@Composable
private fun AboutPage() {
    val context = LocalContext.current
    Card { UpdatePanel() }
    Card {
        ListRow("تقرير الأداء\n${Engine.history.size} مهمة. النتائج والخطوات فقط، بلا نصوص رسائل", "مشاركة", danger = false) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "GENESIS report")
                .putExtra(Intent.EXTRA_TEXT, Engine.exportJson(context))
            open(context, Intent.createChooser(send, "مشاركة التقرير"))
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Orb(44.dp, active = false)
        Text("GENESIS", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
        Text("الإصدار \u2066${BuildConfig.VERSION_NAME}\u2069", color = Calm.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun PageHint(text: String) = Text(text, color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 4.dp))

@Composable
private fun EmptyLine(text: String) = Text(text, color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp)

@Composable
private fun InputBox(value: String, hint: String, label: String, singleLine: Boolean = true, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, color = Calm.Muted, fontSize = 14.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = singleLine,
            textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp, lineHeight = 21.sp, fontFamily = Calm.Font), cursorBrush = SolidColor(Calm.Accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun GroupLabel(text: String) =
    Text(text, color = Calm.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp, top = 8.dp))

@Composable
private fun NavGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Calm.Surface)
            .border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
        content = content,
    )
}

@Composable
private fun NavDivider() = Box(Modifier.padding(start = 66.dp).fillMaxWidth().height(1.dp).background(Calm.Border.copy(alpha = 0.5f)))

/** One row of the settings list: a coloured icon, the name, its current state, and an arrow. */
@Composable
private fun NavRow(icon: String, tint: Color, title: String, summary: String, warn: Boolean = false, onClick: () -> Unit) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Glyph(icon, tint, 20.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(summary, color = if (warn) Calm.Amber else Calm.Muted, fontSize = 12.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        // Points forward in the reading direction (left in Arabic).
        Glyph(AppIcons.CHEVRON, Calm.Muted, 20.dp, Modifier.graphicsLayer { scaleX = if (rtl) 1f else -1f })
    }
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
    ) { Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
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
