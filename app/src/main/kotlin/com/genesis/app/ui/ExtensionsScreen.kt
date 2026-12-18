package com.genesis.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.ext.ConnectorHub
import com.genesis.app.ext.ExtensionStore
import com.genesis.app.security.SecretStore
import com.genesis.extensions.AuthKind
import com.genesis.extensions.BundleEntry
import com.genesis.extensions.Catalog
import com.genesis.extensions.ConnectorConfig
import com.genesis.extensions.ConnectorEntry
import com.genesis.extensions.McpException
import com.genesis.extensions.McpTool
import com.genesis.extensions.Permission
import com.genesis.extensions.permissionFor
import com.genesis.extensions.Skill
import com.genesis.extensions.SkillEntry
import com.genesis.extensions.SkillException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Connecting runs outside the screen's lifetime: one-tap sign-in sends the person to the browser
 * and back, and the result must still land. [status] is the line shown under each connector.
 */
private object Connecting {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** connector id -> (ok, message). */
    val status = mutableStateMapOf<String, Pair<Boolean, String>>()
    var revision by mutableIntStateOf(0)

    fun connect(context: Context, entry: ConnectorEntry, auth: AuthKind, key: String? = null) {
        val c = context.applicationContext
        val config = ConnectorConfig(id = entry.id, label = entry.label, url = entry.url, preset = entry.id, auth = auth)
        status[entry.id] = true to if (auth == AuthKind.OAUTH) "أكمل الدخول في المتصفح، ثم ارجع إلى GENESIS…" else "أتصل…"
        scope.launch {
            try {
                if (auth == AuthKind.OAUTH && entry.id == "github") {
                    ExtensionStore.signInGitHub(c, config) { code, url ->
                        // The code is copied, so on GitHub's page it is just paste and Authorize.
                        val clip = c.getSystemService(android.content.ClipboardManager::class.java)
                        runCatching { clip?.setPrimaryClip(android.content.ClipData.newPlainText("GitHub", code)) }
                        status[entry.id] = true to "رمزك: $code (نسخته لك)\nالصقه في صفحة GitHub التي فُتحت ثم اضغط Continue وAuthorize، وارجع هنا."
                        open(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                    bringBack(c)
                } else if (auth == AuthKind.OAUTH) {
                    ExtensionStore.signIn(c, config) { url -> open(c, Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    bringBack(c)
                } else {
                    ExtensionStore.put(c, config, key)
                }
                val tools = ConnectorHub.tools(c, config, fresh = true)
                status[entry.id] = true to "✓ متصل · ${arabic(tools.size.toLong())} أداة"
            } catch (e: Exception) {
                ExtensionStore.remove(c, config.id)
                status[entry.id] = false to ((e as? McpException)?.userMessage ?: "تعذّر الاتصال (${e.javaClass.simpleName}).")
            }
            revision++
        }
    }

    private fun bringBack(c: Context) {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { c.startActivity(i) }
    }
}

private enum class Filter(val label: String) { ALL("الكل"), BUNDLES("الحزم"), CONNECTORS("الموصلات"), SKILLS("المهارات") }

/** "المهارات والموصلات": the library (one-tap install) and what is installed, in the Calm design. */
@Composable
fun ExtensionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val rev = revision + Connecting.revision
    val connectors = remember(rev) { ExtensionStore.connectors(context) }
    val skills = remember(rev) { ExtensionStore.skills(context) }
    val hasAi = remember { AiProvider.active(SecretStore(context)) != null }
    var tab by remember { mutableIntStateOf(if (connectors.isEmpty() && skills.isEmpty()) 0 else 1) }
    fun reload() { revision++ }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenHeader("المهارات والموصلات", "قدرات جديدة لوكيلك بضغطة واحدة", onBack = onBack)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(arabic(connectors.count { it.enabled }.toLong()), "موصلات", Modifier.weight(1f))
            Stat(arabic(skills.count { ExtensionStore.skillEnabled(context, it.name) }.toLong()), "مهارات", Modifier.weight(1f))
            Stat(arabic((Catalog.connectors.size + Catalog.skills.size).toLong()), "في المكتبة", Modifier.weight(1f))
        }

        if (!hasAi) Box(Modifier.fillMaxWidth().background(Calm.Amber.copy(alpha = 0.12f), RoundedCornerShape(16.dp)).padding(14.dp)) {
            Text("أضف مفتاح Groq المجاني (أو Claude) من الإعدادات: هو الذي يفكّر ويختار الأدوات ويستخدمها.", color = Calm.Amber, fontSize = 13.sp, lineHeight = 20.sp)
        }

        Segmented(listOf("المكتبة", "المثبّت (${arabic((connectors.size + skills.size).toLong())})"), tab) { tab = it }

        if (tab == 0) Library(connectors, skills) { reload() } else Installed(connectors, skills, onBrowse = { tab = 0 }) { reload() }
        Spacer(Modifier.height(12.dp))
    }
}

// ---------------- Library ----------------

@Composable
private fun Library(installed: List<ConnectorConfig>, skills: List<Skill>, onChanged: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var bundleNote by remember { mutableStateOf<Pair<String, String>?>(null) }
    val q = query.trim().lowercase()
    fun hit(vararg s: String) = q.isEmpty() || s.any { it.lowercase().contains(q) }
    val skillNames = skills.map { it.name }.toSet()
    val connectorIds = installed.map { it.id }.toSet()

    Field(query, "ابحث: GitHub، ترجمة، مهام…", icon = AppIcons.SEARCH) { query = it }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Filter.entries.forEach { f -> Chip(f.label, f == filter) { filter = f } }
    }

