package com.personal.lifeos.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.personal.lifeos.MainActivity
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.nio.channels.DatagramChannel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LifeOsVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var serviceScope: CoroutineScope? = null
    private var workerJob: Job? = null
    private var statsJob: Job? = null
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnInternal()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                stopVpnInternal()
                launchVpnSession()
                return START_STICKY
            }
            else -> {
                if (vpnInterface == null && VpnStateHolder.state.value.phase == VpnPhase.DISCONNECTED) {
                    launchVpnSession()
                }
                return START_STICKY
            }
        }
    }

    private fun launchVpnSession() {
        ensureNotificationChannel(this)
        val cfg = VpnConfigStore(this)
        cfg.syncToState()
        val desiredKind = cfg.getTunnelKind()
        val scopePref = cfg.getAppScope()
        val dnsProf = cfg.getDnsProfile()

        val initialNotif = buildNotification(desiredKind.shortBadge, "Menyiapkan perlindungan kuantum...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotif)
        }

        VpnStateHolder.update {
            it.copy(
                phase = VpnPhase.CONNECTING,
                tunnelKind = desiredKind,
                activeKind = desiredKind,
                appScope = scopePref,
                dnsProfile = dnsProf,
                statusStepText = "Menguji mesin kriptografi Rust (ML-KEM-768 + X25519)...",
                fallbackNotice = ""
            )
        }
        requestTileRefresh()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope

        workerJob = scope.launch {
            val pqcTest = QuantumNativeBridge.selfTestPqc()
            VpnStateHolder.update { it.copy(pqcSelfTest = pqcTest) }

            if (desiredKind == TunnelKind.FULL_WARP_PQC && QuantumNativeBridge.isNativeLoaded) {
                val warpStarted = tryStartFullWarpTunnel(cfg, scopePref, dnsProf)
                if (warpStarted) return@launch
            }

            // Either SHIELD_DNS_PQC was requested, or FULL_WARP_PQC fell back gracefully
            val fallbackReason = if (desiredKind == TunnelKind.FULL_WARP_PQC) {
                if (!QuantumNativeBridge.isNativeLoaded) {
                    "Mesin native belum dimuat di arsitektur perangkat ini — dialihkan otomatis ke Shield DNS Kuantum."
                } else {
                    "Jaringan saat ini membatasi paket UDP WARP — otomatis dialihkan ke Shield DNS Kuantum (HTTPS TCP 443) agar internet tetap lancar & terenkripsi."
                }
            } else ""

            startShieldDnsEngine(scope, scopePref, dnsProf, fallbackReason)
        }
    }

    private suspend fun tryStartFullWarpTunnel(
        cfg: VpnConfigStore,
        appScope: AppGuardScope,
        dnsProf: DnsProfile
    ): Boolean {
        VpnStateHolder.update {
            it.copy(statusStepText = "Menyiapkan kunci perangkat Cloudflare WARP...")
        }
        var profile = cfg.loadActiveTunnelProfile()
        if (profile == null) {
            val generated = QuantumNativeBridge.generateKeypair() ?: return false
            val reg = CloudflareWarpProvisioner.registerFreeWarpDevice(generated)
            profile = reg.getOrNull() ?: return false
            cfg.saveTunnelProfile(profile, isCustom = false)
        }

        val candidateEndpoints = buildList {
            add(profile.endpointHost to profile.endpointPort)
            for (fb in CloudflareWarpProvisioner.FALLBACK_ENDPOINTS) {
                if (fb !in this) add(fb)
            }
        }

        for ((host, port) in candidateEndpoints) {
            VpnStateHolder.update {
                it.copy(statusStepText = "Membuka terowongan ChaCha20-Poly1305 ke $host:$port...")
            }

            val udpFd = openProtectedUdpFd(host, port) ?: continue
            val tun = buildAndEstablishTun(
                sessionName = "Life OS Quantum WARP",
                tunIp = profile.addressV4,
                dnsIp = dnsProf.dnsIp,
                fullTunnel = true,
                appScope = appScope
            )
            if (tun == null) {
                runCatching { ParcelFileDescriptor.adoptFd(udpFd).close() }
                return false
            }
            vpnInterface = tun

            val nativeScope = serviceScope ?: return false
            val profRef = profile
            val tunnelRunJob = nativeScope.launch(Dispatchers.IO) {
                QuantumNativeBridge.runWarpTunnel(
                    tunFd = tun.fd,
                    udpFd = udpFd,
                    privateKeyB64 = profRef.privateKeyB64,
                    peerPublicKeyB64 = profRef.peerPublicKeyB64,
                    presharedKeyB64 = profRef.presharedKeyB64
                )
            }

            // Wait up to 4.5s for WireGuard Noise_IKpsk2 handshake confirmation
            var handshakeOk = false
            repeat(18) {
                delay(250)
                val st = QuantumNativeBridge.getStats()
                if (st.handshakeComplete) {
                    handshakeOk = true
                    return@repeat
                }
            }

            if (handshakeOk) {
                val now = System.currentTimeMillis()
                VpnStateHolder.update {
                    it.copy(
                        phase = VpnPhase.CONNECTED,
                        activeKind = TunnelKind.FULL_WARP_PQC,
                        activeEndpointLabel = "${profRef.sourceLabel} ($host:$port)",
                        statusStepText = "Terowongan penuh aktif & terenkripsi",
                        fallbackNotice = "",
                        connectedSinceMs = now
                    )
                }
                updateForegroundNotification("Full-Tunnel WARP Aktif", "${appScope.label} · ${dnsProf.label}")
                requestTileRefresh()

                statsJob = nativeScope.launch {
                    launch {
                        delay(800)
                        val tr = CloudflarePqcClient.verifyLiveTrace()
                        if (tr.ok) {
                            VpnStateHolder.update { s ->
                                s.copy(latestTrace = tr, lastLatencyMs = tr.latencyMs)
                            }
                        }
                    }
                    while (isActive && tunnelRunJob.isActive) {
                        val st = QuantumNativeBridge.getStats()
                        VpnStateHolder.update { s ->
                            s.copy(bytesOut = st.txBytes, bytesIn = st.rxBytes)
                        }
                        delay(1000)
                    }
                }
                return true
            } else {
                // Tear down failed endpoint attempt before trying next port / fallback
                QuantumNativeBridge.stopTunnel()
                tunnelRunJob.cancel()
                runCatching { tun.close() }
                vpnInterface = null
            }
        }
        return false
    }

    private fun openProtectedUdpFd(host: String, port: Int): Int? {
        return runCatching {
            val channel = DatagramChannel.open()
            channel.configureBlocking(true)
            if (!protect(channel.socket())) {
                channel.close()
                return null
            }
            channel.connect(InetSocketAddress(host, port))
            ParcelFileDescriptor.fromDatagramSocket(channel.socket()).detachFd()
        }.getOrNull()
    }

    private fun buildAndEstablishTun(
        sessionName: String,
        tunIp: String,
        dnsIp: String,
        fullTunnel: Boolean,
        appScope: AppGuardScope
    ): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(sessionName)
            .setMtu(1280)
            .addAddress(tunIp, 32)
            .addDnsServer(dnsIp)

        if (fullTunnel) {
            builder.addRoute("0.0.0.0", 0)
        } else {
            builder.addRoute(dnsIp, 32)
        }

        if (appScope == AppGuardScope.FINANCE_AND_BROWSER) {
            var addedAny = false
            for (pkg in VpnConfigStore.PROTECTED_FINANCE_AND_BROWSER_PACKAGES) {
                runCatching {
                    builder.addAllowedApplication(pkg)
                    addedAny = true
                }
            }
            if (!addedAny) {
                runCatching { builder.addAllowedApplication(packageName) }
            }
        } else {
            runCatching { builder.addDisallowedApplication("com.google.android.projection.gearhead") }
        }

        return runCatching { builder.establish() }.getOrNull()
    }

    private fun startShieldDnsEngine(
        scope: CoroutineScope,
        appScope: AppGuardScope,
        dnsProf: DnsProfile,
        fallbackNotice: String
    ) {
        val tun = buildAndEstablishTun(
            sessionName = "Life OS Shield DNS PQC",
            tunIp = VIRTUAL_TUN_IP,
            dnsIp = VIRTUAL_DNS_IP,
            fullTunnel = false,
            appScope = appScope
        )
        if (tun == null) {
            stopVpnInternal()
            stopSelf()
            return
        }
        vpnInterface = tun

        VpnStateHolder.update {
            it.copy(
                phase = VpnPhase.CONNECTED,
                activeKind = TunnelKind.SHIELD_DNS_PQC,
                activeEndpointLabel = "Cloudflare DoH (${dnsProf.dnsIp})",
                statusStepText = "DNS Post-Quantum & Filter Zero-Trust aktif",
                fallbackNotice = fallbackNotice,
                connectedSinceMs = System.currentTimeMillis()
            )
        }
        updateForegroundNotification("Shield DNS Kuantum Aktif", "${appScope.label} · ${dnsProf.label}")
        requestTileRefresh()

        scope.launch {
            val tr = CloudflarePqcClient.verifyLiveTrace()
            if (tr.ok) {
                VpnStateHolder.update { s ->
                    s.copy(latestTrace = tr, lastLatencyMs = tr.latencyMs)
                }
            }
        }

        val input = FileInputStream(tun.fileDescriptor)
        val output = FileOutputStream(tun.fileDescriptor)

        scope.launch {
            val buffer = ByteArray(4096)
            while (isActive) {
                val len = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (len <= 0) continue
                val parsed = DnsPacketCodec.parseIpv4UdpDns(buffer, len) ?: continue
                val rawTxLen = len
                launch {
                    handleDnsPacket(
                        parsed = parsed,
                        txBytes = rawTxLen,
                        output = output,
                        dohUrl = dnsProf.dohUrl,
                        blockTrackers = VpnStateHolder.state.value.blockTrackers
                    )
                }
            }
        }
    }

    private fun handleDnsPacket(
        parsed: ParsedUdpDnsPacket,
        txBytes: Int,
        output: FileOutputStream,
        dohUrl: String,
        blockTrackers: Boolean
    ) {
        val startNs = System.nanoTime()
        if (ZeroTrustDomainFilter.isBlocked(parsed.domain, blockTrackers)) {
            val nx = DnsPacketCodec.buildNxDomainResponse(parsed.dnsPayload)
            if (nx.isNotEmpty()) {
                val reply = DnsPacketCodec.buildIpv4UdpResponsePacket(parsed, nx)
                writePacket(output, reply)
                VpnStateHolder.recordQuery(
                    domain = parsed.domain.ifBlank { "(diblokir)" },
                    blocked = true,
                    latencyMs = 1L,
                    rxBytes = reply.size,
                    txBytes = txBytes
                )
            }
            return
        }

        val dnsResponse = runCatching {
            CloudflarePqcClient.queryDohProtected(
                vpnService = this,
                dohUrl = dohUrl,
                dnsQueryWire = parsed.dnsPayload
            )
        }.getOrNull() ?: return

        val latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
        val replyPacket = DnsPacketCodec.buildIpv4UdpResponsePacket(parsed, dnsResponse)
        writePacket(output, replyPacket)
        VpnStateHolder.recordQuery(
            domain = parsed.domain.ifBlank { "dns-query" },
            blocked = false,
            latencyMs = latencyMs,
            rxBytes = replyPacket.size,
            txBytes = txBytes
        )
    }

    private fun writePacket(output: FileOutputStream, packet: ByteArray) {
        synchronized(writeLock) {
            runCatching { output.write(packet) }
        }
    }

    private fun updateForegroundNotification(title: String, subtitle: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
    }

    private fun stopVpnInternal() {
        QuantumNativeBridge.stopTunnel()
        statsJob?.cancel()
        statsJob = null
        workerJob?.cancel()
        workerJob = null
        serviceScope?.cancel()
        serviceScope = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        VpnStateHolder.update {
            it.copy(
                phase = VpnPhase.DISCONNECTED,
                statusStepText = "",
                connectedSinceMs = 0L
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        requestTileRefresh()
    }

    private fun requestTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, LifeOsVpnTileService::class.java)
            )
        }
        runCatching {
            com.personal.lifeos.widget.ShieldNfcWidgetProvider.refreshAll(this)
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_QUANTUM_VPN, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, LifeOsVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Matikan", stopIntent)
            .build()
    }

    override fun onRevoke() {
        stopVpnInternal()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpnInternal()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.personal.lifeos.vpn.START"
        const val ACTION_STOP = "com.personal.lifeos.vpn.STOP"
        const val ACTION_RESTART = "com.personal.lifeos.vpn.RESTART"
        const val EXTRA_OPEN_QUANTUM_VPN = "extra_open_quantum_vpn"

        private const val CHANNEL_ID = "lifeos_quantum_vpn_channel"
        private const val NOTIFICATION_ID = 4401
        private const val VIRTUAL_TUN_IP = "10.88.0.2"
        private const val VIRTUAL_DNS_IP = "10.88.0.1"

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val ch = NotificationChannel(
                        CHANNEL_ID,
                        "Quantum Shield VPN",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Status aktif VPN Zero-Trust & Quantum Tunnel"
                    }
                    nm.createNotificationChannel(ch)
                }
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, LifeOsVpnService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, LifeOsVpnService::class.java).apply { action = ACTION_STOP }
            )
        }

        fun restartIfRunning(context: Context) {
            if (!VpnStateHolder.state.value.isRunning) return
            val intent = Intent(context, LifeOsVpnService::class.java).apply { action = ACTION_RESTART }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
