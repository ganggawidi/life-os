package com.personal.lifeos.vpn

import java.util.Locale

internal data class ParsedUdpDnsPacket(
    val ipHeaderLen: Int,
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsPayload: ByteArray,
    val domain: String
)

internal object ZeroTrustDomainFilter {
    private val blockedSuffixes = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "ads.facebook.com",
        "an.facebook.com",
        "analytics.tiktok.com",
        "ads.tiktok.com",
        "app-measurement.com",
        "branch.io",
        "adjust.com",
        "appsflyer.com",
        "scorecardresearch.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "adnxs.com",
        "moatads.com",
        "chartboost.com",
        "unityads.unity3d.com",
        "vungle.com",
        "inmobi.com",
        "startappservice.com",
        "applovin.com",
        "crashlytics.com"
    )

    fun isBlocked(domain: String, blockTrackers: Boolean): Boolean {
        if (!blockTrackers) return false
        val clean = domain.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (clean.isEmpty()) return false
        if (clean in blockedSuffixes) return true
        return blockedSuffixes.any { clean.endsWith(".$it") }
    }
}

internal object DnsPacketCodec {

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): ParsedUdpDnsPacket? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // UDP only

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return null

        val udpLen = ((packet[ihl + 4].toInt() and 0xFF) shl 8) or (packet[ihl + 5].toInt() and 0xFF)
        val dnsStart = ihl + 8
        val dnsEnd = minOf(length, ihl + udpLen)
        if (dnsEnd <= dnsStart + 12) return null

        val dnsPayload = packet.copyOfRange(dnsStart, dnsEnd)
        val domain = extractQuestionDomain(dnsPayload)
        return ParsedUdpDnsPacket(
            ipHeaderLen = ihl,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            domain = domain
        )
    }

    fun extractQuestionDomain(dns: ByteArray): String {
        if (dns.size < 13) return ""
        var pos = 12
        val sb = StringBuilder()
        var safety = 0
        while (pos < dns.size && safety++ < 64) {
            val len = dns[pos].toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) != 0) break // compressed pointer not expected in query QNAME
            pos++
            if (pos + len > dns.size) break
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 0 until len) {
                sb.append((dns[pos + i].toInt() and 0xFF).toChar())
            }
            pos += len
        }
        return sb.toString().lowercase(Locale.ROOT)
    }

    fun buildNxDomainResponse(queryDns: ByteArray): ByteArray {
        if (queryDns.size < 12) return ByteArray(0)
        val resp = queryDns.copyOf()
        // QR = 1 (Response), preserve RD (bit 0 of byte 2), RA = 1, RCODE = 3 (NXDOMAIN)
        val rd = queryDns[2].toInt() and 0x01
        resp[2] = (0x80 or rd).toByte()
        resp[3] = 0x83.toByte()
        // Zero ANCOUNT, NSCOUNT, ARCOUNT
        resp[6] = 0; resp[7] = 0
        resp[8] = 0; resp[9] = 0
        resp[10] = 0; resp[11] = 0
        return resp
    }

    fun buildIpv4UdpResponsePacket(request: ParsedUdpDnsPacket, dnsResponse: ByteArray): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + dnsResponse.size
        val out = ByteArray(totalLen)

        // IPv4 Header
        out[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        out[1] = 0x00
        out[2] = ((totalLen ushr 8) and 0xFF).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[4] = 0x00
        out[5] = 0x01
        out[6] = 0x40.toByte() // Don't fragment
        out[7] = 0x00
        out[8] = 64.toByte() // TTL
        out[9] = 17.toByte() // UDP
        // Checksum [10..11] filled below
        System.arraycopy(request.dstIp, 0, out, 12, 4) // Src = original Dst (10.88.0.1)
        System.arraycopy(request.srcIp, 0, out, 16, 4) // Dst = original Src (10.88.0.2)

        val ipChecksum = computeIpv4Checksum(out, 0, ipHeaderLen)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        // UDP Header
        val udpLen = udpHeaderLen + dnsResponse.size
        out[20] = ((request.dstPort ushr 8) and 0xFF).toByte()
        out[21] = (request.dstPort and 0xFF).toByte()
        out[22] = ((request.srcPort ushr 8) and 0xFF).toByte()
        out[23] = (request.srcPort and 0xFF).toByte()
        out[24] = ((udpLen ushr 8) and 0xFF).toByte()
        out[25] = (udpLen and 0xFF).toByte()
        out[26] = 0
        out[27] = 0

        System.arraycopy(dnsResponse, 0, out, ipHeaderLen + udpHeaderLen, dnsResponse.size)

        val udpChecksum = computeUdpChecksum(
            srcIp = request.dstIp,
            dstIp = request.srcIp,
            udpSegment = out,
            udpOffset = ipHeaderLen,
            udpLength = udpLen
        )
        out[26] = ((udpChecksum ushr 8) and 0xFF).toByte()
        out[27] = (udpChecksum and 0xFF).toByte()
        return out
    }

    internal fun computeIpv4Checksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + len) {
            if (i != offset + 10) {
                val hi = buf[i].toInt() and 0xFF
                val lo = if (i + 1 < offset + len) buf[i + 1].toInt() and 0xFF else 0
                sum += (hi shl 8) or lo
            }
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    internal fun computeUdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        udpSegment: ByteArray,
        udpOffset: Int,
        udpLength: Int
    ): Int {
        var sum = 0L
        // Pseudo-header
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += 17L // UDP protocol
        sum += udpLength.toLong()

        var i = 0
        while (i < udpLength) {
            if (i != 6) {
                val hi = udpSegment[udpOffset + i].toInt() and 0xFF
                val lo = if (i + 1 < udpLength) udpSegment[udpOffset + i + 1].toInt() and 0xFF else 0
                sum += (hi shl 8) or lo
            }
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val res = (sum.inv() and 0xFFFF).toInt()
        return if (res == 0) 0xFFFF else res
    }
}
