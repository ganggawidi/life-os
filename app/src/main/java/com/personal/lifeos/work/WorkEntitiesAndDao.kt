package com.personal.lifeos.work

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "work_employees",
    indices = [Index("nama")]
)
data class WorkEmployeeEntity(
    @PrimaryKey val id: String,
    val orderNo: Int = 0,          // Kolom 1: NO
    val nama: String,              // Kolom 2: NAMA
    val kedudukan: String = "",    // Kolom 8: KEDUDUKAN
    val kategori: String = "",     // Kolom 9: KATEGORI
    val rumpun: String = "",       // Kolom 10: RUMPUN
    val tingkat: String = "",      // Kolom 11: TINGKAT
    val kelUker: String = "",      // Kolom 12: KEL UKER
    val status: String = "",       // Kolom 13: STATUS
    val extraInfo: String = "",    // Kolom tambahan opsional (NIP / Jabatan / Kontak / Catatan)
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "jdih_documents",
    indices = [Index("createdAtMs")]
)
data class JdihDocumentEntity(
    @PrimaryKey val id: String,
    val docType: String,           // UU, PP, Perpres, Permen/Perban, SK, SE, SOP, Dokumen
    val docNumber: String = "",
    val docYear: Int = 2026,
    val title: String,
    val status: String = "Berlaku", // Berlaku, Diubah, Dicabut
    val tags: String = "",
    val fileName: String = "",
    val fullText: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "jdih_chunks",
    indices = [Index("documentId")]
)
data class JdihChunkEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val chunkIndex: Int,
    val heading: String,
    val content: String
)

@Entity(
    tableName = "notion_sync_links",
    indices = [Index("notionPageId")]
)
data class NotionSyncLinkEntity(
    @PrimaryKey val id: String,    // "$localTable:$localId"
    val localTable: String,        // "todos", "notes", "reminders"
    val localId: String,
    val notionPageId: String,
    val lastSyncedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "work_ai_messages",
    indices = [Index("createdAtMs")]
)
data class WorkAiMessageEntity(
    @PrimaryKey val id: String,
    val isUser: Boolean,
    val content: String,
    val citationsSummary: String = "",
    val actionSummary: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Dao
interface WorkDao {

    // ===== DATA PEGAWAI =====
    @Query("SELECT * FROM work_employees ORDER BY CASE WHEN orderNo > 0 THEN orderNo ELSE 999999 END ASC, nama ASC")
    fun observeEmployees(): Flow<List<WorkEmployeeEntity>>

    @Query("SELECT * FROM work_employees ORDER BY CASE WHEN orderNo > 0 THEN orderNo ELSE 999999 END ASC, nama ASC")
    suspend fun getAllEmployeesSnapshot(): List<WorkEmployeeEntity>

    @Upsert
    suspend fun upsertEmployee(employee: WorkEmployeeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmployeesBatch(employees: List<WorkEmployeeEntity>)

    @Query("DELETE FROM work_employees WHERE id = :id")
    suspend fun deleteEmployeeById(id: String)

    @Query("DELETE FROM work_employees")
    suspend fun clearAllEmployees()

    // ===== JDIH & REGULASI =====
    @Query("SELECT * FROM jdih_documents ORDER BY docYear DESC, updatedAtMs DESC")
    fun observeJdihDocuments(): Flow<List<JdihDocumentEntity>>

    @Query("SELECT * FROM jdih_documents ORDER BY docYear DESC, updatedAtMs DESC")
    suspend fun getAllJdihDocumentsSnapshot(): List<JdihDocumentEntity>

    @Query("SELECT * FROM jdih_documents WHERE id = :id LIMIT 1")
    suspend fun getJdihDocumentById(id: String): JdihDocumentEntity?

    @Upsert
    suspend fun upsertJdihDocument(doc: JdihDocumentEntity)

    @Query("DELETE FROM jdih_documents WHERE id = :id")
    suspend fun deleteJdihDocumentById(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJdihChunks(chunks: List<JdihChunkEntity>)

    @Query("DELETE FROM jdih_chunks WHERE documentId = :docId")
    suspend fun deleteChunksForDocument(docId: String)

    @Query("SELECT * FROM jdih_chunks WHERE documentId = :docId ORDER BY chunkIndex ASC")
    suspend fun getChunksForDocument(docId: String): List<JdihChunkEntity>

    @Query("SELECT * FROM jdih_chunks")
    suspend fun getAllJdihChunksSnapshot(): List<JdihChunkEntity>

    // ===== NOTION SYNC LINKS =====
    @Query("SELECT * FROM notion_sync_links")
    suspend fun getAllNotionLinksSnapshot(): List<NotionSyncLinkEntity>

    @Query("SELECT * FROM notion_sync_links WHERE id = :id LIMIT 1")
    suspend fun getNotionLinkById(id: String): NotionSyncLinkEntity?

    @Query("SELECT * FROM notion_sync_links WHERE notionPageId = :pageId LIMIT 1")
    suspend fun getNotionLinkByPageId(pageId: String): NotionSyncLinkEntity?

    @Upsert
    suspend fun upsertNotionLink(link: NotionSyncLinkEntity)

    @Query("DELETE FROM notion_sync_links WHERE id = :id")
    suspend fun deleteNotionLinkById(id: String)

    // ===== WORK AI MESSAGES =====
    @Query("SELECT * FROM work_ai_messages ORDER BY createdAtMs ASC")
    fun observeWorkAiMessages(): Flow<List<WorkAiMessageEntity>>

    @Query("SELECT * FROM work_ai_messages ORDER BY createdAtMs DESC LIMIT 12")
    suspend fun getRecentWorkAiMessages(): List<WorkAiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkAiMessage(msg: WorkAiMessageEntity)

    @Query("DELETE FROM work_ai_messages")
    suspend fun clearWorkAiMessages()
}
