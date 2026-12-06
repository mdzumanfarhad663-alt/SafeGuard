package com.safeguard.app.ui

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import com.safeguard.app.admin.AdminReceiver
import com.safeguard.app.security.PinManager
import com.safeguard.app.security.SecureStore
import com.safeguard.app.vpn.Stats
import com.safeguard.app.vpn.VpnController

class MainActivity : ComponentActivity() {

    private val refresh = mutableIntStateOf(0)

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            SecureStore.userStopped = false
            VpnController.start(this)
        } else {
            Toast.makeText(this, "VPN permission is needed for protection", Toast.LENGTH_LONG).show()
        }
        bump()
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            SafeGuardTheme {
                AppRoot(refreshKey = refresh.intValue, actions = actions)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Stats.refresh()
        com.safeguard.app.security.StrictMode.sync(this)
        bump()
        // Status updates arrive a moment after the service starts.
        window.decorView.postDelayed({ bump() }, 1200)
    }

    private fun bump() { refresh.intValue++ }

    /** Opening a setting from the checklist for an unfinished step grants a short unlock window. */
    private fun openSetting(intent: Intent, grantSetupWindow: Boolean) {
        if (grantSetupWindow && intent.action == Settings.ACTION_VPN_SETTINGS) PinManager.grantVpnSetup()
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("SG.Main", "Cannot open setting", e)
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) { }
        }
    }

    val actions = object : UiActions {
        override fun startVpn() {
            SecureStore.userStopped = false
            val consent = try { VpnService.prepare(this@MainActivity) } catch (e: Exception) { null }
            if (consent != null) vpnConsent.launch(consent) else VpnController.start(this@MainActivity)
            window.decorView.postDelayed({ bump() }, 800)
        }

        override fun stopVpn() {
            VpnController.stop(this@MainActivity)
            window.decorView.postDelayed({ bump() }, 800)
        }

        override fun openVpnSettings(grant: Boolean) =
            openSetting(Intent(Settings.ACTION_VPN_SETTINGS), grant)

        override fun openAccessibility(grant: Boolean) =
            openSetting(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), grant)

        override fun requestAdmin(grant: Boolean) {
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this@MainActivity))
                .putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Stops SafeGuard from being uninstalled without the PIN."
                )
            openSetting(i, grant)
        }

        override fun openBattery(grant: Boolean) {
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:$packageName"))
            openSetting(i, grant)
        }

        override fun deactivateAdmin() {
            if (!AdminReceiver.deactivate(this@MainActivity)) {
                Toast.makeText(this@MainActivity, "Could not turn off uninstall protection", Toast.LENGTH_LONG).show()
            }
            window.decorView.postDelayed({ bump() }, 500)
        }

        override fun refresh() = bump()
    }
}

interface UiActions {
    fun startVpn()
    fun stopVpn()
    fun openVpnSettings(grant: Boolean)
    fun openAccessibility(grant: Boolean)
    fun requestAdmin(grant: Boolean)
    fun openBattery(grant: Boolean)
    fun deactivateAdmin()
    fun refresh()
}
