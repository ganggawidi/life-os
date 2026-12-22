package com.personal.lifeos.vpn

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VpnMode(val label: String, val subtitle: String) {
    SHIELD_DOH_PQC(
        label = "Shield DNS PQC",
        subtitle = "Enkripsi DNS TLS 1.3 + Blokir Malware & Tracker (Irit Baterai)"
    ),
    BANK_GUARD(
        label = "Zero-Trust Bank Guard",
        subtitle = "Fokus lindungi 8 Bank/E-Wallet & Browser (Split-Tunneling)"
    )
}

enum class DnsProfile(val label: String, val dohUrl: String, val description: String) {
    CLOUDFLARE_SECURITY(
        label = "Cloudflare Anti-Malware (1.1.1.2)",
        dohUrl = "https://security.cloudflare-dns.com/dns-query",
        description = "Blokir malware & phishing otomatis via Edge Cloudflare"
    ),
    CLOUDFLARE_STANDARD(
        label = "Cloudflare Standar (1.1.1.1)",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        description = "DNS terenkripsi cepat tanpa filter konten"
    ),
    CLOUDFLARE_FAMILY(
        label = "Cloudflare Family (1.1.1.3)",
        dohUrl = "https://family.cloudflare-dns.com/dns-query",
        description = "Blokir malware, phishing & konten dewasa"
    )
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
    val latencyMs: Long = 0L,
    val error: String = ""
)

data class VpnRuntimeState(
    val isRunning: Boolean = false,
    val mode: VpnMode = VpnMode.SHIELD_DOH_PQC,
    val dnsProfile: DnsProfile = DnsProfile.CLOUDFLARE_SECURITY,
    val blockTrackers: Boolean = true,
    val totalQueries: Long = 0L,
    val blockedQueries: Long = 0L,
    val bytesIn: Long = 0L,
    val bytesOut: Long = 0L,
    val connectedSinceMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val recentLogs: List<DnsLogEntry> = emptyList()
)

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

    fun getMode(): VpnMode {
        val raw = prefs.getString("vpn_mode", VpnMode.SHIELD_DOH_PQC.name)
        return runCatching { VpnMode.valueOf(raw ?: "") }.getOrDefault(VpnMode.SHIELD_DOH_PQC)
    }

    fun setMode(mode: VpnMode) {
        prefs.edit().putString("vpn_mode", mode.name).apply()
        VpnStateHolder.update { it.copy(mode = mode) }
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

    fun syncToState() {
        VpnStateHolder.update {
            it.copy(
                mode = getMode(),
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
