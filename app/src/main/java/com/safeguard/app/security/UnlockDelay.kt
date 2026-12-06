package com.safeguard.app.security

import android.os.SystemClock
import android.util.Log

/**
 * Cooling-off period for actions that weaken protection. The user asks, waits the delay,
 * then confirms with the PIN within [CONFIRM_WINDOW_MS]. Timing uses the monotonic clock,
 * so changing the phone's date/time does not skip the wait. A reboot cancels the request.
 */
object UnlockDelay {
    private const val TAG = "SG.Delay"
    const val DEFAULT_MIN = 30
    const val CONFIRM_WINDOW_MS = 10 * 60_000L
    val CHOICES = listOf(0, 5, 15, 30, 60)

    enum class Action(val label: String) {
        STOP("Stop protection"),
        UNLOCK("Unlock for 5 minutes"),
        UNINSTALL_OFF("Turn off uninstall protection"),
        DELAY_DOWN("Shorten unlock delay")
    }

    sealed class State {
        object None : State()
        data class Waiting(val action: Action, val leftMs: Long, val extra: Int) : State()
        data class Ready(val action: Action, val expiresInMs: Long, val extra: Int) : State()
    }

    private val p get() = SecureStore.prefs

    var delayMinutes: Int
        get() = p.getInt("delay_min", DEFAULT_MIN)
        private set(v) = p.edit().putInt("delay_min", v).apply()

    /** A longer delay applies at once. A shorter one must itself wait out the current delay. */
    fun changeDelay(minutes: Int): Boolean {
        if (minutes >= delayMinutes) { delayMinutes = minutes; return true }
        request(Action.DELAY_DOWN, minutes)
        return false
    }

    fun request(action: Action, extra: Int = 0) {
        p.edit()
            .putString("pending_action", action.name)
            .putInt("pending_extra", extra)
            .putLong("pending_el", SystemClock.elapsedRealtime())
            .putInt("pending_boot", StrictMode.bootCount())
            .putLong("pending_delay", delayMinutes * 60_000L)
            .apply()
        Log.i(TAG, "Requested $action, delay $delayMinutes min")
    }

    fun cancel() = p.edit().remove("pending_action").apply()

    fun state(): State {
        val name = p.getString("pending_action", null) ?: return State.None
        val action = try { Action.valueOf(name) } catch (_: Exception) { cancel(); return State.None }
        val now = SystemClock.elapsedRealtime()
        val start = p.getLong("pending_el", 0)
        if (p.getInt("pending_boot", -2) != StrictMode.bootCount() || now < start) {
            cancel(); return State.None
        }
        val passed = now - start
        val delay = p.getLong("pending_delay", DEFAULT_MIN * 60_000L)
        val extra = p.getInt("pending_extra", 0)
        return when {
            passed < delay -> State.Waiting(action, delay - passed, extra)
            passed < delay + CONFIRM_WINDOW_MS -> State.Ready(action, delay + CONFIRM_WINDOW_MS - passed, extra)
            else -> { cancel(); State.None }
        }
    }

    /** Called after the PIN is confirmed. Returns the action to run, or null if not ready. */
    fun consume(): Pair<Action, Int>? {
        val s = state()
        if (s !is State.Ready) return null
        cancel()
        if (s.action == Action.DELAY_DOWN) delayMinutes = s.extra
        return s.action to s.extra
    }
}
