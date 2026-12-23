package com.genesis.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.agent.Library
import com.genesis.app.agent.MadeItem
import com.genesis.app.agent.MiniApp
import com.genesis.app.agent.SavedReport
import com.genesis.app.miniapp.MiniAppActivity
import com.genesis.app.miniapp.MiniAppShortcut
import com.genesis.extensions.ArabicCount
import com.genesis.extensions.DeepResearch
import com.genesis.extensions.Markdown
import com.genesis.extensions.MarkdownHtml

internal fun openApp(c: Context, id: String) = c.startActivity(MiniAppActivity.intent(c, id))

/** «مكتبتي»: the small apps and the reports the agent made, to open, share, undo or delete. */
@Composable
internal fun LibraryScreen(onBack: () -> Unit, onOpenReport: (String) -> Unit, onAsk: (String) -> Unit) {
    val context = LocalContext.current
    val apps = remember(Library.version) { Library.apps(context) }
    val reports = remember(Library.version) { Library.reports(context) }
    var delete by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    LazyColumn(Modifier.fillMaxSize().background(Calm.Bg), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenHeader("مكتبتي", "محفوظة على هاتفك فقط", onBack = onBack) }
        item { SectionTitle("تطبيقاتي المصغّرة", if (apps.isEmpty()) null else "تعمل بلا إنترنت. للتعديل اضغط «عدّل» واكتب ما تريد") }
        if (apps.isEmpty()) item {
            EmptyCard("اطلب أي تطبيق صغير بكلماتك وأكتبه لك في دقيقة أو اثنتين: سجل ديون، مصاريف، قائمة مشتريات، اختبار لأولادك…", "اعمل لي تطبيقاً") { onAsk("اعمل لي تطبيقاً ") }
        }
        items(apps, key = { it.id }) { app -> AppRow(app, onAsk) { delete = "«${app.name}» وكل ما سجّلته فيه" to { Library.deleteApp(context, app) } } }
        item { SectionTitle("تقارير البحث") }
        if (reports.isEmpty()) item {
            EmptyCard("اطلب بحثاً عميقاً في أي موضوع: أقرأ مواقع كثيرة وأكتب لك تقريراً بمصادره، تشاركه أو تحفظه PDF.", "ابحث بعمق") { onAsk("ابحث بحثاً عميقاً عن ") }
        }
        items(reports, key = { it.id }) { r -> ReportRow(r, { onOpenReport(r.id) }) { delete = "التقرير «${r.title}»" to { Library.deleteReport(context, r.id) } } }
        item { Spacer(Modifier.height(20.dp)) }
    }

    delete?.let { (what, run) ->
        AlertDialog(
            onDismissRequest = { delete = null }, containerColor = Calm.Surface,
            title = { Text("أحذفه نهائياً؟", color = Calm.Text) },
            text = { Text("$what يُحذف من هاتفك ولا يمكن استرجاعه.", color = Calm.Muted, lineHeight = 22.sp) },
            confirmButton = { TextAction("احذف", Calm.Danger) { run(); delete = null } },
            dismissButton = { TextAction("إلغاء", Calm.Muted) { delete = null } },
        )
    }
}

@Composable
private fun AppRow(app: MiniApp, onAsk: (String) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Calm.Surface).border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))) {
        Row(Modifier.fillMaxWidth().clickable { openApp(context, app.id) }.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppBadge(app.icon, app.name, Color(MiniAppShortcut.color(app)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(app.name, color = Calm.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.idea.ifBlank { "تطبيق مصغّر" }, color = Calm.Muted, fontSize = 12.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HeaderButton(AppIcons.TRASH, "حذف «${app.name}»", onDelete)
        }
        Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GButton("افتح", kind = GKind.TONAL, icon = AppIcons.APPS) { openApp(context, app.id) }
            GButton("عدّل", kind = GKind.OUTLINE) { onAsk("عدّل تطبيق «${app.name}»: ") }
        }
        // Less used actions stay quiet, each on its own line so nothing is squeezed on a small phone.
        Row(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
            TextAction("على الشاشة الرئيسية", Calm.Muted) {
                if (!MiniAppShortcut.add(context, app)) toast(context, "شاشة هاتفك الرئيسية لا تقبل إضافة أزرار")
                else if (android.os.Build.MANUFACTURER.equals("xiaomi", true)) toast(context, "إن لم يظهر الزر: معلومات التطبيق ← أذونات أخرى ← اسمح باختصارات الشاشة الرئيسية")
            }
            if (app.previous != null) TextAction("تراجع عن آخر تعديل", Calm.Amber) {
                if (Library.save(context, app.copy(html = app.previous, previous = null))) toast(context, "رجع «${app.name}» إلى ما قبل آخر تعديل")
            }
        }
    }
}

@Composable
private fun ReportRow(r: SavedReport, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Calm.Surface).border(1.dp, Calm.Border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(AppIcons.SEARCH, Color(0xFF7FB2F0))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 22.sp, overflow = TextOverflow.Ellipsis)
            Text(reportLine(r), color = Calm.Muted, fontSize = 12.sp)
        }
        HeaderButton(AppIcons.TRASH, "حذف «${r.title}»", onDelete)
    }
}

