package com.safeguard.app.ui

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.safeguard.app.accessibility.GuardAccessibilityService
import com.safeguard.app.admin.AdminReceiver
import com.safeguard.app.security.SecureStore
import com.safeguard.app.security.StrictMode
import com.safeguard.app.admin.DeviceOwner
import com.safeguard.app.vpn.DnsVpnService

data class Status(
    val vpn: Boolean,
    val alwaysOn: Boolean,
    val alwaysOnDetectable: Boolean,
    val accessibility: Boolean,
    val admin: Boolean,
    val battery: Boolean,
    val strictLeftMs: Long,
    val deviceOwner: Boolean
) {
    val protected get() = vpn && accessibility
    val strict get() = strictLeftMs > 0
    val allDone get() = vpn && alwaysOn && accessibility && admin && battery
}

object SystemStatus {
    fun read(ctx: Context): Status {
        val detectable = Build.VERSION.SDK_INT >= 29
        val alwaysOn = if (detectable) {
            DnsVpnService.running && DnsVpnService.alwaysOn == true && DnsVpnService.lockdown == true
        } else SecureStore.alwaysOnConfirmed
        return Status(
            vpn = DnsVpnService.running,
            alwaysOn = alwaysOn,
            alwaysOnDetectable = detectable,
            accessibility = accessibilityEnabled(ctx),
            admin = AdminReceiver.isActive(ctx),
            battery = ctx.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(ctx.packageName) == true,
            strictLeftMs = StrictMode.remainingMs(),
            deviceOwner = DeviceOwner.isOwner(ctx)
        )
    }

    private fun accessibilityEnabled(ctx: Context): Boolean {
        val s = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Exception) { null }
        return GuardAccessibilityService.running || (s?.contains("${ctx.packageName}/") == true)
    }
}
