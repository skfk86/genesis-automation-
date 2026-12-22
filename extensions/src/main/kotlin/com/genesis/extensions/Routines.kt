package com.genesis.extensions

import com.genesis.automation.ui.ActionRisk
import com.genesis.automation.ui.RiskGuard
import com.genesis.automation.ui.RiskVerdict
import com.genesis.automation.ui.ScreenSnapshot
import com.genesis.automation.ui.ScreenText
import com.genesis.automation.ui.ScrollDirection
import com.genesis.automation.ui.UiElement
import com.genesis.automation.ui.UiOp
import com.genesis.automation.ui.normalizedForMatch
import kotlinx.serialization.Serializable

/**
 * One step of a saved routine, found again by what it looks like (words, id, kind), never by
 * its number on an old screen.
 */
@Serializable
data class RoutineStep(
    val action: String,
    val app: String? = null,
    val appLabel: String? = null,
    val label: String? = null,
    val resourceId: String? = null,
    val editable: Boolean = false,
    val text: String? = null,
    val submit: Boolean = false,
    val down: Boolean = true,
    val seconds: Int = 0,
    val risk: String = ActionRisk.NONE.name,
)

/** A task the phone operator finished once, replayed later without the AI (fast, free, works offline). */
@Serializable
data class Routine(val name: String, val goal: String, val steps: List<RoutineStep>, val createdAt: Long = 0, val runs: Int = 0)

object Routines {
    /** The saved routine this request names or repeats, if any. */
    fun match(request: String, routines: List<Routine>): Routine? {
        val q = request.normalizedForMatch().trim('.', '!', '؟', '?', ' ')
        val cleaned = q.removePrefix("شغل ").removePrefix("شغّل ").removePrefix("نفذ ").removePrefix("نفّذ ")
            .removePrefix("روتين ").removePrefix("الروتين ").trim()
        return routines.firstOrNull { it.goal.normalizedForMatch().trim('.', '!', '؟', '?', ' ') == q }
            ?: routines.firstOrNull { it.name.normalizedForMatch() == cleaned }
    }
}

/**
 * Replays a [Routine] step by step on the live screen. Each element is looked for again by its
 * words and id (waiting a little for the app to draw); risky steps still ask the person. Returns a
 * failure as soon as a step cannot be found, so the caller can hand the goal to the AI instead.
 */
class RoutinePlayer(private val tries: Int = 6) {

    suspend fun play(routine: Routine, host: PhoneHost): PhoneResult {
        routine.steps.forEachIndexed { i, s ->
            if (host.stopped()) return PhoneResult(false, "أوقفتُ الروتين.", i, stopped = true)
            val label = when (s.action) {
                "open_app" -> "أفتح «${s.appLabel ?: s.app}»"
                "tap" -> "أضغط «${s.label?.take(40) ?: "زر"}»"
                "type" -> "أكتب «${s.text?.take(40).orEmpty()}»"
                "scroll" -> if (s.down) "أمرّر للأسفل" else "أمرّر للأعلى"
                "back" -> "أرجع للخلف"
                "home" -> "الشاشة الرئيسية"
                else -> "أنتظر"
            }
            host.onStep(label, i + 1)
            val ok = step(s, host)
            host.onStepDone(ok == null)
            if (ok != null) return PhoneResult(false, "توقف الروتين عند الخطوة ${i + 1} ($label): $ok", i + 1, stopped = ok == STOPPED)
            host.sleep(if (s.action == "open_app") 1_200 else 450)
        }
        return PhoneResult(true, "نفّذتُ الروتين «${routine.name}» (${routine.steps.size} خطوات).", routine.steps.size)
    }

    /** Null when the step worked, else why not. */
    private suspend fun step(s: RoutineStep, host: PhoneHost): String? = when (s.action) {
        "open_app" -> {
            val pkg = s.app ?: return "no app"
            if (RiskGuard.assess(ActionRisk.NONE, pkg, null, ownPackage = host.ownPackage) is RiskVerdict.Blocked) "blocked app"
            else StepCheck.open(host, pkg, s.appLabel ?: pkg).let { if (it.ok) null else "التطبيق ما فتح" }
        }
        "tap" -> {
            val (snap, e) = find(s, host) ?: return "لم أجد «${s.label ?: s.resourceId}» على الشاشة"
            when (val v = RiskGuard.assess(ActionRisk.valueOf(s.risk), snap.packageName, e.visibleLabel, ownPackage = host.ownPackage)) {
                is RiskVerdict.Blocked -> v.reason
                is RiskVerdict.Ok -> if (v.risk.needsConfirm && !host.confirm(v.risk, "أضغط «${e.visibleLabel ?: "زر"}»")) STOPPED
                    else if (host.perform(UiOp.Tap(e)).accepted) null else "تعذّر الضغط"
            }
        }
        "type" -> {
            val (snap, e) = find(s, host) ?: return "لم أجد حقل الكتابة"
            val text = s.text.orEmpty()
            val v = RiskGuard.assess(ActionRisk.valueOf(s.risk), snap.packageName, if (s.submit) e.visibleLabel else null, ownPackage = host.ownPackage)
            when {
                e.password -> "حقل كلمة مرور"
                v is RiskVerdict.Blocked -> v.reason
                s.submit && v is RiskVerdict.Ok && v.risk.needsConfirm && !host.confirm(v.risk, "أكتب «$text» ثم أضغط زر الإدخال") -> STOPPED
                !StepCheck.type(host, e, text).ok -> "تعذّرت الكتابة"
                else -> {
                    if (s.submit) {
                        host.sleep(250)
                        host.perform(UiOp.ImeEnter(host.snapshot()?.elements?.firstOrNull { it.editable && it.bounds == e.bounds } ?: e))
                    }
                    null
                }
            }
        }
        "scroll" -> if (host.perform(UiOp.Scroll(null, if (s.down) ScrollDirection.FORWARD else ScrollDirection.BACKWARD)).accepted) null else "تعذّر التمرير"
        "back" -> if (host.perform(UiOp.Back).accepted) null else "تعذّر الرجوع"
        "home" -> if (host.perform(UiOp.Home).accepted) null else "تعذّر"
        "wait" -> { host.sleep(s.seconds.coerceIn(1, 5) * 1_000L); null }
        else -> "خطوة غير معروفة"
    }

