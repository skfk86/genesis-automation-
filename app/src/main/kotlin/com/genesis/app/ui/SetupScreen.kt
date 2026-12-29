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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    val keys = remember { SecretStore(context) }
    var aiReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            serviceOn = GenesisAccessibilityService.instance != null
            aiReady = AiProvider.chain(keys, context).isNotEmpty()
            delay(1000)
        }
    }

    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(total) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i <= step) Calm.Accent else Calm.Border, RoundedCornerShape(2.dp))) }
        }
        // The step sits in the middle of the free space (no big gap above the buttons) and still scrolls when long.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val viewport = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = viewport).padding(top = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            Text("الخطوة ${step + 1} من $total", color = Calm.Muted, fontSize = 13.sp)
            when (step) {
                0 -> {
                    Orb(110.dp)
                    Title("أهلاً، أنا GENESIS")
                    Body("وكيلك الذكي على الهاتف: أجاوب أسئلتك، أبحث في الويب، أضبط منبهات ومواعيد، وأنفّذ أوامرك داخل التطبيقات مثل واتساب وMessenger وGmail. أعمل على هاتفك فقط، ولا أرسل أي شيء قبل موافقتك.")
                    val wa = remember { listOf(WhatsAppRecipes.PACKAGE, WhatsAppRecipes.BUSINESS_PACKAGE).any { Engine.isInstalled(context, it) } }
                    if (wa) StatusLine(true, "واتساب مثبّت ومستعد للتكامل")
                }
                1 -> {
                    IconTile(AppIcons.SHIELD)
                    Title("اسمح لي باستخدام الشاشة (اختياري)")
                    Body("أحتاج «خدمة تسهيل الاستخدام» (Accessibility) فقط لأقرأ شاشة التطبيقات (مثل واتساب وMessenger وGmail) وأضغط وأكتب بدلاً منك. بقية الميزات تعمل بدونها. أعمل فقط عندما تعطيني أمراً، ويمكنك إيقافي في أي لحظة.")
                    StatusLine(serviceOn, if (serviceOn) "مفعّلة" else "غير مفعّلة بعد")
                    if (!serviceOn) {
                        Help(
                            "كيف أفعّلها؟",
                            "1. اضغط «فتح الإعدادات».\n2. اختر «التطبيقات المثبّتة» أو «التطبيقات التي تم تنزيلها» ثم GENESIS.\n3. فعّل المفتاح ووافق.",
                        )
                        // Android 13+ greys out accessibility for apps installed from a file. Show the fix up front.
                        Column(
                            Modifier.fillMaxWidth().background(Calm.Amber.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                                .border(1.dp, Calm.Amber.copy(alpha = 0.35f), RoundedCornerShape(18.dp)).padding(16.dp),
                        ) {
                            Text("ظهرت لك «إعداد مقيّد» أو «يتحكم في إعدادات محظورة»؟", color = Calm.Amber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "هذا أمان طبيعي من أندرويد لأي تطبيق مثبّت من ملف، وليس خطأ في GENESIS. تحتاجه مرة واحدة فقط:\n" +
                                    "1. اضغط «السماح بالإعدادات المقيّدة» بالأسفل (تفتح معلومات التطبيق).\n" +
                                    "2. اضغط النقاط الثلاث (⋮) أعلى الشاشة، ثم «السماح بالإعدادات المقيّدة» وأكّد ببصمتك أو رمزك.\n" +
                                    "3. ارجع هنا واضغط «فتح الإعدادات» وفعّل GENESIS.\n" +
                                    "إن لم تظهر النقاط الثلاث: حاول تفعيل الخدمة مرة أولاً (تظهر الرسالة)، ثم ارجع لمعلومات التطبيق.\n" +
                                    "التحديثات من داخل التطبيق لن تطلب هذا مرة أخرى.",
                                color = Calm.Text, fontSize = 13.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
                2 -> {
                    IconTile(AppIcons.BATTERY)
                    Title("أبقِني جاهزاً")
                    Body("بعض الهواتف (مثل شاومي وريدمي) توقف التطبيقات في الخلفية فتتعطل خدمة تسهيل الاستخدام. هذه خطوة اختيارية لكنها مهمة.")
                    Help(
                        "ماذا أفعل؟",
                        "1. اضغط «معلومات التطبيق».\n2. «توفير البطارية» ← «بلا قيود».\n3. فعّل «التشغيل التلقائي» إن وُجد.",
                    )
                }
                else -> {
                    IconTile(AppIcons.SPARKLES)
                    Title("الذكاء الاصطناعي (اختياري)")
                    Body("فعّله لأفهم أي طلب بكلماتك وألخّص وأبحث. مجاني، ومفتاحه يُحفظ مشفّراً على هاتفك فقط.")
                    AiKeySection(compact = true)
                }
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
                        Secondary("السماح بالإعدادات المقيّدة") { openAppInfo(context) }
                        TextAction("تخطّي الآن (يمكنك تفعيلها لاحقاً)") { step = 2 }
                    }
                }
                2 -> {
                    Primary("معلومات التطبيق") { openAppInfo(context) }
                    Secondary("التالي") { step = 3 }
                }
                // The finish button is the main action only once the AI is on; before that, skipping is a quiet choice.
                else -> if (aiReady) Primary("انتهيت") { onDone() } else Secondary("لاحقاً، أكمل بدونه") { onDone() }
            }
            if (step > 0) TextAction("رجوع") { step -= 1 }
        }
    }
}

@Composable private fun Title(s: String) =
    Text(s, color = Calm.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 36.sp)

@Composable private fun Body(s: String) =
    Text(s, color = Calm.Muted, fontSize = 14.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)

@Composable private fun IconTile(icon: String) {
    Box(
        Modifier.size(104.dp).background(Calm.Accent.copy(alpha = 0.10f), RoundedCornerShape(32.dp))
            .border(1.dp, Calm.Accent.copy(alpha = 0.25f), RoundedCornerShape(32.dp)),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, Calm.Accent, 46.dp) }
}

@Composable private fun StatusLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(if (ok) Calm.Online else Calm.Amber, RoundedCornerShape(5.dp)))
        Spacer(Modifier.size(8.dp))
        Text(text, color = if (ok) Calm.Text else Calm.Amber, fontSize = 14.sp)
    }
}

@Composable private fun Help(title: String, body: String, startOpen: Boolean = false) {
    var open by remember { mutableStateOf(startOpen) }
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

/** A real (outlined) button, for the second choice on a screen. */
@Composable internal fun Secondary(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).border(1.dp, Calm.Border, RoundedCornerShape(25.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
}

/** A quiet text action, such as going back a step. */
@Composable private fun TextAction(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Calm.Muted, fontSize = 14.sp) }
}

internal fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal fun openAppInfo(context: Context) =
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
