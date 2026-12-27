package com.personal.lifeos.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.health.HuaweiHealthNotificationParser
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BankNotificationListenerService : NotificationListenerService() {

    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = WeakReference(this)
        _isConnectedInMemory.value = true
        appendLog("Servis terhubung ke sistem Android.")
        scanCurrentActiveNotifications()
    }

    override fun onListenerDisconnected() {
        activeInstance = null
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

        // A. Huawei Health (Watch Fit 4) Real-Time Multi-Metrik (Langkah, Kalori, Jarak, Tidur, HR, SpO2, Stres)
        if (HuaweiHealthNotificationParser.isHuaweiHealthPackage(pkg)) {
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
            val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim().orEmpty()
            val ticker = notif.tickerText?.toString()?.trim().orEmpty()
            val remoteViewsText = extractRemoteViewsText(notif)
            val fullBody = listOf(body, subText, summaryText, ticker, remoteViewsText)
                .filter { it.isNotBlank() }
                .joinToString(" ")

            val metrics = HuaweiHealthNotificationParser.parseMetrics(pkg, title, fullBody)
            if (metrics != null) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val notifTimeMs = notif.`when`.takeIf { it > 0L }
                    ?: statusNotif.postTime.takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                val notifDate = Instant.ofEpochMilli(notifTimeMs).atZone(zone).toLocalDate()

                // Cegah notifikasi langkah kemarin yang belum di-reset pada tengah malam mengotori angka hari ini
                if (notifDate.isBefore(today) && LocalDate.now(zone) == today && java.time.LocalTime.now(zone).hour < 4) {
                    val prevSteps = metrics.steps ?: 0
                    if (prevSteps > 1500) return
                }

                val app = applicationContext as? LifeOsApp ?: return
                app.appScope.launch {
                    app.gymRepository.updateTodayHuaweiHealthMetrics(
                        steps = metrics.steps,
                        caloriesKcal = metrics.caloriesKcal,
                        goalPercent = metrics.goalPercent,
                        distanceKm = metrics.distanceKm,
                        sleepMinutes = metrics.sleepMinutes,
                        sleepScore = metrics.sleepScore,
                        restingHrBpm = metrics.restingHrBpm,
                        avgHrBpm = metrics.avgHrBpm,
                        spo2Percent = metrics.spo2Percent,
                        stressScore = metrics.stressScore,
                        trustExactSteps = true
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

        // C. Deteksi via Notifikasi Email Bank/E-Wallet (Gmail, Samsung Email, Outlook, dll.)
        val app = applicationContext as? LifeOsApp ?: return
        val postTime = statusNotif.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()

        if (BankEmailParser.isEmailAppPackage(pkg)) {
            if (!app.preferences.autoEmailFinanceEnabled.value) return
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
            val emailParsed = BankEmailParser.parseEmail(
                fromHeader = "$title $subText",
                subject = title,
                body = body,
                receivedAtMs = postTime,
                uniqueSourceTag = "EMAIL_NOTIF:${postTime / 60_000L}"
            ) ?: return
            persistParsedFinanceCandidate(
                app = app,
                parsed = emailParsed.parsed,
                postTime = postTime,
                uniqueSourceTag = emailParsed.uniqueSourceTag,
                referenceNumber = emailParsed.referenceNumber,
                sourceNote = "Deteksi Email Masuk"
            )
            return
        }

        // D. 8 Aplikasi Bank & E-Wallet (hormati saklar mode deteksi notifikasi di Keuangan)
        if (!app.preferences.autoNotifFinanceEnabled.value) return
        val walletMapping = BankNotificationParser.resolveWallet(pkg) ?: return

        val eval = BankNotificationParser.evaluate(
            packageName = pkg,
            title = title,
            body = body,
            receivedAtMs = postTime
        )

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

        val refNum = BankEmailParser.extractReferenceNumber(parsed.rawText)
        persistParsedFinanceCandidate(
            app = app,
            parsed = parsed,
            postTime = postTime,
            uniqueSourceTag = null,
            referenceNumber = refNum,
            sourceNote = ""
        )
    }

    private fun persistParsedFinanceCandidate(
        app: LifeOsApp,
        parsed: ParsedBankNotification,
        postTime: Long,
        uniqueSourceTag: String?,
        referenceNumber: String?,
        sourceNote: String
    ) {
        val fingerprint = "${parsed.walletId}|${parsed.amount}|${parsed.type}|${parsed.merchant}"
        val lastSeen = recentFingerprints[fingerprint]
        if (lastSeen != null && kotlin.math.abs(postTime - lastSeen) < 20_000L) return
        recentFingerprints[fingerprint] = postTime

        app.appScope.launch {
            app.repository.ensureSeeded()

            // Cegah duplikasi lintas kanal (Notifikasi Bank vs Email Bank vs IMAP vs Manual)
            val recentTxs = app.database.financeDao().getTransactionsSince(postTime - 30 * 60_000L)
            val dedup = TransactionDeduplicator.evaluateRedundancy(
                existingTransactions = recentTxs,
                candidateWalletId = parsed.walletId,
                candidateAmount = parsed.amount,
                candidateType = parsed.type,
                candidateMerchant = parsed.merchant,
                candidateTimeMs = parsed.receivedAtMs,
                uniqueSourceTag = uniqueSourceTag,
                referenceNumber = referenceNumber
            )
            if (dedup.isRedundant) {
                TransactionDeduplicator.incrementRedundantBlocked()
                appendLog("${parsed.walletDisplayName}: dilewati (${dedup.reason})")
                return@launch
            }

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

            val learnedRule = app.repository.resolveLearnedMerchantRule(parsed.merchant, parsed.rawText)
            val effectiveCategory = learnedRule?.preferredCategoryId ?: parsed.categoryId
            val effectiveType = when {
                parsed.type == TxType.TRANSFER -> TxType.TRANSFER
                learnedRule != null && learnedRule.preferredType in setOf(TxType.EXPENSE, TxType.INCOME, TxType.RECEIVABLE) ->
                    learnedRule.preferredType
                else -> parsed.type
            }
            val effectiveTargetWallet = when {
                parsed.suggestedTargetWalletId != null && parsed.suggestedTargetWalletId != parsed.walletId ->
                    parsed.suggestedTargetWalletId
                learnedRule?.preferredType == TxType.TRANSFER && learnedRule.preferredTargetWalletId != parsed.walletId ->
                    learnedRule.preferredTargetWalletId
                else -> null
            }
            val finalType = if (effectiveTargetWallet != null) TxType.TRANSFER else effectiveType

            // Transaksi antar akun pribadi tidak perlu dicatat di daftar mutasi: cukup geser saldo antar dompet
            if (finalType == TxType.TRANSFER && effectiveTargetWallet != null) {
                app.repository.transferBetweenWalletsSilent(parsed.walletId, effectiveTargetWallet, parsed.amount)
                appendLog("Pindah saldo internal: ${parsed.walletDisplayName} -> $effectiveTargetWallet (${Formatters.rupiah(parsed.amount)})")
                return@launch
            }

            // Mode Antrean Konfirmasi: pembayaran masuk ditampung dulu agar pengguna menentukan kategori & keterangan yang tepat
            if (app.preferences.confirmAutoFinanceQueueEnabled.value) {
                val srcLabel = if (sourceNote.contains("Email", ignoreCase = true)) "EMAIL" else "NOTIF"
                app.repository.recordSkippedNotificationIfNew(
                    SkippedNotificationEntity(
                        id = UUID.randomUUID().toString(),
                        packageName = parsed.packageName,
                        walletId = parsed.walletId,
                        walletName = parsed.walletDisplayName,
                        title = parsed.merchant.ifBlank { parsed.walletDisplayName },
                        body = parsed.rawText.take(260),
                        detectedAmount = parsed.amount,
                        reason = com.personal.lifeos.data.FinanceCategoryCatalog.encodePendingReason(
                            txType = finalType,
                            suggestedCategoryId = effectiveCategory,
                            sourceLabel = srcLabel
                        ),
                        receivedAtMs = parsed.receivedAtMs
                    )
                )
                appendLog("Antrean konfirmasi: ${parsed.walletDisplayName} ${Formatters.rupiah(parsed.amount)}")
                return@launch
            }

            val saved = app.repository.addTransaction(
                walletId = parsed.walletId,
                targetWalletId = effectiveTargetWallet,
                categoryId = if (finalType == TxType.TRANSFER) "cat_transfer" else effectiveCategory,
                amount = parsed.amount,
                type = finalType,
                merchant = parsed.merchant,
                note = sourceNote,
                source = TxSource.NOTIF_AUTO,
                rawNotification = parsed.rawText,
                occurredAt = parsed.receivedAtMs
            )

            // Auto-Match Bill Radar: jika ada tagihan aktif yang cocok nominal & dompet/namanya, majukan otomatis!
            if (saved.type == TxType.EXPENSE) {
                runCatching {
                    val activeBills = app.database.productivityDao().getActiveRemindersSnapshot().filter { it.isBill }
                    val hay = "${saved.merchant} ${parsed.rawText}".lowercase()
                    val matchedBill = activeBills.firstOrNull { bill ->
                        val bAmt = bill.billAmount ?: 0L
                        val tolerance = maxOf(2_500L, bAmt / 20L)
                        val amountClose = bAmt > 0L && kotlin.math.abs(bAmt - saved.amount) <= tolerance
                        val walletOk = bill.billWalletId == null || bill.billWalletId == saved.walletId
                        val titleWords = bill.title.lowercase().split(' ').filter { it.length >= 3 }
                        val nameMatch = titleWords.isNotEmpty() && titleWords.any { hay.contains(it) }
                        (amountClose && walletOk && (nameMatch || bill.billWalletId == saved.walletId))
                    }
                    if (matchedBill != null) {
                        app.productivityRepository.completeOrAdvanceReminder(matchedBill.id)
                        appendLog("Bill Radar lunas otomatis: ${matchedBill.title}")
                    }
                }
            }

            appendLog("Tercatat: ${parsed.walletDisplayName} ${Formatters.rupiah(parsed.amount)} (${parsed.merchant})")

            AutoFinanceNotifier.showRecordedNotification(
                context = applicationContext,
                tx = saved,
                walletName = parsed.walletDisplayName
            )
            if (saved.type == com.personal.lifeos.data.local.TxType.EXPENSE) {
                AutoFinanceNotifier.checkAndNotifyBurnRate(app)
            }
        }
    }

    private fun extractRemoteViewsText(notif: Notification): String {
        val sb = StringBuilder()
        fun collectFromView(view: View?) {
            if (view == null) return
            if (view is TextView) {
                val t = view.text?.toString()?.trim()
                if (!t.isNullOrBlank()) sb.append(t).append(' ')
            } else if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    collectFromView(view.getChildAt(i))
                }
            }
        }
        fun tryApply(rv: RemoteViews?) {
            if (rv == null) return
            runCatching {
                val container = FrameLayout(applicationContext)
                val inflated = rv.apply(applicationContext, container)
                collectFromView(inflated)
            }
        }
        @Suppress("DEPRECATION")
        tryApply(notif.bigContentView)
        @Suppress("DEPRECATION")
        if (sb.isEmpty()) tryApply(notif.contentView)
        return sb.toString().trim()
    }

    companion object {
        @Volatile
        private var activeInstance: WeakReference<BankNotificationListenerService>? = null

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

        /**
         * Memindai ulang seluruh notifikasi aktif saat ini (termasuk bar langkah/kesehatan Huawei Health).
         */
        fun rescanActiveNow(context: Context): Boolean {
            val svc = activeInstance?.get()
            return if (svc != null) {
                runCatching { svc.scanCurrentActiveNotifications() }
                true
            } else {
                requestRebindIfEnabled(context)
                false
            }
        }
    }
}
