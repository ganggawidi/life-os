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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.theme.AmberNoticeDark
import com.personal.lifeos.ui.theme.AmberNoticeLight
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

private enum class DrilldownPeriod {
    INCOME_MONTH,
    EXPENSE_TODAY,
    EXPENSE_WEEK,
    EXPENSE_MONTH
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    state: FinanceUiState,
    isNotificationListenerActive: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onEditWeeklyLimit: () -> Unit,
    onEditMonthlyLimit: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onOpenWallets: () -> Unit,
    onViewAllTransactions: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negativeColor = if (dark) RedNegativeDark else RedNegativeLight
    val noticeColor = if (dark) AmberNoticeDark else AmberNoticeLight

    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val categoryMap = remember(state.categories) { state.categories.associate { it.id to it.name } }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val nowYm = YearMonth.now(zone)
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekEnd = weekStart.plusDays(6)
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID")) }
    val monthNameFmt = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale("id", "ID")) }

    val todayExpenses = remember(state.allTransactions, today) {
        state.allTransactions.filter { tx ->
            tx.type == TxType.EXPENSE &&
                Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate() == today
        }
    }

    val weekExpenses = remember(state.allTransactions, weekStart, weekEnd) {
        state.allTransactions.filter { tx ->
            if (tx.type != TxType.EXPENSE) return@filter false
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        }
    }

    val monthExpenses = remember(state.allTransactions, nowYm) {
        state.allTransactions.filter { tx ->
            tx.type == TxType.EXPENSE &&
                YearMonth.from(Instant.ofEpochMilli(tx.occurredAt).atZone(zone)) == nowYm
        }
    }

    val monthIncomes = remember(state.allTransactions, nowYm) {
        state.allTransactions.filter { tx ->
            tx.type == TxType.INCOME &&
                YearMonth.from(Instant.ofEpochMilli(tx.occurredAt).atZone(zone)) == nowYm
        }
    }

    val lastThreeExpenses = remember(state.allTransactions) {
        state.allTransactions.filter { it.type == TxType.EXPENSE }.take(3)
    }

    val weekRemaining = state.weeklyExpenseLimit - state.weekExpense
    val monthRemaining = state.monthlyExpenseLimit - state.monthExpense
    val weekProgress = if (state.weeklyExpenseLimit > 0L) {
        (state.weekExpense.toFloat() / state.weeklyExpenseLimit.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val monthProgress = if (state.monthlyExpenseLimit > 0L) {
        (state.monthExpense.toFloat() / state.monthlyExpenseLimit.toFloat()).coerceIn(0f, 1f)
    } else 0f

    var activeDrilldown by remember { mutableStateOf<DrilldownPeriod?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Peringatan tipis HANYA jika izin Auto-Notifikasi belum menyala
        if (!isNotificationListenerActive) {
            item {
                CleanCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenNotificationAccessSettings
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = noticeColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Notifikasi Belum Aktif", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Ketuk untuk mengaktifkan pendeteksi transaksi bank otomatis",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 1. SALDO TERKINI (Paling Besar & Utama)
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = onOpenWallets
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saldo Terkini",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = onTogglePrivacy,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (state.hideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = "Sembunyikan Nominal",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = Formatters.rupiah(state.totalBalance, hide = state.hideBalances),
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Gabungan ${state.wallets.size} dompet · Ketuk untuk rincian saldo",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2. PEMASUKAN
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { activeDrilldown = DrilldownPeriod.INCOME_MONTH }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pemasukan",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = Formatters.rupiah(state.monthIncome, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = positiveColor
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${monthIncomes.size} transaksi",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. PENGELUARAN HARI INI (Klik -> Daftar Pengeluaran Hari Ini)
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { activeDrilldown = DrilldownPeriod.EXPENSE_TODAY }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pengeluaran Hari Ini",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = Formatters.rupiah(state.todayExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${todayExpenses.size} item",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 4. PENGELUARAN MINGGU INI + Target 500rb & Sisa (Klik -> Daftar Pengeluaran Minggu Ini)
        item {
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { activeDrilldown = DrilldownPeriod.EXPENSE_WEEK }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pengeluaran Minggu Ini (${weekStart.format(shortDateFmt)} – ${weekEnd.format(shortDateFmt)})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = Formatters.rupiah(state.weekExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { weekProgress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = if (weekRemaining >= 0L) MaterialTheme.colorScheme.primary else negativeColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Target: ${Formatters.rupiah(state.weeklyExpenseLimit, hide = state.hideBalances)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (weekRemaining >= 0L) {
                            "Sisa: ${Formatters.rupiah(weekRemaining, hide = state.hideBalances)}"
                        } else {
                            "Lewat: ${Formatters.rupiah(abs(weekRemaining), hide = state.hideBalances)}"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (weekRemaining >= 0L) positiveColor else negativeColor
                    )
                }
            }
        }

        // 5. PENGELUARAN BULAN INI + Target 2jt & Sisa (Klik -> Daftar Pengeluaran Bulan Ini)
        item {
            val monthLabel = nowYm.atDay(1).format(monthNameFmt)
                .replaceFirstChar { it.titlecase(Locale("id", "ID")) }
            CleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { activeDrilldown = DrilldownPeriod.EXPENSE_MONTH }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pengeluaran Bulan Ini ($monthLabel)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = Formatters.rupiah(state.monthExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { monthProgress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = if (monthRemaining >= 0L) MaterialTheme.colorScheme.primary else negativeColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Target: ${Formatters.rupiah(state.monthlyExpenseLimit, hide = state.hideBalances)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (monthRemaining >= 0L) {
                            "Sisa: ${Formatters.rupiah(monthRemaining, hide = state.hideBalances)}"
                        } else {
                            "Lewat: ${Formatters.rupiah(abs(monthRemaining), hide = state.hideBalances)}"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (monthRemaining >= 0L) positiveColor else negativeColor
                    )
                }
            }
        }

        // 6. DAFTAR PENGELUARAN TERAKHIR (Tampilkan 3 Saja)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pengeluaran Terakhir", style = MaterialTheme.typography.titleMedium)
                    if (state.allTransactions.isNotEmpty()) {
                        TextButton(onClick = onViewAllTransactions) {
                            Text("Lihat Semua")
                        }
                    }
                }
                if (lastThreeExpenses.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Belum ada pengeluaran tercatat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    lastThreeExpenses.forEachIndexed { idx, tx ->
                        TransactionRowItem(
                            tx = tx,
                            walletMap = walletMap,
                            categoryMap = categoryMap,
                            hideBalances = state.hideBalances,
                            onClick = { onEditTransaction(tx) }
                        )
                        if (idx < lastThreeExpenses.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    // Bottom Sheet Rincian Transaksi Saat Kartu Harian / Mingguan / Bulanan / Pemasukan Diklik
    activeDrilldown?.let { period ->
        val (sheetTitle, sheetTxs, onEditLimitAction) = when (period) {
            DrilldownPeriod.INCOME_MONTH -> Triple("Rincian Pemasukan Bulan Ini", monthIncomes, null)
            DrilldownPeriod.EXPENSE_TODAY -> Triple("Rincian Pengeluaran Hari Ini", todayExpenses, null)
            DrilldownPeriod.EXPENSE_WEEK -> Triple(
                "Pengeluaran Minggu Ini (${weekStart.format(shortDateFmt)} – ${weekEnd.format(shortDateFmt)})",
                weekExpenses,
                onEditWeeklyLimit
            )
            DrilldownPeriod.EXPENSE_MONTH -> Triple(
                "Pengeluaran Bulan Ini",
                monthExpenses,
                onEditMonthlyLimit
            )
        }
        val totalPeriodAmount = sheetTxs.sumOf { it.amount }

        ModalBottomSheet(
            onDismissRequest = { activeDrilldown = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 580.dp)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sheetTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${sheetTxs.size} transaksi · Total ${Formatters.rupiah(totalPeriodAmount, hide = state.hideBalances)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (onEditLimitAction != null) {
                        OutlinedButton(onClick = onEditLimitAction) {
                            Text("Ubah Target")
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (sheetTxs.isEmpty()) {
                    Text(
                        text = "Belum ada transaksi pada periode ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        itemsIndexed(sheetTxs, key = { _, t -> t.id }) { idx, tx ->
                            val currentDay = Formatters.dayHeader(tx.occurredAt)
                            val showDayHeader = idx == 0 ||
                                Formatters.dayHeader(sheetTxs[idx - 1].occurredAt) != currentDay
                            Column {
                                if (showDayHeader) {
                                    Text(
                                        text = currentDay,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = if (idx == 0) 4.dp else 12.dp)
                                    )
                                }
                                TransactionRowItem(
                                    tx = tx,
                                    walletMap = walletMap,
                                    categoryMap = categoryMap,
                                    hideBalances = state.hideBalances,
                                    onClick = { onEditTransaction(tx) }
                                )
                                if (idx < sheetTxs.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
