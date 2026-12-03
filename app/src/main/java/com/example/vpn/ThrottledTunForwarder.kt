package com.example.vpn

import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.min

class TokenBucket(
    bytesPerSecond: Long,
    burstBytes: Long = maxOf(bytesPerSecond / 2L, 32_768L),
    private val nanoTimeProvider: () -> Long = { System.nanoTime() }
) {
    private val rateBytesPerSec: Double = bytesPerSecond.coerceAtLeast(1024L).toDouble()
    private val capacityBytes: Double = burstBytes.coerceAtLeast(16_384L).toDouble()
    private var availableTokens: Double = capacityBytes
    private var lastRefillNanos: Long = nanoTimeProvider()

    @Synchronized
    fun refill() {
        val now = nanoTimeProvider()
        val elapsedNanos = (now - lastRefillNanos).coerceAtLeast(0L)
        if (elapsedNanos > 0L) {
            val added = (elapsedNanos.toDouble() / 1_000_000_000.0) * rateBytesPerSec
            availableTokens = min(capacityBytes, availableTokens + added)
            lastRefillNanos = now
        }
    }

    @Synchronized
    fun availableBytes(): Int {
        refill()
        return availableTokens.toInt().coerceAtLeast(0)
    }

    /**
     * Tries to consume [bytes] tokens. Returns 0L on success, or >0 estimated wait in milliseconds
     * when the bucket does not yet hold enough tokens.
     */
    @Synchronized
    fun tryConsumeOrDelayMs(bytes: Int): Long {
        if (bytes <= 0) return 0L
        refill()
        val needed = min(bytes.toDouble(), capacityBytes)
        return if (availableTokens >= needed) {
            availableTokens -= needed
            0L
        } else {
            val deficit = needed - availableTokens
            ceil((deficit / rateBytesPerSec) * 1000.0).toLong().coerceAtLeast(1L)
        }
    }

    /**
     * Refunds [bytes] unused tokens back to the bucket (clamped to burst capacity).
     */
    @Synchronized
    fun refund(bytes: Int) {
        if (bytes <= 0) return
        availableTokens = min(capacityBytes, availableTokens + bytes.toDouble())
    }
}

object Ipv4PacketCodec {
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class ParsedPacket(
        val protocol: Int,
        val srcIp: Int,
        val dstIp: Int,
        val srcPort: Int,
        val dstPort: Int,
        val tcpSeqNum: Long = 0L,
        val tcpAckNum: Long = 0L,
        val tcpFlags: Int = 0,
        val tcpWindow: Int = 65535,
        val payloadOffset: Int,
        val payloadLength: Int
    )

    fun parse(packet: ByteArray, length: Int): ParsedPacket? {
        if (length < 20) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihlBytes = (packet[0].toInt() and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null

        val totalLength = readU16(packet, 2)
        if (totalLength < ihlBytes || totalLength > length) return null

        val protocol = packet[9].toInt() and 0xFF
        val srcIp = readS32(packet, 12)
        val dstIp = readS32(packet, 16)

        return when (protocol) {
            PROTO_TCP -> {
                if (totalLength < ihlBytes + 20) return null
                val srcPort = readU16(packet, ihlBytes)
                val dstPort = readU16(packet, ihlBytes + 2)
                val seqNum = readU32(packet, ihlBytes + 4)
                val ackNum = readU32(packet, ihlBytes + 8)
                val dataOffset = ((packet[ihlBytes + 12].toInt() ushr 4) and 0x0F) * 4
                if (dataOffset < 20 || totalLength < ihlBytes + dataOffset) return null
                val flags = packet[ihlBytes + 13].toInt() and 0x3F
                val window = readU16(packet, ihlBytes + 14)
                val payloadOffset = ihlBytes + dataOffset
                val payloadLength = (totalLength - payloadOffset).coerceAtLeast(0)
                ParsedPacket(
                    protocol = protocol,
                    srcIp = srcIp,
                    dstIp = dstIp,
                    srcPort = srcPort,
                    dstPort = dstPort,
                    tcpSeqNum = seqNum,
                    tcpAckNum = ackNum,
                    tcpFlags = flags,
                    tcpWindow = window,
                    payloadOffset = payloadOffset,
                    payloadLength = payloadLength
                )
            }

            PROTO_UDP -> {
                if (totalLength < ihlBytes + 8) return null
                val srcPort = readU16(packet, ihlBytes)
                val dstPort = readU16(packet, ihlBytes + 2)
                val payloadOffset = ihlBytes + 8
                val payloadLength = (totalLength - payloadOffset).coerceAtLeast(0)
                ParsedPacket(
                    protocol = protocol,
                    srcIp = srcIp,
                    dstIp = dstIp,
                    srcPort = srcPort,
                    dstPort = dstPort,
                    payloadOffset = payloadOffset,
                    payloadLength = payloadLength
                )
            }

            else -> null
        }
    }

    fun buildUdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
        payloadLength: Int = payload.size
    ): ByteArray {
        val udpLen = 8 + payloadLength
        val totalLen = 20 + udpLen
        val packet = ByteArray(totalLen)

        writeIpv4Header(packet, totalLen, PROTO_UDP, srcIp, dstIp)

        writeU16(packet, 20, srcPort)
        writeU16(packet, 22, dstPort)
        writeU16(packet, 24, udpLen)
        writeU16(packet, 26, 0)
        if (payloadLength > 0) {
            System.arraycopy(payload, 0, packet, 28, payloadLength)
        }

        val udpChecksum = computeTransportChecksum(
            srcIp = srcIp,
            dstIp = dstIp,
            protocol = PROTO_UDP,
            segment = packet,
            offset = 20,
            length = udpLen
        )
        writeU16(packet, 26, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return packet
    }

    fun buildTcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray? = null,
        payloadLength: Int = payload?.size ?: 0
    ): ByteArray {
        val tcpLen = 20 + payloadLength
        val totalLen = 20 + tcpLen
        val packet = ByteArray(totalLen)

        writeIpv4Header(packet, totalLen, PROTO_TCP, srcIp, dstIp)

        writeU16(packet, 20, srcPort)
        writeU16(packet, 22, dstPort)
        writeU32(packet, 24, seqNum)
        writeU32(packet, 28, ackNum)
        packet[32] = 0x50.toByte() // 5 words (20 bytes)
        packet[33] = (flags and 0x3F).toByte()
        writeU16(packet, 34, window.coerceIn(0, 65535))
        writeU16(packet, 36, 0) // Checksum placeholder
        writeU16(packet, 38, 0) // Urgent pointer
        if (payload != null && payloadLength > 0) {
            System.arraycopy(payload, 0, packet, 40, payloadLength)
        }

        val tcpChecksum = computeTransportChecksum(
            srcIp = srcIp,
            dstIp = dstIp,
            protocol = PROTO_TCP,
            segment = packet,
            offset = 20,
            length = tcpLen
        )
        writeU16(packet, 36, tcpChecksum)
        return packet
    }

