package com.personal.lifeos.ui.screens

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.theme.AmberNoticeDark
import com.personal.lifeos.ui.theme.AmberNoticeLight
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.util.Formatters

@Composable
fun OverviewScreen(
    state: FinanceUiState,
    isNotificationListenerActive: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onEditWalletBalance: (WalletEntity) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onViewAllTransactions: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val noticeColor = if (dark) AmberNoticeDark else AmberNoticeLight

    val walletMap = state.wallets.associate { it.id to it.name }
    val categoryMap = state.categories.associate { it.id to it.name }
    val budgetRemaining = state.totalMonthlyBudget - state.monthExpense

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Total Balance + Privacy Mode
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Total Saldo Bersih",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = onTogglePrivacy,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (state.hideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = "Privacy Mode",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = Formatters.rupiah(state.totalBalance, hide = state.hideBalances),
                    style = MaterialTheme.typography.headlineLarge
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricColumn(
                        label = "Aman Hari Ini",
                        value = Formatters.rupiah(state.safeToSpendToday, hide = state.hideBalances)
                    )
                    MetricColumn(
                        label = "Keluar Bulan Ini",
                        value = Formatters.rupiah(state.monthExpense, hide = state.hideBalances)
                    )
                    MetricColumn(
                        label = "Sisa Budget",
                        value = Formatters.rupiah(budgetRemaining, hide = state.hideBalances)
                    )
                }
            }
        }

        // 2. Auto-Notifikasi Live Status Card
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = if (!isNotificationListenerActive) onOpenNotificationAccessSettings else null
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isNotificationListenerActive) Icons.Outlined.CheckCircle else Icons.Outlined.NotificationsOff,
                        contentDescription = null,
                        tint = if (isNotificationListenerActive) positiveColor else noticeColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isNotificationListenerActive) {
                                "Auto-Notifikasi Bank Aktif"
                            } else {
                                "Auto-Notifikasi Belum Diaktifkan"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isNotificationListenerActive) {
                                "Memantau OVO, GoPay, Jago, SeaBank, DANA, myBCA, BRImo, wondr"
                            } else {
                                "Ketuk untuk mengaktifkan izin Akses Notifikasi di Pengaturan HP"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Horizontal Wallets Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Dompet (Ketuk untuk atur saldo)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.wallets, key = { it.id }) { wallet ->
                        CleanCard(
                            modifier = Modifier.width(148.dp),
                            onClick = { onEditWalletBalance(wallet) }
                        ) {
                            Text(
                                text = wallet.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = Formatters.rupiah(wallet.balance, hide = state.hideBalances),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 4. Recent Transactions
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mutasi Terbaru", style = MaterialTheme.typography.titleMedium)
                    if (state.allTransactions.isNotEmpty()) {
                        TextButton(onClick = onViewAllTransactions) {
                            Text("Lihat Semua")
                        }
                    }
                }
                if (state.allTransactions.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Belum ada transaksi. Tekan tombol + di kanan bawah, impor CSV Notion di tab Sistem, atau lakukan transaksi via bank/e-wallet Anda.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val latest = state.allTransactions.take(6)
                    latest.forEachIndexed { idx, tx ->
                        TransactionRowItem(
                            tx = tx,
                            walletMap = walletMap,
                            categoryMap = categoryMap,
                            hideBalances = state.hideBalances,
                            onClick = { onEditTransaction(tx) }
                        )
                        if (idx < latest.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricColumn(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}
