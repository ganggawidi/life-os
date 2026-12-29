package com.personal.lifeos.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.ai.AiChatRoom
import com.personal.lifeos.ai.AiChatRoomStore
import com.personal.lifeos.ai.AiToolExecutor
import com.personal.lifeos.ai.AssistantMemoryTier
import com.personal.lifeos.ai.AssistantMemoryType
import com.personal.lifeos.ai.GeminiClient
import com.personal.lifeos.ai.HybridDocumentOcrEngine
import com.personal.lifeos.ai.LearnedBehaviorPattern
import com.personal.lifeos.ai.LocalInstantAiEngine
import com.personal.lifeos.ai.PendingAgentApproval
import com.personal.lifeos.ai.PersonalAssistantMemory
import com.personal.lifeos.ai.ProactiveInsightCard
import com.personal.lifeos.ai.ScanDocMode
import com.personal.lifeos.ai.ScannedReceiptItem
import com.personal.lifeos.ai.SmartScanResult
import com.personal.lifeos.ai.SystemLearningEngine
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.AiMemoryEntity
import com.personal.lifeos.data.local.AiMessageEntity
import com.personal.lifeos.data.local.ReceiptLineItemEntity
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WearableActivityEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class AiUiState(
    val messages: List<AiMessageEntity> = emptyList(),
    val rooms: List<AiChatRoom> = emptyList(),
    val activeRoomId: String = "",
    val activeRoomTitle: String = "Obrolan Utama",
    val streamingReply: String = "",
    val isSending: Boolean = false,
    val isScanningImage: Boolean = false,
    val scanStatusLabel: String = "",
    val selectedScanMode: ScanDocMode = ScanDocMode.AUTO_RECEIPT_HEALTH,
    val canRetryWithCloudVision: Boolean = false,
    val pendingScanResult: SmartScanResult? = null,
    val scanError: String? = null,
    val hasApiKey: Boolean = false,
    val activeProviderLabel: String = "Auto",
    val proactiveBriefingsEnabled: Boolean = true,
    val deepReasoningMode: Boolean = false,
    val learnedPatterns: List<LearnedBehaviorPattern> = emptyList(),
    val memories: List<AiMemoryEntity> = emptyList(),
    val proactiveInsights: List<ProactiveInsightCard> = emptyList(),
    val pendingApproval: PendingAgentApproval? = null
)

private data class AiTransient(
    val isSending: Boolean = false,
    val streamingReply: String = "",
    val isScanning: Boolean = false,
    val scanStatusLabel: String = "",
    val selectedScanMode: ScanDocMode = ScanDocMode.AUTO_RECEIPT_HEALTH,
    val lastScannedUri: Uri? = null,
    val lastPhotoCachePath: String = "",
    val canRetryWithCloudVision: Boolean = false,
    val scanResult: SmartScanResult? = null,
    val scanError: String? = null,
    val proactiveInsights: List<ProactiveInsightCard> = emptyList()
)

class AiAssistantViewModel(private val app: LifeOsApp) : ViewModel() {

    private val dao = app.database.aiAndReceiptDao()
    private val toolExecutor = AiToolExecutor(app)
    private val transient = MutableStateFlow(AiTransient())
    private val roomsState = MutableStateFlow<List<AiChatRoom>>(emptyList())
    private val activeRoomIdState = MutableStateFlow("")

    init {
        viewModelScope.launch {
            val legacy = runCatching { dao.getRecentMessagesSnapshot().reversed() }.getOrDefault(emptyList())
            val loaded = AiChatRoomStore.loadRooms(app, legacy)
            roomsState.value = loaded
            activeRoomIdState.value = loaded.firstOrNull()?.id.orEmpty()
        }
    }

    private fun appendMessageToActiveRoom(msg: AiMessageEntity) {
        val curRooms = roomsState.value.toMutableList()
        var activeId = activeRoomIdState.value
        if (curRooms.isEmpty()) {
            val fresh = AiChatRoomStore.createNewRoom("Obrolan Utama")
            curRooms.add(fresh)
            activeId = fresh.id
            activeRoomIdState.value = activeId
        }
        val idx = curRooms.indexOfFirst { it.id == activeId }.takeIf { it >= 0 } ?: 0
        val room = curRooms[idx]
        val updatedTitle = if (msg.isUser && room.messages.isEmpty()) {
            msg.content.trim().take(36).ifBlank { room.title }
        } else room.title
        val updatedRoom = room.copy(
            title = updatedTitle,
            updatedAtMs = msg.createdAtEpochMs,
            messages = (room.messages + msg).takeLast(80)
        )
        curRooms[idx] = updatedRoom
        val sorted = curRooms.sortedByDescending { it.updatedAtMs }
        roomsState.value = sorted
        AiChatRoomStore.saveRooms(app, sorted)
    }

