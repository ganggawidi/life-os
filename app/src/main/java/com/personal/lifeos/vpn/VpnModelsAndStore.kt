package com.personal.lifeos.vpn

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class TunnelKind(
    val label: String,
    val shortBadge: String,
    val summary: String,
    val detailExplanation: String
) {
    FULL_WARP_PQC(
        label = "Full-Tunnel Quantum WARP",
        shortBadge = "Full-Tunnel WARP",
        summary = "Sembunyikan IP asli & enkripsi 100% seluruh trafik aplikasi",
        detailExplanation = "Membungkus seluruh lalu lintas internet (aplikasi, browser, & DNS) dalam terowongan terenkripsi ChaCha20-Poly1305 lewat mesin Rust ke server Cloudflare terdekat, sehingga IP asli HP Anda tersembunyi dari situs luar, Wi-Fi publik, dan ISP."
    ),
    SHIELD_DNS_PQC(
        label = "Shield DNS Kuantum (Hemat Baterai)",
        shortBadge = "Shield DNS PQC",
        summary = "Enkripsi alamat situs (DNS) & blokir bahaya tanpa ubah IP",
        detailExplanation = "Hanya mengenkripsi pencarian alamat situs (DNS-over-HTTPS TLS 1.3 Post-Quantum) serta memblokir domain phishing, malware, dan pelacak iklan. Kecepatan internet aplikasi tetap 100% penuh dan sangat hemat baterai untuk menyala 24 jam."
    )
}

enum class AppGuardScope(
    val label: String,
    val summary: String,
    val detailExplanation: String
) {
    ALL_APPS(
        label = "Semua Aplikasi",
        summary = "Lindungi seluruh aplikasi di HP ini",
        detailExplanation = "Seluruh aplikasi yang terpasang di HP otomatis melewati jalur perlindungan Quantum Shield. Cocok untuk perlindungan menyeluruh setiap saat."
    ),
    FINANCE_AND_BROWSER(
        label = "Khusus Bank & Browser (Bank Guard)",
        summary = "Hanya 8 Bank/E-Wallet Indonesia + Browser",
        detailExplanation = "Mode Zero-Trust Split-Tunneling: hanya mengamankan myBCA, BRImo, Jago, SeaBank, Wondr, OVO, GoPay, DANA, dan Browser (Chrome/Samsung/Firefox/Brave), sementara aplikasi ojek online, game, atau chat lain tetap memakai jalur normal tanpa jeda."
    )
}

enum class DnsProfile(val label: String, val dnsIp: String, val dohUrl: String, val description: String) {
    CLOUDFLARE_SECURITY(
        label = "Anti-Malware & Phishing (1.1.1.2)",
        dnsIp = "1.1.1.2",
        dohUrl = "https://security.cloudflare-dns.com/dns-query",
        description = "Otomatis menahan situs penipuan (phishing), virus, dan malware menggunakan intelijen Cloudflare."
    ),
    CLOUDFLARE_STANDARD(
        label = "Standar Cepat (1.1.1.1)",
        dnsIp = "1.1.1.1",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        description = "DNS terenkripsi murni paling cepat tanpa pemblokiran kategori konten."
    ),
    CLOUDFLARE_FAMILY(
        label = "Aman Keluarga (1.1.1.3)",
        dnsIp = "1.1.1.3",
        dohUrl = "https://family.cloudflare-dns.com/dns-query",
        description = "Menahan situs malware, phishing, sekaligus memblokir situs dewasa."
    )
}

enum class VpnPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class DnsLogEntry(
    val timestampMs: Long,
    val domain: String,
    val blocked: Boolean,
    val latencyMs: Long
)

data class TraceVerificationResult(
    val ok: Boolean,
    val ip: String = "",
    val country: String = "",
    val colo: String = "",
    val tls: String = "",
    val kex: String = "",
    val http: String = "",
    val warp: String = "",
    val latencyMs: Long = 0L,
    val error: String = ""
)

data class VpnRuntimeState(
    val phase: VpnPhase = VpnPhase.DISCONNECTED,
    val tunnelKind: TunnelKind = TunnelKind.FULL_WARP_PQC,
    val activeKind: TunnelKind = TunnelKind.FULL_WARP_PQC,
    val appScope: AppGuardScope = AppGuardScope.ALL_APPS,
    val dnsProfile: DnsProfile = DnsProfile.CLOUDFLARE_SECURITY,
    val blockTrackers: Boolean = true,
    val statusStepText: String = "",
    val fallbackNotice: String = "",
    val activeEndpointLabel: String = "",
    val pqcSelfTest: PqcSelfTestResult? = null,
    val latestTrace: TraceVerificationResult? = null,
    val totalQueries: Long = 0L,
    val blockedQueries: Long = 0L,
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L,
    val connectedSinceMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val recentLogs: List<DnsLogEntry> = emptyList()
) {
    val isRunning: Boolean
        get() = phase == VpnPhase.CONNECTED || phase == VpnPhase.CONNECTING
}

object VpnStateHolder {
    private val _state = MutableStateFlow(VpnRuntimeState())
    val state: StateFlow<VpnRuntimeState> = _state.asStateFlow()

    fun update(transform: (VpnRuntimeState) -> VpnRuntimeState) {
        _state.value = transform(_state.value)
    }