/** One report, to read, share as text, or save as PDF through Android's own print screen. */
@Composable
internal fun ReportScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val report = remember(id) { Library.report(context, id) }
    Column(Modifier.fillMaxSize().background(Calm.Bg).padding(horizontal = 18.dp, vertical = 14.dp)) {
        ScreenHeader("تقرير", report?.let(::reportLine), onBack = onBack)
        if (report == null) { Text("هذا التقرير محذوف من مكتبتك.", color = Calm.Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 20.dp)); return@Column }
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GButton("حفظ PDF", kind = GKind.PRIMARY, icon = AppIcons.DOWNLOAD) { print(context, report) }
            GButton("مشاركة", kind = GKind.OUTLINE, icon = AppIcons.SHARE) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, report.title).putExtra(Intent.EXTRA_TEXT, shareText(report))
                context.startActivity(Intent.createChooser(send, "مشاركة التقرير"))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Calm.Border.copy(alpha = 0.6f)))
        SelectionContainer(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 30.dp)) { MarkdownText(report.markdown, Calm.Text) }
        }
    }
}

/** The report as plain words, with the sources' real links written out. */
private fun shareText(r: SavedReport): String {
    val body = Markdown.plain(r.markdown.substringBefore("\n## المصادر"))
    val links = Regex("(?m)^(\\d+)\\. \\[(.+?)]\\((https?://\\S+)\\)$").findAll(r.markdown.substringAfter("\n## المصادر", "")).joinToString("\n") { "[${it.groupValues[1]}] ${it.groupValues[2]}\n${it.groupValues[3]}" }
    return (body + "\n\nالمصادر:\n" + links).take(90_000)
}

/** Kept until Android has taken the page: a collected WebView prints nothing. */
@SuppressLint("StaticFieldLeak")
private var printing: WebView? = null

private fun print(context: Context, r: SavedReport) {
    val activity = context as? Activity ?: return
    val v = runCatching { WebView(activity) }.getOrNull() ?: return toast(context, "حدّث «Android System WebView» من المتجر ثم أعد المحاولة")
    printing = v
    v.settings.javaScriptEnabled = false
    v.settings.blockNetworkLoads = true
    v.webViewClient = object : WebViewClient() {
        override fun onPageFinished(w: WebView, url: String?) {
            if (printing !== w || activity.isFinishing) return
            val name = r.title.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").take(60)
            runCatching { activity.getSystemService(PrintManager::class.java).print(name, w.createPrintDocumentAdapter(name), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()) }
                .onFailure { toast(context, "هذا الهاتف لا يدعم الطباعة إلى PDF. استعمل «مشاركة».") }
        }
    }
    v.loadDataWithBaseURL(null, MarkdownHtml.page(r.title, r.markdown), "text/html", "utf-8", null)
}

/** The card under an answer that opens what it made. */
@Composable
internal fun MadeCard(item: MadeItem, onOpenReport: (String) -> Unit) {
    val context = LocalContext.current
    val app = item.kind == MadeItem.APP
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Surface2).border(1.dp, Calm.Accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable { if (app) openApp(context, item.id) else onOpenReport(item.id) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app) AppBadge(item.icon, item.title, Calm.OrbEdge) else IconBadge(AppIcons.SEARCH, Color(0xFF7FB2F0))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Calm.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
            Text(if (app) "افتح التطبيق" else "اقرأ التقرير كاملاً", color = Calm.Accent, fontSize = 13.sp)
        }
    }
}

@Composable
private fun AppBadge(icon: String, name: String, color: Color) = Box(Modifier.size(46.dp).background(color, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
    Text(icon.ifBlank { name.take(1) }, color = Calm.Text, fontSize = 22.sp)
}

@Composable
private fun IconBadge(icon: String, color: Color) = Box(Modifier.size(46.dp).background(color.copy(alpha = 0.14f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Glyph(icon, color, 22.dp) }

@Composable
private fun EmptyCard(text: String, action: String, onClick: () -> Unit) {
    GCard(spacing = 14.dp) {
        Text(text, color = Calm.Muted, fontSize = 14.sp, lineHeight = 22.sp)
        GButton(action, kind = GKind.TONAL, icon = AppIcons.SPARKLES, onClick = onClick)
    }
}

@Composable
private fun TextAction(text: String, color: Color, onClick: () -> Unit) =
    Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp))

private fun reportLine(r: SavedReport) = ArabicCount.of(r.sources, DeepResearch.SOURCE) + " · " +
    java.text.SimpleDateFormat("d MMM", java.util.Locale.forLanguageTag("ar")).format(java.util.Date(r.at))

private fun toast(c: Context, t: String) = Toast.makeText(c, t, Toast.LENGTH_LONG).show()
