package com.example.vpn

import android.content.Context
import java.util.Locale

object AppDomainCatalog {

    private val PACKAGE_DOMAINS: Map<String, Set<String>> = mapOf(
        // YouTube & variants
        "com.google.android.youtube" to setOf(
            "youtube.com",
            "youtu.be",
            "youtube-nocookie.com",
            "youtubekids.com",
            "youtubei.googleapis.com",
            "ytimg.com",
            "yt3.ggpht.com",
            "yt3.googleusercontent.com",
            "googlevideo.com",
            "yt.be",
            "youtubeeducation.com",
            "youtubegaming.com"
        ),
        "com.google.android.apps.youtube.music" to setOf(
            "music.youtube.com",
            "youtube.com",
            "youtu.be",
            "ytimg.com",
            "googlevideo.com",
            "youtubei.googleapis.com"
        ),
        "com.google.android.apps.youtube.kids" to setOf(
            "youtubekids.com",
            "youtube.com",
            "ytimg.com",
            "googlevideo.com",
            "youtubei.googleapis.com"
        ),
        "app.revanced.android.youtube" to setOf(
            "youtube.com",
            "youtu.be",
            "ytimg.com",
            "googlevideo.com",
            "youtubei.googleapis.com"
        ),
        "com.vanced.android.youtube" to setOf(
            "youtube.com",
            "youtu.be",
            "ytimg.com",
            "googlevideo.com",
            "youtubei.googleapis.com"
        ),

        // TikTok
        "com.zhiliaoapp.musically" to setOf(
            "tiktok.com",
            "tiktokv.com",
            "tiktokw.com",
            "tiktokcdn.com",
            "tiktokcdn-us.com",
            "tiktokcdn-eu.com",
            "ttwstatic.com",
            "byteoversea.com",
            "ibytedtos.com",
            "ibyteimg.com",
            "muscdn.com",
            "musical.ly",
            "snssdk.com",
            "bytedance.com"
        ),
        "com.ss.android.ugc.trill" to setOf(
            "tiktok.com",
            "tiktokv.com",
            "tiktokw.com",
            "tiktokcdn.com",
            "tiktokcdn-us.com",
            "tiktokcdn-eu.com",
            "ttwstatic.com",
            "byteoversea.com",
            "ibytedtos.com",
            "ibyteimg.com",
            "muscdn.com",
            "musical.ly",
            "snssdk.com",
            "bytedance.com"
        ),
        "com.zhiliaoapp.musically.go" to setOf(
            "tiktok.com",
            "tiktokv.com",
            "tiktokcdn.com",
            "ttwstatic.com",
            "byteoversea.com",
            "ibytedtos.com",
            "ibyteimg.com",
            "musical.ly"
        ),

        // Instagram
        "com.instagram.android" to setOf(
            "instagram.com",
            "cdninstagram.com",
            "ig.me",
            "igcdn.com"
        ),
        "com.instagram.lite" to setOf(
            "instagram.com",
            "cdninstagram.com",
            "ig.me",
            "igcdn.com"
        ),
        "com.instagram.barcelona" to setOf(
            "threads.net",
            "threads.com",
            "cdninstagram.com"
        ),

        // Facebook & Messenger
        "com.facebook.katana" to setOf(
            "facebook.com",
            "facebook.net",
            "fb.com",
            "fb.watch",
            "fb.me",
            "fbcdn.net",
            "fbsbx.com",
            "accountkit.com"
        ),
        "com.facebook.lite" to setOf(
            "facebook.com",
            "facebook.net",
            "fb.com",
            "fb.watch",
            "fb.me",
            "fbcdn.net",
            "fbsbx.com"
        ),
        "com.facebook.orca" to setOf(
            "messenger.com",
            "m.me",
            "facebook.com",
            "fbcdn.net"
        ),
        "com.facebook.mlite" to setOf(
            "messenger.com",
            "m.me",
            "facebook.com",
            "fbcdn.net"
        ),

        // WhatsApp
        "com.whatsapp" to setOf(
            "whatsapp.com",
            "whatsapp.net",
            "wa.me"
        ),
        "com.whatsapp.w4b" to setOf(
            "whatsapp.com",
            "whatsapp.net",
            "wa.me"
        ),

        // Snapchat
        "com.snapchat.android" to setOf(
            "snapchat.com",
            "snap.com",
            "sc-cdn.net",
            "sc-jpl.com",
            "snapads.com",
            "snapkit.co",
            "bitmoji.com"
        ),

        // Telegram
        "org.telegram.messenger" to setOf(
            "telegram.org",
            "t.me",
            "telegram.me",
            "telegra.ph",
            "telesco.pe",
            "tdesktop.com",
            "tg.dev"
        ),
        "org.telegram.messenger.web" to setOf(
            "telegram.org",
            "t.me",
            "telegram.me",
            "telegra.ph",
            "telesco.pe"
        ),
        "org.thunderdog.challegram" to setOf(
            "telegram.org",
            "t.me",
            "telegram.me",
            "telegra.ph"
        ),

        // X / Twitter
        "com.twitter.android" to setOf(
            "x.com",
            "twitter.com",
            "t.co",
            "twimg.com",
            "twitpic.com",
            "pscp.tv"
        ),
        "com.twitter.android.lite" to setOf(
            "x.com",
            "twitter.com",
            "t.co",
            "twimg.com"
        ),

        // Netflix & Streaming
        "com.netflix.mediaclient" to setOf(
            "netflix.com",
            "nflxvideo.net",
            "nflximg.net",
            "nflximg.com",
            "nflxso.net",
            "nflxext.com"
        ),
        "net.mbc.shahid" to setOf(
            "shahid.mbc.net",
            "shahid.net"
        ),
        "com.watchit.android" to setOf(
            "watchit.com"
        ),
        "com.disney.disneyplus" to setOf(
            "disneyplus.com",
            "dssott.com",
            "bamgrid.com"
        ),
        "com.amazon.avod.thirdpartyclient" to setOf(
            "primevideo.com",
            "aiv-cdn.net"
        ),

        // Gaming
        "com.tencent.ig" to setOf(
            "pubgmobile.com",
            "pubg.com",
            "proximabeta.com",
            "igamecj.com",
            "midasbuy.com"
        ),
        "com.pubg.imobile" to setOf(
            "pubgmobile.com",
            "pubg.com",
            "proximabeta.com",
            "igamecj.com"
        ),
        "com.pubg.krmobile" to setOf(
            "pubgmobile.com",
            "pubg.com",
            "proximabeta.com",
            "igamecj.com"
        ),
        "com.roblox.client" to setOf(
            "roblox.com",
            "rbxcdn.com",
            "robloxlabs.com",
            "rbx.com"
        ),
        "com.dts.freefireth" to setOf(
            "garena.com",
            "freefiremobile.com"
        ),
        "com.dts.freefiremax" to setOf(
            "garena.com",
            "freefiremobile.com"
        ),

        // Music, Video, Social & AI
        "com.spotify.music" to setOf(
            "spotify.com",
            "scdn.co",
            "spotifycdn.com",
            "spoti.fi"
        ),
        "com.spotify.lite" to setOf(
            "spotify.com",
            "scdn.co",
            "spotifycdn.com",
            "spoti.fi"
        ),
        "com.discord" to setOf(
            "discord.com",
            "discord.gg",
            "discordapp.com",
            "discordapp.net",
            "discordcdn.com",
            "discord.media"
        ),
        "com.reddit.frontpage" to setOf(
            "reddit.com",
            "redd.it",
            "redditmedia.com",
            "redditstatic.com",
            "reddituploads.com"
        ),
        "tv.twitch.android.app" to setOf(
            "twitch.tv",
            "ttvnw.net",
            "jtvnw.net",
            "twitchcdn.net",
            "twitchsvc.net"
        ),
        "com.pinterest" to setOf(
            "pinterest.com",
            "pinimg.com",
            "pin.it"
        ),
        "com.linkedin.android" to setOf(
            "linkedin.com",
            "licdn.com",
            "lnkd.in"
        ),
        "com.soundcloud.android" to setOf(
            "soundcloud.com",
            "sndcdn.com"
        ),
        "com.dailymotion.dailymotion" to setOf(
            "dailymotion.com",
            "dmcdn.net"
        ),
        "com.vimeo.android.videoapp" to setOf(
            "vimeo.com",
            "vimeocdn.com"
        ),
        "com.openai.chatgpt" to setOf(
            "chatgpt.com",
            "openai.com",
            "oaistatic.com",
            "oaiusercontent.com"
        ),
        "com.anthropic.claude" to setOf(
            "claude.ai",
            "anthropic.com"
        ),
        "us.zoom.videomeetings" to setOf(
            "zoom.us",
            "zoom.com",
            "zoomgov.com"
        ),
        "com.viber.voip" to setOf(
            "viber.com"
        ),
        "com.imo.android.imoim" to setOf(
            "imo.im"
        ),
        "jp.naver.line.android" to setOf(
            "line.me",
            "line-scdn.net"
        ),
        "sg.bigo.live" to setOf(
            "bigo.tv",
            "bigolive.tv"
        ),
        "video.like" to setOf(
            "likee.video",
            "likee.com"
        ),
        "com.kwai.video" to setOf(
            "kwai.com",
            "kuaishou.com"
        ),
        "com.anghami" to setOf(
            "anghami.com"
        ),
        "org.wikipedia" to setOf(
            "wikipedia.org",
            "wikimedia.org"
        ),
        "com.quora.android" to setOf(
            "quora.com",
            "quoracdn.net"
        ),
        "com.tumblr" to setOf(
            "tumblr.com"
        )
    )

