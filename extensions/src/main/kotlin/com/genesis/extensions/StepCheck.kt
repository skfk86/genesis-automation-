package com.genesis.extensions

import com.genesis.automation.ui.OpResult
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.ScreenText
import com.genesis.automation.ui.ScreenView
import com.genesis.automation.ui.UiElement
import com.genesis.automation.ui.UiOp
import com.genesis.automation.ui.normalizedForMatch

/**
 * Checks on the phone itself, without the AI, that a step did what it was for, and repairs the
 * harmless ones once: an app that did not open is opened again, text that did not land in its
 * field is typed again, a tap an app ignored is repeated as a real touch. Sends, deletions,
 * payments and switches are never repeated: doing them twice is worse than asking.
 */
object StepCheck {
    /** [ok]: the step had its effect. [line]: what was seen, for the model. [repaired]: it took a second try. */
    class Seen(val ok: Boolean, val line: String, val after: ScreenSnapshot? = null, val repaired: Boolean = false)

    private const val POLL = 400L

    /** Opens [pkg] and waits until it is really in front; tries a second time when it is not. */
    suspend fun open(host: PhoneHost, pkg: String, label: String): Seen {
        var last: OpResult = OpResult(false)
        var front: String? = null
        for (attempt in 1..2) {
            if (host.stopped()) break
            val before = host.snapshot()?.packageName
            last = host.perform(UiOp.LaunchApp(pkg))
            if (!last.accepted) return Seen(false, "failed ${last.detail}")
            repeat(if (attempt == 1) 12 else 15) {
                val now = host.snapshot()
                front = now?.packageName ?: front
                if (front == pkg && now != null) return Seen(true, "opened (checked: it is in front)", now, repaired = attempt > 1)
                if (host.stopped()) return Seen(false, "stopped")
                host.sleep(POLL)
            }
            // Some icons open a part that lives in another package (a phone maker's own dialer, a sign-in page).
            if (front != null && front != before && front != host.ownPackage)
                return Seen(true, "opened, and the app in front is $front", repaired = attempt > 1)
            if (attempt == 1) host.onThought("«$label» ما فتح، أجرّب مرة تانية.")
        }
        return Seen(false, "asked twice but it did not come to the front (in front: ${front ?: "unknown"})")
    }

    /** Types [text] into [field] and reads the field back; types once more when it stayed empty or unchanged. */
    suspend fun type(host: PhoneHost, field: UiElement, text: String): Seen {
        val old = field.text.orEmpty()
        var target = field
        for (attempt in 1..2) {
            val r = host.perform(UiOp.SetText(target, text))
            if (!r.accepted && attempt == 2) return Seen(false, "failed ${r.detail}")
            var seen: UiElement? = null
            for (look in 1..3) {
                val now = host.snapshot()
                seen = now?.let { fieldNow(it, field) }
                val shown = seen?.text.orEmpty()
                if (now != null && seen != null && same(shown, text)) return Seen(true, "typed (checked: the field shows it)", now, repaired = attempt > 1)
                // The app rewrote it its own way ("0630" -> "06:30", a phone number with spaces, a character limit).
                if (now != null && look == 3 && shown.isNotBlank() && shown != old)
                    return Seen(true, "typed, but the field now shows «${ScreenText.maskCodes(shown).take(60)}»: check it is right", now, repaired = attempt > 1)
                if (now != null && seen == null && look == 3)
                    return Seen(r.accepted, if (r.accepted) "typed, but I cannot see the field any more: check the screen" else "failed ${r.detail}", now)
                host.sleep(250)
            }
            if (host.stopped()) return Seen(false, "stopped")
            target = seen ?: target
            if (attempt == 1) host.onThought("النص ما ظهر في الخانة، أكتبه من جديد.")
        }
        return Seen(false, "NOT typed: the field still does not show the text after two tries. Tap the field first, or use another field")
    }

    /** The same field on the live screen: its id, else its place, else the only focused one. */
    private fun fieldNow(s: ScreenSnapshot, f: UiElement): UiElement? {
        val fields = s.visibleElements.filter { it.editable }
        return f.resourceId?.let { id -> fields.filter { it.resourceId == id }.let { l -> l.singleOrNull() ?: l.firstOrNull { it.bounds == f.bounds } } }
            ?: fields.firstOrNull { it.bounds == f.bounds }
            ?: fields.singleOrNull { it.focused } ?: fields.singleOrNull()
    }

    private fun letters(s: String) = s.normalizedForMatch().filter { it.isLetterOrDigit() }
    private fun same(shown: String, typed: String): Boolean =
        if (letters(typed).isEmpty()) shown.trim() == typed.trim() else letters(shown) == letters(typed) || (letters(typed).length > 12 && letters(shown).contains(letters(typed)))

