package com.personal.lifeos.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.health.HuaweiHealthNotificationParser
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BankNotificationListenerService : NotificationListenerService() {

    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnectedInMemory.value = true
        appendLog("Servis terhubung ke sistem Android.")
        scanCurrentActiveNotifications()
    }

    override fun onListenerDisconnected() {
        _isConnectedInMemory.value = false
        appendLog("Servis terputus dari sistem Android.")
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusNotif = sbn ?: return
        processStatusBarNotification(statusNotif)
    }

    private fun scanCurrentActiveNotifications() {
        val activeList = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in activeList) {
            processStatusBarNotification(sbn)
        }
    }

    private fun processStatusBarNotification(statusNotif: StatusBarNotification) {
        if (statusNotif.packageName == packageName) return
        val notif = statusNotif.notification ?: return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val pkg = statusNotif.packageName
        val extras = notif.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val linesText = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it.toString().trim() }
            ?.takeIf { it.isNotBlank() }

        val body = bigText ?: linesText ?: normalText.orEmpty()

        // A. Huawei Health (Watch Fit 4) Real-Time Langkah & Kalori Harian
        if (HuaweiHealthNotificationParser.isHuaweiHealthPackage(pkg)) {
            val stepSummary = HuaweiHealthNotificationParser.parseStepSummary(pkg, title, body)
            if (stepSummary != null) {
                val app = applicationContext as? LifeOsApp ?: return
                app.appScope.launch {
                    app.gymRepository.updateTodayHuaweiHealthSteps(
                        steps = stepSummary.steps,
                        caloriesKcal = stepSummary.caloriesKcal,
                        goalPercent = stepSummary.goalPercent
                    )
                }
            }
            return
        }

        // B. Strava Auto-Trigger: ketika Watch Fit 4 selesai upload sesi olahraga ke Strava
        if (HuaweiHealthNotificationParser.isStravaPackage(pkg)) {
            val app = applicationContext as? LifeOsApp ?: return
            if (app.preferences.stravaConnected.value) {
                app.appScope.launch {
                    StravaSyncManager.fetchRecentWatchActivities(app.preferences)
                        .onSuccess { list ->
                            app.gymRepository.saveWearableActivities(list)
                            appendLog("Watch Fit 4 (Strava): ${list.size} aktivitas tersinkron otomatis.")
                        }
                }
            }
            return
        }

        // C. 8 Aplikasi Bank & E-Wallet
        val walletMapping = BankNotificationParser.resolveWallet(pkg) ?: return
        val postTime = statusNotif.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()

        val eval = BankNotificationParser.evaluate(
            packageName = pkg,
            title = title,
            body = body,
            receivedAtMs = postTime
        )

        val app = applicationContext as? LifeOsApp ?: return

        val parsed = when (eval) {
            is BankNotifResult.Ignored -> {
                appendLog("${walletMapping.displayName}: diabaikan (tanpa nominal / filter OTP)")
                return
            }
            is BankNotifResult.SkippedForInbox -> {
                appendLog("${walletMapping.displayName}: masuk Kotak Dilewati (${eval.reason})")
                app.appScope.launch {
                    app.repository.recordSkippedNotificationIfNew(
                        SkippedNotificationEntity(
                            id = UUID.randomUUID().toString(),
                            packageName = eval.packageName,
                            walletId = eval.walletId,
                            walletName = eval.walletDisplayName,
                            title = eval.title,
                            body = eval.body,
                            detectedAmount = eval.detectedAmount,
                            reason = eval.reason,
                            receivedAtMs = eval.receivedAtMs
                        )
                    )
                }
                return
            }
            is BankNotifResult.Matched -> eval.parsed
        }

        val fingerprint = "${parsed.packageName}|${parsed.amount}|${parsed.type}|${parsed.merchant}"
        val lastSeen = recentFingerprints[fingerprint]
        if (lastSeen != null && kotlin.math.abs(postTime - lastSeen) < 20_000L) return
        recentFingerprints[fingerprint] = postTime

        app.appScope.launch {
            app.repository.ensureSeeded()

            // Cegah duplikasi dari pemindaian ulang notifikasi aktif jika sudah tercatat di SQLite
            val existingNearSameTime = app.database.financeDao()
                .getTransactionsSince(postTime - 5_000L)
                .any { tx ->
                    tx.walletId == parsed.walletId &&
                        tx.amount == parsed.amount &&
                        kotlin.math.abs(tx.occurredAt - postTime) <= 5_000L
                }
            if (existingNearSameTime) return@launch

            val merged = app.repository.tryMergeInternalTransfer(
                incomingWalletId = parsed.walletId,
                incomingAmount = parsed.amount,
                incomingType = parsed.type,
                incomingTimeMs = parsed.receivedAtMs,
                incomingHintText = parsed.rawText
            )
            if (merged != null) {
                val wallets = app.repository.getWalletsSnapshot().associateBy { it.id }
                val srcName = wallets[merged.walletId]?.name ?: merged.walletId
                val dstName = wallets[merged.targetWalletId]?.name ?: merged.targetWalletId ?: ""
                appendLog("Digabung otomatis: Transfer $srcName -> $dstName (${Formatters.rupiah(merged.amount)})")
                AutoFinanceNotifier.showRecordedNotification(
                    context = applicationContext,
                    tx = merged,
                    walletName = srcName,
                    mergedTransferTargetName = dstName
                )
                return@launch
            }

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

            appendLog("Tercatat: ${parsed.walletDisplayName} ${Formatters.rupiah(parsed.amount)} (${parsed.merchant})")

            AutoFinanceNotifier.showRecordedNotification(
                context = applicationContext,
                tx = saved,
                walletName = parsed.walletDisplayName
            )
        }
    }

    companion object {
        private val _isConnectedInMemory = MutableStateFlow(false)
        val isConnectedInMemory: StateFlow<Boolean> = _isConnectedInMemory.asStateFlow()

        private val _diagnosticLogs = MutableStateFlow<List<String>>(emptyList())
        val diagnosticLogs: StateFlow<List<String>> = _diagnosticLogs.asStateFlow()

        private fun appendLog(entry: String) {
            val stamped = "${Formatters.timeOnly(System.currentTimeMillis())} · $entry"
            _diagnosticLogs.value = (listOf(stamped) + _diagnosticLogs.value).take(10)
        }

        fun isEnabled(context: Context): Boolean {
            val cn = ComponentName(context, BankNotificationListenerService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return flat?.contains(cn.flattenToString()) == true
        }

        /**
         * Meminta sistem Android menyambungkan ulang NotificationListenerService jika sempat tertidur di One UI.
         */
        fun requestRebindIfEnabled(context: Context) {
            if (isEnabled(context)) {
                runCatching {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, BankNotificationListenerService::class.java)
                    )
                }
            }
        }
    }
}
