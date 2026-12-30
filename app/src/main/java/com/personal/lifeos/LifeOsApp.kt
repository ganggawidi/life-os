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
        com.personal.lifeos.vault.VaultSessionCache.init(this)
        com.personal.lifeos.vault.VaultOcrBridge.init(this)
        com.personal.lifeos.vault.VaultOcrBridge.createFinanceWalletFromVault = { name, type ->
            appScope.launch {
                repository.addCustomWallet(name = name.trim(), type = type, initialBalance = 0L)
            }
        }

        // Hubungkan Hybrid AI OCR (OpenRouter Vision + fallback ML Kit Offline) & NFC Reader ke Vault Dompet ID
        com.personal.lifeos.vault.VaultOcrBridge.scanCardImage = { ctx, uri, templateHint ->
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val photoB64 = com.personal.lifeos.ai.GeminiClient
                    .compressUriToBase64Jpeg(ctx, uri, maxDim = 960)
                    .getOrNull()
                    .orEmpty()
                val orKey = preferences.openRouterApiKey.value.trim()
                val orVisionModel = preferences.openRouterVisionModel.value.trim()
                val isAtmHint = templateHint.equals("KARTU_ATM", ignoreCase = true)

                // Jalur 1 (Akurasi Tertinggi): OpenRouter Vision AI memetakan otomatis seluruh kolom resmi kartu Indonesia
                if (orKey.isNotBlank() && photoB64.isNotBlank()) {
                    if (isAtmHint) {
                        val atmVision = com.personal.lifeos.ai.HybridDocumentOcrEngine.analyzeBankCardWithVision(
                            openRouterApiKey = orKey,
                            visionModel = orVisionModel,
                            imageBase64 = photoB64
                        ).getOrNull()
                        if (atmVision != null && (atmVision.cardNumber.isNotBlank() || atmVision.bankName.isNotBlank())) {
                            val claims = buildList {
                                if (atmVision.cardNumber.isNotBlank()) add("no_kartu" to atmVision.cardNumber)
                                if (atmVision.bankName.isNotBlank()) add("nama_bank" to atmVision.bankName)
                                if (atmVision.cardNetwork.isNotBlank()) add("jaringan" to atmVision.cardNetwork)
                                if (atmVision.expiryMmYy.isNotBlank()) add("berlaku" to atmVision.expiryMmYy)
                                if (atmVision.holderName.isNotBlank()) add("nama_pemegang" to atmVision.holderName)
                            }
                            return@withContext com.personal.lifeos.vault.VaultScannedCardResult(
                                templateCode = "KARTU_ATM",
                                cardTitle = "${atmVision.bankName} (${atmVision.cardNetwork})".trim(),
                                issuerName = atmVision.bankName,
                                validUntilIso = "",
                                claims = claims,
                                photoBase64 = photoB64,
                                engineLabel = atmVision.ocrEngineLabel
                            )
                        }
                    } else {
                        val idVision = com.personal.lifeos.ai.HybridDocumentOcrEngine.analyzeIdCardWithVision(
                            openRouterApiKey = orKey,
                            visionModel = orVisionModel,
                            imageBase64 = photoB64,
                            photoCachePath = ""
                        ).getOrNull()
                        if (idVision != null && idVision.claims.isNotEmpty()) {
                            return@withContext com.personal.lifeos.vault.VaultScannedCardResult(
                                templateCode = idVision.templateCode,
                                cardTitle = idVision.cardTitle,
                                issuerName = idVision.issuerName,
                                validUntilIso = idVision.validUntilIso,
                                claims = idVision.claims,
                                photoBase64 = photoB64,
                                engineLabel = idVision.ocrEngineLabel
                            )
                        }
                    }
                }

                // Jalur 2 (Fallback Offline 100% di HP): Google ML Kit Text Recognition
                val rawText = com.personal.lifeos.ai.HybridDocumentOcrEngine.extractTextOffline(ctx, uri).getOrNull().orEmpty()
                if (rawText.isBlank() && photoB64.isBlank()) return@withContext null
                if (isAtmHint) {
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
        // Sinkronkan daftar Dompet Keuangan + saldo live ke Vault agar saling terhubung 2 arah
        appScope.launch {
            kotlinx.coroutines.flow.combine(repository.wallets, preferences.hideBalances) { list, hide ->
                list.map {
                    com.personal.lifeos.vault.FinanceWalletSnapshot(
                        id = it.id,
                        name = it.name,
                        type = it.type,
                        balance = it.balance,
                        hideBalances = hide
                    )
                }
            }.collect { snapshots ->
                com.personal.lifeos.vault.VaultOcrBridge.updateFinanceWallets(snapshots)
            }
        }
    }
}
