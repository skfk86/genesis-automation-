package com.genesis.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.genesis.automation.ui.ApprovalDecision
import com.genesis.automation.ui.ApprovalGate
import com.genesis.automation.ui.ApprovalRequest
import com.genesis.automation.ui.MutableStopSignal
import com.genesis.automation.ui.OpResult
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.ScrollDirection
import com.genesis.automation.ui.UiBackend
import com.genesis.automation.ui.UiElement
import com.genesis.automation.ui.UiOp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The primary UI backend: reads the accessibility tree and acts through node actions, with
 * dispatchGesture as a fallback. It does nothing on its own; it only executes operations the
 * engine sends while a task the user started is active.
 */
class GenesisAccessibilityService : AccessibilityService(), UiBackend {

    override val id = "accessibility"

    val stopSignal = MutableStopSignal()

    @Volatile var taskActive = false
        private set

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var overlays: Overlays

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlays = Overlays(this)
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        if (::overlays.isInitialized) overlays.hideAll()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopSignal.stop("interrupted by the system")
    }

    /** Volume-down is a physical stop key while a task runs. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (taskActive && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            personStopped("volume-down key")
            return true
        }
        return false
    }

    // ---- task lifecycle ----

    /**
     * Shows the curtain for the whole task. Touches on the curtain are absorbed (they cannot
     * disturb WhatsApp); the stop button and the volume-down key stop the task at once.
     */
    suspend fun beginTask(
        title: String = "أعمل على هاتفك",
        autoApprove: Boolean = false,
        goal: String? = null,
        steps: List<String> = emptyList(),
    ) = withContext(Dispatchers.Main) {
        stopSignal.reset()
        this@GenesisAccessibilityService.autoApprove = autoApprove
        curtainCheck = "unchecked"
        taskActive = true
        watchKeys(true)
        if (com.genesis.app.ui.Prefs.workView(this@GenesisAccessibilityService) == "curtain") {
            overlays.showCurtain(title, goal, steps) { personStopped("stop button") }
        } else {
            overlays.showPanel(title, goal, steps, onStop = { personStopped("stop button") }, onOutsideTouch = {
                // The person touched the app while we work: stop rather than fight over the screen.
                // Our own taps also count as "outside", so ignore touches while a gesture of ours plays.
                if (!handingOff && System.currentTimeMillis() > ownGestureUntil) personStopped("touched the screen")
            })
        }
    }

    /**
     * The person stopped the work on the screen (stop button, volume key, a touch on the app):
     * the whole request ends, not just this screen task, so the agent does not try another way.
     */
    private fun personStopped(why: String) {
        stopSignal.stop(why)
        runCatching { onPersonStop?.invoke(why) }
    }

    /** Until when touches on the screen are our own gesture, not the person. */
    @Volatile private var ownGestureUntil = 0L

    /** The volume-down stop key is watched only while a task runs, not all day (battery and privacy). */
    private fun watchKeys(on: Boolean) {
        runCatching {
            val info = serviceInfo ?: return
            val flag = android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            info.flags = if (on) info.flags or flag else info.flags and flag.inv()
            serviceInfo = info
        }
    }

    /** Called from any thread with the step that is starting. */
    fun showProgress(step: String, index: Int, total: Int) {
        mainHandler.post {
            if (!taskActive) return@post
            overlays.updateCurtain(step, index, total)
            // Once the target app is open (after step 1), note whether the curtain is truly on
            // top: our overlay must be listed above the app among the screen's windows.
            if (index == 1) curtainCheck = overlays.curtainState() + ";top=" + topWindowType()
        }
    }

    /** Diagnostics for the last task, added to its report (no message text). */
    @Volatile var curtainCheck: String = "unchecked"
        private set

    private fun topWindowType(): String = runCatching {
        val top = windows.maxByOrNull { it.layer } ?: return "none"
        when (top.type) {
            AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "overlay"
            AccessibilityWindowInfo.TYPE_APPLICATION -> "app:" + (top.root?.packageName ?: "?")
            AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
            else -> "type" + top.type
        }
    }.getOrDefault("error")

    suspend fun endTask() = withContext(Dispatchers.Main) {
        taskActive = false
        watchKeys(false)
        overlays.hideAll()
    }

    /** Approval shown on top of the target app. Cancelled (= rejected) if the task is stopped. */
    /** The user chose "send without asking" and this task's command was clear. */
    @Volatile private var autoApprove = false

    val approvalGate = ApprovalGate { r: ApprovalRequest ->
        if (autoApprove) return@ApprovalGate ApprovalDecision.Approved
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) { overlays.showApproval("${r.title}؟", r.app, r.content) { answer.complete(it) } }
        var result: Boolean? = null
        while (result == null) {
            if (stopSignal.stopRequested) break
            result = withTimeoutOrNull(300) { answer.await() }
        }
        withContext(Dispatchers.Main) { overlays.hideApproval() }
        if (result == true) ApprovalDecision.Approved else ApprovalDecision.Rejected
    }

    // ---- UiBackend ----

    override suspend fun snapshot(): ScreenSnapshot? {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (km.isKeyguardLocked) return null
        val root = appRoot() ?: return null
        val dm = resources.displayMetrics
        return NodeMapper.snapshot(root, dm.widthPixels, dm.heightPixels, System.currentTimeMillis())
    }

    override suspend fun perform(op: UiOp): OpResult {
        // Any action of ours can reach the screen as a touch (a click may be played as one), so the
        // floating panel's "the person touched the app" stop ignores touches around our own actions.
        markOwnInput()
        return try { performOp(op) } finally { markOwnInput() }
    }

    private fun markOwnInput(ms: Long = 2_000) {
        ownGestureUntil = maxOf(ownGestureUntil, System.currentTimeMillis() + ms)
    }

    private suspend fun performOp(op: UiOp): OpResult = when (op) {
        is UiOp.Tap -> tap(op.target, op.byTouch)
        is UiOp.SetText -> setText(op.target, op.text)
        is UiOp.Scroll -> scroll(op.container, op.direction)
        UiOp.Back -> OpResult(performGlobalAction(GLOBAL_ACTION_BACK), "global back")
        UiOp.Home -> OpResult(performGlobalAction(GLOBAL_ACTION_HOME), "global home")
        is UiOp.ImeEnter -> imeEnter(op.target)
        is UiOp.LaunchApp -> op.share?.let { share(op.packageName, it) } ?: launch(op.packageName, op.fresh, op.uri)
    }

    private suspend fun tap(target: UiElement, byTouch: Boolean): OpResult {
        val node = findLive(target) ?: return OpResult(false, "element no longer on screen")
        // A list that was still updating (search results arriving, a recycled row) can put something else
        // where the element was: never tap it. Nothing was tapped, so the engine reads the screen again.
        val want = target.text?.trim()
        if (want != null && node.text?.toString()?.trim() != want) return OpResult(false, "element moved (list still updating)")
        if (!byTouch && NodeMapper.clickNodeOrAncestor(node)) return OpResult(true, "click action")
        val b = target.bounds
        return OpResult(gestureTap(b.centerX.toFloat(), b.centerY.toFloat()), "gesture tap")
    }

    /** The keyboard's action key (search, go) on a field: Android 11+ has a direct action for it. */
    private fun imeEnter(target: UiElement): OpResult {
        val node = findLive(target) ?: return OpResult(false, "field no longer on screen")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val id = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            if (node.performAction(id)) return OpResult(true, "ime enter")
        }
        return OpResult(false, "no ime enter on this Android")
    }

    /**
     * Asks the person on top of the app (the chat is hidden under the curtain): [title] is the
     * exact action. Cancelled (= no) when the task is stopped.
     */
    suspend fun askOnScreen(
        title: String, header: String, yes: String, no: String, note: String,
        atTop: Boolean = false, hideCurtain: Boolean = false,
        /** No answer in this time counts as "no", so a task started while the owner is away never hangs. */
        timeoutMs: Long = 120_000,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            if (hideCurtain) { handingOff = true; overlays.setCurtainHidden(true) }
            overlays.showApproval(title, "", "", yes = yes, no = no, header = header, note = note, atTop = atTop) { answer.complete(it) }
        }
        var result: Boolean? = null
        try {
            while (result == null) {
                if (stopSignal.stopRequested || System.currentTimeMillis() > deadline) break
                result = withTimeoutOrNull(300) { answer.await() }
            }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                overlays.hideApproval()
                if (hideCurtain) { overlays.setCurtainHidden(false); handingOff = false; markOwnInput(1_500) }
            }
        }
        return result == true
    }

    /** True while the person uses the app themselves (a password): their touches must not stop the task. */
    @Volatile private var handingOff = false

    private fun setText(target: UiElement, text: String): OpResult {
        val node = findLive(target) ?: return OpResult(false, "field no longer on screen")
        if (!node.isEditable) return OpResult(false, "not an editable field")
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return OpResult(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "set text action")
    }

    private suspend fun scroll(container: UiElement?, dir: ScrollDirection): OpResult {
        val action = if (dir == ScrollDirection.FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val node = container?.let { findLive(it) } ?: firstScrollable()
        if (node != null && node.performAction(action)) return OpResult(true, "scroll action")
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val (y1, y2) = if (dir == ScrollDirection.FORWARD) dm.heightPixels * 0.7f to dm.heightPixels * 0.3f else dm.heightPixels * 0.3f to dm.heightPixels * 0.7f
        return OpResult(gestureSwipe(x, y1, x, y2, 350), "swipe gesture")
    }

    /** Android's share to [pkg] with the file(s) (and, for WhatsApp, the chat's number as "jid"). */
    private fun share(pkg: String, s: com.genesis.automation.ui.ShareSpec): OpResult {
        val intent = com.genesis.app.agent.MediaFiles.shareIntent(this, pkg, s)
        return runCatching { startActivity(intent); OpResult(true, "shared") }
            .getOrElse { OpResult(false, it.message ?: "share failed") }
    }

    private fun launch(pkg: String, fresh: Boolean, uri: String? = null): OpResult {
        val intent = if (uri != null) {
            // Direct link (e.g. WhatsApp click-to-chat): opens the right chat in one step, no searching.
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)).setPackage(pkg)
        } else {
            packageManager.getLaunchIntentForPackage(pkg) ?: return OpResult(false, "app $pkg not installed or not visible")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Fresh: start on the app's home screen, never inside whatever conversation was left open.
        if (fresh) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return runCatching { startActivity(intent); OpResult(true, "launched") }
            .getOrElse { OpResult(false, it.message ?: "launch failed") }
    }

    private fun findLive(target: UiElement): AccessibilityNodeInfo? =
        appRoot()?.let { NodeMapper.findLive(it, target) }

    private fun firstScrollable(): AccessibilityNodeInfo? =
        appRoot()?.let { NodeMapper.firstScrollable(it) }

    /**
     * Root of the app the person sees under our curtain. Not rootInActiveWindow: touching the
     * curtain can make the overlay the "active" window, and the engine must keep reading WhatsApp.
     */
    /** Waits (up to [timeoutMs]) until [pkg] is the app on top, under the curtain. */
    suspend fun waitForAppOnTop(pkg: String, timeoutMs: Long = 2_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val top = withContext(Dispatchers.Main) { appRoot()?.packageName?.toString() }
            if (top == pkg) { delay(150); return true } // let its first frame draw before the curtain lifts
            delay(60)
        }
        return false
    }

    /**
     * A small JPEG of the app GENESIS is driving, for AI models that can see pictures. Only the
     * app's own window is captured (Android 14+), so GENESIS's curtain and cards are never in it.
     * Returns null on older Android, on a locked phone, or when the app forbids screenshots.
     */
    suspend fun screenshotJpeg(maxWidth: Int = 540, quality: Int = 60): ByteArray? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (km.isKeyguardLocked) return null
        val windowId = windows.orEmpty()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName?.toString() != packageName }
            .maxByOrNull { it.layer }?.id ?: return null
        val buffer = withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine<android.hardware.HardwareBuffer?> { cont ->
                runCatching {
                    takeScreenshotOfWindow(windowId, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) { if (cont.isActive) cont.resume(result.hardwareBuffer) else result.hardwareBuffer.close() }
                        override fun onFailure(errorCode: Int) { if (cont.isActive) cont.resume(null) }
                    })
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        } ?: return null
        return withContext(Dispatchers.Default) {
            runCatching {
                val wrapped = android.graphics.Bitmap.wrapHardwareBuffer(buffer, null) ?: return@runCatching null
                val soft = wrapped.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                wrapped.recycle()
                val scaled = if (soft.width > maxWidth)
                    android.graphics.Bitmap.createScaledBitmap(soft, maxWidth, soft.height * maxWidth / soft.width, true).also { soft.recycle() }
                    else soft
                java.io.ByteArrayOutputStream().use { out ->
                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)
                    scaled.recycle()
                    out.toByteArray()
                }
            }.getOrNull().also { buffer.close() }
        }
    }

    private fun appRoot(): AccessibilityNodeInfo? {
        val top = windows.orEmpty()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstNotNullOfOrNull { it.root }
        return top ?: rootInActiveWindow
    }

    private suspend fun gestureTap(x: Float, y: Float): Boolean =
        gesture(Path().apply { moveTo(x, y) }, 60)

    private suspend fun gestureSwipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms)

    private suspend fun gesture(path: Path, durationMs: Long): Boolean {
        // The curtain absorbs touches; let our own gesture through to the app underneath.
        // The window manager applies the change asynchronously: give it a moment before the gesture.
        ownGestureUntil = System.currentTimeMillis() + durationMs + PASS_THROUGH_SETTLE_MS + 1500
        val changed = withContext(Dispatchers.Main) { overlays.setCurtainPassThrough(true) }
        if (changed) delay(PASS_THROUGH_SETTLE_MS)
        val ok = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
                val sent = dispatchGesture(g, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                    override fun onCancelled(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                }, null)
                if (!sent && cont.isActive) cont.resume(false)
            }
        }
        delay(100)
        withContext(Dispatchers.Main) { overlays.setCurtainPassThrough(false) }
        ownGestureUntil = System.currentTimeMillis() + 600
        return ok
    }

    companion object {
        private const val PASS_THROUGH_SETTLE_MS = 150L

        @Volatile var instance: GenesisAccessibilityService? = null
            private set

        /** Set by the agent while a request runs: told when the person stops work on the screen. */
        @Volatile var onPersonStop: ((String) -> Unit)? = null
    }
}