    private val GENERIC_PACKAGE_SEGMENTS = setOf(
        "com", "org", "net", "io", "tv", "me", "co", "app", "de", "uk", "jp", "cn", "ru", "us",
        "android", "mobile", "client", "lite", "free", "pro", "hd", "plus", "official", "web",
        "google", "apps", "sec", "samsung", "huawei", "xiaomi", "miui", "tencent", "ugc",
        "frontpage", "mediaclient", "videomeetings", "videoapp", "voip", "community", "store",
        "browser", "chrome", "messenger", "music", "video", "game", "games", "play", "social",
        "chat", "live", "news", "mail", "email", "cloud", "drive", "docs", "maps", "camera",
        "gallery", "notes", "reader", "player", "viewer", "launcher", "system", "service",
        "services", "provider", "helper", "manager", "settings", "global", "intl", "main"
    )

    private val COMMON_PACKAGE_ROOTS = setOf(
        "com", "org", "net", "io", "tv", "me", "app", "de", "uk", "jp", "cn", "ru", "us", "sg",
        "video", "info", "biz", "xyz", "dev", "ai"
    )

    fun resolveBlockedDomains(
        context: Context? = null,
        blockedEntries: Set<String>
    ): Set<String> {
        if (blockedEntries.isEmpty()) return emptySet()
        val result = LinkedHashSet<String>()
        for (rawEntry in blockedEntries) {
            result.addAll(resolveDomainsForEntry(context, rawEntry))
        }
        return result
    }