    /** The element this step means, on the live screen, waiting for the app to show it. */
    private suspend fun find(s: RoutineStep, host: PhoneHost): Pair<ScreenSnapshot, UiElement>? {
        repeat(tries) { attempt ->
            val snap = host.snapshot()
            if (snap != null) {
                val pool = snap.visibleElements.filter { it.enabled && (!s.editable || it.editable) }
                val byLabel = s.label?.let { l -> pool.filter { it.visibleLabel?.let(ScreenText::maskCodes) == l } }.orEmpty()
                val hit = byLabel.firstOrNull { s.resourceId == null || it.resourceId == s.resourceId }
                    ?: byLabel.singleOrNull()
                    ?: s.resourceId?.let { id -> pool.filter { it.resourceId == id }.singleOrNull() }
                    ?: if (s.editable) pool.singleOrNull { it.editable } ?: pool.firstOrNull { it.editable && it.focused } else null
                if (hit != null) return snap to hit
            }
            if (attempt < tries - 1) host.sleep(500)
        }
        return null
    }

    companion object {
        const val STOPPED = "رفضتَ هذه الخطوة"
    }
}

/** Something that happens on the phone and starts one of the owner's commands. */
@Serializable
enum class TriggerEvent(val arabic: String) {
    NOTIFICATION("عند وصول إشعار"),
    CHARGING("عند توصيل الشاحن"),
    UNPLUGGED("عند فصل الشاحن"),
    BATTERY_LOW("عندما تضعف البطارية"),
    WIFI_CONNECTED("عند الاتصال بالواي فاي"),
    ;

    companion object {
        fun parse(s: String?): TriggerEvent? = when (s?.trim()?.lowercase()) {
            "notification", "message" -> NOTIFICATION
            "charging", "charger_connected", "power_connected" -> CHARGING
            "unplugged", "charger_disconnected", "power_disconnected" -> UNPLUGGED
            "battery_low", "low_battery" -> BATTERY_LOW
            "wifi", "wifi_connected" -> WIFI_CONNECTED
            else -> null
        }
    }
}

/**
 * "When X happens, do Y". [command] is the owner's own words and the only thing that runs: the
 * text of the notification that fired it is never added, so a message cannot steer the agent.
 */
@Serializable
data class Trigger(
    val id: Long,
    val event: TriggerEvent,
    val command: String,
    /** NOTIFICATION only: the app's package (null = any app) and words the sender/title must contain. */
    val app: String? = null,
    val appLabel: String? = null,
    val from: String? = null,
    val enabled: Boolean = true,
    val lastFired: Long = 0,
) {
    fun describe(): String = buildString {
        append(event.arabic)
        if (event == TriggerEvent.NOTIFICATION) {
            appLabel?.let { append(" من ").append(it) }
            from?.let { append(" (").append(it).append(")") }
        }
        append(" ← ").append(command)
    }
}

object Triggers {
    /** At most one run per trigger in this time, so a burst of notifications cannot loop the agent. */
    const val COOLDOWN_MS = 5 * 60_000L
    const val MAX = 10

    /** The triggers this event fires now (enabled, matching, cooled down). */
    fun firing(all: List<Trigger>, event: TriggerEvent, now: Long, pkg: String? = null, title: String? = null): List<Trigger> =
        all.filter { t ->
            t.enabled && t.event == event && now - t.lastFired >= COOLDOWN_MS &&
                (event != TriggerEvent.NOTIFICATION || (
                    (t.app == null || t.app == pkg) &&
                        (t.from.isNullOrBlank() || title?.normalizedForMatch()?.contains(t.from.normalizedForMatch()) == true)))
        }
}

/** Builds the routine steps from what the phone operator did (only the steps that worked). */
internal fun traceStep(call: ToolCall, target: UiElement?, appPkg: String?, appLabel: String?, risk: ActionRisk): RoutineStep? {
    val a = call.args
    fun s(k: String) = a[k]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
    return when (call.name) {
        "open_app" -> appPkg?.let { RoutineStep("open_app", app = it, appLabel = appLabel) }
        "tap" -> target?.let { RoutineStep("tap", label = it.visibleLabel?.let(ScreenText::maskCodes), resourceId = it.resourceId, risk = risk.name) }
        "type_text" -> target?.let {
            RoutineStep("type", label = it.visibleLabel?.takeIf { _ -> it.text.isNullOrBlank() }, resourceId = it.resourceId, editable = true,
                text = s("text"), submit = s("submit") == "true", risk = risk.name)
        }
        "scroll" -> RoutineStep("scroll", down = s("direction")?.lowercase() != "up")
        "back" -> RoutineStep("back")
        "home" -> RoutineStep("home")
        "wait" -> RoutineStep("wait", seconds = s("seconds")?.toIntOrNull() ?: 2)
        else -> null
    }
}
