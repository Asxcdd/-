package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

data class QuotaServer(
    val id: String,
    val name: String,
    val countryCode: String,
    val flagEmoji: String,
    val dnsServer: String,
    val secondaryDns: String,
    val testHost: String,
    val testPort: Int = 53,
    val isDefault: Boolean = false,
    val description: String = ""
)

object ServerCatalog {
    /**
     * Optional remote JSON endpoint to expand servers dynamically without releasing an update.
     * Leave empty to use the built-in configurable [defaultServers] list.
     */
    const val REMOTE_SERVERS_JSON_URL = ""

    val defaultServer = QuotaServer(
        id = "default",
        name = "السيرفر الرئيسي (افتراضي)",
        countryCode = "AUTO",
        flagEmoji = "🛡️",
        dnsServer = "8.8.8.8",
        secondaryDns = "8.8.4.4",
        testHost = "8.8.8.8",
        testPort = 53,
        isDefault = true,
        description = "الاتصال التلقائي المستقر بالشبكة المحلية"
    )

    val defaultServers: List<QuotaServer> = listOf(
        defaultServer,
        QuotaServer(
            id = "de",
            name = "ألمانيا (Germany)",
            countryCode = "DE",
            flagEmoji = "🇩🇪",
            dnsServer = "9.9.9.9",
            secondaryDns = "149.112.112.112",
            testHost = "9.9.9.9",
            testPort = 53,
            description = "مسار أوروبي منخفض التأخير • فرانكفورت"
        ),
        QuotaServer(
            id = "us",
            name = "الولايات المتحدة (US)",
            countryCode = "US",
            flagEmoji = "🇺🇸",
            dnsServer = "1.1.1.1",
            secondaryDns = "1.0.0.1",
            testHost = "1.1.1.1",
            testPort = 53,
            description = "مسار أمريكي سريع وعالي الاستقرار"
        ),
        QuotaServer(
            id = "uk",
            name = "المملكة المتحدة (UK)",
            countryCode = "GB",
            flagEmoji = "🇬🇧",
            dnsServer = "208.67.222.222",
            secondaryDns = "208.67.220.220",
            testHost = "208.67.222.222",
            testPort = 53,
            description = "خادم لندن الاحتياطي للتصفح السريع"
        ),
        QuotaServer(
            id = "nl",
            name = "هولندا (Netherlands)",
            countryCode = "NL",
            flagEmoji = "🇳🇱",
            dnsServer = "94.140.14.14",
            secondaryDns = "94.140.15.15",
            testHost = "94.140.14.14",
            testPort = 53,
            description = "خادم أمستردام الأوروبي المستقر"
        ),
        QuotaServer(
            id = "sg",
            name = "سنغافورة (Singapore)",
            countryCode = "SG",
            flagEmoji = "🇸🇬",
            dnsServer = "76.76.2.0",
            secondaryDns = "76.76.10.0",
            testHost = "76.76.2.0",
            testPort = 53,
            description = "مسار آسيا عالي الاستقرار"
        )
    )

    fun findById(id: String?, catalog: List<QuotaServer> = defaultServers): QuotaServer {
        if (id.isNullOrBlank()) return catalog.firstOrNull { it.isDefault } ?: defaultServer
        return catalog.firstOrNull { it.id == id }
            ?: catalog.firstOrNull { it.isDefault }
            ?: defaultServer
    }

    fun parseServersJson(rawJson: String): List<QuotaServer> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return defaultServers
        return try {
            val array = if (trimmed.startsWith("{")) {
                JSONObject(trimmed).optJSONArray("servers") ?: JSONArray()
            } else {
                JSONArray(trimmed)
            }
            val parsed = buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val dns = obj.optString("dnsServer").trim()
                    if (id.isEmpty() || name.isEmpty() || dns.isEmpty()) continue
                    add(
                        QuotaServer(
                            id = id,
                            name = name,
                            countryCode = obj.optString("countryCode", id.uppercase()).trim(),
                            flagEmoji = obj.optString("flagEmoji", "🌐").trim(),
                            dnsServer = dns,
                            secondaryDns = obj.optString("secondaryDns", dns).trim(),
                            testHost = obj.optString("testHost", dns).trim(),
                            testPort = obj.optInt("testPort", 53).coerceIn(1, 65535),
                            isDefault = obj.optBoolean("isDefault", id == "default"),
                            description = obj.optString("description", "").trim()
                        )
                    )
                }
            }
            if (parsed.isEmpty()) defaultServers else parsed
        } catch (_: Exception) {
            defaultServers
        }
    }

    suspend fun fetchAvailableServers(): List<QuotaServer> = withContext(Dispatchers.IO) {
        if (REMOTE_SERVERS_JSON_URL.isBlank() || !REMOTE_SERVERS_JSON_URL.startsWith("https://")) {
            return@withContext defaultServers
        }
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(REMOTE_SERVERS_JSON_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode in 200..299) {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                parseServersJson(body)
            } else {
                defaultServers
            }
        } catch (_: Exception) {
            defaultServers
        } finally {
            connection?.disconnect()
        }
    }
}

object ServerConnectivityTester {
    suspend fun isServerReachable(server: QuotaServer, timeoutMs: Int = 2500): Boolean =
        withContext(Dispatchers.IO) {
            if (server.isDefault) return@withContext true
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(server.testHost, server.testPort), timeoutMs)
                    true
                }
            } catch (_: Exception) {
                false
            }
        }
}
