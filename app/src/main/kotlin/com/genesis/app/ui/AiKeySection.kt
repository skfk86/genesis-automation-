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
    /** Has a free tier with the person's own account (shown in the free list). */
    val free: Boolean = false,
) {
    GROQ("Groq", SecretStore.GROQ_KEY, "https://console.groq.com/keys", "سريع جداً، ويمكن البدء مجاناً",
        GroqModel.ENDPOINT, GroqModel.DEFAULT_MODEL, free = true),
    CLAUDE("Claude", SecretStore.CLAUDE_KEY, "https://console.anthropic.com/settings/keys", "أدق في الفهم، مدفوع",
        null, "claude-opus-5-5"),
    OPENROUTER("OpenRouter", SecretStore.OPENROUTER_KEY, "https://openrouter.ai/settings/keys", "مئات النماذج بمفتاح واحد، منها نماذج مجانية",
        "https://openrouter.ai/api/v1/chat/completions", com.genesis.extensions.OpenRouterSignIn.FREE_MODEL, free = true),
    GEMINI("Gemini", SecretStore.GEMINI_KEY, "https://aistudio.google.com/apikey", "من Google، وفيه استخدام مجاني محدود",
        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-2.5-flash", free = true),
    // Free tiers (checked 2026-12-22). Order = backup order: free providers before the paid DeepSeek.
    CEREBRAS("Cerebras", SecretStore.CEREBRAS_KEY, "https://cloud.cerebras.ai/", "مجاني وسريع جداً: 300 طلب في الدقيقة على Qwen، بلا بطاقة",
        "https://api.cerebras.ai/v1/chat/completions", "qwen-3.8-27b", free = true),
    MISTRAL("Mistral", SecretStore.MISTRAL_KEY, "https://console.mistral.ai/api-keys", "مجاني حتى مليار توكن في الشهر، طلب كل ثانية. يحتاج رقم هاتف، وقد يُستخدم كلامك في التدريب",
        "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest", free = true),
    ZAI("Z.ai (GLM)", SecretStore.ZAI_KEY, "https://z.ai/manage-apikey/apikey-list", "نموذج GLM-4.7-Flash مجاني بالكامل، من شركة Zhipu الصينية",
        "https://api.z.ai/api/paas/v4/chat/completions", "glm-4.7-flash", free = true),
    NVIDIA("NVIDIA", SecretStore.NVIDIA_KEY, "https://build.nvidia.com/settings/api-keys", "رصيد تجريبي مجاني يتجدد، 40 طلباً في الدقيقة",
        "https://integrate.api.nvidia.com/v1/chat/completions", "meta/llama-3.3-70b-instruct", free = true),
    DEEPSEEK("DeepSeek", SecretStore.DEEPSEEK_KEY, "https://platform.deepseek.com/api_keys", "قوي ورخيص جداً",
        "https://api.deepseek.com/chat/completions", "deepseek-chat"),
    /** Any OpenAI-compatible service (Runcomputer, a self-hosted server…): base URL + key + model. Never the default. */
    CUSTOM("مخصص", SecretStore.CUSTOM_KEY, "", "أي مزوّد متوافق مع OpenAI: اكتب عنوانه ومفتاحه واسم النموذج",
        null, "");

    /** The chat completions address: fixed for known providers, built from the saved base URL for [CUSTOM]. */
    fun url(c: Context): String? = endpoint ?: if (this == CUSTOM) customUrl(Prefs.customBaseUrl(c)) else null

    /** The model the person chose for this provider, or its default. */
    fun model(c: Context): String = Prefs.aiModel(c, name) ?: defaultModel

    companion object {
        /** "https://api.x.com/v1" -> ".../v1/chat/completions"; only https addresses without whitespace are accepted. */
        fun customUrl(base: String?): String? = com.genesis.extensions.CustomEndpoint.chatUrl(base)

        const val RUNCOMPUTER_URL = com.genesis.extensions.CustomEndpoint.RUNCOMPUTER_URL
        const val RUNCOMPUTER_MODEL = com.genesis.extensions.CustomEndpoint.RUNCOMPUTER_MODEL

        /** Some provider's key is saved (the agent can think). */
        fun active(store: SecretStore): AiProvider? = entries.firstOrNull { store.has(it.secret) }

        /**
         * Every provider with a readable saved key: the main one the person chose first, then the
         * others as backups in this order. The agent moves down the list when one is over its limit.
         */
        fun chain(store: SecretStore, c: Context): List<AiProvider> {
            val saved = entries.filter { store.state(it.secret) == SecretStore.State.OK && (it != CUSTOM || (it.url(c) != null && it.model(c).isNotBlank())) }
            val main = Prefs.primaryProvider(c)?.let { n -> saved.firstOrNull { it.name == n } }
            return listOfNotNull(main) + saved.filter { it != main }
        }
    }
}

/**
 * Free start with one tap (OpenRouter sign-in), then the provider keys. Several keys can be saved:
 * the chosen one is the main AI and the others are automatic backups when it hits its limit.
 */
@Composable
internal fun AiKeySection(compact: Boolean = false, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) } // bumps after every change so the lists below re-read
    val chain = remember(version) { AiProvider.chain(store, context) }
    var chosen by remember { mutableStateOf(chain.firstOrNull() ?: AiProvider.GROQ) }
    var key by remember { mutableStateOf("") }
    var signingIn by remember { mutableStateOf(false) }
    var signInResult by remember { mutableStateOf<String?>(null) }
    fun changed() { version++; onChanged() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (AiProvider.OPENROUTER !in chain) {
            Primary(if (signingIn) "أكمل تسجيل الدخول في المتصفح…" else "ابدأ مجاناً بزر واحد") {
                if (signingIn) return@Primary
                signingIn = true; signInResult = null
                scope.launch {
                    signInResult = runCatching {
                        com.genesis.extensions.LoopbackReceiver().use { rx ->
                            val flow = com.genesis.extensions.OpenRouterSignIn()
                            // OpenRouter accepts localhost callbacks on any port; the receiver listens on 127.0.0.1.
                            val pending = flow.start(rx.redirectUri.replace("127.0.0.1", "localhost"))
                            open(context, Intent(Intent.ACTION_VIEW, Uri.parse(pending.url)))
                            val answer = rx.await()
                            answer["error"]?.let { error("ألغيتَ تسجيل الدخول.") }
                            flow.finish(pending, answer["code"].orEmpty())
                        }
                    }.fold(
                        onSuccess = { k ->
                            store.put(AiProvider.OPENROUTER.secret, k)
                            if (Prefs.aiModel(context, AiProvider.OPENROUTER.name) == null)
                                Prefs.setAiModel(context, AiProvider.OPENROUTER.name, com.genesis.extensions.OpenRouterSignIn.FREE_MODEL)
                            if (chain.isEmpty()) Prefs.setPrimaryProvider(context, AiProvider.OPENROUTER.name)
                            changed()
                            if (chain.isEmpty()) "✓ تم. GENESIS يعمل الآن مجاناً عبر OpenRouter." else "✓ تم. أضفتُ OpenRouter المجاني كاحتياط."
                        },
                        onFailure = { e ->
                            "✗ " + ((e as? com.genesis.extensions.ModelException)?.userMessage
                                ?: (e as? com.genesis.extensions.McpException)?.userMessage ?: e.message ?: "لم يكتمل تسجيل الدخول.")
                        },
                    )
                    signingIn = false
                }
            }
            Text("تسجيل دخول إلى OpenRouter بحساب Google، بلا نسخ أي مفتاح. نماذج مجانية حتى 50 طلباً في اليوم.", color = Calm.Muted, fontSize = 13.sp)
        }
        signInResult?.let { Text(it, color = if (it.startsWith("✓")) Calm.Accent else Calm.Danger, fontSize = 13.sp) }
        // In the first-run setup one big button is enough; the provider list waits behind one quiet link.
        var more by remember { mutableStateOf(false) }
        if (compact && chain.isEmpty() && !more) {
            GButton("عندي مفتاح من مزوّد آخر", kind = GKind.GHOST, icon = AppIcons.TUNE) { more = true }
            return@Column
        }

        if (chain.isNotEmpty()) {
            Text("الأساسي: ${chain.first().label}", color = Calm.Accent, fontSize = 13.sp)
            if (chain.size > 1) Text("احتياط تلقائي عند انتهاء الحد: ${chain.drop(1).joinToString("، ") { it.label }}", color = Calm.Muted, fontSize = 13.sp)
        }
        val freeAll = AiProvider.entries.filter { it.free }
        val freeMissing = freeAll.filter { it !in chain }
        Text(
            "المزوّدون المجانيون المفعّلون: ${freeAll.size - freeMissing.size} من ${freeAll.size}. كل مفتاح مجاني تضيفه يضيف حدّه إلى حدّك، " +
                "وينتقل GENESIS بينها تلقائياً عند انتهاء أحدها." +
                if (freeMissing.isNotEmpty()) " أضف: ${freeMissing.joinToString("، ") { it.label }}." else "",
            color = Calm.Muted, fontSize = 13.sp,
        )
        AiProvider.entries.firstOrNull { store.state(it.secret) == SecretStore.State.UNREADABLE }?.let {
            Text("مفتاح ${it.label} محفوظ لكن تعذّر فك تشفيره. احذفه وأدخله مرة أخرى.", color = Calm.Danger, fontSize = 13.sp)
        }

        Text("أو استخدم مفتاحك من أي مزوّد:", color = Calm.Text, fontSize = 14.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProvider.entries.forEach { p ->
                val on = p == chosen
                Text(
                    p.label + if (p in chain) " ✓" else "",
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
        Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(18.dp)).padding(16.dp)) {
            if (key.isEmpty()) Text(if (chosen in chain) "مفتاح ${chosen.label} محفوظ ومشفّر. الصق مفتاحاً جديداً لاستبداله" else "الصق مفتاح ${chosen.label} هنا", color = Calm.Muted, fontSize = 14.sp)
            BasicTextField(
                value = key, onValueChange = { key = it.trim() }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp),
                cursorBrush = SolidColor(Calm.Accent),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "مفتاح ${chosen.label}" },
            )
        }
        var modelReset by remember(chosen) { mutableStateOf(0) }
        if (chosen == AiProvider.CUSTOM) {
            var base by remember(chosen) { mutableStateOf(Prefs.customBaseUrl(context).orEmpty()) }
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (base.isEmpty()) Text("عنوان المزوّد، مثل https://api.example.com/v1", color = Calm.Muted, fontSize = 12.sp)
                BasicTextField(
                    value = base, onValueChange = { base = it.trim().take(200); Prefs.setCustomBaseUrl(context, base); version++ }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 13.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "عنوان المزوّد" },
                )
            }
            if (base.isNotEmpty() && AiProvider.customUrl(base) == null)
                Text("العنوان يجب أن يبدأ بـ https:// ولا يحتوي مسافات", color = Calm.Danger, fontSize = 12.sp)
            Text(
                "تعبئة Runcomputer تلقائياً",
                color = Calm.Accent, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    base = AiProvider.RUNCOMPUTER_URL; Prefs.setCustomBaseUrl(context, base)
                    if (Prefs.aiModel(context, AiProvider.CUSTOM.name).isNullOrBlank()) {
                        Prefs.setAiModel(context, AiProvider.CUSTOM.name, AiProvider.RUNCOMPUTER_MODEL)
                        modelReset++
                    }
                    version++
                }.padding(vertical = 6.dp),
            )
            Text("تنبيه: هذا مزوّد خارجي غير معروف السياسة. رسائلك وأوامرك تمر عبر خادمه، فلا تجعله الأساسي إن كان الأمر يهمّك.", color = Calm.Muted, fontSize = 12.sp)
        }
        if (chosen.keyUrl.isNotEmpty() || Prefs.customBaseUrl(context)?.contains("runcomputer", ignoreCase = true) == true) Text(
            "احصل على مفتاح ${if (chosen == AiProvider.CUSTOM) "Runcomputer" else chosen.label}",
            color = Calm.Accent, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(chosen.keyUrl.ifEmpty { "https://runcomputer.id/" }))) }
                .padding(vertical = 6.dp),
        )
        if (chosen != AiProvider.CLAUDE) {
            var model by remember(chosen, modelReset) { mutableStateOf(Prefs.aiModel(context, chosen.name).orEmpty()) }
            Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (model.isEmpty()) Text(if (chosen == AiProvider.CUSTOM) "اسم النموذج (مطلوب)" else "النموذج: ${chosen.defaultModel} (اتركه كما هو أو اكتب غيره)", color = Calm.Muted, fontSize = 12.sp)
                BasicTextField(
                    value = model, onValueChange = { model = it.trim().take(80); Prefs.setAiModel(context, chosen.name, model); version++ }, singleLine = true,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 13.sp), cursorBrush = SolidColor(Calm.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اسم النموذج" },
                )
            }
        }
        if (chosen == AiProvider.CUSTOM && (chosen.url(context) == null || chosen.model(context).isBlank())) {
            Text("أكمل العنوان (https://) واسم النموذج لتفعيل المزوّد المخصص.", color = Calm.Amber, fontSize = 12.sp)
        }
        // Saving a key makes it the main AI; keys saved before stay as backups.
        if (key.isNotBlank()) Secondary("حفظ المفتاح وجعله الأساسي") {
            store.put(chosen.secret, key)
            Prefs.setPrimaryProvider(context, chosen.name)
            key = ""; changed()
        }
        if (chosen in chain && chain.first() != chosen) Secondary("اجعل ${chosen.label} الأساسي") {
            Prefs.setPrimaryProvider(context, chosen.name); changed()
        }
        if (chain.isNotEmpty()) {
            var testing by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf<String?>(null) }
            Secondary(if (testing) "أختبر…" else "اختبار الذكاء الاصطناعي") {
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
        if (store.has(chosen.secret)) Secondary("حذف مفتاح ${chosen.label}") {
            store.put(chosen.secret, null)
            if (Prefs.primaryProvider(context) == chosen.name) Prefs.setPrimaryProvider(context, null)
            changed()
        }

        var keyless by remember { mutableStateOf(Prefs.keylessFallback(context)) }
        Secondary(if (keyless) "طوارئ بلا مفتاح (Pollinations): مفعّلة" else "طوارئ بلا مفتاح (Pollinations): معطّلة") {
            keyless = !keyless; Prefs.setKeylessFallback(context, keyless); changed()
        }
        Text(
            "خدمة مجانية بلا مفتاح ولا حساب، تُستخدم فقط إذا فشل كل ما سبق، وللطلبات القصيرة (الرد التلقائي والتلخيص). " +
                "أضعف وقد تتوقف أحياناً، ونصوص الطلب تمر عبر خادمها.",
            color = Calm.Muted, fontSize = 12.sp,
        )
    }
}
