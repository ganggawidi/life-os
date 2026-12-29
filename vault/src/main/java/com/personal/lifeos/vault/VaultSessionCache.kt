package com.personal.lifeos.vault

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pusat pengaturan & sesi kunci terpadu (berlaku seragam untuk Life OS Biometric Lock
 * maupun Vault & Dompet ID). Setelah dibuka sekali dengan biometrik, seluruh kunci tetap
 * terbuka selama rentang waktu yang dipilih pengguna (0 = Selama App Terbuka).
 */
object VaultSessionCache {
    private const val PREFS_NAME = "lifeos_vault_session_prefs"
    private const val KEY_LOCK_TIMEOUT_MIN = "lock_timeout_min"

    private val _timeoutMinutesFlow = MutableStateFlow(0)
    val timeoutMinutesFlow: StateFlow<Int> = _timeoutMinutesFlow.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var cachedEntries: List<Login>? = null

    @Volatile
    private var lastActiveAtMs: Long = 0L

    @Volatile
    private var appUnlockedAtMs: Long = 0L

    fun init(context: Context) {
        if (!initialized) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _timeoutMinutesFlow.value = prefs.getInt(KEY_LOCK_TIMEOUT_MIN, 0).coerceAtLeast(0)
            initialized = true
        }
    }

    /**
     * 0 = Selama aplikasi terbuka (tidak otomatis mengunci)
     * 5, 15, 30, 60 = kunci otomatis setelah X menit tidak aktif
     */
    fun getTimeoutMinutes(context: Context): Int {
        init(context)
        return _timeoutMinutesFlow.value
    }

    fun setTimeoutMinutes(context: Context, minutes: Int) {
        val safe = minutes.coerceAtLeast(0)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LOCK_TIMEOUT_MIN, safe)
            .apply()
        initialized = true
        _timeoutMinutesFlow.value = safe
    }

    fun timeoutLabel(minutes: Int): String = when (minutes) {
        0 -> "Selama App Terbuka"
        60 -> "1 Jam"
        else -> "$minutes Menit"
    }

    fun markAppUnlocked() {
        appUnlockedAtMs = System.currentTimeMillis()
    }

    fun isAppSessionValid(context: Context): Boolean {
        if (appUnlockedAtMs <= 0L) return false
        val timeoutMin = getTimeoutMinutes(context)
        if (timeoutMin == 0) return true
        return (System.currentTimeMillis() - appUnlockedAtMs) <= timeoutMin * 60_000L
    }

    fun touchAppActivity() {
        if (appUnlockedAtMs > 0L) {
            appUnlockedAtMs = System.currentTimeMillis()
        }
    }

    internal fun getValidEntries(context: Context): List<Login>? {
        val list = cachedEntries ?: return null
        val timeoutMin = getTimeoutMinutes(context)
        if (timeoutMin > 0) {
            val elapsedMs = System.currentTimeMillis() - lastActiveAtMs
            if (elapsedMs > timeoutMin * 60_000L) {
                clear()
                return null
            }
        }
        lastActiveAtMs = System.currentTimeMillis()
        return list
    }

    internal fun putEntries(entries: List<Login>) {
        cachedEntries = entries
        lastActiveAtMs = System.currentTimeMillis()
        appUnlockedAtMs = System.currentTimeMillis()
    }

    internal fun touch() {
        if (cachedEntries != null) {
            lastActiveAtMs = System.currentTimeMillis()
        }
    }

    fun clear() {
        cachedEntries = null
        lastActiveAtMs = 0L
    }

    fun clearAll() {
        clear()
        appUnlockedAtMs = 0L
    }
}
