package com.safeguard.app.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.safeguard.app.admin.DeviceOwner

/**
 * Time-locked strict mode. While active, the PIN cannot stop protection, unlock protected
 * screens or remove custom entries. There is no override.
 *
 * Time is counted with the monotonic clock (elapsedRealtime) plus the boot count, so changing
 * the phone's date/time cannot shorten it. Time while the phone is switched off is not counted.
 */
object StrictMode {
    private const val TAG = "SG.Strict"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    const val MAX_DAYS = 365

    private lateinit var appCtx: Context
    private val p get() = SecureStore.prefs

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    private fun bootCount(): Int = try {
        Settings.Global.getInt(appCtx.contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (_: Exception) { -1 }

    @Synchronized
    fun remainingMs(): Long {
        if (!::appCtx.isInitialized) return 0
        val rem = p.getLong("strict_rem", 0)
        if (rem <= 0) return 0
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val lastBoot = p.getInt("strict_boot", -2)
        val lastElapsed = p.getLong("strict_el", 0)
        val sameBoot = boot == lastBoot && now >= lastElapsed
        val passed = if (sameBoot) now - lastElapsed else now
        val left = maxOf(0L, rem - passed)
        if (!sameBoot || passed >= 30_000 || left == 0L) {
            p.edit().putLong("strict_rem", left).putLong("strict_el", now).putInt("strict_boot", boot).apply()
        }
        return left
    }

    fun isActive(): Boolean = remainingMs() > 0

    fun start(ctx: Context, days: Int) {
        require(days in 1..MAX_DAYS)
        p.edit()
            .putLong("strict_rem", days * DAY_MS)
            .putLong("strict_el", SystemClock.elapsedRealtime())
            .putInt("strict_boot", bootCount())
            .apply()
        PinManager.lockNow()
        SecureStore.userStopped = false
        Log.i(TAG, "Strict mode started for $days days")
        sync(ctx)
    }

    /** Applies or clears Device Owner policies when strict mode starts or ends. */
    fun sync(ctx: Context) {
        try {
            if (!DeviceOwner.isOwner(ctx)) return
            DeviceOwner.forceAlwaysOnVpn(ctx)
            val active = isActive()
            if (p.getBoolean("strict_policies", false) != active) {
                DeviceOwner.setStrictPolicies(ctx, active)
                p.edit().putBoolean("strict_policies", active).apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "sync failed", e)
        }
    }

    fun formatLeft(ms: Long): String {
        val totalMin = ms / 60_000
        val d = totalMin / (60 * 24)
        val h = (totalMin / 60) % 24
        val m = totalMin % 60
        return when {
            d > 0 -> "${d}d ${h}h"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }
}
