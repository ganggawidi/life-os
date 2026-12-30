package com.personal.lifeos.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.GymUiState
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.theme.AmberNoticeDark
import com.personal.lifeos.ui.theme.AmberNoticeLight
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters
import com.personal.lifeos.vault.VaultOcrBridge
import com.personal.lifeos.vpn.VpnRuntimeState
import com.personal.lifeos.work.WorkOsUiState
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

enum class DashboardWidgetType(val title: String, val moduleLabel: String) {
    HERO_BALANCE("Saldo & Ringkasan Kas", "Keuangan"),
    WALLET_POCKETS("Pocket Dompet & Kartu Vault", "Keuangan × Vault"),
    BUDGET_RADAR("Target Budget Mingguan & Bulanan", "Keuangan"),
    PENDING_FINANCE("Antrean Konfirmasi Pembayaran", "Keuangan"),
    AI_QUICK("Pintasan Cepat Life OS AI", "AI"),
    VAULT_SHORTCUT("Vault Sandi & Dompet Kartu ID", "Vault"),
    VPN_STATUS("Status Quantum Shield VPN", "VPN"),
    GYM_HEALTH("Olahraga & Kesehatan Harian", "Olahraga"),
    WORK_AGENDA("Jadwal & To-Do Prioritas", "Kerja"),
    WORK_JDIH_EMP("Ringkasan JDIH & Pegawai", "Kerja"),
    RECENT_TX("Mutasi Pengeluaran Terakhir", "Keuangan");

