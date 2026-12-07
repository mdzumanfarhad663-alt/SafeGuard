package com.safeguard.app.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.safeguard.app.R
import com.safeguard.app.SafeGuardApp
import com.safeguard.app.security.SecureStore
import com.safeguard.app.ui.MainActivity
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Local VPN that only captures DNS. The tun interface owns 10.0.0.2 and routes only
 * 10.0.0.1 (our fake DNS server) plus well-known public DNS IPs, so normal traffic
 * never enters the tunnel.
 */
class DnsVpnService : VpnService() {

    companion object {
        private const val TAG = "SG.Vpn"
        const val ACTION_STOP = "com.safeguard.app.STOP_VPN"
        private const val NOTIF_ID = 1
        private const val VIRTUAL_DNS = "10.0.0.1"
        private val UPSTREAM = listOf("185.228.168.168", "185.228.169.168")

        /** Public DNS IPs routed into the tunnel: DNS on them is filtered, DoH/DoT to them is dropped. */
        private val TRAP_IPS = listOf(
            "8.8.8.8", "8.8.4.4", "1.1.1.1", "1.0.0.1", "1.1.1.2", "1.0.0.2", "1.1.1.3", "1.0.0.3",
            "9.9.9.9", "149.112.112.112", "208.67.222.222", "208.67.220.220",
            "94.140.14.14", "94.140.15.15", "76.76.2.0", "76.76.10.0", "45.90.28.0", "45.90.30.0"
        )

        /** Voice/video calling apps excluded from the VPN. */
        private val CALL_APPS = listOf(
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "com.facebook.mlite",
            "com.skype.raider", "com.viber.voip", "com.imo.android.imoim", "com.imo.android.imoimbeta",
            "com.google.android.apps.tachyon", "com.google.android.dialer", "us.zoom.videomeetings",
            "com.microsoft.teams", "jp.naver.line.android", "com.discord"
        )

        @Volatile var running = false
            private set
        @Volatile var alwaysOn: Boolean? = null
            private set
        @Volatile var lockdown: Boolean? = null
            private set
    }

