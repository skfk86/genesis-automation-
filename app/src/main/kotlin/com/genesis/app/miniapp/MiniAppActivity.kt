package com.genesis.app.miniapp

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.genesis.app.agent.Library
import com.genesis.app.agent.MiniApp
import com.genesis.app.ui.Calm
import com.genesis.app.ui.CalmTheme
import com.genesis.app.ui.ScreenHeader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream

/** Shows one small app. It has no bridge to GENESIS or to the phone: it can only draw, compute and keep its own data. */
class MiniAppActivity : ComponentActivity() {
    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = intent.getStringExtra(ID)?.let { Library.app(this, it) }
        if (app == null) {
            Toast.makeText(this, "هذا التطبيق محذوف من مكتبتك", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val view = runCatching { MiniAppBox.create(this) }.getOrNull()
        if (view == null) {
            Toast.makeText(this, "حدّث «Android System WebView» من المتجر ثم أعد المحاولة", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        web = view
        view.webChromeClient = Dialogs(this, app.name)
        MiniAppBox.load(view, app.html, app.origin)
        // The app is always dark, so the clock and battery are drawn light even when the phone is in light mode.
        val bar = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        setContent {
            CalmTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(Modifier.fillMaxSize().background(Calm.Bg).safeDrawingPadding().imePadding()) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                            ScreenHeader(listOf(app.icon, app.name).filter { it.isNotBlank() }.joinToString(" "), "يعمل بلا إنترنت · بياناته على هاتفك فقط", onBack = { finish() })
                        }
                        AndroidView(factory = { c ->
                            FrameLayout(c).apply {
                                (view.parent as? ViewGroup)?.removeView(view)
                                addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                            }
                        }, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    /** alert, confirm and prompt in Arabic, without the browser's "the page at … says". */
    private class Dialogs(private val a: ComponentActivity, private val name: String) : WebChromeClient() {
        private fun ask(m: String?, yes: () -> Unit, no: (() -> Unit)?, field: EditText? = null): Boolean {
            if (a.isFinishing) { no?.invoke() ?: yes(); return true }
            AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert).setTitle(name).setMessage(m.orEmpty().take(600)).setView(field)
                .setPositiveButton(if (no == null) "حسناً" else "نعم") { _, _ -> yes() }
                .apply { if (no != null) setNegativeButton("إلغاء") { _, _ -> no() } }
                .setOnCancelListener { no?.invoke() ?: yes() }.show()
            return true
        }
        override fun onJsAlert(v: WebView, u: String?, m: String?, r: JsResult) = ask(m, { r.confirm() }, null)
        override fun onJsConfirm(v: WebView, u: String?, m: String?, r: JsResult) = ask(m, { r.confirm() }, { r.cancel() })
        override fun onJsPrompt(v: WebView, u: String?, m: String?, d: String?, r: JsPromptResult): Boolean {
            val field = EditText(a).apply { setText(d.orEmpty()) }
            return ask(m, { r.confirm(field.text.toString()) }, { r.cancel() }, field)
        }
        override fun onPermissionRequest(r: PermissionRequest) = r.deny()
    }

    companion object {
        private const val ID = "id"
        fun intent(c: Context, id: String): Intent = Intent(c, MiniAppActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("genesis-app:$id")).putExtra(ID, id)
    }
}

/** The closed box small apps run in: no network, no files, no other pages. */
internal object MiniAppBox {
    @SuppressLint("SetJavaScriptEnabled")
    fun create(c: Context): WebView = WebView(c).apply {
        setBackgroundColor(0xFF141311.toInt())
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            textZoom = 100
        }
        webViewClient = Closed()
    }

    fun load(v: WebView, html: String, origin: String) = v.loadDataWithBaseURL(origin, html, "text/html", "utf-8", origin)

    open class Closed : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
            if (r.url.scheme == "http" || r.url.scheme == "https") WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            (v.parent as? ViewGroup)?.removeView(v)
            v.destroy()
            return true
        }
    }
}

/** Opens an app out of sight for a moment and collects what goes wrong. */
internal object MiniAppCheck {
    private const val ORIGIN = "https://check.genesis-app.invalid/"

