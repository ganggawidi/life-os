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
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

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
    val themeMode: ThemeModePref = ThemeModePref.SYSTEM,
    val searchQuery: String = "",
    val typeFilter: String = "ALL", // ALL, EXPENSE, INCOME, TRANSFER, NOTIF_AUTO
    val walletFilter: String = "ALL",
    val totalBalance: Long = 0L,
    val monthExpense: Long = 0L,
    val monthIncome: Long = 0L,
    val totalMonthlyBudget: Long = 0L,
    val categorySpentThisMonth: Map<String, Long> = emptyMap(),
    val safeToSpendToday: Long = 0L,
    val statusBannerMessage: String? = null,
    val pendingCsvPreview: PendingCsvPreview? = null,
    val skippedNotifications: List<SkippedNotificationEntity> = emptyList()
)

private data class FilterState(
    val query: String = "",
    val typeFilter: String = "ALL",
    val walletFilter: String = "ALL",
    val message: String? = null,
    val csvPreview: PendingCsvPreview? = null
)

class FinanceViewModel(
    private val repository: FinanceRepository,
    private val prefs: AppPreferences
) : ViewModel() {

    private val filters = MutableStateFlow(FilterState())

    val uiState: StateFlow<FinanceUiState> = combine(
        repository.wallets,
        repository.categories,
        combine(repository.transactions, repository.skippedNotifications) { t, s -> t to s },
        combine(prefs.hideBalances, prefs.monthlySavingsTarget, prefs.themeMode) { h, s, t -> Triple(h, s, t) },
        filters
    ) { wallets, categories, txAndSkipped, prefTriple, f ->
        val (txs, skippedNotifs) = txAndSkipped
        val (hide, savingsTarget, theme) = prefTriple
        val totalBal = wallets.sumOf { it.balance }

        val zone = ZoneId.systemDefault()
        val nowYm = YearMonth.now(zone)
        val todayDay = java.time.LocalDate.now(zone).dayOfMonth
        val remainingDays = (nowYm.lengthOfMonth() - todayDay + 1).coerceAtLeast(1)

        var mExpense = 0L
        var mIncome = 0L
        val catSpend = mutableMapOf<String, Long>()

        for (tx in txs) {
            val ym = YearMonth.from(Instant.ofEpochMilli(tx.occurredAt).atZone(zone))
            if (ym == nowYm) {
                if (tx.type == TxType.EXPENSE) {
                    mExpense += tx.amount
                    catSpend[tx.categoryId] = (catSpend[tx.categoryId] ?: 0L) + tx.amount
                } else if (tx.type == TxType.INCOME) {
                    mIncome += tx.amount
                }
            }
        }

        val totalBudget = categories.filter { it.type == TxType.EXPENSE }.sumOf { it.monthlyBudget }
        val disposable = (totalBal - savingsTarget).coerceAtLeast(0L)
        val safeToday = disposable / remainingDays

        val q = f.query.trim().lowercase()
        val filtered = txs.filter { tx ->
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
            matchesQuery && matchesType && matchesWallet
        }

        FinanceUiState(
            wallets = wallets,
            categories = categories,
            allTransactions = txs,
            filteredTransactions = filtered,
            hideBalances = hide,
            monthlySavingsTarget = savingsTarget,
            themeMode = theme,
            searchQuery = f.query,
            typeFilter = f.typeFilter,
            walletFilter = f.walletFilter,
            totalBalance = totalBal,
            monthExpense = mExpense,
            monthIncome = mIncome,
            totalMonthlyBudget = totalBudget,
            categorySpentThisMonth = catSpend,
            safeToSpendToday = safeToday,
            statusBannerMessage = f.message,
            pendingCsvPreview = f.csvPreview,
            skippedNotifications = skippedNotifs
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FinanceUiState())

    fun togglePrivacy() = prefs.togglePrivacyMode()
    fun setThemeMode(mode: ThemeModePref) = prefs.setThemeMode(mode)
    fun setSavingsTarget(amount: Long) = prefs.setMonthlySavingsTarget(amount)

    fun setSearchQuery(q: String) {
        filters.value = filters.value.copy(query = q)
    }

    fun setTypeFilter(type: String) {
        filters.value = filters.value.copy(typeFilter = type)
    }

    fun setWalletFilter(walletId: String) {
        filters.value = filters.value.copy(walletFilter = walletId)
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
        note: String
    ) {
        viewModelScope.launch {
            repository.addTransaction(
                walletId = walletId,
                targetWalletId = targetWalletId,
                categoryId = categoryId,
                amount = amount,
                type = type,
                merchant = merchant,
                note = note
            )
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

    fun clearSkippedNotifications() {
        viewModelScope.launch { repository.clearAllSkippedNotifications() }
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FinanceViewModel(app.repository, app.preferences) as T
        }
    }
}
