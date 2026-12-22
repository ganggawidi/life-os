package com.personal.lifeos.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuantumVpnCodecTest {

    private fun buildSampleIpv4UdpDnsQuery(domain: String): ByteArray {
        val labels = domain.split('.')
        val qname = mutableListOf<Byte>()
        for (lbl in labels) {
            val bytes = lbl.toByteArray(Charsets.US_ASCII)
            qname.add(bytes.size.toByte())
            bytes.forEach { qname.add(it) }
        }
        qname.add(0)

        val dns = ByteArray(12 + qname.size + 4)
        dns[0] = 0x12; dns[1] = 0x34 // TxID
        dns[2] = 0x01; dns[3] = 0x00 // Standard query, RD=1
        dns[4] = 0x00; dns[5] = 0x01 // QDCOUNT = 1
        qname.forEachIndexed { idx, b -> dns[12 + idx] = b }
        val qEnd = 12 + qname.size
        dns[qEnd] = 0x00; dns[qEnd + 1] = 0x01 // QTYPE A
        dns[qEnd + 2] = 0x00; dns[qEnd + 3] = 0x01 // QCLASS IN

        val udpLen = 8 + dns.size
        val totalLen = 20 + udpLen
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45.toByte()
        pkt[2] = ((totalLen ushr 8) and 0xFF).toByte()
        pkt[3] = (totalLen and 0xFF).toByte()
        pkt[8] = 64
        pkt[9] = 17 // UDP
        // Src 10.88.0.2 -> Dst 10.88.0.1
        pkt[12] = 10; pkt[13] = 88; pkt[14] = 0; pkt[15] = 2
        pkt[16] = 10; pkt[17] = 88; pkt[18] = 0; pkt[19] = 1
        // Src port 54321 -> Dst port 53
        pkt[20] = (54321 ushr 8).toByte(); pkt[21] = (54321 and 0xFF).toByte()
        pkt[22] = 0; pkt[23] = 53
        pkt[24] = ((udpLen ushr 8) and 0xFF).toByte()
        pkt[25] = (udpLen and 0xFF).toByte()
        System.arraycopy(dns, 0, pkt, 28, dns.size)
        return pkt
    }

    @Test
    fun parsesIpv4UdpDnsAndBuildsValidReply() {
        val raw = buildSampleIpv4UdpDnsQuery("mail.bssn.go.id")
        val parsed = DnsPacketCodec.parseIpv4UdpDns(raw, raw.size)
        assertNotNull(parsed)
        assertEquals("mail.bssn.go.id", parsed!!.domain)
        assertEquals(54321, parsed.srcPort)
        assertEquals(53, parsed.dstPort)

        val nx = DnsPacketCodec.buildNxDomainResponse(parsed.dnsPayload)
        assertEquals(0x81.toByte(), nx[2]) // QR=1, RD=1
        assertEquals(0x83.toByte(), nx[3]) // RA=1, RCODE=3 (NXDOMAIN)

        val reply = DnsPacketCodec.buildIpv4UdpResponsePacket(parsed, nx)
        // Src & Dst IP swapped
        assertEquals(1, reply[15].toInt())
        assertEquals(2, reply[19].toInt())
        // Src & Dst port swapped
        assertEquals(53, ((reply[20].toInt() and 0xFF) shl 8) or (reply[21].toInt() and 0xFF))
        assertEquals(54321, ((reply[22].toInt() and 0xFF) shl 8) or (reply[23].toInt() and 0xFF))
        // IPv4 checksum stored in header bytes 10..11 matches recomputed checksum
        val storedChecksum = ((reply[10].toInt() and 0xFF) shl 8) or (reply[11].toInt() and 0xFF)
        assertEquals(storedChecksum, DnsPacketCodec.computeIpv4Checksum(reply, 0, 20))
    }

    @Test
    fun trackerFilterBlocksSubdomainsAndRespectsToggle() {
        assertTrue(ZeroTrustDomainFilter.isBlocked("ad.doubleclick.net", blockTrackers = true))
        assertTrue(ZeroTrustDomainFilter.isBlocked("app-measurement.com", blockTrackers = true))
        assertFalse(ZeroTrustDomainFilter.isBlocked("ad.doubleclick.net", blockTrackers = false))
        assertFalse(ZeroTrustDomainFilter.isBlocked("mail.bssn.go.id", blockTrackers = true))
    }

    @Test
    fun parsesCloudflareTraceResponse() {
        val sample = """
            fl=42f101
            h=cloudflare.com
            ip=103.10.20.30
            ts=1766400000.123
            loc=ID
            tls=TLSv1.3
            http=http/2
            warp=on
            colo=CGK
            kex=X25519MLKEM768
        """.trimIndent()
        val res = CloudflarePqcClient.parseTraceResponse(sample, 18L)
        assertTrue(res.ok)
        assertEquals("CGK", res.colo)
        assertEquals("ID", res.country)
        assertEquals("TLSv1.3", res.tls)
        assertEquals("on", res.warp)
        assertEquals("X25519MLKEM768", res.kex)
        assertEquals(18L, res.latencyMs)
    }

    @Test
    fun parsesCloudflareWarpRegistrationAndWireGuardConf() {
        val keys = GeneratedTunnelKeys(
            privateKeyB64 = "cHJpdmF0ZWtleXByaXZhdGVrZXlwcml2YXRla2V5MTI=",
            publicKeyB64 = "cHVibGlja2V5cHVibGlja2V5cHVibGlja2V5MTIzNDU=",
            pqcPskB64 = ""
        )
        val regJson = """
            {
              "config": {
                "interface": {
                  "addresses": { "v4": "172.16.0.2", "v6": "2606:4700:110::2" }
                },
                "peers": [
                  {
                    "public_key": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
                    "endpoint": { "v4": "162.159.192.1:0", "ports": [2408] }
                  }
                ]
              }
            }
        """.trimIndent()
        val prof = CloudflareWarpProvisioner.parseRegistrationJson(regJson, keys)
        assertEquals("172.16.0.2", prof.addressV4)
        assertEquals("162.159.192.1", prof.endpointHost)
        assertEquals(2408, prof.endpointPort)
        assertEquals("bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=", prof.peerPublicKeyB64)

        val sampleConf = """
            [Interface]
            PrivateKey = cHJpdmF0ZWtleXByaXZhdGVrZXlwcml2YXRla2V5MTI=
            Address = 172.16.0.2/32, 2606:4700:110::2/128
            DNS = 1.1.1.2

            [Peer]
            PublicKey = bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=
            Endpoint = 162.159.193.1:4500
        """.trimIndent()
        val customProf = CloudflareWarpProvisioner.parseWireGuardConf(sampleConf).getOrThrow()
        assertEquals("172.16.0.2", customProf.addressV4)
        assertEquals("162.159.193.1", customProf.endpointHost)
        assertEquals(4500, customProf.endpointPort)
    }
}