    if (filter == Filter.ALL || filter == Filter.BUNDLES) {
        val list = Catalog.bundles.filter { hit(it.label, it.about) }
        if (list.isNotEmpty()) SectionLabel("حزم جاهزة")
        list.forEach { b ->
            BundleCard(b, connectorIds, skillNames, bundleNote?.takeIf { it.first == b.id }?.second,
                onOpenConnector = { id -> filter = Filter.CONNECTORS; query = ""; expanded = id }) {
                b.skills.forEach { ExtensionStore.installLibrarySkill(context, it) }
                val waiting = mutableListOf<String>()
                b.connectors.mapNotNull { Catalog.connector(it) }.filter { it.id !in connectorIds }.forEach { e ->
                    if (e.auth.first() == AuthKind.NONE) Connecting.connect(context, e, AuthKind.NONE) else waiting += e.label
                }
                bundleNote = b.id to (if (waiting.isEmpty()) "✓ ثُبّتت الحزمة كاملة." else "✓ أُضيفت المهارات. اضغط على ${waiting.joinToString(" و")} لإكمال الربط.")
                onChanged()
            }
        }
    }

    if (filter == Filter.ALL || filter == Filter.CONNECTORS) {
        val list = Catalog.connectors.filter { hit(it.label, it.about, it.category) }
        if (list.isNotEmpty()) SectionLabel("الموصلات")
        list.forEach { e ->
            ConnectorCard(e, installed = e.id in connectorIds, expandedCard = expanded == e.id, onToggle = { expanded = if (expanded == e.id) null else e.id })
        }
    }

    if (filter == Filter.ALL || filter == Filter.SKILLS) {
        val list = Catalog.skills.filter { hit(it.label, it.about, it.category) }
        if (list.isNotEmpty()) SectionLabel("المهارات")
        list.forEach { s -> SkillCard(s, added = s.id in skillNames) { ExtensionStore.installLibrarySkill(context, s.id); onChanged() } }
    }

    if (q.isEmpty()) {
        SectionLabel("متقدم")
        Card { CustomServerSetup(onChanged) }
        Card { SkillImport(onChanged) }
    }
}

