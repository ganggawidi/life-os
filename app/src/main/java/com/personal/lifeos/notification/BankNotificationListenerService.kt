package com.personal.lifeos.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.TxSource
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class BankNotificationListenerService : NotificationListenerService() {

    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusNotif = sbn ?: return
        // Abaikan notifikasi sendiri & group summary duplikat
        if (statusNotif.packageName == packageName) return
        val notif = statusNotif.notification ?: return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val pkg = statusNotif.packageName
        if (!BankNotificationParser.WHITELISTED_PACKAGES.containsKey(pkg)) return

        val extras = notif.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        val now = statusNotif.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        val parsed = BankNotificationParser.parse(
            packageName = pkg,
            title = title,
            body = body,
            receivedAtMs = now
        ) ?: return

        // Cegah pencatatan ganda jika aplikasi bank memperbarui notifikasi yang sama dalam 15 detik
        val fingerprint = "${parsed.packageName}|${parsed.amount}|${parsed.type}|${parsed.merchant}"
        val lastSeen = recentFingerprints[fingerprint]
        if (lastSeen != null && kotlin.math.abs(now - lastSeen) < 15_000L) return
        recentFingerprints[fingerprint] = now

        val app = applicationContext as? LifeOsApp ?: return
        app.appScope.launch {
            app.repository.ensureSeeded()

            // 1. Cek apakah merupakan pasangan Transfer Internal (misal BRImo -> GoPay dalam <= 3 menit)
            val merged = app.repository.tryMergeInternalTransfer(
                incomingWalletId = parsed.walletId,
                incomingAmount = parsed.amount,
                incomingType = parsed.type,
                incomingTimeMs = parsed.receivedAtMs
            )
            if (merged != null) {
                val wallets = app.repository.getWalletsSnapshot().associateBy { it.id }
                val srcName = wallets[merged.walletId]?.name ?: merged.walletId
                val dstName = wallets[merged.targetWalletId]?.name ?: merged.targetWalletId ?: ""
                AutoFinanceNotifier.showRecordedNotification(
                    context = applicationContext,
                    tx = merged,
                    walletName = srcName,
                    mergedTransferTargetName = dstName
                )
                return@launch
            }

            // 2. Langsung catat otomatis ke Room DB & perbarui saldo dompet
            val saved = app.repository.addTransaction(
                walletId = parsed.walletId,
                categoryId = parsed.categoryId,
                amount = parsed.amount,
                type = parsed.type,
                merchant = parsed.merchant,
                source = TxSource.NOTIF_AUTO,
                rawNotification = parsed.rawText,
                occurredAt = parsed.receivedAtMs
            )

            AutoFinanceNotifier.showRecordedNotification(
                context = applicationContext,
                tx = saved,
                walletName = parsed.walletDisplayName
            )
        }
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val cn = ComponentName(context, BankNotificationListenerService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return flat?.contains(cn.flattenToString()) == true
        }
    }
}
