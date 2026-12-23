package com.genesis.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.genesis.app.agent.BigEvents
import com.genesis.app.agent.Notices
import com.genesis.app.ui.MainActivity
import com.genesis.automation.ui.ActionRisk
import com.genesis.automation.ui.RiskGuard
import com.genesis.automation.ui.RiskVerdict
import com.genesis.extensions.PlanStep
import com.genesis.extensions.ToolChatModel
import com.genesis.extensions.WebAgent
import com.genesis.extensions.WebHost
import com.genesis.extensions.WebPage
import com.genesis.extensions.WebResult
import com.genesis.extensions.WebTools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * GENESIS's own browser: one WebView that the web operator uses and the owner watches (see BrowserPanel).
 * It needs no accessibility service and touches no other app. It only opens public https sites, never banks or
 * wallets by itself, downloads nothing, and gives sites no location, camera or microphone.
 *
 * The WebView works without a screen too (a scheduled task): it is then laid out by hand at a phone's size.
 */
internal object WebSession {
    /** A question on the panel: approve a step, or ([handOff]) do one yourself on the page. */
    class Ask(val text: String, val handOff: Boolean, val answer: CompletableDeferred<Boolean> = CompletableDeferred())

    var view by mutableStateOf<WebView?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var url by mutableStateOf("")
        private set
    var step by mutableStateOf("")
        private set
    var ask by mutableStateOf<Ask?>(null)
        private set
    var minimised by mutableStateOf(false)

    private var wrapper: MutableContextWrapper? = null
    private var loading = false
    private var loadError: String? = null
    private var blocked: String? = null
    private var dialogOpen = false
    private var script: String? = null

    /** Tests only: a made-up website instead of the internet (address to HTML; null = the real page). */
    @Volatile internal var testSite: ((String) -> String?)? = null

    /** Uses websites until [goal] is reached. The panel shows while it runs and the WebView is freed after. */
    suspend fun run(context: Context, model: ToolChatModel, goal: String, start: String?, events: BigEvents, scheduled: Boolean): WebResult {
        val app = context.applicationContext
        withContext(Dispatchers.Main) { minimised = false; step = "أفتح المتصفح"; title = ""; url = "" }
        try {
            return withContext(Dispatchers.Default) { WebAgent(model).run(goal, start, Driver(app, events, scheduled)) }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { close() }
        }
    }

    private fun close() {
        ask?.answer?.complete(false)
        ask = null
        view?.let { v ->
            view = null
            (v.parent as? ViewGroup)?.removeView(v)
            v.stopLoading()
            v.destroy()
        }
        wrapper = null
        dialogOpen = false
        runCatching { CookieManager.getInstance().flush() }
    }

    /** Forgets every site: sign-ins, cookies and saved data. Small apps keep theirs. */
    fun clearData(context: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().getOrigins { origins ->
            origins.keys.map { it.toString() }.filterNot { ".genesis-app.invalid" in it }.forEach { WebStorage.getInstance().deleteOrigin(it) }
        }
        runCatching { WebView(context.applicationContext).apply { clearCache(true); destroy() } }
    }

