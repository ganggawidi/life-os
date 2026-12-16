package com.personal.lifeos

import android.app.Application
import com.personal.lifeos.data.FinanceRepository
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.notification.AutoFinanceNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LifeOsApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: LifeOsDatabase by lazy { LifeOsDatabase.getInstance(this) }
    val repository: FinanceRepository by lazy { FinanceRepository(database.financeDao()) }
    val preferences: AppPreferences by lazy { AppPreferences(this) }

    override fun onCreate() {
        super.onCreate()
        AutoFinanceNotifier.ensureChannel(this)
        appScope.launch {
            repository.ensureSeeded()
        }
    }
}
