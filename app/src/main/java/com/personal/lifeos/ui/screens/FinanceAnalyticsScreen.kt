package com.personal.lifeos.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun FinanceAnalyticsScreen(state: FinanceUiState) {
    val dark = isSystemInDarkTheme()
    val posColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negColor = if (dark) RedNegativeDark else RedNegativeLight
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    val catNameMap = remember(state.categories) { state.categories.associate { it.id to it.name } }
    val sortedCats = remember(state.categorySpentThisMonth) {
        state.categorySpentThisMonth.entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
    }

    val dayOfMonth = LocalDate.now().dayOfMonth.coerceAtLeast(1)
    val dailyAverage = state.monthExpense / dayOfMonth
    val monthDiff = state.monthExpense - state.lastMonthExpense

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Perbandingan Bulan Ini vs Bulan Lalu & Rata-Rata Harian
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Ringkasan Analitik Bulan Ini", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Rata-rata / Hari",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = Formatters.rupiah(dailyAverage, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Bulan Lalu",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = Formatters.rupiah(state.lastMonthExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
                if (state.lastMonthExpense > 0L) {
                    Spacer(Modifier.height(8.dp))
                    val pctDiff = ((abs(monthDiff) * 100L) / state.lastMonthExpense).toInt()
                    val isHigher = monthDiff > 0L
                    Text(
                        text = if (isHigher) {
                            "Pengeluaran naik $pctDiff% (${Formatters.rupiah(abs(monthDiff), hide = state.hideBalances)}) dibanding total bulan lalu."
                        } else {
                            "Lebih hemat $pctDiff% (${Formatters.rupiah(abs(monthDiff), hide = state.hideBalances)}) dibanding total bulan lalu."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isHigher) negColor else posColor
                    )
                }
                Spacer(Modifier.height(6.dp))
                val netCashflow = state.monthIncome - state.monthExpense
                Text(
                    text = "Cashflow Bersih Bulan Ini: ${if (netCashflow >= 0) "+" else ""}${Formatters.rupiah(netCashflow, hide = state.hideBalances)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (netCashflow >= 0) posColor else negColor
                )
            }
        }

        // 2. Grafik Batang 7 Hari Terakhir
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Tren Pengeluaran 7 Hari Terakhir", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val points = state.dailyExpenseLast7Days
                val maxVal = (points.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                ) {
                    if (points.isEmpty()) return@Canvas
                    val slotW = size.width / points.size
                    val barW = (slotW * 0.48f).coerceAtMost(36.dp.toPx())
                    for ((idx, item) in points.withIndex()) {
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
                    points.forEach { (dayLabel, amt) ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (state.hideBalances) "•" else if (amt >= 1_000_000L) "${amt / 1_000_000}jt" else if (amt >= 1_000L) "${amt / 1_000}k" else "0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // 3. Breakdown Persentase Kategori Bulan Ini
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Distribusi Kategori Bulan Ini", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                if (sortedCats.isEmpty()) {
                    Text(
                        text = "Belum ada pengeluaran pribadi tercatat bulan ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val totalExp = state.monthExpense.coerceAtLeast(1L)
                    sortedCats.forEachIndexed { idx, (catId, spent) ->
                        val pct = ((spent * 100L) / totalExp).toInt()
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${catNameMap[catId] ?: catId} ($pct%)",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                )
                                Text(
                                    text = Formatters.rupiah(spent, hide = state.hideBalances),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (spent.toFloat() / totalExp.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                strokeCap = StrokeCap.Round
                            )
                        }
                        if (idx < sortedCats.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 4. Top 5 Merchant Bulan Ini
        if (state.topMerchantsThisMonth.isNotEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Top 5 Merchant Terbesar Bulan Ini", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    state.topMerchantsThisMonth.forEachIndexed { idx, (merchant, sum) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. $merchant",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = Formatters.rupiah(sum, hide = state.hideBalances),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (idx < state.topMerchantsThisMonth.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}
