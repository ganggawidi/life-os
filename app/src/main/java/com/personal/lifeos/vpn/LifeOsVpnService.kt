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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LifeOsVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var serviceScope: CoroutineScope? = null
    private var readerJob: Job? = null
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
                startVpnInternal()
                return START_STICKY
            }
            else -> {
                startVpnInternal()
                return START_STICKY
            }
        }
    }

    private fun startVpnInternal() {
        ensureNotificationChannel(this)
        val cfg = VpnConfigStore(this)
        cfg.syncToState()
        val mode = cfg.getMode()
        val profile = cfg.getDnsProfile()
        val blockTrackers = cfg.isBlockTrackers()

        val notification = buildNotification(mode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (vpnInterface != null) return

        val builder = Builder()
            .setSession("Life OS Quantum Shield")
            .setMtu(1280)
            .addAddress(VIRTUAL_TUN_IP, 32)
            .addDnsServer(VIRTUAL_DNS_IP)
            .addRoute(VIRTUAL_DNS_IP, 32)

        if (mode == VpnMode.BANK_GUARD) {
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
            // Semua aplikasi dilindungi kecuali app internal yang tidak perlu DNS interception
            runCatching { builder.addDisallowedApplication("com.google.android.projection.gearhead") }
        }

        val tun = runCatching { builder.establish() }.getOrNull()
        if (tun == null) {
            stopVpnInternal()
            stopSelf()
            return
        }
        vpnInterface = tun
        VpnStateHolder.update {
            it.copy(
                isRunning = true,
                mode = mode,
                dnsProfile = profile,
                blockTrackers = blockTrackers,
                connectedSinceMs = System.currentTimeMillis()
            )
        }
        requestTileRefresh()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope
        val input = FileInputStream(tun.fileDescriptor)
        val output = FileOutputStream(tun.fileDescriptor)

        readerJob = scope.launch {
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
                        dohUrl = profile.dohUrl,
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
                    domain = parsed.domain.ifBlank { "(blocked)" },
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

    private fun stopVpnInternal() {
        readerJob?.cancel()
        readerJob = null
        serviceScope?.cancel()
        serviceScope = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        VpnStateHolder.update { it.copy(isRunning = false, connectedSinceMs = 0L) }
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
    }

    private fun buildNotification(mode: VpnMode): Notification {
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
            .setContentTitle("Life OS Quantum Shield Aktif")
            .setContentText("${mode.label} · Cloudflare PQC DoH")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Putuskan", stopIntent)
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
                        description = "Status aktif VPN Zero-Trust & DNS Post-Quantum"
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
