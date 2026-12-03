package com.example.vpn

import java.io.ByteArrayOutputStream
import java.util.Locale

sealed interface TlsSniResult {
    data class Found(val hostname: String) : TlsSniResult
    data object NeedMoreData : TlsSniResult
    data object NotFoundOrNotTls : TlsSniResult
}

object PacketDomainInspector {

    val DOH_DOMAINS: Set<String> = setOf(
        "dns.google",
        "dns.google.com",
        "cloudflare-dns.com",
        "mozilla.cloudflare-dns.com",
        "1dot1dot1dot1.cloudflare-dns.com",
        "dns.quad9.net",
        "dns.adguard-dns.com",
        "dns.adguard.com",
        "dns.nextdns.io",
        "doh.opendns.com"
    )

    private val DOH_IPV4_SET: Set<Int> = setOf(
        ipToInt(8, 8, 8, 8),
        ipToInt(8, 8, 4, 4),
        ipToInt(1, 1, 1, 1),
        ipToInt(1, 0, 0, 1),
        ipToInt(9, 9, 9, 9),
        ipToInt(149, 112, 112, 112),
        ipToInt(94, 140, 14, 14),
        ipToInt(94, 140, 15, 15)
    )

    fun isKnownDohIp(ipv4: Int): Boolean = ipv4 in DOH_IPV4_SET

    fun isDohDomain(hostname: String): Boolean {
        return AppDomainCatalog.isDomainBlocked(hostname, DOH_DOMAINS)
    }

    /**
     * Extracts the first DNS question QNAME from a DNS message payload.
     */
    fun extractDnsQueryName(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 13 || offset < 0 || offset + length > data.size) return null
        val end = offset + length

        // Standard DNS query has QR == 0 (bit 7 of byte 2) and QDCOUNT >= 1
        val flagsHigh = data[offset + 2].toInt() and 0xFF
        if ((flagsHigh and 0x80) != 0) return null
        val qdCount = readU16(data, offset + 4)
        if (qdCount <= 0) return null