    private fun writeIpv4Header(
        packet: ByteArray,
        totalLen: Int,
        protocol: Int,
        srcIp: Int,
        dstIp: Int
    ) {
        packet[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        packet[1] = 0x00
        writeU16(packet, 2, totalLen)
        writeU16(packet, 4, 0)
        writeU16(packet, 6, 0x4000) // Don't fragment
        packet[8] = 64.toByte() // TTL
        packet[9] = protocol.toByte()
        writeU16(packet, 10, 0) // Checksum placeholder
        writeS32(packet, 12, srcIp)
        writeS32(packet, 16, dstIp)
        val ipChecksum = computeIpv4Checksum(packet, 0, 20)
        writeU16(packet, 10, ipChecksum)
    }

    fun computeIpv4Checksum(packet: ByteArray, offset: Int, ihlBytes: Int): Int {
        var sum = 0L
        var i = 0
        while (i + 1 < ihlBytes) {
            sum += readU16(packet, offset + i)
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun computeTransportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        segment: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        var sum = 0L
        // Pseudo-header
        sum += ((srcIp ushr 16) and 0xFFFF).toLong()
        sum += (srcIp and 0xFFFF).toLong()
        sum += ((dstIp ushr 16) and 0xFFFF).toLong()
        sum += (dstIp and 0xFFFF).toLong()
        sum += (protocol and 0xFF).toLong()
        sum += (length and 0xFFFF).toLong()

        var i = 0
        while (i + 1 < length) {
            sum += readU16(segment, offset + i).toLong()
            i += 2
        }
        if (i < length) {
            sum += ((segment[offset + i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun ipIntToInetAddress(ip: Int): InetAddress {
        val bytes = byteArrayOf(
            ((ip ushr 24) and 0xFF).toByte(),
            ((ip ushr 16) and 0xFF).toByte(),
            ((ip ushr 8) and 0xFF).toByte(),
            (ip and 0xFF).toByte()
        )
        return InetAddress.getByAddress(bytes)
    }

    private fun readU16(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readS32(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
    }

    private fun readU32(buf: ByteArray, offset: Int): Long {
        return readS32(buf, offset).toLong() and 0xFFFFFFFFL
    }

    private fun writeU16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeS32(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeU32(buf: ByteArray, offset: Int, value: Long) {
        writeS32(buf, offset, (value and 0xFFFFFFFFL).toInt())
    }
}

class ThrottledTunForwarder(
    private val vpnService: VpnService,
    private val tunFd: FileDescriptor,
    speedLimitKbps: Long,
    private val blockedUids: Set<Int>,
    private val blockedDomains: Set<String> = emptySet()
) {
    companion object {
        private const val MAX_TCP_PAYLOAD = 1400
        private const val MAX_UDP_PAYLOAD = 1440
        private const val MAX_INSPECTION_BYTES = 4096
        private const val UNTHROTTLED_READ_BURST = 8
        private const val TCP_IDLE_TIMEOUT_MS = 120_000L
        private const val UDP_IDLE_TIMEOUT_MS = 45_000L
        private const val MAX_PENDING_UPLOAD_BYTES = 131_072
    }

    private data class SessionKey(
        val protocol: Int,
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int
    )

    private enum class TcpState {
        CONNECTING,
        ESTABLISHED,
        FIN_WAIT,
        CLOSED
    }

    private data class DeferredUploadChunk(
        val payload: ByteArray,
        val ackTarget: Long
    )

    private class TcpSession(
        val key: SessionKey,
        val channel: SocketChannel,
        var selectionKey: SelectionKey?,
        var state: TcpState,
        var clientSeq: Long,
        var mySeq: Long,
        var lastActivityMs: Long,
        var readResumeAtMs: Long = 0L,
        var uploadResumeAtMs: Long = 0L,
        var clientFinReceived: Boolean = false,
        var domainInspected: Boolean = true,
        val inspectionBuffer: ByteArrayOutputStream = ByteArrayOutputStream(),
        val pendingUploadAckChunks: ArrayDeque<DeferredUploadChunk> = ArrayDeque(),
        val outboundBuffers: ArrayDeque<ByteBuffer> = ArrayDeque()
    ) {
        var bufferedUploadBytes: Int = 0
    }

    private class UdpSession(
        val key: SessionKey,
        val channel: DatagramChannel,
        var selectionKey: SelectionKey?,
        var lastActivityMs: Long,
        var readResumeAtMs: Long = 0L
    )

    private val running = AtomicBoolean(false)
    private val isThrottled = speedLimitKbps > 0L
    private val hasBlockedDomains = blockedDomains.isNotEmpty()
    private val bytesPerSecond = (speedLimitKbps.coerceAtLeast(1L) * 1000L / 8L).coerceAtLeast(1024L)
    private val downloadBucket = TokenBucket(bytesPerSecond)
    private val uploadBucket = TokenBucket(bytesPerSecond)

    private val selector: Selector = Selector.open()
    private val incomingPackets = ConcurrentLinkedQueue<Pair<Ipv4PacketCodec.ParsedPacket, ByteArray>>()
    private val tcpSessions = ConcurrentHashMap<SessionKey, TcpSession>()
    private val udpSessions = ConcurrentHashMap<SessionKey, UdpSession>()
    private val tunWriteLock = Any()
    private val tunOutputStream = FileOutputStream(tunFd)
    private val seqSeed = AtomicLong(System.nanoTime() and 0x7FFFFFFFL)
    private val connectivityManager: ConnectivityManager? =
        vpnService.getSystemService(ConnectivityManager::class.java)

    private var readerThread: Thread? = null
    private var selectorThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return

        selectorThread = Thread({
            runSelectorLoop()
        }, "Gigatak-TunSelector").apply {
            isDaemon = true
            start()
        }

        readerThread = Thread({
            runTunReaderLoop()
        }, "Gigatak-TunReader").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            selector.wakeup()
        } catch (_: Exception) {
            // Ignore
        }
        readerThread?.interrupt()
        selectorThread?.interrupt()
        closeAllSessions()
        try {
            selector.close()
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun runTunReaderLoop() {
        val buf = ByteArray(32767)
        try {
            FileInputStream(tunFd).use { input ->
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    val len = input.read(buf)
                    if (len < 0) break
                    if (len == 0) continue

                    val parsed = Ipv4PacketCodec.parse(buf, len) ?: continue
                    val copy = buf.copyOf(len)
                    incomingPackets.offer(parsed to copy)
                    selector.wakeup()
                }
            }
        } catch (_: IOException) {
            // Normal on TUN close
        } catch (_: InterruptedException) {
            // Normal on stop
        }
    }

    private fun runSelectorLoop() {
        val readBuf = ByteBuffer.allocate(MAX_UDP_PAYLOAD + 64)
        var lastCleanupMs = System.currentTimeMillis()

        while (running.get() && !Thread.currentThread().isInterrupted) {
            try {
                drainIncomingPackets()

                val nowMs = System.currentTimeMillis()
                val nextWakeDelayMs = processDeferredTimers(nowMs)

                if (nowMs - lastCleanupMs >= 5_000L) {
                    lastCleanupMs = nowMs
                    cleanupIdleSessions(nowMs)
                }

                val selectTimeout = nextWakeDelayMs.coerceIn(10L, 1_000L)
                selector.select(selectTimeout)

                val keys = selector.selectedKeys().iterator()
                while (keys.hasNext()) {
                    val key = keys.next()
                    keys.remove()
                    if (!key.isValid) continue

                    when (val att = key.attachment()) {
                        is TcpSession -> handleTcpSelection(att, key)
                        is UdpSession -> handleUdpSelection(att, key, readBuf)
                    }
                }
            } catch (_: IOException) {
                if (!running.get()) break
            } catch (_: InterruptedException) {
                break
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
        closeAllSessions()
    }

    private fun drainIncomingPackets() {
        while (true) {
            val item = incomingPackets.poll() ?: break
            val (pkt, raw) = item
            when (pkt.protocol) {
                Ipv4PacketCodec.PROTO_TCP -> handleOutgoingTcp(pkt, raw)
                Ipv4PacketCodec.PROTO_UDP -> handleOutgoingUdp(pkt, raw)
            }
        }
    }

    private fun handleOutgoingTcp(pkt: Ipv4PacketCodec.ParsedPacket, raw: ByteArray) {
        val key = SessionKey(
            protocol = Ipv4PacketCodec.PROTO_TCP,
            srcIp = pkt.srcIp,
            srcPort = pkt.srcPort,
            dstIp = pkt.dstIp,
            dstPort = pkt.dstPort
        )
        val nowMs = System.currentTimeMillis()
        val isSyn = (pkt.tcpFlags and Ipv4PacketCodec.TCP_SYN) != 0 &&
            (pkt.tcpFlags and Ipv4PacketCodec.TCP_ACK) == 0
        val isRst = (pkt.tcpFlags and Ipv4PacketCodec.TCP_RST) != 0
        val isFin = (pkt.tcpFlags and Ipv4PacketCodec.TCP_FIN) != 0

        if (isRst) {
            tcpSessions.remove(key)?.let { closeTcpSession(it) }
            return
        }

        if (isSyn) {
            if (isPacketFromBlockedUid(pkt)) {
                sendTcpResetToTun(pkt)
                return
            }
            if (hasBlockedDomains) {
                // Force DNS fallback away from DoT (853) & direct-IP DoH (443) so DNS & SNI filters inspect domains
                if (pkt.dstPort == 853 ||
                    (pkt.dstPort == 443 && PacketDomainInspector.isKnownDohIp(pkt.dstIp))
                ) {
                    sendTcpResetToTun(pkt)
                    return
                }
            }
            tcpSessions.remove(key)?.let { closeTcpSession(it) }

            val channel = try {
                SocketChannel.open().apply {
                    configureBlocking(false)
                    socket().tcpNoDelay = true
                }
            } catch (_: Exception) {
                sendTcpResetToTun(pkt)
                return
            }

            if (!vpnService.protect(channel.socket())) {
                closeQuietly(channel)
                sendTcpResetToTun(pkt)
                return
            }

            val initialSeq = seqSeed.addAndGet(65_537L) and 0xFFFFFFFFL
            val session = TcpSession(
                key = key,
                channel = channel,
                selectionKey = null,
                state = TcpState.CONNECTING,
                clientSeq = (pkt.tcpSeqNum + 1L) and 0xFFFFFFFFL,
                mySeq = initialSeq,
                lastActivityMs = nowMs,
                domainInspected = !hasBlockedDomains
            )

            try {
                val remoteAddr = InetSocketAddress(Ipv4PacketCodec.ipIntToInetAddress(pkt.dstIp), pkt.dstPort)
                val connectedImmediately = channel.connect(remoteAddr)
                if (connectedImmediately) {
                    session.selectionKey = channel.register(selector, SelectionKey.OP_READ, session)
                    session.state = TcpState.ESTABLISHED
                    sendTcpSynAckToTun(session)
                } else {
                    session.selectionKey = channel.register(selector, SelectionKey.OP_CONNECT, session)
                }
                tcpSessions[key] = session
            } catch (_: Exception) {
                closeQuietly(channel)
                sendTcpResetToTun(pkt)
            }
            return
        }

        val session = tcpSessions[key] ?: run {
            if (pkt.payloadLength > 0 || isFin) {
                sendTcpResetToTun(pkt)
            }
            return
        }
        session.lastActivityMs = nowMs

        if (pkt.payloadLength > 0) {
            if (pkt.tcpSeqNum == session.clientSeq) {
                val payload = raw.copyOfRange(pkt.payloadOffset, pkt.payloadOffset + pkt.payloadLength)
                val nextClientSeq = (session.clientSeq + pkt.payloadLength.toLong()) and 0xFFFFFFFFL
                session.clientSeq = nextClientSeq

                if (!session.domainInspected && hasBlockedDomains) {
                    val inspectionOutcome = inspectTcpPayloadForBlockedDomain(session, payload)
                    when (inspectionOutcome) {
                        TcpInspectionOutcome.BLOCK -> {
                            sendTcpResetToTun(session)
                            tcpSessions.remove(key)
                            closeTcpSession(session)
                            return
                        }
                        TcpInspectionOutcome.NEED_MORE_DATA -> {
                            sendTcpAckToTun(session)
                            return
                        }
                        TcpInspectionOutcome.ALLOW -> {
                            val combinedPayload = session.inspectionBuffer.toByteArray()
                            session.inspectionBuffer.reset()
                            session.domainInspected = true
                            enqueueTcpUploadPayload(session, combinedPayload, nextClientSeq, nowMs)
                        }
                    }
                } else {
                    enqueueTcpUploadPayload(session, payload, nextClientSeq, nowMs)
                }
            } else {
                // Re-ACK expected sequence so sender aligns cleanly without dropping connection
                sendTcpAckToTun(session)
            }
        }

        if (isFin && !session.clientFinReceived) {
            session.clientFinReceived = true
            session.clientSeq = (session.clientSeq + 1L) and 0xFFFFFFFFL
            sendTcpAckToTun(session)
            if (session.outboundBuffers.isEmpty() && session.pendingUploadAckChunks.isEmpty()) {
                try {
                    session.channel.shutdownOutput()
                } catch (_: Exception) {
                    // Ignore
                }
                session.state = TcpState.FIN_WAIT
            }
        }
    }

    private enum class TcpInspectionOutcome {
        ALLOW,
        NEED_MORE_DATA,
        BLOCK
    }

    private fun inspectTcpPayloadForBlockedDomain(
        session: TcpSession,
        chunk: ByteArray
    ): TcpInspectionOutcome {
        session.inspectionBuffer.write(chunk)
        val data = session.inspectionBuffer.toByteArray()

        // TCP DNS (port 53): 2-byte length prefix followed by DNS message
        if (session.key.dstPort == 53 && data.size >= 15) {
            val qname = PacketDomainInspector.extractDnsQueryName(data, 2, data.size - 2)
            if (qname != null &&
                (AppDomainCatalog.isDomainBlocked(qname, blockedDomains) ||
                    PacketDomainInspector.isDohDomain(qname))
            ) {
                return TcpInspectionOutcome.BLOCK
            }
            return TcpInspectionOutcome.ALLOW
        }

        // TLS ClientHello SNI inspection (HTTPS / any TLS port)
        if (PacketDomainInspector.looksLikeTlsHandshake(data, data.size)) {
            return when (val sniResult = PacketDomainInspector.extractTlsSni(data, data.size)) {
                is TlsSniResult.Found -> {
                    if (AppDomainCatalog.isDomainBlocked(sniResult.hostname, blockedDomains) ||
                        PacketDomainInspector.isDohDomain(sniResult.hostname)
                    ) {
                        TcpInspectionOutcome.BLOCK
                    } else {
                        TcpInspectionOutcome.ALLOW
                    }
                }
                TlsSniResult.NeedMoreData -> {
                    if (data.size < MAX_INSPECTION_BYTES) {
                        TcpInspectionOutcome.NEED_MORE_DATA
                    } else {
                        TcpInspectionOutcome.ALLOW
                    }
                }
                TlsSniResult.NotFoundOrNotTls -> TcpInspectionOutcome.ALLOW
            }
        }

        // Plain HTTP Host header inspection
        if (session.key.dstPort == 80 || PacketDomainInspector.looksLikeHttp(data, data.size)) {
            return when (val httpResult = PacketDomainInspector.extractHttpHost(data, data.size)) {
                is PacketDomainInspector.HttpHostResult.Found -> {
                    if (AppDomainCatalog.isDomainBlocked(httpResult.hostname, blockedDomains)) {
                        TcpInspectionOutcome.BLOCK
                    } else {
                        TcpInspectionOutcome.ALLOW
                    }
                }
                PacketDomainInspector.HttpHostResult.NeedMoreData -> {
                    if (data.size < MAX_INSPECTION_BYTES) {
                        TcpInspectionOutcome.NEED_MORE_DATA
                    } else {
                        TcpInspectionOutcome.ALLOW
                    }
                }
                PacketDomainInspector.HttpHostResult.NotFound -> TcpInspectionOutcome.ALLOW
            }
        }

        return TcpInspectionOutcome.ALLOW
    }

    private fun enqueueTcpUploadPayload(
        session: TcpSession,
        payload: ByteArray,
        ackTarget: Long,
        nowMs: Long
    ) {
        if (payload.isEmpty()) return
        if (session.bufferedUploadBytes + payload.size <= MAX_PENDING_UPLOAD_BYTES) {
            session.bufferedUploadBytes += payload.size
            session.pendingUploadAckChunks.addLast(DeferredUploadChunk(payload, ackTarget))
            flushPendingTcpUpload(session, nowMs)
        }
    }

    private fun flushPendingTcpUpload(session: TcpSession, nowMs: Long) {
        if (isThrottled && session.uploadResumeAtMs > nowMs) return
        while (session.pendingUploadAckChunks.isNotEmpty()) {
            val head = session.pendingUploadAckChunks.first()
            if (isThrottled) {
                val delayMs = uploadBucket.tryConsumeOrDelayMs(head.payload.size)
                if (delayMs > 0L) {
                    session.uploadResumeAtMs = nowMs + delayMs
                    return
                }
            }
            session.pendingUploadAckChunks.removeFirst()
            session.bufferedUploadBytes = (session.bufferedUploadBytes - head.payload.size).coerceAtLeast(0)
            session.outboundBuffers.addLast(ByteBuffer.wrap(head.payload))
            addInterestOps(session.selectionKey, SelectionKey.OP_WRITE)
            sendTcpAckToTun(session, ackOverride = head.ackTarget)
        }
        session.uploadResumeAtMs = 0L
    }

    private fun handleTcpSelection(session: TcpSession, key: SelectionKey) {
        val nowMs = System.currentTimeMillis()
        session.lastActivityMs = nowMs

        if (key.isConnectable) {
            try {
                if (session.channel.finishConnect()) {
                    session.state = TcpState.ESTABLISHED
                    sendTcpSynAckToTun(session)
                    val ops = if (session.outboundBuffers.isNotEmpty()) {
                        SelectionKey.OP_READ or SelectionKey.OP_WRITE
                    } else {
                        SelectionKey.OP_READ
                    }
                    key.interestOps(ops)
                }
            } catch (_: Exception) {
                sendTcpResetToTun(session)
                tcpSessions.remove(session.key)
                closeTcpSession(session)
            }
            return
        }

        if (key.isValid && key.isWritable) {
            try {
                while (session.outboundBuffers.isNotEmpty()) {
                    val buf = session.outboundBuffers.first()
                    session.channel.write(buf)
                    if (buf.hasRemaining()) {
                        break
                    }
                    session.outboundBuffers.removeFirst()
                }
                if (session.outboundBuffers.isEmpty()) {
                    removeInterestOps(key, SelectionKey.OP_WRITE)
                    if (session.clientFinReceived && session.pendingUploadAckChunks.isEmpty()) {
                        try {
                            session.channel.shutdownOutput()
                        } catch (_: Exception) {
                            // Ignore
                        }
                        session.state = TcpState.FIN_WAIT
                    }
                }
            } catch (_: Exception) {
                sendTcpResetToTun(session)
                tcpSessions.remove(session.key)
                closeTcpSession(session)
                return
            }
        }

        if (key.isValid && key.isReadable) {
            val maxIterations = if (isThrottled) 1 else UNTHROTTLED_READ_BURST
            val readBuffer = ByteBuffer.allocate(MAX_TCP_PAYLOAD)
            repeat(maxIterations) {
                if (isThrottled) {
                    val delayMs = downloadBucket.tryConsumeOrDelayMs(MAX_TCP_PAYLOAD)
                    if (delayMs > 0L) {
                        session.readResumeAtMs = nowMs + delayMs
                        removeInterestOps(key, SelectionKey.OP_READ)
                        return
                    }
                }

                readBuffer.clear()
                val bytesRead = try {
                    session.channel.read(readBuffer)
                } catch (_: Exception) {
                    if (isThrottled) downloadBucket.refund(MAX_TCP_PAYLOAD)
                    sendTcpResetToTun(session)
                    tcpSessions.remove(session.key)
                    closeTcpSession(session)
                    return
                }

                if (bytesRead < 0) {
                    if (isThrottled) downloadBucket.refund(MAX_TCP_PAYLOAD)
                    sendTcpFinAckToTun(session)
                    tcpSessions.remove(session.key)
                    closeTcpSession(session)
                    return
                }

                if (bytesRead == 0) {
                    if (isThrottled) downloadBucket.refund(MAX_TCP_PAYLOAD)
                    return
                }

                if (isThrottled && bytesRead < MAX_TCP_PAYLOAD) {
                    downloadBucket.refund(MAX_TCP_PAYLOAD - bytesRead)
                }

                val payload = ByteArray(bytesRead)
                readBuffer.flip()
                readBuffer.get(payload)

                val responsePacket = Ipv4PacketCodec.buildTcpPacket(
                    srcIp = session.key.dstIp,
                    dstIp = session.key.srcIp,
                    srcPort = session.key.dstPort,
                    dstPort = session.key.srcPort,
                    seqNum = session.mySeq,
                    ackNum = session.clientSeq,
                    flags = Ipv4PacketCodec.TCP_ACK or Ipv4PacketCodec.TCP_PSH,
                    payload = payload,
                    payloadLength = bytesRead
                )
                session.mySeq = (session.mySeq + bytesRead.toLong()) and 0xFFFFFFFFL
                writeToTun(responsePacket)

                if (bytesRead < MAX_TCP_PAYLOAD) return
            }
        }
    }

    private fun handleOutgoingUdp(pkt: Ipv4PacketCodec.ParsedPacket, raw: ByteArray) {
        if (hasBlockedDomains) {
            // Force QUIC (UDP 443) and DoT/DoQ (UDP 853) fallback to TCP 443 / UDP 53 for domain filtering
            if (pkt.dstPort == 443 || pkt.dstPort == 853) {
                return
            }
            if (pkt.dstPort == 53 && pkt.payloadLength >= 13) {
                val qname = PacketDomainInspector.extractDnsQueryName(raw, pkt.payloadOffset, pkt.payloadLength)
                if (qname != null &&
                    (AppDomainCatalog.isDomainBlocked(qname, blockedDomains) ||
                        PacketDomainInspector.isDohDomain(qname))
                ) {
                    val nxDomainPayload = PacketDomainInspector.buildDnsNxDomainResponse(
                        raw,
                        pkt.payloadOffset,
                        pkt.payloadLength
                    )
                    if (nxDomainPayload != null) {
                        val responsePacket = Ipv4PacketCodec.buildUdpPacket(
                            srcIp = pkt.dstIp,
                            dstIp = pkt.srcIp,
                            srcPort = pkt.dstPort,
                            dstPort = pkt.srcPort,
                            payload = nxDomainPayload,
                            payloadLength = nxDomainPayload.size
                        )
                        writeToTun(responsePacket)
                    }
                    return
                }
            }
        }

        val key = SessionKey(
            protocol = Ipv4PacketCodec.PROTO_UDP,
            srcIp = pkt.srcIp,
            srcPort = pkt.srcPort,
            dstIp = pkt.dstIp,
            dstPort = pkt.dstPort
        )
        val nowMs = System.currentTimeMillis()
        var session = udpSessions[key]

        if (session == null) {
            if (isPacketFromBlockedUid(pkt)) {
                return
            }
            val channel = try {
                DatagramChannel.open().apply {
                    configureBlocking(false)
                }
            } catch (_: Exception) {
                return
            }
            if (!vpnService.protect(channel.socket())) {
                closeQuietly(channel)
                return
            }
            try {
                channel.connect(InetSocketAddress(Ipv4PacketCodec.ipIntToInetAddress(pkt.dstIp), pkt.dstPort))
                val selKey = channel.register(selector, SelectionKey.OP_READ, null)
                session = UdpSession(
                    key = key,
                    channel = channel,
                    selectionKey = selKey,
                    lastActivityMs = nowMs
                )
                selKey.attach(session)
                udpSessions[key] = session
            } catch (_: Exception) {
                closeQuietly(channel)
                return
            }
        }

        session.lastActivityMs = nowMs
        if (pkt.payloadLength <= 0) return

        // Always allow DNS (port 53) or consume upload tokens when speed limiting is active
        if (isThrottled && pkt.dstPort != 53 && uploadBucket.tryConsumeOrDelayMs(pkt.payloadLength) > 0L) {
            return
        }

        try {
            val buf = ByteBuffer.wrap(raw, pkt.payloadOffset, pkt.payloadLength)
            session.channel.write(buf)
        } catch (_: Exception) {
            udpSessions.remove(key)
            closeUdpSession(session)
        }
    }

    private fun handleUdpSelection(session: UdpSession, key: SelectionKey, readBuf: ByteBuffer) {
        if (!key.isValid || !key.isReadable) return
        val nowMs = System.currentTimeMillis()
        session.lastActivityMs = nowMs

        if (isThrottled && session.key.dstPort != 53) {
            val delayMs = downloadBucket.tryConsumeOrDelayMs(MAX_UDP_PAYLOAD)
            if (delayMs > 0L) {
                session.readResumeAtMs = nowMs + delayMs
                removeInterestOps(key, SelectionKey.OP_READ)
                return
            }
        }

        readBuf.clear()
        val bytesRead = try {
            session.channel.read(readBuf)
        } catch (_: Exception) {
            if (isThrottled && session.key.dstPort != 53) downloadBucket.refund(MAX_UDP_PAYLOAD)
            udpSessions.remove(session.key)
            closeUdpSession(session)
            return
        }

        if (bytesRead <= 0) {
            if (isThrottled && session.key.dstPort != 53) downloadBucket.refund(MAX_UDP_PAYLOAD)
            return
        }

        if (isThrottled && session.key.dstPort != 53 && bytesRead < MAX_UDP_PAYLOAD) {
            downloadBucket.refund(MAX_UDP_PAYLOAD - bytesRead)
        }

        val copyLen = bytesRead.coerceAtMost(MAX_UDP_PAYLOAD)
        val payload = ByteArray(copyLen)
        readBuf.flip()
        readBuf.get(payload)

        val response = Ipv4PacketCodec.buildUdpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            payload = payload,
            payloadLength = copyLen
        )
        writeToTun(response)
    }

    private fun processDeferredTimers(nowMs: Long): Long {
        var nextWakeMs = 500L

        for (session in tcpSessions.values) {
            if (session.pendingUploadAckChunks.isNotEmpty()) {
                if (session.uploadResumeAtMs <= nowMs) {
                    flushPendingTcpUpload(session, nowMs)
                }
                if (session.uploadResumeAtMs > nowMs) {
                    nextWakeMs = min(nextWakeMs, session.uploadResumeAtMs - nowMs)
                }
            }
            if (session.readResumeAtMs > 0L) {
                if (session.readResumeAtMs <= nowMs) {
                    session.readResumeAtMs = 0L
                    if (session.state == TcpState.ESTABLISHED) {
                        addInterestOps(session.selectionKey, SelectionKey.OP_READ)
                    }
                } else {
                    nextWakeMs = min(nextWakeMs, session.readResumeAtMs - nowMs)
                }
            }
        }

        for (session in udpSessions.values) {
            if (session.readResumeAtMs > 0L) {
                if (session.readResumeAtMs <= nowMs) {
                    session.readResumeAtMs = 0L
                    addInterestOps(session.selectionKey, SelectionKey.OP_READ)
                } else {
                    nextWakeMs = min(nextWakeMs, session.readResumeAtMs - nowMs)
                }
            }
        }

        return nextWakeMs.coerceAtLeast(5L)
    }

    private fun cleanupIdleSessions(nowMs: Long) {
        val tcpIter = tcpSessions.entries.iterator()
        while (tcpIter.hasNext()) {
            val entry = tcpIter.next()
            val session = entry.value
            if (nowMs - session.lastActivityMs > TCP_IDLE_TIMEOUT_MS || session.state == TcpState.CLOSED) {
                tcpIter.remove()
                closeTcpSession(session)
            }
        }

        val udpIter = udpSessions.entries.iterator()
        while (udpIter.hasNext()) {
            val entry = udpIter.next()
            val session = entry.value
            if (nowMs - session.lastActivityMs > UDP_IDLE_TIMEOUT_MS) {
                udpIter.remove()
                closeUdpSession(session)
            }
        }
    }

    private fun isPacketFromBlockedUid(pkt: Ipv4PacketCodec.ParsedPacket): Boolean {
        if (blockedUids.isEmpty()) return false
        val uid = resolveOwnerUid(pkt)
        return uid != Process.INVALID_UID && uid in blockedUids
    }

    private fun resolveOwnerUid(pkt: Ipv4PacketCodec.ParsedPacket): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && connectivityManager != null) {
            try {
                val local = InetSocketAddress(Ipv4PacketCodec.ipIntToInetAddress(pkt.srcIp), pkt.srcPort)
                val remote = InetSocketAddress(Ipv4PacketCodec.ipIntToInetAddress(pkt.dstIp), pkt.dstPort)
                val uid = connectivityManager.getConnectionOwnerUid(pkt.protocol, local, remote)
                if (uid != Process.INVALID_UID) {
                    return uid
                }
            } catch (_: Exception) {
                // Fall back to /proc/net scan
            }
        }
        return resolveUidFromProcNet(pkt.protocol, pkt.srcPort)
    }

    private fun resolveUidFromProcNet(protocol: Int, localPort: Int): Int {
        val files = when (protocol) {
            Ipv4PacketCodec.PROTO_TCP -> listOf("/proc/net/tcp6", "/proc/net/tcp")
            Ipv4PacketCodec.PROTO_UDP -> listOf("/proc/net/udp6", "/proc/net/udp")
            else -> return Process.INVALID_UID
        }
        val portHex = localPort.toString(16).uppercase().padStart(4, '0')
        for (path in files) {
            try {
                val file = File(path)
                if (!file.canRead()) continue
                file.bufferedReader().useLines { lines ->
                    lines.drop(1).forEach { line ->
                        val parts = line.trim().split(Regex("\\s+"))
                        if (parts.size > 7) {
                            val localAddrPort = parts[1]
                            val colonIdx = localAddrPort.indexOf(':')
                            if (colonIdx > 0 &&
                                localAddrPort.substring(colonIdx + 1).equals(portHex, ignoreCase = true)
                            ) {
                                return parts[7].toIntOrNull() ?: Process.INVALID_UID
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Restricted on some Android builds; ignored safely
            }
        }
        return Process.INVALID_UID
    }

    private fun sendTcpSynAckToTun(session: TcpSession) {
        val packet = Ipv4PacketCodec.buildTcpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            seqNum = session.mySeq,
            ackNum = session.clientSeq,
            flags = Ipv4PacketCodec.TCP_SYN or Ipv4PacketCodec.TCP_ACK
        )
        session.mySeq = (session.mySeq + 1L) and 0xFFFFFFFFL
        writeToTun(packet)
    }

    private fun sendTcpAckToTun(session: TcpSession, ackOverride: Long = session.clientSeq) {
        val packet = Ipv4PacketCodec.buildTcpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            seqNum = session.mySeq,
            ackNum = ackOverride,
            flags = Ipv4PacketCodec.TCP_ACK
        )
        writeToTun(packet)
    }

    private fun sendTcpFinAckToTun(session: TcpSession) {
        val packet = Ipv4PacketCodec.buildTcpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            seqNum = session.mySeq,
            ackNum = session.clientSeq,
            flags = Ipv4PacketCodec.TCP_FIN or Ipv4PacketCodec.TCP_ACK
        )
        session.mySeq = (session.mySeq + 1L) and 0xFFFFFFFFL
        writeToTun(packet)
    }

    private fun sendTcpResetToTun(session: TcpSession) {
        val packet = Ipv4PacketCodec.buildTcpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            seqNum = session.mySeq,
            ackNum = session.clientSeq,
            flags = Ipv4PacketCodec.TCP_RST or Ipv4PacketCodec.TCP_ACK
        )
        writeToTun(packet)
    }

    private fun sendTcpResetToTun(pkt: Ipv4PacketCodec.ParsedPacket) {
        val packet = Ipv4PacketCodec.buildTcpPacket(
            srcIp = pkt.dstIp,
            dstIp = pkt.srcIp,
            srcPort = pkt.dstPort,
            dstPort = pkt.srcPort,
            seqNum = pkt.tcpAckNum,
            ackNum = (pkt.tcpSeqNum + pkt.payloadLength.coerceAtLeast(1).toLong()) and 0xFFFFFFFFL,
            flags = Ipv4PacketCodec.TCP_RST or Ipv4PacketCodec.TCP_ACK
        )
        writeToTun(packet)
    }

    private fun writeToTun(packet: ByteArray) {
        if (!running.get()) return
        synchronized(tunWriteLock) {
            try {
                tunOutputStream.write(packet)
            } catch (_: IOException) {
                // TUN closed
            }
        }
    }

    private fun addInterestOps(key: SelectionKey?, op: Int) {
        if (key == null || !key.isValid) return
        try {
            key.interestOps(key.interestOps() or op)
        } catch (_: Exception) {
            // Ignore cancelled key
        }
    }

    private fun removeInterestOps(key: SelectionKey?, op: Int) {
        if (key == null || !key.isValid) return
        try {
            key.interestOps(key.interestOps() and op.inv())
        } catch (_: Exception) {
            // Ignore cancelled key
        }
    }

    private fun closeTcpSession(session: TcpSession) {
        session.state = TcpState.CLOSED
        try {
            session.selectionKey?.cancel()
        } catch (_: Exception) {
            // Ignore
        }
        closeQuietly(session.channel)
    }

    private fun closeUdpSession(session: UdpSession) {
        try {
            session.selectionKey?.cancel()
        } catch (_: Exception) {
            // Ignore
        }
        closeQuietly(session.channel)
    }

    private fun closeAllSessions() {
        tcpSessions.values.forEach { closeTcpSession(it) }
        tcpSessions.clear()
        udpSessions.values.forEach { closeUdpSession(it) }
        udpSessions.clear()
    }

    private fun closeQuietly(channel: java.nio.channels.Channel) {
        try {
            channel.close()
        } catch (_: IOException) {
            // Ignore
        }
    }
}