    /** The panel puts the page inside itself; its activity then serves the page's own menus (dropdowns). */
    fun attach(frame: ViewGroup) {
        val v = view ?: return
        if (v.parent === frame) return
        (v.parent as? ViewGroup)?.removeView(v)
        wrapper?.baseContext = frame.context
        frame.addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun detach(frame: ViewGroup) {
        frame.removeAllViews()
        val v = view ?: return
        wrapper?.baseContext = frame.context.applicationContext
        layOut(v)
    }

    private fun layOut(v: View) {
        val d = v.resources.displayMetrics.density
        val w = (412 * d).toInt(); val h = (800 * d).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }

    /** Why GENESIS must not open [url] by itself, or null when it may. */
    internal fun refusal(url: String): String? {
        val host = WebTools.publicHost(url) ?: return "only public https sites can be opened"
        return (RiskGuard.assess(ActionRisk.NONE, host, null) as? RiskVerdict.Blocked)?.let { "this site is protected (bank or wallet): the owner must open it" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(app: Context): WebView? = runCatching {
        val w = MutableContextWrapper(app)
        WebView(w).apply {
            wrapper = w
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setGeolocationEnabled(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = Client()
            webChromeClient = Chrome()
            layOut(this)
        }
    }.getOrNull()

    private class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val to = r.url.toString()
            if (!r.isForMainFrame) return !to.startsWith("https://")
            if (to.startsWith("http://")) {
                val safe = "https://" + to.removePrefix("http://")
                if (refusal(safe) == null) v.loadUrl(safe) else blocked = refusal(safe)
                return true
            }
            // The owner may go where they like while the page is theirs; other apps never open from here.
            val no = if (ask?.handOff == true) (if (WebTools.publicHost(to) == null) "not a web page" else null) else refusal(to)
            blocked = no ?: blocked
            return no != null
        }

        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
            testSite?.let { site -> WebResourceResponse("text/html", "utf-8", site(r.url.toString()).orEmpty().byteInputStream()) }

        override fun onPageStarted(v: WebView, u: String?, icon: Bitmap?) { loading = true; url = u.orEmpty() }
        override fun onPageFinished(v: WebView, u: String?) { loading = false; url = u.orEmpty(); title = v.title.orEmpty() }
        override fun doUpdateVisitedHistory(v: WebView, u: String?, reload: Boolean) { url = u.orEmpty() }

        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            if (r.isForMainFrame) loadError = e.description?.toString() ?: "load error"
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {
            // Never opened: the connection is not safe.
            if (e.url == v.url || loading) loadError = "unsafe connection (bad certificate)"
            h.cancel()
        }

        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            // A heavy page used up the memory: drop it, not the whole app. open() makes a fresh one.
            if (view === v) { view = null; wrapper = null; loading = false; dialogOpen = false }
            (v.parent as? ViewGroup)?.removeView(v)
            v.destroy()
            return true
        }
    }

    private class Chrome : WebChromeClient() {
        override fun onReceivedTitle(v: WebView, t: String?) { title = t.orEmpty() }
        override fun onPermissionRequest(r: PermissionRequest) = r.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) = cb.invoke(origin, false, false)
        override fun onJsAlert(v: WebView, u: String?, m: String?, r: JsResult): Boolean { r.confirm(); return true }
        override fun onJsBeforeUnload(v: WebView, u: String?, m: String?, r: JsResult): Boolean { r.confirm(); return true }
        override fun onJsPrompt(v: WebView, u: String?, m: String?, d: String?, r: JsPromptResult): Boolean { r.cancel(); return true }

        /** "Are you sure?" from the site is the owner's question, never the model's. */
        override fun onJsConfirm(v: WebView, u: String?, m: String?, r: JsResult): Boolean {
            if (ask != null) { r.cancel(); return true }
            dialogOpen = true
            val q = Ask("الموقع يسأل: ${m.orEmpty().take(400)}", handOff = false)
            q.answer.invokeOnCompletion {
                v.post { dialogOpen = false; if (ask === q) ask = null; if (runCatching { q.answer.getCompleted() }.getOrDefault(false)) r.confirm() else r.cancel() }
            }
            ask = q
            minimised = false
            v.postDelayed({ q.answer.complete(false) }, ANSWER_MS)
            return true
        }
    }

    private const val ANSWER_MS = 120_000L
    private const val HAND_MS = 300_000L
    private const val LOAD_MS = 20_000L

    /** What a page call answered. [gone]: the page was replaced by another one meanwhile, so the click opened something. */
    private class Reply(val ok: Boolean, val value: JsonElement?, val error: String = "", val gone: Boolean = false)

    private class Driver(private val app: Context, private val events: BigEvents, private val scheduled: Boolean) : WebHost {

        private suspend fun <T> ui(block: suspend () -> T): T = withContext(Dispatchers.Main) { block() }

        private suspend fun eval(js: String): String? {
            val v = view ?: return null
            val out = CompletableDeferred<String?>()
            v.evaluateJavascript(js) { out.complete(it) }
            // A site's own "are you sure?" holds the page until the owner answers.
            while (true) {
                withTimeoutOrNull(10_000) { out.await() }?.let { return it }
                if (out.isCompleted || !dialogOpen) return null
            }
        }

        private suspend fun ready(): Boolean {
            if (eval("typeof window.__genesisPage") == "\"object\"") return true
            val code = script ?: withContext(Dispatchers.IO) { app.assets.open("web/page-controller.js").bufferedReader().readText() }.also { script = it }
            eval("$code\n;0")
            return eval("typeof window.__genesisPage") == "\"object\""
        }

        private suspend fun job(call: String): Reply {
            if (!ready()) return Reply(false, null, "the page does not answer")
            val id = eval("window.__genesisPage.$call")?.toIntOrNull() ?: return Reply(false, null, "the page does not answer")
            repeat(120) {
                delay(120)
                val raw = eval("window.__genesisPage ? window.__genesisPage.poll($id) : 'gone'") ?: return Reply(false, null, "the page does not answer")
                if (raw == "\"gone\"") return Reply(true, null, gone = true)
                if (raw != "null") {
                    val o = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return Reply(false, null, "unreadable answer")
                    return Reply(o["ok"]?.jsonPrimitive?.booleanOrNull == true, o["value"], o["error"]?.jsonPrimitive?.contentOrNull.orEmpty())
                }
            }
            return Reply(false, null, "took too long")
        }

