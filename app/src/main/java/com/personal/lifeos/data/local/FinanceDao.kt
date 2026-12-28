package com.personal.lifeos.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface FinanceDao {

    @Query("SELECT * FROM wallets ORDER BY sortOrder ASC, name ASC")
    fun observeWallets(): Flow<List<WalletEntity>>

    @Query("SELECT * FROM wallets ORDER BY sortOrder ASC, name ASC")
    suspend fun getWalletsSnapshot(): List<WalletEntity>

    @Query("SELECT * FROM wallets WHERE id = :id LIMIT 1")
    suspend fun getWalletById(id: String): WalletEntity?

    @Query("SELECT * FROM wallets WHERE isDirtyForSync = 1")
    suspend fun getDirtyWallets(): List<WalletEntity>

    @Query("UPDATE wallets SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markWalletsSynced(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWalletsIgnore(wallets: List<WalletEntity>)

    @Upsert
    suspend fun upsertWallet(wallet: WalletEntity)

    @Query("UPDATE wallets SET balance = balance + :delta, updatedAt = :now, isDirtyForSync = 1 WHERE id = :walletId")
    suspend fun addWalletBalanceDelta(walletId: String, delta: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE wallets SET balance = :newBalance, updatedAt = :now, isDirtyForSync = 1 WHERE id = :walletId")
    suspend fun setExactWalletBalance(walletId: String, newBalance: Long, now: Long = System.currentTimeMillis())

    // Categories
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getCategoriesSnapshot(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE isDirtyForSync = 1")
    suspend fun getDirtyCategories(): List<CategoryEntity>

    @Query("UPDATE categories SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markCategoriesSynced(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoriesIgnore(categories: List<CategoryEntity>)

    @Upsert
    suspend fun upsertCategory(category: CategoryEntity)

    // Transactions
    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC, createdAt DESC")
    fun observeTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC, createdAt DESC")
    suspend fun getAllTransactionsSnapshot(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE isDirtyForSync = 1")
    suspend fun getDirtyTransactions(): List<TransactionEntity>

    @Query("UPDATE transactions SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markTransactionsSynced(ids: List<String>)

    @Query("SELECT * FROM transactions WHERE occurredAt >= :sinceEpochMs ORDER BY occurredAt DESC")
    suspend fun getTransactionsSince(sinceEpochMs: Long): List<TransactionEntity>

    @Upsert
    suspend fun insertRawTransaction(tx: TransactionEntity)

    @Update
    suspend fun updateRawTransaction(tx: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteRawTransactionById(id: String)

    // Atomic Balance + Ledger Mutations
    @Transaction
    suspend fun applyBalanceEffect(tx: TransactionEntity) {
        when (tx.type) {
            TxType.EXPENSE, TxType.RECEIVABLE -> addWalletBalanceDelta(tx.walletId, -tx.amount)
            TxType.INCOME, TxType.REIMBURSE -> addWalletBalanceDelta(tx.walletId, tx.amount)
            TxType.TRANSFER -> {
                addWalletBalanceDelta(tx.walletId, -tx.amount)
                tx.targetWalletId?.let { target -> addWalletBalanceDelta(target, tx.amount) }
            }
        }
    }

    @Transaction
    suspend fun reverseBalanceEffect(tx: TransactionEntity) {
        when (tx.type) {
            TxType.EXPENSE, TxType.RECEIVABLE -> addWalletBalanceDelta(tx.walletId, tx.amount)
            TxType.INCOME, TxType.REIMBURSE -> addWalletBalanceDelta(tx.walletId, -tx.amount)
            TxType.TRANSFER -> {
                addWalletBalanceDelta(tx.walletId, tx.amount)
                tx.targetWalletId?.let { target -> addWalletBalanceDelta(target, -tx.amount) }
            }
        }
    }

    @Transaction
    suspend fun recordTransactionAtomic(tx: TransactionEntity) {
        insertRawTransaction(tx)
        applyBalanceEffect(tx)
    }

    @Transaction
    suspend fun recordBatchTransactionsAtomic(txList: List<TransactionEntity>, affectWalletBalance: Boolean = true) {
        for (tx in txList) {
            insertRawTransaction(tx)
            if (affectWalletBalance) {
                applyBalanceEffect(tx)
            }
        }
    }

    @Transaction
    suspend fun editTransactionAtomic(updated: TransactionEntity) {
        val existing = getTransactionById(updated.id)
        if (existing != null) {
            reverseBalanceEffect(existing)
        }
        insertRawTransaction(updated.copy(isDirtyForSync = true))
        applyBalanceEffect(updated)
    }

    @Transaction
    suspend fun deleteTransactionAtomic(txId: String) {
        val existing = getTransactionById(txId) ?: return
        reverseBalanceEffect(existing)
        deleteRawTransactionById(txId)
    }

    // Lapis 3: Kotak Notifikasi Bank Dilewati & Antrean Konfirmasi
    @Query("SELECT * FROM skipped_notifications ORDER BY receivedAtMs DESC LIMIT 30")
    fun observeSkippedNotifications(): Flow<List<SkippedNotificationEntity>>

    @Query("SELECT * FROM skipped_notifications ORDER BY receivedAtMs DESC LIMIT 50")
    suspend fun getAllSkippedNotificationsSnapshot(): List<SkippedNotificationEntity>

    @Query("SELECT * FROM skipped_notifications WHERE receivedAtMs >= :sinceMs")
    suspend fun getSkippedSince(sinceMs: Long): List<SkippedNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkippedNotification(item: SkippedNotificationEntity)

    @Query("DELETE FROM skipped_notifications WHERE id = :id")
    suspend fun deleteSkippedNotificationById(id: String)

    @Query("DELETE FROM skipped_notifications")
    suspend fun clearAllSkippedNotifications()

    // Talangan & Split Bill (Piutang Tracker)
    @Query("SELECT * FROM receivables ORDER BY isSettled ASC, createdAtEpochMs DESC")
    fun observeReceivables(): Flow<List<ReceivableEntity>>

    @Query("SELECT * FROM receivables ORDER BY isSettled ASC, createdAtEpochMs DESC")
    suspend fun getAllReceivablesSnapshot(): List<ReceivableEntity>

    @Query("SELECT * FROM receivables WHERE id = :id LIMIT 1")
    suspend fun getReceivableById(id: String): ReceivableEntity?

    @Query("SELECT * FROM receivables WHERE isDirtyForSync = 1")
    suspend fun getDirtyReceivables(): List<ReceivableEntity>

    @Query("UPDATE receivables SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markReceivablesSynced(ids: List<String>)

    @Upsert
    suspend fun upsertReceivable(item: ReceivableEntity)

    @Query("DELETE FROM receivables WHERE id = :id")
    suspend fun deleteReceivableById(id: String)

    // Auto-Belajar Merchant (Smart Rules)
    @Query("SELECT * FROM merchant_rules")
    suspend fun getAllMerchantRules(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE merchantPattern = :pattern LIMIT 1")
    suspend fun getMerchantRule(pattern: String): MerchantRuleEntity?

    @Upsert
    suspend fun upsertMerchantRule(rule: MerchantRuleEntity)

    // Kantong Alokasi / Sinking Funds (Saving Goals)
    @Query("SELECT * FROM saving_goals ORDER BY createdAtEpochMs ASC")
    fun observeSavingGoals(): Flow<List<SavingGoalEntity>>

    @Query("SELECT * FROM saving_goals ORDER BY createdAtEpochMs ASC")
    suspend fun getSavingGoalsSnapshot(): List<SavingGoalEntity>

    @Upsert
    suspend fun upsertSavingGoal(goal: SavingGoalEntity)

    @Query("DELETE FROM saving_goals WHERE id = :id")
    suspend fun deleteSavingGoalById(id: String)
}
