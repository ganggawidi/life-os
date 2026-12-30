package com.personal.lifeos.work

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.lifeos.LifeOsApp
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WorkOsUiState(
    val employees: List<WorkEmployeeEntity> = emptyList(),
    val jdihDocuments: List<JdihDocumentEntity> = emptyList(),
    val aiMessages: List<WorkAiMessageEntity> = emptyList(),
    val notionConfigured: Boolean = false,
    val lastNotionStatus: String = "",
    val workCalendarFilter: String = "",
    val isBusy: Boolean = false,
    val busyLabel: String = "",
    val statusBanner: String? = null
)

private data class WorkTransient(
    val isBusy: Boolean = false,
    val busyLabel: String = "",
    val banner: String? = null
)

class WorkOsViewModel(private val app: LifeOsApp) : ViewModel() {

    private val workDao = app.database.workDao()
    private val transient = MutableStateFlow(WorkTransient())

    val uiState: StateFlow<WorkOsUiState> = combine(
        combine(workDao.observeEmployees(), workDao.observeJdihDocuments(), workDao.observeWorkAiMessages()) { e, j, m ->
            Triple(e, j, m)
        },
        combine(app.preferences.notionConfigured, app.preferences.lastNotionSyncStatus, app.preferences.workCalendarFilter) { c, s, f ->
            Triple(c, s, f)
        },
        transient
    ) { dataTriple, prefTriple, tr ->
        WorkOsUiState(
            employees = dataTriple.first,
            jdihDocuments = dataTriple.second,
            aiMessages = dataTriple.third,
            notionConfigured = prefTriple.first,
            lastNotionStatus = prefTriple.second,
            workCalendarFilter = prefTriple.third,
            isBusy = tr.isBusy,
            busyLabel = tr.busyLabel,
            statusBanner = tr.banner
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkOsUiState())

    fun dismissBanner() {
        transient.value = transient.value.copy(banner = null)
    }

    // ===== DATA PEGAWAI =====
    fun saveEmployee(entity: WorkEmployeeEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            workDao.upsertEmployee(entity.copy(updatedAtMs = System.currentTimeMillis()))
            transient.value = transient.value.copy(banner = "Data pegawai '${entity.nama}' disimpan.")
        }
    }

