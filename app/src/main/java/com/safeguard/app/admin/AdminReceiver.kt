package com.safeguard.app.admin

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Log.i(TAG, "Device admin enabled")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Turning this off lets SafeGuard be uninstalled and removes protection."

    override fun onDisabled(context: Context, intent: Intent) {
        Log.w(TAG, "Device admin disabled")
    }

    companion object {
        private const val TAG = "SG.Admin"
        fun component(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
        /** Turns off uninstall protection. Not possible while SafeGuard is Device Owner. */
        fun deactivate(ctx: Context): Boolean = try {
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            if (dpm == null || dpm.isDeviceOwnerApp(ctx.packageName)) false
            else { dpm.removeActiveAdmin(component(ctx)); true }
        } catch (e: Exception) {
            Log.e(TAG, "deactivate failed", e); false
        }

        fun isActive(ctx: Context): Boolean =
            ctx.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(component(ctx)) == true
    }
}