    suspend fun errors(context: Context, html: String): List<String> = withContext(Dispatchers.Main) {
        val found = LinkedHashSet<String>()
        val loaded = CompletableDeferred<Unit>()
        val v = runCatching { MiniAppBox.create(context.applicationContext) }.getOrNull() ?: return@withContext emptyList()
        var gone = false
        try {
            v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1080, 1920)
            v.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) found += "${m.message()} (line ${m.lineNumber()})"
                    return true
                }
                override fun onJsAlert(w: WebView, u: String?, m: String?, r: JsResult): Boolean { r.confirm(); return true }
                override fun onJsConfirm(w: WebView, u: String?, m: String?, r: JsResult): Boolean { r.cancel(); return true }
                override fun onJsPrompt(w: WebView, u: String?, m: String?, d: String?, r: JsPromptResult): Boolean { r.cancel(); return true }
            }
            v.webViewClient = object : MiniAppBox.Closed() {
                override fun onPageFinished(w: WebView, u: String?) { loaded.complete(Unit) }
                override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { gone = true; loaded.complete(Unit); return super.onRenderProcessGone(v, d) }
            }
            MiniAppBox.load(v, html, ORIGIN)
            if (withTimeoutOrNull(10_000) { loaded.await() } == null) return@withContext listOf("the page never finished opening (an endless loop?)")
            delay(1_000)
            if (gone) return@withContext listOf("the page crashed (an endless loop or too much memory?)")
            val seen = CompletableDeferred<String?>()
            v.evaluateJavascript("(document.body ? document.body.innerText.trim().length + document.querySelectorAll('canvas,svg,input,button').length : 0)") { seen.complete(it) }
            when (withTimeoutOrNull(5_000) { seen.await() }) {
                null -> found += "the page stopped answering (an endless loop?)"
                "0" -> found += "the page shows nothing at all"
                else -> Unit
            }
            found.toList()
        } finally {
            withContext(NonCancellable) {
                if (!gone) v.destroy()
                runCatching { WebStorage.getInstance().deleteOrigin(ORIGIN.trimEnd('/')) }
            }
        }
    }
}

/** The app's own button on the home screen. */
internal object MiniAppShortcut {
    private val COLORS = intArrayOf(0xFF1F4D3D.toInt(), 0xFF3A3357.toInt(), 0xFF5A4320.toInt(), 0xFF23405E.toInt(), 0xFF5A2F28.toInt())

    fun color(a: MiniApp) = COLORS[(a.id.hashCode() and 0x7fffffff) % COLORS.size]

    /** False when the launcher cannot add one. Xiaomi phones also need «اختصارات الشاشة الرئيسية» allowed for GENESIS. */
    fun add(c: Context, a: MiniApp): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(c)) return false
        val info = ShortcutInfoCompat.Builder(c, a.id).setShortLabel(a.name.take(20)).setLongLabel(a.name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon(a))).setIntent(MiniAppActivity.intent(c, a.id)).build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(c, info, null) }.getOrDefault(false)
    }

    fun remove(c: Context, a: MiniApp) {
        runCatching { c.getSystemService(ShortcutManager::class.java)?.disableShortcuts(listOf(a.id), "حُذف هذا التطبيق من GENESIS") }
    }

    private fun icon(a: MiniApp): Bitmap {
        val b = Bitmap.createBitmap(324, 324, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        canvas.drawColor(color(a))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 128f; textAlign = Paint.Align.CENTER; color = 0xFFF4F1EC.toInt() }
        canvas.drawText(a.icon.ifBlank { a.name.take(1) }, 162f, 162f - (p.ascent() + p.descent()) / 2, p)
        return b
    }
}
