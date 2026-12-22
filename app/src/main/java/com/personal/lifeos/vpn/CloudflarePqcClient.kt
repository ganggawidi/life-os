package com.personal.lifeos.vpn

import android.net.VpnService
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

internal object CloudflarePqcClient {

    fun parseTraceResponse(body: String, latencyMs: Long): TraceVerificationResult {
        val map = mutableMapOf<String, String>()
        body.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        if (map.isEmpty()) {
            return TraceVerificationResult(ok = false, error = "Respons trace Cloudflare kosong.")
        }
        return TraceVerificationResult(
            ok = true,
            ip = map["ip"].orEmpty(),
            country = map["loc"].orEmpty(),
            colo = map["colo"].orEmpty(),
            tls = map["tls"].orEmpty(),
            kex = map["kex"].orEmpty(),
            http = map["http"].orEmpty(),
            warp = map["warp"].orEmpty(),
            latencyMs = latencyMs
        )
    }

    fun verifyLiveTrace(): TraceVerificationResult {
        val startNs = System.nanoTime()
        return try {
            val conn = (URL("https://cloudflare.com/cdn-cgi/trace").openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "LifeOS-QuantumShield/1.0")
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
                if (code !in 200..299) {
                    TraceVerificationResult(ok = false, error = "HTTP $code dari Cloudflare Edge")
                } else {
                    parseTraceResponse(body, elapsedMs)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            TraceVerificationResult(ok = false, error = e.message ?: "Gagal menghubungi Cloudflare Edge.")
        }
    }

    fun queryDohProtected(
        vpnService: VpnService,
        dohUrl: String,
        dnsQueryWire: ByteArray
    ): ByteArray {
        val protectedFactory = ProtectedSslSocketFactory(vpnService)
        val conn = (URL(dohUrl).openConnection() as HttpsURLConnection).apply {
            sslSocketFactory = protectedFactory
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Content-Type", "application/dns-message")
            setRequestProperty("Accept", "application/dns-message")
            setRequestProperty("Cache-Control", "no-cache")
        }
        return try {
            conn.outputStream.use { it.write(dnsQueryWire) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("DoH HTTP $code")
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}

private class ProtectedSslSocketFactory(
    private val vpnService: VpnService
) : SSLSocketFactory() {
    private val delegate: SSLSocketFactory = SSLContext.getDefault().socketFactory

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    private fun protectAndReturn(socket: Socket): Socket {
        vpnService.protect(socket)
        return socket
    }

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        protectAndReturn(delegate.createSocket(s, host, port, autoClose))

    override fun createSocket(host: String, port: Int): Socket {
        val raw = SocketFactory.getDefault().createSocket()
        vpnService.protect(raw)
        raw.connect(java.net.InetSocketAddress(host, port), 5_000)
        return delegate.createSocket(raw, host, port, true)
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        val raw = SocketFactory.getDefault().createSocket()
        vpnService.protect(raw)
        raw.bind(java.net.InetSocketAddress(localHost, localPort))
        raw.connect(java.net.InetSocketAddress(host, port), 5_000)
        return delegate.createSocket(raw, host, port, true)
    }

    override fun createSocket(host: InetAddress, port: Int): Socket {
        val raw = SocketFactory.getDefault().createSocket()
        vpnService.protect(raw)
        raw.connect(java.net.InetSocketAddress(host, port), 5_000)
        return delegate.createSocket(raw, host.hostAddress ?: host.hostName, port, true)
    }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket {
        val raw = SocketFactory.getDefault().createSocket()
        vpnService.protect(raw)
        raw.bind(java.net.InetSocketAddress(localAddress, localPort))
        raw.connect(java.net.InetSocketAddress(address, port), 5_000)
        return delegate.createSocket(raw, address.hostAddress ?: address.hostName, port, true)
    }
}
