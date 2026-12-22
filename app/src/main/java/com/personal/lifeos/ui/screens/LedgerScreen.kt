package com.personal.lifeos.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.ZoneId

@Composable
fun LedgerScreen(
    state: FinanceUiState,
    onSearchChange: (String) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onWalletFilterChange: (String) -> Unit,
    onCategoryFilterChange: (String) -> Unit = {},
    onEditTransaction: (TransactionEntity) -> Unit
) {
    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val categoryMap = remember(state.categories) { state.categories.associate { it.id to it.name } }

    val groupedByDay = remember(state.filteredTransactions) {
        val zone = ZoneId.systemDefault()
        state.filteredTransactions.groupBy { tx ->
            Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Cari merchant atau catatan...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            val typeChips = listOf(
                "ALL" to "Semua",
                TxType.EXPENSE to "Keluar",
                TxType.INCOME to "Masuk",
                TxType.TRANSFER to "Transfer",
                TxType.RECEIVABLE to "Talangan",
                "NOTIF_AUTO" to "Auto-Notif"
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

            val expenseCats = remember(state.categories) { state.categories.filter { it.type == TxType.EXPENSE } }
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

        if (state.filteredTransactions.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Tidak ada transaksi yang cocok.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
}
