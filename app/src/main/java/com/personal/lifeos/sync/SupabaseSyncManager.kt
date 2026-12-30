package com.personal.lifeos.sync

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.BodyMetricEntity
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.DailyHealthSummaryEntity
import com.personal.lifeos.data.local.FinanceDao
import com.personal.lifeos.data.local.GymGoalEntity
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.data.local.ReceiptLineItemEntity
import com.personal.lifeos.data.local.ReceivableEntity
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.data.local.WearableActivityEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutSetEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class SyncReport(
    val pushedCount: Int,
    val pulledCount: Int,
    val deletedCount: Int,
    val syncedAtEpochMs: Long
)

object SupabaseSyncManager {

    private val syncMutex = Mutex()
    private val timeFmt = DateTimeFormatter.ofPattern("dd MMM HH:mm")

    suspend fun syncNow(app: LifeOsApp, forceFullPush: Boolean = false): Result<SyncReport> =
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
                runCatching {
                    val prefs = app.preferences
                    val baseUrl = prefs.getSupabaseUrl()
                    val anonKey = prefs.getSupabaseAnonKey()
                    if (baseUrl.isBlank() || anonKey.isBlank()) {
                        throw IllegalStateException("Supabase URL dan Anon Key belum diatur.")
                    }

                    val bearerToken = resolveBearerToken(app, baseUrl, anonKey)
                    val lastWatermark = if (forceFullPush) 0L else prefs.lastCloudSyncEpochMs.value
                    val syncStartMs = System.currentTimeMillis()

                    val financeDao = app.database.financeDao()
                    val prodDao = app.database.productivityDao()
                    val gymDao = app.database.gymDao()
                    val aiDao = app.database.aiAndReceiptDao()

                    var deletedOut = 0
                    var pulledTotal = 0
                    var pushedTotal = 0

                    // 1. Kirim antrean penghapusan lokal (Tombstones) ke Supabase lebih dulu
                    val pendingDeletions = SyncTombstoneTracker.getPendingDeletions()
                    for (del in pendingDeletions) {
                        val ok = pushSoftDeletion(baseUrl, anonKey, bearerToken, del)
                        if (ok) {
                            SyncTombstoneTracker.removeCompleted(del)
                            deletedOut++
                        }
                    }

                    // 2. PULL perubahan dari Supabase (misal input/edit/hapus dari Web Dashboard)
                    val localTxBeforePull = financeDao.getAllTransactionsSnapshot()
                    val isFreshLocalRestore = lastWatermark == 0L && localTxBeforePull.isEmpty()
                    val dirtyWalletIdsBeforePull = financeDao.getDirtyWallets().map { it.id }.toHashSet()

                    // 2a. Categories (jangan timpa perubahan lokal yang dirty atau lebih baru)
                    val remoteCategories = fetchRowsSince(baseUrl, anonKey, bearerToken, "categories", "updated_at", lastWatermark)
                    val localCatsById = financeDao.getCategoriesSnapshot().associateBy { it.id }
                    for (i in 0 until remoteCategories.length()) {
                        val obj = remoteCategories.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val localCat = localCatsById[id]
                        val remoteUpdatedAt = obj.optLong("updated_at", 0L)
                        if (localCat != null && !isFreshLocalRestore && (localCat.isDirtyForSync || remoteUpdatedAt <= localCat.updatedAt)) {
                            continue
                        }
                        financeDao.upsertCategory(
                            CategoryEntity(
                                id = id,
                                name = obj.optString("name", id),
                                type = obj.optString("type", "EXPENSE"),
                                monthlyBudget = obj.optLong("monthly_budget", 0L),
                                sortOrder = obj.optInt("sort_order", 0),
                                updatedAt = remoteUpdatedAt.takeIf { it > 0L } ?: syncStartMs,
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    // 2b. Wallets (WAJIB cek live localW.isDirtyForSync & remoteUpdatedAt > localW.updatedAt agar saldo lokal yang baru di-ACC tidak pernah tertimpa cloud lama!)
                    val remoteWallets = fetchRowsSince(baseUrl, anonKey, bearerToken, "wallets", "updated_at", lastWatermark)
                    val pulledCleanWalletIds = mutableSetOf<String>()
                    for (i in 0 until remoteWallets.length()) {
                        val obj = remoteWallets.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val localW = financeDao.getWalletById(id)
                        val remoteUpdatedAt = obj.optLong("updated_at", 0L)
                        val localIsProtected = localW != null && !isFreshLocalRestore && (
                            localW.isDirtyForSync ||
                                id in dirtyWalletIdsBeforePull ||
                                remoteUpdatedAt <= localW.updatedAt
                            )
                        if (!localIsProtected) {
                            financeDao.upsertWallet(
                                WalletEntity(
                                    id = id,
                                    name = obj.optString("name", id),
                                    type = obj.optString("type", "BANK"),
                                    balance = obj.optLong("balance", 0L),
                                    packageNamesCsv = obj.optString("package_names_csv", localW?.packageNamesCsv.orEmpty()),
                                    sortOrder = obj.optInt("sort_order", localW?.sortOrder ?: 0),
                                    updatedAt = remoteUpdatedAt.takeIf { it > 0L } ?: syncStartMs,
                                    isDirtyForSync = false
                                )
                            )
                            pulledCleanWalletIds.add(id)
                            pulledTotal++
                        }
                    }

                    // 2c. Transactions (dengan rekonsiliasi delta saldo per-dompet yang presisi)
                    val remoteTxs = fetchRowsSince(baseUrl, anonKey, bearerToken, "transactions", "updated_at", lastWatermark)
                    for (i in 0 until remoteTxs.length()) {
                        val obj = remoteTxs.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val isDeleted = obj.optBoolean("is_deleted", false)
                        val existing = financeDao.getTransactionById(id)

                        // Jika baris lokal belum tersinkronkan, menangkan perubahan lokal
                        if (existing != null && existing.isDirtyForSync) continue

                        if (isDeleted) {
                            if (existing != null) {
                                if (!isFreshLocalRestore && lastWatermark > 0L) {
                                    applyDeltaForUnpulledWallets(financeDao, pulledCleanWalletIds, existing, sign = -1)
                                }
                                financeDao.deleteRawTransactionById(id)
                                pulledTotal++
                            }
                            continue
                        }

                        val incoming = TransactionEntity(
                            id = id,
                            walletId = obj.optString("wallet_id", "cash"),
                            targetWalletId = obj.optString("target_wallet_id").takeIf { it.isNotBlank() && it != "null" },
                            categoryId = obj.optString("category_id", "cat_other"),
                            amount = obj.optLong("amount", 0L),
                            type = obj.optString("type", "EXPENSE"),
                            merchant = obj.optString("merchant", "Transaksi"),
                            note = obj.optString("note", ""),
                            source = obj.optString("source", "WEB"),
                            rawNotification = obj.optString("raw_notification").takeIf { it.isNotBlank() && it != "null" },
                            occurredAt = obj.optLong("occurred_at", syncStartMs),
                            createdAt = obj.optLong("created_at", syncStartMs),
                            isDirtyForSync = false
                        )

                        // Pastikan wallet_id ada sebelum insert agar ForeignKey RESTRICT tidak gagal
                        if (financeDao.getWalletById(incoming.walletId) == null) {
                            financeDao.upsertWallet(
                                WalletEntity(
                                    id = incoming.walletId,
                                    name = incoming.walletId,
                                    type = "BANK",
                                    balance = 0L,
                                    isDirtyForSync = false
                                )
                            )
                        }

                        if (existing == null) {
                            financeDao.insertRawTransaction(incoming)
                            if (!isFreshLocalRestore && lastWatermark > 0L) {
                                applyDeltaForUnpulledWallets(financeDao, pulledCleanWalletIds, incoming, sign = 1)
                            }
                            pulledTotal++
                        } else {
                            val balanceRelevantChanged =
                                existing.walletId != incoming.walletId ||
                                    existing.targetWalletId != incoming.targetWalletId ||
                                    existing.amount != incoming.amount ||
                                    existing.type != incoming.type
                            if (balanceRelevantChanged && !isFreshLocalRestore && lastWatermark > 0L) {
                                applyDeltaForUnpulledWallets(financeDao, pulledCleanWalletIds, existing, sign = -1)
                                applyDeltaForUnpulledWallets(financeDao, pulledCleanWalletIds, incoming, sign = 1)
                            }
                            financeDao.insertRawTransaction(incoming)
                            pulledTotal++
                        }
                    }

                    // 2d. Receipt Line Items
                    val remoteReceiptItems = fetchRowsSince(baseUrl, anonKey, bearerToken, "receipt_line_items", "updated_at", lastWatermark)
                    val incomingItems = mutableListOf<ReceiptLineItemEntity>()
                    for (i in 0 until remoteReceiptItems.length()) {
                        val obj = remoteReceiptItems.getJSONObject(i)
                        val txId = obj.optString("transaction_id")
                        if (txId.isBlank() || financeDao.getTransactionById(txId) == null) continue
                        incomingItems.add(
                            ReceiptLineItemEntity(
                                id = obj.optString("id"),
                                transactionId = txId,
                                itemName = obj.optString("item_name"),
                                quantity = obj.optInt("quantity", 1),
                                unitPrice = obj.optLong("unit_price", 0L),
                                subtotal = obj.optLong("subtotal", 0L)
                            )
                        )
                    }
                    if (incomingItems.isNotEmpty()) {
                        aiDao.insertLineItems(incomingItems)
                        pulledTotal += incomingItems.size
                    }

                    // 2e. Todos
                    val remoteTodos = fetchRowsSince(baseUrl, anonKey, bearerToken, "todos", "updated_at", lastWatermark)
                    for (i in 0 until remoteTodos.length()) {
                        val obj = remoteTodos.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val existing = prodDao.getTodoById(id)
                        if (existing != null && existing.isDirtyForSync) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            if (existing != null) {
                                prodDao.deleteTodoById(id)
                                pulledTotal++
                            }
                            continue
                        }
                        prodDao.upsertTodo(
                            TodoEntity(
                                id = id,
                                title = obj.optString("title"),
                                notes = obj.optString("notes", ""),
                                project = obj.optString("project", "Pribadi"),
                                priority = obj.optInt("priority", 0),
                                dueDateEpochMs = obj.optLongOrNull("due_date_epoch_ms"),
                                timeBlockStartEpochMs = obj.optLongOrNull("time_block_start_epoch_ms"),
                                timeBlockDurationMinutes = obj.optInt("time_block_duration_minutes", 60),
                                subtasksJson = obj.optString("subtasks_json", ""),
                                recurrence = obj.optString("recurrence", "NONE"),
                                isCompleted = obj.optBoolean("is_completed", false),
                                completedAt = obj.optLongOrNull("completed_at"),
                                createdAt = obj.optLong("created_at", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    // 2f. Reminders
                    val remoteReminders = fetchRowsSince(baseUrl, anonKey, bearerToken, "reminders", "updated_at", lastWatermark)
                    var remindersChanged = false
                    for (i in 0 until remoteReminders.length()) {
                        val obj = remoteReminders.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val existing = prodDao.getReminderById(id)
                        if (existing != null && existing.isDirtyForSync) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            if (existing != null) {
                                com.personal.lifeos.reminder.ReminderScheduler.cancel(app, id)
                                prodDao.deleteReminderById(id)
                                pulledTotal++
                            }
                            continue
                        }
                        prodDao.upsertReminder(
                            ReminderEntity(
                                id = id,
                                title = obj.optString("title"),
                                notes = obj.optString("notes", ""),
                                triggerAtEpochMs = obj.optLong("trigger_at_epoch_ms", syncStartMs),
                                recurrence = obj.optString("recurrence", "NONE"),
                                isHighPriorityAlarm = obj.optBoolean("is_high_priority_alarm", false),
                                isBill = obj.optBoolean("is_bill", false),
                                billAmount = obj.optLongOrNull("bill_amount"),
                                billWalletId = obj.optString("bill_wallet_id").takeIf { it.isNotBlank() && it != "null" },
                                isCompleted = obj.optBoolean("is_completed", false),
                                createdAt = obj.optLong("created_at", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        remindersChanged = true
                        pulledTotal++
                    }
                    if (remindersChanged) {
                        app.productivityRepository.rescheduleAllActive()
                    }

                    // 2g. Gym Templates, Sessions, Sets, Body Metrics, Goals, Health
                    val remoteTemplates = fetchRowsSince(baseUrl, anonKey, bearerToken, "workout_templates", "updated_at", lastWatermark)
                    for (i in 0 until remoteTemplates.length()) {
                        val obj = remoteTemplates.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            gymDao.deleteTemplateById(id)
                            continue
                        }
                        gymDao.upsertTemplate(
                            WorkoutTemplateEntity(
                                id = id,
                                name = obj.optString("name"),
                                scheduledDaysCsv = obj.optString("scheduled_days_csv", ""),
                                exercisesEncoded = obj.optString("exercises_encoded", ""),
                                sortOrder = obj.optInt("sort_order", 0),
                                createdAt = obj.optLong("created_at", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    val remoteSessions = fetchRowsSince(baseUrl, anonKey, bearerToken, "workout_sessions", "updated_at", lastWatermark)
                    for (i in 0 until remoteSessions.length()) {
                        val obj = remoteSessions.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val existing = gymDao.getSessionById(id)
                        if (existing != null && existing.isDirtyForSync) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            gymDao.deleteSessionById(id)
                            continue
                        }
                        gymDao.insertSession(
                            WorkoutSessionEntity(
                                id = id,
                                templateId = obj.optString("template_id").takeIf { it.isNotBlank() && it != "null" },
                                routineName = obj.optString("routine_name", "Sesi Latihan"),
                                durationMinutes = obj.optInt("duration_minutes", 30),
                                totalVolumeKg = obj.optDouble("total_volume_kg", 0.0),
                                totalSets = obj.optInt("total_sets", 0),
                                prCount = obj.optInt("pr_count", 0),
                                notes = obj.optString("notes", ""),
                                performedAtEpochMs = obj.optLong("performed_at_epoch_ms", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    val remoteSets = fetchRowsSince(baseUrl, anonKey, bearerToken, "workout_sets", "updated_at", lastWatermark)
                    val incomingSets = mutableListOf<WorkoutSetEntity>()
                    for (i in 0 until remoteSets.length()) {
                        val obj = remoteSets.getJSONObject(i)
                        val sessionId = obj.optString("session_id")
                        if (sessionId.isBlank() || gymDao.getSessionById(sessionId) == null) continue
                        incomingSets.add(
                            WorkoutSetEntity(
                                id = obj.optString("id"),
                                sessionId = sessionId,
                                exerciseName = obj.optString("exercise_name"),
                                setNumber = obj.optInt("set_number", 1),
                                weightKg = obj.optDouble("weight_kg", 0.0),
                                reps = obj.optInt("reps", 0),
                                estimatedOneRmKg = obj.optDouble("estimated_one_rm_kg", 0.0),
                                isPersonalRecord = obj.optBoolean("is_personal_record", false),
                                performedAtEpochMs = obj.optLong("performed_at_epoch_ms", syncStartMs)
                            )
                        )
                    }
                    if (incomingSets.isNotEmpty()) {
                        gymDao.insertSets(incomingSets)
                    }

                    val remoteMetrics = fetchRowsSince(baseUrl, anonKey, bearerToken, "body_metrics", "updated_at", lastWatermark)
                    for (i in 0 until remoteMetrics.length()) {
                        val obj = remoteMetrics.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            gymDao.deleteBodyMetricById(id)
                            continue
                        }
                        gymDao.upsertBodyMetric(
                            BodyMetricEntity(
                                id = id,
                                weightKg = obj.optDouble("weight_kg", 0.0),
                                bodyFatPercent = obj.optDoubleOrNull("body_fat_percent"),
                                notes = obj.optString("notes", ""),
                                recordedAtEpochMs = obj.optLong("recorded_at_epoch_ms", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    val remoteGoals = fetchRowsSince(baseUrl, anonKey, bearerToken, "gym_goals", "updated_at", lastWatermark)
                    for (i in 0 until remoteGoals.length()) {
                        val obj = remoteGoals.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        if (obj.optBoolean("is_deleted", false)) {
                            gymDao.deleteGoalById(id)
                            continue
                        }
                        gymDao.upsertGoal(
                            GymGoalEntity(
                                id = id,
                                title = obj.optString("title"),
                                category = obj.optString("category", "STRENGTH"),
                                exerciseKey = obj.optString("exercise_key", ""),
                                startValue = obj.optDouble("start_value", 0.0),
                                targetValue = obj.optDouble("target_value", 0.0),
                                currentValue = obj.optDouble("current_value", 0.0),
                                unit = obj.optString("unit", "kg"),
                                isAchieved = obj.optBoolean("is_achieved", false),
                                createdAt = obj.optLong("created_at", syncStartMs),
                                isDirtyForSync = false
                            )
                        )
                        pulledTotal++
                    }

                    val remoteHealth = fetchRowsSince(baseUrl, anonKey, bearerToken, "daily_health_summaries", "updated_at_epoch_ms", lastWatermark)
                    for (i in 0 until remoteHealth.length()) {
                        val obj = remoteHealth.getJSONObject(i)
                        val dateIso = obj.optString("date_iso")
                        if (dateIso.isBlank()) continue
                        val prev = gymDao.getDailyHealthByDate(dateIso)
                        val remoteSteps = obj.optInt("steps", 0)
                        if (prev == null || remoteSteps > prev.steps) {
                            gymDao.upsertDailyHealthSummary(
                                DailyHealthSummaryEntity(
                                    dateIso = dateIso,
                                    steps = remoteSteps,
                                    caloriesKcal = obj.optInt("calories_kcal", 0),
                                    goalPercent = obj.optInt("goal_percent", 0),
                                    source = obj.optString("source", "Huawei Health"),
                                    updatedAtEpochMs = obj.optLong("updated_at_epoch_ms", syncStartMs)
                                )
                            )
                            pulledTotal++
                        }
                    }

                    val remoteWearables = fetchRowsSince(baseUrl, anonKey, bearerToken, "wearable_activities", "updated_at", lastWatermark)
                    val wearableList = mutableListOf<WearableActivityEntity>()
                    for (i in 0 until remoteWearables.length()) {
                        val obj = remoteWearables.getJSONObject(i)
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        wearableList.add(
                            WearableActivityEntity(
                                id = id,
                                title = obj.optString("title"),
                                sportType = obj.optString("sport_type", "Workout"),
                                durationSeconds = obj.optInt("duration_seconds", 0),
                                distanceMeters = obj.optDouble("distance_meters", 0.0),
                                caloriesKcal = obj.optInt("calories_kcal", 0),
                                avgHeartRateBpm = obj.optIntOrNull("avg_heart_rate_bpm"),
                                maxHeartRateBpm = obj.optIntOrNull("max_heart_rate_bpm"),
                                startedAtEpochMs = obj.optLong("started_at_epoch_ms", syncStartMs),
                                source = obj.optString("source", "Watch Fit 4")
                            )
                        )
                    }
                    if (wearableList.isNotEmpty()) {
                        gymDao.upsertWearableActivities(wearableList)
                        pulledTotal += wearableList.size
                    }

                    // 3. PUSH data lokal yang baru / berubah (atau seluruh data pada sinkronisasi perdana)
                    val isFullUpload = lastWatermark == 0L
                    val nowPushMs = System.currentTimeMillis()

                    // 3a. Wallets (Wajib pertama karena direferensikan oleh transactions.wallet_id)
                    val walletsToPush = if (isFullUpload) financeDao.getWalletsSnapshot() else financeDao.getDirtyWallets()
                    if (walletsToPush.isNotEmpty()) {
                        val payload = walletsToPush.map { w ->
                            JSONObject()
                                .put("id", w.id)
                                .put("name", w.name)
                                .put("type", w.type)
                                .put("balance", w.balance)
                                .put("package_names_csv", w.packageNamesCsv)
                                .put("sort_order", w.sortOrder)
                                .put("updated_at", maxOf(w.updatedAt, nowPushMs))
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "wallets", "id", payload)
                        financeDao.markWalletsSynced(walletsToPush.map { it.id })
                        pushedTotal += walletsToPush.size
                    }

                    // 3b. Categories
                    val catsToPush = if (isFullUpload) financeDao.getCategoriesSnapshot() else financeDao.getDirtyCategories()
                    if (catsToPush.isNotEmpty()) {
                        val payload = catsToPush.map { c ->
                            JSONObject()
                                .put("id", c.id)
                                .put("name", c.name)
                                .put("type", c.type)
                                .put("monthly_budget", c.monthlyBudget)
                                .put("sort_order", c.sortOrder)
                                .put("updated_at", maxOf(c.updatedAt, nowPushMs))
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "categories", "id", payload)
                        financeDao.markCategoriesSynced(catsToPush.map { it.id })
                        pushedTotal += catsToPush.size
                    }

                    // 3c. Transactions & Receipt Line Items
                    val txsToPush = if (isFullUpload) financeDao.getAllTransactionsSnapshot() else financeDao.getDirtyTransactions()
                    if (txsToPush.isNotEmpty()) {
                        val payload = txsToPush.map { tx ->
                            JSONObject()
                                .put("id", tx.id)
                                .put("wallet_id", tx.walletId)
                                .put("target_wallet_id", tx.targetWalletId ?: JSONObject.NULL)
                                .put("category_id", tx.categoryId)
                                .put("amount", tx.amount)
                                .put("type", tx.type)
                                .put("merchant", tx.merchant)
                                .put("note", tx.note)
                                .put("source", tx.source)
                                .put("raw_notification", tx.rawNotification ?: JSONObject.NULL)
                                .put("occurred_at", tx.occurredAt)
                                .put("created_at", tx.createdAt)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "transactions", "id", payload)
                        txsToPush.map { it.id }.chunked(300).forEach { ids ->
                            financeDao.markTransactionsSynced(ids)
                        }
                        pushedTotal += txsToPush.size

                        val pushedTxIds = txsToPush.map { it.id }.toHashSet()
                        val lineItems = aiDao.getAllLineItemsSnapshot().filter { it.transactionId in pushedTxIds }
                        if (lineItems.isNotEmpty()) {
                            val itemPayload = lineItems.map { li ->
                                JSONObject()
                                    .put("id", li.id)
                                    .put("transaction_id", li.transactionId)
                                    .put("item_name", li.itemName)
                                    .put("quantity", li.quantity)
                                    .put("unit_price", li.unitPrice)
                                    .put("subtotal", li.subtotal)
                                    .put("updated_at", nowPushMs)
                            }
                            upsertBatches(baseUrl, anonKey, bearerToken, "receipt_line_items", "id", itemPayload)
                        }
                    }

                    // 3d. Todos
                    val todosToPush = if (isFullUpload) prodDao.getAllTodosSnapshot() else prodDao.getDirtyTodos()
                    if (todosToPush.isNotEmpty()) {
                        val payload = todosToPush.map { t ->
                            JSONObject()
                                .put("id", t.id)
                                .put("title", t.title)
                                .put("notes", t.notes)
                                .put("project", t.project)
                                .put("priority", t.priority)
                                .put("due_date_epoch_ms", t.dueDateEpochMs ?: JSONObject.NULL)
                                .put("time_block_start_epoch_ms", t.timeBlockStartEpochMs ?: JSONObject.NULL)
                                .put("time_block_duration_minutes", t.timeBlockDurationMinutes)
                                .put("subtasks_json", t.subtasksJson)
                                .put("recurrence", t.recurrence)
                                .put("is_completed", t.isCompleted)
                                .put("completed_at", t.completedAt ?: JSONObject.NULL)
                                .put("created_at", t.createdAt)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "todos", "id", payload)
                        todosToPush.map { it.id }.chunked(300).forEach { prodDao.markTodosSynced(it) }
                        pushedTotal += todosToPush.size
                    }

                    // 3e. Reminders
                    val remindersToPush = if (isFullUpload) prodDao.getAllRemindersSnapshot() else prodDao.getDirtyReminders()
                    if (remindersToPush.isNotEmpty()) {
                        val payload = remindersToPush.map { r ->
                            JSONObject()
                                .put("id", r.id)
                                .put("title", r.title)
                                .put("notes", r.notes)
                                .put("trigger_at_epoch_ms", r.triggerAtEpochMs)
                                .put("recurrence", r.recurrence)
                                .put("is_high_priority_alarm", r.isHighPriorityAlarm)
                                .put("is_bill", r.isBill)
                                .put("bill_amount", r.billAmount ?: JSONObject.NULL)
                                .put("bill_wallet_id", r.billWalletId ?: JSONObject.NULL)
                                .put("is_completed", r.isCompleted)
                                .put("created_at", r.createdAt)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "reminders", "id", payload)
                        remindersToPush.map { it.id }.chunked(300).forEach { prodDao.markRemindersSynced(it) }
                        pushedTotal += remindersToPush.size
                    }

                    // 3f. Gym Templates, Sessions, Sets, Body Metrics, Goals
                    val templatesToPush = if (isFullUpload) gymDao.getAllTemplatesSnapshot() else gymDao.getDirtyTemplates()
                    if (templatesToPush.isNotEmpty()) {
                        val payload = templatesToPush.map { tpl ->
                            JSONObject()
                                .put("id", tpl.id)
                                .put("name", tpl.name)
                                .put("scheduled_days_csv", tpl.scheduledDaysCsv)
                                .put("exercises_encoded", tpl.exercisesEncoded)
                                .put("sort_order", tpl.sortOrder)
                                .put("created_at", tpl.createdAt)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "workout_templates", "id", payload)
                        gymDao.markTemplatesSynced(templatesToPush.map { it.id })
                        pushedTotal += templatesToPush.size
                    }

                    val sessionsToPush = if (isFullUpload) gymDao.getAllSessionsSnapshot() else gymDao.getDirtySessions()
                    if (sessionsToPush.isNotEmpty()) {
                        val payload = sessionsToPush.map { s ->
                            JSONObject()
                                .put("id", s.id)
                                .put("template_id", s.templateId ?: JSONObject.NULL)
                                .put("routine_name", s.routineName)
                                .put("duration_minutes", s.durationMinutes)
                                .put("total_volume_kg", s.totalVolumeKg)
                                .put("total_sets", s.totalSets)
                                .put("pr_count", s.prCount)
                                .put("notes", s.notes)
                                .put("performed_at_epoch_ms", s.performedAtEpochMs)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "workout_sessions", "id", payload)
                        val sessionIds = sessionsToPush.map { it.id }
                        sessionIds.chunked(300).forEach { gymDao.markSessionsSynced(it) }
                        pushedTotal += sessionsToPush.size

                        val sessionIdSet = sessionIds.toHashSet()
                        val setsToPush = gymDao.getAllSetsSnapshot().filter { it.sessionId in sessionIdSet }
                        if (setsToPush.isNotEmpty()) {
                            val setsPayload = setsToPush.map { st ->
                                JSONObject()
                                    .put("id", st.id)
                                    .put("session_id", st.sessionId)
                                    .put("exercise_name", st.exerciseName)
                                    .put("set_number", st.setNumber)
                                    .put("weight_kg", st.weightKg)
                                    .put("reps", st.reps)
                                    .put("estimated_one_rm_kg", st.estimatedOneRmKg)
                                    .put("is_personal_record", st.isPersonalRecord)
                                    .put("performed_at_epoch_ms", st.performedAtEpochMs)
                                    .put("updated_at", nowPushMs)
                            }
                            upsertBatches(baseUrl, anonKey, bearerToken, "workout_sets", "id", setsPayload)
                        }
                    }

                    val metricsToPush = if (isFullUpload) gymDao.getAllBodyMetricsSnapshot() else gymDao.getDirtyBodyMetrics()
                    if (metricsToPush.isNotEmpty()) {
                        val payload = metricsToPush.map { m ->
                            JSONObject()
                                .put("id", m.id)
                                .put("weight_kg", m.weightKg)
                                .put("body_fat_percent", m.bodyFatPercent ?: JSONObject.NULL)
                                .put("notes", m.notes)
                                .put("recorded_at_epoch_ms", m.recordedAtEpochMs)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "body_metrics", "id", payload)
                        metricsToPush.map { it.id }.chunked(300).forEach { gymDao.markBodyMetricsSynced(it) }
                        pushedTotal += metricsToPush.size
                    }

                    val goalsToPush = if (isFullUpload) gymDao.getGoalsSnapshot() else gymDao.getDirtyGoals()
                    if (goalsToPush.isNotEmpty()) {
                        val payload = goalsToPush.map { g ->
                            JSONObject()
                                .put("id", g.id)
                                .put("title", g.title)
                                .put("category", g.category)
                                .put("exercise_key", g.exerciseKey)
                                .put("start_value", g.startValue)
                                .put("target_value", g.targetValue)
                                .put("current_value", g.currentValue)
                                .put("unit", g.unit)
                                .put("is_achieved", g.isAchieved)
                                .put("created_at", g.createdAt)
                                .put("updated_at", nowPushMs)
                                .put("is_deleted", false)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "gym_goals", "id", payload)
                        gymDao.markGoalsSynced(goalsToPush.map { it.id })
                        pushedTotal += goalsToPush.size
                    }

                    // 3g. Huawei Health & Wearable Activities + Expense Limits
                    val healthToPush = gymDao.getAllDailyHealthSnapshot().filter {
                        isFullUpload || it.updatedAtEpochMs >= lastWatermark
                    }
                    if (healthToPush.isNotEmpty()) {
                        val payload = healthToPush.map { h ->
                            JSONObject()
                                .put("date_iso", h.dateIso)
                                .put("steps", h.steps)
                                .put("calories_kcal", h.caloriesKcal)
                                .put("goal_percent", h.goalPercent)
                                .put("source", h.source)
                                .put("updated_at_epoch_ms", maxOf(h.updatedAtEpochMs, nowPushMs))
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "daily_health_summaries", "date_iso", payload)
                        pushedTotal += healthToPush.size
                    }

                    val wearablesToPush = gymDao.getAllWearableActivitiesSnapshot().filter {
                        isFullUpload || it.startedAtEpochMs >= lastWatermark - 7L * 86_400_000L
                    }
                    if (wearablesToPush.isNotEmpty()) {
                        val payload = wearablesToPush.map { w ->
                            JSONObject()
                                .put("id", w.id)
                                .put("title", w.title)
                                .put("sport_type", w.sportType)
                                .put("duration_seconds", w.durationSeconds)
                                .put("distance_meters", w.distanceMeters)
                                .put("calories_kcal", w.caloriesKcal)
                                .put("avg_heart_rate_bpm", w.avgHeartRateBpm ?: JSONObject.NULL)
                                .put("max_heart_rate_bpm", w.maxHeartRateBpm ?: JSONObject.NULL)
                                .put("started_at_epoch_ms", w.startedAtEpochMs)
                                .put("source", w.source)
                                .put("updated_at", nowPushMs)
                        }
                        upsertBatches(baseUrl, anonKey, bearerToken, "wearable_activities", "id", payload)
                        pushedTotal += wearablesToPush.size
                    }

                    // Sync limit pengeluaran mingguan & bulanan ke user_preferences agar Web Dashboard identik
                    val prefsPayload = listOf(
                        JSONObject()
                            .put("key", "weekly_expense_limit")
                            .put("value_text", prefs.weeklyExpenseLimit.value.toString())
                            .put("updated_at", nowPushMs),
                        JSONObject()
                            .put("key", "monthly_expense_limit")
                            .put("value_text", prefs.monthlyExpenseLimit.value.toString())
                            .put("updated_at", nowPushMs)
                    )
                    runCatching {
                        upsertBatches(baseUrl, anonKey, bearerToken, "user_preferences", "key", prefsPayload)
                    }

                    // 3h. Quick Notes & Receivables (aman dengan runCatching jika SQL migrasi 002 belum dijalankan)
                    runCatching {
                        val remoteNotes = fetchRowsSince(baseUrl, anonKey, bearerToken, "notes", "updated_at", lastWatermark)
                        for (i in 0 until remoteNotes.length()) {
                            val obj = remoteNotes.getJSONObject(i)
                            val id = obj.optString("id")
                            if (id.isBlank()) continue
                            val existing = prodDao.getNoteById(id)
                            if (existing != null && existing.isDirtyForSync) continue
                            if (obj.optBoolean("is_deleted", false)) {
                                if (existing != null) prodDao.deleteNoteById(id)
                                continue
                            }
                            prodDao.upsertNote(
                                NoteEntity(
                                    id = id,
                                    title = obj.optString("title"),
                                    content = obj.optString("content", ""),
                                    folder = obj.optString("folder", "Pribadi"),
                                    isPinned = obj.optBoolean("is_pinned", false),
                                    updatedAtEpochMs = obj.optLong("updated_at", syncStartMs),
                                    createdAtEpochMs = obj.optLong("created_at", syncStartMs),
                                    isDirtyForSync = false
                                )
                            )
                            pulledTotal++
                        }

                        val notesToPush = if (isFullUpload) prodDao.getAllNotesSnapshot() else prodDao.getDirtyNotes()
                        if (notesToPush.isNotEmpty()) {
                            val payload = notesToPush.map { n ->
                                JSONObject()
                                    .put("id", n.id)
                                    .put("title", n.title)
                                    .put("content", n.content)
                                    .put("folder", n.folder)
                                    .put("is_pinned", n.isPinned)
                                    .put("created_at", n.createdAtEpochMs)
                                    .put("updated_at", maxOf(n.updatedAtEpochMs, nowPushMs))
                                    .put("is_deleted", false)
                            }
                            upsertBatches(baseUrl, anonKey, bearerToken, "notes", "id", payload)
                            notesToPush.map { it.id }.chunked(300).forEach { prodDao.markNotesSynced(it) }
                            pushedTotal += notesToPush.size
                        }
                    }

                    runCatching {
                        val remoteRecs = fetchRowsSince(baseUrl, anonKey, bearerToken, "receivables", "updated_at", lastWatermark)
                        for (i in 0 until remoteRecs.length()) {
                            val obj = remoteRecs.getJSONObject(i)
                            val id = obj.optString("id")
                            if (id.isBlank()) continue
                            val existing = financeDao.getReceivableById(id)
                            if (existing != null && existing.isDirtyForSync) continue
                            if (obj.optBoolean("is_deleted", false)) {
                                if (existing != null) financeDao.deleteReceivableById(id)
                                continue
                            }
                            financeDao.upsertReceivable(
                                ReceivableEntity(
                                    id = id,
                                    personName = obj.optString("person_name"),
                                    description = obj.optString("description", ""),
                                    amount = obj.optLong("amount", 0L),
                                    sourceWalletId = obj.optString("source_wallet_id", "cash"),
                                    linkedTransactionId = obj.optString("linked_transaction_id").takeIf { it.isNotBlank() && it != "null" },
                                    isSettled = obj.optBoolean("is_settled", false),
                                    settledWalletId = obj.optString("settled_wallet_id").takeIf { it.isNotBlank() && it != "null" },
                                    settledAtEpochMs = obj.optLongOrNull("settled_at_epoch_ms"),
                                    createdAtEpochMs = obj.optLong("created_at_epoch_ms", syncStartMs),
                                    isDirtyForSync = false
                                )
                            )
                            pulledTotal++
                        }

                        val recsToPush = if (isFullUpload) financeDao.getAllReceivablesSnapshot() else financeDao.getDirtyReceivables()
                        if (recsToPush.isNotEmpty()) {
                            val payload = recsToPush.map { r ->
                                JSONObject()
                                    .put("id", r.id)
                                    .put("person_name", r.personName)
                                    .put("description", r.description)
                                    .put("amount", r.amount)
                                    .put("source_wallet_id", r.sourceWalletId)
                                    .put("linked_transaction_id", r.linkedTransactionId ?: JSONObject.NULL)
                                    .put("is_settled", r.isSettled)
                                    .put("settled_wallet_id", r.settledWalletId ?: JSONObject.NULL)
                                    .put("settled_at_epoch_ms", r.settledAtEpochMs ?: JSONObject.NULL)
                                    .put("created_at_epoch_ms", r.createdAtEpochMs)
                                    .put("updated_at", nowPushMs)
                                    .put("is_deleted", false)
                            }
                            upsertBatches(baseUrl, anonKey, bearerToken, "receivables", "id", payload)
                            recsToPush.map { it.id }.chunked(300).forEach { financeDao.markReceivablesSynced(it) }
                            pushedTotal += recsToPush.size
                        }
                    }

                    val finishedAt = System.currentTimeMillis()
                    val formattedTime = Instant.ofEpochMilli(finishedAt)
                        .atZone(ZoneId.systemDefault())
                        .format(timeFmt)
                    val summary = "Sinkron berhasil ($formattedTime) · Naik: $pushedTotal, Turun: $pulledTotal"
                    // Gunakan nowPushMs saat ada data yang baru diunggah agar unggahan kita sendiri tidak di-pull ulang sebagai perubahan cloud
                    val nextWatermark = if (pushedTotal > 0) nowPushMs else (syncStartMs - 2_000L).coerceAtLeast(1L)
                    prefs.recordCloudSyncResult(nextWatermark, summary)

                    SyncReport(
                        pushedCount = pushedTotal,
                        pulledCount = pulledTotal,
                        deletedCount = deletedOut,
                        syncedAtEpochMs = finishedAt
                    )
                }.onFailure { err ->
                    app.preferences.recordCloudSyncResult(
                        newSyncWatermarkMs = null,
                        statusMessage = "Gagal sinkron: ${err.message}"
                    )
                }
            }
        }

    private fun resolveBearerToken(app: LifeOsApp, baseUrl: String, anonKey: String): String {
        val prefs = app.preferences
        val email = prefs.getSupabaseEmail()
        val password = prefs.getSupabasePassword()
        if (email.isBlank() || password.isBlank()) {
            return anonKey
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val cached = prefs.getSupabaseAccessToken()
        val exp = prefs.getSupabaseTokenExpiresAtSec()
        if (cached.isNotBlank() && exp > nowSec + 60L) {
            return cached
        }

        val authUrl = "$baseUrl/auth/v1/token?grant_type=password"
        val bodyBytes = JSONObject()
            .put("email", email)
            .put("password", password)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val conn = (URL(authUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        return try {
            conn.outputStream.use { it.write(bodyBytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Login Supabase gagal ($code): ${text.take(160)}")
            }
            val json = JSONObject(text)
            val token = json.optString("access_token")
            val expiresIn = json.optLong("expires_in", 3600L)
            if (token.isBlank()) {
                throw IllegalStateException("Token login Supabase kosong.")
            }
            prefs.saveSupabaseSessionToken(token, nowSec + expiresIn)
            token
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchRowsSince(
        baseUrl: String,
        anonKey: String,
        bearerToken: String,
        table: String,
        updatedColumn: String,
        sinceMs: Long
    ): JSONArray {
        val filter = if (sinceMs > 0L) "&$updatedColumn=gt.$sinceMs" else ""
        val url = "$baseUrl/rest/v1/$table?select=*&order=$updatedColumn.asc&limit=5000$filter"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Gagal ambil $table ($code): ${text.take(180)}")
            }
            if (text.isBlank()) JSONArray() else JSONArray(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun upsertBatches(
        baseUrl: String,
        anonKey: String,
        bearerToken: String,
        table: String,
        conflictColumn: String,
        rows: List<JSONObject>
    ) {
        for (chunk in rows.chunked(200)) {
            val arr = JSONArray()
            chunk.forEach { arr.put(it) }
            val bytes = arr.toString().toByteArray(Charsets.UTF_8)
            val url = "$baseUrl/rest/v1/$table?on_conflict=$conflictColumn"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 25_000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer $bearerToken")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IllegalStateException("Gagal unggah $table ($code): ${err.take(180)}")
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun pushSoftDeletion(
        baseUrl: String,
        anonKey: String,
        bearerToken: String,
        del: PendingDeletion
    ): Boolean {
        val rpcUrl = "$baseUrl/rest/v1/rpc/soft_delete_record"
        val bodyBytes = JSONObject()
            .put("p_table", del.table)
            .put("p_id", del.recordId)
            .put("p_deleted_at", del.deletedAtMs)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val rpcConn = (URL(rpcUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        val rpcSuccess = try {
            rpcConn.outputStream.use { it.write(bodyBytes) }
            rpcConn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            rpcConn.disconnect()
        }
        if (rpcSuccess) return true

        // Fallback hard-DELETE jika fungsi RPC belum dibuat
        val encodedId = URLEncoder.encode(del.recordId, "UTF-8")
        val delUrl = "$baseUrl/rest/v1/${del.table}?id=eq.$encodedId"
        val delConn = (URL(delUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return try {
            delConn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            delConn.disconnect()
        }
    }

    private suspend fun applyDeltaForUnpulledWallets(
        financeDao: FinanceDao,
        pulledCleanWalletIds: Set<String>,
        tx: TransactionEntity,
        sign: Int
    ) {
        val factor = sign.toLong()
        when (tx.type) {
            TxType.EXPENSE -> {
                if (tx.walletId !in pulledCleanWalletIds) {
                    financeDao.addWalletBalanceDelta(tx.walletId, -tx.amount * factor)
                }
            }
            TxType.INCOME -> {
                if (tx.walletId !in pulledCleanWalletIds) {
                    financeDao.addWalletBalanceDelta(tx.walletId, tx.amount * factor)
                }
            }
            TxType.TRANSFER -> {
                if (tx.walletId !in pulledCleanWalletIds) {
                    financeDao.addWalletBalanceDelta(tx.walletId, -tx.amount * factor)
                }
                val target = tx.targetWalletId
                if (!target.isNullOrBlank() && target !in pulledCleanWalletIds) {
                    financeDao.addWalletBalanceDelta(target, tx.amount * factor)
                }
            }
        }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (isNull(key) || !has(key)) return null
        val v = optLong(key, Long.MIN_VALUE)
        return if (v == Long.MIN_VALUE) null else v
    }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (isNull(key) || !has(key)) return null
        val v = optInt(key, Int.MIN_VALUE)
        return if (v == Int.MIN_VALUE) null else v
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (isNull(key) || !has(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }
}
