package com.genesis.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatItem
import com.genesis.app.agent.Status
import kotlinx.coroutines.delay
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Starters that only fill the box (nothing runs until the person sends). Sends name the person
 * handled last, never a made-up «أحمد» that could be a real contact.
 */
private fun suggestions(last: String?): List<String> = buildList {
    add("ماذا فاتني؟")
    add("عندي شنو بكرة؟")
    if (last != null) {
        add("أرسل لـ$last: ")
        add("اقترح رد على $last")
    }
    add("ابحث بحثاً عميقاً عن ")
    add("اعمل لي تطبيقاً لـ")
    add("البطارية كم؟")
    add("صحّيني الساعة 6 الصباح")
}

@Composable
fun ChatScreen(agent: Agent, onOpenSettings: () -> Unit, onOpenSetup: () -> Unit, onOpenLibrary: () -> Unit = {}, onOpenReport: (String) -> Unit = {}) {
    var input by remember { mutableStateOf("") }
    LaunchedEffect(agent.draft) { agent.draft?.let { input = it; agent.draft = null } }
    var aiOn by remember { mutableStateOf(agent.hasAi()) }
    LaunchedEffect(Unit) { while (true) { aiOn = agent.hasAi(); agent.permissionsChanged(); delay(1500) } }
    // One list per chat: reusing it across chats let the old chat's rows and their move animation
    // draw on top of the new chat's (two chats overlapping after a switch).
    val listState = remember(agent.chatVersion) { androidx.compose.foundation.lazy.LazyListState() }
    // Also when the last answer finishes: a long answer used to stay half hidden under the starter chips.
    val lastStatus = agent.items.lastOrNull()?.status
    LaunchedEffect(agent.items.size, lastStatus) {
        if (agent.items.isNotEmpty()) listState.animateScrollToItem(agent.items.size - 1, scrollOffset = 100_000)
    }

    fun send(text: String) {
        if (text.isBlank() || agent.busy) return
        agent.submit(text)
        input = ""
    }

    var showChats by remember { mutableStateOf(false) }
    val headerCtx = androidx.compose.ui.platform.LocalContext.current
    if (showChats) ChatsSheet(agent, onOpenLibrary) { showChats = false }
    Column(Modifier.fillMaxSize().imePadding()) {
        // Header
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("GENESIS", color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
            Spacer(Modifier.width(12.dp))
            // GENESIS is a general agent: the header says whether its AI is ready, not which app it serves.
            // Never pushes the header buttons off a narrow phone.
            Box(Modifier.weight(1f)) {
                GStatus(if (aiOn) "جاهز" else "بلا ذكاء اصطناعي", if (aiOn) Calm.Online else Calm.Amber,
                    Modifier.clickable(enabled = !aiOn, onClick = onOpenSettings))
            }
            HeaderButton(AppIcons.NEW_CHAT, "دردشة جديدة") {
                if (!agent.newChat()) android.widget.Toast.makeText(headerCtx, "انتظر حتى تنتهي المهمة الحالية أو أوقفها", android.widget.Toast.LENGTH_SHORT).show()
            }
            HeaderButton(AppIcons.CHATS, "الدردشات") { showChats = true }
            HeaderButton(AppIcons.SETTINGS, "الإعدادات", onOpenSettings)
        }

        UpdateBanner(onOpen = onOpenSettings)

        // No standing warning about the screen service: most requests work without it, and a request that
        // needs it says so in its answer, with a «الإعداد» button (Xiaomi tips are on the setup screen).

        if (agent.items.isEmpty()) {
            EmptyState(Modifier.weight(1f), aiOn, onOpenSettings) { input = it }
        } else {
            androidx.compose.runtime.key(agent.chatVersion) {
            val seen = remember { mutableSetOf<Any>() }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(agent.items, key = { it.id }) { item ->
                    // New messages rise in softly; ones already shown don't animate again when scrolled back.
                    val appear = remember { androidx.compose.animation.core.Animatable(if (item.id in seen) 1f else 0f) }
                    LaunchedEffect(item.id) { seen += item.id; appear.animateTo(1f, androidx.compose.animation.core.tween(320)) }
                    Box(Modifier.animateItem().graphicsLayer { alpha = appear.value; translationY = (1f - appear.value) * 18.dp.toPx() }) {
                        if (item.fromUser) UserBubble(item.text) else AgentReply(item, onOpenSetup, onChoice = { agent.submit(it) }, onStop = { agent.stop() }, onOpenReport = onOpenReport)
                    }
                }
            }
            }
        }

        BrowserPill(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        if (!agent.busy && agent.items.isNotEmpty()) {
            val ctxChips = androidx.compose.ui.platform.LocalContext.current
            val chips = remember(agent.items.size) { suggestions(Prefs.lastContact(ctxChips)) }
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(chips) { s -> GChip(s.trim()) { input = s } }
            }
        }

        // Input: one rounded field; the mic records right here (words appear in the box as you speak).
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val voice = remember { VoiceInput(ctx.applicationContext) }
        val talk = remember { VoiceChat(ctx.applicationContext, agent) }
        val talkScope = androidx.compose.runtime.rememberCoroutineScope()
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.stop(); talk.release() } }
        val askTalkMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) talk.start(talkScope) else android.widget.Toast.makeText(ctx, "بدون إذن الميكروفون لا أستطيع سماعك", android.widget.Toast.LENGTH_LONG).show()
        }
        fun talkPressed() {
            voice.stop()
            if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) talk.start(talkScope)
            else askTalkMic.launch(android.Manifest.permission.RECORD_AUDIO)
        }
        // Speak, and it runs: the words show in the box while you talk and are sent when you stop.
        fun listen() = voice.start(input, onText = { input = it }, onFinal = { send(it) })
        val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) listen() else android.widget.Toast.makeText(ctx, "بدون إذن الميكروفون لا أستطيع سماعك", android.widget.Toast.LENGTH_LONG).show()
        }
        // Phones without an on-device speech service: fall back to Android's own voice screen.
        val voiceScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
        }
        fun micPressed() {
            when {
                voice.listening -> voice.stop()
                !voice.available() -> runCatching {
                    voiceScreen.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar"))
                }.onFailure { android.widget.Toast.makeText(ctx, "لا توجد خدمة تعرّف على الصوت في هذا الهاتف", android.widget.Toast.LENGTH_LONG).show() }
                ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED -> listen()
                else -> askMic.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        }
        talk.note?.let { err ->
            Text(err, color = Calm.Amber, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 26.dp, end = 26.dp, bottom = 6.dp))
        }
        if (talk.active) {
            VoicePanel(talk, busy = agent.busy, onStopTask = { agent.stop() }, onEnd = { talk.stop() })
            return@Column
        }
        voice.error?.let { err ->
            Text(err, color = Calm.Amber, fontSize = 12.sp, modifier = Modifier.padding(start = 26.dp, end = 26.dp, bottom = 6.dp))
        }
        val focused = voice.listening
        val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) agent.attach(uris) }
        agent.attachments.takeIf { it.isNotEmpty() }?.let { files ->
            val file = files.first()
            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                    .background(Calm.Surface2).border(1.dp, Calm.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (file.isImage) AppIcons.IMAGE else AppIcons.CLIP, Calm.Accent, 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(file.name, color = Calm.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (files.size > 1) Text("  +${files.size - 1}", color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(28.dp).clip(CircleShape).clickable { agent.clearAttachment() }.semantics { contentDescription = "إزالة المرفقات" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(AppIcons.CLOSE, Calm.Muted, 16.dp) }
            }
            if (input.isEmpty()) Text("اكتب لمن أرسلها، مثلاً: أرسلها لأحمد: تفضل", color = Calm.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 6.dp))
        }
        // One calm bar: attach on the side, the field in the middle, and one round button that is the
        // microphone while the field is empty and turns into send as soon as there is text.
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth()
                .background(Calm.Surface2, RoundedCornerShape(26.dp))
                .border(1.dp, if (focused) Calm.Accent.copy(alpha = 0.7f) else Calm.Border, RoundedCornerShape(26.dp))
                .padding(horizontal = 5.dp, vertical = 5.dp)
                .animateContentSize(),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!agent.busy) Box(
                Modifier.size(42.dp).clip(CircleShape).clickable { pickFile.launch(arrayOf("*/*")) }
                    .semantics { contentDescription = "إرفاق صورة أو ملف" },
                contentAlignment = Alignment.Center,
            ) { Glyph(AppIcons.CLIP, Calm.Muted, 21.dp) }
            Box(Modifier.weight(1f).heightIn(min = 42.dp).padding(horizontal = 8.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) Text(
                    when { agent.busy -> "أعمل على طلبك…"; voice.listening -> "أستمع… تكلّم الآن"; else -> "اكتب أو تكلّم…" },
                    color = if (voice.listening) Calm.Accent else Calm.Muted, fontSize = 15.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    enabled = !agent.busy,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 16.sp, lineHeight = 24.sp, fontFamily = Calm.Font,
                        textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    cursorBrush = SolidColor(Calm.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { voice.stop(); send(input) }),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اكتب أمرك" },
                )
            }
            val canSend = input.isNotBlank() && !agent.busy
            when {
                agent.busy -> Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Calm.Danger.copy(alpha = 0.16f)).clickable { agent.stop() }
                        .semantics { contentDescription = "إيقاف المهمة" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(AppIcons.STOP, Calm.Danger, 18.dp) }
                canSend && !voice.listening -> Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Calm.Accent)
                        .clickable { voice.stop(); send(input) }.semantics { contentDescription = "إرسال" },
                    contentAlignment = Alignment.Center,
                ) {
                    // The arrow points the way Arabic is read.
                    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                    Glyph(AppIcons.SEND, Calm.OnAccent, 20.dp, Modifier.graphicsLayer { scaleX = if (rtl) -1f else 1f })
                }
                else -> {
                    if (!voice.listening) Box(
                        Modifier.size(42.dp).clip(CircleShape).clickable { talkPressed() }
                            .semantics { contentDescription = "محادثة صوتية مباشرة" },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(AppIcons.WAVE, Calm.Accent, 22.dp) }
                    val ring by androidx.compose.animation.core.animateFloatAsState(if (voice.listening) 1f + voice.level * 0.35f else 1f, label = "mic")
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        if (voice.listening) Box(Modifier.size(42.dp).scale(ring).clip(CircleShape).background(Calm.Accent.copy(alpha = 0.22f)))
                        Box(
                            Modifier.size(42.dp).clip(CircleShape)
                                .background(if (voice.listening) Calm.Accent else Calm.Accent.copy(alpha = 0.14f))
                                .clickable { micPressed() }
                                .semantics { contentDescription = if (voice.listening) "إيقاف التسجيل" else "تسجيل صوتي" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (voice.listening) Box(Modifier.size(12.dp).background(Calm.OnAccent, RoundedCornerShape(3.dp)))
                            else Glyph(AppIcons.MIC, Calm.Accent, 21.dp)
                        }
                    }
                }
            }
        }
    }
}

