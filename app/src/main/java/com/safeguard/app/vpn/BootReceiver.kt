package com.safeguard.app.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.safeguard.app.security.SecureStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("SG.Boot", "Received ${intent.action}")
        SecureStore.init(context)
        com.safeguard.app.security.StrictMode.init(context)
        com.safeguard.app.security.StrictMode.sync(context)
        if (!SecureStore.userStopped) VpnController.start(context)
    }
}

class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SecureStore.init(context)
        com.safeguard.app.security.StrictMode.init(context)
        if (!SecureStore.userStopped && !DnsVpnService.running) {
            Log.i("SG.Restart", "Restarting VPN")
            VpnController.start(context)
        }
    }
}
