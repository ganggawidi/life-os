package com.personal.lifeos.vault

import android.content.Context

/**
 * Cache sesi Vault dalam proses aplikasi agar setelah dibuka sekali dengan biometrik,
 * Vault & Dompet ID tetap terbuka selama rentang waktu kunci yang dipilih pengguna
 * (atau selama aplikasi terbuka jika diatur 0 menit) tanpa perlu membuka kunci berulang kali.
 */
object VaultSessionCache {
    private const val PREFS_NAME = "lifeos_vault_session_prefs"
    private const val KEY_LOCK_TIMEOUT_MIN = "lock_timeout_min"

    @Volatile
    private var cachedEntries: List<Login>? = null

    @Volatile
    private var lastActiveAtMs: Long = 0L

    /**
     * 0 = Selama aplikasi terbuka (tidak otomatis mengunci)
     * 5, 15, 30, 60 = kunci otomatis setelah X menit tidak aktif
     */
    fun getTimeoutMinutes(context: Context): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_LOCK_TIMEOUT_MIN, 0).coerceAtLeast(0)
    }

    fun setTimeoutMinutes(context: Context, minutes: Int) {
        val safe = minutes.coerceAtLeast(0)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LOCK_TIMEOUT_MIN, safe)
            .apply()
    }

    fun timeoutLabel(minutes: Int): String = when (minutes) {
        0 -> "Selama App Terbuka"
        60 -> "1 Jam"
        else -> "$minutes Menit"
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
}
