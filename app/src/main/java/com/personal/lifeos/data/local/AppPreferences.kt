package com.personal.lifeos.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeModePref { SYSTEM, LIGHT, DARK }

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("life_os_prefs", Context.MODE_PRIVATE)

    private val _hideBalances = MutableStateFlow(prefs.getBoolean("hide_balances", false))
    val hideBalances: StateFlow<Boolean> = _hideBalances.asStateFlow()

    private val _monthlySavingsTarget = MutableStateFlow(prefs.getLong("monthly_savings_target", 1_000_000L))
    val monthlySavingsTarget: StateFlow<Long> = _monthlySavingsTarget.asStateFlow()

    private val _themeMode = MutableStateFlow(
        runCatching { ThemeModePref.valueOf(prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }
            .getOrDefault(ThemeModePref.SYSTEM)
    )
    val themeMode: StateFlow<ThemeModePref> = _themeMode.asStateFlow()

    fun togglePrivacyMode() {
        val next = !_hideBalances.value
        prefs.edit().putBoolean("hide_balances", next).apply()
        _hideBalances.value = next
    }

    fun setMonthlySavingsTarget(amount: Long) {
        val clean = amount.coerceAtLeast(0L)
        prefs.edit().putLong("monthly_savings_target", clean).apply()
        _monthlySavingsTarget.value = clean
    }

    fun setThemeMode(mode: ThemeModePref) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _themeMode.value = mode
    }

    fun isInitialBalanceSyncDone(key: String): Boolean = prefs.getBoolean(key, false)

    fun markInitialBalanceSyncDone(key: String) {
        prefs.edit().putBoolean(key, true).apply()
    }
}