    fun getDomainsPreviewForPackage(
        context: Context? = null,
        entry: String
    ): List<String> {
        return resolveDomainsForEntry(context, entry).toList()
    }

    fun resolveDomainsForEntry(
        context: Context? = null,
        rawEntry: String
    ): Set<String> {
        val cleaned = normalizeRawEntry(rawEntry)
        if (cleaned.isEmpty()) return emptySet()

        // 1. Exact known package match
        PACKAGE_DOMAINS[cleaned]?.let { return it }

        val domains = LinkedHashSet<String>()

        // 2. Substring/variant matches for popular families (e.g. modified YouTube/TikTok/WhatsApp packages)
        val lower = cleaned.lowercase(Locale.US)
        if (looksLikeAndroidPackage(lower)) {
            if ("youtube" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.google.android.youtube"].orEmpty())
            }
            if ("tiktok" in lower || "musically" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.zhiliaoapp.musically"].orEmpty())
            }
            if ("instagram" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.instagram.android"].orEmpty())
            }
            if ("facebook" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.facebook.katana"].orEmpty())
            }
            if ("whatsapp" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.whatsapp"].orEmpty())
            }
            if ("telegram" in lower) {
                domains.addAll(PACKAGE_DOMAINS["org.telegram.messenger"].orEmpty())
            }
            if ("snapchat" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.snapchat.android"].orEmpty())
            }
            if ("netflix" in lower) {
                domains.addAll(PACKAGE_DOMAINS["com.netflix.mediaclient"].orEmpty())
            }
            if ("shahid" in lower) {
                domains.addAll(PACKAGE_DOMAINS["net.mbc.shahid"].orEmpty())
            }

            // 3. Infer brand domains from unknown Android package segments and installed app label
            if (domains.isEmpty()) {
                val brandTokens = extractBrandTokens(context, cleaned)
                for (token in brandTokens) {
                    domains.add("$token.com")
                    domains.add("$token.net")
                    domains.add("$token.org")
                    domains.add("$token.tv")
                    domains.add("$token.io")
                    domains.add("$token.app")
                }
            }
        } else if (looksLikeDomain(lower)) {
            // Admin passed a website domain directly (e.g. "youtube.com" or "https://example.com")
            domains.add(lower.removePrefix("www."))
        }

        return domains
    }

