package com.genesis.app.ui

import android.widget.FrameLayout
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.genesis.app.agent.Agent
import com.genesis.app.web.WebSession

/**
 * The web operator at work: the real page, what it is doing now, and a stop button. The page takes no touches while
 * the agent works, so nobody presses by mistake; when the agent hands over (sign in), it does.
 * Minimised, it only slides away: the page stays alive, and a pill in the chat brings it back.
 */
@Composable
internal fun BrowserPanel(agent: Agent) {
    val view = WebSession.view ?: return
    val ask = WebSession.ask
    val hidden = WebSession.minimised
    androidx.activity.compose.BackHandler(enabled = !hidden) { WebSession.minimised = true }
    Column(
        Modifier.fillMaxSize().graphicsLayer { translationX = if (hidden) size.width * 2 else 0f }
            .background(Calm.Bg).pointerInput(Unit) { }.imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Orb(26.dp, active = ask == null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(WebSession.title.ifBlank { "متصفح GENESIS" }, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(host(WebSession.url), color = Calm.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(textDirection = TextDirection.Ltr, fontFamily = Calm.Font))
            }
            HeaderButton(AppIcons.CHATS, "رجوع للدردشة مع استمرار العمل") { WebSession.minimised = true }
            Box(
                Modifier.padding(4.dp).size(40.dp).clip(CircleShape).background(Calm.Danger.copy(alpha = 0.16f)).clickable { agent.stop() }
                    .semantics { contentDescription = "إيقاف المهمة" },
                contentAlignment = Alignment.Center,
            ) { Glyph(AppIcons.STOP, Calm.Danger, 18.dp) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().border(1.dp, if (ask?.handOff == true) Calm.Amber else Calm.Border)) {
            key(view) {
                AndroidView(factory = { FrameLayout(it) }, modifier = Modifier.fillMaxSize(),
                    update = { WebSession.attach(it) }, onRelease = { WebSession.detach(it) })
            }
            if (ask?.handOff != true) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        }
        if (ask == null) {
            Row(Modifier.fillMaxWidth().background(Calm.Surface).padding(horizontal = 18.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically) {
                Spinner(16.dp)
                Spacer(Modifier.width(12.dp))
                Text(WebSession.step, color = Calm.Text, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Column(Modifier.fillMaxWidth().background(Calm.Surface).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GIconTile(if (ask.handOff) AppIcons.WEB else AppIcons.SHIELD, Calm.Amber, size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(if (ask.handOff) "دورك الآن في الصفحة" else "أحتاج موافقتك", color = Calm.Amber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
                    Text(ask.text, color = Calm.Text, fontSize = 15.sp, lineHeight = 23.sp)
                    if (ask.handOff) Text("ما تكتبه هنا يذهب للموقع نفسه، ولا يراه الذكاء الاصطناعي في هذه الخطوة. اضغط «تم» بعد أن تنتهي.",
                        color = Calm.Muted, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(if (ask.handOff) "تم، أكمل" else "نعم، نفّذ", filled = true) { ask.answer.complete(true) }
                    PillButton(if (ask.handOff) "إلغاء" else "لا", filled = false) { ask.answer.complete(false) }
                }
            }
        }
    }
}

/** In the chat while the browser works out of sight. */
@Composable
internal fun BrowserPill(modifier: Modifier = Modifier) {
    if (WebSession.view == null || !WebSession.minimised) return
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Accent.copy(alpha = 0.12f))
            .border(1.dp, Calm.Accent.copy(alpha = 0.4f), RoundedCornerShape(18.dp)).clickable { WebSession.minimised = false }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(AppIcons.WEB, Calm.Accent, 20.dp)
        Spacer(Modifier.width(10.dp))
        Text("شاهد المتصفح: " + host(WebSession.url), color = Calm.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun PillButton(text: String, filled: Boolean, onClick: () -> Unit) =
    GButton(text, kind = if (filled) GKind.PRIMARY else GKind.OUTLINE, onClick = onClick)

private fun host(url: String) = url.substringAfter("://").substringBefore('/').removePrefix("www.").ifEmpty { "…" }
