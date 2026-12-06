package com.safeguard.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.safeguard.app.security.PinManager
import com.safeguard.app.security.SecureStore
import com.safeguard.app.security.StrictMode
import com.safeguard.app.vpn.Blocklist
import com.safeguard.app.vpn.DnsVpnService
import com.safeguard.app.vpn.Stats
import com.safeguard.app.vpn.VpnController

class GuardAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "SG.Access"
        @Volatile var running = false
            private set

        /** Browser package -> view IDs of its address bar. */
        private val BROWSERS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/url_bar_title"
            ),
            "org.mozilla.firefox_beta" to listOf("org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view"),
            "org.mozilla.focus" to listOf("org.mozilla.focus:id/mozac_browser_toolbar_url_view"),
            "com.sec.android.app.sbrowser" to listOf(
                "com.sec.android.app.sbrowser:id/location_bar_edit_text",
                "com.sec.android.app.sbrowser:id/custom_tab_toolbar_url_bar_text"
            ),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar")
        )

        private val PROTECTED_PACKAGES = setOf(
            "com.android.settings", "com.google.android.packageinstaller",
            "com.android.packageinstaller", "com.samsung.android.packageinstaller",
            "com.android.vpndialogs", "com.google.android.permissioncontroller",
            "com.samsung.accessibility", "com.miui.securitycenter", "com.coloros.safecenter",
            "com.oplus.safecenter", "com.huawei.systemmanager"
        )

        /** Words that show a screen that can switch SafeGuard off or remove it. */
        private val DANGER = listOf(
            "uninstall", "force stop", "deactivate", "disconnect", "forget", "turn off",
            "clear storage", "clear data", "use safeguard", "always-on", "device admin",
            "disable", "remove", "stop"
        )

        /** Extra screens blocked while strict mode is active (any app, not only SafeGuard). */
        private val STRICT_SCREENS = listOf(
            "usb debugging", "wireless debugging", "private dns provider hostname",
            "erase all data", "factory data reset", "reset to factory"
        )
    }

    private val main = Handler(Looper.getMainLooper())
    private val lastCheck = HashMap<String, Long>()
    private var lastAction = 0L
    private var lastWatchdog = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        SecureStore.init(applicationContext)
        if (!Blocklist.loaded) Blocklist.loadAsync(applicationContext)
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        try {
            val pkg = e.packageName?.toString() ?: return
            watchdog()
            if (pkg == packageName) return
            val now = System.currentTimeMillis()
            if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                if (now - (lastCheck[pkg] ?: 0L) < 400) return
            }
            lastCheck[pkg] = now
            when {
                BROWSERS.containsKey(pkg) -> checkBrowser(e, pkg)
                pkg in PROTECTED_PACKAGES || pkg.contains("settings") || pkg.contains("packageinstaller") ->
                    checkProtected(pkg)
            }
        } catch (ex: Exception) {
            Log.e(TAG, "event handling failed", ex)
        }
    }

    private fun watchdog() {
        val now = System.currentTimeMillis()
        if (now - lastWatchdog < 60_000) return
        lastWatchdog = now
        StrictMode.sync(applicationContext)
        if (!DnsVpnService.running && !SecureStore.userStopped) {
            Log.i(TAG, "VPN not running, trying to start it")
            VpnController.start(applicationContext)
        }
    }

    private fun checkBrowser(e: AccessibilityEvent, pkg: String) {
        val root = rootInActiveWindow ?: return
        var url: String? = null
        for (id in BROWSERS[pkg].orEmpty()) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val t = nodes?.firstOrNull()?.text?.toString()
            if (!t.isNullOrBlank()) { url = t; break }
        }
        val title = buildString {
            e.text.forEach { append(it).append(' ') }
            e.contentDescription?.let { append(it) }
        }
        val host = url?.let { hostOf(it) }
        val hit = when {
            host != null && Blocklist.isBlocked(host) -> "domain $host"
            else -> Blocklist.keywordHit(url) ?: Blocklist.keywordHit(title)
        }
        if (hit != null) {
            val now = System.currentTimeMillis()
            if (now - lastAction < 1500) return
            lastAction = now
            Log.i(TAG, "Blocked in $pkg ($hit)")
            Stats.increment()
            performGlobalAction(GLOBAL_ACTION_BACK)
            main.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 250)
            toast("Blocked by SafeGuard")
        }
    }

    private fun checkProtected(pkg: String) {
        if (PinManager.isUnlocked()) return
        val root = rootInActiveWindow ?: return
        val sb = StringBuilder()
        collectText(root, sb, intArrayOf(0))
        val text = sb.toString().lowercase()
        val strict = StrictMode.isActive()
        val strictHit = strict && (
            STRICT_SCREENS.any { text.contains(it) } ||
                (pkg == "com.android.vpndialogs" && !text.contains("safeguard"))
            )
        if (!strictHit) {
            if (!text.contains("safeguard")) return
            // Turning ON uninstall protection is always allowed.
            if (text.contains("activate this device admin") && !text.contains("deactivate")) return
            // Setup: reach the VPN page to turn on Always-on, but never App info / uninstall.
            if (PinManager.vpnSetupActive() &&
                listOf("uninstall", "force stop", "clear storage", "clear data", "deactivate").none { text.contains(it) }
            ) return
            if (DANGER.none { text.contains(it) }) return
        }
        val now = System.currentTimeMillis()
        if (now - lastAction < 600) return
        lastAction = now
        Log.i(TAG, "Blocked access to a protected settings screen")
        performGlobalAction(GLOBAL_ACTION_BACK)
        toast("Protected by SafeGuard. Unlock with PIN first.")
    }

    private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, count: IntArray) {
        if (node == null || count[0] > 400) return
        count[0]++
        node.text?.let { sb.append(it).append('\n') }
        node.contentDescription?.let { sb.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), sb, count)
    }

    private fun hostOf(raw: String): String? {
        var s = raw.trim().lowercase()
        if (s.contains(' ')) return null
        s = s.substringAfter("://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        return if (s.contains('.')) s else null
    }

    private fun toast(msg: String) = main.post {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }
}