/** Live voice mode: a large breathing orb that follows your voice, what it heard, and one clear end button. */
@Composable
private fun VoicePanel(talk: VoiceChat, busy: Boolean, onStopTask: () -> Unit, onEnd: () -> Unit) {
    val ring by androidx.compose.animation.core.animateFloatAsState(
        when (talk.phase) { VoiceChat.Phase.LISTENING -> 1f + talk.level * 0.35f; VoiceChat.Phase.SPEAKING -> 1.12f; else -> 1f }, label = "talk")
    Column(
        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth()
            .clip(Radius.xl)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Calm.Surface, Calm.OrbEdge.copy(alpha = 0.35f))))
            .border(1.dp, Calm.Accent.copy(alpha = 0.35f), Radius.xl)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            when (talk.phase) { VoiceChat.Phase.LISTENING -> "أستمع"; VoiceChat.Phase.SPEAKING -> "أتكلم"; else -> if (busy) "أعمل" else "لحظة" },
            color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp,
        )
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(150.dp).scale(ring).clip(CircleShape).background(Calm.Accent.copy(alpha = 0.10f)))
            Box(Modifier.size(122.dp).scale((ring + 1f) / 2f).clip(CircleShape).background(Calm.Accent.copy(alpha = 0.14f)))
            Orb(96.dp, active = talk.phase != VoiceChat.Phase.LISTENING)
        }
        Text(
            when (talk.phase) {
                VoiceChat.Phase.LISTENING -> talk.heard.ifBlank { "تكلّم الآن…" }
                VoiceChat.Phase.SPEAKING -> "أرد عليك…"
                else -> if (busy) "أعمل على طلبك…" else "لحظة…"
            },
            color = if (talk.phase == VoiceChat.Phase.LISTENING && talk.heard.isNotBlank()) Calm.Text else Calm.Muted,
            fontSize = 17.sp, lineHeight = 26.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) GButton("أوقف المهمة", kind = GKind.DANGER, icon = AppIcons.STOP, onClick = onStopTask)
            GButton("إنهاء المحادثة", kind = GKind.TONAL, icon = AppIcons.CLOSE, onClick = onEnd,
                modifier = Modifier.semantics { contentDescription = "إنهاء المحادثة الصوتية" })
        }
        Text("أو قل «خلاص»", color = Calm.Muted, fontSize = 12.sp)
    }
}