    /**
     * Reads the screen after a tap on [target]. [expect]: words the model said would show.
     * [mayRepeat]: the tap is harmless, so one the app ignored is repeated as a real touch.
     */
    suspend fun tap(host: PhoneHost, target: UiElement, before: ScreenSnapshot, expect: String, mayRepeat: Boolean, settle: suspend () -> ScreenSnapshot?): Seen {
        val sigBefore = ScreenText.render(before).signature
        var after = settle() ?: return Seen(true, "done (screen not readable after)")
        target.checked?.let { was ->
            // A slow switch (Wi-Fi) flips late: look again before saying it did not.
            for (look in 1..5) {
                val now = switchNow(after, target)?.checked
                if (now == !was) return Seen(true, "done (checked: it is now ${if (now) "ON" else "OFF"})", after)
                if (after.packageName != before.packageName || now == null) break
                host.sleep(POLL)
                after = host.snapshot() ?: after
            }
            if (switchNow(after, target)?.checked == was)
                return Seen(false, "NO EFFECT: it is still ${if (was) "ON" else "OFF"}. Do not tap it again blindly", after)
        }
        var repaired = false
        if (ScreenText.render(after).signature == sigBefore) {
            // Slow phones: give the app a moment before calling it ignored.
            host.sleep(900)
            after = host.snapshot() ?: after
            if (mayRepeat && !host.stopped() && ScreenText.render(after).signature == sigBefore && safeTwice(target) && !besideSwitch(before, target)) {
                host.onThought("الضغطة ما عملت شي، أضغط بطريقة تانية.")
                if (host.perform(UiOp.Tap(target, byTouch = true)).accepted) { after = settle() ?: after; repaired = true }
            }
        }
        val changed = ScreenText.render(after).signature != sigBefore
        if (expect.isNotBlank()) {
            for (look in 1..6) {
                if (shows(ScreenText.render(after), expect)) return Seen(true, "done (checked: «$expect» shows)", after, repaired)
                if (host.stopped()) break
                host.sleep(POLL)
                after = host.snapshot() ?: after
            }
            if (ScreenText.render(after).signature != sigBefore)
                return Seen(true, "the screen changed, but «$expect» is NOT there: read the screen, this may be the wrong place (go back if so)", after, repaired)
        }
        return when {
            !changed && ScreenText.render(after).signature == sigBefore ->
                // Play, like, an icon with no name: these can work without the list showing it.
                Seen(!safeTwice(target), "done, but the screen did not change" + if (repaired) ", even with a real touch: try another way" else "", after)
            after.packageName != before.packageName -> Seen(true, "done, the screen changed and the app in front is now ${after.packageName}", after, repaired)
            else -> Seen(true, "done, the screen changed", after, repaired)
        }
    }

    private fun switchNow(s: ScreenSnapshot, t: UiElement): UiElement? {
        val all = s.visibleElements.filter { it.checked != null }
        return all.firstOrNull { it.bounds == t.bounds && it.role == t.role }
            ?: t.resourceId?.let { id -> all.singleOrNull { it.resourceId == id } }
            ?: t.visibleLabel?.let { l -> all.singleOrNull { it.visibleLabel == l } }
    }

    /** A settings row whose switch is a separate element: a second tap would switch it back. */
    private fun besideSwitch(s: ScreenSnapshot, t: UiElement): Boolean =
        s.visibleElements.any { it.checked != null && it.bounds.centerY in t.bounds.top..t.bounds.bottom }

    /** Pressing it a second time undoes nothing: named, not a switch, and not play / like / follow and the like. */
    internal fun safeTwice(e: UiElement): Boolean {
        val label = e.visibleLabel?.normalizedForMatch() ?: return false
        val words = label.split(Regex("[^\\p{L}\\p{N}]+")).toSet()
        // English by whole word ("display" is not "play"); Arabic also inside a word (والتشغيل).
        return e.checked == null && label.any { it.isLetter() } && NOT_TWICE.none { it in words } && NOT_TWICE_AR.none { label.contains(it.normalizedForMatch()) }
    }

    private val NOT_TWICE = listOf("play", "pause", "mute", "like", "follow", "add", "save", "increase", "decrease", "next", "previous", "skip", "plus", "minus",
        "join", "call", "record", "start", "stop")
    private val NOT_TWICE_AR = listOf("تشغيل", "شغل", "إيقاف", "كتم", "إعجاب", "أعجبني", "متابعة", "إضافة", "أضف", "حفظ", "زيادة", "تقليل", "التالي", "السابق",
        "تخطي", "انضم", "تسجيل", "بدء", "ابدأ", "اتصال")

    /** [words] are on this screen, in one element (with on/off), or spread over it. */
    fun shows(view: ScreenView, words: String): Boolean {
        val w = Selectors.norm(words)
        if (w.length < 2) return false
        if (view.elements.values.any { e -> !e.editable && e.visibleLabel?.let { Selectors.norm(it).contains(w) } == true }) return true
        // "الوضع الداكن on", "[7] switch …": the model quotes its line of the list, or parts of it.
        val parts = w.split(Regex("[^\\p{L}\\p{N}:.%]+")).filter { it.length >= 2 }
        return parts.size >= 2 && view.text.lineSequence().any { l -> !FIELD.containsMatchIn(l) && Selectors.norm(l).let { n -> parts.all(n::contains) } }
    }

    private val FIELD = Regex("^\\[\\d+] (?:field|password-field)")
}
