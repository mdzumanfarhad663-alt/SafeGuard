package com.safeguard.app.vpn

import android.content.Context
import android.util.Log
import com.safeguard.app.security.SecureStore
import kotlin.concurrent.thread

object Blocklist {
    private const val TAG = "SG.Blocklist"

    @Volatile private var domains: Set<String> = emptySet()
    @Volatile private var custom: Set<String> = emptySet()
    @Volatile var keywords: List<String> = emptyList()
        private set
    @Volatile var loaded = false
        private set

    /** DNS-over-HTTPS / DNS bypass endpoints. Blocking them forces browsers back to system DNS. */
    val BYPASS_DOMAINS = setOf(
        "dns.google", "dns.google.com", "8.8.8.8.in-addr.arpa",
        "cloudflare-dns.com", "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
        "1dot1dot1dot1.cloudflare-dns.com", "one.one.one.one", "security.cloudflare-dns.com",
        "family.cloudflare-dns.com", "doh.opendns.com", "doh.familyshield.opendns.com",
        "dns.quad9.net", "dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net",
        "dns.adguard.com", "dns.adguard-dns.com", "dns-unfiltered.adguard.com",
        "doh.dns.sb", "dns.nextdns.io", "doh.xfinity.com", "dns.controld.com",
        "freedns.controld.com", "doh.mullvad.net", "dns.mullvad.net", "doh.libredns.gr",
        "dns.alidns.com", "doh.pub", "doh.360.cn", "ordns.he.net", "doh.cleanbrowsing.org",
        "dns.twnic.tw", "doh.applied-privacy.net", "dns.digitale-gesellschaft.ch"
    )

    /** Firefox canary domain: NXDOMAIN tells Firefox to disable its built-in DoH. */
    const val FIREFOX_CANARY = "use-application-dns.net"

    private val GOOGLE = Regex("^(www\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$")
    private val YOUTUBE = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "youtubei.googleapis.com",
        "youtube.googleapis.com", "www.youtube-nocookie.com"
    )
    private val BING = setOf("bing.com", "www.bing.com")
    private val DDG = setOf("duckduckgo.com", "www.duckduckgo.com")

    fun loadAsync(ctx: Context) {
        val app = ctx.applicationContext
        thread(name = "sg-blocklist") { load(app) }
    }

    @Synchronized
    fun load(ctx: Context) {
        try {
            val set = HashSet<String>(90_000)
            ctx.assets.open("blocklist.txt").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val d = l.trim().lowercase()
                    if (d.isNotEmpty() && !d.startsWith("#")) set.add(d)
                }
            }
            domains = set
            val kw = ArrayList<String>()
            ctx.assets.open("keywords.txt").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val k = l.trim().lowercase()
                    if (k.isNotEmpty() && !k.startsWith("#")) kw.add(k)
                }
            }
            kw.addAll(SecureStore.customKeywords.map { it.lowercase() })
            keywords = kw.distinct()
            custom = SecureStore.customDomains.map { it.lowercase() }.toSet()
            loaded = true
            Log.i(TAG, "Loaded ${set.size} domains, ${keywords.size} keywords, ${custom.size} custom")
        } catch (e: Exception) {
            Log.e(TAG, "Blocklist load failed", e)
        }
    }

    fun reloadCustom() {
        custom = SecureStore.customDomains.map { it.lowercase() }.toSet()
        val base = keywords.toMutableSet()
        base.addAll(SecureStore.customKeywords.map { it.lowercase() })
        keywords = base.toList()
    }

    fun reloadKeywords(ctx: Context) = thread { load(ctx.applicationContext) }

    /** True if the domain or any parent domain is on a block list. */
    fun isBlocked(domain: String): Boolean {
        var d = domain.trimEnd('.').lowercase()
        if (d.isEmpty()) return false
        while (true) {
            if (d in domains || d in custom || d in BYPASS_DOMAINS) return true
            val i = d.indexOf('.')
            if (i < 0 || i == d.length - 1) return false
            d = d.substring(i + 1)
        }
    }

    fun safeSearchTarget(domain: String): String? {
        val d = domain.trimEnd('.').lowercase()
        return when {
            GOOGLE.matches(d) -> "forcesafesearch.google.com"
            d in YOUTUBE -> "restrict.youtube.com"
            d in BING -> "strict.bing.com"
            d in DDG -> "safe.duckduckgo.com"
            else -> null
        }
    }

    fun keywordHit(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val t = text.lowercase()
        return keywords.firstOrNull { t.contains(it) }
    }
}