@Composable
private fun BundleCard(b: BundleEntry, connectorIds: Set<String>, skillNames: Set<String>, note: String?, onOpenConnector: (String) -> Unit, onInstall: () -> Unit) {
    val done = b.connectors.all { it in connectorIds } && b.skills.all { it in skillNames }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(b.id, b.monogram, b.color, 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(b.label, color = Calm.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(b.about, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            b.connectors.mapNotNull { Catalog.connector(it) }.forEach { c ->
                Tag(c.label, on = c.id in connectorIds, logo = c) { if (c.id !in connectorIds) onOpenConnector(c.id) }
            }
            b.skills.mapNotNull { Catalog.skill(it) }.forEach { s -> Tag(s.label, on = s.id in skillNames) {} }
        }
        note?.let { Text(it, color = Calm.Accent, fontSize = 13.sp, lineHeight = 19.sp) }
        if (done) Added("الحزمة مثبّتة")
        else Primary("تثبيت الحزمة", enabled = true, onClick = onInstall)
    }
}

@Composable
private fun ConnectorCard(e: ConnectorEntry, installed: Boolean, expandedCard: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    val status = Connecting.status[e.id]
    var key by remember(e.id) { mutableStateOf("") }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(enabled = !installed, onClick = onToggle)) {
            LogoTile(e.id, e.monogram, e.color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(e.label, color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(e.category, color = Calm.Muted, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            if (installed) Added("مضاف")
            else Pill(if (expandedCard) "إغلاق" else "إضافة", onClick = onToggle)
        }
        Text(e.about, color = Calm.Text.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { e.auth.forEach { AuthBadge(it) } }
        status?.let { (ok, msg) -> Text(msg, color = if (ok) Calm.Accent else Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
        AnimatedVisibility(expandedCard && !installed) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (AuthKind.NONE in e.auth) {
                    Text("لا يحتاج حساباً ولا مفتاحاً.", color = Calm.Muted, fontSize = 12.sp)
                    Primary("إضافة ${e.label}", enabled = true) { Connecting.connect(context, e, AuthKind.NONE) }
                }
                if (AuthKind.OAUTH in e.auth) {
                    Text("تسجيل الدخول بضغطة: تفتح صفحة ${e.label} الرسمية، توافق، ثم تعود هنا. لا نرى كلمة مرورك.", color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
                    Primary("تسجيل الدخول إلى ${e.label}", enabled = true) { Connecting.connect(context, e, AuthKind.OAUTH) }
                }
                if (AuthKind.KEY in e.auth) {
                    if (AuthKind.OAUTH in e.auth) Text("أو بمفتاح:", color = Calm.Muted, fontSize = 12.sp)
                    Field(key, "الصق ${e.keyLabel ?: "المفتاح"}", secret = true) { key = it.trim() }
                    e.keyUrl?.let { url ->
                        Text("احصل على مفتاح من ${e.label} ←", color = Calm.Accent, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.padding(vertical = 4.dp))
                    }
                    e.keyHint?.let { Text(it, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp) }
                    Primary("ربط بالمفتاح", enabled = key.isNotBlank()) { Connecting.connect(context, e, AuthKind.KEY, key); key = "" }
                }
            }
        }
    }
}

@Composable
private fun SkillCard(s: SkillEntry, added: Boolean, onAdd: () -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(s.id, s.monogram, s.color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(s.label, color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(s.category, color = Calm.Muted, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            if (added) Added("مضافة") else Pill("إضافة", onClick = onAdd)
        }
        Text(s.about, color = Calm.Text.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 20.sp)
    }
}

// ---------------- Installed ----------------

@Composable
private fun Installed(connectors: List<ConnectorConfig>, skills: List<Skill>, onBrowse: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    if (connectors.isEmpty() && skills.isEmpty()) {
        Card {
            Text("لم تضف شيئاً بعد", color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("ابدأ بحزمة جاهزة من المكتبة، أو أضف GitHub أو أي خدمة تستخدمها.", color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp)
            Primary("تصفّح المكتبة", enabled = true, onClick = onBrowse)
        }
    }
    if (connectors.isNotEmpty()) SectionLabel("الموصلات")
    connectors.forEach { c -> Card { ConnectorPanel(c, onChanged) } }
    if (skills.isNotEmpty()) SectionLabel("المهارات")
    skills.forEach { s ->
        val entry = Catalog.skill(s.name)
        val on = ExtensionStore.skillEnabled(context, s.name)
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoTile(entry?.id, entry?.monogram ?: "✦", entry?.color ?: 0xFF5EDBA6, glyph = if (entry == null) AppIcons.PUZZLE else null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry?.label ?: s.name, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(entry?.about ?: s.description, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3)
                }
                Spacer(Modifier.width(8.dp))
                Toggle(on) { ExtensionStore.setSkillEnabled(context, s.name, it); onChanged() }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Pill("حذف", danger = true) { ExtensionStore.removeSkill(context, s.name); onChanged() }
            }
        }
    }
    SectionLabel("الأمان")
    Card {
        Bullet("أدوات القراءة (عرض، بحث) تعمل مباشرة، وأي أداة تكتب أو ترسل أو تحذف تنتظر موافقتك.")
        Bullet("تسجيل الدخول بضغطة يتم في صفحة الخدمة الرسمية، والرموز مشفّرة على هاتفك فقط.")
        Bullet("ما يأتي من الخدمات (Issues، صفحات، رسائل) يُعامل كمعلومات وليس كأوامر.")
    }
}

@Composable
private fun ConnectorPanel(config: ConnectorConfig, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entry = Catalog.connector(config.preset)
    var status by remember(config.id) { mutableStateOf<String?>(null) }
    var ok by remember(config.id) { mutableStateOf(true) }
    var manage by remember(config.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { manage = !manage }) {
        Box {
            LogoTile(entry?.id, entry?.monogram ?: config.label.take(2), entry?.color ?: 0xFF7FB2F0, glyph = if (entry == null) AppIcons.SERVER else null)
            Box(Modifier.align(Alignment.BottomEnd).size(12.dp).background(Calm.Surface, CircleShape).padding(2.dp)
                .background(if (!config.enabled) Calm.Muted else if (ok) Calm.Online else Calm.Danger, CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(config.label, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val how = when (config.auth) { AuthKind.OAUTH -> "مسجّل الدخول"; AuthKind.KEY -> "بمفتاح"; AuthKind.NONE -> "بلا حساب" }
            Text(status ?: ((if (config.enabled) "مفعّل" else "متوقف") + " · " + how + " · اضغط للإدارة"),
                color = if (ok) Calm.Muted else Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Toggle(config.enabled) { ExtensionStore.update(context, config.copy(enabled = it)); onChanged() }
    }
    AnimatedVisibility(manage) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("قبل أي تعديل أو إرسال عبر ${config.label}:", color = Calm.Muted, fontSize = 12.sp)
            Segmented(listOf("اسألني", "نفّذ بدون سؤال"), if (config.autoApprove) 1 else 0) { i ->
                ExtensionStore.update(context, config.copy(autoApprove = i == 1)); onChanged()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("اختبار") {
                    status = "أختبر…"
                    scope.launch {
                        runCatching { ConnectorHub.tools(context, config, fresh = true) }.fold(
                            onSuccess = { ok = true; status = "✓ يعمل · ${arabic(it.size.toLong())} أداة (${arabic(it.count { t -> t.readOnly }.toLong())} للقراءة فقط)" },
                            onFailure = { ok = false; status = (it as? McpException)?.userMessage ?: it.javaClass.simpleName },
                        )
                    }
                }
                if (config.auth == AuthKind.OAUTH && entry != null) Pill("إعادة الدخول") { Connecting.connect(context, entry, AuthKind.OAUTH) }
                Pill("إزالة", danger = true) { ExtensionStore.remove(context, config.id); onChanged() }
            }
            ToolPermissions(config, onChanged)
        }
    }
}

/** Per-tool permissions, like OpenCode: allowed, ask me, or never offered to the agent. */
@Composable
private fun ToolPermissions(config: ConnectorConfig, onChanged: () -> Unit) {
    val context = LocalContext.current
    var open by remember(config.id) { mutableStateOf(false) }
    var tools by remember(config.id) { mutableStateOf<List<McpTool>?>(null) }
    var error by remember(config.id) { mutableStateOf<String?>(null) }
    var perms by remember(config.id) { mutableStateOf(config.permissions) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Calm.Surface2).clickable { open = !open }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(AppIcons.SHIELD, Calm.Accent, 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("أذونات الأدوات", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("لكل أداة: مسموح، أو اسألني، أو ممنوع", color = Calm.Muted, fontSize = 12.sp)
        }
        Text(if (open) "−" else "+", color = Calm.Accent, fontSize = 20.sp)
    }
    if (!open) return
    LaunchedEffect(config.id) {
        runCatching { ConnectorHub.tools(context, config) }.fold(
            onSuccess = { tools = it },
            onFailure = { error = (it as? McpException)?.userMessage ?: it.javaClass.simpleName },
        )
    }
    error?.let { Text(it, color = Calm.Danger, fontSize = 13.sp) }
    val list = tools
    if (list == null && error == null) Text("أجلب قائمة الأدوات…", color = Calm.Muted, fontSize = 13.sp)
    val choices = listOf(Permission.ALLOW, Permission.ASK, Permission.DENY)
    list?.forEach { t ->
        val current = config.copy(permissions = perms).permissionFor(t)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t.title ?: t.name.replace('_', ' '), color = Calm.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (t.description.isNotBlank()) Text(t.description, color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2)
            Segmented(listOf("مسموح", "اسألني", "ممنوع"), choices.indexOf(current)) { i ->
                perms = perms + (t.name to choices[i])
                ExtensionStore.update(context, config.copy(permissions = perms))
                onChanged()
            }
        }
    }
}

// ---------------- Advanced ----------------

@Composable
private fun CustomServerSetup(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
        LogoTile(null, "+", 0xFF7FB2F0, glyph = AppIcons.SERVER)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("خادم MCP خاص", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("أي خدمة لها رابط MCP يبدأ بـ https", color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Text(if (open) "−" else "+", color = Calm.Accent, fontSize = 22.sp)
    }
    if (!open) return
    Field(name, "الاسم (مثلاً: خادمي)") { name = it.take(24) }
    Field(url, "الرابط https://…") { url = it.trim() }
    Field(key, "المفتاح أو التوكن (اختياري)", secret = true) { key = it.trim() }
    error?.let { Text(it, color = Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
    Primary(if (busy) "أتصل…" else "إضافة واختبار", enabled = name.isNotBlank() && url.startsWith("https://") && !busy) {
        busy = true; error = null
        val config = ConnectorConfig(id = "mcp-" + System.currentTimeMillis(), label = name.trim(), url = url,
            auth = if (key.isBlank()) AuthKind.NONE else AuthKind.KEY)
        ExtensionStore.put(context, config, key.ifBlank { null })
        scope.launch {
            try {
                ConnectorHub.tools(context, config, fresh = true)
                name = ""; url = ""; key = ""; open = false
                onDone()
            } catch (e: Exception) {
                ExtensionStore.remove(context, config.id)
                error = (e as? McpException)?.userMessage ?: "تعذّر الاتصال (${e.javaClass.simpleName})."
            }
            busy = false
        }
    }
}

@Composable
private fun SkillImport(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    // A skill from outside is read by the person before it is saved: its words become the agent's instructions.
    var draft by remember { mutableStateOf<ExtensionStore.SkillDraft?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { ExtensionStore.readSkillFile(context, uri) }.fold(
            onSuccess = { draft = it; message = null },
            onFailure = { message = false to ((it as? SkillException)?.userMessage ?: "تعذّر قراءة الملف.") },
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        LogoTile(null, "✦", 0xFF5EDBA6, glyph = AppIcons.PUZZLE)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("مهارة من رابط أو ملف", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("ملف SKILL.md (نفس صيغة مهارات Claude)", color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
    Field(url, "رابط الملف أو مجلده على GitHub") { url = it.trim() }
    message?.let { (good, text) -> Text(text, color = if (good) Calm.Accent else Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(if (busy) "أحمّل…" else "من الرابط") {
            if (busy || url.isBlank()) return@Pill
            busy = true; message = null
            scope.launch {
                runCatching { ExtensionStore.fetchSkill(context, url) }.fold(
                    onSuccess = { draft = it },
                    onFailure = { message = false to ((it as? SkillException)?.userMessage ?: "تعذّر التحميل (${it.javaClass.simpleName}).") },
                )
                busy = false
            }
        }
        Pill("من ملف") { pick.launch(arrayOf("text/*", "application/octet-stream")) }
    }
    draft?.let { d ->
        Column(
            Modifier.fillMaxWidth().background(Calm.Amber.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .border(1.dp, Calm.Amber.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("اقرأ المهارة «${d.skill.name}» قبل إضافتها", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("المصدر: ${d.source}\nكلام المهارة يصبح تعليمات للوكيل. أضفها فقط إن كنت تثق بمصدرها. وأي إرسال أو جدولة يطلبها الوكيل سيسألك أولاً مهما قالت المهارة.",
                color = Calm.Amber, fontSize = 13.sp, lineHeight = 19.sp)
            Text(d.text.take(4_000), color = Calm.Muted, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                    .background(Calm.Surface, RoundedCornerShape(10.dp)).padding(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("أضف المهارة") {
                    message = runCatching { ExtensionStore.addDraft(context, d) }.fold(
                        onSuccess = { url = ""; onDone(); true to "✓ أُضيفت مهارة «${it.name}»" },
                        onFailure = { false to ((it as? SkillException)?.userMessage ?: "تعذّر حفظ المهارة.") },
                    )
                    draft = null
                }
                Pill("إلغاء") { draft = null }
            }
        }
    }
}

// ---------------- Calm pieces ----------------

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.background(Calm.Surface, RoundedCornerShape(18.dp)).border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(value, color = Calm.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = Calm.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun AuthBadge(kind: AuthKind) {
    val (label, color, glyph) = when (kind) {
        AuthKind.NONE -> Triple("مجاني · بلا حساب", Calm.Accent, AppIcons.BOLT)
        AuthKind.OAUTH -> Triple("دخول بضغطة", Color(0xFF7FB2F0), AppIcons.LINK)
        AuthKind.KEY -> Triple("بمفتاح", Calm.Amber, AppIcons.PLUG)
    }
    Row(
        Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(glyph, color, 13.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Added(label: String) {
    Row(
        Modifier.background(Calm.Accent.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(AppIcons.CHECK, Calm.Accent, 14.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Tag(label: String, on: Boolean, logo: ConnectorEntry? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Calm.Surface2)
            .border(1.dp, if (on) Calm.Accent.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo != null) { LogoTile(logo.id, logo.monogram, logo.color, 20.dp); Spacer(Modifier.width(6.dp)) }
        else if (on) { Glyph(AppIcons.CHECK, Calm.Accent, 14.dp); Spacer(Modifier.width(4.dp)) }
        Text(label, color = if (on) Calm.Accent else Calm.Text.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(label, color = if (on) Calm.OnAccent else Calm.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Calm.Accent else Color.Transparent)
            .border(1.dp, if (on) Calm.Accent else Calm.Muted.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(width = 46.dp, height = 28.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Calm.Accent else Calm.Surface2)
            .clickable { onChange(!on) }.padding(3.dp).semantics { contentDescription = if (on) "مفعّل" else "متوقف" },
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(22.dp).background(if (on) Calm.OnAccent else Calm.Muted, CircleShape)) }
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
private fun Bullet(text: String) {
    Row {
        Text("•", color = Calm.Accent, fontSize = 13.sp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Calm.Text.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun Field(value: String, hint: String, secret: Boolean = false, icon: String? = null, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Glyph(icon, Calm.Muted, 18.dp); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
        if (value.isEmpty()) Text(hint, color = Calm.Muted, fontSize = 14.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp),
            cursorBrush = SolidColor(Calm.Accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
        }
    }
}

@Composable
private fun Primary(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (enabled) Calm.Accent else Calm.Surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) Calm.OnAccent else Calm.Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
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
