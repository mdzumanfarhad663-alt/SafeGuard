package com.safeguard.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import com.safeguard.app.security.SecureStore
import com.safeguard.app.vpn.Blocklist
import com.safeguard.app.vpn.Stats

class SafeGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            SecureStore.init(this)
            com.safeguard.app.security.StrictMode.init(this)
            Stats.init(this)
            Blocklist.loadAsync(this)
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Protection status", NotificationManager.IMPORTANCE_LOW)
            )
        } catch (e: Exception) {
            Log.e(TAG, "App init failed", e)
        }
    }

    companion object {
        const val TAG = "SafeGuard"
        const val CHANNEL_ID = "safeguard_status"
    }
}
