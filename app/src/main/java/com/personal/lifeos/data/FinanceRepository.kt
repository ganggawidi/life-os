package com.personal.lifeos.data

import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.FinanceDao
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class FinanceRepository(private val dao: FinanceDao) {

    val wallets: Flow<List<WalletEntity>> = dao.observeWallets()
    val categories: Flow<List<CategoryEntity>> = dao.observeCategories()
    val transactions: Flow<List<TransactionEntity>> = dao.observeTransactions()
    val skippedNotifications: Flow<List<SkippedNotificationEntity>> = dao.observeSkippedNotifications()

    suspend fun ensureSeeded() {
        dao.insertWalletsIgnore(LifeOsDatabase.DEFAULT_WALLETS)
        dao.insertCategoriesIgnore(LifeOsDatabase.DEFAULT_CATEGORIES)
    }

    suspend fun getWalletsSnapshot(): List<WalletEntity> = dao.getWalletsSnapshot()
    suspend fun getCategoriesSnapshot(): List<CategoryEntity> = dao.getCategoriesSnapshot()
    suspend fun getAllTransactionsSnapshot(): List<TransactionEntity> = dao.getAllTransactionsSnapshot()
    suspend fun getTransactionById(id: String): TransactionEntity? = dao.getTransactionById(id)

    suspend fun addTransaction(
        walletId: String,
        targetWalletId: String? = null,
        categoryId: String,
        amount: Long,
        type: String,
        merchant: String,
        note: String = "",
        source: String = TxSource.MANUAL,
        rawNotification: String? = null,
        occurredAt: Long = System.currentTimeMillis()
    ): TransactionEntity {
        val entity = TransactionEntity(
            id = UUID.randomUUID().toString(),
            walletId = walletId,
            targetWalletId = if (type == TxType.TRANSFER) targetWalletId else null,
            categoryId = if (type == TxType.TRANSFER) "cat_transfer" else categoryId,
            amount = amount,
            type = type,
            merchant = merchant.ifBlank { "Transaksi" },
            note = note,
            source = source,
            rawNotification = rawNotification,
            occurredAt = occurredAt
        )
        dao.recordTransactionAtomic(entity)
        return entity
    }

    suspend fun updateTransaction(entity: TransactionEntity) {
        dao.editTransactionAtomic(entity)
    }

    suspend fun deleteTransaction(id: String) {
        dao.deleteTransactionAtomic(id)
    }

    suspend fun deleteTransactionRawOnly(id: String) {
        dao.deleteRawTransactionById(id)
    }

    suspend fun setWalletBalance(walletId: String, exactBalance: Long) {
        dao.setExactWalletBalance(walletId, exactBalance)
    }

    suspend fun addCustomWallet(name: String, type: String, initialBalance: Long) {
        val id = "w_" + UUID.randomUUID().toString().take(8)
        dao.upsertWallet(
            WalletEntity(
                id = id,
                name = name.trim(),
                type = type,
                balance = initialBalance,
                sortOrder = 99
            )
        )
    }

    suspend fun updateCategoryBudget(category: CategoryEntity, newBudget: Long) {
        dao.upsertCategory(category.copy(monthlyBudget = newBudget.coerceAtLeast(0L), updatedAt = System.currentTimeMillis()))
    }

    suspend fun importBatch(txList: List<TransactionEntity>, affectWalletBalance: Boolean = false) {
        dao.recordBatchTransactionsAtomic(txList, affectWalletBalance)
    }

    /**
     * Mengubah transaksi auto-notif menjadi Transfer Internal secara atomik.
     */
    suspend fun convertToInternalTransfer(txId: String, otherWalletId: String? = null) {
        val existing = dao.getTransactionById(txId) ?: return
        if (existing.type == TxType.TRANSFER) return

        val allWallets = dao.getWalletsSnapshot()
        val resolvedOther = otherWalletId
            ?: allWallets.firstOrNull { it.id != existing.walletId }?.id
            ?: return

        val updated = if (existing.type == TxType.EXPENSE) {
            existing.copy(
                type = TxType.TRANSFER,
                targetWalletId = resolvedOther,
                categoryId = "cat_transfer"
            )
        } else {
            // Jika sebelumnya INCOME di dompet B, berarti transfer dari dompet lain -> dompet B
            existing.copy(
                type = TxType.TRANSFER,
                walletId = resolvedOther,
                targetWalletId = existing.walletId,
                categoryId = "cat_transfer"
            )
        }
        dao.editTransactionAtomic(updated)
    }

    /**
     * Deteksi transfer internal otomatis dalam jendela 3 menit (180.000 ms):
     * Jika baru saja ada EXPENSE Rp X di dompet A lalu muncul INCOME Rp X di dompet B (atau sebaliknya),
     * gabungkan ke transaksi pertama sebagai TRANSFER A -> B tanpa double-counting.
     */
    suspend fun tryMergeInternalTransfer(
        incomingWalletId: String,
        incomingAmount: Long,
        incomingType: String,
        incomingTimeMs: Long,
        windowMs: Long = 180_000L
    ): TransactionEntity? {
        if (incomingType != TxType.EXPENSE && incomingType != TxType.INCOME) return null
        val recent = dao.getTransactionsSince(incomingTimeMs - windowMs)
        val match = recent.firstOrNull { tx ->
            tx.walletId != incomingWalletId &&
                tx.amount == incomingAmount &&
                ((tx.type == TxType.EXPENSE && incomingType == TxType.INCOME) ||
                    (tx.type == TxType.INCOME && incomingType == TxType.EXPENSE)) &&
                kotlin.math.abs(incomingTimeMs - tx.occurredAt) <= windowMs
        } ?: return null

        val sourceWallet = if (match.type == TxType.EXPENSE) match.walletId else incomingWalletId
        val targetWallet = if (match.type == TxType.EXPENSE) incomingWalletId else match.walletId

        val merged = match.copy(
            walletId = sourceWallet,
            targetWalletId = targetWallet,
            type = TxType.TRANSFER,
            categoryId = "cat_transfer",
            merchant = "Transfer Internal"
        )
        dao.editTransactionAtomic(merged)
        return merged
    }

    suspend fun recordSkippedNotificationIfNew(item: SkippedNotificationEntity) {
        val dup = dao.getSkippedSince(item.receivedAtMs - 15_000L).any {
            it.walletId == item.walletId && it.detectedAmount == item.detectedAmount && it.body == item.body
        }
        if (!dup) {
            dao.insertSkippedNotification(item)
        }
    }

    suspend fun dismissSkippedNotification(id: String) {
        dao.deleteSkippedNotificationById(id)
    }

    suspend fun clearAllSkippedNotifications() {
        dao.clearAllSkippedNotifications()
    }
}
