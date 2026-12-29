package com.personal.lifeos.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.ai.GeminiClient
import com.personal.lifeos.data.FinanceCategoryCatalog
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
import kotlinx.coroutines.launch

private enum class AnalyticsRangePreset(val label: String) {
    THIS_MONTH("Bulan Ini"),
    LAST_7_DAYS("7 Hari"),
    TODAY("Hari Ini"),
    MONTHS_AGO_1("1 Bln Lalu"),
    MONTHS_AGO_2("2 Bln Lalu"),
    MONTHS_AGO_3("3 Bln Lalu"),
    MONTHS_AGO_6("6 Bln Lalu"),
    SINGLE_DATE("Tanggal"),
    CUSTOM_RANGE("Rentang")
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as? LifeOsApp

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)

    var preset by remember { mutableStateOf(AnalyticsRangePreset.THIS_MONTH) }
    var singleDate by remember { mutableStateOf(today) }
    var customStart by remember { mutableStateOf(today.minusDays(29)) }
    var customEnd by remember { mutableStateOf(today) }
    var selectedWalletId by remember { mutableStateOf("ALL") }
    var selectedCategoryId by remember { mutableStateOf("ALL") }

    var showFilterSheet by remember { mutableStateOf(false) }
    var showSingleDatePicker by remember { mutableStateOf(false) }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var showEndDatePicker by remember { mutableStateOf(false) }
    var showGlossaryDialog by remember { mutableStateOf(false) }
    var drilldownCategoryId by remember { mutableStateOf<String?>(null) }

    // AI Analyzer state embedded inside Finance tab
    var aiAnalysisText by remember { mutableStateOf("") }
    var aiQuestionDraft by remember { mutableStateOf("") }
    var isAnalyzingAi by remember { mutableStateOf(false) }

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

    val walletMap = remember(state.wallets) { state.wallets.associate { it.id to it.name } }
    val expenseCategories = remember(state.categories) {
        FinanceCategoryCatalog.activeExpenseCategories(state.categories)
    }
    val categoryMap = remember(state.categories, expenseCategories) {
        val base = state.categories.associate { it.id to FinanceCategoryCatalog.displayNameForCategory(it) }.toMutableMap()
        expenseCategories.forEach { base[it.id] = it.name }
        base["cat_subscription"] = "Langganan"
        base["cat_bills"] = "Langganan"
        base
    }

    val filteredTxs = remember(state.allTransactions, rangeStart, rangeEnd, selectedWalletId, selectedCategoryId) {
        state.allTransactions.filter { tx ->
            if (tx.type == TxType.TRANSFER) return@filter false
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            val inRange = !d.isBefore(rangeStart) && !d.isAfter(rangeEnd)
            val walletOk = selectedWalletId == "ALL" || tx.walletId == selectedWalletId
            val normCat = FinanceCategoryCatalog.normalizeCategoryId(tx.categoryId)
            val catOk = selectedCategoryId == "ALL" || normCat == selectedCategoryId || tx.categoryId == selectedCategoryId
            inRange && walletOk && catOk
        }
    }

    val expenseTxs = remember(filteredTxs) { filteredTxs.filter { it.type == TxType.EXPENSE } }
    val totalExpense = remember(expenseTxs) { expenseTxs.sumOf { it.amount } }
    val totalIncome = remember(filteredTxs) { filteredTxs.filter { it.type == TxType.INCOME }.sumOf { it.amount } }
    val netCashflow = totalIncome - totalExpense
    val spanDays = (ChronoUnit.DAYS.between(rangeStart, rangeEnd) + 1L).coerceAtLeast(1L)
    val dailyAvg = totalExpense / spanDays
    val savingsRatePct = if (totalIncome > 0L) (((totalIncome - totalExpense) * 100L) / totalIncome).toInt().coerceIn(-99, 100) else 0

    // Distribusi per kategori (dinormalisasi ke kategori sederhana)
    val categoryBreakdown = remember(expenseTxs) {
        expenseTxs
            .groupBy { FinanceCategoryCatalog.normalizeCategoryId(it.categoryId) }
            .map { (catId, list) -> Triple(catId, list.sumOf { it.amount }, list.size) }
            .sortedByDescending { it.second }
    }

    // Top keterangan pembelian (bukan merchant/bank)
    val topDescriptions = remember(expenseTxs) {
        expenseTxs
            .groupBy { it.merchant.trim().ifBlank { "Transaksi" } }
            .map { (desc, list) -> Triple(desc, list.sumOf { it.amount }, list.size) }
            .sortedByDescending { it.second }
            .take(5)
    }

    // Tren diagram batang (Harian jika <= 31 hari, Bulanan jika > 31 hari)
    val trendBuckets = remember(expenseTxs, rangeStart, rangeEnd, spanDays) {
        val localeId = Locale("id", "ID")
        if (spanDays <= 31L) {
            val fmt = DateTimeFormatter.ofPattern(if (spanDays <= 7L) "EEE" else "d", localeId)
            val byDay = expenseTxs.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
            (0L until spanDays).map { offset ->
                val d = rangeStart.plusDays(offset)
                d.format(fmt) to (byDay[d]?.sumOf { it.amount } ?: 0L)
            }
        } else {
            val fmt = DateTimeFormatter.ofPattern("MMM", localeId)
            val byYm = expenseTxs.groupBy { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()) }
            val result = mutableListOf<Pair<String, Long>>()
            var cursor = YearMonth.from(rangeStart)
            val endYm = YearMonth.from(rangeEnd)
            while (!cursor.isAfter(endYm)) {
                result.add(cursor.format(fmt) to (byYm[cursor]?.sumOf { it.amount } ?: 0L))
                cursor = cursor.plusMonths(1)
            }
            result
        }
    }

    val dateLabelFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID")) }
    val rangeSummaryLabel = remember(preset, rangeStart, rangeEnd) {
        if (rangeStart == rangeEnd) rangeStart.format(dateLabelFmt)
        else "${rangeStart.format(dateLabelFmt)} - ${rangeEnd.format(dateLabelFmt)}"
    }
    val activeFilterCount = (if (selectedWalletId != "ALL") 1 else 0) + (if (selectedCategoryId != "ALL") 1 else 0)

    fun runFinanceAiAnalysis(customQuestion: String?) {
        val apiKey = app?.preferences?.geminiApiKey?.value.orEmpty()
        val orKey = app?.preferences?.openRouterApiKey?.value.orEmpty()
        if (apiKey.isBlank() && orKey.isBlank()) {
            aiAnalysisText = "API Key AI belum diisi. Atur OpenRouter atau Gemini API Key di Sistem & Pembaruan."
            return
        }
        isAnalyzingAi = true
        scope.launch {
            val breakdownText = categoryBreakdown.joinToString("\n") { (catId, amt, cnt) ->
                val pct = if (totalExpense > 0L) (amt * 100L / totalExpense).toInt() else 0
                "- ${categoryMap[catId] ?: catId}: Rp $amt ($pct%, $cnt transaksi)"
            }.ifBlank { "- Belum ada pengeluaran pada periode ini." }

            val topItemsText = topDescriptions.joinToString("\n") { (desc, amt, cnt) ->
                "- $desc: Rp $amt (${cnt}x)"
            }.ifBlank { "- Kosong" }

            val snapshot = """
                DATA ANALITIK KEUANGAN ($rangeSummaryLabel, $spanDays hari):
                - Total Pemasukan: Rp $totalIncome
                - Total Pengeluaran: Rp $totalExpense (${expenseTxs.size} transaksi)
                - Cashflow Bersih: Rp $netCashflow | Rata-rata Harian: Rp $dailyAvg
                - Target Mingguan: Rp ${state.weeklyExpenseLimit} | Target Bulanan: Rp ${state.monthlyExpenseLimit}
                Distribusi Kategori:
                $breakdownText
                Top Keterangan Pembelian:
                $topItemsText
            """.trimIndent()

            val prompt = if (!customQuestion.isNullOrBlank()) {
                customQuestion
            } else {
                "Analisis pola pengeluaran saya pada periode ini secara tajam dan singkat (3-4 poin): pos mana yang paling boros, apakah aman terhadap target, dan 2 aksi hemat paling konkret."
            }

            val res = GeminiClient.chatWithTools(
                apiKey = apiKey,
                userMessage = prompt,
                liveContextSnapshot = snapshot,
                recentHistory = emptyList(),
                provider = app?.preferences?.aiProvider?.value ?: "AUTO",
                openRouterApiKey = orKey,
                openRouterModel = app?.preferences?.openRouterModel?.value ?: com.personal.lifeos.ai.OpenRouterClient.DEFAULT_AGENT_MODEL,
                onPartialText = { partial -> aiAnalysisText = partial },
                toolExecutor = { _, _ -> org.json.JSONObject().put("status", "readonly") to null }
            )
            isAnalyzingAi = false
            aiAnalysisText = res.fold(
                onSuccess = { it.replyText },
                onFailure = { it.message ?: "Gagal menghubungi AI." }
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. SUPER COMPACT 1-ROW FILTER BAR (menghemat layar untuk infografis!)
        item(key = "compact_filter_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showFilterSheet = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Outlined.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "${preset.label} · $rangeSummaryLabel",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeFilterCount > 0) {
                                    Text(
                                        text = "$activeFilterCount filter aktif (Dompet/Kategori)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Ubah",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(onClick = { showGlossaryDialog = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Penjelasan Istilah",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. INFOGRAFIS 1: CASHFLOW VISUAL & RATIO BAR
        item(key = "infographic_cashflow") {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Pengeluaran ($rangeSummaryLabel)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = Formatters.rupiah(totalExpense, hide = state.hideBalances),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = negColor
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = (if (netCashflow >= 0L) posColor else negColor).copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = if (netCashflow >= 0L) "Surplus $savingsRatePct%" else "Defisit",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (netCashflow >= 0L) posColor else negColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Visual Income vs Expense Proportion Bar
                val totalFlow = (totalIncome + totalExpense).coerceAtLeast(1L)
                val incomeFrac = (totalIncome.toFloat() / totalFlow.toFloat()).coerceIn(0f, 1f)
                val expenseFrac = (totalExpense.toFloat() / totalFlow.toFloat()).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(99.dp))
                ) {
                    drawRoundRect(color = trackColor, size = size, cornerRadius = CornerRadius(12f, 12f))
                    if (totalIncome > 0L) {
                        drawRoundRect(
                            color = posColor,
                            size = Size(size.width * incomeFrac, size.height),
                            cornerRadius = CornerRadius(12f, 12f)
                        )
                    }
                    if (totalExpense > 0L) {
                        drawRoundRect(
                            color = negColor,
                            topLeft = Offset(size.width * incomeFrac, 0f),
                            size = Size(size.width * expenseFrac, size.height),
                            cornerRadius = CornerRadius(12f, 12f)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Pemasukan", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = Formatters.rupiah(totalIncome, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = posColor
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Rata-rata / Hari", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = Formatters.rupiah(dailyAvg, hide = state.hideBalances),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Cashflow Bersih", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "${if (netCashflow >= 0L) "+" else "-"}${Formatters.rupiah(kotlin.math.abs(netCashflow), hide = state.hideBalances)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (netCashflow >= 0L) posColor else negColor
                        )
                    }
                }
            }
        }

        // 3. AI ANALISIS PENGELUARAN (LANGSUNG DI TAB KEUANGAN)
        item(key = "embedded_ai_finance") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "AI Analisis Pengeluaran",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Button(
                            enabled = !isAnalyzingAi,
                            onClick = { runFinanceAiAnalysis(null) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            if (isAnalyzingAi) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Menganalisis...")
                            } else {
                                Text("Analisis Sekarang")
                            }
                        }
                    }

                    if (aiAnalysisText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            com.personal.lifeos.ui.components.RichMarkdownText(
                                markdown = aiAnalysisText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "Minta AI membedah kategori paling boros, tren harian, dan saran penghematan untuk periode $rangeSummaryLabel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = aiQuestionDraft,
                            onValueChange = { aiQuestionDraft = it },
                            placeholder = { Text("Tanya AI soal pengeluaran ini...", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            enabled = aiQuestionDraft.isNotBlank() && !isAnalyzingAi,
                            onClick = {
                                val q = aiQuestionDraft.trim()
                                aiQuestionDraft = ""
                                runFinanceAiAnalysis(q)
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Tanya AI")
                        }
                    }
                }
            }
        }

        // 4. INFOGRAFIS 2: DONUT CHART DISTRIBUSI KATEGORI (INTERAKTIF)
        item(key = "infographic_donut") {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Infografis Kategori", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Ketuk kategori untuk melihat rincian pembeliannya",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                if (categoryBreakdown.isEmpty()) {
                    Text(
                        text = "Belum ada pengeluaran pada rentang ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(136.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                                val strokePx = 22.dp.toPx()
                                var startAngle = -90f
                                categoryBreakdown.forEachIndexed { idx, (_, amt, _) ->
                                    val sweep = (amt.toFloat() / totalExpense.coerceAtLeast(1L).toFloat()) * 360f
                                    drawArc(
                                        color = palette[idx % palette.size],
                                        startAngle = startAngle,
                                        sweepAngle = (sweep - 2f).coerceAtLeast(1.5f),
                                        useCenter = false,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                                    )
                                    startAngle += sweep
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${expenseTxs.size}x",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Transaksi",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            categoryBreakdown.take(5).forEachIndexed { idx, (catId, amt, _) ->
                                val pct = ((amt * 100L) / totalExpense.coerceAtLeast(1L)).toInt()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { drilldownCategoryId = catId },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(palette[idx % palette.size])
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = categoryMap[catId] ?: catId,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(6.dp))

                    categoryBreakdown.forEachIndexed { idx, (catId, amt, cnt) ->
                        val ratio = (amt.toFloat() / totalExpense.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        val pct = (ratio * 100).toInt()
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
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${categoryMap[catId] ?: catId} ($cnt)",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${Formatters.rupiah(amt, hide = state.hideBalances)} · $pct%",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = dotColor,
                                trackColor = trackColor,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp))
                            )
                        }
                        if (idx < categoryBreakdown.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 5. INFOGRAFIS 3: TREN PENGELUARAN (BAR CHART)
        if (trendBuckets.isNotEmpty() && totalExpense > 0L) {
            item(key = "infographic_trend") {
                val maxBucket = trendBuckets.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                val peak = trendBuckets.maxByOrNull { it.second }
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (spanDays <= 31L) "Tren Harian" else "Tren Bulanan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (peak != null && peak.second > 0L) {
                            Text(
                                text = "Puncak: ${peak.first} (${Formatters.rupiah(peak.second, hide = state.hideBalances)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = negColor
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                    ) {
                        val n = trendBuckets.size.coerceAtLeast(1)
                        val slotW = size.width / n
                        val barW = (slotW * 0.56f).coerceIn(6f, 34f)
                        trendBuckets.forEachIndexed { idx, (_, amt) ->
                            val ratio = (amt.toFloat() / maxBucket.toFloat()).coerceIn(0f, 1f)
                            val barH = (size.height * ratio).coerceAtLeast(if (amt > 0L) 6f else 2f)
                            val x = idx * slotW + (slotW - barW) / 2f
                            drawRoundRect(
                                color = if (amt == maxBucket) negColor else barColor,
                                topLeft = Offset(x, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(8f, 8f)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val labelStep = (trendBuckets.size / 6).coerceAtLeast(1)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        trendBuckets.forEachIndexed { idx, (lbl, _) ->
                            Text(
                                text = if (idx % labelStep == 0 || idx == trendBuckets.lastIndex) lbl else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 6. INFOGRAFIS 4: TOP PENGELUARAN (BERDASARKAN KETERANGAN PEMBELIAN)
        if (topDescriptions.isNotEmpty()) {
            item(key = "infographic_top_items") {
                val maxItem = topDescriptions.first().second.coerceAtLeast(1L)
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Pengeluaran Terbesar (Apa yang Dibeli)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    topDescriptions.forEachIndexed { idx, (desc, amt, cnt) ->
                        val ratio = (amt.toFloat() / maxItem.toFloat()).coerceIn(0f, 1f)
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${idx + 1}. $desc (${cnt}x)",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = Formatters.rupiah(amt, hide = state.hideBalances),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp))
                            )
                        }
                    }
                }
            }
        }
    }

    // ===== COMPACT FILTER MODAL SHEET =====
    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Filter Analitik", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    TextButton(
                        onClick = {
                            preset = AnalyticsRangePreset.THIS_MONTH
                            selectedWalletId = "ALL"
                            selectedCategoryId = "ALL"
                        }
                    ) { Text("Reset") }
                }

                Text("Rentang Waktu", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsRangePreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                preset = p
                                if (p == AnalyticsRangePreset.SINGLE_DATE) showSingleDatePicker = true
                                if (p == AnalyticsRangePreset.CUSTOM_RANGE) showStartDatePicker = true
                            },
                            label = { Text(p.label) }
                        )
                    }
                }

                if (preset == AnalyticsRangePreset.CUSTOM_RANGE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { showStartDatePicker = true }, modifier = Modifier.weight(1f)) {
                            Text("Dari: ${customStart.format(dateLabelFmt)}")
                        }
                        OutlinedButton(onClick = { showEndDatePicker = true }, modifier = Modifier.weight(1f)) {
                            Text("Sampai: ${customEnd.format(dateLabelFmt)}")
                        }
                    }
                }

                Text("Pocket Dompet", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedWalletId == "ALL",
                        onClick = { selectedWalletId = "ALL" },
                        label = { Text("Semua Dompet") }
                    )
                    state.wallets.forEach { w ->
                        FilterChip(
                            selected = selectedWalletId == w.id,
                            onClick = { selectedWalletId = w.id },
                            label = { Text(w.name) }
                        )
                    }
                }

                Text("Kategori", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedCategoryId == "ALL",
                        onClick = { selectedCategoryId = "ALL" },
                        label = { Text("Semua Kategori") }
                    )
                    expenseCategories.forEach { c ->
                        FilterChip(
                            selected = selectedCategoryId == c.id,
                            onClick = { selectedCategoryId = c.id },
                            label = { Text(c.name) }
                        )
                    }
                }

                Button(
                    onClick = { showFilterSheet = false },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Terapkan Filter")
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Drill-down modal ketika kategori diklik
    drilldownCategoryId?.let { catId ->
        val catName = categoryMap[catId] ?: catId
        val catTxs = remember(expenseTxs, catId) {
            expenseTxs.filter { FinanceCategoryCatalog.normalizeCategoryId(it.categoryId) == catId }
                .sortedByDescending { it.occurredAt }
        }
        val catTotal = catTxs.sumOf { it.amount }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { drilldownCategoryId = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(catName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${catTxs.size} transaksi · Total ${Formatters.rupiah(catTotal, hide = state.hideBalances)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    catTxs.forEachIndexed { idx, tx ->
                        TransactionRowItem(
                            tx = tx,
                            walletMap = walletMap,
                            categoryMap = categoryMap,
                            hideBalances = state.hideBalances,
                            onClick = {
                                drilldownCategoryId = null
                                onEditTransaction(tx)
                            }
                        )
                        if (idx < catTxs.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSingleDatePicker) {
        CleanDatePickerModal(
            initialDate = singleDate,
            onDismiss = { showSingleDatePicker = false },
            onDateSelected = { picked ->
                singleDate = picked
                preset = AnalyticsRangePreset.SINGLE_DATE
                showSingleDatePicker = false
            }
        )
    }
    if (showStartDatePicker) {
        CleanDatePickerModal(
            initialDate = customStart,
            onDismiss = { showStartDatePicker = false },
            onDateSelected = { picked ->
                customStart = picked
                preset = AnalyticsRangePreset.CUSTOM_RANGE
                showStartDatePicker = false
            }
        )
    }
    if (showEndDatePicker) {
        CleanDatePickerModal(
            initialDate = customEnd,
            onDismiss = { showEndDatePicker = false },
            onDateSelected = { picked ->
                customEnd = picked
                preset = AnalyticsRangePreset.CUSTOM_RANGE
                showEndDatePicker = false
            }
        )
    }

    if (showGlossaryDialog) {
        AlertDialog(
            onDismissRequest = { showGlossaryDialog = false },
            title = { Text("Penjelasan Istilah Keuangan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("• Cashflow Bersih: Selisih Pemasukan dikurangi Pengeluaran pada periode terpilih. Surplus berarti pemasukan lebih besar; Defisit berarti pengeluaran lebih besar.", style = MaterialTheme.typography.bodySmall)
                    Text("• Rata-rata Harian: Total pengeluaran dibagi jumlah hari pada rentang terpilih.", style = MaterialTheme.typography.bodySmall)
                    Text("• Pindah Saldo Antar Akun: Tidak dihitung sebagai pengeluaran dan tidak dicatat di daftar mutasi karena total uang Anda tetap sama.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showGlossaryDialog = false }) { Text("Mengerti") }
            }
        )
    }
}
