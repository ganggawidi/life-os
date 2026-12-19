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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.notification.AutoFinanceNotifier
import com.personal.lifeos.notification.BankNotificationListenerService
import com.personal.lifeos.reminder.ReminderScheduler
import com.personal.lifeos.ui.AiAssistantViewModel
import com.personal.lifeos.ui.FinanceViewModel
import com.personal.lifeos.ui.GymViewModel
import com.personal.lifeos.ui.ProductivityViewModel
import com.personal.lifeos.ui.components.SmartScannerSheet
import com.personal.lifeos.ui.components.TransactionEditorSheet
import com.personal.lifeos.ui.screens.AiAssistantScreen
import com.personal.lifeos.ui.screens.CalendarEventCreatorSheet
import com.personal.lifeos.ui.screens.CalendarScreen
import com.personal.lifeos.ui.screens.GymScreen
import com.personal.lifeos.ui.screens.LedgerScreen
import com.personal.lifeos.ui.screens.NumberEditDialog
import com.personal.lifeos.ui.screens.OverviewScreen
import com.personal.lifeos.ui.screens.ReminderEditorSheet
import com.personal.lifeos.ui.screens.ReminderScreen
import com.personal.lifeos.ui.screens.SettingsScreen
import com.personal.lifeos.ui.screens.TodoEditorSheet
import com.personal.lifeos.ui.screens.TodoScreen
import com.personal.lifeos.ui.screens.WalletsBudgetScreen
import com.personal.lifeos.ui.theme.LifeOsTheme
import com.personal.lifeos.ui.util.Formatters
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

    private val pendingEditTxId = MutableStateFlow<String?>(null)
    private val pendingStravaCode = MutableStateFlow<String?>(null)
    private val pendingSharedImageUri = MutableStateFlow<Uri?>(null)

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intent?.getStringExtra(AutoFinanceNotifier.EXTRA_EDIT_TX_ID)?.let {
            pendingEditTxId.value = it
        }
        StravaSyncManager.extractCodeFromCallbackUri(intent?.data)?.let {
            pendingStravaCode.value = it
        }
        extractSharedImageUri(intent)?.let {
            pendingSharedImageUri.value = it
        }

        setContent {
            val finState by financeViewModel.uiState.collectAsStateWithLifecycle()
            val prodState by productivityViewModel.uiState.collectAsStateWithLifecycle()
            val gymState by gymViewModel.uiState.collectAsStateWithLifecycle()
            val aiState by aiViewModel.uiState.collectAsStateWithLifecycle()
            val deepLinkTxId by pendingEditTxId.collectAsStateWithLifecycle()
            val stravaCode by pendingStravaCode.collectAsStateWithLifecycle()
            val sharedImgUri by pendingSharedImageUri.collectAsStateWithLifecycle()

            LifeOsTheme(themePref = finState.themeMode) {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var financeSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Mutasi, 1 = Dompet & Budget
                var scheduleSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Kalender, 1 = Reminder & Bill Radar
                var showSettingsPage by rememberSaveable { mutableStateOf(false) }
                var showAiPage by rememberSaveable { mutableStateOf(false) }
                var showScannerSheet by remember { mutableStateOf(false) }

                var showAddTxSheet by remember { mutableStateOf(false) }
                var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
                var editingWallet by remember { mutableStateOf<WalletEntity?>(null) }
                var showEditWeeklyLimit by remember { mutableStateOf(false) }
                var showEditMonthlyLimit by remember { mutableStateOf(false) }

                var showAddTodoSheet by remember { mutableStateOf(false) }
                var editingTodo by remember { mutableStateOf<TodoEntity?>(null) }

                var showAddCalendarSheet by remember { mutableStateOf(false) }

                var showAddReminderSheet by remember { mutableStateOf(false) }
                var editingReminder by remember { mutableStateOf<ReminderEntity?>(null) }

                val snackbarHostState = remember { SnackbarHostState() }

                BackHandler(enabled = showSettingsPage || showAiPage) {
                    showSettingsPage = false
                    showAiPage = false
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
                        if (event == Lifecycle.Event.ON_RESUME) {
                            isNotifListenerActive = BankNotificationListenerService.isEnabled(this@MainActivity)
                            isPostNotifGranted = checkPostNotifGranted()
                            canScheduleExactAlarms = ReminderScheduler.canScheduleExact(this@MainActivity)
                            BankNotificationListenerService.rescanActiveNow(this@MainActivity)
                            productivityViewModel.refreshCalendarEvents()
                            val appRef = application as LifeOsApp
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

                val tabTitles = listOf("Ringkasan", "Keuangan", "To-Do", "Jadwal", "Gym Goals")

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = when {
                                        showSettingsPage -> "Sistem & Pembaruan"
                                        showAiPage -> "Personal AI"
                                        else -> tabTitles[selectedTab]
                                    },
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            navigationIcon = {
                                if (showSettingsPage || showAiPage) {
                                    IconButton(
                                        onClick = {
                                            showSettingsPage = false
                                            showAiPage = false
                                        }
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                                    }
                                }
                            },
                            actions = {
                                if (showAiPage) {
                                    IconButton(onClick = aiViewModel::clearChat) {
                                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "Bersihkan Chat")
                                    }
                                } else if (!showSettingsPage) {
                                    IconButton(
                                        onClick = {
                                            aiViewModel.clearScanState()
                                            showScannerSheet = true
                                        }
                                    ) {
                                        Icon(Icons.Outlined.DocumentScanner, contentDescription = "Scan Struk / Huawei Health")
                                    }
                                    IconButton(onClick = { showAiPage = true }) {
                                        Icon(Icons.Outlined.Forum, contentDescription = "Personal AI")
                                    }
                                    IconButton(onClick = { showSettingsPage = true }) {
                                        Icon(Icons.Outlined.Tune, contentDescription = "Sistem & Update")
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        val showFab = !showSettingsPage &&
                            !showAiPage &&
                            !(selectedTab == 1 && financeSubTab == 1) &&
                            selectedTab != 4
                        if (showFab) {
                            FloatingActionButton(
                                onClick = {
                                    when (selectedTab) {
                                        0, 1 -> showAddTxSheet = true
                                        2 -> showAddTodoSheet = true
                                        3 -> {
                                            if (scheduleSubTab == 0) {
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
                                            } else {
                                                showAddReminderSheet = true
                                            }
                                        }
                                    }
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Tambah")
                            }
                        }
                    },
                    bottomBar = {
                        if (!showSettingsPage && !showAiPage) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Outlined.Dashboard, contentDescription = null) },
                                    label = { Text("Ringkas") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null) },
                                    label = { Text("Keuangan") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = { Icon(Icons.Outlined.CheckBox, contentDescription = null) },
                                    label = { Text("To-Do") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 3,
                                    onClick = { selectedTab = 3 },
                                    icon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
                                    label = { Text("Jadwal") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 4,
                                    onClick = { selectedTab = 4 },
                                    icon = { Icon(Icons.Outlined.FitnessCenter, contentDescription = null) },
                                    label = { Text("Gym") }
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
                        } else {
                            when (selectedTab) {
                                0 -> OverviewScreen(
                                    state = finState,
                                    prodState = prodState,
                                    workoutTemplates = gymState.templates,
                                    isNotificationListenerActive = isNotifListenerActive,
                                    onTogglePrivacy = financeViewModel::togglePrivacy,
                                    onOpenNotificationAccessSettings = ::openNotificationAccessSettings,
                                    onEditWeeklyLimit = { showEditWeeklyLimit = true },
                                    onEditMonthlyLimit = { showEditMonthlyLimit = true },
                                    onEditTransaction = { editingTx = it },
                                    onToggleTodo = productivityViewModel::toggleTodo,
                                    onOpenTodos = { selectedTab = 2 },
                                    onOpenTomorrowCalendar = { tomorrowDate ->
                                        productivityViewModel.selectCalendarDate(tomorrowDate)
                                        selectedTab = 3
                                        scheduleSubTab = 0
                                    },
                                    onOpenWallets = {
                                        selectedTab = 1
                                        financeSubTab = 1
                                    },
                                    onViewAllTransactions = {
                                        selectedTab = 1
                                        financeSubTab = 0
                                    }
                                )
                                1 -> Column(modifier = Modifier.fillMaxSize()) {
                                    SingleChoiceSegmentedButtonRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        SegmentedButton(
                                            selected = financeSubTab == 0,
                                            onClick = { financeSubTab = 0 },
                                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                                        ) { Text("Mutasi") }
                                        SegmentedButton(
                                            selected = financeSubTab == 1,
                                            onClick = { financeSubTab = 1 },
                                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                                        ) { Text("Dompet & Budget") }
                                    }
                                    if (financeSubTab == 0) {
                                        LedgerScreen(
                                            state = finState,
                                            onSearchChange = financeViewModel::setSearchQuery,
                                            onTypeFilterChange = financeViewModel::setTypeFilter,
                                            onWalletFilterChange = financeViewModel::setWalletFilter,
                                            onEditTransaction = { editingTx = it }
                                        )
                                    } else {
                                        WalletsBudgetScreen(
                                            state = finState,
                                            onEditWalletBalance = { editingWallet = it },
                                            onAddCustomWallet = financeViewModel::addCustomWallet,
                                            onUpdateCategoryBudget = financeViewModel::updateCategoryBudget,
                                            onUpdateSavingsTarget = financeViewModel::setSavingsTarget
                                        )
                                    }
                                }
                                2 -> TodoScreen(
                                    state = prodState,
                                    onSelectSection = productivityViewModel::setTodoSection,
                                    onSelectProject = productivityViewModel::setSelectedProject,
                                    onToggleTodo = productivityViewModel::toggleTodo,
                                    onToggleSubtask = productivityViewModel::toggleSubtask,
                                    onEditTodo = { editingTodo = it }
                                )
                                3 -> Column(modifier = Modifier.fillMaxSize()) {
                                    SingleChoiceSegmentedButtonRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        SegmentedButton(
                                            selected = scheduleSubTab == 0,
                                            onClick = { scheduleSubTab = 0 },
                                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                                        ) { Text("Kalender") }
                                        SegmentedButton(
                                            selected = scheduleSubTab == 1,
                                            onClick = { scheduleSubTab = 1 },
                                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                                        ) { Text("Reminder & Tagihan") }
                                    }
                                    if (scheduleSubTab == 0) {
                                        CalendarScreen(
                                            state = prodState,
                                            workoutTemplates = gymState.templates,
                                            workoutSessions = gymState.sessions,
                                            wearableActivities = gymState.wearableActivities,
                                            hideBalances = finState.hideBalances,
                                            onRequestCalendarPermissions = {
                                                calendarPermLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.READ_CALENDAR,
                                                        Manifest.permission.WRITE_CALENDAR
                                                    )
                                                )
                                            },
                                            onPrevMonth = { productivityViewModel.changeCalendarMonth(-1) },
                                            onNextMonth = { productivityViewModel.changeCalendarMonth(1) },
                                            onSelectDate = productivityViewModel::selectCalendarDate,
                                            onToggleTodo = productivityViewModel::toggleTodo,
                                            onCompleteReminder = { productivityViewModel.completeReminder(it.id) },
                                            onOpenGymTab = { selectedTab = 4 },
                                            onDeleteCalendarEvent = productivityViewModel::deleteGoogleCalendarEvent
                                        )
                                    } else {
                                        ReminderScreen(
                                            state = prodState,
                                            wallets = finState.wallets,
                                            hideBalances = finState.hideBalances,
                                            canScheduleExactAlarms = canScheduleExactAlarms,
                                            onOpenExactAlarmSettings = ::openExactAlarmSettings,
                                            onCompleteReminder = { productivityViewModel.completeReminder(it.id) },
                                            onSnooze30m = { productivityViewModel.snoozeReminder(it.id, 30) },
                                            onPayBill = { rem ->
                                                val fallback = finState.wallets.firstOrNull()?.id ?: "brimo"
                                                productivityViewModel.payBillAndAdvance(rem, fallback)
                                            },
                                            onEditReminder = { editingReminder = it }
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
                        onAnalyzeUri = { uri -> aiViewModel.analyzeImageUri(this@MainActivity, uri) },
                        onSaveReceipt = aiViewModel::confirmSaveScannedReceipt,
                        onSaveHuaweiWorkout = aiViewModel::confirmSaveScannedHuaweiWorkout,
                        onSaveHuaweiDashboard = aiViewModel::confirmSaveScannedHuaweiDashboard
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
                        onDeleteExisting = financeViewModel::deleteTransaction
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
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(AutoFinanceNotifier.EXTRA_EDIT_TX_ID)?.let {
            pendingEditTxId.value = it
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
