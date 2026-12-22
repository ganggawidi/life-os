package com.personal.lifeos.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.CleanDatePickerModal
import com.personal.lifeos.ui.components.TransactionRowItem
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private enum class AnalyticsRangePreset(val label: String) {
    THIS_MONTH("Bulan Ini"),
    LAST_7_DAYS("7 Hari"),
    TODAY("Hari Ini"),
    MONTHS_AGO_1("1 Bln Lalu"),
    MONTHS_AGO_2("2 Bln Lalu"),
    MONTHS_AGO_3("3 Bln Lalu"),
    MONTHS_AGO_6("6 Bln Lalu"),
    SINGLE_DATE("Pilih Tanggal"),
    CUSTOM_RANGE("Rentang Tanggal")
}

private val CATEGORY_PALETTE_LIGHT = listOf(
    Color(0xFF18181B),
    Color(0xFF059669),
    Color(0xFF2563EB),
    Color(0xFFD97706),
    Color(0xFF7C3AED),
    Color(0xFFDC2626),
    Color(0xFF0891B2),
    Color(0xFF52525B)
)

private val CATEGORY_PALETTE_DARK = listOf(
    Color(0xFFFAFAFA),
    Color(0xFF34D399),
    Color(0xFF60A5FA),
    Color(0xFFFBBF24),
    Color(0xFFA78BFA),
    Color(0xFFF87171),
    Color(0xFF22D3EE),
    Color(0xFFA1A1AA)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceAnalyticsScreen(
    state: FinanceUiState,
    onEditTransaction: (TransactionEntity) -> Unit = {}
) {
    val dark = isSystemInDarkTheme()
    val posColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negColor = if (dark) RedNegativeDark else RedNegativeLight
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val palette = if (dark) CATEGORY_PALETTE_DARK else CATEGORY_PALETTE_LIGHT

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)

    var preset by remember { mutableStateOf(AnalyticsRangePreset.THIS_MONTH) }
    var singleDate by remember { mutableStateOf(today) }
    var customStart by remember { mutableStateOf(today.minusDays(29)) }
    var customEnd by remember { mutableStateOf(today) }
    var selectedWalletId by remember { mutableStateOf("ALL") }
    var selectedCategoryId by remember { mutableStateOf("ALL") }

    var showSingleDatePicker by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var showEndDatePicker by remember { mutableStateOf(false) }
    var showGlossaryDialog by remember { mutableStateOf(false) }
    var drilldownCategoryId by remember { mutableStateOf<String?>(null) }

    val (rangeStart, rangeEnd) = remember(preset, singleDate, customStart, customEnd, today) {
        when (preset) {
            AnalyticsRangePreset.TODAY -> today to today
            AnalyticsRangePreset.LAST_7_DAYS -> today.minusDays(6) to today
            AnalyticsRangePreset.THIS_MONTH -> today.withDayOfMonth(1) to today
            AnalyticsRangePreset.MONTHS_AGO_1 -> {
                val ym = YearMonth.from(today).minusMonths(1)
                ym.atDay(1) to ym.atEndOfMonth()
            }
            AnalyticsRangePreset.MONTHS_AGO_2 -> {
                val ym = YearMonth.from(today).minusMonths(2)
                ym.atDay(1) to ym.atEndOfMonth()
            }
            AnalyticsRangePreset.MONTHS_AGO_3 -> today.minusMonths(3).withDayOfMonth(1) to today
            AnalyticsRangePreset.MONTHS_AGO_6 -> today.minusMonths(6).withDayOfMonth(1) to today
            AnalyticsRangePreset.SINGLE_DATE -> singleDate to singleDate
            AnalyticsRangePreset.CUSTOM_RANGE -> {
                if (customStart.isAfter(customEnd)) customEnd to customStart else customStart to customEnd
            }
        }
    }

    val dayCount = (ChronoUnit.DAYS.between(rangeStart, rangeEnd) + 1L).coerceAtLeast(1L)
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID")) }
    val dayAxisFmt = remember { DateTimeFormatter.ofPattern("d/M", Locale("id", "ID")) }
    val monthAxisFmt = remember { DateTimeFormatter.ofPattern("MMM", Locale("id", "ID")) }

    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val catNameMap = remember(state.categories) { state.categories.associate { it.id to it.name } }
    val expenseCategories = remember(state.categories) { state.categories.filter { it.type == TxType.EXPENSE } }

    // Transaksi dalam rentang waktu & dompet (untuk pemasukan & pengeluaran)
    val rangeWalletTxs = remember(state.allTransactions, rangeStart, rangeEnd, selectedWalletId) {
        state.allTransactions.filter { tx ->
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            val inRange = !d.isBefore(rangeStart) && !d.isAfter(rangeEnd)
            val walletOk = selectedWalletId == "ALL" || tx.walletId == selectedWalletId || tx.targetWalletId == selectedWalletId
            inRange && walletOk
        }
    }

    // Pengeluaran terfilter penuh (waktu + dompet + kategori)
    val filteredExpenses = remember(rangeWalletTxs, selectedCategoryId) {
        rangeWalletTxs.filter { tx ->
            tx.type == TxType.EXPENSE &&
                (selectedCategoryId == "ALL" || tx.categoryId == selectedCategoryId)
        }
    }

    val totalExpense = remember(filteredExpenses) { filteredExpenses.sumOf { it.amount } }
    val totalIncome = remember(rangeWalletTxs) {
        rangeWalletTxs.filter { it.type == TxType.INCOME }.sumOf { it.amount }
    }
    val dailyAverage = totalExpense / dayCount
    val netCashflow = totalIncome - totalExpense

    // Data Distribusi Kategori (menggunakan semua pengeluaran di rentang & dompet agar dashboard kategori selalu informatif)
    val allRangeExpenses = remember(rangeWalletTxs) {
        rangeWalletTxs.filter { it.type == TxType.EXPENSE }
    }
    val categoryGroups = remember(allRangeExpenses) {
        allRangeExpenses.groupBy { it.categoryId }
            .map { (catId, list) -> Triple(catId, list.sumOf { it.amount }, list) }
            .sortedByDescending { it.second }
    }
    val totalAllRangeExpense = remember(allRangeExpenses) { allRangeExpenses.sumOf { it.amount } }

    // Data Grafik Dinamis sesuai panjang rentang waktu
    val chartPoints = remember(filteredExpenses, rangeStart, rangeEnd, dayCount) {
        when {
            dayCount <= 14L -> {
                val map = filteredExpenses.groupBy {
                    Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()
                }.mapValues { (_, list) -> list.sumOf { it.amount } }
                (0 until dayCount.toInt()).map { offset ->
                    val d = rangeStart.plusDays(offset.toLong())
                    d.format(dayAxisFmt) to (map[d] ?: 0L)
                }
            }
            dayCount <= 45L -> {
                val bucketDays = ((dayCount + 6L) / 7L).coerceAtLeast(2L)
                val points = mutableListOf<Pair<String, Long>>()
                var cursor = rangeStart
                while (!cursor.isAfter(rangeEnd)) {
                    val bucketEnd = cursor.plusDays(bucketDays - 1L).let { if (it.isAfter(rangeEnd)) rangeEnd else it }
                    val sum = filteredExpenses.filter { tx ->
                        val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
                        !d.isBefore(cursor) && !d.isAfter(bucketEnd)
                    }.sumOf { it.amount }
                    points.add("${cursor.dayOfMonth}/${cursor.monthValue}" to sum)
                    cursor = bucketEnd.plusDays(1)
                }
                points
            }
            else -> {
                val startYm = YearMonth.from(rangeStart)
                val endYm = YearMonth.from(rangeEnd)
                val map = filteredExpenses.groupBy {
                    YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone))
                }.mapValues { (_, list) -> list.sumOf { it.amount } }
                val points = mutableListOf<Pair<String, Long>>()
                var cursor = startYm
                while (!cursor.isAfter(endYm)) {
                    points.add(cursor.atDay(1).format(monthAxisFmt) to (map[cursor] ?: 0L))
                    cursor = cursor.plusMonths(1)
                }
                points
            }
        }
    }

    val topMerchants = remember(filteredExpenses) {
        filteredExpenses
            .groupBy { it.merchant.trim().ifBlank { "Lainnya" } }
            .map { (m, list) -> Triple(m, list.sumOf { it.amount }, list.size) }
            .sortedByDescending { it.second }
            .take(5)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Panel Filter Waktu, Dompet & Kategori
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Filter Analitik Keuangan", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))

                Text("Periode Waktu", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AnalyticsRangePreset.entries) { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(p.label) }
                        )
                    }
                }

                if (preset == AnalyticsRangePreset.SINGLE_DATE) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showSingleDatePicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tanggal: ${singleDate.format(shortDateFmt)}")
                    }
                } else if (preset == AnalyticsRangePreset.CUSTOM_RANGE) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { showStartDatePicker = true }, modifier = Modifier.weight(1f)) {
                            Text("Dari: ${customStart.format(dayAxisFmt)}")
                        }
                        OutlinedButton(onClick = { showEndDatePicker = true }, modifier = Modifier.weight(1f)) {
                            Text("Sampai: ${customEnd.format(dayAxisFmt)}")
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("Sumber Dompet", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedWalletId == "ALL",
                            onClick = { selectedWalletId = "ALL" },
                            label = { Text("Semua Dompet") }
                        )
                    }
                    items(state.wallets, key = { it.id }) { w ->
                        FilterChip(
                            selected = selectedWalletId == w.id,
                            onClick = { selectedWalletId = w.id },
                            label = { Text(w.name) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("Kategori Pengeluaran", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategoryId == "ALL",
                            onClick = { selectedCategoryId = "ALL" },
                            label = { Text("Semua Kategori") }
                        )
                    }
                    items(expenseCategories, key = { it.id }) { cat ->
                        FilterChip(
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = cat.id },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }
        }

        // 2. Ringkasan Periode & Penjelasan Istilah
        item {
            val rangeLabel = if (rangeStart == rangeEnd) {
                rangeStart.format(shortDateFmt)
            } else {
                "${rangeStart.format(shortDateFmt)} – ${rangeEnd.format(shortDateFmt)} ($dayCount hari)"
            }
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ringkasan Periode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = rangeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showGlossaryDialog = true }) {
                        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Istilah")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Total Pengeluaran", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = Formatters.rupiah(totalExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("Total Pemasukan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = Formatters.rupiah(totalIncome, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = posColor
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Rata-rata / Hari", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = Formatters.rupiah(dailyAverage, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("Cashflow Bersih", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "${if (netCashflow >= 0) "+" else ""}${Formatters.rupiah(netCashflow, hide = state.hideBalances)}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (netCashflow >= 0) posColor else negColor
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (netCashflow >= 0) {
                        "Cashflow Bersih = Pemasukan − Pengeluaran (Surplus: uang bertambah pada periode ini)."
                    } else {
                        "Cashflow Bersih = Pemasukan − Pengeluaran (Defisit: pengeluaran lebih besar dari pemasukan)."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 3. Diagram Tren Pengeluaran Dinamis Sesuai Rentang Filter
        item {
            val chartSubtitle = when {
                dayCount <= 14L -> "Pengeluaran per hari pada rentang terpilih"
                dayCount <= 45L -> "Pengeluaran per blok hari pada rentang terpilih"
                else -> "Pengeluaran per bulan pada rentang terpilih"
            }
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Diagram Tren Pengeluaran", style = MaterialTheme.typography.titleMedium)
                Text(chartSubtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))

                val maxVal = (chartPoints.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                ) {
                    if (chartPoints.isEmpty()) return@Canvas
                    val slotW = size.width / chartPoints.size
                    val barW = (slotW * 0.50f).coerceAtMost(36.dp.toPx())
                    for ((idx, item) in chartPoints.withIndex()) {
                        val ratio = (item.second.toFloat() / maxVal.toFloat()).coerceIn(0.03f, 1f)
                        val barH = if (item.second == 0L) 4.dp.toPx() else size.height * ratio
                        val left = idx * slotW + (slotW - barW) / 2f
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset(left, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(6.dp.toPx())
                        )
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(left, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(6.dp.toPx())
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    chartPoints.forEach { (label, amt) ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                            Text(
                                text = if (state.hideBalances) "•"
                                else if (amt >= 1_000_000L) "${amt / 1_000_000}jt"
                                else if (amt >= 1_000L) "${amt / 1_000}k"
                                else "0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 4. Dashboard Kategori Pengeluaran + Distribusi Interaktif (Klik untuk Lihat Rincian!)
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Dashboard Kategori Pengeluaran", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Ketuk kategori di bawah untuk melihat daftar lengkap pengeluarannya",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                if (categoryGroups.isEmpty()) {
                    Text(
                        text = "Belum ada pengeluaran pribadi pada periode dan dompet yang dipilih.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val topCat = categoryGroups.first()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1.4f)) {
                            Text("Kategori Terbesar", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = catNameMap[topCat.first] ?: topCat.first,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(modifier = Modifier.weight(0.8f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Aktif", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${categoryGroups.size} kat", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                        Column(modifier = Modifier.weight(0.8f), horizontalAlignment = Alignment.End) {
                            Text("Transaksi", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${allRangeExpenses.size}x", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Stacked Proportion Bar
                    val denom = totalAllRangeExpense.coerceAtLeast(1L).toFloat()
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                    ) {
                        var x = 0f
                        categoryGroups.forEachIndexed { idx, (_, sum, _) ->
                            val w = (sum.toFloat() / denom) * size.width
                            if (w > 1f) {
                                drawRoundRect(
                                    color = palette[idx % palette.size],
                                    topLeft = Offset(x, 0f),
                                    size = Size(w.coerceAtMost(size.width - x), size.height),
                                    cornerRadius = CornerRadius(4.dp.toPx())
                                )
                                x += w
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    categoryGroups.forEachIndexed { idx, (catId, spent, txList) ->
                        val pct = ((spent * 100L) / totalAllRangeExpense.coerceAtLeast(1L)).toInt()
                        val dotColor = palette[idx % palette.size]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { drilldownCategoryId = catId }
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = catNameMap[catId] ?: catId,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$pct% · ${txList.size} transaksi",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = Formatters.rupiah(spent, hide = state.hideBalances),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = "Lihat rincian",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (spent.toFloat() / denom).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = dotColor,
                                trackColor = trackColor,
                                strokeCap = StrokeCap.Round
                            )
                        }
                        if (idx < categoryGroups.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 5. Top 5 Merchant Terbesar pada Rentang Terpilih
        if (topMerchants.isNotEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Top 5 Merchant pada Periode Ini", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    topMerchants.forEachIndexed { idx, (merchant, sum, count) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "${idx + 1}. $merchant",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = "$count transaksi",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = Formatters.rupiah(sum, hide = state.hideBalances),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (idx < topMerchants.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    // Modal Bottom Sheet Rincian Pengeluaran Saat Kategori di Distribusi Diklik
    drilldownCategoryId?.let { catId ->
        val catTxs = remember(allRangeExpenses, catId) {
            allRangeExpenses.filter { it.categoryId == catId }.sortedByDescending { it.occurredAt }
        }
        val catTitle = catNameMap[catId] ?: catId
        val catTotal = catTxs.sumOf { it.amount }

        ModalBottomSheet(
            onDismissRequest = { drilldownCategoryId = null },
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
                Text(catTitle, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${catTxs.size} pengeluaran · Total ${Formatters.rupiah(catTotal, hide = state.hideBalances)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    itemsIndexed(catTxs, key = { _, t -> t.id }) { idx, tx ->
                        val currentDay = Formatters.dayHeader(tx.occurredAt)
                        val showHeader = idx == 0 || Formatters.dayHeader(catTxs[idx - 1].occurredAt) != currentDay
                        Column {
                            if (showHeader) {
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
                                categoryMap = catNameMap,
                                hideBalances = state.hideBalances,
                                onClick = {
                                    drilldownCategoryId = null
                                    onEditTransaction(tx)
                                }
                            )
                            if (idx < catTxs.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Dialog Kamus Istilah Keuangan
    if (showGlossaryDialog) {
        AlertDialog(
            onDismissRequest = { showGlossaryDialog = false },
            title = { Text("Penjelasan Istilah Keuangan") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlossaryItem(
                        term = "Cashflow Bersih (Arus Kas Bersih)",
                        desc = "Selisih antara Total Pemasukan dikurangi Total Pengeluaran pada periode yang dipilih. Jika positif (+ / hijau) artinya Anda surplus (menabung); jika negatif (- / merah) artinya pengeluaran lebih besar dari pemasukan."
                    )
                    GlossaryItem(
                        term = "Rata-rata / Hari",
                        desc = "Total pengeluaran pribadi dibagi jumlah hari pada rentang tanggal yang sedang difilter."
                    )
                    GlossaryItem(
                        term = "Distribusi Kategori",
                        desc = "Porsi persentase tiap kategori belanja terhadap total pengeluaran Anda. Ketuk salah satu kategori untuk melihat seluruh transaksi di dalamnya."
                    )
                    GlossaryItem(
                        term = "Transfer Internal",
                        desc = "Perpindahan uang antar rekening/e-wallet milik Anda sendiri (misal BCA ke BRImo atau Top Up GoPay). Tidak dihitung sebagai pengeluaran."
                    )
                    GlossaryItem(
                        term = "Talangan (Piutang)",
                        desc = "Uang yang Anda bayarkan sementara untuk teman/kantor yang akan diganti. Memotong saldo dompet, tetapi tidak mengurangi kuota pengeluaran pribadi."
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showGlossaryDialog = false }) {
                    Text("Mengerti")
                }
            }
        )
    }

    if (showSingleDatePicker) {
        CleanDatePickerModal(
            initialDate = singleDate,
            onDismiss = { showSingleDatePicker = false },
            onDateSelected = { singleDate = it }
        )
    }
    if (showStartDatePicker) {
        CleanDatePickerModal(
            initialDate = customStart,
            onDismiss = { showStartDatePicker = false },
            onDateSelected = { customStart = it }
        )
    }
    if (showEndDatePicker) {
        CleanDatePickerModal(
            initialDate = customEnd,
            onDismiss = { showEndDatePicker = false },
            onDateSelected = { customEnd = it }
        )
    }
}

@Composable
private fun GlossaryItem(term: String, desc: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = term,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        )
        Text(
            text = desc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
