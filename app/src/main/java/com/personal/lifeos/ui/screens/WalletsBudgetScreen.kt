package com.personal.lifeos.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.ReceivableEntity
import com.personal.lifeos.data.local.SavingGoalEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.notification.BankEmailImapSync
import com.personal.lifeos.notification.TransactionDeduplicator
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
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
    var isSyncingEmail by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as? LifeOsApp
    val notifDetectOn by (app?.preferences?.autoNotifFinanceEnabled?.collectAsState() ?: remember { mutableStateOf(true) })
    val emailDetectOn by (app?.preferences?.autoEmailFinanceEnabled?.collectAsState() ?: remember { mutableStateOf(false) })
    val imapConfigured by (app?.preferences?.emailImapConfigured?.collectAsState() ?: remember { mutableStateOf(false) })
    val lastEmailSummary by (app?.preferences?.lastEmailSyncSummary?.collectAsState() ?: remember { mutableStateOf("") })
    val redundantBlocked by TransactionDeduplicator.redundantBlockedCount.collectAsState()

    val expenseCategories = remember(state.categories) {
        state.categories.filter { it.type == TxType.EXPENSE }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. Kontrol Mode Deteksi Transaksi Otomatis (Notifikasi Bank vs Email Bank + Anti-Redundan)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Deteksi Otomatis Transaksi", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Aktifkan atau matikan sumber deteksi sesuai kebutuhan. Anti-duplikat lintas kanal aktif otomatis (${redundantBlocked} redundan dicegah sesi ini).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Deteksi via Notifikasi Bank", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (notifDetectOn) "Aktif membaca notifikasi 8 bank & e-wallet" else "Nonaktif (notifikasi bank diabaikan)",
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
                            text = if (emailDetectOn) {
                                "Aktif (baca notifikasi Gmail/Email + pindai IMAP anti-duplikat)"
                            } else {
                                "Cocok saat app bank sering tidak memunculkan notifikasi"
                            },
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
                    Spacer(Modifier.height(10.dp))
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
                            Text(if (imapConfigured) "Ubah IMAP" else "Atur IMAP Email")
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
                                        Toast.makeText(context, err.message ?: "Gagal pindai email IMAP.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text(if (isSyncingEmail) "Memindai..." else "Scan Email Sekarang")
                        }
                    }
                }
            }
        }

        // 1. Wallets List
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Daftar Dompet (${state.wallets.size})", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenNfcCardReader) {
                            Text("Tap NFC")
                        }
                        OutlinedButton(onClick = { showAddWallet = true }) {
                            Text("+ Dompet")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                state.wallets.forEachIndexed { idx, w ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditWalletBalance(w) }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(w.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (w.packageNamesCsv.isNotEmpty()) "${w.type} · Auto-Notif" else w.type,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = Formatters.rupiah(w.balance, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    if (idx < state.wallets.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }

        // 1b. Talangan & Split Bill (Piutang Tracker)
        item {
            val activeReceivables = state.receivables.filter { !it.isSettled }
            val settledRecent = state.receivables.filter { it.isSettled }.take(3)
            val walletMap = state.wallets.associate { it.id to it.name }

            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Talangan & Split Bill", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (activeReceivables.isEmpty()) {
                                "Belum ada talangan aktif. Pilih tab 'Talangan' saat mencatat transaksi titipan."
                            } else {
                                "Total belum diganti: ${Formatters.rupiah(state.unsettledReceivableTotal, hide = state.hideBalances)}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (activeReceivables.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    activeReceivables.forEachIndexed { idx, rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(rec.personName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text(
                                    text = "${Formatters.rupiah(rec.amount, hide = state.hideBalances)} · Dari ${walletMap[rec.sourceWalletId] ?: rec.sourceWalletId}" +
                                        (if (rec.description.isNotBlank()) " · ${rec.description}" else ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = { settlingReceivable = rec }) {
                                Text("Lunas")
                            }
                        }
                        if (idx < activeReceivables.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }

                if (settledRecent.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Sudah Lunas Terakhir:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    settledRecent.forEach { rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${rec.personName} · ${Formatters.rupiah(rec.amount, hide = state.hideBalances)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { onDeleteReceivable(rec.id) }) {
                                Text("Hapus")
                            }
                        }
                    }
                }
            }
        }

        // 1c. Kantong Alokasi / Target Tabungan (Sinking Funds)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Kantong Tabungan (Sinking Funds)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Saldo bebas pakai di luar kantong: ${Formatters.rupiah(state.freeCashBalance, hide = state.hideBalances)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            editingSavingGoal = null
                            showSavingGoalDialog = true
                        }
                    ) {
                        Text("+ Kantong")
                    }
                }

                if (state.savingGoals.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    state.savingGoals.forEachIndexed { idx, goal ->
                        val ratio = (goal.allocatedAmount.toFloat() / goal.targetAmount.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingSavingGoal = goal
                                    showSavingGoalDialog = true
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(goal.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text(
                                    text = "${Formatters.rupiah(goal.allocatedAmount, hide = state.hideBalances)} / ${Formatters.rupiah(goal.targetAmount, hide = state.hideBalances)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(5.dp)
                            )
                        }
                        if (idx < state.savingGoals.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 2. Savings Target (for Safe-to-Spend)
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { showEditSavings = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Target Tabungan Bulanan", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Dikurangkan otomatis saat menghitung Aman Hari Ini",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = Formatters.rupiah(state.monthlySavingsTarget, hide = state.hideBalances),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }

        // 3. Category Budgets
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Budget Bulanan per Kategori", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Ketuk kategori untuk mengubah batas budget bulanan",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                expenseCategories.forEachIndexed { idx, cat ->
                    val spent = state.categorySpentThisMonth[cat.id] ?: 0L
                    val budget = cat.monthlyBudget
                    val ratio = if (budget > 0L) (spent.toFloat() / budget.toFloat()).coerceIn(0f, 1f) else 0f
                    val overBudget = budget > 0L && spent > budget

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingCategory = cat }
                            .padding(vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(cat.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${Formatters.rupiah(spent, hide = state.hideBalances)} / ${Formatters.rupiah(budget, hide = state.hideBalances)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                    if (idx < expenseCategories.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    editingCategory?.let { cat ->
        NumberEditDialog(
            title = "Budget ${cat.name}",
            initialValue = cat.monthlyBudget,
            onDismiss = { editingCategory = null },
            onConfirm = { newVal ->
                onUpdateCategoryBudget(cat, newVal)
                editingCategory = null
            }
        )
    }

    if (showEditSavings) {
        NumberEditDialog(
            title = "Target Tabungan Bulanan",
            initialValue = state.monthlySavingsTarget,
            onDismiss = { showEditSavings = false },
            onConfirm = { newVal ->
                onUpdateSavingsTarget(newVal)
                showEditSavings = false
            }
        )
    }

    if (showAddWallet) {
        var name by remember { mutableStateOf("") }
        var balanceStr by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showAddWallet = false },
            title = { Text("Tambah Dompet Baru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nama Dompet (misal: Bibit, Mandiri)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = balanceStr,
                        onValueChange = { balanceStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Saldo Awal (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            onAddCustomWallet(name, "BANK", balanceStr.toLongOrNull() ?: 0L)
                            showAddWallet = false
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showAddWallet = false }) { Text("Batal") }
            }
        )
    }

    settlingReceivable?.let { rec ->
        var chosenWalletId by remember(rec) {
            mutableStateOf(
                state.wallets.firstOrNull { it.id == rec.sourceWalletId }?.id
                    ?: state.wallets.first().id
            )
        }
        AlertDialog(
            onDismissRequest = { settlingReceivable = null },
            title = { Text("Pelunasan Talangan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Terima uang ganti dari ${rec.personName} sebesar ${Formatters.rupiah(rec.amount)}. Pilih dompet penerima:",
                        style = MaterialTheme.typography.bodyMedium
                    )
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
                TextButton(onClick = { settlingReceivable = null }) { Text("Batal") }
            }
        )
    }

    if (showSavingGoalDialog) {
        val g = editingSavingGoal
        var titleStr by remember(g) { mutableStateOf(g?.title ?: "") }
        var allocStr by remember(g) { mutableStateOf(g?.allocatedAmount?.toString() ?: "") }
        var targetStr by remember(g) { mutableStateOf(g?.targetAmount?.toString() ?: "") }
        val walletId = g?.linkedWalletId ?: (state.wallets.firstOrNull()?.id ?: "brimo")

        AlertDialog(
            onDismissRequest = { showSavingGoalDialog = false },
            title = { Text(if (g == null) "Buat Kantong Tabungan" else "Edit Kantong Tabungan") },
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
                        label = { Text("Dana Dialokasikan Saat Ini (Rp)") },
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
                        text = "Koneksi terenkripsi TLS (port 993) mode baca-saja (EXAMINE INBOX) sehingga email tidak ditandai terbaca atau terhapus. Untuk Gmail, gunakan App Password 16 huruf dari Google Account -> Keamanan -> Sandi Aplikasi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = hostStr,
                        onValueChange = { hostStr = it },
                        label = { Text("Host IMAP") },
                        placeholder = { Text("imap.gmail.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = emailStr,
                        onValueChange = { emailStr = it },
                        label = { Text("Alamat Email") },
                        placeholder = { Text("nama@gmail.com") },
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
                    if (emailImapConfigured) {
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
