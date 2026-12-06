package com.safeguard.app.admin

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log

/**
 * Extra protection when SafeGuard is the Device Owner (set once with ADB:
 * adb shell dpm set-device-owner com.safeguard.app/.admin.AdminReceiver).
 */
object DeviceOwner {
    private const val TAG = "SG.Owner"
    const val ADB_COMMAND = "adb shell dpm set-device-owner com.safeguard.app/.admin.AdminReceiver"

    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    fun isOwner(ctx: Context): Boolean = try {
        dpm(ctx)?.isDeviceOwnerApp(ctx.packageName) == true
    } catch (_: Exception) { false }

    /** Restrictions applied only while strict mode is active. */
    private fun strictRestrictions(): List<String> {
        val list = mutableListOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_DEBUGGING_FEATURES,
            UserManager.DISALLOW_CONFIG_VPN,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_USB_FILE_TRANSFER
        )
        if (Build.VERSION.SDK_INT >= 29) list.add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        return list
    }

    fun setStrictPolicies(ctx: Context, on: Boolean) {
        val dpm = dpm(ctx) ?: return
        val admin = AdminReceiver.component(ctx)
        try {
            dpm.setUninstallBlocked(admin, ctx.packageName, on)
        } catch (e: Exception) {
            Log.e(TAG, "setUninstallBlocked failed", e)
        }
        for (r in strictRestrictions()) {
            try {
                if (on) dpm.addUserRestriction(admin, r) else dpm.clearUserRestriction(admin, r)
            } catch (e: Exception) {
                Log.e(TAG, "restriction $r failed", e)
            }
        }
        Log.i(TAG, "Strict policies ${if (on) "applied" else "cleared"}")
    }

    /** Device Owner can force SafeGuard as always-on VPN with lockdown. */
    fun forceAlwaysOnVpn(ctx: Context) {
        try {
            val dpm = dpm(ctx) ?: return
            val admin = AdminReceiver.component(ctx)
            if (dpm.getAlwaysOnVpnPackage(admin) != ctx.packageName) {
                dpm.setAlwaysOnVpnPackage(admin, ctx.packageName, true)
                Log.i(TAG, "Always-on VPN with lockdown set")
            }
        } catch (e: Exception) {
            Log.e(TAG, "setAlwaysOnVpnPackage failed", e)
        }
    }

    /** Removes Device Owner. Refused while strict mode is active. */
    @Suppress("DEPRECATION") // clearDeviceOwnerApp has no non-wipe replacement
    fun remove(ctx: Context): Boolean {
        if (com.safeguard.app.security.StrictMode.isActive()) return false
        return try {
            val dpm = dpm(ctx) ?: return false
            val admin = AdminReceiver.component(ctx)
            setStrictPolicies(ctx, false)
            try { dpm.setAlwaysOnVpnPackage(admin, null, false) } catch (_: Exception) { }
            dpm.clearDeviceOwnerApp(ctx.packageName)
            Log.i(TAG, "Device Owner removed")
            true
        } catch (e: Exception) {
            Log.e(TAG, "remove failed", e)
            false
        }
    }
}
