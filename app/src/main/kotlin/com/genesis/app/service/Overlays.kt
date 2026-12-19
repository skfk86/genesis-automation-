package com.genesis.app.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.genesis.app.R

/**
 * Windows the accessibility service draws above WhatsApp while a command runs, in the "Calm"
 * design (TYPE_ACCESSIBILITY_OVERLAY needs no extra permission):
 *  - the curtain: covers the screen so the person sees calm progress instead of the agent
 *    tapping around, absorbs stray touches, and holds the instant stop button;
 *  - the approval card: exactly what will be sent, with "yes, send" and "no".
 * Plain views keep them independent of the Compose activity.
 */
internal class Overlays(private val context: Context) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var curtain: View? = null
    private var curtainParams: WindowManager.LayoutParams? = null
    private var stepText: TextView? = null
    private var counterText: TextView? = null
    private var orbAnimator: ValueAnimator? = null
    private var approvalPanel: View? = null

    val approvalVisible: Boolean get() = approvalPanel != null

    /** For diagnostics: is the curtain really on screen (attached, visible, has a size)? */
    fun curtainState(): String {
        val v = curtain ?: return "absent"
        return when {
            !v.isAttachedToWindow -> "not-attached"
            !v.isShown -> "not-shown"
            v.width == 0 || v.height == 0 -> "zero-size"
            else -> "shown-${v.width}x${v.height}"
        }
    }

    private val regular: Typeface? = runCatching { context.resources.getFont(R.font.readex_regular) }.getOrNull()
    private val medium: Typeface? = runCatching { context.resources.getFont(R.font.readex_medium) }.getOrNull()
    private val semibold: Typeface? = runCatching { context.resources.getFont(R.font.readex_semibold) }.getOrNull()

    // ---- curtain ----

    private var stepRows: MutableList<Pair<StepDot, TextView>> = mutableListOf()
    private var stepList: LinearLayout? = null
    private var progressFill: View? = null
    private var progressTrack: FrameLayout? = null
    private var elapsedText: TextView? = null
    private var startedAt = 0L
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val s = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
            elapsedText?.text = "يعمل الآن · ${arabicDigits(s / 60)}:${arabicDigits(s % 60).padStart(2, '٠')}"
            if (curtain != null) ticker.postDelayed(this, 1000)
        }
    }

    /**
     * The working screen: what the person asked, the plan as a live list of steps (done, now,
     * next), elapsed time and the stop button. Fully opaque, so nothing of the app shows through.
     */
    fun showCurtain(title: String, goal: String?, steps: List<String>, onStop: () -> Unit) {
        if (curtain != null) return
        startedAt = System.currentTimeMillis()
        val root = FrameLayout(context).apply {
            setBackgroundColor(CURTAIN)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            // Touches on the curtain are absorbed so they cannot land in WhatsApp by mistake.
            isClickable = true
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(56), dp(24), 0)
        }

        // Header: the agent's core, its name, live status and time.
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val core = CoreView(context)
        header.addView(core, LinearLayout.LayoutParams(dp(44), dp(44)))
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), 0) }
        names.addView(text("GENESIS", 14f, TEXT, semibold).apply { letterSpacing = 0.12f })
        elapsedText = text("يعمل الآن", 12f, ACCENT, regular)
        names.addView(elapsedText)
        header.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(text("الشاشة محمية", 11f, MUTED, medium).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = rounded(SURFACE_2, dp(12).toFloat())
        })
        column.addView(header)

        // The request.
        column.addView(text("المهمة", 12f, MUTED, regular).apply { setPadding(0, dp(30), 0, dp(6)) })
        column.addView(text(goal?.takeIf { it.isNotBlank() } ?: title, 21f, TEXT, medium).apply {
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.25f)
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        })

        // The plan, live.
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = rounded(SURFACE, dp(24).toFloat())
        }
        val cardHead = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        cardHead.addView(text("خطوات التنفيذ", 14f, TEXT, medium), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        counterText = text("", 13f, MUTED, regular)
        cardHead.addView(counterText)
        card.addView(cardHead)
        val track = FrameLayout(context).apply { background = rounded(SURFACE_2, dp(2).toFloat()) }
        val fill = View(context).apply { background = rounded(ACCENT, dp(2).toFloat()); pivotX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(0, dp(4), Gravity.START))
        card.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(12); bottomMargin = dp(8) })
        progressTrack = track; progressFill = fill
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(ScrollView(context).apply { addView(list); isVerticalScrollBarEnabled = false },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        stepList = list
        stepRows = mutableListOf()
        steps.forEach { addStepRow(it) }
        column.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(26) })

        stepText = text("أتحقق من الشاشة بعد كل خطوة قبل أن أكمل", 12f, MUTED, regular).apply {
            setPadding(dp(4), dp(14), dp(4), 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(stepText)
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            bottomMargin = dp(150)
        })

        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), 0, dp(26), dp(40))
        }
        bottom.addView(text("أوقف الآن", 18f, Color.WHITE, semibold).apply {
            gravity = Gravity.CENTER
            background = rounded(STOP, dp(32).toFloat())
            contentDescription = "أوقف الآن"
            isClickable = true
            isFocusable = true
            setOnClickListener { onStop() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))
        bottom.addView(text("يتوقف كل شيء فوراً · أو اضغط زر خفض الصوت", 12f, MUTED, regular).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Not focusable: WhatsApp keeps input focus, so typing goes to the right place.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        wm.addView(root, lp)
        curtain = root
        curtainParams = lp
        // One clock drives every animation on the curtain (the core's ring and the running step).
        orbAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { a ->
                val v = a.animatedValue as Float
                core.phase = v; core.invalidate()
                stepRows.forEach { (dot, _) -> if (dot.state == StepDot.RUNNING) { dot.phase = v; dot.invalidate() } }
            }
            start()
        }
        ticker.post(tick)
    }

    /**
     * The floating panel (default): a compact card at the top of the screen, like the chat's thinking
     * view, while the app stays visible underneath and the rest of the screen stays free. Shows the
     * task, the step running now, progress, a "steps" toggle for the full list, and stop.
     * A touch anywhere outside the panel calls [onOutsideTouch] (the service stops the task, unless
     * the touch is one of our own gestures).
     */
    fun showPanel(title: String, goal: String?, steps: List<String>, onStop: () -> Unit, onOutsideTouch: () -> Unit) {
        if (curtain != null) return
        startedAt = System.currentTimeMillis()
        // A slim one-line pill at the top (like DroidPod's): the app being worked on stays visible under it,
        // and a soft glow around the screen edge says "GENESIS is using the phone" without covering anything.
        val root = object : LinearLayout(context) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                if (event.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) { onOutsideTouch(); return false }
                return super.onTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(PANEL); cornerRadius = dp(28).toFloat(); setStroke(dp(1), Color.argb(90, 94, 219, 166))
            }
            elevation = dp(10).toFloat()
            isClickable = true
            contentDescription = goal?.takeIf { it.isNotBlank() } ?: title
        }
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val core = CoreView(context)
        header.addView(core, LinearLayout.LayoutParams(dp(26), dp(26)))
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(8), 0) }
        stepText = text("أبدأ…", 14f, TEXT, medium).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        names.addView(stepText)
        val meta = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        elapsedText = text("يعمل الآن", 11f, ACCENT, regular)
        meta.addView(elapsedText)
        counterText = text("", 11f, MUTED, regular).apply { setPadding(dp(8), 0, 0, 0) }
        meta.addView(counterText)
        names.addView(meta)
        header.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(text("■", 15f, Color.WHITE, semibold).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(STOP) }
            contentDescription = "أوقف الآن"
            isClickable = true; isFocusable = true
            setOnClickListener { onStop() }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        root.addView(header)

        val track = FrameLayout(context).apply { background = rounded(SURFACE_2, dp(1).toFloat()) }
        val fill = View(context).apply { background = rounded(ACCENT, dp(1).toFloat()); pivotX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(0, dp(2), Gravity.START))
        root.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).apply { topMargin = dp(8); marginStart = dp(4); marginEnd = dp(4) })
        progressTrack = track; progressFill = fill

        // The full step list stays folded; a tap on the pill opens it.
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(4), dp(4), dp(4), 0) }
        root.addView(list)
        stepList = list
        stepRows = mutableListOf()
        steps.forEach { addStepRow(it) }
        names.isClickable = true
        names.setOnClickListener { list.visibility = if (list.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            // Just under the status bar, over the app's own title row (the bottom keeps the app's input and send).
            y = dp(30)
            horizontalMargin = 0.04f
        }
        showGlow()
        wm.addView(root, lp)
        curtain = root
        curtainParams = lp
        compact = true
        root.alpha = 0f; root.translationY = -dp(24).toFloat()
        root.animate().alpha(1f).translationY(0f).setDuration(220).start()
        orbAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { a ->
                val v = a.animatedValue as Float
                core.phase = v; core.invalidate()
                glow?.let { g -> g.phase = v; g.invalidate() }
                stepRows.forEach { (dot, _) -> if (dot.state == StepDot.RUNNING) { dot.phase = v; dot.invalidate() } }
            }
            start()
        }
        ticker.post(tick)
    }

    private var glow: GlowView? = null

    /** A soft mint line around the screen edge while GENESIS works: never touchable, never in the way. */
    private fun showGlow() {
        if (glow != null) return
        val g = GlowView(context)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        if (runCatching { wm.addView(g, lp) }.isSuccess) glow = g
    }

    private fun hideGlow() {
        glow?.let { runCatching { wm.removeView(it) } }
        glow = null
    }

    /** True while the floating panel (not the full curtain) is up. */
    var compact = false
        private set

    private fun addStepRow(label: String) {
        val list = stepList ?: return
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
        }
        val dot = StepDot(context)
        row.addView(dot, LinearLayout.LayoutParams(dp(18), dp(18)))
        val tv = text(label, 15f, MUTED, regular).apply { setPadding(dp(12), 0, 0, 0); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        list.addView(row)
        stepRows += dot to tv
    }

    fun updateCurtain(step: String, index: Int, total: Int) {
        // Steps not known in advance (a plan that grows) are added as they start.
        while (stepRows.size < total || stepRows.size <= index) addStepRow(if (stepRows.size == index) step else "…")
        stepRows.forEachIndexed { i, (dot, tv) ->
            dot.state = when { i < index -> StepDot.DONE; i == index -> StepDot.RUNNING; else -> StepDot.PENDING }
            dot.invalidate()
            tv.setTextColor(if (i <= index) TEXT else MUTED)
            tv.typeface = if (i == index) medium else regular
        }
        if (compact) stepText?.text = step
        val n = maxOf(total, stepRows.size)
        counterText?.text = if (n > 0) "${arabicDigits(index + 1)} / ${arabicDigits(n)}" else ""
        val track = progressTrack
        val fill = progressFill
        if (track != null && fill != null) track.post {
            val w = (track.width * (index + 0.5f) / n.coerceAtLeast(1)).toInt()
            fill.layoutParams = fill.layoutParams.apply { width = w }
            fill.requestLayout()
        }
    }

    /** While one of our own gestures plays, the curtain must let it through to WhatsApp. */
    fun setCurtainPassThrough(passThrough: Boolean): Boolean {
        val v = curtain ?: return false
        val lp = curtainParams ?: return false
        lp.flags = if (passThrough) lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        return runCatching { wm.updateViewLayout(v, lp) }.isSuccess
    }

    /**
     * Hides the curtain (or panel) for a moment without ending the task, so the person can use the
     * app underneath themselves (type a password), then shows it again.
     */
    fun setCurtainHidden(hidden: Boolean) {
        val v = curtain ?: return
        v.visibility = if (hidden) View.GONE else View.VISIBLE
        glow?.visibility = if (hidden) View.GONE else View.VISIBLE
        setCurtainPassThrough(hidden)
    }

    fun hideCurtain() {
        ticker.removeCallbacks(tick)
        stepRows = mutableListOf()
        stepList = null
        progressFill = null
        progressTrack = null
        elapsedText = null
        orbAnimator?.cancel()
        orbAnimator = null
        curtain?.let { runCatching { wm.removeView(it) } }
        hideGlow()
        curtain = null
        curtainParams = null
        compact = false
        stepText = null
        counterText = null
    }

    // ---- approval ----

    fun showApproval(
        title: String,
        app: String,
        content: String,
        yes: String = "نعم، أرسل",
        no: String = "لا، لا ترسل",
        header: String = "قبل أن أرسل · $app",
        note: String = "لن يُرسل شيء قبل أن تضغط «$yes»",
        atTop: Boolean = false,
        onDecision: (Boolean) -> Unit,
    ) {
        hideApproval()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            background = rounded(SURFACE, dp(28).toFloat())
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isClickable = true
        }
        card.addView(text(header, 13f, AMBER, regular))
        card.addView(text(title, 22f, TEXT, semibold).apply { setPadding(0, dp(8), 0, dp(16)) })
        val body = text("«$content»", 18f, TEXT, regular).apply {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(SURFACE_2, dp(20).toFloat())
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setLineSpacing(0f, 1.3f)
        }
        if (content.isNotEmpty()) card.addView(ScrollView(context).apply { addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(text(note, 12f, MUTED, regular).apply { setPadding(0, dp(12), 0, dp(16)) })
        card.addView(button(yes, ACCENT, ON_ACCENT) { hideApproval(); onDecision(true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        card.addView(button(no, SURFACE_2, TEXT) { hideApproval(); onDecision(false) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(10) })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // At the top when the person must type in the app below (the keyboard opens at the bottom).
            gravity = if (atTop) Gravity.TOP else Gravity.BOTTOM
            x = 0
            y = dp(if (atTop) 40 else 24)
            horizontalMargin = 0.04f
        }
        wm.addView(card, lp)
        approvalPanel = card
    }

    fun hideApproval() {
        approvalPanel?.let { runCatching { wm.removeView(it) } }
        approvalPanel = null
    }

    fun hideAll() {
        hideApproval()
        hideCurtain()
    }

    // ---- helpers ----

    private fun text(s: String, sp: Float, color: Int, face: Typeface?) = TextView(context).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (face != null) typeface = face
    }

    private fun button(label: String, bg: Int, fg: Int, onClick: () -> Unit) = text(label, 16f, fg, medium).apply {
        gravity = Gravity.CENTER
        background = rounded(bg, dp(28).toFloat())
        contentDescription = label
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    /** The agent's core: the Calm orb with a ring that turns while it works. */
    private class CoreView(context: Context) : View(context) {
        var phase = 0f
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat(); val r = w / 2
            paint.style = android.graphics.Paint.Style.FILL
            paint.shader = android.graphics.RadialGradient(w * 0.35f, w * 0.3f, w * 0.75f,
                intArrayOf(Color.WHITE, ACCENT, ORB_EDGE), floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(r, r, r * 0.62f, paint)
            paint.shader = null
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = w * 0.06f
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            paint.color = Color.argb(46, 94, 219, 166)
            val inset = paint.strokeWidth
            val oval = android.graphics.RectF(inset, inset, w - inset, w - inset)
            canvas.drawOval(oval, paint)
            paint.color = ACCENT
            canvas.drawArc(oval, phase * 360f, 100f, false, paint)
        }
    }

    /** The screen-edge glow: a thin mint frame whose light slowly travels round. */
    private class GlowView(context: Context) : View(context) {
        var phase = 0f
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
        override fun onDraw(canvas: android.graphics.Canvas) {
            val d = resources.displayMetrics.density
            val w = width.toFloat(); val h = height.toFloat()
            val inset = 2f * d
            val rect = android.graphics.RectF(inset, inset, w - inset, h - inset)
            val radius = 28f * d
            paint.strokeWidth = 3f * d
            paint.shader = android.graphics.SweepGradient(w / 2, h / 2,
                intArrayOf(Color.argb(0, 94, 219, 166), Color.argb(200, 94, 219, 166), Color.argb(0, 94, 219, 166), Color.argb(90, 94, 219, 166), Color.argb(0, 94, 219, 166)),
                floatArrayOf(0f, 0.2f, 0.5f, 0.75f, 1f)).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setRotate(phase * 360f, w / 2, h / 2) })
            }
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    /** A step's state: hollow (next), turning arc (now), mint check (done). */
    private class StepDot(context: Context) : View(context) {
        var state = PENDING
        var phase = 0f
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat(); val r = w / 2
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            when (state) {
                DONE -> {
                    paint.style = android.graphics.Paint.Style.FILL; paint.color = ACCENT
                    canvas.drawCircle(r, r, r, paint)
                    paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = w * 0.12f; paint.color = ON_ACCENT
                    val path = android.graphics.Path().apply { moveTo(w * 0.28f, w * 0.52f); lineTo(w * 0.44f, w * 0.68f); lineTo(w * 0.74f, w * 0.36f) }
                    canvas.drawPath(path, paint)
                }
                RUNNING -> {
                    paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = w * 0.13f
                    val inset = paint.strokeWidth / 2
                    val oval = android.graphics.RectF(inset, inset, w - inset, w - inset)
                    paint.color = Color.argb(50, 94, 219, 166); canvas.drawOval(oval, paint)
                    paint.color = ACCENT; canvas.drawArc(oval, phase * 360f, 110f, false, paint)
                }
                else -> {
                    paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = w * 0.1f; paint.color = BORDER
                    canvas.drawCircle(r, r, r - paint.strokeWidth, paint)
                }
            }
        }
        companion object { const val PENDING = 0; const val RUNNING = 1; const val DONE = 2 }
    }

    private companion object {
        val BORDER = Color.parseColor("#FF34312D")
        val CURTAIN = Color.parseColor("#FF0E0D0C") // fully opaque: nothing of the app shows through
        val SURFACE = Color.parseColor("#FF1B1A18")
        val PANEL = Color.parseColor("#F21B1A18") // almost opaque card, floating over the app
        val SURFACE_2 = Color.parseColor("#FF262421")
        val TEXT = Color.parseColor("#FFF4F1EC")
        val MUTED = Color.parseColor("#FFB3ADA3")
        val ACCENT = Color.parseColor("#FF5EDBA6")
        val ON_ACCENT = Color.parseColor("#FF10241C")
        val ORB_EDGE = Color.parseColor("#FF14543F")
        val AMBER = Color.parseColor("#FFF5C26B")
        val STOP = Color.parseColor("#FFE5484D")

        fun arabicDigits(n: Int): String = n.toString().map { c -> if (c in '0'..'9') '٠' + (c - '0') else c }.joinToString("")
    }
}
