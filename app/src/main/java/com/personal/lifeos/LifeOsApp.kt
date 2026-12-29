package com.personal.lifeos

import android.app.Application
import com.personal.lifeos.data.FinanceRepository
import com.personal.lifeos.data.GymRepository
import com.personal.lifeos.data.ProductivityRepository
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.notification.AutoFinanceNotifier
import com.personal.lifeos.reminder.ReminderScheduler
import com.personal.lifeos.sync.SupabaseSyncManager
import com.personal.lifeos.sync.SupabaseSyncWorker
import com.personal.lifeos.sync.SyncTombstoneTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LifeOsApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: LifeOsDatabase by lazy { LifeOsDatabase.getInstance(this) }
    val repository: FinanceRepository by lazy { FinanceRepository(database.financeDao()) }
    val productivityRepository: ProductivityRepository by lazy {
        ProductivityRepository(database.productivityDao(), this)
    }
    val gymRepository: GymRepository by lazy { GymRepository(database.gymDao()) }
    val preferences: AppPreferences by lazy { AppPreferences(this) }

    override fun onCreate() {
        super.onCreate()
        SyncTombstoneTracker.init(this)
        com.personal.lifeos.ai.SystemLearningEngine.init(this)
        // Hubungkan Hybrid OCR & NFC Reader ke Vault Dompet ID agar bisa Scan Kartu langsung dari Vault
        com.personal.lifeos.vault.VaultOcrBridge.scanCardImage = { ctx, uri, isBankCard ->
            val rawText = com.personal.lifeos.ai.HybridDocumentOcrEngine.extractTextOffline(ctx, uri).getOrNull().orEmpty()
            val photoB64 = com.personal.lifeos.ai.GeminiClient.compressUriToBase64Jpeg(ctx, uri, maxDim = 840).getOrNull().orEmpty()
            if (isBankCard) {
                val parsed = com.personal.lifeos.ai.HybridDocumentOcrEngine.parseBankCardFromOcrText(rawText)
                val claims = buildList {
                    if (parsed.cardNumber.isNotBlank()) add("no_kartu" to parsed.cardNumber)
                    if (parsed.bankName.isNotBlank()) add("nama_bank" to parsed.bankName)
                    if (parsed.cardNetwork.isNotBlank()) add("jaringan" to parsed.cardNetwork)
                    if (parsed.expiryMmYy.isNotBlank()) add("berlaku" to parsed.expiryMmYy)
                    if (parsed.holderName.isNotBlank()) add("nama_pemegang" to parsed.holderName)
                }
                com.personal.lifeos.vault.VaultScannedCardResult(
                    templateCode = "KARTU_ATM",
                    cardTitle = "${parsed.bankName} (${parsed.cardNetwork})".trim(),
                    issuerName = parsed.bankName,
                    validUntilIso = "",
                    claims = claims,
                    photoBase64 = photoB64,
                    engineLabel = parsed.ocrEngineLabel
                )
            } else {
                val parsed = com.personal.lifeos.ai.HybridDocumentOcrEngine.parseIdCardFromOcrText(rawText)
                com.personal.lifeos.vault.VaultScannedCardResult(
                    templateCode = parsed.templateCode,
                    cardTitle = parsed.cardTitle,
                    issuerName = parsed.issuerName,
                    validUntilIso = parsed.validUntilIso,
                    claims = parsed.claims,
                    photoBase64 = photoB64,
                    engineLabel = parsed.ocrEngineLabel
                )
            }
        }
        com.personal.lifeos.vault.VaultOcrBridge.openNfcReader = { ctx ->
            com.personal.lifeos.ai.AiNavigationBus.navigateTo("NFC_READER")
            val i = android.content.Intent(ctx, MainActivity::class.java).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            ctx.startActivity(i)
        }
        AutoFinanceNotifier.ensureChannel(this)
        ReminderScheduler.ensureChannels(this)
        com.personal.lifeos.ai.ProactiveBriefingWorker.ensureChannel(this)
        if (preferences.proactiveBriefingsEnabled.value) {
            com.personal.lifeos.ai.ProactiveBriefingWorker.scheduleAll(this)
        }
        SupabaseSyncWorker.schedulePeriodic(this)
        com.personal.lifeos.notification.BankNotificationListenerService.requestRebindIfEnabled(this)
        appScope.launch {
            repository.ensureSeeded()
            gymRepository.ensureSeeded()
            val syncKey = "real_balances_sync_2026_12_16_v1"
            if (!preferences.isInitialBalanceSyncDone(syncKey)) {
                val initialBalances = mapOf(
                    "brimo" to 14_985_425L,
                    "mybca" to 717_078L,
                    "dana" to 22_306L,
                    "gopay" to 8_160L,
                    "jago" to 50_000L,
                    "seabank" to 5L,
                    "ovo" to 3_976L
                )
                for ((walletId, balance) in initialBalances) {
                    repository.setWalletBalance(walletId, balance)
                }
                preferences.markInitialBalanceSyncDone(syncKey)
            }
            if (preferences.supabaseConfigured.value && preferences.autoCloudSyncEnabled.value) {
                SupabaseSyncManager.syncNow(this@LifeOsApp)
            }
        }
    }
}