        var pos = offset + 12
        val sb = StringBuilder()
        var steps = 0
        while (pos < end && steps++ < 128) {
            val labelLen = data[pos].toInt() and 0xFF
            if (labelLen == 0) {
                return if (sb.isEmpty()) null else sb.toString().lowercase(Locale.US)
            }
            // Reject unexpected compression pointer in question section
            if ((labelLen and 0xC0) != 0) return null
            pos += 1
            if (pos + labelLen > end) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 0 until labelLen) {
                val c = (data[pos + i].toInt() and 0xFF).toChar()
                sb.append(c)
            }
            pos += labelLen
        }
        return null
    }

    /**
     * Builds a clean DNS NXDOMAIN (RCODE=3) response packet echoing the original Question section.
     */
    fun buildDnsNxDomainResponse(query: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length < 13 || offset < 0 || offset + length > query.size) return null
        val end = offset + length

        // Find the end of the first question (QNAME terminator 0x00 + 2-byte QTYPE + 2-byte QCLASS)
        var pos = offset + 12
        var steps = 0
        while (pos < end && steps++ < 128) {
            val labelLen = query[pos].toInt() and 0xFF
            if (labelLen == 0) {
                pos += 1
                break
            }
            if ((labelLen and 0xC0) != 0) return null
            pos += 1 + labelLen
        }
        if (pos + 4 > end) return null
        val questionEnd = pos + 4
        val outLen = questionEnd - offset

        val response = ByteArray(outLen)
        System.arraycopy(query, offset, response, 0, outLen)

        // Set QR = 1 (Response), preserve RD (bit 0 of byte 2), set RA = 1 (bit 7 of byte 3), RCODE = 3 (NXDOMAIN)
        response[2] = ((response[2].toInt() and 0x01) or 0x80).toByte()
        response[3] = 0x83.toByte()
        // QDCOUNT = 1, ANCOUNT = 0, NSCOUNT = 0, ARCOUNT = 0
        response[4] = 0x00
        response[5] = 0x01
        response[6] = 0x00
        response[7] = 0x00
        response[8] = 0x00
        response[9] = 0x00
        response[10] = 0x00
        response[11] = 0x00

        return response
    }

    fun looksLikeTlsHandshake(data: ByteArray, length: Int = data.size): Boolean {
        return length >= 1 && (data[0].toInt() and 0xFF) == 0x16
    }

    /**
     * Parses a TLS ClientHello (including fragmented multi-packet ClientHellos) to extract the SNI hostname.
     */
    fun extractTlsSni(data: ByteArray, length: Int = data.size): TlsSniResult {
        if (length < 5) {
            return if (length == 0 || looksLikeTlsHandshake(data, length)) {
                TlsSniResult.NeedMoreData
            } else {
                TlsSniResult.NotFoundOrNotTls
            }
        }
        if ((data[0].toInt() and 0xFF) != 0x16) {
            return TlsSniResult.NotFoundOrNotTls
        }
        val majorVersion = data[1].toInt() and 0xFF
        if (majorVersion != 0x03) {
            return TlsSniResult.NotFoundOrNotTls
        }

        val recordLength = readU16(data, 3)
        if (recordLength <= 0 || recordLength > 16_384) {
            return TlsSniResult.NotFoundOrNotTls
        }

        val handshakeStart = 5
        if (length < handshakeStart + 4) return TlsSniResult.NeedMoreData

        // Handshake type 0x01 = ClientHello
        if ((data[handshakeStart].toInt() and 0xFF) != 0x01) {
            return TlsSniResult.NotFoundOrNotTls
        }

        val clientHelloLength = readU24(data, handshakeStart + 1)
        val expectedHandshakeEnd = handshakeStart + 4 + clientHelloLength
        val availableEnd = minOf(length, handshakeStart + recordLength)

        var pos = handshakeStart + 4
        // ClientVersion (2) + Random (32)
        if (pos + 34 > availableEnd) {
            return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
        }
        pos += 34

        // SessionID
        if (pos + 1 > availableEnd) {
            return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
        }
        val sessionIdLen = data[pos].toInt() and 0xFF
        pos += 1 + sessionIdLen
        if (pos + 2 > availableEnd) {
            return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
        }

        // CipherSuites
        val cipherSuitesLen = readU16(data, pos)
        pos += 2 + cipherSuitesLen
        if (pos + 1 > availableEnd) {
            return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
        }

        // CompressionMethods
        val compressionLen = data[pos].toInt() and 0xFF
        pos += 1 + compressionLen
        if (pos + 2 > availableEnd) {
            return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
        }

        // Extensions total length
        val extensionsLen = readU16(data, pos)
        pos += 2
        val extensionsEnd = minOf(availableEnd, pos + extensionsLen)

        while (pos + 4 <= extensionsEnd) {
            val extType = readU16(data, pos)
            val extLen = readU16(data, pos + 2)
            pos += 4
            if (pos + extLen > extensionsEnd) {
                return if (length < expectedHandshakeEnd) TlsSniResult.NeedMoreData else TlsSniResult.NotFoundOrNotTls
            }
            if (extType == 0x0000) {
                // server_name extension
                if (extLen < 5) return TlsSniResult.NotFoundOrNotTls
                val listLen = readU16(data, pos)
                var listPos = pos + 2
                val listEnd = minOf(pos + 2 + listLen, pos + extLen)
                while (listPos + 3 <= listEnd) {
                    val nameType = data[listPos].toInt() and 0xFF
                    val nameLen = readU16(data, listPos + 1)
                    listPos += 3
                    if (listPos + nameLen > listEnd) break
                    if (nameType == 0x00 && nameLen > 0) {
                        val host = String(data, listPos, nameLen, Charsets.US_ASCII)
                            .trim()
                            .lowercase(Locale.US)
                        if (host.isNotEmpty()) {
                            return TlsSniResult.Found(host)
                        }
                    }
                    listPos += nameLen
                }
            }
            pos += extLen
        }

        return if (length < expectedHandshakeEnd) {
            TlsSniResult.NeedMoreData
        } else {
            TlsSniResult.NotFoundOrNotTls
        }
    }

    private val HTTP_METHODS = listOf(
        "GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "CONNECT ", "PATCH "
    )

    fun looksLikeHttp(data: ByteArray, length: Int = data.size): Boolean {
        if (length < 4) return false
        val prefixLen = minOf(length, 10)
        val prefix = String(data, 0, prefixLen, Charsets.US_ASCII).uppercase(Locale.US)
        return HTTP_METHODS.any { prefix.startsWith(it) }
    }

    sealed interface HttpHostResult {
        data class Found(val hostname: String) : HttpHostResult
        data object NeedMoreData : HttpHostResult
        data object NotFound : HttpHostResult
    }

    fun extractHttpHost(data: ByteArray, length: Int = data.size): HttpHostResult {
        if (length <= 0) return HttpHostResult.NeedMoreData
        val text = String(data, 0, length, Charsets.ISO_8859_1)
        val lines = text.split("\r\n", "\n")
        for (line in lines) {
            if (line.isEmpty()) {
                return HttpHostResult.NotFound
            }
            if (line.startsWith("Host:", ignoreCase = true)) {
                val rawHost = line.substring(5).trim()
                val host = AppDomainCatalog.normalizeHostname(rawHost)
                if (host.isNotEmpty()) {
                    return HttpHostResult.Found(host)
                }
            }
        }
        return if (text.contains("\r\n\r\n") || text.contains("\n\n")) {
            HttpHostResult.NotFound
        } else {
            HttpHostResult.NeedMoreData
        }
    }

    private fun readU16(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readU24(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 16) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            (buf[offset + 2].toInt() and 0xFF)
    }

    private fun ipToInt(a: Int, b: Int, c: Int, d: Int): Int {
        return ((a and 0xFF) shl 24) or
            ((b and 0xFF) shl 16) or
            ((c and 0xFF) shl 8) or
            (d and 0xFF)
    }
}
