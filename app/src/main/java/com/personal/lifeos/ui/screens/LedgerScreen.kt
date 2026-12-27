package com.personal.lifeos.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LedgerScreen(
    state: FinanceUiState,
    onSearchChange: (String) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onWalletFilterChange: (String) -> Unit,
    onCategoryFilterChange: (String) -> Unit = {},
    onEditTransaction: (TransactionEntity) -> Unit,
    onConfirmPending: (SkippedNotificationEntity, categoryId: String, description: String, type: String) -> Unit = { _, _, _, _ -> },
    onConfirmPendingAsTransfer: (SkippedNotificationEntity, targetWalletId: String) -> Unit = { _, _ -> },
    onDismissPending: (String) -> Unit = {},
    onOpenAiFinanceAnalysis: () -> Unit = {}
) {
    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val categoryMap = remember(state.categories) { state.categories.associate { it.id to it.name } }
    val expenseCats = remember(state.categories) {
        FinanceCategoryCatalog.activeExpenseCategories(state.categories)
    }

    var showExtraFilters by remember { mutableStateOf(false) }
    var activePending by remember { mutableStateOf<SkippedNotificationEntity?>(null) }

    val groupedByDay = remember(state.filteredTransactions) {
        val zone = ZoneId.systemDefault()
        state.filteredTransactions.groupBy { tx ->
            Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Search + Filter Bar (UI/UX Pro Max: density & progressive disclosure)
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Cari keterangan pembelian...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showExtraFilters = !showExtraFilters }) {
                    Icon(
                        imageVector = Icons.Outlined.FilterList,
                        contentDescription = "Filter Dompet & Kategori",
                        tint = if (showExtraFilters || state.walletFilter != "ALL" || state.categoryFilter != "ALL") {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                IconButton(onClick = onOpenAiFinanceAnalysis) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Analisis AI Pengeluaran",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            val typeChips = listOf(
                "ALL" to "Semua",
                TxType.EXPENSE to "Keluar",
                TxType.INCOME to "Masuk",
                TxType.RECEIVABLE to "Talangan"
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(typeChips) { (key, label) ->
                    FilterChip(
                        selected = state.typeFilter == key,
                        onClick = { onTypeFilterChange(key) },
                        label = { Text(label) }
                    )
                }
            }

            if (showExtraFilters) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = state.walletFilter == "ALL",
                            onClick = { onWalletFilterChange("ALL") },
                            label = { Text("Semua Dompet") }
                        )
                    }
                    items(state.wallets, key = { it.id }) { w ->
                        FilterChip(
                            selected = state.walletFilter == w.id,
                            onClick = { onWalletFilterChange(w.id) },
                            label = { Text(w.name) }
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = state.categoryFilter == "ALL",
                            onClick = { onCategoryFilterChange("ALL") },
                            label = { Text("Semua Kategori") }
                        )
                    }
                    items(expenseCats, key = { it.id }) { cat ->
                        FilterChip(
                            selected = state.categoryFilter == cat.id,
                            onClick = { onCategoryFilterChange(cat.id) },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Antrean Konfirmasi Pembayaran Masuk (Notif & Email Bank)
            if (state.pendingConfirmations.isNotEmpty()) {
                item(key = "pending_confirm_queue") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Perlu Konfirmasi (${state.pendingConfirmations.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Ketuk untuk tentukan kategori & keterangan agar catatan rapi",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            state.pendingConfirmations.forEachIndexed { idx, pending ->
                                val meta = FinanceCategoryCatalog.parsePendingMeta(pending)
                                val amt = pending.detectedAmount ?: 0L
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activePending = pending }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = Formatters.rupiah(amt, hide = state.hideBalances),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${pending.walletName} · ${meta.sourceLabel} · ${Formatters.timeOnly(pending.receivedAtMs)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Button(
                                            onClick = { activePending = pending },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Konfirmasi")
                                        }
                                    }
                                }
                                if (idx < state.pendingConfirmations.lastIndex) {
                                    Spacer(Modifier.height(2.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (state.filteredTransactions.isEmpty()) {
                item(key = "empty_ledger") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Tidak ada transaksi yang cocok.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                groupedByDay.forEach { (_, dayTxs) ->
                    val dayExpense = dayTxs.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
                    item(key = dayTxs.first().id + "_day") {
                        CleanCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = Formatters.dayHeader(dayTxs.first().occurredAt),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (dayExpense > 0L) {
                                    Text(
                                        text = "Keluar: ${Formatters.rupiah(dayExpense, hide = state.hideBalances)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            dayTxs.forEachIndexed { idx, tx ->
                                TransactionRowItem(
                                    tx = tx,
                                    walletMap = walletMap,
                                    categoryMap = categoryMap,
                                    hideBalances = state.hideBalances,
                                    onClick = { onEditTransaction(tx) }
                                )
                                if (idx < dayTxs.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Bottom Sheet Konfirmasi Cepat Transaksi Masuk
    activePending?.let { pending ->
        val meta = remember(pending) { FinanceCategoryCatalog.parsePendingMeta(pending) }
        var selectedType by remember(pending) { mutableStateOf(meta.txType) }
        var selectedCatId by remember(pending) { mutableStateOf(meta.suggestedCategoryId) }
        var description by remember(pending) { mutableStateOf("") }
        var showTransferMode by remember(pending) { mutableStateOf(false) }
        var targetWalletId by remember(pending) {
            mutableStateOf(state.wallets.firstOrNull { it.id != pending.walletId }?.id ?: pending.walletId)
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { activePending = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Konfirmasi Pembayaran Masuk",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${Formatters.rupiah(pending.detectedAmount ?: 0L)} · ${pending.walletName} · ${Formatters.dateTime(pending.receivedAtMs)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (pending.body.isNotBlank()) {
                    Text(
                        text = pending.body.take(150),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Mode toggle: Catat Transaksi vs Pindah Antar Akun Pribadi
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showTransferMode && selectedType == TxType.EXPENSE,
                        onClick = { showTransferMode = false; selectedType = TxType.EXPENSE },
                        label = { Text("Pengeluaran") }
                    )
                    FilterChip(
                        selected = !showTransferMode && selectedType == TxType.INCOME,
                        onClick = { showTransferMode = false; selectedType = TxType.INCOME },
                        label = { Text("Pemasukan") }
                    )
                    FilterChip(
                        selected = showTransferMode,
                        onClick = { showTransferMode = true },
                        label = { Text("Pindah Akun") },
                        leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }

                if (showTransferMode) {
                    Text(
                        text = "Pindah saldo antar akun pribadi tidak akan dicatat di daftar pengeluaran (hanya menggeser nominal antar dompet).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Pilih Dompet Tujuan", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.wallets.filter { it.id != pending.walletId }.forEach { w ->
                            FilterChip(
                                selected = targetWalletId == w.id,
                                onClick = { targetWalletId = w.id },
                                label = { Text(w.name) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onConfirmPendingAsTransfer(pending, targetWalletId)
                            activePending = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pindahkan Saldo (Jangan Catat)")
                    }
                } else {
                    if (selectedType == TxType.EXPENSE) {
                        Text("Pilih Kategori", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            expenseCats.forEach { cat ->
                                FilterChip(
                                    selected = selectedCatId == cat.id,
                                    onClick = { selectedCatId = cat.id },
                                    label = { Text(cat.name) }
                                )
                            }
                        }
                    }

                    val quickChips = remember(selectedCatId, selectedType) {
                        FinanceCategoryCatalog.quickDescriptionsForCategory(
                            if (selectedType == TxType.INCOME) "cat_income" else selectedCatId
                        )
                    }
                    Text("Keterangan Pembelian (Ketuk Cepat)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickChips.forEach { chip ->
                            FilterChip(
                                selected = description.equals(chip, ignoreCase = true),
                                onClick = { description = chip },
                                label = { Text(chip) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Atau tulis keterangan (misal: Sarapan, Bensin, Gojek)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onDismissPending(pending.id)
                                activePending = null
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Abaikan")
                        }
                        Button(
                            onClick = {
                                onConfirmPending(pending, selectedCatId, description, selectedType)
                                activePending = null
                            },
                            modifier = Modifier.weight(1.5f)
                        ) {
                            Text("Simpan ke Sistem")
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