        /** Waits for a page that is loading, then until its words stop changing. */
        private suspend fun settle() {
            delay(300)
            withTimeoutOrNull(LOAD_MS) { while (loading) delay(100) }
            var last: String? = null
            repeat(6) {
                val now = eval("document.readyState + (document.body ? document.body.innerText.length : 0)") ?: return
                if (now == last && !now.endsWith("e0\"")) return
                last = now
                delay(350)
            }
        }

        private suspend fun action(call: String): String? = ui {
            blocked = null
            val r = job(call)
            if (r.gone) { settle(); return@ui blocked }
            if (!r.ok) return@ui r.error.take(160)
            val v = r.value as? JsonObject
            if (v?.get("success")?.jsonPrimitive?.booleanOrNull == false) return@ui v["message"]?.jsonPrimitive?.contentOrNull.orEmpty().take(160)
            settle()
            blocked
        }

        override suspend fun open(url: String): String? = ui {
            refusal(url)?.let { return@ui it }
            val v = view ?: create(app)?.also { view = it } ?: return@ui "this phone has no working Android System WebView; tell the owner to update it from the store"
            loadError = null
            blocked = null
            loading = true
            v.loadUrl(url)
            settle()
            blocked ?: loadError?.let { "did not open ($it)" } ?: "very slow: nothing loaded yet, try another site".takeIf { loading && WebSession.url.isEmpty() }
        }

        override suspend fun page(): WebPage? = ui {
            if (view == null || url.isEmpty() || url == "about:blank") return@ui null
            settle()
            repeat(2) {
                val r = job("read()")
                val v = r.value
                if (r.ok && v is JsonObject) return@ui WebPage.parse(v)
                settle()
            }
            null
        }

        override suspend fun click(id: Int) = action("click($id)")
        override suspend fun type(id: Int, text: String) = action("type($id, ${JsonPrimitive(text)})")
        override suspend fun enter(id: Int) = action("enter($id)")
        override suspend fun select(id: Int, option: String) = action("select($id, ${JsonPrimitive(option)})")
        override suspend fun scroll(down: Boolean, id: Int?) = action("scroll($down, ${id ?: "null"})")

        override suspend fun back(): String? = ui {
            val v = view ?: return@ui "no page"
            if (!v.canGoBack()) return@ui "there is no page before this one"
            loading = true
            v.goBack()
            settle()
            loading = false
            null
        }

        override suspend fun allText(): String = ui {
            if (!ready()) return@ui ""
            eval("window.__genesisPage.text()")?.let { runCatching { Json.parseToJsonElement(it).jsonPrimitive.content }.getOrNull() }.orEmpty()
        }

        private suspend fun put(q: Ask, ms: Long): Boolean = ui {
            // The site's own question may still be waiting: one at a time.
            withTimeoutOrNull(ANSWER_MS) { while (ask != null) delay(100) }
            ask = q
            minimised = false
            if (scheduled || !MainActivity.visible) Notices.needsYou(app, q.text, if (q.handOff) 5 else 2)
            events.trace("ask", q.text)
            try {
                (withTimeoutOrNull(ms) { q.answer.await() } ?: false).also { events.trace("answer", if (it) "yes" else "no") }
            } finally { if (ask === q) ask = null }
        }

        override suspend fun confirm(risk: ActionRisk, what: String): Boolean = put(Ask("$what\n\nهل أنفّذ هذه الخطوة؟", handOff = false), ANSWER_MS)

        override suspend fun handToUser(reason: String): Boolean {
            ui { if (ready()) eval("window.__genesisPage.clear();0") }
            return put(Ask(reason, handOff = true), HAND_MS).also { if (it) ui { settle() } }
        }

        override fun stopped() = events.stopped()
        override fun onStep(label: String) { events.step(label); events.onMain { step = label } }
        override fun onStepDone(ok: Boolean) = events.stepDone(ok)
        override fun onThought(text: String) { events.thought(text); events.onMain { step = text } }
        override fun onPlan(steps: List<PlanStep>) = events.plan(steps)
        override fun onTrace(tag: String, text: String) = events.trace(tag, text)
        override suspend fun sleep(ms: Long) = delay(ms)
    }
}
