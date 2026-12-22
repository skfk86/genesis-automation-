package com.genesis.automation.ui

import kotlinx.serialization.Serializable

@Serializable
enum class ScrollDirection { FORWARD, BACKWARD }

/** The fixed set of things the engine can do on screen. Nothing outside this list is possible. */
sealed interface UiOp {
    /** [byTouch]: a real touch at the element's place, for apps that ignore the click action. */
    data class Tap(val target: UiElement, val byTouch: Boolean = false) : UiOp
    data class SetText(val target: UiElement, val text: String) : UiOp
    data class Scroll(val container: UiElement?, val direction: ScrollDirection) : UiOp
    data object Back : UiOp
    /** Android's home screen. */
    data object Home : UiOp
    /** The keyboard's action key (search, go, next) on [target], after typing in it. */
    data class ImeEnter(val target: UiElement) : UiOp
    /** Opens [packageName]; with [uri], opens that link inside it (for example a chat by phone number). */
    data class LaunchApp(val packageName: String, val fresh: Boolean = false, val uri: String? = null, val share: ShareSpec? = null) : UiOp

    /** Short description for logs. Never includes typed text, which may be private. */
    val summary: String
        get() = when (this) {
            is Tap -> "tap #${target.ref} ${target.visibleLabel ?: target.resourceId ?: target.role}"
            is SetText -> "set_text #${target.ref} (${text.length} chars)"
            is Scroll -> "scroll ${direction.name.lowercase()}"
            Back -> "back"
            Home -> "home"
            is ImeEnter -> "ime_enter #${target.ref}"
            is LaunchApp -> "launch $packageName"
        }
}

@Serializable
data class OpResult(val accepted: Boolean, val detail: String = "")

/**
 * A way to read and drive the screen: AccessibilityService,
 * or a fake in tests. Implementations live outside this pure-Kotlin module.
 */
interface UiBackend {
    val id: String

    /** Null when the backend cannot read the screen right now (service off, screen locked). */
    suspend fun snapshot(): ScreenSnapshot?

    suspend fun perform(op: UiOp): OpResult
}

/** Lets tests run without real waiting. */
interface EngineClock {
    fun nowMillis(): Long
    suspend fun sleep(millis: Long)
}

/** Checked between every step. Set by the stop button, by the user touching the screen, or by a guard. */
interface StopSignal {
    val stopRequested: Boolean
    val reason: String?
}

class MutableStopSignal : StopSignal {
    @Volatile override var stopRequested: Boolean = false
        private set
    @Volatile override var reason: String? = null
        private set

    /** System.nanoTime() of the first stop request, to measure how fast a stop takes effect. */
    @Volatile var requestedAtNanos: Long = 0L
        private set

    fun stop(why: String) {
        if (!stopRequested) requestedAtNanos = System.nanoTime()
        reason = why
        stopRequested = true
    }

    fun reset() {
        stopRequested = false
        requestedAtNanos = 0L
        reason = null
    }
}
