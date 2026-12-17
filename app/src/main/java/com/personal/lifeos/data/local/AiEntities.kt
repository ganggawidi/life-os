package com.personal.lifeos.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "receipt_line_items",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("transactionId")]
)
data class ReceiptLineItemEntity(
    @PrimaryKey val id: String,
    val transactionId: String,
    val itemName: String,
    val quantity: Int = 1,
    val unitPrice: Long = 0L,
    val subtotal: Long
)

@Entity(
    tableName = "ai_messages",
    indices = [Index("createdAtEpochMs")]
)
data class AiMessageEntity(
    @PrimaryKey val id: String,
    val isUser: Boolean,
    val content: String,
    val actionSummary: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface AiAndReceiptDao {
    @Query("SELECT * FROM receipt_line_items WHERE transactionId = :txId")
    suspend fun getLineItemsForTransaction(txId: String): List<ReceiptLineItemEntity>

    @Query("SELECT * FROM receipt_line_items")
    suspend fun getAllLineItemsSnapshot(): List<ReceiptLineItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItems(items: List<ReceiptLineItemEntity>)

    @Query("SELECT * FROM ai_messages ORDER BY createdAtEpochMs ASC")
    fun observeMessages(): Flow<List<AiMessageEntity>>

    @Query("SELECT * FROM ai_messages ORDER BY createdAtEpochMs DESC LIMIT 12")
    suspend fun getRecentMessagesSnapshot(): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(msg: AiMessageEntity)

    @Query("DELETE FROM ai_messages")
    suspend fun clearConversation()
}