    fun createNewRoom() {
        val fresh = AiChatRoomStore.createNewRoom("Obrolan Baru")
        val updated = listOf(fresh) + roomsState.value
        roomsState.value = updated
        activeRoomIdState.value = fresh.id
        AiChatRoomStore.saveRooms(app, updated)
    }

    fun switchRoom(roomId: String) {
        if (roomsState.value.any { it.id == roomId }) {
            activeRoomIdState.value = roomId
        }
    }

    fun deleteRoom(roomId: String) {
        val remaining = roomsState.value.filterNot { it.id == roomId }
        val finalRooms = if (remaining.isEmpty()) {
            listOf(AiChatRoomStore.createNewRoom("Obrolan Utama"))
        } else remaining
        roomsState.value = finalRooms
        if (activeRoomIdState.value == roomId || finalRooms.none { it.id == activeRoomIdState.value }) {
            activeRoomIdState.value = finalRooms.first().id
        }
        AiChatRoomStore.saveRooms(app, finalRooms)
    }

    val uiState: StateFlow<AiUiState> = combine(
        combine(roomsState, activeRoomIdState, dao.observeMemories(), SystemLearningEngine.patterns) { rms, activeId, mem, pat ->
            val activeRoom = rms.firstOrNull { it.id == activeId } ?: rms.firstOrNull()
            listOf(rms, activeRoom, mem, pat)
        },
        combine(
            app.preferences.geminiApiKey,
            app.preferences.openRouterApiKey,
            app.preferences.aiProvider,
            app.preferences.openRouterModel
        ) { gKey, orKey, prov, orModel -> listOf(gKey, orKey, prov, orModel) },
        combine(app.preferences.proactiveBriefingsEnabled, app.preferences.aiDeepReasoningMode) { p, d -> p to d },
        SystemLearningEngine.pendingApproval,
        transient
    ) { dataList, keyList, prefPair, approval, tr ->
        @Suppress("UNCHECKED_CAST")
        val rms = dataList[0] as List<AiChatRoom>
        val activeRoom = dataList[1] as? AiChatRoom
        @Suppress("UNCHECKED_CAST")
        val mems = dataList[2] as List<AiMemoryEntity>
        @Suppress("UNCHECKED_CAST")
        val pats = dataList[3] as List<LearnedBehaviorPattern>

        val gKey = keyList[0]
        val orKey = keyList[1]
        val prov = keyList[2]
        val orModel = keyList[3]
        val providerLabel = when {
            prov == "OPENROUTER" || (prov == "AUTO" && gKey.isBlank() && orKey.isNotBlank()) ->
                "OpenRouter ($orModel)"
            prov == "AUTO" && gKey.isNotBlank() && orKey.isNotBlank() ->
                "Auto (Gemini + OpenRouter)"
            else -> "Google Gemini"
        }
        AiUiState(
            messages = activeRoom?.messages.orEmpty(),
            rooms = rms,
            activeRoomId = activeRoom?.id.orEmpty(),
            activeRoomTitle = activeRoom?.title ?: "Obrolan Utama",
            memories = mems,
            learnedPatterns = pats,
            streamingReply = tr.streamingReply,
            isSending = tr.isSending,
            isScanningImage = tr.isScanning,
            scanStatusLabel = tr.scanStatusLabel,
            selectedScanMode = tr.selectedScanMode,
            canRetryWithCloudVision = tr.canRetryWithCloudVision,
            pendingScanResult = tr.scanResult,
            scanError = tr.scanError,
            hasApiKey = gKey.isNotBlank() || orKey.isNotBlank(),
            activeProviderLabel = providerLabel,
            proactiveBriefingsEnabled = prefPair.first,
            deepReasoningMode = prefPair.second,
            proactiveInsights = tr.proactiveInsights,
            pendingApproval = approval
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiUiState())

    fun setDeepReasoningMode(enabled: Boolean) {
        app.preferences.setAiDeepReasoningMode(enabled)
    }

    fun refreshProactiveInsights() {
        viewModelScope.launch {
            val cards = runCatching { SystemLearningEngine.buildProactiveInsights(app) }.getOrDefault(emptyList())
            transient.value = transient.value.copy(proactiveInsights = cards)
        }
    }

    fun approvePendingAction() {
        val approval = SystemLearningEngine.pendingApproval.value ?: return
        SystemLearningEngine.clearApproval()
        viewModelScope.launch {
            val args = runCatching { org.json.JSONObject(approval.argsJson) }.getOrDefault(org.json.JSONObject())
            val (_, badge) = toolExecutor.execute(approval.toolName, args)
            appendMessageToActiveRoom(
                AiMessageEntity(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    content = "Aksi disetujui dan berhasil dieksekusi: ${badge ?: approval.title}.",
                    actionSummary = badge.orEmpty()
                )
            )
            refreshProactiveInsights()
        }
    }

    fun rejectPendingAction() {
        val approval = SystemLearningEngine.pendingApproval.value ?: return
        SystemLearningEngine.clearApproval()
        viewModelScope.launch {
            appendMessageToActiveRoom(
                AiMessageEntity(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    content = "Aksi '${approval.title}' dibatalkan atas permintaan Anda."
                )
            )
        }
    }

    fun addManualMemory(type: AssistantMemoryType, key: String, meaning: String, contextNote: String) {
        val k = key.trim()
        val m = meaning.trim()
        if (k.isBlank() || m.isBlank()) return
        viewModelScope.launch {
            val encoded = PersonalAssistantMemory.encode(
                tier = AssistantMemoryTier.HOT,
                type = type,
                key = k,
                meaning = m,
                context = contextNote.trim()
            )
            dao.insertMemory(AiMemoryEntity(id = UUID.randomUUID().toString(), fact = encoded))
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { dao.deleteMemoryById(id) }
    }

    fun deleteLearnedPattern(id: String) {
        SystemLearningEngine.deletePattern(app.applicationContext, id)
    }

    fun setGeminiApiKey(key: String) {
        app.preferences.setGeminiApiKey(key)
    }

    fun setProactiveBriefingsEnabled(enabled: Boolean) {
        app.preferences.setProactiveBriefingsEnabled(enabled)
        if (enabled) {
            com.personal.lifeos.ai.ProactiveBriefingWorker.scheduleAll(app)
        } else {
            com.personal.lifeos.ai.ProactiveBriefingWorker.cancelAll(app)
        }
    }

    fun clearChat() {
        val activeId = activeRoomIdState.value
        val updated = roomsState.value.map { r ->
            if (r.id == activeId) r.copy(messages = emptyList(), updatedAtMs = System.currentTimeMillis()) else r
        }
        roomsState.value = updated
        AiChatRoomStore.saveRooms(app, updated)
    }

    fun clearScanState() {
        transient.value = transient.value.copy(
            scanResult = null,
            scanError = null,
            isScanning = false,
            scanStatusLabel = "",
            lastScannedUri = null,
            lastPhotoCachePath = "",
            canRetryWithCloudVision = false
        )
    }

    fun setScanMode(mode: ScanDocMode) {
        transient.value = transient.value.copy(selectedScanMode = mode, scanError = null)
    }

    fun sendUserPrompt(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || transient.value.isSending) return

        viewModelScope.launch {
            appendMessageToActiveRoom(
                AiMessageEntity(
                    id = UUID.randomUUID().toString(),
                    isUser = true,
                    content = clean
                )
            )

            // Lapis 1: Jawab / eksekusi instan secara lokal (< 10 ms) tanpa menunggu jaringan!
            val instantLocal = runCatching { LocalInstantAiEngine.tryResolveInstant(app, clean) }.getOrNull()
            if (instantLocal != null) {
                appendMessageToActiveRoom(
                    AiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        content = instantLocal.replyText,
                        actionSummary = instantLocal.actionSummaries.joinToString(" · ")
                    )
                )
                return@launch
            }

            // Lapis 2: Pertanyaan terbuka / analitis -> tampilkan balon respons seketika + smooth streaming
            transient.value = transient.value.copy(
                isSending = true,
                streamingReply = "Menyusun jawaban..."
            )

            val activeMsgs = roomsState.value.firstOrNull { it.id == activeRoomIdState.value }?.messages.orEmpty()
            val history = activeMsgs
                .dropLast(1)
                .takeLast(8)
                .map { it.isUser to it.content }

            val apiKey = app.preferences.geminiApiKey.value
            val liveSnapshot = toolExecutor.buildLiveContextSnapshot(incomingUserMessage = clean)
            var lastUiEmitMs = 0L

            val result = GeminiClient.chatWithTools(
                apiKey = apiKey,
                userMessage = clean,
                liveContextSnapshot = liveSnapshot,
                recentHistory = history,
                deepReasoning = app.preferences.aiDeepReasoningMode.value,
                provider = app.preferences.aiProvider.value,
                openRouterApiKey = app.preferences.openRouterApiKey.value,
                openRouterModel = app.preferences.openRouterModel.value,
                onPartialText = { partial ->
                    val now = System.currentTimeMillis()
                    if (now - lastUiEmitMs >= 55L) {
                        lastUiEmitMs = now
                        transient.value = transient.value.copy(streamingReply = partial)
                    }
                },
                onToolStep = { stepLabel ->
                    transient.value = transient.value.copy(streamingReply = stepLabel)
                },
                toolExecutor = toolExecutor::execute
            )

            result.onSuccess { res ->
                appendMessageToActiveRoom(
                    AiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        content = res.replyText,
                        actionSummary = res.actionSummaries.joinToString(" · ")
                    )
                )
            }.onFailure { err ->
                appendMessageToActiveRoom(
                    AiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        isUser = false,
                        content = err.message ?: "Terjadi kesalahan saat menghubungi AI."
                    )
                )
            }
            transient.value = transient.value.copy(isSending = false, streamingReply = "")
        }
    }

    fun analyzeImageUri(
        context: Context,
        uri: Uri,
        mode: ScanDocMode = transient.value.selectedScanMode,
        forceCloudVision: Boolean = false
    ) {
        val statusMsg = when {
            mode == ScanDocMode.AUTO_RECEIPT_HEALTH -> "Membaca struk / Huawei Health dengan OpenRouter Vision..."
            forceCloudVision -> "Membaca ulang dokumen dengan OpenRouter Vision..."
            else -> "Membaca teks secara offline di HP (ML Kit · 100% Privat)..."
        }
        transient.value = transient.value.copy(
            isScanning = true,
            scanStatusLabel = statusMsg,
            selectedScanMode = mode,
            lastScannedUri = uri,
            canRetryWithCloudVision = false,
            scanResult = null,
            scanError = null
        )
        viewModelScope.launch {
            val apiKey = app.preferences.geminiApiKey.value
            val provider = app.preferences.aiProvider.value
            val openRouterKey = app.preferences.openRouterApiKey.value
            val openRouterVisionModel = app.preferences.openRouterVisionModel.value

            when (mode) {
                ScanDocMode.AUTO_RECEIPT_HEALTH -> {
                    val compressed = GeminiClient.compressUriToBase64Jpeg(context, uri)
                    compressed.onFailure { err ->
                        transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                        return@launch
                    }
                    val analyzed = GeminiClient.analyzeSmartImage(
                        apiKey = apiKey,
                        imageBase64 = compressed.getOrThrow(),
                        provider = provider,
                        openRouterApiKey = openRouterKey,
                        openRouterVisionModel = openRouterVisionModel
                    )
                    analyzed.onSuccess { res ->
                        transient.value = transient.value.copy(isScanning = false, scanResult = res, scanError = null)
                    }.onFailure { err ->
                        transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                    }
                }

                ScanDocMode.ID_CARD -> {
                    val photoCache = transient.value.lastPhotoCachePath.ifBlank {
                        HybridDocumentOcrEngine.saveTempPhotoForVaultHandoff(context, uri).orEmpty()
                    }
                    if (!forceCloudVision) {
                        val offlineRes = HybridDocumentOcrEngine.extractTextOffline(context, uri)
                        offlineRes.onSuccess { rawText ->
                            val parsed = HybridDocumentOcrEngine.parseIdCardFromOcrText(rawText, photoCache)
                            transient.value = transient.value.copy(
                                isScanning = false,
                                lastPhotoCachePath = photoCache,
                                canRetryWithCloudVision = openRouterKey.isNotBlank(),
                                scanResult = parsed,
                                scanError = if (rawText.isBlank()) "Teks pada foto ID kurang terbaca offline. Coba foto lebih terang atau pakai tombol OpenRouter Vision." else null
                            )
                        }.onFailure { err ->
                            transient.value = transient.value.copy(
                                isScanning = false,
                                lastPhotoCachePath = photoCache,
                                canRetryWithCloudVision = openRouterKey.isNotBlank(),
                                scanError = "OCR offline gagal: ${err.message}"
                            )
                        }
                    } else {
                        val compressed = GeminiClient.compressUriToBase64Jpeg(context, uri, maxDim = 1280)
                        compressed.onFailure { err ->
                            transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                            return@launch
                        }
                        val visionRes = HybridDocumentOcrEngine.analyzeIdCardWithVision(
                            openRouterApiKey = openRouterKey,
                            visionModel = openRouterVisionModel,
                            imageBase64 = compressed.getOrThrow(),
                            photoCachePath = photoCache
                        )
                        visionRes.onSuccess { res ->
                            transient.value = transient.value.copy(
                                isScanning = false,
                                lastPhotoCachePath = photoCache,
                                canRetryWithCloudVision = false,
                                scanResult = res,
                                scanError = null
                            )
                        }.onFailure { err ->
                            transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                        }
                    }
                }

                ScanDocMode.BANK_CARD -> {
                    if (!forceCloudVision) {
                        val offlineRes = HybridDocumentOcrEngine.extractTextOffline(context, uri)
                        offlineRes.onSuccess { rawText ->
                            val parsed = HybridDocumentOcrEngine.parseBankCardFromOcrText(rawText)
                            transient.value = transient.value.copy(
                                isScanning = false,
                                canRetryWithCloudVision = openRouterKey.isNotBlank(),
                                scanResult = parsed,
                                scanError = if (parsed.cardNumber.isBlank()) "Nomor kartu belum terbaca jelas offline. Coba foto lebih dekat atau pakai tombol OpenRouter Vision." else null
                            )
                        }.onFailure { err ->
                            transient.value = transient.value.copy(
                                isScanning = false,
                                canRetryWithCloudVision = openRouterKey.isNotBlank(),
                                scanError = "OCR offline gagal: ${err.message}"
                            )
                        }
                    } else {
                        val compressed = GeminiClient.compressUriToBase64Jpeg(context, uri, maxDim = 1280)
                        compressed.onFailure { err ->
                            transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                            return@launch
                        }
                        val visionRes = HybridDocumentOcrEngine.analyzeBankCardWithVision(
                            openRouterApiKey = openRouterKey,
                            visionModel = openRouterVisionModel,
                            imageBase64 = compressed.getOrThrow()
                        )
                        visionRes.onSuccess { res ->
                            transient.value = transient.value.copy(
                                isScanning = false,
                                canRetryWithCloudVision = false,
                                scanResult = res,
                                scanError = null
                            )
                        }.onFailure { err ->
                            transient.value = transient.value.copy(isScanning = false, scanError = err.message)
                        }
                    }
                }
            }
        }
    }

    fun retryLastScanWithCloudVision(context: Context) {
        val uri = transient.value.lastScannedUri ?: return
        analyzeImageUri(
            context = context,
            uri = uri,
            mode = transient.value.selectedScanMode,
            forceCloudVision = true
        )
    }

    fun confirmSaveScannedReceipt(
        merchant: String,
        totalAmount: Long,
        walletId: String,
        categoryId: String,
        note: String,
        items: List<ScannedReceiptItem>,
        sendToPendingQueue: Boolean = true
    ) {
        if (totalAmount <= 0L) return
        viewModelScope.launch {
            val itemNote = if (items.isNotEmpty()) {
                val summary = items.joinToString(", ") { "${it.name} (${it.quantity}x)" }
                if (note.isNotBlank()) "$note · $summary" else summary
            } else note

            if (sendToPendingQueue) {
                val walletName = app.repository.getWalletsSnapshot()
                    .firstOrNull { it.id == walletId }?.name ?: walletId.uppercase()
                app.repository.recordSkippedNotificationIfNew(
                    SkippedNotificationEntity(
                        id = UUID.randomUUID().toString(),
                        packageName = "com.personal.lifeos.ocr",
                        walletId = walletId,
                        walletName = walletName,
                        title = merchant.ifBlank { "Hasil Scan Struk" },
                        body = itemNote.ifBlank { "Hasil scan struk · $merchant" }.take(260),
                        detectedAmount = totalAmount,
                        reason = FinanceCategoryCatalog.encodePendingReason(
                            txType = TxType.EXPENSE,
                            suggestedCategoryId = categoryId,
                            sourceLabel = "OCR"
                        ),
                        receivedAtMs = System.currentTimeMillis()
                    )
                )
                clearScanState()
                return@launch
            }

            val savedTx = app.repository.addTransaction(
                walletId = walletId,
                categoryId = FinanceCategoryCatalog.normalizeCategoryId(categoryId),
                amount = totalAmount,
                type = TxType.EXPENSE,
                merchant = merchant,
                note = itemNote.take(240),
                source = TxSource.MANUAL
            )

            if (items.isNotEmpty()) {
                val entities = items.map { item ->
                    ReceiptLineItemEntity(
                        id = UUID.randomUUID().toString(),
                        transactionId = savedTx.id,
                        itemName = item.name,
                        quantity = item.quantity,
                        unitPrice = item.unitPrice,
                        subtotal = item.subtotal
                    )
                }
                dao.insertLineItems(entities)
            }
            clearScanState()
        }
    }

    fun ensureFinanceWalletForScannedBankCard(bankName: String, cardNetwork: String) {
        val cleanBank = bankName.trim()
        if (cleanBank.isBlank() || cleanBank.equals("Kartu Bank", ignoreCase = true)) return
        viewModelScope.launch {
            val existing = app.repository.getWalletsSnapshot()
            val alreadyExists = existing.any {
                it.name.equals(cleanBank, ignoreCase = true) ||
                    it.name.contains(cleanBank, ignoreCase = true) ||
                    cleanBank.contains(it.name, ignoreCase = true)
            }
            if (!alreadyExists) {
                val walletName = if (cardNetwork.isNotBlank() && !cleanBank.contains(cardNetwork, ignoreCase = true)) {
                    "$cleanBank ($cardNetwork)"
                } else cleanBank
                app.repository.addCustomWallet(walletName.take(28), "BANK", 0L)
            }
        }
    }

    fun confirmSaveScannedHuaweiWorkout(workout: SmartScanResult.HuaweiWorkout) {
        viewModelScope.launch {
            val entity = WearableActivityEntity(
                id = "huawei_scan_${UUID.randomUUID().toString().take(8)}",
                title = workout.title,
                sportType = workout.sportType,
                durationSeconds = workout.durationMinutes * 60,
                distanceMeters = workout.distanceKm * 1000.0,
                caloriesKcal = workout.caloriesKcal,
                avgHeartRateBpm = workout.avgHeartRateBpm,
                maxHeartRateBpm = workout.maxHeartRateBpm,
                startedAtEpochMs = System.currentTimeMillis(),
                source = "Huawei Health · AI Scan"
            )
            app.gymRepository.saveWearableActivities(listOf(entity))
            clearScanState()
        }
    }

    fun confirmSaveScannedHuaweiDashboard(dash: SmartScanResult.HuaweiDashboard) {
        viewModelScope.launch {
            app.gymRepository.updateTodayHuaweiHealthMetrics(
                steps = dash.steps,
                caloriesKcal = dash.caloriesKcal,
                distanceKm = dash.distanceKm,
                sleepMinutes = dash.sleepMinutes,
                sleepScore = dash.sleepScore,
                restingHrBpm = dash.restingHrBpm,
                avgHrBpm = dash.avgHrBpm,
                spo2Percent = dash.spo2Percent,
                stressScore = dash.stressScore,
                trustExactSteps = true
            )
            if (dash.weightKg != null && dash.weightKg > 20.0) {
                app.gymRepository.logBodyMetric(dash.weightKg, null, "Huawei Health Scan")
            }
            clearScanState()
        }
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AiAssistantViewModel(app) as T
        }
    }
}
