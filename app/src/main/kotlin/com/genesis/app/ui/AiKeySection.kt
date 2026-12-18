package com.genesis.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import com.genesis.app.agent.Agent
import com.genesis.app.ai.AiException
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.genesis.app.ai.GroqModel
import com.genesis.app.security.SecretStore
import com.genesis.automation.ui.AgentCommand
import kotlinx.coroutines.launch

/**
 * The AI providers the user can bring a key for (like OpenCode's many providers). Only one is
 * active at a time. All but Claude speak the OpenAI-compatible chat API at [endpoint].
 */
internal enum class AiProvider(
    val label: String, val secret: String, val keyUrl: String, val note: String,
    val endpoint: String?, val defaultModel: String,
) {
    GROQ("Groq", SecretStore.GROQ_KEY, "https://console.groq.com/keys", "سريع جداً، ويمكن البدء مجاناً",
        GroqModel.ENDPOINT, GroqModel.DEFAULT_MODEL),
    CLAUDE("Claude", SecretStore.CLAUDE_KEY, "https://console.anthropic.com/settings/keys", "أدق في الفهم، مدفوع",
        null, "claude-opus-5-5"),
    OPENROUTER("OpenRouter", SecretStore.OPENROUTER_KEY, "https://openrouter.ai/settings/keys", "مئات النماذج بمفتاح واحد، منها نماذج مجانية",
        "https://openrouter.ai/api/v1/chat/completions", "openrouter/auto"),
    GEMINI("Gemini", SecretStore.GEMINI_KEY, "https://aistudio.google.com/apikey", "من Google، وفيه استخدام مجاني محدود",
        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-2.5-flash"),
    DEEPSEEK("DeepSeek", SecretStore.DEEPSEEK_KEY, "https://platform.deepseek.com/api_keys", "قوي ورخيص جداً",
        "https://api.deepseek.com/chat/completions", "deepseek-chat");

    /** The model the person chose for this provider, or its default. */
    fun model(c: Context): String = Prefs.aiModel(c, name) ?: defaultModel

    companion object {
        /** The provider whose key is saved, in this order (the agent uses the same order). */
        fun active(store: SecretStore): AiProvider? = entries.firstOrNull { store.has(it.secret) }
    }
}

/** Provider choice + key field. Saving a key for one provider removes the other's. */
@Composable
internal fun AiKeySection(onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    var active by remember { mutableStateOf(AiProvider.active(store)) }
    var chosen by remember { mutableStateOf(active ?: AiProvider.GROQ) }
    var key by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProvider.entries.forEach { p ->
                val on = p == chosen
                Text(
                    p.label,
                    color = if (on) Calm.OnAccent else Calm.Text,
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (on) Calm.Accent else Color.Transparent)
                        .border(1.dp, if (on) Calm.Accent else Calm.Muted.copy(alpha = 0.4f), RoundedCornerShape(50))
                        .clickable { chosen = p; key = "" }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }
        Text(chosen.note, color = Calm.Muted, fontSize = 13.sp)
        active?.let {
            if (store.state(it.secret) == SecretStore.State.UNREADABLE)
                Text("مفتاح ${it.label} محفوظ لكن تعذّر فك تشفيره. احذفه وأدخله مرة أخرى.", color = Calm.Danger, fontSize = 13.sp)
            else Text("المفعّل الآن: ${it.label} (المفتاح محفوظ ومشفّر)", color = Calm.Accent, fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(18.dp)).padding(16.dp)) {
            if (key.isEmpty()) Text("الصق مفتاح ${chosen.label} هنا", color = Calm.Muted, fontSize = 14.sp)
            BasicTextField(
                value = key, onValueChange = { key = it.trim() }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp),
                cursorBrush = SolidColor(Calm.Accent),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "مفتاح ${chosen.label}" },
            )
        }
        Text(
            "احصل على مفتاح ${chosen.label}",
            color = Calm.Accent, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(chosen.keyUrl))) }
                .padding(vertical = 6.dp),
        )
        if (chosen != AiProvider.CLAUDE) {
            var model by remember(chosen) { mutableStateOf(Prefs.aiModel(context, chosen.name).orEmpty()) }
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (model.isEmpty()) Text("النموذج: ${chosen.defaultModel} (اتركه كما هو أو اكتب غيره)", color = Calm.Muted, fontSize = 12.sp)
                BasicTextField(
                    value = model, onValueChange = { model = it.trim().take(80); Prefs.setAiModel(context, chosen.name, model) }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 13.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اسم النموذج" },
                )
            }
        }
        if (key.isNotBlank()) Secondary("حفظ المفتاح") {
            val clean = SecretStore.cleanKey(key)
            AiProvider.entries.forEach { store.put(it.secret, if (it == chosen) clean else null) }
            key = ""; active = chosen; onChanged()
        }
        if (active != null) {
            val scope = rememberCoroutineScope()
            var testing by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf<String?>(null) }
            Secondary(if (testing) "أختبر…" else "اختبار المفتاح") {
                if (testing) return@Secondary
                testing = true; result = null
                scope.launch {
                    val ai = Agent.get(context).aiModel()
                    result = if (ai == null) "لا يوجد مفتاح محفوظ." else runCatching { ai.understand("أرسل لأحمد: مرحبا") }.fold(
                        onSuccess = { c -> if (c is AgentCommand.SendMessage) "✓ يعمل. فهم الأمر التجريبي بشكل صحيح." else "اتصل لكن الرد لم يكن مفهوماً: $c" },
                        onFailure = { e -> "✗ " + ((e as? AiException)?.userMessage ?: "${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}") },
                    )
                    testing = false
                }
            }
            result?.let { Text(it, color = if (it.startsWith("✓")) Calm.Accent else Calm.Danger, fontSize = 13.sp) }
        }
        if (active != null) Secondary("حذف المفتاح") {
            AiProvider.entries.forEach { store.put(it.secret, null) }
            active = null; onChanged()
        }
    }
}
