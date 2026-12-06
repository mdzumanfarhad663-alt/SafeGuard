package com.safeguard.app.vpn

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.safeguard.app.security.SecureStore

object VpnController {
    private const val TAG = "SG.VpnCtl"

    /** Starts the VPN if permission was already granted. Returns false if the consent dialog is needed. */
    fun start(ctx: Context): Boolean {
        return try {
            if (VpnService.prepare(ctx) != null) {
                Log.w(TAG, "VPN permission not granted yet")
                return false
            }
            ContextCompat.startForegroundService(ctx, Intent(ctx, DnsVpnService::class.java))
            true
        } catch (e: Exception) {
            Log.e(TAG, "start failed", e)
            false
        }
    }

    fun stop(ctx: Context) {
        if (com.safeguard.app.security.StrictMode.isActive()) {
            Log.w(TAG, "Stop refused: strict mode active")
            return
        }
        SecureStore.userStopped = true
        try {
            ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } catch (e: Exception) {
            Log.e(TAG, "stop failed", e)
        }
    }

    fun scheduleRestart(ctx: Context) {
        try {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                ctx, 7, Intent(ctx, RestartReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 5_000, pi)
            Log.i(TAG, "Restart scheduled")
        } catch (e: Exception) {
            Log.e(TAG, "scheduleRestart failed", e)
        }
    }
}