    private var tun: ParcelFileDescriptor? = null
    private var out: FileOutputStream? = null
    private var worker: Thread? = null
    private var pool: ExecutorService? = null
    private val safeCache = ConcurrentHashMap<String, Pair<List<ByteArray>, Long>>()
    private var lastAlwaysOnCheck = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP && !com.safeguard.app.security.StrictMode.isActive()) {
            Log.i(TAG, "Stop requested by user")
            shutdown()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) Log.w(TAG, "Stop ignored: strict mode active")
        try {
            startInForeground()
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
        }
        if (tun == null) establish()
        return START_STICKY
    }

    private fun startInForeground() {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, SafeGuardApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("SafeGuard is protecting this phone")
            .setContentText("Adult content filter is active")
            .setOngoing(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    private fun establish() {
        try {
            if (!Blocklist.loaded) Blocklist.load(applicationContext)
            val b = Builder()
                .setSession("SafeGuard")
                .addAddress("10.0.0.2", 32)
                .addDnsServer(VIRTUAL_DNS)
                .addRoute(VIRTUAL_DNS, 32)
                .setMtu(1500)
                .setBlocking(true)
            TRAP_IPS.forEach { b.addRoute(it, 32) }
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
            // Calling apps bypass the tunnel: VPN state breaks their call setup ("Connecting...").
            (listOf(packageName) + CALL_APPS).forEach { pkg ->
                try {
                    b.addDisallowedApplication(pkg)
                } catch (_: Exception) {
                    // Package not installed.
                }
            }
            val fd = b.establish()
            if (fd == null) {
                Log.e(TAG, "establish() returned null (VPN permission missing?)")
                stopSelf()
                return
            }
            tun = fd
            followDefaultNetwork()
            out = FileOutputStream(fd.fileDescriptor)
            pool = Executors.newFixedThreadPool(8)
            running = true
            refreshAlwaysOn(force = true)
            worker = Thread({ loop(fd) }, "sg-dns-loop").also { it.start() }
            Log.i(TAG, "VPN established")
        } catch (e: Exception) {
            Log.e(TAG, "establish failed", e)
            shutdown()
            stopSelf()
        }
    }

    private var netCallback: android.net.ConnectivityManager.NetworkCallback? = null

    /** Tells Android which real network carries traffic, so apps see correct network state. */
    private fun followDefaultNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        try {
            setUnderlyingNetworks(cm.activeNetwork?.let { arrayOf(it) })
            val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    setUnderlyingNetworks(arrayOf(network))
                }
                override fun onLost(network: android.net.Network) {
                    setUnderlyingNetworks(null)
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "network tracking failed", e)
        }
    }

    private fun refreshAlwaysOn(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAlwaysOnCheck < 15_000) return
        lastAlwaysOnCheck = now
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                alwaysOn = isAlwaysOn
                lockdown = isLockdownEnabled
            } catch (e: Exception) {
                Log.w(TAG, "always-on check failed", e)
            }
        }
    }

    private fun loop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try {
                input.read(buf)
            } catch (e: Exception) {
                if (running) Log.w(TAG, "tun read ended: ${e.message}")
                break
            }
            if (n <= 0) continue
            refreshAlwaysOn()
            // Packets that are not DNS (e.g. DoH to 1.1.1.1:443) are dropped on purpose.
            val q = DnsPacket.parse(buf, n) ?: continue
            try {
                handle(q)
            } catch (e: Exception) {
                Log.e(TAG, "handle failed for ${q.qname}", e)
            }
        }
    }

    private fun handle(q: DnsQuery) {
        val name = q.qname
        if (name == Blocklist.FIREFOX_CANARY) {
            write(q, DnsPacket.response(q, DnsPacket.RCODE_NXDOMAIN, emptyList()))
            return
        }
        if (Blocklist.isBlocked(name)) {
            Stats.increment()
            Log.d(TAG, "Blocked $name")
            val answers = when (q.qtype) {
                DnsPacket.TYPE_A -> listOf(DnsPacket.TYPE_A to ByteArray(4))
                DnsPacket.TYPE_AAAA -> listOf(DnsPacket.TYPE_AAAA to ByteArray(16))
                else -> emptyList()
            }
            write(q, DnsPacket.response(q, DnsPacket.RCODE_OK, answers, 60))
            return
        }
        val safe = Blocklist.safeSearchTarget(name)
        pool?.execute {
            try {
                if (safe != null) answerSafeSearch(q, safe) else forward(q)
            } catch (e: Exception) {
                Log.e(TAG, "upstream failed for $name", e)
                write(q, DnsPacket.response(q, DnsPacket.RCODE_SERVFAIL, emptyList()))
            }
        }
    }

    private fun query(payload: ByteArray): ByteArray? {
        for (server in UPSTREAM) {
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 3000
                    val addr = InetAddress.getByName(server)
                    s.send(DatagramPacket(payload, payload.size, addr, 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    return rb.copyOf(rp.length)
                }
            } catch (e: Exception) {
                Log.w(TAG, "upstream $server failed: ${e.message}")
            }
        }
        return null
    }

    private fun forward(q: DnsQuery) {
        val resp = query(q.dns)
        write(q, resp ?: DnsPacket.response(q, DnsPacket.RCODE_SERVFAIL, emptyList()))
    }

    /** Answers google/youtube/bing with the IPs of their SafeSearch hosts. */
    private fun answerSafeSearch(q: DnsQuery, target: String) {
        if (q.qtype != DnsPacket.TYPE_A) {
            // No IPv6/other answers: clients fall back to the IPv4 SafeSearch address.
            write(q, DnsPacket.response(q, DnsPacket.RCODE_OK, emptyList()))
            return
        }
        val now = System.currentTimeMillis()
        var ips = safeCache[target]?.takeIf { it.second > now }?.first
        if (ips == null) {
            val resp = query(DnsPacket.buildQuery(target, DnsPacket.TYPE_A))
            ips = resp?.let { DnsPacket.answersOfType(it, DnsPacket.TYPE_A) } ?: emptyList()
            if (ips.isNotEmpty()) safeCache[target] = ips to now + 5 * 60_000
        }
        if (ips.isEmpty()) {
            write(q, DnsPacket.response(q, DnsPacket.RCODE_SERVFAIL, emptyList()))
            return
        }
        write(q, DnsPacket.response(q, DnsPacket.RCODE_OK, ips.map { DnsPacket.TYPE_A to it }, 300))
    }

    private fun write(q: DnsQuery, dns: ByteArray) {
        val o = out ?: return
        try {
            synchronized(o) { o.write(DnsPacket.wrap(q, dns)) }
        } catch (e: Exception) {
            Log.w(TAG, "tun write failed: ${e.message}")
        }
    }

    private fun shutdown() {
        running = false
        netCallback?.let { cb ->
            try {
                getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            } catch (_: Exception) { }
        }
        netCallback = null
        worker?.interrupt(); worker = null
        pool?.shutdownNow(); pool = null
        try { tun?.close() } catch (_: Exception) { }
        tun = null; out = null
    }

    override fun onRevoke() {
        Log.w(TAG, "VPN revoked (another VPN started or user disconnected)")
        shutdown()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        shutdown()
        if (!SecureStore.userStopped) VpnController.scheduleRestart(this)
        super.onDestroy()
    }
}