    companion object {
        val DEFAULT_CONFIG: String = entries.joinToString(",") { "${it.name}:1" }

        fun parseConfig(raw: String): List<Pair<DashboardWidgetType, Boolean>> {
            val map = linkedMapOf<DashboardWidgetType, Boolean>()
            raw.split(",").forEach { token ->
                val parts = token.split(":")
                val type = entries.firstOrNull { it.name == parts.getOrNull(0)?.trim() } ?: return@forEach
                val enabled = parts.getOrNull(1)?.trim() != "0"
                map[type] = enabled
            }
            entries.forEach { t ->
                if (t !in map) map[t] = true
            }
            return map.entries.map { it.key to it.value }
        }

        fun encodeConfig(items: List<Pair<DashboardWidgetType, Boolean>>): String =
            items.joinToString(",") { (t, on) -> "${t.name}:${if (on) "1" else "0"}" }
    }
}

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
    prodState: ProductivityUiState,
    gymState: GymUiState = GymUiState(),
    workState: WorkOsUiState = WorkOsUiState(),
    vpnState: VpnRuntimeState = VpnRuntimeState(),
    workoutTemplates: List<WorkoutTemplateEntity> = gymState.templates,
    dashboardConfigRaw: String = DashboardWidgetType.DEFAULT_CONFIG,
    showCustomizerSheet: Boolean = false,
    onDismissCustomizerSheet: () -> Unit = {},
    onOpenCustomizerSheet: () -> Unit = {},
    onSaveDashboardConfig: (String) -> Unit = {},
    isNotificationListenerActive: Boolean,
    onTogglePrivacy: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onEditWeeklyLimit: () -> Unit,
    onEditMonthlyLimit: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onToggleTodo: (TodoEntity) -> Unit,
    onOpenTodos: () -> Unit,
    onOpenTomorrowCalendar: (LocalDate) -> Unit,
    onOpenWallets: () -> Unit,
    onViewAllTransactions: () -> Unit,
    onOpenVault: (initialTab: Int) -> Unit = {},
    onOpenVpn: () -> Unit = {},
    onOpenAi: (prefillPrompt: String?) -> Unit = {},
    onOpenGym: () -> Unit = {},
    onOpenWork: () -> Unit = {}
) {
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negativeColor = if (dark) RedNegativeDark else RedNegativeLight
    val noticeColor = if (dark) AmberNoticeDark else AmberNoticeLight

    val cardPreviews by VaultOcrBridge.cardPreviewsFlow.collectAsState()
    val widgetItems = remember(dashboardConfigRaw) { DashboardWidgetType.parseConfig(dashboardConfigRaw) }
    val enabledWidgets = remember(widgetItems) { widgetItems.filter { it.second }.map { it.first } }

    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val categoryMap = remember(state.categories) { state.categories.associate { it.id to it.name } }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val tomorrow = today.plusDays(1)
    val nowYm = YearMonth.now(zone)
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekEnd = weekStart.plusDays(6)
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID")) }
    val tomorrowHeaderFmt = remember { DateTimeFormatter.ofPattern("EEE, d MMM", Locale("id", "ID")) }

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

    val activeTodosSummary = remember(prodState.allTodos, today) {
        prodState.allTodos
            .filter { !it.isCompleted }
            .sortedWith(
                compareByDescending<TodoEntity> {
                    it.dueDateEpochMs != null &&
                        !Instant.ofEpochMilli(it.dueDateEpochMs).atZone(zone).toLocalDate().isAfter(today)
                }.thenByDescending { it.priority }
            )
    }

    val tomorrowAgendaLines = remember(prodState.monthCalendarEvents, prodState.allTodos, prodState.activeReminders, workoutTemplates, tomorrow) {
        val tStart = tomorrow.atStartOfDay(zone).toInstant().toEpochMilli()
        val tEnd = tomorrow.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrowDow = tomorrow.dayOfWeek.value
        buildList {
            prodState.monthCalendarEvents
                .filter { it.startMs < tEnd && it.endMs > tStart }
                .forEach { ev ->
                    val prefix = if (ev.allDay) "Seharian" else Formatters.timeOnly(ev.startMs)
                    add("$prefix · ${ev.title}")
                }
            prodState.allTodos
                .filter { !it.isCompleted && it.timeBlockStartEpochMs != null }
                .filter { Instant.ofEpochMilli(it.timeBlockStartEpochMs!!).atZone(zone).toLocalDate() == tomorrow }
                .forEach { td ->
                    add("${Formatters.timeOnly(td.timeBlockStartEpochMs!!)} · ${td.title}")
                }
            prodState.activeReminders
                .filter { Instant.ofEpochMilli(it.triggerAtEpochMs).atZone(zone).toLocalDate() == tomorrow }
                .forEach { rem ->
                    add("${Formatters.timeOnly(rem.triggerAtEpochMs)} · ${rem.title}")
                }
            workoutTemplates
                .filter { TemplateExerciseCodec.parseScheduledDays(it.scheduledDaysCsv).contains(tomorrowDow) }
                .forEach { tpl ->
                    add("Gym · ${tpl.name}")
                }
        }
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!isNotificationListenerActive) {
            item(key = "notif_warning") {
                CleanCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenNotificationAccessSettings
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = noticeColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Deteksi notifikasi bank belum aktif · Ketuk untuk aktifkan",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (enabledWidgets.isEmpty()) {
            item(key = "empty_dashboard") {
                CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenCustomizerSheet) {
                    Text("Dashboard Kosong", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Ketuk di sini atau ikon Kustomisasi di kanan atas untuk memilih tampilan dari Keuangan, Vault, VPN, AI, Olahraga, maupun Kerja.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        enabledWidgets.forEach { widget ->
            when (widget) {
                DashboardWidgetType.HERO_BALANCE -> item(key = "w_hero") {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Total Saldo",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(
                                onClick = onTogglePrivacy,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.hideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "Sembunyikan Saldo",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = Formatters.rupiah(state.totalBalance, hide = state.hideBalances),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.clickable(onClick = onOpenWallets)
                        )
                        if (state.totalAllocatedSavings > 0L) {
                            Text(
                                text = "Dana bebas: ${Formatters.rupiah(state.freeCashBalance, hide = state.hideBalances)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { activeDrilldown = DrilldownPeriod.EXPENSE_TODAY }
                            ) {
                                Text(
                                    text = "Keluar Hari Ini (${todayExpenses.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = Formatters.rupiah(state.todayExpense, hide = state.hideBalances),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1
                                )
                            }

                            VerticalDivider(
                                modifier = Modifier.fillMaxHeight().padding(horizontal = 12.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { activeDrilldown = DrilldownPeriod.INCOME_MONTH }
                            ) {
                                Text(
                                    text = "Pemasukan Bulan Ini",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = Formatters.rupiah(state.monthIncome, hide = state.hideBalances),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = positiveColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                DashboardWidgetType.WALLET_POCKETS -> item(key = "w_pockets") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Dompet & Kartu Terhubung",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Kelola →",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable(onClick = onOpenWallets)
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.wallets, key = { it.id }) { w ->
                                val card = VaultOcrBridge.findPreviewForWallet(cardPreviews, w.id, w.name)
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(156.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable(onClick = onOpenWallets)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = w.name,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (card != null) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Key,
                                                    contentDescription = "Terhubung Vault",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = Formatters.rupiah(w.balance, hide = state.hideBalances),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = card?.maskedNumber?.ifBlank { "Kartu Vault" } ?: "Belum ada kartu",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (card != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                DashboardWidgetType.BUDGET_RADAR -> item(key = "w_budget") {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CleanCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = { activeDrilldown = DrilldownPeriod.EXPENSE_WEEK }
                        ) {
                            Text("Minggu Ini", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = Formatters.rupiah(state.weekExpense, hide = state.hideBalances),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { weekProgress },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = if (weekRemaining >= 0L) MaterialTheme.colorScheme.primary else negativeColor,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (weekRemaining >= 0L) "Sisa ${Formatters.rupiah(weekRemaining, hide = state.hideBalances)}"
                                else "Lewat ${Formatters.rupiah(abs(weekRemaining), hide = state.hideBalances)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (weekRemaining >= 0L) positiveColor else negativeColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        CleanCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = { activeDrilldown = DrilldownPeriod.EXPENSE_MONTH }
                        ) {
                            Text("Bulan Ini", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = Formatters.rupiah(state.monthExpense, hide = state.hideBalances),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { monthProgress },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = if (monthRemaining >= 0L) MaterialTheme.colorScheme.primary else negativeColor,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (monthRemaining >= 0L) "Sisa ${Formatters.rupiah(monthRemaining, hide = state.hideBalances)}"
                                else "Lewat ${Formatters.rupiah(abs(monthRemaining), hide = state.hideBalances)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (monthRemaining >= 0L) positiveColor else negativeColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                DashboardWidgetType.PENDING_FINANCE -> {
                    if (state.pendingConfirmations.isNotEmpty() || state.unsettledReceivableTotal > 0L) {
                        item(key = "w_pending") {
                            CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onViewAllTransactions) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (state.pendingConfirmations.isNotEmpty()) {
                                                "${state.pendingConfirmations.size} Transaksi Menunggu Konfirmasi"
                                            } else {
                                                "Talangan Belum Lunas"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (state.pendingConfirmations.isNotEmpty()) {
                                                "Ketuk untuk memilih kategori pembelian di tab Keuangan"
                                            } else {
                                                "Total piutang: ${Formatters.rupiah(state.unsettledReceivableTotal, hide = state.hideBalances)}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "Buka →",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = noticeColor,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                DashboardWidgetType.AI_QUICK -> item(key = "w_ai") {
                    CleanCard(modifier = Modifier.fillMaxWidth(), onClick = { onOpenAi(null) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("Life OS AI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Tanya, scan struk/kartu, atau jalankan perintah otomatis",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                DashboardWidgetType.VAULT_SHORTCUT -> item(key = "w_vault") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CleanCard(
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenVault(0) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Brankas Sandi", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Password, 2FA & Wi-Fi",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CleanCard(
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenVault(1) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Dompet Kartu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (cardPreviews.isNotEmpty()) "${cardPreviews.size} kartu bank & ID" else "KTP, SIM, ASN & ATM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                DashboardWidgetType.VPN_STATUS -> item(key = "w_vpn") {
                    CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenVpn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (vpnState.isRunning) positiveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Quantum VPN", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (vpnState.isRunning) "Aktif & Terlindungi (${vpnState.activeKind.shortBadge})" else "Nonaktif · Ketuk untuk mengaktifkan proteksi",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (vpnState.isRunning) positiveColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = if (vpnState.isRunning) positiveColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = if (vpnState.isRunning) "ON" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (vpnState.isRunning) positiveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                DashboardWidgetType.GYM_HEALTH -> item(key = "w_gym") {
                    val health = gymState.todayHealth
                    val todayRoutine = gymState.todayTemplates.firstOrNull()?.name ?: "Istirahat / Latihan Bebas"
                    CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenGym) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Olahraga & Kesehatan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = "${gymState.sessionsThisWeek}/${gymState.weeklyTargetSessions} sesi minggu ini",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Jadwal hari ini: $todayRoutine",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        if (health != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${health.steps} langkah · ${health.caloriesKcal} kkal" +
                                    (if (health.sleepMinutes > 0) " · Tidur ${health.sleepMinutes / 60}j ${health.sleepMinutes % 60}m" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                DashboardWidgetType.WORK_AGENDA -> item(key = "w_work_agenda") {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CleanCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = onOpenTodos
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Tugas Aktif", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${activeTodosSummary.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(6.dp))
                            if (activeTodosSummary.isEmpty()) {
                                Text("Semua tugas selesai.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                activeTodosSummary.take(3).forEach { td ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    ) {
                                        Checkbox(
                                            checked = td.isCompleted,
                                            onCheckedChange = { onToggleTodo(td) },
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = td.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        CleanCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onClick = { onOpenTomorrowCalendar(tomorrow) }
                        ) {
                            Text("Agenda Besok", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(tomorrow.format(tomorrowHeaderFmt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            if (tomorrowAgendaLines.isEmpty()) {
                                Text("Jadwal kosong.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                tomorrowAgendaLines.take(3).forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                DashboardWidgetType.WORK_JDIH_EMP -> item(key = "w_work_stats") {
                    CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenWork) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.WorkOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Ruang Kerja (Work OS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${workState.jdihDocuments.size} Dokumen JDIH · ${workState.employees.size} Data Pegawai",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text("Buka →", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                DashboardWidgetType.RECENT_TX -> item(key = "w_recent_tx") {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pengeluaran Terakhir", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (state.allTransactions.isNotEmpty()) {
                                TextButton(onClick = onViewAllTransactions) { Text("Semua") }
                            }
                        }
                        if (lastThreeExpenses.isEmpty()) {
                            Text(
                                text = "Belum ada pengeluaran tercatat.",
                                style = MaterialTheme.typography.bodySmall,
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
        }
    }

    // Sheet Kustomisasi Dashboard Lintas Modul (Tampilkan / Sembunyikan / Urutkan)
    if (showCustomizerSheet) {
        var editableList by remember(dashboardConfigRaw) { mutableStateOf(widgetItems) }
        ModalBottomSheet(
            onDismissRequest = onDismissCustomizerSheet,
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
                        Text("Kustomisasi Dashboard", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Pilih & atur urutan tampilan dari seluruh modul aplikasi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            editableList = DashboardWidgetType.parseConfig(DashboardWidgetType.DEFAULT_CONFIG)
                            onSaveDashboardConfig(DashboardWidgetType.DEFAULT_CONFIG)
                        }
                    ) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset Default")
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(editableList, key = { _, pair -> pair.first.name }) { idx, (type, enabled) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(type.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(type.moduleLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val next = editableList.toMutableList()
                                        val tmp = next[idx - 1]
                                        next[idx - 1] = next[idx]
                                        next[idx] = tmp
                                        editableList = next
                                        onSaveDashboardConfig(DashboardWidgetType.encodeConfig(next))
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "Naikkan", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    enabled = idx < editableList.lastIndex,
                                    onClick = {
                                        val next = editableList.toMutableList()
                                        val tmp = next[idx + 1]
                                        next[idx + 1] = next[idx]
                                        next[idx] = tmp
                                        editableList = next
                                        onSaveDashboardConfig(DashboardWidgetType.encodeConfig(next))
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, contentDescription = "Turunkan", modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { checked ->
                                        val next = editableList.toMutableList()
                                        next[idx] = type to checked
                                        editableList = next
                                        onSaveDashboardConfig(DashboardWidgetType.encodeConfig(next))
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Bottom Sheet Drilldown Transaksi
    activeDrilldown?.let { period ->
        val (sheetTitle, sheetTxs, onEditLimitAction) = when (period) {
            DrilldownPeriod.INCOME_MONTH -> Triple("Pemasukan Bulan Ini", monthIncomes, null)
            DrilldownPeriod.EXPENSE_TODAY -> Triple("Pengeluaran Hari Ini", todayExpenses, null)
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
