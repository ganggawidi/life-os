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

    private val _weeklyExpenseLimit = MutableStateFlow(prefs.getLong("weekly_expense_limit", 500_000L))
    val weeklyExpenseLimit: StateFlow<Long> = _weeklyExpenseLimit.asStateFlow()

    private val _monthlyExpenseLimit = MutableStateFlow(prefs.getLong("monthly_expense_limit", 2_000_000L))
    val monthlyExpenseLimit: StateFlow<Long> = _monthlyExpenseLimit.asStateFlow()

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

    fun setWeeklyExpenseLimit(amount: Long) {
        val clean = amount.coerceAtLeast(0L)
        prefs.edit().putLong("weekly_expense_limit", clean).apply()
        _weeklyExpenseLimit.value = clean
    }

    fun setMonthlyExpenseLimit(amount: Long) {
        val clean = amount.coerceAtLeast(0L)
        prefs.edit().putLong("monthly_expense_limit", clean).apply()
        _monthlyExpenseLimit.value = clean
    }

    fun setThemeMode(mode: ThemeModePref) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _themeMode.value = mode
    }

    fun isInitialBalanceSyncDone(key: String): Boolean = prefs.getBoolean(key, false)

    fun markInitialBalanceSyncDone(key: String) {
        prefs.edit().putBoolean(key, true).apply()
    }

    // Strava / Huawei Watch Fit 4 OAuth2 Credentials
    private val _stravaConnected = MutableStateFlow(prefs.getString("strava_refresh_token", "").orEmpty().isNotBlank())
    val stravaConnected: StateFlow<Boolean> = _stravaConnected.asStateFlow()

    fun getStravaClientId(): String = prefs.getString("strava_client_id", "").orEmpty()
    fun getStravaClientSecret(): String = prefs.getString("strava_client_secret", "").orEmpty()
    fun getStravaRefreshToken(): String = prefs.getString("strava_refresh_token", "").orEmpty()
    fun getStravaAccessToken(): String = prefs.getString("strava_access_token", "").orEmpty()
    fun getStravaExpiresAtSec(): Long = prefs.getLong("strava_expires_at", 0L)

    fun saveStravaClientConfig(clientId: String, clientSecret: String, optionalRefreshToken: String = "") {
        val editor = prefs.edit()
            .putString("strava_client_id", clientId.trim())
            .putString("strava_client_secret", clientSecret.trim())
        if (optionalRefreshToken.isNotBlank()) {
            editor.putString("strava_refresh_token", optionalRefreshToken.trim())
                .putString("strava_access_token", "")
                .putLong("strava_expires_at", 0L)
            _stravaConnected.value = true
        }
        editor.apply()
    }

    fun saveStravaTokens(accessToken: String, refreshToken: String, expiresAtSec: Long) {
        prefs.edit()
            .putString("strava_access_token", accessToken)
            .putString("strava_refresh_token", refreshToken)
            .putLong("strava_expires_at", expiresAtSec)
            .apply()
        _stravaConnected.value = refreshToken.isNotBlank()
    }

    fun disconnectStrava() {
        prefs.edit()
            .remove("strava_access_token")
            .remove("strava_refresh_token")
            .remove("strava_expires_at")
            .apply()
        _stravaConnected.value = false
    }

    // Gemini AI Key & Proactive Briefing Preferences
    private val _geminiApiKey = MutableStateFlow(prefs.getString("gemini_api_key", "").orEmpty())
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _proactiveBriefingsEnabled = MutableStateFlow(prefs.getBoolean("proactive_briefings", true))
    val proactiveBriefingsEnabled: StateFlow<Boolean> = _proactiveBriefingsEnabled.asStateFlow()

    fun setGeminiApiKey(key: String) {
        val clean = key.trim()
        prefs.edit().putString("gemini_api_key", clean).apply()
        _geminiApiKey.value = clean
    }

    fun setProactiveBriefingsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("proactive_briefings", enabled).apply()
        _proactiveBriefingsEnabled.value = enabled
    }
}
