package com.genesis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.BuildConfig
import com.genesis.app.update.Updater
import kotlinx.coroutines.launch

/** The "updates" part of Settings: current version, check now, download + verify + install. */
@Composable
fun UpdatePanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = Updater.available
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("التحديثات", color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("نسختك: \u2066${BuildConfig.VERSION_NAME}\u2069", color = Calm.Muted, fontSize = 13.sp)
        val status = when (Updater.phase) {
            Updater.Phase.IDLE -> null
            Updater.Phase.CHECKING -> "أتحقق من وجود نسخة جديدة…"
            Updater.Phase.UP_TO_DATE -> "لديك أحدث نسخة ✓"
            Updater.Phase.AVAILABLE -> "نسخة جديدة متاحة: ${info?.versionName}" + (info?.notes?.let(::cleanNotes)?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
            Updater.Phase.DOWNLOADING -> "أنزّل التحديث… ${(Updater.progress * 100).toInt()}٪"
            Updater.Phase.VERIFYING -> "أتحقق من سلامة الملف…"
            Updater.Phase.INSTALLING -> "اضغط «تثبيت» في نافذة Android لإكمال التحديث."
            Updater.Phase.FAILED -> null
        }
        status?.let { Text(it, color = if (Updater.phase == Updater.Phase.AVAILABLE) Calm.Accent else Calm.Text, fontSize = 13.sp, lineHeight = 20.sp) }
        if (Updater.phase == Updater.Phase.DOWNLOADING) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Calm.Surface2)) {
                Box(Modifier.fillMaxWidth(Updater.progress.coerceIn(0.02f, 1f)).height(6.dp).background(Calm.Accent))
            }
        }
        Updater.message?.let { Text(it, color = Calm.Amber, fontSize = 13.sp, lineHeight = 20.sp) }
        val busy = Updater.phase in setOf(Updater.Phase.CHECKING, Updater.Phase.DOWNLOADING, Updater.Phase.VERIFYING)
        Row {
            if (info != null && !busy) {
                Action("تحديث الآن", primary = true) {
                    if (!Updater.canInstall(context)) {
                        Updater.message = "اسمح لـ GENESIS بتثبيت التحديثات من الشاشة التي فتحتها، ثم ارجع واضغط «تحديث الآن»."
                        open(context, Updater.installPermissionScreen(context))
                    } else scope.launch { Updater.downloadAndInstall(context.applicationContext) }
                }
                Spacer(Modifier.width(8.dp))
            }
            if (!busy) Action("تحقق الآن") { scope.launch { Updater.check(context.applicationContext, force = true) } }
        }
    }
}

/** A slim banner at the top of the chat when a newer version is out. */
@Composable
fun UpdateBanner(onOpen: () -> Unit) {
    val info = Updater.available ?: return
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Calm.Accent.copy(alpha = 0.12f)).border(1.dp, Calm.Accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("نسخة جديدة ${info.versionName} متاحة", color = Calm.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("تحديث", color = Calm.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Action(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp))
            .background(if (primary) Calm.Accent else Calm.Surface2)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text(label, color = if (primary) Calm.OnAccent else Calm.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

/** "Merge pull request #18: 0.32.1 + 0.33.0" is git's wording, not news for the person: keep only what changed. */
internal fun cleanNotes(raw: String): String = raw.trim()
    .replace(Regex("^Merge pull request #\\d+(?: from \\S+)?:?\\s*"), "")
    .replace(Regex("^Merge branch \\S+( into \\S+)?:?\\s*"), "")
    .trim()
