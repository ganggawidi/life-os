package com.personal.lifeos.vpn

import org.json.JSONObject

data class PqcSelfTestResult(
    val ok: Boolean,
    val kem: String = "X25519 + ML-KEM-768 (FIPS 203)",
    val cipher: String = "ChaCha20-Poly1305 (256-bit)",
    val pkBytes: Int = 0,
    val ctBytes: Int = 0,
    val elapsedUs: Long = 0L,
    val fingerprint: String = "",
    val error: String = ""
)

data class GeneratedTunnelKeys(
    val privateKeyB64: String,
    val publicKeyB64: String,
    val pqcPskB64: String
)

data class NativeTunnelStats(
    val running: Boolean = false,
    val handshakeComplete: Boolean = false,
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txPackets: Long = 0L,
    val rxPackets: Long = 0L
)

object QuantumNativeBridge {

    val isNativeLoaded: Boolean = try {
        System.loadLibrary("zt_pqc")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeSelfTestPqc(): String

    @JvmStatic
    private external fun nativeGenerateKeypair(): String

    @JvmStatic
    private external fun nativeRunWarpTunnel(
        tunFd: Int,
        udpFd: Int,
        privateKeyB64: String,
        peerPublicKeyB64: String,
        presharedKeyB64: String
    ): Int

    @JvmStatic
    private external fun nativeStopTunnel()

    @JvmStatic
    private external fun nativeGetStats(): String

    fun selfTestPqc(): PqcSelfTestResult {
        if (!isNativeLoaded) {
            return PqcSelfTestResult(
                ok = false,
                error = "Library native libzt_pqc.so belum dimuat di perangkat ini."
            )
        }
        return runCatching {
            val raw = nativeSelfTestPqc()
            val obj = JSONObject(raw)
            if (obj.optBoolean("ok", false)) {
                PqcSelfTestResult(
                    ok = true,
                    kem = obj.optString("kem", "X25519 + ML-KEM-768 (FIPS 203)"),
                    cipher = obj.optString("cipher", "ChaCha20-Poly1305 (256-bit)"),
                    pkBytes = obj.optInt("pkBytes", 1216),
                    ctBytes = obj.optInt("ctBytes", 1120),
                    elapsedUs = obj.optLong("elapsedUs", 0L),
                    fingerprint = obj.optString("fingerprint", "")
                )
            } else {
                PqcSelfTestResult(ok = false, error = obj.optString("error", "Self-test PQC gagal."))
            }
        }.getOrElse {
            PqcSelfTestResult(ok = false, error = it.message ?: "Self-test PQC error.")
        }
    }

    fun generateKeypair(): GeneratedTunnelKeys? {
        if (!isNativeLoaded) return null
        return runCatching {
            val obj = JSONObject(nativeGenerateKeypair())
            val priv = obj.optString("privateKey")
            val pub = obj.optString("publicKey")
            if (priv.isBlank() || pub.isBlank()) null
            else GeneratedTunnelKeys(
                privateKeyB64 = priv,
                publicKeyB64 = pub,
                pqcPskB64 = obj.optString("pqcPsk")
            )
        }.getOrNull()
    }

    fun runWarpTunnel(
        tunFd: Int,
        udpFd: Int,
        privateKeyB64: String,
        peerPublicKeyB64: String,
        presharedKeyB64: String = ""
    ): Int {
        if (!isNativeLoaded) return -99
        return runCatching {
            nativeRunWarpTunnel(tunFd, udpFd, privateKeyB64, peerPublicKeyB64, presharedKeyB64)
        }.getOrDefault(-1)
    }

    fun stopTunnel() {
        if (!isNativeLoaded) return
        runCatching { nativeStopTunnel() }
    }

    fun getStats(): NativeTunnelStats {
        if (!isNativeLoaded) return NativeTunnelStats()
        return runCatching {
            val obj = JSONObject(nativeGetStats())
            NativeTunnelStats(
                running = obj.optBoolean("running", false),
                handshakeComplete = obj.optBoolean("handshakeComplete", false),
                txBytes = obj.optLong("txBytes", 0L),
                rxBytes = obj.optLong("rxBytes", 0L),
                txPackets = obj.optLong("txPackets", 0L),
                rxPackets = obj.optLong("rxPackets", 0L)
            )
        }.getOrDefault(NativeTunnelStats())
    }
}
