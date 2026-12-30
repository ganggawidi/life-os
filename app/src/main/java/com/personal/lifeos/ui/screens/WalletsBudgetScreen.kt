package com.personal.lifeos.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.ReceivableEntity
import com.personal.lifeos.data.local.SavingGoalEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.notification.BankEmailImapSync
import com.personal.lifeos.notification.TransactionDeduplicator
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun WalletsBudgetScreen(
    state: FinanceUiState,
    onEditWalletBalance: (WalletEntity) -> Unit,
    onAddCustomWallet: (name: String, type: String, initialBalance: Long) -> Unit,
    onUpdateCategoryBudget: (CategoryEntity, Long) -> Unit,
    onUpdateSavingsTarget: (Long) -> Unit,
    onSettleReceivable: (receivableId: String, receivingWalletId: String) -> Unit = { _, _ -> },
    onDeleteReceivable: (receivableId: String) -> Unit = {},
    onSaveSavingGoal: (existingId: String?, title: String, targetAmount: Long, allocatedAmount: Long, walletId: String) -> Unit = { _, _, _, _, _ -> },
    onDeleteSavingGoal: (String) -> Unit = {},
    onOpenNfcCardReader: () -> Unit = {}
) {
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var showAddWallet by remember { mutableStateOf(false) }
    var showEditSavings by remember { mutableStateOf(false) }
    var settlingReceivable by remember { mutableStateOf<ReceivableEntity?>(null) }
    var showSavingGoalDialog by remember { mutableStateOf(false) }
    var editingSavingGoal by remember { mutableStateOf<SavingGoalEntity?>(null) }
    var showImapSetupDialog by remember { mutableStateOf(false) }
    var showWalletSettingsSheet by remember { mutableStateOf(false) }
    var selectedPocketDetail by remember { mutableStateOf<WalletEntity?>(null) }
    var isSyncingEmail by remember { mutableStateOf(false) }
    val allVaultCards by com.personal.lifeos.vault.VaultOcrBridge.cardPreviewsFlow.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as? LifeOsApp
    val notifDetectOn by (app?.preferences?.autoNotifFinanceEnabled?.collectAsState() ?: remember { mutableStateOf(true) })
    val emailDetectOn by (app?.preferences?.autoEmailFinanceEnabled?.collectAsState() ?: remember { mutableStateOf(false) })
    val confirmQueueOn by (app?.preferences?.confirmAutoFinanceQueueEnabled?.collectAsState() ?: remember { mutableStateOf(true) })
    val imapConfigured by (app?.preferences?.emailImapConfigured?.collectAsState() ?: remember { mutableStateOf(false) })
    val lastEmailSummary by (app?.preferences?.lastEmailSyncSummary?.collectAsState() ?: remember { mutableStateOf("") })
    val redundantBlocked by TransactionDeduplicator.redundantBlockedCount.collectAsState()

    val expenseCategories = remember(state.categories) {
        FinanceCategoryCatalog.activeExpenseCategories(state.categories)
    }
    val unsettledReceivables = remember(state.receivables) {
        state.receivables.filter { !it.isSettled }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Total Balance + Compact Action Bar (Pengaturan Dompet, NFC, +Pocket)
        item(key = "wallet_hero") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Total Saldo Pocket",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = Formatters.rupiah(state.totalBalance, hide = state.hideBalances),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.14f)
                        ) {
                            IconButton(onClick = { showWalletSettingsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = "Pengaturan Dompet",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.12f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = "Dana Bebas",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                                )
                                Text(
                                    text = Formatters.rupiah(state.freeCashBalance, hide = state.hideBalances),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.12f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = "Kantong Tabungan",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                                )
                                Text(
                                    text = Formatters.rupiah(state.totalAllocatedSavings, hide = state.hideBalances),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showWalletSettingsSheet = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Pengaturan",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenNfcCardReader)
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Contactless,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Tap NFC",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showAddWallet = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = "Tambah Pocket",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Pocket Grid 2-Kolom (Rekening Bank, E-Wallet, Cash)
        item(key = "pockets_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pocket Dompet (${state.wallets.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Ketuk pocket untuk ubah saldo",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val walletPairs = state.wallets.chunked(2)
        walletPairs.forEachIndexed { rowIdx, pair ->
            item(key = "pocket_row_$rowIdx") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { wallet ->
                        WalletPocketCard(
                            wallet = wallet,
                            allVaultCards = allVaultCards,
                            hideBalances = state.hideBalances,
                            onClick = { selectedPocketDetail = wallet },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // 3. Kantong Tabungan (Saving Pockets)
        item(key = "saving_pockets_section") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kantong Tabungan (${state.savingGoals.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = {
                            editingSavingGoal = null
                            showSavingGoalDialog = true
                        }
                    ) {
                        Text("+ Kantong")
                    }
                }
                if (state.savingGoals.isEmpty()) {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Belum ada kantong tabungan. Buat kantong seperti Dana Darurat atau Target Liburan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val goalPairs = state.savingGoals.chunked(2)
                    goalPairs.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { goal ->
                                val ratio = (goal.allocatedAmount.toFloat() / goal.targetAmount.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable {
                                            editingSavingGoal = goal
                                            showSavingGoalDialog = true
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Outlined.Savings,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = goal.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            text = Formatters.rupiah(goal.allocatedAmount, hide = state.hideBalances),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Target ${Formatters.rupiah(goal.targetAmount, hide = state.hideBalances)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        LinearProgressIndicator(
                                            progress = { ratio },
                                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp))
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 4. Talangan / Piutang Aktif (hanya muncul jika ada yang belum lunas)
        if (unsettledReceivables.isNotEmpty()) {
            item(key = "receivables_card") {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Talangan Belum Lunas", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = Formatters.rupiah(state.unsettledReceivableTotal, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    unsettledReceivables.forEachIndexed { idx, rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(rec.personName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${rec.description} · ${Formatters.rupiah(rec.amount, hide = state.hideBalances)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { settlingReceivable = rec }) {
                                Text("Lunas")
                            }
                        }
                        if (idx < unsettledReceivables.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    // ===== MODAL PENGATURAN DOMPET TERPUSAT =====
    if (showWalletSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showWalletSettingsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Pengaturan Dompet & Otomasi",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )

                // A. Otomasi & Konfirmasi Transaksi
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Otomasi Pencatatan", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Anti-duplikat lintas kanal aktif otomatis ($redundantBlocked redundan dicegah sesi ini).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Antrean Konfirmasi Sebelum Catat", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Pembayaran masuk ditampung dulu agar Anda tentukan kategori & keterangan",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = confirmQueueOn,
                            onCheckedChange = { app?.preferences?.setConfirmAutoFinanceQueueEnabled(it) }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Deteksi via Notifikasi Bank", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (notifDetectOn) "Aktif membaca notifikasi 8 bank & e-wallet" else "Nonaktif",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = notifDetectOn,
                            onCheckedChange = { app?.preferences?.setAutoNotifFinanceEnabled(it) }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Deteksi via Email Bank", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (emailDetectOn) "Aktif (notifikasi Gmail/Email + pindai IMAP)" else "Cocok jika app bank jarang kirim notif",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = emailDetectOn,
                            onCheckedChange = { app?.preferences?.setAutoEmailFinanceEnabled(it) }
                        )
                    }

                    if (emailDetectOn) {
                        Spacer(Modifier.height(8.dp))
                        if (lastEmailSummary.isNotBlank()) {
                            Text(
                                text = lastEmailSummary,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showImapSetupDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (imapConfigured) "Ubah IMAP" else "Atur IMAP")
                            }
                            Button(
                                enabled = imapConfigured && !isSyncingEmail && app != null,
                                onClick = {
                                    if (app == null) return@Button
                                    isSyncingEmail = true
                                    scope.launch {
                                        val res = BankEmailImapSync.syncInboxNow(app)
                                        isSyncingEmail = false
                                        res.onSuccess { rep ->
                                            Toast.makeText(context, rep.summaryMessage, Toast.LENGTH_LONG).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Gagal pindai IMAP.", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Text(if (isSyncingEmail) "Memindai..." else "Scan Email")
                            }
                        }
                    }
                }

                // B. Target Tabungan Bulanan
                CleanCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showEditSavings = true }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Target Tabungan Bulanan", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Ketuk untuk mengubah target bulanan",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = Formatters.rupiah(state.monthlySavingsTarget, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // C. Anggaran per Kategori (Disederhanakan)
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Anggaran per Kategori", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Ketuk kategori untuk atur batas anggaran bulanan",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    expenseCategories.forEachIndexed { idx, cat ->
                        val spent = state.categorySpentThisMonth[cat.id] ?: 0L
                        val budget = cat.monthlyBudget
                        val ratio = if (budget > 0L) (spent.toFloat() / budget.toFloat()).coerceIn(0f, 1f) else 0f
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingCategory = cat }
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cat.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${Formatters.rupiah(spent, hide = state.hideBalances)} / ${Formatters.rupiah(budget, hide = state.hideBalances)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (budget > 0L) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp))
                                )
                            }
                        }
                        if (idx < expenseCategories.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ===== DIALOGS =====
    editingCategory?.let { cat ->
        NumberEditDialog(
            title = "Anggaran ${cat.name}",
            initialValue = cat.monthlyBudget,
            onDismiss = { editingCategory = null },
            onConfirm = { newBudget ->
                onUpdateCategoryBudget(cat, newBudget)
                editingCategory = null
            }
        )
    }

    if (showEditSavings) {
        NumberEditDialog(
            title = "Target Tabungan Bulanan",
            initialValue = state.monthlySavingsTarget,
            onDismiss = { showEditSavings = false },
            onConfirm = { newTarget ->
                onUpdateSavingsTarget(newTarget)
                showEditSavings = false
            }
        )
    }

    if (showAddWallet) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("BANK") }
        var balDigits by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddWallet = false },
            title = { Text("Tambah Pocket Dompet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nama Dompet / Pocket") },
                        singleLine = true
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("BANK", "EWALLET", "CASH").forEach { t ->
                            FilterChip(
                                selected = type == t,
                                onClick = { type = t },
                                label = { Text(t) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = balDigits,
                        onValueChange = { balDigits = it.filter(Char::isDigit).take(13) },
                        label = { Text("Saldo Awal (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onAddCustomWallet(name.trim(), type, balDigits.toLongOrNull() ?: 0L)
                            showAddWallet = false
                        }
                    }
                ) { Text("Tambah") }
            },
            dismissButton = {
                TextButton(onClick = { showAddWallet = false }) { Text("Batal") }
            }
        )
    }

    settlingReceivable?.let { rec ->
        var chosenWalletId by remember(rec) { mutableStateOf(rec.sourceWalletId) }
        AlertDialog(
            onDismissRequest = { settlingReceivable = null },
            title = { Text("Lunasi Talangan ${rec.personName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nominal: ${Formatters.rupiah(rec.amount)}. Pilih dompet penerima:")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.wallets.forEach { w ->
                            FilterChip(
                                selected = chosenWalletId == w.id,
                                onClick = { chosenWalletId = w.id },
                                label = { Text(w.name) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSettleReceivable(rec.id, chosenWalletId)
                        settlingReceivable = null
                    }
                ) { Text("Tandai Lunas") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            onDeleteReceivable(rec.id)
                            settlingReceivable = null
                        }
                    ) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { settlingReceivable = null }) { Text("Batal") }
                }
            }
        )
    }

    if (showSavingGoalDialog) {
        val g = editingSavingGoal
        var titleStr by remember(g) { mutableStateOf(g?.title ?: "") }
        var allocStr by remember(g) { mutableStateOf((g?.allocatedAmount ?: 0L).toString()) }
        var targetStr by remember(g) { mutableStateOf((g?.targetAmount ?: 1_000_000L).toString()) }
        val walletId = g?.linkedWalletId ?: state.wallets.firstOrNull()?.id ?: "brimo"
        AlertDialog(
            onDismissRequest = { showSavingGoalDialog = false },
            title = { Text(if (g == null) "Kantong Tabungan Baru" else "Edit Kantong") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = titleStr,
                        onValueChange = { titleStr = it },
                        label = { Text("Nama Kantong (misal: Dana Darurat)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = allocStr,
                        onValueChange = { allocStr = it.filter(Char::isDigit).take(13) },
                        label = { Text("Dana Dialokasikan (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = targetStr,
                        onValueChange = { targetStr = it.filter(Char::isDigit).take(13) },
                        label = { Text("Target Kantong (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tAmt = targetStr.toLongOrNull() ?: 0L
                        if (titleStr.isNotBlank() && tAmt > 0L) {
                            onSaveSavingGoal(g?.id, titleStr, tAmt, allocStr.toLongOrNull() ?: 0L, walletId)
                            showSavingGoalDialog = false
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    if (g != null) {
                        TextButton(
                            onClick = {
                                onDeleteSavingGoal(g.id)
                                showSavingGoalDialog = false
                            }
                        ) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { showSavingGoalDialog = false }) { Text("Batal") }
                }
            }
        )
    }

    if (showImapSetupDialog) {
        var hostStr by remember(showImapSetupDialog) {
            mutableStateOf(app?.preferences?.getEmailImapHost() ?: "imap.gmail.com")
        }
        var emailStr by remember(showImapSetupDialog) {
            mutableStateOf(app?.preferences?.getEmailImapAddress().orEmpty())
        }
        var passStr by remember(showImapSetupDialog) {
            mutableStateOf(app?.preferences?.getEmailImapAppPassword().orEmpty())
        }
        AlertDialog(
            onDismissRequest = { showImapSetupDialog = false },
            title = { Text("Atur IMAP Email (Read-Only)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Koneksi TLS port 993 mode baca-saja (EXAMINE INBOX). Untuk Gmail, gunakan App Password 16 huruf dari Google Account -> Keamanan -> Sandi Aplikasi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = hostStr,
                        onValueChange = { hostStr = it },
                        label = { Text("Host IMAP") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = emailStr,
                        onValueChange = { emailStr = it },
                        label = { Text("Alamat Email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passStr,
                        onValueChange = { passStr = it },
                        label = { Text("App Password IMAP") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (emailStr.isNotBlank() && passStr.isNotBlank()) {
                            app?.preferences?.saveEmailImapConfig(hostStr, emailStr, passStr)
                            app?.preferences?.setAutoEmailFinanceEnabled(true)
                            showImapSetupDialog = false
                            Toast.makeText(context, "Konfigurasi IMAP disimpan.", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Isi email dan App Password terlebih dahulu.", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    if (imapConfigured) {
                        TextButton(
                            onClick = {
                                app?.preferences?.clearEmailImapConfig()
                                showImapSetupDialog = false
                                Toast.makeText(context, "Konfigurasi IMAP dihapus.", Toast.LENGTH_SHORT).show()
                            }
                        ) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { showImapSetupDialog = false }) { Text("Batal") }
                }
            }
        )
    }

    // Sheet Detail Pocket Dompet & Sinkronisasi 2-Arah Kartu Vault
    selectedPocketDetail?.let { pocket ->
        val livePocket = state.wallets.firstOrNull { it.id == pocket.id } ?: pocket
        val linkedCard = com.personal.lifeos.vault.VaultOcrBridge.findPreviewForWallet(allVaultCards, livePocket.id, livePocket.name)
        ModalBottomSheet(
            onDismissRequest = { selectedPocketDetail = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(livePocket.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = Formatters.rupiah(livePocket.balance, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = {
                            selectedPocketDetail = null
                            onEditWalletBalance(livePocket)
                        }
                    ) { Text("Ubah Saldo") }
                }

                HorizontalDivider()

                Text(
                    text = "Kartu Terhubung dari Vault",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (linkedCard != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = androidx.compose.ui.graphics.Color(0xFF0F172A),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = linkedCard.bankName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = androidx.compose.ui.graphics.Color.White
                                )
                                Text(
                                    text = linkedCard.network.ifBlank { "ATM" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f)
                                )
                            }
                            Text(
                                text = linkedCard.maskedNumber.ifBlank { "••••" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = androidx.compose.ui.graphics.Color.White
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = linkedCard.holderName.ifBlank { "Pemegang Kartu" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f)
                                )
                                if (linkedCard.expiry.isNotBlank()) {
                                    Text(
                                        text = "Exp ${linkedCard.expiry}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Belum ada kartu di Vault yang terhubung ke dompet ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (allVaultCards.isNotEmpty()) {
                    Text(
                        text = "Pilih Kartu dari Vault untuk Dihubungkan:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        allVaultCards.forEach { card ->
                            val isLinkedHere = linkedCard?.cardId == card.cardId
                            FilterChip(
                                selected = isLinkedHere,
                                onClick = {
                                    val nextLink = if (isLinkedHere) "" else livePocket.id
                                    com.personal.lifeos.vault.VaultOcrBridge.linkCardToWallet(context, card.cardId, nextLink)
                                },
                                label = { Text("${card.bankName} ${card.maskedNumber}".trim()) }
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        selectedPocketDetail = null
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            val p = app?.preferences
                            context.startActivity(
                                android.content.Intent(context, com.personal.lifeos.vault.VaultActivity::class.java)
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 1)
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, p?.themeMode?.value?.name ?: "SYSTEM")
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p?.getSupabaseUrl().orEmpty())
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p?.getSupabaseAnonKey().orEmpty())
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p?.getSupabaseEmail().orEmpty())
                                    .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p?.getSupabasePassword().orEmpty())
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (linkedCard != null) "Buka Detail Kartu Penuh di Vault" else "+ Tambah / Kelola Kartu di Vault")
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun WalletPocketCard(
    wallet: WalletEntity,
    allVaultCards: List<com.personal.lifeos.vault.WalletCardPreview>,
    hideBalances: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val linkedCard = remember(allVaultCards, wallet.id, wallet.name) {
        com.personal.lifeos.vault.VaultOcrBridge.findPreviewForWallet(allVaultCards, wallet.id, wallet.name)
    }
    val icon = when (wallet.type.uppercase()) {
        "BANK" -> Icons.Outlined.AccountBalance
        "EWALLET" -> Icons.Outlined.AccountBalanceWallet
        else -> Icons.Outlined.Payments
    }
    val badgeLabel = when (wallet.type.uppercase()) {
        "BANK" -> "Bank"
        "EWALLET" -> "E-Wallet"
        else -> "Tunai"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = linkedCard?.network?.ifBlank { badgeLabel } ?: badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (linkedCard != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (linkedCard != null) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = wallet.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = Formatters.rupiah(wallet.balance, hide = hideBalances),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (linkedCard != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = androidx.compose.ui.graphics.Color(0xFF0F172A),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                val appRef = context.applicationContext as? LifeOsApp
                                val p = appRef?.preferences
                                context.startActivity(
                                    android.content.Intent(context, com.personal.lifeos.vault.VaultActivity::class.java)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_INITIAL_TAB, 1)
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_THEME_MODE, p?.themeMode?.value?.name ?: "SYSTEM")
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_URL, p?.getSupabaseUrl().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_ANON_KEY, p?.getSupabaseAnonKey().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_EMAIL, p?.getSupabaseEmail().orEmpty())
                                        .putExtra(com.personal.lifeos.vault.VaultActivity.EXTRA_CLOUD_PASSWORD, p?.getSupabasePassword().orEmpty())
                                )
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text(
                            text = linkedCard.maskedNumber.ifBlank { "Kartu di Vault" },
                            style = MaterialTheme.typography.labelSmall,
                            color = androidx.compose.ui.graphics.Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (linkedCard.expiry.isNotBlank()) {
                            Text(
                                text = "Exp ${linkedCard.expiry} · Lihat di Vault →",
                                style = MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NumberEditDialog(
    title: String,
    initialValue: Long,
    allowNegative: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var raw by remember(initialValue) { mutableStateOf(initialValue.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val preview = raw.toLongOrNull() ?: 0L
            OutlinedTextField(
                value = raw,
                onValueChange = { input ->
                    raw = if (allowNegative) {
                        input.filterIndexed { i, c -> c.isDigit() || (i == 0 && c == '-') }
                    } else {
                        input.filter { it.isDigit() }
                    }.take(13)
                },
                label = { Text("Nominal (Rp)") },
                supportingText = { Text(Formatters.rupiah(preview)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(raw.toLongOrNull() ?: 0L) }) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