/** What the agent can do, as starters on the home screen. Each only fills the box; nothing runs until sent. */
private data class Starter(val icon: String, val tint: Long, val title: String, val line: String, val text: String)

private val STARTERS = listOf(
    Starter(AppIcons.SEARCH, 0xFF7FB2F0, "بحث عميق", "تقرير بمصادره من مواقع كثيرة", "ابحث بحثاً عميقاً عن "),
    Starter(AppIcons.APPS, 0xFFB49CFF, "اصنع تطبيقاً", "تطبيق صغير يعمل بلا إنترنت", "اعمل لي تطبيقاً لـ"),
    Starter(AppIcons.INBOX, 0xFF5EDBA6, "ماذا فاتني؟", "ملخص رسائلك وإشعاراتك", "ماذا فاتني؟"),
    Starter(AppIcons.WEB, 0xFFF5C26B, "أنجز في موقع", "أفتح الموقع وأكمل المهمة", "افتح موقع "),
)

@Composable
private fun EmptyState(modifier: Modifier, aiOn: Boolean, onOpenSettings: () -> Unit, onPick: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val name = remember { Prefs.ownerName(context).takeIf { it != "صاحب الرقم" } }
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = if (hour in 4..11) "صباح الخير" else "مساء الخير"
    Column(
        modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(12.dp))
        Orb(56.dp)
        Spacer(Modifier.height(20.dp))
        Text(greeting + (name?.let { "، $it" } ?: ""), color = Calm.Muted, fontSize = 17.sp)
        Text("كيف أساعدك اليوم؟", color = Calm.Text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 38.sp)
        Spacer(Modifier.height(22.dp))
        STARTERS.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { st ->
                    Column(
                        Modifier.weight(1f).heightIn(min = 124.dp).clip(Radius.l).background(Calm.Surface)
                            .border(1.dp, Calm.Border.copy(alpha = 0.6f), Radius.l)
                            .clickable { onPick(st.text) }.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GIconTile(st.icon, Color(st.tint), 38.dp)
                        Spacer(Modifier.weight(1f))
                        Text(st.title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(st.line, color = Calm.Muted, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (!aiOn) {
            Row(
                Modifier.fillMaxWidth().clip(Radius.l).background(Calm.Amber.copy(alpha = 0.10f))
                    .border(1.dp, Calm.Amber.copy(alpha = 0.35f), Radius.l).clickable(onClick = onOpenSettings).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GIconTile(AppIcons.SPARKLES, Calm.Amber, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("فعّل الذكاء الاصطناعي مجاناً", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("بضغطة واحدة أفهم أي طلب بكلماتك", color = Calm.Muted, fontSize = 12.sp)
                }
                Glyph(AppIcons.CHEVRON, Calm.Amber, 20.dp)
            }
        } else {
            Text("أو اكتب أي طلب بكلماتك. لخطة قبل التنفيذ ابدأ بـ /خطة", color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.align(Alignment.TopStart).widthIn(max = 300.dp)
                .background(Calm.Surface2, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        ) { Text(text, color = Calm.Text, fontSize = 15.sp, lineHeight = 24.sp) }
    }
}

@Composable
private fun AgentReply(item: ChatItem, onOpenSetup: () -> Unit, onChoice: (String) -> Unit, onStop: () -> Unit = {}, onOpenReport: (String) -> Unit = {}) {
    val working = item.status == Status.WORKING || item.status == Status.THINKING
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Orb(32.dp, active = working)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PlanCard(item)
            if (item.steps.isNotEmpty() || working) ThinkingPanel(item)
            MarkdownText(item.text, color = statusColor(item.status))
            if (!working) com.genesis.extensions.YouTube.ids(item.text).forEach { id -> VideoCard(id) }
            if (!working) item.made.forEach { MadeCard(it, onOpenReport) }
            if (working && item.approval == null) {
                Box(
                    Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, Calm.Danger.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                        .clickable(onClick = onStop).padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { contentDescription = "إيقاف المهمة" },
                ) { Text("■ إيقاف", color = Calm.Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }
            item.approval?.let { decide ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent).clickable { decide(true) }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                    ) { Text(item.approveLabel, color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                    Box(
                        Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Surface2).clickable { decide(false) }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                    ) { Text("لا", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
            item.choices.forEach { (label, command) ->
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Surface2).clickable { onChoice(command) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text(label, color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
            if (item.offerNotificationAccess) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent)
                        .clickable { open(ctx, com.genesis.app.autoreply.AutoReply.accessSettings()) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text("تفعيل الوصول إلى الإشعارات", color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
            if (item.offerMediaAccess) {
                val askMedia = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                    if (result.values.any { it }) {
                        item.offerMediaAccess = false
                        item.retry?.let(onChoice)
                    }
                }
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent)
                        .clickable { askMedia.launch(com.genesis.app.agent.MediaFiles.permissions()) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text("السماح بالوصول إلى الصور والفيديو", color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
            if (item.offerCalendarAccess) {
                val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    if (ok) {
                        item.offerCalendarAccess = false
                        item.retry?.let(onChoice)
                    }
                }
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent)
                        .clickable { askCalendar.launch(android.Manifest.permission.READ_CALENDAR) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text("السماح بقراءة التقويم", color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
            if (item.offerSetup) {
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent).clickable(onClick = onOpenSetup)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text("الإعداد", color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

private fun statusColor(s: Status?) = when (s) {
    Status.FAILED -> Calm.Danger
    Status.NEEDS_YOU -> Calm.Amber
    else -> Calm.Text
}

