package com.personal.lifeos.vpn

import android.os.Build
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import org.json.JSONObject

data class TunnelProfile(
    val privateKeyB64: String,
    val publicKeyB64: String,
    val peerPublicKeyB64: String,
    val presharedKeyB64: String = "",
    val addressV4: String = "172.16.0.2",
    val prefixV4: Int = 32,
    val addressV6: String = "",
    val endpointHost: String = "162.159.192.1",
    val endpointPort: Int = 2408,
    val sourceLabel: String = "Cloudflare WARP Auto"
) {
    val isValid: Boolean
        get() = privateKeyB64.isNotBlank() && peerPublicKeyB64.isNotBlank() && addressV4.isNotBlank()
}

internal object CloudflareWarpProvisioner {

    private const val DEFAULT_WARP_PEER_PUBKEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="

    val FALLBACK_ENDPOINTS = listOf(
        "162.159.192.1" to 2408,
        "162.159.193.1" to 4500,
        "162.159.192.1" to 500
    )

    fun registerFreeWarpDevice(keys: GeneratedTunnelKeys): Result<TunnelProfile> {
        val endpoints = listOf(
            "https://api.cloudflareclient.com/v0a5641/reg",
            "https://api.cloudflareclient.com/v0a2158/reg"
        )
        var lastError: Throwable? = null
        for (apiUrl in endpoints) {
            val attempt = runCatching { registerAgainstUrl(apiUrl, keys) }
            if (attempt.isSuccess) return attempt
            lastError = attempt.exceptionOrNull()
        }
        return Result.failure(lastError ?: IllegalStateException("Gagal mendaftarkan kunci perangkat ke Cloudflare WARP."))
    }

