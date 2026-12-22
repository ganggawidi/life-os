package com.personal.lifeos.vpn.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.vpn.AppGuardScope
import com.personal.lifeos.vpn.CloudflarePqcClient
import com.personal.lifeos.vpn.CloudflareWarpProvisioner
import com.personal.lifeos.vpn.DnsProfile
import com.personal.lifeos.vpn.LifeOsVpnService
import com.personal.lifeos.vpn.QuantumNativeBridge
import com.personal.lifeos.vpn.TunnelKind
import com.personal.lifeos.vpn.VpnConfigStore
import com.personal.lifeos.vpn.VpnPhase
import com.personal.lifeos.vpn.VpnRuntimeState
import com.personal.lifeos.vpn.VpnStateHolder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun QuantumVpnScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configStore = remember(context) { VpnConfigStore(context) }
    val runtime by VpnStateHolder.state.collectAsStateWithLifecycle()

    var showSettingsSubpage by rememberSaveable { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    BackHandler(enabled = showSettingsSubpage) {
        showSettingsSubpage = false
    }

    LaunchedEffect(Unit) {
        configStore.syncToState()
        if (runtime.pqcSelfTest == null) {
            val res = withContext(Dispatchers.IO) { QuantumNativeBridge.selfTestPqc() }
            VpnStateHolder.update { it.copy(pqcSelfTest = res) }
        }
    }

    LaunchedEffect(runtime.phase, runtime.connectedSinceMs) {
        while (runtime.phase == VpnPhase.CONNECTED && runtime.connectedSinceMs > 0L) {
            nowEpochMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val vpnPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            LifeOsVpnService.start(context)
        }
    }

    fun toggleVpn() {
        if (runtime.isRunning) {
            LifeOsVpnService.stop(context)
        } else {
            val prep = VpnService.prepare(context)
            if (prep != null) {
                vpnPermLauncher.launch(prep)
            } else {
                LifeOsVpnService.start(context)
            }
        }
    }

    fun refreshVerification() {
        if (verifying) return
        verifying = true
        scope.launch {
            val (pqc, trace) = withContext(Dispatchers.IO) {
                QuantumNativeBridge.selfTestPqc() to CloudflarePqcClient.verifyLiveTrace()
            }
            VpnStateHolder.update {
                it.copy(
                    pqcSelfTest = pqc,
                    latestTrace = trace,
                    lastLatencyMs = if (trace.ok && trace.latencyMs > 0) trace.latencyMs else it.lastLatencyMs
                )
            }
            verifying = false
        }
    }

    if (showSettingsSubpage) {
        QuantumVpnSettingsView(
            modifier = modifier,
            runtime = runtime,
            configStore = configStore,
            onBack = { showSettingsSubpage = false }
        )
    } else {
        QuantumVpnDashboardView(
            modifier = modifier,
            runtime = runtime,
            nowEpochMs = nowEpochMs,
            verifying = verifying,
            onToggleVpn = ::toggleVpn,
            onRefreshVerification = ::refreshVerification,
            onOpenSettings = { showSettingsSubpage = true }
        )
    }
}

