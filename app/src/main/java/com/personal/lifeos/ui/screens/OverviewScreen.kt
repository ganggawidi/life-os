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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.theme.AmberNoticeDark
import com.personal.lifeos.ui.theme.AmberNoticeLight
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun OverviewScreen(
    state: FinanceUiState,
    prodState: ProductivityUiState,
    isNotificationListenerActive: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onEditWalletBalance: (WalletEntity) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onToggleTodo: (TodoEntity) -> Unit,
    onOpenTodos: () -> Unit,
    onOpenCalendar: () -> Unit,
    onViewAllTransactions: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val noticeColor = if (dark) AmberNoticeDark else AmberNoticeLight

    val walletMap = state.wallets.associate { it.id to it.name }
    val categoryMap = state.categories.associate { it.id to it.name }
    val budgetRemaining = state.totalMonthlyBudget - state.monthExpense

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val nowYm = YearMonth.now(zone)
    val remainingDays = (nowYm.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)

    // Safe-to-Spend yang ikut memperhitungkan tagihan aktif di Bill Radar bulan ini
    val billsDueThisMonth = prodState.activeBills.filter { r ->
        YearMonth.from(Instant.ofEpochMilli(r.triggerAtEpochMs).atZone(zone)) == nowYm
    }.sumOf { it.billAmount ?: 0L }

    val smartSafeToSpend = ((state.totalBalance - state.monthlySavingsTarget - billsDueThisMonth)
        .coerceAtLeast(0L)) / remainingDays

    val todayEvents = remember(prodState.monthCalendarEvents, today) {
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        prodState.monthCalendarEvents.filter { it.startMs < end && it.endMs > start }.take(3)
    }

    val todayTodos = remember(prodState.allTodos, today) {
        prodState.allTodos.filter { t ->
            !t.isCompleted && t.dueDateEpochMs != null &&
                !Instant.ofEpochMilli(t.dueDateEpochMs).atZone(zone).toLocalDate().isAfter(today)
        }.take(4)
    }

    val upcomingRems = remember(prodState.activeReminders) {
        prodState.activeReminders.take(3)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Total Balance + Smart Safe-to-Spend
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
                        value = Formatters.rupiah(smartSafeToSpend, hide = state.hideBalances)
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

        // 3. Fokus, Agenda & Tagihan Hari Ini
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Agenda & Tugas Hari Ini", style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton(onClick = onOpenCalendar) { Text("Kalender") }
                        TextButton(onClick = onOpenTodos) { Text("To-Do") }
                    }
                }

                if (todayEvents.isEmpty() && todayTodos.isEmpty() && upcomingRems.isEmpty()) {
                    Text(
                        text = "Belum ada agenda Google Calendar, To-Do hari ini, atau pengingat aktif.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    todayEvents.forEach { ev ->
                        val tStr = if (ev.allDay) "Seharian" else Formatters.timeOnly(ev.startMs)
                        Text(
                            text = "$tStr · ${ev.title}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    todayTodos.forEach { todo ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = todo.isCompleted,
                                onCheckedChange = { onToggleTodo(todo) },
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = todo.title,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                    upcomingRems.forEach { rem ->
                        val billPart = if (rem.isBill && rem.billAmount != null) {
                            " (${Formatters.rupiah(rem.billAmount, hide = state.hideBalances)})"
                        } else ""
                        Text(
                            text = "Pengingat ${Formatters.dateTime(rem.triggerAtEpochMs)} · ${rem.title}$billPart",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }

        // 4. Horizontal Wallets Strip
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

        // 5. Recent Transactions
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
                        text = "Belum ada transaksi.",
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
