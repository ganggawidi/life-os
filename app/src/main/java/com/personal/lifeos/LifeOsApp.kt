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