@Composable
private fun QuantumVpnDashboardView(
    modifier: Modifier,
    runtime: VpnRuntimeState,
    nowEpochMs: Long,
    verifying: Boolean,
    onToggleVpn: () -> Unit,
    onRefreshVerification: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val emerald = Color(0xFF059669)
    val amber = Color(0xFFD97706)

    val ringColor = when (runtime.phase) {
        VpnPhase.CONNECTED -> emerald
        VpnPhase.CONNECTING -> amber
        VpnPhase.DISCONNECTED -> MaterialTheme.colorScheme.outline
    }

    val statusPillText = when (runtime.phase) {
        VpnPhase.CONNECTED -> "TERHUBUNG · ENKRIPSI AKTIF"
        VpnPhase.CONNECTING -> "MENYAMBUNGKAN..."
        VpnPhase.DISCONNECTED -> "PERLINDUNGAN NONAKTIF"
    }

    val headline = when (runtime.phase) {
        VpnPhase.DISCONNECTED -> "Ketuk untuk Mengamankan"
        VpnPhase.CONNECTING -> "Menyiapkan Terowongan..."
        VpnPhase.CONNECTED -> if (runtime.activeKind == TunnelKind.FULL_WARP_PQC) {
            "Internet & IP Terlindungi Penuh"
        } else {
            "DNS & Privasi Situs Terlindungi"
        }
    }

    val situationDescription = when (runtime.phase) {
        VpnPhase.DISCONNECTED ->
            "Saat ini internet Anda terhubung biasa tanpa perisai enkripsi tambahan. Tekan tombol bulat di atas untuk langsung menyalakan perlindungan (${runtime.tunnelKind.shortBadge})."
        VpnPhase.CONNECTING ->
            runtime.statusStepText.ifBlank { "Menghubungkan ke server keamanan Cloudflare terdekat..." }
        VpnPhase.CONNECTED -> if (runtime.activeKind == TunnelKind.FULL_WARP_PQC) {
            "Situasi saat ini: Seluruh trafik internet & IP asli HP Anda disamarkan melewati terowongan ChaCha20-Poly1305 ke Cloudflare. Aman dipakai di Wi-Fi publik & jaringan luar."
        } else {
            "Situasi saat ini: Seluruh pencarian alamat situs dienkripsi dengan TLS 1.3 agar tidak bisa diintip/diblokir ISP, dan situs berbahaya otomatis ditahan dengan baterai tetap hemat."
        }
    }

    val durationText = if (runtime.phase == VpnPhase.CONNECTED && runtime.connectedSinceMs > 0L) {
        formatDuration((nowEpochMs - runtime.connectedSinceMs).coerceAtLeast(0L))
    } else null

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. HERO ACTIVATION CARD (Tombol Besar & Status Situasi)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Status Pill + Timer
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = when (runtime.phase) {
                            VpnPhase.CONNECTED -> emerald.copy(alpha = 0.14f)
                            VpnPhase.CONNECTING -> amber.copy(alpha = 0.14f)
                            VpnPhase.DISCONNECTED -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ringColor)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (durationText != null) "$statusPillText · $durationText" else statusPillText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when (runtime.phase) {
                                    VpnPhase.CONNECTED -> emerald
                                    VpnPhase.CONNECTING -> amber
                                    VpnPhase.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // Big Circular Power Button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(144.dp)
                            .clip(CircleShape)
                            .background(ringColor.copy(alpha = if (runtime.phase == VpnPhase.DISCONNECTED) 0.08f else 0.15f))
                            .border(2.5.dp, ringColor, CircleShape)
                            .clickable(onClick = onToggleVpn)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = when (runtime.phase) {
                                VpnPhase.CONNECTED -> emerald
                                VpnPhase.CONNECTING -> amber
                                VpnPhase.DISCONNECTED -> MaterialTheme.colorScheme.surface
                            },
                            shadowElevation = 6.dp,
                            modifier = Modifier.size(112.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (runtime.phase == VpnPhase.CONNECTED) {
                                        Icons.Outlined.VerifiedUser
                                    } else {
                                        Icons.Outlined.PowerSettingsNew
                                    },
                                    contentDescription = "Tombol Aktivasi VPN",
                                    tint = if (runtime.phase == VpnPhase.DISCONNECTED) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        Color.White
                                    },
                                    modifier = Modifier.size(38.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = when (runtime.phase) {
                                        VpnPhase.CONNECTED -> "AKTIF"
                                        VpnPhase.CONNECTING -> "PROSES"
                                        VpnPhase.DISCONNECTED -> "NYALAKAN"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (runtime.phase == VpnPhase.DISCONNECTED) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        Color.White
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = situationDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    if (runtime.fallbackNotice.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = amber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = runtime.fallbackNotice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. PENANDA ENKRIPSI & INFO PENTING (Selalu Terlihat Jelas)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Penanda Enkripsi & Koneksi",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(
                        enabled = !verifying,
                        onClick = onRefreshVerification,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (verifying) "Mengecek..." else "Cek Bukti", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(Modifier.height(6.dp))

                val pqcOk = runtime.pqcSelfTest?.ok == true
                val trace = runtime.latestTrace
                val edgeKex = trace?.kex?.takeIf { it.isNotBlank() }
                val pqcDisplay = when {
                    edgeKex != null && edgeKex.contains("MLKEM", ignoreCase = true) ->
                        "$edgeKex (Aktif ke Edge)"
                    pqcOk ->
                        "ML-KEM-768 + X25519 (Siap · Rust)"
                    else ->
                        "TLS 1.3 ECDHE-X25519"
                }

                val cipherDisplay = if (runtime.phase == VpnPhase.CONNECTED && runtime.activeKind == TunnelKind.FULL_WARP_PQC) {
                    "ChaCha20-Poly1305 (256-bit)"
                } else {
                    "TLS 1.3 AES-256-GCM / ChaCha20"
                }

                val serverDisplay = when {
                    trace?.ok == true && trace.colo.isNotBlank() ->
                        "${friendlyColoName(trace.colo)} · ${trace.latencyMs} ms"
                    runtime.lastLatencyMs > 0 ->
                        "Cloudflare Edge · ${runtime.lastLatencyMs} ms"
                    else ->
                        "Ketuk 'Cek Bukti' untuk cek lokasi server"
                }

                val ipStatusDisplay = when {
                    trace?.ok == true && (trace.warp == "on" || trace.warp == "plus") ->
                        "${trace.ip} (IP Disamarkan WARP)"
                    trace?.ok == true && trace.ip.isNotBlank() ->
                        if (runtime.phase == VpnPhase.CONNECTED) "${trace.ip} (DNS Terlindungi)" else trace.ip
                    runtime.phase == VpnPhase.CONNECTED && runtime.activeKind == TunnelKind.FULL_WARP_PQC ->
                        "Disamarkan via Terowongan WARP"
                    else ->
                        "Belum diverifikasi"
                }

                EncryptionBadgeRow(
                    icon = Icons.Outlined.Security,
                    title = "Kunci Tahan Kuantum",
                    value = pqcDisplay,
                    verified = pqcOk || (edgeKex?.contains("MLKEM", true) == true)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                EncryptionBadgeRow(
                    icon = Icons.Outlined.Shield,
                    title = "Sandi Pipa Data",
                    value = cipherDisplay,
                    verified = runtime.phase == VpnPhase.CONNECTED
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                EncryptionBadgeRow(
                    icon = Icons.Outlined.Public,
                    title = "Server Edge & Respons",
                    value = serverDisplay,
                    verified = trace?.ok == true
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                EncryptionBadgeRow(
                    icon = Icons.Outlined.VerifiedUser,
                    title = "Status IP Publik",
                    value = ipStatusDisplay,
                    verified = trace?.warp == "on" || trace?.warp == "plus" || runtime.phase == VpnPhase.CONNECTED
                )
            }
        }

        // 3. RINGKASAN KONFIGURASI AKTIF & LALU LINTAS
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Situasi Perlindungan Saat Ini",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        modifier = Modifier.weight(1f),
                        label = "Mode Dipilih",
                        value = (if (runtime.phase == VpnPhase.CONNECTED) runtime.activeKind else runtime.tunnelKind).shortBadge
                    )
                    StatTile(
                        modifier = Modifier.weight(1f),
                        label = "Aplikasi Dilindungi",
                        value = if (runtime.appScope == AppGuardScope.ALL_APPS) "Semua App" else "8 Bank & Web"
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        modifier = Modifier.weight(1f),
                        label = "Data Terenkripsi",
                        value = "↓ ${formatBytes(runtime.bytesIn)} · ↑ ${formatBytes(runtime.bytesOut)}"
                    )
                    StatTile(
                        modifier = Modifier.weight(1f),
                        label = "Pelacak Diblokir",
                        value = "${runtime.blockedQueries} domain"
                    )
                }

                Spacer(Modifier.height(14.dp))

                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pengaturan & Penjelasan Fitur")
                }
            }
        }
    }
}

