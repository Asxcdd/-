package com.example

import com.example.data.AppThemePreset
import com.example.data.AppUpdateConfig
import com.example.data.BYTES_PER_MB
import com.example.data.BlockReason
import com.example.data.DataFormatter
import com.example.data.PersistedSession
import com.example.data.QuotaAlertEvaluator
import com.example.data.QuotaAlertLevel
import com.example.data.QuotaGaugeStyle
import com.example.data.QuotaStatusSnapshot
import com.example.data.TopAppUsage
import com.example.data.TopAppsCodec
import com.example.data.roundMbTo2Decimals
import com.example.updater.AppUpdateManager
import com.example.updater.UpdateCheckResult
import com.example.vpn.AppDomainCatalog
import com.example.vpn.Ipv4PacketCodec
import com.example.vpn.PacketDomainInspector
import com.example.vpn.TlsSniResult
import com.example.vpn.TokenBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ExampleUnitTest {

    @Test
    fun `quota status blocks traffic when used reaches limit or inactive`() {
        val allowed = QuotaStatusSnapshot(
            isLoggedIn = true,
            username = "alex",
            quotaLimitMb = 100L,
            usedBytes = (100L * BYTES_PER_MB) - 1L,
            isActive = true
        )
        assertFalse(allowed.shouldBlockTraffic)
        assertNull(allowed.blockReason)

        val exactLimitReached = allowed.copy(usedBytes = 100L * BYTES_PER_MB)
        assertTrue(exactLimitReached.shouldBlockTraffic)
        assertEquals(BlockReason.QUOTA_EXCEEDED, exactLimitReached.blockReason)

        val pausedByAdmin = allowed.copy(isActive = false)
        assertTrue(pausedByAdmin.shouldBlockTraffic)
        assertEquals(BlockReason.ACCOUNT_DISABLED, pausedByAdmin.blockReason)
    }

    @Test
    fun `persisted session enforces block when logged out and tracks fractional MB`() {
        val loggedOut = PersistedSession(isLoggedIn = false, isActive = true, quotaLimitMb = 500L)
        assertTrue(loggedOut.shouldBlockTraffic)

        val fractional = PersistedSession(
            isLoggedIn = true,
            username = "alex",
            quotaLimitMb = 10L,
            usedMb = 2.54,
            isActive = true
        )
        assertFalse(fractional.shouldBlockTraffic)
        assertEquals(2.54, roundMbTo2Decimals(2.544), 0.001)
    }

    @Test
    fun `data formatter renders Arabic MB and GB cleanly`() {
        assertEquals("50 ميجابايت", DataFormatter.formatMb(50L))
        assertEquals("2.00 جيجابايت", DataFormatter.formatMb(2048L))
        assertEquals("1.50 جيجابايت", DataFormatter.formatBytes(1536L * BYTES_PER_MB))
        assertEquals("2.50 ميجابايت", DataFormatter.formatBytes((2.5 * BYTES_PER_MB).toLong()))
        assertEquals("125.50 ميجابايت", DataFormatter.formatMbDouble(125.5))
    }

    @Test
    fun `quota alert evaluator triggers 75 and 90 once per cycle and resets on new cycle or below 75`() {
        val limit = 100L
        val cycle1 = 1000L

        // Below 75% -> no alert
        val step1 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 70L * BYTES_PER_MB,
            sessionCycleTs = cycle1,
            lastAlertedCycleTs = 0L,
            lastAlertedThresholdPct = 0
        )
        assertNull(step1.alertToSend)

        // Hits 75% -> WARNING_75
        val step2 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 76L * BYTES_PER_MB,
            sessionCycleTs = cycle1,
            lastAlertedCycleTs = step1.updatedCycleTs,
            lastAlertedThresholdPct = step1.updatedThresholdPct
        )
        assertEquals(QuotaAlertLevel.WARNING_75, step2.alertToSend)
        assertEquals(75, step2.updatedThresholdPct)

        // Repeated check at 80% -> no duplicate alert
        val step3 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 80L * BYTES_PER_MB,
            sessionCycleTs = cycle1,
            lastAlertedCycleTs = step2.updatedCycleTs,
            lastAlertedThresholdPct = step2.updatedThresholdPct
        )
        assertNull(step3.alertToSend)

        // Hits 90% -> WARNING_90
        val step4 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 91L * BYTES_PER_MB,
            sessionCycleTs = cycle1,
            lastAlertedCycleTs = step3.updatedCycleTs,
            lastAlertedThresholdPct = step3.updatedThresholdPct
        )
        assertEquals(QuotaAlertLevel.WARNING_90, step4.alertToSend)
        assertEquals(90, step4.updatedThresholdPct)

        // Repeated check at 95% -> no duplicate alert
        val step5 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 95L * BYTES_PER_MB,
            sessionCycleTs = cycle1,
            lastAlertedCycleTs = step4.updatedCycleTs,
            lastAlertedThresholdPct = step4.updatedThresholdPct
        )
        assertNull(step5.alertToSend)

        // New cycle at 78% triggers fresh WARNING_75
        val step6 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 78L * BYTES_PER_MB,
            sessionCycleTs = 2000L,
            lastAlertedCycleTs = step5.updatedCycleTs,
            lastAlertedThresholdPct = step5.updatedThresholdPct
        )
        assertEquals(QuotaAlertLevel.WARNING_75, step6.alertToSend)
        assertEquals(2000L, step6.updatedCycleTs)

        // Admin reduces usage back below 75% -> threshold resets to 0
        val step7 = QuotaAlertEvaluator.evaluate(
            isLoggedIn = true,
            isActive = true,
            quotaLimitMb = limit,
            usedBytes = 20L * BYTES_PER_MB,
            sessionCycleTs = 2000L,
            lastAlertedCycleTs = step6.updatedCycleTs,
            lastAlertedThresholdPct = step6.updatedThresholdPct
        )
        assertNull(step7.alertToSend)
        assertEquals(0, step7.updatedThresholdPct)
    }

    @Test
    fun `top apps codec encodes and decodes cleanly`() {
        val sample = listOf(
            TopAppUsage("YouTube | Video", "com.google.android.youtube", 312.456),
            TopAppUsage("Chrome", "com.android.chrome", 89.12)
        )
        val encoded = TopAppsCodec.encode(sample)
        val decoded = TopAppsCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("com.google.android.youtube", decoded[0].packageName)
        assertEquals("YouTube   Video", decoded[0].appName)
        assertEquals(312.46, decoded[0].usedMb, 0.001)
        assertEquals("com.android.chrome", decoded[1].packageName)
    }

    @Test
    fun `app update manager compares versionCode and parses app_config and version json`() {
        assertTrue(AppUpdateManager.isNewerVersion(remoteVersionCode = 2, installedVersionCode = 1))
        assertFalse(AppUpdateManager.isNewerVersion(remoteVersionCode = 1, installedVersionCode = 1))

        val json = """
            {
              "versionCode": 3,
              "versionName": "1.2.0",
              "apkUrl": "https://github.com/user/repo/releases/download/v1.2.0/app.apk",
              "apkSizeMb": 14.25,
              "releaseNotes": "تحسينات في الأداء",
              "forceUpdate": true
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseVersionJson(json, installedVersionCode = 2)
        assertTrue(parsed is UpdateCheckResult.UpdateAvailable)
        val info = (parsed as UpdateCheckResult.UpdateAvailable).info
        assertEquals(3, info.versionCode)
        assertEquals("1.2.0", info.versionName)
        assertEquals(14.25, info.apkSizeMb, 0.001)
        assertTrue(info.forceUpdate)

        val sameVersion = AppUpdateManager.parseVersionJson(json, installedVersionCode = 3)
        assertTrue(sameVersion is UpdateCheckResult.UpToDate)

        val firebaseConfig = AppUpdateConfig(
            latestVersionCode = 5,
            latestVersionName = "2.0.0",
            apkUrl = "https://example.com/app-v2.apk",
            apkSizeMb = 18.75,
            updateNotes = "دعم تحديد السرعة وحظر التطبيقات",
            forceUpdate = true
        )
        val fromConfig = AppUpdateManager.fromAppConfig(firebaseConfig, installedVersionCode = 4)
        assertTrue(fromConfig is UpdateCheckResult.UpdateAvailable)
        val configInfo = (fromConfig as UpdateCheckResult.UpdateAvailable).info
        assertEquals(5, configInfo.versionCode)
        assertEquals(18.75, configInfo.apkSizeMb, 0.001)
        assertEquals("دعم تحديد السرعة وحظر التطبيقات", configInfo.releaseNotes)
        assertTrue(configInfo.forceUpdate)
    }

    @Test
    fun `token bucket enforces rate limit and refills with elapsed time`() {
        var fakeNanos = 0L
        val bucket = TokenBucket(
            bytesPerSecond = 20_000L,
            burstBytes = 20_000L,
            nanoTimeProvider = { fakeNanos }
        )

        // Initial burst of 20KB succeeds immediately
        assertEquals(0L, bucket.tryConsumeOrDelayMs(16_000))
        // Next 8KB exceeds remaining 4KB -> needs 4KB / 20KBps = 200ms wait
        val waitMs = bucket.tryConsumeOrDelayMs(8_000)
        assertEquals(200L, waitMs)

        // Advance clock by 200ms -> 4KB refilled, total 8KB now available
        fakeNanos += 200_000_000L
        assertEquals(0L, bucket.tryConsumeOrDelayMs(8_000))
    }

    @Test
    fun `ipv4 packet codec builds and parses tcp and udp packets with valid checksums`() {
        val srcIp = 0x0A000002 // 10.0.0.2
        val dstIp = 0x08080808 // 8.8.8.8
        val payload = "hello-dns".toByteArray()

        val udpRaw = Ipv4PacketCodec.buildUdpPacket(srcIp, dstIp, 51234, 53, payload)
        assertEquals(0, Ipv4PacketCodec.computeIpv4Checksum(udpRaw, 0, 20))
        assertEquals(
            0,
            Ipv4PacketCodec.computeTransportChecksum(
                srcIp = srcIp,
                dstIp = dstIp,
                protocol = Ipv4PacketCodec.PROTO_UDP,
                segment = udpRaw,
                offset = 20,
                length = udpRaw.size - 20
            )
        )
        val parsedUdp = Ipv4PacketCodec.parse(udpRaw, udpRaw.size)
        assertNotNull(parsedUdp)
        assertEquals(Ipv4PacketCodec.PROTO_UDP, parsedUdp!!.protocol)
        assertEquals(51234, parsedUdp.srcPort)
        assertEquals(53, parsedUdp.dstPort)
        assertEquals(payload.size, parsedUdp.payloadLength)

        val tcpRaw = Ipv4PacketCodec.buildTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 40000,
            dstPort = 443,
            seqNum = 123456L,
            ackNum = 789012L,
            flags = Ipv4PacketCodec.TCP_ACK or Ipv4PacketCodec.TCP_PSH,
            payload = payload
        )
        assertEquals(0, Ipv4PacketCodec.computeIpv4Checksum(tcpRaw, 0, 20))
        assertEquals(
            0,
            Ipv4PacketCodec.computeTransportChecksum(
                srcIp = srcIp,
                dstIp = dstIp,
                protocol = Ipv4PacketCodec.PROTO_TCP,
                segment = tcpRaw,
                offset = 20,
                length = tcpRaw.size - 20
            )
        )
        val parsedTcp = Ipv4PacketCodec.parse(tcpRaw, tcpRaw.size)
        assertNotNull(parsedTcp)
        assertEquals(Ipv4PacketCodec.PROTO_TCP, parsedTcp!!.protocol)
        assertEquals(123456L, parsedTcp.tcpSeqNum)
        assertEquals(789012L, parsedTcp.tcpAckNum)
        assertEquals(Ipv4PacketCodec.TCP_ACK or Ipv4PacketCodec.TCP_PSH, parsedTcp.tcpFlags)
        assertEquals(payload.size, parsedTcp.payloadLength)
    }

    @Test
    fun `app domain catalog resolves app websites and avoids false positives`() {
        val ytDomains = AppDomainCatalog.resolveBlockedDomains(
            blockedEntries = setOf("com.google.android.youtube")
        )
        assertTrue(AppDomainCatalog.isDomainBlocked("youtube.com", ytDomains))
        assertTrue(AppDomainCatalog.isDomainBlocked("m.youtube.com", ytDomains))
        assertTrue(AppDomainCatalog.isDomainBlocked("youtu.be", ytDomains))
        assertTrue(AppDomainCatalog.isDomainBlocked("rr3---sn-abc.googlevideo.com", ytDomains))
        assertFalse(AppDomainCatalog.isDomainBlocked("www.google.com", ytDomains))

        val soundcloudDomains = AppDomainCatalog.resolveBlockedDomains(
            blockedEntries = setOf("com.soundcloud.android")
        )
        assertTrue(AppDomainCatalog.isDomainBlocked("m.soundcloud.com", soundcloudDomains))

        val chromeDomains = AppDomainCatalog.resolveBlockedDomains(
            blockedEntries = setOf("com.android.chrome")
        )
        assertFalse(AppDomainCatalog.isDomainBlocked("android.com", chromeDomains))

        val customDomain = AppDomainCatalog.resolveBlockedDomains(
            blockedEntries = setOf("https://Example.Org/video")
        )
        assertTrue(AppDomainCatalog.isDomainBlocked("sub.example.org", customDomain))
    }

    @Test
    fun `packet domain inspector extracts dns qname and builds nxdomain response`() {
        // DNS query for "m.youtube.com" type A (1), class IN (1)
        val dnsQuery = byteArrayOf(
            0x12, 0x34, // txId
            0x01, 0x00, // flags: standard query, RD=1
            0x00, 0x01, // QDCOUNT=1
            0x00, 0x00, // ANCOUNT=0
            0x00, 0x00, // NSCOUNT=0
            0x00, 0x00, // ARCOUNT=0
            0x01, 'm'.code.toByte(),
            0x07, 'y'.code.toByte(), 'o'.code.toByte(), 'u'.code.toByte(), 't'.code.toByte(), 'u'.code.toByte(), 'b'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00,       // root
            0x00, 0x01, // QTYPE A
            0x00, 0x01  // QCLASS IN
        )

        val qname = PacketDomainInspector.extractDnsQueryName(dnsQuery, 0, dnsQuery.size)
        assertEquals("m.youtube.com", qname)

        val nxResponse = PacketDomainInspector.buildDnsNxDomainResponse(dnsQuery, 0, dnsQuery.size)
        assertNotNull(nxResponse)
        assertEquals(0x12, nxResponse!![0].toInt() and 0xFF)
        assertEquals(0x34, nxResponse[1].toInt() and 0xFF)
        assertEquals(0x81, nxResponse[2].toInt() and 0xFF) // QR=1, RD=1
        assertEquals(0x83, nxResponse[3].toInt() and 0xFF) // RA=1, RCODE=3 (NXDOMAIN)
    }

    @Test
    fun `packet domain inspector extracts tls sni across fragmented client hello and http host`() {
        val clientHello = buildSyntheticTlsClientHello("www.youtube.com")
        // Split ClientHello into 2 fragments to verify NeedMoreData + reassembly
        val splitPoint = clientHello.size - 10
        val firstPart = clientHello.copyOfRange(0, splitPoint)
        assertEquals(TlsSniResult.NeedMoreData, PacketDomainInspector.extractTlsSni(firstPart, firstPart.size))

        val sniResult = PacketDomainInspector.extractTlsSni(clientHello, clientHello.size)
        assertEquals(TlsSniResult.Found("www.youtube.com"), sniResult)

        val httpReq = "GET /watch?v=123 HTTP/1.1\r\nHost: M.YouTube.com:80\r\nUser-Agent: test\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        assertTrue(PacketDomainInspector.looksLikeHttp(httpReq, httpReq.size))
        assertEquals(
            PacketDomainInspector.HttpHostResult.Found("m.youtube.com"),
            PacketDomainInspector.extractHttpHost(httpReq, httpReq.size)
        )
    }

    private fun buildSyntheticTlsClientHello(hostname: String): ByteArray {
        val hostBytes = hostname.toByteArray(Charsets.US_ASCII)
        val serverNameListLen = 3 + hostBytes.size
        val sniExtPayloadLen = 2 + serverNameListLen
        val totalExtensionsLen = 4 + sniExtPayloadLen

        val body = ByteArrayOutputStream().apply {
            // ClientVersion TLS 1.2 (0x0303)
            write(0x03); write(0x03)
            // Random (32 bytes)
            write(ByteArray(32))
            // SessionID length = 0
            write(0x00)
            // CipherSuites length = 2 (1 suite)
            write(0x00); write(0x02); write(0x13); write(0x01)
            // CompressionMethods length = 1 (null)
            write(0x01); write(0x00)
            // Extensions length
            write((totalExtensionsLen ushr 8) and 0xFF); write(totalExtensionsLen and 0xFF)
            // Extension SNI (0x0000)
            write(0x00); write(0x00)
            write((sniExtPayloadLen ushr 8) and 0xFF); write(sniExtPayloadLen and 0xFF)
            write((serverNameListLen ushr 8) and 0xFF); write(serverNameListLen and 0xFF)
            write(0x00) // host_name type
            write((hostBytes.size ushr 8) and 0xFF); write(hostBytes.size and 0xFF)
            write(hostBytes)
        }.toByteArray()

        val handshakeLen = body.size
        val recordLen = 4 + handshakeLen
        return ByteArrayOutputStream().apply {
            write(0x16) // Handshake record
            write(0x03); write(0x01) // TLS 1.0 record version
            write((recordLen ushr 8) and 0xFF); write(recordLen and 0xFF)
            write(0x01) // ClientHello
            write((handshakeLen ushr 16) and 0xFF)
            write((handshakeLen ushr 8) and 0xFF)
            write(handshakeLen and 0xFF)
            write(body)
        }.toByteArray()
    }

    @Test
    fun `appearance theme and quota gauge presets round trip and fallback safely`() {
        AppThemePreset.entries.forEach { preset ->
            assertEquals(preset, AppThemePreset.fromId(preset.id))
        }
        assertEquals(AppThemePreset.EMERALD_CYBER, AppThemePreset.fromId(null))
        assertEquals(AppThemePreset.EMERALD_CYBER, AppThemePreset.fromId("unknown_theme"))

        assertEquals(QuotaGaugeStyle.DEFAULT, QuotaGaugeStyle.fromId(QuotaGaugeStyle.DEFAULT.id))
        assertEquals(QuotaGaugeStyle.REMAINING_BAR, QuotaGaugeStyle.fromId("remaining_bar"))
        assertEquals(QuotaGaugeStyle.DEFAULT, QuotaGaugeStyle.fromId(null))
        assertEquals(QuotaGaugeStyle.DEFAULT, QuotaGaugeStyle.fromId("unknown_style"))
        assertEquals(QuotaGaugeStyle.DEFAULT, QuotaGaugeStyle.fromId("liquid_tank"))
    }
}
