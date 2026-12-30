package com.personal.lifeos.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeModePref { SYSTEM, LIGHT, DARK }
enum class BiometricLockMode { OFF, FULL_APP, FINANCE_ONLY }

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

    // Milestone 5: Supabase Cloud Sync Preferences
    private val _supabaseConfigured = MutableStateFlow(
        prefs.getString("supabase_url", "").orEmpty().isNotBlank() &&
            prefs.getString("supabase_anon_key", "").orEmpty().isNotBlank()
    )
    val supabaseConfigured: StateFlow<Boolean> = _supabaseConfigured.asStateFlow()

    private val _autoCloudSyncEnabled = MutableStateFlow(prefs.getBoolean("supabase_auto_sync", true))
    val autoCloudSyncEnabled: StateFlow<Boolean> = _autoCloudSyncEnabled.asStateFlow()

    private val _lastCloudSyncEpochMs = MutableStateFlow(prefs.getLong("supabase_last_sync_ms", 0L))
    val lastCloudSyncEpochMs: StateFlow<Long> = _lastCloudSyncEpochMs.asStateFlow()

    private val _lastCloudSyncStatus = MutableStateFlow(
        prefs.getString("supabase_last_status", "Belum pernah sinkronisasi.").orEmpty()
    )
    val lastCloudSyncStatus: StateFlow<String> = _lastCloudSyncStatus.asStateFlow()

    fun getSupabaseUrl(): String = prefs.getString("supabase_url", "").orEmpty().trim().trimEnd('/')
    fun getSupabaseAnonKey(): String = prefs.getString("supabase_anon_key", "").orEmpty().trim()
    fun getSupabaseEmail(): String = prefs.getString("supabase_email", "").orEmpty().trim()
    fun getSupabasePassword(): String = prefs.getString("supabase_password", "").orEmpty()
    fun getSupabaseAccessToken(): String = prefs.getString("supabase_access_token", "").orEmpty()
    fun getSupabaseTokenExpiresAtSec(): Long = prefs.getLong("supabase_token_expires_sec", 0L)

    fun saveSupabaseConfig(
        url: String,
        anonKey: String,
        email: String,
        password: String
    ) {
        val cleanUrl = url.trim().trimEnd('/')
        val cleanKey = anonKey.trim()
        val cleanEmail = email.trim()
        val prevUrl = getSupabaseUrl()
        val editor = prefs.edit()
            .putString("supabase_url", cleanUrl)
            .putString("supabase_anon_key", cleanKey)
            .putString("supabase_email", cleanEmail)
            .remove("supabase_access_token")
            .remove("supabase_token_expires_sec")

        if (password.isNotBlank()) {
            editor.putString("supabase_password", password)
        }
        // Reset watermark jika ganti project URL agar semua data disinkronkan penuh
        if (prevUrl.isNotBlank() && prevUrl != cleanUrl) {
            editor.putLong("supabase_last_sync_ms", 0L)
            _lastCloudSyncEpochMs.value = 0L
        }
        editor.apply()
        _supabaseConfigured.value = cleanUrl.isNotBlank() && cleanKey.isNotBlank()
    }

    fun disconnectSupabase() {
        prefs.edit()
            .remove("supabase_url")
            .remove("supabase_anon_key")
            .remove("supabase_email")
            .remove("supabase_password")
            .remove("supabase_access_token")
            .remove("supabase_token_expires_sec")
            .putLong("supabase_last_sync_ms", 0L)
            .putString("supabase_last_status", "Terputus dari Supabase Cloud.")
            .apply()
        _supabaseConfigured.value = false
        _lastCloudSyncEpochMs.value = 0L
        _lastCloudSyncStatus.value = "Terputus dari Supabase Cloud."
    }

    fun setAutoCloudSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("supabase_auto_sync", enabled).apply()
        _autoCloudSyncEnabled.value = enabled
    }

    fun saveSupabaseSessionToken(accessToken: String, expiresAtSec: Long) {
        prefs.edit()
            .putString("supabase_access_token", accessToken)
            .putLong("supabase_token_expires_sec", expiresAtSec)
            .apply()
    }

    fun recordCloudSyncResult(newSyncWatermarkMs: Long?, statusMessage: String) {
        val editor = prefs.edit().putString("supabase_last_status", statusMessage)
        if (newSyncWatermarkMs != null) {
            editor.putLong("supabase_last_sync_ms", newSyncWatermarkMs)
            _lastCloudSyncEpochMs.value = newSyncWatermarkMs
        }
        editor.apply()
        _lastCloudSyncStatus.value = statusMessage
    }

    // Keamanan Biometrik Sidik Jari Samsung + Rentang Waktu Kunci Otomatis (berlaku ke Life OS & Vault)
    private val _biometricLockMode = MutableStateFlow(
        runCatching {
            BiometricLockMode.valueOf(prefs.getString("biometric_lock_mode", "OFF") ?: "OFF")
        }.getOrDefault(BiometricLockMode.OFF)
    )
    val biometricLockMode: StateFlow<BiometricLockMode> = _biometricLockMode.asStateFlow()

    // 0 = Selama aplikasi terbuka (cukup buka sekali), atau 5 / 15 / 30 / 60 menit (Single Source of Truth dengan VaultSessionCache)
    val biometricLockTimeoutMinutes: StateFlow<Int> = com.personal.lifeos.vault.VaultSessionCache.timeoutMinutesFlow

    fun setBiometricLockMode(mode: BiometricLockMode) {
        prefs.edit().putString("biometric_lock_mode", mode.name).apply()
        _biometricLockMode.value = mode
    }

    fun setBiometricLockTimeoutMinutes(context: android.content.Context, minutes: Int) {
        val safe = minutes.coerceAtLeast(0)
        prefs.edit().putInt("biometric_lock_timeout_min", safe).apply()
        com.personal.lifeos.vault.VaultSessionCache.setTimeoutMinutes(context, safe)
    }

    // Smart Burn-Rate Alert Deduplication per Week (mencegah spam notifikasi)
    private val _burnRateAlertsEnabled = MutableStateFlow(prefs.getBoolean("burn_rate_alerts", true))
    val burnRateAlertsEnabled: StateFlow<Boolean> = _burnRateAlertsEnabled.asStateFlow()

    fun setBurnRateAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("burn_rate_alerts", enabled).apply()
        _burnRateAlertsEnabled.value = enabled
    }

    fun hasSentBurnRateThreshold(weekStartIso: String, thresholdPct: Int): Boolean {
        return prefs.getBoolean("burn_alert_${weekStartIso}_$thresholdPct", false)
    }

    fun markSentBurnRateThreshold(weekStartIso: String, thresholdPct: Int) {
        prefs.edit().putBoolean("burn_alert_${weekStartIso}_$thresholdPct", true).apply()
    }

    // Auto-Save Draft Sesi Latihan Gym Aktif (mencegah progres hilang jika aplikasi tertutup)
    fun saveActiveWorkoutDraftJson(json: String) {
        prefs.edit().putString("active_workout_draft_json", json).apply()
    }

    fun getActiveWorkoutDraftJson(): String {
        return prefs.getString("active_workout_draft_json", "").orEmpty()
    }

    // Kontrol Deteksi Otomatis Keuangan (Notifikasi Bank vs Email Bank + IMAP + Antrean Konfirmasi)
    private val _autoNotifFinanceEnabled = MutableStateFlow(prefs.getBoolean("auto_notif_finance_enabled", true))
    val autoNotifFinanceEnabled: StateFlow<Boolean> = _autoNotifFinanceEnabled.asStateFlow()

    private val _autoEmailFinanceEnabled = MutableStateFlow(prefs.getBoolean("auto_email_finance_enabled", false))
    val autoEmailFinanceEnabled: StateFlow<Boolean> = _autoEmailFinanceEnabled.asStateFlow()

    private val _confirmAutoFinanceQueueEnabled = MutableStateFlow(prefs.getBoolean("confirm_auto_finance_queue", true))
    val confirmAutoFinanceQueueEnabled: StateFlow<Boolean> = _confirmAutoFinanceQueueEnabled.asStateFlow()

    fun setConfirmAutoFinanceQueueEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("confirm_auto_finance_queue", enabled).apply()
        _confirmAutoFinanceQueueEnabled.value = enabled
    }

    private val _emailImapConfigured = MutableStateFlow(
        prefs.getString("email_imap_addr", "").orEmpty().isNotBlank() &&
            prefs.getString("email_imap_pass", "").orEmpty().isNotBlank()
    )
    val emailImapConfigured: StateFlow<Boolean> = _emailImapConfigured.asStateFlow()

    private val _lastEmailSyncSummary = MutableStateFlow(prefs.getString("email_imap_last_summary", "").orEmpty())
    val lastEmailSyncSummary: StateFlow<String> = _lastEmailSyncSummary.asStateFlow()

    fun setAutoNotifFinanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_notif_finance_enabled", enabled).apply()
        _autoNotifFinanceEnabled.value = enabled
    }

    fun setAutoEmailFinanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_email_finance_enabled", enabled).apply()
        _autoEmailFinanceEnabled.value = enabled
    }

    fun getEmailImapHost(): String = prefs.getString("email_imap_host", "imap.gmail.com").orEmpty().ifBlank { "imap.gmail.com" }
    fun getEmailImapAddress(): String = prefs.getString("email_imap_addr", "").orEmpty()
    fun getEmailImapAppPassword(): String = prefs.getString("email_imap_pass", "").orEmpty()

    fun saveEmailImapConfig(host: String, email: String, appPassword: String) {
        val cleanHost = host.trim().ifBlank { "imap.gmail.com" }
        val cleanEmail = email.trim()
        val cleanPass = appPassword.trim()
        prefs.edit()
            .putString("email_imap_host", cleanHost)
            .putString("email_imap_addr", cleanEmail)
            .putString("email_imap_pass", cleanPass)
            .apply()
        _emailImapConfigured.value = cleanEmail.isNotBlank() && cleanPass.isNotBlank()
    }

    fun clearEmailImapConfig() {
        prefs.edit()
            .remove("email_imap_addr")
            .remove("email_imap_pass")
            .apply()
        _emailImapConfigured.value = false
    }

    fun setLastEmailSyncSummary(summary: String) {
        prefs.edit().putString("email_imap_last_summary", summary).apply()
        _lastEmailSyncSummary.value = summary
    }

    // Floating AI Agent Dot (dimatikan default karena sudah diganti tombol AI OS Tengah Bawah)
    private val _aiDotEnabled = MutableStateFlow(prefs.getBoolean("ai_dot_enabled", false))
    val aiDotEnabled: StateFlow<Boolean> = _aiDotEnabled.asStateFlow()

    private val _aiOverlayDotEnabled = MutableStateFlow(prefs.getBoolean("ai_overlay_dot_enabled", false))
    val aiOverlayDotEnabled: StateFlow<Boolean> = _aiOverlayDotEnabled.asStateFlow()

    private val _aiDeepReasoningMode = MutableStateFlow(prefs.getBoolean("ai_deep_reasoning_mode", false))
    val aiDeepReasoningMode: StateFlow<Boolean> = _aiDeepReasoningMode.asStateFlow()

    fun setAiDeepReasoningMode(enabled: Boolean) {
        prefs.edit().putBoolean("ai_deep_reasoning_mode", enabled).apply()
        _aiDeepReasoningMode.value = enabled
    }

    // OpenRouter AI Provider & Dual-Lane Model Config (Agent/Text + Vision/OCR)
    private val _aiProvider = MutableStateFlow(prefs.getString("ai_provider", "AUTO").orEmpty().ifBlank { "AUTO" })
    val aiProvider: StateFlow<String> = _aiProvider.asStateFlow()

    private val _openRouterApiKey = MutableStateFlow(prefs.getString("openrouter_api_key", "").orEmpty())
    val openRouterApiKey: StateFlow<String> = _openRouterApiKey.asStateFlow()

    private val _openRouterModel = MutableStateFlow(
        prefs.getString("openrouter_model", com.personal.lifeos.ai.OpenRouterClient.DEFAULT_AGENT_MODEL)
            .orEmpty()
            .ifBlank { com.personal.lifeos.ai.OpenRouterClient.DEFAULT_AGENT_MODEL }
    )
    val openRouterModel: StateFlow<String> = _openRouterModel.asStateFlow()

    private val _openRouterVisionModel = MutableStateFlow(
        prefs.getString("openrouter_vision_model", com.personal.lifeos.ai.OpenRouterClient.DEFAULT_VISION_MODEL)
            .orEmpty()
            .ifBlank { com.personal.lifeos.ai.OpenRouterClient.DEFAULT_VISION_MODEL }
    )
    val openRouterVisionModel: StateFlow<String> = _openRouterVisionModel.asStateFlow()

    fun setAiProvider(provider: String) {
        val clean = provider.trim().uppercase().takeIf { it in setOf("AUTO", "OPENROUTER", "GEMINI") } ?: "AUTO"
        prefs.edit().putString("ai_provider", clean).apply()
        _aiProvider.value = clean
    }

    fun setOpenRouterApiKey(key: String) {
        val clean = key.trim()
        prefs.edit().putString("openrouter_api_key", clean).apply()
        _openRouterApiKey.value = clean
        // Jika baru isi OpenRouter dan Gemini key masih kosong, otomatis arahkan ke OPENROUTER
        if (clean.isNotBlank() && _geminiApiKey.value.isBlank()) {
            setAiProvider("OPENROUTER")
        }
    }

    fun setOpenRouterModel(model: String) {
        val clean = model.trim().ifBlank { com.personal.lifeos.ai.OpenRouterClient.DEFAULT_AGENT_MODEL }
        prefs.edit().putString("openrouter_model", clean).apply()
        _openRouterModel.value = clean
    }

    fun setOpenRouterVisionModel(model: String) {
        val clean = model.trim().ifBlank { com.personal.lifeos.ai.OpenRouterClient.DEFAULT_VISION_MODEL }
        prefs.edit().putString("openrouter_vision_model", clean).apply()
        _openRouterVisionModel.value = clean
    }

    fun setAiDotEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("ai_dot_enabled", enabled).apply()
        _aiDotEnabled.value = enabled
    }

    fun setAiOverlayDotEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("ai_overlay_dot_enabled", enabled).apply()
        _aiOverlayDotEnabled.value = enabled
    }

    // Work OS — Notion Integration & Work Calendar Settings
    private val _notionConfigured = MutableStateFlow(
        prefs.getString("work_notion_token", "").orEmpty().isNotBlank() &&
            (prefs.getString("work_notion_tasks_db", "").orEmpty().isNotBlank() ||
                prefs.getString("work_notion_notes_db", "").orEmpty().isNotBlank())
    )
    val notionConfigured: StateFlow<Boolean> = _notionConfigured.asStateFlow()

    private val _lastNotionSyncStatus = MutableStateFlow(
        prefs.getString("work_notion_last_status", "Belum disinkronkan.").orEmpty()
    )
    val lastNotionSyncStatus: StateFlow<String> = _lastNotionSyncStatus.asStateFlow()

    private val _workCalendarFilter = MutableStateFlow(
        prefs.getString("work_calendar_filter", "").orEmpty()
    )
    val workCalendarFilter: StateFlow<String> = _workCalendarFilter.asStateFlow()

    fun getNotionToken(): String = prefs.getString("work_notion_token", "").orEmpty()
    fun getNotionTasksDbId(): String = prefs.getString("work_notion_tasks_db", "").orEmpty()
    fun getNotionNotesDbId(): String = prefs.getString("work_notion_notes_db", "").orEmpty()

    fun saveNotionConfig(token: String, tasksDbId: String, notesDbId: String) {
        val cleanToken = token.trim()
        val cleanTasks = normalizeNotionId(tasksDbId)
        val cleanNotes = normalizeNotionId(notesDbId)
        prefs.edit()
            .putString("work_notion_token", cleanToken)
            .putString("work_notion_tasks_db", cleanTasks)
            .putString("work_notion_notes_db", cleanNotes)
            .apply()
        _notionConfigured.value = cleanToken.isNotBlank() && (cleanTasks.isNotBlank() || cleanNotes.isNotBlank())
    }

    fun clearNotionConfig() {
        prefs.edit()
            .remove("work_notion_token")
            .remove("work_notion_tasks_db")
            .remove("work_notion_notes_db")
            .putString("work_notion_last_status", "Integrasi Notion dihapus.")
            .apply()
        _notionConfigured.value = false
        _lastNotionSyncStatus.value = "Integrasi Notion dihapus."
    }

    fun setLastNotionSyncStatus(status: String) {
        prefs.edit().putString("work_notion_last_status", status).apply()
        _lastNotionSyncStatus.value = status
    }

    fun setWorkCalendarFilter(filter: String) {
        val clean = filter.trim()
        prefs.edit().putString("work_calendar_filter", clean).apply()
        _workCalendarFilter.value = clean
    }

    // Konfigurasi Kustomisasi Dashboard Utama (urutan & visibilitas widget lintas modul)
    private val _dashboardWidgetsConfig = MutableStateFlow(
        prefs.getString(
            "dashboard_widgets_config_v1",
            "HERO_BALANCE:1,WALLET_POCKETS:1,BUDGET_RADAR:1,PENDING_FINANCE:1,AI_QUICK:1,VAULT_SHORTCUT:1,VPN_STATUS:1,GYM_HEALTH:1,WORK_AGENDA:1,WORK_JDIH_EMP:1,RECENT_TX:1"
        ).orEmpty()
    )
    val dashboardWidgetsConfig: StateFlow<String> = _dashboardWidgetsConfig.asStateFlow()

    fun setDashboardWidgetsConfig(config: String) {
        prefs.edit().putString("dashboard_widgets_config_v1", config).apply()
        _dashboardWidgetsConfig.value = config
    }

    private fun normalizeNotionId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        // Jika pengguna menempelkan URL penuh Notion, ekstrak 32 karakter hex database ID otomatis!
        val hexMatch = Regex("([0-9a-fA-F]{32}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})")
            .find(trimmed)
        return hexMatch?.value?.replace("-", "") ?: trimmed
    }
}
