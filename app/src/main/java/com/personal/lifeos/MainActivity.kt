package com.personal.lifeos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.lifeos.ai.AiFloatingOverlayService
import com.personal.lifeos.ai.AiNavigationBus
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.BiometricLockMode
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.notification.AutoFinanceNotifier
import com.personal.lifeos.notification.BankNotificationListenerService
import com.personal.lifeos.reminder.ReminderScheduler
import com.personal.lifeos.security.BiometricGate
import com.personal.lifeos.ui.AiAssistantViewModel
import com.personal.lifeos.ui.FinanceViewModel
import com.personal.lifeos.ui.GymViewModel
import com.personal.lifeos.ui.ProductivityViewModel
import com.personal.lifeos.ui.components.FloatingAiDotOverlay
import com.personal.lifeos.ui.components.SmartScannerSheet
import com.personal.lifeos.ui.components.TransactionEditorSheet
import com.personal.lifeos.ui.screens.AiAssistantScreen
import com.personal.lifeos.ui.screens.AiOsShell
import com.personal.lifeos.ui.screens.CalendarEventCreatorSheet
import com.personal.lifeos.ui.screens.CalendarScreen
import com.personal.lifeos.ui.screens.FinanceAnalyticsScreen
import com.personal.lifeos.ui.screens.GymScreen
import com.personal.lifeos.ui.screens.LedgerScreen
import com.personal.lifeos.ui.screens.NoteEditorSheet
import com.personal.lifeos.ui.screens.NotesScreen
import com.personal.lifeos.ui.screens.NumberEditDialog
import com.personal.lifeos.ui.screens.OverviewScreen
import com.personal.lifeos.ui.screens.ReminderEditorSheet
import com.personal.lifeos.ui.screens.ReminderScreen
import com.personal.lifeos.ui.screens.SettingsScreen
import com.personal.lifeos.ui.screens.TodoEditorSheet
import com.personal.lifeos.ui.screens.TodoScreen
import com.personal.lifeos.ui.screens.WalletsBudgetScreen
import com.personal.lifeos.ui.theme.LifeOsTheme
import com.personal.lifeos.nfc.ui.NfcCardScreen
import com.personal.lifeos.ui.util.Formatters
import com.personal.lifeos.vpn.LifeOsVpnService
import com.personal.lifeos.vpn.VpnStateHolder
import com.personal.lifeos.vpn.ui.QuantumVpnScreen
import com.personal.lifeos.widget.LifeOsWidgetProvider
import com.personal.lifeos.work.WorkOsViewModel
import com.personal.lifeos.work.ui.WorkOsShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val financeViewModel: FinanceViewModel by viewModels {
        FinanceViewModel.Factory(application as LifeOsApp)
    }

    private val productivityViewModel: ProductivityViewModel by viewModels {
        ProductivityViewModel.Factory(application as LifeOsApp)
    }

    private val gymViewModel: GymViewModel by viewModels {
        GymViewModel.Factory(application as LifeOsApp)
    }

    private val aiViewModel: AiAssistantViewModel by viewModels {
        AiAssistantViewModel.Factory(application as LifeOsApp)
    }

    private val workViewModel: WorkOsViewModel by viewModels {
        WorkOsViewModel.Factory(application as LifeOsApp)
    }

    private val pendingEditTxId = MutableStateFlow<String?>(null)
    private val pendingStravaCode = MutableStateFlow<String?>(null)
    private val pendingSharedImageUri = MutableStateFlow<Uri?>(null)
    private val pendingWidgetAction = MutableStateFlow<String?>(null)
    private val pendingOpenAiDot = MutableStateFlow(false)

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intent?.getStringExtra(AutoFinanceNotifier.EXTRA_EDIT_TX_ID)?.let {
            pendingEditTxId.value = it
        }
        intent?.getStringExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION)?.let {
            pendingWidgetAction.value = it
        }
        if (intent?.getBooleanExtra(AiFloatingOverlayService.EXTRA_OPEN_AI_DOT, false) == true) {
            pendingOpenAiDot.value = true
        }
        StravaSyncManager.extractCodeFromCallbackUri(intent?.data)?.let {
            pendingStravaCode.value = it
        }
        extractSharedImageUri(intent)?.let {
            pendingSharedImageUri.value = it
        }

        setContent {
            val appInstance = application as LifeOsApp
            val finState by financeViewModel.uiState.collectAsStateWithLifecycle()
            val prodState by productivityViewModel.uiState.collectAsStateWithLifecycle()
            val gymState by gymViewModel.uiState.collectAsStateWithLifecycle()
            val aiState by aiViewModel.uiState.collectAsStateWithLifecycle()
            val workState by workViewModel.uiState.collectAsStateWithLifecycle()
            val bioMode by appInstance.preferences.biometricLockMode.collectAsStateWithLifecycle()
            val deepLinkTxId by pendingEditTxId.collectAsStateWithLifecycle()
            val stravaCode by pendingStravaCode.collectAsStateWithLifecycle()
            val sharedImgUri by pendingSharedImageUri.collectAsStateWithLifecycle()
            val widgetAction by pendingWidgetAction.collectAsStateWithLifecycle()
            val aiDotEnabled by appInstance.preferences.aiDotEnabled.collectAsStateWithLifecycle()
            val dashboardWidgetsCfg by appInstance.preferences.dashboardWidgetsConfig.collectAsStateWithLifecycle()
            val aiNavDest by AiNavigationBus.pendingDestination.collectAsStateWithLifecycle()
            val openAiDotFlag by pendingOpenAiDot.collectAsStateWithLifecycle()
            var showAiDotSheet by remember { mutableStateOf(false) }

            LifeOsTheme(themePref = finState.themeMode) {
                var showStartupIntro by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                var showDashboardCustomizer by remember { mutableStateOf(false) }
                var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=Dashboard, 1=Keuangan, 2=VPN, 4=Olahraga
                var isWorkModeActive by rememberSaveable { mutableStateOf(false) }
                var isAiOsModeActive by rememberSaveable { mutableStateOf(false) }
                var financeSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Mutasi, 1 = Dompet & Budget
                var productivitySubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = To-Do, 1 = Notes
                var scheduleSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Kalender, 1 = Reminder & Bill Radar
                var showSettingsPage by rememberSaveable { mutableStateOf(false) }
                var showAiPage by rememberSaveable { mutableStateOf(false) }
                var showVpnPage by rememberSaveable {
                    mutableStateOf(intent?.getBooleanExtra(LifeOsVpnService.EXTRA_OPEN_QUANTUM_VPN, false) == true)
                }
                var showNfcPage by rememberSaveable { mutableStateOf(false) }
                val vpnRuntime by VpnStateHolder.state.collectAsStateWithLifecycle()
                var showScannerSheet by remember { mutableStateOf(false) }
                var isBiometricUnlocked by rememberSaveable {
                    mutableStateOf(com.personal.lifeos.vault.VaultSessionCache.isAppSessionValid(this@MainActivity))
                }
                var lastPausedAtMs by rememberSaveable { mutableLongStateOf(0L) }

                var showAddTxSheet by remember { mutableStateOf(false) }
                var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
                var editingWallet by remember { mutableStateOf<WalletEntity?>(null) }
                var showEditWeeklyLimit by remember { mutableStateOf(false) }
                var showEditMonthlyLimit by remember { mutableStateOf(false) }

                var showAddTodoSheet by remember { mutableStateOf(false) }
                var editingTodo by remember { mutableStateOf<TodoEntity?>(null) }

                var showAddNoteSheet by remember { mutableStateOf(false) }
                var editingNote by remember { mutableStateOf<NoteEntity?>(null) }

                var showAddCalendarSheet by remember { mutableStateOf(false) }

                var showAddReminderSheet by remember { mutableStateOf(false) }
                var editingReminder by remember { mutableStateOf<ReminderEntity?>(null) }

                val snackbarHostState = remember { SnackbarHostState() }

                BackHandler(enabled = showSettingsPage || showAiPage || showVpnPage || showNfcPage || selectedTab != 0) {
                    if (showSettingsPage || showAiPage || showVpnPage || showNfcPage) {
                        showSettingsPage = false
                        showAiPage = false
                        showVpnPage = false
                        showNfcPage = false
                    } else {
                        selectedTab = 0
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                var isNotifListenerActive by remember {
                    mutableStateOf(BankNotificationListenerService.isEnabled(this))
                }
                var isPostNotifGranted by remember { mutableStateOf(checkPostNotifGranted()) }
                var canScheduleExactAlarms by remember {
                    mutableStateOf(ReminderScheduler.canScheduleExact(this))
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_PAUSE) {
                            lastPausedAtMs = System.currentTimeMillis()
                            com.personal.lifeos.vault.VaultSessionCache.touchAppActivity()
                            LifeOsWidgetProvider.refreshAll(this@MainActivity)
                        } else if (event == Lifecycle.Event.ON_RESUME) {
                            val appRef = application as LifeOsApp
                            if (isBiometricUnlocked && !com.personal.lifeos.vault.VaultSessionCache.isAppSessionValid(this@MainActivity)) {
                                isBiometricUnlocked = false
                            } else if (!isBiometricUnlocked && com.personal.lifeos.vault.VaultSessionCache.isAppSessionValid(this@MainActivity)) {
                                isBiometricUnlocked = true
                            }
                            isNotifListenerActive = BankNotificationListenerService.isEnabled(this@MainActivity)
                            isPostNotifGranted = checkPostNotifGranted()
                            canScheduleExactAlarms = ReminderScheduler.canScheduleExact(this@MainActivity)
                            BankNotificationListenerService.rescanActiveNow(this@MainActivity)
                            productivityViewModel.refreshCalendarEvents()
                            LifeOsWidgetProvider.refreshAll(this@MainActivity)
                            if (appRef.preferences.supabaseConfigured.value && appRef.preferences.autoCloudSyncEnabled.value) {
                                appRef.appScope.launch {
                                    com.personal.lifeos.sync.SupabaseSyncManager.syncNow(appRef)
                                }
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(widgetAction) {
                    val act = widgetAction ?: return@LaunchedEffect
                    when (act) {
                        LifeOsWidgetProvider.ACTION_ADD_TX -> {
                            showSettingsPage = false
                            showAiPage = false
                            showVpnPage = false
                            showNfcPage = false
                            showAddTxSheet = true
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_AI -> {
                            showSettingsPage = false
                            showVpnPage = false
                            showNfcPage = false
                            isWorkModeActive = false
                            isAiOsModeActive = true
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_SCAN -> {
                            showSettingsPage = false
                            showAiPage = false
                            showVpnPage = false
                            showNfcPage = false
                            aiViewModel.clearScanState()
                            showScannerSheet = true
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_FINANCE -> {
                            showSettingsPage = false
                            showAiPage = false
                            showVpnPage = false
                            showNfcPage = false
                            selectedTab = 1
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_VPN -> {
                            showSettingsPage = false
                            showAiPage = false
                            showNfcPage = false
                            showVpnPage = true
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_NFC -> {
                            showSettingsPage = false
                            showAiPage = false
                            showVpnPage = false
                            showNfcPage = true
                        }
                        LifeOsWidgetProvider.ACTION_OPEN_GYM -> {
                            showSettingsPage = false
                            showAiPage = false
                            showVpnPage = false
                            showNfcPage = false
                            selectedTab = 4
                        }
                    }
                    pendingWidgetAction.value = null
                }

                LaunchedEffect(openAiDotFlag) {
                    if (openAiDotFlag) {
                        isWorkModeActive = false
                        isAiOsModeActive = true
                        pendingOpenAiDot.value = false
                    }
                }

                LaunchedEffect(aiNavDest) {
                    val dest = aiNavDest ?: return@LaunchedEffect
                    showAiDotSheet = false
                    val isScannerDest = dest in setOf("SCANNER", "SCANNER_ID_CARD", "SCANNER_BANK_CARD")
                    if (!isScannerDest) {
                        isAiOsModeActive = false
                    }
                    when (dest) {
                        "DASHBOARD" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false; showNfcPage = false
                            selectedTab = 0
                        }
                        "FINANCE" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false; showNfcPage = false
                            selectedTab = 1
                            financeSubTab = 0
                        }
                        "FINANCE_WALLETS" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false; showNfcPage = false
                            selectedTab = 1
                            financeSubTab = 1
                        }
                        "PRODUCTIVITY", "WORK_OS" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false; showNfcPage = false
                            isWorkModeActive = true
                        }
                        "GYM" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false; showNfcPage = false
                            selectedTab = 4
                        }
                        "QUANTUM_SHIELD" -> {
                            showSettingsPage = false; showAiPage = false; showNfcPage = false
                            showVpnPage = true
                        }
                        "NFC_READER" -> {
                            showSettingsPage = false; showAiPage = false; showVpnPage = false
                            showNfcPage = true
                        }
                        "SCANNER" -> {
                            aiViewModel.clearScanState()
                            aiViewModel.setScanMode(com.personal.lifeos.ai.ScanDocMode.AUTO_RECEIPT_HEALTH)
                            showScannerSheet = true
                        }
                        "SCANNER_ID_CARD" -> {
                            aiViewModel.clearScanState()
                            aiViewModel.setScanMode(com.personal.lifeos.ai.ScanDocMode.ID_CARD)
                            showScannerSheet = true
                        }
                        "SCANNER_BANK_CARD" -> {
                            aiViewModel.clearScanState()
                            aiViewModel.setScanMode(com.personal.lifeos.ai.ScanDocMode.BANK_CARD)
                            showScannerSheet = true
                        }
                        "SETTINGS" -> {
                            showAiPage = false; showVpnPage = false; showNfcPage = false
                            showSettingsPage = true
                        }
                        "VAULT", "DOMPET_ID" -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val p = appInstance.preferences
                                val initTab = if (dest == "DOMPET_ID") 1 else 0
                                startActivity(
                                    Intent(this@MainActivity, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, initTab)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, finState.themeMode.name)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p.getSupabaseUrl())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p.getSupabaseAnonKey())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p.getSupabaseEmail())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p.getSupabasePassword())
                                )
                            }
                        }
                    }
                    AiNavigationBus.consume()
                }

                if (bioMode == BiometricLockMode.FULL_APP && !isBiometricUnlocked) {
                    LaunchedEffect(Unit) {
                        BiometricGate.authenticate(
                            context = this@MainActivity,
                            onSuccess = {
                                com.personal.lifeos.vault.VaultSessionCache.markAppUnlocked()
                                isBiometricUnlocked = true
                            }
                        )
                    }
                    Scaffold { lockPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(lockPadding)
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("Life OS Terkunci", style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Verifikasi sidik jari Anda untuk membuka data pribadi.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onClick = {
                                    BiometricGate.authenticate(
                                        context = this@MainActivity,
                                        onSuccess = {
                                            com.personal.lifeos.vault.VaultSessionCache.markAppUnlocked()
                                            isBiometricUnlocked = true
                                        }
                                    )
                                }
                            ) {
                                Text("Buka dengan Sidik Jari")
                            }
                        }
                    }
                    return@LifeOsTheme
                }

                LaunchedEffect(deepLinkTxId, finState.allTransactions) {
                    val id = deepLinkTxId ?: return@LaunchedEffect
                    val match = finState.allTransactions.firstOrNull { it.id == id }
                    if (match != null) {
                        editingTx = match
                        pendingEditTxId.value = null
                    }
                }

                LaunchedEffect(stravaCode) {
                    val code = stravaCode ?: return@LaunchedEffect
                    selectedTab = 4
                    showSettingsPage = false
                    showAiPage = false
                    gymViewModel.handleStravaOAuthCode(code)
                    pendingStravaCode.value = null
                }

                LaunchedEffect(sharedImgUri) {
                    val uri = sharedImgUri ?: return@LaunchedEffect
                    showScannerSheet = true
                    aiViewModel.analyzeImageUri(this@MainActivity, uri)
                    pendingSharedImageUri.value = null
                }

                LaunchedEffect(finState.statusBannerMessage) {
                    val msg = finState.statusBannerMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    financeViewModel.clearMessage()
                }

                LaunchedEffect(prodState.feedbackMessage) {
                    val msg = prodState.feedbackMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    productivityViewModel.clearFeedback()
                }

                LaunchedEffect(gymState.feedbackMessage) {
                    val msg = gymState.feedbackMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    gymViewModel.clearFeedback()
                }

                val csvOpenLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) financeViewModel.prepareNotionCsvUri(this, uri)
                }

                val csvSaveLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("text/csv")
                ) { uri ->
                    if (uri != null) financeViewModel.exportBackupCsvUri(this, uri)
                }

                val postNotifPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    isPostNotifGranted = granted
                }

                val calendarPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    productivityViewModel.onCalendarPermissionChanged()
                }

                val launchVault: (Int) -> Unit = { initTab ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val p = appInstance.preferences
                        startActivity(
                            Intent(this@MainActivity, com.personal.lifeos.vault.VaultActivity::class.java)
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, initTab)
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, finState.themeMode.name)
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p.getSupabaseUrl())
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p.getSupabaseAnonKey())
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p.getSupabaseEmail())
                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p.getSupabasePassword())
                        )
                    }
                }

                // Intro Animasi Pembuka Saat Aplikasi Pertama Kali Dibuka dari HP
                if (showStartupIntro) {
                    var introVisible by remember { mutableStateOf(false) }
                    val scaleAnim by animateFloatAsState(
                        targetValue = if (introVisible) 1f else 0.88f,
                        animationSpec = tween(durationMillis = 520),
                        label = "introScale"
                    )
                    val alphaAnim by animateFloatAsState(
                        targetValue = if (introVisible) 1f else 0f,
                        animationSpec = tween(durationMillis = 520),
                        label = "introAlpha"
                    )
                    LaunchedEffect(Unit) {
                        introVisible = true
                        delay(1300L)
                        showStartupIntro = false
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { showStartupIntro = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp)
                                .scale(scaleAnim)
                                .alpha(alphaAnim),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.primary,
                                shadowElevation = 6.dp,
                                modifier = Modifier.size(76.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            Text(
                                text = "Life OS",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Keuangan · Vault · VPN · AI · Olahraga · Kerja",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    return@LifeOsTheme
                }

                if (isAiOsModeActive) {
                    AiOsShell(
                        aiState = aiState,
                        aiViewModel = aiViewModel,
                        onOpenScanner = {
                            aiViewModel.clearScanState()
                            showScannerSheet = true
                        },
                        onOpenScannerWithMode = { mode ->
                            aiViewModel.clearScanState()
                            aiViewModel.setScanMode(mode)
                            showScannerSheet = true
                        },
                        onExitAiOs = { isAiOsModeActive = false }
                    )
                } else if (isWorkModeActive) {
                    WorkOsShell(
                        workState = workState,
                        workViewModel = workViewModel,
                        prodState = prodState,
                        productivityViewModel = productivityViewModel,
                        wallets = finState.wallets,
                        hideBalances = finState.hideBalances,
                        workoutTemplates = gymState.templates,
                        workoutSessions = gymState.sessions,
                        wearableActivities = gymState.wearableActivities,
                        canScheduleExactAlarms = canScheduleExactAlarms,
                        onOpenExactAlarmSettings = ::openExactAlarmSettings,
                        onRequestCalendarPermissions = {
                            calendarPermLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_CALENDAR,
                                    Manifest.permission.WRITE_CALENDAR
                                )
                            )
                        },
                        onOpenAddCalendarEvent = {
                            if (GoogleCalendarBridge.hasWritePermission(this@MainActivity)) {
                                showAddCalendarSheet = true
                            } else {
                                calendarPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CALENDAR,
                                        Manifest.permission.WRITE_CALENDAR
                                    )
                                )
                            }
                        },
                        onOpenAddReminder = { showAddReminderSheet = true },
                        onEditReminder = { editingReminder = it },
                        onOpenAddTodo = { showAddTodoSheet = true },
                        onEditTodo = { editingTodo = it },
                        onOpenAddNote = { showAddNoteSheet = true },
                        onEditNote = { editingNote = it },
                        onExitWorkOs = { isWorkModeActive = false }
                    )
                } else Scaffold(
                    topBar = {
                        // Header Atas Kosong, Minimalis & Rapi
                        val isSubPage = showSettingsPage || showAiPage || showVpnPage || showNfcPage
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .statusBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSubPage) {
                                TextButton(
                                    onClick = {
                                        showSettingsPage = false
                                        showAiPage = false
                                        showVpnPage = false
                                        showNfcPage = false
                                    }
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            showSettingsPage -> "Pengaturan"
                                            showNfcPage -> "Tap NFC"
                                            else -> "Kembali"
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else if (selectedTab != 0) {
                                TextButton(onClick = { selectedTab = 0 }) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Dashboard", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Dashboard", style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                // Area atas benar-benar kosong & bersih saat di Dashboard utama
                                Spacer(Modifier.width(8.dp))
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!isSubPage && selectedTab == 0) {
                                    IconButton(onClick = { showDashboardCustomizer = true }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DashboardCustomize,
                                            contentDescription = "Kustomisasi Dashboard",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (!showSettingsPage) {
                                    IconButton(onClick = { showSettingsPage = true }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Tune,
                                            contentDescription = "Pengaturan Sistem",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        val showFab = !showSettingsPage &&
                            !showAiPage &&
                            !showVpnPage &&
                            !showNfcPage &&
                            (selectedTab == 0 || (selectedTab == 1 && financeSubTab == 0))
                        if (showFab) {
                            FloatingActionButton(
                                onClick = { showAddTxSheet = true },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Tambah Transaksi")
                            }
                        }
                    },
                    bottomBar = {
                        if (!showSettingsPage && !showAiPage && !showNfcPage) {
                            val isVpnSelected = showVpnPage || selectedTab == 2
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                NavigationBarItem(
                                    selected = !showVpnPage && selectedTab == 1,
                                    onClick = {
                                        showVpnPage = false
                                        selectedTab = if (selectedTab == 1) 0 else 1
                                    },
                                    icon = { Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                    label = { Text("Keuangan", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = { launchVault(0) },
                                    icon = { Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                    label = { Text("Vault", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false) }
                                )
                                NavigationBarItem(
                                    selected = isVpnSelected,
                                    onClick = {
                                        if (showVpnPage) {
                                            showVpnPage = false
                                            selectedTab = 0
                                        } else {
                                            selectedTab = if (selectedTab == 2) 0 else 2
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Shield,
                                            contentDescription = null,
                                            tint = if (vpnRuntime.isRunning) androidx.compose.ui.graphics.Color(0xFF059669)
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    },
                                    label = { Text("VPN", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = { isAiOsModeActive = true },
                                    icon = {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            shadowElevation = 3.dp,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AutoAwesome,
                                                    contentDescription = "Life OS AI",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    },
                                    label = { Text("AI", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false) }
                                )
                                NavigationBarItem(
                                    selected = !showVpnPage && selectedTab == 4,
                                    onClick = {
                                        showVpnPage = false
                                        selectedTab = if (selectedTab == 4) 0 else 4
                                    },
                                    icon = { Icon(Icons.Outlined.FitnessCenter, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                    label = { Text("Olahraga", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = { isWorkModeActive = true },
                                    icon = { Icon(Icons.Outlined.WorkOutline, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                    label = { Text("Kerja", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                        if (showSettingsPage) {
                            SettingsScreen(
                                state = finState,
                                isNotificationListenerActive = isNotifListenerActive,
                                isPostNotificationsGranted = isPostNotifGranted,
                                onOpenNotificationAccessSettings = ::openNotificationAccessSettings,
                                onRequestPostNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        postNotifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onSimulateAutoNotification = { financeViewModel.simulateBankNotification(this@MainActivity) },
                                onImportNotionCsvClick = { csvOpenLauncher.launch(arrayOf("*/*")) },
                                onExportBackupCsvClick = { csvSaveLauncher.launch("life_os_backup.csv") },
                                onRemoveDuplicateCsvClick = financeViewModel::removeDuplicateImportedTransactions,
                                onRecordSkipped = financeViewModel::recordSkippedNotification,
                                onDismissSkipped = financeViewModel::dismissSkippedNotification,
                                onClearAllSkipped = financeViewModel::clearSkippedNotifications,
                                hasGeminiKey = aiState.hasApiKey,
                                proactiveBriefingsEnabled = aiState.proactiveBriefingsEnabled,
                                onSaveGeminiKey = aiViewModel::setGeminiApiKey,
                                onToggleProactiveBriefings = aiViewModel::setProactiveBriefingsEnabled,
                                onThemeChange = financeViewModel::setThemeMode
                            )
                        } else if (showAiPage) {
                            AiAssistantScreen(
                                state = aiState,
                                onSendPrompt = aiViewModel::sendUserPrompt,
                                onOpenScanner = {
                                    aiViewModel.clearScanState()
                                    showScannerSheet = true
                                },
                                onOpenSettingsForKey = {
                                    showAiPage = false
                                    showSettingsPage = true
                                }
                            )
                        } else if (showVpnPage) {
                            QuantumVpnScreen()
                        } else if (showNfcPage) {
                            NfcCardScreen(
                                wallets = finState.wallets,
                                onUpdateWalletBalance = financeViewModel::setExactWalletBalance,
                                onCreateEmoneyWallet = { name, bal ->
                                    financeViewModel.addCustomWallet(name, "EWALLET", bal)
                                },
                                onRecordNfcTransaction = { walletId, amount, type, categoryId, merchant, note, exactChipBalance ->
                                    financeViewModel.recordNfcEmoneyTransaction(
                                        walletId = walletId,
                                        amount = amount,
                                        type = type,
                                        categoryId = categoryId,
                                        merchant = merchant,
                                        note = note,
                                        exactChipBalance = exactChipBalance
                                    )
                                    LifeOsWidgetProvider.refreshAll(this@MainActivity)
                                },
                                onSaveCardToVault = { label, number, expiry, notes ->
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        val p = appInstance.preferences
                                        startActivity(
                                            Intent(this@MainActivity, com.personal.lifeos.vault.VaultActivity::class.java)
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, finState.themeMode.name)
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p.getSupabaseUrl())
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p.getSupabaseAnonKey())
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p.getSupabaseEmail())
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p.getSupabasePassword())
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_CARD_LABEL, label)
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_CARD_NUMBER, number)
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_CARD_EXPIRY, expiry)
                                                .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_CARD_NOTES, notes)
                                        )
                                    }
                                }
                            )
                        } else {
                            when (selectedTab) {
                                0 -> OverviewScreen(
                                    state = finState,
                                    prodState = prodState,
                                    gymState = gymState,
                                    workState = workState,
                                    vpnState = vpnRuntime,
                                    workoutTemplates = gymState.templates,
                                    dashboardConfigRaw = dashboardWidgetsCfg,
                                    showCustomizerSheet = showDashboardCustomizer,
                                    onDismissCustomizerSheet = { showDashboardCustomizer = false },
                                    onOpenCustomizerSheet = { showDashboardCustomizer = true },
                                    onSaveDashboardConfig = appInstance.preferences::setDashboardWidgetsConfig,
                                    isNotificationListenerActive = isNotifListenerActive,
                                    onTogglePrivacy = financeViewModel::togglePrivacy,
                                    onOpenNotificationAccessSettings = ::openNotificationAccessSettings,
                                    onEditWeeklyLimit = { showEditWeeklyLimit = true },
                                    onEditMonthlyLimit = { showEditMonthlyLimit = true },
                                    onEditTransaction = { editingTx = it },
                                    onToggleTodo = productivityViewModel::toggleTodo,
                                    onOpenTodos = { isWorkModeActive = true },
                                    onOpenTomorrowCalendar = { tomorrowDate ->
                                        productivityViewModel.selectCalendarDate(tomorrowDate)
                                        isWorkModeActive = true
                                    },
                                    onOpenWallets = {
                                        selectedTab = 1
                                        financeSubTab = 1
                                    },
                                    onViewAllTransactions = {
                                        selectedTab = 1
                                        financeSubTab = 0
                                    },
                                    onOpenVault = { initTab -> launchVault(initTab) },
                                    onOpenVpn = { selectedTab = 2 },
                                    onOpenAi = { isAiOsModeActive = true },
                                    onOpenGym = { selectedTab = 4 },
                                    onOpenWork = { isWorkModeActive = true }
                                )
                                2 -> QuantumVpnScreen()
                                1 -> if (bioMode == BiometricLockMode.FINANCE_ONLY && !isBiometricUnlocked) {
                                    LaunchedEffect(Unit) {
                                        BiometricGate.authenticate(
                                            context = this@MainActivity,
                                            title = "Buka Tab Keuangan",
                                            onSuccess = { isBiometricUnlocked = true }
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text("Tab Keuangan Terkunci", style = MaterialTheme.typography.titleLarge)
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "Gunakan sidik jari untuk melihat mutasi dan saldo 9 dompet Anda.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(16.dp))
                                        Button(
                                            onClick = {
                                                BiometricGate.authenticate(
                                                    context = this@MainActivity,
                                                    title = "Buka Tab Keuangan",
                                                    onSuccess = { isBiometricUnlocked = true }
                                                )
                                            }
                                        ) {
                                            Text("Verifikasi Sidik Jari")
                                        }
                                    }
                                } else Column(modifier = Modifier.fillMaxSize()) {
                                    SingleChoiceSegmentedButtonRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        SegmentedButton(
                                            selected = financeSubTab == 0,
                                            onClick = { financeSubTab = 0 },
                                            shape = SegmentedButtonDefaults.itemShape(0, 3)
                                        ) { Text("Mutasi") }
                                        SegmentedButton(
                                            selected = financeSubTab == 1,
                                            onClick = { financeSubTab = 1 },
                                            shape = SegmentedButtonDefaults.itemShape(1, 3)
                                        ) { Text("Dompet") }
                                        SegmentedButton(
                                            selected = financeSubTab == 2,
                                            onClick = { financeSubTab = 2 },
                                            shape = SegmentedButtonDefaults.itemShape(2, 3)
                                        ) { Text("Analitik") }
                                    }
                                    when (financeSubTab) {
                                        0 -> LedgerScreen(
                                            state = finState,
                                            onSearchChange = financeViewModel::setSearchQuery,
                                            onTypeFilterChange = financeViewModel::setTypeFilter,
                                            onWalletFilterChange = financeViewModel::setWalletFilter,
                                            onCategoryFilterChange = financeViewModel::setCategoryFilter,
                                            onEditTransaction = { editingTx = it },
                                            onConfirmPending = financeViewModel::confirmPendingTransaction,
                                            onConfirmPendingAsTransfer = financeViewModel::confirmPendingAsInternalTransfer,
                                            onDismissPending = financeViewModel::dismissSkippedNotification,
                                            onOpenAiFinanceAnalysis = { financeSubTab = 2 }
                                        )
                                        1 -> WalletsBudgetScreen(
                                            state = finState,
                                            onEditWalletBalance = { editingWallet = it },
                                            onAddCustomWallet = financeViewModel::addCustomWallet,
                                            onUpdateCategoryBudget = financeViewModel::updateCategoryBudget,
                                            onUpdateSavingsTarget = financeViewModel::setSavingsTarget,
                                            onSettleReceivable = financeViewModel::settleReceivable,
                                            onDeleteReceivable = financeViewModel::deleteReceivable,
                                            onSaveSavingGoal = financeViewModel::saveSavingGoal,
                                            onDeleteSavingGoal = financeViewModel::deleteSavingGoal,
                                            onOpenNfcCardReader = { showNfcPage = true }
                                        )
                                        else -> FinanceAnalyticsScreen(
                                            state = finState,
                                            onEditTransaction = { editingTx = it }
                                        )
                                    }
                                }
                                4 -> GymScreen(
                                    state = gymState,
                                    viewModel = gymViewModel,
                                    onOpenHuaweiHealthScanner = {
                                        aiViewModel.clearScanState()
                                        showScannerSheet = true
                                    }
                                )
                            }
                        }
                    }
                }

                // Modal Sheets & Dialogs
                if (showScannerSheet) {
                    SmartScannerSheet(
                        aiState = aiState,
                        wallets = finState.wallets,
                        categories = finState.categories,
                        onDismiss = {
                            showScannerSheet = false
                            aiViewModel.clearScanState()
                        },
                        onSelectScanMode = aiViewModel::setScanMode,
                        onAnalyzeUri = { uri, mode ->
                            aiViewModel.analyzeImageUri(this@MainActivity, uri, mode)
                        },
                        onRetryWithCloudVision = {
                            aiViewModel.retryLastScanWithCloudVision(this@MainActivity)
                        },
                        onSaveReceipt = { merchant, total, walletId, catId, note, items, sendToQueue ->
                            aiViewModel.confirmSaveScannedReceipt(
                                merchant = merchant,
                                totalAmount = total,
                                walletId = walletId,
                                categoryId = catId,
                                note = note,
                                items = items,
                                sendToPendingQueue = sendToQueue
                            )
                            if (sendToQueue) {
                                android.widget.Toast.makeText(
                                    this@MainActivity,
                                    "Hasil scan struk masuk ke Antrean Konfirmasi Keuangan.",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onSaveHuaweiWorkout = aiViewModel::confirmSaveScannedHuaweiWorkout,
                        onSaveHuaweiDashboard = aiViewModel::confirmSaveScannedHuaweiDashboard,
                        onSaveIdCardToVault = { tplCode, title, issuer, validUntil, claims, photoPath ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val p = appInstance.preferences
                                startActivity(
                                    Intent(this@MainActivity, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 1)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, finState.themeMode.name)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p.getSupabaseUrl())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p.getSupabaseAnonKey())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p.getSupabaseEmail())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p.getSupabasePassword())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_TEMPLATE, tplCode)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_TITLE, title)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_ISSUER, issuer)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_VALID_UNTIL, validUntil)
                                        .putExtra(
                                            com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_CLAIMS_JSON,
                                            com.personal.lifeos.ai.HybridDocumentOcrEngine.encodeClaimsToJson(claims)
                                        )
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_PHOTO_PATH, photoPath)
                                )
                            }
                            aiViewModel.clearScanState()
                        },
                        onSaveBankCardToVault = { bankName, network, cardNumber, expiry, holderName, createWallet ->
                            if (createWallet) {
                                aiViewModel.ensureFinanceWalletForScannedBankCard(bankName, network)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val p = appInstance.preferences
                                val atmClaims = listOf(
                                    "no_kartu" to cardNumber,
                                    "nama_bank" to bankName,
                                    "jaringan" to network,
                                    "berlaku" to expiry,
                                    "nama_pemegang" to holderName
                                )
                                startActivity(
                                    Intent(this@MainActivity, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 1)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, finState.themeMode.name)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p.getSupabaseUrl())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p.getSupabaseAnonKey())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p.getSupabaseEmail())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p.getSupabasePassword())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_TEMPLATE, "KARTU_ATM")
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_TITLE, "$bankName ($network)")
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_ISSUER, bankName)
                                        .putExtra(
                                            com.personal.lifeos.vault.VaultActivity.EXTRA_PREFILL_VC_CLAIMS_JSON,
                                            com.personal.lifeos.ai.HybridDocumentOcrEngine.encodeClaimsToJson(atmClaims)
                                        )
                                )
                            }
                            aiViewModel.clearScanState()
                        }
                    )
                }

                if (showAddTxSheet || editingTx != null) {
                    TransactionEditorSheet(
                        existing = editingTx,
                        wallets = finState.wallets,
                        categories = finState.categories,
                        onDismiss = {
                            showAddTxSheet = false
                            editingTx = null
                        },
                        onSaveNew = financeViewModel::saveNewTransaction,
                        onUpdateExisting = financeViewModel::updateExistingTransaction,
                        onDeleteExisting = financeViewModel::deleteTransaction,
                        loadReceiptItems = financeViewModel::getReceiptItemsForTransaction
                    )
                }

                if (showAddTodoSheet || editingTodo != null) {
                    TodoEditorSheet(
                        existing = editingTodo,
                        availableProjects = prodState.availableProjects,
                        onDismiss = {
                            showAddTodoSheet = false
                            editingTodo = null
                        },
                        onSave = productivityViewModel::saveTodo,
                        onDelete = productivityViewModel::deleteTodo
                    )
                }

                if (showAddNoteSheet || editingNote != null) {
                    NoteEditorSheet(
                        existing = editingNote,
                        onDismiss = {
                            showAddNoteSheet = false
                            editingNote = null
                        },
                        onSave = productivityViewModel::saveNote,
                        onDelete = productivityViewModel::deleteNote
                    )
                }

                if (showAddCalendarSheet) {
                    CalendarEventCreatorSheet(
                        initialDate = prodState.selectedDate,
                        writableCalendars = prodState.writableCalendars,
                        onDismiss = { showAddCalendarSheet = false },
                        onCreateEvent = productivityViewModel::createGoogleCalendarEvent
                    )
                }

                if (showAddReminderSheet || editingReminder != null) {
                    ReminderEditorSheet(
                        existing = editingReminder,
                        wallets = finState.wallets,
                        onDismiss = {
                            showAddReminderSheet = false
                            editingReminder = null
                        },
                        onSave = productivityViewModel::saveReminder,
                        onDelete = productivityViewModel::deleteReminder
                    )
                }

                editingWallet?.let { w ->
                    NumberEditDialog(
                        title = "Atur Saldo ${w.name}",
                        initialValue = w.balance,
                        allowNegative = true,
                        onDismiss = { editingWallet = null },
                        onConfirm = { newBal ->
                            financeViewModel.setExactWalletBalance(w.id, newBal)
                            editingWallet = null
                        }
                    )
                }

                if (showEditWeeklyLimit) {
                    NumberEditDialog(
                        title = "Target Pengeluaran Mingguan",
                        initialValue = finState.weeklyExpenseLimit,
                        onDismiss = { showEditWeeklyLimit = false },
                        onConfirm = { newLimit ->
                            financeViewModel.setWeeklyExpenseLimit(newLimit)
                            showEditWeeklyLimit = false
                        }
                    )
                }

                if (showEditMonthlyLimit) {
                    NumberEditDialog(
                        title = "Target Pengeluaran Bulanan",
                        initialValue = finState.monthlyExpenseLimit,
                        onDismiss = { showEditMonthlyLimit = false },
                        onConfirm = { newLimit ->
                            financeViewModel.setMonthlyExpenseLimit(newLimit)
                            showEditMonthlyLimit = false
                        }
                    )
                }

                finState.pendingCsvPreview?.let { preview ->
                    var defaultWalletId by remember {
                        mutableStateOf(finState.wallets.firstOrNull { it.id == "cash" }?.id ?: finState.wallets.first().id)
                    }
                    var affectBalances by remember { mutableStateOf(false) }

                    AlertDialog(
                        onDismissRequest = financeViewModel::dismissCsvPreview,
                        title = { Text("Konfirmasi Import CSV") },
                        text = {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Ditemukan ${preview.validRowCount} transaksi (Total: ${Formatters.rupiah(preview.totalAmount)}).",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = "Dompet untuk baris yang kolom Metode-nya kosong:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    finState.wallets.forEach { w ->
                                        FilterChip(
                                            selected = defaultWalletId == w.id,
                                            onClick = { defaultWalletId = w.id },
                                            label = { Text(w.name) }
                                        )
                                    }
                                }
                                Row {
                                    Checkbox(
                                        checked = affectBalances,
                                        onCheckedChange = { affectBalances = it }
                                    )
                                    Text(
                                        text = "Ubah/potong saldo dompet saat ini (matikan jika ini histori masa lalu)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(top = 10.dp)
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = { financeViewModel.confirmNotionCsvImport(defaultWalletId, affectBalances) }
                            ) { Text("Impor Sekarang") }
                        },
                        dismissButton = {
                            TextButton(onClick = financeViewModel::dismissCsvPreview) { Text("Batal") }
                        }
                    )
                }

                // Floating AI Dot dinonaktifkan sesuai pilihan pengguna (diganti tombol AI OS Tengah Bawah)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(AutoFinanceNotifier.EXTRA_EDIT_TX_ID)?.let {
            pendingEditTxId.value = it
        }
        intent.getStringExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION)?.let {
            pendingWidgetAction.value = it
        }
        if (intent.getBooleanExtra(AiFloatingOverlayService.EXTRA_OPEN_AI_DOT, false)) {
            pendingOpenAiDot.value = true
        }
        StravaSyncManager.extractCodeFromCallbackUri(intent.data)?.let {
            pendingStravaCode.value = it
        }
        extractSharedImageUri(intent)?.let {
            pendingSharedImageUri.value = it
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type?.startsWith("image/") != true) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun openNotificationAccessSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun checkPostNotifGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
