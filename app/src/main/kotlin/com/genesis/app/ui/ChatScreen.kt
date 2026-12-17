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
import androidx.compose.ui.graphics.Path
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
import com.genesis.app.agent.StepState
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
                    if (item.fromUser) UserBubble(item.text) else AgentReply(item, onOpenSetup, onChoice = { agent.submit(it) })
                }
            }
        }

        if (!agent.busy) {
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

        // Input
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth()
                .background(Calm.Surface2, RoundedCornerShape(30.dp)).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (input.isEmpty()) Text(if (agent.busy) "أعمل على طلبك…" else "ماذا تريد أن أفعل في واتساب؟", color = Calm.Muted, fontSize = 15.sp)
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    enabled = !agent.busy,
                    textStyle = TextStyle(color = Calm.Text, fontSize = 15.sp, fontFamily = Calm.Font),
                    cursorBrush = SolidColor(Calm.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(input) }),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "اكتب أمرك" },
                )
            }
            if (input.isBlank() && !agent.busy) {
                // Voice: Android's own speech recogniser (Arabic first); the words land in the box to check before sending.
                val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input = it }
                }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable {
                        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "قل أمرك")
                        runCatching { voice.launch(i) }.onFailure {
                            android.widget.Toast.makeText(ctx, "لا توجد خدمة تعرّف على الصوت في هذا الهاتف", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }.semantics { contentDescription = "أمر صوتي" },
                    contentAlignment = Alignment.Center,
                ) { MicGlyph(Calm.Text) }
            }
            val canSend = input.isNotBlank() && !agent.busy
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (canSend) Calm.Accent else Calm.Border)
                    .clickable(enabled = canSend) { send(input) }.semantics { contentDescription = "إرسال" },
                contentAlignment = Alignment.Center,
            ) { SendGlyph(if (canSend) Calm.OnAccent else Calm.Muted) }
        }
    }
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
            "اكتب أو قل أمراً لواتساب، وسأنفذه وأخبرك بالنتيجة.",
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
        ) { Text(text, color = Calm.Text, fontSize = 15.sp, lineHeight = 24.sp) }
    }
}

@Composable
private fun AgentReply(item: ChatItem, onOpenSetup: () -> Unit, onChoice: (String) -> Unit) {
    var showSteps by remember { mutableStateOf(false) }
    val working = item.status == Status.WORKING || item.status == Status.THINKING
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Orb(32.dp, active = working)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(item.text, color = statusColor(item.status), fontSize = 15.sp, lineHeight = 25.sp)
            if (item.status == Status.WORKING) {
                Box(Modifier.width(200.dp).height(3.dp).background(Calm.Border, RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(item.progress.coerceIn(0.05f, 1f)).height(3.dp).background(Calm.Accent, RoundedCornerShape(2.dp)))
                }
            }
            if (item.steps.isNotEmpty()) {
                Text(
                    if (showSteps) "إخفاء الخطوات" else "عرض الخطوات",
                    color = Calm.Accent, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showSteps = !showSteps }.padding(vertical = 8.dp),
                )
                if (showSteps) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.steps.forEach { s ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val c = when (s.state) {
                                    StepState.DONE -> Calm.Accent
                                    StepState.RUNNING -> Calm.Amber
                                    StepState.FAILED -> Calm.Stop
                                    StepState.PENDING -> Calm.Border
                                }
                                Box(Modifier.size(10.dp).background(c, CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Text(s.label, color = if (s.state == StepState.PENDING) Calm.Muted else Calm.Text, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            item.approval?.let { decide ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(22.dp)).background(Calm.Accent).clickable { decide(true) }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                    ) { Text("نعم، أرسل", color = Calm.OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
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
