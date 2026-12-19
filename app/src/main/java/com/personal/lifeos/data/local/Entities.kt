package com.personal.lifeos.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "wallets")
data class WalletEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String, // BANK, EWALLET, CASH
    val balance: Long,
    val packageNamesCsv: String = "",
    val sortOrder: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String, // EXPENSE, INCOME, TRANSFER
    val monthlyBudget: Long = 0L,
    val sortOrder: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index("walletId"),
        Index("targetWalletId"),
        Index("categoryId"),
        Index("occurredAt")
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val walletId: String,
    val targetWalletId: String? = null,
    val categoryId: String,
    val amount: Long,
    val type: String, // EXPENSE, INCOME, TRANSFER
    val merchant: String,
    val note: String = "",
    val source: String = "MANUAL", // MANUAL, NOTIF_AUTO, NOTION_IMPORT
    val rawNotification: String? = null,
    val occurredAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

object TxType {
    const val EXPENSE = "EXPENSE"
    const val INCOME = "INCOME"
    const val TRANSFER = "TRANSFER"
    const val RECEIVABLE = "RECEIVABLE" // Talangan / Split Bill (potong saldo dompet, bukan pengeluaran pribadi)
    const val REIMBURSE = "REIMBURSE"   // Pelunasan talangan (tambah saldo dompet, bukan gaji/pemasukan pribadi)
}

@Entity(
    tableName = "receivables",
    indices = [Index("isSettled"), Index("createdAtEpochMs")]
)
data class ReceivableEntity(
    @PrimaryKey val id: String,
    val personName: String,
    val description: String,
    val amount: Long,
    val sourceWalletId: String,
    val linkedTransactionId: String? = null,
    val isSettled: Boolean = false,
    val settledWalletId: String? = null,
    val settledAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(tableName = "merchant_rules")
data class MerchantRuleEntity(
    @PrimaryKey val merchantPattern: String, // lowercased normalized merchant name
    val preferredCategoryId: String,
    val preferredType: String = TxType.EXPENSE,
    val preferredTargetWalletId: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "saving_goals")
data class SavingGoalEntity(
    @PrimaryKey val id: String,
    val title: String,
    val targetAmount: Long,
    val allocatedAmount: Long,
    val linkedWalletId: String = "brimo",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

object TxSource {
    const val MANUAL = "MANUAL"
    const val NOTIF_AUTO = "NOTIF_AUTO"
    const val NOTION_IMPORT = "NOTION_IMPORT"
}

@Entity(
    tableName = "skipped_notifications",
    indices = [Index("receivedAtMs")]
)
data class SkippedNotificationEntity(
    @PrimaryKey val id: String,
    val packageName: String,
    val walletId: String,
    val walletName: String,
    val title: String,
    val body: String,
    val detectedAmount: Long?,
    val reason: String,
    val receivedAtMs: Long
)
