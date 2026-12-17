package com.genesis.app.ui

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
import androidx.compose.animation.togetherWith
import com.genesis.app.agent.Agent
import com.genesis.app.agent.ChatItem
import com.genesis.app.agent.Status
import com.genesis.app.service.GenesisAccessibilityService
import kotlinx.coroutines.delay
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

private val SUGGESTIONS = listOf(
    "ماذا فاتني؟",
    "أرسل لأحمد: سأتأخر ربع ساعة",
    "بعد ساعة أرسل لأحمد: وصلت",
    "رد على أحمد لمدة ساعة",
    "اقترح رد على أحمد",
    "اختصار: أبوي = اسم أبوك في واتساب",
)

@Composable
fun ChatScreen(agent: Agent, onOpenSettings: () -> Unit, onOpenSetup: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var serviceOn by remember { mutableStateOf(GenesisAccessibilityService.instance != null) }
    LaunchedEffect(Unit) { while (true) { serviceOn = GenesisAccessibilityService.instance != null; delay(1500) } }
    val listState = rememberLazyListState()
    LaunchedEffect(agent.items.size) { if (agent.items.isNotEmpty()) listState.animateScrollToItem(agent.items.size - 1) }

    fun send(text: String) {
        if (text.isBlank() || agent.busy) return
        agent.submit(text)
        input = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Header
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("GENESIS", color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(8.dp).background(if (serviceOn) Calm.Online else Calm.Danger, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(if (serviceOn) "واتساب" else "غير مفعّل", color = Calm.Muted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onOpenSettings).semantics { contentDescription = "الإعدادات" },
                contentAlignment = Alignment.Center,
            ) { MenuGlyph() }
        }

        UpdateBanner(onOpen = onOpenSettings)

        if (agent.items.isEmpty()) {
            EmptyState(Modifier.weight(1f))
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(agent.items, key = { it.id }) { item ->
                    Box(Modifier.animateItem(fadeInSpec = androidx.compose.animation.core.tween(260), placementSpec = androidx.compose.animation.core.spring(stiffness = 500f))) {
                        if (item.fromUser) UserBubble(item.text) else AgentReply(item, onOpenSetup, onChoice = { agent.submit(it) }, onStop = { agent.stop() })
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = !agent.busy,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
        ) {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(SUGGESTIONS) { s ->
                    Box(
                        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, Calm.Border, RoundedCornerShape(20.dp))
                            .clickable { input = s }.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) { Text(s, color = Calm.Text.copy(alpha = 0.85f), fontSize = 12.sp) }
                }
            }
        }

        // Input: one rounded field; the mic records right here (words appear in the box as you speak).
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val voice = remember { VoiceInput(ctx.applicationContext) }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.stop() } }
        fun listen() = voice.start(input) { input = it }
        val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) listen() else android.widget.Toast.makeText(ctx, "بدون إذن الميكروفون لا أستطيع سماعك", android.widget.Toast.LENGTH_LONG).show()
        }
        // Phones without an on-device speech service: fall back to Android's own voice screen.
        val voiceScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input = it }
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
        voice.error?.let { err ->
            Text(err, color = Calm.Amber, fontSize = 12.sp, modifier = Modifier.padding(start = 26.dp, end = 26.dp, bottom = 6.dp))
        }
        val focused = voice.listening
        val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { agent.attach(it) } }
        agent.attachment?.let { file ->
            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                    .background(Calm.Surface2).border(1.dp, Calm.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (file.isImage) AppIcons.IMAGE else AppIcons.CLIP, Calm.Accent, 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(file.name, color = Calm.Text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(28.dp).clip(CircleShape).clickable { agent.clearAttachment() }.semantics { contentDescription = "إزالة المرفق" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(AppIcons.CLOSE, Calm.Muted, 16.dp) }
            }
            if (input.isEmpty()) Text("اكتب لمن أرسله، مثلاً: أرسلها لأحمد: تفضل", color = Calm.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 6.dp))
        }
        val borderColor by androidx.compose.animation.animateColorAsState(
            if (focused) Calm.Accent.copy(alpha = 0.75f) else Calm.Border, label = "inputBorder")
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = 2.dp).fillMaxWidth()
                .background(Calm.Surface2, RoundedCornerShape(30.dp))
                .border(1.dp, borderColor, RoundedCornerShape(30.dp))
                .padding(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!agent.busy) RoundIcon("إرفاق صورة أو ملف", onClick = { pickFile.launch(arrayOf("*/*")) }) {
                Glyph(AppIcons.CLIP, Calm.Muted, 21.dp)
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) Text(
                    when { agent.busy -> "أعمل على طلبك…"; voice.listening -> "أستمع… تكلّم الآن"; else -> "اكتب أمرك أو تكلّم…" },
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
            // One button at the end: the microphone while the box is empty, send once there is text.
            androidx.compose.animation.AnimatedContent(
                targetState = canSend,
                transitionSpec = {
                    (androidx.compose.animation.scaleIn(initialScale = 0.6f) + androidx.compose.animation.fadeIn()) togetherWith
                        (androidx.compose.animation.scaleOut(targetScale = 0.6f) + androidx.compose.animation.fadeOut())
                },
                label = "sendOrMic",
            ) { sendMode ->
                if (sendMode) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Calm.Accent)
                            .clickable { voice.stop(); send(input) }.semantics { contentDescription = "إرسال" },
                        contentAlignment = Alignment.Center,
                    ) { SendGlyph(Calm.OnAccent) }
                } else if (!agent.busy) {
                    val ring by androidx.compose.animation.core.animateFloatAsState(if (voice.listening) 1f + voice.level * 0.35f else 1f, label = "mic")
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        if (voice.listening) Box(Modifier.size(48.dp).scale(ring).clip(CircleShape).background(Calm.Accent.copy(alpha = 0.22f)))
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(if (voice.listening) Calm.Accent else Calm.Surface)
                                .clickable { micPressed() }
                                .semantics { contentDescription = if (voice.listening) "إيقاف التسجيل" else "تسجيل صوتي" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (voice.listening) Box(Modifier.size(12.dp).background(Calm.OnAccent, RoundedCornerShape(3.dp)))
                            else MicGlyph(Calm.Text)
                        }
                    }
                } else {
                    Box(Modifier.size(48.dp))
                }
            }
        }
    }
}

