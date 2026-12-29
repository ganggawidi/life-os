package com.personal.lifeos.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.personal.lifeos.BuildConfig
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.BiometricLockMode
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.ThemeModePref
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.notification.BankNotificationListenerService
import com.personal.lifeos.security.BiometricGate
import com.personal.lifeos.sync.SupabaseSyncManager
import com.personal.lifeos.sync.SupabaseSyncWorker
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters
import com.personal.lifeos.update.AppUpdater
import com.personal.lifeos.update.ReleaseInfo
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: FinanceUiState,
    isNotificationListenerActive: Boolean,
    isPostNotificationsGranted: Boolean,
    onOpenNotificationAccessSettings: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    onSimulateAutoNotification: () -> Unit,
    onImportNotionCsvClick: () -> Unit,
    onExportBackupCsvClick: () -> Unit,
    onRemoveDuplicateCsvClick: () -> Unit,
    onRecordSkipped: (SkippedNotificationEntity, String) -> Unit,
    onDismissSkipped: (String) -> Unit,
    onClearAllSkipped: () -> Unit,
    hasGeminiKey: Boolean,
    proactiveBriefingsEnabled: Boolean,
    onSaveGeminiKey: (String) -> Unit,
    onToggleProactiveBriefings: (Boolean) -> Unit,
    onThemeChange: (ThemeModePref) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var releaseInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var updateStatusText by remember {
        mutableStateOf("Versi terpasang: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Vault & Dompet Identitas (App-in-App)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Aplikasi dalam aplikasi (App-in-App) untuk Brankas Sandi, Autofill, 2FA TOTP, serta Dompet Identitas Pribadi (W3C Verifiable Credential & SD-JWT: KTP, Kartu ASN, BPJS, SIM, Paspor, NPWP). Bisa juga dibuka lewat ikon Kunci di bar atas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val p = (context.applicationContext as? LifeOsApp)?.preferences
                                context.startActivity(
                                    Intent(context, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 0)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, state.themeMode.name)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p?.getSupabaseUrl().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p?.getSupabaseAnonKey().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p?.getSupabaseEmail().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p?.getSupabasePassword().orEmpty())
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Brankas Sandi")
                        }
                        OutlinedButton(
                            onClick = {
                                val p = (context.applicationContext as? LifeOsApp)?.preferences
                                context.startActivity(
                                    Intent(context, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 1)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, state.themeMode.name)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p?.getSupabaseUrl().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p?.getSupabaseAnonKey().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p?.getSupabaseEmail().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p?.getSupabasePassword().orEmpty())
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Dompet ID (VC)")
                        }
                    }
                }
            }
        }

        // 0. In-App OTA Self-Update (Tanpa Kabel ADB)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Pembaruan Aplikasi (OTA Update)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = updateStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (downloadingUpdate) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Mengunduh pembaruan... $downloadProgress%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        enabled = !checkingUpdate && !downloadingUpdate,
                        onClick = {
                            checkingUpdate = true
                            updateStatusText = "Memeriksa rilis terbaru di GitHub..."
                            scope.launch {
                                val res = AppUpdater.checkLatestRelease()
                                checkingUpdate = false
                                res.onSuccess { info ->
                                    releaseInfo = info
                                    updateStatusText = if (info.isNewer) {
                                        "Update tersedia: ${info.tagName} (terpasang v${BuildConfig.VERSION_NAME})"
                                    } else {
                                        "Sudah versi terbaru (v${BuildConfig.VERSION_NAME})."
                                    }
                                }.onFailure { err ->
                                    updateStatusText = "Gagal cek update: ${err.message}"
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (checkingUpdate) "Memeriksa..." else "Cek Update")
                    }

                    val targetRelease = releaseInfo
                    if (downloadedApkFile != null) {
                        Button(
                            onClick = {
                                val file = downloadedApkFile ?: return@Button
                                val launched = AppUpdater.triggerInstallApk(context, file)
                                if (!launched) {
                                    updateStatusText = "Aktifkan 'Izinkan dari sumber ini' lalu ketuk Pasang lagi."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pasang Update")
                        }
                    } else if (targetRelease != null && targetRelease.isNewer) {
                        Button(
                            enabled = !downloadingUpdate,
                            onClick = {
                                downloadingUpdate = true
                                downloadProgress = 0
                                scope.launch {
                                    val dl = AppUpdater.downloadApk(context, targetRelease.apkDownloadUrl) { pct ->
                                        downloadProgress = pct
                                    }
                                    downloadingUpdate = false
                                    dl.onSuccess { apkFile ->
                                        downloadedApkFile = apkFile
                                        val launched = AppUpdater.triggerInstallApk(context, apkFile)
                                        updateStatusText = if (launched) {
                                            "Konfirmasi pemasangan di pop-up Android."
                                        } else {
                                            "Aktifkan 'Izinkan dari sumber ini' lalu ketuk tombol Pasang Update."
                                        }
                                    }.onFailure { err ->
                                        updateStatusText = "Gagal unduh APK: ${err.message}"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Unduh & Update")
                        }
                    }
                }
            }
        }

        // 0b. Mesin AI Utama (OpenRouter Dual-Lane + Opsi Cadangan Google Gemini)
        item {
            val aiApp = remember(context) { context.applicationContext as LifeOsApp }
            val actualGeminiKey by aiApp.preferences.geminiApiKey.collectAsState()
            val geminiConfigured = actualGeminiKey.isNotBlank()
            var keyDraft by remember { mutableStateOf("") }
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Personal AI & Scanner (OpenRouter / Gemini)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (geminiConfigured) {
                        "Google Gemini API Key (Opsional): Aktif tersimpan lokal."
                    } else {
                        "Google Gemini API Key (Opsional): Kosong · Cukup pakai OpenRouter di bawah untuk semua fitur AI & OCR."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it.trim() },
                    label = { Text(if (geminiConfigured) "Ganti Gemini API Key (Opsional)" else "Tempel Gemini API Key (Opsional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = keyDraft.isNotBlank(),
                        onClick = {
                            onSaveGeminiKey(keyDraft)
                            keyDraft = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Simpan Gemini")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("AI Studio")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Proaktif (Morning & Weekly)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Briefing pagi 07:00 & evaluasi Minggu 20:00",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = proactiveBriefingsEnabled,
                        onCheckedChange = onToggleProactiveBriefings
                    )
                }
                Spacer(Modifier.height(10.dp))
                val aiProvider by aiApp.preferences.aiProvider.collectAsState()
                val orKeySaved by aiApp.preferences.openRouterApiKey.collectAsState()
                val orModelSaved by aiApp.preferences.openRouterModel.collectAsState()
                val orVisionModelSaved by aiApp.preferences.openRouterVisionModel.collectAsState()
                var orKeyDraft by remember { mutableStateOf("") }
                var orModelDraft by remember(orModelSaved) { mutableStateOf(orModelSaved) }
                var orVisionDraft by remember(orVisionModelSaved) { mutableStateOf(orVisionModelSaved) }

                HorizontalDivider(modifier = Modifier.height(14.dp))
                Text("OpenRouter AI · Dual-Lane (Agent + Vision OCR)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (orKeySaved.isNotBlank()) {
                        "Aktif · Agent: $orModelSaved · Vision OCR: $orVisionModelSaved"
                    } else {
                        "Mesin AI utama pengganti Gemini API tanpa minimal deposit Rp 500rb. Cukup 1 API Key untuk Chat Agent, Scan Struk/OCR, Gym Coach, JDIH & Briefing."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text("Provider AI Utama", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "OPENROUTER" to "OpenRouter (Utama)",
                        "AUTO" to "Auto (Fallback)",
                        "GEMINI" to "Google Gemini Saja"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = aiProvider == code,
                            onClick = { aiApp.preferences.setAiProvider(code) },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = orKeyDraft,
                    onValueChange = { orKeyDraft = it.trim() },
                    label = { Text(if (orKeySaved.isNotBlank()) "Ganti OpenRouter API Key" else "Tempel OpenRouter API Key (sk-or-v1-...)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = orKeyDraft.isNotBlank(),
                        onClick = {
                            aiApp.preferences.setOpenRouterApiKey(orKeyDraft)
                            if (!geminiConfigured) aiApp.preferences.setAiProvider("OPENROUTER")
                            orKeyDraft = ""
                        },
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Text("Simpan Key")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/keys"))
                            )
                        },
                        modifier = Modifier.weight(0.95f)
                    ) {
                        Text("API Key")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/credits"))
                            )
                        },
                        modifier = Modifier.weight(0.95f)
                    ) {
                        Text("Kredit")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Lane 1 · Model Agent & Orchestrator (Teks + Tools)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.personal.lifeos.ai.OpenRouterClient.PRESET_MODELS.forEach { preset ->
                        FilterChip(
                            selected = orModelSaved == preset.id,
                            onClick = {
                                orModelDraft = preset.id
                                aiApp.preferences.setOpenRouterModel(preset.id)
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = orModelDraft,
                    onValueChange = { orModelDraft = it },
                    label = { Text("Slug Model Agent Kustom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (orModelDraft.isNotBlank() && orModelDraft.trim() != orModelSaved) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { aiApp.preferences.setOpenRouterModel(orModelDraft) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Terapkan Model Agent Kustom")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Lane 2 · Model Vision & AI OCR (Struk, PDF JDIH & Gambar)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.personal.lifeos.ai.OpenRouterClient.PRESET_VISION_MODELS.forEach { preset ->
                        FilterChip(
                            selected = orVisionModelSaved == preset.id,
                            onClick = {
                                orVisionDraft = preset.id
                                aiApp.preferences.setOpenRouterVisionModel(preset.id)
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = orVisionDraft,
                    onValueChange = { orVisionDraft = it },
                    label = { Text("Slug Model Vision/OCR Kustom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (orVisionDraft.isNotBlank() && orVisionDraft.trim() != orVisionModelSaved) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { aiApp.preferences.setOpenRouterVisionModel(orVisionDraft) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Terapkan Model Vision Kustom")
                    }
                }

                Spacer(Modifier.height(10.dp))
                val aiDotOn by aiApp.preferences.aiDotEnabled.collectAsState()
                val aiOverlayOn by aiApp.preferences.aiOverlayDotEnabled.collectAsState()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating AI Agent Dot", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Titik AI melayang di dalam Life OS untuk perintah suara/teks instan",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = aiDotOn,
                        onCheckedChange = { aiApp.preferences.setAiDotEnabled(it) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Dot di Atas Aplikasi Lain", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Tetap melayang saat buka WhatsApp, myBCA, atau browser (butuh izin Overlay)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = aiOverlayOn,
                        onCheckedChange = { enable ->
                            if (enable) {
                                if (android.provider.Settings.canDrawOverlays(context)) {
                                    aiApp.preferences.setAiOverlayDotEnabled(true)
                                    com.personal.lifeos.ai.AiFloatingOverlayService.start(context)
                                } else {
                                    context.startActivity(
                                        Intent(
                                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            } else {
                                aiApp.preferences.setAiOverlayDotEnabled(false)
                                com.personal.lifeos.ai.AiFloatingOverlayService.stop(context)
                            }
                        }
                    )
                }
            }
        }

        // 0c. Milestone 5: Sinkronisasi Cloud Supabase & Web Dashboard (2-Arah Offline-First)
        item {
            val app = remember(context) { context.applicationContext as LifeOsApp }
            val isConfigured by app.preferences.supabaseConfigured.collectAsState()
            val autoSyncEnabled by app.preferences.autoCloudSyncEnabled.collectAsState()
            val lastSyncStatus by app.preferences.lastCloudSyncStatus.collectAsState()

            var showConfigEditor by remember(isConfigured) { mutableStateOf(!isConfigured) }
            var urlDraft by remember { mutableStateOf(app.preferences.getSupabaseUrl()) }
            var keyDraft by remember { mutableStateOf(app.preferences.getSupabaseAnonKey()) }
            var emailDraft by remember { mutableStateOf(app.preferences.getSupabaseEmail()) }
            var passwordDraft by remember { mutableStateOf("") }
            var isSyncingNow by remember { mutableStateOf(false) }

            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Sinkronisasi Cloud & Web (Supabase)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (isConfigured) {
                        lastSyncStatus
                    } else {
                        "Hubungkan project Supabase gratis Anda agar seluruh data HP ter-backup otomatis & tersinkron 2 arah dengan Web Dashboard di laptop."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isSyncingNow) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
                }

                if (isConfigured && !showConfigEditor) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isSyncingNow,
                            onClick = {
                                isSyncingNow = true
                                scope.launch {
                                    SupabaseSyncManager.syncNow(app, forceFullPush = false)
                                    isSyncingNow = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isSyncingNow) "Sinkronisasi..." else "Sinkron Sekarang")
                        }
                        OutlinedButton(
                            enabled = !isSyncingNow,
                            onClick = {
                                isSyncingNow = true
                                scope.launch {
                                    SupabaseSyncManager.syncNow(app, forceFullPush = true)
                                    isSyncingNow = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Unggah Penuh")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sinkron Otomatis", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Sinkron saat ada transaksi baru & tiap 15 menit",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoSyncEnabled,
                            onCheckedChange = { enabled ->
                                app.preferences.setAutoCloudSyncEnabled(enabled)
                                SupabaseSyncWorker.schedulePeriodic(context)
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                urlDraft = app.preferences.getSupabaseUrl()
                                keyDraft = app.preferences.getSupabaseAnonKey()
                                emailDraft = app.preferences.getSupabaseEmail()
                                passwordDraft = ""
                                showConfigEditor = true
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Ubah Koneksi")
                        }
                        OutlinedButton(
                            onClick = {
                                app.preferences.disconnectSupabase()
                                SupabaseSyncWorker.cancelPeriodic(context)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Putuskan")
                        }
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it.trim() },
                        label = { Text("Project URL (https://xxxx.supabase.co)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it.trim() },
                        label = { Text("Anon / Publishable Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = emailDraft,
                        onValueChange = { emailDraft = it.trim() },
                        label = { Text("Email Akun Supabase (Auth RLS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passwordDraft,
                        onValueChange = { passwordDraft = it },
                        label = {
                            Text(
                                if (app.preferences.getSupabasePassword().isNotBlank()) {
                                    "Password Supabase (kosongkan jika tidak diganti)"
                                } else {
                                    "Password Akun Supabase"
                                }
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = urlDraft.startsWith("http") && keyDraft.isNotBlank() && !isSyncingNow,
                            onClick = {
                                app.preferences.saveSupabaseConfig(
                                    url = urlDraft,
                                    anonKey = keyDraft,
                                    email = emailDraft,
                                    password = passwordDraft
                                )
                                SupabaseSyncWorker.schedulePeriodic(context)
                                showConfigEditor = false
                                isSyncingNow = true
                                scope.launch {
                                    SupabaseSyncManager.syncNow(app, forceFullPush = true)
                                    isSyncingNow = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Simpan & Sinkronkan")
                        }
                        if (isConfigured) {
                            OutlinedButton(
                                onClick = { showConfigEditor = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Batal")
                            }
                        }
                    }
                }
            }
        }

        // 1. Auto-Notification Engine Setup
        item {
            val listenerConnected by BankNotificationListenerService.isConnectedInMemory.collectAsState()
            val logs by BankNotificationListenerService.diagnosticLogs.collectAsState()

            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Auto-Notifikasi 8 Bank & E-Wallet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                val statusLabel = when {
                    isNotificationListenerActive && listenerConnected -> "Aktif & Terhubung"
                    isNotificationListenerActive -> "Izin Aktif (menunggu koneksi servis)"
                    else -> "Belum Aktif"
                }
                Text(
                    text = "Status Servis: $statusLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tips Samsung One UI: Agar sistem tidak menidurkan pendeteksi notifikasi di latar belakang, buka Pengaturan HP -> Aplikasi -> Life OS -> Baterai -> pilih 'Tidak dibatasi (Unrestricted)'.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenNotificationAccessSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isNotificationListenerActive) "Pengaturan Izin" else "Aktifkan Izin")
                    }
                    OutlinedButton(
                        onClick = {
                            BankNotificationListenerService.requestRebindIfEnabled(context)
                            onSimulateAutoNotification()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Uji Simulasi")
                    }
                }
                if (!isPostNotificationsGranted) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onRequestPostNotificationPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Izinkan Notifikasi Konfirmasi Life OS")
                    }
                }
                if (logs.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Log Deteksi Terakhir:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    logs.take(5).forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 1b. Lapis 3: Kotak Notifikasi Bank Dilewati (Promo / Ambigu)
        if (state.skippedNotifications.isNotEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Notifikasi Bank Dilewati (${state.skippedNotifications.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedButton(onClick = onClearAllSkipped) {
                            Text("Bersihkan")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    state.skippedNotifications.take(8).forEach { skipped ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${skipped.walletName} · ${skipped.detectedAmount?.let { Formatters.rupiah(it) } ?: "-"}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${skipped.body} (${skipped.reason})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onRecordSkipped(skipped, TxType.EXPENSE) }) {
                                Text("Catat Keluar")
                            }
                            OutlinedButton(onClick = { onRecordSkipped(skipped, TxType.INCOME) }) {
                                Text("Masuk")
                            }
                            OutlinedButton(onClick = { onDismissSkipped(skipped.id) }) {
                                Text("Abaikan")
                            }
                        }
                    }
                }
            }
        }

        // 2. Data Notion & Backup CSV
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Migrasi Notion & Cadangan Data", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Seluruh data disimpan secara Offline-First di database SQLite HP Anda (${state.allTransactions.size} transaksi tersimpan).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onImportNotionCsvClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Import CSV Notion")
                    }
                    OutlinedButton(
                        onClick = onExportBackupCsvClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Export CSV")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRemoveDuplicateCsvClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Hapus Duplikat Import CSV")
                }
            }
        }

        // 2b. Keamanan Biometrik Sidik Jari & Peringatan Pace Budget
        item {
            val app = remember(context) { context.applicationContext as LifeOsApp }
            val bioMode by app.preferences.biometricLockMode.collectAsState()
            val burnAlertEnabled by app.preferences.burnRateAlertsEnabled.collectAsState()

            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Keamanan Sidik Jari & Peringatan Budget", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Kunci data saldo menggunakan sensor sidik jari HP Anda tanpa mematikan pencatatan notifikasi bank di latar belakang.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                val lockChoices = listOf(
                    BiometricLockMode.OFF to "Mati",
                    BiometricLockMode.FINANCE_ONLY to "Tab Keuangan",
                    BiometricLockMode.FULL_APP to "Seluruh App"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    lockChoices.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = bioMode == mode,
                            onClick = {
                                if (mode == BiometricLockMode.OFF) {
                                    app.preferences.setBiometricLockMode(mode)
                                } else {
                                    BiometricGate.authenticate(
                                        context = context,
                                        title = "Aktifkan Kunci Sidik Jari",
                                        subtitle = "Verifikasi sidik jari untuk mengaktifkan proteksi",
                                        onSuccess = { app.preferences.setBiometricLockMode(mode) }
                                    )
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, lockChoices.size)
                        ) {
                            Text(label)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Peringatan Pace Pengeluaran", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Notifikasi otomatis saat pengeluaran mingguan melewati 75% & 100%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = burnAlertEnabled,
                        onCheckedChange = { app.preferences.setBurnRateAlertsEnabled(it) }
                    )
                }
            }
        }

        // 3. Appearance / Theme
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Tampilan", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Mengikuti tema sistem HP secara default.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                val modes = listOf(
                    ThemeModePref.SYSTEM to "Sistem",
                    ThemeModePref.LIGHT to "Terang",
                    ThemeModePref.DARK to "Gelap"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size)
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }

        // 4. Milestone Status
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Life OS · Full Suite Aktif", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Seluruh modul aktif: Keuangan + Auto-Notif 8 Bank + Talangan & Pace Alert, Quick Notes & To-Do, Kalender 2-Arah Google & Bill Radar, Gym Dinamis AI + Multi-Metrik Huawei Health, Instant Local AI + Scanner Struk, Kunci Sidik Jari, Widget Layar Utama, serta Cloud Sync Supabase & Web Dashboard.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
