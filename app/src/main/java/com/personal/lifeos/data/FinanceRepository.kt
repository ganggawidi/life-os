package com.personal.lifeos.data

import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.FinanceDao
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.MerchantRuleEntity
import com.personal.lifeos.data.local.ReceivableEntity
import com.personal.lifeos.data.local.SavingGoalEntity
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.sync.SyncTombstoneTracker
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class FinanceRepository(private val dao: FinanceDao) {

    val wallets: Flow<List<WalletEntity>> = dao.observeWallets()
    val categories: Flow<List<CategoryEntity>> = dao.observeCategories()
    val transactions: Flow<List<TransactionEntity>> = dao.observeTransactions()
    val skippedNotifications: Flow<List<SkippedNotificationEntity>> = dao.observeSkippedNotifications()
    val receivables: Flow<List<ReceivableEntity>> = dao.observeReceivables()
    val savingGoals: Flow<List<SavingGoalEntity>> = dao.observeSavingGoals()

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
        if (type == TxType.RECEIVABLE) {
            dao.upsertReceivable(
                ReceivableEntity(
                    id = UUID.randomUUID().toString(),
                    personName = merchant.ifBlank { "Teman / Kantor" },
                    description = note.ifBlank { "Talangan / Split Bill" },
                    amount = amount,
                    sourceWalletId = walletId,
                    linkedTransactionId = entity.id
                )
            )
        }
        SyncTombstoneTracker.notifyMutation()
        return entity
    }

    suspend fun updateTransaction(entity: TransactionEntity) {
        val prev = dao.getTransactionById(entity.id)
        dao.editTransactionAtomic(entity)
        learnMerchantRuleFromEdit(entity)
        if (entity.type == TxType.RECEIVABLE && prev?.type != TxType.RECEIVABLE) {
            val alreadyLinked = dao.getAllReceivablesSnapshot().any { it.linkedTransactionId == entity.id }
            if (!alreadyLinked) {
                dao.upsertReceivable(
                    ReceivableEntity(
                        id = UUID.randomUUID().toString(),
                        personName = entity.merchant.ifBlank { "Teman / Kantor" },
                        description = entity.note.ifBlank { "Ubah dari transaksi" },
                        amount = entity.amount,
                        sourceWalletId = entity.walletId,
                        linkedTransactionId = entity.id
                    )
                )
            }
        }
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteTransaction(id: String) {
        dao.deleteTransactionAtomic(id)
        SyncTombstoneTracker.recordDeletion("transactions", id)
    }

    suspend fun deleteTransactionRawOnly(id: String) {
        dao.deleteRawTransactionById(id)
        SyncTombstoneTracker.recordDeletion("transactions", id)
    }

    suspend fun setWalletBalance(walletId: String, exactBalance: Long) {
        dao.setExactWalletBalance(walletId, exactBalance)
        SyncTombstoneTracker.notifyMutation()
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
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun updateCategoryBudget(category: CategoryEntity, newBudget: Long) {
        dao.upsertCategory(category.copy(monthlyBudget = newBudget.coerceAtLeast(0L), updatedAt = System.currentTimeMillis(), isDirtyForSync = true))
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun importBatch(txList: List<TransactionEntity>, affectWalletBalance: Boolean = false) {
        dao.recordBatchTransactionsAtomic(txList, affectWalletBalance)
        SyncTombstoneTracker.notifyMutation()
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
        SyncTombstoneTracker.notifyMutation()
    }

    /**
     * Deteksi transfer internal otomatis dalam jendela 3 menit (180.000 ms):
     * 1) Pasangan lawan arah (EXPENSE di dompet A + INCOME di dompet B dengan nominal identik), ATAU
     * 2) Dua notifikasi bernominal identik di 2 dompet berbeda dalam <= 3 menit di mana salah satunya
     *    mengindikasikan Transfer Rekening / Top Up (mencegah double-counting seperti myBCA -> BRImo).
     */
    suspend fun tryMergeInternalTransfer(
        incomingWalletId: String,
        incomingAmount: Long,
        incomingType: String,
        incomingTimeMs: Long,
        incomingHintText: String = "",
        windowMs: Long = 180_000L
    ): TransactionEntity? {
        if (incomingType != TxType.EXPENSE && incomingType != TxType.INCOME) return null
        val recent = dao.getTransactionsSince(incomingTimeMs - windowMs)
        val match = recent.firstOrNull { tx ->
            if (tx.walletId == incomingWalletId || tx.amount != incomingAmount) return@firstOrNull false
            if (kotlin.math.abs(incomingTimeMs - tx.occurredAt) > windowMs) return@firstOrNull false

            val oppositeDir = (tx.type == TxType.EXPENSE && incomingType == TxType.INCOME) ||
                (tx.type == TxType.INCOME && incomingType == TxType.EXPENSE)

            val txHint = "${tx.merchant} ${tx.rawNotification.orEmpty()}".lowercase()
            val incHint = incomingHintText.lowercase()
            val looksLikeTransferPair = (tx.type == TxType.EXPENSE && incomingType == TxType.EXPENSE) &&
                (txHint.contains("transfer") || txHint.contains("top up") || incHint.contains("transfer") || incHint.contains("rekening"))

            oppositeDir || looksLikeTransferPair
        } ?: return null

        val matchHint = "${match.merchant} ${match.rawNotification.orEmpty()}".lowercase()
        val matchIsSender = when {
            match.type == TxType.EXPENSE && incomingType == TxType.INCOME -> true
            match.type == TxType.INCOME && incomingType == TxType.EXPENSE -> false
            matchHint.contains("transfer rekening") || matchHint.contains("transfer ke") || matchHint.contains("pengeluaran") -> true
            else -> false
        }

        val sourceWallet = if (matchIsSender) match.walletId else incomingWalletId
        val targetWallet = if (matchIsSender) incomingWalletId else match.walletId

        val merged = match.copy(
            walletId = sourceWallet,
            targetWalletId = targetWallet,
            type = TxType.TRANSFER,
            categoryId = "cat_transfer",
            merchant = "Transfer Internal"
        )
        dao.editTransactionAtomic(merged)
        SyncTombstoneTracker.notifyMutation()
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

    suspend fun settleReceivable(receivableId: String, receivingWalletId: String) {
        val r = dao.getReceivableById(receivableId) ?: return
        if (r.isSettled) return
        val now = System.currentTimeMillis()

        val reimburseTx = TransactionEntity(
            id = UUID.randomUUID().toString(),
            walletId = receivingWalletId,
            categoryId = "cat_other",
            amount = r.amount,
            type = TxType.REIMBURSE,
            merchant = "Pelunasan: ${r.personName}",
            note = r.description,
            source = TxSource.MANUAL,
            occurredAt = now
        )
        dao.recordTransactionAtomic(reimburseTx)
        dao.upsertReceivable(
            r.copy(
                isSettled = true,
                settledWalletId = receivingWalletId,
                settledAtEpochMs = now,
                isDirtyForSync = true
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteReceivableOnly(receivableId: String) {
        dao.deleteReceivableById(receivableId)
        SyncTombstoneTracker.recordDeletion("receivables", receivableId)
    }

    // Auto-Belajar Merchant (Merchant Memory)
    private fun normalizeMerchantKey(raw: String): String {
        return raw.trim().lowercase()
            .replace(Regex("\\s+"), " ")
            .take(48)
    }

    private suspend fun learnMerchantRuleFromEdit(tx: TransactionEntity) {
        val key = normalizeMerchantKey(tx.merchant)
        val ignoredGeneric = setOf("", "transaksi", "pengeluaran", "pemasukan", "transfer internal", "transaksi struk", "transaksi ai")
        if (key.length < 3 || key in ignoredGeneric) return
        dao.upsertMerchantRule(
            MerchantRuleEntity(
                merchantPattern = key,
                preferredCategoryId = tx.categoryId,
                preferredType = tx.type,
                preferredTargetWalletId = tx.targetWalletId,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun resolveLearnedMerchantRule(merchant: String, rawText: String): MerchantRuleEntity? {
        val key = normalizeMerchantKey(merchant)
        if (key.length >= 3) {
            dao.getMerchantRule(key)?.let { return it }
        }
        val hay = "$key ${rawText.lowercase()}"
        return dao.getAllMerchantRules()
            .filter { it.merchantPattern.length >= 4 }
            .maxByOrNull { it.merchantPattern.length.takeIf { _ -> hay.contains(it.merchantPattern) } ?: -1 }
            ?.takeIf { hay.contains(it.merchantPattern) }
    }

    // Kantong Alokasi / Sinking Funds
    suspend fun saveSavingGoal(
        existingId: String?,
        title: String,
        targetAmount: Long,
        allocatedAmount: Long,
        linkedWalletId: String
    ) {
        dao.upsertSavingGoal(
            SavingGoalEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                title = title.trim().ifBlank { "Kantong Tabungan" },
                targetAmount = targetAmount.coerceAtLeast(1_000L),
                allocatedAmount = allocatedAmount.coerceAtLeast(0L),
                linkedWalletId = linkedWalletId
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteSavingGoal(id: String) {
        dao.deleteSavingGoalById(id)
    }
}
