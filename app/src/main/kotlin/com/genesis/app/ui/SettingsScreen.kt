package com.genesis.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.BuildConfig
import com.genesis.app.engine.Engine
import com.genesis.app.security.SecretStore
import com.genesis.app.service.GenesisAccessibilityService

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    var provider by remember { mutableStateOf(AiProvider.active(store)) }
    val serviceOn = GenesisAccessibilityService.instance != null

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الإعدادات", color = Calm.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Row2("خدمة تسهيل الاستخدام", if (serviceOn) "مفعّلة" else "غير مفعّلة", "الإعداد") { onOpenSetup() }
        Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("الذكاء الاصطناعي", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(provider?.let { "${it.label}: المفتاح محفوظ ومشفّر على الهاتف" } ?: "غير مضاف (الأوامر الأساسية تعمل بدونه)", color = Calm.Muted, fontSize = 13.sp)
            AiKeySection(onChanged = { provider = AiProvider.active(store) })
        }
        Row2("تقرير الأداء", "${Engine.history.size} مهمة. بلا نصوص رسائل، للنتائج والخطوات فقط", "مشاركة") {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "GENESIS report")
                .putExtra(Intent.EXTRA_TEXT, Engine.exportJson(context))
            open(context, Intent.createChooser(send, "مشاركة التقرير"))
        }
        Text("الإصدار ${BuildConfig.VERSION_NAME}", color = Calm.Muted, fontSize = 12.sp)
        Secondary("رجوع", onBack)
    }
}

@Composable
private fun Row2(title: String, value: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Calm.Surface, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(value, color = Calm.Muted, fontSize = 13.sp)
        Text(action, color = Calm.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(vertical = 8.dp))
    }
}
