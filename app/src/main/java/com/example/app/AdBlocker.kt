package com.example.app

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

object AdBlocker {
    var enabled: Boolean = true
    val blockedCount = AtomicInteger(0)
    private val whitelist = HashSet<String>()

    private val adHosts = hashSetOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com",
        "https://google.com", "https://googlesyndication.com",
        "adnxs.com", "adsrvr.org", "advertising.com", "admob.com",
        "taboola.com", "outbrain.com", "criteo.com", "pubmatic.com",
        "rubiconproject.com", "openx.net", "casalemedia.com",
        "scorecardresearch.com", "quantserve.com", "moatads.com",
        "amazon-adsystem.com", "https://yahoo.com", "https://twitter.com",
        "https://tiktok.com", "connect.facebook.net", "https://facebook.com",
        "hotjar.com", "clarity.ms", "appsflyer.com", "branch.io",
        "adjust.com", "popads.net", "popcash.net", "propellerads.com",
        "exoclick.com", "juicyads.com", "trafficjunky.com", "mgid.com",
        "revcontent.com", "zedo.com", "adcolony.com", "https://unity3d.com",
        "applovin.com", "vungle.com", "inmobi.com", "chartboost.com"
    )

    fun toggleWhitelist(host: String) {
        val clean = host.lowercase().removePrefix("www.")
        if (whitelist.contains(clean)) whitelist.remove(clean) else whitelist.add(clean)
    }

    fun isWhitelisted(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        return whitelist.contains(host.lowercase().removePrefix("www."))
    }

    fun shouldBlock(url: String?, pageHost: String?): Boolean {
        if (!enabled || url.isNullOrBlank()) return false
        if (isWhitelisted(pageHost)) return false
        val host = try {
            Uri.parse(url).host?.lowercase()?.removePrefix("www.") ?: return false
        } catch (_: Exception) {
            return false
        }
        var current = host
        while (current.contains(".")) {
            if (adHosts.contains(current)) {
                blockedCount.incrementAndGet()
                return true
            }
            current = current.substringAfter(".")
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            ByteArrayInputStream(ByteArray(0))
        )
    }
}
