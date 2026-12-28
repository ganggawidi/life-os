package com.personal.lifeos.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.FinanceRepository
import com.personal.lifeos.data.NotionCsvImporter
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.ReceiptLineItemEntity
import com.personal.lifeos.data.local.ReceivableEntity
import com.personal.lifeos.data.local.SavingGoalEntity
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.ThemeModePref
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.notification.AutoFinanceNotifier
import com.personal.lifeos.notification.BankNotificationParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class PendingCsvPreview(
    val rawCsv: String,
    val validRowCount: Int,
    val skippedRowCount: Int,
    val totalAmount: Long
)

data class FinanceUiState(
    val wallets: List<WalletEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val allTransactions: List<TransactionEntity> = emptyList(),
    val filteredTransactions: List<TransactionEntity> = emptyList(),
    val hideBalances: Boolean = false,
    val monthlySavingsTarget: Long = 1_000_000L,
    val weeklyExpenseLimit: Long = 500_000L,
    val monthlyExpenseLimit: Long = 2_000_000L,
    val themeMode: ThemeModePref = ThemeModePref.SYSTEM,
    val searchQuery: String = "",
    val typeFilter: String = "ALL", // ALL, EXPENSE, INCOME, TRANSFER, NOTIF_AUTO
    val walletFilter: String = "ALL",
    val categoryFilter: String = "ALL",
    val totalBalance: Long = 0L,
    val todayExpense: Long = 0L,
    val weekExpense: Long = 0L,
    val monthExpense: Long = 0L,
    val monthIncome: Long = 0L,
    val totalMonthlyBudget: Long = 0L,
    val categorySpentThisMonth: Map<String, Long> = emptyMap(),
    val safeToSpendToday: Long = 0L,
    val receivables: List<ReceivableEntity> = emptyList(),
    val unsettledReceivableTotal: Long = 0L,
    val savingGoals: List<SavingGoalEntity> = emptyList(),
    val totalAllocatedSavings: Long = 0L,
    val freeCashBalance: Long = 0L,
    val lastMonthExpense: Long = 0L,
    val dailyExpenseLast7Days: List<Pair<String, Long>> = emptyList(),
    val topMerchantsThisMonth: List<Pair<String, Long>> = emptyList(),
    val burnRateWarningBanner: String? = null,
    val statusBannerMessage: String? = null,
    val pendingCsvPreview: PendingCsvPreview? = null,
    val skippedNotifications: List<SkippedNotificationEntity> = emptyList(),
    val pendingConfirmations: List<SkippedNotificationEntity> = emptyList()
)

private data class FilterState(
    val query: String = "",
    val typeFilter: String = "ALL",
    val walletFilter: String = "ALL",
    val categoryFilter: String = "ALL",
    val message: String? = null,
    val csvPreview: PendingCsvPreview? = null
)

private data class PrefSnapshot(
    val hideBalances: Boolean,
    val savingsTarget: Long,
    val weeklyLimit: Long,
    val monthlyLimit: Long,
    val themeMode: ThemeModePref
)