    fun recordQuery(domain: String, blocked: Boolean, latencyMs: Long, rxBytes: Int, txBytes: Int) {
        val entry = DnsLogEntry(
            timestampMs = System.currentTimeMillis(),
            domain = domain,
            blocked = blocked,
            latencyMs = latencyMs
        )
        _state.value = _state.value.let { cur ->
            cur.copy(
                totalQueries = cur.totalQueries + 1,
                blockedQueries = cur.blockedQueries + if (blocked) 1 else 0,
                bytesIn = cur.bytesIn + rxBytes,
                bytesOut = cur.bytesOut + txBytes,
                lastLatencyMs = if (latencyMs > 0) latencyMs else cur.lastLatencyMs,
                recentLogs = (listOf(entry) + cur.recentLogs).take(30)
            )
        }
    }
}

class VpnConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("lifeos_quantum_vpn", Context.MODE_PRIVATE)

    fun getTunnelKind(): TunnelKind {
        val raw = prefs.getString("tunnel_kind", TunnelKind.FULL_WARP_PQC.name)
        return runCatching { TunnelKind.valueOf(raw ?: "") }.getOrDefault(TunnelKind.FULL_WARP_PQC)
    }

    fun setTunnelKind(kind: TunnelKind) {
        prefs.edit().putString("tunnel_kind", kind.name).apply()
        VpnStateHolder.update { it.copy(tunnelKind = kind) }
    }

    fun getAppScope(): AppGuardScope {
        val raw = prefs.getString("app_scope", AppGuardScope.ALL_APPS.name)
        return runCatching { AppGuardScope.valueOf(raw ?: "") }.getOrDefault(AppGuardScope.ALL_APPS)
    }

    fun setAppScope(scope: AppGuardScope) {
        prefs.edit().putString("app_scope", scope.name).apply()
        VpnStateHolder.update { it.copy(appScope = scope) }
    }

    fun getDnsProfile(): DnsProfile {
        val raw = prefs.getString("dns_profile", DnsProfile.CLOUDFLARE_SECURITY.name)
        return runCatching { DnsProfile.valueOf(raw ?: "") }.getOrDefault(DnsProfile.CLOUDFLARE_SECURITY)
    }

    fun setDnsProfile(profile: DnsProfile) {
        prefs.edit().putString("dns_profile", profile.name).apply()
        VpnStateHolder.update { it.copy(dnsProfile = profile) }
    }

    fun isBlockTrackers(): Boolean = prefs.getBoolean("block_trackers", true)

    fun setBlockTrackers(enabled: Boolean) {
        prefs.edit().putBoolean("block_trackers", enabled).apply()
        VpnStateHolder.update { it.copy(blockTrackers = enabled) }
    }

    fun saveTunnelProfile(profile: TunnelProfile, isCustom: Boolean = false) {
        val obj = JSONObject()
            .put("privateKeyB64", profile.privateKeyB64)
            .put("publicKeyB64", profile.publicKeyB64)
            .put("peerPublicKeyB64", profile.peerPublicKeyB64)
            .put("presharedKeyB64", profile.presharedKeyB64)
            .put("addressV4", profile.addressV4)
            .put("prefixV4", profile.prefixV4)
            .put("addressV6", profile.addressV6)
            .put("endpointHost", profile.endpointHost)
            .put("endpointPort", profile.endpointPort)
            .put("sourceLabel", profile.sourceLabel)
        val key = if (isCustom) "custom_wg_profile" else "auto_warp_profile"
        prefs.edit().putString(key, obj.toString()).apply()
    }

    fun loadActiveTunnelProfile(): TunnelProfile? {
        val raw = prefs.getString("custom_wg_profile", null)
            ?: prefs.getString("auto_warp_profile", null)
            ?: return null
        return parseStoredProfile(raw)
    }

    fun hasCustomProfile(): Boolean = !prefs.getString("custom_wg_profile", null).isNullOrBlank()

    fun clearCustomProfile() {
        prefs.edit().remove("custom_wg_profile").apply()
    }

    fun clearAutoWarpProfile() {
        prefs.edit().remove("auto_warp_profile").apply()
    }

    private fun parseStoredProfile(raw: String): TunnelProfile? = runCatching {
        val obj = JSONObject(raw)
        TunnelProfile(
            privateKeyB64 = obj.optString("privateKeyB64"),
            publicKeyB64 = obj.optString("publicKeyB64"),
            peerPublicKeyB64 = obj.optString("peerPublicKeyB64"),
            presharedKeyB64 = obj.optString("presharedKeyB64"),
            addressV4 = obj.optString("addressV4", "172.16.0.2"),
            prefixV4 = obj.optInt("prefixV4", 32),
            addressV6 = obj.optString("addressV6"),
            endpointHost = obj.optString("endpointHost", "162.159.192.1"),
            endpointPort = obj.optInt("endpointPort", 2408),
            sourceLabel = obj.optString("sourceLabel", "Cloudflare WARP")
        ).takeIf { it.isValid }
    }.getOrNull()

    fun syncToState() {
        VpnStateHolder.update {
            it.copy(
                tunnelKind = getTunnelKind(),
                appScope = getAppScope(),
                dnsProfile = getDnsProfile(),
                blockTrackers = isBlockTrackers()
            )
        }
    }

    companion object {
        val PROTECTED_FINANCE_AND_BROWSER_PACKAGES = listOf(
            "com.bca",
            "id.co.bri.brimo",
            "com.jago.digitalBanking",
            "id.co.bankbkemobile.digitalbank",
            "id.bni.wondr",
            "ovo.id",
            "com.gojek.app",
            "id.dana",
            "com.android.chrome",
            "com.sec.android.app.sbrowser",
            "com.brave.browser",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "com.personal.lifeos"
        )
    }
}