/** A round, quiet icon button with a soft press. */
@Composable
private fun RoundIcon(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).pressClick(label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun MicGlyph(color: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
        val w = size.width; val h = size.height
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.34f, h * 0.06f),
            size = androidx.compose.ui.geometry.Size(w * 0.32f, h * 0.52f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.16f), style = stroke)
        drawArc(color, 0f, 180f, false, topLeft = androidx.compose.ui.geometry.Offset(w * 0.2f, h * 0.3f),
            size = androidx.compose.ui.geometry.Size(w * 0.6f, h * 0.45f), style = stroke)
        drawLine(color, androidx.compose.ui.geometry.Offset(w / 2, h * 0.75f), androidx.compose.ui.geometry.Offset(w / 2, h * 0.94f), strokeWidth = w * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
private fun EmptyState(modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Orb(96.dp)
        Spacer(Modifier.height(26.dp))
        Text("ماذا تريد أن أفعل؟", color = Calm.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
        Text(
            "اكتب أو قل ما تريد: رسائل واتساب، ملخص ما فاتك، مهام GitHub والمزيد. وللخطة قبل التنفيذ ابدأ بـ /خطة",
            color = Calm.Muted, fontSize = 14.sp, lineHeight = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.align(Alignment.TopStart).widthIn(max = 300.dp)
                .background(Calm.Surface2, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        ) { DirectedText(text, color = Calm.Text, fontSize = 15.sp, lineHeight = 24.sp) }
    }
}

@Composable
private fun AgentReply(item: ChatItem, onOpenSetup: () -> Unit, onChoice: (String) -> Unit, onStop: () -> Unit = {}) {
    val working = item.status == Status.WORKING || item.status == Status.THINKING
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Orb(32.dp, active = working)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (item.steps.isNotEmpty() || working) ThinkingPanel(item)
            if (working) Text(item.text, color = Calm.Muted, fontSize = 15.sp, lineHeight = 25.sp)
            else androidx.compose.foundation.text.selection.SelectionContainer {
                RichMessage(item.text, color = statusColor(item.status))
            }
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

@Composable
private fun SendGlyph(color: androidx.compose.ui.graphics.Color) {
    // An arrow pointing in the reading direction's "forward" (left in Arabic).
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val dir = if (rtl) -1f else 1f
        val cx = w / 2
        val p = Path().apply {
            moveTo(cx - dir * w * 0.35f, h / 2); lineTo(cx + dir * w * 0.35f, h / 2)
            moveTo(cx + dir * w * 0.05f, h * 0.2f); lineTo(cx + dir * w * 0.35f, h / 2); lineTo(cx + dir * w * 0.05f, h * 0.8f)
        }
        drawPath(p, color, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round))
    }
}

@Composable
private fun MenuGlyph() {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.width
        listOf(0.3f, 0.5f, 0.7f).forEachIndexed { i, y ->
            drawLine(Calm.Muted, start = androidx.compose.ui.geometry.Offset(w * 0.15f, size.height * y),
                end = androidx.compose.ui.geometry.Offset(if (i == 2) w * 0.6f else w * 0.85f, size.height * y),
                strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        }
    }
}
