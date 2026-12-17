package com.genesis.app.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.runtime.getValue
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
import com.genesis.extensions.ConnectorConfig
import com.genesis.extensions.ConnectorPreset
import com.genesis.extensions.McpException
import com.genesis.extensions.SkillException
import kotlinx.coroutines.launch

/** "المهارات والموصلات": connect services (MCP) and add skills, in the Calm design. */
@Composable
fun ExtensionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var connectors by remember { mutableStateOf(ExtensionStore.connectors(context)) }
    var skills by remember { mutableStateOf(ExtensionStore.skills(context)) }
    val hasAi = remember { AiProvider.active(SecretStore(context)) != null }
    fun reload() { connectors = ExtensionStore.connectors(context); skills = ExtensionStore.skills(context) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(Calm.Surface2).clickable(onClick = onBack)
                    .semantics { contentDescription = "رجوع" },
                contentAlignment = Alignment.Center,
            ) { Text("→", color = Calm.Text, fontSize = 18.sp) }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("المهارات والموصلات", color = Calm.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                val on = connectors.count { it.enabled }
                Text("$on موصل مفعّل · ${skills.size} مهارة", color = if (on + skills.size > 0) Calm.Accent else Calm.Muted, fontSize = 13.sp)
            }
        }

        Text(
            "اربط GENESIS بخدماتك (مثل GitHub) وعلّمه مهارات جديدة. بعدها اطلب ما تريد بكلامك العادي، " +
                "وسيختار الأداة المناسبة ويطلب موافقتك قبل أي تعديل أو إرسال.",
            color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 6.dp),
        )
        if (!hasAi) Box(Modifier.fillMaxWidth().background(Calm.Amber.copy(alpha = 0.12f), RoundedCornerShape(16.dp)).padding(14.dp)) {
            Text("تحتاج مفتاح ذكاء اصطناعي (Groq أو Claude) من الإعدادات، فهو الذي يختار الأدوات ويستخدمها.", color = Calm.Amber, fontSize = 13.sp, lineHeight = 20.sp)
        }

        SectionLabel("الموصلات")
        ConnectorPreset.entries.forEach { preset ->
            val existing = connectors.firstOrNull { it.preset == preset.id }
            Card {
                if (existing == null) PresetSetup(preset) { reload() } else ConnectorPanel(existing) { reload() }
            }
        }
        connectors.filter { it.preset == null }.forEach { c -> Card { ConnectorPanel(c) { reload() } } }
        Card { CustomServerSetup { reload() } }

        SectionLabel("المهارات")
        Card { SkillImport { reload() } }
        skills.forEach { s ->
            Card {
                Text(s.name, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(s.description, color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Pill("حذف", danger = true) { ExtensionStore.removeSkill(context, s.name); reload() }
                }
            }
        }

        SectionLabel("الأمان")
        Card {
            Bullet("أدوات القراءة (عرض، بحث) تعمل مباشرة، وأي أداة تكتب أو ترسل أو تحذف تنتظر موافقتك.")
            Bullet("المفاتيح مشفّرة على هاتفك فقط، ولا تُرسل إلا للخدمة نفسها.")
            Bullet("ما يأتي من الخدمات (Issues، صفحات، رسائل) يُعامل كمعلومات وليس كأوامر.")
            Bullet("خوادم MCP التي تعمل على الكمبيوتر فقط (npx، python) لا تعمل على الهاتف: أضف الخوادم التي لها رابط https.")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PresetSetup(preset: ConnectorPreset, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Text(preset.label, color = Calm.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Text(preset.about, color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp)
    Field(key, "الصق ${preset.keyLabel}", secret = true) { key = it.trim() }
    Text(
        "احصل على مفتاح من ${preset.label} ←",
        color = Calm.Accent, fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(preset.keyUrl))) }
            .padding(vertical = 4.dp),
    )
    if (preset == ConnectorPreset.GITHUB) Text(
        "عند إنشاء المفتاح: اختر المستودعات، وامنح صلاحيات القراءة (وContents/Issues/Pull requests للكتابة إن أردت أن يعدّل).",
        color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp,
    )
    error?.let { Text(it, color = Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
    Primary(if (busy) "أتصل…" else "ربط ${preset.label}", enabled = key.isNotBlank() && !busy) {
        busy = true; error = null
        val config = ConnectorConfig(id = preset.id, label = preset.label, url = preset.url, preset = preset.id)
        ExtensionStore.put(context, config, key)
        scope.launch {
            try {
                ConnectorHub.tools(context, config, fresh = true)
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
        Column(Modifier.weight(1f)) {
            Text("إضافة خادم MCP", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("أي خدمة توفر رابط MCP (Notion، Linear، Stripe، أو خادمك الخاص)", color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp)
        }
        Text(if (open) "−" else "+", color = Calm.Accent, fontSize = 22.sp)
    }
    if (!open) return
    Field(name, "الاسم (مثلاً: Notion)") { name = it.take(24) }
    Field(url, "الرابط https://…") { url = it.trim() }
    Field(key, "المفتاح أو التوكن (اختياري)", secret = true) { key = it.trim() }
    error?.let { Text(it, color = Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
    Primary(if (busy) "أتصل…" else "إضافة واختبار", enabled = name.isNotBlank() && url.startsWith("https://") && !busy) {
        busy = true; error = null
        val config = ConnectorConfig(id = "mcp-" + System.currentTimeMillis(), label = name.trim(), url = url)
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
private fun ConnectorPanel(config: ConnectorConfig, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember(config.id) { mutableStateOf<String?>(null) }
    var ok by remember(config.id) { mutableStateOf(true) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(if (!config.enabled) Calm.Muted else if (ok) Calm.Online else Calm.Danger, CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(config.label, color = Calm.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(status ?: if (config.enabled) "متصل" else "متوقف", color = if (ok) Calm.Muted else Calm.Danger, fontSize = 12.sp, lineHeight = 18.sp)
        }
        Pill("اختبار") {
            status = "أختبر…"
            scope.launch {
                runCatching { ConnectorHub.tools(context, config, fresh = true) }.fold(
                    onSuccess = { ok = true; status = "✓ يعمل · ${it.size} أداة (${it.count { t -> t.readOnly }} للقراءة فقط)" },
                    onFailure = { ok = false; status = (it as? McpException)?.userMessage ?: it.javaClass.simpleName },
                )
            }
        }
    }
    Segmented(listOf("مفعّل", "متوقف"), if (config.enabled) 0 else 1) { i ->
        ExtensionStore.update(context, config.copy(enabled = i == 0)); onChanged()
    }
    Text("قبل أي تعديل أو إرسال عبر ${config.label}:", color = Calm.Muted, fontSize = 12.sp)
    Segmented(listOf("اسألني", "نفّذ بدون سؤال"), if (config.autoApprove) 1 else 0) { i ->
        ExtensionStore.update(context, config.copy(autoApprove = i == 1)); onChanged()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Pill("إزالة الموصل", danger = true) { ExtensionStore.remove(context, config.id); onChanged() }
    }
}

@Composable
private fun SkillImport(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = runCatching { ExtensionStore.importSkillFile(context, uri) }.fold(
            onSuccess = { onDone(); true to "✓ أُضيفت مهارة «${it.name}»" },
            onFailure = { false to ((it as? SkillException)?.userMessage ?: "تعذّر قراءة الملف.") },
        )
    }
    Text("إضافة مهارة", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Text("ملف SKILL.md (نفس صيغة مهارات Claude): من رابط، أو من ملف على هاتفك.", color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp)
    Field(url, "رابط الملف أو مجلده على GitHub") { url = it.trim() }
    message?.let { (good, text) -> Text(text, color = if (good) Calm.Accent else Calm.Danger, fontSize = 13.sp, lineHeight = 19.sp) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(if (busy) "أحمّل…" else "من الرابط") {
            if (busy || url.isBlank()) return@Pill
            busy = true; message = null
            scope.launch {
                message = runCatching { ExtensionStore.downloadSkill(context, url) }.fold(
                    onSuccess = { url = ""; onDone(); true to "✓ أُضيفت مهارة «${it.name}»" },
                    onFailure = { false to ((it as? SkillException)?.userMessage ?: "تعذّر التحميل (${it.javaClass.simpleName}).") },
                )
                busy = false
            }
        }
        Pill("من ملف") { pick.launch(arrayOf("text/*", "application/octet-stream")) }
    }
}

// ---- Small Calm pieces (same look as the settings page) ----

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = Calm.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp, top = 10.dp))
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
private fun Field(value: String, hint: String, secret: Boolean = false, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(18.dp)).padding(16.dp)) {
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