    fun deleteEmployee(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            workDao.deleteEmployeeById(id)
        }
    }

    fun clearAllEmployees() {
        viewModelScope.launch(Dispatchers.IO) {
            workDao.clearAllEmployees()
            transient.value = transient.value.copy(banner = "Seluruh data pegawai dikosongkan.")
        }
    }

    fun importEmployeesFromText(rawCsvOrTsv: String, replaceExisting: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val parsed = EmployeeCsvImporter.parseCsvOrTsv(rawCsvOrTsv)
            if (parsed.isEmpty()) {
                transient.value = transient.value.copy(banner = "Tidak ditemukan baris pegawai valid. Pastikan ada kolom NAMA.")
                return@launch
            }
            if (replaceExisting) {
                workDao.clearAllEmployees()
            }
            workDao.upsertEmployeesBatch(parsed)
            transient.value = transient.value.copy(banner = "Berhasil mengimpor ${parsed.size} data pegawai.")
        }
    }

    fun importEmployeesFromUri(context: Context, uri: Uri, replaceExisting: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            transient.value = transient.value.copy(
                isBusy = true,
                busyLabel = "Membaca file Excel / CSV pegawai..."
            )
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                transient.value = transient.value.copy(
                    isBusy = false,
                    busyLabel = "",
                    banner = "Gagal membaca berkas Excel / CSV pegawai."
                )
                return@launch
            }
            val parsedRes = EmployeeCsvImporter.parseBytes(bytes)
            parsedRes.fold(
                onSuccess = { parsed ->
                    if (replaceExisting) {
                        workDao.clearAllEmployees()
                    }
                    workDao.upsertEmployeesBatch(parsed)
                    transient.value = transient.value.copy(
                        isBusy = false,
                        busyLabel = "",
                        banner = "Berhasil mengimpor ${parsed.size} data pegawai."
                    )
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        busyLabel = "",
                        banner = err.message ?: "Gagal membaca berkas Excel / CSV pegawai."
                    )
                }
            )
        }
    }

    // ===== JDIH & REGULASI =====
    fun saveJdihDocument(
        existingId: String?,
        docType: String,
        docNumber: String,
        docYear: Int,
        title: String,
        status: String,
        tags: String,
        fileName: String,
        fullText: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val docId = existingId ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val doc = JdihDocumentEntity(
                id = docId,
                docType = docType,
                docNumber = docNumber.trim(),
                docYear = docYear,
                title = title.trim(),
                status = status,
                tags = tags.trim(),
                fileName = fileName.trim(),
                fullText = fullText.trim(),
                createdAtMs = now,
                updatedAtMs = now
            )
            val chunks = JdihDocumentProcessor.chunkDocumentText(docId, doc.fullText)
            workDao.deleteChunksForDocument(docId)
            workDao.upsertJdihDocument(doc)
            workDao.insertJdihChunks(chunks)
            transient.value = transient.value.copy(
                banner = "Dokumen JDIH disimpan & diindeks (${chunks.size} bagian/pasal)."
            )
        }
    }

    fun deleteJdihDocument(docId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            workDao.deleteChunksForDocument(docId)
            workDao.deleteJdihDocumentById(docId)
            transient.value = transient.value.copy(banner = "Dokumen JDIH dihapus.")
        }
    }

    suspend fun extractJdihFile(context: Context, uri: Uri): Result<ExtractedJdihFile> {
        transient.value = transient.value.copy(isBusy = true, busyLabel = "Mengekstrak teks dokumen JDIH...")
        val res = JdihDocumentProcessor.extractTextFromUri(
            context = context,
            uri = uri,
            geminiApiKey = app.preferences.geminiApiKey.value,
            provider = app.preferences.aiProvider.value,
            openRouterApiKey = app.preferences.openRouterApiKey.value,
            openRouterVisionModel = app.preferences.openRouterVisionModel.value
        )
        transient.value = transient.value.copy(isBusy = false, busyLabel = "")
        return res
    }

    suspend fun searchJdihChunks(query: String): List<ScoredJdihChunk> = withContext(Dispatchers.IO) {
        val docs = workDao.getAllJdihDocumentsSnapshot()
        val chunks = workDao.getAllJdihChunksSnapshot()
        JdihDocumentProcessor.searchRelevantChunks(query, docs, chunks, limit = 15)
    }

    // ===== NOTION SYNC =====
    fun syncNotionNow() {
        if (transient.value.isBusy) return
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, busyLabel = "Menyinkronkan Tugas, Reminder & Note dengan Notion...")
            val res = NotionSyncManager.syncAll(app)
            val msg = res.fold(onSuccess = { it.message }, onFailure = { it.message ?: "Gagal sinkron Notion." })
            transient.value = transient.value.copy(isBusy = false, busyLabel = "", banner = msg)
        }
    }

    // ===== WORK AI AGENT =====
    fun sendWorkAiPrompt(prompt: String) {
        val clean = prompt.trim()
        if (clean.isBlank() || transient.value.isBusy) return

        viewModelScope.launch {
            workDao.insertWorkAiMessage(
                WorkAiMessageEntity(
                    id = UUID.randomUUID().toString(),
                    isUser = true,
                    content = clean
                )
            )
            transient.value = transient.value.copy(isBusy = true, busyLabel = "Work AI Agent sedang menganalisis...")

            val history = workDao.getRecentWorkAiMessages()
                .reversed()
                .dropLast(1)
                .map { it.isUser to it.content }

            val res = WorkAiAgent.chatWithWorkKnowledge(
                app = app,
                userMessage = clean,
                recentHistory = history,
                onStepUpdate = { step ->
                    transient.value = transient.value.copy(busyLabel = step)
                }
            )

            res.onSuccess { turn ->
                workDao.insertWorkAiMessage(
                    WorkAiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        content = turn.replyText,
                        citationsSummary = turn.citationsSummary,
                        actionSummary = turn.actionSummary
                    )
                )
            }.onFailure { err ->
                workDao.insertWorkAiMessage(
                    WorkAiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        content = err.message ?: "Gagal menghubungi Work AI Agent."
                    )
                )
            }
            transient.value = transient.value.copy(isBusy = false, busyLabel = "")
        }
    }

    fun clearWorkAiChat() {
        viewModelScope.launch(Dispatchers.IO) {
            workDao.clearWorkAiMessages()
        }
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WorkOsViewModel(app) as T
        }
    }
}