    fun isDomainBlocked(hostname: String, blockedDomains: Set<String>): Boolean {
        if (blockedDomains.isEmpty()) return false
        val normalized = normalizeHostname(hostname)
        if (normalized.isEmpty()) return false

        for (blocked in blockedDomains) {
            val target = normalizeHostname(blocked)
            if (target.isEmpty()) continue
            if (normalized == target || normalized.endsWith(".$target")) {
                return true
            }
        }
        return false
    }

    fun normalizeHostname(raw: String): String {
        return raw.trim()
            .lowercase(Locale.US)
            .substringBefore(':')
            .trimEnd('.')
    }

    private fun normalizeRawEntry(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return ""
        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
        return withoutScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .trim()
    }

    private fun looksLikeAndroidPackage(entry: String): Boolean {
        val parts = entry.split('.')
        if (parts.size < 2) return false
        val first = parts[0]
        if (first in COMMON_PACKAGE_ROOTS && parts.size >= 3) return true
        if (first in setOf("com", "org", "net", "tv", "jp", "sg", "us", "app") && parts.size == 2) {
            // e.g. com.whatsapp, com.discord, com.pinterest, org.wikipedia
            return true
        }
        return parts.size >= 3
    }

    private fun looksLikeDomain(entry: String): Boolean {
        if ('.' !in entry) return false
        val labels = entry.split('.')
        if (labels.any { it.isEmpty() }) return false
        val tld = labels.last()
        return tld.length in 2..12 && tld.all { it.isLetter() }
    }

    private fun extractBrandTokens(context: Context?, packageName: String): Set<String> {
        val tokens = LinkedHashSet<String>()
        val parts = packageName.lowercase(Locale.US).split('.')
        for (part in parts) {
            val clean = part.filter { it.isLetterOrDigit() }
            if (clean.length >= 4 && clean !in GENERIC_PACKAGE_SEGMENTS && !clean.all { it.isDigit() }) {
                tokens.add(clean)
            }
        }

        if (context != null) {
            try {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(packageName, 0)
                val label = pm.getApplicationLabel(info).toString().trim().lowercase(Locale.US)
                val asciiBrand = label.filter { it.isLetterOrDigit() }
                if (label.isNotEmpty() &&
                    asciiBrand == label &&
                    asciiBrand.length >= 5 &&
                    asciiBrand !in GENERIC_PACKAGE_SEGMENTS
                ) {
                    tokens.add(asciiBrand)
                }
            } catch (_: Exception) {
                // Ignore if package is not installed on device
            }
        }
        return tokens
    }
}