    private fun registerAgainstUrl(apiUrl: String, keys: GeneratedTunnelKeys): TunnelProfile {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val payload = JSONObject()
            .put("key", keys.publicKeyB64)
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", isoFmt.format(Date()))
            .put("model", Build.MODEL.ifBlank { "Android" })
            .put("serial_number", "")
            .put("os_version", "16.0.0")
            .put("key_type", "curve25519")
            .put("tunnel_type", "wireguard")
            .put("locale", "en_US")
            .toString()

        val tls12Factory = Tls12OnlySocketFactory()
        val conn = (URL(apiUrl).openConnection() as HttpsURLConnection).apply {
            sslSocketFactory = tls12Factory
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "1.1.1.1/6.38.9-5641 (Android 16.0.0)")
            setRequestProperty("CF-Client-Version", "a-6.38.9-5641")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Connection", "Keep-Alive")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Cloudflare WARP reg HTTP $code")
            }
            return parseRegistrationJson(body, keys)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRegistrationJson(jsonText: String, keys: GeneratedTunnelKeys): TunnelProfile {
        val outer = JSONObject(jsonText)
        val root = outer.optJSONObject("result") ?: outer
        val config = root.optJSONObject("config")
            ?: throw IllegalStateException("Respons Cloudflare WARP tidak memuat objek config.")

        val iface = config.optJSONObject("interface")
        val addrs = iface?.optJSONObject("addresses")
        val v4Raw = addrs?.optString("v4", "172.16.0.2").orEmpty().ifBlank { "172.16.0.2" }
        val v4Clean = v4Raw.substringBefore('/')
        val v6Clean = addrs?.optString("v6", "").orEmpty().substringBefore('/')

        val peers = config.optJSONArray("peers")
        val peer0 = if (peers != null && peers.length() > 0) peers.getJSONObject(0) else null
        val peerPub = peer0?.optString("public_key").orEmpty().ifBlank { DEFAULT_WARP_PEER_PUBKEY }
        val epObj = peer0?.optJSONObject("endpoint")
        val rawV4Ep = epObj?.optString("v4").orEmpty()
        val epHost = when {
            rawV4Ep.isNotBlank() -> rawV4Ep.substringBefore(':')
            else -> "162.159.192.1"
        }.ifBlank { "162.159.192.1" }

        val portsArr = epObj?.optJSONArray("ports")
        val epPort = when {
            portsArr != null && portsArr.length() > 0 -> portsArr.optInt(0, 2408)
            rawV4Ep.contains(':') -> rawV4Ep.substringAfter(':').toIntOrNull()?.takeIf { it > 0 } ?: 2408
            else -> 2408
        }

        return TunnelProfile(
            privateKeyB64 = keys.privateKeyB64,
            publicKeyB64 = keys.publicKeyB64,
            peerPublicKeyB64 = peerPub,
            presharedKeyB64 = "",
            addressV4 = v4Clean,
            prefixV4 = 32,
            addressV6 = v6Clean,
            endpointHost = epHost,
            endpointPort = if (epPort > 0) epPort else 2408,
            sourceLabel = "Cloudflare WARP Anycast"
        )
    }

    /**
     * Parses a standard WireGuard `.conf` text (e.g., wgcf-profile.conf, Cloudflare Zero Trust, or Rosenpass PQC WireGuard)
     * into a ready-to-run [TunnelProfile].
     */
    fun parseWireGuardConf(confText: String): Result<TunnelProfile> {
        return runCatching {
            var privKey = ""
            var peerPub = ""
            var psk = ""
            var addrV4 = ""
            var prefixV4 = 32
            var addrV6 = ""
            var epHost = "162.159.192.1"
            var epPort = 2408

            confText.lineSequence().forEach { rawLine ->
                val line = rawLine.substringBefore('#').trim()
                val eq = line.indexOf('=')
                if (eq > 0) {
                    val k = line.substring(0, eq).trim().lowercase(Locale.ROOT)
                    val v = line.substring(eq + 1).trim()
                    when (k) {
                        "privatekey" -> privKey = v
                        "publickey" -> peerPub = v
                        "presharedkey" -> psk = v
                        "address" -> {
                            v.split(',').map { it.trim() }.forEach { part ->
                                if (part.contains(':')) {
                                    addrV6 = part.substringBefore('/')
                                } else if (part.contains('.')) {
                                    addrV4 = part.substringBefore('/')
                                    prefixV4 = part.substringAfter('/', "32").toIntOrNull() ?: 32
                                }
                            }
                        }
                        "endpoint" -> {
                            val lastColon = v.lastIndexOf(':')
                            if (lastColon > 0) {
                                epHost = v.substring(0, lastColon).removeSurrounding("[", "]")
                                epPort = v.substring(lastColon + 1).toIntOrNull() ?: 2408
                            } else {
                                epHost = v
                            }
                        }
                    }
                }
            }
            require(privKey.isNotBlank()) { "PrivateKey tidak ditemukan di konfigurasi .conf" }
            require(peerPub.isNotBlank()) { "PublicKey [Peer] tidak ditemukan di konfigurasi .conf" }
            if (addrV4.isBlank()) addrV4 = "172.16.0.2"

            TunnelProfile(
                privateKeyB64 = privKey,
                publicKeyB64 = "",
                peerPublicKeyB64 = peerPub,
                presharedKeyB64 = psk,
                addressV4 = addrV4,
                prefixV4 = prefixV4.coerceIn(8, 32),
                addressV6 = addrV6,
                endpointHost = epHost,
                endpointPort = epPort,
                sourceLabel = "Profil Kustom ($epHost:$epPort)"
            )
        }
    }
}

private class Tls12OnlySocketFactory : SSLSocketFactory() {
    private val delegate: SSLSocketFactory = SSLContext.getInstance("TLSv1.2").apply {
        init(null, null, null)
    }.socketFactory

    private fun configure(s: Socket): Socket {
        if (s is SSLSocket) {
            runCatching { s.enabledProtocols = arrayOf("TLSv1.2") }
        }
        return s
    }

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        configure(delegate.createSocket(s, host, port, autoClose))

    override fun createSocket(host: String, port: Int): Socket =
        configure(delegate.createSocket(host, port))

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        configure(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        configure(delegate.createSocket(host, port))

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        configure(delegate.createSocket(address, port, localAddress, localPort))
}
