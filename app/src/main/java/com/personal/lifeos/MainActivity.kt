package com.personal.lifeos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.notification.AutoFinanceNotifier
import com.personal.lifeos.notification.BankNotificationListenerService
import com.personal.lifeos.ui.FinanceViewModel
import com.personal.lifeos.ui.components.TransactionEditorSheet
import com.personal.lifeos.ui.screens.LedgerScreen
import com.personal.lifeos.ui.screens.NumberEditDialog
import com.personal.lifeos.ui.screens.OverviewScreen
import com.personal.lifeos.ui.screens.SettingsScreen
import com.personal.lifeos.ui.screens.WalletsBudgetScreen
import com.personal.lifeos.ui.theme.LifeOsTheme
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val viewModel: FinanceViewModel by viewModels {
        FinanceViewModel.Factory(application as LifeOsApp)
    }

    private val pendingEditTxId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intent?.getStringExtra(AutoFinanceNotifier.EXTRA_EDIT_TX_ID)?.let {
            pendingEditTxId.value = it
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val deepLinkTxId by pendingEditTxId.collectAsStateWithLifecycle()

            LifeOsTheme(themePref = state.themeMode) {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var showAddSheet by remember { mutableStateOf(false) }
                var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
                var editingWallet by remember { mutableStateOf<WalletEntity?>(null) }

                val snackbarHostState = remember { SnackbarHostState() }

                // Refresh permission statuses every time user returns from Android Settings
                val lifecycleOwner = LocalLifecycleOwner.current
                var isNotifListenerActive by remember {
                    mutableStateOf(BankNotificationListenerService.isEnabled(this))
                }
                var isPostNotifGranted by remember {
                    mutableStateOf(checkPostNotifGranted())
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            isNotifListenerActive = BankNotificationListenerService.isEnabled(this@MainActivity)
                            isPostNotifGranted = checkPostNotifGranted()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                // Open TransactionEditorSheet if user tapped an Auto-Finance notification
                LaunchedEffect(deepLinkTxId, state.allTransactions) {
                    val id = deepLinkTxId ?: return@LaunchedEffect
                    val match = state.allTransactions.firstOrNull { it.id == id }
                    if (match != null) {
                        editingTx = match
                        pendingEditTxId.value = null
                    }
                }

                LaunchedEffect(state.statusBannerMessage) {
                    val msg = state.statusBannerMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    viewModel.clearMessage()
                }

                val csvOpenLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.prepareNotionCsvUri(this, uri)
                }

                val csvSaveLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("text/csv")
                ) { uri ->
                    if (uri != null) viewModel.exportBackupCsvUri(this, uri)
                }

                val postNotifPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    isPostNotifGranted = granted
                }

                val tabTitles = listOf("Ringkasan", "Mutasi", "Dompet & Budget", "Sistem")

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = tabTitles[selectedTab],
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        if (selectedTab == 0 || selectedTab == 1) {
                            FloatingActionButton(
                                onClick = { showAddSheet = true },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Catat Transaksi")
                            }
                        }
                    },
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Outlined.Dashboard, contentDescription = null) },
                                label = { Text("Ringkasan") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Outlined.ReceiptLong, contentDescription = null) },
                                label = { Text("Mutasi") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null) },
                                label = { Text("Dompet") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                icon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                                label = { Text("Sistem") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedTab) {
                            0 -> OverviewScreen(
                                state = state,
                                isNotificationListenerActive = isNotifListenerActive,
                                onTogglePrivacy = viewModel::togglePrivacy,
                                onOpenNotificationAccessSettings = ::openNotificationAccessSettings,
                                onEditWalletBalance = { editingWallet = it },
                                onEditTransaction = { editingTx = it },
                                onViewAllTransactions = { selectedTab = 1 }
                            )
                            1 -> LedgerScreen(
                                state = state,
                                onSearchChange = viewModel::setSearchQuery,
                                onTypeFilterChange = viewModel::setTypeFilter,
                                onWalletFilterChange = viewModel::setWalletFilter,
                                onEditTransaction = { editingTx = it }
                            )
                            2 -> WalletsBudgetScreen(
                                state = state,
                                onEditWalletBalance = { editingWallet = it },
                                onAddCustomWallet = viewModel::addCustomWallet,
                                onUpdateCategoryBudget = viewModel::updateCategoryBudget,
                                onUpdateSavingsTarget = viewModel::setSavingsTarget
                            )
                            3 -> SettingsScreen(
                                state = state,
                                isNotificationListenerActive = isNotifListenerActive,
                                isPostNotificationsGranted = isPostNotifGranted,
                                onOpenNotificationAccessSettings = ::openNotificationAccessSettings,
                                onRequestPostNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        postNotifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onSimulateAutoNotification = { viewModel.simulateBankNotification(this@MainActivity) },
                                onImportNotionCsvClick = { csvOpenLauncher.launch(arrayOf("*/*")) },
                                onExportBackupCsvClick = { csvSaveLauncher.launch("life_os_backup.csv") },
                                onThemeChange = viewModel::setThemeMode
                            )
                        }
                    }
                }

                if (showAddSheet || editingTx != null) {
                    TransactionEditorSheet(
                        existing = editingTx,
                        wallets = state.wallets,
                        categories = state.categories,
                        onDismiss = {
                            showAddSheet = false
                            editingTx = null
                        },
                        onSaveNew = viewModel::saveNewTransaction,
                        onUpdateExisting = viewModel::updateExistingTransaction,
                        onDeleteExisting = viewModel::deleteTransaction
                    )
                }

                editingWallet?.let { w ->
                    NumberEditDialog(
                        title = "Atur Saldo ${w.name}",
                        initialValue = w.balance,
                        allowNegative = true,
                        onDismiss = { editingWallet = null },
                        onConfirm = { newBal ->
                            viewModel.setExactWalletBalance(w.id, newBal)
                            editingWallet = null
                        }
                    )
                }

                state.pendingCsvPreview?.let { preview ->
                    var defaultWalletId by remember {
                        mutableStateOf(state.wallets.firstOrNull { it.id == "cash" }?.id ?: state.wallets.first().id)
                    }
                    var affectBalances by remember { mutableStateOf(false) }

                    AlertDialog(
                        onDismissRequest = viewModel::dismissCsvPreview,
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
                                    state.wallets.forEach { w ->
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
                                onClick = { viewModel.confirmNotionCsvImport(defaultWalletId, affectBalances) }
                            ) { Text("Impor Sekarang") }
                        },
                        dismissButton = {
                            TextButton(onClick = viewModel::dismissCsvPreview) { Text("Batal") }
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
    }

    private fun openNotificationAccessSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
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
