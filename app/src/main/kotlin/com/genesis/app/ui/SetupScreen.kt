package com.genesis.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.engine.Engine
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService
import com.genesis.automation.ui.WhatsAppRecipes
import kotlinx.coroutines.delay

/** One permission per screen, explained in plain Arabic. Optional steps can be skipped. */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    val total = 4
    var serviceOn by remember { mutableStateOf(GenesisAccessibilityService.instance != null) }
    LaunchedEffect(Unit) { while (true) { serviceOn = GenesisAccessibilityService.instance != null; delay(1000) } }

    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(total) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i <= step) Calm.Accent else Calm.Border, RoundedCornerShape(2.dp))) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text("الخطوة ${step + 1} من $total", color = Calm.Muted, fontSize = 13.sp)
            when (step) {
                0 -> {
                    Orb(110.dp)
                    Title("أهلاً، أنا GENESIS")
                    Body("أنفّذ أوامرك في واتساب: أرسل رسالة، أقرأ محادثة، أفتح التطبيق. أعمل على هاتفك فقط، ولا أرسل أي شيء قبل موافقتك.")
                    val wa = remember { listOf(WhatsAppRecipes.PACKAGE, WhatsAppRecipes.BUSINESS_PACKAGE).any { Engine.isInstalled(context, it) } }
                    StatusLine(wa, if (wa) "واتساب مثبّت" else "واتساب غير مثبّت على هذا الهاتف")
                }
                1 -> {
                    IconTile("A")
                    Title("اسمح لي باستخدام الشاشة")
                    Body("أحتاج «خدمة تسهيل الاستخدام» (Accessibility) لأقرأ شاشة واتساب وأضغط وأكتب بدلاً منك. أعمل فقط عندما تعطيني أمراً، ويمكنك إيقافي في أي لحظة.")
                    StatusLine(serviceOn, if (serviceOn) "مفعّلة" else "غير مفعّلة بعد")
                    if (!serviceOn) Help(
                        "كيف أفعّلها؟",
                        "1. اضغط «فتح الإعدادات».\n2. اختر «التطبيقات المثبّتة» أو «التطبيقات التي تم تنزيلها» ثم GENESIS.\n3. فعّل المفتاح ووافق.\n\nإن ظهرت رسالة «إعداد مقيّد»: اضغط «معلومات التطبيق» هنا، ثم النقاط الثلاث (⋮) أعلى الشاشة، ثم «السماح بالإعدادات المقيّدة»، ثم عد وفعّل الخدمة. هذا إجراء أمان طبيعي من أندرويد للتطبيقات المثبّتة من خارج المتجر.",
                    )
                }
                2 -> {
                    IconTile("B")
                    Title("أبقِني جاهزاً")
                    Body("بعض الهواتف (مثل شاومي وريدمي) توقف التطبيقات في الخلفية فتتعطل خدمة تسهيل الاستخدام. هذه خطوة اختيارية لكنها مهمة.")
                    Help(
                        "ماذا أفعل؟",
                        "1. اضغط «معلومات التطبيق».\n2. «توفير البطارية» ← «بلا قيود».\n3. فعّل «التشغيل التلقائي» إن وُجد.",
                    )
                }
                else -> {
                    var key by remember { mutableStateOf("") }
                    val store = remember { SecretStore(context) }
                    var saved by remember { mutableStateOf(store.has(SecretStore.CLAUDE_KEY)) }
                    IconTile("AI")
                    Title("الذكاء الاصطناعي (اختياري)")
                    Body("أفهم الأوامر الأساسية بدون إنترنت. إن أضفت مفتاح Claude الخاص بك (BYOK) سأفهم الأوامر الحرة وألخّص المحادثات. يُحفظ المفتاح مشفّراً على هاتفك فقط، ويُرسل نص الأمر أو المحادثة إلى Claude فقط عند الحاجة.")
                    if (saved) StatusLine(true, "المفتاح محفوظ")
                    Box(Modifier.fillMaxWidth().background(Calm.Surface2, RoundedCornerShape(18.dp)).padding(16.dp)) {
                        if (key.isEmpty()) Text("الصق مفتاح Claude API هنا", color = Calm.Muted, fontSize = 14.sp)
                        BasicTextField(
                            value = key, onValueChange = { key = it.trim() }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            textStyle = TextStyle(color = Calm.Text, fontSize = 14.sp),
                            cursorBrush = SolidColor(Calm.Accent),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "مفتاح Claude API" },
                        )
                    }
                    if (key.isNotBlank()) Secondary("حفظ المفتاح") { store.put(SecretStore.CLAUDE_KEY, key); key = ""; saved = true }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (step) {
                0 -> Primary("ابدأ") { step = 1 }
                1 -> {
                    if (serviceOn) Primary("التالي") { step = 2 }
                    else {
                        Primary("فتح الإعدادات") { open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        Secondary("معلومات التطبيق") { openAppInfo(context) }
                    }
                }
                2 -> {
                    Primary("معلومات التطبيق") { openAppInfo(context) }
                    Secondary("التالي") { step = 3 }
                }
                else -> Primary("انتهيت") { onDone() }
            }
            if (step > 0) Secondary("رجوع") { step -= 1 }
        }
    }
}

@Composable private fun Title(s: String) =
    Text(s, color = Calm.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 36.sp)

@Composable private fun Body(s: String) =
    Text(s, color = Calm.Muted, fontSize = 14.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)

@Composable private fun IconTile(label: String) {
    Box(Modifier.size(110.dp).background(Calm.Surface, RoundedCornerShape(34.dp)), contentAlignment = Alignment.Center) {
        Text(label, color = Calm.Accent, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable private fun StatusLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(if (ok) Calm.Online else Calm.Amber, RoundedCornerShape(5.dp)))
        Spacer(Modifier.size(8.dp))
        Text(text, color = if (ok) Calm.Text else Calm.Amber, fontSize = 14.sp)
    }
}

@Composable private fun Help(title: String, body: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Calm.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(10.dp))
        if (open) Text(body, color = Calm.Text, fontSize = 13.sp, lineHeight = 22.sp,
            modifier = Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(18.dp)).padding(16.dp))
    }
}

@Composable internal fun Primary(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(29.dp)).background(Calm.Accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Calm.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable internal fun Secondary(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, Color.Transparent, RoundedCornerShape(24.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Calm.Text.copy(alpha = 0.85f), fontSize = 14.sp) }
}

internal fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal fun openAppInfo(context: Context) =
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
