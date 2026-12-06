package com.safeguard.app.security

import android.os.SystemClock
import android.util.Log

/**
 * Cooling-off period for actions that weaken protection. The user asks, waits the delay,
 * then confirms with the PIN inside the confirm window.
 *
 * The wait is counted on the monotonic clock and carried across reboots (time while the
 * phone is off is not counted), so changing the date/time or restarting cannot skip it.
 */
object UnlockDelay {
    private const val TAG = "SG.Delay"
    const val DEFAULT_MIN = 30
    const val MAX_MIN = 30 * 24 * 60 // 30 days
    val PRESETS = listOf(0, 30, 60, 24 * 60, 7 * 24 * 60) // off, 30 min, 1 h, 1 day, 7 days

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
        private set(v) = p.edit().putInt("delay_min", v.coerceIn(0, MAX_MIN)).apply()

    /** Short delays get 10 minutes to confirm; long ones get 24 hours so the moment is not missed. */
    private fun confirmWindowMs(delayMs: Long) = if (delayMs <= 60 * 60_000L) 10 * 60_000L else 24 * 60 * 60_000L

    /** A longer delay applies at once. A shorter one must itself wait out the current delay. */
    fun changeDelay(minutes: Int): Boolean {
        val m = minutes.coerceIn(0, MAX_MIN)
        if (m >= delayMinutes) { delayMinutes = m; return true }
        request(Action.DELAY_DOWN, m)
        return false
    }

    fun request(action: Action, extra: Int = 0) {
        p.edit()
            .putString("pending_action", action.name)
            .putInt("pending_extra", extra)
            .putLong("pending_passed", 0)
            .putLong("pending_el", SystemClock.elapsedRealtime())
            .putInt("pending_boot", StrictMode.bootCount())
            .putLong("pending_delay", delayMinutes * 60_000L)
            .apply()
        Log.i(TAG, "Requested $action, delay $delayMinutes min")
    }

    fun cancel() = p.edit().remove("pending_action").apply()

    /** Total waited time, carried across reboots. */
    @Synchronized
    private fun passedMs(): Long {
        val now = SystemClock.elapsedRealtime()
        val boot = StrictMode.bootCount()
        val stored = p.getLong("pending_passed", 0)
        val lastEl = p.getLong("pending_el", 0)
        val sameBoot = p.getInt("pending_boot", -2) == boot && now >= lastEl
        val total = stored + if (sameBoot) now - lastEl else now
        if (!sameBoot || now - lastEl >= 30_000) {
            p.edit().putLong("pending_passed", total).putLong("pending_el", now).putInt("pending_boot", boot).apply()
        }
        return total
    }

    fun state(): State {
        val name = p.getString("pending_action", null) ?: return State.None
        val action = try { Action.valueOf(name) } catch (_: Exception) { cancel(); return State.None }
        val passed = passedMs()
        val delay = p.getLong("pending_delay", DEFAULT_MIN * 60_000L)
        val window = confirmWindowMs(delay)
        val extra = p.getInt("pending_extra", 0)
        return when {
            passed < delay -> State.Waiting(action, delay - passed, extra)
            passed < delay + window -> State.Ready(action, delay + window - passed, extra)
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

    fun format(minutes: Int): String = when {
        minutes == 0 -> "off"
        minutes % (24 * 60) == 0 -> "${minutes / (24 * 60)} day" + if (minutes / (24 * 60) == 1) "" else "s"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "$minutes min"
    }

    fun formatLeft(ms: Long): String {
        val s = ms / 1000
        val d = s / 86400
        val h = (s / 3600) % 24
        val m = (s / 60) % 60
        val sec = s % 60
        return when {
            d > 0 -> "${d}d ${h}h ${m}m"
            h > 0 -> "%d:%02d:%02d".format(h, m, sec)
            else -> "%d:%02d".format(m, sec)
        }
    }
}
