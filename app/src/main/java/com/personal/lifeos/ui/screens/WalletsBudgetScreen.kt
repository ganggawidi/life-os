package com.personal.lifeos.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters

@Composable
fun WalletsBudgetScreen(
    state: FinanceUiState,
    onEditWalletBalance: (WalletEntity) -> Unit,
    onAddCustomWallet: (name: String, type: String, initialBalance: Long) -> Unit,
    onUpdateCategoryBudget: (CategoryEntity, Long) -> Unit,
    onUpdateSavingsTarget: (Long) -> Unit
) {
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var showAddWallet by remember { mutableStateOf(false) }
    var showEditSavings by remember { mutableStateOf(false) }

    val expenseCategories = remember(state.categories) {
        state.categories.filter { it.type == TxType.EXPENSE }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Wallets List
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Daftar Dompet (${state.wallets.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { showAddWallet = true }) {
                        Text("+ Dompet")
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
