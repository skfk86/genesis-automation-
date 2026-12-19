package com.genesis.automation.ui

/**
 * The screen as short numbered lines for an AI model, one line per element it can see or use:
 *
 *     [3] button "Search" @540,212
 *     [4] field "Search YouTube" (empty) @500,120
 *     [7] switch "Dark theme" on @900,640
 *
 * Positions are on a 0..1000 grid (x from the left, y from the top), so the model knows what sits
 * where without knowing the screen's pixels. The numbers are only valid for this one view.
 */
class ScreenView(val text: String, val elements: Map<Int, UiElement>, val packageName: String) {
    /** A short fingerprint of what is on screen, to notice when an action changed nothing. */
    val signature: Int get() = text.hashCode()
}

object ScreenText {

    const val MAX_ELEMENTS = 90
    private const val MAX_LABEL = 70

    fun render(snapshot: ScreenSnapshot, maxElements: Int = MAX_ELEMENTS): ScreenView {
        val kept = ArrayList<UiElement>()
        for (e in snapshot.visibleElements) {
            if (!worthShowing(e)) continue
            // A row and the text inside it often carry the same words: show them once.
            if (kept.any { k -> k.visibleLabel != null && k.visibleLabel == e.visibleLabel && contains(k.bounds, e.bounds) }) continue
            kept += e
        }
        val shown = kept.take(maxElements)
        val map = LinkedHashMap<Int, UiElement>()
        val text = buildString {
            shown.forEachIndexed { i, e ->
                val n = i + 1
                map[n] = e
                append('[').append(n).append("] ").append(line(e, snapshot)).append('\n')
            }
            if (kept.size > shown.size) append("(… ${kept.size - shown.size} more elements; scroll or look lower)\n")
            if (shown.isEmpty()) append("(nothing readable on this screen)\n")
        }.trimEnd()
        return ScreenView(text, map, snapshot.packageName)
    }

    /** True when most things to press have no name (icons only): then a picture helps the model. */
    fun mostlyUnnamed(view: ScreenView): Boolean {
        val press = view.elements.values.filter { it.clickable }
        return press.size >= 4 && press.count { it.visibleLabel == null } * 2 > press.size
    }

    private fun worthShowing(e: UiElement): Boolean {
        if (e.visibleLabel != null) return true
        if (e.editable || e.password) return true
        if (e.checked != null) return true
        // An unnamed clickable icon is still something to press; plain containers are noise.
        return e.clickable && e.role != Role.CONTAINER && e.role != Role.LIST
    }

    private fun line(e: UiElement, s: ScreenSnapshot): String = buildString {
        append(kind(e))
        val label = e.visibleLabel?.let { maskCodes(it) }?.replace('\n', ' ')?.let { clip(it) }
        if (label != null) append(" \"").append(label.replace("\"", "'")).append('"')
        if (e.editable && e.text.isNullOrBlank()) append(" (empty)")
        e.checked?.let { append(if (it) " on" else " off") }
        if (e.password) append(" (password: never type here)")
        if (e.focused && e.editable) append(" (focused)")
        if (!e.enabled) append(" (disabled)")
        if (e.scrollable) append(" (scrollable)")
        val x = if (s.screenWidth > 0) e.bounds.centerX * 1000 / s.screenWidth else e.bounds.centerX
        val y = if (s.screenHeight > 0) e.bounds.centerY * 1000 / s.screenHeight else e.bounds.centerY
        append(" @").append(x.coerceIn(0, 1000)).append(',').append(y.coerceIn(0, 1000))
    }

    private fun kind(e: UiElement): String = when {
        e.password -> "password-field"
        e.editable -> "field"
        e.role == Role.SWITCH -> "switch"
        e.role == Role.CHECKBOX -> "checkbox"
        e.role == Role.BUTTON || e.clickable -> "button"
        e.role == Role.IMAGE -> "image"
        e.role == Role.LIST || e.scrollable -> "list"
        else -> "text"
    }

    private fun clip(s: String) = if (s.length <= MAX_LABEL) s else s.take(MAX_LABEL - 1) + "…"

    private fun contains(outer: Bounds, inner: Bounds) =
        outer.left <= inner.left && outer.top <= inner.top && outer.right >= inner.right && outer.bottom >= inner.bottom

    private val CODE_WORDS = Regex("(?i)code|otp|pin|verif|رمز|كود|التحقق|تحقق|كلمة السر|كلمة المرور")
    private val DIGITS = Regex("(?<![\\d٠-٩])[\\d٠-٩]{4,8}(?![\\d٠-٩])")

    /** Verification codes in messages and notifications never reach the model. */
    fun maskCodes(s: String): String = if (CODE_WORDS.containsMatchIn(s)) DIGITS.replace(s, "••••") else s
}