@Composable
private fun QuantumVpnSettingsView(
    modifier: Modifier,
    runtime: VpnRuntimeState,
    configStore: VpnConfigStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showCustomConfDialog by remember { mutableStateOf(false) }
    var customConfInput by remember { mutableStateOf("") }
    var hasCustomProfile by remember { mutableStateOf(configStore.hasCustomProfile()) }

    val emerald = Color(0xFF059669)
    val danger = Color(0xFFDC2626)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Navigasi Kembali ke Dashboard VPN
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBack,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Kembali ke Status Utama")
                }
            }
        }

        // 1. JENIS TEROWONGAN
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "1. Jenis Perlindungan (Mode VPN)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Pilih cara kerja perlindungan internet sesuai situasi Anda saat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                TunnelKind.entries.forEach { kind ->
                    val selected = runtime.tunnelKind == kind
                    ExplainedOptionCard(
                        selected = selected,
                        title = kind.label,
                        summary = kind.summary,
                        explanation = kind.detailExplanation,
                        onClick = {
                            configStore.setTunnelKind(kind)
                            LifeOsVpnService.restartIfRunning(context)
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 2. CAKUPAN APLIKASI (ZERO-TRUST)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "2. Aplikasi yang Dilindungi (Split-Tunneling)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Atur apakah seluruh aplikasi HP masuk ke VPN, atau hanya aplikasi keuangan & browser penting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                AppGuardScope.entries.forEach { appScope ->
                    ExplainedOptionCard(
                        selected = runtime.appScope == appScope,
                        title = appScope.label,
                        summary = appScope.summary,
                        explanation = appScope.detailExplanation,
                        onClick = {
                            configStore.setAppScope(appScope)
                            LifeOsVpnService.restartIfRunning(context)
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 3. PENYARING SITUS BERBAHAYA & PELACAK
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "3. Penyaring Situs Berbahaya & Pelacak",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Menentukan bagaimana server Cloudflare & filter lokal menyaring alamat domain yang diakses HP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                DnsProfile.entries.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                configStore.setDnsProfile(profile)
                                LifeOsVpnService.restartIfRunning(context)
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        RadioButton(
                            selected = runtime.dnsProfile == profile,
                            onClick = {
                                configStore.setDnsProfile(profile)
                                LifeOsVpnService.restartIfRunning(context)
                            }
                        )
                        Column(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                            Text(profile.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                profile.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Blokir Pelacak Iklan & Analitik",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Fungsi: Memutus koneksi ke domain pelacak perilaku aplikasi (seperti DoubleClick, AppsFlyer, & Ad-Tracker) langsung di dalam HP sebelum data terkirim keluar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = runtime.blockTrackers,
                        onCheckedChange = { configStore.setBlockTrackers(it) }
                    )
                }
            }
        }

        // 4. PENJELASAN ISTILAH ENKRIPSI (KAMUS RINGKAS)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "4. Arti Penanda Enkripsi di Layar Utama",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                GlossaryItem(
                    term = "ML-KEM-768 + X25519 (Tahan Kuantum)",
                    meaning = "Pengunci ganda yang menggabungkan kriptografi modern (X25519) dengan standar tahan komputer kuantum NIST (FIPS 203 ML-KEM-768), mencegah serangan rekam-sekarang-bongkar-nanti."
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                GlossaryItem(
                    term = "ChaCha20-Poly1305 & TLS 1.3 (256-bit)",
                    meaning = "Algoritma penyandi paket data berkecepatan tinggi di prosesor HP ARM yang mengacak isi paket sehingga Wi-Fi publik & operator seluler tidak bisa membaca isinya."
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                GlossaryItem(
                    term = "Server Edge Cloudflare (CGK / SIN)",
                    meaning = "Gerbang server fisik Cloudflare terdekat tempat trafik Anda keluar ke internet (CGK = Jakarta, SIN = Singapura) agar ping tetap cepat (~10–30 ms)."
                )
            }
        }

        // 5. PENGATURAN LANJUTAN (PROFIL KUSTOM & ALWAYS-ON VPN)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "5. Pengaturan Lanjutan & Sistem",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (hasCustomProfile) {
                        "Status Profil Full-Tunnel: Memakai profil WireGuard (.conf) kustom Anda."
                    } else {
                        "Status Profil Full-Tunnel: Otomatis memakai registrasi perangkat gratis Cloudflare WARP."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = { showCustomConfDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Impor / Tempel Profil WireGuard (.conf)")
                }

                if (hasCustomProfile) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            configStore.clearCustomProfile()
                            hasCustomProfile = false
                            LifeOsVpnService.restartIfRunning(context)
                            Toast.makeText(context, "Kembali memakai Cloudflare WARP otomatis.", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Hapus Profil Kustom (Gunakan WARP Otomatis)")
                    }
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        configStore.clearAutoWarpProfile()
                        LifeOsVpnService.restartIfRunning(context)
                        Toast.makeText(context, "Kunci perangkat WARP direset. Akan didaftarkan baru saat terhubung.", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Perbarui / Reset Kunci Perangkat WARP")
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Buka VPN Selalu Aktif (Always-On Android)")
                }

                runtime.pqcSelfTest?.let { st ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (st.ok) {
                            "Diagnostik Mesin Native Rust: OK (${st.kem} · Kunci ${st.pkBytes}B · ${st.elapsedUs} µs · ID ${st.fingerprint})"
                        } else {
                            "Diagnostik Mesin Native Rust: ${st.error}"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 6. RIWAYAT AKTIVITAS DNS REAL-TIME
        if (runtime.recentLogs.isNotEmpty()) {
            item {
                Text(
                    text = "Riwayat Penyaringan DNS Terakhir (Hanya di RAM)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(runtime.recentLogs.take(15)) { entry ->
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.domain,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (entry.blocked) "Diblokir Filter Pelacak" else "Terenkripsi DoH · ${entry.latencyMs} ms",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (entry.blocked) danger else emerald
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomConfDialog) {
        AlertDialog(
            onDismissRequest = { showCustomConfDialog = false },
            title = { Text("Tempel Profil WireGuard (.conf)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Anda bisa menempel isi file konfigurasi wgcf-profile.conf (Cloudflare WARP+), Cloudflare Zero Trust, atau server WireGuard pribadi Anda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = customConfInput,
                        onValueChange = { customConfInput = it },
                        placeholder = { Text("[Interface]\nPrivateKey = ...\nAddress = 172.16.0.2/32\n\n[Peer]\nPublicKey = ...\nEndpoint = 162.159.192.1:2408") },
                        minLines = 6,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = CloudflareWarpProvisioner.parseWireGuardConf(customConfInput)
                        parsed.onSuccess { prof ->
                            configStore.saveTunnelProfile(prof, isCustom = true)
                            hasCustomProfile = true
                            customConfInput = ""
                            showCustomConfDialog = false
                            LifeOsVpnService.restartIfRunning(context)
                            Toast.makeText(context, "Profil kustom tersimpan & siap digunakan.", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Format .conf tidak valid.", Toast.LENGTH_LONG).show()
                        }
                    }
                ) {
                    Text("Simpan Profil")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomConfDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun EncryptionBadgeRow(
    icon: ImageVector,
    title: String,
    value: String,
    verified: Boolean
) {
    val emerald = Color(0xFF059669)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (verified) emerald else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (verified) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = "Terverifikasi",
                tint = emerald,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun StatTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExplainedOptionCard(
    selected: Boolean,
    title: String,
    summary: String,
    explanation: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onClick)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            ) {
                Text(
                    text = "Fungsi & Cara Kerja: $explanation",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(9.dp)
                )
            }
        }
    }
}

@Composable
private fun GlossaryItem(term: String, meaning: String) {
    Column {
        Text(
            text = term,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = meaning,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun friendlyColoName(colo: String): String {
    val upper = colo.trim().uppercase(Locale.ROOT)
    val city = when (upper) {
        "CGK" -> "Jakarta"
        "SIN" -> "Singapura"
        "SUB" -> "Surabaya"
        "DPS" -> "Denpasar"
        "JOG" -> "Yogyakarta"
        "KUL" -> "Kuala Lumpur"
        "BKK" -> "Bangkok"
        "HKG" -> "Hong Kong"
        "NRT" -> "Tokyo"
        "SYD" -> "Sydney"
        else -> "Cloudflare"
    }
    return "$city ($upper)"
}

private fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
