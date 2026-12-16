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
import android.view.animation.AccelerateDecelerateInterpolator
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

    fun showCurtain(title: String, onStop: () -> Unit) {
        if (curtain != null) return
        val root = FrameLayout(context).apply {
            setBackgroundColor(CURTAIN)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            // Touches on the curtain are absorbed so they cannot land in WhatsApp by mistake.
            isClickable = true
        }
        val center = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val orb = View(context).apply { background = orbDrawable() }
        center.addView(orb, LinearLayout.LayoutParams(dp(96), dp(96)))
        center.addView(text(title, 24f, TEXT, medium).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(26), 0, 0)
        })
        stepText = text("", 15f, MUTED, regular).apply {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(12), dp(32), 0)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        center.addView(stepText)
        counterText = text("", 13f, MUTED, regular).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        center.addView(counterText)
        root.addView(center, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            bottomMargin = dp(80)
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
        orbAnimator = ValueAnimator.ofFloat(0.9f, 1.06f).apply {
            duration = 1400
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { a -> val v = a.animatedValue as Float; orb.scaleX = v; orb.scaleY = v }
            start()
        }
    }

    fun updateCurtain(step: String, index: Int, total: Int) {
        stepText?.text = step
        counterText?.text = if (total > 0) "الخطوة ${arabicDigits(index + 1)} من ${arabicDigits(total)}" else ""
    }

    /** While one of our own gestures plays, the curtain must let it through to WhatsApp. */
    fun setCurtainPassThrough(passThrough: Boolean): Boolean {
        val v = curtain ?: return false
        val lp = curtainParams ?: return false
        lp.flags = if (passThrough) lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        return runCatching { wm.updateViewLayout(v, lp) }.isSuccess
    }

    fun hideCurtain() {
        orbAnimator?.cancel()
        orbAnimator = null
        curtain?.let { runCatching { wm.removeView(it) } }
        curtain = null
        curtainParams = null
        stepText = null
        counterText = null
    }

    // ---- approval ----

    fun showApproval(title: String, app: String, content: String, onDecision: (Boolean) -> Unit) {
        hideApproval()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            background = rounded(SURFACE, dp(28).toFloat())
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            isClickable = true
        }
        card.addView(text("قبل أن أرسل · $app", 13f, AMBER, regular))
        card.addView(text("$title؟", 22f, TEXT, semibold).apply { setPadding(0, dp(8), 0, dp(16)) })
        val body = text("«$content»", 18f, TEXT, regular).apply {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(SURFACE_2, dp(20).toFloat())
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setLineSpacing(0f, 1.3f)
        }
        card.addView(ScrollView(context).apply { addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(text("لن يُرسل شيء قبل أن تضغط «نعم، أرسل»", 12f, MUTED, regular).apply { setPadding(0, dp(12), 0, dp(16)) })
        card.addView(button("نعم، أرسل", ACCENT, ON_ACCENT) { hideApproval(); onDecision(true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        card.addView(button("لا، لا ترسل", SURFACE_2, TEXT) { hideApproval(); onDecision(false) },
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
            gravity = Gravity.BOTTOM
            x = 0
            y = dp(24)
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

    private fun orbDrawable() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        colors = intArrayOf(Color.WHITE, ACCENT, ORB_EDGE)
        gradientRadius = dp(60).toFloat()
        setGradientCenter(0.35f, 0.3f)
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private companion object {
        val CURTAIN = Color.parseColor("#FF0E0D0C") // fully opaque: nothing of the app shows through
        val SURFACE = Color.parseColor("#FF1B1A18")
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