class FinanceViewModel(
    private val repository: FinanceRepository,
    private val prefs: AppPreferences,
    private val app: LifeOsApp
) : ViewModel() {

    private val filters = MutableStateFlow(FilterState())

    private val prefFlow = combine(
        prefs.hideBalances,
        prefs.monthlySavingsTarget,
        prefs.weeklyExpenseLimit,
        prefs.monthlyExpenseLimit,
        prefs.themeMode
    ) { h, s, w, m, t -> PrefSnapshot(h, s, w, m, t) }

    val uiState: StateFlow<FinanceUiState> = combine(
        combine(repository.wallets, repository.categories, repository.savingGoals) { w, c, g -> Triple(w, c, g) },
        combine(repository.transactions, repository.skippedNotifications, repository.receivables) { t, s, r -> Triple(t, s, r) },
        prefFlow,
        filters
    ) { walletCatGoals, txSkippedRec, prefSnap, f ->
        val (wallets, categories, savingGoalsList) = walletCatGoals
        val (txs, skippedNotifs, receivablesList) = txSkippedRec
        val hide = prefSnap.hideBalances
        val savingsTarget = prefSnap.savingsTarget
        val theme = prefSnap.themeMode
        val totalBal = wallets.sumOf { it.balance }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val nowYm = YearMonth.now(zone)
        val prevYm = nowYm.minusMonths(1)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)
        val remainingDays = (nowYm.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)

        var dExpense = 0L
        var wExpense = 0L
        var mExpense = 0L
        var prevMExpense = 0L
        var mIncome = 0L
        val catSpend = mutableMapOf<String, Long>()
        val dayMap = mutableMapOf<LocalDate, Long>()
        val merchantSpend = mutableMapOf<String, Long>()

        for (tx in txs) {
            val txDate = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            val ym = YearMonth.from(txDate)
            if (tx.type == TxType.EXPENSE) {
                if (txDate == today) dExpense += tx.amount
                if (!txDate.isBefore(weekStart) && !txDate.isAfter(weekEnd)) wExpense += tx.amount
                if (!txDate.isBefore(today.minusDays(6)) && !txDate.isAfter(today)) {
                    dayMap[txDate] = (dayMap[txDate] ?: 0L) + tx.amount
                }
                if (ym == nowYm) {
                    mExpense += tx.amount
                    val normCat = com.personal.lifeos.data.FinanceCategoryCatalog.normalizeCategoryId(tx.categoryId)
                    catSpend[normCat] = (catSpend[normCat] ?: 0L) + tx.amount
                    val mKey = tx.merchant.trim().ifBlank { "Transaksi" }
                    merchantSpend[mKey] = (merchantSpend[mKey] ?: 0L) + tx.amount
                } else if (ym == prevYm) {
                    prevMExpense += tx.amount
                }
            } else if (tx.type == TxType.INCOME && ym == nowYm) {
                mIncome += tx.amount
            }
        }

        val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale("id", "ID"))
        val last7Days = (6 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d.format(dayFmt) to (dayMap[d] ?: 0L)
        }
        val topMerchants = merchantSpend.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }

        val totalAllocated = savingGoalsList.sumOf { it.allocatedAmount }
        val freeCash = totalBal - totalAllocated

        val totalBudget = categories.filter { it.type == TxType.EXPENSE }.sumOf { it.monthlyBudget }
        val disposable = (totalBal - savingsTarget).coerceAtLeast(0L)
        val safeToday = disposable / remainingDays
        val unsettledTotal = receivablesList.filter { !it.isSettled }.sumOf { it.amount }

        val daysLeftWeek = (7 - today.dayOfWeek.value + 1).coerceAtLeast(1)
        val expectedPct = (today.dayOfWeek.value * 100) / 7
        val usedWeekPct = if (prefSnap.weeklyLimit > 0L) ((wExpense * 100L) / prefSnap.weeklyLimit).toInt() else 0
        val safePerDayWeek = ((prefSnap.weeklyLimit - wExpense).coerceAtLeast(0L)) / daysLeftWeek
        val burnWarning = when {
            prefSnap.weeklyLimit <= 0L -> null
            usedWeekPct >= 100 ->
                "Target mingguan terlampaui ($usedWeekPct%) · Lewat ${com.personal.lifeos.ui.util.Formatters.rupiah(wExpense - prefSnap.weeklyLimit)}"
            usedWeekPct >= 75 || (usedWeekPct >= 55 && usedWeekPct > expectedPct + 20) ->
                "Pace pengeluaran cepat ($usedWeekPct% minggu ini) · Aman sisa $daysLeftWeek hari: ${com.personal.lifeos.ui.util.Formatters.rupiah(safePerDayWeek)}/hari"
            else -> null
        }

        val q = f.query.trim().lowercase()
        val filtered = txs.filter { tx ->
            // Transaksi sesama akun pribadi (TRANSFER) tidak ditampilkan di daftar mutasi default
            if (tx.type == TxType.TRANSFER && f.typeFilter != TxType.TRANSFER) return@filter false
            val matchesQuery = q.isEmpty() ||
                tx.merchant.lowercase().contains(q) ||
                tx.note.lowercase().contains(q)
            val matchesType = when (f.typeFilter) {
                "ALL" -> true
                "NOTIF_AUTO" -> tx.source == TxSource.NOTIF_AUTO
                else -> tx.type == f.typeFilter
            }
            val matchesWallet = f.walletFilter == "ALL" ||
                tx.walletId == f.walletFilter ||
                tx.targetWalletId == f.walletFilter
            val normCat = com.personal.lifeos.data.FinanceCategoryCatalog.normalizeCategoryId(tx.categoryId)
            val matchesCategory = f.categoryFilter == "ALL" || normCat == f.categoryFilter || tx.categoryId == f.categoryFilter
            matchesQuery && matchesType && matchesWallet && matchesCategory
        }

        val activeCategories = categories
            .filter { it.id !in com.personal.lifeos.data.FinanceCategoryCatalog.REMOVED_CATEGORY_IDS }
            .map { cat ->
                if (cat.id == "cat_subscription") cat.copy(name = "Langganan") else cat
            }
        val (pendingList, regularSkipped) = skippedNotifs.partition {
            com.personal.lifeos.data.FinanceCategoryCatalog.isPendingConfirmation(it)
        }

        FinanceUiState(
            wallets = wallets,
            categories = activeCategories,
            allTransactions = txs,
            filteredTransactions = filtered,
            hideBalances = hide,
            monthlySavingsTarget = savingsTarget,
            weeklyExpenseLimit = prefSnap.weeklyLimit,
            monthlyExpenseLimit = prefSnap.monthlyLimit,
            themeMode = theme,
            searchQuery = f.query,
            typeFilter = f.typeFilter,
            walletFilter = f.walletFilter,
            categoryFilter = f.categoryFilter,
            totalBalance = totalBal,
            todayExpense = dExpense,
            weekExpense = wExpense,
            monthExpense = mExpense,
            monthIncome = mIncome,
            totalMonthlyBudget = totalBudget,
            categorySpentThisMonth = catSpend,
            safeToSpendToday = safeToday,
            receivables = receivablesList,
            unsettledReceivableTotal = unsettledTotal,
            savingGoals = savingGoalsList,
            totalAllocatedSavings = totalAllocated,
            freeCashBalance = freeCash,
            lastMonthExpense = prevMExpense,
            dailyExpenseLast7Days = last7Days,
            topMerchantsThisMonth = topMerchants,
            burnRateWarningBanner = burnWarning,
            statusBannerMessage = f.message,
            pendingCsvPreview = f.csvPreview,
            skippedNotifications = regularSkipped,
            pendingConfirmations = pendingList
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FinanceUiState())

    fun togglePrivacy() = prefs.togglePrivacyMode()
    fun setThemeMode(mode: ThemeModePref) = prefs.setThemeMode(mode)
    fun setSavingsTarget(amount: Long) = prefs.setMonthlySavingsTarget(amount)
    fun setWeeklyExpenseLimit(amount: Long) = prefs.setWeeklyExpenseLimit(amount)
    fun setMonthlyExpenseLimit(amount: Long) = prefs.setMonthlyExpenseLimit(amount)

    /**
     * Menghapus transaksi duplikat (tanggal hari, merchant, nominal, dan tipe yang sama persis)
     * tanpa mengubah saldo dompet saat ini (khusus membersihkan impor CSV yang ganda).
     */
    fun removeDuplicateImportedTransactions() {
        viewModelScope.launch {
            val removedCount = withContext(Dispatchers.IO) {
                val zone = ZoneId.systemDefault()
                val all = repository.getAllTransactionsSnapshot()
                val seen = HashSet<String>()
                var removed = 0
                for (tx in all) {
                    val dayKey = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate().toString()
                    val sig = "$dayKey|${tx.type}|${tx.amount}|${tx.merchant.trim().lowercase()}"
                    if (!seen.add(sig) && tx.source == TxSource.NOTION_IMPORT) {
                        repository.deleteTransactionRawOnly(tx.id)
                        removed++
                    }
                }
                removed
            }
            filters.value = filters.value.copy(
                message = if (removedCount > 0) {
                    "Berhasil menghapus $removedCount transaksi duplikat CSV."
                } else {
                    "Tidak ditemukan transaksi duplikat CSV."
                }
            )
        }
    }

    fun setSearchQuery(q: String) {
        filters.value = filters.value.copy(query = q)
    }

    fun setTypeFilter(type: String) {
        filters.value = filters.value.copy(typeFilter = type)
    }

    fun setWalletFilter(walletId: String) {
        filters.value = filters.value.copy(walletFilter = walletId)
    }

    fun setCategoryFilter(categoryId: String) {
        filters.value = filters.value.copy(categoryFilter = categoryId)
    }

    fun clearMessage() {
        filters.value = filters.value.copy(message = null)
    }

    fun saveNewTransaction(
        walletId: String,
        targetWalletId: String?,
        categoryId: String,
        amount: Long,
        type: String,
        merchant: String,
        note: String,
        occurredAt: Long = System.currentTimeMillis()
    ) {
        viewModelScope.launch {
            val saved = repository.addTransaction(
                walletId = walletId,
                targetWalletId = targetWalletId,
                categoryId = categoryId,
                amount = amount,
                type = type,
                merchant = merchant,
                note = note,
                occurredAt = occurredAt
            )
            if (saved.type == TxType.EXPENSE) {
                AutoFinanceNotifier.checkAndNotifyBurnRate(app)
            }
        }
    }

    fun updateExistingTransaction(tx: TransactionEntity) {
        viewModelScope.launch {
            repository.updateTransaction(tx)
        }
    }

    fun deleteTransaction(txId: String) {
        viewModelScope.launch {
            repository.deleteTransaction(txId)
        }
    }

    fun setExactWalletBalance(walletId: String, newBalance: Long) {
        viewModelScope.launch {
            repository.setWalletBalance(walletId, newBalance)
        }
    }

    fun recordNfcEmoneyTransaction(
        walletId: String,
        amount: Long,
        type: String,
        categoryId: String,
        merchant: String,
        note: String,
        exactChipBalance: Long?
    ) {
        if (amount <= 0L) return
        viewModelScope.launch {
            repository.addTransaction(
                walletId = walletId,
                categoryId = categoryId,
                amount = amount,
                type = type,
                merchant = merchant,
                note = note,
                source = "NFC_EMONEY"
            )
            if (exactChipBalance != null) {
                repository.setWalletBalance(walletId, exactChipBalance)
            }
        }
    }

    fun addCustomWallet(name: String, type: String, initialBalance: Long) {
        viewModelScope.launch {
            repository.addCustomWallet(name, type, initialBalance)
        }
    }

    fun updateCategoryBudget(category: CategoryEntity, newBudget: Long) {
        viewModelScope.launch {
            repository.updateCategoryBudget(category, newBudget)
        }
    }

    fun prepareNotionCsvUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: return@runCatching
                    val wallets = repository.getWalletsSnapshot()
                    val summary = NotionCsvImporter.parseCsv(raw, wallets, fallbackWalletId = "cash")
                    if (summary.imported.isEmpty()) {
                        filters.value = filters.value.copy(
                            message = "Tidak ada baris transaksi valid ditemukan di CSV."
                        )
                    } else {
                        filters.value = filters.value.copy(
                            csvPreview = PendingCsvPreview(
                                rawCsv = raw,
                                validRowCount = summary.imported.size,
                                skippedRowCount = summary.skippedRows,
                                totalAmount = summary.imported.sumOf { it.amount }
                            )
                        )
                    }
                }.onFailure {
                    filters.value = filters.value.copy(message = "Gagal membaca CSV: ${it.message}")
                }
            }
        }
    }

    fun dismissCsvPreview() {
        filters.value = filters.value.copy(csvPreview = null)
    }

    fun confirmNotionCsvImport(fallbackWalletId: String, affectWalletBalance: Boolean) {
        val preview = filters.value.csvPreview ?: return
        filters.value = filters.value.copy(csvPreview = null)
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                val wallets = repository.getWalletsSnapshot()
                val summary = NotionCsvImporter.parseCsv(preview.rawCsv, wallets, fallbackWalletId)
                repository.importBatch(summary.imported, affectWalletBalance)
                "Berhasil mengimpor ${summary.imported.size} transaksi dari CSV."
            }
            filters.value = filters.value.copy(message = msg)
        }
    }

    fun exportBackupCsvUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val txs = repository.getAllTransactionsSnapshot()
                    val wallets = repository.getWalletsSnapshot().associate { it.id to it.name }
                    val categories = repository.getCategoriesSnapshot().associate { it.id to it.name }
                    val csv = NotionCsvImporter.exportToCsv(txs, wallets, categories)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                        it.write(csv)
                    }
                    "Berhasil mengekspor ${txs.size} transaksi ke file CSV."
                }.getOrElse { "Gagal mengekspor CSV: ${it.message}" }
            }
            filters.value = filters.value.copy(message = msg)
        }
    }

    fun simulateBankNotification(context: Context) {
        viewModelScope.launch {
            val parsed = BankNotificationParser.parse(
                packageName = "id.co.bri.brimo",
                title = "BRImo",
                body = "Pembayaran QRIS sebesar Rp 28.000 ke FORE COFFEE berhasil."
            ) ?: return@launch

            val saved = repository.addTransaction(
                walletId = parsed.walletId,
                categoryId = parsed.categoryId,
                amount = parsed.amount,
                type = parsed.type,
                merchant = parsed.merchant,
                note = "Simulasi uji auto-notifikasi",
                source = TxSource.NOTIF_AUTO,
                rawNotification = parsed.rawText,
                occurredAt = parsed.receivedAtMs
            )
            AutoFinanceNotifier.showRecordedNotification(
                context = context.applicationContext,
                tx = saved,
                walletName = parsed.walletDisplayName
            )
            filters.value = filters.value.copy(
                message = "Simulasi berhasil: -Rp 28.000 (BRImo - FORE COFFEE) tercatat otomatis."
            )
        }
    }

    fun recordSkippedNotification(item: SkippedNotificationEntity, asType: String) {
        val amount = item.detectedAmount ?: return
        viewModelScope.launch {
            repository.addTransaction(
                walletId = item.walletId,
                categoryId = BankNotificationParser.guessCategoryId(item.body, asType),
                amount = amount,
                type = asType,
                merchant = item.title.ifBlank { item.walletName },
                note = item.body.take(120),
                source = TxSource.NOTIF_AUTO,
                rawNotification = "${item.title} ${item.body}",
                occurredAt = item.receivedAtMs
            )
            repository.dismissSkippedNotification(item.id)
            filters.value = filters.value.copy(message = "Notifikasi tercatat ke ${item.walletName}.")
        }
    }

    fun dismissSkippedNotification(id: String) {
        viewModelScope.launch { repository.dismissSkippedNotification(id) }
    }

    fun confirmPendingTransaction(
        item: SkippedNotificationEntity,
        categoryId: String,
        description: String,
        asType: String
    ) {
        val amount = item.detectedAmount ?: return
        val cleanDesc = description.trim().ifBlank {
            com.personal.lifeos.data.FinanceCategoryCatalog.quickDescriptionsForCategory(categoryId).firstOrNull()
                ?: "Transaksi"
        }
        viewModelScope.launch {
            repository.addTransaction(
                walletId = item.walletId,
                categoryId = if (asType == TxType.INCOME) "cat_income" else categoryId,
                amount = amount,
                type = asType,
                merchant = cleanDesc,
                note = "",
                source = TxSource.NOTIF_AUTO,
                rawNotification = item.body,
                occurredAt = item.receivedAtMs
            )
            repository.dismissSkippedNotification(item.id)
            if (asType == com.personal.lifeos.data.local.TxType.EXPENSE) {
                com.personal.lifeos.ai.SystemLearningEngine.recordFinanceConfirmation(
                    context = app.applicationContext,
                    walletId = item.walletId,
                    amount = amount,
                    occurredAtMs = item.receivedAtMs,
                    categoryId = categoryId,
                    description = cleanDesc
                )
            }
            filters.value = filters.value.copy(message = "Tercatat: $cleanDesc (${com.personal.lifeos.ui.util.Formatters.rupiah(amount)})")
        }
    }

    fun confirmPendingAsInternalTransfer(
        item: SkippedNotificationEntity,
        targetWalletId: String
    ) {
        val amount = item.detectedAmount ?: return
        viewModelScope.launch {
            repository.transferBetweenWalletsSilent(item.walletId, targetWalletId, amount)
            repository.dismissSkippedNotification(item.id)
            filters.value = filters.value.copy(message = "Saldo dipindahkan antar akun (tidak dicatat sebagai pengeluaran).")
        }
    }

    fun clearSkippedNotifications() {
        viewModelScope.launch { repository.clearAllSkippedNotifications() }
    }

    fun settleReceivable(receivableId: String, receivingWalletId: String) {
        viewModelScope.launch {
            repository.settleReceivable(receivableId, receivingWalletId)
            filters.value = filters.value.copy(message = "Talangan ditandai lunas & saldo dompet diperbarui.")
        }
    }

    fun deleteReceivable(receivableId: String) {
        viewModelScope.launch {
            repository.deleteReceivableOnly(receivableId)
        }
    }

    suspend fun getReceiptItemsForTransaction(txId: String): List<ReceiptLineItemEntity> {
        return app.database.aiAndReceiptDao().getLineItemsForTransaction(txId)
    }

    fun saveSavingGoal(
        existingId: String?,
        title: String,
        targetAmount: Long,
        allocatedAmount: Long,
        linkedWalletId: String
    ) {
        viewModelScope.launch {
            repository.saveSavingGoal(existingId, title, targetAmount, allocatedAmount, linkedWalletId)
            filters.value = filters.value.copy(message = "Kantong tabungan diperbarui.")
        }
    }

    fun deleteSavingGoal(id: String) {
        viewModelScope.launch {
            repository.deleteSavingGoal(id)
        }
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FinanceViewModel(app.repository, app.preferences, app) as T
        }
    }
}
